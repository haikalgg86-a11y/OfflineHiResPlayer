package com.hiresplayer.core.model

import android.net.Uri

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val filePath: String,
    val fileSizeBytes: Long,
    val contentUri: Uri,
    val albumArtUri: Uri
) {
    val formatTag: String
        get() = filePath.substringAfterLast('.', "PCM").uppercase()

    val folderName: String
        get() = filePath.substringBeforeLast('/').substringAfterLast('/').ifBlank { "Internal Storage" }
}

data class UserPlaylist(
    val id: String,
    val name: String,
    val trackIds: List<Long>
)

enum class OutputPrecision(val label: String) {
    PCM_16_BIT("16-bit PCM"),
    FLOAT_32_BIT("32-bit Float")
}

enum class BitPerfectMode(val title: String, val description: String) {
    OFF(
        title = "Off",
        description = "Audio goes through Android Mixer and Offline HiRes Player effects."
    ),
    USB_DAC_DIRECT(
        title = "USB DAC (direct driver)",
        description = "Offline HiRes Player drives the DAC itself, on any Android version, and sets its volume on the DAC. Asks for USB permission. Can be much louder than normal output."
    ),
    BUILT_IN_AAUDIO_EXCLUSIVE(
        title = "Built-in DAC (AAudio exclusive)",
        description = "For music players with their own DAC, opens the headphone or line output exclusively at each track's own rate. Not every device grants exclusive mode."
    ),
    USB_DAC_NATIVE(
        title = "USB DAC (Android native)",
        description = "Android all versions open the DAC at each track's own rate and bit depth, without mixing or resampling."
    )
}

data class AudioSettings(
    val outputPrecision: OutputPrecision = OutputPrecision.FLOAT_32_BIT,
    val preferUsbDac: Boolean = true,
    val bitPerfectMode: BitPerfectMode = BitPerfectMode.USB_DAC_DIRECT,
    val loudnessNormalization: Boolean = false
)

data class TrackPipelineInfo(
    val source: String = "Local Storage",
    val format: String = "PCM",
    val bitDepth: String = "16-bit",
    val sampleRate: String = "48.0 kHz",
    val bitrate: String = "—",
    val pcmDataRate: String = "1536 kbps",
    val channels: String = "2 (Stereo)"
)

data class DecoderPipelineInfo(
    val decoderName: String = "Native dr_libs"
)

data class ResamplerPipelineInfo(
    val ioRate: String = "48.0 kHz -> 48.0 kHz (Bypass)",
    val type: String = "None (Bit-Exact)",
    val cutoff: String = "N/A",
    val quality: String = "Native"
)

data class DspPipelineInfo(
    val pcmFormat: String = "32-bit Float",
    val sampleRate: String = "48.0 kHz",
    val gain: String = "0.0 dB",
    val measured: String = "Off",
    val eqPreset: String = "Flat (Bypass)",
    val stereoExpand: String = "Off",
    val buffers: String = "4 x 2048 frames",
    val outputApi: String = "AudioTrack",
    val bitExact: String = "No"
)

data class OutputDevicePipelineInfo(
    val deviceName: String = "Phone Speaker",
    val route: String = "Internal Speaker",
    val transport: String = "Internal",
    val direct: String = "No",
    val audioTrack: String = "Active",
    val system: String = "Android Mixer",
    val bluetooth: String = "Disconnected",
    val codec: String = "PCM"
)

data class AudioPipelineInfo(
    val trackInfo: TrackPipelineInfo = TrackPipelineInfo(),
    val decoders: DecoderPipelineInfo = DecoderPipelineInfo(),
    val resampler: ResamplerPipelineInfo = ResamplerPipelineInfo(),
    val dsp: DspPipelineInfo = DspPipelineInfo(),
    val outputDevice: OutputDevicePipelineInfo = OutputDevicePipelineInfo(),
    val shortBadge: String = "PCM • 16-bit / 48.0 kHz",
    val isUsbActive: Boolean = false
)
