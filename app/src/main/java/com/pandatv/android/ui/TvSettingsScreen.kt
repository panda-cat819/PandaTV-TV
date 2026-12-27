package com.pandatv.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pandatv.android.data.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

@Composable
fun TvSettingsScreen(repository: AppRepository) {
    val sources by repository.sources.collectAsState()
    val latencyMap by repository.latencyMap.collectAsState()
    val autoSkip by repository.autoSkipEnabled.collectAsState()
    val cloudSession by repository.cloudSync.session.collectAsState()
    val isCloudSyncing by repository.cloudSync.isSyncing.collectAsState()
    val isSyncingDaily by repository.isSyncingDailyPreset.collectAsState()

    var isTesting by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var showCloudDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("設定與片源管理", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                if (statusBanner != null) {
                    Surface(color = Color(0xFF14532D), shape = RoundedCornerShape(8.dp)) {
                        Text(
                            statusBanner ?: "",
                            color = Color(0xFF86EFAC),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Google Cloud Cross-Device Sync Card
        item {
            Surface(color = Color(0xFF111827), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("☁️ 雲端帳號同步（iPhone / Android / Mac / Android TV 跨裝置共用）", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    if (cloudSession != null) {
                        Text("已登入帳號：${cloudSession?.email}", fontSize = 14.sp, color = Color(0xFF34D399))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvPillButton(
                                text = if (isCloudSyncing) "同步中…" else "立即雙向同步",
                                selected = true,
                                onClick = {
                                    scope.launch {
                                        repository.cloudSync.syncAll(isInitialMerge = true)
                                        statusBanner = repository.cloudSync.lastError.value ?: "雲端同步完成"
                                    }
                                }
                            )
                            TvPillButton(
                                text = "登出",
                                onClick = {
                                    repository.cloudSync.signOut()
                                    statusBanner = "已登出帳號"
                                }
                            )
                        }
                    } else {
                        Text("登入同一組 PandaTV 帳號，即可將電視觀看進度、收藏清單同步到手機與電腦。", fontSize = 13.sp, color = Color(0xFF94A3B8))
                        TvPillButton(
                            text = "登入 / 註冊帳號",
                            selected = true,
                            onClick = { showCloudDialog = true }
                        )
                    }
                }
            }
        }

        // Daily Preset Sync & Playback Preferences
        item {
            Surface(color = Color(0xFF111827), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("片源與播放設定", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvPillButton(
                            text = if (isSyncingDaily) "更新片源中…" else "立即更新每日片源",
                            selected = true,
                            onClick = {
                                scope.launch {
                                    val res = repository.syncDailyPresetSources(force = true)
                                    statusBanner = if (res != null) "已同步 ${res.first} 個點播源與 ${res.second} 個直播源" else "更新失敗，請稍後再試"
                                }
                            }
                        )
                        TvPillButton(
                            text = if (autoSkip) "自動跳過片頭片尾：開啟" else "自動跳過片頭片尾：關閉",
                            selected = autoSkip,
                            onClick = { repository.setAutoSkip(!autoSkip) }
                        )
                        TvPillButton(
                            text = "還原內建片源",
                            onClick = {
                                repository.restoreDefaultSources()
                                statusBanner = "已還原內建片源"
                            }
                        )
                    }
                }
            }
        }

        // Source Ping & Management Controls
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "點播片源（${repository.activeSources().size}/${sources.size} 啟用）",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                TvPillButton(
                    text = if (isTesting) "測速中…" else "一鍵測活",
                    selected = true,
                    onClick = {
                        if (isTesting) return@TvPillButton
                        isTesting = true
                        scope.launch {
                            sources.map { s ->
                                async(Dispatchers.IO) {
                                    val ms = repository.cmsClient.ping(s) ?: -1
                                    repository.setLatency(s.id, ms)
                                }
                            }.awaitAll()
                            isTesting = false
                            statusBanner = "全部片源測速完成"
                        }
                    }
                )
                if (latencyMap.isNotEmpty()) {
                    TvPillButton(
                        text = "停用逾時源",
                        onClick = {
                            val c = repository.disableTimedOutSources()
                            statusBanner = if (c > 0) "已停用 $c 個逾時片源" else "沒有已啟用的逾時片源"
                        }
                    )
                    TvPillButton(
                        text = "按速度排序",
                        onClick = {
                            repository.sortSourcesByLatency()
                            statusBanner = "已將最快片源排到最上方"
                        }
                    )
                }
            }
        }

        val srcRows = sources.chunked(3)
        items(srcRows) { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { src ->
                    val ms = latencyMap[src.id]
                    TvFocusSurface(
                        onClick = { repository.toggleSource(src.id) },
                        selected = src.isEnabled,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) { _ ->
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                if (src.isEnabled) "✓" else "✕",
                                color = if (src.isEnabled) Color(0xFF22C55E) else Color(0xFF64748B),
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                src.name,
                                fontSize = 14.sp,
                                color = if (src.isEnabled) Color.White else Color(0xFF94A3B8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (ms != null) {
                                Text(
                                    if (ms < 0) "逾時" else "${ms}ms",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        ms < 0 -> Color(0xFFF87171)
                                        ms < 1200 -> Color(0xFF22C55E)
                                        else -> Color(0xFFF59E0B)
                                    }
                                )
                            }
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

    if (showCloudDialog) {
        var isRegister by remember { mutableStateOf(false) }
        var email by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var isSubmitting by remember { mutableStateOf(false) }
        var errorMsg by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!isSubmitting) showCloudDialog = false },
            containerColor = Color(0xFF111827),
            title = { Text(if (isRegister) "註冊 PandaTV 帳號" else "登入 PandaTV 帳號", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvPillButton(text = "登入", selected = !isRegister, onClick = { isRegister = false; errorMsg = null })
                        TvPillButton(text = "註冊新帳號", selected = isRegister, onClick = { isRegister = true; errorMsg = null })
                    }
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email 地址") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("密碼（至少 6 碼）") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (errorMsg != null) {
                        Text(errorMsg ?: "", fontSize = 12.sp, color = Color(0xFFF87171))
                    }
                }
            },
            confirmButton = {
                TvPillButton(
                    text = if (isSubmitting) "處理中…" else if (isRegister) "註冊並同步" else "登入並同步",
                    selected = true,
                    onClick = {
                        if (isSubmitting || email.isBlank() || password.length < 6) return@TvPillButton
                        isSubmitting = true
                        errorMsg = null
                        scope.launch {
                            runCatching {
                                if (isRegister) repository.cloudSync.signUp(email.trim(), password)
                                else repository.cloudSync.signIn(email.trim(), password)
                            }.onSuccess {
                                showCloudDialog = false
                                statusBanner = "已登入並完成跨裝置雲端同步"
                            }.onFailure {
                                errorMsg = it.message ?: "登入失敗"
                            }
                            isSubmitting = false
                        }
                    }
                )
            },
            dismissButton = {
                TvPillButton(text = "取消", onClick = { if (!isSubmitting) showCloudDialog = false })
            }
        )
    }
}
