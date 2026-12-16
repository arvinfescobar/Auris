#include "CinencciFirConvolver.h"
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>
#include <new>
#include <sstream>

namespace cinencci {

namespace {

inline float sanitizeSample(float v) {
    return std::isfinite(v) ? v : 0.0f;
}

int32_t nextPowerOfTwo(int32_t v) {
    int32_t p = 1;
    while (p < v && p < (1 << 29)) {
        p <<= 1;
    }
    return p;
}

struct TierSpec {
    int32_t blockSize;
    int32_t startTap;
    int32_t maxEndTap;
};

constexpr TierSpec kNupolsTiers[] = {
    {128,   128,   1024},
    {512,   1024,  4096},
    {2048,  4096,  16384},
    {8192,  16384, 65536},
    {32768, 65536, 0x3FFFFFFF}
};

} // namespace

CinencciFirConvolver::FftTierState::~FftTierState() {
    if (fwdCfg) {
        kiss_fftr_free(fwdCfg);
        fwdCfg = nullptr;
    }
    if (invCfg) {
        kiss_fftr_free(invCfg);
        invCfg = nullptr;
    }
}

CinencciFirConvolver::FftTierState::FftTierState(FftTierState&& other) noexcept
    : blockSize(other.blockSize),
      fftSize(other.fftSize),
      numBins(other.numBins),
      startTap(other.startTap),
      numParts(other.numParts),
      hopsPerBlock(other.hopsPerBlock),
      fdlDepth(other.fdlDepth),
      fdlHead(other.fdlHead),
      fwdCfg(other.fwdCfg),
      invCfg(other.invCfg),
      irSpecL(std::move(other.irSpecL)),
      irSpecR(std::move(other.irSpecR)),
      stereoSharedIr(other.stereoSharedIr),
      fdlL(std::move(other.fdlL)),
      fdlR(std::move(other.fdlR)),
      timeBuf(std::move(other.timeBuf)),
      accumL(std::move(other.accumL)),
      accumR(std::move(other.accumR)),
      jobActive(other.jobActive),
      jobSnapEnd(other.jobSnapEnd),
      jobOutBase(other.jobOutBase),
      jobStep(other.jobStep),
      jobNextPart(other.jobNextPart) {
    other.fwdCfg = nullptr;
    other.invCfg = nullptr;
}

CinencciFirConvolver::FftTierState& CinencciFirConvolver::FftTierState::operator=(FftTierState&& other) noexcept {
    if (this != &other) {
        if (fwdCfg) kiss_fftr_free(fwdCfg);
        if (invCfg) kiss_fftr_free(invCfg);
        blockSize = other.blockSize;
        fftSize = other.fftSize;
        numBins = other.numBins;
        startTap = other.startTap;
        numParts = other.numParts;
        hopsPerBlock = other.hopsPerBlock;
        fdlDepth = other.fdlDepth;
        fdlHead = other.fdlHead;
        fwdCfg = other.fwdCfg;
        invCfg = other.invCfg;
        irSpecL = std::move(other.irSpecL);
        irSpecR = std::move(other.irSpecR);
        stereoSharedIr = other.stereoSharedIr;
        fdlL = std::move(other.fdlL);
        fdlR = std::move(other.fdlR);
        timeBuf = std::move(other.timeBuf);
        accumL = std::move(other.accumL);
        accumR = std::move(other.accumR);
        jobActive = other.jobActive;
        jobSnapEnd = other.jobSnapEnd;
        jobOutBase = other.jobOutBase;
        jobStep = other.jobStep;
        jobNextPart = other.jobNextPart;
        other.fwdCfg = nullptr;
        other.invCfg = nullptr;
    }
    return *this;
}

CinencciFirConvolver::CinencciFirConvolver() = default;

CinencciFirConvolver::~CinencciFirConvolver() {
    clear();
    FirPlan* retired = retiredPlan_.exchange(nullptr, std::memory_order_acq_rel);
    delete retired;
    FirPlan* pending = pendingPlan_.exchange(nullptr, std::memory_order_acq_rel);
    delete pending;
    delete activePlan_;
    activePlan_ = nullptr;
}

int64_t CinencciFirConvolver::estimateMemoryBytes(int32_t tapCount, int32_t channelCount) {
    if (tapCount <= 0) return 0;
    const int32_t ch = std::max<int32_t>(1, channelCount);
    if (tapCount <= kDirectThresholdTaps) {
        return static_cast<int64_t>(tapCount) * 8LL * ch + 4096LL;
    }

    int64_t total = 0;
    int32_t maxBlock = kHeadBlockSize;
    for (const auto& spec : kNupolsTiers) {
        if (tapCount <= spec.startTap) break;
        const int32_t tierEnd = std::min(tapCount, spec.maxEndTap);
        const int32_t len = tierEnd - spec.startTap;
        const int32_t numParts = (len + spec.blockSize - 1) / spec.blockSize;
        const int32_t numBins = spec.blockSize + 1;
        const int64_t partBytes = static_cast<int64_t>(numParts) * numBins * sizeof(kiss_fft_cpx);
        total += partBytes * (ch > 1 ? 2LL : 1LL);
        total += partBytes * 2LL;
        total += static_cast<int64_t>(spec.blockSize * 2) * sizeof(float) * 4LL;
        maxBlock = std::max(maxBlock, spec.blockSize);
    }
    const int32_t ringSize = nextPowerOfTwo(std::max<int32_t>(4 * maxBlock, 1024));
    total += static_cast<int64_t>(ringSize) * sizeof(float) * 4LL;
    return total;
}

std::unique_ptr<CinencciFirConvolver::FirPlan> CinencciFirConvolver::buildPlan(
    const float* leftTaps,
    const float* rightTaps,
    int32_t tapCount,
    int32_t channelCount,
    int32_t sampleRateHz,
    int32_t expectedBufferFrames
) {
    if (!leftTaps || tapCount <= 0) return nullptr;
    const float* rPtr = rightTaps ? rightTaps : leftTaps;

    try {
    auto plan = std::make_unique<FirPlan>();
    plan->tapCount = tapCount;
    plan->channelCount = std::max<int32_t>(1, channelCount);
    plan->sampleRateHz = std::clamp(sampleRateHz, 8000, 768000);
    plan->expectedBufferFrames = std::clamp(expectedBufferFrames, 32, 32768);

    bool lrIdentical = (rPtr == leftTaps);
    if (!lrIdentical) {
        lrIdentical = true;
        for (int32_t i = 0; i < tapCount; ++i) {
            if (std::fabs(leftTaps[i] - rPtr[i]) > 1e-7f) {
                lrIdentical = false;
                break;
            }
        }
    }

    if (tapCount <= kDirectThresholdTaps) {
        plan->mode = FirEngineMode::DIRECT_FIR;
        plan->directLen = tapCount;
        plan->directTapsRevL.resize(tapCount);
        plan->directTapsRevR.resize(tapCount);
        for (int32_t i = 0; i < tapCount; ++i) {
            plan->directTapsRevL[tapCount - 1 - i] = sanitizeSample(leftTaps[i]);
            plan->directTapsRevR[tapCount - 1 - i] = sanitizeSample(rPtr[i]);
        }
        const int32_t ringSz = nextPowerOfTwo(std::max<int32_t>(tapCount, 64));
        plan->directRingSize = ringSz;
        plan->directRingMask = ringSz - 1;
        // 2x mirrored linear buffer eliminates cyclic wraparound inside the inner MAC loop
        plan->directRingL.assign(static_cast<size_t>(ringSz) * 2, 0.0f);
        plan->directRingR.assign(static_cast<size_t>(ringSz) * 2, 0.0f);
        plan->memoryBytes = static_cast<int64_t>(tapCount * 2 + ringSz * 4) * sizeof(float);
        plan->partitionSummary = "Direct FIR (" + std::to_string(tapCount) + " taps)";
        return plan;
    }

    plan->mode = FirEngineMode::PARTITIONED_FFT;
    plan->directLen = kHeadBlockSize;
    plan->directTapsRevL.resize(kHeadBlockSize);
    plan->directTapsRevR.resize(kHeadBlockSize);
    for (int32_t i = 0; i < kHeadBlockSize; ++i) {
        plan->directTapsRevL[kHeadBlockSize - 1 - i] = sanitizeSample(leftTaps[i]);
        plan->directTapsRevR[kHeadBlockSize - 1 - i] = sanitizeSample(rPtr[i]);
    }
    const int32_t directRingSz = kHeadBlockSize;
    plan->directRingSize = directRingSz;
    plan->directRingMask = directRingSz - 1;
    plan->directRingL.assign(static_cast<size_t>(directRingSz) * 2, 0.0f);
    plan->directRingR.assign(static_cast<size_t>(directRingSz) * 2, 0.0f);

    int32_t maxBlock = kHeadBlockSize;
    int64_t memBytes = static_cast<int64_t>(kHeadBlockSize * 6) * sizeof(float);
    std::ostringstream summaryStream;
    summaryStream << "Direct(" << kHeadBlockSize << ")";

    for (const auto& spec : kNupolsTiers) {
        if (tapCount <= spec.startTap) break;
        const int32_t tierEnd = std::min(tapCount, spec.maxEndTap);
        const int32_t covered = tierEnd - spec.startTap;
        const int32_t numParts = (covered + spec.blockSize - 1) / spec.blockSize;
        if (numParts <= 0) continue;

        FftTierState tier;
        tier.blockSize = spec.blockSize;
        tier.fftSize = spec.blockSize * 2;
        tier.numBins = spec.blockSize + 1;
        tier.startTap = spec.startTap;
        tier.numParts = numParts;
        tier.hopsPerBlock = std::max<int32_t>(1, spec.blockSize / kHeadBlockSize);
        tier.fdlDepth = numParts;
        tier.fdlHead = 0;
        tier.stereoSharedIr = lrIdentical;

        tier.fwdCfg = kiss_fftr_alloc(tier.fftSize, 0, nullptr, nullptr);
        tier.invCfg = kiss_fftr_alloc(tier.fftSize, 1, nullptr, nullptr);
        if (!tier.fwdCfg || !tier.invCfg) {
            return nullptr;
        }

        tier.timeBuf.assign(tier.fftSize, 0.0f);
        tier.accumL.assign(tier.numBins, kiss_fft_cpx{0.0f, 0.0f});
        tier.accumR.assign(tier.numBins, kiss_fft_cpx{0.0f, 0.0f});
        tier.fdlL.assign(static_cast<size_t>(tier.fdlDepth) * tier.numBins, kiss_fft_cpx{0.0f, 0.0f});
        tier.fdlR.assign(static_cast<size_t>(tier.fdlDepth) * tier.numBins, kiss_fft_cpx{0.0f, 0.0f});
        tier.irSpecL.resize(static_cast<size_t>(numParts) * tier.numBins);
        if (!lrIdentical) {
            tier.irSpecR.resize(static_cast<size_t>(numParts) * tier.numBins);
        }

        const float invFftScale = 1.0f / static_cast<float>(tier.fftSize);
        for (int32_t p = 0; p < numParts; ++p) {
            const int32_t tapBase = spec.startTap + p * spec.blockSize;
            std::fill(tier.timeBuf.begin(), tier.timeBuf.end(), 0.0f);
            for (int32_t k = 0; k < spec.blockSize; ++k) {
                const int32_t tapIdx = tapBase + k;
                if (tapIdx < tierEnd) {
                    tier.timeBuf[k] = sanitizeSample(leftTaps[tapIdx]);
                }
            }
            kiss_fft_cpx* dstL = &tier.irSpecL[static_cast<size_t>(p) * tier.numBins];
            kiss_fftr(tier.fwdCfg, tier.timeBuf.data(), dstL);
            for (int32_t b = 0; b < tier.numBins; ++b) {
                dstL[b].r *= invFftScale;
                dstL[b].i *= invFftScale;
            }

            if (!lrIdentical) {
                std::fill(tier.timeBuf.begin(), tier.timeBuf.end(), 0.0f);
                for (int32_t k = 0; k < spec.blockSize; ++k) {
                    const int32_t tapIdx = tapBase + k;
                    if (tapIdx < tierEnd) {
                        tier.timeBuf[k] = sanitizeSample(rPtr[tapIdx]);
                    }
                }
                kiss_fft_cpx* dstR = &tier.irSpecR[static_cast<size_t>(p) * tier.numBins];
                kiss_fftr(tier.fwdCfg, tier.timeBuf.data(), dstR);
                for (int32_t b = 0; b < tier.numBins; ++b) {
                    dstR[b].r *= invFftScale;
                    dstR[b].i *= invFftScale;
                }
            }
        }

        memBytes += static_cast<int64_t>(tier.irSpecL.size() + tier.irSpecR.size() + tier.fdlL.size() + tier.fdlR.size()) * sizeof(kiss_fft_cpx);
        memBytes += static_cast<int64_t>(tier.timeBuf.size()) * sizeof(float);
        summaryStream << " + " << spec.blockSize << "x" << numParts;

        maxBlock = std::max(maxBlock, spec.blockSize);
        plan->tiers.push_back(std::move(tier));
    }

    const int32_t ringSize = nextPowerOfTwo(std::max<int32_t>(4 * maxBlock, 1024));
    plan->histRingL.assign(ringSize, 0.0f);
    plan->histRingR.assign(ringSize, 0.0f);
    plan->histMask = ringSize - 1;
    plan->outRingL.assign(ringSize, 0.0f);
    plan->outRingR.assign(ringSize, 0.0f);
    plan->outMask = ringSize - 1;
    memBytes += static_cast<int64_t>(ringSize * 4) * sizeof(float);

    plan->memoryBytes = memBytes;
    plan->partitionSummary = summaryStream.str();
    return plan;
    } catch (const std::bad_alloc&) {
        return nullptr;
    } catch (...) {
        return nullptr;
    }
}

bool CinencciFirConvolver::configure(
    const float* leftTaps,
    const float* rightTaps,
    int32_t tapCount,
    int32_t channelCount,
    int32_t sampleRateHz,
    int32_t expectedBufferFrames
) {
    FirPlan* retired = retiredPlan_.exchange(nullptr, std::memory_order_acq_rel);
    delete retired;

    auto newPlan = buildPlan(leftTaps, rightTaps, tapCount, channelCount, sampleRateHz, expectedBufferFrames);
    if (!newPlan) return false;

    const int32_t totalParts = [&]() {
        int32_t sum = 0;
        for (const auto& t : newPlan->tiers) sum += t.numParts;
        return sum;
    }();

    metricMode_.store(static_cast<int32_t>(newPlan->mode), std::memory_order_release);
    metricTaps_.store(newPlan->tapCount, std::memory_order_release);
    metricChannels_.store(newPlan->channelCount, std::memory_order_release);
    metricSampleRate_.store(newPlan->sampleRateHz, std::memory_order_release);
    metricNumTiers_.store(static_cast<int32_t>(newPlan->tiers.size()), std::memory_order_release);
    metricTotalParts_.store(totalParts, std::memory_order_release);
    metricMemBytes_.store(newPlan->memoryBytes, std::memory_order_release);
    while (summaryLock_.exchange(true, std::memory_order_acquire)) {}
    activePartitionSummary_ = newPlan->partitionSummary;
    summaryLock_.store(false, std::memory_order_release);

    FirPlan* oldPending = pendingPlan_.exchange(newPlan.release(), std::memory_order_acq_rel);
    delete oldPending;
    return true;
}

void CinencciFirConvolver::clear() {
    FirPlan* retired = retiredPlan_.exchange(nullptr, std::memory_order_acq_rel);
    delete retired;
    FirPlan* oldPending = pendingPlan_.exchange(nullptr, std::memory_order_acq_rel);
    delete oldPending;
    auto emptyPlan = std::make_unique<FirPlan>();
    emptyPlan->mode = FirEngineMode::BYPASS;
    emptyPlan->partitionSummary = "Bypass";
    FirPlan* oldPend = pendingPlan_.exchange(emptyPlan.release(), std::memory_order_acq_rel);
    delete oldPend;
    metricMode_.store(0, std::memory_order_release);
    metricTaps_.store(0, std::memory_order_release);
    metricNumTiers_.store(0, std::memory_order_release);
    metricTotalParts_.store(0, std::memory_order_release);
    metricMemBytes_.store(0, std::memory_order_release);
    metricLastUs_.store(0.0f, std::memory_order_release);
    metricAvgUs_.store(0.0f, std::memory_order_release);
    metricCpuLoadPct_.store(0.0f, std::memory_order_release);
}

void CinencciFirConvolver::resetState() {
    resetRequested_.store(true, std::memory_order_release);
}

void CinencciFirConvolver::resetPlanState(FirPlan* plan) {
    if (!plan) return;
    std::fill(plan->directRingL.begin(), plan->directRingL.end(), 0.0f);
    std::fill(plan->directRingR.begin(), plan->directRingR.end(), 0.0f);
    plan->directWritePos = 0;
    std::fill(plan->histRingL.begin(), plan->histRingL.end(), 0.0f);
    std::fill(plan->histRingR.begin(), plan->histRingR.end(), 0.0f);
    std::fill(plan->outRingL.begin(), plan->outRingL.end(), 0.0f);
    std::fill(plan->outRingR.begin(), plan->outRingR.end(), 0.0f);
    plan->totalFrames = 0;
    plan->globalHop = 0;
    plan->hopPos = 0;
    for (auto& tier : plan->tiers) {
        tier.fdlHead = 0;
        tier.jobActive = false;
        tier.jobSnapEnd = 0;
        tier.jobOutBase = 0;
        tier.jobStep = 0;
        tier.jobNextPart = 0;
        std::fill(tier.fdlL.begin(), tier.fdlL.end(), kiss_fft_cpx{0.0f, 0.0f});
        std::fill(tier.fdlR.begin(), tier.fdlR.end(), kiss_fft_cpx{0.0f, 0.0f});
        std::fill(tier.accumL.begin(), tier.accumL.end(), kiss_fft_cpx{0.0f, 0.0f});
        std::fill(tier.accumR.begin(), tier.accumR.end(), kiss_fft_cpx{0.0f, 0.0f});
    }
}

void CinencciFirConvolver::computeFftFromHistory(
    const std::vector<float>& histRing,
    int32_t histMask,
    uint64_t snapEnd,
    FftTierState& tier,
    std::vector<kiss_fft_cpx>& fdl,
    int32_t fdlSlot
) {
    const int64_t startIdx = static_cast<int64_t>(snapEnd) - static_cast<int64_t>(tier.fftSize);
    float* __restrict tb = tier.timeBuf.data();
    const float* __restrict hr = histRing.data();
    const int32_t ringLen = histMask + 1;

    int32_t i = 0;
    if (startIdx < 0) {
        const int32_t zeroPrefix = static_cast<int32_t>(std::min<int64_t>(-startIdx, tier.fftSize));
        std::memset(tb, 0, static_cast<size_t>(zeroPrefix) * sizeof(float));
        i = zeroPrefix;
    }

    int32_t rem = tier.fftSize - i;
    if (rem > 0) {
        const int64_t firstGlobal = startIdx + i;
        int32_t offset = static_cast<int32_t>(firstGlobal & histMask);
        const int32_t firstChunk = std::min(rem, ringLen - offset);
        std::memcpy(tb + i, hr + offset, static_cast<size_t>(firstChunk) * sizeof(float));
        rem -= firstChunk;
        i += firstChunk;
        if (rem > 0) {
            std::memcpy(tb + i, hr, static_cast<size_t>(rem) * sizeof(float));
        }
    }

    kiss_fft_cpx* dst = &fdl[static_cast<size_t>(fdlSlot) * tier.numBins];
    kiss_fftr(tier.fwdCfg, tb, dst);
}

void CinencciFirConvolver::accumulateTierPartitions(
    FftTierState& tier,
    int32_t startPart,
    int32_t endPart,
    bool isRightChannel
) {
    const int32_t depth = tier.fdlDepth;
    const int32_t bins = tier.numBins;
    const auto& irSpec = (isRightChannel && !tier.stereoSharedIr) ? tier.irSpecR : tier.irSpecL;
    const auto& fdl = isRightChannel ? tier.fdlR : tier.fdlL;
    auto& accum = isRightChannel ? tier.accumR : tier.accumL;
    kiss_fft_cpx* __restrict acc = accum.data();

    for (int32_t p = startPart; p < endPart; ++p) {
        int32_t fdlSlot = tier.fdlHead - p;
        while (fdlSlot < 0) fdlSlot += depth;
        const kiss_fft_cpx* __restrict x = &fdl[static_cast<size_t>(fdlSlot) * bins];
        const kiss_fft_cpx* __restrict h = &irSpec[static_cast<size_t>(p) * bins];

        int32_t b = 0;
        for (; b + 3 < bins; b += 4) {
            const float xr0 = x[b].r,     xi0 = x[b].i,     hr0 = h[b].r,     hi0 = h[b].i;
            const float xr1 = x[b + 1].r, xi1 = x[b + 1].i, hr1 = h[b + 1].r, hi1 = h[b + 1].i;
            const float xr2 = x[b + 2].r, xi2 = x[b + 2].i, hr2 = h[b + 2].r, hi2 = h[b + 2].i;
            const float xr3 = x[b + 3].r, xi3 = x[b + 3].i, hr3 = h[b + 3].r, hi3 = h[b + 3].i;

            acc[b].r     += xr0 * hr0 - xi0 * hi0;
            acc[b].i     += xr0 * hi0 + xi0 * hr0;
            acc[b + 1].r += xr1 * hr1 - xi1 * hi1;
            acc[b + 1].i += xr1 * hi1 + xi1 * hr1;
            acc[b + 2].r += xr2 * hr2 - xi2 * hi2;
            acc[b + 2].i += xr2 * hi2 + xi2 * hr2;
            acc[b + 3].r += xr3 * hr3 - xi3 * hi3;
            acc[b + 3].i += xr3 * hi3 + xi3 * hr3;
        }
        for (; b < bins; ++b) {
            const float xr = x[b].r;
            const float xi = x[b].i;
            const float hr = h[b].r;
            const float hi = h[b].i;
            acc[b].r += xr * hr - xi * hi;
            acc[b].i += xr * hi + xi * hr;
        }
    }
}

void CinencciFirConvolver::stepImmediateTier0(FirPlan* plan, FftTierState& tier, uint64_t snapEnd) {
    const int32_t fdlSlot = tier.fdlHead;
    computeFftFromHistory(plan->histRingL, plan->histMask, snapEnd, tier, tier.fdlL, fdlSlot);
    computeFftFromHistory(plan->histRingR, plan->histMask, snapEnd, tier, tier.fdlR, fdlSlot);

    std::fill(tier.accumL.begin(), tier.accumL.end(), kiss_fft_cpx{0.0f, 0.0f});
    std::fill(tier.accumR.begin(), tier.accumR.end(), kiss_fft_cpx{0.0f, 0.0f});
    accumulateTierPartitions(tier, 0, tier.numParts, false);
    accumulateTierPartitions(tier, 0, tier.numParts, true);

    const uint64_t outBase = snapEnd;
    const int32_t outMask = plan->outMask;

    kiss_fftri(tier.invCfg, tier.accumL.data(), tier.timeBuf.data());
    for (int32_t i = 0; i < tier.blockSize; ++i) {
        const size_t dstIdx = static_cast<size_t>((outBase + static_cast<uint64_t>(i)) & outMask);
        plan->outRingL[dstIdx] += tier.timeBuf[tier.blockSize + i];
    }

    kiss_fftri(tier.invCfg, tier.accumR.data(), tier.timeBuf.data());
    for (int32_t i = 0; i < tier.blockSize; ++i) {
        const size_t dstIdx = static_cast<size_t>((outBase + static_cast<uint64_t>(i)) & outMask);
        plan->outRingR[dstIdx] += tier.timeBuf[tier.blockSize + i];
    }

    tier.fdlHead = (tier.fdlHead + 1) % tier.fdlDepth;
}

void CinencciFirConvolver::runAmortizedTierStep(FirPlan* plan, FftTierState& tier) {
    if (!tier.jobActive) return;

    if (tier.jobStep == 0) {
        const int32_t fdlSlot = tier.fdlHead;
        computeFftFromHistory(plan->histRingL, plan->histMask, tier.jobSnapEnd, tier, tier.fdlL, fdlSlot);
        computeFftFromHistory(plan->histRingR, plan->histMask, tier.jobSnapEnd, tier, tier.fdlR, fdlSlot);
        std::fill(tier.accumL.begin(), tier.accumL.end(), kiss_fft_cpx{0.0f, 0.0f});
        std::fill(tier.accumR.begin(), tier.accumR.end(), kiss_fft_cpx{0.0f, 0.0f});
        tier.jobNextPart = 0;
    }

    const int32_t remainingHops = std::max<int32_t>(1, tier.hopsPerBlock - tier.jobStep);
    const int32_t remainingParts = tier.numParts - tier.jobNextPart;
    const int32_t partsThisHop = (tier.jobStep == tier.hopsPerBlock - 1)
        ? remainingParts
        : (remainingParts + remainingHops - 1) / remainingHops;

    if (partsThisHop > 0) {
        const int32_t endPart = std::min(tier.numParts, tier.jobNextPart + partsThisHop);
        accumulateTierPartitions(tier, tier.jobNextPart, endPart, false);
        accumulateTierPartitions(tier, tier.jobNextPart, endPart, true);
        tier.jobNextPart = endPart;
    }

    if (tier.jobStep == tier.hopsPerBlock - 1) {
        const int32_t outMask = plan->outMask;
        kiss_fftri(tier.invCfg, tier.accumL.data(), tier.timeBuf.data());
        for (int32_t i = 0; i < tier.blockSize; ++i) {
            const size_t dstIdx = static_cast<size_t>((tier.jobOutBase + static_cast<uint64_t>(i)) & outMask);
            plan->outRingL[dstIdx] += tier.timeBuf[tier.blockSize + i];
        }

        kiss_fftri(tier.invCfg, tier.accumR.data(), tier.timeBuf.data());
        for (int32_t i = 0; i < tier.blockSize; ++i) {
            const size_t dstIdx = static_cast<size_t>((tier.jobOutBase + static_cast<uint64_t>(i)) & outMask);
            plan->outRingR[dstIdx] += tier.timeBuf[tier.blockSize + i];
        }

        tier.fdlHead = (tier.fdlHead + 1) % tier.fdlDepth;
        tier.jobActive = false;
    } else {
        tier.jobStep++;
    }
}

static inline void dotProductStereoContiguous(
    const float* __restrict srcL,
    const float* __restrict srcR,
    const float* __restrict revL,
    const float* __restrict revR,
    int32_t dLen,
    float& outL,
    float& outR
) {
    float sumL0 = 0.0f, sumL1 = 0.0f, sumL2 = 0.0f, sumL3 = 0.0f;
    float sumR0 = 0.0f, sumR1 = 0.0f, sumR2 = 0.0f, sumR3 = 0.0f;
    int32_t k = 0;
    for (; k + 3 < dLen; k += 4) {
        sumL0 += srcL[k]     * revL[k];
        sumL1 += srcL[k + 1] * revL[k + 1];
        sumL2 += srcL[k + 2] * revL[k + 2];
        sumL3 += srcL[k + 3] * revL[k + 3];

        sumR0 += srcR[k]     * revR[k];
        sumR1 += srcR[k + 1] * revR[k + 1];
        sumR2 += srcR[k + 2] * revR[k + 2];
        sumR3 += srcR[k + 3] * revR[k + 3];
    }
    float sL = (sumL0 + sumL1) + (sumL2 + sumL3);
    float sR = (sumR0 + sumR1) + (sumR2 + sumR3);
    for (; k < dLen; ++k) {
        sL += srcL[k] * revL[k];
        sR += srcR[k] * revR[k];
    }
    outL = sL;
    outR = sR;
}

void CinencciFirConvolver::processPlanStereo(
    FirPlan* plan,
    const float* inLeft,
    const float* inRight,
    float* outLeft,
    float* outRight,
    int32_t numFrames,
    float wetMix,
    float preGainLinear
) {
    const float wet = std::clamp(wetMix, 0.0f, 1.0f);
    const float dry = 1.0f - wet;
    const float gain = std::isfinite(preGainLinear) ? preGainLinear : 1.0f;
    const float scaledWet = gain * wet;

    if (!plan || plan->mode == FirEngineMode::BYPASS) {
        for (int32_t n = 0; n < numFrames; ++n) {
            outLeft[n] = sanitizeSample(inLeft[n]);
            outRight[n] = sanitizeSample(inRight[n]);
        }
        return;
    }

    const int32_t dLen = plan->directLen;
    const int32_t dRingSize = plan->directRingSize;
    const int32_t dMask = plan->directRingMask;
    const int32_t windowOffset = dRingSize - (dLen - 1);
    const float* __restrict revL = plan->directTapsRevL.data();
    const float* __restrict revR = plan->directTapsRevR.data();
    float* __restrict dRingL = plan->directRingL.data();
    float* __restrict dRingR = plan->directRingR.data();

    if (plan->mode == FirEngineMode::DIRECT_FIR) {
        int32_t wp = plan->directWritePos;
        for (int32_t n = 0; n < numFrames; ++n) {
            const float xL = sanitizeSample(inLeft[n]);
            const float xR = sanitizeSample(inRight[n]);
            dRingL[wp] = xL;
            dRingL[wp + dRingSize] = xL;
            dRingR[wp] = xR;
            dRingR[wp + dRingSize] = xR;

            float sumL = 0.0f;
            float sumR = 0.0f;
            dotProductStereoContiguous(
                dRingL + wp + windowOffset,
                dRingR + wp + windowOffset,
                revL,
                revR,
                dLen,
                sumL,
                sumR
            );
            wp = (wp + 1) & dMask;

            outLeft[n] = sanitizeSample(xL * dry + sumL * scaledWet);
            outRight[n] = sanitizeSample(xR * dry + sumR * scaledWet);
        }
        plan->directWritePos = wp;
        return;
    }

    const int32_t histMask = plan->histMask;
    const int32_t outMask = plan->outMask;
    float* __restrict histL = plan->histRingL.data();
    float* __restrict histR = plan->histRingR.data();
    float* __restrict outRingL = plan->outRingL.data();
    float* __restrict outRingR = plan->outRingR.data();
    int32_t wp = plan->directWritePos;

    for (int32_t n = 0; n < numFrames; ++n) {
        const float xL = sanitizeSample(inLeft[n]);
        const float xR = sanitizeSample(inRight[n]);

        const uint64_t curFrame = plan->totalFrames;
        const size_t hIdx = static_cast<size_t>(curFrame & histMask);
        histL[hIdx] = xL;
        histR[hIdx] = xR;

        dRingL[wp] = xL;
        dRingL[wp + dRingSize] = xL;
        dRingR[wp] = xR;
        dRingR[wp + dRingSize] = xR;

        float headL = 0.0f;
        float headR = 0.0f;
        dotProductStereoContiguous(
            dRingL + wp + windowOffset,
            dRingR + wp + windowOffset,
            revL,
            revR,
            dLen,
            headL,
            headR
        );
        wp = (wp + 1) & dMask;

        const size_t oIdx = static_cast<size_t>(curFrame & outMask);
        const float tailL = outRingL[oIdx];
        const float tailR = outRingR[oIdx];
        outRingL[oIdx] = 0.0f;
        outRingR[oIdx] = 0.0f;

        const float convL = headL + tailL;
        const float convR = headR + tailR;
        outLeft[n] = sanitizeSample(xL * dry + convL * scaledWet);
        outRight[n] = sanitizeSample(xR * dry + convR * scaledWet);

        plan->totalFrames = curFrame + 1;
        plan->hopPos++;

        if (plan->hopPos == kHeadBlockSize) {
            plan->hopPos = 0;
            const uint64_t completedFrames = plan->totalFrames;

            for (size_t tIdx = 1; tIdx < plan->tiers.size(); ++tIdx) {
                runAmortizedTierStep(plan, plan->tiers[tIdx]);
            }

            if (!plan->tiers.empty()) {
                stepImmediateTier0(plan, plan->tiers[0], completedFrames);
            }

            const uint64_t nextHop = plan->globalHop + 1;
            for (size_t tIdx = 1; tIdx < plan->tiers.size(); ++tIdx) {
                auto& tier = plan->tiers[tIdx];
                if ((nextHop % static_cast<uint64_t>(tier.hopsPerBlock)) == 0) {
                    tier.jobActive = true;
                    tier.jobSnapEnd = completedFrames;
                    tier.jobOutBase = completedFrames + static_cast<uint64_t>(tier.blockSize);
                    tier.jobStep = 0;
                    tier.jobNextPart = 0;
                }
            }
            plan->globalHop = nextHop;
        }
    }
    plan->directWritePos = wp;
}

void CinencciFirConvolver::processStereo(
    const float* inLeft,
    const float* inRight,
    float* outLeft,
    float* outRight,
    int32_t numFrames,
    float wetMix,
    float preGainLinear
) {
    if (!inLeft || !inRight || !outLeft || !outRight || numFrames <= 0) return;

    FirPlan* next = pendingPlan_.exchange(nullptr, std::memory_order_acq_rel);
    if (next != nullptr) {
        FirPlan* old = activePlan_;
        activePlan_ = next;
        if (old != nullptr) {
            FirPlan* dropped = retiredPlan_.exchange(old, std::memory_order_acq_rel);
            (void)dropped;
        }
    }

    if (resetRequested_.exchange(false, std::memory_order_acq_rel)) {
        resetPlanState(activePlan_);
    }

    const auto startTime = std::chrono::steady_clock::now();
    processPlanStereo(activePlan_, inLeft, inRight, outLeft, outRight, numFrames, wetMix, preGainLinear);
    const auto endTime = std::chrono::steady_clock::now();

    const float elapsedUs = std::chrono::duration<float, std::micro>(endTime - startTime).count();
    const int32_t sr = activePlan_ ? activePlan_->sampleRateHz : 48000;
    const float deadlineUs = (static_cast<float>(numFrames) * 1000000.0f) / static_cast<float>(std::max<int32_t>(8000, sr));

    metricLastUs_.store(elapsedUs, std::memory_order_relaxed);
    const float prevAvg = metricAvgUs_.load(std::memory_order_relaxed);
    const float nextAvg = (prevAvg <= 0.0f) ? elapsedUs : (prevAvg * 0.85f + elapsedUs * 0.15f);
    metricAvgUs_.store(nextAvg, std::memory_order_relaxed);
    const float cpuPct = deadlineUs > 0.0f ? (nextAvg / deadlineUs) * 100.0f : 0.0f;
    metricCpuLoadPct_.store(cpuPct, std::memory_order_relaxed);
}

FirRuntimeMetrics CinencciFirConvolver::getMetrics() const {
    FirRuntimeMetrics m;
    m.mode = metricMode_.load(std::memory_order_acquire);
    m.tapCount = metricTaps_.load(std::memory_order_acquire);
    m.channelCount = metricChannels_.load(std::memory_order_acquire);
    m.sampleRateHz = metricSampleRate_.load(std::memory_order_acquire);
    m.numTiers = metricNumTiers_.load(std::memory_order_acquire);
    m.totalPartitions = metricTotalParts_.load(std::memory_order_acquire);
    m.memoryBytes = metricMemBytes_.load(std::memory_order_acquire);
    m.lastBlockTimeUs = metricLastUs_.load(std::memory_order_relaxed);
    m.avgBlockTimeUs = metricAvgUs_.load(std::memory_order_relaxed);
    m.cpuLoadPercent = metricCpuLoadPct_.load(std::memory_order_relaxed);
    while (summaryLock_.exchange(true, std::memory_order_acquire)) {}
    m.partitionSummary = activePartitionSummary_;
    summaryLock_.store(false, std::memory_order_release);
    return m;
}

FirBenchmarkResult CinencciFirConvolver::benchmarkTapCount(
    int32_t tapCount,
    int32_t sampleRateHz,
    int32_t bufferFrames,
    int32_t iterations,
    float maxAllowedCpuPercent
) {
    FirBenchmarkResult res;
    res.tapCount = tapCount;
    if (tapCount <= 0) return res;
    const int32_t sr = std::clamp(sampleRateHz, 8000, 768000);
    const int32_t bufFrames = std::clamp(bufferFrames, 64, 16384);
    res.deadlineUs = (static_cast<float>(bufFrames) * 1000000.0f) / static_cast<float>(sr);

    try {
    std::vector<float> testTaps(static_cast<size_t>(tapCount), 0.0f);
    testTaps[0] = 0.85f;
    for (int32_t i = 1; i < tapCount; i += 64) {
        testTaps[i] = 0.001f * std::exp(-static_cast<float>(i) / std::max(256.0f, tapCount * 0.25f));
    }

    auto plan = buildPlan(testTaps.data(), testTaps.data(), tapCount, 2, sr, bufFrames);
    testTaps.clear();
    testTaps.shrink_to_fit();

    if (!plan) {
        res.passed = false;
        res.memoryAllocated = false;
        return res;
    }

    res.memoryAllocated = true;
    res.memoryBytes = plan->memoryBytes;
    res.partitionSummary = plan->partitionSummary;

    std::vector<float> inL(bufFrames, 0.0f);
    std::vector<float> inR(bufFrames, 0.0f);
    std::vector<float> outL(bufFrames, 0.0f);
    std::vector<float> outR(bufFrames, 0.0f);
    for (int32_t i = 0; i < bufFrames; ++i) {
        inL[i] = 0.25f * std::sin(2.0f * 3.14159265f * 440.0f * i / sr);
        inR[i] = inL[i];
    }

    for (int32_t w = 0; w < 4; ++w) {
        processPlanStereo(plan.get(), inL.data(), inR.data(), outL.data(), outR.data(), bufFrames, 1.0f, 1.0f);
    }

    const int32_t effectiveIters = std::clamp(iterations, 8, 64);
    double totalUs = 0.0;
    float maxUs = 0.0f;

    for (int32_t it = 0; it < effectiveIters; ++it) {
        const auto t0 = std::chrono::steady_clock::now();
        processPlanStereo(plan.get(), inL.data(), inR.data(), outL.data(), outR.data(), bufFrames, 1.0f, 1.0f);
        const auto t1 = std::chrono::steady_clock::now();
        const float us = std::chrono::duration<float, std::micro>(t1 - t0).count();
        totalUs += us;
        if (us > maxUs) maxUs = us;
    }

    res.avgBlockTimeUs = static_cast<float>(totalUs / effectiveIters);
    res.maxBlockTimeUs = maxUs;
    res.cpuLoadPercent = res.deadlineUs > 0.0f ? (res.avgBlockTimeUs / res.deadlineUs) * 100.0f : 100.0f;
    const float maxSpikePct = res.deadlineUs > 0.0f ? (res.maxBlockTimeUs / res.deadlineUs) * 100.0f : 100.0f;
    res.passed = (res.cpuLoadPercent <= maxAllowedCpuPercent) && (maxSpikePct <= 85.0f);
    return res;
    } catch (const std::bad_alloc&) {
        res.passed = false;
        res.memoryAllocated = false;
        return res;
    } catch (...) {
        res.passed = false;
        return res;
    }
}

} // namespace cinencci
