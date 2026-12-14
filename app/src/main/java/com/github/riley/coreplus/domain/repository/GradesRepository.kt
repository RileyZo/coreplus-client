package com.github.riley.coreplus.domain.repository

import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.Grades
import kotlinx.coroutines.flow.Flow

/**
 * 成绩仓库：`GET /grades` 的缓存与刷新落点，策略与 [ScheduleRepository] 一致。
 *
 * - **只有中转站一条来源**：[refresh] 不带数据源参数。
 * - **不自动联网**：缓存命中即返回，未命中由 UI 走登录 / 确认流程后显式调用 [refresh]。
 * - **整体覆盖**：一次请求拿回全部学期，不存在部分成功；失败时缓存保持原样。
 */
interface GradesRepository {

    /**
     * 缓存的变化流。
     *
     * 初始值为磁盘上的现有缓存（可能为 null，表示无缓存）；刷新成功后重新发射。
     */
    val grades: Flow<Grades?>

    /** 读取当前缓存；无缓存或缓存损坏时返回 null。 */
    suspend fun cached(): Grades?

    /**
     * 拉取全部学期成绩并**整体覆盖**缓存。
     *
     * 无有效会话时不发起请求，直接返回 [GradesRefreshResult.Failure]
     * （[AppError.LoginRequired]）。解析出一门课都没有的响应同样按失败处理，绝不用空数据覆盖已缓存的成绩。
     */
    suspend fun refresh(): GradesRefreshResult
}

/** [GradesRepository.refresh] 的结果。 */
sealed interface GradesRefreshResult {

    /** 拉取成功并已写入缓存，[grades] 就是本次响应（整体覆盖，无合并）。 */
    data class Success(val grades: Grades) : GradesRefreshResult

    /** 拉取失败。此时缓存保持原样，不做任何写入。 */
    data class Failure(val error: AppError) : GradesRefreshResult
}