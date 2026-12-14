package com.github.riley.coreplus.data.remote

import android.util.Log
import com.github.riley.coreplus.data.remote.dto.ApiErrorDto
import com.github.riley.coreplus.data.remote.dto.CaptchaResponseDto
import com.github.riley.coreplus.data.remote.dto.GradesResponseDto
import com.github.riley.coreplus.data.remote.dto.LoginRequestDto
import com.github.riley.coreplus.data.remote.dto.LoginResponseDto
import com.github.riley.coreplus.data.remote.dto.PoolEntryResponseDto
import com.github.riley.coreplus.data.remote.dto.PoolListResponseDto
import com.github.riley.coreplus.data.remote.dto.ScheduleResponseDto
import com.github.riley.coreplus.data.session.BackendSessionManager
import com.github.riley.coreplus.di.ApplicationJson
import com.github.riley.coreplus.di.CorePlusHttpClient
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.FetchTarget
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * 后端 HTTP 接口服务。
 *
 * 1. 不向外抛业务异常，Ktor 异常与 HTTP 错误码在 [execute] 内统一翻译成 [AppError]。
 * 2. 不使用 `expectSuccess`，状态码手动检查，错误响应体须被完整读取并解析出 `code`。
 * 3. 协程取消原样抛出，不得归为网络错误。
 */
