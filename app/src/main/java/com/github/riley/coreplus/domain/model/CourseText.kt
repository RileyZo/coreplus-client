package com.github.riley.coreplus.domain.model

/**
 * 课程文本字段的清洗规则，**两条数据源共用**。
 *
 * 这些规则最早只存在于直连解析器 [com.github.riley.coreplus.data.school.ScheduleHtmlParser]
 * 的私有方法里，中转站映射则原样收下后端字符串。两边的差异不只是「好不好看」：
 *
 * - [Course.isSameCourseAs] 要求 `name` / `location` / `teacher` / `group` **逐字符相等**
 *   才会把相邻大节合并成一个跨行块，一个尾随空格就能让四小节连课裂成两块。
 * - [Course.cellIdentity] 参与合成 id，文本不清洗会让同一份数据在两条来源下得到不同 id，
 *   §9.4 的「两份缓存 JSON 逐周逐格 diff」永远对不上。
 *
 * 因此清洗规则只能有一份实现，放在领域层供 `data/school` 与 `data/remote/dto` 同时调用。
 */
object CourseText {

    /** Jsoup 把 `&nbsp;` 解码成 U+00A0，而 Kotlin 的 [trim] 不认它是空白，需先换成普通空格。 */
    private const val NBSP = '\u00a0'

    /**
     * 清洗一个普通文本字段（课程名、教师、教室、id）：断空格转普通空格、去掉首尾空白。
     *
     * 只动首尾，不改内部：课程名中间的空格、全半角括号都是身份的一部分，
     * 后端必须保证连课两条记录逐字符一致（见 `后端对接文档.md` §6.4 ②）。
     */
    fun field(raw: String?): String = raw?.replace(NBSP, ' ')?.trim().orEmpty()

    /**
     * 清洗 [Course.group]：在 [field] 之外再去掉包裹整个字符串的括号。
     *
     * 学校教务系统把分组写成 `(分组01)`，括号是排版而不是内容，留下来会挤进课程块的
     * 分行预算（`分组01` 已占 4 个全角宽），也让中转站必须复刻这对括号才能对齐 id。
     *
     * 必须写成 `removeSurrounding("(", ")")`：单参数重载要求首尾是**同一个**分隔符，
     * `removeSurrounding("(")` 对 `(分组01)` 什么都不做。
     */
    fun group(raw: String?): String {
        val cleaned = field(raw)
        return cleaned
            .removeSurrounding("(", ")")
            .removeSurrounding("（", "）")
            .trim()
    }
}
