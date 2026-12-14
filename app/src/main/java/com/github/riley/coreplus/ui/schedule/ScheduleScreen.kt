package com.github.riley.coreplus.ui.schedule

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.riley.coreplus.BuildConfig
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.ScheduleBackground
import com.github.riley.coreplus.domain.model.ScheduleLayout
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.schedule.CourseBlock
import com.github.riley.coreplus.ui.common.UiMessage
import com.github.riley.coreplus.ui.grades.GradeDetailDialog
import com.github.riley.coreplus.ui.grades.GradesDialog
import com.github.riley.coreplus.ui.schedule.list.ScheduleDayBar
import com.github.riley.coreplus.ui.schedule.list.ScheduleList
import com.github.riley.coreplus.ui.login.DataSourceSelectionDialog
import com.github.riley.coreplus.ui.login.FetchConfirmDialog
import com.github.riley.coreplus.ui.login.LoginDialog
import com.github.riley.coreplus.ui.login.LoginViewModel
import com.github.riley.coreplus.ui.schedule.table.ScheduleTable
import com.github.riley.coreplus.ui.timetable.TimeTableDialog
import java.time.LocalDate
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 课表主界面：把 [ScheduleUiState] 分派给对应的渲染分支、承载 Snackbar、挂载对话框。
 * 所有计算都在 [ScheduleViewModel] 里完成，本文件不含业务判断。
 *
 * 表格与列表共享同一份状态，[ScheduleUiState.layout] 只选择渲染分支：
 * [TableContent] 画「星期 × 小节」的网格，[ListContent] 只看一天，切换布局不改变数据口径。
 *
 * [ScheduleViewModel.messages] 与 [LoginViewModel.messages] 是 `Channel`，汇入同一个
 * [SnackbarHostState] 依次播放；提示不属于状态，旋转屏幕不重放。
 *
 * 周次切换由课表主体上的左右滑动（[swipeToSwitchPage]）触发：表格分支翻周次，
 * 列表分支翻星期；顶栏不提供导航箭头。
 */
