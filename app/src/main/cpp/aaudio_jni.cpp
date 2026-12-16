#include "CinencciAAudioEngine.h"
#include "CinencciFirConvolver.h"
#include "CinencciSpatialEngine.h"
#include "CinencciUsbDacEngine.h"
#include "SpectralAnalyzer.h"
#include <jni.h>
#include <cstdint>
#include <string>

namespace {
inline cinencci::CinencciAAudioEngine* fromHandle(jlong handle) {
    return reinterpret_cast<cinencci::CinencciAAudioEngine*>(handle);
}

inline cinencci::SpectralAnalyzerKernel* fromSpectralHandle(jlong handle) {
    return reinterpret_cast<cinencci::SpectralAnalyzerKernel*>(handle);
}

inline cinencci::CinencciSpatialEngine* fromSpatialHandle(jlong handle) {
    return reinterpret_cast<cinencci::CinencciSpatialEngine*>(handle);
}

inline cinencci::CinencciFirConvolver* fromFirHandle(jlong handle) {
    return reinterpret_cast<cinencci::CinencciFirConvolver*>(handle);
}

inline cinencci::CinencciUsbDacEngine* fromUsbHandle(jlong handle) {
    return reinterpret_cast<cinencci::CinencciUsbDacEngine*>(handle);
}
} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeCreateEngine(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    auto* engine = new cinencci::CinencciAAudioEngine();
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeDestroyEngine(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    if (engine) {
        delete engine;
    }
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeOpenStream(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jint sampleRate,
    jint channelCount,
    jint aaudioFormat,
    jboolean preferExclusive,
    jboolean forceMmap,
    jint perfMode,
    jint burstMultiplier,
    jint preferredDeviceId,
    jboolean allowHiResIntFormats,
    jboolean isRawPcmEnabled,
    jint halNativeRate
) {
    auto* engine = fromHandle(handle);
    if (!engine) return JNI_FALSE;

    const auto sharing = preferExclusive ? AAUDIO_SHARING_MODE_EXCLUSIVE : AAUDIO_SHARING_MODE_SHARED;
    const auto perf = static_cast<aaudio_performance_mode_t>(perfMode);
    const auto fmt = static_cast<aaudio_format_t>(aaudioFormat);

    const bool ok = engine->openStream(
        sampleRate,
        channelCount,
        fmt,
        sharing,
        perf,
        forceMmap == JNI_TRUE,
        burstMultiplier,
        preferredDeviceId,
        allowHiResIntFormats == JNI_TRUE,
        isRawPcmEnabled == JNI_TRUE,
        halNativeRate,
        false,
        0
    );
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeOpenStreamEx(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jint sampleRate,
    jint channelCount,
    jint aaudioFormat,
    jboolean preferExclusive,
    jboolean forceMmap,
    jint perfMode,
    jint burstMultiplier,
    jint preferredDeviceId,
    jboolean allowHiResIntFormats,
    jboolean isRawPcmEnabled,
    jint halNativeRate,
    jboolean bypassProcessing,
    jint dsdSilenceMode
) {
    auto* engine = fromHandle(handle);
    if (!engine) return JNI_FALSE;

    const auto sharing = preferExclusive ? AAUDIO_SHARING_MODE_EXCLUSIVE : AAUDIO_SHARING_MODE_SHARED;
    const auto perf = static_cast<aaudio_performance_mode_t>(perfMode);
    const auto fmt = static_cast<aaudio_format_t>(aaudioFormat);

    const bool ok = engine->openStream(
        sampleRate,
        channelCount,
        fmt,
        sharing,
        perf,
        forceMmap == JNI_TRUE,
        burstMultiplier,
        preferredDeviceId,
        allowHiResIntFormats == JNI_TRUE,
        isRawPcmEnabled == JNI_TRUE,
        halNativeRate,
        bypassProcessing == JNI_TRUE,
        dsdSilenceMode
    );
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeStartStream(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    return (engine && engine->start()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativePauseStream(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    return (engine && engine->pause()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeFlushStream(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    return (engine && engine->flush()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeDrainStream(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jint timeoutMs
) {
    auto* engine = fromHandle(handle);
    return (engine && engine->drain(timeoutMs)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeStopStream(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    return (engine && engine->stop()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativePrepareForReuse(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jint burstMultiplier
) {
    auto* engine = fromHandle(handle);
    return (engine && engine->prepareForReuse(burstMultiplier)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeAbortWrites(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    if (engine) {
        engine->abortWrites();
    }
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeCloseStream(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    if (engine) {
        engine->closeStream();
    }
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeSetDuckGain(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jfloat gain
) {
    auto* engine = fromHandle(handle);
    if (engine) {
        engine->setDuckGain(gain);
    }
}

JNIEXPORT jint JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeWriteShorts(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jshortArray data,
    jint offsetShorts,
    jint countShorts
) {
    auto* engine = fromHandle(handle);
    if (!engine || !data || countShorts <= 0 || offsetShorts < 0) return 0;
    const jsize arrLen = env->GetArrayLength(data);
    if (offsetShorts + countShorts > arrLen) return -1;

    jboolean isCopy = JNI_FALSE;
    jshort* ptr = env->GetShortArrayElements(data, &isCopy);
    if (!ptr) return -1;

    const int32_t bytesRes = engine->writeRawBytes(
        reinterpret_cast<const uint8_t*>(ptr + offsetShorts),
        countShorts * static_cast<int32_t>(sizeof(int16_t))
    );
    env->ReleaseShortArrayElements(data, ptr, JNI_ABORT);
    return bytesRes >= 0 ? (bytesRes / static_cast<int32_t>(sizeof(int16_t))) : bytesRes;
}

JNIEXPORT jint JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeWriteFloats(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jfloatArray data,
    jint offsetFloats,
    jint countFloats
) {
    auto* engine = fromHandle(handle);
    if (!engine || !data || countFloats <= 0 || offsetFloats < 0) return 0;
    const jsize arrLen = env->GetArrayLength(data);
    if (offsetFloats + countFloats > arrLen) return -1;

    jboolean isCopy = JNI_FALSE;
    jfloat* ptr = env->GetFloatArrayElements(data, &isCopy);
    if (!ptr) return -1;

    const int32_t bytesRes = engine->writeRawBytes(
        reinterpret_cast<const uint8_t*>(ptr + offsetFloats),
        countFloats * static_cast<int32_t>(sizeof(float))
    );
    env->ReleaseFloatArrayElements(data, ptr, JNI_ABORT);
    return bytesRes >= 0 ? (bytesRes / static_cast<int32_t>(sizeof(float))) : bytesRes;
}

JNIEXPORT jint JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeWriteBytes(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jbyteArray data,
    jint offsetBytes,
    jint countBytes
) {
    auto* engine = fromHandle(handle);
    if (!engine || !data || countBytes <= 0 || offsetBytes < 0) return 0;
    const jsize arrLen = env->GetArrayLength(data);
    if (offsetBytes + countBytes > arrLen) return -1;

    jboolean isCopy = JNI_FALSE;
    jbyte* ptr = env->GetByteArrayElements(data, &isCopy);
    if (!ptr) return -1;

    const int32_t bytesRes = engine->writeRawBytes(
        reinterpret_cast<const uint8_t*>(ptr + offsetBytes),
        countBytes
    );
    env->ReleaseByteArrayElements(data, ptr, JNI_ABORT);
    return bytesRes;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeGetTelemetry(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jintArray outInts,
    jlongArray outLongs
) {
    auto* engine = fromHandle(handle);
    if (!engine || !outInts || !outLongs) return JNI_FALSE;
    if (env->GetArrayLength(outInts) < 20 || env->GetArrayLength(outLongs) < 4) return JNI_FALSE;

    const auto t = engine->getTelemetry();
    jint ints[21] = {
        t.isStreamOpen ? 1 : 0,
        t.isStreamStarted ? 1 : 0,
        t.isDisconnected ? 1 : 0,
        t.requestedSharingMode,
        t.actualSharingMode,
        t.requestedPerformanceMode,
        t.actualPerformanceMode,
        t.mmapVerificationMode,
        t.isMMapUsed ? 1 : 0,
        t.sampleRate,
        t.hardwareSampleRate,
        t.channelCount,
        t.hardwareChannelCount,
        t.format,
        t.hardwareFormat,
        t.deviceId,
        t.framesPerBurst,
        t.bufferSizeInFrames,
        t.bufferCapacityInFrames,
        t.xRunCount + t.callbackUnderrunCount,
        t.outputLatencyMs
    };
    const jsize intLen = env->GetArrayLength(outInts);
    env->SetIntArrayRegion(outInts, 0, intLen >= 21 ? 21 : 20, ints);

    jlong longs[4] = {
        t.framesWrittenToStream,
        t.framesReadByHal,
        static_cast<jlong>(t.streamState),
        static_cast<jlong>(t.lastErrorCode)
    };
    const jsize longLen = env->GetArrayLength(outLongs);
    env->SetLongArrayRegion(outLongs, 0, longLen >= 4 ? 4 : 2, longs);

    return JNI_TRUE;
}

JNIEXPORT jint JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeGetRingBufferFillFrames(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    return engine ? engine->getRingBufferFilledFrames() : 0;
}

JNIEXPORT jstring JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeErrorCodeToText(
    JNIEnv* env,
    jobject /*thiz*/,
    jint errorCode
) {
    const char* txt = cinencci::CinencciAAudioEngine::errorCodeToText(errorCode);
    return env->NewStringUTF(txt ? txt : "AAUDIO_ERROR_UNKNOWN");
}

JNIEXPORT jlong JNICALL
Java_com_example_audio_analysis_NativeSpectralKernel_nativeCreateKernel(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    auto* kernel = new cinencci::SpectralAnalyzerKernel();
    return reinterpret_cast<jlong>(kernel);
}

JNIEXPORT void JNICALL
Java_com_example_audio_analysis_NativeSpectralKernel_nativeDestroyKernel(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* kernel = fromSpectralHandle(handle);
    if (kernel) {
        delete kernel;
    }
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_analysis_NativeSpectralKernel_nativeComputeLogSpectrum(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jfloatArray leftSamples,
    jfloatArray rightSamples,
    jint fftSize,
    jint sampleRateHz,
    jint windowType,
    jint channelMode,
    jboolean computeStereoRight,
    jfloat minFreqHz,
    jfloat maxFreqHz,
    jint numBins,
    jfloatArray outMainDb,
    jfloatArray outRightDb,
    jfloatArray outStats
) {
    auto* kernel = fromSpectralHandle(handle);
    if (!kernel || !leftSamples || !rightSamples || !outMainDb || numBins <= 0) {
        return JNI_FALSE;
    }
    if (env->GetArrayLength(leftSamples) < fftSize ||
        env->GetArrayLength(rightSamples) < fftSize ||
        env->GetArrayLength(outMainDb) < numBins) {
        return JNI_FALSE;
    }

    jboolean isCopyL = JNI_FALSE;
    jboolean isCopyR = JNI_FALSE;
    jfloat* ptrL = env->GetFloatArrayElements(leftSamples, &isCopyL);
    jfloat* ptrR = env->GetFloatArrayElements(rightSamples, &isCopyR);
    jfloat* ptrOutMain = env->GetFloatArrayElements(outMainDb, nullptr);

    jfloat* ptrOutRight = nullptr;
    if (computeStereoRight == JNI_TRUE && outRightDb && env->GetArrayLength(outRightDb) >= numBins) {
        ptrOutRight = env->GetFloatArrayElements(outRightDb, nullptr);
    }

    jfloat* ptrStats = nullptr;
    if (outStats && env->GetArrayLength(outStats) >= 4) {
        ptrStats = env->GetFloatArrayElements(outStats, nullptr);
    }

    const bool ok = (ptrL && ptrR && ptrOutMain) && kernel->computeLogSpectrum(
        ptrL,
        ptrR,
        fftSize,
        sampleRateHz,
        windowType,
        channelMode,
        computeStereoRight == JNI_TRUE,
        minFreqHz,
        maxFreqHz,
        numBins,
        ptrOutMain,
        ptrOutRight,
        ptrStats
    );

    if (ptrL) env->ReleaseFloatArrayElements(leftSamples, ptrL, JNI_ABORT);
    if (ptrR) env->ReleaseFloatArrayElements(rightSamples, ptrR, JNI_ABORT);
    if (ptrOutMain) env->ReleaseFloatArrayElements(outMainDb, ptrOutMain, ok ? 0 : JNI_ABORT);
    if (ptrOutRight) env->ReleaseFloatArrayElements(outRightDb, ptrOutRight, ok ? 0 : JNI_ABORT);
    if (ptrStats) env->ReleaseFloatArrayElements(outStats, ptrStats, ok ? 0 : JNI_ABORT);

    return ok ? JNI_TRUE : JNI_FALSE;
}

// =========================================================================
// CinencciSpatialEngine (SAF v1.3.4 + Eigen 3.4.0) JNI Bridge
// =========================================================================

JNIEXPORT jlong JNICALL
Java_com_example_audio_spatial_NativeSpatialEngine_nativeCreateSpatialEngine(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    auto* engine = new cinencci::CinencciSpatialEngine();
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL
Java_com_example_audio_spatial_NativeSpatialEngine_nativeDestroySpatialEngine(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromSpatialHandle(handle);
    if (engine) {
        delete engine;
    }
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_spatial_NativeSpatialEngine_nativeConfigureSpatial(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jintArray intParams,
    jfloatArray floatParams
) {
    try {
        auto* engine = fromSpatialHandle(handle);
        if (!engine || !intParams || !floatParams) return JNI_FALSE;
        if (env->GetArrayLength(intParams) < 16 || env->GetArrayLength(floatParams) < 13) return JNI_FALSE;

        jint ints[16] = {0};
        jfloat floats[13] = {0.0f};
        env->GetIntArrayRegion(intParams, 0, 16, ints);
        env->GetFloatArrayRegion(floatParams, 0, 13, floats);

        cinencci::SpatialEngineConfig cfg;
        cfg.enabled = ints[0] != 0;
        cfg.mode = ints[1];
        cfg.sampleRate = ints[2];
        cfg.inputChannels = ints[3];
        cfg.outputChannels = ints[4];
        cfg.hrtfInterpolationEnabled = ints[5] != 0;
        cfg.virtualLayout = ints[6];
        cfg.virtualSpeakerBinauralOut = ints[7] != 0;
        cfg.surroundLayout = ints[8];
        cfg.surroundUseBinauralForStereoOut = ints[9] != 0;
        cfg.surroundAllowPhysicalMultichannel = ints[10] != 0;
        cfg.ambisonicsOrder = ints[11];
        cfg.ambisonicsChannelOrder = ints[12];
        cfg.ambisonicsNorm = ints[13];
        cfg.ambisonicsDecodeToBinaural = ints[14] != 0;
        cfg.roomEnabled = (ints[15] & 0x1) != 0;
        cfg.headTrackingEnabled = (ints[15] & 0x2) != 0;

        cfg.azimuthOffsetDeg = floats[0];
        cfg.elevationOffsetDeg = floats[1];
        cfg.sourceDistanceMeters = floats[2];
        cfg.stereoSpread = floats[3];
        cfg.speakerAngleDeg = floats[4];
        cfg.speakerSeparation = floats[5];
        cfg.phantomCenterGain = floats[6];
        cfg.sceneYawDeg = floats[7];
        cfg.scenePitchDeg = floats[8];
        cfg.sceneRollDeg = floats[9];
        cfg.roomSize = floats[10];
        cfg.roomAbsorption = floats[11];
        cfg.roomReverbTimeSec = floats[12];
        if (env->GetArrayLength(floatParams) >= 14) {
            jfloat mix = 0.25f;
            env->GetFloatArrayRegion(floatParams, 13, 1, &mix);
            cfg.roomWetDryMix = mix;
        }

        return engine->configure(cfg) ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_spatial_NativeSpatialEngine_nativeLoadSofa(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jstring filePath
) {
    auto* engine = fromSpatialHandle(handle);
    if (!engine || !filePath) return JNI_FALSE;
    const char* utf = env->GetStringUTFChars(filePath, nullptr);
    if (!utf) return JNI_FALSE;
    jboolean ok = JNI_FALSE;
    try {
        ok = engine->loadSofaFile(utf) ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        ok = JNI_FALSE;
    }
    env->ReleaseStringUTFChars(filePath, utf);
    return ok;
}

JNIEXPORT void JNICALL
Java_com_example_audio_spatial_NativeSpatialEngine_nativeClearSofa(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    try {
        auto* engine = fromSpatialHandle(handle);
        if (engine) {
            engine->clearCustomSofa();
        }
    } catch (...) {
    }
}

JNIEXPORT jstring JNICALL
Java_com_example_audio_spatial_NativeSpatialEngine_nativeGetSofaStatus(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jintArray outInts
) {
    try {
        auto* engine = fromSpatialHandle(handle);
        if (!engine || !outInts || env->GetArrayLength(outInts) < 6) {
            return env->NewStringUTF("||Native engine not initialized");
        }
        const auto s = engine->getSofaStatus();
        jint ints[6] = {
            s.isCustomLoaded ? 1 : 0,
            s.isValid ? 1 : 0,
            s.numMeasurements,
            s.numReceivers,
            s.irLength,
            s.sampleRate
        };
        env->SetIntArrayRegion(outInts, 0, 6, ints);
        const std::string packed = s.title + "|" + s.databaseName + "|" + s.errorMessage;
        return env->NewStringUTF(packed.c_str());
    } catch (...) {
        return env->NewStringUTF("||SOFA status unavailable");
    }
}

JNIEXPORT jstring JNICALL
Java_com_example_audio_spatial_NativeSpatialEngine_nativeGetSpatialTelemetry(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jintArray outInts,
    jfloatArray outFloats
) {
    try {
        auto* engine = fromSpatialHandle(handle);
        if (!engine || !outInts || !outFloats) return env->NewStringUTF("");
        if (env->GetArrayLength(outInts) < 11 || env->GetArrayLength(outFloats) < 4) {
            return env->NewStringUTF("");
        }
        const auto t = engine->getTelemetry();
        jint ints[11] = {
            t.isInitialized ? 1 : 0,
            t.isActive ? 1 : 0,
            t.activeMode,
            t.sampleRate,
            t.inputChannels,
            t.outputChannels,
            t.activeOrder,
            t.usingCustomSofa ? 1 : 0,
            t.headTrackingApplied ? 1 : 0,
            t.hrirDirectionCount,
            t.hrirFilterLength
        };
        env->SetIntArrayRegion(outInts, 0, 11, ints);

        jfloat floats[4] = {
            t.lastYawDeg,
            t.lastPitchDeg,
            t.lastRollDeg,
            t.estimatedMaxItdMs
        };
        env->SetFloatArrayRegion(outFloats, 0, 4, floats);
        return env->NewStringUTF(t.validationWarning.c_str());
    } catch (...) {
        return env->NewStringUTF("");
    }
}

JNIEXPORT void JNICALL
Java_com_example_audio_spatial_NativeSpatialEngine_nativeSetHeadOrientation(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jfloat yawDeg,
    jfloat pitchDeg,
    jfloat rollDeg
) {
    auto* engine = fromSpatialHandle(handle);
    if (engine) {
        engine->setHeadOrientation(yawDeg, pitchDeg, rollDeg);
    }
}

JNIEXPORT void JNICALL
Java_com_example_audio_spatial_NativeSpatialEngine_nativeResetSpatialState(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromSpatialHandle(handle);
    if (engine) {
        engine->resetState();
    }
}

JNIEXPORT jint JNICALL
Java_com_example_audio_spatial_NativeSpatialEngine_nativeProcessSpatialInterleaved(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jfloatArray inputInterleaved,
    jint numInputFrames,
    jfloatArray outputInterleaved,
    jint maxOutputFrames
) {
    auto* engine = fromSpatialHandle(handle);
    if (!engine || !inputInterleaved || !outputInterleaved || numInputFrames <= 0 || maxOutputFrames <= 0) {
        return 0;
    }

    jboolean isCopyIn = JNI_FALSE;
    jfloat* inPtr = env->GetFloatArrayElements(inputInterleaved, &isCopyIn);
    jfloat* outPtr = env->GetFloatArrayElements(outputInterleaved, nullptr);
    if (!inPtr || !outPtr) {
        if (inPtr) env->ReleaseFloatArrayElements(inputInterleaved, inPtr, JNI_ABORT);
        if (outPtr) env->ReleaseFloatArrayElements(outputInterleaved, outPtr, JNI_ABORT);
        return 0;
    }

    const int32_t outFrames = engine->processInterleaved(inPtr, numInputFrames, outPtr, maxOutputFrames);
    env->ReleaseFloatArrayElements(inputInterleaved, inPtr, JNI_ABORT);
    env->ReleaseFloatArrayElements(outputInterleaved, outPtr, outFrames > 0 ? 0 : JNI_ABORT);
    return outFrames;
}

// =========================================================================
// CinencciFirConvolver (NUPOLS Partitioned FFT + Direct FIR) JNI Bridge
// =========================================================================

JNIEXPORT jlong JNICALL
Java_com_example_audio_dsp_NativeFirConvolver_nativeCreateConvolver(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    auto* conv = new cinencci::CinencciFirConvolver();
    return reinterpret_cast<jlong>(conv);
}

JNIEXPORT void JNICALL
Java_com_example_audio_dsp_NativeFirConvolver_nativeDestroyConvolver(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* conv = fromFirHandle(handle);
    if (conv) {
        delete conv;
    }
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_dsp_NativeFirConvolver_nativeConfigureConvolver(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jfloatArray leftTaps,
    jfloatArray rightTaps,
    jint tapCount,
    jint channelCount,
    jint sampleRateHz,
    jint expectedBufferFrames
) {
    auto* conv = fromFirHandle(handle);
    if (!conv || !leftTaps || tapCount <= 0) return JNI_FALSE;
    if (env->GetArrayLength(leftTaps) < tapCount) return JNI_FALSE;
    if (rightTaps && env->GetArrayLength(rightTaps) < tapCount) return JNI_FALSE;

    jboolean isCopyL = JNI_FALSE;
    jboolean isCopyR = JNI_FALSE;
    jfloat* ptrL = env->GetFloatArrayElements(leftTaps, &isCopyL);
    jfloat* ptrR = rightTaps ? env->GetFloatArrayElements(rightTaps, &isCopyR) : nullptr;
    if (!ptrL || (rightTaps && !ptrR)) {
        if (ptrL) env->ReleaseFloatArrayElements(leftTaps, ptrL, JNI_ABORT);
        if (ptrR) env->ReleaseFloatArrayElements(rightTaps, ptrR, JNI_ABORT);
        return JNI_FALSE;
    }

    const bool ok = conv->configure(
        ptrL,
        ptrR ? ptrR : ptrL,
        tapCount,
        channelCount,
        sampleRateHz,
        expectedBufferFrames
    );

    env->ReleaseFloatArrayElements(leftTaps, ptrL, JNI_ABORT);
    if (ptrR) env->ReleaseFloatArrayElements(rightTaps, ptrR, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_audio_dsp_NativeFirConvolver_nativeClearConvolver(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* conv = fromFirHandle(handle);
    if (conv) {
        conv->clear();
    }
}

JNIEXPORT void JNICALL
Java_com_example_audio_dsp_NativeFirConvolver_nativeResetState(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* conv = fromFirHandle(handle);
    if (conv) {
        conv->resetState();
    }
}

JNIEXPORT void JNICALL
Java_com_example_audio_dsp_NativeFirConvolver_nativeProcessStereo(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jfloatArray inLeft,
    jfloatArray inRight,
    jfloatArray outLeft,
    jfloatArray outRight,
    jint numFrames,
    jfloat wetMix,
    jfloat preGainLinear
) {
    auto* conv = fromFirHandle(handle);
    if (!conv || !inLeft || !inRight || !outLeft || !outRight || numFrames <= 0) return;

    jboolean isCopyInL = JNI_FALSE;
    jboolean isCopyInR = JNI_FALSE;
    jfloat* pInL = env->GetFloatArrayElements(inLeft, &isCopyInL);
    jfloat* pInR = env->GetFloatArrayElements(inRight, &isCopyInR);
    jfloat* pOutL = env->GetFloatArrayElements(outLeft, nullptr);
    jfloat* pOutR = env->GetFloatArrayElements(outRight, nullptr);

    if (pInL && pInR && pOutL && pOutR) {
        conv->processStereo(pInL, pInR, pOutL, pOutR, numFrames, wetMix, preGainLinear);
    }

    if (pInL) env->ReleaseFloatArrayElements(inLeft, pInL, JNI_ABORT);
    if (pInR) env->ReleaseFloatArrayElements(inRight, pInR, JNI_ABORT);
    if (pOutL) env->ReleaseFloatArrayElements(outLeft, pOutL, 0);
    if (pOutR) env->ReleaseFloatArrayElements(outRight, pOutR, 0);
}

JNIEXPORT jstring JNICALL
Java_com_example_audio_dsp_NativeFirConvolver_nativeGetMetrics(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jintArray outInts,
    jlongArray outLongs,
    jfloatArray outFloats
) {
    auto* conv = fromFirHandle(handle);
    if (!conv || !outInts || !outLongs || !outFloats) return env->NewStringUTF("None");
    if (env->GetArrayLength(outInts) < 6 || env->GetArrayLength(outLongs) < 1 || env->GetArrayLength(outFloats) < 3) {
        return env->NewStringUTF("None");
    }

    const auto m = conv->getMetrics();
    jint ints[6] = {
        m.mode,
        m.tapCount,
        m.channelCount,
        m.sampleRateHz,
        m.numTiers,
        m.totalPartitions
    };
    env->SetIntArrayRegion(outInts, 0, 6, ints);

    jlong longs[1] = { m.memoryBytes };
    env->SetLongArrayRegion(outLongs, 0, 1, longs);

    jfloat floats[3] = {
        m.lastBlockTimeUs,
        m.avgBlockTimeUs,
        m.cpuLoadPercent
    };
    env->SetFloatArrayRegion(outFloats, 0, 3, floats);

    return env->NewStringUTF(m.partitionSummary.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_audio_dsp_NativeFirConvolver_nativeBenchmarkTapCount(
    JNIEnv* env,
    jobject /*thiz*/,
    jint tapCount,
    jint sampleRateHz,
    jint bufferFrames,
    jint iterations,
    jfloat maxAllowedCpuPercent,
    jintArray outInts,
    jlongArray outLongs,
    jfloatArray outFloats
) {
    if (!outInts || !outLongs || !outFloats) return env->NewStringUTF("");
    if (env->GetArrayLength(outInts) < 3 || env->GetArrayLength(outLongs) < 1 || env->GetArrayLength(outFloats) < 4) {
        return env->NewStringUTF("");
    }

    const auto r = cinencci::CinencciFirConvolver::benchmarkTapCount(
        tapCount,
        sampleRateHz,
        bufferFrames,
        iterations,
        maxAllowedCpuPercent
    );

    jint ints[3] = {
        r.passed ? 1 : 0,
        r.memoryAllocated ? 1 : 0,
        r.tapCount
    };
    env->SetIntArrayRegion(outInts, 0, 3, ints);

    jlong longs[1] = { r.memoryBytes };
    env->SetLongArrayRegion(outLongs, 0, 1, longs);

    jfloat floats[4] = {
        r.avgBlockTimeUs,
        r.maxBlockTimeUs,
        r.deadlineUs,
        r.cpuLoadPercent
    };
    env->SetFloatArrayRegion(outFloats, 0, 4, floats);

    return env->NewStringUTF(r.partitionSummary.c_str());
}

JNIEXPORT jlong JNICALL
Java_com_example_audio_dsp_NativeFirConvolver_nativeEstimateMemoryBytes(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint tapCount,
    jint channelCount
) {
    return static_cast<jlong>(cinencci::CinencciFirConvolver::estimateMemoryBytes(tapCount, channelCount));
}

// =========================================================================
// CinencciUsbDacEngine (libusb UAC1 / UAC2 / UAC3 Generic Driver) JNI Bridge
// =========================================================================

JNIEXPORT jlong JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeCreateEngine(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    auto* engine = new cinencci::CinencciUsbDacEngine();
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeDestroyEngine(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromUsbHandle(handle);
    if (engine) {
        delete engine;
    }
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeOpenAndStart(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jint sysFd,
    jbyteArray rawDescriptors,
    jint vendorId,
    jint productId,
    jint requestedSampleRate,
    jint requestedChannels,
    jint requestedBits,
    jboolean hardwareVolumeMode,
    jfloat initialVolumeFraction
) {
    auto* engine = fromUsbHandle(handle);
    if (!engine || sysFd < 0) return JNI_FALSE;

    jbyte* descPtr = nullptr;
    jsize descLen = 0;
    if (rawDescriptors != nullptr) {
        descLen = env->GetArrayLength(rawDescriptors);
        if (descLen > 0) {
            jboolean isCopy = JNI_FALSE;
            descPtr = env->GetByteArrayElements(rawDescriptors, &isCopy);
        }
    }

    const bool ok = engine->openAndStart(
        sysFd,
        reinterpret_cast<const uint8_t*>(descPtr),
        static_cast<int32_t>(descLen),
        vendorId,
        productId,
        requestedSampleRate,
        requestedChannels,
        requestedBits,
        hardwareVolumeMode == JNI_TRUE,
        initialVolumeFraction,
        cinencci::USB_STREAM_PCM,
        false
    );

    if (descPtr != nullptr) {
        env->ReleaseByteArrayElements(rawDescriptors, descPtr, JNI_ABORT);
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeOpenAndStartEx(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jint sysFd,
    jbyteArray rawDescriptors,
    jint vendorId,
    jint productId,
    jint requestedSampleRate,
    jint requestedChannels,
    jint requestedBits,
    jboolean hardwareVolumeMode,
    jfloat initialVolumeFraction,
    jint streamMode,
    jboolean startPaused
) {
    auto* engine = fromUsbHandle(handle);
    if (!engine || sysFd < 0) return JNI_FALSE;

    jbyte* descPtr = nullptr;
    jsize descLen = 0;
    if (rawDescriptors != nullptr) {
        descLen = env->GetArrayLength(rawDescriptors);
        if (descLen > 0) {
            jboolean isCopy = JNI_FALSE;
            descPtr = env->GetByteArrayElements(rawDescriptors, &isCopy);
        }
    }

    const bool ok = engine->openAndStart(
        sysFd,
        reinterpret_cast<const uint8_t*>(descPtr),
        static_cast<int32_t>(descLen),
        vendorId,
        productId,
        requestedSampleRate,
        requestedChannels,
        requestedBits,
        hardwareVolumeMode == JNI_TRUE,
        initialVolumeFraction,
        streamMode,
        startPaused == JNI_TRUE
    );

    if (descPtr != nullptr) {
        env->ReleaseByteArrayElements(rawDescriptors, descPtr, JNI_ABORT);
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativePause(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromUsbHandle(handle);
    return (engine && engine->pause()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeResume(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromUsbHandle(handle);
    return (engine && engine->resume()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeFlush(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromUsbHandle(handle);
    return (engine && engine->flush()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeDrain(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jint timeoutMs
) {
    auto* engine = fromUsbHandle(handle);
    return (engine && engine->drain(timeoutMs)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeAbortWrites(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromUsbHandle(handle);
    if (engine) {
        engine->abortWrites();
    }
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeStopAndClose(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromUsbHandle(handle);
    if (engine) {
        engine->stopAndClose();
    }
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeSetHardwareVolume(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jfloat fraction
) {
    auto* engine = fromUsbHandle(handle);
    if (engine) {
        engine->setHardwareVolume(fraction);
    }
}

JNIEXPORT void JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeSetDuckGain(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jfloat gain
) {
    auto* engine = fromUsbHandle(handle);
    if (engine) {
        engine->setDuckGain(gain);
    }
}

JNIEXPORT jint JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeWriteBytes(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jbyteArray data,
    jint offsetBytes,
    jint countBytes
) {
    auto* engine = fromUsbHandle(handle);
    if (!engine || !data || countBytes <= 0 || offsetBytes < 0) return 0;
    const jsize arrLen = env->GetArrayLength(data);
    if (offsetBytes + countBytes > arrLen) return -1;

    jboolean isCopy = JNI_FALSE;
    jbyte* ptr = env->GetByteArrayElements(data, &isCopy);
    if (!ptr) return -1;

    const int32_t res = engine->writeRawBytes(
        reinterpret_cast<const uint8_t*>(ptr + offsetBytes),
        countBytes
    );
    env->ReleaseByteArrayElements(data, ptr, JNI_ABORT);
    return res;
}

JNIEXPORT jstring JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeGetTelemetry(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jintArray outInts,
    jlongArray outLongs,
    jfloatArray outFloats
) {
    auto* engine = fromUsbHandle(handle);
    if (!engine || !outInts || !outLongs || !outFloats) return env->NewStringUTF("");
    if (env->GetArrayLength(outInts) < 23 || env->GetArrayLength(outLongs) < 7 || env->GetArrayLength(outFloats) < 1) {
        return env->NewStringUTF("");
    }

    const auto t = engine->getTelemetry();
    const jint flags =
        (t.hasFeedbackEndpoint ? 1 : 0) |
        (t.isAsyncMode ? 2 : 0) |
        (t.hasHardwareVolume ? 4 : 0) |
        (t.isKtMicroQuirkApplied ? 8 : 0) |
        (t.isRawDsdActive ? 16 : 0) |
        (t.isDopActive ? 32 : 0);

    jint ints[23] = {
        t.isDeviceOpen ? 1 : 0,
        t.isStreaming ? 1 : 0,
        t.isPaused ? 1 : 0,
        t.isDisconnected ? 1 : 0,
        t.vendorId,
        t.productId,
        t.uacVersion,
        t.usbSpeedCode,
        t.acInterface,
        t.asInterface,
        t.altSetting,
        t.sampleRate,
        t.channels,
        t.subslotBytes,
        t.bitResolution,
        t.maxPacketBytes,
        t.packetsPerSecond,
        flags,
        t.featureUnitId,
        t.hardwareVolumeRaw16,
        t.lastLibusbError,
        t.ringFilledFrames,
        t.estimatedLatencyMs
    };
    env->SetIntArrayRegion(outInts, 0, 23, ints);

    jlong longs[7] = {
        static_cast<jlong>(t.isoTransfersSubmitted),
        static_cast<jlong>(t.isoTransfersCompleted),
        static_cast<jlong>(t.isoTransferErrors),
        static_cast<jlong>(t.underrunEvents),
        static_cast<jlong>(t.framesWrittenToRing),
        static_cast<jlong>(t.framesSentToUsb),
        static_cast<jlong>(t.feedbackFreqQ16)
    };
    env->SetLongArrayRegion(outLongs, 0, 7, longs);

    jfloat floats[1] = { t.hardwareVolumeFraction };
    env->SetFloatArrayRegion(outFloats, 0, 1, floats);

    return env->NewStringUTF(t.diagnosticSummary.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_audio_nativeengine_NativeUsbDacEngine_nativeGetDiagnosticLog(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromUsbHandle(handle);
    if (!engine) return env->NewStringUTF("");
    const std::string logStr = engine->getDiagnosticLog();
    return env->NewStringUTF(logStr.c_str());
}

} // extern "C"
