package com.github.riley.coreplus.data.school

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.Weekday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * [ScheduleHtmlParser] 的单元测试。
 *
 * 夹具是上游课表页面结构的骨架（未经删减的原始页面只存本机、不入库，
 * 见本文件末尾「上游完整页面」一节），保留三个关键结构：
 * 1. 每个格子有 `kbcontent1`（缩略，无教师）、`kbcontent`（详情，有教师）、`kbcontent`（空）三个 div；
 * 2. 同一格子用 `----------` 分隔线叠放多门课；
 * 3. 表格末尾有一行不含 div 的「备注:」行。
 */
class ScheduleHtmlParserTest {

    /**
     * 周一第三大节是「形势与政策（五）13-14 周」+「操作系统 1-4,6-12 周」两门课，
     * 其余格子各一门课或为空。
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
                    <input type="hidden" name="jx0415zbdiv_1" value="A-1-1">
                    <div id="A-1-1" class="kbcontent1">计算机组成原理<br/><font title='周次(节次)'>1-3,6-12(周)</font><br/><font title='教室'>启明楼605</font><br/></div>
                    <div id="A-1-2" style="display: none;" class="kbcontent">计算机组成原理<br/><font title='教师'>李四</font><br/><font title='周次(节次)'>1-3,6-12(周)[01-02节]</font><br/><font title='教学楼' name='jxlmc' style='display:none;'>【启明楼】</font><font title='教室'>启明楼605</font><br/><font name='xsks' style='display:none;'>(讲课:48)<br/></font></div>
                    <div id="A-1-4" style="display:none;" class="kbcontent"></div>
                </td>
                <td>
                    <div id="A-2-1" class="kbcontent1">计算机组成原理<br/>(分组01)<br/><font title='周次(节次)'>6-9,11-14(周)</font><br/><font title='教室'>格物楼504</font><br/></div>
                    <div id="A-2-2" style="display: none;" class="kbcontent">计算机组成原理<br/>(分组01)<br/><font title='教师'>李四</font><br/><font title='周次(节次)'>6-9,11-14(周)[01-02节]</font><br/><font title='教室'>格物楼504</font><br/></div>
                    <div id="A-2-4" style="display:none;" class="kbcontent"></div>
                </td>
            </tr>
            <tr>
                <th>第二大节<br/>(03,04小节)</th>
                <td>
                    <div id="B-1-1" class="kbcontent1">&nbsp;</div>
                    <div id="B-1-2" style="display: none;" class="kbcontent">&nbsp;</div>
                    <div id="B-1-4" style="display:none;" class="kbcontent"></div>
                </td>
                <td>
                    <div id="B-2-1" class="kbcontent1">编译原理<br/><font title='周次(节次)'>1-4,6-16(周)</font><br/><font title='教室'>格物楼307</font><br/></div>
                    <div id="B-2-2" style="display: none;" class="kbcontent">编译原理<br/><font title='教师'>孙七</font><br/><font title='周次(节次)'>1-4,6-16(周)[03-04节]</font><br/><font title='教室'>格物楼307</font><br/></div>
                    <div id="B-2-4" style="display:none;" class="kbcontent"></div>
                </td>
            </tr>
            <tr>
                <th>第三大节<br/>(05,06小节)</th>
                <td>
                    <div id="C-1-1" class="kbcontent1">形势与政策（五）<br/><font title='周次(节次)'>13-14(周)</font><br/><font title='教室'>藏书楼446</font><br/>----------------------<br>操作系统<br/><font title='周次(节次)'>1-4,6-12(周)</font><br/><font title='教室'>观测楼504</font><br/></div>
                    <div id="C-1-2" style="display: none;" class="kbcontent">形势与政策（五）<br/><font title='教师'>郑十</font><br/><font title='周次(节次)'>13-14(周)[05-06节]</font><br/><font title='教室'>藏书楼446</font><br/><font name='tzdbh' style='display:none;' title='通知单编号'>通知单编号：0000000000000</font><br/>---------------------<br>操作系统<br/><font title='教师'>赵六</font><br/><font title='周次(节次)'>1-4,6-12(周)[05-06节]</font><br/><font title='教室'>观测楼504</font><br/></div>
                    <div id="C-1-4" style="display:none;" class="kbcontent"></div>
                </td>
                <td>
                    <div id="C-2-1" class="kbcontent1">人工智能<br/><font title='周次(节次)'>1-4,6-10(周)</font><br/><font title='教室'>观测楼504</font><br/></div>
                    <div id="C-2-2" style="display: none;" class="kbcontent">人工智能<br/><font title='教师'>钱十一</font><br/><font title='周次(节次)'>1-4,6-10(周)[05-06节]</font><br/><font title='教室'>观测楼504</font><br/></div>
                    <div id="C-2-4" style="display:none;" class="kbcontent"></div>
                </td>
            </tr>
            <tr>
                <th>备注:</th>
                <td colspan="7">专业见习（二） 王五 1-16周;操作系统课程设计 周八 1-16周;</td>
            </tr>
        </table>
        </body></html>
    """.trimIndent()

    private val schedule = ScheduleHtmlParser.parse(html)

    /** 按「周 + 星期 + 大节」取课，取不到返回 null，便于断言。 */
    private fun courseAt(week: Int, weekday: Weekday, bigSection: Int): Course? =
        schedule.week(week)?.courseAt(weekday, bigSection)

