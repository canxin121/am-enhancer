package cn.cxits.amenhancer;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import java.io.*;
import java.lang.ref.WeakReference;
import java.lang.reflect.*;
import java.net.URLEncoder;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Independent official lyric documents and scoped native selections. No Apple preference writes. */
final class ContentLanguageLyricsHooks {
    private static final String VIEWMODEL="com.apple.android.music.player.viewmodel.PlayerLyricsViewModel";
    private static final String FRAGMENT="com.apple.android.music.player.fragment.PlayerLyricsViewFragment";
    private static final String PLAYBACK="com.apple.android.music.model.PlaybackItem";
    private static final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"AMEnhancer-lyric-read");t.setDaemon(true);return t;});
    private static final AtomicLong epoch=new AtomicLong(), loads=new AtomicLong(), reads=new AtomicLong(), selections=new AtomicLong(), rebuilds=new AtomicLong(), missing=new AtomicLong(), failed=new AtomicLong(), staleResults=new AtomicLong();
    private static final AtomicBoolean refreshing=new AtomicBoolean();
    private static volatile ContentLanguageLyricsPolicy.Selection selection=new ContentLanguageLyricsPolicy.Selection("","","","","host","host");
    private static volatile String account="",state="DISABLED",lastFailure="";
    private static volatile long revision=-1,hostEpoch=-1;
    private static volatile ContentLanguageLyricsCache.ClearResult lastClear;
    private static volatile ClassLoader loader;
    private static volatile ContentLanguageLyricsNative nativeApi;
    private static volatile ContentLanguageLyricsCache.Store store;
    private static volatile Map<String,ContentLanguageLyricsCache.Reference> active=Collections.emptyMap();
    private static volatile Set<String> conflicts=Collections.emptySet();
    private static volatile Set<String> revokedSources=Collections.emptySet();
    private static final List<Owner> owners=new ArrayList<>();
    private static final List<Projection> pointers=new ArrayList<>();
    private static final List<HostLyricMaterial> hostMaterials=new ArrayList<>();
    private static final ThreadLocal<Boolean> moduleParserCall=ThreadLocal.withInitial(()->false);
    private static final ThreadLocal<HostParserAttempt> hostParserCall=new ThreadLocal<>();
    private static final ThreadLocal<Projection> nativeBindScope=new ThreadLocal<>();
    private static final AtomicLong hostParserApplied=new AtomicLong(),hostParserRejected=new AtomicLong();
    private static final ThreadLocal<Publication> publishing=new ThreadLocal<>();
    private static volatile Method loadMethod,timelineMethod;
    private static boolean installed;
    private ContentLanguageLyricsHooks(){}
    static boolean enabled(){return selection.active();}
    static String selectionKey(){return selection.key();}
    /** The 6.5 and 7.0 adapters must honor the same persisted reading
     * preference when deciding whether an Apple native track is applicable. */
    static ContentLanguageLyricsPolicy.Selection configuredForSource(String language){
        return selection.forSource(language);
    }
    static synchronized void onConfig(Bundle state){
        Bundle b=state==null?null:state.getBundle("contentLanguages");if(b==null)return;
        long incoming=b.getLong("revision",0);if(incoming<revision)return;
        try{
            ContentLanguageLyricsPolicy.Selection next="automatic".equals(b.getString("lyricSelectionMode",""))
                ?ContentLanguageLyricsPolicy.Selection.automatic(b.getString("lyricTranslationLanguage",""))
                :new ContentLanguageLyricsPolicy.Selection(
                b.getString("lyricTranslationLanguage",""),b.getString("lyricOriginalScript",""),
                b.getString("lyricPronunciationLanguage",""),b.getString("lyricPronunciationScript",""),
                b.getString("lyricTranslationDisplay","host"),b.getString("lyricPronunciationDisplay","host"));
            boolean materialChanged=!next.key().equals(selection.key()),changed=!next.configurationKey().equals(selection.configurationKey());selection=next;revision=incoming;
            if(changed){
                epoch.incrementAndGet();lastClear=null;if(materialChanged){active=Collections.emptyMap();conflicts=Collections.emptySet();revokedSources=Collections.emptySet();}pointers.clear();
                hostMaterials.clear();
                ContentLanguageLyricsHooks.state=next.active()?(account.isEmpty()||materialChanged?"WAITING_RESOURCE":"READY"):"DISABLED";refreshObserved();
            }
        }catch(IllegalArgumentException invalid){lastFailure="INVALID_LYRIC_POLICY";}
    }
    static synchronized void invalidateAccount(){
        ContentLanguageExternalLyrics.invalidateAccount();
        account="";hostEpoch=-1;epoch.incrementAndGet();lastClear=null;active=Collections.emptyMap();conflicts=Collections.emptySet();revokedSources=Collections.emptySet();pointers.clear();state="ACCOUNT_CHANGED";
        hostMaterials.clear();
        // Do not reload an old account's item during sign out. New host load calls establish fresh owners.
        owners.clear();
    }
    /** Content worker entry; reading the index never runs on the UI/renderer thread. */
    static void ready(File root,String namespace,long sourceEpoch)throws Exception{
        if(!enabled()||sourceEpoch!=ContentLanguageRuntime.sourceGeneration())return;
        if(namespace==null||!namespace.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Hashed lyric namespace required");
        ContentLanguageExternalLyrics.ready(root,namespace);
        synchronized(ContentLanguageLyricsHooks.class){
            if(!account.isEmpty()&&!namespace.equals(account)){
                account="";epoch.incrementAndGet();lastClear=null;active=Collections.emptyMap();conflicts=Collections.emptySet();revokedSources=Collections.emptySet();pointers.clear();owners.clear();
            }
        }
        final long started=epoch.get();final String key=selection.key();
        synchronized(ContentLanguageLyricsHooks.class){
            if(namespace.equals(account)&&sourceEpoch==hostEpoch&&sourceEpoch==ContentLanguageRuntime.sourceGeneration()&&state.equals("READY"))return;
        }
        if(store==null)store=new ContentLanguageLyricsCache.Store(new File(root,"lyrics"),ContentLanguageLyricsCache.DEFAULT_LIMIT);
        Set<String> diskConflicts=new HashSet<>();
        Map<String,ContentLanguageLyricsCache.Reference> loaded=store.index(namespace,key,()->started==epoch.get()&&key.equals(selection.key())&&sourceEpoch==ContentLanguageRuntime.sourceGeneration(),diskConflicts);
        Set<String> revoked=store.retainedSources(namespace,key,()->started==epoch.get()&&key.equals(selection.key())&&sourceEpoch==ContentLanguageRuntime.sourceGeneration());
        for(ContentLanguageLyricsCache.Reference ref:loaded.values())revoked.remove(ref.sourceId);
        synchronized(ContentLanguageLyricsHooks.class){
            if(started!=epoch.get()||!key.equals(selection.key())||sourceEpoch!=ContentLanguageRuntime.sourceGeneration())return;
            account=namespace;hostEpoch=sourceEpoch;active=Collections.unmodifiableMap(loaded);conflicts=Collections.unmodifiableSet(diskConflicts);revokedSources=Collections.unmodifiableSet(revoked);
            state=store.corruptRecords()==0?"READY":"READY_WITH_GAPS";lastFailure=store.corruptRecords()==0?"":"CORRUPT_LYRIC_RECORDS";
        }
        refreshObserved();
    }
    private static final Set<Class<?>> nativeTrackObserverClasses=new HashSet<>();
    /** Observe only audited native methods. Their result/exception is untouched;
     * receipts apply solely to parser roots registered by this lyric adapter. */
    static synchronized void installNativeTrackObservers(ClassLoader classLoader)throws Exception{
        Class<?> song=Class.forName(ContentLanguageLyricsNative.SONG,false,classLoader);
        if(nativeTrackObserverClasses.contains(song))return;
        Class<?> pointer=Class.forName(ContentLanguageLyricsNative.POINTER,false,classLoader);
        Method pronunciation=song.getDeclaredMethod("setPronunciation",String.class),
            script=song.getDeclaredMethod("setScript",String.class);
        Method[] releases={pointer.getMethod("deallocate"),pointer.getMethod("deallocate",boolean.class),
            pointer.getMethod("close")};
        for(Method setter:new Method[]{pronunciation,script}){
            final boolean isScript=setter==script;
            XposedBridge.hookMethod(setter,new XC_MethodHook(){
                private final ThreadLocal<ArrayDeque<ContentLanguageLyricsNative.PronunciationAttempt>> calls=new ThreadLocal<>();
                protected void beforeHookedMethod(MethodHookParam p){
                    ArrayDeque<ContentLanguageLyricsNative.PronunciationAttempt> stack=calls.get();
                    if(stack==null){stack=new ArrayDeque<>();calls.set(stack);}
                    stack.push(ContentLanguageLyricsNative.beforePronunciation(p.thisObject));
                }
                protected void afterHookedMethod(MethodHookParam p){
                    ArrayDeque<ContentLanguageLyricsNative.PronunciationAttempt> stack=calls.get();
                    ContentLanguageLyricsNative.PronunciationAttempt attempt=stack==null||stack.isEmpty()?null:stack.pop();
                    try{
                        if(isScript)ContentLanguageLyricsNative.afterScript(attempt);
                        else ContentLanguageLyricsNative.afterPronunciation(p.thisObject,
                            p.args.length==1?Objects.toString(p.args[0],""):"",
                            !p.hasThrowable()&&Boolean.TRUE.equals(p.getResult()),attempt);
                    }finally{if(stack==null||stack.isEmpty())calls.remove();}
                }
            });
            ContentLanguageLyricsNative.pronunciationObserverInstalled(setter);
        }
        XC_MethodHook release=new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam p){
                // JavaCPP declares these methods on a shared base class. Do not
                // make unrelated native/audio pointers wait on lyric inspection.
                if(pointer.isInstance(p.thisObject))ContentLanguageLyricsNative.forgetPointer(p.thisObject);
            }
        };
        for(Method method:releases)XposedBridge.hookMethod(method,release);
        nativeTrackObserverClasses.add(song);
    }
    static synchronized void install(ClassLoader classLoader){
        if(installed)return;installed=true;loader=classLoader;
        try{
            nativeApi=new ContentLanguageLyricsNative(classLoader);
            Class<?> vm=Class.forName(VIEWMODEL,false,classLoader), item=Class.forName(PLAYBACK,false,classLoader);
            Class<?> ptr=Class.forName(ContentLanguageLyricsNative.POINTER,false,classLoader);
            Method load=vm.getDeclaredMethod("loadLyrics",item);loadMethod=load;
            vm.getDeclaredMethod("getLyricsResult");Method buildMap=vm.getDeclaredMethod("buildTimeRangeToLyricsMap",ptr);
            if(buildMap.getDeclaringClass()!=vm || Modifier.isStatic(buildMap.getModifiers()) || buildMap.getReturnType()!=void.class
                    || buildMap.getParameterTypes().length!=1 || buildMap.getParameterTypes()[0]!=ptr)
                throw new NoSuchMethodException("Lyric timeline ABI");
            // DEX marks this exact host member PRIVATE FINAL in both audited versions.
            // Do not widen the generic native reflection helper or unrelated members.
            buildMap.setAccessible(true);timelineMethod=buildMap;
            // Preflight every mandatory fragment/native member before applying
            // ANY Xposed method hook. Apple Music 7.0.0 moved R2/F2/G2 and the
            // lyric-popup fields; registering half the 6.5.x hooks first would
            // leave a global MutableLiveData interceptor in an incompatible
            // player process after install() rejected the fragment.
            Class<?> fragment=Class.forName(FRAGMENT,false,classLoader);
            Method update=fragment.getDeclaredMethod("R2",ptr),
                showPronunciation=fragment.getDeclaredMethod("F2",ptr),
                showTranslation=fragment.getDeclaredMethod("G2",ptr);
            if(update.getReturnType()!=void.class||showPronunciation.getReturnType()!=boolean.class
                    ||showTranslation.getReturnType()!=boolean.class)
                throw new NoSuchMethodException("Audited lyric fragment ABI");
            Class<?> parserClass=Class.forName(ContentLanguageLyricsNative.PARSER,false,classLoader);
            Method hostParser=parserClass.getDeclaredMethod("songInfoFromTTML",String.class);
            Method resultValue=Class.forName("androidx.lifecycle.MutableLiveData",false,classLoader)
                .getDeclaredMethod("setValue",Object.class);
            Method cleared=vm.getDeclaredMethod("onCleared");
            installNativeTrackObservers(classLoader);
            XposedBridge.hookMethod(load,new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam p){beforeLoad(p,load);}});
            // Apple's ordinary lyric download uses its own parser and does not
            // pass through our optional official cache. Add validated external
            // sidecars at that exact parser boundary as well.
            XposedBridge.hookMethod(hostParser,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){beforeHostParser(p,hostParser);}
                protected void afterHookedMethod(MethodHookParam p){afterHostParser(p,hostParser);}
            });
            XposedBridge.hookMethod(resultValue,new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam p){guardResult(p);}});
            XposedBridge.hookMethod(buildMap,new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam p){guardMap(p);}});
            XposedBridge.hookMethod(cleared,new XC_MethodHook(){protected void beforeHookedMethod(MethodHookParam p){forget(p.thisObject);}});
            XposedBridge.hookMethod(update,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){
                    associateNative(p.thisObject,p.args[0]);
                    Projection scoped=projection(p.args[0]);
                    nativeBindScope.set(scoped);
                }
                protected void afterHookedMethod(MethodHookParam p){
                    try{
                        if(!p.hasThrowable())afterSelection(p.thisObject,p.args[0]);
                        else reportBindFailure(p.thisObject,p.args[0]);
                    }finally{nativeBindScope.remove();}
                }
            });
            XposedBridge.hookMethod(showTranslation,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){projectVisible(p,true);}});
            XposedBridge.hookMethod(showPronunciation,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){projectVisible(p,false);}});
            ContentLanguageLyricsStaticHooks.install(classLoader);
            HostRuntime.log("CONTENT_LYRICS_HOOK_INSTALLED","native_parser=true per_fragment=true runtime_hits_required=true");
        }catch(Throwable e){fatal(e);nativeApi=null;loadMethod=null;timelineMethod=null;state="UNSUPPORTED_LYRICS_ABI";lastFailure=e.getClass().getSimpleName();HostRuntime.log("CONTENT_LYRICS_HOOK_UNAVAILABLE",lastFailure);}
        // Optional popup integration must never withdraw the established lyric adapter.
        if(nativeApi!=null)ContentLanguageLyricsMenuHooks.install(classLoader);
    }
    static Bundle status(){
        Bundle b=new Bundle();b.putString("state",state);b.putString("failure",lastFailure);b.putBoolean("enabled",enabled());
        b.putLong("loads",loads.get());b.putLong("cacheReads",reads.get());b.putLong("nativeSelections",selections.get());b.putLong("rebuilds",rebuilds.get());
        b.putLong("unavailable",missing.get());b.putLong("failures",failed.get());b.putInt("records",active.size());
        b.putLong("staleResultsWithdrawn",staleResults.get());
        b.putLong("hostExternalNativeAccepted",hostParserApplied.get());
        b.putLong("hostExternalNativeRejected",hostParserRejected.get());
        b.putInt("withdrawnSources",revokedSources.size());b.putString("staticReads",ContentLanguageLyricsStaticHooks.diagnostics());
        ContentLanguageLyricsCache.Store disk=store;if(disk!=null){b.putLong("bytes",disk.bytes());b.putLong("quota",disk.quota());b.putInt("corruptRecords",disk.corruptRecords());}
        ContentLanguageLyricsCache.ClearResult clearing=lastClear;if(clearing!=null)b.putBundle("lastClear",clearReport(clearing));
        return b;
    }
    /** Explicit user cache-clear action, executed on the content worker with current account authorization. */
    static Bundle clearSelected(File root,String namespace,long sourceEpoch,ContentLanguageCache.Guard guard,ContentLanguageCache.Ticket ticket)throws Exception{
        if(namespace==null||!namespace.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Hashed lyric namespace required");
        final String key=selection.key();final long before=epoch.get();
        ContentLanguageLyricsCache.Guard authorized=()->before==epoch.get()&&key.equals(selection.key())
            &&namespace.equals(ticket.account)&&(account.isEmpty()||namespace.equals(account))
            &&sourceEpoch==ContentLanguageRuntime.sourceGeneration()&&guard.current(ticket);
        check(authorized);File directory=new File(root,"lyrics");
        if(store==null)store=new ContentLanguageLyricsCache.Store(directory,ContentLanguageLyricsCache.DEFAULT_LIMIT,false);
        else if(!store.owns(directory))throw new IOException("Different lyric storage root");
        final long clearingEpoch;
        synchronized(ContentLanguageLyricsHooks.class){
            check(authorized);clearingEpoch=epoch.incrementAndGet();lastClear=null;
            active=Collections.emptyMap();conflicts=Collections.emptySet();revokedSources=Collections.emptySet();pointers.clear();
            account=namespace;hostEpoch=sourceEpoch;state="CLEARING";lastFailure="";
        }
        ContentLanguageLyricsCache.Guard sameScope=()->clearingEpoch==epoch.get()&&key.equals(selection.key())
            &&namespace.equals(account)&&namespace.equals(ticket.account)&&sourceEpoch==ContentLanguageRuntime.sourceGeneration();
        ContentLanguageLyricsCache.Guard current=()->sameScope.current()&&guard.current(ticket);
        refreshObserved();
        try{
            ContentLanguageLyricsCache.ClearResult result=store.clearSelected(namespace,key,current);
            if(!current.current())throw new ContentLanguageLyricsCache.CancelledException(result);
            ContentLanguageExternalLyrics.clearSelected(root,namespace);
            synchronized(ContentLanguageLyricsHooks.class){check(current);lastClear=result;state="CLEARED";lastFailure="";}
            return clearReport(result);
        }catch(ContentLanguageLyricsCache.CancelledException cancelled){
            synchronized(ContentLanguageLyricsHooks.class){if(sameScope.current()){lastClear=cancelled.clearing;state="CLEAR_CANCELLED";lastFailure="LYRIC_CLEAR_CANCELLED";}}
            throw cancelled;
        }catch(Exception failure){
            synchronized(ContentLanguageLyricsHooks.class){if(sameScope.current()){
                if(failure instanceof ContentLanguageLyricsCache.ClearException)lastClear=((ContentLanguageLyricsCache.ClearException)failure).result;
                state="CLEAR_PARTIAL";lastFailure="LYRIC_CLEAR_PARTIAL";
            }}
            throw failure;
        }finally{refreshObserved();}
    }
    private static Bundle clearReport(ContentLanguageLyricsCache.ClearResult result){
        Bundle b=new Bundle();b.putLong("removedFiles",result.removedFiles);b.putLong("removedBytes",result.removedBytes);
        b.putLong("remainingFiles",result.remainingFiles);b.putLong("remainingBytes",result.remainingBytes);return b;
    }
    /** Called only after a complete, durable library inventory; never for selected/download-only scans. */
    static void reconcileInventory(Set<String> presentSources,ContentLanguageCache.Guard guard,ContentLanguageCache.Ticket ticket)throws Exception{
        if(!enabled())return;
        if(presentSources==null)throw new IllegalArgumentException("Complete lyric source inventory required");
        final long started=epoch.get();final String namespace=account,key=selection.key();
        final Set<String> present=new HashSet<>(presentSources);
        ContentLanguageLyricsCache.Guard current=()->started==epoch.get()&&!namespace.isEmpty()&&namespace.equals(account)
            &&namespace.equals(ticket.account)&&key.equals(selection.key())&&guard.current(ticket);
        check(current);if(store==null)throw new IOException("Lyric cache not ready");
        synchronized(ContentLanguageLyricsHooks.class){
            check(current);Set<String> revoked=new HashSet<>(revokedSources);
            for(ContentLanguageLyricsCache.Reference ref:active.values())if(ContentLanguageLyricsCache.librarySource(ref.sourceId)&&!present.contains(ref.sourceId))revoked.add(ref.sourceId);
            for(Owner owner:owners)if(ContentLanguageLyricsCache.librarySource(owner.identity.sourceId)&&!present.contains(owner.identity.sourceId))revoked.add(owner.identity.sourceId);
            Map<String,ContentLanguageLyricsCache.Reference> next=new HashMap<>(active);next.values().removeIf(ref->revoked.contains(ref.sourceId));
            active=Collections.unmodifiableMap(next);revokedSources=Collections.unmodifiableSet(revoked);pointers.removeIf(p->revoked.contains(p.sourceId));
            Set<String> nextConflicts=new HashSet<>(conflicts);nextConflicts.removeIf(id->{for(String source:revoked)if(id.startsWith(source+"\n"))return true;return false;});conflicts=Collections.unmodifiableSet(nextConflicts);
        }
        refreshObserved();
        try{
            store.reconcileInventory(namespace,key,present,current);
            Set<String> retained=store.retainedSources(namespace,key,current);check(current);
            synchronized(ContentLanguageLyricsHooks.class){
                check(current);Set<String> withdrawn=new HashSet<>(revokedSources);withdrawn.addAll(retained);
                for(ContentLanguageLyricsCache.Reference ref:active.values())withdrawn.remove(ref.sourceId);
                revokedSources=Collections.unmodifiableSet(withdrawn);
            }
        }
        catch(IOException failure){lastFailure="LYRIC_INVENTORY_WITHDRAW_FAILED";state="READY_WITH_GAPS";throw failure;}
    }
    static ContentLanguageCache.Outcome rebuild(ContentLanguageHostSource source,ContentLanguageCache.Item item,boolean force,
            boolean networkAllowed,ContentLanguageCache.Guard guard,ContentLanguageCache.Ticket ticket)throws Exception{
        if(!enabled()||!"songs".equals(item.resourceType))return null;
        final long started=epoch.get();final ContentLanguageLyricsPolicy.Selection wanted=selection;
        final String expected=account,key=wanted.key();
        ContentLanguageLyricsCache.Guard current=()->started==epoch.get()&&!expected.isEmpty()&&expected.equals(account)
            &&key.equals(selection.key())&&expected.equals(ticket.account)&&guard.current(ticket);
        check(current);if(store==null)throw new ContentLanguageLyricsCache.StorageException("Lyric cache not ready");
        if(nativeApi==null)throw new IOException("Lyric host adapter not ready");
        String identity=item.sourceId+"\n"+item.catalogId;
        if(item.preserveOriginal||!ContentLanguageLyricsNative.supportsCatalog(item.catalogId)){
            revoke(expected,key,item.sourceId,current);
            return item.preserveOriginal?ContentLanguageCache.Outcome.CUSTOM_PRESERVED:ContentLanguageCache.Outcome.UNMATCHED;
        }
        ContentLanguageLyricsCache.Reference cached=active.get(identity);
        if(cached!=null&&!cached.accepts(item)){revoke(expected,key,item.sourceId,current);cached=null;}
        if(!force&&cached!=null){
            ContentLanguageLyricsCache.Record record=store.read(cached,current);
            try(ContentLanguageLyricsNative.Parsed parsed=parseRecord(record,0)){
                ContentLanguageLyricsNative.Choice choice=nativeApi.select(parsed.song,wanted);check(current);
                if(item.downloaded&&!record.downloaded){record=store.commit(record.pinned(),current);activate(record,current);}
                return choice.complete()?ContentLanguageCache.Outcome.VERIFIED:ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE;
            }
        }
        if(!networkAllowed)return ContentLanguageCache.Outcome.WAITING_NETWORK;
        try{
            String storefront=source.currentStorefront();check(current);
            if(!storefront.matches("[a-z]{2}")||(!item.storefront.isEmpty()&&!item.storefront.equals(storefront)))return ContentLanguageCache.Outcome.UNMATCHED;
            Document document=fetch(source,item.catalogId,storefront,wanted,"");check(current);
            String sourceLanguage;
            try(ContentLanguageLyricsNative.Parsed original=parseNative(document.ttml,item.catalogId,0,document.lyricsId)){
                sourceLanguage=Objects.toString(ContentLanguageLyricsNative.call(original.song,"getLanguage"),"");
            }
            if(wanted.automatic||!wanted.script.isEmpty()||(!wanted.pronunciationScript.isEmpty()&&wanted.pronunciation.isEmpty())){
                String sourceTag=wanted.automatic?ContentLanguageLyricsPolicy.sourceLanguage(sourceLanguage):ContentLanguageLyricsPolicy.language(sourceLanguage);
                if(sourceTag.isEmpty()&&!wanted.automatic)return ContentLanguageCache.Outcome.UNMATCHED;
                if(!wanted.automatic||!Arrays.equals(wanted.requestedScriptTags(""),wanted.requestedScriptTags(sourceTag))){
                    document=fetch(source,item.catalogId,storefront,wanted,sourceTag);check(current);
                }
            }
            ContentLanguageLyricsNative.Choice choice;
            try(ContentLanguageLyricsNative.Parsed original=parseNative(document.ttml,item.catalogId,0,document.lyricsId);
                ContentLanguageLyricsNative.Parsed localized=parseNative(document.localizations.isEmpty()?document.ttml:document.localizations,item.catalogId,0,document.lyricsId)){
                if(!document.localizations.isEmpty()&&!nativeApi.timeline(original.song).equals(nativeApi.timeline(localized.song)))
                    throw new IdentityException("Lyric localization timeline mismatch");
                choice=nativeApi.select(localized.song,wanted);
            }
            check(current);
            if(cached!=null&&!choice.complete()){
                ContentLanguageLyricsCache.Record previous=store.read(cached,current);
                if((previous.translationStatus.equals("AVAILABLE")&&!choice.translationAvailable)
                    ||(previous.scriptStatus.equals("AVAILABLE")&&!choice.scriptAvailable)
                    ||(previous.pronunciationStatus.equals("AVAILABLE")&&!choice.pronunciationAvailable)){
                    // A fresh negative result is job evidence, not permission to discard
                    // the already retained, internally consistent offline document group.
                    missing.incrementAndGet();lastFailure="OFFICIAL_MATERIAL_REGRESSED";
                    return ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE;
                }
            }
            ContentLanguageLyricsCache.Record record=new ContentLanguageLyricsCache.Record(expected,key,item,storefront,
                document.ttml,document.localizations,document.lyricsId,choice.translation,choice.script,choice.pronunciation,wanted.forSource(choice.sourceLanguage).pronunciationScript,
                choice.translationStatus,choice.scriptStatus,choice.pronunciationStatus);
            record=store.commit(record,current);check(current);activate(record,current);rebuilds.incrementAndGet();
            if(!choice.complete())missing.incrementAndGet();
            refreshObserved();return choice.complete()?ContentLanguageCache.Outcome.VERIFIED:ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE;
        }catch(ContentLanguageHostSource.AuthorizationRequiredException e){return ContentLanguageCache.Outcome.AUTH_REQUIRED;}
        catch(ContentLanguageHostSource.ContentMissingException e){missing.incrementAndGet();return ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE;}
        catch(IdentityException|ContentLanguageLyricsNative.CatalogIdentityException e){
            failed.incrementAndGet();lastFailure="LYRIC_IDENTITY_MISMATCH";
            ContentLanguageTrace.failure("LYRIC_IDENTITY",e,"resource",ContentLanguageTrace.ref("resource","songs:"+item.catalogId),
                "outcome","UNMATCHED","action","PRESERVE_ORIGINAL_AND_CONTINUE");
            return ContentLanguageCache.Outcome.UNMATCHED;
        }
    }
    private static void activate(ContentLanguageLyricsCache.Record record,ContentLanguageLyricsCache.Guard guard)throws IOException{
        synchronized(ContentLanguageLyricsHooks.class){
            check(guard);lastClear=null;Map<String,ContentLanguageLyricsCache.Reference> next=new HashMap<>(active);
            ContentLanguageLyricsCache.Reference ref=new ContentLanguageLyricsCache.Reference(record),old=next.get(ref.identity());
            if(conflicts.contains(ref.identity()))throw new ContentLanguageLyricsCache.StorageException("Conflicting lyric storefront");
            if(old!=null&&!old.storefront.equals(ref.storefront)){next.remove(ref.identity());active=Collections.unmodifiableMap(next);Set<String> bad=new HashSet<>(conflicts);bad.add(ref.identity());conflicts=Collections.unmodifiableSet(bad);throw new ContentLanguageLyricsCache.StorageException("Conflicting lyric storefront");}
            next.put(ref.identity(),ref);active=Collections.unmodifiableMap(next);
            if(revokedSources.contains(ref.sourceId)){Set<String> remaining=new HashSet<>(revokedSources);remaining.remove(ref.sourceId);revokedSources=Collections.unmodifiableSet(remaining);}
        }
    }
    private static void revoke(String namespace,String key,String source,ContentLanguageLyricsCache.Guard guard)throws IOException{
        synchronized(ContentLanguageLyricsHooks.class){
            check(guard);Map<String,ContentLanguageLyricsCache.Reference> next=new HashMap<>(active);
            next.values().removeIf(ref->ref.sourceId.equals(source));active=Collections.unmodifiableMap(next);
            pointers.removeIf(p->p.sourceId.equals(source));
        }
        refreshObserved();
        store.revoke(namespace,key,source,guard);
    }
    private static Document fetch(ContentLanguageHostSource source,String catalog,String storefront,ContentLanguageLyricsPolicy.Selection wanted,String originalLanguage)throws Exception{
        LinkedHashMap<String,String> params=new LinkedHashMap<>();params.put("extend","ttmlLocalizations");
        ContentLanguageLyricsPolicy.Selection effective=wanted.forSource(originalLanguage);
        String[] languages=effective.requestedLanguages();if(languages.length!=0)params.put("l[lyrics]",String.join(",",languages));
        String[] scripts=wanted.requestedScriptTags(originalLanguage);
        if(scripts.length!=0)params.put("l[script]",String.join(",",scripts));
        StringBuilder path=new StringBuilder("/v1/catalog/").append(storefront).append("/songs/").append(catalog).append("/syllable-lyrics");
        char separator='?';for(Map.Entry<String,String> p:params.entrySet()){
            path.append(separator).append(URLEncoder.encode(p.getKey(),"UTF-8")).append('=').append(URLEncoder.encode(p.getValue(),"UTF-8"));separator='&';
        }
        String json=source.readAuthorizedJson(path.toString(),ContentLanguageLyricsCache.MAX_DOCUMENT_BYTES);
        JSONObject root=new JSONObject(json);JSONArray data=root.optJSONArray("data");
        if(data==null||data.length()!=1)throw new IdentityException("Ambiguous lyric response");
        JSONObject entity=data.getJSONObject(0);
        if(!catalog.equals(entity.optString("id",""))||!"syllable-lyrics".equals(entity.optString("type","")))throw new IdentityException("Lyric response resource mismatch");
        JSONObject attributes=entity.optJSONObject("attributes");if(attributes==null)throw new IdentityException("Missing lyric attributes");
        String ttml=attributes.optString("ttml",""),localized=attributes.optString("ttmlLocalizations","");
        if(ttml.isEmpty())ttml=localized;if(ttml.isEmpty())throw new ContentLanguageHostSource.ContentMissingException();
        JSONObject play=attributes.optJSONObject("playParams");String lyricsId=play==null?"":play.optString("id","");
        return new Document(ttml,localized,lyricsId);
    }
    private static String scriptTag(String language,String script){return new Locale.Builder().setLanguage(Locale.forLanguageTag(language).getLanguage()).setScript(script).build().toLanguageTag();}
    private static final class Document{final String ttml,localizations,lyricsId;Document(String t,String l,String id){ttml=t;localizations=l;lyricsId=id;}}
    private static final class IdentityException extends IOException{IdentityException(String message){super(message);}}
    private static ContentLanguageLyricsNative.Parsed parseRecord(ContentLanguageLyricsCache.Record record,long queue)throws Exception{
        return parseNative(record.localizations.isEmpty()?record.ttml:record.localizations,record.catalogId,queue,record.lyricsId);
    }
    /** In-memory owner evidence only; the content worker verifies native provenance. */
    static synchronized boolean observedCurrent(ContentLanguageCache.Item item,String materialKey) {
        if(item==null || !enabled() || !materialKey.equals(selection.key()) || !ContentLanguageRuntime.isAuditedHost())return false;
        for(Owner owner:owners)if(owner.generation==epoch.get() && isCurrent(owner) && same(owner.identity,item)
                && (owner.namespace.isEmpty() || owner.namespace.equals(account)))return true;
        return false;
    }
    static boolean hasCached(ContentLanguageCache.Item item) {
        if(item==null || !enabled() || account.isEmpty())return false;
        ContentLanguageLyricsCache.Reference ref=active.get(item.sourceId+"\n"+item.catalogId);
        return ref!=null && account.equals(ref.account) && selection.key().equals(ref.selection) && ref.accepts(item);
    }
    /** Re-read the current owners on the main thread; never replay a stored acquisition task. */
    static void retryObserved(){refreshObserved();}

    private static void beforeLoad(XC_MethodHook.MethodHookParam p,Method original){
        if(!enabled()||!ContentLanguageRuntime.isAuditedHost()||nativeApi==null||p.args.length!=1)return;
        // Resolve playback identity before the atomic owner replacement. Keep
        // verified official availability only for this same playback; invalid
        // identities and exceptions still revoke the previous owner completely.
        try{
            Object item=p.args[0];ContentLanguageCache.Item identity=identity(item);if(identity==null){forget(p.thisObject);return;}
            long queue=((Number)ContentLanguageLyricsNative.call(item,"getQueueId")).longValue();
            Owner owner=observe(p.thisObject,item,identity,queue);loads.incrementAndGet();
            long durationSeconds=0;
            try{
                long raw=((Number)ContentLanguageLyricsNative.call(item,"getPlaybackDuration")).longValue();
                durationSeconds=raw>1800?Math.round(raw/1000.0):raw;
                if(durationSeconds<20||durationSeconds>1800)durationSeconds=0;
            }catch(Exception absent){/* Unknown duration cannot authorize an automatic fallback. */}
            // The original host load never waits for network enrichment.
            // Two provider readers search the current song in parallel.
            ContentLanguageExternalLyrics.observe(identity,durationSeconds,()->externalResultReady(identity));
            ContentLanguageLyricsCache.Reference ref=active.get(identity.sourceId+"\n"+identity.catalogId);
            if(ref==null||!ref.accepts(identity)||account.isEmpty()){
                // If Apple has its own original TTML, allow its ordinary
                // loader to run: the native parser hook can attach external
                // translations without sacrificing Apple's word timing.
                // Synthesize a line-based fallback only when the song is
                // explicitly known not to have Apple lyrics.
                boolean hostHasLyrics=true;
                try{hostHasLyrics=Boolean.TRUE.equals(ContentLanguageLyricsNative.call(item,"hasLyrics"));}
                catch(Exception unavailable){/* Old host: preserve its load. */}
                if(!hostHasLyrics){
                    ContentLanguageExternalLyrics.Projection external=ContentLanguageExternalLyrics.project(identity,"",
                        selection.forSource("").translation,"",false,false);
                    if(external.ttml!=null&&!external.ttml.isEmpty()){
                        owner.moduleManaged=true;p.setResult(null);
                        final long token=epoch.get();
                        worker.execute(()->publishExternal(owner,external,token,original));
                        return;
                    }
                }
                ContentLanguageRuntime.observeVisibleLyrics(identity);return;
            }
            final long token=epoch.get();final String namespace=account,key=selection.key();
            owner.moduleManaged=true;
            p.setResult(null);
            worker.execute(()->{
                ContentLanguageLyricsCache.Guard current=()->token==epoch.get()&&namespace.equals(account)&&key.equals(selection.key())&&isCurrent(owner);
                ContentLanguageLyricsNative.Parsed parsed=null;String phase="LYRICS_CACHE_READ";
                try{
                    ContentLanguageLyricsCache.Record record=store.read(ref,current);reads.incrementAndGet();check(current);
                    loadTrace("CACHE_READ",owner,"READ");phase="LYRICS_CACHE_PARSE";
                    parsed=parseRecord(record,queue);phase="LYRICS_CACHE_SELECT";
                    ContentLanguageLyricsNative.Choice choice=nativeApi.select(parsed.song,selection);check(current);
                    String official=record.localizations.isEmpty()?record.ttml:record.localizations;
                    ContentLanguageLyricsNative.Tracks officialTracks;
                    try(ContentLanguageLyricsNative.Parsed evidence=parseNative(official,identity.catalogId,queue,record.lyricsId)){
                        officialTracks=ContentLanguageLyricsNative.inspectOriginalTracks(evidence.song);
                    }
                    check(current);
                    String wanted=selection.forSource(choice.sourceLanguage).translation;
                    ContentLanguageExternalLyrics.Projection applied=new ContentLanguageExternalLyrics.Projection(official,"","");
                    ContentLanguageExternalLyrics.Projection overlay=ContentLanguageExternalLyrics.project(identity,official,wanted,
                        choice.sourceLanguage,officialTracks.available(true),officialTracks.available(false));
                    if(overlay.ttml!=null&&!overlay.ttml.equals(official)){
                        ContentLanguageLyricsNative.Parsed combined=null;
                        try{
                            combined=parseNative(overlay.ttml,identity.catalogId,queue,record.lyricsId);
                            ContentLanguageLyricsNative.Choice selected=selectWithExternal(
                                combined.song,overlay,nativeApi.select(combined.song,selection));
                            check(current);
                            if(!nativeApi.timeline(parsed.song).equals(nativeApi.timeline(combined.song)))
                                throw new IOException("External TTML changed the verified Apple lyric timeline");
                            // Only native acceptance authorizes publishing external
                            // material. A valid XML envelope alone is not sufficient.
                            // One rejected auxiliary axis must not discard the
                            // other independently verified external selection.
                            if((!overlay.translationSource.isEmpty()&&selected.translationAvailable)
                                    ||(!overlay.pronunciationSource.isEmpty()&&selected.pronunciationAvailable)){
                                parsed.close();parsed=combined;combined=null;choice=selected;applied=overlay;
                            }else externalNativeFailure(overlay,"NATIVE_SELECTION_REJECTED");
                        }catch(Exception rejected){
                            externalNativeFailure(overlay,"NATIVE_PARSE_REJECTED");
                            recordFailure("EXTERNAL_LYRIC_NATIVE_REJECTED",rejected);
                        }
                        finally{if(combined!=null)combined.close();}
                    }
                    HostLyricMaterial nativeMaterial=new HostLyricMaterial(owner,parsed.pointer,applied,officialTracks);
                    choice=selectMaterial(parsed.song,nativeMaterial,choice);
                    loadTrace("NATIVE_SELECTION",owner,"SELECTED");
                    final ContentLanguageLyricsNative.Parsed ready=parsed;
                    final ContentLanguageLyricsNative.Choice selectedChoice=choice;
                    parsed=null;
                    new Handler(Looper.getMainLooper()).post(()->publish(owner,ready,selectedChoice,nativeMaterial,current,original));
                }catch(Exception failure){recordFailure(phase,failure);fallback(owner,current,original);}
                finally{if(parsed!=null)parsed.close();}
            });
        }catch(Throwable failure){forget(p.thisObject);fatal(failure);recordFailure("LYRICS_LOAD",failure);}
    }
    private static void publishExternal(Owner owner,ContentLanguageExternalLyrics.Projection external,long token,Method original){
        ContentLanguageLyricsCache.Guard current=()->token==epoch.get()&&account.equals(owner.namespace)&&isCurrent(owner);
        ContentLanguageLyricsNative.Parsed parsed=null;
        try{
            check(current);
            parsed=parseNative(external.ttml,owner.identity.catalogId,owner.queue,"external-lyrics");
            ContentLanguageLyricsNative.Choice choice=selectWithExternal(
                parsed.song,external,nativeApi.select(parsed.song,selection));
            check(current);
            // A syntactically accepted TTML is not enough: at least one
            // requested auxiliary axis must be recognized by Apple's native
            // selection before replacing a host fallback lyric result.
            if(!(choice.translationAvailable&&!external.translationSource.isEmpty())
                    &&!(choice.pronunciationAvailable&&!external.pronunciationSource.isEmpty()))
                throw new IOException("External lyric sidecar not accepted by native parser");
            HostLyricMaterial nativeMaterial=new HostLyricMaterial(owner,parsed.pointer,external,ContentLanguageLyricsNative.Tracks.NONE);
            ContentLanguageLyricsNative.Choice selectedChoice=selectMaterial(parsed.song,nativeMaterial,choice);
            final ContentLanguageLyricsNative.Parsed ready=parsed;parsed=null;
            new Handler(Looper.getMainLooper()).post(()->publish(owner,ready,selectedChoice,nativeMaterial,current,original));
        }catch(Exception invalid){
            if(current.current())externalNativeFailure(external,"NATIVE_PARSE_REJECTED");
            recordFailure("EXTERNAL_LYRIC_PUBLISH",invalid);fallback(owner,current,original);
        }
        finally{if(parsed!=null)parsed.close();}
    }
    /** A new external lyric result must reload warm Apple lyrics, too; ordinary
     * refreshIfNeeded deliberately skips cached official lyric owners. */
    private static final Set<String> externalReloadQueued=ConcurrentHashMap.newKeySet();
    static void externalResultReady(ContentLanguageCache.Item changed){
        if(changed==null)return;
        String marker=changed.sourceId+"\n"+changed.catalogId;
        if(!externalReloadQueued.add(marker))return;
        new Handler(Looper.getMainLooper()).post(()->{
            externalReloadQueued.remove(marker);
            if(!enabled()||loadMethod==null||!ContentLanguageRuntime.isAuditedHost())return;
            java.util.List<Owner> current;
            synchronized(ContentLanguageLyricsHooks.class){current=new ArrayList<>(owners);}
            for(Owner owner:current){
                try{
                    if(owner.generation!=epoch.get()||!account.equals(owner.namespace)||!isCurrent(owner))continue;
                    if(!same(owner.identity,changed))continue;
                    Object vm=owner.vm.get(),item=owner.item.get();
                    if(vm==null||item==null)continue;
                    ContentLanguageCache.Item observed=identity(item);
                    if(observed==null||!same(observed,owner.identity))continue;
                    if(((Number)ContentLanguageLyricsNative.call(item,"getQueueId")).longValue()!=owner.queue)continue;
                    loadMethod.invoke(vm,item);
                }catch(Throwable invalid){fatal(invalid);recordFailure("EXTERNAL_LYRIC_RELOAD",invalid);}
            }
        });
    }
    private static void publish(Owner owner,ContentLanguageLyricsNative.Parsed parsed,ContentLanguageLyricsNative.Choice choice,
                                HostLyricMaterial material,ContentLanguageLyricsCache.Guard guard,Method original){
        boolean transferred=false;String phase="LYRICS_PUBLISH_VALIDATE";
        try(ContentLanguageLyricsNative.Parsed owned=parsed){
            check(guard);Object vm=owner.vm.get(),item=owner.item.get();if(vm==null||item==null)return;
            ContentLanguageCache.Item now=identity(item);if(now==null||!same(owner.identity,now)||((Number)ContentLanguageLyricsNative.call(item,"getQueueId")).longValue()!=owner.queue)return;
            Projection projection=new Projection(parsed.pointer,owner,choice,epoch.get());
            synchronized(ContentLanguageLyricsHooks.class){check(guard);pointers.removeIf(p->p.pointer.get()==null);pointers.add(projection);while(pointers.size()>32)pointers.remove(0);}
            rememberHostMaterial(material);
            Object pointer=parsed.pointer;
            Object pair=Class.forName("kotlin.Pair",false,loader).getDeclaredConstructor(Object.class,Object.class).newInstance(pointer,null);
            Object live=ContentLanguageLyricsNative.call(vm,"getLyricsResult");
            Publication prior=publishing.get(),publication=new Publication(owner,pair);publishing.set(publication);
            try{phase="LYRICS_PUBLISH_RESULT";ContentLanguageLyricsNative.call(live,"setValue",new Class<?>[]{Object.class},pair);}
            finally{
                if(prior==null)publishing.remove();else publishing.set(prior);
                // The result hook confirms delivery immediately before the host setter.
                // An observer may throw after retaining the pointer; it still owns that
                // delivered value. A cancelled/skipped setter never receives ownership.
                if(publication.delivered){parsed.detach();transferred=true;loadTrace("RESULT_DELIVERY",owner,"DELIVERED");}
            }
            check(guard);
            if(ContentLanguageLyricsNative.call(live,"getValue")!=pair)return;
            phase="LYRICS_PUBLISH_TIMELINE";
            invokeTimeline(vm,pointer);
            loadTrace("TIMELINE_BIND",owner,"BOUND");
        }catch(Exception failure){recordFailure(phase,failure);fallback(owner,guard,original);}
        finally{if(!transferred)synchronized(ContentLanguageLyricsHooks.class){
            pointers.removeIf(p->p.pointer.get()==parsed.pointer);
            hostMaterials.removeIf(m->m.pointer.get()==parsed.pointer);
        }}
    }
    private static void invokeTimeline(Object vm,Object pointer)throws Exception {
        Method method=timelineMethod;
        if(method==null || vm==null || pointer==null || !method.getDeclaringClass().isInstance(vm)
                || method.getReturnType()!=void.class || Modifier.isStatic(method.getModifiers())
                || method.getParameterTypes().length!=1 || !method.getParameterTypes()[0].isInstance(pointer))
            throw new IllegalStateException("Lyric timeline member unavailable");
        try{method.invoke(vm,pointer);}
        catch(InvocationTargetException wrapped){
            Throwable cause=wrapped.getCause();fatal(cause);
            if(cause instanceof LinkageError)throw new IllegalStateException("Lyric timeline implementation unavailable",cause);
            if(cause instanceof Error)throw (Error)cause;
            if(cause instanceof Exception)throw (Exception)cause;
            throw wrapped;
        }
    }
    private static void fallback(Owner owner,ContentLanguageLyricsCache.Guard guard,Method original){
        new Handler(Looper.getMainLooper()).post(()->{
            if(!guard.current())return;Object vm=owner.vm.get(),item=owner.item.get();if(vm==null||item==null)return;
            owner.moduleManaged=false;loadTrace("HOST_FALLBACK",owner,"REQUESTED");
            try{XposedBridge.invokeOriginalMethod(original,vm,new Object[]{item});}catch(Throwable e){fatal(e);recordFailure("LYRICS_HOST_FALLBACK",e);}
        });
    }
    private static ContentLanguageCache.Item identity(Object item)throws Exception{
        return ContentLanguageDisplayHooks.withOriginalValues(()->{
            if(item==null||!item.getClass().getName().equals("com.apple.android.music.model.Song")
                ||((Number)ContentLanguageLyricsNative.call(item,"getContentType")).intValue()!=1
                ||Boolean.TRUE.equals(ContentLanguageLyricsNative.call(item,"hasCustomLyrics"))
                ||Boolean.TRUE.equals(ContentLanguageLyricsNative.call(item,"isArtistUploadedContent")))return null;
            String catalog=Objects.toString(ContentLanguageLyricsNative.call(item,"getSubscriptionStoreId"),"");
            long persistent=((Number)ContentLanguageLyricsNative.call(item,"getPersistentId")).longValue();
            if(!ContentLanguageLyricsNative.supportsCatalog(catalog)||!catalog.equals(Objects.toString(ContentLanguageLyricsNative.call(item,"getId"),"")))return null;
            String source=persistent!=0?"library:"+persistent:"catalog:songs:"+catalog;
            if(revokedSources.contains(source))return null;
            if(persistent==0&&!active.containsKey(source+"\n"+catalog)&&active.containsKey("cache:songs:"+catalog+"\n"+catalog))source="cache:songs:"+catalog;
            return new ContentLanguageCache.Item(source,catalog,"",Boolean.TRUE.equals(ContentLanguageLyricsNative.call(item,"isDownloaded")),false,
                Objects.toString(ContentLanguageLyricsNative.call(item,"getTitle"),""),Objects.toString(ContentLanguageLyricsNative.call(item,"getArtistName"),""),
                Objects.toString(ContentLanguageLyricsNative.call(item,"getCollectionName"),""));
        });
    }
    private static boolean same(ContentLanguageCache.Item a,ContentLanguageCache.Item b){return a.sourceId.equals(b.sourceId)&&a.catalogId.equals(b.catalogId)
        &&a.originalTitle.equals(b.originalTitle)&&a.originalArtist.equals(b.originalArtist)&&a.originalAlbum.equals(b.originalAlbum);}
    private static synchronized Owner observe(Object vm,Object item,ContentLanguageCache.Item identity,long queue)throws Exception{
        Object live=ContentLanguageLyricsNative.call(vm,"getLyricsResult");
        Owner next=new Owner(vm,item,live,identity,queue,epoch.get(),account);
        for(Owner old:owners)if(samePlayback(old,next)){
            next.verifiedOfficialAxes=old.verifiedOfficialAxes;break;
        }
        owners.removeIf(o->o.vm.get()==null||o.vm.get()==vm);
        pointers.removeIf(p->p.pointer.get()==null||p.owner.vm.get()==null||p.owner.vm.get()==vm);
        hostMaterials.removeIf(m->m.pointer.get()==null||m.owner.vm.get()==null||m.owner.vm.get()==vm);
        owners.add(next);while(owners.size()>16)owners.remove(0);return next;
    }
    /** Playback identity is separate from a parser attempt or native pointer. */
    private static boolean samePlayback(Owner a,Owner b){
        return a!=null&&b!=null&&a.vm.get()!=null&&a.vm.get()==b.vm.get()
            &&a.generation==b.generation&&a.namespace.equals(b.namespace)
            &&a.queue==b.queue&&same(a.identity,b.identity);
    }
    private static synchronized void forget(Object vm){
        owners.removeIf(o->o.vm.get()==null||o.vm.get()==vm);
        pointers.removeIf(p->p.owner.vm.get()==null||p.owner.vm.get()==vm);
        hostMaterials.removeIf(m->m.owner.vm.get()==null||m.owner.vm.get()==vm||m.pointer.get()==null);
    }
    private static synchronized boolean isCurrent(Owner owner){return owners.contains(owner)&&owner.vm.get()!=null&&owner.item.get()!=null;}
    private static Projection projection(Object pointer){
        if(pointer==null||!enabled()||account.isEmpty()||!ContentLanguageRuntime.isAuditedHost())return null;
        Projection found=null;synchronized(ContentLanguageLyricsHooks.class){
            for(Projection p:pointers)if(p.pointer.get()==pointer&&p.epoch==epoch.get()&&account.equals(p.owner.namespace)&&isCurrent(p.owner)){found=p;break;}
        }
        if(found!=null)try{
            Object item=found.owner.item.get();ContentLanguageCache.Item now=identity(item);
            if(now==null||!same(found.owner.identity,now)||((Number)ContentLanguageLyricsNative.call(item,"getQueueId")).longValue()!=found.owner.queue)return null;
        }catch(Exception failure){return null;}
        return found;
    }
    private static void associateNative(Object fragment,Object pointer){
        try{associateNativeWithVm(field(fragment,"h1"),pointer);}catch(Throwable failure){fatal(failure);recordFailure("LYRICS_FRAGMENT_ASSOCIATE",failure);}
    }
    private static void associateNativeWithVm(Object vm,Object pointer){
        if(pointer==null||!enabled()||account.isEmpty()||!ContentLanguageRuntime.isAuditedHost()||projection(pointer)!=null)return;
        try{
            Owner owner=null;
            synchronized(ContentLanguageLyricsHooks.class){for(Owner candidate:owners)if(candidate.vm.get()==vm){owner=candidate;break;}}
            if(owner==null||!account.equals(owner.namespace))return;Object item=owner.item.get();ContentLanguageCache.Item now=identity(item);if(now==null||!same(owner.identity,now))return;
            Object song=ContentLanguageLyricsNative.call(pointer,"get");
            if(!owner.identity.catalogId.equals(Long.toString(((Number)ContentLanguageLyricsNative.call(song,"getAdamId")).longValue()))
                ||owner.queue!=((Number)ContentLanguageLyricsNative.call(song,"getQueueId")).longValue()
                ||owner.queue!=((Number)ContentLanguageLyricsNative.call(item,"getQueueId")).longValue())return;
            long token=epoch.get();ContentLanguageLyricsNative.Choice choice=nativeApi.select(song,selection);
            HostLyricMaterial material=hostMaterial(vm,pointer);
            if(material!=null)choice=selectMaterial(song,material,choice);
            synchronized(ContentLanguageLyricsHooks.class){
                if(token!=epoch.get()||account.isEmpty()||!isCurrent(owner))return;
                pointers.removeIf(p->p.pointer.get()==null);pointers.add(new Projection(pointer,owner,choice,token));while(pointers.size()>32)pointers.remove(0);
            }
        }catch(Throwable failure){fatal(failure);recordFailure("LYRICS_NATIVE_ASSOCIATE",failure);}
    }
    static NativeSelection trustedNative(Object vm,Object pointer){
        associateNativeWithVm(vm,pointer);Projection p=projection(pointer);
        return p!=null&&p.owner.vm.get()==vm?new NativeSelection(p,selection):null;
    }
    /** Menu reads use an existing association; opening a popup never selects new native material. */
    static NativeSelection trustedMenu(Object vm,Object pointer){
        Projection p=projection(pointer);
        return p!=null&&p.owner.vm.get()==vm?new NativeSelection(p,selection):null;
    }
    /** The source picker must also work for a current host-owned lyric pointer
     * that has no module-managed translation. This does not authorize native
     * language overrides or a third-party lyric publication. */
    static ExternalMenuSong trustedExternalMenu(Object vm,Object pointer){
        if(vm==null||!enabled()||account.isEmpty()||!ContentLanguageRuntime.isAuditedHost())return null;
        Owner candidate=null;
        synchronized(ContentLanguageLyricsHooks.class){
            for(Owner owner:owners)if(owner.vm.get()==vm&&owner.generation==epoch.get()
                    &&account.equals(owner.namespace)&&isCurrent(owner)){candidate=owner;break;}
        }
        if(candidate==null)return null;
        ExternalMenuSong result=new ExternalMenuSong(candidate,vm,pointer);
        return result.current()?result:null;
    }
    static final class ExternalMenuSong {
        final Owner owner;
        final WeakReference<Object> vm,pointer;
        ExternalMenuSong(Owner owner,Object vm,Object pointer){
            this.owner=owner;this.vm=new WeakReference<>(vm);
            this.pointer=new WeakReference<>(pointer);
        }
        ContentLanguageCache.Item item(){return owner.identity;}
        boolean current(){return current(vm.get(),pointer.get());}
        /** Preserve the song/account ticket across its own reparse. A real
         * song or queue change still invalidates the whole picker. */
        boolean current(Object currentVm,Object currentPointer){
            if(!enabled()||account.isEmpty()||!account.equals(owner.namespace)
                    ||owner.generation!=epoch.get()||currentVm==null
                    ||currentVm!=vm.get()||owner.vm.get()!=currentVm)return false;
            Owner latest=null;
            synchronized(ContentLanguageLyricsHooks.class){
                for(Owner candidate:owners)if(candidate.vm.get()==currentVm
                        &&candidate.queue==owner.queue&&candidate.generation==owner.generation
                        &&candidate.namespace.equals(owner.namespace)&&same(candidate.identity,owner.identity)
                        &&currentHostOwner(candidate)){latest=candidate;break;}
            }
            if(latest==null)return false;
            // A load can briefly clear the visible pointer without changing the
            // playback. Keep only the picker alive; actualSource(null) is empty.
            // Any nonnull pointer still needs the exact native song/queue match.
            try{return currentPointer==null||nativeIdentity(latest,currentPointer);}
            catch(Exception stale){return false;}
        }
    }
    static final class NativeSelection{
        private final Projection projection;final ContentLanguageLyricsPolicy.Selection wanted;
        private final boolean duplicateTranslation;
        NativeSelection(Projection p,ContentLanguageLyricsPolicy.Selection selected){
            projection=p;wanted=selected.forSource(p.choice.sourceLanguage);
            duplicateTranslation=sameLanguageTranslation(selected,p.choice);
        }
        Object vm(){return projection.owner.vm.get();}Object pointer(){return projection.pointer.get();}
        ContentLanguageCache.Item item(){return projection.owner.identity;}
        boolean current(){return ContentLanguageLyricsHooks.projection(pointer())==projection&&wanted.configurationKey().equals(selection.configurationKey());}
        boolean menuCurrent()throws Exception{
            Object pointer=pointer();return pointer!=null&&current()&&nativeIdentity(projection.owner,pointer);
        }
        /** Null follows the host; empty disables a requested but unavailable menu axis. */
        String menuTranslation()throws Exception{
            if(!menuCurrent())return null;
            String added=hostTranslationLanguage(projection.owner.vm.get(),pointer());
            if(!added.isEmpty())return added;
            if(duplicateTranslation)return "";
            ContentLanguageLyricsNative.Choice choice=projection.choice;
            if(choice.translationStatus.equals("FOLLOW_HOST"))return null;
            return choice.translationAvailable&&choice.translationStatus.equals("AVAILABLE")?choice.translation:"";
        }
        String menuPronunciation()throws Exception{
            if(!menuCurrent())return null;
            String added=hostPronunciationLanguage(projection.owner.vm.get(),pointer());
            if(!added.isEmpty())return added;
            ContentLanguageLyricsNative.Choice choice=projection.choice;
            if(choice.pronunciationStatus.equals("FOLLOW_HOST"))return null;
            return choice.pronunciationAvailable&&choice.pronunciationStatus.equals("AVAILABLE")?choice.pronunciation:"";
        }
        String translation(){
            String added=hostTranslationLanguage(projection.owner.vm.get(),pointer());
            if(!added.isEmpty())return added;
            if(duplicateTranslation)return "";
            if(projection.choice.translationAvailable)return projection.choice.translation;
            if(!wanted.translation.isEmpty())return wanted.translation;
            try{return current()?Objects.toString(ContentLanguageLyricsNative.call(ContentLanguageLyricsNative.call(pointer(),"get"),"getTranslation"),""):"";}
            catch(Exception failure){recordFailure("LYRICS_NATIVE_TRUST",failure);return "";}
        }
        boolean translationAvailable()throws Exception{
            if(!current())return false;
            if(!hostTranslationLanguage(projection.owner.vm.get(),pointer()).isEmpty())return true;
            if(duplicateTranslation)return false;
            if(!wanted.translation.isEmpty())return projection.choice.translationAvailable;
            Object song=ContentLanguageLyricsNative.call(pointer(),"get");String selected=Objects.toString(ContentLanguageLyricsNative.call(song,"getTranslation"),"");
            return !selected.isEmpty()&&Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"hasTranslation",new Class<?>[]{String.class},selected));
        }
        boolean showTranslation(boolean host)throws Exception{
            return translationAvailable()&&("on".equals(wanted.translationDisplay)||("host".equals(wanted.translationDisplay)&&host));
        }
    }
    static void refreshIfNeeded(Object vm,Object item){
        if(vm==null||item==null||loadMethod==null||!ContentLanguageRuntime.isAuditedHost())return;
        try{
            ContentLanguageCache.Item current=identity(item);if(current==null)return;
            long queue=((Number)ContentLanguageLyricsNative.call(item,"getQueueId")).longValue();
            synchronized(ContentLanguageLyricsHooks.class){
                for(Owner owner:owners)if(owner.vm.get()==vm&&owner.generation==epoch.get()&&owner.queue==queue&&same(owner.identity,current)){
                    if(!hasCached(current))ContentLanguageRuntime.observeVisibleLyrics(current);return;
                }
            }
            loadMethod.invoke(vm,item);
        }catch(Throwable failure){fatal(failure);recordFailure("LYRICS_REFRESH_CHECK",failure);}
    }
    private static final class Owner{
        final WeakReference<Object> vm,item,live;final ContentLanguageCache.Item identity;final long queue,generation;final String namespace;volatile boolean moduleManaged;
        // Positive evidence from original nonempty tracks after exact native
        // identity binding; never a selected-provider flag or copied lyric text.
        // Expired by playback/account/queue changes, not by same-song parsing.
        volatile int verifiedOfficialAxes;
        Owner(Object v,Object i,Object l,ContentLanguageCache.Item id,long q,long generation,String namespace){vm=new WeakReference<>(v);item=new WeakReference<>(i);live=new WeakReference<>(l);identity=id;queue=q;this.generation=generation;this.namespace=namespace;}
    }
    /** Native pointer provenance is attached only after the host TTML parser
     * confirms that the third-party sidecar retained Apple's original timing. */
    private static final class HostLyricMaterial{
        final Owner owner;final WeakReference<Object> pointer;
        final String translation,pronunciation,translationSource,pronunciationSource;
        final ContentLanguageLyricsNative.Tracks official;
        final ContentLanguageExternalLyrics.RequestTicket translationRequest,pronunciationRequest;
        volatile boolean translationAccepted,pronunciationAccepted;
        volatile String translationFailure="",pronunciationFailure="";
        volatile ContentLanguageLyricsNative.PronunciationProof pronunciationProof;
        HostLyricMaterial(Owner owner,Object pointer,ContentLanguageExternalLyrics.Projection overlay,
                          ContentLanguageLyricsNative.Tracks official){
            this.owner=owner;this.pointer=new WeakReference<>(pointer);this.official=official;
            translationSource=overlay.translationSource;pronunciationSource=overlay.pronunciationSource;
            String originalLanguage="";
            try{
                Object song=ContentLanguageLyricsNative.call(pointer,"get");
                if(song!=null)originalLanguage=Objects.toString(
                    ContentLanguageLyricsNative.call(song,"getLanguage"),"");
            }catch(Exception unbound){/* No native language evidence: never guess another script. */}
            ContentLanguageLyricsPolicy.Selection perSource=configuredForSource(originalLanguage);
            translation=!translationSource.isEmpty()?overlay.translationLanguage:
                requestedOfficial(owner,true,official,perSource);
            pronunciation=!pronunciationSource.isEmpty()?overlay.pronunciationLanguage:
                requestedOfficial(owner,false,official,perSource);
            translationRequest=sourceRequest(owner.identity,true,translationSource,translation,overlay.translationRequest);
            pronunciationRequest=sourceRequest(owner.identity,false,pronunciationSource,pronunciation,overlay.pronunciationRequest);
        }
    }
    static ContentLanguageExternalLyrics.RequestTicket sourceRequest(ContentLanguageCache.Item item,boolean translation,
            String external,String language,ContentLanguageExternalLyrics.RequestTicket supplied){
        if(supplied!=null)return supplied;
        return external.isEmpty()&&!language.isEmpty()
            &&ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyrics.selected(item,translation))
            ?ContentLanguageExternalLyrics.applicationTicket(item,translation,ContentLanguageExternalLyrics.APPLE):null;
    }
    static void externalNativeFailure(ContentLanguageExternalLyrics.Projection projection,String reason){
        if(!projection.translationSource.isEmpty())
            ContentLanguageExternalLyrics.nativeResult(projection.translationRequest,false,reason);
        if(!projection.pronunciationSource.isEmpty())
            ContentLanguageExternalLyrics.nativeResult(projection.pronunciationRequest,false,reason);
    }
    static void externalNativeBound(ContentLanguageCache.Item item,boolean translation,
            ContentLanguageExternalLyrics.RequestTicket request,String actual,String failure){
        // A native show/hide click may create its request after this material
        // was parsed. Only an exact verified current source can supply that
        // missing ticket; never replace an existing parse attempt's ticket.
        if(request==null&&!actual.isEmpty())
            request=ContentLanguageExternalLyrics.applicationTicket(item,translation,actual);
        if(request==null)return;
        ContentLanguageExternalLyrics.nativeResult(request,request.sourceKey.equals(actual),
            failure.isEmpty()?"NATIVE_SELECTION_REJECTED":failure);
    }
    private static void reportMaterialBound(HostLyricMaterial material,Object vm,Object pointer){
        if(material==null||!currentHostOwner(material.owner))return;
        try{
            String identity=ContentLanguageLyricsNative.identityState(pointer,material.owner.identity.catalogId,material.owner.queue);
            if(!"MATCH".equals(identity)){
                if("IDENTITY_CHANGED".equals(identity)){
                    ContentLanguageExternalLyrics.nativeResult(material.translationRequest,false,identity);
                    ContentLanguageExternalLyrics.nativeResult(material.pronunciationRequest,false,identity);
                }
                return;
            }
            synchronized(ContentLanguageLyricsHooks.class){
                if(!currentHostOwner(material.owner))return;
                material.owner.verifiedOfficialAxes|=(material.official.available(true)?1:0)
                    |(material.official.available(false)?2:0);
            }
            externalNativeBound(material.owner.identity,true,material.translationRequest,
                actualSource(vm,pointer,true),material.translationFailure);
            externalNativeBound(material.owner.identity,false,material.pronunciationRequest,
                actualSource(vm,pointer,false),material.pronunciationFailure);
        }catch(Exception invalid){/* Pending/released JNI state is not evidence that playback changed. */}
    }
    private static String requestedOfficial(Owner owner,boolean translation,ContentLanguageLyricsNative.Tracks official,
            ContentLanguageLyricsPolicy.Selection perSource){
        String policy=ContentLanguageExternalLyrics.selected(owner.identity,translation);
        // Apple always outranks external scores when it has a compatible
        // original track. Same-language original and opposite-script tracks
        // must not be auto-selected as translations.
        return official.requestedForPolicy(translation,policy,perSource);
    }
    private static final class HostParserAttempt{
        final Owner owner;final String original,timeline;
        final ContentLanguageLyricsNative.Tracks official;
        final ContentLanguageExternalLyrics.Projection overlay;
        HostParserAttempt(Owner owner,String original,ContentLanguageExternalLyrics.Projection overlay,
                          ContentLanguageLyricsNative.Tracks official,String timeline){
            this.owner=owner;this.original=original;this.overlay=overlay;this.official=official;this.timeline=timeline;
        }
        boolean augmented(){return !original.equals(overlay.ttml);}
    }
    /** Prevent the native parser hook from intercepting this module's own
     * validation/rebuild parse and thereby recursively adding sidecars. */
    private static ContentLanguageLyricsNative.Parsed parseNative(String ttml,String catalog,long queue,String lyricsId)throws Exception{
        boolean previous=moduleParserCall.get();moduleParserCall.set(true);
        try{return nativeApi.parse(ttml,catalog,queue,lyricsId);}
        finally{moduleParserCall.set(previous);}
    }
    private static ContentLanguageLyricsNative.Choice selectWithExternal(
            Object song,ContentLanguageExternalLyrics.Projection material,ContentLanguageLyricsNative.Choice original)throws Exception{
        String translation=original.translation,pronunciation=original.pronunciation;
        String translationStatus=original.translationStatus,pronunciationStatus=original.pronunciationStatus;
        boolean translated=original.translationAvailable,pronounced=original.pronunciationAvailable;
        if(!material.translationSource.isEmpty()){
            translated=ContentLanguageLyricsNative.selectTrack(song,true,material.translationLanguage);
            translation=translated?material.translationLanguage:"";
            translationStatus=translated?"AVAILABLE":"SELECTION_REJECTED";
        }
        if(!material.pronunciationSource.isEmpty()){
            pronounced=ContentLanguageLyricsNative.selectTrack(song,false,material.pronunciationLanguage);
            pronunciation=pronounced?material.pronunciationLanguage:"";
            pronunciationStatus=pronounced?"AVAILABLE":"SELECTION_REJECTED";
        }
        return new ContentLanguageLyricsNative.Choice(original.sourceLanguage,translation,original.script,pronunciation,
            translationStatus,original.scriptStatus,pronunciationStatus,translated,original.scriptAvailable,pronounced);
    }
    private static void selectMaterialTranslation(Object song,HostLyricMaterial material){
        ContentLanguageLyricsNative.TrackSelection result=ContentLanguageLyricsNative.selectTrackResult(
            song,true,material.translation);
        material.translationAccepted=result.accepted;material.translationFailure=result.failure;
    }
    private static void selectMaterialPronunciation(Object song,HostLyricMaterial material){
        ContentLanguageLyricsNative.TrackSelection result=ContentLanguageLyricsNative.selectPronunciationResult(
            song,material.pronunciation,material.pronunciationProof);
        material.pronunciationAccepted=result.accepted;material.pronunciationFailure=result.failure;
        if(result.proof!=null&&material.pronunciationProof==null)material.pronunciationProof=result.proof;
    }
    private static ContentLanguageLyricsNative.Choice selectMaterial(
            Object song,HostLyricMaterial material,ContentLanguageLyricsNative.Choice original){
        if(!material.translation.isEmpty())selectMaterialTranslation(song,material);
        if(!material.pronunciation.isEmpty())selectMaterialPronunciation(song,material);
        if(original==null)return null;
        boolean translated=material.translation.isEmpty()?original.translationAvailable:material.translationAccepted;
        boolean pronounced=material.pronunciation.isEmpty()?original.pronunciationAvailable:material.pronunciationAccepted;
        return new ContentLanguageLyricsNative.Choice(original.sourceLanguage,
            material.translation.isEmpty()?original.translation:translated?material.translation:"",
            original.script,material.pronunciation.isEmpty()?original.pronunciation:pronounced?material.pronunciation:"",
            material.translation.isEmpty()?original.translationStatus:translated?"AVAILABLE":"SELECTION_REJECTED",
            original.scriptStatus,
            material.pronunciation.isEmpty()?original.pronunciationStatus:pronounced?"AVAILABLE":"SELECTION_REJECTED",
            translated,original.scriptAvailable,pronounced);
    }
    private static boolean currentHostOwner(Owner owner){
        if(owner==null||!enabled()||account.isEmpty()||!ContentLanguageRuntime.isAuditedHost()
                ||owner.generation!=epoch.get()||!account.equals(owner.namespace)||!isCurrent(owner))return false;
        try{
            Object item=owner.item.get();ContentLanguageCache.Item identity=identity(item);
            return identity!=null&&same(owner.identity,identity)
                &&owner.queue==((Number)ContentLanguageLyricsNative.call(item,"getQueueId")).longValue();
        }catch(Exception invalid){return false;}
    }
    private static void beforeHostParser(XC_MethodHook.MethodHookParam p,Method nativeMethod){
        if(moduleParserCall.get()||hostParserCall.get()!=null||p.args.length!=1
                ||!(p.args[0] instanceof String)||!enabled()||account.isEmpty())return;
        String original=(String)p.args[0];
        if(original.length()<120||original.length()>ContentLanguageExternalLyricsDocument.MAX_TEXT
                ||!original.contains("<tt")||!original.contains("</tt>"))return;
        List<Owner> snapshot;
        synchronized(ContentLanguageLyricsHooks.class){snapshot=new ArrayList<>(owners);}
        snapshot.removeIf(owner->!currentHostOwner(owner)||owner.moduleManaged);
        if(snapshot.isEmpty())return;
        Object baseline=null;
        try{
            baseline=XposedBridge.invokeOriginalMethod(nativeMethod,p.thisObject,new Object[]{original});
            ContentLanguageLyricsNative.registerPointer(baseline);
            Object originalSong=baseline==null?null:ContentLanguageLyricsNative.call(baseline,"get");
            if(originalSong==null)return;
            String timeline=nativeApi.timeline(originalSong);
            String source=Objects.toString(ContentLanguageLyricsNative.call(originalSong,"getLanguage"),"");
            ContentLanguageLyricsNative.Tracks official=ContentLanguageLyricsNative.inspectOriginalTracks(originalSong);
            HostParserAttempt found=null;
            for(Owner owner:snapshot){
                if(!currentHostOwner(owner))continue;
                ContentLanguageLyricsPolicy.Selection perSource=configuredForSource(source);
                String tChoice=ContentLanguageExternalLyrics.selected(owner.identity,true);
                String pChoice=ContentLanguageExternalLyrics.selected(owner.identity,false);
                ContentLanguageExternalLyrics.Projection overlay=ContentLanguageExternalLyrics.project(
                    owner.identity,original,perSource.translation,source,
                    !official.requestedForPolicy(true,tChoice,perSource).isEmpty(),
                    !official.requestedForPolicy(false,pChoice,perSource).isEmpty());
                if(overlay.ttml==null)continue;
                if(found!=null&&(!same(found.owner.identity,owner.identity)||found.owner.queue!=owner.queue))return;
                found=new HostParserAttempt(owner,original,overlay,official,timeline);
            }
            if(found==null)return;
            hostParserCall.set(found);
            if(found.augmented())p.args[0]=found.overlay.ttml;
        }catch(Throwable unavailable){
            fatal(unavailable);recordFailure("LYRIC_ORIGINAL_TRACK_EVIDENCE",unavailable);
        }finally{ContentLanguageLyricsNative.release(baseline);}
    }
    private static void rememberHostMaterial(HostLyricMaterial material){
        synchronized(ContentLanguageLyricsHooks.class){
            if(!currentHostOwner(material.owner))return;
            hostMaterials.removeIf(m->m.pointer.get()==null||m.pointer.get()==material.pointer.get());
            hostMaterials.add(material);while(hostMaterials.size()>24)hostMaterials.remove(0);
        }
    }
    private static void afterHostParser(XC_MethodHook.MethodHookParam p,Method nativeMethod){
        if(!p.hasThrowable())ContentLanguageLyricsNative.registerPointer(p.getResult());
        HostParserAttempt attempted=hostParserCall.get();hostParserCall.remove();
        if(attempted==null)return;
        String outcome="ORIGINAL_TRACKS_VERIFIED";
        Object result=p.getResult();
        HostLyricMaterial parsedMaterial=null;
        try{
            if(p.hasThrowable()||result==null||!currentHostOwner(attempted.owner))
                throw new IOException("Stale or failed native parse");
            Object song=ContentLanguageLyricsNative.call(result,"get");
            if(song==null||!attempted.timeline.equals(nativeApi.timeline(song)))
                throw new IOException("Native original lyric structure changed");
            HostLyricMaterial material=new HostLyricMaterial(attempted.owner,result,attempted.overlay,attempted.official);
            parsedMaterial=material;
            // Only the actual external axis has text-alignment evidence at
            // parse time. Official targets wait for the native identity bind,
            // including when the other axis was externally augmented.
            if(!material.translationSource.isEmpty())selectMaterialTranslation(song,material);
            if(!material.pronunciationSource.isEmpty())selectMaterialPronunciation(song,material);
            boolean translated=!material.translationSource.isEmpty()&&material.translationAccepted;
            boolean pronounced=!material.pronunciationSource.isEmpty()&&material.pronunciationAccepted;
            if(attempted.augmented()&&!translated&&!pronounced)
                throw new IOException("Native parser did not select external sidecars");
            rememberHostMaterial(material);
            if(attempted.augmented()){
                hostParserApplied.incrementAndGet();
                outcome=translated?"APPLIED_TRANSLATION":"APPLIED_PRONUNCIATION";
            }
        }catch(Throwable failure){
            fatal(failure);
            if(currentHostOwner(attempted.owner)){
                if(parsedMaterial!=null){
                    if(!attempted.overlay.translationSource.isEmpty())
                        ContentLanguageExternalLyrics.nativeResult(parsedMaterial.translationRequest,false,
                            parsedMaterial.translationFailure.isEmpty()?"NATIVE_PARSE_REJECTED":parsedMaterial.translationFailure);
                    if(!attempted.overlay.pronunciationSource.isEmpty())
                        ContentLanguageExternalLyrics.nativeResult(parsedMaterial.pronunciationRequest,false,
                            parsedMaterial.pronunciationFailure.isEmpty()?"NATIVE_PARSE_REJECTED":parsedMaterial.pronunciationFailure);
                }else externalNativeFailure(attempted.overlay,"NATIVE_PARSE_REJECTED");
            }
            if(!attempted.augmented())return;
            hostParserRejected.incrementAndGet();
            outcome=failure instanceof IOException?"NO_NATIVE_LOCALIZATION":"PARSER_FAILURE";
            try{
                Object restored=XposedBridge.invokeOriginalMethod(nativeMethod,p.thisObject,new Object[]{attempted.original});
                if(restored!=null){
                    ContentLanguageLyricsNative.registerPointer(restored);
                    p.setResult(restored);
                    if(result!=null&&result!=restored)ContentLanguageLyricsNative.release(result);
                    if(currentHostOwner(attempted.owner)){
                        HostLyricMaterial plain=new HostLyricMaterial(attempted.owner,restored,
                            new ContentLanguageExternalLyrics.Projection(attempted.original,"",""),attempted.official);
                        // The untouched result is selected only after its native
                        // song and queue identity is checked by the fragment binder.
                        rememberHostMaterial(plain);
                    }
                }
            }catch(Throwable fallbackFailure){fatal(fallbackFailure);}
        }finally{
            if(attempted.augmented()&&hostParserApplied.get()+hostParserRejected.get()<=40)try{
                HostRuntime.log("CONTENT_EXTERNAL_LYRIC_NATIVE","state="+outcome);
            }catch(RuntimeException diagnosticFailure){/* Diagnostics cannot reject a native lyric. */}
        }
    }
    /** A material receipt is only reusable for the exact current native pointer
     * after Apple has assigned and published its song/queue identity. */
    private static HostLyricMaterial hostMaterial(Object vm,Object pointer){
        if(vm==null||pointer==null)return null;
        List<HostLyricMaterial> snapshot;
        synchronized(ContentLanguageLyricsHooks.class){snapshot=new ArrayList<>(hostMaterials);}
        for(HostLyricMaterial m:snapshot){
            if(m.owner.vm.get()!=vm||m.pointer.get()!=pointer||!currentHostOwner(m.owner))continue;
            try{if(nativeIdentity(m.owner,pointer))return m;}catch(Exception stale){/* Fail closed. */}
        }
        return null;
    }
    static String actualSource(Object vm,Object pointer,boolean translation){
        HostLyricMaterial material=hostMaterial(vm,pointer);
        if(material==null)return "";
        try{
            return ContentLanguageLyricsNative.actualSourceForPointer(pointer,translation,
                translation?material.translationSource:material.pronunciationSource,
                translation?material.translation:material.pronunciation,
                translation?material.translationAccepted:material.pronunciationAccepted,material.official,material.pronunciationProof);
        }catch(Exception unavailable){return "";}
    }
    static boolean appleOption(Object vm,Object pointer,boolean translation){
        // A verified original Apple candidate belongs to this playback, not the
        // temporary pointer replaced by an external choice. actualSource() still
        // requires exact current pointer, native selection and content evidence.
        if(vm==null)return false;
        List<Owner> snapshot;
        synchronized(ContentLanguageLyricsHooks.class){snapshot=new ArrayList<>(owners);}
        int axis=translation?1:2;
        for(Owner owner:snapshot)if(owner.vm.get()==vm&&currentHostOwner(owner)
                &&(owner.verifiedOfficialAxes&axis)!=0)return true;
        return false;
    }
    private static String hostTrackLanguage(Object vm,Object pointer,boolean translation){
        HostLyricMaterial material=hostMaterial(vm,pointer);
        if(material==null)return "";
        String language=translation?material.translation:material.pronunciation;
        boolean accepted=translation?material.translationAccepted:material.pronunciationAccepted;
        if(language.isEmpty()||!accepted)return "";
        try{
            Object song=ContentLanguageLyricsNative.call(pointer,"get");
            return Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,translation?"hasTranslation":"hasPronunciation",
                new Class<?>[]{String.class},language))?language:"";
        }catch(Exception unavailable){return "";}
    }
    static String hostTranslationLanguage(Object vm,Object pointer){return hostTrackLanguage(vm,pointer,true);}
    static String hostPronunciationLanguage(Object vm,Object pointer){return hostTrackLanguage(vm,pointer,false);}
    static boolean projectExternalLanguage(XC_MethodHook.MethodHookParam p){
        if(p.hasThrowable())return false;
        try{
            Object vm=p.thisObject;
            Object live=ContentLanguageLyricsNative.call(vm,"getLyricsResult");
            Object pair=live==null?null:ContentLanguageLyricsNative.call(live,"getValue");
            Object ptr=pair==null?null:ContentLanguageLyricsNative.call(pair,"getFirst");
            String language=hostTranslationLanguage(vm,ptr);
            if(language.isEmpty()){
                // Module-managed translation changes may only project during
                // the exact R2 native binder call; they must not leak into
                // the VM's unspecialized system language getter.
                Projection managed=nativeBindScope.get();
                if(managed!=null&&managed.owner.vm.get()==vm
                        &&managed.pointer.get()==ptr&&managed.choice.translationAvailable
                        &&!managed.choice.translation.isEmpty()){
                    Object song=ContentLanguageLyricsNative.call(ptr,"get");
                    if(Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"hasTranslation",
                            new Class<?>[]{String.class},managed.choice.translation)))
                        language=managed.choice.translation;
                }
            }
            if(language.isEmpty())return false;
            p.setResult(language);
            return true;
        }catch(Exception ignored){return false;}
    }
    private static final class Publication{final Owner owner;final Object pair;boolean delivered;Publication(Owner owner,Object pair){this.owner=owner;this.pair=pair;}}
    private static final class Projection{
        final WeakReference<Object> pointer;final Owner owner;final String sourceId;final long epoch;volatile ContentLanguageLyricsNative.Choice choice;
        Projection(Object p,Owner owner,ContentLanguageLyricsNative.Choice c,long e){pointer=new WeakReference<>(p);this.owner=owner;choice=c;epoch=e;sourceId=owner.identity.sourceId;}
    }
    private static void guardResult(XC_MethodHook.MethodHookParam p){
        Publication publication=publishing.get();
        if(publication!=null&&publication.owner.live.get()==p.thisObject&&p.args.length==1&&p.args[0]==publication.pair){
            Owner current=publication.owner;
            try{
                boolean allowed=enabled()&&!account.isEmpty()&&ContentLanguageRuntime.isAuditedHost()
                    &&current.moduleManaged&&current.generation==epoch.get()&&account.equals(current.namespace)&&isCurrent(current);
                if(allowed&&p.args.length==1&&p.args[0]!=null){Object pointer=ContentLanguageLyricsNative.call(p.args[0],"getFirst");allowed=pointer!=null&&nativeIdentity(current,pointer);}
                else allowed=false;
                if(allowed)publication.delivered=true;else{staleResults.incrementAndGet();p.setResult(null);}
            }catch(Throwable failure){fatal(failure);staleResults.incrementAndGet();p.setResult(null);recordFailure("LYRICS_RESULT_GUARD",failure);}
            return;
        }
        if(!enabled()||account.isEmpty()||!ContentLanguageRuntime.isAuditedHost())return;
        Owner owner=null;synchronized(ContentLanguageLyricsHooks.class){for(Owner candidate:owners)if(candidate.live.get()==p.thisObject){owner=candidate;break;}}
        if(owner==null||p.args.length!=1)return;
        try{
            if(owner.namespace.isEmpty()&&!owner.moduleManaged)return;
            boolean allowed=owner.generation==epoch.get()&&account.equals(owner.namespace)&&isCurrent(owner);
            if(owner.moduleManaged)allowed=false;
            else if(p.args[0]!=null){Object pointer=ContentLanguageLyricsNative.call(p.args[0],"getFirst");if(pointer!=null)allowed&=nativeIdentity(owner,pointer);}
            if(!allowed){staleResults.incrementAndGet();p.setResult(null);}
        }catch(Throwable failure){fatal(failure);staleResults.incrementAndGet();p.setResult(null);recordFailure("LYRICS_RESULT_GUARD",failure);}
    }
    private static void guardMap(XC_MethodHook.MethodHookParam p){
        if(!enabled()||account.isEmpty()||!ContentLanguageRuntime.isAuditedHost())return;
        Owner owner=null;synchronized(ContentLanguageLyricsHooks.class){for(Owner candidate:owners)if(candidate.vm.get()==p.thisObject){owner=candidate;break;}}
        if(owner==null||p.args.length!=1)return;
        try{
            if(owner.namespace.isEmpty()&&!owner.moduleManaged)return;
            boolean allowed=owner.generation==epoch.get()&&account.equals(owner.namespace)&&isCurrent(owner);
            Object pointer=p.args[0];
            if(pointer!=null)allowed&=nativeIdentity(owner,pointer);
            if(owner.moduleManaged){
                Object live=owner.live.get(),pair=live==null?null:ContentLanguageLyricsNative.call(live,"getValue");
                Object selected=pair==null?null:ContentLanguageLyricsNative.call(pair,"getFirst");allowed&=pointer!=null&&pointer==selected;
            }
            if(!allowed){staleResults.incrementAndGet();p.setResult(null);}
        }catch(Throwable failure){fatal(failure);staleResults.incrementAndGet();p.setResult(null);recordFailure("LYRICS_TIMELINE_GUARD",failure);}
    }
    private static boolean nativeIdentity(Owner owner,Object pointer)throws Exception{
        Object item=owner.item.get();ContentLanguageCache.Item current=identity(item);if(current==null||!same(owner.identity,current))return false;
        return ContentLanguageLyricsNative.matchesIdentity(pointer,owner.identity.catalogId,owner.queue)
            &&owner.queue==((Number)ContentLanguageLyricsNative.call(item,"getQueueId")).longValue();
    }
    private static void reportBindFailure(Object fragment,Object pointer){
        try{
            Object vm=field(fragment,"h1");
            HostLyricMaterial material=hostMaterial(vm,pointer);
            if(material==null||!currentHostOwner(material.owner))return;
            ContentLanguageExternalLyrics.nativeResult(material.translationRequest,false,"NATIVE_BIND_REJECTED");
            ContentLanguageExternalLyrics.nativeResult(material.pronunciationRequest,false,"NATIVE_BIND_REJECTED");
        }catch(Exception ignored){/* The host failure retains its original result. */}
    }
    private static void afterSelection(Object fragment,Object pointer){
        Projection p=projection(pointer);
        if(p==null){
            try{
                Object vm=field(fragment,"h1");
                ExternalMenuSong option=trustedExternalMenu(vm,pointer);
                if(option!=null&&option.current()){
                    Object binding=field(fragment,"g0");
                    Object button=binding==null?null:field(binding,"j0");
                    if(button instanceof View)((View)button).setVisibility(View.VISIBLE);
                }
            }catch(Throwable failure){fatal(failure);recordFailure("EXTERNAL_LYRIC_MENU_BUTTON",failure);}
            return;
        }
        try{
            Object vm=field(fragment,"h1");if(vm!=p.owner.vm.get())return;
            long token=epoch.get();ContentLanguageLyricsPolicy.Selection wanted=selection;
            String existingLanguage=p.choice!=null&&p.choice.translationAvailable?p.choice.translation:"";
            Object song=ContentLanguageLyricsNative.call(pointer,"get");
            ContentLanguageLyricsNative.Choice choice=nativeApi.select(song,wanted);
            HostLyricMaterial material=hostMaterial(vm,pointer);
            if(material!=null)choice=selectMaterial(song,material,choice);
            if(token!=epoch.get()||token!=p.epoch||!isCurrent(p.owner))return;
            if(!existingLanguage.isEmpty()&&!choice.translationAvailable){
                if(Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"hasTranslation",
                        new Class<?>[]{String.class},existingLanguage))
                    &&Boolean.TRUE.equals(ContentLanguageLyricsNative.call(song,"setTranslation",
                        new Class<?>[]{String.class},existingLanguage)))
                    choice=new ContentLanguageLyricsNative.Choice(choice.sourceLanguage,existingLanguage,choice.script,
                        choice.pronunciation,"AVAILABLE",choice.scriptStatus,choice.pronunciationStatus,
                        true,choice.scriptAvailable,choice.pronunciationAvailable);
            }
            p.choice=choice;selections.incrementAndGet();
            boolean duplicateTranslation=sameLanguageTranslation(wanted,p.choice);
            String externalLanguage=hostTranslationLanguage(vm,pointer);
            boolean externalAvailable=!externalLanguage.isEmpty()
                &&ContentLanguageLyricsNative.selectedTrack(song,true,externalLanguage);
            boolean trans=externalAvailable||!duplicateTranslation
                &&availability(vm,p.choice.translationStatus,p.choice.translationAvailable,true);
            boolean pron=availability(vm,p.choice.pronunciationStatus,p.choice.pronunciationAvailable,false);
            if(externalAvailable||duplicateTranslation||!p.choice.translationStatus.equals("FOLLOW_HOST"))
                value(ContentLanguageLyricsNative.call(vm,"getTranslationAvailableLiveResult"),trans);
            if(!p.choice.pronunciationStatus.equals("FOLLOW_HOST"))value(ContentLanguageLyricsNative.call(vm,"getPronunciationAvailableLiveResult"),pron);
            Object adapter=field(fragment,"i0");boolean showT=trans&&selected(vm,true),showP=pron&&selected(vm,false);
            if(adapter!=null){setField(adapter,"d",showT);setField(adapter,"e",showP);Object observable=field(adapter,"a");if(observable!=null)ContentLanguageLyricsNative.call(observable,"b");}
            Object binding=field(fragment,"g0");if(binding!=null){Object button=field(binding,"j0");if(button instanceof View){
                // The native popup retains both show/hide items and also exposes
                // source selection even when Apple's own variants are absent.
                ((View)button).setVisibility(View.VISIBLE);((View)button).setSelected(showT||showP);
            }}
            Object controls=field(fragment,"a");if(controls!=null){setField(controls,"a0",trans);setField(controls,"b0",pron);}
            ContentLanguageLyricsStaticHooks.refreshUntimed(fragment,pointer);
            reportMaterialBound(material,vm,pointer);
        }catch(Throwable failure){
            fatal(failure);reportBindFailure(fragment,pointer);recordFailure("LYRICS_DISPLAY_SELECTION",failure);
        }
    }
    private static void projectVisible(XC_MethodHook.MethodHookParam p,boolean translation){
        if(p.hasThrowable()||p.args.length!=1)return;Projection projection=projection(p.args[0]);if(projection==null)return;
        try{
            Object vm=field(p.thisObject,"h1");if(vm!=projection.owner.vm.get())return;
            ContentLanguageLyricsNative.Choice c=projection.choice;
            if(translation&&sameLanguageTranslation(selection,c)){p.setResult(false);return;}
            String status=translation?c.translationStatus:c.pronunciationStatus;
            boolean available=translation?c.translationAvailable:c.pronunciationAvailable;
            if(status.equals("FOLLOW_HOST")){
                String mode=translation?selection.translationDisplay:selection.pronunciationDisplay;
                if(mode.equals("host"))return;available=availability(vm,status,false,translation);
            }
            p.setResult(available&&selected(vm,translation));
        }catch(Throwable failure){fatal(failure);recordFailure("LYRICS_DISPLAY_VISIBILITY",failure);}
    }
    private static boolean availability(Object vm,String status,boolean value,boolean translation)throws Exception{
        return status.equals("FOLLOW_HOST")?Boolean.TRUE.equals(ContentLanguageLyricsNative.call(ContentLanguageLyricsNative.call(vm,
            translation?"getTranslationAvailableLiveResult":"getPronunciationAvailableLiveResult"),"getValue")):value;
    }
    private static boolean sameLanguageTranslation(ContentLanguageLyricsPolicy.Selection wanted,ContentLanguageLyricsNative.Choice choice){
        return wanted.automatic&&!wanted.translation.isEmpty()&&wanted.forSource(choice.sourceLanguage).translation.isEmpty();
    }
    private static boolean selected(Object vm,boolean translation)throws Exception{
        String mode=translation?selection.translationDisplay:selection.pronunciationDisplay;
        if(mode.equals("on"))return true;if(mode.equals("off"))return false;
        return Boolean.TRUE.equals(ContentLanguageLyricsNative.call(ContentLanguageLyricsNative.call(vm,
            translation?"getTranslationSelectedLiveResult":"getPronunciationSelectedLiveResult"),"getValue"));
    }
    private static void value(Object live,boolean value)throws Exception{ContentLanguageLyricsNative.call(live,"setValue",new Class<?>[]{Object.class},value);}
    private static Object field(Object owner,String name)throws Exception{if(owner==null)return null;Field f=findField(owner.getClass(),name);return f.get(owner);}
    private static void setField(Object owner,String name,Object value)throws Exception{Field f=findField(owner.getClass(),name);f.set(owner,value);}
    private static Field findField(Class<?> owner,String name)throws Exception{
        for(Class<?> c=owner;c!=null;c=c.getSuperclass())try{Field f=c.getDeclaredField(name);f.setAccessible(true);return f;}catch(NoSuchFieldException absent){}
        throw new NoSuchFieldException(name);
    }
    private static void refreshObserved(){
        if(!refreshing.compareAndSet(false,true))return;
        worker.schedule(()->new Handler(Looper.getMainLooper()).post(()->{
            refreshing.set(false);List<Owner> snapshot;synchronized(ContentLanguageLyricsHooks.class){snapshot=new ArrayList<>(owners);}
            for(Owner owner:snapshot){Object vm=owner.vm.get(),item=owner.item.get();if(vm==null||item==null||loadMethod==null)continue;
                try{loadMethod.invoke(vm,item);}catch(Throwable e){fatal(e);recordFailure("LYRICS_REFRESH_LOAD",e);}}
        }),500,TimeUnit.MILLISECONDS);
    }
    private static void check(ContentLanguageLyricsCache.Guard guard)throws ContentLanguageLyricsCache.CancelledException{if(!guard.current())throw new ContentLanguageLyricsCache.CancelledException();}
    private static void loadTrace(String stage,Owner owner,String outcome){
        ContentLanguageTrace.event("CONTENT_LYRIC_LOAD","stage",stage,"resource",ContentLanguageTrace.ref("songs",owner.identity.catalogId),
            "source","module_cache","state",outcome,"visual_verified","false");
    }
    private static void recordFailure(String stage,Throwable failure){
        lastFailure=failure.getClass().getSimpleName();failed.incrementAndGet();
        // Bounded priority diagnostics retain class/callsite only, never exception messages or lyric text.
        ContentLanguageTrace.failure(stage,failure);
    }
    private static void fatal(Throwable failure){if(failure instanceof VirtualMachineError||failure instanceof ThreadDeath)throw (Error)failure;}
}
