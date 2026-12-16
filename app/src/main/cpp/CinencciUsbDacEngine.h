#ifndef CINENCCI_USB_DAC_ENGINE_H
#define CINENCCI_USB_DAC_ENGINE_H

#include "LockFreeRingBuffer.h"
#include <libusb.h>
#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

namespace cinencci {

enum UsbStreamMode : int32_t {
    USB_STREAM_PCM = 0,
    USB_STREAM_DOP = 1,
    USB_STREAM_NATIVE_DSD = 2
};

struct UsbAltSettingProfile {
    int32_t interfaceNumber = -1;
    int32_t altSetting = 0;
    int32_t uacVersion = 2; // 1 = UAC1, 2 = UAC2, 3 = UAC3
    int32_t terminalLink = 0;
    int32_t clockSourceId = 0;
    int32_t featureUnitId = 0;
    int32_t selectorUnitId = 0;
    int32_t selectorPinIndex = 1;
    uint8_t outEndpointAddr = 0;
    uint8_t fbEndpointAddr = 0;
    int32_t maxPacketBytes = 0;
    int32_t isoInterval = 1;
    int32_t syncType = 0; // 1 = async, 2 = adaptive, 3 = sync
    int32_t channels = 2;
    int32_t subslotSize = 4;
    int32_t bitResolution = 24;
    bool isRawDsdFormat = false;
    std::vector<int32_t> discreteRates;
    int32_t continuousMinRate = 0;
    int32_t continuousMaxRate = 0;

    bool supportsRate(int32_t sr) const {
        if (sr <= 0 || sr > 768000) return false;
        if (continuousMaxRate > 0 && sr >= continuousMinRate && sr <= continuousMaxRate) return true;
        for (int32_t r : discreteRates) {
            if (r == sr) return true;
        }
        return false;
    }
};

struct UsbDacTelemetrySnapshot {
    bool isDeviceOpen = false;
    bool isStreaming = false;
    bool isPaused = false;
    bool isDisconnected = false;

    int32_t vendorId = 0;
    int32_t productId = 0;
    int32_t uacVersion = 0; // 1, 2, 3
    int32_t usbSpeedCode = 0; // libusb_speed
    int32_t acInterface = -1;
    int32_t asInterface = -1;
    int32_t altSetting = 0;

    int32_t sampleRate = 0;
    int32_t channels = 2;
    int32_t subslotBytes = 4;
    int32_t bitResolution = 24;
    int32_t maxPacketBytes = 0;
    int32_t packetsPerSecond = 1000;
    bool hasFeedbackEndpoint = false;
    bool isAsyncMode = false;
    uint32_t feedbackFreqQ16 = 0;

    int32_t featureUnitId = 0;
    bool hasHardwareVolume = false;
    float hardwareVolumeFraction = 1.0f;
    int32_t hardwareVolumeRaw16 = 0;
    bool isKtMicroQuirkApplied = false;

    uint64_t isoTransfersSubmitted = 0;
    uint64_t isoTransfersCompleted = 0;
    uint64_t isoTransferErrors = 0;
    uint64_t underrunEvents = 0;
    uint64_t framesWrittenToRing = 0;
    uint64_t framesSentToUsb = 0;
    int32_t lastLibusbError = 0;
    int32_t ringFilledFrames = 0;
    int32_t estimatedLatencyMs = 0;
    bool isRawDsdActive = false;
    bool isDopActive = false;

    std::string diagnosticSummary;
};

/**
 * Userspace UAC1 / UAC2 / UAC3 USB Audio Class driver built on libusb.
 * Wraps an Android UsbDeviceConnection file descriptor cleanly via libusb_wrap_sys_device()
 * without modifying or calling Android AudioTrack / AAudio.
 */
class CinencciUsbDacEngine {
public:
    static constexpr int32_t NUM_ISO_OUT_TRANSFERS = 16;
    static constexpr int32_t NUM_ISO_FB_TRANSFERS = 4;
    static constexpr int32_t MAX_PCM_SAMPLE_RATE = 768000;

    CinencciUsbDacEngine();
    ~CinencciUsbDacEngine();

    CinencciUsbDacEngine(const CinencciUsbDacEngine&) = delete;
    CinencciUsbDacEngine& operator=(const CinencciUsbDacEngine&) = delete;

