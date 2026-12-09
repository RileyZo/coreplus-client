package com.github.riley.coreplus.ui.schedule

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.riley.coreplus.BuildConfig
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.ScheduleLayout
import com.github.riley.coreplus.domain.schedule.CourseBlock
import com.github.riley.coreplus.ui.common.UiMessage
import com.github.riley.coreplus.ui.login.DataSourceSelectionDialog
import com.github.riley.coreplus.ui.login.LoginDialog
import com.github.riley.coreplus.ui.login.LoginViewModel
import com.github.riley.coreplus.ui.schedule.table.ScheduleTable
import com.github.riley.coreplus.ui.timetable.TimeTableDialog
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * 课表主界面。
 *
 * 只负责三件事：把 [ScheduleUiState] 分派给对应的渲染分支、承载 Snackbar、挂载对话框。
 * 所有计算都在 [ScheduleViewModel] 里完成，因此本文件里没有任何业务判断。
 *
 * ## 布局分支（技术设计文档 §6.1）
 *
 * 表格与列表**共享同一个 UiState**，靠 [ScheduleUiState.layout] 选择渲染分支。
 * 列表尚未实现，走 [ListPlaceholder]；这就是文档要求「先实现表格，列表预留抽象」的落地方式。
 *
 * ## 提示走 Channel 而非状态
 *
 * [ScheduleViewModel.messages] 与 [LoginViewModel.messages] 都是 `Channel`，`showSnackbar` 挂起直到用户看到，
 * 因此多条提示会依次播放而不会互相覆盖；旋转屏幕也不会重放（不是状态的一部分）。
 *
 * 两个 ViewModel 的提示汇入同一个 [SnackbarHostState]：登录框里取消「记住账号和密码」
 * 会触发一条「已清除」提示，而对话框本身没有自己的 Snackbar 容器。
 * 两个 `hiltViewModel()` 拿到的是同一个实例，因为 `Dialog` 不改变
 * `LocalViewModelStoreOwner`（[LoginDialog] 内部也是同样的道理）。
 *
 * ## 周次切换
 *
 * 上一周 / 下一周通过课表主体（[TableContent]）上的**左右滑动**触发，
 * 不再依赖顶部按钮或选择器内的导航箭头。
 */
@Composable
fun ScheduleScreen(
    modifier: Modifier = Modifier,
    viewModel: ScheduleViewModel = hiltViewModel(),
    loginViewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel, loginViewModel, snackbarHostState) {
        suspend fun present(message: UiMessage) {
            val result = snackbarHostState.showSnackbar(
                message = message.text,
                actionLabel = message.actionLabel,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) message.onAction?.invoke()
        }

        // 两个 Channel 并行订阅：showSnackbar 会挂起直到用户看完，串行 await 会让第二个来源永远收不到
        launch { viewModel.messages.collect { present(it) } }
        launch { loginViewModel.messages.collect { present(it) } }
    }

    // 今天与「正在显示那一周的星期一」。用于表头标注日期、高亮今天所在的列
    val today = remember { LocalDate.now() }
    val weekStartDate = remember(state.termStartDate, state.displayedWeek) {
        val start = state.termStartDate
        val week = state.displayedWeek
        if (start == null || week == null || week < 1) {
            null
        } else {
            start.plusDays((week - 1) * DAYS_PER_WEEK)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            ScheduleTopBar(
                state = state,
                showSampleEntry = BuildConfig.DEBUG,
                onRefresh = viewModel::requestRefresh,
                onSelectLayout = viewModel::setLayout,
                onToggleShowWeekend = viewModel::toggleShowWeekend,
                onToggleStaggeredTimes = viewModel::toggleStaggeredTimes,
                onToggleRememberLogin = viewModel::toggleRememberLogin,
                onClearRememberedLogin = viewModel::clearRememberedLogin,
                onSelectWeek = viewModel::selectWeek,
                onOpenTermStartPicker = viewModel::showTermStartPicker,
                onLoadSample = viewModel::loadSample,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            when {
                state.initializing -> CenteredProgress()
                !state.hasCache -> NoCacheState(onFetchSchedule = viewModel::requestRefresh)
                state.layout == ScheduleLayout.LIST -> ListPlaceholder()
                else -> TableContent(
                    state = state,
                    weekStartDate = weekStartDate,
                    today = today,
                    canGoPrevious = state.canGoPrevious,
                    canGoNext = state.canGoNext,
                    onBlockClick = viewModel::showCourseDetail,
                    onOpenTimeTable = viewModel::showTimeTableEditor,
                    onPreviousWeek = viewModel::previousWeek,
                    onNextWeek = viewModel::nextWeek,
                )
            }

            // 顶部细进度条：不遮挡表格，也不像模态框那样打断操作
            if (state.refreshing) {
                LinearProgressIndicator(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth())
            }
        }
    }

    // region 对话框

    if (state.dataSourcePickerVisible) {
        DataSourceSelectionDialog(
            onDismissRequest = viewModel::dismissDataSourcePicker,
            onSourceSelected = viewModel::onDataSourceSelected,
        )
    }

    if (state.loginVisible) {
        LoginDialog(
            dataSource = state.pendingDataSource,
            onDismissRequest = viewModel::dismissLogin,
            onLoginSucceeded = viewModel::onLoginSucceeded,
            viewModel = loginViewModel,
        )
    }

    if (state.timeTableEditorVisible) {
        TimeTableDialog(onDismissRequest = viewModel::dismissTimeTableEditor)
    }

    if (state.termStartPickerVisible) {
        val inferred = state.termStartDate ?: today
        TermStartDatePickerDialog(
            inferredDate = inferred,
            manualDate = if (state.termStartIsInferred) null else state.termStartDate,
            onConfirm = { date ->
                viewModel.setTermStartDate(date)
                viewModel.dismissTermStartPicker()
            },
            onUseInferred = {
                viewModel.setTermStartDate(null)
                viewModel.dismissTermStartPicker()
            },
            onDismissRequest = viewModel::dismissTermStartPicker,
        )
    }

    state.detailBlock?.let { block ->
        CourseDetailDialog(
            block = block,
            onDismissRequest = viewModel::dismissCourseDetail,
            onDelete = viewModel::deleteCourse,
        )
    }

    // endregion
}

