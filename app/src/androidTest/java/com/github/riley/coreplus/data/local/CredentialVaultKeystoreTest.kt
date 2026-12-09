package com.github.riley.coreplus.data.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 在**真机 Keystore** 上跑一遍凭据保险库的完整回环。
 *
 * 单元测试（`CredentialVaultImplTest`）只能用软件密钥，因为 Robolectric 不实现 AndroidKeyStore。
 * 本测试补上单元测试覆盖不到的那一段，也是最容易出问题的一段：
 * - 密钥能否真的生成出来（`setUnlockedDeviceRequired(true)` 在个别厂商的 Keystore 上会直接抛异常）
 * - 加解密是否都能通过硬件密钥完成
 * - 磁盘上确实只有密文
 *
 * 这是唯一需要**连着设备**才能跑的本功能测试，因此挂在 androidTest 而不是 unitTest。
 */
@RunWith(AndroidJUnit4::class)
class CredentialVaultKeystoreTest {

    @Test
    fun saveLoadAndClearRoundTripThroughTheRealKeystore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = CredentialVaultImpl(
            context = context,
            json = Json {
                ignoreUnknownKeys = true
                coerceInputValues = true
                isLenient = true
                explicitNulls = false
                encodeDefaults = true
            },
            dispatcher = Dispatchers.IO,
            keyProvider = AndroidKeystoreKeyProvider(),
        )
        val file = File(context.filesDir, "credential_vault.enc")
        file.delete()

        try {
            assertTrue("Keystore 加密保存失败", vault.save("20230001", "keystore-round-trip"))
            assertTrue("密文文件应当落在 filesDir", file.exists())
            assertFalse("磁盘上不允许出现明文密码", file.readText(Charsets.UTF_8).contains("keystore-round-trip"))

            val loaded = vault.load()
            assertEquals("20230001", loaded?.studentId)
            assertEquals("keystore-round-trip", loaded?.password)

            assertTrue(vault.clear())
            assertNull(vault.load())
        } finally {
            file.delete()
        }
    }
}