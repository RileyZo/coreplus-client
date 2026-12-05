package com.github.riley.coreplus.data.remote.dto

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.model.WeeklySchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [toSchedule] 的单元测试。
 *
 * 重点盯住「与直连解析器保持一致」的那几条规则：文本清洗、分组透传、
 * 同格去重与排序、周覆盖。跨来源的整体对照放在 `ScheduleSourceParityTest`，
 * 这里只钉住中转这一侧每条规则单独是否生效。
 */
class ScheduleDtoTest {

    private fun courseDto(
        id: String? = null,
        name: String = "课程甲",
        location: String = "教学楼A201",
        teacher: String = "教师一",
        group: String = "",
        weekday: Int = 1,
        bigSection: Int = 1,
    ) = CourseDto(
        id = id,
        name = name,
        location = location,
        teacher = teacher,
        group = group,
        weekday = weekday,
        bigSection = bigSection,
    )

    /** 一份只有第 1 周有课的响应，直接取那一周。 */
    private fun week1(vararg courses: CourseDto): WeeklySchedule =
        response(totalWeeks = 1, weeks = listOf(1 to courses.toList())).week(1)!!

    private fun response(
        totalWeeks: Int = 1,
        weeks: List<Pair<Int, List<CourseDto>>>,
    ): Schedule = ScheduleResponseDto(
        totalWeeks = totalWeeks,
        weeks = weeks.map { (number, courses) -> WeekDto(number, courses) },
    ).toSchedule()

    private fun weekOf(schedule: Schedule, number: Int) =
        checkNotNull(schedule.week(number)) { "第 $number 周不在结果里" }

    // region 分组

    @Test
    fun `group is carried into the domain model`() {
        val course = week1(courseDto(group = "分组01")).courses.single()
        assertEquals("分组01", course.group)
    }

    @Test
    fun `wrapping parens are stripped from group the same way the html parser does`() {
        val halfWidth = week1(courseDto(group = "(分组01)")).courses.single()
        val fullWidth = week1(courseDto(group = "（分组01）")).courses.single()

        assertEquals("分组01", halfWidth.group)
        assertEquals(halfWidth, fullWidth)
    }

    @Test
    fun `an omitted group stays empty so adjacent sections still merge`() {
        val week = week1(courseDto(bigSection = 1), courseDto(bigSection = 2))

        assertEquals("", week.courses[0].group)
        assertTrue(week.courses[0].isSameCourseAs(week.courses[1]))
    }

    @Test
    fun `grouped and ungrouped sessions of the same course are not merged`() {
        val week = week1(courseDto(bigSection = 1), courseDto(bigSection = 2, group = "分组01"))

        assertFalse(week.courses[0].isSameCourseAs(week.courses[1]))
    }

    // endregion

    // region 文本清洗

    @Test
    fun `padding and non breaking spaces are trimmed out of text fields`() {
        // \u00a0 是 Jsoup 解码 `&nbsp;` 得到的断空格，后端原样转发时最常见
        val course = week1(
            courseDto(name = "\u00a0课程甲\u00a0", teacher = " 教师一 ", location = "教学楼A201\t"),
        ).courses.single()

        assertEquals("课程甲", course.name)
        assertEquals("教师一", course.teacher)
        assertEquals("教学楼A201", course.location)
    }

    @Test
    fun `cleaning makes the two halves of a four session course mergeable`() {
        val week = week1(
            courseDto(bigSection = 1, location = "教学楼A201"),
            courseDto(bigSection = 2, location = "教学楼A201\u00a0"),
        )

        assertTrue("清洗后连课两条记录必须逐字符相等", week.courses[0].isSameCourseAs(week.courses[1]))
    }

    @Test
    fun `a record whose name is only whitespace is dropped`() {
        assertTrue(week1(courseDto(name = "  ")).courses.isEmpty())
    }

    @Test
    fun `the backend id is used as is apart from trimming`() {
        val course = week1(courseDto(id = " C001-w1-mon-s1 ")).courses.single()
        assertEquals("C001-w1-mon-s1", course.id)
    }

    // endregion

    // region 合成 id

    @Test
    fun `a synthesized id uses the same identity string as the direct parser`() {
        val expected = Course.syntheticId(
            week = 3,
            weekday = Weekday.TUESDAY,
            bigSection = 1,
            identity = Course.identity("课程甲", "教师一", "教学楼A201", "分组01"),
        )

        val course = weekOf(
            response(
                totalWeeks = 3,
                weeks = listOf(3 to listOf(courseDto(group = "(分组01)", weekday = 2, bigSection = 1))),
            ),
            3,
        ).courses.single()

        assertEquals(expected, course.id)
    }

