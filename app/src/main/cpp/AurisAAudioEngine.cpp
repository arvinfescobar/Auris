#include "AurisAAudioEngine.h"

#include <android/log.h>
#include <chrono>
#include <dlfcn.h>
#include <thread>
#include <vector>

#define LOG_TAG "AurisAAudioNative"
#define ALOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define ALOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define ALOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace auris {

namespace {
constexpr int32_t kMMapPolicyAuto = 2;
constexpr int32_t kMMapPolicyAlways = 3;
} // namespace

AurisAAudioEngine::AurisAAudioEngine() {
    resolveDynamicSymbols();
}

AurisAAudioEngine::~AurisAAudioEngine() {
    closeStream();
    if (libAAudioHandle_) {
        dlclose(libAAudioHandle_);
        libAAudioHandle_ = nullptr;
    }
}

void AurisAAudioEngine::resolveDynamicSymbols() {
    libAAudioHandle_ = dlopen("libaaudio.so", RTLD_NOW);
    if (!libAAudioHandle_) {
        ALOGW("dlopen(libaaudio.so) returned null; relying on statically linked NDK symbols.");
        return;
    }

    setUsageFn_ = reinterpret_cast<SetUsageFn>(dlsym(libAAudioHandle_, "AAudioStreamBuilder_setUsage"));
    setContentTypeFn_ = reinterpret_cast<SetContentTypeFn>(dlsym(libAAudioHandle_, "AAudioStreamBuilder_setContentType"));
    getHwRateFn_ = reinterpret_cast<GetHwRateFn>(dlsym(libAAudioHandle_, "AAudioStream_getHardwareSampleRate"));
    getHwChannelsFn_ = reinterpret_cast<GetHwChannelsFn>(dlsym(libAAudioHandle_, "AAudioStream_getHardwareChannelCount"));
    getHwFormatFn_ = reinterpret_cast<GetHwFormatFn>(dlsym(libAAudioHandle_, "AAudioStream_getHardwareFormat"));
    setMMapPolicyFn_ = reinterpret_cast<SetMMapPolicyFn>(dlsym(libAAudioHandle_, "AAudio_setMMapPolicy"));
    isMMapUsedFn_ = reinterpret_cast<IsMMapUsedFn>(dlsym(libAAudioHandle_, "AAudioStream_isMMapUsed"));

    ALOGI(
        "AAudio symbols resolved: setUsage=%d setContentType=%d getHw=%d setMMapPolicy=%d isMMapUsed=%d",
        setUsageFn_ != nullptr,
        setContentTypeFn_ != nullptr,
        getHwRateFn_ != nullptr,
        setMMapPolicyFn_ != nullptr,
        isMMapUsedFn_ != nullptr
    );
}

int32_t AurisAAudioEngine::bytesPerSample(aaudio_format_t format) {
    switch (format) {
        case AAUDIO_FORMAT_PCM_FLOAT:
        case AAUDIO_FORMAT_PCM_I32:
            return 4;
        case AAUDIO_FORMAT_PCM_I24_PACKED:
            return 3;
        case AAUDIO_FORMAT_PCM_I16:
        default:
            return 2;
    }
}

