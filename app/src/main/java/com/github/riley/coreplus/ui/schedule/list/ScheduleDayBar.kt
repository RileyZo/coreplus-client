package com.github.riley.coreplus.ui.schedule.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.ui.common.display
import com.github.riley.coreplus.ui.schedule.scheduleBackgroundScrim
import java.time.LocalDate

/**
 * 列表布局顶栏下方的一行：**日期 + 星期**，右端为作息表切换入口。
 *
 * 星期入口是 `TextButton` + 下拉菜单，菜单只列 [visibleDays]：关掉「显示周末」后周六周日不出现。
 * 本组件只画算好的 [day]，并把用户的选择交回 ViewModel。
 *
 * 「今天」以 [todayInWeek] 为唯一口径：选中日即今天时按钮加粗标主色并挂「今天」标签，
 * 下拉菜单里今天那一项同样标主色。
 *
 * @param day 当前显示的那一天
 * @param visibleDays 可选的星期列表（受「显示周末」开关影响），顺序周一起
 * @param date 那一天对应的日期；所显示的周不在缓存里时为 null，此时只标星期
 * @param todayInWeek 所显示那一周里「今天」是星期几；那一周不含今天时为 null，此时不标任何「今天」
 * @param seasonLabel 当前作息表季节，如「春夏季」
 * @param onSelectDay 用户在下拉里选定星期
 * @param onOpenTimeTable 点击作息表入口
 */
@Composable
fun ScheduleDayBar(
    day: Weekday,
    visibleDays: List<Weekday>,
    date: LocalDate?,
    todayInWeek: Weekday?,
    seasonLabel: String,
    onSelectDay: (Weekday) -> Unit,
    onOpenTimeTable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val switchDayDescription = stringResource(R.string.schedule_select_day)
    val isToday = day == todayInWeek

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(2.dp)
            .scheduleBackgroundScrim()
//            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clickable(onClick = onOpenTimeTable)
                .padding(4.dp)
        ){
            Text(
                text = seasonLabel,
                style = MaterialTheme.typography.labelMedium
            )
            Icon(
                painter = painterResource(R.drawable.ic_caretdown),
                contentDescription = stringResource(R.string.schedule_time_table),
                modifier = Modifier.size(16.dp)
            )
        }

        date?.let {
            Text(
                text = it.display(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp),
            )
        }

        if (isToday) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Text(
                    text = stringResource(R.string.schedule_today_badge),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }

        Spacer(Modifier.weight(1f))

        Box {
            TextButton(onClick = { menuExpanded = true }) {
                Text(
                    text = day.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    color = if (isToday) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Icon(
                    painter = painterResource(R.drawable.ic_caretdown),
                    contentDescription = switchDayDescription,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(16.dp),
                )
            }

            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                visibleDays.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = option.label,
                                color = if (option == todayInWeek) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.Unspecified
                                },
                            )
                        },
                        trailingIcon = {
                            if (option == day) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                        onClick = {
                            menuExpanded = false
                            onSelectDay(option)
                        },
                    )
                }
            }
        }
    }
}
