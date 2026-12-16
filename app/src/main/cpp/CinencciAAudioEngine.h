#ifndef CINENCCI_AAUDIO_ENGINE_H
#define CINENCCI_AAUDIO_ENGINE_H

#include "LockFreeRingBuffer.h"
#include <aaudio/AAudio.h>
#include <atomic>
#include <cstdint>
#include <mutex>

namespace cinencci {

/**
 * Snapshot of actual granted AAudio hardware stream parameters and runtime metrics.
 * Never returns requested parameters as if they were granted.
 */
struct AAudioTelemetrySnapshot {
    bool isStreamOpen = false;
    bool isStreamStarted = false;
    bool isDisconnected = false;

    int32_t requestedSharingMode = AAUDIO_SHARING_MODE_EXCLUSIVE;
    int32_t actualSharingMode = AAUDIO_SHARING_MODE_SHARED;
    int32_t requestedPerformanceMode = AAUDIO_PERFORMANCE_MODE_LOW_LATENCY;
    int32_t actualPerformanceMode = AAUDIO_PERFORMANCE_MODE_NONE;

    // 0 = Not MMAP, 1 = Verified via AAudioStream_isMMapUsed(), 2 = Exclusive Low-Latency MMAP Grant
    int32_t mmapVerificationMode = 0;
    bool isMMapUsed = false;

    int32_t sampleRate = 48000;
    int32_t hardwareSampleRate = 0;
    int32_t channelCount = 2;
    int32_t hardwareChannelCount = 0;
    int32_t format = AAUDIO_FORMAT_PCM_I16;
    int32_t hardwareFormat = AAUDIO_FORMAT_UNSPECIFIED;
    int32_t deviceId = 0;

    int32_t framesPerBurst = 0;
    int32_t bufferSizeInFrames = 0;
    int32_t bufferCapacityInFrames = 0;
    int32_t xRunCount = 0;
    int32_t callbackUnderrunCount = 0;
    int32_t streamState = AAUDIO_STREAM_STATE_UNINITIALIZED;
    int32_t lastErrorCode = AAUDIO_OK;
    int32_t recoveryEvents = 0;

    int64_t framesWrittenToStream = 0;
    int64_t framesReadByHal = 0;
    int32_t outputLatencyMs = 0;
};

/**
 * Native C++ AAudio High-Performance Audio Engine implementing Android Developer
 * AAudio MMAP Exclusive path with lock-free callback, adaptive buffer sizing,
 * and strict hardware state verification.
 */
class CinencciAAudioEngine {
public:
    CinencciAAudioEngine();
    ~CinencciAAudioEngine();

    CinencciAAudioEngine(const CinencciAAudioEngine&) = delete;
    CinencciAAudioEngine& operator=(const CinencciAAudioEngine&) = delete;

    bool openStream(
        int32_t sampleRate,
        int32_t channelCount,
        aaudio_format_t requestedFormat,
        aaudio_sharing_mode_t requestedSharingMode,
        aaudio_performance_mode_t requestedPerfMode,
        bool forceMmapPolicy,
        int32_t burstMultiplier,
        int32_t preferredDeviceId,
        bool allowHiResIntFormats = true,
        bool isRawPcmEnabled = true,
        int32_t halNativeRate = 48000,
        bool bypassProcessing = false,
        int32_t dsdSilenceMode = 0
    );

    bool start();
    bool pause();
    bool flush();
    bool drain(int32_t timeoutMs = 1800);
    bool stop();
    bool prepareForReuse(int32_t burstMultiplier);
    void abortWrites();
    void closeStream();

    int32_t getOutputLatencyMs();

    void setDuckGain(float gain);

    /**
     * Write PCM frames matching the actual opened AAudio stream format.
     * Blocks only on full ring buffer with short sleep intervals and exits immediately
     * if stopped, flushed, or disconnected. Returns bytes written or negative error code.
     */
    int32_t writeRawBytes(const uint8_t* data, int32_t byteCount);

    AAudioTelemetrySnapshot getTelemetry();

    int32_t getActualSampleRate() const { return actualSampleRate_.load(std::memory_order_acquire); }
    int32_t getActualChannelCount() const { return actualChannelCount_.load(std::memory_order_acquire); }
    int32_t getActualFormat() const { return actualFormat_.load(std::memory_order_acquire); }
    bool isStreamDisconnected() const { return isDisconnected_.load(std::memory_order_acquire); }
    int32_t getRingBufferFilledFrames() const {
        const int32_t bpf = bytesPerFrame_.load(std::memory_order_acquire);
        if (bpf <= 0) return 0;
        return static_cast<int32_t>(ringBuffer_.availableRead() / static_cast<size_t>(bpf));
    }
    static const char* errorCodeToText(int32_t code);

private:
    static aaudio_data_callback_result_t onDataCallback(
        AAudioStream* stream,
        void* userData,
        void* audioData,
        int32_t numFrames
    );

