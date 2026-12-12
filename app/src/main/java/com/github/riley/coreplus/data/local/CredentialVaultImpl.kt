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
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 为 [CredentialVaultImpl] 与 [SessionVaultImpl] 提供 AES 密钥。
 *
 * 抽成接口只为可测性：生产环境用 [AndroidKeystoreKeyProvider]（密钥由硬件持有、不可导出），
 * 单元测试注入一把软件 [SecretKey]，让「加密 → 落盘 → 读回 → 解密」的完整回环能在 JVM 上跑，
 * 不必依赖 Robolectric 并不实现的 AndroidKeyStore。
 *
 * 两个 vault **共用同一把密钥**：它们落在不同文件、各自独立随机 IV，
 * 共用不会让任一份数据的暴露面变大，反而省掉一个 Keystore 别名。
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
 *   这意味着即使拿到密文文件也无法离线破解。
 * - **`setUnlockedDeviceRequired(true)`**：设备锁屏未解锁时取密钥会抛
 *   [UnrecoverableKeyException]，挡住「关机取镜像 / 未解锁状态下提取数据」这一类攻击。
 * - **不设用户认证**（无生物识别/PIN 二次确认）：否则每次自动填充、每次恢复会话都要弹一次验证，
 *   与「打开就填好 / 打开就能拉」的体验目标冲突。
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
 * [CredentialVault] 的实现：「记住账号和密码」的 Keystore 加密存储。
 *
 * 加密、落盘格式、原子写、坏数据遗忘这些通用部分都在 [KeystoreFileCipher] 里（那里有完整说明），
 * 本类只负责 `Payload` 的序列化与「内容为空视同坏数据」这一条业务判断。
 *
 * ## 为什么不引入 `androidx.security:security-crypto`
 *
 * 那个库（`EncryptedSharedPreferences`）已被官方标记为 deprecated、不再推荐新项目使用，
 * 而它做的事在这里只是一层 AES/GCM 封装。项目 minSdk 29，直接用 Keystore 加百来行代码即可，
 * 少一个已停止维护的依赖。
 *
 * ## 载荷形状
 *
 * 整个对象序列化后再加密，因此字段名本身也算一点点泄密面——所以取得短
 * （`id` / `pw`，而不是 `studentId` / `password`）。
 */
@Singleton
class CredentialVaultImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationJson private val json: Json,
    @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    private val keyProvider: CredentialKeyProvider,
) : CredentialVault {

    @Serializable
    internal data class Payload(val id: String, val pw: String)

    private val cipher = KeystoreFileCipher(
        file = File(context.filesDir, FILE_NAME),
        keyProvider = keyProvider,
        dispatcher = dispatcher,
        subject = "凭据",
    )

    override suspend fun save(studentId: String, password: String): Boolean = cipher.write(
        json.encodeToString(Payload.serializer(), Payload(studentId, password))
            .toByteArray(Charsets.UTF_8),
    )

    override suspend fun load(): RememberedLogin? {
        // cipher.read() 内部已经决定「删掉」还是「保留」密文，这里只处理解得开但内容不对的情况
        val plaintext = cipher.read() ?: return null

        val payload = runCatching {
            json.decodeFromString(Payload.serializer(), String(plaintext, Charsets.UTF_8))
        }.getOrNull()

        if (payload == null) {
            discard("凭据载荷无法解析")
            return null
        }
        if (payload.id.isBlank() || payload.pw.isBlank()) {
            discard("凭据内容为空")
            return null
        }
        return RememberedLogin(payload.id, payload.pw)
    }

    override suspend fun clear(): Boolean = cipher.clear()

    /**
     * 放弃一份解得开但没用的凭据。
     *
     * [KeystoreFileCipher.clear] 的返回值在这里没有意义（我们并不想区分「本来就没有」），
     * 删除失败也只记日志——下一次读还是会走同样的降级。
     */
    private suspend fun discard(reason: String) {
        Log.w(TAG, "$reason，已清除本机凭据")
        cipher.clear()
    }

    private companion object {
        const val TAG = "CredentialVault"
        const val FILE_NAME = "credential_vault.enc"
    }
}