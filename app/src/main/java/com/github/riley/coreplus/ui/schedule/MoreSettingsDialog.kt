package com.github.riley.coreplus.ui.schedule

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.ScheduleBackground
import com.github.riley.coreplus.domain.model.ThemeMode
import com.github.riley.coreplus.ui.theme.ThemeViewModel

/**
 * 「更多设置」对话框（顶部溢出菜单最后一项）。
 *
 * 收纳的偏好项：
 * - 显示周末：课表是否渲染周六、周日两列
 * - 显示模式：浅色 / 深色 / 跟随系统，由 [ThemeViewModel] 持有并持久化
 * - 课表背景：纯色 / 自定义图片，选图走系统选图器
 * - 记住账号和密码（开关）+ 清除已保存的凭据（按钮）
 *
 * 各项选中即生效，没有「确定 / 取消」按钮；右上角关闭只收起对话框。
 *
 * 「清除已保存的凭据」只删除已保存的凭据，不改动「记住账号和密码」开关；
 * 清除结果由 Snackbar 反馈（`ScheduleViewModel.clearRememberedLogin`）。
 *
 * 「调整背景浓度」不在本对话框内调节：点击后先关闭本对话框，由
 * [BackgroundDensityOverlay] 接管，退出时重新打开本对话框。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreSettingsDialog(
    showWeekend: Boolean,
    onToggleShowWeekend: () -> Unit,
    rememberLogin: Boolean,
    onToggleRememberLogin: () -> Unit,
    onClearRememberedLogin: () -> Unit,
    backgroundMode: ScheduleBackground,
    onSelectSolidBackground: () -> Unit,
    onBackgroundImagePicked: (Uri) -> Unit,
    onAdjustBackgroundDensity: () -> Unit,
    onDismissRequest: () -> Unit,
    viewModel: ThemeViewModel = hiltViewModel(),
) {
    val themeMode by viewModel.themeMode.collectAsState()
    val modes = ThemeMode.entries
    val backgroundOptions = ScheduleBackground.entries

    // 取消选图（uri 为 null）时不做任何操作
    val imagePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onBackgroundImagePicked(uri)
    }

    Dialog(onDismissRequest = onDismissRequest) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 760.dp),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.schedule_more_settings),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismissRequest) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.action_close),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onToggleShowWeekend),
                    ) {
                        Text(
                            text = stringResource(R.string.schedule_show_weekend),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(R.string.settings_show_weekend_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 回调只表示切换，新值由 ViewModel 从当前状态取反
                    Switch(checked = showWeekend, onCheckedChange = { onToggleShowWeekend() })
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onToggleRememberLogin),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_remember_credentials),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(R.string.settings_remember_credentials_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = rememberLogin, onCheckedChange = { onToggleRememberLogin() })
                }

                TextButton(
                    onClick = onClearRememberedLogin,
                    modifier = Modifier.wrapContentWidth(),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(stringResource(R.string.settings_clear_credentials))
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

                Text(
                    text = stringResource(R.string.settings_theme_mode),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_theme_mode_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                        ) {
                            Text(mode.label)
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

                // 选中态直接派生自 backgroundMode，不做乐观切换
                Text(
                    text = stringResource(R.string.settings_background),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_background_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    backgroundOptions.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = backgroundMode == option,
                            onClick = {
                                when (option) {
                                    ScheduleBackground.SOLID -> onSelectSolidBackground()
                                    // 点击已选中的「图片」会重新选图
                                    ScheduleBackground.IMAGE -> imagePickerLauncher.launch("image/*")
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = backgroundOptions.size),
                        ) {
                            Text(
                                stringResource(
                                    when (option) {
                                        ScheduleBackground.SOLID -> R.string.settings_background_solid
                                        ScheduleBackground.IMAGE -> R.string.settings_background_image
                                    },
                                ),
                            )
                        }
                    }
                }

                if (backgroundMode == ScheduleBackground.IMAGE) {
                    Text(
                        text = stringResource(R.string.settings_background_image_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    TextButton(
                        onClick = onAdjustBackgroundDensity,
                        modifier = Modifier.wrapContentWidth(),
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(stringResource(R.string.settings_background_adjust_density))
                    }
                }
            }
        }
    }
}