aaudio_result_t AurisAAudioEngine::tryOpenStreamAttempt(
    int32_t sampleRate,
    int32_t channelCount,
    aaudio_format_t format,
    aaudio_sharing_mode_t sharingMode,
    aaudio_performance_mode_t perfMode,
    int32_t preferredDeviceId,
    AAudioStream** outStream
) {
    AAudioStreamBuilder* builder = nullptr;
    aaudio_result_t res = AAudio_createStreamBuilder(&builder);
    if (res != AAUDIO_OK || !builder) {
        ALOGE("AAudio_createStreamBuilder failed: %s", AAudio_convertResultToText(res));
        return res != AAUDIO_OK ? res : AAUDIO_ERROR_INTERNAL;
    }

    AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setPerformanceMode(builder, perfMode);
    AAudioStreamBuilder_setSharingMode(builder, sharingMode);
    if (sampleRate > 0) {
        AAudioStreamBuilder_setSampleRate(builder, sampleRate);
    }
    if (channelCount > 0) {
        AAudioStreamBuilder_setChannelCount(builder, channelCount);
    }
    if (format != AAUDIO_FORMAT_UNSPECIFIED) {
        AAudioStreamBuilder_setFormat(builder, format);
    }
    if (preferredDeviceId > 0) {
        AAudioStreamBuilder_setDeviceId(builder, preferredDeviceId);
    }

    if (setUsageFn_) {
        setUsageFn_(builder, AAUDIO_USAGE_MEDIA);
    }
    if (setContentTypeFn_) {
        setContentTypeFn_(builder, AAUDIO_CONTENT_TYPE_MUSIC);
    }

    AAudioStreamBuilder_setDataCallback(builder, &AurisAAudioEngine::onDataCallback, this);
    AAudioStreamBuilder_setErrorCallback(builder, &AurisAAudioEngine::onErrorCallback, this);

    res = AAudioStreamBuilder_openStream(builder, outStream);
    AAudioStreamBuilder_delete(builder);
    return res;
}

