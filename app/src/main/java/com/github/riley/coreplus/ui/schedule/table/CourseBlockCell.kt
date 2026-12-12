package com.github.riley.coreplus.ui.schedule.table

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.schedule.CourseBlock
import com.github.riley.coreplus.ui.schedule.CourseBlockImageAlpha
import com.github.riley.coreplus.ui.schedule.LocalImageBackgroundActive
import com.github.riley.coreplus.ui.theme.alertColor
import com.github.riley.coreplus.ui.theme.courseColor

/**
 * 表格里的一个课程块。
 *
 * 块内分成三个槽位（技术设计文档 §6.2 / §6.7）：
 *
 * | 槽位 | 内容 | 宽度自适应 | 纵向空间不足时 |
 * |---|---|---|---|
 * | 课程名 | 按块宽折行的多行，加粗靠顶 | 折行（[splitCourseName]） | **逐行省略**，末行加省略号，不低于 1 行 |
 * | 信息组 | 教师 / 分组，紧跟课程名 | 整组共用一个倍率，缩了则居中 | **最先让位**，组内分组 → 教师 |
 * | 行动组 | 错峰 / 楼栋 / 房间，贴底 | 同上 | 信息组让完、课程名只剩一行之后才让位 |
 *
 * 标签由 [blockTagGroups] 统一派生，布局代码只认「课程名行 + 两个标签组」，
 * 因此再加一种标签不需要改本文件。显示逻辑：
 * 1. 课程名称：按**当前块宽**自适应分行，垂直靠顶；列变宽（例如关掉「显示周末」）时
 *    一行会多装几个字，括号组、英文单词等整体不会被劈成两半，详见 [splitCourseName]
 * 2. 标签组：**不允许换行**；以组内最宽的一条为准整组缩放（[groupWidthScale]），
 *    放得下时原尺寸靠左，放不下时整组缩小并居中。窄标签会被最宽的「连坐」缩小，
 *    换来整组左右边缘对齐
 * 3. 符号处理：全角转半角（[processHalfWidth]），括号只占半格，断行更紧凑
 *
 * 上课地点不再是一段专用的贴底代码，而是行动组里的两条普通标签（楼栋 / 房间），
 * 因此「地点恒为两行」「两行共用一个倍率」「两行同生共死」都由标签模型自身保证。
 *
 * 纵向空间不足时由 [selectVisibleContent] 分级让位：信息组 → 课程名省略 → 行动组，
 * 每级都让到底才轮到下一级；全部让完仍放不下就裁切兜底。
 * 被丢掉的信息仍可在课程详情弹窗里看到。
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
    val groups = remember(block, staggeredLabel) { blockTagGroups(block, staggeredLabel) }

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
    // NORMAL 标签：地点两行，与课程名同字号、全浓度——它是行动信息，不该被淡化。
    // 行高贴着字号（Compose 默认已不含字体上下留白），缩放后才能真的「紧靠」块底
    val locationTagStyle = baseStyle.copy(
        color = color.content,
        lineHeight = baseStyle.fontSize * LocationLineHeightRatio,
    )
    val tagStyles = remember(mutedTagStyle, alertTagStyle, locationTagStyle) {
        mapOf(
            BlockTag.Emphasis.NORMAL to locationTagStyle,
            BlockTag.Emphasis.MUTED to mutedTagStyle,
            BlockTag.Emphasis.ALERT to alertTagStyle,
        )
    }

    // 图片模式下只轻微透底：CourseColor 是手工校验过的成对配色，
    // 文字对比度是底线，前景色不动；纯色模式保持不透明（零回归）
    val backgroundAlpha = if (LocalImageBackgroundActive.current) CourseBlockImageAlpha else 1f
    Box(
        modifier = modifier
            .padding(CellPadding)
            .clip(RoundedCornerShape(CellCorner))
            .background(color.background.copy(alpha = backgroundAlpha))
            .clickable(
                onClickLabel = detailLabel,
                onClick = onClick,
            )
            .padding(CellInnerPadding),
    ) {
        CourseBlockContent(
            name = block.course.name,
            groups = groups,
            tagStyles = tagStyles,
            nameStyle = nameStyle,
        )
    }
}

/**
 * 课程块内容：顶部排课程名与信息组，行动组贴底。
 *
 * 用 [BoxWithConstraints] 拿到「边距内」的可用宽高（外层的 [CellPadding] 与
 * [CellInnerPadding] 已被扣掉），再据此算出：
 * - 课程名每行能放几个全角字（[nameLineWidth]）：列变宽时一行装更多字，
 *   关掉「显示周末」后不会仍然死板地两字一行；
 * - 两个标签组各自的缩放倍率与对齐（[resolveTagGroup]）：只依赖宽度；
 * - 保留几行课程名、哪些标签（[selectVisibleContent]）：只依赖高度，
 *   于是「先测量、后取舍」的次序是单向的，不会互相回头改口径；
 * - 课程名被省略时的末行文本（[ellipsizeName]）。
 */
