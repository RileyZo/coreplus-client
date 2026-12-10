package com.github.riley.coreplus.ui.schedule

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.riley.coreplus.R
import com.github.riley.coreplus.di.DefaultDispatcher
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.model.PublicClassSummary
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.model.ScheduleLayout
import com.github.riley.coreplus.domain.model.TimeTable
import com.github.riley.coreplus.domain.model.TimeTableDefaults
import com.github.riley.coreplus.domain.model.TimeTableSeason
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.repository.PoolListResult
import com.github.riley.coreplus.domain.repository.RefreshResult
import com.github.riley.coreplus.domain.repository.AuthRepository
import com.github.riley.coreplus.domain.repository.CredentialVault
import com.github.riley.coreplus.domain.repository.ScheduleRepository
import com.github.riley.coreplus.domain.repository.SettingsRepository
import com.github.riley.coreplus.domain.repository.TimeTableRepository
import com.github.riley.coreplus.domain.schedule.CourseBlock
import com.github.riley.coreplus.domain.schedule.DaySelection
import com.github.riley.coreplus.domain.schedule.ScheduleGridBuilder
import com.github.riley.coreplus.domain.schedule.TimeRulerBuilder
import com.github.riley.coreplus.domain.term.TermStartInference
import com.github.riley.coreplus.domain.term.WeekCalculator
import com.github.riley.coreplus.ui.common.UiMessage
import com.github.riley.coreplus.ui.common.display
import com.github.riley.coreplus.ui.common.toUserMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/**
 * 课表主界面的 ViewModel。
 *
 * 技术设计文档 §5：「持有当前周次、作息表选择，暴露 UI 状态；周次切换、作息表切换、刷新等交互在此协调」。
 *
 * ## 状态来源分成两半
 *
 * - **[repositorySnapshot]**：来自四个仓库的持久化数据，用 `combine` 汇总。
 *   任何一处变化（刷新、删除课程、切换作息表、改学期起始日）都会自动重新派生 UI 状态。
 * - **[interaction]**：只由用户交互驱动的瞬时状态（选中周次、对话框可见性等）。
 *
 * 分开的好处是「点一下下一周」不必重新读任何仓库，只更新 [interaction]；
 * 而派生逻辑集中在 [buildState] 一处，两条来源怎么变都走同一条路径。
 *
 * ## 派生而非存储
 *
 * [ScheduleUiState.grid]（含连课合并与实时时间）、[ScheduleUiState.currentWeek]、
 * [ScheduleUiState.weekUpperBound]，全部在 [buildState] 里**每次重新计算**，不做缓存。
 * 这是技术设计文档 §4「不缓存计算结果，根据当前作息表实时计算」的直接体现：
 * 用户切换夏/冬作息表后，`combine` 重新发射，时间自动重算。
 *
 * ## 一次性提示走 Channel
 *
 * Snackbar 文案通过 [messages]（`Channel`）发出而不是塞进状态，
 * 避免旋转屏幕后重复弹出；`Channel` 会缓冲，因此不会像 `SharedFlow` 那样丢掉无人接收的消息。
 */
