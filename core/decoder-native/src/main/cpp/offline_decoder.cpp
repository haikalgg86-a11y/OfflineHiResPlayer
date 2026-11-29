#define DR_FLAC_IMPLEMENTATION
#define DR_WAV_IMPLEMENTATION
#define DR_MP3_IMPLEMENTATION

#include "third_party/dr_flac.h"
#include "third_party/dr_wav.h"
#include "third_party/dr_mp3.h"

#include <jni.h>
#include <cstdio>
#include <cctype>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>
#include <unistd.h>

namespace {

enum class CodecType { NONE, FLAC, WAV, MP3 };

struct DecoderHandle {
    CodecType type = CodecType::NONE;
    FILE* ownedFile = nullptr;
    drflac* flac = nullptr;
    drwav wav{};
    drmp3 mp3{};
    uint32_t sampleRate = 0;
    uint32_t channels = 0;
    uint32_t bitDepth = 16;
    uint64_t totalFrames = 0;

    ~DecoderHandle() {
        if (type == CodecType::FLAC && flac) drflac_close(flac);
        else if (type == CodecType::WAV) drwav_uninit(&wav);
        else if (type == CodecType::MP3) drmp3_uninit(&mp3);
        if (ownedFile) {
            std::fclose(ownedFile);
            ownedFile = nullptr;
        }
    }
};

int originToWhence(int origin) {
    if (origin == 0) return SEEK_SET;
    if (origin == 1) return SEEK_CUR;
    return SEEK_END;
}

size_t onFileRead(void* pUserData, void* pBufferOut, size_t bytesToRead) {
    auto* fp = static_cast<FILE*>(pUserData);
    return fp ? std::fread(pBufferOut, 1, bytesToRead, fp) : 0;
}

drflac_bool32 onFlacSeek(void* pUserData, int offset, drflac_seek_origin origin) {
    auto* fp = static_cast<FILE*>(pUserData);
    if (!fp) return DRFLAC_FALSE;
    return (fseeko(fp, offset, originToWhence(static_cast<int>(origin))) == 0) ? DRFLAC_TRUE : DRFLAC_FALSE;
}

drflac_bool32 onFlacTell(void* pUserData, drflac_int64* pCursor) {
    auto* fp = static_cast<FILE*>(pUserData);
    if (!fp || !pCursor) return DRFLAC_FALSE;
    off_t pos = ftello(fp);
    if (pos < 0) return DRFLAC_FALSE;
    *pCursor = static_cast<drflac_int64>(pos);
    return DRFLAC_TRUE;
}

drwav_bool32 onWavSeek(void* pUserData, int offset, drwav_seek_origin origin) {
    auto* fp = static_cast<FILE*>(pUserData);
    if (!fp) return DRWAV_FALSE;
    return (fseeko(fp, offset, originToWhence(static_cast<int>(origin))) == 0) ? DRWAV_TRUE : DRWAV_FALSE;
}

drwav_bool32 onWavTell(void* pUserData, drwav_int64* pCursor) {
    auto* fp = static_cast<FILE*>(pUserData);
    if (!fp || !pCursor) return DRWAV_FALSE;
    off_t pos = ftello(fp);
    if (pos < 0) return DRWAV_FALSE;
    *pCursor = static_cast<drwav_int64>(pos);
    return DRWAV_TRUE;
}

drmp3_bool32 onMp3Seek(void* pUserData, int offset, drmp3_seek_origin origin) {
    auto* fp = static_cast<FILE*>(pUserData);
    if (!fp) return DRMP3_FALSE;
    return (fseeko(fp, offset, originToWhence(static_cast<int>(origin))) == 0) ? DRMP3_TRUE : DRMP3_FALSE;
}

drmp3_bool32 onMp3Tell(void* pUserData, drmp3_int64* pCursor) {
    auto* fp = static_cast<FILE*>(pUserData);
    if (!fp || !pCursor) return DRMP3_FALSE;
    off_t pos = ftello(fp);
    if (pos < 0) return DRMP3_FALSE;
    *pCursor = static_cast<drmp3_int64>(pos);
    return DRMP3_TRUE;
}

std::string toLowerStr(std::string s) {
    for (char& c : s) c = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));
    return s;
}

