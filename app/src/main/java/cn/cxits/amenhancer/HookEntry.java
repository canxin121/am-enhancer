package cn.cxits.amenhancer;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import java.lang.reflect.*;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class HookEntry implements IXposedHookLoadPackage,IXposedHookZygoteInit {
    private static String apkPath;
    public void initZygote(StartupParam p){apkPath=p.modulePath;}
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam p)throws Throwable{
        if(!ConfigProvider.HOST.equals(p.packageName))return;
        HostRuntime.moduleApk=apkPath;
        HostRuntime.log("HOOK_LOADED","0.1.0 build="+BuildStamp.ID+" commit="+BuildStamp.COMMIT+" protocol="+BuildStamp.PROTOCOL+" process="+p.processName);
        XposedHelpers.findAndHookMethod(Application.class,"attach",Context.class,new XC_MethodHook(){
            protected void afterHookedMethod(MethodHookParam q){
                if(q.hasThrowable())return;HostRuntime.context=(Context)q.args[0];
                UsbVolumeController.initialize(HostRuntime.context,(Application)q.thisObject);
                HostForegroundPlayback.initialize((Application)q.thisObject);
                QualityBadgeUi.initialize((Application)q.thisObject);
                HostOutputRoute.initialize((Application)q.thisObject);
                HostRuntime.startConfigPolling(); // Must keep retrying even if first lookup is hidden by package visibility.
                try{HostRuntime.config=HostRuntime.read();LiveRouteState.update(HostRuntime.config);PlaybackSafety.restore(HostRuntime.config);UsbVolumeController.onConfig(HostRuntime.config);HostRuntime.startConfigPolling();HostRuntime.report("模块已加载；mode="+HostRuntime.config.getString("mode","off")+"；等待 Apple 音频 renderer");}
                catch(Throwable e){HostRuntime.log("CONFIG_UNAVAILABLE","请在 Apple Music 设置 → AM Enhancer 中连接模块服务："+e.getClass().getSimpleName());}
            }
        });
        XposedHelpers.findAndHookMethod(android.app.Activity.class,"dispatchKeyEvent",android.view.KeyEvent.class,new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam q){if(UsbVolumeKeys.handle((android.app.Activity)q.thisObject,(android.view.KeyEvent)q.args[0]))q.setResult(true);}
        });
        XposedHelpers.findAndHookMethod(android.app.Dialog.class,"dispatchKeyEvent",android.view.KeyEvent.class,new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam q){android.app.Activity a=((android.app.Dialog)q.thisObject).getOwnerActivity();if(a==null)a=UsbVolumeHud.foregroundActivity();if(a!=null&&UsbVolumeKeys.handle(a,(android.view.KeyEvent)q.args[0]))q.setResult(true);}
        });
        XposedHelpers.findAndHookMethod(android.media.session.MediaSession.class,"setPlaybackToLocal",android.media.AudioAttributes.class,new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam q){if(UsbVolumeSessions.beforeLocal((android.media.session.MediaSession)q.thisObject,(android.media.AudioAttributes)q.args[0]))q.setResult(null);}
            protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable())UsbVolumeSessions.changed((android.media.session.MediaSession)q.thisObject);}
        });
        XposedHelpers.findAndHookMethod(android.media.session.MediaSession.class,"setPlaybackToRemote",android.media.VolumeProvider.class,new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){UsbVolumeSessions.beforeRemote((android.media.session.MediaSession)q.thisObject,(android.media.VolumeProvider)q.args[0]);}});
        for(String method:new String[]{"setActive","setPlaybackState"})XposedBridge.hookAllMethods(android.media.session.MediaSession.class,method,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable())UsbVolumeSessions.changed((android.media.session.MediaSession)q.thisObject);}});
        XposedBridge.hookAllMethods(android.media.session.MediaSession.class,"release",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){UsbVolumeSessions.releasing((android.media.session.MediaSession)q.thisObject);}});
        try{
            Class<?> settings=Class.forName("com.apple.android.music.settings.fragment.SettingsFragment",false,p.classLoader);
            XposedBridge.hookAllMethods(settings,"onResume",new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable())AppleSettings.opened(q.thisObject);}});
            XposedBridge.hookAllMethods(settings,"onPause",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){AppleSettings.paused(q.thisObject);}});
            XposedBridge.hookAllMethods(settings,"onStop",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){AppleSettings.closed(q.thisObject);}});
        }catch(Throwable error){HostRuntime.log("HOST_SETTINGS_HOOK_UNAVAILABLE",error.getClass().getSimpleName()+": "+error.getMessage());}
        try{
            Class<?> service=Class.forName(HostForegroundPlayback.SERVICE,false,p.classLoader);
            XposedBridge.hookAllMethods(service,"onCreate",new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable())HostForegroundPlayback.created((android.app.Service)q.thisObject);}});
            XposedBridge.hookAllMethods(android.app.Service.class,"attach",new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable()&&HostForegroundPlayback.isHostService(q.thisObject))HostRuntime.log("HOST_FGS_ATTACHED","actual service attached; onCreate will activate readiness");}});
            XposedBridge.hookAllMethods(service,"onDestroy",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){HostForegroundPlayback.destroyed((android.app.Service)q.thisObject);}});
            XposedBridge.hookAllMethods(service,"onTaskRemoved",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){HostForegroundPlayback.userTaskRemoved();}});
            XposedBridge.hookAllMethods(android.app.Service.class,"startForeground",new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable()&&q.args.length>=2&&HostForegroundPlayback.isHostService(q.thisObject))HostForegroundPlayback.observedForeground((android.app.Service)q.thisObject,(Integer)q.args[0],(android.app.Notification)q.args[1]);}});
            XposedBridge.hookAllMethods(android.app.Service.class,"stopForeground",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){if(HostForegroundPlayback.beforeStopForeground((android.app.Service)q.thisObject))q.setResult(null);}});
            RuntimeIdentity.foregroundHook=true;
        }catch(Throwable e){HostRuntime.log("HOST_FGS_HOOK_UNAVAILABLE",e.getClass().getSimpleName()+": "+e.getMessage());}
        try{
            Class<?> controller=Class.forName("com.apple.android.music.playback.controller.LocalMediaPlayerController",false,p.classLoader);
            XposedBridge.hookAllMethods(controller,"onAudioFocusChange",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){int change=(Integer)q.args[0];HostRuntime.log("HOST_AUDIO_FOCUS","change="+change+" appVisible="+HostForegroundPlayback.visible()+" foregroundService="+HostForegroundPlayback.foreground()+" respected=true");if(change==-1||change==-2)HostForegroundPlayback.playerIntent(false);}});
            RuntimeIdentity.focusHook=true;
        }catch(Throwable e){HostRuntime.log("FOCUS_TRACE_UNAVAILABLE",e.getClass().getSimpleName());}
        XposedBridge.hookAllMethods(android.view.View.class,"performClick",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){if(QualityBadgeUi.clicked((android.view.View)q.thisObject))q.setResult(true);}});
        XposedBridge.hookAllConstructors(android.media.AudioTrack.class,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable())HostOutputRoute.created((android.media.AudioTrack)q.thisObject);}});
        XposedBridge.hookAllMethods(android.media.AudioTrack.class,"play",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){if(LiveRouteState.get().local)HostOutputRoute.beforePlay((android.media.AudioTrack)q.thisObject);}protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable()&&LiveRouteState.get().local)HostOutputRoute.played((android.media.AudioTrack)q.thisObject);}});
        // Block an unadapted Java media AudioTrack while strict USB mode is armed.
        XposedBridge.hookAllMethods(android.media.AudioTrack.class,"play",new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam q){
                Bundle b=HostRuntime.config;
                if(!LiveRouteState.blockSystemAudio())return; // Explicit local output must never be blocked by a stale USB latch.
                android.media.AudioTrack track=(android.media.AudioTrack)q.thisObject;
                if(track.getAudioAttributes().getUsage()==android.media.AudioAttributes.USAGE_MEDIA){
                    HostRuntime.log("UNADAPTED_MEDIA_BLOCKED","No automatic Java AudioTrack fallback in strict USB mode");
                    PlaybackSafety.trip("unexpected_system_audio",new IllegalStateException("An unadapted AudioTrack attempted playback while USB mode owned the output"),"Java media route blocked; no speaker fallback");
                    q.setResult(null);
                }
            }
        });
        // Apple music uses ExoPlayerImpl; ExoSimplePlayer is a separate wrapper, not a subclass.
        for(String className:new String[]{"com.google.android.exoplayer2.ExoPlayerImpl","com.google.android.exoplayer2.SimpleExoPlayer"}){
            try {
                Class<?> player=Class.forName(className,false,p.classLoader);
                XposedBridge.hookAllConstructors(player,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable())PlaybackSafety.registerPlayer(q.thisObject);}});
                XposedBridge.hookAllMethods(player,"setPlayWhenReady",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){
                    PlaybackSafety.registerPlayer(q.thisObject);
                    if(q.args.length>=1&&q.args[0] instanceof Boolean){PlaybackSafety.tracePlayerIntent((Boolean)q.args[0]);if(PlaybackSafety.blocked()&&!LiveRouteState.get().local)q.args[0]=false;}
                }});
                RuntimeIdentity.playerHook=true;
            }catch(Throwable e){HostRuntime.log("PLAYER_PAUSE_HOOK_UNAVAILABLE",className+" "+e.getClass().getSimpleName());}
        }
        try{
            Class<?> wrapper=Class.forName("com.apple.android.music.playback.player.ExoMediaPlayer",false,p.classLoader);
            XposedBridge.hookAllConstructors(wrapper,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam q){
                if(q.hasThrowable())return;
                try{Field f=q.thisObject.getClass().getDeclaredField("player");f.setAccessible(true);PlaybackSafety.registerPlayer(f.get(q.thisObject));}catch(Throwable e){HostRuntime.log("APPLE_PLAYER_CAPTURE_FAILED",e.getClass().getSimpleName());}
            }});
        }catch(Throwable e){HostRuntime.log("APPLE_PLAYER_WRAPPER_UNAVAILABLE",e.getClass().getSimpleName());}
        XposedBridge.hookAllConstructors(android.media.session.MediaSession.class,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable()){PlaybackSafety.registerSession((android.media.session.MediaSession)q.thisObject);String tag=q.args.length>1&&q.args[1] instanceof String?(String)q.args[1]:"";UsbVolumeSessions.register((android.media.session.MediaSession)q.thisObject,tag);}}});
        Class<?> renderer;
        try{renderer=Class.forName("com.apple.android.music.playback.renderer.SVAudioRendererV2",false,p.classLoader);}
        catch(ClassNotFoundException e){HostRuntime.log("UNSUPPORTED_APP","Apple renderer class not found; no audio takeover");return;}
        XposedBridge.hookAllConstructors(renderer,new XC_MethodHook(){
            protected void afterHookedMethod(MethodHookParam q){
                if(q.hasThrowable()||HostRuntime.context==null)return;
                try{
                    Bundle b=HostRuntime.config;
                    try{b=HostRuntime.read();HostRuntime.config=b;}catch(Throwable temporarilyHidden){HostRuntime.log("LIVE_ROUTE_CONFIG_DEFERRED","install transparent router now; provider visibility can be established later");}
                    PlaybackSafety.restore(b);
                    LiveRouteState.update(b); // Install transparent live routing even before the user connects a DAC.
                    android.content.pm.PackageInfo app=HostApp.requireCompatible(HostRuntime.context,b.getBoolean("compatibleOptIn"));
                    long v=app.getLongVersionCode();
                    Field f=q.thisObject.getClass().getDeclaredField("audioSink");f.setAccessible(true);Object old=f.get(q.thisObject);
                    if(old!=null&&MemoryBridge.NAME.equals(old.getClass().getName()))return;
                    if(old==null||!old.getClass().getName().equals("com.google.android.exoplayer2.audio.DefaultAudioSink"))throw new IllegalStateException("Unexpected/already-hooked sink");
                    Object replacement=LiveAudioSink.create(q.thisObject,old,f.getType());f.set(q.thisObject,replacement);
                    HostRuntime.report("已替换 Apple SVAudioRendererV2.audioSink 实时路由；versionCode="+v+"。等待 PCM/USB 权限，未宣称硬件验证成功。");
                }catch(Throwable e){HostRuntime.report("没有接管输出："+e.getMessage()+"。请停止播放并检查设置；未启用 USB 接管；原版输出未被此检查强制阻断。");}
            }
        });
        RuntimeIdentity.liveRouteHook=true;
    }
}
