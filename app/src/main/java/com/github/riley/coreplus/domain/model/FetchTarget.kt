package com.github.riley.coreplus.domain.model

/**
 * 一次「需要登录才能获取」的数据目标。
 *
 * 刷新冷却**按目标独立计时**，判断「现在能不能拉」必须带上目标。
 * 新增目标须同步 [LoginSession] 的冷却字段映射与
 * [com.github.riley.coreplus.data.remote.dto.LoginResponseDto] 的冷却字段。
 */
enum class FetchTarget {
    /** 整学期课表，对应 `GET /schedule`。 */
    SCHEDULE,

    /** 成绩，对应 `GET /grades`。 */
    GRADES,
}