package com.hiresplayer.core.audio

import com.hiresplayer.core.model.AudioPipelineInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AudioTelemetryHolder {
    private val _pipelineInfo = MutableStateFlow(AudioPipelineInfo())
    val pipelineInfo: StateFlow<AudioPipelineInfo> = _pipelineInfo.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    fun update(info: AudioPipelineInfo) {
        _pipelineInfo.value = info
    }

    fun updatePosition(ms: Long) {
        _positionMs.value = ms
    }

    fun reportError(message: String?) {
        _playbackError.value = message
    }
}
