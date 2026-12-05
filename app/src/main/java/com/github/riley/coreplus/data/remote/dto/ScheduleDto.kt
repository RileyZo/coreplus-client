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
 * 四个刻意的设计，后端对接时务必注意：
 *
 * 1. **课程条目内没有 `week` 字段**——所属周由外层 [WeekDto.weekNumber] 决定，
 *    映射时由 [toSchedule] 自动填入 [Course.week]，避免同一信息重复两次。
 * 2. **[weeks] 应当覆盖 `1..totalWeeks` 的每一周**——没课的周下发空 `courses`，而不是省略。客户端把
 *    整份响应直接覆盖缓存，不存在按周合并：某一周缺失就等于那一周从缓存里消失。
 *    同理，一次都没拉到时不能造出一个假成功——请返回错误，客户端会保留旧缓存。
 *    后端漏发某一周时 [toSchedule] 会补成「这周没课」，让两条来源的缓存形状一致，但这不是省略的理由。
 * 3. **文本字段走 [CourseText] 清洗**（断空格转普通空格 + 首尾 trim，分组再去掉外层括号），
 *    与直连解析器共用同一份实现，见 `后端对接文档.md` §6.4。
 * 4. **[CourseDto.group] 是可选字段**，但中转站不下发就和直连模式的渲染结果不一致。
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
 * 四小节连课由后端**拆成两条** `bigSection` 相邻的记录下发，且 [name]、[location]、[teacher]、
 * [group] 四者完全一致，客户端才能在 UI 层合并成一个跨行块。
 *
 * 所有非关键字段都给了默认值：后端某个字段缺失时不至于让整份课表解析失败。
 */
@Serializable
data class CourseDto(
    /** 学期内唯一稳定标识。缺失时客户端会合成，但强烈建议下发。 */
    val id: String? = null,
    val name: String = "",
    val location: String = "",
    val teacher: String = "",
    /**
     * 分组 / 子标题，如 `分组01`；无分组时为空串，可整个字段省略。
     *
     * 直连模式从课表单元格的第二个文本节点解析出它。中转站不下发的后果：课程块少一行，
     * 且 [Course.isSameCourseAs] 因为一边有值一边空串而给出不同结论——相邻大节的
     * 讲评课与分组实验课会不会被误合并成一个跨行块，两条来源行为不一样。
     * 契约细节见 `后端对接文档.md` §6.3。
     */
    val group: String = "",
    /** ISO-8601 星期：1=星期一 … 7=星期日。 */
    val weekday: Int = 1,
    /** 大节序号，从 1 开始。 */
    val bigSection: Int = 1,
)

// region DTO → 领域模型映射

/**
 * 把响应映射为领域模型 [Schedule]。
 *
 * 做了四重防御，因为数据源头是学校教务系统、经后端转发，任何一环都可能出脏数据：
 * - 丢弃 `weekNumber < 1` 的周
 * - 同一周号重复出现时只取第一条
 * - 丢弃无法映射的课程（见 [toCourse]）
 * - 补齐 `1..totalWeeks` 里后端漏发的周（按「没课」处理）
 *
 * 输出形状与直连解析器严格对齐：**覆盖 `1..totalWeeks` 每一周、周次升序、
 * 每周内按星期与大节排序**，这样同一门课从哪条来源进来都能逐字节对照缓存 JSON。
 *
 * 后端未按契约给出 `totalWeeks` 时，退化为「有课的最大周次」——与直连解析器的口径相同，
 * 而不是 `weeks.size`（后端漏发某一周时会把学期算短）。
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

/**
 * 映射一周的课程。
 *
 * 去重与排序规则不在这里，统一由 [WeeklySchedule.of] 承担（直连解析器调的是同一个函数）。
 * 旧实现按 `(weekday, bigSection)` 去重，会把同一个格子同一周里的第二条课静默丢掉；
 * 现在只有「完全重复的同一条课」才会被折叠，两条来源行为一致。
 */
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

    // 与直连解析器同一套清洗：上游页面里的 `&nbsp;` 和首尾空白经常被后端原样转发，
    // 不清掉就会让连课两条记录「看起来一样、逐字符不等」，跨行合并随之失效。
    val cleanName = CourseText.field(name)
    if (cleanName.isEmpty()) return null
    val cleanTeacher = CourseText.field(teacher)
    val cleanLocation = CourseText.field(location)
    val cleanGroup = CourseText.group(group)
    val cleanId = CourseText.field(id)

    return Course(
        // 后端没下发 id 时按直连同样的规则合成：身份含教师 / 教室 / 分组，
        // 因为同一个格子可以叠放多门同名课程，只取课程名会撞出重复 id。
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
