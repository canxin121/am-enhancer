package cn.cxits.amenhancer;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.PopupWindow;
import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Experimental, strictly 7.0.0/1614, native-lyrics-only adapter.
 * No Apple HTTP, Room, account mutation, Apple preference or audio hook.
 * Fail-closed on unexpected ABI, missing account evidence or mismatched lyrics.
 *
 * Installing this hook does not establish runtime acceptance: real LSPosed
 * injection and a live native-translation UI test remain mandatory.
 */
final class ContentLanguageLyrics700Hooks {
    private static final Object lock=new Object();
    private static final List<Owner> owners=new ArrayList<>();
    private static final List<Material> materials=new ArrayList<>();
    private static final ThreadLocal<Attempt> activeParser=new ThreadLocal<>();
    private static final ThreadLocal<Material> binding=new ThreadLocal<>();
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final AtomicInteger diagnostics=new AtomicInteger();
    private static final AtomicInteger matchDiagnostics=new AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicBoolean pronunciationProbeDone=new java.util.concurrent.atomic.AtomicBoolean();
    private static volatile boolean ready;
    private static volatile String namespace="";
    private static volatile long generation;
    private static volatile Method loadMethod;
    private static volatile ContentLanguageLyricsNative nativeTimeline;
    private static volatile Context host;
    private static volatile WeakReference<Object> observedStore=new WeakReference<>(null);
    private ContentLanguageLyrics700Hooks(){}
    private static final class Owner {
        final WeakReference<Object> vm,item;
        final ContentLanguageCache.Item identity;
        final long queue,epoch;
        final String account;
        Owner(Object vm,Object item,ContentLanguageCache.Item identity,long queue){
            this.vm=new WeakReference<>(vm);this.item=new WeakReference<>(item);
            this.identity=identity;this.queue=queue;epoch=generation;account=namespace;
        }
    }
    private static final class Material {
        final WeakReference<Object> ptr;
        final Owner owner;
        final String translation,pronunciation;
        Material(Owner owner,Object ptr,String trans,String pron){
            this.owner=owner;this.ptr=new WeakReference<>(ptr);translation=trans;pronunciation=pron;
        }
    }
    private static final class Attempt {
        final Owner owner;
        final String original;
        final ContentLanguageExternalLyrics.Projection overlay;
        Attempt(Owner owner,String original,ContentLanguageExternalLyrics.Projection overlay){
            this.owner=owner;this.original=original;this.overlay=overlay;
        }
    }
    private static void note(String stage){
        if(diagnostics.incrementAndGet()<=48)
            HostRuntime.log("LYRIC_700_STAGE","stage="+stage);
    }
    private static Field field(Class<?> klass,String name,Class<?> type)throws Exception {
        Field result=klass.getDeclaredField(name);
        if(result.getType()!=type)throw new NoSuchFieldException(name+" type");
        result.setAccessible(true);return result;
    }
    private static Field field(Class<?> klass,String name)throws Exception{
        // Runtime view binding is q8.Y4, but translations_button (o0) is
        // declared on its generated base q8.X4. getDeclaredField(Y4, "o0")
        // always fails even though the view exists, leaving the picker gone.
        for(Class<?> current=klass;current!=null;current=current.getSuperclass()){
            try{
                Field result=current.getDeclaredField(name);
                result.setAccessible(true);
                return result;
            }catch(NoSuchFieldException inherited){/* Search the generated base binding. */}
        }
        throw new NoSuchFieldException(name);
    }
    private static String str(Object value){return value==null?"":String.valueOf(value);}
    private static Object call(Object receiver,String method)throws Exception{
        return ContentLanguageLyricsNative.call(receiver,method);
    }
    private static String hashAccount(Object account)throws Exception{
        Object dsid=call(account,"getDsid");
        if(!(dsid instanceof Number)||((Number)dsid).longValue()<=0)return "";
        // DSID never leaves the host process: only a hash scoped to this
        // particular module and host user becomes a local private directory.
        return ContentLanguageCache.digest("apple-music-700-lyrics\n"+dsid+"\n"
            +host.getPackageName());
    }
    private static void clearAccount(){
        synchronized(lock){generation++;namespace="";owners.clear();materials.clear();}
        ContentLanguageExternalLyrics.invalidateAccount();
        note("ACCOUNT_REVOKED");
    }
    private static void observeAccount(Object account){
        if(account==null){clearAccount();return;}
        try{
            String next=hashAccount(account);
            if(next.isEmpty())return;
            synchronized(lock){
                if(next.equals(namespace))return;
                generation++;namespace=next;owners.clear();materials.clear();
            }
            ContentLanguageExternalLyrics.ready(new File(host.getNoBackupFilesDir(),"amh-lyrics700"),next);
            note("ACCOUNT_READY");
        }catch(Exception invalid){note("ACCOUNT_UNAVAILABLE");}
    }
    private static void refreshObservedAccount(){
        Object store=observedStore.get();
        if(store==null||!ready)return;
        try{
            if(!Boolean.TRUE.equals(call(store,"isLoggedIn"))){clearAccount();return;}
            observeAccount(call(store,"activeAccount"));
        }catch(Exception unavailable){note("ACCOUNT_READ_DEFERRED");}
    }
    /** Only the exact current Apple catalog song is admitted. */
    private static ContentLanguageCache.Item identity(Object item)throws Exception {
        if(item==null||!"com.apple.android.music.model.Song".equals(item.getClass().getName())
                ||((Number)call(item,"getContentType")).intValue()!=1
                ||Boolean.TRUE.equals(call(item,"hasCustomLyrics"))
                ||Boolean.TRUE.equals(call(item,"isArtistUploadedContent")))return null;
        String id=str(call(item,"getId")),catalog=str(call(item,"getSubscriptionStoreId"));
        if(!ContentLanguageLyricsNative.supportsCatalog(id)||!id.equals(catalog))return null;
        long persistent=((Number)call(item,"getPersistentId")).longValue();
        String source=persistent>0?"library:"+persistent:"catalog:songs:"+catalog;
        return new ContentLanguageCache.Item(source,catalog,"",
            Boolean.TRUE.equals(call(item,"isDownloaded")),false,
            str(call(item,"getTitle")),str(call(item,"getArtistName")),
            str(call(item,"getCollectionName")));
    }
    private static boolean current(Owner owner){
        if(owner==null||!ready||namespace.isEmpty()||owner.epoch!=generation
                ||!namespace.equals(owner.account))return false;
        synchronized(lock){if(!owners.contains(owner))return false;}
        try{
            Object item=owner.item.get();
            ContentLanguageCache.Item checked=identity(item);
            return item!=null&&owner.vm.get()!=null&&checked!=null
                &&owner.identity.sourceId.equals(checked.sourceId)
                &&owner.identity.catalogId.equals(checked.catalogId)
                &&owner.identity.originalTitle.equals(checked.originalTitle)
                &&owner.identity.originalArtist.equals(checked.originalArtist)
                &&owner.queue==((Number)call(item,"getQueueId")).longValue();
        }catch(Exception invalid){return false;}
    }
    private static void reload(Owner owner){
        main.post(()->{
            if(!current(owner)||loadMethod==null)return;
            Object vm=owner.vm.get(),item=owner.item.get();
            if(vm==null||item==null)return;
            try{loadMethod.invoke(vm,item);}
            catch(Throwable invalid){note("RELOAD_FALLBACK");}
        });
    }
    private static void beforeLoad(XC_MethodHook.MethodHookParam p){
        if(ready&&namespace.isEmpty())refreshObservedAccount();
        if(!ready||namespace.isEmpty()||p.args.length!=1)return;
        try{
            Object item=p.args[0];
            ContentLanguageCache.Item song=identity(item);
            if(song==null)return;
            long queue=((Number)call(item,"getQueueId")).longValue();
            Owner owner=new Owner(p.thisObject,item,song,queue);
            synchronized(lock){
                owners.removeIf(o->o.vm.get()==null||o.vm.get()==p.thisObject);
                materials.removeIf(m->m.owner.vm.get()==null||m.owner.vm.get()==p.thisObject||m.ptr.get()==null);
                owners.add(owner);while(owners.size()>8)owners.remove(0);
            }
            long duration=((Number)call(item,"getPlaybackDuration")).longValue();
            long seconds=duration>1800?Math.round(duration/1000.0):duration;
            ContentLanguageExternalLyrics.observe(song,seconds,()->reload(owner));
        }catch(Throwable invalid){note("LOAD_IDENTITY_UNAVAILABLE");}
    }
    private static String body(String xml){
        if(xml==null)return "";
        int start=xml.indexOf("<body"),close=xml.indexOf("</body>");
        return start<0||close<=start?"":xml.substring(start,close+7);
    }
    private static void beforeParser(XC_MethodHook.MethodHookParam p){
        if(!ready||activeParser.get()!=null||p.args.length!=1||!(p.args[0] instanceof String))return;
        String apple=(String)p.args[0];
        if(apple.length()<120||apple.length()>ContentLanguageExternalLyricsDocument.MAX_TEXT
                ||!apple.contains("<tt")||body(apple).isEmpty()){
            note("NATIVE_TTML_NOT_ELIGIBLE");return;
        }
        note("NATIVE_TTML_OBSERVED");
        List<Owner> snapshot;
        synchronized(lock){snapshot=new ArrayList<>(owners);}
        Attempt matching=null;
        for(Owner owner:snapshot){
            if(!current(owner))continue;
            ContentLanguageExternalLyrics.Projection projected=ContentLanguageExternalLyrics.project(
                owner.identity,apple,"zh-Hans","",apple.contains("<translation "),false);
            if(projected.ttml==null||projected.ttml.equals(apple)
                    ||!body(apple).equals(body(projected.ttml))){
                if(matchDiagnostics.incrementAndGet()<=12)
                    HostRuntime.log("LYRIC_700_MATCH_DIAG",
                        ContentLanguageExternalLyrics.lyricMatchDiagnostics(owner.identity,apple));
                continue;
            }
            if(matching!=null&&!matching.owner.identity.catalogId.equals(owner.identity.catalogId))
                return; // concurrent distinct songs: do not pick the closest arbitrarily
            matching=new Attempt(owner,apple,projected);
        }
        if(matching==null){note("NATIVE_TTML_NO_MATCHED_AUX");return;}
        note("NATIVE_TTML_AUX_ATTEMPT");
        activeParser.set(matching);p.args[0]=matching.overlay.ttml;
    }
    private static void afterParser(XC_MethodHook.MethodHookParam p,Method parser){
        Attempt attempt=activeParser.get();activeParser.remove();
        if(attempt==null)return;
        Object result=p.getResult();
        try{
            if(p.hasThrowable()||result==null||!current(attempt.owner))throw new IllegalStateException("stale parser result");
            Object song=call(result,"get");
            if(song==null)throw new IllegalStateException("empty native song");
            String translation=attempt.overlay.translationLanguage,pronunciation=attempt.overlay.pronunciationLanguage;
            boolean translated=!translation.isEmpty()
                &&Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"hasTranslation",
                    new Class<?>[]{String.class},translation));
            boolean pronounced=!pronunciation.isEmpty()
                &&Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"hasPronunciation",
                    new Class<?>[]{String.class},pronunciation));
            if(!translated&&!pronounced)throw new IllegalStateException("native sidecar rejected");
            Object baseline=XposedBridge.invokeOriginalMethod(parser,p.thisObject,new Object[]{attempt.original});
            try{
                if(baseline==null||nativeTimeline==null
                    ||!nativeTimeline.timeline(call(baseline,"get")).equals(nativeTimeline.timeline(song)))
                    throw new IllegalStateException("native Apple lyrics timeline changed");
            }finally{ContentLanguageLyricsNative.release(baseline);}
            if(translated)ContentLanguageLyricsNative.call(song,"setTranslation",
                new Class<?>[]{String.class},translation);
            if(pronounced)ContentLanguageLyricsNative.call(song,"setPronunciation",
                new Class<?>[]{String.class},pronunciation);
            if(matchDiagnostics.incrementAndGet()<=24)
                HostRuntime.log("LYRIC_700_NATIVE_TRACKS","translation="+translated+
                    " pronunciation="+pronounced+" transLang="+translation+
                    " pronLang="+pronunciation+" "+nativeLineCounts(song));
            if(pronunciationProbeDone.compareAndSet(false,true))probePronunciationParser(p.thisObject,parser);
            synchronized(lock){
                if(!current(attempt.owner))throw new IllegalStateException("owner cancelled");
                materials.removeIf(m->m.ptr.get()==null||m.owner==attempt.owner);
                materials.add(new Material(attempt.owner,result,
                    translated?translation:"",pronounced?pronunciation:""));
                while(materials.size()>12)materials.remove(0);
            }
            note("NATIVE_AUX_ACCEPTED");
        }catch(Throwable unsupported){
            try{
                Object official=XposedBridge.invokeOriginalMethod(parser,p.thisObject,new Object[]{attempt.original});
                if(official!=null){
                    p.setResult(official);
                    if(result!=null&&result!=official)ContentLanguageLyricsNative.release(result);
                }
            }catch(Throwable fallbackFailed){note("NATIVE_ORIGINAL_UNAVAILABLE");}
            note("NATIVE_AUX_FALLBACK");
        }
    }
    /** Temporary bounded compatibility experiment: synthetic content only,
     * never published to the player and every JNI pointer is released. */
    private static void probePronunciationParser(Object receiver,Method parser){
        for(int mode=0;mode<10;mode++){
            Object ptr=null;
            try{
                boolean word=mode!=0;
                StringBuilder xml=new StringBuilder("<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\" xml:lang=\"ja\" itunes:timing=\"")
                    .append(word?"Word":"Line").append("\"><head><metadata><iTunesMetadata xmlns=\"http://music.apple.com/lyric-ttml-internal\"><transliterations><transliteration xml:lang=\"ja-Latn\"");
                if(mode==7)xml.append(" automaticallyCreated=\"true\"");
                if(mode==8)xml.append(" itunes:timing=\"Line\"");
                if(mode==9)xml.append(" timing=\"Line\"");
                xml.append('>');
                for(int i=1;i<=3;i++){
                    xml.append("<text for=\"L").append(i).append('\"');
                    if(mode>=4&&mode<=6)xml.append(" begin=\"00:00:0").append(i*2-1).append(".000\" end=\"00:00:0").append(i*2).append(".000\"");
                    xml.append('>');
                    if(mode>=2&&mode<=7){
                        xml.append("<span");
                        if(mode==3||mode==5||mode==7)xml.append(" xmlns=\"http://www.w3.org/ns/ttml\"");
                        xml.append(" begin=\"00:00:0").append(i*2-1).append(".000\" end=\"00:00:0").append(i*2).append(".000\">tesuto</span>");
                    }else xml.append("tesuto");
                    xml.append("</text>");
                }
                xml.append("</transliteration></transliterations></iTunesMetadata></metadata></head><body dur=\"00:00:07.000\"><div>");
                for(int i=1;i<=3;i++){
                    String begin="00:00:0"+(i*2-1)+".000",end="00:00:0"+(i*2)+".000";
                    xml.append("<p itunes:key=\"L").append(i).append("\" begin=\"").append(begin).append("\" end=\"").append(end).append("\">");
                    if(word)xml.append("<span begin=\"").append(begin).append("\" end=\"").append(end).append("\">テスト</span>");else xml.append("テスト");
                    xml.append("</p>");
                }
                xml.append("</div></body></tt>");
                ptr=XposedBridge.invokeOriginalMethod(parser,receiver,new Object[]{xml.toString()});
                Object song=ptr==null?null:call(ptr,"get");
                boolean selected=song!=null&&Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"setPronunciation",new Class<?>[]{String.class},"ja-Latn"));
                HostRuntime.log("LYRIC_700_SYNTHETIC_PRON","variant="+mode+" selected="+selected+" "+(song==null?"empty=true":nativeLineCounts(song)));
            }catch(Throwable unsupported){note("SYNTHETIC_PRON_PROBE_REJECTED");}
            finally{ContentLanguageLyricsNative.release(ptr);}
        }
    }
    /** Count populated native tracks, never export their text. */
    private static String nativeLineCounts(Object song){
        int total=0,translated=0,pronounced=0,pronunciationWords=0;Object sections=null;
        try{
            sections=call(song,"getSections");
            long n=((Number)call(sections,"size")).longValue();
            if(n<0||n>128)return "lineCounts=bounded";
            for(long i=0;i<n;i++){
                Object sectionPtr=ContentLanguageLyricsNative.call(sections,"get",new Class<?>[]{long.class},i);
                try{
                    Object lines=call(call(sectionPtr,"get"),"getLines");
                    try{
                        long size=((Number)call(lines,"size")).longValue();
                        if(size<0||size>1024)return "lineCounts=bounded";
                        for(long j=0;j<size&&total<1024;j++){
                            Object ptr=ContentLanguageLyricsNative.call(lines,"get",new Class<?>[]{long.class},j);
                            try{
                                Object line=call(ptr,"get");total++;
                                if(!str(call(line,"getHtmlTranslationLineText")).trim().isEmpty())translated++;
                                if(!str(call(line,"getHtmlPronunciationLineText")).trim().isEmpty())pronounced++;
                                Object romanWords=call(line,"getPronunciationWords");
                                try{pronunciationWords+=Math.max(0,Math.min(4096,
                                    ((Number)call(romanWords,"size")).intValue()));}
                                finally{ContentLanguageLyricsNative.release(romanWords);}
                            }finally{ContentLanguageLyricsNative.release(ptr);}
                        }
                    }finally{ContentLanguageLyricsNative.release(lines);}
                }finally{ContentLanguageLyricsNative.release(sectionPtr);}
            }
            return "nativeLines="+total+" nativeTranslated="+translated+" nativePronounced="+pronounced
                +" nativePronunciationWords="+pronunciationWords;
        }catch(Exception unavailable){return "lineCounts=unavailable";}
        finally{ContentLanguageLyricsNative.release(sections);}
    }
    private static Material material(Object vm,Object ptr){
        if(vm==null||ptr==null)return null;
        List<Material> snapshot;
        synchronized(lock){snapshot=new ArrayList<>(materials);}
        for(Material m:snapshot){
            if(m.owner.vm.get()!=vm||m.ptr.get()!=ptr||!current(m.owner))continue;
            return m;
        }
        return null;
    }
    private static void beforeBind(XC_MethodHook.MethodHookParam p,Field vmField,Field ptrField){
        if(p.args.length!=1)return;
        try{
            Object vm=vmField.get(p.thisObject),ptr=p.args[0];
            if(ptrField.get(p.thisObject)==ptr ||ptr!=null){
                Material candidate=material(vm,ptr);
                if(candidate!=null)binding.set(candidate);
            }
        }catch(Exception ignored){}
    }
    private static void afterBind(XC_MethodHook.MethodHookParam p,Field vmField,Field widgetField){
        try{
            if(p.hasThrowable())return;
            // 7.0's F2 also disables both tracks when the original-language
            // tag equals the device Locale, even when a verified Chinese
            // translation exists. Override only the actual native availability
            // for the exact pointer, never the host-wide default language.
            Material selected=binding.get();
            if(selected!=null&&!selected.translation.isEmpty()&&current(selected.owner)){
                Object ptr=selected.ptr.get();
                Object song=ptr==null?null:call(ptr,"get");
                if(song!=null&&Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"hasTranslation",
                        new Class<?>[]{String.class},selected.translation))
                        &&Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"setTranslation",
                        new Class<?>[]{String.class},selected.translation))){
                    try{
                        Object vm=vmField.get(p.thisObject);
                        Object live=call(vm,"getTranslationAvailableLiveResult");
                        ContentLanguageLyricsNative.call(live,"setValue",
                            new Class<?>[]{Object.class},Boolean.TRUE);
                    }catch(Exception unavailable){note("NATIVE_TRACK_PRESENT_BINDING_DEFERRED");}
                }
            }
            if(selected!=null&&!selected.pronunciation.isEmpty()&&current(selected.owner)){
                Object ptr=selected.ptr.get(),song=ptr==null?null:call(ptr,"get");
                if(song!=null&&Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"hasPronunciation",
                        new Class<?>[]{String.class},selected.pronunciation))
                        &&Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"setPronunciation",
                        new Class<?>[]{String.class},selected.pronunciation))){
                    Object vm=vmField.get(p.thisObject);
                    Object live=call(vm,"getPronunciationAvailableLiveResult");
                    ContentLanguageLyricsNative.call(live,"setValue",new Class<?>[]{Object.class},Boolean.TRUE);
                }
            }
            Object root=widgetField.get(p.thisObject);
            Object picker=field(root.getClass(),"o0").get(root);
            if(picker instanceof View&&canChooseCurrent(p.thisObject)){
                ((View)picker).setVisibility(View.VISIBLE);
                note("TRANSLATIONS_BUTTON_VISIBLE");
            }else note("TRANSLATIONS_BUTTON_NO_OWNER");
        }catch(Exception ignored){note("TRANSLATIONS_BUTTON_LOOKUP_FAILED");}
        finally{binding.remove();}
    }
    private static boolean canChooseCurrent(Object fragment){
        try{
            Object vm=field(fragment.getClass(),"m1").get(fragment);
            synchronized(lock){
                for(Owner owner:owners)if(owner.vm.get()==vm&&current(owner))return true;
            }
        }catch(Exception ignored){}
        return false;
    }
    private static void beforeMenu(XC_MethodHook.MethodHookParam p,Field menuOwner,Field vm,Field ptr){
        try{
            Object fragment=menuOwner.get(p.thisObject);
            Material selected=material(vm.get(fragment),ptr.get(fragment));
            if(selected!=null)binding.set(selected);
        }catch(Exception ignored){}
    }
    private static void afterMenu(XC_MethodHook.MethodHookParam p,Field menuOwner,Field vm,Field ptr,Field popup){
        if(p.hasThrowable())return;
        try{
            Object fragment=menuOwner.get(p.thisObject);
            Object player=vm.get(fragment),nativePtr=ptr.get(fragment),window=popup.get(fragment);
            if(!(window instanceof PopupWindow))return;
            Owner matched=null;
            synchronized(lock){
                for(Owner owner:owners)if(owner.vm.get()==player&&current(owner)){
                    matched=owner;break;
                }
            }
            if(matched==null)return;
            Owner own=matched;
            java.util.function.BooleanSupplier fresh=()->current(own)
                &&nativePtr==safeField(ptr,fragment)&&player==safeField(vm,fragment);
            if(ContentLanguageExternalLyricsUi.attach(window,own.identity,fresh,()->reload(own)))
                note("MENU_SOURCES_VISIBLE");
        }catch(Throwable ignored){note("MENU_UNAVAILABLE");}
    }
    private static Object safeField(Field f,Object instance){
        try{return f.get(instance);}catch(Exception ignored){return null;}
    }
    private static void withdraw(Object vm){
        synchronized(lock){
            owners.removeIf(o->o.vm.get()==null||o.vm.get()==vm);
            materials.removeIf(m->m.owner.vm.get()==null||m.owner.vm.get()==vm||m.ptr.get()==null);
        }
    }
    static synchronized void install(Context context,ClassLoader loader){
        if(ready||context==null||loader==null)return;
        try{
            PackageInfo info=context.getPackageManager().getPackageInfo("com.apple.android.music",0);
            if(!AppleMusic700Abi.isExact700(info.versionName,info.getLongVersionCode()))return;
            AppleMusic700Abi.Facts facts=AppleMusic700Abi.probe(true,loader);
            if(!facts.lyricsCore||!facts.lyricsFragment||facts.oldMenu)return;
            Class<?> vm=Class.forName("com.apple.android.music.player.viewmodel.PlayerLyricsViewModel",false,loader);
            Class<?> item=Class.forName("com.apple.android.music.model.PlaybackItem",false,loader);
            Class<?> nativePtr=Class.forName(ContentLanguageLyricsNative.POINTER,false,loader);
            ContentLanguageLyricsNative timeline=new ContentLanguageLyricsNative(loader);
            Class<?> frag=Class.forName("com.apple.android.music.player.fragment.PlayerLyricsViewFragment",false,loader);
            Class<?> click=Class.forName("com.apple.android.music.player.fragment.a0",false,loader);
            Class<?> parser=Class.forName(ContentLanguageLyricsNative.PARSER,false,loader);
            Class<?> store=Class.forName("com.apple.android.music.storeapi.stores.AccountStore",false,loader);
            Class<?> appleAccount=Class.forName("com.apple.android.music.storeapi.model.Account",false,loader);
            Method load=vm.getDeclaredMethod("loadLyrics",item);
            Method parse=parser.getDeclaredMethod("songInfoFromTTML",String.class);
            Method bind=frag.getDeclaredMethod("F2",nativePtr);
            Method getter=vm.getDeclaredMethod("getCurrentSystemLyricsLanguage");
            Class<?> locale=Class.forName("com.apple.android.music.playback.util.LocaleUtil",false,loader);
            Class<?> vector=Class.forName("com.apple.android.mediaservices.javanative.common.StringVector$StringVectorNative",false,loader);
            Method pronunciationMatch=locale.getDeclaredMethod("matchToSystemLyricsScript",vector);
            Method clicked=click.getDeclaredMethod("onClick",View.class);
            Method cleared=vm.getDeclaredMethod("onCleared");
            Method active=store.getDeclaredMethod("activeAccount");
            Method mark=store.getDeclaredMethod("markActive",appleAccount);
            Method remove=store.getDeclaredMethod("removeAccount",appleAccount);
            Method clear=store.getDeclaredMethod("clearActive");
            Field vmField=field(frag,"m1",vm),ptrField=field(frag,"f1",nativePtr),
                popup=field(frag,"l1",PopupWindow.class),
                bindingField=field(frag,"l0"),
                clickOwner=field(click,"a",frag);
            if(load.getReturnType()!=void.class||bind.getReturnType()!=void.class
                    ||clicked.getReturnType()!=void.class||getter.getReturnType()!=String.class)
                throw new IllegalStateException("7.0 lyric binding ABI mismatch");
            // Complete preflight first; Xposed hooks are process-lifetime.
            host=context;loadMethod=load;nativeTimeline=timeline;
            XC_MethodHook revocation=new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){if(ready)clearAccount();}
            };
            for(Method changed:new Method[]{mark,remove,clear})XposedBridge.hookMethod(changed,revocation);
            XposedBridge.hookAllConstructors(store,new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){
                    if(!p.hasThrowable()){
                        observedStore=new WeakReference<>(p.thisObject);
                        refreshObservedAccount();
                    }
                }
            });
            XposedBridge.hookMethod(active,new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){
                    if(!p.hasThrowable()){
                        observedStore=new WeakReference<>(p.thisObject);
                        observeAccount(p.getResult());
                    }
                }
            });
            XposedBridge.hookMethod(load,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){beforeLoad(p);}
            });
            XposedBridge.hookMethod(parse,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){beforeParser(p);}
                protected void afterHookedMethod(MethodHookParam p){afterParser(p,parse);}
            });
            XposedBridge.hookMethod(bind,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){beforeBind(p,vmField,ptrField);}
                protected void afterHookedMethod(MethodHookParam p){afterBind(p,vmField,bindingField);}
            });
            XposedBridge.hookMethod(getter,new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){
                    Material scoped=binding.get();
                    if(scoped==null||scoped.owner.vm.get()!=p.thisObject||scoped.translation.isEmpty()
                            ||!current(scoped.owner))return;
                    try{
                        Object song=call(scoped.ptr.get(),"get");
                        if(Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"hasTranslation",
                            new Class<?>[]{String.class},scoped.translation)))p.setResult(scoped.translation);
                    }catch(Exception ignored){}
                }
            });
            XposedBridge.hookMethod(pronunciationMatch,new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){
                    Material scoped=binding.get();
                    if(p.hasThrowable()||scoped==null||scoped.pronunciation.isEmpty()
                            ||!current(scoped.owner)||p.args.length!=1||p.args[0]==null)return;
                    try{
                        Object song=call(scoped.ptr.get(),"get");
                        if(!Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"hasPronunciation",
                                new Class<?>[]{String.class},scoped.pronunciation)))return;
                        Object offered=p.args[0];long n=((Number)call(offered,"size")).longValue();
                        if(n<0||n>128)return;
                        for(long i=0;i<n;i++)if(scoped.pronunciation.equals(str(
                                ContentLanguageLyricsNative.call(offered,"get",new Class<?>[]{long.class},i)))){
                            p.setResult(scoped.pronunciation);return;
                        }
                    }catch(Exception unsupported){/* Preserve Apple's locale result. */}
                    // The vector is borrowed from Apple; never deallocate it.
                }
            });
            XposedBridge.hookMethod(clicked,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){
                    beforeMenu(p,clickOwner,vmField,ptrField);
                }
                protected void afterHookedMethod(MethodHookParam p){
                    try{afterMenu(p,clickOwner,vmField,ptrField,popup);}
                    finally{binding.remove();}
                }
            });
            XposedBridge.hookMethod(cleared,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){withdraw(p.thisObject);}
            });
            // A failed hook registration never leaves an active half-installed
            // adapter. Every callback except account observation requires ready.
            ready=true;
            refreshObservedAccount();
            note("HOOKS_INSTALLED_NOT_YET_DEVICE_VALIDATED");
        }catch(Throwable unavailable){
            if(unavailable instanceof VirtualMachineError||unavailable instanceof ThreadDeath)
                throw (Error)unavailable;
            ready=false;nativeTimeline=null;
            note("HOOKS_NOT_INSTALLED_"+unavailable.getClass().getSimpleName());
        }
    }
}
