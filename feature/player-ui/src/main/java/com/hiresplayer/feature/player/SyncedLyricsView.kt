package com.hiresplayer.feature.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hiresplayer.core.library.LyricLine

@Composable
fun SyncedLyricsView(
    lyrics: List<LyricLine>,
    positionMs: Long,
    onLineClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (lyrics.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "File lirik (.lrc) tidak ditemukan.",
                color = Color.White.copy(alpha = 0.45f),
                fontSize = 14.sp
            )
        }
        return
    }

    val listState = rememberLazyListState()

    val activeIndex by remember(lyrics, positionMs) {
        derivedStateOf {
            lyrics.indexOfLast { it.timestampMs <= positionMs }.coerceAtLeast(0)
        }
    }

    LaunchedEffect(activeIndex) {
        listState.animateScrollToItem(
            index = (activeIndex - 2).coerceAtLeast(0)
        )
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 48.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        itemsIndexed(lyrics) { index, line ->
            val isActive = index == activeIndex
            val textColor by animateColorAsState(
                targetValue = if (isActive) Color.White else Color.White.copy(alpha = 0.35f),
                label = "lyricColor"
            )

            Text(
                text = line.text,
                color = textColor,
                fontSize = if (isActive) 22.sp else 18.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                lineHeight = 28.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onLineClick(line.timestampMs) }
            )
        }
    }
}
