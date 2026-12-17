package edu.csuft.sap.ui.grade

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import edu.csuft.sap.BuildConfig
import edu.csuft.sap.data.remote.Outcome
import edu.csuft.sap.data.remote.dto.GradeShareDto
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class GradeShareLink(val id: String, val url: String, val expiresAt: Long)

private val receivePath = Regex("api/jw/grade-share/receive#[A-Za-z0-9_-]+")

internal fun gradeShareLink(dto: GradeShareDto, baseUrl: String = BuildConfig.BASE_URL): GradeShareLink? {
    if (!receivePath.matches(dto.path) || dto.id.isBlank() || dto.expiresAt <= dto.createdAt) return null
    val url = (baseUrl.trimEnd('/') + "/").toHttpUrl().resolve(dto.path) ?: return null
    return GradeShareLink(dto.id, url.toString(), dto.expiresAt)
}

private val expiryFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)

@Composable
internal fun GradeShareResultDialog(
    link: GradeShareLink,
    canManage: () -> Boolean,
    revoke: suspend () -> Outcome<Unit>,
    onClose: () -> Unit,
    notifyUser: (String) -> Unit,
    listing: GradeShareListing? = null,
    onRevoked: () -> Unit = onClose,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revoking by remember(link) { mutableStateOf(false) }
    var confirmingDeletion by remember(link) { mutableStateOf(false) }
    var expired by remember(link) { mutableStateOf(System.currentTimeMillis() >= link.expiresAt) }
    LaunchedEffect(link) {
        delay((link.expiresAt - System.currentTimeMillis()).coerceAtLeast(0))
        expired = true
    }
    val expiresText = remember(link) {
        Instant.ofEpochMilli(link.expiresAt).atZone(ZoneId.systemDefault()).format(expiryFormatter)
    }

    fun ifAvailable(action: () -> Unit) {
        when {
            !canManage() -> onClose()
            System.currentTimeMillis() >= link.expiresAt -> expired = true
            else -> try {
                action()
            } catch (_: ActivityNotFoundException) {
                notifyUser("设备上没有可用的应用")
            }
        }
    }

    fun deleteLink() {
        ifAvailable {
            revoking = true
            scope.launch {
                try {
                    when (val result = revoke()) {
                        is Outcome.Success -> {
                            notifyUser("链接已删除")
                            onRevoked()
                        }
                        is Outcome.Error -> if (result.code == 404 || result.code == 410) {
                            expired = true
                            if (listing != null) onRevoked()
                        } else {
                            notifyUser("删除失败，请重试")
                        }
                    }
                } finally {
                    revoking = false
                }
            }
        }
    }

    if (confirmingDeletion && !expired) {
        AlertDialog(
            onDismissRequest = { if (!revoking) confirmingDeletion = false },
            title = { Text("删除这条链接？") },
            text = {
                Column {
                    listing?.let {
                        Text("${it.scope} · ${it.format.label}")
                        Text(it.creationLabel)
                    }
                    Text("删除后链接立即失效。")
                }
            },
            confirmButton = {
                TextButton(enabled = !revoking, onClick = ::deleteLink) {
                    Text(if (revoking) "正在删除…" else "确认删除")
                }
            },
            dismissButton = {
                TextButton(enabled = !revoking, onClick = { confirmingDeletion = false }) { Text("取消") }
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = { if (!revoking) onClose() },
        title = { Text(if (expired) "链接已失效" else "成绩分享链接") },
        text = {
            if (!expired) Column {
                listing?.let {
                    Text("${it.scope} · ${it.format.label}")
                    Text(it.creationLabel)
                }
                Text("链接有效至 $expiresText")
                TextButton(enabled = !revoking, onClick = {
                    ifAvailable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url))) }
                }) { Text("打开链接") }
                TextButton(enabled = !revoking, onClick = {
                    ifAvailable {
                        val clip = ClipData.newPlainText("成绩分享链接", link.url)
                        clip.description.extras = PersistableBundle().apply {
                            putBoolean("android.content.extra.IS_SENSITIVE", true)
                        }
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                        notifyUser("链接已复制")
                    }
                }) { Text("复制链接") }
                TextButton(enabled = !revoking, onClick = {
                    ifAvailable {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, link.url)
                        }
                        context.startActivity(Intent.createChooser(send, "分享链接"))
                    }
                }) { Text("系统分享") }
                TextButton(enabled = !revoking, onClick = {
                    if (listing == null) deleteLink() else ifAvailable { confirmingDeletion = true }
                }) { Text(if (revoking) "正在删除…" else "删除链接") }
            }
        },
        confirmButton = { TextButton(enabled = !revoking, onClick = onClose) { Text("完成") } },
    )
}
