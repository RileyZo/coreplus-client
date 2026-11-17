package com.github.riley.coreplus.data.school

import com.github.riley.coreplus.domain.model.Course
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
 * 课表 HTML 结构详见 `课表获取流程/schedule_example.html`。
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
 * 4. 同一格子多门课用 `----------------------` 分隔，且**它们位于同一个 div 内**，
 *    必须先按分隔线切段再逐段解析，否则会把两段拼成一门不存在的课
 *    （名称取第一段、教师/教室/周次被最后一段覆盖）。
 * 5. 总周数只能取**课程覆盖到的最大周次**，并且输出要覆盖 `1..totalWeeks` 每一周，
 *    没课的周也要留下一条空 [WeeklySchedule]。页面顶部的 `select#zc` 看似校历周数，
 *    但**故意不读**，原因见 [parse] 里的注记。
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

        // 从第一行提取总周数（通过解析所有课程的周次范围来确定）
        val allWeeks = mutableSetOf<Int>()
        val coursesByWeek = mutableMapOf<Int, MutableList<Course>>()

        // 数据行 = 含课程 div 的行。用「有没有 kbcontent div」判定比按物理行号更稳：
        // 表头行和末尾的「备注:」行都不含课程 div，会被自然跳过，不会让大节序号错位。
        var bigSection = 0
        for (row in rows) {
            if (row.select("div.kbcontent, div.kbcontent1").isEmpty()) continue
            bigSection++ // 第几个课程行 = 第几大节

            val cells = row.select("td")

            for ((colIndex, cell) in cells.withIndex()) {
                val weekday = Weekday.fromValue(colIndex + 1) ?: continue

                // 提取该单元格内的所有课程
                val cellCourses = parseCell(cell)

                for (course in cellCourses) {
                    // 解析周次范围，为每个周生成一条记录
                    val weeks = parseWeekRange(course.weekRange)
                    for (week in weeks) {
                        allWeeks.add(week)
                        val courseRecord = Course(
                            // 同一格子里可能叠放多门同名课程（如「计算机组成原理」的两个分组），
                            // 因此把教师、教室一起计入身份，避免合成出重复 id。
                            id = Course.syntheticId(
                                week, weekday, bigSection,
                                "${course.name}|${course.teacher}|${course.location}|${course.group}",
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

        // 按周组织成 WeeklySchedule：覆盖 1..totalWeeks 每一周，没课的周也要产出一条空记录，
        // 否则缓存里会留下「未缓存的周」，与 Schedule 的整体覆盖语义相冲突。
        //
        // 总周数 = 课程覆盖的最大周次。**不要改成读页面上的 `select#zc`**：
        // 它看着像校历周数，但实测与学期长短无关、恒为 30（全校固定的周次槽位数），
        // 拿它当上界会让周次选择器多出十几周与本学期无关的空周。
        // 而它的代价是课程反推又偏短：期末考试不占上课时段，因此考试周不会出现在任何周次范围里。
        // 这一段缺口属于日历而非数据，交给 WeekCalculator.visibleWeekUpperBound 在展示层补足。
        val totalWeeks = allWeeks.maxOrNull() ?: 0
        val weeklySchedules = (1..totalWeeks).map { weekNum ->
            WeeklySchedule(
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
     * 一个格子可以叠放多门课（例如「形势与政策」只上 13-14 周，同一格子里的
     * 「操作系统」上 1-4,6-12 周），教务系统用一行 `----------` 分隔线把它们写在
     * **同一个 div** 里，所以这里先按分隔线切段，再逐段解析成独立的课程。
     */
    private fun parseCell(cell: Element): List<CellCourse> {
        // kbcontent 是「放大」后的详情 div（含教师），kbcontent1 是缩略 div（不含教师）。
        // 优先用详情 div；它一个格子也解析不出课程时（内容为空）才回退到缩略 div。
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
     * 分隔线形如 `<br/>----------------------<br>`，在 DOM 里就是一个纯连字符的文本节点；
     * 按节点切而不对 HTML 字符串做正则，是为了不误伤属性 / 课程名里的连字符。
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
        val text = cleanText(raw)
        return text.length >= 3 && text.all { it == '-' }
    }

    /** Jsoup 会把 `&nbsp;` 解码成 U+00A0，而 Kotlin 的 [trim] 不认它是空白，需先替换掉。 */
    private fun cleanText(raw: String): String =
        raw.replace('\u00a0', ' ').trim()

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
     * 第二段裸文本是分组 / 子标题（如 `计算机组成原理<br/>(分组01)<br/>…`），
     * 存进 [CellCourse.group] 而不是拼回课程名：拼进去会让同一门课的不同分组在
     * [com.github.riley.coreplus.ui.theme.courseColor] 下变成两种颜色，
     * 而且 `(分组01)` 宽 4 个全角，会踩穿课程名分行算法的「括号组不拆行」保护。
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
                    val text = cleanText(node.text())
                    if (text.isNotEmpty()) {
                        when {
                            name.isEmpty() -> name = text
                            group.isEmpty() -> group = text
                        }
                    }
                }
                is Element -> for (font in node.select("font[title]")) {
                    val value = cleanText(font.text())
                    if (value.isEmpty()) continue
                    // 首值优先：同一段内每类 title 只应出现一次，重复时不被后到的覆盖
                    when (font.attr("title")) {
                        "教师" -> if (teacher.isEmpty()) teacher = value
                        "教室" -> if (location.isEmpty()) location = value
                        "周次(节次)" -> if (weekRange.isEmpty()) weekRange = value
                    }
                }
                else -> Unit
            }
        }

        // 周次缺失就无法定位到具体某一周，这条记录没有意义；空格子里的 &nbsp; 也从这里被丢弃
        if (name.isEmpty() || weekRange.isEmpty()) return null

        return CellCourse(
            name = name,
            group = stripWrappingParens(group),
            teacher = teacher,
            location = location,
            weekRange = weekRange,
        )
    }

    /**
     * 去掉包裹整个字符串的括号：`(分组01)` / `（分组01）` → `分组01`。
     *
     * 必须写成 `removeSurrounding("(", ")")`：单参数重载要求首尾是**同一个**分隔符，
     * `removeSurrounding("(")` 对 `(分组01)` 什么都不做。
     */
    private fun stripWrappingParens(text: String): String =
        text.trim().removeSurrounding("(", ")").removeSurrounding("（", "）")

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
        // 截断到第一个左括号，同时去掉 `(周)` 与后面的 `[01-02节]`
        val cleaned = rangeStr.substringBefore("(").trim()
        if (cleaned.isEmpty()) return emptyList()

        val weeks = linkedSetOf<Int>()

        // 分隔符可能是半角逗号、全角逗号或顿号
        for (part in cleaned.split(',', '，', '、')) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue

            if (!trimmed.contains('-')) {
                // 单个周：如 5
                trimmed.toIntOrNull()?.let { weeks.add(it) }
                continue
            }

            // 范围：如 1-3。遇到 `1-`、`x-3` 这类残缺形式时整段跳过 ——
            // 不能直接解构列表，元素不足会抛 NoSuchElementException 把整张课表带崩。
            val bounds = trimmed.split('-').mapNotNull { it.trim().toIntOrNull() }
            if (bounds.size < 2) continue
            val start = minOf(bounds.first(), bounds.last())
            val end = maxOf(bounds.first(), bounds.last())
            weeks.addAll(start..end)
        }

        return weeks.sorted()
    }

    /**
     * 单元格内的临时课程数据结构。
     *
     * 包含原始周次范围字符串，待展开为具体周号后生成 Course 记录。
     */
    private data class CellCourse(
        val name: String,
        /** 分组 / 子标题，如 `分组01`；无则为空串。 */
        val group: String,
        val teacher: String,
        val location: String,
        val weekRange: String,
    )
}
