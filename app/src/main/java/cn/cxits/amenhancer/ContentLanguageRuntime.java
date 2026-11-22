package cn.cxits.amenhancer;

import android.os.Bundle;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;

/** Host-process coordinator; display getters only consult a published in-memory snapshot. */
final class ContentLanguageRuntime {
    private static final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "AMEnhancer-content-language"); t.setDaemon(true); return t;
    });
    // Display-cache preparation has no network work and cannot queue behind a
    // bulk fetch, optional editorial request or lyric transfer.
    private static final ScheduledExecutorService preparationWorker=Executors.newSingleThreadScheduledExecutor(r->{
        Thread t=new Thread(r,"AMEnhancer-content-cache-prepare");t.setDaemon(true);return t;
    });
    private static final Object preparationGate=new Object();
    private static final AtomicBoolean maintenanceQueued = new AtomicBoolean();
    private static final AtomicLong maintenanceVersion=new AtomicLong();
    private static final AtomicBoolean optionalPreparationQueued=new AtomicBoolean();
    private static final ContentLanguageVisibleQueue visibleQueue=new ContentLanguageVisibleQueue(true);
    // This timer only dispatches memory-owned demand and posts display refreshes.
    // Native scans, editorial warmup, lyrics and bulk jobs cannot occupy it.
    private static final ScheduledExecutorService visibleCoordinator=Executors.newSingleThreadScheduledExecutor(r->{
        Thread t=new Thread(r,"AMEnhancer-content-visible-dispatch");t.setDaemon(true);return t;
    });
    private static final Object visibleGate=new Object(),readinessGate=new Object(),visibleRetryGate=new Object();
    private static final LinkedHashMap<String,ReadinessWake> readinessWakes=new LinkedHashMap<>();
    private static ScheduledFuture<?> readinessTimer;
    private static long readinessTimerAt=-1,readinessSerial;
    private static ScheduledFuture<?> visibleRetryTimer;
    private static long visibleRetryTimerAt=-1,visibleRetrySerial,visibleRetryTimerEpoch=-1;
    private static final VisibleLane[] visibleLanes=createVisibleLanes();
    // A slow related artist/album document never owns a primary visible lane.
    // Keep field continuations separate from primary lanes. Both now admit 32
    // owners; their actual HTTP requests remain bounded by real completion.
    private static final int VISIBLE_SUPPLEMENT_LANES=ContentLanguageConcurrency.VISIBLE_SUPPLEMENT_LANES,
        VISIBLE_SUPPLEMENT_LIMIT=ContentLanguageConcurrency.VISIBLE_SUPPLEMENT_LIMIT;
    private static final Object supplementGate=new Object();
    private static final ConcurrentMap<String,VisibleSupplementWork> visibleSupplements=new ConcurrentHashMap<>();
    private static final ThreadPoolExecutor visibleSupplementWorker=createVisibleSupplementWorker();
    private static final AtomicBoolean visibleScheduled=new AtomicBoolean();
    private static final AtomicLong visibleFetches=new AtomicLong(),visibleActivations=new AtomicLong(),visibleFailures=new AtomicLong();
    private static final AtomicLong visibleHostWaits=new AtomicLong();
    // Automatic library completion has its own scanner and fixed reader owners.
    // A published display snapshot never waits for this work or its checkpoints.
    private static final int AUTOMATIC_LIBRARY_LANES=ContentLanguageConcurrency.AUTOMATIC_LIBRARY_LANES;
    private static final String AUTOMATIC_LIBRARY_PROFILE="autolibrary_v2";
    private static final ScheduledExecutorService automaticLibraryCoordinator=Executors.newSingleThreadScheduledExecutor(r->{
        Thread t=new Thread(r,"AMEnhancer-content-library-scan");t.setDaemon(true);return t;
    });
    private static final Object automaticLibraryGate=new Object();
    private static final AtomicBoolean automaticLibraryQueued=new AtomicBoolean();
    private static final AtomicLong automaticLibraryRequests=new AtomicLong(),automaticLibraryGeneration=new AtomicLong();
    private static final AtomicLong automaticProbeRequests=new AtomicLong();
    private static final long AUTOMATIC_REVISION_CHECK_MS=30_000L;
    private static final AtomicLong automaticScanned=new AtomicLong(),automaticPages=new AtomicLong(),automaticFetches=new AtomicLong(),automaticCacheHits=new AtomicLong();
    private static final AtomicLong automaticAliases=new AtomicLong(),automaticActivations=new AtomicLong(),automaticFailures=new AtomicLong(),automaticHostWaits=new AtomicLong();
    private static final AtomicInteger automaticActive=new AtomicInteger(),automaticForegroundWaiters=new AtomicInteger();
    private static final AutomaticLibraryLane[] automaticLibraryLanes=createAutomaticLibraryLanes();
    private static volatile AutomaticLibraryRun automaticLibraryRun;
    private static volatile boolean automaticLibraryRunning,automaticLibraryComplete;
    private static volatile String automaticLibraryState="IDLE";
    // Scanner-owner references only; all display readers retain their own owners.
    private static ContentLanguageHostSource automaticScannerParent,automaticScanner;
    private static volatile AutomaticLibraryCheckpoint automaticCheckpoint;
    private static volatile long automaticPausedEpoch=-1;
    private static VisibleContext automaticProbedContext;
    private static long automaticProbedGeneration=-1,automaticProbedRequest,automaticProbeAfter,automaticWakeAt;
    private static ScheduledFuture<?> automaticWakeTimer;
    // An existing host configuration poll wakes current owners after reconnect.
    private static volatile long visibleNetworkWaitEpoch=-1;
    private static volatile long editorialRunningEpoch=-1;
    private static volatile String editorialStorefront="";
    private static final long EDITORIAL_WARM_INTERVAL_MS=5*60*1000L;
    // Worker-owned attempt state; no UI polling, network work or broad permit.
    private static long editorialAttemptAt=-1,editorialAttemptEpoch=-1,editorialAttemptCapabilityEpoch=-1;
    private static String editorialAttemptAccount="",editorialAttemptRegion="";
    private static volatile String visibleState="IDLE";
    private static final ContentLanguageVisibleQueue visibleLyricsQueue=new ContentLanguageVisibleQueue();
    private static final AtomicBoolean visibleLyricsScheduled=new AtomicBoolean();
    private static final AtomicLong visibleLyricsFetches=new AtomicLong(),visibleLyricsFailures=new AtomicLong();
    private static volatile long visibleLyricsRunningEpoch=-1,visibleLyricsNetworkWaitEpoch=-1,visibleLyricsStorageBlockedEpoch=-1;
    private static volatile String visibleLyricsState="IDLE";
    private static final AtomicBoolean libraryResetPending = new AtomicBoolean();
    private static final AtomicBoolean refreshPending = new AtomicBoolean();
    private static volatile boolean resetPersistenceFailed;
    private static volatile String libraryIncarnation = "0";
    static String libraryIncarnation() { return libraryIncarnation; }
    private static final AtomicLong projectionHits = new AtomicLong();
    private static volatile ClassLoader loader;
    private static volatile String language = "", account = "", runtimeState = "WAITING_HOST", error = "";
    private static volatile long revision = -1, policyEpoch, displayEpoch;
    // Preparation can be withdrawn without a policy change (for example an
    // account-read failure). That boundary also revokes every in-flight reader.
    private static volatile long preparationGeneration;
    private static volatile boolean permitted, auditedHost;
    static boolean isAuditedHost() { return auditedHost; }
    static long sourceGeneration() { return policyEpoch; }
    static long sourcePreparationGeneration() { return preparationGeneration; }
    static boolean sourceGenerationCurrent(long value) { return value == policyEpoch && auditedHost && (permitted || visiblePermitCurrent(value) || automaticPermitCurrent(value) || editorialRunningEpoch == value || visibleLyricsRunningEpoch == value); }
    private static volatile ContentLanguageCache.Job job;
    private static volatile ConcurrentMap<String, ContentLanguageCache.Entry> active = new ConcurrentHashMap<>();
    // Guarded by the Runtime monitor. Built from already-authorized persistent
    // entries, never from an observed display object. Getter lookup is constant-time.
    private static Map<String, Map<String, ContentLanguageCache.Entry>> activeSources = new HashMap<>();
    private static final int REPRESENTATIVE_LIMIT=64;
    // Temporary display evidence only. The album and song retain independent
    // typed cache records with their complete, unchanged source baselines.
    private static final LinkedHashMap<RepresentativeKey,RepresentativeDisplay> representatives=new LinkedHashMap<>(16,0.75f,true);
    // Job pause/cancel advances policyEpoch but does not revoke committed displays.
    private static long activeSourceGeneration = -1;
    private static volatile ContentLanguageCache.Store store;
    private static volatile ContentLanguageHostSource source;
    // Guarded by the Runtime monitor; these IDs stay excluded until a fresh disk snapshot.
    private static Set<String> conflicts = new HashSet<>();
    private static volatile long runningEpoch = -1;
    private static final AtomicLong refreshVersion=new AtomicLong();
    private static volatile String loadedAccount = "", loadedLanguage = "";
    private static volatile long loadedEpoch = -1;
    private static volatile long lastCacheRestoreMillis=-1;
    // Saved rebuild checkpoints belong to the optional worker, not first paint.
    private static long restoredJobEpoch=-1;
    private static String restoredJobAccount="",restoredJobLanguage="";
    private static final class VisibleLane {
        final int index;
        final ExecutorService worker;
        volatile VisibleWork running;
        // Only this lane's single worker reads these two references.
        ContentLanguageHostSource parent,reader;
        VisibleLane(int index){
            this.index=index;ThreadPoolExecutor executor=new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(1),r->{
                Thread t=new Thread(r,"AMEnhancer-content-visible-"+index);t.setDaemon(true);return t;
            });
            executor.allowCoreThreadTimeOut(true);worker=executor;
        }
    }
    private static VisibleLane[] createVisibleLanes(){
        VisibleLane[] lanes=new VisibleLane[ContentLanguageConcurrency.VISIBLE_RESOURCES];
        for(int i=0;i<lanes.length;i++)lanes[i]=new VisibleLane(i);
        return lanes;
    }
    private static final class VisibleContext {
        final long epoch,revision,preparation;
        final String account,language;
        final ContentLanguageCache.Store store;
        final ContentLanguageHostSource source;
        VisibleContext(long epoch,long revision,long preparation,String account,String language,ContentLanguageCache.Store store,ContentLanguageHostSource source){
            this.epoch=epoch;this.revision=revision;this.preparation=preparation;this.account=account;this.language=language;this.store=store;this.source=source;
        }
        boolean current(){return epoch==policyEpoch&&revision==ContentLanguageRuntime.revision&&preparation==preparationGeneration&&auditedHost
            &&account.equals(ContentLanguageRuntime.account)&&language.equals(ContentLanguageRuntime.language)
            &&store==ContentLanguageRuntime.store&&source==ContentLanguageRuntime.source;}
    }
    private static final class VisibleWork {
        final VisibleLane lane;
        final VisibleContext context;
        final ContentLanguageVisibleQueue.Task task;
        final AtomicBoolean open=new AtomicBoolean(true);
        volatile ContentLanguageCache.Item verifiedItem;
        VisibleWork(VisibleLane lane,VisibleContext context,ContentLanguageVisibleQueue.Task task){this.lane=lane;this.context=context;this.task=task;}
        boolean current(){return open.get()&&lane.running==this&&context.current();}
    }
    private static ThreadPoolExecutor createVisibleSupplementWorker(){
        // Admission and queued replacement are atomic under supplementGate.
        // Every queued task owns a bounded map slot; a promotion must
        // remove the queued instance before changing its rank or resubmitting it.
        ThreadPoolExecutor executor=new ThreadPoolExecutor(VISIBLE_SUPPLEMENT_LANES,VISIBLE_SUPPLEMENT_LANES,30,TimeUnit.SECONDS,
            new PriorityBlockingQueue<>(VISIBLE_SUPPLEMENT_LIMIT,(a,b)->supplementOrder((VisibleSupplementWork)a,(VisibleSupplementWork)b)),
            r->{Thread t=new Thread(r,"AMEnhancer-content-visible-fields");t.setDaemon(true);return t;});
        executor.allowCoreThreadTimeOut(true);return executor;
    }
    private static int supplementOrder(VisibleSupplementWork a,VisibleSupplementWork b){
        return a.rendered!=b.rendered?(a.rendered?-1:1):a.rendered?Long.compare(b.priority,a.priority):Long.compare(a.priority,b.priority);
    }
    /** This lifetime belongs to the proved cache entry, not the primary task
     * that already released its lane. Every continuation owns a fresh reader. */
    private static final class VisibleSupplementWork implements Runnable {
        final VisibleContext context;final ContentLanguageCache.Item item;final ContentLanguageHostSource.VisibleFetch pending;
        final ContentLanguageCache.Job job;final String key;final int lane;final ContentLanguageVisibleQueue.Task observation;
        final long enqueuedAtMs=android.os.SystemClock.elapsedRealtime();
        boolean rendered;long priority;
        final AtomicBoolean open=new AtomicBoolean(true);
        VisibleSupplementWork(VisibleWork primary,ContentLanguageCache.Job job,ContentLanguageCache.Item item,ContentLanguageHostSource.VisibleFetch pending){
            context=primary.context;this.job=job;this.item=item;this.pending=pending;key=item.identityKey();lane=primary.lane.index;
            observation=primary.task;rendered=observation.rendered;priority=observation.priority;
        }
        boolean current(){
            if(!open.get()||!context.current()||visibleSupplements.get(key)!=this||!pending.current())return false;
            ContentLanguageCache.Entry entry=active.get(key);
            return entry!=null&&entry.account.equals(context.account)&&entry.language.equals(context.language)
                &&entry.acceptsItem(item)&&entry.allowsSource(item.sourceId)
                &&(entry.extra.version<ContentLanguageCache.Extra.VERSION||entry.extra.retryable);
        }
        public void run(){completeVisibleSupplement(this);}
    }
    private static ContentLanguageCache.Entry findVisibleEntry(ContentLanguageCache.Store store,ContentLanguageCache.Ticket ticket,
            ContentLanguageCache.Item item,String storefront){
        return store.find(ticket,new ContentLanguageCache.Item(item.sourceId,item.catalogId,storefront,item.downloaded,item.preserveOriginal,
            item.originalTitle,item.originalArtist,item.originalAlbum,item.resourceType));
    }
    private static boolean supplementPending(ContentLanguageCache.Entry entry){
        if(entry==null)return false;
        VisibleSupplementWork work=visibleSupplements.get(entry.identityKey());
        return work!=null&&work.current()&&entry.acceptsItem(work.item);
    }
    private static void promoteVisibleSupplement(ContentLanguageCache.Entry entry){
        synchronized(supplementGate){
            VisibleSupplementWork work=visibleSupplements.get(entry.identityKey());
            if(work==null||!work.current()||!entry.acceptsItem(work.item)||!visibleSupplementWorker.remove(work))return;
            // Successful removal is exclusive ownership of a not-yet-started
            // task. A worker that already took it keeps its lifetime untouched.
            long priority=visibleQueue.observationPriority(work.context.epoch);
            if(priority<0){work.open.set(false);visibleSupplements.remove(work.key,work);return;}
            work.rendered=true;work.priority=priority;executeVisibleSupplementLocked(work);
        }
    }
    private static boolean supplementCapacityAvailable(){
        synchronized(supplementGate){
            if(visibleSupplements.size()<VISIBLE_SUPPLEMENT_LIMIT)return true;
            // A new real render receives a newer observation rank. Only a
            // queued task can make room; running HTTP is never interrupted.
            return !visibleSupplementWorker.getQueue().isEmpty();
        }
    }
    private static void executeVisibleSupplementLocked(VisibleSupplementWork work){
        try{visibleSupplementWorker.execute(work);}
        catch(RejectedExecutionException full){
            work.open.set(false);visibleSupplements.remove(work.key,work);
            visibleQueue.deferForCapacity(work.observation,android.os.SystemClock.elapsedRealtime());scheduleVisibleRetry();
        }
    }
    private static boolean replaceOlderSupplementLocked(VisibleSupplementWork incoming){
        if(!incoming.rendered)return false;
        for(;;){
            VisibleSupplementWork oldest=null;
            for(Runnable queued:visibleSupplementWorker.getQueue()){
                VisibleSupplementWork candidate=(VisibleSupplementWork)queued;
                if(supplementOrder(incoming,candidate)<0&&(oldest==null||supplementOrder(candidate,oldest)>0))oldest=candidate;
            }
            if(oldest==null)return false;
            if(!visibleSupplementWorker.remove(oldest))continue;
            oldest.open.set(false);visibleSupplements.remove(oldest.key,oldest);
            visibleQueue.deferForCapacity(oldest.observation,android.os.SystemClock.elapsedRealtime());scheduleVisibleRetry();return true;
        }
    }
    private static void submitVisibleSupplement(VisibleWork primary,ContentLanguageCache.Job job,ContentLanguageCache.Item item,
            ContentLanguageHostSource.VisibleFetch pending){
        if(!pending.pending()||!pending.current()||!primary.current())return;
        synchronized(supplementGate){
            for(VisibleSupplementWork stale:visibleSupplements.values())if(!stale.current()){
                stale.open.set(false);visibleSupplementWorker.remove(stale);visibleSupplements.remove(stale.key,stale);
            }
            if(!pending.current()||!primary.current())return;
            ContentLanguageCache.Entry entry=active.get(item.identityKey());
            if(entry==null||!entry.acceptsItem(item)||entry.extra.version==ContentLanguageCache.Extra.VERSION&&!entry.extra.retryable)return;
            VisibleSupplementWork next=new VisibleSupplementWork(primary,job,item,pending);
            VisibleSupplementWork old=visibleSupplements.get(next.key);
            if(old!=null&&old.current()&&sameObserved(old.item,item)){
                if(supplementOrder(next,old)<0&&visibleSupplementWorker.remove(old)){
                    old.rendered=next.rendered;old.priority=next.priority;executeVisibleSupplementLocked(old);
                }
                return;
            }
            if(old==null){
                if(visibleSupplements.size()>=VISIBLE_SUPPLEMENT_LIMIT&&!replaceOlderSupplementLocked(next)){
                    visibleQueue.deferForCapacity(primary.task,android.os.SystemClock.elapsedRealtime());scheduleVisibleRetry();return;
                }
            }
            if(old!=null){old.open.set(false);visibleSupplementWorker.remove(old);}
            visibleSupplements.put(next.key,next);executeVisibleSupplementLocked(next);
        }
    }
    private static void completeVisibleSupplement(VisibleSupplementWork work){
        long started=android.os.SystemClock.elapsedRealtime();boolean finalRefresh=false;
        try{
            if(!work.current()||!networkAllowed(work.job))return;
            ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","supplement_queue","resource",visibleResource(work.item),
                "type",work.item.resourceType,"duration_ms",Long.toString(Math.max(0,started-work.enqueuedAtMs)),
                "queued",Integer.toString(visibleSupplementWorker.getQueue().size()),"observed",Boolean.toString(work.rendered));
            ContentLanguageHostSource reader=work.context.source.forkVisibleReader(work.lane);
            ContentLanguageCache.Result result=ContentLanguageDisplayHooks.withOriginalValues(()->reader.completeVisibleFetch(work.pending,
                ()->work.current()&&networkAllowed(work.job),partial->{
                    try{if(publishVisibleSupplement(work,partial))refreshViews();}
                    catch(IOException failure){throw new java.io.UncheckedIOException(failure);}
                }));
            if(publishVisibleSupplement(work,result)){finalRefresh=true;refreshViews();}
            ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","supplement","resource",visibleResource(work.item),
                "type",work.item.resourceType,"duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-started));
        }catch(Exception failure){
            if(work.current()){visibleFailures.incrementAndGet();ContentLanguageTrace.failure("VISIBLE_SUPPLEMENT",failure,"resource",visibleResource(work.item));}
        }finally{
            work.open.set(false);visibleSupplements.remove(work.key,work);
            if(work.context.current()){
                visibleQueue.settleSupplement(work.observation,android.os.SystemClock.elapsedRealtime(),!visibleComplete(work.item,work.context));
                scheduleVisibleRetry();
            }
            // Current owners may apply committed partial fields immediately;
            // a failed supplement owns a fresh deadline from its completion.
            if(!finalRefresh&&work.context.current())refreshViews();wakeAutomaticLibrary();
        }
    }
    private static boolean publishVisibleSupplement(VisibleSupplementWork work,ContentLanguageCache.Result result)throws IOException{
        if(result==null||!result.hasDisplay()||!work.current())return false;
        ContentLanguageCache.Guard guard=t->work.current();
        synchronized(work.context.store){
            if(!work.current())return false;
            ContentLanguageCache.Entry existing=findVisibleEntry(work.context.store,work.job.ticket,work.item,result.storefront);
            ContentLanguageCache.Entry entry;
            // Full entries win over partial callbacks. Independently completed
            // fields on the exact same original tuple cannot be rolled back to PENDING.
            if(existing!=null&&existing.acceptsItem(work.item)&&existing.extra.version==ContentLanguageCache.Extra.VERSION&&!existing.extra.retryable)
                entry=existing;
            else entry=work.context.store.activate(work.job,work.item,retainPendingFields(result,existing,work.item),guard);
            if(entry==null||!guard.current(work.job.ticket))return false;
            if(activateVisibleEntry(entry,guard,work.job.ticket))visibleActivations.incrementAndGet();return true;
        }
    }
    private static ContentLanguageCache.Result retainPendingFields(ContentLanguageCache.Result result,ContentLanguageCache.Entry previous,ContentLanguageCache.Item item){
        if(previous==null||!previous.acceptsItem(item)||previous.extra.version!=ContentLanguageCache.Extra.VERSION||!result.extra.retryable)return result;
        ContentLanguageCache.Extra extra=result.extra,old=previous.extra;
        boolean artist="PENDING".equals(extra.artistState)&&completedField(old.artistState),album="PENDING".equals(extra.albumState)&&completedField(old.albumState),
            biography="PENDING".equals(extra.biographyState)&&completedField(old.biographyState),editorial="PENDING".equals(extra.editorialState)&&completedField(old.editorialState);
        if(!artist&&!album&&!biography&&!editorial)return result;
        ContentLanguageCache.Extra retained=new ContentLanguageCache.Extra(extra.version,true,biography?old.biography:extra.biography,
            biography?old.biographyBaselines:extra.biographyBaselines,artist?old.artistState:extra.artistState,album?old.albumState:extra.albumState,
            biography?old.biographyState:extra.biographyState,editorial?old.editorial:extra.editorial,editorial?old.editorialBaselines:extra.editorialBaselines,
            editorial?old.editorialState:extra.editorialState);
        return new ContentLanguageCache.Result(result.outcome,result.catalogId,result.storefront,result.requestedLanguage,result.actualLanguage,result.title,
            artist?previous.artist:result.artist,album?previous.album:result.album,result.provenance,result.resourceType,result.displayStorefront,retained);
    }
    private static boolean completedField(String state){return !"PENDING".equals(state)&&!"NOT_REQUESTED".equals(state)&&!"FAILED".equals(state);}
    private static final class AutomaticLibraryLane {
        final int index;final ExecutorService worker;
        ContentLanguageHostSource parent,reader;
        AutomaticLibraryLane(int index){
            this.index=index;ThreadPoolExecutor executor=new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(1),r->{
                Thread t=new Thread(r,"AMEnhancer-content-library-"+index);t.setDaemon(true);return t;
            });executor.allowCoreThreadTimeOut(true);worker=executor;
        }
    }
    private static AutomaticLibraryLane[] createAutomaticLibraryLanes(){
        AutomaticLibraryLane[] result=new AutomaticLibraryLane[AUTOMATIC_LIBRARY_LANES];
        for(int n=0;n<result.length;n++)result[n]=new AutomaticLibraryLane(n);return result;
    }
    private static final class AutomaticLibraryRun {
        final VisibleContext context;final long generation=automaticLibraryGeneration.get();
        final AtomicBoolean open=new AtomicBoolean(true);
        final ContentLanguageCache.Job job;
        AutomaticLibraryRun(VisibleContext context){
            this.context=context;job=new ContentLanguageCache.Job(new ContentLanguageCache.Ticket(context.account,context.language,context.revision,
                "automatic-library-"+UUID.randomUUID()),"library",false);job.wifiOnly=false;
        }
        boolean current(){return open.get()&&automaticLibraryRun==this&&generation==automaticLibraryGeneration.get()&&context.current();}
        boolean allowed(){return current()&&networkAllowed(job);}
    }
    private static final class AutomaticLibraryCheckpoint {
        final ContentLanguageCache.Store store;final String account,language,revision,cursor,retryCursor;
        final boolean complete,retryPending;final long retryAt;
        AutomaticLibraryCheckpoint(VisibleContext context,String revision,String cursor,boolean complete,String retryCursor,long retryAt){
            store=context.store;account=context.account;language=context.language;this.revision=revision;this.cursor=cursor;this.complete=complete;
            retryPending=retryCursor!=null;this.retryCursor=retryCursor==null?"":retryCursor;this.retryAt=retryAt;
        }
        boolean namespace(VisibleContext context){return store==context.store&&account.equals(context.account)&&language.equals(context.language);}
    }
    private static final class AutomaticLibraryDone {
        final AutomaticLibraryLane lane;final boolean retry;final Exception failure;
        AutomaticLibraryDone(AutomaticLibraryLane lane,boolean retry,Exception failure){this.lane=lane;this.retry=retry;this.failure=failure;}
    }
    private static boolean automaticPermitCurrent(long epoch){
        AutomaticLibraryRun run=automaticLibraryRun;return run!=null&&run.context.epoch==epoch&&run.current();
    }
    private static void wakeAutomaticLibrary(){synchronized(automaticLibraryGate){automaticLibraryGate.notifyAll();}}
    /** Called only after a real native revision difference, outside Source locks. */
    static void onLibraryRevisionChanged(){
        automaticLibraryGeneration.incrementAndGet();automaticPausedEpoch=-1;automaticLibraryComplete=false;wakeAutomaticLibrary();scheduleAutomaticLibrary(true);
    }
    private static void scheduleAutomaticLibrary(){scheduleAutomaticLibrary(false);}
    private static void scheduleAutomaticLibrary(boolean probe){
        if(probe)automaticProbeRequests.incrementAndGet();
        automaticLibraryRequests.incrementAndGet();wakeAutomaticLibrary();
        if(!automaticLibraryQueued.compareAndSet(false,true))return;
        automaticLibraryCoordinator.execute(()->{
            long requested=automaticLibraryRequests.get();
            try{maintainAutomaticLibrary();}
            finally{
                automaticLibraryQueued.set(false);
                if(requested!=automaticLibraryRequests.get())scheduleAutomaticLibrary();
            }
        });
    }
    /** One scanner-owner timer is only a revision/retry fallback, not a UI poll. */
    private static void scheduleAutomaticWake(long delay){
        long now=android.os.SystemClock.elapsedRealtime(),at=now+Math.max(1,delay);
        if(automaticWakeTimer!=null&&!automaticWakeTimer.isDone()&&automaticWakeAt<=at)return;
        if(automaticWakeTimer!=null)automaticWakeTimer.cancel(false);
        automaticWakeAt=at;automaticWakeTimer=automaticLibraryCoordinator.schedule(()->{
            automaticWakeTimer=null;automaticWakeAt=0;scheduleAutomaticLibrary();
        },Math.max(1,delay),TimeUnit.MILLISECONDS);
    }
    private static boolean foregroundPending(){
        if(visibleQueue.size()!=0)return true;
        for(VisibleLane lane:visibleLanes)if(lane.running!=null&&lane.running.current())return true;
        for(VisibleSupplementWork work:visibleSupplements.values())if(work.current())return true;
        return false;
    }
    private static void awaitAutomaticAdmission(AutomaticLibraryRun run)throws InterruptedException{
        if(!foregroundPending())return;
        automaticForegroundWaiters.incrementAndGet();
        try{
            synchronized(automaticLibraryGate){
                while(run.current()&&foregroundPending())automaticLibraryGate.wait(250);
            }
        }finally{automaticForegroundWaiters.decrementAndGet();}
    }
    private static AutomaticLibraryCheckpoint readAutomaticCheckpoint(AutomaticLibraryRun run)throws IOException{
        VisibleContext context=run.context;AutomaticLibraryCheckpoint known=automaticCheckpoint;
        if(known!=null&&known.namespace(context))return known;
        Map<String,String> saved=context.store.readProofArchive(context.account,AUTOMATIC_LIBRARY_PROFILE)
            .get(ContentLanguageCache.digest("library\n"+context.language));
        if(saved==null||!"1".equals(saved.get("version"))||!context.language.equals(saved.get("language")))return null;
        String revision=saved.get("revision"),cursor=saved.get("cursor"),complete=saved.get("complete"),retry=saved.get("retryPending"),retryCursor=saved.get("retryCursor");
        if(revision==null||revision.isEmpty()||revision.length()>256||cursor==null||cursor.length()>4096
                ||!("true".equals(complete)||"false".equals(complete))||!("true".equals(retry)||"false".equals(retry))
                ||retryCursor==null||retryCursor.length()>4096)return null;
        long retryAt;try{retryAt=Long.parseLong(saved.get("retryAt"));}catch(RuntimeException invalid){return null;}
        if(retryAt<0)return null;
        // A clock correction cannot hold a valid library indefinitely.
        retryAt=Math.min(retryAt,System.currentTimeMillis()+ContentLanguageVisibleQueue.RETRY_MS);
        known=new AutomaticLibraryCheckpoint(context,revision,cursor,Boolean.parseBoolean(complete),Boolean.parseBoolean(retry)?retryCursor:null,retryAt);
        if(run.current())automaticCheckpoint=known;return known;
    }
    private static boolean saveAutomaticCheckpoint(AutomaticLibraryRun run,String revision,String cursor,boolean complete,String retryCursor,long retryAt)throws IOException{
        if(!run.current())return false;
        AutomaticLibraryCheckpoint checkpoint=new AutomaticLibraryCheckpoint(run.context,revision,cursor,complete,retryCursor,retryAt);
        Map<String,String> fields=new LinkedHashMap<>();fields.put("version","1");fields.put("language",checkpoint.language);
        fields.put("revision",revision);fields.put("cursor",cursor);fields.put("complete",Boolean.toString(complete));
        fields.put("retryPending",Boolean.toString(checkpoint.retryPending));fields.put("retryCursor",checkpoint.retryCursor);fields.put("retryAt",Long.toString(retryAt));
        if(!run.context.store.updateProofArchive(run.context.account,AUTOMATIC_LIBRARY_PROFILE,
                Collections.singletonMap(ContentLanguageCache.digest("library\n"+checkpoint.language),fields),Collections.emptySet(),run::current))return false;
        if(!run.current())return false;automaticCheckpoint=checkpoint;return true;
    }
    private static void maintainAutomaticLibrary(){
        VisibleContext context=visibleContext();if(context==null||permitted)return;
        if(automaticPausedEpoch==context.epoch){automaticLibraryState="PAUSED_BY_CLEAR";return;}
        AutomaticLibraryRun run=new AutomaticLibraryRun(context);automaticLibraryRun=run;automaticLibraryRunning=true;
        String cursor="",revision="",retryCursor=null;long started=android.os.SystemClock.elapsedRealtime();
        try{
            if(!run.allowed()){automaticLibraryState="WAITING_NETWORK";return;}
            AutomaticLibraryCheckpoint saved=readAutomaticCheckpoint(run);
            long probeRequest=automaticProbeRequests.get();boolean forced=probeRequest!=automaticProbedRequest;
            if(!forced&&saved!=null&&saved.retryAt>System.currentTimeMillis()){
                automaticLibraryState="WAITING_RETRY";scheduleAutomaticWake(saved.retryAt-System.currentTimeMillis());return;
            }
            if(!forced&&saved!=null&&saved.complete&&automaticProbedContext!=null&&automaticProbedContext.current()
                    &&automaticProbedGeneration==run.generation&&android.os.SystemClock.elapsedRealtime()<automaticProbeAfter){
                automaticLibraryComplete=true;automaticLibraryState="COMPLETE";
                scheduleAutomaticWake(automaticProbeAfter-android.os.SystemClock.elapsedRealtime());return;
            }
            if(automaticScannerParent!=context.source){automaticScanner=context.source.forkMaintenanceScanner();automaticScannerParent=context.source;}
            // A single local range-one probe gates background admission. It does
            // not put eight not-ready attempts beside a cold visible page.
            revision=ContentLanguageDisplayHooks.withOriginalValues(()->automaticScanner.maintenanceRevision(run::allowed));
            if(!run.current())return;
            automaticProbedContext=context;automaticProbedGeneration=run.generation;automaticProbedRequest=probeRequest;
            automaticProbeAfter=android.os.SystemClock.elapsedRealtime()+AUTOMATIC_REVISION_CHECK_MS;
            boolean same=saved!=null&&saved.revision.equals(revision);
            if(same&&saved.complete){automaticLibraryComplete=true;automaticLibraryState="COMPLETE";scheduleAutomaticWake(AUTOMATIC_REVISION_CHECK_MS);return;}
            automaticLibraryComplete=false;
            if(same&&!forced&&saved.retryAt>System.currentTimeMillis()){
                automaticLibraryState="WAITING_RETRY";scheduleAutomaticWake(saved.retryAt-System.currentTimeMillis());return;
            }
            if(same){cursor=saved.cursor;retryCursor=saved.retryPending?saved.retryCursor:null;}
            automaticLibraryState="SCANNING";
            if(!saveAutomaticCheckpoint(run,revision,cursor,false,retryCursor,0))return;
            while(run.current()){
                awaitAutomaticAdmission(run);if(!run.allowed()){automaticLibraryState="WAITING_NETWORK";return;}
                final String position=cursor;
                ContentLanguageCache.Page page=ContentLanguageDisplayHooks.withOriginalValues(()->automaticScanner.scanMaintenance(position,ContentLanguageCache.PAGE_SIZE,run::allowed));
                if(!run.current())return;
                automaticScanned.addAndGet(page.items.size());automaticLibraryState="FILLING";
                boolean retry=fillAutomaticPage(run,page);
                if(!run.current())return;
                if(retry&&retryCursor==null)retryCursor=cursor;
                if(!page.complete&&page.nextCursor.equals(cursor))throw new IOException("Automatic library cursor did not advance");
                String nextCursor=page.nextCursor;automaticPages.incrementAndGet();
                if(page.complete){
                    boolean complete=retryCursor==null;
                    if(!saveAutomaticCheckpoint(run,revision,complete?nextCursor:retryCursor,complete,null,
                            complete?0:System.currentTimeMillis()+ContentLanguageVisibleQueue.RETRY_MS))return;
                    automaticLibraryComplete=complete;automaticLibraryState=complete?"COMPLETE":"WAITING_RETRY";
                    scheduleAutomaticWake(complete?Math.max(1,automaticProbeAfter-android.os.SystemClock.elapsedRealtime()):ContentLanguageVisibleQueue.RETRY_MS);
                    ContentLanguageTrace.event("CONTENT_LIBRARY_MAINTENANCE","stage","finished","state",automaticLibraryState,
                        "count",Long.toString(automaticScanned.get()),"duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-started));return;
                }
                if(!saveAutomaticCheckpoint(run,revision,nextCursor,false,retryCursor,0))return;
                cursor=nextCursor;
                automaticLibraryState="SCANNING";
            }
        }catch(ContentLanguageHostSource.HostNotReadyException waiting){
            if(run.current()){automaticHostWaits.incrementAndGet();automaticLibraryState="WAITING_HOST";
                ContentLanguageTrace.event("CONTENT_LIBRARY_MAINTENANCE","stage","waiting","state","WAITING_HOST");}
        }catch(Exception failure){
            if(run.current()){
                automaticFailures.incrementAndGet();automaticLibraryState="FAILED";
                ContentLanguageTrace.failure("AUTOMATIC_LIBRARY",failure);
                // Failed work never moves the last completed-page cursor. If
                // checkpoint storage itself failed, its previous record remains.
                if(!revision.isEmpty())try{saveAutomaticCheckpoint(run,revision,cursor,false,retryCursor,
                    System.currentTimeMillis()+ContentLanguageVisibleQueue.RETRY_MS);}catch(IOException ignored){}
                scheduleAutomaticWake(ContentLanguageVisibleQueue.RETRY_MS);
            }
        }finally{
            run.open.set(false);if(automaticLibraryRun==run)automaticLibraryRun=null;automaticLibraryRunning=false;wakeAutomaticLibrary();
        }
    }
    private static boolean fillAutomaticPage(AutomaticLibraryRun run,ContentLanguageCache.Page page)throws Exception{
        ArrayDeque<AutomaticLibraryLane> idle=new ArrayDeque<>(Arrays.asList(automaticLibraryLanes));
        BlockingQueue<AutomaticLibraryDone> completed=new ArrayBlockingQueue<>(AUTOMATIC_LIBRARY_LANES);
        int next=0,running=0;boolean retry=false;Exception fatal=null;
        while(run.current()&&(next<page.items.size()||running!=0)){
            while(fatal==null&&next<page.items.size()&&!idle.isEmpty()&&run.current()){
                awaitAutomaticAdmission(run);if(!run.allowed())throw new ContentLanguageCache.WaitingNetworkException();
                final ContentLanguageCache.Item item=page.items.get(next++);final AutomaticLibraryLane lane=idle.removeFirst();
                running++;
                try{lane.worker.execute(()->{
                    boolean again=false;Exception failure=null;
                    try{again=fillAutomaticItem(run,lane,item);}catch(Exception problem){failure=problem;}
                    finally{completed.offer(new AutomaticLibraryDone(lane,again,failure));}
                });}catch(RejectedExecutionException busy){running--;idle.addLast(lane);throw busy;}
            }
            if(running==0)break;
            AutomaticLibraryDone done=completed.poll(250,TimeUnit.MILLISECONDS);if(done==null)continue;
            running--;idle.addLast(done.lane);retry|=done.retry;
            if(done.failure!=null&&fatal==null)fatal=done.failure;
            if(fatal!=null&&running==0)throw fatal;
        }
        return retry;
    }
    private static ContentLanguageCache.Item automaticKnownItem(ContentLanguageCache.Item item){
        if(!item.catalogId.isEmpty())return item;
        String catalog=resolveLibraryCatalog(item.resourceType,item.sourceId,item.originalTitle,item.originalArtist,item.originalAlbum);
        return catalog.isEmpty()?item:new ContentLanguageCache.Item(item.sourceId,catalog,item.storefront,item.downloaded,item.preserveOriginal,
            item.originalTitle,item.originalArtist,item.originalAlbum,item.resourceType);
    }
    private static ContentLanguageCache.Entry automaticCached(AutomaticLibraryRun run,ContentLanguageCache.Item item,boolean sourceRequired){
        synchronized(ContentLanguageRuntime.class){
            ContentLanguageCache.Entry entry=active.get(item.identityKey());
            return representativeEntry(entry,item,run.context,sourceRequired)&&entry.extra.version==ContentLanguageCache.Extra.VERSION&&!entry.extra.retryable?entry:null;
        }
    }
    private static boolean fillAutomaticItem(AutomaticLibraryRun run,AutomaticLibraryLane lane,ContentLanguageCache.Item observed)throws Exception{
        if(!run.current()||observed.preserveOriginal)return false;
        ContentLanguageCache.Item known=automaticKnownItem(observed);
        boolean cacheHit=automaticCached(run,known,true)!=null;
        if(cacheHit&&!"albums".equals(known.resourceType)){automaticCacheHits.incrementAndGet();return false;}
        awaitAutomaticAdmission(run);if(!run.allowed())throw new ContentLanguageCache.WaitingNetworkException();
        if(lane.parent!=run.context.source){lane.reader=run.context.source.forkMaintenanceReader(lane.index);lane.parent=run.context.source;}
        ContentLanguageHostSource reader=lane.reader;automaticActive.incrementAndGet();
        try{
            ContentLanguageCache.Item item;ContentLanguageCache.Result result;boolean fromCache;
            try{
                if(cacheHit){
                    // Names are already displayable. Persist the separately
                    // proved count-one relationship before completing this page.
                    ContentLanguageDisplayHooks.withOriginalValues(()->{reader.prepareMaintenanceRepresentative(known,run::allowed);return null;});
                    if(run.current())automaticCacheHits.incrementAndGet();return false;
                }
                // Scan pages carry candidates. Missing aliases acquire exactly
                // the same current native/official proof as a visible resource.
                item=ContentLanguageDisplayHooks.withOriginalValues(()->known.catalogId.isEmpty()
                    ?reader.resolveVisibleLibraryItem(known,run::allowed):reader.verifiedVisibleItem(known,run::allowed));
                if(!run.current()||item==null||item.preserveOriginal)return false;
                if("albums".equals(item.resourceType))
                    ContentLanguageDisplayHooks.withOriginalValues(()->{reader.prepareMaintenanceRepresentative(item,run::allowed);return null;});
                ContentLanguageCache.Entry cached=automaticCached(run,item,false);fromCache=cached!=null;
                if(cached!=null)result=cachedResult(cached);
                else{
                    awaitAutomaticAdmission(run);if(!run.allowed())throw new ContentLanguageCache.WaitingNetworkException();
                    automaticFetches.incrementAndGet();
                    result=ContentLanguageDisplayHooks.withOriginalValues(()->reader.fetch(item,run.context.language,false,run::allowed));
                    if(result==null)throw new IOException("Missing automatic library result");
                }
            }catch(ContentLanguageHostSource.HostNotReadyException waiting){throw waiting;}
            catch(Exception failure){
                if(!run.current())return false;
                ContentLanguageCache.Outcome outcome=reader.itemFailure(known,"METADATA",failure);
                automaticFailures.incrementAndGet();ContentLanguageTrace.failure("AUTOMATIC_LIBRARY_ITEM",failure,"resource",visibleResource(known));
                return outcome==ContentLanguageCache.Outcome.FAILED||outcome==ContentLanguageCache.Outcome.WAITING_NETWORK
                    ||outcome==ContentLanguageCache.Outcome.AUTH_REQUIRED||outcome==ContentLanguageCache.Outcome.BASELINE_UNVERIFIED;
            }
            if(!run.current())return false;
            if(result.hasDisplay()){
                ContentLanguageCache.Guard guard=t->run.current();boolean notify=false;
                synchronized(run.context.store){
                    if(!run.current())return false;
                    ContentLanguageCache.Entry existing=findVisibleEntry(run.context.store,run.job.ticket,item,result.storefront);
                    // A foreground completion wins while background HTTP is
                    // outstanding; union only the newly proved source alias.
                    if(existing!=null&&existing.acceptsItem(item)&&existing.extra.version==ContentLanguageCache.Extra.VERSION&&!existing.extra.retryable)result=cachedResult(existing);
                    ContentLanguageCache.Entry entry=run.context.store.activate(run.job,item,result,guard);
                    if(entry!=null&&guard.current(run.job.ticket)){
                        if(activateVisibleEntry(entry,guard,run.job.ticket)){automaticActivations.incrementAndGet();notify=true;}
                        if(fromCache&&(existing==null||!existing.allowsSource(item.sourceId)))automaticAliases.incrementAndGet();
                    }
                }
                if(notify)refreshViews();
            }
            return transientResult(result);
        }finally{automaticActive.decrementAndGet();}
    }

    private static final class ReadinessWake {
        final VisibleContext context;final ContentLanguageVisibleQueue.Readiness retry;
        ReadinessWake(VisibleContext context,ContentLanguageVisibleQueue.Readiness retry){this.context=context;this.retry=retry;}
    }
    /** Only completed exact HostNotReady attempts enter this timer. Both
     * speculative and rendered observations may later belong to a visible row. */
    private static void scheduleHostReadiness(VisibleContext context,ContentLanguageVisibleQueue.Readiness retry){
        synchronized(readinessGate){
            if(!context.current()){visibleQueue.discardReadiness(retry);return;}
            readinessWakes.put(retry.task.key,new ReadinessWake(context,retry));
            while(readinessWakes.size()>ContentLanguageVisibleQueue.RECENT_LIMIT)readinessWakes.remove(readinessWakes.keySet().iterator().next());
            scheduleReadinessLocked();
        }
        ContentLanguageTrace.event("CONTENT_VISIBLE_RETRY","stage","host_not_ready","resource",visibleResource(retry.task.item),
            "type",retry.task.item.resourceType,"attempt",Integer.toString(retry.attempt),
            "duration_ms",Long.toString(ContentLanguageVisibleQueue.hostRetryDelay(retry.attempt)),
            "observed",Boolean.toString(retry.task.rendered),"visual_verified","false");
    }
    /** Caller holds readinessGate. No host reflection, disk or source read. */
    private static void scheduleReadinessLocked(){
        long earliest=Long.MAX_VALUE;
        Iterator<ReadinessWake> values=readinessWakes.values().iterator();
        while(values.hasNext()){
            ReadinessWake wake=values.next();
            if(!wake.context.current()){
                visibleQueue.discardReadiness(wake.retry);values.remove();
            }else if(!visibleQueue.readinessCurrent(wake.retry))values.remove();
            else earliest=Math.min(earliest,wake.retry.until);
        }
        if(earliest==Long.MAX_VALUE){
            if(readinessTimer!=null)readinessTimer.cancel(false);
            readinessTimer=null;readinessTimerAt=-1;readinessSerial++;return;
        }
        if(readinessTimer!=null&&readinessTimerAt<=earliest)return;
        if(readinessTimer!=null)readinessTimer.cancel(false);
        readinessTimerAt=earliest;final long serial=++readinessSerial;
        readinessTimer=visibleCoordinator.schedule(()->wakeHostReadiness(serial),
            Math.max(0,earliest-android.os.SystemClock.elapsedRealtime()),TimeUnit.MILLISECONDS);
    }
    private static void wakeHostReadiness(long serial){
        int released=0;VisibleContext current=null;
        synchronized(readinessGate){
            if(serial!=readinessSerial)return;
            readinessTimer=null;readinessTimerAt=-1;
            long now=android.os.SystemClock.elapsedRealtime();
            Iterator<ReadinessWake> values=readinessWakes.values().iterator();
            while(values.hasNext()){
                ReadinessWake wake=values.next();
                if(!wake.context.current()){
                    visibleQueue.discardReadiness(wake.retry);values.remove();
                }else if(!visibleQueue.readinessCurrent(wake.retry))values.remove();
                else if(now>=wake.retry.until){
                    if(visibleQueue.releaseReadiness(wake.retry,now)){released++;current=wake.context;}
                    values.remove();
                }
            }
            scheduleReadinessLocked();
        }
        if(released>0&&current!=null&&current.current()){
            ContentLanguageTrace.event("CONTENT_VISIBLE_RETRY","stage","host_readiness_elapsed","count",Integer.toString(released),"visual_verified","false");
            // Rebind only owners that are visible now. Never notify every native
            // model, enqueue a captured Item, or reset ordinary failure cooldowns.
            ContentLanguageRenderHooks.reobserveAttached();
        }
    }
    /** Caller holds Runtime monitor, as when withdrawing preparation. */
    private static void clearHostReadiness(){
        synchronized(readinessGate){
            readinessSerial++;if(readinessTimer!=null)readinessTimer.cancel(false);
            readinessTimer=null;readinessTimerAt=-1;readinessWakes.clear();visibleQueue.clearReadiness();
        }
    }
    private static void scheduleVisibleRetry(){scheduleVisibleRetry(0);}
    private static void scheduleVisibleRetry(long notBefore){
        long epoch=policyEpoch,now=android.os.SystemClock.elapsedRealtime();
        synchronized(visibleRetryGate){
            if(epoch!=policyEpoch)return;
            long due=visibleQueue.nextRetryAt(epoch);
            if(due<0){
                visibleRetrySerial++;if(visibleRetryTimer!=null)visibleRetryTimer.cancel(false);
                visibleRetryTimer=null;visibleRetryTimerAt=-1;visibleRetryTimerEpoch=-1;return;
            }
            long at=Math.max(due,notBefore);
            if(visibleRetryTimer!=null&&visibleRetryTimerEpoch==epoch&&visibleRetryTimerAt<=at)return;
            if(visibleRetryTimer!=null)visibleRetryTimer.cancel(false);
            long serial=++visibleRetrySerial;visibleRetryTimerAt=at;visibleRetryTimerEpoch=epoch;
            visibleRetryTimer=visibleCoordinator.schedule(()->wakeVisibleRetry(serial,epoch),Math.max(0,at-now),TimeUnit.MILLISECONDS);
        }
    }
    private static void wakeVisibleRetry(long serial,long epoch){
        synchronized(visibleRetryGate){
            if(serial!=visibleRetrySerial||epoch!=visibleRetryTimerEpoch)return;
            visibleRetryTimer=null;visibleRetryTimerAt=-1;visibleRetryTimerEpoch=-1;
        }
        boolean online=false;
        try{online=resumeVisibleAfterBackoff(epoch);}
        catch(RuntimeException failure){ContentLanguageTrace.failure("VISIBLE_RETRY_WAKE",failure);}
        finally{
            // A hidden elapsed owner must not postpone another online owner's
            // real deadline. Offline/error checks keep their existing 30s floor.
            if(epoch==policyEpoch)scheduleVisibleRetry(online?0:android.os.SystemClock.elapsedRealtime()+ContentLanguageVisibleQueue.RETRY_MS);
        }
    }
    private static void clearVisibleRetry(){
        synchronized(visibleRetryGate){
            visibleRetrySerial++;if(visibleRetryTimer!=null)visibleRetryTimer.cancel(false);
            visibleRetryTimer=null;visibleRetryTimerAt=-1;visibleRetryTimerEpoch=-1;
        }
    }
    private static final class RepresentativeKey {
        final String source,title,artist,album;final long member;
        RepresentativeKey(String source,String title,String artist,String album,long member){
            this.source=source;this.title=title==null?"":title;this.artist=artist==null?"":artist;this.album=album==null?"":album;this.member=member;
        }
        @Override public int hashCode(){return Objects.hash(source,title,artist,album,member);}
        @Override public boolean equals(Object other){
            if(!(other instanceof RepresentativeKey))return false;RepresentativeKey key=(RepresentativeKey)other;
            return member==key.member&&Objects.equals(source,key.source)&&title.equals(key.title)&&artist.equals(key.artist)&&album.equals(key.album);
        }
    }
    private static final class RepresentativeDisplay {
        final VisibleContext context;final ContentLanguageHostSource.RepresentativeProof proof;final ContentLanguageVisibleQueue.Task task;
        RepresentativeDisplay(VisibleWork work,ContentLanguageHostSource.RepresentativeProof proof){this.context=work.context;this.proof=proof;this.task=work.task;}
    }
    private static RepresentativeKey representativeKey(ContentLanguageCache.Item item,long member){
        return new RepresentativeKey(item.sourceId,item.originalTitle,item.originalArtist,item.originalAlbum,member);
    }
    /** Caller holds Runtime monitor. This is entirely memory-owned evidence. */
    private static boolean representativeEntry(ContentLanguageCache.Entry entry,ContentLanguageCache.Item item,VisibleContext context,boolean sourceRequired){
        if(entry==null||item.preserveOriginal||!context.current()||conflicts.contains(item.identityKey())
                ||!context.account.equals(entry.account)||!context.language.equals(entry.language)||!entry.acceptsItem(item)
                ||(!item.storefront.isEmpty()&&!item.storefront.equals(entry.storefront))||entry.title.isEmpty()
                ||(entry.outcome!=ContentLanguageCache.Outcome.VERIFIED&&entry.outcome!=ContentLanguageCache.Outcome.SUPPORTED_RESPONSE))return false;
        if(!sourceRequired)return true;
        Map<String,ContentLanguageCache.Entry> candidates=activeSources.get(sourceKey(item.resourceType,item.sourceId));
        return entry.allowsSource(item.sourceId)&&candidates!=null&&candidates.size()==1&&candidates.get(entry.identityKey())==entry;
    }
    /** Only an exact count-one representative observation can use this map.
     * Losing either source retires it; later reauthorization needs a new proof. */
    private static RepresentativeDisplay representativeDisplay(RepresentativeKey key,String catalog){
        RepresentativeDisplay display=representatives.get(key);if(display==null)return null;
        ContentLanguageHostSource.RepresentativeProof proof=display.proof;
        ContentLanguageCache.Entry collection=active.get(proof.collection.identityKey()),song=active.get(proof.song.identityKey());
        if(!display.context.current()||!proof.current()||!representativeEntry(collection,proof.collection,display.context,true)
                ||!representativeEntry(song,proof.song,display.context,true)){
            representatives.remove(key);visibleQueue.retire(display.task);return null;
        }
        if(catalog!=null&&!catalog.isEmpty()&&!catalog.equals(proof.collection.catalogId))return null;
        return display;
    }
    private static String[] representativeValues(String type,String catalog,String sourceId,String title,String artist,String album,long member){
        if(!"albums".equals(type)||member==0||!librarySource(sourceId))return null;
        synchronized(ContentLanguageRuntime.class){
            RepresentativeDisplay display=representativeDisplay(new RepresentativeKey(sourceId,title,artist,album,member),catalog);
            if(display==null)return null;
            ContentLanguageHostSource.RepresentativeProof proof=display.proof;
            ContentLanguageCache.Entry collection=active.get(proof.collection.identityKey()),song=active.get(proof.song.identityKey());
            String[] values={song.field("title",title),collection.field("artist",artist),album};
            return display.context.current()&&proof.current()?values:null;
        }
    }
    private static void retireInvalidRepresentative(String type,String sourceId,String title,String artist,String album,long member){
        if(!"albums".equals(type)||member==0||!librarySource(sourceId))return;
        synchronized(ContentLanguageRuntime.class){representativeDisplay(new RepresentativeKey(sourceId,title,artist,album,member),null);}
    }
    private static boolean visiblePermitCurrent(long epoch){
        for(VisibleLane lane:visibleLanes){VisibleWork work=lane.running;if(work!=null&&work.context.epoch==epoch&&work.current())return true;}
        for(VisibleSupplementWork work:visibleSupplements.values())if(work.context.epoch==epoch&&work.current())return true;
        return false;
    }
    private static VisibleContext visibleContext(){
        synchronized(ContentLanguageRuntime.class){
            if(!auditedHost||language.isEmpty()||account.isEmpty()||store==null||source==null
                    ||loadedEpoch!=policyEpoch||!loadedAccount.equals(account)||!loadedLanguage.equals(language))return null;
            return new VisibleContext(policyEpoch,revision,preparationGeneration,account,language,store,source);
        }
    }
    private static boolean visibleCached(ContentLanguageCache.Item item,VisibleContext context){
        String catalog=item.catalogId;
        if(catalog.isEmpty())catalog=resolveLibraryCatalog(item.resourceType,item.sourceId,item.originalTitle,item.originalArtist,item.originalAlbum);
        if(catalog.isEmpty())return false;
        ContentLanguageCache.Entry entry=active.get(ContentLanguageCache.identityKey(item.resourceType,catalog));
        // A catalog identity permits source verification, not an alias grant.
        // A matching library entry must pass through reuseVisibleResult once
        // so the verified catalog alias is durably joined to this exact group.
        return entry!=null&&context.current()&&entry.account.equals(context.account)&&entry.language.equals(context.language)
            &&(entry.extra.version==ContentLanguageCache.Extra.VERSION&&!entry.extra.retryable||supplementPending(entry))
            &&allowsSource(entry,item.sourceId)
            &&baselineMask(entry,item.originalTitle,item.originalArtist,item.originalAlbum)==7;
    }
    /** A running supplement can suppress duplicate work, but it is not a
     * completed result and must retain its independent retry deadline. */
    private static boolean visibleComplete(ContentLanguageCache.Item item,VisibleContext context){
        String catalog=item.catalogId;
        if(catalog.isEmpty())catalog=resolveLibraryCatalog(item.resourceType,item.sourceId,item.originalTitle,item.originalArtist,item.originalAlbum);
        if(catalog.isEmpty())return false;
        ContentLanguageCache.Entry entry=active.get(ContentLanguageCache.identityKey(item.resourceType,catalog));
        return entry!=null&&context.current()&&entry.account.equals(context.account)&&entry.language.equals(context.language)
            &&entry.extra.version==ContentLanguageCache.Extra.VERSION&&!entry.extra.retryable&&allowsSource(entry,item.sourceId)
            &&baselineMask(entry,item.originalTitle,item.originalArtist,item.originalAlbum)==7;
    }
    /** Called only by verified main-thread display identities. No disk, Binder or HTTP here. */
    static void observeVisible(String type,String catalog,String sourceId,String[] raw) {
        observeVisible(type,catalog,sourceId,raw,false);
    }

    /** UI observation only: missing catalog IDs enter the same bounded memory queue. */
    static void observeVisibleLibrary(String type,String sourceId,String[] raw,boolean rendered) {
        observeVisibleLibrary(type,sourceId,raw,rendered,0);
    }
    static void observeVisibleLibrary(String type,String sourceId,String[] raw,boolean rendered,long representativeId) {
        if(!auditedHost||language.isEmpty()||account.isEmpty()||raw==null||raw.length!=3
                ||!ContentLanguageSourcePolicy.visibleLibraryAlias(type,sourceId))return;
        for(String value:raw)if(value!=null&&value.length()>4096)return;
        if(raw[0]==null||raw[0].isEmpty())return;
        long member="albums".equals(type)?representativeId:0;
        String cached=resolveLibraryCatalog(type,sourceId,raw[0],raw[1],raw[2],member);
        if(!cached.isEmpty()){observeVisible(type,cached,sourceId,raw,rendered,member);return;}
        enqueueVisible(new ContentLanguageCache.Item(sourceId,"","",false,false,raw[0],raw[1],raw[2],type),rendered,member);
    }
    /** Priority is scheduling evidence only; every resource retains the same source and identity checks. */
    static void observeVisible(String type,String catalog,String sourceId,String[] raw,boolean rendered) {
        observeVisible(type,catalog,sourceId,raw,rendered,0);
    }
    static void observeVisible(String type,String catalog,String sourceId,String[] raw,boolean rendered,long representativeId) {
        if(!auditedHost || language.isEmpty() || account.isEmpty() || raw==null || raw.length!=3
                || !ContentLanguageSourcePolicy.resourceId(type,catalog))return;
        for(String value:raw)if(value!=null && value.length()>4096)return;
        if(raw[0]==null || raw[0].isEmpty())return;
        ContentLanguageCache.Entry cached=active.get(ContentLanguageCache.identityKey(type,catalog));
        if(cached!=null && cached.account.equals(account) && cached.language.equals(language)
                && (cached.extra.version==ContentLanguageCache.Extra.VERSION && !cached.extra.retryable||supplementPending(cached))){
            if((sourceId==null || allowsSource(cached,sourceId))&&cached.originalTitle.equals(raw[0]) && cached.originalArtist.equals(raw[1]==null?"":raw[1]) && cached.originalAlbum.equals(raw[2]==null?"":raw[2])){
                if(rendered&&(cached.extra.version<ContentLanguageCache.Extra.VERSION||cached.extra.retryable))promoteVisibleSupplement(cached);
                return;
            }
        }
        long member="albums".equals(type)?representativeId:0;
        if(representativeValues(type,catalog,sourceId,raw[0],raw[1],raw[2],member)!=null)return;
        String alias=sourceId==null?"catalog:"+type+":"+catalog:sourceId;
        ContentLanguageCache.Item item=new ContentLanguageCache.Item(alias,catalog,"",false,false,
            raw[0],raw[1],raw[2],type);
        enqueueVisible(item,rendered,member);
    }
    private static String visibleResource(ContentLanguageCache.Item item) {
        return item.catalogId.isEmpty()?ContentLanguageTrace.ref("source",item.resourceType+":"+item.sourceId)
            :ContentLanguageTrace.ref("resource",item.resourceType+":"+item.catalogId);
    }
    private static void enqueueVisible(ContentLanguageCache.Item item,boolean rendered) {
        enqueueVisible(item,rendered,0);
    }
    private static void enqueueVisible(ContentLanguageCache.Item item,boolean rendered,long representativeId) {
        ContentLanguageVisibleQueue.Admission admission=visibleQueue.offer(policyEpoch,item,android.os.SystemClock.elapsedRealtime(),rendered,representativeId,
            rendered&&supplementCapacityAvailable());
        if(admission==ContentLanguageVisibleQueue.Admission.ADDED || admission==ContentLanguageVisibleQueue.Admission.PROMOTED
                || admission==ContentLanguageVisibleQueue.Admission.REPLACED){
            ContentLanguageTrace.event("CONTENT_VISIBLE_QUEUED","resource",visibleResource(item),
                "type",item.resourceType,"source",item.sourceId.startsWith("catalog:")?"catalog":"library","queued",Integer.toString(visibleQueue.size()),
                "stage",rendered?"rendered":"getter","reason",admission.name());
            scheduleVisible();
            if(!item.sourceId.startsWith("catalog:"))scheduleAutomaticLibrary(true);
        }
    }
    private static void scheduleVisible(){
        if(visibleQueue.size()==0)return;
        if(!visibleScheduled.compareAndSet(false,true))return;
        // Queue one immediate dispatcher; the current queue and running lanes
        // still form the batch snapshot. Proof publication keeps its separate
        // bounded collection window, without delaying every newly visible row.
        visibleCoordinator.execute(()->{
            visibleScheduled.set(false);dispatchVisible();
        });
    }
    private static void dispatchVisible(){
        visibleQueue.advance(policyEpoch);if(visibleQueue.size()==0)return;
        VisibleContext context=visibleContext();
        if(context==null){scheduleMaintenance();return;}
        synchronized(visibleGate){
            for(VisibleLane lane:visibleLanes){
                if(lane.running!=null||!context.current())continue;
                ContentLanguageVisibleQueue.Task task=visibleQueue.poll(context.epoch);if(task==null)break;
                VisibleWork work=new VisibleWork(lane,context,task);lane.running=work;
                lane.worker.execute(()->drainVisibleOne(work));
            }
        }
    }
    private static List<ContentLanguageCache.Item> visibleBatch(VisibleWork work,ContentLanguageCache.Item verified){
        if(!work.current()||visibleCached(verified,work.context))return Collections.emptyList();
        List<ContentLanguageCache.Item> candidates=new ArrayList<>();
        synchronized(visibleGate){
            for(VisibleLane lane:visibleLanes){
                VisibleWork other=lane.running;
                if(other!=null&&other!=work&&other.context.epoch==work.context.epoch&&other.current())
                    candidates.add(other.verifiedItem==null?other.task.item:other.verifiedItem);
            }
        }
        candidates.addAll(visibleQueue.snapshot(work.context.epoch,ContentLanguageVisibleQueue.LIMIT));
        List<ContentLanguageCache.Item> batch=new ArrayList<>();batch.add(verified);
        // Cache checks take only the independent short memory monitor, never
        // while holding the scheduling gate used by the other visible lanes.
        for(ContentLanguageCache.Item candidate:candidates)
            if(batch.size()<ContentLanguageVisibleQueue.LIMIT&&verified.resourceType.equals(candidate.resourceType)&&!visibleCached(candidate,work.context))batch.add(candidate);
        return work.current()&&!visibleCached(verified,work.context)
            ?Collections.unmodifiableList(batch):Collections.emptyList();
    }
    /** Each source is confined to one lane. Durable Store methods serialize
     * writes; a short Runtime monitor publishes each result as soon as it lands. */
    private static void drainVisibleOne(VisibleWork work){
        final VisibleContext context=work.context;final long epoch=context.epoch;
        final ContentLanguageVisibleQueue.Task task=work.task;
        boolean retryable=true,hostNotReady=false;long start=android.os.SystemClock.elapsedRealtime();
        String resource=visibleResource(task.item);
        ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","queue_wait","resource",resource,
            "type",task.item.resourceType,"duration_ms",Long.toString(task.queuedFor(start)),"queued",Integer.toString(visibleQueue.size()),
            "observed",Boolean.toString(task.rendered),"reason","VISIBLE_LANE_"+work.lane.index);
        try{
            if(!work.current())return;
            boolean representativeReady=representativeValues(task.item.resourceType,task.item.catalogId,task.item.sourceId,
                    task.item.originalTitle,task.item.originalArtist,task.item.originalAlbum,task.representativeId)!=null;
            if(visibleCached(task.item,context)||representativeReady){
                visibleState="CACHE_READY";retryable=!representativeReady&&!visibleComplete(task.item,context);refreshViews();
                ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","cache_ready","resource",resource,
                    "type",task.item.resourceType,"duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-start));return;
            }
            if(work.lane.parent!=context.source){
                // Pure construction; mutable native proof and caches remain
                // private to this lane rather than sharing a live Source.
                work.lane.reader=context.source.forkVisibleReader(work.lane.index);work.lane.parent=context.source;
            }
            final ContentLanguageHostSource reader=work.lane.reader;
            final String expectedAccount=context.account,expectedLanguage=context.language;final long expectedRevision=context.revision;
            ContentLanguageCache.Ticket ticket=new ContentLanguageCache.Ticket(expectedAccount,expectedLanguage,expectedRevision,"visible-"+UUID.randomUUID());
            ContentLanguageCache.Job visible=new ContentLanguageCache.Job(ticket,"visible",false);visible.wifiOnly=false;
            ContentLanguageCache.Guard current=t->work.current();
            if(!networkAllowed(visible)){visibleState="WAITING_NETWORK";return;}
            long stageStarted=android.os.SystemClock.elapsedRealtime();
            if(!expectedAccount.equals(reader.accountNamespace())){visibleState="ACCOUNT_CHANGED";return;}
            visibleState="VERIFYING_SOURCE";
            if("albums".equals(task.item.resourceType)&&task.representativeId!=0){
                // A persisted count-one proof needs only current native revision
                // and row checks; ordinary source verification may scan the library.
                ContentLanguageHostSource.RepresentativeProof restored=ContentLanguageDisplayHooks.withOriginalValues(()->
                    reader.restoreVisibleCollectionRepresentative(task.item,task.representativeId,1,()->current.current(ticket)&&networkAllowed(visible)));
                if(!current.current(ticket))return;
                if(validRepresentativeProof(work,restored)){
                    ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","source_verify","resource",resource,
                        "type","albums","duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-stageStarted));
                    retryable=drainRepresentative(work,reader,visible,restored,start);return;
                }
            }
            ContentLanguageCache.Item item=ContentLanguageDisplayHooks.withOriginalValues(()->task.item.catalogId.isEmpty()
                ?reader.resolveVisibleLibraryItem(task.item,()->current.current(ticket)&&networkAllowed(visible))
                :reader.verifiedVisibleItem(task.item,()->current.current(ticket)&&networkAllowed(visible)));
            if(!current.current(ticket))return;
            if(item==null&&"albums".equals(task.item.resourceType)&&task.representativeId!=0){
                ContentLanguageHostSource.RepresentativeProof proof=ContentLanguageDisplayHooks.withOriginalValues(()->
                    reader.resolveVisibleCollectionRepresentative(task.item,task.representativeId,1,()->current.current(ticket)&&networkAllowed(visible)));
                if(!current.current(ticket))return;
                if(validRepresentativeProof(work,proof)){
                    ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","source_verify","resource",resource,
                        "type","albums","duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-stageStarted));
                    retryable=drainRepresentative(work,reader,visible,proof,start);return;
                }
            }
            if(item==null){visibleState="SOURCE_PROOF_UNAVAILABLE";retryable=false;
                ContentLanguageTrace.event("CONTENT_VISIBLE_RESULT","resource",resource,"reason",visibleState,"outcome","UNMATCHED");return;}
            ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","source_verify","resource",resource,
                "type",item.resourceType,"duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-stageStarted));
            if(task.item.catalogId.isEmpty()) {
                String resolved=visibleResource(item);
                ContentLanguageTrace.event("CONTENT_VISIBLE_ALIAS","source",resource,"resource",resolved,
                    "type",item.resourceType,"stage","source_verified","identity_match","true","visual_verified","false");
                resource=resolved;
            }
            // Only the real source proof above grants this new alias. A matching
            // persisted language result must not be fetched again for each page.
            if(reuseVisibleResult(work,visible,item,current)){
                visibleState="CACHE_READY";retryable=false;return;
            }
            work.verifiedItem=item;
            // The bounded proof collector may revisit current demand while its
            // first window is open. Each call checks ownership and filters warm
            // rows outside the source's shared lock.
            java.util.function.Supplier<List<ContentLanguageCache.Item>> batch=()->visibleBatch(work,item);
            stageStarted=android.os.SystemClock.elapsedRealtime();
            ContentLanguageDisplayHooks.withOriginalValues(()->{
                reader.prefetchVisibleObserved(batch,expectedLanguage,()->current.current(ticket)&&networkAllowed(visible));return null;
            });
            if(!current.current(ticket)||!networkAllowed(visible))return;
            ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","prefetch","resource",resource,
                "type",item.resourceType,"duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-stageStarted));
            visibleState="FETCHING";visibleFetches.incrementAndGet();
            stageStarted=android.os.SystemClock.elapsedRealtime();
            ContentLanguageHostSource.VisibleFetch fetched=ContentLanguageDisplayHooks.withOriginalValues(()->reader.fetchVisible(item,expectedLanguage,false,
                ()->current.current(ticket)&&networkAllowed(visible)));
            ContentLanguageCache.Result result=fetched==null?null:fetched.result;
            if(result==null)throw new IOException("Missing visible resource result");
            if(!current.current(ticket))return;
            ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","fetch","resource",resource,
                "type",item.resourceType,"duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-stageStarted));
            if(result.hasDisplay()){
                stageStarted=android.os.SystemClock.elapsedRealtime();
                boolean notify=false;
                // The same monitor also covers bulk activation callbacks and
                // source withdrawals. A later disk alias union must never be
                // overwritten by an earlier task's delayed memory publication.
                synchronized(context.store){
                    ContentLanguageCache.Result ready=result;
                    if(fetched.pending()){
                        ContentLanguageCache.Entry previous=findVisibleEntry(context.store,ticket,item,result.storefront);
                        // PENDING owner fields cannot downgrade a valid complete
                        // or richer partial cache; Store still unions this alias.
                        if(previous!=null&&previous.acceptsItem(item))ready=cachedResult(previous);
                    }
                    ContentLanguageCache.Entry entry=context.store.activate(visible,item,ready,current);
                    if(entry!=null && current.current(ticket)){
                        if(activateVisibleEntry(entry,current,ticket))visibleActivations.incrementAndGet();notify=true;
                    }
                }
                if(notify)refreshViews();
                if(fetched.pending())submitVisibleSupplement(work,visible,item,fetched);
                ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","activate","resource",resource,
                    "type",item.resourceType,"duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-stageStarted));
            }
            visibleState=result.outcome.name();retryable=result.outcome==ContentLanguageCache.Outcome.FAILED
                || result.outcome==ContentLanguageCache.Outcome.WAITING_NETWORK || result.outcome==ContentLanguageCache.Outcome.AUTH_REQUIRED
                || result.outcome==ContentLanguageCache.Outcome.BASELINE_UNVERIFIED || result.extra.retryable;
            ContentLanguageTrace.event("CONTENT_VISIBLE_RESULT","resource",resource,"type",item.resourceType,"outcome",result.outcome.name(),
                "source",task.item.sourceId.startsWith("catalog:")?"catalog":"library","duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-start),"visual_verified","false");
        }catch(Exception failure){
            hostNotReady=failure instanceof ContentLanguageHostSource.HostNotReadyException;
            visibleState=hostNotReady?"WAITING_HOST":failure instanceof ContentLanguageCache.SpaceException?"SPACE_EXHAUSTED":"FAILED";
            if(hostNotReady){visibleHostWaits.incrementAndGet();ContentLanguageTrace.event("CONTENT_VISIBLE_WAIT","resource",resource,"state","WAITING_HOST");}
            else{visibleFailures.incrementAndGet();ContentLanguageTrace.failure("VISIBLE_RESOURCE",failure,"resource",resource,"state",visibleState);}
        }finally{
            work.open.set(false);
            if(hostNotReady)synchronized(ContentLanguageRuntime.class){
                if(context.current()){
                    ContentLanguageVisibleQueue.Readiness retry=visibleQueue.finishHostNotReady(task,android.os.SystemClock.elapsedRealtime(),context.preparation);
                    if(retry!=null)scheduleHostReadiness(context,retry);
                }else visibleQueue.abandon(task);
            }
            else visibleQueue.finish(task,android.os.SystemClock.elapsedRealtime(),retryable&&!visibleComplete(task.item,context));
            if(retryable&&!hostNotReady&&epoch==policyEpoch)try{if(!networkAllowed(false))synchronized(ContentLanguageRuntime.class){if(epoch==policyEpoch)visibleNetworkWaitEpoch=epoch;}}
            catch(RuntimeException unavailable){ContentLanguageTrace.failure("VISIBLE_NETWORK_STATE",unavailable);}
            synchronized(visibleGate){if(work.lane.running==work)work.lane.running=null;}
            scheduleVisible();scheduleVisibleRetry();wakeAutomaticLibrary();
            if(!hostNotReady&&task.retired&&epoch==policyEpoch)refreshViews();
        }
    }
    private static boolean sameObserved(ContentLanguageCache.Item a,ContentLanguageCache.Item b){
        return a!=null&&b!=null&&a.resourceType.equals(b.resourceType)&&a.catalogId.equals(b.catalogId)&&a.sourceId.equals(b.sourceId)
            &&a.originalTitle.equals(b.originalTitle)&&a.originalArtist.equals(b.originalArtist)&&a.originalAlbum.equals(b.originalAlbum);
    }
    private static boolean validRepresentativeProof(VisibleWork work,ContentLanguageHostSource.RepresentativeProof proof){
        if(proof==null||proof.collection==null||proof.song==null||!sameObserved(work.task.item,proof.observed)
                ||!work.current()||!proof.current()||proof.libraryCount!=1||proof.representativeId==0
                ||proof.representativeId!=work.task.representativeId)return false;
        ContentLanguageCache.Item observed=proof.observed,collection=proof.collection,song=proof.song;
        return "albums".equals(observed.resourceType)&&"albums".equals(collection.resourceType)&&"songs".equals(song.resourceType)
            &&!observed.preserveOriginal&&!collection.preserveOriginal&&!song.preserveOriginal
            &&ContentLanguageSourcePolicy.visibleLibraryAlias("albums",observed.sourceId)&&observed.sourceId.equals(collection.sourceId)
            &&ContentLanguageSourcePolicy.resourceId("albums",collection.catalogId)&&ContentLanguageSourcePolicy.resourceId("songs",song.catalogId)
            &&(observed.catalogId.isEmpty()||observed.catalogId.equals(collection.catalogId))
            &&song.sourceId.equals("library:"+proof.representativeId)&&!observed.originalTitle.isEmpty()
            &&!collection.originalTitle.isEmpty()&&!observed.originalTitle.equals(collection.originalTitle)
            &&observed.originalTitle.equals(song.originalTitle)&&observed.originalArtist.equals(collection.originalArtist)
            &&observed.originalAlbum.isEmpty()&&collection.originalAlbum.isEmpty();
    }
    private static ContentLanguageCache.Result cachedResult(ContentLanguageCache.Entry entry){
        return new ContentLanguageCache.Result(entry.outcome,entry.catalogId,entry.storefront,entry.language,entry.actualLanguage,
            entry.title,entry.artist,entry.album,entry.provenance,entry.resourceType,entry.displayStorefront,entry.extra);
    }
    private static boolean reuseVisibleResult(VisibleWork work,ContentLanguageCache.Job job,ContentLanguageCache.Item item,
            ContentLanguageCache.Guard guard)throws Exception {
        ContentLanguageCache.Entry cached;
        synchronized(ContentLanguageRuntime.class){
            cached=active.get(item.identityKey());
            if(!representativeEntry(cached,item,work.context,false)
                    ||cached.extra.version!=ContentLanguageCache.Extra.VERSION||cached.extra.retryable)return false;
        }
        ContentLanguageCache.Result result;
        boolean published=false;
        synchronized(work.context.store){
            if(!guard.current(job.ticket))return false;
            // Another completed request may have updated the same resource
            // while this alias waited for the writer. Adopt the current record,
            // never republish an older captured result over that newer entry.
            synchronized(ContentLanguageRuntime.class){
                cached=active.get(item.identityKey());
                if(!representativeEntry(cached,item,work.context,false)
                        ||cached.extra.version!=ContentLanguageCache.Extra.VERSION||cached.extra.retryable)return false;
            }
            result=cachedResult(cached);ContentLanguageCache.validate(job.ticket,item,result);
            ContentLanguageCache.Entry merged=work.context.store.activate(job,item,result,guard);
            if(merged!=null&&guard.current(job.ticket))published=activateVisibleEntry(merged,guard,job.ticket);
        }
        if(published){
            refreshViews();ContentLanguageTrace.event("CONTENT_VISIBLE_RESULT","resource",visibleResource(item),"type",item.resourceType,
                "source","verified_cached_alias","outcome",result.outcome.name(),"cache_hit","true","visual_verified","false");
        }
        return published;
    }
    private static boolean transientResult(ContentLanguageCache.Result result){
        return result.outcome==ContentLanguageCache.Outcome.FAILED||result.outcome==ContentLanguageCache.Outcome.WAITING_NETWORK
            ||result.outcome==ContentLanguageCache.Outcome.AUTH_REQUIRED||result.outcome==ContentLanguageCache.Outcome.BASELINE_UNVERIFIED||result.extra.retryable;
    }
    /** Source proof grants the alias; metadata still comes only from this
     * resource's independently validated complete baseline entry or fetch. */
    private static boolean prepareRepresentativePart(VisibleWork work,ContentLanguageHostSource reader,ContentLanguageCache.Job visible,
            ContentLanguageHostSource.RepresentativeProof proof,ContentLanguageCache.Item item)throws Exception{
        ContentLanguageCache.Guard guard=t->work.current()&&proof.current();
        if(!guard.current(visible.ticket))return true;
        ContentLanguageCache.Entry cached;
        synchronized(ContentLanguageRuntime.class){
            cached=active.get(item.identityKey());
            if(!representativeEntry(cached,item,work.context,false))cached=null;
            else if(representativeEntry(cached,item,work.context,true))return false;
        }
        ContentLanguageCache.Result result;
        if(cached!=null){
            result=cachedResult(cached);ContentLanguageCache.validate(visible.ticket,item,result);
        }else{
            if(!networkAllowed(visible))return true;
            visibleFetches.incrementAndGet();long started=android.os.SystemClock.elapsedRealtime();
            result=ContentLanguageDisplayHooks.withOriginalValues(()->reader.fetch(item,visible.ticket.language,false,
                ()->guard.current(visible.ticket)&&networkAllowed(visible)));
            if(result==null)throw new IOException("Missing representative resource result");
            ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","fetch","resource",visibleResource(item),
                "type",item.resourceType,"duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-started));
        }
        if(!guard.current(visible.ticket))return true;
        if(result.hasDisplay()){
            boolean notify=false;
            synchronized(work.context.store){
                ContentLanguageCache.Entry entry=work.context.store.activate(visible,item,result,guard);
                if(entry!=null&&guard.current(visible.ticket)){
                    if(activateVisibleEntry(entry,guard,visible.ticket))visibleActivations.incrementAndGet();notify=true;
                }
            }
            if(notify)refreshViews();
        }
        return cached==null&&transientResult(result);
    }
    /** No composite disk entry is ever created. Successful parts remain
     * useful independently if the other resource is unavailable or fails. */
    private static boolean drainRepresentative(VisibleWork work,ContentLanguageHostSource reader,ContentLanguageCache.Job visible,
            ContentLanguageHostSource.RepresentativeProof proof,long started)throws Exception{
        boolean retryable=false;
        for(ContentLanguageCache.Item part:new ContentLanguageCache.Item[]{proof.collection,proof.song}){
            if(!work.current()||!proof.current())return true;
            try{retryable|=prepareRepresentativePart(work,reader,visible,proof,part);}
            catch(Exception failure){
                if(!work.current()||!proof.current())return true;
                if(failure instanceof ContentLanguageHostSource.HostNotReadyException)throw failure;
                retryable=true;visibleFailures.incrementAndGet();
                ContentLanguageTrace.failure("REPRESENTATIVE_RESOURCE",failure,"resource",visibleResource(part),"type",part.resourceType);
            }
        }
        boolean published=false;ContentLanguageCache.Outcome outcome=ContentLanguageCache.Outcome.FAILED;
        synchronized(ContentLanguageRuntime.class){
            ContentLanguageCache.Entry collection=active.get(proof.collection.identityKey()),song=active.get(proof.song.identityKey());
            if(validRepresentativeProof(work,proof)&&representativeEntry(collection,proof.collection,work.context,true)
                    &&representativeEntry(song,proof.song,work.context,true)){
                RepresentativeKey key=representativeKey(proof.observed,proof.representativeId);
                RepresentativeDisplay previous=representatives.put(key,new RepresentativeDisplay(work,proof));
                if(previous!=null&&previous.task!=work.task)visibleQueue.retire(previous.task);
                while(representatives.size()>REPRESENTATIVE_LIMIT){
                    RepresentativeKey oldest=representatives.keySet().iterator().next();
                    visibleQueue.retire(representatives.remove(oldest).task);
                }
                published=true;
                outcome=collection.outcome==ContentLanguageCache.Outcome.VERIFIED&&song.outcome==ContentLanguageCache.Outcome.VERIFIED
                    ?ContentLanguageCache.Outcome.VERIFIED:ContentLanguageCache.Outcome.SUPPORTED_RESPONSE;
            }
        }
        visibleState=published?"REPRESENTATIVE_READY":"REPRESENTATIVE_PARTIAL";
        if(published){
            ContentLanguageTrace.event("CONTENT_REPRESENTATIVE_DISPLAY","stage","published","type","albums",
                "resource",visibleResource(proof.collection),"baseline_mask","6","visual_verified","false");refreshViews();
        }
        ContentLanguageTrace.event("CONTENT_VISIBLE_RESULT","resource",visibleResource(work.task.item),"type","albums",
            "outcome",outcome.name(),"reason",visibleState,"duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-started),"visual_verified","false");
        return retryable;
    }
    private static boolean activateVisibleEntry(ContentLanguageCache.Entry entry,ContentLanguageCache.Guard guard,ContentLanguageCache.Ticket ticket){
        synchronized(ContentLanguageRuntime.class){
            if(!guard.current(ticket) || !entry.account.equals(account) || !entry.language.equals(language))return false;
            if(conflicts.contains(entry.identityKey()))return false;
            ContentLanguageCache.Entry old=active.get(entry.identityKey());
            if(old!=null && !old.storefront.equals(entry.storefront)){
                conflicts.add(entry.identityKey());removeActive(entry.identityKey());
                ContentLanguageTrace.event("CONTENT_ACTIVATION_REJECTED","resource",ContentLanguageTrace.ref("resource",entry.resourceType+":"+entry.catalogId),"reason","STOREFRONT_CONFLICT");return false;
            }
            replaceActive(entry);
        }
        ContentLanguageTrace.event("CONTENT_DISPLAY_ACTIVATED","resource",ContentLanguageTrace.ref("resource",entry.resourceType+":"+entry.catalogId),
            "language",entry.language,"source","visible_resource","loaded",Integer.toString(active.size()),"visual_verified","false");
        return true;
    }
    /** Memory-only demand from an observed lyric owner; no playback or host work. */
    static void observeVisibleLyrics(ContentLanguageCache.Item item) {
        if(item==null || visibleLyricsStorageBlockedEpoch==policyEpoch || !auditedHost || !ContentLanguageLyricsHooks.enabled() || item.preserveOriginal
                || !"songs".equals(item.resourceType) || !ContentLanguageSourcePolicy.resourceId("songs",item.catalogId)
                || item.originalTitle.isEmpty())return;
        String key=ContentLanguageLyricsHooks.selectionKey();
        if(!ContentLanguageLyricsHooks.observedCurrent(item,key) || ContentLanguageLyricsHooks.hasCached(item))return;
        ContentLanguageVisibleQueue.Admission admission=visibleLyricsQueue.offer(policyEpoch,item,android.os.SystemClock.elapsedRealtime(),true);
        if(admission==ContentLanguageVisibleQueue.Admission.ADDED || admission==ContentLanguageVisibleQueue.Admission.PROMOTED
                || admission==ContentLanguageVisibleQueue.Admission.REPLACED) {
            ContentLanguageTrace.event("CONTENT_VISIBLE_LYRICS_QUEUED","resource",ContentLanguageTrace.ref("resource","songs:"+item.catalogId),
                "type","songs","queued",Integer.toString(visibleLyricsQueue.size()),"reason",admission.name());
            scheduleVisibleLyrics();
        }
    }
    private static void scheduleVisibleLyrics() {
        if(!visibleLyricsScheduled.compareAndSet(false,true))return;
        worker.schedule(()->{
            try {drainVisibleLyricsOne();}
            finally {visibleLyricsScheduled.set(false);if(visibleLyricsQueue.size()!=0)scheduleVisibleLyrics();}
        },32,TimeUnit.MILLISECONDS);
    }
    /** One requested lyric item per owner-worker turn, independent of bulk jobs. */
    private static void drainVisibleLyricsOne() {
        final long epoch=policyEpoch;
        ContentLanguageVisibleQueue.Task task=visibleLyricsQueue.poll(epoch);if(task==null)return;
        final String selected=ContentLanguageLyricsHooks.selectionKey();
        boolean retryable=true;long started=android.os.SystemClock.elapsedRealtime();
        String resource=ContentLanguageTrace.ref("resource","songs:"+task.item.catalogId);
        visibleLyricsRunningEpoch=epoch;
        try {
            if(visibleLyricsStorageBlockedEpoch==epoch || !ContentLanguageLyricsHooks.observedCurrent(task.item,selected) || !prepare() || epoch!=policyEpoch || account.isEmpty())return;
            final String expectedAccount=account;final long expectedRevision=revision;
            ContentLanguageCache.Ticket ticket=new ContentLanguageCache.Ticket(expectedAccount,jobLanguage(),expectedRevision,"visible-lyrics-"+UUID.randomUUID());
            ContentLanguageCache.Guard current=t->epoch==policyEpoch && visibleLyricsRunningEpoch==epoch && auditedHost
                && expectedRevision==revision && expectedAccount.equals(account) && ContentLanguageLyricsHooks.enabled()
                && selected.equals(ContentLanguageLyricsHooks.selectionKey()) && ContentLanguageLyricsHooks.observedCurrent(task.item,selected);
            if(!current.current(ticket))return;
            // prepare can reuse its name snapshot; lyric material has its own key.
            ContentLanguageLyricsHooks.ready(storageRoot(),expectedAccount,epoch);
            if(!current.current(ticket))return;
            if(ContentLanguageLyricsHooks.hasCached(task.item)){visibleLyricsState="CACHE_READY";retryable=false;return;}
            if(!networkAllowed(false)){visibleLyricsNetworkWaitEpoch=epoch;visibleLyricsState="WAITING_NETWORK";return;}
            if(!expectedAccount.equals(source.accountNamespace())){visibleLyricsState="ACCOUNT_CHANGED";return;}
            visibleLyricsState="VERIFYING_SOURCE";
            ContentLanguageCache.Item item=ContentLanguageDisplayHooks.withOriginalValues(()->source.verifiedVisibleItem(task.item));
            if(!current.current(ticket))return;
            if(item==null){visibleLyricsState="SOURCE_PROOF_UNAVAILABLE";retryable=false;return;}
            ContentLanguageCache.Outcome baseline=ContentLanguageDisplayHooks.withOriginalValues(()->
                source.verifyVisibleLyricsSource(item,()->current.current(ticket)&&networkAllowed(false)));
            if(!current.current(ticket))return;
            boolean preserve=baseline==ContentLanguageCache.Outcome.CUSTOM_PRESERVED || baseline==ContentLanguageCache.Outcome.UNMATCHED
                || baseline==ContentLanguageCache.Outcome.BASELINE_UNVERIFIED;
            if(baseline!=ContentLanguageCache.Outcome.VERIFIED && !preserve) {
                visibleLyricsState=baseline.name();retryable=baseline!=ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE;return;
            }
            ContentLanguageCache.Item qualified=preserve?new ContentLanguageCache.Item(item.sourceId,item.catalogId,item.storefront,item.downloaded,true,
                item.originalTitle,item.originalArtist,item.originalAlbum,item.resourceType):item;
            visibleLyricsState="FETCHING";visibleLyricsFetches.incrementAndGet();
            ContentLanguageCache.Outcome outcome=ContentLanguageDisplayHooks.withOriginalValues(()->ContentLanguageLyricsHooks.rebuild(source,qualified,false,
                networkAllowed(false),current,ticket));
            if(!current.current(ticket))return;
            if(preserve)outcome=baseline;
            visibleLyricsState=outcome==null?"NOT_REQUESTED":outcome.name();
            retryable=outcome==ContentLanguageCache.Outcome.WAITING_NETWORK || outcome==ContentLanguageCache.Outcome.AUTH_REQUIRED
                || outcome==ContentLanguageCache.Outcome.BASELINE_UNVERIFIED || outcome==ContentLanguageCache.Outcome.FAILED;
            ContentLanguageTrace.event("CONTENT_VISIBLE_LYRICS_RESULT","resource",resource,"type","songs","outcome",visibleLyricsState,
                "preserved",Boolean.toString(qualified.preserveOriginal),"duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-started),"visual_verified","false");
        } catch(Exception failure) {
            visibleLyricsState=failure instanceof ContentLanguageLyricsCache.SpaceException?"SPACE_EXHAUSTED"
                :failure instanceof ContentLanguageLyricsCache.StorageException?"PERSISTENCE_FAILED"
                :failure instanceof ContentLanguageHostSource.AuthorizationRequiredException?"AUTH_REQUIRED"
                :failure instanceof CancellationException || failure instanceof ContentLanguageLyricsCache.CancelledException?"STALE":"FAILED";
            if(failure instanceof ContentLanguageLyricsCache.SpaceException || failure instanceof ContentLanguageLyricsCache.StorageException){
                visibleLyricsStorageBlockedEpoch=epoch;retryable=false;
            }
            if("STALE".equals(visibleLyricsState))ContentLanguageTrace.event("CONTENT_VISIBLE_LYRICS_DISCARDED","resource",resource,"reason","OWNER_OR_SELECTION_CHANGED");
            else {visibleLyricsFailures.incrementAndGet();ContentLanguageTrace.failure("VISIBLE_LYRICS_RESOURCE",failure,"resource",resource,"state",visibleLyricsState);}
        } finally {
            // Release owner authority even if the optional connectivity/owner probe fails.
            visibleLyricsRunningEpoch=-1;
            visibleLyricsQueue.finish(task,android.os.SystemClock.elapsedRealtime(),retryable);
            try {
                if(retryable && epoch==policyEpoch && ContentLanguageLyricsHooks.observedCurrent(task.item,selected) && !networkAllowed(false)){
                    visibleLyricsNetworkWaitEpoch=epoch;visibleLyricsState="WAITING_NETWORK";
                }
            } catch(RuntimeException probeFailure) {
                ContentLanguageTrace.failure("VISIBLE_LYRICS_NETWORK_CHECK",probeFailure,"resource",resource);
            }
        }
    }

    /** Existing maintenance calls this after real connectivity returns. */
    private static void resumeVisibleLyricsAfterNetwork() {
        long waiting=visibleLyricsNetworkWaitEpoch;
        if(waiting<0)return;
        if(waiting!=policyEpoch || !ContentLanguageLyricsHooks.enabled()) {visibleLyricsNetworkWaitEpoch=-1;return;}
        if(!networkAllowed(false))return;
        visibleLyricsNetworkWaitEpoch=-1;
        int released=visibleLyricsQueue.retryAfterNetwork(waiting);
        ContentLanguageTrace.event("CONTENT_VISIBLE_LYRICS_NETWORK_RESUME","epoch",Long.toString(waiting),"count",Integer.toString(released));
        ContentLanguageLyricsHooks.retryObserved();
    }

    /** Re-observe current lyric owners after an online transient failure.
     * The ordinary backoff and source proof remain mandatory; saved tasks are never replayed. */
    private static void resumeVisibleLyricsAfterBackoff(long expectedEpoch) {
        if(expectedEpoch!=policyEpoch || !auditedHost || account.isEmpty()
                || !ContentLanguageLyricsHooks.enabled()
                || visibleLyricsStorageBlockedEpoch==expectedEpoch)return;
        try {
            if(!networkAllowed(false))return;
            int released=visibleLyricsQueue.retryReady(expectedEpoch,android.os.SystemClock.elapsedRealtime());
            if(released>0 && expectedEpoch==policyEpoch) {
                ContentLanguageTrace.event("CONTENT_VISIBLE_LYRICS_RETRY","stage","backoff_elapsed",
                    "epoch",Long.toString(expectedEpoch),"count",Integer.toString(released),"visual_verified","false");
                ContentLanguageLyricsHooks.retryObserved();
            }
        } catch(RuntimeException unavailable) {
            // Optional recovery must not invalidate the already published name snapshot.
            ContentLanguageTrace.failure("VISIBLE_LYRICS_RETRY_NETWORK_STATE",unavailable);
        }
    }

    private ContentLanguageRuntime() {}

    static void install(ClassLoader classLoader) {
        loader = classLoader;
        ContentLanguageHostSource.install(classLoader);
        ContentLanguageDisplayHooks.install(classLoader);
    }
    static synchronized void onConfig(Bundle state) {
        Bundle prefs = state == null ? null : state.getBundle("contentLanguages");
        if (prefs == null) return;
        String next = ContentLanguagePreferences.safe(prefs.getString("catalogLanguage", ""));
        String nextEditorial=ContentLanguagePreferences.safeEditorialStorefront(prefs.getString("editorialStorefront",""));
        long nextRevision = prefs.getLong("revision", 0);
        if (!next.equals(language) || nextRevision != revision || !nextEditorial.equals(editorialStorefront)) {
            boolean retainDisplay=next.equals(language)&&!next.isEmpty()&&!account.isEmpty()
                &&loadedEpoch==policyEpoch&&loadedAccount.equals(account)&&loadedLanguage.equals(language)
                &&activeSourceGeneration==displayEpoch;
            if (!next.equals(language)) displayEpoch++;
            language = next; editorialStorefront=nextEditorial; revision = nextRevision; policyEpoch++;
            ContentLanguageTrace.policy(revision, policyEpoch, displayEpoch, language);
            ContentLanguageTrace.event("CONTENT_CONFIG_APPLIED", "language", language, "revision", Long.toString(revision));
            permitted = false;
            if(retainDisplay){
                // An editorial/lyric revision revokes in-flight work, not the
                // already verified names for the unchanged account/language.
                preparationGeneration++;clearHostReadiness();clearVisibleRetry();
                for(RepresentativeDisplay display:representatives.values())visibleQueue.retire(display.task);
                representatives.clear();loadedEpoch=policyEpoch;
            }else clearSnapshot();
            runtimeState = next.isEmpty() ? "ORIGINAL_DISPLAY" : retainDisplay ? "READY" : "LOADING";
            final ContentLanguageCache.Job old = job;
            worker.execute(() -> {
                if (old != null && !ContentLanguageCache.terminal(old.state)) {
                    old.state = "CANCELLED"; old.reason = "POLICY_CHANGED"; saveQuietly(old);
                }
            });
            refreshViews();
        }
        scheduleMaintenance();
    }
    /** Observed host initialization is a scheduling signal, never permission to
     * bypass the account/source checks or replay a no-longer-visible item. */
    static void onHostAvailable(){
        scheduleMaintenance();scheduleAutomaticLibrary(true);
        visibleCoordinator.execute(()->{
            synchronized(ContentLanguageRuntime.class){clearHostReadiness();}
            ContentLanguageRenderHooks.reobserveAttached();
            scheduleVisible();
        });
    }
    /** Called synchronously at verified account-change boundaries, before any new display read. */
    static synchronized void invalidateAccount() {
        ContentLanguageRequestHooks.invalidateCapabilities();
        ContentLanguageLyricsHooks.invalidateAccount();
        account = ""; permitted = false; clearSnapshot(); policyEpoch++; displayEpoch++;
        runtimeState = "ACCOUNT_CHANGED";
        ContentLanguageTrace.policy(revision, policyEpoch, displayEpoch, language);
        ContentLanguageTrace.event("CONTENT_ACCOUNT_INVALIDATED", "reason", "HOST_ACCOUNT_BOUNDARY");
        scheduleMaintenance();
    }
    static void invalidateLibrary() {
        // The native reset hook needs a durable intent before the host can reset and
        // immediately die. Keep that small fsync outside the Runtime/UI monitor.
        synchronized (ContentLanguageRuntime.class) {
            ContentLanguageRequestHooks.invalidateCapabilities();
            ContentLanguageLyricsHooks.invalidateAccount();
            libraryResetPending.set(true); libraryIncarnation = "";
            account = ""; permitted = false; clearSnapshot(); policyEpoch++; displayEpoch++;
            runtimeState = "LIBRARY_RESET_PENDING";
            ContentLanguageTrace.policy(revision, policyEpoch, displayEpoch, language);
            ContentLanguageTrace.event("CONTENT_ACCOUNT_INVALIDATED", "reason", "HOST_LIBRARY_RESET");
        }
        try {
            if (HostRuntime.context == null) throw new IOException("Host context unavailable");
            ContentLanguageCache.Store.markLibraryResetPending(storageRoot());
            resetPersistenceFailed = false;
        } catch (Exception failure) {
            synchronized (ContentLanguageRuntime.class) {
                resetPersistenceFailed = true; runtimeState = "RESET_PERSIST_FAILED";
                error = failure.getClass().getSimpleName();
            }
        }
        scheduleMaintenance();
    }
    private static File storageRoot() {
        return new File(HostRuntime.context.getFilesDir(), "am-enhancer-content-language-v1");
    }
    private static final class ResetPersistenceException extends IOException {
        ResetPersistenceException() { super("Cannot persist native library reset boundary"); }
    }
    /** Caller holds the Runtime monitor. No I/O or host reflection occurs here. */
    private static void clearSnapshot() {
        preparationGeneration++;
        clearHostReadiness();clearVisibleRetry();
        for(RepresentativeDisplay display:representatives.values())visibleQueue.retire(display.task);
        representatives.clear();
        active = new ConcurrentHashMap<>(); activeSources = new HashMap<>(); activeSourceGeneration = -1; conflicts = new HashSet<>();
        loadedEpoch = -1; loadedAccount = ""; loadedLanguage = "";
        automaticLibraryComplete=false;wakeAutomaticLibrary();
    }
    private static void scheduleMaintenance() {
        maintenanceVersion.incrementAndGet();queueMaintenance();
    }
    private static void queueMaintenance() {
        if (!maintenanceQueued.compareAndSet(false, true)) return;
        preparationWorker.execute(() -> {
            final long requested=maintenanceVersion.get();
            final long startedEpoch = policyEpoch;
            try { if(prepare()){
                scheduleVisible();resumeVisibleAfterNetwork();resumeVisibleAfterBackoff(startedEpoch);
                resumeVisibleLyricsAfterNetwork();resumeVisibleLyricsAfterBackoff(startedEpoch);
                scheduleOptionalPreparation();scheduleAutomaticLibrary();
            } }
            catch (Exception failure) {
                synchronized (ContentLanguageRuntime.class) {
                    if (startedEpoch == policyEpoch) {
                        permitted = false; clearSnapshot();
                        runtimeState = failure instanceof ResetPersistenceException ? "RESET_PERSIST_FAILED"
                            : failure instanceof ContentLanguageHostSource.AuthorizationRequiredException ? "AUTH_REQUIRED" : "WAITING_HOST";
                        error = failure.getClass().getSimpleName();
                        ContentLanguageTrace.event("CONTENT_PREPARE_DEFERRED", "state", runtimeState, "cause", error, "epoch", Long.toString(startedEpoch));
                    }
                }
            } finally {
                maintenanceQueued.set(false);
                // Preserve a host-ready event even when its policy epoch did not
                // change while a failed preparation was in progress. Only a new
                // request/epoch schedules a tail; failure alone never retries.
                if (requested!=maintenanceVersion.get()||startedEpoch!=policyEpoch)queueMaintenance();
            }
        });
    }
    /** Optional work retains one source owner and cannot occupy cache recovery. */
    private static void scheduleOptionalPreparation(){
        if(!optionalPreparationQueued.compareAndSet(false,true))return;
        worker.execute(()->{
            try{
                final long epoch=policyEpoch;final String actual=account;
                if(auditedHost&&!actual.isEmpty()&&store!=null&&epoch==loadedEpoch){
                    restoreSavedJobIfNeeded(epoch,actual,jobLanguage(),revision);
                    ContentLanguageLyricsHooks.ready(storageRoot(),actual,epoch);
                    warmEditorialCapabilities();
                }
            }catch(Exception failure){ContentLanguageTrace.failure("OPTIONAL_PREPARATION",failure);}
            finally{optionalPreparationQueued.set(false);}
        });
    }
    /** Re-read current display owners, not captured tasks, when the existing host poll sees connectivity return. */
    private static void resumeVisibleAfterNetwork(){
        if(visibleNetworkWaitEpoch<0)return;
        if(visibleNetworkWaitEpoch!=policyEpoch){visibleNetworkWaitEpoch=-1;return;}
        if(!auditedHost||account.isEmpty()||!networkAllowed(false))return;
        visibleNetworkWaitEpoch=-1;int released=visibleQueue.retryAfterNetwork(policyEpoch);
        if(released>0){
            ContentLanguageTrace.event("CONTENT_VISIBLE_RETRY","stage","network_ready","count",Integer.toString(released),"visual_verified","false");
            ContentLanguageRenderHooks.reobserveAttached();
        }
        scheduleVisibleRetry();
    }
    /** The one due timer and existing config observer share the same release.
     * Each elapsed transient failure requests a new current-owner observation;
     * no captured task or hidden page is replayed. */
    private static boolean resumeVisibleAfterBackoff(long expectedEpoch){
        if(expectedEpoch!=policyEpoch||!auditedHost||account.isEmpty()||language.isEmpty())return false;
        try{if(!networkAllowed(false))return false;}
        catch(RuntimeException unavailable){
            ContentLanguageTrace.failure("VISIBLE_RETRY_NETWORK_STATE",unavailable);return false;
        }
        int released=visibleQueue.retryReady(expectedEpoch,android.os.SystemClock.elapsedRealtime());
        if(released>0&&expectedEpoch==policyEpoch){
            ContentLanguageTrace.event("CONTENT_VISIBLE_RETRY","stage","backoff_elapsed","count",Integer.toString(released),"visual_verified","false");
            ContentLanguageRenderHooks.reobserveAttached();
        }
        return true;
    }
    /** Optional capability work has its own failure boundary and never clears names. */
    private static void warmEditorialCapabilities(){
        final long epoch;final String expectedAccount,selectedRegion;
        synchronized(ContentLanguageRuntime.class){
            epoch=policyEpoch;expectedAccount=account;selectedRegion=editorialStorefront;
        }
        long started=android.os.SystemClock.elapsedRealtime();
        try{
            if(!auditedHost||source==null||expectedAccount.isEmpty()||selectedRegion.isEmpty()
                    ||!networkAllowed(false))return;
            final long capabilityEpoch=ContentLanguageRequestHooks.capabilityEpoch();
            if(editorialAttemptEpoch==epoch&&editorialAttemptCapabilityEpoch==capabilityEpoch
                    &&editorialAttemptAccount.equals(expectedAccount)&&editorialAttemptRegion.equals(selectedRegion)
                    &&editorialAttemptAt>=0&&started-editorialAttemptAt>=0&&started-editorialAttemptAt<EDITORIAL_WARM_INTERVAL_MS)return;
            editorialAttemptAt=started;editorialAttemptEpoch=epoch;editorialAttemptCapabilityEpoch=capabilityEpoch;
            editorialAttemptAccount=expectedAccount;editorialAttemptRegion=selectedRegion;
            editorialRunningEpoch=epoch;
            java.util.function.BooleanSupplier current=()->epoch==policyEpoch&&editorialRunningEpoch==epoch&&auditedHost
                &&expectedAccount.equals(account)&&selectedRegion.equals(editorialStorefront)
                &&capabilityEpoch==ContentLanguageRequestHooks.capabilityEpoch()&&networkAllowed(false);
            if(!current.getAsBoolean())return;
            boolean published=source.warmEditorialCapabilities(selectedRegion,current);
            ContentLanguageTrace.event("CONTENT_EDITORIAL_WARM","stage",published?"published":"deferred",
                "selection",selectedRegion,"epoch",Long.toString(epoch),
                "duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-started));
        }catch(Exception failure){
            ContentLanguageTrace.failure("EDITORIAL_CAPABILITY_WARM",failure,"epoch",Long.toString(epoch),
                "duration_ms",Long.toString(android.os.SystemClock.elapsedRealtime()-started));
        }finally{editorialRunningEpoch=-1;}
    }
    private static boolean prepare() throws Exception {
        // All three callers (maintenance, bulk and lyrics) share only this
        // preparation gate. It is never acquired by a display getter.
        synchronized(preparationGate){return prepareDisplay();}
    }
    private static boolean prepareDisplay() throws Exception {
        long traceStarted = System.nanoTime(); String traceStage = "CONTEXT";
        try {
        if (loader == null || HostRuntime.context == null) {
            ContentLanguageTrace.event("CONTENT_PREPARE_DEFERRED", "stage", traceStage, "reason", loader == null ? "NO_CLASSLOADER" : "NO_CONTEXT");
            return false;
        }
        final long epoch, targetRevision;
        final String targetLanguage, targetJobLanguage;
        synchronized (ContentLanguageRuntime.class) {
            epoch = policyEpoch; targetLanguage = language; targetJobLanguage = jobLanguage(); targetRevision = revision;
        }
        if (!HostApp.PACKAGE.equals(android.app.Application.getProcessName())) {
            synchronized (ContentLanguageRuntime.class) {
                auditedHost = false; permitted = false; clearSnapshot(); runtimeState = "SECONDARY_PROCESS";
                ContentLanguageTrace.event("CONTENT_PREPARE_DEFERRED", "stage", "PROCESS", "reason", "SECONDARY_PROCESS");
            }
            return false;
        }
        traceStage = "HOST_VERSION";
        String version = HostRuntime.context.getPackageManager().getPackageInfo(HostApp.PACKAGE, 0).versionName;
        boolean supportedVersion = Compatibility.isLegacy(version);
        auditedHost = supportedVersion && ContentLanguageHostSource.hasCompatibleProfile();
        if (!auditedHost) {
            synchronized (ContentLanguageRuntime.class) { permitted = false; clearSnapshot(); runtimeState = "UNSUPPORTED_HOST"; }
            ContentLanguageTrace.event("CONTENT_PREPARE_DEFERRED", "stage", traceStage, "reason",
                supportedVersion ? "UNSUPPORTED_HOST_ABI" : "UNSUPPORTED_HOST", "audited", "false");
            return false;
        }
        // Restoring Apple's original display never needs an account or a disk store.
        if (targetLanguage.isEmpty() && editorialStorefront.isEmpty() && !ContentLanguageLyricsHooks.enabled()) {
            synchronized (ContentLanguageRuntime.class) {
                if (epoch != policyEpoch) return false;
                // Original display is also a prepared snapshot. Equal configuration
                // polls must not invalidate its models again; clearSnapshot() and
                // account/policy invalidation revoke this epoch just like a disk load.
                if (epoch == loadedEpoch && loadedAccount.isEmpty() && loadedLanguage.isEmpty()) return true;
                permitted = false; clearSnapshot(); runtimeState = "ORIGINAL_DISPLAY";
                loadedEpoch = epoch;
            }
            refreshViews(); return true;
        }
        traceStage = "OPEN_MODULE_CACHE";
        if (store == null) store = new ContentLanguageCache.Store(storageRoot(), ContentLanguageCache.DEFAULT_LIMIT);
        // Initialization can fail after the store was acquired; retry source creation
        // independently instead of retaining a permanently null source.
        traceStage = "PROVENANCE_KEY";
        ContentLanguageMediaMetadataHooks.prepareProvenance(storageRoot());
        traceStage = "CREATE_HOST_SOURCE";
        if (source == null) {
            String salt = store.installationSalt(); libraryIncarnation = store.libraryIncarnation();
            source = new ContentLanguageHostSource(loader, salt, new File(storageRoot(), "inventory"),store);
        }
        if (resetPersistenceFailed) try {
            ContentLanguageCache.Store.markLibraryResetPending(storageRoot()); resetPersistenceFailed = false;
        } catch (Exception failure) { throw new ResetPersistenceException(); }
        traceStage = "CONSUME_RESET_CHECKPOINT";
        try {
            libraryIncarnation = store.consumeLibraryResetPending(); libraryResetPending.set(false);
        } catch (Exception failure) {
            libraryResetPending.set(true); libraryIncarnation = "";
            resetPersistenceFailed = true; throw new ResetPersistenceException();
        }
        traceStage = "ACCOUNT_NAMESPACE";
        final String actual = source.accountNamespace();
        ContentLanguageCache.Job abandoned = null;
        synchronized (ContentLanguageRuntime.class) {
            if (epoch != policyEpoch) return false;
            if (!actual.equals(account)) {
                displayEpoch++;
                permitted = false; clearSnapshot();
                if (job != null && !job.ticket.account.equals(actual)) { abandoned = job; job = null; }
                account = actual;
                ContentLanguageTrace.policy(revision, policyEpoch, displayEpoch, language);
                ContentLanguageTrace.event("CONTENT_ACCOUNT_READY", "reason", "NAMESPACE_CHANGED", "epoch", Long.toString(epoch));
            }
        }
        if (abandoned != null) {
            final ContentLanguageCache.Job withdrawn=abandoned;
            worker.execute(()->{
                withdrawn.state="CANCELLED";withdrawn.reason="ACCOUNT_CHANGED";
                // A newer command may already have replaced/pruned this job
                // before its owner worker reaches the deferred cancellation.
                // Saving only the still-current pointer cannot resurrect it.
                try{
                    ContentLanguageCache.Store disk=store;
                    ContentLanguageCache.Job durable=disk==null?null:disk.current();
                    if(durable!=null&&durable.ticket.jobId.equals(withdrawn.ticket.jobId))disk.save(withdrawn);
                }catch(Exception failure){ContentLanguageTrace.failure("WITHDRAWN_JOB_CHECKPOINT",failure);}
            });
        }
        // This test precedes saved-job disk reads: a warm display namespace
        // does not wait for another task's checkpoint or persistent write.
        final long expectedPreparation;
        synchronized(ContentLanguageRuntime.class){
            if(epoch==loadedEpoch&&actual.equals(loadedAccount)&&targetLanguage.equals(loadedLanguage))return true;
            expectedPreparation=preparationGeneration;
        }
        traceStage = "LOAD_DISPLAY_SNAPSHOT";
        final long restoreStarted=System.nanoTime();
        Set<String> diskConflicts = new HashSet<>();
        Map<String, ContentLanguageCache.Entry> loaded = store.load(actual, targetLanguage, diskConflicts);
        ConcurrentMap<String, ContentLanguageCache.Entry> snapshot = new ConcurrentHashMap<>(loaded);
        Map<String, Map<String, ContentLanguageCache.Entry>> sourceSnapshot = sourceIndex(loaded.values());
        // Check and publication share the same short monitor as invalidation.
        // All disk/host work above is deliberately outside this monitor.
        synchronized (ContentLanguageRuntime.class) {
            if (epoch != policyEpoch || expectedPreparation!=preparationGeneration || !actual.equals(account) || !targetLanguage.equals(language)
                    || targetRevision != revision) return false;
            lastCacheRestoreMillis=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-restoreStarted);
            active = snapshot; activeSources = sourceSnapshot; activeSourceGeneration = displayEpoch; conflicts = diskConflicts;
            loadedAccount = actual; loadedLanguage = targetLanguage; loadedEpoch = epoch;
            if (!permitted) runtimeState = job == null || !job.ticket.language.equals(targetJobLanguage)
                || job.ticket.revision != targetRevision ? "READY" : job.state;
            error = "";
        }
        ContentLanguageTrace.event("CONTENT_SNAPSHOT_LOADED", "loaded", Integer.toString(snapshot.size()), "conflicts", Integer.toString(diskConflicts.size()), "language", targetLanguage, "state", runtimeState, "duration_ms", Long.toString(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - traceStarted)));
        ContentLanguageTrace.event("CONTENT_CACHE_RESTORED","loaded",Integer.toString(snapshot.size()),
            "conflicts",Integer.toString(diskConflicts.size()),"duration_ms",Long.toString(lastCacheRestoreMillis));
        // Names become visible before unrelated lyric/editorial preparation.
        refreshViews();
        return true;
        } catch (Exception failure) {
            ContentLanguageTrace.failure(traceStage, failure, "duration_ms", Long.toString(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - traceStarted)));
            throw failure;
        }
    }
    /** Only the original owner worker restores/mutates rebuild checkpoints.
     * Their inventory validation can be slow but never gates a cached name. */
    private static void restoreSavedJobIfNeeded(long epoch,String actual,String selectedLanguage,long selectedRevision)throws Exception {
        synchronized(ContentLanguageRuntime.class){
            if(epoch!=policyEpoch||!actual.equals(account)||selectedRevision!=revision||job!=null)return;
            if(restoredJobEpoch==epoch&&actual.equals(restoredJobAccount)&&selectedLanguage.equals(restoredJobLanguage))return;
        }
        ContentLanguageCache.Job saved;boolean damaged=false;
        try{saved=store.current();}
        catch(ContentLanguageCache.InventoryCheckpointException failure){saved=null;damaged=true;}
        if(saved!=null&&saved.ticket.account.equals(actual)&&saved.ticket.language.equals(selectedLanguage)&&saved.ticket.revision==selectedRevision){
            if(!ContentLanguageCache.terminal(saved.state)&&!"INVENTORY_CHANGED".equals(saved.state)){
                saved.state="PAUSED";saved.reason="PROCESS_RESTART";store.save(saved);
            }
        }else saved=null;
        synchronized(ContentLanguageRuntime.class){
            if(epoch!=policyEpoch||!actual.equals(account)||selectedRevision!=revision||job!=null)return;
            restoredJobEpoch=epoch;restoredJobAccount=actual;restoredJobLanguage=selectedLanguage;
            if(saved!=null){
                job=saved;if(!permitted)runtimeState=saved.state;
                ContentLanguageTrace.event("CONTENT_JOB_RESTORED","job_ref",ContentLanguageTrace.ref("job",saved.ticket.jobId),
                    "scope_revision",Long.toString(saved.ticket.revision),"state",saved.state,"scanned",Integer.toString(saved.discovered),"processed",Integer.toString(saved.processed));
            }
            if(damaged){runtimeState="INVENTORY_CHANGED";error="COMMITTED_INVENTORY_MISSING";}
        }
    }
    /** All mutation callers hold the Runtime monitor; no disk or host calls here. */
    private static void replaceActive(ContentLanguageCache.Entry entry) {
        removeActive(entry.identityKey());
        active.put(entry.identityKey(), entry);
        indexSources(activeSources, entry);
    }
    private static void removeActive(String identity) {
        ContentLanguageCache.Entry previous = active.remove(identity);
        if (previous == null) return;
        for (String alias : previous.sourceIds) {
            String key = sourceKey(previous.resourceType, alias);
            Map<String, ContentLanguageCache.Entry> candidates = activeSources.get(key);
            if (candidates == null) continue;
            candidates.remove(identity);
            if (candidates.isEmpty()) activeSources.remove(key);
        }
    }
    private static Map<String, Map<String, ContentLanguageCache.Entry>> sourceIndex(Collection<ContentLanguageCache.Entry> entries) {
        Map<String, Map<String, ContentLanguageCache.Entry>> index = new HashMap<>();
        for (ContentLanguageCache.Entry entry : entries) indexSources(index, entry);
        return index;
    }
    private static void indexSources(Map<String, Map<String, ContentLanguageCache.Entry>> index, ContentLanguageCache.Entry entry) {
        for (String alias : entry.sourceIds)
            index.computeIfAbsent(sourceKey(entry.resourceType, alias), unused -> new HashMap<>()).put(entry.identityKey(), entry);
    }
    private static String sourceKey(String type, String sourceId) { return type + "\n" + sourceId; }
    private static boolean librarySource(String sourceId) {
        if (sourceId == null) return false;
        if (sourceId.startsWith("library:")) {
            try {
                long pid = Long.parseLong(sourceId.substring(8));
                return pid != 0 && sourceId.equals("library:" + pid);
            } catch (NumberFormatException ignored) { return false; }
        }
        return sourceId.startsWith("cloud:") && sourceId.length() <= 198
            && sourceId.substring(6).matches("[A-Za-z0-9][A-Za-z0-9._-]*");
    }
    /** Resolve only a missing catalog identity. Explicit malformed/conflicting
     * associations must be rejected by the model adapter before calling this.
     * A source is unique across the entire active typed namespace, not merely
     * the subset whose labels happen to match. No alias is added by this read. */
    static synchronized String resolveLibraryCatalog(String type, String sourceId, String title, String artist, String album) {
        return resolveLibraryCatalog(type,sourceId,title,artist,album,0);
    }
    static synchronized String resolveLibraryCatalog(String type,String sourceId,String title,String artist,String album,long representativeId) {
        if (!("songs".equals(type) || "albums".equals(type) || "artists".equals(type) || "playlists".equals(type))
                || !librarySource(sourceId)) return aliasResult(type, null, "INVALID_SOURCE", 0, -1);
        if (!auditedHost || language.isEmpty() || account.isEmpty() || loadedEpoch < 0 || activeSourceGeneration != displayEpoch
                || !account.equals(loadedAccount) || !language.equals(loadedLanguage))
            return aliasResult(type, null, "NAMESPACE_UNAVAILABLE", 0, -1);
        retireInvalidRepresentative(type,sourceId,title,artist,album,representativeId);
        Map<String, ContentLanguageCache.Entry> candidates = activeSources.get(sourceKey(type, sourceId));
        if (candidates == null || candidates.isEmpty()) return aliasResult(type, null, "SOURCE_NOT_CACHED", 0, -1);
        if (candidates.size() != 1) return aliasResult(type, null, "SOURCE_AMBIGUOUS", candidates.size(), -1);
        ContentLanguageCache.Entry entry = candidates.values().iterator().next();
        if (active.get(entry.identityKey()) != entry || conflicts.contains(entry.identityKey())
                || !type.equals(entry.resourceType) || !ContentLanguageSourcePolicy.resourceId(type, entry.catalogId)
                || !account.equals(entry.account) || !language.equals(entry.language) || !entry.allowsSource(sourceId))
            return aliasResult(type, entry, "SOURCE_UNAUTHORIZED", 1, -1);
        int mask = baselineMask(entry, title, artist, album);
        if(mask==6&&"albums".equals(type)&&representativeId!=0){
            RepresentativeDisplay display=representativeDisplay(new RepresentativeKey(sourceId,title,artist,album,representativeId),entry.catalogId);
            if(display!=null)return aliasResult(type,entry,"VERIFIED_REPRESENTATIVE",1,mask);
        }
        if (entry.originalTitle.isEmpty() || mask != 7) return aliasResult(type, entry, "BASELINE_MISMATCH", 1, mask);
        return aliasResult(type, entry, "UNIQUE_AUTHORIZED_SOURCE", 1, mask);
    }
    private static String aliasResult(String type, ContentLanguageCache.Entry entry, String reason, int count, int mask) {
        ContentLanguageTrace.lazy("CONTENT_DISPLAY_ALIAS", ()->new String[]{"type", type, "reason", reason, "count", Integer.toString(count),
            "resource", ContentLanguageTrace.ref("resource", entry == null ? null : entry.resourceType + ":" + entry.catalogId),
            "baseline_mask", Integer.toString(mask), "visual_verified", "false"});
        return "UNIQUE_AUTHORIZED_SOURCE".equals(reason)||"VERIFIED_REPRESENTATIVE".equals(reason) ? entry.catalogId : "";
    }
    private static int baselineMask(ContentLanguageCache.Entry entry, String title, String artist, String album) {
        return (Objects.equals(entry.originalTitle, title == null ? "" : title) ? 1 : 0)
            | (Objects.equals(entry.originalArtist, artist == null ? "" : artist) ? 2 : 0)
            | (Objects.equals(entry.originalAlbum, album == null ? "" : album) ? 4 : 0);
    }
    static long projectionGeneration() { return displayEpoch; }
    private static String jobLanguage() { return language.isEmpty() ? "lyrics-only" : language; }
    static String lookup(String catalogId, String field, String original) { return lookupResource("songs", catalogId, field, original); }
    static String lookupResource(String type, String catalogId, String field, String original) {
        return project(ContentLanguageCache.identityKey(type, catalogId), null, field, original, false);
    }
    static String lookupLibraryResource(String type, String catalogId, String sourceId, String field, String original) {
        return project(ContentLanguageCache.identityKey(type, catalogId), sourceId, field, original, true);
    }
    static String[] lookupDisplayFields(String type, String catalogId, String sourceId, String title, String artist, String album) {
        return lookupDisplayFields(type,catalogId,sourceId,title,artist,album,0);
    }
    static String[] lookupDisplayFields(String type,String catalogId,String sourceId,String title,String artist,String album,long representativeId) {
        String[] original = {title, artist, album}; long epoch = policyEpoch;
        if (catalogId == null || language.isEmpty() || account.isEmpty()) { traceLookup(catalogId == null ? null : type + ":" + catalogId, "group", "POLICY_OR_ACCOUNT_UNAVAILABLE", -1, 0); return original; }
        retireInvalidRepresentative(type,sourceId,title,artist,album,representativeId);
        String identity = ContentLanguageCache.identityKey(type, catalogId);
        ContentLanguageCache.Entry e = active.get(identity);
        if (e == null) { traceLookup(identity, "group", "CACHE_MISS", -1, 0); return original; }
        if (!account.equals(e.account) || !language.equals(e.language)) { traceLookup(identity, "group", "NAMESPACE_MISMATCH", -1, 0); return original; }
        if (sourceId != null && !allowsSource(e, sourceId)) { traceLookup(identity, "group", "SOURCE_UNAUTHORIZED", -1, 0); return original; }
        int baselineMask = baselineMask(e, title, artist, album);
        if(baselineMask==6){
            String[] represented=representativeValues(type,catalogId,sourceId,title,artist,album,representativeId);
            if(represented!=null&&epoch==policyEpoch){
                int changed=(!Objects.equals(title,represented[0])?1:0)|(!Objects.equals(artist,represented[1])?2:0);
                if(changed!=0)projectionHits.incrementAndGet();
                traceLookup(identity,"group","REPRESENTATIVE_PROJECTED",baselineMask,changed);return represented;
            }
        }
        if (e.originalTitle.isEmpty() || baselineMask != 7) { traceLookup(identity, "group", "BASELINE_MISMATCH", baselineMask, 0); return original; }
        String[] translated = {e.field("title", title), e.field("artist", artist), e.field("album", album)};
        if (epoch != policyEpoch) { traceLookup(identity, "group", "POLICY_CHANGED", baselineMask, 0); return original; }
        int changedMask = (!Objects.equals(original[0], translated[0]) ? 1 : 0) | (!Objects.equals(original[1], translated[1]) ? 2 : 0) | (!Objects.equals(original[2], translated[2]) ? 4 : 0);
        if (changedMask != 0) projectionHits.incrementAndGet();
        traceLookup(identity, "group", changedMask == 0 ? "SAME_OFFICIAL_TEXT" : "PROJECTED", baselineMask, changedMask);
        return translated;
    }
    /** Biography has its own official baseline; keep markup for the host parser. */
    static String lookupArtistBiography(String catalogId, String sourceId, String title, String artist, String album, String original) {
        long epoch = policyEpoch, generation = displayEpoch;
        if (!auditedHost || catalogId == null || language.isEmpty() || account.isEmpty()) return original;
        String identity = ContentLanguageCache.identityKey("artists", catalogId);
        Map<String, ContentLanguageCache.Entry> snapshot = active;
        ContentLanguageCache.Entry entry = snapshot.get(identity);
        if (entry == null) { traceLookup(identity, "biography", "CACHE_MISS", -1, 0); return original; }
        if (!"artists".equals(entry.resourceType) || conflicts.contains(identity)
                || !account.equals(entry.account) || !language.equals(entry.language)) {
            traceLookup(identity, "biography", "NAMESPACE_MISMATCH", -1, 0); return original;
        }
        if (sourceId != null && !allowsSource(entry, sourceId)) {
            traceLookup(identity, "biography", "SOURCE_UNAUTHORIZED", -1, 0); return original;
        }
        int mask = baselineMask(entry, title, artist, album);
        if (entry.originalTitle.isEmpty() || mask != 7) {
            traceLookup(identity, "biography", "BASELINE_MISMATCH", mask, 0); return original;
        }
        String value = entry.extra.projectBiography(original);
        if (epoch != policyEpoch || generation != displayEpoch || snapshot != active || active.get(identity) != entry
                || !account.equals(entry.account) || !language.equals(entry.language) || !auditedHost) return original;
        boolean changed = !Objects.equals(value, original);
        if (changed) projectionHits.incrementAndGet();
        traceLookup(identity, "biography", changed ? "PROJECTED" : entry.extra.biography.isEmpty()
            ? "OFFICIAL_TARGET_NOT_PRESENT" : "BIOGRAPHY_BASELINE_OR_TEXT_UNCHANGED", mask, changed ? 1 : 0);
        return value;
    }

    /** Album editorial HTML needs both the complete name group and its own
     * exact official document proof. A matching title alone grants nothing. */
    static String lookupAlbumEditorial(String catalogId,String sourceId,String title,String artist,String album,String original) {
        return lookupEditorial("albums",catalogId,sourceId,title,artist,album,original);
    }
    static String lookupPlaylistEditorial(String catalogId,String sourceId,String title,String original) {
        return lookupEditorial("playlists",catalogId,sourceId,title,"","",original);
    }
    private static String lookupEditorial(String type,String catalogId,String sourceId,String title,String artist,String album,String original) {
        long epoch=policyEpoch,generation=displayEpoch;
        if(!auditedHost||catalogId==null||language.isEmpty()||account.isEmpty())return original;
        String identity=ContentLanguageCache.identityKey(type,catalogId);
        Map<String,ContentLanguageCache.Entry> snapshot=active;
        ContentLanguageCache.Entry entry=snapshot.get(identity);
        if(entry==null){traceLookup(identity,"editorial","CACHE_MISS",-1,0);return original;}
        if(!type.equals(entry.resourceType)||conflicts.contains(identity)||!account.equals(entry.account)||!language.equals(entry.language)){
            traceLookup(identity,"editorial","NAMESPACE_MISMATCH",-1,0);return original;
        }
        if(sourceId!=null&&!allowsSource(entry,sourceId)){
            traceLookup(identity,"editorial","SOURCE_UNAUTHORIZED",-1,0);return original;
        }
        int mask=baselineMask(entry,title,artist,album);
        if(entry.originalTitle.isEmpty()||mask!=7){traceLookup(identity,"editorial","BASELINE_MISMATCH",mask,0);return original;}
        String value=entry.extra.projectEditorial(original);
        if(epoch!=policyEpoch||generation!=displayEpoch||snapshot!=active||active.get(identity)!=entry
                ||!account.equals(entry.account)||!language.equals(entry.language)||!auditedHost)return original;
        boolean changed=!Objects.equals(value,original);if(changed)projectionHits.incrementAndGet();
        traceLookup(identity,"editorial",changed?"PROJECTED":entry.extra.editorial.isEmpty()
            ?"OFFICIAL_TARGET_NOT_PRESENT":"EDITORIAL_BASELINE_OR_TEXT_UNCHANGED",mask,changed?1:0);
        return value;
    }

    static String lookupLibrary(String catalogId, String sourceId, String field, String original) {
        return lookupLibraryResource("songs", catalogId, sourceId, field, original);
    }
    private static String project(String catalogId, String sourceId, String field, String original, boolean library) {
        long epoch = policyEpoch;
        if (catalogId == null || language.isEmpty() || account.isEmpty()) { traceLookup(catalogId, field, "POLICY_OR_ACCOUNT_UNAVAILABLE", -1, 0); return original; }
        Map<String, ContentLanguageCache.Entry> snapshot = active;
        ContentLanguageCache.Entry e = snapshot.get(catalogId);
        if (e == null) { traceLookup(catalogId, field, "CACHE_MISS", -1, 0); return original; }
        if (!account.equals(e.account) || !language.equals(e.language)) { traceLookup(catalogId, field, "NAMESPACE_MISMATCH", -1, 0); return original; }
        if (library && !allowsSource(e, sourceId)) { traceLookup(catalogId, field, "SOURCE_UNAUTHORIZED", -1, 0); return original; }
        if (library && !e.acceptsOriginal(field, original)) { traceLookup(catalogId, field, "BASELINE_MISMATCH", 0, 0); return original; }
        String value = e.field(field, original);
        if (epoch != policyEpoch) { traceLookup(catalogId, field, "POLICY_CHANGED", -1, 0); return original; }
        boolean changed = !Objects.equals(value, original);
        if (changed) projectionHits.incrementAndGet();
        traceLookup(catalogId, field, changed ? "PROJECTED" : "SAME_OFFICIAL_TEXT", library ? 1 : -1, changed ? 1 : 0);
        return value;
    }
    private static void traceLookup(String identity, String field, String reason, int baselineMask, int changedMask) {
        if (language.isEmpty()) return;
        ContentLanguageTrace.lazy("CONTENT_DISPLAY_LOOKUP", ()->{
            String typed=identity==null?null:identity.indexOf(':')<0?"songs:"+identity:identity;
            return new String[]{"resource",ContentLanguageTrace.ref("resource",typed),"field",field,"reason",reason,
                "baseline_mask",Integer.toString(baselineMask),"changed_mask",Integer.toString(changedMask),"loaded",Integer.toString(active.size()),"visual_verified","false"};
        });
    }
    private static boolean allowsSource(ContentLanguageCache.Entry entry, String sourceId) {
        if (sourceId == null) return false;
        if (!sourceId.startsWith("opaque:")) return entry.allowsSource(sourceId);
        for (String alias : entry.sourceIds) if (ContentLanguageMetadataProvenance.matchesSource(sourceId, alias)) return true;
        return false;
    }
    /**
     * Read only existing atomic/volatile counters. No Runtime/Store monitor,
     * filesystem work, host reflection, network operation or task dispatch.
     * Queue sizes use their short in-memory queue lock; Store accessors below
     * are unsynchronized reads of already-maintained fields, never fsync locks.
     */
    static Bundle performanceCounters() {
        long startRevision = revision, startPolicy = policyEpoch, startDisplay = displayEpoch;
        ContentLanguageCache.Store disk = store;
        Bundle out = new Bundle();
        out.putLong("revision", startRevision); out.putLong("policy_epoch", startPolicy); out.putLong("display_epoch", startDisplay);
        out.putLong("projection_hits", projectionHits.get()); out.putLong("loaded_records", active.size());
        int running = 0; for (VisibleLane lane : visibleLanes) if (lane.running != null) running++;
        out.putLong("visible_running", running); out.putLong("visible_lanes", visibleLanes.length);
        out.putLong("visible_queued", visibleQueue.size()); out.putLong("visible_fetches", visibleFetches.get());
        out.putLong("visible_activations", visibleActivations.get()); out.putLong("visible_failures", visibleFailures.get());
        out.putLong("visible_host_waits",visibleHostWaits.get());
        out.putBoolean("auto_library_running",automaticLibraryRunning);out.putLong("auto_library_active",automaticActive.get());
        out.putLong("auto_library_scanned",automaticScanned.get());out.putLong("auto_library_pages",automaticPages.get());
        out.putLong("auto_library_fetches",automaticFetches.get());out.putLong("auto_library_cache_hits",automaticCacheHits.get());
        out.putLong("auto_library_aliases",automaticAliases.get());out.putLong("auto_library_activations",automaticActivations.get());
        out.putLong("auto_library_failures",automaticFailures.get());out.putLong("auto_library_host_waits",automaticHostWaits.get());
        out.putBoolean("auto_library_complete",automaticLibraryComplete);out.putBoolean("auto_library_waiting_host","WAITING_HOST".equals(automaticLibraryState));
        out.putBoolean("auto_library_waiting_foreground",automaticForegroundWaiters.get()!=0);
        out.putLong("visible_lyrics_queued", visibleLyricsQueue.size()); out.putLong("visible_lyrics_fetches", visibleLyricsFetches.get());
        out.putLong("visible_lyrics_failures", visibleLyricsFailures.get());
        out.putBoolean("audited", auditedHost); out.putBoolean("library_reset_pending", libraryResetPending.get());
        out.putBoolean("reset_persistence_failed", resetPersistenceFailed); out.putBoolean("runtime_error", !error.isEmpty());
        out.putBoolean("storage_available", disk != null);
        if (disk != null) {
            out.putLong("cache_bytes", disk.bytes()); out.putLong("cache_quota", disk.quota());
            out.putLong("cache_snapshot_hits",disk.snapshotHits());out.putLong("cache_snapshot_fallbacks",disk.snapshotFallbacks());
            out.putLong("cache_snapshot_builds",disk.snapshotBuilds());out.putLong("cache_restore_ms",lastCacheRestoreMillis);
            String warning = disk.maintenanceWarning(); out.putBoolean("storage_warning", warning != null && !warning.isEmpty());
        }
        Bundle sourceMetrics = ContentLanguageHostSource.diagnostics();
        String[] from = {"requests", "nameResponseCacheHits", "foregroundTransportLeases", "foregroundTransportPeak", "foregroundTransportLimit",
            "sharedTransportLeases", "sharedTransportPeak", "sharedTransportLimit",
            "visibleResourceLimit", "captures", "pages", "capabilityResponses", "inventoryValidationPages", "nativeInventoryValidations",
            "baselineProbes", "baselineIncomplete", "inventoryReclaimedDirectories",
            "sourceArchiveAssociationHits","sourceArchiveRepresentativeHits","sourceArchiveMisses","sourceArchiveRevisionRejects","sourceArchiveRowRejects",
            "sourceArchiveWrites","sourceArchiveReadFailures","sourceArchiveWriteFailures","nativeRevisionProbes"};
        String[] to = {"source_requests", "name_cache_hits", "foreground_transport_leases", "foreground_transport_peak", "foreground_transport_limit",
            "shared_transport_leases", "shared_transport_peak", "shared_transport_limit",
            "visible_resource_limit", "source_captures", "source_pages", "capability_responses", "inventory_validation_pages", "native_inventory_validations",
            "baseline_probes", "baseline_incomplete", "inventory_reclaimed_directories",
            "source_archive_association_hits","source_archive_representative_hits","source_archive_misses","source_archive_revision_rejects","source_archive_row_rejects",
            "source_archive_writes","source_archive_read_failures","source_archive_write_failures","native_revision_probes"};
        for (int i = 0; i < from.length; i++) {
            Object value = sourceMetrics.get(from[i]);
            if (value instanceof Long || value instanceof Integer) out.putLong(to[i], ((Number)value).longValue());
        }
        out.putBoolean("api_captured", sourceMetrics.getBoolean("apiCaptured"));
        out.putBoolean("account_observer_ready", sourceMetrics.getBoolean("accountObserverReady"));
        Bundle requestMetrics = ContentLanguageRequestHooks.diagnostics();
        Bundle http = requestMetrics.getBundle("http"), pool = requestMetrics.getBundle("httpPool");
        out.putBoolean("http_ready", http != null && http.getBoolean("ready"));
        out.putBoolean("http_pool_ready", pool != null && pool.getBoolean("poolReady"));
        if (http != null) {
            String[] httpFrom = {"created", "enqueued", "queued", "createdPending", "started", "completed", "active", "peak", "asyncStarted", "syncStarted", "trackingDropped", "hookErrors"};
            String[] httpTo = {"http_created", "http_enqueued", "http_queued", "http_created_pending", "http_started", "http_completed", "http_active", "http_peak", "http_async_started", "http_sync_started", "http_tracking_dropped", "http_hook_errors"};
            for (int i = 0; i < httpFrom.length; i++) {
                Object value = http.get(httpFrom[i]);
                if (value instanceof Long || value instanceof Integer) out.putLong(httpTo[i], ((Number)value).longValue());
            }
        }
        if (pool != null) {
            String[] poolFrom = {"poolSize", "clientPools", "routeCount", "routeFailures"};
            String[] poolTo = {"http_pool_size", "http_client_pools", "http_route_count", "http_route_failures"};
            for (int i = 0; i < poolFrom.length; i++) {
                Object value = pool.get(poolFrom[i]);
                if (value instanceof Long || value instanceof Integer) out.putLong(poolTo[i], ((Number)value).longValue());
            }
        }
        long endRevision = revision, endPolicy = policyEpoch, endDisplay = displayEpoch;
        out.putLong("revision_end", endRevision); out.putLong("policy_epoch_end", endPolicy); out.putLong("display_epoch_end", endDisplay);
        out.putBoolean("scope_unchanged", startRevision == endRevision && startPolicy == endPolicy && startDisplay == endDisplay && disk == store);
        return out;
    }
    static Bundle status() {
        Bundle out = new Bundle();
        out.putString("state", runtimeState); out.putString("error", error); out.putString("language", language);
        out.putLong("revision", revision); out.putLong("projectionHits", projectionHits.get());
        out.putString("injectedBuild", BuildStamp.ID);
        out.putString("traceDiagnostics", ContentLanguageTrace.snapshot());
        out.putBoolean("auditedHost", auditedHost);
        out.putBoolean("libraryResetPending", libraryResetPending.get());
        out.putBoolean("resetPersistenceFailed", resetPersistenceFailed);
        out.putBundle("requests", ContentLanguageRequestHooks.diagnostics());
        out.putBundle("source", ContentLanguageHostSource.diagnostics());
        out.putString("displayDiagnostics", ContentLanguageDisplayHooks.diagnostics());
        out.putBundle("lyrics", ContentLanguageLyricsHooks.status());
        out.putInt("visibleLyricsQueued",visibleLyricsQueue.size());out.putLong("visibleLyricsFetches",visibleLyricsFetches.get());
        out.putLong("visibleLyricsFailures",visibleLyricsFailures.get());out.putString("visibleLyricsState",visibleLyricsState);
        out.putInt("loadedRecords", active.size());
        int visibleRunning=0;for(VisibleLane lane:visibleLanes)if(lane.running!=null)visibleRunning++;
        out.putInt("visibleRunning",visibleRunning);out.putInt("visibleLanes",visibleLanes.length);
        out.putInt("visibleQueued",visibleQueue.size());out.putLong("visibleFetches",visibleFetches.get());out.putLong("visibleActivations",visibleActivations.get());out.putLong("visibleFailures",visibleFailures.get());out.putString("visibleState",visibleState);
        out.putLong("visibleHostWaits",visibleHostWaits.get());out.putString("automaticLibraryState",automaticLibraryState);
        out.putBoolean("automaticLibraryComplete",automaticLibraryComplete);out.putInt("automaticLibraryActive",automaticActive.get());
        out.putLong("automaticLibraryScanned",automaticScanned.get());out.putLong("automaticLibraryFetches",automaticFetches.get());
        out.putLong("automaticLibraryCacheHits",automaticCacheHits.get());out.putLong("automaticLibraryAliases",automaticAliases.get());
        out.putLong("automaticLibraryFailures",automaticFailures.get());out.putLong("automaticLibraryHostWaits",automaticHostWaits.get());
        ContentLanguageCache.Store disk = store;
        if (disk != null) { out.putLong("bytes", disk.bytes()); out.putLong("quota", disk.quota()); out.putString("storageWarning",disk.maintenanceWarning()); }
        ContentLanguageCache.Job j = job;
        if (j != null && j.ticket.account.equals(account) && j.ticket.language.equals(jobLanguage())) {
            out.putString("jobState", j.state); out.putString("scope", j.scope); out.putString("reason", j.reason);
            out.putBoolean("scanComplete", j.scanComplete); out.putInt("discovered", j.discovered); out.putInt("processed", j.processed);
            out.putInt("verified", j.verified); out.putInt("responses", j.responses); out.putInt("gaps", j.gaps);
            out.putInt("failed", j.failed); out.putInt("lyricFailed", j.lyricFailed);
            out.putInt("lyricProcessed", j.lyricProcessed); out.putInt("lyricAvailable", j.lyricAvailable); out.putInt("lyricGaps", j.lyricGaps);
        }
        return out;
    }
    static synchronized void command(String action, String scope, boolean force, boolean wifiOnly) {
        boolean stopping = "pause".equals(action) || "cancel".equals(action);
        if (!stopping && !"start".equals(action) && !"resume".equals(action) && !"retry".equals(action) && !"clear".equals(action))
            throw new IllegalArgumentException("Unknown language action");
        if ("start".equals(action) && !ContentLanguageSourcePolicy.validScope(scope))
            throw new IllegalArgumentException("Unknown language scope");
        if (!stopping && language.isEmpty() && !ContentLanguageLyricsHooks.enabled()) throw new IllegalStateException("请先设置语言与地区");
        final long epoch = ++policyEpoch;
        if("clear".equals(action)){
            automaticLibraryGeneration.incrementAndGet();automaticPausedEpoch=epoch;automaticLibraryComplete=false;wakeAutomaticLibrary();
        }
        ContentLanguageTrace.policy(revision, epoch, displayEpoch, language);
        ContentLanguageTrace.event("CONTENT_COMMAND_RECEIVED", "action", action, "scope", traceScope(scope), "force", Boolean.toString(force), "wifi_only", Boolean.toString(wifiOnly));
        permitted = false;
        if (stopping) {
            ContentLanguageCache.Job target = job;
            if (target != null) ContentLanguageTrace.job(target.ticket.jobId, epoch);
            runtimeState = "cancel".equals(action) ? "CANCELLING" : "PAUSING";
            worker.execute(() -> {
                try {
                    Map<String,ContentLanguageCache.Job> pending=new LinkedHashMap<>();
                    if(target!=null)pending.put(target.ticket.jobId,target);
                    if(store!=null) { ContentLanguageCache.Job durable=store.current();if(durable!=null)pending.put(durable.ticket.jobId,durable); }
                    for(ContentLanguageCache.Job stoppingJob:pending.values()) {
                        stoppingJob.state="cancel".equals(action)?"CANCELLED":"PAUSED";stoppingJob.reason="USER";
                        store.save(stoppingJob);
                        ContentLanguageTrace.event("CONTENT_JOB_STOP_SAVED", "job_ref", ContentLanguageTrace.ref("job", stoppingJob.ticket.jobId), "scope_revision", Long.toString(stoppingJob.ticket.revision), "state", stoppingJob.state);
                        if(job!=null&&job.ticket.jobId.equals(stoppingJob.ticket.jobId))job=stoppingJob;
                    }
                    synchronized(ContentLanguageRuntime.class) { if(epoch==policyEpoch)runtimeState="cancel".equals(action)?"CANCELLED":"PAUSED"; }
                }catch(Exception failure) {
                    synchronized(ContentLanguageRuntime.class) { if(epoch==policyEpoch){runtimeState="FAILED";error="STOP_CHECKPOINT_"+failure.getClass().getSimpleName();} }
                    ContentLanguageTrace.failure("STOP_CHECKPOINT", failure, "job_ref", target == null ? "none" : ContentLanguageTrace.ref("job", target.ticket.jobId), "scope_revision", Long.toString(target == null ? -1 : target.ticket.revision));
                }
            });
            return;
        }
        runtimeState = "QUEUED";
        worker.execute(() -> {
            ContentLanguageCache.Job attempted = null;
            try {
                if (!prepare()) return;
                if("resume".equals(action)||"retry".equals(action))restoreSavedJobIfNeeded(epoch,account,jobLanguage(),revision);
                final String selectedAccount, selectedLanguage;
                final long selectedRevision;
                ContentLanguageCache.Job running;
                synchronized (ContentLanguageRuntime.class) {
                    if (epoch != policyEpoch) return;
                    selectedAccount = account; selectedLanguage = jobLanguage(); selectedRevision = revision;
                    running = job;
                }
                if("clear".equals(action)) {
                    clearSelected(epoch,selectedAccount,selectedLanguage,selectedRevision);
                    return;
                }
                if ("start".equals(action)) {
                    running = store.begin(selectedAccount, selectedLanguage, selectedRevision, scope, force);
                    attempted = running;
                    running.wifiOnly = wifiOnly; store.save(running);
                } else {
                    if (running == null || !running.ticket.account.equals(selectedAccount)
                            || !running.ticket.language.equals(selectedLanguage) || running.ticket.revision != selectedRevision
                            || "CANCELLED".equals(running.state) || "INVENTORY_CHANGED".equals(running.state))
                        throw new IllegalStateException("SAVED_JOB_DOES_NOT_MATCH_SELECTION");
                    attempted = running;
                    if ("retry".equals(action)) store.resetFailures(running);
                    running.wifiOnly = wifiOnly; store.save(running);
                }
                final ContentLanguageCache.Job target = running;
                boolean superseded;
                synchronized (ContentLanguageRuntime.class) {
                    superseded = epoch != policyEpoch;
                    if (!superseded) {
                        job = target; runningEpoch = epoch; permitted = true; runtimeState = target.state;
                        ContentLanguageTrace.job(target.ticket.jobId, epoch);
                    }
                }
                if (superseded) {
                    // begin() has already durably published this new job pointer.
                    // A cancellation that raced that write must survive cold restore.
                    target.state="CANCELLED"; target.reason="SUPERSEDED_BEFORE_START"; store.save(target); return;
                }
                if("start".equals(action))source.beginInventory();
                HostRuntime.log("CONTENT_REBUILD_STARTED", "scope=" + redactedScope(target.scope) + " language=" + selectedLanguage + " build=" + BuildStamp.ID);
                new ContentLanguageCache.Runner(store, networkSource(target, epoch), t -> current(t, epoch), e -> {
                    synchronized (ContentLanguageRuntime.class) {
                        if (!current(target.ticket, epoch)) return;
                        ContentLanguageCache.Entry old = active.get(e.identityKey());
                        if (conflicts.contains(e.identityKey())) {
                            ContentLanguageTrace.event("CONTENT_ACTIVATION_REJECTED", "job_ref", ContentLanguageTrace.ref("job", target.ticket.jobId), "scope_revision", Long.toString(target.ticket.revision), "resource", ContentLanguageTrace.ref("resource", e.resourceType + ":" + e.catalogId), "reason", "EXISTING_CONFLICT"); return;
                        }
                        if (old != null && !old.storefront.equals(e.storefront)) {
                            conflicts.add(e.identityKey()); removeActive(e.identityKey());
                            ContentLanguageTrace.event("CONTENT_ACTIVATION_REJECTED", "job_ref", ContentLanguageTrace.ref("job", target.ticket.jobId), "scope_revision", Long.toString(target.ticket.revision), "resource", ContentLanguageTrace.ref("resource", e.resourceType + ":" + e.catalogId), "reason", "STOREFRONT_CONFLICT");
                        } else replaceActive(e);
                        runtimeState = "BUILDING";
                    }
                    if (active.get(e.identityKey()) == e) ContentLanguageTrace.event("CONTENT_DISPLAY_ACTIVATED", "job_ref", ContentLanguageTrace.ref("job", target.ticket.jobId), "scope_revision", Long.toString(target.ticket.revision), "resource", ContentLanguageTrace.ref("resource", e.resourceType + ":" + e.catalogId), "language", e.language, "loaded", Integer.toString(active.size()), "visual_verified", "false");
                    refreshViews();
                }).run(target);
                synchronized (ContentLanguageRuntime.class) {
                    if (target == job && epoch == policyEpoch) { runtimeState = target.state; permitted = false; }
                }
                refreshViews();
                HostRuntime.log("CONTENT_REBUILD_CHECKPOINT", "state=" + target.state + " scanned=" + target.discovered
                    + " processed=" + target.processed + " verified=" + target.verified + " response_language_unknown=" + target.responses
                    + " gaps=" + target.gaps + " host_display_acceptance_unverified=true");
                ContentLanguageTrace.event("CONTENT_JOB_CHECKPOINT", "job_ref", ContentLanguageTrace.ref("job", target.ticket.jobId), "scope_revision", Long.toString(target.ticket.revision), "state", target.state, "scanned", Integer.toString(target.discovered), "processed", Integer.toString(target.processed), "verified", Integer.toString(target.verified), "responses", Integer.toString(target.responses), "gaps", Integer.toString(target.gaps), "failed", Integer.toString(target.failed), "lyric_failed", Integer.toString(target.lyricFailed), "complete", Boolean.toString(target.scanComplete));
            } catch (Exception failure) {
                ContentLanguageCache.Job failed;
                String failedState;
                synchronized (ContentLanguageRuntime.class) {
                    if (epoch != policyEpoch) return;
                    permitted = false;
                    runtimeState = "clear".equals(action) ? "CACHE_CLEAR_PARTIAL"
                        : (failure instanceof ContentLanguageCache.SpaceException || failure instanceof ContentLanguageLyricsCache.SpaceException || failure instanceof ContentLanguageInventoryIndex.SpaceException) ? "SPACE_EXHAUSTED"
                        : failure instanceof ContentLanguageCache.InventoryCheckpointException || failure instanceof ContentLanguageInventoryIndex.ChangedException || failure instanceof ContentLanguageHostSource.InventoryChangedException ? "INVENTORY_CHANGED"
                        : failure instanceof ContentLanguageInventoryIndex.LimitException ? "INVENTORY_LIMIT"
                        : failure instanceof ResetPersistenceException ? "RESET_PERSIST_FAILED"
                        : failure instanceof ContentLanguageHostSource.AuthorizationRequiredException ? "AUTH_REQUIRED" : "FAILED";
                    error = failure.getClass().getSimpleName(); failedState = runtimeState;
                    failed = attempted != null ? attempted : job;
                    if (attempted != null) job = attempted;
                    if (failed != null) { failed.state = failedState; failed.reason = error; }
                }
                if (failed != null) saveQuietly(failed);
                HostRuntime.log("CONTENT_REBUILD_FAILED", "state=" + failedState + " cause=" + failure.getClass().getSimpleName());
                ContentLanguageTrace.failure("COMMAND_" + action.toUpperCase(Locale.ROOT), failure, "state", failedState, "job_ref", failed == null ? "none" : ContentLanguageTrace.ref("job", failed.ticket.jobId), "scope_revision", Long.toString(failed == null ? -1 : failed.ticket.revision));
            } finally { ContentLanguageTrace.flush(); }
        });
    }
    private static void clearSelected(long epoch,String selectedAccount,String selectedLanguage,long selectedRevision)throws Exception {
        synchronized(preparationGate){clearSelectedPrepared(epoch,selectedAccount,selectedLanguage,selectedRevision);}
    }
    private static void clearSelectedPrepared(long epoch,String selectedAccount,String selectedLanguage,long selectedRevision)throws Exception {
        ContentLanguageCache.Ticket ticket=new ContentLanguageCache.Ticket(selectedAccount,selectedLanguage,selectedRevision,UUID.randomUUID().toString());
        ContentLanguageCache.Guard guard=t->ticket.jobId.equals(t.jobId) && epoch==policyEpoch && selectedAccount.equals(account)
            && selectedLanguage.equals(jobLanguage()) && selectedRevision==revision;
        if(!guard.current(ticket))return;
        ContentLanguageCache.Job saved;
        try{saved=store.current();}catch(ContentLanguageCache.InventoryCheckpointException damaged){saved=null;}
        if(saved!=null&&saved.ticket.account.equals(selectedAccount)&&saved.ticket.language.equals(selectedLanguage)) {
            saved.state="CANCELLED";saved.reason="USER_CLEARED_SELECTED_CACHE";store.save(saved);
        }
        synchronized(ContentLanguageRuntime.class) {
            if(!guard.current(ticket))return;
            clearSnapshot();job=null;permitted=true;runtimeState="CLEARING_CACHE";
        }
        refreshViews();
        if(!"lyrics-only".equals(selectedLanguage)){
            if(!store.updateProofArchive(selectedAccount,AUTOMATIC_LIBRARY_PROFILE,Collections.emptyMap(),
                    Collections.singleton(ContentLanguageCache.digest("library\n"+selectedLanguage)),()->guard.current(ticket)))return;
            automaticCheckpoint=null;
        }
        store.clearSelected(ticket,guard);
        ContentLanguageLyricsHooks.clearSelected(storageRoot(),selectedAccount,epoch,guard,ticket);
        synchronized(ContentLanguageRuntime.class) {
            if(!guard.current(ticket))return;
            clearSnapshot();permitted=false;runtimeState="CACHE_CLEARED";error="";
        }
        refreshViews();
    }
    private static ContentLanguageCache.Source networkSource(ContentLanguageCache.Job running, long expectedEpoch) {
        final String traceJobRef = ContentLanguageTrace.ref("job", running.ticket.jobId);
        final String traceRevision = Long.toString(running.ticket.revision);
        return new ContentLanguageCache.Source() {
            public String accountNamespace() throws Exception { return source.accountNamespace(); }
            public ContentLanguageCache.Outcome itemFailure(ContentLanguageCache.Item item, String stage, Exception failure) throws Exception {
                // Never continue with stale identity, an invalid inventory, or an unwritable store.
                if (failure instanceof ContentLanguageHostSource.AccountChangedException
                        || failure instanceof ContentLanguageHostSource.InventoryChangedException
                        || failure instanceof ContentLanguageHostSource.AuthorizationRequiredException
                        || failure instanceof ContentLanguageHostSource.HostNotReadyException
                        || failure instanceof ContentLanguageLyricsCache.SpaceException
                        || failure instanceof ContentLanguageLyricsCache.CancelledException
                        || failure instanceof ContentLanguageLyricsCache.StorageException
                        || failure instanceof ContentLanguageInventoryIndex.SpaceException
                        || failure instanceof ContentLanguageInventoryIndex.ChangedException) throw failure;
                ContentLanguageCache.Outcome outcome = ContentLanguageCache.Source.super.itemFailure(item, stage, failure);
                ContentLanguageTrace.failure("ITEM_" + stage, failure, "job_ref", traceJobRef, "scope_revision", traceRevision,
                    "resource", ContentLanguageTrace.ref("resource", item.resourceType + ":" + item.catalogId), "outcome", outcome.name(), "action", "CONTINUE_NEXT_RESOURCE");
                return outcome;
            }
            public ContentLanguageCache.Page scan(String scope, String cursor, int limit) throws Exception {
                boolean networkRequired = ContentLanguageSourcePolicy.requiresNetworkScan(scope, cursor);
                boolean allowed = !networkRequired || networkAllowed(running);
                ContentLanguageTrace.event("CONTENT_SCAN_BEGIN", "job_ref", traceJobRef, "scope_revision", traceRevision, "scope", traceScope(scope), "cursor", ContentLanguageTrace.ref("cursor", cursor), "limit", Integer.toString(limit), "network_required", Boolean.toString(networkRequired), "network_allowed", Boolean.toString(allowed));
                if (!allowed) {
                    ContentLanguageTrace.event("CONTENT_SCAN_DEFERRED", "job_ref", traceJobRef, "scope_revision", traceRevision, "reason", "NETWORK_POLICY", "scope", traceScope(scope));
                    throw new ContentLanguageCache.WaitingNetworkException();
                }
                long started = System.nanoTime();
                try {
                    ContentLanguageCache.Page page = ContentLanguageDisplayHooks.withOriginalValues(() -> source.scan(scope, cursor, limit));
                    ContentLanguageTrace.event("CONTENT_SCAN_PAGE", "job_ref", traceJobRef, "scope_revision", traceRevision, "scope", traceScope(scope), "count", Integer.toString(page.items.size()), "complete", Boolean.toString(page.complete), "cursor", ContentLanguageTrace.ref("cursor", page.nextCursor), "duration_ms", Long.toString(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)));
                    return page;
                } catch (Exception failure) { ContentLanguageTrace.failure("SCAN_PAGE", failure, "job_ref", traceJobRef, "scope_revision", traceRevision, "scope", traceScope(scope)); throw failure; }
            }
            public boolean needsRefresh(ContentLanguageCache.Entry entry) {
                // Offline legacy names remain usable; supplemental work observes
                // the same real network policy as every other task request.
                return networkAllowed(running) && (entry==null
                    || entry.extra.version<ContentLanguageCache.Extra.VERSION || entry.extra.retryable);
            }
            public ContentLanguageCache.Result fetch(ContentLanguageCache.Item item, String tag, boolean force) throws Exception {
                String resource = ContentLanguageTrace.ref("resource", item.resourceType + ":" + item.catalogId);
                if ("lyrics-only".equals(running.ticket.language)) {
                    ContentLanguageTrace.event("CONTENT_FETCH_DEFERRED", "job_ref", traceJobRef, "scope_revision", traceRevision, "resource", resource, "reason", "METADATA_NOT_REQUESTED");
                    return ContentLanguageCache.Result.unavailable(item, tag, ContentLanguageCache.Outcome.NOT_REQUESTED);
                }
                if (!networkAllowed(running)) {
                    ContentLanguageTrace.event("CONTENT_FETCH_DEFERRED", "job_ref", traceJobRef, "scope_revision", traceRevision, "resource", resource, "reason", "NETWORK_POLICY");
                    return ContentLanguageCache.Result.unavailable(item, tag, ContentLanguageCache.Outcome.WAITING_NETWORK);
                }
                long started = System.nanoTime();
                ContentLanguageTrace.event("CONTENT_FETCH_BEGIN", "job_ref", traceJobRef, "scope_revision", traceRevision, "resource", resource, "type", item.resourceType, "language", tag, "force", Boolean.toString(force), "downloaded", Boolean.toString(item.downloaded));
                try {
                    ContentLanguageCache.Result result;
                    try {
                        result = ContentLanguageDisplayHooks.withOriginalValues(() -> source.fetch(item, tag, force,
                            () -> current(running.ticket, expectedEpoch) && networkAllowed(running)));
                    } catch (CancellationException changed) {
                        // A network-policy transition pauses this row; it is not a
                        // user cancellation and must not consume its checkpoint.
                        if (!current(running.ticket, expectedEpoch) || networkAllowed(running)) throw changed;
                        result = ContentLanguageCache.Result.unavailable(item, tag, ContentLanguageCache.Outcome.WAITING_NETWORK);
                    }
                    if (!current(running.ticket, expectedEpoch)) throw new CancellationException();
                    if (!networkAllowed(running))
                        result = ContentLanguageCache.Result.unavailable(item, tag, ContentLanguageCache.Outcome.WAITING_NETWORK);
                    ContentLanguageTrace.event("CONTENT_FETCH_RESULT", "job_ref", traceJobRef, "scope_revision", traceRevision, "resource", resource, "outcome", result.outcome.name(), "requested_language", result.requestedLanguage, "actual_language", result.actualLanguage, "duration_ms", Long.toString(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)));
                    return result;
                } catch (Exception failure) { ContentLanguageTrace.failure("FETCH_ITEM", failure, "job_ref", traceJobRef, "scope_revision", traceRevision, "resource", resource); throw failure; }
            }
            public void inventoryComplete(Set<String> presentSongSources) throws Exception {
                ContentLanguageLyricsHooks.reconcileInventory(presentSongSources,t->current(t,expectedEpoch),running.ticket);
            }
            public void validateInventory(String scope,String cursor) throws Exception {
                ContentLanguageDisplayHooks.withOriginalValues(()->{source.validateInventory(scope,cursor);return null;});
            }
            public ContentLanguageCache.Outcome afterItem(ContentLanguageCache.Item item, ContentLanguageCache.Result metadata, boolean force) throws Exception {
                try {
                // Visible readers have independent, bounded source owners;
                // the bulk worker never runs their network work inline.
                if(current(running.ticket,expectedEpoch))scheduleVisible();
                boolean baselineUnverified = metadata.outcome == ContentLanguageCache.Outcome.BASELINE_UNVERIFIED;
                ContentLanguageCache.Item lyricItem = metadata.outcome == ContentLanguageCache.Outcome.UNMATCHED
                    || metadata.outcome == ContentLanguageCache.Outcome.CUSTOM_PRESERVED
                    || baselineUnverified
                    ? new ContentLanguageCache.Item(item.sourceId, item.catalogId, item.storefront, item.downloaded, true,
                        item.originalTitle, item.originalArtist, item.originalAlbum, item.resourceType) : item;
                ContentLanguageCache.Outcome lyrics = ContentLanguageDisplayHooks.withOriginalValues(() -> ContentLanguageLyricsHooks.rebuild(source, lyricItem, force,
                    networkAllowed(running), t -> current(t, expectedEpoch), running.ticket));
                // A missing official baseline withdraws any previous lyric alias
                // immediately, but remains retryable rather than claiming custom tags.
                ContentLanguageCache.Outcome outcome = baselineUnverified && lyrics != null && "songs".equals(item.resourceType)
                    ? ContentLanguageCache.Outcome.BASELINE_UNVERIFIED : lyrics;
                ContentLanguageTrace.event("CONTENT_ITEM_LYRICS_RESULT", "job_ref", traceJobRef, "scope_revision", traceRevision, "resource", ContentLanguageTrace.ref("resource", item.resourceType + ":" + item.catalogId), "outcome", outcome == null ? "NOT_REQUESTED" : outcome.name(), "preserved", Boolean.toString(lyricItem.preserveOriginal));
                return outcome;
                } catch (Exception failure) {
                    ContentLanguageTrace.failure("AFTER_ITEM_LYRICS", failure, "job_ref", traceJobRef, "scope_revision", traceRevision,
                        "resource", ContentLanguageTrace.ref("resource", item == null ? null : item.resourceType + ":" + item.catalogId));
                    throw failure;
                } finally { scheduleVisible(); }
            }
        };
    }
    private static boolean networkAllowed(ContentLanguageCache.Job running) {
        return networkAllowed(running.wifiOnly);
    }
    private static boolean networkAllowed(boolean wifiOnly) {
        if(HostRuntime.context==null)return false;
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) HostRuntime.context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
        android.net.Network n = cm == null ? null : cm.getActiveNetwork();
        android.net.NetworkCapabilities c = n == null ? null : cm.getNetworkCapabilities(n);
        return c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            && (!wifiOnly || c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                || c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET));
    }
    private static boolean current(ContentLanguageCache.Ticket t, long expectedEpoch) {
        ContentLanguageCache.Job j = job;
        boolean valid = permitted && expectedEpoch == policyEpoch && expectedEpoch == runningEpoch
            && j != null && j.ticket.jobId.equals(t.jobId) && account.equals(t.account)
            && jobLanguage().equals(t.language) && revision == t.revision;
        if (!valid) ContentLanguageTrace.event("CONTENT_ASYNC_RESULT_REJECTED", "stage", "JOB_GUARD", "epoch", Long.toString(expectedEpoch), "job_ref", ContentLanguageTrace.ref("job", t.jobId), "scope_revision", Long.toString(t.revision),
            "reason", !permitted ? "NOT_PERMITTED" : expectedEpoch != policyEpoch ? "POLICY_CHANGED" : expectedEpoch != runningEpoch ? "RUN_CHANGED" : j == null || !j.ticket.jobId.equals(t.jobId) ? "JOB_CHANGED" : !account.equals(t.account) ? "ACCOUNT_CHANGED" : "SELECTION_CHANGED");
        return valid;
    }
    private static String traceScope(String value) { return value == null || value.isEmpty() ? "none" : value.startsWith("selected:") ? "selected" : value; }
    private static String redactedScope(String value) {
        if (value != null && value.startsWith("selected:")) { int end=value.indexOf(':',9); return end<0?"selected":value.substring(0,end)+":{resource}"; }
        return value;
    }
    private static void saveQuietly(ContentLanguageCache.Job j) {
        if (store != null) try { store.save(j); } catch (Exception failure) { error = failure.getClass().getSimpleName(); ContentLanguageTrace.failure("SAVE_JOB_CHECKPOINT", failure, "job_ref", ContentLanguageTrace.ref("job", j.ticket.jobId), "scope_revision", Long.toString(j.ticket.revision)); }
    }
    private static void refreshViews() {
        refreshVersion.incrementAndGet();
        scheduleRefresh();
    }
    private static void scheduleRefresh(){
        if(!refreshPending.compareAndSet(false,true))return;
        visibleCoordinator.execute(()->{
            long requested=refreshVersion.get();
            try{
                ContentLanguageTrace.event("CONTENT_REFRESH_REQUESTED", "loaded", Integer.toString(active.size()), "display_epoch", Long.toString(displayEpoch));
                ContentLanguageDisplayHooks.refresh();
            }finally{
                refreshPending.set(false);
                if(requested!=refreshVersion.get())scheduleRefresh();
            }
        });
    }
}
