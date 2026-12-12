package com.github.riley.coreplus.data.remote.dto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GradesResponseDto] 反序列化与 [toGrades] 映射的单元测试。
 *
 * 钉住 `grades.md` 契约里客户端依赖的每个行为：
 * - score 是原文字符串（百分制 / 五级制混合），不做数值化
 * - 两个平均数可空：上游没印时后端不自行加权，客户端也不补算
 * - 文本字段清洗（`&nbsp;` / 首尾空白），课程名为空的脏条目被丢弃而不是整份失败
 * - 学期升序、组内原序保持不变（展示倒序是 ViewModel 的事，缓存保持服务端原序）
 * - 同一门课的正常考试与补考是两条记录，不合并
 */
class GradesDtoTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
    }

    /** 契约文档里的响应样例（节选两个学期、含补考与五级制）。 */
    private val sample = """
        {
          "totalCourses": 3,
          "summary": {
            "courseCount": 3,
            "totalCredits": 7,
            "averageGradePoint": 2.46,
            "averageScore": 79.87
          },
          "terms": [
            {
              "term": "2024-2025-1",
              "courses": [
                {
                  "id": "g2024-2025-1-0401234-a1b2c3d4",
                  "term": "2024-2025-1",
                  "courseCode": "0401234",
                  "courseName": "高等数学",
                  "score": "85",
                  "credits": 3,
                  "totalHours": 48,
                  "gradePoint": 3.5,
                  "retakeTerm": "",
                  "assessment": "考试",
                  "examNature": "正常考试",
                  "courseAttribute": "必修",
                  "courseCategory": "通识教育课程（必修）",
                  "electiveCategory": "",
                  "failed": false
                },
                {
                  "id": "g2024-2025-1-0401234-e5f6a7b8",
                  "term": "2024-2025-1",
                  "courseCode": "0401234",
                  "courseName": "高等数学",
                  "score": "55",
                  "credits": 3,
                  "totalHours": 48,
                  "gradePoint": 0,
                  "retakeTerm": "2024-2025-2",
                  "assessment": "考试",
                  "examNature": "补考",
                  "courseAttribute": "必修",
                  "courseCategory": "通识教育课程（必修）",
                  "electiveCategory": "",
                  "failed": true
                }
              ]
            },
            {
              "term": "2024-2025-2",
              "courses": [
                {
                  "id": "g2024-2025-2-0501111-11112222",
                  "term": "2024-2025-2",
                  "courseCode": "0501111",
                  "courseName": "体育",
                  "score": "优",
                  "credits": 1,
                  "totalHours": 32,
                  "gradePoint": 4.0,
                  "retakeTerm": "",
                  "assessment": "考查",
                  "examNature": "正常考试",
                  "courseAttribute": "必修",
                  "courseCategory": "公共基础课程",
                  "electiveCategory": "",
                  "failed": false
                }
              ]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `contract sample decodes with all fields intact`() {
        val grades = json.decodeFromString<GradesResponseDto>(sample).toGrades()

        assertEquals(3, grades.totalCourses)
        assertEquals(3, grades.courseCount)
        assertEquals(listOf("2024-2025-1", "2024-2025-2"), grades.terms.map { it.term })

        val math = grades.terms[0].courses[0]
        assertEquals("g2024-2025-1-0401234-a1b2c3d4", math.id)
        assertEquals("85", math.score)
        assertEquals(3.0, math.credits, 0.0)
        assertEquals(48, math.totalHours)
        assertEquals(3.5, math.gradePoint, 0.0)
        assertEquals("考试", math.assessment)
        assertEquals("必修", math.courseAttribute)
        assertFalse(math.failed)
        assertFalse(math.isRetake)
    }

    @Test
    fun `retake record stays a separate row and is flagged`() {
        val grades = json.decodeFromString<GradesResponseDto>(sample).toGrades()

        val retake = grades.terms[0].courses[1]
        assertEquals("同一门课的正常考试与补考是两条记录，不合并", 2, grades.terms[0].courses.size)
        assertTrue(retake.failed)
        assertTrue(retake.isRetake)
        assertEquals("2024-2025-2", retake.retakeTerm)
        assertEquals("补考", retake.examNature)
    }

    @Test
    fun `five-level score stays as raw text`() {
        val grades = json.decodeFromString<GradesResponseDto>(sample).toGrades()

        assertEquals("优", grades.terms[1].courses[0].score)
    }

    @Test
    fun `summary averages are passed through and may be null`() {
        val withNulls = sample
            .replace("\"averageGradePoint\": 2.46", "\"averageGradePoint\": null")
            .replace("\"averageScore\": 79.87", "\"averageScore\": null")

        val summary = json.decodeFromString<GradesResponseDto>(withNulls).toGrades().summary!!

        assertEquals(3, summary.courseCount)
        assertEquals(7.0, summary.totalCredits, 0.0)
        assertNull("上游没印时不自行加权", summary.averageGradePoint)
        assertNull(summary.averageScore)
    }

    @Test
    fun `missing optional fields fall back to defaults instead of failing`() {
        val minimal = """
            { "terms": [ { "term": "2024-2025-1",
                "courses": [ { "courseName": "大学英语", "score": "良" } ] } ] }
        """.trimIndent()

        val grades = json.decodeFromString<GradesResponseDto>(minimal).toGrades()

        val course = grades.terms[0].courses[0]
        assertEquals("大学英语", course.courseName)
        assertEquals("良", course.score)
        assertEquals("", course.courseCode)
        assertFalse(course.failed)
        assertEquals("totalCourses 缺失时退化为记录条数", 1, grades.totalCourses)
        assertTrue("id 缺失时合成，不为空", course.id.isNotEmpty())
        assertNull("summary 缺失时为 null", grades.summary)
    }

    @Test
    fun `dirty rows are dropped instead of failing the whole payload`() {
        val dirty = """
            { "terms": [ { "term": "2024-2025-1", "courses": [
                { "courseName": "  ", "score": "85" },
                { "courseName": "高等数学", "score": "85" }
            ] } ] }
        """.trimIndent()

        val grades = json.decodeFromString<GradesResponseDto>(dirty).toGrades()

        assertEquals("课程名为空的条目被丢弃", 1, grades.courseCount)
        assertEquals("高等数学", grades.terms[0].courses[0].courseName)
    }

    @Test
    fun `text fields are cleaned from nbsp and surrounding whitespace`() {
        val spaced = """
            { "terms": [ { "term": " 2024-2025-1 ", "courses": [
                { "courseName": "\u00A0高等数学\u00A0", "score": " 85 " }
            ] } ] }
        """.trimIndent()

        val grades = json.decodeFromString<GradesResponseDto>(spaced).toGrades()

        assertEquals("2024-2025-1", grades.terms[0].term)
        assertEquals("高等数学", grades.terms[0].courses[0].courseName)
        assertEquals("85", grades.terms[0].courses[0].score)
    }

    @Test
    fun `server order is preserved - no sorting or merging in the mapping`() {
        val grades = json.decodeFromString<GradesResponseDto>(sample).toGrades()

        // 学期升序、组内保持上游行序（正常考试在前、补考在后）
        assertEquals("正常考试", grades.terms[0].courses[0].examNature)
        assertEquals("补考", grades.terms[0].courses[1].examNature)
    }

    @Test
    fun `empty payload maps to empty grades for the repository guard`() {
        val grades = json.decodeFromString<GradesResponseDto>("""{ "terms": [] }""").toGrades()

        assertTrue(grades.isEmpty)
        assertEquals(0, grades.courseCount)
    }
}