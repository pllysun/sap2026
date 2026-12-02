package edu.csuft.sap.share

import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleShareRendererTest {

    @Test
    fun createsANewWeekSpecificPathForEveryShare() {
        val directory = File("share")

        val first = newShareImageFile(directory, week = 14)
        val sameWeekAgain = newShareImageFile(directory, week = 14)
        val nextWeek = newShareImageFile(directory, week = 15)

        assertTrue(first.name.startsWith("schedule-week-14-"))
        assertTrue(sameWeekAgain.name.startsWith("schedule-week-14-"))
        assertTrue(nextWeek.name.startsWith("schedule-week-15-"))
        assertTrue(first.absolutePath != sameWeekAgain.absolutePath)
        assertTrue(first.absolutePath != nextWeek.absolutePath)
    }

    @Test
    fun createsAWeekDateSpecificPathAndCleansExpiredOnes() {
        val directory = Files.createTempDirectory("schedule-share-date-test").toFile()
        try {
            val first = newShareImageFile(directory, key = "2026-11-30")
            val sameWeekAgain = newShareImageFile(directory, key = "2026-11-30")
            val nextWeek = newShareImageFile(directory, key = "2026-12-07")

            assertTrue(first.name.startsWith("schedule-week-2026-11-30-"))
            assertTrue(nextWeek.name.startsWith("schedule-week-2026-12-07-"))
            assertTrue(first.absolutePath != sameWeekAgain.absolutePath)
            assertTrue(first.absolutePath != nextWeek.absolutePath)

            val now = 2L * 24L * 60L * 60L * 1000L
            first.writeText("old")
            first.setLastModified(1L)
            nextWeek.writeText("recent")
            nextWeek.setLastModified(now - 1_000L)

            removeExpiredShareImages(directory, now)

            assertFalse(first.exists())
            assertTrue(nextWeek.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun formatsDayHeadersWithCurrentWeekDates() {
        val monday = LocalDate.of(2026, 11, 30)
        val weekDates = (0L..6L).map(monday::plusDays)

        assertEquals(
            listOf(
                ShareDayHeader("周一", "11/30"),
                ShareDayHeader("周二", "12/01"),
                ShareDayHeader("周三", "12/02"),
                ShareDayHeader("周四", "12/03"),
                ShareDayHeader("周五", "12/04"),
                ShareDayHeader("周六", "12/05"),
                ShareDayHeader("周日", "12/06"),
            ),
            shareDayHeaderLabels(days = (1..7).toList(), weekDates = weekDates),
        )
        assertEquals(
            listOf(ShareDayHeader("周日", "12/06"), ShareDayHeader("周一", "11/30")),
            shareDayHeaderLabels(days = listOf(7, 1), weekDates = weekDates),
        )
        assertEquals(
            listOf(ShareDayHeader("周一", null), ShareDayHeader("周二", null)),
            shareDayHeaderLabels(days = listOf(1, 2), weekDates = null),
        )
    }

    @Test
    fun removesOnlyExpiredGeneratedShareImages() {
        val directory = Files.createTempDirectory("schedule-share-test").toFile()
        try {
            val now = 2L * 24L * 60L * 60L * 1000L
            val expired = File(directory, "schedule-week-14-old.png").apply {
                writeText("old")
                setLastModified(1L)
            }
            val recent = File(directory, "schedule-week-15-new.png").apply {
                writeText("new")
                setLastModified(now - 1_000L)
            }
            val unrelated = File(directory, "avatar.png").apply {
                writeText("avatar")
                setLastModified(1L)
            }

            removeExpiredShareImages(directory, now)

            assertFalse(expired.exists())
            assertTrue(recent.exists())
            assertTrue(unrelated.exists())
        } finally {
            directory.deleteRecursively()
        }
    }
}
