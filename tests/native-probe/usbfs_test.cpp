// SPDX-License-Identifier: MIT
#include "usb_playback.h"

#include <algorithm>
#include <cassert>
#include <cerrno>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <deque>
#include <fcntl.h>
#include <linux/usbdevice_fs.h>
#include <poll.h>
#include <sys/eventfd.h>
#include <sys/ioctl.h>
#include <unistd.h>

namespace {
using ame::usb::UsbPlayback;
using namespace std::chrono_literals;

std::mutex kernel;
int dev = -1;
int signalFd = -1;
unsigned claims = 0;
unsigned alt = 0;
unsigned reaped = 0;
std::deque<usbdevfs_urb*> pending, ready;

std::vector<std::uint8_t> config = {
    9, 2, 75, 0, 2, 1, 0, 0x80, 50,
    9, 4, 0, 0, 0, 1, 1, 0, 0,
    9, 0x24, 1, 0, 1, 21, 0, 1, 1,
    12, 0x24, 2, 1, 1, 1, 0, 2, 3, 0, 0, 0,
    9, 4, 1, 1, 1, 1, 2, 0, 0,
    7, 0x24, 1, 1, 1, 1, 0,
    11, 0x24, 2, 1, 2, 2, 16, 1, 0x80, 0xbb, 0,
    9, 5, 1, 0x0d, 0, 1, 1, 0, 0,
};

void signalKernel() {
    std::uint64_t one = 1;
    assert(write(signalFd, &one, sizeof(one)) == sizeof(one));
}

// Invoked under the fixture mutex. A cancellation still has to be reaped.
void complete(std::size_t index, int status, bool shortPacket = false) {
    auto* urb = pending[index];
    pending.erase(pending.begin() + index);
    urb->status = status;
    for (int i = 0; i < urb->number_of_packets; ++i) {
        auto& packet = urb->iso_frame_desc[i];
        packet.actual_length = status == 0 ? packet.length : 0;
        if (shortPacket && i == 1) packet.actual_length -= 4;
        packet.status = status;
        if (status == 0 && (urb->endpoint & 0x80)) {
            assert(packet.length == 3);
            auto* feedback = static_cast<std::uint8_t*>(urb->buffer) + i * 3;
            feedback[0] = feedback[1] = 0;
            feedback[2] = 12;  // 48 samples per frame in Q10.14.
        }
    }
    ready.push_back(urb);
    signalKernel();
}

template<class Predicate>
void waitFor(Predicate predicate) {
    const auto deadline = std::chrono::steady_clock::now() + 200ms;
    while (!predicate() && std::chrono::steady_clock::now() < deadline) std::this_thread::sleep_for(1ms);
    assert(predicate());
}

int control(usbdevfs_ctrltransfer& request) {
    auto* target = static_cast<std::uint8_t*>(request.data);
    if (request.bRequestType == 0x80 && request.bRequest == 6 && request.wValue == 0x100) {
        std::memset(target, 0, 18);
        target[0] = 18;
        target[1] = 1;
        target[17] = 1;
        return 18;
    }
    if (request.bRequestType == 0x80 && request.bRequest == 8) {
        *target = 1;
        return 1;
    }
    if (request.bRequestType == 0x80 && request.bRequest == 6 && request.wValue == 0x200) {
        assert(request.wLength <= config.size());
        std::memcpy(target, config.data(), request.wLength);
        return request.wLength;
    }
    if (request.bRequestType == 0xa2 && request.bRequest == 0x81 && request.wLength == 3) {
        target[0] = 0x80;
        target[1] = 0xbb;
        target[2] = 0;
        return 3;
    }
    errno = EPIPE;
    return -1;
}
}  // namespace

extern "C" int __wrap_ioctl(int fd, int code, ...) {
    std::lock_guard lock(kernel);
    unsigned command = code;
    if (command == USBDEVFS_GET_SPEED) {
        dev = fd;
        return 2;
    }
    assert(fd == dev);
    va_list arguments;
    va_start(arguments, code);
    void* data = va_arg(arguments, void*);
    va_end(arguments);
    switch (command) {
        case USBDEVFS_GET_CAPABILITIES:
            *static_cast<unsigned*>(data) = USBDEVFS_CAP_REAP_AFTER_DISCONNECT;
            return 0;
        case USBDEVFS_CONTROL:
            return control(*static_cast<usbdevfs_ctrltransfer*>(data));
        case USBDEVFS_CLAIMINTERFACE:
            claims |= 1u << *static_cast<unsigned*>(data);
            return 0;
        case USBDEVFS_RELEASEINTERFACE:
            claims &= ~(1u << *static_cast<unsigned*>(data));
            return 0;
        case USBDEVFS_SETINTERFACE:
            alt = static_cast<usbdevfs_setinterface*>(data)->altsetting;
            return 0;
        case USBDEVFS_SUBMITURB:
            assert(alt == 1);
            pending.push_back(static_cast<usbdevfs_urb*>(data));
            return 0;
        case USBDEVFS_DISCARDURB: {
            auto found = std::find(pending.begin(), pending.end(), data);
            if (found != pending.end()) complete(found - pending.begin(), -ECONNRESET);
            return 0;
        }
        case USBDEVFS_REAPURBNDELAY: {
            std::uint64_t notifications;
            read(signalFd, &notifications, sizeof(notifications));
            if (ready.empty()) {
                errno = EAGAIN;
                return -1;
            }
            *static_cast<usbdevfs_urb**>(data) = ready.front();
            ready.pop_front();
            ++reaped;
            return 0;
        }
        default:
            assert(false);
            return -1;
    }
}

