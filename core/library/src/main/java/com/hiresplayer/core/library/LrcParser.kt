package com.hiresplayer.core.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class LyricLine(
    val timestampMs: Long,
    val text: String
)

object LrcParser {

    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{2,3}))?]""")

    suspend fun loadForAudioFile(audioFilePath: String): List<LyricLine> = withContext(Dispatchers.IO) {
        val audioFile = File(audioFilePath)
        val lrcFile = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.lrc")
        if (!lrcFile.exists() || !lrcFile.canRead()) return@withContext emptyList()

        parse(lrcFile.readText(Charsets.UTF_8))
    }

    fun parse(lrcContent: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()

        lrcContent.lineSequence().forEach { rawLine ->
            val matches = TIMESTAMP_REGEX.findAll(rawLine).toList()
            if (matches.isEmpty()) return@forEach

            val lyricText = rawLine.replace(TIMESTAMP_REGEX, "").trim()
            if (lyricText.isEmpty()) return@forEach

            matches.forEach { match ->
                val min = match.groupValues[1].toLongOrNull() ?: 0L
                val sec = match.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = match.groupValues[3]
                val ms = when (fracStr.length) {
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }

                val totalMs = (min * 60_000L) + (sec * 1_000L) + ms
                lines += LyricLine(timestampMs = totalMs, text = lyricText)
            }
        }

        return lines.sortedBy { it.timestampMs }
    }
}
