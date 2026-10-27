package org.research.amhifi;

import android.content.Context;
import android.os.*;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicLong;

/** Owns one native USB stream and its authenticated permissioned-FD lease. */
final class UsbSession implements Transport,UsbVolumeController.Output,ExternalPlaybackActivity.Output {
    private static final java.util.Set<UsbSession> active=java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    static int activeCount(){synchronized(active){return active.size();}}
    static void releaseForLocalOutput(long revision){java.util.ArrayList<UsbSession> copy;synchronized(active){copy=new java.util.ArrayList<>(active);}for(UsbSession session:copy)if(session.revision<=revision){session.controlledStop=true;session.close();}}
    final PcmFormat format;
    final AtomicLong handle=new AtomicLong();
    private final StreamState stream=new StreamState();
    private final ProgressGuard progress=new ProgressGuard();
    volatile String fault;
    private volatile boolean controlledStop;
    private boolean closed;
    private String lease="";
    private android.content.ContentProviderClient broker;
    private long revision;
    private int providerUid=-1;
    private volatile float volume=1f;
    private volatile int usbLevel=UsbVolumeScale.DEFAULT;
    private volatile float platformGain=1f;
    private volatile ExternalPlaybackActivity platformActivity;
    private volatile long outputRate,outputBits,outputSlot;
    private volatile String hardwareState="hardware_state=not_read";
    private long lastReportedCompleted,volumeLogAt;
    private PowerManager.WakeLock wake;
    private final Binder callback=new Binder(){
        protected boolean onTransact(int code,Parcel data,Parcel reply,int flags){
            if(code!=IBinder.FIRST_CALL_TRANSACTION)return false;
            if(Binder.getCallingUid()!=providerUid)return false;
            data.enforceInterface("org.research.amhifi.Lease");String reason=data.readString();
            if("USER_ROUTE_STOP".equals(reason)){controlledStop=true;long stopRevision=data.dataAvail()>=8?data.readLong():revision+1;HostRuntime.control.post(()->{HostForegroundPlayback.playerIntent(false);LiveRouteState.explicitStopNow(stopRevision);close();try{HostRuntime.applyConfiguration(HostRuntime.read());}catch(Throwable ignored){}});}
            else fail(reason);return true;
        }
    };
    private final Runnable monitor=new Runnable(){public void run(){
        final long h=handle.get();if(h==0||controlledStop)return;
        try{
            if(!NativeUsb.nativeHealthy(h)){fail("USB transport lost or failed");return;}
            android.content.ContentProviderClient currentBroker=broker;
            if(currentBroker==null)return;
            Bundle b=currentBroker.call("read",null,null);
            if(b!=null&&"off".equals(b.getString("mode"))&&b.getLong("revision")>=revision&&!b.getBoolean("faultBlocking")){controlledStop=true;HostRuntime.applyConfiguration(b);close();return;}
            if(b==null||!lease.equals(b.getString("lease"))){fail("USB broker lease lost");return;}
            HostRuntime.config=b;HostForegroundPlayback.monitor();
            if(!"usb".equals(b.getString("mode"))||!b.getBoolean("armed")||b.getLong("revision")!=revision){
                controlledStop=true;LiveRouteState.update(b);PlaybackSafety.restore(b);HostRuntime.log("USB_ROUTE_REVISION_CHANGED","old="+revision+" new="+b.getLong("revision")+" graceful_release=true");close();return;
            }
            long[] stats=NativeUsb.nativeOutputStats(h);
            if(stats==null||stats.length!=11){fail("USB output counters unavailable");return;}
            final long accepted=stream.accepted(),completed=Math.min(accepted,stats[3]);
            final boolean playing=stream.playing();
            ExternalPlaybackActivity registry=platformActivity;if(registry!=null)registry.progress(playing,stats[0]!=0,completed);
            if(progress.stalled(SystemClock.elapsedRealtime(),playing,accepted,completed,5000)){
                fail("USB has accepted PCM but completed no frames for 5s; accepted="+accepted+" completed="+completed+" queued="+stats[4]+" nativeRunning="+stats[0]+" playbackEnabled="+stats[1]+" focusMuted="+stats[2]+" hostGain="+volume);return;
            }
            if(playing&&wake!=null&&!wake.isHeld())wake.acquire(600000);
            final long delta=Math.max(0,completed-lastReportedCompleted);lastReportedCompleted=completed;
            String mode=VolumePolicy.mode(effectiveVolume());
            String status="USB 独占输出 · "+format+"\nhost_gain="+volume+" mode="+mode+" usb_user_level="+usbLevel+" usb_user_gain="+UsbVolumeScale.gain(usbLevel)+" effective_gain="+effectiveVolume()+
                "\naccepted_frames="+accepted+" completed_frames="+completed+" completed_delta="+delta+" queued_frames="+stats[4]+
                "\nnative_running="+stats[0]+" native_playback="+stats[1]+" focus_muted="+stats[2]+
                "\nsignal_payload_frames="+stats[6]+" silence_payload_frames="+stats[7]+" last_payload_peak_ppm="+stats[9]+
                "\n"+hardwareState+"\nDAC analog output verified=false";
            Bundle audio=new Bundle();audio.putString("lease",lease);audio.putString("status",status);audio.putFloat("gain",effectiveVolume());audio.putString("gainMode",mode);
            audio.putLong("sourceRate",format.rate);audio.putLong("sourceBits",format.bits);audio.putLong("outputRate",outputRate);audio.putLong("outputBits",outputBits);audio.putLong("outputSlotBytes",outputSlot);audio.putLong("accepted",accepted);audio.putLong("completed",completed);audio.putLong("delta",delta);audio.putLong("queued",stats[4]);
            audio.putBoolean("playing",playing);audio.putBoolean("running",stats[0]!=0);audio.putLong("signalFrames",stats[6]);audio.putLong("silenceFrames",stats[7]);audio.putLong("peakPpm",stats[9]);audio.putString("hardwareState",hardwareState);
            HostRuntime.reportAudio(audio);
        }catch(Throwable e){if(handle.get()==0)return;fail("USB control/health check failed: "+e.getClass().getSimpleName()+" "+String.valueOf(e.getMessage()));return;}
        if(handle.get()!=0)HostRuntime.control.postDelayed(this,1000);
    }};
    UsbSession(PcmFormat f){format=f;}
    void open(){
        ParcelFileDescriptor descriptor=null;String phase="native_load";
        try{
            HostRuntime.log("USB_OPEN_PHASE","phase=native_load format="+format);HostRuntime.loadNative();phase="usb_permission_lease";HostRuntime.log("USB_OPEN_PHASE","phase="+phase);
            Bundle q=new Bundle();q.putBinder("client",callback);
            broker=ModuleAccess.acquire(HostRuntime.context);
            if(broker==null)throw new IllegalStateException("USB permission broker unavailable");
            Bundle a=broker.call("acquire",null,q);
            if(a==null)throw new IllegalStateException("USB broker returned no lease");
            lease=a.getString("lease","");revision=a.getLong("revision");providerUid=a.getInt("providerUid",-1);descriptor=a.getParcelable("fd");
            if(descriptor==null||lease.isEmpty())throw new IllegalStateException("USB broker returned no FD");
            Bundle initialVolume=a.getBundle("usbVolume");if(initialVolume==null)throw new IllegalStateException("USB volume state missing from permission broker");usbLevel=UsbVolumeScale.clamp(initialVolume.getInt("level",UsbVolumeScale.DEFAULT));
            int[][] modes=PcmOutputPolicy.candidates(format.bits); // Native source rate; extra integer precision for digital attenuation, never lower than source.
            phase="dac_open";HostRuntime.log("USB_OPEN_PHASE","phase="+phase+" format="+format);long h=0;StringBuilder attempts=new StringBuilder();
            for(int[] m:modes){h=NativeUsb.nativeOpen(descriptor.getFd(),format.rate,format.channels,m[0],m[1]);if(h!=0)break;attempts.append(m[0]).append("bit/").append(m[1]).append(" bytes: ").append(NativeUsb.nativeLastOpenError()).append("; ");}
            if(h==0)throw new IllegalStateException("DAC cannot open the exact source rate/precision: "+attempts);
            handle.set(h);phase="dac_format_clock";HostRuntime.log("USB_OPEN_PHASE","phase="+phase);
            if(!NativeUsb.nativeExactFormat(h,format.rate,format.channels,format.encoding))throw new IllegalStateException("Native format or DAC clock readback is not verified: "+NativeUsb.nativeRuntimeReport(h));
            phase="pcm_buffer_config";if(!NativeUsb.nativeConfigurePlayerBufferDuration(h,200))throw new IllegalStateException("Cannot configure bounded PCM buffer");
            if(!NativeUsb.nativeConfigurePlayerTransferWindow(h,16))throw new IllegalStateException("Cannot configure USB transfer window");
            phase="pcm_prepare";HostRuntime.log("USB_OPEN_PHASE","phase="+phase);if(!NativeUsb.nativePreparePlayerPcm(h,format.rate,format.channels,format.encoding)||!NativeUsb.nativeSetPlayerBitPerfect(h,true))throw new IllegalStateException("Cannot prepare strict PCM transport");
            if(!NativeUsb.nativeSetPlayerVolume(h,effectiveVolume()))throw new IllegalStateException("Cannot apply host output gain");
            hardwareState=NativeUsb.nativeReadHardwareState(h);
            long[] actual=NativeUsb.nativeFormat(h);
            if(actual==null||actual.length!=4)throw new IllegalStateException("DAC format report unavailable");outputRate=actual[0];outputBits=actual[2];outputSlot=actual[3];HostRuntime.report("USB 已取得接口；源 "+format+"；DAC "+java.util.Arrays.toString(actual)+"。只做无损容器适配，不重采样。");
            PowerManager pm=(PowerManager)HostRuntime.context.getSystemService(Context.POWER_SERVICE);
            if(HostRuntime.context.checkSelfPermission("android.permission.WAKE_LOCK")==android.content.pm.PackageManager.PERMISSION_GRANTED){wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AMHiFi:USB");wake.setReferenceCounted(false);}
            platformActivity=new ExternalPlaybackActivity(HostRuntime.context,this);
            HostForegroundPlayback.leaseState(true);UsbVolumeController.attach(this,initialVolume);
            Bundle ready=new Bundle();ready.putString("lease",lease);Bundle volumeReady=broker.call("volumeReady",null,ready);
            if(volumeReady==null||!volumeReady.getBoolean("ready"))throw new IllegalStateException("USB volume controls could not be activated");
            UsbVolumeController.acceptSnapshot(volumeReady);
            synchronized(active){active.add(this);}
            LiveRouteState.State now=LiveRouteState.get();if(now.local&&now.revision>=revision){controlledStop=true;throw new IllegalStateException("USB opening cancelled by explicit stop");}
            HostRuntime.control.postDelayed(monitor,1000);
        }catch(Throwable e){try{close();}catch(Throwable cleanup){e.addSuppressed(cleanup);}if(e instanceof VirtualMachineError)throw (VirtualMachineError)e;throw new OutputSetupException(phase,"USB initialization failed ["+phase+"]: "+e.getMessage(),e);}
        finally{if(descriptor!=null)try{descriptor.close();}catch(Exception ignored){}}
    }
    private long require(){long h=handle.get();if(fault!=null||h==0)throw new IllegalStateException(fault==null?"USB not open":fault);return h;}
    public synchronized int write(ByteBuffer b){
        if(controlledStop)return 0;
        long h=require();int n=NativeUsb.nativeWritePlayerPcm(h,b,b.position(),b.remaining(),effectiveVolume());
        if(n<0||n>b.remaining()||n%format.frameBytes!=0){fail("Invalid native partial-write result");throw new IllegalStateException(fault);}
        stream.written(n/format.frameBytes);
        startIfNeeded();return n;
    }
    private void startIfNeeded(){
        if(!stream.needsStart())return;
        long h=require();if(!NativeUsb.nativePlayPlayerPcm(h)){fail("Cannot start USB PCM stream: "+NativeUsb.nativeRuntimeReport(h));throw new IllegalStateException(fault);}
        stream.started();if(platformActivity!=null)platformActivity.started();HostForegroundPlayback.nativeState(true);progress.reset();if(wake!=null&&!wake.isHeld())wake.acquire(600000);
    }
    public synchronized void play(){require();stream.play();progress.reset();startIfNeeded();}
    public synchronized void pause(){
        boolean wasRunning=stream.running();stream.pause();if(platformActivity!=null)platformActivity.paused();HostForegroundPlayback.nativeState(false);progress.reset();
        long h=handle.get();if(h!=0&&wasRunning&&!NativeUsb.nativePausePlayerPcm(h))fail("USB pause failed");
        if(wake!=null&&wake.isHeld())wake.release();
    }
    public synchronized void flush(){
        long h=require();if(!NativeUsb.nativeFlushPlayerPcm(h)){fail("USB flush failed");throw new IllegalStateException(fault);}
        // nativeFlushPlayerPcm stops the USB engine. Preserve requested playback, but clear started.
        // The first accepted post-seek frame starts the native engine again without an extra play().
        stream.flushed();if(platformActivity!=null)platformActivity.paused();progress.reset();lastReportedCompleted=0;
    }
    private float effectiveVolume(){return UsbVolumeScale.combine(volume,usbLevel)*platformGain;}
    public void systemPause(String why){if(controlledStop||handle.get()==0||LiveRouteState.get().local)return;pause();PlaybackSafety.pauseFromAudioService(why);}
    public synchronized void systemGain(float gain){if(!Float.isFinite(gain)||gain<0||gain>1){systemPause("invalid_system_gain");return;}platformGain=gain;long h=handle.get();if(h!=0&&!NativeUsb.nativeSetPlayerVolume(h,effectiveVolume()))fail("System volume update rejected");}
    public synchronized void applyUsbUserLevel(int level){
        usbLevel=UsbVolumeScale.clamp(level);long h=handle.get();
        if(h!=0&&!NativeUsb.nativeSetPlayerVolume(h,effectiveVolume()))fail("USB user-volume update rejected by native stream");
    }
    public synchronized void setVolume(float gain){
        volume=VolumePolicy.normalize(gain);
        long h=handle.get();if(h!=0&&!NativeUsb.nativeSetPlayerVolume(h,effectiveVolume())){fail("Cannot apply host output gain");return;}
        long now=SystemClock.elapsedRealtime();if(now-volumeLogAt>=1000||volume==0f||volume==1f){volumeLogAt=now;HostRuntime.log("HOST_VOLUME","host_gain="+volume+" usb_level="+usbLevel+" effective_gain="+effectiveVolume()+" consumes_pcm=true");}
    }
    public boolean pending(){long h=handle.get();return h!=0&&(NativeUsb.nativeGetQueuedPlayerFrames(h)>0||NativeUsb.nativeGetCompletedAudioFrames(h)<stream.accepted());}
    public long completed(){long h=handle.get();return h==0?0:Math.min(stream.accepted(),NativeUsb.nativeGetCompletedAudioFrames(h));}
    public synchronized void drain(){long h=require();if(!NativeUsb.nativeDrainPlayerPcm(h))throw new IllegalStateException("Cannot drain PCM pipeline");}
    public long accepted(){return stream.accepted();}
    public String failure(){return fault;}
    void fail(String why){if(controlledStop||LiveRouteState.get().local){HostRuntime.log("LATE_USB_ERROR_IGNORED",why);HostRuntime.control.post(this::close);return;}if(fault!=null)return;fault=why;ExternalPlaybackActivity registry=platformActivity;if(registry!=null)registry.paused();PlaybackSafety.trip("usb_transport",new IllegalStateException(why),"format="+format+" gain="+volume+" accepted="+stream.accepted());long h=handle.get();if(h!=0)NativeUsb.nativeStop(h);HostRuntime.control.post(this::close);}
    public synchronized void close(){
        if(closed)return;closed=true;controlledStop=true;
        HostRuntime.control.removeCallbacks(monitor);long h=handle.getAndSet(0);stream.close();progress.reset();
        ExternalPlaybackActivity registry=platformActivity;platformActivity=null;
        try{if(registry!=null)registry.close();}catch(Throwable e){HostRuntime.log("USB_CLOSE_REGISTRY",e.getClass().getSimpleName());}
        HostForegroundPlayback.leaseState(false);UsbVolumeController.detach(this);
        try{if(h!=0){try{NativeUsb.nativeStop(h);}finally{NativeUsb.nativeClose(h);}}}
        catch(Throwable e){HostRuntime.log("USB_CLOSE_NATIVE_ERROR",e.getClass().getSimpleName()+": "+e.getMessage());}
        finally{
            try{if(wake!=null&&wake.isHeld())wake.release();}catch(Throwable ignored){}
            if(!lease.isEmpty()){String token=lease;lease="";try{Bundle b=new Bundle();b.putString("lease",token);if(broker!=null)broker.call("release",null,b);}catch(Throwable ignored){}}
            if(broker!=null){try{broker.close();}catch(Throwable ignored){}broker=null;}
            synchronized(active){active.remove(this);}
            HostRuntime.log("USB_CLOSE_COMPLETE","nativeHandleCleared=true wakeReleased=true brokerClosed=true revision="+revision);
        }
    }
}
