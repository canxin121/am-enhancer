// SPDX-License-Identifier: MIT
#include "usb_playback.h"

#include <algorithm>
#include <cerrno>
#include <cstdlib>
#include <cstring>
#include <linux/usbdevice_fs.h>
#include <new>
#include <poll.h>
#include <sys/eventfd.h>
#include <sys/ioctl.h>
#include <unistd.h>

namespace ame::usb {
namespace {
using std::chrono::steady_clock;
using namespace std::chrono_literals;

int packetCount(const Endpoint& endpoint, int ticksPerSecond) {
    return std::max(1, ticksPerSecond * 4 / (1000 * endpoint.ticks));
}
}  // namespace

struct UsbPlayback::Transfer {
    struct Packet {
        Rendered audio;
        unsigned padded = 0;
    };

    const Endpoint endpoint;
    const bool feedback;
    std::vector<Packet> packets;
    std::vector<std::uint8_t> bytes;
    std::unique_ptr<usbdevfs_urb, decltype(&std::free)> urb;
    bool inKernel = false;
    bool occupied = false;
    bool cancelled = false;

    Transfer(Endpoint ep, bool input, int count)
        : endpoint(ep), feedback(input), packets(count), bytes(ep.bytes * count),
          urb(static_cast<usbdevfs_urb*>(std::calloc(1, sizeof(usbdevfs_urb) +
                        count * sizeof(usbdevfs_iso_packet_desc))), &std::free) {
        if (!urb) throw std::bad_alloc();
        urb->type = USBDEVFS_URB_TYPE_ISO;
        urb->endpoint = ep.address;
        urb->flags = USBDEVFS_URB_ISO_ASAP;
        urb->buffer = bytes.data();
    }
};

UsbPlayback::UsbPlayback(Format format) : format_(format) {}

UsbPlayback::~UsbPlayback() {
    close();
    if (event_ >= 0) ::close(event_);
}

bool UsbPlayback::open(int fd, std::string& error) {
    if (!device_.open(fd, format_, error)) return false;
    event_ = eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK);
    if (event_ < 0) {
        error = "USB wake event creation failed";
        return false;
    }
    worker_ = std::thread(&UsbPlayback::run, this);
    return true;
}

bool UsbPlayback::available() const {
    return !failed_ && !closing_;
}

void UsbPlayback::notify() {
    if (event_ >= 0) {
        const std::uint64_t signal = 1;
        ::write(event_, &signal, sizeof(signal));
    }
}

bool UsbPlayback::healthy() {
    std::lock_guard lock(mutex_);
    return available();
}

bool UsbPlayback::exact(int rate, int channels, int bits) {
    std::lock_guard lock(mutex_);
    return available() && device_.rateProof() != RateProof::Unverified &&
        rate == format_.rate && channels == format_.channels && bits > 0 && bits <= format_.bits;
}

bool UsbPlayback::allowResampling(bool enabled) {
    std::lock_guard lock(mutex_);
    if (!available() || playing_ || kernelTransfers_ != 0) return false;
    manual_ = enabled;
    return true;
}

bool UsbPlayback::setBuffer(int ms) {
    std::lock_guard lock(mutex_);
    if (!available() || playing_ || pcm_.queued() != 0 || ms < 20 || ms > 1000) return false;
    bufferMs_ = ms;
    return true;
}

bool UsbPlayback::setWindow(int ms) {
    std::lock_guard lock(mutex_);
    if (!available() || playing_ || kernelTransfers_ != 0 || ms < 4 || ms > 32) return false;
    windowMs_ = ms;
    output_.clear();
    feedback_.clear();
    return true;
}

bool UsbPlayback::prepare(int rate, int bits) {
    std::lock_guard lock(mutex_);
    if (!available() || playing_ || kernelTransfers_ != 0 || pcm_.queued() != 0) return false;
    PcmQueue next;
    if (!next.prepare(format_, rate, bits, bufferMs_, manual_) || !prepareTransfers()) return false;
    pcm_ = std::move(next);
    inputRate_ = rate;
    inputFrameBytes_ = format_.channels * bits / 8;
    completed_ = signal_ = silence_ = underrun_ = peak_ = 0;
    return true;
}

