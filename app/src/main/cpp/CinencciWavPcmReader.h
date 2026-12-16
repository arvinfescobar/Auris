#ifndef CINENCCI_WAV_PCM_READER_H
#define CINENCCI_WAV_PCM_READER_H

#include <cstddef>
#include <cstdint>

namespace cinencci {

struct WavStreamInfo {
    bool isValid = false;
    int32_t sampleRate = 0;
    int32_t channelCount = 0;
    int32_t bitsPerSample = 0;
    bool isFloat = false;
    int32_t blockAlign = 0;
    int64_t dataOffsetBytes = 0;
    int64_t dataByteLength = 0;
    int64_t totalFrames = 0;
    int64_t durationUs = 0;
};

/**
 * Direct RIFF/WAVE uncompressed PCM reader.
 * Reads PCM frames straight from disk/fd via pread() without invoking MediaCodec,
 * preserving native source bit depth and sample rate cleanly.
 */
class CinencciWavPcmReader {
public:
    CinencciWavPcmReader() = default;
    ~CinencciWavPcmReader();

    CinencciWavPcmReader(const CinencciWavPcmReader&) = delete;
    CinencciWavPcmReader& operator=(const CinencciWavPcmReader&) = delete;

    /**
     * Opens by duplicating [fd] (caller retains ownership of original fd).
     * [baseOffsetBytes] and [declaredLengthBytes] handle AssetFileDescriptor / embedded ranges.
     */
    bool openFd(int fd, int64_t baseOffsetBytes, int64_t declaredLengthBytes);

    void close();

    bool isOpen() const { return fd_ >= 0 && info_.isValid; }
    const WavStreamInfo& info() const { return info_; }

    /**
     * Frame-accurate seek in microseconds. Returns actual aligned presentation time (us).
     */
    int64_t seekUs(int64_t targetUs);

    /**
     * Reads up to [maxBytes] (rounded down to frame boundary) into preallocated [dst].
     * Returns bytes read (0 at EOF, -1 on IO error).
     */
    int32_t readFrames(uint8_t* dst, size_t maxBytes, int64_t* outPtsUs, bool* outEos);

    int64_t currentPositionUs() const;

private:
    bool parseRiffHeader(int64_t totalReadableBytes);
    bool preadExact(int64_t relOffset, void* dst, size_t byteCount) const;

    int fd_ = -1;
    int64_t baseOffset_ = 0;
    int64_t fileLength_ = 0;
    int64_t cursorByte_ = 0;
    WavStreamInfo info_{};
};

} // namespace cinencci

#endif // CINENCCI_WAV_PCM_READER_H
