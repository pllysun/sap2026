package edu.csuft.sap.data.schedule

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import java.time.Instant
import java.util.UUID

internal data class PortalWeekSnapshot(val courses: List<PortalCourse>, val updatedAtMillis: Long)

internal val defaultQuickScheduleSettings = ScheduleSettings(showWeekend = true)

/** Stores the portal session, settings, and weeks under the SAP account and portal identity. */
internal class QuickScheduleStore(
    private val read: (String) -> String?,
    private val write: (String, String) -> Unit,
    private val isRevoked: (String) -> Boolean,
    private val setRevoked: (String, Boolean) -> Unit,
) {
    private val gson = Gson()
    // Login responses in flight belong to this process. Cleanup invalidates the ones already started.
    private val loginGenerations = mutableMapOf<String, Long>()

    class LoginAttempt internal constructor(val owner: String, internal val generation: Long)

    @Synchronized
    fun beginLogin(owner: String): LoginAttempt = LoginAttempt(owner, loginGenerations[owner] ?: 0L)

    @Synchronized
    fun selectedIdentity(owner: String): String? = account(owner).selectedIdentity

    @Synchronized
    fun identities(owner: String): List<PortalIdentity> {
        val identities = account(owner).identities
        val labels = identities.values.groupingBy { it.label }.eachCount()
        return identities.entries.mapIndexed { index, (id, saved) ->
            val label = saved.label
            PortalIdentity(id, when {
                label == null -> "学生账号 ${index + 1}"
                labels.getValue(label) > 1 -> "$label（${index + 1}）"
                else -> label
            })
        }
    }

    @Synchronized
    fun selectIdentity(owner: String, identity: String): Boolean {
        val account = account(owner)
        if (identity !in account.identities) return false
        if (account.selectedIdentity != identity) save(owner, account.copy(selectedIdentity = identity))
        return true
    }

    @Synchronized
    fun session(owner: String, identity: String? = null): PortalSession? {
        if (isRevoked(owner)) return null
        val account = account(owner)
        val selected = identity ?: account.selectedIdentity ?: return null
        val saved = account.identities[selected] ?: return null
        val token = saved.token ?: return null
        return PortalSession(selected, token, saved.label, saved.sessionRevision)
    }

    @Synchronized
    fun snapshot(owner: String, week: PortalWeek, identity: String? = null): PortalWeekSnapshot? {
        val account = account(owner)
        return account.identities[identity ?: account.selectedIdentity]?.weeks?.get(week.monday.toString())
    }

    @Synchronized
    fun settings(owner: String, identity: String): ScheduleSettings =
        account(owner).identities[identity]?.settings ?: defaultQuickScheduleSettings

    @Synchronized
    fun saveSettings(owner: String, identity: String, settings: ScheduleSettings) {
        val account = account(owner)
        val saved = account.identities[identity] ?: return
        save(owner, account.copy(identities = account.identities + (identity to saved.copy(settings = settings))))
    }

    @Synchronized
    fun saveSession(attempt: LoginAttempt, session: PortalSession): Boolean {
        val owner = attempt.owner
        if (attempt.generation != (loginGenerations[owner] ?: 0L)) return false
        val stored = account(owner)
        val wasRevoked = isRevoked(owner)
        val identities = if (wasRevoked) stored.identities.withoutTokens() else stored.identities
        val identity = identities[session.identity] ?: SavedIdentity()
        save(owner, stored.copy(
            selectedIdentity = session.identity,
            identities = identities + (session.identity to identity.copy(
                token = session.token,
                // The portal can return the same token when the student signs in again.
                sessionRevision = UUID.randomUUID().toString(),
                label = session.label?.takeIf(String::isNotBlank) ?: identity.label,
            )),
        ))
        if (wasRevoked) setRevoked(owner, false)
        return true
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
        if (!identity.matches(session)) return null
        val snapshot = PortalWeekSnapshot(courses, updatedAt.toEpochMilli())
        save(owner, account.copy(identities = account.identities + (session.identity to identity.copy(
            weeks = identity.weeks + (week.monday.toString() to snapshot),
        ))))
        return snapshot
    }

    @Synchronized
    fun expireSession(owner: String, session: PortalSession): Boolean {
        if (isRevoked(owner)) return false
        val account = account(owner)
        val identity = account.identities[session.identity] ?: return false
        if (!identity.matches(session)) return false
        save(owner, account.copy(identities = account.identities + (session.identity to identity.withoutSession())))
        return true
    }

    @Synchronized
    fun removeIdentity(owner: String, identity: String): Boolean {
        val account = account(owner)
        if (identity !in account.identities) return false
        val remaining = account.identities - identity
        val selected = if (account.selectedIdentity == identity) remaining.keys.firstOrNull() else account.selectedIdentity
        save(owner, account.copy(selectedIdentity = selected, identities = remaining))
        invalidateLogins(owner)
        return true
    }

    @Synchronized
    fun clearTokens(owner: String) {
        invalidateLogins(owner)
        // Mark first so a temporary failure opening the encrypted store cannot restore an old session.
        setRevoked(owner, true)
        val account = account(owner)
        if (account.identities.values.none { it.token != null }) return
        save(owner, account.copy(identities = account.identities.withoutTokens()))
    }

    private fun account(owner: String): SavedAccount =
        read(owner)?.let { runCatching { gson.fromJson(it, SavedAccount::class.java) }.getOrNull() } ?: SavedAccount()

    private fun save(owner: String, account: SavedAccount) = write(owner, gson.toJson(account))

    private fun invalidateLogins(owner: String) {
        loginGenerations[owner] = (loginGenerations[owner] ?: 0L) + 1L
    }

    private fun Map<String, SavedIdentity>.withoutTokens() = mapValues { (_, identity) -> identity.withoutSession() }

    private data class SavedAccount(
        val selectedIdentity: String? = null,
        val identities: Map<String, SavedIdentity> = emptyMap(),
    )

    private data class SavedIdentity(
        val token: String? = null,
        val weeks: Map<String, PortalWeekSnapshot> = emptyMap(),
        val label: String? = null,
        val settings: ScheduleSettings? = null,
        val sessionRevision: String? = null,
    ) {
        fun matches(session: PortalSession) = token == session.token && sessionRevision == session.revision
        fun withoutSession() = copy(token = null, sessionRevision = null)
    }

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
