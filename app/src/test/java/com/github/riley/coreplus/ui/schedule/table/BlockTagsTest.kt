package com.github.riley.coreplus.ui.schedule.table

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.github.riley.coreplus.domain.model.Course
import com.github.riley.coreplus.domain.model.Weekday
import com.github.riley.coreplus.domain.schedule.CourseBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime

/**
 * 课程块标签系统的单元测试（技术设计文档 §6.7）。
 *
 * 覆盖纯函数：
 * - [blockTags] / [blockTagGroups]：派生哪些标签、归属哪个组、组内谁先被丢；
 * - [selectVisibleContent]：纵向空间不足时的分级让位（信息组 → 课程名省略 → 行动组）；
 * - [contentHeightPx] / [linesHeightPx]：行间距口径；
 * - [splitLocation]：地点恒两行的切分规则；
 * - [alignForScale]：缩放与对齐的关系。
 *
 * 文字测量（组级缩放倍率、省略号截断）依赖 [androidx.compose.ui.text.TextMeasurer]，
 * 不在这里覆盖；这里直接把 [ResolvedTag.heightPx] 当成已知量传进去，
 * 正好把「布局测量」与「取舍决策」解耦。
 *
 * 用 Robolectric 是因为 [ResolvedTag] 里带着 Compose 的 [TextStyle] 与 [TextAlign]。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class BlockTagsTest {

    private val staggeredLabel = "错峰下课"

    /** 与生产一致的高度模型：课程名每行 20px、行间距 2px、标签每行 14px。 */
    private val lineGapPx = 2
    private val tagHeightPx = 14
    private val nameLineHeightPx = 20

    /** 两行课程名：20 + 2 + 20 = 42。 */
    private val twoNameLines = listOf(nameLineHeightPx, nameLineHeightPx)

    private fun block(
        teacher: String = "赵六",
        group: String = "分组01",
        location: String = "尚美楼205",
        staggered: Boolean = true,
        bigSection: Int = 2,
    ) = CourseBlock(
        course = Course(
            id = "c-$bigSection-$location",
            name = "高等数学",
            location = location,
            teacher = teacher,
            group = group,
            week = 1,
            weekday = Weekday.WEDNESDAY,
            bigSection = bigSection,
        ),
        startBigSection = bigSection,
        span = 1,
        startTime = LocalTime.of(10, 10),
        endTime = LocalTime.of(11, 50),
        sectionLabels = listOf("2-1", "2-2"),
        staggeredDismissal = staggered,
    )

    /** 构造一个只有高度与丢弃顺序有意义的标签，用于 [selectVisibleContent] 的取舍用例。 */
    private fun resolved(dropOrder: Int, heightPx: Int = tagHeightPx) = ResolvedTag(
        text = "tag-$dropOrder",
        style = TextStyle.Default,
        dropOrder = dropOrder,
        heightPx = heightPx,
    )

    /** 信息组：教师（dropOrder 1）+ 分组（0），高度 14 + 2 + 14 = 30。 */
    private fun infoTags() = listOf(resolved(1), resolved(0))

    /** 行动组：错峰（0）+ 地点两行（1、1），高度 14 × 3 + 2 × 2 = 46。 */
    private fun actionTags() = listOf(resolved(0), resolved(1, 14), resolved(1, 14))

    /** 三槽位齐全：42 + 2 + 30 + 2 + 46 = 122。 */
    private val fullHeightPx = 122

    // region blockTags / blockTagGroups

    @Test
    fun `should group teacher and group into the info group in display order`() {
        val tags = blockTags(block(teacher = "赵六", group = "分组01", staggered = true), staggeredLabel)
        val info = tags.filter { it.group == BlockTag.Group.INFO }

        assertEquals(
            listOf(BlockTag.Kind.TEACHER, BlockTag.Kind.GROUP),
            info.map { it.kind },
        )
        // 显示顺序与丢弃顺序解耦：教师显示在前，但分组先被丢是后来的规则——
        // 教师 dropOrder 1、分组 0
        assertEquals(listOf(1, 0), info.map { it.dropOrder })
    }

    @Test
    fun `should put staggered then two location lines into the action group`() {
        val action = blockTagGroups(
            block(teacher = "赵六", group = "分组01", location = "启明楼605", staggered = true),
            staggeredLabel,
        ).action

        assertEquals(
            listOf(
                BlockTag.Kind.STAGGERED_DISMISSAL,
                BlockTag.Kind.LOCATION_BUILDING,
                BlockTag.Kind.LOCATION_ROOM,
            ),
            action.map { it.kind },
        )
        assertEquals(listOf("错峰下课", "启明楼", "605"), action.map { it.text })
    }

    @Test
    fun `should give location two rows the same drop order so they die together`() {
        val action = blockTagGroups(block(location = "启明楼605"), staggeredLabel).action

        val building = action.first { it.kind == BlockTag.Kind.LOCATION_BUILDING }
        val room = action.first { it.kind == BlockTag.Kind.LOCATION_ROOM }
        assertEquals(building.dropOrder, room.dropOrder)
        assertTrue(
            "地点必须比错峰更晚让位",
            building.dropOrder > action.first { it.kind == BlockTag.Kind.STAGGERED_DISMISSAL }.dropOrder,
        )
    }

    @Test
    fun `should number drop order per group rather than globally`() {
        val groups = blockTagGroups(block(teacher = "赵六", group = "分组01"), staggeredLabel)

        assertEquals(0, groups.info.minOf { it.dropOrder })
        assertEquals(0, groups.action.minOf { it.dropOrder })
    }

    @Test
    fun `should give the staggered tag the alert emphasis and location the normal one`() {
        val tags = blockTags(block(location = "启明楼605"), staggeredLabel)

        assertEquals(BlockTag.Emphasis.ALERT, tags.single { it.kind == BlockTag.Kind.STAGGERED_DISMISSAL }.emphasis)
        assertEquals(BlockTag.Emphasis.MUTED, tags.single { it.kind == BlockTag.Kind.TEACHER }.emphasis)
        assertEquals(BlockTag.Emphasis.NORMAL, tags.single { it.kind == BlockTag.Kind.LOCATION_BUILDING }.emphasis)
    }

    @Test
    fun `should NOT produce the staggered tag when the block is not staggered`() {
        val tags = blockTags(block(teacher = "赵六", group = "分组01", staggered = false), staggeredLabel)

        assertTrue(tags.none { it.kind == BlockTag.Kind.STAGGERED_DISMISSAL })
    }

    @Test
    fun `should skip blank teacher and group instead of leaving empty lines`() {
        val onlyAction = blockTagGroups(
            block(teacher = "", group = "   ", location = "启明楼605", staggered = true),
            staggeredLabel,
        )
        assertTrue(onlyAction.info.isEmpty())
        assertEquals(3, onlyAction.action.size)

        val nothing = blockTagGroups(block(teacher = "", group = "", location = "", staggered = false), staggeredLabel)
        assertTrue("无教师、无分组、无地点、非错峰时不应产出任何标签", nothing.info.isEmpty() && nothing.action.isEmpty())
    }

    @Test
    fun `should produce only the building row when the location cannot be split`() {
        val action = blockTagGroups(block(location = "A", staggered = false), staggeredLabel).action

        assertEquals(listOf(BlockTag.Kind.LOCATION_BUILDING), action.map { it.kind })
    }

    @Test
    fun `should keep teacher without group`() {
        val info = blockTagGroups(block(teacher = "李四", group = "", staggered = false), staggeredLabel).info

        assertEquals(listOf(BlockTag.Kind.TEACHER), info.map { it.kind })
        assertEquals(listOf(1), info.map { it.dropOrder })
    }

    @Test
    fun `should half width normalize tag text`() {
        // 与重构前一致：教师与分组的文本先过 processHalfWidth，全角括号变半角、断行更紧凑
        val info = blockTagGroups(
            block(teacher = "Ｔｏｍ", group = "（分组01）", staggered = false),
            staggeredLabel,
        ).info

        assertEquals(listOf("Tom", "(分组01)"), info.map { it.text })
    }

    // endregion

    // region splitLocation

    @Test
    fun `should split after a building suffix`() {
        assertEquals(LocationLines("启明楼", "605"), splitLocation("启明楼605"))
        assertEquals(LocationLines("尚美楼", "205"), splitLocation("尚美楼205"))
    }

    @Test
    fun `should split before the first digit when there is no suffix`() {
        assertEquals(LocationLines("A", "201"), splitLocation("A201"))
        assertEquals(LocationLines("教三", "201"), splitLocation("教三201"))
    }

    @Test
    fun `should normalize full width characters before splitting`() {
        assertEquals(LocationLines("A", "201"), splitLocation("Ａ２０１"))
    }

    @Test
    fun `should fall back to the midpoint when nothing separates the location`() {
        assertEquals(LocationLines("甲乙", "丙"), splitLocation("甲乙丙"))
        assertEquals(LocationLines("A", ""), splitLocation("A"))
        assertEquals(LocationLines("", ""), splitLocation("   "))
    }

    // endregion

    // region selectVisibleContent

    @Test
    fun `should keep everything when there is enough height`() {
        val visible = selectVisibleContent(
            nameLineHeightsPx = twoNameLines,
            info = infoTags(),
            action = actionTags(),
            lineGapPx = lineGapPx,
            availablePx = fullHeightPx,
        )

        assertEquals(2, visible.nameLineCount)
        assertEquals(listOf(1, 0), visible.info.map { it.dropOrder })
        assertEquals(listOf(0, 1, 1), visible.action.map { it.dropOrder })
    }

    @Test
    fun `should drop the group tag first, before touching the name or the action group`() {
        // 差 1px 放不下全部 → 只丢信息组里最不重要的一条
        val visible = selectVisibleContent(
            nameLineHeightsPx = twoNameLines,
            info = infoTags(),
            action = actionTags(),
            lineGapPx = lineGapPx,
            availablePx = fullHeightPx - 1,
        )

        assertEquals(2, visible.nameLineCount)
        assertEquals(listOf(1), visible.info.map { it.dropOrder })
        assertEquals(3, visible.action.size)
    }

    @Test
    fun `should empty the info group before ellipsizing the name`() {
        // 信息组丢光后：42 + 2 + 46 = 90；给 89 → 只能继续省略课程名
        val visible = selectVisibleContent(
            nameLineHeightsPx = twoNameLines,
            info = infoTags(),
            action = actionTags(),
            lineGapPx = lineGapPx,
            availablePx = 90,
        )

        assertTrue(visible.info.isEmpty())
        assertEquals(2, visible.nameLineCount)
        assertEquals(3, visible.action.size)
    }

    @Test
    fun `should ellipsize the name one line at a time before dropping the action group`() {
        // 单行课程名 + 行动组：20 + 2 + 46 = 68；给 70 时信息组没了但课程名还能留两行→
        // 两行需要 90，故降到 1 行
        val visible = selectVisibleContent(
            nameLineHeightsPx = twoNameLines,
            info = infoTags(),
            action = actionTags(),
            lineGapPx = lineGapPx,
            availablePx = 70,
        )

        assertTrue(visible.info.isEmpty())
        assertEquals(1, visible.nameLineCount)
        assertEquals(3, visible.action.size)
    }

    @Test
    fun `should drop the staggered tag before the location`() {
        // 1 行课程名 + 行动组 = 68；给 60 → 先丢错峰，剩 20 + 2 + 30 = 52
        val visible = selectVisibleContent(
            nameLineHeightsPx = twoNameLines,
            info = infoTags(),
            action = actionTags(),
            lineGapPx = lineGapPx,
            availablePx = 60,
        )

        assertEquals(1, visible.nameLineCount)
        assertEquals(listOf(1, 1), visible.action.map { it.dropOrder })
    }

    @Test
    fun `should drop both location rows at once`() {
        // 给 51 → 错峰会丢，地点两行作为整体一起消失，不留残行
        val visible = selectVisibleContent(
            nameLineHeightsPx = twoNameLines,
            info = infoTags(),
            action = actionTags(),
            lineGapPx = lineGapPx,
            availablePx = 51,
        )

        assertTrue(visible.action.isEmpty())
        assertEquals(1, visible.nameLineCount)
    }

    @Test
    fun `should always keep at least one name line`() {
        // 极端矮块：三级全部让完仍放不下，课程名依然保留 1 行，靠裁切兜底
        val visible = selectVisibleContent(
            nameLineHeightsPx = twoNameLines,
            info = infoTags(),
            action = actionTags(),
            lineGapPx = lineGapPx,
            availablePx = 0,
        )

        assertEquals(1, visible.nameLineCount)
        assertTrue(visible.info.isEmpty())
        assertTrue(visible.action.isEmpty())
    }

    @Test
    fun `should not reserve bottom space for the location any more`() {
        // 地点为空的课：行动组为空时不该误丢信息组
        val visible = selectVisibleContent(
            nameLineHeightsPx = twoNameLines,
            info = infoTags(),
            action = emptyList(),
            lineGapPx = lineGapPx,
            availablePx = 42 + lineGapPx + 30,
        )

        assertEquals(2, visible.nameLineCount)
        assertEquals(2, visible.info.size)
    }

    @Test
    fun `should handle an empty name`() {
        // 课程名没有行时不产出「保留行数」，也不该凭空多出一个行间距
        val visible = selectVisibleContent(
            nameLineHeightsPx = emptyList(),
            info = listOf(resolved(1)),
            action = listOf(resolved(1)),
            lineGapPx = lineGapPx,
            availablePx = 14 + lineGapPx + 14,
        )

        assertEquals(0, visible.nameLineCount)
        assertEquals(1, visible.info.size)
        assertEquals(1, visible.action.size)
    }

    @Test
    fun `should keep a single name line when only the name fits`() {
        val visible = selectVisibleContent(
            nameLineHeightsPx = listOf(nameLineHeightPx),
            info = infoTags(),
            action = actionTags(),
            lineGapPx = lineGapPx,
            availablePx = 20 + lineGapPx + 30 + lineGapPx + 46,
        )

        assertEquals(1, visible.nameLineCount)
        assertEquals(2, visible.info.size)
        assertEquals(3, visible.action.size)
    }

    // endregion

    // region contentHeightPx / linesHeightPx

    @Test
    fun `should not add a line gap before the first line`() {
        assertEquals(0, linesHeightPx(emptyList(), lineGapPx))
        assertEquals(20, linesHeightPx(listOf(20), lineGapPx))
        assertEquals(30, linesHeightPx(listOf(14, 14), lineGapPx))
    }

    @Test
    fun `should add one gap per non-first line when the name is empty`() {
        // 课程名理论上不会为空，但传空时不该凭空多出一个行间距
        assertEquals(
            (tagHeightPx * 2) + lineGapPx,
            contentHeightPx(emptyList(), listOf(resolved(1), resolved(0)), emptyList(), lineGapPx),
        )
    }

    @Test
    fun `should account for a gap between each non-empty segment`() {
        assertEquals(20, contentHeightPx(listOf(20), emptyList(), emptyList(), lineGapPx))
        assertEquals(
            20 + lineGapPx + tagHeightPx,
            contentHeightPx(listOf(20), listOf(resolved(1)), emptyList(), lineGapPx),
        )
        assertEquals(
            20 + lineGapPx + tagHeightPx,
            contentHeightPx(listOf(20), emptyList(), listOf(resolved(1)), lineGapPx),
        )
        assertEquals(
            20 + lineGapPx + tagHeightPx + lineGapPx + tagHeightPx,
            contentHeightPx(listOf(20), listOf(resolved(1)), listOf(resolved(1)), lineGapPx),
        )
    }

    // endregion

    // region alignForScale

    @Test
    fun `should align start at the max scale and center below it`() {
        assertEquals(TextAlign.Start, alignForScale(1f, 1f))
        assertEquals(TextAlign.Center, alignForScale(0.8f, 1f))
        // 未到缩放上限时同样居中
        assertEquals(TextAlign.Center, alignForScale(1f, 1.2f))
        assertEquals(TextAlign.Start, alignForScale(1.2f, 1.2f))
    }

    // endregion
}