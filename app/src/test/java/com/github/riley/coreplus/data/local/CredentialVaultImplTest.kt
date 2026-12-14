package com.github.riley.coreplus.data.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.riley.coreplus.domain.repository.CredentialVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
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
import org.robolectric.annotation.Config
import java.io.File
import java.security.GeneralSecurityException
import java.security.UnrecoverableKeyException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * [CredentialVaultImpl] 契约（JSON 载荷 → AES/GCM → Base64 → 原子写 → 读回）：
 * - 保存后读回相等，磁盘上搜不到明文
 * - 篡改密文 → 读回 null 且文件被删
 * - 密钥暂时不可用（[UnrecoverableKeyException]）→ 读回 null 但保留文件
 * - 格式前缀不认识 / 非法 Base64 → 视同无凭据
 * - [CredentialVault.clear] 仅在确实删掉内容时返回 true
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class CredentialVaultImplTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
    }

    private lateinit var vault: CredentialVaultImpl
    private lateinit var file: File
    private lateinit var keyProvider: SoftwareKeyProvider

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        file = File(context.filesDir, "credential_vault.enc")
        keyProvider = SoftwareKeyProvider()
        vault = CredentialVaultImpl(context, json, Dispatchers.IO, keyProvider)
        deleteVault()
    }

    @After
    fun tearDown() {
        deleteVault()
    }

    private fun deleteVault() {
        file.delete()
        File(file.parentFile, "${file.name}.tmp").delete()
    }

    @Test
    fun `save then load should return the same student id and password`() = runTest {
        assertTrue(vault.save("20230001", "P@ssw0rd!"))

        val loaded = vault.load()

        assertNotNull(loaded)
        assertEquals("20230001", loaded!!.studentId)
        assertEquals("P@ssw0rd!", loaded.password)
    }

    @Test
    fun `stored file should contain no plaintext`() = runTest {
        vault.save("20230001", "P@ssw0rd!")

        val text = file.readText(Charsets.UTF_8)
        assertTrue("密文文件应带版本前缀", text.startsWith("v1:"))
        assertFalse("明文学号泄漏", text.contains("20230001"))
        assertFalse("明文密码泄漏", text.contains("P@ssw0rd"))
    }

    @Test
    fun `save should overwrite the previous credential`() = runTest {
        vault.save("20230001", "old-password")
        vault.save("20230002", "new-password")

        val loaded = vault.load()
        assertEquals("20230002", loaded?.studentId)
        assertEquals("new-password", loaded?.password)
    }

    @Test
    fun `tampered ciphertext should fail to load and be discarded`() = runTest {
        vault.save("20230001", "P@ssw0rd!")

        // 只改 IV 首字符：仍为合法 Base64，GCM 校验必失败
        val original = file.readText(Charsets.UTF_8)
        val tampered = original.replaceRange(3, 4, if (original[3] == 'A') "B" else "A")
        file.writeText(tampered)

        assertNull(vault.load())
        assertFalse("解不开的密文应当被删掉", file.exists())
    }

    @Test
    fun `temporarily unavailable key should keep the file`() = runTest {
        vault.save("20230001", "P@ssw0rd!")
        keyProvider.failWith = UnrecoverableKeyException("device locked")

        // 暂时不可用：读回 null 但保留文件。
        assertNull(vault.load())
        assertTrue(file.exists())

        keyProvider.failWith = null
        assertEquals("P@ssw0rd!", vault.load()?.password)
    }

    @Test
    fun `permanently broken key should load nothing`() = runTest {
        vault.save("20230001", "P@ssw0rd!")
        keyProvider.failWith = object : GeneralSecurityException("permanently invalidated") {}

        assertNull(vault.load())
    }

    @Test
    fun `unknown format prefix should be treated as no credential`() = runTest {
        file.writeText("v9:not-our-format")

        assertNull(vault.load())
        assertFalse(file.exists())
    }

    @Test
    fun `invalid base64 should be treated as no credential`() = runTest {
        file.writeText("v1:!!!!not base64!!!!")

        assertNull(vault.load())
        assertFalse(file.exists())
    }

    @Test
    fun `load and clear should report nothing stored when file is absent`() = runTest {
        assertNull(vault.load())
        assertFalse(vault.clear())
    }

    @Test
    fun `clear should delete content and report it only once`() = runTest {
        vault.save("20230001", "P@ssw0rd!")

        assertTrue("确实删掉了内容", vault.clear())
        assertFalse(file.exists())
        assertNull(vault.load())
        assertFalse("第二次已无内容可删", vault.clear())
    }

    /** JVM 侧软件密钥；[failWith] 非空时 aesKey() 抛出该异常。 */
    private class SoftwareKeyProvider : CredentialKeyProvider {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var failWith: Exception? = null

        override fun aesKey(): SecretKey {
            failWith?.let { throw it }
            return key
        }
    }
}