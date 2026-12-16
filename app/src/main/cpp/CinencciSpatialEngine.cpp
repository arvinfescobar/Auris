#include "CinencciSpatialEngine.h"
#include "CinencciSofaReader.h"

#include "saf.h"
#include "saf_externals.h"
#include "speex_resampler.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstring>

namespace cinencci {

namespace {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kDegToRad = kPi / 180.0f;
constexpr float kRadToDeg = 180.0f / kPi;

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

inline int32_t clampi(int32_t v, int32_t lo, int32_t hi) {
    return std::max(lo, std::min(hi, v));
}

inline float wrapDeg(float deg) {
    float r = std::fmod(deg + 180.0f, 360.0f);
    if (r < 0.0f) r += 360.0f;
    return r - 180.0f;
}

std::string safeCStr(const char* p) {
    return p ? std::string(p) : std::string();
}

void safeResampleChannels(
    const float* inData,
    int32_t numChannels,
    int32_t inLen,
    int32_t inFs,
    int32_t outFs,
    int32_t maxOutLen,
    std::vector<float>& outData,
    int32_t& outLen
) {
    if (!inData || numChannels <= 0 || inLen <= 0 || inFs <= 0 || outFs <= 0) {
        outLen = 1;
        outData.assign(static_cast<size_t>(std::max(1, numChannels)), 0.0f);
        return;
    }

    if (inFs == outFs) {
        outLen = std::min(inLen, maxOutLen);
        outData.resize(static_cast<size_t>(numChannels) * static_cast<size_t>(outLen));
        for (int32_t ch = 0; ch < numChannels; ++ch) {
            std::memcpy(
                outData.data() + static_cast<size_t>(ch) * outLen,
                inData + static_cast<size_t>(ch) * inLen,
                static_cast<size_t>(outLen) * sizeof(float)
            );
        }
        return;
    }

    const double ratio = static_cast<double>(outFs) / static_cast<double>(inFs);
    outLen = clampi(static_cast<int32_t>(std::ceil(static_cast<double>(inLen) * ratio)), 1, maxOutLen);
    outData.assign(static_cast<size_t>(numChannels) * static_cast<size_t>(outLen), 0.0f);

    int err = 0;
    SpeexResamplerState* rs = speex__resampler_init(
        1,
        static_cast<spx_uint32_t>(inFs),
        static_cast<spx_uint32_t>(outFs),
        SPEEX_RESAMPLER_QUALITY_MAX,
        &err
    );
    if (!rs || err != 0) {
        if (rs) speex__resampler_destroy(rs);
        // Clean linear interpolation fallback (guarantees zero failure)
        for (int32_t ch = 0; ch < numChannels; ++ch) {
            const float* src = inData + static_cast<size_t>(ch) * inLen;
            float* dst = outData.data() + static_cast<size_t>(ch) * outLen;
            for (int32_t i = 0; i < outLen; ++i) {
                const double srcPos = static_cast<double>(i) / ratio;
                const int32_t idx0 = static_cast<int32_t>(std::floor(srcPos));
                const float frac = static_cast<float>(srcPos - idx0);
                if (idx0 >= inLen) {
                    dst[i] = 0.0f;
                } else if (idx0 + 1 >= inLen) {
                    dst[i] = src[idx0] * (1.0f - frac);
                } else {
                    dst[i] = src[idx0] * (1.0f - frac) + src[idx0 + 1] * frac;
                }
            }
        }
        return;
    }

    const int32_t outLatency = std::max<int32_t>(1, speex__resampler_get_output_latency(rs));
    std::vector<float> zeros(static_cast<size_t>(outLatency), 0.0f);

    for (int32_t ch = 0; ch < numChannels; ++ch) {
        speex__resampler_reset_mem(rs);
        speex__resampler_skip_zeros(rs);

        const float* src = inData + static_cast<size_t>(ch) * inLen;
        float* dst = outData.data() + static_cast<size_t>(ch) * outLen;

        spx_uint32_t processed = 0;
        spx_uint32_t inN = static_cast<spx_uint32_t>(inLen);
        spx_uint32_t outN = static_cast<spx_uint32_t>(outLen);
        speex__resampler_process_float(rs, 0, src, &inN, dst, &outN);
        processed += outN;

        int32_t guard = 0;
        while (processed < static_cast<spx_uint32_t>(outLen) && guard < 128) {
            spx_uint32_t zIn = static_cast<spx_uint32_t>(outLatency);
            spx_uint32_t zOut = static_cast<spx_uint32_t>(outLen) - processed;
            speex__resampler_process_float(rs, 0, zeros.data(), &zIn, dst + processed, &zOut);
            processed += zOut;
            if (zOut == 0 && guard > 4) break;
            ++guard;
        }
    }

    speex__resampler_destroy(rs);
}

} // namespace

CinencciSpatialEngine::CinencciSpatialEngine() {
    srcPlanar_.resize(static_cast<size_t>(kMaxSupportedChannels) * kMaxBlockFrames, 0.0f);
    outLeftScratch_.resize(kMaxBlockFrames, 0.0f);
    outRightScratch_.resize(kMaxBlockFrames, 0.0f);
    firHistories_.resize(kMaxSupportedChannels);
    for (auto& h : firHistories_) {
        h.ring.assign(kMaxHrirLen, 0.0f);
        h.writePos = 0;
    }
    airLpState_.assign(kMaxSupportedChannels, 0.0f);
    earlyRingL_.assign(16384, 0.0f);
    earlyRingR_.assign(16384, 0.0f);

    loadDefaultKemarHrirsLocked();
    configure(config_);
}

CinencciSpatialEngine::~CinencciSpatialEngine() = default;

void CinencciSpatialEngine::loadDefaultKemarHrirsLocked() {
    customSofaActive_ = false;
    customDirectivityActive_ = false;
    rawDirDirs_ = 0;
    rawDirLen_ = 0;
    rawDirData_.clear();
    rawDirDirsDeg_.clear();
    activeDirDirs_ = 0;
    activeDirLen_ = 0;
    activeDirData_.clear();
    activeDirDirsDeg_.clear();
    sofaInfoNote_.clear();

    rawHrirDirs_ = __default_N_hrir_dirs;
    rawHrirLen_ = __default_hrir_len;
    rawHrirFs_ = __default_hrir_fs;

    const size_t total = static_cast<size_t>(rawHrirDirs_) * 2u * static_cast<size_t>(rawHrirLen_);
    rawHrirData_.resize(total);
    std::memcpy(rawHrirData_.data(), &__default_hrirs[0][0][0], total * sizeof(float));

    rawHrirDirsDeg_.resize(static_cast<size_t>(rawHrirDirs_) * 2u);
    std::memcpy(rawHrirDirsDeg_.data(), &__default_hrir_dirs_deg[0][0],
                static_cast<size_t>(rawHrirDirs_) * 2u * sizeof(float));

    customSofaStatus_ = SofaLoadStatus{
        false,
        true,
        rawHrirDirs_,
        2,
        rawHrirLen_,
        rawHrirFs_,
        "Genelec Aural ID KEMAR (Built-In SAF)",
        "SAF Default KEMAR",
        ""
    };
}

bool CinencciSpatialEngine::loadSofaFile(const std::string& path) {
    // Stream and parse .sofa outside the audio mutex so large 170MB+ datasets never stall playback
    CinencciSofaData loaded = loadSofaFileStreaming(path);

    std::lock_guard<std::mutex> lock(mutex_);
    if (!loaded.valid) {
        customSofaStatus_.isValid = !activeHrirData_.empty();
        customSofaStatus_.errorMessage = loaded.errorMessage.empty()
            ? "Unable to decode SOFA file"
            : loaded.errorMessage;
        return false;
    }

    if (loaded.isDirectivityOnly || loaded.numReceivers == 1) {
        // R=1 SourceDirectivity (e.g. Genelec 8030C): keep binaural KEMAR HRIRs and cascade loudspeaker directivity
        loadDefaultKemarHrirsLocked();
        customSofaActive_ = true;
        customDirectivityActive_ = true;
        rawDirDirs_ = loaded.loadedNumMeasurements;
        rawDirLen_ = loaded.loadedIrLength;
        rawDirFs_ = loaded.sampleRate;
        rawDirData_ = std::move(loaded.irData);
        rawDirDirsDeg_ = std::move(loaded.dirsDeg);
    } else {
        customDirectivityActive_ = false;
        rawDirDirs_ = 0;
        rawDirLen_ = 0;
        rawDirData_.clear();
        rawDirDirsDeg_.clear();
        activeDirDirs_ = 0;
        activeDirLen_ = 0;
        activeDirData_.clear();
        activeDirDirsDeg_.clear();

        rawHrirDirs_ = loaded.loadedNumMeasurements;
        rawHrirLen_ = loaded.loadedIrLength;
        rawHrirFs_ = loaded.sampleRate;
        rawHrirData_ = std::move(loaded.irData);
        rawHrirDirsDeg_ = std::move(loaded.dirsDeg);
        customSofaActive_ = true;
    }

    sofaInfoNote_ = loaded.warningMessage;
    customSofaStatus_ = SofaLoadStatus{
        true,
        true,
        loaded.originalNumMeasurements,
        loaded.numReceivers,
        loaded.originalIrLength,
        loaded.sampleRate,
        loaded.title.empty() ? (loaded.isDirectivityOnly ? "SOFA Directivity" : "Custom SOFA HRTF") : loaded.title,
        loaded.databaseName.empty() ? "User Loaded SOFA" : loaded.databaseName,
        ""
    };

    rebuildResampledHrirBankLocked(config_.sampleRate);
    rebuildProcessingKernelsLocked();
    return true;
}

void CinencciSpatialEngine::clearCustomSofa() {
    std::lock_guard<std::mutex> lock(mutex_);
    loadDefaultKemarHrirsLocked();
    rebuildResampledHrirBankLocked(config_.sampleRate);
    rebuildProcessingKernelsLocked();
}

SofaLoadStatus CinencciSpatialEngine::getSofaStatus() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return customSofaStatus_;
}

