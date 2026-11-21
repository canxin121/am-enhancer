// SPDX-License-Identifier: MIT
#pragma once

#include "usb_device.h"

#include <array>
#include <chrono>
#include <condition_variable>
#include <memory>
#include <mutex>
#include <thread>

namespace ame::usb {

// Serializes playback and transfer completion for a single broker lease.
class UsbPlayback {
public:
    explicit UsbPlayback(Format format);
    ~UsbPlayback();
    UsbPlayback(const UsbPlayback&) = delete;
    UsbPlayback& operator=(const UsbPlayback&) = delete;

    bool open(int fd, std::string& error);
    void close();
    bool healthy();
    bool exact(int rate, int channels, int bits);
    Format format() const { return format_; }
    bool allowResampling(bool enabled);
    bool setBuffer(int ms);
    bool setWindow(int ms);
    bool prepare(int rate, int bits);
    bool bitPerfect(bool requested);
    bool setGain(float gain);
    int write(const std::uint8_t* data, int bytes, float gain);
    bool play();
    bool pause(bool flush);
    bool drain();
    void detach();
    std::array<std::int64_t, 11> stats();
    std::int64_t freeBytes();
    std::string report();
    const std::string& hardwareState() const { return device_.hardwareState(); }

private:
    struct Transfer;
    using Time = std::chrono::steady_clock::time_point;

    bool available() const;
    void notify();
    void run();
    void reap();
    void retire();
    void fail(const char* error);
    void cancel(Transfer& transfer);
    void cancelFeedback();
    bool submit(Transfer& transfer);
    bool prepareTransfers();
    bool fillOutput(Transfer& transfer, bool preroll);
    void refill(bool preroll = false);

    const Format format_;
    UsbDevice device_;
    PcmQueue pcm_;
    PacketClock clock_;
    std::mutex mutex_;
    std::condition_variable changed_;
    std::thread worker_;
    int event_ = -1;
    int bufferMs_ = 200;
    int windowMs_ = 16;
    int inputRate_ = 0;
    int inputFrameBytes_ = 0;
    bool manual_ = false;
    bool playing_ = false;
    bool closing_ = false;
    bool failed_ = false;
    const char* error_ = nullptr;
    int kernelTransfers_ = 0;
    Time lastOutput_{};
    Time lastFeedback_{};
    Time cancellation_{};
    std::vector<std::unique_ptr<Transfer>> output_;
    std::vector<std::unique_ptr<Transfer>> feedback_;
    std::vector<Transfer*> submitted_;
    std::size_t scheduled_ = 0;
    std::uint64_t completed_ = 0;
    std::uint64_t signal_ = 0;
    std::uint64_t silence_ = 0;
    std::uint64_t underrun_ = 0;
    std::uint32_t peak_ = 0;
};

}  // namespace ame::usb
