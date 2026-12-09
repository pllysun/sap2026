package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import edu.csuft.sap.data.schedule.CourseTime
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.groupCourseArrangements
import edu.csuft.sap.data.schedule.parseCourseClockTime
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.CourseColor
import edu.csuft.sap.ui.theme.PageBg
import edu.csuft.sap.ui.theme.contrastRatio
import edu.csuft.sap.ui.theme.scheduleGridCourseColor
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.ceil

private val dividerHeight = 18.dp
private val restBandColor = Color(0xFFF1EFEB)
private val restBandRule = Color(0xFFD8D4CD)
private val restLabelSize = 11.sp
private val restLabelLineHeight = 13.sp
private val hairline = Color(0x12000000)

internal data class ScheduleGridRow(val top: Dp, val height: Dp) {
    val bottom: Dp get() = top + height
}

internal fun scheduleGridRows(
    count: Int,
    minimumRowHeight: Dp,
    minimumGridHeight: Dp,
    density: Density,
    mealGapHeight: Dp = dividerHeight,
): List<ScheduleGridRow> = with(density) {
    val dividerPixels = mealGapHeight.roundToPx()
    val dividerCount = listOf(Periods.LUNCH_AFTER_NODE, Periods.EVENING_AFTER_NODE).count { it < count }
    val pixelsForRows = maxOf(
        minimumRowHeight.roundToPx() * count,
        minimumGridHeight.roundToPx() - dividerCount * dividerPixels,
    )
    var top = 0
    List(count) { index ->
        // 按整像素分配余量，让实际行、课卡、时间线与点击范围共用坐标。
        val rowPixels = (index + 1) * pixelsForRows / count - index * pixelsForRows / count
        val row = ScheduleGridRow(top.toDp(), rowPixels.toDp())
        val node = index + 1
        top += rowPixels
        if (node < count && (node == Periods.LUNCH_AFTER_NODE || node == Periods.EVENING_AFTER_NODE)) {
            top += dividerPixels
        }
        row
    }
}

@Composable
internal fun ScheduleGridViewport(
    modifier: Modifier = Modifier,
    showAddButton: Boolean = false,
    scrollState: ScrollState = rememberScrollState(),
    beforeGrid: @Composable ColumnScope.() -> Unit = {},
    afterGrid: @Composable ColumnScope.() -> Unit = {},
    grid: @Composable (minimumHeight: Dp) -> Unit,
) {
    SubcomposeLayout(modifier.fillMaxSize().verticalScroll(scrollState)) { constraints ->
        val loose = constraints.copy(minHeight = 0)
        val before = subcompose("before") { Column(content = beforeGrid) }.single().measure(loose)
        val after = subcompose("after") { Column(content = afterGrid) }.single().measure(loose)
        val bottomGap = 4.dp.roundToPx()
        val minimumHeight = (constraints.minHeight - before.height - after.height - bottomGap)
            .coerceAtLeast(0).toDp()
        val table = subcompose("grid") { Box(Modifier.fillMaxWidth()) { grid(minimumHeight) } }
            .single().measure(loose)

        // 足够长时在滚动末端让出浮动添加按钮的空间，最后一节仍可完整移到按钮上方。
        val clearance = if (showAddButton) 80.dp.roundToPx() else 0
        val afterTop = before.height + table.height
        val height = (afterTop + after.height + bottomGap + clearance).coerceAtLeast(constraints.minHeight)
        layout(constraints.maxWidth, height) {
            before.placeRelative(0, 0)
            table.placeRelative(0, before.height)
            after.placeRelative(0, afterTop)
        }
    }
}

/**
 * WakeUp 风格按节课表网格。
 * - 左侧时间列：大节号 + 起止时间；午休/晚分隔行整宽。
 * - 课卡按 startNode..endNode 跨行；非本周课灰显；同格多课时主卡画右下折角。
 */
