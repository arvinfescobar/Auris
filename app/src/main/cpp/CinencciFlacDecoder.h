#ifndef CINENCCI_FLAC_DECODER_H
#define CINENCCI_FLAC_DECODER_H

#include <cstddef>
#include <cstdint>
#include <vector>

namespace cinencci {

struct FlacStreamInfo {
    int32_t sampleRate = 44100;
    int32_t channelCount = 2;
    int32_t bitsPerSample = 16;
    int32_t outputBytesPerSample = 2;
    int32_t outputBlockAlign = 4;
    int32_t minBlockSize = 0;
    int32_t maxBlockSize = 4096;
    int64_t totalSamples = 0;
    int64_t durationUs = 0;
};

/**
 * Self-contained native C++ RFC 9639 FLAC demuxer & bit-exact lossless decoder for ANDE.
 * Supports:
 *   - 8, 12, 16, 20, 24, and 32-bit PCM FLAC streams at any rate (including 44.1..384+ kHz)
 *   - Mono through 8-channel audio with Constant, Verbatim, Fixed (0..4), and LPC (1..32) subframes
 *   - 4-bit & 5-bit Rice partitions (plus unencoded escapes) and L-S / R-S / M-S stereo decorrelation
 *   - Fast SEEKTABLE binary-search + CRC-8 verified frame-walk sample-accurate seeking
 */
class CinencciFlacDecoder {
public:
    CinencciFlacDecoder() = default;
    ~CinencciFlacDecoder();

    CinencciFlacDecoder(const CinencciFlacDecoder&) = delete;
    CinencciFlacDecoder& operator=(const CinencciFlacDecoder&) = delete;

    bool openFd(int fd, int64_t offsetBytes, int64_t lengthBytes);
    void close();

    bool isOpen() const { return ownedFd_ >= 0 && info_.sampleRate > 0 && info_.channelCount > 0; }
    const FlacStreamInfo& info() const { return info_; }

    bool seekUs(int64_t targetUs);

    /**
     * Decodes frames into [outBuffer] (capacity [maxBytes]).
     * Returns bytes written (>= 0), or -1 on fatal stream error.
     */
    int32_t readFrames(uint8_t* outBuffer, size_t maxBytes, int64_t* outPtsUs, bool* outEos);

private:
    struct SeekPoint {
        uint64_t sampleNumber = 0;
        uint64_t streamOffset = 0;
        uint16_t frameSamples = 0;
    };

    struct FrameHeader {
        bool valid = false;
        bool variableBlockSize = false;
        int32_t blockSize = 0;
        int32_t sampleRate = 0;
        int32_t channelCount = 0;
        int32_t channelAssignment = 0;
        int32_t bitsPerSample = 0;
        uint64_t firstSampleIndex = 0;
    };

    static constexpr size_t kIoBufferSize = 65536;

    bool fillIoBuffer(uint64_t absOffset);
    void resetReader(uint64_t absOffset);
    bool ensureBytes(size_t needed);
    bool peekByteAt(size_t offsetFromCursor, uint8_t& outByte);
    bool readByte(uint8_t& outByte);
    bool readBytes(uint8_t* dst, size_t len);
    void alignToByte();
    bool readBits(uint32_t count, uint64_t& outVal);
    bool readSignedBits(uint32_t count, int64_t& outVal);
    bool readUnaryZeros(uint32_t& outCount);
    uint64_t currentStreamBytePos() const;

    bool parseContainerHeaders();
    bool parseFrameHeader(FrameHeader& outHeader);
    bool decodeSubframe(int32_t channelIdx, int32_t blockSize, int32_t bps, std::vector<int64_t>& outSamples);
    bool decodeResidual(int32_t blockSize, int32_t predictorOrder, std::vector<int64_t>& outSamples);
    bool decodeNextFrameToScratch();
    bool resyncToNextFrame();

    static uint8_t updateCrc8(uint8_t crc, uint8_t byte);

    int ownedFd_ = -1;
    int64_t streamBaseOffset_ = 0;
    int64_t streamEndOffset_ = 0;
    int64_t audioStartOffset_ = 0;

    FlacStreamInfo info_{};
    std::vector<SeekPoint> seekTable_;

    std::vector<uint8_t> ioBuffer_;
    uint64_t ioBufFileStart_ = 0;
    size_t ioBufLen_ = 0;
    size_t ioBufCursor_ = 0;

    uint64_t bitAccum_ = 0;
    uint32_t bitsInAccum_ = 0;

    int64_t currentSampleCursor_ = 0;
    bool eofReached_ = false;

    std::vector<int64_t> channelSamples_[8];
    std::vector<int64_t> lpcCoeffs_;
    std::vector<uint8_t> decodedScratch_;
    size_t decodedScratchOffset_ = 0;
};

} // namespace cinencci

#endif // CINENCCI_FLAC_DECODER_H
