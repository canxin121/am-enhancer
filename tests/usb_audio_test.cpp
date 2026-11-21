// SPDX-License-Identifier: MIT
#include "usb_audio.h"

#include <array>
#include <cassert>
#include <cerrno>
#include <cmath>
#include <cstdio>
#include <initializer_list>
#include <vector>

namespace {
using namespace ame::usb;
using Bytes = std::vector<std::uint8_t>;

void append(Bytes& config, std::initializer_list<std::uint8_t> descriptor) {
    assert(descriptor.size() == *descriptor.begin());
    config.insert(config.end(), descriptor);
    config[2] = static_cast<std::uint8_t>(config.size());
    config[3] = static_cast<std::uint8_t>(config.size() >> 8);
}

Bytes uac1(bool frequencyControl, bool feedback) {
    Bytes config{9, 2, 9, 0, 2, 1, 0, 0x80, 50};
    append(config, {9, 4, 0, 0, 0, 1, 1, 0, 0});
    append(config, {9, 0x24, 1, 0, 1, 40, 0, 1, 1});
    append(config, {12, 0x24, 2, 1, 1, 1, 0, 2, 3, 0, 0, 0});
    append(config, {10, 0x24, 6, 2, 1, 1, 3, 0, 0, 0});
    append(config, {9, 0x24, 3, 3, 1, 3, 0, 2, 0});
    append(config, {9, 4, 1, 1, static_cast<std::uint8_t>(feedback ? 2 : 1), 1, 2, 0, 0});
    append(config, {7, 0x24, 1, 1, 1, 1, 0});
    append(config, {11, 0x24, 2, 1, 2, 2, 16, 1, 0x80, 0xbb, 0});
    append(config, {9, 5, 1, 5, 0, 1, 1, 0, static_cast<std::uint8_t>(feedback ? 0x81 : 0)});
    append(config, {7, 0x25, 1, static_cast<std::uint8_t>(frequencyControl), 0, 0, 0});
    if (feedback) append(config, {9, 5, 0x81, 0x11, 3, 0, 1, 0, 0});
    return config;
}

Bytes uac2() {
    Bytes config{9, 2, 9, 0, 2, 1, 0, 0x80, 50};
    append(config, {8, 11, 4, 2, 1, 0, 0x20, 0});
    append(config, {9, 4, 4, 0, 0, 1, 1, 0x20, 0});
    append(config, {17, 0x24, 2, 1, 1, 1, 0, 9, 2, 3, 0, 0, 0, 0, 0, 0, 0});
    append(config, {9, 0x24, 11, 9, 2, 6, 8, 1, 0});
    append(config, {7, 0x24, 12, 8, 7, 5, 0});
    append(config, {8, 0x24, 10, 7, 3, 7, 0, 0});
    append(config, {9, 4, 5, 2, 2, 1, 2, 0x20, 0});
    append(config, {16, 0x24, 1, 1, 0, 1, 1, 0, 0, 0, 2, 3, 0, 0, 0, 0});
    append(config, {6, 0x24, 2, 1, 4, 32});
    append(config, {7, 5, 2, 5, 104, 0, 1});
    append(config, {7, 5, 0x82, 0x11, 4, 0, 4});
    return config;
}

struct FixtureControl final : Control {
    unsigned current = 44100;
    unsigned sets = 0;
    int currentFailure = 0;
    bool honorSet = true;
    bool clockValid = true;