@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val scheduleRepository: ScheduleRepository,
    private val timeTableRepository: TimeTableRepository,
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    private val credentialVault: CredentialVault,
    @ApplicationContext private val context: Context,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
) : ViewModel() {

    /** 仅由用户交互驱动的状态。 */
    private data class Interaction(
        /** null 表示「跟随今天」，即自动定位到本周（技术设计文档 §6.3）。 */
        val selectedWeek: Int? = null,
        /** 列表布局看的是星期几；null 同样表示「跟随今天」（§6.1）。 */
        val selectedDay: Weekday? = null,
        val refreshing: Boolean = false,
        /** 数据源选择对话框：点「刷新课表」与无缓存首屏都会打开它。 */
        val dataSourcePickerVisible: Boolean = false,
        /** 登录表单，只有在用户选定数据源之后才会出现。 */
        val loginVisible: Boolean = false,
        val timeTableEditorVisible: Boolean = false,
        val termStartPickerVisible: Boolean = false,
        val detailBlock: CourseBlock? = null,
        /**
         * 当前生效的数据源，登录与拉取课表都用它。
         *
         * 默认直连教务系统：中转站尚未实现，且正常情况下用户都会先在对话框里选过一次。
         */
        val pendingDataSource: DataSourceType = DataSourceType.SCHOOL_DIRECT,

        // 公共缓存池浏览：选池源后不走 loginVisible，而是打开这组状态。
        // 列表数据只在对话框生命周期内存活（关闭即清空），不做持久化：
        // 池会随他人拉取随时变化，缓存旧列表反而会误导用户
        val poolPickerVisible: Boolean = false,
        val poolLoading: Boolean = false,
        val poolItems: List<PublicClassSummary> = emptyList(),
        val poolError: AppError? = null,
        val importingKey: String? = null,
    )

    /** 四个仓库汇总后的快照。 */
    private data class RepositorySnapshot(
        val schedule: Schedule?,
        val timeTables: Map<TimeTableSeason, TimeTable>,
        val season: TimeTableSeason,
        val layout: ScheduleLayout,
        val showWeekend: Boolean,
        val staggeredTimes: Boolean,
        val rememberLogin: Boolean,
        val userTermStart: LocalDate?,
    )

    /** [RepositorySnapshot] 中除两个开关之外的五个流，分开组合以避免超过 5 元的 `combine` 重载。 */
    private data class SnapshotBase(
        val schedule: Schedule?,
        val timeTables: Map<TimeTableSeason, TimeTable>,
        val season: TimeTableSeason,
        val layout: ScheduleLayout,
        val userTermStart: LocalDate?,
    )

    private val interaction = MutableStateFlow(Interaction())

    private val repositorySnapshot: Flow<RepositorySnapshot> = combine(
        combine(
            scheduleRepository.schedule,
            timeTableRepository.timeTables,
            timeTableRepository.selectedSeason,
            settingsRepository.layout,
            settingsRepository.termStartDate,
        ) { schedule, timeTables, season, layout, userTermStart ->
            SnapshotBase(schedule, timeTables, season, layout, userTermStart)
        },
        settingsRepository.showWeekend,
        settingsRepository.staggeredTimes,
        settingsRepository.rememberLogin,
    ) { base, showWeekend, staggeredTimes, rememberLogin ->
        RepositorySnapshot(
            schedule = base.schedule,
            timeTables = base.timeTables,
            season = base.season,
            layout = base.layout,
            showWeekend = showWeekend,
            staggeredTimes = staggeredTimes,
            rememberLogin = rememberLogin,
            userTermStart = base.userTermStart,
        )
    }.flowOn(defaultDispatcher)   // buildState 里要跑连课合并，放到后台线程

    val uiState: StateFlow<ScheduleUiState> =
        combine(repositorySnapshot, interaction, ::buildState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ScheduleUiState())

    private val _messages = Channel<UiMessage>(Channel.BUFFERED)
    val messages: Flow<UiMessage> = _messages.receiveAsFlow()

    /** 「是否已提示过设置学期开始日期」，用于避免每次启动都提示。 */
    private val termStartPrompted = settingsRepository.termStartPrompted
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialValue = false)

    /** 用户手动设置的学期起始日；null 表示走自动推断。 */
    private val userTermStart = settingsRepository.termStartDate
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        // 首屏判定（技术设计文档 §5）：无缓存则直接引导用户选择获取方式，不等用户点按钮。
        // 这里不直接弹登录框，因为登录表单要先确定数据源（中转站 / 直连教务系统）才能请求验证码。
        viewModelScope.launch {
            if (repositorySnapshot.first().schedule == null) {
                interaction.update { it.copy(dataSourcePickerVisible = true) }
            }
        }
    }

    // region 周次切换

    /** 选中某一周。 */
    fun selectWeek(week: Int) {
        interaction.update { it.copy(selectedWeek = week) }
    }

    fun previousWeek() {
        val target = uiState.value.selectedWeek - 1
        if (target >= 1) selectWeek(target)
    }

    fun nextWeek() {
        val state = uiState.value
        val target = state.selectedWeek + 1
        if (target <= state.weekUpperBound) selectWeek(target)
    }

    // endregion

    // region 星期切换（列表布局）

    /** 选中某个星期（列表布局顶栏下方那一行的下拉菜单）。 */
    fun selectDay(day: Weekday) {
        interaction.update { it.copy(selectedDay = day) }
    }

    /** 列表布局：切到上一天，到顶后绕到最后一天。 */
    fun previousDay() = shiftDay(-1)

    /** 列表布局：切到下一天，到底后绕回第一天。 */
    fun nextDay() = shiftDay(1)

    /**
     * 在当前可见星期里平移一天。
     *
     * 基于已经裁剪过的 [ScheduleUiState.selectedDay] 再算一次环绕，因此关掉「显示周末」
     * 后周六周日会被跳过，不会出现表格藏起周末、列表却能翻到周末的分裂。
     */
    private fun shiftDay(delta: Int) {
        val state = uiState.value
        selectDay(DaySelection.offset(state.selectedDay, delta, state.visibleDays))
    }

    // endregion

    // region 登录与刷新

    /**
     * 用户点了「刷新」，或无缓存引导态点了「获取课表」。
     *
     * 只打开数据源选择对话框，不直接弹登录框：获取方式有两种，必须由用户先选定，
     * 之后的登录表单与课表拉取都沿用所选的数据源。
     */
    fun requestRefresh() {
        interaction.update { it.copy(dataSourcePickerVisible = true) }
    }

    /** 用户取消选择获取方式。此时不产生任何网络请求。 */
    fun dismissDataSourcePicker() {
        interaction.update { it.copy(dataSourcePickerVisible = false) }
    }

    /**
     * 用户在数据源对话框里选定获取方式。
     *
     * 登录类来源（教务系统 / 中转站）：技术设计文档 §1 要求「刷新需重新登录」，
     * 因此这里**先丢弃旧 token**再弹登录框，哪怕上一个 token 理论上还在有效期内。
     * 这样就不存在「用旧 token 直接拉数据」的路径。
     *
     * 公共缓存池：**不登出、不弹登录框**，直接打开班级浏览并加载列表。
     * 选池不应该把用户在其他来源已建立的会话弄没（AuthRepository 对 PUBLIC_POOL
     * 的 logout 虽也是空操作，但这里根本不进入该路径，语义更清楚）。
     */
    fun onDataSourceSelected(source: DataSourceType) {
        if (source == DataSourceType.PUBLIC_POOL) {
            interaction.update {
                it.copy(
                    pendingDataSource = source,
                    dataSourcePickerVisible = false,
                    poolPickerVisible = true,
                )
            }
            loadPool()
            return
        }
        authRepository.logout(source)
        interaction.update {
            it.copy(
                pendingDataSource = source,
                dataSourcePickerVisible = false,
                loginVisible = true,
            )
        }
    }

    fun dismissLogin() {
        interaction.update { it.copy(loginVisible = false) }
    }

    /** 登录对话框提交成功后回调，用刚拿到的 token 拉取课表。 */
    fun onLoginSucceeded() {
        interaction.update { it.copy(loginVisible = false) }
        fetchSchedule()
    }

    private fun fetchSchedule() {
        if (interaction.value.refreshing) return
        val dataSource = interaction.value.pendingDataSource
        viewModelScope.launch {
            interaction.update { it.copy(refreshing = true) }
            try {
                when (val result = scheduleRepository.refresh(dataSource)) {
                    is RefreshResult.Failure -> onRefreshFailed(result.error, dataSource)
                    is RefreshResult.Success -> onRefreshSucceeded(result)
                }
            } finally {
                interaction.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun onRefreshFailed(error: AppError, dataSource: DataSourceType) {
        _messages.send(UiMessage(error.toUserMessage(context)))
        // token 或学校会话已失效：清掉并重新引导登录
        if (error is AppError.LoginRequired) {
            authRepository.logout(dataSource)
            interaction.update { it.copy(loginVisible = true) }
        }
    }

    /**
     * 拉取成功：整学期一次取回，不存在「部分周失败」，因此只报一条更新周数的提示。
     */
    private suspend fun onRefreshSucceeded(result: RefreshResult.Success) {
        _messages.send(
            UiMessage(context.getString(R.string.notice_refresh_success, result.schedule.totalWeeks)),
        )
        maybePromptTermStart()
    }

    /**
     * 首次拿到课表、且用户从未设置过学期起始日时，提示一次。
     *
     * 用带按钮的 Snackbar 而不是对话框：此时登录框可能刚关闭，
     * 再叠一个对话框体验很差，而且自动推断的值大多数情况下本来就是对的。
     */
    private suspend fun maybePromptTermStart() {
        if (termStartPrompted.value || userTermStart.value != null) return

        settingsRepository.markTermStartPrompted()
        _messages.send(
            UiMessage(
                text = context.getString(
                    R.string.notice_term_start_hint,
                    TermStartInference.infer(LocalDate.now()).display(),
                ),
                actionLabel = context.getString(R.string.notice_term_start_action),
                onAction = { showTermStartPicker() },
            ),
        )
    }

    // endregion

    // region 公共缓存池

    /**
     * 加载（或重试加载）池班级列表。
     *
     * 成功后保持服务端原序不重排；失败只记 [Interaction.poolError]，
     * 错误文案与重试入口都在对话框内展示，不另发 Snackbar（避免对话框遮罩下的 snackbar 双重提示）。
     */
    fun loadPool() {
        if (interaction.value.poolLoading) return
        viewModelScope.launch {
            interaction.update { it.copy(poolLoading = true, poolError = null) }
            when (val result = scheduleRepository.poolSummaries()) {
                is PoolListResult.Failure -> interaction.update {
                    it.copy(poolLoading = false, poolError = result.error)
                }
                is PoolListResult.Success -> interaction.update {
                    it.copy(poolLoading = false, poolItems = result.summaries, poolError = null)
                }
            }
        }
    }

    /**
     * 点选某个班级导入课表，成功后整体覆盖缓存并关闭对话框。
     *
     * `importingKey` 非空期间拒绝重复点击；导入不单独置 `refreshing`：
     * 反馈发生在对话框内（条目内联进度），主界面的细进度条属于登录拉取路径。
     */
    fun importFromPool(key: String) {
        if (interaction.value.importingKey != null) return
        viewModelScope.launch {
            interaction.update { it.copy(importingKey = key) }
            try {
                when (val result = scheduleRepository.refreshFromPool(key)) {
                    is RefreshResult.Failure -> onPoolImportFailed(result.error)
                    is RefreshResult.Success -> onPoolImportSucceeded(key, result)
                }
            } finally {
                interaction.update { it.copy(importingKey = null) }
            }
        }
    }

    /**
     * 导入失败：Snackbar 报文案，对话框保留供重选。
     *
     * `NotCached` 额外重拉列表：该条目多半已随上一学期作废，列表本身已是旧数据。
     * 此处**不碰任何会话凭据**，也不引导重登（API 文档 §5）。
     */
    private suspend fun onPoolImportFailed(error: AppError) {
        _messages.send(UiMessage(error.toUserMessage(context)))
        if (error is AppError.NotCached) loadPool()
    }

    private suspend fun onPoolImportSucceeded(key: String, result: RefreshResult.Success) {
        // 班级名取自当前列表条目；拿不到（理论上不会）退化为不带宾语的文案
        val className = interaction.value.poolItems
            .firstOrNull { it.key == key }
            ?.className
            ?.ifBlank { null }
            ?: context.getString(R.string.pool_default_class)
        _messages.send(
            UiMessage(
                context.getString(
                    R.string.notice_pool_imported,
                    className,
                    result.schedule.totalWeeks,
                ),
            ),
        )
        // 与 loadSample 同构：导入新数据后回到「跟随今天」，并收起对话框与列表数据
        interaction.update {
            it.copy(
                poolPickerVisible = false,
                poolItems = emptyList(),
                poolError = null,
                selectedWeek = null,
                selectedDay = null,
            )
        }
        maybePromptTermStart()
    }

    /** 池对话框「返回」：收起池相关状态，回到数据源选择。 */
    fun backToDataSourcePicker() {
        interaction.update {
            it.copy(
                poolPickerVisible = false,
                poolLoading = false,
                poolItems = emptyList(),
                poolError = null,
                dataSourcePickerVisible = true,
            )
        }
    }

    /** 池对话框「取消」/ 点外部关闭：只收起自己，不重开数据源选择。 */
    fun closePoolPicker() {
        interaction.update {
            it.copy(
                poolPickerVisible = false,
                poolLoading = false,
                poolItems = emptyList(),
                poolError = null,
            )
        }
    }

    // endregion

    // region 课程详情与删除

    fun showCourseDetail(block: CourseBlock) {
        interaction.update { it.copy(detailBlock = block) }
    }

    fun dismissCourseDetail() {
        interaction.update { it.copy(detailBlock = null) }
    }

    /** 删除课程并直接覆盖缓存（技术设计文档 §3：刷新后会丢失，这是已接受的取舍）。 */
    fun deleteCourse(course: Course) {
        viewModelScope.launch {
            val error = scheduleRepository.deleteCourse(course)
            interaction.update { it.copy(detailBlock = null) }
            if (error != null) {
                _messages.send(UiMessage(error.toUserMessage(context)))
            } else {
                _messages.send(UiMessage(context.getString(R.string.notice_course_deleted, course.name)))
            }
        }
    }

    // endregion

    // region 作息表 / 布局 / 学期起始日

    fun showTimeTableEditor() {
        interaction.update { it.copy(timeTableEditorVisible = true) }
    }

    fun dismissTimeTableEditor() {
        interaction.update { it.copy(timeTableEditorVisible = false) }
    }

    fun setLayout(layout: ScheduleLayout) {
        viewModelScope.launch { settingsRepository.setLayout(layout) }
    }

    /** 切换是否在课表中显示周末两列。 */
    fun toggleShowWeekend() {
        viewModelScope.launch {
            settingsRepository.setShowWeekend(!uiState.value.showWeekend)
        }
    }

    /**
     * 切换是否按「错峰时间」显示左侧时间轴。
     *
     * 与 [toggleShowWeekend] 同构：两个都是纯展示开关，落盘后 `combine` 重新发射，
     * 时间轴在 [buildState] 里重新展开，不需要额外的通知机制。
     */
    fun toggleStaggeredTimes() {
        viewModelScope.launch {
            settingsRepository.setStaggeredTimes(!uiState.value.staggeredTimes)
        }
    }

    /**
     * 切换「记住账号和密码」。
     *
     * 开关本身走 `SettingsRepository`，与登录对话框里的复选框读同一个键，
     * 因此两处不会漂到两种状态。**关掉时连带删除已存凭据**：
     * 只改开关不删数据，用户以为关掉了但密码其实还在磁盘上。
     * 提示仅在确实删掉了内容时发出，没存过就不虚报「已清除」。
     */
    fun toggleRememberLogin() {
        viewModelScope.launch {
            val enabled = !uiState.value.rememberLogin
            settingsRepository.setRememberLogin(enabled)
            if (!enabled && credentialVault.clear()) {
                _messages.send(UiMessage(context.getString(R.string.notice_credentials_cleared)))
            }
        }
    }

    /**
     * 只删除已保存的凭据，**不动开关**。
     *
     * 这个按钮就在开关旁边，是否继续记住留给用户自己决定：
     * 保持开启时下次登录成功会重新存一份。
     * 本机本来没内容也要给反馈，否则用户分不清「清掉了」还是「从来没存过」。
     */
    fun clearRememberedLogin() {
        viewModelScope.launch {
            val text = if (credentialVault.clear()) {
                R.string.notice_credentials_cleared
            } else {
                R.string.notice_credentials_none
            }
            _messages.send(UiMessage(context.getString(text)))
        }
    }

    fun showTermStartPicker() {
        interaction.update { it.copy(termStartPickerVisible = true) }
    }

    fun dismissTermStartPicker() {
        interaction.update { it.copy(termStartPickerVisible = false) }
    }

    /** 传 null 表示清除手动设置、恢复自动推断。 */
    fun setTermStartDate(date: LocalDate?) {
        viewModelScope.launch {
            settingsRepository.setTermStartDate(date)
            val text = if (date == null) {
                context.getString(R.string.notice_term_start_reset)
            } else {
                context.getString(R.string.notice_term_start_saved, date.display())
            }
            _messages.send(UiMessage(text))
        }
    }

    // endregion

    // region 开发期辅助

    /** 载入示例课表，仅 debug 构建有入口。 */
    fun loadSample() {
        viewModelScope.launch {
            val error = scheduleRepository.loadSample()
            if (error != null) {
                _messages.send(UiMessage(error.toUserMessage(context)))
                return@launch
            }
            interaction.update {
                it.copy(
                    loginVisible = false,
                    dataSourcePickerVisible = false,
                    selectedWeek = null,
                    selectedDay = null,
                )
            }
            _messages.send(UiMessage(context.getString(R.string.notice_sample_loaded)))
            maybePromptTermStart()
        }
    }

    // endregion

    /**
     * 把仓库快照与交互状态合成 UI 状态。**所有派生计算都在这里。**
     */
    private fun buildState(snapshot: RepositorySnapshot, ui: Interaction): ScheduleUiState {
        val schedule = snapshot.schedule
        val totalWeeks = schedule?.totalWeeks ?: 0
        val season = snapshot.season
        val timeTable = snapshot.timeTables[season] ?: TimeTableDefaults.of(season)

        val today = LocalDate.now()
        val termStart = snapshot.userTermStart ?: TermStartInference.infer(today)
        // 不做上界检查的今天周次：可见范围要靠它把考试周纳进来，currentWeek 再用可见范围反推
        val todayWeek = WeekCalculator.weekIndex(termStart, today)

        // 缓存只覆盖有课的教学周；考试周没有课因此不在其中，上界得按学期起始日往前推一段
        val upperBound = WeekCalculator.visibleWeekUpperBound(totalWeeks, todayWeek)
            .takeIf { it > 0 } ?: Schedule.FALLBACK_TOTAL_WEEKS
        val currentWeek = WeekCalculator.currentWeek(termStart, today, upperBound)

        val selectedWeek = (ui.selectedWeek ?: currentWeek ?: 1).coerceIn(1, upperBound)

        // 星期与周次同构：今天不在可见范围（关掉周末后的周六）时退到最近的一个可见日
        val visibleDays = Weekday.visible(snapshot.showWeekend)
        val todayWeekday = Weekday.fromValue(today.dayOfWeek.value) ?: Weekday.MONDAY
        val selectedDay = DaySelection.resolve(ui.selectedDay, todayWeekday, visibleDays)

        // 选中周超出缓存时（考试周、放假期）拿到 null，渲染成空表格：
        // 这正是诚实的结果——这一周确实没课，不应该退回上一周有课的数据冒充当前周
        val displayed = schedule?.week(selectedWeek)

        return ScheduleUiState(
            initializing = false,
            schedule = schedule,
            weekUpperBound = upperBound,
            selectedWeek = selectedWeek,
            selectedDay = selectedDay,
            displayedWeek = displayed?.weekNumber,
            currentWeek = currentWeek,
            termStartDate = termStart,
            termStartIsInferred = snapshot.userTermStart == null,
            timeTable = timeTable,
            season = season,
            layout = snapshot.layout,
            showWeekend = snapshot.showWeekend,
            staggeredTimes = snapshot.staggeredTimes,
            rememberLogin = snapshot.rememberLogin,
            ruler = TimeRulerBuilder.build(timeTable, snapshot.staggeredTimes),
            grid = ScheduleGridBuilder.build(displayed, timeTable),
            refreshing = ui.refreshing,
            dataSourcePickerVisible = ui.dataSourcePickerVisible,
            loginVisible = ui.loginVisible,
            timeTableEditorVisible = ui.timeTableEditorVisible,
            termStartPickerVisible = ui.termStartPickerVisible,
            detailBlock = ui.detailBlock,
            pendingDataSource = ui.pendingDataSource,
            poolPickerVisible = ui.poolPickerVisible,
            poolLoading = ui.poolLoading,
            poolItems = ui.poolItems,
            poolError = ui.poolError,
            importingKey = ui.importingKey,
        )
    }

    private companion object {
        /** 退到后台后保持上游订阅 5 秒，避免旋屏时重新读盘。 */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
