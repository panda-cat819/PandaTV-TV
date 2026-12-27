package com.pandatv.android.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class VideoSource(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val apiURL: String,
    val backupURLs: List<String> = emptyList(),
    val detailURL: String? = null,
    val isAdult: Boolean = false,
    val isEnabled: Boolean = true,
    val subscriptionID: String? = null
) {
    val allCandidateURLs: List<String>
        get() = listOf(apiURL) + backupURLs

    val hostDisplay: String
        get() = try {
            java.net.URI(apiURL).host ?: apiURL
        } catch (_: Exception) {
            apiURL
        }
}

@Serializable
data class LiveSource(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val isEnabled: Boolean = true
)

@Serializable
data class LiveChannel(
    val name: String,
    val group: String,
    val logoURL: String? = null,
    val streamURL: String
) {
    val id: String get() = "${group}_${name}_${streamURL}"
}

@Serializable
data class Episode(
    val title: String,
    val url: String,
    val index: Int
) {
    val id: String get() = "${index}_${url}"
    val isHLS: Boolean
        get() = url.lowercase().let { it.contains(".m3u8") || it.contains("m3u8?") }
    val isDirectMedia: Boolean
        get() = url.lowercase().let { isHLS || it.contains(".mp4") || it.contains(".mov") || it.contains(".m4v") }
}

@Serializable
data class PlaySourceGroup(
    val name: String,
    val episodes: List<Episode>
) {
    val isDirectPlayable: Boolean
        get() = episodes.firstOrNull()?.isDirectMedia == true
}

@Serializable
data class VideoItem(
    val vodID: String,
    val sourceID: String,
    val sourceName: String,
    val title: String,
    val posterURL: String? = null,
    val remarks: String? = null,
    val year: String? = null,
    val area: String? = null,
    val category: String? = null,
    val actors: String? = null,
    val director: String? = null,
    val synopsis: String? = null,
    val hits: Int = 0,
    val score: Double = 0.0,
    val updatedTime: String? = null,
    val playGroups: List<PlaySourceGroup> = emptyList()
) {
    val id: String get() = "${sourceID}_${vodID}"
    val preferredPlayGroup: PlaySourceGroup?
        get() = playGroups.firstOrNull { it.isDirectPlayable } ?: playGroups.firstOrNull()

    val releaseYearInt: Int
        get() {
            val fromYear = year?.filter { it.isDigit() }?.take(4)?.toIntOrNull()
            if (fromYear != null && fromYear in 1900..2100) return fromYear
            val fromTime = updatedTime?.filter { it.isDigit() }?.take(4)?.toIntOrNull()
            if (fromTime != null && fromTime in 1900..2100) return fromTime
            return 0
        }
}

data class AggregatedVideo(
    val normalizedTitle: String,
    val primary: VideoItem,
    val variants: List<VideoItem>
) {
    val sourceCount: Int get() = variants.size
}

enum class ExploreCategory(val label: String) {
    LATEST("最新上架"),
    ANIME("動漫"),
    MOVIE("電影"),
    DRAMA("電視劇"),
    VARIETY("綜藝")
}

enum class ExploreSortOrder(val label: String) {
    LATEST("最近更新"),
    POPULAR("最熱門")
}

data class CMSCategory(
    val id: String,
    val parentID: String,
    val name: String
)

@Serializable
data class EpisodeProgress(
    val episodeIndex: Int,
    val episodeTitle: String,
    val positionSeconds: Double,
    val durationSeconds: Double,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val formattedPosition: String get() = formatTime(positionSeconds)
    val progressRatio: Float
        get() = if (durationSeconds > 1.0) (positionSeconds / durationSeconds).toFloat().coerceIn(0f, 1f) else 0f
}

@Serializable
data class ShowPlaybackRecord(
    val showTitle: String,
    val lastEpisodeIndex: Int,
    val lastEpisodeTitle: String,
    val lastGroupName: String,
    val lastPositionSeconds: Double,
    val lastDurationSeconds: Double,
    val episodePositions: Map<Int, EpisodeProgress> = emptyMap(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val formattedLastTimecode: String get() = formatTime(lastPositionSeconds)
}

@Serializable
data class WatchHistoryItem(
    val video: VideoItem,
    val groupName: String,
    val episodeIndex: Int,
    val episodeTitle: String,
    val positionSeconds: Double,
    val durationSeconds: Double,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val id: String get() = video.id
    val formattedPosition: String get() = formatTime(positionSeconds)
    val progressRatio: Float
        get() = if (durationSeconds > 1.0) (positionSeconds / durationSeconds).toFloat().coerceIn(0f, 1f) else 0f
}

@Serializable
data class SkipRule(
    val introSeconds: Double = 0.0,
    val outroSeconds: Double = 0.0,
    val isEnabled: Boolean = true
) {
    val hasActiveRule: Boolean get() = isEnabled && (introSeconds > 1.0 || outroSeconds > 1.0)
}

@Serializable
enum class DownloadState(val label: String) {
    QUEUED("排隊中"),
    DOWNLOADING("下載中"),
    PAUSED("已暫停"),
    COMPLETED("已下載"),
    FAILED("下載失敗")
}

@Serializable
data class DownloadItem(
    val id: String = UUID.randomUUID().toString(),
    val videoID: String,
    val videoTitle: String,
    val episodeTitle: String,
    val episodeIndex: Int,
    val sourceName: String,
    val posterURL: String? = null,
    val streamURL: String,
    val isHLS: Boolean,
    val state: DownloadState = DownloadState.QUEUED,
    val progress: Float = 0f,
    val fileSizeBytes: Long = 0L,
    val localPlayPath: String? = null,
    val errorMessage: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val displayTitle: String get() = "$videoTitle · $episodeTitle"
    val formattedSize: String get() = formatBytes(fileSizeBytes)
}

data class DownloadFolder(
    val normalizedTitle: String,
    val videoTitle: String,
    val posterURL: String?,
    val sourceName: String,
    val episodes: List<DownloadItem>
) {
    val totalSizeBytes: Long get() = episodes.sumOf { it.fileSizeBytes }
    val formattedSize: String get() = formatBytes(totalSizeBytes)
}

fun formatTime(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0) return "00:00"
    val total = seconds.toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format("%.2f GB", gb)
        mb >= 1.0 -> String.format("%.1f MB", mb)
        kb >= 1.0 -> String.format("%.0f KB", kb)
        else -> "$bytes B"
    }
}

fun normalizeURL(raw: String): String {
    var trimmed = raw.trim()
    while (trimmed.endsWith("/") || trimmed.endsWith("?") || trimmed.endsWith("#")) {
        trimmed = trimmed.dropLast(1)
    }
    return trimmed
}

fun canonicalURLKey(raw: String): String {
    var s = raw.trim().lowercase()
    val qIdx = s.indexOf('?')
    if (qIdx >= 0) s = s.substring(0, qIdx)
    s = s.removePrefix("https://").removePrefix("http://").replace("//", "/")
    while (s.endsWith("/")) s = s.dropLast(1)
    return s
}
