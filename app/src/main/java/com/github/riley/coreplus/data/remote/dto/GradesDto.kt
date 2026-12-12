package com.github.riley.coreplus.data.remote.dto

import com.github.riley.coreplus.domain.model.CourseText
import com.github.riley.coreplus.domain.model.GradeCourse
import com.github.riley.coreplus.domain.model.GradeTerm
import com.github.riley.coreplus.domain.model.Grades
import com.github.riley.coreplus.domain.model.GradesSummary
import kotlinx.serialization.Serializable

/**
 * `GET /grades` 的响应（契约见 `grades.md`）。
 *
 * 三个与课表 DTO 一致的防御姿态：
 * 1. 所有非关键字段带默认值，后端漏发某个字段不至于让整份成绩解析失败；
 * 2. 文本字段经 [CourseText.field] 清洗（断空格转普通空格 + trim），
 *    上游教务页面的 `&nbsp;` 经常被原样转发；
 * 3. 映射时丢弃脏条目（课程名为空的记录、学期名为空的分组），而不是整份失败。
 *
 * [GradesCourseDto.score] 保持 **String 原文**：百分制与五级制（优/良/中/及格/不合格）
 * 混合下发，数值化会丢掉五级制信息。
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
    /** 可空：上游页面没印时后端不自行加权。 */
    val averageGradePoint: Double? = null,
    /** 可空，同上。 */
    val averageScore: Double? = null,
)

@Serializable
data class GradeTermDto(
    val term: String = "",
    val courses: List<GradesCourseDto> = emptyList(),
)

/**
 * 一条成绩记录。字段与契约一一对应；上游留空时后端下发 `""` 而不是省略，
 * 但默认值仍然给全，防御后端契约外的缺失。
 */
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
 * 把响应映射为领域模型 [Grades]。
 *
 * 刻意**不排序、不合并**：契约保证学期升序、组内保持上游页行序，
 * 同一门课的正常考试与补考是两条记录，首版忠实呈现。
 * 展示顺序（最新学期在前）由 ViewModel 派生，缓存保持服务端原序。
 *
 * [totalCourses] 以服务端为准（去重口径只有后端知道）；缺失或非法时退化为记录条数。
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
 * 映射单条记录；课程名清洗后为空时返回 null 表示**丢弃这一条**，
 * 而不是让整份成绩失败（与 `CourseDto.toCourse` 同姿态）。
 *
 * id 缺失时按「学期 + 课程编号 + 组内序号」合成，保证列表 key 不冲突；
 * 服务端契约保证下发稳定 id，合成只是防御。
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