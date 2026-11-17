package com.github.riley.coreplus.domain.term

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/**
 * [WeekCalculator.currentWeek] 的单元测试。
 *
 * 覆盖开学首日、跨月、还没开学、超出总周数、totalWeeks <= 0 时的上界检查豁免等场景。
 */
class WeekCalculatorTest {

    /** 学期起始日：2026-08-31（星期一）。 */
    private val termStart = LocalDate.of(2026, 8, 31)

    @Test
    fun `should return 1 on first day of term`() {
        // 开学首日 → 第 1 周
        val today = termStart

        val result = WeekCalculator.currentWeek(termStart, today, totalWeeks = 20)

        assertEquals(1, result)
    }

    @Test
    fun `should return 2 seven days after term start`() {
        // termStart + 7 天 → 第 2 周
        val today = termStart.plusDays(7)

        val result = WeekCalculator.currentWeek(termStart, today, totalWeeks = 20)

        assertEquals(2, result)
    }

    @Test
    fun `should return correct week across month boundary`() {
        // termStart=2026-08-31, today=2026-10-05
        // 间隔天数 = (10月5日 - 8月31日) = 35 天 → 35/7 + 1 = 6
        val today = LocalDate.of(2026, 10, 5)

        val result = WeekCalculator.currentWeek(termStart, today, totalWeeks = 20)

        assertEquals(6, result)
    }

    @Test
    fun `should return null when today is before term start`() {
        // 还没开学 → null
        val today = termStart.minusDays(1)

        val result = WeekCalculator.currentWeek(termStart, today, totalWeeks = 20)

        assertNull("还没开学时应返回 null", result)
    }

    @Test
    fun `should return null when week exceeds totalWeeks`() {
        // 算出第 21 周但 totalWeeks=20 → null（已进入假期）
        // termStart + 20*7 天 = 第 21 周的第一天
        val today = termStart.plusDays(20 * 7)

        val result = WeekCalculator.currentWeek(termStart, today, totalWeeks = 20)

        assertNull("超出 totalWeeks 时应返回 null", result)
    }

    @Test
    fun `should return week when totalWeeks is zero or negative`() {
        // totalWeeks <= 0 时不做上界检查
        // 算出第 30 周也应返回 30
        val today = termStart.plusDays(29 * 7) // 第 30 周

        val resultWithZero = WeekCalculator.currentWeek(termStart, today, totalWeeks = 0)
        val resultWithNegative = WeekCalculator.currentWeek(termStart, today, totalWeeks = -1)

        assertEquals("totalWeeks=0 时不做上界检查", 30, resultWithZero)
        assertEquals("totalWeeks=-1 时不做上界检查", 30, resultWithNegative)
    }

    @Test
    fun `should return correct week on last day of last week`() {
        // 第 20 周的最后一天 = termStart + 20*7 - 1 天
        val today = termStart.plusDays(20 * 7 - 1)

        val result = WeekCalculator.currentWeek(termStart, today, totalWeeks = 20)

        assertEquals("第 20 周最后一天应返回 20", 20, result)
    }

    @Test
    fun `should return 1 when today equals termStart exactly`() {
        // 边界：today 与 termStart 同一天
        val result = WeekCalculator.currentWeek(termStart, termStart, totalWeeks = 20)

        assertEquals(1, result)
    }

    @Test
    fun `should handle very long term`() {
        // 一个 52 周的学期（一整年），验证大数值不会溢出或出错
        val longTermStart = LocalDate.of(2026, 1, 5) // 星期一
        val today = longTermStart.plusDays(51 * 7)     // 第 52 周

        val result = WeekCalculator.currentWeek(longTermStart, today, totalWeeks = 52)

        assertEquals(52, result)
    }

    // region 可见周范围：把考试周纳进来

    @Test
    fun `weekIndex should not clamp by term length`() {
        // 第 21 周（教学周 20 之后）照样返回 21，可见范围需要的就是这个未经封顶的原值
        val today = termStart.plusDays(20 * 7)

        assertEquals(21, WeekCalculator.weekIndex(termStart, today))
    }

    @Test
    fun `weekIndex should return null before term start`() {
        assertNull(WeekCalculator.weekIndex(termStart, termStart.minusDays(1)))
    }

    @Test
    fun `visible upper bound should stay at teaching weeks mid-term`() {
        // 今天第 6 周、课程排到第 16 周 → 上界 16，不能被今天算短
        val bound = WeekCalculator.visibleWeekUpperBound(teachingWeeks = 16, todayWeekIndex = 6)

        assertEquals(16, bound)
    }

    @Test
    fun `visible upper bound should reach into the exam weeks`() {
        // 课程只到第 16 周，今天已第 19 周（考试周）→ 上界 19，考试周因此可选中、可停留
        assertEquals(
            19,
            WeekCalculator.visibleWeekUpperBound(teachingWeeks = 16, todayWeekIndex = 19),
        )
        // 恰好落在尾巴边界 16 + 4
        assertEquals(
            20,
            WeekCalculator.visibleWeekUpperBound(teachingWeeks = 16, todayWeekIndex = 20),
        )
    }

    @Test
    fun `visible upper bound should stop before the vacation floods in`() {
        // 今天第 30 周（已在暑假），尾数只给 4 周 → 上界停在 20，不把整个假期涌进选择器
        val bound = WeekCalculator.visibleWeekUpperBound(teachingWeeks = 16, todayWeekIndex = 30)

        assertEquals(16 + WeekCalculator.EXAM_TAIL_WEEKS, bound)
    }

    @Test
    fun `visible upper bound should return 0 when there is no cache yet`() {
        assertEquals(0, WeekCalculator.visibleWeekUpperBound(teachingWeeks = 0, todayWeekIndex = 12))
    }

    @Test
    fun `visible upper bound should ignore an unknown today week`() {
        // 还没开学（todayWeekIndex 为 null）时上界就是教学周数
        assertEquals(
            16,
            WeekCalculator.visibleWeekUpperBound(teachingWeeks = 16, todayWeekIndex = null),
        )
    }

    @Test
    fun `current week should stay valid through exam weeks when given the visible bound`() {
        // 今天第 18 周、教学周只到 16：拿缓存周数封顶会算出 null，
        // 于是自动定位退回到第 1 周、并把上一周有课的数据冒充当前周；
        // 改用可见范围封顶才能正常报出「今天是第 18 周」
        val today = termStart.plusDays(17 * 7)

        assertNull("旧行为：教学周数当上界时考试周被判成学期外", WeekCalculator.currentWeek(termStart, today, totalWeeks = 16))
        assertEquals(18, WeekCalculator.currentWeek(termStart, today, totalWeeks = 18))
    }

    // endregion
}
