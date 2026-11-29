package com.hiresplayer.core.audio

import com.hiresplayer.core.model.AudioPipelineInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AudioTelemetryHolder {
    private val _pipelineInfo = MutableStateFlow(AudioPipelineInfo())
    val pipelineInfo: StateFlow<AudioPipelineInfo> = _pipelineInfo.asStateFlow()

    private val _sleepTimerRemainingMs = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingMs: StateFlow<Long?> = _sleepTimerRemainingMs.asStateFlow()

    fun update(info: AudioPipelineInfo) {
        _pipelineInfo.value = info
    }

    fun updateSleepTimer(remainingMs: Long?) {
        _sleepTimerRemainingMs.value = remainingMs
    }
}
