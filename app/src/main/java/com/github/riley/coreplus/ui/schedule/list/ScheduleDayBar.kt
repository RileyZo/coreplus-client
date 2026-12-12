package com.github.riley.coreplus.ui.schedule.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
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
 * 列表布局顶栏下方的那一行：**日期 + 星期**（技术设计文档 §6.1）。
 *
 * 列表一次只看一天，所以星期必须有个显式入口。这里做成 `TextButton` + 下拉菜单：
 * 直接点选目标日，比「一直往后翻」快，也不会像左右箭头那样在周末被夹住。
 * 菜单只列 [visibleDays]，因此关掉「显示周末」后周六周日根本不出现。
 *
 * 默认定位到今天由 [com.github.riley.coreplus.domain.schedule.DaySelection] 决定，
 * 本组件只负责把已经算好的 [day] 画出来、并把用户的选择交回 ViewModel。
 *
 * 「今天」靠 [todayInWeek] 一个口径驱动：选中的就是今天时按钮加粗标主色并挂上「今天」标签，
 * 下拉菜单里今天那一项也标主色，于是翻到别的星期后仍能一眼看到「回到今天」在哪。
 *
 * 右端顺带放了作息表入口（§6.4 要求入口在顶部）：表格布局里它长在行头左上角，
 * 列表没有那个位置，不收在这里就没法切换夏 / 冬作息了。
 *
 * @param day 当前显示的那一天
 * @param visibleDays 可选的星期列表（受「显示周末」开关影响），顺序周一起
 * @param date 那一天对应的日期；所显示的周不在缓存里时为 null，此时只标星期
 * @param todayInWeek 所显示那一周里「今天」是星期几；那一周不含今天（翻到别的周、
 *   或拿不到学期起始日）时为 null，此时不标任何「今天」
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
    // 当前选中的正好是今天：按钮加粗标主色，右边再挂一个「今天」标签
    val isToday = day == todayInWeek

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            // 图片模式下整行垫一条半透明 surface：日期 / 星期文字直接压在图片上会不可读；
            // 垫底在 padding 之前，窄条因此横跨整行；纯色模式下原样返回（零回归）
            .scheduleBackgroundScrim()
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
    ) {
        // 时间表切换按钮
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable(onClick = onOpenTimeTable)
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
                                // 今天对应的星期标为主色，下拉里一眼就能找到「回到今天」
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
