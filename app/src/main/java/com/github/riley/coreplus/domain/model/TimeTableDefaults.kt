package com.github.riley.coreplus.domain.model

import java.time.LocalDate
import java.time.LocalTime

/**
 * 内置的两套默认作息时间表（夏季 / 冬季）。
 *
 * 「恢复默认」时回退到此处的定义；用户修改只影响持久化后的副本，不改动这里。
 *
 * > 技术设计文档未给出具体时间，下表为常见大学作息（5 个大节、每节 2 小节），需按实际校历调整。
 */
object TimeTableDefaults {

    /** 夏季作息表。 */
    val summer: TimeTable = TimeTable(
        season = TimeTableSeason.SUMMER,
        bigSections = listOf(
            bigSection(1, "08:10" to "08:55", "09:05" to "09:50"),
            bigSection(2, "10:10" to "10:55", "11:05" to "11:50"),
            bigSection(3, "14:30" to "15:15", "15:25" to "16:10"),
            bigSection(4, "16:25" to "17:10", "17:20" to "18:05"),
            bigSection(5, "20:05" to "20:50", "21:00" to "21:45"),
        ),
    )

    /** 冬季作息表。 */
    val winter: TimeTable = TimeTable(
        season = TimeTableSeason.WINTER,
        bigSections = listOf(
            bigSection(1, "08:10" to "08:55", "09:05" to "09:50"),
            bigSection(2, "10:10" to "10:55", "11:05" to "11:50"),
            bigSection(3, "14:30" to "15:15", "15:25" to "16:10"),
            bigSection(4, "16:25" to "17:10", "17:20" to "18:05"),
            bigSection(5, "20:05" to "20:50", "21:00" to "21:45"),
        ),
    )

    /** 两套内置作息表。 */
    val all: List<TimeTable> = listOf(summer, winter)

    /** 取指定季节的默认作息表。 */
    fun of(season: TimeTableSeason): TimeTable = when (season) {
        TimeTableSeason.SUMMER -> summer
        TimeTableSeason.WINTER -> winter
    }

    /**
     * 按月份推断首次使用时应选中哪一套作息表。
     *
     * 5~10 月为夏季，11~4 月为冬季。仅用于「用户从未选过」时的兜底；
     * 一旦用户手动切换，以持久化的选择为准。
     */
    fun defaultSeason(today: LocalDate): TimeTableSeason =
        if (today.monthValue in SUMMER_MONTHS) TimeTableSeason.SUMMER else TimeTableSeason.WINTER

    /** 夏季作息适用的月份。 */
    private val SUMMER_MONTHS = 5..10
}

/** 由「开始-结束」时间段构造一个大节，小节序号按传入顺序从 1 开始。 */
private fun bigSection(index: Int, vararg ranges: Pair<String, String>): BigSection =
    BigSection(
        index = index,
        sections = ranges.mapIndexed { i, (start, end) ->
            Section(index = i + 1, startTime = LocalTime.parse(start), endTime = LocalTime.parse(end))
        },
    )
