#ifndef CINENCCI_SOFA_READER_H
#define CINENCCI_SOFA_READER_H

#include <cstdint>
#include <string>
#include <vector>

namespace cinencci {

struct CinencciSofaData {
    static constexpr int32_t kMaxLoadedDirs = 2048;
    static constexpr int32_t kMaxLoadedIrLen = 512;

    bool valid = false;
    bool isFrequencyDomain = false;
    bool isDirectivityOnly = false;
    bool wasSpatiallyThinned = false;
    bool wasWindowTrimmed = false;

    int32_t originalNumMeasurements = 0;
    int32_t loadedNumMeasurements = 0;
    int32_t numReceivers = 2;       // 1 for SourceDirectivity, 2 for binaural HRIR
    int32_t originalIrLength = 0;
    int32_t loadedIrLength = 0;     // <= kMaxLoadedIrLen
    int32_t sampleRate = 48000;
    int32_t onsetTrimOffsetSamples = 0;

    std::string title;
    std::string databaseName;
    std::string dataType;
    std::string conventions;
    std::string warningMessage;
    std::string errorMessage;

    // Row-major: loadedNumMeasurements x numReceivers x loadedIrLength
    std::vector<float> irData;
    // Row-major: loadedNumMeasurements x 2 [azimuthDeg, elevationDeg]
    std::vector<float> dirsDeg;
};

/**
 * Memory-bounded streaming SOFA reader supporting:
 * - NetCDF-4 / HDF5 (Superblock v0/v1/v2/v3, Object Headers v1/v2, Dense Attrs,
 *   Multi-level Chunk B-trees v1 & v2, Fixed/Extensible Arrays, Compact/Contiguous/Single/Implicit,
 *   Deflate + Shuffle + Fletcher32 pipelines, 64-bit file offsets)
 * - Classic NetCDF-3 / 64-bit Offset / NetCDF-5
 * - SimpleFreeFieldHRIR (FIR, R>=2), GeneralFIR, SourceDirectivity (R=1), and TF (Data.Real/Data.Imag)
 * - Stratified spherical spatial thinning to <=2048 directions BEFORE allocating full IR arrays
 * - Common acoustic onset alignment so long IRs (e.g. loudspeaker/room SOFAs) never truncate early
 */
CinencciSofaData loadSofaFileStreaming(const std::string& path);

} // namespace cinencci

#endif // CINENCCI_SOFA_READER_H
