package com.github.riley.coreplus.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.github.riley.coreplus.BuildConfig
import com.github.riley.coreplus.R

@Composable
fun AboutSoftwareDialog(
    onDismissRequest: () -> Unit
) {
    Dialog(onDismissRequest = onDismissRequest) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp)
            ) {
                // 标题
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(64.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = stringResource(R.string.about_software_name),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            text = stringResource(R.string.about_introduce),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    IconButton(onClick = onDismissRequest) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.action_close),
                        )
                    }
                }

                HorizontalDivider()

                Text(
                    text = stringResource(R.string.about_author),
                    style = MaterialTheme.typography.bodySmall
                )

                HorizontalDivider()

                // 版本信息
                Text(
                    text = stringResource(R.string.about_version_info),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = stringResource(R.string.about_version_code, BuildConfig.VERSION_CODE),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = stringResource(R.string.about_version_name, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodyMedium
                )

                HorizontalDivider()

                // 项目地址
                Text(
                    text = stringResource(R.string.about_project_address),
                    style = MaterialTheme.typography.titleMedium
                )

                LinkedText(
                    prefix = stringResource(R.string.about_frontend),
                    url = stringResource(R.string.about_frontend_address)
                )

                LinkedText(
                    prefix = stringResource(R.string.about_backend),
                    url = stringResource(R.string.about_backend_address)
                )

                HorizontalDivider()

                // 备案信息
                Text(
                    text = stringResource(R.string.about_filing_info),
                    style = MaterialTheme.typography.titleMedium
                )
                LinkedText(
                    url = stringResource(R.string.about_filing_link),
                    linkText = stringResource(R.string.about_icp_filing_number)
                )
            }
        }
    }
}

/**
 * 一行「可选前缀 + 可点击链接」文本。
 *
 * 点击由 [LinkAnnotation.Url] 默认交给 LocalUriHandler 处理，无需额外的点击逻辑。
 */
@Composable
private fun LinkedText(
    url: String,
    modifier: Modifier = Modifier,
    prefix: String? = null,
    linkText: String = url,
    style: TextStyle = MaterialTheme.typography.bodyMedium
) {
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = MaterialTheme.colorScheme.primary,
            textDecoration = TextDecoration.Underline
        )
    )
    Text(
        text = buildAnnotatedString {
            if (prefix != null) append(prefix)
            withLink(LinkAnnotation.Url(url = url, styles = linkStyles)) {
                append(linkText)
            }
        },
        style = style,
        modifier = modifier
    )
}