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
}
