package com.github.riley.coreplus.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 课表背景图片的内部存储副本。
 *
 * ## 为什么复制一份而不是存 Uri
 *
 * `GetContent` 返回的 Uri 授权是**临时的**：进程重启后就读不到了，
 * `takePersistableUriPermission` 又依赖来源支持。把内容复制到
 * `filesDir/background/schedule_background.img` 彻底规避这个问题，
 * 也与项目「结构化数据走内部存储文件、小键走 DataStore」的口径一致（技术设计文档 §3 / §7）。
 * DataStore 只存模式枚举（见 [SettingsDataStore.backgroundMode]），路径固定不需要存键。
 *
 * ## 为什么降采样
 *
 * 相册原图动辄四五千像素宽，而课表主体最多也就一块屏幕；按最长边 ≤[MAX_DIMENSION_PX]
 * 降采样后再落盘，解码内存与磁盘占用都可控，显示效果肉眼无差。
 *
 * ## 失败口径
 *
 * 与 `SettingsDataStore` 一致：失败只记 [Log.w] 并返回失败值（false / null），
 * 不向 UI 抛异常——背景图丢了课表照常能用，不该让它变成崩溃点。
 */
@Singleton
class BackgroundImageStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val backgroundDir: File get() = File(context.filesDir, DIR_NAME)
    private val imageFile: File get() = File(backgroundDir, FILE_NAME)

    /**
     * 把用户选中的图片导入内部存储。
     *
     * 流程：ContentResolver 读入 → 先落到临时源文件（流不可回退，两遍解码需要可重读的载体）
     * → `inJustDecodeBounds` 量尺寸算 `inSampleSize` → 二次解码 → 压缩写 `.tmp` → 原子 rename。
     * 先写 tmp 再 rename 保证任何时刻正式文件要么是旧图要么是完整新图，不会读到半张。
     *
     * @return 是否导入成功；打不开流、解不出图、写盘失败都返回 false
     */
    suspend fun import(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        backgroundDir.mkdirs()
        val sourceTmp = File(backgroundDir, SOURCE_TMP_NAME)
        try {
            // 先原样复制：GetContent 的流只保证能读一遍，两遍解码必须落在可重读的文件上
            val input = context.contentResolver.openInputStream(uri) ?: run {
                Log.w(TAG, "无法打开背景图片输入流：$uri")
                return@withContext false
            }
            input.use { stream -> sourceTmp.outputStream().use { stream.copyTo(it) } }

            // 用自己打开、自己关闭的流而不是 decodeFile：后者可能让解码器持有文件映射，
            // Windows 上会阻止后续删除临时文件；显式 close 保证句柄必定释放
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            sourceTmp.inputStream().use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                Log.w(TAG, "所选文件不是可解码的图片：$uri")
                return@withContext false
            }

            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
            }
            val bitmap = sourceTmp.inputStream().use { BitmapFactory.decodeStream(it, null, options) } ?: run {
                Log.w(TAG, "背景图片二次解码失败：$uri")
                return@withContext false
            }

            val tmp = File(backgroundDir, "$FILE_NAME.tmp")
            tmp.outputStream().use { out ->
                // 带透明通道的图用 PNG 保留透明度；普通照片用 JPEG 换更小的体积
                val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                bitmap.compress(format, JPEG_QUALITY, out)
            }
            bitmap.recycle()

            if (!tmp.renameTo(imageFile)) {
                Log.w(TAG, "背景图片临时文件改名失败")
                tmp.delete()
                return@withContext false
            }
            true
        } catch (e: IOException) {
            Log.w(TAG, "导入背景图片失败", e)
            false
        } catch (e: RuntimeException) {
            // 个别来源会在读取时收回授权（SecurityException）或抛其他运行时异常；
            // 背景图导入失败不该变成崩溃点，一律按失败处理，让用户换一张
            Log.w(TAG, "读取背景图片失败", e)
            false
        } finally {
            sourceTmp.delete()
        }
    }

    /**
     * 解码已保存的背景图片。
     *
     * 文件不存在或解码失败（损坏、被外部清掉）都返回 null，只记日志不抛：
     * 调用方（ViewModel）拿 null 时按「无图」渲染，课表主体不受影响。
     */
    suspend fun load(): ImageBitmap? = withContext(Dispatchers.IO) {
        if (!imageFile.exists()) return@withContext null
        val bitmap = imageFile.inputStream().use { BitmapFactory.decodeStream(it) }
        if (bitmap == null) {
            Log.w(TAG, "背景图片解码失败，按无图处理")
            null
        } else {
            bitmap.asImageBitmap()
        }
    }

    /** 是否已有保存的背景图片。仅查文件存在性，开销极小，可在任意线程调用。 */
    fun exists(): Boolean = imageFile.exists()

    /**
     * 计算 2 的幂采样率，使解码结果最长边不超过 [MAX_DIMENSION_PX]。
     *
     * `inSampleSize` 只支持 2 的幂（其余值会被向下取整到 2 的幂），
     * 因此用「按当前采样率算出的最长边仍超标就翻倍」的循环，而不是直接算比值。
     */
    private fun sampleSizeFor(width: Int, height: Int): Int {
        var sample = 1
        while (maxOf(width, height) / sample > MAX_DIMENSION_PX) {
            sample *= 2
        }
        return sample
    }

    private companion object {
        const val TAG = "BackgroundImageStore"
        const val DIR_NAME = "background"
        const val FILE_NAME = "schedule_background.img"

        /** 原样复制用户所选内容的临时文件名，两遍解码完成后即删除。 */
        const val SOURCE_TMP_NAME = "source.tmp"

        /** 解码后最长边上限：屏幕分辨率量级足够，再大只是浪费内存与磁盘。 */
        const val MAX_DIMENSION_PX = 2048

        /** JPEG 压缩质量：背景图会被纱罩压一层，90 已远超可感知差异。 */
        const val JPEG_QUALITY = 90
    }
}