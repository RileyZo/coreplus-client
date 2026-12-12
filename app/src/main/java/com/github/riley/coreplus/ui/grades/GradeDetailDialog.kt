package com.github.riley.coreplus.ui.grades

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.GradeCourse
import com.github.riley.coreplus.ui.common.display

/**
 * 成绩详情对话框：点击成绩行弹出，全量展示契约下发的字段。
 *
 * 风格对齐 [com.github.riley.coreplus.ui.schedule.CourseDetailDialog]：
 * 标题课程名 + 学期 · 课程编号副标题，正文一行「标签 + 值」，空值显示占位。
 * 只读——成绩没有本地编辑，刷新整体覆盖。
 *
 * 选修类别与补考学期只在非空时插入：普通必修课不该多出一行「选修类别：未提供」。
 */
@Composable
fun GradeDetailDialog(
    course: GradeCourse,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Column {
                Text(text = course.courseName, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOf(course.term, course.courseCode)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                DetailRow(
                    labelRes = R.string.grades_detail_score,
                    value = course.score,
                    valueColor = if (course.failed) MaterialTheme.colorScheme.error else null,
                )
                DetailRow(R.string.grades_detail_credits, course.credits.display())
                DetailRow(R.string.grades_detail_total_hours, course.totalHours.toString())
                DetailRow(R.string.grades_detail_grade_point, course.gradePoint.display())
                DetailRow(R.string.grades_detail_assessment, course.assessment)
                DetailRow(R.string.grades_detail_exam_nature, course.examNature)
                DetailRow(R.string.grades_detail_course_attribute, course.courseAttribute)
                DetailRow(R.string.grades_detail_course_category, course.courseCategory)
                if (course.electiveCategory.isNotBlank()) {
                    DetailRow(R.string.grades_detail_elective_category, course.electiveCategory)
                }
                if (course.isRetake) {
                    DetailRow(R.string.grades_detail_retake_term, course.retakeTerm)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

/** 一行「标签 + 值」。值为空时显示占位文案；挂科成绩用错误色。 */
@Composable
private fun DetailRow(
    labelRes: Int,
    value: String,
    valueColor: Color? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp),
        )
        Text(
            text = value.ifBlank { stringResource(R.string.grades_value_unavailable) },
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor ?: Color.Unspecified,
            modifier = Modifier.weight(1f),
        )
    }
}