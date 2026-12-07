package com.github.riley.coreplus.domain.schedule

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.CourseText
import com.github.riley.coreplus.domain.model.TimeTable

/**
 * 「错峰下课」规则（技术设计文档 §6.7）。
 *
 * 部分教学楼在下课高峰（第 2 大节结束、紧接午休）人流过大，学校把这些楼栋的第 2 大节
 * 整体延后 [DELAY_MINUTES] 分钟下课。这份规则同时驱动两处显示：
 *
 * 1. **课程块标签**：命中的课在块上显示提醒色的「错峰下课」，见 [appliesTo]；
 * 2. **左侧时间轴**：用户在溢出菜单打开「错峰时间」后，2-1 / 2-2 两个小节的四个时刻
 *    整体延后并改用提醒色，见 [shiftedTimeTable]。
 *
 * 两者互相独立：标签始终显示，不受「错峰时间」开关控制——标签描述的是「这门课晚下课」，
 * 开关只是让用户查看平移后的时间轴。
 *
 * 判定口径刻意保持**只看单条课程记录**（[appliesTo]）：四小节连课在数据层本来就是两条
 * 独立记录，合并只是 UI 层的视觉效果（§2.4），错峰规则对它一无所知。
 */
object StaggeredDismissal {

    /**
     * 错峰下课的楼栋名单。
     *
     * 名单由学校通知给出，不含房间号；匹配方式见 [isStaggeredBuilding]。
     */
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

    /**
     * 错峰下课发生的大节序号。
     *
     * 既是打标签的判定依据（[appliesTo]），也是时间轴上被平移的那一大节
     * （[shiftedTimeTable]）——第 2 大节含 2-1、2-2 两个小节，正好对应
     * 「一天里的第三、四节课」四个时刻。
     */
    const val BIG_SECTION = 2

    /**
     * 上课地点是否落在错峰楼栋里。
     *
     * 用**包含**匹配而不是前缀匹配：上游教室字段偶有「北院尚美楼605」这类带前缀的写法，
     * 前缀匹配会漏掉。楼栋名都是三字以上的专名，误命中的可能性可以忽略。
     *
     * 匹配前先按 [CourseText.field] 清洗（断空格转普通空格、去首尾空白），再去掉内部空格，
     * 这样「尚美楼 605」与「尚美楼605」等价。
     */
    fun isStaggeredBuilding(location: String): Boolean {
        val normalized = CourseText.field(location).replace(" ", "")
        if (normalized.isEmpty()) return false
        return BUILDINGS.any { normalized.contains(it) }
    }

    /**
     * 单条课程记录是否属于「错峰下课」。
     *
     * 只看这一条记录自己：大节是否为 [BIG_SECTION]、楼栋是否在名单内。
     * 连课合并不参与判定——一个跨大节的块是否带标签，由
     * [ScheduleGridBuilder] 对它覆盖到的每条记录分别调用本方法后取「任一命中」得到。
     */
    fun appliesTo(course: Course): Boolean =
        (course.bigSection == BIG_SECTION) && isStaggeredBuilding(course.location)

    /**
     * 返回第 [BIG_SECTION] 大节的每个小节起止时间各延后 [DELAY_MINUTES] 分钟的作息表副本。
     *
     * 其余大节原样保留，小节数量与编号也不变，因此时间轴的行高与休息项位置完全不受影响。
     * 纯函数，不修改入参。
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
