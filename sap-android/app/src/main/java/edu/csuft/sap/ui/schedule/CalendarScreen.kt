package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.data.schedule.*
import edu.csuft.sap.ui.common.SapContentState
import edu.csuft.sap.ui.common.SapStateContent
import edu.csuft.sap.ui.common.ScrollSheet
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.delay

@Composable
fun CalendarScreen(
    modifier: Modifier = Modifier,
    vm: ScheduleViewModel = viewModel(),
    initialDate: LocalDate? = null,
    onBack: (() -> Unit)? = null,
) {
    val state by vm.state.collectAsState()
    ScheduleUsageEffect(state)
    CalendarContent(state, modifier, initialDate = initialDate, onBack = onBack)
}

@Composable
internal fun CalendarContent(
    state: ScheduleViewModel.UiState,
    modifier: Modifier = Modifier,
    initialMonthView: Boolean = false,
    initialDate: LocalDate? = null,
    onBack: (() -> Unit)? = null,
) {
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) { while (true) { today = LocalDate.now(); delay(30_000) } }
    var selected by rememberSaveable(initialDate) { mutableStateOf((initialDate ?: today).toString()) }
    var monthValue by rememberSaveable(initialDate) { mutableStateOf(YearMonth.from(initialDate ?: today).toString()) }
    var monthView by rememberSaveable { mutableStateOf(initialMonthView) }
    var previousToday by remember { mutableStateOf(today) }
    LaunchedEffect(today) {
        if (initialDate == null && previousToday != today && selected == previousToday.toString()) {
            selected = today.toString()
            monthValue = YearMonth.from(today).toString()
        }
        previousToday = today
    }
    val date = LocalDate.parse(selected)
    val month = YearMonth.parse(monthValue)
    val dayCourses = remember(state.display, state.settings, date) { coursesOnDate(state.display, state.settings, date) }
    val dayGroups = remember(dayCourses) {
        // 日历按选中日期过滤，不沿用课表页正在查看周的灰显状态。
        groupCourseArrangements(dayCourses.orEmpty().map { it.copy(isThisWeek = true) })
    }
    var detail by remember(date, state.activeProfileId, state.display) { mutableStateOf<CourseGroup?>(null) }
    val ready = state.activeProfileId != null
    val monthDays = remember(state.display, state.settings, month) { calendarMonthDays(state.display, state.settings, month) }
    val monthIndex = remember(monthDays) { monthDays.orEmpty().associateBy { it.date } }
    fun selectDate(value: LocalDate) {
        selected = value.toString()
        monthValue = YearMonth.from(value).toString()
        monthView = false
    }
    CalendarPage(date, today, month, monthView,
        onView = { if (it) { monthValue = YearMonth.from(date).toString(); monthView = true } else selectDate(today) },
        onStep = { if (monthView) monthValue = month.plusMonths(it).toString() else selectDate(date.plusDays(it)) },
        onToday = { selectDate(today) }, modifier = modifier,
        onBack = onBack,
        profile = state.activeProfileName.ifBlank { "当前课表" },
        summary = dayCourses?.takeIf { ready && it.isNotEmpty() }?.let { "${calendarPeriodCount(it)} 节课 · ${dayGroups.size} 项课程" },
    ) {
        when {
            !ready -> item {
                if (state.loading || state.scanning) SapStateContent("正在读取课表…", state = SapContentState.Loading)
                else SapStateContent("还没有课表", detail = "请先在课表页选择或导入")
            }
            dayCourses == null -> item { SapStateContent("请先在课表设置中补充开学日期") }
            monthView -> item {
                CalendarMonthGrid(month, today, date, { monthIndex[it]?.courseCount }, ::selectDate,
                    onMonth = { monthValue = it.toString() })
            }
            dayGroups.isEmpty() -> item { SapStateContent("当日无课", detail = "当前课表中，这一天没有课程安排") }
            else -> items(dayGroups) { group ->
                DayCourseCard(
                    group.first,
                    onClick = { detail = group },
                    location = group.formattedLocationSummary(),
                    teacher = group.teacherSummary,
                    arrangementCount = group.arrangements.size,
                )
            }
        }
    }
    detail?.let { group ->
        ScrollSheet(onDismissRequest = { detail = null }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailHeading()
                Text(group.first.name, style = MaterialTheme.typography.titleLarge)
                Text(date.format(calendarDateFormat), color = MaterialTheme.colorScheme.primary)
                CourseDetailTime(group.first)
                if (group.arrangements.size > 1) Text("${group.arrangements.size} 组授课安排，请按实际选课确认",
                    style = MaterialTheme.typography.bodyMedium)
                group.arrangements.forEach { arrangement ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    CourseDetailPlace(arrangement.location, arrangement.teacher)
                }
            }
        }
    }
}
