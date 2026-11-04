package cn.cxits.amenhancer;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.widget.PopupWindow;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;

/**
 * Observational, fail-closed Apple Music 7.0.0/1614 ABI probe.
 *
 * These are ABI facts, NOT a runtime compatibility grant. In particular, the
 * 7.0 lyrics menu and settings are structurally different from 6.5.3, and
 * 7.0's MediaApi service has not been authorized for our cached library jobs.
 * No hook, user preference, network request or audio output is changed here.
 */
final class AppleMusic700Abi {
    static final String VERSION="7.0.0";
    static final long CODE=1614L;
    private static boolean examined;
    private AppleMusic700Abi(){}

    static final class Facts {
        final boolean identity,audioSink,lyricsCore,lyricsFragment,settings2,oldMenu,oldPreferences,legacyMediaApi;
        Facts(boolean identity,boolean audioSink,boolean lyricsCore,boolean lyricsFragment,boolean settings2,
              boolean oldMenu,boolean oldPreferences,boolean legacyMediaApi){
            this.identity=identity;this.audioSink=audioSink;this.lyricsCore=lyricsCore;
            this.lyricsFragment=lyricsFragment;this.settings2=settings2;
            this.oldMenu=oldMenu;this.oldPreferences=oldPreferences;this.legacyMediaApi=legacyMediaApi;
        }
        /** Structure is insufficient for enabling account, menu, or JNI hooks. */
        boolean fullyCompatible(){return false;}
        String diagnostics(){
            return "release=7.0.0/1614 audioSinkContract="+audioSink
                +" lyricsNativeContract="+lyricsCore+" lyricsFragment700="+lyricsFragment
                +" settings2Compose="+settings2+" legacyLyricsMenu="+oldMenu
                +" legacyPreferences="+oldPreferences+" legacyMediaApi="+legacyMediaApi
                +" staticMethodProbeOnly=true runtimeFeaturesValidated=false verifiedAllFeatures=false";
        }
    }
    static boolean isExact700(String version,long code){
        return VERSION.equals(version)&&CODE==code;
    }
    /** Classloader-only observation for the early pre-attach hook bootstrap.
     * Fail open only on an unmistakable 7.0 fragment signature, not a version
     * string, user locale or guessed obfuscated class name. */
    static boolean hasMigratedLyricsFragment(ClassLoader loader){
        if(loader==null)return false;
        try{
            Class<?> cls=Class.forName("com.apple.android.music.player.fragment.PlayerLyricsViewFragment",false,loader);
            Class<?> ptr=Class.forName(ContentLanguageLyricsNative.POINTER,false,loader);
            if(!validField(cls,"l1",PopupWindow.class)
                    ||method(cls,"F2",ptr).getReturnType()!=void.class)return false;
            try{cls.getDeclaredMethod("R2",ptr);return false;}
            catch(NoSuchMethodException exact700Shape){return true;}
        }catch(Exception|LinkageError unsupported){return false;}
    }
    private static boolean exists(ClassLoader loader,String name){
        try{Class.forName(name,false,loader);return true;}
        catch(ClassNotFoundException|LinkageError unavailable){return false;}
    }
    private static boolean validField(Class<?> cls,String name,Class<?> expected){
        try{Field f=cls.getDeclaredField(name);
            return !Modifier.isStatic(f.getModifiers())&&f.getType()==expected;
        }catch(NoSuchFieldException missing){return false;}
    }
    private static Method method(Class<?> cls,String name,Class<?>... params)throws Exception{
        return cls.getDeclaredMethod(name,params);
    }
    static Facts probe(boolean exactRelease,ClassLoader loader){
        if(!exactRelease||loader==null)return new Facts(false,false,false,false,false,false,false,false);
        boolean audio=false,lyrics=false,fragment=false,settings=false,oldMenu=false,oldPreferences=false,oldApi=false;
        try{
            Class<?> sink=Class.forName("com.google.android.exoplayer2.audio.AudioSink",false,loader);
            Class<?> standard=Class.forName("com.google.android.exoplayer2.audio.DefaultAudioSink",false,loader);
            Class<?> renderer=Class.forName("com.apple.android.music.playback.renderer.SVAudioRendererV2",false,loader);
            audio=sink.isAssignableFrom(standard)&&sink.isInterface()
                &&validField(renderer,"audioSink",sink)
                &&method(sink,"handleBuffer",ByteBuffer.class,long.class).getReturnType()==boolean.class
                &&method(sink,"configure",int.class,int.class,int.class,int.class,int[].class,int.class,int.class).getReturnType()==void.class;
        }catch(Exception|LinkageError unsupported){}
        try{
            Class<?> parser=Class.forName(ContentLanguageLyricsNative.PARSER,false,loader);
            Class<?> ptr=Class.forName(ContentLanguageLyricsNative.POINTER,false,loader);
            Class<?> nativeSong=Class.forName(ContentLanguageLyricsNative.SONG,false,loader);
            Class<?> vm=Class.forName("com.apple.android.music.player.viewmodel.PlayerLyricsViewModel",false,loader);
            Class<?> item=Class.forName("com.apple.android.music.model.PlaybackItem",false,loader);
            lyrics=method(parser,"songInfoFromTTML",String.class).getReturnType()==ptr
                &&method(vm,"loadLyrics",item).getReturnType()==void.class
                &&method(vm,"getCurrentSystemLyricsLanguage").getReturnType()==String.class
                &&method(nativeSong,"setTranslation",String.class).getReturnType()==boolean.class
                &&method(nativeSong,"hasTranslation",String.class).getReturnType()==boolean.class;
            Class<?> view=Class.forName("com.apple.android.music.player.fragment.PlayerLyricsViewFragment",false,loader);
            fragment=lyrics&&validField(view,"f1",ptr)&&validField(view,"m1",vm)
                &&validField(view,"l1",PopupWindow.class)
                &&method(view,"F2",ptr).getReturnType()==void.class
                &&method(view,"u2",ptr).getReturnType()==boolean.class
                &&method(view,"t2",ptr).getReturnType()==boolean.class;
        }catch(Exception|LinkageError unsupported){}
        try{
            Class<?> setting=Class.forName("com.apple.android.music.settings2.fragment.SettingsFragment",false,loader);
            for(Method m:setting.getDeclaredMethods())
                if(m.getName().equals("PageContent")&&m.getParameterTypes().length==2)settings=true;
        }catch(Exception|LinkageError unsupported){}
        try{
            Class<?> old=Class.forName("com.apple.android.music.player.fragment.d0",false,loader);
            oldMenu=method(old,"onClick",android.view.View.class).getReturnType()==void.class;
        }catch(Exception|LinkageError unsupported){}
        oldPreferences=exists(loader,"com.apple.android.music.utils.AppSharedPreferences");
        oldApi=exists(loader,"u8.E");
        return new Facts(true,audio,lyrics,fragment,settings,oldMenu,oldPreferences,oldApi);
    }
    static synchronized void inspect(Context context,ClassLoader loader){
        if(examined||context==null||loader==null)return;
        examined=true;
        try{
            PackageInfo host=context.getPackageManager().getPackageInfo("com.apple.android.music",0);
            if(!isExact700(host.versionName,host.getLongVersionCode()))return;
            Facts facts=probe(true,loader);
            HostRuntime.log("HOST_700_ABI_FACTS",facts.diagnostics());
            if(!facts.audioSink)
                HostRuntime.log("HOST_700_AUDIO_FAIL_CLOSED","audio sink structure not verified");
            // The existing independent renderer discovery still owns any
            // actual audio-route permission. These facts never enable it.
            if(facts.lyricsCore&&facts.lyricsFragment)
                HostRuntime.log("HOST_700_LYRICS_PORT_NEEDED","native core verified; 6.5.3 menu/settings hooks are incompatible");
        }catch(Throwable unavailable){
            if(unavailable instanceof VirtualMachineError||unavailable instanceof ThreadDeath)throw (Error)unavailable;
            HostRuntime.log("HOST_700_ABI_UNAVAILABLE",unavailable.getClass().getSimpleName());
        }
    }
}
