package com.github.riley.coreplus.ui.theme

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.riley.coreplus.domain.model.ThemeMode
import com.github.riley.coreplus.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 应用外观（显示模式）的状态。
 *
 * 之所以单独一个 ViewModel 而不是塞进 `ScheduleViewModel`：显示模式作用于**整个应用**的
 * 配色，`MainActivity` 在渲染 `CoreTheme` 时就要拿到它，而课表状态只在课表页有意义。
 * 两者都依赖同一个单例 [SettingsRepository]，因此写入方与读取方看到的一定是同一份数据。
 */
@HiltViewModel
class ThemeViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    /**
     * 当前显示模式。
     *
     * 用 `Eagerly` 而不是 `WhileSubscribed`：本 ViewModel 与 Activity 同生命周期，
     * 若等第一帧才开始订阅，首帧会先按默认的 [ThemeMode.SYSTEM] 渲染、随后才跳到用户存的值，
     * 深色偏好下就是闪一下白。Eagerly 让值在第一帧之前就位。
     */
    val themeMode: StateFlow<ThemeMode> = settingsRepository.themeMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    /** 选定显示模式并持久化。Flow 随即重新发射，配色立即重算。 */
    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }
}
