package com.github.riley.coreplus.ui.schedule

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.PublicClassSummary
import com.github.riley.coreplus.ui.common.displayLocal
import com.github.riley.coreplus.ui.common.toUserMessage

/**
 * 公共课表缓存池的班级浏览对话框：浏览不产生写操作，点选条目才发起导入。
 *
 * 状态展示（组件本身零业务判断）：
 * - `loading` 且无旧数据：居中进度圈
 * - `error` 非 null 且无旧数据：框内错误文案（[toUserMessage]）+「重试」
 * - 空列表且非加载 / 错误态：空态说明
 * - 有数据：按服务端原序（学院 → 专业 → 班级）纵向展示可点击条目，超出高度可滚动
 *
 * 导入进行中：被点条目显示内联进度，其余条目禁用，且不允许点击外部关闭。
 */
@Composable
fun PublicPoolDialog(
    loading: Boolean,
    items: List<PublicClassSummary>,
    error: AppError?,
    importingKey: String?,
    onRetry: () -> Unit,
    onImport: (String) -> Unit,
    onBack: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(dismissOnClickOutside = importingKey == null),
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
                Text(
                    text = stringResource(R.string.pool_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.pool_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))

                when {
                    loading && items.isEmpty() -> PoolStateSlot {
                        PoolStateText(stringResource(R.string.pool_loading)) {
                            CircularProgressIndicator(modifier = Modifier.size(32.dp))
                        }
                    }

                    error != null && items.isEmpty() -> PoolStateSlot {
                        PoolStateText(error.toUserMessage(LocalContext.current)) {
                            TextButton(onClick = onRetry) {
                                Text(stringResource(R.string.action_retry))
                            }
                        }
                    }

                    items.isEmpty() -> PoolStateSlot {
                        PoolStateText(stringResource(R.string.pool_empty))
                    }

                    else -> Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 540.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        items.forEach { summary ->
                            PoolClassEntry(
                                summary = summary,
                                importing = importingKey == summary.key,
                                disabled = importingKey != null,
                                onClick = { onImport(summary.key) },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onBack,
                        enabled = importingKey == null,
                    ) {
                        Text(stringResource(R.string.action_back))
                    }
                    TextButton(
                        onClick = onDismissRequest,
                        enabled = importingKey == null,
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        }
    }
}

/**
 * 加载 / 错误 / 空态共用的容器：撑满可用宽度并整体居中。
 *
 * 只包单个子项，因此用 [Box] 叠放无歧义；条目列表不放这里，改放 [Column]。
 */
@Composable
private fun PoolStateSlot(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp, max = 540.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** 加载 / 错误 / 空态共用的居中排版：上文字下动作（无动作则只有文字）。 */
@Composable
private fun PoolStateText(
    text: String,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (action != null) {
            Spacer(Modifier.height(8.dp))
            action()
        }
    }
}

/**
 * 一个班级条目：班级名 + 学院 · 专业 + 「N 周 · M 门课 · 更新于 …」。
 *
 * 班级键为 8 位定宽纯数字，仅作内部标识，不在界面上展示；`storedAt` 为 null 时
 * 省略「更新于」片段。
 */
@Composable
private fun PoolClassEntry(
    summary: PublicClassSummary,
    importing: Boolean,
    disabled: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        enabled = !disabled,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = summary.className,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = buildString {
                        append(summary.majorName)
                        if (summary.collegeName.isNotBlank()) append(" · ").append(summary.collegeName)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val flags = buildString {
                    append(stringResource(
                        R.string.pool_item_meta,
                        summary.totalWeeks,
                        summary.totalCourses
                    ))
                    summary.storedAt?.let {
                        append(" · ")
                        append(stringResource(
                            R.string.pool_item_updated,
                            summary.storedAt.displayLocal()
                        ))
                    }
                }

                Text(
                    text = flags,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            if (importing) {
                Spacer(Modifier.size(12.dp))
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
}