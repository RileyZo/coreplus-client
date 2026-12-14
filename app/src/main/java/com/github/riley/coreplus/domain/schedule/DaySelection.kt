package com.github.riley.coreplus.domain.schedule

import com.github.riley.coreplus.domain.model.Weekday

/**
 * 列表布局「看的是星期几」的判定。无状态纯函数。
 *
 * `null` 表示**跟随今天**，用户手动选过之后固定到某一天。
 */
object DaySelection {

    /**
     * 解析出实际渲染的星期。
     *
     * 用户没选过就取今天；目标日不在 [visibleDays] 内时退到**它前面最近的一个可见日**，
     * 若没有更早的可见日则取 [visibleDays] 首项。
     *
     * @param selected 用户手动选过的星期；null 表示跟随今天
     * @param today 今天的星期
     * @param visibleDays 课表上可见的星期，按周一起升序，恒非空
     */
    fun resolve(selected: Weekday?, today: Weekday, visibleDays: List<Weekday>): Weekday {
        val target = selected ?: today
        if (target in visibleDays) return target
        return visibleDays.lastOrNull { it.value <= target.value } ?: visibleDays.first()
    }

    /**
     * 在可见范围内相对 [from] 平移 [delta] 天，**首尾循环**。
     *
     * 只数可见日，不可见的星期（例如关掉「显示周末」后的周六、周日）被跳过。
     */
    fun offset(from: Weekday, delta: Int, visibleDays: List<Weekday>): Weekday {
        val current = resolve(from, from, visibleDays)
        val index = visibleDays.indexOf(current)
        val size = visibleDays.size
        val next = ((index + delta) % size + size) % size
        return visibleDays[next]
    }
}
