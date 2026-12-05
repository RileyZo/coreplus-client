package com.github.riley.coreplus.data.school

/**
 * 学校教务系统登录凭据编码器。
 *
 * 实现学校系统要求的自定义 Base64 编码算法，将学号和密码编码后拼接提交。
 *
 * 本对象是上游登录页前端 JavaScript（`encodeInp` / `getEncoded`）的逐行移植，
 * 属于**必须与前端严格一致的兼容层**，不是可自由重构的实现：
 * [KEY_STR] 字符集、位移组合方式、`===` 填充规则以及拼接用的分隔符 `%%%`
 * 任何一处改动都会让服务端解出错误凭据，表现为登录静默失败。
 */
object SchoolCredentialEncoder {

    /** Base64 字符集，与学校系统前端 JavaScript 一致。 */
    private const val KEY_STR = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/="

    /** 哨兵值，表示"没有更多字符"。 */
    private const val NO_CHAR = -1

    /**
     * 编码单个字段（学号或密码）。
     *
     * 移植自学校系统前端的 `encodeInp` 函数，使用自定义 Base64 变体。
     */
    private fun encodeInput(input: String): String {
        val output = StringBuilder()
        var i = 0

        while (i < input.length) {
            val chr1 = input[i++].code
            val chr2 = if (i < input.length) input[i++].code else NO_CHAR
            val chr3 = if (i < input.length) input[i++].code else NO_CHAR

            val enc1 = chr1 shr 2
            val enc2 = ((chr1 and 3) shl 4) or (if (chr2 == NO_CHAR) 0 else chr2 shr 4)
            val enc3 = ((if (chr2 == NO_CHAR) 0 else chr2 and 15) shl 2) or
                (if (chr3 == NO_CHAR) 0 else chr3 shr 6)
            val enc4 = if (chr3 == NO_CHAR) 0 else chr3 and 63

            output.append(KEY_STR[enc1])
            output.append(KEY_STR[enc2])
            output.append(if (chr2 == NO_CHAR) '=' else KEY_STR[enc3])
            output.append(if (chr3 == NO_CHAR) '=' else KEY_STR[enc4])
        }

        return output.toString()
    }

    /**
     * 编码学号和密码，返回学校系统要求的格式。
     *
     * 格式为：`encodedAccount%%%encodedPassword`
     *
     * @param account 学号
     * @param password 密码
     * @return 编码后的字符串
     */
    fun encode(account: String, password: String): String {
        return "${encodeInput(account)}%%%${encodeInput(password)}"
    }
}
