// SPDX-License-Identifier: MIT
#include "pcm_queue.h"

#include <algorithm>
#include <cmath>

namespace ame::usb {
namespace {

bool validBits(int bits) {
    return bits == 16 || bits == 24 || bits == 32;
}

bool validRate(int rate) {
    return rate >= 8000 && rate <= 384000;
}

std::int64_t amplitude(int bits) {
    return std::int64_t{1} << (bits - 1);
}

std::int32_t decode(const std::uint8_t* bytes, int bits, int outputBits) {
    std::int64_t sample = 0;
    for (int i = 0; i < bits / 8; ++i) {
        sample |= std::int64_t{bytes[i]} << (8 * i);
    }
    if (sample >= amplitude(bits)) sample -= 2 * amplitude(bits);
    return static_cast<std::int32_t>(sample * (std::int64_t{1} << (outputBits - bits)));
}

void encode(std::uint8_t* bytes, std::int64_t sample, const Format& format) {
    const auto word = static_cast<std::uint32_t>(sample) << (8 * format.slot - format.bits);
    for (int i = 0; i < format.slot; ++i) {
        bytes[i] = static_cast<std::uint8_t>(word >> (8 * i));
    }
}

}  // namespace

bool Format::valid() const {
    return validRate(rate) && channels == 2 && validBits(bits) && slot >= bits / 8 && slot <= 4;
}

int integerBits(int encoding) {
    switch (encoding) {
        case 2: return 16;
        case 21: case 0x20000000: return 24;
        case 22: case 0x30000000: return 32;
        default: return 0;
    }
}

bool PcmQueue::prepare(Format output, int inputRate, int inputBits, int bufferMs, bool resampling) {
    if (!output.valid() || !validRate(inputRate) || !validBits(inputBits) ||
        inputBits > output.bits || bufferMs < 20 || bufferMs > 1000 ||
        (inputRate != output.rate && !resampling)) {
        return false;
    }
    output_ = output;
    inputRate_ = inputRate;
    inputBits_ = inputBits;
    queue_.resize((static_cast<std::size_t>(output.rate) * bufferMs + 999) / 1000);
    clear();
    if (this->resampling()) makeFilter();
    else filter_.clear();
    return true;
}

void PcmQueue::makeFilter() {
    // Blackman-windowed low-pass sinc, evaluated at fractional source positions.
    constexpr double pi = 3.14159265358979323846;
    const double cutoff = 0.475 * std::min(1.0, static_cast<double>(output_.rate) / inputRate_);
    filter_.resize(kPhases * kTaps);
    for (int phase = 0; phase < kPhases; ++phase) {
        double sum = 0.0;
        double* row = filter_.data() + phase * kTaps;
        for (int tap = 0; tap < kTaps; ++tap) {
            const double x = tap - (kHalf - 1) - static_cast<double>(phase) / kPhases;
            const double angle = 2.0 * pi * x / kTaps;
            const double window = 0.42 + 0.5 * std::cos(angle) + 0.08 * std::cos(2.0 * angle);
            row[tap] = window * (x == 0.0 ? 2.0 * cutoff : std::sin(2.0 * pi * cutoff * x) / (pi * x));
            sum += row[tap];
        }
        for (int tap = 0; tap < kTaps; ++tap) row[tap] /= sum;
    }
}

std::uint64_t PcmQueue::outputsBefore(std::uint64_t input) const {
    return (input * output_.rate + inputRate_ - 1) / inputRate_;
}

void PcmQueue::push(Frame frame) {
    queue_[(head_ + size_) % queue_.size()] = frame;
    ++size_;
}

void PcmQueue::filterUntil(std::uint64_t limit) {
    const auto full = amplitude(output_.bits);
    while (generated_ < limit && size_ < queue_.size()) {
        const std::uint64_t position = generated_ * inputRate_;
        const auto center = static_cast<std::int64_t>(position / output_.rate);
        const auto fraction = static_cast<std::size_t>((position % output_.rate) * kPhases / output_.rate);
        const double* row = filter_.data() + fraction * kTaps;
        double output[2] = {};
        for (int tap = 0; tap < kTaps; ++tap) {
            const auto input = center - (kHalf - 1) + tap;
            // Zero extension at the two ends of a stream.
            if (input < 0 || static_cast<std::uint64_t>(input) >= seen_) continue;
            const Frame& frame = history_[static_cast<std::uint64_t>(input) % kTaps];
            output[0] += row[tap] * frame[0];
            output[1] += row[tap] * frame[1];
        }
        push({
            static_cast<std::int32_t>(std::clamp<std::int64_t>(std::llround(output[0]), -full, full - 1)),
            static_cast<std::int32_t>(std::clamp<std::int64_t>(std::llround(output[1]), -full, full - 1)),
        });
        ++generated_;
    }
}

std::size_t PcmQueue::write(const std::uint8_t* source, std::size_t bytes) {
    if (!prepared() || ending_ || !source) return 0;
    const int sampleBytes = inputBits_ / 8;
    const auto frameBytes = static_cast<std::size_t>(2 * sampleBytes);
    std::size_t used = 0;
    while (bytes - used >= frameBytes && size_ < queue_.size()) {
        const auto limit = seen_ + 1 > kHalf ? outputsBefore(seen_ + 1 - kHalf) : 0;
        if (resampling() && limit - generated_ > queue_.size() - size_) break;
        const Frame frame = {
            decode(source + used, inputBits_, output_.bits),
            decode(source + used + sampleBytes, inputBits_, output_.bits),
        };
        if (resampling()) {
            history_[seen_ % kTaps] = frame;
            ++seen_;
            filterUntil(limit);
        } else {
            push(frame);
        }
        used += frameBytes;
    }
    inputBytes_ += used;
    return used;
}

Rendered PcmQueue::render(std::size_t offset, std::uint8_t* target, std::size_t frames) const {
    Rendered result;
    if (!target || offset >= size_) return result;
    result.frames = std::min(frames, size_ - offset);
    std::uint64_t peak = 0;
    for (std::size_t i = 0; i < result.frames; ++i) {
        const Frame& frame = queue_[(head_ + offset + i) % queue_.size()];
        bool signal = false;
        for (int c = 0; c < 2; ++c) {
            const std::int64_t product = frame[c] * gain_;
            const auto mag = product < 0 ? -product : product;
            const auto scaled = (mag + kUnity / 2) / kUnity;
            const auto sample = product < 0 ? -scaled : scaled;
            encode(target + i * output_.frameBytes() + c * output_.slot, sample, output_);
            signal |= scaled != 0;
            peak = std::max(peak, static_cast<std::uint64_t>(scaled));
        }
        result.signal += signal;
    }
    result.peakPpm = static_cast<std::uint32_t>(peak * 1000000 / amplitude(output_.bits));
    return result;
}

void PcmQueue::consume(std::size_t frames) {
    if (!prepared()) return;
    frames = std::min(frames, size_);
    head_ = (head_ + frames) % queue_.size();
    size_ -= frames;
}

bool PcmQueue::drain() {
    if (!prepared()) return false;
    if (!resampling()) return true;
    ending_ = true;
    const auto limit = outputsBefore(seen_);
    filterUntil(limit);
    return generated_ == limit;
}

void PcmQueue::clear() {
    head_ = size_ = 0;
    inputBytes_ = seen_ = generated_ = 0;
    ending_ = false;
}

bool PcmQueue::setGain(float gain) {
    if (!std::isfinite(gain) || gain < 0.0f || gain > 1.0f) return false;
    gain_ = std::llround(static_cast<double>(gain) * kUnity);
    return true;
}

std::uint32_t PcmQueue::gainPpm() const {
    return static_cast<std::uint32_t>(gain_ * 1000000 / kUnity);
}

std::size_t PcmQueue::freeInputBytes() const {
    if (!prepared() || ending_) return 0;
    return (queue_.size() - size_) * inputRate_ / output_.rate * (2 * inputBits_ / 8);
}

}  // namespace ame::usb
