#ifndef CINENCCI_DSD_DECODER_H
#define CINENCCI_DSD_DECODER_H

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace cinencci {

enum DsdOutputMode : int32_t {
    DSD_MODE_NATIVE_U32 = 0,
    DSD_MODE_DOP_24 = 1,
    DSD_MODE_DOP_32 = 2,
    DSD_MODE_PCM_DECIMATION = 3
};

struct DsdStreamInfo {
    bool isDffContainer = false;
    int32_t dsdSampleRateHz = 2822400; // e.g., 2822400 (DSD64), 5644800 (DSD128), 11289600 (DSD256), 22579200 (DSD512)
    int32_t dsdMultiplier = 64;        // 64, 128, 256, 512
    int32_t channelCount = 2;
    bool sourceLsbFirst = true;        // DSF bitsPerSample==1 is LSB-first; DFF & DSF(8) are MSB-first
    uint32_t dsfBlockBytesPerChannel = 4096;
    int64_t totalDsdSamplesPerChannel = 0;
    int64_t totalDsdBytesPerChannel = 0;
    int64_t durationUs = 0;
};

/**
 * Self-contained native C++ Direct Stream Digital (.dsf & .dff) demuxer, packer, and
 * calibrated 64/128-tap LUT decimator for ANDE.
 *
 * Output Modes:
 *   - DSD_MODE_NATIVE_U32: MSB-first chronological 32-bit raw DSD containers at dsdRate / 32
 *   - DSD_MODE_DOP_24 / DOP_32: Bit-exact DoP v1.1 (0x05/0xFA markers) at dsdRate / 16
 *   - DSD_MODE_PCM_DECIMATION: High-precision windowed-sinc LUT FIR + 4-pt cubic Hermite
 *     resampler with +6.0 dB DSD modulation headroom compensation and soft knee limiter
 */
class CinencciDsdDecoder {
public:
    CinencciDsdDecoder() = default;
    ~CinencciDsdDecoder();

    CinencciDsdDecoder(const CinencciDsdDecoder&) = delete;
    CinencciDsdDecoder& operator=(const CinencciDsdDecoder&) = delete;

    bool openFd(int fd, int64_t offsetBytes, int64_t lengthBytes);
    void close();

    bool isOpen() const { return ownedFd_ >= 0 && info_.totalDsdBytesPerChannel > 0; }
    const DsdStreamInfo& info() const { return info_; }

    /**
     * Configures active output mode and target PCM rate (used for DSD_MODE_PCM_DECIMATION).
     * Also returns negotiated output stream parameters.
     */
    void configureOutput(
        DsdOutputMode mode,
        int32_t targetPcmSampleRateHz,
        bool initialDopOddMarker,
        int32_t* outSampleRateHz,
        int32_t* outAndroidEncoding
    );

    DsdOutputMode outputMode() const { return outputMode_; }
    int32_t outputSampleRate() const { return outputSampleRateHz_; }
    int32_t outputAndroidEncoding() const { return outputAndroidEncoding_; }
    bool nextDopOddMarker() const { return dopOddMarker_; }
    void setNoiseShapingMode(int32_t mode);
    int32_t noiseShapingMode() const { return noiseShapingMode_.load(std::memory_order_acquire); }

    bool seekUs(int64_t targetUs);

    /**
     * Reads/packs/decimates DSD audio into [outBuffer] (capacity [maxBytes]).
     * Returns bytes written (>= 0), or -1 on fatal I/O error.
     */
    int32_t readFrames(uint8_t* outBuffer, size_t maxBytes, int64_t* outPtsUs, bool* outEos);

private:
    static constexpr size_t kMaxChannels = 8;
    static constexpr size_t kMaxDecimHistoryBytes = 32;

    bool readExactAt(int64_t absOffset, void* dst, size_t len) const;
    bool parseDsfHeader();
    bool parseDffHeader();

    bool refillNormalizedChannelBytes(size_t minBytesNeeded);
    void rebuildDecimationLut(int32_t bytesPerStep);
    void rebuildPostAntiAliasFir();
    void resetPostAntiAliasFir();
    float applyPostAntiAliasFir(int32_t channel, float sample);
    void resetNoiseShaper();
    double nextTpdfDither();
    float decimateStepAt(int32_t channel, size_t startHistByteIdx) const;
    int32_t emitNativeU32(uint8_t* outBuffer, size_t maxBytes, int64_t* outPtsUs, bool* outEos);
    int32_t emitDop(uint8_t* outBuffer, size_t maxBytes, bool pack32Bit, int64_t* outPtsUs, bool* outEos);
    int32_t emitPcmDecimated(uint8_t* outBuffer, size_t maxBytes, int64_t* outPtsUs, bool* outEos);

    int ownedFd_ = -1;
    int64_t streamBaseOffset_ = 0;
    int64_t streamEndOffset_ = 0;
    int64_t dataStartOffset_ = 0;
    int64_t dataByteLength_ = 0;

    DsdStreamInfo info_{};
    DsdOutputMode outputMode_ = DSD_MODE_PCM_DECIMATION;
    int32_t targetPcmRateHz_ = 176400;
    int32_t outputSampleRateHz_ = 176400;
    int32_t outputAndroidEncoding_ = 22; // kAndroidPcm32Bit
    bool dopOddMarker_ = false;

    int64_t currentByteCursor_ = 0; // chronological DSD byte index per channel [0..totalDsdBytesPerChannel]
    std::vector<uint8_t> diskScratch_;
    std::vector<uint8_t> channelFifo_[kMaxChannels];
    size_t fifoReadOffset_ = 0;

    // LUT FIR + Stage-2 brickwall anti-aliasing LPF + rational resampler state
    static constexpr size_t kMaxPostLpfTaps = 191;
    int32_t decimByteStep_ = 2;
    int32_t decimLutByteCount_ = 16;
    int32_t decimIntermediateRateHz_ = 176400;
    std::array<std::array<float, 256>, kMaxDecimHistoryBytes> decimLut_{};
    std::array<std::array<uint8_t, kMaxDecimHistoryBytes>, kMaxChannels> decimHistory_{};
    int32_t postLpfTapCount_ = 0;
    double postLpfCutoffHz_ = 21600.0;
    std::array<float, kMaxPostLpfTaps> postLpfCoeffs_{};
    std::array<std::array<float, kMaxPostLpfTaps>, kMaxChannels> postLpfDelay_{};
    size_t postLpfCursor_[kMaxChannels]{};
    std::vector<float> resampPrevBuf_[kMaxChannels];
    std::array<float, 4> resampRing_[kMaxChannels]{};
    double resampPhase_ = 0.0;
    bool resampPrimed_ = false;
    std::atomic<int32_t> noiseShapingMode_{0};
    double dsdShaperErr_[kMaxChannels][3]{};
    uint64_t dsdDitherRngState_ = 0x5A17D28F93B4E107ULL;
};

} // namespace cinencci

#endif // CINENCCI_DSD_DECODER_H
