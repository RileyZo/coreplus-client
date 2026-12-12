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
 * 设计原则：**UI 层不做任何计算**。周次推导、时间计算、连课合并都已在 ViewModel
 * 里算好放进 [grid]，Composable 只负责把状态画出来。这样表格布局可以独立预览与测试。
 *
 * 技术设计文档 §6.1 要求表格与列表**共享同一个 UiState**，因此 [layout] 只是切换渲染分支，
 * 不改变其余任何字段。
 */
data class ScheduleUiState(

    /** 首次数据尚未到达。此时不渲染任何内容，避免闪一下「还没有课表」的空状态。 */
    val initializing: Boolean = true,

    /** 本地缓存的整学期课表，覆盖 `1..totalWeeks` 每一周；null 表示无缓存。 */
    val schedule: Schedule? = null,

    /**
     * 周次选择器与「本周」高亮的上界，由 ViewModel 每次派生。
     *
     * **不等于缓存里的 `Schedule.totalWeeks`**：后者只覆盖有课的教学周，
     * 而期末考试不占上课时段，所以考试周在缓存里根本没有记录。
     * 这里按学期起始日把可见范围补足到考试周（见
     * [com.github.riley.coreplus.domain.term.WeekCalculator.visibleWeekUpperBound]），
     * 超出缓存的那几周渲染为空表格，也就是「这一周真的没课」。
     */
    val weekUpperBound: Int = Schedule.FALLBACK_TOTAL_WEEKS,

    /** 用户当前选中的周次，已裁剪到合法范围。 */
    val selectedWeek: Int = 1,

    /**
     * 列表布局当前显示的是星期几，已裁剪到 [visibleDays]。
     *
     * 与 [selectedWeek] 同构：用户没选过就是今天。表格布局不需要它（七天同屏），
     * 因此这个字段只在 [layout] 为 [ScheduleLayout.LIST] 时参与渲染。
     */
    val selectedDay: Weekday = Weekday.MONDAY,

    /**
     * 实际渲染的是哪一周，用于给表头推算那一周的星期一。
     *
     * null 有两种，都该渲染成空表格：尚无缓存（此时页面走引导态），
     * 以及选中周落在考试周、缓存里没有记录。两种都不应该回退显示上一周有课的数据。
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

    /** 课表背景模式（纯色 / 图片）；默认纯色，与历史版本视觉完全一致。 */
    val backgroundMode: ScheduleBackground = ScheduleBackground.SOLID,

    /**
     * 已解码的背景图片；null 表示无图（纯色模式、尚未导入、或解码失败）。
     *
     * 解码在 ViewModel 里异步完成，不阻塞首帧：图片就绪前先按纯色画，
     * 就绪后自动重组补上。渲染条件是「模式为 IMAGE 且本字段非 null」。
     *
     * 「背景浓度」**不在**本状态里：它是拖动滑条时每帧都在变的连续值，混进快照会让
     * 整张课表跟着重新派生。它单独走 [ScheduleViewModel.backgroundDensity] 一路，
     * 只有纱罩与滑条订阅它。
     */
    val backgroundImage: ImageBitmap? = null,

    /**
     * 是否启用「错峰时间」显示（技术设计文档 §6.7）。
     *
     * 只影响 [ruler]：开启后 2-1 / 2-2 的四个时刻整体延后 15 分钟并改用提醒色。
     * 课程块上的「错峰下课」标签**不受**本开关控制，始终显示。
     */
    val staggeredTimes: Boolean = false,

    /**
     * 是否「记住账号和密码」。
     *
     * 与登录对话框底部那个复选框是**同一个持久化偏好**，两处任一改都立刻同步到另一处。
     * 这里只带开关；凭据本体在 `CredentialVault` 里，UI 状态不碰明文。
     */
    val rememberLogin: Boolean = false,

    /**
     * 已展开好的左侧时间轴，按「大节升序 → 小节原序」排列。
     *
     * 时间轴与表体定位共用这一份，行序不可能错位。错峰开关开启时第 2 大节的两行
     * 已在这里完成平移并打上 [RulerSection.staggered]，Composable 只负责画。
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

    /**
     * 显示拉取确认窗口（已登录且会话有效）。
     *
     * 与 [loginVisible] 互斥：中转站有可用会话时不再弹登录框，而是直接到这里；
     * [com.github.riley.coreplus.ui.login.FetchConfirmDialog] 展示身份与冷却倒计时。
     */
    val fetchConfirmVisible: Boolean = false,

    /** 确认窗口现在确认的是哪个目标（课表 / 成绩）。 */
    val confirmTarget: FetchTarget = FetchTarget.SCHEDULE,

    /** 会话里的姓名，后端未下发时为 null（对话框会退化为只显示学号）。 */
    val confirmName: String? = null,

    /** 会话里的学号。 */
    val confirmStudentId: String? = null,

    /**
     * 距下一次可拉取还剩多少秒，`0` = 现在就能拉。
     *
     * 由 ViewModel 每秒从会话的冷却截止时刻派生，**不是 UI 算的**：
     * 倒计时归零时状态变化会重组对话框并重新启用拉取按钮。
     */
    val confirmCooldownSeconds: Int = 0,
    val timeTableEditorVisible: Boolean = false,
    val termStartPickerVisible: Boolean = false,

    /**
     * 显示公共缓存池班级浏览对话框。
     *
     * 与 [loginVisible] 互斥：选池源不开登录框（无需登录），而是直接进这里。
     */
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

    /**
     * 按学期倒序（最新在前）的成绩分组。
     *
     * 服务端按学期升序下发，缓存保持原序；展示顺序在 ViewModel 里派生，
     * Composable 直接渲染（UI 无计算原则）。
     */
    val gradesTermsNewestFirst: List<GradeTerm> = emptyList(),

    /** 非 null 时显示成绩详情对话框。 */
    val gradeDetail: GradeCourse? = null,
) {

    /** 是否已有缓存，决定首屏显示引导态还是课表（技术设计文档 §5）。 */
    val hasCache: Boolean get() = schedule != null

    /**
     * 课表上可见的星期（受 [showWeekend] 控制）。
     *
     * 表格的列数、列表的星期下拉、「切到下一天」的环绕范围都读这里，
     * 规则只有 [Weekday.visible] 一份。
     */
    val visibleDays: List<Weekday> get() = Weekday.visible(showWeekend)

    val canGoPrevious: Boolean get() = selectedWeek > 1

    val canGoNext: Boolean get() = selectedWeek < weekUpperBound
}
