package edu.csuft.sap.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.account.AppMode
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.data.account.PrivacyConsents
import edu.csuft.sap.ui.auth.AuthAction
import edu.csuft.sap.ui.auth.AuthDialog
import edu.csuft.sap.ui.auth.AuthHeader
import edu.csuft.sap.ui.auth.AuthStatus
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.profile.PrivacyScreen

/** 已登录账号后续获得完整能力时，进入教务模式前补齐协议。 */
@Composable
fun AcademicPrivacyGate() {
    val currentOwner by CurrentAccount.uid.collectAsState()
    val owner = currentOwner?.takeIf(String::isNotBlank) ?: "_"
    if (!ConnectivityState.online || !MemberState.accessResolved ||
        !MemberState.hasFullAppFeatures ||
        (MemberState.mode != AppMode.JW && MemberState.pendingAcademicOwner != owner) ||
        owner == "_" || PrivacyConsents.hasAcademic(owner)) return
    val context = LocalContext.current
    AcademicPrivacyDialog(
        owner = owner,
        onAccepted = { MemberState.setMode(context, AppMode.JW) },
        onDismiss = { MemberState.cancelAcademicRequest(context, owner) },
    )
}

@Composable
internal fun AcademicPrivacyDialog(owner: String, onAccepted: () -> Unit, onDismiss: () -> Unit) {
    var error by remember(owner) { mutableStateOf<String?>(null) }
    AcademicPrivacyContent(
        error = error,
        onDismiss = onDismiss,
        onAccept = {
            runCatching {
                if (CurrentAccount.key == owner && MemberState.accessResolved &&
                    MemberState.hasFullAppFeatures && ConnectivityState.online) {
                    PrivacyConsents.accept(owner, academic = true)
                    onAccepted()
                }
            }.onFailure { error = "无法保存协议确认，请重试" }
        },
    )
}

@Composable
internal fun AcademicPrivacyContent(error: String?, onDismiss: () -> Unit, onAccept: () -> Unit) {
    AuthDialog(onDismiss = onDismiss, modifier = Modifier.fillMaxHeight(0.88f)) {
        BoxWithConstraints {
            val maxActionsHeight = maxHeight * 0.6f
            Column {
                PrivacyScreen(
                    modifier = Modifier.weight(1f),
                    onBack = onDismiss,
                    member = true,
                    memberHeader = { AuthHeader("授权教务功能", "教务功能隐私协议", AppIcons.Academic) },
                )
                HorizontalDivider()
                Column(
                    Modifier.fillMaxWidth().heightIn(max = maxActionsHeight).verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    error?.let { AuthStatus(it, error = true) }
                    AuthAction("暂不使用", onDismiss, Modifier.fillMaxWidth())
                    SapPrimaryButton("同意并使用", onAccept, Modifier.fillMaxWidth())
                }
            }
        }
    }
}
