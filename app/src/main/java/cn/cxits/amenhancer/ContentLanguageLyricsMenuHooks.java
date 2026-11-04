package cn.cxits.amenhancer;

import android.content.pm.PackageInfo;
import java.lang.reflect.*;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** The audited 6.5.3 popup rechecks system languages instead of the projected availability.
 * Scope only its synchronous material queries; native preferences and callbacks stay intact. */
final class ContentLanguageLyricsMenuHooks {
    private static final String PLAYER="com.apple.android.music.player.fragment.PlayerLyricsViewFragment";
    private static final String CLICK="com.apple.android.music.player.fragment.d0";
    private static final String VM="com.apple.android.music.player.viewmodel.PlayerLyricsViewModel";
    private static final String LOCALE="com.apple.android.music.playback.util.LocaleUtil";
    private static final String VECTOR="com.apple.android.mediaservices.javanative.common.StringVector$StringVectorNative";
    private static final ThreadLocal<Frame> frames=new ThreadLocal<>();
    private static final AtomicLong failures=new AtomicLong();
    private static final AtomicLong sourceMenuEvents=new AtomicLong();
    private static Field fragmentField,pointerField,vmField,popupField;
    private static boolean installed;
    private static volatile boolean ready;
    private ContentLanguageLyricsMenuHooks(){}

