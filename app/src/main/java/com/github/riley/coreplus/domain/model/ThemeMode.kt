package com.github.riley.coreplus.domain.model

/**
 * 显示模式：应用外观固定走浅色、固定走深色，还是跟随系统的深色设置。
 *
 * 与 [ScheduleLayout] 同属「纯展示」偏好：不涉及数据来源与缓存内容，
 * 用户的选择会被持久化（`SettingsDataStore`），重启后恢复。
 *
 * @property label 中文名称，用于设置对话框的选项文案
 */
enum class ThemeMode(val label: String) {
    /** 始终使用浅色配色。 */
    LIGHT("浅色"),

    /** 始终使用深色配色。 */
    DARK("深色"),

    /** 跟随系统的深色设置。默认值。 */
    SYSTEM("跟随系统");

    /** 返回中文名称，例如 `ThemeMode.DARK.toString()` 得到 "深色"。 */
    override fun toString(): String = label

    /**
     * 结合系统当前设置，回答「到底该用深色配色吗」。
     *
     * 只有 [SYSTEM] 会去看 [systemInDark]：用户手动选定浅/深之后，
     * 系统设置的变化不该再影响应用，这正是「固定」二字预期的行为。
     */
    fun isDark(systemInDark: Boolean): Boolean = when (this) {
        LIGHT -> false
        DARK -> true
        SYSTEM -> systemInDark
    }

    companion object {
        /** 解析持久化的枚举名；无法识别时回退到 [SYSTEM]。 */
        fun fromName(name: String?): ThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}