    /**
     * Wraps open Android USB FD, parses UAC topology & descriptors (up to 768 kHz / Native DSD / DoP),
     * claims AC + Playback AS interfaces, keeps DAC muted while switching alt-setting & settling clock,
     * configures Feature Unit cleanly, and starts ISO transfers.
     */
    bool openAndStart(
        int32_t sysFd,
        const uint8_t* rawDescriptors,
        int32_t rawDescLen,
        int32_t vendorId,
        int32_t productId,
        int32_t requestedSampleRate,
        int32_t requestedChannels,
        int32_t requestedBits,
        bool hardwareVolumeMode,
        float initialVolumeFraction,
        int32_t streamMode = USB_STREAM_PCM,
        bool startPaused = false
    );

    bool pause();
    bool resume();
    bool flush();
    bool drain(int32_t timeoutMs = 1500);
    void abortWrites();
    void stopAndClose();

    void setHardwareVolume(float fraction);
    void setDuckGain(float gain);

    /**
     * Writes pre-packed PCM matching activeSubslotBytes() and activeChannels().
     * Blocks briefly while ring buffer is full and exits cleanly on abort/close/disconnect.
     */
    int32_t writeRawBytes(const uint8_t* data, int32_t byteCount);

    UsbDacTelemetrySnapshot getTelemetry();
    std::string getDiagnosticLog();

    int32_t getActualSampleRate() const { return actualSampleRate_.load(std::memory_order_acquire); }
    int32_t getActualChannels() const { return actualChannels_.load(std::memory_order_acquire); }
    int32_t getActualSubslotBytes() const { return actualSubslotBytes_.load(std::memory_order_acquire); }
    int32_t getActualBitResolution() const { return actualBitResolution_.load(std::memory_order_acquire); }
    bool isDeviceDisconnected() const { return isDisconnected_.load(std::memory_order_acquire); }

private:
    struct AcTerminalInfo {
        int32_t id = 0;
        uint8_t subtype = 0;
        uint16_t terminalType = 0;
        int32_t sourceId = 0;
        int32_t clockId = 0;
        std::vector<int32_t> sourceIds;
        std::vector<uint32_t> controls;
        bool hasMasterMute = false;
        bool hasMasterVolume = false;
        bool hasChannelMute = false;
        bool hasChannelVolume = false;
    };

    struct AcClockInfo {
        int32_t id = 0;
        uint8_t subtype = 0; // 0x0A Clock Source, 0x0B Clock Selector, 0x0C Multiplier
        uint8_t bmAttributes = 0;
        uint8_t bmControls = 0;
        std::vector<int32_t> pinClockIds;
        std::vector<int32_t> supportedRates;
    };

    struct ParsedTopology {
        int32_t acInterface = -1;
        int32_t uacVersion = 2; // 1, 2, 3
        std::vector<AcTerminalInfo> entities;
        std::vector<AcClockInfo> clocks;
        std::vector<UsbAltSettingProfile> outProfiles;
        std::vector<int32_t> allCandidateRates;
    };

    void appendLog(const std::string& line);
    bool parseRawConfigurationDescriptors(const uint8_t* raw, int32_t len, ParsedTopology& out);
    void queryUac2ClockRangesLocked(ParsedTopology& topo);
    int32_t resolveActualClockSourceId(const ParsedTopology& topo, int32_t startClockId, int32_t& outSelectorId, int32_t& outSelectorPin);
    void resolvePathUnits(const ParsedTopology& topo, UsbAltSettingProfile& prof);
    const UsbAltSettingProfile* selectBestProfile(
        const ParsedTopology& topo,
        int32_t reqRate,
        int32_t reqChannels,
        int32_t reqBits,
        int32_t reqStreamMode,
        int32_t& outSelectedRate
    );

    bool claimAudioInterfacesLocked(int32_t acIf, int32_t asIf);
    bool configureClockLocked(const UsbAltSettingProfile& prof, int32_t sampleRate);
    void configureFeatureUnitLocked(const UsbAltSettingProfile& prof, bool enableHwVolume, float hwVolFrac, bool isKtMicro, bool startMuted);
    void setFeatureUnitMuteLocked(bool mute, int32_t channels);
    bool startIsoTransfersLocked();
    void stopIsoTransfersAndThreads();

    static void LIBUSB_CALL onIsoOutTransferComplete(struct libusb_transfer* transfer);
    static void LIBUSB_CALL onIsoFbTransferComplete(struct libusb_transfer* transfer);

    void handleIsoOutTransfer(struct libusb_transfer* transfer);
    void handleIsoFbTransfer(struct libusb_transfer* transfer);
    void fillIsoOutPacket(uint8_t* dst, int32_t& outLenBytes);
    void eventLoopThreadFn();

    int32_t computePacketsPerSecond(int32_t usbSpeed, int32_t bInterval) const;

