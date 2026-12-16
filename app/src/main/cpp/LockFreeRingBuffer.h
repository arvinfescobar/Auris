#ifndef CINENCCI_LOCK_FREE_RING_BUFFER_H
#define CINENCCI_LOCK_FREE_RING_BUFFER_H

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <vector>

namespace cinencci {

/**
 * Single-Producer / Single-Consumer (SPSC) lock-free byte ring buffer.
 * Pre-allocated at stream open so the high-priority AAudio audio callback
 * performs zero allocations, zero locks, and zero blocking syscalls.
 */
class LockFreeRingBuffer {
public:
    explicit LockFreeRingBuffer(size_t capacityPowerOfTwo = (1u << 20)) {
        size_t cap = 4096u;
        while (cap < capacityPowerOfTwo) {
            cap <<= 1u;
        }
        capacity_ = cap;
        mask_ = cap - 1u;
        storage_.assign(capacity_, 0);
    }

    size_t capacity() const { return capacity_; }

    size_t availableRead() const {
        const uint64_t w = writeIndex_.load(std::memory_order_acquire);
        const uint64_t r = readIndex_.load(std::memory_order_acquire);
        return static_cast<size_t>(w >= r ? (w - r) : 0);
    }

    size_t availableWrite() const {
        const size_t used = availableRead();
        return used < capacity_ ? (capacity_ - used) : 0;
    }

    /**
     * Producer (IO decoder thread) writes up to [numBytes]. Returns bytes written.
     */
    size_t write(const uint8_t* src, size_t numBytes) {
        if (!src || numBytes == 0) return 0;

        const uint64_t r = readIndex_.load(std::memory_order_acquire);
        const uint64_t w = writeIndex_.load(std::memory_order_relaxed);
        const size_t used = static_cast<size_t>(w - r);
        const size_t freeBytes = used < capacity_ ? (capacity_ - used) : 0;
        const size_t toWrite = std::min(numBytes, freeBytes);
        if (toWrite == 0) return 0;

        const size_t start = static_cast<size_t>(w & mask_);
        const size_t firstPart = std::min(toWrite, capacity_ - start);
        std::memcpy(storage_.data() + start, src, firstPart);
        const size_t secondPart = toWrite - firstPart;
        if (secondPart > 0) {
            std::memcpy(storage_.data(), src + firstPart, secondPart);
        }

        writeIndex_.store(w + toWrite, std::memory_order_release);
        return toWrite;
    }

    /**
     * Consumer (AAudio real-time callback) reads up to [numBytes]. Returns bytes read.
     */
    size_t read(uint8_t* dst, size_t numBytes) {
        if (!dst || numBytes == 0) return 0;

        const uint64_t w = writeIndex_.load(std::memory_order_acquire);
        const uint64_t r = readIndex_.load(std::memory_order_relaxed);
        const size_t avail = static_cast<size_t>(w >= r ? (w - r) : 0);
        const size_t toRead = std::min(numBytes, avail);
        if (toRead == 0) return 0;

        const size_t start = static_cast<size_t>(r & mask_);
        const size_t firstPart = std::min(toRead, capacity_ - start);
        std::memcpy(dst, storage_.data() + start, firstPart);
        const size_t secondPart = toRead - firstPart;
        if (secondPart > 0) {
            std::memcpy(dst + firstPart, storage_.data(), secondPart);
        }

        readIndex_.store(r + toRead, std::memory_order_release);
        return toRead;
    }

    /**
     * Consumer (AAudio real-time callback) reads a frame-aligned multiple of [alignment] bytes.
     * Prevents 24-bit packed / 32-bit / 16-bit frame boundary misalignment on partial underrun.
     */
    size_t readAligned(uint8_t* dst, size_t numBytes, size_t alignment) {
        if (!dst || numBytes == 0) return 0;
        const size_t align = (alignment > 1) ? alignment : 1;

        const uint64_t w = writeIndex_.load(std::memory_order_acquire);
        const uint64_t r = readIndex_.load(std::memory_order_relaxed);
        const size_t avail = static_cast<size_t>(w >= r ? (w - r) : 0);
        size_t toRead = std::min(numBytes, avail);
        toRead -= (toRead % align);
        if (toRead == 0) return 0;

        const size_t start = static_cast<size_t>(r & mask_);
        const size_t firstPart = std::min(toRead, capacity_ - start);
        std::memcpy(dst, storage_.data() + start, firstPart);
        const size_t secondPart = toRead - firstPart;
        if (secondPart > 0) {
            std::memcpy(dst + firstPart, storage_.data(), secondPart);
        }

        readIndex_.store(r + toRead, std::memory_order_release);
        return toRead;
    }

    /**
     * Reset buffer cleanly when stream is paused or stopped (no active consumer).
     */
    void reset() {
        readIndex_.store(0, std::memory_order_relaxed);
        writeIndex_.store(0, std::memory_order_release);
    }

private:
    size_t capacity_ = 0;
    size_t mask_ = 0;
    std::vector<uint8_t> storage_;
    alignas(64) std::atomic<uint64_t> writeIndex_{0};
    alignas(64) std::atomic<uint64_t> readIndex_{0};
};

} // namespace cinencci

#endif // CINENCCI_LOCK_FREE_RING_BUFFER_H
