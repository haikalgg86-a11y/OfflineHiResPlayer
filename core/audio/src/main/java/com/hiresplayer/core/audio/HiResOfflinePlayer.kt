package com.hiresplayer.core.audio

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.hiresplayer.core.decoder.OfflineDecoderBridge
import com.hiresplayer.core.library.SettingsRepository
import com.hiresplayer.core.model.*
import com.hiresplayer.core.usbdac.UsbConnectionManager
import com.hiresplayer.core.usbdac.UsbDacState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@UnstableApi
class HiResOfflinePlayer(
    private val appContext: Context,
    looper: Looper,
    private val usbManager: UsbConnectionManager
) : SimpleBasePlayer(looper) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val router = AudioOutputRouter(appContext)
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
        SettingsRepository.init(appContext)

        scope.launch {
            combine(usbManager.state, SettingsRepository.settings) { dac, settings ->
                dac to settings
            }.collect { (dacState, settings) ->
                if (decoderHandle != 0L) {
                    router.open(dacState, settings, currentSampleRate, currentChannels, currentBitDepth)
                    publishPipelineTelemetry(dacState, settings)
                } else {
                    publishIdleTelemetry(dacState)
                }
            }
        }
    }

    override fun getState(): State {
        val commands = Player.Commands.Builder()
            .addAll(
                COMMAND_PLAY_PAUSE,
                COMMAND_PREPARE,
                COMMAND_STOP,
                COMMAND_SET_MEDIA_ITEM,
                COMMAND_CHANGE_MEDIA_ITEMS,
                COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                COMMAND_SEEK_TO_MEDIA_ITEM,
                COMMAND_SEEK_TO_NEXT,
                COMMAND_SEEK_TO_PREVIOUS,
                COMMAND_GET_CURRENT_MEDIA_ITEM,
                COMMAND_GET_METADATA,
                COMMAND_GET_TIMELINE
            )
            .build()

        val items = currentItems.mapIndexed { idx, item ->
            MediaItemData.Builder(idx)
                .setMediaItem(item)
                .setDurationUs(if (idx == currentIndex && durationMs > 0) durationMs * 1000L else androidx.media3.common.C.TIME_UNSET)
                .build()
        }

        return State.Builder()
            .setAvailableCommands(commands)
            .setPlayWhenReady(isPlayingFlag.get(), PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (currentItems.isEmpty()) STATE_IDLE else STATE_READY)
            .setPlaylist(items)
            .setCurrentMediaItemIndex(if (currentItems.isEmpty()) 0 else currentIndex)
            .setContentPositionMs(positionMs)
            .build()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        if (decoderHandle == 0L && currentIndex in currentItems.indices) {
            loadMediaItem(currentItems[currentIndex])
        }
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        isPlayingFlag.set(false)
        stopDecodeLoop()
        router.flush()
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetMediaItems(
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): ListenableFuture<*> {
        currentItems = mediaItems.toList()
        currentIndex = if (currentItems.isEmpty()) 0 else startIndex.coerceIn(0, currentItems.lastIndex)
        if (currentIndex in currentItems.indices) {
            loadMediaItem(currentItems[currentIndex])
            if (isPlayingFlag.get()) startDecodeLoop()
        }
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        isPlayingFlag.set(playWhenReady)
        if (playWhenReady) {
            if (decoderHandle == 0L && currentIndex in currentItems.indices) {
                loadMediaItem(currentItems[currentIndex])
            }
            startDecodeLoop()
        } else {
            stopDecodeLoop()
        }
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (mediaItemIndex != currentIndex && mediaItemIndex in currentItems.indices) {
            currentIndex = mediaItemIndex
            loadMediaItem(currentItems[currentIndex])
            if (isPlayingFlag.get()) startDecodeLoop()
        } else if (decoderHandle != 0L) {
            val clamped = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
            OfflineDecoderBridge.nativeSeekMs(decoderHandle, clamped)
            router.flush()
            this.positionMs = clamped
            AudioTelemetryHolder.updatePosition(clamped)
        }
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    private fun loadMediaItem(item: MediaItem) {
        stopDecodeLoop()
        if (decoderHandle != 0L) {
            OfflineDecoderBridge.nativeClose(decoderHandle)
            decoderHandle = 0L
        }

        val extras = item.mediaMetadata.extras
        val filePath = extras?.getString("file_path") ?: item.localConfiguration?.uri?.path
        val contentUriStr = extras?.getString("content_uri")
        val contentUri = when {
            !contentUriStr.isNullOrBlank() -> Uri.parse(contentUriStr)
            item.localConfiguration?.uri != null -> item.localConfiguration?.uri
            else -> null
        }

        currentTrackPath = filePath ?: contentUri?.toString() ?: ""
        val ext = (filePath ?: contentUri?.lastPathSegment ?: "flac")
            .substringAfterLast('.', "flac")
            .lowercase()

        // 1. Try Scoped Storage ContentResolver ParcelFileDescriptor first (universal API 21..36)
        var handle = 0L
        if (contentUri != null && contentUri.scheme == "content") {
            runCatching {
                appContext.contentResolver.openFileDescriptor(contentUri, "r")?.use { pfd ->
                    handle = OfflineDecoderBridge.nativeOpenFd(pfd.detachFd(), ext)
                }
            }
        }

        // 2. Fallback to direct file path
        if (handle == 0L && !filePath.isNullOrBlank()) {
            handle = OfflineDecoderBridge.nativeOpen(filePath)
        }

        if (handle == 0L) {
            AudioTelemetryHolder.reportError("Gagal membuka file audio ($ext). Pastikan izin storage aktif.")
            return
        }

        AudioTelemetryHolder.reportError(null)
        decoderHandle = handle

        val meta = OfflineDecoderBridge.nativeGetMetadata(decoderHandle)
        currentSampleRate = meta[0].toInt().coerceAtLeast(8000)
        currentChannels = meta[1].toInt().coerceAtLeast(1)
        currentBitDepth = meta[2].toInt().coerceAtLeast(16)
        durationMs = meta[3]
        positionMs = 0L
        AudioTelemetryHolder.updatePosition(0L)

        val dacState = usbManager.state.value
        val settings = SettingsRepository.settings.value
        val opened = router.open(dacState, settings, currentSampleRate, currentChannels, currentBitDepth)
        if (!opened) {
            AudioTelemetryHolder.reportError("Gagal membuka output audio untuk ${currentSampleRate}Hz.")
        }
        publishPipelineTelemetry(dacState, settings)
    }

    private fun publishIdleTelemetry(dacState: UsbDacState) {
        val sysSnap = router.inspectSystemOutput(dacState)
        val isUsb = dacState is UsbDacState.Ready
        AudioTelemetryHolder.update(
            AudioPipelineInfo(
                outputDevice = OutputDevicePipelineInfo(
                    deviceName = if (isUsb) (dacState as UsbDacState.Ready).deviceName else sysSnap.deviceName,
                    route = if (isUsb) "USB Host Audio (Ready)" else sysSnap.route,
                    transport = sysSnap.transport,
                    direct = if (isUsb) "Ready" else "No",
                    audioTrack = "Idle",
                    system = if (isUsb) "Bypass Ready" else "Android Mixer",
                    bluetooth = sysSnap.bluetoothStatus,
                    codec = sysSnap.codec
                ),
                shortBadge = if (isUsb) "USB DAC Ready" else "Standby",
                isUsbActive = isUsb
            )
        )
    }

    private fun publishPipelineTelemetry(dacState: UsbDacState, settings: AudioSettings) {
        val path = currentTrackPath ?: ""
        val ext = path.substringAfterLast('.', "PCM").uppercase()
        val fileBytes = runCatching { File(path).length() }.getOrDefault(0L)
        val bitrateKbps = if (durationMs > 0 && fileBytes > 0) {
            ((fileBytes * 8L) / durationMs).toInt()
        } else 0
        val pcmDataRateKbps = (currentSampleRate.toLong() * currentBitDepth * currentChannels) / 1000L

        val isUsbDirect = router.activeMode == OutputMode.USB_DIRECT_DRIVER ||
            router.activeMode == OutputMode.USB_ANDROID_NATIVE

        val decoderName = when (ext) {
            "FLAC" -> "dr_flac (Native C++20)"
            "WAV" -> "dr_wav (Native C++20)"
            "MP3" -> "dr_mp3 (Native C++20)"
            else -> "Native PCM Decoder"
        }

        val srKhz = String.format("%.1f kHz", currentSampleRate / 1000.0)
        val sysSnap = router.inspectSystemOutput(dacState)

        val outputApiName = when (router.activeMode) {
            OutputMode.USB_DIRECT_DRIVER -> "USB Direct Driver (usbfs)"
            OutputMode.USB_ANDROID_NATIVE -> "USB DAC Native (Direct)"
            OutputMode.AAUDIO_EXCLUSIVE -> "AAudio Exclusive (Fallback AT)"
            OutputMode.ANDROID_MIXER -> "Android AudioTrack"
        }

        val pipeline = AudioPipelineInfo(
            trackInfo = TrackPipelineInfo(
                source = "Local File (${File(path).name})",
                format = ext,
                bitDepth = "${currentBitDepth}-bit",
                sampleRate = srKhz,
                bitrate = if (bitrateKbps > 0) "$bitrateKbps kbps" else "Lossless",
                pcmDataRate = "$pcmDataRateKbps kbps",
                channels = if (currentChannels == 2) "2 (Stereo)" else "$currentChannels ch"
            ),
            decoders = DecoderPipelineInfo(decoderName = decoderName),
            resampler = ResamplerPipelineInfo(
                ioRate = "$srKhz -> $srKhz",
                type = if (isUsbDirect) "Bypassed (Native Clock)" else "System / None",
                cutoff = if (isUsbDirect) "N/A" else "95.0%",
                quality = if (isUsbDirect) "Bit-Exact" else "High"
            ),
            dsp = DspPipelineInfo(
                pcmFormat = if (isUsbDirect) "${currentBitDepth}-bit Integer" else settings.outputPrecision.label,
                sampleRate = srKhz,
                gain = if (settings.loudnessNormalization && !isUsbDirect) {
                    String.format("%+.1f dB", router.lastMeasuredGainDb)
                } else "0.0 dB",
                measured = if (settings.loudnessNormalization) "Target -14.9 LUFS (Active)" else "Off",
                eqPreset = "Flat (Bypass)",
                stereoExpand = "Off",
                buffers = if (isUsbDirect) "4 URB x 8 pkts (Lock-Free)" else "2 x 2048 frames",
                outputApi = outputApiName,
                bitExact = if (isUsbDirect) "Yes" else "No"
            ),
            outputDevice = OutputDevicePipelineInfo(
                deviceName = sysSnap.deviceName,
                route = sysSnap.route,
                transport = sysSnap.transport,
                direct = if (isUsbDirect) "Yes (Exclusive)" else "No",
                audioTrack = if (isUsbDirect) "Bypassed" else "Active (${settings.outputPrecision.label})",
                system = if (isUsbDirect) "Bypassed (AudioFlinger Off)" else "Android Mixer",
                bluetooth = sysSnap.bluetoothStatus,
                codec = sysSnap.codec
            ),
            shortBadge = "$ext • ${currentBitDepth}-bit / $srKhz",
            isUsbActive = isUsbDirect
        )

        AudioTelemetryHolder.update(pipeline)
    }

    private fun startDecodeLoop() {
        if (decodeJob?.isActive == true || decoderHandle == 0L) return
        decodeJob = scope.launch {
            val sampleRate = currentSampleRate.coerceAtLeast(1)
            val channels = currentChannels.coerceAtLeast(1)
            val framesPerChunk = 2048
            val pcmBuffer = IntArray(framesPerChunk * channels)
            var lastUiPush = 0L

            while (isActive && isPlayingFlag.get()) {
                val handle = decoderHandle
                if (handle == 0L) break

                val framesRead = OfflineDecoderBridge.nativeReadPcmInt32(handle, pcmBuffer, framesPerChunk)
                if (framesRead <= 0) {
                    if (currentIndex + 1 < currentItems.size) {
                        currentIndex += 1
                        loadMediaItem(currentItems[currentIndex])
                        withContext(Dispatchers.Main) { invalidateState() }
                        continue
                    }
                    isPlayingFlag.set(false)
                    withContext(Dispatchers.Main) { invalidateState() }
                    break
                }
                router.writePcmInt32(pcmBuffer, framesRead * channels)
                positionMs += (framesRead * 1000L) / sampleRate

                val now = System.currentTimeMillis()
                if (now - lastUiPush >= 200L) {
                    AudioTelemetryHolder.updatePosition(positionMs)
                    lastUiPush = now
                }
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
        AudioTelemetryHolder.update(AudioPipelineInfo())
        if (decoderHandle != 0L) {
            OfflineDecoderBridge.nativeClose(decoderHandle)
            decoderHandle = 0L
        }
        scope.cancel()
        return Futures.immediateVoidFuture()
    }
}
