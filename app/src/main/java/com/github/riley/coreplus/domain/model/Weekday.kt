package com.github.riley.coreplus.domain.model

/**
 * 星期枚举，用于替代 [Course] 中以字符串保存的星期值。
 *
 * 枚举内部同时保存了序号与中文名称，并重写了 [toString]，
 * 因此在需要字符串的场景下可以直接使用 `weekday.toString()`（或字符串模板 `"$weekday"`）得到 "星期一"。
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

    /**
     * 返回完整中文名称，例如 `Weekday.MONDAY.toString()` 得到 "星期一"。
     */
    override fun toString(): String = label

    companion object {
        /**
         * 按序号查找星期，序号超出 1..7 时返回 null。
         */
        fun fromValue(value: Int): Weekday? = entries.firstOrNull { it.value == value }

        /**
         * 「显示周末」开关对应的可见星期，顺序恒为周一起，**恒非空**。
         *
         * 表格的列数、列表的星期选择器、以及「切到下一天」的环绕范围都读这里：
         * 三处共用一份规则，才不会出现在表格藏起周末、列表却能滑到周日的分裂。
         */
        fun visible(showWeekend: Boolean): List<Weekday> =
            entries.filter { showWeekend || it.value <= FRIDAY.value }
    }
}
