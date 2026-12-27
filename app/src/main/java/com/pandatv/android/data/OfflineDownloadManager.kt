package com.pandatv.android.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.pandatv.android.model.DownloadFolder
import com.pandatv.android.model.DownloadItem
import com.pandatv.android.model.DownloadState
import com.pandatv.android.model.Episode
import com.pandatv.android.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class OfflineDownloadManager(
    private val context: Context,
    private val repository: AppRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("pandatv_downloads_v1", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val rootDir = File(context.filesDir, "downloads").apply { mkdirs() }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val userAgent =
        "Mozilla/5.0 (Linux; Android 11; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val _isOnWiFi = MutableStateFlow(checkIsOnWiFi())
    val isOnWiFi: StateFlow<Boolean> = _isOnWiFi.asStateFlow()

    private val activeJobs = ConcurrentHashMap<String, Job>()

    init {
        load()
        reconcileInterrupted()
        registerNetworkCallback()
    }

    fun canDownloadNow(): Boolean = !repository.wifiOnlyDownloads.value || _isOnWiFi.value

    fun itemForUrl(streamUrl: String): DownloadItem? =
        _items.value.firstOrNull { it.streamURL == streamUrl }

    fun completedForUrl(streamUrl: String): DownloadItem? =
        _items.value.firstOrNull {
            it.streamURL == streamUrl &&
                it.state == DownloadState.COMPLETED &&
                it.localPlayPath != null &&
                File(it.localPlayPath).exists()
        }

    fun completedFolders(): List<DownloadFolder> {
        val completed = _items.value.filter {
            it.state == DownloadState.COMPLETED && it.localPlayPath != null && File(it.localPlayPath).exists()
        }
        val grouped = LinkedHashMap<String, MutableList<DownloadItem>>()
        for (item in completed) {
            val key = item.videoTitle.trim().lowercase()
            grouped.getOrPut(key) { mutableListOf() }.add(item)
        }
        return grouped.map { (key, list) ->
            val sorted = list.sortedWith(compareBy<DownloadItem> { it.episodeIndex }.thenBy { it.episodeTitle })
            val first = sorted.first()
            DownloadFolder(
                normalizedTitle = key,
                videoTitle = first.videoTitle,
                posterURL = sorted.firstNotNullOfOrNull { it.posterURL },
                sourceName = first.sourceName,
                episodes = sorted
            )
        }
    }

    fun totalStorageBytes(): Long = _items.value.sumOf { it.fileSizeBytes }

    fun enqueue(video: VideoItem, episode: Episode): Boolean {
        if (!canDownloadNow()) return false
        val existing = itemForUrl(episode.url)
        if (existing != null) {
            if (existing.state == DownloadState.FAILED || existing.state == DownloadState.PAUSED) {
                retry(existing)
            }
            return true
        }
        val item = DownloadItem(
            videoID = video.id,
            videoTitle = video.title,
            episodeTitle = episode.title,
            episodeIndex = episode.index,
            sourceName = video.sourceName,
            posterURL = video.posterURL,
            streamURL = episode.url,
            isHLS = episode.isHLS,
            state = DownloadState.QUEUED
        )
        _items.value = listOf(item) + _items.value
        save()
        startDownload(item)
        return true
    }

    fun enqueueBatch(video: VideoItem, episodes: List<Episode>): Boolean {
        if (!canDownloadNow()) return false
        episodes.forEach { enqueue(video, it) }
        return true
    }

    fun pause(item: DownloadItem) {
        activeJobs.remove(item.id)?.cancel()
        updateItem(item.id) { it.copy(state = DownloadState.PAUSED) }
    }

    fun retry(item: DownloadItem): Boolean {
        if (!canDownloadNow()) return false
        activeJobs.remove(item.id)?.cancel()
        updateItem(item.id) { it.copy(state = DownloadState.QUEUED, progress = 0f, errorMessage = null) }
        val refreshed = _items.value.firstOrNull { it.id == item.id } ?: return false
        startDownload(refreshed)
        return true
    }

    fun delete(item: DownloadItem) {
        activeJobs.remove(item.id)?.cancel()
        File(rootDir, item.id).deleteRecursively()
        _items.value = _items.value.filterNot { it.id == item.id }
        save()
    }

    fun deleteFolder(folder: DownloadFolder) {
        folder.episodes.forEach { delete(it) }
    }

    fun deleteAllCompleted() {
        _items.value.filter { it.state == DownloadState.COMPLETED }.forEach { delete(it) }
    }

    private fun startDownload(item: DownloadItem) {
        val job = scope.launch {
            updateItem(item.id) { it.copy(state = DownloadState.DOWNLOADING, errorMessage = null) }
            val itemDir = File(rootDir, item.id).apply { mkdirs() }
            try {
                if (item.isHLS) {
                    val localM3u8 = downloadHLS(item.id, item.streamURL, itemDir)
                    val totalBytes = folderSize(itemDir)
                    updateItem(item.id) {
                        it.copy(
                            state = DownloadState.COMPLETED,
                            progress = 1f,
                            fileSizeBytes = totalBytes,
                            localPlayPath = localM3u8.absolutePath,
                            errorMessage = null
                        )
                    }
                } else {
                    val localFile = downloadDirectFile(item.id, item.streamURL, itemDir)
                    updateItem(item.id) {
                        it.copy(
                            state = DownloadState.COMPLETED,
                            progress = 1f,
                            fileSizeBytes = localFile.length(),
                            localPlayPath = localFile.absolutePath,
                            errorMessage = null
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                updateItem(item.id) {
                    it.copy(
                        state = DownloadState.FAILED,
                        errorMessage = t.message ?: "下載失敗"
                    )
                }
            } finally {
                activeJobs.remove(item.id)
            }
        }
        activeJobs[item.id] = job
    }

    private suspend fun downloadHLS(itemId: String, rawM3u8Url: String, outDir: File): File {
        var mediaUrl = rawM3u8Url
        var m3u8Text = fetchText(mediaUrl)

        // If master playlist, pick highest-bandwidth or first variant playlist
        if (m3u8Text.contains("#EXT-X-STREAM-INF")) {
            val lines = m3u8Text.lines()
            val variantRel = lines.firstOrNull { l ->
                val t = l.trim()
                t.isNotEmpty() && !t.startsWith("#")
            }?.trim()
            if (!variantRel.isNullOrEmpty()) {
                mediaUrl = resolveRelativeUrl(mediaUrl, variantRel)
                m3u8Text = fetchText(mediaUrl)
            }
        }

        val lines = m3u8Text.lines()
        val keyRegex = Regex("""URI="([^"]+)"""")

        // Collect all segment URLs & optional encryption keys
        data class SegTask(val lineIndex: Int, val remoteUrl: String, val fileName: String)
        val segTasks = mutableListOf<SegTask>()
        val rewrittenLines = lines.toMutableList()
        var segCounter = 0
        var keyCounter = 0

        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("#EXT-X-KEY")) {
                val match = keyRegex.find(trimmed)
                if (match != null) {
                    val keyRemote = resolveRelativeUrl(mediaUrl, match.groupValues[1])
                    val keyFileName = "key_${keyCounter++}.key"
                    val keyFile = File(outDir, keyFileName)
                    if (!keyFile.exists()) {
                        keyFile.writeBytes(fetchBytes(keyRemote))
                    }
                    rewrittenLines[i] = trimmed.replace(match.value, """URI="$keyFileName"""")
                }
            } else if (!trimmed.startsWith("#")) {
                val segRemote = resolveRelativeUrl(mediaUrl, trimmed)
                val segFileName = String.format("seg_%05d.ts", segCounter++)
                segTasks.add(SegTask(i, segRemote, segFileName))
                rewrittenLines[i] = segFileName
            }
        }

        if (segTasks.isEmpty()) {
            throw IllegalStateException("M3U8 清單內找不到可下載的影片分片")
        }

        val total = segTasks.size
        val done = AtomicInteger(0)
        val bytesDownloaded = AtomicLong(0L)
        val semaphore = Semaphore(4)

        coroutineScope {
            segTasks.map { task ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        if (!canDownloadNow()) {
                            throw CancellationException("Wi-Fi only")
                        }
                        val targetFile = File(outDir, task.fileName)
                        if (!targetFile.exists() || targetFile.length() == 0L) {
                            val data = fetchBytes(task.remoteUrl)
                            targetFile.writeBytes(data)
                            bytesDownloaded.addAndGet(data.size.toLong())
                        } else {
                            bytesDownloaded.addAndGet(targetFile.length())
                        }
                        val finished = done.incrementAndGet()
                        if (finished % 3 == 0 || finished == total) {
                            updateItem(itemId) {
                                it.copy(
                                    progress = (finished.toFloat() / total.toFloat()).coerceIn(0f, 0.99f),
                                    fileSizeBytes = bytesDownloaded.get()
                                )
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        val indexFile = File(outDir, "index.m3u8")
        indexFile.writeText(rewrittenLines.joinToString("\n"))
        return indexFile
    }

    private fun downloadDirectFile(itemId: String, url: String, outDir: File): File {
        val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
        val outFile = File(outDir, "video.mp4")
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body ?: throw IllegalStateException("空白回應")
            val expected = body.contentLength()
            var written = 0L
            var lastUpdate = 0L
            body.byteStream().use { input ->
                outFile.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        output.write(buf, 0, read)
                        written += read
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate > 400) {
                            lastUpdate = now
                            val ratio = if (expected > 0) (written.toFloat() / expected.toFloat()).coerceIn(0f, 0.99f) else 0f
                            updateItem(itemId) { it.copy(progress = ratio, fileSizeBytes = written) }
                        }
                    }
                }
            }
        }
        return outFile
    }

    private fun fetchText(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body?.string() ?: ""
        }
    }

    private fun fetchBytes(url: String): ByteArray {
        val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun resolveRelativeUrl(baseUrl: String, relative: String): String {
        if (relative.startsWith("http://", true) || relative.startsWith("https://", true)) {
            return relative
        }
        return try {
            URI(baseUrl).resolve(relative).toString()
        } catch (_: Exception) {
            relative
        }
    }

    private fun folderSize(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun checkIsOnWiFi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun registerNetworkCallback() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    _isOnWiFi.value = wifi
                    if (!wifi && repository.wifiOnlyDownloads.value) {
                        _items.value.filter { it.state == DownloadState.DOWNLOADING }.forEach { pause(it) }
                    }
                }
            })
        }
    }

    private fun updateItem(id: String, transform: (DownloadItem) -> DownloadItem) {
        _items.value = _items.value.map { if (it.id == id) transform(it) else it }
        save()
    }

    private fun reconcileInterrupted() {
        val changed = _items.value.any { it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED }
        if (changed) {
            _items.value = _items.value.map {
                if (it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED) {
                    it.copy(state = DownloadState.PAUSED)
                } else it
            }
            save()
        }
    }

    private fun load() {
        prefs.getString("items", null)?.let {
            runCatching { _items.value = json.decodeFromString(it) }
        }
    }

    private fun save() {
        prefs.edit().putString("items", json.encodeToString(_items.value)).apply()
    }
}
