package com.hiresplayer.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import com.hiresplayer.core.model.AudioSettings
import com.hiresplayer.core.model.BitPerfectMode
import com.hiresplayer.core.model.OutputPrecision
import com.hiresplayer.core.usbdac.UsbDacNativeBridge
import com.hiresplayer.core.usbdac.UsbDacState

enum class OutputMode {
    USB_DIRECT_DRIVER,
    USB_ANDROID_NATIVE,
    AAUDIO_EXCLUSIVE,
    ANDROID_MIXER
}

data class SystemOutputSnapshot(
    val deviceName: String,
    val route: String,
    val transport: String,
    val bluetoothStatus: String,
    val codec: String
)

class AudioOutputRouter(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var usbSessionHandle: Long = 0L
    private var audioTrack: AudioTrack? = null
    private var shortScratch = ShortArray(0)
    private var floatScratch = FloatArray(0)
    private var activePrecision = OutputPrecision.FLOAT_32_BIT
    private var activeLoudnessNorm = false

    var activeMode: OutputMode = OutputMode.ANDROID_MIXER
        private set

    var lastMeasuredGainDb: Float = 0.0f
        private set

    fun open(
        dacState: UsbDacState,
        settings: AudioSettings,
        sampleRate: Int,
        channels: Int,
        bitDepth: Int
    ): Boolean {
        close()
        activePrecision = settings.outputPrecision
        activeLoudnessNorm = settings.loudnessNormalization

        val wantsDirectUsb = settings.preferUsbDac &&
            (settings.bitPerfectMode == BitPerfectMode.USB_DAC_DIRECT ||
                settings.bitPerfectMode == BitPerfectMode.USB_DAC_NATIVE)

        if (wantsDirectUsb && dacState is UsbDacState.Ready) {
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
                    activeMode = if (settings.bitPerfectMode == BitPerfectMode.USB_DAC_DIRECT) {
                        OutputMode.USB_DIRECT_DRIVER
                    } else {
                        OutputMode.USB_ANDROID_NATIVE
                    }
                    return true
                } else {
                    UsbDacNativeBridge.nativeDestroySession(handle)
                }
            }
        }

        // Fallback AudioTrack with safe 16-bit fallback if Float or high sample rate is rejected
        val track = createSafeAudioTrack(sampleRate, channels, settings.outputPrecision)
            ?: createSafeAudioTrack(sampleRate.coerceAtMost(48000), channels, OutputPrecision.PCM_16_BIT)
            ?: return false

        track.play()
        audioTrack = track
        activeMode = when (settings.bitPerfectMode) {
            BitPerfectMode.BUILT_IN_AAUDIO_EXCLUSIVE -> OutputMode.AAUDIO_EXCLUSIVE
            else -> OutputMode.ANDROID_MIXER
        }
        return true
    }

    private fun createSafeAudioTrack(
        sampleRate: Int,
        channels: Int,
        precision: OutputPrecision
    ): AudioTrack? = runCatching {
        val channelMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val encoding = if (precision == OutputPrecision.FLOAT_32_BIT) {
            AudioFormat.ENCODING_PCM_FLOAT
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }

        val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
        if (minBuf <= 0) return null
        val bufSize = maxOf(minBuf * 2, 16384)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(channelMask)
            .setEncoding(encoding)
            .build()

        activePrecision = precision

        val track = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } else {
            AudioTrack(attrs, format, bufSize, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE)
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            null
        } else {
            track
        }
    }.getOrNull()

    fun writePcmInt32(pcm: IntArray, sampleCount: Int) {
        if ((activeMode == OutputMode.USB_DIRECT_DRIVER || activeMode == OutputMode.USB_ANDROID_NATIVE) &&
            usbSessionHandle != 0L
        ) {
            lastMeasuredGainDb = 0.0f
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
            return
        }

        val track = audioTrack ?: return
        val gain = if (activeLoudnessNorm) computeNormalizationGain(pcm, sampleCount) else 1.0f

        if (activePrecision == OutputPrecision.FLOAT_32_BIT) {
            if (floatScratch.size < sampleCount) floatScratch = FloatArray(sampleCount)
            val invMax = 1.0f / 2147483648.0f
            for (i in 0 until sampleCount) {
                floatScratch[i] = (pcm[i] * invMax * gain).coerceIn(-1.0f, 1.0f)
            }
            track.write(floatScratch, 0, sampleCount, AudioTrack.WRITE_BLOCKING)
        } else {
            if (shortScratch.size < sampleCount) shortScratch = ShortArray(sampleCount)
            for (i in 0 until sampleCount) {
                val scaled = ((pcm[i] shr 16) * gain).toInt().coerceIn(-32768, 32767)
                shortScratch[i] = scaled.toShort()
            }
            track.write(shortScratch, 0, sampleCount, AudioTrack.WRITE_BLOCKING)
        }
    }

    private fun computeNormalizationGain(pcm: IntArray, sampleCount: Int): Float {
        if (sampleCount <= 0) return 1.0f
        var sumSq = 0.0
        val invMax = 1.0 / 2147483648.0
        var step = 0
        while (step < sampleCount) {
            val s = pcm[step] * invMax
            sumSq += s * s
            step += 4
        }
        val count = (sampleCount / 4).coerceAtLeast(1)
        val rms = kotlin.math.sqrt(sumSq / count).toFloat().coerceAtLeast(0.001f)
        val targetRms = 0.18f
        val gain = (targetRms / rms).coerceIn(0.35f, 2.2f)
        lastMeasuredGainDb = (20.0 * kotlin.math.log10(gain.toDouble())).toFloat()
        return gain
    }

    fun inspectSystemOutput(dacState: UsbDacState): SystemOutputSnapshot {
        if (dacState is UsbDacState.Ready &&
            (activeMode == OutputMode.USB_DIRECT_DRIVER || activeMode == OutputMode.USB_ANDROID_NATIVE)
        ) {
            return SystemOutputSnapshot(
                deviceName = dacState.deviceName,
                route = "USB Host Audio (Direct)",
                transport = "USB Isochronous (usbfs)",
                bluetoothStatus = "Bypassed",
                codec = "Raw PCM Bit-Exact"
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val usb = devices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && it.type == AudioDeviceInfo.TYPE_USB_HEADSET)
            }
            if (usb != null) {
                return SystemOutputSnapshot(
                    deviceName = usb.productName?.toString() ?: "USB Audio Device",
                    route = "USB Audio (System)",
                    transport = "USB",
                    bluetoothStatus = "Disconnected",
                    codec = "PCM"
                )
            }

            val bt = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            if (bt != null) {
                return SystemOutputSnapshot(
                    deviceName = bt.productName?.toString() ?: "Bluetooth Audio",
                    route = "Bluetooth A2DP",
                    transport = "Bluetooth",
                    bluetoothStatus = "Connected (${bt.productName})",
                    codec = "A2DP (SBC/AAC/LDAC)"
                )
            }

            val wired = devices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
            }
            if (wired != null) {
                return SystemOutputSnapshot(
                    deviceName = "Wired Headphones / IEM",
                    route = "3.5mm Headphone Jack",
                    transport = "Analog Line Out",
                    bluetoothStatus = "Disconnected",
                    codec = "Internal DAC PCM"
                )
            }
        }

        return SystemOutputSnapshot(
            deviceName = "${Build.MODEL} Speaker",
            route = "Built-in Speaker",
            transport = "Internal",
            bluetoothStatus = "Disconnected",
            codec = "Internal DAC PCM"
        )
    }

    fun flush() {
        if ((activeMode == OutputMode.USB_DIRECT_DRIVER || activeMode == OutputMode.USB_ANDROID_NATIVE) &&
            usbSessionHandle != 0L
        ) {
            UsbDacNativeBridge.nativeFlush(usbSessionHandle)
        } else {
            runCatching {
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.play()
            }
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
