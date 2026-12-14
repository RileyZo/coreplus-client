package com.github.riley.coreplus.domain.time

/** 会话与冷却计算所用的「现在」。 */
fun interface SessionClock {

    /** 当前墙上时钟，epoch 毫秒。 */
    fun nowMillis(): Long
}