SpatialTelemetry CinencciSpatialEngine::getTelemetry() const {
    std::lock_guard<std::mutex> lock(mutex_);
    SpatialTelemetry t{};
    t.isInitialized = initialized_;
    t.isActive = config_.enabled;
    t.activeMode = config_.mode;
    t.sampleRate = config_.sampleRate;
    t.inputChannels = config_.inputChannels;
    t.outputChannels = config_.outputChannels;
    t.activeOrder = (config_.mode == SPATIAL_MODE_AMBISONICS) ? activeAmbiOrder_ : 0;
    t.usingCustomSofa = customSofaActive_;
    t.headTrackingApplied = config_.enabled &&
        config_.mode != SPATIAL_MODE_SOFA &&
        (config_.headTrackingEnabled || config_.mode == SPATIAL_MODE_HEAD_TRACKING);
    t.hrirDirectionCount = customDirectivityActive_ ? activeDirDirs_ : activeHrirDirs_;
    t.hrirFilterLength = activeHrirLen_;
    t.lastYawDeg = headYawDeg_.load(std::memory_order_relaxed);
    t.lastPitchDeg = headPitchDeg_.load(std::memory_order_relaxed);
    t.lastRollDeg = headRollDeg_.load(std::memory_order_relaxed);
    t.estimatedMaxItdMs = estimatedMaxItdMs_;
    if (!validationWarning_.empty()) {
        t.validationWarning = sofaInfoNote_.empty()
            ? validationWarning_
            : (validationWarning_ + " | " + sofaInfoNote_);
    } else {
        t.validationWarning = sofaInfoNote_;
    }
    return t;
}

void CinencciSpatialEngine::setHeadOrientation(float yawDeg, float pitchDeg, float rollDeg) {
    headYawDeg_.store(wrapDeg(yawDeg), std::memory_order_relaxed);
    headPitchDeg_.store(clampf(pitchDeg, -89.0f, 89.0f), std::memory_order_relaxed);
    headRollDeg_.store(wrapDeg(rollDeg), std::memory_order_relaxed);
}

void CinencciSpatialEngine::resetState() {
    std::lock_guard<std::mutex> lock(mutex_);
    for (auto& h : firHistories_) {
        std::fill(h.ring.begin(), h.ring.end(), 0.0f);
        h.writePos = 0;
    }
    std::fill(airLpState_.begin(), airLpState_.end(), 0.0f);
    std::fill(earlyRingL_.begin(), earlyRingL_.end(), 0.0f);
    std::fill(earlyRingR_.begin(), earlyRingR_.end(), 0.0f);
    earlyRingWrite_ = 0;
    for (int i = 0; i < kNumFdnLines; ++i) {
        std::memset(fdnBuffers_[i], 0, sizeof(fdnBuffers_[i]));
        fdnWriteIdx_[i] = 0;
        fdnLpState_[i] = 0.0f;
    }
}

void CinencciSpatialEngine::rebuildResampledHrirBankLocked(int32_t targetSampleRate) {
    const int32_t fs = std::max(8000, targetSampleRate);
    activeHrirDirs_ = rawHrirDirs_;
    activeHrirDirsDeg_ = rawHrirDirsDeg_;

    safeResampleChannels(
        rawHrirData_.data(),
        rawHrirDirs_ * 2,
        rawHrirLen_,
        rawHrirFs_,
        fs,
        kMaxHrirLen,
        activeHrirData_,
        activeHrirLen_
    );

    if (customDirectivityActive_ && rawDirDirs_ > 0 && rawDirLen_ > 0) {
        activeDirDirs_ = rawDirDirs_;
        activeDirDirsDeg_ = rawDirDirsDeg_;
        safeResampleChannels(
            rawDirData_.data(),
            rawDirDirs_,
            rawDirLen_,
            rawDirFs_,
            fs,
            kMaxHrirLen,
            activeDirData_,
            activeDirLen_
        );
    } else {
        activeDirDirs_ = 0;
        activeDirLen_ = 0;
        activeDirData_.clear();
        activeDirDirsDeg_.clear();
    }

    // Estimate ITDs using SAF estimateITDs
    activeItdsSec_.assign(static_cast<size_t>(activeHrirDirs_), 0.0f);
    if (activeHrirDirs_ > 0 && activeHrirLen_ > 0) {
        estimateITDs(activeHrirData_.data(), activeHrirDirs_, activeHrirLen_, fs, activeItdsSec_.data());
    }
    float maxItd = 0.0f;
    for (float v : activeItdsSec_) {
        if (std::isfinite(v)) maxItd = std::max(maxItd, std::fabs(v));
    }
    estimatedMaxItdMs_ = clampf(maxItd * 1000.0f, 0.05f, 2.5f);

    // Compute next power-of-two FFT size >= activeHrirLen_ * 2
    int32_t fftSz = 256;
    while (fftSz < activeHrirLen_ * 2 && fftSz < 1024) {
        fftSz *= 2;
    }
    hrtfFftSize_ = fftSz;
    const int32_t nBands = hrtfFftSize_ / 2 + 1;

    hrtfFreqVec_.resize(nBands);
    getUniformFreqVector(hrtfFftSize_, static_cast<float>(fs), hrtfFreqVec_.data());

    // Compute HRTFs with SAF HRIRs2HRTFs (packed float_complex = interleaved float re,im)
    activeHrtfsComplex_.assign(static_cast<size_t>(nBands) * 2u * static_cast<size_t>(activeHrirDirs_) * 2u, 0.0f);
    if (activeHrirDirs_ > 0 && activeHrirLen_ > 0) {
        HRIRs2HRTFs(
            activeHrirData_.data(),
            activeHrirDirs_,
            activeHrirLen_,
            hrtfFftSize_,
            reinterpret_cast<float_complex*>(activeHrtfsComplex_.data())
        );
    }
    ++hrirBankGen_;
    cachedAmbiOrder_ = 0;
}

void CinencciSpatialEngine::computeSingleDirectivityIrLocked(
    float azimuthDeg,
    float elevationDeg,
    std::vector<float>& outIr
) const {
    outIr.clear();
    if (!customDirectivityActive_ || activeDirDirs_ <= 0 || activeDirLen_ <= 0) return;

    float srcDeg[2] = {wrapDeg(azimuthDeg), clampf(elevationDeg, -90.0f, 90.0f)};
    float srcUnit[3]{};
    unitSph2cart(srcDeg, 1, 1, srcUnit);

    struct Neigh { int32_t idx = 0; float ang = 999.0f; };
    std::array<Neigh, 3> top{};
    int32_t found = 0;
    for (int32_t d = 0; d < activeDirDirs_; ++d) {
        float dirDeg[2] = {activeDirDirsDeg_[d * 2 + 0], activeDirDirsDeg_[d * 2 + 1]};
        float dirUnit[3]{};
        unitSph2cart(dirDeg, 1, 1, dirUnit);
        const float dot = clampf(srcUnit[0] * dirUnit[0] + srcUnit[1] * dirUnit[1] + srcUnit[2] * dirUnit[2], -1.0f, 1.0f);
        const float ang = std::acos(dot);
        if (found < 3) {
            top[found++] = {d, ang};
            std::sort(top.begin(), top.begin() + found, [](const Neigh& a, const Neigh& b) { return a.ang < b.ang; });
        } else if (ang < top[2].ang) {
            top[2] = {d, ang};
            std::sort(top.begin(), top.end(), [](const Neigh& a, const Neigh& b) { return a.ang < b.ang; });
        }
    }

    outIr.assign(static_cast<size_t>(activeDirLen_), 0.0f);
    if (found == 1 || top[0].ang < 1e-4f) {
        std::memcpy(outIr.data(), &activeDirData_[static_cast<size_t>(top[0].idx) * activeDirLen_],
                    static_cast<size_t>(activeDirLen_) * sizeof(float));
        return;
    }

    float wSum = 0.0f;
    std::array<float, 3> w{};
    for (int i = 0; i < found; ++i) {
        w[i] = 1.0f / std::max(1e-4f, top[i].ang);
        wSum += w[i];
    }
    for (int i = 0; i < found; ++i) w[i] /= wSum;
    for (int i = 0; i < found; ++i) {
        const float* ir = &activeDirData_[static_cast<size_t>(top[i].idx) * activeDirLen_];
        for (int32_t n = 0; n < activeDirLen_; ++n) {
            outIr[n] += ir[n] * w[i];
        }
    }
}

