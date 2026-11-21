// SPDX-License-Identifier: MIT
#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace ame::usb {

struct Format {
    int rate = 0;
    int channels = 0;
    int bits = 0;
    int slot = 0;

    int frameBytes() const { return channels * slot; }
    bool valid() const;
};

int integerBits(int encoding);

struct Rendered {
    std::size_t frames = 0;
    std::size_t signal = 0;
    std::uint32_t peakPpm = 0;
};

// Store exact integer frames. Apply gain when copying into a USB transfer, so
// a volume change takes effect for queued audio that has not been submitted.
class PcmQueue {
public:
    bool prepare(Format output, int inputRate, int inputBits, int bufferMs, bool resampling);
    std::size_t write(const std::uint8_t* source, std::size_t bytes);
    Rendered render(std::size_t offset, std::uint8_t* target, std::size_t frames) const;
    void consume(std::size_t frames);
    bool drain();
    void clear();
    bool setGain(float gain);

    bool prepared() const { return !queue_.empty(); }
    int frameBytes() const { return output_.frameBytes(); }
    bool resampling() const { return prepared() && inputRate_ != output_.rate; }
    std::size_t queued() const { return size_; }
    std::size_t freeInputBytes() const;
    std::uint64_t inputBytes() const { return inputBytes_; }
    std::uint32_t gainPpm() const;

private:
    using Frame = std::array<std::int32_t, 2>;
    static constexpr int kTaps = 128;
    static constexpr int kHalf = kTaps / 2;
    static constexpr int kPhases = 256;
    static constexpr std::int64_t kUnity = std::int64_t{1} << 31;

    void push(Frame frame);
    void filterUntil(std::uint64_t limit);
    std::uint64_t outputsBefore(std::uint64_t input) const;
    void makeFilter();

    Format output_;
    int inputRate_ = 0;
    int inputBits_ = 0;
    std::int64_t gain_ = kUnity;
    std::vector<Frame> queue_;
    std::size_t head_ = 0;
    std::size_t size_ = 0;
    std::uint64_t inputBytes_ = 0;
    std::array<Frame, kTaps> history_{};
    std::vector<double> filter_;
    std::uint64_t seen_ = 0;
    std::uint64_t generated_ = 0;
    bool ending_ = false;
};

}  // namespace ame::usb
