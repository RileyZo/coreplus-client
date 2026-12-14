package com.github.riley.coreplus.data.remote.dto

import com.github.riley.coreplus.domain.model.CourseText
import com.github.riley.coreplus.domain.model.GradeCourse
import com.github.riley.coreplus.domain.model.GradeTerm
import com.github.riley.coreplus.domain.model.Grades
import com.github.riley.coreplus.domain.model.GradesSummary
import kotlinx.serialization.Serializable

/**
 * `GET /grades` 的响应。
 *
 * 非关键字段均带默认值；文本字段经 [CourseText.field] 清洗（断空格转普通空格 + trim）；
 * 映射时丢弃课程名为空的记录与学期名为空的分组，而不是整份失败。
 * [GradesCourseDto.score] 保持 String 原文（百分制与五级制混合下发）。
 */
@Serializable
data class GradesResponseDto(
    /** 去重后的成绩条数，含同一门课的补考/重修记录。 */
    val totalCourses: Int = 0,
    /** 官方口径汇总；上游没印时两个平均数为 null。 */
    val summary: GradesSummaryDto? = null,
    /** 按学期升序；没有成绩的学期不下发。 */
    val terms: List<GradeTermDto> = emptyList(),
)

@Serializable
data class GradesSummaryDto(
    val courseCount: Int = 0,
    val totalCredits: Double = 0.0,
    /** 可空：上游未提供时为 null。 */
    val averageGradePoint: Double? = null,
    /** 可空，同上。 */
    val averageScore: Double? = null,
)

@Serializable
data class GradeTermDto(
    val term: String = "",
    val courses: List<GradesCourseDto> = emptyList(),
)

/** 一条成绩记录；上游留空时后端下发 `""` 而不是省略，字段默认值给全。 */
@Serializable
data class GradesCourseDto(
    val id: String = "",
    val term: String = "",
    val courseCode: String = "",
    val courseName: String = "",
    /** 成绩原文，见类注释。 */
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
)

// region DTO → 领域模型映射

/**
 * 把响应映射为领域模型 [Grades]：不排序、不合并，缓存保持服务端原序
 * （契约保证学期升序、组内保持上游页行序，正常考试与补考是两条记录）。
 * 展示顺序由 ViewModel 派生；[totalCourses] 以服务端为准，缺失或非法时退化为记录条数。
 */
fun GradesResponseDto.toGrades(): Grades {
    val mappedTerms = terms.asSequence()
        .map { it.toGradeTerm() }
        .filter { it.term.isNotEmpty() && it.courses.isNotEmpty() }
        .distinctBy { it.term }
        .toList()

    val derivedCount = mappedTerms.sumOf { it.courses.size }
    return Grades(
        totalCourses = if (totalCourses > 0) totalCourses else derivedCount,
        summary = summary?.toGradesSummary(),
        terms = mappedTerms,
    )
}

private fun GradesSummaryDto.toGradesSummary(): GradesSummary = GradesSummary(
    courseCount = courseCount,
    totalCredits = totalCredits,
    averageGradePoint = averageGradePoint,
    averageScore = averageScore,
)

private fun GradeTermDto.toGradeTerm(): GradeTerm {
    val cleanTerm = CourseText.field(term)
    return GradeTerm(
        term = cleanTerm,
        courses = courses.asSequence()
            .mapIndexedNotNull { index, dto -> dto.toGradeCourse(cleanTerm, index) }
            .distinctBy { it.id }
            .toList(),
    )
}

/**
 * 映射单条记录；课程名清洗后为空时返回 null 表示**丢弃这一条**。
 *
 * id 缺失时按「学期 + 课程编号 + [index]」合成，保证列表 key 不冲突。
 */
private fun GradesCourseDto.toGradeCourse(term: String, index: Int): GradeCourse? {
    val cleanName = CourseText.field(courseName)
    if (cleanName.isEmpty()) return null

    val cleanCode = CourseText.field(courseCode)
    val cleanId = CourseText.field(id)
    return GradeCourse(
        id = cleanId.ifEmpty { "g$term-$cleanCode-$index" },
        term = CourseText.field(this.term).ifEmpty { term },
        courseCode = cleanCode,
        courseName = cleanName,
        score = CourseText.field(score),
        credits = credits,
        totalHours = totalHours,
        gradePoint = gradePoint,
        retakeTerm = CourseText.field(retakeTerm),
        assessment = CourseText.field(assessment),
        examNature = CourseText.field(examNature),
        courseAttribute = CourseText.field(courseAttribute),
        courseCategory = CourseText.field(courseCategory),
        electiveCategory = CourseText.field(electiveCategory),
        failed = failed,
    )
}

// endregion