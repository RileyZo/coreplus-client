package com.github.riley.coreplus.data.school

import android.util.Log
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * 学校教务系统的会话 Cookie 存储（通常是 `JSESSIONID`），无 Bearer Token。
 *
 * 1. **仅内存**：不写盘，进程重启即失效，下次启动必然重新登录。不要换成 `PersistentCookieJar`。
 * 2. **线程安全**：[saveFromResponse] / [loadForRequest] / [clear] 均在同一把锁内完成。
 * 3. **不按 host 分桶**：单列表存放，逐条做域名与路径匹配。
 */
@Singleton
class SchoolCookieJar @Inject constructor() : CookieJar {

    private val lock = Any()

    /** 当前持有的全部 Cookie，含尚未到期的会话级与固定有效期条目。 */
    private val stored = mutableListOf<Cookie>()

    /** 是否仍持有可用（未过期）的会话 Cookie。 */
    val hasSession: Boolean
        get() = synchronized(lock) {
            pruneExpiredLocked()
            stored.isNotEmpty()
        }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return

        synchronized(lock) {
            pruneExpiredLocked()
            for (incoming in cookies) {
                // 同名即覆盖，不比较 Path
                stored.removeAll { it.name == incoming.name }
                stored += incoming
            }
            Log.d(TAG, "保存 ${cookies.size} 个Cookie，当前共 ${stored.size} 个")
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) {
        pruneExpiredLocked()
        // 只匹配域名与路径，不检查 Secure 属性
        val matched = stored.filter { cookie ->
            val domainMatch = if (cookie.hostOnly) {
                url.host == cookie.domain
            } else {
                domainMatch(url.host, cookie.domain)
            }
            domainMatch && pathMatch(url, cookie.path)
        }
        Log.d(TAG, "请求 $url 携带 ${matched.size} 个Cookie")
        matched
    }

    /** 域名匹配：hostOnly要求完全相等，否则支持子域。 */
    private fun domainMatch(urlHost: String, cookieDomain: String): Boolean {
        if (urlHost == cookieDomain) return true
        return urlHost.endsWith(".$cookieDomain")
    }

    /** 路径匹配：Cookie的path必须是URL路径的前缀。 */
    private fun pathMatch(url: HttpUrl, cookiePath: String): Boolean {
        val urlPath = url.encodedPath
        if (urlPath == cookiePath) return true
        if (urlPath.startsWith(cookiePath)) {
            if (cookiePath.endsWith("/")) return true
            return urlPath[cookiePath.length] == '/'
        }
        return false
    }

    /**
     * 清空全部 Cookie。
     *
     * 调用时机：用户主动登出、登录流程开始、上游会话失效。
     */
    fun clear() {
        val removed = synchronized(lock) {
            val count = stored.size
            stored.clear()
            count
        }
        Log.d(TAG, "已清空学校会话 Cookie（$removed 条）")
    }

    /** 清掉已过期条目。调用方须已持有 [lock]。 */
    private fun pruneExpiredLocked() {
        val now = System.currentTimeMillis()
        val before = stored.size
        stored.removeAll { it.expiresAt <= now }
        if (stored.size < before) {
            Log.d(TAG, "清理过期Cookie：${before - stored.size} 个")
        }
    }

    private companion object {
        const val TAG = "SchoolCookieJar"
    }
}
