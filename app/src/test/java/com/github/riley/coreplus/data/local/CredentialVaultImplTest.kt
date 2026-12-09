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
 * [CredentialVaultImpl] 的单元测试。
 *
 * Robolectric **不实现 AndroidKeyStore**，因此这里注入 [SoftwareKeyProvider]（普通 JCE 密钥）。
 * 被测逻辑是「JSON 载荷 → AES/GCM → Base64 → 原子写 → 反向读回」这条完整链路，
 * 与密钥究竟来自哪里无关；密钥来源的正确性（不可导出、锁屏不可用）属于
 * [AndroidKeystoreKeyProvider]，只能在真机上验证。
 *
 * 覆盖：
 * - 保存后读回相等，且磁盘上搜不到明文
 * - 篡改密文 → 读回 null **且文件被删**（GCM 认证标签挡住改动）
 * - 密钥暂时不可用（[UnrecoverableKeyException]）→ 读回 null 但**保留文件**
 * - 格式前缀不认识 / 非法 Base64 → 遗忘
 * - [CredentialVault.clear] 的 true/false 语义（UI 用它区分「已清除」与「本来就没存」）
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

        // 只改 IV 的首字符：仍是合法 Base64，但 GCM 认证标签必然对不上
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

        // 锁屏导致取不到密钥是暂时状态，删文件等于把用户还能用的凭据扔了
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

    /** 软件密钥提供者：让加解密回环能在 JVM 上跑；[failWith] 用来模拟 Keystore 的各种失效。 */
    private class SoftwareKeyProvider : CredentialKeyProvider {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var failWith: Exception? = null

        override fun aesKey(): SecretKey {
            failWith?.let { throw it }
            return key
        }
    }
}