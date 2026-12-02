package edu.csuft.sap.data.schedule

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import java.time.Instant

internal data class PortalWeekSnapshot(val courses: List<PortalCourse>, val updatedAtMillis: Long)

/** Stores the portal token and week snapshots under the SAP account and portal identity. */
internal class QuickScheduleStore(
    private val read: (String) -> String?,
    private val write: (String, String) -> Unit,
    private val isRevoked: (String) -> Boolean,
    private val setRevoked: (String, Boolean) -> Unit,
) {
    private val gson = Gson()

    @Synchronized
    fun selectedIdentity(owner: String): String? = account(owner).selectedIdentity

    @Synchronized
    fun session(owner: String): PortalSession? {
        if (isRevoked(owner)) return null
        val account = account(owner)
        val identity = account.selectedIdentity ?: return null
        val token = account.identities[identity]?.token ?: return null
        return PortalSession(identity, token)
    }

    @Synchronized
    fun snapshot(owner: String, week: PortalWeek): PortalWeekSnapshot? {
        val account = account(owner)
        return account.identities[account.selectedIdentity]?.weeks?.get(week.monday.toString())
    }

    @Synchronized
    fun customCourses(owner: String): List<CustomCourse> {
        val account = account(owner)
        return account.identities[account.selectedIdentity]?.customCourses.orEmpty()
    }

    @Synchronized
    fun upsertCustomCourse(owner: String, course: CustomCourse): List<CustomCourse>? =
        mutateCustomCourses(owner, createIdentityIfMissing = true) { current ->
            current.filterNot { it.id == course.id } + course
        }

    @Synchronized
    fun deleteCustomCourse(owner: String, courseId: String): List<CustomCourse>? =
        mutateCustomCourses(owner, createIdentityIfMissing = false) { current ->
            current.filterNot { it.id == courseId }
        }

    private fun mutateCustomCourses(
        owner: String,
        createIdentityIfMissing: Boolean,
        transform: (List<CustomCourse>) -> List<CustomCourse>,
    ): List<CustomCourse>? {
        val account = account(owner)
        val identityKey = account.selectedIdentity ?: return null
        val identities = if (isRevoked(owner)) account.identities.withoutTokens() else account.identities
        val identity = identities[identityKey] ?: if (createIdentityIfMissing) SavedIdentity() else return null
        val updated = transform(identity.customCourses.orEmpty())
        save(owner, account.copy(identities = identities + (identityKey to identity.copy(customCourses = updated))))
        return updated
    }

    @Synchronized
    fun saveSession(owner: String, session: PortalSession) {
        val stored = account(owner)
        val wasRevoked = isRevoked(owner)
        val identities = if (wasRevoked) stored.identities.withoutTokens() else stored.identities
        val identity = identities[session.identity] ?: SavedIdentity()
        save(owner, stored.copy(
            selectedIdentity = session.identity,
            identities = identities + (session.identity to identity.copy(token = session.token)),
        ))
        if (wasRevoked) setRevoked(owner, false)
    }

    @Synchronized
    fun saveWeek(
        owner: String,
        session: PortalSession,
        week: PortalWeek,
        courses: List<PortalCourse>,
        updatedAt: Instant,
    ): PortalWeekSnapshot? {
        if (isRevoked(owner)) return null
        val account = account(owner)
        val identity = account.identities[session.identity] ?: return null
        if (identity.token != session.token) return null
        val snapshot = PortalWeekSnapshot(courses, updatedAt.toEpochMilli())
        save(owner, account.copy(identities = account.identities + (session.identity to identity.copy(
            weeks = identity.weeks + (week.monday.toString() to snapshot),
        ))))
        return snapshot
    }

    @Synchronized
    fun expireSession(owner: String, session: PortalSession) {
        val account = account(owner)
        val identity = account.identities[session.identity] ?: return
        if (identity.token != session.token) return
        save(owner, account.copy(identities = account.identities + (session.identity to identity.copy(token = null))))
    }

    @Synchronized
    fun clearTokens(owner: String) {
        // Mark first so a temporary failure opening the encrypted store cannot restore an old session.
        setRevoked(owner, true)
        val account = account(owner)
        if (account.identities.values.none { it.token != null }) return
        save(owner, account.copy(identities = account.identities.withoutTokens()))
    }

    private fun account(owner: String): SavedAccount =
        read(owner)?.let { runCatching { gson.fromJson(it, SavedAccount::class.java) }.getOrNull() } ?: SavedAccount()

    private fun save(owner: String, account: SavedAccount) = write(owner, gson.toJson(account))

    private fun Map<String, SavedIdentity>.withoutTokens() = mapValues { (_, identity) -> identity.copy(token = null) }

    private data class SavedAccount(
        val selectedIdentity: String? = null,
        val identities: Map<String, SavedIdentity> = emptyMap(),
    )

    private data class SavedIdentity(
        val token: String? = null,
        val weeks: Map<String, PortalWeekSnapshot> = emptyMap(),
        val customCourses: List<CustomCourse>? = null,
    )

    companion object {
        fun encrypted(context: Context): QuickScheduleStore {
            val revocations = context.getSharedPreferences("sap_quick_schedule_revocations", Context.MODE_PRIVATE)
            val prefs by lazy {
                val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
                EncryptedSharedPreferences.create(
                    context,
                    "sap_quick_schedule",
                    key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            }
            return QuickScheduleStore(
                read = { owner -> prefs.getString(owner, null) },
                write = { owner, data ->
                    check(prefs.edit().putString(owner, data).commit()) { "无法保存快速课表" }
                },
                isRevoked = { owner -> revocations.getBoolean(owner, false) },
                setRevoked = { owner, revoked ->
                    check(revocations.edit().apply {
                        if (revoked) putBoolean(owner, true) else remove(owner)
                    }.commit()) { "无法更新学校门户登录状态" }
                },
            )
        }
    }
}
