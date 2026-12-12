package com.github.riley.coreplus.domain.model

import kotlinx.serialization.Serializable

/**
 * 一次成功登录所建立的**后端会话**。
 *
 * 与旧的「只有一个 token 字符串」相比，这里多带了会话自身需要被追问的三件事：
 * 还能用多久、是谁、以及各数据类型此刻距下一次可拉取还有多久。
 * 确认窗口要显示姓名与学号、要显示倒计时，这些信息必须与会话同生命周期，
 * 否则冷启动恢复会话后就只剩下一个匿名 token，窗口无从展示。
 *
 * ## 一律存绝对截止时刻，不存相对秒数
 *
 * 后端下发的是「剩余秒数」（避免时钟偏差），但那是**登录那一刻的快照**：
 * 之后每发起一次上游拉取，对应计时都会重置。客户端若原样保存相对秒数，
 * 过五分钟再读就会得到一个早已失效的预算值。因此这里在写入时就把秒数换算成
 * `now + seconds` 的截止时刻，倒计时由「截止时刻 − 当前时刻」派生，
 * 跨进程重启也仍然正确（同一台设备的墙钟）。
 *
 * 唯一的例外是设备时间被用户改动：本地倒计时会跟着偏移。这是可接受的，
 * 因为服务端才是冷却的最终权威——真撞上冷却时会收到 `429 + Retry-After`，
 * 数据层据此修正本地截止时刻（见 `BackendSessionManager.noteFetchOutcome`）。
 *
 * ## 纯 Kotlin
 *
 * 不依赖 Android，可被 JVM 单元测试直接构造与断言（与 [com.github.riley.coreplus.domain.error.AppError] 同约定）。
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

    /** token 是否已过期。恰好等于过期时刻视为已过期，不给一分钟的宽限。 */
    fun isExpired(nowMillis: Long): Boolean = nowMillis >= expiresAtMillis

    /** [target] 的冷却截止时刻，`0` 表示不冷却。 */
    fun cooldownEndsAt(target: FetchTarget): Long = when (target) {
        FetchTarget.SCHEDULE -> scheduleCooldownEndsAtMillis
        FetchTarget.GRADES -> gradesCooldownEndsAtMillis
    }

    /**
     * [target] 还要等多少秒才能发起**真实**拉取。
     *
     * 向上取整：还剩 0.2 秒时显示「1 秒后」比显示「0 秒后」（而按钮其实还不能点）诚实。
     * 不冷却或冷却已过返回 0。
     */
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
     *
     * [durationSeconds] 传 0 或负数表示**解除冷却**（后端明确说现在就能拉）。
     * 只影响指定目标：课表与成绩各自独立计时。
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

    /**
     * 掩码 token。
     *
     * 本类是 `data class`，默认 `toString` 会把 token 打出来；而会话对象可能被
     * 日志、崩溃报告、测试输出顺手 `toString` 一遍。姓名与学号保留（便于排查），
     * token 只留长度。
     */
    override fun toString(): String =
        "LoginSession(token=***(len=${token.length}), expiresAtMillis=$expiresAtMillis, " +
            "studentId=$studentId, name=$name, " +
            "scheduleCooldownEndsAtMillis=$scheduleCooldownEndsAtMillis, " +
            "gradesCooldownEndsAtMillis=$gradesCooldownEndsAtMillis)"
}

private const val MILLIS_PER_SECOND = 1000L

/** 剩余秒数 → 绝对截止时刻；`0` 或负数表示不冷却（存为 `0`，而不是一个过去的时刻）。 */
private fun cooldownDeadline(nowMillis: Long, remainingSeconds: Int): Long =
    if (remainingSeconds <= 0) 0L else nowMillis + remainingSeconds * MILLIS_PER_SECOND