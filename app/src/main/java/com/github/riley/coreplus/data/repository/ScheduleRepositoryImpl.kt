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
 * [ScheduleRepository] 实现：缓存优先 + 刷新时整体覆盖。
 *
 * - 内存镜像 [current]：首次访问时读入磁盘缓存并常驻，写操作同时更新内存流与磁盘。
 * - 不自动联网：缓存未命中时由 UI 显式调用 [refresh]；首屏判定由 [hasCache] 提供。
 * - 每次成功拉取都完整覆盖缓存（[persistFetched]）。
 * - 写盘失败时不更新内存镜像。
 * - 路由：[DataSourceType.BACKEND] 走 [CorePlusApi]，[DataSourceType.SCHOOL_DIRECT] 走 [SchoolApi]；
 *   [DataSourceType.PUBLIC_POOL] 不走 [refresh]，先由 [poolSummaries] 列班级、再由 [refreshFromPool] 按班级键导入，
 *   全程匿名、不碰任何会话凭据。
 */
@Singleton
class ScheduleRepositoryImpl @Inject constructor(
    private val cache: ScheduleCacheDataSource,
    private val corePlusApi: CorePlusApi,
    private val schoolApi: SchoolApi,
    private val sampleProvider: SampleScheduleProvider,
    private val sessionManager: BackendSessionManager,
) : ScheduleRepository {

    /** 串行化「读-改-写」。 */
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
            // UI 层不会把 PUBLIC_POOL 递到这里；池走 refreshFromPool
            DataSourceType.PUBLIC_POOL -> RefreshResult.Failure(
                AppError.BadRequest("公共缓存池请按班级导入，应调用 refreshFromPool"),
            )
        }
    }

    /**
     * 公共池列表：失败归一化为 [PoolListResult.Failure]，成功保持服务端原序。
     * 不过滤 [com.github.riley.coreplus.domain.model.PublicClassSummary.key] 为空的条目；
     * 后端契约保证 key 为定宽 8 位。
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
     * 按班级键导入池课表，复用 [toSchedule] 映射与 [persistFetched] 覆盖链路。
     * 失败时不清任何会话凭据、不触发重登。
     */
    override suspend fun refreshFromPool(key: String): RefreshResult =
        when (val result = corePlusApi.fetchPoolEntry(key)) {
            is ApiResult.Error -> RefreshResult.Failure(result.error)
            is ApiResult.Success -> persistFetched(result.data.toSchedule())
        }

    /** 从后端拉取课表；无有效会话时 [CorePlusApi.fetchSchedule] 不发请求，直接返回 `LoginRequired`。 */
    private suspend fun refreshFromBackend(): RefreshResult {
        return when (val result = corePlusApi.fetchSchedule()) {
            is ApiResult.Error -> {
                // 会话失效时连同磁盘副本一起清掉
                if (result.error.requiresRelogin) sessionManager.clear()
                RefreshResult.Failure(result.error)
            }

            is ApiResult.Success -> persistFetched(result.data.toSchedule())
        }
    }

    /**
     * 从学校教务系统直接拉取课表：返回 HTML，单次请求覆盖整个学期，
     * 周次范围由解析器展开为具体周。
     */
    private suspend fun refreshFromSchool(): RefreshResult {
        return when (val result = schoolApi.fetchSchedule()) {
            is ApiResult.Error -> {
                // 会话失效时清空 Cookie
                if (result.error.requiresRelogin) schoolApi.clearSession()
                RefreshResult.Failure(result.error)
            }

            is ApiResult.Success -> {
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
     * 用本次拉取结果整体覆盖缓存；覆盖规则与空响应守卫在 [Schedule.overwrittenBy]。
     * 写盘失败时不更新内存镜像。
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
            val snapshot = current.value ?: return@withLock null
            // 目标周不在缓存里时按「无事可做」返回 null，不算失败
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

    /** 惰性把磁盘缓存读进内存，只执行一次。 */
    private suspend fun ensureLoaded() {
        if (loaded) return
        mutex.withLock {
            if (loaded) return@withLock
            current.value = cache.read()
            loaded = true
        }
    }
}
