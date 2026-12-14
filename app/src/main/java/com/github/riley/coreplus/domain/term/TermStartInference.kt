package com.github.riley.coreplus.domain.term

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * 学期第一周起始日（星期一）的自动推断。
 *
 * 学期起始日未被用户手动指定（手动值只能是星期一）时，由本对象推断。
 *
 * 推断规则：候选按顺序为上一学年 9 月 1 日、本学年 3 月 1 日、本学年 9 月 1 日、
 * 下一学年 3 月 1 日各自所在周的星期一，取**不晚于 `today + [TOLERANCE_DAYS]` 的最晚一个**；
 * 全部候选均超限时返回首个。
 *
 * 例：今天 2026-09-29，候选 2025-09-01、2026-02-23、2026-08-31、2027-03-01，
 * 限 2026-10-06 → 返回 **2026-08-31**。
 */
object TermStartInference {

    /** 开学前提前识别新学期的容差天数。 */
    const val TOLERANCE_DAYS: Long = 7

    /** 推断 [today] 所处学期的第一周星期一。纯函数，不读持久化状态。 */
    fun infer(today: LocalDate): LocalDate {
        val candidates = listOf(
            // 上一学年的秋季学期
            mondayOf(LocalDate.of(today.year - 1, 9, 1)),
            // 本学年的春季学期
            mondayOf(LocalDate.of(today.year, 3, 1)),
            // 本学年的秋季学期
            mondayOf(LocalDate.of(today.year, 9, 1)),
            // 下一学年的春季学期（覆盖 12 月底仍在上学期、以及跨年前后的边界）
            mondayOf(LocalDate.of(today.year + 1, 3, 1)),
        )
        val limit = today.plusDays(TOLERANCE_DAYS)
        return candidates.lastOrNull { !it.isAfter(limit) } ?: candidates.first()
    }

    /**
     * 取 [date] 所在周的星期一，即不晚于 [date] 的最近一个星期一；[date] 自身是星期一时原样返回。
     *
     * 开学日落在周中时（如 9 月 1 日是星期二），该周仍算第 1 周。
     */
    fun mondayOf(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** [date] 是否为星期一，用于日期选择器限制可选项。 */
    fun isMonday(date: LocalDate): Boolean = date.dayOfWeek == DayOfWeek.MONDAY
}
