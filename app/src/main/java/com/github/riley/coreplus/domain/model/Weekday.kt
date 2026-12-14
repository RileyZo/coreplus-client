package com.github.riley.coreplus.domain.model

/**
 * 星期枚举。
 *
 * @property value 星期序号，1 表示星期一，7 表示星期日
 * @property label 完整中文名称，如 "星期一"
 * @property shortLabel 简写中文名称，如 "周一"
 */
enum class Weekday(val value: Int, val label: String, val shortLabel: String) {
    MONDAY(1, "星期一", "周一"),
    TUESDAY(2, "星期二", "周二"),
    WEDNESDAY(3, "星期三", "周三"),
    THURSDAY(4, "星期四", "周四"),
    FRIDAY(5, "星期五", "周五"),
    SATURDAY(6, "星期六", "周六"),
    SUNDAY(7, "星期日", "周日");

    /** 返回完整中文名称，如 "星期一"。 */
    override fun toString(): String = label

    companion object {
        /** 按序号查找星期，序号超出 1..7 时返回 null。 */
        fun fromValue(value: Int): Weekday? = entries.firstOrNull { it.value == value }

        /**
         * 「显示周末」开关对应的可见星期，顺序恒从周一起，**恒非空**。
         * 表格列数、星期选择器、跨天环绕范围均以本函数为准。
         */
        fun visible(showWeekend: Boolean): List<Weekday> =
            entries.filter { showWeekend || it.value <= FRIDAY.value }
    }
}
