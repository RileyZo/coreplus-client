package com.github.riley.coreplus.domain.model

/** 课程文本字段的清洗规则，**两条数据源共用**。 */
object CourseText {

    /** 断空格 U+00A0：[trim] 不视其为空白。 */
    private const val NBSP = '\u00a0'

    /**
     * 清洗普通文本字段（课程名、教师、教室、id）：断空格转普通空格、去掉首尾空白；
     * 只动首尾，不改内部。null 按空串处理。
     */
    fun field(raw: String?): String = raw?.replace(NBSP, ' ')?.trim().orEmpty()

    /** 清洗 [Course.group]：在 [field] 之外再去掉包裹整个字符串的中英文括号。 */
    fun group(raw: String?): String {
        val cleaned = field(raw)
        return cleaned
            .removeSurrounding("(", ")")
            .removeSurrounding("（", "）")
            .trim()
    }
}