/**
 * 表格分支。
 *
 * 即使这一周没有课也**照常画出网格与时间轴**，只在中间叠一条说明：
 * 空表格比一片空白更能说明「数据没问题，这周真的没课」。
 *
 * 表格主体通过左右滑动触发周次切换（上一周 / 下一周），滑动阈值约为 80dp。
 */
@Composable
private fun TableContent(
    state: ScheduleUiState,
    weekStartDate: LocalDate?,
    today: LocalDate,
    canGoPrevious: Boolean,
    canGoNext: Boolean,
    onBlockClick: (CourseBlock) -> Unit,
    onOpenTimeTable: () -> Unit,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
) {
    val grid = state.grid ?: run {
        CenteredProgress()
        return
    }

    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { SWIPE_THRESHOLD_DP.toPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(canGoPrevious, canGoNext, swipeThresholdPx) {
                var totalDrag = 0f
                detectHorizontalDragGestures(
                    onDragStart = { totalDrag = 0f },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        totalDrag += amount
                    },
                    onDragEnd = {
                        if (totalDrag > swipeThresholdPx && canGoPrevious) {
                            onPreviousWeek()
                        } else if (totalDrag < -swipeThresholdPx && canGoNext) {
                            onNextWeek()
                        }
                    },
                )
            },
    ) {
        ScheduleTable(
            grid = grid,
            ruler = state.ruler,
            modifier = Modifier.fillMaxSize(),
            weekStartDate = weekStartDate,
            today = today,
            showWeekend = state.showWeekend,
            seasonLabel = state.season.label,
            onOpenTimeTable = onOpenTimeTable,
            onBlockClick = onBlockClick,
        )

        // 缓存只覆盖教学周且每周都有记录，所以空白网格只有两种可能：
        // 这一周真的没课，或已走到缓存之外的考试周 —— 两者都是「没课」，不需要区别对待
        if (grid.isEmpty) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
                tonalElevation = 2.dp,
            ) {
                Text(
                    text = stringResource(R.string.empty_week_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }
        }
    }
}

/**
 * 无缓存时的引导态（技术设计文档 §3：缓存存在性决定首屏）。
 *
 * 按钮不直接开登录表单，而是先让用户选择获取方式（中转站 / 直连教务系统）。
 */
@Composable
private fun NoCacheState(onFetchSchedule: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.empty_no_cache_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.empty_no_cache_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onFetchSchedule) {
            Text(stringResource(R.string.empty_fetch_schedule))
        }
    }
}

/** 列表布局的占位（技术设计文档 §6.1：先实现表格，列表预留抽象）。 */
@Composable
private fun ListPlaceholder() {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.schedule_list_placeholder),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CenteredProgress() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

private const val DAYS_PER_WEEK = 7L

/** 左右滑动切换周次的触发阈值。 */
private val SWIPE_THRESHOLD_DP = 80.dp