bool UsbPlayback::bitPerfect(bool requested) {
    std::lock_guard lock(mutex_);
    return available() && !playing_ && pcm_.prepared() && requested == !pcm_.resampling();
}

bool UsbPlayback::setGain(float gain) {
    std::lock_guard lock(mutex_);
    return available() && pcm_.setGain(gain);
}

int UsbPlayback::write(const std::uint8_t* data, int bytes, float gain) {
    std::lock_guard lock(mutex_);
    if (!available() || !pcm_.prepared() || !pcm_.setGain(gain)) return -1;
    // Release the lock frequently during conversion, so the kernel queue can
    // be serviced even when the renderer offers a large buffer.
    if (pcm_.resampling()) bytes = std::min(bytes, (inputRate_ / 100) * inputFrameBytes_);
    const auto accepted = static_cast<int>(pcm_.write(data, bytes));
    if (accepted && playing_) notify();
    return accepted;
}

bool UsbPlayback::prepareTransfers() {
    if (!output_.empty()) return true;
    const AudioStream& stream = device_.stream();
    const int packets = packetCount(stream.output, stream.ticksPerSecond);
    const int span = packets * stream.output.ticks;
    const int ticks = windowMs_ * stream.ticksPerSecond / 1000;
    const int count = std::clamp(ticks / span, 1, 16);
    submitted_.reserve(count);
    std::vector<std::unique_ptr<Transfer>> outputs, feedback;
    for (int i = 0; i < count; ++i) {
        outputs.push_back(std::make_unique<Transfer>(stream.output, false, packets));
    }
    if (stream.feedback.address != 0) {
        const int inputPackets = packetCount(stream.feedback, stream.ticksPerSecond);
        for (int i = 0; i < 2; ++i) {
            feedback.push_back(std::make_unique<Transfer>(stream.feedback, true, inputPackets));
        }
    }
    output_ = std::move(outputs);
    feedback_ = std::move(feedback);
    return true;
}

bool UsbPlayback::play() {
    std::lock_guard lock(mutex_);
    if (!available() || !pcm_.prepared() || pcm_.inputBytes() == 0 || output_.empty()) return false;
    if (playing_) return true;
    if (!submitted_.empty() || kernelTransfers_ != 0) return false;
    const AudioStream& stream = device_.stream();
    clock_.reset(format_.rate, stream.ticksPerSecond, stream.output.ticks);
    lastOutput_ = lastFeedback_ = steady_clock::now();
    playing_ = true;
    refill(true);
    notify();
    return available() && !submitted_.empty();
}

bool UsbPlayback::pause(bool flush) {
    std::unique_lock lock(mutex_);
    if (closing_) return false;
    playing_ = false;
    notify();
    // Stop submitting immediately. Allow already scheduled packets to retire
    // in order so resuming uses only frames that have not reached the DAC.
    if (!changed_.wait_for(lock, 350ms, [&] { return kernelTransfers_ == 0 && submitted_.empty(); })) {
        fail("USB pause could not retire its transfer window");
        notify();
        return false;
    }
    if (flush && available()) {
        pcm_.clear();
        completed_ = signal_ = silence_ = underrun_ = peak_ = 0;
    }
    return available();
}

bool UsbPlayback::drain() {
    std::lock_guard lock(mutex_);
    if (!available()) return false;
    const bool queued = pcm_.drain();
    if (playing_) notify();
    return queued;
}

void UsbPlayback::detach() {
    std::lock_guard lock(mutex_);
    fail("USB device detached");
    notify();
}

void UsbPlayback::close() {
    {
        std::lock_guard lock(mutex_);
        closing_ = true;
        playing_ = false;
        notify();
    }
    if (worker_.joinable()) worker_.join();
    std::lock_guard lock(mutex_);
    device_.close();
}

void UsbPlayback::fail(const char* error) {
    if (!failed_) error_ = error;
    failed_ = true;
    playing_ = false;
}

bool UsbPlayback::submit(Transfer& transfer) {
    transfer.urb->status = 0;
    transfer.urb->actual_length = 0;
    transfer.urb->error_count = 0;
    if (ioctl(device_.fd(), USBDEVFS_SUBMITURB, transfer.urb.get()) < 0) {
        fail("USB isochronous submission failed");
        return false;
    }
    transfer.inKernel = transfer.occupied = true;
    transfer.cancelled = false;
    ++kernelTransfers_;
    return true;
}

