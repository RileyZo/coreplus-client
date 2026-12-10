package com.github.riley.coreplus.domain.schedule

import com.github.riley.coreplus.domain.model.Weekday
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [DaySelection] 的单元测试（技术设计文档 §6.1 列表布局的「看哪天」）。
 *
 * 只验证两条规则：
 * - 没选过就跟随今天，且目标日不可见时退到**它前面最近的一个可见日**；
 * - 平移在可见范围内首尾循环，被藏起来的日子直接跳过。
 */
class DaySelectionTest {

    /** 显示周末：周一到周日全可见。 */
    private val allDays = Weekday.visible(showWeekend = true)

    /** 关掉显示周末：只剩周一到周五。 */
    private val weekdays = Weekday.visible(showWeekend = false)

    @Test
    fun `visible days should follow the show weekend switch`() {
        assertEquals(7, allDays.size)
        assertEquals(
            listOf(
                Weekday.MONDAY,
                Weekday.TUESDAY,
                Weekday.WEDNESDAY,
                Weekday.THURSDAY,
                Weekday.FRIDAY,
            ),
            weekdays,
        )
    }

    @Test
    fun `should follow today when the user has not picked a day`() {
        assertEquals(Weekday.WEDNESDAY, DaySelection.resolve(null, Weekday.WEDNESDAY, allDays))
    }

    @Test
    fun `user choice should win over today`() {
        assertEquals(
            Weekday.SUNDAY,
            DaySelection.resolve(Weekday.SUNDAY, Weekday.WEDNESDAY, allDays),
        )
    }

    @Test
    fun `today outside the visible range should fall back to the nearest earlier visible day`() {
        // 周六、周日被藏起来时看周五，而不是跳到周一：刚上完的课比下周的课更近
        assertEquals(Weekday.FRIDAY, DaySelection.resolve(null, Weekday.SATURDAY, weekdays))
        assertEquals(Weekday.FRIDAY, DaySelection.resolve(null, Weekday.SUNDAY, weekdays))
        assertEquals(Weekday.FRIDAY, DaySelection.resolve(Weekday.SUNDAY, Weekday.MONDAY, weekdays))
    }

    @Test
    fun `today inside the visible range should stay put`() {
        assertEquals(Weekday.MONDAY, DaySelection.resolve(null, Weekday.MONDAY, weekdays))
    }

    @Test
    fun `stepping forward should wrap around the visible range`() {
        assertEquals(Weekday.SATURDAY, DaySelection.offset(Weekday.FRIDAY, 1, allDays))
        assertEquals(Weekday.MONDAY, DaySelection.offset(Weekday.SUNDAY, 1, allDays))
        // 只剩工作日时周五往后是周一，周末被跳过
        assertEquals(Weekday.MONDAY, DaySelection.offset(Weekday.FRIDAY, 1, weekdays))
    }

    @Test
    fun `stepping backward should wrap around too`() {
        assertEquals(Weekday.SUNDAY, DaySelection.offset(Weekday.MONDAY, -1, allDays))
        assertEquals(Weekday.FRIDAY, DaySelection.offset(Weekday.MONDAY, -1, weekdays))
    }

    @Test
    fun `stepping from a hidden day should normalize it before moving`() {
        // 状态里残留一个已被隐藏的周六：先归到周五，再往前一步就是周一，不能越界
        assertEquals(Weekday.MONDAY, DaySelection.offset(Weekday.SATURDAY, 1, weekdays))
        assertEquals(Weekday.THURSDAY, DaySelection.offset(Weekday.SATURDAY, -1, weekdays))
    }
}
