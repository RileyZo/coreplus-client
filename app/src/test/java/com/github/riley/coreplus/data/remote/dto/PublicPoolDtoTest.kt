package com.github.riley.coreplus.data.remote.dto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Month
import java.time.OffsetDateTime

/**
 * 公共缓存池 DTO 的解析与映射测试。
 *
 * 钉住三件事：
 * 1. API 文档 §3 的示例 JSON 能原样解出，字段语义不错位；
 * 2. 单条正文与 `GET /schedule` **逐字段等价**（复用同一个 [toSchedule] 是契约要求，测试把它钉死）；
 * 3. 脏数据降级不炸：`storedAt` 非法只丢时间戳，坏课程条目只丢那一条。
 *
 * [json] 复刻 `di/DataModule.provideJson` 的配置——DTO 解码走的就是这一个实例，
 * 配置不一致时这里绿、线上红，毫无意义。
 */
class PublicPoolDtoTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
    }

    // region 列表端点

    @Test
    fun `the documented pool list payload decodes with keys and order preserved`() {
        val raw = """
            {
              "count": 2,
              "items": [
                {
                  "key": "06012402",
                  "collegeCode": 6, "majorCode": 1, "classCode": 2402,
                  "collegeName": "信息工程学院",
                  "majorName": "计算机科学与技术",
                  "className": "2402班",
                  "storedAt": "2026-12-07T19:46:16.46+08:00",
                  "totalWeeks": 20,
                  "totalCourses": 148
                },
                {
                  "key": "06022401",
                  "collegeCode": 6, "majorCode": 2, "classCode": 2401,
                  "collegeName": "信息工程学院",
                  "majorName": "通信工程",
                  "className": "2401班",
                  "storedAt": "2026-12-07T19:51:02.11+08:00",
                  "totalWeeks": 20,
                  "totalCourses": 132
                }
              ]
            }
        """.trimIndent()

        val summaries = json.decodeFromString(PoolListResponseDto.serializer(), raw)
            .items.map { it.toSummary() }

        assertEquals(2, summaries.size)
        // key 原样保留（含前导零），不本地拼键
        assertEquals("06012402", summaries[0].key)
        assertEquals("2402班", summaries[0].className)
        assertEquals(148, summaries[0].totalCourses)
        assertEquals("2401班", summaries[1].className)
        // 服务端排序直接沿用，客户端不重排
        assertEquals(listOf("06012402", "06022401"), summaries.map { it.key })

        val stored = requireNotNull(summaries[0].storedAt)
        assertEquals(2026, stored.year)
        assertEquals(Month.DECEMBER, stored.month)
        assertEquals(7, stored.dayOfMonth)
        assertEquals(19, stored.hour)
        assertEquals(8 * 3600, stored.offset.totalSeconds)
    }

    @Test
    fun `an empty pool is an empty list, not a parse failure`() {
        val dto = json.decodeFromString(PoolListResponseDto.serializer(), """{"count": 0, "items": []}""")
        assertTrue(dto.items.isEmpty())
    }

    @Test
    fun `a broken storedAt costs only the timestamp, not the entry`() {
        val raw = """
            {
              "count": 1,
              "items": [{
                "key": "06012402",
                "collegeName": "信息工程学院",
                "majorName": "计算机科学与技术",
                "className": "2402班",
                "storedAt": "不是时间",
                "totalWeeks": 20,
                "totalCourses": 148
              }]
            }
        """.trimIndent()

        val summary = json.decodeFromString(PoolListResponseDto.serializer(), raw).items.single().toSummary()

        assertNull(summary.storedAt)
        // 其余字段照常可用，条目不丢
        assertEquals("2402班", summary.className)
        assertEquals(20, summary.totalWeeks)
    }

    // endregion

    // region 单条端点

    @Test
    fun `the documented pool entry payload maps to a full schedule`() {
        val raw = """
            {
              "key": "06012402",
              "collegeName": "信息工程学院",
              "majorName": "计算机科学与技术",
              "className": "2402班",
              "storedAt": "2026-12-07T19:46:16.46+08:00",
              "schedule": {
                "totalWeeks": 2,
                "weeks": [
                  {
                    "weekNumber": 1,
                    "courses": [
                      {
                        "id": "w1-d1-s3-9f2c41a7",
                        "name": "数据结构",
                        "location": "实训楼A-305",
                        "teacher": "王敏",
                        "group": "",
                        "weekday": 1,
                        "bigSection": 3
                      }
                    ]
                  },
                  { "weekNumber": 2, "courses": [] }
                ]
              }
            }
        """.trimIndent()

        val entry = json.decodeFromString(PoolEntryResponseDto.serializer(), raw)
        val schedule = entry.toSchedule()

        assertEquals("06012402", entry.key)
        assertEquals(2, schedule.totalWeeks)
        val course = requireNotNull(schedule.week(1)).courses.single()
        assertEquals("w1-d1-s3-9f2c41a7", course.id)
        assertEquals("数据结构", course.name)
        assertEquals("实训楼A-305", course.location)
        assertEquals("王敏", course.teacher)
        assertEquals(3, course.bigSection)
        // 文档契约：无课周是空数组而非省略；第 2 周映射后依然存在
        assertTrue(requireNotNull(schedule.week(2)).courses.isEmpty())
    }

    @Test
    fun `pool body maps byte-for-byte like the authenticated schedule endpoint`() {
        // 同一段课表正文分别伪装成 GET /schedule 与 GET /schedule/pool/{key}，
        // 两条来源必须产出完全相等的 Schedule（渲染与缓存共用同一形状的根基）
        val body = """
            {
              "totalWeeks": 3,
              "weeks": [
                { "weekNumber": 1, "courses": [
                  { "name": " 编译原理\u00a0", "location": "A301", "teacher": "李雷",
                    "group": "（分组02）", "weekday": 3, "bigSection": 2 }
                ]},
                { "weekNumber": 2, "courses": [] }
              ]
            }
        """.trimIndent()

        val direct = json.decodeFromString(ScheduleResponseDto.serializer(), body).toSchedule()
        val pooled = json.decodeFromString(
            PoolEntryResponseDto.serializer(),
            """{"key": "06012402", "schedule": $body}""",
        ).toSchedule()

        assertEquals(direct, pooled)
        // 清洗规则一并生效：断空格去掉、分组去外层括号
        val course = requireNotNull(pooled.week(1)).courses.single()
        assertEquals("编译原理", course.name)
        assertEquals("分组02", course.group)
    }

    @Test
    fun `a corrupt course is dropped without failing the whole entry`() {
        val raw = """
            {
              "key": "06012402",
              "schedule": {
                "totalWeeks": 1,
                "weeks": [{
                  "weekNumber": 1,
                  "courses": [
                    { "name": "线性代数", "weekday": 9, "bigSection": 1 },
                    { "name": "高等数学", "weekday": 2, "bigSection": 1 }
                  ]
                }]
              }
            }
        """.trimIndent()

        val week = requireNotNull(json.decodeFromString(PoolEntryResponseDto.serializer(), raw).toSchedule().week(1))

        assertEquals(1, week.courses.size)
        assertEquals("高等数学", week.courses.single().name)
    }

    @Test
    fun `an omitted timestamp and missing metadata fields degrade to defaults`() {
        val entry = json.decodeFromString(
            PoolEntryResponseDto.serializer(),
            """{"schedule": {"totalWeeks": 1, "weeks": []}}""",
        )

        assertEquals("", entry.className)
        assertEquals("", entry.storedAt)
        assertEquals(1, entry.toSchedule().totalWeeks)
    }

    // endregion

    @Test
    fun `OffsetDateTime sanity guard for the fixed offset sample`() {
        // 上面断言依赖解析行为本身，这条独立锚定 parse 语义（带 +08:00 偏移可解）
        assertEquals(OffsetDateTime.parse("2026-12-07T19:46:16.46+08:00").hour, 19)
    }
}