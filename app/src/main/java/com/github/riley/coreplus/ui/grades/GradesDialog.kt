package com.github.riley.coreplus.ui.grades

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.GradeCourse
import com.github.riley.coreplus.domain.model.GradeTerm
import com.github.riley.coreplus.domain.model.Grades
import com.github.riley.coreplus.domain.model.GradesSummary
import com.github.riley.coreplus.ui.common.display

/**
 * 成绩对话框（溢出菜单「成绩」入口）。
 *
 * 打开即展示**持久化缓存**的成绩（初始无缓存时为空态），不产生任何网络请求；
 * 「刷新成绩」把用户交给 ViewModel 分流：已登录 → 拉取确认窗口，未登录 → 登录框。
 * 那两个窗口叠在本对话框之上，本对话框全程不关——拉取成功后仓库流发射新缓存，
 * 这里自动重组出新成绩，无需任何手动通知。
 *
 * 组件零业务判断（与 [com.github.riley.coreplus.ui.schedule.PublicPoolDialog] 同约定）：
 * 学期倒序已在 ViewModel 派生好（[termsNewestFirst]），这里只负责画。
 * 错误提示走主界面 Snackbar（与课表拉取一致），框内不做重复的错误区。
 *
 * @param grades 缓存全量；null 表示无缓存（空态）
 * @param termsNewestFirst 按学期倒序的分组，最新学期在最上
 * @param refreshing 成绩拉取进行中：刷新入口禁用并转圈，防止重复提交
 */
@Composable
fun GradesDialog(
    grades: Grades?,
    termsNewestFirst: List<GradeTerm>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onCourseClick: (GradeCourse) -> Unit,
    onDismissRequest: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        // 拉取进行中点外部不关：确认窗口可能还叠在上面，误触关闭会把流程打断
        properties = DialogProperties(dismissOnClickOutside = !refreshing),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.grades_title),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        IconButton(onClick = onRefresh) {
                            Icon(
                                painter = painterResource(R.drawable.ic_refresh),
                                contentDescription = stringResource(R.string.grades_refresh),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    IconButton(onClick = onDismissRequest) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.action_close),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))

                // 限高 + 内滚：63 门课也不把对话框撑出屏幕；min 高度让空态不塌陷
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 480.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (grades == null) {
                        GradesEmptyState(refreshing = refreshing, onRefresh = onRefresh)
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item{
                                grades.summary?.let { summary ->
                                    SummaryCard(summary)
                                    Spacer(Modifier.height(12.dp))
                                }
                            }
                            termsNewestFirst.forEach { term ->
                                item(key = "term-${term.term}") {
                                    Text(
                                        text = term.term,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                                    )
                                }
                                items(term.courses, key = { it.id }) { course ->
                                    GradeCourseRow(course = course, onClick = { onCourseClick(course) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 官方口径汇总卡：两行两列。平均数为 null 时显「—」，绝不自行加权补算。 */
@Composable
private fun SummaryCard(summary: GradesSummary) {
    val unavailable = stringResource(R.string.grades_value_unavailable)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SummaryCell(
                    labelRes = R.string.grades_summary_course_count,
                    value = summary.courseCount.toString(),
                    modifier = Modifier.weight(1f),
                )
                SummaryCell(
                    labelRes = R.string.grades_summary_total_credits,
                    value = summary.totalCredits.display(),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SummaryCell(
                    labelRes = R.string.grades_summary_avg_grade_point,
                    value = summary.averageGradePoint?.display() ?: unavailable,
                    modifier = Modifier.weight(1f),
                )
                SummaryCell(
                    labelRes = R.string.grades_summary_avg_score,
                    value = summary.averageScore?.display() ?: unavailable,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SummaryCell(labelRes: Int, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.titleMedium)
    }
}

/** 无缓存空态：说明 + 「刷新成绩」按钮（初始状态就是这里）。 */
@Composable
private fun GradesEmptyState(refreshing: Boolean, onRefresh: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.grades_empty_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.grades_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRefresh, enabled = !refreshing) {
            Text(stringResource(R.string.grades_refresh))
        }
    }
}

/**
 * 一条成绩记录：课程名 + 成绩原文（挂科标红），次行学分 / 绩点 / 考核方式 / 课程属性。
 *
 * 同一门课的正常考试与补考是两条记录，都原样展示；补考记录加「补考/重修」标签。
 * 成绩保持原文字符串（百分制 / 五级制混合），不做数值化。
 */
@Composable
private fun GradeCourseRow(course: GradeCourse, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = course.courseName,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (course.isRetake) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.extraSmall,
                        ) {
                            Text(
                                text = stringResource(R.string.grades_retake_tag),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                // 次行只拼非空片段：上游留空的字段不占位，避免一串「· ·」
                Text(
                    text = listOfNotNull(
                        stringResource(R.string.grades_credits_unit, course.credits.display()),
                        stringResource(R.string.grades_grade_point_label, course.gradePoint.display()),
                        course.assessment.takeIf { it.isNotBlank() },
                        course.courseAttribute.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = course.score.ifBlank { stringResource(R.string.grades_value_unavailable) },
                style = MaterialTheme.typography.titleLarge,
                color = if (course.failed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
            )
        }
    }
}