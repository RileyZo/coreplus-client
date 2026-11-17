package com.github.riley.coreplus.ui.schedule.table

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [splitCourseName] 的单元测试。
 *
 * 重点是「括号不能被劈成两半」：`形势与政策（五）` 过去会被切成 `策（` / `五）`，
 * 现在必须整组留在同一行。同时覆盖英数串、避头标点、超长片段兜底等场景。
 */
class CourseBlockTextTest {

    @Test
    fun `should keep bracket group on one line`() {
        // 核心回归用例：括号组 (五) 是一个整体，绝不出现 "策(" / "五)"
        val result = splitCourseName("形势与政策(五)")

        assertEquals(listOf("形势", "与政", "策", "(五)"), result)
    }

    @Test
    fun `should convert full width parentheses to half width`() {
        // 全角（五）先转半角，宽度从 9 格降到 8 格，断行结果与半角输入一致
        val fullWidth = splitCourseName("形势与政策（五）")
        val halfWidth = splitCourseName("形势与政策(五)")

        assertEquals(halfWidth, fullWidth)
        assertEquals(listOf("形势", "与政", "策", "(五)"), fullWidth)
    }

    @Test
    fun `should never split a latin run`() {
        // Java 是原子片段，不会退化成 Ja / va
        val result = splitCourseName("Java程序设计")

        assertEquals(listOf("Java", "程序", "设计"), result)
    }

    @Test
    fun `should pack half width glyphs by width not by char count`() {
        // C、+ 各占半格，三格装得下 "C++"，后面才是两个汉字一行
        val result = splitCourseName("C++程序设计")

        assertEquals(listOf("C++", "程序", "设计"), result)
    }

    @Test
    fun `should keep multiple bracket groups intact`() {
        val result = splitCourseName("实验(一)报告")

        assertEquals(listOf("实验", "(一)", "报告"), result)
    }

    @Test
    fun `should not start a line with tail punctuation`() {
        // 「。」属于避头标点，必须跟在前一个字后面
        val result = splitCourseName("马克思主义基本原理。")

        assertEquals(listOf("马克", "思主", "义基", "本原", "理。"), result)
    }

    @Test
    fun `should not leave an unmatched opening paren at line end`() {
        // 数据脏（缺右括号）时，开括号也要和后面的内容待在同一行
        val result = splitCourseName("形势与政策(五")

        assertEquals(listOf("形势", "与政", "策", "(五"), result)
    }

    @Test
    fun `should chunk a group wider than one line`() {
        // 单个超长英文单词装不进 2 格，按字符均分兜底，且每行都不超宽
        val result = splitCourseName("Internationalization")

        assertEquals(listOf("Inte", "rnat", "iona", "liza", "tion"), result)
    }

    @Test
    fun `should fall back to char chunking when a bracket group overflows`() {
        // (篮球) 有 3 格宽，一行放不下；退化成均分，至少不会溢出被裁
        val result = splitCourseName("体育(篮球)")

        assertEquals(listOf("体育", "(篮", "球)"), result)
    }

    @Test
    fun `should keep short names as single lines`() {
        assertEquals(listOf("高等", "数学"), splitCourseName("高等数学"))
        assertEquals(listOf("体育"), splitCourseName("体育"))
        assertEquals(listOf("高"), splitCourseName("高"))
    }

    @Test
    fun `should return empty list for blank name`() {
        assertTrue(splitCourseName("").isEmpty())
        assertTrue(splitCourseName("   ").isEmpty())
        // 全角空格同样会被转成半角空格后丢掉
        assertTrue(splitCourseName("\u3000\u3000").isEmpty())
    }

    @Test
    fun `should respect a wider line budget`() {
        // 列更宽时（平板横屏）同样的算法能排更少的行
        val result = splitCourseName("形势与政策(五)", lineWidth = 4f)

        assertEquals(listOf("形势与政", "策(五)"), result)
    }

    @Test
    fun `should convert full width ascii range to half width`() {
        assertEquals("ABC(1) 2", processHalfWidth("ＡＢＣ（１）　２"))
    }
}
