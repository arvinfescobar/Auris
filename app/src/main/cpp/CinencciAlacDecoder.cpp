#include "CinencciAlacDecoder.h"

#include <algorithm>
#include <cstring>
#include <sys/stat.h>
#include <unistd.h>

namespace cinencci {

namespace {

constexpr uint32_t kMaxAlacPacketBytes = 8u * 1024u * 1024u;
constexpr uint32_t kMaxAlacFrameLength = 65536u;
constexpr uint32_t kMaxAlacSamples = 4000000u;

inline uint16_t readBe16(const uint8_t* p) {
    return static_cast<uint16_t>((static_cast<uint16_t>(p[0]) << 8) | static_cast<uint16_t>(p[1]));
}

inline uint32_t readBe32(const uint8_t* p) {
    return (static_cast<uint32_t>(p[0]) << 24) |
           (static_cast<uint32_t>(p[1]) << 16) |
           (static_cast<uint32_t>(p[2]) << 8) |
           static_cast<uint32_t>(p[3]);
}

inline uint64_t readBe64(const uint8_t* p) {
    return (static_cast<uint64_t>(readBe32(p)) << 32) | static_cast<uint64_t>(readBe32(p + 4));
}

inline bool isFourCc(const uint8_t* p, const char* cc) {
    return p[0] == static_cast<uint8_t>(cc[0]) &&
           p[1] == static_cast<uint8_t>(cc[1]) &&
           p[2] == static_cast<uint8_t>(cc[2]) &&
           p[3] == static_cast<uint8_t>(cc[3]);
}

inline int32_t signExtendBits(int32_t value, int32_t bits) {
    if (bits <= 0) return 0;
    if (bits >= 32) return value;
    const uint32_t mask = (1u << bits) - 1u;
    const uint32_t u = static_cast<uint32_t>(value) & mask;
    const uint32_t signBit = 1u << (bits - 1);
    return static_cast<int32_t>((u ^ signBit) - signBit);
}

inline void writeLe16(uint8_t* dst, int32_t v) {
    const uint16_t u = static_cast<uint16_t>(static_cast<int16_t>(v));
    dst[0] = static_cast<uint8_t>(u & 0xFFu);
    dst[1] = static_cast<uint8_t>((u >> 8) & 0xFFu);
}

inline void writeLe24(uint8_t* dst, int32_t v) {
    const uint32_t u = static_cast<uint32_t>(v);
    dst[0] = static_cast<uint8_t>(u & 0xFFu);
    dst[1] = static_cast<uint8_t>((u >> 8) & 0xFFu);
    dst[2] = static_cast<uint8_t>((u >> 16) & 0xFFu);
}

inline void writeLe32(uint8_t* dst, int32_t v) {
    const uint32_t u = static_cast<uint32_t>(v);
    dst[0] = static_cast<uint8_t>(u & 0xFFu);
    dst[1] = static_cast<uint8_t>((u >> 8) & 0xFFu);
    dst[2] = static_cast<uint8_t>((u >> 16) & 0xFFu);
    dst[3] = static_cast<uint8_t>((u >> 24) & 0xFFu);
}

class BitReader {
public:
    BitReader(const uint8_t* data, size_t sizeBytes)
        : data_(data), totalBits_(sizeBytes * 8u) {}

    bool overflow() const { return overflow_; }

    uint32_t readBit() {
        if (bitPos_ >= totalBits_) {
            overflow_ = true;
            return 0u;
        }
        const size_t byteIdx = bitPos_ >> 3u;
        const size_t shift = 7u - (bitPos_ & 7u);
        bitPos_++;
        return static_cast<uint32_t>((data_[byteIdx] >> shift) & 1u);
    }

    uint32_t readBits(uint32_t numBits) {
        if (numBits == 0u) return 0u;
        if (numBits > 32u || bitPos_ + numBits > totalBits_) {
            overflow_ = true;
            bitPos_ = totalBits_;
            return 0u;
        }
        uint32_t result = 0u;
        uint32_t remaining = numBits;
        while (remaining > 0u) {
            const size_t byteIdx = bitPos_ >> 3u;
            const uint32_t bitInByte = static_cast<uint32_t>(bitPos_ & 7u);
            const uint32_t avail = 8u - bitInByte;
            const uint32_t take = std::min(remaining, avail);
            const uint32_t shift = avail - take;
            const uint32_t mask = (1u << take) - 1u;
            result = (result << take) | ((static_cast<uint32_t>(data_[byteIdx]) >> shift) & mask);
            bitPos_ += take;
            remaining -= take;
        }
        return result;
    }

    void byteAlign() {
        const size_t rem = bitPos_ & 7u;
        if (rem != 0u) {
            skipBits(static_cast<uint32_t>(8u - rem));
        }
    }