bool UsbPlayback::fillOutput(Transfer& transfer, bool preroll) {
    unsigned size = 0;
    int packet = 0;
    std::size_t newFrames = 0;
    auto* urb = transfer.urb.get();
    for (auto& info : transfer.packets) {
        if (scheduled_ + newFrames == pcm_.queued() && !(preroll && packet == 0)) break;
        const auto count = clock_.nextFrames();
        const unsigned length = count * format_.frameBytes();
        if (length > static_cast<unsigned>(transfer.endpoint.bytes)) {
            fail("USB feedback exceeds endpoint packet capacity");
            return false;
        }
        auto* target = transfer.bytes.data() + size;
        info.audio = pcm_.render(scheduled_ + newFrames, target, count);
        info.padded = count - info.audio.frames;
        std::memset(target + info.audio.frames * format_.frameBytes(), 0, info.padded * format_.frameBytes());
        urb->iso_frame_desc[packet++] = {length, 0, 0};
        size += length;
        newFrames += info.audio.frames;
    }
    if (packet == 0) return false;
    urb->number_of_packets = packet;
    urb->buffer_length = size;
    if (!submit(transfer)) return false;
    if (submitted_.empty()) lastOutput_ = steady_clock::now();
    submitted_.push_back(&transfer);
    scheduled_ += newFrames;
    return true;
}

void UsbPlayback::refill(bool preroll) {
    if (pcm_.queued() == scheduled_ && submitted_.empty() && !preroll) {
        cancelFeedback();
        return;
    }
    if (submitted_.empty() && std::none_of(feedback_.begin(), feedback_.end(),
        [](const auto& item) { return item->inKernel && !item->cancelled; })) {
        lastFeedback_ = steady_clock::now();
    }
    for (auto& transfer : feedback_) {
        if (transfer->occupied) continue;
        auto& urb = *transfer->urb;
        urb.number_of_packets = transfer->packets.size();
        urb.buffer_length = transfer->bytes.size();
        for (int i = 0; i < urb.number_of_packets; ++i) {
            urb.iso_frame_desc[i] = {static_cast<unsigned>(transfer->endpoint.bytes), 0, 0};
        }
        if (!submit(*transfer)) return;
    }
    for (auto& transfer : output_) {
        if (transfer->occupied) continue;
        if (!fillOutput(*transfer, preroll && submitted_.empty())) break;
    }
}

void UsbPlayback::cancel(Transfer& transfer) {
    if (transfer.inKernel && !transfer.cancelled) {
        // A completed URB can already be on the reap list when DISCARD runs.
        ioctl(device_.fd(), USBDEVFS_DISCARDURB, transfer.urb.get());
        transfer.cancelled = true;
    }
}

void UsbPlayback::cancelFeedback() {
    for (auto& transfer : feedback_) cancel(*transfer);
}

void UsbPlayback::reap() {
    while (kernelTransfers_ != 0) {
        usbdevfs_urb* urb = nullptr;
        if (ioctl(device_.fd(), USBDEVFS_REAPURBNDELAY, &urb) < 0) {
            if (errno == EINTR) continue;
            if (errno == EAGAIN) break;
            if (errno == ENODEV) {
                // With REAP_AFTER_DISCONNECT, ENODEV means the kernel's
                // completion list has been exhausted.
                for (auto& transfer : output_) transfer->inKernel = false;
                for (auto& transfer : feedback_) transfer->inKernel = false;
                kernelTransfers_ = 0;
                fail("USB device disconnected");
            } else {
                fail("USB isochronous completion failed");
            }
            break;
        }
        Transfer* transfer = nullptr;
        for (auto& item : output_) if (item->urb.get() == urb) transfer = item.get();
        for (auto& item : feedback_) if (item->urb.get() == urb) transfer = item.get();
        if (!transfer || !transfer->inKernel) {
            fail("unexpected USB transfer completion");
            break;
        }
        transfer->inKernel = false;
        --kernelTransfers_;
        if (transfer->feedback) {
            transfer->occupied = false;
            if (playing_ && !transfer->cancelled && urb->status == 0) {
                unsigned offset = 0;
                for (int i = 0; i < urb->number_of_packets; ++i) {
                    const auto& packet = urb->iso_frame_desc[i];
                    if (packet.status == 0 && packet.actual_length <= packet.length &&
                        clock_.feedback(transfer->bytes.data() + offset, packet.actual_length)) {
                        lastFeedback_ = steady_clock::now();
                    }
                    offset += packet.length;
                }
            }
        }
    }
    retire();
}

