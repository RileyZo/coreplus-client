package com.github.riley.coreplus.ui.schedule.table

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.schedule.CourseBlock
import com.github.riley.coreplus.ui.theme.alertColor
import com.github.riley.coreplus.ui.theme.courseColor

/**
 * 表格里的一个课程块。
 *
 * 块内分成三个槽位，各自的摆放与自适应规则不同（技术设计文档 §6.2 / §6.7）：
 *
 * | 槽位 | 内容 | 宽度自适应 | 纵向空间不足时 |
 * |---|---|---|---|
 * | 课程名 | 按块宽折行的多行，加粗靠顶 | 折行（[splitCourseName]） | 不丢 |
 * | 标签 | 错峰下课 / 教师 / 分组 | 缩小 + 居中，放得下则原尺寸 + 靠左 | **按优先级依次丢弃** |
 * | 教室 | 楼栋 + 房间固定两行，贴底 | 同上（两行共用一个倍率） | 不丢（缩到下限后裁切） |
 *
 * 标签由 [blockTags] 统一派生，布局代码只认「课程名行 + 标签列表 + 贴底教室」三个槽位，
 * 因此再加一种标签不需要改本文件。显示逻辑：
 * 1. 课程名称：按**当前块宽**自适应分行，垂直靠顶；列变宽（例如关掉「显示周末」）时
 *    一行会多装几个字，括号组、英文单词等整体不会被劈成两半，详见 [splitCourseName]
 * 2. 标签：不允许换行，字号较小；宽度不足时整体缩小并居中（见 [widthScaleFor]），
 *    放得下时原尺寸靠左。空白字段不产出标签，因此不占位
 * 3. 教室位置：**固定两行**——第一行楼栋、第二行房间，整体贴到块底；
 *    两行共用同一个缩放倍率，因此永远不会出现第三行或折行；
 *    但放大到与课程名**等大**即封顶，此后块再宽教室也不再放大，两行改为靠左钉死
 * 4. 符号处理：全角转半角（[processHalfWidth]），括号只占半格，断行更紧凑
 *
 * 缩放同时受纵向剩余空间约束：块太矮（或课程名太长）时以「放得下两行教室」为准，
 * 保证教室不会盖到上方的内容。标签同样计入顶部高度，因此多一行标签之后教室会
 * 自动缩小而不是叠上去；若连「缩到最小的两行教室」都顶不下，则由 [selectVisibleTags]
 * 按丢弃顺序逐个让位（分组 → 教师 → 错峰下课）——「在哪上」比「第几组」更要紧，
 * 被丢掉的标签仍可在课程详情弹窗里看到。
 */
@Composable
fun CourseBlockCell(
    block: CourseBlock,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val color = courseColor(block.course.name)
    val detailLabel = stringResource(R.string.course_detail_title)
    val staggeredLabel = stringResource(R.string.course_tag_staggered)
    val alert = alertColor()

    // 标签只依赖块数据与文案，与块的实际尺寸无关，因此能在测量之前就定下来
    val tags = remember(block, staggeredLabel) { blockTags(block, staggeredLabel) }

    val baseStyle = MaterialTheme.typography.labelSmall
    val nameStyle = baseStyle.copy(
        fontWeight = FontWeight.SemiBold,
        color = color.content,
        lineHeight = LineHeightText,
    )
    // MUTED 标签：教师与分组，字号较小、颜色稍浅
    val mutedTagStyle = baseStyle.copy(
        fontSize = TagFontSize,
        color = color.content.copy(alpha = TagAlpha),
        lineHeight = LineHeightText,
    )
    // ALERT 标签：错峰下课，改用提醒色（不随课程配色变，否则在橙色系的块上就看不出来了）
    val alertTagStyle = baseStyle.copy(
        fontSize = TagFontSize,
        color = alert,
        lineHeight = LineHeightText,
    )
    val tagStyles = remember(mutedTagStyle, alertTagStyle) {
        mapOf(
            BlockTag.Emphasis.MUTED to mutedTagStyle,
            BlockTag.Emphasis.ALERT to alertTagStyle,
        )
    }
    // 教室的基准样式：行高贴着字号（Compose 默认已不含字体上下留白），缩放后才能真的「紧靠」块底
    val locationStyle = baseStyle.copy(
        color = color.content,
        lineHeight = baseStyle.fontSize * LocationLineHeightRatio,
    )

    Box(
        modifier = modifier
            .padding(CellPadding)
            .clip(RoundedCornerShape(CellCorner))
            .background(color.background)
            .clickable(
                onClickLabel = detailLabel,
                onClick = onClick,
            )
            .padding(CellInnerPadding),
    ) {
        CourseBlockContent(
            name = block.course.name,
            tags = tags,
            tagStyles = tagStyles,
            location = splitLocation(block.course.location),
            nameStyle = nameStyle,
            locationStyle = locationStyle,
        )
    }
}

