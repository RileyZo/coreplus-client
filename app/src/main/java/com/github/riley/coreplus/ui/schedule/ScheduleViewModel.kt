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
        /** null 表示「跟随今天」，即自动定位到本周（技术设计文档 §6.3）。 */
        val selectedWeek: Int? = null,
        /** 列表布局看的是星期几；null 同样表示「跟随今天」（§6.1）。 */
        val selectedDay: Weekday? = null,
        val refreshing: Boolean = false,
        /** 数据源选择对话框：点「刷新课表」与无缓存首屏都会打开它。 */
        val dataSourcePickerVisible: Boolean = false,
        /** 登录表单，只有在用户选定数据源之后才会出现。 */
        val loginVisible: Boolean = false,
        /**
         * 拉取确认窗口：已登录且会话有效时的下一步。
         *
         * [confirmSession] 是当前持有的会话（只为展示而留，不写回任何数据）：
         * 姓名、学号、冷却截止时刻全在里面。倒计时由 ticker 每秒从它派生并写入
         * [confirmCooldownSeconds]，而不是把截止时刻交给 Compose 去减——
         * 遵守「UI 层不做任何计算」。
         */
        val fetchConfirmVisible: Boolean = false,
        /** 确认窗口现在针对哪个目标（课表 / 成绩），文案与冷却都按它分路。 */
        val confirmTarget: FetchTarget = FetchTarget.SCHEDULE,
        val confirmSession: LoginSession? = null,
        val confirmCooldownSeconds: Int = 0,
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

        // 成绩：只存对话框可见性与详情选中项，成绩数据本身来自 GradesRepository 的流。
        // 登录 / 确认 / 倒计时复用上面同一组状态，由 pendingFetchTarget 区分本次流程的目标
        val gradesVisible: Boolean = false,
        val gradeDetail: GradeCourse? = null,
        /** 登录成功后该进哪个目标的确认窗口：课表选源置 SCHEDULE，成绩刷新置 GRADES。 */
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

    /** [RepositorySnapshot] 中除偏好开关之外的五个流，分开组合以避免超过 5 元的 `combine` 重载。 */
    private data class SnapshotBase(
        val schedule: Schedule?,
        val timeTables: Map<TimeTableSeason, TimeTable>,
        val season: TimeTableSeason,
        val layout: ScheduleLayout,
        val userTermStart: LocalDate?,
    )

    /** 偏好开关类的四个流，同样为了不超过 5 元的 `combine` 重载单独成组。 */
    private data class SnapshotPrefs(
        val showWeekend: Boolean,
        val staggeredTimes: Boolean,
        val rememberLogin: Boolean,
        val backgroundMode: ScheduleBackground,
    )

    private val interaction = MutableStateFlow(Interaction())

    /**
     * 拉取确认窗口的倒计时任务。
     *
     * 开窗时启动、关窗时取消，而不是交给 Compose 的 `LaunchedEffect`：
     * 倒计时是状态而非展示细节，旋屏重建组合不应该重置它，对话框关掉后也不该继续跑。
     */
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
    }.flowOn(defaultDispatcher)   // buildState 里要跑连课合并，放到后台线程

    /**
     * 背景图片重新解码的手动触发器。
     *
     * 重新选图时模式可能已经是 IMAGE（模式流不会再发射），导入成功后 +1
     * 让 [backgroundImage] 重新读盘，新图因此能立即替换旧图。
     */
    private val backgroundReload = MutableStateFlow(0)

    /**
     * 解码好的背景图片，**单独一路**而不进 [repositorySnapshot]：
     * 解码是耗时 IO，不该让课表首帧等它；图片就绪前先按纯色画，就绪后自动重组补上。
     * 模式切走（或文件不存在）时发 null，渲染层据此回到纯色视觉， bitmap 也不会被长期持有。
     */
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

    /**
     * 拖动中的背景浓度覆盖值；null 表示用户还没碰过滑条，以偏好里的持久值为准。
     */
    private val densityOverride = MutableStateFlow<Float?>(null)

    /**
     * 背景浓度（0~1，越大图片越鲜艳）。
     *
     * **刻意不进 [repositorySnapshot]**：浓度是拖动时每帧都在变的连续值。走「写 DataStore →
     * 偏好流重新发射 → [buildState] 重建」这条路，一次拖动会带来几十次串行落盘与整张课表的
     * 重新派生（连课合并 + 时间轴 + 表格重组），滑条就会明显卡顿。这里单独成一路：
     * [setBackgroundDensity] 同步改 [densityOverride]，画面只重画纱罩那一层色块，
     * 落盘则等手指停下来 [DENSITY_PERSIST_DEBOUNCE_MS] 毫秒后合并成一次写。
     *
     * 覆盖值**不清空**（写盘完成后也不交还给持久流）：本应用里只有这里会改浓度，
     * 交还会让「旧持久值 → 新值」在流里多走一拍，反而可能造成一次可见的跳变。
     *
     * 用 Eagerly 而不是 WhileSubscribed：与 [termStartPrompted] 同理，等第一次订阅才开始读盘，
     * 背景图就绪时纱罩会先按默认浓度闪一下再跳到用户的值。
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
        interaction.update {
            it.copy(dataSourcePickerVisible = true, pendingFetchTarget = FetchTarget.SCHEDULE)
        }
    }

    /** 用户取消选择获取方式。此时不产生任何网络请求。 */
    fun dismissDataSourcePicker() {
        interaction.update { it.copy(dataSourcePickerVisible = false) }
    }

    /**
     * 用户在数据源对话框里选定获取方式。
     *
     * 中转站：**先查会话，不无条件重登**。已有有效会话（含从磁盘恢复的）时跳过登录，
     * 直接进拉取确认窗口；没有会话（从未登录或已过期）才弹登录框。
     * 会话过期时 [AuthRepository.activeSession] 会顺手清掉磁盘副本，因此不存在
     * 「拿旧 token 碰运气」的路径。
     *
     * 直连教务系统：保持改造前的行为——先丢弃旧 Cookie 再弹登录框。
     * 学校会话只有 Cookie、没有可展示的身份与冷却信息，确认窗口无从展示。
     *
     * 公共缓存池：**不登出、不弹登录框**，直接打开班级浏览并加载列表。
     * 选池不应该把用户在其他来源已建立的会话弄没。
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

            // 无有效会话：直连需清掉旧 Cookie，中转站无事可做（activeSession 已清过过期会话）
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
     * **不再直接拉取课表**：登录只是建立了会话，拉不拉、什么时候拉是用户的决定。
     * 中转站此时拿到了姓名/学号与冷却快照，正好把它们展示在确认窗口里。
     * 直连路径拿不到会话（[AuthRepository.activeSession] 返回 null），
     * 没有可展示的内容，因此保持旧行为：关闭登录框并立即拉取。
     *
     * 进哪个目标的确认窗口由 [Interaction.pendingFetchTarget] 决定：
     * 成绩刷新流程发起的登录（必然是中转站）成功后回到成绩确认窗口。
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
     * 打开拉取确认窗口并启动倒计时。
     *
     * 每次打开都重新读会话，而不是复用上一次开窗时的快照：登录响应里的冷却只是
     * 「登录那一刻」的快照，之后任何一次拉取都会重置它（数据层已记账）。
     *
     * @param target 课表 / 成绩。冷却倒计时读会话里对应那一路，两路各自独立计时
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

    /** 关闭确认窗口（取消 / 拉取成功）：倒计时到此为止，不留后台协程。 */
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
     * 登出：丢弃本机会话，回到登录窗口。
     *
     * 「丢弃」是内存与磁盘一起丢：[AuthRepository.logout] 会删掉 `session_vault.enc`，
     * 所以重启也不会把会话捡回来（否则这个按钮等于只顶掉内存一份，重启后又能免登录）。
     *
     * 后端的 token **无法客户端侧撤销**（没有提供 logout / revoke 端点），
     * 它在自己的 TTL 内技术上仍可用，只是本机不再持有它。因此本功能的准确承诺是
     * 「不再用这个会话」而不是「这个会话已失效」。
     *
     * 登出**不能绕过冷却**：冷却按学号计时而不是按 token，重登后看到的仍是同一段
     * 剩余时间（登录响应会把它重新报出来）。登出真正的用途是**换账号**：
     * 旧账号的会话留着就会一直显示旧姓名与旧冷却。
     */
    fun logout() {
        if (interaction.value.refreshing) return
        val source = interaction.value.pendingDataSource
        viewModelScope.launch {
            stopCooldownTicker()
            authRepository.logout(source)
            // 先收确认窗口再开登录框：两个窗口互斥，不能同屏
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
     * 启动每秒倒计时，**归零或窗口关闭就自行退出**。
     *
     * 不能写成 `while (isActive) { …; delay(…)
  }` 这种无退出条件的循环：除了白耗设备唤醒，
     * 它在测试里是**死锁**——`viewModelScope` 用的是 `Dispatchers.Main`，而测试把它设成了
     * 与 `runTest` 共享同一个 `TestCoroutineScheduler` 的调度器；`runTest` 要把调度器推进到
     * 空闲才返回，而一个无限 `delay` 循环永远不会空闲，整个 test worker 就挂在那里。
     * 所以倒计时必须有一个自然终点：归零即停。
     *
     * 因此**重设冷却时必须重新调这里**：`startCooldownTicker` 对已结束的 job 会重开一个新循环
     * （`isActive` 此时为 false），对还在跑的则空转，不会重叠。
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

    /** 重算一次剩余秒数并写回状态；返回最新值供调用者判断循环是否该结束。 */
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
     * 拉取失败后的分派。三种处理各不相同，共同点是**都不弹 snackbar 以外的全屏提示**：
     *
     * - `LoginRequired`：会话已作废（且数据层已清掉磁盘副本）→ 收起确认窗口、回登录框。
     * - `RateLimited`：冷却比本地预估的更长 → 重读会话刷新倒计时，窗口保持打开。
     *   冷却已由 `BackendSessionManager` 按 `Retry-After` 记好，这里只是把新值推到 UI。
     * - 其他错误：网络、上游 5xx 等 → Snackbar 报文案，窗口保持供重试。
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
            // 本地预估被服务端纠正：拿回带新冷却的会话重新倒数。
            // 必须重开 ticker：上一轮倒计时很可能已经归零并自行结束了（否则按钮不会可点，
            // 也就不会有这一发 429）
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

    /**
     * 拉取成功：整学期一次取回，不存在「部分周失败」，因此只报一条更新周数的提示。
     *
     * 确认窗口在此关闭：目标已达成，继续留着只会让人误以为还要做点什么。
     */
    private suspend fun onRefreshSucceeded(result: RefreshResult.Success) {
        dismissFetchConfirm()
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

    // region 成绩

    /** 打开成绩对话框（溢出菜单「成绩」）。只展示缓存，不产生任何网络请求。 */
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
     * 成绩对话框的「刷新成绩」。
     *
     * 成绩只有中转站一条来源，不弹数据源选择：直接以 BACKEND 查会话分流——
     * 有效会话（含磁盘恢复的）→ 成绩确认窗口；没有 → 登录框。
     * 成绩对话框全程保持打开（垫在下层），拉取成功后由仓库流自动更新。
     *
     * 登录 / 确认 / 倒计时 / 登出全部复用课表那套机器，
     * 差异只在 [Interaction.pendingFetchTarget] 与真正的拉取动作。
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

    /**
     * 拉取全部学期成绩。失败分派复用 [onRefreshFailed]：
     * 它按 `confirmTarget` 读冷却、按 `pendingDataSource` 清会话，对 GRADES 天然正确
     * （401 回登录框、429 按 Retry-After 重接倒计时、其余 Snackbar 报错）。
     */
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

    /**
     * 拉取成功：关确认窗口，成绩对话框留在原地——仓库流已发射新缓存，
     * 内容自动更新，用户直接看到新成绩。只补一条 Snackbar 报记录数。
     */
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

    // region 课表背景

    /**
     * 设定课表背景模式。
     *
     * 与 [setLayout] 同构：只写偏好，落盘后 `combine` 重新发射，背景图那一路
     * 自动按新模式决定解码或清空。切到 IMAGE 且无图的情况由 UI 先走选图器，
     * 这里不做额外判断（导入成功后 [onBackgroundImagePicked] 会置 IMAGE）。
     */
    fun setBackgroundMode(mode: ScheduleBackground) {
        viewModelScope.launch { settingsRepository.setBackgroundMode(mode) }
    }

    /**
     * 设定背景浓度：**内存里立即生效、落盘延后**。
     *
     * 滑条每帧都会调本方法，所以不能像其他偏好那样直接写 DataStore（原因见 [backgroundDensity]）。
     * 延后只影响落盘时机，不影响观感：纱罩读的是覆盖值，按下即变。
     * 任务排在 [viewModelScope] 里，对话框关掉后仍会跑完，不会丢改动。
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
     * 用户在选图器里选定了图片。
     *
     * 先把内容复制到内部存储（Uri 授权是临时的，存 Uri 重启后读不到），
     * 成功后才置 IMAGE 模式并触发重新解码——**选中即生效**；失败时模式不变
     * （无图时分段按钮因此仍停在「纯色」），只经 [messages] 发一条 Snackbar 提示。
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

    /**
     * 把仓库快照与交互状态合成 UI 状态。**所有派生计算都在这里。**
     */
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
            // 服务端按学期升序下发；展示最新学期在前，倒序在这里派生（UI 无计算原则）
            gradesTermsNewestFirst = snapshot.grades?.terms?.asReversed() ?: emptyList(),
            gradeDetail = ui.gradeDetail,
        )
    }

    private companion object {
        /** 退到后台后保持上游订阅 5 秒，避免旋屏时重新读盘。 */
        const val STOP_TIMEOUT_MILLIS = 5_000L

        /** 确认窗口的冷却倒数频率。一秒一次足够：秒级数字不需要更细的粒度。 */
        const val COOLDOWN_TICK_MILLIS = 1_000L

        /**
         * 背景浓度的默认值与落盘防抖间隔。
         *
         * 默认值需与 `SettingsDataStore.DEFAULT_BACKGROUND_DENSITY` 保持一致：
         * 首帧读盘完成之前也要按这个浓度画纱罩，否则背景会出现一次可见的跳变。
         */
        const val DEFAULT_BACKGROUND_DENSITY = 0.6f

        /** 手指停下来这么久之后才写盘；再短就起不到合并拖动写入的作用，再长会让人觉得没保存。 */
        const val DENSITY_PERSIST_DEBOUNCE_MS = 300L
    }
}
