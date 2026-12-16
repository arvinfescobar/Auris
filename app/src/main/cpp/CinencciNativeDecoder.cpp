#include "CinencciNativeDecoder.h"

#include <algorithm>
#include <cctype>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <unistd.h>

namespace cinencci {

namespace {

inline int64_t threadCpuTimeNs() {
    struct timespec ts {};
    if (clock_gettime(CLOCK_THREAD_CPUTIME_ID, &ts) == 0) {
        return static_cast<int64_t>(ts.tv_sec) * 1000000000LL + static_cast<int64_t>(ts.tv_nsec);
    }
    return 0;
}

std::string toLowerAscii(const char* str) {
    if (!str) return {};
    std::string out(str);
    for (char& ch : out) {
        ch = static_cast<char>(std::tolower(static_cast<unsigned char>(ch)));
    }
    return out;
}

bool containsIgnoreCase(const std::string& haystack, const char* needle) {
    if (!needle || !*needle) return false;
    return haystack.find(needle) != std::string::npos;
}

void writeLe32(uint8_t* p, uint32_t v) {
    p[0] = static_cast<uint8_t>(v & 0xFFu);
    p[1] = static_cast<uint8_t>((v >> 8) & 0xFFu);
    p[2] = static_cast<uint8_t>((v >> 16) & 0xFFu);
    p[3] = static_cast<uint8_t>((v >> 24) & 0xFFu);
}

void writeLe16(uint8_t* p, uint16_t v) {
    p[0] = static_cast<uint8_t>(v & 0xFFu);
    p[1] = static_cast<uint8_t>((v >> 8) & 0xFFu);
}

} // namespace

CinencciNativeDecoder::CinencciNativeDecoder() {
    caps_ = detectCpuSimdCapabilities();
    workerScratch_.resize(kMaxPacketBytes, 0);
    for (size_t i = 0; i < kPacketSlotCount; ++i) {
        ringSlots_[i].data.resize(kMaxPacketBytes, 0);
        slotGenerations_[i] = 0;
    }
    peakBufferBytes_.store(
        static_cast<int64_t>(kPacketSlotCount * kMaxPacketBytes + kMaxPacketBytes),
        std::memory_order_release
    );
}

CinencciNativeDecoder::~CinencciNativeDecoder() {
    close();
}

int32_t CinencciNativeDecoder::mapWavToAndroidEncoding(const WavStreamInfo& info) {
    if (info.isFloat) return kAndroidPcmFloat;
    switch (info.bitsPerSample) {
        case 24:
            return kAndroidPcm24BitPacked;
        case 32:
            return kAndroidPcm32Bit;
        case 16:
        default:
            return kAndroidPcm16Bit;
    }
}

int32_t CinencciNativeDecoder::mapAiffToAndroidEncoding(const AiffStreamInfo& info) {
    if (info.isFloat) return kAndroidPcmFloat;
    switch (info.outputBitsPerSample) {
        case 24:
            return kAndroidPcm24BitPacked;
        case 32:
            return kAndroidPcm32Bit;
        case 16:
        default:
            return kAndroidPcm16Bit;
    }
}

int32_t CinencciNativeDecoder::mapAlacToAndroidEncoding(const AlacStreamInfo& info) {
    switch (info.bitsPerSample) {
        case 24:
            return kAndroidPcm24BitPacked;
        case 32:
            return kAndroidPcm32Bit;
        case 16:
        default:
            return kAndroidPcm16Bit;
    }
}

int32_t CinencciNativeDecoder::mapFlacToAndroidEncoding(const FlacStreamInfo& info) {
    switch (info.outputBytesPerSample) {
        case 3:
            return kAndroidPcm24BitPacked;
        case 4:
            return kAndroidPcm32Bit;
        case 2:
        default:
            return kAndroidPcm16Bit;
    }
}

int32_t CinencciNativeDecoder::mapMediaCodecPcmEncoding(int32_t ndkPcmEncoding) {
    // NDK AMediaFormat PCM encoding integers match AudioFormat.ENCODING_PCM_* constants (2=16bit, 4=float, 21=24bit, 22=32bit).
    switch (ndkPcmEncoding) {
        case kAndroidPcmFloat:
        case kAndroidPcm24BitPacked:
        case kAndroidPcm32Bit:
        case kAndroidPcm16Bit:
            return ndkPcmEncoding;
        default:
            return kAndroidPcm16Bit;
    }
}

void CinencciNativeDecoder::stopWorkerLocked() {
    stopRequested_.store(true, std::memory_order_release);
    {
        std::lock_guard<std::mutex> lk(queueNotifyMutex_);
        queueNotFullCv_.notify_all();
        queueNotEmptyCv_.notify_all();
    }
    if (workerThread_.joinable()) {
        workerThread_.join();
    }
}

void CinencciNativeDecoder::close() {
    std::lock_guard<std::mutex> lk(lifecycleMutex_);
    stopWorkerLocked();

    wavReader_.close();
    aiffReader_.close();
    alacDecoder_.close();
    flacDecoder_.close();
    dsdDecoder_.close();
    if (codec_) {
        AMediaCodec_stop(codec_);
        AMediaCodec_delete(codec_);
        codec_ = nullptr;
    }
    if (extractor_) {
        AMediaExtractor_delete(extractor_);
        extractor_ = nullptr;
    }
    if (ownedCodecFd_ >= 0) {
        ::close(ownedCodecFd_);
        ownedCodecFd_ = -1;
    }

    pathCode_ = ANDE_PATH_NONE;
    isOpen_.store(false, std::memory_order_release);
    workerRunning_.store(false, std::memory_order_release);
    workerError_.store(false, std::memory_order_release);
    codecInputEos_.store(false, std::memory_order_release);
    codecOutputEos_.store(false, std::memory_order_release);
    seekRequested_.store(false, std::memory_order_release);
    writeCursor_.store(0, std::memory_order_release);
    readCursor_.store(0, std::memory_order_release);
}

AndeOpenResult CinencciNativeDecoder::openFd(
    int fd,
    int64_t offsetBytes,
    int64_t lengthBytes,
    const char* formatHint,
    int32_t bitDepthHint,
    bool allowFloatOutputHint
) {
    close();
    std::lock_guard<std::mutex> lk(lifecycleMutex_);

    AndeOpenResult res;
    if (fd < 0) return res;

    caps_ = detectCpuSimdCapabilities();
    framesDecoded_.store(0, std::memory_order_relaxed);
    bytesDecoded_.store(0, std::memory_order_relaxed);
    decodeWallTimeNs_.store(0, std::memory_order_relaxed);
    decodeCpuTimeNs_.store(0, std::memory_order_relaxed);
    underrunCount_.store(0, std::memory_order_relaxed);
    workerError_.store(false, std::memory_order_relaxed);
    stopRequested_.store(false, std::memory_order_relaxed);
    seekRequested_.store(false, std::memory_order_relaxed);
    seekGeneration_.store(0, std::memory_order_relaxed);
    activePacketGeneration_.store(0, std::memory_order_relaxed);
    writeCursor_.store(0, std::memory_order_relaxed);
    readCursor_.store(0, std::memory_order_relaxed);

    const std::string hint = toLowerAscii(formatHint);

    // 1. Direct RIFF/WAVE zero-codec reader path (probed unconditionally via RIFF/WAVE header!)
    // Trying CinencciWavPcmReader guarantees zero unnecessary codec decoding for WAV/PCM files.
    if (wavReader_.openFd(fd, offsetBytes, lengthBytes)) {
        const WavStreamInfo& info = wavReader_.info();
        const int32_t enc = mapWavToAndroidEncoding(info);
        pathCode_ = ANDE_PATH_DIRECT_WAV_PCM;
        currentSampleRate_.store(info.sampleRate, std::memory_order_release);
        currentChannelCount_.store(info.channelCount, std::memory_order_release);
        currentAndroidEncoding_.store(enc, std::memory_order_release);
        durationUs_.store(info.durationUs, std::memory_order_release);

        isOpen_.store(true, std::memory_order_release);
        workerRunning_.store(true, std::memory_order_release);
        workerThread_ = std::thread(&CinencciNativeDecoder::workerLoop, this);

        res.success = true;
        res.pathCode = ANDE_PATH_DIRECT_WAV_PCM;
        res.sampleRate = info.sampleRate;
        res.channelCount = info.channelCount;
        res.androidEncoding = enc;
        res.neonActive = caps_.hasNeon;
        res.durationUs = info.durationUs;
        res.mimeType = "audio/x-wav-direct";
        return res;
    }

    // 2. Direct IFF FORM/AIFF & FORM/AIFC zero-codec reader path
    if (aiffReader_.openFd(fd, offsetBytes, lengthBytes)) {
        const AiffStreamInfo& info = aiffReader_.info();
        const int32_t enc = mapAiffToAndroidEncoding(info);
        pathCode_ = ANDE_PATH_DIRECT_AIFF_PCM;
        currentSampleRate_.store(info.sampleRate, std::memory_order_release);
        currentChannelCount_.store(info.channelCount, std::memory_order_release);
        currentAndroidEncoding_.store(enc, std::memory_order_release);
        durationUs_.store(info.durationUs, std::memory_order_release);

        isOpen_.store(true, std::memory_order_release);
        workerRunning_.store(true, std::memory_order_release);
        workerThread_ = std::thread(&CinencciNativeDecoder::workerLoop, this);

        res.success = true;
        res.pathCode = ANDE_PATH_DIRECT_AIFF_PCM;
        res.sampleRate = info.sampleRate;
        res.channelCount = info.channelCount;
        res.androidEncoding = enc;
        res.neonActive = caps_.hasNeon;
        res.durationUs = info.durationUs;
        res.mimeType = "audio/x-aiff-direct";
        return res;
    }

    // 3. Native C++ Apple Lossless (ALAC in MP4/M4A or CAF) decoder path
    if (alacDecoder_.openFd(fd, offsetBytes, lengthBytes)) {
        const AlacStreamInfo& info = alacDecoder_.info();
        const int32_t enc = mapAlacToAndroidEncoding(info);
        pathCode_ = ANDE_PATH_NATIVE_ALAC;
        currentSampleRate_.store(info.sampleRate, std::memory_order_release);
        currentChannelCount_.store(info.channelCount, std::memory_order_release);
        currentAndroidEncoding_.store(enc, std::memory_order_release);
        durationUs_.store(info.durationUs, std::memory_order_release);

        isOpen_.store(true, std::memory_order_release);
        workerRunning_.store(true, std::memory_order_release);
        workerThread_ = std::thread(&CinencciNativeDecoder::workerLoop, this);

        res.success = true;
        res.pathCode = ANDE_PATH_NATIVE_ALAC;
        res.sampleRate = info.sampleRate;
        res.channelCount = info.channelCount;
        res.androidEncoding = enc;
        res.neonActive = caps_.hasNeon;
        res.durationUs = info.durationUs;
        res.mimeType = "audio/alac";
        return res;
    }

    // 4. Self-contained Native C++ RFC 9639 FLAC decoder path (hi-res up to 384+ kHz / 32-bit)
    if (flacDecoder_.openFd(fd, offsetBytes, lengthBytes)) {
        const FlacStreamInfo& info = flacDecoder_.info();
        const int32_t enc = mapFlacToAndroidEncoding(info);
        pathCode_ = ANDE_PATH_NATIVE_FLAC;
        currentSampleRate_.store(info.sampleRate, std::memory_order_release);
        currentChannelCount_.store(info.channelCount, std::memory_order_release);
        currentAndroidEncoding_.store(enc, std::memory_order_release);
        durationUs_.store(info.durationUs, std::memory_order_release);

        isOpen_.store(true, std::memory_order_release);
        workerRunning_.store(true, std::memory_order_release);
        workerThread_ = std::thread(&CinencciNativeDecoder::workerLoop, this);

        res.success = true;
        res.pathCode = ANDE_PATH_NATIVE_FLAC;
        res.sampleRate = info.sampleRate;
        res.channelCount = info.channelCount;
        res.androidEncoding = enc;
        res.neonActive = caps_.hasNeon;
        res.durationUs = info.durationUs;
        res.mimeType = "audio/flac";
        return res;
    }

    // 5. Self-contained Native C++ DSD (DSF & DFF: Native DSD / DoP v1.1 / Calibrated Decimator)
    // Worker thread starts lazily on configureDsdOutput() or first readPacket() so Kotlin can select
    // Native DSD, DoP, or Decimated PCM mode before any packets are produced.
    if (dsdDecoder_.openFd(fd, offsetBytes, lengthBytes)) {
        const DsdStreamInfo& info = dsdDecoder_.info();
        pathCode_ = ANDE_PATH_NATIVE_DSD;
        currentSampleRate_.store(dsdDecoder_.outputSampleRate(), std::memory_order_release);
        currentChannelCount_.store(info.channelCount, std::memory_order_release);
        currentAndroidEncoding_.store(dsdDecoder_.outputAndroidEncoding(), std::memory_order_release);
        durationUs_.store(info.durationUs, std::memory_order_release);

        isOpen_.store(true, std::memory_order_release);
        workerRunning_.store(false, std::memory_order_release);

        res.success = true;
        res.pathCode = ANDE_PATH_NATIVE_DSD;
        res.sampleRate = dsdDecoder_.outputSampleRate();
        res.channelCount = info.channelCount;
        res.androidEncoding = dsdDecoder_.outputAndroidEncoding();
        res.neonActive = caps_.hasNeon;
        res.durationUs = info.durationUs;
        res.mimeType = info.isDffContainer ? "audio/dff" : "audio/dsf";
        return res;
    }

    // Safety guard: never pass raw big-endian FORM/AIFF/AIFC or raw DSD/DSDIFF containers
    // into MediaExtractor where vendor extractors can emit unswapped PCM or white noise.
    {
        uint8_t sig[16]{};
        const ssize_t probeN = ::pread(fd, sig, sizeof(sig), static_cast<off_t>(std::max<int64_t>(0, offsetBytes)));
        const bool isFormAiffSig = probeN >= 12 &&
            std::memcmp(sig, "FORM", 4) == 0 &&
            (std::memcmp(sig + 8, "AIFF", 4) == 0 || std::memcmp(sig + 8, "AIFC", 4) == 0);
        const bool isDsdSig = probeN >= 4 &&
            (std::memcmp(sig, "DSD ", 4) == 0 ||
             (probeN >= 16 && std::memcmp(sig, "FRM8", 4) == 0 && std::memcmp(sig + 12, "DSD ", 4) == 0));
        if (isFormAiffSig || isDsdSig || containsIgnoreCase(hint, "aif") ||
            containsIgnoreCase(hint, "dsf") || containsIgnoreCase(hint, "dff")) {
            return res;
        }
    }

    // Not direct WAV/AIFF/ALAC/FLAC/DSD — fall back to NDK MediaExtractor + AMediaCodec (AAC, MP3, Opus, etc.)
    const int dupFd = ::dup(fd);
    if (dupFd < 0) return res;

    AMediaExtractor* extractor = AMediaExtractor_new();
    if (!extractor) {
        ::close(dupFd);
        return res;
    }

    const int64_t safeLen = lengthBytes > 0 ? lengthBytes : 0x7FFFFFFFFFFFFFFFLL;
    const media_status_t dsStatus =
        AMediaExtractor_setDataSourceFd(extractor, dupFd, static_cast<off64_t>(std::max<int64_t>(0, offsetBytes)),
                                        static_cast<off64_t>(safeLen));
    if (dsStatus != AMEDIA_OK) {
        AMediaExtractor_delete(extractor);
        ::close(dupFd);
        return res;
    }

    int32_t audioTrackIndex = -1;
    AMediaFormat* selectedFmt = nullptr;
    std::string selectedMime;
    const size_t trackCount = AMediaExtractor_getTrackCount(extractor);
    for (size_t i = 0; i < trackCount; ++i) {
        AMediaFormat* fmt = AMediaExtractor_getTrackFormat(extractor, i);
        if (!fmt) continue;
        const char* mimePtr = nullptr;
        if (AMediaFormat_getString(fmt, AMEDIAFORMAT_KEY_MIME, &mimePtr) && mimePtr) {
            const std::string mimeStr(mimePtr);
            if (mimeStr.rfind("audio/", 0) == 0) {
                audioTrackIndex = static_cast<int32_t>(i);
                selectedFmt = fmt;
                selectedMime = mimeStr;
                break;
            }
        }
        AMediaFormat_delete(fmt);
    }

    if (audioTrackIndex < 0 || !selectedFmt) {
        if (selectedFmt) AMediaFormat_delete(selectedFmt);
        AMediaExtractor_delete(extractor);
        ::close(dupFd);
        return res;
    }

    if (AMediaExtractor_selectTrack(extractor, static_cast<size_t>(audioTrackIndex)) != AMEDIA_OK) {
        AMediaFormat_delete(selectedFmt);
        AMediaExtractor_delete(extractor);
        ::close(dupFd);
        return res;
    }

    int32_t sampleRate = 48000;
    int32_t channelCount = 2;
    int64_t durationUs = 0;
    int32_t pcmEncoding = kAndroidPcm16Bit;
    AMediaFormat_getInt32(selectedFmt, AMEDIAFORMAT_KEY_SAMPLE_RATE, &sampleRate);
    AMediaFormat_getInt32(selectedFmt, AMEDIAFORMAT_KEY_CHANNEL_COUNT, &channelCount);
    AMediaFormat_getInt64(selectedFmt, AMEDIAFORMAT_KEY_DURATION, &durationUs);
    AMediaFormat_getInt32(selectedFmt, "pcm-encoding", &pcmEncoding);

    const bool isRawPcmMime = containsIgnoreCase(selectedMime, "audio/raw") || containsIgnoreCase(selectedMime, "x-wav");
    if (allowFloatOutputHint && !isRawPcmMime && bitDepthHint >= 24 && pcmEncoding == kAndroidPcm16Bit) {
        AMediaFormat_setInt32(selectedFmt, "pcm-encoding", kAndroidPcmFloat);
    }

    AMediaCodec* codec = AMediaCodec_createDecoderByType(selectedMime.c_str());
    if (!codec) {
        AMediaFormat_delete(selectedFmt);
        AMediaExtractor_delete(extractor);
        ::close(dupFd);
        return res;
    }

    media_status_t cfgStatus = AMediaCodec_configure(codec, selectedFmt, nullptr, nullptr, 0);
    if (cfgStatus != AMEDIA_OK && allowFloatOutputHint) {
        // Retry with original PCM encoding if float output was rejected by codec
        AMediaFormat_setInt32(selectedFmt, "pcm-encoding", pcmEncoding);
        cfgStatus = AMediaCodec_configure(codec, selectedFmt, nullptr, nullptr, 0);
    }
    if (cfgStatus != AMEDIA_OK || AMediaCodec_start(codec) != AMEDIA_OK) {
        AMediaCodec_delete(codec);
        AMediaFormat_delete(selectedFmt);
        AMediaExtractor_delete(extractor);
        ::close(dupFd);
        return res;
    }

    AMediaFormat* outFmt = AMediaCodec_getOutputFormat(codec);
    if (outFmt) {
        AMediaFormat_getInt32(outFmt, AMEDIAFORMAT_KEY_SAMPLE_RATE, &sampleRate);
        AMediaFormat_getInt32(outFmt, AMEDIAFORMAT_KEY_CHANNEL_COUNT, &channelCount);
        AMediaFormat_getInt32(outFmt, "pcm-encoding", &pcmEncoding);
        AMediaFormat_delete(outFmt);
    }
    AMediaFormat_delete(selectedFmt);

    const int32_t mappedEnc = mapMediaCodecPcmEncoding(pcmEncoding);
    ownedCodecFd_ = dupFd;
    extractor_ = extractor;
    codec_ = codec;
    pathCode_ = ANDE_PATH_NDK_MEDIACODEC;
    codecInputEos_.store(false, std::memory_order_release);
    codecOutputEos_.store(false, std::memory_order_release);

    currentSampleRate_.store(sampleRate > 0 ? sampleRate : 48000, std::memory_order_release);
    currentChannelCount_.store(channelCount > 0 ? channelCount : 2, std::memory_order_release);
    currentAndroidEncoding_.store(mappedEnc, std::memory_order_release);
    durationUs_.store(std::max<int64_t>(0, durationUs), std::memory_order_release);

    isOpen_.store(true, std::memory_order_release);
    workerRunning_.store(true, std::memory_order_release);
    workerThread_ = std::thread(&CinencciNativeDecoder::workerLoop, this);

    res.success = true;
    res.pathCode = ANDE_PATH_NDK_MEDIACODEC;
    res.sampleRate = currentSampleRate_.load(std::memory_order_acquire);
    res.channelCount = currentChannelCount_.load(std::memory_order_acquire);
    res.androidEncoding = mappedEnc;
    res.neonActive = caps_.hasNeon;
    res.durationUs = durationUs_.load(std::memory_order_acquire);
    res.mimeType = !hint.empty() ? hint : selectedMime;
    return res;
}

bool CinencciNativeDecoder::configureDsdOutput(
    int32_t dsdOutputMode,
    int32_t targetPcmSampleRateHz,
    bool initialDopOddMarker,
    int32_t* outSampleRateHz,
    int32_t* outAndroidEncoding
) {
    std::lock_guard<std::mutex> lk(lifecycleMutex_);
    if (!isOpen_.load(std::memory_order_acquire) || pathCode_ != ANDE_PATH_NATIVE_DSD || !dsdDecoder_.isOpen()) {
        return false;
    }

    stopWorkerLocked();
    writeCursor_.store(0, std::memory_order_release);
    readCursor_.store(0, std::memory_order_release);
    workerError_.store(false, std::memory_order_release);
    stopRequested_.store(false, std::memory_order_release);

    const auto mode = static_cast<DsdOutputMode>(std::clamp(dsdOutputMode, 0, 3));
    int32_t sr = 0;
    int32_t enc = kAndroidPcm32Bit;
    dsdDecoder_.configureOutput(mode, targetPcmSampleRateHz, initialDopOddMarker, &sr, &enc);

    currentSampleRate_.store(sr, std::memory_order_release);
    currentAndroidEncoding_.store(enc, std::memory_order_release);
    if (outSampleRateHz) *outSampleRateHz = sr;
    if (outAndroidEncoding) *outAndroidEncoding = enc;

    workerRunning_.store(true, std::memory_order_release);
    workerThread_ = std::thread(&CinencciNativeDecoder::workerLoop, this);
    return true;
}

bool CinencciNativeDecoder::getDsdStreamInfo(
    int32_t* outDsdSampleRateHz,
    int32_t* outDsdMultiplier,
    bool* outIsDff
) const {
    if (pathCode_ != ANDE_PATH_NATIVE_DSD || !dsdDecoder_.isOpen()) return false;
    const DsdStreamInfo& info = dsdDecoder_.info();
    if (outDsdSampleRateHz) *outDsdSampleRateHz = info.dsdSampleRateHz;
    if (outDsdMultiplier) *outDsdMultiplier = info.dsdMultiplier;
    if (outIsDff) *outIsDff = info.isDffContainer;
    return true;
}

bool CinencciNativeDecoder::seekUs(int64_t targetUs) {
    if (!isOpen_.load(std::memory_order_acquire)) return false;
    pendingSeekTargetUs_.store(std::max<int64_t>(0, targetUs), std::memory_order_release);
    seekGeneration_.fetch_add(1, std::memory_order_acq_rel);
    seekRequested_.store(true, std::memory_order_release);
    {
        std::lock_guard<std::mutex> lk(queueNotifyMutex_);
        queueNotFullCv_.notify_all();
    }
    return true;
}

void CinencciNativeDecoder::drainQueueForSeek() {
    readCursor_.store(writeCursor_.load(std::memory_order_acquire), std::memory_order_release);
    {
        std::lock_guard<std::mutex> lk(queueNotifyMutex_);
        queueNotFullCv_.notify_all();
    }
}

bool CinencciNativeDecoder::pushPacketBlocking(
    const uint8_t* src,
    int32_t sizeBytes,
    int64_t ptsUs,
    int32_t sampleRate,
    int32_t channelCount,
    int32_t androidEncoding,
    bool isEos
) {
    const uint64_t gen = activePacketGeneration_.load(std::memory_order_acquire);

    while (!stopRequested_.load(std::memory_order_acquire) &&
           !seekRequested_.load(std::memory_order_acquire)) {
        const uint64_t w = writeCursor_.load(std::memory_order_relaxed);
        const uint64_t r = readCursor_.load(std::memory_order_acquire);
        if ((w - r) < kPacketSlotCount) {
            const size_t slotIdx = static_cast<size_t>(w % kPacketSlotCount);
            PreallocatedPacket& slot = ringSlots_[slotIdx];
            const int32_t clamped = std::max(0, std::min(sizeBytes, static_cast<int32_t>(kMaxPacketBytes)));
            if (clamped > 0 && src) {
                std::memcpy(slot.data.data(), src, static_cast<size_t>(clamped));
            }
            slot.sizeBytes = clamped;
            slot.ptsUs = ptsUs;
            slot.sampleRate = sampleRate;
            slot.channelCount = channelCount;
            slot.androidEncoding = androidEncoding;
            slot.isEos = isEos;
            slotGenerations_[slotIdx] = gen;

            writeCursor_.store(w + 1, std::memory_order_release);
            {
                std::lock_guard<std::mutex> lk(queueNotifyMutex_);
                queueNotEmptyCv_.notify_one();
            }
            return true;
        }

        std::unique_lock<std::mutex> lk(queueNotifyMutex_);
        queueNotFullCv_.wait_for(lk, std::chrono::milliseconds(4));
    }
    return false;
}

void CinencciNativeDecoder::workerLoop() {
    while (!stopRequested_.load(std::memory_order_acquire)) {
        if (seekRequested_.exchange(false, std::memory_order_acq_rel)) {
            const int64_t target = pendingSeekTargetUs_.load(std::memory_order_acquire);
            const uint64_t nextGen = seekGeneration_.load(std::memory_order_acquire);
            activePacketGeneration_.store(nextGen, std::memory_order_release);
            drainQueueForSeek();

            if (pathCode_ == ANDE_PATH_DIRECT_WAV_PCM) {
                wavReader_.seekUs(target);
            } else if (pathCode_ == ANDE_PATH_DIRECT_AIFF_PCM) {
                aiffReader_.seekUs(target);
            } else if (pathCode_ == ANDE_PATH_NATIVE_ALAC) {
                alacDecoder_.seekUs(target);
            } else if (pathCode_ == ANDE_PATH_NATIVE_FLAC) {
                flacDecoder_.seekUs(target);
            } else if (pathCode_ == ANDE_PATH_NATIVE_DSD) {
                dsdDecoder_.seekUs(target);
            } else if (pathCode_ == ANDE_PATH_NDK_MEDIACODEC && extractor_ && codec_) {
                AMediaExtractor_seekTo(extractor_, target, AMEDIAEXTRACTOR_SEEK_CLOSEST_SYNC);
                AMediaCodec_flush(codec_);
                codecInputEos_.store(false, std::memory_order_release);
                codecOutputEos_.store(false, std::memory_order_release);
            }
        }

        if (pathCode_ == ANDE_PATH_DIRECT_WAV_PCM ||
            pathCode_ == ANDE_PATH_DIRECT_AIFF_PCM ||
            pathCode_ == ANDE_PATH_NATIVE_ALAC ||
            pathCode_ == ANDE_PATH_NATIVE_FLAC ||
            pathCode_ == ANDE_PATH_NATIVE_DSD) {
            int32_t sr = 48000;
            int32_t ch = 2;
            int32_t enc = kAndroidPcm16Bit;
            int32_t bytesPerFrame = 4;
            int64_t totalDurUs = 0;
            if (pathCode_ == ANDE_PATH_DIRECT_WAV_PCM) {
                const WavStreamInfo& info = wavReader_.info();
                sr = info.sampleRate;
                ch = info.channelCount;
                enc = mapWavToAndroidEncoding(info);
                bytesPerFrame = std::max(2, info.blockAlign);
                totalDurUs = info.durationUs;
            } else if (pathCode_ == ANDE_PATH_DIRECT_AIFF_PCM) {
                const AiffStreamInfo& info = aiffReader_.info();
                sr = info.sampleRate;
                ch = info.channelCount;
                enc = mapAiffToAndroidEncoding(info);
                bytesPerFrame = std::max(2, info.outputBlockAlign);
                totalDurUs = info.durationUs;
            } else if (pathCode_ == ANDE_PATH_NATIVE_ALAC) {
                const AlacStreamInfo& info = alacDecoder_.info();
                sr = info.sampleRate;
                ch = info.channelCount;
                enc = mapAlacToAndroidEncoding(info);
                bytesPerFrame = std::max(2, info.outputBlockAlign);
                totalDurUs = info.durationUs;
            } else if (pathCode_ == ANDE_PATH_NATIVE_FLAC) {
                const FlacStreamInfo& info = flacDecoder_.info();
                sr = info.sampleRate;
                ch = info.channelCount;
                enc = mapFlacToAndroidEncoding(info);
                bytesPerFrame = std::max(2, info.outputBlockAlign);
                totalDurUs = info.durationUs;
            } else {
                const DsdStreamInfo& info = dsdDecoder_.info();
                sr = dsdDecoder_.outputSampleRate();
                ch = info.channelCount;
                enc = dsdDecoder_.outputAndroidEncoding();
                const int32_t bps = (enc == kAndroidPcm24BitPacked) ? 3 : 4;
                bytesPerFrame = std::max(2, ch * bps);
                totalDurUs = info.durationUs;
            }

            const int32_t maxAligned = static_cast<int32_t>(kMaxPacketBytes - (kMaxPacketBytes % static_cast<size_t>(bytesPerFrame)));
            const int32_t targetPacketBytes = std::min(maxAligned, std::max(bytesPerFrame * 256, bytesPerFrame * 2048));

            int64_t ptsUs = 0;
            bool eos = false;
            const int64_t cpuStart = threadCpuTimeNs();
            const auto wallStart = std::chrono::steady_clock::now();
            int32_t bytesRead = -1;
            if (pathCode_ == ANDE_PATH_DIRECT_WAV_PCM) {
                bytesRead = wavReader_.readFrames(workerScratch_.data(), static_cast<size_t>(targetPacketBytes), &ptsUs, &eos);
            } else if (pathCode_ == ANDE_PATH_DIRECT_AIFF_PCM) {
                bytesRead = aiffReader_.readFrames(workerScratch_.data(), static_cast<size_t>(targetPacketBytes), &ptsUs, &eos);
            } else if (pathCode_ == ANDE_PATH_NATIVE_ALAC) {
                bytesRead = alacDecoder_.readFrames(workerScratch_.data(), static_cast<size_t>(targetPacketBytes), &ptsUs, &eos);
            } else if (pathCode_ == ANDE_PATH_NATIVE_FLAC) {
                bytesRead = flacDecoder_.readFrames(workerScratch_.data(), static_cast<size_t>(targetPacketBytes), &ptsUs, &eos);
            } else {
                bytesRead = dsdDecoder_.readFrames(workerScratch_.data(), static_cast<size_t>(targetPacketBytes), &ptsUs, &eos);
            }
            const auto wallEnd = std::chrono::steady_clock::now();
            const int64_t cpuEnd = threadCpuTimeNs();

            decodeWallTimeNs_.fetch_add(
                std::chrono::duration_cast<std::chrono::nanoseconds>(wallEnd - wallStart).count(),
                std::memory_order_relaxed
            );
            if (cpuEnd > cpuStart) {
                decodeCpuTimeNs_.fetch_add(cpuEnd - cpuStart, std::memory_order_relaxed);
            }

            if (bytesRead < 0) {
                workerError_.store(true, std::memory_order_release);
                break;
            }
            if (bytesRead > 0) {
                bytesDecoded_.fetch_add(bytesRead, std::memory_order_relaxed);
                framesDecoded_.fetch_add(bytesRead / bytesPerFrame, std::memory_order_relaxed);
            }

            if (!pushPacketBlocking(
                    workerScratch_.data(),
                    bytesRead,
                    ptsUs,
                    sr,
                    ch,
                    enc,
                    eos && bytesRead == 0
                )) {
                continue;
            }
            if (eos) {
                if (bytesRead > 0) {
                    pushPacketBlocking(nullptr, 0, totalDurUs, sr, ch, enc, true);
                }
                // Wait cleanly for either seek or close without busy-spinning
                while (!stopRequested_.load(std::memory_order_acquire) &&
                       !seekRequested_.load(std::memory_order_acquire)) {
                    std::unique_lock<std::mutex> lk(queueNotifyMutex_);
                    queueNotFullCv_.wait_for(lk, std::chrono::milliseconds(15));
                }
            }
            continue;
        }

        if (pathCode_ == ANDE_PATH_NDK_MEDIACODEC && extractor_ && codec_) {
            const int64_t cpuStart = threadCpuTimeNs();
            const auto wallStart = std::chrono::steady_clock::now();

            int fed = 0;
            while (!codecInputEos_.load(std::memory_order_acquire) &&
                   !stopRequested_.load(std::memory_order_acquire) &&
                   !seekRequested_.load(std::memory_order_acquire) &&
                   fed < 4) {
                const ssize_t inIdx = AMediaCodec_dequeueInputBuffer(codec_, fed == 0 ? 2000 : 0);
                if (inIdx < 0) break;
                size_t inBufCap = 0;
                uint8_t* inBuf = AMediaCodec_getInputBuffer(codec_, static_cast<size_t>(inIdx), &inBufCap);
                if (!inBuf) break;
                const ssize_t sampleSize = AMediaExtractor_readSampleData(extractor_, inBuf, inBufCap);
                if (sampleSize < 0) {
                    AMediaCodec_queueInputBuffer(codec_, static_cast<size_t>(inIdx), 0, 0, 0,
                                                 AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
                    codecInputEos_.store(true, std::memory_order_release);
                } else {
                    const int64_t ptsUs = AMediaExtractor_getSampleTime(extractor_);
                    AMediaCodec_queueInputBuffer(codec_, static_cast<size_t>(inIdx), 0, static_cast<size_t>(sampleSize),
                                                 static_cast<uint64_t>(std::max<int64_t>(0, ptsUs)), 0);
                    AMediaExtractor_advance(extractor_);
                }
                fed++;
            }

            AMediaCodecBufferInfo bufInfo{};
            const ssize_t outIdx = AMediaCodec_dequeueOutputBuffer(codec_, &bufInfo, fed > 0 ? 500 : 2000);
            if (outIdx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED) {
                AMediaFormat* newFmt = AMediaCodec_getOutputFormat(codec_);
                if (newFmt) {
                    int32_t sr = currentSampleRate_.load(std::memory_order_acquire);
                    int32_t ch = currentChannelCount_.load(std::memory_order_acquire);
                    int32_t enc = currentAndroidEncoding_.load(std::memory_order_acquire);
                    AMediaFormat_getInt32(newFmt, AMEDIAFORMAT_KEY_SAMPLE_RATE, &sr);
                    AMediaFormat_getInt32(newFmt, AMEDIAFORMAT_KEY_CHANNEL_COUNT, &ch);
                    AMediaFormat_getInt32(newFmt, "pcm-encoding", &enc);
                    currentSampleRate_.store(sr > 0 ? sr : 48000, std::memory_order_release);
                    currentChannelCount_.store(ch > 0 ? ch : 2, std::memory_order_release);
                    currentAndroidEncoding_.store(mapMediaCodecPcmEncoding(enc), std::memory_order_release);
                    AMediaFormat_delete(newFmt);
                }
            } else if (outIdx >= 0) {
                size_t outBufSize = 0;
                uint8_t* outBuf = AMediaCodec_getOutputBuffer(codec_, static_cast<size_t>(outIdx), &outBufSize);
                const int32_t sr = currentSampleRate_.load(std::memory_order_acquire);
                const int32_t ch = currentChannelCount_.load(std::memory_order_acquire);
                const int32_t enc = currentAndroidEncoding_.load(std::memory_order_acquire);
                const bool eos = (bufInfo.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) != 0;

                if (outBuf && bufInfo.size > 0 && static_cast<size_t>(bufInfo.offset + bufInfo.size) <= outBufSize) {
                    const uint8_t* payload = outBuf + bufInfo.offset;
                    int32_t remaining = bufInfo.size;
                    int32_t chunkOffset = 0;
                    const int32_t bytesPerSample = (enc == kAndroidPcm16Bit) ? 2 : (enc == kAndroidPcm24BitPacked ? 3 : 4);
                    const int32_t frameBytes = std::max(2, ch * bytesPerSample);
                    const int64_t ptsBase = bufInfo.presentationTimeUs;

                    bytesDecoded_.fetch_add(remaining, std::memory_order_relaxed);
                    framesDecoded_.fetch_add(remaining / frameBytes, std::memory_order_relaxed);

                    while (remaining > 0 &&
                           !stopRequested_.load(std::memory_order_acquire) &&
                           !seekRequested_.load(std::memory_order_acquire)) {
                        int32_t chunk = std::min<int32_t>(remaining, static_cast<int32_t>(kMaxPacketBytes));
                        chunk -= (chunk % frameBytes);
                        if (chunk <= 0) chunk = remaining;
                        const int64_t chunkPtsUs = ptsBase +
                            ((static_cast<int64_t>(chunkOffset) / frameBytes) * 1000000LL) / std::max(8000, sr);
                        pushPacketBlocking(payload + chunkOffset, chunk, chunkPtsUs, sr, ch, enc, false);
                        chunkOffset += chunk;
                        remaining -= chunk;
                    }
                }
                AMediaCodec_releaseOutputBuffer(codec_, static_cast<size_t>(outIdx), false);

                if (eos) {
                    codecOutputEos_.store(true, std::memory_order_release);
                    pushPacketBlocking(nullptr, 0, durationUs_.load(std::memory_order_acquire), sr, ch, enc, true);
                }
            }

            const auto wallEnd = std::chrono::steady_clock::now();
            const int64_t cpuEnd = threadCpuTimeNs();
            decodeWallTimeNs_.fetch_add(
                std::chrono::duration_cast<std::chrono::nanoseconds>(wallEnd - wallStart).count(),
                std::memory_order_relaxed
            );
            if (cpuEnd > cpuStart) {
                decodeCpuTimeNs_.fetch_add(cpuEnd - cpuStart, std::memory_order_relaxed);
            }

            if (codecOutputEos_.load(std::memory_order_acquire)) {
                while (!stopRequested_.load(std::memory_order_acquire) &&
                       !seekRequested_.load(std::memory_order_acquire)) {
                    std::unique_lock<std::mutex> lk(queueNotifyMutex_);
                    queueNotFullCv_.wait_for(lk, std::chrono::milliseconds(15));
                }
            }
        } else {
            break;
        }
    }
    workerRunning_.store(false, std::memory_order_release);
}

int32_t CinencciNativeDecoder::readPacket(
    uint8_t* outBuffer,
    int32_t maxBytes,
    int64_t* outPtsUs,
    int32_t* outSampleRate,
    int32_t* outChannelCount,
    int32_t* outAndroidEncoding,
    int32_t waitMs
) {
    if (!isOpen_.load(std::memory_order_acquire) || !outBuffer || maxBytes <= 0) return -2;

    if (pathCode_ == ANDE_PATH_NATIVE_DSD && !workerRunning_.load(std::memory_order_acquire)) {
        std::lock_guard<std::mutex> lk(lifecycleMutex_);
        if (pathCode_ == ANDE_PATH_NATIVE_DSD && !workerRunning_.load(std::memory_order_acquire) &&
            isOpen_.load(std::memory_order_acquire) && !workerError_.load(std::memory_order_acquire)) {
            stopRequested_.store(false, std::memory_order_release);
            workerRunning_.store(true, std::memory_order_release);
            workerThread_ = std::thread(&CinencciNativeDecoder::workerLoop, this);
        }
    }

    const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(std::max(0, waitMs));
    while (true) {
        if (workerError_.load(std::memory_order_acquire)) return -2;
        const uint64_t w = writeCursor_.load(std::memory_order_acquire);
        const uint64_t r = readCursor_.load(std::memory_order_relaxed);
        if (w > r) {
            const size_t slotIdx = static_cast<size_t>(r % kPacketSlotCount);
            const PreallocatedPacket& slot = ringSlots_[slotIdx];
            const uint64_t expectedGen = seekGeneration_.load(std::memory_order_acquire);
            const uint64_t pktGen = slotGenerations_[slotIdx];

            if (pktGen < expectedGen) {
                readCursor_.store(r + 1, std::memory_order_release);
                std::lock_guard<std::mutex> lk(queueNotifyMutex_);
                queueNotFullCv_.notify_one();
                continue;
            }

            if (outPtsUs) *outPtsUs = slot.ptsUs;
            if (outSampleRate) *outSampleRate = slot.sampleRate;
            if (outChannelCount) *outChannelCount = slot.channelCount;
            if (outAndroidEncoding) *outAndroidEncoding = slot.androidEncoding;

            const bool isEos = slot.isEos;
            const int32_t toCopy = std::min(slot.sizeBytes, maxBytes);
            if (toCopy > 0) {
                std::memcpy(outBuffer, slot.data.data(), static_cast<size_t>(toCopy));
            }
            readCursor_.store(r + 1, std::memory_order_release);
            {
                std::lock_guard<std::mutex> lk(queueNotifyMutex_);
                queueNotFullCv_.notify_one();
            }
            return (isEos && toCopy == 0) ? -1 : toCopy;
        }

        if (!workerRunning_.load(std::memory_order_acquire)) {
            return workerError_.load(std::memory_order_acquire) ? -2 : -1;
        }
        if (std::chrono::steady_clock::now() >= deadline) {
            underrunCount_.fetch_add(1, std::memory_order_relaxed);
            return 0;
        }

        std::unique_lock<std::mutex> lk(queueNotifyMutex_);
        queueNotEmptyCv_.wait_until(lk, deadline);
    }
}

AndeTelemetrySnapshot CinencciNativeDecoder::getTelemetry() const {
    AndeTelemetrySnapshot snap;
    snap.isOpen = isOpen_.load(std::memory_order_acquire);
    snap.pathCode = static_cast<int32_t>(pathCode_);
    snap.neonActive = caps_.hasNeon;
    snap.sampleRate = currentSampleRate_.load(std::memory_order_acquire);
    snap.channelCount = currentChannelCount_.load(std::memory_order_acquire);
    snap.androidEncoding = currentAndroidEncoding_.load(std::memory_order_acquire);
    snap.durationUs = durationUs_.load(std::memory_order_acquire);
    snap.framesDecoded = framesDecoded_.load(std::memory_order_acquire);
    snap.bytesDecoded = bytesDecoded_.load(std::memory_order_acquire);
    snap.decodeWallTimeNs = decodeWallTimeNs_.load(std::memory_order_acquire);
    snap.decodeCpuTimeNs = decodeCpuTimeNs_.load(std::memory_order_acquire);
    snap.peakBufferBytes = peakBufferBytes_.load(std::memory_order_acquire);
    const uint64_t w = writeCursor_.load(std::memory_order_acquire);
    const uint64_t r = readCursor_.load(std::memory_order_acquire);
    snap.queueFillPackets = w >= r ? static_cast<int32_t>(w - r) : 0;
    snap.underrunCount = underrunCount_.load(std::memory_order_acquire);
    return snap;
}

WavDirectBenchmarkResult CinencciNativeDecoder::benchmarkDirectWavReader(
    int32_t bytesPerSample,
    int32_t sampleCount,
    int32_t iterations
) {
    WavDirectBenchmarkResult out;
    const int32_t safeBps = (bytesPerSample == 3 || bytesPerSample == 4) ? bytesPerSample : 2;
    const int32_t safeSamples = std::max(2048, std::min(sampleCount, 262144));
    const int32_t safeIters = std::max(1, std::min(iterations, 250));
    const int32_t channels = 2;
    const int32_t sampleRate = 96000;
    const int32_t frameCount = safeSamples / channels;
    const int32_t dataBytes = frameCount * channels * safeBps;

    // Create an anonymous POSIX tmpfile fd (no path permission issues on Android)
    std::FILE* tmp = std::tmpfile();
    if (!tmp) return out;
    const int fd = fileno(tmp);
    if (fd < 0) {
        std::fclose(tmp);
        return out;
    }

    uint8_t header[44]{};
    std::memcpy(header + 0, "RIFF", 4);
    writeLe32(header + 4, static_cast<uint32_t>(36 + dataBytes));
    std::memcpy(header + 8, "WAVE", 4);
    std::memcpy(header + 12, "fmt ", 4);
    writeLe32(header + 16, 16u);
    writeLe16(header + 20, safeBps == 4 ? 3u : 1u); // PCM or IEEE Float
    writeLe16(header + 22, static_cast<uint16_t>(channels));
    writeLe32(header + 24, static_cast<uint32_t>(sampleRate));
    writeLe32(header + 28, static_cast<uint32_t>(sampleRate * channels * safeBps));
    writeLe16(header + 32, static_cast<uint16_t>(channels * safeBps));
    writeLe16(header + 34, static_cast<uint16_t>(safeBps * 8));
    std::memcpy(header + 36, "data", 4);
    writeLe32(header + 40, static_cast<uint32_t>(dataBytes));

    std::vector<uint8_t> payload(static_cast<size_t>(dataBytes), 0x2Au);
    std::vector<uint8_t> readBuf(kMaxPacketBytes, 0);

    if (std::fwrite(header, 1, 44, tmp) != 44 ||
        std::fwrite(payload.data(), 1, payload.size(), tmp) != payload.size() ||
        std::fflush(tmp) != 0) {
        std::fclose(tmp);
        return out;
    }

    CinencciWavPcmReader reader;
    if (!reader.openFd(fd, 0, static_cast<int64_t>(44 + dataBytes))) {
        std::fclose(tmp);
        return out;
    }

    int64_t totalRead = 0;
    const int64_t cpuStart = threadCpuTimeNs();
    const auto wallStart = std::chrono::steady_clock::now();

    for (int32_t it = 0; it < safeIters; ++it) {
        reader.seekUs(0);
        bool eos = false;
        while (!eos) {
            int64_t pts = 0;
            const int32_t n = reader.readFrames(readBuf.data(), readBuf.size(), &pts, &eos);
            if (n <= 0) break;
            totalRead += n;
        }
    }

    const auto wallEnd = std::chrono::steady_clock::now();
    const int64_t cpuEnd = threadCpuTimeNs();

    reader.close();
    std::fclose(tmp);

    const double wallMs = std::max(0.001, std::chrono::duration<double, std::milli>(wallEnd - wallStart).count());
    const double cpuMs = cpuEnd > cpuStart ? static_cast<double>(cpuEnd - cpuStart) / 1e6 : 0.0;
    const double totalMb = static_cast<double>(totalRead) / (1024.0 * 1024.0);

    out.success = totalRead > 0;
    out.sampleRate = sampleRate;
    out.channelCount = channels;
    out.bitsPerSample = safeBps * 8;
    out.totalBytesRead = totalRead;
    out.directWallMs = wallMs;
    out.directCpuMs = cpuMs;
    out.directThroughputMbPerSec = totalMb / (wallMs / 1000.0);
    out.peakBufferBytes = static_cast<int64_t>(readBuf.size());
    return out;
}

} // namespace cinencci
