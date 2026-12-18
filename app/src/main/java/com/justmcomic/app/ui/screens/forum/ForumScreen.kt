package com.justmcomic.app.ui.screens.forum

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.ui.components.CommentComposerBar
import com.justmcomic.app.ui.components.CommentThreadCard
import com.justmcomic.app.ui.components.ExpressiveEmptyView
import com.justmcomic.app.ui.components.ExpressiveErrorView
import com.justmcomic.app.ui.components.ExpressiveLoadingView
import com.justmcomic.app.ui.components.PaginationLoadFooter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForumScreen(
    viewModel: ForumViewModel,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
) {
    val state by viewModel.controller.state.collectAsStateWithLifecycle()
    val replyTarget by viewModel.replyTarget.collectAsStateWithLifecycle()
    val replyDraft by viewModel.replyDraft.collectAsStateWithLifecycle()
    val isSubmitting by viewModel.isSubmitting.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    LaunchedEffect(Unit) {
        viewModel.toastEvent.collect { snackbarHostState.showSnackbar(it) }
    }
    LaunchedEffect(Unit) {
        viewModel.requireLoginEvent.collect { onOpenLogin() }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            MediumTopAppBar(
                title = { Text("社区讨论广场") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.controller.refresh() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        bottomBar = {
            if (replyTarget != null) {
                CommentComposerBar(
                    text = replyDraft,
                    onTextChange = viewModel::onReplyDraftChange,
                    replyTarget = replyTarget,
                    onClearReply = viewModel::clearReply,
                    isSpoiler = false,
                    onSpoilerChange = {},
                    showSpoilerToggle = false,
                    isSubmitting = isSubmitting,
                    onSubmit = viewModel::submitReply,
                    modifier = Modifier
                        .imePadding()
                        .navigationBarsPadding(),
                )
            }
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { viewModel.controller.refresh() },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                state.isInitialLoading -> ExpressiveLoadingView()
                state.initialError != null -> ExpressiveErrorView(
                    error = state.initialError!!,
                    onRetry = { viewModel.controller.refresh() },
                    onLoginClick = onOpenLogin,
                    onNetworkSettingsClick = onOpenNetworkSettings,
                )
                state.isEmpty -> ExpressiveEmptyView(
                    title = "暂无社区讨论",
                    subtitle = "稍后刷新看看",
                    actionLabel = "刷新",
                    onActionClick = { viewModel.controller.refresh() },
                )
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.items, key = { it.commentId }) { comment ->
                            CommentThreadCard(
                                comment = comment,
                                onReplyClick = if (!comment.albumId.isNullOrBlank()) {
                                    { viewModel.startReply(it) }
                                } else null,
                                onAlbumClick = onOpenAlbum,
                            )
                        }
                        item {
                            LaunchedEffect(state.items.size, state.hasMore) {
                                if (state.hasMore && !state.isLoadingMore) {
                                    viewModel.controller.loadMore()
                                }
                            }
                            PaginationLoadFooter(
                                isLoadingMore = state.isLoadingMore,
                                hasMore = state.hasMore,
                                errorMessage = state.loadMoreError,
                                onRetry = { viewModel.controller.loadMore() },
                            )
                        }
                    }
                }
            }
        }
    }
}
