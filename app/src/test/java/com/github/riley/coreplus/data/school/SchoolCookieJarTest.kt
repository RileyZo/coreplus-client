package com.github.riley.coreplus.data.school

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [SchoolCookieJar] 行为规格：
 * - 保存后能按 URL 取回，`hasSession` 随之翻转
 * - 同名 Cookie 被新响应覆盖，不叠加
 * - 域 Cookie 对子域生效，host-only Cookie 不对子域生效
 * - 过期 Cookie 不再携带，并顺带清出存储
 * - `clear()` 之后彻底为空
 * - 匹配只看域名与路径，不看 Secure
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class SchoolCookieJarTest {

    private lateinit var jar: SchoolCookieJar

    private val loginUrl = "https://jw.example.com/StudentService/login".toHttpUrl()
    private val scheduleUrl = "https://jw.example.com/StudentService/kb".toHttpUrl()
    private val subDomainUrl = "https://other.example.com/x".toHttpUrl()

    @Before
    fun setUp() {
        jar = SchoolCookieJar()
    }

    @Test
    fun savedSessionCookieIsSentToSameHost() {
        assertFalse(jar.hasSession)

        jar.saveFromResponse(loginUrl, listOf(hostOnlyCookie("JSESSIONID", "abc")))

        assertTrue(jar.hasSession)
        val sent = jar.loadForRequest(scheduleUrl)
        assertEquals(1, sent.size)
        assertEquals("abc", sent.first().value)
    }

    @Test
    fun sameNameCookieIsReplacedNotAppended() {
        jar.saveFromResponse(loginUrl, listOf(hostOnlyCookie("JSESSIONID", "old")))
        jar.saveFromResponse(loginUrl, listOf(hostOnlyCookie("JSESSIONID", "new")))

        val sent = jar.loadForRequest(scheduleUrl)
        assertEquals(1, sent.size)
        assertEquals("new", sent.first().value)
    }

    @Test
    fun domainCookieAppliesToSubdomainsButHostOnlyDoesNot() {
        val domainCookie = Cookie.Builder()
            .name("JSESSIONID")
            .value("abc")
            .domain("example.com")
            .build()
        jar.saveFromResponse(loginUrl, listOf(domainCookie))
        assertEquals(1, jar.loadForRequest(subDomainUrl).size)

        val hostOnlyJar = SchoolCookieJar()
        hostOnlyJar.saveFromResponse(loginUrl, listOf(hostOnlyCookie("JSESSIONID", "abc")))
        assertTrue(hostOnlyJar.loadForRequest(subDomainUrl).isEmpty())
    }

    @Test
    fun expiredCookieIsNotSent() {
        val expired = Cookie.Builder()
            .name("JSESSIONID")
            .value("abc")
            .hostOnlyDomain(loginUrl.host)
            .expiresAt(System.currentTimeMillis() - EXPIRED_MILLIS)
            .build()

        jar.saveFromResponse(loginUrl, listOf(expired))

        assertTrue(jar.loadForRequest(scheduleUrl).isEmpty())
        assertFalse(jar.hasSession)
    }

    @Test
    fun clearRemovesEveryCookie() {
        jar.saveFromResponse(
            loginUrl,
            listOf(hostOnlyCookie("JSESSIONID", "abc"), hostOnlyCookie("XSRF", "def")),
        )
        assertTrue(jar.hasSession)

        jar.clear()

        assertFalse(jar.hasSession)
        assertTrue(jar.loadForRequest(scheduleUrl).isEmpty())
    }

    @Test
    fun secureCookieIsStillSentOverHttp() {
        // 服务器可能误标 Secure；匹配仍只看域名与路径。
        val secureCookie = Cookie.Builder()
            .name("JSESSIONID")
            .value("abc")
            .hostOnlyDomain(loginUrl.host)
            .secure()
            .build()

        jar.saveFromResponse(loginUrl, listOf(secureCookie))

        val sent = jar.loadForRequest(scheduleUrl)
        assertEquals(1, sent.size)
        assertEquals("abc", sent.first().value)
    }

    @Test
    fun cookieFromCaptchaUrlIsSentToLoginUrl() {
        // 拓扑：验证码 URL 在应用前缀的根，登录 URL 同前缀更深一层；
        // Path 为应用前缀的 Cookie 两者都匹配。
        val captchaUrl = "https://jw.example.com/upstream/captcha.do".toHttpUrl()
        val loginUrl = "https://jw.example.com/upstream/auth/login.do".toHttpUrl()

        val cookie = Cookie.Builder()
            .name("JSESSIONID")
            .value("captcha-session")
            .hostOnlyDomain(captchaUrl.host)
            .path("/upstream")
            .build()

        jar.saveFromResponse(captchaUrl, listOf(cookie))

        val sent = jar.loadForRequest(loginUrl)
        assertEquals(1, sent.size)
        assertEquals("captcha-session", sent.first().value)
    }

    /** 无 `Domain` 属性的 Cookie 即 host-only，OkHttp 只在同一主机名下发。 */
    private fun hostOnlyCookie(
        name: String,
        value: String,
    ): Cookie = Cookie.Builder()
        .name(name)
        .value(value)
        .hostOnlyDomain(loginUrl.host)
        .build()

    private companion object {
        /** 过期提前量：1 秒。 */
        const val EXPIRED_MILLIS = 1_000L
    }
}
