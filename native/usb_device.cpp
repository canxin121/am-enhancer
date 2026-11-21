// SPDX-License-Identifier: MIT
#include "usb_device.h"

#include <array>
#include <cerrno>
#include <chrono>
#include <cstring>
#include <fcntl.h>
#include <linux/usbdevice_fs.h>
#include <sys/ioctl.h>
#include <thread>
#include <unistd.h>

namespace ame::usb {

UsbDevice::~UsbDevice() {
    close();
}

void UsbDevice::close() {
    release();
    if (fd_ >= 0) {
        ::close(fd_);
        fd_ = -1;
    }
}

int UsbDevice::request(int type, int request, int value, int index, void* data, int length) {
    usbdevfs_ctrltransfer transfer{};
    transfer.bRequestType = type;
    transfer.bRequest = request;
    transfer.wValue = value;
    transfer.wIndex = index;
    transfer.wLength = length;
    transfer.timeout = 180;
    transfer.data = data;
    const int transferred = ioctl(fd_, USBDEVFS_CONTROL, &transfer);
    return transferred >= 0 ? transferred : -errno;
}

std::vector<std::uint8_t> UsbDevice::readConfiguration() {
    std::array<std::uint8_t, 18> device{};
    std::uint8_t configuration = 0;
    if (request(0x80, 6, 0x0100, 0, device.data(), device.size()) != static_cast<int>(device.size()) ||
        device[1] != 1 || request(0x80, 8, 0, 0, &configuration, 1) != 1 || configuration == 0) return {};
    for (int i = 0; i < device[17]; ++i) {
        std::array<std::uint8_t, 9> header{};
        if (request(0x80, 6, 0x0200 | i, 0, header.data(), header.size()) != 9 || header[1] != 2) return {};
        if (header[5] != configuration) continue;
        const int size = header[2] | (header[3] << 8);
        if (size < 9) return {};
        std::vector<std::uint8_t> descriptors(size);
        if (request(0x80, 6, 0x0200 | i, 0, descriptors.data(), size) == size &&
            descriptors[5] == configuration) return descriptors;
        return {};
    }
    return {};
}

bool UsbDevice::claim(unsigned interface) {
    if (ioctl(fd_, USBDEVFS_CLAIMINTERFACE, &interface) == 0) {
        claims_.push_back({interface, false});
        return true;
    }
    if (errno != EBUSY) return false;
    usbdevfs_getdriver current{};
    current.interface = interface;
    if (ioctl(fd_, USBDEVFS_GETDRIVER, &current) < 0 ||
        std::strncmp(current.driver, "snd-usb-audio", sizeof(current.driver)) != 0) return false;
    usbdevfs_disconnect_claim request{};
    request.interface = interface;
    request.flags = USBDEVFS_DISCONNECT_CLAIM_IF_DRIVER;
    // Only an audio-class interface linked to this playback stream is eligible.
    std::memcpy(request.driver, "snd-usb-audio", sizeof("snd-usb-audio"));
    if (ioctl(fd_, USBDEVFS_DISCONNECT_CLAIM, &request) < 0) return false;
    claims_.push_back({interface, true});
    return true;
}

bool UsbDevice::alternate(unsigned interface, unsigned value) {
    usbdevfs_setinterface setting{interface, value};
    return ioctl(fd_, USBDEVFS_SETINTERFACE, &setting) == 0;
}

void UsbDevice::release() {
    if (activeInterface_ >= 0) {
        alternate(activeInterface_, 0);
        activeInterface_ = -1;
    }
    for (auto it = claims_.rbegin(); it != claims_.rend(); ++it) {
        ioctl(fd_, USBDEVFS_RELEASEINTERFACE, &it->interface);
    }
    for (const Claim& claim : claims_) {
        if (claim.detached) {
            usbdevfs_ioctl reconnect{static_cast<int>(claim.interface), USBDEVFS_CONNECT, nullptr};
            ioctl(fd_, USBDEVFS_IOCTL, &reconnect);
        }
    }
    claims_.clear();
}

bool UsbDevice::open(int grantedFd, Format format, std::string& error) {
    if (!format.valid()) {
        error = "invalid DAC format request";
        return false;
    }
    fd_ = fcntl(grantedFd, F_DUPFD_CLOEXEC, 0);
    if (fd_ < 0) {
        error = "USB descriptor duplication failed";
        return false;
    }
    const int speed = ioctl(fd_, USBDEVFS_GET_SPEED, 0);
    unsigned capabilities = 0;
    if ((speed != 2 && speed != 3 && speed != 5 && speed != 6) ||
        ioctl(fd_, USBDEVFS_GET_CAPABILITIES, &capabilities) < 0 ||
        (capabilities & USBDEVFS_CAP_REAP_AFTER_DISCONNECT) == 0) {
        error = "USB transfer completion is unavailable for this descriptor";
        return false;
    }
    const auto descriptors = readConfiguration();
    const auto candidates = parseConfiguration(descriptors, speed);
    error = "no compatible USB Audio playback alternate with a usable clock";
    claims_.reserve(2);
    for (const AudioStream& candidate : candidates) {
        if (!candidate.supports(format)) continue;
        if (!claim(candidate.controlInterface) || !claim(candidate.interface)) {
            error = "USB Audio interface claim failed";
            release();
            continue;
        }
        // UAC2 clocks usually accept a SET before the streaming alternate
        // is active. Some devices expose controls only after it is selected.
        if (candidate.uac2) verifyRate(*this, candidate, format.rate, true);
        if (alternate(candidate.interface, candidate.alternate)) {
            activeInterface_ = candidate.interface;
            proof_ = verifyRate(*this, candidate, format.rate, true);
            for (int delay : {10, 25, 50}) {
                if (proof_ != RateProof::Unverified) break;
                std::this_thread::sleep_for(std::chrono::milliseconds(delay));
                proof_ = verifyRate(*this, candidate, format.rate, false);
            }
            if (proof_ != RateProof::Unverified) {
                stream_ = candidate;
                hardwareState_ = readHardwareState(*this, stream_);
                return true;
            }
            error = "DAC sampling frequency or clock validity did not verify";
        } else {
            error = "DAC streaming alternate could not be enabled";
        }
        release();
    }
    return false;
}

}  // namespace ame::usb
