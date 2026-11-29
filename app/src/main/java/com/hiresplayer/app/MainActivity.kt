package com.hiresplayer.app

import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
import com.hiresplayer.core.library.SettingsRepository
import com.hiresplayer.core.model.Track
import com.hiresplayer.feature.library.*
import com.hiresplayer.feature.player.AudioOutputSheet
import com.hiresplayer.feature.player.NowPlayingScreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class MainTab { HOME, LIBRARY, SEARCH }

@UnstableApi
class MainActivity : ComponentActivity() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController by mutableStateOf<MediaController?>(null)

    private var hasPermission by mutableStateOf(false)
    private var allTracks by mutableStateOf<List<Track>>(emptyList())
    private var activeQueue by mutableStateOf<List<Track>>(emptyList())
    private var currentTrackIndex by mutableIntStateOf(-1)
    private var isPlaying by mutableStateOf(false)

    private var selectedTab by mutableStateOf(MainTab.HOME)
    private var showNowPlaying by mutableStateOf(false)
    private var showSettings by mutableStateOf(false)
    private var showQuickAudioOutput by mutableStateOf(false)
    private var detailHeader by mutableStateOf<String?>(null)
    private var detailTracks by mutableStateOf<List<Track>>(emptyList())

    private var sleepTimerJob: Job? = null
    private var sleepTimerMinutesLeft by mutableStateOf<Int?>(null)

    private lateinit var scanner: LocalLibraryScanner

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasPermission = results.values.all { it }
        if (hasPermission) loadLibrary()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        SettingsRepository.init(applicationContext)
        scanner = LocalLibraryScanner(applicationContext)
        checkAndRequestPermissions()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Color.Black)) {
                val settings by SettingsRepository.settings.collectAsState()
                val playlists by SettingsRepository.playlists.collectAsState()
                val pipeline by AudioTelemetryHolder.pipelineInfo.collectAsState()
                val positionMs by AudioTelemetryHolder.positionMs.collectAsState()
                val playbackError by AudioTelemetryHolder.playbackError.collectAsState()

                if (!hasPermission) {
                    PermissionPromptScreen(onGrantClick = { checkAndRequestPermissions() })
                    return@MaterialTheme
                }

                val activeTrack = activeQueue.getOrNull(currentTrackIndex)
                var currentLyrics by remember { mutableStateOf<List<LyricLine>>(emptyList()) }

                LaunchedEffect(activeTrack?.filePath) {
                    currentLyrics = activeTrack?.filePath?.let { LrcParser.loadForAudioFile(it) } ?: emptyList()
                }

                when {
                    showNowPlaying && activeTrack != null -> {
                        BackHandler { showNowPlaying = false }
                        NowPlayingScreen(
                            track = activeTrack,
                            queue = activeQueue,
                            currentIndex = currentTrackIndex,
                            pipeline = pipeline,
                            playbackError = playbackError,
                            lyrics = currentLyrics,
                            playlists = playlists,
                            sleepTimerMinutesLeft = sleepTimerMinutesLeft,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            onBack = { showNowPlaying = false },
                            onPlayPause = { togglePlayPause() },
                            onSeek = { targetMs ->
                                mediaController?.seekTo(targetMs)
                                AudioTelemetryHolder.updatePosition(targetMs)
                            },
                            onNext = {
                                val nextIdx = (currentTrackIndex + 1).coerceAtMost(activeQueue.lastIndex)
                                if (nextIdx != currentTrackIndex) playFromQueue(activeQueue, nextIdx)
                            },
                            onPrevious = {
                                val prevIdx = (currentTrackIndex - 1).coerceAtLeast(0)
                                if (prevIdx != currentTrackIndex) playFromQueue(activeQueue, prevIdx)
                            },
                            onJumpToQueueIndex = { idx -> playFromQueue(activeQueue, idx) },
                            onAddToPlaylist = { plId, trackId -> SettingsRepository.addTrackToPlaylist(plId, trackId) },
                            onCreatePlaylist = { name, trackId -> SettingsRepository.createPlaylist(name, trackId) },
                            onOpenAlbum = { album ->
                                showNowPlaying = false
                                detailHeader = "Album: $album"
                                detailTracks = allTracks.filter { it.album == album }
                            },
                            onOpenArtist = { artist ->
                                showNowPlaying = false
                                detailHeader = "Artist: $artist"
                                detailTracks = allTracks.filter { it.artist == artist }
                            },
                            onSetSleepTimerMinutes = { mins -> setSleepTimer(mins) }
                        )
                    }

                    showSettings -> {
                        BackHandler { showSettings = false }
                        SettingsScreen(
                            settings = settings,
                            onUpdateSettings = { SettingsRepository.updateSettings(it) },
                            onBack = { showSettings = false }
                        )
                    }

                    detailHeader != null -> {
                        BackHandler { detailHeader = null }
                        Scaffold(
                            containerColor = Color.Black,
                            topBar = {
                                TopAppBar(
                                    title = { Text(detailHeader ?: "", color = Color.White, fontWeight = FontWeight.Bold) },
                                    navigationIcon = {
                                        IconButton(onClick = { detailHeader = null }) {
                                            Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White)
                                        }
                                    },
                                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black)
                                )
                            }
                        ) { pad ->
                            LazyColumn(modifier = Modifier.fillMaxSize().padding(pad)) {
                                items(detailTracks, key = { it.id }) { track ->
                                    TrackRowItem(
                                        track = track,
                                        isSelected = activeTrack?.id == track.id,
                                        onClick = {
                                            val idx = detailTracks.indexOf(track).coerceAtLeast(0)
                                            playFromQueue(detailTracks, idx)
                                            showNowPlaying = true
                                        }
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        Scaffold(
                            containerColor = Color.Black,
                            bottomBar = {
                                Column(modifier = Modifier.background(Color.Black)) {
                                    if (activeTrack != null) {
                                        val prog = if (activeTrack.durationMs > 0) {
                                            positionMs.toFloat() / activeTrack.durationMs.toFloat()
                                        } else 0f
                                        MiniPlayerBar(
                                            track = activeTrack,
                                            isPlaying = isPlaying,
                                            progressFraction = prog,
                                            isUsbActive = pipeline.isUsbActive,
                                            onPlayPause = { togglePlayPause() },
                                            onClick = { showNowPlaying = true }
                                        )
                                    }
                                    NavigationBar(containerColor = Color(0xFF0B0D11)) {
                                        NavigationBarItem(
                                            selected = selectedTab == MainTab.HOME,
                                            onClick = { selectedTab = MainTab.HOME },
                                            icon = { Icon(Icons.Rounded.Home, "Home") },
                                            label = { Text("Home") },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = Color(0xFF4ADE80),
                                                selectedTextColor = Color(0xFF4ADE80),
                                                indicatorColor = Color(0xFF14281D)
                                            )
                                        )
                                        NavigationBarItem(
                                            selected = selectedTab == MainTab.LIBRARY,
                                            onClick = { selectedTab = MainTab.LIBRARY },
                                            icon = { Icon(Icons.Rounded.LibraryMusic, "Library") },
                                            label = { Text("Library") },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = Color(0xFF4ADE80),
                                                selectedTextColor = Color(0xFF4ADE80),
                                                indicatorColor = Color(0xFF14281D)
                                            )
                                        )
                                        NavigationBarItem(
                                            selected = selectedTab == MainTab.SEARCH,
                                            onClick = { selectedTab = MainTab.SEARCH },
                                            icon = { Icon(Icons.Rounded.Search, "Search") },
                                            label = { Text("Search") },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = Color(0xFF4ADE80),
                                                selectedTextColor = Color(0xFF4ADE80),
                                                indicatorColor = Color(0xFF14281D)
                                            )
                                        )
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                when (selectedTab) {
                                    MainTab.HOME -> HomeScreen(
                                        tracks = allTracks,
                                        currentTrack = activeTrack,
                                        pipeline = pipeline,
                                        settings = settings,
                                        onTrackClick = { track ->
                                            val idx = allTracks.indexOf(track).coerceAtLeast(0)
                                            playFromQueue(allTracks, idx)
                                            showNowPlaying = true
                                        },
                                        onAlbumClick = { album ->
                                            detailHeader = album
                                            detailTracks = allTracks.filter { it.album == album }
                                        },
                                        onArtistClick = { artist ->
                                            detailHeader = artist
                                            detailTracks = allTracks.filter { it.artist == artist }
                                        },
                                        onOpenSettings = { showSettings = true },
                                        onOpenAudioOutput = { showQuickAudioOutput = true },
                                        onRescan = { loadLibrary() }
                                    )
                                    MainTab.LIBRARY -> LibraryScreen(
                                        tracks = allTracks,
                                        playlists = playlists,
                                        currentTrack = activeTrack,
                                        onTrackClick = { track ->
                                            val idx = allTracks.indexOf(track).coerceAtLeast(0)
                                            playFromQueue(allTracks, idx)
                                            showNowPlaying = true
                                        },
                                        onAlbumClick = { album ->
                                            detailHeader = album
                                            detailTracks = allTracks.filter { it.album == album }
                                        },
                                        onArtistClick = { artist ->
                                            detailHeader = artist
                                            detailTracks = allTracks.filter { it.artist == artist }
                                        },
                                        onFolderClick = { folder ->
                                            detailHeader = "Folder: $folder"
                                            detailTracks = allTracks.filter { it.folderName == folder }
                                        },
                                        onPlaylistClick = { pl ->
                                            detailHeader = pl.name
                                            detailTracks = allTracks.filter { it.id in pl.trackIds }
                                        },
                                        onOpenSettings = { showSettings = true }
                                    )
                                    MainTab.SEARCH -> SearchScreen(
                                        tracks = allTracks,
                                        currentTrack = activeTrack,
                                        onTrackClick = { track ->
                                            val idx = allTracks.indexOf(track).coerceAtLeast(0)
                                            playFromQueue(allTracks, idx)
                                            showNowPlaying = true
                                        }
                                    )
                                }
                            }
                        }

                        if (showQuickAudioOutput) {
                            AudioOutputSheet(
                                pipeline = pipeline,
                                onDismiss = { showQuickAudioOutput = false }
                            )
                        }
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
        if (allGranted) loadLibrary() else permissionLauncher.launch(needed)
    }

    private fun loadLibrary() {
        lifecycleScope.launch {
            allTracks = scanner.scanTracks()
        }
    }

    private fun playFromQueue(queue: List<Track>, index: Int) {
        val controller = mediaController ?: return
        if (index !in queue.indices) return

        val mediaItems = queue.map { track ->
            val extras = Bundle().apply {
                putString("content_uri", track.contentUri.toString())
                putString("file_path", track.filePath)
            }
            MediaItem.Builder()
                .setMediaId(track.id.toString())
                .setUri(track.contentUri)
                .setRequestMetadata(
                    MediaItem.RequestMetadata.Builder()
                        .setMediaUri(track.contentUri)
                        .build()
                )
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setAlbumTitle(track.album)
                        .setArtworkUri(track.albumArtUri)
                        .setExtras(extras)
                        .build()
                )
                .build()
        }

        activeQueue = queue
        currentTrackIndex = index
        AudioTelemetryHolder.updatePosition(0L)
        controller.setMediaItems(mediaItems, index, 0L)
        controller.prepare()
        controller.play()
    }

    private fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) controller.pause() else controller.play()
    }

    private fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        sleepTimerMinutesLeft = minutes
        if (minutes == null) return
        sleepTimerJob = lifecycleScope.launch {
            var remaining = minutes
            while (remaining > 0) {
                delay(60_000L)
                remaining -= 1
                sleepTimerMinutesLeft = remaining
            }
            mediaController?.pause()
            sleepTimerMinutesLeft = null
        }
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
