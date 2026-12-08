package edu.csuft.sap.schedule

import com.google.gson.Gson
import edu.csuft.sap.data.schedule.AccountData
import edu.csuft.sap.data.schedule.CachedCourse
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.ProfileKind
import edu.csuft.sap.data.schedule.ScheduleProfile
import edu.csuft.sap.data.schedule.ScheduleRoot
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.defaultQuickScheduleSettings
import edu.csuft.sap.data.schedule.toDisplaySettings
import edu.csuft.sap.data.schedule.withDefaultQuickAppearance
import edu.csuft.sap.data.schedule.withDisplaySettings
import edu.csuft.sap.data.schedule.withResetAppearance
import edu.csuft.sap.data.schedule.withSyncedWeekend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalizationResetTest {
    private val customized = ScheduleSettings(
        semesterStartDate = "2026-09-07",
        semesterStartDateManual = true,
        totalWeeks = 18,
        showWeekend = true,
        showOtherWeekInDetail = false,
        cardFontSize = 16,
        cardCornerRadius = 20,
        backgroundImagePath = "/files/shared.jpg",
    )

    private val current = ScheduleProfile(
        id = "current",
        name = "当前学期",
        kind = ProfileKind.TERM,
        termValue = "term",
        settings = customized,
        customCourses = listOf(CustomCourse(id = "local", name = "实验", day = 6, startNode = 1, endNode = 2)),
        hiddenSourceIds = setOf("hidden"),
    )
    private val sibling = current.copy(id = "other")
    private val account = AccountData(
        activeProfileId = current.id,
        profiles = listOf(current, sibling),
        termCourses = mapOf("term" to listOf(CachedCourse("数据结构", day = 7, sectionIndex = 1))),
    )
    private val root = ScheduleRoot(mapOf("student" to account, "another" to account))
        .withDisplaySettings(customized.toDisplaySettings())

    @Test fun standardResetSurvivesReloadWhileSharedAppearanceAndCoursesStayIntact() {
        val reset = checkNotNull(root.withResetAppearance("student", current.id))
        val gson = Gson()
        val reloaded = gson.fromJson(gson.toJson(reset), ScheduleRoot::class.java)
            .withDisplaySettings(checkNotNull(root.displaySettings))
        val local = customized.copy(
            showWeekend = false,
            cardFontSize = 0,
            cardCornerRadius = 0,
            backgroundImagePath = null,
        )
        assertEquals(root.displaySettings, reloaded.displaySettings)
        val before = root.accounts.getValue("student")
        val other = before.profiles.last()
        val expected = before.copy(profiles = listOf(current.copy(settings = local, hasLocalAppearance = true), other))
        assertEquals(expected, reloaded.accounts.getValue("student"))
        assertEquals(root.accounts.getValue("another"), reloaded.accounts.getValue("another"))
        assertEquals(reloaded, reloaded.withResetAppearance("student", current.id))

        val synced = reloaded.withSyncedWeekend("student", setOf("term"))
        assertTrue(synced.accounts.getValue("student").profiles.first().settings.showWeekend)
        assertEquals(reloaded.displaySettings, synced.displaySettings)
        assertEquals(other, synced.accounts.getValue("student").profiles.last())
    }

    @Test fun missingTargetCannotResetAnotherSchedule() {
        assertNull(root.withResetAppearance("student", "missing"))
        assertNull(root.withResetAppearance("missing", current.id))
    }

    @Test fun quickResetUsesQuickDefaultsAndRetainsTermFields() {
        val quick = customized.copy(showWeekend = false, weekStartSunday = true, showNowLine = true, periodsPerDay = 14)
        val restored = quick.withDefaultQuickAppearance()
        assertEquals(defaultQuickScheduleSettings.copy(
            semesterStartDate = customized.semesterStartDate,
            semesterStartDateManual = true,
            totalWeeks = 18,
            showOtherWeekInDetail = false,
        ), restored)
        assertFalse(restored.weekStartSunday)
    }
}
