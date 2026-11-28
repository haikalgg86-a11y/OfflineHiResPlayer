package com.hiresplayer.app

import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.hiresplayer.app.util.PermissionHelper
import com.hiresplayer.core.audio.AudioTelemetryHolder
import com.hiresplayer.core.audio.PlaybackService
import com.hiresplayer.core.library.LocalLibraryScanner
import com.hiresplayer.core.library.LrcParser
import com.hiresplayer.core.library.LyricLine
import com.hiresplayer.core.model.AudioTechInfo
import com.hiresplayer.core.model.Track
import com.hiresplayer.feature.library.LibraryScreen
import com.hiresplayer.feature.player.NowPlayingScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@UnstableApi
class MainActivity : ComponentActivity() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController by mutableStateOf<MediaController?>(null)

    private var hasPermission by mutableStateOf(false)
    private var tracks by mutableStateOf<List<Track>>(emptyList())
    private var currentTrackIndex by mutableIntStateOf(-1)
    private var isPlaying by mutableStateOf(false)
    private var positionMs by mutableLongStateOf(0L)
    private var showNowPlaying by mutableStateOf(false)

    private lateinit var scanner: LocalLibraryScanner

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasPermission = results.values.all { it }
        if (hasPermission) loadLibrary()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        scanner = LocalLibraryScanner(applicationContext)
        checkAndRequestPermissions()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Color.Black)) {
                LaunchedEffect(isPlaying, mediaController) {
                    while (isPlaying) {
                        positionMs = mediaController?.currentPosition ?: positionMs
                        delay(500L)
                    }
                }

                if (!hasPermission) {
                    PermissionPromptScreen(onGrantClick = { checkAndRequestPermissions() })
                } else {
                    val activeTrack = tracks.getOrNull(currentTrackIndex)
                    val liveTechInfo by AudioTelemetryHolder.techInfo.collectAsState()
                    var currentLyrics by remember { mutableStateOf<List<LyricLine>>(emptyList()) }

                    LaunchedEffect(activeTrack?.filePath) {
                        currentLyrics = activeTrack?.filePath?.let { LrcParser.loadForAudioFile(it) } ?: emptyList()
                    }

                    if (showNowPlaying && activeTrack != null) {
                        BackHandler { showNowPlaying = false }

                        val techInfo = liveTechInfo ?: AudioTechInfo(
                            codec = activeTrack.filePath.substringAfterLast('.', "PCM").uppercase(),
                            sampleRateHz = 0,
                            bitDepth = 0,
                            channels = 2,
                            outputMode = "Initializing..."
                        )

                        NowPlayingScreen(
                            track = activeTrack,
                            techInfo = techInfo,
                            lyrics = currentLyrics,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            onPlayPause = { togglePlayPause() },
                            onSeek = { targetMs ->
                                mediaController?.seekTo(targetMs)
                                positionMs = targetMs
                            },
                            onNext = { playTrackAt((currentTrackIndex + 1).coerceAtMost(tracks.lastIndex)) },
                            onPrevious = { playTrackAt((currentTrackIndex - 1).coerceAtLeast(0)) }
                        )
                    } else {
                        LibraryScreen(
                            tracks = tracks,
                            currentTrack = activeTrack,
                            isPlaying = isPlaying,
                            onTrackClick = { index ->
                                playTrackAt(index)
                                showNowPlaying = true
                            },
                            onPlayPause = { togglePlayPause() },
                            onMiniPlayerClick = { showNowPlaying = true },
                            onRescan = { loadLibrary() }
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val sessionToken = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
        controllerFuture?.addListener(
            {
                val controller = controllerFuture?.get() ?: return@addListener
                mediaController = controller
                controller.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        isPlaying = playing
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        currentTrackIndex = controller.currentMediaItemIndex
                    }
                })
            },
            MoreExecutors.directExecutor()
        )
    }

    override fun onStop() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
        super.onStop()
    }

    private fun checkAndRequestPermissions() {
        val needed = PermissionHelper.requiredAudioPermissions()
        val allGranted = needed.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        hasPermission = allGranted
        if (allGranted) {
            loadLibrary()
        } else {
            permissionLauncher.launch(needed)
        }
    }

    private fun loadLibrary() {
        lifecycleScope.launch {
            tracks = scanner.scanTracks()
        }
    }

    private fun playTrackAt(index: Int) {
        val controller = mediaController ?: return
        if (index !in tracks.indices) return

        val mediaItems = tracks.map { track ->
            MediaItem.Builder()
                .setMediaId(track.id.toString())
                .setUri(Uri.fromFile(File(track.filePath)))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setAlbumTitle(track.album)
                        .setArtworkUri(track.albumArtUri)
                        .build()
                )
                .build()
        }

        currentTrackIndex = index
        positionMs = 0L
        controller.setMediaItems(mediaItems, index, 0L)
        controller.prepare()
        controller.play()
    }

    private fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) controller.pause() else controller.play()
    }
}

@Composable
private fun PermissionPromptScreen(onGrantClick: () -> Unit) {
    Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Izin akses audio lokal diperlukan untuk memindai koleksi musik offline.",
                color = Color.White
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onGrantClick) {
                Text("Berikan Izin")
            }
        }
    }
}
