package com.github.riley.coreplus.domain.schedule

import com.github.riley.coreplus.domain.model.BigSection
import com.github.riley.coreplus.domain.model.Section
import com.github.riley.coreplus.domain.model.TimeTable
import com.github.riley.coreplus.domain.model.TimeTableDefaults
import com.github.riley.coreplus.domain.model.TimeTableSeason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

/**
 * [TimeRulerBuilder.build] 契约：`staggeredTimes` 只平移并标记第 2 大节的 2-1 / 2-2 共四个时刻，
 * 其余小节逐字节不变；行序与 `label` 不受开关影响。
 */
class TimeRulerBuilderTest {

    /** 夏季默认作息表：5 个大节、每大节 2 小节，共 10 个小节。 */
    private val summer = TimeTableDefaults.summer

    private fun List<RulerSection>.byLabel(label: String): RulerSection =
        first { it.label == label }

    @Test
    fun `should expand every small section in big section order`() {
        val ruler = TimeRulerBuilder.build(summer, staggeredTimes = false)

        assertEquals(10, ruler.size)
        assertEquals(
            listOf(
                "1-1", "1-2",
                "2-1", "2-2",
                "3-1", "3-2",
                "4-1", "4-2",
                "5-1", "5-2",
            ),
            ruler.map { it.label },
        )
    }

    @Test
    fun `should keep original times and clear the staggered flag when the toggle is off`() {
        val ruler = TimeRulerBuilder.build(summer, staggeredTimes = false)

        assertTrue("开关关闭时不应有任何错峰行", ruler.none { it.staggered })
        assertEquals(LocalTime.of(10, 10), ruler.byLabel("2-1").startTime)
        assertEquals(LocalTime.of(10, 55), ruler.byLabel("2-1").endTime)
        assertEquals(LocalTime.of(11, 5), ruler.byLabel("2-2").startTime)
        assertEquals(LocalTime.of(11, 50), ruler.byLabel("2-2").endTime)
    }

    @Test
    fun `should shift the four times of 2-1 and 2-2 and flag them when the toggle is on`() {
        val ruler = TimeRulerBuilder.build(summer, staggeredTimes = true)

        val first = ruler.byLabel("2-1")
        assertEquals(LocalTime.of(10, 25), first.startTime)
        assertEquals(LocalTime.of(11, 10), first.endTime)
        assertTrue(first.staggered)

        val second = ruler.byLabel("2-2")
        assertEquals(LocalTime.of(11, 20), second.startTime)
        assertEquals(LocalTime.of(12, 5), second.endTime)
        assertTrue(second.staggered)
    }

    @Test
    fun `should leave every other section untouched when the toggle is on`() {
        val off = TimeRulerBuilder.build(summer, staggeredTimes = false).associateBy { it.label }
        val on = TimeRulerBuilder.build(summer, staggeredTimes = true)
        val untouchedLabels = listOf("1-1", "1-2", "3-1", "3-2", "4-1", "4-2", "5-1", "5-2")

        untouchedLabels.forEach { label ->
            val moved = on.byLabel(label)
            val baseline = off.getValue(label)
            assertFalse("$label 不应被标成错峰", moved.staggered)
            assertEquals("$label 开始时间不应变化", baseline.startTime, moved.startTime)
            assertEquals("$label 结束时间不应变化", baseline.endTime, moved.endTime)
        }
    }

    @Test
    fun `should not change the row order or labels when the toggle is on`() {
        val off = TimeRulerBuilder.build(summer, staggeredTimes = false)
        val on = TimeRulerBuilder.build(summer, staggeredTimes = true)

        assertEquals(off.map { it.label }, on.map { it.label })
        assertEquals(
            off.map { it.bigSectionIndex to it.sectionIndex },
            on.map { it.bigSectionIndex to it.sectionIndex },
        )
    }

    @Test
    fun `should sort big sections ascending even when the timetable is out of order`() {
        // 行序必须按大节号升序（午休 / 晚休插入依赖小节下标）。
        val shuffled = TimeTable(
            season = TimeTableSeason.SUMMER,
            bigSections = listOf(
                summer.bigSection(3)!!,
                summer.bigSection(1)!!,
                summer.bigSection(2)!!,
            ),
        )

        val ruler = TimeRulerBuilder.build(shuffled, staggeredTimes = true)

        assertEquals(listOf(1, 1, 2, 2, 3, 3), ruler.map { it.bigSectionIndex })
        assertEquals(listOf("1-1", "1-2", "2-1", "2-2", "3-1", "3-2"), ruler.map { it.label })
        assertTrue(ruler.byLabel("2-2").staggered)
        assertFalse(ruler.byLabel("3-1").staggered)
    }

    @Test
    fun `should return an empty list when the timetable has no big sections`() {
        val empty = TimeTable(season = TimeTableSeason.WINTER, bigSections = emptyList())

        assertTrue(TimeRulerBuilder.build(empty, staggeredTimes = true).isEmpty())
    }

    @Test
    fun `should handle a big section with a single small section`() {
        // 允许一个大节只有一个小节：不得丢行或串号。
        val single = TimeTable(
            season = TimeTableSeason.SUMMER,
            bigSections = listOf(
                BigSection(
                    index = 2,
                    sections = listOf(
                        Section(
                            index = 1,
                            startTime = LocalTime.of(10, 10),
                            endTime = LocalTime.of(10, 55),
                        ),
                    ),
                ),
            ),
        )

        val ruler = TimeRulerBuilder.build(single, staggeredTimes = true)

        assertEquals(1, ruler.size)
        assertEquals("2-1", ruler[0].label)
        assertEquals(LocalTime.of(10, 25), ruler[0].startTime)
        assertEquals(LocalTime.of(11, 10), ruler[0].endTime)
        assertTrue(ruler[0].staggered)
    }
}
