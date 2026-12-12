package com.github.riley.coreplus.data.remote.dto

import com.github.riley.coreplus.domain.model.FetchTarget
import com.github.riley.coreplus.domain.repository.LoginCredentials
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 认证 DTO 的解析与映射测试。
 *
 * 钉住中转站改为**纯冷却**后的契约边界：
 * 1. 登录响应的四个冷却字段能解出来，且**缺字段时按 `false / 0` 兜底**——
 *    后端灰度期还在跑旧版本，客户端必须能带着不完整的响应继续工作；
 * 2. [toDomain] 把「剩余秒数」换算成绝对截止时刻，且两份冷却共用同一个时刻；
 * 3. `toString` 不泄露 token。
 *
 * [json] 复刻 `di/DataModule.provideJson` 的配置，理由同 `PublicPoolDtoTest`。
 */
class AuthDtoTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
    }

    private val now = 1_700_000_000_000L

    // region 冷却字段解析

    @Test
    fun `the documented login payload decodes with cooldown seconds intact`() {
        val raw = """
            {
              "token": "b7d9", "tokenType": "Bearer", "expiresIn": 3600,
              "studentId": "2099010101", "name": "张三",
              "scheduleCoolingDown": false, "scheduleCooldownSeconds": 0,
              "gradesCoolingDown": true, "gradesCooldownSeconds": 42
            }
        """.trimIndent()

        val dto = json.decodeFromString(LoginResponseDto.serializer(), raw)

        assertEquals(0, dto.scheduleCooldownSeconds)
        assertEquals(42, dto.gradesCooldownSeconds)
        assertFalse(dto.scheduleCoolingDown)
        assertTrue(dto.gradesCoolingDown)
        assertEquals("张三", dto.name)
    }

    @Test
    fun `missing cooldown fields fall back to not cooling down`() {
        // 后端未升级时的响应：只有 token。缺字段必须当作「现在就能拉」，
        // 而不是抛异常或当成永久冷却——后者会让用户永远拉不到课表
        val raw = """{"token": "b7d9"}"""

        val dto = json.decodeFromString(LoginResponseDto.serializer(), raw)

        assertEquals(0, dto.scheduleCooldownSeconds)
        assertEquals(0, dto.gradesCooldownSeconds)
        assertFalse(dto.scheduleCoolingDown)
        assertFalse(dto.gradesCoolingDown)
    }

    @Test
    fun `explicit nulls in cooldown fields coerce to the default`() {
        // coerceInputValues 把非空字段收到 null 时回退到默认值，而不是整份响应解析失败
        val raw = """
            {"token": "b7d9", "scheduleCooldownSeconds": null, "gradesCooldownSeconds": null}
        """.trimIndent()

        val dto = json.decodeFromString(LoginResponseDto.serializer(), raw)

        assertEquals(0, dto.scheduleCooldownSeconds)
        assertEquals(0, dto.gradesCooldownSeconds)
    }

    @Test
    fun `unknown response fields are ignored so the backend can extend the contract`() {
        val raw = """{"token": "b7d9", "someFutureField": {"nested": 1}}"""

        assertEquals("b7d9", json.decodeFromString(LoginResponseDto.serializer(), raw).token)
    }

    // endregion

    // region DTO → 领域会话

    @Test
    fun `toDomain converts expiry and both cooldowns against the same instant`() {
        val dto = LoginResponseDto(
            token = "b7d9",
            expiresIn = 3600,
            studentId = "2099010101",
            name = "张三",
            scheduleCooldownSeconds = 0,
            gradesCooldownSeconds = 42,
        )

        val session = dto.toDomain(now)

        assertEquals(now + 3_600_000L, session.expiresAtMillis)
        assertEquals("2099010101", session.studentId)
        assertEquals("张三", session.name)
        assertEquals(0L, session.scheduleCooldownEndsAtMillis)
        assertEquals(now + 42_000L, session.gradesCooldownEndsAtMillis)
        assertEquals(42, session.cooldownRemainingSeconds(FetchTarget.GRADES, now))
    }

    @Test
    fun `toDomain assumes the documented one hour ttl when expiresIn is absent`() {
        // 缺失时不能当成永不过期，否则一份早被后端撤销的会话会一直留在磁盘上
        val session = LoginResponseDto(token = "b7d9").toDomain(now)

        assertEquals(now + 3_600_000L, session.expiresAtMillis)
        assertFalse(session.isExpired(now + 3_599_999L))
        assertTrue(session.isExpired(now + 3_600_000L))
    }

    @Test
    fun `toDomain drops blank identity strings so the dialog can hide the row`() {
        val session = LoginResponseDto(token = "b7d9", studentId = "", name = "  ").toDomain(now)

        assertNull(session.studentId)
        assertNull(session.name)
        assertFalse(session.hasIdentity)
    }

    @Test
    fun `login response toString does not leak the token`() {
        val text = LoginResponseDto(token = "super-secret", name = "张三").toString()

        assertFalse(text.contains("super-secret"))
        assertTrue(text.contains("***"))
    }

    @Test
    fun `login request toString masks password and captcha`() {
        val text = LoginCredentials("20230001", "hunter2", "cid", "9x41").toDto().toString()

        assertFalse(text.contains("hunter2"))
        assertFalse(text.contains("9x41"))
    }

    // endregion
}