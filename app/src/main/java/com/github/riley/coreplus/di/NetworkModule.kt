package com.github.riley.coreplus.di

import android.util.Log
import com.github.riley.coreplus.BuildConfig
import com.github.riley.coreplus.data.remote.ApiConfig
import com.github.riley.coreplus.data.school.SchoolApiConfig
import com.github.riley.coreplus.data.school.SchoolCookieJar
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import javax.inject.Singleton

/**
 * 网络层依赖：两套 Ktor `HttpClient`（OkHttp 引擎，技术设计文档 §8 的选型）。
 *
 * - [CorePlusHttpClient]：用于与 CorePlus 后端通信，Bearer token 认证
 * - [SchoolHttpClient]：用于直连学校教务系统，Cookie 会话管理
 *
 * `CorePlusApi` 与 `SchoolApi` 都带 `@Inject constructor` + `@Singleton`，
 * Hilt 能自行构造，因此本模块只需提供 `HttpClient` 这两个手工装配的对象
 * （其中学校客户端需要 [SchoolCookieJar]，同样由 Hilt 自行构造的单例）。
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /**
     * 登录路径的末段（`auth/login` → `login`）。
     *
     * 用于把登录请求从日志中整个过滤掉：它的请求体含明文密码。
     * 取末段而不是整串匹配，是因为日志过滤器拿到的是已拆解的 URL 路径段。
     */
    private val COREPLUS_LOGIN_PATH_SEGMENT: String = ApiConfig.PATH_LOGIN.substringAfterLast('/')
    private val SCHOOL_LOGIN_PATH_SEGMENT: String = SchoolApiConfig.PATH_LOGIN.substringAfterLast('/')

    /**
     * CorePlus 后端专用 [HttpClient] 实例。
     *
     * 几处刻意配置：
     * - **`expectSuccess = false`**：让 [com.github.riley.coreplus.data.remote.CorePlusApi]
     *   自己检查状态码。Ktor 的自动校验会在读 body 之前抛异常，
     *   那样就拿不到后端的错误信封 `{code, message}`，客户端也就无法判断
     *   「是否该自动换一张验证码」。
     * - **禁用 OkHttp 自动重试**：学校 API 有严格的请求配额，
     *   连接失败时的隐式重试会放大请求数，可能直接触发学校侧封禁。
     * - **日志仅 debug 构建安装**，且做两重脱敏（见下）。
     */
    @Provides
    @Singleton
    @CorePlusHttpClient
    fun provideCorePlusHttpClient(@ApplicationJson json: Json): HttpClient = HttpClient(OkHttp) {
        expectSuccess = false

        install(ContentNegotiation) {
            json(json, ContentType.Application.Json)
        }

        install(HttpTimeout) {
            connectTimeoutMillis = ApiConfig.CONNECT_TIMEOUT_MILLIS
            requestTimeoutMillis = ApiConfig.REQUEST_TIMEOUT_MILLIS
            socketTimeoutMillis = ApiConfig.REQUEST_TIMEOUT_MILLIS
        }

        if (BuildConfig.DEBUG) {
            install(Logging) {
                level = LogLevel.BODY
                logger = object : Logger {
                    override fun log(message: String) {
                        Log.d("CorePlusHttp", message)
                    }
                }
                // 脱敏：token 只以 "***" 出现在日志里
                sanitizeHeader { header -> header == HttpHeaders.Authorization }
                // 脱敏：登录请求体含明文密码，整个请求不记日志
                filter { request -> request.url.pathSegments.lastOrNull() != COREPLUS_LOGIN_PATH_SEGMENT }
            }
        }

        engine {
            // 通过 OkHttpClient.Builder 关闭连接失败自动重试
            config {
                retryOnConnectionFailure(false)
            }
        }
    }

    /**
     * 学校教务系统专用 [HttpClient] 实例。
     *
     * 与 [provideCorePlusHttpClient] 的区别：
     * - **启用 CookieJar**：学校系统使用 Cookie 会话（非 Bearer Token），
     *   OkHttp 自动管理 Cookie 的保存与携带。Jar 实例由外部提供（见下），
     *   这样 [SchoolApi][com.github.riley.coreplus.data.school.SchoolApi] 才能在
     *   登出 / 会话失效时清空它
     * - **独立的超时配置**：学校系统响应较慢，超时设得更长
     * - **日志过滤器**：排除学校登录路径（同样含明文密码）
     */
    @Provides
    @Singleton
    @SchoolHttpClient
    fun provideSchoolHttpClient(
        @ApplicationJson json: Json,
        schoolCookieJar: SchoolCookieJar,
    ): HttpClient = HttpClient(OkHttp) {
        expectSuccess = false

        install(HttpRedirect)

        install(ContentNegotiation) {
            json(json, ContentType.Application.Json)
        }

        install(HttpTimeout) {
            connectTimeoutMillis = SchoolApiConfig.CONNECT_TIMEOUT_MILLIS
            requestTimeoutMillis = SchoolApiConfig.REQUEST_TIMEOUT_MILLIS
            socketTimeoutMillis = SchoolApiConfig.REQUEST_TIMEOUT_MILLIS
        }

        if (BuildConfig.DEBUG) {
            install(Logging) {
                level = LogLevel.BODY
                logger = object : Logger {
                    override fun log(message: String) {
                        Log.d("SchoolHttp", message)
                    }
                }
                // 脱敏：学校登录请求体含明文密码，整个请求不记日志
                filter { request -> request.url.pathSegments.lastOrNull() != SCHOOL_LOGIN_PATH_SEGMENT }
            }
        }

        engine {
            // 启用 Cookie 自动管理
            config {
                // OkHttp 默认跟随重定向，显式设置以确保与 Bruno 行为一致
                followRedirects(true)
                // 单例注入：同一个实例既给 OkHttp 用，也给 SchoolApi.clearSession() 清空
                cookieJar(schoolCookieJar)
                retryOnConnectionFailure(false)
            }
        }
    }
}
