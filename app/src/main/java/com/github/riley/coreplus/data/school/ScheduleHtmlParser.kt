package com.github.riley.coreplus.data.school

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.CourseText
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.model.WeeklySchedule
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * 学校教务系统课表 HTML 解析器。
 *
 * ## HTML 结构
 *
 * ```html
 * <table id="timetable">
 *   <tr>  <!-- 表头行：星期 -->
 *     <th></th>
 *     <th>星期一</th>...<th>星期日</th>
 *   </tr>
 *   <tr>  <!-- 数据行：每行 = 一个大节 -->
 *     <th>第一大节 (01,02小节)</th>
 *     <td>
 *       <div class="kbcontent1">课程名<br/>周次<br/>教室</div>
 *       <div class="kbcontent">课程名<br/>教师<br/>周次[节次]<br/>教室</div>
 *     </td>
 *     ...
 *   </tr>
 *   ...
 * </table>
 * ```
 *
 * ## 解析要点
 *
 * 1. 每行对应一个大节（共 6 行）
 * 2. 每列对应一个星期（共 7 列，星期一~星期日）
 * 3. 周次格式如 `1-3,6-12(周)` 需展开为具体周号列表
 * 4. 同一格子的多门课位于**同一个 div 内**，以一行 `----------------------` 分隔；
 *    先按分隔线切段，再逐段解析
 * 5. 总周数只取课程覆盖到的最大周次，输出覆盖 `1..totalWeeks` 每一周，
 *    没课的周也产出一条空 [WeeklySchedule]；不读页面顶部的 `select#zc`
 */
object ScheduleHtmlParser {

    /**
     * 解析课表 HTML，返回 Schedule 领域模型。
     *
     * @param html 课表页面的完整 HTML 文本
     * @return 解析后的 Schedule，包含所有周次的课程
     * @throws IllegalArgumentException HTML 格式不符合预期
     */
    fun parse(html: String): Schedule {
        val doc = Jsoup.parse(html)
        val table = doc.selectFirst("table#timetable")
            ?: throw IllegalArgumentException("找不到 timetable 表格")

        val rows = table.select("tr")
        if (rows.size < 2) {
            throw IllegalArgumentException("表格行数不足")
        }

        val allWeeks = mutableSetOf<Int>()
        val coursesByWeek = mutableMapOf<Int, MutableList<Course>>()

        // 数据行 = 含课程 div 的行；表头行与末尾「备注:」行不含课程 div，被跳过
        var bigSection = 0
        for (row in rows) {
            if (row.select("div.kbcontent, div.kbcontent1").isEmpty()) continue
            bigSection++ // 第几个课程行 = 第几大节

            val cells = row.select("td")

            for ((colIndex, cell) in cells.withIndex()) {
                val weekday = Weekday.fromValue(colIndex + 1) ?: continue

                val cellCourses = parseCell(cell)

                for (course in cellCourses) {
                    val weeks = parseWeekRange(course.weekRange)
                    for (week in weeks) {
                        allWeeks.add(week)
                        val courseRecord = Course(
                            // 同名课程可在同一格叠放，身份计入教师/教室/分组；
                            // 拼接规则由 Course.identity 统一定义，与中转站共用
                            id = Course.syntheticId(
                                week, weekday, bigSection,
                                Course.identity(course.name, course.teacher, course.location, course.group),
                            ),
                            name = course.name,
                            group = course.group,
                            location = course.location,
                            teacher = course.teacher,
                            week = week,
                            weekday = weekday,
                            bigSection = bigSection,
                        )
                        coursesByWeek.getOrPut(week) { mutableListOf() }.add(courseRecord)
                    }
                }
            }
        }

        // 总周数 = 课程覆盖的最大周次；无课的周同样产出一条空记录
        // 考试周不出现在任何周次范围里，展示层上界由 WeekCalculator.visibleWeekUpperBound 补足
        val totalWeeks = allWeeks.maxOrNull() ?: 0
        val weeklySchedules = (1..totalWeeks).map { weekNum ->
            // 去重与排序规则在 WeeklySchedule.of 里
            WeeklySchedule.of(
                weekNumber = weekNum,
                courses = coursesByWeek[weekNum] ?: emptyList(),
            )
        }

        return Schedule(
            totalWeeks = totalWeeks,
            weeks = weeklySchedules,
        )
    }

    /**
     * 解析单个单元格内的课程信息。
     *
     * 一个格子可以叠放多门课，教务系统用一行 `----------` 分隔线把它们写在同一个 div 里；
     * 先按分隔线切段，再逐段解析成独立的课程。
     */
    private fun parseCell(cell: Element): List<CellCourse> {
        // kbcontent 为详情 div（含教师），kbcontent1 为缩略 div（不含教师）；
        // 优先详情 div，解析不出课程时回退到缩略 div
        val divs = listOfNotNull(
            cell.selectFirst("div.kbcontent"),
            cell.selectFirst("div.kbcontent1"),
        )
        for (div in divs) {
            val courses = splitBySeparator(div).mapNotNull(::parseSegment)
            if (courses.isNotEmpty()) return courses
        }
        return emptyList()
    }

