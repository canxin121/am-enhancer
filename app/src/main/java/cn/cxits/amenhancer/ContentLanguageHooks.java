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
    private static final Map<Object,String> originalLyricLanguages=Collections.synchronizedMap(new WeakHashMap<>());
    private static final AtomicInteger catalogReports=new AtomicInteger(),lyricReports=new AtomicInteger();
    private ContentLanguageHooks(){}
    static void onConfig(Bundle state){
        if(state==null)return;
        Bundle selected=state.getBundle("contentLanguages");
        if(selected==null)return;
        catalog=ContentLanguagePreferences.safe(selected.getString("catalogLanguage",""));
        lyrics=ContentLanguagePreferences.safe(selected.getString("lyricTranslationLanguage",""));
    }
    static void install(ClassLoader loader){
        try{installCatalog(loader);}catch(Throwable e){
            if(e instanceof VirtualMachineError||e instanceof ThreadDeath)throw (Error)e;
            HostRuntime.log("CATALOG_LANGUAGE_HOOK_UNAVAILABLE",e.getClass().getSimpleName());
        }
        try{installLyrics(loader);}catch(Throwable e){
            if(e instanceof VirtualMachineError||e instanceof ThreadDeath)throw (Error)e;
            HostRuntime.log("LYRIC_LANGUAGE_HOOK_UNAVAILABLE",e.getClass().getSimpleName());
        }
    }
    private static void installCatalog(ClassLoader loader)throws Exception{
        Class<?> builder=Class.forName("com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd$Builder",false,loader);
        Class<?> mediaEntity=Class.forName("com.apple.android.music.mediaapi.models.MediaEntity",false,loader);
        Method href=mediaEntity.getMethod("getHref");
        if(href.getReturnType()!=String.class||href.getParameterCount()!=0)
            throw new IllegalStateException("Unexpected catalog resource href accessor");
        Field entity=builder.getDeclaredField("mediaEntity"),url=builder.getDeclaredField("url"),params=builder.getDeclaredField("urlQueryParams");
        if(entity.getType()!=mediaEntity||url.getType()!=String.class||!Map.class.isAssignableFrom(params.getType())||
           Modifier.isStatic(entity.getModifiers())||Modifier.isStatic(url.getModifiers())||Modifier.isStatic(params.getModifiers()))
            throw new IllegalStateException("Unexpected media query builder fields");
        Method build=builder.getDeclaredMethod("build");
        if(!"com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd".equals(build.getReturnType().getName()))
            throw new IllegalStateException("Unexpected query builder return type");
        entity.setAccessible(true);url.setAccessible(true);params.setAccessible(true);
        XposedBridge.hookMethod(build,new XC_MethodHook(){
            @SuppressWarnings("unchecked") protected void beforeHookedMethod(MethodHookParam q){
                String tag=catalog;
                if(tag.isEmpty())return;
                try{
                    Object target=entity.get(q.thisObject);
                    if(target==null)return;
                    Object existing=params.get(q.thisObject);
                    if(existing!=null&&!(existing instanceof Map))return;
                    Map<String,String> original=(Map<String,String>)existing;
                    // Apple media entities carry an API 'href' independently of their
                    // public/share 'url'. Do not mistake a music.apple.com page link
                    // for a catalog endpoint or modify navigation requests.
                    String resourceHref=(String)href.invoke(target);
                    String requestUrl=ContentLanguagePolicy.isCatalogMetadataUrl(resourceHref)?resourceHref:(String)url.get(q.thisObject);
                    Map<String,String> preferred=ContentLanguagePolicy.localizedQuery(requestUrl,target.getClass().getName(),original,tag);
                    if(preferred==original)return;
                    params.set(q.thisObject,preferred);
                    if(catalogReports.getAndIncrement()<6)HostRuntime.log("CATALOG_LANGUAGE_REQUESTED","type="+target.getClass().getSimpleName()+" tag="+tag+" storefront_unchanged=true user_interface_unchanged=true");
                }catch(Throwable e){
                    if(e instanceof VirtualMachineError||e instanceof ThreadDeath)throw (Error)e;
                    if(catalogReports.getAndIncrement()<6)HostRuntime.log("CATALOG_LANGUAGE_SKIPPED",e.getClass().getSimpleName());
                }
            }
        });
        HostRuntime.log("CATALOG_LANGUAGE_HOOK_READY","verified mediaapi catalog query builder only");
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
        HostRuntime.log("LYRIC_LANGUAGE_HOOK_READY","verified PlayerLyricsViewModel only; original lyrics and timing preserved");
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
