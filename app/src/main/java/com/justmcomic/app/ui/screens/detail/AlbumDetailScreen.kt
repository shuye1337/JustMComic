package com.justmcomic.app.ui.screens.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.data.model.DownloadStatus
import com.justmcomic.app.ui.components.ComicHorizontalCard
import com.justmcomic.app.ui.components.CommentComposerBar
import com.justmcomic.app.ui.components.CommentThreadCard
import com.justmcomic.app.ui.components.ExpressiveConnectedButton
import com.justmcomic.app.ui.components.ExpressiveMorphingLoadingIndicator
import com.justmcomic.app.ui.components.ExpressiveSplitButton
import com.justmcomic.app.ui.components.JmCoverImage
import com.justmcomic.app.ui.components.PaginationLoadFooter
import com.justmcomic.app.ui.components.ShimmerBox
import com.justmcomic.jm.JmAlbumDetail
import com.justmcomic.jm.JmAlbumSummary
import com.justmcomic.jm.JmEpisode
import com.justmcomic.jm.JmSearchTarget
import kotlinx.coroutines.launch

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
)
@Composable
fun AlbumDetailScreen(
    viewModel: AlbumDetailViewModel,
    onBack: () -> Unit,
    onOpenReader: (photoId: String, albumId: String, startPage: Int, offlineOnly: Boolean) -> Unit,
    onOpenSearch: (query: String, target: JmSearchTarget) -> Unit,
    onOpenAlbum: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val history by viewModel.readingHistory.collectAsStateWithLifecycle()
    val downloadedPhotoIds by viewModel.downloadedPhotoIds.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val commentsState by viewModel.commentsController.state.collectAsStateWithLifecycle()
    val commentDraft by viewModel.commentDraft.collectAsStateWithLifecycle()
    val replyTarget by viewModel.replyTarget.collectAsStateWithLifecycle()
    val isSpoilerDraft by viewModel.isSpoilerDraft.collectAsStateWithLifecycle()
    val isSubmittingComment by viewModel.isSubmittingComment.collectAsStateWithLifecycle()

    var showChapterPickerSheet by remember { mutableStateOf(false) }
    var showCommentsSheet by remember { mutableStateOf(false) }
    var showFolderSheet by remember { mutableStateOf(false) }
    var showDownloadSheet by remember { mutableStateOf(false) }
    var expandDescription by remember { mutableStateOf(false) }
    var showFullTitle by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    LaunchedEffect(Unit) {
        viewModel.toastEvent.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }
    LaunchedEffect(Unit) {
        viewModel.requireLoginEvent.collect {
            onOpenLogin()
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            MediumTopAppBar(
                title = {
                    Text(
                        text = state.album?.oname
                            ?: state.previewTitle.ifBlank { history?.albumTitle ?: "JM${state.albumId}" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                actions = {
                    val activeAlbumId = state.album?.albumId ?: state.albumId
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("JM ID", "JM$activeAlbumId"))
                            scope.launch { snackbarHostState.showSnackbar("已复制车号 JM$activeAlbumId") }
                        },
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "复制车号")
                    }
                    IconButton(onClick = { viewModel.loadAlbum(showRefreshing = true) }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { viewModel.loadAlbum(showRefreshing = true) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val album = state.album
            val activeAlbumId = album?.albumId ?: state.albumId
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Hero Header (renders immediately from albumId + preview metadata)
                item(key = "hero") {
                    AlbumHeroSection(
                        albumId = activeAlbumId,
                        album = album,
                        fallbackTitle = state.previewTitle.ifBlank { history?.albumTitle ?: "JM$activeAlbumId" },
                        fallbackAuthor = state.previewAuthor.ifBlank { history?.author.orEmpty() },
                        showFullTitle = showFullTitle,
                        onToggleTitle = { showFullTitle = !showFullTitle },
                        isOfflineFallback = state.isOfflineFallback,
                    )
                }

                // Primary CTA SplitButton + Action ButtonGroup (readable immediately)
                item(key = "actions") {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val episodes = album?.episodeList.orEmpty()
                        val resumePhotoId = history?.photoId?.takeIf { pid ->
                            episodes.isEmpty() || episodes.any { it.photoId == pid }
                        } ?: episodes.firstOrNull()?.photoId ?: activeAlbumId
                        val resumePage = if (history?.photoId == resumePhotoId) {
                            history?.pageIndex ?: 0
                        } else {
                            0
                        }
                        val ctaText = if (history != null && history!!.photoId == resumePhotoId) {
                            "继续阅读 第${history!!.chapterIndex}话 · P.${history!!.pageIndex + 1}"
                        } else {
                            "开始阅读"
                        }

                        ExpressiveSplitButton(
                            text = ctaText,
                            icon = Icons.Rounded.PlayArrow,
                            onPrimaryClick = {
                                onOpenReader(
                                    resumePhotoId,
                                    activeAlbumId,
                                    resumePage,
                                    state.isOfflineFallback,
                                )
                            },
                            onTrailingClick = {
                                if (album != null) {
                                    showChapterPickerSheet = true
                                } else {
                                    scope.launch { snackbarHostState.showSnackbar("章节目录加载中，可直接点击开始阅读") }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val actionsEnabled = album != null
                            ExpressiveConnectedButton(
                                label = if (album?.isFavorite == true) "已收藏" else "收藏",
                                icon = if (album?.isFavorite == true) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                selected = album?.isFavorite == true,
                                enabled = actionsEnabled && !state.isFavoriteBusy && !state.isOfflineFallback,
                                onClick = { viewModel.toggleFavorite() },
                                isFirst = true,
                            )
                            ExpressiveConnectedButton(
                                label = "移入目录",
                                icon = Icons.Rounded.FolderShared,
                                selected = false,
                                enabled = actionsEnabled && !state.isOfflineFallback,
                                onClick = {
                                    viewModel.loadFavoriteFolders()
                                    showFolderSheet = true
                                },
                            )
                            ExpressiveConnectedButton(
                                label = when {
                                    album == null -> "点赞"
                                    album.liked -> "已赞 ${album.likes}"
                                    else -> "赞 ${album.likes}"
                                },
                                icon = if (album?.liked == true) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                selected = album?.liked == true,
                                enabled = actionsEnabled && !state.isLikeBusy && !state.isOfflineFallback,
                                onClick = { viewModel.likeAlbum() },
                            )
                            ExpressiveConnectedButton(
                                label = "离线",
                                icon = if (album != null && downloadedPhotoIds.size == album.episodeList.size && downloadedPhotoIds.isNotEmpty()) {
                                    Icons.Rounded.DownloadDone
                                } else {
                                    Icons.Rounded.Download
                                },
                                selected = downloadedPhotoIds.isNotEmpty(),
                                enabled = actionsEnabled,
                                onClick = { showDownloadSheet = true },
                                isLast = true,
                            )
                        }
                    }
                }

                if (album == null) {
                    if (state.isLoading) {
                        item(key = "detail_skeleton") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    repeat(4) {
                                        ShimmerBox(
                                            modifier = Modifier
                                                .width(68.dp)
                                                .height(28.dp),
                                            shape = RoundedCornerShape(12.dp),
                                        )
                                    }
                                }
                                ShimmerBox(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(84.dp),
                                    shape = RoundedCornerShape(20.dp),
                                )
                                ShimmerBox(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                    shape = RoundedCornerShape(14.dp),
                                )
                            }
                        }
                    } else if (state.error != null) {
                        item(key = "detail_error_card") {
                            val err = state.error!!
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(err.title, style = MaterialTheme.typography.titleSmall)
                                    Text(err.message, style = MaterialTheme.typography.bodySmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = { viewModel.loadAlbum(showRefreshing = false) }) {
                                            Text("重试加载详情")
                                        }
                                        if (err.isAuthExpired || err.isMissingContent) {
                                            FilledTonalButton(onClick = onOpenLogin) { Text("去登录") }
                                        } else {
                                            FilledTonalButton(onClick = onOpenNetworkSettings) { Text("线路设置") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Metadata Pills (Authors, Works, Actors, Tags)
                    item(key = "tags_meta") {
                        AlbumMetadataChips(
                            album = album,
                            onChipClick = onOpenSearch,
                        )
                    }

                    // Description
                    if (album.description.isNotBlank()) {
                        item(key = "description") {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .animateContentSize()
                                    .clickable { expandDescription = !expandDescription },
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(
                                        text = "简介",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = album.description,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = if (expandDescription) Int.MAX_VALUE else 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // Chapters Section
                    if (album.episodeList.isNotEmpty()) {
                        item(key = "chapters") {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "章节目录 (${album.episodeList.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (viewModel.isApiMode && !state.isOfflineFallback) {
                                        FilterChip(
                                            selected = state.isTracked == true,
                                            enabled = !state.isTrackingBusy,
                                            onClick = { viewModel.toggleTracking() },
                                            label = { Text(if (state.isTracked == true) "已追更" else "追更") },
                                        )
                                    }
                                    if (album.episodeList.size > 6) {
                                        TextButton(onClick = { showChapterPickerSheet = true }) {
                                            Text("全部展开")
                                        }
                                    }
                                }
                                val previewEpisodes = album.episodeList.take(12)
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    previewEpisodes.forEachIndexed { idx, ep ->
                                        val isLastRead = history?.photoId == ep.photoId
                                        val isDownloaded = ep.photoId in downloadedPhotoIds
                                        val task = downloadTasks[ep.photoId]
                                        ChapterPill(
                                            episode = ep,
                                            displayIndex = idx + 1,
                                            isLastRead = isLastRead,
                                            isDownloaded = isDownloaded,
                                            isDownloading = task?.status == DownloadStatus.DOWNLOADING || task?.status == DownloadStatus.QUEUED,
                                            onClick = {
                                                val p = if (isLastRead) history!!.pageIndex else 0
                                                onOpenReader(ep.photoId, album.albumId, p, state.isOfflineFallback)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Related Comics
                    if (album.relatedList.isNotEmpty()) {
                        item(key = "related") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "相关推荐",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(album.relatedList, key = { it.id }) { rel ->
                                        ComicHorizontalCard(
                                            album = JmAlbumSummary(
                                                id = rel.id,
                                                name = rel.name,
                                                author = rel.author,
                                                description = rel.description,
                                                image = rel.image,
                                            ),
                                            onClick = { onOpenAlbum(rel.id, rel.name, rel.author) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Comments Preview Header
                item(key = "comments_header") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { showCommentsSheet = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Comment,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column {
                                    Text(
                                        text = "评论区 (${commentsState.total ?: album?.commentCount ?: 0})",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = "点击展开全部评论、剧透与嵌套回复",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            FilledTonalIconButton(onClick = { showCommentsSheet = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.RateReview,
                                    contentDescription = "查看或发表评论",
                                )
                            }
                        }
                    }
                }

                // Preview first 3 comments inline
                items(commentsState.items.take(3), key = { "preview_${it.commentId}" }) { comment ->
                    CommentThreadCard(
                        comment = comment,
                        onReplyClick = { target ->
                            viewModel.setReplyTarget(target)
                            showCommentsSheet = true
                        },
                        canDeleteComment = viewModel::canDeleteComment,
                        onDeleteClick = viewModel::deleteComment,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }

    // Chapter Picker BottomSheet
    if (showChapterPickerSheet && state.album != null) {
        val album = state.album!!
        ModalBottomSheet(onDismissRequest = { showChapterPickerSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    text = "选择章节 (${album.episodeList.size})",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                LazyColumn(
                    modifier = Modifier.height(400.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(album.episodeList, key = { _, ep -> ep.photoId }) { idx, ep ->
                        val isLastRead = history?.photoId == ep.photoId
                        val isDownloaded = ep.photoId in downloadedPhotoIds
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isLastRead) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    showChapterPickerSheet = false
                                    val p = if (isLastRead) history!!.pageIndex else 0
                                    onOpenReader(ep.photoId, album.albumId, p, state.isOfflineFallback)
                                },
                        ) {
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = ep.title.ifBlank { "第${idx + 1}話" },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                supportingContent = if (isLastRead) {
                                    { Text("上次读到第 ${history!!.pageIndex + 1} 页") }
                                } else null,
                                trailingContent = {
                                    if (isDownloaded) {
                                        Icon(
                                            imageVector = Icons.Rounded.DownloadDone,
                                            contentDescription = "已离线",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // Comments Expandable BottomSheet (drag handle pulls to fullscreen)
    if (showCommentsSheet) {
        val commentsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
        ModalBottomSheet(
            onDismissRequest = { showCommentsSheet = false },
            sheetState = commentsSheetState,
            dragHandle = { BottomSheetDefaults.DragHandle() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .imePadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "全部评论 (${commentsState.total ?: state.album?.commentCount ?: 0})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(onClick = { viewModel.commentsController.refresh() }) {
                        Text("刷新")
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (commentsState.isInitialLoading) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                ExpressiveMorphingLoadingIndicator()
                            }
                        }
                    }
                    items(commentsState.items, key = { it.commentId }) { comment ->
                        CommentThreadCard(
                            comment = comment,
                            onReplyClick = { viewModel.setReplyTarget(it) },
                            canDeleteComment = viewModel::canDeleteComment,
                            onDeleteClick = viewModel::deleteComment,
                        )
                    }
                    if (!commentsState.isInitialLoading) {
                        item {
                            LaunchedEffect(commentsState.items.size, commentsState.hasMore) {
                                if (commentsState.hasMore && !commentsState.isLoadingMore) {
                                    viewModel.commentsController.loadMore()
                                }
                            }
                            PaginationLoadFooter(
                                isLoadingMore = commentsState.isLoadingMore,
                                hasMore = commentsState.hasMore,
                                errorMessage = commentsState.loadMoreError,
                                onRetry = { viewModel.commentsController.loadMore() },
                            )
                        }
                    }
                }

                CommentComposerBar(
                    text = commentDraft,
                    onTextChange = viewModel::onCommentDraftChange,
                    replyTarget = replyTarget,
                    onClearReply = { viewModel.setReplyTarget(null) },
                    isSpoiler = isSpoilerDraft,
                    onSpoilerChange = viewModel::setSpoilerDraft,
                    showSpoilerToggle = !viewModel.isApiMode,
                    isSubmitting = isSubmittingComment,
                    onSubmit = viewModel::submitComment,
                )
            }
        }
    }

    // Move Favorite Folder Sheet
    if (showFolderSheet) {
        ModalBottomSheet(onDismissRequest = { showFolderSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("选择收藏夹目录", style = MaterialTheme.typography.titleMedium)
                if (state.isLoadingFolders) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExpressiveMorphingLoadingIndicator()
                    }
                } else if (state.folders.isEmpty()) {
                    Text(
                        text = "暂无自定义收藏夹，请先在「书架 -> 收藏」中创建目录。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    state.folders.forEach { folder ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    showFolderSheet = false
                                    viewModel.moveToFolder(folder)
                                },
                        ) {
                            ListItem(
                                headlineContent = { Text(folder.name) },
                                leadingContent = {
                                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null)
                                },
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    // Offline Chapter Multi-Select Download Sheet
    if (showDownloadSheet && state.album != null) {
        val episodes = state.album!!.episodeList
        val selectedIds = remember {
            mutableStateListOf<String>().apply {
                episodes.filter { it.photoId !in downloadedPhotoIds }.forEach { add(it.photoId) }
            }
        }
        ModalBottomSheet(onDismissRequest = { showDownloadSheet = false }) {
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
                    Text("离线下载章节", style = MaterialTheme.typography.titleMedium)
                    TextButton(
                        onClick = {
                            selectedIds.clear()
                            episodes.filter { it.photoId !in downloadedPhotoIds }
                                .forEach { selectedIds.add(it.photoId) }
                        },
                    ) {
                        Text("全选未下载")
                    }
                }
                LazyColumn(
                    modifier = Modifier.height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(episodes, key = { _, e -> e.photoId }) { idx, ep ->
                        val alreadyDone = ep.photoId in downloadedPhotoIds
                        val checked = alreadyDone || ep.photoId in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !alreadyDone) {
                                    if (ep.photoId in selectedIds) {
                                        selectedIds.remove(ep.photoId)
                                    } else {
                                        selectedIds.add(ep.photoId)
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = if (alreadyDone) null else { isChecked ->
                                    if (isChecked) {
                                        if (ep.photoId !in selectedIds) selectedIds.add(ep.photoId)
                                    } else {
                                        selectedIds.remove(ep.photoId)
                                    }
                                },
                            )
                            Text(
                                text = ep.title.ifBlank { "第${idx + 1}話" },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            if (alreadyDone) {
                                Text(
                                    text = "已缓存",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                Button(
                    onClick = {
                        val chosen = episodes.filter { it.photoId in selectedIds }
                        if (chosen.isNotEmpty()) {
                            viewModel.downloadChapters(chosen)
                        }
                        showDownloadSheet = false
                    },
                    enabled = selectedIds.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("下载所选 (${selectedIds.size} 话)")
                }
            }
        }
    }
}

@Composable
private fun AlbumHeroSection(
    albumId: String,
    album: JmAlbumDetail?,
    fallbackTitle: String,
    fallbackAuthor: String,
    showFullTitle: Boolean,
    onToggleTitle: () -> Unit,
    isOfflineFallback: Boolean,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        // Blurred Backdrop
        val bgModifier = Modifier
            .matchParentSize()
            .alpha(0.32f)
            .let { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) it.blur(26.dp) else it }

        JmCoverImage(
            albumId = albumId,
            contentDescription = null,
            size = "",
            modifier = bgModifier,
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to MaterialTheme.colorScheme.background.copy(alpha = 0.25f),
                        0.75f to MaterialTheme.colorScheme.background.copy(alpha = 0.88f),
                        1f to MaterialTheme.colorScheme.background,
                    )
                ),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .width(122.dp)
                    .aspectRatio(3f / 4f),
            ) {
                JmCoverImage(
                    albumId = albumId,
                    contentDescription = album?.name ?: fallbackTitle,
                    size = "_3x4",
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onToggleTitle),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "JM$albumId",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    if (isOfflineFallback) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = "离线副本",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                Text(
                    text = if (album != null) {
                        if (showFullTitle) album.name else album.oname
                    } else {
                        fallbackTitle
                    },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = if (showFullTitle) 5 else 3,
                    overflow = TextOverflow.Ellipsis,
                )

                val authorText = album?.authors?.joinToString(", ")?.ifBlank { album.author }
                    ?: fallbackAuthor
                if (authorText.isNotBlank()) {
                    Text(
                        text = authorText,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (album != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (album.views.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Visibility,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = album.views,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (album.pageCount > 0) {
                            Text(
                                text = "${album.pageCount}P",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (album.pubDate.isNotBlank()) {
                            Text(
                                text = album.pubDate,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    ShimmerBox(
                        modifier = Modifier
                            .width(120.dp)
                            .height(14.dp),
                        shape = RoundedCornerShape(6.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlbumMetadataChips(
    album: JmAlbumDetail,
    onChipClick: (String, JmSearchTarget) -> Unit,
) {
    val entries = buildList {
        album.authors.forEach { add(Triple(it, JmSearchTarget.AUTHOR, "作者: $it")) }
        album.works.forEach { add(Triple(it, JmSearchTarget.WORK, "作品: $it")) }
        album.actors.forEach { add(Triple(it, JmSearchTarget.ACTOR, "角色: $it")) }
        album.tags.forEach { add(Triple(it, JmSearchTarget.TAG, it)) }
    }
    if (entries.isEmpty()) return

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        entries.forEach { (raw, target, display) ->
            val isMeta = target != JmSearchTarget.TAG
            AssistChip(
                onClick = { onChipClick(raw, target) },
                label = { Text(display, style = MaterialTheme.typography.labelMedium) },
                shape = RoundedCornerShape(12.dp),
                colors = if (isMeta) {
                    AssistChipDefaults.assistChipColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                } else {
                    AssistChipDefaults.assistChipColors()
                },
            )
        }
    }
}

@Composable
private fun ChapterPill(
    episode: JmEpisode,
    displayIndex: Int,
    isLastRead: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = when {
        isLastRead -> MaterialTheme.colorScheme.primaryContainer
        isDownloaded -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        isLastRead -> MaterialTheme.colorScheme.onPrimaryContainer
        isDownloaded -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = episode.title.ifBlank { "第${displayIndex}話" },
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isDownloaded) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "已下载",
                    modifier = Modifier.size(14.dp),
                )
            } else if (isDownloading) {
                ExpressiveMorphingLoadingIndicator(size = 14.dp)
            }
        }
    }
}