    /**
     * 把 div 的子节点按「分隔线」切段，每段对应一门课。
     *
     * 分隔线形如 `<br/>----------------------<br>`，在 DOM 里是一个纯连字符的文本节点；
     * 按节点切分，不对 HTML 字符串做正则。
     */
    private fun splitBySeparator(div: Element): List<List<Node>> {
        val segments = mutableListOf<MutableList<Node>>()
        var current = mutableListOf<Node>()

        for (node in div.childNodes()) {
            if (node is TextNode && isSeparatorLine(node.text())) {
                if (current.isNotEmpty()) segments += current
                current = mutableListOf()
            } else {
                current += node
            }
        }
        if (current.isNotEmpty()) segments += current

        return segments
    }

    /** 是否为分隔线文本：去掉空白与 `&nbsp;` 后只剩 3 个以上连字符。 */
    private fun isSeparatorLine(raw: String): Boolean {
        val text = CourseText.field(raw)
        return text.length >= 3 && text.all { it == '-' }
    }

    /**
     * 解析一段（即一门课）的节点。
     *
     * HTML 格式：
     * ```html
     * 计算机组成原理<br/>
     * <font title='教师'>李四</font><br/>
     * <font title='周次(节次)'>1-3,6-12(周)[01-02节]</font><br/>
     * <font title='教室'>启明楼605</font><br/>
     * ```
     * 课程名是段内第一段非空文本（裸文本节点，不在 font 里），其余字段来自带 `title` 的 font。
     *
     * 第二段裸文本是分组 / 子标题（如 `(分组01)`），存入 [CellCourse.group]，不拼回课程名。
     *
     * 文本清洗（断空格、首尾空白、分组外层括号）一律走 [CourseText]。
     */
    private fun parseSegment(nodes: List<Node>): CellCourse? {
        var name = ""
        var group = ""
        var teacher = ""
        var location = ""
        var weekRange = ""

        for (node in nodes) {
            when (node) {
                is TextNode -> {
                    val text = CourseText.field(node.text())
                    if (text.isNotEmpty()) {
                        when {
                            name.isEmpty() -> name = text
                            group.isEmpty() -> group = text
                        }
                    }
                }
                is Element -> for (font in node.select("font[title]")) {
                    val value = CourseText.field(font.text())
                    if (value.isEmpty()) continue
                    // 每类 title 首值优先，重复时不被后到的覆盖
                    when (font.attr("title")) {
                        "教师" -> if (teacher.isEmpty()) teacher = value
                        "教室" -> if (location.isEmpty()) location = value
                        "周次(节次)" -> if (weekRange.isEmpty()) weekRange = value
                    }
                }
                else -> Unit
            }
        }

        // 名称或周次缺失时丢弃该段（空格子里的 &nbsp; 同样在这里被丢弃）
        if (name.isEmpty() || weekRange.isEmpty()) return null

        return CellCourse(
            name = name,
            group = CourseText.group(group),
            teacher = teacher,
            location = location,
            weekRange = weekRange,
        )
    }

    /**
     * 解析周次范围字符串。
     *
     * 示例：
     * - `1-3,6-12(周)` → [1, 2, 3, 6, 7, 8, 9, 10, 11, 12]
     * - `1-3,6-12(周)[01-02节]` → 同上（节次后缀丢弃，大节由行号决定）
     * - `5(周)` → [5]
     * - `1-20(周)` → [1..20]
     */
    private fun parseWeekRange(rangeStr: String): List<Int> {
        val cleaned = rangeStr.substringBefore("(").trim()
        if (cleaned.isEmpty()) return emptyList()

        val weeks = linkedSetOf<Int>()

        // 分隔符可能是半角逗号、全角逗号或顿号
        for (part in cleaned.split(',', '，', '、')) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue

            if (!trimmed.contains('-')) {
                trimmed.toIntOrNull()?.let { weeks.add(it) }
                continue
            }

            // 范围：如 1-3；`1-`、`x-3` 这类残缺形式整段跳过
            val bounds = trimmed.split('-').mapNotNull { it.trim().toIntOrNull() }
            if (bounds.size < 2) continue
            val start = minOf(bounds.first(), bounds.last())
            val end = maxOf(bounds.first(), bounds.last())
            weeks.addAll(start..end)
        }

        return weeks.sorted()
    }

    /** 单元格内的临时课程数据结构。 */
    private data class CellCourse(
        val name: String,
        /** 分组 / 子标题，如 `分组01`；无则为空串。 */
        val group: String,
        val teacher: String,
        val location: String,
        val weekRange: String,
    )
}