bool AurisAAudioEngine::openStream(
    int32_t sampleRate,
    int32_t channelCount,
    aaudio_format_t requestedFormat,
    aaudio_sharing_mode_t requestedSharingMode,
    aaudio_performance_mode_t requestedPerfMode,
    bool forceMmapPolicy,
    int32_t burstMultiplier,
    int32_t preferredDeviceId
) {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (stream_) {
        AAudioStream_requestStop(stream_);
        AAudioStream_close(stream_);
        stream_ = nullptr;
    }

    ringBuffer_.reset();
    isOpen_.store(false, std::memory_order_release);
    isRunning_.store(false, std::memory_order_release);
    isPaused_.store(false, std::memory_order_release);
    isDisconnected_.store(false, std::memory_order_release);
    abortWrites_.store(false, std::memory_order_release);
    lastErrorCode_.store(AAUDIO_OK, std::memory_order_release);
    lastXRunCount_.store(0, std::memory_order_release);
    callbackUnderruns_.store(0, std::memory_order_release);
    recoveryEvents_.store(0, std::memory_order_release);

    requestedSharingMode_.store(requestedSharingMode, std::memory_order_release);
    requestedPerfMode_.store(requestedPerfMode, std::memory_order_release);

    const int32_t safeRate = (sampleRate > 0) ? sampleRate : 48000;
    const int32_t safeCh = (channelCount > 0) ? channelCount : 2;
    const aaudio_format_t primaryFmt =
        (requestedFormat == AAUDIO_FORMAT_UNSPECIFIED) ? AAUDIO_FORMAT_PCM_I16 : requestedFormat;

    struct OpenAttempt {
        int32_t rate;
        aaudio_format_t fmt;
        aaudio_sharing_mode_t sharing;
        aaudio_performance_mode_t perf;
        bool useForceMmapPolicy;
    };

    std::vector<OpenAttempt> attempts;
    if (requestedSharingMode == AAUDIO_SHARING_MODE_EXCLUSIVE) {
        if (forceMmapPolicy && setMMapPolicyFn_) {
            attempts.push_back({safeRate, primaryFmt, AAUDIO_SHARING_MODE_EXCLUSIVE, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY, true});
            if (primaryFmt != AAUDIO_FORMAT_PCM_FLOAT) {
                attempts.push_back({safeRate, AAUDIO_FORMAT_PCM_FLOAT, AAUDIO_SHARING_MODE_EXCLUSIVE, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY, true});
            }
            if (primaryFmt != AAUDIO_FORMAT_PCM_I16) {
                attempts.push_back({safeRate, AAUDIO_FORMAT_PCM_I16, AAUDIO_SHARING_MODE_EXCLUSIVE, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY, true});
            }
            attempts.push_back({AAUDIO_UNSPECIFIED, AAUDIO_FORMAT_PCM_FLOAT, AAUDIO_SHARING_MODE_EXCLUSIVE, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY, true});
            attempts.push_back({AAUDIO_UNSPECIFIED, AAUDIO_FORMAT_PCM_I16, AAUDIO_SHARING_MODE_EXCLUSIVE, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY, true});
        }
        attempts.push_back({safeRate, primaryFmt, AAUDIO_SHARING_MODE_EXCLUSIVE, requestedPerfMode, false});
        if (primaryFmt != AAUDIO_FORMAT_PCM_FLOAT) {
            attempts.push_back({safeRate, AAUDIO_FORMAT_PCM_FLOAT, AAUDIO_SHARING_MODE_EXCLUSIVE, requestedPerfMode, false});
        }
        if (primaryFmt != AAUDIO_FORMAT_PCM_I16) {
            attempts.push_back({safeRate, AAUDIO_FORMAT_PCM_I16, AAUDIO_SHARING_MODE_EXCLUSIVE, requestedPerfMode, false});
        }
        attempts.push_back({AAUDIO_UNSPECIFIED, AAUDIO_FORMAT_PCM_I16, AAUDIO_SHARING_MODE_EXCLUSIVE, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY, false});
    }
    // Always keep clean AAudio SHARED fallbacks if HAL declines EXCLUSIVE
    attempts.push_back({safeRate, primaryFmt, AAUDIO_SHARING_MODE_SHARED, requestedPerfMode, false});
    if (primaryFmt != AAUDIO_FORMAT_PCM_I16) {
        attempts.push_back({safeRate, AAUDIO_FORMAT_PCM_I16, AAUDIO_SHARING_MODE_SHARED, requestedPerfMode, false});
    }
    attempts.push_back({AAUDIO_UNSPECIFIED, AAUDIO_FORMAT_PCM_I16, AAUDIO_SHARING_MODE_SHARED, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY, false});

    AAudioStream* opened = nullptr;
    AAudioStream* fallbackShared = nullptr;
    aaudio_result_t lastErr = AAUDIO_OK;
    bool mmapPolicyForced = false;

    for (const auto& attempt : attempts) {
        if (attempt.sharing == AAUDIO_SHARING_MODE_SHARED && fallbackShared != nullptr) {
            opened = fallbackShared;
            fallbackShared = nullptr;
            break;
        }

        if (setMMapPolicyFn_) {
            if (attempt.useForceMmapPolicy) {
                setMMapPolicyFn_(kMMapPolicyAlways);
                mmapPolicyForced = true;
            } else if (mmapPolicyForced) {
                setMMapPolicyFn_(kMMapPolicyAuto);
                mmapPolicyForced = false;
            }
        }

        AAudioStream* candidate = nullptr;
        lastErr = tryOpenStreamAttempt(
            attempt.rate,
            safeCh,
            attempt.fmt,
            attempt.sharing,
            attempt.perf,
            preferredDeviceId,
            &candidate
        );
        if (lastErr == AAUDIO_OK && candidate != nullptr) {
            const auto grantedSharing = AAudioStream_getSharingMode(candidate);
            if (attempt.sharing == AAUDIO_SHARING_MODE_EXCLUSIVE &&
                grantedSharing != AAUDIO_SHARING_MODE_EXCLUSIVE) {
                // AAudio silently downgraded EXCLUSIVE -> SHARED; hold as fallback and keep trying EXCLUSIVE formats
                if (fallbackShared == nullptr) {
                    fallbackShared = candidate;
                } else {
                    AAudioStream_close(candidate);
                }
                continue;
            }
            opened = candidate;
            break;
        }
        if (candidate) {
            AAudioStream_close(candidate);
        }
        ALOGW(
            "AAudio open attempt failed (rate=%d, fmt=%d, sharing=%d, perf=%d, forceMmap=%d): %s",
            attempt.rate,
            attempt.fmt,
            attempt.sharing,
            attempt.perf,
            attempt.useForceMmapPolicy ? 1 : 0,
            AAudio_convertResultToText(lastErr)
        );
    }

    if (!opened && fallbackShared) {
        opened = fallbackShared;
        fallbackShared = nullptr;
    }
    if (fallbackShared) {
        AAudioStream_close(fallbackShared);
        fallbackShared = nullptr;
    }

    if (mmapPolicyForced && setMMapPolicyFn_) {
        // Restore AUTO policy if forced attempt failed so subsequent system queries behave normally
        if (!opened) {
            setMMapPolicyFn_(kMMapPolicyAuto);
        }
    }

    if (!opened) {
        lastErrorCode_.store(lastErr, std::memory_order_release);
        ALOGE("All AAudio stream open attempts failed: %s", AAudio_convertResultToText(lastErr));
        return false;
    }

    stream_ = opened;

    // Query ACTUAL granted stream configuration from AAudio (never report requested blindly)
    const auto actualSharing = AAudioStream_getSharingMode(stream_);
    const auto actualPerf = AAudioStream_getPerformanceMode(stream_);
    const int32_t grantedRate = AAudioStream_getSampleRate(stream_);
    const int32_t grantedCh = AAudioStream_getChannelCount(stream_);
    const auto grantedFmt = AAudioStream_getFormat(stream_);
    const int32_t burst = AAudioStream_getFramesPerBurst(stream_);

    actualSharingMode_.store(actualSharing, std::memory_order_release);
    actualPerfMode_.store(actualPerf, std::memory_order_release);
    actualSampleRate_.store(grantedRate > 0 ? grantedRate : safeRate, std::memory_order_release);
    actualChannelCount_.store(grantedCh > 0 ? grantedCh : safeCh, std::memory_order_release);
    actualFormat_.store(grantedFmt, std::memory_order_release);
    bytesPerFrame_.store(
        bytesPerSample(grantedFmt) * (grantedCh > 0 ? grantedCh : safeCh),
        std::memory_order_release
    );
    framesPerBurst_.store(burst > 0 ? burst : 128, std::memory_order_release);

    // Tune buffer size to target multiple of framesPerBurst (Android Developer guide)
    const int32_t safeMult = std::max(2, std::min(burstMultiplier, 16));
    if (burst > 0) {
        const int32_t capacity = AAudioStream_getBufferCapacityInFrames(stream_);
        const int32_t desired = std::min(capacity, burst * safeMult);
        if (desired > 0) {
            AAudioStream_setBufferSizeInFrames(stream_, desired);
        }
    }

    // Verify MMAP status truthfully
    int32_t verifyMode = 0;
    bool mmapActive = false;
    if (isMMapUsedFn_) {
        mmapActive = isMMapUsedFn_(stream_);
        verifyMode = mmapActive ? 1 : 0;
    } else if (actualSharing == AAUDIO_SHARING_MODE_EXCLUSIVE &&
               actualPerf == AAUDIO_PERFORMANCE_MODE_LOW_LATENCY) {
        // In Android AOSP AAudioService, SHARING_MODE_EXCLUSIVE is exclusively serviced by AAudioServiceStreamMMAP
        mmapActive = true;
        verifyMode = 2;
    }
    isMMapUsed_.store(mmapActive, std::memory_order_release);
    mmapVerificationMode_.store(verifyMode, std::memory_order_release);

    isOpen_.store(true, std::memory_order_release);

    ALOGI(
        "Opened AAudio stream: rate=%d ch=%d fmt=%d sharing=%d (req=%d) perf=%d mmap=%d (mode=%d) burst=%d buf=%d/%d dev=%d",
        grantedRate,
        grantedCh,
        grantedFmt,
        actualSharing,
        requestedSharingMode,
        actualPerf,
        mmapActive ? 1 : 0,
        verifyMode,
        burst,
        AAudioStream_getBufferSizeInFrames(stream_),
        AAudioStream_getBufferCapacityInFrames(stream_),
        AAudioStream_getDeviceId(stream_)
    );

    return true;
}

