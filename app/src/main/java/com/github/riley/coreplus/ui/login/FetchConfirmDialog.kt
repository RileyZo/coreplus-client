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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.github.riley.coreplus.R
import com.github.riley.coreplus.domain.model.FetchTarget

/**
 * 拉取确认窗口：已登录、按下拉取按钮之前的一道确认。
 *
 * 一次真实拉取之后约 60 秒内重复请求打回 `429`，并整体覆盖本机已存数据。
 * 标题与按钮文案全由 [target] 选取字符串资源，组件内无课表/成绩专属分支。
 * [cooldownSeconds] 与 [fetching] 由 ViewModel 提供，本 Composable 不读时钟、不做倒计时。
 *
 * @param target 拉取目标，决定标题与按钮文案
 * @param name 会话里的姓名，null 表示后端未下发
 * @param studentId 会话里的学号，null 表示后端未下发
 * @param cooldownSeconds 还需等待的秒数；`0` 表示现在就能拉，按钮可用
 * @param fetching 拉取请求进行中：按钮转为 loading 并禁用
 * @param onConfirm 点击拉取
 * @param onLogout 登出：丢弃本机会话并回到登录窗口，不产生拉取请求；
 *   冷却按学号计时，登出重登录不重置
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
 * 后端契约里姓名与学号均为可选字段；两者都缺失时显示占位说明，
 * 登出入口始终可用，不因身份信息缺失而隐藏。
 *
 * 登出只作废本机会话（内存 + 密文文件），后端无撤销端点，token 在其 TTL 内仍有效。
 * 冷却按学号计时而非按 token，登出不是绕过冷却的手段。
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
                // 拉取进行中禁用登出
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

/** 警告文案按目标分：课表入公共池，成绩只覆盖本机、不入池。 */
private fun warningOf(target: FetchTarget): Int = when (target) {
    FetchTarget.SCHEDULE -> R.string.fetch_confirm_warning
    FetchTarget.GRADES -> R.string.fetch_confirm_warning_grades
}