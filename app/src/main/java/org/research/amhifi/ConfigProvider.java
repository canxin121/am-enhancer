package org.research.amhifi;

import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.hardware.usb.*;
import android.net.Uri;
import android.os.*;
import java.security.MessageDigest;
import java.util.*;

/** Small, authenticated control plane. No audio crosses Binder or is stored by this provider. */
public final class ConfigProvider extends ContentProvider {
    static final String HOST=HostApp.PACKAGE, AUTH="org.research.amhifi.config";
    static final Uri URI=Uri.parse("content://"+AUTH+"/control");
    private UsbManager usb;
    private UsbDeviceConnection connection;
    private ParcelFileDescriptor exportedFd;
    private IBinder owner;
    private IBinder.DeathRecipient death;
    private String lease="", status="未连接 Apple Music";
    private long statusAt;
    private Bundle lastAudio=Bundle.EMPTY,lastProcessing=Bundle.EMPTY;private long audioAt,lastAudioLogAt;
    private DiagnosticLog logs;
    private UsbVolumeBroker usbVolume;
    private RuntimeIdentityStore runtimeIdentity;
    private SharedPreferences.OnSharedPreferenceChangeListener configListener;
    private boolean hookObserved,sinkObserved;
    private int ownerUid=-1;
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("hifi_v2",Context.MODE_PRIVATE);}
    public boolean onCreate(){
        usb=(UsbManager)getContext().getSystemService(Context.USB_SERVICE);
        logs=DiagnosticLog.get(getContext());usbVolume=new UsbVolumeBroker(getContext(),logs);runtimeIdentity=new RuntimeIdentityStore(getContext(),logs);
        SharedPreferences migration=prefs(getContext());
        if(migration.getInt("configuredBuild",0)!=Compatibility.MODULE_VERSION_CODE){
            logs.record("MODULE_UPGRADE","from="+migration.getInt("configuredBuild",0)+" to="+Compatibility.MODULE_VERSION_CODE+" prior_fault="+migration.getString("faultDetail",""),"I","module",android.os.Process.myUid(),android.os.Process.myPid());
            // An updated output adapter must never inherit an armed full-scale session silently.
            migration.edit().putInt("configuredBuild",Compatibility.MODULE_VERSION_CODE).putString("mode","off")
                .putBoolean("armed",false).putBoolean("hardwareConfirmed",false)
                .putBoolean("compatibleOptIn",false).putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").remove("faultAt").putLong("revision",migration.getLong("revision",0)+1)
                .remove("pendingNonce").remove("pendingDevice").remove("pendingAt").remove("pendingHardwareConfirmed").apply();
        }

        if(migration.getInt("hostSettingsSchema",0)<1){
            migration.edit().putInt("hostSettingsSchema",1).putString("mode","off").putBoolean("armed",false).putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").remove("faultAt").putLong("revision",migration.getLong("revision",0)+1).commit();
            logs.record("HOST_SETTINGS_MIGRATION","settings moved into Apple Music; previous output safely disarmed; public version pinned 0.1.0","I","module",android.os.Process.myUid(),android.os.Process.myPid());
        }
        configListener=(preferences,key)->{if("revision".equals(key)||"armed".equals(key)||"mode".equals(key)||"faultBlocking".equals(key))getContext().getContentResolver().notifyChange(URI,null);};
        prefs(getContext()).registerOnSharedPreferenceChangeListener(configListener);
        BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
            UsbDevice d=i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if(d!=null&&d.getDeviceName().equals(prefs(c).getString("device",""))){
                prefs(c).edit().putBoolean("armed",false).apply();
                synchronized(ConfigProvider.this){stopOwner("USB detached; re-arm required");}
            }
        }};
        IntentFilter f=new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if(Build.VERSION.SDK_INT>=33)getContext().registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED);else getContext().registerReceiver(receiver,f);
        return true;
    }
    static String digest(byte[] bytes){try{byte[] h=MessageDigest.getInstance("SHA-256").digest(bytes);StringBuilder s=new StringBuilder();for(byte b:h)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}catch(Exception e){throw new IllegalStateException(e);}}
    private void authorize(){
        int uid=Binder.getCallingUid();if(uid==android.os.Process.myUid())return;
        if(HostApp.ownsCallingUid(getContext(),uid))return;
        throw new SecurityException("Only the module UI and the installed com.apple.android.music UID may access this provider");
    }
    private Bundle settings(){
        SharedPreferences p=prefs(getContext());Bundle b=new Bundle();
        b.putString("mode",p.getString("mode","off"));b.putBoolean("armed",p.getBoolean("armed",false));
        b.putBoolean("hardwareConfirmed",p.getBoolean("hardwareConfirmed",false));
        b.putBoolean("compatibleOptIn",p.getBoolean("compatibleOptIn",false));
        b.putString("device",p.getString("device",""));b.putString("identity",p.getString("identity",""));
        b.putLong("revision",p.getLong("revision",0));
        boolean fault=p.getBoolean("faultBlocking",false);b.putBoolean("faultBlocking",fault);
        b.putString("faultStage",p.getString("faultStage",""));b.putString("faultSummary",p.getString("faultSummary",""));b.putString("faultDetail",p.getString("faultDetail",""));b.putLong("faultAt",p.getLong("faultAt",0));
        b.putString("status",fault?p.getString("faultSummary","")+"\n"+p.getString("faultDetail",""):status);b.putLong("statusAgeMs",SystemClock.elapsedRealtime()-statusAt);
        b.putBundle("runtime",runtimeIdentity.snapshot());
        b.putInt("api",Build.VERSION.SDK_INT);b.putString("hostSignaturePolicy","not_pinned");
        try{PackageInfo app=HostApp.requireInstalled(getContext());b.putBoolean("appleInstalled",true);b.putString("appleVersion",app.versionName);b.putLong("appleCode",app.getLongVersionCode());b.putString("versionMatchBasis",Compatibility.matchBasis(app.versionName,app.getLongVersionCode()));}
        catch(IllegalStateException e){b.putBoolean("appleInstalled",false);b.putString("appleLookupError",e.getMessage());}
        b.putBundle("processing",new Bundle(lastProcessing));Bundle logStats=logs.stats();b.putLong("logsBytes",logStats.getLong("bytes"));b.putLong("logsDropped",logStats.getLong("dropped"));b.putLong("logsWriteErrors",logStats.getLong("writeErrors"));b.putString("logSession",logStats.getString("session",""));b.putLong("detailedUntil",p.getLong("detailedUntil",0));
        b.putBundle("audio",new Bundle(lastAudio));b.putLong("audioAgeMs",audioAt==0?Long.MAX_VALUE:SystemClock.elapsedRealtime()-audioAt);
        b.putBundle("usbVolume",usbVolume.snapshot());
        b.putBoolean("hookObserved",hookObserved);b.putBoolean("sinkObserved",sinkObserved);b.putBoolean("leased",owner!=null);if(Binder.getCallingUid()==ownerUid)b.putString("lease",lease);return b;
    }
    private void drop(){
        if(owner!=null&&death!=null)try{owner.unlinkToDeath(death,0);}catch(Exception ignored){}
        usbVolume.disconnected();
        owner=null;death=null;lease="";ownerUid=-1;lastAudio=Bundle.EMPTY;audioAt=0;
        if(exportedFd!=null){try{exportedFd.close();}catch(Exception ignored){}exportedFd=null;}
        if(connection!=null){connection.close();connection=null;}
    }
    private void stopOwner(String reason){
        logs.record("USB_STOP",reason,"I","module",android.os.Process.myUid(),android.os.Process.myPid());
        status=reason;statusAt=SystemClock.elapsedRealtime();
        if(owner!=null){Parcel data=Parcel.obtain();try{data.writeInterfaceToken("org.research.amhifi.Lease");data.writeString(reason);data.writeLong(prefs(getContext()).getLong("revision",0));owner.transact(IBinder.FIRST_CALL_TRANSACTION,data,null,IBinder.FLAG_ONEWAY);}catch(Exception ignored){}finally{data.recycle();}}
        drop();
    }
    public synchronized Bundle call(String method,String arg,Bundle extras){
        authorize();Context c=getContext();int caller=Binder.getCallingUid();
        if("read".equals(method))return settings();
        if("runtimeHello".equals(method)){runtimeIdentity.hello(caller,Binder.getCallingPid(),extras);Bundle result=settings();result.putBoolean("runtimeMatches",runtimeIdentity.current(Binder.getCallingPid()));return result;}

        if("hostSettings".equals(method)){
            // authorize() above already scopes this to module/installed Apple UID. Never use a caller-supplied package.
            if(extras!=null&&"prepareUsb".equals(extras.getString("op"))&&caller!=android.os.Process.myUid())runtimeIdentity.requireCurrent(caller,Binder.getCallingPid());
            long identity=Binder.clearCallingIdentity();try{return HostSettingsService.dispatch(this,c,extras);}finally{Binder.restoreCallingIdentity(identity);}
        }

        if("volumeSubscribe".equals(method)){if(extras==null)throw new IllegalArgumentException("Observer missing");return usbVolume.subscribe(extras.getBinder("observer"));}
        if("volumeUnsubscribe".equals(method)){if(extras!=null)usbVolume.unsubscribe(extras.getBinder("observer"));return Bundle.EMPTY;}
        if("volumeReady".equals(method)){
            if(caller!=ownerUid||owner==null||extras==null||!lease.equals(extras.getString("lease")))throw new SecurityException("Only the active USB output may mark volume ready");
            return usbVolume.ready();
        }
        if("volumeCommand".equals(method)){
            if(owner==null||caller!=ownerUid||prefs(c).getBoolean("faultBlocking",false)||!prefs(c).getBoolean("armed",false))throw new SecurityException("USB volume requires the active host UID and authorized output");
            return usbVolume.command(extras);
        }

        if("events".equals(method)){
            ArrayList<Bundle> batch=extras==null?null:extras.getParcelableArrayList("events");
            if(batch==null||batch.size()>32)throw new IllegalArgumentException("Expected at most 32 diagnostic events");
            for(Bundle event:batch)if(event!=null){if(caller!=android.os.Process.myUid())runtimeIdentity.noteLegacy(caller,Binder.getCallingPid(),event.getString("event","UNKNOWN"),event.getString("detail",""));logs.record(event.getString("event","UNKNOWN"),"origin_elapsed_ms="+event.getLong("hostElapsed",-1)+" "+event.getString("detail",""),event.getString("level","I"),caller==android.os.Process.myUid()?"module":"host",caller,Binder.getCallingPid());}
            return Bundle.EMPTY;
        }
        if("diagnosticOptions".equals(method)||"diagnosticClear".equals(method)||"diagnosticTail".equals(method)){
            if(caller!=android.os.Process.myUid())throw new SecurityException("UI only: diagnostic history and exports");
            try{
                if("diagnosticOptions".equals(method)){
                    boolean detailed=extras!=null&&extras.getBoolean("detailed",false);prefs(c).edit().putLong("detailedUntil",detailed?System.currentTimeMillis()+15*60*1000:0).commit();
                    logs.record("LOG_OPTIONS","detailed="+detailed+" auto_expiry_minutes=15","I","module",caller,Binder.getCallingPid());
                }else if("diagnosticClear".equals(method))logs.clear();
                else{Bundle result=new Bundle();result.putString("tail",logs.tail());result.putBundle("stats",logs.stats());return result;}
                return settings();
            }catch(java.io.IOException e){throw new IllegalStateException("Diagnostic operation failed: "+e.getMessage(),e);}
        }
        if("processing".equals(method)){
            if(extras==null)throw new IllegalArgumentException("Missing processing state");float requested=extras.getFloat("requestedGain",1f),applied=extras.getFloat("appliedGain",1f);
            if(!Float.isFinite(requested)||requested<0||!Float.isFinite(applied)||applied<0||applied>1)throw new IllegalArgumentException("Invalid processing gain");
            Bundle p=new Bundle();p.putBoolean("soundCheck",extras.getBoolean("soundCheck"));p.putFloat("requestedGain",requested);p.putFloat("appliedGain",applied);p.putBoolean("gainCapped",requested>applied);p.putBoolean("outputBitPerfectClaim",false);p.putLong("updatedMs",SystemClock.elapsedRealtime());lastProcessing=p;
            return Bundle.EMPTY;
        }

        if("stop".equals(method)){
            if(caller!=android.os.Process.myUid())throw new SecurityException("UI only");
            synchronized(ConnectionActions.CONFIG_LOCK){prefs(c).edit().remove("pendingNonce").remove("pendingDevice").remove("pendingAt").remove("pendingHardwareConfirmed").putString("mode","off").putBoolean("armed",false).putBoolean("hardwareConfirmed",false).putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").remove("faultAt").putLong("revision",prefs(c).getLong("revision",0)+1).commit();}stopOwner("USER_ROUTE_STOP");status="USB 已关闭，跟随系统输出";return settings();
        }
        if("fault".equals(method)){
            if(extras==null)throw new IllegalArgumentException("Missing output-fault detail");
            SharedPreferences p=prefs(c);
            if("off".equals(p.getString("mode","off"))){logs.record("DISABLED_USB_FAULT_IGNORED","late output error cannot relock normal playback","I","module",caller,Binder.getCallingPid());return settings();}
            if(extras.containsKey("expectedRevision")&&extras.getLong("expectedRevision")!=p.getLong("revision",0)){
                logs.record("STALE_OUTPUT_FAULT_IGNORED","failedRevision="+extras.getLong("expectedRevision")+" currentRevision="+p.getLong("revision",0)+" new user configuration retained","I","module",caller,Binder.getCallingPid());return settings();
            }
            if(!p.getBoolean("faultBlocking",false)){
                String stage=LogPrivacy.event(extras.getString("stage","output")),summary=LogPrivacy.clean(extras.getString("summary","USB 输出已暂停"),500),detail=LogPrivacy.clean(extras.getString("detail",""),6000);
                if(!p.edit().putBoolean("faultBlocking",true).putBoolean("armed",false).putString("faultStage",stage).putString("faultSummary",summary).putString("faultDetail",detail).putLong("faultAt",System.currentTimeMillis()).putLong("revision",p.getLong("revision",0)+1).commit())android.util.Log.e("AMHiFi","FAULT_PERSIST_DISK_FAILED");
                logs.critical("FIRST_OUTPUT_FAILURE","stage="+stage+"\n"+summary+"\n"+detail+"\nprocessing="+lastProcessing+"\naudio="+lastAudio,caller==android.os.Process.myUid()?"module":"host",caller,Binder.getCallingPid());
                stopOwner(summary);
            }
            return settings();
        }
        if("audio".equals(method)){
            if(extras==null||caller!=ownerUid||!lease.equals(extras.getString("lease")))throw new SecurityException("Audio counters require the active USB lease");
            if(!prefs(c).getBoolean("faultBlocking",false)){
                Bundle a=new Bundle();for(String key:new String[]{"accepted","completed","delta","queued","signalFrames","silenceFrames","peakPpm","sourceRate","sourceBits","outputRate","outputBits","outputSlotBytes"})a.putLong(key,extras.getLong(key));
                a.putBoolean("playing",extras.getBoolean("playing"));a.putBoolean("running",extras.getBoolean("running"));a.putFloat("gain",extras.getFloat("gain",1f));
                a.putString("gainMode",FailureLatch.clip(extras.getString("gainMode",""),40));a.putString("hardwareState",FailureLatch.clip(extras.getString("hardwareState",""),1500));
                lastAudio=a;audioAt=SystemClock.elapsedRealtime();
                long interval=prefs(c).getLong("detailedUntil",0)>System.currentTimeMillis()?1000:10000;
                if(lastAudioLogAt==0||audioAt-lastAudioLogAt>=interval){lastAudioLogAt=audioAt;logs.record("AUDIO_COUNTERS",a.toString()+" processing="+lastProcessing,"D",caller==android.os.Process.myUid()?"module":"host",caller,Binder.getCallingPid());}
                status=FailureLatch.clip(extras.getString("status",""),4096);statusAt=audioAt;
            }
            return Bundle.EMPTY;
        }
        if("report".equals(method)){
            String text=extras==null?null:extras.getString("status");
            if(text!=null&&!prefs(c).getBoolean("faultBlocking",false)){if(text.startsWith("模块已加载"))hookObserved=true;if(text.startsWith("已替换 Apple"))sinkObserved=true;status=text.substring(0,Math.min(text.length(),4096));statusAt=SystemClock.elapsedRealtime();}return Bundle.EMPTY;
        }
        if("release".equals(method)){
            if(caller==ownerUid&&extras!=null&&lease.equals(extras.getString("lease")))drop();return Bundle.EMPTY;
        }
        if(!"acquire".equals(method))throw new IllegalArgumentException("Unknown method");
        SharedPreferences p=prefs(c);
        if(p.getBoolean("faultBlocking",false))throw new IllegalStateException("USB output is latched after a fault; confirm and reconnect the DAC to recover");
        if(!"usb".equals(p.getString("mode","off"))||!p.getBoolean("armed",false)||!p.getBoolean("hardwareConfirmed",false))throw new SecurityException("USB output not armed");
        HostApp.requireCompatible(c,p.getBoolean("compatibleOptIn",false));
        if(caller!=android.os.Process.myUid())runtimeIdentity.requireCurrent(caller,Binder.getCallingPid());
        if(extras==null||extras.getBinder("client")==null)throw new IllegalArgumentException("Missing death token");
        if(owner!=null)throw new IllegalStateException("Another renderer/process already owns the DAC; crossfade is not supported");
        UsbDevice d=usb.getDeviceList().get(p.getString("device",""));
        if(d==null||!usb.hasPermission(d))throw new SecurityException("Selected USB device absent or permission expired");
        UsbDeviceConnection con=usb.openDevice(d);if(con==null)throw new IllegalStateException("Cannot open USB device");
        if(!digest(con.getRawDescriptors()).equals(p.getString("identity",""))){con.close();throw new SecurityException("USB identity changed; select and confirm the DAC again");}
        logs.record("USB_LEASE_ACQUIRED","vid="+d.getVendorId()+" pid="+d.getProductId()+" caller_uid="+caller,"I","host",caller,Binder.getCallingPid());
        connection=con;owner=extras.getBinder("client");ownerUid=caller;lease=UUID.randomUUID().toString();usbVolume.opened();final IBinder token=owner;
        death=()->{synchronized(ConfigProvider.this){if(owner==token)drop();}};
        try{owner.linkToDeath(death,0);exportedFd=ParcelFileDescriptor.fromFd(con.getFileDescriptor());Bundle result=settings();result.putParcelable("fd",exportedFd);result.putString("lease",lease);result.putInt("providerUid",android.os.Process.myUid());return result;}
        catch(Exception e){drop();throw new IllegalStateException("USB lease creation failed",e);}
    }
    public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    public String getType(Uri u){return "vnd.android.cursor.item/vnd.amhifi.control";}
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
