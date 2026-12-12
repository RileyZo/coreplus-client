package com.github.riley.coreplus.data.session

import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.FetchTarget
import com.github.riley.coreplus.domain.model.LoginSession
import com.github.riley.coreplus.domain.repository.SessionVault
import com.github.riley.coreplus.domain.time.SessionClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [BackendSessionManager] 的单元测试。
 *
 * 覆盖三类容易写错的地方：
 * 1. **惰性恢复**：磁盘只读一次；恢复出来的过期会话当场丢弃（含删文件）
 * 2. **冷却记账分支**：哪种结果记多久，哪种结果一律不动
 * 3. **落盘同步**：任何状态变化都要同时写进 vault，否则重启后前端会「忘记」刚刚拉过
 *
 * 用假时钟（[FakeClock]）而不是 `System.currentTimeMillis()`，
 * 「还剩 60 秒」这类断言才能精确。
 *
 * 跑在 Robolectric 上只为一件事：管理器会 `Log.i` / `Log.w` 报会话过期与恢复失败，
 * 而纯 JVM 测试里 `android.util.Log` 是直接抛异常的桩。被测逻辑本身不依赖 Android，
 * 替身 vault 与假时钟都是纯内存对象。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class BackendSessionManagerTest {

    private val clock = FakeClock(START)
    private val vault = FakeSessionVault()
    private val manager = BackendSessionManager(vault, clock)

    private fun session(
        expiresInMillis: Long = DEFAULT_TOKEN_TTL,
        scheduleCooldownEndsAt: Long = 0L,
        gradesCooldownEndsAt: Long = 0L,
    ) = LoginSession(
        token = "tok",
        expiresAtMillis = START + expiresInMillis,
        studentId = "20230001",
        name = "张三",
        scheduleCooldownEndsAtMillis = scheduleCooldownEndsAt,
        gradesCooldownEndsAtMillis = gradesCooldownEndsAt,
    )

    // region 恢复与过期

    @Test
    fun `current returns null when nothing was ever stored`() = runTest {
        assertNull(manager.current())
    }

    @Test
    fun `stored session is restored from disk on first access`() = runTest {
        vault.stored = session()

        val restored = manager.current()

        assertNotNull(restored)
        assertEquals("张三", restored!!.name)
        assertEquals("磁盘只应读一次", 1, vault.loadCount)
    }

    @Test
    fun `disk is not re-read on subsequent access`() = runTest {
        vault.stored = session()

        manager.current()
        manager.current()
        manager.current()

        assertEquals("恢复只做一次", 1, vault.loadCount)
    }

    @Test
    fun `expired stored session is dropped from memory and disk`() = runTest {
        vault.stored = session(expiresInMillis = -1L)

        assertNull(manager.current())
        assertEquals("过期会话要顺手删掉磁盘副本", 1, vault.clearCount)
    }

    @Test
    fun `session that expires later is reported expired once the clock passes it`() = runTest {
        vault.stored = session(expiresInMillis = 10_000L)
        assertNotNull(manager.current())

        clock.now += 11_000L

        assertNull(manager.current())
        assertEquals(1, vault.clearCount)
    }

    @Test
    fun `failing vault degrades to no session instead of throwing`() = runTest {
        vault.loadThrows = true

        assertNull(manager.current())
    }

    // endregion

    // region 写入与清除

    @Test
    fun `start publishes the session and persists it`() = runTest {
        manager.start(session())

        assertEquals(1, vault.saveCount)
        assertEquals("tok", manager.current()?.token)
        assertEquals("tok", manager.session.value?.token)
    }

    @Test
    fun `clear wipes memory, observable flow, and disk`() = runTest {
        manager.start(session())

        manager.clear()

        assertNull(manager.current())
        assertNull(manager.session.value)
        assertTrue(vault.clearCount >= 1)
    }

    // endregion

    // region 冷却记账

    @Test
    fun `successful fetch starts the default cooldown`() = runTest {
        manager.start(session())

        manager.noteFetchOutcome(FetchTarget.SCHEDULE, error = null)

        assertEquals(DEFAULT_COOLDOWN_SECONDS, remaining(FetchTarget.SCHEDULE))
        assertEquals("另一路不受影响", 0, remaining(FetchTarget.GRADES))
    }

    @Test
    fun `rate limited outcome honours Retry-After`() = runTest {
        manager.start(session())

        manager.noteFetchOutcome(FetchTarget.GRADES, AppError.RateLimited(retryAfterSeconds = 17))

        assertEquals(17, remaining(FetchTarget.GRADES))
        assertEquals("课表不该被成绩的冷却牵连", 0, remaining(FetchTarget.SCHEDULE))
    }

    @Test
    fun `rate limited without Retry-After falls back to the default`() = runTest {
        manager.start(session())

        manager.noteFetchOutcome(FetchTarget.SCHEDULE, AppError.RateLimited(retryAfterSeconds = null))

        assertEquals(DEFAULT_COOLDOWN_SECONDS, remaining(FetchTarget.SCHEDULE))
    }

    @Test
    fun `rate limited with non-positive Retry-After falls back to the default`() = runTest {
        manager.start(session())

        manager.noteFetchOutcome(FetchTarget.SCHEDULE, AppError.RateLimited(retryAfterSeconds = 0))

        assertEquals(DEFAULT_COOLDOWN_SECONDS, remaining(FetchTarget.SCHEDULE))
    }

    @Test
    fun `upstream failure still counts as a real fetch`() = runTest {
        manager.start(session())

        // 契约：计时起点是上一次真实发往上游的拉取，一次 502 之后同样锁 60 秒
        manager.noteFetchOutcome(FetchTarget.SCHEDULE, AppError.UpstreamUnavailable(null))

        assertEquals(DEFAULT_COOLDOWN_SECONDS, remaining(FetchTarget.SCHEDULE))
    }

    @Test
    fun `server 5xx counts as a real fetch but 4xx does not`() = runTest {
        manager.start(session())

        manager.noteFetchOutcome(FetchTarget.SCHEDULE, AppError.Server(503, "INTERNAL_ERROR", null))
        assertEquals(DEFAULT_COOLDOWN_SECONDS, remaining(FetchTarget.SCHEDULE))

        manager.clear()
        manager.start(session())
        manager.noteFetchOutcome(FetchTarget.SCHEDULE, AppError.Server(404, "NOT_FOUND", null))
        assertEquals("没打到上游的 4xx 不该锁住刷新", 0, remaining(FetchTarget.SCHEDULE))
    }

    @Test
    fun `transport failures leave the cooldown untouched`() = runTest {
        // 不确定请求有没有到达上游时保守不动：宁可多发一次被 429 纠正，
        // 也不要网络抖动后把界面凭空锁死一分钟
        val errors = listOf(
            AppError.Unreachable,
            AppError.Timeout,
            AppError.MalformedResponse,
            AppError.BadRequest(null),
            AppError.LoginRequired(),
            AppError.NotCached(null),
            AppError.CaptchaRejected(null),
            AppError.Storage(null),
        )

        for (error in errors) {
            manager.start(session())
            manager.noteFetchOutcome(FetchTarget.SCHEDULE, error)
            assertEquals("${error::class.simpleName} 不应记冷却", 0, remaining(FetchTarget.SCHEDULE))
        }
    }

    @Test
    fun `a fresh cooldown replaces the old one rather than extending it`() = runTest {
        manager.start(session(scheduleCooldownEndsAt = (clock.now + 10 * MINUTE)))

        manager.noteFetchOutcome(FetchTarget.SCHEDULE, error = null)

        // 登录快照可能给出很长的剩余时间，但一次新拉取会把计时重新起算
        assertEquals(DEFAULT_COOLDOWN_SECONDS, remaining(FetchTarget.SCHEDULE))
    }

    @Test
    fun `noting an outcome without a session is a no-op`() = runTest {
        manager.noteFetchOutcome(FetchTarget.SCHEDULE, error = null)

        assertEquals("没会话就不该落盘", 0, vault.saveCount)
        assertNull(manager.session.value)
    }

    @Test
    fun `cooldown outcome is persisted so a restart keeps the countdown`() = runTest {
        manager.start(session())
        manager.noteFetchOutcome(FetchTarget.SCHEDULE, error = null)

        // 模拟进程重启：新管理器读同一份磁盘内容，时钟前进 10 秒
        val restarted = BackendSessionManager(vault, FakeClock(START + 10_000L))
        assertNotNull(restarted.current())

        assertEquals(
            DEFAULT_COOLDOWN_SECONDS - 10,
            restarted.remainingSecondsAt(FetchTarget.SCHEDULE, START + 10_000L),
        )
    }

    // endregion

    // region 辅助

    private fun remaining(target: FetchTarget): Int =
        manager.session.value.remainingSecondsAt(target, clock.now)

    /**
     * 读当前可观察会话的剩余秒数。
     *
     * 没有会话时返回 -1，而不是 0：两者在断言里含义完全不同——
     * 0 意味着「会话存在且现在就能拉」，-1 意味着「会话没了」，
     * 把后者当成前者会让错误路径看起来像测试通过。
     */
    private fun LoginSession?.remainingSecondsAt(target: FetchTarget, nowMillis: Long): Int =
        this?.cooldownRemainingSeconds(target, nowMillis) ?: -1

    private fun BackendSessionManager.remainingSecondsAt(target: FetchTarget, nowMillis: Long): Int =
        session.value.remainingSecondsAt(target, nowMillis)

    private companion object {
        const val START = 1_700_000_000_000L
        const val MINUTE = 60_000L
        const val DEFAULT_TOKEN_TTL = 3_600_000L
        const val DEFAULT_COOLDOWN_SECONDS = 60
    }

    /** 可推进的假时钟。 */
    private class FakeClock(var now: Long) : SessionClock {
        override fun nowMillis(): Long = now
    }

    /** 内存版 vault，顺便统计调用次数——「是否落盘」和「落盘几次」本身就是被测行为。 */
    private class FakeSessionVault : SessionVault {
        var stored: LoginSession? = null
        var loadCount = 0
        var saveCount = 0
        var clearCount = 0
        var loadThrows = false

        override suspend fun save(session: LoginSession) {
            saveCount++
            stored = session
        }

        override suspend fun load(): LoginSession? {
            loadCount++
            if (loadThrows) error("磁盘不可用")
            return stored
        }

        override suspend fun clear() {
            clearCount++
            stored = null
        }
    }

    // endregion
}