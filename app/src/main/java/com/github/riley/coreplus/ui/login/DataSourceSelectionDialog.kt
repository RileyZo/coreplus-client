package com.github.riley.coreplus.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.DataSourceType

/**
 * 数据源选择对话框。
 *
 * 两个入口都会打开它（可见性由 `ScheduleUiState.dataSourcePickerVisible` 统一控制）：
 * - 用户点「刷新课表」
 * - 无缓存首屏（ViewModel 自动弹出）
 *
 * 让用户选择获取方式：
 * - 从教务系统直接获取（需校园网，速度快）
 * - 从中转站获取（不需要校园网，速度慢）
 * - 从公共缓存池获取（无需登录，浏览并导入同学共享的班级课表）
 *
 * 前两种选择后立即切换到登录表单并开始请求验证码；
 * 缓存池**不走登录**，由 ViewModel 直接打开班级浏览对话框。
 */
@Composable
fun DataSourceSelectionDialog(
    onSourceSelected: (DataSourceType) -> Unit,
    onDismissRequest: () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest) {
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
                    text = stringResource(R.string.data_source_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.data_source_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))

                Column(
                    modifier = Modifier.height(IntrinsicSize.Max)
                ) {
                    DataSourceButton(
                        icon = R.drawable.ic_school,
                        title = stringResource(R.string.data_source_school_title),
                        description = stringResource(R.string.data_source_school_desc),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        onClick = { onSourceSelected(DataSourceType.SCHOOL_DIRECT) },
                    )
                    Spacer(Modifier.height(12.dp))
                    DataSourceButton(
                        icon = R.drawable.ic_cloud,
                        title = stringResource(R.string.data_source_backend_title),
                        description = stringResource(R.string.data_source_backend_desc),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        onClick = { onSourceSelected(DataSourceType.BACKEND) },
                    )
                    Spacer(Modifier.height(12.dp))
                    DataSourceButton(
                        icon = R.drawable.ic_cloud_share,
                        title = stringResource(R.string.data_source_pool_title),
                        description = stringResource(R.string.data_source_pool_desc),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        onClick = { onSourceSelected(DataSourceType.PUBLIC_POOL) },
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismissRequest) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        }
    }
}

/**
 * 数据源选择按钮：水平布局，左侧图标 + 右侧文字（标题 + 描述）。
 */
@Composable
private fun DataSourceButton(
    icon: Int,
    title: String,
    description: String,
    addition: String = "",
    enabled: Boolean = true,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxSize(),
        enabled = enabled,
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (addition.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = addition,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
