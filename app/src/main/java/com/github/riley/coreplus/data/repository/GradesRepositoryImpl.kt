package com.github.riley.coreplus.data.repository

import com.github.riley.coreplus.data.local.GradesCacheDataSource
import com.github.riley.coreplus.data.remote.ApiResult
import com.github.riley.coreplus.data.remote.CorePlusApi
import com.github.riley.coreplus.data.remote.dto.toGrades
import com.github.riley.coreplus.data.session.BackendSessionManager
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.error.requiresRelogin
import com.github.riley.coreplus.domain.model.Grades
import com.github.riley.coreplus.domain.repository.GradesRefreshResult
import com.github.riley.coreplus.domain.repository.GradesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 成绩仓库实现，骨架与 [ScheduleRepositoryImpl] 一致：
 * - [mutex] 串行化「读-改-写」，内存镜像 [current] + 惰性单次读盘 [ensureLoaded]；
 * - 写盘失败时不更新内存镜像；
 * - 后端不下发 200 + 空成绩单；拉到空成绩时视为解析失配，不覆盖已有缓存；
 * - 冷却记账在 [CorePlusApi.fetchGrades] 内完成（成功失败都记），本层不碰；
 * - 会话失效时连同磁盘副本一起清掉。
 */
@Singleton
class GradesRepositoryImpl @Inject constructor(
    private val cache: GradesCacheDataSource,
    private val corePlusApi: CorePlusApi,
    private val sessionManager: BackendSessionManager,
) : GradesRepository {

    private val mutex = Mutex()

    private val current = MutableStateFlow<Grades?>(null)

    @Volatile
    private var loaded = false

    override val grades: Flow<Grades?> = current.onStart { ensureLoaded() }

    override suspend fun cached(): Grades? {
        ensureLoaded()
        return current.value
    }

    override suspend fun refresh(): GradesRefreshResult =
        when (val result = corePlusApi.fetchGrades()) {
            is ApiResult.Error -> {
                if (result.error.requiresRelogin) sessionManager.clear()
                GradesRefreshResult.Failure(result.error)
            }

            is ApiResult.Success -> {
                val fetched = result.data.toGrades()
                // 绝不用空数据覆盖缓存
                if (fetched.isEmpty) {
                    GradesRefreshResult.Failure(AppError.MalformedResponse)
                } else {
                    persistFetched(fetched)
                }
            }
        }

    /** 整体覆盖缓存；写盘失败时不更新内存镜像。 */
    private suspend fun persistFetched(fetched: Grades): GradesRefreshResult {
        ensureLoaded()
        return mutex.withLock {
            val failure = cache.write(fetched)
            if (failure != null) return@withLock GradesRefreshResult.Failure(AppError.Storage(failure))

            current.value = fetched
            GradesRefreshResult.Success(fetched)
        }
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