package com.github.riley.coreplus.ui.schedule.table

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign

/**
 * 课程块里的一行标签。
 *
 * 标签分两组，摆放与让位规则各自独立：
 *
 * | 组 | 成员 | 摆放 |
 * |---|---|---|
 * | [Group.INFO] | 任课教师、分组 | 紧靠课程名下方 |
 * | [Group.ACTION] | 错峰下课提醒、上课地点（楼栋 / 房间两行） | 紧靠块底 |
 *
 * 地点由 [Kind.LOCATION_BUILDING] 与 [Kind.LOCATION_ROOM] 两条标签表示，恒为两行，
 * 与信息组共用同一套「组级缩放 + 居中」规则；布局只认「课程名行 + 两个标签组」这些槽位。
 *
 * @property kind 标签种类；标签项以此而非下标作为稳定标识
 * @property group 所属标签组，决定贴顶还是贴底、以及让位时的先后
 * @property text 显示文本，已完成半角化
 * @property emphasis 视觉强调级别，决定用哪一套 [TextStyle]
 * @property dropOrder **组内**丢弃顺序：数值越小越先被丢弃，与显示顺序解耦；
 *   数值相同表示一起被丢弃（地点两行共用一个值）
 */
internal data class BlockTag(
    val kind: Kind,
    val group: Group,
    val text: String,
    val emphasis: Emphasis,
    val dropOrder: Int,
) {
    /** 标签种类。 */
    internal enum class Kind {
        /** 错峰下课（提醒色）。 */
        STAGGERED_DISMISSAL,

        /** 任课教师。 */
        TEACHER,

        /** 分组 / 子标题。 */
        GROUP,

        /** 上课地点的楼栋行。 */
        LOCATION_BUILDING,

        /** 上课地点的房间行；地点拆不出第二段时不产出。 */
        LOCATION_ROOM,
    }

    /**
     * 标签组，缩放与对齐的基本单位：组内所有标签共用一个倍率（由最宽的一条定），
     * 整组左右边缘对齐。
     */
    internal enum class Group {
        /** 行动组（错峰下课、地点），贴底。 */
        ACTION,

        /** 信息组（教师、分组），贴顶跟在课程名之后。 */
        INFO,
    }

    /** 标签的视觉强调级别。 */
    internal enum class Emphasis {
        /** 与课程名同字号、全浓度；用于地点两行。 */
        NORMAL,

        /** 小字号 + 淡化，用于教师与分组。 */
        MUTED,

        /** 提醒色，用于需要用户留意的标签。 */
        ALERT,
    }
}

/**
 * 单条标签测量完成后的渲染信息：倍率、样式、行高已定，渲染时不再回头测量。
 * 对齐是组级判定，见 [ResolvedTagGroup.align]。
 *
 * @property text 单行文本
 * @property style 已按组倍率缩放过的样式
 * @property dropOrder 透传自 [BlockTag.dropOrder]，供 [selectVisibleContent] 决定组内丢弃顺序
 * @property heightPx 缩放后实测的一行高度（像素）
 */
internal data class ResolvedTag(
    val text: String,
    val style: TextStyle,
    val dropOrder: Int,
    val heightPx: Int,
)

/**
 * 一个标签组测量完成后的渲染信息。
 *
 * @property tags 组内保留的标签，按显示顺序
 * @property align 整组共用的水平对齐：放得下 → 靠左，被缩小 → 居中（一次判定作用于整组）
 */
internal data class ResolvedTagGroup(
    val tags: List<ResolvedTag>,
    val align: TextAlign,
)

/**
 * 纵向空间不足时 [selectVisibleContent] 的分级让位结果。
 * 课程名不算标签，不进入丢弃链，只按行数收敛，最少保留 1 行。
 *
 * @property nameLineCount 保留的课程名行数，至少为 1；小于总行数时末行加省略号
 * @property info 保留下来的信息组标签，维持显示顺序
 * @property action 保留下来的行动组标签，维持显示顺序
 */
internal data class VisibleContent(
    val nameLineCount: Int,
    val info: List<ResolvedTag>,
    val action: List<ResolvedTag>,
)