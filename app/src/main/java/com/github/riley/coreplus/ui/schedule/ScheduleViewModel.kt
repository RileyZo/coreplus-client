package com.github.riley.coreplus.ui.schedule

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.riley.coreplus.R
import com.github.riley.coreplus.data.local.BackgroundImageStore
import com.github.riley.coreplus.di.DefaultDispatcher
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.model.FetchTarget
import com.github.riley.coreplus.domain.model.GradeCourse
import com.github.riley.coreplus.domain.model.Grades
import com.github.riley.coreplus.domain.model.LoginSession
import com.github.riley.coreplus.domain.model.PublicClassSummary
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.model.ScheduleBackground
import com.github.riley.coreplus.domain.model.ScheduleLayout
import com.github.riley.coreplus.domain.model.TimeTable
import com.github.riley.coreplus.domain.model.TimeTableDefaults
import com.github.riley.coreplus.domain.model.TimeTableSeason
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.repository.PoolListResult
import com.github.riley.coreplus.domain.repository.RefreshResult
import com.github.riley.coreplus.domain.repository.AuthRepository
import com.github.riley.coreplus.domain.repository.CredentialVault
import com.github.riley.coreplus.domain.repository.GradesRefreshResult
import com.github.riley.coreplus.domain.repository.GradesRepository
import com.github.riley.coreplus.domain.repository.ScheduleRepository
import com.github.riley.coreplus.domain.repository.SettingsRepository
import com.github.riley.coreplus.domain.repository.TimeTableRepository
import com.github.riley.coreplus.domain.schedule.CourseBlock
import com.github.riley.coreplus.domain.schedule.DaySelection
import com.github.riley.coreplus.domain.schedule.ScheduleGridBuilder
import com.github.riley.coreplus.domain.schedule.TimeRulerBuilder
import com.github.riley.coreplus.domain.term.TermStartInference
import com.github.riley.coreplus.domain.term.WeekCalculator
import com.github.riley.coreplus.domain.time.SessionClock
import com.github.riley.coreplus.ui.common.UiMessage
import com.github.riley.coreplus.ui.common.display
import com.github.riley.coreplus.ui.common.toUserMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
 * 课表主界面的 ViewModel：协调周次切换、数据源选择、登录与拉取，对外暴露 UI 状态。
 *
 * 状态来源为 [repositorySnapshot]（仓库持久化数据，`combine` 汇总）与 [interaction]
 * （仅由用户交互驱动的瞬时状态）；UI 状态每次在 [buildState] 中重新派生，不缓存计算结果。
 * 一次性提示经 [messages]（`Channel`）发出，不进入状态。
 */
