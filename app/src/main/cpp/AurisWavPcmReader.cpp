#include "AurisWavPcmReader.h"

#include <algorithm>
#include <cstring>
#include <sys/stat.h>
#include <unistd.h>

namespace auris {

namespace {

inline uint16_t readLe16(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

inline uint32_t readLe32(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

inline uint64_t readLe64(const uint8_t* p) {
    uint64_t v = 0;
    for (int i = 0; i < 8; ++i) {
        v |= static_cast<uint64_t>(p[i]) << (i * 8);
    }
    return v;
}

constexpr uint16_t kWaveFormatPcm = 0x0001;
constexpr uint16_t kWaveFormatIeeeFloat = 0x0003;
constexpr uint16_t kWaveFormatExtensible = 0xFFFE;

// KSDATAFORMAT_SUBTYPE_PCM = 00000001-0000-0010-8000-00aa00389b71
constexpr uint8_t kSubFormatPcmTail[14] = {
    0x00, 0x00, 0x10, 0x00, 0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71
};

inline bool isPcmSubFormatGuid(const uint8_t* guid16, uint16_t* outSubTag) {
    if (!guid16) return false;
    const uint32_t firstDword = readLe32(guid16);
    if (std::memcmp(guid16 + 4, kSubFormatPcmTail, 12) != 0) {
        return false;
    }
    if (firstDword == 1u) {
        *outSubTag = kWaveFormatPcm;
        return true;
    }
    if (firstDword == 3u) {
        *outSubTag = kWaveFormatIeeeFloat;
        return true;
    }
    return false;
}

} // namespace

AurisWavPcmReader::~AurisWavPcmReader() {
    close();
}

void AurisWavPcmReader::close() {
    if (fd_ >= 0) {
        ::close(fd_);
        fd_ = -1;
    }
    baseOffset_ = 0;
    fileLength_ = 0;
    cursorByte_ = 0;
    info_ = WavStreamInfo{};
}

bool AurisWavPcmReader::preadExact(int64_t relOffset, void* dst, size_t byteCount) const {
    if (fd_ < 0 || relOffset < 0 || !dst) return false;
    if (relOffset + static_cast<int64_t>(byteCount) > fileLength_) return false;
    size_t done = 0;
    auto* out = static_cast<uint8_t*>(dst);
    while (done < byteCount) {
        const ssize_t n = ::pread(fd_, out + done, byteCount - done,
                                  static_cast<off_t>(baseOffset_ + relOffset + static_cast<int64_t>(done)));
        if (n <= 0) return false;
        done += static_cast<size_t>(n);
    }
    return true;
}

bool AurisWavPcmReader::openFd(int fd, int64_t baseOffsetBytes, int64_t declaredLengthBytes) {
    close();
    if (fd < 0) return false;

    const int dupFd = ::dup(fd);
    if (dupFd < 0) return false;

    struct stat st {};
    if (::fstat(dupFd, &st) != 0 || st.st_size < 44) {
        ::close(dupFd);
        return false;
    }

    const int64_t physicalSize = static_cast<int64_t>(st.st_size);
    const int64_t safeBase = std::max<int64_t>(0, baseOffsetBytes);
    if (safeBase >= physicalSize) {
        ::close(dupFd);
        return false;
    }
    const int64_t maxAvail = physicalSize - safeBase;
    const int64_t safeLen = (declaredLengthBytes > 0 && declaredLengthBytes <= maxAvail)
                                ? declaredLengthBytes
                                : maxAvail;

    fd_ = dupFd;
    baseOffset_ = safeBase;
    fileLength_ = safeLen;

    if (!parseRiffHeader(safeLen)) {
        close();
        return false;
    }
    cursorByte_ = 0;
    return true;
}

bool AurisWavPcmReader::parseRiffHeader(int64_t totalReadableBytes) {
    if (totalReadableBytes < 44) return false;
    uint8_t riffHdr[12]{};
    if (!preadExact(0, riffHdr, 12)) return false;

    const bool isRiff = std::memcmp(riffHdr, "RIFF", 4) == 0;
    const bool isRf64 = std::memcmp(riffHdr, "RF64", 4) == 0;
    if ((!isRiff && !isRf64) || std::memcmp(riffHdr + 8, "WAVE", 4) != 0) {
        return false;
    }

    bool foundFmt = false;
    bool foundData = false;
    uint64_t rf64DataSize = 0;
    bool hasDs64DataSize = false;

    WavStreamInfo parsed{};
    int64_t offset = 12;

    while (offset + 8 <= totalReadableBytes) {
        uint8_t chunkHdr[8]{};
        if (!preadExact(offset, chunkHdr, 8)) break;

        const uint32_t chunkSize32 = readLe32(chunkHdr + 4);
        const int64_t payloadOffset = offset + 8;

        if (isRf64 && std::memcmp(chunkHdr, "ds64", 4) == 0 && chunkSize32 >= 24 &&
            payloadOffset + 24 <= totalReadableBytes) {
            uint8_t ds64[24]{};
            if (preadExact(payloadOffset, ds64, 24)) {
                rf64DataSize = readLe64(ds64 + 8);
                hasDs64DataSize = true;
            }
        } else if (std::memcmp(chunkHdr, "fmt ", 4) == 0) {
            if (chunkSize32 < 16 || payloadOffset + 16 > totalReadableBytes) {
                return false;
            }
            const size_t readLen = std::min<size_t>(chunkSize32, 64u);
            uint8_t fmtBuf[64]{};
            if (!preadExact(payloadOffset, fmtBuf, readLen)) {
                return false;
            }

            uint16_t audioFormat = readLe16(fmtBuf + 0);
            const uint16_t channels = readLe16(fmtBuf + 2);
            const uint32_t sampleRate = readLe32(fmtBuf + 4);
            const uint16_t blockAlign = readLe16(fmtBuf + 12);
            uint16_t bitsPerSample = readLe16(fmtBuf + 14);

            if (audioFormat == kWaveFormatExtensible && readLen >= 40) {
                const uint16_t validBits = readLe16(fmtBuf + 18);
                uint16_t subTag = 0;
                if (!isPcmSubFormatGuid(fmtBuf + 24, &subTag)) {
                    return false;
                }
                audioFormat = subTag;
                if (validBits == 16 || validBits == 24 || validBits == 32) {
                    // Preserve container bit width when padded (e.g. 24-in-32) via blockAlign,
                    // while validating supported PCM bit depths.
                    if (bitsPerSample != 32 && bitsPerSample != 24 && bitsPerSample != 16) {
                        bitsPerSample = validBits;
                    }
                }
            }

            if (channels == 0 || channels > 8 || sampleRate < 8000 || sampleRate > 768000) {
                return false;
            }

            if (audioFormat == kWaveFormatPcm) {
                if (bitsPerSample != 16 && bitsPerSample != 24 && bitsPerSample != 32) {
                    return false;
                }
                parsed.isFloat = false;
            } else if (audioFormat == kWaveFormatIeeeFloat) {
                if (bitsPerSample != 32) {
                    return false;
                }
                parsed.isFloat = true;
            } else {
                return false;
            }

            const int32_t expectedAlign = static_cast<int32_t>(channels) * (static_cast<int32_t>(bitsPerSample) / 8);
            parsed.sampleRate = static_cast<int32_t>(sampleRate);
            parsed.channelCount = static_cast<int32_t>(channels);
            parsed.bitsPerSample = static_cast<int32_t>(bitsPerSample);
            parsed.blockAlign = blockAlign >= expectedAlign ? static_cast<int32_t>(blockAlign) : expectedAlign;
            foundFmt = true;
        } else if (std::memcmp(chunkHdr, "data", 4) == 0) {
            int64_t declaredDataBytes = static_cast<int64_t>(chunkSize32);
            if (isRf64 && chunkSize32 == 0xFFFFFFFFu && hasDs64DataSize) {
                declaredDataBytes = static_cast<int64_t>(rf64DataSize);
            }
            const int64_t maxRemaining = std::max<int64_t>(0, totalReadableBytes - payloadOffset);
            parsed.dataOffsetBytes = payloadOffset;
            parsed.dataByteLength = std::min(declaredDataBytes, maxRemaining);
            foundData = true;
            break;
        }

        int64_t advanceSize = static_cast<int64_t>(chunkSize32);
        if (advanceSize & 1LL) advanceSize += 1LL;
        const int64_t nextOffset = payloadOffset + advanceSize;
        if (nextOffset <= offset) break;
        offset = nextOffset;
    }

    if (!foundFmt || !foundData || parsed.blockAlign <= 0 || parsed.dataByteLength < parsed.blockAlign) {
        return false;
    }

    parsed.totalFrames = parsed.dataByteLength / parsed.blockAlign;
    parsed.dataByteLength = parsed.totalFrames * parsed.blockAlign;
    parsed.durationUs = (parsed.totalFrames * 1000000LL) / parsed.sampleRate;
    parsed.isValid = parsed.totalFrames > 0;
    info_ = parsed;
    return parsed.isValid;
}

int64_t AurisWavPcmReader::seekUs(int64_t targetUs) {
    if (!isOpen()) return 0;
    const int64_t clampedUs = std::max<int64_t>(0, std::min(targetUs, info_.durationUs));
    const int64_t targetFrame = std::min<int64_t>(
        info_.totalFrames,
        static_cast<int64_t>((clampedUs * info_.sampleRate) / 1000000LL)
    );
    cursorByte_ = targetFrame * info_.blockAlign;
    return (targetFrame * 1000000LL) / info_.sampleRate;
}

int64_t AurisWavPcmReader::currentPositionUs() const {
    if (!isOpen() || info_.blockAlign <= 0 || info_.sampleRate <= 0) return 0;
    const int64_t curFrame = cursorByte_ / info_.blockAlign;
    return (curFrame * 1000000LL) / info_.sampleRate;
}

int32_t AurisWavPcmReader::readFrames(uint8_t* dst, size_t maxBytes, int64_t* outPtsUs, bool* outEos) {
    if (outEos) *outEos = false;
    if (!isOpen() || !dst || maxBytes == 0 || info_.blockAlign <= 0) {
        if (outEos) *outEos = true;
        return 0;
    }

    if (cursorByte_ >= info_.dataByteLength) {
        if (outPtsUs) *outPtsUs = info_.durationUs;
        if (outEos) *outEos = true;
        return 0;
    }

    const int64_t remaining = info_.dataByteLength - cursorByte_;
    size_t wantBytes = static_cast<size_t>(std::min<int64_t>(remaining, static_cast<int64_t>(maxBytes)));
    wantBytes -= (wantBytes % static_cast<size_t>(info_.blockAlign));
    if (wantBytes == 0) {
        if (outPtsUs) *outPtsUs = info_.durationUs;
        if (outEos) *outEos = true;
        return 0;
    }

    if (outPtsUs) {
        *outPtsUs = currentPositionUs();
    }

    size_t done = 0;
    const int64_t absStart = baseOffset_ + info_.dataOffsetBytes + cursorByte_;
    while (done < wantBytes) {
        const ssize_t n = ::pread(fd_, dst + done, wantBytes - done,
                                  static_cast<off_t>(absStart + static_cast<int64_t>(done)));
        if (n < 0) {
            return -1;
        }
        if (n == 0) {
            break;
        }
        done += static_cast<size_t>(n);
    }

    done -= (done % static_cast<size_t>(info_.blockAlign));
    cursorByte_ += static_cast<int64_t>(done);
    if (outEos && cursorByte_ >= info_.dataByteLength) {
        *outEos = true;
    }
    return static_cast<int32_t>(done);
}

} // namespace auris
