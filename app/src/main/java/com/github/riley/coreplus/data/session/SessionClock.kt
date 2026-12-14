package com.github.riley.coreplus.data.session

import com.github.riley.coreplus.domain.time.SessionClock
import javax.inject.Inject
import javax.inject.Singleton

/** [SessionClock] 的生产实现：墙钟 `System.currentTimeMillis()`。 */
@Singleton
class SystemSessionClock @Inject constructor() : SessionClock {

    override fun nowMillis(): Long = System.currentTimeMillis()
}
