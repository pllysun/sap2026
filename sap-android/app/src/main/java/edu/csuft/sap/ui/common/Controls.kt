package edu.csuft.sap.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import edu.csuft.sap.ui.theme.SapCardPaper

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
    fieldModifier: Modifier = Modifier,
    trailingIconLabel: String? = null,
    onTrailingIconClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val supporting = errorMessage ?: supportingText
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                errorMessage != null -> colors.error
                !enabled -> colors.onSurfaceVariant
                else -> colors.onSurface
            },
            modifier = Modifier.clearAndSetSemantics {},
        )
        Box {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth().then(fieldModifier).heightIn(min = 48.dp).semantics {
                    contentDescription = label
                    if (errorMessage != null) error(errorMessage)
                },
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
                    unfocusedContainerColor = colors.surfaceVariant,
                    errorContainerColor = colors.surface,
                    disabledContainerColor = colors.surfaceVariant,
                    disabledTextColor = colors.onSurface.copy(alpha = 0.72f),
                    disabledBorderColor = colors.outlineVariant,
                    disabledSupportingTextColor = colors.onSurfaceVariant,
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
    leading: (@Composable () -> Unit)? = null,
    supporting: String? = null,
    enabled: Boolean = true,
    trailing: @Composable () -> Unit = { Icon(AppIcons.ChevronRight, null) },
) {
    val colors = MaterialTheme.colorScheme
    val contentColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.56f)
    val supportingColor = if (enabled) colors.onSurfaceVariant else colors.onSurfaceVariant.copy(alpha = 0.72f)
    val leadingSlot: (@Composable () -> Unit)? = leading ?: icon?.let { glyph ->
        { Icon(glyph, null, tint = contentColor) }
    }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
        enabled = enabled,
        color = Color.Transparent,
    ) {
        ListItem(
            headlineContent = { Text(title, style = MaterialTheme.typography.bodyLarge, color = contentColor) },
            supportingContent = supporting?.let { value ->
                { Text(value, style = MaterialTheme.typography.bodySmall, color = supportingColor) }
            },
            leadingContent = leadingSlot,
            trailingContent = trailing,
            colors = ListItemDefaults.colors(
                containerColor = Color.Transparent,
                headlineColor = contentColor,
                supportingColor = supportingColor,
                trailingIconColor = supportingColor,
            ),
        )
    }
}

@Composable
internal fun SapSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .padding(start = 4.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

@Composable
internal fun SapSectionCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    borderless: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val border = if (borderless) null else BorderStroke(1.dp, colors.outlineVariant)
    val paper = if (borderless) SapCardPaper else colors.surface
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            enabled = enabled,
            shape = MaterialTheme.shapes.large,
            color = paper,
            border = border,
        ) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = paper,
            border = border,
        ) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
internal fun SapSectionDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
internal fun SapActionTile(
    title: String,
    supporting: String,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailingTop: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val titleColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.56f)
    val supportingColor = if (enabled) colors.onSurfaceVariant else colors.onSurfaceVariant.copy(alpha = 0.72f)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 104.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
                .semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading()
                if (trailingTop != null) Box { trailingTop() }
            }
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = titleColor)
                Text(supporting, style = MaterialTheme.typography.bodySmall, color = supportingColor)
            }
        }
    }
}

@Composable
internal fun SapStatusBanner(
    message: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    title: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val container = if (isError) colors.errorContainer else colors.primaryContainer
    val content = if (isError) colors.onErrorContainer else colors.onPrimaryContainer
    val borderColor = if (isError) colors.error.copy(alpha = 0.28f) else colors.primary.copy(alpha = 0.24f)
    Surface(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = container,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = if (isError) AppIcons.Info else AppIcons.Check,
                contentDescription = null,
                tint = content,
                modifier = Modifier.padding(top = 2.dp).size(18.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!title.isNullOrBlank()) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = content)
                }
                Text(message, style = MaterialTheme.typography.bodySmall, color = content)
            }
        }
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
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = { Text(title, modifier = Modifier.semantics { heading() }) },
        text = { Text(message, modifier = Modifier.verticalScroll(rememberScrollState())) },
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
