package com.github.riley.coreplus.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.github.riley.coreplus.di.ApplicationJson
import com.github.riley.coreplus.di.DefaultDispatcher
import com.github.riley.coreplus.domain.repository.CredentialVault
import com.github.riley.coreplus.domain.repository.RememberedLogin
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 为 [CredentialVaultImpl] 提供 AES 密钥。
 *
 * 抽成接口只为可测性：生产环境用 [AndroidKeystoreKeyProvider]（密钥由硬件持有、不可导出），
 * 单元测试注入一把软件 [SecretKey]，让「加密 → 落盘 → 读回 → 解密」的完整回环能在 JVM 上跑，
 * 不必依赖 Robolectric 并不实现的 AndroidKeyStore。
 */
interface CredentialKeyProvider {

    /**
     * 返回可用的 AES 密钥，必要时生成。
     *
     * @throws UnrecoverableKeyException 密钥存在但当前不可用（例如设备处于锁屏状态）。
     *   调用方据此区分「暂时拿不到密钥」与「密钥已永久失效」
     * @throws GeneralSecurityException Keystore 本身异常
     */
    @Throws(GeneralSecurityException::class)
    fun aesKey(): SecretKey
}

/**
 * Android Keystore 实现。
 *
 * 密钥属性决定了本功能的安全边界：
 * - **不可导出**：AndroidKeyStore 生成的对称密钥没有导出接口，密钥只存在于 TEE/StrongBox 内。
 *   这意味着即使拿到 `credential_vault.enc` 也无法离线破解。
 * - **`setUnlockedDeviceRequired(true)`**：设备锁屏未解锁时取密钥会抛
 *   [UnrecoverableKeyException]，挡住「关机取镜像 / 未解锁状态下提取数据」这一类攻击。
 * - **不设用户认证**（无生物识别/PIN 二次确认）：否则每次自动填充都要弹一次验证，
 *   与「打开登录框就填好」的体验目标冲突。
 * - **GCM + 强制随机 IV**：`setRandomizedEncryptionRequired(true)` 让 Keystore 拒绝
 *   调用方传入的可疑 IV，配合每次保存新生成随机 IV，不存在 IV 复用。
 */
@Singleton
class AndroidKeystoreKeyProvider @Inject constructor() : CredentialKeyProvider {

    override fun aesKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return generate()
    }

    /** AndroidKeyStore 的 KeyGenerator 会把生成出来的密钥直接落在 spec 指定的别名上，不需要 `setEntry`。 */
    private fun generate(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setUnlockedDeviceRequired(true)
            .build()

        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "coreplus_credentials"
    }
}

/**
 * [CredentialVault] 的实现：Android Keystore AES-256/GCM + 应用内部存储的单个密文文件。
 *
 * ## 为什么不引入 `androidx.security:security-crypto`
 *
 * 那个库（`EncryptedSharedPreferences`）已被官方标记为 deprecated、不再推荐新项目使用，
 * 而它做的事在这里只是一层 AES/GCM 封装。项目 minSdk 29，直接用 Keystore 加百来行代码即可，
 * 少一个已停止维护的依赖。
 *
 * ## 落盘格式
 *
 * 文本一行：`v1:Base64(iv ‖ ciphertext‖tag)`。
 * - 版本前缀让将来的格式变更可以识别并丢弃旧数据，而不是解出一堆乱码；
 * - GCM 的认证标签随密文一起存放，文件被改动过就会解密失败（见 [load] 的「遗忘」策略）；
 * - 写入复用 [AtomicFileWriter]（tmp → fsync → rename），掉电不会留下半份文件。
 *
 * ## 遗忘策略
 *
 * 解不开的密文对应用而言等于没有，因此：
 * - 密钥**永久失效**（`KeyPermanentlyInvalidatedException`）、认证标签不匹配、
 *   前缀不认识、载荷不是合法 JSON → 删掉文件，下次不再徒劳尝试；
 * - 密钥**暂时不可用**（[UnrecoverableKeyException]，典型原因是设备刚重启还没解锁）→ 保留文件，
 *   本次返回 null。误删一份解锁后仍可解的凭据是更糟的结果。
 *
 * 任何失败都不抛给调用方：记住密码是锦上添花，不能成为崩溃或登录被卡住的原因。
 *
 * ## 线程
 *
 * [mutex] 串行化三个操作——[AtomicFileWriter] 刻意不加锁，并发写会互相覆盖同一个 `.tmp` 文件。
 * 加解密是 CPU 活，连同文件 IO 一起放到 [dispatcher]。
 */
