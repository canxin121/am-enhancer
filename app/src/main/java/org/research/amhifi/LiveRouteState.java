package org.research.amhifi;
import android.os.Bundle;
/** Immutable revision snapshot: updated off the render thread, consumed only at sink method boundaries. */
final class LiveRouteState {
    static final class State {final boolean usb;final long revision;State(boolean u,long r){usb=u;revision=r;}}
    private static volatile State state=new State(false,-1);
    private LiveRouteState(){}
    static State get(){return state;}
    static void explicitStopNow(){State old=state;state=new State(false,old.revision);PlaybackSafety.applyRouteChange(false);}
    static void update(Bundle b){
        if(b==null||!b.containsKey("revision"))return;
        State old=state;long revision=b.getLong("revision");boolean enabled="usb".equals(b.getString("mode"))&&b.getBoolean("armed")&&b.getBoolean("hardwareConfirmed")&&!b.getBoolean("faultBlocking");
        if(old.revision==revision&&old.usb==enabled)return;
        state=new State(enabled,revision);
        if(!b.getBoolean("faultBlocking")&&revision!=old.revision&&(enabled||"off".equals(b.getString("mode"))))PlaybackSafety.clearForExplicitConfiguration(revision);
        HostRuntime.log("LIVE_ROUTE_REQUEST","usb="+enabled+" revision="+revision+" previousUsb="+old.usb+" process_restart=false");
        // Only a real config transition requests a same-position seek. Initial player construction needs none.
        if(old.revision>=0&&(enabled!=old.usb||enabled&&revision!=old.revision))PlaybackSafety.applyRouteChange(enabled);
    }
}