    /**
     * 把「周次」下拉框拼回夹具。
     *
     * 夹具只截了表格部分，上游页面在表格上方还有 `select#zc`。
     * 它看着像学期总周数的来源，但解析器**刻意不读**它（实测与学期长短无关、恒为 30），
     * 下面这几条用例就是为了钉住这个决定，免得以后有人把它「修」回去。
     */
    private fun htmlWithWeekSelector(optionCount: Int): String {
        val options = buildString {
            append("<option value=\"\">(全部)</option>")
            for (week in 1..optionCount) {
                append("<option value=\"$week\">第${week}周</option>")
            }
        }
        return html.replace(
            "</body></html>",
            "<select name=\"zc\" id=\"zc\">$options</select></body></html>",
        )
    }

    @Test
    fun `the week selector is ignored because it is a school-wide constant`() {
        // 下拉框列到第 25 周，但课程只上到第 16 周：总周数跟着课程走，不跟着下拉框走
        val parsed = ScheduleHtmlParser.parse(htmlWithWeekSelector(25))

        assertEquals(16, parsed.totalWeeks)
        assertEquals((1..16).toList(), parsed.weeks.map { it.weekNumber })
    }

    @Test
    fun `weeks are not invented beyond the last course week`() {
        // 考试周没课、也不出现在任何周次范围里，缓存不该有第 17 周。
        // 让它在周次选择器里可见是展示层的职责（WeekCalculator.visibleWeekUpperBound），
        // 解析器只负责忠实于课表数据。
        val parsed = ScheduleHtmlParser.parse(htmlWithWeekSelector(30))

        assertNull("第 17 周不该凭空造出来", parsed.week(17))
        assertNull(parsed.week(30))
    }

    @Test
    fun `a shorter week selector does not trim the parsed courses`() {
        // 下拉框只有 10 周（页面改版或被过滤），但课程排到了第 16 周 → 一律按课程数据
        val parsed = ScheduleHtmlParser.parse(htmlWithWeekSelector(10))

        assertEquals(16, parsed.totalWeeks)
        assertNotNull("第 16 周的课程不能因为下拉框变小而消失", parsed.week(16))
    }

    @Test
    fun `total weeks come from the widest course range`() {
        // 夹具本身没有 select#zc，结果与带上下拉框时一致
        assertEquals(16, schedule.totalWeeks)
    }

    @Test
    fun `stacked cell keeps both courses with their own teacher and room`() {
        // 第 8 周：只有「操作系统」在 1-4,6-12 范围内
        val operating = courseAt(8, Weekday.MONDAY, 3)
        assertNotNull("第 8 周周一第三大节应有课", operating)
        assertEquals("操作系统", operating!!.name)
        assertEquals("赵六", operating.teacher)
        assertEquals("观测楼504", operating.location)

        // 第 13 周：只有「形势与政策（五）」在 13-14 范围内
        val politics = courseAt(13, Weekday.MONDAY, 3)
        assertNotNull("第 13 周周一第三大节应有课", politics)
        assertEquals("形势与政策（五）", politics!!.name)
        assertEquals("郑十", politics.teacher)
        assertEquals("藏书楼446", politics.location)
    }

    @Test
    fun `stacked cell does not leak a course into the other course's weeks`() {
        // 回归：修复前名称取第一段、教师/教室/周次被最后一段覆盖，
        // 于是第 8 周会冒出「形势与政策（五）/ 赵六 / 观测楼504」这门不存在的课。
        assertNull(courseAt(8, Weekday.MONDAY, 3)?.takeIf { it.name.startsWith("形势与政策") })
        assertTrue(
            "第 8 周不该出现形势与政策",
            schedule.week(8)!!.courses.none { it.name.startsWith("形势与政策") },
        )
        assertTrue(
            "第 13 周不该出现操作系统",
            schedule.week(13)!!.courses.none { it.name == "操作系统" },
        )
        assertTrue(
            "第 5 周在 1-4,6-12 的断档里，不该出现操作系统",
            schedule.week(5)!!.courses.none { it.name == "操作系统" },
        )
    }

    @Test
    fun `single course cell prefers the detail div so teacher is present`() {
        val course = courseAt(1, Weekday.MONDAY, 1)
        assertNotNull(course)
        assertEquals("计算机组成原理", course!!.name)
        assertEquals("李四", course.teacher)
        assertEquals("启明楼605", course.location)
    }

    @Test
    fun `big section index follows course rows and ignores header and remark rows`() {
        assertEquals("编译原理", courseAt(1, Weekday.TUESDAY, 2)?.name)
        assertEquals("人工智能", courseAt(1, Weekday.TUESDAY, 3)?.name)
        // 备注行不产生课程，第 4 大节是空的
        assertNull(courseAt(1, Weekday.MONDAY, 4))
        assertTrue(schedule.week(1)!!.courses.none { it.bigSection > 3 })
    }