bool endsWithIgnoreCase(const std::string& path, const char* ext) {
    size_t extLen = std::strlen(ext);
    if (path.size() < extLen) return false;
    for (size_t i = 0; i < extLen; ++i) {
        char a = static_cast<char>(std::tolower(static_cast<unsigned char>(path[path.size() - extLen + i])));
        if (a != ext[i]) return false;
    }
    return true;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_hiresplayer_core_decoder_OfflineDecoderBridge_nativeOpenFd(
    JNIEnv* env, jobject, jint fd, jstring jExt
) {
    if (fd < 0) return 0L;
    const char* cExt = env->GetStringUTFChars(jExt, nullptr);
    std::string ext = toLowerStr(cExt ? std::string(cExt) : "");
    env->ReleaseStringUTFChars(jExt, cExt);

    FILE* fp = fdopen(fd, "rb");
    if (!fp) {
        close(fd);
        return 0L;
    }

    auto* h = new DecoderHandle();
    h->ownedFile = fp;

    if (ext == "flac") {
        h->flac = drflac_open(onFileRead, onFlacSeek, onFlacTell, fp, nullptr);
        if (h->flac) {
            h->type = CodecType::FLAC;
            h->sampleRate = h->flac->sampleRate;
            h->channels = h->flac->channels;
            h->bitDepth = h->flac->bitsPerSample;
            h->totalFrames = h->flac->totalPCMFrameCount;
            return reinterpret_cast<jlong>(h);
        }
    } else if (ext == "wav") {
        if (drwav_init(&h->wav, onFileRead, onWavSeek, onWavTell, fp, nullptr)) {
            h->type = CodecType::WAV;
            h->sampleRate = h->wav.sampleRate;
            h->channels = h->wav.channels;
            h->bitDepth = h->wav.bitsPerSample;
            h->totalFrames = h->wav.totalPCMFrameCount;
            return reinterpret_cast<jlong>(h);
        }
    } else if (ext == "mp3") {
        if (drmp3_init(&h->mp3, onFileRead, onMp3Seek, onMp3Tell, nullptr, fp, nullptr)) {
            h->type = CodecType::MP3;
            h->sampleRate = h->mp3.sampleRate;
            h->channels = h->mp3.channels;
            h->bitDepth = 16;
            h->totalFrames = drmp3_get_pcm_frame_count(&h->mp3);
            return reinterpret_cast<jlong>(h);
        }
    }

    delete h;
    return 0L;
}

JNIEXPORT jlong JNICALL
Java_com_hiresplayer_core_decoder_OfflineDecoderBridge_nativeOpen(
    JNIEnv* env, jobject, jstring jPath
) {
    const char* cPath = env->GetStringUTFChars(jPath, nullptr);
    std::string path(cPath ? cPath : "");
    env->ReleaseStringUTFChars(jPath, cPath);

    auto* h = new DecoderHandle();

    if (endsWithIgnoreCase(path, ".flac")) {
        h->flac = drflac_open_file(path.c_str(), nullptr);
        if (h->flac) {
            h->type = CodecType::FLAC;
            h->sampleRate = h->flac->sampleRate;
            h->channels = h->flac->channels;
            h->bitDepth = h->flac->bitsPerSample;
            h->totalFrames = h->flac->totalPCMFrameCount;
            return reinterpret_cast<jlong>(h);
        }
    } else if (endsWithIgnoreCase(path, ".wav")) {
        if (drwav_init_file(&h->wav, path.c_str(), nullptr)) {
            h->type = CodecType::WAV;
            h->sampleRate = h->wav.sampleRate;
            h->channels = h->wav.channels;
            h->bitDepth = h->wav.bitsPerSample;
            h->totalFrames = h->wav.totalPCMFrameCount;
            return reinterpret_cast<jlong>(h);
        }
    } else if (endsWithIgnoreCase(path, ".mp3")) {
        if (drmp3_init_file(&h->mp3, path.c_str(), nullptr)) {
            h->type = CodecType::MP3;
            h->sampleRate = h->mp3.sampleRate;
            h->channels = h->mp3.channels;
            h->bitDepth = 16;
            h->totalFrames = drmp3_get_pcm_frame_count(&h->mp3);
            return reinterpret_cast<jlong>(h);
        }
    }

    delete h;
    return 0L;
}

JNIEXPORT jlongArray JNICALL
Java_com_hiresplayer_core_decoder_OfflineDecoderBridge_nativeGetMetadata(
    JNIEnv* env, jobject, jlong handle
) {
    auto* h = reinterpret_cast<DecoderHandle*>(handle);
    jlongArray out = env->NewLongArray(4);
    if (!h) return out;

    jlong durationMs = (h->sampleRate > 0) ? static_cast<jlong>((h->totalFrames * 1000ULL) / h->sampleRate) : 0;
    jlong meta[4] = { h->sampleRate, h->channels, h->bitDepth, durationMs };
    env->SetLongArrayRegion(out, 0, 4, meta);
    return out;
}

JNIEXPORT jint JNICALL
Java_com_hiresplayer_core_decoder_OfflineDecoderBridge_nativeReadPcmInt32(
    JNIEnv* env, jobject, jlong handle, jintArray outBuffer, jint maxFrames
) {
    auto* h = reinterpret_cast<DecoderHandle*>(handle);
    if (!h || maxFrames <= 0) return 0;

    jint* dst = env->GetIntArrayElements(outBuffer, nullptr);
    drflac_uint64 framesRead = 0;

    if (h->type == CodecType::FLAC) {
        framesRead = drflac_read_pcm_frames_s32(h->flac, static_cast<drflac_uint64>(maxFrames), reinterpret_cast<drflac_int32*>(dst));
    } else if (h->type == CodecType::WAV) {
        framesRead = drwav_read_pcm_frames_s32(&h->wav, static_cast<drwav_uint64>(maxFrames), reinterpret_cast<drwav_int32*>(dst));
    } else if (h->type == CodecType::MP3) {
        std::vector<int16_t> tmp(static_cast<size_t>(maxFrames) * h->channels);
        framesRead = drmp3_read_pcm_frames_s16(&h->mp3, static_cast<drmp3_uint64>(maxFrames), tmp.data());
        size_t totalSamples = static_cast<size_t>(framesRead) * h->channels;
        for (size_t i = 0; i < totalSamples; ++i) {
            dst[i] = static_cast<int32_t>(tmp[i]) << 16;
        }
    }

    env->ReleaseIntArrayElements(outBuffer, dst, 0);
    return static_cast<jint>(framesRead);
}

JNIEXPORT jboolean JNICALL
Java_com_hiresplayer_core_decoder_OfflineDecoderBridge_nativeSeekMs(
    JNIEnv*, jobject, jlong handle, jlong positionMs
) {
    auto* h = reinterpret_cast<DecoderHandle*>(handle);
    if (!h || h->sampleRate == 0) return JNI_FALSE;

    uint64_t targetFrame = (static_cast<uint64_t>(positionMs) * h->sampleRate) / 1000ULL;
    bool ok = false;
    if (h->type == CodecType::FLAC) ok = drflac_seek_to_pcm_frame(h->flac, targetFrame) == DRFLAC_TRUE;
    else if (h->type == CodecType::WAV) ok = drwav_seek_to_pcm_frame(&h->wav, targetFrame) == DRWAV_TRUE;
    else if (h->type == CodecType::MP3) ok = drmp3_seek_to_pcm_frame(&h->mp3, targetFrame) == DRMP3_TRUE;

    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_hiresplayer_core_decoder_OfflineDecoderBridge_nativeClose(
    JNIEnv*, jobject, jlong handle
) {
    delete reinterpret_cast<DecoderHandle*>(handle);
}

} // extern "C"
