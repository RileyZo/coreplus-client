package com.github.riley.coreplus.domain.model

/**
 * 课表数据获取的来源选择。
 *
 * 用户在「刷新课表」对话框中选择一种方式，随后整个登录 + 拉取流程均使用该来源。
 */
enum class DataSourceType {

    /** 经 CorePlus 后端中转：无需校园网，后端代提交登录信息并下发 Bearer token。 */
    BACKEND,

    /** 直连学校教务系统：需校园网，登录信息直接提交学校服务器，学校以 Cookie 维持会话。 */
    SCHOOL_DIRECT,

    /**
     * 后端公共课表缓存池：**无需登录**、无需校园网，读取他人共享进池的班级课表。
     * 新鲜度取决于最近是否有人刷新，跨学期整体作废。
     * 不走登录流程：选定后直接浏览班级列表，点选即导入。
     */
    PUBLIC_POOL,
}
