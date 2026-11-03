package cn.cxits.amenhancer;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.session.MediaSession;
import android.os.*;
import java.lang.ref.WeakReference;
import java.util.*;

/** Maintain the real Apple mediaPlayback service while real USB PCM plays; never spoof focus/playback. */
final class HostForegroundPlayback {
    static final String SERVICE="com.apple.android.music.player.MediaPlaybackService";
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static WeakReference<Service> service=new WeakReference<>(null);
    private static final Set<Activity> visible=Collections.newSetFromMap(new WeakHashMap<>());
    private static volatile boolean nativePlaying,playIntent=true,internal,promotedByUs,leaseOwned;
    private static volatile long bufferingUntil,preparingUntil;
    private static long lastStartRequest;
    private static String lastError="";
    private static Notification notification;private static int notificationId=47103;private static long lastAttempt;
    private static final Runnable settle=()->{if(!retaining()&&promotedByUs){Service s=service.get();if(s!=null){try{internal=true;s.stopForeground(Service.STOP_FOREGROUND_DETACH);}catch(Throwable e){HostRuntime.log("HOST_FGS_RELEASE_FAILED",e.getClass().getSimpleName());}finally{internal=false;promotedByUs=false;}}}};
    private HostForegroundPlayback(){}
    static boolean isHostService(Object value){return value instanceof Service&&SERVICE.equals(value.getClass().getName());}
    static void initialize(Application app){app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks(){
        public void onActivityPrePaused(Activity a){if(retaining())ensure();}
        public void onActivityResumed(Activity a){synchronized(visible){visible.add(a);}HostRuntime.log("HOST_VISIBILITY","foreground=true usbPlaying="+nativePlaying);if(retaining())main.post(HostForegroundPlayback::ensure);}
        public void onActivityPaused(Activity a){HostRuntime.log("HOST_VISIBILITY","foreground="+visible()+" usbPlaying="+nativePlaying+" serviceForeground="+foreground());if(retaining())main.post(HostForegroundPlayback::ensure);}
        public void onActivityDestroyed(Activity a){synchronized(visible){visible.remove(a);}}
        public void onActivityCreated(Activity a,Bundle b){}public void onActivityStarted(Activity a){synchronized(visible){visible.add(a);}}public void onActivityStopped(Activity a){synchronized(visible){visible.remove(a);}}public void onActivitySaveInstanceState(Activity a,Bundle b){}
    });}
    static boolean visible(){synchronized(visible){return !visible.isEmpty();}}
    /** True only for a still-owned USB playback intent, never mere app launch. */
    static boolean userPlaybackIntent(){return playIntent&&nativePlaying;}
    static boolean foreground(){Service s=service.get();try{return s!=null&&(s.getForegroundServiceType()&ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)!=0;}catch(Throwable e){return false;}}
    static boolean retaining(){return playIntent&&!PlaybackSafety.blocked()&&(nativePlaying||(leaseOwned&&SystemClock.elapsedRealtime()<bufferingUntil)||SystemClock.elapsedRealtime()<preparingUntil);}
    static void created(Service s){if(!isHostService(s))return;service=new WeakReference<>(s);HostRuntime.log("HOST_FGS_SERVICE_CREATED","actual Apple MediaPlaybackService");if(retaining())main.post(HostForegroundPlayback::ensure);}
    static void destroyed(Service s){if(service.get()!=s)return;HostRuntime.log("HOST_FGS_SERVICE_DESTROYED","nativePlaying="+nativePlaying+" playIntent="+playIntent);service=new WeakReference<>(null);notification=null;promotedByUs=false;}
    static void observedForeground(Service s,int id,Notification n){if(!isHostService(s))return;service=new WeakReference<>(s);if(n!=null){notification=n;notificationId=id;}if(!internal)promotedByUs=false;HostRuntime.log("HOST_FGS_STARTED","notification="+id+" mediaPlayback="+foreground()+" appVisible="+visible());}
    static boolean beforeStopForeground(Service s){
        if(internal||!isHostService(s))return false;
        HostRuntime.log("HOST_FGS_STOP_REQUEST","retain="+retaining()+" appVisible="+visible()+" nativePlaying="+nativePlaying+" playIntent="+playIntent);
        // Important: playIntent=false is set before the actual sink pause. Calls/user stop/focus loss still win.
        return retaining();
    }
    static void userTaskRemoved(){playIntent=false;bufferingUntil=0;main.post(settle);HostRuntime.log("HOST_TASK_REMOVED","respect host task-removal policy; no auto resume");}
    static void prepareForPlayback(){if(!LiveRouteState.get().usb||PlaybackSafety.blocked())return;playIntent=true;preparingUntil=SystemClock.elapsedRealtime()+15000;main.removeCallbacks(settle);main.postDelayed(settle,15100);main.post(HostForegroundPlayback::ensure);HostRuntime.log("HOST_FGS_PREPARE","user requested USB playback; establish service while visible before first PCM");}
    static void playerIntent(boolean playing){playIntent=playing;if(!playing){bufferingUntil=0;preparingUntil=0;main.removeCallbacks(settle);main.postDelayed(settle,1200);}else if(LiveRouteState.get().usb)prepareForPlayback();else if(nativePlaying)main.post(HostForegroundPlayback::ensure);}
    static void leaseState(boolean owned){leaseOwned=owned;if(!owned){bufferingUntil=0;preparingUntil=0;nativePlaying=false;main.removeCallbacks(settle);main.postDelayed(settle,1200);}}
    static void nativeState(boolean playing){boolean previous=nativePlaying;nativePlaying=playing;main.removeCallbacks(settle);
        if(playing){bufferingUntil=0;preparingUntil=0;main.post(HostForegroundPlayback::ensure);}
        else {if(previous&&leaseOwned&&playIntent){bufferingUntil=SystemClock.elapsedRealtime()+120000;HostRuntime.log("HOST_FGS_BUFFERING_GRACE","user play intent retained; maximum 120s; focus loss/user pause overrides");main.postDelayed(settle,120100);}else main.postDelayed(settle,1200);}}

    static void monitor(){if(retaining()&&!foreground())main.post(HostForegroundPlayback::ensure);}
    static Bundle snapshot(){Bundle b=new Bundle();b.putBoolean("visible",visible());b.putBoolean("serviceCreated",service.get()!=null);b.putBoolean("foreground",foreground());b.putBoolean("nativePlaying",nativePlaying);b.putBoolean("playIntent",playIntent);b.putBoolean("retaining",retaining());b.putBoolean("preparing",SystemClock.elapsedRealtime()<preparingUntil);b.putString("lastError",lastError);return b;}
    private static void ensure(){
        if(!retaining())return;Service s=service.get();if(s==null){
            Context c=HostRuntime.context;long now=SystemClock.elapsedRealtime();if(c!=null&&visible()&&now-lastStartRequest>3000){lastStartRequest=now;try{c.startForegroundService(new Intent().setComponent(new ComponentName(c,SERVICE)));HostRuntime.log("HOST_FGS_START_REQUESTED","visible user playback intent; waiting for actual service.onCreate");}catch(Throwable error){lastError=error.getClass().getSimpleName();HostRuntime.log("HOST_FGS_START_FAILED",lastError+": "+error.getMessage());}}
            return;
        }
        if(foreground())return;long now=SystemClock.elapsedRealtime();if(now-lastAttempt<3000)return;lastAttempt=now;
        try{
            if(notification==null){NotificationManager manager=(NotificationManager)s.getSystemService(Context.NOTIFICATION_SERVICE);for(android.service.notification.StatusBarNotification n:manager.getActiveNotifications())if(n.getNotification().extras!=null&&n.getNotification().extras.containsKey(Notification.EXTRA_MEDIA_SESSION)){notification=n.getNotification();notificationId=n.getId();break;}}
            Notification n=notification;
            if(n==null){
                String channel="amhifi_usb_playback";NotificationManager manager=(NotificationManager)s.getSystemService(Context.NOTIFICATION_SERVICE);
                manager.createNotificationChannel(new NotificationChannel(channel,"USB 音乐播放",NotificationManager.IMPORTANCE_LOW));
                Intent open=s.getPackageManager().getLaunchIntentForPackage(s.getPackageName());
                Intent stop=new Intent("com.apple.android.music.playback.service.ACTION_STOP").setComponent(new ComponentName(s,SERVICE));
                PendingIntent stopAction=PendingIntent.getService(s,47103,stop,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
                Notification.Builder builder=new Notification.Builder(s,channel).setSmallIcon(s.getApplicationInfo().icon!=0?s.getApplicationInfo().icon:android.R.drawable.ic_media_play).setContentTitle("Apple Music · USB 输出").setContentText("USB 独占播放正在进行").setCategory(Notification.CATEGORY_TRANSPORT).setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"停止",stopAction).build());
                if(open!=null)builder.setContentIntent(PendingIntent.getActivity(s,47104,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
                n=builder.build();
            }
            // Use the host-declared service and mediaPlayback type, while user-initiated output is active.
            if(visible())s.startForegroundService(new Intent().setComponent(new ComponentName(s,SERVICE)));
            internal=true;try{s.startForeground(notificationId,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);promotedByUs=true;}finally{internal=false;}
            lastError="";HostRuntime.log("HOST_FGS_RETAINED","real USB output; original Apple service/notification; mediaPlayback=true appVisible="+visible());
        }catch(Throwable error){lastError=error.getClass().getSimpleName();HostRuntime.log("HOST_FGS_ENSURE_FAILED",error.getClass().getSimpleName()+": "+error.getMessage()+" appVisible="+visible());}
    }
}
