package com.justmcomic.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.justmcomic.app.ui.common.PagedUiState
import com.justmcomic.jm.JmAlbumSummary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagedComicGrid(
    state: PagedUiState<JmAlbumSummary>,
    downloadedAlbumIds: Set<String>,
    onAlbumClick: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onLoginClick: () -> Unit,
    onNetworkSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 3,
    showRankBadges: Boolean = false,
    emptyTitle: String = "暂无内容",
    emptySubtitle: String = "试试更换筛选条件或稍后再试",
    useItemImage: Boolean = false,
    gridState: LazyGridState = rememberLazyGridState(),
    headerContent: (LazyGridScope.() -> Unit)? = null,
) {
    val shouldLoadMore by remember(state.items.size, state.hasMore, state.isLoadingMore) {
        derivedStateOf {
            val layoutInfo = gridState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val totalItems = layoutInfo.totalItemsCount
            totalItems > 0 && lastVisible >= totalItems - 15 && state.hasMore && !state.isLoadingMore
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            onLoadMore()
        }
    }

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        when {
            state.isInitialLoading -> {
                ExpressiveLoadingView()
            }
            state.initialError != null -> {
                ExpressiveErrorView(
                    error = state.initialError,
                    onRetry = onRefresh,
                    onLoginClick = onLoginClick,
                    onNetworkSettingsClick = onNetworkSettingsClick,
                )
            }
            state.isEmpty -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExpressiveEmptyView(
                        title = emptyTitle,
                        subtitle = emptySubtitle,
                        actionLabel = "刷新",
                        onActionClick = onRefresh,
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    headerContent?.invoke(this)
                    itemsIndexed(
                        items = state.items,
                        key = { _, item -> item.id },
                    ) { index, album ->
                        ComicGridCard(
                            album = album,
                            rankNumber = if (showRankBadges) index + 1 else null,
                            isOfflineDownloaded = album.id in downloadedAlbumIds,
                            useItemImage = useItemImage,
                            onClick = { onAlbumClick(album.id, album.name, album.author) },
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        PaginationLoadFooter(
                            isLoadingMore = state.isLoadingMore,
                            hasMore = state.hasMore,
                            errorMessage = state.loadMoreError,
                            onRetry = onLoadMore,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
