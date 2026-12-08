package edu.csuft.sap.ui.eval

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.data.remote.dto.EvalAnswerRequest
import edu.csuft.sap.data.remote.dto.EvalFormDto
import edu.csuft.sap.data.remote.dto.EvalQuestionDto
import edu.csuft.sap.data.remote.dto.EvalResultDto
import edu.csuft.sap.data.remote.dto.EvalTaskDto
import edu.csuft.sap.data.remote.dto.TermDto
import edu.csuft.sap.ui.common.AcademicPage
import edu.csuft.sap.ui.common.AcademicSection
import edu.csuft.sap.ui.common.SapStatusBanner
import edu.csuft.sap.ui.common.SapPrimaryButton
import edu.csuft.sap.ui.common.SapTextField
import edu.csuft.sap.ui.common.SapCard
import edu.csuft.sap.ui.common.TermSelector
import java.util.Locale
import kotlin.math.abs

/**
 * 新教学质量保障系统评教。
 *
 * 页面只展示本地缓存；用户点击「同步」后才会访问学校平台并替换缓存。
 */
@Composable
fun EvalContent(modifier: Modifier = Modifier, vm: EvalViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    EvalPage(
        state, vm::sync, vm::selectRound, vm::autoEvaluate, vm::openForm,
        vm::closeForm, vm::submitManual, vm::dismissResults, modifier,
    )
}

