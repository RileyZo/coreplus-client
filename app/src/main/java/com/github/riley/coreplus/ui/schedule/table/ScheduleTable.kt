package com.github.riley.coreplus.ui.schedule.table

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.schedule.CourseBlock
import com.github.riley.coreplus.domain.schedule.RulerSection
import com.github.riley.coreplus.domain.schedule.ScheduleGrid
import com.github.riley.coreplus.ui.common.display
import com.github.riley.coreplus.ui.schedule.BreakImageAlpha
import com.github.riley.coreplus.ui.schedule.BreakItem
import com.github.riley.coreplus.ui.schedule.EmptySlotImageAlpha
import com.github.riley.coreplus.ui.schedule.LocalImageBackgroundActive
import com.github.riley.coreplus.ui.schedule.breakIndicesOf
import com.github.riley.coreplus.ui.schedule.breakYPx
import com.github.riley.coreplus.ui.schedule.contentHeightPx
import com.github.riley.coreplus.ui.schedule.fixedBreaks
import com.github.riley.coreplus.ui.schedule.scheduleBackgroundScrim
import com.github.riley.coreplus.ui.schedule.sectionYsPx
import com.github.riley.coreplus.ui.schedule.spanHeightPx
import com.github.riley.coreplus.ui.theme.alertColor
import java.time.LocalDate

/**
 * 课表的**卡片式布局**。
 *
 * 布局结构：
 * - 左上角：作息表切换按钮
 * - 列头：星期几 + 日期（仅显示日）
 * - 行头：小节号 + 开始时间 + 结束时间
 * - 表体：每个小节渲染一个占位卡片（灰色无课，有色有课）
 * - 午休/晚休提示：插入在时间间隙处
 *
 * 行几何（休息条位置、每行 y 偏移、跨行块高度）与列表布局共用同一份实现。
 *
 * @param grid 已算好时间与连课合并的表格数据
 * @param ruler 已展开好的时间轴小节（含错峰平移与标记），时间轴与表体定位共用这一份；
 *   开启「错峰时间」后第 2 大节的四个时刻已在这里延后
 * @param weekStartDate 所显示那一周的星期一，用于表头标注日期与高亮今天；null 时不标注
 * @param today 今天的日期，用于高亮当天所在的列
 * @param showWeekend 是否显示周六、周日两列；false 时只显示周一至周五
 * @param seasonLabel 当前作息表季节标签，用于左上角切换按钮显示
 * @param onOpenTimeTable 点击作息表切换按钮的回调
 * @param onBlockClick 课程块点击回调
 */
@Composable
fun ScheduleTable(
    grid: ScheduleGrid,
    ruler: List<RulerSection>,
    modifier: Modifier = Modifier,
    weekStartDate: LocalDate? = null,
    today: LocalDate? = null,
    showWeekend: Boolean = true,
    seasonLabel: String = "",
    onOpenTimeTable: () -> Unit = {},
    onBlockClick: (CourseBlock) -> Unit = {},
) {
    val days = remember(showWeekend) { Weekday.visible(showWeekend) }
    val verticalScrollState = rememberScrollState()

    // 固定的午休 / 晚休位置（见 [fixedBreaks]）
    val breakItems = remember(ruler) {
        fixedBreaks(ruler)
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 表头与表体共用同一 Row 结构；图片模式下整行（含左上角按钮区）垫一条半透明 surface
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(2.dp)
                .scheduleBackgroundScrim(),
        ) {
            // 行头列宽与 TimeRuler 同为 RulerWidth，保证与表体对齐
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(RulerWidth)
                    .clickable(onClick = onOpenTimeTable)
            ) {
                Text(
                    text = seasonLabel,
                    style = MaterialTheme.typography.labelMedium
                )
                Icon(
                    painter = painterResource(R.drawable.ic_caretdown),
                    contentDescription = stringResource(R.string.schedule_time_table),
                    modifier = Modifier.size(16.dp)
                )
            }

            Row(Modifier.weight(1f)) {
                days.forEach { day ->
                    WeekdayHeaderCell(
                        day = day,
                        date = weekStartDate?.plusDays((day.value - 1).toLong()),
                        today = today,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(verticalScrollState)
        ) {
            TimeRuler(
                sections = ruler,
                breakItems = breakItems,
                rowHeight = RowHeight,
                breakHeight = BreakHeight,
                // 图片模式下时间轴整列垫半透明底
                modifier = Modifier
                    .width(RulerWidth)
                    .padding(2.dp)
                    .scheduleBackgroundScrim(),
            )
            GridBody(
                grid = grid,
                days = days,
                sections = ruler,
                breakItems = breakItems,
                rowHeight = RowHeight,
                breakHeight = BreakHeight,
                modifier = Modifier.weight(1f),
                onBlockClick = onBlockClick,
            )
        }
    }
}

/**
 * 单个星期表头单元格：有日期时在星期下面标出几号。
 * 今天用主色加粗，周末用弱化色，其余用 onSurface。
 * 宽度由调用方的 `Modifier.weight(1f)` 给定，与下面的网格列等宽。
 */
@Composable
private fun WeekdayHeaderCell(
    day: Weekday,
    date: LocalDate?,
    today: LocalDate?,
    modifier: Modifier = Modifier,
) {
    val isToday = date != null && date == today
    val isWeekend = day.value >= Weekday.SATURDAY.value

    val color = when {
        isToday -> MaterialTheme.colorScheme.primary
        isWeekend -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }

    Column(
        modifier = modifier.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = day.shortLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            color = color,
            maxLines = 1,
        )
        // 日期只标「几号」
        date?.let {
            Text(
                text = it.dayOfMonth.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                color = color,
                maxLines = 1,
            )
        }
    }
}

