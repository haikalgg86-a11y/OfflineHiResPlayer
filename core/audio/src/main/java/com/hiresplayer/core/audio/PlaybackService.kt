package com.hiresplayer.core.audio

import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.hiresplayer.core.usbdac.UsbConnectionManager
import java.io.File

@UnstableApi
class PlaybackService : MediaSessionService() {

    private lateinit var usbManager: UsbConnectionManager
    private var mediaSession: MediaSession? = null

    private val sessionCallback = object : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                val extras = item.mediaMetadata.extras
                val contentUriStr = extras?.getString("content_uri")
                val filePath = extras?.getString("file_path")
                val resolvedUri = when {
                    !contentUriStr.isNullOrBlank() -> Uri.parse(contentUriStr)
                    !filePath.isNullOrBlank() -> Uri.fromFile(File(filePath))
                    item.requestMetadata.mediaUri != null -> item.requestMetadata.mediaUri
                    else -> item.localConfiguration?.uri
                }
                if (resolvedUri != null) {
                    item.buildUpon().setUri(resolvedUri).build()
                } else {
                    item
                }
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }
    }

    override fun onCreate() {
        super.onCreate()
        usbManager = UsbConnectionManager(this).apply { register() }

        val player = HiResOfflinePlayer(this, Looper.getMainLooper(), usbManager)
        mediaSession = MediaSession.Builder(this, player)
            .setCallback(sessionCallback)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        usbManager.unregister()
        super.onDestroy()
    }
}
