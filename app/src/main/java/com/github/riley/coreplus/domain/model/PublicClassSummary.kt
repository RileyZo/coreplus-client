package com.github.riley.coreplus.domain.model

import java.time.OffsetDateTime

/**
 * 公共课表缓存池里一个班级的摘要，对应 `GET /schedule/pool` 的一条 `items[]`。
 *
 * 池内条目与个人身份完全脱钩（不含学号）。
 */
data class PublicClassSummary(

    /** 8 位班级键（定宽纯数字，如 `06012402`），取单条课表时原样使用，不本地拼键。 */
    val key: String,

    /** 学院名，如「信息工程学院」。 */
    val collegeName: String,

    /** 专业名，如「计算机科学与技术」。 */
    val majorName: String,

    /** 班级显示名，如「2402班」。 */
    val className: String,

    /** 写入池中的时刻，服务端下发 ISO 8601 带偏移字符串；解析失败时为 null。 */
    val storedAt: OffsetDateTime?,

    /** 该课表总周数。 */
    val totalWeeks: Int,

    /** 该课表课程记录条数。 */
    val totalCourses: Int,
)