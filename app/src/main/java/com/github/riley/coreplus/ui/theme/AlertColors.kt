package com.github.riley.coreplus.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 浅色主题下的提醒色：亮橙。 */
private val AlertLight = Color(0xFFE8590C)

/** 深色主题下的提醒色：提亮的橙。 */
private val AlertDark = Color(0xFFFFB266)

/**
 * 当前主题下的提醒色：固定值，标记「错峰下课」（错峰标签、时间轴上被平移的行）。
 *
 * 明暗判定与 [courseColor] 共用 [isDarkSurface]。
 */
@Composable
fun alertColor(): Color = if (isDarkSurface()) AlertDark else AlertLight
