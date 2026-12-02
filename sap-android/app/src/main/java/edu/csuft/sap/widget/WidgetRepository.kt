package edu.csuft.sap.widget

import android.content.Context
import com.google.gson.Gson
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.data.schedule.CourseTime
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.ProfileKind
import edu.csuft.sap.data.schedule.ScheduleRoot
import edu.csuft.sap.data.schedule.ScheduleStore
import edu.csuft.sap.data.schedule.WeekUtil
import edu.csuft.sap.data.schedule.nodeRanges
import edu.csuft.sap.data.schedule.visibleBase
import edu.csuft.sap.di.Graph
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** 小组件用的精简课程（无 Compose）。node 为节 1-12。 */
data class WidgetCourse(
    val day: Int,
    val startNode: Int,
    val endNode: Int,
    val name: String,
    val location: String,
    val teacher: String,
    val weeks: List<Int>,
    val colorIndex: Int,
    val weeksRaw: String? = null,
    val timing: CourseTime? = null,
) {
    fun occursInWeek(week: Int): Boolean = week > 0 && (week in weeks || (weeks.isEmpty() && WeekUtil.isUnrestricted(weeksRaw)))
}

/** 当前激活学号·激活课表的全量课程 + 当前周 + 开学日期（用于按任意日期算周次）。 */
data class WidgetData(
    val bound: Boolean,
    val profileName: String,
    val currentWeek: Int?,
    val courses: List<WidgetCourse>,
    val semesterStart: String? = null,
    val totalWeeks: Int = 20,
    val quickSchedule: QuickWidgetSchedule? = null,
)

/**
 * 桌面小组件的数据来源：直接读 App 写在 SharedPreferences 里的本地缓存（无需登录/网络）。
 * 复用 [ScheduleRoot] 等领域模型与 [WeekUtil]/[Periods]。
 * 注意：prefs 名与 key 必须与 ScheduleStore / AccountManager 保持一致。
 */
object WidgetRepository {

    private const val ACCOUNT_PREFS = "sap_account"
    private const val ACCOUNT_KEY = "active_account"
    private const val SESSION_PREFS = "sap_session"
    private const val SESSION_UID_KEY = "current_uid"
    private const val SCHEDULE_PREFS = "sap_schedule"
    private const val SCHEDULE_KEY = "root_v4"

    private val gson = Gson()

    fun load(context: Context): WidgetData {
        val owner = CurrentAccount.key
        if (MemberState.isQuickScheduleSelected(context, owner)) {
            val cache = runCatching { Graph.quickScheduleStore.cachedSchedule(owner) }.getOrNull()
            val quick = QuickWidgetSchedule(cache, Graph.academicCalendarRepository.cached(), Periods.current)
            val today = Instant.now().atZone(PORTAL_ZONE).toLocalDate()
            return WidgetData(true, "快速课表", quick.teachingWeek(today), emptyList(), quickSchedule = quick)
        }
        return loadLegacySchedule(context)
    }

    internal fun loadLegacySchedule(context: Context): WidgetData {
        Periods.load(context)
        val account = context.getSharedPreferences(ACCOUNT_PREFS, Context.MODE_PRIVATE)
            .getString(ACCOUNT_KEY, null)
            ?: return WidgetData(false, "", null, emptyList())
        val memberAccount = context.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)
            .getString(SESSION_UID_KEY, null)
            ?.takeIf { it.isNotBlank() }
            ?: "_"

        val json = context.getSharedPreferences(SCHEDULE_PREFS, Context.MODE_PRIVATE)
            .getString(SCHEDULE_KEY, null)
            ?: return WidgetData(true, "", null, emptyList())

        val root = try {
            gson.fromJson(json, ScheduleRoot::class.java)
        } catch (_: Exception) {
            null
        } ?: return WidgetData(true, "", null, emptyList())

        val data = root.accounts[ScheduleStore.accountStorageKey(memberAccount, account)]
            ?: return WidgetData(true, "", null, emptyList())
        val profile = data.profiles.firstOrNull { it.id == data.activeProfileId }
            ?: data.profiles.firstOrNull()
            ?: return WidgetData(true, "", null, emptyList())

