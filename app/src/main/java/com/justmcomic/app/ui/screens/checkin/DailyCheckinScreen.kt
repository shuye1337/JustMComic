package com.justmcomic.app.ui.screens.checkin

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.justmcomic.app.ui.components.ExpressiveErrorView
import com.justmcomic.app.ui.components.ExpressiveLoadingView
import com.justmcomic.app.ui.components.ExpressiveMorphingLoadingIndicator

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
)
@Composable
fun DailyCheckinScreen(
    viewModel: DailyCheckinViewModel,
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            MediumTopAppBar(
                title = { Text("每日签到") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::loadDailyInfo) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
                    }
                },
            )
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
                    onRetry = viewModel::loadDailyInfo,
                    onLoginClick = onOpenLogin,
                    onNetworkSettingsClick = onOpenNetworkSettings,
                )
                state.info != null -> {
                    val info = state.info!!
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        item(key = "summary") {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = info.eventName?.ifBlank { null } ?: "每日打卡活动",
                                        style = MaterialTheme.typography.titleLarge,
                                    )
                                    info.currentProgress?.takeIf { it.isNotBlank() }?.let { prog ->
                                        Text(
                                            text = "当前进度：$prog",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        if (!info.threeDaysCoin.isNullOrBlank() || !info.threeDaysExp.isNullOrBlank()) {
                                            Text(
                                                text = "连续3天: ${info.threeDaysCoin ?: "0"}币 / ${info.threeDaysExp ?: "0"}EXP",
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                        if (!info.sevenDaysCoin.isNullOrBlank() || !info.sevenDaysExp.isNullOrBlank()) {
                                            Text(
                                                text = "连续7天: ${info.sevenDaysCoin ?: "0"}币 / ${info.sevenDaysExp ?: "0"}EXP",
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        state.checkinBanner?.let { msg ->
                            item(key = "banner") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(Icons.Rounded.EventAvailable, contentDescription = null)
                                        Text(msg, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }

                        // API calendar matrix
                        if (info.records.isNotEmpty()) {
                            item(key = "api_calendar") {
                                Surface(
                                    shape = RoundedCornerShape(22.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text("签到日历", style = MaterialTheme.typography.titleMedium)
                                        info.records.forEach { week ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                week.forEach { day ->
                                                    val bg = when {
                                                        day.signed == true -> MaterialTheme.colorScheme.primaryContainer
                                                        day.bonus -> MaterialTheme.colorScheme.tertiaryContainer
                                                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                                    }
                                                    val fg = when {
                                                        day.signed == true -> MaterialTheme.colorScheme.onPrimaryContainer
                                                        day.bonus -> MaterialTheme.colorScheme.onTertiaryContainer
                                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                    Column(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(bg)
                                                            .padding(vertical = 8.dp),
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                    ) {
                                                        Text(
                                                            text = day.date,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = fg,
                                                            textAlign = TextAlign.Center,
                                                        )
                                                        Spacer(modifier = Modifier.height(4.dp))
                                                        when {
                                                            day.signed == true -> Icon(
                                                                imageVector = Icons.Rounded.CheckCircle,
                                                                contentDescription = "已签",
                                                                tint = fg,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                            day.bonus -> Icon(
                                                                imageVector = Icons.Rounded.CardGiftcard,
                                                                contentDescription = "奖励",
                                                                tint = fg,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                            else -> Box(modifier = Modifier.size(16.dp))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (info.dateArray.isNotEmpty() || info.dateMiss.isNotEmpty()) {
                            item(key = "html_calendar") {
                                Surface(
                                    shape = RoundedCornerShape(22.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text("本月签到记录", style = MaterialTheme.typography.titleMedium)
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            info.dateArray.forEach { d ->
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = MaterialTheme.colorScheme.primaryContainer,
                                                ) {
                                                    Text(
                                                        text = "${d}日 ✓",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    )
                                                }
                                            }
                                            info.dateMiss.forEach { d ->
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                ) {
                                                    Text(
                                                        text = "${d}日 漏",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "checkin_btn") {
                            Button(
                                onClick = viewModel::performCheckin,
                                enabled = !state.isCheckingIn && !state.isAlreadyCheckedIn,
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp),
                            ) {
                                if (state.isCheckingIn) {
                                    ExpressiveMorphingLoadingIndicator(
                                        size = 24.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        containerColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.2f),
                                    )
                                } else {
                                    Icon(Icons.Rounded.EventAvailable, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (state.isAlreadyCheckedIn) "今日已完成签到" else "立即打卡签到",
                                        style = MaterialTheme.typography.labelLarge,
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
