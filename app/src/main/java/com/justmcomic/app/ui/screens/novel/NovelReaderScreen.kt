package com.justmcomic.app.ui.screens.novel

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.ui.components.ExpressiveEmptyView
import com.justmcomic.app.ui.components.ExpressiveErrorView
import com.justmcomic.app.ui.components.ExpressiveLoadingView
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovelReaderScreen(
    viewModel: NovelReaderViewModel,
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    var showChapterSheet by remember { mutableStateOf(false) }

    LaunchedEffect(state.currentNcid, state.content) {
        scrollState.scrollTo(0)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.chapterTitle.ifBlank { "章节阅读" },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.novelTitle.isNotBlank()) {
                            Text(
                                text = state.novelTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.adjustFontSize(-2f) }) {
                        Icon(Icons.Rounded.Remove, contentDescription = "缩小字体")
                    }
                    Text(
                        text = "${state.fontSizeSp.toInt()}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    IconButton(onClick = { viewModel.adjustFontSize(2f) }) {
                        Icon(Icons.Rounded.Add, contentDescription = "放大字体")
                    }
                    TextButton(onClick = viewModel::toggleLang) {
                        Icon(Icons.Rounded.Translate, contentDescription = "简繁切换")
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (state.lang.equals("cn", ignoreCase = true)) "简" else "繁")
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val prev = state.prevChapter
                    OutlinedButton(
                        onClick = { if (prev != null) viewModel.loadChapter(prev.ncid) },
                        enabled = prev != null && !state.isLoading,
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("上一章")
                    }

                    TextButton(
                        onClick = { showChapterSheet = true },
                        enabled = state.chapters.isNotEmpty(),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("目录")
                    }

                    val next = state.nextChapter
                    FilledTonalButton(
                        onClick = { if (next != null) viewModel.loadChapter(next.ncid) },
                        enabled = next != null && !state.isLoading,
                    ) {
                        Text("下一章")
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                state.isLoading -> ExpressiveLoadingView()
                state.error != null -> ExpressiveErrorView(
                    error = state.error!!,
                    onRetry = { viewModel.loadChapter(state.currentNcid) },
                    onLoginClick = onOpenLogin,
                    onNetworkSettingsClick = onOpenNetworkSettings,
                )
                state.content == null || state.content!!.paragraphs.isEmpty() -> ExpressiveEmptyView(
                    title = "章节内容为空",
                    subtitle = "可能需要解锁购买或章节尚未同步",
                    actionLabel = "重试",
                    onActionClick = { viewModel.loadChapter(state.currentNcid) },
                )
                else -> {
                    val chapter = state.content!!
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (chapter.title.isNotBlank()) {
                            Text(
                                text = chapter.title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                        }

                        chapter.paragraphs.forEach { paragraph ->
                            Text(
                                text = paragraph,
                                fontSize = state.fontSizeSp.sp,
                                lineHeight = (state.fontSizeSp * 1.75f).sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }

                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    if (showChapterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = state.currentIndex.coerceAtLeast(0),
        )
        ModalBottomSheet(
            onDismissRequest = { showChapterSheet = false },
            sheetState = sheetState,
            dragHandle = { BottomSheetDefaults.DragHandle() },
        ) {
            Text(
                text = "章节目录 (${state.chapters.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(state.chapters, key = { it.ncid }) { chapter ->
                    val isCurrent = chapter.ncid == state.currentNcid
                    ListItem(
                        headlineContent = {
                            Text(
                                text = chapter.title.ifBlank { "第 ${chapter.sort} 章" },
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = if (isCurrent) {
                            { Text("当前", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                        } else null,
                        modifier = Modifier.clickable {
                            showChapterSheet = false
                            scope.launch {
                                viewModel.loadChapter(chapter.ncid)
                            }
                        },
                    )
                }
            }
        }
    }
}
