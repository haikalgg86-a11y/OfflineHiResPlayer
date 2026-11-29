package com.hiresplayer.core.decoder

object OfflineDecoderBridge {
    init {
        System.loadLibrary("offlinedecoder")
    }

    external fun nativeOpenFd(fd: Int, extension: String): Long
    external fun nativeOpen(filePath: String): Long
    external fun nativeGetMetadata(handle: Long): LongArray
    external fun nativeReadPcmInt32(handle: Long, outBuffer: IntArray, maxFrames: Int): Int
    external fun nativeSeekMs(handle: Long, positionMs: Long): Boolean
    external fun nativeClose(handle: Long)
}
