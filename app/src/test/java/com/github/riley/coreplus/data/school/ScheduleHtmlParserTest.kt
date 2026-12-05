package com.github.riley.coreplus.data.school

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.model.Weekday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ScheduleHtmlParser] 的单元测试。
 *
 * 主数据源是**入库的脱敏夹具** `app/src/test/resources/fixtures/schedule_example.html`：
 * 上游课表页面去掉无关内容、并把课程名 / 教师 / 楼名换成占位符之后的版本，页面骨架
 * （30 项周次下拉框、6 个课程行 × 周一~周日、叠放格、备注行、紧随其后的
 * `#dataTables` 无课表课程表）与真实响应一致。未经删减的原始页面含真实个人信息，
 * 只存本机、不入库，本文件不读它 —— 所以每条用例在任何 clone 与 CI 上都会真正执行，
 * 不再有「本机没夹具就跳过」的 assumeTrue。
 *
 * 夹具表达不了的形态才用最小合成 HTML（见 [minimalPage]）：
 * 周次下拉框与课程范围错位（夹具的下拉框恒为 30 项）、以及整周无课的断档
 * （夹具里 1..16 周周周有课）。
 *
 * ## 夹具的 timetable 骨架（s = 大节 = 行号；「课程 周次 教室」，空列省略）
 *
 * ```text
 * s1  周一 A 1-3,6-12 A楼101 | 周二 B 1-4,6-16 B楼307 | 周三 A 1-12 A楼101
 *     周四 C 1-3,5-10 C楼607 | 周五 B 9-16 B楼406(1)
 * s2  周二 D 13-14 D楼101 | 周三 C 11-14 C楼604 | 周四 E 1-3,5-12 E楼504
 * s3  周一 [D 13-14 D楼446 ‖ E 1-4,6-12 E楼504]   <- 一格叠两门课
 *     周三 C 1-4,6-10 E楼504 | 周五 A(分组01) 6-9,11-14 A楼504 | 周日 B 2 B楼307
 * s4  周二 A 7 B楼307
 * s5  整行空格子
 * s6  整行空格子
 * 备注行  测试备注课程 教师X 1-16周; …   <- 行内没有 div，不算大节
 * ```
 *
 * 课程 A~E 的教师依次是教师甲~教师戊；教室一律取 `title='教室'`，同一格子里还埋着
 * `title='教学楼'`（【A楼】）、`通知单编号`、学时等干扰字段。`[X ‖ Y]` 表示门课之间用
 * 一行 `----------` 分隔线隔开。
 */
class ScheduleHtmlParserTest {

    /** 按「周 + 星期 + 大节」取课，取不到返回 null，便于断言。 */
    private fun courseAt(week: Int, weekday: Weekday, bigSection: Int): Course? =
        schedule.week(week)?.courseAt(weekday, bigSection)

    /** 某一周里指定名称的全部课程（跨星期与大节）。 */
    private fun coursesNamed(week: Int, name: String): List<Course> =
        schedule.week(week)!!.courses.filter { it.name == name }

    /** 整学期解析出的全部课程名，用于确认某些内容压根没被当成课程。 */
    private val allNames: List<String> get() = schedule.weeks.flatMap { it.courses }.map { it.name }.distinct()

    // region 整页形态：真实页面的骨架能否被完整吃下

    @Test
    fun `the real page ignores its 30 week selector and follows the courses`() {
        // 页面顶部的 `select#zc` 看着像学期总周数的来源，但解析器**刻意不读**它
        // （实测与学期长短无关、恒为 30）。下面这条用例钉住这个决定，
        // 免得以后有人把它「修」回去：夹具下拉框列到第 30 周，课程只排到第 16 周。
        assertTrue("夹具应保留 30 项周次下拉框", fixtureHtml.contains("id=\"zc\""))
        assertTrue("夹具应保留第 30 周这个选项", fixtureHtml.contains("第30周"))

        assertEquals(16, schedule.totalWeeks)
        assertEquals("教学周内每周都要有一条记录", (1..16).toList(), schedule.weeks.map { it.weekNumber })
    }

