#include "CinencciDsdDecoder.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <sys/stat.h>
#include <unistd.h>

namespace cinencci {

namespace {

constexpr int32_t kAndroidPcm32Bit = 22;
constexpr int32_t kAndroidPcm24BitPacked = 21;
constexpr int32_t kAndroidEncodingDsd = 31;
constexpr uint8_t kDsdSilenceByte = 0x69; // 50% bit-duty alternating 01101001 = zero DC offset DSD silence

uint16_t readLe16(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

uint32_t readLe32(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

uint64_t readLe64(const uint8_t* p) {
    return static_cast<uint64_t>(readLe32(p)) |
           (static_cast<uint64_t>(readLe32(p + 4)) << 32);
}

uint16_t readBe16(const uint8_t* p) {
    return (static_cast<uint16_t>(p[0]) << 8) | static_cast<uint16_t>(p[1]);
}

uint32_t readBe32(const uint8_t* p) {
    return (static_cast<uint32_t>(p[0]) << 24) |
           (static_cast<uint32_t>(p[1]) << 16) |
           (static_cast<uint32_t>(p[2]) << 8) |
           static_cast<uint32_t>(p[3]);
}

uint64_t readBe64(const uint8_t* p) {
    return (static_cast<uint64_t>(readBe32(p)) << 32) |
           static_cast<uint64_t>(readBe32(p + 4));
}

inline int64_t mulDiv64(int64_t a, int64_t b, int64_t c) {
    if (a <= 0 || b <= 0 || c <= 0) return 0;
    const int64_t q = a / c;
    const int64_t r = a % c;
    return q * b + (r * b) / c;
}

constexpr uint8_t reverseBitsByte(uint8_t x) {
    uint8_t r = 0;
    for (int i = 0; i < 8; ++i) {
        r = static_cast<uint8_t>((r << 1) | ((x >> i) & 1U));
    }
    return r;
}

constexpr std::array<uint8_t, 256> buildBitReverseTable() {
    std::array<uint8_t, 256> tbl{};
    for (size_t i = 0; i < 256; ++i) {
        tbl[i] = reverseBitsByte(static_cast<uint8_t>(i));
    }
    return tbl;
}

constexpr std::array<uint8_t, 256> kBitReverseTable = buildBitReverseTable();

inline float softLimitDsdSample(float x) {
    // DSD has +6 dB nominal headroom (2.0x gain); gentle cubic soft knee prevents digital overs above 0.90 FS
    const float absX = std::fabs(x);
    if (absX <= 0.90f) {
        return x;
    }
    const float sign = (x >= 0.0f) ? 1.0f : -1.0f;
    const float excess = (absX - 0.90f) / 0.35f;
    const float shaped = 0.90f + 0.099f * (excess / (1.0f + excess));
    return sign * std::min(0.9999f, shaped);
}

inline float hermite4(float ym1, float y0, float y1, float y2, double frac) {
    const float t = static_cast<float>(frac);
    const float c0 = y0;
    const float c1 = 0.5f * (y1 - ym1);
    const float c2 = ym1 - 2.5f * y0 + 2.0f * y1 - 0.5f * y2;
    const float c3 = 0.5f * (y2 - ym1) + 1.5f * (y0 - y1);
    return ((c3 * t + c2) * t + c1) * t + c0;
}

} // namespace

CinencciDsdDecoder::~CinencciDsdDecoder() {
    close();
}

void CinencciDsdDecoder::close() {
    if (ownedFd_ >= 0) {
        ::close(ownedFd_);
        ownedFd_ = -1;
    }
    streamBaseOffset_ = 0;
    streamEndOffset_ = 0;
    dataStartOffset_ = 0;
    dataByteLength_ = 0;
    info_ = DsdStreamInfo{};
    currentByteCursor_ = 0;
    dopOddMarker_ = false;
    diskScratch_.clear();
    for (auto& ch : channelFifo_) {
        ch.clear();
    }
    fifoReadOffset_ = 0;
    resampPhase_ = 0.0;
    resampPrimed_ = false;
    resetPostAntiAliasFir();
}

bool CinencciDsdDecoder::readExactAt(int64_t absOffset, void* dst, size_t len) const {
    if (ownedFd_ < 0 || absOffset < streamBaseOffset_ || absOffset + static_cast<int64_t>(len) > streamEndOffset_) {
        return false;
    }
    uint8_t* out = static_cast<uint8_t*>(dst);
    size_t done = 0;
    while (done < len) {
        const ssize_t n = ::pread(ownedFd_, out + done, len - done, static_cast<off_t>(absOffset + static_cast<int64_t>(done)));
        if (n <= 0) return false;
        done += static_cast<size_t>(n);
    }
    return true;
}

bool CinencciDsdDecoder::openFd(int fd, int64_t offsetBytes, int64_t lengthBytes) {
    close();
    if (fd < 0) return false;

    const int dupFd = ::dup(fd);
    if (dupFd < 0) return false;

    struct stat st{};
    if (::fstat(dupFd, &st) != 0) {
        ::close(dupFd);
        return false;
    }
    const int64_t fileSize = static_cast<int64_t>(st.st_size);
    const int64_t safeBase = std::max<int64_t>(0, offsetBytes);
    int64_t safeEnd = fileSize;
    if (lengthBytes > 0) {
        safeEnd = std::min<int64_t>(fileSize, safeBase + lengthBytes);
    }
    if (safeEnd <= safeBase + 64) {
        ::close(dupFd);
        return false;
    }

    ownedFd_ = dupFd;
    streamBaseOffset_ = safeBase;
    streamEndOffset_ = safeEnd;

    uint8_t magic[16]{};
    if (!readExactAt(streamBaseOffset_, magic, 16)) {
        close();
        return false;
    }

    bool parsed = false;
    if (std::memcmp(magic, "DSD ", 4) == 0) {
        parsed = parseDsfHeader();
    } else if (std::memcmp(magic, "FRM8", 4) == 0 && std::memcmp(magic + 12, "DSD ", 4) == 0) {
        parsed = parseDffHeader();
    }

    if (!parsed) {
        close();
        return false;
    }

    // Default to calibrated DSD-to-PCM until Kotlin playback planner picks Native DSD / DoP / PCM
    int32_t dummyRate = 0;
    int32_t dummyEnc = 0;
    configureOutput(DSD_MODE_PCM_DECIMATION, 176400, false, &dummyRate, &dummyEnc);
    return true;
}

bool CinencciDsdDecoder::parseDsfHeader() {
    uint8_t hdr[28]{};
    if (!readExactAt(streamBaseOffset_, hdr, 28)) return false;
    if (std::memcmp(hdr, "DSD ", 4) != 0) return false;

    const uint64_t dsdChunkSize = readLe64(hdr + 4);
    if (dsdChunkSize < 28) return false;

    const int64_t fmtOffset = streamBaseOffset_ + static_cast<int64_t>(dsdChunkSize);
    uint8_t fmt[52]{};
    if (!readExactAt(fmtOffset, fmt, 52)) return false;
    if (std::memcmp(fmt, "fmt ", 4) != 0) return false;

    const uint64_t fmtChunkSize = readLe64(fmt + 4);
    const uint32_t formatVersion = readLe32(fmt + 12);
    const uint32_t formatId = readLe32(fmt + 16);
    const uint32_t channelCount = readLe32(fmt + 24);
    const uint32_t samplingFreq = readLe32(fmt + 28);
    const uint32_t bitsPerSample = readLe32(fmt + 32);
    const uint64_t sampleCount = readLe64(fmt + 36);
    const uint32_t blockBytes = readLe32(fmt + 44);

    if (fmtChunkSize < 52 || formatVersion != 1 || formatId != 0 ||
        channelCount == 0 || channelCount > kMaxChannels ||
        samplingFreq < 705600 || (bitsPerSample != 1 && bitsPerSample != 8) ||
        blockBytes == 0 || blockBytes > 65536) {
        return false;
    }

    const int64_t dataOffset = fmtOffset + static_cast<int64_t>(fmtChunkSize);
    uint8_t dataHdr[12]{};
    if (!readExactAt(dataOffset, dataHdr, 12)) return false;
    if (std::memcmp(dataHdr, "data", 4) != 0) return false;

    const uint64_t dataChunkSize = readLe64(dataHdr + 4);
    if (dataChunkSize <= 12) return false;

    const int64_t payloadOffset = dataOffset + 12;
    const int64_t availPayload = std::min<int64_t>(
        static_cast<int64_t>(dataChunkSize - 12),
        std::max<int64_t>(0, streamEndOffset_ - payloadOffset)
    );
    if (availPayload <= 0) return false;

    const int64_t maxFullBlocks = availPayload / (static_cast<int64_t>(blockBytes) * static_cast<int64_t>(channelCount));
    const int64_t maxBytesPerChFromPayload = maxFullBlocks * static_cast<int64_t>(blockBytes);
    const int64_t bytesFromSampleCount = static_cast<int64_t>(sampleCount / 8ULL);
    const int64_t validBytesPerCh = (bytesFromSampleCount > 0)
        ? std::min(bytesFromSampleCount, std::max<int64_t>(maxBytesPerChFromPayload, availPayload / static_cast<int64_t>(channelCount)))
        : maxBytesPerChFromPayload;
    if (validBytesPerCh <= 0) return false;

    dataStartOffset_ = payloadOffset;
    dataByteLength_ = availPayload;

    info_.isDffContainer = false;
    info_.dsdSampleRateHz = static_cast<int32_t>(samplingFreq);
    info_.dsdMultiplier = std::max(1, info_.dsdSampleRateHz / 44100);
    info_.channelCount = static_cast<int32_t>(channelCount);
    info_.sourceLsbFirst = (bitsPerSample == 1);
    info_.dsfBlockBytesPerChannel = blockBytes;
    info_.totalDsdBytesPerChannel = validBytesPerCh;
    info_.totalDsdSamplesPerChannel = validBytesPerCh * 8LL;
    info_.durationUs = mulDiv64(info_.totalDsdSamplesPerChannel, 1000000LL, info_.dsdSampleRateHz);
    return true;
}

bool CinencciDsdDecoder::parseDffHeader() {
    uint8_t frm8[16]{};
    if (!readExactAt(streamBaseOffset_, frm8, 16)) return false;
    if (std::memcmp(frm8, "FRM8", 4) != 0 || std::memcmp(frm8 + 12, "DSD ", 4) != 0) {
        return false;
    }

    const uint64_t frmSize = readBe64(frm8 + 4);
    const int64_t frmEnd = std::min<int64_t>(
        streamEndOffset_,
        streamBaseOffset_ + 12 + static_cast<int64_t>(frmSize)
    );

    int32_t sampleRate = 0;
    int32_t channels = 2;
    bool isCompressedDst = false;
    int64_t dsdDataOffset = -1;
    int64_t dsdDataBytes = 0;

    int64_t pos = streamBaseOffset_ + 16;
    while (pos + 12 <= frmEnd) {
        uint8_t chHdr[12]{};
        if (!readExactAt(pos, chHdr, 12)) break;
        const uint64_t cSize = readBe64(chHdr + 4);
        const int64_t payloadStart = pos + 12;
        const int64_t payloadEnd = std::min<int64_t>(frmEnd, payloadStart + static_cast<int64_t>(cSize));

        if (std::memcmp(chHdr, "PROP", 4) == 0 && cSize >= 4) {
            uint8_t propType[4]{};
            if (readExactAt(payloadStart, propType, 4) && std::memcmp(propType, "SND ", 4) == 0) {
                int64_t subPos = payloadStart + 4;
                while (subPos + 12 <= payloadEnd) {
                    uint8_t subHdr[12]{};
                    if (!readExactAt(subPos, subHdr, 12)) break;
                    const uint64_t subSize = readBe64(subHdr + 4);
                    const int64_t subData = subPos + 12;
                    if (std::memcmp(subHdr, "FS  ", 4) == 0 && subSize >= 4) {
                        uint8_t fs[4]{};
                        if (readExactAt(subData, fs, 4)) {
                            sampleRate = static_cast<int32_t>(readBe32(fs));
                        }
                    } else if (std::memcmp(subHdr, "CHNL", 4) == 0 && subSize >= 2) {
                        uint8_t ch[2]{};
                        if (readExactAt(subData, ch, 2)) {
                            channels = static_cast<int32_t>(readBe16(ch));
                        }
                    } else if (std::memcmp(subHdr, "CMPR", 4) == 0 && subSize >= 4) {
                        uint8_t cmpr[4]{};
                        if (readExactAt(subData, cmpr, 4)) {
                            if (std::memcmp(cmpr, "DSD ", 4) != 0) {
                                isCompressedDst = true;
                            }
                        }
                    }
                    const int64_t padded = static_cast<int64_t>(subSize + (subSize & 1ULL));
                    subPos = subData + padded;
                }
            }
        } else if (std::memcmp(chHdr, "DSD ", 4) == 0 && cSize > 0) {
            dsdDataOffset = payloadStart;
            dsdDataBytes = std::max<int64_t>(0, payloadEnd - payloadStart);
            break;
        }

        const int64_t padded = static_cast<int64_t>(cSize + (cSize & 1ULL));
        pos = payloadStart + padded;
    }

    if (isCompressedDst || sampleRate < 705600 || channels <= 0 || channels > static_cast<int32_t>(kMaxChannels) ||
        dsdDataOffset < 0 || dsdDataBytes <= 0) {
        return false;
    }

    const int64_t bytesPerCh = dsdDataBytes / channels;
    if (bytesPerCh <= 0) return false;

    dataStartOffset_ = dsdDataOffset;
    dataByteLength_ = bytesPerCh * channels;

    info_.isDffContainer = true;
    info_.dsdSampleRateHz = sampleRate;
    info_.dsdMultiplier = std::max(1, sampleRate / 44100);
    info_.channelCount = channels;
    info_.sourceLsbFirst = false; // DFF is MSB-first
    info_.dsfBlockBytesPerChannel = 0;
    info_.totalDsdBytesPerChannel = bytesPerCh;
    info_.totalDsdSamplesPerChannel = bytesPerCh * 8LL;
    info_.durationUs = mulDiv64(info_.totalDsdSamplesPerChannel, 1000000LL, info_.dsdSampleRateHz);
    return true;
}

void CinencciDsdDecoder::rebuildDecimationLut(int32_t bytesPerStep) {
    decimByteStep_ = std::clamp(bytesPerStep, 1, 16);
    decimLutByteCount_ = std::clamp(decimByteStep_ * 2, 8, static_cast<int32_t>(kMaxDecimHistoryBytes));
    const int32_t totalTaps = decimLutByteCount_ * 8;
    const double cutoff = std::clamp(0.42 / static_cast<double>(decimByteStep_ * 8), 0.002, 0.22);
    const double mid = static_cast<double>(totalTaps - 1) * 0.5;
    constexpr double kPi = 3.14159265358979323846;

    std::vector<double> coeffs(static_cast<size_t>(totalTaps), 0.0);
    double sum = 0.0;
    for (int32_t n = 0; n < totalTaps; ++n) {
        const double x = static_cast<double>(n) - mid;
        const double sinc = (std::fabs(x) < 1e-9)
            ? (2.0 * cutoff)
            : (std::sin(2.0 * kPi * cutoff * x) / (kPi * x));
        const double u = (2.0 * kPi * static_cast<double>(n)) / static_cast<double>(totalTaps - 1);
        // 4-term Blackman-Nuttall window gives >98 dB side-lobe suppression against DSD ultrasonic noise
        const double win = 0.3635819 - 0.4891775 * std::cos(u) + 0.1365995 * std::cos(2.0 * u) - 0.0106411 * std::cos(3.0 * u);
        coeffs[static_cast<size_t>(n)] = sinc * win;
        sum += coeffs[static_cast<size_t>(n)];
    }

    // Apply unity filter normalization * +6.0 dB (2.0x) DSD modulation index gain
    const double scale = (sum > 1e-12) ? (2.0 / sum) : 1.0;
    for (int32_t byteIdx = 0; byteIdx < decimLutByteCount_; ++byteIdx) {
        for (int32_t b = 0; b < 256; ++b) {
            double accum = 0.0;
            for (int32_t bit = 0; bit < 8; ++bit) {
                const bool one = ((b >> (7 - bit)) & 1) != 0;
                const double w = coeffs[static_cast<size_t>(byteIdx * 8 + bit)] * scale;
                accum += one ? w : -w;
            }
            decimLut_[static_cast<size_t>(byteIdx)][static_cast<size_t>(b)] = static_cast<float>(accum);
        }
    }

    for (size_t ch = 0; ch < kMaxChannels; ++ch) {
        decimHistory_[ch].fill(kDsdSilenceByte);
        resampRing_[ch].fill(0.0f);
    }
    resampPhase_ = 0.0;
    resampPrimed_ = false;
    rebuildPostAntiAliasFir();
    resetNoiseShaper();
}

void CinencciDsdDecoder::resetPostAntiAliasFir() {
    for (size_t ch = 0; ch < kMaxChannels; ++ch) {
        postLpfDelay_[ch].fill(0.0f);
        postLpfCursor_[ch] = 0;
    }
}

void CinencciDsdDecoder::rebuildPostAntiAliasFir() {
    const double sr = static_cast<double>(std::max(44100, decimIntermediateRateHz_));
    const double target = static_cast<double>(std::max(44100, targetPcmRateHz_));
    // Brickwall ultrasonic & anti-aliasing cutoff:
    //  - <= 48 kHz outputs: <= min(0.43 * target, 21600 Hz) so 100% of >24 kHz DSD noise is rejected >95 dB before decimation
    //  - > 48 kHz outputs:  <= min(0.43 * target, 45000 Hz) to strip ultrasonic sigma-delta rise while preserving hi-res audio band
    const double maxPassHz = (targetPcmRateHz_ <= 48000) ? 21600.0 : 45000.0;
    postLpfCutoffHz_ = std::clamp(std::min(0.43 * target, maxPassHz), 16000.0, 0.45 * sr);
    const double normCutoff = postLpfCutoffHz_ / sr;

    // Select odd tap count scaled with intermediate rate so transition width remains tight (~4-5 kHz)
    const int32_t taps = (decimIntermediateRateHz_ >= 705600) ? 191 : (decimIntermediateRateHz_ >= 352800 ? 159 : 127);
    postLpfTapCount_ = std::clamp(taps, 63, static_cast<int32_t>(kMaxPostLpfTaps));

    constexpr double kPi = 3.14159265358979323846;
    const double mid = static_cast<double>(postLpfTapCount_ - 1) * 0.5;
    double sum = 0.0;
    std::array<double, kMaxPostLpfTaps> raw{};
    for (int32_t n = 0; n < postLpfTapCount_; ++n) {
        const double x = static_cast<double>(n) - mid;
        const double sinc = (std::fabs(x) < 1e-9)
            ? (2.0 * normCutoff)
            : (std::sin(2.0 * kPi * normCutoff * x) / (kPi * x));
        const double u = (2.0 * kPi * static_cast<double>(n)) / static_cast<double>(postLpfTapCount_ - 1);
        const double win = 0.3635819 - 0.4891775 * std::cos(u) + 0.1365995 * std::cos(2.0 * u) - 0.0106411 * std::cos(3.0 * u);
        raw[static_cast<size_t>(n)] = sinc * win;
        sum += raw[static_cast<size_t>(n)];
    }
    const double invSum = (sum > 1e-12) ? (1.0 / sum) : 1.0;
    postLpfCoeffs_.fill(0.0f);
    for (int32_t n = 0; n < postLpfTapCount_; ++n) {
        postLpfCoeffs_[static_cast<size_t>(n)] = static_cast<float>(raw[static_cast<size_t>(n)] * invSum);
    }
    resetPostAntiAliasFir();
}

float CinencciDsdDecoder::applyPostAntiAliasFir(int32_t channel, float sample) {
    const size_t chIdx = static_cast<size_t>(channel);
    const int32_t nTaps = postLpfTapCount_;
    if (nTaps <= 0) return sample;

    auto& ring = postLpfDelay_[chIdx];
    size_t writePos = postLpfCursor_[chIdx];
    ring[writePos] = sample;

    const size_t cap = static_cast<size_t>(nTaps);
    double accum = 0.0;
    size_t idx = writePos;
    for (int32_t k = 0; k < nTaps; ++k) {
        accum += static_cast<double>(ring[idx]) * static_cast<double>(postLpfCoeffs_[static_cast<size_t>(k)]);
        idx = (idx == 0) ? (cap - 1U) : (idx - 1U);
    }
    postLpfCursor_[chIdx] = (writePos + 1U >= cap) ? 0U : (writePos + 1U);
    return static_cast<float>(accum);
}

void CinencciDsdDecoder::resetNoiseShaper() {
    for (size_t ch = 0; ch < kMaxChannels; ++ch) {
        dsdShaperErr_[ch][0] = 0.0;
        dsdShaperErr_[ch][1] = 0.0;
        dsdShaperErr_[ch][2] = 0.0;
    }
}

void CinencciDsdDecoder::setNoiseShapingMode(int32_t mode) {
    const int32_t clamped = std::clamp(mode, 0, 2);
    const int32_t prev = noiseShapingMode_.exchange(clamped, std::memory_order_acq_rel);
    if (prev != clamped) {
        resetNoiseShaper();
    }
}

double CinencciDsdDecoder::nextTpdfDither() {
    auto nextUniform = [&]() -> double {
        uint64_t x = dsdDitherRngState_;
        x ^= x << 13;
        x ^= x >> 7;
        x ^= x << 17;
        dsdDitherRngState_ = x;
        // Convert top 53 bits to [-0.5, +0.5]
        return (static_cast<double>(x >> 11) * (1.0 / 9007199254740992.0)) - 0.5;
    };
    return nextUniform() + nextUniform();
}

void CinencciDsdDecoder::configureOutput(
    DsdOutputMode mode,
    int32_t targetPcmSampleRateHz,
    bool initialDopOddMarker,
    int32_t* outSampleRateHz,
    int32_t* outAndroidEncoding
) {
    outputMode_ = mode;
    dopOddMarker_ = initialDopOddMarker;

    if (mode == DSD_MODE_NATIVE_U32) {
        outputSampleRateHz_ = std::max(44100, info_.dsdSampleRateHz / 32);
        outputAndroidEncoding_ = kAndroidEncodingDsd;
    } else if (mode == DSD_MODE_DOP_24) {
        outputSampleRateHz_ = std::max(44100, info_.dsdSampleRateHz / 16);
        outputAndroidEncoding_ = kAndroidPcm24BitPacked;
    } else if (mode == DSD_MODE_DOP_32) {
        outputSampleRateHz_ = std::max(44100, info_.dsdSampleRateHz / 16);
        outputAndroidEncoding_ = kAndroidPcm32Bit;
    } else {
        targetPcmRateHz_ = std::clamp(targetPcmSampleRateHz, 44100, 768000);
        // Byte rate is dsdSampleRateHz / 8 (e.g., 352800 for DSD64, 705600 for DSD128).
        const int32_t byteRate = std::max(88200, info_.dsdSampleRateHz / 8);
        // Keep intermediate rate >= 176.4 kHz (or higher when targeting >= 352.8k/705.6k) so
        // Stage-1 LUT FIR strips >70 kHz cleanly and Stage-2 brickwall FIR suppresses all >21.6/45 kHz
        // ultrasonic DSD sigma-delta energy before fractional Hermite resampling/decimation.
        int32_t desiredInterm = 176400;
        if (targetPcmRateHz_ >= 705600) {
            desiredInterm = 705600;
        } else if (targetPcmRateHz_ >= 352800) {
            desiredInterm = 352800;
        } else if (targetPcmRateHz_ >= 176400 && byteRate >= 705600) {
            desiredInterm = 352800;
        }
        int32_t step = std::clamp(byteRate / desiredInterm, 1, 16);
        if (step < 2 && byteRate > desiredInterm && desiredInterm <= 352800) {
            step = 2;
        }
        decimIntermediateRateHz_ = std::max(44100, byteRate / step);
        rebuildDecimationLut(step);
        outputSampleRateHz_ = targetPcmRateHz_;
        outputAndroidEncoding_ = kAndroidPcm32Bit;
    }

    if (outSampleRateHz) *outSampleRateHz = outputSampleRateHz_;
    if (outAndroidEncoding) *outAndroidEncoding = outputAndroidEncoding_;
}

bool CinencciDsdDecoder::seekUs(int64_t targetUs) {
    if (!isOpen()) return false;
    const int64_t clampedUs = std::max<int64_t>(0, targetUs);
    int64_t targetByte = mulDiv64(clampedUs, info_.dsdSampleRateHz, 1000000LL * 8LL);
    // Align to 4-byte boundary so Native U32 and DoP 2-byte frames stay cleanly aligned
    targetByte &= ~3LL;
    targetByte = std::clamp<int64_t>(targetByte, 0, info_.totalDsdBytesPerChannel);

    currentByteCursor_ = targetByte;
    for (int32_t ch = 0; ch < info_.channelCount; ++ch) {
        channelFifo_[ch].clear();
        decimHistory_[ch].fill(kDsdSilenceByte);
        resampRing_[ch].fill(0.0f);
    }
    fifoReadOffset_ = 0;
    resampPhase_ = 0.0;
    resampPrimed_ = false;
    resetPostAntiAliasFir();
    resetNoiseShaper();
    return true;
}

bool CinencciDsdDecoder::refillNormalizedChannelBytes(size_t minBytesNeeded) {
    const int32_t chCount = info_.channelCount;
    const size_t avail = (fifoReadOffset_ < channelFifo_[0].size())
        ? (channelFifo_[0].size() - fifoReadOffset_)
        : 0;
    if (avail >= minBytesNeeded) return true;

    // Compact FIFO first
    if (fifoReadOffset_ > 0) {
        for (int32_t ch = 0; ch < chCount; ++ch) {
            auto& fifo = channelFifo_[ch];
            if (fifoReadOffset_ < fifo.size()) {
                const size_t rem = fifo.size() - fifoReadOffset_;
                std::memmove(fifo.data(), fifo.data() + fifoReadOffset_, rem);
                fifo.resize(rem);
            } else {
                fifo.clear();
            }
        }
        fifoReadOffset_ = 0;
    }

    const int64_t loadedBytePos = currentByteCursor_ + static_cast<int64_t>(channelFifo_[0].size());
    const int64_t remainingFileBytes = std::max<int64_t>(0, info_.totalDsdBytesPerChannel - loadedBytePos);
    if (remainingFileBytes <= 0) {
        return !channelFifo_[0].empty();
    }

    if (info_.isDffContainer) {
        const size_t chunkPerCh = static_cast<size_t>(std::min<int64_t>(remainingFileBytes, 8192LL));
        const size_t rawSize = chunkPerCh * static_cast<size_t>(chCount);
        diskScratch_.resize(rawSize);
        const int64_t absOff = dataStartOffset_ + loadedBytePos * static_cast<int64_t>(chCount);
        if (!readExactAt(absOff, diskScratch_.data(), rawSize)) {
            return !channelFifo_[0].empty();
        }
        for (int32_t ch = 0; ch < chCount; ++ch) {
            auto& fifo = channelFifo_[ch];
            const size_t base = fifo.size();
            fifo.resize(base + chunkPerCh);
            for (size_t i = 0; i < chunkPerCh; ++i) {
                fifo[base + i] = diskScratch_[i * static_cast<size_t>(chCount) + static_cast<size_t>(ch)];
            }
        }
    } else {
        const int64_t blkSz = static_cast<int64_t>(info_.dsfBlockBytesPerChannel);
        const int64_t blockIdx = loadedBytePos / blkSz;
        const int64_t inBlockOff = loadedBytePos % blkSz;
        const int64_t availInBlock = std::min<int64_t>(blkSz - inBlockOff, remainingFileBytes);
        if (availInBlock <= 0) return !channelFifo_[0].empty();

        const int64_t fullBlockRead = blkSz * static_cast<int64_t>(chCount);
        diskScratch_.resize(static_cast<size_t>(fullBlockRead));
        const int64_t blockStartAbs = dataStartOffset_ + blockIdx * fullBlockRead;
        if (!readExactAt(blockStartAbs, diskScratch_.data(), static_cast<size_t>(fullBlockRead))) {
            return !channelFifo_[0].empty();
        }
        const size_t copyCount = static_cast<size_t>(availInBlock);
        const size_t startOff = static_cast<size_t>(inBlockOff);
        for (int32_t ch = 0; ch < chCount; ++ch) {
            auto& fifo = channelFifo_[ch];
            const size_t base = fifo.size();
            fifo.resize(base + copyCount);
            const uint8_t* srcCh = diskScratch_.data() + (static_cast<size_t>(ch) * static_cast<size_t>(blkSz)) + startOff;
            if (info_.sourceLsbFirst) {
                for (size_t i = 0; i < copyCount; ++i) {
                    fifo[base + i] = kBitReverseTable[srcCh[i]];
                }
            } else {
                std::memcpy(fifo.data() + base, srcCh, copyCount);
            }
        }
    }

    return channelFifo_[0].size() > fifoReadOffset_;
}

int32_t CinencciDsdDecoder::emitNativeU32(uint8_t* outBuffer, size_t maxBytes, int64_t* outPtsUs, bool* outEos) {
    const int32_t chCount = info_.channelCount;
    const size_t frameStride = static_cast<size_t>(chCount) * 4U;
    const size_t maxFrames = maxBytes / frameStride;
    if (maxFrames == 0) return 0;

    refillNormalizedChannelBytes(maxFrames * 4U);
    const size_t availBytes = (fifoReadOffset_ < channelFifo_[0].size())
        ? (channelFifo_[0].size() - fifoReadOffset_)
        : 0;
    if (availBytes == 0) {
        if (outEos) *outEos = true;
        return 0;
    }

    if (outPtsUs) {
        *outPtsUs = mulDiv64(currentByteCursor_, 8LL * 1000000LL, info_.dsdSampleRateHz);
    }

    const size_t possibleFrames = (availBytes + 3U) / 4U;
    const size_t framesToEmit = std::min(maxFrames, possibleFrames);
    size_t consumedBytes = 0;
    uint8_t* dst = outBuffer;

    for (size_t f = 0; f < framesToEmit; ++f) {
        const size_t idx0 = fifoReadOffset_ + f * 4U;
        for (int32_t ch = 0; ch < chCount; ++ch) {
            const auto& fifo = channelFifo_[ch];
            const uint8_t b0 = (idx0 + 0 < fifo.size()) ? fifo[idx0 + 0] : kDsdSilenceByte;
            const uint8_t b1 = (idx0 + 1 < fifo.size()) ? fifo[idx0 + 1] : kDsdSilenceByte;
            const uint8_t b2 = (idx0 + 2 < fifo.size()) ? fifo[idx0 + 2] : kDsdSilenceByte;
            const uint8_t b3 = (idx0 + 3 < fifo.size()) ? fifo[idx0 + 3] : kDsdSilenceByte;
            dst[0] = b0;
            dst[1] = b1;
            dst[2] = b2;
            dst[3] = b3;
            dst += 4;
        }
        consumedBytes = std::min(availBytes, (f + 1U) * 4U);
    }

    fifoReadOffset_ += consumedBytes;
    currentByteCursor_ += static_cast<int64_t>(consumedBytes);
    if (outEos && currentByteCursor_ >= info_.totalDsdBytesPerChannel && fifoReadOffset_ >= channelFifo_[0].size()) {
        *outEos = true;
    }
    return static_cast<int32_t>(framesToEmit * frameStride);
}

int32_t CinencciDsdDecoder::emitDop(uint8_t* outBuffer, size_t maxBytes, bool pack32Bit, int64_t* outPtsUs, bool* outEos) {
    const int32_t chCount = info_.channelCount;
    const size_t sampleBytes = pack32Bit ? 4U : 3U;
    const size_t frameStride = static_cast<size_t>(chCount) * sampleBytes;
    const size_t maxFrames = maxBytes / frameStride;
    if (maxFrames == 0) return 0;

    refillNormalizedChannelBytes(maxFrames * 2U);
    const size_t availBytes = (fifoReadOffset_ < channelFifo_[0].size())
        ? (channelFifo_[0].size() - fifoReadOffset_)
        : 0;
    if (availBytes == 0) {
        if (outEos) *outEos = true;
        return 0;
    }

    if (outPtsUs) {
        *outPtsUs = mulDiv64(currentByteCursor_, 8LL * 1000000LL, info_.dsdSampleRateHz);
    }

    const size_t possibleFrames = (availBytes + 1U) / 2U;
    const size_t framesToEmit = std::min(maxFrames, possibleFrames);
    size_t consumedBytes = 0;
    uint8_t* dst = outBuffer;

    for (size_t f = 0; f < framesToEmit; ++f) {
        const uint8_t marker = dopOddMarker_ ? 0xFAU : 0x05U;
        dopOddMarker_ = !dopOddMarker_;
        const size_t idx0 = fifoReadOffset_ + f * 2U;
        for (int32_t ch = 0; ch < chCount; ++ch) {
            const auto& fifo = channelFifo_[ch];
            const uint8_t b0 = (idx0 < fifo.size()) ? fifo[idx0] : kDsdSilenceByte;
            const uint8_t b1 = (idx0 + 1U < fifo.size()) ? fifo[idx0 + 1U] : kDsdSilenceByte;
            if (pack32Bit) {
                dst[0] = 0x00U;
                dst[1] = b1;
                dst[2] = b0;
                dst[3] = marker;
                dst += 4;
            } else {
                dst[0] = b1;
                dst[1] = b0;
                dst[2] = marker;
                dst += 3;
            }
        }
        consumedBytes = std::min(availBytes, (f + 1U) * 2U);
    }

    fifoReadOffset_ += consumedBytes;
    currentByteCursor_ += static_cast<int64_t>(consumedBytes);
    if (outEos && currentByteCursor_ >= info_.totalDsdBytesPerChannel && fifoReadOffset_ >= channelFifo_[0].size()) {
        *outEos = true;
    }
    return static_cast<int32_t>(framesToEmit * frameStride);
}

float CinencciDsdDecoder::decimateStepAt(int32_t channel, size_t byteLen) const {
    const auto& hist = decimHistory_[static_cast<size_t>(channel)];
    float sum = 0.0f;
    for (int32_t k = 0; k < decimLutByteCount_; ++k) {
        const size_t histIdx = byteLen - static_cast<size_t>(decimLutByteCount_) + static_cast<size_t>(k);
        sum += decimLut_[static_cast<size_t>(k)][hist[histIdx]];
    }
    return softLimitDsdSample(sum);
}

int32_t CinencciDsdDecoder::emitPcmDecimated(uint8_t* outBuffer, size_t maxBytes, int64_t* outPtsUs, bool* outEos) {
    const int32_t chCount = info_.channelCount;
    const size_t frameStride = static_cast<size_t>(chCount) * 4U; // 32-bit LE PCM
    const size_t maxOutFrames = maxBytes / frameStride;
    if (maxOutFrames == 0) return 0;

    if (outPtsUs) {
        *outPtsUs = mulDiv64(currentByteCursor_, 8LL * 1000000LL, info_.dsdSampleRateHz);
    }

    const size_t histLen = static_cast<size_t>(decimLutByteCount_);
    const size_t step = static_cast<size_t>(decimByteStep_);
    const double phaseStep = static_cast<double>(decimIntermediateRateHz_) / static_cast<double>(std::max(1, targetPcmRateHz_));
    const bool directRatio = (decimIntermediateRateHz_ == targetPcmRateHz_);

    auto pushNextDecimatedSample = [&](float* outCh) -> bool {
        if (!refillNormalizedChannelBytes(step)) {
            return false;
        }
        const size_t avail = (fifoReadOffset_ < channelFifo_[0].size())
            ? (channelFifo_[0].size() - fifoReadOffset_)
            : 0;
        if (avail == 0) return false;
        const size_t consume = std::min(step, avail);
        for (int32_t ch = 0; ch < chCount; ++ch) {
            auto& hist = decimHistory_[static_cast<size_t>(ch)];
            const size_t keep = histLen - consume;
            if (keep > 0) {
                std::memmove(hist.data(), hist.data() + consume, keep);
            }
            std::memcpy(hist.data() + keep, channelFifo_[ch].data() + fifoReadOffset_, consume);
            if (consume < step) {
                std::memset(hist.data() + keep + consume, kDsdSilenceByte, step - consume);
            }
            outCh[ch] = softLimitDsdSample(applyPostAntiAliasFir(ch, decimateStepAt(ch, histLen)));
        }
        fifoReadOffset_ += consume;
        currentByteCursor_ += static_cast<int64_t>(consume);
        return true;
    };

    size_t writtenFrames = 0;
    uint8_t* dst = outBuffer;
    float tmpCh[kMaxChannels]{};
    const int32_t nsMode = noiseShapingMode_.load(std::memory_order_acquire);
    double c1 = 0.0;
    double c2 = 0.0;
    double c3 = 0.0;
    if (nsMode == 1) {
        // Moderate: conservative 2nd-order FIR error feedback, damped at >= 176.4 kHz
        if (targetPcmRateHz_ >= 176400) {
            c1 = -1.0;
            c2 = 0.25;
        } else {
            c1 = -1.5;
            c2 = 0.5625;
        }
    } else if (nsMode == 2) {
        // Psychoacoustic: 3rd-order at <= 48 kHz, ultrasonic-bounded at >= 88.2 kHz
        if (targetPcmRateHz_ >= 176400) {
            c1 = -0.90;
            c2 = 0.20;
            c3 = 0.0;
        } else if (targetPcmRateHz_ >= 88200) {
            c1 = -1.30;
            c2 = 0.42;
            c3 = 0.0;
        } else {
            c1 = -1.85;
            c2 = 1.15;
            c3 = -0.26;
        }
    }

    auto quantizeDsdSample32Le = [&](double sampleNorm, int32_t ch, uint8_t* outPtr) {
        int32_t s32;
        if (nsMode <= 0) {
            s32 = static_cast<int32_t>(
                std::clamp(sampleNorm * 2147483647.0, -2147483648.0, 2147483647.0)
            );
        } else {
            const double scaled24 = std::clamp(sampleNorm, -1.0, 1.0) * 8388607.0;
            auto& e = dsdShaperErr_[static_cast<size_t>(ch)];
            const double shaped = scaled24 - (c1 * e[0] + c2 * e[1] + c3 * e[2]);
            const double dithered = shaped + nextTpdfDither();
            const int32_t q24 = static_cast<int32_t>(
                std::clamp(std::llround(dithered), -8388608LL, 8388607LL)
            );
            const double err = std::clamp(static_cast<double>(q24) - shaped, -3.0, 3.0);
            e[2] = e[1];
            e[1] = e[0];
            e[0] = err;
            s32 = static_cast<int32_t>(static_cast<uint32_t>(q24) << 8);
        }
        outPtr[0] = static_cast<uint8_t>(s32 & 0xFF);
        outPtr[1] = static_cast<uint8_t>((s32 >> 8) & 0xFF);
        outPtr[2] = static_cast<uint8_t>((s32 >> 16) & 0xFF);
        outPtr[3] = static_cast<uint8_t>((s32 >> 24) & 0xFF);
    };

    if (directRatio) {
        while (writtenFrames < maxOutFrames) {
            if (!pushNextDecimatedSample(tmpCh)) break;
            for (int32_t ch = 0; ch < chCount; ++ch) {
                quantizeDsdSample32Le(static_cast<double>(tmpCh[ch]), ch, dst);
                dst += 4;
            }
            writtenFrames++;
        }
    } else {
        if (!resampPrimed_) {
            for (int k = 0; k < 4; ++k) {
                if (!pushNextDecimatedSample(tmpCh)) {
                    for (int32_t ch = 0; ch < chCount; ++ch) tmpCh[ch] = 0.0f;
                }
                for (int32_t ch = 0; ch < chCount; ++ch) {
                    resampRing_[static_cast<size_t>(ch)][static_cast<size_t>(k)] = tmpCh[ch];
                }
            }
            resampPhase_ = 0.0;
            resampPrimed_ = true;
        }

        while (writtenFrames < maxOutFrames) {
            bool eosHit = false;
            while (resampPhase_ >= 1.0) {
                if (!pushNextDecimatedSample(tmpCh)) {
                    eosHit = true;
                    break;
                }
                for (int32_t ch = 0; ch < chCount; ++ch) {
                    auto& r = resampRing_[static_cast<size_t>(ch)];
                    r[0] = r[1];
                    r[1] = r[2];
                    r[2] = r[3];
                    r[3] = tmpCh[ch];
                }
                resampPhase_ -= 1.0;
            }
            if (eosHit) break;

            for (int32_t ch = 0; ch < chCount; ++ch) {
                const auto& r = resampRing_[static_cast<size_t>(ch)];
                const float sample = softLimitDsdSample(hermite4(r[0], r[1], r[2], r[3], resampPhase_));
                quantizeDsdSample32Le(static_cast<double>(sample), ch, dst);
                dst += 4;
            }
            resampPhase_ += phaseStep;
            writtenFrames++;
        }
    }

    if (outEos && currentByteCursor_ >= info_.totalDsdBytesPerChannel && fifoReadOffset_ >= channelFifo_[0].size()) {
        *outEos = true;
    }
    return static_cast<int32_t>(writtenFrames * frameStride);
}

int32_t CinencciDsdDecoder::readFrames(uint8_t* outBuffer, size_t maxBytes, int64_t* outPtsUs, bool* outEos) {
    if (!isOpen() || outBuffer == nullptr || maxBytes == 0) {
        if (outEos) *outEos = true;
        return -1;
    }
    if (outEos) *outEos = false;

    if (currentByteCursor_ >= info_.totalDsdBytesPerChannel && fifoReadOffset_ >= channelFifo_[0].size()) {
        if (outPtsUs) *outPtsUs = info_.durationUs;
        if (outEos) *outEos = true;
        return 0;
    }

    switch (outputMode_) {
        case DSD_MODE_NATIVE_U32:
            return emitNativeU32(outBuffer, maxBytes, outPtsUs, outEos);
        case DSD_MODE_DOP_24:
            return emitDop(outBuffer, maxBytes, false, outPtsUs, outEos);
        case DSD_MODE_DOP_32:
            return emitDop(outBuffer, maxBytes, true, outPtsUs, outEos);
        case DSD_MODE_PCM_DECIMATION:
        default:
            return emitPcmDecimated(outBuffer, maxBytes, outPtsUs, outEos);
    }
}

} // namespace cinencci
