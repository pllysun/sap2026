package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.WeekUtil
import edu.csuft.sap.ui.common.ScrollSheet
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.customCourseColor
import edu.csuft.sap.ui.theme.paletteColor

// Keep the clicked course first, including a greyed-out course explicitly opened by the user.
internal fun List<DisplayCourse>.withClickedCourseFirst(clicked: DisplayCourse): List<DisplayCourse> {
    val index = indexOf(clicked)
    if (index == 0) return this
    return buildList {
        add(clicked)
        addAll(this@withClickedCourseFirst.take(if (index < 0) this@withClickedCourseFirst.size else index))
        if (index >= 0) addAll(this@withClickedCourseFirst.drop(index + 1))
    }
}

/**
 * 课程详情底部弹窗（WakeUp 风格）：列出点中格子的全部课程（含灰显的「非本周」），
 * 自建课带「编辑」，教务/门户课带来源标签。右上「+」在该格新增自建课（传入 onAdd 时显示）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetailSheet(
    courses: List<DisplayCourse>,
    onEdit: (DisplayCourse) -> Unit,
    onAdd: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    sourceBadge: (DisplayCourse) -> String? = { if (!it.isCustom) "教务" else null },
    canEdit: (DisplayCourse) -> Boolean = { true },
    onHide: ((DisplayCourse) -> Unit)? = null,
    canHide: (DisplayCourse) -> Boolean = { onHide != null },
    onRestore: ((DisplayCourse) -> Unit)? = null,
    canRestore: (DisplayCourse) -> Boolean = { false },
    restoreLabel: String = "恢复默认",
    isChanged: (DisplayCourse) -> Boolean = { false },
) {
    ScrollSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 12.dp).navigationBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                DetailHeading(Modifier.weight(1f))
                if (onAdd != null) {
                    IconButton(onClick = onAdd) {
                        Icon(
                            AppIcons.Add, "在该格新增课程",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), CircleShape)
                                .padding(2.dp),
                        )
                    }
                }
            }
            courses.forEach { c ->
                CourseDetailItem(
                    course = c,
                    badge = sourceBadge(c),
                    changed = isChanged(c),
                    editable = canEdit(c),
                    onEdit = onEdit,
                    onHide = onHide?.takeIf { canHide(c) },
                    onRestore = onRestore?.takeIf { canRestore(c) },
                    restoreLabel = restoreLabel,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseDetailItem(
    course: DisplayCourse,
    badge: String?,
    changed: Boolean,
    editable: Boolean,
    onEdit: (DisplayCourse) -> Unit,
    onHide: ((DisplayCourse) -> Unit)?,
    onRestore: ((DisplayCourse) -> Unit)?,
    restoreLabel: String,
) {
    val colors = MaterialTheme.colorScheme
    HorizontalDivider(color = colors.outlineVariant)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val openEditor = if (editable) Modifier.clickable(onClickLabel = "编辑课程") { onEdit(course) } else Modifier
        Column(Modifier.fillMaxWidth().then(openEditor), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val category = listOfNotNull(badge?.takeIf { it.isNotBlank() }, "非本周".takeUnless { course.isThisWeek }).joinToString(" · ")
            if (category.isNotBlank()) Text(category, style = MaterialTheme.typography.labelLarge,
                color = colors.onSurfaceVariant)
            Row(verticalAlignment = Alignment.Top) {
                val color = course.customColor?.let { customCourseColor(it) } ?: paletteColor(course.colorIndex)
                Box(Modifier.padding(top = 9.dp, end = 8.dp).size(9.dp)
                    .background(if (changed) colors.error else color.onContainer, CircleShape))
                Text(course.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            if (changed) CourseChangeLabel()
            CourseDetailTime(course, includeWeeks = true)
            CourseDetailPlace(course.location, course.teacher)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (editable) TextButton(onClick = { onEdit(course) }) { Text("编辑") }
            if (onRestore != null) TextButton(onClick = { onRestore(course) }) { Text(restoreLabel) }
            if (onHide != null) TextButton(onClick = { onHide(course) }) { Text("隐藏课程", color = colors.error) }
        }
    }
}

@Composable
internal fun DetailHeading(modifier: Modifier = Modifier) {
    Text("课程详情", modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun CourseDetailTime(course: DisplayCourse, includeWeeks: Boolean = false) {
    val date = if (includeWeeks) WeekUtil.parseDate(course.weeksLabel) else null
    if (date != null) Text("日期 · ${date.format(calendarDateFormat)}", style = MaterialTheme.typography.bodyMedium)
    val time = secondLine(course, includeWeeks && date == null)
    Text("时间 · ${time.ifBlank { "待定" }}", style = MaterialTheme.typography.bodyLarge)
}

@Composable
internal fun CourseDetailPlace(location: String, teacher: String) {
    Text("教室 · ${formatLocation(location) ?: "待定"}", style = MaterialTheme.typography.bodyLarge)
    Text("教师 · ${teacher.ifBlank { "待定" }}", style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

internal fun secondLine(c: DisplayCourse, includeWeeks: Boolean = true): String {
    val weeks = c.weeksLabel?.takeIf { it.isNotBlank() } ?: WeekUtil.formatWeeks(c.weeks)
    val sec = when {
        c.startNode <= 0 || c.endNode < c.startNode -> ""
        c.endNode == c.startNode -> "第${c.startNode}节"
        else -> "第${c.startNode}–${c.endNode}节"
    }
    val time = c.effectiveTiming().label().takeIf { it.isNotBlank() }?.let { "（$it）" } ?: ""
    return listOf(weeks.takeIf { includeWeeks }.orEmpty(), "$sec$time").filter { it.isNotBlank() }.joinToString(" ｜ ")
}