    @Test
    fun `exam weeks are not invented beyond the last course week`() {
        // 考试周没课、也不出现在任何周次范围里，缓存不该有第 17 周。
        // 让它在周次选择器里可见是展示层的职责（WeekCalculator.visibleWeekUpperBound），
        // 解析器只负责忠实于课表数据。
        assertNull("第 17 周不该凭空造出来", schedule.week(17))
        assertNull(schedule.week(30))
    }

    @Test
    fun `every course on the page survives into the cache`() {
        // 数字来自本文件开头的骨架表逐格展开的结果，整页改版或解析漏格时这条会先响起来。
        assertEquals(103, schedule.courseCount)
        assertEquals(7, schedule.week(1)!!.courses.size)
        assertEquals(6, schedule.week(13)!!.courses.size)
        assertEquals("第 16 周只剩两节测试课程B", 2, schedule.week(16)!!.courses.size)
    }

    @Test
    fun `the remark row and the no-timetable course table produce no courses`() {
        // 「备注:」行在 timetable 内但没有课程 div，大节序号靠 div 判定才不会把它算成第七大节；
        // `#dataTables`（无课表课程）是 timetable 之后的另一张表，压根不在选取范围内。
        assertTrue("备注行不该产出课程：$allNames", allNames.none { it.contains("备注") })
        assertTrue("无课表课程表不该产出课程：$allNames", allNames.none { it.contains("无课表") })
        assertFalse("备注行里的教师不该混进来", schedule.weeks.flatMap { it.courses }.any { it.teacher == "教师X" })
    }

    @Test
    fun `big section index follows course rows and ignores the header row`() {
        // 第四大节（第 4 个课程行）周二排了「测试课程A 7(周)」：它必须是大节 4，
        // 表头行不算大节，否则整表的大节号会集体错位一格。
        val bigSection4 = courseAt(7, Weekday.TUESDAY, 4)
        assertNotNull("第四大节周二第 7 周应有课", bigSection4)
        assertEquals("测试课程A", bigSection4!!.name)
        assertEquals(4, bigSection4.bigSection)

        // 第五、六大节整行都是空格子，不产生课程，因此最大大节号就是 4
        assertTrue(
            "不该出现比第四大节更大的编号",
            schedule.weeks.flatMap { it.courses }.none { it.bigSection > 4 },
        )
    }

    // endregion

    // region 单元格结构：叠放格、分组、空格子

    @Test
    fun `stacked cell keeps both courses with their own teacher and room`() {
        // 周一第三大节一格叠两门课：测试课程D（13-14 周）+ 测试课程E（1-4,6-12 周）
        val atWeek8 = courseAt(8, Weekday.MONDAY, 3)
        assertNotNull("第 8 周周一第三大节应有课", atWeek8)
        assertEquals("测试课程E", atWeek8!!.name)
        assertEquals("教师戊", atWeek8.teacher)
        assertEquals("E楼504", atWeek8.location)

        val atWeek13 = courseAt(13, Weekday.MONDAY, 3)
        assertNotNull("第 13 周周一第三大节应有课", atWeek13)
        assertEquals("测试课程D", atWeek13!!.name)
        assertEquals("教师丁", atWeek13.teacher)
        assertEquals("D楼446", atWeek13.location)
    }

    @Test
    fun `stacked cell does not leak a course into the other course's weeks`() {
        // 回归：修复前名称取第一段、教师/教室/周次被最后一段覆盖，
        // 于是第 8 周会冒出「测试课程D / 教师戊 / E楼504」这门不存在的课。
        assertTrue("第 8 周不该出现测试课程D", coursesNamed(8, "测试课程D").isEmpty())
        assertTrue("第 13 周不该出现测试课程E", coursesNamed(13, "测试课程E").isEmpty())
    }

    @Test
    fun `single course cell prefers the detail div so teacher is present`() {
        // kbcontent1（缩略）里没有教师，kbcontent（详情）里才有；取到教师即说明用的是详情 div。
        val course = courseAt(1, Weekday.MONDAY, 1)
        assertNotNull(course)
        assertEquals("测试课程A", course!!.name)
        assertEquals("教师甲", course.teacher)
        assertEquals("A楼101", course.location)
        // 教室取 title='教室'，不是同格里的 title='教学楼'（【A楼】）
        assertFalse("教学楼不该被当成教室", course.location.contains("【"))
        // 隐藏的学时 / 通知单编号 font 不该被当成课程名或教师
        assertTrue(allNames.none { it.contains("通知单") || it.contains("讲课") })
    }

