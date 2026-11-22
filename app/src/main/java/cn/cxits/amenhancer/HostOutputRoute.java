package cn.cxits.amenhancer;
import android.content.Context;import android.media.*;import android.os.*;import java.util.*;
/** Remember the actual pre-USB output. Restore only this app's next AudioTrack, never global routing. */
final class HostOutputRoute {
 private static final Map<AudioTrack,Boolean> tracks=Collections.synchronizedMap(new WeakHashMap<>());
 private static AudioDeviceInfo remembered;private static boolean exclusive,restorePending;private static Context context;private static final Handler main=new Handler(Looper.getMainLooper());
 static void initialize(Context host){
  // Application.attach can finish before Android publishes the application context.
  Context application=host.getApplicationContext();
  context=application!=null?application:host;
  try{
   AudioManager audio=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
   audio.registerAudioDeviceCallback(new AudioDeviceCallback(){
    public void onAudioDevicesAdded(AudioDeviceInfo[] devices){scan();}
    public void onAudioDevicesRemoved(AudioDeviceInfo[] devices){scan();}
   },main);
   HostRuntime.log("SYSTEM_ROUTE_WATCH_READY","host audio device callback registered");
  }catch(RuntimeException e){HostRuntime.log("SYSTEM_ROUTE_WATCH_UNAVAILABLE",e.getClass().getSimpleName());}
 }
 private static void scan(){HostRuntime.control.post(()->{try{ModuleAccess.call(context,"scanUsb",null);}catch(Throwable ignored){}});}
 static boolean usb(AudioDeviceInfo d){return d!=null&&(d.getType()==AudioDeviceInfo.TYPE_USB_DEVICE||d.getType()==AudioDeviceInfo.TYPE_USB_HEADSET||d.getType()==AudioDeviceInfo.TYPE_USB_ACCESSORY);}
 static void created(AudioTrack t){if(t==null)return;try{AudioAttributes a=t.getAudioAttributes();if(a==null||a.getUsage()!=AudioAttributes.USAGE_MEDIA)return;tracks.put(t,false);t.addOnRoutingChangedListener(router->capture(t),main);}catch(Throwable ignored){}}
 static synchronized void capture(AudioTrack t){if(exclusive||t==null)return;try{AudioDeviceInfo d=t.getRoutedDevice();if(d!=null&&!usb(d)&&d.isSink())remembered=d;}catch(Throwable ignored){}}
 static synchronized void begin(){if(exclusive)return;synchronized(tracks){for(AudioTrack t:tracks.keySet())capture(t);}exclusive=true;restorePending=false;HostRuntime.log("SYSTEM_ROUTE_SAVED",remembered==null?"default route; no active non-USB track":("type="+remembered.getType()+" id="+remembered.getId()));}
 static synchronized void restore(){exclusive=false;restorePending=true;HostRuntime.log("SYSTEM_ROUTE_RESTORE_PENDING",remembered==null?"system default":"previous non-USB device preferred if still connected");}
 static synchronized void beforePlay(AudioTrack t){if(exclusive||!restorePending||t==null)return;try{
  AudioManager am=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);AudioDeviceInfo chosen=null;
  if(remembered!=null)for(AudioDeviceInfo d:am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){if(usb(d)||d.getType()!=remembered.getType())continue;boolean same=d.getId()==remembered.getId();String address=remembered.getAddress();if(!address.isEmpty())same|=address.equals(d.getAddress());if(same){chosen=d;break;}}
  boolean applied=t.setPreferredDevice(chosen);if(applied){restorePending=false;HostRuntime.log("SYSTEM_ROUTE_RESTORED",chosen==null?"previous device absent; Android default":"same previous output type="+chosen.getType());}
 }catch(Throwable e){HostRuntime.log("SYSTEM_ROUTE_RESTORE_FAILED",e.getClass().getSimpleName());}}
 static void played(AudioTrack t){main.postDelayed(()->capture(t),120);}
 static synchronized Bundle snapshot(){Bundle b=new Bundle();b.putBoolean("usbActive",exclusive);b.putBoolean("restorePending",restorePending);b.putInt("previousType",remembered==null?0:remembered.getType());return b;}
 private HostOutputRoute(){}
}
