#ifndef CINENCCI_AIFF_PCM_READER_H
#define CINENCCI_AIFF_PCM_READER_H

#include <cstddef>
#include <cstdint>
#include <vector>

namespace cinencci {

struct AiffStreamInfo {
    bool isValid = false;
    bool isCompressedContainer = false; // AIFC vs AIFF
    int32_t sampleRate = 0;
    int32_t channelCount = 0;
    int32_t sourceBitsPerSample = 0;    // 8, 16, 20, 24, 32, 64
    int32_t outputBitsPerSample = 0;    // 16, 24, 32 (8-bit promoted to 16-bit LE)
    bool isFloat = false;               // fl32 / fl64 converted to LE 32-bit IEEE float
    bool isSourceLittleEndian = false;  // AIFC 'sowt' compression
    bool isUnsigned8Bit = false;        // AIFC 'raw ' unsigned 8-bit PCM
    int32_t sourceBlockAlign = 0;
    int32_t outputBlockAlign = 0;
    int64_t dataOffsetBytes = 0;
    int64_t dataByteLength = 0;
    int64_t totalFrames = 0;
    int64_t durationUs = 0;
};

/**
 * Direct IFF FORM/AIFF & FORM/AIFC uncompressed PCM reader.
 * Parses big-endian FORM/COMM/SSND chunks via pread() without MediaCodec,
 * decoding 80-bit IEEE-754 extended sample rates and converting BE/float PCM
 * cleanly to little-endian output frames for ANDE/AAudio.
 */
class CinencciAiffPcmReader {
public:
    CinencciAiffPcmReader() = default;
    ~CinencciAiffPcmReader();

    CinencciAiffPcmReader(const CinencciAiffPcmReader&) = delete;
    CinencciAiffPcmReader& operator=(const CinencciAiffPcmReader&) = delete;

    bool openFd(int fd, int64_t baseOffsetBytes, int64_t declaredLengthBytes);
    void close();

    bool isOpen() const { return fd_ >= 0 && info_.isValid; }
    const AiffStreamInfo& info() const { return info_; }

    int64_t seekUs(int64_t targetUs);
    int32_t readFrames(uint8_t* dst, size_t maxBytes, int64_t* outPtsUs, bool* outEos);
    int64_t currentPositionUs() const;

    static int32_t decodeIeee80SampleRate(const uint8_t bytes10[10]);

private:
    bool parseIffHeader(int64_t totalReadableBytes);
    bool preadExact(int64_t relOffset, void* dst, size_t byteCount) const;

    int fd_ = -1;
    int64_t baseOffset_ = 0;
    int64_t fileLength_ = 0;
    int64_t cursorFrame_ = 0;
    AiffStreamInfo info_{};
    std::vector<uint8_t> rawScratch_;
};

} // namespace cinencci

#endif // CINENCCI_AIFF_PCM_READER_H
