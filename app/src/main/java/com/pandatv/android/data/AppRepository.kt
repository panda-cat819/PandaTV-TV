package com.pandatv.android.data

import android.content.Context
import com.pandatv.android.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class AppRepository(context: Context) {
    private val prefs = context.getSharedPreferences("pandatv_prefs_v1", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _sources = MutableStateFlow<List<VideoSource>>(emptyList())
    val sources: StateFlow<List<VideoSource>> = _sources.asStateFlow()

    private val _liveSources = MutableStateFlow<List<LiveSource>>(emptyList())
    val liveSources: StateFlow<List<LiveSource>> = _liveSources.asStateFlow()

    private val _favoriteVideos = MutableStateFlow<List<VideoItem>>(emptyList())
    val favoriteVideos: StateFlow<List<VideoItem>> = _favoriteVideos.asStateFlow()

    private val _favoriteChannels = MutableStateFlow<List<LiveChannel>>(emptyList())
    val favoriteChannels: StateFlow<List<LiveChannel>> = _favoriteChannels.asStateFlow()

    private val _historyItems = MutableStateFlow<List<WatchHistoryItem>>(emptyList())
    val historyItems: StateFlow<List<WatchHistoryItem>> = _historyItems.asStateFlow()

    private val _showRecords = MutableStateFlow<Map<String, ShowPlaybackRecord>>(emptyMap())
    val showRecords: StateFlow<Map<String, ShowPlaybackRecord>> = _showRecords.asStateFlow()

    private val _skipRules = MutableStateFlow<Map<String, SkipRule>>(emptyMap())
    val skipRules: StateFlow<Map<String, SkipRule>> = _skipRules.asStateFlow()

    private val _recentSearches = MutableStateFlow<List<String>>(emptyList())
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private val _filterAdult = MutableStateFlow(prefs.getBoolean("filter_adult", true))
    val filterAdult: StateFlow<Boolean> = _filterAdult.asStateFlow()

    private val _autoSkipEnabled = MutableStateFlow(prefs.getBoolean("auto_skip", true))
    val autoSkipEnabled: StateFlow<Boolean> = _autoSkipEnabled.asStateFlow()

    private val _wifiOnlyDownloads = MutableStateFlow(prefs.getBoolean("wifi_only", false))
    val wifiOnlyDownloads: StateFlow<Boolean> = _wifiOnlyDownloads.asStateFlow()

    private val _proxyPrefixURL = MutableStateFlow(prefs.getString("proxy_prefix", "") ?: "")
    val proxyPrefixURL: StateFlow<String> = _proxyPrefixURL.asStateFlow()

    private val _latencyMap = MutableStateFlow<Map<String, Int>>(emptyMap())
    val latencyMap: StateFlow<Map<String, Int>> = _latencyMap.asStateFlow()

    val cmsClient = AppleCMSClient { _proxyPrefixURL.value }
    val cloudSync = CloudSyncManager(context, this)

    private val _isSyncingDailyPreset = MutableStateFlow(false)
    val isSyncingDailyPreset: StateFlow<Boolean> = _isSyncingDailyPreset.asStateFlow()

    private val _lastDailyPresetSyncMs = MutableStateFlow(prefs.getLong("last_daily_preset_sync_ms", 0L))
    val lastDailyPresetSyncMs: StateFlow<Long> = _lastDailyPresetSyncMs.asStateFlow()

    private val dailyPresetSubId = "pandatv_daily_preset_erxuw196"
    private val dailyPresetFeedUrls = listOf(
        "https://raw.githubusercontent.com/erxuw196/libretv-sources/main/libretv-sources.json",
        "https://cdn.jsdelivr.net/gh/erxuw196/libretv-sources@main/libretv-sources.json"
    )

    init {
        loadAll()
        if (!prefs.getBoolean("seeded_v1_5", false)) {
            restoreDefaultSources()
            prefs.edit().putBoolean("seeded_v1_5", true).apply()
        }
        val removedKeys = PresetSources.removedAdultURLs.map(::canonicalURLKey).toSet()
        val cleaned = _sources.value.filterNot { canonicalURLKey(it.apiURL) in removedKeys }
        if (cleaned.size != _sources.value.size) {
            _sources.value = cleaned
            saveSources()
        }
    }

    suspend fun syncDailyPresetSources(force: Boolean = false): Pair<Int, Int>? {
        if (_isSyncingDailyPreset.value) return null
        val now = System.currentTimeMillis()
        if (!force && _lastDailyPresetSyncMs.value > 0L && (now - _lastDailyPresetSyncMs.value) < 86_400_000L && _sources.value.isNotEmpty()) {
            return null
        }
        _isSyncingDailyPreset.value = true
        try {
            var rawText: String? = null
            for (url in dailyPresetFeedUrls) {
                val fetched = runCatching { cmsClient.fetchRawText(url) }.getOrNull()
                if (!fetched.isNullOrBlank()) {
                    rawText = fetched
                    break
                }
            }
            val body = rawText ?: return null
            val parsed = runCatching { SourceParser.parseSourceJSON(body) }.getOrNull() ?: return null
            val removedKeys = PresetSources.removedAdultURLs.map(::canonicalURLKey).toSet()

            val seenVod = mutableSetOf<String>()
            val cleanVod = parsed.vodSources.mapNotNull { src ->
                val key = canonicalURLKey(src.apiURL)
                if (src.isAdult || key in removedKeys) return@mapNotNull null
                if (!seenVod.add(key)) return@mapNotNull null
                src.copy(subscriptionID = dailyPresetSubId, isEnabled = true)
            }
            if (cleanVod.isEmpty()) return null

            val seenLive = mutableSetOf<String>()
            val cleanLive = parsed.liveSources.filter { seenLive.add(canonicalURLKey(it.url)) }

            val legacyVodKeys = PresetSources.defaultVODSources.flatMap { it.allCandidateURLs.map(::canonicalURLKey) }.toSet()
            val customVod = _sources.value.filter { src ->
                val key = canonicalURLKey(src.apiURL)
                src.subscriptionID != dailyPresetSubId && key !in legacyVodKeys && key !in seenVod
            }
            _sources.value = cleanVod + customVod

            if (cleanLive.isNotEmpty()) {
                val legacyLiveKeys = PresetSources.defaultLiveSources.map { canonicalURLKey(it.url) }.toSet()
                val customLive = _liveSources.value.filter { live ->
                    val key = canonicalURLKey(live.url)
                    key !in legacyLiveKeys && key !in seenLive
                }
                _liveSources.value = cleanLive + customLive
            }

            _lastDailyPresetSyncMs.value = now
            prefs.edit().putLong("last_daily_preset_sync_ms", now).apply()
            saveSources()
            return cleanVod.size to cleanLive.size
        } finally {
            _isSyncingDailyPreset.value = false
        }
    }

    fun activeSources(): List<VideoSource> =
        _sources.value.filter { it.isEnabled && (!_filterAdult.value || !it.isAdult) }

    fun activeLiveSources(): List<LiveSource> =
        _liveSources.value.filter { it.isEnabled }

    fun restoreDefaultSources() {
        val presetVodKeys = PresetSources.defaultVODSources.flatMap { it.allCandidateURLs.map(::canonicalURLKey) }.toSet()
        val customVod = _sources.value.filter { canonicalURLKey(it.apiURL) !in presetVodKeys }
        _sources.value = PresetSources.defaultVODSources + customVod

        val presetLiveKeys = PresetSources.defaultLiveSources.map { canonicalURLKey(it.url) }.toSet()
        val customLive = _liveSources.value.filter { canonicalURLKey(it.url) !in presetLiveKeys }
        _liveSources.value = PresetSources.defaultLiveSources + customLive
        saveSources()
    }

    fun toggleSource(id: String) {
        _sources.value = _sources.value.map { if (it.id == id) it.copy(isEnabled = !it.isEnabled) else it }
        saveSources()
    }

    fun deleteSource(id: String) {
        _sources.value = _sources.value.filterNot { it.id == id }
        saveSources()
    }

    fun addSource(name: String, apiURL: String, isAdult: Boolean = false) {
        val norm = normalizeURL(apiURL)
        val key = canonicalURLKey(norm)
        val existing = _sources.value.indexOfFirst { canonicalURLKey(it.apiURL) == key }
        val newSrc = VideoSource(name = name.ifBlank { norm }, apiURL = norm, isAdult = isAdult, isEnabled = !isAdult)
        _sources.value = if (existing >= 0) {
            _sources.value.toMutableList().apply { this[existing] = newSrc }
        } else {
            listOf(newSrc) + _sources.value
        }
        saveSources()
    }

    fun importJSON(raw: String): ParsedImportResult {
        val parsed = SourceParser.parseSourceJSON(raw)
        val existingVod = _sources.value.flatMap { it.allCandidateURLs.map(::canonicalURLKey) }.toMutableSet()
        val addedVod = parsed.vodSources.filter { existingVod.add(canonicalURLKey(it.apiURL)) }
        if (addedVod.isNotEmpty()) _sources.value = _sources.value + addedVod

        val existingLive = _liveSources.value.map { canonicalURLKey(it.url) }.toMutableSet()
        val addedLive = parsed.liveSources.filter { existingLive.add(canonicalURLKey(it.url)) }
        if (addedLive.isNotEmpty()) _liveSources.value = _liveSources.value + addedLive

        saveSources()
        return parsed
    }

    fun exportJSON(): String {
        val root = buildJsonObject {
            put("name", "PandaTV Android 匯出清單")
            put("version", 2)
            put("sources", buildJsonArray {
                _sources.value.forEach { s ->
                    add(buildJsonObject {
                        put("name", s.name)
                        put("url", s.apiURL)
                        put("isAdult", s.isAdult)
                    })
                }
            })
            put("liveSources", buildJsonArray {
                _liveSources.value.forEach { l ->
                    add(buildJsonObject {
                        put("name", l.name)
                        put("url", l.url)
                    })
                }
            })
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), root)
    }

    fun toggleLiveSource(id: String) {
        _liveSources.value = _liveSources.value.map { if (it.id == id) it.copy(isEnabled = !it.isEnabled) else it }
        saveSources()
    }

    fun deleteLiveSource(id: String) {
        _liveSources.value = _liveSources.value.filterNot { it.id == id }
        saveSources()
    }

    fun setLatency(sourceId: String, ms: Int) {
        _latencyMap.value = _latencyMap.value + (sourceId to ms)
    }

    fun disableTimedOutSources(): Int {
        var count = 0
        _sources.value = _sources.value.map { src ->
            val ms = _latencyMap.value[src.id]
            if (ms != null && ms < 0 && src.isEnabled) {
                count++
                src.copy(isEnabled = false)
            } else src
        }
        if (count > 0) saveSources()
        return count
    }

    fun sortSourcesByLatency() {
        val map = _latencyMap.value
        _sources.value = _sources.value.sortedWith(
            compareBy<VideoSource> {
                val ms = map[it.id]
                when {
                    ms == null -> Int.MAX_VALUE
                    ms < 0 -> Int.MAX_VALUE - 1
                    else -> ms
                }
            }.thenByDescending { it.isEnabled }
        )
        saveSources()
    }

    // Settings toggles
    fun setFilterAdult(v: Boolean) { _filterAdult.value = v; prefs.edit().putBoolean("filter_adult", v).apply() }
    fun setAutoSkip(v: Boolean) { _autoSkipEnabled.value = v; prefs.edit().putBoolean("auto_skip", v).apply(); cloudSync.scheduleSkipRulesPush() }
    fun setWifiOnly(v: Boolean) { _wifiOnlyDownloads.value = v; prefs.edit().putBoolean("wifi_only", v).apply() }
    fun setProxyPrefix(v: String) { _proxyPrefixURL.value = v; prefs.edit().putString("proxy_prefix", v).apply() }

    // Favorites
    private fun normKey(title: String) = title.trim().lowercase()

    fun isFavoriteVideo(video: VideoItem): Boolean {
        val key = normKey(video.title)
        return _favoriteVideos.value.any { normKey(it.title) == key || it.id == video.id }
    }

    fun toggleFavoriteVideo(video: VideoItem) {
        val key = normKey(video.title)
        val list = _favoriteVideos.value.toMutableList()
        val idx = list.indexOfFirst { normKey(it.title) == key || it.id == video.id }
        if (idx >= 0) list.removeAt(idx) else list.add(0, video)
        _favoriteVideos.value = list
        prefs.edit().putString("fav_videos", json.encodeToString(list)).apply()
        cloudSync.scheduleFavoritesPush()
    }

    fun isFavoriteChannel(ch: LiveChannel): Boolean =
        _favoriteChannels.value.any { it.streamURL == ch.streamURL }

    fun toggleFavoriteChannel(ch: LiveChannel) {
        val list = _favoriteChannels.value.toMutableList()
        val idx = list.indexOfFirst { it.streamURL == ch.streamURL }
        if (idx >= 0) list.removeAt(idx) else list.add(0, ch)
        _favoriteChannels.value = list
        prefs.edit().putString("fav_channels", json.encodeToString(list)).apply()
        cloudSync.scheduleFavoritesPush()
    }

    // History & per-episode timecodes
    fun recordOnlineProgress(
        video: VideoItem,
        groupName: String,
        episodeIndex: Int,
        episodeTitle: String,
        positionSeconds: Double,
        durationSeconds: Double
    ) {
        if (!positionSeconds.isFinite() || positionSeconds < 1.0) return
        val entry = WatchHistoryItem(video, groupName, episodeIndex, episodeTitle, positionSeconds, durationSeconds.coerceAtLeast(0.0))
        val key = normKey(video.title)
        val updated = (listOf(entry) + _historyItems.value.filterNot { it.id == entry.id || normKey(it.video.title) == key }).take(100)
        _historyItems.value = updated
        prefs.edit().putString("history_items", json.encodeToString(updated)).apply()

        recordShowProgress(video.title, groupName, episodeIndex, episodeTitle, positionSeconds, durationSeconds)
    }

    fun recordShowProgress(
        showTitle: String,
        groupName: String,
        episodeIndex: Int,
        episodeTitle: String,
        positionSeconds: Double,
        durationSeconds: Double
    ) {
        val key = normKey(showTitle)
        if (key.isEmpty() || !positionSeconds.isFinite() || positionSeconds < 1.0) return
        val safeDur = if (durationSeconds.isFinite() && durationSeconds > 0) durationSeconds else 0.0
        val epProg = EpisodeProgress(episodeIndex, episodeTitle, positionSeconds, safeDur)
        val currentMap = _showRecords.value.toMutableMap()
        val prev = currentMap[key]
        val updatedEpMap = (prev?.episodePositions ?: emptyMap()) + (episodeIndex to epProg)
        currentMap[key] = ShowPlaybackRecord(
            showTitle = showTitle,
            lastEpisodeIndex = episodeIndex,
            lastEpisodeTitle = episodeTitle,
            lastGroupName = groupName.ifEmpty { prev?.lastGroupName.orEmpty() },
            lastPositionSeconds = positionSeconds,
            lastDurationSeconds = safeDur,
            episodePositions = updatedEpMap
        )
        _showRecords.value = currentMap
        prefs.edit().putString("show_records", json.encodeToString(currentMap)).apply()
        cloudSync.scheduleHistoryPush()
    }

    fun showRecord(showTitle: String): ShowPlaybackRecord? = _showRecords.value[normKey(showTitle)]

    fun episodeProgress(showTitle: String, episodeIndex: Int): EpisodeProgress? =
        _showRecords.value[normKey(showTitle)]?.episodePositions?.get(episodeIndex)

    fun savedPosition(showTitle: String, episodeIndex: Int): Double {
        val prog = episodeProgress(showTitle, episodeIndex) ?: return 0.0
        if (prog.durationSeconds > 60 && prog.positionSeconds >= prog.durationSeconds - 10) return 0.0
        return prog.positionSeconds
    }

    fun recordOfflineProgress(
        item: DownloadItem,
        positionSeconds: Double,
        durationSeconds: Double
    ) {
        if (!positionSeconds.isFinite() || positionSeconds < 1.0) return
        val key = normKey(item.videoTitle)
        val existingVideo = _historyItems.value.firstOrNull { normKey(it.video.title) == key }?.video
            ?: _favoriteVideos.value.firstOrNull { normKey(it.title) == key }
            ?: VideoItem(
                vodID = item.videoID,
                sourceID = "offline",
                sourceName = item.sourceName.ifBlank { "離線片庫" },
                title = item.videoTitle,
                posterURL = item.posterURL,
                playGroups = listOf(
                    PlaySourceGroup(
                        name = "離線下載",
                        episodes = listOf(Episode(title = item.episodeTitle, url = item.streamURL, index = item.episodeIndex))
                    )
                )
            )
        val existingGroup = _historyItems.value.firstOrNull { normKey(it.video.title) == key }?.groupName
            ?: existingVideo.preferredPlayGroup?.name
            ?: "離線下載"
        recordOnlineProgress(
            video = existingVideo,
            groupName = existingGroup,
            episodeIndex = item.episodeIndex,
            episodeTitle = item.episodeTitle,
            positionSeconds = positionSeconds,
            durationSeconds = durationSeconds
        )
    }

    fun removeHistoryItem(item: WatchHistoryItem) {
        val key = normKey(item.video.title)
        val updatedItems = _historyItems.value.filterNot { it.id == item.id || normKey(it.video.title) == key }
        val updatedRecords = _showRecords.value.toMutableMap().apply { remove(key) }
        _historyItems.value = updatedItems
        _showRecords.value = updatedRecords
        prefs.edit()
            .putString("history_items", json.encodeToString(updatedItems))
            .putString("show_records", json.encodeToString(updatedRecords))
            .apply()
        cloudSync.scheduleHistoryPush()
    }

    fun clearHistory() {
        _historyItems.value = emptyList()
        _showRecords.value = emptyMap()
        prefs.edit().remove("history_items").remove("show_records").apply()
        cloudSync.scheduleHistoryPush()
    }

    // Skip rules
    fun skipRule(showTitle: String): SkipRule = _skipRules.value[normKey(showTitle)] ?: SkipRule()

    fun setSkipRule(showTitle: String, rule: SkipRule) {
        val key = normKey(showTitle)
        if (key.isEmpty()) return
        val map = _skipRules.value.toMutableMap()
        if (rule.introSeconds <= 0 && rule.outroSeconds <= 0) map.remove(key) else map[key] = rule
        _skipRules.value = map
        prefs.edit().putString("skip_rules", json.encodeToString(map)).apply()
        cloudSync.scheduleSkipRulesPush()
    }

    // Cloud merge hooks (never re-trigger push)
    fun applyCloudHistoryMerge(items: List<WatchHistoryItem>?, records: Map<String, ShowPlaybackRecord>?) {
        val editor = prefs.edit()
        if (items != null) {
            _historyItems.value = items
            editor.putString("history_items", json.encodeToString(items))
        }
        if (records != null) {
            _showRecords.value = records
            editor.putString("show_records", json.encodeToString(records))
        }
        editor.apply()
    }

    fun applyCloudFavoritesMerge(videos: List<VideoItem>, channels: List<LiveChannel>) {
        _favoriteVideos.value = videos
        _favoriteChannels.value = channels
        prefs.edit()
            .putString("fav_videos", json.encodeToString(videos))
            .putString("fav_channels", json.encodeToString(channels))
            .apply()
    }

    fun applyCloudSkipMerge(globalAutoSkip: Boolean, rules: Map<String, SkipRule>) {
        _autoSkipEnabled.value = globalAutoSkip
        _skipRules.value = rules
        prefs.edit()
            .putBoolean("auto_skip", globalAutoSkip)
            .putString("skip_rules", json.encodeToString(rules))
            .apply()
    }

    fun addRecentSearch(term: String) {
        val t = term.trim()
        if (t.isEmpty()) return
        val list = (listOf(t) + _recentSearches.value.filterNot { it == t }).take(12)
        _recentSearches.value = list
        prefs.edit().putString("recent_searches", json.encodeToString(list)).apply()
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        prefs.edit().remove("recent_searches").apply()
    }

    private fun saveSources() {
        prefs.edit()
            .putString("vod_sources", json.encodeToString(_sources.value))
            .putString("live_sources", json.encodeToString(_liveSources.value))
            .apply()
    }

    private fun loadAll() {
        prefs.getString("vod_sources", null)?.let {
            runCatching { _sources.value = json.decodeFromString(it) }
        }
        prefs.getString("live_sources", null)?.let {
            runCatching { _liveSources.value = json.decodeFromString(it) }
        }
        prefs.getString("fav_videos", null)?.let {
            runCatching { _favoriteVideos.value = json.decodeFromString(it) }
        }
        prefs.getString("fav_channels", null)?.let {
            runCatching { _favoriteChannels.value = json.decodeFromString(it) }
        }
        prefs.getString("history_items", null)?.let {
            runCatching { _historyItems.value = json.decodeFromString(it) }
        }
        prefs.getString("show_records", null)?.let {
            runCatching { _showRecords.value = json.decodeFromString(it) }
        }
        prefs.getString("skip_rules", null)?.let {
            runCatching { _skipRules.value = json.decodeFromString(it) }
        }
        prefs.getString("recent_searches", null)?.let {
            runCatching { _recentSearches.value = json.decodeFromString(it) }
        }
    }
}
