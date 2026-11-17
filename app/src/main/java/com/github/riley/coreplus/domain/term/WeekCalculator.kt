package com.github.riley.coreplus.domain.term

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 周次计算：由学期起始日与今天推算「今天是第几周」。
 *
 * 计算结果**不缓存**，每次都实时算，因此用户改动学期起始日后立即生效。
 */
object WeekCalculator {

    /**
     * 教学周之后仍算「学期内」的周数尾巴。
     *
     * 期末考试安排拿不到：教务系统不下发，课程表里也不会出现（考试不占上课时段），
     * 所以「有课的最大周次」一定会把学期算短。这里给可见范围留出一截，
     * 让考试周仍是可选中、可停留的一周（只是真的没课），而不是被判成已放假、
     * 把界面退回最后一周有课的数据。
     *
     * 取 4：实测教学周约 16-18、学期约 20 周，留出 2-4 周考试余量；
     * 再长就会把暑假涌进周次选择器。
     */
    const val EXAM_TAIL_WEEKS = 4

    /**
     * 计算 [today] 是第几周，**不做上界检查**。
     *
     * 与 [currentWeek] 的区别是这里不拿学期总周数封顶，因此学期结束后的
     * 那几周仍会算出 19、20…，[visibleWeekUpperBound] 需要这个原值来判断
     * 「今天是不是刚落进考试周」。还没开学时同样返回 null。
     */
    fun weekIndex(termStart: LocalDate, today: LocalDate): Int? {
        val days = ChronoUnit.DAYS.between(termStart, today)
        if (days < 0) return null
        return (days / DAYS_PER_WEEK + 1).toInt()
    }

    /**
     * 周次选择器与「本周」高亮可见的上界。
     *
     * 两条独立来源取并集，各自封顶：
     * - [teachingWeeks]（缓存里有课的最大周次）学期中段它就是上界；
     * - [todayWeekIndex]（按学期起始日推算的今天）把考试周纳入可见范围，
     *   但最远只到 `teachingWeeks + [EXAM_TAIL_WEEKS]`，避免整个暑假涌进选择器。
     *
     * 两者谁大取谁：课程排到第 18 周而今天才第 6 周时上界是 18；
     * 今天已到第 19 周而课程只到 16 周时上界是 19。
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
     * @param totalWeeks 上界，传可见周数而非仅缓存周数才能涵盖考试周；
     *   小于等于 0 表示未知，此时不做上界检查
     * @return 周次（从 1 开始）；以下情况返回 null，UI 据此隐藏「本周」按钮：
     *   - [today] 早于 [termStart]，即还没开学
     *   - 算出的周次超过 [totalWeeks]，即已进入假期（或学期起始日设置得不对）
     */
    fun currentWeek(termStart: LocalDate, today: LocalDate, totalWeeks: Int): Int? =
        weekIndex(termStart, today)?.takeIf { totalWeeks <= 0 || it <= totalWeeks }

    /** 每周天数。 */
    private const val DAYS_PER_WEEK = 7L
}
