package cn.cxits.amenhancer;
import java.nio.ByteBuffer;
/** Bindings for the USB Audio session using the broker's authorized device descriptor. */
final class NativeUsb {
    private NativeUsb(){}
    static native long nativeOpen(int fd,int rate,int channels,int bits,int subslot);
    static native boolean nativeAllowManualResampling(long h,boolean enabled);
    static native boolean nativePreparePlayerPcm(long h,int rate,int channels,int encoding);
    static native int nativeWritePlayerPcm(long h,ByteBuffer b,int offset,int bytes,float gain);
    static native boolean nativeDrainPlayerPcm(long h);
    static native boolean nativePlayPlayerPcm(long h);
    static native boolean nativePausePlayerPcm(long h);
    static native boolean nativeFlushPlayerPcm(long h);
    static native boolean nativeSetPlayerBitPerfect(long h,boolean enabled);
    static native boolean nativeSetPlayerVolume(long h,float volume);
    static native long[] nativeOutputStats(long h);
    static native String nativeReadHardwareState(long h);
    static native boolean nativeConfigurePlayerBufferDuration(long h,int ms);
    static native boolean nativeConfigurePlayerTransferWindow(long h,int ms);
    static native long nativeGetCompletedAudioFrames(long h);
    static native long nativeGetQueuedPlayerFrames(long h);
    static native long nativeGetPlayerPcmFreeBytes(long h);
    static native void nativeStop(long h);
    static native void nativeMarkDeviceDetached(long h);
    static native void nativeClose(long h);
    static native String nativeRuntimeReport(long h);
    static native String nativeLastOpenError();
    static native boolean nativeHealthy(long h);
    static native boolean nativeExactFormat(long h,int rate,int channels,int encoding);
    static native long[] nativeFormat(long h);
}
