#include "CinencciAiffPcmReader.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <sys/stat.h>
#include <unistd.h>

namespace cinencci {

namespace {

inline uint16_t readBe16(const uint8_t* p) {
    return (static_cast<uint16_t>(p[0]) << 8) | static_cast<uint16_t>(p[1]);
}

inline uint32_t readBe32(const uint8_t* p) {
    return (static_cast<uint32_t>(p[0]) << 24) |
           (static_cast<uint32_t>(p[1]) << 16) |
           (static_cast<uint32_t>(p[2]) << 8) |
           static_cast<uint32_t>(p[3]);
}

inline uint64_t readBe64(const uint8_t* p) {
    uint64_t v = 0;
    for (int i = 0; i < 8; ++i) {
        v = (v << 8) | static_cast<uint64_t>(p[i]);
    }
    return v;
}

} // namespace

CinencciAiffPcmReader::~CinencciAiffPcmReader() {
    close();
}

void CinencciAiffPcmReader::close() {
    if (fd_ >= 0) {
        ::close(fd_);
        fd_ = -1;
    }
    baseOffset_ = 0;
    fileLength_ = 0;
    cursorFrame_ = 0;
    info_ = AiffStreamInfo{};
}

int32_t CinencciAiffPcmReader::decodeIeee80SampleRate(const uint8_t bytes10[10]) {
    if (!bytes10) return 0;
    const uint16_t expSign = readBe16(bytes10);
    const bool negative = (expSign & 0x8000u) != 0;
    const int32_t biasedExp = static_cast<int32_t>(expSign & 0x7FFFu);
    const uint64_t mantissa = readBe64(bytes10 + 2);
    if (negative || (biasedExp == 0 && mantissa == 0)) return 0;
    if (biasedExp == 0x7FFFu) return 0;

    const int32_t exp = biasedExp - 16383;
    const double value = std::ldexp(static_cast<double>(mantissa), exp - 63);
    if (!std::isfinite(value) || value < 8000.0 || value > 768000.0) {
        return 0;
    }
    return static_cast<int32_t>(std::llround(value));
}

bool CinencciAiffPcmReader::preadExact(int64_t relOffset, void* dst, size_t byteCount) const {
    if (fd_ < 0 || relOffset < 0 || !dst) return false;
    if (relOffset + static_cast<int64_t>(byteCount) > fileLength_) return false;
    size_t done = 0;
    auto* out = static_cast<uint8_t*>(dst);
    while (done < byteCount) {
        const ssize_t n = ::pread(
            fd_,
            out + done,
            byteCount - done,
            static_cast<off_t>(baseOffset_ + relOffset + static_cast<int64_t>(done))
        );
        if (n <= 0) return false;
        done += static_cast<size_t>(n);
    }
    return true;
}

bool CinencciAiffPcmReader::openFd(int fd, int64_t baseOffsetBytes, int64_t declaredLengthBytes) {
    close();
    if (fd < 0) return false;

    const int dupFd = ::dup(fd);
    if (dupFd < 0) return false;

    struct stat st {};
    if (::fstat(dupFd, &st) != 0 || st.st_size < 46) {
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

    if (!parseIffHeader(safeLen)) {
        close();
        return false;
    }
    cursorFrame_ = 0;
    return true;
}

bool CinencciAiffPcmReader::parseIffHeader(int64_t totalReadableBytes) {
    if (totalReadableBytes < 46) return false;

    int64_t formOffset = 0;
    uint8_t probe[12]{};
    if (!preadExact(0, probe, 12)) return false;
    if (std::memcmp(probe, "ID3", 3) == 0 && (probe[6] < 0x80 && probe[7] < 0x80 && probe[8] < 0x80 && probe[9] < 0x80)) {
        const int64_t id3Payload =
            (static_cast<int64_t>(probe[6] & 0x7Fu) << 21) |
            (static_cast<int64_t>(probe[7] & 0x7Fu) << 14) |
            (static_cast<int64_t>(probe[8] & 0x7Fu) << 7) |
            static_cast<int64_t>(probe[9] & 0x7Fu);
        const int64_t footer = (probe[5] & 0x10u) ? 10 : 0;
        formOffset = 10 + id3Payload + footer;
        if (formOffset + 46 > totalReadableBytes) return false;
    }

    uint8_t formHdr[12]{};
    if (!preadExact(formOffset, formHdr, 12)) return false;

    if (std::memcmp(formHdr, "FORM", 4) != 0) return false;
    const bool isAiff = std::memcmp(formHdr + 8, "AIFF", 4) == 0;
    const bool isAifc = std::memcmp(formHdr + 8, "AIFC", 4) == 0;
    if (!isAiff && !isAifc) return false;

    AiffStreamInfo parsed{};
    uint32_t commFrames = 0;
    int64_t ssndDataOffset = 0;
    int64_t ssndDataBytes = 0;

    auto scanChunks = [&](bool padOddChunks) -> bool {
        parsed = AiffStreamInfo{};
        parsed.isCompressedContainer = isAifc;
        commFrames = 0;
        ssndDataOffset = 0;
        ssndDataBytes = 0;
        bool foundComm = false;
        bool foundSsnd = false;

        int64_t offset = formOffset + 12;
        while (offset + 8 <= totalReadableBytes) {
            uint8_t chunkHdr[8]{};
            if (!preadExact(offset, chunkHdr, 8)) break;
            const uint32_t chunkSize32 = readBe32(chunkHdr + 4);
            const int64_t payloadOffset = offset + 8;

            if (std::memcmp(chunkHdr, "COMM", 4) == 0) {
                if (chunkSize32 < 18 || payloadOffset + 18 > totalReadableBytes) return false;
                const size_t readLen = std::min<size_t>(chunkSize32, 32u);
                uint8_t comm[32]{};
                if (!preadExact(payloadOffset, comm, readLen)) return false;

                const int16_t channels = static_cast<int16_t>(readBe16(comm + 0));
                commFrames = readBe32(comm + 2);
                const int16_t sampleSize = static_cast<int16_t>(readBe16(comm + 6));
                const int32_t sampleRate = decodeIeee80SampleRate(comm + 8);
                if (channels < 1 || channels > 8 || sampleRate < 8000 || sampleRate > 768000) {
                    return false;
                }

                bool isFloat = false;
                bool isLe = false;
                bool isUnsigned8 = false;
                if (isAifc && readLen >= 22) {
                    const uint8_t* comp = comm + 18;
                    if (std::memcmp(comp, "NONE", 4) == 0 ||
                        std::memcmp(comp, "twos", 4) == 0 ||
                        std::memcmp(comp, "lpcm", 4) == 0 ||
                        std::memcmp(comp, "in16", 4) == 0 || std::memcmp(comp, "IN16", 4) == 0 ||
                        std::memcmp(comp, "in24", 4) == 0 || std::memcmp(comp, "IN24", 4) == 0 ||
                        std::memcmp(comp, "in32", 4) == 0 || std::memcmp(comp, "IN32", 4) == 0) {
                        isFloat = false;
                        isLe = false;
                    } else if (std::memcmp(comp, "sowt", 4) == 0) {
                        isFloat = false;
                        isLe = true;
                    } else if (std::memcmp(comp, "raw ", 4) == 0) {
                        if (sampleSize != 8) return false;
                        isFloat = false;
                        isLe = false;
                        isUnsigned8 = true;
                    } else if (std::memcmp(comp, "fl32", 4) == 0 || std::memcmp(comp, "FL32", 4) == 0 ||
                               std::memcmp(comp, "fl64", 4) == 0 || std::memcmp(comp, "FL64", 4) == 0) {
                        isFloat = true;
                        isLe = false;
                    } else {
                        return false;
                    }
                }

                if (isFloat) {
                    if (sampleSize != 32 && sampleSize != 64) return false;
                } else {
                    if (sampleSize != 8 && sampleSize != 16 && sampleSize != 20 &&
                        sampleSize != 24 && sampleSize != 32) {
                        return false;
                    }
                }

                const int32_t srcBytesPerSample = (sampleSize == 20) ? 3 : (sampleSize / 8);
                const int32_t outBits = isFloat ? 32 : (sampleSize == 8 ? 16 : (sampleSize == 20 ? 24 : sampleSize));
                parsed.sampleRate = sampleRate;
                parsed.channelCount = channels;
                parsed.sourceBitsPerSample = sampleSize;
                parsed.outputBitsPerSample = outBits;
                parsed.isFloat = isFloat;
                parsed.isSourceLittleEndian = isLe;
                parsed.isUnsigned8Bit = isUnsigned8;
                parsed.sourceBlockAlign = channels * srcBytesPerSample;
                parsed.outputBlockAlign = channels * (outBits / 8);
                foundComm = true;
            } else if (std::memcmp(chunkHdr, "SSND", 4) == 0) {
                if (chunkSize32 < 8 || payloadOffset + 8 > totalReadableBytes) return false;
                uint8_t ssndHdr[8]{};
                if (!preadExact(payloadOffset, ssndHdr, 8)) return false;
                const uint32_t ssndOffset = readBe32(ssndHdr + 0);
                const int64_t audioStart = payloadOffset + 8 + static_cast<int64_t>(ssndOffset);
                if (audioStart <= totalReadableBytes) {
                    const int64_t availBytes = totalReadableBytes - audioStart;
                    const int64_t declaredAudioBytes = (chunkSize32 > 8u + ssndOffset)
                        ? (static_cast<int64_t>(chunkSize32) - 8 - static_cast<int64_t>(ssndOffset))
                        : availBytes;
                    ssndDataOffset = audioStart;
                    ssndDataBytes = std::min(declaredAudioBytes, availBytes);
                    foundSsnd = true;
                }
            }

            if (foundComm && foundSsnd) return true;

            int64_t advance = static_cast<int64_t>(chunkSize32);
            if (padOddChunks && (advance & 1LL)) advance += 1LL;
            const int64_t nextOffset = payloadOffset + advance;
            if (nextOffset <= offset) break;
            offset = nextOffset;
        }
        return foundComm && foundSsnd;
    };

    if (!scanChunks(true) && !scanChunks(false)) {
        return false;
    }

    if (parsed.sourceBlockAlign <= 0 || ssndDataBytes < parsed.sourceBlockAlign) {
        return false;
    }

    int64_t availableFrames = ssndDataBytes / parsed.sourceBlockAlign;
    if (commFrames > 0) {
        availableFrames = std::min<int64_t>(availableFrames, static_cast<int64_t>(commFrames));
    }
    if (availableFrames <= 0) return false;

    parsed.dataOffsetBytes = ssndDataOffset;
    parsed.totalFrames = availableFrames;
    parsed.dataByteLength = availableFrames * parsed.sourceBlockAlign;
    parsed.durationUs = (availableFrames * 1000000LL) / parsed.sampleRate;
    parsed.isValid = true;
    info_ = parsed;
    return true;
}

int64_t CinencciAiffPcmReader::seekUs(int64_t targetUs) {
    if (!isOpen()) return 0;
    const int64_t clampedUs = std::max<int64_t>(0, std::min(targetUs, info_.durationUs));
    const int64_t targetFrame = std::min<int64_t>(
        info_.totalFrames,
        (clampedUs * info_.sampleRate) / 1000000LL
    );
    cursorFrame_ = targetFrame;
    return (targetFrame * 1000000LL) / info_.sampleRate;
}

int64_t CinencciAiffPcmReader::currentPositionUs() const {
    if (!isOpen() || info_.sampleRate <= 0) return 0;
    return (cursorFrame_ * 1000000LL) / info_.sampleRate;
}

int32_t CinencciAiffPcmReader::readFrames(uint8_t* dst, size_t maxBytes, int64_t* outPtsUs, bool* outEos) {
    if (outEos) *outEos = false;
    if (!isOpen() || !dst || maxBytes == 0 || info_.outputBlockAlign <= 0 || info_.sourceBlockAlign <= 0) {
        if (outEos) *outEos = true;
        return 0;
    }

    if (cursorFrame_ >= info_.totalFrames) {
        if (outPtsUs) *outPtsUs = info_.durationUs;
        if (outEos) *outEos = true;
        return 0;
    }

    const int64_t maxFramesByDst = static_cast<int64_t>(maxBytes / static_cast<size_t>(info_.outputBlockAlign));
    const int64_t framesLeft = info_.totalFrames - cursorFrame_;
    const int64_t framesToRead = std::min(framesLeft, maxFramesByDst);
    if (framesToRead <= 0) {
        if (outPtsUs) *outPtsUs = info_.durationUs;
        if (outEos) *outEos = true;
        return 0;
    }

    if (outPtsUs) {
        *outPtsUs = currentPositionUs();
    }

    const size_t srcBytesWanted = static_cast<size_t>(framesToRead * info_.sourceBlockAlign);
    const int64_t srcFileOffset = info_.dataOffsetBytes + cursorFrame_ * info_.sourceBlockAlign;

    // Fast direct path if source is already LE integer PCM ('sowt')
    if (info_.isSourceLittleEndian && !info_.isFloat) {
        size_t done = 0;
        while (done < srcBytesWanted) {
            const ssize_t n = ::pread(
                fd_,
                dst + done,
                srcBytesWanted - done,
                static_cast<off_t>(baseOffset_ + srcFileOffset + static_cast<int64_t>(done))
            );
            if (n < 0) return -1;
            if (n == 0) break;
            done += static_cast<size_t>(n);
        }
        const int64_t actualFrames = static_cast<int64_t>(done / static_cast<size_t>(info_.sourceBlockAlign));
        cursorFrame_ += actualFrames;
        if (outEos && cursorFrame_ >= info_.totalFrames) *outEos = true;
        return static_cast<int32_t>(actualFrames * info_.outputBlockAlign);
    }

    if (rawScratch_.size() < srcBytesWanted) {
        rawScratch_.resize(srcBytesWanted);
    }
    size_t done = 0;
    while (done < srcBytesWanted) {
        const ssize_t n = ::pread(
            fd_,
            rawScratch_.data() + done,
            srcBytesWanted - done,
            static_cast<off_t>(baseOffset_ + srcFileOffset + static_cast<int64_t>(done))
        );
        if (n < 0) return -1;
        if (n == 0) break;
        done += static_cast<size_t>(n);
    }

    const int64_t actualFrames = static_cast<int64_t>(done / static_cast<size_t>(info_.sourceBlockAlign));
    if (actualFrames <= 0) {
        if (outEos) *outEos = true;
        return 0;
    }

    const size_t totalSamples = static_cast<size_t>(actualFrames * info_.channelCount);
    const uint8_t* src = rawScratch_.data();

    if (info_.isFloat) {
        if (info_.sourceBitsPerSample == 32) {
            for (size_t i = 0; i < totalSamples; ++i) {
                const uint8_t* s = src + i * 4;
                uint8_t* d = dst + i * 4;
                d[0] = s[3];
                d[1] = s[2];
                d[2] = s[1];
                d[3] = s[0];
            }
        } else {
            for (size_t i = 0; i < totalSamples; ++i) {
                const uint64_t bits64 = readBe64(src + i * 8);
                double dbl = 0.0;
                std::memcpy(&dbl, &bits64, sizeof(dbl));
                const float f32 = std::isfinite(dbl) ? static_cast<float>(dbl) : 0.0f;
                std::memcpy(dst + i * 4, &f32, sizeof(f32));
            }
        }
    } else {
        switch (info_.sourceBitsPerSample) {
            case 8: {
                if (info_.isUnsigned8Bit) {
                    for (size_t i = 0; i < totalSamples; ++i) {
                        const int16_t s16 = static_cast<int16_t>(static_cast<int32_t>(src[i]) - 128) * 256;
                        dst[i * 2 + 0] = static_cast<uint8_t>(s16 & 0xFF);
                        dst[i * 2 + 1] = static_cast<uint8_t>((s16 >> 8) & 0xFF);
                    }
                } else {
                    for (size_t i = 0; i < totalSamples; ++i) {
                        const int16_t s16 = static_cast<int16_t>(static_cast<int8_t>(src[i])) * 256;
                        dst[i * 2 + 0] = static_cast<uint8_t>(s16 & 0xFF);
                        dst[i * 2 + 1] = static_cast<uint8_t>((s16 >> 8) & 0xFF);
                    }
                }
                break;
            }
            case 16: {
                for (size_t i = 0; i < totalSamples; ++i) {
                    const uint8_t* s = src + i * 2;
                    uint8_t* d = dst + i * 2;
                    d[0] = s[1];
                    d[1] = s[0];
                }
                break;
            }
            case 20:
            case 24: {
                for (size_t i = 0; i < totalSamples; ++i) {
                    const uint8_t* s = src + i * 3;
                    uint8_t* d = dst + i * 3;
                    d[0] = s[2];
                    d[1] = s[1];
                    d[2] = s[0];
                }
                break;
            }
            case 32: {
                for (size_t i = 0; i < totalSamples; ++i) {
                    const uint8_t* s = src + i * 4;
                    uint8_t* d = dst + i * 4;
                    d[0] = s[3];
                    d[1] = s[2];
                    d[2] = s[1];
                    d[3] = s[0];
                }
                break;
            }
            default:
                return -1;
        }
    }

    cursorFrame_ += actualFrames;
    if (outEos && cursorFrame_ >= info_.totalFrames) {
        *outEos = true;
    }
    return static_cast<int32_t>(actualFrames * info_.outputBlockAlign);
}

} // namespace cinencci
