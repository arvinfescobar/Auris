#include "CinencciNativeDecoder.h"
#include "CinencciPcmSimd.h"

#include <algorithm>
#include <jni.h>
#include <vector>

namespace {
inline cinencci::CinencciNativeDecoder* fromDecoderHandle(jlong handle) {
    return reinterpret_cast<cinencci::CinencciNativeDecoder*>(handle);
}
} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeQueryCapabilities(
    JNIEnv* env,
    jobject /*thiz*/,
    jintArray outInts,
    jobjectArray outStrings
) {
    const auto caps = cinencci::detectCpuSimdCapabilities();
    if (outInts && env->GetArrayLength(outInts) >= 3) {
        jint ints[3] = {
            caps.isArm64 ? 1 : 0,
            caps.hasNeon ? 1 : 0,
            caps.cpuCores
        };
        env->SetIntArrayRegion(outInts, 0, 3, ints);
    }
    if (outStrings && env->GetArrayLength(outStrings) >= 1) {
        jstring arch = env->NewStringUTF(caps.architecture.c_str());
        env->SetObjectArrayElement(outStrings, 0, arch);
        if (arch) env->DeleteLocalRef(arch);
    }
    return JNI_TRUE;
}

JNIEXPORT jlong JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeCreateDecoder(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    auto* dec = new cinencci::CinencciNativeDecoder();
    return reinterpret_cast<jlong>(dec);
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeDestroyDecoder(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* dec = fromDecoderHandle(handle);
    if (dec) {
        delete dec;
    }
}

JNIEXPORT jstring JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeOpenFd(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jint fd,
    jlong offsetBytes,
    jlong lengthBytes,
    jstring formatHint,
    jint bitDepthHint,
    jboolean allowFloatOutputHint,
    jintArray outInts,
    jlongArray outLongs
) {
    auto* dec = fromDecoderHandle(handle);
    if (!dec || fd < 0 || !outInts || !outLongs) return env->NewStringUTF("");
    if (env->GetArrayLength(outInts) < 6 || env->GetArrayLength(outLongs) < 1) {
        return env->NewStringUTF("");
    }

    const char* hintPtr = formatHint ? env->GetStringUTFChars(formatHint, nullptr) : nullptr;
    const auto res = dec->openFd(
        fd,
        offsetBytes,
        lengthBytes,
        hintPtr,
        bitDepthHint,
        allowFloatOutputHint == JNI_TRUE
    );
    if (formatHint && hintPtr) {
        env->ReleaseStringUTFChars(formatHint, hintPtr);
    }

    jint ints[6] = {
        res.success ? 1 : 0,
        res.pathCode,
        res.sampleRate,
        res.channelCount,
        res.androidEncoding,
        res.neonActive ? 1 : 0
    };
    env->SetIntArrayRegion(outInts, 0, 6, ints);

    jlong longs[1] = { res.durationUs };
    env->SetLongArrayRegion(outLongs, 0, 1, longs);

    return env->NewStringUTF(res.mimeType.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeSeekUs(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jlong targetUs
) {
    auto* dec = fromDecoderHandle(handle);
    return (dec && dec->seekUs(targetUs)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeConfigureDsdOutput(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jint dsdOutputMode,
    jint targetPcmSampleRateHz,
    jboolean initialDopOddMarker,
    jintArray outInts
) {
    auto* dec = fromDecoderHandle(handle);
    if (!dec) return JNI_FALSE;
    int32_t outSr = 176400;
    int32_t outEnc = cinencci::kAndroidPcm32Bit;
    const bool ok = dec->configureDsdOutput(
        dsdOutputMode,
        targetPcmSampleRateHz,
        initialDopOddMarker == JNI_TRUE,
        &outSr,
        &outEnc
    );
    if (ok && outInts && env->GetArrayLength(outInts) >= 2) {
        jint vals[2] = { outSr, outEnc };
        env->SetIntArrayRegion(outInts, 0, 2, vals);
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeGetDsdStreamInfo(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jintArray outInts
) {
    auto* dec = fromDecoderHandle(handle);
    if (!dec || !outInts || env->GetArrayLength(outInts) < 3) return JNI_FALSE;
    int32_t dsdSr = 0;
    int32_t dsdMult = 0;
    bool isDff = false;
    if (!dec->getDsdStreamInfo(&dsdSr, &dsdMult, &isDff)) return JNI_FALSE;
    jint vals[3] = { dsdSr, dsdMult, isDff ? 1 : 0 };
    env->SetIntArrayRegion(outInts, 0, 3, vals);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeGetNextDopMarker(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* dec = fromDecoderHandle(handle);
    return (dec && dec->getNextDopMarker()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeSetDsdNoiseShapingMode(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jint mode
) {
    auto* dec = fromDecoderHandle(handle);
    if (dec) {
        dec->setDsdNoiseShapingMode(mode);
    }
}

JNIEXPORT jint JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeReadPacket(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jbyteArray outBytes,
    jlongArray outMetaLongs,
    jintArray outFormatInts,
    jint waitMs
) {
    auto* dec = fromDecoderHandle(handle);
    if (!dec || !outBytes || !outMetaLongs || !outFormatInts) return -2;
    const jsize byteCap = env->GetArrayLength(outBytes);
    if (byteCap <= 0 || env->GetArrayLength(outMetaLongs) < 1 || env->GetArrayLength(outFormatInts) < 3) {
        return -2;
    }

    jboolean isCopy = JNI_FALSE;
    jbyte* dstPtr = env->GetByteArrayElements(outBytes, &isCopy);
    if (!dstPtr) return -2;

    int64_t ptsUs = 0;
    int32_t sampleRate = 48000;
    int32_t channelCount = 2;
    int32_t androidEncoding = cinencci::kAndroidPcm16Bit;

    const int32_t res = dec->readPacket(
        reinterpret_cast<uint8_t*>(dstPtr),
        byteCap,
        &ptsUs,
        &sampleRate,
        &channelCount,
        &androidEncoding,
        waitMs
    );

    env->ReleaseByteArrayElements(outBytes, dstPtr, res > 0 ? 0 : JNI_ABORT);

    if (res >= 0 || res == -1) {
        jlong meta[1] = { ptsUs };
        env->SetLongArrayRegion(outMetaLongs, 0, 1, meta);
        jint fmt[3] = { sampleRate, channelCount, androidEncoding };
        env->SetIntArrayRegion(outFormatInts, 0, 3, fmt);
    }
    return res;
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeClose(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* dec = fromDecoderHandle(handle);
    if (dec) {
        dec->close();
    }
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeGetTelemetry(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jintArray outInts,
    jlongArray outLongs
) {
    auto* dec = fromDecoderHandle(handle);
    if (!dec || !outInts || !outLongs) return JNI_FALSE;
    if (env->GetArrayLength(outInts) < 8 || env->GetArrayLength(outLongs) < 6) return JNI_FALSE;

    const auto t = dec->getTelemetry();
    jint ints[8] = {
        t.isOpen ? 1 : 0,
        t.pathCode,
        t.neonActive ? 1 : 0,
        t.sampleRate,
        t.channelCount,
        t.androidEncoding,
        t.queueFillPackets,
        t.underrunCount
    };
    env->SetIntArrayRegion(outInts, 0, 8, ints);

    jlong longs[6] = {
        t.durationUs,
        t.framesDecoded,
        t.bytesDecoded,
        t.decodeWallTimeNs,
        t.decodeCpuTimeNs,
        t.peakBufferBytes
    };
    env->SetLongArrayRegion(outLongs, 0, 6, longs);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeRunSimdBenchmark(
    JNIEnv* env,
    jobject /*thiz*/,
    jint iterations,
    jint sampleCount,
    jdoubleArray outDoubles,
    jlongArray outLongs
) {
    if (!outDoubles || !outLongs) return JNI_FALSE;
    if (env->GetArrayLength(outDoubles) < 6 || env->GetArrayLength(outLongs) < 4) return JNI_FALSE;

    const auto r = cinencci::benchmarkSimdKernels(iterations, sampleCount);
    jdouble doubles[6] = {
        r.simdWallMs,
        r.simdCpuMs,
        r.simdThroughputMbPerSec,
        r.scalarWallMs,
        r.scalarCpuMs,
        r.scalarThroughputMbPerSec
    };
    env->SetDoubleArrayRegion(outDoubles, 0, 6, doubles);

    jlong longs[4] = {
        r.isArm64 ? 1L : 0L,
        r.hasNeon ? 1L : 0L,
        r.peakBufferBytes,
        static_cast<jlong>(r.checksum)
    };
    env->SetLongArrayRegion(outLongs, 0, 4, longs);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeDecodeEngine_nativeRunWavReaderBenchmark(
    JNIEnv* env,
    jobject /*thiz*/,
    jint bytesPerSample,
    jint sampleCount,
    jint iterations,
    jdoubleArray outDoubles,
    jlongArray outLongs
) {
    if (!outDoubles || !outLongs) return JNI_FALSE;
    if (env->GetArrayLength(outDoubles) < 3 || env->GetArrayLength(outLongs) < 3) return JNI_FALSE;

    const auto r = cinencci::CinencciNativeDecoder::benchmarkDirectWavReader(bytesPerSample, sampleCount, iterations);
    jdouble doubles[3] = {
        r.directWallMs,
        r.directCpuMs,
        r.directThroughputMbPerSec
    };
    env->SetDoubleArrayRegion(outDoubles, 0, 3, doubles);

    jlong longs[3] = {
        r.success ? 1L : 0L,
        r.totalBytesRead,
        r.peakBufferBytes
    };
    env->SetLongArrayRegion(outLongs, 0, 3, longs);
    return r.success ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
