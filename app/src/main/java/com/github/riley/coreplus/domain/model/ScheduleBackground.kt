package com.github.riley.coreplus.domain.model

/**
 * 课表背景模式：纯色（跟随主题配色）还是用户自选的图片。
 *
 * 纯展示偏好，选择会被持久化，重启后恢复。这里只存枚举本身，图片本体不在此。
 * 切回 [SOLID] 不删除图片文件。
 */
enum class ScheduleBackground {
    /** 纯色背景。默认值。 */
    SOLID,

    /** 用户自选图片铺满课表主体，课表元素按分层 alpha 透视。 */
    IMAGE;

    companion object {
        /** 解析持久化的枚举名；无法识别时回退到 [SOLID]。 */
        fun fromName(name: String?): ScheduleBackground =
            entries.firstOrNull { it.name == name } ?: SOLID
    }
}