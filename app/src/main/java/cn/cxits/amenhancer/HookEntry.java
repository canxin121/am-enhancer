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
        // Content metadata/lyrics language hooks are host-scoped and do not change
        // Android Locale, subscription storefront or audio playback internals.
        // A failure in one enhancement must not prevent settings, configuration
        // polling, and the other host-scoped hooks from being installed.
        initializeSafely("CONTENT_HOOK_BOOTSTRAP_FAILED",()->ContentLanguageHooks.install(p.classLoader));
        XposedHelpers.findAndHookMethod(Application.class,"attach",Context.class,new XC_MethodHook(){
            protected void afterHookedMethod(MethodHookParam q){
                if(q.hasThrowable())return;
                Context host=(Context)q.args[0];Application app=(Application)q.thisObject;
                HostRuntime.context=host;
                // Re-acquire the exact read-only control provider URI before
                // first cold config load, even when Android package visibility
                // was revoked by an in-place module update. No settings UI.
                ModuleAccess.requestColdAccess(host);
                // 7.0 moved its lyrics popup, settings and obfuscated
                // MediaApi. Audit the exact runtime ABI without enabling
                // unrelated old hooks or altering audio output.
                initializeSafely("HOST_700_ABI_PROBE_FAILED",()->AppleMusic700Abi.inspect(host,p.classLoader));
                // 7.0 settings are Compose model rows, not androidx.preference.
                // Attach only to the audited settings2 PageContent and
                // getPreferenceItems lifecycle. Preserve every Apple row.
                if(p.packageName.equals(p.processName))
                    initializeSafely("HOST_700_SETTINGS_INIT_FAILED",
                        ()->{try{AppleSettings700.install(host,p.classLoader);}
                            catch(Exception mismatch){throw new IllegalStateException(mismatch);}});
                if(p.packageName.equals(p.processName))
                    initializeSafely("CONTENT_700_REQUEST_INIT_FAILED",
                        ()->{try{ContentLanguage700RequestHooks.install(host,p.classLoader);}
                            catch(Exception mismatch){throw new IllegalStateException(mismatch);}});
                if(p.packageName.equals(p.processName))
                    initializeSafely("CONTENT_700_METADATA_INIT_FAILED",
                        ()->{try{ContentLanguage700Metadata.install(host,p.classLoader);}
                            catch(Exception mismatch){throw new IllegalStateException(mismatch);}});
                // Lyrics 7.0 uses its own independently audited Fragment,
                // native parser and popup. Never reuse the 6.5.x hooks here.
                if(p.packageName.equals(p.processName)){
                    initializeSafely("HOST_700_LYRICS_INIT_FAILED",
                        ()->ContentLanguageLyrics700Hooks.install(host,p.classLoader));
                    initializeSafely("HOST_LYRIC_LAYOUT_INIT_FAILED",
                        ()->ContentLanguageLyricsLayoutHooks.install(host,p.classLoader));
                }
                // This must start before any optional initializer. A failure in
                // lifecycle/volume/UI setup cannot strand the initial config.
                HostRuntime.startConfigPolling();
                if(p.packageName.equals(p.processName))
                    initializeSafely("HOST_COLD_CONFIG_CONNECTOR_FAILED",()->HostColdStartupConnector.install(app));
                initializeSafely("USB_VOLUME_INIT_FAILED",()->UsbVolumeController.initialize(host,app));
                initializeSafely("HOST_FOREGROUND_INIT_FAILED",()->HostForegroundPlayback.initialize(app));
                initializeSafely("QUALITY_BADGE_INIT_FAILED",()->QualityBadgeUi.initialize(app));
                initializeSafely("HOST_ROUTE_INIT_FAILED",()->HostOutputRoute.initialize(app));
                try{HostRuntime.applyConfiguration(HostRuntime.read());HostRuntime.report("模块已加载；mode="+HostRuntime.config.getString("mode","off")+"；等待 Apple 音频 renderer");}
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
        int settingsHooks=0;
        for(String name:new String[]{"com.apple.android.music.settings.fragment.SettingsFragment",
                "com.apple.android.music.settings.fragment.SettingsFragmentV2",
                "com.apple.android.music.settings.SettingsFragment",
                "com.apple.android.music.ui.settings.SettingsFragment"}){
            try{
                Class<?> settings=Class.forName(name,false,p.classLoader);
                java.util.Set<XC_MethodHook.Unhook> resumes=XposedBridge.hookAllMethods(settings,"onResume",new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable())AppleSettings.opened(q.thisObject);}});
                if(resumes==null||resumes.isEmpty())continue;
                XposedBridge.hookAllMethods(settings,"onPause",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){AppleSettings.paused(q.thisObject);}});
                XposedBridge.hookAllMethods(settings,"onStop",new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam q){AppleSettings.closed(q.thisObject);}});
                settingsHooks++;HostRuntime.log("HOST_SETTINGS_CANDIDATE","class="+name);
            }catch(ClassNotFoundException ignored){}
            catch(Throwable error){HostRuntime.log("HOST_SETTINGS_HOOK_UNAVAILABLE",name+" "+error.getClass().getSimpleName());}
        }
        if(settingsHooks==0)HostRuntime.log("HOST_SETTINGS_UNAVAILABLE","No known Apple settings fragment lifecycle available; ordinary app settings untouched");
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
            XposedBridge.hookAllMethods(controller,"onAudioFocusChange",new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam q){
                    if(q.args.length==0||!(q.args[0] instanceof Integer))return;
                    int change=(Integer)q.args[0];
                    boolean coexist=UsbFocusCoexistence.keepOnFocusLoss(UsbFocusRuntime.eligible(),change);
                    HostRuntime.log("HOST_AUDIO_FOCUS","change="+change+" appVisible="+HostForegroundPlayback.visible()
                        +" foregroundService="+HostForegroundPlayback.foreground()+" usbCoexist="+coexist+" respected="+!coexist);
                    if(coexist){
                        // Skip only this verified Apple media-focus pause; do not block
                        // MediaSession/user pause, phone mode, platform mute, or local output.
                        q.setResult(null);
                    }else if(change==-1||change==-2)HostForegroundPlayback.playerIntent(false);
                }
            });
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
        HostAudioCompatibility.Result discovered=HostAudioCompatibility.discover(p.classLoader);
        int installed=0;
        for(HostAudioCompatibility.Candidate candidate:discovered.candidates){
            try{
                java.util.Set<XC_MethodHook.Unhook> hooks=XposedBridge.hookAllConstructors(candidate.renderer,new XC_MethodHook(){
                    protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable()&&HostRuntime.context!=null)installAudioRouter(candidate,q.thisObject);}
                });
                if(hooks!=null&&!hooks.isEmpty()){installed++;HostRuntime.log("RENDERER_CANDIDATE","class="+candidate.renderer.getName()+" sinkField="+candidate.sink.getName());}
            }catch(Throwable e){HostRuntime.log("RENDERER_HOOK_REJECTED",candidate.renderer.getName()+" "+e.getClass().getSimpleName());}
        }
        HostRuntime.rendererCandidateAvailable=installed>0;
        HostRuntime.rendererProbeComplete=true;
        HostRuntime.audioCompatibilityError=installed>0?"":discovered.reason;
        HostRuntime.log(installed>0?"AUDIO_COMPAT_PROBE_READY":"AUDIO_COMPAT_PROBE_UNAVAILABLE",
            "candidates="+installed+" "+discovered.reason+"; unknown release labels use the same ABI checks");
        RuntimeIdentity.liveRouteHook=installed>0;
    }

    private static void initializeSafely(String event,Runnable task){
        try{task.run();}
        catch(Throwable error){
            if(error instanceof VirtualMachineError||error instanceof ThreadDeath)throw (Error)error;
            HostRuntime.log(event,error.getClass().getSimpleName()+": "+error.getMessage());
        }
    }

    private static void installAudioRouter(HostAudioCompatibility.Candidate candidate,Object renderer){
        Object original=null;boolean replaced=false;
        try{
            Bundle b=HostRuntime.config;
            try{b=HostRuntime.read();HostRuntime.applyConfiguration(b);}
            catch(Throwable temporarilyHidden){HostRuntime.log("LIVE_ROUTE_CONFIG_DEFERRED","Installing a transparent router; provider may become visible later");}
            android.content.pm.PackageInfo app=HostApp.requireInstalled(HostRuntime.context);
            original=candidate.sink.get(renderer);
            if(original!=null&&MemoryBridge.NAME.equals(original.getClass().getName()))return;
            HostAudioCompatibility.requireOriginalSink(original,candidate.iface.getClassLoader());
            Object replacement=LiveAudioSink.create(renderer,original,candidate.iface);
            if(!candidate.sink.getType().isInstance(replacement))throw new IllegalStateException("AudioSink bridge type mismatch");
            candidate.sink.set(renderer,replacement);
            replaced=true;
            if(candidate.sink.get(renderer)!=replacement)throw new IllegalStateException("AudioSink bridge was not retained");
            String policy=Compatibility.supportPolicy(app.versionName,app.getLongVersionCode());
            HostRuntime.log("AUDIO_COMPAT_ACCEPTED","release="+String.valueOf(app.versionName)+" code="+app.getLongVersionCode()+" policy="+policy+" renderer="+candidate.renderer.getSimpleName()+" field="+candidate.sink.getName());
            HostRuntime.report("Apple 音频接口匹配，已安装透明实时路由；"+policy+"。USB 硬件输出仍需实际验证。");
        }catch(Throwable e){
            if(e instanceof VirtualMachineError||e instanceof ThreadDeath)throw (Error)e;
            if(replaced)try{candidate.sink.set(renderer,original);}catch(Throwable rollback){HostRuntime.log("ROUTER_ROLLBACK_FAILED",rollback.getClass().getSimpleName());}
            HostRuntime.log("AUDIO_COMPAT_REJECTED",candidate.renderer.getName()+" "+e.getClass().getSimpleName()+": "+e.getMessage()+"; original sink retained");
            if(LiveRouteState.get().usb){
                PlaybackSafety.trip("host_abi_mismatch",e,"USB requested but no verified Apple AudioSink; do not route to speaker");
            }
        }
    }
}
