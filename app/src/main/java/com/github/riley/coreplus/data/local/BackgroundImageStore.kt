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
 * 课表背景图片的内部存储副本，路径固定：`filesDir/background/schedule_background.img`。
 *
 * DataStore 只存背景模式枚举（见 [SettingsDataStore.backgroundMode]）；
 * 导入时按最长边 ≤[MAX_DIMENSION_PX] 降采样后落盘。
 *
 * 失败只记日志并返回 false / null，不向调用方抛异常。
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
     * 流程：ContentResolver 读入临时源文件 → `inJustDecodeBounds` 量尺寸算 `inSampleSize`
     * → 二次解码 → 压缩写 `.tmp` → `renameTo` 覆盖正式文件（不会留下半张图）。
     *
     * @return 是否导入成功；打不开流、解不出图、写盘失败都返回 false
     */
    suspend fun import(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        backgroundDir.mkdirs()
        val sourceTmp = File(backgroundDir, SOURCE_TMP_NAME)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: run {
                Log.w(TAG, "无法打开背景图片输入流：$uri")
                return@withContext false
            }
            input.use { stream -> sourceTmp.outputStream().use { stream.copyTo(it) } }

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
                // 落盘格式：含透明通道用 PNG，其余用 JPEG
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
            Log.w(TAG, "读取背景图片失败", e)
            false
        } finally {
            sourceTmp.delete()
        }
    }

    /**
     * 解码已保存的背景图片。
     *
     * @return 图片；文件不存在或解码失败时返回 null，只记日志不抛异常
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

    /** 是否已有保存的背景图片（仅检查文件存在性，可在任意线程调用）。 */
    fun exists(): Boolean = imageFile.exists()

    /** 计算 2 的幂采样率，使解码结果最长边不超过 [MAX_DIMENSION_PX]。 */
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

        /** 解码后最长边上限（像素）。 */
        const val MAX_DIMENSION_PX = 2048

        /** JPEG 压缩质量（0~100）。 */
        const val JPEG_QUALITY = 90
    }
}