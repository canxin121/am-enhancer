// SPDX-License-Identifier: GPL-3.0-only
#include "usb/pcm/usb_pcm_pipeline.h"
#include <array>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>
#include <random>
static uint64_t checks=0;
static void encode(uint8_t* p,int64_t x,int bits,int slot){const uint64_t v=(static_cast<uint64_t>(x)&((uint64_t{1}<<bits)-1))<<(slot*8-bits);for(int i=0;i<slot;i++)p[i]=static_cast<uint8_t>(v>>(8*i));}
static int64_t decode(const uint8_t* p,int bits,int slot){uint64_t v=0;for(int i=0;i<slot;i++)v|=uint64_t{p[i]}<<(8*i);v>>=slot*8-bits;return (v&(uint64_t{1}<<(bits-1)))?static_cast<int64_t>(v)-(int64_t{1}<<bits):static_cast<int64_t>(v);}
int main(){
 std::mt19937 rng(0x653050);
 for(int sourceBits:std::array<int,3>{16,24,32})for(int outBits:std::array<int,3>{16,24,32})for(int slot:std::array<int,3>{2,3,4}){
  if(outBits<sourceBits||slot*8<outBits)continue;
  for(int rate:std::array<int,4>{44100,48000,96000,192000})for(float gain:std::array<float,7>{0.f,.0001f,.2f,.5f,.8f,.99999994f,1.f}){
   neri::usb::PcmPipeline p;std::string error;int enc=sourceBits==16?2:sourceBits==24?21:22;int frame=2*slot;
   assert(p.configure({{rate,2,slot,outBits,frame},{rate,2,enc},200,1024,8},&error));p.setBitPerfect(true);
   constexpr size_t samples=1024;std::vector<uint8_t> in(samples*(sourceBits/8)),out(samples*slot);std::vector<int64_t> values(samples);
   for(size_t i=0;i<samples;i++){uint64_t raw=rng()&((uint64_t{1}<<sourceBits)-1);if(i==0)raw=uint64_t{1}<<(sourceBits-1);if(i==1)raw=(uint64_t{1}<<(sourceBits-1))-1;if(i==2)raw=1;if(i==3)raw=(uint64_t{1}<<sourceBits)-1;values[i]=(raw&(uint64_t{1}<<(sourceBits-1)))?static_cast<int64_t>(raw)-(int64_t{1}<<sourceBits):static_cast<int64_t>(raw);encode(in.data()+i*(sourceBits/8),values[i],sourceBits,sourceBits/8);}
   assert(p.write(in.data(),in.size(),&error)==in.size());
   p.setHostVolume(gain); // Changing volume AFTER queueing must affect this output, not only later input.
   assert(p.fill(out.data(),out.size(),true)==out.size());checks++;
   int64_t q=static_cast<int64_t>(std::llround(static_cast<double>(gain)*2147483648.0));bool nonzero=false;
   for(size_t i=0;i<samples;i++){int64_t value=values[i]*(int64_t{1}<<(outBits-sourceBits));int64_t product=value*q;int64_t want=gain==1.f?value:product>=0?(product+(int64_t{1}<<30))/(int64_t{1}<<31):-((-product+(int64_t{1}<<30))/(int64_t{1}<<31));int64_t actual=decode(out.data()+i*slot,outBits,slot);assert(actual==want);nonzero|=actual!=0;checks++;}
   assert(gain==0.f?!nonzero:nonzero);assert(p.queuedFrames()==0);checks+=2;
   auto snap=p.snapshot();assert(gain==0.f?snap.signalOutputFrames==0:snap.signalOutputFrames>0);checks++;
   // Intentional pause must preserve data. Zero gain alone must not do so.
   assert(p.write(in.data(),in.size(),&error)==in.size());size_t queued=p.queuedFrames();assert(p.fill(out.data(),out.size(),false)==0);assert(p.queuedFrames()==queued);assert(p.fill(out.data(),out.size(),true)==out.size());checks+=3;
  }
 }
 // Exact unity preserves the 32-bit low bits, not just float32's precision.
 neri::usb::PcmPipeline p;std::string err;assert(p.configure({{48000,2,4,32,8},{48000,2,22},200,256,8},&err));p.setBitPerfect(true);p.setHostVolume(1.f);
 std::vector<uint8_t> in={1,0,0,1,255,255,255,126},out(8);assert(p.write(in.data(),8,&err)==8);assert(p.fill(out.data(),8,true)==8);assert(out==in);checks++;
 std::printf("Actual native PCM gain/consumption: %llu checks passed\n",static_cast<unsigned long long>(checks));
}