@Composable
fun ScheduleGrid(
    days: List<Int>,
    courses: List<DisplayCourse>,
    periodCount: Int,
    showNowLine: Boolean,
    settings: ScheduleSettings,
    weekDates: List<LocalDate>? = null,
    onCourseClick: (DisplayCourse) -> Unit,
    onEmptyClick: (day: Int, startNode: Int) -> Unit,
    modifier: Modifier = Modifier,
    timeZone: ZoneId = ZoneId.systemDefault(),
    periods: List<Period> = Periods.current,
    highlightedCourseIds: Set<String> = emptySet(),
    minimumHeight: Dp = 0.dp,
    today: LocalDate? = null,
    readOnly: Boolean = false,
) {
    val count = periodCount.coerceIn(8, 16)
    val density = LocalDensity.current
    val minimumRowHeight = with(density) {
        val scaledTimeAxis = (14f * settings.cardScale).sp.toDp() + (20f * settings.cardScale).sp.toDp() + 8.dp
        val scaledCourseText = if (fontScale >= 1.6f) {
            val titleLine = (settings.cardFontSizeSp * settings.cardScale * 1.18f).sp.toDp()
            val roomLine = ((settings.cardFontSizeSp - 1f).coerceAtLeast(7f) * settings.cardScale * 1.2f).sp.toDp()
            titleLine * 2 + roomLine * 3 + 12.dp
        } else 0.dp
        maxOf(settings.rowHeightDp.dp, scaledTimeAxis, scaledCourseText)
    }
    val timeColWidth = settings.sidebarWidthDp.dp
    val mealGapHeight = with(density) { maxOf(dividerHeight, restLabelLineHeight.toDp() + 4.dp) }
    val rows = remember(count, minimumRowHeight, minimumHeight, density, mealGapHeight) {
        scheduleGridRows(count, minimumRowHeight, minimumHeight, density, mealGapHeight)
    }
    val onEmptyClickNow by rememberUpdatedState(onEmptyClick)
    val totalH = rows.last().bottom

    // 每分钟刷新一次，让“此刻”线与正在上课高亮自动更新
    var nowTick by remember(timeZone) { mutableStateOf(ZonedDateTime.now(timeZone)) }
    LaunchedEffect(timeZone) {
        while (true) {
            nowTick = ZonedDateTime.now(timeZone)
            kotlinx.coroutines.delay(60_000L)
        }
    }
    val now = nowTick.toLocalTime()
    val wallDate = nowTick.toLocalDate()
    val displayedToday = today ?: wallDate
    val colors = MaterialTheme.colorScheme

    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 8.dp).height(totalH)) {
        val dayWidth = (maxWidth - timeColWidth) / days.size.coerceAtLeast(1)
        val compactText = dayWidth < 52.dp
        // 背景层：时间列 + 空格 + 午休/晚分隔。
        // 整层一个 detectTapGestures 按坐标命中“空格”，取代每格一个 clickable（省去上百个交互节点）。
        Column(
            Modifier.fillMaxSize().then(if (readOnly) Modifier else Modifier.pointerInput(days, rows, timeColWidth) {
                detectTapGestures { off ->
                    val timeW = timeColWidth.toPx()
                    if (off.x < timeW || days.isEmpty() || size.width <= timeW) return@detectTapGestures
                    val colW = (size.width - timeW) / days.size
                    val col = (((off.x - timeW) / colW).toInt()).coerceIn(0, days.size - 1)
                    val index = rows.indexOfFirst { off.y >= it.top.toPx() && off.y < it.bottom.toPx() }
                    if (index >= 0) onEmptyClickNow(days[col], index + 1)
                }
            }),
        ) {
            rows.forEachIndexed { index, row ->
                val node = index + 1
                val rowHeight = row.height
                Row(Modifier.fillMaxWidth().height(rowHeight)) {
                    TimeCell(
                        node, Periods.period(node, periods), rowHeight, timeColWidth, settings.cardScale,
                        showTimes = !readOnly || density.fontScale <= 1.3f,
                    )
                    for (day in days) {
                        val columnColor = when {
                            settings.backgroundImagePath != null -> Color.Transparent
                            weekDates?.getOrNull(day - 1) == displayedToday -> colors.secondaryContainer
                            day >= 6 -> colors.background
                            else -> colors.surface
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(columnColor)
                                .drawBehind {
                                    val w = size.width
                                    val h = size.height
                                    drawLine(hairline, Offset(0f, h), Offset(w, h), 1f)
                                    drawLine(hairline, Offset(w, 0f), Offset(w, h), 1f)
                                },
                        )
                    }
                }
                if (node < count && node == Periods.LUNCH_AFTER_NODE) DividerRow("午休", mealGapHeight, timeColWidth)
                if (node < count && node == Periods.EVENING_AFTER_NODE) DividerRow("晚间", mealGapHeight, timeColWidth)
            }
        }
        // 密集周表的实际触控区域止于节次与日期的边界，避免扩张后命中相邻课程。
        val viewConfiguration = LocalViewConfiguration.current
        val standardTarget = viewConfiguration.minimumTouchTargetSize
        val gridTouchTarget = DpSize(
            width = if (dayWidth < standardTarget.width) 0.dp else standardTarget.width,
            height = if (minimumRowHeight < standardTarget.height) 0.dp else standardTarget.height,
        )
        val gridViewConfiguration = remember(viewConfiguration, gridTouchTarget) {
            object : ViewConfiguration by viewConfiguration {
                override val minimumTouchTargetSize = gridTouchTarget
            }
        }
        CompositionLocalProvider(LocalViewConfiguration provides gridViewConfiguration) {
            Row(Modifier.fillMaxSize()) {
                Spacer(Modifier.width(timeColWidth))
                for (day in days) {
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        val date = weekDates?.getOrNull(day - 1)
                        DayCards(
                            courses.filter { it.day == day }, date, wallDate, now, rows,
                            settings, periods, highlightedCourseIds, compactText, onCourseClick.takeUnless { readOnly },
                        )
                    }
                }
            }
        }

        // 当前时间线（“此刻”）：设置开启 + now 落在上课时段内时才显示
        val nowY = if (showNowLine) nowLineY(now, Periods.tableFor(count, periods), rows) else null
        if (nowY != null) {
            val lineColor = MaterialTheme.colorScheme.error
            Box(
                Modifier.fillMaxWidth().padding(start = timeColWidth)
                    .offset(y = nowY).height(1.5.dp).background(lineColor),
            )
            Box(
                Modifier.offset(x = timeColWidth - 3.dp, y = nowY - 2.5.dp)
                    .size(6.dp).background(lineColor, CircleShape),
            )
        }
    }
}

