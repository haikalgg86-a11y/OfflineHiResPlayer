package com.hiresplayer.core.usbdac

object UsbDacNativeBridge {
    init {
        System.loadLibrary("usbdac")
    }

    external fun nativeCreateSession(rawDescriptors: ByteArray): Long
    external fun nativeStart(handle: Long, usbFd: Int, sampleRate: Int, preferredBitDepth: Int): Boolean
    external fun nativeWritePcm(handle: Long, pcmInt32: IntArray, sampleCount: Int): Int
    external fun nativeFlush(handle: Long)
    external fun nativeDestroySession(handle: Long)
}
