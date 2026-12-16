#ifndef CINENCCI_SPATIAL_ENGINE_H
#define CINENCCI_SPATIAL_ENGINE_H

#include <atomic>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

namespace cinencci {

enum SpatialModeId : int32_t {
    SPATIAL_MODE_BINAURAL_3D = 0,
    SPATIAL_MODE_VIRTUAL_SPEAKER = 1,
    SPATIAL_MODE_SURROUND = 2,
    SPATIAL_MODE_AMBISONICS = 3,
    SPATIAL_MODE_ROOM_ACOUSTICS = 4,
    SPATIAL_MODE_HEAD_TRACKING = 5,
    SPATIAL_MODE_SOFA = 6
};

enum VirtualSpeakerLayoutId : int32_t {
    VIRTUAL_LAYOUT_STEREO_2_0 = 0,
    VIRTUAL_LAYOUT_QUAD_4_0 = 1
};

enum SurroundLayoutId : int32_t {
    SURROUND_LAYOUT_5_1 = 0,
    SURROUND_LAYOUT_7_1 = 1
};

enum AmbiChannelOrderId : int32_t {
    AMBI_ORDER_ACN = 0,
    AMBI_ORDER_FUMA = 1
};

enum AmbiNormId : int32_t {
    AMBI_NORM_N3D = 0,
    AMBI_NORM_SN3D = 1,
    AMBI_NORM_FUMA = 2
};

struct SpatialEngineConfig {
    bool enabled = false;
    int32_t mode = SPATIAL_MODE_BINAURAL_3D;
    int32_t sampleRate = 48000;
    int32_t inputChannels = 2;
    int32_t outputChannels = 2;
    bool hrtfInterpolationEnabled = true;

    // Virtual Speaker
    int32_t virtualLayout = VIRTUAL_LAYOUT_STEREO_2_0;
    bool virtualSpeakerBinauralOut = true;
    float speakerAngleDeg = 30.0f;
    float speakerSeparation = 1.0f;
    float phantomCenterGain = 1.0f;

    // Surround
    int32_t surroundLayout = SURROUND_LAYOUT_5_1;
    bool surroundUseBinauralForStereoOut = true;
    bool surroundAllowPhysicalMultichannel = false;

    // Ambisonics
    int32_t ambisonicsOrder = 1;
    int32_t ambisonicsChannelOrder = AMBI_ORDER_ACN;
    int32_t ambisonicsNorm = AMBI_NORM_SN3D;
    bool ambisonicsDecodeToBinaural = true;
    float sceneYawDeg = 0.0f;
    float scenePitchDeg = 0.0f;
    float sceneRollDeg = 0.0f;

    // Binaural 3D
    float azimuthOffsetDeg = 0.0f;
    float elevationOffsetDeg = 0.0f;
    float sourceDistanceMeters = 1.5f;
    float stereoSpread = 1.0f;

    // Room Acoustics
    bool roomEnabled = false;
    float roomSize = 0.45f;
    float roomAbsorption = 0.40f;
    float roomReverbTimeSec = 0.65f;
    float roomWetDryMix = 0.25f;

    // Head Tracking
    bool headTrackingEnabled = false;
};

struct SofaLoadStatus {
    bool isCustomLoaded = false;
    bool isValid = true;
    int32_t numMeasurements = 0;
    int32_t numReceivers = 2;
    int32_t irLength = 0;
    int32_t sampleRate = 48000;
    std::string title;
    std::string databaseName;
    std::string errorMessage;
};

struct SpatialTelemetry {
    bool isInitialized = false;
    bool isActive = false;
    int32_t activeMode = SPATIAL_MODE_BINAURAL_3D;
    int32_t sampleRate = 48000;
    int32_t inputChannels = 2;
    int32_t outputChannels = 2;
    int32_t activeOrder = 0;
    bool usingCustomSofa = false;
    bool headTrackingApplied = false;
    int32_t hrirDirectionCount = 0;
    int32_t hrirFilterLength = 0;
    float lastYawDeg = 0.0f;
    float lastPitchDeg = 0.0f;
    float lastRollDeg = 0.0f;
    float estimatedMaxItdMs = 0.65f;
    std::string validationWarning;
};

class CinencciSpatialEngine {
public:
    static constexpr int32_t kMaxSupportedChannels = 16;
    static constexpr int32_t kMaxHrirLen = 512;
    static constexpr int32_t kMaxBlockFrames = 4096;
    static constexpr int32_t kMaxEarlyTaps = 36;
    static constexpr int32_t kNumFdnLines = 4;
    static constexpr int32_t kMaxFdnDelay = 8192;

