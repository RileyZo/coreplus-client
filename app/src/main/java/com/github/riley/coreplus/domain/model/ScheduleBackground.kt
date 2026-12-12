package com.github.riley.coreplus.domain.model

/**
 * 课表背景模式：纯色（跟随主题配色）还是用户自选的图片。
 *
 * 与 [ThemeMode] 同属「纯展示」偏好：不涉及数据来源与缓存内容，
 * 用户的选择会被持久化（`SettingsDataStore`），重启后恢复。
 *
 * 图片本体**不在这里也不在 DataStore 里**：选择图片时内容已被复制到内部存储
 * （见 `BackgroundImageStore`），这里只存「用哪种背景」这一个枚举。
 * 切回 [SOLID] 不删除图片文件，再切回 [IMAGE] 时秒恢复、无需重新选图。
 */
enum class ScheduleBackground {
    /** 纯色背景，与历史版本视觉完全一致。默认值。 */
    SOLID,

    /** 用户自选图片铺满课表主体，课表元素按分层 alpha 透视。 */
    IMAGE;

    companion object {
        /** 解析持久化的枚举名；无法识别时回退到 [SOLID]（与 [ThemeMode.fromName] 同一套容错口径）。 */
        fun fromName(name: String?): ScheduleBackground =
            entries.firstOrNull { it.name == name } ?: SOLID
    }
}