    static void onErrorCallback(
        AAudioStream* stream,
        void* userData,
        aaudio_result_t error
    );

    void resolveDynamicSymbols();
    aaudio_result_t tryOpenStreamAttempt(
        int32_t sampleRate,
        int32_t channelCount,
        aaudio_format_t format,
        aaudio_sharing_mode_t sharingMode,
        aaudio_performance_mode_t perfMode,
        int32_t preferredDeviceId,
        AAudioStream** outStream
    );
    void tuneBufferSizeLocked();
    void tuneXRunsLocked();
    void armFadeInRampLocked();
    static int32_t bytesPerSample(aaudio_format_t format);

    std::mutex streamMutex_;
    AAudioStream* stream_ = nullptr;
    LockFreeRingBuffer ringBuffer_{1u << 20}; // 1 MiB pre-allocated ring buffer

    // Runtime dynamic function pointers for API 28+/34+ and optional MMAP helpers
    void* libAAudioHandle_ = nullptr;
    using SetUsageFn = void (*)(AAudioStreamBuilder*, aaudio_usage_t);
    using SetContentTypeFn = void (*)(AAudioStreamBuilder*, aaudio_content_type_t);
    using GetHwRateFn = int32_t (*)(AAudioStream*);
    using GetHwChannelsFn = int32_t (*)(AAudioStream*);
    using GetHwFormatFn = aaudio_format_t (*)(AAudioStream*);
    using SetMMapPolicyFn = aaudio_result_t (*)(int32_t);
    using IsMMapUsedFn = bool (*)(AAudioStream*);

    SetUsageFn setUsageFn_ = nullptr;
    SetContentTypeFn setContentTypeFn_ = nullptr;
    GetHwRateFn getHwRateFn_ = nullptr;
    GetHwChannelsFn getHwChannelsFn_ = nullptr;
    GetHwFormatFn getHwFormatFn_ = nullptr;
    SetMMapPolicyFn setMMapPolicyFn_ = nullptr;
    IsMMapUsedFn isMMapUsedFn_ = nullptr;

    std::atomic<bool> isOpen_{false};
    std::atomic<bool> isRunning_{false};
    std::atomic<bool> isPaused_{false};
    std::atomic<bool> isDisconnected_{false};
    std::atomic<bool> abortWrites_{false};
    std::atomic<float> duckGain_{1.0f};

    std::atomic<int32_t> requestedSharingMode_{AAUDIO_SHARING_MODE_EXCLUSIVE};
    std::atomic<int32_t> requestedPerfMode_{AAUDIO_PERFORMANCE_MODE_LOW_LATENCY};
    std::atomic<int32_t> actualSharingMode_{AAUDIO_SHARING_MODE_SHARED};
    std::atomic<int32_t> actualPerfMode_{AAUDIO_PERFORMANCE_MODE_NONE};
    std::atomic<int32_t> mmapVerificationMode_{0};
    std::atomic<bool> isMMapUsed_{false};

    std::atomic<int32_t> actualSampleRate_{48000};
    std::atomic<int32_t> actualChannelCount_{2};
    std::atomic<int32_t> actualFormat_{AAUDIO_FORMAT_PCM_I16};
    std::atomic<int32_t> bytesPerFrame_{4};

    std::atomic<int32_t> framesPerBurst_{0};
    std::atomic<int32_t> lastXRunCount_{0};
    std::atomic<int32_t> callbackUnderruns_{0};
    std::atomic<int32_t> lastErrorCode_{AAUDIO_OK};
    std::atomic<int32_t> recoveryEvents_{0};
    std::atomic<int32_t> fadeTotalFrames_{0};
    std::atomic<int32_t> fadeRemainingFrames_{0};
    std::atomic<bool> bypassProcessing_{false};
    std::atomic<int32_t> dsdSilenceMode_{0}; // 0 = PCM 0x00, 1 = Native DSD 0x69, 2 = DoP 0x05/0xFA + 0x6969
    std::atomic<bool> dopIdleOddFrame_{false};
};

} // namespace cinencci

#endif // CINENCCI_AAUDIO_ENGINE_H
