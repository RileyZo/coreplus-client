package com.github.riley.coreplus.domain.repository

/**
 * 「记住账号和密码」的加密存储。
 *
 * 学号与密码只在 [save] 时写入，始终以 Android Keystore 密钥加解密，磁盘上不存在明文。
 *
 * 所有方法都**不得抛异常**：存储不可用时按「没有记住的凭据」降级。
 */
interface CredentialVault {

    /**
     * 覆盖式保存一份凭据（单槽位，不区分课表拉取源）。
     *
     * @return 是否写入成功；失败时调用方应告知用户「没有记住」。
     */
    suspend fun save(studentId: String, password: String): Boolean

    /**
     * 读取已保存的凭据。
     *
     * @return 凭据；无内容、密钥失效、密文被篡改或读取失败时返回 null，
     *   并删除解不开的密文
     */
    suspend fun load(): RememberedLogin?

    /**
     * 删除已保存的凭据。
     *
     * @return **确实删掉了内容**时返回 true；本来就没有内容时返回 false。
     */
    suspend fun clear(): Boolean
}

/** 一条已保存的登录凭据。[toString] 对密码作掩码。 */
class RememberedLogin(
    val studentId: String,
    val password: String,
) {
    override fun toString(): String =
        "RememberedLogin(studentId=$studentId, password=***)"
}