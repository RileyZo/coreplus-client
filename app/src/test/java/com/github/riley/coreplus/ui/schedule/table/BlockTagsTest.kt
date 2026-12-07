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
 * 只覆盖两个纯函数：
 * - [blockTags]：由课程块派生出哪些标签、以什么顺序显示、谁先被丢；
 * - [selectVisibleTags]：纵向空间不足时的丢弃顺序。
 *
 * 文字测量（缩放倍率、行高）依赖 [androidx.compose.ui.text.TextMeasurer]，不在这里覆盖；
 * 这里直接把 [ResolvedTag.heightPx] 当成已知量传进去，正好把「布局测量」与「取舍决策」解耦。
 *
 * 用 Robolectric 是因为 [ResolvedTag] 里带着 Compose 的 [TextStyle] 与 [TextAlign]。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class BlockTagsTest {

    private val staggeredLabel = "错峰下课"

    /** 与生产一致的高度模型：课程名 20px、行间距 2px、贴底教室预留 10px。 */
    private val nameHeightPx = 20
    private val lineGapPx = 2
    private val reservedBottomPx = 10
    private val tagHeightPx = 14

    private fun block(
        teacher: String = "赵六",
        group: String = "",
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

    /** 构造一个只有高度与丢弃顺序有意义的标签，用于 [selectVisibleTags] 的取舍用例。 */
    private fun resolved(dropOrder: Int, heightPx: Int = tagHeightPx) = ResolvedTag(
        text = "tag-$dropOrder",
        style = TextStyle.Default,
        align = TextAlign.Start,
        dropOrder = dropOrder,
        heightPx = heightPx,
    )

    /** 三行齐全时的总高度：20 + (2 + 14) × 3 = 68。 */
    private val fullTopHeightPx = 68

    // region blockTags

    @Test
    fun `should produce staggered teacher and group tags in display order`() {
        val tags = blockTags(
            block(teacher = "赵六", group = "分组01", staggered = true),
            staggeredLabel,
        )

        assertEquals(
            listOf(
                BlockTag.Kind.STAGGERED_DISMISSAL,
                BlockTag.Kind.TEACHER,
                BlockTag.Kind.GROUP,
            ),
            tags.map { it.kind },
        )
        assertEquals(listOf("错峰下课", "赵六", "分组01"), tags.map { it.text })
    }

    @Test
    fun `should give the staggered tag the alert emphasis and the last drop order`() {
        val tags = blockTags(block(teacher = "赵六", group = "分组01"), staggeredLabel)

        assertEquals(
            listOf(
                BlockTag.Emphasis.ALERT,
                BlockTag.Emphasis.MUTED,
                BlockTag.Emphasis.MUTED,
            ),
            tags.map { it.emphasis },
        )
        // 显示顺序与丢弃顺序解耦：错峰下课显示在最上面，却是最后一个被丢的
        assertEquals(listOf(2, 1, 0), tags.map { it.dropOrder })
    }

    @Test
    fun `should NOT produce the staggered tag when the block is not staggered`() {
        val tags = blockTags(
            block(teacher = "赵六", group = "分组01", staggered = false),
            staggeredLabel,
        )

        assertEquals(
            listOf(BlockTag.Kind.TEACHER, BlockTag.Kind.GROUP),
            tags.map { it.kind },
        )
    }

    @Test
    fun `should skip blank teacher and group instead of leaving empty lines`() {
        val onlyStaggered = blockTags(
            block(teacher = "", group = "   ", staggered = true),
            staggeredLabel,
        )
        assertEquals(listOf(BlockTag.Kind.STAGGERED_DISMISSAL), onlyStaggered.map { it.kind })

        val nothing = blockTags(block(teacher = "", group = "", staggered = false), staggeredLabel)
        assertTrue("无教师、无分组、非错峰时不应产出任何标签", nothing.isEmpty())
    }

    @Test
    fun `should keep teacher without group`() {
        val tags = blockTags(block(teacher = "李四", group = "", staggered = false), staggeredLabel)

        assertEquals(listOf(BlockTag.Kind.TEACHER), tags.map { it.kind })
        assertEquals(listOf(1), tags.map { it.dropOrder })
    }

    @Test
    fun `should half width normalize tag text`() {
        // 与重构前一致：教师与分组的文本先过 processHalfWidth，全角括号变半角、断行更紧凑
        val tags = blockTags(
            block(teacher = "Ｔｏｍ", group = "（分组01）", staggered = false),
            staggeredLabel,
        )

        assertEquals(listOf("Tom", "(分组01)"), tags.map { it.text })
    }

    // endregion

    // region selectVisibleTags

    @Test
    fun `should keep all tags in display order when there is enough height`() {
        val tags = listOf(resolved(2), resolved(1), resolved(0))

        val visible = selectVisibleTags(
            tags = tags,
            nameHeightPx = nameHeightPx,
            reservedBottomPx = reservedBottomPx,
            lineGapPx = lineGapPx,
            availablePx = fullTopHeightPx + reservedBottomPx,
        )

        assertEquals(tags, visible)
    }

    @Test
    fun `should drop the group tag first when the block is too short`() {
        val tags = listOf(resolved(2), resolved(1), resolved(0))

        // 差 1px 放不下三行 → 丢掉 dropOrder 最小的分组，其余保持显示顺序
        val visible = selectVisibleTags(
            tags = tags,
            nameHeightPx = nameHeightPx,
            reservedBottomPx = reservedBottomPx,
            lineGapPx = lineGapPx,
            availablePx = (fullTopHeightPx + reservedBottomPx) - 1,
        )

        assertEquals(listOf(2, 1), visible.map { it.dropOrder })
    }

    @Test
    fun `should drop the teacher tag before the staggered tag`() {
        val tags = listOf(resolved(2), resolved(1), resolved(0))

        // 20 + (2 + 14) = 36，再加教室预留 10 = 46；给 61 只够留一行标签
        val visible = selectVisibleTags(
            tags = tags,
            nameHeightPx = nameHeightPx,
            reservedBottomPx = reservedBottomPx,
            lineGapPx = lineGapPx,
            availablePx = 61,
        )

        assertEquals(listOf(2), visible.map { it.dropOrder })
    }

    @Test
    fun `should return an empty list when even the staggered tag does not fit`() {
        val tags = listOf(resolved(2), resolved(1), resolved(0))

        val visible = selectVisibleTags(
            tags = tags,
            nameHeightPx = nameHeightPx,
            reservedBottomPx = reservedBottomPx,
            lineGapPx = lineGapPx,
            availablePx = 45,
        )

        assertTrue("连错峰标签都放不下时应全部让位给教室", visible.isEmpty())
    }

    @Test
    fun `should keep every tag when no bottom space is reserved`() {
        // 教室为空（minLocationHeight 返回 0）时不该误丢标签
        val tags = listOf(resolved(2), resolved(1), resolved(0))

        val visible = selectVisibleTags(
            tags = tags,
            nameHeightPx = nameHeightPx,
            reservedBottomPx = 0,
            lineGapPx = lineGapPx,
            availablePx = fullTopHeightPx,
        )

        assertEquals(tags, visible)
    }

    @Test
    fun `should handle an empty tag list`() {
        val visible = selectVisibleTags(
            tags = emptyList(),
            nameHeightPx = nameHeightPx,
            reservedBottomPx = reservedBottomPx,
            lineGapPx = lineGapPx,
            availablePx = 10,
        )

        assertTrue(visible.isEmpty())
    }

    // endregion

    // region topContentHeight

    @Test
    fun `should not add a line gap before the first line`() {
        assertEquals(0, topContentHeight(0, emptyList(), lineGapPx))
        assertEquals(nameHeightPx, topContentHeight(nameHeightPx, emptyList(), lineGapPx))
        assertEquals(
            nameHeightPx + lineGapPx + tagHeightPx,
            topContentHeight(nameHeightPx, listOf(resolved(0)), lineGapPx),
        )
    }

    @Test
    fun `should add one gap per tag when the name is empty`() {
        // 课程名理论上不会为空，但传 0 时不该凭空多出一个行间距
        assertEquals(
            (tagHeightPx * 2) + lineGapPx,
            topContentHeight(0, listOf(resolved(2), resolved(1)), lineGapPx),
        )
    }

    // endregion

    // region alignForScale

    @Test
    fun `should align start at the max scale and center below it`() {
        assertEquals(TextAlign.Start, alignForScale(1f, 1f))
        assertEquals(TextAlign.Center, alignForScale(0.8f, 1f))
        // 教室的上限是课程名字号，未封顶时同样居中
        assertEquals(TextAlign.Center, alignForScale(1f, 1.2f))
        assertEquals(TextAlign.Start, alignForScale(1.2f, 1.2f))
    }

    // endregion
}
