package com.github.riley.coreplus.ui.schedule.table

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign

/**
 * 课程块里「课程名之下」的一行标签（技术设计文档 §6.7）。
 *
 * 教师、分组最早是 [CourseBlockCell] 的两个独立参数，各自带一套显示条件与丢弃判断；
 * 加入「错峰下课」后改成统一建模：由 [blockTags] 派生出一个**有序列表**，
 * 布局代码只认「课程名行 + 标签列表 + 贴底教室」三个槽位，新增标签不再需要动布局。
 *
 * 教室刻意**不**并入本模型：它是「贴底 + 恒定两行 + 两行共用一个缩放倍率」，
 * 与单行流式标签的排布规则不同，强行统一会把两套算法搅在一起。
 * 两者只共用宽度缩放与对齐判定（见 [widthScaleFor] / [alignForScale]）。
 *
 * @property kind 标签种类，用作稳定标识与测试断言的依据
 * @property text 显示文本，已完成半角化处理
 * @property emphasis 视觉强调级别，决定用哪一套 [TextStyle]
 * @property dropOrder 纵向空间不足时的丢弃顺序：**数值越小越先被丢弃**。
 *   与显示顺序解耦——「错峰下课」显示在最上面，却是最后一个被丢的
 */
internal data class BlockTag(
    val kind: Kind,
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
    }

    /** 标签的视觉强调级别。 */
    internal enum class Emphasis {
        /** 与原有教师 / 分组一致：同字号、同淡化程度。 */
        MUTED,

        /** 提醒色，用于需要用户留意的标签。 */
        ALERT,
    }
}

/**
 * 标签测量完成后的渲染信息。
 *
 * 与 [BlockTag] 分开是因为这里的内容依赖块的实际宽高（`BoxWithConstraints` 里才算得出）：
 * 缩放倍率、对齐方式、行高都已经定好，渲染时直接用，不再回头测量。
 *
 * @property text 单行文本
 * @property style 已按倍率缩放过的样式
 * @property align 宽度充足（未缩放）时靠左，被缩小时居中——与贴底教室两行同一套规则
 * @property dropOrder 透传自 [BlockTag.dropOrder]，供 [selectVisibleTags] 决定丢弃顺序
 * @property heightPx 缩放后实测的一行高度，[selectVisibleTags] 与顶部高度累加都靠它
 */
internal data class ResolvedTag(
    val text: String,
    val style: TextStyle,
    val align: TextAlign,
    val dropOrder: Int,
    val heightPx: Int,
)
