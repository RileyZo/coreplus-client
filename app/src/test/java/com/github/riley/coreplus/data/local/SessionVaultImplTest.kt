package com.github.riley.coreplus.data.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.riley.coreplus.domain.model.FetchTarget
import com.github.riley.coreplus.domain.model.LoginSession
import com.github.riley.coreplus.domain.repository.SessionVault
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
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * [SessionVaultImpl] 的单元测试。
 *
 * 与 `CredentialVaultImplTest` 同构（同一套 [KeystoreFileCipher]），但被测的行为不同：
 * 凭据 vault 关心「密码有没有记全」，会话 vault 关心的是
 * **一份缺 token 的载荷必须被拒收**——空 token 存进会话管理器后，每次请求都会带着
 * `Bearer ` 出门，比「没有会话」难排查得多。
 *
 * Robolectric 同样不实现 AndroidKeyStore，因此注入软件密钥。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class SessionVaultImplTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
    }

    private lateinit var vault: SessionVault
    private lateinit var file: File
    private lateinit var keyProvider: SoftwareKeyProvider

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        file = File(context.filesDir, "session_vault.enc")
        keyProvider = SoftwareKeyProvider()
        vault = SessionVaultImpl(context, json, Dispatchers.IO, keyProvider)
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

    private fun session() = LoginSession(
        token = "b7d9f0",
        expiresAtMillis = 1_700_003_600_000L,
        studentId = "2099010101",
        name = "张三",
        scheduleCooldownEndsAtMillis = 1_700_000_042_000L,
        gradesCooldownEndsAtMillis = 0L,
    )

    @Test
    fun `save then load returns an identical session`() = runTest {
        vault.save(session())

        val loaded = vault.load()

        assertNotNull(loaded)
        assertEquals(session(), loaded)
        // 冷却截止时刻必须原样回来：确认窗口的倒计时全靠它，重启后不能变成「现在就能拉」
        assertEquals(
            42_000L,
            loaded!!.cooldownEndsAt(FetchTarget.SCHEDULE) - 1_700_000_000_000L,
        )
    }

    @Test
    fun `stored file contains no plaintext token or identity`() = runTest {
        vault.save(session())

        val text = file.readText(Charsets.UTF_8)
        assertTrue("密文文件应带版本前缀", text.startsWith("v1:"))
        assertFalse("token 泄漏", text.contains("b7d9f0"))
        assertFalse("学号泄漏", text.contains("2099010101"))
    }

    @Test
    fun `save overwrites the previous session`() = runTest {
        vault.save(session().copy(token = "old"))
        vault.save(session().copy(token = "new"))

        assertEquals("new", vault.load()?.token)
    }

    @Test
    fun `session without a token is rejected and discarded`() = runTest {
        // 手工构造一份「解得开但没 token」的载荷：模拟旧版本写入或文件被改写
        vault.save(session())
        val withoutToken = session().copy(token = "")
        val forged = forge(withoutToken)
        file.writeText(forged)

        assertNull("空 token 不能当成有效会话", vault.load())
        assertFalse("坏载荷应当被删掉", file.exists())
    }

    @Test
    fun `tampered ciphertext fails to load and is discarded`() = runTest {
        vault.save(session())

        val original = file.readText(Charsets.UTF_8)
        val tampered = original.replaceRange(3, 4, if (original[3] == 'A') "B" else "A")
        file.writeText(tampered)

        assertNull(vault.load())
        assertFalse(file.exists())
    }

    @Test
    fun `unparseable payload is discarded`() = runTest {
        vault.save(session())
        // 长度合法、Base64 合法、GCM 校验也能过（重新加密一段非 JSON 文本）
        file.writeText(forgePlaintext("plain text, not json"))

        assertNull(vault.load())
        assertFalse(file.exists())
    }

    @Test
    fun `temporarily unavailable key keeps the file`() = runTest {
        vault.save(session())
        keyProvider.failWith = UnrecoverableKeyException("device locked")

        assertNull(vault.load())
        assertTrue("锁屏是暂时状态，删掉等于扔掉还能用的会话", file.exists())

        keyProvider.failWith = null
        assertEquals("b7d9f0", vault.load()?.token)
    }

    @Test
    fun `permanently broken key loads nothing`() = runTest {
        vault.save(session())
        keyProvider.failWith = object : GeneralSecurityException("invalidated") {}

        assertNull(vault.load())
    }

    @Test
    fun `unknown format prefix is treated as no session`() = runTest {
        file.writeText("v9:not-our-format")

        assertNull(vault.load())
        assertFalse(file.exists())
    }

    @Test
    fun `missing file loads nothing and clearing is quiet`() = runTest {
        assertNull(vault.load())

        vault.clear()

        assertFalse(file.exists())
    }

    @Test
    fun `clear removes the stored session`() = runTest {
        vault.save(session())

        vault.clear()

        assertFalse(file.exists())
        assertNull(vault.load())
    }

    /**
     * 用同一把密钥把任意明文写成 vault 能读的文件格式。
     *
     * 这是为了测「解密成功但内容不对」这条分支——它无法通过公开 API 造出来
     * （`save` 永远写合法数据），只能模拟磁盘上的历史数据或被改过的文件。
     */
    private fun forge(session: LoginSession): String =
        forgePlaintext(json.encodeToString(LoginSession.serializer(), session))

    private fun forgePlaintext(plaintext: String): String = forgePlaintext(plaintext.toByteArray())

    private fun forgePlaintext(plaintext: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.aesKey())
        return "v1:" + Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(plaintext))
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