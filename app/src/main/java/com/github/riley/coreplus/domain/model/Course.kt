package com.github.riley.coreplus.domain.model

import kotlinx.serialization.Serializable

/**
 * 课程数据模型。
 *
 * 一条记录对应「一个大节」，以「周数 + 星期几 + 大节」定位；所占小节（如 `1-1`、`1-2`）
 * 由当前 [TimeTable] 中大节的划分推导，不在此存储。
 * 四小节连课在数据层拆成两个独立大节，仅在 UI 层依据
 * [name]、[location]、[teacher]、[group] 判断是否合并显示。
 *
 * @property id 学期内唯一且稳定的标识，用于删除课程与 Compose 列表 key；
 *   后端未下发时由 [syntheticId] 合成（合成值随课程名变化）
 * @property name 课程名称，如 "计算机组成原理"
 * @property location 上课地点，如 "启明楼605"
 * @property teacher 任课教师，相邻大节的合并判断依赖该字段
 * @property group 分组 / 子标题，如 "分组01"；无分组时为空串。
 *   **不参与** [com.github.riley.coreplus.ui.theme.courseColor] 的取名哈希
 * @property week 周数，如 3 表示第 3 周
 * @property weekday 星期，如 [Weekday.MONDAY]
 * @property bigSection 大节序号，如 1 表示第一大节
 */
@Serializable
data class Course(
    val id: String,
    val name: String,
    val location: String,
    val teacher: String,
    val group: String = "",
    val week: Int,
    val weekday: Weekday,
    val bigSection: Int,
) {
    /**
     * 是否为「同一门课」：[name]、[location]、[teacher]、[group] 四字段全部相等。
     * UI 层用它判断同一天的相邻大节是否合并显示为一个块。
     */
    fun isSameCourseAs(other: Course): Boolean =
        name == other.name &&
            location == other.location &&
            teacher == other.teacher &&
            group == other.group

    /**
     * 「同一个格子里的同一门课」的身份串，四字段顺序固定。
     * [syntheticId] 用它做哈希，[WeeklySchedule.Companion.of] 用它做同格去重。
     * 字段值必须已经过 [CourseText] 清洗。
     */
    val cellIdentity: String get() = identity(name, teacher, location, group)

    companion object {
        /**
         * 拼接 [cellIdentity] 形式的身份串，供尚未构造出 [Course] 的调用方使用。
         * 四字段顺序与分隔符**不可改动**，它们决定合成 id 的哈希。
         */
        fun identity(name: String, teacher: String, location: String, group: String): String =
            "$name|$teacher|$location|$group"

        /**
         * 后端未下发 `id` 时合成一个确定性标识，同一格子上的同一门课每次结果相同。
         *
         * @param identity 区分同一格子内多门课的身份串，取值须为 [cellIdentity]
         */
        fun syntheticId(week: Int, weekday: Weekday, bigSection: Int, identity: String): String =
            "w$week-d${weekday.value}-s$bigSection-${identity.hashCode().toUInt().toString(16)}"
    }
}