bool AurisAAudioEngine::start() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_) return false;
    abortWrites_.store(false, std::memory_order_release);
    isPaused_.store(false, std::memory_order_release);
    isRunning_.store(true, std::memory_order_release);

    const aaudio_result_t res = AAudioStream_requestStart(stream_);
    if (res != AAUDIO_OK) {
        lastErrorCode_.store(res, std::memory_order_release);
        isRunning_.store(false, std::memory_order_release);
        ALOGE("AAudioStream_requestStart failed: %s", AAudio_convertResultToText(res));
        return false;
    }
    return true;
}

bool AurisAAudioEngine::pause() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_) return false;
    isPaused_.store(true, std::memory_order_release);
    const aaudio_result_t res = AAudioStream_requestPause(stream_);
    if (res != AAUDIO_OK) {
        lastErrorCode_.store(res, std::memory_order_release);
        ALOGW("AAudioStream_requestPause returned: %s", AAudio_convertResultToText(res));
        return false;
    }
    aaudio_stream_state_t nextState = AAUDIO_STREAM_STATE_UNINITIALIZED;
    AAudioStream_waitForStateChange(stream_, AAUDIO_STREAM_STATE_PAUSING, &nextState, 100 * 1000000LL);
    return true;
}

bool AurisAAudioEngine::flush() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_) return false;
    abortWrites_.store(true, std::memory_order_release);

    const bool wasPaused = isPaused_.load(std::memory_order_acquire);
    isPaused_.store(true, std::memory_order_release);
    AAudioStream_requestPause(stream_);
    aaudio_stream_state_t state = AAUDIO_STREAM_STATE_UNINITIALIZED;
    AAudioStream_waitForStateChange(stream_, AAUDIO_STREAM_STATE_PAUSING, &state, 80 * 1000000LL);

    ringBuffer_.reset();
    AAudioStream_requestFlush(stream_);
    AAudioStream_waitForStateChange(stream_, AAUDIO_STREAM_STATE_FLUSHING, &state, 80 * 1000000LL);

    abortWrites_.store(false, std::memory_order_release);
    if (!wasPaused && isRunning_.load(std::memory_order_acquire)) {
        isPaused_.store(false, std::memory_order_release);
        AAudioStream_requestStart(stream_);
    }
    return true;
}

