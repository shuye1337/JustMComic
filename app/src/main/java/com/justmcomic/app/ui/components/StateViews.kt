package com.justmcomic.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.justmcomic.jm.JmAuthExpiredException
import com.justmcomic.jm.JmMissingContentException
import com.justmcomic.jm.JmRetryExhaustedException

data class UiErrorInfo(
    val title: String,
    val message: String,
    val isAuthExpired: Boolean = false,
    val isMissingContent: Boolean = false,
)

object JmErrorMapper {
    fun map(error: Throwable): UiErrorInfo = when (error) {
        is JmAuthExpiredException -> UiErrorInfo(
            title = "需要登录或会话已过期",
            message = error.message ?: "请先登录账号后再执行此操作。",
            isAuthExpired = true,
        )
        is JmMissingContentException -> UiErrorInfo(
            title = "内容无法访问",
            message = error.message ?: "该漫画或章节不存在，或仅限登录用户查看。",
            isMissingContent = true,
        )
        is JmRetryExhaustedException -> UiErrorInfo(
            title = "所有可用节点请求失败",
            message = buildString {
                append("已尝试 ${error.errors.size} 次连接仍未能成功。")
                error.errors.lastOrNull()?.error?.message?.let { last ->
                    append("\n最近错误：$last")
                }
            },
        )
        else -> UiErrorInfo(
            title = "请求出现异常",
            message = error.message ?: "未知网络或解析错误，请稍后重试。",
        )
    }
}

@Composable
fun ExpressiveLoadingView(
    message: String = "正在加载精彩内容…",
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ExpressiveMorphingLoadingIndicator(size = 56.dp)
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ExpressiveErrorView(
    error: UiErrorInfo,
    onRetry: (() -> Unit)? = null,
    onLoginClick: (() -> Unit)? = null,
    onNetworkSettingsClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (error.isAuthExpired) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    modifier = Modifier.size(64.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when {
                                error.isAuthExpired -> Icons.Rounded.Lock
                                error.isMissingContent -> Icons.Rounded.SearchOff
                                else -> Icons.Rounded.CloudOff
                            },
                            contentDescription = null,
                            tint = if (error.isAuthExpired) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }

                Text(
                    text = error.title,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = error.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if ((error.isAuthExpired || error.isMissingContent) && onLoginClick != null) {
                        Button(onClick = onLoginClick) {
                            Text("去登录")
                        }
                    }
                    if (onRetry != null) {
                        if (error.isAuthExpired && onLoginClick != null) {
                            FilledTonalButton(onClick = onRetry) { Text("重试") }
                        } else {
                            Button(onClick = onRetry) { Text("重试") }
                        }
                    }
                    if (!error.isAuthExpired && onNetworkSettingsClick != null) {
                        FilledTonalButton(onClick = onNetworkSettingsClick) {
                            Text("线路设置")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExpressiveEmptyView(
    title: String,
    subtitle: String,
    icon: ImageVector = Icons.Rounded.Inbox,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onActionClick != null) {
                Spacer(modifier = Modifier.height(4.dp))
                FilledTonalButton(onClick = onActionClick) {
                    Text(actionLabel)
                }
            }
        }
    }
}