@Composable
internal fun EvalPage(
    state: EvalViewModel.UiState,
    onSync: () -> Unit,
    onSelectRound: (Long) -> Unit,
    onAutoEvaluate: () -> Unit,
    onOpenForm: (EvalTaskDto) -> Unit,
    onCloseForm: () -> Unit,
    onSubmitManual: (List<EvalAnswerRequest>) -> Unit,
    onDismissResults: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmAuto by remember { mutableStateOf(false) }
    val terms = state.rounds.mapNotNull { round ->
        round.id?.let { id ->
            TermDto(id.toString(), round.name?.takeIf { it.isNotBlank() } ?: "评教任务 $id",
                current = round.status == "进行中")
        }
    }
    AcademicPage(
        noAccount = state.noAccount,
        syncing = state.syncing,
        syncedAt = state.syncedAt,
        error = state.error,
        hasContent = state.pending.isNotEmpty() || state.done.isNotEmpty(),
        emptyTitle = if (state.syncedAt == null) "暂无内容，请点击同步获取评教信息" else "暂无评教",
        onSync = onSync,
        syncEnabled = !state.busy,
        modifier = modifier,
        filters = {
            TermSelector(
                terms = terms,
                selected = state.selectedRoundId?.toString(),
                onSelect = { selected -> selected.toLongOrNull()?.let(onSelectRound) },
                sheetTitle = "选择评教年份",
                enabled = !state.busy,
            )
        },
    ) {
        evalItems(state, onAuto = { confirmAuto = true }, onManual = onOpenForm)
    }

    if (confirmAuto) {
        val count = state.pending.count { it.status == 0 }
        AlertDialog(
            onDismissRequest = { confirmAuto = false },
            title = { Text("一键满评") },
            text = {
                Text(
                    if (state.restrictHighest) {
                        "将对 $count 门待评课程提交平台允许的最高分和默认好评。该任务禁止所有题均为最高分，" +
                            "当前量表通常会得到 99.99 分。\n\n提交后通常无法修改，确定继续？"
                    } else {
                        "将对 $count 门待评课程提交满分和默认好评。\n\n提交后通常无法修改，确定继续？"
                    },
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmAuto = false; onAutoEvaluate() }) {
                    Text("确认提交", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = { TextButton(onClick = { confirmAuto = false }) { Text("取消") } },
        )
    }

    if (state.formLoading) LoadingFormDialog()
    state.form?.let { form ->
        ManualEvalDialog(
            form = form,
            submitting = state.manualSubmitting,
            serverError = state.manualError,
            onDismiss = onCloseForm,
            onSubmit = onSubmitManual,
        )
    }
    state.results?.let { ResultsDialog(it, onDismissResults) }
}

private fun LazyListScope.evalItems(
    state: EvalViewModel.UiState,
    onAuto: () -> Unit,
    onManual: (EvalTaskDto) -> Unit,
) {
    val pending = state.pending
    val done = state.done
    val actionable = pending.count { it.status == 0 }
    if (pending.isNotEmpty()) {
        item { AcademicSection(if (actionable > 0) "待评价 $actionable 门" else "待评价") }
        if (actionable > 0) {
            item {
                SapCard {
                    Text(
                        if (state.restrictHighest) {
                            "一键提交平台最高合法分（当前量表通常为 99.99）和默认好评，也可逐门手动填写。"
                        } else "一键提交满分和默认好评，也可逐门手动填写。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    SapPrimaryButton(
                        label = if (state.autoError == null) "一键满评全部待评课程" else "重新尝试一键满评",
                        enabled = !state.busy,
                        onClick = onAuto,
                        modifier = Modifier.fillMaxWidth(),
                        loadingLabel = if (state.submitting) "提交中…" else null,
                    )
                    state.autoError?.let { message ->
                        SapStatusBanner(message, Modifier.padding(top = 8.dp), isError = true, title = "提交失败")
                    }
                }
            }
        }
        items(pending) { task ->
            val error = state.formError?.takeIf { it.first == task }?.second
            EvalRow(task, pendingRow = true, onManual = onManual, manualEnabled = !state.busy, formError = error)
        }
    }
    if (done.isNotEmpty()) {
        item { AcademicSection("已评价") }
        items(done) { EvalRow(it, pendingRow = false, onManual = onManual) }
    }
}

@Composable
private fun EvalRow(
    task: EvalTaskDto,
    pendingRow: Boolean,
    onManual: (EvalTaskDto) -> Unit,
    manualEnabled: Boolean = true,
    formError: String? = null,
) {
    SapCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(task.courseName ?: "未命名课程", style = MaterialTheme.typography.titleMedium)
            val detail = listOfNotNull(task.teacher, task.typeName, task.college).joinToString(" · ")
            if (detail.isNotBlank()) Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (pendingRow && task.status == 0) {
                if (formError != null) SapStatusBanner(formError, isError = true, title = "评价表加载失败")
                OutlinedButton(
                    enabled = manualEnabled,
                    onClick = { onManual(task) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.medium,
                ) { Text(if (formError == null) "手动填写" else "重新加载评价表") }
            } else {
                Text(
                    if (pendingRow) task.statusText ?: "评价中"
                    else task.score?.let { "已评价 · $it" } ?: task.statusText ?: "已评价",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (pendingRow) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun LoadingFormDialog() {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("正在加载评价表") },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Text("正在读取平台原始量表…", modifier = Modifier.padding(start = 12.dp))
            }
        },
        confirmButton = {},
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ManualEvalDialog(
    form: EvalFormDto,
    submitting: Boolean,
    serverError: String?,
    onDismiss: () -> Unit,
    onSubmit: (List<EvalAnswerRequest>) -> Unit,
) {
    val values = remember(form.courseId) {
        mutableStateMapOf<Long, String>().apply {
            form.questions.forEach { q ->
                if (q.type == "问答题" && q.indexId != null) put(q.indexId, form.defaultComment.orEmpty())
            }
        }
    }
    val multiples = remember(form.courseId) { mutableStateMapOf<Long, Set<Long>>() }
    var validation by remember(form.courseId) { mutableStateOf<BuiltAnswers?>(null) }
    var pendingAnswers by remember(form.courseId) { mutableStateOf<List<EvalAnswerRequest>?>(null) }
    val total = calculateTotal(form, values)
    val allHighest = form.restrictHighest && allScoredAtHighest(form, values)
    val error = validation?.takeIf { it.questionId == null }?.error ?: serverError
    val errorPosition = remember { BringIntoViewRequester() }
    LaunchedEffect(error) {
        if (error != null) errorPosition.bringIntoView()
    }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("手动填写", modifier = Modifier.semantics { heading() }) },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    form.courseName ?: "课程评价",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val context = listOfNotNull(form.teacher, form.typeName).joinToString(" · ")
                if (context.isNotBlank()) {
                    Text(context, style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("当前总分", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${formatScore(total)} / ${formatScore(form.maxTotal)}",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (allHighest) {
                    Text(
                        "当前所有评分题都是最高分，源站不允许这样提交，请至少调整一项。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                error?.let {
                    SapStatusBanner(
                        it,
                        Modifier.bringIntoViewRequester(errorPosition),
                        isError = true,
                        title = if (serverError != null) "提交失败" else null,
                    )
                }
                Spacer(Modifier.height(8.dp))
                form.questions.forEach { question ->
                    QuestionEditor(
                        question = question,
                        value = question.indexId?.let { values[it] }.orEmpty(),
                        selected = question.indexId?.let { multiples[it] }.orEmpty(),
                        enabled = !submitting,
                        fieldError = validation?.takeIf { it.questionId != null && it.questionId == question.indexId }?.error,
                        onValueChanged = { newValue ->
                            question.indexId?.let { values[it] = newValue }
                            if (validation?.questionId == question.indexId) validation = null
                        },
                        onMultipleChanged = { newValue ->
                            question.indexId?.let { multiples[it] = newValue }
                            if (validation?.questionId == question.indexId) validation = null
                        },
                    )
                }
            }
        },
        confirmButton = {
            SapPrimaryButton(
                label = if (serverError == null) "提交评价" else "重新提交",
                loadingLabel = if (submitting) "提交中…" else null,
                onClick = {
                    val built = buildAnswers(form, values, multiples)
                    validation = built.takeIf { it.error != null }
                    if (built.error == null) pendingAnswers = built.answers
                },
            )
        },
        dismissButton = {
            TextButton(enabled = !submitting, onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("取消")
            }
        },
    )

    pendingAnswers?.let { answers ->
        AlertDialog(
            onDismissRequest = { pendingAnswers = null },
            title = { Text("确认提交评价") },
            text = { Text("本次总分 ${formatScore(total)}，提交后通常无法修改，确定继续？") },
            confirmButton = {
                TextButton(onClick = { pendingAnswers = null; onSubmit(answers) }) { Text("确认提交") }
            },
            dismissButton = { TextButton(onClick = { pendingAnswers = null }) { Text("返回检查") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuestionEditor(
    question: EvalQuestionDto,
    value: String,
    selected: Set<Long>,
    enabled: Boolean,
    fieldError: String?,
    onValueChanged: (String) -> Unit,
    onMultipleChanged: (Set<Long>) -> Unit,
) {
    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(fieldError) {
        if (fieldError != null) bringIntoView.bringIntoView()
    }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        question.section?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = type.labelMedium, color = colors.primary)
        }
        Text(
            "${question.order}. ${question.title.orEmpty()}${if (question.required) "（必填）" else ""}",
            style = type.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        question.remark?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = type.bodySmall, color = colors.onSurfaceVariant)
        }
        when (question.type) {
            "单选题", "多选题" -> {
                val single = question.type == "单选题"
                Column(if (single) Modifier.selectableGroup() else Modifier) {
                    question.options.forEach { option ->
                        val id = option.id ?: return@forEach
                        val isChecked = if (single) value == id.toString() else id in selected
                        val modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        val control = if (single) {
                            modifier.selectable(isChecked, enabled = enabled, role = Role.RadioButton) {
                                onValueChanged(id.toString())
                            }
                        } else {
                            modifier.toggleable(isChecked, enabled = enabled, role = Role.Checkbox) {
                                onMultipleChanged(if (it) selected + id else selected - id)
                            }
                        }
                        Row(control, verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (single) RadioButton(selected = isChecked, onClick = null, enabled = enabled)
                            else Checkbox(checked = isChecked, onCheckedChange = null, enabled = enabled)
                            Text(
                                option.title.orEmpty() +
                                    if (single && question.scored) "（${formatScore(option.score)} 分）" else "",
                                style = type.bodyMedium,
                            )
                        }
                    }
                    if (fieldError != null) Text(
                        fieldError,
                        style = type.bodySmall,
                        color = colors.error,
                        modifier = Modifier.semantics {
                            error(fieldError)
                            liveRegion = LiveRegionMode.Polite
                        },
                    )
                }
            }
            else -> {
                val scoring = question.type == "打分题"
                val fillIn = question.type == "填空题"
                SapTextField(
                    value = value,
                    onValueChange = onValueChanged,
                    label = when {
                        scoring -> "0～${formatScore(question.maxScore)} 分"
                        fillIn -> "答案"
                        else -> "自定义评价"
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = enabled,
                    singleLine = scoring,
                    minLines = if (scoring || fillIn) 1 else 3,
                    supportingText = if (fillIn) "多个空请用 | 分隔" else null,
                    errorMessage = fieldError,
                    keyboardOptions = KeyboardOptions(keyboardType = if (scoring) KeyboardType.Decimal else KeyboardType.Text),
                )
            }
        }
        HorizontalDivider()
    }
}

private data class BuiltAnswers(val answers: List<EvalAnswerRequest>, val error: String? = null, val questionId: Long? = null)
private data class ScorePoint(val value: Double, val minimum: Double, val maximum: Double)

private fun buildAnswers(
    form: EvalFormDto,
    values: Map<Long, String>,
    multiples: Map<Long, Set<Long>>,
): BuiltAnswers {
    val answers = mutableListOf<EvalAnswerRequest>()
    val scored = mutableListOf<ScorePoint>()
    form.questions.forEach { question ->
        val id = question.indexId ?: return BuiltAnswers(emptyList(), "评价表包含无效题目")
        val raw = values[id].orEmpty().trim()
        val label = "第${question.order}题"
        fun invalid(message: String) = BuiltAnswers(emptyList(), message, id)
        when (question.type) {
            "打分题" -> {
                if (question.required && raw.isBlank()) return invalid("$label 为必填项")
                val number = raw.takeIf { it.isNotBlank() }?.toDoubleOrNull()
                if (raw.isNotBlank() && number == null) return invalid("$label 分数格式不正确")
                if (number != null && (number < 0 || number > question.maxScore)) {
                    return invalid("$label 应在 0～${formatScore(question.maxScore)} 分之间")
                }
                if (number != null && question.scoringType != 0 && number % 1.0 != 0.0) {
                    return invalid("$label 只能填写整数")
                }
                answers += EvalAnswerRequest(indexId = id, score = number)
                if (question.scored) scored += ScorePoint(
                    number ?: 0.0,
                    if (question.scoringType == 1) 1.0 else 0.0,
                    question.maxScore,
                )
            }
            "单选题" -> {
                val optionId = raw.toLongOrNull()
                if (question.required && optionId == null) return invalid("请选择 $label")
                val option = question.options.firstOrNull { it.id == optionId }
                if (optionId != null && option == null) return invalid("$label 选项无效")
                answers += EvalAnswerRequest(indexId = id, optionId = optionId)
                if (question.scored) scored += ScorePoint(
                    option?.score ?: 0.0,
                    question.options.minOfOrNull { it.score } ?: 0.0,
                    question.options.maxOfOrNull { it.score } ?: 0.0,
                )
            }
            "多选题" -> {
                val selected = multiples[id].orEmpty().toList()
                if (question.required && selected.isEmpty()) return invalid("请选择 $label")
                answers += EvalAnswerRequest(indexId = id, optionIds = selected)
            }
            "填空题" -> {
                val parts = raw.split('|').map { it.trim() }
                if (question.required && (raw.isBlank() || parts.any { it.isBlank() })) {
                    return invalid("请完整填写 $label")
                }
                answers += EvalAnswerRequest(indexId = id, values = parts)
            }
            else -> {
                if (question.required && raw.isBlank()) return invalid("$label 为必填项")
                answers += EvalAnswerRequest(indexId = id, text = raw)
            }
        }
    }
    if (scored.isNotEmpty() && form.restrictHighest && scored.all { same(it.value, it.maximum) }) {
        return BuiltAnswers(emptyList(), "平台不允许所有评分题均为最高分，请至少调整一项")
    }
    if (scored.isNotEmpty() && form.restrictLowest && scored.all { same(it.value, it.minimum) }) {
        return BuiltAnswers(emptyList(), "平台不允许所有评分题均为最低分，请至少调整一项")
    }
    return BuiltAnswers(answers)
}

private fun calculateTotal(
    form: EvalFormDto,
    values: Map<Long, String>,
): Double = form.questions.sumOf { question ->
    if (!question.scored || question.indexId == null) 0.0
    else when (question.type) {
        "打分题" -> values[question.indexId].orEmpty().toDoubleOrNull() ?: 0.0
        "单选题" -> {
            val id = values[question.indexId].orEmpty().toLongOrNull()
            question.options.firstOrNull { it.id == id }?.score ?: 0.0
        }
        else -> 0.0
    }
}

private fun allScoredAtHighest(
    form: EvalFormDto,
    values: Map<Long, String>,
): Boolean {
    val scored = form.questions.filter { it.scored && (it.type == "打分题" || it.type == "单选题") }
    if (scored.isEmpty()) return false
    return scored.all { question ->
        val id = question.indexId ?: return@all false
        when (question.type) {
            "打分题" -> values[id].orEmpty().toDoubleOrNull()?.let { same(it, question.maxScore) } == true
            "单选题" -> {
                val optionId = values[id].orEmpty().toLongOrNull()
                val selected = question.options.firstOrNull { it.id == optionId } ?: return@all false
                val maximum = question.options.maxOfOrNull { it.score } ?: return@all false
                same(selected.score, maximum)
            }
            else -> false
        }
    }
}

private fun same(a: Double, b: Double): Boolean = abs(a - b) < 0.000001

private fun formatScore(value: Double): String = String.format(Locale.US, "%.2f", value)
    .trimEnd('0').trimEnd('.')

@Composable
private fun ResultsDialog(results: List<EvalResultDto>, onDismiss: () -> Unit) {
    val ok = results.count { it.success }
    val processing = results.count { it.pending }
    val skipped = results.count { it.skipped }
    val summary = buildList {
        add("成功 $ok")
        if (processing > 0) add("处理中 $processing")
        if (skipped > 0) add("未尝试 $skipped")
        add("共 ${results.size}")
    }.joinToString(" · ")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("评价结果", modifier = Modifier.semantics { heading() }) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(summary, style = MaterialTheme.typography.bodyMedium)
                results.forEach { result ->
                    val marker = when {
                        result.success -> "✓"
                        result.pending -> "…"
                        result.skipped -> "—"
                        else -> "✗"
                    }
                    val markerColor = when {
                        result.success -> MaterialTheme.colorScheme.primary
                        result.pending -> MaterialTheme.colorScheme.tertiary
                        result.skipped -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.error
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            marker,
                            color = markerColor,
                            fontWeight = FontWeight.Medium,
                        )
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(result.courseName ?: result.teacher.orEmpty(), fontSize = 14.sp)
                            result.teacher?.takeIf { result.courseName != null }?.let {
                                Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                when {
                                    result.success -> "评价成功${result.score?.let { "  ·  $it 分" } ?: ""}"
                                    result.pending -> result.message ?: "源站正在处理，请稍后同步确认"
                                    else -> result.message ?: "失败"
                                },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } },
    )
}
