package com.github.riley.coreplus.domain.model

import kotlinx.serialization.Serializable

/**
 * 课程数据模型。
 *
 * 一条记录对应「一个大节」，即数据层显式以「周数 + 星期几 + 大节」定位课程；
 * 一条课程记录所占的小节（如 `1-1`、`1-2`）由当前 [TimeTable] 中大节的划分推导，不在此存储。
 *
 * 四小节连课在数据层拆成两个独立大节，仅在 UI 层依据
 * [name]、[location]、[teacher]、[group] 四个字段判断是否合并显示。
 *
 * @property id 学期内唯一且稳定的标识，用于删除课程与 Compose 列表 key。
 *   优先取自后端下发值；后端未下发时由 [syntheticId] 合成（合成值在课程改名后会变化）
 * @property name 课程名称，如 "计算机组成原理"
 * @property location 上课地点，如 "启明楼605"
 * @property teacher 任课教师。UI 展示课程块、以及「同一天连续大节是否合并」的判断均依赖该字段
 * @property group 分组 / 子标题，如 "分组01"；无分组时为空串。
 *   学校教务系统把它写在课程名之后的第二个文本节点里（同一门课的讲评课与实验课
 *   往往因此落在不同教室）。**不参与** [com.github.riley.coreplus.ui.theme.courseColor]
 *   的取名哈希，以保证同一门课各分组颜色一致。
 *   两条来源都要产出它：直连从 HTML 的第二个文本节点解析，中转站读契约里的 `group`
 *   （见 `data/remote/dto/CourseDto`）。
 * @property week 周数，如 3 表示第 3 周
 * @property weekday 星期，如 [Weekday.MONDAY]；调用其 [toString] 即可得到 "星期一"
 * @property bigSection 大节序号，如 1 表示第一大节
 */
@Serializable
data class Course(
    val id: String,
    val name: String,
    val location: String,
    val teacher: String,
    /** 默认空串：旧版本地缓存里没有这个字段，解码时直接回退，不需迁移。 */
    val group: String = "",
    val week: Int,
    val weekday: Weekday,
    val bigSection: Int,
) {
    /**
     * 是否与 [other] 属于「同一门课」。
     *
     * 依据技术设计文档 §2.4：只看课程名称、上课教室、教师三个字段，
     * 并额外要求 [group] 相等 —— 同一门课的讲评课与分组实验课名字相同，
     * 不能让它们在相邻大节时被误合并成一个块。
     *
     * UI 层用它判断同一天的相邻大节是否应该视觉合并为一个块。
     */
    fun isSameCourseAs(other: Course): Boolean =
        name == other.name &&
            location == other.location &&
            teacher == other.teacher &&
            group == other.group

    /**
     * 「同一个格子里的同一门课」的身份串，四字段顺序固定。
     *
     * 两条数据源共用它，因此同一份课表数据不论从哪条来源进来都会得到同一个 id：
     * - 后端未下发 `id` 时，[syntheticId] 拿它做哈希
     * - [WeeklySchedule.Companion.of] 拿它做同格去重
     *
     * 字段值必须已经过 [CourseText] 清洗，否则一个尾随空格就会让两条来源分叉。
     */
    val cellIdentity: String get() = identity(name, teacher, location, group)

    companion object {
        /**
         * 拼接 [cellIdentity] 形式的身份串，供还没构造出 [Course] 的调用方使用
         * （直连解析器在单元格内解析出的是中间结构，不是 [Course]）。
         *
         * 四字段顺序与分隔符**不可改动**：它们直接决定合成 id 的哈希，改了会让老用户的
         * 本地缓存里所有合成 id 全部失效（删除课程会匹配不上）。
         */
        fun identity(name: String, teacher: String, location: String, group: String): String =
            "$name|$teacher|$location|$group"

        /**
         * 后端未下发 `id` 时合成一个确定性标识。
         *
         * 同一格子上的同一门课每次合成结果相同，因此刷新后不会让 Compose 把它当成新课程。
         * 使用无符号十六进制避免负数 hashCode 产生连续两个连字符。
         *
         * @param identity 区分同一格子内多门课的身份串。一个格子可以叠放多门课，
         *   所以只传课程名不够，两条来源都传 [cellIdentity]（教师 / 教室 / 分组一起算）。
         */
        fun syntheticId(week: Int, weekday: Weekday, bigSection: Int, identity: String): String =
            "w$week-d${weekday.value}-s$bigSection-${identity.hashCode().toUInt().toString(16)}"
    }
}
