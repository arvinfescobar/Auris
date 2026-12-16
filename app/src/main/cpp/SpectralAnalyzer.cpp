#include "SpectralAnalyzer.h"

#include <algorithm>
#include <cmath>

namespace cinencci {

namespace {
constexpr double kPi = 3.14159265358979323846;
constexpr double kMinDb = -140.0;
constexpr double kMinAmplitude = 1e-7;

bool isValidPowerOfTwoFftSize(int32_t n) {
    return n == 2048 || n == 4096 || n == 8192 || n == 16384 || n == 1024;
}
} // namespace

void SpectralAnalyzerKernel::ensurePrepared(int32_t fftSize, int32_t windowType) {
    if (cachedFftSize_ != fftSize) {
        cachedFftSize_ = fftSize;
        cachedWindowType_ = -1;

        windowCoeffs_.resize(fftSize);
        fftRe_.resize(fftSize);
        fftIm_.resize(fftSize);
        fftReR_.resize(fftSize);
        fftImR_.resize(fftSize);

        // Precompute bit-reversal permutation
        bitRev_.resize(fftSize);
        int32_t bits = 0;
        while ((1 << bits) < fftSize) bits++;
        for (int32_t i = 0; i < fftSize; ++i) {
            int32_t rev = 0;
            for (int32_t b = 0; b < bits; ++b) {
                if ((i >> b) & 1) {
                    rev |= (1 << (bits - 1 - b));
                }
            }
            bitRev_[i] = rev;
        }

        // Precompute half-size twiddle table
        const int32_t half = fftSize / 2;
        cosTable_.resize(half);
        sinTable_.resize(half);
        for (int32_t k = 0; k < half; ++k) {
            const double angle = -2.0 * kPi * static_cast<double>(k) / static_cast<double>(fftSize);
            cosTable_[k] = static_cast<float>(std::cos(angle));
            sinTable_[k] = static_cast<float>(std::sin(angle));
        }
    }

    if (cachedWindowType_ != windowType) {
        cachedWindowType_ = windowType;
        double sum = 0.0;
        const double denom = static_cast<double>(fftSize - 1);
        for (int32_t i = 0; i < fftSize; ++i) {
            const double t = static_cast<double>(i) / denom;
            double w = 1.0;
            switch (windowType) {
                case static_cast<int32_t>(SpectralWindowType::HANN):
                    w = 0.5 * (1.0 - std::cos(2.0 * kPi * t));
                    break;
                case static_cast<int32_t>(SpectralWindowType::HAMMING):
                    w = 0.54 - 0.46 * std::cos(2.0 * kPi * t);
                    break;
                case static_cast<int32_t>(SpectralWindowType::BLACKMAN_HARRIS):
                    w = 0.35875
                        - 0.48829 * std::cos(2.0 * kPi * t)
                        + 0.14128 * std::cos(4.0 * kPi * t)
                        - 0.01168 * std::cos(6.0 * kPi * t);
                    break;
                case static_cast<int32_t>(SpectralWindowType::RECTANGULAR):
                default:
                    w = 1.0;
                    break;
            }
            windowCoeffs_[i] = static_cast<float>(w);
            sum += w;
        }
        // Single-sided FFT normalization uses coherent sum / 2 for real positive frequencies
        cachedCoherentGain_ = std::max(1.0, sum * 0.5);
    }
}

void SpectralAnalyzerKernel::fftInPlace(float* re, float* im, int32_t n) {
    for (int32_t i = 0; i < n; ++i) {
        const int32_t j = bitRev_[i];
        if (i < j) {
            std::swap(re[i], re[j]);
            std::swap(im[i], im[j]);
        }
    }

    for (int32_t len = 2; len <= n; len <<= 1) {
        const int32_t halfLen = len >> 1;
        const int32_t tableStep = n / len;
        for (int32_t start = 0; start < n; start += len) {
            int32_t tableIdx = 0;
            for (int32_t k = 0; k < halfLen; ++k) {
                const float wr = cosTable_[tableIdx];
                const float wi = sinTable_[tableIdx];
                tableIdx += tableStep;

                const int32_t evenIdx = start + k;
                const int32_t oddIdx = evenIdx + halfLen;

                const float orVal = re[oddIdx];
                const float oiVal = im[oddIdx];
                const float tr = wr * orVal - wi * oiVal;
                const float ti = wr * oiVal + wi * orVal;

                const float er = re[evenIdx];
                const float ei = im[evenIdx];
                re[oddIdx] = er - tr;
                im[oddIdx] = ei - ti;
                re[evenIdx] = er + tr;
                im[evenIdx] = ei + ti;
            }
        }
    }
}

void SpectralAnalyzerKernel::mapBinsToLogDb(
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
) {
    const int32_t nyquistBin = (fftSize / 2) - 1;
    const double sr = static_cast<double>(std::max(8000, sampleRateHz));
    const double safeMinF = std::clamp(static_cast<double>(minFreqHz), 10.0, sr * 0.45);
    const double safeMaxF = std::clamp(static_cast<double>(maxFreqHz), safeMinF + 50.0, sr * 0.5);
    const double logMin = std::log10(safeMinF);
    const double logSpan = std::log10(safeMaxF) - logMin;
    const double invCoherent = 1.0 / coherentGain;

    float peakFreq = static_cast<float>(safeMinF);
    double peakMag = 0.0;

    // Also locate overall exact dominant bin peak within [safeMinF .. safeMaxF]
    const int32_t startK = std::clamp(static_cast<int32_t>(std::floor((safeMinF / sr) * fftSize)), 1, nyquistBin);
    const int32_t endK = std::clamp(static_cast<int32_t>(std::ceil((safeMaxF / sr) * fftSize)), startK, nyquistBin);
    int32_t maxK = startK;
    for (int32_t k = startK; k <= endK; ++k) {
        const double r = re[k];
        const double imv = im[k];
        const double magSq = r * r + imv * imv;
        if (magSq > peakMag) {
            peakMag = magSq;
            maxK = k;
        }
    }
    const double peakAmp = std::sqrt(peakMag) * invCoherent;
    peakFreq = static_cast<float>((static_cast<double>(maxK) * sr) / static_cast<double>(fftSize));
    const float peakDbVal = static_cast<float>(
        peakAmp > kMinAmplitude ? std::clamp(20.0 * std::log10(peakAmp), kMinDb, 6.0) : kMinDb
    );

    if (outPeakFreqHz) *outPeakFreqHz = peakFreq;
    if (outPeakDb) *outPeakDb = peakDbVal;

    const double binHz = sr / static_cast<double>(fftSize);
    for (int32_t i = 0; i < numBins; ++i) {
        const double frac0 = static_cast<double>(i) / static_cast<double>(numBins);
        const double frac1 = static_cast<double>(i + 1) / static_cast<double>(numBins);
        const double f0 = std::pow(10.0, logMin + frac0 * logSpan);
        const double f1 = std::pow(10.0, logMin + frac1 * logSpan);
        const double fCenter = std::sqrt(f0 * f1);

        const double exactK0 = f0 / binHz;
        const double exactK1 = f1 / binHz;
        const int32_t k0 = std::clamp(static_cast<int32_t>(std::floor(exactK0)), 1, nyquistBin);
        const int32_t k1 = std::clamp(static_cast<int32_t>(std::ceil(exactK1)), k0, nyquistBin);

        double bandAmp = 0.0;
        if (k1 - k0 <= 1) {
            // Sub-bass & tight low-frequency region: smooth linear interpolation between adjacent FFT bins
            const double exactK = std::clamp(fCenter / binHz, 1.0, static_cast<double>(nyquistBin));
            const int32_t idxLo = std::clamp(static_cast<int32_t>(std::floor(exactK)), 1, nyquistBin);
            const int32_t idxHi = std::min(idxLo + 1, nyquistBin);
            const double frac = exactK - idxLo;
            const double mLo = std::hypot(static_cast<double>(re[idxLo]), static_cast<double>(im[idxLo]));
            const double mHi = std::hypot(static_cast<double>(re[idxHi]), static_cast<double>(im[idxHi]));
            bandAmp = (mLo * (1.0 - frac) + mHi * frac) * invCoherent;
        } else {
            // Multiple bins per log column: take peak magnitude so narrow harmonics stand out cleanly
            double maxSq = 0.0;
            for (int32_t k = k0; k <= k1; ++k) {
                const double r = re[k];
                const double imv = im[k];
                const double mSq = r * r + imv * imv;
                if (mSq > maxSq) maxSq = mSq;
            }
            bandAmp = std::sqrt(maxSq) * invCoherent;
        }

        const float db = static_cast<float>(
            bandAmp > kMinAmplitude ? std::clamp(20.0 * std::log10(bandAmp), kMinDb, 6.0) : kMinDb
        );
        outDb[i] = db;
    }
}

bool SpectralAnalyzerKernel::computeLogSpectrum(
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
) {
    if (!leftSamples || !rightSamples || !outMainDb || numBins <= 0) return false;
    if (!isValidPowerOfTwoFftSize(fftSize)) return false;

    ensurePrepared(fftSize, windowType);

    double sumSqL = 0.0;
    double sumSqR = 0.0;
    const float* w = windowCoeffs_.data();

    for (int32_t i = 0; i < fftSize; ++i) {
        const float l = leftSamples[i];
        const float r = rightSamples[i];
        sumSqL += static_cast<double>(l) * l;
        sumSqR += static_cast<double>(r) * r;

        float sig = 0.0f;
        switch (channelMode) {
            case static_cast<int32_t>(SpectralChannelMode::LEFT):
                sig = l;
                break;
            case static_cast<int32_t>(SpectralChannelMode::RIGHT):
                sig = r;
                break;
            case static_cast<int32_t>(SpectralChannelMode::MID):
                sig = 0.5f * (l + r);
                break;
            case static_cast<int32_t>(SpectralChannelMode::SIDE):
                sig = 0.5f * (l - r);
                break;
            case static_cast<int32_t>(SpectralChannelMode::LR_SUM):
            default:
                sig = 0.5f * (l + r);
                break;
        }

        const float win = w[i];
        if (computeStereoRight && outRightDb) {
            fftRe_[i] = l * win;
            fftIm_[i] = 0.0f;
            fftReR_[i] = r * win;
            fftImR_[i] = 0.0f;
        } else {
            fftRe_[i] = sig * win;
            fftIm_[i] = 0.0f;
        }
    }

    fftInPlace(fftRe_.data(), fftIm_.data(), fftSize);

    float peakFreqHz = minFreqHz;
    float peakDb = static_cast<float>(kMinDb);
    mapBinsToLogDb(
        fftRe_.data(),
        fftIm_.data(),
        fftSize,
        sampleRateHz,
        cachedCoherentGain_,
        minFreqHz,
        maxFreqHz,
        numBins,
        outMainDb,
        &peakFreqHz,
        &peakDb
    );

    if (computeStereoRight && outRightDb) {
        fftInPlace(fftReR_.data(), fftImR_.data(), fftSize);
        float peakFreqR = minFreqHz;
        float peakDbR = static_cast<float>(kMinDb);
        mapBinsToLogDb(
            fftReR_.data(),
            fftImR_.data(),
            fftSize,
            sampleRateHz,
            cachedCoherentGain_,
            minFreqHz,
            maxFreqHz,
            numBins,
            outRightDb,
            &peakFreqR,
            &peakDbR
        );
        if (peakDbR > peakDb) {
            peakDb = peakDbR;
            peakFreqHz = peakFreqR;
        }
    }

    if (outStats) {
        const double rmsL = std::sqrt(sumSqL / static_cast<double>(fftSize));
        const double rmsR = std::sqrt(sumSqR / static_cast<double>(fftSize));
        outStats[0] = peakFreqHz;
        outStats[1] = peakDb;
        outStats[2] = static_cast<float>(rmsL > kMinAmplitude ? std::clamp(20.0 * std::log10(rmsL), kMinDb, 6.0) : kMinDb);
        outStats[3] = static_cast<float>(rmsR > kMinAmplitude ? std::clamp(20.0 * std::log10(rmsR), kMinDb, 6.0) : kMinDb);
    }

    return true;
}

} // namespace cinencci
