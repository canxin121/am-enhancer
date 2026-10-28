// SPDX-License-Identifier: GPL-3.0-only
#include "usb/exclusive/usb_exclusive_session_internal.h"
#include "usb/pcm/usb_pcm_codec.h"
#include <jni.h>
#include <mutex>
using namespace neri::usb::exclusive;
extern "C" JNIEXPORT jboolean JNICALL
Java_cn_cxits_amenhancer_NativeUsb_nativeHealthy(JNIEnv*,jclass,jlong value) {
    const auto h=acquireHandle(value);
    return h && !h->recovery.closing.load() && h->recovery.deviceOnline.load() &&
        !h->recovery.transportFailed.load() ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_cn_cxits_amenhancer_NativeUsb_nativeExactFormat(JNIEnv*,jclass,jlong value,jint rate,jint channels,jint encoding) {
    const auto h=acquireHandle(value);
    if(!h)return JNI_FALSE;
    std::lock_guard<std::mutex> lock(h->apiLock);
    const int bits=neri::usb::integerPcmBitsForEncoding(encoding);
    const std::string& status=h->device.sampleRateControlStatus;
    const bool verifiedRate = status=="set_cur_verified" || status=="set_cur_verified_after_settle" ||
        status=="fixed_get_cur_verified" || status=="read_only_get_cur_verified" ||
        status.rfind("fixed_descriptor_",0)==0;
    if(!verifiedRate || h->device.negotiatedSampleRate!=rate)return JNI_FALSE;

    return !h->recovery.closing.load() && bits>0 &&
        h->device.sampleRate==rate && h->device.channelCount==channels &&
        h->device.bitsPerSample>=bits && h->device.bitsPerSample<=32 &&
        h->device.subslotBytes*8>=h->device.bitsPerSample ? JNI_TRUE:JNI_FALSE;
}
extern "C" JNIEXPORT jlongArray JNICALL
Java_cn_cxits_amenhancer_NativeUsb_nativeFormat(JNIEnv* e,jclass,jlong value) {
    const auto h=acquireHandle(value);if(!h)return nullptr;
    std::lock_guard<std::mutex> lock(h->apiLock);
    const jlong vals[]={h->device.sampleRate,h->device.channelCount,h->device.bitsPerSample,h->device.subslotBytes};
    jlongArray a=e->NewLongArray(4);if(a)e->SetLongArrayRegion(a,0,4,vals);return a;
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_cn_cxits_amenhancer_NativeUsb_nativeOutputStats(JNIEnv* env,jclass,jlong value) {
    const auto h=acquireHandle(value);if(!h)return nullptr;
    const auto pcm=h->player.pcmPipeline.snapshot();
    const jlong data[]={h->transfer.running.load()?1:0,h->player.playbackEnabled.load()?1:0,
        h->player.focusMuted.load()?1:0,h->player.completedAudioFrames.load(),
        static_cast<jlong>(h->player.pcmPipeline.queuedFrames())+h->player.stagedPlayerFrames.load()+queuedPlayerReplayFrames(h.get()),
        pcm.inputBytes,pcm.signalOutputFrames,pcm.silentOutputFrames,pcm.underrunBytes,
        static_cast<jlong>(pcm.lastOutputPeak*1000000.0f),static_cast<jlong>(pcm.targetGain*1000000.0f)};
    jlongArray out=env->NewLongArray(11);if(out)env->SetLongArrayRegion(out,0,11,data);return out;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_cn_cxits_amenhancer_NativeUsb_nativeAllowManualResampling(JNIEnv*,jclass,jlong value,jboolean enabled) {
    const auto h=acquireHandle(value);if(!h)return JNI_FALSE;
    std::lock_guard<std::mutex> lock(h->apiLock);
    if(h->recovery.closing.load() || h->transfer.running.load())return JNI_FALSE;
    h->player.manualResamplingAllowed.store(enabled==JNI_TRUE);return JNI_TRUE;
}
