package edu.csuft.sap.data.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickScheduleOverridesTest {
    private val database = PortalCourse(
        date = "2026-12-01",
        name = "数据库",
        teacher = "陈老师",
        location = "明理楼101",
        startTime = "08:00:00",
        endTime = "09:40:00",
        sections = "1-2节",
    )

    private fun sampleEdit(name: String, day: Int = 2, start: Int = 1, end: Int = 2) = PortalCourseEdit(
        name = name,
        teacher = "陈老师",
        location = "自定教室",
        day = day,
        startNode = start,
        endNode = end,
    )

    @Test fun editAndHideStillApplyAfterPortalChangesClassroom() {
        val editOverride = PortalCourseOverride(id = "ov-1", source = database, edit = sampleEdit("数据库（带电脑）"))
        val refreshed = database.copy(location = "明理楼202")

        val resolvedEdit = resolvePortalWeek(listOf(refreshed), listOf(editOverride))
        assertEquals(1, resolvedEdit.visible.size)
        assertTrue(resolvedEdit.visible.single().isEdited)
        assertEquals("数据库（带电脑）", resolvedEdit.visible.single().override?.edit?.name)
        assertEquals("明理楼202", resolvedEdit.visible.single().base.location)

        val hideOverride = PortalCourseOverride(id = "ov-2", source = database, hidden = true)
        val resolvedHide = resolvePortalWeek(listOf(refreshed), listOf(hideOverride))
        assertTrue(resolvedHide.visible.isEmpty())
        assertEquals(1, resolvedHide.hidden.size)
        assertEquals("明理楼202", resolvedHide.hidden.single().base.location)
    }

    @Test fun sameNameCoursesOnDifferentSlotsDatesOrTeachersStayIndependent() {
        val tuesdayMorning = database
        val tuesdayAfternoon = database.copy(startTime = "14:00:00", endTime = "15:40:00", sections = "5-6节")
        val thursdayMorning = database.copy(date = "2026-12-03")
        val sameSlotOtherTeacher = database.copy(teacher = "王老师", location = "求是楼301")

        val overrides = listOf(
            PortalCourseOverride(id = "ov-edit", source = tuesdayMorning, edit = sampleEdit("周二早数据库")),
            PortalCourseOverride(id = "ov-hide", source = tuesdayAfternoon, hidden = true),
        )
        val refreshed = listOf(
            tuesdayMorning.copy(location = "明理楼205"),
            tuesdayAfternoon.copy(location = "明理楼305"),
            thursdayMorning.copy(location = "明理楼405"),
            sameSlotOtherTeacher.copy(location = "求是楼302"),
        )

        val resolved = resolvePortalWeek(refreshed, overrides)
        assertEquals(3, resolved.visible.size)
        assertEquals(1, resolved.hidden.size)
        assertEquals("明理楼305", resolved.hidden.single().base.location)

        val editedItem = resolved.visible.single { it.isEdited }
        assertEquals("2026-12-01", editedItem.base.date)
        assertEquals("陈老师", editedItem.base.teacher)
        assertEquals("周二早数据库", editedItem.override?.edit?.name)

        val untouched = resolved.visible.filterNot { it.isEdited }
        assertEquals(listOf("2026-12-03" to "陈老师", "2026-12-01" to "王老师"),
            untouched.map { it.base.date to it.base.teacher })
    }

    @Test fun unreliableOrAmbiguousMatchesDoNotApplyOldEditOrHide() {
        val duplicateA = database.copy(location = "明理楼101")
        val duplicateB = database.copy(location = "明理楼102")
        val editA = PortalCourseOverride(id = "ov-a", source = duplicateA, edit = sampleEdit("改A"))

        // When both identical-slot/teacher duplicates exist and A changes classroom, we cannot reliably distinguish.
        val ambiguousRefresh = resolvePortalWeek(
            listOf(duplicateA.copy(location = "明理楼999"), duplicateB),
            listOf(editA),
        )
        assertTrue(ambiguousRefresh.visible.none { it.isModified })

        // Two completely identical portal entries without eventId are ambiguous even before refresh.
        val identicalRefresh = resolvePortalWeek(listOf(duplicateA, duplicateA), listOf(editA))
        assertTrue(identicalRefresh.visible.none { it.isModified })

        // Moving to a different slot or changing course name without eventId is not reliably the same occurrence.
        val movedSlot = resolvePortalWeek(
            listOf(database.copy(startTime = "10:00:00", endTime = "11:40:00", sections = "3-4节")),
            listOf(editA),
        )
        assertFalse(movedSlot.visible.single().isModified)

        val renamed = resolvePortalWeek(
            listOf(database.copy(name = "数据库实验")),
            listOf(editA),
        )
        assertFalse(renamed.visible.single().isModified)

        // Cancelled course or empty week never leaves a ghost edited course behind.
        val emptyWeek = resolvePortalWeek(emptyList(), listOf(editA))
        assertTrue(emptyWeek.items.isEmpty())
    }

    @Test fun uniquePortalEventIdReliablyTracksOccurrenceWhileDuplicateEventIdIsRejected() {
        val withId = database.copy(eventId = "evt-1001")
        val override = PortalCourseOverride(id = "ov-id", source = withId, edit = sampleEdit("我的数据库"))

        val movedAndRenamed = withId.copy(name = "数据库（调课）", location = "新教室", sections = "3-4节")
        val matched = resolvePortalWeek(listOf(movedAndRenamed), listOf(override))
        assertTrue(matched.visible.single().isEdited)
        assertEquals("我的数据库", matched.visible.single().override?.edit?.name)

        // Duplicate eventId in refreshed data is unreliable and must not apply.
        val duplicateId = resolvePortalWeek(
            listOf(movedAndRenamed, movedAndRenamed.copy(location = "另一教室")),
            listOf(override),
        )
        assertTrue(duplicateId.visible.none { it.isModified })
    }

    @Test fun restorePortalVersionRemovesOverrideAndShowsLatestRefreshedBase() {
        val refreshed = database.copy(location = "明理楼202")
        val initial = upsertPortalOverride(
            existing = emptyList(),
            target = database,
            edit = sampleEdit("自定义名"),
            hidden = false,
            currentBase = listOf(database),
            idGenerator = { "ov-1" },
        )
        assertTrue(resolvePortalWeek(listOf(refreshed), initial).visible.single().isEdited)

        val restored = removePortalOverride(initial, refreshed, listOf(refreshed))
        assertTrue(restored.isEmpty())
        val afterRestore = resolvePortalWeek(listOf(refreshed), restored).visible.single()
        assertFalse(afterRestore.isModified)
        assertNull(afterRestore.override)
        assertEquals("数据库", afterRestore.base.name)
        assertEquals("明理楼202", afterRestore.base.location)
    }

    @Test fun sharedNonUniqueEventIdFallsBackToContentMatchingForDistinctCourses() {
        val sharedIdDb = database.copy(eventId = "shared-cal")
        val sharedIdOs = database.copy(
            name = "操作系统",
            sections = "3-4节",
            startTime = "10:00:00",
            endTime = "11:40:00",
            eventId = "shared-cal",
        )
        val overrides = upsertPortalOverride(
            existing = emptyList(),
            target = sharedIdDb,
            edit = sampleEdit("我的数据库"),
            hidden = false,
            currentBase = listOf(sharedIdDb, sharedIdOs),
            idGenerator = { "ov-shared" },
        )
        val resolved = resolvePortalWeek(
            listOf(sharedIdDb.copy(location = "明理楼202"), sharedIdOs),
            overrides,
        )
        assertEquals(1, resolved.visible.count { it.isEdited })
        assertEquals("我的数据库", resolved.visible.single { it.isEdited }.override?.edit?.name)
    }

    @Test fun ambiguousDuplicateDoesNotAccumulateOrphanOverridesAndCancelledRoomDoesNotCrossMatch() {
        val room101 = database.copy(location = "明理楼101")
        val room102 = database.copy(location = "明理楼102")

        // Identical duplicate cannot be reliably overridden -> no orphan override appended.
        val orphanAttempt = upsertPortalOverride(
            existing = emptyList(),
            target = room101,
            edit = sampleEdit("改101"),
            hidden = false,
            currentBase = listOf(room101, room101),
            idGenerator = { "ov-orphan" },
        )
        assertTrue(orphanAttempt.isEmpty())

        // Room 101 edited while room 102 existed at the same slot/teacher; later 101 is cancelled and 102 moves to 202.
        val edited101 = upsertPortalOverride(
            existing = emptyList(),
            target = room101,
            edit = sampleEdit("改101"),
            hidden = false,
            currentBase = listOf(room101, room102),
            idGenerator = { "ov-101" },
        )
        assertEquals(1, edited101.size)
        val afterCancelAndMove = resolvePortalWeek(listOf(room102.copy(location = "明理楼202")), edited101)
        assertFalse(afterCancelAndMove.visible.single().isModified)
    }
}
