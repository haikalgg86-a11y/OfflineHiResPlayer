package com.hiresplayer.core.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.hiresplayer.core.usbdac.UsbDacNativeBridge
import com.hiresplayer.core.usbdac.UsbDacState

enum class OutputMode { USB_BIT_PERFECT, INTERNAL_AUDIOTRACK }

class AudioOutputRouter {

    private var usbSessionHandle: Long = 0L
    private var audioTrack: AudioTrack? = null
    private var shortScratch = ShortArray(0)

    var activeMode: OutputMode = OutputMode.INTERNAL_AUDIOTRACK
        private set

    fun open(
        dacState: UsbDacState,
        sampleRate: Int,
        channels: Int,
        bitDepth: Int
    ): Boolean {
        close()

        if (dacState is UsbDacState.Ready) {
            val handle = UsbDacNativeBridge.nativeCreateSession(dacState.rawDescriptors)
            if (handle != 0L) {
                val started = UsbDacNativeBridge.nativeStart(
                    handle = handle,
                    usbFd = dacState.fileDescriptor,
                    sampleRate = sampleRate,
                    preferredBitDepth = bitDepth
                )
                if (started) {
                    usbSessionHandle = handle
                    activeMode = OutputMode.USB_BIT_PERFECT
                    return true
                } else {
                    UsbDacNativeBridge.nativeDestroySession(handle)
                }
            }
        }

        val channelMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val minBufSize = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBufSize * 2, 16384))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        track.play()
        audioTrack = track
        activeMode = OutputMode.INTERNAL_AUDIOTRACK
        return true
    }

    fun writePcmInt32(pcm: IntArray, sampleCount: Int) {
        if (activeMode == OutputMode.USB_BIT_PERFECT && usbSessionHandle != 0L) {
            var offset = 0
            while (offset < sampleCount) {
                val slice = if (offset == 0) pcm else pcm.copyOfRange(offset, sampleCount)
                val written = UsbDacNativeBridge.nativeWritePcm(usbSessionHandle, slice, sampleCount - offset)
                if (written > 0) {
                    offset += written
                } else {
                    Thread.sleep(2)
                }
            }
        } else {
            val track = audioTrack ?: return
            if (shortScratch.size < sampleCount) shortScratch = ShortArray(sampleCount)
            for (i in 0 until sampleCount) {
                shortScratch[i] = (pcm[i] shr 16).toShort()
            }
            track.write(shortScratch, 0, sampleCount, AudioTrack.WRITE_BLOCKING)
        }
    }

    fun flush() {
        if (activeMode == OutputMode.USB_BIT_PERFECT && usbSessionHandle != 0L) {
            UsbDacNativeBridge.nativeFlush(usbSessionHandle)
        } else {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        }
    }

    fun close() {
        if (usbSessionHandle != 0L) {
            UsbDacNativeBridge.nativeDestroySession(usbSessionHandle)
            usbSessionHandle = 0L
        }
        audioTrack?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        audioTrack = null
    }
}
