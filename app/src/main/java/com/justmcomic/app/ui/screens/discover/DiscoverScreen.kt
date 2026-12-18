package com.justmcomic.app.ui.screens.discover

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.ui.common.JmDisplayLabels
import com.justmcomic.app.ui.components.ComicGridCard
import com.justmcomic.app.ui.components.ComicHeroOverlayCard
import com.justmcomic.app.ui.components.ComicHorizontalSectionRow
import com.justmcomic.app.ui.components.ExpressiveEmptyView
import com.justmcomic.app.ui.components.ExpressiveErrorView
import com.justmcomic.app.ui.components.ExpressiveLoadingView
import com.justmcomic.app.ui.components.PagedComicGrid
import com.justmcomic.app.ui.components.SectionHeaderRow
import com.justmcomic.jm.JmAlbumSummary
import com.justmcomic.jm.JmCategory
import com.justmcomic.jm.JmPromoteSection
import com.justmcomic.jm.JmSearchTarget
import com.justmcomic.jm.JmSerializationType
import kotlinx.coroutines.launch

@Composable
fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    onOpenSearch: (query: String, target: JmSearchTarget) -> Unit,
    onOpenPromoteList: (promoteId: String, title: String) -> Unit,
    onOpenAlbum: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onOpenNovel: (novelId: String, previewTitle: String, previewAuthor: String, previewCover: String) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = DiscoverSubTab.entries
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val scope = rememberCoroutineScope()

    val isApiMode by viewModel.isApiMode.collectAsStateWithLifecycle()
    val downloadedIds by viewModel.downloadedAlbumIds.collectAsStateWithLifecycle()

    LaunchedEffect(pagerState.currentPage) {
        viewModel.onSubTabSelected(tabs[pagerState.currentPage])
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        // Pinned M3 SearchBar trigger
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .height(52.dp)
                .clip(RoundedCornerShape(26.dp))
                .clickable { onOpenSearch("", JmSearchTarget.SITE) },
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 2.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "搜索",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "搜索本子、作者、标签或车号 (如 427413)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = if (isApiMode) "API" else "WEB",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }

        PrimaryScrollableTabRow(
            selectedTabIndex = pagerState.currentPage,
            edgePadding = 12.dp,
            divider = {},
        ) {
            tabs.forEachIndexed { index, tab ->
                Tab(
                    selected = pagerState.currentPage == index,
                    onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                    text = { Text(tab.title, style = MaterialTheme.typography.labelLarge) },
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) { page ->
            when (tabs[page]) {
                DiscoverSubTab.PROMOTE -> {
                    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
                    HomePromoteTab(
                        state = homeState,
                        downloadedIds = downloadedIds,
                        onRefresh = { viewModel.loadHome(showRefreshing = true) },
                        onAlbumClick = onOpenAlbum,
                        onNovelClick = onOpenNovel,
                        onTagClick = { tag -> onOpenSearch(tag, JmSearchTarget.TAG) },
                        onSectionMoreClick = { section ->
                            when (section.type.lowercase()) {
                                "latest" -> scope.launch { pagerState.animateScrollToPage(DiscoverSubTab.LATEST.ordinal) }
                                "serialization" -> {
                                    viewModel.selectSerializationFromHome(section.slug)
                                    scope.launch { pagerState.animateScrollToPage(DiscoverSubTab.SERIALIZATION.ordinal) }
                                }
                                "category_id" -> {
                                    viewModel.selectCategoryFromHome(section.slug ?: section.id)
                                    scope.launch { pagerState.animateScrollToPage(DiscoverSubTab.CATEGORY.ordinal) }
                                }
                                "search" -> onOpenSearch("", JmSearchTarget.SITE)
                                else -> if (section.id.isNotBlank()) {
                                    onOpenPromoteList(section.id, section.title)
                                }
                            }
                        },
                        onLoginClick = onOpenLogin,
                        onNetworkSettingsClick = onOpenNetworkSettings,
                    )
                }
                DiscoverSubTab.WEEK -> {
                    val weekFilter by viewModel.weekFilter.collectAsStateWithLifecycle()
                    val state by viewModel.weekController.state.collectAsStateWithLifecycle()
                    WeekTab(
                        filter = weekFilter,
                        state = state,
                        downloadedIds = downloadedIds,
                        onFilterChange = { catId, type -> viewModel.updateWeekFilter(catId, type) },
                        onRetryMeta = { viewModel.ensureWeekLoaded() },
                        onAlbumClick = onOpenAlbum,
                        onLoadMore = { viewModel.weekController.loadMore() },
                        onRefresh = { viewModel.weekController.refresh() },
                        onLoginClick = onOpenLogin,
                        onNetworkSettingsClick = onOpenNetworkSettings,
                    )
                }
                DiscoverSubTab.RANKING -> {
                    val filter by viewModel.rankingFilter.collectAsStateWithLifecycle()
                    val state by viewModel.rankingController.state.collectAsStateWithLifecycle()
                    RankingTab(
                        filter = filter,
                        state = state,
                        downloadedIds = downloadedIds,
                        onFilterChange = { p, c -> viewModel.updateRankingFilter(p, c) },
                        onAlbumClick = onOpenAlbum,
                        onLoadMore = { viewModel.rankingController.loadMore() },
                        onRefresh = { viewModel.rankingController.refresh() },
                        onLoginClick = onOpenLogin,
                        onNetworkSettingsClick = onOpenNetworkSettings,
                    )
                }
                DiscoverSubTab.CATEGORY -> {
                    val filter by viewModel.categoryFilter.collectAsStateWithLifecycle()
                    val state by viewModel.categoryController.state.collectAsStateWithLifecycle()
                    CategoryTab(
                        filter = filter,
                        isApiMode = isApiMode,
                        state = state,
                        downloadedIds = downloadedIds,
                        onFilterChange = { c, sub, o, t ->
                            viewModel.updateCategoryFilter(c, sub, o, t)
                        },
                        onAlbumClick = onOpenAlbum,
                        onLoadMore = { viewModel.categoryController.loadMore() },
                        onRefresh = { viewModel.categoryController.refresh() },
                        onLoginClick = onOpenLogin,
                        onNetworkSettingsClick = onOpenNetworkSettings,
                    )
                }
                DiscoverSubTab.SERIALIZATION -> {
                    val filter by viewModel.serializationFilter.collectAsStateWithLifecycle()
                    val state by viewModel.serializationController.state.collectAsStateWithLifecycle()
                    SerializationTab(
                        filter = filter,
                        state = state,
                        downloadedIds = downloadedIds,
                        onFilterChange = { d, t -> viewModel.updateSerializationFilter(d, t) },
                        onAlbumClick = onOpenAlbum,
                        onLoadMore = { viewModel.serializationController.loadMore() },
                        onRefresh = { viewModel.serializationController.refresh() },
                        onLoginClick = onOpenLogin,
                        onNetworkSettingsClick = onOpenNetworkSettings,
                    )
                }
                DiscoverSubTab.LATEST -> {
                    val state by viewModel.latestController.state.collectAsStateWithLifecycle()
                    PagedComicGrid(
                        state = state,
                        downloadedAlbumIds = downloadedIds,
                        onAlbumClick = onOpenAlbum,
                        onLoadMore = { viewModel.latestController.loadMore() },
                        onRefresh = { viewModel.latestController.refresh() },
                        onLoginClick = onOpenLogin,
                        onNetworkSettingsClick = onOpenNetworkSettings,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun HomePromoteTab(
    state: HomePromoteUiState,
    downloadedIds: Set<String>,
    onRefresh: () -> Unit,
    onAlbumClick: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onNovelClick: (novelId: String, previewTitle: String, previewAuthor: String, previewCover: String) -> Unit,
    onTagClick: (String) -> Unit,
    onSectionMoreClick: (JmPromoteSection) -> Unit,
    onLoginClick: () -> Unit,
    onNetworkSettingsClick: () -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        val visibleSections = state.homePage?.sections
            ?.filterNot { it.type.equals("library", ignoreCase = true) }
            .orEmpty()
        when {
            state.isLoading -> ExpressiveLoadingView()
            state.error != null -> ExpressiveErrorView(
                error = state.error,
                onRetry = onRefresh,
                onLoginClick = onLoginClick,
                onNetworkSettingsClick = onNetworkSettingsClick,
            )
            state.homePage == null || visibleSections.isEmpty() -> {
                ExpressiveEmptyView(
                    title = "首页暂无推荐数据",
                    subtitle = "可以刷新试试，或在设置中切换可用线路",
                    actionLabel = "刷新",
                    onActionClick = onRefresh,
                )
            }
            else -> {
                val heroSection = visibleSections.firstOrNull {
                    it.items.isNotEmpty() && !it.type.equals("novels", ignoreCase = true)
                } ?: visibleSections.firstOrNull { it.items.isNotEmpty() }
                val remainingSections = if (heroSection != null) {
                    visibleSections.filterNot { it === heroSection }
                } else {
                    emptyList()
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (heroSection != null) {
                        item(key = "hero_section") {
                            Column {
                                SectionHeaderRow(
                                    title = heroSection.title,
                                    onMoreClick = if (heroSection.id.isNotBlank() || heroSection.moreHref != null) {
                                        { onSectionMoreClick(heroSection) }
                                    } else null,
                                )
                                val heroItems = heroSection.items.take(8)
                                val carouselState = rememberCarouselState { heroItems.size }
                                HorizontalCenteredHeroCarousel(
                                    state = carouselState,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(256.dp),
                                    itemSpacing = 10.dp,
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                ) { idx ->
                                    val album = heroItems[idx]
                                    ComicHeroOverlayCard(
                                        album = album,
                                        onClick = { onAlbumClick(album.id, album.name, album.author) },
                                        modifier = Modifier.maskClip(RoundedCornerShape(24.dp)),
                                    )
                                }
                            }
                        }
                    }

                    if (state.hotTags.isNotEmpty()) {
                        item(key = "hot_tags") {
                            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(bottom = 6.dp),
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
                                    )
                                }
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(state.hotTags.take(18)) { tag ->
                                        AssistChip(
                                            onClick = { onTagClick(tag) },
                                            label = { Text(tag) },
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    remainingSections.forEachIndexed { idx, section ->
                        if (section.items.isNotEmpty()) {
                            val isNovelSection = section.type.equals("novels", ignoreCase = true)
                            item(key = "sec_${section.id}_${section.title}_$idx") {
                                Column {
                                    SectionHeaderRow(
                                        title = section.title,
                                        onMoreClick = if (!isNovelSection && (section.id.isNotBlank() || section.moreHref != null)) {
                                            { onSectionMoreClick(section) }
                                        } else null,
                                    )
                                    val imageMap = section.items.associateBy { it.id }
                                    val itemClick: (String, String, String) -> Unit = { id, title, author ->
                                        if (isNovelSection) {
                                            onNovelClick(id, title, author, imageMap[id]?.image.orEmpty())
                                        } else {
                                            onAlbumClick(id, title, author)
                                        }
                                    }
                                    if (!isNovelSection && idx % 3 == 1 && section.items.size >= 6) {
                                        MixedThreeColGridBlock(
                                            items = section.items.take(6),
                                            downloadedIds = downloadedIds,
                                            onAlbumClick = itemClick,
                                        )
                                    } else {
                                        ComicHorizontalSectionRow(
                                            items = section.items,
                                            onAlbumClick = itemClick,
                                            useItemImage = isNovelSection,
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
}

@Composable
private fun MixedThreeColGridBlock(
    items: List<JmAlbumSummary>,
    downloadedIds: Set<String>,
    onAlbumClick: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { album ->
                    Box(modifier = Modifier.weight(1f)) {
                        ComicGridCard(
                            album = album,
                            isOfflineDownloaded = album.id in downloadedIds,
                            onClick = { onAlbumClick(album.id, album.name, album.author) },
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

@Composable
private fun RankingTab(
    filter: RankingFilterState,
    state: com.justmcomic.app.ui.common.PagedUiState<JmAlbumSummary>,
    downloadedIds: Set<String>,
    onFilterChange: (RankingPeriod?, JmCategory?) -> Unit,
    onAlbumClick: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onLoginClick: () -> Unit,
    onNetworkSettingsClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            RankingPeriod.entries.forEachIndexed { index, period ->
                SegmentedButton(
                    selected = filter.period == period,
                    onClick = { onFilterChange(period, null) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = RankingPeriod.entries.size,
                    ),
                ) {
                    Text(period.title)
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 4.dp),
        ) {
            items(JmCategory.entries) { category ->
                FilterChip(
                    selected = filter.category == category,
                    onClick = { onFilterChange(null, category) },
                    label = { Text(JmDisplayLabels.categoryLabel(category)) },
                )
            }
        }

        PagedComicGrid(
            state = state,
            downloadedAlbumIds = downloadedIds,
            onAlbumClick = onAlbumClick,
            onLoadMore = onLoadMore,
            onRefresh = onRefresh,
            onLoginClick = onLoginClick,
            onNetworkSettingsClick = onNetworkSettingsClick,
            showRankBadges = true,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CategoryTab(
    filter: CategoryFilterState,
    isApiMode: Boolean,
    state: com.justmcomic.app.ui.common.PagedUiState<JmAlbumSummary>,
    downloadedIds: Set<String>,
    onFilterChange: (JmCategory?, String?, com.justmcomic.jm.JmOrderBy?, com.justmcomic.jm.JmTimeRange?) -> Unit,
    onAlbumClick: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onLoginClick: () -> Unit,
    onNetworkSettingsClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(JmCategory.entries) { cat ->
                FilterChip(
                    selected = filter.category == cat,
                    onClick = { onFilterChange(cat, filter.subCategory, null, null) },
                    label = { Text(JmDisplayLabels.categoryLabel(cat)) },
                )
            }
        }

        val subOptions = JmDisplayLabels.subCategoriesFor(filter.category, isApiMode)
        if (subOptions.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(subOptions) { sub ->
                    FilterChip(
                        selected = filter.subCategory == sub,
                        onClick = { onFilterChange(null, sub, null, null) },
                        label = { Text(JmDisplayLabels.subCategoryLabel(sub)) },
                    )
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(JmDisplayLabels.availableOrders(isApiMode)) { order ->
                FilterChip(
                    selected = filter.orderBy == order,
                    onClick = { onFilterChange(null, filter.subCategory, order, null) },
                    label = { Text(JmDisplayLabels.orderByLabel(order)) },
                )
            }
            item { Spacer(modifier = Modifier.width(4.dp)) }
            items(com.justmcomic.jm.JmTimeRange.entries) { time ->
                FilterChip(
                    selected = filter.timeRange == time,
                    onClick = { onFilterChange(null, filter.subCategory, null, time) },
                    label = { Text(JmDisplayLabels.timeRangeLabel(time)) },
                )
            }
        }

        PagedComicGrid(
            state = state,
            downloadedAlbumIds = downloadedIds,
            onAlbumClick = onAlbumClick,
            onLoadMore = onLoadMore,
            onRefresh = onRefresh,
            onLoginClick = onLoginClick,
            onNetworkSettingsClick = onNetworkSettingsClick,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SerializationTab(
    filter: SerializationFilterState,
    state: com.justmcomic.app.ui.common.PagedUiState<JmAlbumSummary>,
    downloadedIds: Set<String>,
    onFilterChange: (Int?, JmSerializationType?) -> Unit,
    onAlbumClick: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onLoginClick: () -> Unit,
    onNetworkSettingsClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(JmDisplayLabels.serializationDays) { (dayCode, label) ->
                FilterChip(
                    selected = filter.day == dayCode,
                    onClick = { onFilterChange(dayCode, null) },
                    label = { Text(label) },
                )
            }
        }

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
        ) {
            JmSerializationType.entries.forEachIndexed { idx, type ->
                SegmentedButton(
                    selected = filter.type == type,
                    onClick = { onFilterChange(null, type) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = idx,
                        count = JmSerializationType.entries.size,
                    ),
                ) {
                    Text(JmDisplayLabels.serializationTypeLabel(type))
                }
            }
        }

        PagedComicGrid(
            state = state,
            downloadedAlbumIds = downloadedIds,
            onAlbumClick = onAlbumClick,
            onLoadMore = onLoadMore,
            onRefresh = onRefresh,
            onLoginClick = onLoginClick,
            onNetworkSettingsClick = onNetworkSettingsClick,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun WeekTab(
    filter: WeekFilterState,
    state: com.justmcomic.app.ui.common.PagedUiState<JmAlbumSummary>,
    downloadedIds: Set<String>,
    onFilterChange: (categoryId: String?, weekType: String?) -> Unit,
    onRetryMeta: () -> Unit,
    onAlbumClick: (albumId: String, previewTitle: String, previewAuthor: String) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onLoginClick: () -> Unit,
    onNetworkSettingsClick: () -> Unit,
) {
    when {
        filter.isLoadingMeta && filter.info == null -> ExpressiveLoadingView()
        filter.metaError != null && filter.info == null -> ExpressiveErrorView(
            error = filter.metaError,
            onRetry = onRetryMeta,
            onLoginClick = onLoginClick,
            onNetworkSettingsClick = onNetworkSettingsClick,
        )
        else -> {
            Column(modifier = Modifier.fillMaxSize()) {
                val info = filter.info
                if (info != null && info.categories.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(info.categories, key = { it.id }) { issue ->
                            val label = if (issue.time.isNotBlank()) {
                                "${issue.title} · ${issue.time}"
                            } else {
                                issue.title
                            }
                            FilterChip(
                                selected = filter.selectedCategoryId == issue.id,
                                onClick = { onFilterChange(issue.id, null) },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                val types = info?.types.orEmpty()
                if (types.size > 1) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                    ) {
                        types.forEachIndexed { idx, option ->
                            SegmentedButton(
                                selected = filter.selectedType == option.id,
                                onClick = { onFilterChange(null, option.id) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = idx,
                                    count = types.size,
                                ),
                            ) {
                                Text(option.title)
                            }
                        }
                    }
                }

                PagedComicGrid(
                    state = state,
                    downloadedAlbumIds = downloadedIds,
                    onAlbumClick = onAlbumClick,
                    onLoadMore = onLoadMore,
                    onRefresh = onRefresh,
                    onLoginClick = onLoginClick,
                    onNetworkSettingsClick = onNetworkSettingsClick,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
