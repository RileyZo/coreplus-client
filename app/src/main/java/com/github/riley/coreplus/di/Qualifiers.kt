package com.github.riley.coreplus.di

import javax.inject.Qualifier

/** 注入 [kotlinx.coroutines.Dispatchers.IO]，用于磁盘读写与阻塞调用；数据源须带此限定符。 */
@Retention(AnnotationRetention.BINARY)
@Qualifier
annotation class IoDispatcher

/** 注入 [kotlinx.coroutines.Dispatchers.Default]，用于 CPU 密集的课表构建等计算。 */
@Retention(AnnotationRetention.BINARY)
@Qualifier
annotation class DefaultDispatcher

/** 注入应用统一使用的 [kotlinx.serialization.json.Json] 实例。 */
@Retention(AnnotationRetention.BINARY)
@Qualifier
annotation class ApplicationJson

/** 注入 CorePlus 后端专用 [io.ktor.client.HttpClient]（Bearer token 认证）。 */
@Retention(AnnotationRetention.BINARY)
@Qualifier
annotation class CorePlusHttpClient

/**
 * 注入学校教务系统专用 [io.ktor.client.HttpClient]：启用 CookieJar 自动管理 Cookie，
 * 学校侧独立超时配置，日志排除登录路径。
 */
@Retention(AnnotationRetention.BINARY)
@Qualifier
annotation class SchoolHttpClient
