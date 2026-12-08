package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.WeekUtil
import edu.csuft.sap.ui.common.ScrollSheet
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.customCourseColor
import edu.csuft.sap.ui.theme.paletteColor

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
                Text("课程详情", fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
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
    val changeColor = MaterialTheme.colorScheme.error.takeIf { changed }
    val color = course.customColor?.let { customCourseColor(it) } ?: paletteColor(course.colorIndex)
    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().then(if (editable) Modifier.clickable { onEdit(course) } else Modifier),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(changeColor ?: color.onContainer, CircleShape))
                    Text(
                        course.name,
                        fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        color = changeColor ?: LocalContentColor.current,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                    if (!course.isThisWeek) {
                        Text("（非本周）", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (changeColor != null) {
                    Text(
                        "课程有变更",
                        style = MaterialTheme.typography.labelMedium,
                        color = changeColor,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Text(
                    secondLine(course),
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                val third = listOf(course.location, course.teacher).filter { it.isNotBlank() }.joinToString(" ｜ ")
                if (third.isNotBlank()) {
                    Text(third, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 3.dp))
                }
            }
            if (!badge.isNullOrBlank()) {
                Box(
                    Modifier.padding(top = 6.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) { Text(badge, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (editable) {
                TextButton(onClick = { onEdit(course) }) { Text("编辑") }
            }
        }
        if (onRestore != null || onHide != null) {
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                if (onRestore != null) {
                    TextButton(onClick = { onRestore(course) }) { Text(restoreLabel) }
                }
                if (onHide != null) {
                    TextButton(onClick = { onHide(course) }) {
                        Text("隐藏课程", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

internal fun secondLine(c: DisplayCourse): String {
    val weeks = c.weeksLabel?.takeIf { it.isNotBlank() } ?: WeekUtil.formatWeeks(c.weeks)
    val sec = when {
        c.startNode <= 0 || c.endNode < c.startNode -> ""
        c.endNode == c.startNode -> "第${c.startNode}节"
        else -> "第${c.startNode}–${c.endNode}节"
    }
    val time = c.effectiveTiming().label().takeIf { it.isNotBlank() }?.let { "（$it）" } ?: ""
    return listOf(weeks, "$sec$time").filter { it.isNotBlank() }.joinToString(" ｜ ")
}
