package edu.csuft.sap.ui.grade

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.data.remote.dto.GradeDto
import edu.csuft.sap.ui.common.AcademicPage
import edu.csuft.sap.ui.common.AcademicSection
import edu.csuft.sap.ui.common.SapCard
import edu.csuft.sap.ui.common.ScreenHeader
import edu.csuft.sap.ui.eval.EvalContent
import edu.csuft.sap.ui.exam.ExamContent

/** 两种课表模式共用的教务模块，包含成绩、考试和评教。 */
@Composable
internal fun GradeScreen(modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    AcademicShell(tab, { tab = it }, modifier) {
        when (tab) {
            0 -> GradesContent()
            1 -> ExamContent()
            else -> EvalContent()
        }
    }
}

@Composable
internal fun AcademicShell(
    tab: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val labels = listOf("成绩", "考试", "评教")
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            ScreenHeader(labels[tab])
            AcademicTabs(tab, labels, onSelect, Modifier.align(Alignment.CenterHorizontally))
            Box(Modifier.weight(1f), propagateMinConstraints = true) { content() }
        }
    }
}

@Composable
private fun AcademicTabs(
    selected: Int,
    labels: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    horizontalInset: Dp = 16.dp,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = horizontalInset).padding(top = 8.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Surface(
                selected = active,
                onClick = { onSelect(index) },
                modifier = Modifier.weight(1f).semantics { role = Role.Tab },
                shape = MaterialTheme.shapes.medium,
                color = if (active) colors.primaryContainer else colors.surface,
                contentColor = if (active) colors.onPrimaryContainer else colors.onSurface,
            ) {
                Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun GradesContent(vm: GradeViewModel = viewModel()) {
    DisposableEffect(vm) {
        vm.open()
        onDispose(vm::close)
    }
    val state by vm.state.collectAsState()
    GradesPage(state, vm::sync)
}

@Composable
internal fun GradesPage(state: GradeViewModel.UiState, onSync: () -> Unit) {
    var sub by rememberSaveable { mutableIntStateOf(0) }
    val grades = state.grades
    AcademicPage(
        noAccount = state.noAccount,
        syncing = state.syncing,
        syncedAt = state.syncedAt,
        error = state.error,
        hasContent = grades.isNotEmpty(),
        emptyTitle = if (state.syncedAt == null) "暂无成绩，请点击同步" else "暂无成绩",
        onSync = onSync,
    ) {
        item { AcademicTabs(sub, listOf("列表", "分析"), { sub = it }, horizontalInset = 0.dp) }
        if (sub == 0) {
            item { GradeSummary(grades) }
            grades.groupBy { it.term.orEmpty() }.toSortedMap(compareByDescending { it }).forEach { (term, list) ->
                item { AcademicSection(term.ifBlank { "其它" }) }
                items(list) { GradeRow(it) }
            }
        } else {
            item { GradeAnalysis(grades) }
        }
    }
}

@Composable
private fun GradeSummary(grades: List<GradeDto>) {
    val totalCredit = grades.sumOf { it.credit?.toDoubleOrNull() ?: 0.0 }
    val gpaPairs = grades.mapNotNull {
        val credit = it.credit?.toDoubleOrNull()
        val points = it.gradePoint?.toDoubleOrNull()
        if (credit != null && points != null && credit > 0) credit to points else null
    }
    val gpa = if (gpaPairs.isNotEmpty()) {
        gpaPairs.sumOf { it.first * it.second } / gpaPairs.sumOf { it.first }
    } else 0.0
    SapCard {
        GradeMetrics(
            listOf("课程" to grades.size.toString(), "总学分" to trim(totalCredit), "平均绩点" to "%.2f".format(gpa)),
        )
    }
}

@Composable
internal fun GradeMetrics(metrics: List<Pair<String, String>>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth / LocalDensity.current.fontScale >= 224.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                metrics.forEach { (label, value) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(value, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                metrics.forEach { (label, value) -> GradeMetricLine(label, value) }
            }
        }
    }
}

@Composable
internal fun GradeMetricLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
    }
}

@Composable
private fun GradeRow(grade: GradeDto) {
    SapCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(grade.courseName.orEmpty(), style = MaterialTheme.typography.titleMedium)
                val fields = listOfNotNull(
                    grade.credit?.let { "学分 $it" },
                    grade.gradePoint?.takeIf { it.isNotBlank() }?.let { "绩点 $it" },
                    grade.courseAttr,
                )
                if (fields.isNotEmpty()) Text(
                    fields.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            grade.score?.takeIf { it.isNotBlank() }?.let { score ->
                Column(Modifier.fillMaxWidth(0.32f), horizontalAlignment = Alignment.End) {
                    Text(
                        score,
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.End,
                        color = if (isFail(score)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        if (isFail(score)) "未通过" else "成绩",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun isFail(score: String): Boolean =
    score.toDoubleOrNull()?.let { it < 60 } ?: (score.contains("不及格") || score.contains("不合格"))

private fun trim(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else "%.1f".format(value)
