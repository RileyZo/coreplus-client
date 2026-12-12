package com.github.riley.coreplus.ui.login

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.model.LoginSession
import com.github.riley.coreplus.domain.model.ScheduleBackground
import com.github.riley.coreplus.domain.model.ScheduleLayout
import com.github.riley.coreplus.domain.model.ThemeMode
import com.github.riley.coreplus.domain.repository.AuthRepository
import com.github.riley.coreplus.domain.repository.CaptchaResult
import com.github.riley.coreplus.domain.repository.CredentialVault
import com.github.riley.coreplus.domain.repository.LoginCredentials
import com.github.riley.coreplus.domain.repository.RememberedLogin
import com.github.riley.coreplus.domain.repository.SettingsRepository
import com.github.riley.coreplus.ui.common.UiMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * [LoginViewModel] 里「记住账号和密码」相关行为的单元测试。
 *
 * 三个协作者全部替换成内存实现，因此这里考的是**编排规则**而不是存储细节
 * （加解密本身由 `CredentialVaultImplTest` 覆盖）：
 * - 只有勾选 + 登录成功才保存
 * - 取消勾选会连带删除，并且确实删掉了才提示
 * - 预填只在开关打开时发生，且不覆盖用户已输入的内容
 * - 关闭对话框清空内存表单，但不动已保存的凭据
 *
 * 用 [UnconfinedTestDispatcher] 作为 Main：假实现都不会真正挂起，
 * `viewModelScope.launch` 因此是即时完成的，断言可以紧跟在调用之后。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class LoginViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val auth = FakeAuthRepository()
    private val settings = FakeSettingsRepository()
    private val vault = FakeCredentialVault()

    private lateinit var viewModel: LoginViewModel

    /** ViewModel 发出的提示。由 [collectNotices] 灌入，断言时取 [noticeTexts]。 */
    private val notices = mutableListOf<UiMessage>()

    private fun noticeTexts(): List<String> = notices.map { it.text }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = LoginViewModel(auth, vault, settings, context, Dispatchers.IO)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * 订阅提示 Channel。
     *
     * 必须用 [backgroundScope]：`toList` 永不结束（Channel 不会自己关闭），
     * 挂在测试体上会让 `runTest` 等到超时才报 UncompletedCoroutinesError。
     */
    private fun TestScope.collectNotices() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.messages.toList(notices)
        }
    }

    /** 走一遍「打开对话框 → 填表」，返回时三个输入项都已就绪，可以直接 submit。 */
    private fun openAndFill() {
        viewModel.onDialogOpened(DataSourceType.SCHOOL_DIRECT)
        viewModel.onStudentIdChange("20230001")
        viewModel.onPasswordChange("hunter2")
        viewModel.onCaptchaCodeChange("9x7k")
    }

    // region 保存时机

    @Test
    fun `successful login should not store credentials when the box is off`() = runTest(dispatcher) {
        collectNotices()
        openAndFill()

        viewModel.submit()

        assertTrue(auth.loginCalled)
        assertNull(vault.saved)
    }

    @Test
    fun `successful login should store credentials and wipe them from memory`() = runTest(dispatcher) {
        collectNotices()
        viewModel.toggleRememberLogin(true)
        openAndFill()

        viewModel.submit()

        assertEquals("20230001" to "hunter2", vault.saved)
        // 落盘的只有密文那一份；内存里的密码仍按原约定立刻抹掉
        assertEquals("", viewModel.uiState.value.password)
        assertEquals("20230001", viewModel.uiState.value.studentId)
        assertTrue(settings.rememberLoginState.value)
    }

    @Test
    fun `failed login should not store credentials`() = runTest(dispatcher) {
        collectNotices()
        auth.loginError = AppError.CredentialsRejected(null)
        viewModel.toggleRememberLogin(true)
        openAndFill()

        viewModel.submit()

        assertNull(vault.saved)
        assertNull(vault.stored)
    }

    @Test
    fun `failing to store should tell the user instead of pretending`() = runTest(dispatcher) {
        collectNotices()
        vault.saveResult = false
        viewModel.toggleRememberLogin(true)
        openAndFill()

        viewModel.submit()

        assertEquals(listOf(context.getString(R.string.notice_credentials_save_failed)), noticeTexts())
    }

    // endregion

    // region 预填

    @Test
    fun `opening the dialog should prefill when remembering is on`() = runTest(dispatcher) {
        collectNotices()
        settings.rememberLoginState.value = true
        vault.stored = RememberedLogin("20230001", "hunter2")

        viewModel.onDialogOpened(DataSourceType.SCHOOL_DIRECT)

        assertEquals("20230001", viewModel.uiState.value.studentId)
        assertEquals("hunter2", viewModel.uiState.value.password)
        assertTrue(viewModel.uiState.value.rememberLogin)
    }

    @Test
    fun `opening the dialog should not prefill when remembering is off`() = runTest(dispatcher) {
        collectNotices()
        // 之前存过、后来把开关关了（正常情况下会连带删除，这里只验证读取不看残值）
        vault.stored = RememberedLogin("20230001", "hunter2")

        viewModel.onDialogOpened(DataSourceType.SCHOOL_DIRECT)

        assertEquals("", viewModel.uiState.value.studentId)
        assertEquals("", viewModel.uiState.value.password)
        assertFalse(viewModel.uiState.value.rememberLogin)
    }

    @Test
    fun `prefill should not overwrite what the user already typed`() = runTest(dispatcher) {
        collectNotices()
        settings.rememberLoginState.value = true
        vault.stored = RememberedLogin("20230001", "hunter2")
        viewModel.onPasswordChange("typed-by-hand")

        viewModel.onDialogOpened(DataSourceType.SCHOOL_DIRECT)

        assertEquals("20230001", viewModel.uiState.value.studentId)
        assertEquals("typed-by-hand", viewModel.uiState.value.password)
    }

    @Test
    fun `closing the dialog should clear the form but keep stored credentials`() = runTest(dispatcher) {
        collectNotices()
        settings.rememberLoginState.value = true
        vault.stored = RememberedLogin("20230001", "hunter2")
        viewModel.onDialogOpened(DataSourceType.SCHOOL_DIRECT)

        viewModel.clear()

        assertEquals("", viewModel.uiState.value.studentId)
        assertEquals("", viewModel.uiState.value.password)
        assertNotNull(vault.stored)

        // 复位 prefilled：重新打开对话框仍能填充
        viewModel.onDialogOpened(DataSourceType.BACKEND)
        assertEquals("hunter2", viewModel.uiState.value.password)
    }

    // endregion

    // region 取消勾选即清除

    @Test
    fun `unchecking should delete stored credentials and notify`() = runTest(dispatcher) {
        collectNotices()
        settings.rememberLoginState.value = true
        vault.stored = RememberedLogin("20230001", "hunter2")
        viewModel.onDialogOpened(DataSourceType.SCHOOL_DIRECT)

        viewModel.toggleRememberLogin(false)

        assertNull(vault.stored)
        assertFalse(settings.rememberLoginState.value)
        assertEquals(listOf(context.getString(R.string.notice_credentials_cleared)), noticeTexts())
    }

    @Test
    fun `unchecking with nothing stored should not claim a deletion`() = runTest(dispatcher) {
        collectNotices()
        viewModel.onDialogOpened(DataSourceType.SCHOOL_DIRECT)

        viewModel.toggleRememberLogin(false)

        assertTrue("没删掉任何东西就不该提示「已清除」", noticeTexts().isEmpty())
    }

    // endregion

    // region 掩码

    @Test
    fun `remembered login must not leak the password via toString`() {
        assertTrue(RememberedLogin("20230001", "hunter2").toString().contains("***"))
        assertTrue(LoginCredentials("20230001", "hunter2", "id", "code").toString().contains("***"))
    }

    // endregion

    private class FakeAuthRepository : AuthRepository {
        var loginCalled = false
        var loginError: AppError? = null

        override suspend fun captcha(source: DataSourceType): CaptchaResult =
            // 验证码取不到不影响本文件的断言：refreshCaptcha 不会动学号与密码字段
            CaptchaResult.Failure(AppError.MalformedResponse)

        override suspend fun login(credentials: LoginCredentials, source: DataSourceType): AppError? {
            loginCalled = true
            return loginError
        }

        // 本文件只跑凭据与表单路径，不关心会话：空内容即可
        override suspend fun logout(source: DataSourceType) = Unit

        override suspend fun activeSession(source: DataSourceType): LoginSession? = null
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

    private class FakeCredentialVault : CredentialVault {
        var stored: RememberedLogin? = null
        var saved: Pair<String, String>? = null
        var saveResult = true

        override suspend fun save(studentId: String, password: String): Boolean {
            saved = studentId to password
            if (saveResult) stored = RememberedLogin(studentId, password)
            return saveResult
        }

        override suspend fun load(): RememberedLogin? = stored

        override suspend fun clear(): Boolean {
            val had = stored != null
            stored = null
            return had
        }
    }
}