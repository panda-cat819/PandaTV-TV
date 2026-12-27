package com.pandatv.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pandatv.android.data.AppRepository
import com.pandatv.android.model.*
import kotlinx.coroutines.launch

@Composable
fun TvHomeScreen(
    repository: AppRepository,
    onOpenVideo: (VideoItem, List<VideoItem>) -> Unit,
    onResumeHistory: (WatchHistoryItem) -> Unit
) {
    val sources by repository.sources.collectAsState()
    val filterAdult by repository.filterAdult.collectAsState()
    val history by repository.historyItems.collectAsState()
    val latencyMap by repository.latencyMap.collectAsState()

    val activeSources = remember(sources, filterAdult) {
        sources.filter { it.isEnabled && (!filterAdult || !it.isAdult) }
    }

    var selectedSourceId by remember { mutableStateOf<String?>(null) } // null = 全部資源（預設）
    val selectedSource = remember(activeSources, selectedSourceId) {
        selectedSourceId?.let { id -> activeSources.firstOrNull { it.id == id } }
    }
    val targetSources = remember(activeSources, selectedSource) {
        if (selectedSource != null) listOf(selectedSource) else activeSources
    }

    var selectedCategory by remember { mutableStateOf(ExploreCategory.LATEST) }
    var selectedSort by remember { mutableStateOf(ExploreSortOrder.LATEST) }
    var showSourceDialog by remember { mutableStateOf(false) }

    var videos by remember { mutableStateOf<List<AggregatedVideo>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var isLoading by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun loadInitial() {
        val srcs = targetSources
        if (srcs.isEmpty()) {
            videos = emptyList()
            return
        }
        isLoading = true
        errorMessage = null
        currentPage = 1
        try {
            videos = repository.cmsClient.fetchExplore(srcs, selectedCategory, selectedSort, page = 1)
        } catch (t: Throwable) {
            errorMessage = t.message ?: "載入失敗"
        } finally {
            isLoading = false
        }
    }

    suspend fun loadMore() {
        val srcs = targetSources
        if (srcs.isEmpty() || isLoadingMore) return
        isLoadingMore = true
        val nextPage = currentPage + 1
        runCatching {
            val more = repository.cmsClient.fetchExplore(srcs, selectedCategory, selectedSort, page = nextPage)
            val existingKeys = videos.map { it.normalizedTitle }.toSet()
            val fresh = more.filter { it.normalizedTitle !in existingKeys }
            if (fresh.isNotEmpty()) {
                videos = videos + fresh
                currentPage = nextPage
            }
        }
        isLoadingMore = false
    }

    LaunchedEffect(selectedSource?.id, selectedCategory, selectedSort, activeSources.size) {
        loadInitial()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Top Category + Sort + Source Picker Bar
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ExploreCategory.entries.forEach { cat ->
                        TvPillButton(
                            text = cat.label,
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat }
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    TvPillButton(
                        text = selectedSource?.name ?: "全部資源",
                        selected = selectedSource != null,
                        leadingIcon = {
                            Icon(Icons.Default.Tune, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        },
                        onClick = { showSourceDialog = true }
                    )

                    TvPillButton(
                        text = "重新整理",
                        leadingIcon = {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        },
                        onClick = { scope.launch { loadInitial() } }
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ExploreSortOrder.entries.forEach { ord ->
                        TvPillButton(
                            text = ord.label,
                            selected = selectedSort == ord,
                            onClick = { selectedSort = ord }
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (selectedSource == null) "已整合多片源 · 優先顯示最新年份" else "目前片源：${selectedSource.name}",
                        fontSize = 12.sp,
                        color = Color(0xFF94A3B8)
                    )
                }
            }
        }

        // Continue Watching Row
        if (history.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("繼續觀看", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(history.take(10), key = { it.id }) { item ->
                            TvPosterCard(
                                video = item.video,
                                subtitleOverride = "${item.episodeTitle} · ${item.formattedPosition}",
                                onClick = { onResumeHistory(item) },
                                modifier = Modifier.width(150.dp)
                            )
                        }
                    }
                }
            }
        }

        // Video Grid
        if (isLoading && videos.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator()
                        Text("正在載入影片…", color = Color(0xFF94A3B8))
                    }
                }
            }
        } else if (errorMessage != null && videos.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(errorMessage ?: "載入失敗", color = Color(0xFFF87171))
                        TvPillButton(text = "重試", onClick = { scope.launch { loadInitial() } })
                    }
                }
            }
        } else {
            val rows = videos.chunked(5)
            items(rows) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    row.forEach { agg ->
                        TvPosterCard(
                            video = agg.primary,
                            sourceCountBadge = agg.sourceCount,
                            onClick = { onOpenVideo(agg.primary, agg.variants) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            if (videos.isNotEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        TvPillButton(
                            text = if (isLoadingMore) "載入中…" else "載入更多（第 $currentPage 頁）",
                            onClick = { scope.launch { loadMore() } }
                        )
                    }
                }
            }
        }
    }

    // D-Pad Friendly Source Selector Dialog
    if (showSourceDialog) {
        AlertDialog(
            onDismissRequest = { showSourceDialog = false },
            containerColor = Color(0xFF111827),
            title = { Text("選擇點播片源（共 ${activeSources.size} 個啟用）", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        TvPillButton(
                            text = "全部資源（整合）",
                            selected = selectedSource == null,
                            onClick = {
                                selectedSourceId = null
                                showSourceDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    items(activeSources, key = { it.id }) { src ->
                        val ms = latencyMap[src.id]
                        TvPillButton(
                            text = src.name,
                            selected = selectedSource?.id == src.id,
                            trailingBadge = ms?.let { if (it < 0) "逾時" else "${it}ms" },
                            trailingColor = when {
                                ms == null -> Color.Transparent
                                ms < 0 -> Color(0xFFF87171)
                                ms < 1200 -> Color(0xFF22C55E)
                                else -> Color(0xFFF59E0B)
                            },
                            onClick = {
                                selectedSourceId = src.id
                                showSourceDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TvPillButton(text = "關閉", onClick = { showSourceDialog = false })
            }
        )
    }
}
