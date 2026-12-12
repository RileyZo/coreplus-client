package com.github.riley.coreplus.ui.schedule.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.github.riley.coreplus.ui.schedule.CourseBlockImageAlpha
import com.github.riley.coreplus.ui.schedule.EmptySlotImageAlpha
import com.github.riley.coreplus.ui.schedule.LocalImageBackgroundActive
import com.github.riley.coreplus.ui.schedule.breakIndicesOf
import com.github.riley.coreplus.ui.schedule.breakYPx
import com.github.riley.coreplus.ui.schedule.contentHeightPx
import com.github.riley.coreplus.ui.schedule.fixedBreaks
import com.github.riley.coreplus.ui.schedule.sectionYsPx
import com.github.riley.coreplus.ui.schedule.spanHeightPx
import com.github.riley.coreplus.ui.theme.alertColor
import com.github.riley.coreplus.ui.theme.courseColor

/**
 * 课表的**列表布局**：只看一天，从上到下一节接一节（技术设计文档 §6.1）。
 *
 * 与表格共用同一份 [ScheduleGrid] 与 [RulerSection]，只是把七列压成一列：
 *
 * - 左列：节次序号 + 该小节的起止时刻（对应表格的行头）
 * - 右列：每天一列卡片，课程卡片**跨它覆盖的那几行**，无课的行画灰色占位卡片
 * - 午休 / 晚休：插在对应两行之间的横条，位置与表格完全一致（见 [fixedBreaks]）
 *
 * 纵向排布沿用表格的「固定行高 + 绝对摆放」：行高不随内容变化，时间轴与卡片
 * 因此不可能互相挤开；整段内容按行数算出总高后交给外层 `verticalScroll` 滚动。
 *
 * @param grid 本周已算好的表格数据（连课合并、实时时间、错峰判定都在里面）
 * @param ruler 已展开的时间轴小节，行序与 [grid] 的定位共用同一份
 * @param day 要显示的那一天；由 [com.github.riley.coreplus.ui.schedule.ScheduleUiState.selectedDay] 给定
 * @param onBlockClick 点击课程卡片的回调，与表格一样打开课程详情
 */
@Composable
fun ScheduleList(
    grid: ScheduleGrid,
    ruler: List<RulerSection>,
    day: Weekday,
    modifier: Modifier = Modifier,
    onBlockClick: (CourseBlock) -> Unit = {},
) {
    val breakItems = remember(ruler) { fixedBreaks(ruler) }
    val breakIndices = remember(breakItems) { breakIndicesOf(breakItems) }
    val slots = remember(grid, day, ruler) { daySlots(grid.blocks, day, ruler) }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = HorizontalPadding, vertical = VerticalPadding),
    ) {
        Row {
            DayRuler(
                sections = ruler,
                breakIndices = breakIndices,
                rowHeight = SectionRowHeight,
                breakHeight = BreakHeight,
                modifier = Modifier.width(RulerWidth),
            )
            DayBody(
                slots = slots,
                sectionCount = ruler.size,
                breakItems = breakItems,
                breakIndices = breakIndices,
                rowHeight = SectionRowHeight,
                breakHeight = BreakHeight,
                modifier = Modifier.weight(1f),
                onBlockClick = onBlockClick,
            )
        }
    }
}

/**
 * 左侧节次轴：序号 + 开始时刻 + 结束时刻。
 *
 * 序号用**全表连续的小节号**（1、2、3…）而不是表格里那种「1-1 / 1-2」：
 * 列表只有一列，纵向读下来本来就是连续的，大节号在这里没有定位价值。
 *
 * 开启「错峰时间」后被平移的那两行连时刻一起改用提醒色，口径与表格一致（§6.7）。
 */
