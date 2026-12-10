package com.github.riley.coreplus.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.riley.coreplus.BuildConfig
import com.github.riley.coreplus.R
import com.github.riley.coreplus.ui.theme.ThemeViewModel

@Composable
fun AboutSoftwareDialog(
    onDismissRequest: () -> Unit,
    viewModel: ThemeViewModel = hiltViewModel()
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
                    Text(
                        text = stringResource(R.string.about_software_name),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismissRequest) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.action_close),
                        )
                    }
                }

                HorizontalDivider()

                // 版本信息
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
                    style = MaterialTheme.typography.bodyLarge
                )

                val frontendAddressAnnotated = buildAnnotatedString {
                    append(stringResource(R.string.about_frontend))
                    withLink(
                        LinkAnnotation.Url(
                            url = stringResource(R.string.about_frontend_address),
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = Color.Blue,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) {
                        append(stringResource(R.string.about_frontend_address))
                    }
                }
                Text(frontendAddressAnnotated)

                val backendAddressAnnotated = buildAnnotatedString {
                    append(stringResource(R.string.about_backend))
                    withLink(
                        LinkAnnotation.Url(
                            url = stringResource(R.string.about_backend_address),
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = Color.Blue,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) {
                        append(stringResource(R.string.about_backend_address))
                    }
                }
                Text(backendAddressAnnotated)

                HorizontalDivider()

                // 备案信息
                val filingInfoAnnotated = buildAnnotatedString {
                    withLink(
                        LinkAnnotation.Url(
                            url = stringResource(R.string.about_filing_link),
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = Color.Blue,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) {
                        append(stringResource(R.string.about_icp_filing_number))
                    }
                }
                Text(filingInfoAnnotated)
            }
        }
    }
}