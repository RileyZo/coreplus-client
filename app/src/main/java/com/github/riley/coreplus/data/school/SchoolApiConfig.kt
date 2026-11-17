package com.github.riley.coreplus.data.school

import com.github.riley.coreplus.BuildConfig

/**
 * 学校教务系统接口地址与超时配置。
 *
 * 请求流程详见 `课表获取流程/教务系统请求流程.md`（该目录已 gitignore，不入库）。
 *
 * ## 为什么这里没有明文
 *
 * 本仓库是 public，而**根地址、三个端点路径、登录方法值都属于上游接口目录**，
 * 一旦写进源码就等于公开发布。因此它们全部来自 `local.properties`，
 * 经 `BuildConfig` 注入（键清单与占位值见 `local.properties.example`）。
 * 上游换地址或改端点时**只改本机 `local.properties`，不改任何入库文件**。
 *
 * release 的 HTTP 明文例外（教务系统不支持 HTTPS）同样不含域名明文：
 * 由 `:app:generateReleaseNetworkSecurityConfig` 从 `school.api.base_url` 解析 host，
 * 在构建期生成到 `app/build/generated/res/nsc/release/xml/`，并作为 release 资源目录参加合并。
 * 仓库里任何地方都看不到教务系统域名，上游换地址只需改本文件提到的 local.properties。
 *
 * > 缺失配置时这些值为空串：debug 仍可构建（不挡 CI 与单测），
 * > 但请求会在运行期失败。打包 release 前先跑 `:app:checkUpstreamApiConfig`。
 */
object SchoolApiConfig {

    /** 学校教务系统根地址，不含结尾斜杠。从 `local.properties` 读取。 */
    val BASE_URL: String = BuildConfig.SCHOOL_API_BASE_URL

    // region 路径（相对 BASE_URL，值均来自 local.properties）

    /** `GET` 获取验证码，响应类型为 `image/jpeg`，响应头含 `set-cookie`。 */
    val PATH_CAPTCHA: String = BuildConfig.SCHOOL_PATH_CAPTCHA

    /** `POST` 登录，请求体为 Form URL Encoded，需携带验证码对应的 Cookie。 */
    val PATH_LOGIN: String = BuildConfig.SCHOOL_PATH_LOGIN

    /** `GET` 获取课表 HTML，需携带登录成功的 Cookie。 */
    val PATH_SCHEDULE: String = BuildConfig.SCHOOL_PATH_SCHEDULE

    /**
     * 登录表单中 `loginMethod` 字段的取值。
     *
     * 它与登录端点同名，同样属于接口目录，因此也走配置注入，见 [SchoolApi.login]。
     */
    val LOGIN_METHOD_VALUE: String = BuildConfig.SCHOOL_LOGIN_METHOD

    // endregion

    // region 超时

    /** 建连超时。学校系统响应较慢，适当延长。 */
    const val CONNECT_TIMEOUT_MILLIS: Long = 30_000

    /**
     * 单次请求超时。
     *
     * 课表请求可能需要较长时间，学校 API 响应慢且不稳定。
     */
    const val REQUEST_TIMEOUT_MILLIS: Long = 120_000

    // endregion

    /** 拼接完整 URL，自动处理斜杠。 */
    fun url(path: String): String = "${BASE_URL.removeSuffix("/")}/${path.removePrefix("/")}"

    val captchaUrl: String get() = url(PATH_CAPTCHA)
    val loginUrl: String get() = url(PATH_LOGIN)
    val scheduleUrl: String get() = url(PATH_SCHEDULE)
}
