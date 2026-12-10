package com.github.riley.coreplus.data.repository

import android.util.Base64
import android.util.Log
import com.github.riley.coreplus.data.remote.ApiResult
import com.github.riley.coreplus.data.remote.CorePlusApi
import com.github.riley.coreplus.data.remote.dto.CaptchaResponseDto
import com.github.riley.coreplus.data.remote.dto.toDto
import com.github.riley.coreplus.data.school.SchoolApi
import com.github.riley.coreplus.domain.error.AppError
import com.github.riley.coreplus.domain.model.DataSourceType
import com.github.riley.coreplus.domain.repository.AuthRepository
import com.github.riley.coreplus.domain.repository.CaptchaResult
import com.github.riley.coreplus.domain.repository.LoginCredentials
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [AuthRepository] 的实现。
 *
 * 根据 [DataSourceType] 路由到不同的后端：
 * - [DataSourceType.BACKEND]：走 CorePlus 后端中转，token 由后端管理
 * - [DataSourceType.SCHOOL_DIRECT]：直连学校教务系统，cookie 由学校管理
 * - [DataSourceType.PUBLIC_POOL]：公共缓存池，**不参与本仓库**（无需登录）；
 *   四个方法里的对应分支均为不可达的防御性兑底
 *
 * **会话凭据不做任何持久化**，token / Cookie 只写内存单例。
 *
 * 学号与密码也不从本仓库落盘：它们由调用方（登录对话框的 Compose 状态）传入、用完即弃。
 * 用户勾选「记住账号和密码」时，保存由 `CredentialVault` 在登录成功后单独完成（见
 * [com.github.riley.coreplus.ui.login.LoginViewModel]），本类不感知那个开关。
 */
@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val corePlusApi: CorePlusApi,
    private val schoolApi: SchoolApi,
) : AuthRepository {

    override suspend fun captcha(source: DataSourceType): CaptchaResult = when (source) {
        DataSourceType.BACKEND -> fetchBackendCaptcha()
        DataSourceType.SCHOOL_DIRECT -> fetchSchoolCaptcha()
        // 池来源全程匿名，不存在登录表单，正常流程不可达；防御性兑底避免调用方误弹验证码
        DataSourceType.PUBLIC_POOL -> CaptchaResult.Failure(AppError.BadRequest("公共缓存池无需登录"))
    }

    /**
     * 从后端获取验证码。
     *
     * 把 Base64 图片解成原始字节，交给 UI 层用 `BitmapFactory` 解码。
     * 这里**不做**图片格式判断：学校可能给 PNG 也可能给 JPEG，
     * `BitmapFactory.decodeByteArray` 会自动嗅探，客户端不必关心 `imageMediaType`。
     */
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
     * 从学校教务系统直接获取验证码。
     *
     * 学校返回的是原始 JPEG 图片字节，无需 Base64 解码。
     * 学校系统没有 captchaId 概念（会话由 cookie 维持），因此 captchaId 传空字符串。
     */
    private suspend fun fetchSchoolCaptcha(): CaptchaResult =
        when (val result = schoolApi.fetchCaptcha()) {
            is ApiResult.Error -> CaptchaResult.Failure(result.error)
            is ApiResult.Success -> CaptchaResult.Success(
                captchaId = "", // 学校系统不使用 captchaId
                imageBytes = result.data,
                expiresInSeconds = null,
            )
        }

    /**
     * 提交登录。
     *
     * 注意：不在这里清空学校会话 Cookie。验证码请求刚下发了新 Cookie（标识验证码会话），
     * 登录请求必须携带它。如果在这里清空，登录时服务器看不到验证码会话，
     * 会直接返回「验证码错误」。
     *
     * 后端 token 可以安全清空：后端是 Bearer Token 认证，验证码与登录是同一个请求，
     * 不存在「两段 Cookie」的问题。
     */
    override suspend fun login(credentials: LoginCredentials, source: DataSourceType): AppError? {
        // 后端 token 可以安全清空；学校 Cookie 不能清空（见上方注释）
        if (source == DataSourceType.BACKEND) {
            corePlusApi.clearToken()
        }

        return when (source) {
            DataSourceType.BACKEND -> loginBackend(credentials)
            DataSourceType.SCHOOL_DIRECT -> loginSchool(credentials)
            // 同 captcha：池不登录，不可达分支的防御性兑底
            DataSourceType.PUBLIC_POOL -> AppError.BadRequest("公共缓存池无需登录")
        }
    }

    private suspend fun loginBackend(credentials: LoginCredentials): AppError? {
        return when (val result = corePlusApi.login(credentials.toDto())) {
            is ApiResult.Error -> result.error
            is ApiResult.Success -> {
                corePlusApi.updateToken(result.data.token)
                if (!corePlusApi.hasToken) {
                    Log.w(TAG, "登录响应中的 token 为空")
                    AppError.MalformedResponse
                } else {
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
            is ApiResult.Success -> null // 登录成功，cookie 已由 SchoolCookieJar 自动保存
        }
    }

    override fun logout(source: DataSourceType) {
        when (source) {
            DataSourceType.BACKEND -> corePlusApi.clearToken()
            DataSourceType.SCHOOL_DIRECT -> schoolApi.clearSession()
            // 池没有任何会话凭据可清：不碰 token 也不碰 Cookie，
            // 避免「选了池导致其他来源被强制重登」的副作用
            DataSourceType.PUBLIC_POOL -> Unit
        }
    }

    override fun hasToken(source: DataSourceType): Boolean = when (source) {
        DataSourceType.BACKEND -> corePlusApi.hasToken
        // 学校系统的会话就是 CookieJar 里那份未过期的 Cookie，可以直接查
        DataSourceType.SCHOOL_DIRECT -> schoolApi.hasSession
        // 池是匿名端点，永远「无需会话」
        DataSourceType.PUBLIC_POOL -> false
    }

    private companion object {
        const val TAG = "AuthRepository"
    }
}