/** 当前时刻在网格中的 y 偏移；不在任何上课时段内（早于第1节/晚于末节）返回 null。 */
private fun nowLineY(now: LocalTime, periods: List<Period>, rows: List<ScheduleGridRow>): Dp? {
    val first = parseCourseClockTime(periods.first().start) ?: return null
    // 从首节起算，凌晨结束的晚课仍排在该课表日的末尾。
    fun offset(time: LocalTime) = Math.floorMod(time.toSecondOfDay() - first.toSecondOfDay(), 86_400)
    val elapsed = offset(now)
    for ((index, period) in periods.withIndex()) {
        val start = parseCourseClockTime(period.start)?.let(::offset) ?: continue
        val end = parseCourseClockTime(period.end)?.let(::offset) ?: continue
        if (elapsed <= end) {
            return if (elapsed < start) {
                rows[index].top // 处在两节之间的休息时段 → 落在下一节顶端
            } else {
                val fraction = (elapsed - start).toFloat() / (end - start).coerceAtLeast(1)
                rows[index].top + rows[index].height * fraction.coerceIn(0f, 1f)
            }
        }
    }
    return null
}

/** 按展示周的实际日期和课程时刻判断，包含跨午夜结束的课程。 */
private fun isOngoing(course: DisplayCourse, date: LocalDate?, today: LocalDate, now: LocalTime, periods: List<Period>): Boolean {
    if (date == null || !course.isThisWeek) return false
    val timing = course.timing ?: CourseTime.fromPeriods(course.startNode, course.endNode, periods)
    val start = timing.start ?: return false
    val end = timing.end ?: return false
    if (end < start) {
        return (date == today && now >= start) || (date.plusDays(1) == today && now < end)
    }
    return date == today && now >= start && now < end
}

