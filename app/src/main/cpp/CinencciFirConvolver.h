#ifndef CINENCCI_FIR_CONVOLVER_H
#define CINENCCI_FIR_CONVOLVER_H

#include "kiss_fftr.h"
#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace cinencci {

enum class FirEngineMode : int32_t {
    BYPASS = 0,
    DIRECT_FIR = 1,
    PARTITIONED_FFT = 2
};

struct FirRuntimeMetrics {
    int32_t mode = 0;
    int32_t tapCount = 0;
    int32_t channelCount = 2;
    int32_t sampleRateHz = 48000;
    int32_t numTiers = 0;
    int32_t totalPartitions = 0;
    int64_t memoryBytes = 0;
    float lastBlockTimeUs = 0.0f;
    float avgBlockTimeUs = 0.0f;
    float cpuLoadPercent = 0.0f;
    std::string partitionSummary;
};

struct FirBenchmarkResult {
    bool passed = false;
    bool memoryAllocated = false;
    int32_t tapCount = 0;
    int64_t memoryBytes = 0;
    float avgBlockTimeUs = 0.0f;
    float maxBlockTimeUs = 0.0f;
    float deadlineUs = 0.0f;
    float cpuLoadPercent = 0.0f;
    std::string partitionSummary;
};

class CinencciFirConvolver {
public:
    static constexpr int32_t kHeadBlockSize = 128;
    static constexpr int32_t kDirectThresholdTaps = 256;

    CinencciFirConvolver();
    ~CinencciFirConvolver();

    CinencciFirConvolver(const CinencciFirConvolver&) = delete;
    CinencciFirConvolver& operator=(const CinencciFirConvolver&) = delete;

    /**
     * Builds a new convolution plan off the audio thread and schedules it for
     * lock-free, allocation-free swap on the next processStereo() call.
     */
    bool configure(
        const float* leftTaps,
        const float* rightTaps,
        int32_t tapCount,
        int32_t channelCount,
        int32_t sampleRateHz,
        int32_t expectedBufferFrames
    );

    void clear();

    /**
     * Real-time audio thread processing: zero heap allocations, zero locks,
     * zero I/O, zero deallocations.
     */
    void processStereo(
        const float* inLeft,
        const float* inRight,
        float* outLeft,
        float* outRight,
        int32_t numFrames,
        float wetMix,
        float preGainLinear
    );

    void resetState();

    FirRuntimeMetrics getMetrics() const;

    static FirBenchmarkResult benchmarkTapCount(
        int32_t tapCount,
        int32_t sampleRateHz,
        int32_t bufferFrames,
        int32_t iterations,
        float maxAllowedCpuPercent
    );

    static int64_t estimateMemoryBytes(int32_t tapCount, int32_t channelCount);

private:
    struct FftTierState {
        int32_t blockSize = 0;        // P
        int32_t fftSize = 0;          // 2 * P
        int32_t numBins = 0;          // P + 1
        int32_t startTap = 0;
        int32_t numParts = 0;
        int32_t hopsPerBlock = 1;     // P / kHeadBlockSize
        int32_t fdlDepth = 1;
        int32_t fdlHead = 0;

        kiss_fftr_cfg fwdCfg = nullptr;
        kiss_fftr_cfg invCfg = nullptr;

        // Flattened [part * numBins] for L and R
        std::vector<kiss_fft_cpx> irSpecL;
        std::vector<kiss_fft_cpx> irSpecR;
        bool stereoSharedIr = false;

        // Frequency-domain delay line: [fdlDepth * numBins] per channel
        std::vector<kiss_fft_cpx> fdlL;
        std::vector<kiss_fft_cpx> fdlR;

        // Pre-allocated scratch buffers (never resized in process)
        std::vector<kiss_fft_scalar> timeBuf;
        std::vector<kiss_fft_cpx> accumL;
        std::vector<kiss_fft_cpx> accumR;

