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
 * ## 请求流程
 *
 * 三段式，且必须复用同一个客户端实例（会话靠 Cookie 串起来）：
 *
 * 1. `GET` 验证码图片，响应头写入会话 Cookie；
 * 2. `POST` 登录表单，需携带上一步的 Cookie，表单里的凭据先经 [SchoolCredentialEncoder] 编码；
 * 3. `GET` 课表页 HTML，需携带登录成功后的 Cookie。
 *
 * 根地址与三个端点路径均来自 [SchoolApiConfig]，本类不出现任何字面量。
 *
 * ## 会话管理
 *
 * 学校系统使用 Cookie 会话（非 Bearer Token）。Cookie 全部存在
 * [SchoolCookieJar]（进程内存活、不写盘），由 OkHttp 在请求前后自动存取：
 * 登录成功后 Cookie 自动保存，后续请求自动携带，本类不手工拼 `Cookie` 头。
 * 登出 / 会话失效时通过 [clearSession] 清空该实例。
 *
 * ## 约定
 *
 * 1. **不向外抛业务异常**。所有方法返回 [ApiResult]，异常在内部统一翻译成 [AppError]。
 * 2. **协程取消必须原样抛出**，不能被 catch 成网络错误。
 */
@Singleton
class SchoolApi @Inject constructor(
    @SchoolHttpClient private val client: HttpClient,
    private val cookieJar: SchoolCookieJar,
) {

    /** 是否已持有可用的会话 Cookie（近似判断「是否已登录」）。 */
    val hasSession: Boolean get() = cookieJar.hasSession

    /**
     * 获取验证码图片。
     *
     * 响应类型为 `image/jpeg`，响应头中的 `set-cookie` 由 OkHttp CookieJar 自动保存。
     *
     * @return 验证码图片的原始字节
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
     * 请求体为 Form URL Encoded，包含编码后的学号密码和验证码。
     * 登录成功后，响应头中的 `set-cookie` 由 OkHttp CookieJar 自动保存。
     *
     * @param studentId 学号
     * @param password 密码
     * @param captchaCode 验证码
     * @return 成功时返回学生姓名（如有）；失败时返回错误
     */
    suspend fun login(
        studentId: String,
        password: String,
        captchaCode: String,
    ): ApiResult<SchoolLoginData> {
        val encoded = SchoolCredentialEncoder.encode(studentId, password)

        // 手动 URL 编码表单值，确保 % 等特殊字符被正确编码为 %25
        // 表单字段名是上游协议的一部分，但 loginMethod 的取值等于登录端点名，
        // 属于接口目录，因此走 local.properties 注入（见 SchoolApiConfig）。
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

        // 登录成功时服务器可能返回 200（直接显示主页）或 302（重定向到主页）
        // 302 是成功的标志，不是错误
        if (!response.status.isSuccess() && response.status.value != 302) {
            return ApiResult.Error(AppError.Server(response.status.value, null, "登录请求失败 (${response.status.value})"))
        }

        // 如果是 302，记录 Location 头以便调试
        if (response.status.value == 302) {
            val location = response.headers["Location"]
            Log.d(TAG, "登录返回 302，Location: $location")
        }

        // 学校系统登录成功时返回 200 且页面包含用户信息
        // 登录失败时也返回 200 但页面包含错误信息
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
     * 获取课表 HTML。
     *
     * 需要携带登录成功的 Cookie（由 [SchoolCookieJar] 自动管理）。
     * 返回当前学期的完整课表 HTML，包含所有周次的课程信息。
     *
     * @return 课表页面的 HTML 文本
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
            // 302 重定向到登录页通常意味着会话已失效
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
     * 调用时机：用户主动登出、登录流程开始（「刷新需重新登录」）、
     * 以及 [fetchSchedule] 判定上游会话已失效时。
     *
     * 验证码请求也会下发 Cookie，因此拉完验证码后放弃登录时同样可以调这里，
     * 避免旧的验证码会话残留在内存里。
     */
    fun clearSession() {
        cookieJar.clear()
    }

    /**
     * 把传输层异常翻译成 [AppError]。
     *
     * 分支顺序**不可调整**，与 [CorePlusApi][com.github.riley.coreplus.data.remote.CorePlusApi] 保持一致。
     */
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
