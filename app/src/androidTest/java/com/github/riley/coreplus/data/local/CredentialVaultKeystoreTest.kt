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

/** 必须真机运行；Robolectric 不实现 AndroidKeyStore。 */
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