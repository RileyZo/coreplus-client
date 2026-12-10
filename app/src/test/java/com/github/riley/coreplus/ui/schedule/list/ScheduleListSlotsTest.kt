package com.github.riley.coreplus.ui.schedule.list

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.TimeTable
import com.github.riley.coreplus.domain.model.TimeTableDefaults
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.model.WeeklySchedule
import com.github.riley.coreplus.domain.schedule.CourseBlock
import com.github.riley.coreplus.domain.schedule.ScheduleGridBuilder
import com.github.riley.coreplus.domain.schedule.TimeRulerBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [daySlots] 的单元测试：列表布局把课程块映射到「小节行区间」的规则。
 *
 * 行下标直接决定卡片画在哪里、跨多高，算错一格就会让卡片与左侧节次轴错开，
 * 因此这里单独钉住，不依赖 Compose 渲染。
 *
 * 作息表用夏季默认值（5 个大节 × 2 小节 = 10 行），午休在第 3 行之后、晚休在第 7 行之后。
 */
class ScheduleListSlotsTest {

    private val summer: TimeTable = TimeTableDefaults.summer

    /** 与列表渲染共用的一份时间轴：10 个小节，下标 0..9。 */
    private val ruler = TimeRulerBuilder.build(summer, staggeredTimes = false)

    private fun course(
        weekday: Weekday,
        bigSection: Int,
        name: String = "高等数学",
        location: String = "致远楼607",
        teacher: String = "赵六",
    ) = Course(
        id = "c-$weekday-$bigSection-$name",
        name = name,
        location = location,
        teacher = teacher,
        week = 1,
        weekday = weekday,
        bigSection = bigSection,
    )

    private fun slotsFor(vararg courses: Course, day: Weekday = Weekday.MONDAY) =
        daySlots(
            blocks = ScheduleGridBuilder.build(WeeklySchedule(1, courses.toList()), summer).blocks,
            day = day,
            sections = ruler,
        )

    @Test
    fun `single big section should cover exactly its two small sections`() {
        val slots = slotsFor(course(Weekday.MONDAY, 1))

        assertEquals(1, slots.size)
        // 第 1 大节 = 小节 1-1 / 1-2 = 行 0 与行 1
        assertEquals(0, slots[0].startRow)
        assertEquals(1, slots[0].endRow)
    }

    @Test
    fun `merged consecutive big sections should cover every row in between`() {
        // 第 2、3 大节同一门课 → 合并块跨 4 个小节（行 2..5），中间正好夹着午休
        val slots = slotsFor(
            course(Weekday.MONDAY, 2),
            course(Weekday.MONDAY, 3),
        )

        assertEquals(1, slots.size)
        assertEquals(2, slots[0].startRow)
        assertEquals(5, slots[0].endRow)
    }

    @Test
    fun `blocks of another day should not take up rows`() {
        val slots = slotsFor(
            course(Weekday.MONDAY, 1, name = "人工智能"),
            course(Weekday.TUESDAY, 3, name = "操作系统"),
        )

        assertEquals("只应留下周一那一块", 1, slots.size)
        assertEquals("人工智能", slots[0].block.course.name)
        assertEquals(0, slots[0].startRow)
    }

    @Test
    fun `slots should be ordered by start row whatever the input order is`() {
        val slots = slotsFor(
            course(Weekday.MONDAY, 5, name = "晚课"),
            course(Weekday.MONDAY, 1, name = "早课"),
            course(Weekday.MONDAY, 3, name = "午课"),
        )

        assertEquals(listOf("早课", "午课", "晚课"), slots.map { it.block.course.name })
        assertEquals(listOf(0, 4, 8), slots.map { it.startRow })
    }

    @Test
    fun `block whose big section is missing from the time table should be dropped`() {
        // 作息表被改成只剩 3 个大节时，第 5 大节的课画不出来：丢掉比按最后一行硬画更好
        val shrunk = TimeTableDefaults.summer.copy(bigSections = summer.bigSections.take(3))
        val block = CourseBlock(
            course = course(Weekday.MONDAY, 5),
            startBigSection = 5,
            span = 1,
            startTime = summer.bigSection(5)!!.startTime,
            endTime = summer.bigSection(5)!!.endTime,
            sectionLabels = listOf("5-1", "5-2"),
        )

        val slots = daySlots(listOf(block), Weekday.MONDAY, TimeRulerBuilder.build(shrunk, false))

        assertTrue("作息表里没有的大节不该占任何一行", slots.isEmpty())
    }
}
