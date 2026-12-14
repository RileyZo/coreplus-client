package com.github.riley.coreplus.domain.repository

import com.github.riley.coreplus.domain.model.ScheduleBackground
import com.github.riley.coreplus.domain.model.ScheduleLayout
import com.github.riley.coreplus.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** 轻量用户偏好仓库，与课表数据、作息表数据分开管理。 */
interface SettingsRepository {

    /** 课表布局（表格 / 列表）。 */
    val layout: Flow<ScheduleLayout>

    /** 是否在课表中显示周末两列。 */
    val showWeekend: Flow<Boolean>

    /**
     * 显示模式（浅色 / 深色 / 跟随系统）；默认跟随系统。
     *
     * 作用于整个应用的配色；用户手动选定后不再随系统设置变化。
     */
    val themeMode: Flow<ThemeMode>

    /**
     * 课表背景模式（纯色 / 图片）；默认纯色。
     *
     * 只承载模式枚举，图片本体不在本键；切回纯色不删图。
     */
    val backgroundMode: Flow<ScheduleBackground>

    /**
     * 背景图片的「浓度」（0~1）；默认 0.6。
     *
     * 只调图片上方的全局纱罩，课程块等元素的 alpha 不随它变。
     */
    val backgroundDensity: Flow<Float>

    /**
     * 是否启用「错峰时间」显示。
     *
     * 只影响左侧时间轴（第 2 大节的时刻延后并改为提醒色），课程块上的「错峰下课」标签不受它控制。
     */
    val staggeredTimes: Flow<Boolean>

    /**
     * 用户手动指定的学期第一周星期一。
     *
     * 为 null 表示**未设置**，此时由 [com.github.riley.coreplus.domain.term.TermStartInference] 实时推断。
     * 刷新与清缓存不会清除它。
     */
    val termStartDate: Flow<LocalDate?>

    /** 是否已经就「设置学期开始日期」提示过用户。 */
    val termStartPrompted: Flow<Boolean>

    /**
     * 是否「记住账号和密码」；默认关闭。
     *
     * 只有开关本身，凭据本体由 [CredentialVault] 加密保管。
     */
    val rememberLogin: Flow<Boolean>

    suspend fun setLayout(layout: ScheduleLayout)

    suspend fun setShowWeekend(showWeekend: Boolean)

    suspend fun setStaggeredTimes(enabled: Boolean)

    suspend fun setThemeMode(mode: ThemeMode)

    suspend fun setBackgroundMode(mode: ScheduleBackground)

    /** 设定背景浓度；实现方负责裁剪到 0~1。 */
    suspend fun setBackgroundDensity(density: Float)

    /** 设置学期起始日；传 null 表示恢复自动推断。 */
    suspend fun setTermStartDate(date: LocalDate?)

    suspend fun markTermStartPrompted()

    /**
     * 设定「记住账号和密码」开关。只写偏好，不碰凭据。
     *
     * **关闭开关时调用方必须跟着调 [CredentialVault.clear]**。
     */
    suspend fun setRememberLogin(enabled: Boolean)
}
