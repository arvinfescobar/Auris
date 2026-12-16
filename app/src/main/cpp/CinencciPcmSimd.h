#ifndef CINENCCI_PCM_SIMD_H
#define CINENCCI_PCM_SIMD_H

#include <cstddef>
#include <cstdint>
#include <string>

namespace cinencci {

struct CpuSimdCapabilities {
    bool isArm64 = false;
    bool hasNeon = false;
    int32_t cpuCores = 1;
    std::string architecture = "unknown";
};

struct SimdBenchmarkResult {
    bool isArm64 = false;
    bool hasNeon = false;
    int32_t iterations = 0;
    int32_t sampleCount = 0;
    double simdWallMs = 0.0;
    double simdCpuMs = 0.0;
    double simdThroughputMbPerSec = 0.0;
    double scalarWallMs = 0.0;
    double scalarCpuMs = 0.0;
    double scalarThroughputMbPerSec = 0.0;
    int64_t peakBufferBytes = 0;
    float checksum = 0.0f;
};

/**
 * Runtime CPU capability query via Linux auxv (AT_HWCAP / HWCAP_ASIMD on ARM64).
 */
CpuSimdCapabilities detectCpuSimdCapabilities();

/**
 * Converts signed 16-bit PCM to normalized [-1.0, 1.0) IEEE float32.
 */
void convertI16ToF32(const int16_t* src, float* dst, size_t sampleCount, bool useSimd);

/**
 * Converts packed 24-bit little-endian signed PCM (3 bytes/sample) to normalized float32.
 */
void convertI24PackedToF32(const uint8_t* src, float* dst, size_t sampleCount, bool useSimd);

/**
 * Converts signed 32-bit PCM to normalized float32.
 */
void convertI32ToF32(const int32_t* src, float* dst, size_t sampleCount, bool useSimd);

/**
 * Converts normalized float32 [-1.0, 1.0] to saturated signed 16-bit PCM.
 */
void convertF32ToI16(const float* src, int16_t* dst, size_t sampleCount, bool useSimd);

/**
 * Converts normalized float32 [-1.0, 1.0] to saturated signed 32-bit PCM.
 */
void convertF32ToI32(const float* src, int32_t* dst, size_t sampleCount, bool useSimd);

/**
 * Computes maximum absolute sample magnitude across [sampleCount] floats.
 */
float computePeakMagnitude(const float* src, size_t sampleCount, bool useSimd);

/**
 * Runs a real, reproducible native benchmark comparing NEON/SIMD vs Scalar kernels
 * on preallocated buffers, measuring wall time, thread CPU time, and MB/s throughput.
 */
SimdBenchmarkResult benchmarkSimdKernels(int32_t iterations, int32_t sampleCount);

} // namespace cinencci

#endif // CINENCCI_PCM_SIMD_H
