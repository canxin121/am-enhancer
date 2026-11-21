// SPDX-License-Identifier: MIT
#pragma once

#include "pcm_queue.h"

#include <cstdint>
#include <string>
#include <vector>

namespace ame::usb {

struct Endpoint {
    int address = 0;
    int bytes = 0;
    int ticks = 0;
    int attributes = 0;
    int syncAddress = 0;
};

struct Entity {
    int id = 0;
    int kind = 0;
    int source = 0;
    int clock = 0;
    unsigned controls = 0;
    std::vector<int> clockInputs;
};

struct AudioStream {
    int interface = 0;
    int alternate = 0;
    int controlInterface = -1;
    bool uac2 = false;
    bool endpointRateControl = false;
    int terminal = 0;
    int channels = 0;
    int bits = 0;
    int slot = 0;
    int ticksPerSecond = 0;
    Endpoint output;
    Endpoint feedback;
    std::vector<int> rates;
    bool continuousRates = false;
    std::vector<Entity> entities;

    bool supports(const Format& format) const;
};

// USB 2.0 Chapter 9 descriptors and USB Audio class 1.0/2.0 Type I PCM.
std::vector<AudioStream> parseConfiguration(const std::vector<std::uint8_t>& bytes, int usbSpeed);

class Control {
public:
    virtual int request(int type, int request, int value, int index, void* data, int length) = 0;
    virtual ~Control() = default;
};

enum class RateProof { Unverified, ReadBack, FixedDescriptor };
RateProof verifyRate(Control& control, const AudioStream& stream, int rate, bool maySet);
std::string readHardwareState(Control& control, const AudioStream& stream);

class PacketClock {
public:
    void reset(int rate, int ticksPerSecond, int interval);
    bool feedback(const std::uint8_t* bytes, unsigned length);
    unsigned nextFrames();
private:
    std::uint64_t rateQ16_ = 0;
    std::uint64_t remainder_ = 0;
    int nominalRate_ = 0;
    int ticksPerSecond_ = 0;
    int interval_ = 0;
};

}  // namespace ame::usb
