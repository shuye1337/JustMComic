package com.justmcomic.app.ui.screens.bookshelf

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.data.model.DownloadStatus
import com.justmcomic.app.data.model.ReadingHistoryRecord
import com.justmcomic.app.ui.common.JmDisplayLabels
import com.justmcomic.app.ui.components.ComicGridCard
import com.justmcomic.app.ui.components.ExpressiveEmptyView
import com.justmcomic.app.ui.components.ExpressiveErrorView
import com.justmcomic.app.ui.components.ExpressiveLoadingView
import com.justmcomic.app.ui.components.PaginationLoadFooter
import com.justmcomic.jm.JmAlbumSummary
import com.justmcomic.jm.JmFavoriteFolder
import com.justmcomic.jm.JmFavoriteOrderBy

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    viewModel: BookshelfViewModel,
    onOpenAlbum: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onOpenReader: (photoId: String, albumId: String, startPage: Int, offlineOnly: Boolean) -> Unit,
    onOpenOfflineAlbum: (String) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
) {
    var currentTab by remember { mutableStateOf(BookshelfTab.FAVORITES) }
    val session by viewModel.session.collectAsStateWithLifecycle()
    val favoritesState by viewModel.favoritesController.state.collectAsStateWithLifecycle()
    val trackingState by viewModel.trackingController.state.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val selectedFolderId by viewModel.selectedFolderId.collectAsStateWithLifecycle()
    val favoriteOrder by viewModel.favoriteOrder.collectAsStateWithLifecycle()
    val history by viewModel.readingHistory.collectAsStateWithLifecycle()
    val offlineAlbums by viewModel.offlineAlbums.collectAsStateWithLifecycle()
    val tasks by viewModel.downloadTasks.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showFolderManageSheet by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renamingFolder by remember { mutableStateOf<JmFavoriteFolder?>(null) }
    var actionTargetAlbum by remember { mutableStateOf<JmAlbumSummary?>(null) }
    var showMoveFolderSheet by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.toastEvent.collect { snackbarHostState.showSnackbar(it) }
    }

    LaunchedEffect(currentTab, session) {
        viewModel.onTabSelected(currentTab)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
                .statusBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("书架", style = MaterialTheme.typography.headlineSmall)
                if (currentTab == BookshelfTab.HISTORY && history.isNotEmpty()) {
                    TextButton(onClick = { confirmClearHistory = true }) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("清空历史")
                    }
                } else if (currentTab == BookshelfTab.FAVORITES && session != null && !session!!.isExpired) {
                    TextButton(onClick = { showFolderManageSheet = true }) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("管理目录")
                    }
                }
            }

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                BookshelfTab.entries.forEachIndexed { idx, tab ->
                    SegmentedButton(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        shape = SegmentedButtonDefaults.itemShape(idx, BookshelfTab.entries.size),
                    ) {
                        Text(tab.title)
                    }
                }
            }

            when (currentTab) {
                BookshelfTab.FAVORITES -> {
                    if (session == null || session!!.isExpired) {
                        ExpressiveEmptyView(
                            title = if (session?.isExpired == true) "登录状态已过期" else "尚未登录账号",
                            subtitle = "登录后可同步云端收藏夹、切换目录并管理收藏本子",
                            icon = Icons.Rounded.Lock,
                            actionLabel = "立即登录",
                            onActionClick = onOpenLogin,
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                item {
                                    FilterChip(
                                        selected = selectedFolderId == "0",
                                        onClick = { viewModel.selectFolder("0") },
                                        label = { Text("全部收藏") },
                                    )
                                }
                                items(folders, key = { it.fid }) { folder ->
                                    FilterChip(
                                        selected = selectedFolderId == folder.fid,
                                        onClick = { viewModel.selectFolder(folder.fid) },
                                        label = { Text(folder.name) },
                                    )
                                }
                            }

                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(JmFavoriteOrderBy.entries) { order ->
                                    FilterChip(
                                        selected = favoriteOrder == order,
                                        onClick = { viewModel.selectFavoriteOrder(order) },
                                        label = { Text(JmDisplayLabels.favoriteOrderByLabel(order)) },
                                    )
                                }
                            }

                            when {
                                favoritesState.isInitialLoading -> ExpressiveLoadingView()
                                favoritesState.initialError != null -> ExpressiveErrorView(
                                    error = favoritesState.initialError!!,
                                    onRetry = { viewModel.favoritesController.refresh() },
                                    onLoginClick = onOpenLogin,
                                    onNetworkSettingsClick = onOpenNetworkSettings,
                                )
                                favoritesState.isEmpty -> ExpressiveEmptyView(
                                    title = "当前收藏夹为空",
                                    subtitle = "长按或从本子详情页收藏喜欢的作品吧",
                                    actionLabel = "刷新",
                                    onActionClick = { viewModel.favoritesController.refresh() },
                                )
                                else -> {
                                    val offlineIds = offlineAlbums.mapTo(HashSet()) { it.album.albumId }
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(3),
                                        contentPadding = PaddingValues(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        items(favoritesState.items, key = { it.id }) { album ->
                                                ComicGridCard(
                                                album = album,
                                                isOfflineDownloaded = album.id in offlineIds,
                                                onClick = { onOpenAlbum(album.id, album.name, album.author) },
                                                onLongClick = { actionTargetAlbum = album },
                                            )
                                        }
                                        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                            LaunchedEffect(favoritesState.items.size, favoritesState.hasMore) {
                                                if (favoritesState.hasMore && !favoritesState.isLoadingMore) {
                                                    viewModel.favoritesController.loadMore()
                                                }
                                            }
                                            PaginationLoadFooter(
                                                isLoadingMore = favoritesState.isLoadingMore,
                                                hasMore = favoritesState.hasMore,
                                                errorMessage = favoritesState.loadMoreError,
                                                onRetry = { viewModel.favoritesController.loadMore() },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                BookshelfTab.TRACKING -> {
                    if (session == null || session!!.isExpired) {
                        ExpressiveEmptyView(
                            title = if (session?.isExpired == true) "登录状态已过期" else "尚未登录账号",
                            subtitle = "登录后可查看正在追更的连载漫画列表",
                            icon = Icons.Rounded.Lock,
                            actionLabel = "立即登录",
                            onActionClick = onOpenLogin,
                        )
                    } else {
                        when {
                            trackingState.isInitialLoading -> ExpressiveLoadingView()
                            trackingState.initialError != null -> ExpressiveErrorView(
                                error = trackingState.initialError!!,
                                onRetry = { viewModel.trackingController.refresh() },
                                onLoginClick = onOpenLogin,
                                onNetworkSettingsClick = onOpenNetworkSettings,
                            )
                            trackingState.isEmpty -> ExpressiveEmptyView(
                                title = "暂无追更记录",
                                subtitle = "在本子详情页点击「追更」即可加入追更列表",
                                actionLabel = "刷新",
                                onActionClick = { viewModel.trackingController.refresh() },
                            )
                            else -> {
                                val offlineIds = offlineAlbums.mapTo(HashSet()) { it.album.albumId }
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(3),
                                    contentPadding = PaddingValues(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    items(trackingState.items, key = { it.id }) { album ->
                                        ComicGridCard(
                                            album = album,
                                            isOfflineDownloaded = album.id in offlineIds,
                                            onClick = { onOpenAlbum(album.id, album.name, album.author) },
                                        )
                                    }
                                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                        LaunchedEffect(trackingState.items.size, trackingState.hasMore) {
                                            if (trackingState.hasMore && !trackingState.isLoadingMore) {
                                                viewModel.trackingController.loadMore()
                                            }
                                        }
                                        PaginationLoadFooter(
                                            isLoadingMore = trackingState.isLoadingMore,
                                            hasMore = trackingState.hasMore,
                                            errorMessage = trackingState.loadMoreError,
                                            onRetry = { viewModel.trackingController.loadMore() },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                BookshelfTab.HISTORY -> {
                    if (history.isEmpty()) {
                        ExpressiveEmptyView(
                            title = "暂无阅读历史",
                            subtitle = "阅读任意本子后会自动记录进度以便下次续读",
                            icon = Icons.Rounded.History,
                        )
                    } else {
                        val offlineIds = offlineAlbums.mapTo(HashSet()) { it.album.albumId }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(history, key = { it.albumId }) { record: ReadingHistoryRecord ->
                                ComicGridCard(
                                    album = JmAlbumSummary(
                                        id = record.albumId,
                                        name = record.albumTitle,
                                        author = record.author,
                                    ),
                                    isOfflineDownloaded = record.albumId in offlineIds,
                                    progressLabel = "第${record.chapterIndex}话 · ${record.pageIndex + 1}/${record.totalPages}",
                                    onClick = {
                                        onOpenReader(
                                            record.photoId,
                                            record.albumId,
                                            record.pageIndex,
                                            false,
                                        )
                                    },
                                    onLongClick = { viewModel.deleteHistoryItem(record.albumId) },
                                )
                            }
                        }
                    }
                }

                BookshelfTab.OFFLINE -> {
                    val activeTasks = tasks.values.filter { it.status != DownloadStatus.COMPLETED }
                    if (offlineAlbums.isEmpty() && activeTasks.isEmpty()) {
                        ExpressiveEmptyView(
                            title = "暂无离线下载",
                            subtitle = "在任意本子详情页点击「离线」即可缓存已解码页面，支持断网阅读",
                            icon = Icons.Rounded.DownloadForOffline,
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (activeTasks.isNotEmpty()) {
                                item(key = "active_tasks_header") {
                                    Text(
                                        text = "下载队列 (${activeTasks.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                    )
                                }
                                items(activeTasks, key = { it.photoId }) { task ->
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "${task.albumTitle} · ${task.chapterTitle}",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = when (task.status) {
                                                            DownloadStatus.QUEUED -> "等待中…"
                                                            DownloadStatus.DOWNLOADING -> "下载中 ${task.downloadedPages}/${task.totalPages}"
                                                            DownloadStatus.PAUSED -> "已暂停 ${task.downloadedPages}/${task.totalPages}"
                                                            DownloadStatus.FAILED -> task.errorMessage ?: "下载失败"
                                                            DownloadStatus.COMPLETED -> "已完成"
                                                        },
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (task.status == DownloadStatus.FAILED) {
                                                            MaterialTheme.colorScheme.error
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                    )
                                                }
                                                if (task.status == DownloadStatus.DOWNLOADING || task.status == DownloadStatus.QUEUED) {
                                                    IconButton(onClick = { viewModel.pauseDownload(task.photoId) }) {
                                                        Icon(Icons.Rounded.Pause, contentDescription = "暂停")
                                                    }
                                                } else {
                                                    val albumWrapper = offlineAlbums.firstOrNull { it.album.albumId == task.albumId }
                                                    val ch = albumWrapper?.chapters?.firstOrNull { it.photoId == task.photoId }
                                                    if (albumWrapper != null && ch != null) {
                                                        IconButton(
                                                            onClick = { viewModel.resumeDownload(albumWrapper.album, ch) },
                                                        ) {
                                                            Icon(Icons.Rounded.PlayArrow, contentDescription = "继续")
                                                        }
                                                    }
                                                }
                                                IconButton(
                                                    onClick = { viewModel.deleteOfflineChapter(task.albumId, task.photoId) },
                                                ) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "删除")
                                                }
                                            }
                                            if (task.totalPages > 0) {
                                                LinearProgressIndicator(
                                                    progress = {
                                                        (task.downloadedPages.toFloat() / task.totalPages).coerceIn(0f, 1f)
                                                    },
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (offlineAlbums.isNotEmpty()) {
                                item(key = "offline_albums_header") {
                                    Text(
                                        text = "已缓存本子 (${offlineAlbums.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                    )
                                }
                                items(offlineAlbums.chunked(3)) { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        rowItems.forEach { entry ->
                                            val doneCount = entry.chapters.count { it.status == DownloadStatus.COMPLETED }
                                            Box(modifier = Modifier.weight(1f)) {
                                                ComicGridCard(
                                                    album = JmAlbumSummary(
                                                        id = entry.album.albumId,
                                                        name = entry.album.title,
                                                        author = entry.album.author,
                                                    ),
                                                    isOfflineDownloaded = doneCount > 0,
                                                    progressLabel = "$doneCount/${entry.chapters.size} 话",
                                                    localCoverPath = entry.album.coverLocalPath,
                                                    onClick = { onOpenOfflineAlbum(entry.album.albumId) },
                                                    onLongClick = { viewModel.deleteOfflineAlbum(entry.album.albumId) },
                                                )
                                            }
                                        }
                                        repeat(3 - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Folder Management Sheet
    if (showFolderManageSheet) {
        ModalBottomSheet(onDismissRequest = { showFolderManageSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("收藏夹目录管理", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = { showCreateFolderDialog = true }) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("新建")
                    }
                }
                if (folders.isEmpty()) {
                    Text("暂无自定义收藏夹", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    folders.forEach { folder ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            ListItem(
                                headlineContent = { Text(folder.name) },
                                trailingContent = {
                                    Row {
                                        IconButton(onClick = { renamingFolder = folder }) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "重命名")
                                        }
                                        IconButton(onClick = { viewModel.deleteFolder(folder) }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "删除")
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showCreateFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("新建收藏夹") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("目录名称") },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createFolder(folderName)
                        showCreateFolderDialog = false
                    },
                    enabled = folderName.isNotBlank(),
                ) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) { Text("取消") }
            },
        )
    }

    renamingFolder?.let { folder ->
        var newName by remember(folder.fid) { mutableStateOf(folder.name) }
        AlertDialog(
            onDismissRequest = { renamingFolder = null },
            title = { Text("重命名收藏夹") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("新名称") },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameFolder(folder, newName)
                        renamingFolder = null
                    },
                    enabled = newName.isNotBlank(),
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renamingFolder = null }) { Text("取消") }
            },
        )
    }

    // Long-press action sheet on a favorite item
    actionTargetAlbum?.let { album ->
        ModalBottomSheet(onDismissRequest = { actionTargetAlbum = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(album.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showMoveFolderSheet = true },
                ) {
                    ListItem(
                        headlineContent = { Text("移动到其他收藏夹") },
                        leadingContent = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null) },
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            viewModel.removeFavoriteAlbum(album.id)
                            actionTargetAlbum = null
                        },
                ) {
                    ListItem(
                        headlineContent = { Text("取消收藏") },
                        leadingContent = { Icon(Icons.Rounded.BookmarkRemove, contentDescription = null) },
                    )
                }
            }
        }
    }

    if (showMoveFolderSheet && actionTargetAlbum != null) {
        val targetAlbum = actionTargetAlbum!!
        ModalBottomSheet(onDismissRequest = { showMoveFolderSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("选择目标收藏夹", style = MaterialTheme.typography.titleMedium)
                folders.forEach { folder ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                viewModel.moveFavoriteAlbum(targetAlbum.id, folder)
                                showMoveFolderSheet = false
                                actionTargetAlbum = null
                            },
                    ) {
                        ListItem(headlineContent = { Text(folder.name) })
                    }
                }
            }
        }
    }

    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("清空阅读历史？") },
            text = { Text("此操作会清除所有本地阅读进度记录，且无法撤销。") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearHistory()
                        confirmClearHistory = false
                    },
                ) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) { Text("取消") }
            },
        )
    }
}
