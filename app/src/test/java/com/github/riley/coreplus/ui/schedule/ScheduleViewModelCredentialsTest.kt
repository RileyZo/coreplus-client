package com.github.riley.coreplus.ui.schedule

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.riley.coreplus.R
import com.github.riley.coreplus.data.local.BackgroundImageStore
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.DataSourceType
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

/**
 * [ScheduleViewModel] 中「记住账号和密码」两个入口的单元测试。
 *
 * 只覆盖本功能加进这个 ViewModel 的部分，课表渲染逻辑不在这里重复验证：
 * - 关闭开关会连带删除凭据，并且**确实删掉了**才提示
 * - 「清除已保存的凭据」只删数据，**不动开关**
 * - 本机本来没内容时，清除给出的是「没有保存过」而不是「已清除」
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ScheduleViewModelCredentialsTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val settings = FakeSettingsRepository()
    private val vault = FakeCredentialVault()

    /** 冻结时钟：本文件不断言倒计时，但 ViewModel 构造需要它。 */
    private val clock = SessionClock { 1_700_000_000_000L }

    private lateinit var viewModel: ScheduleViewModel
    private val notices = mutableListOf<UiMessage>()

    private fun noticeTexts(): List<String> = notices.map { it.text }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = ScheduleViewModel(
            scheduleRepository = FakeScheduleRepository(),
            gradesRepository = FakeGradesRepository(),
            timeTableRepository = FakeTimeTableRepository(),
            settingsRepository = settings,
            authRepository = FakeAuthRepository(),
            credentialVault = vault,
            // 真实存储 + Robolectric 上下文：本测试不导背景图，exists() 恒为 false，不影响断言
            backgroundImageStore = BackgroundImageStore(context),
            clock = clock,
            context = context,
            defaultDispatcher = dispatcher,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** StateFlow 只在有订阅者时才推进，因此测试前必须先挂上两个 backgroundScope 收集器。 */
    private fun TestScope.startCollecting() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.messages.toList(notices) }
    }

    @Test
    fun `turning remembering off should delete credentials and notify`() = runTest(dispatcher) {
        startCollecting()
        settings.rememberLoginState.value = true
        vault.stored = RememberedLogin("20230001", "hunter2")

        viewModel.toggleRememberLogin()

        assertFalse(settings.rememberLoginState.value)
        assertNull(vault.stored)
        assertEquals(listOf(context.getString(R.string.notice_credentials_cleared)), noticeTexts())
    }

    @Test
    fun `turning remembering off without stored credentials should stay quiet`() = runTest(dispatcher) {
        startCollecting()
        settings.rememberLoginState.value = true

        viewModel.toggleRememberLogin()

        assertFalse(settings.rememberLoginState.value)
        assertTrue("没删掉东西就不该报「已清除」", noticeTexts().isEmpty())
    }

    @Test
    fun `turning remembering on should not touch the vault`() = runTest(dispatcher) {
        startCollecting()
        assertFalse(viewModel.uiState.value.rememberLogin)

        viewModel.toggleRememberLogin()

        assertTrue(settings.rememberLoginState.value)
        assertTrue(viewModel.uiState.value.rememberLogin)
        assertTrue(noticeTexts().isEmpty())
    }

    @Test
    fun `clearing credentials should keep the switch as it is`() = runTest(dispatcher) {
        startCollecting()
        settings.rememberLoginState.value = true
        vault.stored = RememberedLogin("20230001", "hunter2")

        viewModel.clearRememberedLogin()

        assertNull(vault.stored)
        // 按钮就在开关旁边：是否继续记住留给用户，不能被按钮顺手关掉
        assertTrue(settings.rememberLoginState.value)
        assertTrue(viewModel.uiState.value.rememberLogin)
        assertEquals(listOf(context.getString(R.string.notice_credentials_cleared)), noticeTexts())
    }

    @Test
    fun `clearing with nothing stored should say so instead of claiming success`() = runTest(dispatcher) {
        startCollecting()

        viewModel.clearRememberedLogin()

        assertEquals(listOf(context.getString(R.string.notice_credentials_none)), noticeTexts())
    }

    // region 替身

    private class FakeCredentialVault : CredentialVault {
        var stored: RememberedLogin? = null

        override suspend fun save(studentId: String, password: String): Boolean {
            stored = RememberedLogin(studentId, password)
            return true
        }

        override suspend fun load(): RememberedLogin? = stored

        override suspend fun clear(): Boolean {
            val had = stored != null
            stored = null
            return had
        }
    }

    private class FakeSettingsRepository : SettingsRepository {
        val rememberLoginState = MutableStateFlow(false)

        override val rememberLogin: Flow<Boolean> = rememberLoginState
        override val layout: Flow<ScheduleLayout> = MutableStateFlow(ScheduleLayout.TABLE)
        override val showWeekend: Flow<Boolean> = MutableStateFlow(true)
        override val themeMode: Flow<ThemeMode> = MutableStateFlow(ThemeMode.SYSTEM)
        override val staggeredTimes: Flow<Boolean> = MutableStateFlow(false)
        override val termStartDate: Flow<LocalDate?> = MutableStateFlow(null)
        override val termStartPrompted: Flow<Boolean> = MutableStateFlow(false)
        override val backgroundMode: Flow<ScheduleBackground> = MutableStateFlow(ScheduleBackground.SOLID)
        override val backgroundDensity: Flow<Float> = MutableStateFlow(0.6f)

        override suspend fun setLayout(layout: ScheduleLayout) = Unit
        override suspend fun setShowWeekend(showWeekend: Boolean) = Unit
        override suspend fun setStaggeredTimes(enabled: Boolean) = Unit
        override suspend fun setThemeMode(mode: ThemeMode) = Unit
        override suspend fun setTermStartDate(date: LocalDate?) = Unit
        override suspend fun markTermStartPrompted() = Unit
        override suspend fun setRememberLogin(enabled: Boolean) {
            rememberLoginState.value = enabled
        }

        override suspend fun setBackgroundMode(mode: ScheduleBackground) = Unit
        override suspend fun setBackgroundDensity(density: Float) = Unit
    }

    private class FakeScheduleRepository : ScheduleRepository {
        override val schedule: Flow<Schedule?> = MutableStateFlow(null)
        override suspend fun cached(): Schedule? = null
        override suspend fun hasCache() = false
        override suspend fun refresh(source: DataSourceType): RefreshResult =
            RefreshResult.Failure(AppError.Unreachable)

        // 本测试只跑凭据相关路径，不碰公共池；给中性空实现
        override suspend fun poolSummaries(): PoolListResult = PoolListResult.Success(emptyList())
        override suspend fun refreshFromPool(key: String): RefreshResult =
            RefreshResult.Failure(AppError.Unreachable)

        override suspend fun deleteCourse(course: Course) = null
        override suspend fun loadSample() = null
    }

    /** 空内容即可：[ScheduleViewModel.buildState] 拿不到时会回退到 `TimeTableDefaults`。 */
    private class FakeGradesRepository : GradesRepository {
        override val grades: Flow<Grades?> = MutableStateFlow(null)
        override suspend fun cached(): Grades? = null
        override suspend fun refresh(): GradesRefreshResult =
            GradesRefreshResult.Failure(AppError.Unreachable)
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

    private class FakeAuthRepository : AuthRepository {
        override suspend fun captcha(source: DataSourceType): CaptchaResult =
            CaptchaResult.Failure(AppError.MalformedResponse)

        override suspend fun login(credentials: LoginCredentials, source: DataSourceType): AppError? = null
        override suspend fun logout(source: DataSourceType) = Unit

        /** 本测试只跑凭据路径，不碰拉取流程：没有会话即可。 */
        override suspend fun activeSession(source: DataSourceType): LoginSession? = null
    }

    // endregion
}