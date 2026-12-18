package com.justmcomic.app.ui.screens.promote

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.ui.components.PagedComicGrid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromoteListScreen(
    title: String,
    viewModel: PromoteListViewModel,
    onBack: () -> Unit,
    onOpenAlbum: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
) {
    val state by viewModel.controller.state.collectAsStateWithLifecycle()
    val downloadedIds by viewModel.downloadedAlbumIds.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumTopAppBar(
                title = {
                    Text(
                        text = title.ifBlank { "专题推荐" },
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
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        PagedComicGrid(
            state = state,
            downloadedAlbumIds = downloadedIds,
            onAlbumClick = onOpenAlbum,
            onLoadMore = { viewModel.controller.loadMore() },
            onRefresh = { viewModel.controller.refresh() },
            onLoginClick = onOpenLogin,
            onNetworkSettingsClick = onOpenNetworkSettings,
            modifier = Modifier.padding(innerPadding),
        )
    }
}