void UsbPlayback::retire() {
    while (!submitted_.empty() && !submitted_.front()->inKernel) {
        auto& transfer = *submitted_.front();
        bool ok = available() && transfer.urb->status == 0;
        for (int i = 0; i < transfer.urb->number_of_packets; ++i) {
            const auto& packet = transfer.urb->iso_frame_desc[i];
            const auto& info = transfer.packets[i];
            scheduled_ -= info.audio.frames;
            if (ok && packet.status == 0 && packet.actual_length == packet.length) {
                pcm_.consume(info.audio.frames);
                completed_ += info.audio.frames;
                signal_ += info.audio.signal;
                silence_ += info.audio.frames - info.audio.signal + info.padded;
                underrun_ += info.padded * format_.frameBytes();
                peak_ = info.audio.peakPpm;
            } else {
                ok = false;
            }
        }
        if (!ok && available()) fail("USB output packet was not completed");
        lastOutput_ = steady_clock::now();
        transfer.occupied = false;
        submitted_.erase(submitted_.begin());
    }
}

void UsbPlayback::run() {
    pollfd fds[] = {{device_.fd(), POLLOUT, 0}, {event_, POLLIN, 0}};
    for (;;) {
        int timeout;
        {
            std::lock_guard lock(mutex_);
            reap();
            const auto now = steady_clock::now();
            if (!submitted_.empty() && now - lastOutput_ > 250ms) fail("USB output transfer stalled");
            if (playing_ && !submitted_.empty() && !feedback_.empty() && now - lastFeedback_ > 500ms) {
                fail("USB clock feedback stalled");
            }
            if (!available()) {
                for (auto& transfer : output_) cancel(*transfer);
                cancelFeedback();
                if (cancellation_ == Time{}) cancellation_ = now;
                // The broker releases the original descriptor on close. Normal
                // usbfs cancellation reaps every transfer before this bound.
                if (kernelTransfers_ == 0 || now - cancellation_ > 500ms) {
                    changed_.notify_all();
                    break;
                }
            } else if (playing_) {
                refill();
            } else {
                cancelFeedback();
            }
            changed_.notify_all();
            timeout = kernelTransfers_ != 0 ? 25 : -1;
        }
        const int result = poll(fds, 2, timeout);
        if (result < 0 && errno == EINTR) continue;
        if (result < 0 || (fds[0].revents & (POLLHUP | POLLERR | POLLNVAL))) {
            std::lock_guard lock(mutex_);
            fail("USB descriptor is no longer available");
        }
        if (fds[1].revents & POLLIN) {
            std::uint64_t signal;
            ::read(event_, &signal, sizeof(signal));
        }
    }
}

std::array<std::int64_t, 11> UsbPlayback::stats() {
    std::lock_guard lock(mutex_);
    return {playing_ && !submitted_.empty(), playing_, 0, static_cast<std::int64_t>(completed_),
            static_cast<std::int64_t>(pcm_.queued()), static_cast<std::int64_t>(pcm_.inputBytes()),
            static_cast<std::int64_t>(signal_), static_cast<std::int64_t>(silence_),
            static_cast<std::int64_t>(underrun_), peak_, pcm_.gainPpm()};
}

std::int64_t UsbPlayback::freeBytes() {
    std::lock_guard lock(mutex_);
    return available() ? pcm_.freeInputBytes() : 0;
}

std::string UsbPlayback::report() {
    std::lock_guard lock(mutex_);
    const AudioStream& stream = device_.stream();
    std::string value = "USB Audio " + std::string(stream.uac2 ? "2.0" : "1.0") +
        " interface=" + std::to_string(stream.interface) + " alternate=" + std::to_string(stream.alternate) +
        " rate=" + std::to_string(format_.rate) + " rate_proof=" +
        (device_.rateProof() == RateProof::FixedDescriptor ? "fixed_descriptor" : "readback");
    if (error_) value += std::string(" error=") + error_;
    return value;
}

}  // namespace ame::usb
