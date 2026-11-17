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
import com.github.riley.coreplus.ui.theme.courseColor

/**
 * 表格里的一个课程块。
 *
 * 技术设计文档 §6.2 要求「课程块显示：课程名称、教师、上课地点」。三者的摆放策略不同：
 * 名称与教师**靠顶**顺序排下，教室**紧靠块底**，中间用可伸缩的空隙撑开。
 *
 * 显示逻辑：
 * 1. 课程名称：按**当前块宽**自适应分行，加粗，垂直靠顶；列变宽（例如关掉「显示
 *    周末」）时一行会多装几个字，括号组、英文单词等整体不会断成两半，
 *    括号组、英文单词等整体不会被劈成两半，详见 [splitCourseName]
 * 2. 教师名称：不允许换行，字号较小，颜色稍浅
 * 3. 分组（如 `分组01`）：有值时单独占一行，紧跟在教师下方，字号与淡化程度与教师一致；
 *    无分组时不占位。它不拼进课程名，既为了同一门课各分组颜色一致，
 *    也为了不让多出来的几个字挤占课程名的分行预算
 * 4. 教室位置：**固定两行**——第一行楼栋、第二行房间，整体贴到块底；
 *    两行共用同一个缩放倍率，倍率由「楼栋行的宽度填满边距内空间」反推得到，
 *    太窄则缩小、太宽则放大，因此永远不会出现第三行或折行；
 *    但放大到与课程名**等大**即封顶，此后块再宽教室也不再放大，两行改为
 *    靠左钉死（未封顶时房间行比楼栋行窄，居中留在中间更好看）
 * 5. 符号处理：全角转半角（[processHalfWidth]），括号只占半格，断行更紧凑
 *
 * 缩放同时受纵向剩余空间约束：块太矮（或课程名太长）时以「放得下两行教室」为准，
 * 保证教室不会盖到上方的课程名。分组行同样计入顶部高度，因此加了分组之后教室会
 * 自动缩小而不是叠上去；若连「缩到最小的两行教室」都顶不下，则**直接不画分组行**
 * ——「在哪上」比「第几组」更要紧，分组仍可在课程详情弹窗里看到。
 */
@Composable
fun CourseBlockCell(
    block: CourseBlock,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val color = courseColor(block.course.name)
    val detailLabel = stringResource(R.string.course_detail_title)

    val baseStyle = MaterialTheme.typography.labelSmall
    val nameStyle = baseStyle.copy(
        fontWeight = FontWeight.SemiBold,
        color = color.content,
        lineHeight = LineHeightText,
    )
    val teacherStyle = baseStyle.copy(
        fontSize = TeacherFontSize,
        color = color.content.copy(alpha = TeacherAlpha),
        lineHeight = LineHeightText,
    )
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
            teacher = block.course.teacher.takeIf { it.isNotBlank() }?.let { processHalfWidth(it) },
            group = block.course.group.takeIf { it.isNotBlank() }?.let { processHalfWidth(it) },
            location = splitLocation(block.course.location),
            nameStyle = nameStyle,
            teacherStyle = teacherStyle,
            locationStyle = locationStyle,
        )
    }
}

/**
 * 课程块内容：顶部排课程名、教师与分组，教室贴底并按可用宽度缩放。
 *
 * 用 [BoxWithConstraints] 拿到「边距内」的可用宽高（外层的 [CellPadding] 与
 * [CellInnerPadding] 已被扣掉），再据此算出：
 * - 课程名每行能放几个全角字（[nameLineWidth]）：列变宽时一行装更多字，
 *   关掉「显示周末」后不会仍然死板地两字一行；
 * - 教室文本的缩放倍率（[locationScaleFor]）：上限是课程名字号，
 *   封顶后两行靠左钉死，块再大也不再放大、不再跑位。
 */
