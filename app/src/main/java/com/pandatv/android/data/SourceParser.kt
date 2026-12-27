package com.pandatv.android.data

import com.pandatv.android.model.LiveChannel
import com.pandatv.android.model.LiveSource
import com.pandatv.android.model.VideoSource
import com.pandatv.android.model.normalizeURL
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

data class ParsedImportResult(
    val vodSources: List<VideoSource>,
    val liveSources: List<LiveSource>,
    val formatLabel: String
)

object SourceParser {
    private val relaxedJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseSourceJSON(raw: String): ParsedImportResult {
        val cleaned = sanitizeRelaxedJSON(raw)
        val elem = relaxedJson.parseToJsonElement(cleaned)
        val vod = mutableListOf<VideoSource>()
        val live = mutableListOf<LiveSource>()
        val seenVod = mutableSetOf<String>()
        val seenLive = mutableSetOf<String>()

        if (elem is JsonArray) {
            for (item in elem) {
                val obj = item as? JsonObject ?: continue
                val url = (obj["url"]?.str() ?: obj["baseUrl"]?.str())?.let(::validHttp) ?: continue
                if (obj["enabled"]?.bool() == false) continue
                if (seenVod.add(url)) {
                    val name = obj["name"]?.str()?.takeIf { it.isNotBlank() } ?: hostOf(url)
                    val isAdult = obj["isAdult"]?.bool() ?: false
                    vod.add(VideoSource(name = name, apiURL = url, isAdult = isAdult, isEnabled = !isAdult))
                }
            }
            return ParsedImportResult(vod, live, "LibreTV 陣列")
        }

        if (elem is JsonObject) {
            val sites = elem["sites"] as? JsonArray
            if (sites != null) {
                for (s in sites) {
                    val obj = s as? JsonObject ?: continue
                    if (obj["searchable"]?.int() == 0) continue
                    val api = obj["api"]?.str()?.let(::validHttp) ?: continue
                    val typeVal = obj["type"]?.int()
                    val isCMS = typeVal == 1 || ((typeVal == null || typeVal == 0) && api.contains("api.php/provide/vod", ignoreCase = true))
                    if (!isCMS) continue
                    if (seenVod.add(api)) {
                        val name = obj["name"]?.str()?.takeIf { it.isNotBlank() } ?: hostOf(api)
                        vod.add(VideoSource(name = name, apiURL = api))
                    }
                }
                return ParsedImportResult(vod, live, "TVBox 配置")
            }

            (elem["sources"] as? JsonArray)?.forEach { s ->
                val obj = s as? JsonObject ?: return@forEach
                val url = obj["url"]?.str()?.let(::validHttp) ?: return@forEach
                if (seenVod.add(url)) {
                    val name = obj["name"]?.str()?.takeIf { it.isNotBlank() } ?: hostOf(url)
                    val isAdult = obj["isAdult"]?.bool() ?: false
                    vod.add(VideoSource(name = name, apiURL = url, isAdult = isAdult, isEnabled = !isAdult))
                }
            }

            (elem["liveSources"] as? JsonArray)?.forEach { l ->
                val obj = l as? JsonObject ?: return@forEach
                val url = obj["url"]?.str()?.let(::validHttp) ?: return@forEach
                if (seenLive.add(url)) {
                    val name = obj["name"]?.str()?.takeIf { it.isNotBlank() } ?: hostOf(url)
                    live.add(LiveSource(name = name, url = url))
                }
            }

            return ParsedImportResult(vod, live, "LibreTV 源清單")
        }

        throw IllegalArgumentException("不支援的 JSON 格式")
    }

    fun parseLivePlaylist(content: String): List<LiveChannel> {
        val lines = content.lines()
        return if (content.contains("#EXTM3U") || content.contains("#EXTINF")) {
            parseM3U(lines)
        } else {
            parseTXT(lines)
        }
    }

    private fun parseM3U(lines: List<String>): List<LiveChannel> {
        val channels = mutableListOf<LiveChannel>()
        var pendingName = ""
        var pendingGroup = "未分類"
        var pendingLogo: String? = null
        val groupRegex = Regex("group-title=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        val logoRegex = Regex("tvg-logo=\"([^\"]*)\"", RegexOption.IGNORE_CASE)

        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF:")) {
                pendingGroup = groupRegex.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty().ifEmpty { "未分類" }
                pendingLogo = logoRegex.find(line)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
                val comma = line.lastIndexOf(',')
                pendingName = if (comma >= 0) line.substring(comma + 1).trim() else "未知頻道"
            } else if (!line.startsWith("#") && isHttp(line)) {
                channels.add(
                    LiveChannel(
                        name = pendingName.ifEmpty { "頻道 ${channels.size + 1}" },
                        group = pendingGroup,
                        logoURL = pendingLogo,
                        streamURL = line
                    )
                )
                pendingName = ""
                pendingLogo = null
            }
        }
        return channels
    }

    private fun parseTXT(lines: List<String>): List<LiveChannel> {
        val channels = mutableListOf<LiveChannel>()
        var currentGroup = "預設頻道"
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            if (line.contains(",#genre#")) {
                val g = line.replace(",#genre#", "").trim()
                if (g.isNotEmpty()) currentGroup = g
                continue
            }
            val comma = line.indexOf(',')
            if (comma <= 0) continue
            val name = line.substring(0, comma).trim()
            val urlsPart = line.substring(comma + 1).trim()
            val firstURL = urlsPart.split("#").map { it.trim() }.firstOrNull { isHttp(it) } ?: continue
            if (name.isNotEmpty()) {
                channels.add(LiveChannel(name = name, group = currentGroup, streamURL = firstURL))
            }
        }
        return channels
    }

    private fun sanitizeRelaxedJSON(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        var inStr = false
        var esc = false
        while (i < input.length) {
            val c = input[i]
            if (inStr) {
                when {
                    esc -> { sb.append(c); esc = false }
                    c == '\\' -> { sb.append(c); esc = true }
                    c == '"' -> { sb.append(c); inStr = false }
                    c == '\n' || c == '\r' -> sb.append(' ')
                    else -> sb.append(c)
                }
                i++
            } else {
                if (c == '"') {
                    inStr = true; sb.append(c); i++
                } else if (c == '/' && i + 1 < input.length && input[i + 1] == '/') {
                    i += 2
                    while (i < input.length && input[i] != '\n' && input[i] != '\r') i++
                } else if (c == '/' && i + 1 < input.length && input[i + 1] == '*') {
                    i += 2
                    while (i + 1 < input.length && !(input[i] == '*' && input[i + 1] == '/')) i++
                    i += 2
                } else {
                    sb.append(c); i++
                }
            }
        }
        return sb.toString().replace(Regex(",\\s*([}\\]])"), "$1")
    }

    private fun validHttp(raw: String): String? {
        val n = normalizeURL(raw)
        return if (isHttp(n)) n else null
    }

    private fun isHttp(s: String): Boolean =
        s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true)

    private fun hostOf(url: String): String = try {
        java.net.URI(url).host ?: "未命名片源"
    } catch (_: Exception) {
        "未命名片源"
    }

    private fun JsonElement.str(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.bool(): Boolean? = runCatching { jsonPrimitive.booleanOrNull }.getOrNull()
    private fun JsonElement.int(): Int? = runCatching { jsonPrimitive.intOrNull }.getOrNull()
}
