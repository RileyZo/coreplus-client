package com.github.riley.coreplus.data.local

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.github.riley.coreplus.domain.model.ScheduleBackground
import com.github.riley.coreplus.domain.model.ScheduleLayout
import com.github.riley.coreplus.domain.model.ThemeMode
import com.github.riley.coreplus.domain.model.TimeTableDefaults
import com.github.riley.coreplus.domain.model.TimeTableSeason
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton

/** 设置文件的顶层委托。DataStore 要求每个文件只能有一个 `DataStore` 实例，故必须是顶层属性。 */
private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * 轻量用户偏好的持久化存储。
 *
 * 技术设计文档 §7 要求「当前作息表的选择需持久化存储，重启后恢复」。
 * 学期开始日期与布局选择同样是「小到一个键、但必须跨启动保留」的数据，因此一并放这里；
 * 结构化数据（课表、作息表内容）仍按文档 §3 走内部存储的 JSON 文件。
 *
 * 所有读取都做了容错：DataStore 抛 [IOException]（磁盘异常）时回退到 [emptyPreferences]，
 * 单个键的值无法解析时回退到默认值。偏好丢失不该让应用起不来。
 */
@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /**
     * 季节未设置时的兜底值：按当前月份推断（5~10 月为夏季，其余为冬季）。
     *
     * 在构造时算一次而不是每次读 Flow 时算，避免跨月份时同一进程内取值发生跳变。
     */
    private val fallbackSeason: TimeTableSeason = TimeTableDefaults.defaultSeason(LocalDate.now())

    private val preferences: Flow<Preferences> =
        context.settingsDataStore.data.catch { throwable ->
            // DataStore 在损坏或磁盘异常时会抛 IOException；这里降级为「全部用默认值」
            if (throwable is IOException) {
                Log.w(TAG, "读取设置失败，本次使用默认值", throwable)
                emit(emptyPreferences())
            } else {
                throw throwable
            }
        }

    /** 当前选中的作息表季节。 */
    val selectedSeason: Flow<TimeTableSeason> = preferences.map { prefs ->
        prefs[Keys.SELECTED_SEASON]?.let { name ->
            TimeTableSeason.entries.firstOrNull { it.name == name }
        } ?: fallbackSeason
    }

    /** 课表布局。 */
    val layout: Flow<ScheduleLayout> = preferences.map { prefs ->
        ScheduleLayout.fromName(prefs[Keys.SELECTED_LAYOUT])
    }

    /** 用户手动设置的学期第一周星期一；null 表示未设置，由 `TermStartInference` 推断。 */
    val termStartDate: Flow<LocalDate?> = preferences.map { prefs ->
        prefs[Keys.TERM_START_DATE]?.let { raw ->
            try {
                LocalDate.parse(raw)
            } catch (e: DateTimeParseException) {
                Log.w(TAG, "学期开始日期 \"$raw\" 无法解析，按未设置处理", e)
                null
            }
        }
    }

    /** 是否已经提示过用户设置学期开始日期。 */
    val termStartPrompted: Flow<Boolean> = preferences.map { prefs ->
        prefs[Keys.TERM_START_PROMPTED] ?: false
    }

    /** 是否在课表中显示周末两列；默认显示。 */
    val showWeekend: Flow<Boolean> = preferences.map { prefs ->
        prefs[Keys.SHOW_WEEKEND] ?: true
    }

    /** 显示模式（浅色 / 深色 / 跟随系统）；默认跟随系统。 */
    val themeMode: Flow<ThemeMode> = preferences.map { prefs ->
        ThemeMode.fromName(prefs[Keys.THEME_MODE])
    }

    /**
     * 课表背景模式（纯色 / 图片）；默认纯色。
     *
     * 只存模式枚举，图片本体在 `BackgroundImageStore` 的内部存储文件里：
     * 选图返回的 Uri 授权是临时的，存 Uri 重启后就读不到，复制一份才可靠。
     */
    val backgroundMode: Flow<ScheduleBackground> = preferences.map { prefs ->
        ScheduleBackground.fromName(prefs[Keys.SCHEDULE_BACKGROUND])
    }

    /**
     * 背景图片的「浓度」（0~1，越大图片越鲜艳）；默认 0.6。
     *
     * 只影响图片上方的全局纱罩透明度，课程块等元素的 alpha 不随它变——
     * 文字对比度是底线，浓度只决定图片的鲜艳程度。越界值裁剪回合法区间。
     */
    val backgroundDensity: Flow<Float> = preferences.map { prefs ->
        (prefs[Keys.SCHEDULE_BACKGROUND_DENSITY] ?: DEFAULT_BACKGROUND_DENSITY).coerceIn(0f, 1f)
    }

    /**
     * 是否启用「错峰时间」显示；默认关闭。
     *
     * 开启后左侧时间轴 2-1 / 2-2 的四个时刻整体延后
     * [com.github.riley.coreplus.domain.schedule.StaggeredDismissal.DELAY_MINUTES] 分钟并改用提醒色。
     * 课程块上的「错峰下课」标签**不受**本开关影响，始终显示。
     */
    val staggeredTimes: Flow<Boolean> = preferences.map { prefs ->
        prefs[Keys.STAGGERED_TIMES] ?: false
    }

    /**
     * 是否「记住账号和密码」；**默认关闭**。
     *
     * 这里只持久化一个布尔开关。学号与密码本身走
     * [com.github.riley.coreplus.domain.repository.CredentialVault]（Keystore 加密的独立文件），不与普通偏好混存：
     * 既便于从备份里排除，也让「清除」只需删一个文件。
     */
    val rememberLogin: Flow<Boolean> = preferences.map { prefs ->
        prefs[Keys.REMEMBER_LOGIN] ?: false
    }

    suspend fun setSelectedSeason(season: TimeTableSeason) {
        edit { it[Keys.SELECTED_SEASON] = season.name }
    }

    suspend fun setLayout(layout: ScheduleLayout) {
        edit { it[Keys.SELECTED_LAYOUT] = layout.name }
    }

    /** 传 null 表示清除，恢复自动推断。 */
    suspend fun setTermStartDate(date: LocalDate?) {
        edit { prefs ->
            if (date == null) prefs.remove(Keys.TERM_START_DATE)
            else prefs[Keys.TERM_START_DATE] = date.toString()
        }
    }

    suspend fun setTermStartPrompted(prompted: Boolean) {
        edit { it[Keys.TERM_START_PROMPTED] = prompted }
    }

    suspend fun setShowWeekend(showWeekend: Boolean) {
        edit { it[Keys.SHOW_WEEKEND] = showWeekend }
    }

    suspend fun setStaggeredTimes(enabled: Boolean) {
        edit { it[Keys.STAGGERED_TIMES] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setBackgroundMode(mode: ScheduleBackground) {
        edit { it[Keys.SCHEDULE_BACKGROUND] = mode.name }
    }

    /** 写入前裁剪到 0~1：滑条之外的调用方也不该把非法值落盘。 */
    suspend fun setBackgroundDensity(density: Float) {
        edit { it[Keys.SCHEDULE_BACKGROUND_DENSITY] = density.coerceIn(0f, 1f) }
    }

    suspend fun setRememberLogin(enabled: Boolean) {
        edit { it[Keys.REMEMBER_LOGIN] = enabled }
    }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        runCatching { context.settingsDataStore.edit(block) }
            .onFailure { Log.w(TAG, "写入设置失败", it) }
    }

    private object Keys {
        val SELECTED_SEASON = stringPreferencesKey("selected_season")
        val SELECTED_LAYOUT = stringPreferencesKey("selected_layout")
        val TERM_START_DATE = stringPreferencesKey("term_start_date")
        val TERM_START_PROMPTED = booleanPreferencesKey("term_start_prompted")
        val SHOW_WEEKEND = booleanPreferencesKey("show_weekend")
        val STAGGERED_TIMES = booleanPreferencesKey("staggered_times")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val REMEMBER_LOGIN = booleanPreferencesKey("remember_login")
        val SCHEDULE_BACKGROUND = stringPreferencesKey("schedule_background")
        val SCHEDULE_BACKGROUND_DENSITY = floatPreferencesKey("schedule_background_density")
    }

    private companion object {
        const val TAG = "SettingsDataStore"

        /** 背景浓度默认值：对应纱罩 α≈0.18，花图不闹、素图仍有存在感。 */
        const val DEFAULT_BACKGROUND_DENSITY = 0.6f
    }
}
