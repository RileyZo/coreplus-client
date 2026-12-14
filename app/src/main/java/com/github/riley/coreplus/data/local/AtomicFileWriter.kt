package com.github.riley.coreplus.data.local

import java.io.File
import java.io.FileOutputStream

/**
 * 原子文件写入工具：写入 `<name>.tmp` → `flush` → `fd.sync()` → `renameTo` 覆盖目标。
 *
 * 进程在任意时刻被终止，磁盘上留下的都是完整的旧文件或完整的新文件。
 *
 * **不加锁**：并发写入同一目标时调用方须自行用 `Mutex` 串行化。
 */
internal object AtomicFileWriter {

    private const val TMP_SUFFIX = ".tmp"

    /**
     * 原子地把 [content] 写入 [target]。
     *
     * @throws java.io.IOException 写入或重命名失败时抛出；失败时临时文件会被清理，目标文件保持原样
     */
    fun write(target: File, content: String) {
        val tmp = File(target.parentFile, target.name + TMP_SUFFIX)
        try {
            FileOutputStream(tmp).use { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
                output.flush()
                output.fd.sync()
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw e
        }

        if (!tmp.renameTo(target)) {
            runCatching { tmp.delete() }
            error("无法将 ${tmp.name} 重命名为 ${target.name}")
        }
    }
}