void CinencciSpatialEngine::computeSingleHrirKernelLocked(
    float azimuthDeg,
    float elevationDeg,
    HrirPairKernel& outKernel
) const {
    const int32_t nDirs = activeHrirDirs_;
    const int32_t len = activeHrirLen_;
    outKernel.length = len;
    outKernel.left.assign(static_cast<size_t>(len), 0.0f);
    outKernel.right.assign(static_cast<size_t>(len), 0.0f);
    if (nDirs <= 0 || len <= 0) {
        outKernel.length = 1;
        outKernel.left.assign(1, 1.0f);
        outKernel.right.assign(1, 1.0f);
        return;
    }

    // Track 3 nearest spherical neighbors + check 3D elevation span so 2D rings & dense >512 grids never invoke unstable convhull
    float srcUnit[3] = {0.0f, 0.0f, 0.0f};
    float srcDegPair[2] = {wrapDeg(azimuthDeg), clampf(elevationDeg, -90.0f, 90.0f)};
    unitSph2cart(srcDegPair, 1, 1, srcUnit);

    struct SphereNeigh { int32_t idx = 0; float ang = 999.0f; };
    std::array<SphereNeigh, 3> knn{};
    int32_t knnCount = 0;
    float minEl = 90.0f, maxEl = -90.0f;
    for (int32_t d = 0; d < nDirs; ++d) {
        float dirDeg[2] = {activeHrirDirsDeg_[d * 2 + 0], activeHrirDirsDeg_[d * 2 + 1]};
        minEl = std::min(minEl, dirDeg[1]);
        maxEl = std::max(maxEl, dirDeg[1]);
        float dirUnit[3] = {0.0f, 0.0f, 0.0f};
        unitSph2cart(dirDeg, 1, 1, dirUnit);
        const float dot = clampf(srcUnit[0] * dirUnit[0] + srcUnit[1] * dirUnit[1] + srcUnit[2] * dirUnit[2], -1.0f, 1.0f);
        const float ang = std::acos(dot);
        if (knnCount < 3) {
            knn[knnCount++] = {d, ang};
            std::sort(knn.begin(), knn.begin() + knnCount, [](const SphereNeigh& a, const SphereNeigh& b) { return a.ang < b.ang; });
        } else if (ang < knn[2].ang) {
            knn[2] = {d, ang};
            std::sort(knn.begin(), knn.end(), [](const SphereNeigh& a, const SphereNeigh& b) { return a.ang < b.ang; });
        }
    }
    const int32_t nearestIdx = knn[0].idx;

    if (!config_.hrtfInterpolationEnabled || nDirs < 3 || knn[0].ang < 1e-4f) {
        std::memcpy(outKernel.left.data(), &activeHrirData_[(nearestIdx * 2 + 0) * len], len * sizeof(float));
        std::memcpy(outKernel.right.data(), &activeHrirData_[(nearestIdx * 2 + 1) * len], len * sizeof(float));
    } else {
        std::vector<float> interpWeights(static_cast<size_t>(nDirs), 0.0f);
        bool usedVbap = false;
        const bool has3dElevSpan = (maxEl - minEl) > 15.0f;

        if (nDirs >= 6 && nDirs <= 512 && has3dElevSpan) {
            float* gtable = nullptr;
            int nTable = 0;
            int nTriangles = 0;
            generateVBAPgainTable3D_srcs(
                srcDegPair,
                1,
                const_cast<float*>(activeHrirDirsDeg_.data()),
                nDirs,
                1,
                0,
                0.0f,
                &gtable,
                &nTable,
                &nTriangles
            );
            if (gtable && nTable > 0 && nTriangles > 0) {
                VBAPgainTable2InterpTable(gtable, 1, nDirs);
                double wSum = 0.0;
                bool finiteOk = true;
                for (int32_t d = 0; d < nDirs; ++d) {
                    if (!std::isfinite(gtable[d]) || gtable[d] < 0.0f) {
                        finiteOk = false;
                        break;
                    }
                    wSum += gtable[d];
                }
                if (finiteOk && wSum > 1e-6) {
                    std::memcpy(interpWeights.data(), gtable, static_cast<size_t>(nDirs) * sizeof(float));
                    usedVbap = true;
                }
            }
            if (gtable) free(gtable);
        }

        if (!usedVbap) {
            // Fast O(N) K=3 spherical inverse-angle weights fed directly into SAF interpHRTFs (phase + ITD accurate)
            float wSum = 0.0f;
            for (int32_t i = 0; i < knnCount; ++i) {
                const float w = 1.0f / std::max(1e-4f, knn[i].ang);
                interpWeights[static_cast<size_t>(knn[i].idx)] = w;
                wSum += w;
            }
            if (wSum > 1e-6f) {
                for (int32_t i = 0; i < knnCount; ++i) {
                    interpWeights[static_cast<size_t>(knn[i].idx)] /= wSum;
                }
            } else {
                interpWeights[static_cast<size_t>(nearestIdx)] = 1.0f;
            }
        }

        const int32_t nBands = hrtfFftSize_ / 2 + 1;
        std::vector<float> interpHrtfComplex(static_cast<size_t>(nBands) * 2u * 2u, 0.0f);
        interpHRTFs(
            reinterpret_cast<float_complex*>(const_cast<float*>(activeHrtfsComplex_.data())),
            const_cast<float*>(activeItdsSec_.data()),
            const_cast<float*>(hrtfFreqVec_.data()),
            interpWeights.data(),
            nDirs,
            nBands,
            1,
            reinterpret_cast<float_complex*>(interpHrtfComplex.data())
        );

        void* hRfft = nullptr;
        saf_rfft_create(&hRfft, hrtfFftSize_);
        if (hRfft) {
            std::vector<float> freqEar(static_cast<size_t>(nBands) * 2u, 0.0f);
            std::vector<float> tdEar(static_cast<size_t>(hrtfFftSize_), 0.0f);

            for (int32_t k = 0; k < nBands; ++k) {
                const size_t srcIdx = (static_cast<size_t>(k) * 2u + 0u) * 2u;
                freqEar[k * 2 + 0] = interpHrtfComplex[srcIdx + 0];
                freqEar[k * 2 + 1] = interpHrtfComplex[srcIdx + 1];
            }
            saf_rfft_backward(hRfft, reinterpret_cast<float_complex*>(freqEar.data()), tdEar.data());
            std::memcpy(outKernel.left.data(), tdEar.data(), len * sizeof(float));

            for (int32_t k = 0; k < nBands; ++k) {
                const size_t srcIdx = (static_cast<size_t>(k) * 2u + 1u) * 2u;
                freqEar[k * 2 + 0] = interpHrtfComplex[srcIdx + 0];
                freqEar[k * 2 + 1] = interpHrtfComplex[srcIdx + 1];
            }
            saf_rfft_backward(hRfft, reinterpret_cast<float_complex*>(freqEar.data()), tdEar.data());
            std::memcpy(outKernel.right.data(), tdEar.data(), len * sizeof(float));

            saf_rfft_destroy(&hRfft);
        } else {
            std::memcpy(outKernel.left.data(), &activeHrirData_[(nearestIdx * 2 + 0) * len], len * sizeof(float));
            std::memcpy(outKernel.right.data(), &activeHrirData_[(nearestIdx * 2 + 1) * len], len * sizeof(float));
        }
    }

    // Cascade R=1 SourceDirectivity radiation pattern (e.g. Genelec 8030C) onto binaural HRIR
    if (customDirectivityActive_ && activeDirDirs_ > 0 && activeDirLen_ > 0) {
        std::vector<float> dirIr;
        computeSingleDirectivityIrLocked(azimuthDeg, elevationDeg, dirIr);
        if (!dirIr.empty()) {
            const int32_t dirN = static_cast<int32_t>(dirIr.size());
            const int32_t convLen = std::min(kMaxHrirLen, len + dirN - 1);
            std::vector<float> convL(static_cast<size_t>(convLen), 0.0f);
            std::vector<float> convR(static_cast<size_t>(convLen), 0.0f);
            for (int32_t n = 0; n < len; ++n) {
                const float hL = outKernel.left[n];
                const float hR = outKernel.right[n];
                for (int32_t m = 0; m < dirN && (n + m) < convLen; ++m) {
                    convL[n + m] += hL * dirIr[m];
                    convR[n + m] += hR * dirIr[m];
                }
            }
            // Energy-matched gentle normalization to avoid gain drift across disparate directivity datasets
            double dirEnergy = 0.0;
            for (float v : dirIr) dirEnergy += static_cast<double>(v) * v;
            const float normScale = (dirEnergy > 1e-8) ? static_cast<float>(1.0 / std::sqrt(dirEnergy)) : 1.0f;
            for (int32_t i = 0; i < convLen; ++i) {
                convL[i] *= normScale;
                convR[i] *= normScale;
            }
            outKernel.length = convLen;
            outKernel.left = std::move(convL);
            outKernel.right = std::move(convR);
        }
    }
}

void CinencciSpatialEngine::rotateDirectionDeg(
    float aziDeg, float elevDeg,
    float yawDeg, float pitchDeg, float rollDeg,
    float& outAziDeg, float& outElevDeg
) {
    float sph[2] = {wrapDeg(aziDeg), clampf(elevDeg, -90.0f, 90.0f)};
    float v[3] = {0.0f, 0.0f, 0.0f};
    unitSph2cart(sph, 1, 1, v);

    float R[3][3]{};
    // Counter-rotate soundfield relative to head movement
    euler2rotationMatrix(-yawDeg, -pitchDeg, -rollDeg, 1, EULER_ROTATION_YAW_PITCH_ROLL, R);

    float rv[3] = {
        R[0][0] * v[0] + R[0][1] * v[1] + R[0][2] * v[2],
        R[1][0] * v[0] + R[1][1] * v[1] + R[1][2] * v[2],
        R[2][0] * v[0] + R[2][1] * v[1] + R[2][2] * v[2]
    };
    float outSph[2] = {0.0f, 0.0f};
    unitCart2sph(rv, 1, 1, outSph);
    outAziDeg = wrapDeg(outSph[0]);
    outElevDeg = clampf(outSph[1], -90.0f, 90.0f);
}

