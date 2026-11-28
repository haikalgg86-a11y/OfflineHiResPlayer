#pragma once

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <vector>

namespace usbdac {

class LockFreePcmRingBuffer {
public:
    explicit LockFreePcmRingBuffer(size_t capacityPowerOfTwo = 1 << 18)
        : buffer_(capacityPowerOfTwo), mask_(capacityPowerOfTwo - 1) {}

    size_t write(const int32_t* data, size_t sampleCount) {
        const size_t w = writeIndex_.load(std::memory_order_relaxed);
        const size_t r = readIndex_.load(std::memory_order_acquire);

        const size_t available = capacity() - (w - r);
        const size_t toWrite = (sampleCount < available) ? sampleCount : available;
        if (toWrite == 0) return 0;

        const size_t writePos = w & mask_;
        const size_t firstChunk = capacity() - writePos;

        if (toWrite <= firstChunk) {
            std::memcpy(&buffer_[writePos], data, toWrite * sizeof(int32_t));
        } else {
            std::memcpy(&buffer_[writePos], data, firstChunk * sizeof(int32_t));
            std::memcpy(&buffer_[0], data + firstChunk, (toWrite - firstChunk) * sizeof(int32_t));
        }

        writeIndex_.store(w + toWrite, std::memory_order_release);
        return toWrite;
    }

    size_t read(int32_t* outData, size_t sampleCount) {
        const size_t r = readIndex_.load(std::memory_order_relaxed);
        const size_t w = writeIndex_.load(std::memory_order_acquire);

        const size_t available = w - r;
        const size_t toRead = (sampleCount < available) ? sampleCount : available;
        if (toRead == 0) return 0;

        const size_t readPos = r & mask_;
        const size_t firstChunk = capacity() - readPos;

        if (toRead <= firstChunk) {
            std::memcpy(outData, &buffer_[readPos], toRead * sizeof(int32_t));
        } else {
            std::memcpy(outData, &buffer_[readPos], firstChunk * sizeof(int32_t));
            std::memcpy(outData + firstChunk, &buffer_[0], (toRead - firstChunk) * sizeof(int32_t));
        }

        readIndex_.store(r + toRead, std::memory_order_release);
        return toRead;
    }

    void clear() {
        readIndex_.store(writeIndex_.load(std::memory_order_acquire), std::memory_order_release);
    }

    size_t capacity() const { return buffer_.size(); }

private:
    std::vector<int32_t> buffer_;
    const size_t mask_;
    alignas(64) std::atomic<size_t> writeIndex_{0};
    alignas(64) std::atomic<size_t> readIndex_{0};
};

} // namespace usbdac
