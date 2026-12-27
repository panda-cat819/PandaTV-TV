package com.pandatv.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pandatv.android.data.AppleCMSClient
import com.pandatv.android.data.AppRepository
import com.pandatv.android.model.AggregatedVideo
import com.pandatv.android.model.VideoItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun TvSearchScreen(
    repository: AppRepository,
    onOpenVideo: (VideoItem, List<VideoItem>) -> Unit
) {
    val recentQueries by repository.recentSearches.collectAsState()
    var query by remember { mutableStateOf("") }
    var rawResults by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var aggregated by remember { mutableStateOf<List<AggregatedVideo>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var doneCount by remember { mutableIntStateOf(0) }
    var totalCount by remember { mutableIntStateOf(0) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    fun runSearch(term: String) {
        val trimmed = term.trim()
        if (trimmed.isEmpty()) return
        searchJob?.cancel()
        repository.addRecentSearch(trimmed)
        val active = repository.activeSources()
        rawResults = emptyList()
        aggregated = emptyList()
        doneCount = 0
        totalCount = active.size
        isSearching = true
        hasSearched = true

        searchJob = scope.launch {
            repository.cmsClient.searchStream(active, trimmed).collect { (_, batch) ->
                doneCount++
                if (batch.isNotEmpty()) {
                    rawResults = rawResults + batch
                    aggregated = AppleCMSClient.aggregateSearchResults(rawResults, trimmed)
                }
            }
            isSearching = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("全網聚合搜尋", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("輸入電影、電視劇、動漫或綜藝名稱") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch(query) }),
                modifier = Modifier.weight(1f)
            )
            TvPillButton(
                text = "搜尋",
                selected = true,
                onClick = { runSearch(query) }
            )
            if (query.isNotEmpty()) {
                TvPillButton(
                    text = "清除",
                    onClick = {
                        query = ""
                        searchJob?.cancel()
                        isSearching = false
                        hasSearched = false
                        rawResults = emptyList()
                        aggregated = emptyList()
                    }
                )
            }
        }

        if (recentQueries.isNotEmpty() && !hasSearched) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("搜尋紀錄", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFFCBD5E1))
                TvPillButton(text = "清除紀錄", onClick = { repository.clearRecentSearches() })
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(recentQueries) { term ->
                    TvPillButton(text = term, onClick = { query = term; runSearch(term) })
                }
            }
        }

        if (hasSearched) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isSearching) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("並行搜尋中 ($doneCount/$totalCount) · 已找到 ${aggregated.size} 部（精準相關度排序）", fontSize = 13.sp, color = Color(0xFF94A3B8))
                } else {
                    Text("共找到 ${aggregated.size} 部相符影片", fontSize = 13.sp, color = Color(0xFF94A3B8))
                }
            }

            if (!isSearching && aggregated.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("找不到與「$query」相符的影片。", color = Color(0xFF94A3B8))
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val rows = aggregated.chunked(5)
                    items(rows) { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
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
                }
            }
        }
    }
}
