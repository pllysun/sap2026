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
import androidx.compose.material3.CircularProgressIndicator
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
import edu.csuft.sap.data.remote.Outcome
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
    var sharing by remember { mutableStateOf(false) }
    var shareResult by remember { mutableStateOf<Pair<GradeExportSession, GradeShareLink>?>(null) }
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
                    val content = request.format.render(report)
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

    TextButton(enabled = pending == null && !state.syncing && !sharing, onClick = {
        val session = vm.beginExport()
        when {
            session == null -> notifyUser(EXPIRED)
            session.grades.isEmpty() -> notifyUser(EMPTY)
            else -> selection = ExportRequest(session)
        }
    }) { Text("导出") }

    shareResult?.let { (session, link) ->
        if (vm.isExportCurrent(session)) {
            GradeShareResultDialog(
                link = link,
                canManage = { vm.isExportCurrent(session) },
                revoke = { vm.deleteShare(session, link) },
                onClose = { shareResult = null },
                notifyUser = ::notifyUser,
            )
        } else {
            LaunchedEffect(session) { shareResult = null }
        }
    }

    val request = selection ?: return
    LaunchedEffect(state.exportSession) {
        if (!vm.isExportCurrent(request.session)) {
            selection = null
            notifyUser(EXPIRED)
        }
    }
    val terms = remember(request.session) { gradeExportTerms(request.session.grades) }
    AlertDialog(
        onDismissRequest = { if (!sharing) selection = null },
        title = { Text("导出成绩") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("学期范围", style = MaterialTheme.typography.labelLarge)
                (listOf(null) + terms).forEach { term ->
                    ExportChoice(term ?: ALL_TERMS, request.term == term, !sharing) {
                        selection = request.copy(term = term)
                    }
                }
                Text("文件格式", style = MaterialTheme.typography.labelLarge)
                GradeExportFormat.entries.forEach { format ->
                    ExportChoice(format.label, request.format == format, !sharing) {
                        selection = request.copy(format = format)
                    }
                }
                Text(
                    "持有链接的人可在 10 分钟内下载这份成绩。",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(enabled = !sharing, onClick = {
                    if (!vm.isExportCurrent(request.session)) {
                        notifyUser(EXPIRED)
                        return@TextButton
                    }
                    sharing = true
                    scope.launch {
                        try {
                            val reportAndContent = withContext(Dispatchers.IO) {
                                val report = gradeExportReport(request.session.grades, request.term)
                                    ?: return@withContext null
                                report to request.format.render(report)
                            }
                            if (reportAndContent == null) {
                                notifyUser(EMPTY)
                                return@launch
                            }
                            val (report, content) = reportAndContent
                            when (val result = vm.createShare(request.session, request.format,
                                request.term, report, content)) {
                                is Outcome.Success -> {
                                    selection = null
                                    shareResult = request.session to result.data
                                }
                                is Outcome.Error -> notifyUser(when (result.code) {
                                    409 -> "有效链接已达 3 条，仍可保存到手机"
                                    401, 403, 428 -> {
                                        selection = null
                                        EXPIRED
                                    }
                                    else -> "生成链接失败，仍可保存到手机"
                                })
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            notifyUser("生成链接失败，仍可保存到手机")
                        } finally {
                            sharing = false
                        }
                    }
                }) {
                    if (sharing) CircularProgressIndicator(Modifier.heightIn(max = 24.dp))
                    else Text("生成临时链接")
                }
            }
        },
        dismissButton = { TextButton(enabled = !sharing, onClick = { selection = null }) { Text("取消") } },
        confirmButton = {
            Button(enabled = !sharing, onClick = {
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
private fun ExportChoice(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Text("  $label")
    }
}
