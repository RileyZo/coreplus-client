package com.github.riley.coreplus.ui.login

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.riley.coreplus.R
import com.github.riley.coreplus.di.DefaultDispatcher
import com.github.riley.coreplus.domain.error.requiresNewCaptcha
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.repository.AuthRepository
import com.github.riley.coreplus.domain.repository.CaptchaResult
import com.github.riley.coreplus.domain.repository.CredentialVault
import com.github.riley.coreplus.domain.repository.LoginCredentials
import com.github.riley.coreplus.domain.repository.SettingsRepository
import com.github.riley.coreplus.ui.common.UiMessage
import com.github.riley.coreplus.ui.common.toUserMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * 登录窗口的 ViewModel：验证码获取 + 登录提交。
 *
 * ## 双数据源支持
 *
 * 通过 [dataSource] 字段控制使用哪个后端：
 * - [DataSourceType.BACKEND]：走 CorePlus 后端中转
 * - [DataSourceType.SCHOOL_DIRECT]：直连学校教务系统
 *
 * 数据源在对话框打开时通过 [refreshCaptcha] 的参数传入，
 * 之后所有操作（验证码刷新、登录提交）都使用该数据源。
 *
 * ## captchaId 是一次性的（后端模式）
 *
 * 约定：无论登录成功还是失败，一次 `POST /auth/login` 之后
 * `captchaId` 立即作废（学校侧的验证码校验一次就失效）。因此
 * [submit] 在**任何失败分支**都会调用 [refreshCaptcha]——具体由
 * [requiresNewCaptcha] 判定，将来新增错误类型时编译器不会漏掉这里，
 * 但需要人工确认它是否该触发换图。
 *
 * 学校直连模式不使用 captchaId（会话由 cookie 维持），但验证码仍然是一次性的。
 *
 * ## 凭据与会话何时落盘
 *
 * 两者走不同的仓库，受不同的规则管：
 * - **后端会话（token）无条件落盘**：登录成功后由 `BackendSessionManager` 写入
 *   `session_vault.enc`，**不受本页那个复选框影响**（技术设计文档 §6.8）。
 *   token 是登录结果而不是可拿去登录的凭据，所以关掉「记住账号和密码」不应作废已建立的会话。
 * - **学校 Cookie 仍只存内存**，进程被回收即消失。
 *
 * 学号与密码默认也只存在于 [state]（[clear] 在对话框关闭时重置整个状态），
 * 但用户可以在表单里勾选「记住账号和密码」：
 * - 只有**登录成功**后才会写入，失败的密码没资格被记住；
 * - 写入交给 [CredentialVault]，密文以 Keystore 硬件密钥加密，磁盘上不存在明文；
 * - 取消勾选会**立即删除**已保存的凭据，而不是仅仅不再填充；
 * - 开关与清除入口同时出现在本对话框与「更多设置」里，二者读写同一份偏好，
 *   不会漂移到两种状态（这也是为什么开关状态在 [onDialogOpened] 里从仓库重读）。
 *
 * 无论是否勾选，成功之后内存里的密码都会被抹掉（见 [submit]），与旧行为一致。
 *
 * ## 生命周期
 *
 * `Dialog` 不会改变 `LocalViewModelStoreOwner`，所以本 ViewModel 实际由 Activity 持有，
 * 关闭对话框并不会销毁它。因此**不依赖 `init` 拉验证码**：
 * 对话框每次打开时通过 `DisposableEffect` 显式调用 [refreshCaptcha]，
 * 关闭时调用 [clear]，避免复用到一张早已过期的验证码。
 */
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val credentialVault: CredentialVault,
    private val settingsRepository: SettingsRepository,
    @ApplicationContext private val context: Context,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val state = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = state.asStateFlow()

    /** 当前验证码句柄。属于数据而非展示内容，因此不放进 [LoginUiState]。 */
    private var captchaId: String? = null

    /** 当前使用的数据源。在 refreshCaptcha() 中设置，submit() 中使用。 */
    private var dataSource: DataSourceType = DataSourceType.BACKEND

    /**
     * 本次对话框生命周期内是否已用保存的凭据填过表。
     *
     * 没有这个标志的话，登录失败后自动刷新验证码会把用户刚改过的学号/密码重新盖一遍。
     * [clear] 会复位它，因此下次打开对话框仍能填充。
     */
    private var prefilled = false

    /** 一次性提示（如「已清除保存的账号和密码」）。与 ScheduleViewModel 同样走 Channel，避免旋转后重弹。 */
    private val _messages = Channel<UiMessage>(Channel.BUFFERED)
    val messages: Flow<UiMessage> = _messages.receiveAsFlow()

    /**
     * 拉一张新验证码。会清空已输入的验证码文本，因为旧答案必然作废。
     *
     * @param source 数据源类型，决定从哪个后端获取验证码
     * @param keepError 是否保留当前的错误信息。登录失败后自动刷新时应为 true，
     *   以避免错误信息闪烁消失；用户主动刷新时应为 false。
     */
    fun refreshCaptcha(source: DataSourceType, keepError: Boolean = false) {
        dataSource = source
        viewModelScope.launch {
            captchaId = null
            state.update {
                it.copy(
                    captchaLoading = true,
                    captchaFailed = false,
                    captchaCode = "",
                    errorText = if (keepError) it.errorText else null,
                )
            }

            when (val result = authRepository.captcha(source)) {
                is CaptchaResult.Failure -> state.update {
                    it.copy(
                        captchaLoading = false,
                        captchaFailed = true,
                        captchaImage = null,
                        errorText = result.error.toUserMessage(context),
                    )
                }

                is CaptchaResult.Success -> {
                    val image = decode(result.imageBytes)
                    if (image == null) {
                        state.update {
                            it.copy(
                                captchaLoading = false,
                                captchaFailed = true,
                                errorText = context.getString(R.string.error_malformed_response),
                            )
                        }
                    } else {
                        captchaId = result.captchaId
                        state.update {
                            it.copy(
                                captchaLoading = false,
                                captchaFailed = false,
                                captchaImage = image,
                                errorText = if (keepError) it.errorText else null,
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * 登录对话框每次打开时调用（见 `LoginDialog` 的 `DisposableEffect`）。
     *
     * 两件必须做的事：拉一张新验证码（避开已过期的旧图），以及按开关决定是否预填凭据。
     * 预填只发生在字段为空时，不覆盖用户已经输入的内容。
     */
    fun onDialogOpened(source: DataSourceType) {
        viewModelScope.launch {
            val enabled = runCatching { settingsRepository.rememberLogin.first() }
                .getOrDefault(defaultValue = false)
            state.update { it.copy(rememberLogin = enabled) }
            if (enabled && !prefilled) prefillFromVault()
        }
        refreshCaptcha(source)
    }

    /** 读出已保存的凭据并填入空字段。解不开 / 没保存过时静默跳过，表单就是普通的空表单。 */
    private suspend fun prefillFromVault() {
        prefilled = true
        val remembered = credentialVault.load() ?: return
        state.update {
            it.copy(
                studentId = it.studentId.ifBlank { remembered.studentId },
                password = it.password.ifBlank { remembered.password },
            )
        }
    }

    /**
     * 勾选 / 取消「记住账号和密码」。
     *
     * 取消时连带删除已存凭据：只改开关不删数据，用户以为关掉了但密码还在磁盘上。
     * 确实删掉了东西才提示，没存过就不虚报「已清除」。
     */
    fun toggleRememberLogin(checked: Boolean) {
        state.update { it.copy(rememberLogin = checked, errorText = null) }
        viewModelScope.launch {
            settingsRepository.setRememberLogin(checked)
            if (!checked && credentialVault.clear()) {
                _messages.send(UiMessage(context.getString(R.string.notice_credentials_cleared)))
            }
        }
    }

    /** 图片解码是 CPU 活，放到后台线程；验证码虽小，也不该在主线程做。 */
    private suspend fun decode(bytes: ByteArray): ImageBitmap? = withContext(defaultDispatcher) {
        val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            .onFailure { Log.w(TAG, "验证码图片解码失败", it) }
            .getOrNull()
        bitmap?.asImageBitmap()
    }

    fun onStudentIdChange(value: String) {
        state.update { it.copy(studentId = value, errorText = null) }
    }

    fun onPasswordChange(value: String) {
        state.update { it.copy(password = value, errorText = null) }
    }

    fun onCaptchaCodeChange(value: String) {
        state.update { it.copy(captchaCode = value, errorText = null) }
    }

    fun togglePasswordVisible() {
        state.update { it.copy(passwordVisible = !it.passwordVisible) }
    }

    /**
     * 提交登录。成功后置 [LoginUiState.loginSucceeded]，由 UI 层关闭对话框。
     *
     * 本方法**不会顺带拉取课表**：拉取发生在确认窗口里用户按下按钮之后。
     */
    fun submit() {
        val current = state.value
        if (current.submitting) return

        // 本地先校验，不打无谓的网络请求——学校接口有严格配额
        val missingRes = when {
            current.studentId.isBlank() -> R.string.login_student_id_required
            current.password.isBlank() -> R.string.login_password_required
            current.captchaCode.isBlank() -> R.string.login_captcha_required
            else -> null
        }
        if (missingRes != null) {
            state.update { it.copy(errorText = context.getString(missingRes)) }
            return
        }

        val id = captchaId
        if (id == null && dataSource == DataSourceType.BACKEND) {
            // 后端模式：还没有有效验证码（首次加载失败或被消费掉了），先换一张
            // 学校直连模式不使用 captchaId，跳过此检查
            refreshCaptcha(dataSource)
            return
        }

        viewModelScope.launch {
            state.update { it.copy(submitting = true, errorText = null) }

            val error = authRepository.login(
                LoginCredentials(
                    studentId = current.studentId,
                    password = current.password,
                    captchaId = id ?: "", // 学校直连模式传空字符串
                    captchaCode = current.captchaCode,
                ),
                dataSource,
            )

            if (error == null) {
                // 先落盘再抹内存里的密码——顺序反了就再也拿不到值了。
                // 保存失败要告诉用户：默默没记住，比报错更坑。
                if (current.rememberLogin && !credentialVault.save(current.studentId, current.password)) {
                    _messages.send(UiMessage(context.getString(R.string.notice_credentials_save_failed)))
                }
                // 立刻抹掉密码；对话框随后关闭并调用 clear() 做二次清理
                state.update { it.copy(submitting = false, loginSucceeded = true, password = "", captchaCode = "") }
                return@launch
            }

            Log.w(TAG, "登录失败: $error")
            captchaId = null   // 一次性句柄，用过即废
            state.update {
                it.copy(submitting = false, errorText = error.toUserMessage(context))
            }
            // 验证码或密码错误都会让学校侧验证码作废，必须换图；
            // 网络类错误（连不上、超时）则不必浪费一次学校请求
            if (error.requiresNewCaptcha) refreshCaptcha(dataSource, keepError = true)
        }
    }

    /** 对话框关闭时调用：抹掉学号、密码、验证码与图片（已加密保存的凭据不受影响）。 */
    fun clear() {
        captchaId = null
        dataSource = DataSourceType.BACKEND
        prefilled = false
        state.value = LoginUiState()
    }

    private companion object {
        const val TAG = "LoginViewModel"
    }
}
