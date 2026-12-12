package com.github.riley.coreplus.data.remote

import com.github.riley.coreplus.BuildConfig

/**
 * 后端接口地址与超时配置。
 *
 * **后端换地址时修改 `local.properties` 中的 `coreplus.api.base_url`。**
 *
 * 关于 HTTP 明文：开发期后端跑在局域网，debug 构建通过
 * `app/src/debug/res/xml/network_security_config.xml` 放开明文；release 构建禁止明文，
 * 因此上线前后端必须提供 HTTPS。
 */
object ApiConfig {

    /** 后端根地址，不含结尾斜杠，不带版本前缀。从 `local.properties` 读取。 */
    val BASE_URL: String = BuildConfig.COREPLUS_API_BASE_URL

    // region 路径（相对 BASE_URL）

    /** `GET` 获取验证码。 */
    const val PATH_CAPTCHA: String = "auth/captcha"

    /** `POST` 提交学号 / 密码 / 验证码。 */
    const val PATH_LOGIN: String = "auth/login"

    /** `GET` 获取整学期课表。 */
    const val PATH_SCHEDULE: String = "schedule"

    /** `GET` 获取全部学期成绩（需 `Authorization`，契约见 `grades.md`）。 */
    const val PATH_GRADES: String = "grades"

    /**
     * `GET` 公共课表缓存池列表（匿名）。
     *
     * 两个池端点**均无需 `Authorization`**，未登录可直接读；
     * 单条路径由 [poolEntryUrl] 拼接班级键。
     */
    const val PATH_SCHEDULE_POOL: String = "schedule/pool"

    // endregion

    // region 超时

    /** 建连超时。 */
    const val CONNECT_TIMEOUT_MILLIS: Long = 15_000

    /**
     * 单次请求超时。
     *
     * 设得比较长是因为 `GET /schedule` 会让后端**逐周**向学校拉取整学期数据，
     * 学校 API 慢且有配额，一次完整拉取耗时数十秒属于正常情况。
     */
    const val REQUEST_TIMEOUT_MILLIS: Long = 120_000

    // endregion

    /** 拼接完整 URL，自动处理斜杠。 */
    fun url(path: String): String = "${BASE_URL.removeSuffix("/")}/${path.removePrefix("/")}"

    val captchaUrl: String get() = url(PATH_CAPTCHA)
    val loginUrl: String get() = url(PATH_LOGIN)
    val scheduleUrl: String get() = url(PATH_SCHEDULE)
    val gradesUrl: String get() = url(PATH_GRADES)
    val poolUrl: String get() = url(PATH_SCHEDULE_POOL)

    /**
     * `GET /schedule/pool/{key}` 的完整地址。
     *
     * [key] 服务端要求定宽 8 位纯数字，无需 URL 转义，这里不重复校验：
     * 格式非法后端回 400 `INVALID_REQUEST`，客户端已能处理。
     */
    fun poolEntryUrl(key: String): String = url("$PATH_SCHEDULE_POOL/${key.trim()}")
}
