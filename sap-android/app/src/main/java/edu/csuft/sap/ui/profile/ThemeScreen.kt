package edu.csuft.sap.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.icons.ChevronIcon
import edu.csuft.sap.ui.theme.ThemeState

/** 主题色（辅色）设置：预设色板 + 取色盘自定义。简约白为主，辅色用于全局强调。 */
@Composable
fun ThemeScreen(modifier: Modifier = Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    val accent = ThemeState.accent
    var showPicker by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBar("主题色", onBack)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {

            // 预览
            ThemeCard {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp).background(accent, CircleShape))
                    Column(Modifier.padding(start = 14.dp).weight(1f)) {
                        Text("辅色预览", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text("当前 ${hexOf(accent)}", fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                    }
                    Box(
                        Modifier.background(accent, RoundedCornerShape(999.dp)).padding(horizontal = 16.dp, vertical = 7.dp),
                    ) { Text("按钮", fontSize = 13.sp, color = onColorOf(accent)) }
                }
            }

            SectionLabel("预设")
            ThemeCard {
                Column(Modifier.padding(12.dp)) {
                    ThemeState.PRESETS.chunked(5).forEach { rowItems ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                            rowItems.forEach { (name, color) ->
                                Swatch(
                                    name = name,
                                    color = color,
                                    selected = sameColor(color, accent),
                                    onClick = { ThemeState.setAccent(context, color) },
                                )
                            }
                        }
                    }
                }
            }

            SectionLabel("自定义")
            ThemeCard {
                Row(
                    Modifier.fillMaxWidth().clickable { showPicker = true }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(24.dp).background(accent, CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
                    Text("取色盘自定义…", fontSize = 16.sp, modifier = Modifier.padding(start = 12.dp).weight(1f))
                    ChevronIcon()
                }
            }

            Text(
                "辅色用于全局强调：底栏选中、按钮、开关、今日高亮、课程编辑里的选周等。主色保持简约白。",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 14.dp, start = 4.dp, end = 4.dp), lineHeight = 18.sp,
            )
        }
    }

    if (showPicker) {
        ColorPickerDialog(
            initial = accent,
            onConfirm = { ThemeState.setAccent(context, it); showPicker = false },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
private fun Swatch(name: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 2.dp),
    ) {
        Box(
            Modifier.size(44.dp).background(color, CircleShape)
                .then(if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(AppIcons.Check, contentDescription = "已选", tint = onColorOf(color), modifier = Modifier.size(22.dp))
        }
        Text(name, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 5.dp))
    }
}

// ---------- 取色盘 ----------

@Composable
internal fun ColorPickerDialog(initial: Color, onConfirm: (Color) -> Unit, onDismiss: () -> Unit) {
    val hsv = remember {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) }
    }
    var hue by rememberSaveable { mutableFloatStateOf(hsv[0]) }
    var sat by rememberSaveable { mutableFloatStateOf(hsv[1]) }
    var value by rememberSaveable { mutableFloatStateOf(hsv[2]) }
    val color = Color.hsv(hue, sat, value)
    var hexInput by rememberSaveable { mutableStateOf<String?>(null) }
    val validRgb = hexInput?.let(::parseRgbHex)
    val invalidHex = hexInput != null && validRgb == null
    val configuration = LocalConfiguration.current
    val compactHeight = configuration.screenHeightDp <= 420
    val sideBySide = compactHeight && configuration.screenWidthDp >= 600

    fun updateColorFromHex(text: String) {
        hexInput = text
        val rgbValue = parseRgbHex(text) ?: return
        val next = FloatArray(3)
        android.graphics.Color.colorToHSV(rgbValue or 0xFF000000.toInt(), next)
        hue = next[0]
        sat = next[1]
        value = next[2]
    }

    val hexField: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(32.dp).background(color, MaterialTheme.shapes.small)
                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small),
            )
            OutlinedTextField(
                value = hexInput ?: hexOf(color),
                onValueChange = ::updateColorFromHex,
                modifier = Modifier.weight(1f),
                label = { Text("辅色色值") },
                singleLine = true,
                isError = invalidHex,
                supportingText = if (invalidHex) {
                    { Text("输入 6 位十六进制色值，例如 256455。") }
                } else null,
            )
        }
    }
    val spectrum: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(if (compactHeight) 8.dp else 12.dp)) {
            SatValPanel(
                hue = hue, sat = sat, value = value,
                onChange = { s, v -> hexInput = null; sat = s; value = v },
                modifier = Modifier.fillMaxWidth().height(if (compactHeight) 72.dp else 104.dp),
            )
            HueBar(
                hue = hue,
                onChange = { hexInput = null; hue = it },
                modifier = Modifier.fillMaxWidth().height(48.dp),
            )
        }
    }

    AlertDialog(
        modifier = if (sideBySide) {
            Modifier.widthIn(max = 552.dp).fillMaxWidth().imePadding()
        } else {
            Modifier.imePadding()
        },
        properties = DialogProperties(usePlatformDefaultWidth = !sideBySide),
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text("取色盘", Modifier.semantics { heading() }) },
        text = {
            val scrollable = Modifier.verticalScroll(rememberScrollState())
            if (sideBySide) {
                Row(scrollable, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.weight(1f)) { hexField() }
                    Box(Modifier.weight(1f)) { spectrum() }
                }
            } else {
                Column(scrollable, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (compactHeight) hexField()
                    spectrum()
                    if (!compactHeight) hexField()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(validRgb?.let { Color(it or 0xFF000000.toInt()) } ?: color)
            }, enabled = !invalidHex, modifier = Modifier.heightIn(min = 48.dp)) { Text("使用辅色") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
        },
    )
}

