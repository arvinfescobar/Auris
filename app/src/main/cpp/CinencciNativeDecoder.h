#ifndef CINENCCI_NATIVE_DECODER_H
#define CINENCCI_NATIVE_DECODER_H

#include "CinencciAiffPcmReader.h"
#include "CinencciAlacDecoder.h"
#include "CinencciDsdDecoder.h"
#include "CinencciFlacDecoder.h"
#include "CinencciPcmSimd.h"
#include "CinencciWavPcmReader.h"

#include <array>
#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <media/NdkMediaCodec.h>
#include <media/NdkMediaExtractor.h>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

namespace cinencci {

enum AndeDecodePath : int32_t {
    ANDE_PATH_NONE = 0,
    ANDE_PATH_DIRECT_WAV_PCM = 1,
    ANDE_PATH_NDK_MEDIACODEC = 2,
    ANDE_PATH_DIRECT_AIFF_PCM = 3,
    ANDE_PATH_NATIVE_ALAC = 4,
    ANDE_PATH_NATIVE_FLAC = 5,
    ANDE_PATH_NATIVE_DSD = 6
};

// Matches android.media.AudioFormat constants
constexpr int32_t kAndroidPcm16Bit = 2;
constexpr int32_t kAndroidPcmFloat = 4;
constexpr int32_t kAndroidPcm24BitPacked = 21;
constexpr int32_t kAndroidPcm32Bit = 22;
constexpr int32_t kAndroidEncodingDsd = 31;

struct AndeOpenResult {
    bool success = false;
    int32_t pathCode = ANDE_PATH_NONE;
    int32_t sampleRate = 48000;
    int32_t channelCount = 2;
    int32_t androidEncoding = kAndroidPcm16Bit;
    bool neonActive = false;
    int64_t durationUs = 0;
    std::string mimeType;
};

struct AndeTelemetrySnapshot {
    bool isOpen = false;
    int32_t pathCode = ANDE_PATH_NONE;
    bool neonActive = false;
    int32_t sampleRate = 48000;
    int32_t channelCount = 2;
    int32_t androidEncoding = kAndroidPcm16Bit;
    int64_t durationUs = 0;
    int64_t framesDecoded = 0;
    int64_t bytesDecoded = 0;
    int64_t decodeWallTimeNs = 0;
    int64_t decodeCpuTimeNs = 0;
    int64_t peakBufferBytes = 0;
    int32_t queueFillPackets = 0;
    int32_t underrunCount = 0;
};

struct WavDirectBenchmarkResult {
    bool success = false;
    int32_t sampleRate = 0;
    int32_t channelCount = 0;
    int32_t bitsPerSample = 0;
    int64_t totalBytesRead = 0;
    double directWallMs = 0.0;
    double directCpuMs = 0.0;
    double directThroughputMbPerSec = 0.0;
    int64_t peakBufferBytes = 0;
};

/**
 * Cinencci Native Decode Engine (ANDE).
 * Combines direct RIFF/WAVE & AIFF PCM readers, native self-contained ALAC, FLAC, and DSD (DSF/DFF)
 * decoders, and an NDK AMediaExtractor/AMediaCodec worker feeding preallocated SPSC packet slots.
 * Completely independent from AAudio's real-time audio callback thread.
 */
class CinencciNativeDecoder {
public:
    static constexpr size_t kPacketSlotCount = 64;
    static constexpr size_t kMaxPacketBytes = 32768;

    CinencciNativeDecoder();
    ~CinencciNativeDecoder();

    CinencciNativeDecoder(const CinencciNativeDecoder&) = delete;
    CinencciNativeDecoder& operator=(const CinencciNativeDecoder&) = delete;

    AndeOpenResult openFd(
        int fd,
        int64_t offsetBytes,
        int64_t lengthBytes,
        const char* formatHint,
        int32_t bitDepthHint,
        bool allowFloatOutputHint
    );

    bool configureDsdOutput(
        int32_t dsdOutputMode,
        int32_t targetPcmSampleRateHz,
        bool initialDopOddMarker,
        int32_t* outSampleRateHz,
        int32_t* outAndroidEncoding
    );

    bool getDsdStreamInfo(
        int32_t* outDsdSampleRateHz,
        int32_t* outDsdMultiplier,
        bool* outIsDff
    ) const;

    bool getNextDopMarker() const { return dsdDecoder_.nextDopOddMarker(); }

    void setDsdNoiseShapingMode(int32_t mode) { dsdDecoder_.setNoiseShapingMode(mode); }