bool AurisAAudioEngine::stop() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    abortWrites_.store(true, std::memory_order_release);
    isRunning_.store(false, std::memory_order_release);
    isPaused_.store(false, std::memory_order_release);
    if (!stream_) return false;

    const aaudio_result_t res = AAudioStream_requestStop(stream_);
    aaudio_stream_state_t nextState = AAUDIO_STREAM_STATE_UNINITIALIZED;
    AAudioStream_waitForStateChange(stream_, AAUDIO_STREAM_STATE_STOPPING, &nextState, 100 * 1000000LL);
    ringBuffer_.reset();
    return res == AAUDIO_OK;
}

void AurisAAudioEngine::closeStream() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    abortWrites_.store(true, std::memory_order_release);
    isRunning_.store(false, std::memory_order_release);
    isPaused_.store(false, std::memory_order_release);
    isOpen_.store(false, std::memory_order_release);

    if (stream_) {
        AAudioStream_requestStop(stream_);
        AAudioStream_close(stream_);
        stream_ = nullptr;
    }
    ringBuffer_.reset();

    if (setMMapPolicyFn_) {
        setMMapPolicyFn_(kMMapPolicyAuto);
    }
}

void AurisAAudioEngine::setDuckGain(float gain) {
    if (gain < 0.0f) gain = 0.0f;
    if (gain > 1.0f) gain = 1.0f;
    duckGain_.store(gain, std::memory_order_release);
}

int32_t AurisAAudioEngine::writeRawBytes(const uint8_t* data, int32_t byteCount) {
    if (!data || byteCount <= 0) return 0;
    if (!isOpen_.load(std::memory_order_acquire)) return -1;
    if (isDisconnected_.load(std::memory_order_acquire)) return -32; // ERROR_DEAD_OBJECT equivalent

    int32_t writtenTotal = 0;
    int32_t spinWaits = 0;
    while (writtenTotal < byteCount) {
        if (abortWrites_.load(std::memory_order_acquire) ||
            !isOpen_.load(std::memory_order_acquire)) {
            return writtenTotal;
        }
        if (isDisconnected_.load(std::memory_order_acquire)) {
            return -32;
        }
        if (isPaused_.load(std::memory_order_acquire)) {
            std::this_thread::sleep_for(std::chrono::milliseconds(5));
            continue;
        }

        const size_t n = ringBuffer_.write(
            data + writtenTotal,
            static_cast<size_t>(byteCount - writtenTotal)
        );
        if (n > 0) {
            writtenTotal += static_cast<int32_t>(n);
            spinWaits = 0;
        } else {
            // Buffer full: sleep briefly (~1ms) to pace MediaCodec decoding smoothly
            std::this_thread::sleep_for(std::chrono::milliseconds(1));
            if (++spinWaits > 2000) {
                // Watchdog: stream stalled for >2 seconds
                return writtenTotal > 0 ? writtenTotal : -11;
            }
        }
    }
    return writtenTotal;
}