    @Test
    fun `same named courses in one cell do not collide when they differ by teacher`() {
        val week = week1(
            courseDto(name = "课程甲", teacher = "教师一"),
            courseDto(name = "课程甲", teacher = "教师二"),
        )

        assertEquals(2, week.courses.size)
        assertNotEquals(week.courses[0].id, week.courses[1].id)
    }

    // endregion

    // region 同格整理

    @Test
    fun `different courses stacked in one cell of one week are all kept`() {
        // 回归：旧实现按 (weekday, bigSection) 去重，第二条会被静默丢掉，
        // 而直连解析器两门课都留着 —— 换一条来源就少一门课。
        val week = week1(
            courseDto(name = "课程乙", teacher = "教师一", location = "教学楼A101"),
            courseDto(name = "课程丙", teacher = "教师二", location = "教学楼A202"),
        )

        assertEquals(2, week.courses.size)
        assertEquals(setOf("课程乙", "课程丙"), week.courses.map { it.name }.toSet())
    }

    @Test
    fun `an exactly duplicated record collapses to one so ids stay unique`() {
        assertEquals(1, week1(courseDto(), courseDto(), courseDto()).courses.size)
    }

    @Test
    fun `courses are ordered by weekday then big section regardless of array order`() {
        val week = week1(
            courseDto(weekday = 3, bigSection = 2),
            courseDto(weekday = 1, bigSection = 2),
            courseDto(weekday = 1, bigSection = 1),
        )

        assertEquals(
            listOf(Weekday.MONDAY to 1, Weekday.MONDAY to 2, Weekday.WEDNESDAY to 2),
            week.courses.map { it.weekday to it.bigSection },
        )
    }

    // endregion

    // region 周覆盖与总周数

    @Test
    fun `weeks the backend left out are padded as course free weeks`() {
        val schedule = response(
            totalWeeks = 4,
            weeks = listOf(1 to listOf(courseDto()), 3 to emptyList()),
        )

        assertEquals((1..4).toList(), schedule.weeks.map { it.weekNumber })
        assertTrue("第 2 周按「没课」处理", weekOf(schedule, 2).isEmpty)
        assertTrue(weekOf(schedule, 4).isEmpty)
    }

    @Test
    fun `missing totalWeeks falls back to the last week that has courses`() {
        // 与直连解析器同口径：总周数来自「有课的最大周次」，而不是 weeks.size
        val schedule = response(
            totalWeeks = 0,
            weeks = listOf(
                1 to listOf(courseDto()),
                2 to listOf(courseDto()),
                3 to emptyList(),
            ),
        )

        assertEquals(2, schedule.totalWeeks)
        assertEquals(listOf(1, 2), schedule.weeks.map { it.weekNumber })
    }

    @Test
    fun `a declared totalWeeks beyond the data still pads the selector range`() {
        val schedule = response(totalWeeks = 20, weeks = listOf(1 to listOf(courseDto())))

        assertEquals(20, schedule.totalWeeks)
        assertEquals(20, schedule.weeks.size)
        assertTrue(weekOf(schedule, 20).isEmpty)
    }

    @Test
    fun `an empty response yields nothing so the cache guard keeps the old data`() {
        val schedule = response(totalWeeks = 0, weeks = emptyList())

        assertEquals(0, schedule.totalWeeks)
        assertTrue(schedule.weeks.isEmpty())
        assertEquals(0, schedule.courseCount)
    }

    @Test
    fun `week numbers below one are dropped and duplicated week numbers keep the first`() {
        val schedule = response(
            totalWeeks = 2,
            weeks = listOf(
                0 to listOf(courseDto(name = "越界周")),
                1 to listOf(courseDto(name = "第一条")),
                1 to listOf(courseDto(name = "重复周号")),
                2 to emptyList(),
            ),
        )

        assertEquals(listOf(1, 2), schedule.weeks.map { it.weekNumber })
        assertEquals(listOf("第一条"), weekOf(schedule, 1).courses.map { it.name })
    }

    // endregion

    // region 非法课程

    @Test
    fun `courses with an out of range weekday or big section are dropped`() {
        val week = week1(
            courseDto(name = "星期越界", weekday = 8),
            courseDto(name = "大节越界", bigSection = 0),
            courseDto(name = "合法"),
        )

        assertEquals(listOf("合法"), week.courses.map { it.name })
    }

    // endregion
}
