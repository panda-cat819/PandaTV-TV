package com.pandatv.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pandatv.android.data.AppRepository
import com.pandatv.android.model.LiveChannel
import com.pandatv.android.model.PlaySourceGroup
import com.pandatv.android.model.VideoItem
import com.pandatv.android.model.WatchHistoryItem

sealed class TvPlayerRequest {
    data class Online(val video: VideoItem, val group: PlaySourceGroup, val startIndex: Int) : TvPlayerRequest()
    data class Live(val channels: List<LiveChannel>, val startIndex: Int) : TvPlayerRequest()
}

private sealed class TvRoute {
    data class Detail(val video: VideoItem, val variants: List<VideoItem>) : TvRoute()
    data class Player(val request: TvPlayerRequest) : TvRoute()
}

private enum class TvNavTab(val label: String, val icon: ImageVector) {
    EXPLORE("探索", Icons.Default.Movie),
    LIVE("直播", Icons.Default.LiveTv),
    SEARCH("搜尋", Icons.Default.Search),
    LIBRARY("收藏與紀錄", Icons.Default.Bookmarks),
    SETTINGS("設定", Icons.Default.Tune)
}

@Composable
fun PandaTVTvApp(repository: AppRepository) {
    LaunchedEffect(Unit) {
        repository.syncDailyPresetSources(force = false)
        if (repository.cloudSync.isSignedIn) {
            repository.cloudSync.syncAll(isInitialMerge = true)
        }
    }

    var selectedTab by remember { mutableStateOf(TvNavTab.EXPLORE) }
    val backStack = remember { mutableStateListOf<TvRoute>() }

    BackHandler(enabled = backStack.isNotEmpty()) {
        backStack.removeLastOrNull()
    }

    val openDetail: (VideoItem, List<VideoItem>) -> Unit = { video, variants ->
        backStack.add(TvRoute.Detail(video, variants))
    }

    val resumeHistory: (WatchHistoryItem) -> Unit = { item ->
        val hasLiveSource = repository.activeSources().any { it.id == item.video.sourceID }
        val grp = item.video.playGroups.firstOrNull { it.name == item.groupName }
            ?: item.video.preferredPlayGroup
        if (hasLiveSource && grp != null) {
            val idx = item.episodeIndex.coerceIn(0, grp.episodes.lastIndex)
            backStack.add(TvRoute.Player(TvPlayerRequest.Online(item.video, grp, idx)))
        } else {
            // Source missing or dead: route to DetailScreen for automatic cross-source recovery
            backStack.add(TvRoute.Detail(item.video, listOf(item.video)))
        }
    }

    val topRoute = backStack.lastOrNull()
    if (topRoute != null) {
        when (topRoute) {
            is TvRoute.Detail -> TvDetailScreen(
                initialVideo = topRoute.video,
                variants = topRoute.variants,
                repository = repository,
                onBack = { backStack.removeLastOrNull() },
                onPlay = { video, group, idx ->
                    backStack.add(TvRoute.Player(TvPlayerRequest.Online(video, group, idx)))
                }
            )
            is TvRoute.Player -> TvPlayerScreen(
                request = topRoute.request,
                repository = repository,
                onBack = { backStack.removeLastOrNull() }
            )
        }
        return
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0F19))
    ) {
        // Left 10-foot Navigation Rail
        Column(
            modifier = Modifier
                .width(190.dp)
                .fillMaxHeight()
                .background(Color(0xFF111827))
                .padding(horizontal = 14.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Icon(
                    Icons.Default.LiveTv,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Column {
                    Text("PandaTV", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Android TV", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                }
            }

            Spacer(Modifier.height(8.dp))

            TvNavTab.entries.forEach { tab ->
                val isSelected = selectedTab == tab
                TvFocusSurface(
                    onClick = { selectedTab = tab },
                    selected = isSelected,
                    shape = RoundedCornerShape(12.dp),
                    containerColor = if (isSelected) Color(0xFF312E81) else Color.Transparent,
                    focusedContainerColor = Color(0xFF4338CA),
                    focusScale = 1.04f,
                    modifier = Modifier.fillMaxWidth()
                ) { isFocused ->
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            tab.icon,
                            contentDescription = tab.label,
                            tint = if (isSelected || isFocused) Color.White else Color(0xFF94A3B8),
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            tab.label,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected || isFocused) Color.White else Color(0xFFCBD5E1)
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            Text(
                "v1.0.0 · 遙控器版",
                fontSize = 11.sp,
                color = Color(0xFF64748B),
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }

        // Main TV Content Pane
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            when (selectedTab) {
                TvNavTab.EXPLORE -> TvHomeScreen(
                    repository = repository,
                    onOpenVideo = openDetail,
                    onResumeHistory = resumeHistory
                )
                TvNavTab.LIVE -> TvLiveScreen(
                    repository = repository,
                    onPlayChannels = { channels, idx ->
                        backStack.add(TvRoute.Player(TvPlayerRequest.Live(channels, idx)))
                    }
                )
                TvNavTab.SEARCH -> TvSearchScreen(
                    repository = repository,
                    onOpenVideo = openDetail
                )
                TvNavTab.LIBRARY -> TvLibraryScreen(
                    repository = repository,
                    onOpenVideo = openDetail,
                    onResumeHistory = resumeHistory
                )
                TvNavTab.SETTINGS -> TvSettingsScreen(repository = repository)
            }
        }
    }
}

@Composable
private fun TvLibraryScreen(
    repository: AppRepository,
    onOpenVideo: (VideoItem, List<VideoItem>) -> Unit,
    onResumeHistory: (WatchHistoryItem) -> Unit
) {
    val favorites by repository.favoriteVideos.collectAsState()
    val history by repository.historyItems.collectAsState()
    var isDeleteHistoryMode by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("繼續觀看（${history.size}）", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                if (isDeleteHistoryMode) {
                    Text("按 OK 鍵刪除指定紀錄", fontSize = 13.sp, color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                if (history.isNotEmpty()) {
                    TvPillButton(
                        text = if (isDeleteHistoryMode) "完成" else "選擇刪除",
                        selected = isDeleteHistoryMode,
                        onClick = { isDeleteHistoryMode = !isDeleteHistoryMode }
                    )
                    TvPillButton(text = "清除全部", onClick = {
                        isDeleteHistoryMode = false
                        repository.clearHistory()
                    })
                }
            }
        }
        if (history.isEmpty()) {
            item {
                Text("尚無觀看紀錄", color = Color(0xFF94A3B8), fontSize = 14.sp)
            }
        } else {
            val rows = history.chunked(5)
            items(rows) { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { item ->
                        TvPosterCard(
                            video = item.video,
                            subtitleOverride = if (isDeleteHistoryMode) "✕ 按 OK 刪除此紀錄" else "${item.episodeTitle} · ${item.formattedPosition}",
                            onClick = {
                                if (isDeleteHistoryMode) {
                                    repository.removeHistoryItem(item)
                                } else {
                                    onResumeHistory(item)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        item {
            Text("我的收藏 / 追劇清單（${favorites.size}）", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        if (favorites.isEmpty()) {
            item {
                Text("尚無收藏影片，可在影片詳情頁點擊收藏加入追劇清單。", color = Color(0xFF94A3B8), fontSize = 14.sp)
            }
        } else {
            val favRows = favorites.chunked(5)
            items(favRows) { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { v ->
                        TvPosterCard(
                            video = v,
                            onClick = { onOpenVideo(v, listOf(v)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
