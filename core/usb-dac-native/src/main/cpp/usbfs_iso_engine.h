#pragma once

#include "uac_types.h"
#include <atomic>
#include <functional>
#include <thread>

namespace usbdac {

class UsbfsIsoEngine {
public:
    using PcmFillCallback = std::function<size_t(int32_t* outBuffer, size_t frameCount)>;

    bool start(
        int usbFd,
        const UacDeviceProfile& profile,
        const UacAltSetting& alt,
        uint32_t sampleRate,
        PcmFillCallback fillCallback
    );

    void stop();
    ~UsbfsIsoEngine();

private:
    bool configureInterfaceAndRate();
    void isoLoop();

    int fd_ = -1;
    UacDeviceProfile profile_;
    UacAltSetting alt_;
    uint32_t sampleRate_ = 48000;
    PcmFillCallback fillCallback_;
    std::atomic<bool> running_{false};
    std::thread workerThread_;
};

} // namespace usbdac
