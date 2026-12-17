package edu.csuft.sap.ui.grade

import android.app.Activity
import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EXPIRED = "账号或授权已变化，请重新导出"
private const val EMPTY = "所选范围暂无成绩"

private data class ExportRequest(
    val session: GradeExportSession,
    val term: String? = null,
    val format: GradeExportFormat = GradeExportFormat.MARKDOWN,
)

@Composable
internal fun GradeExportButton(vm: GradeViewModel, state: GradeViewModel.UiState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Keep grades out of saved state. A recreated screen must never resume a previous user's save.
    var selection by remember { mutableStateOf<ExportRequest?>(null) }
    var pending by remember { mutableStateOf<ExportRequest?>(null) }
    fun notifyUser(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK }
        val request = pending
        if (uri == null || request == null) {
            pending = null
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                val message = withContext(Dispatchers.IO) {
                    val session = request.session
                    if (!vm.isExportCurrent(session)) return@withContext EXPIRED
                    val report = gradeExportReport(session.grades, request.term) ?: return@withContext EMPTY
                    val content = when (request.format) {
                        GradeExportFormat.MARKDOWN -> gradeMarkdown(report).toByteArray(Charsets.UTF_8)
                        GradeExportFormat.PDF -> gradePdf(report)
                        GradeExportFormat.EXCEL -> gradeExcel(report)
                    }
                    ensureActive()
                    if (!vm.isExportCurrent(session)) return@withContext EXPIRED
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
                        ensureActive()
                        if (!vm.isExportCurrent(session)) return@withContext EXPIRED
                        output.write(content)
                    }
                    "成绩已保存"
                }
                notifyUser(message)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notifyUser("保存失败，请检查存储空间或更换位置")
            } finally {
                pending = null
            }
        }
    }

    TextButton(enabled = pending == null && !state.syncing, onClick = {
        val session = vm.beginExport()
        when {
            session == null -> notifyUser(EXPIRED)
            session.grades.isEmpty() -> notifyUser(EMPTY)
            else -> selection = ExportRequest(session)
        }
    }) { Text("导出") }

    val request = selection ?: return
    LaunchedEffect(state.exportSession) {
        if (!vm.isExportCurrent(request.session)) {
            selection = null
            notifyUser(EXPIRED)
        }
    }
    val terms = remember(request.session) { gradeExportTerms(request.session.grades) }
    AlertDialog(
        onDismissRequest = { selection = null },
        title = { Text("导出成绩") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("学期范围", style = MaterialTheme.typography.labelLarge)
                (listOf(null) + terms).forEach { term ->
                    ExportChoice(term ?: ALL_TERMS, request.term == term) {
                        selection = request.copy(term = term)
                    }
                }
                Text("文件格式", style = MaterialTheme.typography.labelLarge)
                GradeExportFormat.entries.forEach { format ->
                    ExportChoice(format.label, request.format == format) {
                        selection = request.copy(format = format)
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = { selection = null }) { Text("取消") } },
        confirmButton = {
            Button(onClick = {
                selection = null
                if (!vm.isExportCurrent(request.session)) {
                    notifyUser(EXPIRED)
                } else {
                    pending = request
                    try {
                        val contract = ActivityResultContracts.CreateDocument(request.format.mimeType)
                        picker.launch(contract.createIntent(context, request.format.fileName(request.term)))
                    } catch (_: ActivityNotFoundException) {
                        pending = null
                        notifyUser("无法打开系统文件选择器")
                    }
                }
            }) { Text("保存到手机") }
        },
    )
}

@Composable
private fun ExportChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Text("  $label")
    }
}
