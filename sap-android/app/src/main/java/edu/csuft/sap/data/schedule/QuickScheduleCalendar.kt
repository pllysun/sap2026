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
        val termKeys = availableTerms(sharedCalendar, personalSettings)
        val currentTerm = detectCurrentTerm(termKeys, sharedCalendar, personalSettings, today)
        val activeTerm = selectedTerm?.takeIf { it in termKeys } ?: currentTerm
        val personal = activeTerm?.let { personalSettings[it] }
            ?: if (activeTerm == null || activeTerm == currentTerm) personalSettings[MANUAL_TERM_KEY] else null
        val manualStart = WeekUtil.parseDate(personal?.manualStartDate)
        val sharedStart = activeTerm?.let { WeekUtil.parseDate(sharedCalendar[it]) }
        val startDate = manualStart ?: sharedStart
        val totalWeeks = effectiveTotalWeeks(personal)
        val nextTermStart = startDate?.let { start ->
            termKeys.asSequence().filter { it != activeTerm }
                .mapNotNull { effectiveStartDate(it, sharedCalendar, personalSettings) }
                .map(::mondayOf)
                .filter { it.isAfter(mondayOf(start)) }
                .minOrNull()
        }

        val teachingWeek = startDate?.let { teachingWeekOf(it, week) }
        val currentTeachingWeek = startDate?.let { teachingWeekOf(it, weekContaining(today)) }
        val options = termKeys.map { term ->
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
        val startDate = effectiveStartDate(term, sharedCalendar, personalSettings) ?: return null
        val totalWeeks = effectiveTotalWeeks(personalSettings[term])
        val currentWeek = teachingWeekOf(startDate, weekContaining(today))
        val targetTeachingWeek = currentWeek.coerceIn(1, totalWeeks)
        return weekForTeachingWeek(startDate, targetTeachingWeek)
    }

    fun weekForTeachingWeek(startDate: LocalDate, teachingWeek: Int): PortalWeek {
        val startMonday = mondayOf(startDate)
        return PortalWeek(startMonday.plusWeeks((teachingWeek.coerceAtLeast(1) - 1).toLong()))
    }

    fun settingsKeyFor(selectedTerm: String?): String = selectedTerm ?: MANUAL_TERM_KEY

    private fun availableTerms(
        sharedCalendar: Map<String, String>,
        personalSettings: Map<String, QuickTermSettings>,
    ): List<String> = (sharedCalendar.keys + personalSettings.keys)
        .filter { TermUtil.isTerm(it) && effectiveStartDate(it, sharedCalendar, personalSettings) != null }
        .distinct()
        .sortedDescending()

    private fun effectiveStartDate(
        term: String,
        sharedCalendar: Map<String, String>,
        personalSettings: Map<String, QuickTermSettings>,
    ): LocalDate? = WeekUtil.parseDate(personalSettings[term]?.manualStartDate)
        ?: WeekUtil.parseDate(sharedCalendar[term])

    private fun detectCurrentTerm(
        termKeys: List<String>,
        sharedCalendar: Map<String, String>,
        personalSettings: Map<String, QuickTermSettings>,
        today: LocalDate,
    ): String? {
        if (termKeys.isEmpty()) return null
        val todayWeek = weekContaining(today)
        val ongoing = termKeys.firstOrNull { term ->
            val start = effectiveStartDate(term, sharedCalendar, personalSettings) ?: return@firstOrNull false
            val total = effectiveTotalWeeks(personalSettings[term])
            teachingWeekOf(start, todayWeek) in 1..total
        }
        if (ongoing != null) return ongoing
        val started = termKeys.firstOrNull { term ->
            val start = effectiveStartDate(term, sharedCalendar, personalSettings) ?: return@firstOrNull false
            !mondayOf(start).isAfter(todayWeek.monday)
        }
        return started ?: termKeys.last()
    }

    private fun effectiveTotalWeeks(personal: QuickTermSettings?): Int =
        personal?.effectiveTotalWeeks ?: QuickTermSettings.DEFAULT_TOTAL_WEEKS

    internal fun teachingWeekOf(startDate: LocalDate, week: PortalWeek): Int =
        ChronoUnit.WEEKS.between(mondayOf(startDate), week.monday).toInt() + 1

    private fun weekContaining(date: LocalDate): PortalWeek = PortalWeek(mondayOf(date))

    private fun mondayOf(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
}