    @Test
    fun `empty cells produce no courses`() {
        assertTrue(schedule.weeks.flatMap { it.courses }.none { it.name.isBlank() })
        assertNull(courseAt(1, Weekday.MONDAY, 2))     // 第二大节周一是空格子
        assertNull(courseAt(1, Weekday.FRIDAY, 2))     // 第二大节周五是空格子
        assertTrue(
            "周六整列没有课",
            schedule.weeks.flatMap { it.courses }.none { it.weekday == Weekday.SATURDAY },
        )
    }

    @Test
    fun `group label is captured as its own field, not folded into the name`() {
        // 周五第三大节：`测试课程A<br/>(分组01)<br/>…`，6-9,11-14 周
        val lab = courseAt(6, Weekday.FRIDAY, 3)
        assertNotNull("6-9,11-14 应覆盖第 6 周", lab)
        assertEquals("测试课程A", lab!!.name)
        assertEquals("分组01", lab.group)
        assertEquals("教师甲", lab.teacher)
        assertEquals("A楼504", lab.location)
    }

    @Test
    fun `a grouped course only appears inside its own week range`() {
        // 第 10 周落在 6-9 与 11-14 之间，这一格该周是空的
        assertNull(courseAt(10, Weekday.FRIDAY, 3))
        assertNotNull(courseAt(11, Weekday.FRIDAY, 3))
    }

    @Test
    fun `courses without a group keep an empty group so they stay mergeable`() {
        assertEquals("", courseAt(1, Weekday.MONDAY, 1)?.group)
    }

