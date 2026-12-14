package com.github.riley.coreplus.domain.model

import kotlinx.serialization.Serializable

/**
 * 全部学期的成绩，对应中转站 `GET /grades` 的一次完整响应。
 *
 * 服务端一次下发全部学期；刷新成功后整份替换本地缓存，不做按学期合并。
 * 本类同时是缓存 JSON 的顶层结构（`grades_cache.json`）。
 * 一门课都没有的响应视为异常，**不用它覆盖已缓存的成绩**（见 [isEmpty]）。
 *
 * @property totalCourses 去重后的成绩条数（含同一门课的补考/重修记录），服务端口径
 * @property summary 上游页面印出的官方汇总；页面没印时两个平均数为 null，客户端不自行加权
 * @property terms 按学期升序；组内保持上游页行序。展示顺序由 ViewModel 派生，这里不倒序
 */
@Serializable
data class Grades(
    val totalCourses: Int = 0,
    val summary: GradesSummary? = null,
    val terms: List<GradeTerm> = emptyList(),
) {
    /** 实际记录条数（含补考/重修），用于空响应守卫与刷新成功提示。 */
    val courseCount: Int get() = terms.sumOf { it.courses.size }

    /** 一门课都没有：视为异常响应，不允许覆盖缓存。 */
    val isEmpty: Boolean get() = courseCount == 0
}

/**
 * 官方口径的汇总（所修门数 / 所修总学分 / 平均学分绩点 / 平均成绩）。
 *
 * [averageGradePoint]、[averageScore] 可为 null：上游页面没印时后端不自行加权，
 * 客户端对应展示「—」，不做任何再计算。
 */
@Serializable
data class GradesSummary(
    val courseCount: Int = 0,
    val totalCredits: Double = 0.0,
    val averageGradePoint: Double? = null,
    val averageScore: Double? = null,
)

/**
 * 一个学期的成绩分组。
 *
 * @property term 学期原文，如 `2024-2025-1`，直接展示不做解析
 * @property courses 该学期全部成绩记录，保持上游页行序（即序号序）
 */
@Serializable
data class GradeTerm(
    val term: String,
    val courses: List<GradeCourse> = emptyList(),
)

/**
 * 一条成绩记录。
 *
 * 同一门课的正常考试与补考是**两条不同记录**（[examNature]、[id] 均不同），
 * 按原样都展示，不做合并或择新。
 *
 * @property id `g{学期}-{课程编号}-{哈希}`，跨刷新稳定，可直接当列表 key
 * @property score 成绩**原文**：百分制是数字（可含小数），五级制是 `优/良/中/及格/不合格`
 * @property failed 挂科标记，由服务端判定
 * @property retakeTerm 补考/重修安排到的学期；非补考记录为空串
 */
@Serializable
data class GradeCourse(
    val id: String,
    val term: String = "",
    val courseCode: String = "",
    val courseName: String = "",
    val score: String = "",
    val credits: Double = 0.0,
    val totalHours: Int = 0,
    val gradePoint: Double = 0.0,
    val retakeTerm: String = "",
    val assessment: String = "",
    val examNature: String = "",
    val courseAttribute: String = "",
    val courseCategory: String = "",
    val electiveCategory: String = "",
    val failed: Boolean = false,
) {
    /** 是否补考/重修记录（[retakeTerm] 非空）。 */
    val isRetake: Boolean get() = retakeTerm.isNotBlank()
}