void CinencciSpatialEngine::rebuildProcessingKernelsLocked() {
    validationWarning_.clear();
    sourceKernels_.clear();
    sourceAzimuthDeg_.clear();
    sourceElevationDeg_.clear();
    sourceBaseGain_.clear();

    const bool allowHeadTrack = config_.mode != SPATIAL_MODE_SOFA &&
        (config_.headTrackingEnabled || config_.mode == SPATIAL_MODE_HEAD_TRACKING);
    const float htYaw = allowHeadTrack ? headYawDeg_.load(std::memory_order_relaxed) : 0.0f;
    const float htPitch = allowHeadTrack ? headPitchDeg_.load(std::memory_order_relaxed) : 0.0f;
    const float htRoll = allowHeadTrack ? headRollDeg_.load(std::memory_order_relaxed) : 0.0f;

    lastAppliedYaw_ = htYaw;
    lastAppliedPitch_ = htPitch;
    lastAppliedRoll_ = htRoll;

    if (config_.mode == SPATIAL_MODE_BINAURAL_3D ||
        config_.mode == SPATIAL_MODE_HEAD_TRACKING ||
        config_.mode == SPATIAL_MODE_ROOM_ACOUSTICS) {
        const float halfSpread = (config_.mode == SPATIAL_MODE_HEAD_TRACKING)
            ? 32.0f
            : clampf(30.0f * config_.stereoSpread, 5.0f, 90.0f);
        const float rawAzL = config_.azimuthOffsetDeg + halfSpread;
        const float rawAzR = config_.azimuthOffsetDeg - halfSpread;
        const float rawEl = config_.elevationOffsetDeg;

        float azL, elL, azR, elR;
        rotateDirectionDeg(rawAzL, rawEl, htYaw, htPitch, htRoll, azL, elL);
        rotateDirectionDeg(rawAzR, rawEl, htYaw, htPitch, htRoll, azR, elR);

        HrirPairKernel kL, kR;
        computeSingleHrirKernelLocked(azL, elL, kL);
        computeSingleHrirKernelLocked(azR, elR, kR);
        sourceKernels_.push_back(std::move(kL));
        sourceKernels_.push_back(std::move(kR));
        sourceAzimuthDeg_ = {azL, azR};
        sourceElevationDeg_ = {elL, elR};
        sourceBaseGain_ = {1.0f, 1.0f};
    } else if (config_.mode == SPATIAL_MODE_VIRTUAL_SPEAKER) {
        const float angle = clampf(config_.speakerAngleDeg * clampf(config_.speakerSeparation, 0.5f, 1.5f), 15.0f, 65.0f);
        std::vector<float> baseAz;
        if (config_.virtualLayout == VIRTUAL_LAYOUT_QUAD_4_0) {
            baseAz = {angle, -angle, 110.0f, -110.0f};
        } else {
            baseAz = {angle, -angle};
        }
        for (float az : baseAz) {
            float rAz, rEl;
            rotateDirectionDeg(az, 0.0f, htYaw, htPitch, htRoll, rAz, rEl);
            HrirPairKernel k;
            computeSingleHrirKernelLocked(rAz, rEl, k);
            sourceKernels_.push_back(std::move(k));
            sourceAzimuthDeg_.push_back(rAz);
            sourceElevationDeg_.push_back(rEl);
            sourceBaseGain_.push_back(config_.virtualLayout == VIRTUAL_LAYOUT_QUAD_4_0 ? 0.72f : 1.0f);
        }
    } else if (config_.mode == SPATIAL_MODE_SURROUND) {
        // Channel order per ITU / Android AudioTrack standard:
        // 5.1: L(+30), R(-30), C(0), LFE(omni), Ls(+110), Rs(-110)
        // 7.1: L(+30), R(-30), C(0), LFE(omni), Ls(+90), Rs(-90), Lrs(+135), Rrs(-135)
        const bool is71 = (config_.surroundLayout == SURROUND_LAYOUT_7_1);
        const int32_t expectedCh = is71 ? 8 : 6;
        if (config_.inputChannels > 2 && config_.inputChannels < expectedCh) {
            validationWarning_ = is71
                ? "7.1 Surround selected; input stream has fewer than 8 channels (remaining virtual surrounds synthesized)."
                : "5.1 Surround selected; input stream has fewer than 6 channels (remaining virtual surrounds synthesized).";
        }
        std::vector<float> azList = is71
            ? std::vector<float>{30.0f, -30.0f, 0.0f, 0.0f, 90.0f, -90.0f, 135.0f, -135.0f}
            : std::vector<float>{30.0f, -30.0f, 0.0f, 0.0f, 110.0f, -110.0f};
        for (size_t ch = 0; ch < azList.size(); ++ch) {
            float rAz, rEl;
            rotateDirectionDeg(azList[ch], 0.0f, htYaw, htPitch, htRoll, rAz, rEl);
            HrirPairKernel k;
            if (ch == 3) {
                // LFE channel: non-directional low-frequency pass-through to both ears (-3dB symmetric)
                k.length = 1;
                k.left = {0.707f};
                k.right = {0.707f};
            } else {
                computeSingleHrirKernelLocked(rAz, rEl, k);
            }
            sourceKernels_.push_back(std::move(k));
            sourceAzimuthDeg_.push_back(rAz);
            sourceElevationDeg_.push_back(rEl);
            sourceBaseGain_.push_back(ch == 2 ? 0.85f : 0.90f);
        }
    } else if (config_.mode == SPATIAL_MODE_AMBISONICS) {
        activeAmbiOrder_ = clampi(config_.ambisonicsOrder, 1, 3);
        if (config_.ambisonicsChannelOrder == AMBI_ORDER_FUMA || config_.ambisonicsNorm == AMBI_NORM_FUMA) {
            if (activeAmbiOrder_ > 1) {
                validationWarning_ = "FuMa convention is strictly 1st-order (FOA); SAF clamped active Ambisonics order to 1.";
                activeAmbiOrder_ = 1;
            }
        }
        // Ensure HRIR direction count supports the requested spherical harmonic order cleanly
        while (activeAmbiOrder_ > 1 && activeHrirDirs_ > 0 &&
               activeHrirDirs_ < (activeAmbiOrder_ + 1) * (activeAmbiOrder_ + 1)) {
            --activeAmbiOrder_;
            validationWarning_ = "Active SOFA/HRIR grid is sparse; clamped Ambisonics order to " +
                std::to_string(activeAmbiOrder_) + " for stable decoding.";
        }
        activeNumSh_ = (activeAmbiOrder_ + 1) * (activeAmbiOrder_ + 1);
        if (config_.inputChannels < activeNumSh_ && validationWarning_.empty()) {
            validationWarning_ = "Track has " + std::to_string(config_.inputChannels) +
                "ch while Order-" + std::to_string(activeAmbiOrder_) + " Ambisonics requires " +
                std::to_string(activeNumSh_) + "ch; encoding stereo channels into B-format soundfield.";
        }

        shScratchIn_.assign(static_cast<size_t>(activeNumSh_) * kMaxBlockFrames, 0.0f);
        shScratchRot_.assign(static_cast<size_t>(activeNumSh_) * kMaxBlockFrames, 0.0f);
        ambiRotMtx_.assign(static_cast<size_t>(activeNumSh_) * static_cast<size_t>(activeNumSh_), 0.0f);

        // Compute real-time SAF SH rotation matrix combining scene & head orientation
        float R[3][3]{};
        const float yawTotal = wrapDeg(config_.sceneYawDeg - htYaw);
        const float pitchTotal = clampf(config_.scenePitchDeg - htPitch, -89.0f, 89.0f);
        const float rollTotal = wrapDeg(config_.sceneRollDeg - htRoll);
        euler2rotationMatrix(yawTotal, pitchTotal, rollTotal, 1, EULER_ROTATION_YAW_PITCH_ROLL, R);
        getSHrotMtxReal(R, ambiRotMtx_.data(), activeAmbiOrder_);

        // Recompute SAF MAGLS binaural filters only when HRIR bank, sample rate, or SH order changes
        const bool needFilterRebuild =
            cachedAmbiOrder_ != activeAmbiOrder_ ||
            cachedAmbiSampleRate_ != config_.sampleRate ||
            cachedAmbiHrirGen_ != hrirBankGen_ ||
            static_cast<int32_t>(ambiBinauralFilters_.size()) != activeNumSh_;

        if (needFilterRebuild) {
            const int32_t decFftSize = hrtfFftSize_;
            const int32_t expectedBands = decFftSize / 2 + 1;
            const size_t minHrtfFloats = static_cast<size_t>(expectedBands) * 2u * static_cast<size_t>(std::max(0, activeHrirDirs_)) * 2u;
            const bool canRunMagls =
                activeHrirDirs_ >= activeNumSh_ &&
                activeHrirDirs_ >= 4 &&
                activeHrirLen_ > 0 &&
                decFftSize >= 256 &&
                activeHrtfsComplex_.size() >= minHrtfFloats &&
                activeHrirDirsDeg_.size() >= static_cast<size_t>(activeHrirDirs_) * 2u &&
                activeItdsSec_.size() >= static_cast<size_t>(activeHrirDirs_);

            ambiBinauralFilters_.assign(static_cast<size_t>(activeNumSh_), HrirPairKernel{});
            if (canRunMagls) {
                std::vector<float> decFilters(2u * static_cast<size_t>(activeNumSh_) * static_cast<size_t>(decFftSize), 0.0f);
                // Cap Ambisonics decoder grid to <=256 uniformly spaced directions so SAF's internal
                // N_dirs x N_dirs integration weight matrix stays <=512KB instead of 34MB+ on 2048-dir SOFAs.
                constexpr int32_t kMaxAmbiGridDirs = 256;
                if (activeHrirDirs_ <= kMaxAmbiGridDirs) {
                    const int enableDiffCm = 1;
                    getBinauralAmbiDecoderFilters(
                        reinterpret_cast<float_complex*>(activeHrtfsComplex_.data()),
                        activeHrirDirsDeg_.data(),
                        activeHrirDirs_,
                        decFftSize,
                        static_cast<float>(config_.sampleRate),
                        BINAURAL_DECODER_MAGLS,
                        activeAmbiOrder_,
                        activeItdsSec_.data(),
                        nullptr,
                        enableDiffCm,
                        1,
                        decFilters.data()
                    );
                } else {
                    std::vector<float> subHrtfs(static_cast<size_t>(expectedBands) * 2u * kMaxAmbiGridDirs * 2u, 0.0f);
                    std::vector<float> subDirs(static_cast<size_t>(kMaxAmbiGridDirs) * 2u, 0.0f);
                    std::vector<float> subItds(kMaxAmbiGridDirs, 0.0f);
                    for (int32_t s = 0; s < kMaxAmbiGridDirs; ++s) {
                        const int32_t origIdx = static_cast<int32_t>(
                            (static_cast<int64_t>(s) * activeHrirDirs_) / kMaxAmbiGridDirs
                        );
                        subDirs[s * 2 + 0] = activeHrirDirsDeg_[origIdx * 2 + 0];
                        subDirs[s * 2 + 1] = activeHrirDirsDeg_[origIdx * 2 + 1];
                        subItds[s] = activeItdsSec_[origIdx];
                        for (int32_t b = 0; b < expectedBands; ++b) {
                            for (int32_t r = 0; r < 2; ++r) {
                                const size_t srcOff = ((static_cast<size_t>(b) * 2u + r) * activeHrirDirs_ + origIdx) * 2u;
                                const size_t dstOff = ((static_cast<size_t>(b) * 2u + r) * kMaxAmbiGridDirs + s) * 2u;
                                subHrtfs[dstOff + 0] = activeHrtfsComplex_[srcOff + 0];
                                subHrtfs[dstOff + 1] = activeHrtfsComplex_[srcOff + 1];
                            }
                        }
                    }
                    getBinauralAmbiDecoderFilters(
                        reinterpret_cast<float_complex*>(subHrtfs.data()),
                        subDirs.data(),
                        kMaxAmbiGridDirs,
                        decFftSize,
                        static_cast<float>(config_.sampleRate),
                        BINAURAL_DECODER_MAGLS,
                        activeAmbiOrder_,
                        subItds.data(),
                        nullptr,
                        1,
                        1,
                        decFilters.data()
                    );
                }

                const int32_t filtLen = std::min(kMaxHrirLen, decFftSize);
                for (int32_t sh = 0; sh < activeNumSh_; ++sh) {
                    ambiBinauralFilters_[sh].length = filtLen;
                    ambiBinauralFilters_[sh].left.resize(static_cast<size_t>(filtLen));
                    ambiBinauralFilters_[sh].right.resize(static_cast<size_t>(filtLen));
                    for (int32_t n = 0; n < filtLen; ++n) {
                        const float lTap = decFilters[(0 * activeNumSh_ + sh) * decFftSize + n];
                        const float rTap = decFilters[(1 * activeNumSh_ + sh) * decFftSize + n];
                        ambiBinauralFilters_[sh].left[n] = std::isfinite(lTap) ? clampf(lTap, -8.0f, 8.0f) : 0.0f;
                        ambiBinauralFilters_[sh].right[n] = std::isfinite(rTap) ? clampf(rTap, -8.0f, 8.0f) : 0.0f;
                    }
                }
            } else {
                // Safe omni pass-through fallback if HRIR bank is incomplete
                ambiBinauralFilters_[0].length = 1;
                ambiBinauralFilters_[0].left = {0.707f};
                ambiBinauralFilters_[0].right = {0.707f};
                for (int32_t sh = 1; sh < activeNumSh_; ++sh) {
                    ambiBinauralFilters_[sh].length = 1;
                    ambiBinauralFilters_[sh].left = {0.0f};
                    ambiBinauralFilters_[sh].right = {0.0f};
                }
            }

            cachedAmbiOrder_ = activeAmbiOrder_;
            cachedAmbiSampleRate_ = config_.sampleRate;
            cachedAmbiHrirGen_ = hrirBankGen_;
        }

        // Only compute loudspeaker decoding matrix when actually outputting directly to >=4 physical speakers.
        // Note: LOUDSPEAKER_DECODER_ALLRAD in SAF passes enableDummies=0 to convhull_3d_build(), which calls
        // exit(EXIT_FAILURE) / assert() on <4 speakers or 2D horizontal (coplanar) layouts! Use EPAD for planar
        // arrays and ALLRAD only when genuine 3D elevation coverage exists.
        ambiSpeakerDecMtx_.clear();
        const int32_t outCh = std::max(2, config_.outputChannels);
        if (!config_.ambisonicsDecodeToBinaural && outCh >= 4) {
            std::vector<float> lsDirs(static_cast<size_t>(outCh) * 2u, 0.0f);
            if (outCh <= 6) {
                for (int32_t i = 0; i < outCh; ++i) {
                    const int32_t idx = std::min(i, 4);
                    lsDirs[i * 2 + 0] = __5pX_dirs_deg[idx][0];
                    lsDirs[i * 2 + 1] = __5pX_dirs_deg[idx][1];
                }
            } else {
                for (int32_t i = 0; i < outCh; ++i) {
                    const int32_t idx = std::min(i, 6);
                    lsDirs[i * 2 + 0] = __7pX_dirs_deg[idx][0];
                    lsDirs[i * 2 + 1] = __7pX_dirs_deg[idx][1];
                }
            }
            float minEl = lsDirs[1];
            float maxEl = lsDirs[1];
            for (int32_t i = 1; i < outCh; ++i) {
                minEl = std::min(minEl, lsDirs[i * 2 + 1]);
                maxEl = std::max(maxEl, lsDirs[i * 2 + 1]);
            }
            const LOUDSPEAKER_AMBI_DECODER_METHODS lsMethod =
                (outCh >= 6 && (maxEl - minEl) > 10.0f)
                    ? LOUDSPEAKER_DECODER_ALLRAD
                    : LOUDSPEAKER_DECODER_EPAD;
            ambiSpeakerDecMtx_.assign(static_cast<size_t>(outCh) * static_cast<size_t>(activeNumSh_), 0.0f);
            getLoudspeakerDecoderMtx(
                lsDirs.data(),
                outCh,
                lsMethod,
                activeAmbiOrder_,
                1,
                ambiSpeakerDecMtx_.data()
            );
        }
    } else if (config_.mode == SPATIAL_MODE_SOFA) {
        // Standalone SOFA HRTF convolution using +/-30 deg stereo ears with zero stacked effects
        HrirPairKernel kL, kR;
        computeSingleHrirKernelLocked(30.0f, 0.0f, kL);
        computeSingleHrirKernelLocked(-30.0f, 0.0f, kR);
        sourceKernels_.push_back(std::move(kL));
        sourceKernels_.push_back(std::move(kR));
        sourceAzimuthDeg_ = {30.0f, -30.0f};
        sourceElevationDeg_ = {0.0f, 0.0f};
        sourceBaseGain_ = {1.0f, 1.0f};
    }

    rebuildEarlyReflectionsLocked();
}

