package com.hiresplayer.core.audio

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.hiresplayer.core.decoder.OfflineDecoderBridge
import com.hiresplayer.core.model.AudioTechInfo
import com.hiresplayer.core.usbdac.UsbConnectionManager
import com.hiresplayer.core.usbdac.UsbDacState
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean

@UnstableApi
class HiResOfflinePlayer(
    looper: Looper,
    private val usbManager: UsbConnectionManager
) : SimpleBasePlayer(looper) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val router = AudioOutputRouter()
    private val isPlayingFlag = AtomicBoolean(false)

    private var decodeJob: Job? = null
    private var decoderHandle: Long = 0L
    private var currentTrackPath: String? = null
    private var currentItems: List<MediaItem> = emptyList()
    private var currentIndex = 0
    private var durationMs = 0L
    private var positionMs = 0L

    private var currentSampleRate = 48000
    private var currentChannels = 2
    private var currentBitDepth = 16

    init {
        scope.launch {
            usbManager.state.collect { dacState ->
                if (decoderHandle != 0L) {
                    router.open(dacState, currentSampleRate, currentChannels, currentBitDepth)
                    publishTelemetry(dacState)
                }
            }
        }
    }

    override fun getState(): State {
        val commands = Player.Commands.Builder()
            .addAll(
                COMMAND_PLAY_PAUSE,
                COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                COMMAND_SET_MEDIA_ITEM,
                COMMAND_GET_CURRENT_MEDIA_ITEM,
                COMMAND_GET_METADATA
            )
            .build()

        val items = currentItems.mapIndexed { idx, item ->
            MediaItemData.Builder(idx)
                .setMediaItem(item)
                .setDurationUs(durationMs * 1000L)
                .build()
        }

        return State.Builder()
            .setAvailableCommands(commands)
            .setPlayWhenReady(isPlayingFlag.get(), PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (currentItems.isEmpty()) STATE_IDLE else STATE_READY)
            .setPlaylist(items)
            .setCurrentMediaItemIndex(currentIndex)
            .setContentPositionMs(positionMs)
            .build()
    }

    override fun handleSetMediaItems(
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): ListenableFuture<*> {
        currentItems = mediaItems.toList()
        currentIndex = startIndex.coerceIn(0, maxOf(0, currentItems.lastIndex))
        val path = currentItems.getOrNull(currentIndex)?.localConfiguration?.uri?.path
        if (path != null) {
            loadTrack(path)
        }
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        isPlayingFlag.set(playWhenReady)
        if (playWhenReady) startDecodeLoop() else stopDecodeLoop()
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (decoderHandle != 0L) {
            OfflineDecoderBridge.nativeSeekMs(decoderHandle, positionMs)
            router.flush()
            this.positionMs = positionMs
        }
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    private fun loadTrack(path: String) {
        stopDecodeLoop()
        if (decoderHandle != 0L) OfflineDecoderBridge.nativeClose(decoderHandle)

        currentTrackPath = path
        decoderHandle = OfflineDecoderBridge.nativeOpen(path)
        if (decoderHandle != 0L) {
            val meta = OfflineDecoderBridge.nativeGetMetadata(decoderHandle)
            currentSampleRate = meta[0].toInt()
            currentChannels = meta[1].toInt()
            currentBitDepth = meta[2].toInt()
            durationMs = meta[3]
            positionMs = 0L

            val dacState = usbManager.state.value
            router.open(dacState, currentSampleRate, currentChannels, currentBitDepth)
            publishTelemetry(dacState)
        }
    }

    private fun publishTelemetry(dacState: UsbDacState) {
        val codec = currentTrackPath?.substringAfterLast('.', "PCM")?.uppercase() ?: "PCM"
        val isUsb = router.activeMode == OutputMode.USB_BIT_PERFECT
        val dacName = (dacState as? UsbDacState.Ready)?.deviceName

        AudioTelemetryHolder.update(
            AudioTechInfo(
                codec = codec,
                sampleRateHz = currentSampleRate,
                bitDepth = currentBitDepth,
                channels = currentChannels,
                outputMode = if (isUsb) "USB Bit-Perfect (Direct)" else "Internal AudioTrack",
                dacName = if (isUsb) dacName else null
            )
        )
    }

    private fun startDecodeLoop() {
        if (decodeJob?.isActive == true || decoderHandle == 0L) return
        decodeJob = scope.launch {
            val sampleRate = currentSampleRate.coerceAtLeast(1)
            val channels = currentChannels.coerceAtLeast(1)
            val framesPerChunk = 2048
            val pcmBuffer = IntArray(framesPerChunk * channels)

            while (isActive && isPlayingFlag.get()) {
                val framesRead = OfflineDecoderBridge.nativeReadPcmInt32(decoderHandle, pcmBuffer, framesPerChunk)
                if (framesRead <= 0) {
                    isPlayingFlag.set(false)
                    break
                }
                router.writePcmInt32(pcmBuffer, framesRead * channels)
                positionMs += (framesRead * 1000L) / sampleRate
            }
        }
    }

    private fun stopDecodeLoop() {
        decodeJob?.cancel()
        decodeJob = null
    }

    override fun handleRelease(): ListenableFuture<*> {
        stopDecodeLoop()
        router.close()
        AudioTelemetryHolder.update(null)
        if (decoderHandle != 0L) {
            OfflineDecoderBridge.nativeClose(decoderHandle)
            decoderHandle = 0L
        }
        scope.cancel()
        return Futures.immediateVoidFuture()
    }
}
