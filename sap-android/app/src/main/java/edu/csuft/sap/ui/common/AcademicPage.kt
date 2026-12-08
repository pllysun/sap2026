package edu.csuft.sap.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun AcademicPage(
    noAccount: Boolean,
    syncing: Boolean,
    syncedAt: Long?,
    error: String?,
    hasContent: Boolean,
    emptyTitle: String,
    onSync: () -> Unit,
    modifier: Modifier = Modifier,
    filters: (@Composable () -> Unit)? = null,
    syncEnabled: Boolean = true,
    content: LazyListScope.() -> Unit,
) {
    val blockingError = !syncing && !hasContent && syncedAt == null && error != null
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!noAccount && !blockingError) {
                item { SyncBar(syncedAt, syncing, error, onSync, enabled = syncEnabled) }
            }
            if (!noAccount && filters != null) item { filters() }
            when {
                noAccount -> item {
                    SapStateContent("需要绑定教务账号", detail = "请先在「我的」里绑定教务账号")
                }
                hasContent -> content()
                syncing -> item { SapStateContent("正在同步", state = SapContentState.Loading) }
                blockingError -> item {
                    SapStateContent(
                        "同步失败",
                        state = SapContentState.Error,
                        detail = error,
                        onAction = onSync,
                    )
                }
                else -> item { SapStateContent(emptyTitle) }
            }
        }
    }
}

@Composable
internal fun AcademicSection(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.semantics { heading() },
    )
}
