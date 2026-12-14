package com.github.riley.coreplus.data.local

import android.util.Log
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.UnrecoverableKeyException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 「一个 Keystore 加密的本地文件」的通用实现。
 *
 * ## 落盘格式
 *
 * 文本一行：`v1:Base64(iv ‖ ciphertext ‖ tag)`，GCM 认证标签随密文一起存放，
 * 文件被改动过就会解密失败；写入复用 [AtomicFileWriter]。
 *
 * ## 遗忘策略
 *
 * - 密钥**永久失效**（`KeyPermanentlyInvalidatedException`）、认证标签不匹配、前缀不认识、
 *   长度异常、Base64 非法 → 删除文件；
 * - 密钥**暂时不可用**（[UnrecoverableKeyException]）→ 保留文件，本次返回 null。
 *
 * 任何失败都不抛给调用方。
 *
 * ## 线程
 *
 * [mutex] 串行化三个公开方法；加解密与文件 IO 在 [dispatcher] 上执行。
 *
 * @param keyProvider 提供 AES 密钥，必要时生成
 * @param dispatcher 执行加解密与文件 IO 的协程调度器
 * @param subject 日志里对被存储内容的称呼（「凭据」/「会话」），不影响行为
 */
internal class KeystoreFileCipher(
    private val file: File,
    private val keyProvider: CredentialKeyProvider,
    private val dispatcher: CoroutineDispatcher,
    private val subject: String,
) {

    private val mutex = Mutex()

    /**
     * 覆盖式写入明文。
     *
     * @return 是否写入成功；失败只记日志，不抛异常
     */
    suspend fun write(plaintext: ByteArray): Boolean = withContext(dispatcher) {
        mutex.withLock {
            try {
                val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                    init(Cipher.ENCRYPT_MODE, keyProvider.aesKey())
                }
                val body = cipher.iv + cipher.doFinal(plaintext)
                AtomicFileWriter.write(file, "$FORMAT_PREFIX${encoder.encodeToString(body)}")
                true
            } catch (e: Exception) {
                Log.w(TAG, "保存${subject}失败: ${e.javaClass.simpleName}")
                false
            }
        }
    }

    /**
     * 读取并解密。
     *
     * @return 明文；文件不存在、密钥当前不可用、数据损坏或读取失败时返回 null，
     *   「永远解不开」的那几类同时删除文件
     */
    suspend fun read(): ByteArray? = withContext(dispatcher) {
        mutex.withLock {
            if (!file.exists() || (file.length() == 0L)) return@withContext null

            val text = try {
                file.readText(Charsets.UTF_8)
            } catch (e: IOException) {
                Log.w(TAG, "读取${subject}文件失败", e)
                return@withContext null
            }

            decrypt(text)
        }
    }

    /**
     * 删除文件，含可能残留的 `.tmp`。
     *
     * @return 确实删除内容时为 true；原本无内容为 false
     */
    suspend fun clear(): Boolean = withContext(dispatcher) {
        mutex.withLock {
            if (!file.exists()) return@withContext false
            runCatching { File(file.parentFile, file.name + TMP_SUFFIX).delete() }
            if (file.delete()) {
                true
            } else {
                Log.w(TAG, "删除${subject}文件失败")
                false
            }
        }
    }

    /**
     * 解密整行文本。返回 null 表示本次按「没有内容」处理，且可能已删除文件；
     * 调用方须先确认文件存在。
     */
    private fun decrypt(text: String): ByteArray? {
        val trimmed = text.trim()
        if (!trimmed.startsWith(FORMAT_PREFIX)) {
            discard("${subject}文件格式未知")
            return null
        }

        val raw = try {
            decoder.decode(trimmed.substring(FORMAT_PREFIX.length))
        } catch (_: IllegalArgumentException) {
            discard("${subject}文件不是合法 Base64")
            return null
        }
        if (raw.size <= IV_LENGTH) {
            discard("${subject}文件长度异常")
            return null
        }

        val key = try {
            keyProvider.aesKey()
        } catch (e: UnrecoverableKeyException) {
            // 密钥暂时不可用：保留文件
            Log.w(TAG, "${subject}密钥当前不可用，本次按没有内容处理", e)
            return null
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "获取${subject}密钥失败，本次按没有内容处理: ${e.javaClass.simpleName}")
            return null
        }

        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(GCM_TAG_BITS, raw.copyOfRange(0, IV_LENGTH)),
            )
            cipher.doFinal(raw, IV_LENGTH, raw.size - IV_LENGTH)
        } catch (e: GeneralSecurityException) {
            discard("${subject}解密失败(${e.javaClass.simpleName})")
            null
        }
    }

    /** 删除解不开的密文文件；删除失败只记日志。 */
    private fun discard(reason: String) {
        Log.w(TAG, "$reason，已清除本机$subject")
        runCatching { file.delete() }
    }

    private companion object {
        const val TAG = "KeystoreFileCipher"
        const val TMP_SUFFIX = ".tmp"
        const val FORMAT_PREFIX = "v1:"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val GCM_TAG_BITS = 128
        val encoder: Base64.Encoder = Base64.getEncoder()
        val decoder: Base64.Decoder = Base64.getDecoder()
    }
}