    CinencciSpatialEngine();
    ~CinencciSpatialEngine();

    CinencciSpatialEngine(const CinencciSpatialEngine&) = delete;
    CinencciSpatialEngine& operator=(const CinencciSpatialEngine&) = delete;

    bool configure(const SpatialEngineConfig& cfg);
    bool loadSofaFile(const std::string& path);
    void clearCustomSofa();
    SofaLoadStatus getSofaStatus() const;
    SpatialTelemetry getTelemetry() const;

    void setHeadOrientation(float yawDeg, float pitchDeg, float rollDeg);
    void resetState();

    int32_t processInterleaved(
        const float* inputInterleaved,
        int32_t numInputFrames,
        float* outputInterleaved,
        int32_t maxOutputFrames
    );

private:
    struct HrirPairKernel {
        std::vector<float> left;
        std::vector<float> right;
        int32_t length = 0;
    };

    struct DelayHistory {
        std::vector<float> ring;
        int32_t writePos = 0;
    };

    struct EarlyTap {
        int32_t delaySamples = 0;
        float gainL = 0.0f;
        float gainR = 0.0f;
    };

    void loadDefaultKemarHrirsLocked();
    void rebuildResampledHrirBankLocked(int32_t targetSampleRate);
    void rebuildProcessingKernelsLocked();
    void rebuildEarlyReflectionsLocked();
    void computeSingleHrirKernelLocked(float azimuthDeg, float elevationDeg, HrirPairKernel& outKernel) const;
    void computeSingleDirectivityIrLocked(float azimuthDeg, float elevationDeg, std::vector<float>& outIr) const;
    void convolveHrirBlock(
        const float* inMono,
        int32_t numFrames,
        int32_t kernelIdx,
        const HrirPairKernel& kernel,
        float gain,
        float* outLeft,
        float* outRight
    );
    void applyDistanceAndAirFilter(int32_t frames, float distanceMeters);
    void applyRoomAcoustics(float* left, float* right, int32_t frames);
    static void rotateDirectionDeg(
        float aziDeg, float elevDeg,
        float yawDeg, float pitchDeg, float rollDeg,
        float& outAziDeg, float& outElevDeg
    );

    mutable std::mutex mutex_;
    SpatialEngineConfig config_{};
    bool initialized_ = false;
    std::string validationWarning_;
    std::string sofaInfoNote_;

    // Raw source HRIRs (built-in KEMAR or custom 2-receiver SOFA)
    bool customSofaActive_ = false;
    SofaLoadStatus customSofaStatus_{};
    int32_t rawHrirDirs_ = 0;
    int32_t rawHrirLen_ = 0;
    int32_t rawHrirFs_ = 48000;
    std::vector<float> rawHrirData_;      // rawHrirDirs x 2 x rawHrirLen
    std::vector<float> rawHrirDirsDeg_;   // rawHrirDirs x 2 [azi, elev]