void CinencciSpatialEngine::rebuildEarlyReflectionsLocked() {
    earlyTaps_.clear();
    const bool needRoom = config_.mode != SPATIAL_MODE_SOFA &&
        (config_.roomEnabled || (config_.mode == SPATIAL_MODE_ROOM_ACOUSTICS));
    if (!needRoom) {
        fdnFeedbackGain_ = 0.0f;
        return;
    }

    const int32_t fs = std::max(8000, config_.sampleRate);
    // Compute RT60-calibrated feedback gain for our 4-line prime-length FDN late tail
    const float avgDelaySec = 2193.5f / static_cast<float>(fs);
    const float rt60 = clampf(config_.roomReverbTimeSec, 0.15f, 3.5f);
    // |g| = 10^(-3 * d / RT60) scaled down by 1/sqrt(4) = 0.5 Hadamard feedback norm
    const float rtGain = std::pow(10.0f, (-3.0f * avgDelaySec) / rt60);
    fdnFeedbackGain_ = clampf(rtGain * 0.485f, 0.05f, 0.485f);
    fdnDampingCoeff_ = clampf(0.15f + 0.70f * config_.roomAbsorption, 0.10f, 0.88f);

    // Run SAF ims_shoebox once at configuration time to extract physically accurate early reflections
    const float dimScale = 4.0f + clampf(config_.roomSize, 0.05f, 1.0f) * 18.0f;
    float roomDims[3] = {dimScale * 1.15f, dimScale, dimScale * 0.48f};
    const float absCoeff = clampf(0.08f + config_.roomAbsorption * 0.72f, 0.05f, 0.85f);
    float absWalls[6] = {absCoeff, absCoeff, absCoeff, absCoeff, absCoeff * 0.9f, absCoeff * 1.1f};

    void* hIms = nullptr;
    ims_shoebox_create(&hIms, roomDims, absWalls, 125.0f, 1, 343.0f, static_cast<float>(fs));
    if (!hIms) return;

    constexpr int32_t kImsBlock = 256;
    std::vector<float> srcSigL(kImsBlock, 0.0f);
    std::vector<float> srcSigR(kImsBlock, 0.0f);
    float* pSrcL = srcSigL.data();
    float* pSrcR = srcSigR.data();

    float recPos[3] = {roomDims[0] * 0.5f, roomDims[1] * 0.35f, 1.25f};
    float srcPosL[3] = {clampf(recPos[0] - 0.9f, 0.3f, roomDims[0] - 0.3f), clampf(recPos[1] + 1.4f, 0.3f, roomDims[1] - 0.3f), 1.25f};
    float srcPosR[3] = {clampf(recPos[0] + 0.9f, 0.3f, roomDims[0] - 0.3f), clampf(recPos[1] + 1.4f, 0.3f, roomDims[1] - 0.3f), 1.25f};

    std::vector<std::vector<float>> recChannels(4, std::vector<float>(kImsBlock, 0.0f));
    float* recPtrsStorage[4] = {recChannels[0].data(), recChannels[1].data(), recChannels[2].data(), recChannels[3].data()};
    float** pRecSH = recPtrsStorage;

    ims_shoebox_addSource(hIms, srcPosL, &pSrcL);
    ims_shoebox_addSource(hIms, srcPosR, &pSrcR);
    const int recId = ims_shoebox_addReceiverSH(hIms, 1, recPos, &pRecSH);
    ims_shoebox_computeEchograms(hIms, 2, -1.0f);

    constexpr int32_t kTotalSimSamples = 4096;
    std::vector<float> irW(kTotalSimSamples, 0.0f);
    std::vector<float> irY(kTotalSimSamples, 0.0f);
    for (int32_t offset = 0; offset < kTotalSimSamples; offset += kImsBlock) {
        std::fill(srcSigL.begin(), srcSigL.end(), 0.0f);
        std::fill(srcSigR.begin(), srcSigR.end(), 0.0f);
        if (offset == 0) {
            srcSigL[0] = 1.0f;
            srcSigR[0] = 1.0f;
        }
        ims_shoebox_applyEchogramTD(hIms, recId, kImsBlock, 0);
        for (int32_t i = 0; i < kImsBlock; ++i) {
            irW[offset + i] = recChannels[0][i];
            irY[offset + i] = recChannels[1][i];
        }
    }
    ims_shoebox_destroy(&hIms);

    // Extract strongest sparse reflections after direct arrival peak
    int32_t firstDirect = -1;
    for (int32_t i = 0; i < kTotalSimSamples; ++i) {
        if (std::fabs(irW[i]) > 1e-4f) {
            firstDirect = i;
            break;
        }
    }
    const int32_t startScan = (firstDirect >= 0) ? (firstDirect + std::max(32, fs / 400)) : 64;
    for (int32_t i = startScan; i < kTotalSimSamples && static_cast<int32_t>(earlyTaps_.size()) < kMaxEarlyTaps; ++i) {
        const float wVal = irW[i];
        const float yVal = irY[i];
        const float mag = std::fabs(wVal) + 0.5f * std::fabs(yVal);
        if (mag > 0.015f) {
            EarlyTap tap{};
            tap.delaySamples = std::min(i, 16000);
            tap.gainL = clampf(0.45f * (wVal + 0.707f * yVal), -0.45f, 0.45f);
            tap.gainR = clampf(0.45f * (wVal - 0.707f * yVal), -0.45f, 0.45f);
            earlyTaps_.push_back(tap);
            i += std::max(16, fs / 1500); // enforce min tap spacing
        }
    }
}

