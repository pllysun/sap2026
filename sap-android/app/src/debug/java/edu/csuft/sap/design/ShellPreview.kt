package edu.csuft.sap.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.ui.common.SapConfirmDialog
import edu.csuft.sap.ui.common.SapContentState
import edu.csuft.sap.ui.common.SapDestination
import edu.csuft.sap.ui.common.SapListRow
import edu.csuft.sap.ui.common.SapNavigationBar
import edu.csuft.sap.ui.common.SapPrimaryButton
import edu.csuft.sap.ui.common.SapScheduleTopBar
import edu.csuft.sap.ui.common.SapStateContent
import edu.csuft.sap.ui.common.SapTextField
import edu.csuft.sap.ui.common.SapTopBar
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.schedule.ScheduleGrid
import edu.csuft.sap.ui.schedule.ScheduleGridViewport
import edu.csuft.sap.ui.schedule.ScheduleWeekHeader
import edu.csuft.sap.ui.schedule.ScheduleWeekState
import edu.csuft.sap.ui.schedule.WeekPickerDialog
import java.time.LocalDate

@Composable
internal fun ShellPreview(start: String) {
    val today = LocalDate.of(2026, 12, 8)
    val weekStart = today.minusDays(1)
    var destination by rememberSaveable { mutableStateOf(
        SapDestination.entries.firstOrNull { it.name.equals(start, ignoreCase = true) } ?: SapDestination.Schedule
    ) }
    var form by rememberSaveable { mutableStateOf(start in listOf("error", "loading", "disabled")) }
    var field by rememberSaveable { mutableStateOf(if (start == "loading") "20260101" else "") }
    var error by rememberSaveable { mutableStateOf(start == "error") }
    var loading by rememberSaveable { mutableStateOf(start == "loading") }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var showWeeks by rememberSaveable { mutableStateOf(false) }
    var selectedWeek by rememberSaveable { mutableStateOf(15) }
    var courseDetails by rememberSaveable { mutableStateOf<String?>(null) }
    val dates = List(7) { weekStart.plusWeeks((selectedWeek - 15).toLong()).plusDays(it.toLong()) }
    val settings = ScheduleSettings(showWeekend = true, rowHeight = 40, sidebarWidth = 32, hideTeacher = true, cardColorIntensityPercent = 32)
    val timetable = !form && destination == SapDestination.Schedule
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                if (form) SapTopBar("账号表单", onBack = { form = false })
                else if (destination == SapDestination.Schedule) {
                    SapScheduleTopBar(
                        title = "第 $selectedWeek 周",
                        visibleDates = dates,
                        showPicker = true,
                        onWeekClick = { showWeeks = true },
                        canShare = false,
                        onShare = {},
                        onSettings = { form = true },
                    )
                } else SapTopBar(destination.label)
            }
        },
        bottomBar = {
            SapNavigationBar(SapDestination.entries, destination) { next ->
                destination = next
                form = false
            }
        },
    ) { insets ->
        Column(
            Modifier.padding(insets).consumeWindowInsets(insets).imePadding().fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (timetable) {
                ScheduleWeekHeader(
                    days = (1..7).toList(),
                    dates = dates,
                    settings = settings,
                    today = today,
                    leadingContent = if (start == "refresh") {
                        { IconButton(onClick = { loading = true }) { Icon(AppIcons.Refresh, "刷新课表") } }
                    } else null,
                )
            }
            if (timetable) {
                ScheduleGridViewport(
                    modifier = Modifier.weight(1f),
                    beforeGrid = {
                        if (loading) SapStateContent("正在加载…", state = SapContentState.Loading)
                    },
                ) { minimumHeight ->
                    ScheduleGrid(
                        days = (1..7).toList(),
                        courses = sampleCourses,
                        periodCount = 12,
                        showNowLine = false,
                        settings = settings,
                        weekDates = dates,
                        onCourseClick = { courseDetails = "${it.name}\n${it.location}" },
                        onEmptyClick = { _, _ -> },
                        minimumHeight = minimumHeight,
                    )
                }
            } else Column(
                Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    form -> {
                        SapTextField(
                            value = field,
                            onValueChange = { field = it; error = false },
                            label = "学号",
                            enabled = !loading && start != "disabled",
                            errorMessage = if (error) "请输入学号后重试" else null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        SapPrimaryButton("继续", {
                            if (field.isBlank()) error = true else loading = true
                        }, Modifier.fillMaxWidth(), enabled = start != "disabled",
                            loadingLabel = if (loading) "正在验证" else null)
                    }
                    destination == SapDestination.Profile -> {
                        SapListRow("账号表单", { form = true }, icon = AppIcons.Profile)
                        SapListRow("恢复默认外观", { confirm = true }, icon = AppIcons.Palette)
                    }
                    destination == SapDestination.Grade -> {
                        SapStateContent("成绩暂时无法加载", state = SapContentState.Error,
                            detail = "请稍后重试", onAction = { destination = SapDestination.Calendar })
                    }
                    destination == SapDestination.Calendar -> {
                        SapStateContent("这一天没有课程安排")
                    }

                }
            }
        }
    }
    if (courseDetails != null) SapConfirmDialog(
        title = "课程详情", message = courseDetails.orEmpty(), confirmLabel = "知道了",
        onDismiss = { courseDetails = null }, onConfirm = { courseDetails = null },
    )
    if (showWeeks) WeekPickerDialog(
        state = ScheduleWeekState.fromTeachingWeek(weekStart.minusWeeks(14), 20, 15),
        selected = selectedWeek,
        onPick = { selectedWeek = it; showWeeks = false },
        onDismiss = { showWeeks = false },
        shortcutLabel = "回到本周",
        onShortcut = { selectedWeek = 15; showWeeks = false },
    )
    if (confirm) SapConfirmDialog(
        title = "恢复默认外观？",
        message = "将恢复默认主题和显示设置。",
        confirmLabel = "恢复",
        onDismiss = { confirm = false },
        onConfirm = { confirm = false },
    )
}


private val sampleCourses = listOf(
    sampleCourse("数据结构", "博文楼 402", 1, 1, 2, 0),
    sampleCourse("大学英语", "博文楼 203", 1, 4, 5, 6),
    sampleCourse("思想道德与法治", "逸夫楼 108", 1, 7, 8, 9),
    sampleCourse("离散数学", "博文楼 302", 2, 3, 4, 4),
    sampleCourse("体育", "东区田径场", 2, 6, 7, 6),
    sampleCourse("数据库原理", "博文楼 309", 2, 10, 11, 0),
    sampleCourse("高等数学", "逸夫楼 210", 3, 1, 2, 4),
    sampleCourse("数据结构", "博文楼 402", 3, 5, 6, 0),
    sampleCourse("计算机组成原理", "实验楼 305", 4, 3, 4, 8),
    sampleCourse("计算机网络", "博文楼 506", 4, 8, 9, 6),
    sampleCourse("大学英语", "博文楼 203", 5, 1, 2, 6),
    sampleCourse("软件工程实践", "实验楼 504", 5, 6, 8, 0),
    sampleCourse("程序设计实训", "实验楼 206", 6, 5, 6, 0),
)

private fun sampleCourse(name: String, room: String, day: Int, start: Int, end: Int, color: Int) =
    DisplayCourse(
        name = name, teacher = "", location = room, day = day, startNode = start, endNode = end,
        weeks = listOf(15), colorIndex = color, isCustom = false,
    )
