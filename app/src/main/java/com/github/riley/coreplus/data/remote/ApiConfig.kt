package com.github.riley.coreplus.data.remote

import com.github.riley.coreplus.BuildConfig

object ApiConfig {

    /** 后端根地址，不含结尾斜杠，不带版本前缀。 */
    val BASE_URL: String = BuildConfig.COREPLUS_API_BASE_URL

    // region 路径

    /** `GET` 获取验证码。 */
    const val PATH_CAPTCHA: String = "auth/captcha"

    /** `POST` 提交学号 / 密码 / 验证码。 */
    const val PATH_LOGIN: String = "auth/login"

    /** `GET` 获取整学期课表。 */
    const val PATH_SCHEDULE: String = "schedule"

    /** `GET` 获取全部学期成绩（需 `Authorization`）。 */
    const val PATH_GRADES: String = "grades"

    /** `GET` 公共课表缓存池列表，无需 `Authorization`，未登录可直接读。 */
    const val PATH_SCHEDULE_POOL: String = "schedule/pool"

    // endregion

    // region 超时

    /** 建连超时，毫秒。 */
    const val CONNECT_TIMEOUT_MILLIS: Long = 15_000

    /** 单次请求超时，毫秒。 */
    const val REQUEST_TIMEOUT_MILLIS: Long = 120_000

    // endregion

    /** 拼接完整 URL，自动处理斜杠。 */
    fun url(path: String): String = "${BASE_URL.removeSuffix("/")}/${path.removePrefix("/")}"

    val captchaUrl: String get() = url(PATH_CAPTCHA)
    val loginUrl: String get() = url(PATH_LOGIN)
    val scheduleUrl: String get() = url(PATH_SCHEDULE)
    val gradesUrl: String get() = url(PATH_GRADES)
    val poolUrl: String get() = url(PATH_SCHEDULE_POOL)

    /** `GET /schedule/pool/{key}` 的完整地址；[key] 服务端要求定宽 8 位纯数字。 */
    fun poolEntryUrl(key: String): String = url("$PATH_SCHEDULE_POOL/${key.trim()}")
}
