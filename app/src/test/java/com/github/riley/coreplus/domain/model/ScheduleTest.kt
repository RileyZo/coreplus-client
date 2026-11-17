package com.github.riley.coreplus.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [Schedule] 的缓存覆盖语义与周查找的单元测试。
 *
 * 技术设计文档 §3 规定刷新是「整体覆盖」：一次请求拿回整学期，
 * [Schedule.overwrittenBy] 不做按周合并，只保留一条空响应守卫。
 */
class ScheduleTest {

    /** 构造一条测试用课程。 */
    private fun course(name: String, weekday: Weekday, bigSection: Int, week: Int) = Course(
        id = "test-$week-${weekday.value}-$bigSection",
        name = name,
        location = "主楼101",
        teacher = "老师",
        week = week,
        weekday = weekday,
        bigSection = bigSection,
    )

    /** 构造一个有 [count] 门课的周。 */
    private fun week(weekNumber: Int, count: Int = 2) = WeeklySchedule(
        weekNumber = weekNumber,
        courses = (1..count).map { i -> course("课程$i", Weekday.MONDAY, i, weekNumber) },
    )

    /** 构造一个覆盖 `1..totalWeeks` 每一周的连续课表，模拟真实拉取结果。 */
    private fun contiguous(totalWeeks: Int, coursesPerWeek: Int = 2) = Schedule(
        totalWeeks = totalWeeks,
        weeks = (1..totalWeeks).map { week(it, coursesPerWeek) },
    )

    // region overwrittenBy：整体覆盖

    @Test
    fun `overwrittenBy should take the response wholesale when it has data`() {
        val local = contiguous(totalWeeks = 4, coursesPerWeek = 3)
        val fetched = contiguous(totalWeeks = 4, coursesPerWeek = 1)

        val result = local.overwrittenBy(fetched)

        assertSame("有数据的响应应直接整体替换缓存", fetched, result)
        assertEquals(4, result.totalWeeks)
        assertEquals("旧数据不应残留", 1, result.week(1)!!.courses.size)
    }

    @Test
    fun `overwrittenBy should drop local weeks beyond the new totalWeeks`() {
        // 上学期缓存到第 25 周，新学期只有 20 周
        val local = Schedule(
            totalWeeks = 25,
            weeks = listOf(week(1), week(25)),
        )
        val fetched = Schedule(
            totalWeeks = 20,
            weeks = listOf(week(1), week(20)),
        )

        val result = local.overwrittenBy(fetched)

        assertEquals(20, result.totalWeeks)
        assertNotNull(result.week(1))
        assertNull("超出 new totalWeeks 的周 25 应被丢弃", result.week(25))
    }

    @Test
    fun `overwrittenBy should overwrite a week that has no courses now`() {
        // 上周第 3 周有课，本周第 3 周真的没课 → 覆盖后必须是「没课」而不是保留旧课
        val local = contiguous(totalWeeks = 3)
        val fetched = Schedule(
            totalWeeks = 3,
            weeks = listOf(week(1), week(2), WeeklySchedule(weekNumber = 3)),
        )

        val result = local.overwrittenBy(fetched)

        assertTrue("第 3 周应为空", result.week(3)!!.isEmpty)
    }

    // endregion

    // region overwrittenBy：空响应守卫

    @Test
    fun `overwrittenBy should keep local data when the response is empty`() {
        val local = contiguous(totalWeeks = 16)
        val fetched = Schedule(totalWeeks = 16, weeks = emptyList())

        val result = local.overwrittenBy(fetched)

        assertEquals("一次都没解析到课时应保留本地 16 周", 16, result.weeks.size)
        assertNotNull(result.week(1))
        assertNotNull(result.week(16))
    }

    @Test
    fun `overwrittenBy should keep local data when no course was parsed at all`() {
        // 真实页面的形状：读到了 20 周校历、每周都产出了记录，但一门课都没解析出来
        // （教务系统改版 / 解析器失配）。此时不能看 weeks 是否为空。
        val local = contiguous(totalWeeks = 16)
        val fetched = Schedule(
            totalWeeks = 20,
            weeks = (1..20).map { WeeklySchedule(weekNumber = it) },
        )

        val result = local.overwrittenBy(fetched)

        assertEquals("有课总数为 0 就必须保留旧数据，不能被满屏空周覆盖", 16, result.weeks.size)
        assertNotNull(result.week(1))
        assertEquals("但总周数可以前进到新学期", 20, result.totalWeeks)
    }

    @Test
    fun `overwrittenBy should not shrink totalWeeks on an empty response`() {
        // 页面改版导致解析出 0 门课时，totalWeeks 也会是 0，不能把选择器上界一并抹掉
        val local = contiguous(totalWeeks = 20)
        val fetched = Schedule(totalWeeks = 0, weeks = emptyList())

        val result = local.overwrittenBy(fetched)

        assertEquals("总周数不应回退到 0", 20, result.totalWeeks)
    }

    @Test
    fun `overwrittenBy should raise totalWeeks on an empty response when the new value is larger`() {
        // 新学期周数变多、但课还没排出来：保留旧课程，同时把上界抬高
        val local = contiguous(totalWeeks = 18)
        val fetched = Schedule(totalWeeks = 22, weeks = emptyList())

        val result = local.overwrittenBy(fetched)

        assertEquals(22, result.totalWeeks)
        assertEquals("旧课程不应被清空", 18, result.weeks.size)
    }

    // endregion

    // region 周查找与本地编辑

    @Test
    fun `week should return null only outside the cached range`() {
        val schedule = contiguous(totalWeeks = 5)

        assertNotNull("1..totalWeeks 内每周都在缓存里", schedule.week(3))
        assertNull("越界的周 6 应返回 null", schedule.week(6))
        assertNull("周 0 应返回 null", schedule.week(0))
    }

    @Test
    fun `withoutCourse should remove matching course by id`() {
        val c1 = course("课1", Weekday.MONDAY, 1, week = 1)
        val c2 = course("课2", Weekday.MONDAY, 2, week = 1)
        val original = WeeklySchedule(weekNumber = 1, courses = listOf(c1, c2))

        val result = original.withoutCourse(c1)

        assertEquals(1, result.courses.size)
        assertEquals("课2", result.courses[0].name)
    }

    // endregion
}
