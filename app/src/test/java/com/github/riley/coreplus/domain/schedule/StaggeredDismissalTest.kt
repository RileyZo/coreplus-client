package com.github.riley.coreplus.domain.schedule

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.TimeTableDefaults
import com.github.riley.coreplus.domain.model.Weekday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

/**
 * [StaggeredDismissal] 的单元测试。
 *
 * 覆盖三件事：楼栋名单匹配、按单条课程记录判定、以及作息表平移。
 * 平移用例同时钉住「其余大节逐字节不变」与「不修改入参」——后者一旦被破坏，
 * 关闭开关后时间轴就再也回不到原样了。
 */
class StaggeredDismissalTest {

    /** 夏季默认作息表：5 个大节、每大节 2 小节。 */
    private val summer = TimeTableDefaults.summer

    private fun course(
        bigSection: Int,
        location: String,
        weekday: Weekday = Weekday.MONDAY,
    ) = Course(
        id = "c-$bigSection-${location.hashCode()}",
        name = "高等数学",
        location = location,
        teacher = "赵六",
        week = 1,
        weekday = weekday,
        bigSection = bigSection,
    )

    // region 楼栋匹配

    @Test
    fun `should match when location starts with a listed building`() {
        assertTrue(StaggeredDismissal.isStaggeredBuilding("尚美楼605"))
        assertTrue(StaggeredDismissal.isStaggeredBuilding("致远楼A201"))
    }

    @Test
    fun `should match the lecture hall whose name does not end with a building suffix`() {
        // 名单里「潇湘大讲堂」不以「楼」结尾，靠后缀启发式会漏，只能查名单
        assertTrue(StaggeredDismissal.isStaggeredBuilding("潇湘大讲堂"))
        assertTrue(StaggeredDismissal.isStaggeredBuilding("潇湘大讲堂301"))
    }

    @Test
    fun `should match when location carries a campus prefix`() {
        // 用包含匹配而非前缀匹配，才能覆盖「北院尚美楼605」这类写法
        assertTrue(StaggeredDismissal.isStaggeredBuilding("北院尚美楼605"))
    }

    @Test
    fun `should match when location contains a space`() {
        assertTrue(StaggeredDismissal.isStaggeredBuilding("尚美楼 605"))
        assertTrue(StaggeredDismissal.isStaggeredBuilding("  弘毅楼605  "))
    }

    @Test
    fun `should not match buildings outside the list`() {
        assertFalse(StaggeredDismissal.isStaggeredBuilding("启明楼605"))
        assertFalse(StaggeredDismissal.isStaggeredBuilding("主楼301"))
        assertFalse(StaggeredDismissal.isStaggeredBuilding("体育馆"))
        assertFalse(StaggeredDismissal.isStaggeredBuilding("外语楼110"))
    }

    @Test
    fun `should not match blank location`() {
        assertFalse(StaggeredDismissal.isStaggeredBuilding(""))
        assertFalse(StaggeredDismissal.isStaggeredBuilding("   "))
    }

    @Test
    fun `should cover every building of the published list`() {
        val expected = listOf(
            "尚美楼", "毓秀楼", "荟英楼", "弘毅楼", "逸夫楼", "知行楼",
            "日新楼", "明理楼", "立信楼", "致远楼", "潇湘大讲堂",
        )
        assertEquals(expected, StaggeredDismissal.BUILDINGS)
        expected.forEach { assertTrue(StaggeredDismissal.isStaggeredBuilding(it)) }
    }

    // endregion

    // region 单条记录判定

    @Test
    fun `should apply to a big section 2 course in a listed building`() {
        assertTrue(StaggeredDismissal.appliesTo(course(bigSection = 2, location = "尚美楼205")))
    }

    @Test
    fun `should NOT apply when the building is not listed`() {
        assertFalse(StaggeredDismissal.appliesTo(course(bigSection = 2, location = "启明楼205")))
    }

    @Test
    fun `should NOT apply to other big sections even in a listed building`() {
        // 判定只看单条记录自己的大节号，第 1、3 大节即使在名单内楼栋也不算错峰下课
        listOf(1, 3, 4, 5).forEach { bigSection ->
            assertFalse(
                "第 $bigSection 大节不应命中",
                StaggeredDismissal.appliesTo(course(bigSection, "尚美楼205")),
            )
        }
    }

    // endregion

    // region 作息表平移

    @Test
    fun `should shift only the four times of big section 2 by 15 minutes`() {
        val shifted = StaggeredDismissal.shiftedTimeTable(summer)
        val second = shifted.bigSection(StaggeredDismissal.BIG_SECTION)!!

        // 2-1：10:10–10:55 → 10:25–11:10
        assertEquals(LocalTime.of(10, 25), second.sections[0].startTime)
        assertEquals(LocalTime.of(11, 10), second.sections[0].endTime)
        // 2-2：11:05–11:50 → 11:20–12:05
        assertEquals(LocalTime.of(11, 20), second.sections[1].startTime)
        assertEquals(LocalTime.of(12, 5), second.sections[1].endTime)
        // 大节起止由首末小节推导，随之平移
        assertEquals(LocalTime.of(10, 25), second.startTime)
        assertEquals(LocalTime.of(12, 5), second.endTime)
    }

    @Test
    fun `should keep every other big section byte-identical`() {
        val shifted = StaggeredDismissal.shiftedTimeTable(summer)

        listOf(1, 3, 4, 5).forEach { index ->
            assertEquals("第 $index 大节不应变化", summer.bigSection(index), shifted.bigSection(index))
        }
        assertEquals(summer.season, shifted.season)
        assertEquals(summer.bigSections.size, shifted.bigSections.size)
    }

    @Test
    fun `should not mutate the input timetable`() {
        StaggeredDismissal.shiftedTimeTable(summer)

        assertEquals(LocalTime.of(10, 10), summer.bigSection(2)!!.sections[0].startTime)
        assertEquals(LocalTime.of(11, 50), summer.bigSection(2)!!.sections[1].endTime)
    }

    @Test
    fun `should keep section count and indices`() {
        val shifted = StaggeredDismissal.shiftedTimeTable(summer)

        summer.bigSections.forEach { original ->
            val moved = shifted.bigSection(original.index)!!
            assertEquals(original.sections.size, moved.sections.size)
            assertEquals(
                original.sections.map { it.index },
                moved.sections.map { it.index },
            )
        }
    }

    // endregion
}
