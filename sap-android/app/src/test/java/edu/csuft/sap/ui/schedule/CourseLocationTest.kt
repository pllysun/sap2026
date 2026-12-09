package edu.csuft.sap.ui.schedule

import edu.csuft.sap.data.schedule.CourseGroup
import edu.csuft.sap.data.schedule.DisplayCourse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CourseLocationTest {
    @Test
    fun removesOnlyRedundantBuildingText() {
        assertEquals("至善楼305", formatLocation(" 至善楼(至善楼305) "))
        assertEquals("雨花校区至善楼305", formatLocation("至善楼（雨花校区至善楼305）"))
        assertEquals("博文楼", formatLocation("博文楼 （ ）"))
        assertEquals("体育馆（北门）", formatLocation("体育馆（北门）"))
        assertEquals("足球场", formatLocation("足球场"))
        assertEquals("至善楼(西门", formatLocation("至善楼(西门"))
    }

    @Test
    fun returnsNullForMissingLocations() {
        listOf(null, "", "  ", "()", "（ ）", "NULL").forEach {
            assertNull(formatLocation(it))
        }
    }

    @Test
    fun summarizesKnownRoomsWithoutChangingTheOriginalArrangement() {
        val course = DisplayCourse(
            name = "数据库原理", teacher = "张老师", location = "至善楼(至善楼305)", day = 1,
            startNode = 1, endNode = 2, weeks = emptyList(), colorIndex = 0, isCustom = false,
        )
        val group = CourseGroup(listOf(course, course.copy(location = "至善楼305"), course.copy(location = "()")))
        assertEquals("至善楼305", group.formattedLocationSummary())
        assertEquals("至善楼(至善楼305)", group.first.location)
        val mixed = group.copy(courses = group.courses + course.copy(location = "树人楼B301"))
        assertEquals("2 处教室", mixed.formattedLocationSummary())
    }

    @Test
    fun onlyShortensClearlyIdentifiableRoomNumbers() {
        assertEquals("305", gridRoomLabel("至善楼305"))
        assertEquals("南B301", gridRoomLabel("树人楼南B301"))
        assertEquals("B301", gridRoomLabel("树人楼 B301"))
        assertEquals("北B301", gridRoomLabel("树人楼（北B301）"))
        assertEquals("南B301", gridRoomLabel("树人楼(南B301)"))
        assertEquals("305", gridRoomLabel("至善楼(305)"))
        assertEquals("体育馆（2楼305）", gridRoomLabel("体育馆（2楼305）"))
        assertEquals("至善楼(305)", formatLocation("至善楼(305)"))
        assertEquals("体育馆（北门）", gridRoomLabel("体育馆（北门）"))
        assertEquals("3-402", gridRoomLabel("3-402"))
    }
}
