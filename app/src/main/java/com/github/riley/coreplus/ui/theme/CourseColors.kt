package com.github.riley.coreplus.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** 课程块的配色：背景色 + 前景色成对给出。 */
data class CourseColor(val background: Color, val content: Color)

/** 浅色主题调色板。背景是低饱和度的浅色，文字用同色系的深色。 */
private val LightPalette = listOf(
    CourseColor(Color(0xFFDCEBFA), Color(0xFF0D3C6E)),   // 蓝
    CourseColor(Color(0xFFDCEEDD), Color(0xFF1B5E20)),   // 绿
    CourseColor(Color(0xFFFBE3CE), Color(0xFF8C3B00)),   // 橙
    CourseColor(Color(0xFFEBDCF2), Color(0xFF4A148C)),   // 紫
    CourseColor(Color(0xFFD2EEF3), Color(0xFF00565E)),   // 青
    CourseColor(Color(0xFFF8D9E4), Color(0xFF7D0F3F)),   // 粉
    CourseColor(Color(0xFFE7EBCB), Color(0xFF4C5210)),   // 橄榄
    CourseColor(Color(0xFFDCDDF5), Color(0xFF24289C)),   // 靛
    CourseColor(Color(0xFFEADCD2), Color(0xFF5C3521)),   // 棕
    CourseColor(Color(0xFFD6E9E2), Color(0xFF11503C)),   // 墨绿
)

/** 深色主题调色板：背景压暗、文字提亮。 */
private val DarkPalette = listOf(
    CourseColor(Color(0xFF1E3A5F), Color(0xFFBBD7F5)),
    CourseColor(Color(0xFF1E4026), Color(0xFFBEE0C4)),
    CourseColor(Color(0xFF4E2E12), Color(0xFFF2CDA6)),
    CourseColor(Color(0xFF3A1D4A), Color(0xFFD9BEEA)),
    CourseColor(Color(0xFF113E45), Color(0xFFA9DCE4)),
    CourseColor(Color(0xFF4A1A30), Color(0xFFEFBACB)),
    CourseColor(Color(0xFF3B3F1C), Color(0xFFDCE0AE)),
    CourseColor(Color(0xFF262B5E), Color(0xFFBCC1EC)),
    CourseColor(Color(0xFF43301F), Color(0xFFDFC6AE)),
    CourseColor(Color(0xFF164134), Color(0xFFA9D8C8)),
)

/**
 * 按课程名取一个稳定的配色：同一课程名在任何周次、任何一次启动都得到同一颜色。
 *
 * 只有课程名参与哈希，教师与教室不影响取色。
 */
@Composable
fun courseColor(courseName: String): CourseColor {
    val palette = if (isDarkSurface()) DarkPalette else LightPalette
    val index = Math.floorMod(courseName.hashCode(), palette.size)
    return palette[index]
}

/**
 * 当前是否为深色配色，按 `surface` 的相对亮度判定（而非系统深色开关）。
 *
 * [courseColor] 与 [alertColor] 共用此判定。
 */
@Composable
internal fun isDarkSurface(): Boolean =
    MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE

/** 判定深色配色的表面亮度阈值。 */
private const val DARK_SURFACE_LUMINANCE = 0.5f
