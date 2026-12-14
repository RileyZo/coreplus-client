package com.github.riley.coreplus.ui.schedule

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.riley.coreplus.R
import com.github.riley.coreplus.data.local.BackgroundImageStore
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.model.FetchTarget
import com.github.riley.coreplus.domain.model.GradeCourse
import com.github.riley.coreplus.domain.model.GradeTerm
import com.github.riley.coreplus.domain.model.Grades
import com.github.riley.coreplus.domain.model.LoginSession
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.model.ScheduleBackground
import com.github.riley.coreplus.domain.model.ScheduleLayout
import com.github.riley.coreplus.domain.model.ThemeMode
import com.github.riley.coreplus.domain.model.TimeTable
import com.github.riley.coreplus.domain.model.TimeTableSeason
import com.github.riley.coreplus.domain.repository.AuthRepository
import com.github.riley.coreplus.domain.repository.CaptchaResult
import com.github.riley.coreplus.domain.repository.CredentialVault
import com.github.riley.coreplus.domain.repository.GradesRefreshResult
import com.github.riley.coreplus.domain.repository.GradesRepository
import com.github.riley.coreplus.domain.repository.LoginCredentials
import com.github.riley.coreplus.domain.repository.PoolListResult
import com.github.riley.coreplus.domain.repository.RefreshResult
import com.github.riley.coreplus.domain.repository.RememberedLogin
import com.github.riley.coreplus.domain.repository.ScheduleRepository
import com.github.riley.coreplus.domain.repository.SettingsRepository
import com.github.riley.coreplus.domain.repository.TimeTableRepository
import com.github.riley.coreplus.domain.time.SessionClock
import com.github.riley.coreplus.ui.common.UiMessage
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [ScheduleViewModel] 中转站拉取流程的单元测试。
 *
 * - 选中转站 + 已有有效会话 → 不弹登录框，直接进确认窗口
 * - 选中转站 + 无会话 → 弹登录框，不先登出
 * - 选直连 → 先登出再弹登录框
 * - 登录成功 → 不自动拉取，打开确认窗口并展示姓名与学号
 * - 冷却中的倒计时由 ViewModel 每秒从会话派生，UI 不参与计算
 * - 拉取失败按错误类型分流：401 回登录框、429 只刷新倒计时、其他保持窗口
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ScheduleViewModelFetchConfirmTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    /** 假时钟必须跟随测试调度器推进。 */
    private val clock = VirtualClock(dispatcher.scheduler)
    private val auth = FakeAuthRepository()
    private val schedule = FakeScheduleRepository()
    private val grades = FakeGradesRepository()

    private lateinit var viewModel: ScheduleViewModel
    private val notices = mutableListOf<UiMessage>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = ScheduleViewModel(
            scheduleRepository = schedule,
            gradesRepository = grades,
            timeTableRepository = FakeTimeTableRepository(),
            settingsRepository = FakeSettingsRepository(),
            authRepository = auth,
            credentialVault = FakeCredentialVault(),
            backgroundImageStore = BackgroundImageStore(context),
            clock = clock,
            context = context,
            defaultDispatcher = dispatcher,
        )
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) viewModel.dismissFetchConfirm()
        Dispatchers.resetMain()
    }

    private fun TestScope.startCollecting() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.messages.toList(notices) }
    }

    private fun session(cooldownSeconds: Int = 0, gradesCooldownSeconds: Int = 0) = LoginSession(
        token = "tok",
        expiresAtMillis = clock.nowMillis() + 3_600_000L,
        studentId = "2099010101",
        name = "张三",
        scheduleCooldownEndsAtMillis =
            if (cooldownSeconds <= 0) 0L else clock.nowMillis() + (cooldownSeconds * 1000L),
        gradesCooldownEndsAtMillis =
            if (gradesCooldownSeconds <= 0) 0L else clock.nowMillis() + (gradesCooldownSeconds * 1000L),
    )

    // region 选源分派

    @Test
    fun `backend with a live session goes straight to the confirm dialog`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()

        viewModel.onDataSourceSelected(DataSourceType.BACKEND)

        val state = viewModel.uiState.value
        assertTrue(state.fetchConfirmVisible)
        assertFalse("会话还有效，不该再要一次验证码", state.loginVisible)
        assertFalse(state.dataSourcePickerVisible)
        assertEquals("张三", state.confirmName)
        assertEquals("2099010101", state.confirmStudentId)
        assertEquals(FetchTarget.SCHEDULE, state.confirmTarget)
        assertEquals("已登录时不该登出", 0, auth.logoutCount)
        assertEquals("确认窗口之前不该拉数据", 0, schedule.refreshCount)
    }

    @Test
    fun `backend without a session asks to log in and does not log out first`() = runTest(dispatcher) {
        startCollecting()
        auth.session = null

        viewModel.onDataSourceSelected(DataSourceType.BACKEND)

        val state = viewModel.uiState.value
        assertTrue(state.loginVisible)
        assertFalse(state.fetchConfirmVisible)
        assertEquals("中转站无会话时不需要登出（activeSession 已清过过期会话）", 0, auth.logoutCount)
    }

    @Test
    fun `school direct still forces a fresh login`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()

        viewModel.onDataSourceSelected(DataSourceType.SCHOOL_DIRECT)

        assertTrue(viewModel.uiState.value.loginVisible)
        assertFalse(viewModel.uiState.value.fetchConfirmVisible)
        assertEquals("直连保持改造前的强制重登", 1, auth.logoutCount)
    }

    // endregion

    // region 登录之后

    @Test
    fun `successful backend login opens the confirm dialog instead of fetching`() = runTest(dispatcher) {
        startCollecting()
        auth.session = null
        viewModel.onDataSourceSelected(DataSourceType.BACKEND)

        auth.session = session(cooldownSeconds = 42)
        viewModel.onLoginSucceeded()

        val state = viewModel.uiState.value
        assertFalse(state.loginVisible)
        assertTrue(state.fetchConfirmVisible)
        assertEquals("张三", state.confirmName)
        assertEquals(42, state.confirmCooldownSeconds)
        assertEquals("登录按钮不再是拉取按钮", 0, schedule.refreshCount)
    }

    @Test
    fun `successful direct login keeps the old behaviour and fetches immediately`() = runTest(dispatcher) {
        startCollecting()
        viewModel.onDataSourceSelected(DataSourceType.SCHOOL_DIRECT)
        auth.session = null

        viewModel.onLoginSucceeded()

        assertFalse(viewModel.uiState.value.loginVisible)
        assertEquals(1, schedule.refreshCount)
    }

    @Test
    fun `confirming the dialog is what actually fetches`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        viewModel.onDataSourceSelected(DataSourceType.BACKEND)

        viewModel.confirmFetch()

        assertEquals(1, schedule.refreshCount)
        assertEquals(DataSourceType.BACKEND, schedule.lastSource)
    }

    @Test
    fun `dismissing the dialog closes it and cancels the countdown`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session(cooldownSeconds = 30)
        viewModel.onDataSourceSelected(DataSourceType.BACKEND)

        viewModel.dismissFetchConfirm()

        val state = viewModel.uiState.value
        assertFalse(state.fetchConfirmVisible)
        assertEquals(0, state.confirmCooldownSeconds)

        advanceTimeBy(31_000L)
        testScheduler.runCurrent()
        assertEquals(0, viewModel.uiState.value.confirmCooldownSeconds)
        assertFalse(viewModel.uiState.value.fetchConfirmVisible)
    }

    // endregion

    // region 倒计时

    @Test
    fun `countdown ticks down every second`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session(cooldownSeconds = 3)
        viewModel.onDataSourceSelected(DataSourceType.BACKEND)
        assertEquals(3, viewModel.uiState.value.confirmCooldownSeconds)

        // 每个 advanceTimeBy 之后都要跟一个 runCurrent。
        advanceTimeBy(1_000L)
        testScheduler.runCurrent()
        assertEquals(2, viewModel.uiState.value.confirmCooldownSeconds)

        advanceTimeBy(2_000L)
        testScheduler.runCurrent()
        assertEquals(0, viewModel.uiState.value.confirmCooldownSeconds)
    }

    @Test
    fun `successful fetch closes the dialog`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        schedule.result = RefreshResult.Success(Schedule(totalWeeks = SCHEDULE_WEEKS))
        viewModel.onDataSourceSelected(DataSourceType.BACKEND)

        viewModel.confirmFetch()

        assertFalse(viewModel.uiState.value.fetchConfirmVisible)
        assertEquals(
            listOf(context.getString(R.string.notice_refresh_success, SCHEDULE_WEEKS)),
            notices.map { it.text },
        )
    }

    // endregion

    // region 失败分派

    @Test
    fun `429 keeps the dialog open and re-arms the countdown`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        schedule.refreshHook = { auth.session = session(cooldownSeconds = 17) }
        schedule.result = RefreshResult.Failure(AppError.RateLimited(retryAfterSeconds = 17))

        viewModel.onDataSourceSelected(DataSourceType.BACKEND)
        assertEquals("拉之前没有冷却", 0, viewModel.uiState.value.confirmCooldownSeconds)

        viewModel.confirmFetch()

        val state = viewModel.uiState.value
        assertTrue("被冷却打回不应该收起窗口", state.fetchConfirmVisible)
        assertEquals("新冷却要立刻反映到倒计时", 17, state.confirmCooldownSeconds)
    }

    @Test
    fun `401 closes the dialog and sends the user back to login`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        schedule.result = RefreshResult.Failure(AppError.LoginRequired())

        viewModel.onDataSourceSelected(DataSourceType.BACKEND)
        viewModel.confirmFetch()

        val state = viewModel.uiState.value
        assertFalse(state.fetchConfirmVisible)
        assertTrue(state.loginVisible)
        assertEquals(1, auth.logoutCount)
    }

    @Test
    fun `network failure keeps the dialog open for a retry`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        schedule.result = RefreshResult.Failure(AppError.Unreachable)

        viewModel.onDataSourceSelected(DataSourceType.BACKEND)
        viewModel.confirmFetch()

        assertTrue(viewModel.uiState.value.fetchConfirmVisible)
        assertFalse(viewModel.uiState.value.loginVisible)
        assertEquals(listOf(context.getString(R.string.error_unreachable)), notices.map { it.text })
    }

    // endregion

    // region 成绩

    @Test
    fun `grades refresh with a live session opens the grades confirm dialog`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session(gradesCooldownSeconds = 25)
        viewModel.openGrades()

        viewModel.requestGradesRefresh()

        val state = viewModel.uiState.value
        assertTrue(state.gradesVisible)
        assertTrue(state.fetchConfirmVisible)
        assertFalse("会话有效不该再要验证码", state.loginVisible)
        assertEquals(FetchTarget.GRADES, state.confirmTarget)
        assertEquals("倒计时读的是成绩那一路冷却", 25, state.confirmCooldownSeconds)
        assertEquals("确认之前不该拉数据", 0, grades.refreshCount)
        assertEquals("成绩流程不碰课表", 0, schedule.refreshCount)
    }

    @Test
    fun `grades cooldown is independent from schedule cooldown`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session(cooldownSeconds = 40, gradesCooldownSeconds = 0)
        viewModel.openGrades()

        viewModel.requestGradesRefresh()

        assertEquals(FetchTarget.GRADES, viewModel.uiState.value.confirmTarget)
        assertEquals("课表冷却不该影响成绩确认窗口", 0, viewModel.uiState.value.confirmCooldownSeconds)
    }

    @Test
    fun `grades refresh without a session logs in and returns to the grades confirm`() = runTest(dispatcher) {
        startCollecting()
        auth.session = null
        viewModel.openGrades()

        viewModel.requestGradesRefresh()
        assertTrue(viewModel.uiState.value.loginVisible)
        assertFalse(viewModel.uiState.value.fetchConfirmVisible)

        auth.session = session(gradesCooldownSeconds = 12)
        viewModel.onLoginSucceeded()

        val state = viewModel.uiState.value
        assertFalse(state.loginVisible)
        assertTrue(state.fetchConfirmVisible)
        assertEquals(FetchTarget.GRADES, state.confirmTarget)
        assertEquals(12, state.confirmCooldownSeconds)
        assertEquals("成绩登录不该顺带拉课表", 0, schedule.refreshCount)
    }

    @Test
    fun `confirming grades fetch hits the grades repository and keeps the grades dialog open`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        grades.result = GradesRefreshResult.Success(sampleGrades())
        viewModel.openGrades()
        viewModel.requestGradesRefresh()

        viewModel.confirmFetch()

        val state = viewModel.uiState.value
        assertEquals(1, grades.refreshCount)
        assertEquals("成绩确认不该拉课表", 0, schedule.refreshCount)
        assertFalse("目标达成后确认窗口关闭", state.fetchConfirmVisible)
        assertTrue("成绩对话框留在原地等仓库流更新", state.gradesVisible)
        assertEquals(
            listOf(context.getString(R.string.notice_grades_refresh_success, GRADES_COUNT)),
            notices.map { it.text },
        )
    }

    @Test
    fun `grades 429 keeps the dialog open and re-arms the grades countdown`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        grades.refreshHook = { auth.session = session(gradesCooldownSeconds = 17) }
        grades.result = GradesRefreshResult.Failure(AppError.RateLimited(retryAfterSeconds = 17))
        viewModel.openGrades()
        viewModel.requestGradesRefresh()

        viewModel.confirmFetch()

        val state = viewModel.uiState.value
        assertTrue(state.fetchConfirmVisible)
        assertEquals(FetchTarget.GRADES, state.confirmTarget)
        assertEquals(17, state.confirmCooldownSeconds)
    }

    @Test
    fun `grades 401 returns to login and after relogin the target is still grades`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        grades.result = GradesRefreshResult.Failure(AppError.LoginRequired())
        viewModel.openGrades()
        viewModel.requestGradesRefresh()

        viewModel.confirmFetch()
        assertTrue(viewModel.uiState.value.loginVisible)
        assertFalse(viewModel.uiState.value.fetchConfirmVisible)
        assertEquals(1, auth.logoutCount)

        grades.result = GradesRefreshResult.Success(sampleGrades())
        auth.session = session()
        viewModel.onLoginSucceeded()
        assertEquals(FetchTarget.GRADES, viewModel.uiState.value.confirmTarget)
    }

    @Test
    fun `schedule refresh after a grades flow still targets schedule`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        viewModel.openGrades()
        viewModel.requestGradesRefresh()
        viewModel.dismissFetchConfirm()
        viewModel.dismissGrades()

        viewModel.onDataSourceSelected(DataSourceType.BACKEND)

        assertEquals(FetchTarget.SCHEDULE, viewModel.uiState.value.confirmTarget)
        viewModel.confirmFetch()
        assertEquals(1, schedule.refreshCount)
        assertEquals(0, grades.refreshCount)
    }

    // endregion

    // region 登出

    @Test
    fun `logout discards the session and returns to the login window`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        viewModel.onDataSourceSelected(DataSourceType.BACKEND)
        assertTrue(viewModel.uiState.value.fetchConfirmVisible)

        viewModel.logout()

        val state = viewModel.uiState.value
        assertEquals("会话要连同磁盘副本一起丢弃", 1, auth.logoutCount)
        assertFalse(state.fetchConfirmVisible)
        assertTrue("直接回到登录窗口，不要让用户自己再点一次", state.loginVisible)
        assertEquals(
            listOf(context.getString(R.string.notice_logged_out)),
            notices.map { it.text },
        )
    }

    @Test
    fun `logout keeps the chosen data source so the login form asks the right backend`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        viewModel.onDataSourceSelected(DataSourceType.BACKEND)

        viewModel.logout()

        assertEquals(DataSourceType.BACKEND, viewModel.uiState.value.pendingDataSource)
    }

    @Test
    fun `logout while a fetch is in flight is ignored`() = runTest(dispatcher) {
        startCollecting()
        auth.session = session()
        schedule.refreshHook = { viewModel.logout() }
        viewModel.onDataSourceSelected(DataSourceType.BACKEND)

        viewModel.confirmFetch()

        assertEquals("拉取途中不允许登出", 0, auth.logoutCount)
    }

    // endregion

    // region 替身

    private class VirtualClock(
        private val scheduler: TestCoroutineScheduler,
        private val start: Long = 1_700_000_000_000L,
    ) : SessionClock {
        override fun nowMillis(): Long = start + scheduler.currentTime
    }

    private class FakeAuthRepository : AuthRepository {
        var session: LoginSession? = null
        var logoutCount = 0

        override suspend fun captcha(source: DataSourceType): CaptchaResult =
            CaptchaResult.Failure(AppError.MalformedResponse)

        override suspend fun login(credentials: LoginCredentials, source: DataSourceType): AppError? = null

        override suspend fun logout(source: DataSourceType) {
            logoutCount++
        }

        override suspend fun activeSession(source: DataSourceType): LoginSession? {
            // 只有中转站有会话
            return if (source == DataSourceType.BACKEND) session else null
        }
    }

    private class FakeScheduleRepository : ScheduleRepository {
        var result: RefreshResult = RefreshResult.Failure(AppError.Unreachable)
        var refreshCount = 0
        var lastSource: DataSourceType? = null

        /** refresh() 调用前触发。 */
        var refreshHook: () -> Unit = {}

        override val schedule: Flow<Schedule?> = MutableStateFlow(null)
        override suspend fun cached(): Schedule? = null
        override suspend fun hasCache() = false

        override suspend fun refresh(source: DataSourceType): RefreshResult {
            refreshCount++
            lastSource = source
            refreshHook()
            return result
        }

        override suspend fun poolSummaries(): PoolListResult = PoolListResult.Success(emptyList())
        override suspend fun refreshFromPool(key: String): RefreshResult = result
        override suspend fun deleteCourse(course: Course) = null
        override suspend fun loadSample() = null
    }

    private class FakeGradesRepository : GradesRepository {
        var result: GradesRefreshResult = GradesRefreshResult.Failure(AppError.Unreachable)
        var refreshCount = 0

        /** refresh() 调用前触发。 */
        var refreshHook: () -> Unit = {}

        override val grades: Flow<Grades?> = MutableStateFlow(null)
        override suspend fun cached(): Grades? = null

        override suspend fun refresh(): GradesRefreshResult {
            refreshCount++
            refreshHook()
            return result
        }
    }

    private class FakeTimeTableRepository : TimeTableRepository {
        override val selectedSeason: Flow<TimeTableSeason> = MutableStateFlow(TimeTableSeason.SUMMER)
        override val timeTables: Flow<Map<TimeTableSeason, TimeTable>> =
            MutableStateFlow(emptyMap<TimeTableSeason, TimeTable>())

        override suspend fun select(season: TimeTableSeason) = Unit
        override suspend fun updateSection(
            season: TimeTableSeason,
            bigSectionIndex: Int,
            sectionIndex: Int,
            start: LocalTime,
            end: LocalTime,
        ) = false

        override suspend fun restoreDefaults(season: TimeTableSeason) = false
    }

    private class FakeSettingsRepository : SettingsRepository {
        override val rememberLogin: Flow<Boolean> = MutableStateFlow(false)
        override val layout: Flow<ScheduleLayout> = MutableStateFlow(ScheduleLayout.TABLE)
        override val showWeekend: Flow<Boolean> = MutableStateFlow(true)
        override val themeMode: Flow<ThemeMode> = MutableStateFlow(ThemeMode.SYSTEM)
        override val staggeredTimes: Flow<Boolean> = MutableStateFlow(false)
        override val termStartDate: Flow<LocalDate?> = MutableStateFlow(LocalDate.of(2026, 2, 23))
        override val termStartPrompted: Flow<Boolean> = MutableStateFlow(true)
        override val backgroundMode: Flow<ScheduleBackground> = MutableStateFlow(ScheduleBackground.SOLID)
        override val backgroundDensity: Flow<Float> = MutableStateFlow(0.6f)

        override suspend fun setLayout(layout: ScheduleLayout) = Unit
        override suspend fun setShowWeekend(showWeekend: Boolean) = Unit
        override suspend fun setStaggeredTimes(enabled: Boolean) = Unit
        override suspend fun setThemeMode(mode: ThemeMode) = Unit
        override suspend fun setTermStartDate(date: LocalDate?) = Unit
        override suspend fun markTermStartPrompted() = Unit
        override suspend fun setRememberLogin(enabled: Boolean) = Unit
        override suspend fun setBackgroundMode(mode: ScheduleBackground) = Unit
        override suspend fun setBackgroundDensity(density: Float) = Unit
    }

    private class FakeCredentialVault : CredentialVault {
        override suspend fun save(studentId: String, password: String) = true
        override suspend fun load(): RememberedLogin? = null
        override suspend fun clear() = false
    }

    private companion object {
        const val SCHEDULE_WEEKS = 20
        const val GRADES_COUNT = 2

        fun sampleGrades() = Grades(
            totalCourses = GRADES_COUNT,
            terms = listOf(
                GradeTerm(
                    term = "2024-2025-1",
                    courses = listOf(
                        GradeCourse(id = "g1", courseName = "高等数学", score = "85"),
                        GradeCourse(id = "g2", courseName = "大学英语", score = "优"),
                    ),
                ),
            ),
        )
    }

    // endregion
}