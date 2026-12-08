package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalIdentity
import edu.csuft.sap.data.schedule.QuickScheduleCopy
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.data.schedule.QuickTermSettings
import edu.csuft.sap.ui.common.OptionSheet
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickScheduleSettingsDialog(
    owner: String,
    state: QuickScheduleWeeks.State,
    presentation: QuickWeekPresentation,
    baseSettings: ScheduleSettings,
    vm: QuickScheduleViewModel,
    onAddStudent: () -> Unit,
    onOpenCopy: (String) -> Unit,
    onBack: () -> Unit,
) {
    val identity = state.identity
    val calendar = state.calendar
    val scrollState = rememberScrollState()
    var showAppearance by rememberSaveable(owner, identity) { mutableStateOf(false) }
    var showPeriodTimes by rememberSaveable(owner, identity) { mutableStateOf(false) }
    var showStudents by remember(owner) { mutableStateOf(false) }
    var removingStudent by remember(owner) { mutableStateOf<PortalIdentity?>(null) }
    var removalFailed by remember(owner) { mutableStateOf(false) }
    var showTermPicker by remember(owner, identity) { mutableStateOf(false) }
    var showStartDatePicker by remember(owner, identity) { mutableStateOf(false) }
    var showTotalWeeksPicker by remember(owner, identity) { mutableStateOf(false) }
    var copyDraft by remember(owner, identity) { mutableStateOf<QuickScheduleCopy?>(null) }
    var showCopies by remember(owner, identity) { mutableStateOf(false) }
    var copyMessage by remember(owner, identity) { mutableStateOf<String?>(null) }

    FullScreenDialogSurface(
        onDismiss = {
            when {
                showPeriodTimes -> showPeriodTimes = false
                showAppearance -> showAppearance = false
                else -> onBack()
            }
        },
    ) {
        val settings = presentation.settings
            val periods = presentation.periods
            val periodTable = Periods.tableFor(settings.dailyPeriods, periods)
            val previewContext = remember(owner, state, presentation) {
                resolveQuickPersonalizationContext(owner, state, presentation)
            }
            when {
                showPeriodTimes && identity != null -> PeriodTimesScreen(
                    initial = periodTable,
                    onSave = { edited ->
                        if (edited != periodTable) vm.savePeriodTimes(owner, identity, edited + periods.drop(edited.size))
                    },
                    onReset = { vm.savePeriodTimes(owner, identity, Periods.FULL_TEMPLATE) },
                    onBack = { showPeriodTimes = false },
                    saveOnSystemBack = true,
                )
                showAppearance -> SchedulePersonalizationScreen(
                    settings = previewContext.settings,
                    courses = previewContext.courses,
                    selectedWeek = previewContext.selectedWeek,
                    onSave = { updated -> if (identity != null) vm.saveSettings(owner, identity, updated) },
                    appearanceScope = "$owner/$identity",
                    onResetAppearance = { identity != null && vm.resetAppearance(owner, identity, baseSettings) },
                    fixedWeekStart = previewContext.fixedWeekStart,
                    onEditPeriodTimes = if (identity != null) ({ showPeriodTimes = true }) else null,
                    periods = previewContext.periods,
                    previewSource = previewContext.previewSource,
                    highlightedCourseIds = previewContext.highlightedCourseIds,
                    canEditAppearance = previewContext.canEditAppearance,
                    contextDetail = previewContext.contextDetail,
                    onBack = { showAppearance = false },
                )
                else -> ScheduleSettingsPage(onBack, scrollState) {
                    if (state.owner == owner) {
                        ScheduleSettingsHeader("学生账号")
                        ScheduleSettingsCard {
                            val student = state.students.firstOrNull { it.id == identity }
                            ScheduleSettingsNavRow("当前学生账号", student?.label ?: "未登录") { showStudents = true }
                        }
                    }
                    if (identity != null) {
                        ScheduleSettingsHeader("课表")
                        ScheduleSettingsCard {
                            if (calendar.terms.isNotEmpty()) {
                                ScheduleSettingsNavRow("切换学期", calendar.termLabel.orEmpty()) { showTermPicker = true }
                                ScheduleSettingsDivider()
                            }
                            ScheduleSettingsActionRow("另存为新课表", "保存已缓存的周和本地修改") {
                                runCatching { vm.prepareCopy(owner) }.onSuccess { draft ->
                                    if (draft != null) copyDraft = draft
                                    else copyMessage = if (calendar.hasCalendar) {
                                        "当前学期没有已缓存的周"
                                    } else {
                                        "当前显示周尚未缓存"
                                    }
                                }.onFailure { copyMessage = "无法读取课表缓存，请重试" }
                            }
                            ScheduleSettingsDivider()
                            ScheduleSettingsNavRow("课表副本", "${state.copies.size} 份") { showCopies = true }
                        }

                        ScheduleSettingsHeader("显示设置")
                        ScheduleSettingsCard {
                            val startDescription = when {
                                calendar.isManualStartDate -> "手动设置"
                                calendar.startDate != null -> "共享校历"
                                else -> "未设置时按实际日期显示"
                            }
                            ScheduleSettingsValueRow(
                                "开始上课日期",
                                startDescription,
                                calendar.startDate?.toString() ?: "未设置",
                                onClick = { showStartDatePicker = true },
                            )
                            if (calendar.isManualStartDate) {
                                ScheduleSettingsDivider()
                                ScheduleSettingsActionRow("恢复默认开学日期", "使用共享校历") {
                                    vm.updateTermSettings(owner, manualStartDate = null, totalWeeks = calendar.totalWeeks)
                                }
                            }
                            ScheduleSettingsDivider()
                            ScheduleSettingsValueRow(
                                "本学期总周数",
                                "用于计算教学周",
                                "${calendar.totalWeeks} 周",
                                onClick = { showTotalWeeksPicker = true },
                            )
                            ScheduleSettingsDivider()
                            ScheduleSettingsValueRow(
                                "课表时间设置",
                                "自定义每节的起止时间",
                                "${periodTable.first().start}–${periodTable.last().end}",
                                onClick = { showPeriodTimes = true },
                            )
                            ScheduleSettingsDivider()
                            ScheduleSettingsNavRow("个性化", PersonalizationState.summaryLabel) { showAppearance = true }
                        }
                    } else {
                        ScheduleSettingsHeader("显示设置")
                        ScheduleSettingsCard {
                            ScheduleSettingsNavRow("个性化", PersonalizationState.summaryLabel) { showAppearance = true }
                        }
                    }
                    ScheduleReminderSettings(showLeadWhenOff = true)
                }
            }
    }

    if (showTermPicker) {
        OptionSheet(
            title = "选择学期",
            options = calendar.terms,
            selected = calendar.terms.firstOrNull { it.value == calendar.selectedTerm },
            label = { it.label },
            badge = { if (it.current) "本学期" else null },
            onPick = { vm.selectTerm(owner, it.value) },
            onDismiss = { showTermPicker = false },
        )
    }
    if (showStartDatePicker) {
        val initialMillis = calendar.startDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showStartDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val date = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        vm.updateTermSettings(owner, manualStartDate = date.toString(), totalWeeks = calendar.totalWeeks)
                    }
                    showStartDatePicker = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showStartDatePicker = false }) { Text("取消") } },
        ) { DatePicker(state = pickerState) }
    }
    if (showTotalWeeksPicker) {
        OptionSheet(
            title = "本学期总周数",
            options = (QuickTermSettings.MIN_TOTAL_WEEKS..QuickTermSettings.MAX_TOTAL_WEEKS).toList(),
            selected = calendar.totalWeeks,
            label = { "$it 周" },
            onPick = { weeksCount ->
                val manual = if (calendar.isManualStartDate) calendar.startDate?.toString() else null
                vm.updateTermSettings(owner, manualStartDate = manual, totalWeeks = weeksCount)
                showTotalWeeksPicker = false
            },
            onDismiss = { showTotalWeeksPicker = false },
        )
    }
    if (showStudents) {
        AlertDialog(
            onDismissRequest = { showStudents = false },
            title = { Text("切换学生账号") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    state.students.forEach { student ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                vm.selectIdentity(owner, student.id)
                                showStudents = false
                            }, modifier = Modifier.weight(1f)) {
                                Text(if (student.id == identity) "${student.label}（当前）" else student.label)
                            }
                            TextButton(onClick = {
                                showStudents = false
                                removalFailed = false
                                removingStudent = student
                            }) { Text("移除") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showStudents = false
                    onAddStudent()
                }) { Text("添加学生账号") }
            },
            dismissButton = { TextButton(onClick = { showStudents = false }) { Text("取消") } },
        )
    }
    removingStudent?.let { student ->
        AlertDialog(
            onDismissRequest = { removingStudent = null },
            title = { Text("移除学生账号") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("移除「${student.label}」会清除其在本机的门户会话、快速课表缓存和个性化设置。")
                    if (removalFailed) Text("移除失败，请重试。", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (runCatching { vm.removeIdentity(owner, student.id) }.getOrDefault(false)) {
                        removingStudent = null
                    } else {
                        removalFailed = true
                    }
                }) { Text("确认移除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removingStudent = null }) { Text("取消") } },
        )
    }
    copyDraft?.let { draft ->
        if (identity != null) NameDialog(
            title = "另存为新课表",
            hint = draft.coverageLabel,
            initial = draft.name,
            confirmText = "保存",
            onConfirm = { name ->
                val saved = runCatching { vm.saveCopy(owner, identity, draft.copy(name = name)) }.getOrDefault(false)
                if (saved) {
                    copyDraft = null
                    onOpenCopy(draft.id)
                } else {
                    copyDraft = null
                    copyMessage = "无法保存课表副本，请重试"
                }
            },
            onDismiss = { copyDraft = null },
        )
    }
    if (showCopies && state.copies.isNotEmpty()) {
        OptionSheet(
            title = "课表副本",
            options = state.copies,
            selected = null,
            label = { it.name },
            subLabel = { it.coverageLabel },
            onPick = { onOpenCopy(it.id) },
            onDismiss = { showCopies = false },
        )
    }
    val message = copyMessage ?: "当前学生尚无课表副本".takeIf { showCopies && state.copies.isEmpty() }
    if (message != null) {
        val dismiss = {
            copyMessage = null
            showCopies = false
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("课表副本") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = dismiss) { Text("确定") } },
        )
    }
}
