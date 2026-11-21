package cn.cxits.amenhancer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import org.json.*;

/**
 * Independent, account-scoped lyric source selection and bounded disk cache.
 * Never writes Apple preferences or feeds a third-party response through the
 * Apple HTTP endpoint. Only the current observed song may consume a result.
 */
final class ContentLanguageExternalLyrics {
    static final String AUTO="auto",OFF="off",TRANSLATION="translation",PRONUNCIATION="pronunciation";
    private static final long SEARCH_TTL=24L*3600_000,NEGATIVE_TTL=30L*60_000;
    private static final long MAX_DISK_BYTES=12L*1024*1024;
    private static final int MAX_RECORDS=64,MAX_ENTRIES=16;
    private static final AtomicInteger diagnostics=new AtomicInteger(),requestDiagnostics=new AtomicInteger(),alignmentDiagnostics=new AtomicInteger();
    private static final String LEGACY_CACHE_REVISION="lyric-overlap-search-v2";
    static final String APPLE="apple";
    private static final AtomicLong requestIds=new AtomicLong();
    private static final long FETCH_TIMEOUT=TimeUnit.SECONDS.toNanos(45),APPLY_TIMEOUT=TimeUnit.SECONDS.toNanos(30);
    // A monotonic clock also lets the fixture verify deadlines without sleeping.
    static volatile LongSupplier requestClock=System::nanoTime;
    static final class RequestState {
        final long requestId;
        final String requestedKey,phase,reasonCode;
        private final long deadline;
        private final String policyKey;
        RequestState(long id,String key,String phase,String reason,long deadline){
            this(id,key,phase,reason,deadline,key);
        }
        RequestState(long id,String key,String phase,String reason,long deadline,String policy){
            requestId=id;requestedKey=key;this.phase=phase;reasonCode=reason;this.deadline=deadline;policyKey=policy;
        }
    }
    private static final RequestState IDLE=new RequestState(0,"","IDLE","",0);
    /** A request and one projection attempt, never evidence that a track applied. */
    static final class RequestTicket {
        final String sourceKey;
        private final Entry entry;
        private final boolean translation;
        private final long requestId,attempt;
        private RequestTicket(Entry entry,boolean translation,RequestState state,long attempt){
            this.entry=entry;this.translation=translation;sourceKey=state.requestedKey;
            requestId=state.requestId;this.attempt=attempt;
        }
    }
    static RequestState requestState(ContentLanguageCache.Item item,boolean translation){
        Entry e=find(item,false);if(e==null)return IDLE;
        synchronized(e){return current(e)?requestStateLocked(e,translation):IDLE;}
    }
    private static RequestState requestStateLocked(Entry e,boolean translation){
        RequestState state=translation?e.requestT:e.requestP;
        if((state.phase.equals("FETCHING")||state.phase.equals("APPLYING"))
                &&requestClock.getAsLong()-state.deadline>=0){
            state=new RequestState(state.requestId,state.requestedKey,"FAILED",
                state.phase.equals("FETCHING")?"FETCH_TIMEOUT":"APPLY_TIMEOUT",0,state.policyKey);
            setRequest(e,translation,state);
        }
        return state;
    }
    private static void setRequest(Entry e,boolean translation,RequestState state){
        RequestState before=translation?e.requestT:e.requestP;
        if(translation)e.requestT=state;else e.requestP=state;
        if((!before.phase.equals(state.phase)||!before.reasonCode.equals(state.reasonCode))
                &&requestDiagnostics.incrementAndGet()<=200)
            HostRuntime.log("CONTENT_LYRIC_REQUEST","field="+(translation?"translation":"pronunciation")
                +" state="+state.phase+" reason="+state.reasonCode);
        List<java.util.function.Consumer<RequestState>> observers=
            new ArrayList<>(translation?e.observersT:e.observersP);
        if(observers.isEmpty())return;
        submit(events,()->{
            for(java.util.function.Consumer<RequestState> observer:observers){
                synchronized(e){
                    if(!current(e)||(translation?e.requestT:e.requestP)!=state)return;
                    if(!(translation?e.observersT:e.observersP).contains(observer))continue;
                }
                try{observer.accept(state);}catch(RuntimeException ignored){}
            }
        });
    }
    static Runnable observeRequest(ContentLanguageCache.Item item,boolean translation,
                                   java.util.function.Consumer<RequestState> observer){
        Entry e=find(item,false);if(e==null||observer==null)return ()->{};
        RequestState initial;
        synchronized(e){
            if(!current(e))return ()->{};
            List<java.util.function.Consumer<RequestState>> list=translation?e.observersT:e.observersP;
            if(list.size()>=8)list.remove(0);
            list.add(observer);initial=requestStateLocked(e,translation);
        }
        try{observer.accept(initial);}catch(RuntimeException ignored){}
        return ()->{synchronized(e){(translation?e.observersT:e.observersP).remove(observer);}};
    }
    /** A genuine native toggle requests feedback without changing AUTO or the
     * saved provider. AUTO resolves to a real source only after projection. */
    static RequestState requestCurrent(ContentLanguageCache.Item item,boolean translation){
        Entry e=find(item,true);if(e==null)return IDLE;
        RequestState state;
        ContentLanguageExternalLyricsProvider.Candidate candidate;
        synchronized(e){
            if(!current(e))return IDLE;
            String policy=e.selected(translation);
            state=requestStateLocked(e,translation);
            if(state.policyKey.equals(policy)&&(state.phase.equals("FETCHING")||state.phase.equals("APPLYING")))
                return state;
            candidate=e.candidates.get(policy);
            state=AUTO.equals(policy)
                ?new RequestState(requestIds.incrementAndGet(),AUTO,"FETCHING","",requestClock.getAsLong()+FETCH_TIMEOUT)
                :newRequest(policy,!APPLE.equals(policy)&&(candidate==null||!candidate.fetched));
            if(candidate!=null&&candidate.fetched&&!candidate.available(translation))
                state=new RequestState(state.requestId,policy,"FAILED",candidate.unavailableReason(translation),0);
            setRequest(e,translation,state);
        }
        queueFetch(e,candidate,true);
        observe(item,null);
        // A new user request needs a fresh identity-bound material receipt even
        // when the search cache is warm. Joining an active request returned
        // above; subsequent status transitions never issue another reload.
        if(state.requestId!=0)notifyUpdate(e);
        return state;
    }
    private static RequestState newRequest(String key,boolean fetching){
        if(AUTO.equals(key)||OFF.equals(key))return IDLE;
        return new RequestState(requestIds.incrementAndGet(),key,fetching?"FETCHING":"APPLYING","",
            requestClock.getAsLong()+(fetching?FETCH_TIMEOUT:APPLY_TIMEOUT));
    }
    static RequestTicket applicationTicket(ContentLanguageCache.Item item,boolean translation,String sourceKey){
        Entry e=find(item,false);if(e==null)return null;
        synchronized(e){
            if(!current(e))return null;
            RequestState state=requestStateLocked(e,translation);
            if(sourceKey==null||sourceKey.isEmpty()||AUTO.equals(sourceKey)||OFF.equals(sourceKey)
                    ||!state.policyKey.equals(e.selected(translation))
                    ||!AUTO.equals(state.policyKey)&&!state.requestedKey.equals(sourceKey)
                    ||!(state.phase.equals("FETCHING")||state.phase.equals("APPLYING")||state.phase.equals("APPLIED")))return null;
            if(state.phase.equals("FETCHING")&&!APPLE.equals(sourceKey)){
                ContentLanguageExternalLyricsProvider.Candidate candidate=e.candidates.get(sourceKey);
                if(candidate==null||!candidate.available(translation))return null;
            }
            if(!state.phase.equals("APPLYING")||!state.requestedKey.equals(sourceKey)){
                state=new RequestState(state.requestId,sourceKey,"APPLYING","",requestClock.getAsLong()+APPLY_TIMEOUT,state.policyKey);
                setRequest(e,translation,state);
            }
            long attempt=translation?++e.attemptT:++e.attemptP;
            return new RequestTicket(e,translation,state,attempt);
        }
    }
    /** Only the identity-bound native owner may report success. No reload is
     * emitted here: source status must not recursively request another parse. */
    static void nativeResult(RequestTicket ticket,boolean accepted,String reasonCode){
        if(ticket==null)return;
        Entry e=ticket.entry;
        synchronized(e){
            if(!current(e))return;
            RequestState state=requestStateLocked(e,ticket.translation);
            if(state.requestId!=ticket.requestId||!state.requestedKey.equals(ticket.sourceKey)
                    ||!e.selected(ticket.translation).equals(state.policyKey)
                    ||(ticket.translation?e.attemptT:e.attemptP)!=ticket.attempt
                    ||!state.phase.equals("APPLYING"))return;
            String reason=accepted?"":reasonCode!=null&&reasonCode.matches("[A-Z_]{1,48}")
                ?reasonCode:"NATIVE_SELECTION_REJECTED";
            setRequest(e,ticket.translation,new RequestState(state.requestId,state.requestedKey,
                accepted?"APPLIED":"FAILED",reason,0,state.policyKey));
        }
    }
    // Search, speculative downloads and explicit clicks cannot queue behind
    // one another. All queues remain bounded; a fetch already in flight is shared.
    private static final ThreadPoolExecutor readers=workers("search",2,24);
    private static final ThreadPoolExecutor prefetchNetEase=workers("prefetch-netease",1,12);
    private static final ThreadPoolExecutor prefetchQq=workers("prefetch-qq",1,12);
    private static final ThreadPoolExecutor requested=workers("requested",2,12);
    private static final ThreadPoolExecutor storage=workers("cache",1,32);
    private static final ThreadPoolExecutor events=workers("status",1,64);
    private static ThreadPoolExecutor workers(String name,int count,int capacity){
        return new ThreadPoolExecutor(count,count,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(capacity),
            r->{Thread t=new Thread(r,"AMEnhancer-lyrics-"+name);t.setDaemon(true);return t;},
            new ThreadPoolExecutor.AbortPolicy());
    }
    private static final Map<String,Entry> memory=new LinkedHashMap<>();
    private static volatile String account="";
    private static volatile File directory;
    private ContentLanguageExternalLyrics(){}
    static final class Option {
        final String key;final int score;final boolean translation,pronunciation,ready;
        final String provider,title,artist,album;
        final long durationSeconds;
        Option(String key,int score,boolean translation,boolean pronunciation,boolean ready,
               String provider,String title,String artist,String album,long durationSeconds){
            this.key=key;this.score=score;this.translation=translation;this.pronunciation=pronunciation;this.ready=ready;
            this.provider=provider;this.title=title;this.artist=artist;this.album=album;this.durationSeconds=durationSeconds;
        }
    }
    /** One real provider per card. AUTO/OFF remain internal policy values. */
    static final class DisplayOption {
        final String key,provider,title,artist,album;
        final long durationSeconds;
        final int score;
        final boolean ready,available,applied,apple;
        DisplayOption(String key,String provider,String title,String artist,String album,long duration,
                      int score,boolean ready,boolean available,boolean applied,boolean apple){
            this.key=key;this.provider=provider;this.title=title;this.artist=artist;
            this.album=album;durationSeconds=duration;this.score=score;
            this.ready=ready;this.available=available;this.applied=applied;this.apple=apple;
        }
    }
    /** Search uses the preferred catalog labels for the verified playback song. */
    static ContentLanguageCache.Item searchLabels(ContentLanguageCache.Item item){
        ContentLanguageCache.Item resolved=searchLabels(item,null);
        return resolved==null?item:resolved;
    }
    private static ContentLanguageCache.Item searchLabels(ContentLanguageCache.Item item,Runnable ready){
        if(item==null)return null;
        try{
            String[] display=ContentLanguage700Metadata.installed()
                ?ContentLanguage700Metadata.lyricSearchLabels(item.catalogId,
                    new String[]{item.originalTitle,item.originalArtist,item.originalAlbum},ready)
                :ContentLanguageRuntime.lookupDisplayFields(item.resourceType,item.catalogId,
                    item.sourceId,item.originalTitle,item.originalArtist,item.originalAlbum);
            if(display==null&&ready!=null)return null;
            if(display==null||display.length!=3||display[0]==null||display[0].trim().isEmpty())return item;
            return new ContentLanguageCache.Item(item.sourceId,item.catalogId,"",item.downloaded,item.preserveOriginal,
                display[0],display[1],display[2],item.resourceType);
        }catch(RuntimeException unavailable){return item;}
    }
    static List<DisplayOption> displayOptions(ContentLanguageCache.Item item,boolean translation,
                                               String appliedKey,boolean appleVerified){
        List<DisplayOption> result=new ArrayList<>();
        if(item==null)return result;
        if(appleVerified){
            ContentLanguageCache.Item display=searchLabels(item);
            result.add(new DisplayOption(APPLE,"apple",display.originalTitle,display.originalArtist,
                display.originalAlbum,0,120,true,true,APPLE.equals(appliedKey),true));
        }
        for(Option candidate:options(item,translation)){
            boolean available=translation?candidate.translation:candidate.pronunciation;
            result.add(new DisplayOption(candidate.key,candidate.provider,candidate.title,candidate.artist,
                candidate.album,candidate.durationSeconds,candidate.score,candidate.ready,
                available,candidate.key.equals(appliedKey),false));
        }
        return result;
    }
    static final class Projection {
        final String ttml,translationSource,pronunciationSource,translationLanguage,pronunciationLanguage;
        final RequestTicket translationRequest,pronunciationRequest;
        Projection(String ttml,String translationSource,String pronunciationSource){
            this(ttml,translationSource,pronunciationSource,"","");
        }
        Projection(String ttml,String translationSource,String pronunciationSource,
                   String translationLanguage,String pronunciationLanguage){
            this(ttml,translationSource,pronunciationSource,translationLanguage,pronunciationLanguage,null,null);
        }
        Projection(String ttml,String translationSource,String pronunciationSource,
                   String translationLanguage,String pronunciationLanguage,RequestTicket translationRequest,
                   RequestTicket pronunciationRequest){
            this.ttml=ttml;this.translationSource=translationSource;this.pronunciationSource=pronunciationSource;
            this.translationLanguage=translationLanguage;this.pronunciationLanguage=pronunciationLanguage;
            this.translationRequest=translationRequest;this.pronunciationRequest=pronunciationRequest;
        }
    }
    private static final class Entry {
        volatile ContentLanguageCache.Item item;
        final String hash,legacyHash,namespace;
        final File root;
        final Runnable namesReady=()->searchIfNeeded(this,false);
        final Map<String,ContentLanguageExternalLyricsProvider.Candidate> candidates=new LinkedHashMap<>();
        long searchedAt,retryAt,revision,durationSeconds,selectionRevision,attemptT,attemptP;
        RequestState requestT=IDLE,requestP=IDLE;
        final List<java.util.function.Consumer<RequestState>> observersT=new ArrayList<>(),observersP=new ArrayList<>();
        String nativeOriginal="",queryLabelKey="";
        int outstanding;
        volatile Runnable onUpdate=()->{};
        String choiceT=AUTO,choiceP=AUTO;
        boolean loaded,loading,searching,waitingForNames,saveQueued;
        final Map<String,FetchWork> fetches=new HashMap<>();
        Entry(ContentLanguageCache.Item item,String namespace,File root,String hash){
            this.item=item;this.namespace=namespace;this.root=root;
            this.hash=hash;
            legacyHash=ContentLanguageCache.digest(LEGACY_CACHE_REVISION+"\n"+namespace+"\n"+item.sourceId+"\n"
                +item.catalogId+"\n"+item.originalTitle+"\n"+item.originalArtist+"\n"+item.originalAlbum);
        }
        String selected(boolean translation){return translation?choiceT:choiceP;}
    }
    static synchronized void ready(File storageRoot,String namespace){
        if(storageRoot==null||namespace==null||!namespace.matches("[0-9a-f]{64}"))return;
        File dir=new File(new File(storageRoot,"external-lyrics"),namespace);
        if(!namespace.equals(account)||directory==null||!directory.equals(dir)){account=namespace;directory=dir;memory.clear();}
    }
    static synchronized void invalidateAccount(){account="";directory=null;memory.clear();}
    /** The existing explicit lyric-cache clear also withdraws supplementary
     * selections. Only files in this account's hashed external namespace go. */
    static synchronized void clearSelected(File root,String namespace){
        if(root==null||namespace==null||!namespace.matches("[0-9a-f]{64}"))return;
        File target=new File(new File(root,"external-lyrics"),namespace);
        if(target.equals(directory))memory.clear();
        File[] records=target.listFiles((dir,name)->name.matches("[0-9a-f]{64}\\.json"));
        if(records!=null)for(File file:records)file.delete();
    }
    private static synchronized Entry find(ContentLanguageCache.Item item,boolean create){
        if(item==null||item.preserveOriginal||!"songs".equals(item.resourceType)
                ||!ContentLanguageLyricsNative.supportsCatalog(item.catalogId)||account.isEmpty()||directory==null)return null;
        String hash=ContentLanguageCache.digest("lyric-source-catalog-v3\n"+account+"\n"+item.catalogId);
        Entry entry=memory.get(hash);
        if(entry==null&&create){
            entry=new Entry(item,account,directory,hash);memory.put(hash,entry);
            while(memory.size()>MAX_ENTRIES){Iterator<String> iter=memory.keySet().iterator();iter.next();iter.remove();}
        }
        return entry;
    }
    private static synchronized boolean current(Entry e){
        return e!=null&&account.equals(e.namespace)&&directory!=null
            &&directory.equals(e.root)&&memory.get(e.hash)==e;
    }
    static void observe(ContentLanguageCache.Item item,Runnable onUpdate){observe(item,0,onUpdate);}
    static void observe(ContentLanguageCache.Item item,long seconds,Runnable onUpdate){
        Entry e=find(item,true);if(e==null)return;
        if(onUpdate!=null)e.onUpdate=onUpdate;
        synchronized(e){
            if(seconds>=20&&seconds<=1800){e.durationSeconds=seconds;e.item=item;}
            if(!e.loaded){
                if(e.loading)return;
                e.loading=true;
                if(!submit(storage,()->{load(e);boolean existing;synchronized(e){
                    e.loaded=true;e.loading=false;existing=!e.candidates.isEmpty();
                }if(existing)notifyUpdate(e);fetchSelected(e);searchIfNeeded(e,false);}))
                    synchronized(e){e.loading=false;}
                return;
            }
        }
        searchIfNeeded(e,false);
    }
    static void refresh(ContentLanguageCache.Item item){
        Entry e=find(item,false);if(e!=null)searchIfNeeded(e,true);
    }
    static boolean searching(ContentLanguageCache.Item item){
        Entry e=find(item,false);
        if(e==null)return false;
        synchronized(e){return e.loading||e.waitingForNames||e.searching;}
    }
    private static void trace(String provider,String result,int candidates){
        if(diagnostics.incrementAndGet()<=48)HostRuntime.log("CONTENT_EXTERNAL_LYRICS_SEARCH",
            "provider="+provider+" result="+result+" candidates="+candidates);
    }
    private static void searchIfNeeded(Entry e,boolean force){
        if(Boolean.getBoolean("amenhancer.externalLyrics.disableNetwork"))return;
        ContentLanguageCache.Item original,queryTarget;
        String labels;
        synchronized(e){
            if(!current(e)||!e.loaded)return;
            if(force){e.searchedAt=0;e.retryAt=0;}
            original=e.item;
            queryTarget=searchLabels(original,e.namesReady);
            e.waitingForNames=queryTarget==null;
            if(e.waitingForNames||queryTarget.originalTitle.isEmpty())return;
            labels=ContentLanguageCache.digest(queryTarget.originalTitle+"\n"+queryTarget.originalArtist+"\n"+queryTarget.originalAlbum);
            if(!labels.equals(e.queryLabelKey)){
                e.queryLabelKey=labels;e.searchedAt=0;e.retryAt=0;
                for(ContentLanguageExternalLyricsProvider.Candidate old:e.candidates.values())
                    old.score=ContentLanguageExternalLyricsProvider.score(queryTarget,old.title,old.artist,old.album,
                        old.durationSeconds,e.durationSeconds);
                e.revision++;
            }
            long now=System.currentTimeMillis();
            if(e.searching||now<e.retryAt||now-e.searchedAt<(e.candidates.isEmpty()?NEGATIVE_TTL:SEARCH_TTL))return;
            e.searching=true;e.outstanding=2;e.searchedAt=now;
        }
        if(diagnostics.incrementAndGet()<=48)
            HostRuntime.log("CONTENT_EXTERNAL_LYRICS_QUERY","title_localized="
                +!original.originalTitle.equals(queryTarget.originalTitle)+" artist_localized="
                +!original.originalArtist.equals(queryTarget.originalArtist));
        for(String provider:new String[]{ContentLanguageExternalLyricsProvider.NETEASE,ContentLanguageExternalLyricsProvider.QQ}){
            if(!submit(readers,()->{
                try{
                    if(!current(e))return;
                    Set<String> speculated=new HashSet<>();
                    List<ContentLanguageExternalLyricsProvider.Candidate> found=
                        ContentLanguageExternalLyricsProvider.search(provider,queryTarget,e.durationSeconds,page->{
                            if(!current(e))return;
                            List<ContentLanguageExternalLyricsProvider.Candidate> warm=new ArrayList<>();
                            synchronized(e){
                                if(e.waitingForNames||!labels.equals(e.queryLabelKey))return;
                                for(ContentLanguageExternalLyricsProvider.Candidate candidate:page){
                                    // A refresh must retain fetched material and an active
                                    // download for the same account/song/provider ID.
                                    ContentLanguageExternalLyricsProvider.Candidate prior=e.candidates.get(candidate.key());
                                    if(prior==null)e.candidates.put(candidate.key(),candidate);
                                    else{
                                        prior.score=candidate.score;
                                        if(prior.songId==0&&candidate.songId>0)prior.songId=candidate.songId;
                                    }
                                }
                                for(ContentLanguageExternalLyricsProvider.Candidate candidate:page){
                                    if(speculated.size()>=4)break;
                                    if(speculated.add(candidate.key()))warm.add(e.candidates.get(candidate.key()));
                                }
                                e.revision++;
                            }
                            fetchSelected(e);
                            for(ContentLanguageExternalLyricsProvider.Candidate candidate:warm)queueFetch(e,candidate,false);
                            // A list of undownloaded candidates changes the picker,
                            // not the rendered track. Only usable material below
                            // needs another native parse.
                        });
                    trace(provider,"COMPLETE",found.size());
                }catch(Exception failure){
                    trace(provider,"FAILED_"+failure.getClass().getSimpleName(),0);
                    synchronized(e){
                        if(!e.waitingForNames&&labels.equals(e.queryLabelKey))
                            e.retryAt=Math.max(e.retryAt,System.currentTimeMillis()+NEGATIVE_TTL);
                    }
                }finally{
                    synchronized(e){
                        e.revision++;
                        if(--e.outstanding<=0){e.outstanding=0;e.searching=false;}
                    }
                    save(e);
                    boolean changed;synchronized(e){changed=!e.searching&&(!labels.equals(e.queryLabelKey)||e.waitingForNames);}
                    if(changed)searchIfNeeded(e,false);
                }
            }))synchronized(e){
                e.retryAt=System.currentTimeMillis()+NEGATIVE_TTL;
                if(--e.outstanding<=0){e.outstanding=0;e.searching=false;}
            }
        }
    }
    private static boolean submit(ThreadPoolExecutor executor,Runnable work){
        try{executor.execute(work);return true;}
        catch(RejectedExecutionException overflow){return false;}
    }
    private static final class FetchWork implements Runnable {
        final Entry entry;final ContentLanguageExternalLyricsProvider.Candidate candidate;
        boolean started;
        FetchWork(Entry entry,ContentLanguageExternalLyricsProvider.Candidate candidate){
            this.entry=entry;this.candidate=candidate;
        }
        @Override public void run(){
            synchronized(entry){
                if(started)return;started=true;
                if(!current(entry)){entry.fetches.remove(candidate.key(),this);return;}
            }
            String failure="";
            try{ContentLanguageExternalLyricsProvider.fetch(candidate);}
            catch(Exception unavailable){failure=ContentLanguageExternalLyricsProvider.failureCode(unavailable);}
            if(!failure.isEmpty())trace(candidate.provider,failure,0);
            synchronized(entry){
                entry.fetches.remove(candidate.key(),this);
                if(!current(entry))return;
                if(failure.isEmpty()){
                    ContentLanguageExternalLyricsProvider.Candidate old=entry.candidates.get(candidate.key());
                    if(old!=null&&old!=candidate&&old.fetched&&old.original.equals(candidate.original)){
                        // Retrying a failed optional axis cannot erase the other
                        // successfully cached axis for the exact same original.
                        if(!candidate.available(true)&&old.available(true)){
                            candidate.translation=old.translation;candidate.translationFailure="";
                        }
                        if(!candidate.available(false)&&old.available(false)){
                            candidate.pronunciation=old.pronunciation;candidate.pronunciationFailure="";
                        }
                    }
                    entry.candidates.put(candidate.key(),candidate);
                }
                entry.revision++;
                downloaded(entry,true,candidate,failure);
                downloaded(entry,false,candidate,failure);
            }
            save(entry);
            boolean relevant;
            synchronized(entry){
                relevant=(AUTO.equals(entry.choiceT)&&candidate.available(true))
                    ||(AUTO.equals(entry.choiceP)&&candidate.available(false))
                    ||candidate.key().equals(entry.choiceT)||candidate.key().equals(entry.choiceP);
            }
            if(failure.isEmpty()&&relevant)notifyUpdate(entry);
        }
    }
    private static void downloaded(Entry e,boolean translation,
            ContentLanguageExternalLyricsProvider.Candidate candidate,String failure){
        RequestState state=requestStateLocked(e,translation);
        if(!state.phase.equals("FETCHING")||!state.requestedKey.equals(candidate.key()))return;
        String reason=!failure.isEmpty()?failure:candidate.available(translation)?"":candidate.unavailableReason(translation);
        setRequest(e,translation,new RequestState(state.requestId,state.requestedKey,
            reason.isEmpty()?"APPLYING":"FAILED",reason,
            reason.isEmpty()?requestClock.getAsLong()+APPLY_TIMEOUT:0,state.policyKey));
    }
    private static ThreadPoolExecutor prefetchFor(ContentLanguageExternalLyricsProvider.Candidate candidate){
        return ContentLanguageExternalLyricsProvider.NETEASE.equals(candidate.provider)?prefetchNetEase:prefetchQq;
    }
    private static void queueFetch(Entry e,ContentLanguageExternalLyricsProvider.Candidate candidate,boolean explicit){
        if(candidate==null)return;
        synchronized(e){
            if(!current(e))return;
            FetchWork work=e.fetches.get(candidate.key());
            if(work!=null){
                // Promote a queued speculative fetch, but share an active HTTP
                // exchange instead of downloading identical lyrics twice.
                if(!explicit||work.started||!prefetchFor(candidate).remove(work))return;
            }else{
                if(candidate.fetched){downloaded(e,true,candidate,"");downloaded(e,false,candidate,"");return;}
                work=new FetchWork(e,candidate);e.fetches.put(candidate.key(),work);
            }
            if(!submit(explicit?requested:prefetchFor(candidate),work)){
                e.fetches.remove(candidate.key(),work);
                if(explicit){downloaded(e,true,candidate,"FETCH_QUEUE_FULL");downloaded(e,false,candidate,"FETCH_QUEUE_FULL");}
            }
        }
    }
    private static void fetchSelected(Entry e){
        ContentLanguageExternalLyricsProvider.Candidate t,p;
        synchronized(e){t=e.candidates.get(e.choiceT);p=e.candidates.get(e.choiceP);}
        queueFetch(e,t,true);if(p!=t)queueFetch(e,p,true);
    }
    static List<Option> options(ContentLanguageCache.Item item,boolean translation){
        Entry e=find(item,true);if(e==null)return Collections.emptyList();
        List<Option> out=new ArrayList<>();
        synchronized(e){
            for(ContentLanguageExternalLyricsProvider.Candidate c:e.candidates.values()){
                out.add(new Option(c.key(),c.score,c.available(true),c.available(false),c.fetched,
                    c.provider,c.title,c.artist,c.album,c.durationSeconds));
            }
        }
        out.sort((a,b)->Integer.compare(b.score,a.score));return out;
    }
    static String selected(ContentLanguageCache.Item item,boolean translation){
        Entry e=find(item,false);if(e==null)return AUTO;
        synchronized(e){return e.selected(translation);}
    }
    /** For the picker, distinguish the chosen policy from native-accepted
     * material. No source may be called Apple-official without provenance. */
    static String actualSourceLabel(boolean translation,String nativeSourceKey){
        String track=translation?"翻译":"注音";
        if(nativeSourceKey!=null){
            if(nativeSourceKey.startsWith("qq:"))
                return "当前实际"+track+"：QQ 音乐（已接入原生歌词）";
            if(nativeSourceKey.startsWith("netease:"))
                return "当前实际"+track+"：网易云音乐（已接入原生歌词）";
            if("native".equals(nativeSourceKey))
                return "当前实际"+track+"：原生轨道（提供者未确定）";
        }
        return "当前实际"+track+"：尚未确认已接入的来源";
    }
    static void select(ContentLanguageCache.Item item,boolean translation,String choice){
        Entry e=find(item,true);if(e==null)return;
        ContentLanguageExternalLyricsProvider.Candidate candidate;
        synchronized(e){
            if(!current(e)||!AUTO.equals(choice)&&!OFF.equals(choice)&&!APPLE.equals(choice)
                    &&!e.candidates.containsKey(choice))return;
            candidate=e.candidates.get(choice);
            if(candidate!=null&&candidate.fetched&&!candidate.available(translation)){
                // A retry must not short-circuit on the cached fetched flag.
                // Stage a fresh response while the previous native material and
                // valid cache axes remain available until this exchange succeeds.
                ContentLanguageExternalLyricsProvider.Candidate retry=new ContentLanguageExternalLyricsProvider.Candidate(
                    candidate.provider,candidate.id,candidate.title,candidate.artist,candidate.album,
                    candidate.durationSeconds,candidate.score);
                retry.songId=candidate.songId;candidate=retry;
            }
            if(translation)e.choiceT=choice;else e.choiceP=choice;
            e.revision++;e.selectionRevision++;
            RequestState state=newRequest(choice,candidate!=null&&!candidate.fetched);
            if(candidate!=null&&candidate.fetched&&!candidate.available(translation))
                state=new RequestState(state.requestId,choice,"FAILED",candidate.unavailableReason(translation),0);
            setRequest(e,translation,state);
        }
        // The click returns after recording intent. Neither disk I/O nor an
        // unrelated provider search may delay the row's first loading frame.
        save(e);
        queueFetch(e,candidate,true);
        // While fetching, keep the old bound source; downloading does not yet
        // require replacing the Apple lyric pointer or hiding official choices.
        if(candidate==null||candidate.fetched)notifyUpdate(e);
    }
    private static ContentLanguageExternalLyricsProvider.Candidate pick(
            Entry e,boolean translation,String apple,boolean nativeAvailable){
        return pick(e,translation,apple,nativeAvailable,Collections.emptySet());
    }
    private static ContentLanguageExternalLyricsProvider.Candidate pick(
            Entry e,boolean translation,String apple,boolean nativeAvailable,Set<String> skipped){
        String selected=e.selected(translation);
        if(OFF.equals(selected)||APPLE.equals(selected))return null;
        if(!AUTO.equals(selected)&&!APPLE.equals(selected)){
            ContentLanguageExternalLyricsProvider.Candidate c=e.candidates.get(selected);
            // Explicit per-song user choices are not hidden for title/artist
            // or version spelling differences. Apply-time alignment still
            // guards the actual Apple lyric document.
            if(!requestStateLocked(e,translation).phase.equals("FAILED")
                    &&c!=null&&!skipped.contains(c.key())&&c.available(translation))
                return c;
            // Intent is independent from actual application. Preserve the
            // previous native track while this explicit source loads or fails;
            // never silently substitute a different candidate for a user click.
            return null;
        }
        ContentLanguageExternalLyricsProvider.Candidate best=null;
        int bestWeight=Integer.MIN_VALUE;
        for(ContentLanguageExternalLyricsProvider.Candidate candidate:e.candidates.values()){
            if(skipped.contains(candidate.key())||!candidate.available(translation))continue;
            int overlap=apple==null||apple.isEmpty()?-1:
                ContentLanguageExternalLyricsDocument.originalSimilarity(apple,candidate.original);
            if(overlap>=0&&overlap<43)continue;
            if(overlap<0&&!fallbackIdentity(e,candidate))continue;
            int weight=candidate.score+(overlap<0?0:overlap*2);
            if(best==null||weight>bestWeight
                ||weight==bestWeight&&prefer(candidate,translation)>prefer(best,translation)){
                best=candidate;bestWeight=weight;
            }
        }
        // Without an Apple body, equal-confidence alternative recordings
        // with different words or timing are ambiguous, not an auto pick.
        if(best!=null&&(apple==null||apple.isEmpty())){
            for(ContentLanguageExternalLyricsProvider.Candidate c:e.candidates.values()){
                if(c!=best&&c.score==best.score&&c.available(translation)
                    &&ContentLanguageExternalLyricsDocument.sourceSimilarity(c.original,best.original)<45)return null;
            }
        }
        return best;
    }
    private static boolean fallbackIdentity(Entry e,ContentLanguageExternalLyricsProvider.Candidate candidate){
        long seconds=e.durationSeconds,duration=candidate.durationSeconds;
        boolean time=seconds>=20&&duration>=20&&Math.abs(seconds-duration)<=12;
        if(!time)return false;
        boolean album=ContentLanguageExternalLyricsDocument.textSimilarity(e.item.originalAlbum,candidate.album)>=65;
        if(album&&candidate.score>=55)return true;
        for(ContentLanguageExternalLyricsProvider.Candidate other:e.candidates.values()){
            if(other==candidate||other.provider.equals(candidate.provider)||other.original.isEmpty())continue;
            if(ContentLanguageExternalLyricsDocument.sourceSimilarity(candidate.original,other.original)>=57
                    &&other.durationSeconds>0&&Math.abs(other.durationSeconds-duration)<=14)return true;
        }
        return false;
    }
    private static int prefer(ContentLanguageExternalLyricsProvider.Candidate c,boolean translation){
        // Stable and independent tie-break order, not response completion order.
        return c.provider.equals(translation?"netease":"qq")?1:0;
    }
    private static String originalSignature(ContentLanguageExternalLyricsProvider.Candidate candidate){
        StringBuilder text=new StringBuilder();
        for(ContentLanguageExternalLyricsDocument.Line line:ContentLanguageExternalLyricsDocument.lines(candidate.original)){
            text.append(line.ms/1000).append(':').append(ContentLanguageExternalLyricsDocument.normalized(line.text)).append(';');
        }
        return text.toString();
    }
    /** A verified native Apple track is an absolute AUTO winner for that axis.
     * Manual QQ/NetEase is still an explicit user choice, not AUTO ranking. */
    static boolean nativeWinsAutomatic(String selected,boolean verifiedNativeAvailable){
        return verifiedNativeAvailable&&(AUTO.equals(selected)||APPLE.equals(selected));
    }
    static Projection project(ContentLanguageCache.Item item,String apple,String wantedTranslation,String nativeSourceLanguage,
                              boolean nativeTranslation,boolean nativePronunciation){
        Entry e=find(item,false);if(e==null)return new Projection(apple,"","");
        ContentLanguageExternalLyricsProvider.Candidate t,p;
        long selectionRevision;
        boolean manuallyChosen;
        synchronized(e){
            if(apple!=null&&!apple.isEmpty()&&apple.length()<ContentLanguageExternalLyricsDocument.MAX_TEXT)
                e.nativeOriginal=apple;
            selectionRevision=e.selectionRevision;
            // Chinese (or any already-matching source language) needs no
            // Chinese-to-Chinese AUTO translation. Its real original script
            // is not a translation axis and must survive delayed downloads.
            t=AUTO.equals(e.choiceT)&&(wantedTranslation==null||wantedTranslation.isEmpty())
                ||nativeWinsAutomatic(e.choiceT,nativeTranslation)
                ?null:pick(e,true,apple,nativeTranslation);
            p=nativeWinsAutomatic(e.choiceP,nativePronunciation)
                ?null:pick(e,false,apple,nativePronunciation);
            manuallyChosen=t!=null&&!AUTO.equals(e.choiceT)||p!=null&&!AUTO.equals(e.choiceP);
        }
        if(t==null&&p==null)return projected(e,selectionRevision,apple,apple,t,p,"","",0,0,
            nativeTranslation,nativePronunciation,"","");
        String rejectedT="",rejectedP="";
        String tLanguage=validTranslation(wantedTranslation,t);
        // Both anonymous endpoints currently supply Chinese translation.
        if(t!=null&&tLanguage.isEmpty())tLanguage=validTranslation("zh-Hans",t);
        if(t!=null&&tLanguage.isEmpty()){rejectedT="UNSUPPORTED_LANGUAGE";t=null;}
        String original=p!=null?p.original:t!=null?t.original:"";
        if(apple==null||apple.isEmpty()){
            ContentLanguageExternalLyricsProvider.Candidate base=t!=null?t:p;
            if(base==null||!manuallyChosen&&!fallbackIdentity(e,base))
                return projected(e,selectionRevision,apple,apple,t,p,"","",0,0,
                    nativeTranslation,nativePronunciation,"ALIGNMENT_REJECTED","ALIGNMENT_REJECTED");
        }
        String from=ContentLanguageLyricsPolicy.sourceLanguage(nativeSourceLanguage);
        if(from.isEmpty())from=ContentLanguageExternalLyricsDocument.detectLanguage(ContentLanguageExternalLyricsDocument.lines(original));
        String spoken=java.util.Locale.forLanguageTag(from).getLanguage();
        String pLanguage=spoken.equals("zh")||spoken.equals("cmn")?"zh-Latn":
            spoken.isEmpty()||spoken.equals("en")?"":spoken+"-Latn";
        if(p!=null&&pLanguage.isEmpty()){rejectedP="UNSUPPORTED_LANGUAGE";p=null;}
        if(t==null&&p==null)return projected(e,selectionRevision,apple,apple,t,p,"","",0,0,
            nativeTranslation,nativePronunciation,rejectedT,rejectedP);
        ContentLanguageExternalLyricsDocument.Material mt=t==null?null:t.material(),mp=p==null?null:p.material();
        ContentLanguageExternalLyricsDocument.MergeResult merged=apple==null||apple.isEmpty()
            ?ContentLanguageExternalLyricsDocument.synthesizeDetailed(from,tLanguage,mt,pLanguage,mp)
            :ContentLanguageExternalLyricsDocument.mergeDetailed(apple,tLanguage,mt,pLanguage,mp);
        // AUTO may try another provider with genuine word evidence. An
        // explicit source never borrows a different provider's material.
        if(p!=null&&merged.pronunciationRows==0&&!nativePronunciation&&apple!=null&&!apple.isEmpty()){
            Set<String> skipped=new HashSet<>();skipped.add(p.key());
            for(int attempt=0;attempt<8;attempt++){
                ContentLanguageExternalLyricsProvider.Candidate alternative;
                synchronized(e){
                    if(!AUTO.equals(e.choiceP)||e.selectionRevision!=selectionRevision)break;
                    alternative=pick(e,false,apple,false,skipped);
                }
                if(alternative==null)break;
                skipped.add(alternative.key());
                ContentLanguageExternalLyricsDocument.MergeResult retry=ContentLanguageExternalLyricsDocument.mergeDetailed(
                    apple,tLanguage,mt,pLanguage,alternative.material());
                if(retry.pronunciationRows>0){p=alternative;merged=retry;break;}
            }
        }
        if(p!=null&&alignmentDiagnostics.incrementAndGet()<=60)
            HostRuntime.log("CONTENT_LYRIC_ALIGNMENT","provider="+p.provider
                +" mappedRows="+merged.pronunciationRows+" "
                +ContentLanguageExternalLyricsDocument.pronunciationDiagnostics(apple,p.material()));
        return projected(e,selectionRevision,apple,merged.ttml,t,p,tLanguage,pLanguage,
            merged.translationRows,merged.pronunciationRows,nativeTranslation,nativePronunciation,rejectedT,rejectedP);
    }
    /** Preserve write receipts and request progress separately. Publishing
     * material means APPLYING; only the bound native owner can finish APPLIED. */
    private static Projection projected(Entry e,long selectionRevision,String apple,String adapted,
            ContentLanguageExternalLyricsProvider.Candidate t,ContentLanguageExternalLyricsProvider.Candidate p,
            String tLanguage,String pLanguage,int tRows,int pRows,boolean nativeTranslation,boolean nativePronunciation,
            String rejectedT,String rejectedP){
        synchronized(e){
            if(!current(e)||e.selectionRevision!=selectionRevision)return new Projection(apple,"","");
            boolean changed=adapted!=null&&!adapted.isEmpty()&&!adapted.equals(apple);
            boolean wroteT=changed&&t!=null&&tRows>0,wroteP=changed&&p!=null&&pRows>0;
            RequestTicket tRequest=projectionRequest(e,true,t,wroteT,nativeTranslation,rejectedT);
            RequestTicket pRequest=projectionRequest(e,false,p,wroteP,nativePronunciation,rejectedP);
            return new Projection(changed?adapted:apple,wroteT?t.key():"",wroteP?p.key():"",
                wroteT?tLanguage:"",wroteP?pLanguage:"",tRequest,pRequest);
        }
    }
    private static RequestTicket projectionRequest(Entry e,boolean translation,
            ContentLanguageExternalLyricsProvider.Candidate candidate,boolean wrote,boolean official,
            String rejected){
        RequestState state=requestStateLocked(e,translation);
        if(state.requestId==0||state.phase.equals("FAILED"))return null;
        String choice=e.selected(translation);
        if(!state.policyKey.equals(choice))return null;
        boolean automatic=AUTO.equals(choice);
        if(!automatic&&state.phase.equals("FETCHING")&&e.fetches.containsKey(choice))return null;
        if(official&&(automatic||APPLE.equals(choice)))
            return applicationTicket(e.item,translation,APPLE);
        if(wrote)return applicationTicket(e.item,translation,candidate.key());
        if(automatic&&(e.loading||e.waitingForNames||e.searching||!e.fetches.isEmpty()))return null;
        ContentLanguageExternalLyricsProvider.Candidate requested=e.candidates.get(choice);
        if(!automatic&&!APPLE.equals(choice)&&(requested==null||!requested.fetched)
                &&state.phase.equals("FETCHING"))return null;
        String reason=rejected;
        if(reason.isEmpty()){
            if(APPLE.equals(choice))reason="SOURCE_UNAVAILABLE";
            else if(requested!=null&&!requested.available(translation))reason=requested.unavailableReason(translation);
            else reason=candidate!=null||requested!=null?"ALIGNMENT_REJECTED":"SOURCE_UNAVAILABLE";
        }
        RequestTicket ticket=automatic?null:applicationTicket(e.item,translation,choice);
        if(ticket!=null)nativeResult(ticket,false,reason);
        else setRequest(e,translation,new RequestState(state.requestId,state.requestedKey,"FAILED",reason,0,state.policyKey));
        return ticket;
    }
    /** Privacy-safe field-level diagnosis for already-observed current lyrics.
     * Do not record song title, source IDs, lyric lines or exact cache keys. */
    static String lyricMatchDiagnostics(ContentLanguageCache.Item item,String apple){
        Entry entry=find(item,false);
        if(entry==null)return "entry=missing";
        ContentLanguageExternalLyricsProvider.Candidate selected;
        int candidateCount;
        boolean manual;
        synchronized(entry){
            candidateCount=entry.candidates.size();
            manual=!AUTO.equals(entry.choiceT)&&!OFF.equals(entry.choiceT);
            selected=manual?entry.candidates.get(entry.choiceT):null;
        }
        int keyed=ContentLanguageExternalLyricsDocument.appleKeyedLineCount(apple);
        int originalLines=ContentLanguageExternalLyricsDocument.appleLineCount(apple);
        int overlap=selected==null?-1:
            ContentLanguageExternalLyricsDocument.originalSimilarity(apple,selected.original);
        int sourceLines=selected==null?0:ContentLanguageExternalLyricsDocument.lines(selected.original).size();
        int translationLines=selected==null?0:ContentLanguageExternalLyricsDocument.lines(selected.translation).size();
        return "candidates="+candidateCount+" manual="+manual+
            " appleLines="+originalLines+" appleKeyed="+keyed+
            " sourceLines="+sourceLines+" translationLines="+translationLines+
            " overlap="+overlap;
    }
    private static String validTranslation(String wanted,ContentLanguageExternalLyricsProvider.Candidate c){
        if(c==null)return "";
        // Both anonymous endpoints are primarily Chinese translations. Never
        // mislabel their Chinese text as English/French/etc.
        String language=wanted==null?"":wanted;
        if(!(language.equals("zh")||language.startsWith("zh-")))return "";
        if(language.equalsIgnoreCase("zh-Hant")||language.equalsIgnoreCase("zh-TW")
                ||language.equalsIgnoreCase("zh-HK")||language.equalsIgnoreCase("zh-MO"))
            return "";
        String text=c.translation;int chinese=0,nonSpace=0;
        for(int i=0;i<text.length();i++){
            char ch=text.charAt(i);if(ch>=0x4e00&&ch<=0x9fff)chinese++;
            if(Character.isLetter(ch))nonSpace++;
        }
        return chinese>=4&&chinese*4>=nonSpace?language:"";
    }
    private static void notifyUpdate(Entry e){
        if(!current(e))return;
        try{e.onUpdate.run();}catch(RuntimeException ignored){}
    }
    private static File file(Entry e){
        return e==null?null:new File(e.root,e.hash+".json");
    }
    private static JSONObject readRecord(File root,String key){
        File file=new File(root,key+".json");
        if(!file.isFile()||file.length()>650_000)return null;
        try{
            JSONObject json=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
            return key.equals(json.optString("key",""))?json:null;
        }catch(Exception corrupt){return null;}
    }
    private static void load(Entry e){
        JSONObject json=readRecord(e.root,e.hash);
        boolean migrated=json==null;
        if(migrated)json=readRecord(e.root,e.legacyHash);
        if(json==null)return;
        try{
            JSONArray items=json.optJSONArray("items");
            synchronized(e){
                e.searchedAt=json.optLong("searched",0);e.retryAt=json.optLong("retry",0);
                e.queryLabelKey=json.optString("queryLabelKey","");
                // Legacy OFF persisted by the removed mode picker is not a
                // valid default in the new real-provider-only source gallery.
                // Migrate it to automatic best-source selection on load.
                String tChoice=json.optString("translation",AUTO);
                String pChoice=json.optString("pronunciation",AUTO);
                // A click made while disk loading was in flight wins over
                // an older persisted choice, including a new AUTO preference.
                if(e.selectionRevision==0){
                    e.choiceT=OFF.equals(tChoice)?AUTO:tChoice;
                    e.choiceP=OFF.equals(pChoice)?AUTO:pChoice;
                    e.selectionRevision++;
                }
                if(items!=null)for(int i=0;i<Math.min(48,items.length());i++){
                    JSONObject item=items.optJSONObject(i);if(item==null)continue;
                    String provider=item.optString("provider",""),id=item.optString("id","");
                    if(!provider.equals("qq")&&!provider.equals("netease"))continue;
                    if(!id.matches("[a-zA-Z0-9]{1,24}"))continue;
                    String title=item.optString("title",""),artist=item.optString("artist",""),
                        album=item.optString("album","");
                    long duration=item.optLong("duration",0);
                    int score=Math.max(0,Math.min(120,item.optInt("score",0)));
                    ContentLanguageExternalLyricsProvider.Candidate c=new ContentLanguageExternalLyricsProvider.Candidate(
                        provider,id,title,artist,album,duration,score);
                    c.songId=Math.max(0,item.optLong("songId",0));
                    String tFailure=item.optString("translationFailure",""),pFailure=item.optString("pronunciationFailure","");
                    c.translationFailure="SOURCE_DECODE_FAILED".equals(tFailure)?tFailure:"";
                    c.pronunciationFailure="SOURCE_DECODE_FAILED".equals(pFailure)?pFailure:"";
                    c.original=ContentLanguageExternalLyricsDocument.bounded(item.optString("original",""));
                    c.translation=ContentLanguageExternalLyricsDocument.bounded(item.optString("tlyric",""));
                    c.pronunciation=ContentLanguageExternalLyricsDocument.bounded(item.optString("romalrc",""));
                    c.fetched=ContentLanguageExternalLyricsDocument.lines(c.original).size()>=2;
                    e.candidates.putIfAbsent(c.key(),c);
                }
                restoreRequest(e,true);restoreRequest(e,false);
            }
            if(migrated)save(e);
        }catch(Exception corrupt){/* Cache is opportunistic, never authority. */}
    }
    private static void restoreRequest(Entry e,boolean translation){
        RequestState previous=requestStateLocked(e,translation);
        String key=e.selected(translation);
        if(previous.requestId!=0&&previous.policyKey.equals(key))return;
        ContentLanguageExternalLyricsProvider.Candidate candidate=e.candidates.get(key);
        RequestState state=newRequest(key,!APPLE.equals(key)&&(candidate==null||!candidate.fetched));
        if(candidate!=null&&candidate.fetched&&!candidate.available(translation))
            state=new RequestState(state.requestId,key,"FAILED",candidate.unavailableReason(translation),0);
        // A native toggle may precede the asynchronous preference load. Resolve
        // that same request to the saved source; do not orphan its UI observer
        // or restart an already expired request's deadline.
        if(previous.requestId!=0){
            String phase=previous.phase.equals("FAILED")?"FAILED":state.phase;
            String reason=previous.phase.equals("FAILED")?previous.reasonCode:state.reasonCode;
            state=new RequestState(previous.requestId,key,phase,reason,
                phase.equals("FAILED")?0:state.deadline,key);
        }
        setRequest(e,translation,state);
    }
    private static void save(Entry e){
        synchronized(e){
            if(!current(e)||e.saveQueued)return;
            e.saveQueued=true;
        }
        if(!submit(storage,()->{
            synchronized(e){e.saveQueued=false;}
            persist(e);
        }))synchronized(e){e.saveQueued=false;}
    }
    /** The single cache worker serializes snapshot/write order; the song lock
     * covers only the in-memory snapshot, never disk I/O on a click's path. */
    private static void persist(Entry e){
        File target=file(e);if(target==null||!current(e))return;
        try{
            JSONObject json=new JSONObject().put("key",e.hash);
            JSONArray items=new JSONArray();
            synchronized(e){
                json.put("searched",e.searchedAt).put("retry",e.retryAt).put("queryLabelKey",e.queryLabelKey)
                    .put("translation",e.choiceT).put("pronunciation",e.choiceP);
                int count=0;
                for(ContentLanguageExternalLyricsProvider.Candidate c:e.candidates.values()){
                    if(count++>=48)break;
                    items.put(new JSONObject().put("provider",c.provider).put("id",c.id).put("title",c.title)
                        .put("artist",c.artist).put("album",c.album).put("duration",c.durationSeconds).put("songId",c.songId)
                        .put("translationFailure",c.translationFailure).put("pronunciationFailure",c.pronunciationFailure)
                        .put("score",c.score).put("original",c.fetched?c.original:"")
                        .put("tlyric",c.fetched?c.translation:"").put("romalrc",c.fetched?c.pronunciation:""));
                }
            }
            json.put("items",items);byte[] bytes=json.toString().getBytes(StandardCharsets.UTF_8);
            if(bytes.length>650_000)return;
            File parent=target.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())return;
            Path tmp=Files.createTempFile(parent.toPath(),"staged-",".tmp");
            try{
                Files.write(tmp,bytes);
                try{Files.move(tmp,target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                catch(AtomicMoveNotSupportedException unsupported){Files.move(tmp,target.toPath(),StandardCopyOption.REPLACE_EXISTING);}
                // Clear/account withdrawal may race the last rename. If it
                // wins, this stale write is revoked immediately.
                if(!current(e))Files.deleteIfExists(target.toPath());
            }finally{Files.deleteIfExists(tmp);}
            prune(parent);
        }catch(Exception storageUnavailable){/* Does not affect Apple's lyric path. */}
    }
    private static void prune(File folder){
        File[] items=folder.listFiles((dir,name)->name.endsWith(".json"));
        if(items==null)return;
        Arrays.sort(items,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
        long size=0;
        for(int i=0;i<items.length;i++){
            long n=items[i].length();
            if(i>=MAX_RECORDS||size+n>MAX_DISK_BYTES)items[i].delete();
            else size+=n;
        }
    }
}
