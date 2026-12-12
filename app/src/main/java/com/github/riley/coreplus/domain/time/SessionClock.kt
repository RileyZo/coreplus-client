package com.github.riley.coreplus.domain.time

/**
 * 会话与冷却计算所用的「现在」。
 *
 * 领域层定义的**端口**：会话过期判定、冷却截止时刻换算、确认窗口的倒计时全都依赖
 * 「现在」，直接到处调 `System.currentTimeMillis()` 会让这些断言变成
 * 「拿墙上时钟和另一个墙上时钟比」的脆弱测试。实现见
 * [com.github.riley.coreplus.data.session.SystemSessionClock]；
 * 单元测试注入一个可推进的假时钟，即可精确断言「冷却还剩 37 秒」这类结果。
 *
 * 之所以放在领域层而不是数据层：使用方跨了三层的
 * （`AuthRepositoryImpl` 写、`BackendSessionManager` 记账、`ScheduleViewModel` 倒数），
 * 让 UI 去 import 一个 `data.*` 类型才是真正的分层问题。
 *
 * ## 为什么用墙钟而不是 `elapsedRealtime`
 *
 * 会话截止时刻要**跨进程重启仍然有效**（这正是持久化会话的目的），
 * 而 `elapsedRealtime` 是相对开机时刻的，写进磁盘再读出来毫无意义。
 * 代价是用户改系统时间会让本地倒计时偏移——可接受，因为服务端才是冷却的权威：
 * 真撞上冷却时会收到 `429 + Retry-After`，`BackendSessionManager.noteFetchOutcome` 据此修正。
 */
fun interface SessionClock {

    /** 当前墙上时钟，epoch 毫秒。 */
    fun nowMillis(): Long
}