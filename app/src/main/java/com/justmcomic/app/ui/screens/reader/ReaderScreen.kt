package com.justmcomic.app.ui.screens.reader

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.justmcomic.app.data.image.JmPageRequest
import com.justmcomic.app.data.model.ReaderMode
import com.justmcomic.app.ui.components.ExpressiveErrorView
import com.justmcomic.app.ui.components.ExpressiveFloatingToolbar
import com.justmcomic.app.ui.components.ExpressiveLoadingView
import com.justmcomic.app.ui.components.ExpressiveMorphingLoadingIndicator
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var hudVisible by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }

    val view = LocalView.current
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val rootFocusRequester = remember { FocusRequester() }

    // System bars visibility synced with HUD
    DisposableEffect(hudVisible, view) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hudVisible) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            activity?.window?.let { w ->
                WindowCompat.getInsetsController(w, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Keep screen on & brightness override
    DisposableEffect(settings.keepScreenOn, settings.readerBrightness) {
        val window = activity?.window
        if (window != null) {
            if (settings.keepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val lp = window.attributes
            lp.screenBrightness = if (settings.readerBrightness < 0f) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                settings.readerBrightness.coerceIn(0.05f, 1f)
            }
            window.attributes = lp
        }
        onDispose {
            activity?.window?.let { w ->
                w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val lp = w.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = lp
            }
        }
    }

    LaunchedEffect(Unit) {
        runCatching { rootFocusRequester.requestFocus() }
    }

    val listState = rememberLazyListState()
    val pagerState = rememberPagerState(
        initialPage = state.currentPage.coerceIn(0, (state.totalPages - 1).coerceAtLeast(0)),
        pageCount = { state.totalPages.coerceAtLeast(1) },
    )

    // Sync initial page when chapter loads
    LaunchedEffect(state.photoId, state.totalPages) {
        if (state.totalPages > 0) {
            val target = state.currentPage.coerceIn(0, state.totalPages - 1)
            if (settings.defaultReaderMode == ReaderMode.VERTICAL_WEBTOON) {
                listState.scrollToItem(target)
            } else {
                pagerState.scrollToPage(target)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (!settings.volumeKeyTurnPage || keyEvent.type != KeyEventType.KeyDown || state.totalPages == 0) {
                    return@onPreviewKeyEvent false
                }
                when (keyEvent.key) {
                    Key.VolumeDown -> {
                        val next = (state.currentPage + 1).coerceAtMost(state.totalPages - 1)
                        scope.launch {
                            if (settings.defaultReaderMode == ReaderMode.VERTICAL_WEBTOON) {
                                listState.animateScrollToItem(next)
                            } else {
                                pagerState.animateScrollToPage(next)
                            }
                        }
                        viewModel.onPageChanged(next)
                        true
                    }
                    Key.VolumeUp -> {
                        val prev = (state.currentPage - 1).coerceAtLeast(0)
                        scope.launch {
                            if (settings.defaultReaderMode == ReaderMode.VERTICAL_WEBTOON) {
                                listState.animateScrollToItem(prev)
                            } else {
                                pagerState.animateScrollToPage(prev)
                            }
                        }
                        viewModel.onPageChanged(prev)
                        true
                    }
                    else -> false
                }
            },
    ) {
        when {
            state.isLoading -> {
                ExpressiveLoadingView(message = "正在解码还原漫画页面…")
            }
            state.error != null -> {
                ExpressiveErrorView(
                    error = state.error!!,
                    onRetry = { viewModel.loadChapter(state.photoId, state.currentPage, forceRefresh = true) },
                    onLoginClick = onOpenLogin,
                    onNetworkSettingsClick = onOpenNetworkSettings,
                )
            }
            state.pages.isNotEmpty() -> {
                if (settings.defaultReaderMode == ReaderMode.VERTICAL_WEBTOON) {
                    val firstVisible by remember {
                        derivedStateOf { listState.firstVisibleItemIndex }
                    }
                    LaunchedEffect(firstVisible) {
                        if (firstVisible in state.pages.indices) {
                            viewModel.onPageChanged(firstVisible)
                        }
                    }

                    WebtoonReaderContent(
                        pages = state.pages,
                        listState = listState,
                        spacingDp = settings.webtoonPageSpacingDp,
                        hasPrevChapter = state.hasPrevChapter,
                        hasNextChapter = state.hasNextChapter,
                        onPrevChapter = viewModel::openPrevChapter,
                        onNextChapter = viewModel::openNextChapter,
                        onToggleHud = { hudVisible = !hudVisible },
                    )
                } else {
                    LaunchedEffect(pagerState.currentPage) {
                        viewModel.onPageChanged(pagerState.currentPage)
                    }
                    var currentPageZoomed by remember { mutableStateOf(false) }

                    HorizontalPager(
                        state = pagerState,
                        reverseLayout = settings.defaultReaderMode == ReaderMode.PAGED_R2L,
                        userScrollEnabled = !currentPageZoomed,
                        modifier = Modifier.fillMaxSize(),
                    ) { pageIdx ->
                        val pageItem = state.pages[pageIdx]
                        ZoomablePagedItem(
                            item = pageItem,
                            isRightToLeft = settings.defaultReaderMode == ReaderMode.PAGED_R2L,
                            onZoomStateChange = { zoomed ->
                                if (pageIdx == pagerState.currentPage) {
                                    currentPageZoomed = zoomed
                                }
                            },
                            onTapCenter = { hudVisible = !hudVisible },
                            onTapPrev = {
                                val target = pagerState.currentPage - 1
                                if (target >= 0) {
                                    scope.launch { pagerState.animateScrollToPage(target) }
                                } else if (state.hasPrevChapter) {
                                    viewModel.openPrevChapter()
                                }
                            },
                            onTapNext = {
                                val target = pagerState.currentPage + 1
                                if (target < state.totalPages) {
                                    scope.launch { pagerState.animateScrollToPage(target) }
                                } else if (state.hasNextChapter) {
                                    viewModel.openNextChapter()
                                }
                            },
                        )
                    }
                }
            }
        }

        // Top HUD Bar
        AnimatedVisibility(
            visible = hudVisible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                tonalElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "退出阅读",
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.albumTitle.ifBlank { "漫画阅读" },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append(state.chapterTitle)
                                if (state.totalPages > 0) {
                                    append(" · ${state.currentPage + 1}/${state.totalPages}")
                                }
                                if (state.isOfflineSource) append(" (离线)")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(Icons.Rounded.Tune, contentDescription = "阅读设置")
                    }
                }
            }
        }

        // Bottom M3 Expressive Floating Toolbar HUD
        if (state.totalPages > 0) {
            var sliderValue by remember(state.currentPage, state.photoId) {
                mutableFloatStateOf(state.currentPage.toFloat())
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExpressiveFloatingToolbar(visible = hudVisible) {
                    IconButton(
                        onClick = viewModel::openPrevChapter,
                        enabled = state.hasPrevChapter,
                    ) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "上一话")
                    }

                    Text(
                        text = "${sliderValue.roundToInt() + 1}/${state.totalPages}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(48.dp),
                    )

                    Slider(
                        value = sliderValue,
                        onValueChange = { sliderValue = it },
                        onValueChangeFinished = {
                            val target = sliderValue.roundToInt().coerceIn(0, state.totalPages - 1)
                            viewModel.onPageChanged(target)
                            scope.launch {
                                if (settings.defaultReaderMode == ReaderMode.VERTICAL_WEBTOON) {
                                    listState.scrollToItem(target)
                                } else {
                                    pagerState.scrollToPage(target)
                                }
                            }
                        },
                        valueRange = 0f..(state.totalPages - 1).coerceAtLeast(1).toFloat(),
                        modifier = Modifier.weight(1f),
                    )

                    IconButton(
                        onClick = viewModel::openNextChapter,
                        enabled = state.hasNextChapter,
                    ) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "下一话")
                    }

                    IconButton(onClick = { showChaptersSheet = true }) {
                        Icon(Icons.AutoMirrored.Rounded.List, contentDescription = "章节目录")
                    }
                }
            }
        }
    }

    // Chapter List Sheet
    if (showChaptersSheet) {
        ModalBottomSheet(onDismissRequest = { showChaptersSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
            ) {
                Text(
                    text = "章节目录 (${state.episodes.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                LazyColumn(
                    modifier = Modifier.height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(state.episodes, key = { _, ep -> ep.photoId }) { idx, ep ->
                        val isCurrent = ep.photoId == state.photoId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    showChaptersSheet = false
                                    if (!isCurrent) {
                                        viewModel.loadChapter(ep.photoId, startPage = 0)
                                    }
                                },
                        ) {
                            ListItem(
                                headlineContent = {
                                    Text(ep.title.ifBlank { "第${idx + 1}話" })
                                },
                                trailingContent = if (isCurrent) {
                                    { Text("当前", style = MaterialTheme.typography.labelSmall) }
                                } else null,
                            )
                        }
                    }
                }
            }
        }
    }

    // Reader Settings Sheet
    if (showSettingsSheet) {
        ModalBottomSheet(onDismissRequest = { showSettingsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("阅读设置", style = MaterialTheme.typography.titleLarge)

                Text("阅读模式", style = MaterialTheme.typography.labelLarge)
                val modes = listOf(
                    ReaderMode.VERTICAL_WEBTOON to "条漫竖滑",
                    ReaderMode.PAGED_L2R to "左至右",
                    ReaderMode.PAGED_R2L to "右至左",
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            selected = settings.defaultReaderMode == mode,
                            onClick = { viewModel.updateReaderMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                        ) {
                            Text(label)
                        }
                    }
                }

                if (settings.defaultReaderMode == ReaderMode.VERTICAL_WEBTOON) {
                    Column {
                        Text(
                            text = "条漫页间距: ${settings.webtoonPageSpacingDp} dp",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Slider(
                            value = settings.webtoonPageSpacingDp.toFloat(),
                            onValueChange = { viewModel.updateWebtoonSpacing(it.roundToInt()) },
                            valueRange = 0f..16f,
                        )
                    }
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.Brightness6, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = if (settings.readerBrightness < 0f) {
                                    "屏幕亮度: 跟随系统"
                                } else {
                                    "屏幕亮度: ${(settings.readerBrightness * 100).roundToInt()}%"
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        if (settings.readerBrightness >= 0f) {
                            FilledTonalButton(
                                onClick = { viewModel.updateBrightness(-1f) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text("恢复系统")
                            }
                        }
                    }
                    Slider(
                        value = if (settings.readerBrightness < 0f) 0.5f else settings.readerBrightness,
                        onValueChange = { viewModel.updateBrightness(it.coerceIn(0.05f, 1f)) },
                        valueRange = 0.05f..1f,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("音量键翻页", style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = settings.volumeKeyTurnPage,
                        onCheckedChange = viewModel::updateVolumeKeyTurnPage,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("阅读时屏幕常亮", style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = settings.keepScreenOn,
                        onCheckedChange = viewModel::updateKeepScreenOn,
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun WebtoonReaderContent(
    pages: List<ReaderPageItem>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    spacingDp: Int,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onToggleHud: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f
                            offsetX = 0f
                        } else {
                            scale = 2f
                        }
                    },
                    onTap = { onToggleHud() },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 || scale > 1.02f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val newScale = (scale * zoom).coerceIn(1f, 3f)
                            val changed = zoom != 1f || (scale > 1.02f && pan.x != 0f)
                            scale = newScale
                            if (newScale > 1.02f) {
                                val maxOffset = (size.width * (newScale - 1f)) / 2f
                                offsetX = (offsetX + pan.x).coerceIn(-maxOffset, maxOffset)
                            } else {
                                offsetX = 0f
                            }
                            if (pressedCount >= 2 && changed) {
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                ),
            verticalArrangement = Arrangement.spacedBy(spacingDp.dp),
        ) {
            itemsIndexed(pages, key = { _, p -> "${p.imageDetail.photoId}_${p.index}" }) { _, page ->
                ReaderPageImage(
                    item = page,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item(key = "chapter_footer") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalButton(
                        onClick = onPrevChapter,
                        enabled = hasPrevChapter,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("上一话")
                    }
                    Button(
                        onClick = onNextChapter,
                        enabled = hasNextChapter,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (hasNextChapter) "进入下一话" else "已是最后一话")
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomablePagedItem(
    item: ReaderPageItem,
    isRightToLeft: Boolean,
    onZoomStateChange: (Boolean) -> Unit,
    onTapCenter: () -> Unit,
    onTapPrev: () -> Unit,
    onTapNext: () -> Unit,
) {
    var scale by remember(item.index) { mutableFloatStateOf(1f) }
    var offset by remember(item.index) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(scale) {
        onZoomStateChange(scale > 1.05f)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val containerWidth = constraints.maxWidth.toFloat()
        val containerHeight = constraints.maxHeight.toFloat()
        val gestureModifier = Modifier
            .fillMaxSize()
            .pointerInput(item.index, isRightToLeft) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.2f
                        }
                    },
                    onTap = { tapOffset ->
                        if (scale > 1.1f) {
                            onTapCenter()
                        } else {
                            val ratio = tapOffset.x / size.width.toFloat()
                            when {
                                ratio < 0.28f -> if (isRightToLeft) onTapNext() else onTapPrev()
                                ratio > 0.72f -> if (isRightToLeft) onTapPrev() else onTapNext()
                                else -> onTapCenter()
                            }
                        }
                    },
                )
            }
            .pointerInput(item.index, containerWidth, containerHeight) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomed = scale > 1.05f
                        if (pressedCount >= 2 || zoomed) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextScale = (scale * zoomChange).coerceIn(1f, 3.5f)
                            scale = nextScale
                            if (nextScale > 1.05f) {
                                val maxX = (containerWidth * (nextScale - 1f)) / 2f
                                val maxY = (containerHeight * (nextScale - 1f)) / 2f
                                offset = Offset(
                                    x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                            } else {
                                offset = Offset.Zero
                            }
                            if (pressedCount >= 2 || zoomed) {
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }

        Box(
            modifier = gestureModifier,
            contentAlignment = Alignment.Center,
        ) {
            ReaderPageImage(
                item = item,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
            )
        }
    }
}

@Composable
private fun ReaderPageImage(
    item: ReaderPageItem,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var retryToken by remember { mutableIntStateOf(0) }

    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(JmPageRequest(item.imageDetail, item.localPath))
            .setParameter("retry", retryToken)
            .crossfade(false)
            .build(),
        contentDescription = "第 ${item.index + 1} 页",
        contentScale = contentScale,
        modifier = modifier,
        loading = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
                    .background(Color(0xFF141414)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExpressiveMorphingLoadingIndicator(size = 38.dp)
                    Text(
                        text = "P.${item.index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f),
                    )
                }
            }
        },
        error = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
                    .background(Color(0xFF1A1415))
                    .clickable { retryToken++ },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        text = "P.${item.index + 1} 加载失败，点击重试",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.75f),
                    )
                }
            }
        },
    )
}
