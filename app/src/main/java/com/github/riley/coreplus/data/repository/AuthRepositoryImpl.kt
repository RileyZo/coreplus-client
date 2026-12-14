package com.github.riley.coreplus.data.repository

import android.util.Base64
import android.util.Log
import com.github.riley.coreplus.data.remote.ApiResult
import com.github.riley.coreplus.data.remote.CorePlusApi
import com.github.riley.coreplus.data.remote.dto.CaptchaResponseDto
import com.github.riley.coreplus.data.remote.dto.toDto
import com.github.riley.coreplus.data.remote.dto.toDomain
import com.github.riley.coreplus.data.school.SchoolApi
import com.github.riley.coreplus.data.session.BackendSessionManager
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.model.LoginSession
import com.github.riley.coreplus.domain.repository.AuthRepository
import com.github.riley.coreplus.domain.repository.CaptchaResult
import com.github.riley.coreplus.domain.repository.LoginCredentials
import com.github.riley.coreplus.domain.time.SessionClock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [AuthRepository] 实现：按 [DataSourceType] 路由到不同后端。
 *
 * - [DataSourceType.BACKEND]：走 CorePlus 后端中转，会话由 [BackendSessionManager] 持有并加密落盘
 * - [DataSourceType.SCHOOL_DIRECT]：直连学校教务系统，cookie 由学校管理，只存内存
 * - [DataSourceType.PUBLIC_POOL]：不参与本仓库（无需登录），对应分支不可达
 *
 * 会话不在本类存字段：后端会话读写走 [BackendSessionManager]，学校会话读写走 [SchoolApi] 的 CookieJar。
 * 学号与密码不经本仓库落盘。
 */
@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val corePlusApi: CorePlusApi,
    private val schoolApi: SchoolApi,
    private val sessionManager: BackendSessionManager,
    private val clock: SessionClock,
) : AuthRepository {

    override suspend fun captcha(source: DataSourceType): CaptchaResult = when (source) {
        DataSourceType.BACKEND -> fetchBackendCaptcha()
        DataSourceType.SCHOOL_DIRECT -> fetchSchoolCaptcha()
        // 池全程匿名、无登录表单，正常流程不可达
        DataSourceType.PUBLIC_POOL -> CaptchaResult.Failure(AppError.BadRequest("公共缓存池无需登录"))
    }

    /** 后端验证码图片以 Base64 下发；解成原始字节，不做图片格式判断。 */
    private suspend fun fetchBackendCaptcha(): CaptchaResult =
        when (val result = corePlusApi.fetchCaptcha()) {
            is ApiResult.Error -> CaptchaResult.Failure(result.error)
            is ApiResult.Success -> decodeBackendImage(result.data)
        }

    private fun decodeBackendImage(dto: CaptchaResponseDto): CaptchaResult {
        val bytes = runCatching { Base64.decode(dto.imageBase64, Base64.DEFAULT) }
            .onFailure { Log.w(TAG, "验证码图片 Base64 解码失败", it) }
            .getOrNull()

        return if (bytes == null || bytes.isEmpty()) {
            CaptchaResult.Failure(AppError.MalformedResponse)
        } else {
            CaptchaResult.Success(
                captchaId = dto.captchaId,
                imageBytes = bytes,
                expiresInSeconds = dto.expiresIn,
            )
        }
    }

    /**
     * 学校验证码为原始 JPEG 字节，无需 Base64 解码。
     * 学校侧无 captchaId 概念（会话由 cookie 维持），返回的 captchaId 恒为空字符串。
     */
    private suspend fun fetchSchoolCaptcha(): CaptchaResult =
        when (val result = schoolApi.fetchCaptcha()) {
            is ApiResult.Error -> CaptchaResult.Failure(result.error)
            is ApiResult.Success -> CaptchaResult.Success(
                captchaId = "",
                imageBytes = result.data,
                expiresInSeconds = null,
            )
        }

    /** 登录前只清后端会话（含磁盘副本），不清学校 Cookie：验证码会话由先前下发的 Cookie 标识。 */
    override suspend fun login(credentials: LoginCredentials, source: DataSourceType): AppError? {
        if (source == DataSourceType.BACKEND) {
            sessionManager.clear()
        }

        return when (source) {
            DataSourceType.BACKEND -> loginBackend(credentials)
            DataSourceType.SCHOOL_DIRECT -> loginSchool(credentials)
            // 同 captcha：池不登录，正常流程不可达
            DataSourceType.PUBLIC_POOL -> AppError.BadRequest("公共缓存池无需登录")
        }
    }

    /** 后端登录：成功后把响应存成会话（内存 + 加密磁盘），含响应里的四个冷却字段。 */
    private suspend fun loginBackend(credentials: LoginCredentials): AppError? {
        return when (val result = corePlusApi.login(credentials.toDto())) {
            is ApiResult.Error -> result.error
            is ApiResult.Success -> {
                val session = result.data.toDomain(clock.nowMillis())
                if (session.token.isBlank()) {
                    Log.w(TAG, "登录响应中的 token 为空")
                    AppError.MalformedResponse
                } else {
                    sessionManager.start(session)
                    null
                }
            }
        }
    }

    private suspend fun loginSchool(credentials: LoginCredentials): AppError? {
        return when (val result = schoolApi.login(
            studentId = credentials.studentId,
            password = credentials.password,
            captchaCode = credentials.captchaCode,
        )) {
            is ApiResult.Error -> result.error
            is ApiResult.Success -> null // 成功时 cookie 已由 SchoolCookieJar 保存
        }
    }

    override suspend fun logout(source: DataSourceType) {
        when (source) {
            DataSourceType.BACKEND -> sessionManager.clear()
            DataSourceType.SCHOOL_DIRECT -> schoolApi.clearSession()
            // 池无会话凭据：不碰会话也不碰 Cookie
            DataSourceType.PUBLIC_POOL -> Unit
        }
    }

    override suspend fun activeSession(source: DataSourceType): LoginSession? = when (source) {
        DataSourceType.BACKEND -> sessionManager.current()
        // 学校 Cookie 不含姓名/学号、无冷却概念：直连恒无可展示的会话
        DataSourceType.SCHOOL_DIRECT -> null
        // 池是匿名端点，不存在会话
        DataSourceType.PUBLIC_POOL -> null
    }

    private companion object {
        const val TAG = "AuthRepository"
    }
}
