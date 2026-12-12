package com.github.riley.coreplus.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * 课表图片背景的**分层 alpha 策略**，表格 / 列表共用这一份常量。
 *
 * ## 为什么用 CompositionLocal 而不是逐层传参
 *
 * 需要调 alpha 的元素分散在 5+ 个私有 Composable 里（空格卡、休息条、课程块、
 * 时间轴、表头、日期条），逐层加 `hasImageBackground: Boolean` 会污染一串签名。
 * [LocalImageBackgroundActive] 由 `ScheduleScreen` 在背景图可见时置 true，
 * 各卡片自己读它选 alpha，中间层完全不用感知这个功能的存在。
 *
 * ## 分层原则：信息密度越高越不透明，留白越多越透明
 *
 * 图片主要从空格和缝隙里透出来，课程块只隐约透底：
 *
 * | 层 | 纯色模式（现状） | 图片模式 | 理由 |
 * |---|---|---|---|
 * | 全局纱罩 | — | [veilAlpha]（随浓度滑条变） | 压制花图对比度；深色主题下自动变暗色纱罩 |
 * | 空格占位卡 | 各布局原值 | [EmptySlotImageAlpha] | 面积最大、无文字，是透出图片的主窗口 |
 * | 休息条 | 0.7 | [BreakImageAlpha] | 有文字但字少，中等透明 |
 * | 课程块背景 | 1.0 | [CourseBlockImageAlpha] | 文字对比度是底线，只轻微透底（前景色不动） |
 * | 时间轴 / 表头 / 日期条 | 无背景 | [ScrimAlpha] 的 surface 窄条 | 文字直接压在图片上会不可读 |
 *
 * 全局纱罩 + 元素 alpha 两级配合：纱罩保证任何图片都不会「太闹」，
 * 元素 alpha 决定结构的透视层次。**浓度滑条只调纱罩**，元素 alpha 固定——
 * 图片再鲜艳也不会把课表文字调糊。
 *
 * 纯色模式下所有取值走各文件原有的常量，本文件不参与，保证零回归。
 */
val LocalImageBackgroundActive = staticCompositionLocalOf { false }

/** 图片模式下空格占位卡的底色浓度：面积最大、无文字，最透。 */
const val EmptySlotImageAlpha = 0.22f

/** 图片模式下休息条的底色浓度：有文字但字少，中等透明。 */
const val BreakImageAlpha = 0.45f

/** 图片模式下课程块背景的浓度：CourseColor 是手工校验过的成对配色，只轻微透底，前景色不动。 */
const val CourseBlockImageAlpha = 0.85f

/** 时间轴 / 表头 / 日期条垫底窄条的 surface 浓度：保证小字在图片上仍可读。 */
const val ScrimAlpha = 0.55f

/**
 * 图片上方全局纱罩的透明度。
 *
 * `0.45 × (1 − density)`：默认浓度 0.6 → 纱罩 0.18；拉到 100% 图片最鲜艳（无纱罩），
 * 拉到 0% 图片最淡。纱罩颜色取 `colorScheme.surface`，深色主题下自动变暗色。
 */
fun veilAlpha(density: Float): Float = 0.45f * (1f - density.coerceIn(0f, 1f))

/**
 * 时间轴 / 表头 / 日期条的垫底窄条：图片模式下垫一层半透明 surface，纯色模式下原样返回。
 *
 * 这些元素原本没有背景（文字直接画在 surface 上），图片模式下不垫底就不可读。
 * 做成 [Modifier] 扩展而不是包一层 Box，调用方只需在现有 modifier 链上插一环，
 * 纯色模式下返回 `this`，布局与绘制与现状完全一致。
 */
@Composable
fun Modifier.scheduleBackgroundScrim(): Modifier {
    if (!LocalImageBackgroundActive.current) return this
    return this
        .clip(RoundedCornerShape(ScrimCorner))
        .background(MaterialTheme.colorScheme.surface.copy(alpha = ScrimAlpha))
}

/** 垫底窄条的圆角，与课表卡片的视觉语言一致。 */
private val ScrimCorner = 8.dp