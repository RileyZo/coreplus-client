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
 * 必须作为单例注入。磁盘最多读一次：首次访问时才从 [SessionVault] 恢复，且被 [mutex] 串行化；
 * 恢复时会话已过期则连同磁盘副本一起丢弃。
 *
 * [mutex] 覆盖「读-改-写」全过程；内存字段为 `@Volatile`，允许不持锁的快速读，
 * 但判定与消费仍走挂起函数。
 */
@Singleton
class BackendSessionManager @Inject constructor(
    private val vault: SessionVault,
    private val clock: SessionClock,
) {

    /** 串行化「读-改-写」。 */
    private val mutex = Mutex()

    @Volatile
    private var memory: LoginSession? = null

    private var restored = false

    /** 可观察的会话快照，只反映内存状态。 */
    private val _session = MutableStateFlow<LoginSession?>(null)
    val session: StateFlow<LoginSession?> = _session.asStateFlow()

    /** 当前仍有效的会话；无会话或已过期（含首次从磁盘恢复）时返回 null。 */
    suspend fun current(): LoginSession? {
        ensureRestored()
        val session = memory ?: return null
        if (!session.isExpired(clock.nowMillis())) return session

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
     * 调用时机：用户主动登出、登录前置清理、任何 401。
     */
    suspend fun clear() {
        withLock {
            restored = true
            publish(null)
            vault.clear()
        }
    }

    /**
     * 记录一次拉取尝试对冷却的影响；无会话时空操作。
     *
     * 冷却按学号计时，起点是上一次真实发往上游的拉取，成功与失败都算；
     * 未发出的请求不动冷却。
     *
     * | 结果 | 冷却 |
     * |---|---|
     * | 成功 | [DEFAULT_COOLDOWN_SECONDS] |
     * | `RateLimited` | `retryAfter ?: DEFAULT`，以服务端为准 |
     * | `UpstreamUnavailable` / `Server(5xx)` | [DEFAULT_COOLDOWN_SECONDS] |
     * | `LoginRequired` / `BadRequest` | 不变 |
     * | `Unreachable` / `Timeout` / `MalformedResponse` | 不变 |
     */
    suspend fun noteFetchOutcome(target: FetchTarget, error: AppError?) {
        val duration = cooldownSecondsFor(error) ?: return
        withLock {
            val session = memory ?: return@withLock
            publish(session.withCooldown(target, clock.nowMillis(), duration))
            memory?.let { vault.save(it) }
        }
    }

    /** 错误 → 该记多少秒冷却；`null` 表示「不动冷却」。 */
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

        /** 一次真实上游拉取后的默认冷却秒数，仅用于 UI 预避让；实际以 429 的 `Retry-After` 为准。 */
        const val DEFAULT_COOLDOWN_SECONDS = 60
    }
}
