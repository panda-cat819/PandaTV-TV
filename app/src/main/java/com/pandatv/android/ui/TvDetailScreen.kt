package com.pandatv.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.pandatv.android.data.AppRepository
import com.pandatv.android.model.PlaySourceGroup
import com.pandatv.android.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
fun TvDetailScreen(
    initialVideo: VideoItem,
    variants: List<VideoItem>,
    repository: AppRepository,
    onBack: () -> Unit,
    onPlay: (VideoItem, PlaySourceGroup, Int) -> Unit
) {
    val favorites by repository.favoriteVideos.collectAsState()
    val showRecords by repository.showRecords.collectAsState()
    val latencyMap by repository.latencyMap.collectAsState()

    var currentVideo by remember(initialVideo) { mutableStateOf(initialVideo) }
    var allVariants by remember(initialVideo, variants) {
        mutableStateOf(variants.ifEmpty { listOf(initialVideo) })
    }
    var selectedGroupIndex by remember(currentVideo.id) { mutableIntStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isSearchingAlternatives by remember { mutableStateOf(false) }
    var isPingingSources by remember { mutableStateOf(false) }
    var noticeText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val activeGroup = currentVideo.playGroups.getOrNull(selectedGroupIndex) ?: currentVideo.playGroups.firstOrNull()
    val isFav = remember(favorites, currentVideo) { repository.isFavoriteVideo(currentVideo) }
    val savedRecord = remember(showRecords, currentVideo.title) { repository.showRecord(currentVideo.title) }

    suspend fun pingVariantSources(list: List<VideoItem>) {
        if (isPingingSources) return
        isPingingSources = true
        try {
            val allSources = repository.sources.value
            val targets = list.map { it.sourceID }.distinct()
                .mapNotNull { id -> allSources.firstOrNull { it.id == id } }
            coroutineScope {
                targets.map { src ->
                    async(Dispatchers.IO) {
                        val ms = repository.cmsClient.ping(src) ?: -1
                        repository.setLatency(src.id, ms)
                    }
                }.awaitAll()
            }
        } finally {
            isPingingSources = false
        }
    }

    suspend fun discoverAlternatives(autoSwitchIfDead: Boolean) {
        if (isSearchingAlternatives) return
        isSearchingAlternatives = true
        try {
            val found = repository.cmsClient.findAlternativeSources(
                title = currentVideo.title,
                sources = repository.activeSources(),
                excludingSourceId = currentVideo.sourceID
            )
            val existingIds = allVariants.map { it.sourceID }.toMutableSet()
            val merged = allVariants.toMutableList()
            for (item in found) {
                if (existingIds.add(item.sourceID)) {
                    merged.add(item)
                }
            }
            allVariants = merged

            if (autoSwitchIfDead && found.isNotEmpty()) {
                val best = found.first()
                currentVideo = best
                selectedGroupIndex = 0
                noticeText = "原片源已失效，已自動切換至「${best.sourceName}」"
            }
            pingVariantSources(merged)
        } finally {
            isSearchingAlternatives = false
        }
    }

    LaunchedEffect(initialVideo.id) {
        val src = repository.sources.value.firstOrNull { it.id == currentVideo.sourceID }
        val isSourceLive = src != null && repository.activeSources().any { it.id == src.id }
        if (currentVideo.playGroups.isEmpty() && src != null) {
            isRefreshing = true
            repository.cmsClient.fetchDetail(src, currentVideo.vodID)?.let { full ->
                currentVideo = full
                allVariants = allVariants.map { if (it.id == full.id) full else it }
            }
            isRefreshing = false
        }
        val needsFallback = !isSourceLive || currentVideo.playGroups.isEmpty()
        if (needsFallback) {
            val existingPlayable = allVariants.firstOrNull { v ->
                v.id != currentVideo.id &&
                    v.playGroups.isNotEmpty() &&
                    repository.activeSources().any { it.id == v.sourceID }
            }
            if (existingPlayable != null) {
                currentVideo = existingPlayable
                selectedGroupIndex = 0
                noticeText = "原片源已失效，已自動切換至「${existingPlayable.sourceName}」"
                launch { pingVariantSources(allVariants) }
            } else {
                discoverAlternatives(autoSwitchIfDead = true)
            }
        } else {
            launch { pingVariantSources(allVariants) }
            if (allVariants.size <= 1) {
                launch { discoverAlternatives(autoSwitchIfDead = false) }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0F19)),
        contentPadding = PaddingValues(horizontal = 36.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Top bar
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvPillButton(
                    text = "返回",
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White, modifier = Modifier.size(16.dp)) },
                    onClick = onBack
                )
                if (noticeText != null) {
                    Surface(
                        color = Color(0xFF14532D),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            noticeText ?: "",
                            color = Color(0xFF86EFAC),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // Wide TV Hero Header
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .width(170.dp)
                        .height(245.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1E293B))
                ) {
                    if (!currentVideo.posterURL.isNullOrBlank()) {
                        AsyncImage(
                            model = currentVideo.posterURL,
                            contentDescription = currentVideo.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(currentVideo.title, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        currentVideo.remarks?.let {
                            Text(it, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        val meta = listOfNotNull(currentVideo.year, currentVideo.area, currentVideo.category)
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(meta, fontSize = 14.sp, color = Color(0xFF94A3B8))
                        }
                    }

                    if (savedRecord != null) {
                        Text(
                            "上次看到：${savedRecord.lastEpisodeTitle} · ${savedRecord.formattedLastTimecode}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF34D399)
                        )
                    }

                    if (!currentVideo.synopsis.isNullOrBlank()) {
                        Text(
                            currentVideo.synopsis ?: "",
                            fontSize = 14.sp,
                            color = Color(0xFFCBD5E1),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (activeGroup != null && activeGroup.episodes.isNotEmpty()) {
                            val resumeIdx = (savedRecord?.lastEpisodeIndex ?: 0).coerceIn(0, activeGroup.episodes.lastIndex)
                            val label = if (savedRecord != null) {
                                "續看 ${savedRecord.lastEpisodeTitle} · ${savedRecord.formattedLastTimecode}"
                            } else "立即播放"
                            TvPillButton(
                                text = label,
                                selected = true,
                                leadingIcon = { Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp)) },
                                onClick = { onPlay(currentVideo, activeGroup, resumeIdx) }
                            )
                        }

                        TvPillButton(
                            text = if (isFav) "已收藏" else "加入收藏",
                            selected = isFav,
                            leadingIcon = {
                                Icon(
                                    if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    null,
                                    tint = if (isFav) Color(0xFFEC4899) else Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = { repository.toggleFavoriteVideo(currentVideo) }
                        )
                    }
                }
            }
        }

        // Always-visible Cross-Source Switcher with Live Ping
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("切換片源（共 ${allVariants.size} 個）", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    TvPillButton(
                        text = if (isSearchingAlternatives) "搜尋中…" else "搜尋其他片源",
                        onClick = { scope.launch { discoverAlternatives(autoSwitchIfDead = false) } }
                    )
                    TvPillButton(
                        text = if (isPingingSources) "測速中…" else "測速",
                        onClick = { scope.launch { pingVariantSources(allVariants) } }
                    )
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(allVariants, key = { "${it.sourceID}_${it.vodID}" }) { v ->
                        val ms = latencyMap[v.sourceID]
                        TvPillButton(
                            text = v.sourceName,
                            selected = v.id == currentVideo.id,
                            trailingBadge = ms?.let { if (it < 0) "逾時" else "${it}ms" },
                            trailingColor = when {
                                ms == null -> Color.Transparent
                                ms < 0 -> Color(0xFFF87171)
                                ms < 1200 -> Color(0xFF22C55E)
                                else -> Color(0xFFF59E0B)
                            },
                            onClick = {
                                currentVideo = v
                                selectedGroupIndex = 0
                                if (v.playGroups.isEmpty()) {
                                    scope.launch {
                                        val src = repository.sources.value.firstOrNull { it.id == v.sourceID } ?: return@launch
                                        isRefreshing = true
                                        repository.cmsClient.fetchDetail(src, v.vodID)?.let { full ->
                                            currentVideo = full
                                            allVariants = allVariants.map { if (it.id == full.id) full else it }
                                        }
                                        isRefreshing = false
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        // Play Line Switcher
        if (currentVideo.playGroups.size > 1) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("播放線路", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        itemsIndexed(currentVideo.playGroups) { idx, grp ->
                            TvPillButton(
                                text = grp.name,
                                selected = idx == selectedGroupIndex,
                                onClick = { selectedGroupIndex = idx }
                            )
                        }
                    }
                }
            }
        }

        // Episode Grid (6 columns for TV widescreen)
        item {
            Text("選集播放", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }

        if ((isRefreshing || isSearchingAlternatives) && activeGroup == null) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(vertical = 16.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Text(
                        if (isSearchingAlternatives) "原片源無回應，正在自動尋找可用片源…" else "載入集數中…",
                        color = Color(0xFF94A3B8)
                    )
                }
            }
        } else if (activeGroup != null) {
            val rows = activeGroup.episodes.chunked(6)
            items(rows) { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { ep ->
                        val epProg = savedRecord?.episodePositions?.get(ep.index)
                        val isLast = savedRecord?.lastEpisodeIndex == ep.index
                        TvFocusSurface(
                            onClick = { onPlay(currentVideo, activeGroup, ep.index) },
                            selected = isLast,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) { _ ->
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    ep.title,
                                    fontSize = 14.sp,
                                    fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (epProg != null && epProg.positionSeconds > 5.0) {
                                    Text(
                                        epProg.formattedPosition,
                                        fontSize = 11.sp,
                                        color = Color(0xFF34D399)
                                    )
                                }
                            }
                        }
                    }
                    repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