    bool seekUs(int64_t targetUs);

    /**
     * Reads next decoded PCM/DSD packet into caller's preallocated [outBuffer] (capacity >= [maxBytes]).
     * Returns byte count (> 0), 0 on timeout/format-only transition, -1 on EOS, -2 on error.
     */
    int32_t readPacket(
        uint8_t* outBuffer,
        int32_t maxBytes,
        int64_t* outPtsUs,
        int32_t* outSampleRate,
        int32_t* outChannelCount,
        int32_t* outAndroidEncoding,
        int32_t waitMs
    );

    void close();

    AndeTelemetrySnapshot getTelemetry() const;

    static WavDirectBenchmarkResult benchmarkDirectWavReader(
        int32_t bytesPerSample,
        int32_t sampleCount,
        int32_t iterations
    );

private:
    struct PreallocatedPacket {
        std::vector<uint8_t> data;
        int32_t sizeBytes = 0;
        int64_t ptsUs = 0;
        int32_t sampleRate = 48000;
        int32_t channelCount = 2;
        int32_t androidEncoding = kAndroidPcm16Bit;
        bool isEos = false;
    };

    void workerLoop();
    void stopWorkerLocked();
    bool pushPacketBlocking(
        const uint8_t* src,
        int32_t sizeBytes,
        int64_t ptsUs,
        int32_t sampleRate,
        int32_t channelCount,
        int32_t androidEncoding,
        bool isEos
    );
    void drainQueueForSeek();
    static int32_t mapWavToAndroidEncoding(const WavStreamInfo& info);
    static int32_t mapAiffToAndroidEncoding(const AiffStreamInfo& info);
    static int32_t mapAlacToAndroidEncoding(const AlacStreamInfo& info);
    static int32_t mapFlacToAndroidEncoding(const FlacStreamInfo& info);
    static int32_t mapMediaCodecPcmEncoding(int32_t ndkPcmEncoding);

    mutable std::mutex lifecycleMutex_;
    CpuSimdCapabilities caps_{};

    AndeDecodePath pathCode_ = ANDE_PATH_NONE;
    CinencciWavPcmReader wavReader_;
    CinencciAiffPcmReader aiffReader_;
    CinencciAlacDecoder alacDecoder_;
    CinencciFlacDecoder flacDecoder_;
    CinencciDsdDecoder dsdDecoder_;
    int ownedCodecFd_ = -1;
    AMediaExtractor* extractor_ = nullptr;
    AMediaCodec* codec_ = nullptr;

    std::atomic<bool> isOpen_{false};
    std::atomic<bool> workerRunning_{false};
    std::atomic<bool> stopRequested_{false};
    std::atomic<bool> workerError_{false};
    std::atomic<bool> codecInputEos_{false};
    std::atomic<bool> codecOutputEos_{false};

    std::atomic<bool> seekRequested_{false};
    std::atomic<int64_t> pendingSeekTargetUs_{0};
    std::atomic<uint64_t> seekGeneration_{0};
    std::atomic<uint64_t> activePacketGeneration_{0};

    std::atomic<int32_t> currentSampleRate_{48000};
    std::atomic<int32_t> currentChannelCount_{2};
    std::atomic<int32_t> currentAndroidEncoding_{kAndroidPcm16Bit};
    std::atomic<int64_t> durationUs_{0};

    std::atomic<int64_t> framesDecoded_{0};
    std::atomic<int64_t> bytesDecoded_{0};
    std::atomic<int64_t> decodeWallTimeNs_{0};
    std::atomic<int64_t> decodeCpuTimeNs_{0};
    std::atomic<int64_t> peakBufferBytes_{0};
    std::atomic<int32_t> underrunCount_{0};

    // Preallocated bounded SPSC packet ring (fixed capacity = kPacketSlotCount)
    std::array<PreallocatedPacket, kPacketSlotCount> ringSlots_;
    std::array<uint64_t, kPacketSlotCount> slotGenerations_{};
    alignas(64) std::atomic<uint64_t> writeCursor_{0};
    alignas(64) std::atomic<uint64_t> readCursor_{0};

    std::mutex queueNotifyMutex_;
    std::condition_variable queueNotEmptyCv_;
    std::condition_variable queueNotFullCv_;

    std::vector<uint8_t> workerScratch_;
    std::thread workerThread_;
};

} // namespace cinencci

#endif // CINENCCI_NATIVE_DECODER_H
