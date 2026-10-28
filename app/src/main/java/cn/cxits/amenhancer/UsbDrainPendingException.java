package cn.cxits.amenhancer;
/** Transient resampler tail backpressure, not loss of device or USB authorization. */
final class UsbDrainPendingException extends RuntimeException {
    UsbDrainPendingException(){super("Resampler tail awaits output capacity",null,false,false);}
}
