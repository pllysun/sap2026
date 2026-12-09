package edu.csuft.sap.ui.schedule

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.ScheduleAppearanceLimits
import edu.csuft.sap.data.schedule.ScheduleBackgroundStore
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.withDefaultQuickAppearance
import edu.csuft.sap.data.schedule.withDefaultPersonalization
import edu.csuft.sap.ui.common.SapConfirmDialog
import edu.csuft.sap.ui.common.SapSectionCard
import edu.csuft.sap.ui.common.SapTopBar
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.profile.ColorPickerDialog
import edu.csuft.sap.ui.profile.hexOf
import edu.csuft.sap.ui.theme.SapDateFont
import edu.csuft.sap.ui.theme.SapPalette
import edu.csuft.sap.ui.theme.SapTheme
import edu.csuft.sap.ui.theme.withSapDateDigits
import java.io.File
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal val scheduleDayNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

@Composable
internal fun SchedulePersonalizationScreen(
    settings: ScheduleSettings,
    courses: List<DisplayCourse>,
    selectedWeek: Int,
    onSave: (ScheduleSettings) -> Unit,
    fixedWeekStart: LocalDate? = null,
    onEditPeriodTimes: (() -> Unit)? = null,
    periods: List<Period> = Periods.current,
    previewSource: PersonalizationPreviewSource = if (courses.isEmpty()) {
        PersonalizationPreviewSource.Example
    } else {
        PersonalizationPreviewSource.Schedule
    },
    highlightedCourseIds: Set<String> = emptySet(),
    canEditAppearance: Boolean = true,
    contextDetail: String? = null,
    useSharedState: Boolean = true,
    appearanceScope: String = "",
    onResetAppearance: (() -> Boolean)? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var localLayout by rememberSaveable { mutableStateOf(WeekLayout.Grid) }
    var localPalette by rememberSaveable { mutableStateOf(SapPalette.Forest) }
    var localAccentArgb by rememberSaveable { mutableStateOf<Int?>(null) }
    val layout = if (useSharedState) PersonalizationState.layout else localLayout
    val palette = if (useSharedState) PersonalizationState.palette else localPalette
    val customAccent = if (useSharedState) PersonalizationState.customAccent else localAccentArgb?.let { Color(it) }
    SapTheme(palette, customAccent ?: palette.accent) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            SchedulePersonalizationContent(
                settings = settings,
                courses = courses,
                selectedWeek = selectedWeek,
                onSave = onSave,
                fixedWeekStart = fixedWeekStart,
                onEditPeriodTimes = onEditPeriodTimes,
                periods = periods,
                previewSource = previewSource,
                highlightedCourseIds = highlightedCourseIds,
                canEditAppearance = canEditAppearance,
                contextDetail = contextDetail,
                layout = layout,
                palette = palette,
                customAccent = customAccent,
                onLayout = {
                    if (useSharedState) PersonalizationState.selectLayout(context, it) else localLayout = it
                },
                onPalette = {
                    if (useSharedState) {
                        PersonalizationState.selectPalette(context, it)
                    } else if (it != localPalette) {
                        localPalette = it
                        localAccentArgb = null
                    }
                },
                onAccent = {
                    if (useSharedState) PersonalizationState.selectCustomAccent(context, it)
                    else localAccentArgb = it.toArgb()
                },
                onResetGeneral = {
                    if (useSharedState) {
                        PersonalizationState.resetGeneral(context)
                    } else {
                        localLayout = WeekLayout.Grid
                        localPalette = SapPalette.Forest
                        localAccentArgb = null
                    }
                },
                appearanceScope = appearanceScope,
                onResetAppearance = onResetAppearance,
                onBack = onBack,
            )
        }
    }
}

private enum class PersonalizationDialog { Accent, GeneralReset, AppearanceReset }

private enum class PersonalizationSection(val label: String) {
    Layout("课表布局"),
    Palette("主体配色"),
    Accent("自定义辅色"),
    Appearance("当前课表外观"),
    Reset("恢复默认"),
}

