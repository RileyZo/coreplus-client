package com.github.riley.coreplus.data.school

import android.util.Log
import com.github.riley.coreplus.data.remote.ApiResult
import com.github.riley.coreplus.di.SchoolHttpClient
import com.github.riley.coreplus.domain.error.AppError
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.http.content.TextContent
import java.net.URLEncoder
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * 学校教务系统 HTTP 接口服务。
 *
 * 三段式流程，必须复用同一个客户端实例：
 * 1. `GET` 验证码图片，响应头写入会话 Cookie；
 * 2. `POST` 登录表单，携带上一步的 Cookie，表单里的凭据先经 [SchoolCredentialEncoder] 编码；
 * 3. `GET` 课表页 HTML，携带登录成功后的 Cookie。
 *
 * 根地址与端点路径来自 [SchoolApiConfig]。会话为 Cookie（非 Bearer Token），
 * 存于 [SchoolCookieJar]，由 OkHttp 自动存取，本类不手工拼 `Cookie` 头；
 * 登出 / 会话失效时通过 [clearSession] 清空。
 *
 * 所有方法返回 [ApiResult]，不向外抛业务异常；协程取消必须原样抛出。
 */
@Singleton
class SchoolApi @Inject constructor(
    @SchoolHttpClient private val client: HttpClient,
    private val cookieJar: SchoolCookieJar,
) {

    /**
     * 获取验证码图片；响应为 `image/jpeg`，`set-cookie` 由 [SchoolCookieJar] 自动保存。
     *
     * @return 图片原始字节；响应体为空时返回 [AppError.MalformedResponse]
     */
    suspend fun fetchCaptcha(): ApiResult<ByteArray> {
        val response = try {
            client.get(SchoolApiConfig.captchaUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return ApiResult.Error(transportError(e))
        }

        if (!response.status.isSuccess()) {
            return ApiResult.Error(AppError.Server(response.status.value, null, "验证码请求失败"))
        }

        return try {
            val bytes = response.bodyAsBytes()
            if (bytes.isEmpty()) {
                ApiResult.Error(AppError.MalformedResponse)
            } else {
                ApiResult.Success(bytes)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "读取验证码图片失败", e)
            ApiResult.Error(AppError.MalformedResponse)
        }
    }

    /**
     * 提交登录。
     *
     * 请求体为 Form URL Encoded，包含编码后的学号密码和验证码；
     * 成功后响应头中的 `set-cookie` 由 [SchoolCookieJar] 自动保存。
     *
     * @return 成功时返回学生姓名（如有）；失败时返回错误
     */
    suspend fun login(
        studentId: String,
        password: String,
        captchaCode: String,
    ): ApiResult<SchoolLoginData> {
        val encoded = SchoolCredentialEncoder.encode(studentId, password)

        // 手动编码表单值
        val bodyStr = buildString {
            append("loginMethod=")
            append(URLEncoder.encode(SchoolApiConfig.LOGIN_METHOD_VALUE, "UTF-8"))
            append("&userAccount=")
            append(URLEncoder.encode(studentId, "UTF-8"))
            append("&RANDOMCODE=")
            append(URLEncoder.encode(captchaCode, "UTF-8"))
            append("&encoded=")
            append(URLEncoder.encode(encoded, "UTF-8"))
            append("&userPassword=")
            append(URLEncoder.encode(password, "UTF-8"))
        }

        val response = try {
            client.post(SchoolApiConfig.loginUrl) {
                setBody(
                    TextContent(
                        bodyStr,
                        ContentType.Application.FormUrlEncoded
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return ApiResult.Error(transportError(e))
        }

        val html = try {
            response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "读取登录响应失败", e)
            return ApiResult.Error(AppError.MalformedResponse)
        }

        // 成功可能返回 200（直接显示主页）或 302（重定向到主页），302 计入成功
        if (!response.status.isSuccess() && response.status.value != 302) {
            return ApiResult.Error(AppError.Server(response.status.value, null, "登录请求失败 (${response.status.value})"))
        }

        if (response.status.value == 302) {
            val location = response.headers["Location"]
            Log.d(TAG, "登录返回 302，Location: $location")
        }

        // 成功与失败都可能返回 200，靠页面内容区分
        return when (val parseResult = LoginHtmlParser.parse(html)) {
            is LoginHtmlParser.Result.Success -> ApiResult.Success(
                SchoolLoginData(studentName = parseResult.studentName)
            )
            is LoginHtmlParser.Result.Failure -> ApiResult.Error(
                AppError.CredentialsRejected(parseResult.errorMessage)
            )
        }
    }

    /**
     * 获取课表 HTML；需携带登录成功的 Cookie（[SchoolCookieJar] 自动管理）。
     *
     * @return 当前学期完整课表页 HTML，包含所有周次的课程信息
     */
    suspend fun fetchSchedule(): ApiResult<String> {
        val response = try {
            client.get(SchoolApiConfig.scheduleUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return ApiResult.Error(transportError(e))
        }

        if (!response.status.isSuccess()) {
            // 302 视为上游会话已失效
            if (response.status == HttpStatusCode.Found) {
                return ApiResult.Error(
                    AppError.LoginRequired(AppError.LoginRequired.Reason.UPSTREAM_SESSION_LOST)
                )
            }
            return ApiResult.Error(AppError.Server(response.status.value, null, "课表请求失败"))
        }

        return try {
            val html = response.bodyAsText()
            if (html.isBlank()) {
                ApiResult.Error(AppError.MalformedResponse)
            } else {
                ApiResult.Success(html)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "读取课表响应失败", e)
            ApiResult.Error(AppError.MalformedResponse)
        }
    }

    /**
     * 清空会话 Cookie，强制下次登录重新获取。
     *
     * 调用时机：用户主动登出、登录流程开始、上游会话失效，
     * 以及放弃已获取验证码的登录流程。
     */
    fun clearSession() {
        cookieJar.clear()
    }

    /** 把传输层异常翻译成 [AppError]；分支顺序不可调整。 */
    private fun transportError(e: Throwable): AppError = when (e) {
        is HttpRequestTimeoutException -> AppError.Timeout
        is SocketTimeoutException -> AppError.Timeout
        is TimeoutCancellationException -> AppError.Timeout
        is CancellationException -> throw e
        is UnknownHostException -> AppError.Unreachable
        is ConnectException -> AppError.Unreachable
        is NoRouteToHostException -> AppError.Unreachable
        is IOException -> AppError.Unreachable
        else -> AppError.Server(null, null, e.message)
    }

    private companion object {
        const val TAG = "SchoolApi"
    }
}

/**
 * 学校登录成功时返回的数据。
 *
 * @property studentName 学生姓名，学校系统未返回时为 null
 */
data class SchoolLoginData(
    val studentName: String?,
)
