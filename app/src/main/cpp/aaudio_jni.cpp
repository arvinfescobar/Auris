#include "AurisAAudioEngine.h"
#include <jni.h>
#include <cstdint>

namespace {
inline auris::AurisAAudioEngine* fromHandle(jlong handle) {
    return reinterpret_cast<auris::AurisAAudioEngine*>(handle);
}
} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeCreateEngine(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    auto* engine = new auris::AurisAAudioEngine();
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
    jint preferredDeviceId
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
        preferredDeviceId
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
Java_com_example_audio_nativeengine_NativeAAudioEngine_nativeStopStream(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    return (engine && engine->stop()) ? JNI_TRUE : JNI_FALSE;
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
    if (env->GetArrayLength(outInts) < 20 || env->GetArrayLength(outLongs) < 2) return JNI_FALSE;

    const auto t = engine->getTelemetry();
    jint ints[20] = {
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
        t.xRunCount + t.callbackUnderrunCount
    };
    env->SetIntArrayRegion(outInts, 0, 20, ints);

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

} // extern "C"
