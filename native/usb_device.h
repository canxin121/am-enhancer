// SPDX-License-Identifier: MIT
#pragma once

#include "usb_audio.h"

namespace ame::usb {

// The broker grants a particular open USB device. Native code owns only a
// duplicate of that descriptor and the interfaces it successfully claims.
class UsbDevice final : public Control {
public:
    UsbDevice() = default;
    ~UsbDevice() override;
    UsbDevice(const UsbDevice&) = delete;
    UsbDevice& operator=(const UsbDevice&) = delete;

    bool open(int grantedFd, Format format, std::string& error);
    void close();
    int request(int type, int request, int value, int index, void* data, int length) override;
    int fd() const { return fd_; }
    const AudioStream& stream() const { return stream_; }
    RateProof rateProof() const { return proof_; }
    const std::string& hardwareState() const { return hardwareState_; }

private:
    struct Claim { unsigned interface; bool detached; };
    std::vector<std::uint8_t> readConfiguration();
    bool claim(unsigned interface);
    bool alternate(unsigned interface, unsigned value);
    void release();

    int fd_ = -1;
    int activeInterface_ = -1;
    std::vector<Claim> claims_;
    AudioStream stream_;
    RateProof proof_ = RateProof::Unverified;
    std::string hardwareState_;
};

}  // namespace ame::usb
