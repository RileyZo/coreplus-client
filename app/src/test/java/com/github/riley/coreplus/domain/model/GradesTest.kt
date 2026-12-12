package com.github.riley.coreplus.domain.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [Grades] 领域模型的单元测试：空响应守卫与缓存序列化形状。
 *
 * 缓存形状稳定性很重要：`grades_cache.json` 直接序列化本类，
 * 字段默认值挪动会让老缓存读不出来（损坏降级会把它当无缓存丢掉）。
 */
class GradesTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
    }

    private fun sample() = Grades(
        totalCourses = 2,
        summary = GradesSummary(
            courseCount = 2,
            totalCredits = 4.0,
            averageGradePoint = 3.5,
            averageScore = null,
        ),
        terms = listOf(
            GradeTerm(
                term = "2024-2025-1",
                courses = listOf(
                    GradeCourse(
                        id = "g1", courseName = "高等数学", score = "85",
                        credits = 3.0, gradePoint = 3.5,
                    ),
                    GradeCourse(
                        id = "g2", courseName = "体育", score = "优",
                        credits = 1.0, retakeTerm = "2024-2025-2", failed = false,
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `isEmpty guards on actual course records not term list`() {
        assertTrue(Grades().isEmpty)
        assertTrue("有学期但没课也算空", Grades(terms = listOf(GradeTerm("2024-2025-1"))).isEmpty)
        assertFalse(sample().isEmpty)
    }

    @Test
    fun `courseCount counts every record including retakes`() {
        assertEquals(2, sample().courseCount)
    }

    @Test
    fun `serialization round trip preserves every field`() {
        val original = sample()

        val decoded = json.decodeFromString<Grades>(json.encodeToString(Grades.serializer(), original))

        assertEquals(original, decoded)
    }

    @Test
    fun `null averages survive the round trip as null`() {
        val decoded = json.decodeFromString<Grades>(json.encodeToString(Grades.serializer(), sample()))

        assertEquals(null, decoded.summary?.averageScore)
        assertEquals(3.5, decoded.summary?.averageGradePoint)
    }

    @Test
    fun `cache written before a future field existed still decodes`() {
        // 模拟老缓存：去掉一个带默认值的键，靠默认值而不是 ignoreUnknownKeys 兼容
        val legacy = json.encodeToString(Grades.serializer(), sample())
            .replace("\"electiveCategory\":\"\",", "")

        val decoded = json.decodeFromString<Grades>(legacy)

        assertEquals("", decoded.terms[0].courses[0].electiveCategory)
        assertEquals(sample(), decoded)
    }

    @Test
    fun `isRetake follows retakeTerm`() {
        assertFalse(sample().terms[0].courses[0].isRetake)
        assertTrue(sample().terms[0].courses[1].isRetake)
    }
}