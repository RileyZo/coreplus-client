package com.github.riley.coreplus.ui.schedule.table

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign

/**
 * 课程块里的一行标签（技术设计文档 §6.7）。
 *
 * 标签分两组，摆放与让位规则各自独立：
 *
 * | 组 | 成员 | 摆放 |
 * |---|---|---|
 * | [Group.INFO] | 任课教师、分组 | 紧靠课程名下方 |
 * | [Group.ACTION] | 错峰下课提醒、上课地点（楼栋 / 房间两行） | 紧靠块底 |
 *
 * 上课地点**不再是布局里的特例**：它被拆成 [Kind.LOCATION_BUILDING] 与
 * [Kind.LOCATION_ROOM] 两条普通标签放进行动组，于是「地点必须分两行」
 * 由数据模型本身保证（而不是靠一段专用的贴底代码），行动组也就和
 * 信息组共用同一套「组级缩放 + 居中」规则。
 *
 * 布局代码只认「课程名行 + 两个标签组」这些槽位，新增一种标签只需要在
 * [blockTags] 里加一个分支，不必再动 [CourseBlockCell]。
 *
 * @property kind 标签种类，用作稳定标识与测试断言的依据
 * @property group 所属标签组，决定贴顶还是贴底、以及让位时的先后
 * @property text 显示文本，已完成半角化
 * @property emphasis 视觉强调级别，决定用哪一套 [TextStyle]
 * @property dropOrder **组内**丢弃顺序：数值越小越先被丢弃。
 *   与显示顺序解耦——「错峰下课」显示在行动组最上面，却是行动组里最先让位的。
 *   **数值相同表示同生共死**：地点两行共用一个值，被丢时一起消失，
 *   避免出现「只剩楼栋、没有房间」这种读不出位置信息的残行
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
     * 标签组。
     *
     * 组是缩放与对齐的基本单位：组内所有标签共用一个倍率，
     * 因此窄标签会被组内最宽的那条「连坐」缩小，换来整组左右边缘对齐。
     */
    internal enum class Group {
        /** 行动组：用户据此决定「去哪、几点走」，贴底。 */
        ACTION,

        /** 信息组：补充说明，贴顶跟在课程名之后。 */
        INFO,
    }

    /** 标签的视觉强调级别。 */
    internal enum class Emphasis {
        /** 与课程名同字号、全浓度，用于地点两行——它是行动信息，不该被淡化。 */
        NORMAL,

        /** 小字号 + 淡化，用于教师与分组。 */
        MUTED,

        /** 提醒色，用于需要用户留意的标签。 */
        ALERT,
    }
}

/**
 * 单条标签测量完成后的渲染信息。
 *
 * 与 [BlockTag] 分开是因为这里的内容依赖块的实际宽高（`BoxWithConstraints` 里才算得出）：
 * 缩放倍率、样式、行高都已经定好，渲染时直接用，不再回头测量。
 * 对齐方式不在这里——它是**组级**判定，见 [ResolvedTagGroup.align]。
 *
 * @property text 单行文本
 * @property style 已按组倍率缩放过的样式
 * @property dropOrder 透传自 [BlockTag.dropOrder]，供 [selectVisibleContent] 决定组内丢弃顺序
 * @property heightPx 缩放后实测的一行高度，各级高度累加都靠它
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
 * @property align 整组共用的水平对齐：放得下 → 靠左，被缩小 → 居中
 *   （一次判定而不是逐条判定，整组的左右边缘才会对齐成一条线）
 */
internal data class ResolvedTagGroup(
    val tags: List<ResolvedTag>,
    val align: TextAlign,
) {
    /** 空组直接短路，省掉一次行间距与一段 Column 渲染。 */
    internal val isEmpty: Boolean get() = tags.isEmpty()
}

/**
 * 纵向空间不足时，[selectVisibleContent] 的分级让位结果。
 *
 * 课程名不算标签，因此不进入丢弃链，而是按**行数**收敛：
 * 宁可让「高等数学」变成「高等…」，也不让块里认不出这是哪门课。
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