@Composable
private fun CourseBlockContent(
    name: String,
    groups: BlockTagGroups,
    tagStyles: Map<BlockTag.Emphasis, TextStyle>,
    nameStyle: TextStyle,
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
        // 逐行记高度而不是只记总高：取舍要按「保留前几行」累计
        val nameLineHeightsPx = remember(nameLines, nameStyle, textMeasurer) {
            nameLines.map { textMeasurer.measure(it, nameStyle, maxLines = 1).size.height }
        }

        // 标签组：先按块宽定整组倍率与对齐（只依赖宽度），量出各行高度后才能参与纵向取舍
        val infoGroup = remember(groups.info, tagStyles, contentWidthPx, textMeasurer) {
            resolveTagGroup(textMeasurer, groups.info, tagStyles, contentWidthPx.toFloat(), MinInfoScale)
        }
        val actionGroup = remember(groups.action, tagStyles, contentWidthPx, textMeasurer) {
            resolveTagGroup(textMeasurer, groups.action, tagStyles, contentWidthPx.toFloat(), MinActionScale)
        }

        // 分级让位：信息组 → 课程名逐行省略 → 行动组；课程名至少留一行，其余靠裁切兜底
        val visible = remember(
            nameLineHeightsPx,
            infoGroup,
            actionGroup,
            lineGapPx,
            contentHeightPx,
        ) {
            selectVisibleContent(
                nameLineHeightsPx = nameLineHeightsPx,
                info = infoGroup.tags,
                action = actionGroup.tags,
                lineGapPx = lineGapPx,
                availablePx = contentHeightPx,
            )
        }

        val displayNameLines = remember(
            nameLines,
            visible.nameLineCount,
            nameStyle,
            contentWidthPx,
            textMeasurer,
        ) {
            ellipsizeName(nameLines, visible.nameLineCount, textMeasurer, nameStyle, contentWidthPx)
        }

        Column(modifier = Modifier.fillMaxSize()) {
            displayNameLines.forEachIndexed { index, line ->
                BlockText(text = line, style = nameStyle, topGap = index > 0)
            }
            // 信息组紧跟课程名
            visible.info.forEachIndexed { index, tag ->
                BlockText(
                    text = tag.text,
                    style = tag.style,
                    align = infoGroup.align,
                    topGap = (index > 0) || displayNameLines.isNotEmpty(),
                )
            }

            // 行动组贴底：剩余高度全部吃在这里
            Spacer(modifier = Modifier.weight(1f))

            visible.action.forEachIndexed { index, tag ->
                BlockText(
                    text = tag.text,
                    style = tag.style,
                    align = actionGroup.align,
                    topGap = (index > 0) ||
                        displayNameLines.isNotEmpty() ||
                        visible.info.isNotEmpty(),
                )
            }
        }
    }
}

/**
 * 课程名 / 标签一行的通用文本：单行、不换行、行间距固定。
 *
 * [align] 由组级 [alignForScale] 给出：整组未被缩小时靠左，被缩小时居中。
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
 * 把一个标签组按当前块宽解析成可直接渲染的 [ResolvedTagGroup]。
 *
 * 组内每条标签的**基准样式可以不同**（地点是 labelSmall、其余是 9sp），
 * 但共用同一个缩放倍率，因此整组左右边缘对齐；倍率上限恒为 1（只缩不放）。
 */
private fun resolveTagGroup(
    textMeasurer: TextMeasurer,
    tags: List<BlockTag>,
    tagStyles: Map<BlockTag.Emphasis, TextStyle>,
    availableWidthPx: Float,
    minScale: Float,
): ResolvedTagGroup {
    if (tags.isEmpty()) return ResolvedTagGroup(emptyList(), TextAlign.Start)

    val scale = groupWidthScale(textMeasurer, tags, tagStyles, availableWidthPx)
        .coerceIn(minScale, 1f)
    val resolved = tags.map { tag ->
        val style = tagStyles.getValue(tag.emphasis).scaledBy(scale)
        ResolvedTag(
            text = tag.text,
            style = style,
            dropOrder = tag.dropOrder,
            heightPx = textMeasurer.measure(tag.text, style, maxLines = 1).size.height,
        )
    }
    return ResolvedTagGroup(resolved, alignForScale(scale, 1f))
}

/**
 * 只保留课程名的前 [lineCount] 行；确实被省略时给末行补省略号。
 *
 * 未触发省略（[lineCount] 够装下所有行）时原样返回，维持「不画省略号」的现状。
 */
private fun ellipsizeName(
    nameLines: List<String>,
    lineCount: Int,
    textMeasurer: TextMeasurer,
    style: TextStyle,
    availableWidthPx: Int,
): List<String> {
    if (nameLines.isEmpty()) return emptyList()
    val kept = nameLines.take(lineCount.coerceAtLeast(1))
    if (kept.size == nameLines.size) return kept
    return kept.dropLast(1) + ellipsizeToWidth(kept.last(), textMeasurer, style, availableWidthPx)
}

/**
 * 把一行文本截短到「文本 + …」正好放得进 [availableWidthPx]。
 *
 * 逐字回退而不是按比例截断：CJK 与半角混排时按字符数估宽会偏，实测才准。
 * 一个字符都放不下时只留省略号，至少表示「还有内容」。
 */
