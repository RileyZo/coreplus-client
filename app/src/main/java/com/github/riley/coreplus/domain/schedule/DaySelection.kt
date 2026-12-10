package com.github.riley.coreplus.domain.schedule

import com.github.riley.coreplus.domain.model.Weekday

/**
 * 列表布局「看的是星期几」的判定（技术设计文档 §6.1）。
 *
 * 与周次选择同构：`null` 表示**跟随今天**，用户手动选过之后才固定到某一天
 * （§6.3 的自动定位思路照搬到星期这一维）。无状态纯函数，不依赖 Android，可直接单测。
 */
object DaySelection {

    /**
     * 解析出实际渲染的星期。
     *
     * 用户没选过就取今天；目标日不在可见范围内（典型情况是关掉「显示周末」后的周六、周日）
     * 时退到**它前面最近的一个可见日**，也就是周五——而不是跳到周一，
     * 因为「刚上完的课」比「下周的课」更接近用户想看的内容。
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
     * 循环而不是夹在边界：连点就能从周五绕回周一。夹住的话按到边界就再也没反应，
     * 用户分不清「已经到头」还是「按钮坏了」。
     *
     * 只数可见日，因此关掉「显示周末」后周六周日会被跳过。
     */
    fun offset(from: Weekday, delta: Int, visibleDays: List<Weekday>): Weekday {
        val current = resolve(from, from, visibleDays)
        val index = visibleDays.indexOf(current)
        val size = visibleDays.size
        val next = ((index + delta) % size + size) % size
        return visibleDays[next]
    }
}