    // Optional R=1 SourceDirectivity (loudspeaker radiation) cascaded with binaural KEMAR
    bool customDirectivityActive_ = false;
    int32_t rawDirDirs_ = 0;
    int32_t rawDirLen_ = 0;
    int32_t rawDirFs_ = 48000;
    std::vector<float> rawDirData_;       // rawDirDirs x rawDirLen
    std::vector<float> rawDirDirsDeg_;    // rawDirDirs x 2 [azi, elev]
    int32_t activeDirDirs_ = 0;
    int32_t activeDirLen_ = 0;
    std::vector<float> activeDirData_;
    std::vector<float> activeDirDirsDeg_;

    // Resampled & FFT-ready HRIRs matching current config_.sampleRate
    int32_t activeHrirDirs_ = 0;
    int32_t activeHrirLen_ = 0;
    int32_t hrtfFftSize_ = 512;
    std::vector<float> activeHrirData_;
    std::vector<float> activeHrirDirsDeg_;
    std::vector<float> activeItdsSec_;
    std::vector<float> hrtfFreqVec_;
    std::vector<float> activeHrtfsComplex_; // stored as interleaved float_complex (re, im)
    float estimatedMaxItdMs_ = 0.65f;

    // Precomputed HRIR kernels for active sources (max kMaxSupportedChannels sources)
    std::vector<HrirPairKernel> sourceKernels_;
    std::vector<float> sourceAzimuthDeg_;
    std::vector<float> sourceElevationDeg_;
    std::vector<float> sourceBaseGain_;
    std::vector<DelayHistory> firHistories_;

    // Distance air-absorption filter state (1-pole LPF per channel)
    std::vector<float> airLpState_;

    // Ambisonics buffers & precomputed decoding matrices (zero-alloc on audio path)
    uint64_t hrirBankGen_ = 0;
    int32_t cachedAmbiOrder_ = 0;
    int32_t cachedAmbiSampleRate_ = 0;
    uint64_t cachedAmbiHrirGen_ = 0;
    int32_t activeAmbiOrder_ = 1;
    int32_t activeNumSh_ = 4;
    std::vector<HrirPairKernel> ambiBinauralFilters_; // activeNumSh kernels (L/R IR per SH channel)
    std::vector<float> ambiSpeakerDecMtx_;            // outputChannels x activeNumSh
    std::vector<float> ambiRotMtx_;                   // activeNumSh x activeNumSh
    std::vector<float> shScratchIn_;                  // activeNumSh x kMaxBlockFrames (planar)
    std::vector<float> shScratchRot_;                 // activeNumSh x kMaxBlockFrames (planar)

    // Preallocated multichannel scratch buffers
    std::vector<float> srcPlanar_;                    // kMaxSupportedChannels x kMaxBlockFrames
    std::vector<float> outLeftScratch_;               // kMaxBlockFrames
    std::vector<float> outRightScratch_;              // kMaxBlockFrames

    // Room Acoustics state (IMS Shoebox early taps + 4-channel FDN late tail)
    std::vector<EarlyTap> earlyTaps_;
    std::vector<float> earlyRingL_;
    std::vector<float> earlyRingR_;
    int32_t earlyRingWrite_ = 0;
    float fdnBuffers_[kNumFdnLines][kMaxFdnDelay]{};
    int32_t fdnWriteIdx_[kNumFdnLines]{};
    float fdnLpState_[kNumFdnLines]{};
    int32_t fdnDelays_[kNumFdnLines] = {1559, 1987, 2371, 2857};
    float fdnFeedbackGain_ = 0.45f;
    float fdnDampingCoeff_ = 0.35f;

    // Real-time lock-free head orientation updated by Android SensorManager
    std::atomic<float> headYawDeg_{0.0f};
    std::atomic<float> headPitchDeg_{0.0f};
    std::atomic<float> headRollDeg_{0.0f};
    float lastAppliedYaw_ = 0.0f;
    float lastAppliedPitch_ = 0.0f;
    float lastAppliedRoll_ = 0.0f;
};

} // namespace cinencci

#endif // CINENCCI_SPATIAL_ENGINE_H
