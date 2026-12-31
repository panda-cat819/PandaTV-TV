package com.pandatv.android.data

import android.content.Context
import com.pandatv.android.model.LiveChannel
import com.pandatv.android.model.ShowPlaybackRecord
import com.pandatv.android.model.SkipRule
import com.pandatv.android.model.VideoItem
import com.pandatv.android.model.WatchHistoryItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

@Serializable
data class CloudAuthSession(
    val uid: String,
    val email: String,
    val idToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long
)

class CloudSyncManager(
    private val context: Context,
    private val repository: AppRepository
) {
    private val projectId = "horizontal-symbol-04flp"
    private val databaseId = "pandatv-db"
    private val apiKey = "AIzaSyCd85Pc4faOWSDlVO7y-7BkU1UHNaZibmA"
    private val firestoreBaseUrl =
        "https://firestore.googleapis.com/v1/projects/$projectId/databases/$databaseId/documents"

    private val prefs = context.getSharedPreferences("pandatv_cloud_auth_v1", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _session = MutableStateFlow<CloudAuthSession?>(null)
    val session: StateFlow<CloudAuthSession?> = _session.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _lastSyncMillis = MutableStateFlow(0L)
    val lastSyncMillis: StateFlow<Long> = _lastSyncMillis.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    @Volatile
    private var isApplyingRemote = false
    private var historyPushJob: Job? = null
    private var favoritesPushJob: Job? = null
    private var skipRulesPushJob: Job? = null

    val isSignedIn: Boolean get() = _session.value != null

    init {
        loadSession()
        registerNetworkReconnectSync()
    }

    private fun registerNetworkReconnectSync() {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    if (isSignedIn && prefs.getBoolean("pending_history_sync", false)) {
                        scope.launch {
                            delay(1500)
                            syncAll(isInitialMerge = true)
                        }
                    }
                }
            })
        }
    }

    suspend fun signUp(email: String, password: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = email.trim().lowercase()
            require(trimmed.contains("@") && trimmed.contains(".")) { "請輸入有效的 Email 地址" }
            require(password.length >= 6) { "密碼長度至少需要 6 個字元" }
            val newSession = performAuthRequest(
                "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$apiKey",
                trimmed,
                password
            )
            saveSession(newSession)
            runCatching { upsertUserProfile(newSession) }
            syncAll(isInitialMerge = true)
            Unit
        }
    }

    suspend fun signIn(email: String, password: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = email.trim().lowercase()
            require(trimmed.isNotEmpty() && password.isNotEmpty()) { "請輸入 Email 與密碼" }
            val newSession = performAuthRequest(
                "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=$apiKey",
                trimmed,
                password
            )
            saveSession(newSession)
            runCatching { upsertUserProfile(newSession) }
            syncAll(isInitialMerge = true)
            Unit
        }
    }

    fun signOut() {
        historyPushJob?.cancel()
        favoritesPushJob?.cancel()
        skipRulesPushJob?.cancel()
        _session.value = null
        _lastError.value = null
        prefs.edit().remove("session_json").remove("pending_history_sync").apply()
    }

    fun scheduleHistoryPush() {
        if (!isSignedIn || isApplyingRemote) return
        prefs.edit().putBoolean("pending_history_sync", true).apply()
        historyPushJob?.cancel()
        historyPushJob = scope.launch {
            delay(2500)
            pushHistoryOnly()
        }
    }

    fun scheduleFavoritesPush() {
        if (!isSignedIn || isApplyingRemote) return
        favoritesPushJob?.cancel()
        favoritesPushJob = scope.launch {
            delay(800)
            pushFavoritesOnly()
        }
    }

    fun scheduleSkipRulesPush() {
        if (!isSignedIn || isApplyingRemote) return
        skipRulesPushJob?.cancel()
        skipRulesPushJob = scope.launch {
            delay(800)
            pushSkipRulesOnly()
        }
    }

    suspend fun syncAll(isInitialMerge: Boolean = true) = withContext(Dispatchers.IO) {
        if (!isSignedIn || _isSyncing.value) return@withContext
        _isSyncing.value = true
        _lastError.value = null
        try {
            val (uid, token) = ensureValidToken()
            val histFields = getDocument("users/$uid/sync/history", token)
            val favFields = getDocument("users/$uid/sync/favorites", token)
            val skipFields = getDocument("users/$uid/sync/skipRules", token)

            isApplyingRemote = true
            try {
                if (histFields != null) mergeRemoteHistory(histFields)
                if (favFields != null) mergeRemoteFavorites(favFields, unionWithLocal = isInitialMerge)
                if (skipFields != null) mergeRemoteSkipRules(skipFields)
            } finally {
                isApplyingRemote = false
            }

            pushHistory(uid, token)
            pushFavorites(uid, token)
            pushSkipRules(uid, token)

            val now = System.currentTimeMillis()
            _lastSyncMillis.value = now
            prefs.edit()
                .putLong("last_sync_ms", now)
                .putBoolean("pending_history_sync", false)
                .apply()
        } catch (e: Exception) {
            _lastError.value = e.message ?: "同步失敗"
        } finally {
            _isSyncing.value = false
        }
    }

    private suspend fun pushHistoryOnly() {
        if (!isSignedIn) return
        try {
            val (uid, token) = ensureValidToken()
            pushHistory(uid, token)
            val now = System.currentTimeMillis()
            _lastSyncMillis.value = now
            prefs.edit()
                .putLong("last_sync_ms", now)
                .putBoolean("pending_history_sync", false)
                .apply()
            _lastError.value = null
        } catch (e: Exception) {
            prefs.edit().putBoolean("pending_history_sync", true).apply()
            _lastError.value = e.message ?: "歷史同步失敗"
        }
    }

    private suspend fun pushFavoritesOnly() {
        if (!isSignedIn) return
        try {
            val (uid, token) = ensureValidToken()
            pushFavorites(uid, token)
            val now = System.currentTimeMillis()
            _lastSyncMillis.value = now
            prefs.edit().putLong("last_sync_ms", now).apply()
            _lastError.value = null
        } catch (e: Exception) {
            _lastError.value = e.message ?: "收藏同步失敗"
        }
    }

    private suspend fun pushSkipRulesOnly() {
        if (!isSignedIn) return
        try {
            val (uid, token) = ensureValidToken()
            pushSkipRules(uid, token)
            val now = System.currentTimeMillis()
            _lastSyncMillis.value = now
            prefs.edit().putLong("last_sync_ms", now).apply()
            _lastError.value = null
        } catch (e: Exception) {
            _lastError.value = e.message ?: "跳過規則同步失敗"
        }
    }

    private fun pushHistory(uid: String, token: String) {
        val compactItems = repository.historyItems.value.take(80).map { item ->
            item.copy(video = compactVideo(item.video))
        }
        var itemsJson = json.encodeToString(compactItems)
        if (itemsJson.toByteArray(Charsets.UTF_8).size > 280_000) {
            itemsJson = json.encodeToString(compactItems.take(40))
        }
        val recordsMap = repository.showRecords.value
        var recordsJson = json.encodeToString(recordsMap)
        if (recordsJson.toByteArray(Charsets.UTF_8).size > 280_000) {
            val trimmed = recordsMap.entries
                .sortedByDescending { it.value.updatedAtMillis }
                .take(60)
                .associate { it.key to it.value }
            recordsJson = json.encodeToString(trimmed)
        }
        val nowMs = System.currentTimeMillis()
        val fields = JSONObject().apply {
            put("uid", JSONObject().put("stringValue", uid))
            put("itemsJson", JSONObject().put("stringValue", itemsJson))
            put("recordsJson", JSONObject().put("stringValue", recordsJson))
            put("updatedAt", JSONObject().put("integerValue", nowMs.toString()))
        }
        patchDocument("users/$uid/sync/history", fields, token)
    }

    private fun pushFavorites(uid: String, token: String) {
        val compactVideos = repository.favoriteVideos.value.take(150).map { compactVideo(it) }
        val videosJson = json.encodeToString(compactVideos)
        val channelsJson = json.encodeToString(repository.favoriteChannels.value.take(150))
        val nowMs = System.currentTimeMillis()
        val fields = JSONObject().apply {
            put("uid", JSONObject().put("stringValue", uid))
            put("videosJson", JSONObject().put("stringValue", videosJson))
            put("channelsJson", JSONObject().put("stringValue", channelsJson))
            put("updatedAt", JSONObject().put("integerValue", nowMs.toString()))
        }
        patchDocument("users/$uid/sync/favorites", fields, token)
    }

    private fun pushSkipRules(uid: String, token: String) {
        val rulesJson = json.encodeToString(repository.skipRules.value)
        val nowMs = System.currentTimeMillis()
        val fields = JSONObject().apply {
            put("uid", JSONObject().put("stringValue", uid))
            put("globalAutoSkipEnabled", JSONObject().put("booleanValue", repository.autoSkipEnabled.value))
            put("rulesJson", JSONObject().put("stringValue", rulesJson))
            put("updatedAt", JSONObject().put("integerValue", nowMs.toString()))
        }
        patchDocument("users/$uid/sync/skipRules", fields, token)
    }

    private fun mergeRemoteHistory(fields: JSONObject) {
        val itemsStr = fields.optJSONObject("itemsJson")?.optString("stringValue")
        var mergedItems: List<WatchHistoryItem>? = null
        if (!itemsStr.isNullOrEmpty()) {
            runCatching {
                val remoteItems = json.decodeFromString<List<WatchHistoryItem>>(itemsStr)
                val byTitle = LinkedHashMap<String, WatchHistoryItem>()
                for (local in repository.historyItems.value) {
                    byTitle[local.video.title.trim().lowercase()] = local
                }
                for (r in remoteItems) {
                    val key = r.video.title.trim().lowercase()
                    val existing = byTitle[key]
                    if (existing == null || r.updatedAtMillis > existing.updatedAtMillis) {
                        byTitle[key] = r
                    }
                }
                mergedItems = byTitle.values.sortedByDescending { it.updatedAtMillis }.take(100)
            }
        }

        val recStr = fields.optJSONObject("recordsJson")?.optString("stringValue")
        var mergedRecords: Map<String, ShowPlaybackRecord>? = null
        if (!recStr.isNullOrEmpty()) {
            runCatching {
                val remoteRecs = json.decodeFromString<Map<String, ShowPlaybackRecord>>(recStr)
                val map = repository.showRecords.value.toMutableMap()
                for ((key, r) in remoteRecs) {
                    val local = map[key]
                    if (local == null) {
                        map[key] = r
                    } else {
                        val mergedEps = local.episodePositions.toMutableMap()
                        for ((epIdx, rEp) in r.episodePositions) {
                            val lEp = mergedEps[epIdx]
                            if (lEp == null || rEp.updatedAtMillis > lEp.updatedAtMillis) {
                                mergedEps[epIdx] = rEp
                            }
                        }
                        map[key] = if (r.updatedAtMillis > local.updatedAtMillis) {
                            r.copy(
                                lastGroupName = r.lastGroupName.ifEmpty { local.lastGroupName },
                                episodePositions = mergedEps
                            )
                        } else {
                            local.copy(episodePositions = mergedEps)
                        }
                    }
                }
                mergedRecords = map
            }
        }

        repository.applyCloudHistoryMerge(mergedItems, mergedRecords)
    }

    private fun mergeRemoteFavorites(fields: JSONObject, unionWithLocal: Boolean) {
        var videos = repository.favoriteVideos.value
        var channels = repository.favoriteChannels.value

        val vStr = fields.optJSONObject("videosJson")?.optString("stringValue")
        if (!vStr.isNullOrEmpty()) {
            runCatching {
                val remoteVideos = json.decodeFromString<List<VideoItem>>(vStr)
                videos = if (unionWithLocal) {
                    val seen = videos.map { it.title.trim().lowercase() }.toMutableSet()
                    videos + remoteVideos.filter { seen.add(it.title.trim().lowercase()) }
                } else {
                    remoteVideos
                }
            }
        }

        val cStr = fields.optJSONObject("channelsJson")?.optString("stringValue")
        if (!cStr.isNullOrEmpty()) {
            runCatching {
                val remoteChannels = json.decodeFromString<List<LiveChannel>>(cStr)
                channels = if (unionWithLocal) {
                    val seen = channels.map { it.streamURL }.toMutableSet()
                    channels + remoteChannels.filter { seen.add(it.streamURL) }
                } else {
                    remoteChannels
                }
            }
        }

        repository.applyCloudFavoritesMerge(videos, channels)
    }

    private fun mergeRemoteSkipRules(fields: JSONObject) {
        val globalEnabled = fields.optJSONObject("globalAutoSkipEnabled")?.optBoolean("booleanValue", repository.autoSkipEnabled.value)
            ?: repository.autoSkipEnabled.value
        val merged = repository.skipRules.value.toMutableMap()
        val rStr = fields.optJSONObject("rulesJson")?.optString("stringValue")
        if (!rStr.isNullOrEmpty()) {
            runCatching {
                val remoteRules = json.decodeFromString<Map<String, SkipRule>>(rStr)
                for ((k, v) in remoteRules) {
                    if (!merged.containsKey(k)) merged[k] = v
                }
            }
        }
        repository.applyCloudSkipMerge(globalEnabled, merged)
    }

    private fun performAuthRequest(endpoint: String, email: String, password: String): CloudAuthSession {
        val payload = JSONObject().apply {
            put("email", email)
            put("password", password)
            put("returnSecureToken", true)
        }
        val req = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            val obj = runCatching { JSONObject(bodyStr) }.getOrNull() ?: JSONObject()
            if (!resp.isSuccessful) {
                val errCode = obj.optJSONObject("error")?.optString("message") ?: "HTTP ${resp.code}"
                throw IllegalStateException(friendlyAuthError(errCode))
            }
            val idToken = obj.optString("idToken")
            val refreshToken = obj.optString("refreshToken")
            val uid = obj.optString("localId")
            require(idToken.isNotEmpty() && refreshToken.isNotEmpty() && uid.isNotEmpty()) { "登入回應格式異常" }
            val expiresIn = obj.optString("expiresIn", "3600").toLongOrNull() ?: 3600L
            return CloudAuthSession(
                uid = uid,
                email = obj.optString("email", email),
                idToken = idToken,
                refreshToken = refreshToken,
                expiresAtEpochSec = (System.currentTimeMillis() / 1000L) + expiresIn
            )
        }
    }

    private fun ensureValidToken(): Pair<String, String> {
        val current = _session.value ?: throw IllegalStateException("尚未登入帳號")
        val nowSec = System.currentTimeMillis() / 1000L
        if (current.expiresAtEpochSec - nowSec > 120L) {
            return current.uid to current.idToken
        }
        val payload = JSONObject().apply {
            put("grant_type", "refresh_token")
            put("refresh_token", current.refreshToken)
        }
        val req = Request.Builder()
            .url("https://securetoken.googleapis.com/v1/token?key=$apiKey")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            val obj = runCatching { JSONObject(bodyStr) }.getOrNull() ?: JSONObject()
            if (!resp.isSuccessful) {
                throw IllegalStateException("登入工作階段已過期，請重新登入")
            }
            val newToken = obj.optString("id_token")
            require(newToken.isNotEmpty()) { "無法更新登入權杖" }
            val newRefresh = obj.optString("refresh_token", current.refreshToken)
            val expiresIn = obj.optString("expires_in", "3600").toLongOrNull() ?: 3600L
            val updated = current.copy(
                idToken = newToken,
                refreshToken = newRefresh,
                expiresAtEpochSec = nowSec + expiresIn
            )
            saveSession(updated)
            return updated.uid to updated.idToken
        }
    }

    private fun upsertUserProfile(session: CloudAuthSession) {
        val fields = JSONObject().apply {
            put("uid", JSONObject().put("stringValue", session.uid))
            put("email", JSONObject().put("stringValue", session.email))
            put("updatedAt", JSONObject().put("integerValue", System.currentTimeMillis().toString()))
        }
        patchDocument("users/${session.uid}", fields, session.idToken)
    }

    private fun getDocument(path: String, token: String): JSONObject? {
        val req = Request.Builder()
            .url("$firestoreBaseUrl/$path")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw IllegalStateException("雲端讀取失敗 (HTTP ${resp.code})")
            val obj = JSONObject(resp.body?.string().orEmpty())
            return obj.optJSONObject("fields")
        }
    }

    private fun patchDocument(path: String, fields: JSONObject, token: String) {
        val body = JSONObject().put("fields", fields)
        val req = Request.Builder()
            .url("$firestoreBaseUrl/$path")
            .header("Authorization", "Bearer $token")
            .patch(body.toString().toRequestBody(jsonMediaType))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("雲端寫入失敗 (HTTP ${resp.code})")
        }
    }

    private fun compactVideo(video: VideoItem): VideoItem =
        video.copy(synopsis = video.synopsis?.take(200), playGroups = emptyList())

    private fun friendlyAuthError(code: String): String = when {
        code.contains("EMAIL_EXISTS") -> "此 Email 已被註冊，請直接登入"
        code.contains("INVALID_LOGIN_CREDENTIALS") ||
            code.contains("EMAIL_NOT_FOUND") ||
            code.contains("INVALID_PASSWORD") -> "Email 或密碼不正確"
        code.contains("WEAK_PASSWORD") -> "密碼長度至少需要 6 個字元"
        code.contains("INVALID_EMAIL") -> "Email 格式不正確"
        code.contains("TOO_MANY_ATTEMPTS") -> "嘗試次數過多，請稍後再試"
        else -> "操作失敗：$code"
    }

    private fun loadSession() {
        prefs.getString("session_json", null)?.let { str ->
            runCatching { _session.value = json.decodeFromString<CloudAuthSession>(str) }
        }
        _lastSyncMillis.value = prefs.getLong("last_sync_ms", 0L)
    }

    private fun saveSession(newSession: CloudAuthSession) {
        _session.value = newSession
        prefs.edit().putString("session_json", json.encodeToString(newSession)).apply()
    }
}
