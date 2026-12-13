package cn.cxits.amenhancer;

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
    static final String HOST=HostApp.PACKAGE, AUTH="cn.cxits.amenhancer.config";
    static final Uri URI=Uri.parse("content://"+AUTH+"/control");
    private UsbManager usb;
    private AutomaticUsb automatic;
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
        // Snapshot the user's OLD USB intent before any safe migration disarms the transient route.
        boolean priorUsbIntent="usb".equals(migration.getString("mode","off"))||migration.getBoolean("armed",false);
        boolean priorSafetyApproval=migration.getBoolean("autoSafetyApproved",migration.getBoolean("hardwareConfirmed",false));
        if(migration.getInt("configuredBuild",0)!=Compatibility.MODULE_VERSION_CODE){
            logs.record("MODULE_UPGRADE","from="+migration.getInt("configuredBuild",0)+" to="+Compatibility.MODULE_VERSION_CODE+" prior_fault="+migration.getString("faultDetail",""),"I","module",android.os.Process.myUid(),android.os.Process.myPid());
            // An updated output adapter must never inherit an armed full-scale session silently.
            migration.edit().putInt("configuredBuild",Compatibility.MODULE_VERSION_CODE).putString("mode","off")
                .putBoolean("armed",false).putBoolean("hardwareConfirmed",false)
                .putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").remove("faultAt").putLong("revision",migration.getLong("revision",0)+1)
                .remove("pendingNonce").remove("pendingDevice").remove("pendingUsbDeviceId").remove("pendingAt").remove("pendingHardwareConfirmed").apply();
        }

        if(migration.getInt("hostSettingsSchema",0)<1){
            migration.edit().putInt("hostSettingsSchema",1).putString("mode","off").putBoolean("armed",false).putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").remove("faultAt").putLong("revision",migration.getLong("revision",0)+1).commit();
            logs.record("HOST_SETTINGS_MIGRATION","settings moved into Apple Music; previous output safely disarmed; public version pinned 0.1.0","I","module",android.os.Process.myUid(),android.os.Process.myPid());
        }
        configListener=(preferences,key)->{if("revision".equals(key)||"armed".equals(key)||"mode".equals(key)||"faultBlocking".equals(key)||"usbAutoEnabled".equals(key)||ContentLanguagePreferences.REVISION.equals(key))getContext().getContentResolver().notifyChange(URI,null);};
        prefs(getContext()).registerOnSharedPreferenceChangeListener(configListener);
        if(!migration.contains("usbAutoEnabled")){migration.edit().putBoolean("usbAutoEnabled",priorUsbIntent).putBoolean("autoSafetyApproved",priorSafetyApproval).commit();logs.record("USB_AUTO_INTENT_MIGRATED","enabled="+priorUsbIntent+" transient route may be safely off after upgrade","I","module",android.os.Process.myUid(),android.os.Process.myPid());}
        if(migration.getInt("rendererHandoffSchema",0)<1){String detail=migration.getString("faultDetail","");SharedPreferences.Editor upgrade=migration.edit().putInt("rendererHandoffSchema",1);if(migration.getBoolean("faultBlocking",false)&&(detail.contains("Another renderer/process already owns the DAC")||detail.contains("USB detached; re-arm required"))){upgrade.putString("mode","off").putBoolean("armed",false).putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").remove("faultAt").putLong("revision",migration.getLong("revision",0)+1);logs.record("RECOVERABLE_USB_FAULT_MIGRATED","old renderer-contention/detach latch cleared; desired automatic policy retained","I","module",android.os.Process.myUid(),android.os.Process.myPid());}upgrade.commit();}
        // A disabled manifest component is enabled only for a user-approved automatic USB or launch intent.
        // The package-manager state survives module process death and wakes the provider on a later attach.
        try{UsbAttachLaunchPolicy.restoreSystemEligibility(getContext());UsbAttachLaunchPolicy.dropLegacyPreference(getContext());}
        catch(Throwable e){logs.record("USB_ATTACH_COMPONENT_SYNC_FAILED",e.getClass().getSimpleName()+": "+e.getMessage(),"W","module",android.os.Process.myUid(),android.os.Process.myPid());}
        automatic=new AutomaticUsb(this,getContext(),usb);
        BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){UsbDevice d=i.getParcelableExtra(UsbManager.EXTRA_DEVICE);if(d!=null)automatic.event(d,UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction()));}};
        IntentFilter f=new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        if(Build.VERSION.SDK_INT>=33)getContext().registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED);else getContext().registerReceiver(receiver,f);
        automatic.schedule(false);
        return true;
    }
    synchronized void requireCallerRuntimeCurrent(int caller,int pid){
        if(caller!=android.os.Process.myUid())runtimeIdentity.requireCurrent(caller,pid);
    }
    synchronized boolean outputProgressing(){return owner!=null&&lastAudio.getBoolean("running")&&lastAudio.getBoolean("playing")&&lastAudio.getLong("delta")>0&&SystemClock.elapsedRealtime()-audioAt<2500;}
    synchronized void presenceNote(String event,String detail){logs.record(event,detail,"I","module",android.os.Process.myUid(),android.os.Process.myPid());}
    private Bundle restoreLease(int caller,Bundle request){
        if(request==null||request.getBinder("client")==null)throw new IllegalArgumentException("Missing owner identity");
        SharedPreferences p=prefs(getContext());String requested=request.getString("lease","");if(requested.length()<8||requested.length()>80)throw new SecurityException("Invalid lease token");
        if(caller!=android.os.Process.myUid())runtimeIdentity.requireCurrent(caller,Binder.getCallingPid());
        if(owner!=null){if(caller==ownerUid&&owner.equals(request.getBinder("client"))&&lease.equals(requested))return settings();Bundle busy=settings();busy.putBoolean("leaseBusy",true);return busy;}
        if(!p.getBoolean("armed",false)||!"usb".equals(p.getString("mode","off"))||p.getBoolean("faultBlocking",false)||p.getLong("revision",0)!=request.getLong("revision",-1))return settings();
        UsbDevice device=usb.getDeviceList().get(p.getString("device",""));if(device==null||!usb.hasPermission(device))return settings();
        UsbDeviceConnection probe=usb.openDevice(device);if(probe==null)throw new IllegalStateException("Cannot verify live USB ownership");
        try{if(!digest(probe.getRawDescriptors()).equals(p.getString("identity","")))throw new SecurityException("USB identity changed");}finally{probe.close();}
        owner=request.getBinder("client");ownerUid=caller;lease=requested;final IBinder token=owner;death=()->{synchronized(ConfigProvider.this){if(owner==token)drop();}};
        try{owner.linkToDeath(death,0);}catch(RemoteException error){drop();throw new IllegalStateException("Playback owner died",error);}usbVolume.opened();
        logs.record("USB_LEASE_REBOUND","healthy native stream retained across control-plane restart","I","module",caller,Binder.getCallingPid());return settings();
    }
    void scanAutomatic(boolean retry){if(automatic!=null)automatic.schedule(retry);}
    synchronized void detachedAutomatically(String path){
        SharedPreferences p=prefs(getContext());if(!path.equals(p.getString("device","")))return;
        if(!p.getBoolean("armed",false)&&!"usb".equals(p.getString("mode","off"))&&lease.isEmpty())return;
        synchronized(ConnectionActions.CONFIG_LOCK){p.edit().putString("mode","off").putBoolean("armed",false).putBoolean("hardwareConfirmed",false).putBoolean("faultBlocking",false)
            .remove("faultStage").remove("faultSummary").remove("faultDetail").remove("faultAt")
            .remove("pendingNonce").remove("pendingDevice").remove("pendingUsbDeviceId").remove("pendingAt").remove("pendingHardwareConfirmed").remove("pendingAutomatic")
            .remove("deviceInstance").putString("autoUsbState",p.getBoolean("usbAutoEnabled",false)?"waiting":"off").putLong("lastUsbDetachRevision",p.getLong("revision",0)+1)
            .putLong("revision",p.getLong("revision",0)+1).commit();}
        stopOwner("USB_AUTO_DETACHED");status="DAC 已断开，已暂停并恢复系统输出";
        // Remain opted in; newly attached DACs or another already connected DAC can be selected.
        if(p.getBoolean("usbAutoEnabled",false))scanAutomatic(false);
        logs.record("AUTO_USB_DETACHED","policyRetained="+p.getBoolean("usbAutoEnabled",false)+" pause_then_restore=true","I","module",android.os.Process.myUid(),android.os.Process.myPid());
    }
    synchronized Bundle retryAutomatic(){
        SharedPreferences p=prefs(getContext());if(!p.getBoolean("usbAutoEnabled",false))return settings();
        if(p.getBoolean("faultBlocking",false)){synchronized(ConnectionActions.CONFIG_LOCK){p.edit().putString("mode","off").putBoolean("armed",false).putBoolean("hardwareConfirmed",false).putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").remove("faultAt").remove("pendingNonce").remove("pendingDevice").remove("pendingUsbDeviceId").remove("pendingAt").remove("pendingHardwareConfirmed").remove("pendingAutomatic").putString("autoUsbState","waiting").putLong("revision",p.getLong("revision",0)+1).commit();}stopOwner("USER_ROUTE_STOP");logs.record("AUTO_USB_USER_RETRY","desired switch stays enabled; explicit retry clears only prior session fault; no automatic playback","I","module",android.os.Process.myUid(),android.os.Process.myPid());}
        scanAutomatic(true);return settings();
    }
    synchronized Bundle configureOutput(Bundle command){
        OutputPreferences value=OutputPreferences.from(command);
        SharedPreferences p=prefs(getContext());OutputPreferences before=OutputPreferences.read(p);
        if(value.rate==before.rate&&value.bits==before.bits&&value.bufferMs==before.bufferMs)return settings();
        long generation=p.getLong("outputConfigRevision",0)+1;
        if(generation<=0)throw new IllegalStateException("Output configuration revision exhausted");
        SharedPreferences.Editor edit=p.edit();value.save(edit);
        if(!edit.putLong("outputConfigRevision",generation).commit())throw new IllegalStateException("Output preferences were not persisted");
        boolean active=owner!=null&&"usb".equals(p.getString("mode","off"))&&p.getBoolean("armed",false);
        logs.record("OUTPUT_PREFERENCES","rate="+value.rate+" preferredBits="+value.bits+" bufferMs="+value.bufferMs+" revision="+generation+" active="+active+" live_worker_handoff="+active,"I","module",android.os.Process.myUid(),android.os.Process.myPid());
        if(active){
            Parcel parcel=Parcel.obtain();
            try{parcel.writeInterfaceToken("cn.cxits.amenhancer.Lease");parcel.writeString("OUTPUT_PREFERENCES_CHANGED");parcel.writeLong(generation);
                if(!owner.transact(IBinder.FIRST_CALL_TRANSACTION,parcel,null,IBinder.FLAG_ONEWAY))
                    logs.record("OUTPUT_CHANGE_CALLBACK_UNAVAILABLE","revision="+generation+" monitor will retry","W","module",android.os.Process.myUid(),android.os.Process.myPid());
            }catch(Throwable error){logs.record("OUTPUT_CHANGE_CALLBACK_RETRY","revision="+generation+" "+error.getClass().getSimpleName()+"; monitor will retry","W","module",android.os.Process.myUid(),android.os.Process.myPid());}
            finally{parcel.recycle();}
        }
        Bundle response=settings();response.putBoolean("outputChangeQueued",active);
        return response;
    }
    synchronized Bundle configureAutomatic(Bundle command){
        SharedPreferences p=prefs(getContext());boolean enabled=command.getBoolean("enabled");
        if(!enabled)return call("stop",null,null);
        if(p.getBoolean("usbAutoEnabled",false)){UsbAttachLaunchPolicy.restoreSystemEligibility(getContext());scanAutomatic(true);return settings();}
        if(!p.getBoolean("autoSafetyApproved",false)&&!command.getBoolean("safetyConfirmed"))throw new SecurityException("请先确认从低音量开始");
        synchronized(ConnectionActions.CONFIG_LOCK){p.edit().putBoolean("usbAutoEnabled",true).putBoolean("autoSafetyApproved",true).putString("autoUsbState","waiting").putLong("revision",p.getLong("revision",0)+1).commit();}
        UsbAttachLaunchPolicy.restoreSystemEligibility(getContext());
        logs.record("AUTO_USB_POLICY","enabled=true presenceIndependent=true","I","module",android.os.Process.myUid(),android.os.Process.myPid());scanAutomatic(true);return settings();
    }
    static String digest(byte[] bytes){try{byte[] h=MessageDigest.getInstance("SHA-256").digest(bytes);StringBuilder s=new StringBuilder();for(byte b:h)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}catch(Exception e){throw new IllegalStateException(e);}}
    private void authorize(){
        int uid=Binder.getCallingUid();if(uid==android.os.Process.myUid())return;
        if(HostApp.ownsCallingUid(getContext(),uid))return;
        throw new SecurityException("Only the module UI and the installed com.apple.android.music UID may access this provider");
    }
    private Bundle settings(){
        SharedPreferences p=prefs(getContext());Bundle b=new Bundle();
        b.putBundle("outputPreferences",OutputPreferences.read(p).bundle());b.putLong("outputConfigRevision",p.getLong("outputConfigRevision",0));
        b.putBundle("contentLanguages",ContentLanguagePreferences.read(p));
        b.putBoolean("usbAutoEnabled",p.getBoolean("usbAutoEnabled",false));b.putBoolean("autoSafetyApproved",p.getBoolean("autoSafetyApproved",false));b.putString("autoUsbState",p.getString("autoUsbState","off"));
        b.putString("mode",p.getString("mode","off"));b.putBoolean("armed",p.getBoolean("armed",false));
        b.putBoolean("hardwareConfirmed",p.getBoolean("hardwareConfirmed",false));
        b.putString("device",p.getString("device",""));b.putString("identity",p.getString("identity",""));
        b.putLong("revision",p.getLong("revision",0));b.putLong("lastUsbDetachRevision",p.getLong("lastUsbDetachRevision",-1));
        boolean fault=p.getBoolean("faultBlocking",false);b.putBoolean("faultBlocking",fault);
        b.putString("faultStage",p.getString("faultStage",""));b.putString("faultSummary",p.getString("faultSummary",""));b.putString("faultDetail",p.getString("faultDetail",""));b.putLong("faultAt",p.getLong("faultAt",0));
        b.putString("status",fault?p.getString("faultSummary","")+"\n"+p.getString("faultDetail",""):status);b.putLong("statusAgeMs",SystemClock.elapsedRealtime()-statusAt);
        b.putBundle("runtime",runtimeIdentity.snapshot());
        b.putBoolean("patchedHost",HostApp.isPatchedHost(getContext()));
        b.putInt("api",Build.VERSION.SDK_INT);b.putString("hostSignaturePolicy","not_pinned");
        try{PackageInfo app=HostApp.requireInstalled(getContext());b.putBoolean("appleInstalled",true);b.putString("appleVersion",app.versionName);b.putLong("appleCode",app.getLongVersionCode());b.putString("versionMatchBasis",Compatibility.matchBasis(app.versionName,app.getLongVersionCode()));b.putString("compatibilityPolicy",Compatibility.supportPolicy(app.versionName,app.getLongVersionCode()));}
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
        if(owner!=null){Parcel data=Parcel.obtain();try{data.writeInterfaceToken("cn.cxits.amenhancer.Lease");data.writeString(reason);data.writeLong(prefs(getContext()).getLong("revision",0));owner.transact(IBinder.FIRST_CALL_TRANSACTION,data,null,IBinder.FLAG_ONEWAY);}catch(Exception ignored){}finally{data.recycle();}}
        drop();
    }
    @Override public Bundle call(String method,String arg,Bundle extras){
        if("contentDiagnostics".equals(method)){
            if(!ContentLanguageAdbDiagnostics.allowedCaller(Binder.getCallingUid(),android.os.Process.myUid()))
                throw new SecurityException("ADB shell diagnostics only");
            Bundle result=new Bundle();result.putBoolean("readOnly",true);result.putString("installedBuild",BuildStamp.ID);
            try{result.putString("events",logs.contentLanguageTail());result.putString("state","READY");}
            catch(java.io.IOException failure){result.putString("state","DIAGNOSTIC_READ_FAILED");}
            return result;
        }
        authorize();
        if("hostSettings".equals(method)&&extras!=null&&"checkUpdates".equals(extras.getString("op"))){
            long identity=Binder.clearCallingIdentity();
            try{return HostSettingsService.checkUpdates(getContext(),extras.getBoolean("force",true));}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        return authenticatedCall(method,arg,extras);
    }
    // The caller has been authenticated. Diagnostic I/O and update checks run outside this monitor.
    private synchronized Bundle authenticatedCall(String method,String arg,Bundle extras){
        Context c=getContext();int caller=Binder.getCallingUid();
        if("read".equals(method))return settings();
        if("resumeLease".equals(method))return restoreLease(caller,extras);
        if("transportMissing".equals(method)){if(caller==ownerUid&&extras!=null&&lease.equals(extras.getString("lease"))&&!usb.getDeviceList().containsKey(prefs(c).getString("device","")))detachedAutomatically(prefs(c).getString("device",""));return settings();}
        if("scanUsb".equals(method)){scanAutomatic(false);return settings();}
        if("usbAttached".equals(method)){
            if(caller!=android.os.Process.myUid())throw new SecurityException("USB attach retry must be requested by module's own system-launched Activity");
            if(prefs(c).getBoolean("usbAutoEnabled",false))scanAutomatic(true);
            return settings();
        }
        if("runtimeHello".equals(method)){scanAutomatic(false);runtimeIdentity.hello(caller,Binder.getCallingPid(),extras);Bundle result=settings();result.putBoolean("runtimeMatches",runtimeIdentity.current(Binder.getCallingPid()));return result;}

        if("hostSettings".equals(method)){
            // The caller is scoped to the module or installed Apple Music UID.
            if(extras!=null&&("prepareUsb".equals(extras.getString("op"))||("automaticUsb".equals(extras.getString("op"))&&extras.getBoolean("enabled")))&&caller!=android.os.Process.myUid())runtimeIdentity.requireCurrent(caller,Binder.getCallingPid());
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
            synchronized(ConnectionActions.CONFIG_LOCK){prefs(c).edit().remove("pendingNonce").remove("pendingDevice").remove("pendingUsbDeviceId").remove("pendingAt").remove("pendingHardwareConfirmed").putBoolean("usbAutoEnabled",false).putString("autoUsbState","off").remove("pendingAutomatic").putString("mode","off").putBoolean("armed",false).putBoolean("hardwareConfirmed",false).putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").remove("faultAt").putLong("revision",prefs(c).getLong("revision",0)+1).commit();}stopOwner("USER_ROUTE_STOP");status="USB 已关闭，跟随系统输出";return settings();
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
                if(!p.edit().putBoolean("faultBlocking",true).putBoolean("armed",false).putString("faultStage",stage).putString("faultSummary",summary).putString("faultDetail",detail).putLong("faultAt",System.currentTimeMillis()).putLong("revision",p.getLong("revision",0)+1).commit())android.util.Log.e("AMEnhancer","FAULT_PERSIST_DISK_FAILED");
                logs.critical("FIRST_OUTPUT_FAILURE","stage="+stage+"\n"+summary+"\n"+detail+"\nprocessing="+lastProcessing+"\naudio="+lastAudio,caller==android.os.Process.myUid()?"module":"host",caller,Binder.getCallingPid());
                stopOwner(summary);
            }
            return settings();
        }
        if("audio".equals(method)){
            if(extras==null||caller!=ownerUid||!lease.equals(extras.getString("lease")))throw new SecurityException("Audio counters require the active USB lease");
            if(!prefs(c).getBoolean("faultBlocking",false)){
                Bundle a=new Bundle();for(String key:new String[]{"accepted","completed","delta","queued","signalFrames","silenceFrames","peakPpm","sourceRate","sourceBits","outputRate","outputBits","outputSlotBytes","requestedOutputRate","outputConfigRevision"})a.putLong(key,extras.getLong(key));
                a.putBoolean("resampled",extras.getBoolean("resampled"));a.putBoolean("outputRateFallback",extras.getBoolean("outputRateFallback"));a.putBoolean("playing",extras.getBoolean("playing"));a.putBoolean("running",extras.getBoolean("running"));a.putFloat("gain",extras.getFloat("gain",1f));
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
            if(text!=null&&!prefs(c).getBoolean("faultBlocking",false)){if(text.startsWith("模块已加载"))hookObserved=true;if(text.startsWith("已替换 Apple")||text.startsWith("Apple 音频接口匹配"))sinkObserved=true;status=text.substring(0,Math.min(text.length(),4096));statusAt=SystemClock.elapsedRealtime();}return Bundle.EMPTY;
        }
        if("release".equals(method)){
            if(caller==ownerUid&&extras!=null&&lease.equals(extras.getString("lease")))drop();return Bundle.EMPTY;
        }
        if(!"acquire".equals(method))throw new IllegalArgumentException("Unknown method");
        SharedPreferences p=prefs(c);
        if(p.getBoolean("faultBlocking",false))throw new IllegalStateException("USB output is latched after a fault; confirm and reconnect the DAC to recover");
        if(!"usb".equals(p.getString("mode","off"))||!p.getBoolean("armed",false)||!p.getBoolean("hardwareConfirmed",false))throw new SecurityException("USB output not armed");
        HostApp.requireCompatible(c);
        if(caller!=android.os.Process.myUid())runtimeIdentity.requireCurrent(caller,Binder.getCallingPid());
        if(extras==null||extras.getBinder("client")==null)throw new IllegalArgumentException("Missing death token");
        if(owner!=null){Bundle busy=settings();busy.putBoolean("leaseBusy",true);logs.record("USB_LEASE_BUSY","request queued; live owner retained","I","module",caller,Binder.getCallingPid());return busy;}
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
