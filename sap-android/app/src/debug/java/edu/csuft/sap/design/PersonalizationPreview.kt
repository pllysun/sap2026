package edu.csuft.sap.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import edu.csuft.sap.data.schedule.defaultQuickScheduleSettings
import edu.csuft.sap.ui.schedule.PersonalizationPreviewSource
import edu.csuft.sap.ui.schedule.SchedulePersonalizationScreen
import edu.csuft.sap.ui.schedule.personalizationExampleCourses
import java.time.LocalDate

@Composable
internal fun PersonalizationPreview(screen: String) {
    val context = LocalContext.current
    val source = when (screen) {
        "personalization-empty" -> PersonalizationPreviewSource.Empty
        "personalization-example" -> PersonalizationPreviewSource.Example
        else -> PersonalizationPreviewSource.Schedule
    }
    var settings by remember { mutableStateOf(defaultQuickScheduleSettings) }
    val courses = if (source == PersonalizationPreviewSource.Schedule) {
        personalizationExampleCourses.mapIndexed { index, course ->
            when (index) {
                0 -> course.copy(name = "数据结构与算法设计综合实验", location = "博文楼 402")
                1 -> course.copy(name = "大学英语", location = "外语楼 302", sourceId = "qa-changed", isCustom = false)
                else -> course
            }
        }
    } else emptyList()
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        SchedulePersonalizationScreen(
            settings = settings,
            courses = courses,
            selectedWeek = 15,
            fixedWeekStart = LocalDate.of(2026, 12, 7),
            onSave = { settings = it },
            previewSource = source,
            highlightedCourseIds = setOf("qa-changed"),
            onBack = { (context as DesignGalleryActivity).finish() },
        )
    }
}
