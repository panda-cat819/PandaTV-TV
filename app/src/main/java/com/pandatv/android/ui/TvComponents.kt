package com.pandatv.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.pandatv.android.model.VideoItem

@Composable
fun TvFocusSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    containerColor: Color = Color(0xFF1E293B),
    focusedContainerColor: Color = Color(0xFF283548),
    selected: Boolean = false,
    focusScale: Float = 1.05f,
    borderWidth: Dp = 2.5.dp,
    content: @Composable BoxScope.(isFocused: Boolean) -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) focusScale else 1f, label = "tvScale")

    val bg = when {
        isFocused -> focusedContainerColor
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> containerColor
    }
    val border = when {
        isFocused -> BorderStroke(borderWidth, Color.White)
        selected -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        else -> BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    }

    Surface(
        shape = shape,
        color = bg,
        border = border,
        shadowElevation = if (isFocused) 12.dp else 0.dp,
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Box(content = { content(isFocused) })
    }
}

@Composable
fun TvPillButton(
    text: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingBadge: String? = null,
    trailingColor: Color = Color(0xFF22C55E),
    leadingIcon: (@Composable () -> Unit)? = null
) {
    TvFocusSurface(
        onClick = onClick,
        selected = selected,
        shape = RoundedCornerShape(50),
        containerColor = if (selected) MaterialTheme.colorScheme.primary else Color(0xFF1E293B),
        focusedContainerColor = if (selected) MaterialTheme.colorScheme.primary else Color(0xFF334155),
        focusScale = 1.06f,
        modifier = modifier
    ) { isFocused ->
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (leadingIcon != null) leadingIcon()
            Text(
                text = text,
                fontSize = 14.sp,
                fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                color = if (selected && !isFocused) MaterialTheme.colorScheme.onPrimary else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (trailingBadge != null) {
                Text(
                    text = trailingBadge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = trailingColor
                )
            }
        }
    }
}

@Composable
fun TvPosterCard(
    video: VideoItem,
    sourceCountBadge: Int? = null,
    subtitleOverride: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.07f else 1f, label = "posterScale")

    Column(
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF1E293B),
            border = if (isFocused) BorderStroke(3.dp, Color.White) else BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
            shadowElevation = if (isFocused) 14.dp else 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (!video.posterURL.isNullOrBlank()) {
                    AsyncImage(
                        model = video.posterURL,
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        Icons.Default.Movie,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.3f),
                        modifier = Modifier.align(Alignment.Center).size(36.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                )

                if (!video.remarks.isNullOrBlank()) {
                    Text(
                        video.remarks,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }

                if (sourceCountBadge != null && sourceCountBadge > 1) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.95f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    ) {
                        Text(
                            "$sourceCountBadge 源",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        Text(
            video.title,
            fontSize = 14.sp,
            fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
            color = if (isFocused) Color.White else Color(0xFFE2E8F0),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            subtitleOverride ?: video.sourceName,
            fontSize = 11.sp,
            color = if (isFocused) Color(0xFFA5B4FC) else Color(0xFF94A3B8),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
