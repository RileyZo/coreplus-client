package com.github.riley.coreplus.ui.schedule

import com.github.riley.coreplus.domain.schedule.RulerSection

/**
 * 表格与列表**共用**的纵向行几何（技术设计文档 §6.1 / §6.2）。
 *
 * 两种布局其实是同一套骨架：「固定行高的小节轴 + 跨行的课程块 + 插在行间的休息条」，
 * 区别只在表体是一列还是七列。因此休息条的位置、每行的 y 偏移、跨行块的高度
 * 都只允许有一份实现——各写一遍的话，改午休位置时很容易只改到一种布局，
 * 让表格与列表长出两套对齐口径。
 *
 * 全部是纯函数，单位一律为**像素**：dp → px 的换算留在调用方（`Layout` 的测量块里），
 * 这样本文件不依赖 Compose，也方便直接单测。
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
 * 按小节内容判定而不是按列表下标，因此作息表增减大节都不会把休息条挪到别处；
 * 作息表里没有对应小节时就不产出这一条（宁可不画，也不画到错误的行之间）。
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
 * 每个小节在纵轴上的起始位置：它前面每一条休息条的高度都已累加进去。
 *
 * 时间轴与表体**必须共用这一份**结果，否则编号与卡片会逐行错开。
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
 * 两端都含但只数 `startRow until endRow`：休息条挂在行**之后**，所以最后一行后面的
 * 那条不属于本块的高度。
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
