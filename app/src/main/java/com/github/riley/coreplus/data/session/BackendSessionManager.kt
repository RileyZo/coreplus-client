package com.github.riley.coreplus.data.session

import android.util.Log
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.FetchTarget
import com.github.riley.coreplus.domain.model.LoginSession
import com.github.riley.coreplus.domain.repository.SessionVault
import com.github.riley.coreplus.domain.time.SessionClock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 后端会话的唯一持有者。
 *
 * ## 取代了什么
 *
 * 改造前 token 是 [com.github.riley.coreplus.data.remote.CorePlusApi] 里的一个
 * `@Volatile` 字段。把它抽出来的原因是会话不再只是一个字符串：它要能回答
 * 「还有效吗」「是谁的」「课表还能不能拉」「成绩还能不能拉」，而这些判断
 * 既要在登录时写入、又要在每次拉取后更新、还要在冷启动时从磁盘恢复。
 * 散在 HTTP 层会让拉取代码同时负责会话记账，职责错位。
 *
 * ## 谁在用
 *
 * - `AuthRepositoryImpl`：登录成功后 [start]，登出与登录前置清理时 [clear]
 * - `CorePlusApi`：[current] 取 token 拼 `Authorization`，[noteFetchOutcome] 记账冷却
 * - `ScheduleViewModel`：读会话内容渲染拉取确认窗口（姓名、学号、倒计时）
 *
 * ## 惰性恢复与单次读盘
 *
 * [restored] 标记保证磁盘最多读一次：Hilt 单例在应用启动时构造，但那时不该阻塞任何线程
 * 去解一份密文。真正的读取发生在第一次有人问「有没有会话」时，且被 [mutex] 串行化。
 *
 * 恢复时若已过期，**顺手删掉磁盘副本**：过期会话是纯垃圾，留着只会让下一次启动再解一遍。
 *
 * ## 线程
 *
 * [mutex] 覆盖「读-改-写」全过程，因此 [noteFetchOutcome] 不会与并发的 [start] / [clear]
 * 互相覆盖。内存字段是 `@Volatile`，让不持锁的快速读也看不到撕裂值；但**判定与消费仍走挂起函数**，
 * 避免「读到未过期的会话、真正请求时刚好过期」之外的任何竞态假设。
 */
