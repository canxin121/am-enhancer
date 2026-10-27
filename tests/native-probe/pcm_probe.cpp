// Test-only JNI library. Never included in the module APK. Uses the actual production PCM pipeline.
#include "usb/pcm/usb_pcm_pipeline.h"
#include <jni.h>
#include <cstdint>
#include <memory>
#include <string>
struct Pipe { neri::usb::PcmPipeline pcm; };
static Pipe* pipe(jlong h){return reinterpret_cast<Pipe*>(static_cast<intptr_t>(h));}
extern "C" JNIEXPORT jlong JNICALL Java_org_research_amhifi_tests_NativePcmProbe_create(JNIEnv*,jclass,jint rate,jint bits){
 auto p=std::make_unique<Pipe>();std::string error;int slot=bits/8;int enc=bits==16?2:bits==24?21:bits==32?22:0;
 if(enc==0||!p->pcm.configure({{rate,2,slot,bits,slot*2},{rate,2,enc},200,256,8},&error))return 0;
 p->pcm.setBitPerfect(true);p->pcm.setHostVolume(1.f);return static_cast<jlong>(reinterpret_cast<intptr_t>(p.release()));
}
extern "C" JNIEXPORT jint JNICALL Java_org_research_amhifi_tests_NativePcmProbe_write(JNIEnv* e,jclass,jlong h,jobject b,jint offset,jint count){
 if(h==0||offset<0||count<0)return -1;auto* p=static_cast<uint8_t*>(e->GetDirectBufferAddress(b));jlong capacity=e->GetDirectBufferCapacity(b);if(p==nullptr||static_cast<jlong>(offset)+count>capacity)return -1;
 std::string error;return static_cast<jint>(pipe(h)->pcm.write(p+offset,static_cast<size_t>(count),&error));
}
extern "C" JNIEXPORT jint JNICALL Java_org_research_amhifi_tests_NativePcmProbe_pull(JNIEnv* e,jclass,jlong h,jobject b,jint count,jboolean playing){
 if(h==0||count<0)return -1;auto* p=static_cast<uint8_t*>(e->GetDirectBufferAddress(b));if(p==nullptr||count>e->GetDirectBufferCapacity(b))return -1;return static_cast<jint>(pipe(h)->pcm.fill(p,static_cast<size_t>(count),playing==JNI_TRUE));
}
extern "C" JNIEXPORT void JNICALL Java_org_research_amhifi_tests_NativePcmProbe_volume(JNIEnv*,jclass,jlong h,jfloat gain){if(h!=0)pipe(h)->pcm.setHostVolume(gain);}
extern "C" JNIEXPORT void JNICALL Java_org_research_amhifi_tests_NativePcmProbe_flush(JNIEnv*,jclass,jlong h){if(h!=0){pipe(h)->pcm.clear();pipe(h)->pcm.resetCounters();}}
extern "C" JNIEXPORT jlong JNICALL Java_org_research_amhifi_tests_NativePcmProbe_queued(JNIEnv*,jclass,jlong h){return h==0?0:static_cast<jlong>(pipe(h)->pcm.queuedFrames());}
extern "C" JNIEXPORT void JNICALL Java_org_research_amhifi_tests_NativePcmProbe_close(JNIEnv*,jclass,jlong h){delete pipe(h);}

extern "C" JNIEXPORT jlong JNICALL Java_org_research_amhifi_tests_NativePcmProbe_createConverted(JNIEnv*,jclass,jint inRate,jint outRate){
 auto p=std::make_unique<Pipe>();std::string error;
 if(!p->pcm.configure({{outRate,2,4,32,8},{inRate,2,2},200,256,8},&error))return 0;
 p->pcm.setBitPerfect(false);p->pcm.setHostVolume(1.f);return static_cast<jlong>(reinterpret_cast<intptr_t>(p.release()));
}
extern "C" JNIEXPORT jboolean JNICALL Java_org_research_amhifi_tests_NativePcmProbe_drain(JNIEnv*,jclass,jlong h){if(!h)return JNI_FALSE;std::string error;return pipe(h)->pcm.drainResampler(&error)?JNI_TRUE:JNI_FALSE;}
