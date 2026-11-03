package cn.cxits.amenhancer;
import android.content.Context;import android.media.*;import android.os.*;import java.lang.ref.WeakReference;import java.lang.reflect.*;

/** Truthful AudioService activity for USB-external PCM. Never opens an AudioTrack or manipulates a freezer. */
final class ExternalPlaybackActivity implements AutoCloseable {
 interface Output {void systemPause(String why);void systemGain(float gain);}
 private static final HandlerThread controlThread=new HandlerThread("AMEnhancer-platform-audio");static{controlThread.start();}
 private static final Handler control=new Handler(controlThread.getLooper());private static volatile WeakReference<ExternalPlaybackActivity> current=new WeakReference<>(null);
 private final Output output;private final AudioManager manager;private final AudioActivityState lifecycle=new AudioActivityState();private final SystemGainEnvelope envelope=new SystemGainEnvelope();
 private final Object lock=new Object();private volatile PlatformPlayerBridge bridge;private Method getId,isActive;private volatile boolean closed,observed;private volatile String phase="opening",error="";private volatile int playerId=-1;private volatile float gain=1f;
 private final Runnable volumeTick=new Runnable(){public void run(){if(closed)return;try{float g=envelope.gain(SystemClock.elapsedRealtime());if(g!=gain){gain=g;output.systemGain(g);}if(envelope.animating(SystemClock.elapsedRealtime()))control.postDelayed(this,20);}catch(Throwable e){pauseOnControl("system_volume_unsupported: "+e.getClass().getSimpleName());}}};
 ExternalPlaybackActivity(Context context,Output out){output=out;manager=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);current=new WeakReference<>(this);
  try{getId=AudioPlatformAccess.method(AudioPlaybackConfiguration.class,"getPlayerInterfaceId");isActive=AudioPlatformAccess.method(AudioPlaybackConfiguration.class,"isActive");bridge=PlatformPlayerBridge.open(context,(name,args)->control.post(()->command(name,args)));playerId=bridge.id();phase="registered_idle";HostRuntime.log("PLATFORM_PLAYER_REGISTERED","piid="+playerId+" uid="+android.os.Process.myUid()+" pid="+android.os.Process.myPid()+" type=external_proxy no_AudioTrack=true");}
  catch(Throwable failure){phase="unavailable";error=failure.getClass().getSimpleName()+": "+failure.getMessage();HostRuntime.log("PLATFORM_PLAYER_UNAVAILABLE",error+"; existing FGS retained; no dummy audio fallback");}
 }
 /** A user/host play request may release only a leftover focus fade. */
 void hostPlayRequested(){
  control.post(()->{
   if(closed||!UsbFocusRuntime.eligible())return;
   if(envelope.forget(UsbFocusCoexistence.SYSTEM_FOCUS_FADE_ID)){
    HostRuntime.log("USB_FOCUS_FADE_RECOVERED","stale focus fade removed on host play; user gain and system mute retained");
    control.removeCallbacks(volumeTick);
    volumeTick.run();
   }
  });
 }
 void started(){synchronized(lock){if(closed)return;lifecycle.started(SystemClock.elapsedRealtime());publish(PlatformPlayerBridge.STARTED,"active");}hostPlayRequested();}
 void progress(boolean playing,boolean nativeRunning,long completed){synchronized(lock){if(closed)return;boolean active=lifecycle.progress(SystemClock.elapsedRealtime(),playing,nativeRunning,completed);publish(active?PlatformPlayerBridge.STARTED:PlatformPlayerBridge.PAUSED,active?"active":playing?"stalled":"paused");}verifyVisible();}
 void paused(){synchronized(lock){if(closed)return;lifecycle.paused();publish(PlatformPlayerBridge.PAUSED,"paused");}observed=false;}
 private void publish(int state,String next){PlatformPlayerBridge b=bridge;if(b==null)return;try{int previous=b.state();b.state(state);phase=next;if(previous!=state)HostRuntime.log("PLATFORM_PLAYER_STATE","piid="+playerId+" state="+next+" transport_tied=true");}catch(Throwable e){phase="unavailable";error=e.getClass().getSimpleName()+": "+e.getMessage();b.close();bridge=null;observed=false;HostRuntime.log("PLATFORM_PLAYER_STATE_FAILED",error);}}
 private void verifyVisible(){if(bridge==null||manager==null)return;boolean found=false;try{for(AudioPlaybackConfiguration item:manager.getActivePlaybackConfigurations())if((Integer)getId.invoke(item)==playerId&&(Boolean)isActive.invoke(item)){found=true;break;}observed=found;}catch(Throwable e){error="observer:"+e.getClass().getSimpleName();}}
 private void command(String name,Object[] args){if(closed)return;HostRuntime.log("PLATFORM_PLAYER_CONTROL","piid="+playerId+" command="+name);
  try{switch(name){
   case "start":HostRuntime.log("PLATFORM_START_IGNORED","no automatic resume; host playback intent remains authoritative");return;
   case "pause":case "stop":pauseOnControl("AudioService."+name);return;
   case "setVolume":envelope.volume((Float)args[0]);break;
   case "setPan":if(Math.abs((Float)args[0])>.0001f)pauseOnControl("system_pan_not_supported");return;
   case "setStartDelayMs":if((Integer)args[0]<0)throw new IllegalArgumentException("Negative delay");return;
   case "applyVolumeShaper":applyShape(args[0],args[1]);break;
   default:pauseOnControl("unsupported_platform_command");return;
  }control.removeCallbacks(volumeTick);volumeTick.run();}
  catch(Throwable e){error="control:"+e.getClass().getSimpleName();pauseOnControl("unsupported_system_attenuation");}
 }
 private void applyShape(Object rawConfig,Object rawOperation)throws Exception{
  if(rawConfig==null||rawOperation==null)throw new IllegalArgumentException("Missing curve");
  Object config=rawConfig,op=rawOperation;Class<?> cc=VolumeShaper.Configuration.class,oc=VolumeShaper.Operation.class;
  if(!cc.isInstance(config))config=AudioPlatformAccess.method(cc,"fromParcelable",rawConfig.getClass()).invoke(null,rawConfig);
  if(!oc.isInstance(op))op=AudioPlatformAccess.method(oc,"fromParcelable",rawOperation.getClass()).invoke(null,rawOperation);
  int id=(Integer)AudioPlatformAccess.method(cc,"getId").invoke(config),type=(Integer)AudioPlatformAccess.method(cc,"getType").invoke(config);
  int flags=AudioPlatformAccess.field(oc,"mFlags").getInt(op),replace=AudioPlatformAccess.field(oc,"mReplaceId").getInt(op);float offset=AudioPlatformAccess.field(oc,"mXOffset").getFloat(op);
  // AOSP shape id 2 is exclusively the automatic focus fade. In
   // user-authorized native USB coexistence it must not silently mute the
   // physical DAC when another media app takes Android's focus. Call mute
   // (setVolume), other fade/duck shapes and direct IPlayer.pause still work.
   if(UsbFocusCoexistence.skipFocusFade(UsbFocusRuntime.eligible(),id)){
    if(envelope.forget(id))HostRuntime.log("USB_FOCUS_FADE_RECOVERED","prior focus fade cleared");
    HostRuntime.log("USB_FOCUS_FADE_BYPASSED","system_focus_shape="+id+" usb_physical_owner=true");
    return;
   }
   // A delayed reverse after an ignored fade must not be classified as a
   // transport failure and pause Apple. No actual shape was installed.
   if(id==UsbFocusCoexistence.SYSTEM_FOCUS_FADE_ID && !envelope.contains(id)
           && ((flags&3)!=0 || type==0))return;
   VolumeShaper.Configuration c=(VolumeShaper.Configuration)config;
   envelope.apply(id,type,type==1?c.getTimes():null,type==1?c.getVolumes():null,type==1?c.getDuration():1,type==1?(Integer)AudioPlatformAccess.method(cc,"getOptionFlags").invoke(c):0,flags,replace,offset,SystemClock.elapsedRealtime());
 }
 private void pauseOnControl(String why){if(closed)return;paused();output.systemPause(why);}
 Bundle status(){Bundle s=new Bundle();s.putString("phase",phase);s.putString("type","external_proxy");s.putInt("piid",playerId);s.putInt("uid",android.os.Process.myUid());s.putInt("pid",android.os.Process.myPid());s.putBoolean("registered",bridge!=null&&!closed);s.putBoolean("observedActive",observed);s.putFloat("systemGain",gain);s.putString("error",LogPrivacy.clean(error,300));s.putBoolean("audioTrackCreated",false);s.putBoolean("freezerPolicyChanged",false);synchronized(lock){s.putLong("progressAgeMs",lifecycle.age(SystemClock.elapsedRealtime()));}return s;}
 static Bundle snapshot(){ExternalPlaybackActivity value=current.get();return value==null?Bundle.EMPTY:value.status();}
 public void close(){synchronized(lock){if(closed)return;closed=true;lifecycle.close();PlatformPlayerBridge b=bridge;bridge=null;if(b!=null)b.close();phase="released";observed=false;}control.removeCallbacks(volumeTick);HostRuntime.log("PLATFORM_PLAYER_RELEASED","piid="+playerId+" registry entry released");if(current.get()==this)current=new WeakReference<>(null);}
}
