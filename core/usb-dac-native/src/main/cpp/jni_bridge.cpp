#include <jni.h>
#include "uac_types.h"
#include "lock_free_ring_buffer.h"
#include "usbfs_iso_engine.h"
#include <memory>

namespace {
struct NativeSession {
    usbdac::UacDeviceProfile profile;
    usbdac::LockFreePcmRingBuffer ringBuffer;
    std::unique_ptr<usbdac::UsbfsIsoEngine> engine;
    uint8_t activeChannels = 2;
};
} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_hiresplayer_core_usbdac_UsbDacNativeBridge_nativeCreateSession(
    JNIEnv* env, jobject, jbyteArray rawDescriptors
) {
    jsize len = env->GetArrayLength(rawDescriptors);
    jbyte* bytes = env->GetByteArrayElements(rawDescriptors, nullptr);

    auto* session = new NativeSession();
    session->profile = usbdac::parseUacDescriptors(
        reinterpret_cast<const uint8_t*>(bytes), static_cast<size_t>(len)
    );
    env->ReleaseByteArrayElements(rawDescriptors, bytes, JNI_ABORT);

    if (session->profile.outAltSettings.empty()) {
        delete session;
        return 0L;
    }
    return reinterpret_cast<jlong>(session);
}

JNIEXPORT jboolean JNICALL
Java_com_hiresplayer_core_usbdac_UsbDacNativeBridge_nativeStart(
    JNIEnv*, jobject, jlong handle, jint usbFd, jint sampleRate, jint preferredBitDepth
) {
    auto* session = reinterpret_cast<NativeSession*>(handle);
    if (!session || session->profile.outAltSettings.empty()) return JNI_FALSE;

    const usbdac::UacAltSetting* selected = &session->profile.outAltSettings.front();
    for (const auto& alt : session->profile.outAltSettings) {
        if (alt.bitResolution == preferredBitDepth) {
            selected = &alt;
            break;
        }
        if (alt.bitResolution > selected->bitResolution) {
            selected = &alt;
        }
    }

    session->activeChannels = selected->channels;
    session->ringBuffer.clear();
    session->engine = std::make_unique<usbdac::UsbfsIsoEngine>();

    bool ok = session->engine->start(
        usbFd,
        session->profile,
        *selected,
        static_cast<uint32_t>(sampleRate),
        [session](int32_t* outBuf, size_t frameCount) -> size_t {
            size_t samplesRead = session->ringBuffer.read(outBuf, frameCount * session->activeChannels);
            return samplesRead / session->activeChannels;
        }
    );

    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_hiresplayer_core_usbdac_UsbDacNativeBridge_nativeWritePcm(
    JNIEnv* env, jobject, jlong handle, jintArray pcmInt32, jint sampleCount
) {
    auto* session = reinterpret_cast<NativeSession*>(handle);
    if (!session) return 0;

    jint* ptr = env->GetIntArrayElements(pcmInt32, nullptr);
    size_t written = session->ringBuffer.write(reinterpret_cast<const int32_t*>(ptr), static_cast<size_t>(sampleCount));
    env->ReleaseIntArrayElements(pcmInt32, ptr, JNI_ABORT);

    return static_cast<jint>(written);
}

JNIEXPORT void JNICALL
Java_com_hiresplayer_core_usbdac_UsbDacNativeBridge_nativeFlush(
    JNIEnv*, jobject, jlong handle
) {
    auto* session = reinterpret_cast<NativeSession*>(handle);
    if (session) session->ringBuffer.clear();
}

JNIEXPORT void JNICALL
Java_com_hiresplayer_core_usbdac_UsbDacNativeBridge_nativeDestroySession(
    JNIEnv*, jobject, jlong handle
) {
    auto* session = reinterpret_cast<NativeSession*>(handle);
    if (session) {
        if (session->engine) session->engine->stop();
        delete session;
    }
}

} // extern "C"
