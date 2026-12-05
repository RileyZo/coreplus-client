package com.github.riley.coreplus.data.school

import org.jsoup.Jsoup

/**
 * 学校教务系统登录响应 HTML 解析器。
 *
 * 上游登录接口返回 HTML 而不是 JSON，成功与失败页面结构完全不同，
 * 只能靠节点是否存在来区分，见下方 [## 判断逻辑]。
 *
 * ## 判断逻辑
 *
 * - **成功**：页面包含 `<div class="userInfo">` 节点，可从中提取用户名
 * - **失败**：页面包含 `<font id="showMsg">` 节点，其中为错误信息
 */
object LoginHtmlParser {

    /** 登录解析结果。 */
    sealed interface Result {
        /**
         * 登录成功。
         *
         * @property studentName 学生姓名，学校系统未返回时为 null
         */
        data class Success(val studentName: String?) : Result

        /**
         * 登录失败。
         *
         * @property errorMessage 学校系统返回的错误信息
         */
        data class Failure(val errorMessage: String) : Result
    }

    /**
     * 解析登录响应 HTML。
     *
     * @param html 登录响应的 HTML 文本
     * @return 解析结果
     */
    fun parse(html: String): Result {
        val doc = Jsoup.parse(html)

        // 检查是否登录成功：页面包含 userInfo 节点
        val userInfo = doc.selectFirst("div.userInfo")
        if (userInfo != null) {
            // 尝试从 userInfo 中提取用户名
            // 具体结构需要根据实际 HTML 调整
            val studentName = userInfo.text().takeIf { it.isNotBlank() }
            return Result.Success(studentName)
        }

        // 检查是否有错误信息
        val errorMsg = doc.selectFirst("font#showMsg")?.text()
        if (!errorMsg.isNullOrBlank()) {
            return Result.Failure(errorMsg)
        }

        // 既没有 userInfo 也没有错误信息，视为未知错误
        return Result.Failure("登录失败，未知响应")
    }
}
