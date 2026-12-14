package com.github.riley.coreplus.data.remote

import com.github.riley.coreplus.domain.error.AppError

/**
 * 网络调用的结果包装。
 *
 * [CorePlusApi] 的每个方法都返回本类型，不向外抛业务异常。
 */
sealed interface ApiResult<out T> {

    data class Success<T>(val data: T) : ApiResult<T>

    /** 失败。[error] 已完成从 HTTP 状态码 / 后端错误码到领域错误的映射。 */
    data class Error(val error: AppError) : ApiResult<Nothing>
}