@Composable
private fun DayRuler(
    sections: List<RulerSection>,
    breakIndices: Set<Int>,
    rowHeight: Dp,
    breakHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val sectionYs = remember(sections, breakIndices, rowHeight, breakHeight) {
        with(density) {
            sectionYsPx(sections.size, breakIndices, rowHeight.roundToPx(), breakHeight.roundToPx())
        }
    }

    val numberStyle = MaterialTheme.typography.titleSmall
    val timeStyle = MaterialTheme.typography.labelSmall
    val numberColor = MaterialTheme.colorScheme.onSurface
    val timeColor = MaterialTheme.colorScheme.onSurfaceVariant
    val alert = alertColor()

    Layout(
        modifier = modifier,
        content = {
            sections.forEachIndexed { index, section ->
                val tint = if (section.staggered) alert else null
                Column(
                    modifier = Modifier.layoutId(index),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = (index + 1).toString(),
                        style = numberStyle,
                        color = numberColor,
                    )
                    Text(
                        text = section.startTime.display(),
                        style = timeStyle,
                        color = tint ?: timeColor,
                    )
                    Text(
                        text = section.endTime.display(),
                        style = timeStyle,
                        color = tint ?: timeColor,
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val rowHeightPx = rowHeight.roundToPx()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
        val placeables = measurables.map { it.measure(Constraints(maxWidth = width)) }

        layout(
            width,
            with(density) { contentHeightPx(sections.size, breakIndices, rowHeightPx, breakHeight.roundToPx()) },
        ) {
            placeables.forEachIndexed { index, placeable ->
                val rowTop = sectionYs.getOrElse(index) { 0 }
                placeable.placeRelative(
                    x = (width - placeable.width) / 2,
                    y = rowTop + ((rowHeightPx - placeable.height) / 2),
                )
            }
        }
    }
}

/**
 * 右侧卡片列。
 *
 * 渲染规则与表格的表体一致：
 * - 课程起始行画一张跨行卡片（高度 = 覆盖行数 × 行高 + 中间夹着的休息条高度）
 * - 被这张卡片盖住的后续行不再画东西
 * - 其余行各画一张灰色占位卡片，让「这节课不上」与「这一节本来没安排」都读得出来
 */
@Composable
private fun DayBody(
    slots: List<BlockSlot>,
    sectionCount: Int,
    breakItems: List<BreakItem>,
    breakIndices: Set<Int>,
    rowHeight: Dp,
    breakHeight: Dp,
    modifier: Modifier = Modifier,
    onBlockClick: (CourseBlock) -> Unit,
) {
    val density = LocalDensity.current
    val sectionYs = remember(sectionCount, breakIndices, rowHeight, breakHeight) {
        with(density) {
            sectionYsPx(sectionCount, breakIndices, rowHeight.roundToPx(), breakHeight.roundToPx())
        }
    }
    // 被卡片盖住的那些行不再画占位卡片
    val coveredRows = remember(slots) {
        buildSet {
            slots.forEach { slot -> addAll(slot.startRow..slot.endRow) }
        }
    }
    val staggeredLabel = stringResource(R.string.course_tag_staggered)

    Layout(
        modifier = modifier,
        content = {
            slots.forEach { slot ->
                CourseCard(
                    block = slot.block,
                    staggeredLabel = staggeredLabel,
                    modifier = Modifier.layoutId(BodyItem.Course(slot.startRow, slot.endRow)),
                    onClick = { onBlockClick(slot.block) },
                )
            }
            (0 until sectionCount).forEach { row ->
                if (row !in coveredRows) {
                    EmptyCard(modifier = Modifier.layoutId(BodyItem.Empty(row)))
                }
            }
            breakItems.forEach { breakItem ->
                BreakCard(
                    label = breakItem.label,
                    modifier = Modifier.layoutId(BodyItem.Break(breakItem.index)),
                )
            }
        },
    ) { measurables, constraints ->
        val rowHeightPx = rowHeight.roundToPx()
        val breakHeightPx = breakHeight.roundToPx()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 0

        val placed = measurables.map { measurable ->
            val item = measurable.layoutId
            val height = when (item) {
                is BodyItem.Course -> spanHeightPx(item.startRow, item.endRow, breakIndices, rowHeightPx, breakHeightPx)
                is BodyItem.Empty -> rowHeightPx
                is BodyItem.Break -> breakHeightPx
                // layoutId 只可能是上面三种；兜底成 0 高，宁可少画一张卡片也不让测量阶段抛异常
                else -> 0
            }
            item to measurable.measure(Constraints.fixed(width, height))
        }

        layout(width, contentHeightPx(sectionCount, breakIndices, rowHeightPx, breakHeightPx)) {
            placed.forEach { (item, placeable) ->
                val y = when (item) {
                    is BodyItem.Course -> sectionYs.getOrElse(item.startRow) { 0 }
                    is BodyItem.Empty -> sectionYs.getOrElse(item.row) { 0 }
                    is BodyItem.Break -> breakYPx(sectionYs, item.afterRow, rowHeightPx)
                    else -> 0
                }
                placeable.placeRelative(0, y)
            }
        }
    }
}

/** 卡片列里一个元素的摆放依据，作为 `Modifier.layoutId` 传递。 */
private sealed interface BodyItem {
    /** 课程卡片：从 [startRow] 跨到 [endRow]（两端都含）。 */
    data class Course(val startRow: Int, val endRow: Int) : BodyItem

    /** 无课占位卡片。 */
    data class Empty(val row: Int) : BodyItem

    /** 休息条：挂在第 [afterRow] 行下方。 */
    data class Break(val afterRow: Int) : BodyItem
}

/** 一个课程块在列表里占据的行区间（小节下标，两端都含）。 */
internal data class BlockSlot(
    val block: CourseBlock,
    val startRow: Int,
    val endRow: Int,
)

/**
 * 把某一天的课程块映射到小节行区间。
 *
 * 起止都按**小节内容**查找而不是按「大节数 × 每大节两小节」推算：
 * 作息表的大节划分将来若不再等长，这里不需要跟着改。
 * 起始大节或结束大节在作息表里不存在时整个块被丢弃（表格那边同样不会画它）。
 *
 * 返回顺序按起始行升序，卡片因此自上而下稳定排列。
 */
internal fun daySlots(
    blocks: List<CourseBlock>,
    day: Weekday,
    sections: List<RulerSection>,
): List<BlockSlot> {
    if (sections.isEmpty()) return emptyList()

    val slots = buildList {
        for (block in blocks) {
            if (block.course.weekday != day) continue

            val startRow = sections.indexOfFirst { section ->
                (section.bigSectionIndex == block.startBigSection) && (section.sectionIndex == 1)
            }
            val endRow = sections.indexOfLast { section -> section.bigSectionIndex == block.endBigSection }
            // 起始行找不到、或结束行反而在前头：这一块的行区间画不出来，丢掉
            if ((startRow >= 0) && (endRow >= startRow)) add(BlockSlot(block, startRow, endRow))
        }
    }
    return slots.sortedBy { it.startRow }
}

/**
 * 一张课程卡片。
 *
 * 固定四段：课程名 → 地点 → 教师 / 分组 → 错峰提醒。起止时刻与节次**不在这里重复**——
 * 左侧节次轴已经逐行列出，卡片正好跨那几行。
 *
 * 卡片高度由行高决定、不随内容长高，所以放不下时必须逐级让位（[fitCardContent]）：
 * 一门十来个字的长课名占两行时，不把地点挤到卡片外面。被丢掉的信息仍能在详情弹窗里看到。
 *
 * 配色沿用课程十色调色板（[courseColor]），与表格里的同一个块视觉同源。
 */
@Composable
private fun CourseCard(
    block: CourseBlock,
    staggeredLabel: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val color = courseColor(block.course.name)
    val detailLabel = stringResource(R.string.course_detail_title)
    val alert = alertColor()
    // 图片模式下只轻微透底，与表格的课程块同一口径；前景色不动，纯色模式保持不透明
    val backgroundAlpha = if (LocalImageBackgroundActive.current) CourseBlockImageAlpha else 1f

    val nameStyle = MaterialTheme.typography.titleLarge.copy(
        fontWeight = FontWeight.SemiBold,
        color = color.content,
    )
    val locationStyle = MaterialTheme.typography.bodyMedium.copy(
        color = color.content.copy(alpha = LocationAlpha),
    )
    val infoStyle = MaterialTheme.typography.bodySmall.copy(
        color = color.content.copy(alpha = InfoAlpha),
    )
    val staggeredStyle = MaterialTheme.typography.labelMedium.copy(color = alert)

    val textMeasurer = rememberTextMeasurer()
    // 教师与分组并成一行：两项都是次要信息，各占一行会把地点挤到卡片外面
    val info = listOf(block.course.teacher, block.course.group)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

    Box(
        modifier = modifier
            .padding(CardGap)
            .clip(RoundedCornerShape(CardCorner))
            .background(color.background.copy(alpha = backgroundAlpha))
            .clickable(onClickLabel = detailLabel, onClick = onClick),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(CardInnerPadding),
        ) {
            val availablePx = constraints.maxHeight
            val widthPx = constraints.maxWidth
            val lineGapPx = with(LocalDensity.current) { LineGap.roundToPx() }

            val plan = remember(
                block,
                info,
                staggeredLabel,
                availablePx,
                widthPx,
                nameStyle,
                locationStyle,
                infoStyle,
                staggeredStyle,
                textMeasurer,
            ) {
                fun heightOf(text: String, style: TextStyle, maxLines: Int): Int =
                    textMeasurer.measure(
                        text = text,
                        style = style,
                        maxLines = maxLines,
                        constraints = Constraints(maxWidth = widthPx),
                    ).size.height

                fitCardContent(
                    CardLines(
                        nameOneLinePx = heightOf(block.course.name, nameStyle, 1),
                        nameTwoLinesPx = heightOf(block.course.name, nameStyle, 2),
                        locationPx = block.course.location
                            .takeIf { it.isNotBlank() }
                            ?.let { heightOf(it, locationStyle, 2) },
                        infoPx = info.takeIf { it.isNotEmpty() }?.let { heightOf(it, infoStyle, 1) },
                        staggeredPx = if (block.staggeredDismissal) {
                            heightOf(staggeredLabel, staggeredStyle, 1)
                        } else {
                            null
                        },
                    ),
                    availablePx = availablePx,
                    lineGapPx = lineGapPx,
                )
            }

            Column {
                Text(
                    text = block.course.name,
                    style = nameStyle,
                    maxLines = plan.nameLines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (plan.location && block.course.location.isNotBlank()) {
                    Spacer(Modifier.height(LineGap))
                    Text(
                        text = block.course.location,
                        style = locationStyle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (plan.info && info.isNotEmpty()) {
                    Spacer(Modifier.height(LineGap))
                    Text(text = info, style = infoStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (plan.staggered && block.staggeredDismissal) {
                    Spacer(Modifier.height(LineGap))
                    Text(text = staggeredLabel, style = staggeredStyle, maxLines = 1)
                }
            }
        }
    }
}

/**
 * 卡片各段内容的高度（像素）。
 *
 * 可选项用 null 而不是 0：「没有这一项」与「有但量不到高」是两回事，
 * 前者本来就不该占一个行间距。
 */
internal data class CardLines(
    val nameOneLinePx: Int,
    val nameTwoLinesPx: Int,
    val locationPx: Int? = null,
    val infoPx: Int? = null,
    val staggeredPx: Int? = null,
)

/** 纵向让位的结果：课程名保留几行、其余三段还剩哪几段。 */
internal data class CardFit(
    val nameLines: Int,
    val location: Boolean,
    val info: Boolean,
    val staggered: Boolean,
)

/**
 * 卡片高度固定（由行高决定），因此内容放不下时要逐级让位。
 *
 * 让位顺序照搬表格的口径（技术设计文档 §6.7）：**教师 / 分组先走**，
 * 其次课程名从两行收成一行（课程名是卡片的身份，**永不丢**，只省略），
 * 再次错峰提醒，最后才是地点。全部让完仍放不下就交给省略号与裁切兜底。
 *
 * 纯函数：高度由调用方实测后传入，不依赖 Compose，可直接单测。
 *
 * @param availablePx 卡片去掉内外边距后的可用高度
 * @param lineGapPx 两段之间的空隙，只在两段**都**存在时才计入
 */
internal fun fitCardContent(lines: CardLines, availablePx: Int, lineGapPx: Int): CardFit {
    fun height(namePx: Int, fit: CardFit): Int {
        var used = namePx
        if (fit.location) {
            lines.locationPx?.let { used += lineGapPx + it }
        }
        if (fit.info) {
            lines.infoPx?.let { used += lineGapPx + it }
        }
        if (fit.staggered) {
            lines.staggeredPx?.let { used += lineGapPx + it }
        }
        return used
    }

    // 从「全都要」到「只剩课程名」，第一个装得下的就是结果
    val steps = listOf(
        CardFit(nameLines = 2, location = true, info = true, staggered = true),
        CardFit(nameLines = 2, location = true, info = false, staggered = true),
        CardFit(nameLines = 1, location = true, info = false, staggered = true),
        CardFit(nameLines = 1, location = true, info = false, staggered = false),
        CardFit(nameLines = 1, location = false, info = false, staggered = false),
    )

    return steps.firstOrNull { step ->
        val namePx = if (step.nameLines == 1) lines.nameOneLinePx else lines.nameTwoLinesPx
        height(namePx, step) <= availablePx
    } ?: steps.last()
}

/** 无课小节的灰色占位卡片。 */
@Composable
private fun EmptyCard(modifier: Modifier = Modifier) {
    // 图片模式下更透（与表格空格卡同一口径）；纯色模式保持本布局原值
    val alpha = if (LocalImageBackgroundActive.current) EmptySlotImageAlpha else EmptyAlpha
    Box(
        modifier = modifier
            .padding(CardGap)
            .clip(RoundedCornerShape(CardCorner))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)),
    )
}

/** 午休 / 晚休横条：横跨整列，文字居中。 */
@Composable
private fun BreakCard(
    label: String,
    modifier: Modifier = Modifier,
) {
    // 图片模式下中等透明，与表格休息条同一口径；纯色模式保持本布局原值
    val alpha = if (LocalImageBackgroundActive.current) BreakImageAlpha else BreakAlpha
    Box(
        modifier = modifier
            .padding(horizontal = CardGap)
            .clip(RoundedCornerShape(CardCorner))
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

/**
 * 一个小节行的高度：课程卡片至少跨两个小节，因此单节课至少有两行高。
 *
 * 取到 64dp 是为了让「课程名 + 地点 + 教师 / 分组 + 错峰提醒」四段在一节课上摆得下，
 * 不至于每门错峰的课都要丢一行。
 */
private val SectionRowHeight = 64.dp

/** 午休 / 晚休横条的高度。 */
private val BreakHeight = 24.dp

/** 左侧节次轴的宽度，需容下 `08:00` 这样的时刻。 */
private val RulerWidth = 48.dp

/** 卡片与相邻卡片之间的外边距（上下各一份，相邻卡片之间即为两倍）。 */
private val CardGap = 5.dp

/** 卡片圆角。 */
private val CardCorner = 14.dp

/**
 * 卡片内文字与边缘的距离。
 *
 * 与 [LineGap] 一起决定「单节课能不能把四段信息全装下」：按 64dp 行高实测，
 * 一行课程名 + 地点 + 教师 / 分组 + 错峰提醒正好差几个像素，于是错峰课会丢教师。
 * 收到 10dp / 2dp 后四段能常住，再长就得靠 [fitCardContent] 让位。
 */
private val CardInnerPadding = 10.dp

/** 卡片内两段信息之间的空隙。 */
private val LineGap = 2.dp

/** 整段内容的左右留白。 */
private val HorizontalPadding = 12.dp

/** 首行与末行的留白，避免节次号被裁切。 */
private val VerticalPadding = 8.dp

/** 地点的淡化程度：比课程名轻，但仍比教师重一档。 */
private const val LocationAlpha = 0.85f

/** 教师 / 分组的淡化程度。 */
private const val InfoAlpha = 0.65f

/** 无课占位卡片的底色浓度。 */
private const val EmptyAlpha = 0.45f

/** 休息条的底色浓度：比占位卡片略实，表示「这段时间是安排好的休息」。 */
private const val BreakAlpha = 0.7f
