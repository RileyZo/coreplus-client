package com.github.riley.coreplus.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.FetchTarget

/**
 * 拉取确认窗口：已登录、点按钮之前的一道确认。
 *
 * ## 为什么存在
 *
 * 中转站把服务端缓存换成了**纯冷却**：服务端不再保留课表副本，一次真实拉取之后
 * 约 60 秒内重复请求会被直接打回 `429`。于是「拉一下」不再是个廉价动作——
 * 它会锁住这个学号的刷新，而且会整体覆盖本机已存的数据。
 *
 * 改造前登录按钮同时就是拉取按钮，用户点下「登录」就把一次昂贵请求花掉了，
 * 而且 token 只用一次，重启还得重新解验证码。现在分成两步：
 * 登录（建立会话）→ 确认窗口（看清是谁、还要不要等、代价是什么）→ 拉取。
 *
 * ## 按 [FetchTarget] 参数化
 *
 * 成绩的冷却规则、会话、确认需求与课表**完全同构**，只有文案和最终请求不同。
 * 因此本对话框不接受「课表专属」的任何参数：标题与按钮都由 [target] 选字符串资源，
 * 冷却倒计时直接读会话里对应那一路。将来接成绩时这里**不需要改动**，
 * 只需要 ViewModel 侧提供 `FetchTarget.GRADES` 的会话与拉取动作。
 *
 * ## 无计算原则（技术设计文档 §6.1）
 *
 * [cooldownSeconds] 与 [fetching] 都是 ViewModel 算好的值，本 Composable 不读时钟、
 * 不做倒计时、不判断会话是否过期——旋转屏幕或重建组合不会让倒计时跳回旧值。
 *
 * @param target 拉取目标，决定标题与按钮文案
 * @param name 会话里的姓名，null 表示后端未下发
 * @param studentId 会话里的学号，null 表示后端未下发
 * @param cooldownSeconds 还需等待的秒数；`0` 表示现在就能拉，按钮可用
 * @param fetching 拉取请求进行中：按钮转为 loading 并禁用，防止重复提交
 * @param onConfirm 点击拉取
 * @param onLogout 登出：丢弃本机会话并回到登录窗口。不产生拉取请求，因此**不影响冷却**
 *   （冷却按学号计时，登出再登录看到的还是同一段剩余时间）
 * @param onDismissRequest 取消 / 点外部关闭，不产生任何网络请求
 */
@Composable
fun FetchConfirmDialog(
    target: FetchTarget,
    name: String?,
    studentId: String?,
    cooldownSeconds: Int,
    fetching: Boolean,
    onConfirm: () -> Unit,
    onLogout: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val coolingDown = cooldownSeconds > 0

    Dialog(onDismissRequest = onDismissRequest) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            ) {
                Text(
                    text = stringResource(titleOf(target)),
                    style = MaterialTheme.typography.headlineSmall,
                )

                IdentityBlock(
                    name = name,
                    studentId = studentId,
                    fetching = fetching,
                    onLogout = onLogout,
                )

                CooldownLine(cooldownSeconds = cooldownSeconds)

                Text(
                    text = stringResource(warningOf(target)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismissRequest, enabled = !fetching) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onConfirm,
                        enabled = !coolingDown && !fetching,
                    ) {
                        if (fetching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.fetch_confirm_logging_in))
                        } else {
                            Text(stringResource(actionOf(target)))
                        }
                    }
                }
            }
        }
    }
}

/**
 * 姓名与学号，外加一个「登出」按钮。
 *
 * 后端契约里姓名与学号都是可选字段（学校不给时直接省略），所以没有身份信息时
 * 退化为一句说明，而不是留一片空白。
 *
 * 注意本函数**没有提前 return**：登出入口必须始终可用。如果「拿不到身份信息」时
 * 就只画一句文字，那些恰好没拿到姓名的账号就再也没法从本机丢弃会话了，
 * 只能等 token 自己过期——而这正是登出要避免的事。
 *
 * 登出只作废**本机**会话（内存 + 密文文件）：后端没有提供撤销端点，
 * token 在它的 TTL（约 1 小时）内技术上仍可用，但客户端已不再持有它。
 * 冷却按**学号**计时而不是按 token，因此登出再登录看到的仍是同一段剩余时间，
 * 登出**不是**绕过冷却的手段。
 */
@Composable
private fun IdentityBlock(
    name: String?,
    studentId: String?,
    fetching: Boolean,
    onLogout: () -> Unit,
) {
    val displayable = listOfNotNull(
        name?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.fetch_confirm_name, it) },
        studentId?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.fetch_confirm_student_id, it) },
    )

    Card(
        shape = MaterialTheme.shapes.extraSmall,
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (displayable.isEmpty()) {
                    Text(
                        text = stringResource(R.string.fetch_confirm_identity_unknown),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    displayable.forEach { line ->
                        Text(text = line, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            IconButton(
                onClick = onLogout,
                // 拉取进行中不给登出：那会在一请求飞行途中把它的会话抽掉，
                // 回来后拿到 401 只会把用户推回登录框重做一遍
                enabled = !fetching,
                shape = IconButtonDefaults.filledShape,
                colors = IconButtonDefaults.iconButtonColors(
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_logout),
                    contentDescription = stringResource(R.string.fetch_confirm_logout),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/** 冷却状态行：还在冷却就报剩余秒数，已结束就明确说现在可以拉。 */
@Composable
private fun CooldownLine(cooldownSeconds: Int) {
    if (cooldownSeconds > 0) {
        Text(
            text = stringResource(R.string.fetch_confirm_cooldown, cooldownSeconds),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    } else {
        Text(
            text = stringResource(R.string.fetch_confirm_cooldown_done),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

private fun titleOf(target: FetchTarget): Int = when (target) {
    FetchTarget.SCHEDULE -> R.string.fetch_confirm_schedule_title
    FetchTarget.GRADES -> R.string.fetch_confirm_grades_title
}

private fun actionOf(target: FetchTarget): Int = when (target) {
    FetchTarget.SCHEDULE -> R.string.fetch_confirm_action
    FetchTarget.GRADES -> R.string.fetch_confirm_action_grades
}

/** 代价说明按目标分文案：课表会入公共池，成绩只覆盖本机、不入池。 */
private fun warningOf(target: FetchTarget): Int = when (target) {
    FetchTarget.SCHEDULE -> R.string.fetch_confirm_warning
    FetchTarget.GRADES -> R.string.fetch_confirm_warning_grades
}