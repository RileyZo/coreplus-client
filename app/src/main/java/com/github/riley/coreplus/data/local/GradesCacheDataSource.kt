package com.github.riley.coreplus.data.local

import android.content.Context
import android.util.Log
import com.github.riley.coreplus.di.ApplicationJson
import com.github.riley.coreplus.di.IoDispatcher
import com.github.riley.coreplus.domain.model.Grades
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 成绩的本地 JSON 缓存数据源，与 [ScheduleCacheDataSource] 同一套约定：
 * - **原子写**：先写 `*.tmp`，`fsync` 落盘后 `renameTo` 覆盖目标（[AtomicFileWriter]），
 *   进程任意时刻被杀都只会留下完整的旧文件或完整的新文件。
 * - **串行化**：[mutex] 保证并发写入不互相覆盖 tmp 文件；读取不加锁。
 * - **损坏降级**：解析失败时把坏文件备份为 `*.corrupt`，当作「无缓存」返回 null。
 * - **缓存不过期**：服务端不留副本，本地缓存是冷却期内展示的唯一依据。
 *
 * 本类是**无状态的磁盘访问器**：内存镜像由 `GradesRepositoryImpl` 用 `StateFlow` 持有。
 */
@Singleton
class GradesCacheDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationJson private val json: Json,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
) {

    private val mutex = Mutex()

    private val cacheFile: File get() = File(context.filesDir, FILE_NAME)

    /** 上一次解析失败时被换下来的文件，仅供人工排查。 */
    private val corruptFile: File get() = File(context.filesDir, "$FILE_NAME.corrupt")

    /**
     * 读取缓存。
     *
     * @return 缓存内容；文件不存在、为空、或无法解析时返回 null
     */
    suspend fun read(): Grades? = withContext(dispatcher) {
        val file = cacheFile
        if (!file.exists() || file.length() == 0L) return@withContext null

        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w(TAG, "读取成绩缓存文件失败", e)
            return@withContext null
        }

        try {
            json.decodeFromString<Grades>(text)
        } catch (e: Exception) {
            Log.w(TAG, "成绩缓存文件无法解析，已备份为 .corrupt 并当作无缓存处理", e)
            quarantine(file)
            null
        }
    }

    /**
     * 原子地写入缓存。
     *
     * @return 失败原因；成功时返回 null
     */
    suspend fun write(grades: Grades): Throwable? = mutex.withLock {
        withContext(dispatcher) {
            val text = try {
                json.encodeToString(Grades.serializer(), grades)
            } catch (e: Exception) {
                Log.e(TAG, "序列化成绩失败", e)
                return@withContext e
            }

            try {
                AtomicFileWriter.write(cacheFile, text)
                null
            } catch (e: Exception) {
                Log.e(TAG, "写入成绩缓存文件失败", e)
                e
            }
        }
    }

    /** 删除缓存，回到「无缓存」状态。 */
    suspend fun clear() {
        mutex.withLock {
            withContext(dispatcher) {
                runCatching { cacheFile.delete() }
                runCatching { corruptFile.delete() }
            }
        }
    }

    /** 把坏文件挪到 `.corrupt`。失败无所谓，不影响主流程。 */
    private fun quarantine(file: File) {
        runCatching {
            if (corruptFile.exists()) corruptFile.delete()
            file.renameTo(corruptFile)
        }.onFailure { Log.w(TAG, "备份损坏成绩缓存失败", it) }
    }

    private companion object {
        const val TAG = "GradesCache"
        const val FILE_NAME = "grades_cache.json"
    }
}