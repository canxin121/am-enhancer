package cn.cxits.amenhancer;
import android.app.Application;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicBoolean;

/** Per-host-process client. The broker is the shared authority across activity and playback processes. */
final class UsbVolumeController {
    interface Output {void applyUsbUserLevel(int level);}
    private static final HandlerThread thread=new HandlerThread("AMEnhancer-volume");
    static{thread.start();}
    private static final Handler worker=new Handler(thread.getLooper());
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final AtomicBoolean initialized=new AtomicBoolean();
    private static volatile Context context;
    private static volatile Bundle current=new Bundle();
    private static volatile int providerUid=-1;
    private static volatile boolean systemVolumeOnly;private static volatile long stoppedRevision=-1,requestedUsbRevision=-1,stoppedConnection=-1,stoppedEpoch=-1;
    private static boolean subscribed;private static long lastSubscribeAt;private static long subscribedEpoch;
    private static volatile WeakReference<Output> output=new WeakReference<>(null);
    private static volatile int outputLevel=UsbVolumeScale.DEFAULT;
    private static int wantedAbsolute=-1;private static boolean absoluteQueued;private static long wantedConnection,wantedEpoch;
    private static final Binder observer=new Binder(){
        protected boolean onTransact(int code,Parcel data,Parcel reply,int flags){
            if(code!=UsbVolumeBroker.TRANSACTION||Binder.getCallingUid()!=providerUid)return false;
            data.enforceInterface(UsbVolumeBroker.DESCRIPTOR);Bundle b=data.readBundle(UsbVolumeController.class.getClassLoader());
            if(b!=null)worker.post(()->apply(b));return true;
        }
    };
    private UsbVolumeController(){}
    static void initialize(Context c,Application application){
        context=c.getApplicationContext()==null?c:c.getApplicationContext();
        if(initialized.compareAndSet(false,true)){
            if(application!=null)application.registerActivityLifecycleCallbacks(UsbVolumeHud.lifecycle());
            worker.post(UsbVolumeController::subscribe);
        }
    }
    private static void subscribe(){
        if(context==null)return;lastSubscribeAt=SystemClock.elapsedRealtime();
        try{providerUid=context.getPackageManager().getPackageUid("cn.cxits.amenhancer",0);Bundle b=new Bundle();b.putBinder("observer",observer);Bundle value=ModuleAccess.call(context,"volumeSubscribe",b);subscribed=true;subscribedEpoch=value.getLong("serverEpoch");apply(value);}
        catch(Throwable e){subscribed=false;HostRuntime.log("USB_VOLUME_SUBSCRIBE_FAILED",e.getClass().getSimpleName());}
    }
    static void acceptSnapshot(Bundle b){if(b!=null)worker.post(()->apply(b));}
    static synchronized void onConfig(Bundle b){if(b==null)return;if("usb".equals(b.getString("mode"))&&b.getBoolean("armed")&&b.getLong("revision",-1)>stoppedRevision)requestedUsbRevision=b.getLong("revision");Bundle volume=b.getBundle("usbVolume");if(volume!=null)worker.post(()->{if((!subscribed||subscribedEpoch!=volume.getLong("serverEpoch"))&&SystemClock.elapsedRealtime()-lastSubscribeAt>=1000)subscribe();apply(volume);});}
    static synchronized void restoreSystemVolume(long revision){systemVolumeOnly=true;stoppedConnection=current.getLong("connection",-1);stoppedEpoch=current.getLong("serverEpoch",-1);stoppedRevision=Math.max(stoppedRevision,revision);Bundle local=new Bundle(current);local.putBoolean("ready",false);local.putString("origin","explicit_usb_stop");current=local;output=new WeakReference<>(null);main.post(()->{UsbVolumeSessions.restoreAllLocal();UsbVolumeHud.dismiss();UsbVolumeKeys.clear();});}
    static boolean available(){return !systemVolumeOnly&&current.getBoolean("ready",false)&&!PlaybackSafety.blocked();}
    static int level(){return UsbVolumeScale.clamp(current.getInt("level",UsbVolumeScale.DEFAULT));}
    static float userGain(){return UsbVolumeScale.gain(level());}
    static Bundle state(){return new Bundle(current);}
    /** Called before the first native output write, with a broker-issued level. */
    static void attach(Output target,Bundle snapshot){
        if(snapshot==null)throw new IllegalStateException("USB volume state missing");
        output=new WeakReference<>(target);outputLevel=UsbVolumeScale.clamp(snapshot.getInt("level",UsbVolumeScale.DEFAULT));target.applyUsbUserLevel(outputLevel);
        worker.post(()->{apply(snapshot);subscribe();});
    }
    static void detach(Output target){if(output.get()==target)output=new WeakReference<>(null);}
    private static synchronized void apply(Bundle b){
        Bundle old=current;long epoch=b.getLong("serverEpoch"),seq=b.getLong("sequence");
        if(epoch==old.getLong("serverEpoch")&&seq<old.getLong("sequence"))return;
        boolean changed=epoch!=old.getLong("serverEpoch")||seq!=old.getLong("sequence")||old.isEmpty();
        if(systemVolumeOnly&&b.getBoolean("ready")&&requestedUsbRevision>stoppedRevision&&(b.getLong("serverEpoch")!=stoppedEpoch||b.getLong("connection")>stoppedConnection))systemVolumeOnly=false;
        current=new Bundle(b);if(systemVolumeOnly)current.putBoolean("ready",false);Output sink=output.get();int next=level();
        if(sink!=null&&!systemVolumeOnly&&b.getBoolean("ready")&&(next!=outputLevel||changed)){outputLevel=next;try{sink.applyUsbUserLevel(next);}catch(Throwable e){PlaybackSafety.trip("usb_volume_apply",e,"level="+next);}}
        main.post(()->{UsbVolumeSessions.synchronize();UsbVolumeHud.stateChanged(changed,b.getString("origin",""));});
    }
    static void adjust(int direction,String source){if(!available())return;Bundle b=new Bundle();b.putString("action","adjust");b.putInt("direction",direction);b.putString("origin",source);b.putLong("connection",current.getLong("connection"));b.putLong("serverEpoch",current.getLong("serverEpoch"));worker.post(()->command(b));}
    static synchronized void setLevel(int level,String source){
        if(!available())return;wantedAbsolute=UsbVolumeScale.clamp(level);wantedConnection=current.getLong("connection");wantedEpoch=current.getLong("serverEpoch");
        if(absoluteQueued)return;absoluteQueued=true;
        worker.postDelayed(()->{int wanted;long connection,epoch;synchronized(UsbVolumeController.class){wanted=wantedAbsolute;connection=wantedConnection;epoch=wantedEpoch;absoluteQueued=false;}Bundle b=new Bundle();b.putString("action","set");b.putInt("level",wanted);b.putLong("connection",connection);b.putLong("serverEpoch",epoch);b.putString("origin",source);command(b);},30);
    }
    private static void command(Bundle command){
        if(!available()||context==null)return;
        try{android.media.AudioManager am=(android.media.AudioManager)context.getSystemService(Context.AUDIO_SERVICE);if(am!=null&&am.getMode()!=android.media.AudioManager.MODE_NORMAL){HostRuntime.log("USB_VOLUME_CALL_GUARD","call/communication volume left to system");return;}Bundle reply=context.getContentResolver().call(ConfigProvider.URI,"volumeCommand",null,command);if(reply!=null)apply(reply);}
        catch(Throwable e){HostRuntime.log("USB_VOLUME_COMMAND_FAILED",e.getClass().getSimpleName()+": "+e.getMessage());subscribe();}
    }
    static void show(){main.post(UsbVolumeHud::show);}
}
