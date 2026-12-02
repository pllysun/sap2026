package edu.csuft.sap.data.schedule

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickScheduleCalendarTest {
    private val sharedCalendar = mapOf(
        "2025-2026-2" to "2026-02-23",
        "2026-2027-1" to "2026-08-31",
        "2026-2027-2" to "2027-02-22",
    )

    @Test fun sharedCalendarResolvesCurrentTermTeachingWeekAndTargetWeeksOnTermSwitch() {
        val today = LocalDate.of(2026, 12, 1) // 2026-2027-1 第 14 周（周一 2026-11-30）
        val currentPortalWeek = PortalWeek(LocalDate.of(2026, 11, 30))

        val current = QuickScheduleCalendar.resolve(
            sharedCalendar = sharedCalendar,
            personalSettings = emptyMap(),
            selectedTerm = null,
            week = currentPortalWeek,
            today = today,
        )

        assertEquals(listOf("2026-2027-2", "2026-2027-1", "2025-2026-2"), current.terms.map { it.value })
        assertEquals("2026-2027-1", current.selectedTerm)
        assertEquals("2026-2027 第1学期", current.termLabel)
        assertEquals(14, current.teachingWeek)
        assertEquals(14, current.currentTeachingWeek)
        assertEquals(20, current.totalWeeks)
        assertEquals(LocalDate.of(2026, 8, 31), current.startDate)
        assertFalse(current.isManualStartDate)

        // 切到未开始的未来学期 → 定位到该学期第 1 周
        assertEquals(
            PortalWeek(LocalDate.of(2027, 2, 22)),
            QuickScheduleCalendar.targetWeekForTerm(sharedCalendar, emptyMap(), "2026-2027-2", today),
        )
        // 切到已结束的过去学期 → 定位到该学期最后一周（第 20 周 = 2026-02-23 + 19 周 = 2026-07-06）
        assertEquals(
            PortalWeek(LocalDate.of(2026, 7, 6)),
            QuickScheduleCalendar.targetWeekForTerm(sharedCalendar, emptyMap(), "2025-2026-2", today),
        )
        // 切回进行中的当前学期 → 定位到本周
        assertEquals(
            PortalWeek(LocalDate.of(2026, 11, 30)),
            QuickScheduleCalendar.targetWeekForTerm(sharedCalendar, emptyMap(), "2026-2027-1", today),
        )
    }

    @Test fun manualStartDateAndTotalWeeksOverrideSharedCalendarAndWorkWithoutSharedCalendar() {
        val today = LocalDate.of(2026, 12, 1)
        val week = PortalWeek(LocalDate.of(2026, 11, 30))

        // 手动覆盖共享校历开学日（周三 2026-09-09 对齐到该周周一 2026-09-07）与总周数 12 周
        val overridden = mapOf("2026-2027-1" to QuickTermSettings(manualStartDate = "2026-09-09", totalWeeks = 12))
        val withOverride = QuickScheduleCalendar.resolve(sharedCalendar, overridden, "2026-2027-1", week, today)

        assertEquals(LocalDate.of(2026, 9, 9), withOverride.startDate)
        assertEquals(true, withOverride.isManualStartDate)
        assertEquals(12, withOverride.totalWeeks)
        assertEquals(13, withOverride.teachingWeek) // 2026-09-07 起第 13 周，超出 12 周
        assertFalse(withOverride.inTermRange)
        // 切换该学期时，因为已超过 12 周，定位到第 12 周（2026-09-07 + 11 周 = 2026-11-23）
        assertEquals(
            PortalWeek(LocalDate.of(2026, 11, 23)),
            QuickScheduleCalendar.targetWeekForTerm(sharedCalendar, overridden, "2026-2027-1", today),
        )

        // 无共享校历时，手动设置开学日与总周数仍可计算教学周
        val manualOnly = mapOf(
            QuickScheduleCalendar.MANUAL_TERM_KEY to QuickTermSettings(manualStartDate = "2026-09-07", totalWeeks = 18),
        )
        val withoutShared = QuickScheduleCalendar.resolve(emptyMap(), manualOnly, null, week, today)
        assertEquals(emptyList<QuickTermOption>(), withoutShared.terms)
        assertEquals(null, withoutShared.selectedTerm)
        assertEquals(LocalDate.of(2026, 9, 7), withoutShared.startDate)
        assertEquals(true, withoutShared.isManualStartDate)
        assertEquals(18, withoutShared.totalWeeks)
        assertEquals(13, withoutShared.teachingWeek)
        assertEquals(true, withoutShared.inTermRange)
    }

    @Test fun missingCalendarAndManualStartDateFallsBackToPortalDates() {
        val today = LocalDate.of(2026, 12, 1)
        val week = PortalWeek(LocalDate.of(2026, 11, 30))

        val missing = QuickScheduleCalendar.resolve(
            sharedCalendar = emptyMap(),
            personalSettings = emptyMap(),
            selectedTerm = null,
            week = week,
            today = today,
        )

        assertEquals(emptyList<QuickTermOption>(), missing.terms)
        assertEquals(null, missing.selectedTerm)
        assertEquals(null, missing.termLabel)
        assertEquals(null, missing.startDate)
        assertEquals(null, missing.teachingWeek)
        assertEquals(null, missing.currentTeachingWeek)
        assertFalse(missing.hasCalendar)
        assertFalse(missing.isManualStartDate)
        assertEquals(20, missing.totalWeeks)
    }

    @Test fun eachBrowsedWeekUsesItsOwnTermsStartAndTotalWeeks() {
        val autumn = "2026-2027-1"
        val spring = "2026-2027-2"
        val personal = mapOf(
            autumn to QuickTermSettings(totalWeeks = 18),
            spring to QuickTermSettings(manualStartDate = "2027-03-01", totalWeeks = 16),
        )
        val today = LocalDate.parse("2026-12-02")
        fun forMonday(monday: String) = QuickScheduleCalendar.resolve(
            sharedCalendar, personal, null, PortalWeek(LocalDate.parse(monday)), today,
        )

        val lastAutumnWeek = forMonday("2026-12-28")
        assertEquals(autumn, lastAutumnWeek.selectedTerm)
        assertEquals(18, lastAutumnWeek.teachingWeek)
        assertTrue(lastAutumnWeek.inTermRange)

        val gap = forMonday("2027-02-22")
        assertTrue(gap.hasCalendar)
        assertFalse(gap.inTermRange)

        val firstSpringWeek = forMonday("2027-03-01")
        assertEquals(spring, firstSpringWeek.selectedTerm)
        assertEquals(1, firstSpringWeek.teachingWeek)
        assertEquals(16, firstSpringWeek.totalWeeks)
        assertTrue(firstSpringWeek.inTermRange)
        assertFalse(forMonday("2027-06-21").inTermRange)
    }
}
