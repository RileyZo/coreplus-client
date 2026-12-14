package com.github.riley.coreplus.data.local

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.github.riley.coreplus.domain.model.ScheduleBackground
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/**
 * [SettingsDataStore] 课表背景键的行为规格：默认值（纯色 / 浓度 0.6）、写后读往返、浓度越界裁剪。
 *
 * preferencesDataStore 委托是进程级单例；每个测试前须清掉委托缓存并用独立临时目录包装 Context。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class SettingsDataStoreTest {

    private lateinit var dataStore: SettingsDataStore

    @Before
    fun setUp() {
        resetDataStoreSingleton()
        val base = ApplicationProvider.getApplicationContext<Context>()
        val dir = Files.createTempDirectory("settings-datastore-test").toFile()
        // 委托经 applicationContext.filesDir 定位文件
        val isolated = object : ContextWrapper(base) {
            override fun getFilesDir(): File = dir
            override fun getApplicationContext(): Context = this
        }
        dataStore = SettingsDataStore(isolated)
    }

    /** 反射清掉顶层委托缓存的 DataStore 实例。 */
    private fun resetDataStoreSingleton() {
        // 委托属性的后备字段名带 `$delegate` 后缀（Kotlin 编译约定）
        val delegateField = Class.forName("com.github.riley.coreplus.data.local.SettingsDataStoreKt")
            .getDeclaredField("settingsDataStore\$delegate")
        delegateField.isAccessible = true
        val delegate = delegateField.get(null)
        val instanceField = delegate.javaClass.getDeclaredField("INSTANCE")
        instanceField.isAccessible = true
        instanceField.set(delegate, null)
    }

    @Test
    fun `background keys default to SOLID and 0_6`() = runTest {
        assertEquals(ScheduleBackground.SOLID, dataStore.backgroundMode.first())
        assertEquals(0.6f, dataStore.backgroundDensity.first(), 0f)
    }

    @Test
    fun `background mode write then read roundtrips`() = runTest {
        dataStore.setBackgroundMode(ScheduleBackground.IMAGE)
        assertEquals(ScheduleBackground.IMAGE, dataStore.backgroundMode.first())

        dataStore.setBackgroundMode(ScheduleBackground.SOLID)
        assertEquals(ScheduleBackground.SOLID, dataStore.backgroundMode.first())
    }

    @Test
    fun `background density write then read roundtrips`() = runTest {
        dataStore.setBackgroundDensity(0.3f)
        assertEquals(0.3f, dataStore.backgroundDensity.first(), 0f)
    }

    @Test
    fun `background density is clamped to legal range`() = runTest {
        dataStore.setBackgroundDensity(1.5f)
        assertEquals("超出上界应裁剪到 1", 1f, dataStore.backgroundDensity.first(), 0f)

        dataStore.setBackgroundDensity(-0.2f)
        assertEquals("低于下界应裁剪到 0", 0f, dataStore.backgroundDensity.first(), 0f)
    }
}