package com.github.riley.coreplus.data.school

import com.github.riley.coreplus.BuildConfig

/** 学校教务系统接口地址与超时配置。 */
object SchoolApiConfig {

    /** 学校教务系统根地址，不含结尾斜杠。 */
    val BASE_URL: String = BuildConfig.SCHOOL_API_BASE_URL

    // region 路径（相对 BASE_URL）

    /** `GET` 获取验证码，响应类型为 `image/jpeg`，响应头含 `set-cookie`。 */
    val PATH_CAPTCHA: String = BuildConfig.SCHOOL_PATH_CAPTCHA

    /** `POST` 登录，请求体为 Form URL Encoded，需携带验证码对应的 Cookie。 */
    val PATH_LOGIN: String = BuildConfig.SCHOOL_PATH_LOGIN

    /** `GET` 获取课表 HTML，需携带登录成功的 Cookie。 */
    val PATH_SCHEDULE: String = BuildConfig.SCHOOL_PATH_SCHEDULE

    /** 登录表单中 `loginMethod` 字段的取值。 */
    val LOGIN_METHOD_VALUE: String = BuildConfig.SCHOOL_LOGIN_METHOD

    // endregion

    // region 超时

    /** 建连超时，毫秒。 */
    const val CONNECT_TIMEOUT_MILLIS: Long = 30_000

    /** 单次请求超时，毫秒。 */
    const val REQUEST_TIMEOUT_MILLIS: Long = 120_000

    // endregion

    /** 拼接完整 URL，自动处理斜杠。 */
    fun url(path: String): String = "${BASE_URL.removeSuffix("/")}/${path.removePrefix("/")}"

    val captchaUrl: String get() = url(PATH_CAPTCHA)
    val loginUrl: String get() = url(PATH_LOGIN)
    val scheduleUrl: String get() = url(PATH_SCHEDULE)
}
