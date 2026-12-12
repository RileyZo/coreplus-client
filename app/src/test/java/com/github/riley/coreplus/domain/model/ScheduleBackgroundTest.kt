package com.github.riley.coreplus.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [ScheduleBackground.fromName] 的容错解析测试。
 *
 * 持久化的是枚举名字符串，偏好文件可能被旧版本写入或意外损坏：
 * 解析不出时必须回退到 [ScheduleBackground.SOLID]（与 ThemeMode 同一套口径），
 * 而不是抛异常让应用起不来。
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