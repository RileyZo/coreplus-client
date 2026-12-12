package com.github.riley.coreplus.ui.schedule

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.riley.coreplus.R
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow

/**
 * 「背景浓度」调节面板：独占整屏的叠加层，**不是对话框窗口**。
 *
 * 由「更多设置」里的「调整背景浓度」按钮进入：设置 Dialog 先关闭、本层再出现，
 * 于是滑条从按下到松手始终待在同一个窗口里 —— 不存在跨窗口交接手势的问题
 * （手势的 target window 在 DOWN 时就定死了，拖动中移除 Dialog 窗口只会让滑条
 * 收到 ACTION_CANCEL）。
 *
 * ## 整屏独占，但不拦视觉
 *
 * 一层透明的 `fillMaxSize` 捕获层吃下全部指针事件：Compose 的命中测试只把指针
 * 分给**最上层命中的子树**，因此身后的课表与顶栏一律收不到事件，无需自己
 * 在祖先节点上 `consume()` —— 那样做会污染下一帧的 `isConsumed`，
 * 让滑条的拖动在第一个 MOVE 上就被判定为「已被消费」而取消（能点不能拖即由此来）。
 *
 * 捕获层保持透明：调浓度要看的正是没有压暗滤镜的真实效果，加 dim 就等于
 * 让用户预览一个根本不是成品的画面。
 *
 * ## 退出即确认，放弃即还原
 *
 * 点右侧对勾 = 保留当前浓度；点面板外 / 按返回键 = 把浓度写回进入面板时的值
 * 再收起。两条路都回到设置对话框（[onExit]）。浓度是拖动中实时生效的，
 * 还原走同一个 [onValueChange]，落盘防抖由 `ScheduleViewModel.setBackgroundDensity` 负责。
 *
 * 浓度值以流下传并在本层内部订阅：拖动时每帧只有面板重组，不波及身后的课表树。
 */
@Composable
fun BackgroundDensityOverlay(
    density: StateFlow<Float>,
    onValueChange: (Float) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 进入面板时的浓度，作为放弃时的还原目标。rememberSaveable 只在首次组合取值，
    // 拖动期间的每帧重组都不会覆盖它，旋转屏幕后也仍能还原到真正的起点
    val origin = rememberSaveable { density.value }
    val cancel: () -> Unit = {
        onValueChange(origin)
        onExit()
    }

    val value by density.collectAsState()

    // 本层没有自己的窗口，返回键要自己接：与「点面板外」同义
    BackHandler(onBack = cancel)

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = cancel,
                )
                // 无障碍里不露出一个「无标签按钮」：与系统对话框的 scrim 同理，
                // 读屏用户用返回键退出（下面已接 BackHandler）
                .semantics { hideFromAccessibility() },
        )

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // 本层画在 Scaffold 之外，窗口 insets 不再由它消费，贴底要自己避开导航栏
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(16.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Slider(
                    value = value,
                    onValueChange = onValueChange,
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f),
                )
                // 定宽：百分比从「9%」变「10%」时文本不能变宽，否则滑条宽度跟着抖，
                // 拖动中拇指的落点会跳
                Text(
                    text = stringResource(
                        R.string.settings_background_density_percent,
                        (value * 100).roundToInt(),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(PercentLabelWidth),
                )
                IconButton(onClick = onExit) {
                    Icon(
                        painter = painterResource(R.drawable.ic_check),
                        contentDescription = stringResource(R.string.settings_background_density_confirm),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/** 百分比标签的占位宽度，够容纳「100%」。 */
private val PercentLabelWidth = 48.dp