void AurisAAudioEngine::tuneXRunsLocked() {
    if (!stream_) return;
    const int32_t xruns = AAudioStream_getXRunCount(stream_);
    const int32_t prev = lastXRunCount_.load(std::memory_order_relaxed);
    if (xruns > prev) {
        lastXRunCount_.store(xruns, std::memory_order_release);
        const int32_t curBuf = AAudioStream_getBufferSizeInFrames(stream_);
        const int32_t cap = AAudioStream_getBufferCapacityInFrames(stream_);
        const int32_t burst = framesPerBurst_.load(std::memory_order_acquire);
        if (curBuf < cap && burst > 0) {
            const int32_t expanded = std::min(cap, curBuf + burst);
            AAudioStream_setBufferSizeInFrames(stream_, expanded);
            recoveryEvents_.fetch_add(1, std::memory_order_relaxed);
        }
    }
}

AAudioTelemetrySnapshot AurisAAudioEngine::getTelemetry() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    AAudioTelemetrySnapshot snap;
    snap.isStreamOpen = isOpen_.load(std::memory_order_acquire);
    snap.isStreamStarted = isRunning_.load(std::memory_order_acquire) && !isPaused_.load(std::memory_order_acquire);
    snap.isDisconnected = isDisconnected_.load(std::memory_order_acquire);
    snap.requestedSharingMode = requestedSharingMode_.load(std::memory_order_acquire);
    snap.actualSharingMode = actualSharingMode_.load(std::memory_order_acquire);
    snap.requestedPerformanceMode = requestedPerfMode_.load(std::memory_order_acquire);
    snap.actualPerformanceMode = actualPerfMode_.load(std::memory_order_acquire);
    snap.mmapVerificationMode = mmapVerificationMode_.load(std::memory_order_acquire);
    snap.isMMapUsed = isMMapUsed_.load(std::memory_order_acquire);
    snap.sampleRate = actualSampleRate_.load(std::memory_order_acquire);
    snap.channelCount = actualChannelCount_.load(std::memory_order_acquire);
    snap.format = actualFormat_.load(std::memory_order_acquire);
    snap.callbackUnderrunCount = callbackUnderruns_.load(std::memory_order_acquire);
    snap.lastErrorCode = lastErrorCode_.load(std::memory_order_acquire);
    snap.recoveryEvents = recoveryEvents_.load(std::memory_order_acquire);

    if (stream_) {
        tuneXRunsLocked();
        snap.deviceId = AAudioStream_getDeviceId(stream_);
        snap.framesPerBurst = AAudioStream_getFramesPerBurst(stream_);
        snap.bufferSizeInFrames = AAudioStream_getBufferSizeInFrames(stream_);
        snap.bufferCapacityInFrames = AAudioStream_getBufferCapacityInFrames(stream_);
        snap.xRunCount = AAudioStream_getXRunCount(stream_);
        snap.streamState = AAudioStream_getState(stream_);
        snap.framesWrittenToStream = AAudioStream_getFramesWritten(stream_);
        snap.framesReadByHal = AAudioStream_getFramesRead(stream_);
        if (getHwRateFn_) {
            snap.hardwareSampleRate = getHwRateFn_(stream_);
        }
        if (getHwChannelsFn_) {
            snap.hardwareChannelCount = getHwChannelsFn_(stream_);
        }
        if (getHwFormatFn_) {
            snap.hardwareFormat = getHwFormatFn_(stream_);
        }
    }
    return snap;
}

