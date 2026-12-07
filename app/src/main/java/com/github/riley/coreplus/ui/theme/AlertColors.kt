package com.github.riley.coreplus.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * **提醒色**：用于需要用户额外留意的信息，当前只有「错峰下课」相关的两处——
 * 课程块上的错峰标签，以及开启「错峰时间」后时间轴上被平移的那几行（技术设计文档 §6.7）。
 *
 * 刻意独立于 `MaterialTheme.colorScheme` 与 [courseColor] 的十色调色板：
 * - 不用 `colorScheme.error`：错峰的语义是「注意，晚 15 分钟」，不是「出错了」，
 *   而且 error 在动态取色下可能被壁纸带成别的色相，失去「橙色 = 错峰」的稳定联想；
 * - 不用课程配色：课程块背景本身就是十色之一（其中一色就是橙色系），
 *   提醒色必须是**固定值**才能在其中稳定跳出来。
 *
 * 取值先给一组简单的亮橙，明暗两套。日后若要调色、加粗或改成带背景的胶囊，
 * 只需要改这一处，两个使用点会同时跟上。
 */

/** 浅色主题下的提醒色：亮橙。 */
private val AlertLight = Color(0xFFE8590C)

/** 深色主题下的提醒色：提亮的橙，避免夜间发闷。 */
private val AlertDark = Color(0xFFFFB266)

/** 当前主题下的提醒色。明暗判定与 [courseColor] 共用 [isDarkSurface]。 */
@Composable
fun alertColor(): Color = if (isDarkSurface()) AlertDark else AlertLight
