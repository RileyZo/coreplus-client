package com.github.riley.coreplus.data.remote.dto

import com.github.riley.coreplus.domain.model.LoginSession
import com.github.riley.coreplus.domain.repository.LoginCredentials
import kotlinx.serialization.Serializable

/** `GET /api/auth/captcha` 的响应，验证码图片由后端原样透传、以 Base64 内联在 JSON 中。 */
@Serializable
data class CaptchaResponseDto(
    /** 一次性句柄，登录时必须原样回传。 */
    val captchaId: String,
    /** 图片原始字节的 Base64，不含 `data:` 前缀、不换行。 */
    val imageBase64: String,
    /** 图片 MIME 类型，仅供排查，客户端不依赖此字段。 */
    val imageMediaType: String? = null,
    /** 有效期（秒）。 */
    val expiresIn: Int? = null,
)

/** `POST /api/auth/login` 的请求体。 */
@Serializable
data class LoginRequestDto(
    val studentId: String,
    val password: String,
    val captchaId: String,
    val captchaCode: String,
) {
    /** 不打印密码与验证码。 */
    override fun toString(): String =
        "LoginRequestDto(studentId=$studentId, password=***, captchaId=$captchaId, captchaCode=***)"
}

/**
 * `POST /api/auth/login` 的响应。
 *
 * `token` 是后端所持已认证学校会话的句柄，对客户端不透明；除 [token] 外的字段均可选，缺失不导致解析失败。
 * 冷却期内重复请求返回 `429`；契约规定不冷却 ⇔ 秒数为 0，字段缺省按「不冷却」处理。
 */
@Serializable
data class LoginResponseDto(
    val token: String,
    /** 固定为 `"Bearer"`，客户端不校验。 */
    val tokenType: String? = null,
    /** 有效期（秒），约 3600。 */
    val expiresIn: Int? = null,
    /** 回显学号，供客户端核对。 */
    val studentId: String? = null,
    /** 学生姓名，学校若返回则透传。 */
    val name: String? = null,
    /** 课表刷新冷却是否未到。客户端不读，仅保留契约形状。 */
    val scheduleCoolingDown: Boolean = false,
    /** 课表冷却剩余**秒**（不是毫秒），`0` = 现在就能拉。 */
    val scheduleCooldownSeconds: Int = 0,
    /** 成绩刷新冷却是否未到。客户端不读，仅保留契约形状。 */
    val gradesCoolingDown: Boolean = false,
    /** 成绩冷却剩余秒数，`0` = 现在就能拉。与课表独立计时。 */
    val gradesCooldownSeconds: Int = 0,
) {
    /** 不打印 token。 */
    override fun toString(): String =
        "LoginResponseDto(token=***(len=${token.length}), tokenType=$tokenType, expiresIn=$expiresIn, " +
            "studentId=$studentId, name=$name, " +
            "scheduleCooldownSeconds=$scheduleCooldownSeconds, gradesCooldownSeconds=$gradesCooldownSeconds)"
}

/** 领域层的登录表单 → 请求 DTO。 */
fun LoginCredentials.toDto(): LoginRequestDto = LoginRequestDto(
    studentId = studentId.trim(),
    password = password,
    captchaId = captchaId,
    captchaCode = captchaCode.trim(),
)

/**
 * 登录响应 → 领域会话。
 *
 * [nowMillis] 由调用方提供，过期时刻与两份冷却截止时刻均以它为基准。
 * `expiresIn` 缺失时按 [DEFAULT_TOKEN_TTL_SECONDS] 处理。
 */
fun LoginResponseDto.toDomain(nowMillis: Long): LoginSession = LoginSession(
    token = token,
    expiresAtMillis = nowMillis + (expiresIn ?: DEFAULT_TOKEN_TTL_SECONDS) * MILLIS_PER_SECOND,
    studentId = studentId?.takeIf { it.isNotBlank() },
    name = name?.takeIf { it.isNotBlank() },
).withLoginCooldowns(
    nowMillis = nowMillis,
    scheduleCooldownSeconds = scheduleCooldownSeconds,
    gradesCooldownSeconds = gradesCooldownSeconds,
)

private const val DEFAULT_TOKEN_TTL_SECONDS = 3600
private const val MILLIS_PER_SECOND = 1000L
