package edu.csuft.sap.ui.schedule

import androidx.compose.ui.graphics.Color
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.PortalWeekSnapshot
import edu.csuft.sap.data.schedule.QuickCalendarDisplay
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.ui.theme.SapPalette
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PersonalizationEntryTest {

    @Before
    fun setUp() {
        PersonalizationState.resetForTest()
    }

    @After
    fun tearDown() {
        PersonalizationState.resetForTest()
    }

    @Test
    fun weekLayoutPreferenceUsesStableIdsAndDefaultsToGrid() {
        assertEquals(WeekLayout.Grid, WeekLayout.fromPreference(null))
        assertEquals(WeekLayout.Grid, WeekLayout.fromPreference("unknown-layout"))
        assertEquals(WeekLayout.Grid, WeekLayout.fromPreference("grid"))
        assertEquals(WeekLayout.DayCards, WeekLayout.fromPreference("day_cards"))
        assertEquals(WeekLayout.Timeline, WeekLayout.fromPreference("timeline"))
    }

    @Test
    fun standardMode_usesCurrentBrowsedWeekWhenCoursesExist() {
        val courseWeek6 = DisplayCourse(
            name = "数据结构与算法设计",
            teacher = "王老师",
            location = "博文楼 402",
            day = 1,
            startNode = 1,
            endNode = 2,
            weeks = listOf(6),
            colorIndex = 0,
            isCustom = false,
        )
        val state = ScheduleViewModel.UiState(
            loading = false,
            activeProfileId = "term:2026-2027-1",
            selectedWeek = 6,
            settings = ScheduleSettings(totalWeeks = 20, semesterStartDate = "2026-09-07"),
            display = listOf(courseWeek6),
        )

        val resolved = resolveStandardPersonalizationContext(state, browsedWeek = 6)

        assertEquals(PersonalizationPreviewSource.Schedule, resolved.previewSource)
        assertEquals(6, resolved.selectedWeek)
        assertEquals("第 6 周", resolved.contextDetail)
        assertTrue(resolved.canEditAppearance)
        assertEquals(listOf(courseWeek6), resolved.courses)
    }

    @Test
    fun standardMode_confirmedEmptyBrowsedWeekPreservesRealEmptyInsteadOfExample() {
        val courseOnlyWeek1 = DisplayCourse(
            name = "高等数学",
            teacher = "张老师",
            location = "理科楼 A201",
            day = 1,
            startNode = 1,
            endNode = 2,
            weeks = listOf(1),
            colorIndex = 0,
            isCustom = false,
        )
        val state = ScheduleViewModel.UiState(
            loading = false,
            activeProfileId = "term:2026-2027-1",
            selectedWeek = 19,
            settings = ScheduleSettings(totalWeeks = 20, showNonWeek = false),
            display = listOf(courseOnlyWeek1),
        )

        val resolved = resolveStandardPersonalizationContext(state, browsedWeek = 19)

        assertEquals(PersonalizationPreviewSource.Empty, resolved.previewSource)
        assertEquals(19, resolved.selectedWeek)
        assertEquals("第 19 周", resolved.contextDetail)
        assertTrue(resolved.canEditAppearance)
    }

    @Test
    fun standardMode_missingScheduleShowsExampleAndDisablesScheduleAppearance() {
        val state = ScheduleViewModel.UiState(
            loading = false,
            activeProfileId = null,
            selectedWeek = 3,
            settings = ScheduleSettings(totalWeeks = 20),
            display = emptyList(),
        )

        val resolved = resolveStandardPersonalizationContext(state, browsedWeek = 3)

        assertEquals(PersonalizationPreviewSource.Example, resolved.previewSource)
        assertFalse(resolved.canEditAppearance)
        assertEquals("当前缺少可预览课表", resolved.contextDetail)
        assertTrue(resolved.courses.isEmpty())
    }

    @Test
    fun quickMode_usesBrowsedWeekCoursesAndChangedHighlights() {
        val monday = LocalDate.of(2026, 12, 7)
        val week = PortalWeek(monday)
        val portalCourse = PortalCourse(
            date = "2026-12-07",
            name = "计算机网络",
            teacher = "周老师",
            location = "树人楼 501",
            startTime = "08:00",
            endTime = "09:40",
            sections = "1-2节",
        )
        val state = QuickScheduleWeeks.State(
            week = week,
            today = monday,
            owner = "u1",
            identity = "stu-1",
            hasIdentity = true,
            snapshot = PortalWeekSnapshot(
                courses = listOf(portalCourse),
                updatedAtMillis = 1000L,
                changedCourseIndices = setOf(0),
            ),
            calendar = QuickCalendarDisplay(startDate = LocalDate.of(2026, 9, 7), totalWeeks = 20, teachingWeek = 14),
        )
        val presentation = quickWeekPresentation(state)

        val resolved = resolveQuickPersonalizationContext("u1", state, presentation)

        assertEquals(PersonalizationPreviewSource.Schedule, resolved.previewSource)
        assertEquals(monday, resolved.fixedWeekStart)
        assertEquals("第 14 周", resolved.contextDetail)
        assertTrue(resolved.canEditAppearance)
        assertEquals(1, resolved.courses.size)
        assertEquals(1, resolved.highlightedCourseIds.size)
    }

    @Test
    fun quickMode_confirmedEmptySnapshotPreservesEmptyWeek() {
        val monday = LocalDate.of(2027, 1, 4)
        val week = PortalWeek(monday)
        val state = QuickScheduleWeeks.State(
            week = week,
            today = monday,
            owner = "u1",
            identity = "stu-1",
            hasIdentity = true,
            snapshot = PortalWeekSnapshot(courses = emptyList(), updatedAtMillis = 1000L),
            calendar = QuickCalendarDisplay(startDate = LocalDate.of(2026, 9, 7), totalWeeks = 20, teachingWeek = 18),
        )
        val presentation = quickWeekPresentation(state)

        val resolved = resolveQuickPersonalizationContext("u1", state, presentation)

        assertEquals(PersonalizationPreviewSource.Empty, resolved.previewSource)
        assertEquals(monday, resolved.fixedWeekStart)
        assertEquals("第 18 周", resolved.contextDetail)
        assertTrue(resolved.canEditAppearance)
    }

    @Test
    fun quickMode_unsyncedWeekFallsBackToExampleWhileKeepingEditableStudentSettings() {
        val monday = LocalDate.of(2027, 1, 11)
        val week = PortalWeek(monday)
        val state = QuickScheduleWeeks.State(
            week = week,
            today = monday,
            owner = "u1",
            identity = "stu-1",
            hasIdentity = true,
            snapshot = null,
        )
        val presentation = quickWeekPresentation(state)

        val resolved = resolveQuickPersonalizationContext("u1", state, presentation)

        assertEquals(PersonalizationPreviewSource.Example, resolved.previewSource)
        assertEquals("当前周尚未同步", resolved.contextDetail)
        assertEquals(monday, resolved.fixedWeekStart)
        assertTrue(resolved.canEditAppearance)
    }

    @Test
    fun quickMode_withoutIdentityShowsExampleAndHidesScheduleAppearance() {
        val monday = LocalDate.of(2026, 12, 7)
        val state = QuickScheduleWeeks.State(
            week = PortalWeek(monday),
            today = monday,
            owner = "u1",
            identity = null,
            hasIdentity = false,
        )
        val presentation = quickWeekPresentation(state)

        val resolved = resolveQuickPersonalizationContext("u1", state, presentation)

        assertEquals(PersonalizationPreviewSource.Example, resolved.previewSource)
        assertFalse(resolved.canEditAppearance)
        assertNull(resolved.fixedWeekStart)
        assertEquals("当前缺少可预览课表", resolved.contextDetail)
    }

    @Test
    fun sharedPersonalizationState_reflectsAcrossBothEntriesAndClearsCustomAccentOnPaletteSwitch() {
        assertEquals(WeekLayout.Grid, PersonalizationState.layout)
        assertEquals(SapPalette.Forest, PersonalizationState.palette)
        assertEquals("七列周表 · 墨绿", PersonalizationState.summaryLabel)

        PersonalizationState.selectLayout(null, WeekLayout.DayCards)
        PersonalizationState.selectCustomAccent(context = null, color = Color(0xFF2E7D6F))
        assertEquals(WeekLayout.DayCards, PersonalizationState.layout)
        assertEquals(Color(0xFF2E7D6F), PersonalizationState.effectiveAccent)

        PersonalizationState.selectPalette(context = null, next = SapPalette.Mist)
        assertEquals(SapPalette.Mist, PersonalizationState.palette)
        assertNull(PersonalizationState.customAccent)
        assertEquals(SapPalette.Mist.accent, PersonalizationState.effectiveAccent)
        assertEquals("双栏周卡 · 雾蓝", PersonalizationState.summaryLabel)

        PersonalizationState.resetGeneral(context = null)
        assertEquals(WeekLayout.Grid, PersonalizationState.layout)
        assertEquals(SapPalette.Forest, PersonalizationState.palette)
        assertNull(PersonalizationState.customAccent)
    }

    @Test
    fun scheduleSettingsBack_stepsOutOfPersonalizationBeforeClosingSettings() {
        assertEquals(
            ScheduleSettingsSubRoute.None,
            resolveScheduleSettingsBack(ScheduleSettingsSubRoute.Personalization),
        )
        assertEquals(
            ScheduleSettingsSubRoute.None,
            resolveScheduleSettingsBack(ScheduleSettingsSubRoute.PeriodTimes),
        )
        assertEquals(
            ScheduleSettingsSubRoute.None,
            resolveScheduleSettingsBack(ScheduleSettingsSubRoute.Switcher),
        )
        assertNull(resolveScheduleSettingsBack(ScheduleSettingsSubRoute.None))
    }

    @Test
    fun savingAppearanceSettings_doesNotResetUserPickedWeek() {
        val initial = ScheduleSettings(semesterStartDate = "2026-09-07", hideLocation = false, showWeekend = true)
        val appearanceUpdated = initial.copy(hideLocation = true, showWeekend = false, cardFontSize = 13)
        val startDateUpdated = initial.copy(semesterStartDate = "2026-09-14")

        assertFalse(shouldResetPickedWeekOnSettingsSave(initial, appearanceUpdated))
        assertTrue(shouldResetPickedWeekOnSettingsSave(initial, startDateUpdated))
    }
}
