package cn.cxits.amenhancer;
import android.content.Context;
import android.os.*;
import android.util.Log;
import android.database.ContentObserver;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.ArrayList;

final class HostRuntime {
    static volatile Context context;
    static volatile boolean strictAdapterReady;
    // Set only after hooks have been registered against the installed host's actual classes.
    static volatile boolean rendererProbeComplete,rendererCandidateAvailable;
    static volatile String audioCompatibilityError="not probed";
    static volatile Bundle config=Bundle.EMPTY;
    static volatile String moduleApk;
    static final AtomicBoolean nativeLoaded=new AtomicBoolean();
    private static final HandlerThread reportThread=new HandlerThread("AMEnhancer-control");
    static {reportThread.start();}
    static final Handler control=new Handler(reportThread.getLooper());
    private static final ArrayBlockingQueue<Bundle> events=new ArrayBlockingQueue<>(256);
    private static final AtomicBoolean eventDrain=new AtomicBoolean(),processingDrain=new AtomicBoolean();
    private static final AtomicLong lostEvents=new AtomicLong(),processingRevision=new AtomicLong();
    static volatile boolean soundCheckEnabled,soundCheckKnown;
    static volatile float requestedGain=1f,appliedGain=1f;
    static void log(String event,String text){
        String name=LogPrivacy.event(event),detail=LogPrivacy.clean(text,3072);
        String level=name.contains("FAIL")||name.contains("ERROR")?"E":"I";
        Log.println("E".equals(level)?Log.ERROR:Log.INFO,"AMEnhancer","event="+name+" "+detail);
        Bundle b=new Bundle();b.putString("event",name);b.putString("detail",detail);b.putString("level",level);b.putLong("hostElapsed",SystemClock.elapsedRealtime());
        if(!events.offer(b))lostEvents.incrementAndGet();scheduleEventDrain();
    }
    private static void scheduleEventDrain(){if(eventDrain.compareAndSet(false,true))control.postDelayed(HostRuntime::flushEvents,250);}
    private static void flushEvents(){
        if(context==null){eventDrain.set(false);if(!events.isEmpty())control.postDelayed(HostRuntime::scheduleEventDrain,1000);return;}
        ArrayList<Bundle> batch=new ArrayList<>();long dropped=lostEvents.getAndSet(0);
        if(dropped>0){Bundle x=new Bundle();x.putString("event","HOST_EVENTS_DROPPED");x.putString("detail","bounded host queue dropped "+dropped+" events");x.putString("level","W");batch.add(x);}
        events.drainTo(batch,31);
        try{if(!batch.isEmpty()){Bundle e=new Bundle();e.putParcelableArrayList("events",batch);context.getContentResolver().call(ConfigProvider.URI,"events",null,e);}}
        catch(Throwable ignored){lostEvents.addAndGet(batch.size());}
        finally{eventDrain.set(false);if(!events.isEmpty())scheduleEventDrain();}
    }
    static void noteSoundCheck(boolean enabled){
        if(!soundCheckKnown||soundCheckEnabled!=enabled){soundCheckKnown=true;soundCheckEnabled=enabled;log("SOUND_CHECK_STATE","enabled="+enabled+" accepted=true no_bitperfect_claim_when_enabled=true");processingRevision.incrementAndGet();scheduleProcessing();}
    }
    static void noteGain(float requested,float applied){
        if(requestedGain!=requested||appliedGain!=applied){requestedGain=requested;appliedGain=applied;log("HOST_GAIN","requested="+requested+" applied="+applied+" capped="+(requested>applied)+" soundCheck="+soundCheckEnabled);processingRevision.incrementAndGet();scheduleProcessing();}
    }
    private static void scheduleProcessing(){
        if(!processingDrain.compareAndSet(false,true))return;
        control.postDelayed(()->{long revision=processingRevision.get();try{
            if(context!=null){Bundle b=new Bundle();b.putBoolean("soundCheck",soundCheckEnabled);b.putFloat("requestedGain",requestedGain);b.putFloat("appliedGain",appliedGain);context.getContentResolver().call(ConfigProvider.URI,"processing",null,b);}
        }catch(Throwable ignored){}finally{processingDrain.set(false);if(revision!=processingRevision.get())scheduleProcessing();}},100);
    }