@Singleton
class CredentialVaultImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationJson private val json: Json,
    @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    private val keyProvider: CredentialKeyProvider,
) : CredentialVault {

    /** 磁盘上的载荷形状。整个对象序列化后再加密，因此字段名本身也算一点点泄密面——所以取得短。 */
    @Serializable
    internal data class Payload(val id: String, val pw: String)

    private val mutex = Mutex()

    private val vaultFile: File get() = File(context.filesDir, FILE_NAME)

    override suspend fun save(studentId: String, password: String): Boolean =
        withContext(dispatcher) {
            mutex.withLock {
                try {
                    val plaintext = json.encodeToString(
                        Payload.serializer(),
                        Payload(studentId, password),
                    ).toByteArray(Charsets.UTF_8)

                    val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                        init(Cipher.ENCRYPT_MODE, keyProvider.aesKey())
                    }
                    // IV 由 Keystore 随机生成，直接从 cipher 取回，与密文一起存
                    val body = cipher.iv + cipher.doFinal(plaintext)
                    AtomicFileWriter.write(vaultFile, "$FORMAT_PREFIX${encoder.encodeToString(body)}")
                    true
                } catch (e: Exception) {
                    // 只记录异常类型与原因：这里经手的都是凭据，日志里不能出现别的
                    Log.w(TAG, "保存凭据失败: ${e.javaClass.simpleName}")
                    false
                }
            }
        }

    override suspend fun load(): RememberedLogin? = withContext(dispatcher) {
        mutex.withLock {
            val file = vaultFile
            if (!file.exists() || (file.length() == 0L)) return@withContext null

            val text = try {
                file.readText(Charsets.UTF_8)
            } catch (e: IOException) {
                Log.w(TAG, "读取凭据文件失败", e)
                return@withContext null
            }

            // decrypt 内部已经决定「删掉」还是「保留」，这里只负责静默降级
            val decoded = decrypt(text) ?: return@withContext null

            try {
                val payload = json.decodeFromString(Payload.serializer(), String(decoded, Charsets.UTF_8))
                if (payload.id.isBlank() || payload.pw.isBlank()) {
                    discard(file, "凭据内容为空")
                    null
                } else {
                    RememberedLogin(payload.id, payload.pw)
                }
            } catch (e: Exception) {
                discard(file, "凭据载荷无法解析")
                null
            }
        }
    }

    override suspend fun clear(): Boolean = withContext(dispatcher) {
        mutex.withLock {
            val file = vaultFile
            if (!file.exists()) return@withContext false
            // 顺带清掉可能残留的临时文件，别让上一半的凭据留在磁盘上
            runCatching { File(file.parentFile, file.name + ".tmp").delete() }
            if (file.delete()) {
                true
            } else {
                Log.w(TAG, "删除凭据文件失败")
                false
            }
        }
    }

    /**
     * 解密整行文本。返回 null 表示「本次当作没有凭据」，并且可能已经删掉文件。
     */
    private fun decrypt(text: String): ByteArray? {
        val trimmed = text.trim()
        // 前缀不认识：格式换代会让旧文件永远解不开，留着只会反复失败
        if (!trimmed.startsWith(FORMAT_PREFIX)) {
            discard(vaultFile, "凭据文件格式未知")
            return null
        }

        val raw = try {
            decoder.decode(trimmed.substring(FORMAT_PREFIX.length))
        } catch (e: IllegalArgumentException) {
            discard(vaultFile, "凭据文件不是合法 Base64")
            return null
        }
        if (raw.size <= IV_LENGTH) {
            discard(vaultFile, "凭据文件长度异常")
            return null
        }

        val key = try {
            keyProvider.aesKey()
        } catch (e: UnrecoverableKeyException) {
            // 密钥存在但当前不可用（设备锁屏等）：这是暂时状态，**不能删**
            Log.w(TAG, "凭据密钥当前不可用，本次不填充", e)
            return null
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "获取凭据密钥失败，本次不填充: ${e.javaClass.simpleName}")
            return null
        }

        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(TAG_BITS, raw.copyOfRange(0, IV_LENGTH)),
            )
            cipher.doFinal(raw, IV_LENGTH, raw.size - IV_LENGTH)
        } catch (e: GeneralSecurityException) {
            // 到这里只剩两类：认证标签不匹配（文件被改过）与密钥已永久失效。
            // 两者都意味着这份密文再也解不出来，删掉。
            discard(vaultFile, "凭据解密失败(${e.javaClass.simpleName})")
            null
        }
    }

    /** 放弃一份永远解不开的凭据。删除失败也只记日志——下一次 load 还是会走同样的降级。 */
    private fun discard(file: File, reason: String) {
        Log.w(TAG, "$reason，已清除本机凭据")
        runCatching { file.delete() }
    }

    private companion object {
        const val TAG = "CredentialVault"
        const val FILE_NAME = "credential_vault.enc"
        const val FORMAT_PREFIX = "v1:"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_BITS = 128
        val encoder: Base64.Encoder = Base64.getEncoder()
        val decoder: Base64.Decoder = Base64.getDecoder()
    }
}