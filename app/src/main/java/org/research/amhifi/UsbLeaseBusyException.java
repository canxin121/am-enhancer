package org.research.amhifi;
/** A live owner's lease is normal backpressure, not a device/permission failure. */
final class UsbLeaseBusyException extends RuntimeException {UsbLeaseBusyException(){super("USB output is currently owned; waiting for serialized handoff");}}
