package com.github.riley.coreplus.domain.model

import kotlinx.serialization.Serializable

/**
 * 一次成功登录所建立的**后端会话**。纯 Kotlin，不依赖 Android。
 *
 * 时间字段一律存绝对截止时刻，不存相对秒数；截止时刻为 `0` 表示不冷却。
 *
 * @property token 后端所持「已认证学校会话」的句柄，对客户端不透明，原样带在 `Authorization: Bearer`
 * @property expiresAtMillis token 的过期时刻（墙钟毫秒）。过期即等同于未登录
 * @property studentId 后端回显的学号，可能为 null（后端未下发时）
 * @property name 学生姓名，可能为 null（学校未返回时）。仅用于确认窗口展示
 * @property scheduleCooldownEndsAtMillis 课表冷却截止时刻；`0` 表示不冷却
 * @property gradesCooldownEndsAtMillis 成绩冷却截止时刻；`0` 表示不冷却
 */
@Serializable
data class LoginSession(
    val token: String,
    val expiresAtMillis: Long,
    val studentId: String? = null,
    val name: String? = null,
    val scheduleCooldownEndsAtMillis: Long = 0L,
    val gradesCooldownEndsAtMillis: Long = 0L,
) {

    /** token 是否已过期；恰好等于过期时刻视为已过期。 */
    fun isExpired(nowMillis: Long): Boolean = nowMillis >= expiresAtMillis

    /** [target] 的冷却截止时刻，`0` 表示不冷却。 */
    fun cooldownEndsAt(target: FetchTarget): Long = when (target) {
        FetchTarget.SCHEDULE -> scheduleCooldownEndsAtMillis
        FetchTarget.GRADES -> gradesCooldownEndsAtMillis
    }

    /** [target] 距下一次可发起拉取还要等多少秒；向上取整，不冷却或冷却已过返回 0。 */
    fun cooldownRemainingSeconds(target: FetchTarget, nowMillis: Long): Int {
        val remainingMillis = cooldownEndsAt(target) - nowMillis
        if (remainingMillis <= 0L) return 0
        return ((remainingMillis + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND).toInt()
    }

    /** [target] 当前是否处于冷却中。 */
    fun isCoolingDown(target: FetchTarget, nowMillis: Long): Boolean =
        cooldownRemainingSeconds(target, nowMillis) > 0

    /**
     * 把 [target] 的冷却更新为「[durationSeconds] 秒后结束」，返回新会话。
     * [durationSeconds] 为 0 或负数表示**解除冷却**；只影响指定目标。
     */
    fun withCooldown(target: FetchTarget, nowMillis: Long, durationSeconds: Int): LoginSession {
        val endsAt = cooldownDeadline(nowMillis, durationSeconds)
        return when (target) {
            FetchTarget.SCHEDULE -> copy(scheduleCooldownEndsAtMillis = endsAt)
            FetchTarget.GRADES -> copy(gradesCooldownEndsAtMillis = endsAt)
        }
    }

    /** 用登录响应里的两个剩余秒数一次性换算两份冷却截止时刻。 */
    fun withLoginCooldowns(
        nowMillis: Long,
        scheduleCooldownSeconds: Int,
        gradesCooldownSeconds: Int,
    ): LoginSession = copy(
        scheduleCooldownEndsAtMillis = cooldownDeadline(nowMillis, scheduleCooldownSeconds),
        gradesCooldownEndsAtMillis = cooldownDeadline(nowMillis, gradesCooldownSeconds),
    )

    /** 会话是否带得出可展示的身份信息（姓名或学号至少有一个）。 */
    val hasIdentity: Boolean get() = !name.isNullOrBlank() || !studentId.isNullOrBlank()

    /** 不打印 token。*/
    override fun toString(): String =
        "LoginSession(token=***(len=${token.length}), expiresAtMillis=$expiresAtMillis, " +
            "studentId=$studentId, name=$name, " +
            "scheduleCooldownEndsAtMillis=$scheduleCooldownEndsAtMillis, " +
            "gradesCooldownEndsAtMillis=$gradesCooldownEndsAtMillis)"
}

private const val MILLIS_PER_SECOND = 1000L

/** 剩余秒数 → 绝对截止时刻；`0` 或负数存为 `0`，表示不冷却。 */
private fun cooldownDeadline(nowMillis: Long, remainingSeconds: Int): Long =
    if (remainingSeconds <= 0) 0L else nowMillis + remainingSeconds * MILLIS_PER_SECOND