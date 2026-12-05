package com.github.riley.coreplus.data

import com.github.riley.coreplus.data.remote.dto.CourseDto
import com.github.riley.coreplus.data.remote.dto.ScheduleResponseDto
import com.github.riley.coreplus.data.remote.dto.WeekDto
import com.github.riley.coreplus.data.remote.dto.toSchedule
import com.github.riley.coreplus.data.school.ScheduleHtmlParser
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.model.Weekday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 两条数据源的**一致性**测试（`后端对接文档.md` §9.4 的自动化版本）。
 *
 * 同一份课表数据分别走「直连教务系统（HTML 解析）」与「中转站（JSON 映射）」，
 * 产出的 [Schedule] 必须**完全相等**——包括合成 id、周覆盖、每周内的课程顺序。
 * 哪天两边又分叉了，这条用例会直接指出差异，而不是等用户切换来源后
 * 看到两份长得不一样的课表。
 *
 * 中转站那一路刻意写得更「脏」：分组带全角括号、教室带尾随空格、数组整体倒序下发。
 * 这些正是后端原样转发上游页面时最可能的形态。
 */
class ScheduleSourceParityTest {

    /**
     * 直连模式的输入：一份符合上游结构的课表页面。
     *
     * 覆盖四类形态：
     * - 周一第 1、2 大节：四小节连课（同名同师同室）
     * - 周二第 1 大节：带 `(分组01)` 子标题的实验课
     * - 周二第 2 大节：一格里叠放两门课，周次范围不重叠
     * - 周一第 3 大节：一格里叠放两门课，**第 4 周重叠**（同格同周两门课都要保留）
     */
    private val html = """
        <html><body>
        <table border="1" id="timetable">
            <tr>
                <th width="70">&nbsp;</th>
                <th width="123">星期一</th>
                <th width="123">星期二</th>
            </tr>
            <tr>
                <th>第一大节<br/>(01,02小节)</th>
                <td>
                    <div id="A-1-1" class="kbcontent1">计算机组成原理<br/><font title='周次(节次)'>1-4(周)</font><br/><font title='教室'>启明楼605</font><br/></div>
                    <div id="A-1-2" style="display: none;" class="kbcontent">计算机组成原理<br/><font title='教师'>李四</font><br/><font title='周次(节次)'>1-4(周)[01-02节]</font><br/><font title='教学楼' name='jxlmc' style='display:none;'>【启明楼】</font><font title='教室'>启明楼605</font><br/><font name='xsks' style='display:none;'>(讲课:48)<br/></font></div>
                </td>
                <td>
                    <div id="A-2-1" class="kbcontent1">计算机组成原理<br/>(分组01)<br/><font title='周次(节次)'>2-5(周)</font><br/><font title='教室'>格物楼504</font><br/></div>
                    <div id="A-2-2" style="display: none;" class="kbcontent">计算机组成原理<br/>(分组01)<br/><font title='教师'>李四</font><br/><font title='周次(节次)'>2-5(周)[01-02节]</font><br/><font title='教室'>格物楼504</font><br/></div>
                </td>
            </tr>
            <tr>
                <th>第二大节<br/>(03,04小节)</th>
                <td>
                    <div id="B-1-1" class="kbcontent1">计算机组成原理<br/><font title='周次(节次)'>1-4(周)</font><br/><font title='教室'>启明楼605</font><br/></div>
                    <div id="B-1-2" style="display: none;" class="kbcontent">计算机组成原理<br/><font title='教师'>李四</font><br/><font title='周次(节次)'>1-4(周)[03-04节]</font><br/><font title='教室'>启明楼605</font><br/></div>
                </td>
                <td>
                    <div id="B-2-1" class="kbcontent1">编译原理<br/><font title='周次(节次)'>1-2(周)</font><br/><font title='教室'>格物楼307</font><br/></div>
                    <div id="B-2-2" style="display: none;" class="kbcontent">形势与政策（五）<br/><font title='教师'>郑十</font><br/><font title='周次(节次)'>4-5(周)[03-04节]</font><br/><font title='教室'>藏书楼446</font><br/>---------------------<br>编译原理<br/><font title='教师'>孙七</font><br/><font title='周次(节次)'>1-2(周)[03-04节]</font><br/><font title='教室'>格物楼307</font><br/></div>
                </td>
            </tr>
            <tr>
                <th>第三大节<br/>(05,06小节)</th>
                <td>
                    <div id="C-1-1" class="kbcontent1">操作系统<br/><font title='周次(节次)'>1-4(周)</font><br/><font title='教室'>观测楼504</font><br/></div>
                    <div id="C-1-2" style="display: none;" class="kbcontent">形势与政策（五）<br/><font title='教师'>郑十</font><br/><font title='周次(节次)'>4-5(周)[05-06节]</font><br/><font title='教室'>藏书楼446</font><br/>---------------------<br>操作系统<br/><font title='教师'>赵六</font><br/><font title='周次(节次)'>1-4(周)[05-06节]</font><br/><font title='教室'>观测楼504</font><br/></div>
                </td>
                <td>
                    <div id="C-2-1" class="kbcontent1">&nbsp;</div>
                    <div id="C-2-2" style="display: none;" class="kbcontent">&nbsp;</div>
                </td>
            </tr>
            <tr>
                <th>备注:</th>
                <td colspan="7">专业见习（二） 王五 1-16周;</td>
            </tr>
        </table>
        </body></html>
    """.trimIndent()

