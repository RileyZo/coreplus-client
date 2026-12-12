package com.github.riley.coreplus.ui.common

import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.floor

/**
 * 界面文案用的日期时间格式。
 *
 * 集中在一处，避免各个 Composable 里散落 `DateTimeFormatter.ofPattern(...)`
 * ——那个调用不便宜，且格式容易写得不一致。
 */
object Formatting {

    /** 完整日期，如 `2026年8月31日`。用于学期开始日期。 */
    val FULL_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日")

    /** 时刻，如 `08:00`。作息表编辑与课程块时间线都用它。 */
    val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** 带日期的时刻，如 `12月7日 19:46`。公共池「数据更新于」用它。 */
    val MONTH_DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")
}

/**
 * 把带偏移的时间戳按本机时区格式化为 `12月7日 19:46`。
 *
 * 服务端下发的是东八区时刻（如 `2026-12-07T19:46:16.46+08:00`），
 * 先转到设备时区再格式化，避免用户在非东八区时看到「未来的更新时间」。
 */
fun OffsetDateTime.displayLocal(): String =
    atZoneSameInstant(ZoneId.systemDefault()).format(Formatting.MONTH_DAY_TIME)

/** 格式化为 `2026年8月31日`。 */
fun LocalDate.display(): String = format(Formatting.FULL_DATE)

/** 格式化为 `08:00`。 */
fun LocalTime.display(): String = format(Formatting.TIME)

/**
 * 学分 / 绩点等数值的展示：整数值去掉小数位（`3.0` → `3`），
 * 非整数原样保留（`2.46` → `2.46`）。上游学分可能带 0.5，不能一律取整。
 */
fun Double.display(): String =
    if (isFinite() && this == floor(this)) toLong().toString() else toString()


