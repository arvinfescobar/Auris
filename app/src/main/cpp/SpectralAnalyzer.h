#pragma once

#include <cstdint>
#include <vector>

namespace cinencci {

enum class SpectralWindowType : int32_t {
    HANN = 0,
    HAMMING = 1,
    BLACKMAN_HARRIS = 2,
    RECTANGULAR = 3
};

enum class SpectralChannelMode : int32_t {
    LR_SUM = 0,
    LEFT = 1,
    RIGHT = 2,
    MID = 3,
    SIDE = 4
};

class SpectralAnalyzerKernel {
public:
    SpectralAnalyzerKernel() = default;
    ~SpectralAnalyzerKernel() = default;

    // Computes windowed FFT magnitude mapped onto numBins logarithmically spaced frequency bands.
    // All inputs/outputs are caller-provided arrays; internal scratch buffers resize only when fftSize changes.
    // outStats: [0]=peakFreqHz, [1]=peakDb, [2]=rmsLeftDb, [3]=rmsRightDb
    bool computeLogSpectrum(
        const float* leftSamples,
        const float* rightSamples,
        int32_t fftSize,
        int32_t sampleRateHz,
        int32_t windowType,
        int32_t channelMode,
        bool computeStereoRight,
        float minFreqHz,
        float maxFreqHz,
        int32_t numBins,
        float* outMainDb,
        float* outRightDb,
        float* outStats
    );

private:
    void ensurePrepared(int32_t fftSize, int32_t windowType);
    void fftInPlace(float* re, float* im, int32_t n);
    void mapBinsToLogDb(
        const float* re,
        const float* im,
        int32_t fftSize,
        int32_t sampleRateHz,
        double coherentGain,
        float minFreqHz,
        float maxFreqHz,
        int32_t numBins,
        float* outDb,
        float* outPeakFreqHz,
        float* outPeakDb
    );

    int32_t cachedFftSize_ = 0;
    int32_t cachedWindowType_ = -1;
    double cachedCoherentGain_ = 1.0;

    std::vector<float> windowCoeffs_;
    std::vector<float> cosTable_;
    std::vector<float> sinTable_;
    std::vector<int32_t> bitRev_;
    std::vector<float> fftRe_;
    std::vector<float> fftIm_;
    std::vector<float> fftReR_;
    std::vector<float> fftImR_;
};

} // namespace cinencci
