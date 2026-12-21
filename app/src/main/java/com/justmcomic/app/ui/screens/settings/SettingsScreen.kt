package com.justmcomic.app.ui.screens.settings

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.data.model.ClientProtocolMode
import com.justmcomic.app.data.model.NetworkDispatchMode
import com.justmcomic.app.data.model.ProxyType
import com.justmcomic.app.data.model.ReaderMode
import com.justmcomic.app.data.model.ThemeMode
import com.justmcomic.app.data.model.ThemePalette
import com.justmcomic.app.ui.theme.themePalettePreviewColors
import com.justmcomic.app.ui.components.ExpressiveMorphingLoadingIndicator
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeDomains by viewModel.activeDomains.collectAsStateWithLifecycle()
    val activeImageDomains by viewModel.activeImageDomains.collectAsStateWithLifecycle()
    val domainLatencies by viewModel.domainLatencies.collectAsStateWithLifecycle()
    val imageDomainLatencies by viewModel.imageDomainLatencies.collectAsStateWithLifecycle()
    val isProbing by viewModel.isProbingDomains.collectAsStateWithLifecycle()
    val cacheBytes by viewModel.imageCacheSizeBytes.collectAsStateWithLifecycle()
    val offlineBytes by viewModel.offlineStorageBytes.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var showCustomDomainsDialog by remember { mutableStateOf(false) }
    var showCustomImagesDialog by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var confirmClearOffline by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.toastEvent.collect { snackbarHostState.showSnackbar(it) }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            MediumTopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Client & Network
            item(key = "sec_network") {
                SettingsGroupCard(title = "客户端协议与网络") {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("接口协议模式", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ClientProtocolMode.entries.forEachIndexed { idx, mode ->
                                SegmentedButton(
                                    selected = settings.clientMode == mode,
                                    onClick = { viewModel.setClientMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, ClientProtocolMode.entries.size),
                                ) {
                                    Text(if (mode == ClientProtocolMode.API) "加密 API (推荐)" else "网页端 HTML")
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("请求调度策略", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            NetworkDispatchMode.entries.forEachIndexed { idx, mode ->
                                SegmentedButton(
                                    selected = settings.networkDispatchMode == mode,
                                    onClick = { viewModel.setNetworkDispatchMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, NetworkDispatchMode.entries.size),
                                ) {
                                    Text(
                                        if (mode == NetworkDispatchMode.BALANCED_HEDGED) {
                                            "智能竞速 (推荐)"
                                        } else {
                                            "传统顺序"
                                        }
                                    )
                                }
                            }
                        }
                        Text(
                            text = if (settings.networkDispatchMode == NetworkDispatchMode.BALANCED_HEDGED) {
                                "探测并发竞速；幂等 GET 超过阈值 (API 1.5s / 图片 3s) 时自动向次优节点对冲 1 次，写操作绝不对冲"
                            } else {
                                "保留原有单路顺序失败切换，不发送备用对冲请求"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    ListItem(
                        headlineContent = { Text("主站线路与自定义域名") },
                        supportingContent = {
                            val top = activeDomains.firstOrNull()
                            val rtt = top?.let { domainLatencies[it] }
                            Text(
                                if (settings.customDomains.isEmpty()) {
                                    if (top != null && rtt != null) {
                                        "自动最优: $top (${rtt}ms)"
                                    } else {
                                        "自动选优 (${activeDomains.take(2).joinToString(", ")})"
                                    }
                                } else {
                                    settings.customDomains.joinToString(", ")
                                }
                            )
                        },
                        leadingContent = { Icon(Icons.Rounded.Dns, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { showCustomDomainsDialog = true },
                    )

                    ListItem(
                        headlineContent = { Text("图床 CDN 域名") },
                        supportingContent = {
                            val topImg = activeImageDomains.firstOrNull()
                            val rtt = topImg?.let { imageDomainLatencies[it] }
                            Text(
                                if (settings.customImageDomains.isEmpty()) {
                                    if (topImg != null && rtt != null) {
                                        "自动最优: $topImg (${rtt}ms)"
                                    } else {
                                        "自动选优 (${topImg ?: "-"})"
                                    }
                                } else {
                                    settings.customImageDomains.joinToString(", ")
                                }
                            )
                        },
                        leadingContent = { Icon(Icons.Rounded.Image, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { showCustomImagesDialog = true },
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        FilledTonalButton(
                            onClick = viewModel::discoverDomains,
                            enabled = !isProbing,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (isProbing) {
                                ExpressiveMorphingLoadingIndicator(size = 20.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("正在测速并选取最佳线路…")
                            } else {
                                Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("自动测速并选取最佳线路")
                            }
                        }
                    }

                    ListItem(
                        headlineContent = { Text("网络代理") },
                        supportingContent = {
                            Text(
                                if (settings.proxyType == ProxyType.DIRECT) {
                                    "直连 (未使用代理)"
                                } else {
                                    "${settings.proxyType.name} ${settings.proxyHost}:${settings.proxyPort}"
                                }
                            )
                        },
                        leadingContent = { Icon(Icons.Rounded.VpnKey, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { showProxyDialog = true },
                    )

                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("内容语言偏好", style = MaterialTheme.typography.labelLarge)
                        val langs = listOf("TW" to "繁体中文", "CN" to "简体中文")
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            langs.forEachIndexed { idx, (code, label) ->
                                SegmentedButton(
                                    selected = settings.language.equals(code, ignoreCase = true),
                                    onClick = { viewModel.setLanguage(code) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, langs.size),
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }

                    ListItem(
                        headlineContent = { Text("客户端内存响应缓存") },
                        supportingContent = { Text("缓存详情和搜索结果，来回切换更快") },
                        trailingContent = {
                            Switch(
                                checked = settings.enableClientCache,
                                onCheckedChange = viewModel::setClientCacheEnabled,
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }

            // 2. Appearance
            item(key = "sec_theme") {
                SettingsGroupCard(title = "M3 Expressive 外观") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        ListItem(
                            headlineContent = { Text("系统壁纸动态取色 (Dynamic Color)") },
                            supportingContent = { Text("关闭后可选择预设主题配色") },
                            trailingContent = {
                                Switch(
                                    checked = settings.useDynamicColor,
                                    onCheckedChange = viewModel::setUseDynamicColor,
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }

                    AnimatedVisibility(
                        visible = !settings.useDynamicColor || Build.VERSION.SDK_INT < Build.VERSION_CODES.S,
                    ) {
                        ThemePaletteSelector(
                            selectedPalette = settings.themePalette,
                            onSelectPalette = viewModel::setThemePalette,
                        )
                    }

                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("深浅色模式", style = MaterialTheme.typography.labelLarge)
                        val modes = listOf(
                            ThemeMode.SYSTEM to "跟随系统",
                            ThemeMode.LIGHT to "浅色",
                            ThemeMode.DARK to "深色",
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            modes.forEachIndexed { idx, (mode, label) ->
                                SegmentedButton(
                                    selected = settings.themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }

                    ListItem(
                        headlineContent = { Text("AMOLED 纯黑深色背景") },
                        supportingContent = { Text("深色模式用纯黑底色，OLED 屏幕更省电") },
                        trailingContent = {
                            Switch(
                                checked = settings.useAmoledDark,
                                onCheckedChange = viewModel::setUseAmoledDark,
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }

            // 3. Reader Defaults
            item(key = "sec_reader") {
                SettingsGroupCard(title = "阅读器默认偏好") {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("默认阅读方向", style = MaterialTheme.typography.labelLarge)
                        val modes = listOf(
                            ReaderMode.VERTICAL_WEBTOON to "条漫竖滑",
                            ReaderMode.PAGED_L2R to "左至右",
                            ReaderMode.PAGED_R2L to "右至左",
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            modes.forEachIndexed { idx, (mode, label) ->
                                SegmentedButton(
                                    selected = settings.defaultReaderMode == mode,
                                    onClick = { viewModel.setDefaultReaderMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }

                    ListItem(
                        headlineContent = { Text("音量键翻页") },
                        trailingContent = {
                            Switch(
                                checked = settings.volumeKeyTurnPage,
                                onCheckedChange = viewModel::setVolumeKeyTurnPage,
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )

                    ListItem(
                        headlineContent = { Text("阅读时保持屏幕常亮") },
                        trailingContent = {
                            Switch(
                                checked = settings.keepScreenOn,
                                onCheckedChange = viewModel::setKeepScreenOn,
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }

            // 4. Storage & Cache
            item(key = "sec_storage") {
                SettingsGroupCard(title = "缓存与存储") {
                    ListItem(
                        headlineContent = { Text("清空接口内存缓存") },
                        supportingContent = { Text("清除后重新获取推荐和详情数据") },
                        leadingContent = { Icon(Icons.Rounded.CleaningServices, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(onClick = viewModel::clearClientMemoryCache),
                    )
                    ListItem(
                        headlineContent = { Text("清理图片磁盘与内存缓存") },
                        supportingContent = { Text("当前占用：${formatBytes(cacheBytes)}") },
                        leadingContent = { Icon(Icons.Rounded.Image, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(onClick = viewModel::clearImageDiskCache),
                    )
                    ListItem(
                        headlineContent = { Text("清空所有离线下载漫画") },
                        supportingContent = { Text("当前占用：${formatBytes(offlineBytes)}") },
                        leadingContent = {
                            Icon(
                                Icons.Rounded.DeleteForever,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { confirmClearOffline = true },
                    )
                }
            }
        }
    }

    if (showCustomDomainsDialog) {
        DomainListEditorDialog(
            title = "主站自定义域名（每行一个，留空自动发现）",
            initialText = settings.customDomains.joinToString("\n"),
            onDismiss = { showCustomDomainsDialog = false },
            onSave = {
                viewModel.updateCustomDomains(it)
                showCustomDomainsDialog = false
            },
        )
    }

    if (showCustomImagesDialog) {
        DomainListEditorDialog(
            title = "图床 CDN 域名（每行一个，留空使用内置节点）",
            initialText = settings.customImageDomains.joinToString("\n"),
            onDismiss = { showCustomImagesDialog = false },
            onSave = {
                viewModel.updateCustomImageDomains(it)
                showCustomImagesDialog = false
            },
        )
    }

    if (showProxyDialog) {
        var selectedType by remember { mutableStateOf(settings.proxyType) }
        var host by remember { mutableStateOf(settings.proxyHost) }
        var portText by remember { mutableStateOf(settings.proxyPort.toString()) }

        AlertDialog(
            onDismissRequest = { showProxyDialog = false },
            title = { Text("网络代理设置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ProxyType.entries.forEachIndexed { idx, type ->
                            SegmentedButton(
                                selected = selectedType == type,
                                onClick = { selectedType = type },
                                shape = SegmentedButtonDefaults.itemShape(idx, ProxyType.entries.size),
                            ) {
                                Text(type.name)
                            }
                        }
                    }
                    if (selectedType != ProxyType.DIRECT) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text("代理主机 (如 127.0.0.1)") },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { portText = it.filter(Char::isDigit) },
                            label = { Text("端口 (如 7890)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateProxy(
                            type = selectedType,
                            host = host,
                            port = portText.toIntOrNull() ?: 7890,
                        )
                        showProxyDialog = false
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showProxyDialog = false }) { Text("取消") }
            },
        )
    }

    if (confirmClearOffline) {
        AlertDialog(
            onDismissRequest = { confirmClearOffline = false },
            title = { Text("清空所有离线下载？") },
            text = { Text("会删除所有已下载的图片和记录，无法恢复。") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearOfflineDownloads()
                        confirmClearOffline = false
                    },
                ) { Text("确认清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearOffline = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun ThemePaletteSelector(
    selectedPalette: ThemePalette,
    onSelectPalette: (ThemePalette) -> Unit,
) {
    val options = remember {
        listOf(
            ThemePalette.CORAL_ROSE to "默认",
            ThemePalette.TEAL_BLUE to "青蓝",
            ThemePalette.AMBER to "橙黄",
            ThemePalette.GREEN to "绿色",
            ThemePalette.NEUTRAL to "灰色",
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("主题配色", style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            options.forEach { (palette, label) ->
                val isSelected = selectedPalette == palette
                val (primaryColor, containerColor) = themePalettePreviewColors(palette)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectPalette(palette) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(containerColor)
                            .then(
                                if (isSelected) {
                                    Modifier.border(2.dp, primaryColor, CircleShape)
                                } else {
                                    Modifier.border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant,
                                        CircleShape,
                                    )
                                }
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(primaryColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "已选中",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun DomainListEditorDialog(
    title: String,
    initialText: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                minLines = 3,
                maxLines = 6,
                placeholder = { Text("example.com") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(onClick = { onSave(text) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}
