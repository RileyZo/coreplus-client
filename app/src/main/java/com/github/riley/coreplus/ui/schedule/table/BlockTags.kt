package com.github.riley.coreplus.ui.schedule.table

import com.github.riley.coreplus.domain.schedule.CourseBlock

/**
 * 课程块标签的**派生**、**分组**与**取舍**规则（技术设计文档 §6.7）。
 *
 * 三段刻意分成三个纯函数，都不依赖 Compose，可直接单测：
 * - [blockTags]：这门课该显示哪些标签；
 * - [blockTagGroups]：按 [BlockTag.Group] 分成贴顶的信息组与贴底的行动组；
 * - [selectVisibleContent]：纵向空间不足时按「信息组 → 课程名省略 → 行动组」分级让位。
 *
 * 真正的文字测量留在 [CourseBlockCell]，因为只有拿到块的实际宽度才知道整组要缩到多小；
 * 测量结果以 [ResolvedTag.heightPx] 的形式传回本文件，于是「测量」与「决策」互不牵连。
 */

// region 组内丢弃顺序：数值越小越先丢；相同表示同生共死

/** 分组最先丢——「在哪上」「第几节」都比「第几组」要紧。 */
private const val DROP_INFO_GROUP = 0

/** 教师其次。 */
private const val DROP_INFO_TEACHER = 1

/** 行动组里最先让位的是错峰提醒：它只影响下课那一刻。 */
private const val DROP_ACTION_STAGGERED = 0

/**
 * 地点两行共用同一个值：被丢时一起消失。
 *
 * 只留「知新楼」或只留「601」都读不出在哪上课，残行比没有更误导。
 */
private const val DROP_ACTION_LOCATION = 1

// endregion

/** 一条课程块派生出的两个标签组，组内按显示顺序排列。 */
internal data class BlockTagGroups(
    val info: List<BlockTag>,
    val action: List<BlockTag>,
)

/**
 * 由课程块派生出要显示的标签，返回顺序为**信息组在前、行动组在后**，组内按显示顺序。
 *
 * - 信息组：教师 → 分组；
 * - 行动组：错峰下课 → 楼栋 → 房间。
 *
 * 空白字段不产出标签（不占位、也不留空行）。地点由 [splitLocation] 固定拆成两行，
 * 拆不出第二段时只产出楼栋行，因此行动组不会出现第三行或折行。
 * 错峰标签只看 [CourseBlock.staggeredDismissal]——那是领域层按单条课程记录算好的结论，
 * 这里不再重复判断楼栋与大节。
 *
 * @param staggeredLabel 「错峰下课」的文案，由调用方从资源里取出后传入，
 *   好让本函数保持纯函数、可直接单测
 */
internal fun blockTags(block: CourseBlock, staggeredLabel: String): List<BlockTag> = buildList {
    block.course.teacher.takeIf { it.isNotBlank() }?.let { teacher ->
        add(
            BlockTag(
                kind = BlockTag.Kind.TEACHER,
                group = BlockTag.Group.INFO,
                text = processHalfWidth(teacher),
                emphasis = BlockTag.Emphasis.MUTED,
                dropOrder = DROP_INFO_TEACHER,
            ),
        )
    }
    block.course.group.takeIf { it.isNotBlank() }?.let { group ->
        add(
            BlockTag(
                kind = BlockTag.Kind.GROUP,
                group = BlockTag.Group.INFO,
                text = processHalfWidth(group),
                emphasis = BlockTag.Emphasis.MUTED,
                dropOrder = DROP_INFO_GROUP,
            ),
        )
    }
    if (block.staggeredDismissal) {
        add(
            BlockTag(
                kind = BlockTag.Kind.STAGGERED_DISMISSAL,
                group = BlockTag.Group.ACTION,
                text = staggeredLabel,
                emphasis = BlockTag.Emphasis.ALERT,
                dropOrder = DROP_ACTION_STAGGERED,
            ),
        )
    }
    splitLocation(block.course.location).let { location ->
        if (location.building.isNotEmpty()) {
            add(
                BlockTag(
                    kind = BlockTag.Kind.LOCATION_BUILDING,
                    group = BlockTag.Group.ACTION,
                    text = location.building,
                    emphasis = BlockTag.Emphasis.NORMAL,
                    dropOrder = DROP_ACTION_LOCATION,
                ),
            )
        }
        if (location.room.isNotEmpty()) {
            add(
                BlockTag(
                    kind = BlockTag.Kind.LOCATION_ROOM,
                    group = BlockTag.Group.ACTION,
                    text = location.room,
                    emphasis = BlockTag.Emphasis.NORMAL,
                    dropOrder = DROP_ACTION_LOCATION,
                ),
            )
        }
    }
}