    @Test
    fun `grouped and ungrouped sessions of the same course are distinct records`() {
        // 同名「测试课程A」：周一第一大节的讲评课与周五第三大节的分组实验课必须能共存
        val lecture = courseAt(6, Weekday.MONDAY, 1)!!
        val lab = courseAt(6, Weekday.FRIDAY, 3)!!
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

    // endregion

    // region 周次范围

    @Test
    fun `single week ranges resolve to that week only`() {
        // 周日第三大节「测试课程B 2(周)」与周二第四大节「测试课程A 7(周)」都是单周写法
        assertEquals("测试课程B", courseAt(2, Weekday.SUNDAY, 3)?.name)
        assertNull(courseAt(1, Weekday.SUNDAY, 3))
        assertNull(courseAt(3, Weekday.SUNDAY, 3))
        assertNotNull(courseAt(7, Weekday.TUESDAY, 4))
        assertNull(courseAt(8, Weekday.TUESDAY, 4))
    }

    @Test
    fun `a gap inside a comma separated range yields no course that week`() {
        // 周四第一大节 1-3,5-10：第 4 周在断档里
        assertNull(courseAt(4, Weekday.THURSDAY, 1))
        assertNotNull(courseAt(5, Weekday.THURSDAY, 1))
        assertNotNull(courseAt(3, Weekday.THURSDAY, 1))
        assertNull("第 11 周已越过 1-3,5-10 的上界", courseAt(11, Weekday.THURSDAY, 1))
    }

    @Test
    fun `a week selector shorter than the courses does not trim them`() {
        // 下拉框只有 10 周（页面改版或被过滤），但课程排到了第 16 周 → 一律按课程数据
        val parsed = ScheduleHtmlParser.parse(minimalPage("1-16(周)", weekOptionCount = 10))

        assertEquals(16, parsed.totalWeeks)
        assertNotNull("第 16 周的课程不能因为下拉框变小而消失", parsed.week(16))
    }

    @Test
    fun `a week selector longer than the courses does not invent weeks`() {
        val parsed = ScheduleHtmlParser.parse(minimalPage("1-16(周)", weekOptionCount = 30))

        assertEquals(16, parsed.totalWeeks)
        assertEquals((1..16).toList(), parsed.weeks.map { it.weekNumber })
        assertNull(parsed.week(17))
    }

    @Test
    fun `a week with no courses at all is still emitted as an empty record`() {
        // 夹具里 1..16 周周周有课，断档整周无课的形态只能合成：
        // 第 4 周必须是「有记录但没课」，否则缓存里会缺一条，与 Schedule 的整体覆盖语义冲突。
        val parsed = ScheduleHtmlParser.parse(minimalPage("1-3,5-6(周)"))

        assertEquals((1..6).toList(), parsed.weeks.map { it.weekNumber })
        assertTrue("第 4 周是无课教学周，不能当成缺失周", parsed.week(4)!!.isEmpty)
        assertFalse("第 3 周有课", parsed.week(3)!!.isEmpty)
    }

    // endregion

    // region 非课表页面

    @Test
    fun `a login page coming back instead of the timetable is rejected`() {
        // 会话过期时教务系统会把登录页当课表返回（登录失败页），或者把门户首页
        // （登录成功页）留在会话里。两种都不是课表，解析器必须明确报错，
        // 让上层走「重新登录 / 保留旧缓存」，而不是静默产出一张空课表。
        listOf(LOGIN_FAILURE_FIXTURE, LOGIN_SUCCESS_FIXTURE).forEach { path ->
            val error = assertThrows(
                "夹具 $path 不是课表页，解析应当失败",
                IllegalArgumentException::class.java,
            ) { ScheduleHtmlParser.parse(readResource(path)) }

            assertTrue("报错要指出缺 timetable：${error.message}", error.message!!.contains("timetable"))
        }
    }

    // endregion

    /**
     * 最小课表页面：周一第一大节一门「测试课程A / 教师甲 / A楼101」，
     * 周次范围由 [weekRange] 决定，顶部可选地放一个 [weekOptionCount] 项的 `select#zc`。
     *
     * 只用于夹具表达不了的形态（下拉框长度与课程范围错位、整周无课）；
     * 凡真实页面已有的结构，一律直接跑夹具。
     */
    private fun minimalPage(weekRange: String, weekOptionCount: Int? = null): String = buildString {
        append("<html><body><table id=\"timetable\">")
        append("<tr><th></th><th>星期一</th></tr>")
        append("<tr><th>第一大节</th><td>")
        append("<div class=\"kbcontent1\">测试课程A<br/><font title='周次(节次)'>$weekRange</font><br/><font title='教室'>A楼101</font><br/></div>")
        append("<div class=\"kbcontent\">测试课程A<br/><font title='教师'>教师甲</font>")
        append("<br/><font title='周次(节次)'>$weekRange[01-02节]</font><br/><font title='教室'>A楼101</font><br/></div>")
        append("</td></tr></table>")
        weekOptionCount?.let { count ->
            append("<select name=\"zc\" id=\"zc\"><option value=\"\">(全部)</option>")
            for (week in 1..count) append("<option value=\"$week\">第${week}周</option>")
            append("</select>")
        }
        append("</body></html>")
    }

    private companion object {
        /** 脱敏后的上游课表完整页面，位于 `app/src/test/resources/` 下。 */
        const val SCHEDULE_FIXTURE = "fixtures/schedule_example.html"

        /** 登录失败页（会话过期时会被当成课表返回）。 */
        const val LOGIN_FAILURE_FIXTURE = "fixtures/login_failure_example.html"

        /** 登录成功页 / 门户首页（同样不是课表）。 */
        const val LOGIN_SUCCESS_FIXTURE = "fixtures/login_success_example.html"

        /** 夹具原文。 */
        val fixtureHtml: String = readResource(SCHEDULE_FIXTURE)

        /** 夹具的解析结果：整页只解析一次，各用例取不同切面断言。 */
        val schedule: Schedule = ScheduleHtmlParser.parse(fixtureHtml)

        /**
         * 从 classpath 读夹具文本。
         *
         * 显式按 UTF-8 解码：Gradle 测试 JVM 的 `file.encoding` 在中文 Windows 上未必是 UTF-8，
         * 用平台默认编码读会把课程名读成乱码。
         */
        fun readResource(path: String): String {
            val stream = checkNotNull(ScheduleHtmlParserTest::class.java.classLoader?.getResourceAsStream(path)) {
                "缺少测试夹具 $path：它应在 app/src/test/resources/ 下并与仓库一起入库"
            }
            return stream.use { it.readBytes().toString(Charsets.UTF_8) }
        }
    }
}
