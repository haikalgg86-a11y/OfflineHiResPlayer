#pragma once

#include <cstdint>
#include <vector>

namespace usbdac {

enum class UacVersion : uint8_t {
    UNKNOWN = 0,
    UAC1 = 1,
    UAC2 = 2
};

struct UacAltSetting {
    uint8_t interfaceNumber = 0;
    uint8_t altSetting = 0;
    uint8_t channels = 2;
    uint8_t subframeSize = 0;
    uint8_t bitResolution = 0;
    uint8_t endpointAddress = 0;
    uint16_t maxPacketSize = 0;
    uint8_t endpointInterval = 1;
    uint8_t feedbackEndpoint = 0;
    std::vector<uint32_t> discreteSampleRates;
};

struct UacDeviceProfile {
    UacVersion version = UacVersion::UNKNOWN;
    uint8_t controlInterface = 0;
    uint8_t clockSourceId = 0;
    uint8_t featureUnitId = 0;
    std::vector<UacAltSetting> outAltSettings;
};

UacDeviceProfile parseUacDescriptors(const uint8_t* data, size_t length);
size_t packPcmFromInt32(const int32_t* src, size_t sampleCount, uint8_t* dst, uint8_t subframeSize);

} // namespace usbdac
