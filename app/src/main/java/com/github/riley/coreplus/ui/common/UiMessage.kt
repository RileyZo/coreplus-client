package com.github.riley.coreplus.ui.common

/**
 * 一条一次性用户提示，由 ViewModel 通过 Channel 发出、UI 用 Snackbar 呈现。
 * 发出即消费，不随状态重建重发。
 *
 * @property text 已解析好的文案，UI 层直接显示
 * @property actionLabel 非 null 时 Snackbar 会带一个动作按钮
 * @property onAction 点击动作按钮时执行；为 null 时按钮不可用
 */
data class UiMessage(
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)
