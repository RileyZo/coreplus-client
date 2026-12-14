package com.github.riley.coreplus.domain.model

import kotlinx.serialization.Serializable

/**
 * 整学期课表：以周为单位组织，即「多周集合」。
 *
 * [weeks] 覆盖 `1..totalWeeks` 的**每一周**，不存在「某一周没拉到」的中间态；
 * [WeeklySchedule.courses] 为空即「这周确实没课」。本类同时是本地 JSON 缓存的顶层结构。
 *
 * [totalWeeks] 是**教学周数**而不是学期长度，考试周在缓存之外；[week] 对这些周同样
 * 返回 null，含义是「没课」而非「缺数据」。**不要在这里反推学期长度**，
 * 也不要因为拿到 null 就回退显示上一周的课程。
 *
 * @property totalWeeks 学期总周数，来自数据源；作为周次选择器的上界
 * @property weeks 整学期的周课表，按 [WeeklySchedule.weekNumber] 升序排列
 */
@Serializable
data class Schedule(
    val totalWeeks: Int,
    val weeks: List<WeeklySchedule> = emptyList(),
) {
    /** 整学期的课程总数。 */
    val courseCount: Int get() = weeks.sumOf { it.courses.size }

    /** 按周数查找某一周；无缓存或周次越界时返回 null。 */
    fun week(weekNumber: Int): WeeklySchedule? =
        weeks.firstOrNull { it.weekNumber == weekNumber }

    /**
     * 用一次刷新的结果 [fetched] 覆盖自己，不按周合并：本地数据全部作废，
     * 周次超出 [fetched].totalWeeks 的部分随之丢弃，本地对课程的编辑（删除）同样被覆盖。
     *
     * 例外是**空响应守卫**：[fetched] 一门课都没解析到时保留本地数据，
     * 只把总周数抬到两者中的较大值。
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

    /** 取某一天的课程。 */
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
         * 把「某一周解析出的课程」整理成周课表，**两条数据源都必须走这里**。
         *
         * 1. **同格去重**：同一「星期 + 大节 + [Course.cellIdentity]」只保留第一条；
         *    身份不同的课程即使同格也全部保留。
         * 2. **固定排序**：按星期、大节、再按 [Course.cellIdentity] 升序，结果不依赖上游顺序。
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
