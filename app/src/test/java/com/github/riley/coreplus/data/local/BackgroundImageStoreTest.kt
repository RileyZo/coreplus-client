package com.github.riley.coreplus.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * [BackgroundImageStore] 行为规格：
 * - 导入 → 读取往返：尺寸一致、不残留临时文件
 * - 超大图按最长边 ≤2048px 降采样
 * - 损坏 / 缺失文件 load 返回 null，不抛异常
 * - 打不开的 Uri 或非图片内容 import 返回 false 且不落盘
 * - 重复导入覆盖旧图
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
// 须用 NATIVE 图形栈：LEGACY 影子对不可解码数据会返回伪造 Bitmap。
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackgroundImageStoreTest {

    private lateinit var context: Context
    private lateinit var store: BackgroundImageStore
    private lateinit var backgroundDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = BackgroundImageStore(context)
        backgroundDir = File(context.filesDir, "background")
        cleanFiles()
    }

    @After
    fun tearDown() = cleanFiles()

    private fun cleanFiles() {
        backgroundDir.listFiles()?.forEach { it.delete() }
    }

    /** 生成一张纯色 PNG 的字节流。 */
    private fun pngBytes(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.RED)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    /** 把字节流注册到 ShadowContentResolver，供 [store] 经 Uri 打开。 */
    private fun registerUri(bytes: ByteArray): Uri {
        val uri = Uri.parse("content://test/background.png")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        return uri
    }

    @Test
    fun `import then load roundtrips dimensions`() = runTest {
        val uri = registerUri(pngBytes(120, 80))

        assertTrue("导入应当成功", store.import(uri))
        assertTrue(store.exists())

        val loaded = store.load()
        assertNotNull("导入成功后必须能读回", loaded)
        assertEquals(120, loaded!!.width)
        assertEquals(80, loaded.height)
    }

    @Test
    fun `import does not leave tmp files behind`() = runTest {
        store.import(registerUri(pngBytes(64, 64)))

        assertEquals(listOf("schedule_background.img"), backgroundDir.listFiles()?.map { it.name })
    }

    @Test
    fun `oversized image is downsampled to at most 2048px`() = runTest {
        val uri = registerUri(pngBytes(4096, 2048))

        assertTrue(store.import(uri))

        val loaded = store.load()
        assertNotNull(loaded)
        assertTrue("最长边必须 ≤2048，实际 ${loaded!!.width}x${loaded.height}", maxOf(loaded.width, loaded.height) <= 2048)
    }

    @Test
    fun `load returns null when file is missing`() = runTest {
        assertFalse(store.exists())
        assertNull(store.load())
    }

    @Test
    fun `load returns null for corrupted file without throwing`() = runTest {
        backgroundDir.mkdirs()
        File(backgroundDir, "schedule_background.img").writeBytes(byteArrayOf(1, 2, 3, 4, 5))

        assertTrue("文件在，exists 只看存在性", store.exists())
        assertNull("解码失败按无图处理，不抛异常", store.load())
    }

    @Test
    fun `import returns false when uri cannot be opened`() = runTest {
        assertFalse(store.import(Uri.parse("content://test/missing.png")))
        assertFalse(store.exists())
    }

    @Test
    fun `import returns false for non-image content`() = runTest {
        val uri = registerUri("这不是图片".toByteArray())

        assertFalse(store.import(uri))
        assertFalse("解不出图就不该落盘", store.exists())
    }

    @Test
    fun `second import overwrites the first image`() = runTest {
        assertTrue(store.import(registerUri(pngBytes(100, 50))))
        assertTrue(store.import(registerUri(pngBytes(200, 100))))

        val loaded = store.load()
        assertNotNull(loaded)
        assertEquals(200, loaded!!.width)
        assertEquals(100, loaded.height)
    }
}