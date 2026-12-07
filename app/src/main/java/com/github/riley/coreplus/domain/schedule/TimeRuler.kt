package com.github.riley.coreplus.domain.schedule

import com.github.riley.coreplus.domain.model.TimeTable
import java.time.LocalTime

/**
 * 左侧时间轴上**一个小节**的显示信息。
 *
 * 由 [TimeRulerBuilder] 从当前作息表展开，同时供时间轴与表体定位使用——
 * 两者的行序必须严格一致，共用一份列表比各算一遍更不容易错位。
 *
 * @property bigSectionIndex 所属大节序号，从 1 开始
 * @property sectionIndex 小节在大节内的序号，从 1 开始
 * @property startTime 小节开始时间（开启「错峰时间」时可能已平移）
 * @property endTime 小节结束时间（同上）
 * @property staggered 是否为错峰时间；true 时 UI 用提醒色渲染本行
 */
data class RulerSection(
    val bigSectionIndex: Int,
    val sectionIndex: Int,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val staggered: Boolean = false,
) {
    /** 小节编号，形如 "1-1"、"2-2"。 */
    val label: String get() = "$bigSectionIndex-$sectionIndex"
}

/**
 * 把作息表展开成时间轴小节列表。
 *
 * 无状态纯函数，不依赖 Android。展开本身与错峰无关；只有 `staggeredTimes` 为 true 时
 * 才额外套用 [StaggeredDismissal.shiftedTimeTable]，并给受影响的大节打上 [RulerSection.staggered]。
 */
object TimeRulerBuilder {

    /**
     * @param timeTable 当前生效的作息表
     * @param staggeredTimes 是否启用「错峰时间」显示
     * @return 按「大节升序 → 小节原序」排列的时间轴小节；作息表为空时返回空列表
     */
    fun build(timeTable: TimeTable, staggeredTimes: Boolean): List<RulerSection> {
        val source = if (staggeredTimes) {
            StaggeredDismissal.shiftedTimeTable(timeTable)
        } else {
            timeTable
        }
        return source.bigSections
            .sortedBy { it.index }
            .flatMap { bigSection ->
                val staggered = staggeredTimes && bigSection.index == StaggeredDismissal.BIG_SECTION
                bigSection.sections.map { section ->
                    RulerSection(
                        bigSectionIndex = bigSection.index,
                        sectionIndex = section.index,
                        startTime = section.startTime,
                        endTime = section.endTime,
                        staggered = staggered,
                    )
                }
            }
    }
}
