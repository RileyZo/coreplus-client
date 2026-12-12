package com.github.riley.coreplus.data.repository

import com.github.riley.coreplus.data.local.SampleScheduleProvider
import com.github.riley.coreplus.data.local.ScheduleCacheDataSource
import com.github.riley.coreplus.data.remote.ApiResult
import com.github.riley.coreplus.data.remote.CorePlusApi
import com.github.riley.coreplus.data.remote.dto.toSchedule
import com.github.riley.coreplus.data.remote.dto.toSummary
import com.github.riley.coreplus.data.school.SchoolApi
import com.github.riley.coreplus.data.session.BackendSessionManager
import com.github.riley.coreplus.data.school.ScheduleHtmlParser
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.error.requiresRelogin
import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.model.Schedule
import com.github.riley.coreplus.domain.repository.PoolListResult
import com.github.riley.coreplus.domain.repository.RefreshResult
import com.github.riley.coreplus.domain.repository.ScheduleRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [ScheduleRepository] 的实现：缓存优先 + 刷新时整体覆盖。
 *
 * **内存镜像**：首次访问时把磁盘缓存读进 [current]，之后常驻。
 * 所有写操作同时更新内存流与磁盘，UI 因此能实时响应本地编辑（如删除课程），
 * 也避免了每次周次切换都读盘。
 *
 * **不会自动联网**：技术设计文档 §5 描述的是「未命中则请求后端」，但拉取必须先登录，
 * 而登录需要用户输入验证码，数据层无法静默完成。因此这里的策略是
 * 「缓存命中即返回，未命中由 UI 引导登录后显式调用 [refresh]」，
 * 首屏判定仍按文档要求由 [hasCache] 提供。
 *
 * **服务端不留副本**：中转站已移除结果缓存，刷新冷却期内重复请求会得到 `429`。
 * 因此本地缓存是冷却期内展示的唯一依据，每次成功拉取都必须完整覆盖它（[persistFetched]）。
 *
 * **写失败即视为操作失败**：磁盘写入出错时**不更新**内存镜像，
 * 保证「界面显示的」与「已持久化的」始终一致，不会出现重启后数据凭空消失的错觉。
 *
 * **三条数据源路由**：根据 [DataSourceType] 路由到 CorePlus 后端或学校教务系统直连；
 * 公共缓存池（[DataSourceType.PUBLIC_POOL]）不走 [refresh]，而是先 [poolSummaries]
 * 列班级、再 [refreshFromPool] 按班级键导入，全程匿名、不碰任何会话凭据。
 */
