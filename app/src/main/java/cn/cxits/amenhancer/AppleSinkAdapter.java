package cn.cxits.amenhancer;

import android.media.AudioManager;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.*;

/** Strict ExoPlayer 2 PCM contract, reusable across Apple releases with the same verified ABI. */
final class AppleSinkAdapter implements InvocationHandler {
    static final String SINK="com.google.android.exoplayer2.audio.AudioSink";
    private static final Set<String> METHODS=new HashSet<>(Arrays.asList("configure","disableTunneling","enableTunnelingV21","flush","getCurrentPositionUs","getPlaybackParameters","handleBuffer","handleDiscontinuity","hasPendingData","isEnded","pause","play","playToEndOfStream","reset","setAudioAttributes","setAudioSessionId","setAuxEffectInfo","setListener","setPlaybackParameters","setVolume","supportsOutput"));
    private final Object renderer,defaults;
    private final ClassLoader loader;
    private final SinkEngine engine;
    private Object listener;
    private int sessionId;
    private final Field soundCheck,sourceFormat,vocals;
    private final Method vocalMode;
    private long lastSourceCheck;
    private boolean reportedFault;
    private PcmFormat lastFormat;
    private long lastPosition=Long.MIN_VALUE;
    private boolean firstPcmLogged;
    static Object create(Object renderer,Class<?> iface) throws Exception {
        validate(iface);
        AppleSinkAdapter a=new AppleSinkAdapter(renderer,iface.getClassLoader(),UsbRenderCoordinator::open);
        return MemoryBridge.create(a,iface.getClassLoader());
    }
    static void validate(Class<?> c)throws Exception{
        if(!c.isInterface())throw new IllegalArgumentException("AudioSink is no longer an interface");
        Set<String> expected=new HashSet<>(Arrays.asList(
            "configure(int,int,int,int,[I,int,int):void", "disableTunneling():void", "enableTunnelingV21(int):void",
            "flush():void", "getCurrentPositionUs(boolean):long",
            "getPlaybackParameters():com.google.android.exoplayer2.PlaybackParameters",
            "handleBuffer(java.nio.ByteBuffer,long):boolean", "handleDiscontinuity():void",
            "hasPendingData():boolean", "isEnded():boolean", "pause():void", "play():void",
            "playToEndOfStream():void", "reset():void",
            "setAudioAttributes(com.google.android.exoplayer2.audio.AudioAttributes):void",
            "setAudioSessionId(int):void", "setAuxEffectInfo(com.google.android.exoplayer2.audio.AuxEffectInfo):void",
            "setListener(com.google.android.exoplayer2.audio.AudioSink$Listener):void",
            "setPlaybackParameters(com.google.android.exoplayer2.PlaybackParameters):void",
            "setVolume(float):void", "supportsOutput(int,int):boolean"));
        Set<String> actual=new HashSet<>();
        Set<String> unsupportedAbstract=new HashSet<>();
        for(Method m:c.getMethods()){
            StringBuilder key=new StringBuilder(m.getName()).append('(');
            Class<?>[] types=m.getParameterTypes();
            for(int n=0;n<types.length;n++){if(n>0)key.append(',');key.append(types[n].getName());}
            key.append("):").append(m.getReturnType().getName());String signature=key.toString();actual.add(signature);
            // Extra default/static methods are already implemented by the host interface.
            // Extra abstract methods cannot be provided by our compiled concrete DEX bridge.
            if(!expected.contains(signature)&&Modifier.isAbstract(m.getModifiers()))unsupportedAbstract.add(signature);
        }
        if(!actual.containsAll(expected)||!unsupportedAbstract.isEmpty())
            throw new IllegalArgumentException("AudioSink ABI mismatch: missing="+difference(expected,actual)+" extraAbstract="+unsupportedAbstract);
    }
    private static Set<String> difference(Set<String> required,Set<String> actual){Set<String> missing=new HashSet<>(required);missing.removeAll(actual);return missing;}
    private AppleSinkAdapter(Object r,ClassLoader cl,SinkEngine.Factory factory)throws Exception{
        renderer=r;loader=cl;listener=r;
        defaults=Class.forName("com.google.android.exoplayer2.PlaybackParameters",false,cl).getField("DEFAULT").get(null);
        RendererCompatibility.validateGuardFields(r.getClass());
        soundCheck=RendererCompatibility.requiredField(r.getClass(),"isSoundCheckEnabled");
        sourceFormat=RendererCompatibility.requiredField(r.getClass(),"inputFormat");
        vocals=RendererCompatibility.requiredField(r.getClass(),"vocalAttenuationStateProvider");
        vocalMode=RendererCompatibility.vocalMode(vocals.getType(),cl);
        if(vocalMode.getParameterCount()!=0||(vocalMode.getReturnType()!=int.class&&vocalMode.getReturnType()!=Integer.class))
            throw new IllegalStateException("Vocal guard ABI changed");
        engine=new SinkEngine(factory);
    }
    private void sourceGuard(boolean force)throws Exception{
        long now=android.os.SystemClock.elapsedRealtime();if(!force&&now-lastSourceCheck<250)return;lastSourceCheck=now;
        // Apple computes Sound Check before calling AudioSink.setVolume. Preserve that gain, not a boolean veto.
        HostRuntime.noteSoundCheck(soundCheck.getBoolean(renderer));
        Object v=vocals.get(renderer);if(v!=null&&((Integer)vocalMode.invoke(v))!=0)throw new IllegalStateException("Strict USB mode does not support Sing/vocal attenuation");
        Object f=sourceFormat.get(renderer);if(f!=null){Object mime=f.getClass().getField("sampleMimeType").get(f);String s=String.valueOf(mime);if(s.contains("eac3")||s.contains("ac3")||s.contains("ac4"))throw new IllegalStateException("Dolby/Atmos is outside the stereo lossless profile");}
    }
    private void notifySession(){
        if(sessionId==0)sessionId=((AudioManager)HostRuntime.context.getSystemService("audio")).generateAudioSessionId();
        callListener("onAudioSessionId",new Class<?>[]{int.class},sessionId);
    }
    private void callListener(String name,Class<?>[] types,Object... args){if(listener==null)return;try{listener.getClass().getMethod(name,types).invoke(listener,args);}catch(Throwable e){HostRuntime.log("LISTENER",name+" "+e.getClass().getSimpleName());}}
    public Object invoke(Object proxy,Method m,Object[] a)throws Throwable{
        String name=m.getName();if(m.getDeclaringClass()==Object.class){if(name.equals("equals"))return proxy==a[0];if(name.equals("hashCode"))return System.identityHashCode(proxy);return "AM Enhancer audio sink";}
        if(PlaybackSafety.blocked())return blockedResult(name,a);
        try{
            switch(name){
                case "configure":firstPcmLogged=false;HostRuntime.log("PCM_CONFIGURE_REQUEST","encoding="+a[0]+" channels="+a[1]+" rate="+a[2]+" trimStart="+a[5]+" trimEnd="+a[6]);sourceGuard(true);PcmFormat f=new PcmFormat((Integer)a[0],(Integer)a[1],(Integer)a[2],(int[])a[4],(Integer)a[5],(Integer)a[6]);lastFormat=f;engine.configure(f);notifySession();HostRuntime.report("Apple 解码输出已接管："+f+"；delay="+f.trimStart+" padding="+f.trimEnd);return null;
                case "handleBuffer":sourceGuard(false);if(!firstPcmLogged&&((ByteBuffer)a[0]).hasRemaining()){firstPcmLogged=true;HostRuntime.log("FIRST_PCM_INPUT","bytes="+((ByteBuffer)a[0]).remaining()+" ptsUs="+a[1]+" content_recorded=false");}return engine.handle((ByteBuffer)a[0],(Long)a[1]);
                case "getCurrentPositionUs":long pos=engine.position();if(pos!=Long.MIN_VALUE)lastPosition=pos;return pos;
                case "hasPendingData":return engine.pending();
                case "isEnded":return engine.ended();
                case "playToEndOfStream":engine.end();return null;
                case "play":HostRuntime.log("SINK_PLAY","format="+(lastFormat==null?"unknown":lastFormat.toString()));engine.play();return null;
                case "pause":HostRuntime.log("SINK_PAUSE","format="+(lastFormat==null?"unknown":lastFormat.toString())+" foregroundService="+HostForegroundPlayback.foreground()+" appVisible="+HostForegroundPlayback.visible());engine.pause();return null;
                case "flush":HostRuntime.log("SINK_FLUSH","format="+(lastFormat==null?"unknown":lastFormat.toString()));engine.flush();lastPosition=Long.MIN_VALUE;return null;
                case "reset":HostRuntime.log("SINK_RESET","output lifecycle reset; fault latch not cleared");engine.reset();reportedFault=false;lastPosition=Long.MIN_VALUE;lastFormat=null;return null;
                case "handleDiscontinuity":engine.discontinuity();callListener("onPositionDiscontinuity",new Class<?>[0]);return null;
                case "setVolume":float requested=(Float)a[0];engine.volume(requested);HostRuntime.noteSoundCheck(soundCheck.getBoolean(renderer));HostRuntime.noteGain(requested,VolumePolicy.normalize(requested));return null;
                case "setListener":listener=a[0];return null;
                case "setAudioSessionId":sessionId=(Integer)a[0];return null;
                case "setPlaybackParameters":if(!defaults.equals(a[0]))throw new IllegalStateException("Speed/pitch/silence skipping is not supported in strict mode");return null;
                case "getPlaybackParameters":return defaults;
                case "setAuxEffectInfo":if(a[0]!=null&&a[0].getClass().getField("effectId").getInt(a[0])!=0)throw new IllegalStateException("Audio effects require ordinary playback mode");return null;
                case "setAudioAttributes":case "disableTunneling":return null;
                case "enableTunnelingV21":throw new IllegalStateException("Tunneled playback is not supported");
                case "supportsOutput":return ((Integer)a[0]==-1||(Integer)a[0]==2)&&PcmFormat.normalize((Integer)a[1])!=0;
                default:throw new IllegalStateException("Unimplemented AudioSink method "+name);
            }
        }catch(Throwable raw){
            if(raw instanceof VirtualMachineError||raw instanceof ThreadDeath)throw raw;
            Throwable error=raw instanceof InvocationTargetException?((InvocationTargetException)raw).getCause():raw;
            String stage=error instanceof OutputSetupException?((OutputSetupException)error).phase:name;
            String info="format="+(lastFormat==null?"unknown":lastFormat.toString())+" method="+name;
            PlaybackSafety.trip(stage,error,info);
            if(!reportedFault){reportedFault=true;try{engine.fail("USB output fault: "+error.getMessage());}catch(Throwable closing){HostRuntime.log("FAULT_CLEANUP_FAILED",closing.getClass().getSimpleName());}}
            return blockedResult(name,a);
        }
    }
    /** Block, do not consume or signal EOS; pause is requested separately on the player's owning looper. */
    private Object blockedResult(String name,Object[] a){
        if(name.equals("handleBuffer")||name.equals("isEnded")||name.equals("hasPendingData"))return false;
        if(name.equals("getCurrentPositionUs"))return lastPosition;
        if(name.equals("getPlaybackParameters"))return defaults;
        // Advertising a different renderer capability on every retry would itself cause track errors.
        if(name.equals("supportsOutput"))return ((Integer)a[0]==-1||(Integer)a[0]==2)&&PcmFormat.normalize((Integer)a[1])!=0;
        if(name.equals("setListener")){listener=a[0];return null;}
        if(name.equals("reset")){try{engine.reset();}catch(Throwable ignored){}return null;}
        if(name.equals("pause")){try{engine.pause();}catch(Throwable ignored){}return null;}
        return null;
    }
}
