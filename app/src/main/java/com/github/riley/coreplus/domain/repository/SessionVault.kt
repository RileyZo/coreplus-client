package com.github.riley.coreplus.domain.repository

import com.github.riley.coreplus.domain.model.LoginSession

/**
 * 后端会话（token + 姓名/学号 + 冷却状态）的加密存储。
 *
 * - 存储方式：Android Keystore 的 AES-256/GCM 密文文件，磁盘上不存在明文。
 * - 刷新冷却按**学号**计时，重新登录不重置冷却。
 * - 会话存活只由 `expiresAtMillis` 与后端的 401 决定，不受「记住账号和密码」开关影响。
 *
 * 所有方法都**不得抛异常**：存储不可用时按「没有会话」降级。
 */
interface SessionVault {

    /** 覆盖式保存会话（单槽位：应用同一时刻只维持一个中转站会话）。 */
    suspend fun save(session: LoginSession)

    /**
     * 读取已保存的会话。
     *
     * 实现**不判断是否过期**，过期判定由调用方负责。
     *
     * @return 会话；无内容、密钥不可用、密文被篡改或字段缺失时返回 null
     */
    suspend fun load(): LoginSession?

    /** 删除已保存的会话。 */
    suspend fun clear()
}