/** 按 [BlockTag.Group] 分组，各组维持 [blockTags] 给出的显示顺序。 */
internal fun blockTagGroups(block: CourseBlock, staggeredLabel: String): BlockTagGroups {
    val tags = blockTags(block, staggeredLabel)
    return BlockTagGroups(
        info = tags.filter { it.group == BlockTag.Group.INFO },
        action = tags.filter { it.group == BlockTag.Group.ACTION },
    )
}

/**
 * 纵向空间不足时的**分级让位**。
 *
 * 顺序就是各级的「让位优先级」，前一级让到底才轮到下一级：
 *
 * 1. **信息组逐条丢**：分组先走，教师随后；
 * 2. **课程名逐行省略**：行数从多到少收敛，但**永不低于 1 行**——
 *    课程名不算标签，是卡片的身份，宁可显示「高等…」也要留一行；
 * 3. **行动组逐条丢**：错峰提醒先走，地点两行随后整体消失；
 * 4. 三级都让完仍放不下就不再让，交给渲染层裁切兜底。
 *
 * 与重构前的关键差别：重构前是「为贴底教室预留最坏高度，然后从标签列表里丢」，
 * 现在地点自己就是行动组成员，参与同一套判断，因此不需要预留概念，
 * 也就不再可能出现「算高度时保留了、渲染时又丢掉」的口径分裂。
 *
 * 纯函数：高度已随 [ResolvedTag.heightPx] 与 [nameLineHeightsPx] 带进来。
 *
 * @param nameLineHeightsPx 课程名**每一行**的实测高度，按显示顺序；列表长度即最大可用行数
 * @param info 信息组全部候选标签，按显示顺序
 * @param action 行动组全部候选标签，按显示顺序
 * @param lineGapPx 行间距
 * @param availablePx 块内可用总高度
 */
internal fun selectVisibleContent(
    nameLineHeightsPx: List<Int>,
    info: List<ResolvedTag>,
    action: List<ResolvedTag>,
    lineGapPx: Int,
    availablePx: Int,
): VisibleContent {
    var keptInfo = info
    var keptAction = action
    var lineCount = nameLineHeightsPx.size

    fun fits(nameHeights: List<Int>): Boolean =
        contentHeightPx(nameHeights, keptInfo, keptAction, lineGapPx) <= availablePx

    var nameHeights = nameLineHeightsPx.take(lineCount)
    // ① 信息组先让位：此时课程名行数与行动组都不动
    while (!fits(nameHeights) && keptInfo.isNotEmpty()) {
        keptInfo = dropVictims(keptInfo)
    }
    // ② 信息组让到底仍不够：课程名逐行省略，但不低于 1 行
    while (!fits(nameHeights) && (lineCount > 1)) {
        lineCount--
        nameHeights = nameLineHeightsPx.take(lineCount)
    }
    // ③ 只剩一行课程名仍不够：行动组让位（错峰先走，地点两行整体消失）
    while (!fits(nameHeights) && keptAction.isNotEmpty()) {
        keptAction = dropVictims(keptAction)
    }
    // ④ 三级都让完仍放不下：不再继续丢，交给渲染层裁切兜底
    return VisibleContent(nameLineCount = lineCount, info = keptInfo, action = keptAction)
}

