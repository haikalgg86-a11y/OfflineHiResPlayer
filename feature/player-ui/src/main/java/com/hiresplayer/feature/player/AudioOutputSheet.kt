package com.hiresplayer.feature.player

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hiresplayer.core.model.AudioPipelineInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioOutputSheet(
    pipeline: AudioPipelineInfo,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var currentVol by remember {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol)
    }

    val userPhoneName = remember {
        runCatching {
            Settings.Global.getString(context.contentResolver, "device_name")
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "${Build.MODEL} Phone"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0E1014),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Audio Output", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF171B22))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = if (pipeline.isUsbActive) Icons.Rounded.Usb else Icons.Rounded.Headphones,
                        contentDescription = null,
                        tint = Color(0xFF4ADE80),
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(userPhoneName, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "${pipeline.outputDevice.deviceName} • ${pipeline.outputDevice.route}",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp
                        )
                    }
                }

                IconButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }) {
                    Icon(Icons.Rounded.Cast, "Cast", tint = Color.White)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF171B22))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Volume", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("${(currentVol * 100).toInt()}%", color = Color(0xFF4ADE80), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.VolumeDown, null, tint = Color.White.copy(alpha = 0.7f))
                    Slider(
                        value = currentVol,
                        onValueChange = { fraction ->
                            currentVol = fraction
                            val target = (fraction * maxVol).toInt().coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color(0xFF4ADE80),
                            inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                        ),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Icon(Icons.Rounded.VolumeUp, null, tint = Color.White.copy(alpha = 0.7f))
                }
            }

            Text("AUDIO PIPELINE", color = Color(0xFF4ADE80), fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)

            PipelineSection("1. TRACK INFO") {
                PipeRow("Source", pipeline.trackInfo.source)
                PipeRow("Format", pipeline.trackInfo.format)
                PipeRow("Bit Depth", pipeline.trackInfo.bitDepth)
                PipeRow("Sample Rate", pipeline.trackInfo.sampleRate)
                PipeRow("Bitrate", pipeline.trackInfo.bitrate)
                PipeRow("PCM Data Rate", pipeline.trackInfo.pcmDataRate)
                PipeRow("Channels", pipeline.trackInfo.channels)
            }

            PipelineSection("2. DECODERS") {
                PipeRow("Decoder Name", pipeline.decoders.decoderName)
            }

            PipelineSection("3. RESAMPLER") {
                PipeRow("I/O Rate", pipeline.resampler.ioRate)
                PipeRow("Type", pipeline.resampler.type)
                PipeRow("Cutoff", pipeline.resampler.cutoff)
                PipeRow("Quality", pipeline.resampler.quality)
            }

            PipelineSection("4. DSP") {
                PipeRow("PCM Format", pipeline.dsp.pcmFormat)
                PipeRow("Sample Rate", pipeline.dsp.sampleRate)
                PipeRow("Gain", pipeline.dsp.gain)
                PipeRow("Measured", pipeline.dsp.measured)
                PipeRow("EQ Preset", pipeline.dsp.eqPreset)
                PipeRow("Stereo Expand", pipeline.dsp.stereoExpand)
                PipeRow("Buffers", pipeline.dsp.buffers)
                PipeRow("Output API", pipeline.dsp.outputApi)
                PipeRow("Bit-Exact", pipeline.dsp.bitExact)
            }

            PipelineSection("5. OUTPUT DEVICE") {
                PipeRow("Device Name", pipeline.outputDevice.deviceName)
                PipeRow("Route", pipeline.outputDevice.route)
                PipeRow("Transport", pipeline.outputDevice.transport)
                PipeRow("Direct", pipeline.outputDevice.direct)
                PipeRow("AudioTrack", pipeline.outputDevice.audioTrack)
                PipeRow("System", pipeline.outputDevice.system)
                PipeRow("Bluetooth", pipeline.outputDevice.bluetooth)
                PipeRow("Codec", pipeline.outputDevice.codec)
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PipelineSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF151920))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            color = Color(0xFF4ADE80),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        content()
    }
}

@Composable
private fun PipeRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.width(12.dp))
        Text(value, color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
    }
}