extern "C" int __real_poll(pollfd* fds, nfds_t count, int timeout);
extern "C" int __wrap_poll(pollfd* fds, nfds_t count, int timeout) {
    // A fixture eventfd signals simulated kernel completion readiness.
    if (count != 2 || fds[0].fd != dev) return __real_poll(fds, count, timeout);
    fds[0].events = POLLIN;
    const int result = __real_poll(fds, count, timeout);
    fds[0].events = POLLOUT;
    return result;
}

int main() {
    signalFd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    assert(signalFd >= 0);
    UsbPlayback playback({48000, 2, 16, 2});
    std::string error;
    assert(playback.open(signalFd, error));
    assert(playback.exact(48000, 2, 16));
    assert(!playback.exact(44100, 2, 16));
    assert(playback.prepare(48000, 16));
    const std::vector<std::uint8_t> pcm(1200 * 4, 0x45);
    assert(playback.write(pcm.data(), pcm.size(), 1.0) == static_cast<int>(pcm.size()));
    assert(playback.play() && playback.stats()[0] == 1);
    {
        std::lock_guard lock(kernel);
        assert(pending.size() == 4);
        complete(1, 0);
    }
    waitFor([] { std::lock_guard lock(kernel); return reaped == 1; });
    assert(playback.stats()[3] == 0 && playback.stats()[4] == 1200);

    bool paused = false;
    std::thread pauseThread([&] { paused = playback.pause(false); });
    waitFor([&] { return playback.stats()[1] == 0; });
    {
        std::lock_guard lock(kernel);
        while (!pending.empty()) complete(0, 0);
    }
    pauseThread.join();
    assert(paused && playback.stats()[3] == 768 && playback.stats()[4] == 432);

    assert(playback.setGain(0.0f) && playback.play());
    {
        std::lock_guard lock(kernel);
        for (const auto* urb : pending) {
            const auto* bytes = static_cast<const std::uint8_t*>(urb->buffer);
            assert(std::all_of(bytes, bytes + urb->buffer_length, [](auto byte) { return byte == 0; }));
        }
        while (!pending.empty()) complete(0, 0);
    }
    waitFor([&] { return playback.stats()[3] == 1200; });
    assert(playback.stats()[4] == 0);
    assert(playback.pause(true) && playback.stats()[3] == 0);

    assert(playback.write(pcm.data(), pcm.size(), 1.f) == static_cast<int>(pcm.size()));
    assert(playback.stats()[0] == 0 && playback.stats()[4] == 1200);
    assert(playback.play());
    {
        std::lock_guard lock(kernel);
        complete(0, 0, true);
    }
    waitFor([&] { return !playback.healthy(); });
    assert(playback.stats()[3] == 48 && playback.stats()[0] == 0);
    playback.detach();
    playback.close();
    {
        std::lock_guard lock(kernel);
        assert(claims == 0 && alt == 0 && ready.empty() && pending.empty());
    }

    // Switch the fixture from synchronous to asynchronous output with
    // an explicit feedback endpoint on the same alternate.
    const auto endpoint = config.size() - 9;
    config[43] = 2;  // bNumEndpoints of interface 1's active alternate.
    config[endpoint + 3] = 5;
    config[endpoint + 8] = 0x81;
    config.insert(config.end(), {9, 5, 0x81, 0x11, 3, 0, 1, 0, 0});
    config[2] = static_cast<std::uint8_t>(config.size());
    UsbPlayback asyncPlayback({48000, 2, 16, 2});
    assert(asyncPlayback.open(signalFd, error));
    assert(asyncPlayback.prepare(48000, 16));
    assert(asyncPlayback.write(pcm.data(), pcm.size(), 1.f) == static_cast<int>(pcm.size()));
    assert(asyncPlayback.play());
    {
        std::lock_guard lock(kernel);
        assert(pending.size() == 6 && pending[0]->endpoint == 0x81 && pending[1]->endpoint == 0x81);
        complete(0, 0);
        complete(1, 0);
    }
    waitFor([&] { return asyncPlayback.stats()[3] == 192; });
    asyncPlayback.detach();
    assert(!asyncPlayback.healthy() && asyncPlayback.stats()[0] == 0);
    asyncPlayback.close();
    {
        std::lock_guard lock(kernel);
        assert(claims == 0 && alt == 0 && ready.empty() && pending.empty());
    }
    assert(fcntl(signalFd, F_GETFD) >= 0);
    close(signalFd);
    std::puts("Simulated usbfs: open, ordered completion, pause, resume, mute, flush, feedback, detach and release passed");
}