bool CinencciSpatialEngine::configure(const SpatialEngineConfig& cfg) {
    std::lock_guard<std::mutex> lock(mutex_);
    const int32_t clampedRate = clampi(cfg.sampleRate, 8000, 768000);
    const int32_t clampedInCh = clampi(cfg.inputChannels, 1, kMaxSupportedChannels);
    const int32_t clampedOutCh = clampi(cfg.outputChannels, 2, kMaxSupportedChannels);

    const bool sampleRateChanged = !initialized_ || (config_.sampleRate != clampedRate);
    config_ = cfg;
    config_.sampleRate = clampedRate;
    config_.inputChannels = clampedInCh;
    config_.outputChannels = clampedOutCh;

    if (sampleRateChanged) {
        rebuildResampledHrirBankLocked(clampedRate);
    }
    rebuildProcessingKernelsLocked();
    initialized_ = true;
    return true;
}

void CinencciSpatialEngine::convolveHrirBlock(
    const float* inMono,
    int32_t numFrames,
    int32_t kernelIdx,
    const HrirPairKernel& kernel,
    float gain,
    float* outLeft,
    float* outRight
) {
    if (kernelIdx < 0 || kernelIdx >= static_cast<int32_t>(firHistories_.size()) || kernel.length <= 0) {
        return;
    }
    DelayHistory& hist = firHistories_[kernelIdx];
    const int32_t kLen = std::min(kernel.length, kMaxHrirLen);
    const float* kL = kernel.left.data();
    const float* kR = kernel.right.data();
    float* ring = hist.ring.data();
    int32_t w = hist.writePos;

    for (int32_t f = 0; f < numFrames; ++f) {
        ring[w] = inMono[f];
        float accL = 0.0f;
        float accR = 0.0f;
        int32_t r = w;
        for (int32_t k = 0; k < kLen; ++k) {
            const float x = ring[r];
            accL += x * kL[k];
            accR += x * kR[k];
            if (--r < 0) r = kMaxHrirLen - 1;
        }
        outLeft[f] += accL * gain;
        outRight[f] += accR * gain;
        if (++w >= kMaxHrirLen) w = 0;
    }
    hist.writePos = w;
}

void CinencciSpatialEngine::applyDistanceAndAirFilter(int32_t frames, float distanceMeters) {
    const float dist = clampf(distanceMeters, 0.4f, 6.0f);
    // Gentle distance roll-off anchored around 1.5m reference + air absorption high-shelf damping
    const float distAtten = clampf(1.5f / (0.5f + dist * 0.65f), 0.35f, 1.25f);
    const float airAlpha = clampf((dist - 0.5f) * 0.05f, 0.0f, 0.42f);
    for (int32_t f = 0; f < frames; ++f) {
        const float sL = outLeftScratch_[f] * distAtten;
        const float sR = outRightScratch_[f] * distAtten;
        airLpState_[0] += (1.0f - airAlpha) * (sL - airLpState_[0]);
        airLpState_[1] += (1.0f - airAlpha) * (sR - airLpState_[1]);
        outLeftScratch_[f] = sL * (1.0f - airAlpha * 0.5f) + airLpState_[0] * (airAlpha * 0.5f);
        outRightScratch_[f] = sR * (1.0f - airAlpha * 0.5f) + airLpState_[1] * (airAlpha * 0.5f);
    }
}

void CinencciSpatialEngine::applyRoomAcoustics(float* left, float* right, int32_t frames) {
    const float wet = clampf(config_.roomWetDryMix, 0.0f, 0.85f);
    if (wet <= 0.001f) return;
    const float dry = std::sqrt(1.0f - wet * 0.5f);
    const float wetGain = std::sqrt(wet);

    const int32_t ringMask = static_cast<int32_t>(earlyRingL_.size()) - 1;
    const float* tapRingL = earlyRingL_.data();
    const float* tapRingR = earlyRingR_.data();

    for (int32_t f = 0; f < frames; ++f) {
        const float inL = left[f];
        const float inR = right[f];
        const float mid = 0.5f * (inL + inR);
        earlyRingL_[earlyRingWrite_] = inL;
        earlyRingR_[earlyRingWrite_] = inR;

        // Early reflections from SAF ims_shoebox taps
        float erL = 0.0f;
        float erR = 0.0f;
        for (const auto& tap : earlyTaps_) {
            const int32_t idx = (earlyRingWrite_ - tap.delaySamples) & ringMask;
            erL += tapRingL[idx] * tap.gainL;
            erR += tapRingR[idx] * tap.gainR;
        }
        earlyRingWrite_ = (earlyRingWrite_ + 1) & ringMask;

        // Late diffuse tail: 4x4 Hadamard FDN with damping LPF
        float d[4]{};
        for (int i = 0; i < kNumFdnLines; ++i) {
            const int32_t delay = std::min(fdnDelays_[i], kMaxFdnDelay - 1);
            int32_t readIdx = fdnWriteIdx_[i] - delay;
            if (readIdx < 0) readIdx += kMaxFdnDelay;
            const float raw = fdnBuffers_[i][readIdx];
            fdnLpState_[i] = raw * (1.0f - fdnDampingCoeff_) + fdnLpState_[i] * fdnDampingCoeff_;
            d[i] = fdnLpState_[i];
        }

        const float h0 = (d[0] + d[1] + d[2] + d[3]) * fdnFeedbackGain_;
        const float h1 = (d[0] - d[1] + d[2] - d[3]) * fdnFeedbackGain_;
        const float h2 = (d[0] + d[1] - d[2] - d[3]) * fdnFeedbackGain_;
        const float h3 = (d[0] - d[1] - d[2] + d[3]) * fdnFeedbackGain_;

        fdnBuffers_[0][fdnWriteIdx_[0]] = inL * 0.35f + erL * 0.25f + h0;
        fdnBuffers_[1][fdnWriteIdx_[1]] = inR * 0.35f + erR * 0.25f + h1;
        fdnBuffers_[2][fdnWriteIdx_[2]] = mid * 0.35f + erL * 0.20f + h2;
        fdnBuffers_[3][fdnWriteIdx_[3]] = (inL - inR) * 0.25f + erR * 0.20f + h3;

        for (int i = 0; i < kNumFdnLines; ++i) {
            fdnWriteIdx_[i] = (fdnWriteIdx_[i] + 1) % kMaxFdnDelay;
        }

        const float lateL = 0.45f * (d[0] + d[2] * 0.6f);
        const float lateR = 0.45f * (d[1] + d[3] * 0.6f);

        left[f] = clampf(inL * dry + (erL * 0.65f + lateL) * wetGain, -1.0f, 1.0f);
        right[f] = clampf(inR * dry + (erR * 0.65f + lateR) * wetGain, -1.0f, 1.0f);
    }
}

