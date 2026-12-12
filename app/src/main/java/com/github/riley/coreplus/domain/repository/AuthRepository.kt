package com.github.riley.coreplus.domain.repository

import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.model.LoginSession

/**
 * 认证仓库：验证码获取 + 登录 + 会话查询。
 *
 * 学校教务系统是两段式的
 * （先取验证码图片、再连同账号密码一起提交），后端代为持有学校会话，
 * 并把该会话的句柄以 token 形式下发。
 *
 * ## 两个来源的会话存法不同
 *
 * - [DataSourceType.BACKEND]：会话是 `Bearer token`，**加密落盘**（`session_vault.enc`）。
 *   后端把刷新冷却改为按**学号**计时后，重新登录并不会重置冷却，
 *   因此「重启就丢会话」只剩代价没有收益。完整理由见 [SessionVault]。
 * - [DataSourceType.SCHOOL_DIRECT]：会话是学校 Cookie，**仍只存内存**。它没有可展示的
 *   身份信息与冷却概念，直连路径保持原有的「每次刷新重新登录」。
 *
 * 学号与密码**默认也不落盘**（只存在于 Compose 状态、对话框关闭即清空），
 * 但用户显式勾选「记住账号和密码」后会走 [CredentialVault]：那是另一套代码负责的
 * Keystore 加密存储，与本仓库无关，也不会延长任何会话的存活时间。
 */
interface AuthRepository {

    /**
     * 获取一张新验证码。
     *
     * @param source 数据来源。[DataSourceType.BACKEND] 走后端中转，
     *   [DataSourceType.SCHOOL_DIRECT] 直连学校教务系统。
     */
    suspend fun captcha(source: DataSourceType): CaptchaResult

    /**
     * 提交登录。
     *
     * 成功时会话被写入对应数据源（[DataSourceType.BACKEND] 还会同时落盘），
     * 之后 [activeSession] 能读到它，[ScheduleRepository.refresh] 才能工作。
     *
     * 本方法**不会顺带拉取任何数据**：登录成功不等于用户要拉数据，
     * 中间隔一道拉取确认窗口（姓名/学号 + 冷却倒计时）。
     *
     * @param source 数据来源，必须与 [captcha] 调用时一致
     * @return 失败原因；成功时返回 null
     */
    suspend fun login(credentials: LoginCredentials, source: DataSourceType): AppError?

    /**
     * 当前可用会话，无有效会话时返回 null。
     *
     * 这是拉取流程的**入口判定**：非 null → 直接进拉取确认窗口；null → 先走登录窗口。
     * 实现会在必要时从磁盘恢复，并把已过期的会话就地丢弃（含磁盘副本），
     * 因此调用方不需要自己算过期。
     *
     * 只对 [DataSourceType.BACKEND] 返回值；[DataSourceType.SCHOOL_DIRECT] 永远返回 null
     * （学校会话只有 Cookie、没有可展示的身份与冷却信息），
     * [DataSourceType.PUBLIC_POOL] 同样为 null（全程匿名）。
     */
    suspend fun activeSession(source: DataSourceType): LoginSession?

    /** 丢弃指定数据源的会话凭据（含磁盘副本）。用户主动登出、认证失败、登录前置清理时调用。 */
    suspend fun logout(source: DataSourceType)
}

/**
 * 登录表单的一次提交内容。
 *
 * 重写 [toString] 把密码与验证码作掩码处理，避免明文被打进日志或崩溃报告。
 */
class LoginCredentials(
    val studentId: String,
    val password: String,
    val captchaId: String,
    val captchaCode: String,
) {
    override fun toString(): String =
        "LoginCredentials(studentId=$studentId, password=***, captchaId=$captchaId, captchaCode=***)"
}

/** [AuthRepository.captcha] 的结果。 */
sealed interface CaptchaResult {

    /**
     * 取到验证码。
     *
     * 刻意不用 `data class`：[imageBytes] 是 [ByteArray]，
     * 自动生成的 `equals`/`hashCode` 只比较引用，会产生误导（编译器也会告警）。
     *
     * @property captchaId 登录时必须原样回传的一次性句柄
     * @property imageBytes 图片原始字节，UI 层用 `BitmapFactory` 解码，格式无关
     * @property expiresInSeconds 有效期秒数，后端未提供时为 null
     */
    class Success(
        val captchaId: String,
        val imageBytes: ByteArray,
        val expiresInSeconds: Int?,
    ) : CaptchaResult

    /** 取验证码失败。UI 应展示错误并提供「点击重试」。 */
    data class Failure(val error: AppError) : CaptchaResult
}
