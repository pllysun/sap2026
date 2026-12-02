package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.ResolvedPortalCourse
import edu.csuft.sap.data.schedule.QuickCalendarDayStatus
import edu.csuft.sap.data.schedule.QuickScheduleDateView
import edu.csuft.sap.data.schedule.calendarMonthCells
import edu.csuft.sap.ui.icons.AppIcons
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private data class CalendarCourseSelection(
    val course: DisplayCourse,
    val source: ResolvedPortalCourse?,
    val week: PortalWeek,
)

@Composable
internal fun QuickCalendarScreen(
    owner: String,
    vm: QuickScheduleViewModel,
    modifier: Modifier = Modifier,
) {
    var today by remember { mutableStateOf(LocalDate.now(PORTAL_ZONE)) }
    LaunchedEffect(Unit) {
        while (true) {
            today = LocalDate.now(PORTAL_ZONE)
            delay(30_000)
        }
    }
    var selected by rememberSaveable(owner) { mutableStateOf(today.toString()) }
    var monthValue by rememberSaveable(owner) { mutableStateOf(YearMonth.from(today).toString()) }
    var monthView by rememberSaveable(owner) { mutableStateOf(false) }
    var previousToday by remember { mutableStateOf(today) }
    LaunchedEffect(today) {
        if (previousToday != today && selected == previousToday.toString()) {
            selected = today.toString()
            monthValue = YearMonth.from(today).toString()
        }
        previousToday = today
    }

    val date = LocalDate.parse(selected)
    val month = YearMonth.parse(monthValue)
    LaunchedEffect(owner, monthView, date, month) {
        if (monthView) vm.openCalendarMonth(owner, month) else vm.selectCalendarDate(owner, date)
    }

    val current by vm.calendarState.collectAsState()
    val state = current.takeIf { it.owner == owner } ?: QuickScheduleDateView.State(date = date, month = month)
    var loginMethod by remember(owner) { mutableStateOf<QuickPortalLoginMethod?>(null) }
    var detail by remember(owner, state.identity, date) { mutableStateOf<CalendarCourseSelection?>(null) }
    var editing by remember(owner, state.identity, date) { mutableStateOf<CalendarCourseSelection?>(null) }
    val colors = MaterialTheme.colorScheme
    val swipeThreshold = with(LocalDensity.current) { 48.dp.toPx() }
    val monthIndex = remember(state.monthDays) { state.monthDays.associateBy { it.date } }

    fun goToday() {
        selected = today.toString()
        monthValue = YearMonth.from(today).toString()
    }

    Column(modifier.fillMaxSize().background(colors.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "日历",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (if (monthView) month != YearMonth.from(today) else date != today) {
                TextButton(onClick = { goToday(); monthView = false }) { Text("回到今天") }
            }
        }
        Row(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(colors.surfaceVariant.copy(alpha = 0.45f)).padding(4.dp),
        ) {
            listOf(false to "今日", true to "月历").forEach { (isMonth, title) ->
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .background(if (monthView == isMonth) colors.surface else Color.Transparent)
                        .clickable {
                            monthView = isMonth
                            if (!isMonth) goToday() else monthValue = YearMonth.from(date).toString()
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        title,
                        color = if (monthView == isMonth) colors.primary else colors.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        if (monthView) {
                            monthValue = month.minusMonths(1).toString()
                        } else {
                            val prev = date.minusDays(1)
                            selected = prev.toString()
                            monthValue = YearMonth.from(prev).toString()
                        }
                    }) { Icon(AppIcons.ChevronRight, "上一${if (monthView) "月" else "天"}", Modifier.rotate(180f)) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (monthView) "${month.year}年${month.monthValue}月"
                            else date.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (!monthView) {
                            val summary = when {
                                state.loading -> "正在获取该周课表…"
                                state.snapshot == null -> "未同步"
                                state.dayCourses.isEmpty() -> "无课 · 当日无课"
                                else -> "${state.dayCourses.size} 门课程"
                            }
                            Text(
                                summary,
                                color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 5.dp),
                            )
                        }
                    }
                    IconButton(onClick = {
                        if (monthView) {
                            monthValue = month.plusMonths(1).toString()
                        } else {
                            val next = date.plusDays(1)
                            selected = next.toString()
                            monthValue = YearMonth.from(next).toString()
                        }
                    }) { Icon(AppIcons.ChevronRight, "下一${if (monthView) "月" else "天"}") }
                }
            }
            if (monthView || state.offline || state.error != null || state.needsLogin || state.loading) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (monthView) {
                            Text(
                                "月历仅展示本机已缓存周，点击未同步日期时按周获取",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        if (state.offline) {
                            Text(
                                "当前离线，只能查看已缓存周",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        when {
                            state.needsLogin && state.identity != null -> {
                                QuickPortalReloginCard { loginMethod = QuickPortalLoginMethod.Sms }
                            }
                            !monthView && state.needsLogin -> {
                                OutlinedButton(onClick = { loginMethod = QuickPortalLoginMethod.Password }) {
                                    Text("登录学校门户")
                                }
                            }
                            !monthView && state.error != null -> {
                                Text(state.error, style = MaterialTheme.typography.bodySmall, color = colors.error)
                                OutlinedButton(onClick = { vm.retryCalendarDate(owner) }) { Text("重试") }
                            }
                        }
                        if (!monthView && state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
            when {
                monthView -> item {
                    Surface(
                        modifier = Modifier.pointerInput(month, swipeThreshold) {
                            var distance = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { distance = 0f },
                                onDragCancel = { distance = 0f },
                                onDragEnd = {
                                    monthValue = monthAfterSwipe(month, distance, swipeThreshold).toString()
                                    distance = 0f
                                },
                                onHorizontalDrag = { change, amount -> change.consume(); distance += amount },
                            )
                        },
                        shape = RoundedCornerShape(20.dp),
                        color = colors.surface,
                    ) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 16.dp)) {
                            Row(Modifier.fillMaxWidth()) {
                                listOf("一", "二", "三", "四", "五", "六", "日").forEach {
                                    Box(Modifier.weight(1f).padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
                                        Text(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                    }
                                }
                            }
                            calendarMonthCells(month).chunked(7).forEach { week ->
                                Row(Modifier.fillMaxWidth()) {
                                    week.forEachIndexed { index, cell ->
                                        val dayInfo = cell?.let(monthIndex::get)
                                        val status = dayInfo?.status ?: QuickCalendarDayStatus.UNSYNCED
                                        val isToday = cell == today
                                        val isFree = cell != null && status == QuickCalendarDayStatus.FREE
                                        val joinsLeft = isFree && index > 0 && week[index - 1]?.let {
                                            monthIndex[it]?.status == QuickCalendarDayStatus.FREE
                                        } == true
                                        val joinsRight = isFree && index < 6 && week[index + 1]?.let {
                                            monthIndex[it]?.status == QuickCalendarDayStatus.FREE
                                        } == true
                                        val shape = RoundedCornerShape(
                                            topStart = if (joinsLeft) 0.dp else 14.dp,
                                            bottomStart = if (joinsLeft) 0.dp else 14.dp,
                                            topEnd = if (joinsRight) 0.dp else 14.dp,
                                            bottomEnd = if (joinsRight) 0.dp else 14.dp,
                                        )
                                        Column(
                                            Modifier.weight(1f).padding(vertical = 4.dp).clip(shape)
                                                .background(if (isFree) colors.tertiaryContainer.copy(alpha = 0.32f) else Color.Transparent)
                                                .clickable(enabled = cell != null) {
                                                    selected = cell.toString()
                                                    monthValue = YearMonth.from(cell!!).toString()
                                                    monthView = false
                                                }
                                                .padding(vertical = 8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Box(
                                                Modifier.size(32.dp).clip(RoundedCornerShape(11.dp))
                                                    .background(if (isToday) colors.primary else Color.Transparent),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    cell?.dayOfMonth?.toString() ?: "",
                                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isToday) colors.onPrimary else colors.onSurface,
                                                )
                                            }
                                            val label = when {
                                                cell == null -> ""
                                                status == QuickCalendarDayStatus.HAS_COURSES -> "${dayInfo?.courseCount ?: 0}课"
                                                status == QuickCalendarDayStatus.FREE -> "无课"
                                                else -> "未同步"
                                            }
                                            val labelColor = when (status) {
                                                QuickCalendarDayStatus.HAS_COURSES -> colors.primary
                                                QuickCalendarDayStatus.FREE -> colors.onSurfaceVariant
                                                QuickCalendarDayStatus.UNSYNCED -> colors.onSurfaceVariant.copy(alpha = 0.6f)
                                            }
                                            Text(
                                                label,
                                                fontSize = 11.sp,
                                                color = labelColor,
                                                modifier = Modifier.padding(top = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                state.snapshot == null && state.dayCourses.isEmpty() -> item {
                    val title = when {
                        state.loading -> "正在获取该周课表…"
                        state.offline -> "未同步（当前离线）"
                        else -> "未同步"
                    }
                    val subtitle = when {
                        state.loading -> null
                        state.offline -> "该日期所在周尚未缓存，联网后进入该日期即可获取"
                        state.needsLogin -> "请先登录学校门户获取该周课表"
                        else -> "该日期所在周尚未缓存"
                    }
                    QuickCalendarMessage(title, subtitle)
                }
                state.dayCourses.isEmpty() -> item { QuickCalendarMessage("无课", "这一天没有课程安排") }
                else -> items(state.dayCourses) { course ->
                    Surface(
                        onClick = {
                            detail = CalendarCourseSelection(
                                course = course,
                                source = course.sourceId?.let(state.editablePortalCourses::get),
                                week = PortalWeek.onDate(state.date),
                            )
                        },
                        shape = RoundedCornerShape(20.dp),
                        color = colors.surface,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Column(Modifier.widthIn(min = 60.dp)) {
                                Text(
                                    course.effectiveTiming().start?.toString() ?: "—",
                                    color = colors.primary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    course.effectiveTiming().end?.toString() ?: "—",
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(course.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 23.sp)
                                if (course.startNode > 0) {
                                    Text(
                                        "第${course.startNode}–${course.endNode}节",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.primary,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                                Text(
                                    "教室 · ${course.location.ifBlank { "待定" }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 10.dp),
                                )
                                Text(
                                    "教师 · ${course.teacher.ifBlank { "待定" }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Icon(
                                AppIcons.ChevronRight,
                                "查看课程详情",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(18.dp).align(Alignment.CenterVertically),
                            )
                        }
                    }
                }
            }
        }
    }

    detail?.let { selection ->
        val source = selection.source
        CourseDetailSheet(
            courses = listOf(selection.course),
            onEdit = {
                editing = selection
                detail = null
            },
            onDismiss = { detail = null },
            sourceBadge = { "已编辑".takeIf { source?.isEdited == true } },
            canEdit = { source != null },
            onHide = source?.let { item ->
                {
                    vm.hideCourse(owner, item.base, selection.week, state.identity)
                    detail = null
                }
            },
            onRestore = source?.takeIf { it.isEdited }?.let { item ->
                {
                    vm.restoreCourse(owner, item.base, selection.week, state.identity)
                    detail = null
                }
            },
            canRestore = { source?.isEdited == true },
            restoreLabel = "恢复门户版本",
        )
    }
    editing?.let { selection ->
        val source = selection.source
        if (source != null) {
            QuickPortalCourseEditor(
                course = selection.course,
                settings = state.settings,
                onSave = { vm.editCourse(owner, source.base, it, selection.week, state.identity) },
                onHide = { vm.hideCourse(owner, source.base, selection.week, state.identity) },
                onRestore = if (source.isEdited) {
                    { vm.restoreCourse(owner, source.base, selection.week, state.identity) }
                } else null,
                onDismiss = { editing = null },
            )
        }
    }
    loginMethod?.let { initialMethod ->
        val attempt = remember(owner) { vm.beginLogin(owner) }
        QuickPortalLoginDialog(owner, onDismiss = { loginMethod = null }, initialMethod = initialMethod) { session ->
            vm.authenticatedCalendar(attempt, session)
            loginMethod = null
        }
    }
}

@Composable
private fun QuickCalendarMessage(title: String, detail: String? = null) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            detail?.let { Text(it, modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