@Composable
private fun SatValPanel(hue: Float, sat: Float, value: Float, onChange: (Float, Float) -> Unit, modifier: Modifier) {
    val hueColor = Color.hsv(hue, 1f, 1f)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val latestChange by rememberUpdatedState(onChange)
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos -> emitSV(pos, size, latestChange) },
                ) { change, _ -> emitSV(change.position, size, latestChange) }
            }
            .pointerInput(Unit) {
                detectTapGestures { pos -> emitSV(pos, size, latestChange) }
            },
    ) {
        drawRect(brush = Brush.horizontalGradient(listOf(Color.White, hueColor)))
        drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val cx = (sat * this.size.width).coerceIn(0f, this.size.width)
        val cy = ((1f - value) * this.size.height).coerceIn(0f, this.size.height)
        drawCircle(Color.Black.copy(alpha = 0.45f), radius = 9.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = 4.dp.toPx()))
        drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = 2.5.dp.toPx()))
    }
}

@Composable
private fun HueBar(hue: Float, onChange: (Float) -> Unit, modifier: Modifier) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val latestChange by rememberUpdatedState(onChange)
    val hueColors = remember { (0..6).map { Color.hsv(it * 60f, 1f, 1f) } }
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos -> emitHue(pos.x, size, latestChange) },
                ) { change, _ -> emitHue(change.position.x, size, latestChange) }
            }
            .pointerInput(Unit) {
                detectTapGestures { pos -> emitHue(pos.x, size, latestChange) }
            },
    ) {
        drawRect(brush = Brush.horizontalGradient(hueColors))
        val x = ((hue / 360f) * this.size.width).coerceIn(0f, this.size.width)
        val r = this.size.height / 2f - 1.5.dp.toPx()
        drawCircle(Color.Black.copy(alpha = 0.4f), radius = r + 1.dp.toPx(), center = Offset(x, this.size.height / 2f), style = Stroke(width = 3.dp.toPx()))
        drawCircle(Color.White, radius = r, center = Offset(x, this.size.height / 2f), style = Stroke(width = 2.5.dp.toPx()))
    }
}

private fun emitSV(pos: Offset, size: IntSize, onChange: (Float, Float) -> Unit) {
    if (size.width <= 0 || size.height <= 0) return
    val s = (pos.x / size.width).coerceIn(0f, 1f)
    val v = (1f - pos.y / size.height).coerceIn(0f, 1f)
    onChange(s, v)
}

private fun emitHue(x: Float, size: IntSize, onChange: (Float) -> Unit) {
    if (size.width <= 0) return
    onChange((x / size.width).coerceIn(0f, 1f) * 360f)
}

// ---------- 共用 ----------

private val rgbHexPattern = Regex("#?[0-9a-fA-F]{6}")

private fun parseRgbHex(text: String): Int? = text.trim().takeIf(rgbHexPattern::matches)
    ?.removePrefix("#")?.toIntOrNull(16)

internal fun hexOf(c: Color): String = "#%06X".format(0xFFFFFF and c.toArgb())

private fun onColorOf(c: Color): Color = if (c.luminance() > 0.55f) Color(0xFF1F2329) else Color.White

/** 量化到 ARGB 比较，避免浮点误差导致选中态判断失败。 */
private fun sameColor(a: Color, b: Color): Boolean = a.toArgb() == b.toArgb()

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(AppIcons.Back, "返回") }
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ThemeCard(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))) { content() }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 18.dp, bottom = 8.dp, start = 4.dp))
}
