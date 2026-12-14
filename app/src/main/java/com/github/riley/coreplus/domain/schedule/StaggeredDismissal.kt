package com.github.riley.coreplus.domain.schedule

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.CourseText
import com.github.riley.coreplus.domain.model.TimeTable

/**
 * 「错峰下课」规则：名单内楼栋的第 [BIG_SECTION] 大节整体延后 [DELAY_MINUTES] 分钟下课。
 *
 * 驱动两处显示：
 * 1. **课程块标签**：命中的课在块上显示提醒色的「错峰下课」，见 [appliesTo]；
 * 2. **左侧时间轴**：开启「错峰时间」后，第 [BIG_SECTION] 大节各小节时刻整体延后并改用
 *    提醒色，见 [shiftedTimeTable]。
 *
 * 标签始终显示，不受「错峰时间」开关控制。判定只针对单条课程记录，连课合并不参与。
 */
object StaggeredDismissal {

    /** 错峰下课的楼栋名单，不含房间号；匹配方式见 [isStaggeredBuilding]。 */
    val BUILDINGS: List<String> = listOf(
        "尚美楼",
        "毓秀楼",
        "荟英楼",
        "弘毅楼",
        "逸夫楼",
        "知行楼",
        "日新楼",
        "明理楼",
        "立信楼",
        "致远楼",
        "潇湘大讲堂",
    )

    /** 错峰延迟的分钟数。 */
    const val DELAY_MINUTES = 15L

    /** 错峰下课的大节序号，同时是 [appliesTo] 的判定依据与 [shiftedTimeTable] 的平移目标。 */
    const val BIG_SECTION = 2

    /**
     * 上课地点是否落在错峰楼栋里，对 [BUILDINGS] 做**包含**匹配。
     *
     * 匹配前先按 [CourseText.field] 清洗（断空格转普通空格、去首尾空白），再去掉内部空格，
     * 因此「尚美楼 605」与「尚美楼605」等价；清洗后为空时返回 false。
     */
    fun isStaggeredBuilding(location: String): Boolean {
        val normalized = CourseText.field(location).replace(" ", "")
        if (normalized.isEmpty()) return false
        return BUILDINGS.any { normalized.contains(it) }
    }

    /**
     * 单条课程记录是否属于「错峰下课」：大节为 [BIG_SECTION] 且楼栋在 [BUILDINGS] 内。
     *
     * 跨大节合并块的标签由 [ScheduleGridBuilder] 对本方法逐条取「任一命中」得出。
     */
    fun appliesTo(course: Course): Boolean =
        (course.bigSection == BIG_SECTION) && isStaggeredBuilding(course.location)

    /**
     * 返回第 [BIG_SECTION] 大节每个小节起止时间各延后 [DELAY_MINUTES] 分钟的作息表副本。
     *
     * 其余大节原样保留，小节数量与编号不变。纯函数，不修改入参。
     */
    fun shiftedTimeTable(timeTable: TimeTable): TimeTable = timeTable.copy(
        bigSections = timeTable.bigSections.map { bigSection ->
            if (bigSection.index != BIG_SECTION) {
                bigSection
            } else {
                bigSection.copy(
                    sections = bigSection.sections.map { section ->
                        section.copy(
                            startTime = section.startTime.plusMinutes(DELAY_MINUTES),
                            endTime = section.endTime.plusMinutes(DELAY_MINUTES),
                        )
                    },
                )
            }
        },
    )
}
