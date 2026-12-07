package com.github.riley.coreplus.ui.schedule.table

import com.github.riley.coreplus.domain.schedule.CourseBlock

/**
 * 课程块标签的**派生**与**取舍**规则。
 *
 * 派生（[blockTags]）与取舍（[selectVisibleTags]）刻意分成两步：
 * 前者只看数据、可以在任何地方调用并单测；后者只看已经量好的高度，同样是纯函数。
 * 真正的文字测量留在 [CourseBlockCell] 里，因为只有拿到块的实际宽度才知道要缩到多小。
 */

/** 「错峰下课」标签的丢弃顺序：最后才丢。 */
private const val DROP_STAGGERED = 2

/** 教师标签的丢弃顺序。 */
private const val DROP_TEACHER = 1

/** 分组标签的丢弃顺序：最先丢，与重构前「放不下就不画分组」的行为一致。 */
private const val DROP_GROUP = 0

/**
 * 由课程块派生出要显示的标签，**按显示顺序**返回：错峰下课 → 教师 → 分组。
 *
 * 空白字段不产出标签（不占位、也不留空行），与重构前的 `takeIf { it.isNotBlank() }` 一致。
 * 错峰标签只看 [CourseBlock.staggeredDismissal]——那是领域层按单条课程记录算好的结论，
 * 这里不再重复判断楼栋与大节。
 *
 * @param staggeredLabel 「错峰下课」的文案，由调用方从资源里取出后传入，
 *   好让本函数保持纯函数、可直接单测
 */
internal fun blockTags(block: CourseBlock, staggeredLabel: String): List<BlockTag> = buildList {
    if (block.staggeredDismissal) {
        add(
            BlockTag(
                kind = BlockTag.Kind.STAGGERED_DISMISSAL,
                text = staggeredLabel,
                emphasis = BlockTag.Emphasis.ALERT,
                dropOrder = DROP_STAGGERED,
            ),
        )
    }
    block.course.teacher.takeIf { it.isNotBlank() }?.let { teacher ->
        add(
            BlockTag(
                kind = BlockTag.Kind.TEACHER,
                text = processHalfWidth(teacher),
                emphasis = BlockTag.Emphasis.MUTED,
                dropOrder = DROP_TEACHER,
            ),
        )
    }
    block.course.group.takeIf { it.isNotBlank() }?.let { group ->
        add(
            BlockTag(
                kind = BlockTag.Kind.GROUP,
                text = processHalfWidth(group),
                emphasis = BlockTag.Emphasis.MUTED,
                dropOrder = DROP_GROUP,
            ),
        )
    }
}

/**
 * 在剩余高度里尽量多留标签：装不下时按 [BlockTag.dropOrder] 从小到大依次丢弃。
 *
 * 这是重构前那段「量一次带分组的高度、放不下就整行让位」的推广版——从二元判断变成 N 元，
 * 并且**只在这里判断一次**：重构前顶部高度与「是否画分组」分两处各算一遍，
 * 一旦口径走样就会出现「算高度时保留了分组、渲染时又丢掉」，让贴底的教室白缩一档。
 *
 * 纯函数：高度已经随 [ResolvedTag.heightPx] 带进来，不依赖 Compose，可直接单测。
 *
 * @param tags 全部候选标签，按显示顺序
 * @param nameHeightPx 课程名各行（含行间距）占用的高度
 * @param reservedBottomPx 贴底教室在**最坏情况**下需要预留的高度，见 `minLocationHeight`
 * @param lineGapPx 行间距
 * @param availablePx 块内可用总高度
 * @return 保留下来的标签，维持 [tags] 里的显示顺序
 */
internal fun selectVisibleTags(
    tags: List<ResolvedTag>,
    nameHeightPx: Int,
    reservedBottomPx: Int,
    lineGapPx: Int,
    availablePx: Int,
): List<ResolvedTag> {
    var kept = tags
    while (kept.isNotEmpty()) {
        val fits = topContentHeight(nameHeightPx, kept, lineGapPx) + reservedBottomPx <= availablePx
        if (fits) {
            return kept
        }
        // 丢掉当前最不重要的一条（dropOrder 最小），再重新判断
        val victim = kept.indices.minByOrNull { kept[it].dropOrder } ?: break
        kept = kept.filterIndexed { index, _ -> index != victim }
    }
    return kept
}

/**
 * 顶部（课程名 + 保留下来的标签）占用的高度。
 *
 * 第一行不加行间距，之后每行前面都加一次 [lineGapPx]——课程名可能一行都没有
 * （理论上不会，但传空列表时不该凭空多出一个间距）。
 */
internal fun topContentHeight(
    nameHeightPx: Int,
    tags: List<ResolvedTag>,
    lineGapPx: Int,
): Int {
    var used = nameHeightPx
    for (tag in tags) {
        if (used > 0) used += lineGapPx
        used += tag.heightPx
    }
    return used
}