@Composable
private fun CourseBlockContent(
    name: String,
    teacher: String?,
    group: String?,
    location: LocationLines,
    nameStyle: TextStyle,
    teacherStyle: TextStyle,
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

        // 上方（课程名 + 教师 + 分组）吃掉的高度，剩下的才归教室。
        // 分组行是「锦上添花」：窄列 + 长课名时它会把贴底的教室顶出块外，
        // 所以先量一次「带分组」的高度，放不下就整行让位——「在哪上」比「第几组」更要紧，
        // 分组依旧能在详情弹窗里看到。
        val minLocationHeightPx = remember(location, locationStyle, textMeasurer) {
            minLocationHeight(textMeasurer, locationStyle, location)
        }
        val topHeightPx = remember(
            nameLines,
            teacher,
            group,
            nameStyle,
            teacherStyle,
            lineGapPx,
            contentHeightPx,
            minLocationHeightPx,
        ) {
            val withGroup = topContentHeight(
                textMeasurer, nameLines, teacher, group, nameStyle, teacherStyle, lineGapPx,
            )
            if (group == null || withGroup + minLocationHeightPx <= contentHeightPx) {
                withGroup
            } else {
                topContentHeight(
                    textMeasurer, nameLines, teacher, null, nameStyle, teacherStyle, lineGapPx,
                )
            }
        }
        // 与 topHeightPx 同一套取舍：只有顶部高度装得下分组行时才真的画它
        val displayGroup = group.takeIf {
            it != null &&
                topContentHeight(
                    textMeasurer, nameLines, teacher, it, nameStyle, teacherStyle, lineGapPx,
                ) + minLocationHeightPx <= contentHeightPx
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
        val locationAlign = if (locationScale >= maxLocationScale - ScaleEpsilon) {
            TextAlign.Start
        } else {
            TextAlign.Center
        }

        val scaledLocationStyle = locationStyle.scaledBy(locationScale)

        Column(modifier = Modifier.fillMaxSize()) {
            nameLines.forEachIndexed { index, line ->
                BlockText(text = line, style = nameStyle, topGap = index > 0)
            }
            teacher?.let {
                BlockText(text = it, style = teacherStyle, topGap = nameLines.isNotEmpty())
            }
            // 分组紧跟教师
            displayGroup?.let {
                BlockText(
                    text = it,
                    style = teacherStyle,
                    topGap = nameLines.isNotEmpty() || teacher != null,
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

/** 课程名 / 教师一行的通用文本：单行、不换行、行间距固定。 */
@Composable
private fun BlockText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    topGap: Boolean = false,
) {
    Text(
        text = text,
        style = style,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (topGap) LineGap else 0.dp),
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

    val buildingLayout = textMeasurer.measure(location.building, style, maxLines = 1)
    val roomLayout = if (location.room.isEmpty()) {
        null
    } else {
        textMeasurer.measure(location.room, style, maxLines = 1)
    }

    // 两行都必须是单行：以最宽的那行为准填满宽度，另一行随之居中
    val widestPx = buildingLayout.size.width
        .coerceAtLeast(roomLayout?.size?.width ?: 0)
        .coerceAtLeast(1)
    val widthScale = availableWidthPx / widestPx

    val twoLineHeightPx = buildingLayout.size.height + (roomLayout?.size?.height ?: 0)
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
 * 顶部（课程名 + 教师 + 可选分组）占用的像素高度。
 *
 * 传 [group] = null 即为「不画分组行」的预算，两种结果相减就能判断分组行放不放得下。
 */
private fun topContentHeight(
    textMeasurer: TextMeasurer,
    nameLines: List<String>,
    teacher: String?,
    group: String?,
    nameStyle: TextStyle,
    teacherStyle: TextStyle,
    lineGapPx: Int,
): Int {
    var used = 0
    nameLines.forEachIndexed { index, line ->
        used += textMeasurer.measure(line, nameStyle, maxLines = 1).size.height
        if (index < nameLines.lastIndex) used += lineGapPx
    }
    for (extra in listOfNotNull(teacher, group)) {
        if (used > 0) used += lineGapPx
        used += textMeasurer.measure(extra, teacherStyle, maxLines = 1).size.height
    }
    return used
}

/**
 * 贴底教室两行在**最坏情况**（缩到 [MinLocationScale]）下需要的高度。
 *
 * 用它当预留空间，才能保证「决定不画分组行」时教室真的画得下，而不是仍然重叠。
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

/** 教师字号。 */
private val TeacherFontSize = 9.sp

/** 教师文本的淡化程度。 */
private const val TeacherAlpha = 0.7f

/** 行与行之间的空隙。 */
private val LineGap = 2.dp

/** 教室行高相对字号的比例：贴着字号，两行才显得成组。 */
private const val LocationLineHeightRatio = 1.1f

/** 教室缩放下限：再小就读不出来了，宁可裁掉。 */
private const val MinLocationScale = 0.5f

/** 判断教室是否已经顶到缩放上限的容差。 */
private const val ScaleEpsilon = 0.001f

/** 量全角宽度的标尺字：CJK 汉字的字宽恒为一个全角。 */
private const val FullWidthRuler = "国"

/** 量不到宽度时的兜底行宽，与旧版「每行 2 字」一致。 */
private const val DefaultNameLineWidth = 2f