    private static boolean pollStarted,observerRegistered;private static long lastConfigError;
    static final AtomicBoolean coldConfigApplied=new AtomicBoolean();
    static volatile boolean coldConfigAccessMissing;
    static volatile boolean runtimeMismatch,runtimeMismatchPatchedHost;
    static volatile String runtimeMismatchInstalledBuild="";
    private static final Runnable reload=()->{try{applyConfiguration(read());}catch(Throwable error){long now=SystemClock.elapsedRealtime();if(now-lastConfigError>30000){lastConfigError=now;log("CONFIG_REFRESH_FAILED",error.getClass().getSimpleName()+": "+error.getMessage());}}};
    private static final ContentObserver configObserver=new ContentObserver(control){public void onChange(boolean self){control.removeCallbacks(reload);control.post(reload);}};
    static synchronized void startConfigPolling(){
        if(pollStarted)return;pollStarted=true;
        control.post(new Runnable(){public void run(){
            if(context!=null&&!observerRegistered)try{context.getContentResolver().registerContentObserver(ConfigProvider.URI,false,configObserver);observerRegistered=true;log("CONFIG_OBSERVER_READY","revision notifications; poll retained as fallback");}catch(Throwable ignored){}
            reload.run();control.postDelayed(this,2000);
        }});
    }
    static synchronized void applyConfiguration(Bundle next){
        if(next==null)return;
        if(next.containsKey("revision")&&next.getLong("revision")<LiveRouteState.get().revision)return;
        boolean usbAutoEnabled=next.getBoolean("usbAutoEnabled",false);
        boolean usbPolicyChanged=config.getBoolean("usbAutoEnabled",false)!=usbAutoEnabled;
        config=next;ContentLanguageHooks.onConfig(next);LiveRouteState.update(next);PlaybackSafety.restore(next);UsbVolumeController.onConfig(next);
        if(usbPolicyChanged)AppleSettings700.onUsbPolicyChanged(usbAutoEnabled);
        // A new/unknown Apple release with no matching renderer must never silently play
        // through the speaker after USB has been selected. Keep user intent, but fault/pause.
        if(rendererProbeComplete&&!rendererCandidateAvailable&&LiveRouteState.get().usb&&!PlaybackSafety.blocked())
            PlaybackSafety.trip("host_renderer_unavailable",new IllegalStateException(audioCompatibilityError),
                "Apple renderer/AudioSink contract not matched; no USB takeover or speaker fallback");
        Bundle content=next.getBundle("contentLanguages");
        if(content!=null&&coldConfigApplied.compareAndSet(false,true))
            log("CONFIG_COLD_APPLIED","persisted_content=true has_selection="
                +content.containsKey("contentLanguage")+" revision_present="
                +content.containsKey("revision")+" no_settings_activity=true");
    }
    static Bundle read(){Context c=context;if(c==null)return Bundle.EMPTY;Bundle b;
        try{b=ModuleAccess.call(c,"runtimeHello",RuntimeIdentity.hello());coldConfigAccessMissing=false;}
        catch(ModuleAccess.Unavailable failure){coldConfigAccessMissing=true;throw failure;}
        if(!b.getBoolean("runtimeMatches")){
            String installedBuild=b.getBundle("runtime")==null?"unknown":b.getBundle("runtime").getString("installedBuildId","unknown");
            runtimeMismatch=true;
            runtimeMismatchPatchedHost=b.getBoolean("patchedHost",false);
            runtimeMismatchInstalledBuild=installedBuild;
            log("RUNTIME_RELOAD_REQUIRED","loaded="+BuildStamp.ID+" installed="+installedBuild+" patchedHost="+runtimeMismatchPatchedHost);
            Bundle safe=new Bundle(b);
            safe.putString("mode","off");
            safe.putBoolean("armed",false);
            safe.putBoolean("usbAutoEnabled",false);
            Bundle disabledContent=new Bundle();
            Bundle origContent=b.getBundle("contentLanguages");
            disabledContent.putLong("revision",origContent==null?0L:origContent.getLong("revision",0L));
            disabledContent.putString("catalogLanguage","");
            disabledContent.putString("storefront","");
            disabledContent.putString("lyricTranslationLanguage","");
            disabledContent.putString("lyricSelectionMode","");
            safe.putBundle("contentLanguages",disabledContent);
            return safe;
        }
        runtimeMismatch=false;
        runtimeMismatchPatchedHost=b.getBoolean("patchedHost",false);
        runtimeMismatchInstalledBuild=BuildStamp.ID;
        return b;
    }
    /** The platform-verified transparent bootstrap grants the same provider
     * URI as manual connection. Refresh on the control worker after it returns. */
    static void refreshColdConfigSoon(){
        control.postDelayed(()->{
            if(!coldConfigAccessMissing||coldConfigApplied.get())return;
            try{applyConfiguration(read());}
            catch(ModuleAccess.Unavailable pending){/* Regular bounded poll remains active. */}
            catch(RuntimeException unexpected){log("CONFIG_COLD_RETRY_FAILED",unexpected.getClass().getSimpleName());}
        },400);
    }
    static void report(String text){log("STATUS",text);control.post(()->{try{Bundle b=new Bundle();b.putString("status",text);context.getContentResolver().call(ConfigProvider.URI,"report",null,b);}catch(Throwable ignored){}});}
    static void reportAudio(Bundle audio){
        control.post(()->{try{context.getContentResolver().call(ConfigProvider.URI,"audio",null,audio);}catch(Throwable ignored){}});
    }
    static synchronized void loadNative(){
        if(nativeLoaded.get())return;
        String[] abis=android.os.Process.is64Bit()?Build.SUPPORTED_64_BIT_ABIS:Build.SUPPORTED_32_BIT_ABIS;
        String abi=null;for(String a:abis)if(a.equals("arm64-v8a")||a.equals("armeabi-v7a")||a.equals("x86_64")){abi=a;break;}
        if(abi==null)throw new UnsupportedOperationException("This APK contains ARM64, ARMv7 and x86_64 USB libraries");
        if(moduleApk==null)throw new IllegalStateException("LSPosed did not provide module path");
        System.load(moduleApk+"!/lib/"+abi+"/libamhifi_usb.so");nativeLoaded.set(true);
    }
}
