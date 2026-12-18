package com.justmcomic.app.ui.screens.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.ui.common.JmDisplayLabels
import com.justmcomic.app.ui.components.PagedComicGrid
import com.justmcomic.jm.JmCategory
import com.justmcomic.jm.JmSearchTarget
import com.justmcomic.jm.JmTimeRange

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onBack: () -> Unit,
    onOpenAlbum: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val hasSubmitted by viewModel.hasSubmitted.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val hotTags by viewModel.hotTags.collectAsStateWithLifecycle()
    val history by viewModel.searchHistory.collectAsStateWithLifecycle()
    val directId by viewModel.directAlbumIdCandidate.collectAsStateWithLifecycle()
    val isApiMode by viewModel.isApiMode.collectAsStateWithLifecycle()
    val downloadedIds by viewModel.downloadedAlbumIds.collectAsStateWithLifecycle()
    val resultsState by viewModel.resultsController.state.collectAsStateWithLifecycle()

    var showExtraFilters by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        viewModel.directAlbumEvent.collect { albumId ->
            onOpenAlbum(albumId, "", "")
        }
    }

    LaunchedEffect(hasSubmitted) {
        if (!hasSubmitted) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        // Active Search Bar Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::onQueryChanged,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                placeholder = {
                    Text(
                        text = "关键词、+必含 -排除、或车号/链接",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                leadingIcon = {
                    Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onQueryChanged("") }) {
                            Icon(imageVector = Icons.Rounded.Clear, contentDescription = "清除")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { viewModel.submitSearch() }
                ),
            )
            IconButton(onClick = { showExtraFilters = !showExtraFilters }) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "筛选",
                    tint = if (showExtraFilters) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }

        // Target Selector Row
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(JmSearchTarget.entries) { target ->
                FilterChip(
                    selected = filter.target == target,
                    onClick = { viewModel.updateFilter(target = target) },
                    label = { Text(JmDisplayLabels.searchTargetLabel(target)) },
                )
            }
        }

        if (showExtraFilters || hasSubmitted) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(JmDisplayLabels.availableOrders(isApiMode)) { order ->
                    FilterChip(
                        selected = filter.orderBy == order,
                        onClick = { viewModel.updateFilter(orderBy = order) },
                        label = { Text(JmDisplayLabels.orderByLabel(order)) },
                    )
                }
                items(JmTimeRange.entries) { time ->
                    FilterChip(
                        selected = filter.timeRange == time,
                        onClick = { viewModel.updateFilter(timeRange = time) },
                        label = { Text(JmDisplayLabels.timeRangeLabel(time)) },
                    )
                }
            }
        }

        if (showExtraFilters) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(JmCategory.entries) { cat ->
                    FilterChip(
                        selected = filter.category == cat,
                        onClick = { viewModel.updateFilter(category = cat) },
                        label = { Text(JmDisplayLabels.categoryLabel(cat)) },
                    )
                }
            }

            val currentYear = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) }
            val years: List<Int?> = remember(currentYear) {
                listOf(null) + (currentYear downTo 2018).toList()
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(years) { year ->
                    FilterChip(
                        selected = filter.year == year,
                        onClick = { viewModel.updateDateFilter(year, filter.month) },
                        label = { Text(year?.let { "${it}年" } ?: "全部年份") },
                    )
                }
            }

            if (filter.year != null) {
                val months: List<Int?> = remember { listOf(null) + (1..12).toList() }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(months) { month ->
                        FilterChip(
                            selected = filter.month == month,
                            onClick = { viewModel.updateDateFilter(filter.year, month) },
                            label = { Text(month?.let { "${it}月" } ?: "全年") },
                        )
                    }
                }
            }
        }

        if (!hasSubmitted) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (directId != null) {
                    item(key = "direct_jump") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenAlbum(directId!!, "", "") },
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Numbers,
                                    contentDescription = null,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "车号直达 JM$directId",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = "点击直接打开本子详情",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                )
                            }
                        }
                    }
                }

                // Syntax helpers
                item(key = "syntax_tips") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "高级搜索语法",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(
                                onClick = { viewModel.appendSyntaxToken("+") },
                                label = { Text("+必含词") },
                            )
                            AssistChip(
                                onClick = { viewModel.appendSyntaxToken("-") },
                                label = { Text("-排除词") },
                            )
                            AssistChip(
                                onClick = { viewModel.submitSearch() },
                                label = { Text("立即搜索") },
                            )
                        }
                    }
                }

                if (history.isNotEmpty()) {
                    item(key = "search_history") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text("搜索历史", style = MaterialTheme.typography.titleSmall)
                                }
                                TextButton(onClick = viewModel::clearHistory) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteSweep,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("清空")
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                history.forEach { record ->
                                    AssistChip(
                                        onClick = { viewModel.submitSearch(record.query) },
                                        label = { Text(record.query) },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "删除",
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clickable { viewModel.deleteHistoryItem(record.query) },
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                if (hotTags.isNotEmpty()) {
                    item(key = "hot_tags") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocalFireDepartment,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text("热门标签", style = MaterialTheme.typography.titleSmall)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                hotTags.forEach { tag ->
                                    AssistChip(
                                        onClick = {
                                            viewModel.updateFilter(target = JmSearchTarget.TAG)
                                            viewModel.submitSearch(tag)
                                        },
                                        label = { Text(tag) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            PagedComicGrid(
                state = resultsState,
                downloadedAlbumIds = downloadedIds,
                onAlbumClick = onOpenAlbum,
                onLoadMore = { viewModel.resultsController.loadMore() },
                onRefresh = { viewModel.resultsController.refresh() },
                onLoginClick = onOpenLogin,
                onNetworkSettingsClick = onOpenNetworkSettings,
                emptyTitle = "没有找到相关本子",
                emptySubtitle = "试试缩短关键词、更换搜索范围或切换 API/WEB 模式",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        }
    }
}