    std::mutex apiMutex_;
    std::mutex logMutex_;
    std::vector<std::string> logLines_;

    libusb_context* usbCtx_ = nullptr;
    libusb_device_handle* devHandle_ = nullptr;
    bool acClaimed_ = false;
    bool asClaimed_ = false;
    int32_t claimedAcIntf_ = -1;
    int32_t claimedAsIntf_ = -1;

    LockFreeRingBuffer ringBuffer_{1u << 22}; // 4 MiB lock-free PCM ring buffer (up to 32-bit / 768 kHz headroom)

    std::vector<libusb_transfer*> outTransfers_;
    std::vector<std::vector<uint8_t>> outTransferBuffers_;
    std::vector<libusb_transfer*> fbTransfers_;
    std::vector<std::vector<uint8_t>> fbTransferBuffers_;

    std::atomic<int32_t> activeInflightTransfers_{0};
    std::thread eventThread_;
    std::atomic<bool> eventThreadRunning_{false};
    std::atomic<bool> stopRequested_{false};

    std::atomic<bool> isOpen_{false};
    std::atomic<bool> isStreaming_{false};
    std::atomic<bool> isPaused_{false};
    std::atomic<bool> isDisconnected_{false};
    std::atomic<bool> abortWrites_{false};
    std::atomic<bool> hwVolumeEnabled_{false};

    std::atomic<int32_t> vendorId_{0};
    std::atomic<int32_t> productId_{0};
    std::atomic<int32_t> uacVersion_{2};
    std::atomic<int32_t> usbSpeedCode_{LIBUSB_SPEED_UNKNOWN};
    std::atomic<int32_t> selectedAltSetting_{0};
    std::atomic<int32_t> actualSampleRate_{48000};
    std::atomic<int32_t> actualChannels_{2};
    std::atomic<int32_t> actualSubslotBytes_{2};
    std::atomic<int32_t> actualBitResolution_{16};
    std::atomic<int32_t> maxPacketBytes_{0};
    std::atomic<int32_t> packetsPerSecond_{1000};
    std::atomic<int32_t> packetsPerTransfer_{8};

    uint8_t outEndpointAddr_ = 0;
    uint8_t fbEndpointAddr_ = 0;
    bool isAsyncMode_ = false;
    int32_t featureUnitId_ = 0;
    int16_t volMinDb256_ = static_cast<int16_t>(-127 * 256);
    int16_t volMaxDb256_ = 0;
    int16_t volResDb256_ = 256;
    bool hasHardwareVol_ = false;
    std::atomic<float> hwVolumeFraction_{1.0f};
    std::atomic<int32_t> hwVolumeRaw16_{0};
    std::atomic<float> duckGain_{1.0f};
    std::atomic<bool> isKtMicro_{false};

    // Adaptive async rate accumulation (Q16.16 samples per USB packet)
    std::atomic<uint32_t> nominalSamplesPerPktQ16_{0};
    std::atomic<uint32_t> minSamplesPerPktQ16_{0};
    std::atomic<uint32_t> maxSamplesPerPktQ16_{0};
    std::atomic<uint32_t> currentSamplesPerPktQ16_{0};
    uint32_t phaseAccumulatorQ16_ = 0;

    std::atomic<uint64_t> isoSubmitted_{0};
    std::atomic<uint64_t> isoCompleted_{0};
    std::atomic<uint64_t> isoErrors_{0};
    std::atomic<uint64_t> underruns_{0};
    std::atomic<uint64_t> framesWrittenRing_{0};
    std::atomic<uint64_t> framesSentUsb_{0};
    std::atomic<int32_t> lastLibusbError_{0};
    std::atomic<int32_t> activeStreamMode_{USB_STREAM_PCM};
    std::atomic<bool> dopIdleOddFrame_{false};
    std::atomic<bool> featureUnitMuted_{false};

    std::mutex ringNotifyMutex_;
    std::condition_variable ringSpaceCv_;
    std::condition_variable ringDrainCv_;
    std::atomic<int32_t> writeWaiters_{0};
    std::atomic<int32_t> drainWaiters_{0};
    std::atomic<int32_t> pcmFadeTotalFrames_{0};
    std::atomic<int32_t> pcmFadeRemainingFrames_{0};
    std::atomic<bool> awaitingPrefill_{false};
    std::atomic<bool> unmutePending_{false};
    std::atomic<size_t> prefillThresholdBytes_{0};

    std::vector<uint8_t> scratchChunk_;
};

} // namespace cinencci

#endif // CINENCCI_USB_DAC_ENGINE_H
