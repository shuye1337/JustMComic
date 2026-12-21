package com.justmcomic.app.ui.screens.search

import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.data.model.SearchHistoryRecord
import com.justmcomic.app.ui.common.ClipboardExplosionResult
import com.justmcomic.app.ui.common.ClipboardNumberExtractor
import com.justmcomic.app.ui.common.JmDisplayLabels
import com.justmcomic.app.ui.components.ExpressiveEmptyView
import com.justmcomic.app.ui.components.PagedComicGrid
import com.justmcomic.jm.JmCategory
import com.justmcomic.jm.JmOrderBy
import com.justmcomic.jm.JmSearchTarget
import com.justmcomic.jm.JmTimeRange
import kotlinx.coroutines.delay
import java.util.Calendar

private enum class FilterAccordionSection {
    TARGET,
    ORDER,
    TIME,
    CATEGORY,
    YEAR,
    MONTH,
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onBack: () -> Unit,
    onOpenAlbum: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onOpenNovel: (novelId: String, previewTitle: String, previewAuthor: String, previewCover: String) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val windowInfo = LocalWindowInfo.current

    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val hasSubmitted by viewModel.hasSubmitted.collectAsStateWithLifecycle()
    val browsingNovels by viewModel.browsingNovels.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val hotTags by viewModel.hotTags.collectAsStateWithLifecycle()
    val history by viewModel.searchHistory.collectAsStateWithLifecycle()
    val directId by viewModel.directAlbumIdCandidate.collectAsStateWithLifecycle()
    val isApiMode by viewModel.isApiMode.collectAsStateWithLifecycle()
    val downloadedIds by viewModel.downloadedAlbumIds.collectAsStateWithLifecycle()
    val resultsState by viewModel.resultsController.state.collectAsStateWithLifecycle()
    val novelResultsState by viewModel.novelResultsController.state.collectAsStateWithLifecycle()

    var showFilterMenu by remember { mutableStateOf(false) }
    var showSyntaxTips by remember { mutableStateOf(false) }
    var clipboardText by remember { mutableStateOf<String?>(null) }
    var lastPasteClipKey by remember { mutableStateOf<String?>(null) }
    var pasteBubbleExpired by remember { mutableStateOf(false) }
    var pendingExplosion by remember { mutableStateOf<ClipboardExplosionResult?>(null) }
    val focusRequester = remember { FocusRequester() }

    fun refreshClipboard() {
        val text = runCatching {
            val cm = context.getSystemService(ClipboardManager::class.java)
            cm?.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(context)
                ?.toString()
        }.getOrNull()
        clipboardText = text
        if (text != lastPasteClipKey) {
            lastPasteClipKey = text
            pasteBubbleExpired = false
        }
    }

    DisposableEffect(context, lifecycleOwner) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        val clipListener = ClipboardManager.OnPrimaryClipChangedListener { refreshClipboard() }
        cm?.addPrimaryClipChangedListener(clipListener)
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshClipboard()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        refreshClipboard()
        onDispose {
            cm?.removePrimaryClipChangedListener(clipListener)
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    LaunchedEffect(windowInfo.isWindowFocused) {
        if (windowInfo.isWindowFocused) {
            refreshClipboard()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.directAlbumEvent.collect { albumId ->
            onOpenAlbum(albumId, "", "")
        }
    }

    LaunchedEffect(hasSubmitted, browsingNovels) {
        if (!hasSubmitted && !browsingNovels) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val hasClipboardDigits = remember(clipboardText) {
        ClipboardNumberExtractor.hasAnyDigit(clipboardText)
    }
    val showResults = hasSubmitted || (mode == SearchContentMode.NOVEL && browsingNovels)
    val shouldShowPasteButton = hasClipboardDigits && !showResults && !pasteBubbleExpired

    LaunchedEffect(shouldShowPasteButton, clipboardText, pendingExplosion) {
        if (shouldShowPasteButton && pendingExplosion == null) {
            delay(5_000L)
            pasteBubbleExpired = true
        }
    }
    val isNovelMode = mode == SearchContentMode.NOVEL
    val hasActiveFilters = if (isNovelMode) {
        !hasSubmitted && filter.hasActiveNovelFilters
    } else {
        filter.hasActiveComicFilters
    }
    val activeFilterCount = if (isNovelMode) {
        if (hasSubmitted) 0 else filter.activeNovelFilterCount()
    } else {
        filter.activeComicFilterCount()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Search header row; reserves space on the right for StickyPasteMenuButton overlay.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 60.dp, top = 6.dp, bottom = 6.dp),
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
                        .heightIn(min = 52.dp)
                        .focusRequester(focusRequester),
                    placeholder = {
                        Text(
                            text = if (isNovelMode) {
                                "搜索小说标题或作者"
                            } else {
                                "搜本子、作者、标签或车号"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(26.dp),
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
                        onSearch = { viewModel.submitSearch() },
                    ),
                )
            }

            // Compact Comic / Novel mode switch (hidden while viewing search results)
            val hideModeSwitch = showResults && !(isNovelMode && !isApiMode)
            AnimatedVisibility(
                visible = !hideModeSwitch,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = !isNovelMode,
                            onClick = { viewModel.onModeChanged(SearchContentMode.COMIC) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            icon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text("本子") },
                        )
                        SegmentedButton(
                            selected = isNovelMode,
                            onClick = { viewModel.onModeChanged(SearchContentMode.NOVEL) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.AutoStories,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text("小说") },
                        )
                    }
                }
            }

