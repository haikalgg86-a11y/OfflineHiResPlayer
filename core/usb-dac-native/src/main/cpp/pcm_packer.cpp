#include "uac_types.h"

namespace usbdac {

size_t packPcmFromInt32(
    const int32_t* src,
    size_t sampleCount,
    uint8_t* dst,
    uint8_t subframeSize
) {
    size_t outBytes = 0;

    if (subframeSize == 2) {
        for (size_t i = 0; i < sampleCount; ++i) {
            int16_t s = static_cast<int16_t>(src[i] >> 16);
            dst[outBytes++] = static_cast<uint8_t>(s & 0xFF);
            dst[outBytes++] = static_cast<uint8_t>((s >> 8) & 0xFF);
        }
    } else if (subframeSize == 3) {
        for (size_t i = 0; i < sampleCount; ++i) {
            int32_t s = src[i] >> 8;
            dst[outBytes++] = static_cast<uint8_t>(s & 0xFF);
            dst[outBytes++] = static_cast<uint8_t>((s >> 8) & 0xFF);
            dst[outBytes++] = static_cast<uint8_t>((s >> 16) & 0xFF);
        }
    } else if (subframeSize == 4) {
        for (size_t i = 0; i < sampleCount; ++i) {
            int32_t s = src[i];
            dst[outBytes++] = static_cast<uint8_t>(s & 0xFF);
            dst[outBytes++] = static_cast<uint8_t>((s >> 8) & 0xFF);
            dst[outBytes++] = static_cast<uint8_t>((s >> 16) & 0xFF);
            dst[outBytes++] = static_cast<uint8_t>((s >> 24) & 0xFF);
        }
    }

    return outBytes;
}

} // namespace usbdac
