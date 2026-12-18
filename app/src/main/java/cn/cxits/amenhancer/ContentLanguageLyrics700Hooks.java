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
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Native lyrics adapter for audited Apple Music 7.0 releases.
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
    private static volatile boolean ready;
    private static volatile String namespace="";
    private static volatile long generation;
    private static volatile Method loadMethod;
    private static volatile ContentLanguageLyricsNative nativeTimeline;
    private static volatile Context host;
    private static volatile WeakReference<Object> observedStore=new WeakReference<>(null);
    private ContentLanguageLyrics700Hooks(){}
    private static final class Owner {
        final WeakReference<Object> vm;
        volatile WeakReference<Object> item;
        volatile ContentLanguageLyricsNative.Tracks verifiedOfficial=ContentLanguageLyricsNative.Tracks.NONE;
        boolean reloadPending;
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
        final String translation,pronunciation,sourceLanguage;
        final String translationSource,pronunciationSource;
        final ContentLanguageLyricsNative.Tracks official;
        final ContentLanguageExternalLyrics.RequestTicket translationRequest,pronunciationRequest;
        volatile boolean translationAccepted,pronunciationAccepted,bound;
        volatile String translationFailure="",pronunciationFailure="";
        volatile ContentLanguageLyricsNative.PronunciationProof pronunciationProof;
        Material(Owner owner,Object ptr,String trans,String pron,String sourceLanguage,
                 ContentLanguageExternalLyrics.Projection overlay,
                 ContentLanguageLyricsNative.Tracks official,ContentLanguageLyricsNative.TrackSelection translated,
                 ContentLanguageLyricsNative.TrackSelection pronounced){
            this.owner=owner;this.ptr=new WeakReference<>(ptr);translation=trans;pronunciation=pron;
            this.sourceLanguage=sourceLanguage;
            translationSource=overlay.translationSource;pronunciationSource=overlay.pronunciationSource;this.official=official;
            translationRequest=ContentLanguageLyricsHooks.sourceRequest(owner.identity,true,translationSource,trans,overlay.translationRequest);
            pronunciationRequest=ContentLanguageLyricsHooks.sourceRequest(owner.identity,false,pronunciationSource,pron,overlay.pronunciationRequest);
            if(translated!=null){translationAccepted=translated.accepted;translationFailure=translated.failure;}
            if(pronounced!=null){
                pronunciationAccepted=pronounced.accepted;pronunciationFailure=pronounced.failure;
                pronunciationProof=pronounced.proof;
            }
        }
    }
    private static final class Attempt {
        final Owner owner;
        final String original,timeline,sourceLanguage;
        final ContentLanguageLyricsNative.Tracks official;
        final ContentLanguageExternalLyrics.Projection overlay;
        Attempt(Owner owner,String original,ContentLanguageExternalLyrics.Projection overlay,
                ContentLanguageLyricsNative.Tracks official,String timeline,String sourceLanguage){
            this.owner=owner;this.original=original;this.overlay=overlay;
            this.official=official;this.timeline=timeline;this.sourceLanguage=sourceLanguage;
        }
        boolean augmented(){return !original.equals(overlay.ttml);}
    }
    private static void note(String stage){
        if(diagnostics.incrementAndGet()<=48)
            HostRuntime.log("LYRIC_700_STAGE","stage="+stage);
    }
    private static Field field(Class<?> klass,String name,Class<?> type)throws Exception {
        Field result=klass.getDeclaredField(name);
        if(result.getType()!=type||Modifier.isStatic(result.getModifiers()))
            throw new NoSuchFieldException(name+" type");
        result.setAccessible(true);return result;
    }
    private static Field field(Class<?> klass,String name)throws Exception{
        // The runtime binding subclass inherits the picker from its generated base.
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
            if(next.isEmpty()){clearAccount();return;}
            synchronized(lock){
                if(next.equals(namespace))return;
                generation++;namespace=next;owners.clear();materials.clear();
            }
            ContentLanguageExternalLyrics.ready(new File(host.getNoBackupFilesDir(),"amh-lyrics700"),next);
            note("ACCOUNT_READY");
        }catch(Exception invalid){clearAccount();note("ACCOUNT_UNAVAILABLE");}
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
        // Display getters are context-sensitive; a translated label is not a
        // change of playback identity and must not fork lyric cache entries.
        return ContentLanguageDisplayHooks.withOriginalValues(()->rawIdentity(item));
    }
    private static ContentLanguageCache.Item rawIdentity(Object item)throws Exception {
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
                &&owner.queue==((Number)call(item,"getQueueId")).longValue();
        }catch(Exception invalid){return false;}
    }
    private static void reload(Owner owner){
        if(owner==null)return;
        synchronized(lock){if(owner.reloadPending)return;owner.reloadPending=true;}
        main.post(()->{
            synchronized(lock){owner.reloadPending=false;}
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
            if(song==null){withdraw(p.thisObject);return;}
            long queue=((Number)call(item,"getQueueId")).longValue();
            Owner retained=null;
            synchronized(lock){
                for(Owner old:owners)if(old.vm.get()==p.thisObject&&old.epoch==generation
                        &&old.account.equals(namespace)&&old.queue==queue
                        &&old.identity.sourceId.equals(song.sourceId)&&old.identity.catalogId.equals(song.catalogId)){
                    old.item=new WeakReference<>(item);retained=old;break;
                }
            }
            // Keep original-track availability for the same playback, but issue
            // a new load owner so old parser completions cannot win a new load.
            ContentLanguageLyricsNative.Tracks official=retained==null
                ?ContentLanguageLyricsNative.Tracks.NONE:retained.verifiedOfficial;
            Owner owner=new Owner(p.thisObject,item,song,queue);
            owner.verifiedOfficial=official;
            synchronized(lock){
                owners.removeIf(o->o.vm.get()==null||o.vm.get()==p.thisObject);
                // Keep an already bound old pointer during a same-playback reload.
                // Unfinished old parser results still lose their owner.
                materials.removeIf(m->m.owner.vm.get()==null||m.ptr.get()==null
                    ||m.owner.vm.get()==p.thisObject&&(!m.bound||!samePlayback(m.owner,owner)));
                owners.add(owner);while(owners.size()>8)owners.remove(0);
            }
            long duration=((Number)call(item,"getPlaybackDuration")).longValue();
            long seconds=duration>1800?Math.round(duration/1000.0):duration;
            ContentLanguageExternalLyrics.observe(owner.identity,seconds,()->reload(owner));
        }catch(Throwable invalid){withdraw(p.thisObject);note("LOAD_IDENTITY_UNAVAILABLE");}
    }
    private static String body(String xml){
        if(xml==null)return "";
        int start=xml.indexOf("<body"),close=xml.indexOf("</body>");
        return start<0||close<=start?"":xml.substring(start,close+7);
    }
    private static void beforeParser(XC_MethodHook.MethodHookParam p,Method nativeMethod){
        if(!ready||activeParser.get()!=null||p.args.length!=1||!(p.args[0] instanceof String))return;
        String apple=(String)p.args[0];
        if(apple.length()<120||apple.length()>ContentLanguageExternalLyricsDocument.MAX_TEXT
                ||!apple.contains("<tt")||body(apple).isEmpty())return;
        List<Owner> snapshot;
        synchronized(lock){snapshot=new ArrayList<>(owners);}
        snapshot.removeIf(owner->!current(owner));
        if(snapshot.isEmpty())return;
        Object baseline=null;
        try{
            // Parse the untouched document once for official-track evidence.
            // Inspecting a live SongInfoPtr would itself change the selection.
            baseline=XposedBridge.invokeOriginalMethod(nativeMethod,p.thisObject,new Object[]{apple});
            ContentLanguageLyricsNative.registerPointer(baseline);
            Object original=baseline==null?null:call(baseline,"get");
            if(original==null)return;
            String timeline=nativeTimeline.timeline(original),source=str(call(original,"getLanguage"));
            ContentLanguageLyricsNative.Tracks official=ContentLanguageLyricsNative.inspectOriginalTracks(original);
            Attempt found=null;
            for(Owner owner:snapshot){
                if(!current(owner))continue;
                ContentLanguageLyricsPolicy.Selection preference=ContentLanguageLyricsHooks.configuredForSource(source);
                String tChoice=ContentLanguageExternalLyrics.selected(owner.identity,true);
                String pChoice=ContentLanguageExternalLyrics.selected(owner.identity,false);
                ContentLanguageExternalLyrics.Projection projected=ContentLanguageExternalLyrics.project(
                    owner.identity,apple,preference.translation,source,
                    !official.requestedForPolicy(true,tChoice,preference).isEmpty(),
                    !official.requestedForPolicy(false,pChoice,preference).isEmpty());
                if(projected.ttml==null||!body(apple).equals(body(projected.ttml))){
                    note("OVERLAY_ORIGINAL_BODY_REJECTED");continue;
                }
                if(found!=null&&(!found.owner.identity.catalogId.equals(owner.identity.catalogId)
                        ||found.owner.queue!=owner.queue))return;
                found=new Attempt(owner,apple,projected,official,timeline,source);
            }
            if(found==null)return;
            activeParser.set(found);
            if(found.augmented())p.args[0]=found.overlay.ttml;
        }catch(Throwable rejected){
            if(rejected instanceof VirtualMachineError||rejected instanceof ThreadDeath)throw (Error)rejected;
            note("ORIGINAL_TRACK_EVIDENCE_UNAVAILABLE");
        }finally{ContentLanguageLyricsNative.release(baseline);}
    }
    private static String requestedOfficial(Owner owner,boolean translation,
            ContentLanguageLyricsNative.Tracks official,String sourceLanguage){
        String sourceChoice=ContentLanguageExternalLyrics.selected(owner.identity,translation);
        ContentLanguageLyricsPolicy.Selection preference=ContentLanguageLyricsHooks.configuredForSource(sourceLanguage);
        // The actual original language decides which Apple axis is useful.
        // zh-Hans songs need no zh-Hant translation. AUTO never borrows the
        // first offered language when the requested script is unavailable.
        return official.requestedForPolicy(translation,sourceChoice,preference);
    }
    private static Material prepareMaterial(Attempt attempted,Object result,Object song){
        // Original text/timing has already been verified against the untouched
        // baseline. Only native Script selection is now changed; no TTML body
        // text, word ID, timestamp or metadata string is rewritten.
        String glyph=ContentLanguageLyricsNative.enforcePreferredOriginalScript(song,
            ContentLanguageLyricsHooks.configuredForSource(attempted.sourceLanguage));
        if(!"NOT_REQUESTED".equals(glyph))note("ORIGINAL_GLYPH_PARSE_"+glyph);
        ContentLanguageExternalLyrics.Projection overlay=attempted.overlay;
        String trans=overlay.translationSource.isEmpty()?requestedOfficial(
            attempted.owner,true,attempted.official,attempted.sourceLanguage):overlay.translationLanguage;
        String pron=overlay.pronunciationSource.isEmpty()?requestedOfficial(
            attempted.owner,false,attempted.official,attempted.sourceLanguage):overlay.pronunciationLanguage;
        // A parse-time choice is only a content receipt. It is not an applied
        // request until the fragment binds this exact song and queue pointer.
        ContentLanguageLyricsNative.TrackSelection translated=overlay.translationSource.isEmpty()?null:
            ContentLanguageLyricsNative.selectTrackResult(song,true,trans);
        ContentLanguageLyricsNative.TrackSelection pronounced=overlay.pronunciationSource.isEmpty()?null:
            ContentLanguageLyricsNative.selectPronunciationResult(song,pron,null);
        return new Material(attempted.owner,result,trans,pron,attempted.sourceLanguage,
            overlay,attempted.official,translated,pronounced);
    }
    private static void rememberMaterial(Material material){
        synchronized(lock){
            if(!current(material.owner))return;
            materials.removeIf(m->m.ptr.get()==null||m.ptr.get()==material.ptr.get());
            materials.add(material);
            while(materials.size()>12)materials.remove(0);
        }
    }
    private static void afterParser(XC_MethodHook.MethodHookParam p,Method nativeMethod){
        if(!p.hasThrowable())ContentLanguageLyricsNative.registerPointer(p.getResult());
        Attempt attempted=activeParser.get();activeParser.remove();
        if(attempted==null)return;
        Object result=p.getResult();
        Material parsedMaterial=null;
        try{
            if(p.hasThrowable()||result==null||!current(attempted.owner))
                throw new IllegalStateException("Stale or failed native lyric parse");
            Object song=call(result,"get");
            if(song==null||!attempted.timeline.equals(nativeTimeline.timeline(song)))
                throw new IllegalStateException("Native original lyric structure changed");
            ContentLanguageExternalLyrics.Projection overlay=attempted.overlay;
            parsedMaterial=prepareMaterial(attempted,result,song);
            boolean translated=!overlay.translationSource.isEmpty()&&parsedMaterial.translationAccepted;
            boolean pronounced=!overlay.pronunciationSource.isEmpty()&&parsedMaterial.pronunciationAccepted;
            if(attempted.augmented()&&!translated&&!pronounced)
                throw new IllegalStateException("Native parser did not select external material");
            rememberMaterial(parsedMaterial);
            if(attempted.augmented())note("NATIVE_ACCEPTED_t"+translated+"_p"+pronounced+"_"+nativeLineCounts(song));
        }catch(Throwable rejected){
            if(rejected instanceof VirtualMachineError||rejected instanceof ThreadDeath)throw (Error)rejected;
            if(current(attempted.owner)){
                if(parsedMaterial!=null){
                    if(!attempted.overlay.translationSource.isEmpty())
                        ContentLanguageExternalLyrics.nativeResult(parsedMaterial.translationRequest,false,
                            parsedMaterial.translationFailure.isEmpty()?"NATIVE_PARSE_REJECTED":parsedMaterial.translationFailure);
                    if(!attempted.overlay.pronunciationSource.isEmpty())
                        ContentLanguageExternalLyrics.nativeResult(parsedMaterial.pronunciationRequest,false,
                            parsedMaterial.pronunciationFailure.isEmpty()?"NATIVE_PARSE_REJECTED":parsedMaterial.pronunciationFailure);
                }else ContentLanguageLyricsHooks.externalNativeFailure(attempted.overlay,"NATIVE_PARSE_REJECTED");
            }
            if(!attempted.augmented())return;
            note("NATIVE_OVERLAY_REJECTED_"+rejected.getClass().getSimpleName());
            try{
                Object restored=XposedBridge.invokeOriginalMethod(nativeMethod,p.thisObject,new Object[]{attempted.original});
                if(restored!=null){
                    ContentLanguageLyricsNative.registerPointer(restored);
                    p.setResult(restored);
                    if(result!=null&&result!=restored)ContentLanguageLyricsNative.release(result);
                    if(current(attempted.owner)){
                        ContentLanguageExternalLyrics.Projection plain=new ContentLanguageExternalLyrics.Projection(attempted.original,"","");
                        rememberMaterial(prepareMaterial(new Attempt(attempted.owner,attempted.original,plain,attempted.official,attempted.timeline,attempted.sourceLanguage),
                            restored,call(restored,"get")));
                    }
                }
            }catch(Throwable fallback){
                if(fallback instanceof VirtualMachineError||fallback instanceof ThreadDeath)throw (Error)fallback;
                note("ORIGINAL_PARSE_RESTORE_FAILED");
            }
        }
    }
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
                                if(!str(call(line,"getHtmlPronunciationLineText")).replace("\u200B","").trim().isEmpty())pronounced++;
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
            if(m.owner.vm.get()!=vm||m.ptr.get()!=ptr
                    ||!(current(m.owner)||m.bound&&latest(m.owner)!=null))continue;
            try{
                if(!ContentLanguageLyricsNative.matchesIdentity(ptr,m.owner.identity.catalogId,m.owner.queue))continue;
                return m;
            }catch(Exception stale){/* A released/unassigned pointer cannot prove its owner. */}
        }
        return null;
    }
    /** Report a real applied provider only for the exact current JNI lyric
     * pointer. AUTO is a selection policy, never a source identity. */
    private static String actualSource(Object vm,Object ptr,boolean translation){
        Material accepted=material(vm,ptr);
        if(accepted==null)return "";
        try{
            return ContentLanguageLyricsNative.actualSourceForPointer(ptr,translation,
                translation?accepted.translationSource:accepted.pronunciationSource,
                translation?accepted.translation:accepted.pronunciation,
                translation?accepted.translationAccepted:accepted.pronunciationAccepted,accepted.official,accepted.pronunciationProof);
        }catch(Exception released){return "";}
    }
    private static void reportMaterialBound(Material selected,Object vm,Object ptr){
        if(selected==null||!current(selected.owner))return;
        try{
            String identity=ContentLanguageLyricsNative.identityState(ptr,selected.owner.identity.catalogId,selected.owner.queue);
            if(!"MATCH".equals(identity)){
                if("IDENTITY_CHANGED".equals(identity)){
                    ContentLanguageExternalLyrics.nativeResult(selected.translationRequest,false,identity);
                    ContentLanguageExternalLyrics.nativeResult(selected.pronunciationRequest,false,identity);
                }
                note("BIND_"+identity);return;
            }
            if(matchDiagnostics.incrementAndGet()<=60)
                HostRuntime.log("CONTENT_LYRIC_BIND_DIAGNOSTIC","state=BOUND translation="+selected.translationAccepted
                    +" pronunciation="+selected.pronunciationAccepted+" reason="+selected.pronunciationFailure);
            ContentLanguageLyricsHooks.externalNativeBound(selected.owner.identity,true,selected.translationRequest,
                actualSource(vm,ptr,true),selected.translationFailure);
            ContentLanguageLyricsHooks.externalNativeBound(selected.owner.identity,false,selected.pronunciationRequest,
                actualSource(vm,ptr,false),selected.pronunciationFailure);
            selected.bound=true;
        }catch(Exception invalid){note("BIND_IDENTITY_UNAVAILABLE");}
    }
    private static boolean appleOption(Object vm,Object ptr,boolean translation){
        // Availability is evidence about this playback's untouched Apple document,
        // not the lifetime of a single in-flight parser pointer. Selection still
        // uses actualSource() and its exact current pointer/content proof.
        List<Owner> snapshot;synchronized(lock){snapshot=new ArrayList<>(owners);}
        for(Owner owner:snapshot)if(owner.vm.get()==vm&&current(owner)
                &&owner.verifiedOfficial.available(translation))return true;
        Material accepted=material(vm,ptr);
        return accepted!=null&&accepted.official.available(translation);
    }
    private static void beforeBind(XC_MethodHook.MethodHookParam p,Field vmField,Field ptrField){
        if(p.args.length!=1)return;
        try{
            Object vm=vmField.get(p.thisObject),ptr=p.args[0];
            if(ptrField.get(p.thisObject)==ptr ||ptr!=null){
                Material candidate=material(vm,ptr);
                if(candidate!=null)binding.set(candidate);
                else if(matchDiagnostics.incrementAndGet()<=60){
                    String state="NO_OWNER";List<Owner> snapshot;synchronized(lock){snapshot=new ArrayList<>(owners);}
                    for(Owner owner:snapshot)if(owner.vm.get()==vm&&current(owner)){
                        state=ContentLanguageLyricsNative.identityState(ptr,owner.identity.catalogId,owner.queue);break;
                    }
                    HostRuntime.log("CONTENT_LYRIC_BIND_DIAGNOSTIC","state="+state+" registered="
                        +ContentLanguageLyricsNative.registeredPointer(ptr));
                }
            }
        }catch(Exception ignored){}
    }
    private static void afterBind(XC_MethodHook.MethodHookParam p,Field vmField,Field widgetField,Field pickerField){
        try{
            Material selected=binding.get();
            if(p.hasThrowable()){
                if(selected!=null&&current(selected.owner)){
                    ContentLanguageExternalLyrics.nativeResult(selected.translationRequest,false,"NATIVE_BIND_REJECTED");
                    ContentLanguageExternalLyrics.nativeResult(selected.pronunciationRequest,false,"NATIVE_BIND_REJECTED");
                }
                return;
            }
            if(selected!=null&&current(selected.owner)){
                Object ptr=selected.ptr.get(),song=ptr==null?null:call(ptr,"get"),vm=vmField.get(p.thisObject);
                if(song!=null){
                    // Apple's R2 binding may choose a glyph variant after
                    // parsing. Reassert only the actual user's preferred
                    // native Chinese script on the exact current lyric pointer.
                    String glyph=ContentLanguageLyricsNative.enforcePreferredOriginalScript(song,
                        ContentLanguageLyricsHooks.configuredForSource(selected.sourceLanguage));
                    if(!"NOT_REQUESTED".equals(glyph))note("ORIGINAL_GLYPH_BIND_"+glyph);
                }
                if(song!=null&&!selected.translation.isEmpty()){
                    ContentLanguageLyricsNative.TrackSelection result=ContentLanguageLyricsNative.selectTrackResult(
                        song,true,selected.translation);
                    selected.translationAccepted=result.accepted;selected.translationFailure=result.failure;
                    if(selected.translationAccepted)
                        ContentLanguageLyricsNative.call(call(vm,"getTranslationAvailableLiveResult"),"setValue",
                            new Class<?>[]{Object.class},Boolean.TRUE);
                }
                if(song!=null&&!selected.pronunciation.isEmpty()){
                    ContentLanguageLyricsNative.TrackSelection result=ContentLanguageLyricsNative.selectPronunciationResult(
                        song,selected.pronunciation,selected.pronunciationProof);
                    selected.pronunciationAccepted=result.accepted;selected.pronunciationFailure=result.failure;
                    if(result.proof!=null&&selected.pronunciationProof==null)selected.pronunciationProof=result.proof;
                    if(selected.pronunciationAccepted)
                        ContentLanguageLyricsNative.call(call(vm,"getPronunciationAvailableLiveResult"),"setValue",
                            new Class<?>[]{Object.class},Boolean.TRUE);
                }
                if(ContentLanguageLyricsNative.matchesIdentity(ptr,selected.owner.identity.catalogId,selected.owner.queue))
                    selected.owner.verifiedOfficial=selected.official;
                reportMaterialBound(selected,vm,ptr);
            }
            Object root=widgetField.get(p.thisObject);
            Object picker=pickerField.get(root);
            if(picker instanceof View&&canChooseCurrent(vmField.get(p.thisObject))){
                ((View)picker).setVisibility(View.VISIBLE);
                note("TRANSLATIONS_BUTTON_VISIBLE");
            }else note("TRANSLATIONS_BUTTON_NO_OWNER");
        }catch(Exception ignored){note("TRANSLATIONS_BUTTON_LOOKUP_FAILED");}
        finally{binding.remove();}
    }
    /** A picker follows a new pointer for this same song, but an old async
     * parse never regains ownership when loadLyrics creates a replacement. */
    private static Owner latest(Owner ticket){
        if(ticket==null||ticket.epoch!=generation||!ticket.account.equals(namespace))return null;
        List<Owner> snapshot;synchronized(lock){snapshot=new ArrayList<>(owners);}
        for(Owner owner:snapshot)if(samePlayback(owner,ticket)&&current(owner))return owner;
        return null;
    }
    private static boolean samePlayback(Owner a,Owner b){
        return a!=null&&b!=null&&a.vm.get()!=null&&a.vm.get()==b.vm.get()
            &&a.epoch==b.epoch&&a.account.equals(b.account)&&a.queue==b.queue
            &&a.identity.sourceId.equals(b.identity.sourceId)&&a.identity.catalogId.equals(b.identity.catalogId);
    }
    private static boolean canChooseCurrent(Object vm){
        synchronized(lock){
            for(Owner owner:owners)if(owner.vm.get()==vm&&current(owner))return true;
        }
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
            java.util.function.BooleanSupplier fresh=()->latest(own)!=null&&player==safeField(vm,fragment);
            // Selecting a card reloads the same Apple song and replaces its
            // native SongInfoPtr. A picker locked to the previous pointer
            // would stop updating precisely when the new provider succeeds.
            // Re-read the current pointer every refresh; current(owner)
            // revokes this dialog on a real song/account change.
            java.util.function.Function<Boolean,String> applied=
                translation->fresh.getAsBoolean()
                    ?actualSource(player,safeField(ptr,fragment),translation):"";
            java.util.function.Function<Boolean,Boolean> apple=
                translation->fresh.getAsBoolean()
                    &&appleOption(player,safeField(ptr,fragment),translation);
            if(ContentLanguageExternalLyricsUi.attach(window,own.identity,fresh,()->reload(latest(own)),applied,apple))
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
    private static final class ToggleFeedback {
        final Owner owner;final Object fragment;final PopupWindow popup;final boolean enabling;
        ToggleFeedback(Owner owner,Object fragment,PopupWindow popup,boolean enabling){
            this.owner=owner;this.fragment=fragment;this.popup=popup;this.enabling=enabling;
        }
    }
    /** Optional callbacks observed only around an actual user request to show an
     * axis. Native setters are also used by automatic bindings and cannot prove
     * user intent. Failure here must not disable the audited lyric adapter. */
    private static void installToggleFeedback(AppleMusic7Release release,ClassLoader loader,
            Class<?> fragment,Field vmField,Field ptrField){
        for(boolean translation:new boolean[]{false,true})try{
            Class<?> callback=Class.forName(translation
                ?release.translationClickClass()
                :release.pronunciationClickClass(),false,loader);
            callback.getDeclaredConstructor(fragment,PopupWindow.class);
            Method invoke=callback.getDeclaredMethod("invoke",Object.class);
            if(invoke.getReturnType()!=Object.class)throw new NoSuchMethodException("Lyric toggle callback ABI");
            boolean flatToggle=release.uses710Abi();
            Field owner=field(callback,translation&&!flatToggle?"c":"b");
            Field popup=field(callback,translation&&!flatToggle?"b":"a");
            Field selector=translation&&!flatToggle?field(callback,"a",int.class):null;
            XposedBridge.hookMethod(invoke,new XC_MethodHook(){
                private final ThreadLocal<ArrayDeque<Object>> calls=new ThreadLocal<>();
                protected void beforeHookedMethod(MethodHookParam p){
                    Object captured=Boolean.FALSE;
                    try{
                        if(p.args.length==1&&p.args[0] instanceof View
                                &&(selector==null||selector.getInt(p.thisObject)==1)){
                            Object target=owner.get(p.thisObject),window=popup.get(p.thisObject);
                            if(fragment.isInstance(target)&&window instanceof PopupWindow){
                                Object vm=vmField.get(target),ptr=ptrField.get(target);
                                Owner selected=null;
                                List<Owner> snapshot;synchronized(lock){snapshot=new ArrayList<>(owners);}
                                for(Owner candidate:snapshot)if(candidate.vm.get()==vm&&current(candidate)){
                                    selected=candidate;break;
                                }
                                if(selected!=null&&ContentLanguageLyricsNative.matchesIdentity(
                                        ptr,selected.identity.catalogId,selected.queue)){
                                    Object live=call(vm,translation?"getTranslationSelectedLiveResult":"getPronunciationSelectedLiveResult");
                                    Object before=call(live,"getValue");
                                    if(before instanceof Boolean)
                                        captured=new ToggleFeedback(selected,target,(PopupWindow)window,Boolean.FALSE.equals(before));
                                }
                            }
                        }
                    }catch(Exception ignored){/* Preserve all original toggle behavior. */}
                    ArrayDeque<Object> stack=calls.get();
                    if(stack==null){stack=new ArrayDeque<>();calls.set(stack);}
                    stack.push(captured);
                }
                protected void afterHookedMethod(MethodHookParam p){
                    ArrayDeque<Object> stack=calls.get();
                    Object captured=stack==null||stack.isEmpty()?null:stack.pop();
                    try{
                        if(p.hasThrowable()||!(captured instanceof ToggleFeedback))return;
                        ToggleFeedback ticket=(ToggleFeedback)captured;
                        Owner selected=latest(ticket.owner);
                        if(selected==null||vmField.get(ticket.fragment)!=selected.vm.get()
                                ||!ContentLanguageLyricsNative.matchesIdentity(ptrField.get(ticket.fragment),
                                    selected.identity.catalogId,selected.queue))return;
                        if(ticket.enabling)ContentLanguageExternalLyricsUi.nativeToggle(ticket.popup,translation);
                        else ContentLanguageExternalLyricsUi.nativeToggleOff(ticket.popup,translation);
                    }catch(Exception ignored){/* Feedback never changes the native result. */}
                    finally{if(stack==null||stack.isEmpty())calls.remove();}
                }
            });
        }catch(Throwable unavailable){
            if(unavailable instanceof VirtualMachineError||unavailable instanceof ThreadDeath)throw (Error)unavailable;
            note("TOGGLE_FEEDBACK_UNAVAILABLE");
        }
    }
    static synchronized void install(Context context,ClassLoader loader){
        if(ready||context==null||loader==null)return;
        try{
            PackageInfo info=context.getPackageManager().getPackageInfo("com.apple.android.music",0);
            AppleMusic7Release release=AppleMusic7Release.match(info.versionName,info.getLongVersionCode());
            if(release==null)return;
            AppleMusic700Abi.Facts facts=AppleMusic700Abi.probe(release,loader);
            if(!facts.lyricsCore||!facts.lyricsFragment||facts.oldMenu)return;
            Class<?> vm=Class.forName("com.apple.android.music.player.viewmodel.PlayerLyricsViewModel",false,loader);
            Class<?> item=Class.forName("com.apple.android.music.model.PlaybackItem",false,loader);
            Class<?> nativePtr=Class.forName(ContentLanguageLyricsNative.POINTER,false,loader);
            ContentLanguageLyricsNative timeline=new ContentLanguageLyricsNative(loader);
            Class<?> frag=Class.forName("com.apple.android.music.player.fragment.PlayerLyricsViewFragment",false,loader);
            Class<?> click=Class.forName("com.apple.android.music.player.fragment."+release.menuClick,false,loader);
            Class<?> parser=Class.forName(ContentLanguageLyricsNative.PARSER,false,loader);
            Class<?> store=Class.forName("com.apple.android.music.storeapi.stores.AccountStore",false,loader);
            Class<?> appleAccount=Class.forName("com.apple.android.music.storeapi.model.Account",false,loader);
            Method load=vm.getDeclaredMethod("loadLyrics",item);
            Method parse=parser.getDeclaredMethod("songInfoFromTTML",String.class);
            Method bind=frag.getDeclaredMethod(release.updateSongMethod(),nativePtr);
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
            Field vmField=field(frag,release.lyricViewModel,vm),ptrField=field(frag,release.songPointer,nativePtr),
                popup=field(frag,release.lyricPopup,PopupWindow.class),
                bindingField=field(frag,release.viewBinding),
                pickerField=field(bindingField.getType(),release.pickerView),
                clickOwner=field(click,"a",frag);
            if(Modifier.isStatic(bindingField.getModifiers())||Modifier.isStatic(pickerField.getModifiers())
                    ||!View.class.isAssignableFrom(pickerField.getType()))
                throw new NoSuchFieldException("7.0 lyric picker ABI");
            if(load.getReturnType()!=void.class||bind.getReturnType()!=void.class
                    ||clicked.getReturnType()!=void.class||getter.getReturnType()!=String.class)
                throw new IllegalStateException("7.0 lyric binding ABI mismatch");
            // Complete preflight first; Xposed hooks are process-lifetime.
            ContentLanguageLyricsHooks.installNativeTrackObservers(loader);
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
                protected void beforeHookedMethod(MethodHookParam p){beforeParser(p,parse);}
                protected void afterHookedMethod(MethodHookParam p){afterParser(p,parse);}
            });
            XposedBridge.hookMethod(bind,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){beforeBind(p,vmField,ptrField);}
                protected void afterHookedMethod(MethodHookParam p){afterBind(p,vmField,bindingField,pickerField);}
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
            installToggleFeedback(release,loader,frag,vmField,ptrField);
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
