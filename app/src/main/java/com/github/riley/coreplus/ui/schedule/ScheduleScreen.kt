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
 * 课表主界面。
 *
 * 只负责三件事：把 [ScheduleUiState] 分派给对应的渲染分支、承载 Snackbar、挂载对话框。
 * 所有计算都在 [ScheduleViewModel] 里完成，因此本文件里没有任何业务判断。
 *
 * ## 布局分支（技术设计文档 §6.1）
 *
 * 表格与列表**共享同一个 UiState**，靠 [ScheduleUiState.layout] 选择渲染分支：
 * [TableContent] 画「星期 × 小节」的网格，[ListContent] 只看一天。
 * 两个分支都不自己做计算：时间、连课合并、可见星期、当前看的是哪一天全部来自
 * ViewModel 派生好的字段，因此切换布局不会改变任何数据口径。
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
 *
 * 列表布局用同一个手势（[swipeToSwitchPage]），但翻的是**星期**而不是周次：
 * 列表一次只画一天，星期才是它自己的那一根轴；周次仍然靠顶栏的周次选择器。
 */
@Composable
fun ScheduleScreen(
    modifier: Modifier = Modifier,
    viewModel: ScheduleViewModel = hiltViewModel(),
    loginViewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    // 「更多设置」与「背景浓度调节面板」互斥：设置里点「调整背景浓度」先关设置、
    // 再开面板；面板确认后反过来。两个开关因此必须由本层统一持有，
    // 不能像其他顶栏对话框那样埋在 ScheduleTopBar 内部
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
            // 背景图垫在内容 Box 最底层：表格 / 列表两种布局共用同一张图。
            // 只有「模式为 IMAGE 且解码完成」才画；解码期间按纯色画，不阻塞首帧
            val imageBackground = state.backgroundImage
                .takeIf { state.backgroundMode == ScheduleBackground.IMAGE }
            if (imageBackground != null) {
                Image(
                    bitmap = imageBackground,
                    contentDescription = null,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                )
                // 全局纱罩：压制花图对比度，浓度滑条只调这一层；深色主题下自动变暗色纱罩
                BackgroundVeil(
                    density = viewModel.backgroundDensity,
                    modifier = Modifier.matchParentSize(),
                )
            }

            // 各卡片经 CompositionLocal 感知图片模式选 alpha，中间层不必逐层传参；
            // 纯色模式下恒为 false，所有取值走各文件原有常量（零回归）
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

            // 顶部细进度条：不遮挡表格，也不像模态框那样打断操作
            if (state.refreshing) {
                LinearProgressIndicator(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth())
            }
        }
    }

    // 背景浓度调节面板：叠在 Scaffold **之外**的根层级。Scaffold 的内容槽与顶栏是并列插槽，
    // 且内容先绘制（顶栏永远压在内容之上），面板放在内容里就盖不住顶栏；而 setContent 的
    // 根节点是堆叠布局（RootMeasurePolicy 把每个子节点都放在 (0,0)，后组合的画在上层），
    // 因此 emit 在 Scaffold 之后就能拿到整屏最上层，独占全部输入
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

    // 成绩对话框先渲染：登录 / 确认窗口叠在它之上（后组合的 Dialog 在上层），
    // 拉取成功后它留在原地，由仓库流自动更新内容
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

    // 已登录且会话有效：不进登录框，而是到这里确认。与 loginVisible 互斥，
    // 但认证失败时 ViewModel 会先收起本窗口再开登录框，两者不会同屏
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
 * 表格分支。
 *
 * 即使这一周没有课也**照常画出网格与时间轴**，只在中间叠一条说明：
 * 空表格比一片空白更能说明「数据没问题，这周真的没课」。
 *
 * 表格主体通过左右滑动触发周次切换（上一周 / 下一周），滑动阈值约为 80dp。
 * 走到缓存之外的考试周时同样画空网格 + 居中说明，与列表布局的口径一致。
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

        // 缓存只覆盖教学周且每周都有记录，所以空白网格只有两种可能：
        // 这一周真的没课，或已走到缓存之外的考试周 —— 两者都是「没课」，不需要区别对待
        if (grid.isEmpty) {
            EmptyWeekHint()
        }
    }
}

/**
 * 列表分支：顶栏下方一行「日期 + 星期」，下面是一天的节次卡片。
 *
 * 只看一天，因此需要 [ScheduleDayBar] 提供星期入口；作息表入口也收在那一行里
 * （表格把它长在行头左上角，列表没有那个位置）。
 *
 * 左右滑动翻的是**星期**，而且**首尾循环**（[ScheduleViewModel.nextDay]），
 * 所以上下界恒为 true；这一周没课时同样叠一条居中说明。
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
    // 那一天在这一周里是几号；所显示的周不在缓存里时没有日期可标
    val dayDate = weekStartDate?.plusDays((day.value - 1).toLong())
    // 所显示那一周里「今天」是星期几：翻到别的周就没有今天可标，
    // 「今天」标签与下拉里的主色项会一起消失，不会把上周的周三当成今天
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
 *
 * 单独成一个叶子函数只为一件事：**把浓度流的订阅点按在这里**。浓度是拖滑条时
 * 每帧都在改的值，若在 [ScheduleScreen] 顶层读它，整屏（包括课表主体）都会跟着重组；
 * 读在这里，每帧只有一个纯色块重画。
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

/**
 * 「这一周没有课」的居中说明，表格与列表共用。
 *
 * 半透明的卡片浮在空网格 / 空卡片上面：底下的节次轴照常可见，
 * 用户能直接确认「作息表没问题，这周真的没课」。
 */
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
 * 课表主体上的「左右滑动」手势：滑过阈值就触发对应方向的回调。
 *
 * 表格用它翻周、列表用它翻天，阈值与累计口径只有一份实现。
 * 两个开关作为 `pointerInput` 的 key：它们变了就要重启识别器，否则识别器里
 * 捕获的是第一次组合时的布尔值，翻到边界后按钮会静默失效。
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

/**
 * 无缓存时的引导态（技术设计文档 §3：缓存存在性决定首屏）。
 *
 * 按钮不直接开登录表单，而是先让用户选择获取方式（中转站 / 直连教务系统 / 公共池）。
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

@Composable
private fun CenteredProgress() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

private const val DAYS_PER_WEEK = 7L

/** 左右滑动切换周次的触发阈值。 */
private val SWIPE_THRESHOLD_DP = 80.dp
