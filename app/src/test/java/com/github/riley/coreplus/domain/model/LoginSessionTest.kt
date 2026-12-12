package com.github.riley.coreplus.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LoginSession] 的过期与冷却换算测试。
 *
 * 这个类是整套「确认窗口倒计时」的地基：后端下发的是**相对秒数**，
 * 而客户端存储与展示需要**绝对截止时刻**（否则重启后倒计时会从过期的预算值重新开始）。
 * 换算只在这里发生一次，因此每个边界都要钉住。
 *
 * 全部是纯 JVM 断言：领域模型不碰 Android，`nowMillis` 一律显式传入。
 */
class LoginSessionTest {

    private val now = 1_700_000_000_000L

    private fun session(
        expiresIn: Long = 3_600_000L,
        scheduleCooldownEndsAt: Long = 0L,
        gradesCooldownEndsAt: Long = 0L,
    ) = LoginSession(
        token = "abc",
        expiresAtMillis = now + expiresIn,
        scheduleCooldownEndsAtMillis = scheduleCooldownEndsAt,
        gradesCooldownEndsAtMillis = gradesCooldownEndsAt,
    )

    // region 过期

    @Test
    fun `session is valid before the expiry instant`() {
        assertFalse(session().isExpired(now))
        assertFalse(session().isExpired(now + 3_599_999L))
    }

    @Test
    fun `session is expired at and after the expiry instant`() {
        // 恰好等于过期时刻算已过期：不给宽限，否则会把一个必然 401 的 token 交给请求层
        assertTrue(session().isExpired(now + 3_600_000L))
        assertTrue(session().isExpired(now + 3_600_001L))
    }

    // endregion

    // region 冷却剩余秒数

    @Test
    fun `zero deadline means no cooldown`() {
        assertEquals(0, session().cooldownRemainingSeconds(FetchTarget.SCHEDULE, now))
        assertEquals(0, session().cooldownRemainingSeconds(FetchTarget.GRADES, now))
        assertFalse(session().isCoolingDown(FetchTarget.SCHEDULE, now))
    }

    @Test
    fun `past deadline means cooldown already elapsed`() {
        val stale = session(scheduleCooldownEndsAt = now - 10_000L)
        assertEquals(0, stale.cooldownRemainingSeconds(FetchTarget.SCHEDULE, now))
        assertFalse(stale.isCoolingDown(FetchTarget.SCHEDULE, now))
    }

    @Test
    fun `remaining seconds are rounded up so the button never claims zero too early`() {
        // 剩 1 毫秒：向下取整会得到 0（按钮看起来能点，实际会被 429 打回）
        val almostDone = session(scheduleCooldownEndsAt = now + 1L)
        assertEquals(1, almostDone.cooldownRemainingSeconds(FetchTarget.SCHEDULE, now))

        val partial = session(scheduleCooldownEndsAt = now + 60_500L)
        assertEquals(61, partial.cooldownRemainingSeconds(FetchTarget.SCHEDULE, now))
    }

    @Test
    fun `exactly whole seconds stay whole`() {
        val exact = session(scheduleCooldownEndsAt = now + 42_000L)
        assertEquals(42, exact.cooldownRemainingSeconds(FetchTarget.SCHEDULE, now))
    }

    @Test
    fun `the two targets cool down independently`() {
        val mixed = session(scheduleCooldownEndsAt = now + 60_000L, gradesCooldownEndsAt = now + 5_000L)

        assertEquals(60, mixed.cooldownRemainingSeconds(FetchTarget.SCHEDULE, now))
        assertEquals(5, mixed.cooldownRemainingSeconds(FetchTarget.GRADES, now))
        // 契约明确：刚拉过课表不会把成绩锁在冷却里
        assertTrue(mixed.isCoolingDown(FetchTarget.GRADES, now + 4_000L))
        assertFalse(mixed.isCoolingDown(FetchTarget.GRADES, now + 5_000L))
    }

    @Test
    fun `cooldownEndsAt returns the stored deadline per target`() {
        val s = session(scheduleCooldownEndsAt = 111L, gradesCooldownEndsAt = 222L)
        assertEquals(111L, s.cooldownEndsAt(FetchTarget.SCHEDULE))
        assertEquals(222L, s.cooldownEndsAt(FetchTarget.GRADES))
    }

    // endregion

    // region 冷却写入

    @Test
    fun `withCooldown only touches the requested target`() {
        val original = session(gradesCooldownEndsAt = now + 30_000L)

        val updated = original.withCooldown(FetchTarget.SCHEDULE, now, 60)

        assertEquals(now + 60_000L, updated.scheduleCooldownEndsAtMillis)
        assertEquals("成绩冷却必须原样保留", now + 30_000L, updated.gradesCooldownEndsAtMillis)
        assertEquals("原对象不被修改", 0L, original.scheduleCooldownEndsAtMillis)
    }

    @Test
    fun `withCooldown with zero or negative seconds lifts the cooldown`() {
        val cooling = session(scheduleCooldownEndsAt = now + 60_000L)

        assertEquals(0L, cooling.withCooldown(FetchTarget.SCHEDULE, now, 0).scheduleCooldownEndsAtMillis)
        assertEquals(0L, cooling.withCooldown(FetchTarget.SCHEDULE, now, -5).scheduleCooldownEndsAtMillis)
    }

    @Test
    fun `login cooldowns convert both snapshot seconds at the same instant`() {
        val fresh = session()

        val stamped = fresh.withLoginCooldowns(
            nowMillis = now,
            scheduleCooldownSeconds = 0,
            gradesCooldownSeconds = 42,
        )

        assertEquals(0L, stamped.scheduleCooldownEndsAtMillis)
        assertEquals(now + 42_000L, stamped.gradesCooldownEndsAtMillis)
        assertEquals(42, stamped.cooldownRemainingSeconds(FetchTarget.GRADES, now))
    }

    // endregion

    // region 身份与脱敏

    @Test
    fun `hasIdentity is true when either name or student id is present`() {
        assertFalse(LoginSession("t", now).hasIdentity)
        assertTrue(LoginSession("t", now, name = "张三").hasIdentity)
        assertTrue(LoginSession("t", now, studentId = "20230001").hasIdentity)
        assertFalse("空白串不算身份信息", LoginSession("t", now, name = "  ", studentId = "").hasIdentity)
    }

    @Test
    fun `toString must not leak the token`() {
        val text = LoginSession("super-secret-token", now, name = "张三", studentId = "20230001").toString()

        assertFalse(text.contains("super-secret-token"))
        assertTrue(text.contains("***"))
        // 姓名与学号刻意保留：它们不是秘密，而且排查问题时需要
        assertTrue(text.contains("张三"))
        assertTrue(text.contains("20230001"))
    }

    // endregion
}