@Composable
fun ScheduleScreen(
    modifier: Modifier = Modifier,
    viewModel: ScheduleViewModel = hiltViewModel(),
    loginViewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    // 「更多设置」与「背景浓度调节面板」互斥，两个开关由本层统一持有
    var moreSettingsVisible by rememberSaveable { mutableStateOf(false) }
    var densityAdjustVisible by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel, loginViewModel, snackbarHostState) {
        suspend fun present(message: UiMessage) {
            val result = snackbarHostState.showSnackbar(
                message = message.text,
                actionLabel = message.actionLabel,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) message.onAction?.invoke()
        }

        // 两条 Channel 必须并行订阅：showSnackbar 会挂起直到用户看完，不可串行 await
        launch { viewModel.messages.collect { present(it) } }
        launch { loginViewModel.messages.collect { present(it) } }
    }

    // 今天与「正在显示那一周的星期一」，供表头标注日期、高亮今天所在的列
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
                onSelectSolidBackground = { viewModel.setBackgroundMode(ScheduleBackground.SOLID) },
                onBackgroundImagePicked = viewModel::onBackgroundImagePicked,
                moreSettingsVisible = moreSettingsVisible,
                onOpenMoreSettings = { moreSettingsVisible = true },
                onDismissMoreSettings = { moreSettingsVisible = false },
                onAdjustBackgroundDensity = {
                    moreSettingsVisible = false
                    densityAdjustVisible = true
                },
                onSelectWeek = viewModel::selectWeek,
                onOpenTermStartPicker = viewModel::showTermStartPicker,
                onLoadSample = viewModel::loadSample,
                onOpenGrades = viewModel::openGrades,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            // 背景图垫在内容 Box 最底层，表格 / 列表共用同一张图；仅「模式为 IMAGE 且解码完成」时绘制
            val imageBackground = state.backgroundImage
                .takeIf { state.backgroundMode == ScheduleBackground.IMAGE }
            if (imageBackground != null) {
                Image(
                    bitmap = imageBackground,
                    contentDescription = null,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                )
                // 全局纱罩：浓度滑条只调这一层的 alpha，深色主题下为暗色纱罩
                BackgroundVeil(
                    density = viewModel.backgroundDensity,
                    modifier = Modifier.matchParentSize(),
                )
            }

            // 各卡片经 CompositionLocal 感知图片模式选 alpha，中间层不逐层传参；纯色模式下恒为 false
            CompositionLocalProvider(LocalImageBackgroundActive provides (imageBackground != null)) {
                when {
                    state.initializing -> CenteredProgress()
                    !state.hasCache -> NoCacheState(onFetchSchedule = viewModel::requestRefresh)
                    state.layout == ScheduleLayout.LIST -> ListContent(
                        state = state,
                        weekStartDate = weekStartDate,
                        today = today,
                        onBlockClick = viewModel::showCourseDetail,
                        onOpenTimeTable = viewModel::showTimeTableEditor,
                        onSelectDay = viewModel::selectDay,
                        onPreviousDay = viewModel::previousDay,
                        onNextDay = viewModel::nextDay,
                    )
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
            }

            // 顶部细进度条（非模态）
            if (state.refreshing) {
                LinearProgressIndicator(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth())
            }
        }
    }

    // 背景浓度面板须 emit 在 Scaffold 之后（根节点是堆叠布局，后组合的绘制在上层），
    // 才能盖住顶栏并独占全部输入
    if (densityAdjustVisible) {
        BackgroundDensityOverlay(
            density = viewModel.backgroundDensity,
            onValueChange = viewModel::setBackgroundDensity,
            // 面板自己负责「放弃时还原浓度」，这里只管收起面板、回到设置对话框
            onExit = {
                densityAdjustVisible = false
                moreSettingsVisible = true
            },
        )
    }

    // region 对话框

    // 成绩对话框先 emit，后组合的登录 / 确认 Dialog 叠在它之上；拉取成功后保持打开，内容由数据层自动更新
    if (state.gradesVisible) {
        GradesDialog(
            grades = state.grades,
            termsNewestFirst = state.gradesTermsNewestFirst,
            refreshing = state.refreshing,
            onRefresh = viewModel::requestGradesRefresh,
            onCourseClick = viewModel::showGradeDetail,
            onDismissRequest = viewModel::dismissGrades,
        )
    }

    state.gradeDetail?.let { course ->
        GradeDetailDialog(
            course = course,
            onDismissRequest = viewModel::dismissGradeDetail,
        )
    }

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

    // 与 loginVisible 互斥；认证失败时 ViewModel 先收起本窗口再开登录框，两者不会同屏
    if (state.fetchConfirmVisible) {
        FetchConfirmDialog(
            target = state.confirmTarget,
            name = state.confirmName,
            studentId = state.confirmStudentId,
            cooldownSeconds = state.confirmCooldownSeconds,
            fetching = state.refreshing,
            onConfirm = viewModel::confirmFetch,
            onLogout = viewModel::logout,
            onDismissRequest = viewModel::dismissFetchConfirm,
        )
    }

    if (state.poolPickerVisible) {
        PublicPoolDialog(
            loading = state.poolLoading,
            items = state.poolItems,
            error = state.poolError,
            importingKey = state.importingKey,
            onRetry = viewModel::loadPool,
            onImport = viewModel::importFromPool,
            onBack = viewModel::backToDataSourcePicker,
            onDismissRequest = viewModel::closePoolPicker,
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
 * 表格分支。没有课的那一周（含缓存之外的考试周）照常画网格与时间轴，中间叠一条居中说明。
 * 主体左右滑动切换周次，阈值 80dp。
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .swipeToSwitchPage(
                canGoPrevious = canGoPrevious,
                canGoNext = canGoNext,
                onPrevious = onPreviousWeek,
                onNext = onNextWeek,
            ),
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

        if (grid.isEmpty) {
            EmptyWeekHint()
        }
    }
}