    @Test
    fun `empty cells produce no courses`() {
        assertTrue(schedule.week(1)!!.courses.none { it.name.isBlank() })
        assertNull(courseAt(1, Weekday.TUESDAY, 1))
        assertNull(courseAt(1, Weekday.MONDAY, 2))
    }

    @Test
    fun `group label is captured as its own field, not folded into the name`() {
        // 周二第一大节：`计算机组成原理<br/>(分组01)<br/>…`
        val lab = courseAt(6, Weekday.TUESDAY, 1)
        assertNotNull("6-9,11-14 应覆盖第 6 周", lab)
        assertEquals("计算机组成原理", lab!!.name)
        assertEquals("分组01", lab.group)
        assertEquals("李四", lab.teacher)
        assertEquals("格物楼504", lab.location)
    }

    @Test
    fun `courses without a group keep an empty group so they stay mergeable`() {
        assertEquals("", courseAt(1, Weekday.MONDAY, 1)?.group)
    }

    @Test
    fun `grouped and ungrouped sessions of the same course are distinct records`() {
        // 同名的讲评课（周一 s1）与分组实验课（周二 s1）必须能共存，id 不碰撞
        val lecture = courseAt(6, Weekday.MONDAY, 1)!!
        val lab = courseAt(6, Weekday.TUESDAY, 1)!!
        assertEquals(lecture.name, lab.name)
        assertNotEquals(lecture.id, lab.id)
        assertFalse(lecture.isSameCourseAs(lab))
    }

    @Test
    fun `every course id is unique within its week`() {
        schedule.weeks.forEach { week ->
            val ids = week.courses.map { it.id }
            assertEquals(
                "第 ${week.weekNumber} 周存在重复课程 id: $ids",
                ids.size,
                ids.toSet().size,
            )
        }
    }

    @Test
    fun `weeks are emitted for the full term including weeks without courses`() {
        assertEquals((1..16).toList(), schedule.weeks.map { it.weekNumber })
        // 各门课都是 `1-3,6-12` 这类跳周写法，第 5 周谁都没上到：
        // 它必须是「有记录但没课」而不是缓存里缺一条
        assertTrue("第 5 周是无课教学周，不能当成缺失周", schedule.week(5)!!.isEmpty)
        assertFalse("第 6 周有课", schedule.week(6)!!.isEmpty)
    }

    // region 上游完整页面

    /**
     * 上面的夹具都是手写骨架，这里再用一份未经删减的上游完整页面做端到端验收：
     * 它同时含有 30 个周次的下拉框与只排到第 16 周的课程，两者不一致，
     * 恰好能证明解析器没被下拉框带偏。
     *
     * 无课教学周（跳周）的实例不在这份页面里，由上面的合成夹具覆盖。
     *
     * 这份页面是上游原始响应，体积大且含真实个人信息，因此只存本机、不入库；
     * 找不到就跳过而不是判失败（新 clone 的工作区与 CI 都没有它）。
     */
    @Test
    fun `the real timetable page ignores its 30-week selector and follows the courses`() {
        val page = locateFixture()

        // 缺夹具不等于解析器坏了，跳过而不是误报失败
        assumeTrue("本地没找到夹具 $FIXTURE_NAME", page != null)

        val parsed = ScheduleHtmlParser.parse(page!!.readText())

        // 下拉框列到第 30 周，但课程只排到第 16 周 —— 必须按课程数据
        assertEquals(16, parsed.totalWeeks)
        assertEquals("教学周内每周都要有一条记录", (1..16).toList(), parsed.weeks.map { it.weekNumber })
        assertFalse("第 1 周有课", parsed.week(1)!!.isEmpty)
        assertTrue("总共有课", parsed.courseCount > 0)
        assertNull("考试周第 17 周不在缓存里，由展示层补足", parsed.week(17))
    }

    /**
     * 定位本机保存的上游完整页面。
     *
     * 存放目录因人而异，因此不写死路径：优先取 `-D$FIXTURE_PATH_PROPERTY=<文件>`，
     * 否则从模块工作目录上溯到仓库根（以 `settings.gradle.kts` 为标记），
     * 在根目录及其一级子目录里按 [FIXTURE_NAME] 查找。
     */
    private fun locateFixture(): File? {
        System.getProperty(FIXTURE_PATH_PROPERTY)?.let { return File(it).takeIf(File::isFile) }

        val root = generateSequence(File(checkNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
            ?: return null

        return sequenceOf(root)
            .plus(root.listFiles()?.filter { it.isDirectory }.orEmpty().asSequence())
            .map { File(it, FIXTURE_NAME) }
            .firstOrNull(File::isFile)
    }

    private companion object {
        /** 夹具文件名：只按文件名找，它所在的目录名不出现在本仓库。 */
        const val FIXTURE_NAME = "schedule_example.html"

        /** 覆盖夹具完整路径的 JVM 属性，供非常规目录布局或 CI 使用。 */
        const val FIXTURE_PATH_PROPERTY = "coreplus.scheduleFixture"
    }
}
