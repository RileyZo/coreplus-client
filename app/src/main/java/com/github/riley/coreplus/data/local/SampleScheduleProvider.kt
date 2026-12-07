package com.github.riley.coreplus.data.local

import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.model.WeeklySchedule
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 示例课表数据。
 *
 * 后端尚未就绪时，用于验证表格 UI 是否正确：连课合并、时间轴对齐、周切换、未缓存周的回退提示。
 * 入口在顶部溢出菜单，**仅 debug 构建可见**（由 UI 层用 `BuildConfig.DEBUG` 门控）。
 *
 * 后端接上之后，用同一批数据可以直接对照排查两边渲染差异。
 *
 * 覆盖的场景：
 * - 周一第 1、2 大节：两节连课（`计算机组成原理`），且在**错峰楼栋**（弘毅楼）——
 *   合并块跨到第 2 大节，应带「错峰下课」标签
 * - 周三第 2 大节：单节且在错峰楼栋（尚美楼）——最常见的错峰形态
 * - 周五第 2 大节：单节但**不在**错峰楼栋（启明楼），作为对照组，不应带标签
 * - 周二第 3、4 大节：两节连课（`数据结构`）
 * - 周四第 1、5 大节：同一天但不相邻，**不应**合并
 * - 周五第 3 大节：同一位教师（李四）的另一门课，**不应**与周一的课合并
 * - 第 2 周比第 1 周少两门课，用于观察周切换后的差异
 * - 周六、周日无课
 * - `totalWeeks = 2` 且周 1、2 连续无缺口，与真实拉取结果一样不存在「未缓存的周」
 */
@Singleton
class SampleScheduleProvider @Inject constructor() {

    /** 生成示例课表。 */
    fun schedule(): Schedule = Schedule(
        totalWeeks = TOTAL_WEEKS,
        weeks = listOf(week1(), week2()),
    )

    private fun week1() = WeeklySchedule(
        weekNumber = 1,
        courses = listOf(
            course("mock-1001", 1, "计算机组成原理", "弘毅楼605", "李四", Weekday.MONDAY, 1),
            course("mock-1002", 1, "计算机组成原理", "弘毅楼605", "李四", Weekday.MONDAY, 2),
            course("mock-1003", 1, "大学体育", "体育馆", "王五", Weekday.MONDAY, 4),
            course("mock-1004", 1, "高等数学（上）", "主楼301", "赵六", Weekday.TUESDAY, 1),
            course("mock-1005", 1, "数据结构", "启明楼402", "孙七", Weekday.TUESDAY, 3),
            course("mock-1006", 1, "数据结构", "启明楼402", "孙七", Weekday.TUESDAY, 4),
            course("mock-1007", 1, "线性代数", "尚美楼205", "周八", Weekday.WEDNESDAY, 2),
            course("mock-1008", 1, "大学英语（三）", "外语楼110", "吴九", Weekday.THURSDAY, 1),
            course("mock-1009", 1, "形势与政策", "报告厅", "郑十", Weekday.THURSDAY, 5),
            course("mock-1010", 1, "操作系统", "启明楼603", "李四", Weekday.FRIDAY, 3),
            course("mock-1011", 1, "概率论", "启明楼101", "钱十一", Weekday.FRIDAY, 2),
        ),
    )

    private fun week2() = WeeklySchedule(
        weekNumber = 2,
        courses = listOf(
            course("mock-2001", 2, "计算机组成原理", "弘毅楼605", "李四", Weekday.MONDAY, 1),
            course("mock-2002", 2, "计算机组成原理", "弘毅楼605", "李四", Weekday.MONDAY, 2),
            course("mock-2003", 2, "高等数学（上）", "主楼301", "赵六", Weekday.TUESDAY, 1),
            course("mock-2004", 2, "数据结构", "启明楼402", "孙七", Weekday.TUESDAY, 3),
            course("mock-2005", 2, "数据结构", "启明楼402", "孙七", Weekday.TUESDAY, 4),
            course("mock-2006", 2, "线性代数", "尚美楼205", "周八", Weekday.WEDNESDAY, 2),
            course("mock-2007", 2, "大学英语（三）", "外语楼110", "吴九", Weekday.THURSDAY, 1),
            course("mock-2008", 2, "计算机网络", "启明楼601", "钱十一", Weekday.FRIDAY, 3),
        ),
    )

    @Suppress("LongParameterList") // 示例数据构造器，参数即字段，不对外暴露
    private fun course(
        id: String,
        week: Int,
        name: String,
        location: String,
        teacher: String,
        weekday: Weekday,
        bigSection: Int,
    ) = Course(
        id = id,
        name = name,
        location = location,
        teacher = teacher,
        week = week,
        weekday = weekday,
        bigSection = bigSection,
    )

    private companion object {
        const val TOTAL_WEEKS = 2
    }
}
