package com.github.riley.coreplus.domain.repository

import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.model.PublicClassSummary
import com.github.riley.coreplus.domain.model.Schedule
import kotlinx.coroutines.flow.Flow

/**
 * 课表仓库：技术设计文档 §5 中「按周取数据：先查缓存，命中返回；未命中请求后端并写入」的落点。
 *
 * 与文档的一处刻意差异：本仓库**不会**在缓存未命中时自动发起网络请求。
 * 原因是拉取必须先建立会话，而登录需要用户输入验证码，无法在数据层静默完成；
 * 中转站还会在确认窗口里让用户看过冷却与身份之后才决定是否花掉一次昂贵请求（技术设计文档 §6.8）。
 * 因此实际策略是「缓存命中即返回，未命中则由 UI 走登录 / 确认流程后显式调用 [refresh]」。
 * 首屏判定仍按文档要求由本仓库的 [schedule] / [cached] 提供「是否有缓存」。
 */
interface ScheduleRepository {

    /**
     * 缓存的变化流。
     *
     * 初始值为磁盘上的现有缓存（可能为 null，表示无缓存）。
     * 刷新成功、删除课程、载入示例数据后都会重新发射，UI 因此能实时响应本地编辑。
     */
    val schedule: Flow<Schedule?>

    /** 读取当前缓存；无缓存或缓存损坏时返回 null。 */
    suspend fun cached(): Schedule?

    /** 是否已有缓存，供首屏决定「进引导页还是课表页」。 */
    suspend fun hasCache(): Boolean

    /**
     * 拉取整学期课表并**整体覆盖**缓存。
     *
     * 一次请求拿回整学期，因此不存在「部分周成功、部分周失败」：要么整份成功，
     * 要么整份失败且缓存保持原样。会话凭据不存在时不发起请求，直接返回 [RefreshResult.Failure]。
     *
     * @param source 数据来源。[DataSourceType.BACKEND] 走后端中转，
     *   [DataSourceType.SCHOOL_DIRECT] 直连学校教务系统。
     *   [DataSourceType.PUBLIC_POOL] 不走本方法：池导入需先选定班级，请调
     *   [refreshFromPool]，这里传入它只会得到防御性失败。
     */
    suspend fun refresh(source: DataSourceType): RefreshResult

    /**
     * 列出公共缓存池中全部班级的摘要（`GET /schedule/pool`，无需鉴权）。
     *
     * 服务端保证按学院码 → 专业码 → 班级码升序，客户端按返回原序展示。
     * 池为空时返回 [PoolListResult.Success] + 空列表（HTTP 200），**不是**错误；
     * 条目数不设上限假设，列表不分页。
     */
    suspend fun poolSummaries(): PoolListResult

    /**
     * 从公共缓存池导入指定班级的课表并**整体覆盖**缓存（同 [refresh] 的覆盖语义）。
     *
     * 全程匿名：不读也不清 token / Cookie，失败时不会触发重新登录
     * （`SCHEDULE_NOT_CACHED` 的语义是「池里没这份数据」，见 [AppError.NotCached]）。
     *
     * @param key 列表端点下发的 8 位班级键，原样传入，不做本地拼接或校验
     */
    suspend fun refreshFromPool(key: String): RefreshResult

    /** 删除一门课程并**立即覆盖缓存**（技术设计文档 §3：本地编辑直接覆盖，刷新后会丢失）。 */
    suspend fun deleteCourse(course: Course): AppError?

    /**
     * 写入一份示例课表，用于后端未就绪时验证 UI。
     *
     * 仅在 debug 构建中暴露入口，见 `data/local/SampleScheduleProvider`。
     */
    suspend fun loadSample(): AppError?
}

/** [ScheduleRepository.poolSummaries] 的结果。 */
sealed interface PoolListResult {

    /** 拉取成功，[summaries] 按服务端原序。空池时为空列表。 */
    data class Success(val summaries: List<PublicClassSummary>) : PoolListResult

    /** 拉取失败（网络 / 后端错误），UI 展示错误并提供重试。 */
    data class Failure(val error: AppError) : PoolListResult
}

/** [ScheduleRepository.refresh] 的结果。 */
sealed interface RefreshResult {

    /**
     * 拉取成功并已写入缓存。
     *
     * @property schedule 刷新后的完整缓存。通常情况下就是本次响应；
     *   仅当本次一门课都没解析到时（见 `Schedule.overwrittenBy` 的空响应守卫）才是旧数据
     */
    data class Success(val schedule: Schedule) : RefreshResult

    /** 拉取失败。此时缓存保持原样，不做任何写入。 */
    data class Failure(val error: AppError) : RefreshResult
}
