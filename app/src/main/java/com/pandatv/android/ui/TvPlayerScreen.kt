package com.pandatv.android.ui

import android.app.Activity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.pandatv.android.data.AppRepository
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun TvPlayerScreen(
    request: TvPlayerRequest,
    repository: AppRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val autoSkipEnabled by repository.autoSkipEnabled.collectAsState()
    val skipRules by repository.skipRules.collectAsState()

    var currentIndex by remember(request) {
        mutableIntStateOf(
            when (request) {
                is TvPlayerRequest.Online -> request.startIndex
                is TvPlayerRequest.Live -> request.startIndex
            }
        )
    }

    val resizeModes = remember {
        listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT to "原比例",
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "滿版裁切",
            AspectRatioFrameLayout.RESIZE_MODE_FILL to "拉伸填滿"
        )
    }
    var resizeModeIdx by remember { mutableIntStateOf(0) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var isPlaying by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showOverlay by remember { mutableStateOf(true) }
    var overlayTrigger by remember { mutableIntStateOf(0) }
    var osdBanner by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var hasSkippedOutro by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }

    val isLive = request is TvPlayerRequest.Live
    val totalCount = when (request) {
        is TvPlayerRequest.Online -> request.group.episodes.size
        is TvPlayerRequest.Live -> request.channels.size
    }

    val currentTitle = when (request) {
        is TvPlayerRequest.Online -> {
            val ep = request.group.episodes.getOrNull(currentIndex)
            "${request.video.title}${if (ep != null) " · ${ep.title}" else ""}"
        }
        is TvPlayerRequest.Live -> {
            val ch = request.channels.getOrNull(currentIndex)
            "LIVE [${currentIndex + 1}/$totalCount] ${ch?.name ?: ""}"
        }
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    fun pokeOverlay(banner: String? = null) {
        if (banner != null) osdBanner = banner
        showOverlay = true
        overlayTrigger++
    }

    fun saveCurrentProgress() {
        if (request !is TvPlayerRequest.Online) return
        val posSec = exoPlayer.currentPosition / 1000.0
        val durSec = (exoPlayer.duration.takeIf { it > 0 } ?: 0L) / 1000.0
        if (posSec < 1.0) return
        val ep = request.group.episodes.getOrNull(currentIndex) ?: return
        repository.recordOnlineProgress(
            video = request.video,
            groupName = request.group.name,
            episodeIndex = currentIndex,
            episodeTitle = ep.title,
            positionSeconds = posSec,
            durationSeconds = durSec
        )
    }

    fun switchToIndex(nextIdx: Int, bannerPrefix: String? = null) {
        if (totalCount <= 0) return
        val clamped = if (isLive) {
            ((nextIdx % totalCount) + totalCount) % totalCount
        } else {
            nextIdx.coerceIn(0, totalCount - 1)
        }
        if (clamped == currentIndex && errorText == null) return
        saveCurrentProgress()
        currentIndex = clamped
        val msg = when (request) {
            is TvPlayerRequest.Live -> {
                val ch = request.channels.getOrNull(clamped)
                "已切換頻道：${ch?.name ?: ""}"
            }
            is TvPlayerRequest.Online -> {
                val ep = request.group.episodes.getOrNull(clamped)
                bannerPrefix ?: "正在播放：${ep?.title ?: ""}"
            }
        }
        pokeOverlay(msg)
    }

    // Keep screen on during TV playback
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            saveCurrentProgress()
            exoPlayer.stop()
            exoPlayer.release()
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Auto-hide overlay after 4.5s
    LaunchedEffect(overlayTrigger, showOverlay) {
        if (showOverlay) {
            delay(4500)
            showOverlay = false
            osdBanner = null
        }
    }

    // Request focus so remote D-Pad keys go straight to the player
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    // Load media whenever currentIndex changes
    LaunchedEffect(request, currentIndex) {
        errorText = null
        hasSkippedOutro = false
        val url = when (request) {
            is TvPlayerRequest.Online -> request.group.episodes.getOrNull(currentIndex)?.url
            is TvPlayerRequest.Live -> request.channels.getOrNull(currentIndex)?.streamURL
        }
        if (url.isNullOrBlank()) {
            errorText = "找不到可播放的影片網址"
            return@LaunchedEffect
        }

        val mediaItem = MediaItem.fromUri(url)
        exoPlayer.setMediaItem(mediaItem)
        exoPlayer.setPlaybackSpeed(playbackSpeed)
        exoPlayer.prepare()

        // Resume saved timecode or apply auto-skip intro for VOD
        if (request is TvPlayerRequest.Online) {
            val savedEp = repository.episodeProgress(request.video.title, currentIndex)
            val rule = skipRules[request.video.title.trim().lowercase()]
            val resumeSec = savedEp?.positionSeconds ?: 0.0
            if (resumeSec > 5.0) {
                exoPlayer.seekTo((resumeSec * 1000).toLong())
                pokeOverlay("已從 ${savedEp?.formattedPosition ?: ""} 續播")
            } else if (autoSkipEnabled && rule != null && rule.isEnabled && rule.introSeconds > 0.0) {
                exoPlayer.seekTo((rule.introSeconds * 1000.0).toLong())
                pokeOverlay("已自動跳過片頭 ${rule.introSeconds.toInt()} 秒")
            }
        }
        exoPlayer.playWhenReady = true
    }

    // Listen to ExoPlayer events
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && request is TvPlayerRequest.Online) {
                    if (currentIndex + 1 < totalCount) {
                        switchToIndex(currentIndex + 1, "自動連播下一集")
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                errorText = "播放失敗：${error.errorCodeName}"
                pokeOverlay()
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    // Periodic timecode poll, auto-skip outro & progress save
    LaunchedEffect(exoPlayer, currentIndex, autoSkipEnabled, skipRules) {
        var ticks = 0
        while (true) {
            delay(1000)
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            isPlaying = exoPlayer.isPlaying
            ticks++
            if (ticks % 5 == 0) saveCurrentProgress()

            if (request is TvPlayerRequest.Online && autoSkipEnabled && !hasSkippedOutro && durationMs > 30_000L) {
                val rule = skipRules[request.video.title.trim().lowercase()]
                if (rule != null && rule.isEnabled && rule.outroSeconds > 0.0 && currentIndex + 1 < totalCount) {
                    val remainingSec = (durationMs - positionMs) / 1000.0
                    if (remainingSec > 0.5 && remainingSec <= rule.outroSeconds) {
                        hasSkippedOutro = true
                        switchToIndex(currentIndex + 1, "已自動跳過片尾，切換下一集")
                    }
                }
            }
        }
    }

    BackHandler {
        if (showOverlay) {
            showOverlay = false
        } else {
            onBack()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (native.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    KeyEvent.KEYCODE_SPACE -> {
                        if (!showOverlay) {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                                pokeOverlay("已暫停")
                            } else {
                                exoPlayer.play()
                                pokeOverlay("繼續播放")
                            }
                            true
                        } else {
                            false // Let focused overlay button handle OK click
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        if (!isLive && !showOverlay) {
                            val target = (exoPlayer.currentPosition - 15_000L).coerceAtLeast(0L)
                            exoPlayer.seekTo(target)
                            positionMs = target
                            pokeOverlay("快退 15 秒 · ${formatTvTime(target)}")
                            true
                        } else {
                            false
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        if (!isLive && !showOverlay) {
                            val dur = exoPlayer.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                            val target = (exoPlayer.currentPosition + 15_000L).coerceAtMost(dur)
                            exoPlayer.seekTo(target)
                            positionMs = target
                            pokeOverlay("快進 15 秒 · ${formatTvTime(target)}")
                            true
                        } else {
                            false
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                        if (isLive && !showOverlay) {
                            switchToIndex(currentIndex - 1)
                            true
                        } else if (!showOverlay) {
                            pokeOverlay()
                            true
                        } else {
                            false
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                        if (isLive && !showOverlay) {
                            switchToIndex(currentIndex + 1)
                            true
                        } else if (!showOverlay) {
                            pokeOverlay()
                            true
                        } else {
                            false
                        }
                    }
                    KeyEvent.KEYCODE_MENU -> {
                        showOverlay = !showOverlay
                        if (showOverlay) overlayTrigger++
                        true
                    }
                    else -> false
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = resizeModes[resizeModeIdx].first
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                view.resizeMode = resizeModes[resizeModeIdx].first
            },
            modifier = Modifier.fillMaxSize()
        )

        // OSD Toast Banner
        if (osdBanner != null) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 28.dp)
            ) {
                Text(
                    osdBanner ?: "",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }

        // Error Banner
        if (errorText != null) {
            Surface(
                color = Color(0xFF7F1D1D).copy(alpha = 0.92f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(errorText ?: "", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvPillButton(text = "重試", onClick = {
                            errorText = null
                            exoPlayer.prepare()
                            exoPlayer.playWhenReady = true
                        })
                        if (isLive) {
                            TvPillButton(text = "下一台", onClick = { switchToIndex(currentIndex + 1) })
                        }
                        TvPillButton(text = "返回", onClick = onBack)
                    }
                }
            }
        }

        // Fullscreen TV OSD Controls Overlay
        if (showOverlay) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)))
                    .padding(horizontal = 32.dp, vertical = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    currentTitle,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (isLive) "遙控器 ↑↓ 換台 · OK 暫停 · 返回隱藏" else "遙控器 ←→ 快進退 · OK 暫停 · 返回隱藏",
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp
                )
            }

            // Bottom control dock
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                    .padding(horizontal = 32.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!isLive && durationMs > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(formatTvTime(positionMs), color = Color.White, fontSize = 13.sp)
                        LinearProgressIndicator(
                            progress = { (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.weight(1f).height(6.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.25f)
                        )
                        Text(formatTvTime(durationMs), color = Color(0xFFCBD5E1), fontSize = 13.sp)
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvPillButton(
                        text = if (isPlaying) "暫停" else "播放",
                        selected = true,
                        leadingIcon = {
                            Icon(
                                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            pokeOverlay()
                        }
                    )

                    if (!isLive) {
                        TvPillButton(text = "-15s", onClick = {
                            val t = (exoPlayer.currentPosition - 15_000L).coerceAtLeast(0L)
                            exoPlayer.seekTo(t)
                            positionMs = t
                            pokeOverlay()
                        })
                        TvPillButton(text = "+15s", onClick = {
                            val dur = exoPlayer.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                            val t = (exoPlayer.currentPosition + 15_000L).coerceAtMost(dur)
                            exoPlayer.seekTo(t)
                            positionMs = t
                            pokeOverlay()
                        })
                        if (currentIndex > 0) {
                            TvPillButton(text = "上一集", onClick = { switchToIndex(currentIndex - 1) })
                        }
                        if (currentIndex + 1 < totalCount) {
                            TvPillButton(text = "下一集", onClick = { switchToIndex(currentIndex + 1) })
                        }
                        val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f)
                        TvPillButton(text = "${playbackSpeed}x", onClick = {
                            val next = speeds[(speeds.indexOf(playbackSpeed) + 1) % speeds.size]
                            playbackSpeed = next
                            exoPlayer.setPlaybackSpeed(next)
                            pokeOverlay("播放速度：${next}x")
                        })
                    } else {
                        TvPillButton(text = "上一台", onClick = { switchToIndex(currentIndex - 1) })
                        TvPillButton(text = "下一台", onClick = { switchToIndex(currentIndex + 1) })
                    }

                    TvPillButton(text = resizeModes[resizeModeIdx].second, onClick = {
                        resizeModeIdx = (resizeModeIdx + 1) % resizeModes.size
                        pokeOverlay("畫面比例：${resizeModes[resizeModeIdx].second}")
                    })

                    Spacer(Modifier.weight(1f))

                    TvPillButton(text = "退出播放", onClick = onBack)
                }
            }
        }
    }
}

private fun formatTvTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