@Singleton
class CorePlusApi @Inject constructor(
    @CorePlusHttpClient private val client: HttpClient,
    @ApplicationJson private val json: Json,
    private val sessionManager: BackendSessionManager,
) {

    /** 会话由 [BackendSessionManager] 持有，本类不存储凭据。 */

    /** `GET /api/auth/captcha`。 */
    suspend fun fetchCaptcha(): ApiResult<CaptchaResponseDto> =
        execute(CaptchaResponseDto.serializer()) { httpClient -> httpClient.get(ApiConfig.captchaUrl) }

    /**
     * `POST /api/auth/login`。
     *
     * 本方法不写会话，响应字段到绝对时刻的换算与落库由调用方完成。
     */
    suspend fun login(request: LoginRequestDto): ApiResult<LoginResponseDto> =
        execute(LoginResponseDto.serializer()) { httpClient ->
            httpClient.post(ApiConfig.loginUrl) {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    /**
     * `GET /api/schedule`，token 由内部会话提供；无有效会话时不发请求，
     * 直接返回 [AppError.LoginRequired]。返回后经 [BackendSessionManager.noteFetchOutcome] 记账，
     * 冷却按学号计时，一次真实发往上游的请求无论成败都会重置它。
     */
    suspend fun fetchSchedule(): ApiResult<ScheduleResponseDto> {
        val session = sessionManager.current()
        val currentToken = session?.token ?: return ApiResult.Error(
            AppError.LoginRequired(AppError.LoginRequired.Reason.NO_TOKEN),
        )
        val result = execute(ScheduleResponseDto.serializer()) { httpClient ->
            httpClient.get(ApiConfig.scheduleUrl) {
                header(HttpHeaders.Authorization, "Bearer $currentToken")
            }
        }
        sessionManager.noteFetchOutcome(
            target = FetchTarget.SCHEDULE,
            error = (result as? ApiResult.Error)?.error,
        )
        return result
    }

    /**
     * `GET /grades`：全部学期成绩，与 [fetchSchedule] 同构，返回后按 [FetchTarget.GRADES] 记账；
     * 成绩与课表各自独立计时。错误码与课表共用同一批，[httpError] 映射全覆盖。
     */
    suspend fun fetchGrades(): ApiResult<GradesResponseDto> {
        val session = sessionManager.current()
        val currentToken = session?.token ?: return ApiResult.Error(
            AppError.LoginRequired(AppError.LoginRequired.Reason.NO_TOKEN),
        )
        val result = execute(GradesResponseDto.serializer()) { httpClient ->
            httpClient.get(ApiConfig.gradesUrl) {
                header(HttpHeaders.Authorization, "Bearer $currentToken")
            }
        }
        sessionManager.noteFetchOutcome(
            target = FetchTarget.GRADES,
            error = (result as? ApiResult.Error)?.error,
        )
        return result
    }

    /**
     * `GET /schedule/pool`：公共缓存池班级列表，不带 `Authorization`、不读会话。
     * 池为空时返回 200 + 空数组。
     */
    suspend fun fetchPoolList(): ApiResult<PoolListResponseDto> =
        execute(PoolListResponseDto.serializer()) { httpClient ->
            httpClient.get(ApiConfig.poolUrl)
        }

    /**
     * `GET /schedule/pool/{key}`：单条缓存课表，同样匿名。
     *
     * 400 `INVALID_REQUEST` = 键格式非法；404 `SCHEDULE_NOT_CACHED` = [AppError.NotCached]，不触发重登。
     */
    suspend fun fetchPoolEntry(key: String): ApiResult<PoolEntryResponseDto> =
        execute(PoolEntryResponseDto.serializer()) { httpClient ->
            httpClient.get(ApiConfig.poolEntryUrl(key))
        }

    /** 执行一次请求并把结果归一化为 [ApiResult]；响应体只读取一次，成功与失败分支共用同一份文本。 */
    private suspend fun <T> execute(
        serializer: KSerializer<T>,
        block: suspend (HttpClient) -> HttpResponse,
    ): ApiResult<T> {
        val response = try {
            block(client)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return ApiResult.Error(transportError(e))
        }

        val text = try {
            response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "读取响应体失败: ${response.status}", e)
            return ApiResult.Error(AppError.Unreachable)
        }

        if (!response.status.isSuccess()) {
            return ApiResult.Error(
                httpError(response.status.value, text, response.headers[HttpHeaders.RetryAfter]),
            )
        }

        return try {
            ApiResult.Success(json.decodeFromString(serializer, text))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "响应体无法解析为 ${serializer.descriptor.serialName}", e)
            ApiResult.Error(AppError.MalformedResponse)
        }
    }

    /**
     * 把非 2xx 响应翻译成 [AppError]：优先按错误信封的 `code` 分派，
     * `code` 缺失或不在契约内时退化为按 HTTP 状态码分派。
     */
    private fun httpError(status: Int, body: String, retryAfterHeader: String?): AppError {
        val envelope = body.takeIf { it.isNotBlank() }
            ?.let { runCatching { json.decodeFromString(ApiErrorDto.serializer(), it) }.getOrNull() }
        val code = envelope?.code
        val message = envelope?.message?.takeIf { it.isNotBlank() }
        val retryAfter = retryAfterHeader?.trim()?.toIntOrNull()

        return when (code) {
            CODE_INVALID_REQUEST -> AppError.BadRequest(message)
            CODE_CAPTCHA_INVALID, CODE_CAPTCHA_EXPIRED -> AppError.CaptchaRejected(message)
            CODE_CREDENTIALS_INVALID -> AppError.CredentialsRejected(message)
            CODE_TOKEN_EXPIRED -> AppError.LoginRequired(AppError.LoginRequired.Reason.TOKEN_EXPIRED)
            CODE_TOKEN_INVALID -> AppError.LoginRequired(AppError.LoginRequired.Reason.TOKEN_INVALID)
            CODE_UPSTREAM_SESSION_LOST ->
                AppError.LoginRequired(AppError.LoginRequired.Reason.UPSTREAM_SESSION_LOST)

            CODE_RATE_LIMITED -> AppError.RateLimited(retryAfter)
            CODE_UPSTREAM_UNAVAILABLE -> AppError.UpstreamUnavailable(message)
            CODE_SCHEDULE_NOT_CACHED -> AppError.NotCached(message)
            else -> {
                if (code != null) Log.w(TAG, "后端返回了契约外的错误码: $code")
                errorByStatus(status, code, message, retryAfter)
            }
        }
    }

    /** 状态码兜底分派，用于后端未按契约给出 `code` 的情况（含网关直接返回的错误）。 */
    private fun errorByStatus(status: Int, code: String?, message: String?, retryAfter: Int?): AppError =
        when (status) {
            400 -> AppError.BadRequest(message)
            401 -> AppError.LoginRequired(AppError.LoginRequired.Reason.TOKEN_INVALID)
            429 -> AppError.RateLimited(retryAfter)
            502, 504 -> AppError.UpstreamUnavailable(message)
            else -> AppError.Server(status, code, message)
        }

    /** 把传输层异常翻译成 [AppError]；`when` 分支顺序不可调整。 */
    private fun transportError(e: Throwable): AppError = when (e) {
        is HttpRequestTimeoutException -> AppError.Timeout
        is SocketTimeoutException -> AppError.Timeout
        is TimeoutCancellationException -> AppError.Timeout
        is CancellationException -> throw e
        is UnknownHostException -> AppError.Unreachable
        is ConnectException -> AppError.Unreachable
        is NoRouteToHostException -> AppError.Unreachable
        is IOException -> AppError.Unreachable
        is SerializationException -> AppError.MalformedResponse
        else -> AppError.Server(null, null, e.message)
    }

    private companion object {
        const val TAG = "CorePlusApi"

        // 后端错误码，取值必须与后端的错误码表完全一致
        const val CODE_INVALID_REQUEST = "INVALID_REQUEST"
        const val CODE_CAPTCHA_INVALID = "CAPTCHA_INVALID"
        const val CODE_CAPTCHA_EXPIRED = "CAPTCHA_EXPIRED"
        const val CODE_CREDENTIALS_INVALID = "CREDENTIALS_INVALID"
        const val CODE_TOKEN_EXPIRED = "TOKEN_EXPIRED"
        const val CODE_TOKEN_INVALID = "TOKEN_INVALID"
        const val CODE_UPSTREAM_SESSION_LOST = "UPSTREAM_SESSION_LOST"
        const val CODE_RATE_LIMITED = "RATE_LIMITED"
        const val CODE_UPSTREAM_UNAVAILABLE = "UPSTREAM_UNAVAILABLE"

        /** 公共池 404：未缓存 / 已跨学期作废，不走重登兑底。 */
        const val CODE_SCHEDULE_NOT_CACHED = "SCHEDULE_NOT_CACHED"
    }
}
