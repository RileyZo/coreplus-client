package com.github.riley.coreplus.ui.schedule.list

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [fitCardContent] 的单元测试：卡片高度固定时，内容放不下按什么顺序让位。
 *
 * 用整数高度而不是真实文字测量，因此这些数字就是「一段的高度」的抽象：
 * 课程名一行 30、两行 60，地点 20，教师 / 分组 15，错峰 12，段间空隙 3。
 *
 * 让位顺序必须与技术设计文档 §6.7 表格里那套一致：
 * 教师 / 分组 → 课程名收成一行 → 错峰提醒 → 地点，课程名永不丢。
 */
class ScheduleCardFitTest {

    private val gap = 3

    private fun lines(
        locationPx: Int? = 20,
        infoPx: Int? = 15,
        staggeredPx: Int? = 12,
    ) = CardLines(
        nameOneLinePx = 30,
        nameTwoLinesPx = 60,
        locationPx = locationPx,
        infoPx = infoPx,
        staggeredPx = staggeredPx,
    )

    /** 全都要：60 + 3 段 ×（空隙 + 高度）= 60 + 23 + 18 + 15 = 116。 */
    @Test
    fun `should keep every segment when the card is tall enough`() {
        val fit = fitCardContent(lines(), availablePx = 116, lineGapPx = gap)

        assertEquals(2, fit.nameLines)
        assertTrue(fit.location)
        assertTrue(fit.info)
        assertTrue(fit.staggered)
    }

    /** 差 1 像素就得丢教师 / 分组：它是第一个让位的。 */
    @Test
    fun `should drop teacher and group first`() {
        val fit = fitCardContent(lines(), availablePx = 115, lineGapPx = gap)

        assertEquals(2, fit.nameLines)
        assertTrue(fit.location)
        assertFalse("信息组该先让位", fit.info)
        assertTrue("地点和错峰都还在", fit.staggered)
    }

    /** 两行课程名连地点都放不下时，先把课程名收成一行，而不是丢地点。 */
    @Test
    fun `should shrink the name to one line before touching location`() {
        // 收成一行后：30 + 23 + 15 = 68
        val fit = fitCardContent(lines(), availablePx = 68, lineGapPx = gap)

        assertEquals(1, fit.nameLines)
        assertTrue(fit.location)
        assertFalse(fit.info)
        assertTrue(fit.staggered)
    }

    /** 再紧一点轮到错峰提醒让位。 */
    @Test
    fun `should drop the staggered hint before the location`() {
        // 30 + 23 = 53
        val fit = fitCardContent(lines(), availablePx = 53, lineGapPx = gap)

        assertEquals(1, fit.nameLines)
        assertTrue(fit.location)
        assertFalse(fit.staggered)
    }

    /** 最后只剩课程名——但它永远至少占一行。 */
    @Test
    fun `should always keep the course name`() {
        val fit = fitCardContent(lines(), availablePx = 20, lineGapPx = gap)

        assertEquals("一行是底线", 1, fit.nameLines)
        assertFalse(fit.location)
        assertFalse(fit.info)
        assertFalse(fit.staggered)
    }

    /** 没有的那一段不该占一个行间距：地点为空时教师 / 分组能多留一档。 */
    @Test
    fun `absent segments should not consume the gap`() {
        // 60 + 18 + 15 = 93，若把缺失的地点也算成「空隙 + 0」就会多扣 3
        val fit = fitCardContent(lines(locationPx = null), availablePx = 93, lineGapPx = gap)

        assertEquals(2, fit.nameLines)
        assertTrue("没有地点也要留住教师 / 分组", fit.info)
        assertTrue(fit.staggered)
    }

    /** 只有课程名的课（无地点、无教师、无错峰）不受让位影响。 */
    @Test
    fun `bare course should fit whatever the height is`() {
        val fit = fitCardContent(
            lines(locationPx = null, infoPx = null, staggeredPx = null),
            availablePx = 60,
            lineGapPx = gap,
        )

        assertEquals(2, fit.nameLines)
    }
}
