package cn.cxits.amenhancer.tests;
import java.nio.ByteBuffer;
/** Test-only binding; its native library is not part of the release module. */
final class NativePcmProbe {
 static native long create(int rate,int bits);static native long createConverted(int inputRate,int outputRate);static native boolean drain(long h);static native int write(long h,ByteBuffer b,int offset,int count);
 static native int pull(long h,ByteBuffer b,int count,boolean playing);static native void volume(long h,float gain);
 static native void flush(long h);static native long queued(long h);static native void close(long h);
}
