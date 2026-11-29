package com.hiresplayer.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.hiresplayer.core.model.AudioPipelineInfo
import com.hiresplayer.core.model.AudioSettings
import com.hiresplayer.core.model.Track

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    tracks: List<Track>,
    currentTrack: Track?,
    pipeline: AudioPipelineInfo,
    settings: AudioSettings,
    onTrackClick: (Track) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAudioOutput: () -> Unit,
    onRescan: () -> Unit
) {
    val albums = remember(tracks) {
        tracks.groupBy { it.album }.entries.map { (album, list) -> album to list.first() }.take(12)
    }
    val artists = remember(tracks) {
        tracks.groupBy { it.artist }.entries.map { (artist, list) -> artist to list.first() }.take(12)
    }
    val quickPicks = remember(tracks) { tracks.take(8) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A120E), Color(0xFF050507), Color.Black)
                )
            )
    ) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = "HI-RES AUDIO",
                        color = Color(0xFF4ADE80),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.5.sp
                    )
                    Text(
                        text = "Home",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            actions = {
                IconButton(onClick = onRescan) {
                    Icon(Icons.Rounded.Refresh, "Rescan", tint = Color.White.copy(alpha = 0.85f))
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Settings, "Settings", tint = Color.White.copy(alpha = 0.85f))
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
        )

        // UAPP-inspired Live Hardware / USB DAC Status Banner
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.horizontalGradient(
                        colors = if (pipeline.isUsbActive) {
                            listOf(Color(0xFF0F291E), Color(0xFF0C1814))
                        } else {
                            listOf(Color(0xFF14171C), Color(0xFF0F1115))
                        }
                    )
                )
                .border(
                    width = 1.dp,
                    color = if (pipeline.isUsbActive) Color(0xFF4ADE80).copy(alpha = 0.4f) else Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(16.dp)
                )
                .clickable(onClick = onOpenAudioOutput)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (pipeline.isUsbActive) Color(0xFF4ADE80).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.07f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (pipeline.isUsbActive) Icons.Rounded.Usb else Icons.Rounded.Headphones,
                        contentDescription = null,
                        tint = if (pipeline.isUsbActive) Color(0xFF4ADE80) else Color(0xFF38BDF8),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = pipeline.outputDevice.deviceName,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${settings.bitPerfectMode.title} • ${settings.outputPrecision.label}",
                        color = Color.White.copy(alpha = 0.58f),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(Icons.Rounded.Tune, "Pipeline", tint = Color(0xFF4ADE80), modifier = Modifier.size(18.dp))
        }

        if (tracks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Belum ada musik offline (FLAC / WAV / MP3).",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 14.sp
                )
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Albums Carousel (BitChord glossy cards)
            item {
                SectionHeader("Albums", "${albums.size} collections")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(albums, key = { it.first }) { (albumName, sample) ->
                        Column(
                            modifier = Modifier
                                .width(152.dp)
                                .clickable { onAlbumClick(albumName) }
                        ) {
                            Box {
                                AsyncImage(
                                    model = sample.albumArtUri,
                                    contentDescription = albumName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(152.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color(0xFF16181D))
                                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                                )
                                FormatBadgePill(
                                    text = sample.formatTag,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = albumName,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = sample.artist,
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Quick Picks
            item {
                SectionHeader("Quick Picks", "${tracks.size} tracks local")
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    quickPicks.forEach { track ->
                        TrackRowItem(
                            track = track,
                            isSelected = currentTrack?.id == track.id,
                            onClick = { onTrackClick(track) }
                        )
                    }
                }
            }

            // Artists
            item {
                SectionHeader("Artists", "${artists.size} artists")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(artists, key = { it.first }) { (artistName, sample) ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(92.dp)
                                .clickable { onArtistClick(artistName) }
                        ) {
                            AsyncImage(
                                model = sample.albumArtUri,
                                contentDescription = artistName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF181818))
                                    .border(1.5.dp, Color(0xFF4ADE80).copy(alpha = 0.35f), CircleShape)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = artistName,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = subtitle,
            color = Color.White.copy(alpha = 0.45f),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}
