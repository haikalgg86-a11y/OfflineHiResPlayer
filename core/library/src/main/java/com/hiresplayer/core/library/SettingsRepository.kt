package com.hiresplayer.core.library

import android.content.Context
import com.hiresplayer.core.model.AudioSettings
import com.hiresplayer.core.model.BitPerfectMode
import com.hiresplayer.core.model.OutputPrecision
import com.hiresplayer.core.model.UserPlaylist
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

object SettingsRepository {
    private const val PREFS_NAME = "hires_audio_settings"
    private const val KEY_PRECISION = "output_precision"
    private const val KEY_PREFER_USB = "prefer_usb_dac"
    private const val KEY_BIT_PERFECT = "bit_perfect_mode"
    private const val KEY_LOUDNESS = "loudness_norm"
    private const val KEY_PLAYLISTS = "user_playlists"

    private val _settings = MutableStateFlow(AudioSettings())
    val settings: StateFlow<AudioSettings> = _settings.asStateFlow()

    private val _playlists = MutableStateFlow<List<UserPlaylist>>(emptyList())
    val playlists: StateFlow<List<UserPlaylist>> = _playlists.asStateFlow()

    private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val prefs = appContext!!.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val precision = runCatching {
            OutputPrecision.valueOf(prefs.getString(KEY_PRECISION, OutputPrecision.FLOAT_32_BIT.name)!!)
        }.getOrDefault(OutputPrecision.FLOAT_32_BIT)

        val preferUsb = prefs.getBoolean(KEY_PREFER_USB, true)
        val bitPerfect = runCatching {
            BitPerfectMode.valueOf(prefs.getString(KEY_BIT_PERFECT, BitPerfectMode.USB_DAC_DIRECT.name)!!)
        }.getOrDefault(BitPerfectMode.USB_DAC_DIRECT)

        val loudness = prefs.getBoolean(KEY_LOUDNESS, false)

        _settings.value = AudioSettings(
            outputPrecision = precision,
            preferUsbDac = preferUsb,
            bitPerfectMode = bitPerfect,
            loudnessNormalization = loudness
        )

        loadPlaylists(prefs.getString(KEY_PLAYLISTS, "") ?: "")
    }

    fun updateSettings(transform: (AudioSettings) -> AudioSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()?.apply {
            putString(KEY_PRECISION, updated.outputPrecision.name)
            putBoolean(KEY_PREFER_USB, updated.preferUsbDac)
            putString(KEY_BIT_PERFECT, updated.bitPerfectMode.name)
            putBoolean(KEY_LOUDNESS, updated.loudnessNormalization)
            apply()
        }
    }

    fun createPlaylist(name: String, initialTrackId: Long? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val newList = UserPlaylist(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            trackIds = if (initialTrackId != null) listOf(initialTrackId) else emptyList()
        )
        _playlists.value = _playlists.value + newList
        savePlaylists()
    }

    fun addTrackToPlaylist(playlistId: String, trackId: Long) {
        _playlists.value = _playlists.value.map { pl ->
            if (pl.id == playlistId && trackId !in pl.trackIds) {
                pl.copy(trackIds = pl.trackIds + trackId)
            } else pl
        }
        savePlaylists()
    }

    private fun loadPlaylists(raw: String) {
        if (raw.isBlank()) {
            _playlists.value = listOf(UserPlaylist("favorites", "Favorites", emptyList()))
            return
        }
        val parsed = raw.split(";;").mapNotNull { entry ->
            val parts = entry.split("::")
            if (parts.size < 2) return@mapNotNull null
            val ids = parts.getOrNull(2)?.split(",")?.mapNotNull { it.toLongOrNull() } ?: emptyList()
            UserPlaylist(parts[0], parts[1], ids)
        }
        _playlists.value = parsed.ifEmpty { listOf(UserPlaylist("favorites", "Favorites", emptyList())) }
    }

    private fun savePlaylists() {
        val serialized = _playlists.value.joinToString(";;") { pl ->
            "${pl.id}::${pl.name.replace("::", " ").replace(";;", " ")}::${pl.trackIds.joinToString(",")}"
        }
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
            ?.putString(KEY_PLAYLISTS, serialized)
            ?.apply()
    }
}