    void skipBits(uint32_t numBits) {
        if (bitPos_ + numBits > totalBits_) {
            overflow_ = true;
            bitPos_ = totalBits_;
            return;
        }
        bitPos_ += numBits;
    }

private:
    const uint8_t* data_;
    size_t totalBits_;
    size_t bitPos_ = 0u;
    bool overflow_ = false;
};

constexpr uint32_t kQbShift = 9u;
constexpr uint32_t kQb = 1u << kQbShift; // 512
constexpr uint32_t kMmulShift = 2u;
constexpr uint32_t kMdenShift = kQbShift - kMmulShift - 1u; // 6
constexpr uint32_t kMoff = 1u << (kMdenShift - 2u);        // 16
constexpr int32_t kBitOff = 24;
constexpr uint32_t kMaxPrefix = 9u;
constexpr uint32_t kMaxMeanClamp = 0xFFFFu;

inline uint32_t lg3a(uint32_t x) {
    return 31u - static_cast<uint32_t>(__builtin_clz(x + 3u));
}

inline uint32_t dynGet(BitReader& bits, uint32_t mz, uint32_t k, uint32_t escapeBitSize) {
    uint32_t prefix = 0u;
    while (prefix < kMaxPrefix && bits.readBit() == 1u) {
        prefix++;
    }
    if (bits.overflow()) return 0u;
    if (prefix >= kMaxPrefix) {
        return bits.readBits(escapeBitSize);
    }
    if (k <= 1u || mz == 0u) {
        return prefix * mz;
    }
    const uint32_t b = bits.readBits(k - 1u);
    if (b == 0u) {
        return prefix * mz;
    }
    const uint32_t extra = bits.readBit();
    const uint32_t rem = (b << 1u) + extra - 1u;
    return prefix * mz + rem;
}

bool dynDecomp(
    BitReader& bits,
    const AlacSpecificConfig& cfg,
    uint32_t pbFactor,
    uint32_t numSamples,
    int32_t bitDepth,
    int32_t* outSamples
) {
    uint32_t mb = cfg.mb;
    uint32_t zmode = 0u;
    uint32_t c = 0u;
    const uint32_t pbLocal = (static_cast<uint32_t>(cfg.pb) * pbFactor) >> 2u;
    const uint32_t kb = cfg.kb;
    const uint32_t wb = (kb >= 31u) ? 0xFFFFFFFFu : ((1u << kb) - 1u);

    while (c < numSamples) {
        if (bits.overflow()) return false;
        const uint32_t m = mb >> kQbShift;
        uint32_t k = lg3a(m);
        if (k > kb) k = kb;
        const uint32_t mz = ((k >= 31u ? 0xFFFFFFFFu : ((1u << k) - 1u)) & wb);

        const uint32_t n = dynGet(bits, mz, k, static_cast<uint32_t>(bitDepth));
        if (bits.overflow()) return false;

        const uint32_t del = n + zmode;
        zmode = 0u;
        const int32_t signedVal = static_cast<int32_t>((del >> 1u) ^ (~(del & 1u) + 1u));
        outSamples[c++] = signedVal;

        mb = pbLocal * del + mb - ((pbLocal * mb) >> kQbShift);
        if (n > kMaxMeanClamp) {
            mb = kMaxMeanClamp;
        }

        if (((mb << kMmulShift) < kQb) && (c < numSamples)) {
            zmode = 1u;
            const uint32_t lz = (mb == 0u) ? 32u : static_cast<uint32_t>(__builtin_clz(mb));
            const int32_t zkSigned = static_cast<int32_t>(lz) - kBitOff + static_cast<int32_t>((mb + kMoff) >> kMdenShift);
            const uint32_t zk = static_cast<uint32_t>(std::max<int32_t>(0, std::min<int32_t>(31, zkSigned)));
            const uint32_t zmz = ((1u << zk) - 1u) & wb;

            const uint32_t zrun = dynGet(bits, zmz, zk, 16u);
            if (bits.overflow()) return false;

            const uint32_t zeroCount = std::min(zrun, numSamples - c);
            if (zeroCount > 0u) {
                std::memset(outSamples + c, 0, zeroCount * sizeof(int32_t));
                c += zeroCount;
            }
            if (zrun >= 65535u) {
                zmode = 0u;
            }
            mb = 0u;
        }
    }
    return !bits.overflow();
}

void unpcBlockOrder1InPlace(int32_t* buf, uint32_t numSamples, int32_t chanBits) {
    if (numSamples == 0u) return;
    buf[0] = signExtendBits(buf[0], chanBits);
    for (uint32_t i = 1u; i < numSamples; ++i) {
        buf[i] = signExtendBits(buf[i - 1u] + buf[i], chanBits);
    }
}

void unpcBlock(
    int32_t* pc1,
    int32_t* out,
    uint32_t numSamples,
    int16_t* coefs,
    int32_t numCoefs,
    int32_t chanBits,
    int32_t denShift,
    uint32_t mode
) {
    if (numSamples == 0u) return;

    if (numCoefs == 0) {
        for (uint32_t i = 0u; i < numSamples; ++i) {
            out[i] = signExtendBits(pc1[i], chanBits);
        }
        return;
    }

    if (numCoefs == 31) {
        out[0] = signExtendBits(pc1[0], chanBits);
        for (uint32_t i = 1u; i < numSamples; ++i) {
            out[i] = signExtendBits(out[i - 1u] + pc1[i], chanBits);
        }
        return;
    }

    if (mode == 15u) {
        unpcBlockOrder1InPlace(pc1, numSamples, chanBits);
    }

    out[0] = signExtendBits(pc1[0], chanBits);
    const uint32_t warmupEnd = std::min<uint32_t>(numSamples, static_cast<uint32_t>(numCoefs + 1));
    for (uint32_t i = 1u; i < warmupEnd; ++i) {
        out[i] = signExtendBits(out[i - 1u] + pc1[i], chanBits);
    }

    const int64_t roundOffset = (denShift > 0) ? (1LL << (denShift - 1)) : 0LL;
    const uint32_t lim = static_cast<uint32_t>(numCoefs + 1);
    for (uint32_t i = lim; i < numSamples; ++i) {
        const int32_t top = out[i - lim];
        int64_t sum = 0;
        for (int32_t j = 0; j < numCoefs; ++j) {
            sum += static_cast<int64_t>(coefs[j]) * static_cast<int64_t>(out[i - 1u - static_cast<uint32_t>(j)] - top);
        }

        int32_t err = pc1[i];
        const int64_t pred = static_cast<int64_t>(top) + ((sum + roundOffset) >> denShift);
        out[i] = signExtendBits(static_cast<int32_t>(pred + static_cast<int64_t>(err)), chanBits);

        if (err > 0) {
            for (int32_t j = numCoefs - 1; j >= 0; --j) {
                const int32_t diff = top - out[i - 1u - static_cast<uint32_t>(j)];
                const int32_t sgn = (diff > 0) ? 1 : ((diff < 0) ? -1 : 0);
                coefs[j] = static_cast<int16_t>(coefs[j] - sgn);
                if (diff != 0) {
                    const int32_t absDiff = diff * sgn;
                    const int32_t step = numCoefs - j;
                    err -= (absDiff >> denShift) * step;
                    if (err <= 0) break;
                }
            }
        } else if (err < 0) {
            const int32_t roundPad = (denShift > 0) ? ((1 << denShift) - 1) : 0;
            for (int32_t j = numCoefs - 1; j >= 0; --j) {
                const int32_t diff = top - out[i - 1u - static_cast<uint32_t>(j)];
                const int32_t sgn = (diff > 0) ? 1 : ((diff < 0) ? -1 : 0);
                coefs[j] = static_cast<int16_t>(coefs[j] + sgn);
                if (diff != 0) {
                    const int32_t absDiff = diff * sgn;
                    const int32_t step = numCoefs - j;
                    err += ((absDiff + roundPad) >> denShift) * step;
                    if (err >= 0) break;
                }
            }
        }
    }
}

uint64_t readBerU64(const uint8_t* data, size_t size, size_t& pos, bool& ok) {
    uint64_t val = 0u;
    for (int i = 0; i < 10; ++i) {
        if (pos >= size) {
            ok = false;
            return 0u;
        }
        const uint8_t b = data[pos++];
        val = (val << 7u) | static_cast<uint64_t>(b & 0x7Fu);
        if ((b & 0x80u) == 0u) {
            return val;
        }
    }
    ok = false;
    return 0u;
}

double readBeDouble(const uint8_t* p) {
    const uint64_t bits = readBe64(p);
    double out = 0.0;
    static_assert(sizeof(double) == sizeof(uint64_t), "double must be 64-bit");
    std::memcpy(&out, &bits, sizeof(double));
    return out;
}

struct Mp4SttsEntry {
    uint32_t sampleCount = 0;
    uint32_t sampleDelta = 0;
};

struct Mp4StscEntry {
    uint32_t firstChunk = 0;
    uint32_t samplesPerChunk = 0;
};

} // namespace

CinencciAlacDecoder::~CinencciAlacDecoder() {
    close();
}

void CinencciAlacDecoder::resetDecoderState() {
    config_ = {};
    info_ = {};
    packets_.clear();
    currentPacketIndex_ = 0u;
    currentFrameCursor_ = 0;
    packetScratch_.clear();
    decodedFrameScratch_.clear();
    decodedScratchOffset_ = 0u;
}

void CinencciAlacDecoder::close() {
    if (ownedFd_ >= 0) {
        ::close(ownedFd_);
        ownedFd_ = -1;
    }
    streamBaseOffset_ = 0;
    streamLength_ = 0;
    resetDecoderState();
}

bool CinencciAlacDecoder::readExactAt(int64_t absOffset, void* dst, size_t len) const {
    if (ownedFd_ < 0 || absOffset < 0) return false;
    auto* out = static_cast<uint8_t*>(dst);
    size_t done = 0u;
    while (done < len) {
        const ssize_t n = ::pread(ownedFd_, out + done, len - done, static_cast<off_t>(absOffset + static_cast<int64_t>(done)));
        if (n <= 0) return false;
        done += static_cast<size_t>(n);
    }
    return true;
}

bool CinencciAlacDecoder::parseSpecificConfig(const uint8_t* data, size_t size, AlacSpecificConfig& outConfig) {
    if (!data || size < 24u) return false;
    AlacSpecificConfig cfg;
    cfg.frameLength = readBe32(data + 0);
    cfg.compatibleVersion = data[4];
    cfg.bitDepth = data[5];
    cfg.pb = data[6];
    cfg.mb = data[7];
    cfg.kb = data[8];
    cfg.numChannels = data[9];
    cfg.maxRun = readBe16(data + 10);
    cfg.maxFrameBytes = readBe32(data + 12);
    cfg.avgBitRate = readBe32(data + 16);
    cfg.sampleRate = readBe32(data + 20);

    if (cfg.frameLength == 0u || cfg.frameLength > kMaxAlacFrameLength) return false;
    if (cfg.numChannels == 0u || cfg.numChannels > 8u) return false;
    if (cfg.bitDepth != 16u && cfg.bitDepth != 20u && cfg.bitDepth != 24u && cfg.bitDepth != 32u) return false;
    if (cfg.sampleRate < 8000u || cfg.sampleRate > 768000u) return false;
    outConfig = cfg;
    return true;
}

bool CinencciAlacDecoder::openFd(int fd, int64_t offsetBytes, int64_t lengthBytes) {
    close();
    if (fd < 0) return false;

    const int dupFd = ::dup(fd);
    if (dupFd < 0) return false;

    struct stat st {};
    int64_t totalLen = lengthBytes;
    if (::fstat(dupFd, &st) == 0 && st.st_size > 0) {
        const int64_t avail = std::max<int64_t>(0, static_cast<int64_t>(st.st_size) - std::max<int64_t>(0, offsetBytes));
        if (totalLen <= 0 || totalLen > avail) {
            totalLen = avail;
        }
    }
    if (totalLen < 32) {
        ::close(dupFd);
        return false;
    }

    ownedFd_ = dupFd;
    streamBaseOffset_ = std::max<int64_t>(0, offsetBytes);
    streamLength_ = totalLen;

    uint8_t magic[12]{};
    if (!readExactAt(streamBaseOffset_, magic, 12u)) {
        close();
        return false;
    }

    bool ok = false;
    if (isFourCc(magic, "caff")) {
        ok = parseCafContainer();
    } else if (isFourCc(magic + 4, "ftyp") || isFourCc(magic + 4, "moov") ||
               isFourCc(magic + 4, "mdat") || isFourCc(magic + 4, "free") ||
               isFourCc(magic + 4, "wide")) {
        ok = parseMp4Container();
    }

    if (!ok || packets_.empty()) {
        close();
        return false;
    }

    info_.sampleRate = static_cast<int32_t>(config_.sampleRate);
    info_.channelCount = static_cast<int32_t>(config_.numChannels);
    info_.bitsPerSample = (config_.bitDepth == 20u) ? 24 : static_cast<int32_t>(config_.bitDepth);
    info_.outputBytesPerSample = (info_.bitsPerSample == 16) ? 2 : (info_.bitsPerSample == 24 ? 3 : 4);
    info_.outputBlockAlign = info_.channelCount * info_.outputBytesPerSample;
    info_.totalFrames = packets_.back().startFrame + packets_.back().frameCount;
    info_.durationUs = (info_.sampleRate > 0 && info_.totalFrames > 0)
        ? (info_.totalFrames * 1000000LL) / static_cast<int64_t>(info_.sampleRate)
        : 0LL;

    const size_t maxSamples = config_.frameLength;
    mixU_.resize(maxSamples, 0);
    mixV_.resize(maxSamples, 0);
    predU_.resize(maxSamples, 0);
    predV_.resize(maxSamples, 0);
    shiftU_.resize(maxSamples, 0u);
    shiftV_.resize(maxSamples, 0u);
    for (int ch = 0; ch < 8; ++ch) {
        channelSamples_[ch].resize(maxSamples, 0);
    }

    currentPacketIndex_ = 0u;
    currentFrameCursor_ = 0;
    decodedFrameScratch_.clear();
    decodedScratchOffset_ = 0u;
    return true;
}

bool CinencciAlacDecoder::parseMp4Container() {
    int64_t pos = streamBaseOffset_;
    const int64_t end = streamBaseOffset_ + streamLength_;
    while (pos + 8 <= end) {
        uint8_t hdr[16]{};
        if (!readExactAt(pos, hdr, 8u)) return false;
        uint64_t boxSize = readBe32(hdr);
        int64_t headerSize = 8;
        if (boxSize == 1u) {
            if (pos + 16 > end || !readExactAt(pos + 8, hdr + 8, 8u)) return false;
            boxSize = readBe64(hdr + 8);
            headerSize = 16;
        } else if (boxSize == 0u) {
            boxSize = static_cast<uint64_t>(end - pos);
        }
        if (boxSize < static_cast<uint64_t>(headerSize) || pos + static_cast<int64_t>(boxSize) > end) {
            return false;
        }
        const int64_t payloadOffset = pos + headerSize;
        const int64_t payloadSize = static_cast<int64_t>(boxSize) - headerSize;

        if (isFourCc(hdr + 4, "moov")) {
            if (parseMp4MoovBox(payloadOffset, payloadSize)) {
                info_.isCafContainer = false;
                return true;
            }
        }
        pos += static_cast<int64_t>(boxSize);
    }
    return false;
}

bool CinencciAlacDecoder::parseMp4MoovBox(int64_t boxPayloadOffset, int64_t boxPayloadSize) {
    int64_t pos = boxPayloadOffset;
    const int64_t end = boxPayloadOffset + boxPayloadSize;
    while (pos + 8 <= end) {
        uint8_t hdr[16]{};
        if (!readExactAt(pos, hdr, 8u)) return false;
        uint64_t boxSize = readBe32(hdr);
        int64_t headerSize = 8;
        if (boxSize == 1u) {
            if (pos + 16 > end || !readExactAt(pos + 8, hdr + 8, 8u)) return false;
            boxSize = readBe64(hdr + 8);
            headerSize = 16;
        } else if (boxSize == 0u) {
            boxSize = static_cast<uint64_t>(end - pos);
        }
        if (boxSize < static_cast<uint64_t>(headerSize) || pos + static_cast<int64_t>(boxSize) > end) break;

        if (isFourCc(hdr + 4, "trak")) {
            if (parseMp4TrakBox(pos + headerSize, static_cast<int64_t>(boxSize) - headerSize)) {
                return true;
            }
        }
        pos += static_cast<int64_t>(boxSize);
    }
    return false;
}

bool CinencciAlacDecoder::parseMp4TrakBox(int64_t boxPayloadOffset, int64_t boxPayloadSize) {
    int64_t pos = boxPayloadOffset;
    const int64_t end = boxPayloadOffset + boxPayloadSize;
    while (pos + 8 <= end) {
        uint8_t hdr[16]{};
        if (!readExactAt(pos, hdr, 8u)) return false;
        uint64_t boxSize = readBe32(hdr);
        int64_t headerSize = 8;
        if (boxSize == 1u) {
            if (pos + 16 > end || !readExactAt(pos + 8, hdr + 8, 8u)) return false;
            boxSize = readBe64(hdr + 8);
            headerSize = 16;
        } else if (boxSize == 0u) {
            boxSize = static_cast<uint64_t>(end - pos);
        }
        if (boxSize < static_cast<uint64_t>(headerSize) || pos + static_cast<int64_t>(boxSize) > end) break;

        if (isFourCc(hdr + 4, "mdia")) {
            uint32_t timescale = 0u;
            int64_t dur = 0;
            bool parsedStbl = false;
            if (parseMp4MdiaBox(pos + headerSize, static_cast<int64_t>(boxSize) - headerSize, timescale, dur, parsedStbl) && parsedStbl) {
                return true;
            }
            resetDecoderState();
        }
        pos += static_cast<int64_t>(boxSize);
    }
    return false;
}

bool CinencciAlacDecoder::parseMp4MdiaBox(
    int64_t boxPayloadOffset,
    int64_t boxPayloadSize,
    uint32_t& outTimescale,
    int64_t& outDuration,
    bool& outParsedStbl
) {
    outTimescale = 0u;
    outDuration = 0;
    outParsedStbl = false;
    bool isAudioTrack = true;

    int64_t minfOffset = -1;
    int64_t minfSize = 0;

    int64_t pos = boxPayloadOffset;
    const int64_t end = boxPayloadOffset + boxPayloadSize;
    while (pos + 8 <= end) {
        uint8_t hdr[16]{};
        if (!readExactAt(pos, hdr, 8u)) return false;
        uint64_t boxSize = readBe32(hdr);
        int64_t headerSize = 8;
        if (boxSize == 1u) {
            if (pos + 16 > end || !readExactAt(pos + 8, hdr + 8, 8u)) return false;
            boxSize = readBe64(hdr + 8);
            headerSize = 16;
        } else if (boxSize == 0u) {
            boxSize = static_cast<uint64_t>(end - pos);
        }
        if (boxSize < static_cast<uint64_t>(headerSize) || pos + static_cast<int64_t>(boxSize) > end) break;

        const int64_t payloadOff = pos + headerSize;
        const int64_t payloadLen = static_cast<int64_t>(boxSize) - headerSize;

        if (isFourCc(hdr + 4, "mdhd") && payloadLen >= 24) {
            uint8_t mdhd[32]{};
            const size_t toRead = static_cast<size_t>(std::min<int64_t>(32, payloadLen));
            if (readExactAt(payloadOff, mdhd, toRead)) {
                if (mdhd[0] == 0u && toRead >= 20u) {
                    outTimescale = readBe32(mdhd + 12);
                    outDuration = static_cast<int64_t>(readBe32(mdhd + 16));
                } else if (mdhd[0] == 1u && toRead >= 32u) {
                    outTimescale = readBe32(mdhd + 20);
                    outDuration = static_cast<int64_t>(readBe64(mdhd + 24));
                }
            }
        } else if (isFourCc(hdr + 4, "hdlr") && payloadLen >= 12) {
            uint8_t hdlr[12]{};
            if (readExactAt(payloadOff, hdlr, 12u)) {
                isAudioTrack = isFourCc(hdlr + 8, "soun");
            }
        } else if (isFourCc(hdr + 4, "minf")) {
            minfOffset = payloadOff;
            minfSize = payloadLen;
        }
        pos += static_cast<int64_t>(boxSize);
    }

    if (!isAudioTrack || minfOffset < 0 || minfSize <= 0) return false;
    outParsedStbl = parseMp4MinfBox(minfOffset, minfSize);
    return outParsedStbl;
}

bool CinencciAlacDecoder::parseMp4MinfBox(int64_t boxPayloadOffset, int64_t boxPayloadSize) {
    int64_t pos = boxPayloadOffset;
    const int64_t end = boxPayloadOffset + boxPayloadSize;
    while (pos + 8 <= end) {
        uint8_t hdr[16]{};
        if (!readExactAt(pos, hdr, 8u)) return false;
        uint64_t boxSize = readBe32(hdr);
        int64_t headerSize = 8;
        if (boxSize == 1u) {
            if (pos + 16 > end || !readExactAt(pos + 8, hdr + 8, 8u)) return false;
            boxSize = readBe64(hdr + 8);
            headerSize = 16;
        } else if (boxSize == 0u) {
            boxSize = static_cast<uint64_t>(end - pos);
        }
        if (boxSize < static_cast<uint64_t>(headerSize) || pos + static_cast<int64_t>(boxSize) > end) break;

        if (isFourCc(hdr + 4, "stbl")) {
            return parseMp4StblBox(pos + headerSize, static_cast<int64_t>(boxSize) - headerSize);
        }
        pos += static_cast<int64_t>(boxSize);
    }
    return false;
}

bool CinencciAlacDecoder::parseMp4AlacSampleEntry(const uint8_t* entryPayload, size_t entrySize) {
    if (!entryPayload || entrySize < 28u) return false;

    const uint16_t soundVersion = readBe16(entryPayload + 8);
    size_t childPos = 28u;
    if (soundVersion == 1u && entrySize >= 44u) {
        childPos = 44u;
    } else if (soundVersion == 2u && entrySize >= 64u) {
        childPos = 64u;
    }

    auto scanForAlacBox = [&](const uint8_t* buf, size_t len, auto& self) -> bool {
        size_t off = 0u;
        while (off + 8u <= len) {
            const uint32_t sz = readBe32(buf + off);
            if (sz < 8u || off + sz > len) break;
            const uint8_t* payload = buf + off + 8u;
            const size_t payloadLen = sz - 8u;

            if (isFourCc(buf + off + 4u, "alac")) {
                if (payloadLen >= 28u && parseSpecificConfig(payload + 4u, payloadLen - 4u, config_)) {
                    return true;
                }
                if (payloadLen >= 24u && parseSpecificConfig(payload, payloadLen, config_)) {
                    return true;
                }
            } else if (isFourCc(buf + off + 4u, "wave")) {
                if (self(payload, payloadLen, self)) return true;
            }
            off += sz;
        }
        return false;
    };

    if (scanForAlacBox(entryPayload + childPos, entrySize - childPos, scanForAlacBox)) {
        return true;
    }
    // Fallback: some encoders emit version=0/1 variations without extra fields
    if (childPos != 28u) {
        return scanForAlacBox(entryPayload + 28u, entrySize - 28u, scanForAlacBox);
    }
    return false;
}

bool CinencciAlacDecoder::parseMp4StblBox(int64_t boxPayloadOffset, int64_t boxPayloadSize) {
    bool hasAlacConfig = false;
    std::vector<Mp4SttsEntry> stts;
    std::vector<Mp4StscEntry> stsc;
    uint32_t uniformSampleSize = 0u;
    uint32_t stszSampleCount = 0u;
    std::vector<uint32_t> sampleSizes;
    std::vector<int64_t> chunkOffsets;

    int64_t pos = boxPayloadOffset;
    const int64_t end = boxPayloadOffset + boxPayloadSize;
    while (pos + 8 <= end) {
        uint8_t hdr[16]{};
        if (!readExactAt(pos, hdr, 8u)) return false;
        uint64_t boxSize = readBe32(hdr);
        int64_t headerSize = 8;
        if (boxSize == 1u) {
            if (pos + 16 > end || !readExactAt(pos + 8, hdr + 8, 8u)) return false;
            boxSize = readBe64(hdr + 8);
            headerSize = 16;
        } else if (boxSize == 0u) {
            boxSize = static_cast<uint64_t>(end - pos);
        }
        if (boxSize < static_cast<uint64_t>(headerSize) || pos + static_cast<int64_t>(boxSize) > end) break;

        const int64_t payloadOff = pos + headerSize;
        const int64_t payloadLen = static_cast<int64_t>(boxSize) - headerSize;
        if (payloadLen > 32 * 1024 * 1024) return false;

        if (isFourCc(hdr + 4, "stsd") && payloadLen >= 16) {
            std::vector<uint8_t> buf(static_cast<size_t>(payloadLen));
            if (!readExactAt(payloadOff, buf.data(), buf.size())) return false;
            const uint32_t entryCount = readBe32(buf.data() + 4);
            size_t eOff = 8u;
            for (uint32_t ei = 0u; ei < entryCount && eOff + 8u <= buf.size(); ++ei) {
                const uint32_t eSize = readBe32(buf.data() + eOff);
                if (eSize < 8u || eOff + eSize > buf.size()) break;
                if (isFourCc(buf.data() + eOff + 4u, "alac")) {
                    if (parseMp4AlacSampleEntry(buf.data() + eOff + 8u, eSize - 8u)) {
                        hasAlacConfig = true;
                        break;
                    }
                }
                eOff += eSize;
            }
            if (!hasAlacConfig) return false; // Definitely not an ALAC track
        } else if (isFourCc(hdr + 4, "stts") && payloadLen >= 8) {
            std::vector<uint8_t> buf(static_cast<size_t>(payloadLen));
            if (!readExactAt(payloadOff, buf.data(), buf.size())) return false;
            const uint32_t count = readBe32(buf.data() + 4);
            if (8u + static_cast<size_t>(count) * 8u <= buf.size()) {
                stts.reserve(count);
                for (uint32_t i = 0u; i < count; ++i) {
                    const size_t off = 8u + static_cast<size_t>(i) * 8u;
                    stts.push_back({readBe32(buf.data() + off), readBe32(buf.data() + off + 4u)});
                }
            }
        } else if (isFourCc(hdr + 4, "stsc") && payloadLen >= 8) {
            std::vector<uint8_t> buf(static_cast<size_t>(payloadLen));
            if (!readExactAt(payloadOff, buf.data(), buf.size())) return false;
            const uint32_t count = readBe32(buf.data() + 4);
            if (8u + static_cast<size_t>(count) * 12u <= buf.size()) {
                stsc.reserve(count);
                for (uint32_t i = 0u; i < count; ++i) {
                    const size_t off = 8u + static_cast<size_t>(i) * 12u;
                    stsc.push_back({readBe32(buf.data() + off), readBe32(buf.data() + off + 4u)});
                }
            }
        } else if (isFourCc(hdr + 4, "stsz") && payloadLen >= 12) {
            std::vector<uint8_t> buf(static_cast<size_t>(payloadLen));
            if (!readExactAt(payloadOff, buf.data(), buf.size())) return false;
            uniformSampleSize = readBe32(buf.data() + 4);
            stszSampleCount = readBe32(buf.data() + 8);
            if (stszSampleCount > kMaxAlacSamples) return false;
            if (uniformSampleSize == 0u) {
                if (12u + static_cast<size_t>(stszSampleCount) * 4u > buf.size()) return false;
                sampleSizes.resize(stszSampleCount);
                for (uint32_t i = 0u; i < stszSampleCount; ++i) {
                    sampleSizes[i] = readBe32(buf.data() + 12u + static_cast<size_t>(i) * 4u);
                }
            }
        } else if (isFourCc(hdr + 4, "stco") && payloadLen >= 8) {
            std::vector<uint8_t> buf(static_cast<size_t>(payloadLen));
            if (!readExactAt(payloadOff, buf.data(), buf.size())) return false;
            const uint32_t count = readBe32(buf.data() + 4);
            if (8u + static_cast<size_t>(count) * 4u <= buf.size()) {
                chunkOffsets.resize(count);
                for (uint32_t i = 0u; i < count; ++i) {
                    chunkOffsets[i] = static_cast<int64_t>(readBe32(buf.data() + 8u + static_cast<size_t>(i) * 4u));
                }
            }
        } else if (isFourCc(hdr + 4, "co64") && payloadLen >= 8) {
            std::vector<uint8_t> buf(static_cast<size_t>(payloadLen));
            if (!readExactAt(payloadOff, buf.data(), buf.size())) return false;
            const uint32_t count = readBe32(buf.data() + 4);
            if (8u + static_cast<size_t>(count) * 8u <= buf.size()) {
                chunkOffsets.resize(count);
                for (uint32_t i = 0u; i < count; ++i) {
                    chunkOffsets[i] = static_cast<int64_t>(readBe64(buf.data() + 8u + static_cast<size_t>(i) * 8u));
                }
            }
        }
        pos += static_cast<int64_t>(boxSize);
    }

    if (!hasAlacConfig || stszSampleCount == 0u || chunkOffsets.empty() || stsc.empty()) {
        return false;
    }

    packets_.clear();
    packets_.reserve(stszSampleCount);

    uint32_t sampleIdx = 0u;
    size_t sttsIdx = 0u;
    uint32_t sttsConsumedInEntry = 0u;
    int64_t cumulativeFrames = 0;

    for (size_t chunkIdx = 0u; chunkIdx < chunkOffsets.size() && sampleIdx < stszSampleCount; ++chunkIdx) {
        const uint32_t chunkNum = static_cast<uint32_t>(chunkIdx + 1u);
        // Find matching stsc entry
        uint32_t samplesInChunk = stsc[0].samplesPerChunk;
        for (size_t si = 0u; si < stsc.size(); ++si) {
            if (stsc[si].firstChunk <= chunkNum) {
                samplesInChunk = stsc[si].samplesPerChunk;
            } else {
                break;
            }
        }
        if (samplesInChunk == 0u) continue;

        int64_t sampleOffset = streamBaseOffset_ + chunkOffsets[chunkIdx];
        for (uint32_t k = 0u; k < samplesInChunk && sampleIdx < stszSampleCount; ++k) {
            const uint32_t sz = (uniformSampleSize > 0u) ? uniformSampleSize : sampleSizes[sampleIdx];
            if (sz == 0u || sz > kMaxAlacPacketBytes) return false;
            if (sampleOffset < streamBaseOffset_ || sampleOffset + static_cast<int64_t>(sz) > streamBaseOffset_ + streamLength_) {
                return false;
            }

            int32_t pktFrames = static_cast<int32_t>(config_.frameLength);
            while (sttsIdx < stts.size()) {
                if (sttsConsumedInEntry < stts[sttsIdx].sampleCount) {
                    if (stts[sttsIdx].sampleDelta > 0u && stts[sttsIdx].sampleDelta <= config_.frameLength) {
                        pktFrames = static_cast<int32_t>(stts[sttsIdx].sampleDelta);
                    }
                    sttsConsumedInEntry++;
                    if (sttsConsumedInEntry >= stts[sttsIdx].sampleCount) {
                        sttsIdx++;
                        sttsConsumedInEntry = 0u;
                    }
                    break;
                } else {
                    sttsIdx++;
                    sttsConsumedInEntry = 0u;
                }
            }

            packets_.push_back({sampleOffset, static_cast<int32_t>(sz), cumulativeFrames, pktFrames});
            sampleOffset += static_cast<int64_t>(sz);
            cumulativeFrames += pktFrames;
            sampleIdx++;
        }
    }

    return !packets_.empty();
}

bool CinencciAlacDecoder::parseCafContainer() {
    uint8_t cafHdr[8]{};
    if (!readExactAt(streamBaseOffset_, cafHdr, 8u) || !isFourCc(cafHdr, "caff")) {
        return false;
    }

    bool hasDesc = false;
    bool hasConfig = false;
    bool hasData = false;
    int64_t dataPayloadOffset = 0;
    int64_t dataPayloadSize = 0;
    uint32_t descBytesPerPacket = 0u;
    uint32_t descFramesPerPacket = 0u;
    uint64_t paktNumPackets = 0u;
    int64_t paktOffset = -1;
    int64_t paktSize = 0;

    int64_t pos = streamBaseOffset_ + 8;
    const int64_t end = streamBaseOffset_ + streamLength_;
    while (pos + 12 <= end) {
        uint8_t chunkHdr[12]{};
        if (!readExactAt(pos, chunkHdr, 12u)) return false;
        const int64_t rawChunkSize = static_cast<int64_t>(readBe64(chunkHdr + 4));
        const int64_t chunkSize = (rawChunkSize < 0) ? (end - (pos + 12)) : rawChunkSize;
        const int64_t payloadOff = pos + 12;
        if (chunkSize < 0 || payloadOff + chunkSize > end) break;

        if (isFourCc(chunkHdr, "desc") && chunkSize >= 32) {
            uint8_t desc[32]{};
            if (!readExactAt(payloadOff, desc, 32u)) return false;
            if (!isFourCc(desc + 8, "alac")) return false;
            descBytesPerPacket = readBe32(desc + 16);
            descFramesPerPacket = readBe32(desc + 20);
            const double sr = readBeDouble(desc + 0);
            if (sr >= 8000.0 && sr <= 768000.0) {
                config_.sampleRate = static_cast<uint32_t>(sr + 0.5);
            }
            hasDesc = true;
        } else if (isFourCc(chunkHdr, "kuki") && chunkSize >= 24) {
            const size_t toRead = static_cast<size_t>(std::min<int64_t>(512, chunkSize));
            std::vector<uint8_t> kuki(toRead);
            if (!readExactAt(payloadOff, kuki.data(), toRead)) return false;
            auto parseCafKuki = [&](const uint8_t* data, size_t len) -> bool {
                // 1. Try scanning nested CoreAudio magic cookie atoms (frma/alac/terminator)
                size_t off = 0u;
                while (off + 8u <= len) {
                    const uint32_t atomSz = readBe32(data + off);
                    if (atomSz >= 8u && off + atomSz <= len) {
                        if (isFourCc(data + off + 4u, "alac")) {
                            const uint8_t* p = data + off + 8u;
                            const size_t pLen = atomSz - 8u;
                            if (pLen >= 28u && parseSpecificConfig(p + 4u, pLen - 4u, config_)) {
                                return true;
                            }
                            if (pLen >= 24u && parseSpecificConfig(p, pLen, config_)) {
                                return true;
                            }
                        }
                        off += atomSz;
                    } else {
                        break;
                    }
                }
                // 2. Fallback: raw ALACSpecificConfig or +4 version/flags header
                if (len >= 28u && parseSpecificConfig(data + 4u, len - 4u, config_)) {
                    return true;
                }
                if (parseSpecificConfig(data, len, config_)) {
                    return true;
                }
                // 3. Fallback: scan for 'alac' marker followed by 4-byte flags + 24-byte specific config
                for (size_t i = 0u; i + 32u <= len; ++i) {
                    if (isFourCc(data + i, "alac")) {
                        if (i + 32u <= len && parseSpecificConfig(data + i + 8u, len - (i + 8u), config_)) {
                            return true;
                        }
                        if (i + 28u <= len && parseSpecificConfig(data + i + 4u, len - (i + 4u), config_)) {
                            return true;
                        }
                    }
                }
                return false;
            };
            if (parseCafKuki(kuki.data(), toRead)) {
                hasConfig = true;
            }
        } else if (isFourCc(chunkHdr, "pakt") && chunkSize >= 24) {
            paktOffset = payloadOff;
            paktSize = chunkSize;
        } else if (isFourCc(chunkHdr, "data") && chunkSize >= 4) {
            hasData = true;
            dataPayloadOffset = payloadOff + 4; // skip 4-byte editCount
            dataPayloadSize = chunkSize - 4;
        }

        if (rawChunkSize < 0) break;
        pos = payloadOff + chunkSize;
    }

    if (!hasDesc || !hasConfig || !hasData || dataPayloadSize <= 0) return false;

    packets_.clear();
    if (paktOffset >= 0 && paktSize >= 24 && paktSize <= 32 * 1024 * 1024) {
        std::vector<uint8_t> pakt(static_cast<size_t>(paktSize));
        if (!readExactAt(paktOffset, pakt.data(), pakt.size())) return false;
        paktNumPackets = readBe64(pakt.data());
        const int64_t paktValidFrames = static_cast<int64_t>(readBe64(pakt.data() + 8));
        if (paktNumPackets == 0u || paktNumPackets > kMaxAlacSamples) return false;
        packets_.reserve(static_cast<size_t>(paktNumPackets));

        size_t cur = 24u;
        int64_t fileOff = dataPayloadOffset;
        int64_t frameCursor = 0;
        for (uint64_t i = 0u; i < paktNumPackets; ++i) {
            bool ok = true;
            const uint32_t pktBytes = (descBytesPerPacket != 0u)
                ? descBytesPerPacket
                : static_cast<uint32_t>(readBerU64(pakt.data(), pakt.size(), cur, ok));
            const uint32_t pktFrames = (descFramesPerPacket != 0u)
                ? descFramesPerPacket
                : static_cast<uint32_t>(readBerU64(pakt.data(), pakt.size(), cur, ok));
            if (!ok || pktBytes == 0u || pktBytes > kMaxAlacPacketBytes) return false;
            if (fileOff + static_cast<int64_t>(pktBytes) > dataPayloadOffset + dataPayloadSize) return false;
            const int32_t framesThisPkt = static_cast<int32_t>(pktFrames > 0u ? pktFrames : config_.frameLength);
            packets_.push_back({
                fileOff,
                static_cast<int32_t>(pktBytes),
                frameCursor,
                framesThisPkt
            });
            fileOff += static_cast<int64_t>(pktBytes);
            frameCursor += framesThisPkt;
        }
        if (paktValidFrames > 0 && !packets_.empty() && paktValidFrames < frameCursor) {
            const int64_t diff = frameCursor - paktValidFrames;
            if (diff > 0 && diff < packets_.back().frameCount) {
                packets_.back().frameCount -= static_cast<int32_t>(diff);
            }
        }
    } else if (descBytesPerPacket > 0u && descFramesPerPacket > 0u) {
        const int64_t count = dataPayloadSize / static_cast<int64_t>(descBytesPerPacket);
        if (count <= 0 || count > static_cast<int64_t>(kMaxAlacSamples)) return false;
        packets_.reserve(static_cast<size_t>(count));
        for (int64_t i = 0; i < count; ++i) {
            packets_.push_back({
                dataPayloadOffset + i * static_cast<int64_t>(descBytesPerPacket),
                static_cast<int32_t>(descBytesPerPacket),
                i * static_cast<int64_t>(descFramesPerPacket),
                static_cast<int32_t>(descFramesPerPacket)
            });
        }
    } else {
        return false;
    }

    info_.isCafContainer = true;
    return !packets_.empty();
}

bool CinencciAlacDecoder::seekUs(int64_t targetUs) {
    if (!isOpen()) return false;
    const int64_t safeUs = std::max<int64_t>(0, std::min(targetUs, info_.durationUs > 0 ? info_.durationUs : targetUs));
    const int64_t targetFrame = (safeUs * static_cast<int64_t>(info_.sampleRate)) / 1000000LL;

    // Binary search for packet containing targetFrame
    size_t lo = 0u;
    size_t hi = packets_.size();
    while (lo + 1u < hi) {
        const size_t mid = lo + (hi - lo) / 2u;
        if (packets_[mid].startFrame <= targetFrame) {
            lo = mid;
        } else {
            hi = mid;
        }
    }
    currentPacketIndex_ = lo;
    currentFrameCursor_ = packets_[lo].startFrame;
    decodedFrameScratch_.clear();
    decodedScratchOffset_ = 0u;

    // Sample-accurate skip within the first decoded packet if needed
    const int64_t skipFrames = std::max<int64_t>(0, targetFrame - packets_[lo].startFrame);
    if (skipFrames > 0) {
        const PacketEntry& entry = packets_[lo];
        packetScratch_.resize(static_cast<size_t>(entry.sizeBytes) + 8u, 0u);
        if (readExactAt(entry.fileOffset, packetScratch_.data(), static_cast<size_t>(entry.sizeBytes))) {
            int32_t decodedFrames = 0;
            if (decodePacket(packetScratch_.data(), static_cast<size_t>(entry.sizeBytes), decodedFrameScratch_, &decodedFrames) &&
                decodedFrames > 0) {
                currentPacketIndex_ = lo + 1u;
                const int64_t clampedSkip = std::min<int64_t>(skipFrames, decodedFrames);
                decodedScratchOffset_ = static_cast<size_t>(clampedSkip) * static_cast<size_t>(info_.outputBlockAlign);
                currentFrameCursor_ = entry.startFrame + clampedSkip;
            } else {
                decodedFrameScratch_.clear();
                decodedScratchOffset_ = 0u;
            }
        }
    }
    return true;
}

bool CinencciAlacDecoder::decodePacket(
    const uint8_t* packetData,
    size_t packetSize,
    std::vector<uint8_t>& outPcmBytes,
    int32_t* outFrames
) {
    if (outFrames) *outFrames = 0;
    if (!packetData || packetSize == 0u) return false;

    BitReader bits(packetData, packetSize);
    const uint32_t maxChannels = config_.numChannels;
    uint32_t nextChannelOut = 0u;
    uint32_t packetSamples = 0u;
    bool gotAudioElement = false;

    while (true) {
        const uint32_t tag = bits.readBits(3u);
        if (bits.overflow()) return false;
        if (tag == 7u /* ID_END */) {
            break;
        }

        if (tag == 0u /* ID_SCE */ || tag == 3u /* ID_LFE */) {
            if (nextChannelOut >= maxChannels) return false;
            (void)bits.readBits(4u); // elementInstanceTag
            bits.skipBits(12u);       // unused/reserved
            if (bits.overflow()) return false;

            const uint32_t hasSize = bits.readBit();
            const uint32_t bytesShifted = bits.readBits(2u);
            const uint32_t escapeFlag = bits.readBit();
            const uint32_t numSamples = hasSize ? bits.readBits(32u) : config_.frameLength;
            if (bits.overflow() || numSamples == 0u || numSamples > config_.frameLength) return false;

            if (!gotAudioElement) {
                packetSamples = numSamples;
                gotAudioElement = true;
            } else if (numSamples != packetSamples) {
                return false;
            }
            if (bytesShifted == 3u) return false;

            int32_t* dst = channelSamples_[nextChannelOut].data();
            if (escapeFlag == 0u) {
                (void)bits.readBits(16u); // mixBits(8) + mixRes(8) present in SCE/LFE bitstream
                const uint32_t mode = bits.readBits(4u);
                const int32_t denShift = static_cast<int32_t>(bits.readBits(4u));
                const uint32_t pbFactor = bits.readBits(3u);
                const int32_t numCoefs = static_cast<int32_t>(bits.readBits(5u));
                int16_t coefs[32]{};
                for (int32_t i = 0; i < numCoefs; ++i) {
                    coefs[i] = static_cast<int16_t>(bits.readBits(16u));
                }
                if (bits.overflow()) return false;

                const uint32_t shiftBits = bytesShifted * 8u;
                if (shiftBits > 0u) {
                    for (uint32_t i = 0u; i < numSamples; ++i) {
                        shiftU_[i] = static_cast<uint16_t>(bits.readBits(shiftBits));
                    }
                    if (bits.overflow()) return false;
                }

                const int32_t chanBits = static_cast<int32_t>(config_.bitDepth) - static_cast<int32_t>(shiftBits);
                if (chanBits <= 0 || chanBits > 32) return false;

                if (!dynDecomp(bits, config_, pbFactor, numSamples, chanBits, mixU_.data())) {
                    return false;
                }
                unpcBlock(mixU_.data(), predU_.data(), numSamples, coefs, numCoefs, chanBits, denShift, mode);

                if (shiftBits > 0u) {
                    for (uint32_t i = 0u; i < numSamples; ++i) {
                        const int32_t combined = static_cast<int32_t>(
                            (static_cast<uint32_t>(predU_[i]) << shiftBits) | static_cast<uint32_t>(shiftU_[i])
                        );
                        dst[i] = signExtendBits(combined, static_cast<int32_t>(config_.bitDepth));
                    }
                } else {
                    for (uint32_t i = 0u; i < numSamples; ++i) {
                        dst[i] = signExtendBits(predU_[i], static_cast<int32_t>(config_.bitDepth));
                    }
                }
            } else {
                const uint32_t bd = config_.bitDepth;
                for (uint32_t i = 0u; i < numSamples; ++i) {
                    const uint32_t raw = bits.readBits(bd);
                    dst[i] = signExtendBits(static_cast<int32_t>(raw), static_cast<int32_t>(bd));
                }
                if (bits.overflow()) return false;
            }
            nextChannelOut += 1u;
        } else if (tag == 1u /* ID_CPE */) {
            if (nextChannelOut + 2u > maxChannels) return false;
            (void)bits.readBits(4u); // elementInstanceTag
            bits.skipBits(12u);       // unused/reserved
            if (bits.overflow()) return false;

            const uint32_t hasSize = bits.readBit();
            const uint32_t bytesShifted = bits.readBits(2u);
            const uint32_t escapeFlag = bits.readBit();
            const uint32_t numSamples = hasSize ? bits.readBits(32u) : config_.frameLength;
            if (bits.overflow() || numSamples == 0u || numSamples > config_.frameLength) return false;

            if (!gotAudioElement) {
                packetSamples = numSamples;
                gotAudioElement = true;
            } else if (numSamples != packetSamples) {
                return false;
            }
            if (bytesShifted == 3u) return false;

            int32_t* dstL = channelSamples_[nextChannelOut].data();
            int32_t* dstR = channelSamples_[nextChannelOut + 1u].data();

            if (escapeFlag == 0u) {
                const uint32_t mixBits = bits.readBits(8u);
                const int32_t mixRes = static_cast<int32_t>(static_cast<int8_t>(bits.readBits(8u)));

                const uint32_t modeU = bits.readBits(4u);
                const int32_t denShiftU = static_cast<int32_t>(bits.readBits(4u));
                const uint32_t pbFactorU = bits.readBits(3u);
                const int32_t numCoefsU = static_cast<int32_t>(bits.readBits(5u));
                int16_t coefsU[32]{};
                for (int32_t i = 0; i < numCoefsU; ++i) {
                    coefsU[i] = static_cast<int16_t>(bits.readBits(16u));
                }

                const uint32_t modeV = bits.readBits(4u);
                const int32_t denShiftV = static_cast<int32_t>(bits.readBits(4u));
                const uint32_t pbFactorV = bits.readBits(3u);
                const int32_t numCoefsV = static_cast<int32_t>(bits.readBits(5u));
                int16_t coefsV[32]{};
                for (int32_t i = 0; i < numCoefsV; ++i) {
                    coefsV[i] = static_cast<int16_t>(bits.readBits(16u));
                }
                if (bits.overflow()) return false;

                const uint32_t shiftBits = bytesShifted * 8u;
                if (shiftBits > 0u) {
                    for (uint32_t i = 0u; i < numSamples; ++i) {
                        shiftU_[i] = static_cast<uint16_t>(bits.readBits(shiftBits));
                        shiftV_[i] = static_cast<uint16_t>(bits.readBits(shiftBits));
                    }
                    if (bits.overflow()) return false;
                }

                const int32_t chanBits = static_cast<int32_t>(config_.bitDepth) - static_cast<int32_t>(shiftBits) + 1;
                if (chanBits <= 0 || chanBits > 32) return false;

                if (!dynDecomp(bits, config_, pbFactorU, numSamples, chanBits, mixU_.data())) return false;
                unpcBlock(mixU_.data(), predU_.data(), numSamples, coefsU, numCoefsU, chanBits, denShiftU, modeU);

                if (!dynDecomp(bits, config_, pbFactorV, numSamples, chanBits, mixV_.data())) return false;
                unpcBlock(mixV_.data(), predV_.data(), numSamples, coefsV, numCoefsV, chanBits, denShiftV, modeV);

                if (mixRes != 0) {
                    for (uint32_t i = 0u; i < numSamples; ++i) {
                        const int64_t u = predU_[i];
                        const int64_t v = predV_[i];
                        const int32_t l = static_cast<int32_t>(u + v - ((static_cast<int64_t>(mixRes) * v) >> mixBits));
                        const int32_t r = l - static_cast<int32_t>(v);
                        if (shiftBits > 0u) {
                            dstL[i] = signExtendBits(
                                static_cast<int32_t>((static_cast<uint32_t>(l) << shiftBits) | static_cast<uint32_t>(shiftU_[i])),
                                static_cast<int32_t>(config_.bitDepth)
                            );
                            dstR[i] = signExtendBits(
                                static_cast<int32_t>((static_cast<uint32_t>(r) << shiftBits) | static_cast<uint32_t>(shiftV_[i])),
                                static_cast<int32_t>(config_.bitDepth)
                            );
                        } else {
                            dstL[i] = signExtendBits(l, static_cast<int32_t>(config_.bitDepth));
                            dstR[i] = signExtendBits(r, static_cast<int32_t>(config_.bitDepth));
                        }
                    }
                } else {
                    for (uint32_t i = 0u; i < numSamples; ++i) {
                        if (shiftBits > 0u) {
                            dstL[i] = signExtendBits(
                                static_cast<int32_t>((static_cast<uint32_t>(predU_[i]) << shiftBits) | static_cast<uint32_t>(shiftU_[i])),
                                static_cast<int32_t>(config_.bitDepth)
                            );
                            dstR[i] = signExtendBits(
                                static_cast<int32_t>((static_cast<uint32_t>(predV_[i]) << shiftBits) | static_cast<uint32_t>(shiftV_[i])),
                                static_cast<int32_t>(config_.bitDepth)
                            );
                        } else {
                            dstL[i] = signExtendBits(predU_[i], static_cast<int32_t>(config_.bitDepth));
                            dstR[i] = signExtendBits(predV_[i], static_cast<int32_t>(config_.bitDepth));
                        }
                    }
                }
            } else {
                const uint32_t bd = config_.bitDepth;
                for (uint32_t i = 0u; i < numSamples; ++i) {
                    dstL[i] = signExtendBits(static_cast<int32_t>(bits.readBits(bd)), static_cast<int32_t>(bd));
                    dstR[i] = signExtendBits(static_cast<int32_t>(bits.readBits(bd)), static_cast<int32_t>(bd));
                }
                if (bits.overflow()) return false;
            }
            nextChannelOut += 2u;
        } else if (tag == 4u /* ID_DSE */) {
            (void)bits.readBits(4u);
            const uint32_t alignFlag = bits.readBit();
            uint32_t count = bits.readBits(8u);
            if (count == 255u) {
                count += bits.readBits(8u);
            }
            if (alignFlag != 0u) bits.byteAlign();
            bits.skipBits(count * 8u);
            if (bits.overflow()) return false;
        } else if (tag == 6u /* ID_FIL */) {
            uint32_t count = bits.readBits(4u);
            if (count == 15u) {
                count += bits.readBits(8u) - 1u;
            }
            bits.skipBits(count * 8u);
            if (bits.overflow()) return false;
        } else {
            return false;
        }
    }

    if (!gotAudioElement || packetSamples == 0u || nextChannelOut != maxChannels) {
        return false;
    }

    // Apple ALAC channel ordering -> standard Android/WAVE interleaved order
    uint32_t chMap[8]{0u, 1u, 2u, 3u, 4u, 5u, 6u, 7u};
    switch (maxChannels) {
        case 3u: // C, L, R -> L, R, C
            chMap[0] = 1u; chMap[1] = 2u; chMap[2] = 0u;
            break;
        case 4u: // C, L, R, Cs -> L, R, C, Cs
            chMap[0] = 1u; chMap[1] = 2u; chMap[2] = 0u; chMap[3] = 3u;
            break;
        case 5u: // C, L, R, Ls, Rs -> L, R, C, Ls, Rs
            chMap[0] = 1u; chMap[1] = 2u; chMap[2] = 0u; chMap[3] = 3u; chMap[4] = 4u;
            break;
        case 6u: // C, L, R, Ls, Rs, LFE -> FL, FR, FC, LFE, BL, BR
            chMap[0] = 1u; chMap[1] = 2u; chMap[2] = 0u; chMap[3] = 5u; chMap[4] = 3u; chMap[5] = 4u;
            break;
        case 8u: // C, Lc, Rc, L, R, Ls, Rs, LFE -> FL, FR, FC, LFE, BL, BR, SL, SR
            chMap[0] = 3u; chMap[1] = 4u; chMap[2] = 0u; chMap[3] = 7u; chMap[4] = 5u; chMap[5] = 6u; chMap[6] = 1u; chMap[7] = 2u;
            break;
        default:
            break;
    }

    const size_t totalBytes = static_cast<size_t>(packetSamples) * maxChannels * static_cast<size_t>(info_.outputBytesPerSample);
    outPcmBytes.resize(totalBytes);
    uint8_t* dstPtr = outPcmBytes.data();

    if (config_.bitDepth == 16u) {
        for (uint32_t i = 0u; i < packetSamples; ++i) {
            for (uint32_t c = 0u; c < maxChannels; ++c) {
                writeLe16(dstPtr, channelSamples_[chMap[c]][i]);
                dstPtr += 2;
            }
        }
    } else if (config_.bitDepth == 20u) {
        for (uint32_t i = 0u; i < packetSamples; ++i) {
            for (uint32_t c = 0u; c < maxChannels; ++c) {
                // MSB-align 20-bit signed sample into 24-bit container
                const int32_t scaled = static_cast<int32_t>(static_cast<uint32_t>(channelSamples_[chMap[c]][i]) << 4u);
                writeLe24(dstPtr, scaled);
                dstPtr += 3;
            }
        }
    } else if (config_.bitDepth == 24u) {
        for (uint32_t i = 0u; i < packetSamples; ++i) {
            for (uint32_t c = 0u; c < maxChannels; ++c) {
                writeLe24(dstPtr, channelSamples_[chMap[c]][i]);
                dstPtr += 3;
            }
        }
    } else {
        for (uint32_t i = 0u; i < packetSamples; ++i) {
            for (uint32_t c = 0u; c < maxChannels; ++c) {
                writeLe32(dstPtr, channelSamples_[chMap[c]][i]);
                dstPtr += 4;
            }
        }
    }

    if (outFrames) *outFrames = static_cast<int32_t>(packetSamples);
    return true;
}

int32_t CinencciAlacDecoder::readFrames(uint8_t* outBuffer, size_t maxBytes, int64_t* outPtsUs, bool* outEos) {
    if (outEos) *outEos = false;
    if (outPtsUs) *outPtsUs = 0;
    if (!isOpen() || !outBuffer || info_.outputBlockAlign <= 0) return -1;

    const size_t blockAlign = static_cast<size_t>(info_.outputBlockAlign);
    const size_t usableCapacity = maxBytes - (maxBytes % blockAlign);
    if (usableCapacity == 0u) return 0;

    if (outPtsUs) {
        *outPtsUs = (info_.sampleRate > 0)
            ? (currentFrameCursor_ * 1000000LL) / static_cast<int64_t>(info_.sampleRate)
            : 0LL;
    }

    size_t writtenBytes = 0u;
    while (writtenBytes < usableCapacity) {
        if (decodedScratchOffset_ < decodedFrameScratch_.size()) {
            const size_t avail = decodedFrameScratch_.size() - decodedScratchOffset_;
            const size_t toCopy = std::min(avail, usableCapacity - writtenBytes);
            const size_t alignedCopy = toCopy - (toCopy % blockAlign);
            if (alignedCopy == 0u) break;

            std::memcpy(outBuffer + writtenBytes, decodedFrameScratch_.data() + decodedScratchOffset_, alignedCopy);
            writtenBytes += alignedCopy;
            decodedScratchOffset_ += alignedCopy;
            currentFrameCursor_ += static_cast<int64_t>(alignedCopy / blockAlign);

            if (decodedScratchOffset_ >= decodedFrameScratch_.size()) {
                decodedFrameScratch_.clear();
                decodedScratchOffset_ = 0u;
            }
            continue;
        }

        if (currentPacketIndex_ >= packets_.size()) {
            if (outEos) *outEos = true;
            break;
        }

        const PacketEntry& entry = packets_[currentPacketIndex_];
        packetScratch_.resize(static_cast<size_t>(entry.sizeBytes) + 8u, 0u);
        if (!readExactAt(entry.fileOffset, packetScratch_.data(), static_cast<size_t>(entry.sizeBytes))) {
            return -1;
        }
        int32_t decodedFrames = 0;
        if (!decodePacket(packetScratch_.data(), static_cast<size_t>(entry.sizeBytes), decodedFrameScratch_, &decodedFrames)) {
            return -1;
        }
        currentPacketIndex_++;
        decodedScratchOffset_ = 0u;
    }

    if (currentPacketIndex_ >= packets_.size() && decodedScratchOffset_ >= decodedFrameScratch_.size()) {
        if (outEos) *outEos = true;
    }

    return static_cast<int32_t>(writtenBytes);
}

} // namespace cinencci
