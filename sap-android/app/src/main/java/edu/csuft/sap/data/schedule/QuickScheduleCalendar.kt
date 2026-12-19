package edu.csuft.sap.data.schedule

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

internal data class QuickTermSettings(
    val manualStartDate: String? = null,
    val totalWeeks: Int = DEFAULT_TOTAL_WEEKS,
) {
    val effectiveTotalWeeks: Int get() = totalWeeks.coerceIn(MIN_TOTAL_WEEKS, MAX_TOTAL_WEEKS)

    companion object {
        const val DEFAULT_TOTAL_WEEKS = 20
        const val MIN_TOTAL_WEEKS = 10
        const val MAX_TOTAL_WEEKS = 30
    }
}

internal data class QuickTermOption(
    val value: String,
    val label: String,
    val current: Boolean,
)

internal data class QuickCalendarDisplay(
    val terms: List<QuickTermOption> = emptyList(),
    val selectedTerm: String? = null,
    val termLabel: String? = null,
    val startDate: LocalDate? = null,
    val isManualStartDate: Boolean = false,
    val totalWeeks: Int = QuickTermSettings.DEFAULT_TOTAL_WEEKS,
    val teachingWeek: Int? = null,
    val currentTeachingWeek: Int? = null,
    val nextTermStart: LocalDate? = null,
) {
    val hasCalendar: Boolean get() = startDate != null
    val inTermRange: Boolean get() = teachingWeek != null && teachingWeek in 1..totalWeeks
}

/** 结合共享校历与个人学期设置（手动开学日、总周数），计算快速课表的学期与教学周定位。 */
internal object QuickScheduleCalendar {
    const val MANUAL_TERM_KEY = "__manual__"

    fun resolve(
        sharedCalendar: Map<String, String>,
        personalSettings: Map<String, QuickTermSettings>,
        selectedTerm: String?,
        week: PortalWeek,
        today: LocalDate,
    ): QuickCalendarDisplay {
        val termStarts = (sharedCalendar.keys + personalSettings.keys)
            .filter(TermUtil::isTerm)
            .mapNotNull { term -> effectiveStartDate(term, sharedCalendar, personalSettings)?.let { term to it } }
            .toMap()
        val currentTerm = termForWeek(termStarts, weekContaining(today))
        val legacySettings = personalSettings[MANUAL_TERM_KEY]
        val termSettings = if (currentTerm != null && currentTerm !in personalSettings && legacySettings != null) {
            personalSettings + (currentTerm to legacySettings)
        } else personalSettings
        val starts = termStarts.mapValues { (term, start) ->
            WeekUtil.parseDate(termSettings[term]?.manualStartDate) ?: start
        }
        val activeTerm = selectedTerm?.takeIf { it in starts } ?: termForWeek(starts, week)
        val personal = if (activeTerm == null) legacySettings else termSettings[activeTerm]
        val manualStart = WeekUtil.parseDate(personal?.manualStartDate)
        val startDate = activeTerm?.let(starts::get) ?: manualStart
        val totalWeeks = effectiveTotalWeeks(personal)
        val nextTermStart = startDate?.let { start ->
            starts.values.asSequence()
                .map(::mondayOf)
                .filter { it.isAfter(mondayOf(start)) }
                .minOrNull()
        }

        val teachingWeek = startDate?.let { teachingWeekOf(it, week) }
        val currentTeachingWeek = startDate?.let { teachingWeekOf(it, weekContaining(today)) }
        val options = starts.keys.sortedDescending().map { term ->
            QuickTermOption(
                value = term,
                label = TermUtil.label(term),
                current = term == currentTerm,
            )
        }
        return QuickCalendarDisplay(
            terms = options,
            selectedTerm = activeTerm,
            termLabel = activeTerm?.let(TermUtil::label),
            startDate = startDate,
            isManualStartDate = manualStart != null,
            totalWeeks = totalWeeks,
            teachingWeek = teachingWeek,
            currentTeachingWeek = currentTeachingWeek,
            nextTermStart = nextTermStart,
        )
    }

    fun targetWeekForTerm(
        sharedCalendar: Map<String, String>,
        personalSettings: Map<String, QuickTermSettings>,
        term: String,
        today: LocalDate,
    ): PortalWeek? {
        val calendar = resolve(sharedCalendar, personalSettings, term, weekContaining(today), today)
        if (calendar.selectedTerm != term) return null
        val startDate = calendar.startDate ?: return null
        val currentWeek = teachingWeekOf(startDate, weekContaining(today))
        val targetTeachingWeek = currentWeek.coerceIn(1, calendar.totalWeeks)
        return weekForTeachingWeek(startDate, targetTeachingWeek)
    }

    fun weekForTeachingWeek(startDate: LocalDate, teachingWeek: Int): PortalWeek {
        val startMonday = mondayOf(startDate)
        return PortalWeek(startMonday.plusWeeks((teachingWeek.coerceAtLeast(1) - 1).toLong()))
    }

    fun settingsKeyFor(selectedTerm: String?): String = selectedTerm ?: MANUAL_TERM_KEY

    private fun effectiveStartDate(
        term: String,
        sharedCalendar: Map<String, String>,
        personalSettings: Map<String, QuickTermSettings>,
    ): LocalDate? = WeekUtil.parseDate(personalSettings[term]?.manualStartDate)
        ?: WeekUtil.parseDate(sharedCalendar[term])

    private fun termForWeek(
        starts: Map<String, LocalDate>,
        week: PortalWeek,
    ): String? {
        val byStart = compareBy<Map.Entry<String, LocalDate>> { mondayOf(it.value) }.thenBy { it.key }
        return starts.entries.filter { mondayOf(it.value) <= week.monday }.maxWithOrNull(byStart)?.key
            ?: starts.entries.minWithOrNull(byStart)?.key
    }

    private fun effectiveTotalWeeks(personal: QuickTermSettings?): Int =
        personal?.effectiveTotalWeeks ?: QuickTermSettings.DEFAULT_TOTAL_WEEKS

    fun teachingWeekOf(startDate: LocalDate, week: PortalWeek): Int =
        ChronoUnit.WEEKS.between(mondayOf(startDate), week.monday).toInt() + 1

    private fun weekContaining(date: LocalDate): PortalWeek = PortalWeek(mondayOf(date))

    private fun mondayOf(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
}
