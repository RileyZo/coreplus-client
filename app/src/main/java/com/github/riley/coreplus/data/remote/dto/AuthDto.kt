package com.github.riley.coreplus.data.remote.dto

import com.github.riley.coreplus.domain.model.LoginSession
import com.github.riley.coreplus.domain.repository.LoginCredentials
import kotlinx.serialization.Serializable

/**
 * `GET /api/auth/captcha` 的响应。
 *
 * 验证码图片由后端从学校**原样透传**，以 Base64 内联在 JSON 中，
 * 这样只需一次往返，且不必把学校的会话 cookie 暴露给客户端。
 */
@Serializable
data class CaptchaResponseDto(
    /** 一次性句柄，登录时必须原样回传。 */
    val captchaId: String,
    /** 图片原始字节的 Base64，不含 `data:` 前缀、不换行。 */
    val imageBase64: String,
    /** 图片 MIME 类型，仅供排查；客户端用 `BitmapFactory` 解码，不依赖此字段。 */
    val imageMediaType: String? = null,
    /** 有效期（秒）。 */
    val expiresIn: Int? = null,
)

/**
 * `POST /api/auth/login` 的请求体。
 *
 * 重写 [toString] 把密码与验证码掩成 `***`：`data class` 的默认实现会把明文密码打出来。
 * 网络日志已通过 `Logging.filter` 排除登录请求（见 `di/NetworkModule`），
 * 这里再让密码无法被 `toString` 意外泄露，作为第二道防线。
 */
@Serializable
data class LoginRequestDto(
    val studentId: String,
    val password: String,
    val captchaId: String,
    val captchaCode: String,
) {
    override fun toString(): String =
        "LoginRequestDto(studentId=$studentId, password=***, captchaId=$captchaId, captchaCode=***)"
}

/**
 * `POST /api/auth/login` 的响应。
 *
 * `token` 是后端所持**已认证学校会话**的句柄，对客户端不透明。
 * 除 [token] 外的字段都是可选的：后端拿不到学生姓名时直接省略即可，客户端不会失败。
 *
 * ## 四个冷却字段（服务端移除结果缓存后新增）
 *
 * 后端不再缓存课表/成绩，改为**纯冷却**：冷却期内重复请求直接 `429`。
 * 登录响应把两个端点「此刻还要等多久」随会话一起报出，供拉取确认窗口在
 * 用户点按钮之前就做出首发决策（详见中转站 API 变更说明 §1）。
 *
 * 客户端只消费 [scheduleCooldownSeconds] / [gradesCooldownSeconds]：
 * 契约规定「不冷却 ⇔ 秒数为 0」，两个布尔字段只是冗余表达，
 * 不再单独建一套判定口径，避免三处真值分叉（见 [LoginSession] 的换算说明）。
 *
 * 全部带默认值：后端灰度期可能还不下发这些字段，缺省按「不冷却」处理，
 * 最坏结果是客户端多发一次请求并收到 `429`，由通用的 `Retry-After` 处理兜底。
 */
@Serializable
data class LoginResponseDto(
    val token: String,
    /** 固定为 `"Bearer"`，客户端不校验，仅为符合 RFC 6750 而保留。 */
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
 * [nowMillis] 由调用方提供（而不是这里读 `System.currentTimeMillis()`），
 * 于是「过期时刻」与「两份冷却截止时刻」共用同一个时间点，且可被单元测试固定。
 *
 * `expiresIn` 缺失时按 [DEFAULT_TOKEN_TTL_SECONDS] 处理：契约说约 3600 秒，
 * 宁可按这个值估计也不要当成「永不过期」——把会话留在磁盘上直到后端早就撤销它，
 * 只会换来一次 401 回头重登，而那本来就是我们想避免的路径。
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
