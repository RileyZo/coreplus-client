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
 * 为 [CredentialVaultImpl] 与 [SessionVaultImpl] 提供 AES 密钥，两者共用同一把。
 *
 * 生产环境实现为 [AndroidKeystoreKeyProvider]。
 */
interface CredentialKeyProvider {

    /**
     * 返回可用的 AES 密钥，必要时生成。
     *
     * @throws UnrecoverableKeyException 密钥存在但当前不可用（例如设备处于锁屏状态）
     * @throws GeneralSecurityException Keystore 本身异常
     */
    @Throws(GeneralSecurityException::class)
    fun aesKey(): SecretKey
}

/**
 * Android Keystore 实现：密钥不可导出，设备未解锁时取密钥抛 [UnrecoverableKeyException]，
 * 不要求用户认证二次确认，IV 由 Keystore 随机生成。
 */
@Singleton
class AndroidKeystoreKeyProvider @Inject constructor() : CredentialKeyProvider {

    override fun aesKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return generate()
    }

    /** 生成的密钥直接落在 spec 指定的别名上。 */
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
 * 加密、落盘格式、原子写、坏数据遗忘见 [KeystoreFileCipher]；本类只负责 [Payload] 的序列化，
 * 并把学号或密码空白的内容视同坏数据清除。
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

    /** 删除解得开但不可用的凭据；忽略 [KeystoreFileCipher.clear] 的返回值，失败只记日志。 */
    private suspend fun discard(reason: String) {
        Log.w(TAG, "$reason，已清除本机凭据")
        cipher.clear()
    }

    private companion object {
        const val TAG = "CredentialVault"
        const val FILE_NAME = "credential_vault.enc"
    }
}