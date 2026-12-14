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
 * [SessionVault] 的实现，载荷存于独立加密文件。
 *
 * 加解密、格式识别、原子写、坏数据遗忘由 [KeystoreFileCipher] 负责；
 * 本类额外拒收 token 空白的载荷，按坏数据丢弃。
 *
 * 姓名与学号可为空，空值不影响会话可用性。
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

    /** 解得开但内容不可用：按坏数据丢弃并清除文件。 */
    private suspend fun discard(reason: String) {
        Log.w(TAG, "$reason，已清除本机会话")
        cipher.clear()
    }

    private companion object {
        const val TAG = "SessionVault"
        const val FILE_NAME = "session_vault.enc"
    }
}