package com.github.riley.coreplus.data.school

import org.jsoup.Jsoup

/**
 * 学校教务系统登录响应 HTML 解析器。
 *
 * 上游返回 HTML，成功与失败以节点存在性区分：
 * - 成功：存在 `<div class="userInfo">`，其中可取用户名
 * - 失败：存在 `<font id="showMsg">`，其中为错误信息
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

    fun parse(html: String): Result {
        val doc = Jsoup.parse(html)

        val userInfo = doc.selectFirst("div.userInfo")
        if (userInfo != null) {
            val studentName = userInfo.text().takeIf { it.isNotBlank() }
            return Result.Success(studentName)
        }

        val errorMsg = doc.selectFirst("font#showMsg")?.text()
        if (!errorMsg.isNullOrBlank()) {
            return Result.Failure(errorMsg)
        }

        // 两类节点都不存在时按未知错误返回
        return Result.Failure("登录失败，未知响应")
    }
}
