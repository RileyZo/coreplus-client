package com.github.riley.coreplus.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [ScheduleBackground.fromName] 契约：持久化值为枚举名；解析不出时回退 [ScheduleBackground.SOLID]。
 */
class ScheduleBackgroundTest {

    @Test
    fun `fromName parses every persisted enum name`() {
        ScheduleBackground.entries.forEach { mode ->
            assertEquals(mode, ScheduleBackground.fromName(mode.name))
        }
    }

    @Test
    fun `fromName falls back to SOLID for null`() {
        assertEquals(ScheduleBackground.SOLID, ScheduleBackground.fromName(null))
    }

    @Test
    fun `fromName falls back to SOLID for unknown names`() {
        assertEquals(ScheduleBackground.SOLID, ScheduleBackground.fromName("GRADIENT"))
        assertEquals(ScheduleBackground.SOLID, ScheduleBackground.fromName(""))
        // 大小写敏感：持久化口径是精确的枚举名，不做模糊匹配
        assertEquals(ScheduleBackground.SOLID, ScheduleBackground.fromName("image"))
    }
}