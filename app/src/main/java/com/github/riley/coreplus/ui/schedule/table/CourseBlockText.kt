package com.github.riley.coreplus.ui.schedule.table

import kotlin.math.ceil
import kotlin.math.max

/**
 * 课程块里的文本排版工具。
 *
 * 课表的一列只有两个全角字符宽。[splitCourseName] 按**显示宽度**分行，
 * 下列「整体」不被拆开：
 * 1. 括号组 `(…)` 是一个原子片段，永远同行出现 → `形势 / 与政 / 策 / (五)`；
 * 2. 连续的英文字母、数字是一个原子片段 → `Java` 不会被切成 `Ja` / `va`；
 * 3. 避头标点（`,` `。` `）` 之类）不允许出现在行首，一律并入前一个片段；
 * 4. 半角字符按 0.5 个全角宽度计。
 */

/** 半角（ASCII）字符相对全角字符的宽度。 */
private const val HALF_WIDTH = 0.5f

/** 一行能容纳的全角字符数，与课表列宽一致。 */
private const val NAME_LINE_WIDTH = 2f

/** 宽度累加时的浮点比较容差。 */
private const val WIDTH_EPSILON = 0.001f

/**
 * 不允许出现在行首的标点（避头规则），全角与半角两种写法都列出。
 * 不含 `(`，开括号走括号组逻辑。
 */
private const val LINE_START_FORBIDDEN = ".,;:!?%~、。〕】》”’)"

/**
 * 课程名分行：转半角后按显示宽度贪心装箱，每行不超过 [lineWidth] 个全角字符。
 * 宽度按半角 0.5 / 全角 1 估算，结果行不会被 [androidx.compose.ui.text.style.TextOverflow.Clip] 裁掉。
 */
internal fun splitCourseName(name: String, lineWidth: Float = NAME_LINE_WIDTH): List<String> {
    val lines = mutableListOf<String>()
    val line = StringBuilder()
    var width = 0f

    for (group in atomicGroups(processHalfWidth(name))) {
        for (piece in splitOversized(group, lineWidth)) {
            val pieceWidth = displayWidth(piece)
            if (width > 0f && (width + pieceWidth) > (lineWidth + WIDTH_EPSILON)) {
                lines += line.toString()
                line.setLength(0)
                width = 0f
            }
            line.append(piece)
            width += pieceWidth
        }
    }
    if (line.isNotEmpty()) lines += line.toString()

    return lines.filter { it.isNotBlank() }
}

/**
 * 把文本切成「不可再分」的片段：括号组、英数串各成一片，单个汉字各成一片，
 * 避头标点并入前一片；空白直接丢弃。
 */
private fun atomicGroups(text: String): List<String> {
    val groups = mutableListOf<String>()
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            c.isWhitespace() -> i++

            c == '(' -> {
                val close = text.indexOf(')', startIndex = i + 1)
                when {
                    close > 0 -> {
                        groups += text.substring(i, close + 1)
                        i = close + 1
                    }
                    // 括号未闭合：剩余部分整体作为一片
                    else -> {
                        groups += text.substring(i)
                        i = text.length
                    }
                }
            }

            isLatin(c) -> {
                var end = i
                while (end < text.length && isLatin(text[end])) end++
                groups += text.substring(i, end)
                i = end
            }

            c in LINE_START_FORBIDDEN -> {
                if (groups.isNotEmpty()) {
                    groups[groups.lastIndex] = groups.last() + c
                } else {
                    groups += c.toString()
                }
                i++
            }

            else -> {
                groups += c.toString()
                i++
            }
        }
    }
    return groups
}

/** 单个片段本身超过行宽时按字符均分，保证每片不超过 [lineWidth]。 */
private fun splitOversized(group: String, lineWidth: Float): List<String> {
    val width = displayWidth(group)
    if (width <= lineWidth + WIDTH_EPSILON || group.length < 2) return listOf(group)

    val parts = ceil(width / lineWidth).toInt().coerceAtLeast(1)
    val chunkSize = max(1, ceil(group.length / parts.toDouble()).toInt())
    return group.chunked(chunkSize)
}

/** 显示宽度：半角记 [HALF_WIDTH]，全角记 1，空白不占位。 */
private fun displayWidth(text: String): Float {
    var width = 0f
    text.forEach { c ->
        if (!c.isWhitespace()) width += if (isHalfWidthChar(c)) HALF_WIDTH else 1f
    }
    return width
}

/** ASCII 可见字符（0x21..0x7E）算半角。 */
private fun isHalfWidthChar(c: Char): Boolean = c.code in 0x21..0x7E

private fun isLatin(c: Char): Boolean =
    c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9'

/** 全角转半角：`（五）` → `(五)`，`U+3000` → 普通空格。 */
internal fun processHalfWidth(text: String): String = buildString {
    text.forEach { c ->
        append(
            when (c) {
                ' ' -> ' '
                in '\uFF01'..'\uFF5E' -> (c.code - '\uFF00'.code + '\u0020'.code).toChar()
                '\u3000' -> ' '
                else -> c
            },
        )
    }
}
