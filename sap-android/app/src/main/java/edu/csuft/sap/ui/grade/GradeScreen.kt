package edu.csuft.sap.ui.grade

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.ui.zIndex
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.data.remote.dto.GradeDto
import edu.csuft.sap.ui.common.EmptyHint
import edu.csuft.sap.ui.common.ErrorRetry
import edu.csuft.sap.ui.common.JwMfaDialog
import edu.csuft.sap.ui.common.LoadingBox
import edu.csuft.sap.ui.common.SapCard
import edu.csuft.sap.ui.common.ScreenHeader
import edu.csuft.sap.ui.common.SyncBar
import edu.csuft.sap.ui.eval.EvalContent
import edu.csuft.sap.ui.exam.ExamContent

/** 两种课表模式共用的教务模块，包含成绩、考试和评教。 */
@Composable
internal fun GradeScreen(modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScreenHeader("成绩")
        Segmented(tab, listOf("成绩", "考试", "评教")) { tab = it }
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> GradesContent()
                1 -> ExamContent()
                else -> EvalContent()
            }
        }
    }
}

@Composable
private fun Segmented(selected: Int, labels: List<String>, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(4.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val sel = i == selected
            Box(
                Modifier.weight(1f)
                    .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(9.dp))
                    .clickable { onSelect(i) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, fontSize = 14.sp,
                    fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal,
                    color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
    state.challenge?.let { challenge ->
        JwMfaDialog(
            challenge,
            onDismiss = { vm.finishVerification(challenge, verified = false) },
            onPassed = { vm.finishVerification(challenge, verified = true) },
            onUnavailable = { reason -> vm.finishVerification(challenge, verified = false, reason = reason) },
        )
    }
    var sub by rememberSaveable { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 错误独立显示，保留上一次成功的同步时间，避免把旧成绩误认为刚取回的结果。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SyncBar(state.syncedAt, state.syncing, error = null, onSync = vm::sync)
                }
                GradeExportButton(vm, state)
            }
            val error = state.error
            if (error != null && state.grades.isNotEmpty()) {
                Text(
                    error, fontSize = 13.sp, color = MaterialTheme.colorScheme.error,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            Box(Modifier.weight(1f)) {
                when {
                    state.noAccount -> EmptyHint("请先在「我的」里绑定教务账号")
                    state.syncing && state.grades.isEmpty() -> LoadingBox()
                    error != null && state.grades.isEmpty() -> ErrorRetry(
                        error,
                        if (state.retryExport) vm::requestExport else vm::sync,
                    )
                    state.grades.isEmpty() -> EmptyHint(if (state.syncedAt == null) "点右上「同步」获取成绩" else "暂无成绩")
                    else -> Column(Modifier.fillMaxSize()) {
                        Segmented(sub, listOf("列表", "分析")) { sub = it }
                        Box(Modifier.weight(1f)) {
                            when (sub) {
                                0 -> GradeList(state.grades)
                                else -> GradeAnalysisPage(state.grades)
                            }
                        }
                    }
                }
            }
        }
        state.exportNotice?.let { notice ->
            Snackbar(
                modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 16.dp, vertical = 4.dp)
                    .zIndex(1f),
            ) { Text(notice) }
        }
    }
}

/** 分析页：可滚动容器包住成绩分析区。 */
@Composable
private fun GradeAnalysisPage(grades: List<GradeDto>) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { GradeAnalysis(grades) }
    }
}

@Composable
private fun GradeList(grades: List<GradeDto>) {
    val stats = remember(grades) { computeGradeStats(grades) }
    val grouped = remember(grades) {
        grades.groupBy { it.term.orEmpty().ifBlank { "" } }.toList().sortedByDescending { it.first }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SapCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    Stat("课程", stats.totalCourses.toString())
                    Stat("总学分", trim(stats.totalCredit))
                    Stat("平均绩点", String.format("%.2f", stats.gpa))
                }
            }
        }
        grouped.forEach { (term, list) ->
            item {
                Text(
                    text = term.ifBlank { "其它" },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 10.dp, start = 4.dp, bottom = 2.dp),
                )
            }
            items(list) { GradeRow(it) }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}

internal fun GradeDto.rowDetails(): String {
    val course = listOfNotNull(
        credit?.takeIf(String::isNotBlank)?.let { "学分 $it" },
        gradePoint?.takeIf(String::isNotBlank)?.let { "绩点 $it" },
        courseAttr?.takeIf(String::isNotBlank),
    )
    val assessment = listOfNotNull(
        examNature?.takeIf(String::isNotBlank)?.let { "考试性质 $it" },
        flag?.takeIf(String::isNotBlank)?.let { "成绩标志 $it" },
    )
    val separator = "  ·  "
    // 带标志的考核信息放在一起，避免把“缓考”拆到两行。
    if (course.isNotEmpty() && !flag.isNullOrBlank()) {
        return course.joinToString(separator) + "\n" + assessment.joinToString(separator)
    }
    return (course + assessment).joinToString(separator)
}

@Composable
private fun GradeRow(g: GradeDto) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(g.courseName ?: "", fontSize = 15.sp, fontWeight = FontWeight.Medium)
            val details = g.rowDetails()
            if (details.isNotEmpty()) {
                Text(
                    text = details,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp, end = 8.dp),
                )
            }
        }
        Text(
            text = g.score ?: "",
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
            color = if (isFailScore(g.score)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
    }
}

private fun trim(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString() else String.format("%.1f", v)
