package cn.cxits.amenhancer;

import android.content.Context;
import android.media.AudioManager;

/** Apple-process-only guard: no global AudioService hooks or fabricated focus. */
final class UsbFocusRuntime {
    private UsbFocusRuntime() {}

    static boolean eligible() {
        if(!LiveRouteState.get().usb || PlaybackSafety.blocked()
                || !HostForegroundPlayback.userPlaybackIntent()
                || UsbRenderCoordinator.snapshot().getInt("physicalOwners",0) == 0)
            return false;
        Context c=HostRuntime.context;
        if(c==null || !HostApp.PACKAGE.equals(c.getPackageName()))return false;
        try {
            AudioManager audio=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
            return audio!=null && UsbFocusCoexistence.eligible(true,true,true,false,audio.getMode());
        }catch(Throwable error){
            // When call/mode state cannot be verified, respect Android focus.
            return false;
        }
    }
}
