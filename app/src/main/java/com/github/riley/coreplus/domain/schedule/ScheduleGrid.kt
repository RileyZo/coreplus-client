package com.github.riley.coreplus.domain.schedule

import com.github.riley.coreplus.domain.model.BigSection
import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.Weekday
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 一个课程块：表格里的一个可点击矩形。
 *
 * 连课（同一天相邻大节且属于同一门课）会被合并成一个块，此时 [span] 大于 1。
 *
 * @property course 该块对应的课程。合并块取**起始大节**的那条记录
 * @property startBigSection 起始大节序号，决定块的纵向位置
 * @property span 纵向跨越的大节数，≥ 1
 * @property startTime 起始大节的首小节开始时间
 * @property endTime 末尾大节的末小节结束时间
 * @property sectionLabels 覆盖到的小节编号，形如 `["1-1", "1-2", "2-1", "2-2"]`
 * @property staggeredDismissal 该块覆盖的课程里是否有错峰下课的（第 2 大节 + 楼栋在
 *   [StaggeredDismissal.BUILDINGS] 内）。合并块取「任一被覆盖的单条记录命中」，
 *   判定逐条走 [StaggeredDismissal.appliesTo]
 */
data class CourseBlock(
    val course: Course,
    val startBigSection: Int,
    val span: Int,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val sectionLabels: List<String>,
    val staggeredDismissal: Boolean = false,
) {
    /** 结束大节序号。 */
    val endBigSection: Int get() = startBigSection + span - 1

    /** 是否为连课合并块。 */
    val isMerged: Boolean get() = span > 1

    /** 起止时间文本，如 `"08:00–09:40"`。 */
    val timeRangeText: String get() = "${format(startTime)}–${format(endTime)}"

    /** 大节范围文本，如 `"1-2节"` 或 `"3节"`。 */
    val bigSectionText: String
        get() = if (isMerged) "${startBigSection}-${endBigSection}节" else "${startBigSection}节"

    companion object {
        /** 时间显示格式，只到分钟。 */
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /** 把 [LocalTime] 格式化为 `HH:mm`。 */
        fun format(time: LocalTime): String = time.format(TIME_FORMAT)
    }
}

/**
 * 表格的一行，对应一个大节。
 *
 * @property bigSection 该行对应的大节，提供起止时间与小节划分
 * @property cells 七天各自的块。为 null 表示该格无课，**或**该格被上方跨行块覆盖
 */
data class GridRow(
    val bigSection: BigSection,
    val cells: Map<Weekday, CourseBlock?>,
) {
    /** 该行是否完全没有内容。 */
    val isEmpty: Boolean get() = cells.values.all { it == null }
}

/**
 * 一整张表格。
 *
 * @property rows 所有行，按大节序号升序
 * @property blocks 所有块的扁平列表，与 [rows] 中的内容等价
 */
data class ScheduleGrid(
    val rows: List<GridRow>,
    val blocks: List<CourseBlock>,
) {
    /** 本周是否没有任何课程。 */
    val isEmpty: Boolean get() = blocks.isEmpty()
}
