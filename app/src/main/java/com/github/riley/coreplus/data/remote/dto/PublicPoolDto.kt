package com.github.riley.coreplus.data.remote.dto

import com.github.riley.coreplus.domain.model.PublicClassSummary
import com.github.riley.coreplus.domain.model.Schedule
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

/**
 * 公共课表缓存池两个端点的响应 DTO（`public-schedule-pool.md` §3）。
 *
 * 与 `ScheduleDto.kt` 同样的防御风格：非关键字段给默认值，某个字段脏了
 * 只丢那一条摘要，不让整个列表解析失败。
 *
 * 刻意**不收录** `collegeCode` / `majorCode` / `classCode` 三个数字码：
 * 它们只服务于服务端排序，排序已在返回顺序里体现，客户端拿着没用。
 * `storedAt` 在 DTO 层保持字符串（kotlinx.serialization 不内置 `java.time` 序列化器），
 * 映射到领域模型时才解析，失败置 null 而不是丢条目——时间戳只影响「更新于」文案。
 */

/** `GET /schedule/pool` 的响应。 */
@Serializable
data class PoolListResponseDto(
    /** 条目数；仅作观测，列表以 [items] 为准。 */
    val count: Int = 0,
    /** 全部班级摘要，服务端已按学院码 → 专业码 → 班级码升序。 */
    val items: List<PoolItemDto> = emptyList(),
)

/** 列表里的一条班级摘要。 */
@Serializable
data class PoolItemDto(
    /** 8 位班级键，直接用于单条端点。 */
    val key: String = "",
    val collegeName: String = "",
    val majorName: String = "",
    val className: String = "",
    /** ISO 8601 带偏移，如 `2026-12-07T19:46:16.46+08:00`。 */
    val storedAt: String = "",
    val totalWeeks: Int = 0,
    val totalCourses: Int = 0,
)

/**
 * `GET /schedule/pool/{key}` 的响应。
 *
 * [schedule] 与 `GET /schedule` 的 200 响应体结构完全一致，直接复用
 * [ScheduleResponseDto] 与其 [toSchedule]：文本清洗、补周、排序、去重
 * 三条来源走同一份实现，渲染逻辑零改动。
 */
@Serializable
data class PoolEntryResponseDto(
    /** 规范化后的 8 位班级键。 */
    val key: String = "",
    val collegeName: String = "",
    val majorName: String = "",
    val className: String = "",
    val storedAt: String = "",
    val schedule: ScheduleResponseDto = ScheduleResponseDto(),
)

// region DTO → 领域模型映射

/** 列表条目 → 摘要；[key] 原样保留，不本地拼键。 */
fun PoolItemDto.toSummary(): PublicClassSummary = PublicClassSummary(
    key = key.trim(),
    collegeName = collegeName.trim(),
    majorName = majorName.trim(),
    className = className.trim(),
    storedAt = parseStoredAt(storedAt),
    totalWeeks = totalWeeks,
    totalCourses = totalCourses,
)

/** 单条课表正文 → 领域模型，与另两条来源共用 [toSchedule]。 */
fun PoolEntryResponseDto.toSchedule(): Schedule = schedule.toSchedule()

private fun parseStoredAt(raw: String): OffsetDateTime? =
    raw.takeIf { it.isNotBlank() }
        ?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }