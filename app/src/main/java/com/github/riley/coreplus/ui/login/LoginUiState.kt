package com.github.riley.coreplus.ui.login

import androidx.compose.ui.graphics.ImageBitmap

/**
 * 登录窗口的状态。`captchaId` 不在此处，由 [LoginViewModel] 私有持有。
 *
 * @property captchaLoading 正在向后端请求验证码图片
 * @property captchaFailed 验证码获取或解码失败，UI 显示「点击重试」
 * @property captchaImage 已解码的验证码图片
 * @property errorText 已解析好的错误文案，直接展示
 * @property loginSucceeded 登录成功。UI 观察它来关闭对话框并触发课表拉取
 * @property rememberLogin 「记住账号和密码」勾选状态，为持久化偏好（默认 false）的当前值
 */
data class LoginUiState(
    val captchaLoading: Boolean = false,
    val captchaFailed: Boolean = false,
    val captchaImage: ImageBitmap? = null,
    val studentId: String = "",
    val password: String = "",
    val captchaCode: String = "",
    val passwordVisible: Boolean = false,
    val submitting: Boolean = false,
    val errorText: String? = null,
    val loginSucceeded: Boolean = false,
    val rememberLogin: Boolean = false,
) {
    /** 「登录」按钮是否可点。 */
    val canSubmit: Boolean get() = !submitting && !captchaLoading && studentId.isNotBlank() &&
        password.isNotBlank() && captchaCode.isNotBlank()
}
