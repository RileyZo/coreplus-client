package com.github.riley.coreplus.domain.model

import kotlinx.serialization.Serializable

/**
 * 整学期课表：以周为单位组织，即「多周集合」。
 *
 * 两种数据源都是**一次返回整学期**：中转站直接下发全量数据，直连教务系统则把
 * `1-3,6-12(周)` 这类周次范围展开成具体周。因此 [weeks] 覆盖 `1..totalWeeks` 的**每一周**，
 * 不存在「某一周没拉到」这种中间态。该类同时是本地 JSON 缓存的顶层结构。
 *
 * 于是 **[WeeklySchedule.courses] 为空就是「这周确实没课」**，UI 不再需要回退显示上一周。
 *
 * [totalWeeks] 的含义是**教学周数**而不是学期长度：期末考试不占上课时段，
 * 因此不会出现在任何周次范围里，考试周在缓存之外。[week] 对这些周同样返回 null，
 * 含义仍是「没课」而非「缺数据」；可见范围由展示层按学期起始日补足（
 * 见 `WeekCalculator.visibleWeekUpperBound`），**不要在这里反推学期长度**，
 * 也**不要**因为拿到 null 就回退显示上一周的课程。
 *
 * @property totalWeeks 学期总周数，来自数据源；作为周次选择器的上界
 * @property weeks 整学期的周课表，按 [WeeklySchedule.weekNumber] 升序排列
 */
@Serializable
data class Schedule(
    val totalWeeks: Int,
    val weeks: List<WeeklySchedule> = emptyList(),
) {
    /** 整学期的课程总数，用于判断一次拉取是否「一门课都没解析到」。 */
    val courseCount: Int get() = weeks.sumOf { it.courses.size }

    /** 按周数查找某一周；无缓存或周次越界时返回 null。 */
    fun week(weekNumber: Int): WeeklySchedule? =
        weeks.firstOrNull { it.weekNumber == weekNumber }

    /**
     * 用一次刷新的结果 [fetched] 覆盖自己（技术设计文档 §3「整体覆盖」）。
     *
     * 不按周合并：[fetched] 就是新的整学期课表，本地数据全部作废，
     * 周次超出 [fetched].totalWeeks 的部分随之丢弃（新学期周数变少，或上学期的残留）。
     * 本地对课程的编辑（删除）同样在这里被覆盖，这是文档 §3 已接受的取舍。
     *
     * 唯一的例外是**空响应守卫**：[fetched] 一门课都没解析到时（教务系统页面改版、
     * 寒暑假、解析器与页面结构失配），保留本地数据、只把总周数抬到两者中的较大值，
     * 避免一次异常响应把整学期缓存抹掉。
     *
     * 按 [courseCount] 而不是 [weeks] 是否为空判定：中转站可能下发 `totalWeeks` 正常但
     * 全部周为空的响应，用 `weeks.isEmpty()` 会漏掉这类「页面改版、课程全部解析失败」的情况。
     */
    fun overwrittenBy(fetched: Schedule): Schedule =
        if (fetched.courseCount == 0) {
            copy(totalWeeks = maxOf(totalWeeks, fetched.totalWeeks))
        } else {
            fetched
        }

    companion object {
        /** 数据源未给出总周数时，周次选择器使用的兜底上界。 */
        const val FALLBACK_TOTAL_WEEKS = 25
    }
}

/**
 * 周课表：某一周的课程列表。
 *
 * @property weekNumber 周数，从 1 开始
 * @property courses 该周的全部课程条目，确实无课时为空列表（空列表 = 这周真的没课，不是「缺数据」）
 */
@Serializable
data class WeeklySchedule(
    val weekNumber: Int,
    val courses: List<Course> = emptyList(),
) {
    /** 该周是否没有课程。 */
    val isEmpty: Boolean get() = courses.isEmpty()

    /** 取某一天的课程，便于表格布局按列渲染。 */
    fun coursesOn(weekday: Weekday): List<Course> =
        courses.filter { it.weekday == weekday }

    /** 取某天大节下的课程，命中不到时返回 null。 */
    fun courseAt(weekday: Weekday, bigSection: Int): Course? =
        courses.firstOrNull { it.weekday == weekday && it.bigSection == bigSection }

    /** 删除指定课程（按 [Course.id] 匹配），返回新的周课表。 */
    fun withoutCourse(course: Course): WeeklySchedule =
        copy(courses = courses.filterNot { it.id == course.id })

    companion object {
        /**
         * 把「某一周解析出的课程」整理成周课表。**两条数据源都必须走这里**，
         * 因为同一条记录在两条链路上的整理规则只能有一份实现，否则同一个账号拉出来的
         * 缓存无法逐字节对照（见 `后端对接文档.md` §9.4）。
         *
         * 1. **同格去重**：同一「星期 + 大节 + [Course.cellIdentity]」只保留第一条。
         *    完全重复的记录留着会让一周里出现两个相同 id（删除只能删掉一条、
         *    Compose 列表 key 也会冲突）；而身份不同的课程即使是同一个格子也要都留下
         *    ——上游确实会把「只上 13-14 周的形势与政策」和「上 1-4,6-12 周的操作系统」
         *    写进同一个格子。
         * 2. **固定排序**：按星期、大节、再按 [Course.cellIdentity] 升序。表格渲染不依赖顺序，
         *    但缓存 JSON 的对照依赖它：两条来源即使内容一致，顺序不同也会 diff 出一片红。
         *    同一格子里叠放的多门课也参与排序（以身份串为决胜项），
         *    这样结果不依赖上游页面 / 后端数组的原始顺序。
         */
        fun of(weekNumber: Int, courses: List<Course>): WeeklySchedule {
            val distinct = courses.distinctBy {
                Triple(it.weekday, it.bigSection, it.cellIdentity)
            }
            return WeeklySchedule(
                weekNumber = weekNumber,
                courses = distinct.sortedWith(
                    compareBy({ it.weekday.value }, { it.bigSection }, { it.cellIdentity }),
                ),
            )
        }
    }
}
