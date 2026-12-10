package com.github.riley.coreplus.domain.model

/**
 * 课表数据获取的来源选择。
 *
 * 用户在「刷新课表」对话框中选择一种方式，随后整个登录 + 拉取流程均使用该来源。
 */
enum class DataSourceType {

    /**
     * 通过 CorePlus 后端中转。
     *
     * 不需要连接校园网，登录信息由后端代为提交给学校教务系统，
     * 后端下发 Bearer token 供客户端拉取课表。
     */
    BACKEND,

    /**
     * 直连学校教务系统。
     *
     * 需要连接校园网，登录信息直接提交给学校服务器，
     * 学校以 Cookie 维持会话。
     */
    SCHOOL_DIRECT,

    /**
     * 后端公共课表缓存池。
     *
     * 与另外两种来源的根本差异：**无需登录**、无需校园网。读取的是其他同学
     * 成功拉取后按班级共享进池的课表（`GET /schedule/pool` 列班级，
     * `GET /schedule/pool/{key}` 取正文），因此拿到的是**别人的班级课表**，
     * 且新鲜度取决于最近是否有人刷新过（跨学期会整体作废）。
     *
     * 该来源不走登录流程：选定后直接浏览班级列表，点选即导入。
     */
    PUBLIC_POOL,
}
