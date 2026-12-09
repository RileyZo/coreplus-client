package com.github.riley.coreplus.domain.repository

import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.DataSourceType

/**
 * 认证仓库：验证码获取 + 登录。
 *
 * 学校教务系统是两段式的
 * （先取验证码图片、再连同账号密码一起提交），后端代为持有学校会话，
 * 并把该会话的句柄以 token 形式下发。
 *
 * **会话凭据从不落盘**（技术设计文档 §1）：token 与学校 Cookie 只存内存单例，进程被回收即消失。
 *
 * 学号与密码**默认也不落盘**（只存在于 Compose 状态、对话框关闭即清空），
 * 但用户显式勾选「记住账号和密码」后会走 [CredentialVault]：那是另一套代码负责的
 * Keystore 加密存储，与本仓库无关，也不会延长任何会话凭据的存活时间。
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
     * 提交登录。成功后会话凭据（token 或 cookie）被写入对应数据源，
     * 之后 [ScheduleRepository.refresh] 才能工作。
     *
     * @param source 数据来源，必须与 [captcha] 调用时一致
     * @return 失败原因；成功时返回 null
     */
    suspend fun login(credentials: LoginCredentials, source: DataSourceType): AppError?

    /** 清空指定数据源的会话凭据。刷新流程开始时与收到认证失败时调用。 */
    fun logout(source: DataSourceType)

    /** 指定数据源是否已有可用会话凭据。 */
    fun hasToken(source: DataSourceType): Boolean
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
