package edu.csuft.sap.data.schedule

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import java.time.Instant
import java.util.UUID

internal val defaultQuickScheduleSettings = ScheduleSettings(showWeekend = true)

internal fun ScheduleSettings.withDefaultQuickAppearance(): ScheduleSettings =
    withDefaultPersonalization(defaultQuickScheduleSettings).copy(
        weekStartSunday = defaultQuickScheduleSettings.weekStartSunday,
        showNowLine = defaultQuickScheduleSettings.showNowLine,
        periodsPerDay = defaultQuickScheduleSettings.periodsPerDay,
    )

internal data class PortalWeekSnapshot(
    val courses: List<PortalCourse>,
    val updatedAtMillis: Long,
    // Indices refer to courses in this snapshot. Null also covers caches saved by older versions.
    val changedCourseIndices: Set<Int>? = null,
)

internal data class QuickScheduleCache(
    val identity: String,
    val reminderRevision: Long,
    val weeks: Map<String, PortalWeekSnapshot>,
    val overrides: Map<String, List<PortalCourseOverride>>,
    val customCourses: List<CustomCourse>,
    val termSettings: Map<String, QuickTermSettings>,
    val periodTimes: List<Period>?,
)

/** Stores the portal token and week snapshots under the SAP account and portal identity. */
internal class QuickScheduleStore(
    private val read: (String) -> String?,
    private val write: (String, String) -> Unit,
    private val isRevoked: (String) -> Boolean,
    private val setRevoked: (String, Boolean) -> Unit,
    private val onScheduleChanged: (String) -> Unit = {},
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
            val label = saved.label?.takeIf(String::isNotBlank)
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
        if (account.selectedIdentity != identity) {
            save(owner, account.copy(selectedIdentity = identity), scheduleChanged = true)
        }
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
    fun cachedSchedule(owner: String): QuickScheduleCache? {
        val account = account(owner)
        val identity = account.selectedIdentity ?: return null
        val saved = account.identities[identity] ?: return null
        return QuickScheduleCache(
            identity, account.reminderRevision, saved.weeks, saved.overrides.orEmpty(), saved.customCourses.orEmpty(),
            saved.termSettings.orEmpty(), saved.periodTimes,
        )
    }

    @Synchronized
    fun matchesReminderSchedule(owner: String, identity: String, revision: Long): Boolean {
        val account = account(owner)
        return account.selectedIdentity == identity && account.reminderRevision == revision
    }

    @Synchronized
    fun settings(owner: String, identity: String): ScheduleSettings? =
        account(owner).identities[identity]?.settings

    @Synchronized
    fun saveSettings(owner: String, identity: String, settings: ScheduleSettings): Boolean {
        val account = account(owner)
        val saved = account.identities[identity] ?: return false
        if (saved.settings != settings) {
            save(owner, account.copy(identities = account.identities + (identity to saved.copy(settings = settings))))
        }
        return true
    }

    @Synchronized
    fun periodTimes(owner: String, identity: String): List<Period>? =
        account(owner).identities[identity]?.periodTimes

    @Synchronized
    fun savePeriodTimes(owner: String, identity: String, periods: List<Period>) {
        val account = account(owner)
        val saved = account.identities[identity] ?: return
        if (saved.periodTimes == periods) return
        save(
            owner, account.copy(identities = account.identities + (identity to saved.copy(periodTimes = periods))),
            scheduleChanged = identity == account.selectedIdentity,
        )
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
        if (updated == identity.termSettings) return
        save(owner, account.copy(
            identities = account.identities + (identityKey to identity.copy(termSettings = updated)),
        ), scheduleChanged = true)
    }

    @Synchronized
    fun overrides(owner: String, week: PortalWeek): List<PortalCourseOverride> {
        val account = account(owner)
        return account.identities[account.selectedIdentity]?.overrides?.get(week.monday.toString()).orEmpty()
    }

    @Synchronized
    fun saveOverride(
        owner: String,
        week: PortalWeek,
        target: PortalCourse,
        edit: PortalCourseEdit,
    ): List<PortalCourseOverride> = mutateOverrides(owner, week) { existing, base ->
        upsertPortalOverride(existing, target, edit = edit, hidden = false, currentBase = base)
    }

    @Synchronized
    fun hideCourse(
        owner: String,
        week: PortalWeek,
        target: PortalCourse,
    ): List<PortalCourseOverride> = mutateOverrides(owner, week) { existing, base ->
        upsertPortalOverride(existing, target, edit = null, hidden = true, currentBase = base)
    }

    @Synchronized
    fun restoreCourse(
        owner: String,
        week: PortalWeek,
        target: PortalCourse,
    ): List<PortalCourseOverride> = mutateOverrides(owner, week) { existing, base ->
        removePortalOverride(existing, target, currentBase = base)
    }

    @Synchronized
    fun restoreWeek(owner: String, week: PortalWeek): List<PortalCourseOverride> =
        mutateOverrides(owner, week) { _, _ -> emptyList() }

    @Synchronized
    fun customCourses(owner: String): List<CustomCourse> {
        val account = account(owner)
        return account.identities[account.selectedIdentity]?.customCourses.orEmpty()
    }

    @Synchronized
    fun copies(owner: String, expectedIdentity: String): List<QuickScheduleCopy> {
        val account = account(owner)
        return account.identities[expectedIdentity].takeIf { account.selectedIdentity == expectedIdentity }
            ?.copies.orEmpty()
    }

    @Synchronized
    fun prepareCopy(
        owner: String,
        expectedIdentity: String,
        calendar: QuickCalendarDisplay,
        displayedWeek: PortalWeek,
        anchorWeek: PortalWeek,
    ): QuickScheduleCopy? {
        val account = account(owner)
        if (account.selectedIdentity != expectedIdentity) return null
        val identity = account.identities[expectedIdentity] ?: return null
        return buildQuickScheduleCopy(
            calendar, displayedWeek, anchorWeek,
            identity.weeks, identity.overrides.orEmpty(), identity.customCourses.orEmpty(),
            identity.periodTimes ?: Periods.current,
        )
    }

    @Synchronized
    fun saveCopy(owner: String, expectedIdentity: String, copy: QuickScheduleCopy): List<QuickScheduleCopy>? =
        mutateCopies(owner, expectedIdentity) { current ->
            if (current.any { it.id == copy.id }) current else listOf(copy) + current
        }

    @Synchronized
    fun updateCopyCourse(
        owner: String,
        expectedIdentity: String,
        copyId: String,
        monday: String,
        courseId: String,
        course: CustomCourse?,
    ): List<QuickScheduleCopy>? = mutateCopies(owner, expectedIdentity) { current ->
        val copy = current.firstOrNull { it.id == copyId } ?: return@mutateCopies null
        val week = copy.weeks.firstOrNull { it.monday == monday } ?: return@mutateCopies null
        val previous = week.courses.firstOrNull { it.course.id == courseId }
        val updatedCourses = if (course == null) {
            week.courses.filterNot { it.course.id == courseId }
        } else {
            val oldSlot = previous?.course
            val sameSlot = oldSlot != null && oldSlot.day == course.day &&
                oldSlot.startNode == course.startNode && oldSlot.endNode == course.endNode
            val updated = QuickScheduleCopyCourse(
                course.copy(id = courseId, weeks = emptyList()),
                previous?.portalTime?.takeIf { sameSlot },
            )
            if (previous == null) week.courses + updated else week.courses.map {
                if (it === previous) updated else it
            }
        }
        val updatedCopy = copy.copy(weeks = copy.weeks.map {
            if (it.monday == monday) it.copy(courses = updatedCourses) else it
        })
        current.map { if (it.id == copyId) updatedCopy else it }
    }

    private fun mutateCopies(
        owner: String,
        expectedIdentity: String,
        transform: (List<QuickScheduleCopy>) -> List<QuickScheduleCopy>?,
    ): List<QuickScheduleCopy>? {
        val account = account(owner)
        if (account.selectedIdentity != expectedIdentity) return null
        val identity = account.identities[expectedIdentity] ?: return null
        val updated = transform(identity.copies.orEmpty()) ?: return null
        save(owner, account.copy(identities = account.identities + (expectedIdentity to identity.copy(copies = updated))))
        return updated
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
        if (updated != identity.customCourses.orEmpty()) {
            save(owner, account.copy(
                identities = identities + (identityKey to identity.copy(customCourses = updated)),
            ), scheduleChanged = true)
        }
        return updated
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
        ), scheduleChanged = stored.selectedIdentity != session.identity)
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
        val weekKey = week.monday.toString()
        val previous = identity.weeks[weekKey]?.courses
        val changedIndices = changedPortalCourseIndices(previous.orEmpty(), courses).takeIf { it.isNotEmpty() }
        val snapshot = PortalWeekSnapshot(courses, updatedAt.toEpochMilli(), changedIndices)
        val changed = account.selectedIdentity == session.identity && previous != courses
        save(owner, account.copy(identities = account.identities + (session.identity to identity.copy(
            weeks = identity.weeks + (weekKey to snapshot),
        ))), scheduleChanged = changed)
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
        save(owner, account.copy(selectedIdentity = selected, identities = remaining),
            scheduleChanged = account.selectedIdentity == identity)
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

    private fun mutateOverrides(
        owner: String,
        week: PortalWeek,
        transform: (existing: List<PortalCourseOverride>, base: List<PortalCourse>) -> List<PortalCourseOverride>,
    ): List<PortalCourseOverride> {
        val account = account(owner)
        val identityId = account.selectedIdentity ?: return emptyList()
        val identity = account.identities[identityId] ?: return emptyList()
        val weekKey = week.monday.toString()
        val allOverrides = identity.overrides.orEmpty()
        val existing = allOverrides[weekKey].orEmpty()
        val base = identity.weeks[weekKey]?.courses.orEmpty()
        val updated = transform(existing, base)
        val nextOverrides = if (updated.isEmpty()) allOverrides - weekKey else allOverrides + (weekKey to updated)
        if (nextOverrides != allOverrides) {
            save(owner, account.copy(identities = account.identities + (identityId to identity.copy(
                overrides = nextOverrides,
            ))), scheduleChanged = true)
        }
        return updated
    }

    private fun account(owner: String): SavedAccount =
        read(owner)?.let { runCatching { gson.fromJson(it, SavedAccount::class.java) }.getOrNull() } ?: SavedAccount()

    private fun save(owner: String, account: SavedAccount, scheduleChanged: Boolean = false) {
        val saved = if (scheduleChanged) account.copy(reminderRevision = account.reminderRevision + 1) else account
        write(owner, gson.toJson(saved))
        if (scheduleChanged) onScheduleChanged(owner)
    }

    private fun invalidateLogins(owner: String) {
        loginGenerations[owner] = (loginGenerations[owner] ?: 0L) + 1L
    }

    private fun Map<String, SavedIdentity>.withoutTokens() = mapValues { (_, identity) -> identity.withoutSession() }

    private data class SavedAccount(
        val selectedIdentity: String? = null,
        val reminderRevision: Long = 0,
        val identities: Map<String, SavedIdentity> = emptyMap(),
    )

    private data class SavedIdentity(
        val token: String? = null,
        val weeks: Map<String, PortalWeekSnapshot> = emptyMap(),
        val termSettings: Map<String, QuickTermSettings>? = null,
        val overrides: Map<String, List<PortalCourseOverride>>? = emptyMap(),
        val customCourses: List<CustomCourse>? = null,
        val settings: ScheduleSettings? = null,
        val periodTimes: List<Period>? = null,
        val label: String? = null,
        val copies: List<QuickScheduleCopy>? = null,
        val sessionRevision: String? = null,
    ) {
        fun matches(session: PortalSession) = token == session.token && sessionRevision == session.revision
        fun withoutSession() = copy(token = null, sessionRevision = null)
    }

    companion object {
        fun encrypted(
            context: Context,
            onScheduleChanged: (String) -> Unit = {},
        ): QuickScheduleStore {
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
                onScheduleChanged = onScheduleChanged,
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