    static synchronized void install(ClassLoader loader){
        if(installed)return;installed=true;
        try{
            Class<?> player=Class.forName(PLAYER,false,loader),click=Class.forName(CLICK,false,loader);
            Class<?> vm=Class.forName(VM,false,loader),pointer=Class.forName(ContentLanguageLyricsNative.POINTER,false,loader);
            Class<?> vector=Class.forName(VECTOR,false,loader),locale=Class.forName(LOCALE,false,loader);
            Field fragment=click.getDeclaredField("a"),song=player.getDeclaredField("a1"),owner=player.getDeclaredField("h1");
            Method onClick=click.getDeclaredMethod("onClick",Class.forName("android.view.View",false,loader));
            Method match=locale.getDeclaredMethod("matchToSystemLyricsScript",vector);
            if(fragment.getType()!=player||song.getType()!=pointer||owner.getType()!=vm
                    ||Modifier.isStatic(fragment.getModifiers())||Modifier.isStatic(song.getModifiers())||Modifier.isStatic(owner.getModifiers())
                    ||Modifier.isStatic(onClick.getModifiers())||onClick.getReturnType()!=void.class
                    ||!Modifier.isStatic(match.getModifiers())||match.getReturnType()!=String.class
                    ||vector.getMethod("size").getReturnType()!=long.class
                    ||vector.getMethod("get",long.class).getReturnType()!=String.class)
                throw new NoSuchMethodException("Lyric popup ABI");
            fragment.setAccessible(true);song.setAccessible(true);owner.setAccessible(true);
            fragmentField=fragment;pointerField=song;vmField=owner;
            // The source-picker is optional. Exact 6.5.3 menu construction
            // stores its PopupWindow in g1, while the original two callbacks
            // and their preference setters must be left intact.
            try{
                Field popup=player.getDeclaredField("g1");
                if(popup.getType()==Class.forName("android.widget.PopupWindow",false,loader)){
                    popup.setAccessible(true);popupField=popup;
                }
            }catch(Exception notSupported){popupField=null;}
            XposedBridge.hookMethod(onClick,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){enter(p.thisObject);}
                protected void afterHookedMethod(MethodHookParam p){
                    try{if(!p.hasThrowable())appendSources();}
                    finally{leave();}
                }
            });
            XposedBridge.hookMethod(match,new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){projectPronunciation(p);}
            });
            ready=true;
            installToggleFeedback(loader,player,false);
            installToggleFeedback(loader,player,true);
            HostRuntime.log("CONTENT_LYRIC_MENU_HOOK_INSTALLED","profile=6.5.3/1599 synchronous_scope=true preferences_unchanged=true");
        }catch(Throwable failure){report(failure);}
    }

    private static final class ToggleFrame {
        final ToggleFrame previous;final Object popup;final boolean opening;
        ToggleFrame(ToggleFrame previous,Object popup,boolean opening){
            this.previous=previous;this.popup=popup;this.opening=opening;
        }
    }
    /** Optional feedback around the two audited user callbacks. Observing a
     * native setter would also catch automatic binding and is not user intent. */
    private static void installToggleFeedback(ClassLoader loader,Class<?> player,boolean translation){
        try{
            Class<?> callback=Class.forName(translation?
                "com.apple.android.music.player.fragment.g0":"com.apple.android.music.player.fragment.f0",false,loader);
            Class<?> popupType=Class.forName("android.widget.PopupWindow",false,loader);
            Field owner=callback.getDeclaredField(translation?"c":"b"),
                popup=callback.getDeclaredField(translation?"b":"a");
            Field branch=translation?callback.getDeclaredField("a"):null;
            Method invoke=callback.getDeclaredMethod("invoke",Object.class);
            if(Modifier.isStatic(invoke.getModifiers())||invoke.getReturnType()!=Object.class
                    ||(translation?(owner.getType()!=Object.class||popup.getType()!=Object.class
                        ||branch.getType()!=int.class):(owner.getType()!=player||popup.getType()!=popupType)))
                throw new NoSuchMethodException("Lyric toggle ABI");
            owner.setAccessible(true);popup.setAccessible(true);
            if(branch!=null)branch.setAccessible(true);
            ThreadLocal<ToggleFrame> active=new ThreadLocal<>();
            XposedBridge.hookMethod(invoke,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    ToggleFrame previous=active.get();active.set(new ToggleFrame(previous,null,false));
                    try{
                        if(!auditedHost()||p.args==null||p.args.length!=1||!(p.args[0] instanceof android.view.View)
                                ||branch!=null&&branch.getInt(p.thisObject)!=0)return;
                        Object fragment=owner.get(p.thisObject),window=popup.get(p.thisObject);
                        if(!player.isInstance(fragment)||!popupType.isInstance(window))return;
                        Object vm=vmField.get(fragment),pointer=pointerField.get(fragment);
                        ContentLanguageLyricsHooks.ExternalMenuSong song=
                            ContentLanguageLyricsHooks.trustedExternalMenu(vm,pointer);
                        if(song==null||!song.current())return;
                        Object live=ContentLanguageLyricsNative.call(vm,translation?
                            "getTranslationSelectedLiveResult":"getPronunciationSelectedLiveResult");
                        Object value=live==null?null:ContentLanguageLyricsNative.call(live,"getValue");
                        if(value instanceof Boolean)
                            active.set(new ToggleFrame(previous,window,!((Boolean)value)));
                    }catch(Throwable failure){report(failure);}
                }
                @Override protected void afterHookedMethod(MethodHookParam p){
                    ToggleFrame frame=active.get();
                    try{
                        if(frame==null||frame.popup==null||p.hasThrowable())return;
                        Class<?> ui=Class.forName("cn.cxits.amenhancer.ContentLanguageExternalLyricsUi",false,
                            ContentLanguageLyricsMenuHooks.class.getClassLoader());
                        Method feedback=ui.getDeclaredMethod(frame.opening?"nativeToggle":"nativeToggleOff",Object.class,boolean.class);
                        feedback.setAccessible(true);feedback.invoke(null,frame.popup,translation);
                    }catch(Throwable failure){report(failure);}
                    finally{
                        if(frame==null||frame.previous==null)active.remove();else active.set(frame.previous);
                    }
                }
            });
        }catch(Throwable unavailable){
            // Feedback is optional; its ABI never disables the core menu or lyrics.
            HostRuntime.log("CONTENT_EXTERNAL_LYRIC_FEEDBACK_UNAVAILABLE",
                "axis="+(translation?"translation":"pronunciation")+" reason=CALLBACK_ABI");
        }
    }
    private static boolean auditedHost()throws Exception{
        if(!ready||HostRuntime.context==null||!ContentLanguageRuntime.isAuditedHost())return false;
        PackageInfo info=HostRuntime.context.getPackageManager().getPackageInfo("com.apple.android.music",0);
        return "6.5.3".equals(info.versionName)&&info.versionCode==1599;
    }
    private static final class Frame{
        final Frame previous;
        final Object fragment,vm,pointer;
        final ContentLanguageLyricsHooks.NativeSelection selection;
        final ContentLanguageLyricsHooks.ExternalMenuSong external;
        Frame(Frame previous,Object fragment,Object vm,Object pointer,
                ContentLanguageLyricsHooks.NativeSelection selection,ContentLanguageLyricsHooks.ExternalMenuSong external){
            this.previous=previous;this.fragment=fragment;this.vm=vm;this.pointer=pointer;
            this.selection=selection;this.external=external;
        }
        boolean current()throws Exception{
            return selection!=null&&vm!=null&&pointer!=null
                &&vmField.get(fragment)==vm&&pointerField.get(fragment)==pointer
                &&selection.vm()==vm&&selection.pointer()==pointer&&selection.menuCurrent();
        }
        boolean externalCurrent()throws Exception{
            return external!=null&&fragment!=null&&vm!=null
                &&vmField.get(fragment)==vm&&pointerField.get(fragment)==pointer&&external.current();
        }
    }
    private static void enter(Object click){
        Frame previous=frames.get();
        // Even an untrusted nested menu masks the outer frame until its own return.
        frames.set(new Frame(previous,null,null,null,null,null));
        try{
            if(!auditedHost())return;
            Object fragment=fragmentField.get(click);
            if(fragment==null)return;
            Object vm=vmField.get(fragment),pointer=pointerField.get(fragment);
            ContentLanguageLyricsHooks.NativeSelection selected=ContentLanguageLyricsHooks.trustedMenu(vm,pointer);
            ContentLanguageLyricsHooks.ExternalMenuSong external=ContentLanguageLyricsHooks.trustedExternalMenu(vm,pointer);
            Frame frame=new Frame(previous,fragment,vm,pointer,selected,external);
            if(frame.current()||frame.externalCurrent())frames.set(frame);
            else sourceMenuState("NO_CURRENT_SONG");
        }catch(Throwable failure){report(failure);}
    }
    private static void leave(){
        Frame current=frames.get();
        if(current==null||current.previous==null)frames.remove();else frames.set(current.previous);
    }
    private static void appendSources(){
        Frame frame=frames.get();
        try{
            if(frame==null||popupField==null||!frame.externalCurrent()){
                sourceMenuState("UNAVAILABLE");return;
            }
            Object popup=popupField.get(frame.fragment);
            if(popup==null)return;
            Class<?> ui=Class.forName("cn.cxits.amenhancer.ContentLanguageExternalLyricsUi",false,
                ContentLanguageLyricsMenuHooks.class.getClassLoader());
            Method attach=ui.getDeclaredMethod("attach",Object.class,ContentLanguageCache.Item.class,
                BooleanSupplier.class,Runnable.class,Function.class,Function.class);
            attach.setAccessible(true);
            BooleanSupplier stillCurrent=()->{try{
                return frame.vm==vmField.get(frame.fragment)
                    &&frame.external.current(frame.vm,pointerField.get(frame.fragment));
            }catch(Exception ended){return false;}};
            Function<Boolean,String> source=translation->{try{
                return stillCurrent.getAsBoolean()?ContentLanguageLyricsHooks.actualSource(
                    frame.vm,pointerField.get(frame.fragment),translation):"";
            }catch(Exception ended){return "";}};
            Function<Boolean,Boolean> apple=translation->{try{
                return stillCurrent.getAsBoolean()&&ContentLanguageLyricsHooks.appleOption(
                    frame.vm,pointerField.get(frame.fragment),translation);
            }catch(Exception ended){return false;}};
            Runnable reload=()->{if(stillCurrent.getAsBoolean())ContentLanguageLyricsHooks.externalResultReady(frame.external.item());};
            Object applied=attach.invoke(null,popup,frame.external.item(),stillCurrent,reload,source,apple);
            sourceMenuState(Boolean.TRUE.equals(applied)?"ATTACHED":"POPUP_LAYOUT_UNSUPPORTED");
        }catch(Throwable failure){report(failure);}
    }
    private static void sourceMenuState(String state){
        if(sourceMenuEvents.incrementAndGet()<=16)
            HostRuntime.log("CONTENT_EXTERNAL_LYRIC_MENU","state="+state);
    }

    /** Called by the existing VM-language hook, so static/untimed bindings keep their own scope. */
    static boolean projectLanguage(XC_MethodHook.MethodHookParam p){
        if(p.hasThrowable())return false;
        Frame frame=frames.get();
        try{
            if(frame==null||p.thisObject!=frame.vm||!frame.current())return false;
            String language=frame.selection.menuTranslation();
            if(language==null||!frame.current())return false;
            p.setResult(language);trace("translation",language,!language.isEmpty());return true;
        }catch(Throwable failure){report(failure);return false;}
    }
    private static void projectPronunciation(XC_MethodHook.MethodHookParam p){
        if(p.hasThrowable()||p.args.length!=1)return;
        Frame frame=frames.get();
        try{
            if(frame==null||!frame.current())return;
            String target=frame.selection.menuPronunciation();
            if(target==null)return;
            if(target.isEmpty()){
                if(frame.current()){p.setResult(null);trace("pronunciation","",false);}return;
            }
            // The host still owns this vector. Inspect the exact offered key without
            // closing/releasing it or querying a replacement vector from another song.
            Object vector=p.args[0];if(vector==null)return;
            long count=((Number)ContentLanguageLyricsNative.call(vector,"size")).longValue();
            if(count<0||count>256)return;
            boolean offered=false;
            for(long index=0;index<count;index++){
                String value=Objects.toString(ContentLanguageLyricsNative.call(vector,"get",new Class<?>[]{long.class},index),"");
                if(value.length()>80)return;
                if(target.equals(value)){offered=true;break;}
            }
            if(offered&&frame.current()){p.setResult(target);trace("pronunciation",target,true);}
        }catch(Throwable failure){report(failure);}
    }
    private static void trace(String field,String language,boolean available){
        try{
            ContentLanguageTrace.event("CONTENT_LYRIC_MENU","field",field,"source","native_menu",
                "negotiated_language",language,"state",available?"AVAILABLE":"UNAVAILABLE",
                field+"_available",Boolean.toString(available),"selection","host","reason","SCOPED_NATIVE_MATERIAL","visual_verified","false");
        }catch(RuntimeException ignored){ /* Diagnostic loss cannot alter the native menu result. */ }
    }
    private static void report(Throwable failure){
        if(failure instanceof VirtualMachineError||failure instanceof ThreadDeath)throw (Error)failure;
        if(failures.incrementAndGet()<=6)HostRuntime.log("CONTENT_LYRIC_MENU_UNAVAILABLE",failure.getClass().getSimpleName());
    }
}
