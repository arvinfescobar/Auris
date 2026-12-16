#include "CinencciPcmSimd.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <ctime>
#include <unistd.h>
#include <vector>

#if defined(__linux__) || defined(__ANDROID__)
#include <sys/auxv.h>
#if defined(__aarch64__)
#include <asm/hwcap.h>
#endif
#endif

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#endif

namespace cinencci {

namespace {

inline double threadCpuTimeMs() {
    struct timespec ts {};
    if (clock_gettime(CLOCK_THREAD_CPUTIME_ID, &ts) == 0) {
        return static_cast<double>(ts.tv_sec) * 1000.0 + static_cast<double>(ts.tv_nsec) / 1e6;
    }
    return 0.0;
}

inline int16_t clampF32ToI16(float x) {
    const float clamped = std::max(-1.0f, std::min(1.0f, x));
    const float scaled = clamped * 32767.0f;
    return static_cast<int16_t>(std::lrintf(scaled));
}

inline int32_t clampF32ToI32(float x) {
    const double clamped = std::max(-1.0, std::min(1.0, static_cast<double>(x)));
    const double scaled = clamped * 2147483647.0;
    return static_cast<int32_t>(std::llrint(scaled));
}

} // namespace

CpuSimdCapabilities detectCpuSimdCapabilities() {
    CpuSimdCapabilities caps;
    long cores = sysconf(_SC_NPROCESSORS_ONLN);
    caps.cpuCores = cores > 0 ? static_cast<int32_t>(cores) : 1;

#if defined(__aarch64__)
    caps.isArm64 = true;
    caps.architecture = "arm64-v8a";
    const unsigned long hwcap = getauxval(AT_HWCAP);
#ifdef HWCAP_ASIMD
    caps.hasNeon = (hwcap & HWCAP_ASIMD) != 0;
#else
    caps.hasNeon = true;
#endif
#elif defined(__arm__)
    caps.isArm64 = false;
    caps.architecture = "armeabi-v7a";
#if defined(__ARM_NEON)
    const unsigned long hwcap = getauxval(AT_HWCAP);
#ifdef HWCAP_NEON
    caps.hasNeon = (hwcap & HWCAP_NEON) != 0;
#else
    caps.hasNeon = true;
#endif
#else
    caps.hasNeon = false;
#endif
#elif defined(__x86_64__)
    caps.isArm64 = false;
    caps.hasNeon = false;
    caps.architecture = "x86_64";
#elif defined(__i386__)
    caps.isArm64 = false;
    caps.hasNeon = false;
    caps.architecture = "x86";
#else
    caps.isArm64 = false;
    caps.hasNeon = false;
    caps.architecture = "unknown";
#endif

    return caps;
}

void convertI16ToF32(const int16_t* src, float* dst, size_t sampleCount, bool useSimd) {
    if (!src || !dst || sampleCount == 0) return;
    constexpr float kInv32768 = 1.0f / 32768.0f;
    size_t i = 0;

#if defined(__ARM_NEON) || defined(__aarch64__)
    if (useSimd && sampleCount >= 8) {
        const float32x4_t scale = vdupq_n_f32(kInv32768);
        for (; i + 8 <= sampleCount; i += 8) {
            const int16x8_t v16 = vld1q_s16(src + i);
            const int32x4_t lo32 = vmovl_s16(vget_low_s16(v16));
            const int32x4_t hi32 = vmovl_s16(vget_high_s16(v16));
            const float32x4_t flo = vmulq_f32(vcvtq_f32_s32(lo32), scale);
            const float32x4_t fhi = vmulq_f32(vcvtq_f32_s32(hi32), scale);
            vst1q_f32(dst + i, flo);
            vst1q_f32(dst + i + 4, fhi);
        }
    }
#else
    (void)useSimd;
#endif

    for (; i < sampleCount; ++i) {
        dst[i] = static_cast<float>(src[i]) * kInv32768;
    }
}

void convertI24PackedToF32(const uint8_t* src, float* dst, size_t sampleCount, bool useSimd) {
    if (!src || !dst || sampleCount == 0) return;
    constexpr float kInv8388608 = 1.0f / 8388608.0f;
    size_t i = 0;

#if defined(__ARM_NEON) || defined(__aarch64__)
    if (useSimd && sampleCount >= 4) {
        const float32x4_t scale = vdupq_n_f32(kInv8388608);
        alignas(16) int32_t tmp[4];
        for (; i + 4 <= sampleCount; i += 4) {
            const uint8_t* p = src + i * 3;
            for (int k = 0; k < 4; ++k) {
                const uint32_t b0 = p[k * 3 + 0];
                const uint32_t b1 = p[k * 3 + 1];
                const uint32_t b2 = p[k * 3 + 2];
                const int32_t signedVal = static_cast<int32_t>((b0 << 8) | (b1 << 16) | (b2 << 24)) >> 8;
                tmp[k] = signedVal;
            }
            const int32x4_t v32 = vld1q_s32(tmp);
            const float32x4_t vf = vmulq_f32(vcvtq_f32_s32(v32), scale);
            vst1q_f32(dst + i, vf);
        }
    }
#else
    (void)useSimd;
#endif

    for (; i < sampleCount; ++i) {
        const uint8_t* p = src + i * 3;
        const int32_t signedVal =
            static_cast<int32_t>((static_cast<uint32_t>(p[0]) << 8) |
                                 (static_cast<uint32_t>(p[1]) << 16) |
                                 (static_cast<uint32_t>(p[2]) << 24)) >> 8;
        dst[i] = static_cast<float>(signedVal) * kInv8388608;
    }
}

void convertI32ToF32(const int32_t* src, float* dst, size_t sampleCount, bool useSimd) {
    if (!src || !dst || sampleCount == 0) return;
    constexpr float kInv2147483648 = 1.0f / 2147483648.0f;
    size_t i = 0;

#if defined(__ARM_NEON) || defined(__aarch64__)
    if (useSimd && sampleCount >= 4) {
        const float32x4_t scale = vdupq_n_f32(kInv2147483648);
        for (; i + 4 <= sampleCount; i += 4) {
            const int32x4_t v32 = vld1q_s32(src + i);
            const float32x4_t vf = vmulq_f32(vcvtq_f32_s32(v32), scale);
            vst1q_f32(dst + i, vf);
        }
    }
#else
    (void)useSimd;
#endif

    for (; i < sampleCount; ++i) {
        dst[i] = static_cast<float>(src[i]) * kInv2147483648;
    }
}

void convertF32ToI16(const float* src, int16_t* dst, size_t sampleCount, bool useSimd) {
    if (!src || !dst || sampleCount == 0) return;
    size_t i = 0;

#if defined(__ARM_NEON) || defined(__aarch64__)
    if (useSimd && sampleCount >= 8) {
        const float32x4_t minOne = vdupq_n_f32(-1.0f);
        const float32x4_t maxOne = vdupq_n_f32(1.0f);
        const float32x4_t scale = vdupq_n_f32(32767.0f);
        for (; i + 8 <= sampleCount; i += 8) {
            float32x4_t lo = vmaxq_f32(minOne, vminq_f32(maxOne, vld1q_f32(src + i)));
            float32x4_t hi = vmaxq_f32(minOne, vminq_f32(maxOne, vld1q_f32(src + i + 4)));
            lo = vmulq_f32(lo, scale);
            hi = vmulq_f32(hi, scale);
#if defined(__aarch64__)
            const int32x4_t i32Lo = vcvtnq_s32_f32(lo);
            const int32x4_t i32Hi = vcvtnq_s32_f32(hi);
#else
            const int32x4_t i32Lo = vcvtq_s32_f32(lo);
            const int32x4_t i32Hi = vcvtq_s32_f32(hi);
#endif
            const int16x8_t packed = vcombine_s16(vqmovn_s32(i32Lo), vqmovn_s32(i32Hi));
            vst1q_s16(dst + i, packed);
        }
    }
#else
    (void)useSimd;
#endif

    for (; i < sampleCount; ++i) {
        dst[i] = clampF32ToI16(src[i]);
    }
}

void convertF32ToI32(const float* src, int32_t* dst, size_t sampleCount, bool useSimd) {
    if (!src || !dst || sampleCount == 0) return;
    size_t i = 0;

#if defined(__ARM_NEON) || defined(__aarch64__)
    if (useSimd && sampleCount >= 4) {
        const float32x4_t minOne = vdupq_n_f32(-1.0f);
        const float32x4_t maxOne = vdupq_n_f32(1.0f);
        const float32x4_t scale = vdupq_n_f32(2147483520.0f); // exact float representable <= INT32_MAX
        for (; i + 4 <= sampleCount; i += 4) {
            float32x4_t v = vmaxq_f32(minOne, vminq_f32(maxOne, vld1q_f32(src + i)));
            v = vmulq_f32(v, scale);
#if defined(__aarch64__)
            const int32x4_t i32 = vcvtnq_s32_f32(v);
#else
            const int32x4_t i32 = vcvtq_s32_f32(v);
#endif
            vst1q_s32(dst + i, i32);
        }
    }
#else
    (void)useSimd;
#endif

    for (; i < sampleCount; ++i) {
        dst[i] = clampF32ToI32(src[i]);
    }
}

float computePeakMagnitude(const float* src, size_t sampleCount, bool useSimd) {
    if (!src || sampleCount == 0) return 0.0f;
    float peak = 0.0f;
    size_t i = 0;

#if defined(__ARM_NEON) || defined(__aarch64__)
    if (useSimd && sampleCount >= 4) {
        float32x4_t vMax = vdupq_n_f32(0.0f);
        for (; i + 4 <= sampleCount; i += 4) {
            const float32x4_t absVec = vabsq_f32(vld1q_f32(src + i));
            vMax = vmaxq_f32(vMax, absVec);
        }
#if defined(__aarch64__)
        peak = vmaxvq_f32(vMax);
#else
        alignas(16) float tmp[4];
        vst1q_f32(tmp, vMax);
        peak = std::max(std::max(tmp[0], tmp[1]), std::max(tmp[2], tmp[3]));
#endif
    }
#else
    (void)useSimd;
#endif

    for (; i < sampleCount; ++i) {
        const float a = std::fabs(src[i]);
        if (a > peak) peak = a;
    }
    return peak;
}

SimdBenchmarkResult benchmarkSimdKernels(int32_t iterations, int32_t sampleCount) {
    const CpuSimdCapabilities caps = detectCpuSimdCapabilities();
    const int32_t safeIters = std::max(1, std::min(iterations, 2000));
    const size_t safeCount = static_cast<size_t>(std::max(1024, std::min(sampleCount, 1 << 20)));

    std::vector<int16_t> i16Src(safeCount);
    std::vector<float> f32Work(safeCount, 0.0f);
    std::vector<int16_t> i16Dst(safeCount, 0);

    for (size_t i = 0; i < safeCount; ++i) {
        i16Src[i] = static_cast<int16_t>(((i * 179u) % 65535u) - 32768);
    }

    const int64_t peakBytes =
        static_cast<int64_t>(i16Src.size() * sizeof(int16_t) +
                             f32Work.size() * sizeof(float) +
                             i16Dst.size() * sizeof(int16_t));
    const double totalDataMb =
        (static_cast<double>(safeIters) * static_cast<double>(safeCount) *
         static_cast<double>(sizeof(int16_t) + sizeof(float))) / (1024.0 * 1024.0);

    // Warm up caches once
    convertI16ToF32(i16Src.data(), f32Work.data(), safeCount, caps.hasNeon);
    convertF32ToI16(f32Work.data(), i16Dst.data(), safeCount, caps.hasNeon);

    float simdPeakAccum = 0.0f;
    const double simdCpuStart = threadCpuTimeMs();
    const auto simdWallStart = std::chrono::steady_clock::now();
    for (int32_t it = 0; it < safeIters; ++it) {
        convertI16ToF32(i16Src.data(), f32Work.data(), safeCount, caps.hasNeon);
        simdPeakAccum += computePeakMagnitude(f32Work.data(), safeCount, caps.hasNeon);
        convertF32ToI16(f32Work.data(), i16Dst.data(), safeCount, caps.hasNeon);
    }
    const auto simdWallEnd = std::chrono::steady_clock::now();
    const double simdCpuEnd = threadCpuTimeMs();

    const double simdWallMs =
        std::max(0.001, std::chrono::duration<double, std::milli>(simdWallEnd - simdWallStart).count());
    const double simdCpuMs = std::max(0.0, simdCpuEnd - simdCpuStart);

    float scalarPeakAccum = 0.0f;
    const double scalarCpuStart = threadCpuTimeMs();
    const auto scalarWallStart = std::chrono::steady_clock::now();
    for (int32_t it = 0; it < safeIters; ++it) {
        convertI16ToF32(i16Src.data(), f32Work.data(), safeCount, false);
        scalarPeakAccum += computePeakMagnitude(f32Work.data(), safeCount, false);
        convertF32ToI16(f32Work.data(), i16Dst.data(), safeCount, false);
    }
    const auto scalarWallEnd = std::chrono::steady_clock::now();
    const double scalarCpuEnd = threadCpuTimeMs();

    const double scalarWallMs =
        std::max(0.001, std::chrono::duration<double, std::milli>(scalarWallEnd - scalarWallStart).count());
    const double scalarCpuMs = std::max(0.0, scalarCpuEnd - scalarCpuStart);

    SimdBenchmarkResult res;
    res.isArm64 = caps.isArm64;
    res.hasNeon = caps.hasNeon;
    res.iterations = safeIters;
    res.sampleCount = static_cast<int32_t>(safeCount);
    res.simdWallMs = simdWallMs;
    res.simdCpuMs = simdCpuMs;
    res.simdThroughputMbPerSec = totalDataMb / (simdWallMs / 1000.0);
    res.scalarWallMs = scalarWallMs;
    res.scalarCpuMs = scalarCpuMs;
    res.scalarThroughputMbPerSec = totalDataMb / (scalarWallMs / 1000.0);
    res.peakBufferBytes = peakBytes;
    res.checksum = simdPeakAccum + scalarPeakAccum + static_cast<float>(i16Dst[0] & 1);
    return res;
}

} // namespace cinencci
