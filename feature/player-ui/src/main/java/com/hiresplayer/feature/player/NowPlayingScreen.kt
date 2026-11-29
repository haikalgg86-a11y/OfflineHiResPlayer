package com.hiresplayer.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.hiresplayer.core.library.LyricLine
import com.hiresplayer.core.model.AudioPipelineInfo
import com.hiresplayer.core.model.Track
import com.hiresplayer.core.model.UserPlaylist
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    track: Track,
    queue: List<Track>,
    currentIndex: Int,
    pipeline: AudioPipelineInfo,
    playbackError: String?,
    lyrics: List<LyricLine>,
    playlists: List<UserPlaylist>,
    sleepTimerMinutesLeft: Int?,
    isPlaying: Boolean,
    positionMs: Long,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onAddToPlaylist: (String, Long) -> Unit,
    onCreatePlaylist: (String, Long) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onSetSleepTimerMinutes: (Int?) -> Unit
) {
    val hazeState = remember { HazeState() }
    var showLyrics by remember { mutableStateOf(false) }
    var showAudioOutputSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var showSongInfoDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }

    val glassStyle = remember {
        HazeStyle(
            backgroundColor = Color(0xFF0A0C10),
            tint = HazeTint(Color.Black.copy(alpha = 0.48f)),
            blurRadius = 26.dp,
            noiseFactor = 0.08f
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Layer 1: BitChord-inspired Ambient Blurred Album Art
        Box(
            modifier = Modifier
                .fillMaxSize()
                .haze(state = hazeState)
        ) {
            AsyncImage(
                model = track.albumArtUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(56.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.45f),
                                Color(0xFF050A08).copy(alpha = 0.72f),
                                Color.Black.copy(alpha = 0.96f)
                            )
                        )
                    )
            )
        }

        // Layer 2: Foreground Controls
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Bar: Back + UAPP Signal Path Pill + 3-dots menu
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Back", tint = Color.White, modifier = Modifier.size(30.dp))
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .hazeChild(state = hazeState, style = glassStyle)
                        .border(
                            1.dp,
                            if (pipeline.isUsbActive) Color(0xFF4ADE80).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.14f),
                            RoundedCornerShape(50)
                        )
                        .clickable { showAudioOutputSheet = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (pipeline.isUsbActive) Icons.Rounded.Usb else Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = if (pipeline.isUsbActive) Color(0xFF4ADE80) else Color(0xFF38BDF8),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${pipeline.shortBadge} • ${if (pipeline.isUsbActive) "DIRECT" else "MIXER"}",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Box {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(Icons.Rounded.MoreVert, "More Options", tint = Color.White)
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        containerColor = Color(0xFF171A21)
                    ) {
                        DropdownMenuItem(
                            text = { Text("Add to Playlist", color = Color.White) },
                            leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null, tint = Color.White) },
                            onClick = { showMoreMenu = false; showPlaylistDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Open Album", color = Color.White) },
                            leadingIcon = { Icon(Icons.Rounded.Album, null, tint = Color.White) },
                            onClick = { showMoreMenu = false; onOpenAlbum(track.album) }
                        )
                        DropdownMenuItem(
                            text = { Text("Open Artist", color = Color.White) },
                            leadingIcon = { Icon(Icons.Rounded.Person, null, tint = Color.White) },
                            onClick = { showMoreMenu = false; onOpenArtist(track.artist) }
                        )
                        DropdownMenuItem(
                            text = { Text("Song Info", color = Color.White) },
                            leadingIcon = { Icon(Icons.Rounded.Info, null, tint = Color.White) },
                            onClick = { showMoreMenu = false; showSongInfoDialog = true }
                        )
                        DropdownMenuItem(
                            text = {
                                val suffix = sleepTimerMinutesLeft?.let { " (${it}m)" } ?: ""
                                Text("Sleep Timer$suffix", color = Color.White)
                            },
                            leadingIcon = { Icon(Icons.Rounded.Timer, null, tint = Color.White) },
                            onClick = { showMoreMenu = false; showSleepTimerDialog = true }
                        )
                    }
                }
            }

            if (playbackError != null) {
                Text(
                    text = playbackError,
                    color = Color(0xFFF87171),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF2D1215))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // Cover Album / Synced Lyrics Slot
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                if (showLyrics) {
                    SyncedLyricsView(
                        lyrics = lyrics,
                        positionMs = positionMs,
                        onLineClick = onSeek
                    )
                } else {
                    AsyncImage(
                        model = track.albumArtUri,
                        contentDescription = track.album,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth(0.90f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(24.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
                            .clickable { showLyrics = true }
                    )
                }
            }

            // Frosted Glass Player Controls Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .hazeChild(state = hazeState, style = glassStyle)
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(26.dp))
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Text(
                    text = track.title,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${track.artist} • ${track.album}",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(10.dp))

                val progress = if (track.durationMs > 0) {
                    (positionMs.toFloat() / track.durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f

                Slider(
                    value = progress,
                    onValueChange = { fraction -> onSeek((fraction * track.durationMs).toLong()) },
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color(0xFF4ADE80),
                        inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatTime(positionMs), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    Text(formatTime(track.durationMs), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }

                Spacer(Modifier.height(4.dp))

                // Prev - Pause/Play - Next
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onPrevious) {
                        Icon(Icons.Rounded.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(36.dp))
                    }

                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(onClick = onPlayPause),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = Color.Black,
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    IconButton(onClick = onNext) {
                        Icon(Icons.Rounded.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Bottom Utility Bar: Lyrics | Headphone (Audio Output) | Queue (Antrean)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showLyrics = !showLyrics }) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = "Lyrics",
                            tint = if (showLyrics) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.75f)
                        )
                    }

                    IconButton(onClick = { showAudioOutputSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = "Audio Output & Pipeline",
                            tint = if (pipeline.isUsbActive) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.85f)
                        )
                    }

                    IconButton(onClick = { showQueueSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.QueueMusic,
                            contentDescription = "Up Next Queue",
                            tint = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }
    }

    if (showAudioOutputSheet) {
        AudioOutputSheet(pipeline = pipeline, onDismiss = { showAudioOutputSheet = false })
    }

    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            containerColor = Color(0xFF111419),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding()
            ) {
                Text("Antrean Berikutnya (Up Next)", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(12.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(queue) { idx, item ->
                        val isCurrent = idx == currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isCurrent) Color(0xFF13261B) else Color.Transparent)
                                .clickable {
                                    onJumpToQueueIndex(idx)
                                    showQueueSheet = false
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = item.albumArtUri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(42.dp).clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    color = if (isCurrent) Color(0xFF4ADE80) else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(item.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPlaylistDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPlaylistDialog = false },
            containerColor = Color(0xFF161920),
            title = { Text("Add to Playlist", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    playlists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onAddToPlaylist(pl.id, track.id)
                                    showPlaylistDialog = false
                                }
                                .padding(vertical = 8.dp, horizontal = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(pl.name, color = Color.White, fontSize = 14.sp)
                            Text("${pl.trackIds.size} lagu", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                        }
                    }
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("Buat playlist baru...", color = Color.White.copy(alpha = 0.5f)) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        onCreatePlaylist(newName, track.id)
                        showPlaylistDialog = false
                    }
                }) { Text("Buat & Tambah", color = Color(0xFF4ADE80)) }
            },
            dismissButton = {
                TextButton(onClick = { showPlaylistDialog = false }) { Text("Tutup", color = Color.White) }
            }
        )
    }

    if (showSongInfoDialog) {
        AlertDialog(
            onDismissRequest = { showSongInfoDialog = false },
            containerColor = Color(0xFF161920),
            title = { Text("Song Info", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Title: ${track.title}", color = Color.White, fontSize = 13.sp)
                    Text("Artist: ${track.artist}", color = Color.White, fontSize = 13.sp)
                    Text("Album: ${track.album}", color = Color.White, fontSize = 13.sp)
                    Text("Format: ${pipeline.trackInfo.format} (${pipeline.trackInfo.bitDepth} / ${pipeline.trackInfo.sampleRate})", color = Color(0xFF4ADE80), fontSize = 13.sp)
                    Text("Size: ${String.format("%.2f MB", track.fileSizeBytes / (1024.0 * 1024.0))}", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    Text("Path: ${track.filePath}", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { showSongInfoDialog = false }) { Text("OK", color = Color(0xFF4ADE80)) }
            }
        )
    }

    if (showSleepTimerDialog) {
        val presets = listOf(null to "Off", 15 to "15 menit", 30 to "30 menit", 45 to "45 menit", 60 to "60 menit")
        AlertDialog(
            onDismissRequest = { showSleepTimerDialog = false },
            containerColor = Color(0xFF161920),
            title = { Text("Sleep Timer", color = Color.White) },
            text = {
                Column {
                    presets.forEach { (mins, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSetSleepTimerMinutes(mins)
                                    showSleepTimerDialog = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, color = Color.White, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepTimerDialog = false }) { Text("Batal", color = Color.White) }
            }
        )
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%d:%02d".format(min, sec)
}
