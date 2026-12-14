package com.github.riley.coreplus.domain.term

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 周次计算：由学期起始日与今天推算「今天是第几周」。计算结果**不缓存**。 */
object WeekCalculator {

    /** 教学周之后仍算「学期内」的额外周数（考试周可选中、可停留）；上界见 [visibleWeekUpperBound]。 */
    const val EXAM_TAIL_WEEKS = 4

    /**
     * 计算 [today] 是第几周，**不做上界检查**：学期结束后的周次仍返回 19、20…，
     * [visibleWeekUpperBound] 依赖这个原值。
     *
     * @return 周次（从 1 开始，无上界）；[today] 早于 [termStart] 时返回 null
     */
    fun weekIndex(termStart: LocalDate, today: LocalDate): Int? {
        val days = ChronoUnit.DAYS.between(termStart, today)
        if (days < 0) return null
        return (days / DAYS_PER_WEEK + 1).toInt()
    }

    /**
     * 周次选择器与「本周」高亮可见的上界，两条来源取较大者，各自封顶：
     * - [teachingWeeks]：缓存里有课的最大周次；
     * - [todayWeekIndex]：按学期起始日推算的今天，最远到 `teachingWeeks + [EXAM_TAIL_WEEKS]`。
     *
     * @return 可见周数；[teachingWeeks] 小于 1（尚无缓存）时返回 0，由调用方决定兜底上界
     */
    fun visibleWeekUpperBound(teachingWeeks: Int, todayWeekIndex: Int?): Int {
        if (teachingWeeks < 1) return 0
        if (todayWeekIndex == null) return teachingWeeks

        val calendarWeek = minOf(todayWeekIndex, teachingWeeks + EXAM_TAIL_WEEKS)
        return maxOf(teachingWeeks, calendarWeek)
    }

    /**
     * 计算 [today] 是第几周。
     *
     * @param termStart 学期第一周的星期一
     * @param totalWeeks 上界，传可见周数而非仅缓存周数；小于等于 0 表示未知，不做上界检查
     * @return 周次，取值 1..[totalWeeks]；[today] 早于 [termStart]（还没开学），
     *   或算出的周次超过 [totalWeeks]（已进假期）时返回 null
     */
    fun currentWeek(termStart: LocalDate, today: LocalDate, totalWeeks: Int): Int? =
        weekIndex(termStart, today)?.takeIf { totalWeeks <= 0 || it <= totalWeeks }

    private const val DAYS_PER_WEEK = 7L
}
