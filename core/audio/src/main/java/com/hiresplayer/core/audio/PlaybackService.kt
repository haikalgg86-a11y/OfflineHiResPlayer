package com.hiresplayer.core.audio

import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.hiresplayer.core.usbdac.UsbConnectionManager

@UnstableApi
class PlaybackService : MediaSessionService() {

    private lateinit var usbManager: UsbConnectionManager
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        usbManager = UsbConnectionManager(this).apply { register() }

        val player = HiResOfflinePlayer(this, Looper.getMainLooper(), usbManager)
        mediaSession = MediaSession.Builder(this, player).build()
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