            // Compact active-filter summary strip (only visible when non-default options are chosen)
            AnimatedVisibility(
                visible = hasActiveFilters,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                ActiveFilterSummaryRow(
                    mode = mode,
                    filter = filter,
                    onReset = viewModel::resetFilters,
                    onOpenMenu = { showFilterMenu = true },
                )
            }

            if (!showResults) {
                SearchLandingContent(
                    mode = mode,
                    isApiMode = isApiMode,
                    directId = directId,
                    history = history,
                    hotTags = hotTags,
                    showSyntaxTips = showSyntaxTips,
                    onToggleSyntaxTips = { showSyntaxTips = !showSyntaxTips },
                    onDirectOpenAlbum = { id -> onOpenAlbum(id, "", "") },
                    onHistoryClick = viewModel::submitHistoryRecord,
                    onHistoryDelete = viewModel::deleteHistoryItem,
                    onClearHistory = viewModel::clearHistory,
                    onHotTagClick = { tag ->
                        viewModel.onModeChanged(SearchContentMode.COMIC)
                        viewModel.updateFilter(target = JmSearchTarget.TAG)
                        viewModel.submitSearch(tag)
                    },
                    onBrowseNovels = viewModel::browseAllNovels,
                    onOpenNetworkSettings = onOpenNetworkSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            } else if (isNovelMode) {
                if (!isApiMode) {
                    ExpressiveEmptyView(
                        title = "小说搜索仅支持 API 模式",
                        subtitle = "请到设置里切换到 API 模式后再试",
                        actionLabel = "前往设置",
                        onActionClick = onOpenNetworkSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                } else {
                    val novelImageMap = remember(novelResultsState.items) {
                        novelResultsState.items.associateBy { it.id }
                    }
                    PagedComicGrid(
                        state = novelResultsState,
                        downloadedAlbumIds = emptySet(),
                        useItemImage = true,
                        onAlbumClick = { id, title, author ->
                            onOpenNovel(id, title, author, novelImageMap[id]?.image.orEmpty())
                        },
                        onLoadMore = { viewModel.novelResultsController.loadMore() },
                        onRefresh = { viewModel.novelResultsController.refresh() },
                        onLoginClick = onOpenLogin,
                        onNetworkSettingsClick = onOpenNetworkSettings,
                        emptyTitle = if (hasSubmitted) "没找到相关小说" else "暂时没有小说",
                        emptySubtitle = if (hasSubmitted) "换个关键词试试，或浏览全部小说" else "下拉刷新再试一次",
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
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
                    emptyTitle = "没找到相关本子",
                    emptySubtitle = "缩短关键词、换个搜索范围，或切换 API/WEB 模式再试",
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }

        // Overlay container sized to fit both parent menu circle and popped-out sticky paste circle
        // so touch hit-testing never clips on the child button.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 10.dp, end = 10.dp)
                .height(92.dp)
                .width(48.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            StickyPasteMenuButton(
                hasActiveFilters = hasActiveFilters,
                activeFilterCount = activeFilterCount,
                showPasteButton = shouldShowPasteButton,
                onMenuClick = { showFilterMenu = true },
                onPasteClick = {
                    refreshClipboard()
                    val text = clipboardText.orEmpty()
                    val extracted = ClipboardNumberExtractor.extract(text)
                    if (extracted.hasDigits) {
                        pendingExplosion = extracted
                    }
                },
            ) {
                SearchFilterDropdownMenu(
                    expanded = showFilterMenu,
                    onDismissRequest = { showFilterMenu = false },
                    mode = mode,
                    hasSubmitted = hasSubmitted,
                    isApiMode = isApiMode,
                    filter = filter,
                    onUpdateFilter = viewModel::updateFilter,
                    onUpdateDateFilter = viewModel::updateDateFilter,
                    onResetFilters = viewModel::resetFilters,
                )
            }
        }
    }

    pendingExplosion?.let { explosion ->
        ClipboardBigBangDialog(
            explosion = explosion,
            onDismiss = { pendingExplosion = null },
            onConfirm = { albumId ->
                pendingExplosion = null
                onOpenAlbum(albumId, "", "")
            },
        )
    }
}

@Composable
private fun ActiveFilterSummaryRow(
    mode: SearchContentMode,
    filter: SearchFilterState,
    onReset: () -> Unit,
    onOpenMenu: () -> Unit,
) {
    val summaryLabels = remember(mode, filter) {
        buildList {
            if (mode == SearchContentMode.COMIC && filter.target != JmSearchTarget.SITE) {
                add(JmDisplayLabels.searchTargetLabel(filter.target))
            }
            if (filter.orderBy != JmOrderBy.LATEST) {
                val orderLabel = if (mode == SearchContentMode.NOVEL && filter.orderBy == JmOrderBy.PICTURE) {
                    "最多章节"
                } else {
                    JmDisplayLabels.orderByLabel(filter.orderBy)
                }
                add(orderLabel)
            }
            if (filter.timeRange != JmTimeRange.ALL) {
                add(JmDisplayLabels.timeRangeLabel(filter.timeRange))
            }
            if (mode == SearchContentMode.COMIC && filter.category != JmCategory.ALL) {
                add(JmDisplayLabels.categoryLabel(filter.category))
            }
            if (mode == SearchContentMode.COMIC && filter.year != null) {
                add(
                    if (filter.month != null) "${filter.year}年${filter.month}月" else "${filter.year}年"
                )
            }
        }
    }
    if (summaryLabels.isEmpty()) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(summaryLabels) { label ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenMenu),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
        TextButton(
            onClick = onReset,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text("重置", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchLandingContent(
    mode: SearchContentMode,
    isApiMode: Boolean,
    directId: String?,
    history: List<SearchHistoryRecord>,
    hotTags: List<String>,
    showSyntaxTips: Boolean,
    onToggleSyntaxTips: () -> Unit,
    onDirectOpenAlbum: (String) -> Unit,
    onHistoryClick: (SearchHistoryRecord) -> Unit,
    onHistoryDelete: (String) -> Unit,
    onClearHistory: () -> Unit,
    onHotTagClick: (String) -> Unit,
    onBrowseNovels: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isNovelMode = mode == SearchContentMode.NOVEL
    val visibleHistory = remember(history, isNovelMode) {
        if (isNovelMode) {
            history.filter { it.targetName == SearchViewModel.NOVEL_HISTORY_TARGET }
        } else {
            history.filter { it.targetName != SearchViewModel.NOVEL_HISTORY_TARGET }
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (!isNovelMode && directId != null) {
            item(key = "direct_jump") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onDirectOpenAlbum(directId) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(imageVector = Icons.Rounded.Numbers, contentDescription = null)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "直达本子 JM$directId",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "点此打开详情页",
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

        if (isNovelMode) {
            item(key = "novel_intro") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoStories,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "小说搜索",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = if (isApiMode) {
                                "可以按标题或作者搜索，也可以直接浏览全部小说。"
                            } else {
                                "当前是 WEB 模式，小说搜索和阅读需要先切到 API 模式。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FilledTonalButton(
                            onClick = if (isApiMode) onBrowseNovels else onOpenNetworkSettings,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(if (isApiMode) "浏览全部小说" else "前往设置")
                        }
                    }
                }
            }
        }

        if (visibleHistory.isNotEmpty()) {
            item(key = "search_history") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            Text(
                                text = "最近搜索",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        TextButton(
                            onClick = onClearHistory,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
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
                        visibleHistory.forEach { record ->
                            AssistChip(
                                onClick = { onHistoryClick(record) },
                                label = {
                                    Text(
                                        text = record.query,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "删除",
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { onHistoryDelete(record.query) },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        if (!isNovelMode && hotTags.isNotEmpty()) {
            item(key = "hot_tags") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Text(
                            text = "热门标签",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        hotTags.forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onHotTagClick(tag) },
                            ) {
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Advanced search syntax tips: informational only, collapsed by default.
        if (!isNovelMode) {
            item(key = "syntax_tips") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onToggleSyntaxTips)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "搜索语法提示",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = if (showSyntaxTips) {
                                    Icons.Rounded.ExpandLess
                                } else {
                                    Icons.Rounded.ExpandMore
                                },
                                contentDescription = if (showSyntaxTips) "收起" else "展开",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AnimatedVisibility(visible = showSyntaxTips) {
                            Column(
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                SyntaxHintRow("词A 词B", "同时包含两个词")
                                SyntaxHintRow("+词A", "必须包含这个词")
                                SyntaxHintRow("-词B", "排除包含这个词的结果")
                                SyntaxHintRow("427413", "输入车号或链接可直达本子")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyntaxHintRow(
    syntax: String,
    description: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.width(84.dp),
        ) {
            Text(
                text = syntax,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchFilterDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    mode: SearchContentMode,
    hasSubmitted: Boolean,
    isApiMode: Boolean,
    filter: SearchFilterState,
    onUpdateFilter: (
        target: JmSearchTarget?,
        orderBy: JmOrderBy?,
        timeRange: JmTimeRange?,
        category: JmCategory?,
        subCategory: String?,
    ) -> Unit,
    onUpdateDateFilter: (year: Int?, month: Int?) -> Unit,
    onResetFilters: () -> Unit,
) {
    var expandedSection by remember(expanded) { mutableStateOf<FilterAccordionSection?>(null) }
    val isNovelMode = mode == SearchContentMode.NOVEL
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val years = remember(currentYear) { listOf(null) + (currentYear downTo 2018).toList() }
    val months = remember { listOf(null) + (1..12).toList() }
    val orderOptions = remember(isNovelMode, isApiMode) {
        if (isNovelMode) {
            SearchViewModel.novelOrderOptions
        } else {
            JmDisplayLabels.availableOrders(isApiMode)
        }
    }

    // Material 3 DropdownMenu already wraps its content in a vertically scrolling Column,
    // so the inner Column must NOT add another verticalScroll modifier (infinity constraint crash).
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = DpOffset(x = 0.dp, y = 6.dp),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .width(292.dp)
            .heightIn(max = 460.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (isNovelMode) "小说筛选" else "筛选条件",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                val showReset = if (isNovelMode) {
                    !hasSubmitted && filter.hasActiveNovelFilters
                } else {
                    filter.hasActiveComicFilters
                }
                if (showReset) {
                    TextButton(
                        onClick = onResetFilters,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text("重置", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            if (isNovelMode && hasSubmitted) {
                Text(
                    text = "关键词搜索按默认顺序返回。清空搜索词后浏览全部小说时，可调整排序和时间。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                )
            } else {
                if (!isNovelMode) {
                    FilterDropdownSection(
                        title = "搜索范围",
                        currentValue = JmDisplayLabels.searchTargetLabel(filter.target),
                        isExpanded = expandedSection == FilterAccordionSection.TARGET,
                        onToggle = {
                            expandedSection = if (expandedSection == FilterAccordionSection.TARGET) {
                                null
                            } else {
                                FilterAccordionSection.TARGET
                            }
                        },
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            JmSearchTarget.entries.forEach { target ->
                                FilterChip(
                                    selected = filter.target == target,
                                    onClick = {
                                        onUpdateFilter(target, null, null, null, filter.subCategory)
                                        expandedSection = null
                                    },
                                    label = { Text(JmDisplayLabels.searchTargetLabel(target)) },
                                )
                            }
                        }
                    }
                }

                FilterDropdownSection(
                    title = "排序方式",
                    currentValue = if (isNovelMode && filter.orderBy == JmOrderBy.PICTURE) {
                        "最多章节"
                    } else {
                        JmDisplayLabels.orderByLabel(filter.orderBy)
                    },
                    isExpanded = expandedSection == FilterAccordionSection.ORDER,
                    onToggle = {
                        expandedSection = if (expandedSection == FilterAccordionSection.ORDER) {
                            null
                        } else {
                            FilterAccordionSection.ORDER
                        }
                    },
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        orderOptions.forEach { order ->
                            val label = if (isNovelMode && order == JmOrderBy.PICTURE) {
                                "最多章节"
                            } else {
                                JmDisplayLabels.orderByLabel(order)
                            }
                            FilterChip(
                                selected = filter.orderBy == order,
                                onClick = {
                                    onUpdateFilter(null, order, null, null, filter.subCategory)
                                    expandedSection = null
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                FilterDropdownSection(
                    title = "时间范围",
                    currentValue = JmDisplayLabels.timeRangeLabel(filter.timeRange),
                    isExpanded = expandedSection == FilterAccordionSection.TIME,
                    onToggle = {
                        expandedSection = if (expandedSection == FilterAccordionSection.TIME) {
                            null
                        } else {
                            FilterAccordionSection.TIME
                        }
                    },
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        JmTimeRange.entries.forEach { time ->
                            FilterChip(
                                selected = filter.timeRange == time,
                                onClick = {
                                    onUpdateFilter(null, null, time, null, filter.subCategory)
                                    expandedSection = null
                                },
                                label = { Text(JmDisplayLabels.timeRangeLabel(time)) },
                            )
                        }
                    }
                }

                if (!isNovelMode) {
                    FilterDropdownSection(
                        title = "分类",
                        currentValue = JmDisplayLabels.categoryLabel(filter.category),
                        isExpanded = expandedSection == FilterAccordionSection.CATEGORY,
                        onToggle = {
                            expandedSection = if (expandedSection == FilterAccordionSection.CATEGORY) {
                                null
                            } else {
                                FilterAccordionSection.CATEGORY
                            }
                        },
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            JmCategory.entries.forEach { cat ->
                                FilterChip(
                                    selected = filter.category == cat,
                                    onClick = {
                                        onUpdateFilter(null, null, null, cat, filter.subCategory)
                                        expandedSection = null
                                    },
                                    label = { Text(JmDisplayLabels.categoryLabel(cat)) },
                                )
                            }
                        }
                    }

                    FilterDropdownSection(
                        title = "年份",
                        currentValue = filter.year?.let { "${it}年" } ?: "全部年份",
                        isExpanded = expandedSection == FilterAccordionSection.YEAR,
                        onToggle = {
                            expandedSection = if (expandedSection == FilterAccordionSection.YEAR) {
                                null
                            } else {
                                FilterAccordionSection.YEAR
                            }
                        },
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            years.forEach { year ->
                                FilterChip(
                                    selected = filter.year == year,
                                    onClick = {
                                        onUpdateDateFilter(year, filter.month)
                                        expandedSection = null
                                    },
                                    label = { Text(year?.let { "${it}年" } ?: "全部") },
                                )
                            }
                        }
                    }

                    if (filter.year != null) {
                        FilterDropdownSection(
                            title = "月份",
                            currentValue = filter.month?.let { "${it}月" } ?: "全年",
                            isExpanded = expandedSection == FilterAccordionSection.MONTH,
                            onToggle = {
                                expandedSection = if (expandedSection == FilterAccordionSection.MONTH) {
                                    null
                                } else {
                                    FilterAccordionSection.MONTH
                                }
                            },
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                months.forEach { month ->
                                    FilterChip(
                                        selected = filter.month == month,
                                        onClick = {
                                            onUpdateDateFilter(filter.year, month)
                                            expandedSection = null
                                        },
                                        label = { Text(month?.let { "${it}月" } ?: "全年") },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterDropdownSection(
    title: String,
    currentValue: String,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onToggle)
                .padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = currentValue,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        AnimatedVisibility(visible = isExpanded) {
            Box(modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                content()
            }
        }
    }
}
