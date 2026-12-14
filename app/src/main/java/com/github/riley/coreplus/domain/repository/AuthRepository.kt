package com.github.riley.coreplus.domain.repository

import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.model.LoginSession

/**
 * 认证仓库：验证码获取 + 登录 + 会话查询。
 *
 * - [DataSourceType.BACKEND]：会话是 `Bearer token`，**加密落盘**；刷新冷却按**学号**计时，
 *   重新登录不会重置冷却。
 * - [DataSourceType.SCHOOL_DIRECT]：会话是学校 Cookie，**只存内存**，无身份信息与冷却概念。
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
     * 提交登录。成功时会话被写入对应数据源（[DataSourceType.BACKEND] 同时落盘），
     * 之后 [activeSession] 才能读到它。本方法**不会顺带拉取任何数据**。
     *
     * @param source 数据来源，必须与 [captcha] 调用时一致
     * @return 失败原因；成功时返回 null
     */
    suspend fun login(credentials: LoginCredentials, source: DataSourceType): AppError?

    /**
     * 当前可用会话，无有效会话时返回 null。
     *
     * 实现会在必要时从磁盘恢复，并把已过期的会话就地丢弃（含磁盘副本），调用方不需要自己算过期。
     *
     * @return 仅 [DataSourceType.BACKEND] 可能非 null；[DataSourceType.SCHOOL_DIRECT] 与
     *   [DataSourceType.PUBLIC_POOL] 恒为 null
     */
    suspend fun activeSession(source: DataSourceType): LoginSession?

    /** 丢弃指定数据源的会话凭据（含磁盘副本）。用户主动登出、认证失败、登录前置清理时调用。 */
    suspend fun logout(source: DataSourceType)
}

/** 登录表单的一次提交内容。[toString] 对密码与验证码作掩码。 */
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
     * @property captchaId 登录时必须原样回传的一次性句柄
     * @property imageBytes 图片原始字节，格式无关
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
