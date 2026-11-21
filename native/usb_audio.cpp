// SPDX-License-Identifier: MIT
#include "usb_audio.h"

#include <algorithm>
#include <array>
#include <bitset>
#include <cerrno>
#include <limits>

namespace ame::usb {
namespace {

constexpr int kAudio = 1;
constexpr int kControl = 1;
constexpr int kStreaming = 2;
constexpr int kInputTerminal = 2;
constexpr int kOutputTerminal = 3;
constexpr int kFeatureUnit = 6;
constexpr int kClockSource = 10;
constexpr int kClockSelector = 11;
constexpr int kClockMultiplier = 12;
constexpr int kGetCurrentUac1 = 0x81;
constexpr int kCurrent = 1;
constexpr int kGetClassInterface = 0xa1;
constexpr int kSetClassInterface = 0x21;
constexpr int kGetClassEndpoint = 0xa2;
constexpr int kSetClassEndpoint = 0x22;

using Bytes = std::uint8_t;

unsigned little(const Bytes* p, int size) {
    unsigned value = 0;
    for (int i = 0; i < size; ++i) value |= static_cast<unsigned>(p[i]) << (8 * i);
    return value;
}

struct ControlInterface {
    int number;
    bool uac2;
    std::vector<int> members;
    std::vector<Entity> entities;
};

struct InterfaceGroup {
    int first;
    int count;
    bool contains(int index) const { return index >= first && index < first + count; }
};

const Entity* entity(const std::vector<Entity>& entities, int id) {
    auto found = std::find_if(entities.begin(), entities.end(), [id](const Entity& item) { return item.id == id; });
    return found == entities.end() ? nullptr : &*found;
}

void parseControl(ControlInterface& ac, const Bytes* p, unsigned length) {
    if (length < 4) return;
    Entity node;
    node.id = p[3];
    node.kind = p[2];
    switch (node.kind) {
        case 1:
            if (!ac.uac2 && length >= 8 && length >= 8u + p[7]) {
                ac.members.assign(p + 8, p + 8 + p[7]);
            }
            return;
        case kInputTerminal:
            if (length < 8 || little(p + 4, 2) != 0x0101) return;
            node.clock = ac.uac2 ? p[7] : 0;
            break;
        case kOutputTerminal:
            if (length < 8 || little(p + 4, 2) == 0x0101) return;
            node.source = p[7];
            break;
        case kFeatureUnit:
            if (length < 7) return;
            node.source = p[4];
            if (ac.uac2) {
                if (length < 10) return;
                node.controls = little(p + 5, 4);
            } else {
                if (p[5] < 1 || length < 7u + p[5]) return;
                node.controls = p[6];
            }
            break;
        case kClockSource:
            if (!ac.uac2 || length < 8) return;
            node.controls = p[5];
            break;
        case kClockSelector:
            if (!ac.uac2 || length < 7 || p[4] == 0 || length < 7u + p[4]) return;
            node.clockInputs.assign(p + 5, p + 5 + p[4]);
            break;
        case kClockMultiplier:
            if (!ac.uac2 || length < 7) return;
            node.source = p[4];
            break;
        default:
            return;
    }
    if (node.id != 0 && !entity(ac.entities, node.id)) ac.entities.push_back(std::move(node));
}

bool parseFormat(AudioStream& stream, const Bytes* p, unsigned length) {
    if (length < 4 || p[3] != 1) return false;
    if (stream.uac2) {
        if (length < 6) return false;
        stream.slot = p[4];
        stream.bits = p[5];
        return true;
    }
    if (length < 8) return false;
    const unsigned count = p[7] == 0 ? 2 : p[7];
    if (length < 8 + 3 * count) return false;
    stream.channels = p[4];
    stream.slot = p[5];
    stream.bits = p[6];
    stream.continuousRates = p[7] == 0;
    for (unsigned i = 0; i < count; ++i) stream.rates.push_back(little(p + 8 + 3 * i, 3));
    return true;
}

int controlIndex(const AudioStream& stream, int id) {
    return (id << 8) | stream.controlInterface;
}

int access(unsigned controls, int selector) {
    return (controls >> (2 * (selector - 1))) & 3;
}

bool readable(unsigned controls, int selector) {
    const int mode = access(controls, selector);
    return mode == 1 || mode == 3;
}

int readNumber(Control& control, int request, int value, int index, int length,
               unsigned& number, int type = kGetClassInterface) {
    std::array<Bytes, 4> data{};
    const int n = control.request(type, request, value, index, data.data(), length);
    if (n == length) number = little(data.data(), length);
    return n;
}

bool setFrequency(Control& control, int type, int index, unsigned frequency, int length) {
    std::array<Bytes, 4> data{};
    for (int i = 0; i < length; ++i) data[i] = static_cast<Bytes>(frequency >> (8 * i));
    return control.request(type, kCurrent, 0x0100, index, data.data(), length) == length;
}

const Entity* resolveClock(Control& control, const AudioStream& stream, unsigned& frequency) {
    const Entity* terminal = entity(stream.entities, stream.terminal);
    int id = terminal ? terminal->clock : 0;
    std::bitset<256> visited;
    while (id != 0 && !visited[id]) {
        visited[id] = true;
        const Entity* node = entity(stream.entities, id);
        if (!node) return nullptr;
        if (node->kind == kClockSource) return node;
        const int index = controlIndex(stream, id);
        if (node->kind == kClockSelector) {
            unsigned pin = 0;
            if (readNumber(control, kCurrent, 0x0100, index, 1, pin) != 1 ||
                pin == 0 || pin > node->clockInputs.size()) return nullptr;
            id = node->clockInputs[pin - 1];
        } else if (node->kind == kClockMultiplier) {
            unsigned num = 0, den = 0;
            if (readNumber(control, kCurrent, 0x0100, index, 2, num) != 2 ||
                readNumber(control, kCurrent, 0x0200, index, 2, den) != 2 || num == 0 || den == 0) return nullptr;
            const auto product = std::uint64_t{frequency} * den;
            if (product % num || product / num > std::numeric_limits<unsigned>::max()) return nullptr;
            frequency = static_cast<unsigned>(product / num);
            id = node->source;
        } else {
            return nullptr;
        }
    }
    return nullptr;
}

bool allowedFrequency(Control& control, int index, unsigned target) {
    std::array<Bytes, 2 + 12 * 64> data{};
    int size = control.request(kGetClassInterface, 2, 0x0100, index, data.data(), data.size());
    if (size < 2) return true;
    const unsigned count = little(data.data(), 2);
    // Some devices omit RANGE or truncate their report. Require exact CUR
    // readback in either case, and use RANGE only when it is complete.
    if (count == 0 || count > 64 || static_cast<unsigned>(size) < 2 + count * 12) return true;
    for (unsigned i = 0; i < count; ++i) {
        const auto* range = data.data() + 2 + i * 12;
        const unsigned min = little(range, 4), max = little(range + 4, 4), step = little(range + 8, 4);
        if (target >= min && target <= max && (step == 0 || (target - min) % step == 0)) return true;
    }
    return false;
}

}  // namespace

std::vector<AudioStream> parseConfiguration(const std::vector<Bytes>& bytes, int speed) {
    if (bytes.size() < 9 || bytes[1] != 2 || little(bytes.data() + 2, 2) != bytes.size() ||
        (speed != 2 && speed != 3 && speed != 5 && speed != 6)) return {};
    const int ticksPerSecond = speed == 2 ? 1000 : 8000;
    std::vector<ControlInterface> controls;
    std::vector<InterfaceGroup> groups;
    std::vector<AudioStream> streams;
    ControlInterface* ac = nullptr;
    AudioStream stream;
    std::vector<Endpoint> endpoints;
    bool streaming = false, pcm = false, format = false;
    int lastEndpoint = -1;
    for (std::size_t position = 0; position <= bytes.size();) {
        const bool end = position == bytes.size();
        const auto* p = bytes.data() + position;
        if (!end && (bytes.size() - position < 2 || p[0] < 2 || p[0] > bytes.size() - position)) return {};
        const unsigned length = end ? 0 : p[0];
        const int type = end ? 4 : p[1];
        if (type == 4) {
            if (streaming && pcm && format && stream.terminal != 0) {
                const auto output = std::find_if(endpoints.begin(), endpoints.end(), [](const Endpoint& endpoint) {
                    return (endpoint.address & 0x80) == 0 && (endpoint.attributes & 0x30) == 0;
                });
                if (output != endpoints.end()) {
                    stream.output = *output;
                    const auto feedback = std::find_if(endpoints.begin(), endpoints.end(), [&](const Endpoint& endpoint) {
                        return (endpoint.address & 0x80) && endpoint.bytes >= 3 && endpoint.bytes <= 4 &&
                            ((endpoint.attributes & 0x30) == 0x10 || output->syncAddress == endpoint.address);
                    });
                    if (feedback != endpoints.end()) stream.feedback = *feedback;
                    streams.push_back(std::move(stream));
                }
            }
            if (end) break;
            if (length < 9) return {};
            ac = nullptr;
            stream = {};
            endpoints.clear();
            lastEndpoint = -1;
            streaming = pcm = format = false;
            const bool audio = p[5] == kAudio && (p[7] == 0 || p[7] == 0x20);
            if (audio && p[6] == kControl && p[3] == 0) {
                controls.push_back({p[2], p[7] == 0x20, {}, {}});
                ac = &controls.back();
            }
            if (audio && p[6] == kStreaming && p[3] != 0) {
                streaming = true;
                stream.interface = p[2];
                stream.alternate = p[3];
                stream.uac2 = p[7] == 0x20;
                stream.ticksPerSecond = ticksPerSecond;
            }
        } else if (type == 11 && length >= 8 && p[4] == kAudio) {
            groups.push_back({p[2], p[3]});
        } else if (type == 0x24 && ac) {
            parseControl(*ac, p, length);
        } else if (type == 0x24 && streaming && length >= 4) {
            if (p[2] == 1) {
                stream.terminal = p[3];
                if (stream.uac2 && length >= 16) {
                    pcm = p[5] == 1 && (little(p + 6, 4) & 1);
                    stream.channels = p[10];
                } else if (!stream.uac2 && length >= 7) {
                    pcm = little(p + 5, 2) == 1;
                }
            } else if (p[2] == 2) {
                format = parseFormat(stream, p, length);
            }
        } else if (type == 5 && streaming) {
            lastEndpoint = -1;
            if (length >= 7 && (p[2] & 0x0f) && (p[3] & 3) == 1 && p[6] >= 1 && p[6] <= 16) {
                const unsigned maxPacket = little(p + 4, 2);
                const int transactions = speed == 3 ? 1 + ((maxPacket >> 11) & 3) : 1;
                if (transactions <= 3) {
                    endpoints.push_back({p[2], static_cast<int>(maxPacket & 2047) * transactions,
                                         1 << (p[6] - 1), p[3], length >= 9 ? p[8] : 0});
                    lastEndpoint = static_cast<int>(endpoints.size()) - 1;
                }
            }
        } else if (type == 0x30 && streaming && speed >= 5 && length >= 6 && lastEndpoint >= 0) {
            endpoints[lastEndpoint].bytes = little(p + 4, 2);
        } else if (type == 0x25 && streaming && !stream.uac2 && length >= 4 && p[2] == 1 &&
                   lastEndpoint >= 0 && (endpoints[lastEndpoint].address & 0x80) == 0) {
            stream.endpointRateControl = (p[3] & 1) != 0;
        }
        position += length;
    }

    for (AudioStream& candidate : streams) {
        const ControlInterface* chosen = nullptr;
        int best = 0, matches = 0;
        for (const ControlInterface& control : controls) {
            const Entity* terminal = entity(control.entities, candidate.terminal);
            if (candidate.uac2 != control.uac2 || !terminal || terminal->kind != kInputTerminal) continue;
            const bool associated = std::find(control.members.begin(), control.members.end(), candidate.interface)
                != control.members.end();
            const bool sameGroup = std::any_of(groups.begin(), groups.end(), [&](const InterfaceGroup& group) {
                return group.contains(control.number) && group.contains(candidate.interface);
            });
            const int rank = associated ? 3 : sameGroup ? 2 : 1;
            if (rank > best) {
                chosen = &control;
                best = rank;
                matches = 1;
            } else if (rank == best) {
                ++matches;
            }
        }
        if (chosen && matches == 1) {
            candidate.controlInterface = chosen->number;
            candidate.entities = chosen->entities;
        }
    }
    return streams;
}

bool AudioStream::supports(const Format& f) const {
    if (!f.valid() || channels != f.channels || bits != f.bits || slot != f.slot ||
        controlInterface < 0 || output.ticks <= 0 || output.bytes <= 0 ||
        output.ticks * 1000 > ticksPerSecond * 16) return false;
    const auto framesPerPacket = (std::int64_t{f.rate} * output.ticks + ticksPerSecond - 1) / ticksPerSecond;
    if (framesPerPacket * f.frameBytes() > output.bytes) return false;
    // An asynchronous OUT endpoint needs a feedback source to track the DAC's clock.
    if ((output.attributes & 0x0c) == 0x04 && feedback.address == 0) return false;
    if (uac2) return true;
    if (continuousRates) return rates.size() == 2 && f.rate >= rates[0] && f.rate <= rates[1];
    return std::find(rates.begin(), rates.end(), f.rate) != rates.end();
}

RateProof verifyRate(Control& control, const AudioStream& stream, int rate, bool maySet) {
    const auto want = static_cast<unsigned>(rate);
    unsigned actual = 0;
    if (!stream.uac2) {
        const int endpoint = stream.output.address;
        const int value = readNumber(control, kGetCurrentUac1, 0x0100, endpoint, 3, actual, kGetClassEndpoint);
        if (value == 3 && actual == want) return RateProof::ReadBack;
        if (!stream.endpointRateControl) {
            if (value == -EPIPE && !stream.continuousRates && stream.rates.size() == 1 && stream.rates.front() == rate) {
                return RateProof::FixedDescriptor;
            }
        } else if (maySet && setFrequency(control, kSetClassEndpoint, endpoint, want, 3) &&
                   readNumber(control, kGetCurrentUac1, 0x0100, endpoint, 3, actual, kGetClassEndpoint) == 3 &&
                   actual == want) {
            return RateProof::ReadBack;
        }
        return RateProof::Unverified;
    }

    unsigned frequency = want;
    const Entity* clock = resolveClock(control, stream, frequency);
    if (!clock || !readable(clock->controls, 1)) return RateProof::Unverified;
    const int index = controlIndex(stream, clock->id);
    if (readNumber(control, kCurrent, 0x0100, index, 4, actual) != 4 || actual != frequency) {
        if (!maySet || access(clock->controls, 1) != 3 || !allowedFrequency(control, index, frequency) ||
            !setFrequency(control, kSetClassInterface, index, frequency, 4) ||
            readNumber(control, kCurrent, 0x0100, index, 4, actual) != 4 || actual != frequency) {
            return RateProof::Unverified;
        }
    }
    unsigned valid = 0;
    if (readable(clock->controls, 2) &&
        (readNumber(control, kCurrent, 0x0200, index, 1, valid) != 1 || valid != 1)) {
        return RateProof::Unverified;
    }
    return RateProof::ReadBack;
}

std::string readHardwareState(Control& control, const AudioStream& stream) {
    const Entity* feature = nullptr;
    for (const Entity& terminal : stream.entities) {
        if (terminal.kind != kOutputTerminal) continue;
        const Entity* source = entity(stream.entities, terminal.source);
        if (source && source->kind == kFeatureUnit && source->source == stream.terminal) {
            if (feature && feature != source) return "hardware_state=ambiguous";
            feature = source;
        }
    }
    if (!feature || feature->controls == 0) return "hardware_state=unavailable";
    const int current = stream.uac2 ? kCurrent : kGetCurrentUac1;
    const int index = controlIndex(stream, feature->id);
    std::string result;
    unsigned value = 0;
    if ((stream.uac2 ? readable(feature->controls, 1) : (feature->controls & 1) != 0) &&
        readNumber(control, current, 0x0100, index, 1, value) == 1 && value <= 1) {
        result = " hardware_mute=" + std::to_string(value);
    }
    if ((stream.uac2 ? readable(feature->controls, 2) : (feature->controls & 2) != 0) &&
        readNumber(control, current, 0x0200, index, 2, value) == 2) {
        const int db256 = value >= 32768 ? static_cast<int>(value) - 65536 : static_cast<int>(value);
        result += " hardware_volume_db256=" + std::to_string(db256);
    }
    return result.empty() ? "hardware_state=unavailable" : "hardware_state=read" + result;
}

void PacketClock::reset(int rate, int ticks, int interval) {
    nominalRate_ = rate;
    ticksPerSecond_ = ticks;
    interval_ = interval;
    rateQ16_ = static_cast<std::uint64_t>(rate) << 16;
    remainder_ = 0;
}

bool PacketClock::feedback(const Bytes* bytes, unsigned length) {
    if ((length != 3 && length != 4) || nominalRate_ == 0) return false;
    const unsigned raw = little(bytes, length);
    // Q10.14 samples/frame at full speed and Q16.16 samples/microframe
    // at high speed. Some high-speed DACs report the full-speed units.
    const auto perTickQ16 = std::uint64_t{raw} << (length == 3 ? 2 : 0);
    const auto nominal = static_cast<std::uint64_t>(nominalRate_) << 16;
    for (int units : {ticksPerSecond_, 1000}) {
        const auto rate = perTickQ16 * units;
        if (rate * 100 >= nominal * 95 && rate * 100 <= nominal * 105) {
            rateQ16_ = (7 * rateQ16_ + rate + 4) / 8;
            return true;
        }
    }
    return false;
}

unsigned PacketClock::nextFrames() {
    const auto denominator = static_cast<std::uint64_t>(ticksPerSecond_) << 16;
    remainder_ += rateQ16_ * interval_;
    const auto frames = remainder_ / denominator;
    remainder_ %= denominator;
    return static_cast<unsigned>(frames);
}

}  // namespace ame::usb
