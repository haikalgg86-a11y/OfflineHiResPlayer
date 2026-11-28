package com.hiresplayer.core.audio

import com.hiresplayer.core.model.AudioTechInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AudioTelemetryHolder {
    private val _techInfo = MutableStateFlow<AudioTechInfo?>(null)
    val techInfo: StateFlow<AudioTechInfo?> = _techInfo.asStateFlow()

    fun update(info: AudioTechInfo?) {
        _techInfo.value = info
    }
}
