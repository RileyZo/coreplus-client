package com.github.riley.coreplus.ui.common

import android.content.Context
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.error.AppError

/**
 * 把 [AppError] 翻译成面向用户的中文提示。
 *
 * 优先用后端下发的 `serverMessage`（错误信封里的 `message`），缺失时才回退到客户端内置文案。
 */
fun AppError.toUserMessage(context: Context): String = when (this) {
    AppError.Unreachable -> context.getString(R.string.error_unreachable)
    AppError.Timeout -> context.getString(R.string.error_timeout)
    AppError.MalformedResponse -> context.getString(R.string.error_malformed_response)

    is AppError.CaptchaRejected ->
        serverMessage ?: context.getString(R.string.error_captcha)

    is AppError.CredentialsRejected ->
        serverMessage ?: context.getString(R.string.error_credentials)

    // token 过期 / token 非法 / 学校会话丢失共用同一文案
    is AppError.LoginRequired -> context.getString(R.string.error_login_required)

    is AppError.BadRequest ->
        serverMessage ?: context.getString(R.string.error_bad_request)

    // 非会话问题：不提示重登
    is AppError.NotCached ->
        serverMessage ?: context.getString(R.string.error_not_cached)

    is AppError.RateLimited -> retryAfterSeconds
        ?.takeIf { it > 0 }
        ?.let { context.getString(R.string.error_rate_limited_with_seconds, it) }
        ?: context.getString(R.string.error_rate_limited)

    is AppError.UpstreamUnavailable ->
        serverMessage ?: context.getString(R.string.error_upstream_unavailable)

    is AppError.Server -> when {
        serverMessage != null -> serverMessage
        status != null -> context.getString(R.string.error_server_with_status, status)
        else -> context.getString(R.string.error_server)
    }

    is AppError.Storage -> context.getString(R.string.error_storage)
}