/**
 * 课程名（保留 [nameHeightsPx] 行）+ 信息组 + 行动组的总高度。
 *
 * 每个非空段落前面加一次 [lineGapPx]，第一段不加——与 [BlockText] 的 `topGap` 口径一致，
 * 避免出现「算高度时留了间距、渲染时又没间距」的偏差。
 */
internal fun contentHeightPx(
    nameHeightsPx: List<Int>,
    info: List<ResolvedTag>,
    action: List<ResolvedTag>,
    lineGapPx: Int,
): Int {
    var used = linesHeightPx(nameHeightsPx, lineGapPx)
    if (info.isNotEmpty()) {
        if (nameHeightsPx.isNotEmpty()) used += lineGapPx
        used += linesHeightPx(info.map { it.heightPx }, lineGapPx)
    }
    if (action.isNotEmpty()) {
        if (nameHeightsPx.isNotEmpty() || info.isNotEmpty()) used += lineGapPx
        used += linesHeightPx(action.map { it.heightPx }, lineGapPx)
    }
    return used
}

/**
 * 若干行叠起来的像素高度（含行间距）：首行不加间距，之后每行前面加一次。
 *
 * 传空列表时返回 0，不会凭空多出一个间距。
 */
internal fun linesHeightPx(lineHeightsPx: List<Int>, lineGapPx: Int): Int {
    var used = 0
    lineHeightsPx.forEachIndexed { index, height ->
        if (index > 0) used += lineGapPx
        used += height
    }
    return used
}

/**
 * 丢掉组内当前最不重要的一批标签：[ResolvedTag.dropOrder] 取最小值，
 * 且把所有**并列最小**的一起丢掉（地点两行就是这样整体消失的）。
 */
private fun dropVictims(tags: List<ResolvedTag>): List<ResolvedTag> {
    val victim = tags.minOfOrNull { it.dropOrder } ?: return tags
    return tags.filter { it.dropOrder != victim }
}

// region 地点拆行（原属 CourseBlockCell，迁入本文件后才能随派生一起单测）

/** 地点拆分结果：[building] 为楼栋行，[room] 为房间行；[room] 为空时只显示一行。 */
internal data class LocationLines(val building: String, val room: String)

/** 常见楼栋后缀，优先在其之后断成「楼栋 / 房间」两行。 */
private val BuildingSuffixes = charArrayOf('楼', '栋', '座', '区', '院')

/** 兜底分隔符。 */
private val LocationSeparators = charArrayOf(' ', '-', '.', '/', '(', '（', ':', '：')

/**
 * 把教室位置拆成固定的两行：楼栋 + 房间。
 *
 * 依次尝试「楼栋后缀之后」「首个数字之前」「分隔符处」三种切点，都不成立时中点平分。
 * 例如 `启明楼605` → `启明楼` / `605`，`A201` → `A` / `201`，`体育馆 2 层` → `体育馆` / `2层`。
 */
internal fun splitLocation(location: String): LocationLines {
    val text = processHalfWidth(location).trim()
    if (text.isEmpty()) return LocationLines("", "")

    // 1) 楼栋后缀切分：后缀归第一行，如「启明楼605」
    BuildingSuffixes.forEach { suffix ->
        val index = text.indexOf(suffix)
        if (index > 0) {
            return LocationLines(text.substring(0, index + 1), text.substring(index + 1).trim())
        }
    }

    // 2) 首个数字前切分：如「教三201」「A201」
    val firstDigit = text.indexOfFirst { it.isDigit() }
    if (firstDigit > 0) {
        return LocationLines(text.substring(0, firstDigit), text.substring(firstDigit).trim())
    }

    // 3) 分隔符切分
    LocationSeparators.forEach { separator ->
        val index = text.indexOf(separator)
        if ((index > 0) && (index < text.lastIndex)) {
            return LocationLines(text.substring(0, index), text.substring(index + 1).trim())
        }
    }

    // 4) 中点平分，保证仍是两行
    val mid = (text.length + 1) / 2
    return if (text.length > 1) {
        LocationLines(text.substring(0, mid), text.substring(mid))
    } else {
        LocationLines(text, "")
    }
}

// endregion