@Composable
private fun TimeCell(
    node: Int,
    period: Period?,
    rowHeight: Dp,
    width: Dp,
    textScale: Float,
    showTimes: Boolean,
) {
    val clockSize = (8f * textScale).sp
    val canFitClock = with(LocalDensity.current) { clockSize.toDp() * 2.75f <= width }
    Column(
        Modifier.width(width).height(rowHeight).clearAndSetSemantics {
            contentDescription = if (period == null) "第 ${node} 节"
                else "第 ${node} 节，${period.start} 至 ${period.end}"
        },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("$node", fontSize = (14f * textScale).sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
        if (showTimes && period != null && canFitClock) {
            Text(period.start, fontSize = clockSize, color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = (10f * textScale).sp, maxLines = 1)
            Text(period.end, fontSize = clockSize, color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = (10f * textScale).sp, maxLines = 1)
        }
    }
}

@Composable
private fun DividerRow(label: String, height: Dp, timeColumnWidth: Dp) {
    val fittedSize = with(LocalDensity.current) {
        minOf(restLabelSize.value, ((timeColumnWidth - 2.dp) / label.length.coerceAtLeast(1)).toSp().value).sp
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .background(restBandColor)
            .drawBehind {
                drawLine(restBandRule, Offset(0f, 0.5f), Offset(size.width, 0.5f))
                drawLine(restBandRule, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f))
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            label,
            modifier = Modifier.width(timeColumnWidth).clearAndSetSemantics { contentDescription = label },
            fontSize = fittedSize,
            lineHeight = restLabelLineHeight,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun DayCards(
    dayCourses: List<DisplayCourse>,
    date: LocalDate?,
    today: LocalDate,
    now: LocalTime,
    rows: List<ScheduleGridRow>,
    settings: ScheduleSettings,
    periods: List<Period>,
    highlightedCourseIds: Set<String>,
    compactText: Boolean,
    onCourseClick: ((DisplayCourse) -> Unit)?,
) {
    fun isHighlighted(course: DisplayCourse) =
        !course.isCustom && course.sourceId in highlightedCourseIds

    // Keep the normal placement order. A fold marks changes to courses behind the visible card.
    val summaries = groupCourseArrangements(dayCourses).map { group ->
        val locations = group.locations.mapNotNull(::formatLocation).distinct()
        PlacedCourseCard(
            course = group.first,
            location = group.formattedLocationSummary(),
            spokenLocation = locations.joinToString("、").ifBlank { null },
            hasMultipleLocations = locations.size > 1,
            arrangementCount = group.arrangements.size,
            highlighted = group.courses.any(::isHighlighted),
        )
    }
    val ordered = summaries.sortedWith(
        compareByDescending<PlacedCourseCard> { it.course.isThisWeek }.thenBy { it.course.startNode },
    )
    val placed = ArrayList<PlacedCourseCard>()
    for (summary in ordered) {
        val idx = placed.indexOfFirst { overlaps(it.course, summary.course) }
        if (idx < 0) {
            placed.add(summary)
        } else {
            val card = placed[idx]
            placed[idx] = card.copy(hasOverlap = true, changedOverlap = card.changedOverlap || summary.highlighted)
        }
    }
    for (card in placed) {
        val c = card.course
        val top = rows[(c.startNode - 1).coerceIn(rows.indices)].top
        val bottom = rows[(c.endNode - 1).coerceIn(rows.indices)].bottom
        CourseCard(
            card = card,
            top = top,
            height = bottom - top,
            ongoing = isOngoing(c, date, today, now, periods),
            settings = settings,
            compactText = compactText,
            onClick = onCourseClick?.let { open -> { open(c) } },
        )
    }
}

private data class PlacedCourseCard(
    val course: DisplayCourse,
    val location: String?,
    val spokenLocation: String?,
    val hasMultipleLocations: Boolean,
    val arrangementCount: Int,
    val highlighted: Boolean,
    val hasOverlap: Boolean = false,
    val changedOverlap: Boolean = false,
)

private fun overlaps(a: DisplayCourse, b: DisplayCourse): Boolean =
    a.startNode <= b.endNode && b.startNode <= a.endNode

@Composable
private fun CourseCard(
    card: PlacedCourseCard,
    top: Dp,
    height: Dp,
    ongoing: Boolean,
    settings: ScheduleSettings,
    compactText: Boolean,
    onClick: (() -> Unit)?,
) {
    val course = card.course
    val colors = MaterialTheme.colorScheme
    val color = if (card.highlighted) {
        CourseColor(colors.errorContainer, colors.onErrorContainer)
    } else scheduleGridCourseColor(course, settings)
    val background = (if (course.isThisWeek) color.container else colors.surfaceVariant)
        .copy(alpha = settings.opacityFraction)
    val foreground = if (course.isThisWeek) color.onContainer else colors.onSurfaceVariant
    val fill = if (course.isThisWeek && course.usesAutomaticColor && !card.highlighted) {
        val lighter = lerp(background, Color.White.copy(alpha = background.alpha), 0.24f)
        val start = if (contrastRatio(foreground, lighter.compositeOver(PageBg)) >= 4.5f) lighter else background
        Brush.verticalGradient(listOf(start, background))
    } else SolidColor(background)
    val radius = settings.cornerRadiusDp.dp
    val shape = RoundedCornerShape(radius)
    val textAlign = if (settings.centerTextHorizontally) TextAlign.Center else TextAlign.Start
    val horizontalAlignment = if (settings.centerTextHorizontally) Alignment.CenterHorizontally else Alignment.Start
    val verticalArrangement = if (settings.centerTextVertically) Arrangement.Center else Arrangement.Top
    val nameSize = settings.cardFontSizeSp * settings.cardScale
    val innerPadding = if (compactText && settings.cardInnerPadding == 0) 1.dp else settings.innerPaddingDp.dp
    val detailOffset = if (compactText) 1f else 2f
    val detailSize = (settings.cardFontSizeSp - detailOffset).coerceAtLeast(7f) * settings.cardScale
    val nameStyle = MaterialTheme.typography.labelMedium.copy(
        color = foreground,
        fontSize = nameSize.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = (nameSize * 1.18f).sp,
        letterSpacing = 0.sp,
        textAlign = textAlign,
    )
    val detailStyle = MaterialTheme.typography.labelMedium.copy(
        color = foreground,
        fontSize = detailSize.sp,
        lineHeight = (detailSize * 1.2f).sp,
        letterSpacing = 0.sp,
        textAlign = textAlign,
    )
    val location = card.location.takeUnless { settings.hideLocation }
    val teacher = course.teacher.takeIf {
        !compactText && !settings.hideTeacher && card.arrangementCount == 1 && it.isNotBlank()
    }
    val arrangementLabel = card.arrangementCount.takeIf { it > 1 }?.let { "$it 组安排" }
    val description = listOfNotNull(
        course.name,
        card.spokenLocation.takeUnless { settings.hideLocation },
        teacher,
        arrangementLabel,
        course.periodLabel(),
    ).joinToString("，")
    val hasChange = card.highlighted || card.changedOverlap
    val status = when {
        card.highlighted && card.changedOverlap -> "本课程及同格其他课程有变更"
        card.highlighted -> "课程有变更"
        card.changedOverlap -> "同格其他课程有变更"
        !course.isThisWeek -> "非本周"
        else -> null
    }
    Box(
        Modifier
            .fillMaxWidth()
            .offset(y = top)
            .height(height)
            .clip(RoundedCornerShape(radius + settings.outerSpacingDp.dp))
            .then(
                if (onClick != null) Modifier.clickable(
                    role = Role.Button, onClickLabel = "查看课程详情", onClick = onClick,
                ) else Modifier,
            )
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(description, status).joinToString("，")
            }
            .padding(settings.outerSpacingDp.dp)
            .background(fill, shape)
            .courseBorder(settings.borderStyle, foreground, radius, shape)
            .then(
                when {
                    card.highlighted -> Modifier.border(2.dp, colors.error, shape)
                    ongoing -> Modifier.border(2.dp, colors.primary, shape)
                    else -> Modifier
                },
            ),
    ) {
        val contentModifier = Modifier.fillMaxSize().padding(innerPadding)
        if (compactText) {
            CompactCourseCardText(
                name = course.name,
                location = location,
                prefixRoom = !card.hasMultipleLocations,
                hasChange = hasChange,
                nameStyle = nameStyle,
                detailStyle = detailStyle,
                horizontalAlignment = horizontalAlignment,
                verticalArrangement = verticalArrangement,
                modifier = contentModifier,
            )
        } else {
            Column(contentModifier, verticalArrangement, horizontalAlignment) {
                if (hasChange) {
                    Text(
                        "变更",
                        color = foreground,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
                Text(
                    course.name,
                    style = nameStyle,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (location != null) {
                    Text(
                        if (card.hasMultipleLocations) location else location.withGridRoomPrefix(),
                        style = detailStyle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    )
                }
                val secondaryDetail = arrangementLabel ?: teacher
                if (secondaryDetail != null) {
                    Text(
                        secondaryDetail,
                        style = detailStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        if (card.hasOverlap) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .height(14.dp)
                    .width(14.dp)
                    .drawBehind {
                        val w = size.width
                        val h = size.height
                        val path = Path().apply {
                            moveTo(w, h)
                            lineTo(0f, h)
                            lineTo(w, 0f)
                            close()
                        }
                        drawPath(path, if (card.changedOverlap) colors.error else foreground.copy(alpha = 0.9f))
                    },
            )
        }
    }
}

@Composable
private fun CompactCourseCardText(
    name: String,
    location: String?,
    prefixRoom: Boolean,
    hasChange: Boolean,
    nameStyle: TextStyle,
    detailStyle: TextStyle,
    horizontalAlignment: Alignment.Horizontal,
    verticalArrangement: Arrangement.Vertical,
    modifier: Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val availableHeight = constraints.maxHeight
        if (constraints.maxWidth == 0 || availableHeight == 0) return@BoxWithConstraints
        val textConstraints = Constraints(maxWidth = constraints.maxWidth)
        val locationGap = 2.dp
        val maxRoomLines = if (density.fontScale >= 1.6f) 3 else 2
        val changeIconSize = 16.dp
        fun measureRoom(text: String, maxLines: Int) = textMeasurer.measure(
            text,
            style = detailStyle,
            softWrap = maxLines > 1,
            maxLines = maxLines,
            overflow = if (maxLines > 1) TextOverflow.Ellipsis else TextOverflow.Clip,
            constraints = textConstraints,
        )

        val titleLayout = textMeasurer.measure(
            name,
            style = nameStyle,
            maxLines = availableHeight.coerceAtLeast(1),
            constraints = textConstraints,
        )
        val firstTitleLine = ceil(titleLayout.getLineBottom(0)).toInt()
        val gap = with(density) { locationGap.roundToPx() }
        val roomBudget = availableHeight - firstTitleLine - gap
        val roomLabel = location?.let { room ->
            if (!prefixRoom) return@let room
            val fullRoom = room.withGridRoomPrefix()
            if (!measureRoom(fullRoom, 1).hasVisualOverflow) return@let fullRoom

            val plainRoom = room.removePrefix("@")
            val shortRoom = gridRoomLabel(plainRoom)
            if (shortRoom != plainRoom) {
                val prefixedShortRoom = shortRoom.withGridRoomPrefix()
                return@let if (measureRoom(prefixedShortRoom, 1).hasVisualOverflow) shortRoom else prefixedShortRoom
            }
            val wrapped = measureRoom(fullRoom, maxRoomLines)
            if ((wrapped.hasVisualOverflow || wrapped.size.height > roomBudget) &&
                !measureRoom(plainRoom, 1).hasVisualOverflow
            ) plainRoom else fullRoom
        }
        val roomLayout = roomLabel?.let { measureRoom(it, maxRoomLines) }
        val roomLines = roomLayout?.let {
            (0 until it.lineCount).count { line -> it.getLineBottom(line) <= roomBudget }
        } ?: 0
        val reservedRoomHeight = if (roomLayout != null && roomLines > 0) {
            ceil(roomLayout.getLineBottom(roomLines - 1)).toInt() + gap
        } else 0
        val titleAndChangeHeight = availableHeight - reservedRoomHeight
        val changeHeight = with(density) { changeIconSize.roundToPx() }
        val showChange = hasChange && titleAndChangeHeight >= firstTitleLine + changeHeight
        val titleHeight = titleAndChangeHeight - if (showChange) changeHeight else 0
        val titleLines = (0 until titleLayout.lineCount)
            .count { titleLayout.getLineBottom(it) <= titleHeight }
            .coerceAtLeast(1)

        val glyphAndEllipsis = textMeasurer.measure(
            name.take(1) + "…",
            style = nameStyle,
            softWrap = false,
            maxLines = 1,
            constraints = textConstraints,
        )
        val titleOverflow = if (glyphAndEllipsis.hasVisualOverflow) TextOverflow.Clip else TextOverflow.Ellipsis

        Column(Modifier.fillMaxSize(), verticalArrangement, horizontalAlignment) {
            if (showChange) {
                Icon(AppIcons.Info, contentDescription = null, modifier = Modifier.size(changeIconSize), tint = nameStyle.color)
            }
            Text(
                name,
                style = nameStyle,
                maxLines = titleLines,
                overflow = titleOverflow,
                modifier = Modifier.fillMaxWidth(),
            )
            if (roomLabel != null && roomLines > 0) {
                Text(
                    roomLabel,
                    style = detailStyle,
                    maxLines = roomLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(top = locationGap),
                )
            }
        }
    }
}

private fun String.withGridRoomPrefix(): String = if (startsWith('@')) this else "@$this"

private fun Modifier.courseBorder(
    style: Int,
    color: Color,
    radius: Dp,
    shape: RoundedCornerShape,
): Modifier = when (style) {
    1 -> border(1.dp, color.copy(alpha = 0.55f), shape)
    2 -> drawBehind {
        drawRoundRect(
            color = color.copy(alpha = 0.65f),
            cornerRadius = CornerRadius(radius.toPx()),
            style = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
            ),
        )
    }
    else -> this
}