    int request(int type, int request, int value, int index, void* data, int length) override {
        auto* bytes = static_cast<std::uint8_t*>(data);
        unsigned answer;
        if (type == 0x22 && request == 1 && value == 0x100 && index == 1 && length == 3) {
            ++sets;
            if (honorSet) current = bytes[0] | (bytes[1] << 8) | (bytes[2] << 16);
            return length;
        } else if (type == 0x21 && request == 1 && value == 0x100 && index == 0x704 && length == 4) {
            ++sets;
            if (honorSet) current = bytes[0] | (bytes[1] << 8) | (bytes[2] << 16) | (unsigned(bytes[3]) << 24);
            return length;
        } else if ((type == 0xa2 && request == 0x81 && index == 1 && length == 3) ||
                   (type == 0xa1 && request == 1 && index == 0x704 && value == 0x100 && length == 4)) {
            if (currentFailure != 0) return currentFailure;
            answer = current;
        } else if (type == 0xa1 && request == 1 && index == 0x904 && length == 1) {
            answer = 2;
        } else if (type == 0xa1 && request == 1 && index == 0x804 && length == 2) {
            answer = value == 0x100 ? 2 : 1;
        } else if (type == 0xa1 && request == 1 && index == 0x704 && value == 0x200 && length == 1) {
            answer = clockValid;
        } else if (type == 0xa1 && request == 0x81 && index == 0x200) {
            answer = value == 0x100 ? 0 : 0xff00;
        } else {
            return -1;
        }
        for (int i = 0; i < length; ++i) bytes[i] = static_cast<std::uint8_t>(answer >> (8 * i));
        return length;
    }
};

void checkDescriptorsAndRate() {
    constexpr Format fullSpeed{48000, 2, 16, 2};
    auto first = parseConfiguration(uac1(true, true), 2);
    assert(first.size() == 1 && first.front().supports(fullSpeed));
    assert(first.front().feedback.address == 0x81 && first.front().interface == 1);
    assert(!first.front().supports({44100, 2, 16, 2}));
    assert(!first.front().supports({48000, 2, 24, 3}));
    FixtureControl control;
    assert(verifyRate(control, first.front(), 48000, false) == RateProof::Unverified);
    assert(verifyRate(control, first.front(), 48000, true) == RateProof::ReadBack);
    assert(control.sets == 1 && control.current == 48000);
    assert(readHardwareState(control, first.front()) == "hardware_state=read hardware_mute=0 hardware_volume_db256=-256");
    auto missingFeedback = parseConfiguration(uac1(true, false), 2);
    assert(!missingFeedback.front().supports(fullSpeed));
    auto fixed = parseConfiguration(uac1(false, true), 2);
    control.currentFailure = -EPIPE;
    assert(verifyRate(control, fixed.front(), 48000, true) == RateProof::FixedDescriptor);
    assert(verifyRate(control, first.front(), 48000, true) == RateProof::Unverified);
    control.currentFailure = -ENODEV;
    assert(verifyRate(control, fixed.front(), 48000, false) == RateProof::Unverified);

    auto second = parseConfiguration(uac2(), 3);
    assert(second.size() == 1 && second.front().supports({96000, 2, 32, 4}));
    assert(second.front().controlInterface == 4 && second.front().output.ticks == 1);
    assert(!second.front().supports({192000, 2, 32, 4}));
    control.currentFailure = 0;
    control.current = 44100;
    control.honorSet = false;
    assert(verifyRate(control, second.front(), 96000, true) == RateProof::Unverified);
    control.honorSet = true;
    assert(verifyRate(control, second.front(), 96000, true) == RateProof::ReadBack);
    assert(control.current == 48000);  // The selected clock multiplier is 2:1.
    control.clockValid = false;
    assert(verifyRate(control, second.front(), 96000, false) == RateProof::Unverified);

    auto truncated = uac1(true, true);
    truncated.pop_back();
    assert(parseConfiguration(truncated, 2).empty());
    truncated = uac2();
    truncated[17] = 0;
    assert(parseConfiguration(truncated, 3).empty());
}

void checkPacketClock() {
    PacketClock clock;
    for (int busTicks : {1000, 8000}) {
        clock.reset(44100, busTicks, 1);
        unsigned total = 0;
        for (int i = 0; i < busTicks; ++i) total += clock.nextFrames();
        assert(total == 44100);
    }
    clock.reset(48000, 8000, 1);
    const std::array<std::uint8_t, 4> noClock{};
    assert(!clock.feedback(noClock.data(), noClock.size()));
    const std::array<std::uint8_t, 4> locked{0, 0, 6, 0};
    assert(clock.feedback(locked.data(), locked.size()));
    assert(clock.nextFrames() == 6);
    const std::array<std::uint8_t, 3> fullSpeedUnits{0, 0, 12};
    assert(clock.feedback(fullSpeedUnits.data(), fullSpeedUnits.size()));
    assert(clock.nextFrames() == 6);
}

double resampledAmplitude(double frequency) {
    constexpr int frames = 9600, source = 96000, target = 44100;
    Bytes samples(frames * 4);
    for (int i = 0; i < frames; ++i) {
        const auto sample = static_cast<std::uint16_t>(std::llround(
            16000 * std::sin(6.283185307179586 * frequency * i / source)));
        samples[i * 4] = samples[i * 4 + 2] = static_cast<std::uint8_t>(sample);
        samples[i * 4 + 1] = samples[i * 4 + 3] = static_cast<std::uint8_t>(sample >> 8);
    }
    PcmQueue pcm;
    assert(!pcm.prepare({target, 2, 16, 2}, source, 16, 20, false));
    assert(pcm.prepare({target, 2, 16, 2}, source, 16, 20, true));
    std::size_t used = 0;
    Bytes converted;
    auto take = [&] {
        std::array<std::uint8_t, 257 * 4> result{};
        const auto rendered = pcm.render(0, result.data(), 257);
        assert(rendered.frames != 0);
        converted.insert(converted.end(), result.begin(), result.begin() + rendered.frames * 4);
        pcm.consume(rendered.frames);
    };
    while (used < samples.size()) {
        used += pcm.write(samples.data() + used, samples.size() - used);
        if (pcm.queued()) take();
    }
    while (!pcm.drain()) take();
    while (pcm.queued()) take();
    assert(converted.size() == 4410 * 4);
    assert(pcm.inputBytes() == samples.size());
    double power = 0;
    for (unsigned i = 128; i < 4282; ++i) {
        int sample = converted[4 * i] | (converted[4 * i + 1] << 8);
        if (sample >= 32768) sample -= 65536;
        power += static_cast<double>(sample) * sample;
    }
    return std::sqrt(power / (4282 - 128));
}
}  // namespace

void runUsbAudioTests() {
    checkDescriptorsAndRate();
    checkPacketClock();
    assert(resampledAmplitude(1000) > 11000);
    assert(resampledAmplitude(33000) < 100);
    std::puts("USB Audio descriptors, clock readback, feedback and bounded PCM resampling checks passed");
}
