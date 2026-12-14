package com.github.riley.coreplus.domain.schedule

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.TimeTable
import com.github.riley.coreplus.domain.model.TimeTableDefaults
import com.github.riley.coreplus.domain.model.TimeTableSeason
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.model.WeeklySchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ScheduleGridBuilder.build] 契约：连课合并与异常输入处理。
 * 统一使用夏季默认作息表（5 个大节、每大节 2 小节）。
 */
class ScheduleGridBuilderTest {

    /** 夏季默认作息表：5 个大节、每节 2 小节。 */
    private val summer = TimeTableDefaults.summer

    /** 构造 Course；默认三元组（课程名 / 教师 / 教室）完全相同。 */
    private fun course(
        weekday: Weekday,
        bigSection: Int,
        name: String = "高等数学",
        location: String = "主楼301",
        teacher: String = "赵六",
        group: String = "",
        week: Int = 1,
        id: String = "c-${weekday.value}-${bigSection}-${name.hashCode()}",
    ) = Course(
        id = id,
        name = name,
        location = location,
        teacher = teacher,
        group = group,
        week = week,
        weekday = weekday,
        bigSection = bigSection,
    )

    @Test
    fun `should merge two consecutive big sections of same course into one block with span 2`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.MONDAY, 1),
                course(Weekday.MONDAY, 2),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals("应只有一个合并块", 1, grid.blocks.size)
        val block = grid.blocks[0]
        assertEquals(1, block.startBigSection)
        assertEquals(2, block.span)
        assertEquals(summer.bigSection(1)!!.startTime, block.startTime)
        assertEquals(summer.bigSection(2)!!.endTime, block.endTime)
        // 4 = 每大节 2 小节 × 2 大节。
        assertEquals(4, block.sectionLabels.size)
        assertEquals("1-1", block.sectionLabels[0])
        assertEquals("2-2", block.sectionLabels[3])
        assertFalse("grid 不应为空", grid.isEmpty)
    }

    @Test
    fun `should NOT merge adjacent sections whose group labels differ`() {
        // 三元组全同，仅分组不同。
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.MONDAY, 1, group = "分组01"),
                course(Weekday.MONDAY, 2, group = "分组02"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals("分组不同不应合并", 2, grid.blocks.size)
        assertTrue(grid.blocks.all { it.span == 1 })
    }

    @Test
    fun `should merge adjacent sections when both carry the same group label`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.WEDNESDAY, 1, group = "分组01"),
                course(Weekday.WEDNESDAY, 2, group = "分组01"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals(1, grid.blocks.size)
        assertEquals(2, grid.blocks[0].span)
        assertEquals("分组01", grid.blocks[0].course.group)
    }

    @Test
    fun `should merge four consecutive big sections into one block with span 4`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.TUESDAY, 1),
                course(Weekday.TUESDAY, 2),
                course(Weekday.TUESDAY, 3),
                course(Weekday.TUESDAY, 4),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals(1, grid.blocks.size)
        val block = grid.blocks[0]
        assertEquals(1, block.startBigSection)
        assertEquals(4, block.span)
        assertEquals(summer.bigSection(1)!!.startTime, block.startTime)
        assertEquals(summer.bigSection(4)!!.endTime, block.endTime)
        // 8 = 4 大节 × 每大节 2 小节。
        assertEquals(8, block.sectionLabels.size)
    }

    @Test
    fun `should not merge when teacher is different`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.WEDNESDAY, 1, teacher = "赵六"),
                course(Weekday.WEDNESDAY, 2, teacher = "钱七", id = "c-2-different-teacher"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals("三元组中教师不同时不应合并", 2, grid.blocks.size)
        assertTrue("两个块 span 均为 1", grid.blocks.all { it.span == 1 })
    }

    @Test
    fun `should not merge when location is different`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.THURSDAY, 1, location = "启明楼605"),
                course(Weekday.THURSDAY, 2, location = "启明楼603", id = "c-2-diff-location"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals(2, grid.blocks.size)
        assertTrue(grid.blocks.all { it.span == 1 })
    }

    @Test
    fun `should not merge when course name is different`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.FRIDAY, 1, name = "高等数学"),
                course(Weekday.FRIDAY, 2, name = "线性代数", id = "c-2-diff-name"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals(2, grid.blocks.size)
        assertTrue(grid.blocks.all { it.span == 1 })
    }

    @Test
    fun `should not merge non-consecutive big sections`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.MONDAY, 1),
                course(Weekday.MONDAY, 3, id = "c-3-same-course"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals("大节号不连续时不应合并", 2, grid.blocks.size)
        assertTrue(grid.blocks.all { it.span == 1 })
    }

    @Test
    fun `should not merge across different weekdays`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.MONDAY, 5),
                course(Weekday.TUESDAY, 1, id = "c-tue-1-same-course"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals("跨天的同课不应合并", 2, grid.blocks.size)
        assertTrue(grid.blocks.all { it.span == 1 })
    }

    @Test
    fun `should return empty blocks but keep rows when week is null`() {
        val grid = ScheduleGridBuilder.build(week = null, timeTable = summer)

        assertTrue("week 为 null 时 blocks 应为空", grid.blocks.isEmpty())
        assertEquals(
            "rows 应等于作息表大节数",
            summer.bigSections.size,
            grid.rows.size,
        )
        assertTrue("grid.isEmpty 应为 true", grid.isEmpty)
    }

    @Test
    fun `should return empty blocks when courses list is empty`() {
        val week = WeeklySchedule(weekNumber = 1, courses = emptyList())

        val grid = ScheduleGridBuilder.build(week, summer)

        assertTrue(grid.blocks.isEmpty())
        assertEquals(summer.bigSections.size, grid.rows.size)
    }

    @Test
    fun `should ignore courses whose bigSection exceeds timetable range`() {
        // 夏季作息表只有 5 个大节。
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.MONDAY, 1),
                course(Weekday.MONDAY, 6, id = "c-beyond-range"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals("超出作息表大节范围的课程应被忽略", 1, grid.blocks.size)
        assertEquals(1, grid.blocks[0].startBigSection)
    }

    @Test
    fun `should deduplicate when same weekday and bigSection appear multiple times`() {
        // 后端不应下发重复记录；此处只验证去重，不指定保留哪一条。
        val first = course(Weekday.MONDAY, 1, name = "第一门课", id = "first")
        val duplicate = course(Weekday.MONDAY, 1, name = "重复课", id = "duplicate")
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(first, duplicate),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals("同一格应只保留一条记录（去重）", 1, grid.blocks.size)
    }

    @Test
    fun `should return empty grid when timetable has no big sections`() {
        val emptyTimeTable = TimeTable(
            season = TimeTableSeason.SUMMER,
            bigSections = emptyList(),
        )
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(course(Weekday.MONDAY, 1)),
        )

        val grid = ScheduleGridBuilder.build(week, emptyTimeTable)

        assertTrue("空作息表时 rows 应为空", grid.rows.isEmpty())
        assertTrue("空作息表时 blocks 应为空", grid.blocks.isEmpty())
    }

    @Test
    fun `should correctly compute sectionLabels for span 2 block`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.MONDAY, 1),
                course(Weekday.MONDAY, 2),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)
        val block = grid.blocks[0]

        // 大节 1 有 1-1、1-2，大节 2 有 2-1、2-2
        assertEquals(listOf("1-1", "1-2", "2-1", "2-2"), block.sectionLabels)
    }

    @Test
    fun `should correctly compute time range for merged block`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.TUESDAY, 3),
                course(Weekday.TUESDAY, 4),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)
        val block = grid.blocks[0]

        assertEquals(
            "startTime 应为第 3 大节首小节开始时间",
            summer.bigSection(3)!!.startTime,
            block.startTime,
        )
        assertEquals(
            "endTime 应为第 4 大节末小节结束时间",
            summer.bigSection(4)!!.endTime,
            block.endTime,
        )
    }

    // region 错峰下课判定

    @Test
    fun `should mark staggeredDismissal for a big section 2 course in a listed building`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.WEDNESDAY, 2, location = "尚美楼205"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals(1, grid.blocks.size)
        assertTrue("名单内楼栋的第 2 大节应标为错峰下课", grid.blocks[0].staggeredDismissal)
    }

    @Test
    fun `should NOT mark staggeredDismissal when the building is not listed`() {
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.WEDNESDAY, 2, location = "启明楼205"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertFalse("名单外楼栋不应标为错峰下课", grid.blocks[0].staggeredDismissal)
    }

    @Test
    fun `should NOT mark staggeredDismissal for big sections other than 2`() {
        // 判定只看单条记录自己的大节号。
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.MONDAY, 1, location = "尚美楼205"),
                course(Weekday.TUESDAY, 3, location = "尚美楼205"),
                course(Weekday.THURSDAY, 5, location = "尚美楼205"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals(3, grid.blocks.size)
        assertTrue(
            "非第 2 大节不应标为错峰下课",
            grid.blocks.none { it.staggeredDismissal },
        )
    }

    @Test
    fun `should mark staggeredDismissal on a merged 1+2 block because it covers big section 2`() {
        // 合并只是视觉效果，块内第 2 大节的记录仍命中规则。
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.MONDAY, 1, location = "弘毅楼605"),
                course(Weekday.MONDAY, 2, location = "弘毅楼605"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals("应合并为一个块", 1, grid.blocks.size)
        assertEquals(2, grid.blocks[0].span)
        assertTrue("覆盖到第 2 大节的合并块应标为错峰下课", grid.blocks[0].staggeredDismissal)
    }

    @Test
    fun `should mark staggeredDismissal on a merged 2+3 block since merging is visual only`() {
        // 错峰判定按单条课程记录做，不对合并结果特判。
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.FRIDAY, 2, location = "致远楼101"),
                course(Weekday.FRIDAY, 3, location = "致远楼101"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals(1, grid.blocks.size)
        val block = grid.blocks[0]
        assertEquals(2, block.startBigSection)
        assertEquals(2, block.span)
        assertTrue(block.staggeredDismissal)
    }

    @Test
    fun `should NOT mark staggeredDismissal when a merged block starts after big section 2`() {
        // 3+4 连堂不覆盖第 2 大节。
        val week = WeeklySchedule(
            weekNumber = 1,
            courses = listOf(
                course(Weekday.TUESDAY, 3, location = "尚美楼402"),
                course(Weekday.TUESDAY, 4, location = "尚美楼402"),
            ),
        )

        val grid = ScheduleGridBuilder.build(week, summer)

        assertEquals(1, grid.blocks.size)
        assertFalse(grid.blocks[0].staggeredDismissal)
    }

    // endregion
}