/**
 * 课程块内容：顶部排课程名与标签，教室贴底并按可用宽度缩放。
 *
 * 用 [BoxWithConstraints] 拿到「边距内」的可用宽高（外层的 [CellPadding] 与
 * [CellInnerPadding] 已被扣掉），再据此算出：
 * - 课程名每行能放几个全角字（[nameLineWidth]）：列变宽时一行装更多字，
 *   关掉「显示周末」后不会仍然死板地两字一行；
 * - 每个标签的缩放倍率（[widthScaleFor]）：单行放不下就整体缩小并居中，
 *   放得下则原尺寸靠左，上限恒为 1（只缩不放）；
 * - 保留哪些标签（[selectVisibleTags]）：先给贴底教室预留最坏高度，
 *   再按 [BlockTag.dropOrder] 从小到大丢弃装不下的；
 * - 教室文本的缩放倍率（[locationScaleFor]）：上限是课程名字号，
 *   封顶后两行靠左钉死，块再大也不再放大、不再跑位。
 */
@Composable
private fun CourseBlockContent(
    name: String,
    tags: List<BlockTag>,
    tagStyles: Map<BlockTag.Emphasis, TextStyle>,
    location: LocationLines,
    nameStyle: TextStyle,
    locationStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val lineGapPx = with(LocalDensity.current) { LineGap.roundToPx() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val contentWidthPx = constraints.maxWidth
        val contentHeightPx = constraints.maxHeight

        // 课程名按当前块宽分行：列宽变了，每行的字数也跟着变
        val nameLines = remember(name, nameStyle, contentWidthPx, textMeasurer) {
            splitCourseName(name, nameLineWidth(textMeasurer, nameStyle, contentWidthPx))
        }

        val nameHeightPx = remember(nameLines, nameStyle, lineGapPx, textMeasurer) {
            linesHeight(textMeasurer, nameLines, nameStyle, lineGapPx)
        }

        // 标签：先按块宽定倍率与对齐（只依赖宽度），量出各自高度后才能参与纵向取舍
        val resolvedTags = remember(tags, tagStyles, contentWidthPx, textMeasurer) {
            tags.map { tag ->
                resolveTag(textMeasurer, tag, tagStyles.getValue(tag.emphasis), contentWidthPx)
            }
        }

        // 上方（课程名 + 保留下来的标签）吃掉的高度，剩下的才归教室。
        // 标签是「锦上添花」：窄列 + 长课名时会把贴底的教室顶出块外，
        // 所以以「教室缩到最小时也放得下」为底线，装不下的标签按 dropOrder 依次让位
        // ——「在哪上」比「第几组」更要紧，被丢掉的标签依旧能在详情弹窗里看到。
        val minLocationHeightPx = remember(location, locationStyle, textMeasurer) {
            minLocationHeight(textMeasurer, locationStyle, location)
        }
        val visibleTags = remember(
            resolvedTags,
            nameHeightPx,
            minLocationHeightPx,
            lineGapPx,
            contentHeightPx,
        ) {
            selectVisibleTags(
                tags = resolvedTags,
                nameHeightPx = nameHeightPx,
                reservedBottomPx = minLocationHeightPx,
                lineGapPx = lineGapPx,
                availablePx = contentHeightPx,
            )
        }
        val topHeightPx = remember(visibleTags, nameHeightPx, lineGapPx) {
            topContentHeight(nameHeightPx, visibleTags, lineGapPx)
        }

        // 上限 = 课程名字号：教室再怎么撑也追不过课程名
        val maxLocationScale = maxLocationScaleFor(nameStyle, locationStyle)
        val locationScale = remember(
            location,
            locationStyle,
            maxLocationScale,
            contentWidthPx,
            contentHeightPx,
            topHeightPx,
            lineGapPx,
            textMeasurer,
        ) {
            locationScaleFor(
                textMeasurer = textMeasurer,
                style = locationStyle,
                location = location,
                maxScale = maxLocationScale,
                availableWidthPx = contentWidthPx.toFloat(),
                availableHeightPx = if (topHeightPx > 0) {
                    contentHeightPx - topHeightPx - lineGapPx
                } else {
                    contentHeightPx
                },
            )
        }
        // 已经放大到与课程名等大：两行靠左钉死，块再宽也不动；还没封顶时才居中
        val locationAlign = alignForScale(locationScale, maxLocationScale)

        val scaledLocationStyle = locationStyle.scaledBy(locationScale)

        Column(modifier = Modifier.fillMaxSize()) {
            nameLines.forEachIndexed { index, line ->
                BlockText(text = line, style = nameStyle, topGap = index > 0)
            }
            // 标签紧跟课程名，按 blockTags 给出的显示顺序依次排下
            visibleTags.forEachIndexed { index, tag ->
                BlockText(
                    text = tag.text,
                    style = tag.style,
                    align = tag.align,
                    topGap = (index > 0) || nameLines.isNotEmpty(),
                )
            }

            // 教室贴底：剩余高度全部吃在这里
            Spacer(modifier = Modifier.weight(1f))

            if (location.building.isNotEmpty()) {
                Text(
                    text = location.building,
                    style = scaledLocationStyle,
                    textAlign = locationAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (topHeightPx > 0) LineGap else 0.dp),
                )
            }
            if (location.room.isNotEmpty()) {
                Text(
                    text = location.room,
                    style = scaledLocationStyle,
                    textAlign = locationAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * 课程名 / 标签一行的通用文本：单行、不换行、行间距固定。
 *
 * [align] 由 [alignForScale] 给出：未被缩小时靠左，被缩小时居中。
 */
@Composable
private fun BlockText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start,
    topGap: Boolean = false,
) {
    Text(
        text = text,
        style = style,
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (topGap) LineGap else 0.dp),
    )
}

/**
 * 把一个标签按当前块宽解析成可直接渲染的 [ResolvedTag]。
 *
 * 上限恒为 1：标签**只缩不放**，列变宽时回到原尺寸并靠左，不会像教室那样被撑大。
 */
private fun resolveTag(
    textMeasurer: TextMeasurer,
    tag: BlockTag,
    baseStyle: TextStyle,
    contentWidthPx: Int,
): ResolvedTag {
    val scale = widthScaleFor(
        textMeasurer = textMeasurer,
        style = baseStyle,
        lines = listOf(tag.text),
        availableWidthPx = contentWidthPx.toFloat(),
    ).coerceIn(MinTagScale, 1f)
    val style = baseStyle.scaledBy(scale)
    return ResolvedTag(
        text = tag.text,
        style = style,
        align = alignForScale(scale, 1f),
        dropOrder = tag.dropOrder,
        heightPx = textMeasurer.measure(tag.text, style, maxLines = 1).size.height,
    )
}

/**
 * 教室缩放倍率。
 *
 * 宽度优先：让最宽的一行（正常就是楼栋行）铺满 [availableWidthPx]；
 * 高度兜底：两行放大后放不下时退回按可用高度缩放，避免与上方课程名重叠；
 * 上限封顶：[maxScale] 由课程名字号换算而来，教室永远大不过课程名。
 */
private fun locationScaleFor(
    textMeasurer: TextMeasurer,
    style: TextStyle,
    location: LocationLines,
    maxScale: Float,
    availableWidthPx: Float,
    availableHeightPx: Int,
): Float {
    if (location.building.isEmpty() || availableWidthPx <= 0f) {
        return maxScale
    }

    val lines = listOf(location.building, location.room).filter { it.isNotEmpty() }

    // 两行都必须是单行：以最宽的那行为准填满宽度，另一行随之居中
    val widthScale = widthScaleFor(textMeasurer, style, lines, availableWidthPx)

    val twoLineHeightPx = linesHeight(textMeasurer, lines, style, lineGapPx = 0)
    val heightScale = if (availableHeightPx <= 0) {
        MinLocationScale
    } else {
        availableHeightPx.toFloat() / twoLineHeightPx.coerceAtLeast(1)
    }

    return widthScale
        .coerceAtMost(heightScale)
        .coerceIn(MinLocationScale, maxScale)
}

/**
 * 教室字号允许的最大倍率：放大到与课程名**等大**为止。
 *
 * 两者基准都是 `labelSmall`，因此正常情况下倍率就是 1——教室只会被缩小，
 * 不会因为列变宽而被撑大。
 */
private fun maxLocationScaleFor(nameStyle: TextStyle, locationStyle: TextStyle): Float {
    if (nameStyle.fontSize.isUnspecified || locationStyle.fontSize.isUnspecified) return 1f

    val ratio = nameStyle.fontSize.value / locationStyle.fontSize.value
    return if (ratio.isFinite()) ratio.coerceAtLeast(MinLocationScale) else 1f
}

/**
 * 若干行**同一样式**文本叠起来的像素高度（含行间距）。
 *
 * 课程名分行与教室两行都走这里；传 `lineGapPx = 0` 即「只要各行高度之和」。
 */
private fun linesHeight(
    textMeasurer: TextMeasurer,
    lines: List<String>,
    style: TextStyle,
    lineGapPx: Int,
): Int {
    var used = 0
    lines.forEachIndexed { index, line ->
        used += textMeasurer.measure(line, style, maxLines = 1).size.height
        if (index < lines.lastIndex) used += lineGapPx
    }
    return used
}

/**
 * 让 [lines] 里最宽的一行正好铺满 [availableWidthPx] 所需的缩放倍率，**不做 clamp**。
 *
 * 贴底教室（两行共用一个倍率）与标签（单行）都走这里，保证两者的宽度自适应规则一致：
 * 宽度不足 → 缩小（调用方随后配 [alignForScale] 得到居中），宽度充足 → 倍率 ≥ 1（靠左）。
 * 上下限由各调用方自己定：教室允许放大到与课程名等大，标签只缩不放。
 */
internal fun widthScaleFor(
    textMeasurer: TextMeasurer,
    style: TextStyle,
    lines: List<String>,
    availableWidthPx: Float,
): Float {
    val measured = lines.filter { it.isNotEmpty() }
    if (measured.isEmpty() || availableWidthPx <= 0f) return 1f

    val widestPx = measured
        .maxOf { textMeasurer.measure(it, style, maxLines = 1).size.width }
        .coerceAtLeast(1)
    return availableWidthPx / widestPx
}

/**
 * 由缩放倍率定水平对齐：已到 [maxScale]（即没被缩小）→ 靠左；还在缩小 → 居中。
 *
 * 居中是因为缩小后文本比块窄，居中比贴着左边留一大块空白更好看；
 * 而没被缩小时靠左，可以让多行文本的左边缘对齐成一条线。
 */
internal fun alignForScale(scale: Float, maxScale: Float): TextAlign =
    if (scale >= maxScale - ScaleEpsilon) TextAlign.Start else TextAlign.Center

/**
 * 贴底教室两行在**最坏情况**（缩到 [MinLocationScale]）下需要的高度。
 *
 * 用它当预留空间，才能保证「决定不画某个标签」时教室真的画得下，而不是仍然重叠。
 */
private fun minLocationHeight(
    textMeasurer: TextMeasurer,
    style: TextStyle,
    location: LocationLines,
): Int {
    if (location.building.isEmpty()) return 0

    val small = style.scaledBy(MinLocationScale)
    var used = textMeasurer.measure(location.building, small, maxLines = 1).size.height
    if (location.room.isNotEmpty()) {
        used += textMeasurer.measure(location.room, small, maxLines = 1).size.height
    }
    return used
}

/**
 * 当前块宽能放下几个全角字符，作为 [splitCourseName] 的行宽预算。
 *
 * 用「国」当标尺实测一个全角字的像素宽，再取整——宁可留白，
 * 也不让最后一格被 [TextOverflow.Clip] 切掉半个字。
 */
private fun nameLineWidth(
    textMeasurer: TextMeasurer,
    style: TextStyle,
    availableWidthPx: Int,
): Float {
    if (availableWidthPx <= 0) return DefaultNameLineWidth

    val fullWidthPx = textMeasurer.measure(FullWidthRuler, style, maxLines = 1).size.width
    if (fullWidthPx <= 0) return DefaultNameLineWidth

    // 两个像素宽度都是 Int，整数除法天然向下取整
    return (availableWidthPx / fullWidthPx).coerceAtLeast(1).toFloat()
}

/** 按倍率缩放字号与行高，单位（sp）保持不变。 */
private fun TextStyle.scaledBy(scale: Float): TextStyle =
    if (scale == 1f) {
        this
    } else {
        copy(
            fontSize = fontSize * scale,
            lineHeight = lineHeight * scale,
        )
    }

/** 教室拆分结果：[building] 为楼栋行，[room] 为房间行；[room] 为空时只显示一行。 */
private data class LocationLines(val building: String, val room: String)

/** 常见楼栋后缀，优先在其之后断成「楼栋 / 房间」两行。 */
private val BuildingSuffixes = charArrayOf('楼', '栋', '座', '区', '院')

/** 兜底分隔符。 */
private val LocationSeparators = charArrayOf(' ', '-', '.', '/', '(', '（', ':', '：')

/**
 * 把教室位置拆成固定的两行：楼栋 + 房间。
 *
 * 依次尝试「楼栋后缀之后」「首个数字之前」「分隔符处」三种切点，都不成立时中点平分。
 * 例如 `启明楼605` → `启明楼` / `605`，`A201` → `A` / `201`，`体育馆 2 层` → `体育馆` / `2层`。
 */
private fun splitLocation(location: String): LocationLines {
    val text = processHalfWidth(location).trim()
    if (text.isEmpty()) return LocationLines("", "")

    // 1) 楼栋后缀切分：后缀归第一行，如「启明楼605」
    BuildingSuffixes.forEach { suffix ->
        val index = text.indexOf(suffix)
        if (index > 0) {
            return LocationLines(text.substring(0, index + 1), text.substring(index + 1).trim())
        }
    }

    // 2) 首个数字前切分：如「教三201」「A201」
    val firstDigit = text.indexOfFirst { it.isDigit() }
    if (firstDigit > 0) {
        return LocationLines(text.substring(0, firstDigit), text.substring(firstDigit).trim())
    }

    // 3) 分隔符切分
    LocationSeparators.forEach { separator ->
        val index = text.indexOf(separator)
        if (index > 0 && index < text.lastIndex) {
            return LocationLines(text.substring(0, index), text.substring(index + 1).trim())
        }
    }

    // 4) 中点平分，保证仍是两行
    val mid = (text.length + 1) / 2
    return if (text.length > 1) {
        LocationLines(text.substring(0, mid), text.substring(mid))
    } else {
        LocationLines(text, "")
    }
}

/** 块与相邻块之间的外边距，留出网格线的视觉空隙。 */
private val CellPadding = 1.5.dp

/** 圆角半径。 */
private val CellCorner = 4.dp

/** 块内文字与边缘的距离。 */
private val CellInnerPadding = 7.dp

private val LineHeightText = 14.sp

/** 标签（教师 / 分组 / 错峰下课）的字号。 */
private val TagFontSize = 9.sp

/** MUTED 标签的淡化程度。 */
private const val TagAlpha = 0.7f

/** 行与行之间的空隙。 */
private val LineGap = 2.dp

/** 教室行高相对字号的比例：贴着字号，两行才显得成组。 */
private const val LocationLineHeightRatio = 1.1f

/** 教室缩放下限：再小就读不出来了，宁可裁掉。 */
private const val MinLocationScale = 0.5f

/** 标签缩放下限：同样宁可不画也不画到读不出来。 */
private const val MinTagScale = 0.6f

/** 判断教室是否已经顶到缩放上限的容差。 */
private const val ScaleEpsilon = 0.001f

/** 量全角宽度的标尺字：CJK 汉字的字宽恒为一个全角。 */
private const val FullWidthRuler = "国"

/** 量不到宽度时的兜底行宽，与旧版「每行 2 字」一致。 */
private const val DefaultNameLineWidth = 2f


