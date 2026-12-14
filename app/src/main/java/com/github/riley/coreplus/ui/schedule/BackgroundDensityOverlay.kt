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
 * 「背景浓度」调节面板：独占整屏的叠加层，不是对话框窗口，由「更多设置」的
 * 「调整背景浓度」按钮进入。
 *
 * 退出即确认，放弃即还原：点对勾保留当前浓度；点面板外或按返回键先把浓度写回
 * 进入面板时的值再收起。两条路都调用 [onExit]。
 *
 * 浓度拖动中实时生效，还原走同一个 [onValueChange]，落盘防抖由
 * `ScheduleViewModel.setBackgroundDensity` 负责；本层订阅 [density] 流。
 */
@Composable
fun BackgroundDensityOverlay(
    density: StateFlow<Float>,
    onValueChange: (Float) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 进入面板时的浓度：放弃时的还原目标，旋转屏幕后仍为该起点
    val origin = rememberSaveable { density.value }
    val cancel: () -> Unit = {
        onValueChange(origin)
        onExit()
    }

    val value by density.collectAsState()

    // 返回键与「点面板外」同义（放弃并还原）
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
                // 对读屏隐藏整个捕获层；读屏用户用返回键退出
                .semantics { hideFromAccessibility() },
        )

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // 本层在 Scaffold 之外，需自行避开导航栏 insets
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
