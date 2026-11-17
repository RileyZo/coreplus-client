package com.github.riley.coreplus.ui.schedule.table

import kotlin.math.ceil
import kotlin.math.max

/**
 * 课程块里的文本排版工具。
 *
 * 课表的一列只有两个全角字符宽，交给 Compose 自动换行会在任意位置断开；
 * 而按「字符数」硬切（早期实现是 `chunked(2)`）照样会踩坑：
 * `形势与政策（五）` 被切成 `策（` / `五）`，括号被劈成两半，非常难看。
 *
 * [splitCourseName] 改为按**显示宽度**分行，并保证下面这些「整体」不被拆开：
 * 1. 括号组 `(…)` 是一个原子片段，永远同行出现 → `形势 / 与政 / 策 / (五)`；
 * 2. 连续的英文字母、数字是一个原子片段 → `Java` 不会被切成 `Ja` / `va`；
 * 3. 避头标点（`,` `。` `）` 之类）不允许出现在行首，一律并入前一个片段；
 * 4. 半角字符按 0.5 个全角宽度计，因此 `C++` 这类短英文能和大字挤进同一行。
 */

/** 半角（ASCII）字符相对全角字符的宽度。 */
private const val HALF_WIDTH = 0.5f

/** 一行能容纳的全角字符数，与课表列宽一致。 */
private const val NAME_LINE_WIDTH = 2f

/** 宽度累加是浮点运算，比较时留一点容差，避免 `1.5 + 0.5 > 2` 被误判。 */
private const val WIDTH_EPSILON = 0.001f

/**
 * 不允许出现在行首的标点（中文排版里的「避头」规则）。
 *
 * 全角标点已由 [processHalfWidth] 转成半角，这里两种写法都列出来以防漏。
 * 注意不含 `(`：开括号走「括号组」逻辑。
 */
private const val LINE_START_FORBIDDEN = ".,;:!?%~、。〕】》”’)"

/**
 * 课程名分行：转半角后按显示宽度贪心装箱，每行不超过 [lineWidth] 个全角字符。
 *
 * 宽度按「宁可留白也不溢出」估算（半角记 0.5，实际字体里括号更窄），
 * 因此排出来的行永远不会被 [androidx.compose.ui.text.style.TextOverflow.Clip] 裁掉。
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
 * 避头标点并入前一片；空白直接丢弃（本身就是天然断点）。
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
                    // 括号没配上：把剩下的整体当作一片，至少不让开括号孤零零留在行尾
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

/**
 * 单个片段本身超过行宽时（长英文单词、超长括号组）按字符均分，
 * 保证每片都不超过 [lineWidth]，否则装箱会直接溢出被裁。
 */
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

/** ASCII 可见字符算半角；括号在多数中文字体里更窄，按 0.5 估是偏安全的上界。 */
private fun isHalfWidthChar(c: Char): Boolean = c.code in 0x21..0x7E

private fun isLatin(c: Char): Boolean =
    c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9'

/**
 * 全角转半角：`（五）` → `(五)`。
 *
 * 半角括号比全角窄一半，`形势与政策(五)` 从 9 格缩到 8 格，
 * 少一行、也少了全角括号在竖排里那种松垮的感觉。
 */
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
