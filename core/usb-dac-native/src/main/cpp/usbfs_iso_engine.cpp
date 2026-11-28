#include "usbfs_iso_engine.h"
#include <linux/usbdevice_fs.h>
#include <sys/ioctl.h>
#include <android/log.h>
#include <cerrno>
#include <cstring>
#include <vector>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "UsbDacEngine", __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "UsbDacEngine", __VA_ARGS__)

namespace usbdac {

bool UsbfsIsoEngine::start(
    int usbFd,
    const UacDeviceProfile& profile,
    const UacAltSetting& alt,
    uint32_t sampleRate,
    PcmFillCallback fillCallback
) {
    if (running_.load()) return false;

    fd_ = usbFd;
    profile_ = profile;
    alt_ = alt;
    sampleRate_ = sampleRate;
    fillCallback_ = std::move(fillCallback);

    if (!configureInterfaceAndRate()) {
        return false;
    }

    running_.store(true);
    workerThread_ = std::thread(&UsbfsIsoEngine::isoLoop, this);
    return true;
}

void UsbfsIsoEngine::stop() {
    if (!running_.exchange(false)) return;
    if (workerThread_.joinable()) {
        workerThread_.join();
    }
    usbdevfs_setinterface setIf{ alt_.interfaceNumber, 0 };
    ioctl(fd_, USBDEVFS_SETINTERFACE, &setIf);
}

UsbfsIsoEngine::~UsbfsIsoEngine() { stop(); }

bool UsbfsIsoEngine::configureInterfaceAndRate() {
    usbdevfs_setinterface setIf{ alt_.interfaceNumber, alt_.altSetting };
    if (ioctl(fd_, USBDEVFS_SETINTERFACE, &setIf) < 0) {
        LOGE("Gagal USBDEVFS_SETINTERFACE iface=%d alt=%d", alt_.interfaceNumber, alt_.altSetting);
        return false;
    }

    usbdevfs_ctrltransfer ctrl{};
    ctrl.timeout = 1000;

    if (profile_.version == UacVersion::UAC2 && profile_.clockSourceId != 0) {
        uint8_t rateBytes[4] = {
            static_cast<uint8_t>(sampleRate_ & 0xFF),
            static_cast<uint8_t>((sampleRate_ >> 8) & 0xFF),
            static_cast<uint8_t>((sampleRate_ >> 16) & 0xFF),
            static_cast<uint8_t>((sampleRate_ >> 24) & 0xFF)
        };
        ctrl.bRequestType = 0x21;
        ctrl.bRequest = 0x01;
        ctrl.wValue = 0x0100;
        ctrl.wIndex = static_cast<uint16_t>((profile_.clockSourceId << 8) | profile_.controlInterface);
        ctrl.wLength = 4;
        ctrl.data = rateBytes;
    } else {
        uint8_t rateBytes[3] = {
            static_cast<uint8_t>(sampleRate_ & 0xFF),
            static_cast<uint8_t>((sampleRate_ >> 8) & 0xFF),
            static_cast<uint8_t>((sampleRate_ >> 16) & 0xFF)
        };
        ctrl.bRequestType = 0x22;
        ctrl.bRequest = 0x01;
        ctrl.wValue = 0x0100;
        ctrl.wIndex = alt_.endpointAddress;
        ctrl.wLength = 3;
        ctrl.data = rateBytes;
    }

    if (ioctl(fd_, USBDEVFS_CONTROL, &ctrl) < 0) {
        LOGE("Gagal set sample rate %u Hz", sampleRate_);
        return false;
    }

    LOGI("DAC siap: UAC%d | %u Hz | %d-bit (%dB) | EP 0x%02X",
         static_cast<int>(profile_.version), sampleRate_, alt_.bitResolution,
         alt_.subframeSize, alt_.endpointAddress);
    return true;
}

void UsbfsIsoEngine::isoLoop() {
    constexpr int NUM_URBS = 4;
    constexpr int PACKETS_PER_URB = 8;

    const uint32_t packetsPerSec = (profile_.version == UacVersion::UAC2) ? 8000 : 1000;
    const size_t maxBytesPerPacket = alt_.maxPacketSize;

    std::vector<std::vector<uint8_t>> urbBuffers(NUM_URBS, std::vector<uint8_t>(PACKETS_PER_URB * maxBytesPerPacket));
    std::vector<int32_t> scratchPcm((sampleRate_ / packetsPerSec + 2) * PACKETS_PER_URB * alt_.channels);

    const size_t urbStructSize = sizeof(usbdevfs_urb) + PACKETS_PER_URB * sizeof(usbdevfs_iso_packet_desc);
    std::vector<std::vector<uint8_t>> urbStorage(NUM_URBS, std::vector<uint8_t>(urbStructSize, 0));

    uint32_t fracAccumulator = 0;

    auto prepareAndSubmit = [&](int idx) -> bool {
        auto* urb = reinterpret_cast<usbdevfs_urb*>(urbStorage[idx].data());
        uint8_t* buf = urbBuffers[idx].data();

        urb->type = USBDEVFS_URB_TYPE_ISO;
        urb->endpoint = alt_.endpointAddress;
        urb->flags = USBDEVFS_URB_ISO_ASAP;
        urb->buffer = buf;
        urb->number_of_packets = PACKETS_PER_URB;
        urb->usercontext = reinterpret_cast<void*>(static_cast<intptr_t>(idx));

        size_t totalBytes = 0;
        for (int p = 0; p < PACKETS_PER_URB; ++p) {
            uint32_t framesThisPacket = sampleRate_ / packetsPerSec;
            fracAccumulator += (sampleRate_ % packetsPerSec);
            if (fracAccumulator >= packetsPerSec) {
                framesThisPacket += 1;
                fracAccumulator -= packetsPerSec;
            }

            size_t samplesNeeded = framesThisPacket * alt_.channels;
            size_t framesRead = fillCallback_(scratchPcm.data(), framesThisPacket);
            if (framesRead < framesThisPacket) {
                std::memset(scratchPcm.data() + (framesRead * alt_.channels), 0,
                            (framesThisPacket - framesRead) * alt_.channels * sizeof(int32_t));
            }

            size_t pktBytes = packPcmFromInt32(scratchPcm.data(), samplesNeeded, buf + totalBytes, alt_.subframeSize);
            urb->iso_frame_desc[p].length = static_cast<unsigned int>(pktBytes);
            totalBytes += pktBytes;
        }

        urb->buffer_length = static_cast<int>(totalBytes);
        return ioctl(fd_, USBDEVFS_SUBMITURB, urb) == 0;
    };

    int activeUrbs = 0;
    for (int i = 0; i < NUM_URBS; ++i) {
        if (prepareAndSubmit(i)) activeUrbs++;
    }

    while (running_.load() && activeUrbs > 0) {
        usbdevfs_urb* reaped = nullptr;
        if (ioctl(fd_, USBDEVFS_REAPURB, &reaped) < 0) {
            if (errno == EINTR) continue;
            LOGE("USBDEVFS_REAPURB error: %d", errno);
            break;
        }

        int idx = static_cast<int>(reinterpret_cast<intptr_t>(reaped->usercontext));
        if (running_.load()) {
            if (!prepareAndSubmit(idx)) activeUrbs--;
        } else {
            activeUrbs--;
        }
    }

    for (int i = 0; i < NUM_URBS; ++i) {
        auto* urb = reinterpret_cast<usbdevfs_urb*>(urbStorage[i].data());
        ioctl(fd_, USBDEVFS_DISCARDURB, urb);
    }
}

} // namespace usbdac
