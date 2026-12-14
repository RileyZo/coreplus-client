package com.github.riley.coreplus.data.remote.dto

import kotlinx.serialization.Serializable

/**
 * 后端统一的错误信封。
 *
 * 两个字段均可空且有默认值；解析不出时为 null，调用方按 HTTP 状态码退化处理，不得抛出异常。
 */
@Serializable
data class ApiErrorDto(
    /** 机器可读错误码。 */
    val code: String? = null,
    /** 面向用户的中文提示，网络类错误下会直接展示给用户。 */
    val message: String? = null,
)
