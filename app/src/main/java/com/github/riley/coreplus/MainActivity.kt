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
 * 刻意不使用导航库：整个应用只有「课表」一个页面，登录、作息表、课程详情、
 * 学期起始日选择全部以对话框承载。用条件渲染代替导航图，
 * 少一层抽象也少一个依赖，等真的出现第二个页面再引入也不迟。
 *
 * [enableEdgeToEdge] 让内容延伸到状态栏与导航栏下方；
 * `Scaffold` 与 `TopAppBar` 会自行消费窗口 insets，因此不需要在这里额外加 padding。
 *
 * 显示模式（浅色 / 深色 / 跟随系统）在「更多设置」对话框里修改，但它作用于整个应用，
 * 所以由挂在 Activity 上的 [ThemeViewModel] 持有：偏好一变，下面的 `collectAsState`
 * 重抛，`CoreTheme` 重算配色，无需任何手动通知。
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
