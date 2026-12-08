package edu.csuft.sap.ui.schedule

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.defaultQuickScheduleSettings
import edu.csuft.sap.ui.theme.SapPalette
import edu.csuft.sap.ui.theme.ThemeState
import java.time.LocalDate

/** 两条入口（及非教务快捷磁贴）共享的通用个性化状态。 */
internal object PersonalizationState {
    private const val PREFS = "sap_personalization"
    private const val WEEK_LAYOUT = "week_layout"

    var layout by mutableStateOf(WeekLayout.Grid)
        private set
    var palette by mutableStateOf(SapPalette.Forest)
        private set
    var customAccent by mutableStateOf<Color?>(null)
        private set

    val effectiveAccent: Color
        get() = customAccent ?: palette.accent

    val summaryLabel: String
        get() = "${layout.label} · ${paletteLabel(palette)}"

    fun syncFromLoadedAccent(loadedAccent: Color) {
        customAccent = loadedAccent.takeUnless { it == palette.accent }
    }

    fun loadLayout(context: Context) {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(WEEK_LAYOUT, null)
        layout = WeekLayout.fromPreference(saved)
    }

    fun selectLayout(context: Context?, next: WeekLayout) {
        if (layout == next) return
        context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()
            ?.putString(WEEK_LAYOUT, next.preferenceId)?.apply()
        layout = next
    }

    fun selectPalette(context: Context?, next: SapPalette) {
        if (next != palette) {
            palette = next
            customAccent = null
            if (context != null) ThemeState.setAccent(context, next.accent)
        }
    }

    fun selectCustomAccent(context: Context?, color: Color) {
        customAccent = color
        if (context != null) ThemeState.setAccent(context, color)
    }

    fun resetGeneral(context: Context?) {
        selectLayout(context, WeekLayout.Grid)
        palette = SapPalette.Forest
        customAccent = null
        if (context != null) ThemeState.setAccent(context, SapPalette.Forest.accent)
    }

    internal fun resetForTest() {
        layout = WeekLayout.Grid
        palette = SapPalette.Forest
        customAccent = null
    }
}

/** 个性化页所需的实时预览与可编辑范围上下文。 */
internal data class PersonalizationPreviewContext(
    val settings: ScheduleSettings,
    val courses: List<DisplayCourse>,
    val selectedWeek: Int,
    val fixedWeekStart: LocalDate? = null,
    val periods: List<Period> = Periods.current,
    val previewSource: PersonalizationPreviewSource,
    val highlightedCourseIds: Set<String> = emptySet(),
    val canEditAppearance: Boolean,
    val contextDetail: String? = null,
)

/**
 * 标准课表模式（教务 / Web / 班级）的实时预览解析：
 * - 无有效课表（activeProfileId == null）：明确显示示例，隐藏当前课表外观，通用设置仍可访问。
 * - 有有效课表且当前浏览周有可见课：按当前浏览周展示真实课程。
 * - 有有效课表但当前浏览周无课：保留真实空周，绝不回退为示例。
 */
internal fun resolveStandardPersonalizationContext(
    state: ScheduleViewModel.UiState,
    browsedWeek: Int = state.selectedWeek,
): PersonalizationPreviewContext {
    val week = browsedWeek.coerceIn(1, state.settings.totalWeeks.coerceAtLeast(1))
    if (state.activeProfileId == null) {
        return PersonalizationPreviewContext(
            settings = state.settings,
            courses = emptyList(),
            selectedWeek = week,
            previewSource = PersonalizationPreviewSource.Example,
            canEditAppearance = false,
            contextDetail = "当前缺少可预览课表",
        )
    }
    val hasThisWeekCourse = state.display.any { it.occursInWeek(week) }
    val hasVisibleCourse = hasThisWeekCourse || (state.settings.showNonWeek && state.display.isNotEmpty())
    return PersonalizationPreviewContext(
        settings = state.settings,
        courses = state.display,
        selectedWeek = week,
        previewSource = if (hasVisibleCourse) {
            PersonalizationPreviewSource.Schedule
        } else {
            PersonalizationPreviewSource.Empty
        },
        canEditAppearance = true,
        contextDetail = "第 $week 周",
    )
}

/**
 * 快速课表模式的实时预览解析：
 * - 未登录学生账号（owner == null || identity == null）：明确显示示例，通用设置仍可访问。
 * - 当前浏览周已有门户或自建课程：展示当前浏览周真实课程与变更标识。
 * - 当前浏览周已同步（snapshot != null）但 0 节课：保留真实空周。
 * - 当前浏览周尚未同步且无自建课：明确标注示例课表，同时保留当前学生外观设置入口。
 */
internal fun resolveQuickPersonalizationContext(
    owner: String?,
    state: QuickScheduleWeeks.State,
    presentation: QuickWeekPresentation,
): PersonalizationPreviewContext {
    if (owner == null || state.identity == null) {
        return PersonalizationPreviewContext(
            settings = defaultQuickScheduleSettings,
            courses = emptyList(),
            selectedWeek = 1,
            fixedWeekStart = null,
            periods = presentation.periods,
            previewSource = PersonalizationPreviewSource.Example,
            canEditAppearance = false,
            contextDetail = "当前缺少可预览课表",
        )
    }
    val weekLabel = when {
        state.calendar.hasCalendar && state.calendar.inTermRange && state.calendar.teachingWeek != null ->
            "第 ${state.calendar.teachingWeek} 周"
        else -> null
    }
    val source = when {
        presentation.placed.isNotEmpty() -> PersonalizationPreviewSource.Schedule
        state.snapshot != null -> PersonalizationPreviewSource.Empty
        else -> PersonalizationPreviewSource.Example
    }
    val detail = when (source) {
        PersonalizationPreviewSource.Example -> "当前周尚未同步"
        else -> weekLabel
    }
    return PersonalizationPreviewContext(
        settings = presentation.settings,
        courses = if (source == PersonalizationPreviewSource.Schedule) presentation.placed else emptyList(),
        selectedWeek = presentation.customWeekDisplay.editorWeek,
        fixedWeekStart = state.week.monday,
        periods = presentation.periods,
        previewSource = source,
        highlightedCourseIds = presentation.highlightedCourseIds,
        canEditAppearance = true,
        contextDetail = detail,
    )
}

/** 课表设置页内的子路由，保证顶部返回与系统返回逐级回退。 */
internal enum class ScheduleSettingsSubRoute {
    None,
    Switcher,
    PeriodTimes,
    Personalization,
}

/** 返回上一级子路由；已在课表设置根部时返回 null（退出回课表页）。 */
internal fun resolveScheduleSettingsBack(current: ScheduleSettingsSubRoute): ScheduleSettingsSubRoute? =
    when (current) {
        ScheduleSettingsSubRoute.None -> null
        ScheduleSettingsSubRoute.Switcher,
        ScheduleSettingsSubRoute.PeriodTimes,
        ScheduleSettingsSubRoute.Personalization -> ScheduleSettingsSubRoute.None
    }

/** 修改开学日期时才重置手动选周；修改个性化/课表外观必须保留当前浏览周。 */
internal fun shouldResetPickedWeekOnSettingsSave(
    previous: ScheduleSettings,
    updated: ScheduleSettings,
): Boolean = previous.semesterStartDate != updated.semesterStartDate
