package cn.cxits.amenhancer;
import android.media.session.MediaSession;
import android.os.*;
import android.widget.Toast;
import java.lang.reflect.*;
import java.util.*;
/** Stops an output fault at the adapter boundary; never turns it into repeated track errors. */
final class PlaybackSafety {
    private static final FailureLatch latch=new FailureLatch();
    private static final Map<Object,PlayerRef> players=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MediaSession,Boolean> sessions=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final class PlayerRef {final Method ready;final Handler handler;PlayerRef(Method m,Looper l){ready=m;handler=new Handler(l);}}
    private PlaybackSafety(){}
    private static long clearedRevision=Long.MIN_VALUE;
    static synchronized void clearForExplicitConfiguration(long revision){
        if(revision==clearedRevision)return;clearedRevision=revision;
        if(latch.clearAfterExplicitUserConfiguration())HostRuntime.log("FAULT_CLEARED_BY_USER_CONFIGURATION","revision="+revision+" no_auto_resume=true");
    }
    static void pauseForDeviceRemoval(){
        HostForegroundPlayback.playerIntent(false);
        java.util.ArrayList<java.util.Map.Entry<Object,PlayerRef>> copy;
        synchronized(players){copy=new java.util.ArrayList<>(players.entrySet());}
        for(java.util.Map.Entry<Object,PlayerRef> entry:copy){Object player=entry.getKey();PlayerRef ref=entry.getValue();if(player!=null)ref.handler.post(()->{try{ref.ready.invoke(player,false);HostRuntime.log("USB_REMOVAL_PAUSE_APPLIED","physical unplug pause is not canceled by a quick reconnect");}catch(Throwable ignored){}});}
        java.util.ArrayList<MediaSession> activeSessions;synchronized(sessions){activeSessions=new java.util.ArrayList<>(sessions.keySet());}for(MediaSession session:activeSessions)if(session!=null)main.post(()->{try{session.getController().getTransportControls().pause();}catch(Throwable ignored){}});
    }
    static void applyRouteChange(boolean usb){
        final long requestedRevision=LiveRouteState.get().revision;
        synchronized(players){for(Map.Entry<Object,PlayerRef> entry:players.entrySet()){
            Object player=entry.getKey();PlayerRef ref=entry.getValue();if(player==null)continue;
            ref.handler.post(()->{try{
                LiveRouteState.State now=LiveRouteState.get();if(now.revision!=requestedRevision||now.usb!=usb)return;
                Method ready=player.getClass().getMethod("getPlayWhenReady");ready.setAccessible(true);boolean isPlaying=(Boolean)ready.invoke(player);
                if(!usb)ref.ready.invoke(player,false);
                if(usb&&!isPlaying)return;
                if(usb)HostForegroundPlayback.prepareForPlayback();
                Method position=player.getClass().getMethod("getCurrentPosition"),seek=player.getClass().getMethod("seekTo",long.class);position.setAccessible(true);seek.setAccessible(true);
                long point=(Long)position.invoke(player);if(point<0)return;seek.invoke(player,point);
                HostRuntime.log("LIVE_ROUTE_REFRESH","same-position player seek on owning looper; targetUsb="+usb+" wasPlaying="+isPlaying);
            }catch(Throwable e){HostRuntime.log("LIVE_ROUTE_REFRESH_DEFERRED",e.getClass().getSimpleName()+"; output will switch on next sink boundary");}});
        }}
    }
    static void tracePlayerIntent(boolean play){
        HostForegroundPlayback.playerIntent(play);
        if(HostRuntime.strictAdapterReady||LiveRouteState.get().usb){StringBuilder detail=new StringBuilder("play=").append(play).append(" appVisible=").append(HostForegroundPlayback.visible()).append(" foregroundService=").append(HostForegroundPlayback.foreground());
            StackTraceElement[] stack=new Throwable().getStackTrace();for(int i=0;i<Math.min(stack.length,12);i++)detail.append("\n at ").append(stack[i]);HostRuntime.log("PLAYER_PLAY_INTENT",detail.toString());}
    }
    static boolean blocked(){return latch.blocked();}
    static FailureLatch.Fault first(){return latch.first();}
    static void registerPlayer(Object player){
        if(player==null)return;
        synchronized(players){
            if(players.containsKey(player))return;
            try{Method setter=player.getClass().getMethod("setPlayWhenReady",boolean.class);Method looper=player.getClass().getMethod("getApplicationLooper");setter.setAccessible(true);looper.setAccessible(true);Object l=looper.invoke(player);if(!(l instanceof Looper))return;
                PlayerRef ref=new PlayerRef(setter,(Looper)l);players.put(player,ref);if(blocked()&&!LiveRouteState.get().local)pausePlayer(player,ref);
            }catch(Throwable e){HostRuntime.log("PAUSE_TARGET_UNAVAILABLE",e.getClass().getSimpleName());}
        }
    }
    static void registerSession(MediaSession session){if(session==null)return;sessions.put(session,Boolean.TRUE);if(blocked()&&!LiveRouteState.get().local)pauseSession(session);}
    private static void pausePlayer(Object p,PlayerRef ref){final long revision=LiveRouteState.get().revision;final FailureLatch.Fault expected=latch.first();ref.handler.post(()->{try{if(LiveRouteState.get().local||(expected!=null?latch.first()!=expected:LiveRouteState.get().revision!=revision))return;ref.ready.invoke(p,false);HostRuntime.log("OUTPUT_FAULT_PAUSE","player pause requested on owning looper");}catch(Throwable e){HostRuntime.log("PAUSE_REQUEST_FAILED",e.getClass().getSimpleName());}});}
    private static void pauseSession(MediaSession s){final long revision=LiveRouteState.get().revision;final FailureLatch.Fault expected=latch.first();main.post(()->{try{if(LiveRouteState.get().local||(expected!=null?latch.first()!=expected:LiveRouteState.get().revision!=revision))return;s.getController().getTransportControls().pause();HostRuntime.log("OUTPUT_FAULT_PAUSE","own media-session pause requested");}catch(Throwable e){HostRuntime.log("PAUSE_SESSION_FAILED",e.getClass().getSimpleName());}});}
    private static void pauseAll(){
        synchronized(players){for(Map.Entry<Object,PlayerRef> e:players.entrySet())if(e.getKey()!=null)pausePlayer(e.getKey(),e.getValue());}
        synchronized(sessions){for(MediaSession s:sessions.keySet())if(s!=null)pauseSession(s);}
    }
    static void pauseFromAudioService(String reason){HostForegroundPlayback.playerIntent(false);HostRuntime.log("PLATFORM_PAUSE_RESPECTED",reason+"; no auto-resume/no fault latch");pauseAll();}
    static void restore(Bundle b){
        if(b==null||!b.getBoolean("faultBlocking",false)||("off".equals(b.getString("mode"))&&b.getLong("revision",-1)>=0)||b.getLong("revision",Long.MAX_VALUE)<LiveRouteState.get().revision)return;
        if(latch.trip(b.getString("faultStage","previous_failure"),b.getString("faultSummary","上次 USB 输出失败，请重新确认并连接 DAC。"),b.getString("faultDetail",""))){HostRuntime.strictAdapterReady=true;pauseAll();}
    }
    static void trip(String stage,Throwable error,String extra){
        if(LiveRouteState.get().local&&LiveRouteState.get().revision>=0){HostRuntime.log("LATE_USB_FAULT_IGNORED","stage="+stage+" normal_output_remains_available=true");return;}
        StringBuilder detail=new StringBuilder("phase=").append(stage).append("\n");
        Throwable current=error;Set<Throwable> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        for(int n=0;current!=null&&n<5&&seen.add(current);n++,current=current.getCause()){
            detail.append(current.getClass().getSimpleName()).append(": ").append(safe(current.getMessage())).append('\n');
            StackTraceElement[] trace=current.getStackTrace();for(int k=0;k<Math.min(trace.length,6);k++)detail.append("  at ").append(trace[k].toString()).append('\n');
        }
        detail.append("context=").append(safe(extra));
        String summary="USB 输出已暂停："+friendly(stage,error);
        if(!latch.trip(stage,summary,detail.toString()))return;
        HostRuntime.strictAdapterReady=true;pauseAll();
        final FailureLatch.Fault first=latch.first();final Bundle configuration=HostRuntime.config;final long faultRevision=configuration.getLong("revision",Long.MIN_VALUE);
        HostRuntime.log("FIRST_OUTPUT_FAILURE",first.detail);
        HostRuntime.control.post(()->{
            try{Bundle b=new Bundle();b.putString("stage",first.stage);b.putString("summary",first.summary);b.putString("detail",first.detail);if(faultRevision!=Long.MIN_VALUE)b.putLong("expectedRevision",faultRevision);HostRuntime.context.getContentResolver().call(ConfigProvider.URI,"fault",null,b);}catch(Throwable e){HostRuntime.log("FAULT_PERSIST_FAILED",e.getClass().getSimpleName());}
        });
        if(HostRuntime.context!=null)main.post(()->Toast.makeText(HostRuntime.context,"USB 输出失败，已请求暂停。请在 AM Enhancer 查看首个错误，不要连续切歌。",Toast.LENGTH_LONG).show());
    }
    private static String safe(String value){if(value==null)return "";return LogPrivacy.clean(value,3500);}
    private static String friendly(String stage,Throwable error){
        String message=error==null?"unknown":String.valueOf(error.getMessage());
        
        if(message.contains("Sing")||message.contains("vocal"))return "请关闭 Sing / 人声削弱后重新连接。";
        if(message.contains("Dolby")||message.contains("Atmos"))return "当前是空间音频路径，请改用立体声无损。";
        if(message.contains("not armed")||message.contains("permission")||message.contains("lease"))return "USB 授权或设备会话不可用，请重新连接 DAC。";
        if(message.contains("clock")||message.contains("rate/precision"))return "DAC 格式或时钟确认失败，请查看诊断中的协商详情。";
        if(error instanceof LinkageError||message.contains("dlopen"))return "原生 USB 库未能加载，请查看诊断中的架构和加载错误。";
        return FailureLatch.clip(safe(message),160)+"（"+stage+"）";
    }
}
