package edu.csuft.sap.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import edu.csuft.sap.ui.icons.AppIcons

@Composable
internal fun SapTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    placeholder: String? = null,
    supportingText: String? = null,
    errorMessage: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    persistentLabel: Boolean = false,
    trailingIconLabel: String? = null,
    onTrailingIconClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val supporting = errorMessage ?: supportingText
    val field: @Composable () -> Unit = {
        Box {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = modifier.heightIn(min = 48.dp).semantics {
                    if (persistentLabel) contentDescription = label
                    if (errorMessage != null) error(errorMessage)
                },
                label = if (persistentLabel) null else ({ Text(label) }),
                enabled = enabled,
                singleLine = singleLine,
                minLines = minLines,
                placeholder = placeholder?.let { hint -> { Text(hint) } },
                supportingText = supporting?.let { text ->
                    { Text(text, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                },
                isError = errorMessage != null,
                leadingIcon = leadingIcon,
                trailingIcon = if (trailingIconLabel == null) {
                    trailingIcon
                } else {
                    trailingIcon?.let { icon -> { Box(Modifier.clearAndSetSemantics {}) { icon() } } }
                },
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surface,
                    unfocusedContainerColor = if (persistentLabel) colors.surface else colors.surfaceVariant,
                    errorContainerColor = colors.surface,
                    disabledContainerColor = colors.surfaceVariant,
                ),
            )
            if (trailingIconLabel != null && onTrailingIconClick != null) {
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .size(48.dp)
                        .semantics {
                            contentDescription = trailingIconLabel
                            onClick {
                                onTrailingIconClick()
                                true
                            }
                        }
                )
            }
        }
    }
    if (persistentLabel) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clearAndSetSemantics {})
            field()
        }
    } else {
        field()
    }
}

@Composable
internal fun SapPrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loadingLabel: String? = null,
) {
    val loading = loadingLabel != null
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).semantics { liveRegion = LiveRegionMode.Polite },
        enabled = enabled && !loading,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            disabledContainerColor = if (loading) colors.secondaryContainer else colors.onSurface.copy(alpha = 0.12f),
            disabledContentColor = if (loading) colors.onSecondaryContainer else colors.onSurface.copy(alpha = 0.38f),
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (loading) CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = colors.onSecondaryContainer,
                strokeWidth = 2.dp,
            )
            Text(loadingLabel ?: label)
        }
    }
}

@Composable
internal fun SapListRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    supporting: String? = null,
    enabled: Boolean = true,
    trailing: @Composable () -> Unit = { Icon(AppIcons.ChevronRight, null) },
) {
    val colors = MaterialTheme.colorScheme
    val contentColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
    Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), enabled = enabled, color = colors.surface) {
        ListItem(
            headlineContent = { Text(title, color = contentColor) },
            supportingContent = supporting?.let { value -> { Text(value) } },
            leadingContent = icon?.let { glyph -> { Icon(glyph, null, tint = contentColor) } },
            trailingContent = trailing,
        )
    }
}

@Composable
internal fun SapConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, modifier = Modifier.semantics { heading() }) },
        text = { Text(message) },
        shape = MaterialTheme.shapes.extraLarge,
        confirmButton = {
            if (destructive) {
                TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(confirmLabel, color = MaterialTheme.colorScheme.error)
                }
            } else SapPrimaryButton(confirmLabel, onConfirm)
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
        },
    )
}
