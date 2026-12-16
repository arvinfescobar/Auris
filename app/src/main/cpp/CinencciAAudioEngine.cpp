#include "CinencciAAudioEngine.h"

#include <algorithm>
#include <android/log.h>
#include <chrono>
#include <cmath>
#include <cstring>
#include <dlfcn.h>
#include <thread>
#include <vector>

#define LOG_TAG "CinencciAAudioNative"
#define ALOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define ALOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define ALOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace cinencci {

namespace {
constexpr int32_t kMMapPolicyAuto = 2;
constexpr int32_t kMMapPolicyAlways = 3;
} // namespace

CinencciAAudioEngine::CinencciAAudioEngine() {
    resolveDynamicSymbols();
}

CinencciAAudioEngine::~CinencciAAudioEngine() {
    closeStream();
    if (libAAudioHandle_) {
        dlclose(libAAudioHandle_);
        libAAudioHandle_ = nullptr;
    }
}

void CinencciAAudioEngine::resolveDynamicSymbols() {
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

int32_t CinencciAAudioEngine::bytesPerSample(aaudio_format_t format) {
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

aaudio_result_t CinencciAAudioEngine::tryOpenStreamAttempt(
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

    AAudioStreamBuilder_setDataCallback(builder, &CinencciAAudioEngine::onDataCallback, this);
    AAudioStreamBuilder_setErrorCallback(builder, &CinencciAAudioEngine::onErrorCallback, this);

    res = AAudioStreamBuilder_openStream(builder, outStream);
    AAudioStreamBuilder_delete(builder);
    return res;
}

bool CinencciAAudioEngine::openStream(
    int32_t sampleRate,
    int32_t channelCount,
    aaudio_format_t requestedFormat,
    aaudio_sharing_mode_t requestedSharingMode,
    aaudio_performance_mode_t requestedPerfMode,
    bool forceMmapPolicy,
    int32_t burstMultiplier,
    int32_t preferredDeviceId,
    bool allowHiResIntFormats,
    bool isRawPcmEnabled,
    int32_t halNativeRate,
    bool bypassProcessing,
    int32_t dsdSilenceMode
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
    bypassProcessing_.store(bypassProcessing, std::memory_order_release);
    dsdSilenceMode_.store(dsdSilenceMode, std::memory_order_release);
    dopIdleOddFrame_.store(false, std::memory_order_release);
    fadeTotalFrames_.store(0, std::memory_order_release);
    fadeRemainingFrames_.store(0, std::memory_order_release);

    requestedSharingMode_.store(requestedSharingMode, std::memory_order_release);
    requestedPerfMode_.store(requestedPerfMode, std::memory_order_release);

    const int32_t safeRate = (sampleRate > 0) ? sampleRate : 48000;
    const int32_t safeCh = (channelCount > 0) ? channelCount : 2;
    aaudio_format_t primaryFmt =
        (requestedFormat == AAUDIO_FORMAT_UNSPECIFIED) ? AAUDIO_FORMAT_PCM_I16 : requestedFormat;
    if (!allowHiResIntFormats &&
        (primaryFmt == AAUDIO_FORMAT_PCM_I32 || primaryFmt == AAUDIO_FORMAT_PCM_I24_PACKED)) {
        primaryFmt = AAUDIO_FORMAT_PCM_FLOAT;
    }

    struct OpenAttempt {
        int32_t rate;
        aaudio_format_t fmt;
        aaudio_sharing_mode_t sharing;
        aaudio_performance_mode_t perf;
        bool useForceMmapPolicy;
    };

    std::vector<OpenAttempt> attempts;
    auto pushFormatsForMode = [&](int32_t rate, aaudio_sharing_mode_t sharing, aaudio_performance_mode_t perf, bool forceMmap) {
        attempts.push_back({rate, primaryFmt, sharing, perf, forceMmap});
        const bool preferIntOrder = allowHiResIntFormats &&
            preferredDeviceId > 0 &&
            (primaryFmt == AAUDIO_FORMAT_PCM_I24_PACKED || primaryFmt == AAUDIO_FORMAT_PCM_I32);
        if (preferIntOrder) {
            if (primaryFmt != AAUDIO_FORMAT_PCM_I24_PACKED) {
                attempts.push_back({rate, AAUDIO_FORMAT_PCM_I24_PACKED, sharing, perf, forceMmap});
            }
            if (primaryFmt != AAUDIO_FORMAT_PCM_I32) {
                attempts.push_back({rate, AAUDIO_FORMAT_PCM_I32, sharing, perf, forceMmap});
            }
            attempts.push_back({rate, AAUDIO_FORMAT_PCM_FLOAT, sharing, perf, forceMmap});
        } else {
            if (primaryFmt != AAUDIO_FORMAT_PCM_FLOAT) {
                attempts.push_back({rate, AAUDIO_FORMAT_PCM_FLOAT, sharing, perf, forceMmap});
            }
            if (allowHiResIntFormats) {
                if (primaryFmt != AAUDIO_FORMAT_PCM_I32) {
                    attempts.push_back({rate, AAUDIO_FORMAT_PCM_I32, sharing, perf, forceMmap});
                }
                if (primaryFmt != AAUDIO_FORMAT_PCM_I24_PACKED) {
                    attempts.push_back({rate, AAUDIO_FORMAT_PCM_I24_PACKED, sharing, perf, forceMmap});
                }
            }
        }
        if (primaryFmt != AAUDIO_FORMAT_PCM_I16) {
            attempts.push_back({rate, AAUDIO_FORMAT_PCM_I16, sharing, perf, forceMmap});
        }
    };
    if (requestedSharingMode == AAUDIO_SHARING_MODE_EXCLUSIVE) {
        if (forceMmapPolicy && setMMapPolicyFn_) {
            pushFormatsForMode(safeRate, AAUDIO_SHARING_MODE_EXCLUSIVE, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY, true);
        }
        pushFormatsForMode(safeRate, AAUDIO_SHARING_MODE_EXCLUSIVE, requestedPerfMode, false);
    }

    // For SHARED fallback: on hi-res (>48 kHz) or non-native-rate external USB DAC, prefer PERFORMANCE_MODE_NONE first
    // so AudioFlinger avoids squeezing hi-res / USB transfers through a 48 kHz LOW_LATENCY FastMixer path.
    // When RAW PCM is enabled at the HAL's native mixer rate (<= 48 kHz), prefer LOW_LATENCY (FAST/RAW) first.
    const int32_t effectiveHalRate = (halNativeRate > 0) ? halNativeRate : 48000;
    const bool rawLowLatencySafe = isRawPcmEnabled &&
        safeRate > 0 &&
        safeRate <= 48000 &&
        safeRate == effectiveHalRate;
    const bool preferNormalSharedMixer =
        (safeRate > 48000 || (preferredDeviceId > 0 && !rawLowLatencySafe));
    const aaudio_performance_mode_t effectiveRawPerf =
        rawLowLatencySafe ? AAUDIO_PERFORMANCE_MODE_LOW_LATENCY : requestedPerfMode;
    const aaudio_performance_mode_t sharedPrimaryPerf =
        preferNormalSharedMixer ? AAUDIO_PERFORMANCE_MODE_NONE : effectiveRawPerf;
    pushFormatsForMode(safeRate, AAUDIO_SHARING_MODE_SHARED, sharedPrimaryPerf, false);
    if (sharedPrimaryPerf != AAUDIO_PERFORMANCE_MODE_NONE) {
        pushFormatsForMode(safeRate, AAUDIO_SHARING_MODE_SHARED, AAUDIO_PERFORMANCE_MODE_NONE, false);
    }
    if (sharedPrimaryPerf != requestedPerfMode && requestedPerfMode != AAUDIO_PERFORMANCE_MODE_NONE) {
        pushFormatsForMode(safeRate, AAUDIO_SHARING_MODE_SHARED, requestedPerfMode, false);
    }

    // Last-resort safety fallback only if Android rejects the source sample rate completely
    attempts.push_back({AAUDIO_UNSPECIFIED, AAUDIO_FORMAT_PCM_FLOAT, AAUDIO_SHARING_MODE_SHARED, AAUDIO_PERFORMANCE_MODE_NONE, false});
    attempts.push_back({AAUDIO_UNSPECIFIED, AAUDIO_FORMAT_PCM_I16, AAUDIO_SHARING_MODE_SHARED, AAUDIO_PERFORMANCE_MODE_NONE, false});

    auto scoreSharedCandidate = [&](AAudioStream* s) -> int32_t {
        if (!s) return -1;
        const int32_t r = AAudioStream_getSampleRate(s);
        const auto f = AAudioStream_getFormat(s);
        int32_t score = 0;
        if (r == safeRate) score += 200;
        if (f == primaryFmt) score += 50;
        if (f == AAUDIO_FORMAT_PCM_I32) score += 30;
        else if (f == AAUDIO_FORMAT_PCM_FLOAT) score += 25;
        else if (f == AAUDIO_FORMAT_PCM_I24_PACKED) score += 20;
        else if (f == AAUDIO_FORMAT_PCM_I16) score += 10;
        return score;
    };
    const int32_t idealSharedScore = 250 + (primaryFmt != AAUDIO_FORMAT_PCM_I16 ? 20 : 10);

    AAudioStream* opened = nullptr;
    AAudioStream* fallbackShared = nullptr;
    int32_t bestSharedScore = -1;
    aaudio_result_t lastErr = AAUDIO_OK;
    bool mmapPolicyForced = false;

    for (const auto& attempt : attempts) {
        if (attempt.sharing == AAUDIO_SHARING_MODE_SHARED &&
            bestSharedScore >= idealSharedScore &&
            fallbackShared != nullptr) {
            opened = fallbackShared;
            fallbackShared = nullptr;
            break;
        }

        if (setMMapPolicyFn_ && attempt.useForceMmapPolicy) {
            setMMapPolicyFn_(kMMapPolicyAlways);
            mmapPolicyForced = true;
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
        int openRetry = 0;
        while ((lastErr == AAUDIO_ERROR_UNAVAILABLE || lastErr == AAUDIO_ERROR_TIMEOUT) &&
            attempt.sharing == AAUDIO_SHARING_MODE_EXCLUSIVE &&
            candidate == nullptr &&
            openRetry < 2) {
            openRetry++;
            // Screen-off MMAP HAL wakeup or OEM teardown can briefly return UNAVAILABLE/TIMEOUT
            std::this_thread::sleep_for(std::chrono::milliseconds(40));
            lastErr = tryOpenStreamAttempt(
                attempt.rate,
                safeCh,
                attempt.fmt,
                attempt.sharing,
                attempt.perf,
                preferredDeviceId,
                &candidate
            );
        }
        // Always restore AUTO policy immediately after stream creation so kMMapPolicyAlways never leaks
        if (setMMapPolicyFn_ && mmapPolicyForced) {
            setMMapPolicyFn_(kMMapPolicyAuto);
            mmapPolicyForced = false;
        }

        if (lastErr == AAUDIO_OK && candidate != nullptr) {
            const auto grantedSharing = AAudioStream_getSharingMode(candidate);
            const int32_t candidateRate = AAudioStream_getSampleRate(candidate);
            const auto candidateFmt = AAudioStream_getFormat(candidate);
            const int32_t hwRate = getHwRateFn_ ? getHwRateFn_(candidate) : 0;
            const bool isMmapCand = isMMapUsedFn_ ? isMMapUsedFn_(candidate) : false;

            if (!allowHiResIntFormats &&
                (candidateFmt == AAUDIO_FORMAT_PCM_I32 || candidateFmt == AAUDIO_FORMAT_PCM_I24_PACKED)) {
                AAudioStream_close(candidate);
                continue;
            }
            // Reject MMAP streams whose hardware clock silently ignored the requested sample rate
            const bool mmapClockMismatch = isMmapCand && hwRate > 0 && attempt.rate > 0 && hwRate != attempt.rate;
            if (attempt.sharing == AAUDIO_SHARING_MODE_EXCLUSIVE &&
                (grantedSharing != AAUDIO_SHARING_MODE_EXCLUSIVE ||
                 (attempt.rate > 0 && candidateRate != attempt.rate) ||
                 mmapClockMismatch)) {
                // Keep highest-fidelity source-matched fallback if EXCLUSIVE downgraded sharing or sample rate
                const int32_t candidateScore = scoreSharedCandidate(candidate);
                if (fallbackShared == nullptr || candidateScore > bestSharedScore) {
                    if (fallbackShared) AAudioStream_close(fallbackShared);
                    fallbackShared = candidate;
                    bestSharedScore = candidateScore;
                } else {
                    AAudioStream_close(candidate);
                }
                continue;
            }
            if (attempt.sharing == AAUDIO_SHARING_MODE_SHARED) {
                const int32_t candidateScore = scoreSharedCandidate(candidate);
                if (fallbackShared != nullptr && bestSharedScore >= candidateScore) {
                    AAudioStream_close(candidate);
                    opened = fallbackShared;
                    fallbackShared = nullptr;
                    break;
                }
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
    const int32_t safeMult = std::max(2, std::min(burstMultiplier, 64));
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

const char* CinencciAAudioEngine::errorCodeToText(int32_t code) {
    return AAudio_convertResultToText(static_cast<aaudio_result_t>(code));
}

bool CinencciAAudioEngine::start() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_ || isDisconnected_.load(std::memory_order_acquire)) return false;
    abortWrites_.store(false, std::memory_order_release);
    isPaused_.store(false, std::memory_order_release);
    armFadeInRampLocked();
    isRunning_.store(true, std::memory_order_release);

    const aaudio_result_t res = AAudioStream_requestStart(stream_);
    if (res != AAUDIO_OK) {
        lastErrorCode_.store(res, std::memory_order_release);
        isRunning_.store(false, std::memory_order_release);
        ALOGE("AAudioStream_requestStart failed: %s", AAudio_convertResultToText(res));
        return false;
    }

    aaudio_stream_state_t state = AAudioStream_getState(stream_);
    int waitAttempt = 0;
    while (state == AAUDIO_STREAM_STATE_STARTING && waitAttempt < 2) {
        if (abortWrites_.load(std::memory_order_acquire) ||
            isDisconnected_.load(std::memory_order_acquire)) {
            break;
        }
        waitAttempt++;
        aaudio_stream_state_t nextState = state;
        const aaudio_result_t waitRes = AAudioStream_waitForStateChange(
            stream_,
            AAUDIO_STREAM_STATE_STARTING,
            &nextState,
            400 * 1000000LL
        );
        state = (waitRes == AAUDIO_OK) ? nextState : AAudioStream_getState(stream_);
    }

    if (state == AAUDIO_STREAM_STATE_DISCONNECTED) {
        isDisconnected_.store(true, std::memory_order_release);
        isRunning_.store(false, std::memory_order_release);
        lastErrorCode_.store(AAUDIO_ERROR_DISCONNECTED, std::memory_order_release);
        ALOGW("AAudio stream disconnected during startup transition");
        return false;
    }

    if (state == AAUDIO_STREAM_STATE_CLOSED ||
        state == AAUDIO_STREAM_STATE_CLOSING ||
        state == AAUDIO_STREAM_STATE_STOPPED ||
        state == AAUDIO_STREAM_STATE_UNINITIALIZED) {
        isRunning_.store(false, std::memory_order_release);
        ALOGW("AAudio stream failed to enter STARTED state (state=%d)", state);
        return false;
    }

    ALOGI("AAudio stream transitioned to state=%d (pre-roll frames=%d)", state, getRingBufferFilledFrames());
    return true;
}

bool CinencciAAudioEngine::pause() {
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

bool CinencciAAudioEngine::flush() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_) return false;
    abortWrites_.store(true, std::memory_order_release);

    const bool wasPaused = isPaused_.load(std::memory_order_acquire);
    isPaused_.store(true, std::memory_order_release);
    AAudioStream_requestPause(stream_);
    aaudio_stream_state_t state = AAUDIO_STREAM_STATE_UNINITIALIZED;
    AAudioStream_waitForStateChange(stream_, AAUDIO_STREAM_STATE_PAUSING, &state, 80 * 1000000LL);

    ringBuffer_.reset();
    aaudio_stream_state_t postPauseState = AAudioStream_getState(stream_);
    if (postPauseState == AAUDIO_STREAM_STATE_PAUSING) {
        AAudioStream_waitForStateChange(stream_, AAUDIO_STREAM_STATE_PAUSING, &postPauseState, 60 * 1000000LL);
    }
    if (postPauseState == AAUDIO_STREAM_STATE_PAUSED || postPauseState == AAUDIO_STREAM_STATE_STOPPED) {
        AAudioStream_requestFlush(stream_);
        AAudioStream_waitForStateChange(stream_, AAUDIO_STREAM_STATE_FLUSHING, &state, 100 * 1000000LL);
    }

    abortWrites_.store(false, std::memory_order_release);
    if (!wasPaused && isRunning_.load(std::memory_order_acquire)) {
        armFadeInRampLocked();
        isPaused_.store(false, std::memory_order_release);
        AAudioStream_requestStart(stream_);
    }
    return true;
}

bool CinencciAAudioEngine::drain(int32_t timeoutMs) {
    if (!isOpen_.load(std::memory_order_acquire) ||
        !isRunning_.load(std::memory_order_acquire) ||
        isDisconnected_.load(std::memory_order_acquire)) {
        return false;
    }

    const int32_t safeTimeoutMs = (timeoutMs > 0) ? timeoutMs : 1500;
    const auto startClock = std::chrono::steady_clock::now();
    auto elapsedMs = [&]() -> int32_t {
        return static_cast<int32_t>(
            std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - startClock
            ).count()
        );
    };

    // Phase 1: Wait for the 1 MiB lock-free ring buffer to finish feeding onDataCallback
    while (elapsedMs() < safeTimeoutMs) {
        if (abortWrites_.load(std::memory_order_acquire) ||
            !isOpen_.load(std::memory_order_acquire) ||
            !isRunning_.load(std::memory_order_acquire) ||
            isPaused_.load(std::memory_order_acquire) ||
            isDisconnected_.load(std::memory_order_acquire)) {
            return false;
        }
        const int32_t bpf = bytesPerFrame_.load(std::memory_order_acquire);
        const size_t minFrameBytes = static_cast<size_t>(bpf > 0 ? bpf : 4);
        if (ringBuffer_.availableRead() < minFrameBytes) {
            break;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(10));
    }

    // Phase 2: Wait for already-written AAudio stream frames to play out completely
    int64_t lastFramesRead = -1;
    int32_t stagnantMs = 0;
    int32_t tailSampleRate = actualSampleRate_.load(std::memory_order_acquire);
    int32_t tailBurstFrames = framesPerBurst_.load(std::memory_order_acquire);
    bool drainedToWritten = false;
    while (elapsedMs() < safeTimeoutMs) {
        if (abortWrites_.load(std::memory_order_acquire) ||
            !isOpen_.load(std::memory_order_acquire) ||
            !isRunning_.load(std::memory_order_acquire) ||
            isPaused_.load(std::memory_order_acquire) ||
            isDisconnected_.load(std::memory_order_acquire)) {
            return false;
        }

        int64_t written = 0;
        int64_t read = 0;
        int32_t burst = 0;
        aaudio_stream_state_t state = AAUDIO_STREAM_STATE_UNINITIALIZED;
        {
            std::lock_guard<std::mutex> lock(streamMutex_);
            if (!stream_) break;
            state = AAudioStream_getState(stream_);
            written = AAudioStream_getFramesWritten(stream_);
            read = AAudioStream_getFramesRead(stream_);
            burst = AAudioStream_getFramesPerBurst(stream_);
        }
        if (burst > 0) tailBurstFrames = burst;
        if (state != AAUDIO_STREAM_STATE_STARTED && state != AAUDIO_STREAM_STATE_STARTING) {
            break;
        }
        if (read >= written) {
            drainedToWritten = true;
            break;
        }
        if (read == lastFramesRead) {
            stagnantMs += 10;
            if (stagnantMs >= 500) {
                break;
            }
        } else {
            lastFramesRead = read;
            stagnantMs = 0;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(10));
    }

    // Allow the final DMA hardware FIFO burst to clear cleanly before stopping the stream
    if (drainedToWritten && elapsedMs() < safeTimeoutMs) {
        const int32_t sr = (tailSampleRate > 0) ? tailSampleRate : 48000;
        const int32_t burstTailMs = std::max(15, std::min(120, static_cast<int32_t>((tailBurstFrames * 2000LL) / sr)));
        const int32_t steps = burstTailMs / 10;
        for (int s = 0; s < steps && elapsedMs() < safeTimeoutMs; ++s) {
            if (abortWrites_.load(std::memory_order_acquire) ||
                isPaused_.load(std::memory_order_acquire) ||
                isDisconnected_.load(std::memory_order_acquire)) {
                return false;
            }
            std::this_thread::sleep_for(std::chrono::milliseconds(10));
        }
    }

    return true;
}

bool CinencciAAudioEngine::stop() {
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

bool CinencciAAudioEngine::prepareForReuse(int32_t burstMultiplier) {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_ || !isOpen_.load(std::memory_order_acquire) || isDisconnected_.load(std::memory_order_acquire)) {
        return false;
    }

    aaudio_stream_state_t state = AAudioStream_getState(stream_);
    if (state == AAUDIO_STREAM_STATE_DISCONNECTED ||
        state == AAUDIO_STREAM_STATE_CLOSED ||
        state == AAUDIO_STREAM_STATE_CLOSING ||
        state == AAUDIO_STREAM_STATE_UNINITIALIZED) {
        isDisconnected_.store(true, std::memory_order_release);
        isOpen_.store(false, std::memory_order_release);
        return false;
    }

    if (state == AAUDIO_STREAM_STATE_STARTED ||
        state == AAUDIO_STREAM_STATE_STARTING ||
        state == AAUDIO_STREAM_STATE_PAUSING ||
        state == AAUDIO_STREAM_STATE_PAUSED ||
        isRunning_.load(std::memory_order_acquire)) {
        abortWrites_.store(true, std::memory_order_release);
        isRunning_.store(false, std::memory_order_release);
        isPaused_.store(false, std::memory_order_release);
        AAudioStream_requestStop(stream_);
        aaudio_stream_state_t nextState = state;
        AAudioStream_waitForStateChange(stream_, AAUDIO_STREAM_STATE_STOPPING, &nextState, 80 * 1000000LL);
        state = AAudioStream_getState(stream_);
    }

    if (state == AAUDIO_STREAM_STATE_DISCONNECTED ||
        state == AAUDIO_STREAM_STATE_CLOSED ||
        state == AAUDIO_STREAM_STATE_CLOSING) {
        isDisconnected_.store(true, std::memory_order_release);
        isOpen_.store(false, std::memory_order_release);
        return false;
    }

    ringBuffer_.reset();
    abortWrites_.store(false, std::memory_order_release);
    isRunning_.store(false, std::memory_order_release);
    isPaused_.store(false, std::memory_order_release);
    lastErrorCode_.store(AAUDIO_OK, std::memory_order_release);
    callbackUnderruns_.store(0, std::memory_order_release);
    fadeRemainingFrames_.store(0, std::memory_order_release);
    fadeTotalFrames_.store(0, std::memory_order_release);
    lastXRunCount_.store(AAudioStream_getXRunCount(stream_), std::memory_order_release);

    const int32_t burst = AAudioStream_getFramesPerBurst(stream_);
    const int32_t safeMult = std::max(2, std::min(burstMultiplier, 64));
    if (burst > 0) {
        const int32_t capacity = AAudioStream_getBufferCapacityInFrames(stream_);
        const int32_t desired = std::min(capacity, burst * safeMult);
        if (desired > 0) {
            AAudioStream_setBufferSizeInFrames(stream_, desired);
        }
    }
    return true;
}

void CinencciAAudioEngine::armFadeInRampLocked() {
    if (bypassProcessing_.load(std::memory_order_acquire) ||
        dsdSilenceMode_.load(std::memory_order_acquire) > 0) {
        fadeTotalFrames_.store(0, std::memory_order_release);
        fadeRemainingFrames_.store(0, std::memory_order_release);
        return;
    }
    const int32_t sr = std::max(8000, actualSampleRate_.load(std::memory_order_relaxed));
    const int32_t rampFrames = std::clamp(sr / 400, 48, 512);
    fadeTotalFrames_.store(rampFrames, std::memory_order_release);
    fadeRemainingFrames_.store(rampFrames, std::memory_order_release);
}

void CinencciAAudioEngine::abortWrites() {
    abortWrites_.store(true, std::memory_order_release);
}

void CinencciAAudioEngine::closeStream() {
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

void CinencciAAudioEngine::setDuckGain(float gain) {
    if (gain < 0.0f) gain = 0.0f;
    if (gain > 1.0f) gain = 1.0f;
    duckGain_.store(gain, std::memory_order_release);
}

int32_t CinencciAAudioEngine::writeRawBytes(const uint8_t* data, int32_t byteCount) {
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

void CinencciAAudioEngine::tuneXRunsLocked() {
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

int32_t CinencciAAudioEngine::getOutputLatencyMs() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_) return 0;
    const int32_t sr = std::max(8000, actualSampleRate_.load(std::memory_order_acquire));
    const int32_t ringFrames = getRingBufferFilledFrames();
    const int64_t written = AAudioStream_getFramesWritten(stream_);
    const int64_t read = AAudioStream_getFramesRead(stream_);
    const int32_t cap = std::max(0, AAudioStream_getBufferCapacityInFrames(stream_));
    const int32_t safeCap = std::max(cap, std::max(0, framesPerBurst_.load(std::memory_order_acquire) * 2));
    int64_t hwQueuedFrames = std::max<int64_t>(0, written - read);
    if (safeCap > 0) {
        hwQueuedFrames = std::min<int64_t>(hwQueuedFrames, static_cast<int64_t>(safeCap));
    }

    int64_t tsFramePos = 0;
    int64_t tsTimeNs = 0;
    if (AAudioStream_getTimestamp(stream_, CLOCK_MONOTONIC, &tsFramePos, &tsTimeNs) == AAUDIO_OK &&
        tsFramePos > 0 && tsTimeNs > 0 && written >= tsFramePos && safeCap > 0) {
        const int64_t tsDelta = written - tsFramePos;
        if (tsDelta <= static_cast<int64_t>(safeCap) && tsDelta <= (hwQueuedFrames * 2 + 256)) {
            hwQueuedFrames = std::max(hwQueuedFrames, tsDelta);
        }
    }

    const int64_t totalFrames = static_cast<int64_t>(ringFrames) + hwQueuedFrames;
    const int64_t latencyMs = (totalFrames * 1000LL) / sr;
    return static_cast<int32_t>(std::max<int64_t>(0, std::min<int64_t>(latencyMs, 1500)));
}

AAudioTelemetrySnapshot CinencciAAudioEngine::getTelemetry() {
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
        const int32_t sr = std::max(8000, snap.sampleRate);
        const int32_t ringFrames = getRingBufferFilledFrames();
        const int32_t safeCap = std::max(snap.bufferCapacityInFrames, std::max(0, snap.framesPerBurst * 2));
        int64_t hwQueued = std::max<int64_t>(0, snap.framesWrittenToStream - snap.framesReadByHal);
        if (safeCap > 0) {
            hwQueued = std::min<int64_t>(hwQueued, static_cast<int64_t>(safeCap));
        }
        int64_t tsPos = 0;
        int64_t tsNs = 0;
        if (AAudioStream_getTimestamp(stream_, CLOCK_MONOTONIC, &tsPos, &tsNs) == AAUDIO_OK &&
            tsPos > 0 && tsNs > 0 && snap.framesWrittenToStream >= tsPos && safeCap > 0) {
            const int64_t tsDelta = snap.framesWrittenToStream - tsPos;
            if (tsDelta <= static_cast<int64_t>(safeCap) && tsDelta <= (hwQueued * 2 + 256)) {
                hwQueued = std::max(hwQueued, tsDelta);
            }
        }
        snap.outputLatencyMs = static_cast<int32_t>(
            std::max<int64_t>(0, std::min<int64_t>(((ringFrames + hwQueued) * 1000LL) / sr, 1500))
        );
    }
    return snap;
}

aaudio_data_callback_result_t CinencciAAudioEngine::onDataCallback(
    AAudioStream* /*stream*/,
    void* userData,
    void* audioData,
    int32_t numFrames
) {
    auto* engine = static_cast<CinencciAAudioEngine*>(userData);
    if (!engine || !audioData || numFrames <= 0) {
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }

    const int32_t bpf = engine->bytesPerFrame_.load(std::memory_order_acquire);
    const size_t bytesNeeded = static_cast<size_t>(numFrames) * static_cast<size_t>(bpf);
    auto* out = static_cast<uint8_t*>(audioData);

    const int32_t silenceMode = engine->dsdSilenceMode_.load(std::memory_order_relaxed);
    const int32_t ch = std::max(1, engine->actualChannelCount_.load(std::memory_order_relaxed));
    const auto fmt = static_cast<aaudio_format_t>(engine->actualFormat_.load(std::memory_order_relaxed));

    auto fillSilence = [&](uint8_t* dst, size_t byteLen) {
        if (byteLen == 0) return;
        if (silenceMode == 1) {
            std::memset(dst, 0x69, byteLen);
        } else if (silenceMode == 2) {
            const size_t bps = (fmt == AAUDIO_FORMAT_PCM_I24_PACKED) ? 3u : 4u;
            const size_t stride = static_cast<size_t>(ch) * bps;
            if (stride == 0) {
                std::memset(dst, 0x69, byteLen);
                return;
            }
            bool odd = engine->dopIdleOddFrame_.load(std::memory_order_relaxed);
            size_t pos = 0;
            while (pos + stride <= byteLen) {
                const uint8_t marker = odd ? 0xFAu : 0x05u;
                odd = !odd;
                for (int32_t c = 0; c < ch; ++c) {
                    if (bps == 4u) {
                        dst[pos + 0] = 0x00u;
                        dst[pos + 1] = 0x69u;
                        dst[pos + 2] = 0x69u;
                        dst[pos + 3] = marker;
                    } else {
                        dst[pos + 0] = 0x69u;
                        dst[pos + 1] = 0x69u;
                        dst[pos + 2] = marker;
                    }
                    pos += bps;
                }
            }
            if (pos < byteLen) {
                std::memset(dst + pos, 0x69, byteLen - pos);
            }
            engine->dopIdleOddFrame_.store(odd, std::memory_order_relaxed);
        } else {
            std::memset(dst, 0, byteLen);
        }
    };

    if (!engine->isRunning_.load(std::memory_order_acquire) ||
        engine->isPaused_.load(std::memory_order_acquire) ||
        engine->abortWrites_.load(std::memory_order_acquire)) {
        fillSilence(out, bytesNeeded);
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }

    const size_t readBytes = engine->ringBuffer_.readAligned(out, bytesNeeded, static_cast<size_t>(bpf));
    if (readBytes < bytesNeeded) {
        fillSilence(out + readBytes, bytesNeeded - readBytes);
        if (readBytes > 0) {
            engine->callbackUnderruns_.fetch_add(1, std::memory_order_relaxed);
        }
    }

    // Unity gain / DoP / Native DSD passthrough never touches sample bits
    const bool bypassAll = engine->bypassProcessing_.load(std::memory_order_relaxed) || (silenceMode > 0);
    if (bypassAll) {
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }

    // Raised-cosine fade-in + optional system ducking gain for normal PCM paths
    const float gain = engine->duckGain_.load(std::memory_order_relaxed);
    int32_t fadeRem = engine->fadeRemainingFrames_.load(std::memory_order_acquire);
    const int32_t fadeTot = engine->fadeTotalFrames_.load(std::memory_order_relaxed);
    const bool applyRamp = (fadeRem > 0 && fadeTot > 0);
    const size_t readFrames = (bpf > 0) ? (readBytes / static_cast<size_t>(bpf)) : 0;

    auto raisedCosineRamp = [&](int32_t rem, int32_t tot) -> float {
        const double progress = static_cast<double>(tot - rem + 1) / static_cast<double>(tot);
        const double clamped = std::clamp(progress, 0.0, 1.0);
        return static_cast<float>(0.5 * (1.0 - std::cos(3.14159265358979323846 * clamped)));
    };

    if ((gain < 0.999f || applyRamp) && readFrames > 0) {
        const size_t maxSamples = readBytes / static_cast<size_t>(bytesPerSample(fmt));

        if (fmt == AAUDIO_FORMAT_PCM_FLOAT) {
            auto* samples = static_cast<float*>(audioData);
            for (size_t f = 0; f < readFrames; ++f) {
                float frameScale = gain;
                if (fadeRem > 0 && fadeTot > 0) {
                    frameScale *= raisedCosineRamp(fadeRem, fadeTot);
                    --fadeRem;
                }
                const size_t base = f * static_cast<size_t>(ch);
                for (int32_t c = 0; c < ch && (base + static_cast<size_t>(c)) < maxSamples; ++c) {
                    samples[base + static_cast<size_t>(c)] *= frameScale;
                }
            }
        } else if (fmt == AAUDIO_FORMAT_PCM_I16) {
            auto* samples = static_cast<int16_t*>(audioData);
            for (size_t f = 0; f < readFrames; ++f) {
                float frameScale = gain;
                if (fadeRem > 0 && fadeTot > 0) {
                    frameScale *= raisedCosineRamp(fadeRem, fadeTot);
                    --fadeRem;
                }
                const size_t base = f * static_cast<size_t>(ch);
                for (int32_t c = 0; c < ch && (base + static_cast<size_t>(c)) < maxSamples; ++c) {
                    samples[base + static_cast<size_t>(c)] =
                        static_cast<int16_t>(static_cast<float>(samples[base + static_cast<size_t>(c)]) * frameScale);
                }
            }
        } else if (fmt == AAUDIO_FORMAT_PCM_I32) {
            auto* samples = static_cast<int32_t*>(audioData);
            for (size_t f = 0; f < readFrames; ++f) {
                double frameScale = static_cast<double>(gain);
                if (fadeRem > 0 && fadeTot > 0) {
                    frameScale *= static_cast<double>(raisedCosineRamp(fadeRem, fadeTot));
                    --fadeRem;
                }
                const size_t base = f * static_cast<size_t>(ch);
                for (int32_t c = 0; c < ch && (base + static_cast<size_t>(c)) < maxSamples; ++c) {
                    samples[base + static_cast<size_t>(c)] =
                        static_cast<int32_t>(static_cast<double>(samples[base + static_cast<size_t>(c)]) * frameScale);
                }
            }
        } else if (fmt == AAUDIO_FORMAT_PCM_I24_PACKED) {
            for (size_t f = 0; f < readFrames; ++f) {
                float frameScale = gain;
                if (fadeRem > 0 && fadeTot > 0) {
                    frameScale *= raisedCosineRamp(fadeRem, fadeTot);
                    --fadeRem;
                }
                const size_t frameByteBase = f * static_cast<size_t>(ch) * 3u;
                for (int32_t c = 0; c < ch; ++c) {
                    const size_t i = frameByteBase + static_cast<size_t>(c) * 3u;
                    if (i + 2 >= readBytes) break;
                    int32_t v = (static_cast<int32_t>(static_cast<int8_t>(out[i + 2])) << 16) |
                                (static_cast<int32_t>(out[i + 1]) << 8) |
                                static_cast<int32_t>(out[i]);
                    v = static_cast<int32_t>(static_cast<float>(v) * frameScale);
                    out[i] = static_cast<uint8_t>(v & 0xFF);
                    out[i + 1] = static_cast<uint8_t>((v >> 8) & 0xFF);
                    out[i + 2] = static_cast<uint8_t>((v >> 16) & 0xFF);
                }
            }
        }

        if (applyRamp) {
            engine->fadeRemainingFrames_.store(std::max(0, fadeRem), std::memory_order_release);
        }
    }

    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

void CinencciAAudioEngine::onErrorCallback(
    AAudioStream* /*stream*/,
    void* userData,
    aaudio_result_t error
) {
    auto* engine = static_cast<CinencciAAudioEngine*>(userData);
    if (!engine) return;
    ALOGW("AAudio errorCallback fired: %d (%s)", error, AAudio_convertResultToText(error));
    engine->lastErrorCode_.store(error, std::memory_order_release);
    if (error == AAUDIO_ERROR_DISCONNECTED ||
        error == AAUDIO_ERROR_TIMEOUT ||
        error == AAUDIO_ERROR_NO_SERVICE ||
        error == AAUDIO_ERROR_INVALID_STATE) {
        engine->isDisconnected_.store(true, std::memory_order_release);
        engine->abortWrites_.store(true, std::memory_order_release);
        engine->recoveryEvents_.fetch_add(1, std::memory_order_relaxed);
    }
}

} // namespace cinencci
