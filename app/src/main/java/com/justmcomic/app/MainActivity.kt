package com.justmcomic.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.LocalImageLoader
import com.justmcomic.app.ui.navigation.JustMComicNavHost
import com.justmcomic.app.ui.theme.JustMComicTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as JustMComicApplication).container

        setContent {
            val settings by container.settingsRepository.settings.collectAsStateWithLifecycle()

            @Suppress("DEPRECATION")
            CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
                JustMComicTheme(
                    themeMode = settings.themeMode,
                    dynamicColor = settings.useDynamicColor,
                    themePalette = settings.themePalette,
                    useAmoledDark = settings.useAmoledDark,
                ) {
                    JustMComicNavHost(container = container)

                    if (!settings.hasAcceptedDisclaimer) {
                        FirstLaunchDisclaimerDialog(
                            onAccept = {
                                container.settingsRepository.update {
                                    it.copy(hasAcceptedDisclaimer = true)
                                }
                            },
                            onExit = { finishAffinity() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FirstLaunchDisclaimerDialog(
    onAccept: () -> Unit,
    onExit: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
        title = {
            Text(
                text = "免责声明",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "JustMComic 是一款开源的第三方阅读工具，仅供个人学习与技术交流使用。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "• 本应用不制作、不存储、也不分发任何漫画或小说内容，所有数据均来自第三方站点公开接口。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "• 请遵守所在地区的法律法规，不要将本应用用于任何违法违规用途。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "• 使用过程中产生的网络访问、账号操作及相关法律责任，由使用者自行承担。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "• 若你未满当地法定成年年龄，请立即退出并卸载本应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "点击「我已知晓并同意」即表示你已阅读并接受以上内容。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onExit) {
                Text("退出")
            }
        },
        confirmButton = {
            Button(onClick = onAccept) {
                Text("我已知晓并同意")
            }
        },
    )
}
