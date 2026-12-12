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
 * 项目里有两份同样的需求：
 * - [CredentialVaultImpl] 存学号与密码（`credential_vault.enc`）
 * - [SessionVaultImpl] 存后端会话（`session_vault.enc`）
 *
 * 两者的**载荷形状不同**（一个是凭据、一个是会话），但加密、落盘、格式识别、
 * 坏数据遗忘、原子写、并发串行化这些完全一样。抽出来之后新增加密存储只要写一个
 * 序列化/反序列化，不必再复制一遍密码学与降级逻辑——这类代码复制两份的最大风险
 * 不是啰嗦，而是将来只修了一处（例如忘了给新文件也加 `setUnlockedDeviceRequired`）。
 *
 * ## 落盘格式
 *
 * 文本一行：`v1:Base64(iv ‖ ciphertext ‖ tag)`。
 * - 版本前缀让将来的格式变更可以识别并丢弃旧数据，而不是解出一堆乱码；
 * - GCM 的认证标签随密文一起存放，文件被改动过就会解密失败（见 [read] 的「遗忘」策略）；
 * - 写入复用 [AtomicFileWriter]（tmp → fsync → rename），掉电不会留下半份文件。
 *
 * ## 遗忘策略
 *
 * 解不开的密文对应用而言等于没有，因此：
 * - 密钥**永久失效**（`KeyPermanentlyInvalidatedException`）、认证标签不匹配、
 *   前缀不认识、长度异常、Base64 非法 → 删掉文件，下次不再徒劳尝试；
 * - 密钥**暂时不可用**（[UnrecoverableKeyException]，典型原因是设备刚重启还没解锁）→ 保留文件，
 *   本次返回 null。误删一份解锁后仍可解的数据是更糟的结果。
 *
 * 任何失败都不抛给调用方：加密存储是锦上添花，不能成为崩溃或流程被卡住的原因。
 *
 * ## 线程
 *
 * [mutex] 串行化三个公开方法——[AtomicFileWriter] 刻意不加锁，并发写会互相覆盖同一个
 * `.tmp` 文件。加解密是 CPU 活，连同文件 IO 一起放到 [dispatcher]。
 *
 * @param file 目标文件，两个 vault 各自一个，互不干扰
 * @param keyProvider 提供 AES 密钥；生产环境是 Android Keystore（密钥不可导出）
 * @param dispatcher 执行加解密与文件 IO 的协程调度器
 * @param subject 日志里对被存储内容的称呼（「凭据」/「会话」），只影响文案不影响行为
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
     * @return 是否写入成功。失败时调用方应当告知用户「没有保存」，而不是静默假装成功
     */
    suspend fun write(plaintext: ByteArray): Boolean = withContext(dispatcher) {
        mutex.withLock {
            try {
                val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                    init(Cipher.ENCRYPT_MODE, keyProvider.aesKey())
                }
                // IV 由 Keystore 随机生成，直接从 cipher 取回，与密文一起存
                val body = cipher.iv + cipher.doFinal(plaintext)
                AtomicFileWriter.write(file, "$FORMAT_PREFIX${encoder.encodeToString(body)}")
                true
            } catch (e: Exception) {
                // 只记录异常类型：这里经手的都是敏感数据，日志里不能出现别的
                Log.w(TAG, "保存${subject}失败: ${e.javaClass.simpleName}")
                false
            }
        }
    }

    /**
     * 读取并解密。
     *
     * @return 明文；文件不存在、密钥当前不可用、数据损坏或读取失败时返回 null。
     *   其中「永远解不开」的那几类会顺手删掉文件（见类文档的遗忘策略）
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
     * 删除文件。
     *
     * @return **确实删掉了内容**时返回 true；本来就没有内容时返回 false。
     *   UI 用它决定提示文案——空操作也报「已清除」会让用户以为之前存过东西
     */
    suspend fun clear(): Boolean = withContext(dispatcher) {
        mutex.withLock {
            if (!file.exists()) return@withContext false
            // 顺带清掉可能残留的临时文件，别让上一半的数据留在磁盘上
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
     * 解密整行文本。返回 null 表示「本次当作没有内容」，并且可能已经删掉文件。
     *
     * 文件本身是否存在不在此判断——那是调用方的前置条件，此处的每个 null 分支都对应
     * 一种「内容不可信」的具体原因。
     */
    private fun decrypt(text: String): ByteArray? {
        val trimmed = text.trim()
        // 前缀不认识：格式换代会让旧文件永远解不开，留着只会反复失败
        if (!trimmed.startsWith(FORMAT_PREFIX)) {
            discard("${subject}文件格式未知")
            return null
        }

        val raw = try {
            decoder.decode(trimmed.substring(FORMAT_PREFIX.length))
        } catch (e: IllegalArgumentException) {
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
            // 密钥存在但当前不可用（设备锁屏等）：这是暂时状态，**不能删**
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
            // 到这里只剩两类：认证标签不匹配（文件被改过）与密钥已永久失效。
            // 两者都意味着这份密文再也解不出来，删掉。
            discard("${subject}解密失败(${e.javaClass.simpleName})")
            null
        }
    }

    /** 放弃一份永远解不开的密文。删除失败也只记日志——下一次读还是会走同样的降级。 */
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