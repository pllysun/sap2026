package edu.csuft.sap.ui.grade

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.PrivacyConsents
import edu.csuft.sap.data.remote.Outcome
import edu.csuft.sap.di.Graph
import edu.csuft.sap.ui.common.AcademicPrivacyDialog
import edu.csuft.sap.ui.common.EmptyHint
import edu.csuft.sap.ui.common.ErrorRetry
import edu.csuft.sap.ui.common.LoadingBox
import edu.csuft.sap.ui.common.ScreenHeader
import edu.csuft.sap.ui.profile.AcademicBindDialog
import edu.csuft.sap.ui.profile.ProfileViewModel

@Composable
internal fun QuickGradeScreen(owner: String, profileVm: ProfileViewModel, onCancel: () -> Unit) {
    val online = ConnectivityState.online
    val hasConsent = PrivacyConsents.hasAcademic(owner)
    var binding by remember(owner, online) { mutableStateOf(false) }
    var retry by remember(owner) { mutableIntStateOf(0) }
    var account by remember(owner, online, hasConsent) { mutableStateOf<Outcome<String?>?>(null) }

    LaunchedEffect(owner, online, hasConsent, retry) {
        if (online && hasConsent) account = Graph.accountManager.prepareQuickGradeAccount()
    }

    val result = account
    if (online && hasConsent && result is Outcome.Success && result.data != null) {
        GradeScreen(gradesOnly = true)
        return
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("成绩")
        when {
            !online -> EmptyHint("当前离线，联网后可查看成绩")
            !hasConsent -> AcademicPrivacyDialog(owner, onAccepted = {}, onDismiss = onCancel)
            result is Outcome.Error -> ErrorRetry(result.message, onRetry = {
                account = null
                retry++
            })
            result is Outcome.Success -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Button(onClick = { binding = true }) { Text("绑定教务账号") }
            }
            else -> LoadingBox()
        }
    }

    if (binding) {
        AcademicBindDialog(
            vm = profileVm,
            onBound = {
                binding = false
                account = null
                retry++
            },
            onDismiss = { binding = false },
        )
    }
}
