package com.github.riley.coreplus.ui.schedule

import androidx.compose.ui.graphics.ImageBitmap
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.model.FetchTarget
import com.github.riley.coreplus.domain.model.GradeCourse
import com.github.riley.coreplus.domain.model.GradeTerm
import com.github.riley.coreplus.domain.model.Grades
import com.github.riley.coreplus.domain.model.PublicClassSummary
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.model.ScheduleBackground
import com.github.riley.coreplus.domain.model.ScheduleLayout
import com.github.riley.coreplus.domain.model.TimeTable
import com.github.riley.coreplus.domain.model.TimeTableSeason
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.schedule.CourseBlock
import com.github.riley.coreplus.domain.schedule.RulerSection
import com.github.riley.coreplus.domain.schedule.ScheduleGrid
import java.time.LocalDate

/**
 * 课表主界面的完整状态。
 *
 * UI 层不做任何计算：周次推导、时间计算、连课合并均在 ViewModel 完成后放进 [grid]。
 * 表格与列表共享同一份状态，[layout] 只切换渲染分支、不改变其余任何字段。
 */
data class ScheduleUiState(

    /** 首次数据尚未到达；此时不渲染任何内容。 */
    val initializing: Boolean = true,

    /** 本地缓存的整学期课表，覆盖 `1..totalWeeks` 每一周；null 表示无缓存。 */
    val schedule: Schedule? = null,

    /**
     * 周次选择器与「本周」高亮的上界，由 ViewModel 按学期起始日每次派生，
     * 可大于缓存里的 `Schedule.totalWeeks`；超出缓存的周渲染为空表格。
     */
    val weekUpperBound: Int = Schedule.FALLBACK_TOTAL_WEEKS,

    /** 用户当前选中的周次，已裁剪到合法范围。 */
    val selectedWeek: Int = 1,

    /** 列表布局当前显示的是星期几，已裁剪到 [visibleDays]；仅在 [layout] 为 [ScheduleLayout.LIST] 时参与渲染。 */
    val selectedDay: Weekday = Weekday.MONDAY,

    /**
     * 实际渲染的那一周，用于推算表头那一周的星期一。
     * null（尚无缓存、或选中周在缓存里没有记录）时渲染空表格，不回退显示上一周有课的数据。
     */
    val displayedWeek: Int? = null,

    /** 今天是第几周；null 表示无法确定（还没开学、已放假、或未设置学期开始日期）。 */
    val currentWeek: Int? = null,

    /** 生效的学期第一周星期一：用户手动设置值，或自动推断值。 */
    val termStartDate: LocalDate? = null,

    /** [termStartDate] 是否为自动推断（用户尚未手动设置过）。 */
    val termStartIsInferred: Boolean = true,

    /** 当前生效的作息表，[grid] 中的时间由它算出。 */
    val timeTable: TimeTable? = null,

    /** 当前选中的作息表季节。 */
    val season: TimeTableSeason = TimeTableSeason.SUMMER,

    /** 布局方式：表格或列表，两者共用本状态。 */
    val layout: ScheduleLayout = ScheduleLayout.TABLE,

    /** 是否在课表中显示周末两列（周六、周日）。 */
    val showWeekend: Boolean = true,

    /** 课表背景模式（纯色 / 图片）。 */
    val backgroundMode: ScheduleBackground = ScheduleBackground.SOLID,

    /**
     * 已解码的背景图片；null 表示无图（纯色模式、尚未导入、或解码失败）。
     * 渲染条件是 [backgroundMode] 为 IMAGE 且本字段非 null；解码在 ViewModel 里异步完成，就绪前按纯色绘制。
     * 背景浓度不在本状态里，单独走 [ScheduleViewModel.backgroundDensity]，只有纱罩与滑条订阅它。
     */
    val backgroundImage: ImageBitmap? = null,

    /**
     * 是否启用「错峰时间」显示。只影响 [ruler]：开启后 2-1 / 2-2 的四个时刻整体延后 15 分钟并改用提醒色。
     * 课程块上的「错峰下课」标签不受本开关控制，始终显示。
     */
    val staggeredTimes: Boolean = false,

    /**
     * 是否「记住账号和密码」，与登录对话框底部的复选框共用同一份持久化偏好、任一处改动即同步。
     * 这里只带开关；凭据本体在 `CredentialVault` 里，UI 状态不持有明文。
     */
    val rememberLogin: Boolean = false,

    /**
     * 已展开好的左侧时间轴，按「大节升序 → 小节原序」排列，与表体定位共用同一份。
     * 开启错峰时第 2 大节的两行已在此完成平移并打上 [RulerSection.staggered]。
     */
    val ruler: List<RulerSection> = emptyList(),

    /** 已算好的表格数据（含连课合并与实时时间）。 */
    val grid: ScheduleGrid? = null,

    /** 正在向后端拉取课表。 */
    val refreshing: Boolean = false,

    /** 显示数据源选择对话框（「刷新课表」与无缓存首屏都会打开）。 */
    val dataSourcePickerVisible: Boolean = false,

    /** 显示登录表单，只有在 [dataSourcePickerVisible] 选定获取方式后才会打开。 */
    val loginVisible: Boolean = false,

    /** 显示拉取确认窗口（已登录且会话有效）；与 [loginVisible] 互斥。 */
    val fetchConfirmVisible: Boolean = false,

    /** 确认窗口现在确认的是哪个目标（课表 / 成绩）。 */
    val confirmTarget: FetchTarget = FetchTarget.SCHEDULE,

    /** 会话里的姓名，后端未下发时为 null（对话框会退化为只显示学号）。 */
    val confirmName: String? = null,

    /** 会话里的学号。 */
    val confirmStudentId: String? = null,

    /** 距下一次可拉取还剩多少秒，`0` = 现在就能拉；由 ViewModel 每秒从会话的冷却截止时刻派生，归零时重新启用拉取按钮。 */
    val confirmCooldownSeconds: Int = 0,
    val timeTableEditorVisible: Boolean = false,
    val termStartPickerVisible: Boolean = false,

    /** 显示公共缓存池班级浏览对话框；池源无需登录，与 [loginVisible] 互斥。 */
    val poolPickerVisible: Boolean = false,

    /** 班级列表请求进行中（首次加载与重试都置位）。 */
    val poolLoading: Boolean = false,

    /** 池内班级摘要，服务端原序；对话框关闭后清空。 */
    val poolItems: List<PublicClassSummary> = emptyList(),

    /** 列表加载失败时非 null，对话框内展示错误 + 重试；成功后清空。 */
    val poolError: AppError? = null,

    /** 正在导入的班级键；非 null 期间条目置灰防重复点击。 */
    val importingKey: String? = null,

    /** 非 null 时显示课程详情对话框。 */
    val detailBlock: CourseBlock? = null,

    /** 用户选择的数据源类型，用于登录和拉取课表。 */
    val pendingDataSource: DataSourceType = DataSourceType.SCHOOL_DIRECT,

    /** 本地缓存的全部学期成绩；null 表示无缓存（成绩对话框展示空态）。 */
    val grades: Grades? = null,

    /** 显示成绩对话框（溢出菜单「成绩」入口）。 */
    val gradesVisible: Boolean = false,

    /** 按学期倒序（最新在前）的成绩分组；服务端下发为升序，展示顺序在 ViewModel 里派生。 */
    val gradesTermsNewestFirst: List<GradeTerm> = emptyList(),

    /** 非 null 时显示成绩详情对话框。 */
    val gradeDetail: GradeCourse? = null,
) {

    /** 是否已有缓存，决定首屏显示引导态还是课表。 */
    val hasCache: Boolean get() = schedule != null

    /**
     * 课表上可见的星期（受 [showWeekend] 控制），规则只有 [Weekday.visible] 一份。
     * 表格的列数、列表的星期下拉、「切到下一天」的环绕范围都读这里。
     */
    val visibleDays: List<Weekday> get() = Weekday.visible(showWeekend)

    val canGoPrevious: Boolean get() = selectedWeek > 1

    val canGoNext: Boolean get() = selectedWeek < weekUpperBound
}
