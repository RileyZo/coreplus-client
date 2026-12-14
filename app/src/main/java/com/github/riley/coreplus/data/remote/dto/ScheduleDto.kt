package com.github.riley.coreplus.data.remote.dto

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.CourseText
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.model.WeeklySchedule
import kotlinx.serialization.Serializable

/**
 * `GET /api/schedule` 的响应。
 *
 * 课程条目内没有 `week` 字段，所属周由外层 [WeekDto.weekNumber] 决定，映射时填入 [Course.week]。
 * [weeks] 须覆盖 `1..totalWeeks` 每一周，无课的周下发空 `courses` 而不是省略；整份响应直接覆盖缓存。
 * 文本字段经 [CourseText] 清洗（断空格转普通空格 + 首尾 trim，分组再去掉外层括号）。
 */
@Serializable
data class ScheduleResponseDto(
    /** 学期总周数，作为周次选择器上界。 */
    val totalWeeks: Int = 0,
    /** 成功拉取到的周，可以是空数组。 */
    val weeks: List<WeekDto> = emptyList(),
)

@Serializable
data class WeekDto(
    /** 周次，取值 `1..totalWeeks`，同一响应内不重复。 */
    val weekNumber: Int,
    /** 该周全部课程；确实无课时为空数组。 */
    val courses: List<CourseDto> = emptyList(),
)

/**
 * 一条课程记录，对应「一个大节」。
 *
 * 四小节连课下发为两条 [bigSection] 相邻、且 [name] / [location] / [teacher] / [group] 完全一致的记录。
 * 非关键字段均有默认值。
 */
@Serializable
data class CourseDto(
    /** 学期内唯一稳定标识；缺失时客户端合成。 */
    val id: String? = null,
    val name: String = "",
    val location: String = "",
    val teacher: String = "",
    /** 分组 / 子标题，如 `分组01`；无分组时为空串，可整个字段省略。 */
    val group: String = "",
    /** ISO-8601 星期：1=星期一 … 7=星期日。 */
    val weekday: Int = 1,
    /** 大节序号，从 1 开始。 */
    val bigSection: Int = 1,
)

// region DTO → 领域模型映射

/**
 * 把响应映射为领域模型 [Schedule]：丢弃 `weekNumber < 1` 的周、同一周号只取第一条、
 * 丢弃无法映射的课程（见 [toCourse]）、补齐 `1..totalWeeks` 里漏发的周（按「没课」处理）。
 *
 * 输出覆盖 `1..totalWeeks` 每一周、周次升序、每周内按星期与大节排序。
 * `totalWeeks` 未按契约给出时退化为「有课的最大周次」。
 */
fun ScheduleResponseDto.toSchedule(): Schedule {
    val byWeek = weeks.asSequence()
        .filter { it.weekNumber >= 1 }
        .distinctBy { it.weekNumber }
        .map { it.toWeeklySchedule() }
        .associateBy { it.weekNumber }

    val lastWeekWithCourses = byWeek.filterValues { it.courses.isNotEmpty() }.keys.maxOrNull() ?: 0
    val total = maxOf(totalWeeks, lastWeekWithCourses)

    return Schedule(
        totalWeeks = total,
        weeks = (1..total).map { byWeek[it] ?: WeeklySchedule(weekNumber = it) },
    )
}

/** 映射一周的课程，去重与排序由 [WeeklySchedule.of] 承担。 */
private fun WeekDto.toWeeklySchedule(): WeeklySchedule = WeeklySchedule.of(
    weekNumber = weekNumber,
    courses = courses.asSequence()
        .mapNotNull { it.toCourse(weekNumber) }
        .toList(),
)

/**
 * 映射单条课程；数据非法时返回 null 表示**丢弃这一条**，而不是让整份课表失败。
 *
 * 丢弃条件：星期序号不在 1..7、大节序号小于 1、课程名清洗后为空。
 *
 * @param week 所属周次，由外层 [WeekDto.weekNumber] 提供，用于填充 [Course.week] 与合成 id
 */
private fun CourseDto.toCourse(week: Int): Course? {
    val day = Weekday.fromValue(weekday) ?: return null
    if (bigSection < 1) return null

    val cleanName = CourseText.field(name)
    if (cleanName.isEmpty()) return null
    val cleanTeacher = CourseText.field(teacher)
    val cleanLocation = CourseText.field(location)
    val cleanGroup = CourseText.group(group)
    val cleanId = CourseText.field(id)

    return Course(
        id = cleanId.ifEmpty {
            Course.syntheticId(
                week, day, bigSection,
                Course.identity(cleanName, cleanTeacher, cleanLocation, cleanGroup),
            )
        },
        name = cleanName,
        location = cleanLocation,
        teacher = cleanTeacher,
        group = cleanGroup,
        week = week,
        weekday = day,
        bigSection = bigSection,
    )
}

// endregion
