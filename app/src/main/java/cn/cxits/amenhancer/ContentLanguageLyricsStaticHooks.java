package cn.cxits.amenhancer;

import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Static/untimed lyric bindings. Scopes are synchronous, instance-qualified, and never change preferences. */
final class ContentLanguageLyricsStaticHooks {
    private static final String STATIC="com.apple.android.music.lyrics.StaticLyricsFragment";
    private static final String PLAYER="com.apple.android.music.player.fragment.PlayerLyricsViewFragment";
    private static final String VM="com.apple.android.music.player.viewmodel.PlayerLyricsViewModel";
    private static final String PREFS="com.apple.android.music.utils.AppSharedPreferences";
    private static final ThreadLocal<Frame> frames=new ThreadLocal<>();
    private static final List<Binding> bindings=new ArrayList<>(),plain=new ArrayList<>();
    private static final AtomicLong hits=new AtomicLong(),failures=new AtomicLong();
    private static Method selected;
    private static boolean installed;
    private ContentLanguageLyricsStaticHooks(){}
    static synchronized void install(ClassLoader loader){
        if(installed)return;installed=true;
        try{
            Class<?> fragment=Class.forName(STATIC,false,loader),player=Class.forName(PLAYER,false,loader);
            Class<?> ptr=Class.forName(ContentLanguageLyricsNative.POINTER,false,loader),vm=Class.forName(VM,false,loader);
            Class<?> prefs=Class.forName(PREFS,false,loader),adapter=Class.forName("com.apple.android.music.lyrics.a",false,loader);
            Method update=fragment.getDeclaredMethod("w1",fragment,ptr),menu=fragment.getDeclaredMethod("onPrepareOptionsMenu",Class.forName("android.view.Menu",false,loader));
            Method bind=adapter.getDeclaredMethod("p",Class.forName("androidx.recyclerview.widget.RecyclerView$D",false,loader),int.class);
            Method getter=vm.getDeclaredMethod("getCurrentSystemLyricsLanguage"),resume=fragment.getDeclaredMethod("onResume"),destroy=fragment.getDeclaredMethod("onDestroy");
            Method untimed=player.getDeclaredMethod("N2",ptr,boolean.class);
            selected=prefs.getDeclaredMethod("isLyricsTranslationSelected");
            Method toggle=prefs.getDeclaredMethod("setLyricsTranslationSelected",boolean.class);
            Class<?> song=Class.forName(ContentLanguageLyricsNative.SONG,false,loader);
            song.getDeclaredMethod("generateLegacyLyricsLines",String.class);
            song.getDeclaredMethod("generateLegacyLyricsLinesTranslations",String.class,String.class);song.getDeclaredMethod("getTranslation");
            XposedBridge.hookMethod(update,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){
                    ContentLanguageLyricsHooks.NativeSelection context=context(p.args[0],"h",p.args[1]);
                    if(context!=null)remember(bindings,p.args[0],get(p.args[0],"e"),context);enter(context);
                }
                protected void afterHookedMethod(MethodHookParam p){leave();}
            });
            XposedBridge.hookMethod(menu,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){enter(context(p.thisObject,"h",get(p.thisObject,"j")));}
                protected void afterHookedMethod(MethodHookParam p){leave();}
            });
            XposedBridge.hookMethod(bind,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){enter(bindingContext(p.thisObject));}
                protected void afterHookedMethod(MethodHookParam p){leave();}
            });
            XposedBridge.hookMethod(getter,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){
                if(p.hasThrowable())return;
                // The real host's R2 binder and popup both re-query this
                // system-language field even when a verified Chinese
                // translation exists on the current native lyric pointer.
                // Change only this identified ViewModel's getter result.
                if(ContentLanguageLyricsHooks.projectExternalLanguage(p))return;
                if(ContentLanguageLyricsMenuHooks.projectLanguage(p))return;
                ContentLanguageLyricsHooks.NativeSelection c=current();
                if(c!=null&&c.vm()==p.thisObject&&!c.wanted.translation.isEmpty()){p.setResult(c.translation());hits.incrementAndGet();}
            }});
            XposedBridge.hookMethod(selected,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){
                if(p.hasThrowable())return;
                ContentLanguageLyricsHooks.NativeSelection c=current();
                if(c!=null&&!c.wanted.translationDisplay.equals("host"))try{p.setResult(c.showTranslation(Boolean.TRUE.equals(p.getResult())));}
                catch(Exception failure){report(failure);}
            }});
            XposedBridge.hookMethod(untimed,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){enter(context(p.thisObject,"h1",p.args[0]));}
                protected void afterHookedMethod(MethodHookParam p){try{if(!p.hasThrowable()&&Boolean.TRUE.equals(p.args[1]))refreshUntimed(p.thisObject,p.args[0]);}finally{leave();}}
            });
            XposedBridge.hookMethod(toggle,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){
                if(!p.hasThrowable()&&ContentLanguageLyricsHooks.enabled())new Handler(Looper.getMainLooper()).post(ContentLanguageLyricsStaticHooks::refreshPlainBindings);
            }});
            XposedBridge.hookMethod(resume,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){
                if(!p.hasThrowable())ContentLanguageLyricsHooks.refreshIfNeeded(get(p.thisObject,"h"),get(p.thisObject,"a"));
            }});
            XposedBridge.hookMethod(destroy,new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam p){forget(p.thisObject);}});
            HostRuntime.log("CONTENT_STATIC_LYRICS_HOOK_INSTALLED","scoped_target=true preferences_unchanged=true live_validation_required=true");
        }catch(Throwable failure){report(failure);}
    }
    static void refreshUntimed(Object fragment,Object pointer){
        ContentLanguageLyricsHooks.NativeSelection c=context(fragment,"h1",pointer);if(c==null)return;
        try{
            Object binding=get(fragment,"g0"),recycler=get(binding,"Y");if(recycler==null)return;
            Object adapter=ContentLanguageLyricsNative.call(recycler,"getAdapter");if(adapter==null)return;
            String kind=adapter.getClass().getName();
            if(!kind.equals("com.apple.android.music.player.M")&&!kind.equals("com.apple.android.music.player.L"))return;
            Object song=ContentLanguageLyricsNative.call(pointer,"get");
            Object id=get(adapter,"g");if(!(id instanceof Long)||((Long)id).longValue()!=((Number)ContentLanguageLyricsNative.call(song,"getAdamId")).longValue())return;
            String[] original=lines(song,"generateLegacyLyricsLines",new Class<?>[]{String.class},"");
            boolean host=Boolean.TRUE.equals(selected.invoke(null)),show=c.showTranslation(host);
            String[] translated=null;
            if(show&&!c.translation().isEmpty())translated=lines(song,"generateLegacyLyricsLinesTranslations",new Class<?>[]{String.class,String.class},c.translation(),"");
            // No fabricated alignment. A missing or differently sized native vector remains original-only.
            if(translated!=null&&translated.length!=original.length)translated=null;
            StringBuilder text=new StringBuilder();
            for(int i=0;i<original.length;i++){
                if(i!=0)text.append('\n');text.append(original[i]);
                if(translated!=null&&!translated[i].isEmpty()&&!translated[i].equalsIgnoreCase(original[i]))text.append('\n').append(translated[i]);
                if(text.length()>ContentLanguageLyricsCache.MAX_DOCUMENT_BYTES)throw new IllegalStateException("Unbounded static lyric text");
            }
            if(!c.current())return;
            Field textField=field(adapter.getClass(),"e");Object previous=textField.get(adapter);
            if(!text.toString().equals(Objects.toString(previous,""))){textField.set(adapter,text.toString());ContentLanguageLyricsNative.call(adapter,"l");hits.incrementAndGet();}
            remember(plain,fragment,adapter,c);
        }catch(Throwable failure){report(failure);}
    }
    static String diagnostics(){return "staticReadHits="+hits.get()+" staticFailures="+failures.get();}
    private static String[] lines(Object song,String method,Class<?>[] types,Object...args)throws Exception{
        Object vector=ContentLanguageLyricsNative.call(song,method,types,args);if(vector==null)return new String[0];
        try{
            long n=((Number)ContentLanguageLyricsNative.call(vector,"size")).longValue();if(n<0||n>10000)throw new IllegalStateException("Unbounded static lyric vector");
            String[] result=new String[(int)n];long chars=0;
            for(int i=0;i<result.length;i++){result[i]=Objects.toString(ContentLanguageLyricsNative.call(vector,"get",new Class<?>[]{long.class},(long)i),"");chars+=result[i].length();if(chars>ContentLanguageLyricsCache.MAX_DOCUMENT_BYTES)throw new IllegalStateException("Unbounded static lyric document");}
            return result;
        }finally{ContentLanguageLyricsNative.release(vector);}
    }
    private static ContentLanguageLyricsHooks.NativeSelection context(Object fragment,String vmField,Object pointer){
        try{return pointer==null?null:ContentLanguageLyricsHooks.trustedNative(get(fragment,vmField),pointer);}catch(Throwable failure){report(failure);return null;}
    }
    private static synchronized void remember(List<Binding> list,Object fragment,Object adapter,ContentLanguageLyricsHooks.NativeSelection c){
        if(adapter==null)return;list.removeIf(b->b.adapter.get()==null||b.fragment.get()==null||b.adapter.get()==adapter);
        list.add(new Binding(fragment,adapter,c.vm(),c.pointer()));while(list.size()>32)list.remove(0);
    }
    private static synchronized void forget(Object fragment){bindings.removeIf(b->b.fragment.get()==null||b.fragment.get()==fragment);plain.removeIf(b->b.fragment.get()==null||b.fragment.get()==fragment);}
    private static synchronized ContentLanguageLyricsHooks.NativeSelection bindingContext(Object adapter){
        for(Binding b:bindings)if(b.adapter.get()==adapter)return ContentLanguageLyricsHooks.trustedNative(b.vm.get(),b.pointer.get());return null;
    }
    private static void refreshPlainBindings(){
        List<Binding> list;synchronized(ContentLanguageLyricsStaticHooks.class){list=new ArrayList<>(plain);}
        for(Binding b:list){Object fragment=b.fragment.get(),pointer=b.pointer.get();if(fragment!=null&&pointer!=null)refreshUntimed(fragment,pointer);}
    }
    private static final class Binding{
        final WeakReference<Object> fragment,adapter,vm,pointer;
        Binding(Object f,Object a,Object v,Object p){fragment=new WeakReference<>(f);adapter=new WeakReference<>(a);vm=new WeakReference<>(v);pointer=new WeakReference<>(p);}
    }
    private static final class Frame{final ContentLanguageLyricsHooks.NativeSelection selection;final Frame previous;Frame(ContentLanguageLyricsHooks.NativeSelection s,Frame p){selection=s;previous=p;}}
    private static void enter(ContentLanguageLyricsHooks.NativeSelection c){frames.set(new Frame(c,frames.get()));}
    private static void leave(){Frame f=frames.get();if(f==null||f.previous==null)frames.remove();else frames.set(f.previous);}
    private static ContentLanguageLyricsHooks.NativeSelection current(){Frame f=frames.get();return f!=null&&f.selection!=null&&f.selection.current()?f.selection:null;}
    private static Object get(Object owner,String name){if(owner==null)return null;try{return field(owner.getClass(),name).get(owner);}catch(Exception unavailable){return null;}}
    private static Field field(Class<?> cls,String name)throws Exception{for(Class<?> c=cls;c!=null;c=c.getSuperclass())try{Field f=c.getDeclaredField(name);f.setAccessible(true);return f;}catch(NoSuchFieldException missing){}throw new NoSuchFieldException(name);}
    private static void report(Throwable failure){if(failure instanceof VirtualMachineError||failure instanceof ThreadDeath)throw (Error)failure;if(failures.incrementAndGet()<=6)HostRuntime.log("CONTENT_STATIC_LYRICS_UNAVAILABLE",failure.getClass().getSimpleName());}
}