@Singleton
class BackendSessionManager @Inject constructor(
    private val vault: SessionVault,
    private val clock: SessionClock,
) {

    /** 串行化「读-改-写」，避免并发拉取记账互相覆盖会话。 */
    private val mutex = Mutex()

    @Volatile
    private var memory: LoginSession? = null

    private var restored = false

    /**
     * 可观察的会话快照。
     *
     * 只反映内存状态：确认窗口的身份信息与冷却截止时刻从这里来，
     * 每秒倒计时由 ViewModel 的 ticker 派生（遵守「UI 层不做计算」）。
     */
    private val _session = MutableStateFlow<LoginSession?>(null)
    val session: StateFlow<LoginSession?> = _session.asStateFlow()

    /** 当前仍有效的会话；无会话或已过期（含首次从磁盘恢复）时返回 null。 */
    suspend fun current(): LoginSession? {
        ensureRestored()
        val session = memory ?: return null
        if (!session.isExpired(clock.nowMillis())) return session

        // 走到这里说明会话已过期：清掉并当作未登录，不要让它反复出现在调用方眼前
        Log.i(TAG, "会话已过期，清除")
        clear()
        return null
    }

    /** 建立新会话（登录成功后调用），内存与磁盘同时更新。 */
    suspend fun start(session: LoginSession) {
        withLock {
            restored = true
            publish(session)
            vault.save(session)
        }
    }

    /**
     * 丢弃会话：内存清掉、磁盘删除。
     *
     * 调用时机：用户主动登出、登录前置清理、以及任何 401（token 过期 / 非法 / 上游会话丢失）。
     */
    suspend fun clear() {
        withLock {
            restored = true
            publish(null)
            vault.clear()
        }
    }

    /**
     * 记录一次拉取尝试对冷却的影响。
     *
     * 后端的冷却计时起点是「该学号上一次**真实发往上游**的拉取」，**成功和失败都算**：
     * 一次上游 `502` 之后同样锁 60 秒。因此这里必须区分「发出去了但被打回」与
     * 「根本没发出去」——后者不该动冷却，否则会凭空给用户锁上一分钟。
     *
     * 分支表：
     * | 结果 | 冷却 | 理由 |
     * |---|---|---|
     * | 成功 | [DEFAULT_COOLDOWN_SECONDS] | 上游刚被打过 |
     * | `RateLimited` | `retryAfter ?: DEFAULT` | 服务端说了算 |
     * | `UpstreamUnavailable` / `Server(5xx)` | [DEFAULT_COOLDOWN_SECONDS] | 请求已到上游，同样进冷却 |
     * | `LoginRequired` / `BadRequest` | 不变 | 没打到上游，或被明确拒绝 |
     * | `Unreachable` / `Timeout` / `MalformedResponse` | 不变 | 不确定有没有打到上游，保守不动 |
     *
     * 传输层失败「保守不动」的代价是用户可能立刻重试并撞上 429——
     * 那一次 429 会走到第二行，用服务端的 `Retry-After` 修正。宁可多发一次，
     * 也不要因为「可能已经打过上游」而在网络抖动后把界面锁死一分钟。
     *
     * 没有会话时是空操作：冷却依附于会话存在，[clear] 之后不需要再记账。
     */
    suspend fun noteFetchOutcome(target: FetchTarget, error: AppError?) {
        val duration = cooldownSecondsFor(error) ?: return
        withLock {
            val session = memory ?: return@withLock
            publish(session.withCooldown(target, clock.nowMillis(), duration))
            memory?.let { vault.save(it) }
        }
    }

    /**
     * 错误 → 该记多少秒冷却；`null` 表示「不动冷却」。
     *
     * 独立成函数是为了让分支表可被单元测试逐条断言，而不必构造整个 manager。
     */
    private fun cooldownSecondsFor(error: AppError?): Int? = when (error) {
        null -> DEFAULT_COOLDOWN_SECONDS
        is AppError.RateLimited -> error.retryAfterSeconds?.takeIf { it > 0 } ?: DEFAULT_COOLDOWN_SECONDS
        is AppError.UpstreamUnavailable -> DEFAULT_COOLDOWN_SECONDS
        is AppError.Server -> if (error.status?.isServerError() == true) DEFAULT_COOLDOWN_SECONDS else null
        else -> null
    }

    private fun Int.isServerError(): Boolean = this in (500..599)

    /** 把内存与可观察流同时更新为 [session]（null 表示无会话）。必须在持锁时调用。 */
    private fun publish(session: LoginSession?) {
        memory = session
        _session.value = session
    }

    private suspend fun withLock(block: suspend () -> Unit) = mutex.withLock { block() }

    private suspend fun ensureRestored() {
        if (restored) return
        mutex.withLock {
            if (restored) return@withLock
            restored = true
            val stored = runCatching { vault.load() }
                .onFailure { Log.w(TAG, "恢复会话失败，按未登录处理", it) }
                .getOrNull()

            val now = clock.nowMillis()
            when {
                stored == null -> publish(null)
                stored.isExpired(now) -> {
                    Log.i(TAG, "已保存的会话已过期，丢弃")
                    publish(null)
                    vault.clear()
                }
                else -> publish(stored)
            }
        }
    }

    private companion object {
        const val TAG = "BackendSession"

        /**
         * 一次真实拉取之后的默认冷却秒数。
         *
         * 后端在**成功响应**里不下发这个值（只在登录响应里下发），而契约文档 §1 明确
         * 「一次上游拉取后同样锁 60 秒」。写死在客户端仅用于 UI 预避让：
         * 真撞上冷却时以 `429` 的 `Retry-After` 为准，服务端永远是权威。
         * 后端将来若把时长下发到成功响应，改这一处即可。
         */
        const val DEFAULT_COOLDOWN_SECONDS = 60
    }
}