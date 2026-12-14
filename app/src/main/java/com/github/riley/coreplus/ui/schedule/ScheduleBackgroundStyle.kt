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
 * 课表图片背景的分层 alpha 常量，表格与列表共用。
 *
 * [LocalImageBackgroundActive] 由 `ScheduleScreen` 在背景图可见时置 true，各层自行读取。
 * 浓度滑条只调 [veilAlpha]（全局纱罩），元素 alpha 固定；纯色模式下各层沿用各自原有常量。
 */
val LocalImageBackgroundActive = staticCompositionLocalOf { false }

/** 图片模式下空格占位卡底色 alpha。 */
const val EmptySlotImageAlpha = 0.22f

/** 图片模式下休息条底色 alpha。 */
const val BreakImageAlpha = 0.45f

/** 图片模式下课程块背景 alpha。 */
const val CourseBlockImageAlpha = 0.85f

/** 时间轴 / 表头 / 日期条垫底窄条的 surface alpha。 */
const val ScrimAlpha = 0.55f

/**
 * 图片上方全局纱罩的透明度：`0.45 × (1 − density)`。
 *
 * `density` 取值 0..1，超出先被 clamp；1 = 纱罩为 0（图片最鲜艳），0 = 纱罩 0.45（图片最淡）。
 * 纱罩颜色取 `colorScheme.surface`。
 */
fun veilAlpha(density: Float): Float = 0.45f * (1f - density.coerceIn(0f, 1f))

/** 图片模式下在调用方的 modifier 链上垫一层半透明 surface；纯色模式下原样返回 `this`。 */
@Composable
fun Modifier.scheduleBackgroundScrim(): Modifier {
    if (!LocalImageBackgroundActive.current) return this
    return this
        .clip(RoundedCornerShape(ScrimCorner))
        .background(MaterialTheme.colorScheme.surface.copy(alpha = ScrimAlpha))
}

/** 垫底窄条的圆角。 */
private val ScrimCorner = 8.dp