#include "CinencciFlacDecoder.h"

#include <algorithm>
#include <cstring>
#include <sys/stat.h>
#include <unistd.h>

namespace cinencci {

namespace {

uint16_t readBe16(const uint8_t* p) {
    return static_cast<uint16_t>((static_cast<uint16_t>(p[0]) << 8) |
                                 static_cast<uint16_t>(p[1]));
}

uint32_t readBe24(const uint8_t* p) {
    return (static_cast<uint32_t>(p[0]) << 16) |
           (static_cast<uint32_t>(p[1]) << 8) |
           static_cast<uint32_t>(p[2]);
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

inline int64_t signExtend64(uint64_t raw, uint32_t bits) {
    if (bits == 0 || bits > 64) return 0;
    if (bits == 64) return static_cast<int64_t>(raw);
    const uint64_t signBit = 1ULL << (bits - 1);
    const uint64_t mask = (1ULL << bits) - 1ULL;
    const uint64_t masked = raw & mask;
    if ((masked & signBit) != 0) {
        return static_cast<int64_t>(masked | (~mask));
    }
    return static_cast<int64_t>(masked);
}

inline int64_t mulDiv64(int64_t a, int64_t b, int64_t c) {
    if (a <= 0 || b <= 0 || c <= 0) return 0;
    const int64_t q = a / c;
    const int64_t r = a % c;
    return q * b + (r * b) / c;
}

constexpr uint8_t kCrc8Table[256] = {
    0x00, 0x07, 0x0E, 0x09, 0x1C, 0x1B, 0x12, 0x15, 0x38, 0x3F, 0x36, 0x31, 0x24, 0x23, 0x2A, 0x2D,
    0x70, 0x77, 0x7E, 0x79, 0x6C, 0x6B, 0x62, 0x65, 0x48, 0x4F, 0x46, 0x41, 0x54, 0x53, 0x5A, 0x5D,
    0xE0, 0xE7, 0xEE, 0xE9, 0xFC, 0xFB, 0xF2, 0xF5, 0xD8, 0xDF, 0xD6, 0xD1, 0xC4, 0xC3, 0xCA, 0xCD,
    0x90, 0x97, 0x9E, 0x99, 0x8C, 0x8B, 0x82, 0x85, 0xA8, 0xAF, 0xA6, 0xA1, 0xB4, 0xB3, 0xBA, 0xBD,
    0xC7, 0xC0, 0xC9, 0xCE, 0xDB, 0xDC, 0xD5, 0xD2, 0xFF, 0xF8, 0xF1, 0xF6, 0xE3, 0xE4, 0xED, 0xEA,
    0xB7, 0xB0, 0xB9, 0xBE, 0xAB, 0xAC, 0xA5, 0xA2, 0x8F, 0x88, 0x81, 0x86, 0x93, 0x94, 0x9D, 0x9A,
    0x27, 0x20, 0x29, 0x2E, 0x3B, 0x3C, 0x35, 0x32, 0x1F, 0x18, 0x11, 0x16, 0x03, 0x04, 0x0D, 0x0A,
    0x57, 0x50, 0x59, 0x5E, 0x4B, 0x4C, 0x45, 0x42, 0x6F, 0x68, 0x61, 0x66, 0x73, 0x74, 0x7D, 0x7A,
    0x89, 0x8E, 0x87, 0x80, 0x95, 0x92, 0x9B, 0x9C, 0xB1, 0xB6, 0xBF, 0xB8, 0xAD, 0xAA, 0xA3, 0xA4,
    0xF9, 0xFE, 0xF7, 0xF0, 0xE5, 0xE2, 0xEB, 0xEC, 0xC1, 0xC6, 0xCF, 0xC8, 0xDD, 0xDA, 0xD3, 0xD4,
    0x69, 0x6E, 0x67, 0x60, 0x75, 0x72, 0x7B, 0x7C, 0x51, 0x56, 0x5F, 0x58, 0x4D, 0x4A, 0x43, 0x44,
    0x19, 0x1E, 0x17, 0x10, 0x05, 0x02, 0x0B, 0x0C, 0x21, 0x26, 0x2F, 0x28, 0x3D, 0x3A, 0x33, 0x34,
    0x4E, 0x49, 0x40, 0x47, 0x52, 0x55, 0x5C, 0x5B, 0x76, 0x71, 0x78, 0x7F, 0x6A, 0x6D, 0x64, 0x63,
    0x3E, 0x39, 0x30, 0x37, 0x22, 0x25, 0x2C, 0x2B, 0x06, 0x01, 0x08, 0x0F, 0x1A, 0x1D, 0x14, 0x13,
    0xAE, 0xA9, 0xA0, 0xA7, 0xB2, 0xB5, 0xBC, 0xBB, 0x96, 0x91, 0x98, 0x9F, 0x8A, 0x8D, 0x84, 0x83,
    0xDE, 0xD9, 0xD0, 0xD7, 0xC2, 0xC5, 0xCC, 0xCB, 0xE6, 0xE1, 0xE8, 0xEF, 0xFA, 0xFD, 0xF4, 0xF3
};

} // namespace

CinencciFlacDecoder::~CinencciFlacDecoder() {
    close();
}

void CinencciFlacDecoder::close() {
    if (ownedFd_ >= 0) {
        ::close(ownedFd_);
        ownedFd_ = -1;
    }
    streamBaseOffset_ = 0;
    streamEndOffset_ = 0;
    audioStartOffset_ = 0;
    info_ = FlacStreamInfo{};
    seekTable_.clear();
    ioBuffer_.clear();
    ioBufFileStart_ = 0;
    ioBufLen_ = 0;
    ioBufCursor_ = 0;
    bitAccum_ = 0;
    bitsInAccum_ = 0;
    currentSampleCursor_ = 0;
    eofReached_ = false;
    for (auto& ch : channelSamples_) {
        ch.clear();
    }
    lpcCoeffs_.clear();
    decodedScratch_.clear();
    decodedScratchOffset_ = 0;
}

bool CinencciFlacDecoder::openFd(int fd, int64_t offsetBytes, int64_t lengthBytes) {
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
    if (safeEnd <= safeBase + 42) {
        ::close(dupFd);
        return false;
    }

    ownedFd_ = dupFd;
    streamBaseOffset_ = safeBase;
    streamEndOffset_ = safeEnd;
    ioBuffer_.resize(kIoBufferSize);
    lpcCoeffs_.resize(32, 0);

    if (!parseContainerHeaders()) {
        close();
        return false;
    }

    resetReader(static_cast<uint64_t>(audioStartOffset_));
    currentSampleCursor_ = 0;
    eofReached_ = false;
    return true;
}

uint8_t CinencciFlacDecoder::updateCrc8(uint8_t crc, uint8_t byte) {
    return kCrc8Table[crc ^ byte];
}

bool CinencciFlacDecoder::fillIoBuffer(uint64_t absOffset) {
    if (ownedFd_ < 0 || static_cast<int64_t>(absOffset) >= streamEndOffset_) {
        ioBufFileStart_ = absOffset;
        ioBufLen_ = 0;
        ioBufCursor_ = 0;
        return false;
    }
    const size_t avail = static_cast<size_t>(
        std::min<int64_t>(static_cast<int64_t>(kIoBufferSize), streamEndOffset_ - static_cast<int64_t>(absOffset))
    );
    size_t totalRead = 0;
    while (totalRead < avail) {
        const ssize_t n = ::pread(
            ownedFd_,
            ioBuffer_.data() + totalRead,
            avail - totalRead,
            static_cast<off_t>(absOffset + totalRead)
        );
        if (n <= 0) break;
        totalRead += static_cast<size_t>(n);
    }
    ioBufFileStart_ = absOffset;
    ioBufLen_ = totalRead;
    ioBufCursor_ = 0;
    return totalRead > 0;
}

void CinencciFlacDecoder::resetReader(uint64_t absOffset) {
    bitAccum_ = 0;
    bitsInAccum_ = 0;
    decodedScratch_.clear();
    decodedScratchOffset_ = 0;
    fillIoBuffer(absOffset);
}

uint64_t CinencciFlacDecoder::currentStreamBytePos() const {
    return ioBufFileStart_ + static_cast<uint64_t>(ioBufCursor_) - (bitsInAccum_ / 8U);
}

bool CinencciFlacDecoder::ensureBytes(size_t needed) {
    if (ioBufCursor_ + needed <= ioBufLen_) return true;
    const uint64_t curAbs = ioBufFileStart_ + static_cast<uint64_t>(ioBufCursor_);
    if (!fillIoBuffer(curAbs)) return false;
    return ioBufLen_ >= needed;
}

bool CinencciFlacDecoder::peekByteAt(size_t offsetFromCursor, uint8_t& outByte) {
    if (!ensureBytes(offsetFromCursor + 1)) return false;
    outByte = ioBuffer_[ioBufCursor_ + offsetFromCursor];
    return true;
}

bool CinencciFlacDecoder::readByte(uint8_t& outByte) {
    if (ioBufCursor_ >= ioBufLen_) {
        if (!fillIoBuffer(ioBufFileStart_ + static_cast<uint64_t>(ioBufCursor_))) {
            return false;
        }
    }
    outByte = ioBuffer_[ioBufCursor_++];
    return true;
}

bool CinencciFlacDecoder::readBytes(uint8_t* dst, size_t len) {
    size_t copied = 0;
    while (copied < len) {
        if (ioBufCursor_ >= ioBufLen_) {
            if (!fillIoBuffer(ioBufFileStart_ + static_cast<uint64_t>(ioBufCursor_))) {
                return false;
            }
        }
        const size_t chunk = std::min(len - copied, ioBufLen_ - ioBufCursor_);
        std::memcpy(dst + copied, ioBuffer_.data() + ioBufCursor_, chunk);
        ioBufCursor_ += chunk;
        copied += chunk;
    }
    return true;
}

void CinencciFlacDecoder::alignToByte() {
    const uint32_t discard = bitsInAccum_ & 7U;
    if (discard > 0) {
        bitsInAccum_ -= discard;
        if (bitsInAccum_ == 0) {
            bitAccum_ = 0;
        } else {
            bitAccum_ &= ((1ULL << bitsInAccum_) - 1ULL);
        }
    }
}

bool CinencciFlacDecoder::readBits(uint32_t count, uint64_t& outVal) {
    if (count == 0) {
        outVal = 0;
        return true;
    }
    if (count > 56) {
        const uint32_t hiCount = count - 32U;
        uint64_t hi = 0;
        uint64_t lo = 0;
        if (!readBits(hiCount, hi) || !readBits(32U, lo)) return false;
        outVal = (hi << 32) | lo;
        return true;
    }
    while (bitsInAccum_ < count) {
        uint8_t b = 0;
        if (!readByte(b)) return false;
        bitAccum_ = (bitAccum_ << 8) | static_cast<uint64_t>(b);
        bitsInAccum_ += 8U;
    }
    const uint32_t shift = bitsInAccum_ - count;
    outVal = (bitAccum_ >> shift) & ((count == 64U) ? ~0ULL : ((1ULL << count) - 1ULL));
    bitsInAccum_ = shift;
    if (bitsInAccum_ == 0) {
        bitAccum_ = 0;
    } else {
        bitAccum_ &= ((1ULL << bitsInAccum_) - 1ULL);
    }
    return true;
}

bool CinencciFlacDecoder::readSignedBits(uint32_t count, int64_t& outVal) {
    uint64_t raw = 0;
    if (!readBits(count, raw)) return false;
    outVal = signExtend64(raw, count);
    return true;
}

bool CinencciFlacDecoder::readUnaryZeros(uint32_t& outCount) {
    uint32_t zeros = 0;
    while (true) {
        if (bitsInAccum_ == 0) {
            uint8_t b = 0;
            if (!readByte(b)) return false;
            if (b == 0) {
                zeros += 8U;
                continue;
            }
            bitAccum_ = b;
            bitsInAccum_ = 8U;
        }
        // Check highest bits currently held in accumulator
        const uint32_t topIdx = bitsInAccum_ - 1U;
        if (((bitAccum_ >> topIdx) & 1ULL) != 0ULL) {
            bitsInAccum_--;
            bitAccum_ &= (bitsInAccum_ == 0) ? 0ULL : ((1ULL << bitsInAccum_) - 1ULL);
            outCount = zeros;
            return true;
        }
        zeros++;
        bitsInAccum_--;
        bitAccum_ &= (bitsInAccum_ == 0) ? 0ULL : ((1ULL << bitsInAccum_) - 1ULL);
    }
}

bool CinencciFlacDecoder::parseContainerHeaders() {
    resetReader(static_cast<uint64_t>(streamBaseOffset_));

    uint8_t probe[10]{};
    if (!readBytes(probe, 4)) return false;

    int64_t pos = streamBaseOffset_;
    if (probe[0] == 'I' && probe[1] == 'D' && probe[2] == '3') {
        if (!readBytes(probe + 4, 6)) return false;
        const uint32_t tagSize =
            ((static_cast<uint32_t>(probe[6]) & 0x7FU) << 21) |
            ((static_cast<uint32_t>(probe[7]) & 0x7FU) << 14) |
            ((static_cast<uint32_t>(probe[8]) & 0x7FU) << 7) |
            (static_cast<uint32_t>(probe[9]) & 0x7FU);
        const uint32_t footer = ((probe[5] & 0x10U) != 0) ? 10U : 0U;
        pos += 10LL + static_cast<int64_t>(tagSize) + static_cast<int64_t>(footer);
        if (pos + 42 > streamEndOffset_) return false;
        resetReader(static_cast<uint64_t>(pos));
        if (!readBytes(probe, 4)) return false;
    }

    if (std::memcmp(probe, "fLaC", 4) != 0) {
        return false;
    }
    pos += 4;

    bool gotStreamInfo = false;
    bool isLast = false;
    while (!isLast && pos + 4 <= streamEndOffset_) {
        uint8_t blkHdr[4]{};
        if (!readBytes(blkHdr, 4)) return false;
        isLast = (blkHdr[0] & 0x80U) != 0;
        const uint8_t blockType = blkHdr[0] & 0x7FU;
        const uint32_t blockLen = readBe24(blkHdr + 1);
        pos += 4;
        if (pos + static_cast<int64_t>(blockLen) > streamEndOffset_) return false;

        if (blockType == 0 && blockLen >= 34) {
            uint8_t si[34]{};
            if (!readBytes(si, 34)) return false;
            if (blockLen > 34) {
                pos += static_cast<int64_t>(blockLen);
                resetReader(static_cast<uint64_t>(pos));
            } else {
                pos += 34;
            }
            info_.minBlockSize = static_cast<int32_t>(readBe16(si));
            info_.maxBlockSize = static_cast<int32_t>(readBe16(si + 2));
            const uint64_t packed = readBe64(si + 10);
            info_.sampleRate = static_cast<int32_t>((packed >> 44) & 0xFFFFFULL);
            info_.channelCount = static_cast<int32_t>(((packed >> 41) & 0x7ULL) + 1ULL);
            info_.bitsPerSample = static_cast<int32_t>(((packed >> 36) & 0x1FULL) + 1ULL);
            info_.totalSamples = static_cast<int64_t>(packed & 0xFFFFFFFFFULL);

            if (info_.sampleRate <= 0 || info_.channelCount <= 0 || info_.channelCount > 8 ||
                info_.bitsPerSample < 4 || info_.bitsPerSample > 32) {
                return false;
            }
            if (info_.bitsPerSample <= 16) {
                info_.outputBytesPerSample = 2;
            } else if (info_.bitsPerSample <= 24) {
                info_.outputBytesPerSample = 3;
            } else {
                info_.outputBytesPerSample = 4;
            }
            info_.outputBlockAlign = info_.outputBytesPerSample * info_.channelCount;
            info_.durationUs = (info_.totalSamples > 0)
                ? mulDiv64(info_.totalSamples, 1000000LL, info_.sampleRate)
                : 0LL;
            gotStreamInfo = true;
        } else if (blockType == 3 && blockLen >= 18) {
            const uint32_t pointCount = blockLen / 18U;
            seekTable_.reserve(pointCount);
            uint8_t sp[18]{};
            for (uint32_t i = 0; i < pointCount; ++i) {
                if (!readBytes(sp, 18)) return false;
                const uint64_t sampleNum = readBe64(sp);
                if (sampleNum != 0xFFFFFFFFFFFFFFFFULL) {
                    SeekPoint pt;
                    pt.sampleNumber = sampleNum;
                    pt.streamOffset = readBe64(sp + 8);
                    pt.frameSamples = readBe16(sp + 16);
                    seekTable_.push_back(pt);
                }
            }
            pos += static_cast<int64_t>(blockLen);
            if (blockLen % 18U != 0) {
                resetReader(static_cast<uint64_t>(pos));
            }
        } else {
            pos += static_cast<int64_t>(blockLen);
            resetReader(static_cast<uint64_t>(pos));
        }
    }

    if (!gotStreamInfo) return false;
    audioStartOffset_ = pos;
    for (int ch = 0; ch < info_.channelCount; ++ch) {
        channelSamples_[ch].reserve(static_cast<size_t>(std::max(4096, info_.maxBlockSize)));
    }
    return true;
}

bool CinencciFlacDecoder::parseFrameHeader(FrameHeader& outHeader) {
    outHeader = FrameHeader{};
    alignToByte();

    uint8_t hdrBytes[16]{};
    if (!readBytes(hdrBytes, 4)) return false;

    if (hdrBytes[0] != 0xFF || (hdrBytes[1] & 0xFCU) != 0xF8U) {
        return false;
    }
    if ((hdrBytes[3] & 0x01U) != 0) {
        return false; // Reserved bit must be 0
    }

    outHeader.variableBlockSize = (hdrBytes[1] & 0x01U) != 0;
    const uint32_t bsCode = (hdrBytes[2] >> 4) & 0x0FU;
    const uint32_t srCode = hdrBytes[2] & 0x0FU;
    const uint32_t chCode = (hdrBytes[3] >> 4) & 0x0FU;
    const uint32_t ssCode = (hdrBytes[3] >> 1) & 0x07U;

    uint8_t crc = 0;
    for (size_t i = 0; i < 4; ++i) crc = updateCrc8(crc, hdrBytes[i]);

    // UTF-8 coded frame or sample number (1..7 bytes)
    uint8_t firstUtf = 0;
    if (!readByte(firstUtf)) return false;
    crc = updateCrc8(crc, firstUtf);

    uint64_t utfVal = 0;
    uint32_t extraBytes = 0;
    if ((firstUtf & 0x80U) == 0) {
        utfVal = firstUtf;
        extraBytes = 0;
    } else if ((firstUtf & 0xE0U) == 0xC0U) {
        utfVal = firstUtf & 0x1FU;
        extraBytes = 1;
    } else if ((firstUtf & 0xF0U) == 0xE0U) {
        utfVal = firstUtf & 0x0FU;
        extraBytes = 2;
    } else if ((firstUtf & 0xF8U) == 0xF0U) {
        utfVal = firstUtf & 0x07U;
        extraBytes = 3;
    } else if ((firstUtf & 0xFCU) == 0xF8U) {
        utfVal = firstUtf & 0x03U;
        extraBytes = 4;
    } else if ((firstUtf & 0xFEU) == 0xFCU) {
        utfVal = firstUtf & 0x01U;
        extraBytes = 5;
    } else if (firstUtf == 0xFEU) {
        utfVal = 0;
        extraBytes = 6;
    } else {
        return false;
    }

    for (uint32_t i = 0; i < extraBytes; ++i) {
        uint8_t cont = 0;
        if (!readByte(cont)) return false;
        if ((cont & 0xC0U) != 0x80U) return false;
        crc = updateCrc8(crc, cont);
        utfVal = (utfVal << 6) | static_cast<uint64_t>(cont & 0x3FU);
    }

    // Block size resolution
    int32_t blockSize = 0;
    if (bsCode == 0) {
        return false;
    } else if (bsCode == 1) {
        blockSize = 192;
    } else if (bsCode >= 2 && bsCode <= 5) {
        blockSize = 576 << (bsCode - 2);
    } else if (bsCode == 6) {
        uint8_t b = 0;
        if (!readByte(b)) return false;
        crc = updateCrc8(crc, b);
        blockSize = static_cast<int32_t>(b) + 1;
    } else if (bsCode == 7) {
        uint8_t b[2]{};
        if (!readBytes(b, 2)) return false;
        crc = updateCrc8(crc, b[0]);
        crc = updateCrc8(crc, b[1]);
        blockSize = static_cast<int32_t>(readBe16(b)) + 1;
    } else {
        blockSize = 256 << (bsCode - 8);
    }

    // Sample rate resolution
    int32_t sampleRate = 0;
    switch (srCode) {
        case 0: sampleRate = info_.sampleRate; break;
        case 1: sampleRate = 88200; break;
        case 2: sampleRate = 176400; break;
        case 3: sampleRate = 192000; break;
        case 4: sampleRate = 8000; break;
        case 5: sampleRate = 16000; break;
        case 6: sampleRate = 22050; break;
        case 7: sampleRate = 24000; break;
        case 8: sampleRate = 32000; break;
        case 9: sampleRate = 44100; break;
        case 10: sampleRate = 48000; break;
        case 11: sampleRate = 96000; break;
        case 12: {
            uint8_t b = 0;
            if (!readByte(b)) return false;
            crc = updateCrc8(crc, b);
            sampleRate = static_cast<int32_t>(b) * 1000;
            break;
        }
        case 13: {
            uint8_t b[2]{};
            if (!readBytes(b, 2)) return false;
            crc = updateCrc8(crc, b[0]);
            crc = updateCrc8(crc, b[1]);
            sampleRate = static_cast<int32_t>(readBe16(b));
            break;
        }
        case 14: {
            uint8_t b[2]{};
            if (!readBytes(b, 2)) return false;
            crc = updateCrc8(crc, b[0]);
            crc = updateCrc8(crc, b[1]);
            sampleRate = static_cast<int32_t>(readBe16(b)) * 10;
            break;
        }
        default:
            return false;
    }

    int32_t channels = 0;
    if (chCode <= 7) {
        channels = static_cast<int32_t>(chCode) + 1;
    } else if (chCode <= 10) {
        channels = 2;
    } else {
        return false;
    }

    int32_t bps = 0;
    switch (ssCode) {
        case 0: bps = info_.bitsPerSample; break;
        case 1: bps = 8; break;
        case 2: bps = 12; break;
        case 4: bps = 16; break;
        case 5: bps = 20; break;
        case 6: bps = 24; break;
        case 7: bps = 32; break;
        default: return false;
    }

    uint8_t expectedCrc = 0;
    if (!readByte(expectedCrc)) return false;
    if (crc != expectedCrc) {
        return false;
    }

    if (blockSize <= 0 || blockSize > 65535 || sampleRate <= 0 || channels <= 0 || channels > 8) {
        return false;
    }

    outHeader.valid = true;
    outHeader.blockSize = blockSize;
    outHeader.sampleRate = sampleRate;
    outHeader.channelCount = channels;
    outHeader.channelAssignment = static_cast<int32_t>(chCode);
    outHeader.bitsPerSample = bps;
    if (outHeader.variableBlockSize) {
        outHeader.firstSampleIndex = utfVal;
    } else {
        const uint64_t nominalBs = static_cast<uint64_t>(
            (info_.minBlockSize > 0 && info_.minBlockSize == info_.maxBlockSize) ? info_.minBlockSize : blockSize
        );
        outHeader.firstSampleIndex = utfVal * nominalBs;
    }
    return true;
}

bool CinencciFlacDecoder::resyncToNextFrame() {
    alignToByte();
    uint64_t scanPos = currentStreamBytePos();
    while (static_cast<int64_t>(scanPos) + 6 < streamEndOffset_) {
        resetReader(scanPos);
        uint8_t b0 = 0;
        uint8_t b1 = 0;
        if (!peekByteAt(0, b0) || !peekByteAt(1, b1)) break;
        if (b0 == 0xFF && (b1 & 0xFCU) == 0xF8U) {
            return true;
        }
        scanPos++;
    }
    return false;
}

bool CinencciFlacDecoder::decodeResidual(
    int32_t blockSize,
    int32_t predictorOrder,
    std::vector<int64_t>& outSamples
) {
    uint64_t method = 0;
    uint64_t partOrder = 0;
    if (!readBits(2, method) || !readBits(4, partOrder)) return false;
    if (method > 1U) return false;

    const int32_t numParts = 1 << static_cast<int32_t>(partOrder);
    if (numParts <= 0 || (blockSize % numParts) != 0) return false;
    const int32_t partSamples = blockSize >> static_cast<int32_t>(partOrder);
    if (partSamples < predictorOrder) return false;

    const uint32_t paramBits = (method == 0U) ? 4U : 5U;
    const uint64_t escapeVal = (1ULL << paramBits) - 1ULL;

    int32_t outIdx = predictorOrder;
    for (int32_t p = 0; p < numParts; ++p) {
        const int32_t count = (p == 0) ? (partSamples - predictorOrder) : partSamples;
        uint64_t param = 0;
        if (!readBits(paramBits, param)) return false;

        if (param == escapeVal) {
            uint64_t rawBits = 0;
            if (!readBits(5, rawBits)) return false;
            if (rawBits == 0) {
                for (int32_t i = 0; i < count; ++i) {
                    outSamples[outIdx++] = 0;
                }
            } else {
                for (int32_t i = 0; i < count; ++i) {
                    int64_t s = 0;
                    if (!readSignedBits(static_cast<uint32_t>(rawBits), s)) return false;
                    outSamples[outIdx++] = s;
                }
            }
        } else {
            const uint32_t k = static_cast<uint32_t>(param);
            for (int32_t i = 0; i < count; ++i) {
                uint32_t q = 0;
                if (!readUnaryZeros(q)) return false;
                uint64_t r = 0;
                if (!readBits(k, r)) return false;
                const uint64_t u = (static_cast<uint64_t>(q) << k) | r;
                outSamples[outIdx++] = (u & 1ULL)
                    ? -static_cast<int64_t>((u >> 1) + 1ULL)
                    : static_cast<int64_t>(u >> 1);
            }
        }
    }
    return true;
}

bool CinencciFlacDecoder::decodeSubframe(
    int32_t channelIdx,
    int32_t blockSize,
    int32_t bps,
    std::vector<int64_t>& outSamples
) {
    (void)channelIdx;
    outSamples.resize(static_cast<size_t>(blockSize));

    uint64_t subHdr = 0;
    if (!readBits(8, subHdr)) return false;
    if ((subHdr & 0x80ULL) != 0) return false; // Zero padding bit check

    const uint32_t type = static_cast<uint32_t>((subHdr >> 1) & 0x3FULL);
    const bool hasWasted = (subHdr & 0x01ULL) != 0;
    uint32_t wastedBits = 0;
    if (hasWasted) {
        uint32_t z = 0;
        if (!readUnaryZeros(z)) return false;
        wastedBits = z + 1U;
    }

    const int32_t subBps = bps - static_cast<int32_t>(wastedBits);
    if (subBps <= 0 || subBps > 33) return false;

    if (type == 0U) {
        // CONSTANT
        int64_t val = 0;
        if (!readSignedBits(static_cast<uint32_t>(subBps), val)) return false;
        std::fill(outSamples.begin(), outSamples.end(), val);
    } else if (type == 1U) {
        // VERBATIM
        for (int32_t i = 0; i < blockSize; ++i) {
            int64_t val = 0;
            if (!readSignedBits(static_cast<uint32_t>(subBps), val)) return false;
            outSamples[i] = val;
        }
    } else if (type >= 8U && type <= 12U) {
        // FIXED
        const int32_t order = static_cast<int32_t>(type - 8U);
        if (order > blockSize) return false;
        for (int32_t i = 0; i < order; ++i) {
            if (!readSignedBits(static_cast<uint32_t>(subBps), outSamples[i])) return false;
        }
        if (!decodeResidual(blockSize, order, outSamples)) return false;
        switch (order) {
            case 0:
                break;
            case 1:
                for (int32_t i = 1; i < blockSize; ++i) {
                    outSamples[i] += outSamples[i - 1];
                }
                break;
            case 2:
                for (int32_t i = 2; i < blockSize; ++i) {
                    outSamples[i] += 2LL * outSamples[i - 1] - outSamples[i - 2];
                }
                break;
            case 3:
                for (int32_t i = 3; i < blockSize; ++i) {
                    outSamples[i] += 3LL * outSamples[i - 1] - 3LL * outSamples[i - 2] + outSamples[i - 3];
                }
                break;
            case 4:
                for (int32_t i = 4; i < blockSize; ++i) {
                    outSamples[i] += 4LL * outSamples[i - 1] - 6LL * outSamples[i - 2] +
                                     4LL * outSamples[i - 3] - outSamples[i - 4];
                }
                break;
            default:
                return false;
        }
    } else if (type >= 32U && type <= 63U) {
        // LPC
        const int32_t order = static_cast<int32_t>((type & 0x1FU) + 1U);
        if (order > blockSize) return false;
        for (int32_t i = 0; i < order; ++i) {
            if (!readSignedBits(static_cast<uint32_t>(subBps), outSamples[i])) return false;
        }
        uint64_t precRaw = 0;
        if (!readBits(4, precRaw)) return false;
        if (precRaw == 15ULL) return false;
        const uint32_t qlpPrec = static_cast<uint32_t>(precRaw) + 1U;

        int64_t qlpShift = 0;
        if (!readSignedBits(5, qlpShift)) return false;
        if (qlpShift < 0) return false;

        for (int32_t i = 0; i < order; ++i) {
            if (!readSignedBits(qlpPrec, lpcCoeffs_[i])) return false;
        }
        if (!decodeResidual(blockSize, order, outSamples)) return false;

        for (int32_t i = order; i < blockSize; ++i) {
            int64_t sum = 0;
            for (int32_t j = 0; j < order; ++j) {
                sum += lpcCoeffs_[j] * outSamples[i - 1 - j];
            }
            outSamples[i] += (sum >> qlpShift);
        }
    } else {
        return false;
    }

    if (wastedBits > 0) {
        for (int32_t i = 0; i < blockSize; ++i) {
            outSamples[i] = static_cast<int64_t>(static_cast<uint64_t>(outSamples[i]) << wastedBits);
        }
    }
    return true;
}

bool CinencciFlacDecoder::decodeNextFrameToScratch() {
    if (eofReached_) return false;

    const uint64_t frameStartPos = currentStreamBytePos();
    if (static_cast<int64_t>(frameStartPos) >= streamEndOffset_) {
        eofReached_ = true;
        return false;
    }

    FrameHeader hdr{};
    if (!parseFrameHeader(hdr)) {
        // Attempt bounded sync recovery (useful after seeks or minor ID3/container anomalies)
        resetReader(frameStartPos + 1ULL);
        bool recovered = false;
        for (int attempt = 0; attempt < 16384; ++attempt) {
            if (!resyncToNextFrame()) break;
            const uint64_t candidatePos = currentStreamBytePos();
            if (parseFrameHeader(hdr)) {
                recovered = true;
                break;
            }
            resetReader(candidatePos + 1ULL);
        }
        if (!recovered) {
            eofReached_ = true;
            return false;
        }
    }

    for (int32_t ch = 0; ch < hdr.channelCount; ++ch) {
        int32_t chBps = hdr.bitsPerSample;
        if ((hdr.channelAssignment == 8 || hdr.channelAssignment == 10) && ch == 1) {
            chBps += 1;
        } else if (hdr.channelAssignment == 9 && ch == 0) {
            chBps += 1;
        }
        if (!decodeSubframe(ch, hdr.blockSize, chBps, channelSamples_[ch])) {
            return false;
        }
    }

    // Consume 16-bit frame CRC footer
    alignToByte();
    uint8_t crc16Bytes[2]{};
    if (!readBytes(crc16Bytes, 2)) {
        // Ignore truncated trailing footer if all samples decoded
    }

    // Channel decorrelation for stereo assignments 8, 9, 10
    if (hdr.channelCount == 2) {
        auto& ch0 = channelSamples_[0];
        auto& ch1 = channelSamples_[1];
        if (hdr.channelAssignment == 8) {
            // Left-Side -> Right = Left - Side
            for (int32_t i = 0; i < hdr.blockSize; ++i) {
                ch1[i] = ch0[i] - ch1[i];
            }
        } else if (hdr.channelAssignment == 9) {
            // Right-Side -> Left = Side + Right
            for (int32_t i = 0; i < hdr.blockSize; ++i) {
                ch0[i] = ch0[i] + ch1[i];
            }
        } else if (hdr.channelAssignment == 10) {
            // Mid-Side -> L = (M*2 + (S&1) + S) >> 1, R = (M*2 + (S&1) - S) >> 1
            for (int32_t i = 0; i < hdr.blockSize; ++i) {
                const int64_t side = ch1[i];
                const int64_t midDoubled = static_cast<int64_t>(
                    (static_cast<uint64_t>(ch0[i]) << 1) | (static_cast<uint64_t>(side) & 1ULL)
                );
                ch0[i] = (midDoubled + side) >> 1;
                ch1[i] = (midDoubled - side) >> 1;
            }
        }
    }

    const int32_t outBps = info_.outputBytesPerSample;
    const int32_t outChannels = info_.channelCount;
    const int32_t shiftUp = std::max(0, (outBps * 8) - hdr.bitsPerSample);
    const size_t totalBytes = static_cast<size_t>(hdr.blockSize) * static_cast<size_t>(outChannels) * static_cast<size_t>(outBps);
    decodedScratch_.resize(totalBytes);
    decodedScratchOffset_ = 0;

    uint8_t* dst = decodedScratch_.data();
    const int32_t srcChannels = hdr.channelCount;
    for (int32_t i = 0; i < hdr.blockSize; ++i) {
        for (int32_t ch = 0; ch < outChannels; ++ch) {
            const int64_t raw = (ch < srcChannels) ? channelSamples_[ch][i] : 0;
            const uint32_t u = static_cast<uint32_t>(static_cast<uint64_t>(raw) << shiftUp);
            if (outBps == 2) {
                const int16_t s16 = static_cast<int16_t>(std::clamp<int64_t>(static_cast<int32_t>(u), -32768, 32767));
                dst[0] = static_cast<uint8_t>(s16 & 0xFF);
                dst[1] = static_cast<uint8_t>((s16 >> 8) & 0xFF);
                dst += 2;
            } else if (outBps == 3) {
                dst[0] = static_cast<uint8_t>(u & 0xFFU);
                dst[1] = static_cast<uint8_t>((u >> 8) & 0xFFU);
                dst[2] = static_cast<uint8_t>((u >> 16) & 0xFFU);
                dst += 3;
            } else {
                dst[0] = static_cast<uint8_t>(u & 0xFFU);
                dst[1] = static_cast<uint8_t>((u >> 8) & 0xFFU);
                dst[2] = static_cast<uint8_t>((u >> 16) & 0xFFU);
                dst[3] = static_cast<uint8_t>((u >> 24) & 0xFFU);
                dst += 4;
            }
        }
    }

    currentSampleCursor_ = static_cast<int64_t>(hdr.firstSampleIndex);
    return true;
}

bool CinencciFlacDecoder::seekUs(int64_t targetUs) {
    if (!isOpen()) return false;
    const int64_t clampedUs = std::max<int64_t>(0, targetUs);
    int64_t targetSample = mulDiv64(clampedUs, info_.sampleRate, 1000000LL);
    if (info_.totalSamples > 0) {
        targetSample = std::min<int64_t>(targetSample, std::max<int64_t>(0, info_.totalSamples - 1));
    }

    uint64_t seekBytePos = static_cast<uint64_t>(audioStartOffset_);
    uint64_t seekSamplePos = 0;

    if (!seekTable_.empty() && targetSample > 0) {
        auto it = std::upper_bound(
            seekTable_.begin(),
            seekTable_.end(),
            static_cast<uint64_t>(targetSample),
            [](uint64_t sample, const SeekPoint& pt) { return sample < pt.sampleNumber; }
        );
        if (it != seekTable_.begin()) {
            --it;
            seekBytePos = static_cast<uint64_t>(audioStartOffset_) + it->streamOffset;
            seekSamplePos = it->sampleNumber;
        }
    }

    eofReached_ = false;
    resetReader(seekBytePos);
    currentSampleCursor_ = static_cast<int64_t>(seekSamplePos);

    // If no SEEKTABLE or seek point is behind targetSample, skip frame headers up to targetSample
    if (targetSample > static_cast<int64_t>(seekSamplePos)) {
        for (int guard = 0; guard < 16384; ++guard) {
            const uint64_t savedPos = currentStreamBytePos();
            if (static_cast<int64_t>(savedPos) >= streamEndOffset_) break;
            if (!decodeNextFrameToScratch()) break;
            const int32_t frameSamples = static_cast<int32_t>(decodedScratch_.size() / static_cast<size_t>(info_.outputBlockAlign));
            if (currentSampleCursor_ + frameSamples > targetSample) {
                const int64_t skipFrames = std::max<int64_t>(0, targetSample - currentSampleCursor_);
                const size_t skipBytes = static_cast<size_t>(skipFrames) * static_cast<size_t>(info_.outputBlockAlign);
                if (skipBytes < decodedScratch_.size()) {
                    decodedScratchOffset_ = skipBytes;
                    currentSampleCursor_ += skipFrames;
                }
                return true;
            }
            decodedScratch_.clear();
            decodedScratchOffset_ = 0;
        }
    }

    return true;
}

int32_t CinencciFlacDecoder::readFrames(uint8_t* outBuffer, size_t maxBytes, int64_t* outPtsUs, bool* outEos) {
    if (!isOpen() || outBuffer == nullptr || maxBytes == 0) {
        if (outEos) *outEos = true;
        return -1;
    }
    if (outEos) *outEos = false;

    const int32_t align = std::max(1, info_.outputBlockAlign);
    const size_t alignedMax = (maxBytes / static_cast<size_t>(align)) * static_cast<size_t>(align);
    if (alignedMax == 0) return 0;

    if (decodedScratchOffset_ >= decodedScratch_.size()) {
        if (!decodeNextFrameToScratch()) {
            if (outPtsUs) {
                *outPtsUs = mulDiv64(currentSampleCursor_, 1000000LL, std::max(1, info_.sampleRate));
            }
            if (outEos) *outEos = true;
            return 0;
        }
    }

    if (outPtsUs) {
        *outPtsUs = mulDiv64(currentSampleCursor_, 1000000LL, std::max(1, info_.sampleRate));
    }

    size_t totalCopied = 0;
    while (totalCopied < alignedMax) {
        if (decodedScratchOffset_ >= decodedScratch_.size()) {
            if (!decodeNextFrameToScratch()) {
                if (outEos) *outEos = true;
                break;
            }
        }
        const size_t avail = decodedScratch_.size() - decodedScratchOffset_;
        const size_t chunk = std::min(alignedMax - totalCopied, avail);
        std::memcpy(outBuffer + totalCopied, decodedScratch_.data() + decodedScratchOffset_, chunk);
        decodedScratchOffset_ += chunk;
        totalCopied += chunk;
        currentSampleCursor_ += static_cast<int64_t>(chunk / static_cast<size_t>(align));
    }

    return static_cast<int32_t>(totalCopied);
}

} // namespace cinencci
