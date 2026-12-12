package com.github.riley.coreplus.data.session

import com.github.riley.coreplus.domain.time.SessionClock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [SessionClock] 的生产实现。
 *
 * 为什么用墙钟而不是 `elapsedRealtime`、为什么这个端口要由领域层定义，见
 * [SessionClock] 的文档。
 *
 * 单元测试注入一个可推进的假时钟，因此本类不需要自己的测试。
 */
@Singleton
class SystemSessionClock @Inject constructor() : SessionClock {

    override fun nowMillis(): Long = System.currentTimeMillis()
}