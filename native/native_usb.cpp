// SPDX-License-Identifier: MIT
#include "usb_playback.h"

#include <jni.h>
#include <limits>
#include <unordered_map>

namespace {

using ame::usb::Format;
using ame::usb::UsbPlayback;
using ame::usb::integerBits;

std::mutex registryMutex;
std::unordered_map<jlong, std::shared_ptr<UsbPlayback>> sessions;
jlong nextHandle = 1;
thread_local std::string openError;

template<typename T, typename F>
T use(jlong handle, T absent, F&& operation) noexcept {
    try {
        std::shared_ptr<UsbPlayback> session;
        {
            std::lock_guard lock(registryMutex);
            auto found = sessions.find(handle);
            if (found == sessions.end()) return absent;
            session = found->second;
        }
        return operation(*session);
    } catch (...) {
        return absent;
    }
}

template<std::size_t N>
jlongArray makeArray(JNIEnv* env, const std::array<std::int64_t, N>& values) {
    std::array<jlong, N> copy{};
    for (std::size_t i = 0; i < N; ++i) copy[i] = values[i];
    jlongArray result = env->NewLongArray(N);
    if (result) env->SetLongArrayRegion(result, 0, N, copy.data());
    return result;
}

}  // namespace

#define USB_JNI(name) Java_cn_cxits_amenhancer_NativeUsb_##name

extern "C" JNIEXPORT jlong JNICALL USB_JNI(nativeOpen)(
        JNIEnv*, jclass, jint fd, jint rate, jint channels, jint bits, jint slot) {
    try {
        openError.clear();
        auto session = std::make_shared<UsbPlayback>(Format{rate, channels, bits, slot});
        if (!session->open(fd, openError)) return 0;
        std::lock_guard lock(registryMutex);
        if (nextHandle == std::numeric_limits<jlong>::max()) return 0;
        const auto handle = nextHandle++;
        sessions.emplace(handle, std::move(session));
        return handle;
    } catch (...) {
        openError.clear();
        return 0;
    }
}

extern "C" JNIEXPORT jstring JNICALL USB_JNI(nativeLastOpenError)(JNIEnv* env, jclass) {
    return env->NewStringUTF(openError.empty() ? "USB stream allocation failed" : openError.c_str());
}

extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativeHealthy)(JNIEnv*, jclass, jlong handle) {
    return use(handle, false, [](UsbPlayback& session) { return session.healthy(); });
}

extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativeExactFormat)(
        JNIEnv*, jclass, jlong handle, jint rate, jint channels, jint encoding) {
    return use(handle, false, [&](UsbPlayback& session) { return session.exact(rate, channels, integerBits(encoding)); });
}

extern "C" JNIEXPORT jlongArray JNICALL USB_JNI(nativeFormat)(JNIEnv* env, jclass, jlong handle) {
    return use(handle, jlongArray{}, [&](UsbPlayback& session) {
        const auto f = session.format();
        return makeArray(env, std::array<std::int64_t, 4>{f.rate, f.channels, f.bits, f.slot});
    });
}

extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativeAllowManualResampling)(
        JNIEnv*, jclass, jlong handle, jboolean enabled) {
    return use(handle, false, [&](UsbPlayback& session) { return session.allowResampling(enabled == JNI_TRUE); });
}

extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativeConfigurePlayerBufferDuration)(
        JNIEnv*, jclass, jlong handle, jint ms) {
    return use(handle, false, [&](UsbPlayback& session) { return session.setBuffer(ms); });
}

extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativeConfigurePlayerTransferWindow)(
        JNIEnv*, jclass, jlong handle, jint ms) {
    return use(handle, false, [&](UsbPlayback& session) { return session.setWindow(ms); });
}

extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativePreparePlayerPcm)(
        JNIEnv*, jclass, jlong handle, jint rate, jint channels, jint encoding) {
    return use(handle, false, [&](UsbPlayback& session) {
        return channels == session.format().channels && session.prepare(rate, integerBits(encoding));
    });
}

extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativeSetPlayerBitPerfect)(
        JNIEnv*, jclass, jlong handle, jboolean enabled) {
    return use(handle, false, [&](UsbPlayback& session) { return session.bitPerfect(enabled == JNI_TRUE); });
}

extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativeSetPlayerVolume)(
        JNIEnv*, jclass, jlong handle, jfloat volume) {
    return use(handle, false, [&](UsbPlayback& session) { return session.setGain(volume); });
}

extern "C" JNIEXPORT jint JNICALL USB_JNI(nativeWritePlayerPcm)(
        JNIEnv* env, jclass, jlong handle, jobject buffer, jint offset, jint bytes, jfloat gain) {
    if (!buffer || offset < 0 || bytes < 0) return -1;
    const auto* data = static_cast<const std::uint8_t*>(env->GetDirectBufferAddress(buffer));
    const auto capacity = env->GetDirectBufferCapacity(buffer);
    if (!data || static_cast<jlong>(offset) + bytes > capacity) return -1;
    return use(handle, jint{-1}, [&](UsbPlayback& session) { return session.write(data + offset, bytes, gain); });
}

extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativePlayPlayerPcm)(JNIEnv*, jclass, jlong handle) {
    return use(handle, false, [](UsbPlayback& session) { return session.play(); });
}
extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativePausePlayerPcm)(JNIEnv*, jclass, jlong handle) {
    return use(handle, false, [](UsbPlayback& session) { return session.pause(false); });
}
extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativeFlushPlayerPcm)(JNIEnv*, jclass, jlong handle) {
    return use(handle, false, [](UsbPlayback& session) { return session.pause(true); });
}
extern "C" JNIEXPORT jboolean JNICALL USB_JNI(nativeDrainPlayerPcm)(JNIEnv*, jclass, jlong handle) {
    return use(handle, false, [](UsbPlayback& session) { return session.drain(); });
}

extern "C" JNIEXPORT jlongArray JNICALL USB_JNI(nativeOutputStats)(JNIEnv* env, jclass, jlong handle) {
    return use(handle, jlongArray{}, [&](UsbPlayback& session) { return makeArray(env, session.stats()); });
}
extern "C" JNIEXPORT jlong JNICALL USB_JNI(nativeGetCompletedAudioFrames)(JNIEnv*, jclass, jlong handle) {
    return use(handle, jlong{0}, [](UsbPlayback& session) { return session.stats()[3]; });
}
extern "C" JNIEXPORT jlong JNICALL USB_JNI(nativeGetQueuedPlayerFrames)(JNIEnv*, jclass, jlong handle) {
    return use(handle, jlong{0}, [](UsbPlayback& session) { return session.stats()[4]; });
}
extern "C" JNIEXPORT jlong JNICALL USB_JNI(nativeGetPlayerPcmFreeBytes)(JNIEnv*, jclass, jlong handle) {
    return use(handle, jlong{0}, [](UsbPlayback& session) { return session.freeBytes(); });
}

extern "C" JNIEXPORT jstring JNICALL USB_JNI(nativeReadHardwareState)(JNIEnv* env, jclass, jlong handle) {
    return use(handle, jstring{}, [&](UsbPlayback& session) {
        return env->NewStringUTF(session.hardwareState().c_str());
    });
}
extern "C" JNIEXPORT jstring JNICALL USB_JNI(nativeRuntimeReport)(JNIEnv* env, jclass, jlong handle) {
    return use(handle, jstring{}, [&](UsbPlayback& session) { return env->NewStringUTF(session.report().c_str()); });
}

extern "C" JNIEXPORT void JNICALL USB_JNI(nativeStop)(JNIEnv*, jclass, jlong handle) {
    use(handle, false, [](UsbPlayback& session) { return session.pause(true); });
}
extern "C" JNIEXPORT void JNICALL USB_JNI(nativeMarkDeviceDetached)(JNIEnv*, jclass, jlong handle) {
    use(handle, false, [](UsbPlayback& session) { session.detach(); return true; });
}
extern "C" JNIEXPORT void JNICALL USB_JNI(nativeClose)(JNIEnv*, jclass, jlong handle) {
    try {
        std::shared_ptr<UsbPlayback> session;
        {
            std::lock_guard lock(registryMutex);
            auto found = sessions.find(handle);
            if (found == sessions.end()) return;
            session = std::move(found->second);
            sessions.erase(found);
        }
        session->close();
    } catch (...) {
        // The session owns the descriptor and any worker until destruction.
    }
}

#undef USB_JNI