    /** 中转站契约里的一条课程：与上面的 HTML 逐条对应。 */
    private data class Row(
        val weeks: List<Int>,
        val name: String,
        val group: String,
        val teacher: String,
        val location: String,
        val weekday: Weekday,
        val bigSection: Int,
    ) {
        fun toDto() = CourseDto(
            name = name,
            location = location,
            teacher = teacher,
            group = group,
            weekday = weekday.value,
            bigSection = bigSection,
        )
    }

    private val rows = listOf(
        // 尾随空格：后端原样转发上游文本时最常见的脏数据，客户端要去掉才能和直连对上
        Row(listOf(1, 2, 3, 4), "计算机组成原理", "", "李四", "启明楼605 ", Weekday.MONDAY, 1),
        Row(listOf(1, 2, 3, 4), "计算机组成原理", "", "李四", "启明楼605", Weekday.MONDAY, 2),
        // 全角括号：分组的外层括号两条来源都要剥掉
        Row(listOf(2, 3, 4, 5), "计算机组成原理", "（分组01）", "李四", "格物楼504", Weekday.TUESDAY, 1),
        Row(listOf(4, 5), "形势与政策（五）", "", "郑十", "藏书楼446", Weekday.TUESDAY, 2),
        Row(listOf(1, 2), "编译原理", "", "孙七", "格物楼307", Weekday.TUESDAY, 2),
        Row(listOf(4, 5), "形势与政策（五）", "", "郑十", "藏书楼446", Weekday.MONDAY, 3),
        Row(listOf(1, 2, 3, 4), "操作系统", "", "赵六", "观测楼504", Weekday.MONDAY, 3),
    )

    /**
     * 把 [rows] 展开成中转站响应。
     *
     * 周次倒序、每周内的课程也倒序下发，用来证明映射结果不依赖后端数组的顺序。
     */
    private fun backendSchedule(declaredTotalWeeks: Int): Schedule = ScheduleResponseDto(
        totalWeeks = declaredTotalWeeks,
        weeks = (TOTAL_WEEKS downTo 1).map { week ->
            WeekDto(
                weekNumber = week,
                courses = rows.filter { week in it.weeks }.map { it.toDto() }.reversed(),
            )
        },
    ).toSchedule()

    private val directSchedule = ScheduleHtmlParser.parse(html)

    @Test
    fun `both sources yield the same schedule down to the synthesized ids`() {
        assertTrue("直连解析结果不该是空的", directSchedule.courseCount > 0)
        assertEquals(directSchedule, backendSchedule(TOTAL_WEEKS))
    }

    @Test
    fun `both sources agree when the backend leaves totalWeeks out`() {
        // totalWeeks 缺失时客户端退化成「有课的最大周次」，与直连解析器同口径
        assertEquals(directSchedule, backendSchedule(declaredTotalWeeks = 0))
    }

    @Test
    fun `courses stacked in one cell survive on both sources`() {
        // 第 4 周周一第三大节同时有「形势与政策（五）」与「操作系统」：
        // 旧的中转映射按 (weekday, bigSection) 去重，会静默丢掉其中一门。
        val direct = directSchedule.week(4)!!.courses.filter { it.weekday == Weekday.MONDAY && it.bigSection == 3 }
        val backend = backendSchedule(TOTAL_WEEKS).week(4)!!.courses
            .filter { it.weekday == Weekday.MONDAY && it.bigSection == 3 }

        assertEquals(2, direct.size)
        assertNotNull(direct.find { it.name == "形势与政策（五）" })
        assertNotNull(direct.find { it.name == "操作系统" })
        assertEquals(direct, backend)
    }

    @Test
    fun `the group label reaches the domain model on both sources`() {
        val backend = backendSchedule(TOTAL_WEEKS).week(2)!!.courses
            .single { it.weekday == Weekday.TUESDAY && it.bigSection == 1 }
        val direct = directSchedule.week(2)!!.courses
            .single { it.weekday == Weekday.TUESDAY && it.bigSection == 1 }

        assertEquals("分组01", backend.group)
        assertEquals(direct, backend)
    }

    private companion object {
        const val TOTAL_WEEKS = 5
    }
}