aaudio_data_callback_result_t AurisAAudioEngine::onDataCallback(
    AAudioStream* /*stream*/,
    void* userData,
    void* audioData,
    int32_t numFrames
) {
    auto* engine = static_cast<AurisAAudioEngine*>(userData);
    if (!engine || !audioData || numFrames <= 0) {
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }

    const int32_t bpf = engine->bytesPerFrame_.load(std::memory_order_acquire);
    const size_t bytesNeeded = static_cast<size_t>(numFrames) * static_cast<size_t>(bpf);
    auto* out = static_cast<uint8_t*>(audioData);

    if (!engine->isRunning_.load(std::memory_order_acquire) ||
        engine->isPaused_.load(std::memory_order_acquire) ||
        engine->abortWrites_.load(std::memory_order_acquire)) {
        std::memset(out, 0, bytesNeeded);
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }

    const size_t readBytes = engine->ringBuffer_.read(out, bytesNeeded);
    if (readBytes < bytesNeeded) {
        std::memset(out + readBytes, 0, bytesNeeded - readBytes);
        if (readBytes > 0) {
            engine->callbackUnderruns_.fetch_add(1, std::memory_order_relaxed);
        }
    }

    // Unity gain (0.0 dBFS) bypasses sample scaling completely for bit-perfect pass-through.
    const float gain = engine->duckGain_.load(std::memory_order_relaxed);
    if (gain < 0.999f && readBytes > 0) {
        const auto fmt = static_cast<aaudio_format_t>(engine->actualFormat_.load(std::memory_order_relaxed));
        const int32_t ch = engine->actualChannelCount_.load(std::memory_order_relaxed);
        const size_t totalSamples = (readBytes / static_cast<size_t>(bytesPerSample(fmt)));

        if (fmt == AAUDIO_FORMAT_PCM_FLOAT) {
            auto* samples = static_cast<float*>(audioData);
            for (size_t i = 0; i < totalSamples; ++i) {
                samples[i] *= gain;
            }
        } else if (fmt == AAUDIO_FORMAT_PCM_I16) {
            auto* samples = static_cast<int16_t*>(audioData);
            for (size_t i = 0; i < totalSamples; ++i) {
                samples[i] = static_cast<int16_t>(static_cast<float>(samples[i]) * gain);
            }
        } else if (fmt == AAUDIO_FORMAT_PCM_I32) {
            auto* samples = static_cast<int32_t*>(audioData);
            for (size_t i = 0; i < totalSamples; ++i) {
                samples[i] = static_cast<int32_t>(static_cast<double>(samples[i]) * gain);
            }
        } else if (fmt == AAUDIO_FORMAT_PCM_I24_PACKED && ch > 0) {
            for (size_t i = 0; i + 2 < readBytes; i += 3) {
                int32_t v = (static_cast<int32_t>(static_cast<int8_t>(out[i + 2])) << 16) |
                            (static_cast<int32_t>(out[i + 1]) << 8) |
                            static_cast<int32_t>(out[i]);
                v = static_cast<int32_t>(static_cast<float>(v) * gain);
                out[i] = static_cast<uint8_t>(v & 0xFF);
                out[i + 1] = static_cast<uint8_t>((v >> 8) & 0xFF);
                out[i + 2] = static_cast<uint8_t>((v >> 16) & 0xFF);
            }
        }
    }

    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

void AurisAAudioEngine::onErrorCallback(
    AAudioStream* /*stream*/,
    void* userData,
    aaudio_result_t error
) {
    auto* engine = static_cast<AurisAAudioEngine*>(userData);
    if (!engine) return;
    ALOGW("AAudio errorCallback fired: %d (%s)", error, AAudio_convertResultToText(error));
    engine->lastErrorCode_.store(error, std::memory_order_release);
    if (error == AAUDIO_ERROR_DISCONNECTED) {
        engine->isDisconnected_.store(true, std::memory_order_release);
        engine->recoveryEvents_.fetch_add(1, std::memory_order_relaxed);
    }
}

} // namespace auris
