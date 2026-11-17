package com.github.riley.coreplus.data.school

import android.util.Log
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * 学校教务系统的会话 Cookie 存储。
 *
 * 学校系统靠 Cookie 维持登录会话（通常是 `JSESSIONID`），没有 Bearer Token。
 * 本类把原先内联在
 * [NetworkModule][com.github.riley.coreplus.di.NetworkModule] 里的匿名 `CookieJar`
 * 提升为可注入的单例，这样 [SchoolApi.clearSession] 才能在登出、刷新、
 * 上游会话失效时真正把它清空——否则同一进程内登出后仍会带上旧会话。
 *
 * ## 设计约定
 *
 * 1. **只存内存**：技术设计文档 §1 要求不缓存凭据。进程被系统回收后 cookie 自然消失，
 *    下次启动必然重新登录。因此**不要**换成 `PersistentCookieJar`。
 * 2. **线程安全**：OkHttp 从自己的线程池调用 [saveFromResponse] / [loadForRequest]，
 *    与 Hilt 注入方可能调用的 [clear] 并发，所有访问都在同一把锁内完成。
 * 3. **不按 host 分桶**：单列表 + 逐条 [Cookie.matches] 匹配，域 Cookie
 *    （`Domain=.school.edu.cn`）才能正确发给子域，同时顺带过滤掉已过期的条目。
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
                // 同名即覆盖，不检查路径匹配：验证码 Cookie 的 Path 通常是应用前缀（如 /<prefix>），
                // 而登录 URL 位于该前缀下的另一段子路径，严格匹配 Path 会漏掉它
                stored.removeAll { it.name == incoming.name }
                stored += incoming
            }
            Log.d(TAG, "保存 ${cookies.size} 个Cookie，当前共 ${stored.size} 个")
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) {
        pruneExpiredLocked()
        // 学校系统是HTTP，但某些Cookie可能被错误地设置了Secure属性，
        // 导致matches()返回false。这里放宽检查：只匹配域名和路径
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
     * 调用时机：用户主动登出、登录流程开始（「刷新需重新登录」）、
     * 以及 [AppError.LoginRequired][com.github.riley.coreplus.domain.error.AppError.LoginRequired]
     * 指示上游会话已失效时。
     */
    fun clear() {
        val removed = synchronized(lock) {
            val count = stored.size
            stored.clear()
            count
        }
        Log.d(TAG, "已清空学校会话 Cookie（$removed 条）")
    }

    /** 清掉已过期条目：OkHttp 只在保存时过滤，存入之后到期得自己扫。调用方须已持有 [lock]。 */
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
