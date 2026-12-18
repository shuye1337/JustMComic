package com.justmcomic.app.ui.screens.bookshelf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.model.DownloadStatus
import com.justmcomic.app.ui.components.ExpressiveEmptyView
import com.justmcomic.app.ui.components.JmCoverImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineAlbumDetailScreen(
    albumId: String,
    offlineDownloadManager: OfflineDownloadManager,
    onBack: () -> Unit,
    onOpenReader: (photoId: String, albumId: String, startPage: Int, offlineOnly: Boolean) -> Unit,
    onOpenOnlineDetail: (String) -> Unit,
) {
    val offlineAlbums by offlineDownloadManager.offlineAlbums.collectAsStateWithLifecycle()
    val entry = offlineAlbums.firstOrNull { it.album.albumId == albumId }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumTopAppBar(
                title = {
                    Text(
                        text = entry?.album?.title ?: "离线详情",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { onOpenOnlineDetail(albumId) }) {
                        Icon(Icons.Rounded.Info, contentDescription = "在线详情")
                    }
                    IconButton(
                        onClick = {
                            offlineDownloadManager.deleteAlbum(albumId)
                            onBack()
                        },
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = "删除整本")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        if (entry == null) {
            ExpressiveEmptyView(
                title = "离线内容不存在或已被清除",
                subtitle = "请返回书架查看其他内容",
                modifier = Modifier.padding(innerPadding),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .width(96.dp)
                                .aspectRatio(3f / 4f),
                        ) {
                            JmCoverImage(
                                albumId = entry.album.albumId,
                                contentDescription = entry.album.title,
                                localCoverPath = entry.album.coverLocalPath,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = entry.album.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = entry.album.author,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "已缓存 ${entry.chapters.size} 个章节",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                items(entry.chapters, key = { it.photoId }) { chapter ->
                    val isComplete = chapter.status == DownloadStatus.COMPLETED
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(enabled = isComplete || chapter.downloadedPages > 0) {
                                onOpenReader(chapter.photoId, albumId, 0, true)
                            },
                    ) {
                        ListItem(
                            headlineContent = { Text(chapter.title) },
                            supportingContent = {
                                Text(
                                    text = "${chapter.downloadedPages}/${chapter.pageCount} 页 · ${chapter.status.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            trailingContent = {
                                Row {
                                    if (!isComplete) {
                                        IconButton(
                                            onClick = { offlineDownloadManager.resumeChapter(entry.album, chapter) },
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = "继续下载")
                                        }
                                    }
                                    IconButton(
                                        onClick = { offlineDownloadManager.deleteChapter(albumId, chapter.photoId) },
                                    ) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "删除章节")
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
