package com.github.riley.coreplus.data.local

import android.content.Context
import android.util.Log
import com.github.riley.coreplus.di.ApplicationJson
import com.github.riley.coreplus.di.DefaultDispatcher
import com.github.riley.coreplus.domain.model.LoginSession
import com.github.riley.coreplus.domain.repository.SessionVault
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.serialization.json.Json

/**
 * [SessionVault] 的实现：与 [CredentialVaultImpl] 同一套加密设施，不同的文件。
 *
 * 加解密、格式识别、原子写、坏数据遗忘全部由 [KeystoreFileCipher] 负责，
 * 本类只多做一件事：**拒收没有 token 的载荷**。
 *
 * 之所以需要这道检查——`LoginSession.token` 在序列化契约里是非空字符串，
 * 但 `coerceInputValues` 会把磁盘上（或旧版本写入的）`"token": null` 变成空串而不是报错。
 * 空 token 存进会话管理器后每次请求都会带着 `Bearer ` 出门，比「没有会话」更难排查，
 * 因此在这里当作坏数据丢掉。
 *
 * 姓名与学号允许为空：后端拿不到时就是拿不到，会话照样能用，
 * 确认窗口退化成不显示身份行。
 */
@Singleton
class SessionVaultImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationJson private val json: Json,
    @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    keyProvider: CredentialKeyProvider,
) : SessionVault {

    private val cipher = KeystoreFileCipher(
        file = File(context.filesDir, FILE_NAME),
        keyProvider = keyProvider,
        dispatcher = dispatcher,
        subject = "会话",
    )

    override suspend fun save(session: LoginSession) {
        cipher.write(json.encodeToString(LoginSession.serializer(), session).toByteArray(Charsets.UTF_8))
    }

    override suspend fun load(): LoginSession? {
        val plaintext = cipher.read() ?: return null

        val session = runCatching {
            json.decodeFromString(LoginSession.serializer(), String(plaintext, Charsets.UTF_8))
        }.getOrNull()

        if (session == null) {
            discard("会话载荷无法解析")
            return null
        }
        if (session.token.isBlank()) {
            discard("会话载荷缺少 token")
            return null
        }
        return session
    }

    override suspend fun clear() {
        cipher.clear()
    }

    /** 解得开但内容不可用：与解不开一样，留着只会反复失败。 */
    private suspend fun discard(reason: String) {
        Log.w(TAG, "$reason，已清除本机会话")
        cipher.clear()
    }

    private companion object {
        const val TAG = "SessionVault"
        const val FILE_NAME = "session_vault.enc"
    }
}