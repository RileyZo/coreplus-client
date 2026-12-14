package com.github.riley.coreplus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.github.riley.coreplus.ui.schedule.ScheduleScreen
import com.github.riley.coreplus.ui.theme.CoreTheme
import com.github.riley.coreplus.ui.theme.ThemeViewModel
import dagger.hilt.android.AndroidEntryPoint

/**
 * 应用唯一的 Activity。
 *
 * edge-to-edge：内容延伸到状态栏与导航栏下方，窗口 insets 由 `Scaffold` 与 `TopAppBar` 消费。
 * 显示模式（浅色 / 深色 / 跟随系统）是应用级状态，由挂在 Activity 上的 [ThemeViewModel] 持有。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val themeViewModel: ThemeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by themeViewModel.themeMode.collectAsState()
            CoreTheme(themeMode = themeMode) {
                ScheduleScreen()
            }
        }
    }
}
