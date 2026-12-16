#ifndef CINENCCI_ALAC_DECODER_H
#define CINENCCI_ALAC_DECODER_H

#include <cstddef>
#include <cstdint>
#include <vector>

namespace cinencci {

struct AlacSpecificConfig {
    uint32_t frameLength = 4096;
    uint8_t compatibleVersion = 0;
    uint8_t bitDepth = 16;
    uint8_t pb = 40;
    uint8_t mb = 10;
    uint8_t kb = 14;
    uint8_t numChannels = 2;
    uint16_t maxRun = 255;
    uint32_t maxFrameBytes = 0;
    uint32_t avgBitRate = 0;
    uint32_t sampleRate = 44100;
};

struct AlacStreamInfo {
    int32_t sampleRate = 44100;
    int32_t channelCount = 2;
    int32_t bitsPerSample = 16;
    int32_t outputBytesPerSample = 2;
    int32_t outputBlockAlign = 4;
    int64_t totalFrames = 0;
    int64_t durationUs = 0;
    bool isCafContainer = false;
};

/**
 * Native C++ Apple Lossless Audio Codec (ALAC) demuxer & lossless decoder for ANDE.
 * Supports:
 *   - ISO Base Media / MP4 containers (.m4a, .mp4, .alac) with 'alac' audio sample entries
 *   - Apple Core Audio Format (.caf) containers with 'alac' stream description & 'pakt' table
 *   - Bit depths: 16-bit, 20-bit (MSB-aligned into 24-bit packed PCM), 24-bit packed PCM, 32-bit PCM
 *   - Mono, Stereo, and Multichannel (3.0..7.1) element layouts with sample-accurate seeking
 */
class CinencciAlacDecoder {
public:
    CinencciAlacDecoder() = default;
    ~CinencciAlacDecoder();

    CinencciAlacDecoder(const CinencciAlacDecoder&) = delete;
    CinencciAlacDecoder& operator=(const CinencciAlacDecoder&) = delete;

    bool openFd(int fd, int64_t offsetBytes, int64_t lengthBytes);
    void close();

    bool isOpen() const { return ownedFd_ >= 0 && !packets_.empty(); }
    const AlacStreamInfo& info() const { return info_; }

    bool seekUs(int64_t targetUs);

    /**
     * Decodes frames into [outBuffer] (capacity [maxBytes]).
     * Returns bytes written (>= 0), or -1 on I/O or bitstream error.
     */
    int32_t readFrames(uint8_t* outBuffer, size_t maxBytes, int64_t* outPtsUs, bool* outEos);

    /**
     * Decodes a single raw ALAC access unit packet into interleaved little-endian PCM bytes
     * matching [outputBytesPerSample]. Exposed for unit verification as well as internal playback.
     */
    bool decodePacket(
        const uint8_t* packetData,
        size_t packetSize,
        std::vector<uint8_t>& outPcmBytes,
        int32_t* outFrames
    );

    static bool parseSpecificConfig(const uint8_t* data, size_t size, AlacSpecificConfig& outConfig);

private:
    struct PacketEntry {
        int64_t fileOffset = 0;
        int32_t sizeBytes = 0;
        int64_t startFrame = 0;
        int32_t frameCount = 0;
    };

    bool readExactAt(int64_t absOffset, void* dst, size_t len) const;
    bool parseMp4Container();
    bool parseMp4MoovBox(int64_t boxPayloadOffset, int64_t boxPayloadSize);
    bool parseMp4TrakBox(int64_t boxPayloadOffset, int64_t boxPayloadSize);
    bool parseMp4MdiaBox(int64_t boxPayloadOffset, int64_t boxPayloadSize, uint32_t& outTimescale, int64_t& outDuration, bool& outParsedStbl);
    bool parseMp4MinfBox(int64_t boxPayloadOffset, int64_t boxPayloadSize);
    bool parseMp4StblBox(int64_t boxPayloadOffset, int64_t boxPayloadSize);
    bool parseMp4AlacSampleEntry(const uint8_t* entryPayload, size_t entrySize);
    bool parseCafContainer();

    void resetDecoderState();

    int ownedFd_ = -1;
    int64_t streamBaseOffset_ = 0;
    int64_t streamLength_ = 0;
    AlacSpecificConfig config_{};
    AlacStreamInfo info_{};
    std::vector<PacketEntry> packets_;

    size_t currentPacketIndex_ = 0;
    int64_t currentFrameCursor_ = 0;
    std::vector<uint8_t> packetScratch_;
    std::vector<uint8_t> decodedFrameScratch_;
    size_t decodedScratchOffset_ = 0;

    // Preallocated per-channel workspace for zero-allocation steady-state decoding
    std::vector<int32_t> mixU_;
    std::vector<int32_t> mixV_;
    std::vector<int32_t> predU_;
    std::vector<int32_t> predV_;
    std::vector<uint16_t> shiftU_;
    std::vector<uint16_t> shiftV_;
    std::vector<int32_t> channelSamples_[8];
};

} // namespace cinencci

#endif // CINENCCI_ALAC_DECODER_H
