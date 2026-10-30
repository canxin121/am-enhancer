package cn.cxits.amenhancer;
import android.app.Application;
import android.os.*;
/** Identity comes from executing bytecode, not an installed APK's resource read by stale injected code. */
final class RuntimeIdentity {
    static volatile boolean liveRouteHook,playerHook,foregroundHook,focusHook;
    private RuntimeIdentity(){}
    static Bundle hello(){ContentLanguagePerformance.report();Bundle b=new Bundle();b.putString("buildId",BuildStamp.ID);b.putString("commit",BuildStamp.COMMIT);b.putLong("buildEpoch",BuildStamp.EPOCH);b.putInt("protocol",BuildStamp.PROTOCOL);b.putString("process",Application.getProcessName());b.putBoolean("liveRouteHook",liveRouteHook);b.putBoolean("playerHook",playerHook);b.putBoolean("foregroundHook",foregroundHook);b.putBoolean("focusHook",focusHook);b.putBundle("foregroundState",HostForegroundPlayback.snapshot());b.putBundle("platformAudio",ExternalPlaybackActivity.snapshot());b.putBundle("outputHandoff",LiveAudioSink.outputState());b.putBundle("systemRoute",HostOutputRoute.snapshot());b.putBundle("rendererQueue",UsbRenderCoordinator.snapshot());return b;}
    static boolean matches(Bundle b){return b!=null&&BuildStamp.ID.equals(b.getString("buildId",""))&&b.getInt("protocol",-1)==BuildStamp.PROTOCOL;}
}
