// SPDX-License-Identifier: MIT
// Test-only JNI binding to the production PCM queue.
#include "pcm_queue.h"
#include <jni.h>
#include <cstdint>
#include <memory>
using ame::usb::PcmQueue;
static PcmQueue* pipe(jlong h){return reinterpret_cast<PcmQueue*>(static_cast<intptr_t>(h));}
extern "C" JNIEXPORT jlong JNICALL Java_cn_cxits_amenhancer_tests_NativePcmProbe_create(JNIEnv*,jclass,jint rate,jint bits){
 auto p=std::make_unique<PcmQueue>();
 if(!p->prepare({rate,2,bits,bits/8},rate,bits,200,false))return 0;
 return static_cast<jlong>(reinterpret_cast<intptr_t>(p.release()));
}
extern "C" JNIEXPORT jint JNICALL Java_cn_cxits_amenhancer_tests_NativePcmProbe_write(JNIEnv* e,jclass,jlong h,jobject b,jint offset,jint count){
 if(h==0||offset<0||count<0)return -1;auto* p=static_cast<uint8_t*>(e->GetDirectBufferAddress(b));jlong capacity=e->GetDirectBufferCapacity(b);if(p==nullptr||static_cast<jlong>(offset)+count>capacity)return -1;
 return static_cast<jint>(pipe(h)->write(p+offset,static_cast<size_t>(count)));
}
extern "C" JNIEXPORT jint JNICALL Java_cn_cxits_amenhancer_tests_NativePcmProbe_pull(JNIEnv* e,jclass,jlong h,jobject b,jint count,jboolean playing){
 if(h==0||count<0)return -1;
 auto* p=static_cast<uint8_t*>(e->GetDirectBufferAddress(b));
 if(p==nullptr||count>e->GetDirectBufferCapacity(b))return -1;
 if(playing!=JNI_TRUE)return 0;
 const auto frame=pipe(h)->frameBytes();
 const auto result=pipe(h)->render(0,p,static_cast<size_t>(count)/frame);
 pipe(h)->consume(result.frames);
 return static_cast<jint>(result.frames*frame);
}
extern "C" JNIEXPORT void JNICALL Java_cn_cxits_amenhancer_tests_NativePcmProbe_volume(JNIEnv*,jclass,jlong h,jfloat gain){if(h!=0)pipe(h)->setGain(gain);}
extern "C" JNIEXPORT void JNICALL Java_cn_cxits_amenhancer_tests_NativePcmProbe_flush(JNIEnv*,jclass,jlong h){if(h!=0)pipe(h)->clear();}
extern "C" JNIEXPORT jlong JNICALL Java_cn_cxits_amenhancer_tests_NativePcmProbe_queued(JNIEnv*,jclass,jlong h){return h==0?0:static_cast<jlong>(pipe(h)->queued());}
extern "C" JNIEXPORT void JNICALL Java_cn_cxits_amenhancer_tests_NativePcmProbe_close(JNIEnv*,jclass,jlong h){delete pipe(h);}

extern "C" JNIEXPORT jlong JNICALL Java_cn_cxits_amenhancer_tests_NativePcmProbe_createConverted(JNIEnv*,jclass,jint inRate,jint outRate){
 auto p=std::make_unique<PcmQueue>();
 if(!p->prepare({outRate,2,32,4},inRate,16,200,true))return 0;
 return static_cast<jlong>(reinterpret_cast<intptr_t>(p.release()));
}
extern "C" JNIEXPORT jboolean JNICALL Java_cn_cxits_amenhancer_tests_NativePcmProbe_drain(JNIEnv*,jclass,jlong h){return h!=0&&pipe(h)->drain()?JNI_TRUE:JNI_FALSE;}