/** 课程块在网格中的摆放信息，作为 `Modifier.layoutId` 传递。 */
private data class Placement(val dayIndex: Int, val sectionIndex: Int, val span: Int)

/** 休息项的摆放信息，作为 `Modifier.layoutId` 传递。 */
private data class BreakPlacement(val afterSectionIndex: Int)

/** 时间轴上的元素：[SectionLabel] 是小节编号和时间，[Break] 是休息提示。 */
private sealed interface RulerItem {
    data class SectionLabel(val index: Int) : RulerItem
    data class Break(val index: Int, val label: String) : RulerItem
}

/**
 * 左侧时间轴：每个小节的编号和起止时间，休息位置显示午休 / 晚休提示。
 *
 * [RulerSection.staggered] 为 true 的行（开启「错峰时间」后的 2-1 / 2-2）连编号带时刻
 * 整体改用提醒色。
 */
@Composable
private fun TimeRuler(
    sections: List<RulerSection>,
    breakItems: List<BreakItem>,
    rowHeight: Dp,
    breakHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    val timeColor = MaterialTheme.colorScheme.onSurfaceVariant
    val alert = alertColor()
    val timeStyle = MaterialTheme.typography.labelSmall
    val labelStyle = MaterialTheme.typography.labelSmall
    val breakStyle = MaterialTheme.typography.labelSmall

    // 每个小节在纵轴上的起始位置（已累加前方休息条高度）
    val density = LocalDensity.current
    val breakIndices = remember(breakItems) { breakIndicesOf(breakItems) }
    val sectionYPositions = remember(sections, breakIndices, rowHeight, breakHeight) {
        with(density) {
            sectionYsPx(sections.size, breakIndices, rowHeight.roundToPx(), breakHeight.roundToPx())
        }
    }

    Layout(
        modifier = modifier,
        content = {
            sections.forEachIndexed { index, section ->
                // 错峰行改用提醒色；null 表示各自的默认色
                val staggeredTint = if (section.staggered) alert else null
                Column(
                    modifier = Modifier.layoutId(RulerItem.SectionLabel(index)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = section.label,
                        style = labelStyle,
                        color = labelColor,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "${section.startTime.display()}\n${section.endTime.display()}",
                        style = timeStyle,
                        color = staggeredTint ?: timeColor,
                        textAlign = TextAlign.Center,
                        lineHeight = timeStyle.fontSize,
                    )
                }
            }
            breakItems.forEach { breakItem ->
                Box(
                    modifier = Modifier
                        .layoutId(RulerItem.Break(breakItem.index, breakItem.label))
                        .fillMaxWidth()
                        .height(breakHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = breakItem.label,
                        style = breakStyle,
                        color = labelColor,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val rowHeightPx = rowHeight.roundToPx()
        val breakHeightPx = breakHeight.roundToPx()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 0

        val loose = Constraints(minWidth = 0, maxWidth = width, minHeight = 0, maxHeight = Constraints.Infinity)
        val placed = ArrayList<Pair<Any?, Placeable>>(measurables.size)
        measurables.forEach { measurable ->
            placed += measurable.layoutId to measurable.measure(loose)
        }

        layout(width, contentHeightPx(sections.size, breakIndices, rowHeightPx, breakHeightPx)) {
            placed.forEach { (layoutId, placeable) ->
                val x = (width - placeable.width) / 2
                when (val item = layoutId) {
                    is RulerItem.SectionLabel -> {
                        val y = sectionYPositions[item.index]
                        placeable.placeRelative(x, y + (rowHeightPx - placeable.height) / 2)
                    }
                    is RulerItem.Break -> {
                        // 休息条贴着它那一行的下方
                        placeable.placeRelative(x, breakYPx(sectionYPositions, item.index, rowHeightPx))
                    }
                    null -> Unit
                }
            }
        }
    }
}

/**
 * 表格主体，渲染规则：
 * - 课程起始小节：渲染一个跨多行的大卡片（高度 = span × 行高），无接缝
 * - 被课程覆盖的后续小节：不渲染（由起始卡片覆盖）
 * - 无课的小节：渲染灰色占位卡片
 */
@Composable
private fun GridBody(
    grid: ScheduleGrid,
    days: List<Weekday>,
    sections: List<RulerSection>,
    breakItems: List<BreakItem>,
    rowHeight: Dp,
    breakHeight: Dp,
    modifier: Modifier = Modifier,
    onBlockClick: (CourseBlock) -> Unit,
) {
    val density = LocalDensity.current
    val breakIndices = remember(breakItems) { breakIndicesOf(breakItems) }
    val sectionYPositions = remember(sections, breakIndices, rowHeight, breakHeight) {
        with(density) {
            sectionYsPx(sections.size, breakIndices, rowHeight.roundToPx(), breakHeight.roundToPx())
        }
    }

    val renderInfo = remember(grid, days, sections, breakIndices) {
        val courseStarts = mutableMapOf<Pair<Int, Int>, CourseBlock>()
        val coveredSections = mutableSetOf<Pair<Int, Int>>()

        days.forEachIndexed { dayIndex, day ->
            sections.forEachIndexed { sectionIndex, _ ->
                val block = findCourseBlock(grid, day, sectionIndex, sections) ?: return@forEachIndexed

                val startSectionIndex = findBigSectionStartIndex(
                    sections,
                    block.startBigSection,
                )
                if (startSectionIndex < 0) return@forEachIndexed

                // 覆盖区间只在起始小节一次性标记
                if (sectionIndex != startSectionIndex) return@forEachIndexed

                // block.span 以大小节计，换算成小节行数需乘以 SECTIONS_PER_BIG_SECTION
                val smallSectionSpan = block.span * SECTIONS_PER_BIG_SECTION

                courseStarts[dayIndex to sectionIndex] = block

                for (i in 0 until smallSectionSpan) {
                    coveredSections.add(dayIndex to (sectionIndex + i))
                }
            }
        }

        RenderInfo(courseStarts, coveredSections)
    }

    Layout(
        modifier = modifier,
        content = {
            sections.forEachIndexed { sectionIndex, _ ->
                days.forEachIndexed { dayIndex, _ ->
                    val key = dayIndex to sectionIndex

                    when {
                        key in renderInfo.courseStarts -> {
                            val block = renderInfo.courseStarts[key]!!
                            val smallSectionSpan = block.span * SECTIONS_PER_BIG_SECTION
                            CourseBlockCell(
                                block = block,
                                modifier = Modifier.layoutId(
                                    Placement(dayIndex, sectionIndex, smallSectionSpan),
                                ),
                                onClick = { onBlockClick(block) },
                            )
                        }
                        key !in renderInfo.coveredSections -> {
                            EmptySlotCard(
                                modifier = Modifier.layoutId(
                                    Placement(dayIndex, sectionIndex, 1),
                                ),
                            )
                        }
                        // 被起始卡片覆盖的小节：不渲染
                    }
                }
            }

            // 休息条：一张跨越所有列的卡片
            breakItems.forEach { breakItem ->
                BreakCard(
                    label = breakItem.label,
                    modifier = Modifier.layoutId(BreakPlacement(breakItem.index)),
                )
            }
        },
    ) { measurables, constraints ->
        val rowHeightPx = rowHeight.roundToPx()
        val breakHeightPx = breakHeight.roundToPx()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
        val columnWidth = if (days.isEmpty()) 0 else width / days.size

        val placed = ArrayList<Pair<Any?, Placeable>>(measurables.size)
        measurables.forEach { measurable ->
            val layoutId = measurable.layoutId
            when (layoutId) {
                is Placement -> {
                    // 卡片高度：覆盖行数 × 行高 + 中间夹着的休息条高度
                    val height = spanHeightPx(
                        layoutId.sectionIndex,
                        layoutId.sectionIndex + layoutId.span - 1,
                        breakIndices,
                        rowHeightPx,
                        breakHeightPx,
                    )
                    placed += layoutId to measurable.measure(
                        Constraints.fixed(columnWidth, height),
                    )
                }
                is BreakPlacement -> {
                    placed += layoutId to measurable.measure(
                        Constraints.fixed(width, breakHeightPx),
                    )
                }
                null -> Unit
            }
        }

        layout(width, contentHeightPx(sections.size, breakIndices, rowHeightPx, breakHeightPx)) {
            placed.forEach { (layoutId, placeable) ->
                when (layoutId) {
                    is Placement -> {
                        val y = sectionYPositions.getOrElse(layoutId.sectionIndex) { 0 }
                        placeable.placeRelative(columnWidth * layoutId.dayIndex, y)
                    }
                    is BreakPlacement -> {
                        placeable.placeRelative(
                            0,
                            breakYPx(sectionYPositions, layoutId.afterSectionIndex, rowHeightPx),
                        )
                    }
                    null -> Unit
                }
            }
        }
    }
}

/** 每个大节包含的小节数。 */
private const val SECTIONS_PER_BIG_SECTION = 2

/** 渲染信息：课程起始位置和覆盖区域。 */
private data class RenderInfo(
    val courseStarts: Map<Pair<Int, Int>, CourseBlock>,
    val coveredSections: Set<Pair<Int, Int>>,
)

/**
 * 查找大节 [bigSectionIndex] 首小节在 [sections] 中的下标；课程恒从大节的第 1 个小节开始。
 *
 * @return 未找到返回 -1
 */
private fun findBigSectionStartIndex(
    sections: List<RulerSection>,
    bigSectionIndex: Int,
): Int {
    return sections.indexOfFirst {
        it.bigSectionIndex == bigSectionIndex && it.sectionIndex == 1
    }
}

/**
 * 返回覆盖第 [sectionIndex] 小节（[sections] 的下标、非大节号）且属于 [day] 的课程块。
 *
 * @return 该位置无课程时返回 null
 */
private fun findCourseBlock(
    grid: ScheduleGrid,
    day: Weekday,
    sectionIndex: Int,
    sections: List<RulerSection>,
): CourseBlock? {
    val rulerSection = sections.getOrNull(sectionIndex) ?: return null

    for (block in grid.blocks) {
        if (block.course.weekday != day) continue
        if (rulerSection.bigSectionIndex in block.startBigSection..block.endBigSection) {
            return block
        }
    }
    return null
}

/** 空的小节占位卡片（无课时显示灰色）。 */
@Composable
private fun EmptySlotCard(
    modifier: Modifier = Modifier,
) {
    // 图片模式下用 EmptySlotImageAlpha，纯色模式 0.5f
    val alpha = if (LocalImageBackgroundActive.current) EmptySlotImageAlpha else 0.5f
    Box(
        modifier = modifier
            .padding(CellPadding)
            .clip(RoundedCornerShape(CellCorner))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)),
    )
}

/** 休息项卡片（午休 / 晚休）：跨越所有列，文字居中。 */
@Composable
private fun BreakCard(
    label: String,
    modifier: Modifier = Modifier,
) {
    // 图片模式下用 BreakImageAlpha，纯色模式 0.7f
    val alpha = if (LocalImageBackgroundActive.current) BreakImageAlpha else 0.7f
    Box(
        modifier = modifier
            .padding(horizontal = CellPadding)
            .clip(RoundedCornerShape(CellCorner))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 块与相邻块之间的外边距。 */
private val CellPadding = 1.5.dp

/** 圆角半径。 */
private val CellCorner = 4.dp

/** 一个大节行的高度。固定值，让时间轴与网格无需互相测量即可对齐。 */
private val RowHeight = 72.dp

/** 休息项的高度。 */
private val BreakHeight = 16.dp

/** 左侧时间轴的宽度，需能容纳 "08:00" 这样的时刻文本。 */
private val RulerWidth = 44.dp
