package com.github.riley.coreplus.domain.model

/**
 * 一次「需要登录才能获取」的数据目标。
 *
 * 后端的刷新冷却是**按数据类型独立计时**的（中转站 API 变更说明 §1）：
 * 刚拉过课表不会把成绩锁在冷却里，反之亦然。因此凡是要回答
 * 「现在能不能拉」的地方，都必须带上是哪个目标。
 *
 * 本枚举同时是拉取确认窗口的参数化维度：课表与成绩共用同一个对话框、
 * 同一套会话与冷却逻辑，只有文案与真正发起的请求不同。
 *
 * 新增目标时的两处必改点（都有编译器兜底）：
 * - [com.github.riley.coreplus.domain.model.LoginSession] 的冷却字段映射
 * - [com.github.riley.coreplus.data.remote.dto.LoginResponseDto] 的冷却字段
 */
enum class FetchTarget {
    /** 整学期课表，对应 `GET /schedule`。 */
    SCHEDULE,

    /** 成绩，对应 `GET /grades`。客户端尚未实现拉取，但冷却与会话已按此预留。 */
    GRADES,
}