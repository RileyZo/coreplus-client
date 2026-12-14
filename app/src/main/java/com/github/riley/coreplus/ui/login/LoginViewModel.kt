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
 * [dataSource] 在对话框打开时由 [refreshCaptcha] 的参数传入，之后的验证码刷新与登录提交都用它。
 *
 * `captchaId` 是一次性句柄：一次 `POST /auth/login` 之后无论成败都立即作废。
 * [submit] 的失败分支按 [requiresNewCaptcha] 决定是否调用 [refreshCaptcha] 换图。
 * 学校直连模式不使用 `captchaId`（会话由 cookie 维持），验证码仍是一次性的。
 *
 * 落盘规则：
 * - 后端会话（token）登录成功后无条件写入 `session_vault.enc`，不受「记住账号和密码」开关影响；
 * - 学校 Cookie 只存内存；
 * - 学号与密码只在勾选「记住账号和密码」且登录成功后交给 [CredentialVault] 写入，
 *   取消勾选立即删除已存凭据；
 * - 无论是否勾选，登录成功后内存里的密码都会被抹掉（见 [submit]）。
 *
 * 本 ViewModel 由 Activity 持有，关闭对话框不会销毁它；不在 `init` 里拉验证码，
 * 每次打开调 [onDialogOpened]，关闭调 [clear]。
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

    /** 当前验证码句柄，一次性；不放进 [LoginUiState]。 */
    private var captchaId: String? = null

    /** 当前使用的数据源。在 refreshCaptcha() 中设置，submit() 中使用。 */
    private var dataSource: DataSourceType = DataSourceType.BACKEND

    /** 本次对话框生命周期内是否已用保存的凭据填过表。[clear] 会复位它。 */
    private var prefilled = false

    /** 一次性提示（如「已清除保存的账号和密码」）：走 Channel 发出，不进状态。 */
    private val _messages = Channel<UiMessage>(Channel.BUFFERED)
    val messages: Flow<UiMessage> = _messages.receiveAsFlow()

    /**
     * 拉一张新验证码，同时清空已输入的验证码文本。
     *
     * @param source 数据源类型，决定从哪个后端获取验证码
     * @param keepError 是否保留当前错误信息：登录失败后的自动刷新传 true，用户主动刷新传 false。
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
     * 登录对话框每次打开时调用（见 `LoginDialog` 的 `DisposableEffect`）：
     * 拉一张新验证码，并按开关决定是否预填凭据。预填只填空字段，不覆盖已输入内容。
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
     * 勾选 / 取消「记住账号和密码」，取消时连带删除已存凭据。
     * 确实删除了内容才发提示，原本无内容时不提示。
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
                // 先落盘，再清内存里的密码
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
            // 验证码 / 密码错误需换图，网络类错误不换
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