/**
 * 列表分支：顶栏下方一行「日期 + 星期」，下面是一天的节次卡片。
 * 星期入口与作息表入口都在 [ScheduleDayBar] 那一行。
 *
 * 主体左右滑动切换星期、首尾循环（[ScheduleViewModel.nextDay]），上下界恒为 true；
 * 没课的那一周同样叠居中说明。
 */
@Composable
private fun ListContent(
    state: ScheduleUiState,
    weekStartDate: LocalDate?,
    today: LocalDate,
    onBlockClick: (CourseBlock) -> Unit,
    onOpenTimeTable: () -> Unit,
    onSelectDay: (Weekday) -> Unit,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
) {
    val grid = state.grid ?: run {
        CenteredProgress()
        return
    }

    val day = state.selectedDay
    // 那一天在这一周里是几号；所显示的周不在缓存里时为 null
    val dayDate = weekStartDate?.plusDays((day.value - 1).toLong())
    // 所显示那一周里的「今天」；不在本周时为 null，「今天」标签与下拉的主色项一起消失
    val todayInWeek = weekStartDate?.let { start ->
        Weekday.entries.firstOrNull { start.plusDays((it.value - 1).toLong()) == today }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScheduleDayBar(
            day = day,
            visibleDays = state.visibleDays,
            date = dayDate,
            todayInWeek = todayInWeek,
            seasonLabel = state.season.label,
            onSelectDay = onSelectDay,
            onOpenTimeTable = onOpenTimeTable,
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .swipeToSwitchPage(
                    canGoPrevious = true,
                    canGoNext = true,
                    onPrevious = onPreviousDay,
                    onNext = onNextDay,
                ),
        ) {
            ScheduleList(
                grid = grid,
                ruler = state.ruler,
                day = day,
                modifier = Modifier.fillMaxSize(),
                onBlockClick = onBlockClick,
            )

            if (grid.isEmpty) {
                EmptyWeekHint()
            }
        }
    }
}

/**
 * 背景图上方的全局纱罩。
 * 浓度流的订阅点必须落在本函数内：浓度每帧都在变，在 [ScheduleScreen] 顶层读会让整屏重组。
 */
@Composable
private fun BackgroundVeil(density: StateFlow<Float>, modifier: Modifier = Modifier) {
    val value by density.collectAsState()
    Box(
        modifier = modifier.background(
            MaterialTheme.colorScheme.surface.copy(alpha = veilAlpha(value)),
        ),
    )
}

/** 「这一周没有课」的居中说明；半透明卡片浮在空网格 / 空卡片之上，底下的节次轴仍可见。 */
@Composable
private fun EmptyWeekHint() {
    Surface(
        modifier = Modifier.padding(horizontal = 32.dp),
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

/**
 * 课表主体上的左右滑动手势：累计位移越过阈值即触发对应方向的回调。表格分支切周次、列表分支切星期。
 * [canGoPrevious] / [canGoNext] 必须作为 `pointerInput` 的 key，值变化时重启识别器。
 */
private fun Modifier.swipeToSwitchPage(
    canGoPrevious: Boolean,
    canGoNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
): Modifier =
    pointerInput(canGoPrevious, canGoNext) {
        val thresholdPx = with(density) { SWIPE_THRESHOLD_DP.toPx() }
        var totalDrag = 0f
        detectHorizontalDragGestures(
            onDragStart = { totalDrag = 0f },
            onHorizontalDrag = { change, amount ->
                change.consume()
                totalDrag += amount
            },
            onDragEnd = {
                if (totalDrag > thresholdPx && canGoPrevious) {
                    onPrevious()
                } else if (totalDrag < -thresholdPx && canGoNext) {
                    onNext()
                }
            },
        )
    }

/** 无缓存时的引导态。按钮打开数据源选择对话框（中转站 / 直连教务系统 / 公共池），不直接进登录表单。 */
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

@Composable
private fun CenteredProgress() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

private const val DAYS_PER_WEEK = 7L

/** 左右滑动切换（周次 / 星期）的触发阈值，单位 dp。 */
private val SWIPE_THRESHOLD_DP = 80.dp
