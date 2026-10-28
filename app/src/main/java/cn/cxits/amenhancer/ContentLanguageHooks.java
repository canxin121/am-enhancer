package cn.cxits.amenhancer;

import android.os.Bundle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Opt-in, per-media-request localization + official lyric target; never touches app/UI Locale. */
final class ContentLanguageHooks {
    private static volatile String catalog="",lyrics="";
    private static long languageRevision=-1;
    private static final Map<Object,String> originalLyricLanguages=Collections.synchronizedMap(new WeakHashMap<>());
    private static final AtomicInteger lyricReports=new AtomicInteger();
    private ContentLanguageHooks(){}
    static synchronized void onConfig(Bundle state){
        if(state==null)return;
        Bundle selected=state.getBundle("contentLanguages");
        if(selected==null)return;
        long incoming=selected.getLong("revision",0);
        if(incoming<languageRevision)return;languageRevision=incoming;
        catalog=ContentLanguagePreferences.safe(selected.getString("catalogLanguage",""));
        lyrics=ContentLanguagePreferences.safe(selected.getString("lyricTranslationLanguage",""));
        ContentLanguageRequestHooks.onConfig(state);
        ContentLanguageRuntime.onConfig(state);
    }
    static void install(ClassLoader loader){
        try{ContentLanguageRequestHooks.install(loader);}catch(Throwable e){
            if(e instanceof VirtualMachineError||e instanceof ThreadDeath)throw (Error)e;
            HostRuntime.log("CATALOG_LANGUAGE_HOOK_UNAVAILABLE",e.getClass().getSimpleName());
        }
        try{ContentLanguageRuntime.install(loader);}catch(Throwable e){
            if(e instanceof VirtualMachineError||e instanceof ThreadDeath)throw (Error)e;
            HostRuntime.log("CONTENT_DISPLAY_HOOK_UNAVAILABLE",e.getClass().getSimpleName());
        }
        try{installLyrics(loader);}catch(Throwable e){
            if(e instanceof VirtualMachineError||e instanceof ThreadDeath)throw (Error)e;
            HostRuntime.log("LYRIC_LANGUAGE_HOOK_UNAVAILABLE",e.getClass().getSimpleName());
        }
    }
    private static void installLyrics(ClassLoader loader)throws Exception{
        Class<?> viewModel=Class.forName("com.apple.android.music.player.viewmodel.PlayerLyricsViewModel",false,loader);
        Field current=viewModel.getDeclaredField("currentSystemLyricsLanguage");
        if(current.getType()!=String.class||Modifier.isStatic(current.getModifiers()))
            throw new IllegalStateException("Unexpected player lyric locale contract");
        Method getter=viewModel.getDeclaredMethod("getCurrentSystemLyricsLanguage");
        Method setter=viewModel.getDeclaredMethod("setCurrentSystemLyricsLanguage",String.class);
        if(getter.getReturnType()!=String.class||setter.getReturnType()!=void.class)
            throw new IllegalStateException("Unexpected player lyric language accessors");
        boolean hasLoader=false;
        for(Method method:viewModel.getDeclaredMethods())if("loadLyrics".equals(method.getName())&&method.getParameterCount()==1)hasLoader=true;
        if(!hasLoader)throw new IllegalStateException("Lyrics loading contract not present");
        current.setAccessible(true);
        XposedBridge.hookAllConstructors(viewModel,new XC_MethodHook(){
            protected void afterHookedMethod(MethodHookParam q){if(!q.hasThrowable())applyLyricPreference(current,q.thisObject);}
        });
        XposedBridge.hookAllMethods(viewModel,"loadLyrics",new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam q){applyLyricPreference(current,q.thisObject);}
        });
        XposedBridge.hookMethod(setter,new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam q){if(!lyrics.isEmpty()&&q.args.length==1)q.args[0]=lyrics;}
        });
        HostRuntime.log("LYRIC_EXPERIMENT_INSTALLED","viewmodel_preference_only=true final_request_and_display_unverified=true");
    }
    private static void applyLyricPreference(Field field,Object owner){
        String tag=lyrics;
        try{
            if(tag.isEmpty()){
                synchronized(originalLyricLanguages){
                    if(originalLyricLanguages.containsKey(owner)){
                        String original=originalLyricLanguages.remove(owner);
                        if(original!=null)field.set(owner,original);
                    }
                }
                return;
            }
            if(!tag.equals(field.get(owner))){
                synchronized(originalLyricLanguages){
                    if(!originalLyricLanguages.containsKey(owner))originalLyricLanguages.put(owner,(String)field.get(owner));
                }
                field.set(owner,tag);
                if(lyricReports.getAndIncrement()<6)HostRuntime.log("LYRIC_LANGUAGE_REQUESTED","preferred="+tag+" server_availability_not_guaranteed=true");
            }
        }catch(Throwable e){
            if(e instanceof VirtualMachineError||e instanceof ThreadDeath)throw (Error)e;
            if(lyricReports.getAndIncrement()<6)HostRuntime.log("LYRIC_LANGUAGE_SKIPPED",e.getClass().getSimpleName());
        }
    }
}