        val currentWeek = WeekUtil.currentWeek(profile.settings.semesterStartDate)
        val out = ArrayList<WidgetCourse>()

        val base = when (profile.kind) {
            ProfileKind.TERM -> data.termCourses[profile.termValue].orEmpty()
            ProfileKind.CUSTOM -> profile.frozenCourses
        }
        for (c in profile.visibleBase(base)) for (nodes in c.nodeRanges()) {
            out.add(
                WidgetCourse(
                    day = c.day,
                    startNode = nodes.first,
                    endNode = nodes.last,
                    name = c.name,
                    location = c.location,
                    teacher = c.teacher,
                    weeks = WeekUtil.parseWeeks(c.weeksRaw),
                    weeksRaw = c.weeksRaw,
                    colorIndex = if (c.colorIndex > 0) c.colorIndex else colorIndexOf(c.name),
                ),
            )
        }
        for (c in profile.customCourses) {
            out.add(
                WidgetCourse(
                    day = c.day,
                    startNode = c.startNode,
                    endNode = c.endNode,
                    name = c.name,
                    location = c.location,
                    teacher = c.teacher,
                    weeks = c.weeks,
                    colorIndex = c.colorIndex,
                ),
            )
        }
        return WidgetData(true, profile.name, currentWeek, out, profile.settings.semesterStartDate, profile.settings.totalWeeks.coerceAtLeast(1))
    }

    internal fun dateTime(data: WidgetData, instant: Instant = Instant.now()): LocalDateTime =
        LocalDateTime.ofInstant(instant, if (data.quickSchedule != null) PORTAL_ZONE else ZoneId.systemDefault())

    internal fun teachingWeek(data: WidgetData, date: LocalDate): Int? =
        if (data.quickSchedule != null) data.quickSchedule.teachingWeek(date)
        else WeekUtil.currentWeek(data.semesterStart, date)

    internal fun isDateSynced(data: WidgetData, date: LocalDate): Boolean =
        data.quickSchedule?.isSynced(date) ?: true

    /** 指定日期（按该日所在周生效）的课。 */
    fun coursesOn(data: WidgetData, date: LocalDate): List<WidgetCourse> =
        coursesOn(data, date, dateTime(data).toLocalDate())

    internal fun coursesOn(data: WidgetData, date: LocalDate, today: LocalDate): List<WidgetCourse> {
        data.quickSchedule?.let { return it.coursesOn(date, today) }
        val dow = date.dayOfWeek.value // 1=周一 … 7=周日
        // 没有开学日期或日期仍在开学日前，无法确认课程周次；此时必须返回空，
        // 否则“每周课”会被误当成本周课程，提醒会提前触发。
        val week = WeekUtil.currentWeek(data.semesterStart, date) ?: return emptyList()
        if (week > data.totalWeeks) return emptyList()
        return data.courses
            .filter { it.day == dow && it.occursInWeek(week) }
            .sortedBy { it.startNode }
    }

    /** 今日正在上的课，否则下一节；都没有返回 null。 */
    internal fun nextClass(list: List<WidgetCourse>, now: LocalTime): WidgetCourse? {
        list.firstOrNull { c ->
            val s = startTime(c); val e = endTime(c)
            s != null && e != null && !now.isBefore(s) && now.isBefore(e)
        }?.let { return it }
        return list.mapNotNull { c -> startTime(c)?.let { it to c } }
            .filter { it.first.isAfter(now) }
            .minByOrNull { it.first }?.second
    }

    fun startTime(c: WidgetCourse): LocalTime? = courseTime(c).start

    fun endTime(c: WidgetCourse): LocalTime? = courseTime(c).end

    fun startTimeLabel(c: WidgetCourse): String = startTime(c)?.toString() ?: ""

    fun timeRangeLabel(c: WidgetCourse, separator: String = "-"): String =
        listOfNotNull(startTime(c), endTime(c)).distinct().joinToString(separator)

    internal fun courseTime(c: WidgetCourse) = c.timing ?: CourseTime.fromPeriods(c.startNode, c.endNode)
}