int32_t CinencciSpatialEngine::processInterleaved(
    const float* inputInterleaved,
    int32_t numInputFrames,
    float* outputInterleaved,
    int32_t maxOutputFrames
) {
    if (!inputInterleaved || !outputInterleaved || numInputFrames <= 0 || maxOutputFrames <= 0) {
        return 0;
    }

    std::unique_lock<std::mutex> lock(mutex_, std::try_to_lock);
    if (!lock.owns_lock()) {
        // Reconfiguration in progress — glitch-free unity pass-through fallback
        const int32_t frames = std::min(numInputFrames, maxOutputFrames);
        const int32_t copyCh = std::min(config_.inputChannels, config_.outputChannels);
        std::memset(outputInterleaved, 0, static_cast<size_t>(frames) * config_.outputChannels * sizeof(float));
        for (int32_t f = 0; f < frames; ++f) {
            for (int32_t ch = 0; ch < copyCh; ++ch) {
                outputInterleaved[f * config_.outputChannels + ch] = inputInterleaved[f * config_.inputChannels + ch];
            }
        }
        return frames;
    }

    // Check if head-tracking orientation changed significantly since last kernel build
    if (config_.enabled &&
        config_.mode != SPATIAL_MODE_SOFA &&
        (config_.headTrackingEnabled || config_.mode == SPATIAL_MODE_HEAD_TRACKING)) {
        const float curY = headYawDeg_.load(std::memory_order_relaxed);
        const float curP = headPitchDeg_.load(std::memory_order_relaxed);
        const float curR = headRollDeg_.load(std::memory_order_relaxed);
        if (std::fabs(curY - lastAppliedYaw_) > 1.25f ||
            std::fabs(curP - lastAppliedPitch_) > 1.25f ||
            std::fabs(curR - lastAppliedRoll_) > 1.25f) {
            if (config_.mode == SPATIAL_MODE_AMBISONICS &&
                activeAmbiOrder_ >= 1 &&
                activeAmbiOrder_ <= 3 &&
                ambiRotMtx_.size() >= static_cast<size_t>(activeNumSh_) * static_cast<size_t>(activeNumSh_)) {
                // Fast real-time SH rotation matrix refresh without rebuilding HRIR filters
                float R[3][3]{};
                euler2rotationMatrix(
                    wrapDeg(config_.sceneYawDeg - curY),
                    clampf(config_.scenePitchDeg - curP, -89.0f, 89.0f),
                    wrapDeg(config_.sceneRollDeg - curR),
                    1,
                    EULER_ROTATION_YAW_PITCH_ROLL,
                    R
                );
                getSHrotMtxReal(R, ambiRotMtx_.data(), activeAmbiOrder_);
                lastAppliedYaw_ = curY;
                lastAppliedPitch_ = curP;
                lastAppliedRoll_ = curR;
            } else {
                // Smoothly update directional HRIR kernels via fast nearest/VBAP update
                rebuildProcessingKernelsLocked();
            }
        }
    }

    const int32_t totalFrames = std::min(numInputFrames, maxOutputFrames);
    const int32_t inCh = std::max(1, std::min(config_.inputChannels, kMaxSupportedChannels));
    const int32_t outCh = std::max(2, std::min(config_.outputChannels, kMaxSupportedChannels));

    if (!config_.enabled) {
        std::memset(outputInterleaved, 0, static_cast<size_t>(totalFrames) * outCh * sizeof(float));
        for (int32_t f = 0; f < totalFrames; ++f) {
            if (inCh == 1) {
                const float s = inputInterleaved[f];
                outputInterleaved[f * outCh + 0] = s;
                outputInterleaved[f * outCh + 1] = s;
            } else {
                const int32_t copy = std::min(inCh, outCh);
                for (int32_t ch = 0; ch < copy; ++ch) {
                    outputInterleaved[f * outCh + ch] = inputInterleaved[f * inCh + ch];
                }
            }
        }
        return totalFrames;
    }

    // Process in chunks bounded by kMaxBlockFrames (no heap allocations)
    for (int32_t start = 0; start < totalFrames; start += kMaxBlockFrames) {
        const int32_t frames = std::min(kMaxBlockFrames, totalFrames - start);
        const float* inPtr = inputInterleaved + static_cast<size_t>(start) * inCh;
        float* outPtr = outputInterleaved + static_cast<size_t>(start) * outCh;

        // De-interleave into planar buffers
        for (int32_t ch = 0; ch < inCh; ++ch) {
            float* dst = &srcPlanar_[static_cast<size_t>(ch) * kMaxBlockFrames];
            for (int32_t f = 0; f < frames; ++f) {
                dst[f] = inPtr[f * inCh + ch];
            }
        }

        std::fill(outLeftScratch_.begin(), outLeftScratch_.begin() + frames, 0.0f);
        std::fill(outRightScratch_.begin(), outRightScratch_.begin() + frames, 0.0f);

        if (config_.mode == SPATIAL_MODE_BINAURAL_3D || config_.mode == SPATIAL_MODE_HEAD_TRACKING) {
            const float* srcL = &srcPlanar_[0];
            const float* srcR = (inCh >= 2) ? &srcPlanar_[kMaxBlockFrames] : srcL;
            if (sourceKernels_.size() >= 2) {
                convolveHrirBlock(srcL, frames, 0, sourceKernels_[0], 1.0f, outLeftScratch_.data(), outRightScratch_.data());
                convolveHrirBlock(srcR, frames, 1, sourceKernels_[1], 1.0f, outLeftScratch_.data(), outRightScratch_.data());
            }
            if (config_.mode == SPATIAL_MODE_BINAURAL_3D) {
                applyDistanceAndAirFilter(frames, config_.sourceDistanceMeters);
            }
        } else if (config_.mode == SPATIAL_MODE_VIRTUAL_SPEAKER) {
            const float* inL = &srcPlanar_[0];
            const float* inR = (inCh >= 2) ? &srcPlanar_[kMaxBlockFrames] : inL;
            // Construct Mid (phantom center) and Side for separation / center preservation
            float* buf0 = &srcPlanar_[2 * kMaxBlockFrames];
            float* buf1 = &srcPlanar_[3 * kMaxBlockFrames];
            const float centerScale = clampf(config_.phantomCenterGain, 0.25f, 1.5f);
            const float sep = clampf(config_.speakerSeparation, 0.5f, 1.6f);
            for (int32_t f = 0; f < frames; ++f) {
                const float mid = 0.5f * (inL[f] + inR[f]) * centerScale;
                const float side = 0.5f * (inL[f] - inR[f]) * sep;
                buf0[f] = mid + side;
                buf1[f] = mid - side;
            }

            if (config_.virtualSpeakerBinauralOut && !sourceKernels_.empty()) {
                convolveHrirBlock(buf0, frames, 0, sourceKernels_[0], sourceBaseGain_[0], outLeftScratch_.data(), outRightScratch_.data());
                convolveHrirBlock(buf1, frames, 1, sourceKernels_[1], sourceBaseGain_[1], outLeftScratch_.data(), outRightScratch_.data());
                if (config_.virtualLayout == VIRTUAL_LAYOUT_QUAD_4_0 && sourceKernels_.size() >= 4) {
                    // Ambient surround decorrelation (subtle delayed differential into virtual rear pair)
                    float* bufRearL = &srcPlanar_[4 * kMaxBlockFrames];
                    float* bufRearR = &srcPlanar_[5 * kMaxBlockFrames];
                    for (int32_t f = 0; f < frames; ++f) {
                        const float diff = 0.35f * (inL[f] - inR[f]);
                        bufRearL[f] = diff;
                        bufRearR[f] = -diff;
                    }
                    convolveHrirBlock(bufRearL, frames, 2, sourceKernels_[2], sourceBaseGain_[2], outLeftScratch_.data(), outRightScratch_.data());
                    convolveHrirBlock(bufRearR, frames, 3, sourceKernels_[3], sourceBaseGain_[3], outLeftScratch_.data(), outRightScratch_.data());
                }
            } else {
                // Loudspeaker output without HRTF double-filtering
                for (int32_t f = 0; f < frames; ++f) {
                    outLeftScratch_[f] = clampf(buf0[f], -1.0f, 1.0f);
                    outRightScratch_[f] = clampf(buf1[f], -1.0f, 1.0f);
                }
            }
        } else if (config_.mode == SPATIAL_MODE_SURROUND) {
            const int32_t expectedCh = (config_.surroundLayout == SURROUND_LAYOUT_7_1) ? 8 : 6;
            const bool directMultichannelOut =
                config_.surroundAllowPhysicalMultichannel && outCh >= expectedCh;

            // Populate surround planar slots [2..9] when input is stereo or incomplete multichannel
            float* chSlots[8] = {
                &srcPlanar_[8 * kMaxBlockFrames],
                &srcPlanar_[9 * kMaxBlockFrames],
                &srcPlanar_[10 * kMaxBlockFrames],
                &srcPlanar_[11 * kMaxBlockFrames],
                &srcPlanar_[12 * kMaxBlockFrames],
                &srcPlanar_[13 * kMaxBlockFrames],
                &srcPlanar_[14 * kMaxBlockFrames],
                &srcPlanar_[15 * kMaxBlockFrames]
            };

            if (inCh >= expectedCh) {
                for (int32_t c = 0; c < expectedCh; ++c) {
                    std::memcpy(chSlots[c], &srcPlanar_[static_cast<size_t>(c) * kMaxBlockFrames], frames * sizeof(float));
                }
            } else {
                // Passive Dolby/Matrix-style extract from stereo L/R so missing discrete channels remain musical
                const float* inL = &srcPlanar_[0];
                const float* inR = (inCh >= 2) ? &srcPlanar_[kMaxBlockFrames] : inL;
                for (int32_t f = 0; f < frames; ++f) {
                    const float l = inL[f];
                    const float r = inR[f];
                    const float c = 0.5f * (l + r);
                    const float s = 0.5f * (l - r);
                    chSlots[0][f] = l * 0.85f;
                    chSlots[1][f] = r * 0.85f;
                    chSlots[2][f] = c * 0.65f;
                    chSlots[3][f] = c * 0.35f; // sub-bass energy proxy
                    chSlots[4][f] = s * 0.70f;
                    chSlots[5][f] = -s * 0.70f;
                    if (expectedCh == 8) {
                        chSlots[6][f] = s * 0.50f;
                        chSlots[7][f] = -s * 0.50f;
                    }
                }
            }

            if (directMultichannelOut) {
                std::memset(outPtr, 0, static_cast<size_t>(frames) * outCh * sizeof(float));
                for (int32_t f = 0; f < frames; ++f) {
                    for (int32_t c = 0; c < expectedCh; ++c) {
                        outPtr[f * outCh + c] = clampf(chSlots[c][f], -1.0f, 1.0f);
                    }
                }
                continue;
            }

            if (config_.surroundUseBinauralForStereoOut && sourceKernels_.size() >= static_cast<size_t>(expectedCh)) {
                for (int32_t c = 0; c < expectedCh; ++c) {
                    convolveHrirBlock(
                        chSlots[c],
                        frames,
                        c,
                        sourceKernels_[c],
                        sourceBaseGain_[c],
                        outLeftScratch_.data(),
                        outRightScratch_.data()
                    );
                }
            } else {
                // Standard ITU stereo downmix: L + 0.707*C + 0.707*Ls + 0.5*Lrs
                for (int32_t f = 0; f < frames; ++f) {
                    const float cSum = 0.707f * chSlots[2][f] + 0.5f * chSlots[3][f];
                    const float backL = (expectedCh == 8) ? (0.5f * chSlots[6][f]) : 0.0f;
                    const float backR = (expectedCh == 8) ? (0.5f * chSlots[7][f]) : 0.0f;
                    outLeftScratch_[f] = clampf(chSlots[0][f] + cSum + 0.707f * chSlots[4][f] + backL, -1.0f, 1.0f);
                    outRightScratch_[f] = clampf(chSlots[1][f] + cSum + 0.707f * chSlots[5][f] + backR, -1.0f, 1.0f);
                }
            }
        } else if (config_.mode == SPATIAL_MODE_AMBISONICS) {
            const int32_t nSH = activeNumSh_;
            const size_t neededScratch = static_cast<size_t>(nSH) * static_cast<size_t>(frames);
            if (nSH <= 0 || nSH > kMaxSupportedChannels ||
                shScratchIn_.size() < neededScratch ||
                shScratchRot_.size() < neededScratch ||
                ambiRotMtx_.size() < static_cast<size_t>(nSH) * static_cast<size_t>(nSH)) {
                const float* inL = &srcPlanar_[0];
                const float* inR = (inCh >= 2) ? &srcPlanar_[kMaxBlockFrames] : inL;
                std::memcpy(outLeftScratch_.data(), inL, static_cast<size_t>(frames) * sizeof(float));
                std::memcpy(outRightScratch_.data(), inR, static_cast<size_t>(frames) * sizeof(float));
            } else {
                std::fill(shScratchIn_.begin(), shScratchIn_.begin() + neededScratch, 0.0f);

                if (inCh >= nSH) {
                    for (int32_t sh = 0; sh < nSH; ++sh) {
                        std::memcpy(
                            &shScratchIn_[static_cast<size_t>(sh) * frames],
                            &srcPlanar_[static_cast<size_t>(sh) * kMaxBlockFrames],
                            static_cast<size_t>(frames) * sizeof(float)
                        );
                    }
                    // Convert FuMa -> ACN / N3D using real SAF utilities
                    if (config_.ambisonicsChannelOrder == AMBI_ORDER_FUMA) {
                        convertHOAChannelConvention(
                            shScratchIn_.data(),
                            activeAmbiOrder_,
                            frames,
                            HOA_CH_ORDER_FUMA,
                            HOA_CH_ORDER_ACN
                        );
                    }
                    const HOA_NORM srcNorm =
                        (config_.ambisonicsNorm == AMBI_NORM_N3D) ? HOA_NORM_N3D :
                        (config_.ambisonicsNorm == AMBI_NORM_FUMA) ? HOA_NORM_FUMA : HOA_NORM_SN3D;
                    if (srcNorm != HOA_NORM_N3D) {
                        convertHOANormConvention(shScratchIn_.data(), activeAmbiOrder_, frames, srcNorm, HOA_NORM_N3D);
                    }
                } else {
                    // Encode stereo/mono source into N3D/ACN soundfield at +/-35° for instant audition
                    float dirsRad[2][2] = {
                        {35.0f * kDegToRad, kPi * 0.5f},
                        {-35.0f * kDegToRad, kPi * 0.5f}
                    };
                    float shWeights[32]{};
                    getSHreal(activeAmbiOrder_, &dirsRad[0][0], 2, shWeights);
                    const float* inL = &srcPlanar_[0];
                    const float* inR = (inCh >= 2) ? &srcPlanar_[kMaxBlockFrames] : inL;
                    for (int32_t sh = 0; sh < nSH; ++sh) {
                        const float wL = shWeights[sh * 2 + 0];
                        const float wR = shWeights[sh * 2 + 1];
                        float* dst = &shScratchIn_[static_cast<size_t>(sh) * frames];
                        for (int32_t f = 0; f < frames; ++f) {
                            dst[f] = inL[f] * wL + inR[f] * wR;
                        }
                    }
                }

                // Apply real-time 3D SH soundfield rotation: shScratchRot = ambiRotMtx_ * shScratchIn
                cblas_sgemm(
                    CblasRowMajor,
                    CblasNoTrans,
                    CblasNoTrans,
                    nSH,
                    frames,
                    nSH,
                    1.0f,
                    ambiRotMtx_.data(),
                    nSH,
                    shScratchIn_.data(),
                    frames,
                    0.0f,
                    shScratchRot_.data(),
                    frames
                );

                const bool useSpeakerMatrix =
                    !config_.ambisonicsDecodeToBinaural &&
                    outCh >= 4 &&
                    ambiSpeakerDecMtx_.size() >= static_cast<size_t>(outCh) * static_cast<size_t>(nSH);

                if (!useSpeakerMatrix) {
                    const int32_t maxSh = std::min(
                        nSH,
                        std::min(static_cast<int32_t>(ambiBinauralFilters_.size()), static_cast<int32_t>(firHistories_.size()))
                    );
                    for (int32_t sh = 0; sh < maxSh; ++sh) {
                        convolveHrirBlock(
                            &shScratchRot_[static_cast<size_t>(sh) * frames],
                            frames,
                            sh,
                            ambiBinauralFilters_[sh],
                            1.0f,
                            outLeftScratch_.data(),
                            outRightScratch_.data()
                        );
                    }
                } else {
                    // Decode directly to physical loudspeaker layout
                    std::fill(srcPlanar_.begin(), srcPlanar_.begin() + static_cast<size_t>(outCh) * kMaxBlockFrames, 0.0f);
                    cblas_sgemm(
                        CblasRowMajor,
                        CblasNoTrans,
                        CblasNoTrans,
                        outCh,
                        frames,
                        nSH,
                        1.0f,
                        ambiSpeakerDecMtx_.data(),
                        nSH,
                        shScratchRot_.data(),
                        frames,
                        0.0f,
                        srcPlanar_.data(),
                        kMaxBlockFrames
                    );
                    for (int32_t f = 0; f < frames; ++f) {
                        for (int32_t c = 0; c < outCh; ++c) {
                            outPtr[f * outCh + c] = clampf(srcPlanar_[static_cast<size_t>(c) * kMaxBlockFrames + f], -1.0f, 1.0f);
                        }
                    }
                    continue;
                }
            }
        } else if (config_.mode == SPATIAL_MODE_ROOM_ACOUSTICS) {
            const float* inL = &srcPlanar_[0];
            const float* inR = (inCh >= 2) ? &srcPlanar_[kMaxBlockFrames] : inL;
            std::memcpy(outLeftScratch_.data(), inL, static_cast<size_t>(frames) * sizeof(float));
            std::memcpy(outRightScratch_.data(), inR, static_cast<size_t>(frames) * sizeof(float));
        } else if (config_.mode == SPATIAL_MODE_SOFA) {
            const float* srcL = &srcPlanar_[0];
            const float* srcR = (inCh >= 2) ? &srcPlanar_[kMaxBlockFrames] : srcL;
            if (sourceKernels_.size() >= 2) {
                convolveHrirBlock(srcL, frames, 0, sourceKernels_[0], 1.0f, outLeftScratch_.data(), outRightScratch_.data());
                convolveHrirBlock(srcR, frames, 1, sourceKernels_[1], 1.0f, outLeftScratch_.data(), outRightScratch_.data());
            } else {
                std::memcpy(outLeftScratch_.data(), srcL, static_cast<size_t>(frames) * sizeof(float));
                std::memcpy(outRightScratch_.data(), srcR, static_cast<size_t>(frames) * sizeof(float));
            }
        }

        if (config_.mode != SPATIAL_MODE_SOFA &&
            (config_.roomEnabled || config_.mode == SPATIAL_MODE_ROOM_ACOUSTICS)) {
            applyRoomAcoustics(outLeftScratch_.data(), outRightScratch_.data(), frames);
        }

        // Write final interleaved stereo output (zero other channels if outCh > 2)
        std::memset(outPtr, 0, static_cast<size_t>(frames) * outCh * sizeof(float));
        for (int32_t f = 0; f < frames; ++f) {
            outPtr[f * outCh + 0] = clampf(outLeftScratch_[f], -1.0f, 1.0f);
            outPtr[f * outCh + 1] = clampf(outRightScratch_[f], -1.0f, 1.0f);
        }
    }

    return totalFrames;
}

} // namespace cinencci
