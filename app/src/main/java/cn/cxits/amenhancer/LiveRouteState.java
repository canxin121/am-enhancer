package cn.cxits.amenhancer;
import android.os.Bundle;
/** Monotonic, explicit ownership. User disable defeats stale USB guards but never auto-plays a speaker. */
final class LiveRouteState {
    static final class State {final boolean usb,local;final long revision;State(boolean u,long r,boolean l){usb=u;revision=r;local=l;}}
    private static volatile State state=new State(false,-1,true);
    private LiveRouteState(){}
    static State get(){return state;}
    static boolean blockSystemAudio(){State current=state;return !current.local&&(current.usb||HostRuntime.strictAdapterReady);}
    static void explicitStopNow(long revision){Bundle b=new Bundle();b.putString("mode","off");b.putBoolean("armed",false);b.putBoolean("faultBlocking",false);b.putLong("revision",revision);update(b);}
    static void update(Bundle b){
        if(b==null||!b.containsKey("revision"))return;
        long revision=b.getLong("revision");String mode=b.getString("mode","off");boolean enabled="usb".equals(mode)&&b.getBoolean("armed")&&b.getBoolean("hardwareConfirmed")&&!b.getBoolean("faultBlocking");boolean local="off".equals(mode)&&!b.getBoolean("faultBlocking");State old;
        synchronized(LiveRouteState.class){old=state;if(revision<old.revision){HostRuntime.log("STALE_ROUTE_CONFIG_IGNORED","received="+revision+" current="+old.revision);return;}if(old.revision==revision&&old.usb==enabled&&old.local==local)return;state=new State(enabled,revision,local);}
        if(!b.getBoolean("faultBlocking")&&(revision!=old.revision||local&&!old.local)&&(enabled||local))PlaybackSafety.clearForExplicitConfiguration(revision);
        if(local&&old.usb&&b.getLong("lastUsbDetachRevision",-1)==revision)PlaybackSafety.pauseForDeviceRemoval();
        if(enabled&&!old.usb)HostOutputRoute.begin();
        if(local&&!old.local)HostOutputRoute.restore();
        if(local){
            UsbRenderCoordinator.closeAll();
            UsbSession.releaseForLocalOutput(revision);
            HostRuntime.strictAdapterReady=false;
            UsbVolumeController.restoreSystemVolume(revision);
            LiveAudioSink.restoreLocalOnOwnerThreads(revision);
            HostRuntime.log("USB_EXIT_RESTORED","revision="+revision+" ownedSessions="+UsbSession.activeCount()+" ordinaryBufferingAllowed=true systemRoute=default");
        }
        HostRuntime.log("LIVE_ROUTE_REQUEST","usb="+enabled+" local="+local+" revision="+revision+" previousUsb="+old.usb+" process_restart=false");
        if(old.revision>=0&&(enabled!=old.usb||local&&!old.local||enabled&&revision!=old.revision))PlaybackSafety.applyRouteChange(enabled);
    }
}
