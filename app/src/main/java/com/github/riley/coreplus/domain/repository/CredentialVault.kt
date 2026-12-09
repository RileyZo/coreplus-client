package com.github.riley.coreplus.domain.repository

/**
 * 「记住账号和密码」的加密存储。
 *
 * 技术设计文档 §1 原本一律禁止缓存账号密码；现修订为**默认不缓存，用户显式勾选后加密落盘**：
 * - 开关本身（一个布尔偏好）走 `SettingsRepository`，它不是敏感数据；
 * - 学号与密码只在 [save] 时被写入，且始终以 Android Keystore 密钥加解密，磁盘上不存在明文。
 *
 * 会话凭据（后端 token、学校 Cookie）**仍然只存内存**，与本接口无关。
 *
 * 所有方法都**不得抛异常**：存储不可用时按「没有记住的凭据」降级，登录流程不该因此中断。
 */
interface CredentialVault {

    /**
     * 覆盖式保存一份凭据（单槽位，不区分课表拉取源——两种来源是同一套教务账号）。
     *
     * @return 是否写入成功。失败时调用方应告知用户「没有记住」，而不是静默假装成功。
     */
    suspend fun save(studentId: String, password: String): Boolean

    /**
     * 读取已保存的凭据。
     *
     * @return 凭据；无内容、密钥失效、密文被篡改或读取失败时返回 null。
     *   后几种情况下实现会顺手删除解不开的密文（「遗忘」），保证不会反复尝试解一份坏数据。
     */
    suspend fun load(): RememberedLogin?

    /**
     * 删除已保存的凭据。
     *
     * @return **确实删掉了内容**时返回 true；本来就没有内容时返回 false。
     *   UI 用它决定提示文案——「已清除」与「本机没有保存的账号和密码」是两件不同的事，
     *   空操作也报「已清除」会让用户以为之前存过东西。
     */
    suspend fun clear(): Boolean
}

/**
 * 一条已保存的登录凭据。
 *
 * 重写 [toString] 掩码密码，理由与
 * [LoginCredentials] 一致：
 * 避免明文被打进日志或崩溃报告。
 */
class RememberedLogin(
    val studentId: String,
    val password: String,
) {
    override fun toString(): String =
        "RememberedLogin(studentId=$studentId, password=***)"
}