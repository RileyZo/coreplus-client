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
 * 网络层依赖：两套 Ktor `HttpClient`（OkHttp 引擎）。
 *
 * - [CorePlusHttpClient]：CorePlus 后端，Bearer token 认证
 * - [SchoolHttpClient]：学校教务系统，Cookie 会话管理（[SchoolCookieJar]）
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /** 登录路径的末段（`auth/login` → `login`），用于把登录请求整条排除出日志。 */
    private val COREPLUS_LOGIN_PATH_SEGMENT: String = ApiConfig.PATH_LOGIN.substringAfterLast('/')
    private val SCHOOL_LOGIN_PATH_SEGMENT: String = SchoolApiConfig.PATH_LOGIN.substringAfterLast('/')

    /**
     * CorePlus 后端专用 [HttpClient] 实例。
     *
     * - `expectSuccess = false`：HTTP 状态码与错误响应体 `{code, message}` 由
     *   [com.github.riley.coreplus.data.remote.CorePlusApi] 自行判定
     * - 关闭 OkHttp 连接失败自动重试
     * - 日志仅 debug 构建安装，两重脱敏。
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
                // 脱敏：登录请求整条不进日志
                filter { request -> request.url.pathSegments.lastOrNull() != COREPLUS_LOGIN_PATH_SEGMENT }
            }
        }

        engine {
            config {
                retryOnConnectionFailure(false)
            }
        }
    }

    /**
     * 学校教务系统专用 [HttpClient]。
     *
     * 与 [provideCorePlusHttpClient] 的配置差异：启用 `HttpRedirect` 与 CookieJar
     * （Cookie 自动保存携带，[SchoolCookieJar] 实例由 `SchoolApi.clearSession()` 共用）、
     * 学校侧独立超时值、日志仅在 debug 构建安装并整条排除学校登录请求。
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
                // 脱敏：学校登录请求整条不进日志
                filter { request -> request.url.pathSegments.lastOrNull() != SCHOOL_LOGIN_PATH_SEGMENT }
            }
        }

        engine {
            config {
                followRedirects(true)
                // 同一个实例也由 SchoolApi.clearSession() 清空
                cookieJar(schoolCookieJar)
                retryOnConnectionFailure(false)
            }
        }
    }
}
