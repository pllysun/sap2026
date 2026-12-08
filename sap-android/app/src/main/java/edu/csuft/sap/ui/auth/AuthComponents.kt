package edu.csuft.sap.ui.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import edu.csuft.sap.ui.common.SapTextField
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.icons.AppLogo

@Composable
internal fun AuthPage(content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val compact = maxHeight < 620.dp
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (compact) 8.dp else 32.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 24.dp),
            content = content,
        )
    }
}

@Composable
internal fun AuthHeader(
    title: String,
    description: String? = null,
    icon: ImageVector? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon == null) {
            AppLogo(Modifier.size(40.dp), description = null)
        } else {
            Surface(shape = MaterialTheme.shapes.medium, color = colors.secondaryContainer) {
                Icon(icon, null, Modifier.padding(8.dp).size(24.dp), tint = colors.primary)
            }
        }
        Text(
            title,
            Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
            style = MaterialTheme.typography.titleLarge,
        )
        if (description != null) {
            Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun AuthFormCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun AuthDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().then(modifier),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.extraLarge,
                content = content,
            )
        }
    }
}

@Composable
internal fun AuthStatus(message: String, error: Boolean = false, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth(),
        color = if (error) colors.errorContainer else colors.secondaryContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Text(
            message,
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = if (error) colors.onErrorContainer else colors.onSecondaryContainer,
        )
    }
}

@Composable
internal fun AuthAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).semantics { liveRegion = LiveRegionMode.Polite },
        enabled = enabled,
    ) {
        Text(label, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun AuthCaptcha(bitmap: ImageBitmap?, loading: Boolean, enabled: Boolean, onRefresh: () -> Unit) {
    TextButton(
        onClick = onRefresh,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (bitmap != null) {
                Image(bitmap, "图形验证码", Modifier.widthIn(max = 180.dp).fillMaxWidth().height(56.dp))
            }
            Text(
                when {
                    loading -> "正在加载验证码…"
                    bitmap != null -> "刷新验证码"
                    else -> "点击获取验证码"
                },
                textAlign = TextAlign.Center,
            )
        }
    }
}

internal fun passwordVisibilityLabel(visible: Boolean): String = if (visible) "隐藏密码" else "显示密码"

@Composable
internal fun PasswordVisibilityButton(visible: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            if (visible) AppIcons.Visibility else AppIcons.VisibilityOff,
            passwordVisibilityLabel(visible),
            Modifier.size(20.dp),
        )
    }
}

@Composable
internal fun AuthCodeField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    error: String? = null,
    numeric: Boolean = true,
    supportingText: String? = null,
) {
    SapTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        enabled = enabled,
        errorMessage = error,
        supportingText = supportingText,
        modifier = Modifier.fillMaxWidth(),
        persistentLabel = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (numeric) KeyboardType.NumberPassword else KeyboardType.Password,
        ),
        visualTransformation = PasswordVisualTransformation(),
    )
}