@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val scheduleRepository: ScheduleRepository,
    private val gradesRepository: GradesRepository,
    private val timeTableRepository: TimeTableRepository,
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    private val credentialVault: CredentialVault,
    private val backgroundImageStore: BackgroundImageStore,
    private val clock: SessionClock,
    @ApplicationContext private val context: Context,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
) : ViewModel() {

    /** 仅由用户交互驱动的状态。 */
    private data class Interaction(
        /** null 表示「跟随今天」，自动定位到本周。 */
        val selectedWeek: Int? = null,
        /** 列表布局选中的星期；null 表示「跟随今天」。 */
        val selectedDay: Weekday? = null,
        val refreshing: Boolean = false,
        /** 数据源选择对话框：由「刷新课表」或无缓存首屏打开。 */
        val dataSourcePickerVisible: Boolean = false,
        /** 登录表单；仅在用户选定数据源后出现，与确认窗口互斥。 */
        val loginVisible: Boolean = false,
        /** 拉取确认窗口：已登录且会话有效时的下一步；与登录框互斥。 */
        val fetchConfirmVisible: Boolean = false,
        /** 确认窗口当前针对的目标（课表 / 成绩），文案与冷却按它分路。 */
        val confirmTarget: FetchTarget = FetchTarget.SCHEDULE,
        /** 窗口持有的会话，仅用于展示，不写回任何数据。 */
        val confirmSession: LoginSession? = null,
        /** 冷却剩余秒数，由 ticker 每秒从 [confirmSession] 的截止时刻派生。 */
        val confirmCooldownSeconds: Int = 0,
        val timeTableEditorVisible: Boolean = false,
        val termStartPickerVisible: Boolean = false,
        val detailBlock: CourseBlock? = null,
        /** 当前生效的数据源，登录与拉取都使用它。 */
        val pendingDataSource: DataSourceType = DataSourceType.SCHOOL_DIRECT,

        // 公共缓存池浏览：选池源后不开 loginVisible，改用这组状态；
        // 列表数据只在对话框生命周期内存活，关闭即清空，不做持久化。
        val poolPickerVisible: Boolean = false,
        val poolLoading: Boolean = false,
        val poolItems: List<PublicClassSummary> = emptyList(),
        val poolError: AppError? = null,
        val importingKey: String? = null,

        // 成绩：只存对话框可见性与详情选中项，成绩数据本身来自 GradesRepository 的流。
        // 登录 / 确认 / 倒计时复用上面同一组状态，由 pendingFetchTarget 区分本次流程的目标
        val gradesVisible: Boolean = false,
        val gradeDetail: GradeCourse? = null,
        /** 登录成功后进入哪个目标的确认窗口：课表选源置 SCHEDULE，成绩刷新置 GRADES。 */
        val pendingFetchTarget: FetchTarget = FetchTarget.SCHEDULE,
    )

    /** 仓库汇总后的快照。 */
    private data class RepositorySnapshot(
        val schedule: Schedule?,
        val timeTables: Map<TimeTableSeason, TimeTable>,
        val season: TimeTableSeason,
        val layout: ScheduleLayout,
        val showWeekend: Boolean,
        val staggeredTimes: Boolean,
        val rememberLogin: Boolean,
        val backgroundMode: ScheduleBackground,
        val userTermStart: LocalDate?,
        val grades: Grades?,
    )

    /** [RepositorySnapshot] 中除偏好开关之外的五个字段。 */
    private data class SnapshotBase(
        val schedule: Schedule?,
        val timeTables: Map<TimeTableSeason, TimeTable>,
        val season: TimeTableSeason,
        val layout: ScheduleLayout,
        val userTermStart: LocalDate?,
    )

    /** [RepositorySnapshot] 中的偏好开关字段。 */
    private data class SnapshotPrefs(
        val showWeekend: Boolean,
        val staggeredTimes: Boolean,
        val rememberLogin: Boolean,
        val backgroundMode: ScheduleBackground,
    )

    private val interaction = MutableStateFlow(Interaction())

    /** 拉取确认窗口的倒计时任务：开窗时启动，关窗时取消。 */
    private var cooldownTicker: Job? = null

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
        combine(
            settingsRepository.showWeekend,
            settingsRepository.staggeredTimes,
            settingsRepository.rememberLogin,
            settingsRepository.backgroundMode,
        ) { showWeekend, staggeredTimes, rememberLogin, backgroundMode ->
            SnapshotPrefs(showWeekend, staggeredTimes, rememberLogin, backgroundMode)
        },
        gradesRepository.grades,
    ) { base, prefs, grades ->
        RepositorySnapshot(
            schedule = base.schedule,
            timeTables = base.timeTables,
            season = base.season,
            layout = base.layout,
            showWeekend = prefs.showWeekend,
            staggeredTimes = prefs.staggeredTimes,
            rememberLogin = prefs.rememberLogin,
            backgroundMode = prefs.backgroundMode,
            userTermStart = base.userTermStart,
            grades = grades,
        )
    }.flowOn(defaultDispatcher)   // buildState 的派生计算在该调度器上执行

    /** 背景图片重新解码的触发器：导入成功后 +1，使 [backgroundImage] 重新读盘。 */
    private val backgroundReload = MutableStateFlow(0)

    /** 解码好的背景图片，独立于 [repositorySnapshot]；模式非 IMAGE 或文件不存在时为 null。 */
    private val backgroundImage: StateFlow<ImageBitmap?> =
        combine(settingsRepository.backgroundMode, backgroundReload) { mode, _ ->
            if (mode == ScheduleBackground.IMAGE && backgroundImageStore.exists()) {
                backgroundImageStore.load()
            } else {
                null
            }
        }
            .flowOn(defaultDispatcher)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** 拖动中的背景浓度覆盖值；null 表示以偏好里的持久值为准。 */
    private val densityOverride = MutableStateFlow<Float?>(null)

    /**
     * 背景浓度（0~1，越大图片越鲜艳），独立于 [repositorySnapshot]：[densityOverride] 非空时取覆盖值，
     * 为空时取偏好里的持久值。覆盖值设置后不再清空。
     */
    val backgroundDensity: StateFlow<Float> = combine(
        settingsRepository.backgroundDensity,
        densityOverride,
    ) { persisted, override -> override ?: persisted }
        .stateIn(viewModelScope, SharingStarted.Eagerly, DEFAULT_BACKGROUND_DENSITY)

    /** 浓度落盘任务：拖动过程中不断取消重排，停下来之后只写一次。 */
    private var densityPersistJob: Job? = null

    val uiState: StateFlow<ScheduleUiState> =
        combine(repositorySnapshot, interaction, backgroundImage, ::buildState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ScheduleUiState())

    private val _messages = Channel<UiMessage>(Channel.BUFFERED)
    val messages: Flow<UiMessage> = _messages.receiveAsFlow()

    /** 是否已提示过设置学期开始日期；提示过即不再重复提示。 */
    private val termStartPrompted = settingsRepository.termStartPrompted
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialValue = false)

    /** 用户手动设置的学期起始日；null 表示走自动推断。 */
    private val userTermStart = settingsRepository.termStartDate
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        // 首屏判定：无缓存时直接打开数据源选择对话框，不直接打开登录框。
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

    /** 选中某个星期（列表布局）。 */
    fun selectDay(day: Weekday) {
        interaction.update { it.copy(selectedDay = day) }
    }

    /** 列表布局：切到上一天，到顶后绕到最后一天。 */
    fun previousDay() = shiftDay(-1)

    /** 列表布局：切到下一天，到底后绕回第一天。 */
    fun nextDay() = shiftDay(1)

    /** 在可见星期内平移一天并环绕；不可见星期（如关掉「显示周末」后的周六周日）被跳过。 */
    private fun shiftDay(delta: Int) {
        val state = uiState.value
        selectDay(DaySelection.offset(state.selectedDay, delta, state.visibleDays))
    }

    // endregion

    // region 登录与刷新

    /** 打开数据源选择对话框，不直接打开登录框；后续登录与拉取沿用所选数据源。 */
    fun requestRefresh() {
        interaction.update {
            it.copy(dataSourcePickerVisible = true, pendingFetchTarget = FetchTarget.SCHEDULE)
        }
    }

    /** 取消选择获取方式，不产生任何网络请求。 */
    fun dismissDataSourcePicker() {
        interaction.update { it.copy(dataSourcePickerVisible = false) }
    }

    /**
     * 用户在数据源对话框里选定获取方式。
     *
     * 中转站：已有有效会话（含从磁盘恢复的）时跳过登录，直接进入拉取确认窗口；
     * 无会话或会话已过期时打开登录框（过期会话由 [AuthRepository.activeSession] 清掉磁盘副本）。
     * 直连教务系统：先丢弃旧 Cookie，再打开登录框，不经确认窗口。
     * 公共缓存池：不登出、不打开登录框，直接打开班级浏览并加载列表。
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

        viewModelScope.launch {
            val session = authRepository.activeSession(source)
            if (session != null) {
                interaction.update {
                    it.copy(
                        pendingDataSource = source,
                        dataSourcePickerVisible = false,
                    )
                }
                openFetchConfirm(session, FetchTarget.SCHEDULE)
                return@launch
            }

            if (source == DataSourceType.SCHOOL_DIRECT) authRepository.logout(source)
            interaction.update {
                it.copy(
                    pendingDataSource = source,
                    dataSourcePickerVisible = false,
                    loginVisible = true,
                )
            }
        }
    }

    fun dismissLogin() {
        interaction.update { it.copy(loginVisible = false) }
    }

    /**
     * 登录对话框提交成功后回调。
     *
     * 有会话（中转站）→ 关闭登录框，打开 [Interaction.pendingFetchTarget] 对应的确认窗口。
     * 无会话（直连，[AuthRepository.activeSession] 返回 null）→ 关闭登录框并立即拉取课表。
     */
    fun onLoginSucceeded() {
        val source = interaction.value.pendingDataSource
        val target = interaction.value.pendingFetchTarget
        interaction.update { it.copy(loginVisible = false) }
        viewModelScope.launch {
            val session = authRepository.activeSession(source)
            if (session == null) {
                fetchSchedule()
            } else {
                openFetchConfirm(session, target)
            }
        }
    }

    /**
     * 打开拉取确认窗口并重启倒计时；每次开窗都重新读会话，冷却以最新值为准。
     *
     * @param target 课表 / 成绩，两路冷却各自独立计时
     */
    private fun openFetchConfirm(session: LoginSession, target: FetchTarget) {
        stopCooldownTicker()
        interaction.update {
            it.copy(
                fetchConfirmVisible = true,
                confirmTarget = target,
                confirmSession = session,
                confirmCooldownSeconds = session.cooldownRemainingSeconds(
                    target,
                    clock.nowMillis(),
                ),
            )
        }
        startCooldownTicker()
    }

    /** 关闭确认窗口（取消 / 拉取成功），同时取消倒计时任务。 */
    fun dismissFetchConfirm() {
        stopCooldownTicker()
        interaction.update {
            it.copy(
                fetchConfirmVisible = false,
                confirmSession = null,
                confirmCooldownSeconds = 0,
            )
        }
    }

    /**
     * 登出：内存与磁盘副本一起丢弃（[AuthRepository.logout] 删除 `session_vault.enc`），重启不恢复。
     * 后端无 logout / revoke 端点，token 在自己的 TTL 内仍可用，只是本机不再持有。
     *
     * 拉取进行中忽略本调用；登出不重置冷却——冷却按学号计时，重新登录看到的仍是同一段剩余时间。
     */
    fun logout() {
        if (interaction.value.refreshing) return
        val source = interaction.value.pendingDataSource
        viewModelScope.launch {
            stopCooldownTicker()
            authRepository.logout(source)
            // 确认窗口与登录框互斥：先收确认窗口再开登录框。
            interaction.update {
                it.copy(
                    fetchConfirmVisible = false,
                    confirmSession = null,
                    confirmCooldownSeconds = 0,
                    loginVisible = true,
                )
            }
            _messages.send(UiMessage(context.getString(R.string.notice_logged_out)))
        }
    }

    /** 确认窗口的「拉取」按钮。 */
    fun confirmFetch() {
        when (interaction.value.confirmTarget) {
            FetchTarget.SCHEDULE -> fetchSchedule()
            FetchTarget.GRADES -> fetchGrades()
        }
    }

    /**
     * 启动每秒倒计时；归零或确认窗口关闭即自行结束，已在运行时不重复启动。
     * 重设冷却后必须重新调用本方法，不会重叠。
     */
    private fun startCooldownTicker() {
        if (cooldownTicker?.isActive == true) return
        cooldownTicker = viewModelScope.launch {
            while (isActive && interaction.value.fetchConfirmVisible) {
                val remaining = tickCooldown()
                if (remaining <= 0) break
                delay(COOLDOWN_TICK_MILLIS)
            }
        }
    }

    private fun stopCooldownTicker() {
        cooldownTicker?.cancel()
        cooldownTicker = null
    }

    /** 重算一次剩余秒数并写回状态，返回最新值；无会话或窗口未开时返回 0。 */
    private fun tickCooldown(): Int {
        val current = interaction.value
        val session = current.confirmSession ?: return 0
        if (!current.fetchConfirmVisible) return 0

        val remaining = session.cooldownRemainingSeconds(current.confirmTarget, clock.nowMillis())
        if (remaining != current.confirmCooldownSeconds) {
            interaction.update { it.copy(confirmCooldownSeconds = remaining) }
        }
        return remaining
    }

    /** 拉取课表；已有拉取进行中时忽略重复调用。 */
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

    /**
     * 拉取失败分派，均只经 Snackbar 报告、不弹全屏提示：
     * - `LoginRequired`：清会话、收起确认窗口、打开登录框。
     * - `RateLimited`：重读会话刷新倒计时，确认窗口保持打开。
     * - 其他错误：确认窗口保持打开供重试。
     */
    private suspend fun onRefreshFailed(error: AppError, dataSource: DataSourceType) {
        _messages.send(UiMessage(error.toUserMessage(context)))

        if (error is AppError.LoginRequired) {
            authRepository.logout(dataSource)
            stopCooldownTicker()
            interaction.update {
                it.copy(
                    fetchConfirmVisible = false,
                    confirmSession = null,
                    confirmCooldownSeconds = 0,
                    loginVisible = true,
                )
            }
            return
        }

        if (error is AppError.RateLimited) {
            // 服务端冷却可能长于本地值：重读会话刷新倒计时，并重启可能已归零结束的 ticker。
            val refreshed = authRepository.activeSession(dataSource)
            if ((refreshed != null) && interaction.value.fetchConfirmVisible) {
                interaction.update {
                    it.copy(
                        confirmSession = refreshed,
                        confirmCooldownSeconds = refreshed.cooldownRemainingSeconds(
                            it.confirmTarget,
                            clock.nowMillis(),
                        ),
                    )
                }
                startCooldownTicker()
            }
        }
    }

    /** 拉取成功：缓存整体覆盖、不存在「部分周失败」；关闭确认窗口，只发一条报周数的提示。 */
    private suspend fun onRefreshSucceeded(result: RefreshResult.Success) {
        dismissFetchConfirm()
        _messages.send(
            UiMessage(context.getString(R.string.notice_refresh_success, result.schedule.totalWeeks)),
        )
        maybePromptTermStart()
    }

    /** 首次拿到课表、且用户从未设置过学期起始日时提示一次，之后不再提示。 */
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

    // region 成绩

    /** 打开成绩对话框：只展示缓存，不产生任何网络请求。 */
    fun openGrades() {
        interaction.update { it.copy(gradesVisible = true) }
    }

    /** 关闭成绩对话框。登录 / 确认窗口若还开着，由它们自己的关闭路径处理。 */
    fun dismissGrades() {
        interaction.update { it.copy(gradesVisible = false, gradeDetail = null) }
    }

    /** 点开一条成绩记录的详情。 */
    fun showGradeDetail(course: GradeCourse) {
        interaction.update { it.copy(gradeDetail = course) }
    }

    fun dismissGradeDetail() {
        interaction.update { it.copy(gradeDetail = null) }
    }

    /**
     * 成绩对话框的「刷新成绩」：成绩只有中转站一条来源，不弹数据源选择。
     * 有有效会话（含磁盘恢复的）→ 成绩确认窗口；无会话 → 登录框；拉取进行中忽略本调用。
     * 成绩对话框全程保持打开，拉取成功后由仓库流自动更新。
     */
    fun requestGradesRefresh() {
        if (interaction.value.refreshing) return
        interaction.update {
            it.copy(
                pendingDataSource = DataSourceType.BACKEND,
                pendingFetchTarget = FetchTarget.GRADES,
            )
        }
        viewModelScope.launch {
            val session = authRepository.activeSession(DataSourceType.BACKEND)
            if (session != null) {
                openFetchConfirm(session, FetchTarget.GRADES)
            } else {
                interaction.update { it.copy(loginVisible = true) }
            }
        }
    }

    /** 拉取全部学期成绩，失败按 [onRefreshFailed] 分派；拉取进行中忽略重复调用。 */
    private fun fetchGrades() {
        if (interaction.value.refreshing) return
        viewModelScope.launch {
            interaction.update { it.copy(refreshing = true) }
            try {
                when (val result = gradesRepository.refresh()) {
                    is GradesRefreshResult.Failure ->
                        onRefreshFailed(result.error, DataSourceType.BACKEND)
                    is GradesRefreshResult.Success -> onGradesRefreshSucceeded(result)
                }
            } finally {
                interaction.update { it.copy(refreshing = false) }
            }
        }
    }

    /** 拉取成功：关闭确认窗口，发一条报记录数的提示；成绩内容由仓库流自动更新。 */
    private suspend fun onGradesRefreshSucceeded(result: GradesRefreshResult.Success) {
        dismissFetchConfirm()
        _messages.send(
            UiMessage(
                context.getString(R.string.notice_grades_refresh_success, result.grades.courseCount),
            ),
        )
    }

    // endregion

    // region 公共缓存池

    /**
     * 加载（或重试加载）池班级列表，成功后保持服务端原序不重排。
     * 失败只记 [Interaction.poolError]，由对话框内展示与重试，不另发 Snackbar；加载中忽略重复调用。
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
     * `importingKey` 非空期间拒绝重复点击；导入不置 `refreshing`，反馈仅发生在对话框内。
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
     * 导入失败：Snackbar 报文案，对话框保留供重选；不触碰会话凭据、不引导重登。
     * `NotCached`（池数据跨学期作废）额外重拉列表。
     */
    private suspend fun onPoolImportFailed(error: AppError) {
        _messages.send(UiMessage(error.toUserMessage(context)))
        if (error is AppError.NotCached) loadPool()
    }

    private suspend fun onPoolImportSucceeded(key: String, result: RefreshResult.Success) {
        // 班级名取自当前列表条目，取不到时用默认文案。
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

    /** 删除课程并直接覆盖缓存；下次刷新会丢失该改动。 */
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

    /** 切换是否按「错峰时间」显示左侧时间轴。 */
    fun toggleStaggeredTimes() {
        viewModelScope.launch {
            settingsRepository.setStaggeredTimes(!uiState.value.staggeredTimes)
        }
    }

    /**
     * 切换「记住账号和密码」，与登录对话框的复选框同一个键；关闭时连带删除已存凭据。
     * 仅在确实删除了内容时发提示。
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

    /** 只删除已保存的凭据，不改开关状态；原本无内容时同样给出提示。 */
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

    // region 课表背景

    /** 设定课表背景模式，只写偏好；切到 IMAGE 且无图由 UI 走选图器处理。 */
    fun setBackgroundMode(mode: ScheduleBackground) {
        viewModelScope.launch { settingsRepository.setBackgroundMode(mode) }
    }

    /**
     * 设定背景浓度（0~1）：覆盖值立即生效，落盘延后 [DENSITY_PERSIST_DEBOUNCE_MS] 毫秒，
     * 期间重复调用只取消重排、不会丢改动。
     */
    fun setBackgroundDensity(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        densityOverride.value = clamped
        densityPersistJob?.cancel()
        densityPersistJob = viewModelScope.launch {
            delay(DENSITY_PERSIST_DEBOUNCE_MS)
            settingsRepository.setBackgroundDensity(clamped)
        }
    }

    /**
     * 选定图片：内容先复制到内部存储，成功后才置 IMAGE 模式并触发重新解码；
     * 失败时模式不变，只经 [messages] 发一条提示。
     */
    fun onBackgroundImagePicked(uri: Uri) {
        viewModelScope.launch {
            if (backgroundImageStore.import(uri)) {
                settingsRepository.setBackgroundMode(ScheduleBackground.IMAGE)
                backgroundReload.update { it + 1 }
            } else {
                _messages.send(UiMessage(context.getString(R.string.notice_background_import_failed)))
            }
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
            stopCooldownTicker()
            _messages.send(UiMessage(context.getString(R.string.notice_sample_loaded)))
            maybePromptTermStart()
        }
    }

    // endregion

    /** 把仓库快照与交互状态合成 UI 状态；所有派生计算集中在此。 */
    private fun buildState(
        snapshot: RepositorySnapshot,
        ui: Interaction,
        backgroundImage: ImageBitmap?,
    ): ScheduleUiState {
        val schedule = snapshot.schedule
        val totalWeeks = schedule?.totalWeeks ?: 0
        val season = snapshot.season
        val timeTable = snapshot.timeTables[season] ?: TimeTableDefaults.of(season)

        val today = LocalDate.now()
        val termStart = snapshot.userTermStart ?: TermStartInference.infer(today)
        // 不做上界检查的今天周次；可见范围据此纳入考试周
        val todayWeek = WeekCalculator.weekIndex(termStart, today)

        // 缓存只覆盖有课的教学周；考试周不在其中，上界需另行推导
        val upperBound = WeekCalculator.visibleWeekUpperBound(totalWeeks, todayWeek)
            .takeIf { it > 0 } ?: Schedule.FALLBACK_TOTAL_WEEKS
        val currentWeek = WeekCalculator.currentWeek(termStart, today, upperBound)

        val selectedWeek = (ui.selectedWeek ?: currentWeek ?: 1).coerceIn(1, upperBound)

        // 今天不在可见范围内时，退到最近的一个可见日
        val visibleDays = Weekday.visible(snapshot.showWeekend)
        val todayWeekday = Weekday.fromValue(today.dayOfWeek.value) ?: Weekday.MONDAY
        val selectedDay = DaySelection.resolve(ui.selectedDay, todayWeekday, visibleDays)

        // 选中周超出缓存（考试周、放假期）时为 null，渲染成空表格；不回退到上一周的数据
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
            backgroundMode = snapshot.backgroundMode,
            backgroundImage = backgroundImage,
            ruler = TimeRulerBuilder.build(timeTable, snapshot.staggeredTimes),
            grid = ScheduleGridBuilder.build(displayed, timeTable),
            refreshing = ui.refreshing,
            dataSourcePickerVisible = ui.dataSourcePickerVisible,
            loginVisible = ui.loginVisible,
            fetchConfirmVisible = ui.fetchConfirmVisible,
            confirmTarget = ui.confirmTarget,
            confirmName = ui.confirmSession?.name,
            confirmStudentId = ui.confirmSession?.studentId,
            confirmCooldownSeconds = ui.confirmCooldownSeconds,
            timeTableEditorVisible = ui.timeTableEditorVisible,
            termStartPickerVisible = ui.termStartPickerVisible,
            detailBlock = ui.detailBlock,
            pendingDataSource = ui.pendingDataSource,
            poolPickerVisible = ui.poolPickerVisible,
            poolLoading = ui.poolLoading,
            poolItems = ui.poolItems,
            poolError = ui.poolError,
            importingKey = ui.importingKey,
            grades = snapshot.grades,
            gradesVisible = ui.gradesVisible,
            // 服务端按学期升序下发；倒序在此派生，UI 侧不做计算
            gradesTermsNewestFirst = snapshot.grades?.terms?.asReversed() ?: emptyList(),
            gradeDetail = ui.gradeDetail,
        )
    }

    private companion object {
        /** 无订阅后保持上游订阅的时长，毫秒。 */
        const val STOP_TIMEOUT_MILLIS = 5_000L

        /** 确认窗口冷却倒数的间隔，毫秒。 */
        const val COOLDOWN_TICK_MILLIS = 1_000L

        /** 背景浓度默认值，须与 `SettingsDataStore.DEFAULT_BACKGROUND_DENSITY` 一致。 */
        const val DEFAULT_BACKGROUND_DENSITY = 0.6f

        /** 背景浓度落盘防抖间隔，毫秒；拖动停止后合并为一次写入。 */
        const val DENSITY_PERSIST_DEBOUNCE_MS = 300L
    }
}
