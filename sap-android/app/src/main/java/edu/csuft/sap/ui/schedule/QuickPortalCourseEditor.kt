package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.ScheduleSettings

@Composable
internal fun QuickPortalCourseEditor(
    course: DisplayCourse,
    settings: ScheduleSettings,
    onSave: (PortalCourseEdit) -> Unit,
    onHide: () -> Unit,
    onRestore: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val startNode = course.startNode.coerceAtLeast(1)
    val initial = CustomCourse(
        id = requireNotNull(course.sourceId),
        name = course.name,
        teacher = course.teacher,
        location = course.location,
        day = course.day.coerceIn(1, 7),
        startNode = startNode,
        endNode = course.endNode.coerceAtLeast(startNode),
        weeks = listOf(1),
        colorIndex = course.colorIndex,
        customColor = course.customColor,
    )
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            EditCourseScreen(
                initial = initial,
                prefillDay = initial.day,
                prefillStartNode = initial.startNode,
                maxWeeks = 1,
                visibleWeek = 1,
                maxNodes = settings.dailyPeriods,
                settings = settings,
                showWeekPicker = false,
                deleteCopy = EditCourseDeleteCopy(
                    buttonLabel = "隐藏门户课程",
                    dialogTitle = "隐藏门户课程？",
                    dialogMessage = "将从当前周隐藏这节门户课程；门户刷新后若仍确认是同一次课将继续隐藏，可随时恢复门户版本。",
                    confirmLabel = "隐藏",
                ),
                restoreLabel = "恢复门户版本",
                onRestore = onRestore?.let { restore ->
                    { restore(); onDismiss() }
                },
                onSave = { saved ->
                    onSave(
                        PortalCourseEdit(
                            name = saved.name,
                            teacher = saved.teacher,
                            location = saved.location,
                            day = saved.day,
                            startNode = saved.startNode,
                            endNode = saved.endNode,
                            colorIndex = saved.colorIndex,
                            customColor = saved.customColor,
                        ),
                    )
                    onDismiss()
                },
                onDelete = { onHide(); onDismiss() },
                onBack = onDismiss,
            )
        }
    }
}
