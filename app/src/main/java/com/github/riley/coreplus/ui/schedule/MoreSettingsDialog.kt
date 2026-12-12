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
 * 收纳的都是「不需要每天碰、但确实要能改」的偏好：
 * - **显示周末**：课表是否渲染周六、周日两列（技术设计文档 §6.6），关掉后表格只剩周一至周五
 * - **显示模式**：浅色 / 深色 / 跟随系统，即时生效并持久化（§7）
 * - **课表背景**：纯色 / 自定义图片；选图走系统选图器（无需任何运行时权限），
 *   图片模式下额外提供「调整背景浓度」入口
 * - **记住账号和密码**：与登录对话框底部那个复选框是同一个偏好，这里还多一个「清除已保存的凭据」按钮
 *
 * 各项都**选中即生效**，所以没有「确定 / 取消」按钮，右上角关闭即可——
 * 与作息表窗口的夏/冬切换一致，避免用户为了看效果反复开关对话框。
 *
 * 「清除已保存的凭据」**只删数据、不动开关**：按钮就在开关旁边，
 * 把它们绑在一起反而会让用户想「只删一次」时误关功能（清除后的反馈由 Snackbar 给出，
 * 见 `ScheduleViewModel.clearRememberedLogin`）。
 *
 * 两个选项分属两个 ViewModel 是有意的：显示周末要回流进课表状态（表格列数由
 * `ScheduleUiState.showWeekend` 决定），而显示模式作用于全局配色，
 * 由与 Activity 共享的 [ThemeViewModel] 持有。二者底下是同一个单例
 * `SettingsRepository`，因此不存在两份状态互相打架的可能。
 *
 * 「调整背景浓度」不在本对话框内调：对话框挡住画面、窗口又自带整屏压暗，调多少都看不出
 * 差别。点按钮后**先关闭本对话框**，由 [BackgroundDensityOverlay] 叠一层整屏独占的面板
 * 承接调节：对勾保留，点面板外或按返回则还原到进入前的浓度，两条路都重新打开本对话框。
 * 先关后开也避开了「拖动中移除 Dialog 窗口会让滑条收到 ACTION_CANCEL」的跨窗口手势交接
 * 问题。不要再在本对话框窗口上做淡出 / 缩放 / 改 `dimAmount` 之类的魔法。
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

    // GetContent 无需任何运行时权限，全版本可用。取消（null）时**什么都不做**：
    // 选中态直接派生自 backgroundMode，而模式只在导入成功后才置 IMAGE，
    // 于是「无图时回退纯色、有图时维持原图」自动成立，不需要额外的回退逻辑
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

                // 显示周末：文字与开关都能点，各自只有一条触发路径，不会重复切换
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
                    // 回调只报告「用户想切一下」，新值由 ViewModel 从当前状态取反
                    Switch(checked = showWeekend, onCheckedChange = { onToggleShowWeekend() })
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

                // 记住账号和密码：与登录对话框的复选框读同一个偏好，改哪边都立即同步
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

                // 清除登录凭据按钮
                TextButton(
                    onClick = onClearRememberedLogin,
                    modifier = Modifier.wrapContentWidth(),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(stringResource(R.string.settings_clear_credentials))
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

                // 显示模式。三选一用分段按钮：与作息表的夏/冬切换同一套控件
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

                // 课表背景。二选一的分段按钮与显示模式同一套控件；
                // 选中态直接派生自 backgroundMode，不做乐观切换：导入失败/取消时自然停在原模式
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
                                    // 分段按钮对已选中项也会触发 onClick：
                                    // 已是图片模式再点「图片」= 重新选图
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

                // 图片模式专属：换图提示 + 「调整背景浓度」入口。
                // 调节本身不在对话框里做（见文件头注释），按钮只负责发起交接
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

