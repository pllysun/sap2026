package edu.csuft.sap.ui.exam

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.data.remote.dto.ExamDto
import edu.csuft.sap.ui.common.AcademicPage
import edu.csuft.sap.ui.common.SapCard
import edu.csuft.sap.ui.common.TermSelector

@Composable
fun ExamContent(modifier: Modifier = Modifier, vm: ExamViewModel = viewModel()) {
    DisposableEffect(vm) {
        vm.open()
        onDispose(vm::close)
    }
    val state by vm.state.collectAsState()
    ExamPage(state, vm::sync, vm::selectTerm, modifier)
}

@Composable
internal fun ExamPage(
    state: ExamViewModel.UiState,
    onSync: () -> Unit,
    onSelectTerm: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AcademicPage(
        noAccount = state.noAccount,
        syncing = state.syncing,
        syncedAt = state.syncedAt,
        error = state.error,
        hasContent = state.exams.isNotEmpty(),
        emptyTitle = "该学期暂无考试安排",
        onSync = onSync,
        modifier = modifier,
        filters = { TermSelector(state.terms, state.selectedTerm, onSelectTerm) },
    ) {
        items(state.exams) { ExamCard(it) }
    }
}

@Composable
private fun ExamCard(exam: ExamDto) {
    SapCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(exam.courseName.orEmpty(), style = MaterialTheme.typography.titleMedium)
            ExamField("时间", exam.time)
            ExamField("考场", exam.room)
            ExamIdentifiers(exam.seat, exam.admissionTicket)
        }
    }
}

@Composable
private fun ExamIdentifiers(seat: String?, ticket: String?) {
    if (seat.isNullOrBlank() || ticket.isNullOrBlank()) {
        ExamField("座位", seat)
        ExamField("准考证", ticket)
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 300.dp && LocalDensity.current.fontScale <= 1.3f) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ExamField("座位", seat, Modifier.weight(1f))
                ExamField("准考证", ticket, Modifier.weight(2f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExamField("座位", seat)
                ExamField("准考证", ticket)
            }
        }
    }
}

@Composable
private fun ExamField(label: String, value: String?, modifier: Modifier = Modifier) {
    if (value.isNullOrBlank()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