@Composable
private fun SchedulePersonalizationContent(
    settings: ScheduleSettings,
    courses: List<DisplayCourse>,
    selectedWeek: Int,
    onSave: (ScheduleSettings) -> Unit,
    fixedWeekStart: LocalDate?,
    onEditPeriodTimes: (() -> Unit)?,
    periods: List<Period>,
    previewSource: PersonalizationPreviewSource,
    highlightedCourseIds: Set<String>,
    canEditAppearance: Boolean,
    contextDetail: String?,
    layout: WeekLayout,
    palette: SapPalette,
    customAccent: Color?,
    onLayout: (WeekLayout) -> Unit,
    onPalette: (SapPalette) -> Unit,
    onAccent: (Color) -> Unit,
    onResetGeneral: () -> Unit,
    appearanceScope: String,
    onResetAppearance: (() -> Boolean)?,
    onBack: () -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    var cropBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var decodingImage by remember { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf<PersonalizationDialog?>(null) }
    var pendingAppearanceScope by rememberSaveable { mutableStateOf<String?>(null) }
    val canConfirmAppearance = canEditAppearance && pendingAppearanceScope == appearanceScope
    LaunchedEffect(dialog, canConfirmAppearance) {
        if (dialog == PersonalizationDialog.AppearanceReset && !canConfirmAppearance) dialog = null
    }
    var expandedSection by rememberSaveable { mutableStateOf<PersonalizationSection?>(PersonalizationSection.Layout) }
    val activeExpanded = if (!canEditAppearance && expandedSection == PersonalizationSection.Appearance) {
        PersonalizationSection.Layout
    } else {
        expandedSection
    }
    val accent = customAccent ?: palette.accent
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun showResetResult(message: String) {
        snackbar.currentSnackbarData?.dismiss()
        scope.launch { snackbar.showSnackbar(message) }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                decodingImage = true
                runCatching { ScheduleBackgroundStore.decodeSelected(context, uri) }
                    .onSuccess { cropBitmap = it }
                    .onFailure { Toast.makeText(context, "图片读取失败，请换一张重试", Toast.LENGTH_SHORT).show() }
                decodingImage = false
            }
        }
    }

    fun commit(next: ScheduleSettings) {
        if (!canEditAppearance) return
        draft = next
        onSave(next)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { SapTopBar("个性化", onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar, Modifier.widthIn(max = 640.dp)) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).wrapContentWidth().widthIn(max = 640.dp).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            fun sectionHeader(section: PersonalizationSection) {
                item(key = section.name) {
                    PersonalizationSectionHeader(section, activeExpanded == section) {
                        expandedSection = if (activeExpanded == section) null else section
                    }
                }
            }

            item(key = "Preview") {
                PersonalizationWeekPreview(
                    settings = draft,
                    sourceCourses = courses,
                    week = selectedWeek,
                    fixedWeekStart = fixedWeekStart,
                    periods = periods,
                    source = previewSource,
                    layout = layout,
                    highlightedCourseIds = highlightedCourseIds,
                    contextDetail = contextDetail,
                )
            }
            sectionHeader(PersonalizationSection.Layout)
            if (activeExpanded == PersonalizationSection.Layout) {
                item(key = "LayoutOptions") {
                    SectionContent { PersonalizationLayoutOptions(layout, onLayout) }
                }
            }

            sectionHeader(PersonalizationSection.Palette)
            if (activeExpanded == PersonalizationSection.Palette) {
                item(key = "PaletteOptions") {
                    SectionContent { PersonalizationPaletteOptions(palette, onPalette) }
                }
            }

            sectionHeader(PersonalizationSection.Accent)
            if (activeExpanded == PersonalizationSection.Accent) {
                item(key = "AccentOptions") {
                    SectionContent {
                        PersonalizationAccentRow(accent, hexOf(accent), customAccent != null) {
                            dialog = PersonalizationDialog.Accent
                        }
                    }
                }
            }

            if (canEditAppearance) {
                sectionHeader(PersonalizationSection.Appearance)
            }
            if (canEditAppearance && activeExpanded == PersonalizationSection.Appearance) {
                item(key = "CourseColors") {
                    AppearanceGroup("课程颜色") {
                        AppearanceSlider(
                            title = "默认课表颜色浓淡",
                            value = draft.colorIntensityPercent.toFloat(),
                            range = ScheduleAppearanceLimits.COLOR_INTENSITY,
                            valueText = "${draft.colorIntensityPercent}%" + if (draft.colorIntensityPercent == 100) " · 默认" else "",
                            onValueChange = { draft = draft.copy(cardColorIntensityPercent = it.roundToInt()) },
                            onValueChangeFinished = { onSave(draft) },
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("0% · 淡", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("200% · 浓", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp).toggleable(
                                value = draft.colorIntensityAffectsCustom,
                                role = Role.Checkbox,
                                onValueChange = { commit(draft.copy(colorIntensityAffectsCustom = it)) },
                            ).padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("同时调整自建课程", fontSize = 14.sp)
                                Text("自己创建的课程也跟随调整", fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Checkbox(checked = draft.colorIntensityAffectsCustom, onCheckedChange = null)
                        }
                    }
                }
                item(key = "DisplayOptions") {
                    AppearanceGroup("布局与显示") {
                        AppearanceSlider(
                            title = "课表高度",
                            value = draft.rowHeightDp.toFloat(),
                            range = ScheduleAppearanceLimits.ROW_HEIGHT,
                            valueText = "${draft.rowHeightDp} dp",
                            onValueChange = { draft = draft.copy(rowHeight = it.roundToInt()) },
                            onValueChangeFinished = { onSave(draft) },
                        )
                        AppearanceSlider(
                            title = "侧边栏宽度",
                            value = draft.sidebarWidthDp.toFloat(),
                            range = ScheduleAppearanceLimits.SIDEBAR_WIDTH,
                            valueText = "${draft.sidebarWidthDp} dp",
                            onValueChange = { draft = draft.copy(sidebarWidth = it.roundToInt()) },
                            onValueChangeFinished = { onSave(draft) },
                        )
                        AppearanceSlider(
                            title = "顶部表头高度",
                            value = draft.headerHeightDp.toFloat(),
                            range = ScheduleAppearanceLimits.HEADER_HEIGHT,
                            valueText = "${draft.headerHeightDp} dp",
                            onValueChange = { draft = draft.copy(headerHeight = it.roundToInt()) },
                            onValueChangeFinished = { onSave(draft) },
                        )
                        AppearanceSwitch("显示周末", draft.showWeekend) {
                            commit(draft.copy(showWeekend = it))
                        }
                        if (fixedWeekStart == null) {
                            AppearanceSwitch("显示非本周课程", draft.showNonWeek) {
                                commit(draft.copy(showNonWeek = it))
                            }
                        } else {
                            AppearanceSwitch("周日作为一周开始", draft.weekStartSunday) {
                                commit(draft.copy(weekStartSunday = it))
                            }
                            AppearanceSwitch("显示当前时间线", draft.showNowLine) {
                                commit(draft.copy(showNowLine = it))
                            }
                            AppearanceSlider(
                                title = "默认每日节数",
                                value = draft.dailyPeriods.toFloat(),
                                range = 8..16,
                                valueText = "${draft.dailyPeriods} 节",
                                onValueChange = { draft = draft.copy(periodsPerDay = it.roundToInt()) },
                                onValueChangeFinished = { onSave(draft) },
                            )
                        }
                        if (onEditPeriodTimes != null) {
                            TextButton(onClick = onEditPeriodTimes) { Text("课表时间设置") }
                        }
                    }
                }

                item(key = "CardText") {
                    AppearanceGroup("文字") {
                        AppearanceSlider(
                            title = "课程卡字号",
                            value = draft.cardFontSizeSp.toFloat(),
                            range = ScheduleAppearanceLimits.CARD_FONT_SIZE,
                            valueText = "${draft.cardFontSizeSp} sp",
                            onValueChange = { draft = draft.copy(cardFontSize = it.roundToInt()) },
                            onValueChangeFinished = { onSave(draft) },
                        )
                        AppearanceSlider(
                            title = "文字缩放比例",
                            value = (draft.cardScale * 100f),
                            range = ScheduleAppearanceLimits.TEXT_SCALE,
                            valueText = "${(draft.cardScale * 100).roundToInt()}%",
                            onValueChange = { draft = draft.copy(cardTextScale = it.roundToInt()) },
                            onValueChangeFinished = { onSave(draft) },
                        )
                        AppearanceSwitch("隐藏上课地点", draft.hideLocation) {
                            commit(draft.copy(hideLocation = it))
                        }
                        AppearanceSwitch("隐藏授课老师", draft.hideTeacher) {
                            commit(draft.copy(hideTeacher = it))
                        }
                        AppearanceSwitch("文字水平居中", draft.centerTextHorizontally) {
                            commit(draft.copy(centerTextHorizontally = it))
                        }
                        AppearanceSwitch("文字垂直居中", draft.centerTextVertically) {
                            commit(draft.copy(centerTextVertically = it))
                        }
                    }
                }

                item(key = "CardStyle") {
                    AppearanceGroup("课程卡") {
                        Text("边框样式", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(0 to "无", 1 to "实线", 2 to "虚线").forEach { (value, label) ->
                                FilterChip(
                                    selected = draft.borderStyle == value,
                                    onClick = { commit(draft.copy(cardBorderStyle = value)) },
                                    label = { Text(label) },
                                )
                            }
                        }
                        AppearanceSlider(
                            title = "圆角半径",
                            value = draft.cornerRadiusDp.toFloat(),
                            range = ScheduleAppearanceLimits.CORNER_RADIUS,
                            valueText = "${draft.cornerRadiusDp} dp",
                            onValueChange = { draft = draft.copy(cardCornerRadius = it.roundToInt()) },
                            onValueChangeFinished = { onSave(draft) },
                        )
                        AppearanceSlider(
                            title = "内部填充",
                            value = draft.innerPaddingDp.toFloat(),
                            range = ScheduleAppearanceLimits.INNER_PADDING,
                            valueText = "${draft.innerPaddingDp} dp",
                            onValueChange = { draft = draft.copy(cardInnerPadding = it.roundToInt()) },
                            onValueChangeFinished = { onSave(draft) },
                        )
                        AppearanceSlider(
                            title = "外部间距",
                            value = draft.outerSpacingDp.toFloat(),
                            range = ScheduleAppearanceLimits.OUTER_SPACING,
                            valueText = "${draft.outerSpacingDp} dp",
                            onValueChange = { draft = draft.copy(cardOuterSpacing = it.roundToInt()) },
                            onValueChangeFinished = { onSave(draft) },
                        )
                        AppearanceSlider(
                            title = "不透明度",
                            value = draft.opacityFraction * 100f,
                            range = ScheduleAppearanceLimits.OPACITY,
                            valueText = "${(draft.opacityFraction * 100).roundToInt()}%",
                            onValueChange = { draft = draft.copy(cardOpacity = it.roundToInt()) },
                            onValueChangeFinished = { onSave(draft) },
                        )
                    }
                }

                item(key = "ScheduleBackground") {
                    AppearanceGroup("课表背景") {
                        Text(
                            "从相册选择后可拖动、缩放并裁剪；只会读取你选中的图片。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        draft.backgroundImagePath?.takeIf { File(it).isFile }?.let { path ->
                            AsyncImage(
                                model = File(path),
                                contentDescription = "当前课表背景",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(96.dp).padding(top = 10.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                        }
                        Column(
                            Modifier.fillMaxWidth().padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                enabled = !decodingImage,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    when {
                                        decodingImage -> "正在读取图片"
                                        draft.backgroundImagePath.isNullOrBlank() -> "选择图片"
                                        else -> "更换图片"
                                    },
                                )
                            }
                            if (!draft.backgroundImagePath.isNullOrBlank()) {
                                TextButton(
                                    onClick = {
                                        ScheduleBackgroundStore.deleteOwned(context, draft.backgroundImagePath)
                                        commit(draft.copy(backgroundImagePath = null))
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) { Text("移除背景", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }

            sectionHeader(PersonalizationSection.Reset)
            if (activeExpanded == PersonalizationSection.Reset) {
                item(key = "ResetOptions") {
                    SectionContent {
                        TextButton(
                            onClick = { dialog = PersonalizationDialog.GeneralReset },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("恢复通用个性化") }
                        if (canEditAppearance) {
                            TextButton(
                                onClick = {
                                    pendingAppearanceScope = appearanceScope
                                    dialog = PersonalizationDialog.AppearanceReset
                                },
                                modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
                            ) { Text("恢复当前课表外观", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }

    cropBitmap?.let { bitmap ->
        BackgroundCropDialog(
            bitmap = bitmap,
            onCancel = { cropBitmap = null },
            onSaved = { path ->
                ScheduleBackgroundStore.deleteOwned(context, draft.backgroundImagePath)
                commit(draft.copy(backgroundImagePath = path))
                cropBitmap = null
            },
        )
    }

    val resetDialogGutter = if (LocalConfiguration.current.screenWidthDp < 360) 8.dp else 0.dp
    when (dialog) {
        PersonalizationDialog.Accent -> ColorPickerDialog(
            initial = accent,
            onConfirm = { onAccent(it); dialog = null },
            onDismiss = { dialog = null },
        )
        PersonalizationDialog.GeneralReset -> SapConfirmDialog(
            title = "恢复通用个性化？",
            message = "恢复七列周表和墨绿，清除自定义辅色。课表外观会保留。",
            confirmLabel = "恢复通用设置",
            modifier = Modifier.padding(horizontal = resetDialogGutter),
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                onResetGeneral()
                showResetResult("通用个性化已恢复")
            },
        )
        PersonalizationDialog.AppearanceReset -> if (canConfirmAppearance) SapConfirmDialog(
            title = "恢复当前课表外观？",
            message = "恢复课程卡、文字、显示尺寸和背景。布局、配色、自定义辅色和课程数据会保留。",
            confirmLabel = "恢复当前外观",
            modifier = Modifier.padding(horizontal = resetDialogGutter),
            onDismiss = { dialog = null },
            destructive = true,
            onConfirm = {
                dialog = null
                val restored = onResetAppearance?.invoke() ?: run {
                    commit(if (fixedWeekStart == null) settings.withDefaultPersonalization() else settings.withDefaultQuickAppearance())
                    true
                }
                showResetResult(if (restored) "当前课表外观已恢复" else "当前课表已切换，请重新选择")
            },
        ) else Unit
        null -> Unit
    }
}

@Composable
internal fun ScheduleBackgroundLayer(settings: ScheduleSettings, modifier: Modifier = Modifier) {
    val path = settings.backgroundImagePath
    if (!path.isNullOrBlank() && File(path).isFile) {
        Box(modifier) {
            AsyncImage(
                model = File(path),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // 轻微白蒙层保证网格、时间与低透明课程卡仍然易读。
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.38f)))
        }
    }
}

@Composable
internal fun ScheduleWeekHeader(
    days: List<Int>,
    dates: List<LocalDate>?,
    settings: ScheduleSettings,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
    layout: WeekLayout = WeekLayout.Grid,
    onDateClick: ((LocalDate) -> Unit)? = null,
) {
    if (layout == WeekLayout.DayCards) return
    val hasPeriodAxis = layout == WeekLayout.Grid
    val colors = MaterialTheme.colorScheme
    val weekdaySize = (12f * settings.cardScale).sp
    val dateSize = (11f * settings.cardScale).sp
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        val axisWidth = if (hasPeriodAxis) settings.sidebarWidthDp.dp else 0.dp
        val columnWidth = (maxWidth - axisWidth) / days.size.coerceAtLeast(1)
        val density = LocalDensity.current
        val weekdayWidth = with(density) { weekdaySize.toDp() * 2f }
        val abbreviated = columnWidth < weekdayWidth + 4.dp
        // Keep enough room for two serif digits inside the date cell at large system font sizes.
        val maximumDigitWidth = ((columnWidth - 8.dp) * 0.77f).coerceAtLeast(1.dp)
        val fittedDateSize = minOf(dateSize.value, with(density) { maximumDigitWidth.toSp().value }).sp
        Row(Modifier.heightIn(min = settings.headerHeightDp.dp), verticalAlignment = Alignment.CenterVertically) {
            if (hasPeriodAxis) {
                val months = days.mapNotNull { dates?.getOrNull(it - 1) }
                    .sorted().map { it.monthValue }.distinct()
                val monthStyle = MaterialTheme.typography.labelSmall
                val monthSize = minOf(
                    monthStyle.fontSize.value,
                    with(density) { ((axisWidth - 4.dp) * 0.44f).toSp().value },
                ).sp
                Column(Modifier.width(axisWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                    for (month in months) {
                        Text(
                            "${month}月".withSapDateDigits(),
                            style = monthStyle,
                            fontSize = monthSize,
                            lineHeight = (monthSize.value * 1.2f).sp,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            for (day in days) {
                val date = dates?.getOrNull(day - 1)
                val isToday = date != null && date == today
                val weekday = scheduleDayNames[day - 1]
                Column(
                    Modifier.weight(1f).then(scheduleDateAction(date, onDateClick))
                        .padding(horizontal = 1.dp, vertical = 4.dp)
                        .padding(vertical = 2.dp)
                        .clearAndSetSemantics {
                            contentDescription = if (date == null) weekday
                                else "${date.monthValue}月${date.dayOfMonth}日，$weekday"
                            if (isToday) stateDescription = "今天"
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        if (abbreviated) weekday.removePrefix("周") else weekday,
                        fontSize = weekdaySize,
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isToday) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                    if (date != null) {
                        Box(
                            Modifier.padding(top = 1.dp).defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)
                                .background(if (isToday) colors.primary else Color.Transparent, CircleShape)
                                .padding(horizontal = 3.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                date.dayOfMonth.toString(),
                                fontFamily = SapDateFont,
                                fontSize = fittedDateSize,
                                lineHeight = (fittedDateSize.value * 1.2f).sp,
                                color = if (isToday) colors.onPrimary else colors.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonalizationSectionHeader(
    section: PersonalizationSection,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape)
            .background(if (expanded) colors.primaryContainer else colors.surface)
            .border(1.dp, if (expanded) colors.primary else colors.outlineVariant, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                heading()
                stateDescription = if (expanded) "已展开" else "已收起"
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(section.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Icon(
            AppIcons.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(20.dp).rotate(if (expanded) 90f else 0f),
            tint = if (expanded) colors.primary else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun SectionContent(content: @Composable ColumnScope.() -> Unit) {
    SapSectionCard {
        Column(Modifier.fillMaxWidth().padding(12.dp), content = content)
    }
}

@Composable
private fun AppearanceGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    SectionContent {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun AppearanceSlider(
    title: String,
    value: Float,
    range: IntRange,
    valueText: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = range.first.toFloat()..range.last.toFloat(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
            contentDescription = title
            stateDescription = valueText
        },
    )
}

@Composable
private fun AppearanceSwitch(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun BackgroundCropDialog(
    bitmap: Bitmap,
    onCancel: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var saving by remember { mutableStateOf(false) }

    DisposableEffect(bitmap) {
        onDispose { if (!bitmap.isRecycled) bitmap.recycle() }
    }

    fun clampedOffset(candidate: Offset, nextZoom: Float): Offset {
        if (viewport.width <= 0 || viewport.height <= 0) return Offset.Zero
        val baseScale = max(
            viewport.width.toFloat() / bitmap.width,
            viewport.height.toFloat() / bitmap.height,
        )
        val maxX = ((bitmap.width * baseScale * nextZoom - viewport.width) / 2f).coerceAtLeast(0f)
        val maxY = ((bitmap.height * baseScale * nextZoom - viewport.height) / 2f).coerceAtLeast(0f)
        return Offset(candidate.x.coerceIn(-maxX, maxX), candidate.y.coerceIn(-maxY, maxY))
    }

    Dialog(
        onDismissRequest = { if (!saving) onCancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !saving),
    ) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onCancel, enabled = !saving) { Icon(AppIcons.Back, "取消裁剪") }
                Text("裁剪课表背景", fontSize = 18.sp, fontWeight = FontWeight.Medium)
            }
            Text(
                "拖动调整位置，双指或下方滑条缩放",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.fillMaxHeight().aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(12.dp)).background(Color.Black)
                        .onSizeChanged {
                            viewport = it
                            offset = clampedOffset(offset, zoom)
                        }
                        .then(
                            Modifier.pointerInput(bitmap, viewport) {
                                detectTransformGestures { _, pan, zoomChange, _ ->
                                    val nextZoom = (zoom * zoomChange).coerceIn(1f, ScheduleBackgroundStore.MAX_ZOOM)
                                    zoom = nextZoom
                                    offset = clampedOffset(offset + pan, nextZoom)
                                }
                            },
                        ),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawCropImage(image, bitmap.width, bitmap.height, zoom, offset)
                        val guide = Color.White.copy(alpha = 0.58f)
                        drawLine(guide, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), 1.dp.toPx())
                        drawLine(guide, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), 1.dp.toPx())
                        drawLine(guide, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), 1.dp.toPx())
                        drawLine(guide, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), 1.dp.toPx())
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("缩放", fontSize = 13.sp)
                Slider(
                    value = zoom,
                    onValueChange = {
                        zoom = it
                        offset = clampedOffset(offset, it)
                    },
                    valueRange = 1f..ScheduleBackgroundStore.MAX_ZOOM,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                )
                Text(String.format("%.1fx", zoom), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onCancel, enabled = !saving) { Text("取消") }
                TextButton(
                    onClick = {
                        if (viewport == IntSize.Zero) return@TextButton
                        saving = true
                        scope.launch {
                            runCatching {
                                ScheduleBackgroundStore.cropAndSave(
                                    context = context,
                                    bitmap = bitmap,
                                    viewportWidth = viewport.width,
                                    viewportHeight = viewport.height,
                                    zoom = zoom,
                                    offsetX = offset.x,
                                    offsetY = offset.y,
                                )
                            }.onSuccess(onSaved).onFailure {
                                saving = false
                                Toast.makeText(context, "背景图保存失败，请重试", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = !saving && viewport != IntSize.Zero,
                ) {
                    if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("使用背景")
                }
            }
        }
    }
}

private fun DrawScope.drawCropImage(
    image: androidx.compose.ui.graphics.ImageBitmap,
    bitmapWidth: Int,
    bitmapHeight: Int,
    zoom: Float,
    offset: Offset,
) {
    val baseScale = max(size.width / bitmapWidth, size.height / bitmapHeight)
    val displayScale = baseScale * zoom
    val width = (bitmapWidth * displayScale).roundToInt().coerceAtLeast(1)
    val height = (bitmapHeight * displayScale).roundToInt().coerceAtLeast(1)
    drawImage(
        image = image,
        dstOffset = IntOffset(
            ((size.width - width) / 2f + offset.x).roundToInt(),
            ((size.height - height) / 2f + offset.y).roundToInt(),
        ),
        dstSize = IntSize(width, height),
        filterQuality = FilterQuality.High,
    )
}

internal val personalizationExampleCourses = listOf(
    // weeks 为空=每周展示，保证没有真实课表时无论当前第几周都有可调节的效果样例。
    DisplayCourse("高等数学", "张老师", "理科楼 A201", 1, 1, 2, emptyList(), 0, false),
    DisplayCourse("自建课程", "李老师", "外语楼 302", 2, 3, 4, emptyList(), 2, true, customId = "preview-custom"),
    DisplayCourse("数据结构", "王老师", "软件楼 401", 3, 5, 6, emptyList(), 4, false),
    DisplayCourse("体育", "陈老师", "东操场", 4, 7, 8, (1..18 step 2).toList(), 5, false),
    DisplayCourse("软件工程", "周老师", "计算机楼 210", 5, 3, 4, (2..18 step 2).toList(), 1, false),
    DisplayCourse("创新实践", "刘老师", "创客空间", 6, 5, 7, (1..12).toList(), 3, false),
)
