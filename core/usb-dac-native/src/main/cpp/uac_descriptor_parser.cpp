#include "uac_types.h"
#include <cstring>

namespace usbdac {

namespace {
constexpr uint8_t DESC_INTERFACE = 0x04;
constexpr uint8_t DESC_ENDPOINT = 0x05;
constexpr uint8_t DESC_CS_INTERFACE = 0x24;

constexpr uint8_t USB_CLASS_AUDIO = 0x01;
constexpr uint8_t SUBCLASS_AUDIOCONTROL = 0x01;
constexpr uint8_t SUBCLASS_AUDIOSTREAMING = 0x02;

constexpr uint8_t PROTOCOL_UAC1 = 0x00;
constexpr uint8_t PROTOCOL_UAC2 = 0x20;

constexpr uint8_t AC_FEATURE_UNIT = 0x06;
constexpr uint8_t AC_CLOCK_SOURCE_UAC2 = 0x0A;

constexpr uint8_t AS_GENERAL = 0x01;
constexpr uint8_t AS_FORMAT_TYPE = 0x02;
} // namespace

UacDeviceProfile parseUacDescriptors(const uint8_t* data, size_t length) {
    UacDeviceProfile profile;
    if (!data || length < 9) return profile;

    uint8_t currentClass = 0;
    uint8_t currentSubClass = 0;
    UacAltSetting* activeAlt = nullptr;

    size_t offset = 0;
    while (offset + 2 <= length) {
        uint8_t bLength = data[offset];
        uint8_t bDescriptorType = data[offset + 1];

        if (bLength == 0 || offset + bLength > length) break;

        if (bDescriptorType == DESC_INTERFACE && bLength >= 9) {
            uint8_t ifaceNum = data[offset + 2];
            uint8_t altSet = data[offset + 3];
            uint8_t ifaceClass = data[offset + 5];
            uint8_t ifaceSubClass = data[offset + 6];
            uint8_t ifaceProtocol = data[offset + 7];

            currentClass = ifaceClass;
            currentSubClass = ifaceSubClass;
            activeAlt = nullptr;

            if (ifaceClass == USB_CLASS_AUDIO && ifaceSubClass == SUBCLASS_AUDIOCONTROL) {
                profile.controlInterface = ifaceNum;
                if (ifaceProtocol == PROTOCOL_UAC2) {
                    profile.version = UacVersion::UAC2;
                } else if (profile.version == UacVersion::UNKNOWN && ifaceProtocol == PROTOCOL_UAC1) {
                    profile.version = UacVersion::UAC1;
                }
            } else if (ifaceClass == USB_CLASS_AUDIO && ifaceSubClass == SUBCLASS_AUDIOSTREAMING && altSet > 0) {
                UacAltSetting alt{};
                alt.interfaceNumber = ifaceNum;
                alt.altSetting = altSet;
                profile.outAltSettings.push_back(alt);
                activeAlt = &profile.outAltSettings.back();
            }
        }
        else if (bDescriptorType == DESC_CS_INTERFACE && currentClass == USB_CLASS_AUDIO && bLength >= 3) {
            uint8_t subtype = data[offset + 2];

            if (currentSubClass == SUBCLASS_AUDIOCONTROL) {
                if (subtype == AC_CLOCK_SOURCE_UAC2 && bLength >= 4 && profile.clockSourceId == 0) {
                    profile.clockSourceId = data[offset + 3];
                } else if (subtype == AC_FEATURE_UNIT && bLength >= 4 && profile.featureUnitId == 0) {
                    profile.featureUnitId = data[offset + 3];
                }
            } else if (currentSubClass == SUBCLASS_AUDIOSTREAMING && activeAlt != nullptr) {
                if (subtype == AS_GENERAL && profile.version == UacVersion::UAC2 && bLength >= 11) {
                    activeAlt->channels = data[offset + 10];
                } else if (subtype == AS_FORMAT_TYPE && bLength >= 6) {
                    uint8_t formatType = data[offset + 3];
                    if (formatType == 0x01) {
                        if (profile.version == UacVersion::UAC2 && bLength >= 6) {
                            activeAlt->subframeSize = data[offset + 4];
                            activeAlt->bitResolution = data[offset + 5];
                        } else if (profile.version == UacVersion::UAC1 && bLength >= 8) {
                            activeAlt->channels = data[offset + 4];
                            activeAlt->subframeSize = data[offset + 5];
                            activeAlt->bitResolution = data[offset + 6];
                            uint8_t samFreqType = data[offset + 7];

                            if (samFreqType == 0 && bLength >= 14) {
                                uint32_t low = data[offset + 8] | (data[offset + 9] << 8) | (data[offset + 10] << 16);
                                uint32_t high = data[offset + 11] | (data[offset + 12] << 8) | (data[offset + 13] << 16);
                                activeAlt->discreteSampleRates.push_back(low);
                                activeAlt->discreteSampleRates.push_back(high);
                            } else {
                                for (uint8_t i = 0; i < samFreqType; ++i) {
                                    size_t pos = offset + 8 + (i * 3);
                                    if (pos + 3 <= offset + bLength) {
                                        uint32_t rate = data[pos] | (data[pos + 1] << 8) | (data[pos + 2] << 16);
                                        activeAlt->discreteSampleRates.push_back(rate);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        else if (bDescriptorType == DESC_ENDPOINT && currentClass == USB_CLASS_AUDIO &&
                 currentSubClass == SUBCLASS_AUDIOSTREAMING && activeAlt != nullptr && bLength >= 7) {
            uint8_t epAddr = data[offset + 2];
            uint8_t bmAttr = data[offset + 3];
            uint16_t maxPkt = static_cast<uint16_t>(data[offset + 4] | (data[offset + 5] << 8));
            uint8_t interval = data[offset + 6];

            bool isIso = (bmAttr & 0x03) == 0x01;
            bool isOut = (epAddr & 0x80) == 0x00;

            if (isIso && isOut) {
                activeAlt->endpointAddress = epAddr;
                activeAlt->maxPacketSize = maxPkt;
                activeAlt->endpointInterval = interval;
            } else if (isIso && !isOut && ((bmAttr & 0x30) == 0x10)) {
                activeAlt->feedbackEndpoint = epAddr;
            }
        }

        offset += bLength;
    }

    std::vector<UacAltSetting> validOuts;
    for (const auto& alt : profile.outAltSettings) {
        if (alt.endpointAddress != 0 && alt.subframeSize >= 2) {
            validOuts.push_back(alt);
        }
    }
    profile.outAltSettings = std::move(validOuts);
    return profile;
}

} // namespace usbdac
