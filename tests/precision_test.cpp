// SPDX-License-Identifier: GPL-3.0-only
#include "usb/pcm/usb_pcm_pipeline.h"
#include <cassert>
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>
#include <array>
#include <random>
int main(){
    std::mt19937 rng(0x414d4849);uint64_t checked=0;
    for(int inputBits:std::array<int,3>{16,24,32})for(int outputBits:std::array<int,3>{16,24,32}){
        if(outputBits<inputBits)continue;
        for(int slot:std::array<int,3>{2,3,4}){
            if(slot*8<outputBits)continue;
            for(int rate:std::array<int,4>{44100,48000,96000,192000}){
                neri::usb::PcmPipeline p;std::string error;
                int encoding=inputBits==16?2:inputBits==24?21:22;
                neri::usb::PcmPipelineConfig config{{rate,2,slot,outputBits,2*slot},{rate,2,encoding},200,1024,8};
                assert(p.configure(config,&error));p.setBitPerfect(true);
                constexpr size_t samples=2048;
                std::vector<uint8_t> in(samples*inputBits/8),out(samples*slot);
                std::vector<int64_t> values(samples);
                for(size_t i=0;i<samples;i++){
                    uint32_t u=rng();const uint32_t mask=inputBits==32?UINT32_MAX:(uint32_t{1}<<inputBits)-1;
                    if(i==0)u=0;
                    if(i==1)u=1;
                    if(i==2)u=mask;
                    if(i==3)u=uint32_t{1}<<(inputBits-1);
                    if(i==4)u=(uint32_t{1}<<(inputBits-1))-1;
                    if(i==5)u=0x01000001;
                    u&=mask;int64_t signedValue=u;if(u&(uint32_t{1}<<(inputBits-1)))signedValue-=int64_t{1}<<inputBits;values[i]=signedValue;
                    for(int b=0;b<inputBits/8;b++)in[i*(inputBits/8)+b]=static_cast<uint8_t>(u>>(8*b));
                }
                assert(p.write(in.data(),in.size(),&error)==in.size());assert(p.fill(out.data(),out.size(),true)==out.size());
                for(size_t i=0;i<samples;i++){
                    int64_t shifted=values[i]*(int64_t{1}<<(outputBits-inputBits));
                    uint64_t mask=outputBits==32?UINT64_C(0xffffffff):(UINT64_C(1)<<outputBits)-1;
                    uint64_t expected=(static_cast<uint64_t>(shifted)&mask)<<(slot*8-outputBits);
                    for(int b=0;b<slot;b++){assert(out[i*slot+b]==static_cast<uint8_t>(expected>>(b*8)));checked++;}
                }
            }
        }
    }
    std::printf("Exact integer PCM container checks: %llu bytes passed\n",static_cast<unsigned long long>(checked));
}
