package com.pandatv.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pandatv.android.data.AppRepository
import com.pandatv.android.data.SourceParser
import com.pandatv.android.model.LiveChannel

@Composable
fun TvLiveScreen(
    repository: AppRepository,
    onPlayChannels: (List<LiveChannel>, Int) -> Unit
) {
    val liveSources by repository.liveSources.collectAsState()
    val favoriteChannels by repository.favoriteChannels.collectAsState()
    val activeLive = remember(liveSources) { liveSources.filter { it.isEnabled } }

    var selectedSourceId by remember { mutableStateOf<String?>(null) }
    val selectedSource = remember(activeLive, selectedSourceId) {
        activeLive.firstOrNull { it.id == selectedSourceId } ?: activeLive.firstOrNull()
    }

    var channels by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var selectedGroup by remember { mutableStateOf("全部") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val favGroup = "⭐ 收藏"

    val groups = remember(channels, favoriteChannels) {
        val list = mutableListOf("全部")
        if (favoriteChannels.isNotEmpty()) list.add(favGroup)
        list.addAll(channels.map { it.group }.distinct().filter { it.isNotBlank() })
        list
    }

    val displayedChannels = remember(channels, favoriteChannels, selectedGroup) {
        when (selectedGroup) {
            "全部" -> channels
            favGroup -> favoriteChannels
            else -> channels.filter { it.group == selectedGroup }
        }
    }

    LaunchedEffect(selectedSource?.id) {
        val src = selectedSource ?: return@LaunchedEffect
        isLoading = true
        errorMsg = null
        try {
            val raw = repository.cmsClient.fetchRawText(src.url)
            channels = SourceParser.parseLivePlaylist(raw)
            selectedGroup = "全部"
        } catch (t: Throwable) {
            errorMsg = t.message ?: "載入直播清單失敗"
            channels = emptyList()
        } finally {
            isLoading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("電視直播", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("（播放時可用遙控器 ↑↓ 直接換台）", fontSize = 13.sp, color = Color(0xFF94A3B8))
        }

        // Live Source Selector Row
        if (activeLive.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(activeLive, key = { it.id }) { src ->
                    TvPillButton(
                        text = src.name,
                        selected = selectedSource?.id == src.id,
                        onClick = { selectedSourceId = src.id }
                    )
                }
            }
        }

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (errorMsg != null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(errorMsg ?: "載入失敗", color = Color(0xFFF87171))
            }
        } else {
            Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                // Left Group List
                LazyColumn(
                    modifier = Modifier.width(190.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(groups) { grp ->
                        TvPillButton(
                            text = grp,
                            selected = selectedGroup == grp,
                            onClick = { selectedGroup = grp },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Right 3-Column Channel Grid
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val rows = displayedChannels.chunked(3)
                    itemsIndexed(rows) { rowIdx, row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEachIndexed { colIdx, ch ->
                                val flatIndex = rowIdx * 3 + colIdx
                                val isFav = repository.isFavoriteChannel(ch)
                                TvFocusSurface(
                                    onClick = { onPlayChannels(displayedChannels, flatIndex) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) { _ ->
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(Icons.Default.LiveTv, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(ch.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(ch.group, fontSize = 11.sp, color = Color(0xFF94A3B8), maxLines = 1)
                                        }
                                        IconButton(
                                            onClick = { repository.toggleFavoriteChannel(ch) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                                                contentDescription = "收藏",
                                                tint = if (isFav) Color(0xFFFBBF24) else Color(0xFF64748B),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}