@Singleton
class ScheduleRepositoryImpl @Inject constructor(
    private val cache: ScheduleCacheDataSource,
    private val corePlusApi: CorePlusApi,
    private val schoolApi: SchoolApi,
    private val sampleProvider: SampleScheduleProvider,
    private val sessionManager: BackendSessionManager,
) : ScheduleRepository {

    /** 串行化「读-改-写」，避免并发刷新或并发编辑互相覆盖。 */
    private val mutex = Mutex()

    private val current = MutableStateFlow<Schedule?>(null)

    @Volatile
    private var loaded = false

    override val schedule: Flow<Schedule?> = current.onStart { ensureLoaded() }

    override suspend fun cached(): Schedule? {
        ensureLoaded()
        return current.value
    }

    override suspend fun hasCache(): Boolean = cached() != null

    override suspend fun refresh(source: DataSourceType): RefreshResult {
        return when (source) {
            DataSourceType.BACKEND -> refreshFromBackend()
            DataSourceType.SCHOOL_DIRECT -> refreshFromSchool()
            // 池来源需先选定班级，走 refreshFromPool；UI 层不会把 PUBLIC_POOL 递到这里
            DataSourceType.PUBLIC_POOL -> RefreshResult.Failure(
                AppError.BadRequest("公共缓存池请按班级导入，应调用 refreshFromPool"),
            )
        }
    }

    /**
     * 公共池列表：失败归一化为 [PoolListResult.Failure]，成功保持服务端原序。
     *
     * 不过滤 [com.github.riley.coreplus.domain.model.PublicClassSummary.key] 为空的脏条目：
     * 后端契约保证下发定宽 8 位键，真出了脏数据点进去会得到 400/404，
     * UI 已能展示错误并留在列表，比静默丢条目更容易暴露后端问题。
     */
    override suspend fun poolSummaries(): PoolListResult =
        when (val result = corePlusApi.fetchPoolList()) {
            is ApiResult.Error -> PoolListResult.Failure(result.error)
            is ApiResult.Success -> PoolListResult.Success(
                // 服务端不分页也不假设上限，客户端同样不截断
                result.data.items.map { it.toSummary() },
            )
        }

    /**
     * 按班级键导入池课表。
     *
     * 正文结构与 `GET /schedule` 完全一致，复用同一份 [toSchedule] 映射与
     * [persistFetched] 覆盖链路，因此缓存形状与另两条来源逐字节相同。
     * 失败时**不清任何凭据**：`SCHEDULE_NOT_CACHED` 是「池里没这份数据」，
     * 与 token / Cookie 无关（API 文档 §5 明确要求不得触发重登）。
     */
    override suspend fun refreshFromPool(key: String): RefreshResult =
        when (val result = corePlusApi.fetchPoolEntry(key)) {
            is ApiResult.Error -> RefreshResult.Failure(result.error)
            is ApiResult.Success -> persistFetched(result.data.toSchedule())
        }

    /**
     * 从后端拉取课表。
     *
     * 会话已由登录流程建立（或由 [BackendSessionManager] 从磁盘恢复），
     * 没有有效会话时 [CorePlusApi.fetchSchedule] 不会发请求，直接得到 `LoginRequired`。
     * 冷却记账也在 `CorePlusApi` 里完成，本层不碰。
     */
    private suspend fun refreshFromBackend(): RefreshResult {
        return when (val result = corePlusApi.fetchSchedule()) {
            is ApiResult.Error -> {
                // token 或学校会话已失效：连同磁盘副本一起清掉，强制下次走完整登录流程
                if (result.error.requiresRelogin) sessionManager.clear()
                RefreshResult.Failure(result.error)
            }

            is ApiResult.Success -> persistFetched(result.data.toSchedule())
        }
    }

    /**
     * 从学校教务系统直接拉取课表。
     *
     * 学校返回 HTML 格式的课表，需要解析后转换为 Schedule 领域模型。
     * 单次请求包含整个学期的所有周次，周次范围由解析器展开为具体周。
     */
    private suspend fun refreshFromSchool(): RefreshResult {
        return when (val result = schoolApi.fetchSchedule()) {
            is ApiResult.Error -> {
                // 会话失效时清空，强制下次重新登录
                if (result.error.requiresRelogin) schoolApi.clearSession()
                RefreshResult.Failure(result.error)
            }

            is ApiResult.Success -> {
                // 解析 HTML 为 Schedule
                val schedule = try {
                    ScheduleHtmlParser.parse(result.data)
                } catch (_: Exception) {
                    return RefreshResult.Failure(AppError.MalformedResponse)
                }
                persistFetched(schedule)
            }
        }
    }

    /**
     * 用本次拉取结果整体覆盖缓存（技术设计文档 §3「整体覆盖」）。
     *
     * 覆盖规则与空响应守卫都在 [Schedule.overwrittenBy] 里；写盘失败时不更新内存镜像。
     */
    private suspend fun persistFetched(fetched: Schedule): RefreshResult {
        ensureLoaded()
        return mutex.withLock {
            val next = current.value?.overwrittenBy(fetched) ?: fetched

            val failure = cache.write(next)
            if (failure != null) return@withLock RefreshResult.Failure(AppError.Storage(failure))

            current.value = next
            RefreshResult.Success(next)
        }
    }

    override suspend fun deleteCourse(course: Course): AppError? {
        ensureLoaded()
        return mutex.withLock {
            val snapshot = current.value ?: return@withLock null   // 无缓存时无事可做
            // 目标周不在缓存里（例如已被别的操作改过）时无事可做
            if (snapshot.week(course.week) == null) return@withLock null

            val updated = snapshot.copy(
                weeks = snapshot.weeks.map {
                    if (it.weekNumber == course.week) it.withoutCourse(course) else it
                },
            )

            val failure = cache.write(updated)
            if (failure != null) return@withLock AppError.Storage(failure)

            current.value = updated
            null
        }
    }

    override suspend fun loadSample(): AppError? = mutex.withLock {
        val sample = sampleProvider.schedule()

        val failure = cache.write(sample)
        if (failure != null) return@withLock AppError.Storage(failure)

        current.value = sample
        loaded = true
        null
    }

    /**
     * 惰性把磁盘缓存读进内存，只执行一次。
     *
     * 双重检查：绝大多数调用在 [loaded] 为 true 时直接返回，不竞争锁。
     */
    private suspend fun ensureLoaded() {
        if (loaded) return
        mutex.withLock {
            if (loaded) return@withLock
            current.value = cache.read()
            loaded = true
        }
    }
}