        // Amortized scheduler state for P > kHeadBlockSize
        bool jobActive = false;
        uint64_t jobSnapEnd = 0;
        uint64_t jobOutBase = 0;
        int32_t jobStep = 0;
        int32_t jobNextPart = 0;

        ~FftTierState();
        FftTierState() = default;
        FftTierState(FftTierState&& other) noexcept;
        FftTierState& operator=(FftTierState&& other) noexcept;
        FftTierState(const FftTierState&) = delete;
        FftTierState& operator=(const FftTierState&) = delete;
    };

    struct FirPlan {
        FirEngineMode mode = FirEngineMode::BYPASS;
        int32_t tapCount = 0;
        int32_t channelCount = 2;
        int32_t sampleRateHz = 48000;
        int32_t expectedBufferFrames = 256;
        int64_t memoryBytes = 0;
        std::string partitionSummary;

        // Direct FIR storage (time-reversed taps + 2x mirrored linear ring for branchless SIMD dot-product)
        int32_t directLen = 0;
        int32_t directRingSize = 0;
        int32_t directRingMask = 0;
        int32_t directWritePos = 0;
        std::vector<float> directTapsRevL;
        std::vector<float> directTapsRevR;
        std::vector<float> directRingL;
        std::vector<float> directRingR;

        // Continuous sample history & output accumulator rings for NUPOLS
        std::vector<float> histRingL;
        std::vector<float> histRingR;
        int32_t histMask = 0;

        std::vector<float> outRingL;
        std::vector<float> outRingR;
        int32_t outMask = 0;

        uint64_t totalFrames = 0;
        uint64_t globalHop = 0;
        int32_t hopPos = 0;

        std::vector<FftTierState> tiers;
    };

    static std::unique_ptr<FirPlan> buildPlan(
        const float* leftTaps,
        const float* rightTaps,
        int32_t tapCount,
        int32_t channelCount,
        int32_t sampleRateHz,
        int32_t expectedBufferFrames
    );

    static void resetPlanState(FirPlan* plan);
    static void processPlanStereo(
        FirPlan* plan,
        const float* inLeft,
        const float* inRight,
        float* outLeft,
        float* outRight,
        int32_t numFrames,
        float wetMix,
        float preGainLinear
    );
    static void stepImmediateTier0(FirPlan* plan, FftTierState& tier, uint64_t snapEnd);
    static void runAmortizedTierStep(FirPlan* plan, FftTierState& tier);
    static void computeFftFromHistory(
        const std::vector<float>& histRing,
        int32_t histMask,
        uint64_t snapEnd,
        FftTierState& tier,
        std::vector<kiss_fft_cpx>& fdl,
        int32_t fdlSlot
    );
    static void accumulateTierPartitions(
        FftTierState& tier,
        int32_t startPart,
        int32_t endPart,
        bool isRightChannel
    );

    FirPlan* activePlan_ = nullptr;
    std::atomic<FirPlan*> pendingPlan_{nullptr};
    std::atomic<FirPlan*> retiredPlan_{nullptr};
    std::atomic<bool> resetRequested_{false};

    // Lock-free metrics snapshots updated by audio thread
    std::atomic<int32_t> metricMode_{0};
    std::atomic<int32_t> metricTaps_{0};
    std::atomic<int32_t> metricChannels_{2};
    std::atomic<int32_t> metricSampleRate_{48000};
    std::atomic<int32_t> metricNumTiers_{0};
    std::atomic<int32_t> metricTotalParts_{0};
    std::atomic<int64_t> metricMemBytes_{0};
    std::atomic<float> metricLastUs_{0.0f};
    std::atomic<float> metricAvgUs_{0.0f};
    std::atomic<float> metricCpuLoadPct_{0.0f};
    mutable std::atomic<bool> summaryLock_{false};
    std::string activePartitionSummary_{"None"};
};

} // namespace cinencci

#endif // CINENCCI_FIR_CONVOLVER_H
