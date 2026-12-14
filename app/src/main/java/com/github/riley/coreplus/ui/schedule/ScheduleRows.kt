package com.github.riley.coreplus.ui.schedule

import com.github.riley.coreplus.domain.schedule.RulerSection

/**
 * 表格与列表共用的纵向行几何：休息条位置、每行 y 偏移、跨行块高度只允许一份实现。
 *
 * 全部为纯函数，单位一律为像素（px）；dp → px 的换算由调用方负责。
 */

/**
 * 一条休息提示。
 *
 * @property index 插在**哪个小节之后**（小节在下标列表中的位置，不是小节编号）
 * @property label 显示文本，如 `午休`
 */
internal data class BreakItem(
    val index: Int,
    val label: String,
)

/**
 * 固定的午休与晚休位置：午休在第 2 大节末小节之后，晚休在第 4 大节末小节之后。
 *
 * 按小节内容判定；作息表里没有对应小节时不产出该条。
 */
internal fun fixedBreaks(sections: List<RulerSection>): List<BreakItem> = buildList {
    sections.forEachIndexed { index, section ->
        if (section.bigSectionIndex == 2 && section.sectionIndex == 2) {
            add(BreakItem(index, "午休"))
        }
        if (section.bigSectionIndex == 4 && section.sectionIndex == 2) {
            add(BreakItem(index, "晚休"))
        }
    }
}

/** 休息条所跟随的那些小节下标。 */
internal fun breakIndicesOf(breaks: List<BreakItem>): Set<Int> = breaks.map { it.index }.toSet()

/**
 * 每个小节在纵轴上的起始位置：已累加其前面每条休息条的高度。
 *
 * 时间轴与表体必须共用同一份结果。
 */
internal fun sectionYsPx(
    sectionCount: Int,
    breakIndices: Set<Int>,
    rowHeightPx: Int,
    breakHeightPx: Int,
): IntArray {
    val ys = IntArray(sectionCount)
    var y = 0
    for (index in 0 until sectionCount) {
        ys[index] = y
        y += rowHeightPx
        if (index in breakIndices) y += breakHeightPx
    }
    return ys
}

/** 整段内容的总高度（所有小节 + 所有休息条）。 */
internal fun contentHeightPx(
    sectionCount: Int,
    breakIndices: Set<Int>,
    rowHeightPx: Int,
    breakHeightPx: Int,
): Int = sectionCount * rowHeightPx + breakIndices.size * breakHeightPx

/** 第 [afterIndex] 行**正下方**那条休息条的 y。 */
internal fun breakYPx(sectionYs: IntArray, afterIndex: Int, rowHeightPx: Int): Int =
    sectionYs.getOrElse(afterIndex) { 0 } + rowHeightPx

/**
 * 第 [startRow] 行到第 [endRow] 行（两端都含）之间夹着几条休息条。
 *
 * 统计区间为 `[startRow, endRow)`：不计最后一行之后的休息条。
 */
internal fun breaksInside(startRow: Int, endRow: Int, breakIndices: Set<Int>): Int =
    (startRow until endRow).count { it in breakIndices }

/** 跨行块的高度：覆盖的行数 × 行高 + 中间夹着的休息条高度。 */
internal fun spanHeightPx(
    startRow: Int,
    endRow: Int,
    breakIndices: Set<Int>,
    rowHeightPx: Int,
    breakHeightPx: Int,
): Int = (endRow - startRow + 1) * rowHeightPx +
    breaksInside(startRow, endRow, breakIndices) * breakHeightPx
