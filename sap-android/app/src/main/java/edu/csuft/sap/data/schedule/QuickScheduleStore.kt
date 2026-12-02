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
) {
    private val gson = Gson()

    @Synchronized
    fun selectedIdentity(owner: String): String? = account(owner).selectedIdentity

    @Synchronized
    fun session(owner: String): PortalSession? {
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
    fun termSettings(owner: String): Map<String, QuickTermSettings> {
        val account = account(owner)
        return account.identities[account.selectedIdentity]?.termSettings.orEmpty()
    }

    @Synchronized
    fun saveTermSettings(owner: String, termKey: String, settings: QuickTermSettings) {
        val account = account(owner)
        val identityKey = account.selectedIdentity ?: return
        val identity = account.identities[identityKey] ?: return
        val updated = identity.termSettings.orEmpty() + (termKey to settings.copy(
            totalWeeks = settings.effectiveTotalWeeks,
        ))
        save(owner, account.copy(
            identities = account.identities + (identityKey to identity.copy(termSettings = updated)),
        ))
    }

    @Synchronized
    fun saveSession(owner: String, session: PortalSession) {
        val account = account(owner)
        val identity = account.identities[session.identity] ?: SavedIdentity()
        save(owner, account.copy(
            selectedIdentity = session.identity,
            identities = account.identities + (session.identity to identity.copy(token = session.token)),
        ))
    }

    @Synchronized
    fun saveWeek(
        owner: String,
        session: PortalSession,
        week: PortalWeek,
        courses: List<PortalCourse>,
        updatedAt: Instant,
    ): PortalWeekSnapshot? {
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
        val account = account(owner)
        if (account.identities.values.none { it.token != null }) return
        save(owner, account.copy(identities = account.identities.mapValues { (_, identity) -> identity.copy(token = null) }))
    }

    private fun account(owner: String): SavedAccount =
        read(owner)?.let { runCatching { gson.fromJson(it, SavedAccount::class.java) }.getOrNull() } ?: SavedAccount()

    private fun save(owner: String, account: SavedAccount) = write(owner, gson.toJson(account))

    private data class SavedAccount(
        val selectedIdentity: String? = null,
        val identities: Map<String, SavedIdentity> = emptyMap(),
    )

    private data class SavedIdentity(
        val token: String? = null,
        val weeks: Map<String, PortalWeekSnapshot> = emptyMap(),
        val termSettings: Map<String, QuickTermSettings>? = null,
    )

    companion object {
        fun encrypted(context: Context): QuickScheduleStore {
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
                write = { owner, data -> prefs.edit().putString(owner, data).apply() },
            )
        }
    }
}