private fun ellipsizeToWidth(
    text: String,
    textMeasurer: TextMeasurer,
    style: TextStyle,
    availableWidthPx: Int,
): String {
    var end = text.length
    while (end > 0) {
        val candidate = text.take(end) + Ellipsis
        if (textMeasurer.measure(candidate, style, maxLines = 1).size.width <= availableWidthPx) {
            return candidate
        }
        end--
    }
    return Ellipsis
}

/**
 * 让组内每一行都放得进 [availableWidthPx] 所需的统一倍率，**不做 clamp**。
 *
 * 宽度随倍率线性缩放（前提是 [scaledBy] 把字号与字距一起缩），
 * 所以「每条各自需要的倍率」取最小值即为整组的倍率；
 * 等价于用基准样式量一遍、取最宽的那条来算。放得下时倍率 ≥ 1，由调用方夹到 1，
 * 并额外留 [FitSafetyPx] 的余量。
 *
 * 组内基准样式可能不同（地点 labelSmall、其余 9sp），因此逐条按自己的样式测量，
 * 而不是沿用「同一样式量多行」的写法。
 */
internal fun groupWidthScale(
    textMeasurer: TextMeasurer,
    tags: List<BlockTag>,
    tagStyles: Map<BlockTag.Emphasis, TextStyle>,
    availableWidthPx: Float,
): Float {
    if (tags.isEmpty() || (availableWidthPx <= 0f)) return 1f

    // 留 1px 余量：倍率正好等于「铺满」时，亚像素舍入仍可能多出一个字宽，
    // 而 maxLines = 1 会把溢出的那一整个字丢掉，宁可留一点空白
    val budget = availableWidthPx - FitSafetyPx
    return tags.minOf { tag ->
        val measured = textMeasurer
            .measure(tag.text, tagStyles.getValue(tag.emphasis), maxLines = 1)
            .size
            .width
            .coerceAtLeast(1)
        budget / measured
    }
}

/**
 * 由缩放倍率定水平对齐：已到 [maxScale]（即没被缩小）→ 靠左；还在缩小 → 居中。
 *
 * 居中是因为缩小后文本比块窄，居中比贴着左边留一大块空白更好看；
 * 而没被缩小时靠左，可以让多行文本的左边缘对齐成一条线。
 * 一次判定作用于整组，组内各行才不会左右错开。
 */
internal fun alignForScale(scale: Float, maxScale: Float): TextAlign =
    if (scale >= maxScale - ScaleEpsilon) TextAlign.Start else TextAlign.Center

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

/**
 * 按倍率缩放字号、字距与行高，单位（sp）保持不变。
 *
 * 三个字距相关项必须一起缩：[groupWidthScale] 假设「文本宽度与倍率成正比」，
 * 而 `labelSmall` 自带 0.5sp 字距，只缩字号的话每字宽度只降一点点，
 * 算出来「刚好放得下」的倍率实际仍然超宽——`maxLines = 1` 会把最后一个字
 * 直接折到看不见的第二行，表现为「错峰下课」莫名少了个「课」字。
 */
private fun TextStyle.scaledBy(scale: Float): TextStyle =
    if (scale == 1f) {
        this
    } else {
        copy(
            fontSize = fontSize * scale,
            letterSpacing = if (letterSpacing.isUnspecified) letterSpacing else letterSpacing * scale,
            lineHeight = lineHeight * scale,
        )
    }

/** 块与相邻块之间的外边距，留出网格线的视觉空隙。 */
private val CellPadding = 1.5.dp

/** 圆角半径。 */
private val CellCorner = 4.dp

/** 块内文字与边缘的距离。 */
private val CellInnerPadding = 7.dp

private val LineHeightText = 14.sp

/** 信息组与错峰标签的字号。 */
private val TagFontSize = 9.sp

/** MUTED 标签的淡化程度。 */
private const val TagAlpha = 0.7f

/** 行与行之间的空隙。 */
private val LineGap = 2.dp

/** 地点行高相对字号的比例：贴着字号，两行才显得成组、也才贴得住块底。 */
private const val LocationLineHeightRatio = 1.1f

/** 行动组缩放下限：再小就读不出地点了，宁可裁掉。 */
private const val MinActionScale = 0.5f

/** 信息组缩放下限：同样宁可不画也不画到读不出来。 */
private const val MinInfoScale = 0.6f

/** 判断是否已经顶到缩放上限的容差。 */
private const val ScaleEpsilon = 0.001f

/** 组级缩放预留的像素余量，见 [groupWidthScale]。 */
private const val FitSafetyPx = 1f

/** 量全角宽度的标尺字：CJK 汉字的字宽恒为一个全角。 */
private const val FullWidthRuler = "国"

/** 量不到宽度时的兜底行宽，与旧版「每行 2 字」一致。 */
private const val DefaultNameLineWidth = 2f

/** 课程名被省略时补在末行末尾的符号。 */
private const val Ellipsis = "…"