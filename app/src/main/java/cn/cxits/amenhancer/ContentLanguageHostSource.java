package cn.cxits.amenhancer;

import java.io.IOException;
import java.io.File;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.LongSupplier;
import org.json.JSONArray;
import org.json.JSONObject;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Read-only adapter for the independently inspected 6.5.2 / 6.5.3 host ABIs.
 * Uses the existing library operation manager and existing authorized MediaApi instance.
 * Existing cache inventory uses the audited Room read transaction; no database is
 * independently opened. No cookie, token, audio or original lyric file is read here.
 */
final class ContentLanguageHostSource implements ContentLanguageCache.Source {
    private static final String LIBRARY = "com.apple.android.medialibrary.library.a";
    private static final String ACCOUNT_STORE = "com.apple.android.music.storeapi.stores.AccountStore";
    private static final String ACCOUNT = "com.apple.android.music.storeapi.model.Account";
    private static final String RANGE = "com.apple.android.medialibrary.javanative.medialibrary.query.params.SVQueryRange";
    private static final String CONTINUATION = "kotlin.coroutines.Continuation";
    private static final AtomicBoolean installed = new AtomicBoolean();
    private static final AtomicBoolean nativeReadyObserved = new AtomicBoolean();
    private static final AtomicLong accountGeneration = new AtomicLong();
    private static final AtomicLong namespaceObservedGeneration = new AtomicLong(-1);
    private static final AtomicInteger accountMutations = new AtomicInteger();
    private static final AtomicLong captures=new AtomicLong(),pages=new AtomicLong(),requests=new AtomicLong(),capabilityReads=new AtomicLong(),validationPages=new AtomicLong(),nativeValidations=new AtomicLong();
    private static final AtomicLong baselineProbes=new AtomicLong(),nameCacheHits=new AtomicLong(),baselineIncomplete=new AtomicLong(),baselineObservations=new AtomicLong(),inventoryReclaimed=new AtomicLong();
    private static final AtomicLong sourceArchiveAssociationHits=new AtomicLong(),sourceArchiveRepresentativeHits=new AtomicLong(),sourceArchiveMisses=new AtomicLong(),sourceArchiveRevisionRejects=new AtomicLong(),sourceArchiveRowRejects=new AtomicLong(),sourceArchiveWrites=new AtomicLong(),sourceArchiveReadFailures=new AtomicLong(),sourceArchiveWriteFailures=new AtomicLong(),nativeRevisionProbes=new AtomicLong();
    private static volatile String baselineState="NOT_RUN";
    private static volatile int baselineChecked,baselineTotal;
    private static final long BASELINE_BUDGET_NANOS=TimeUnit.SECONDS.toNanos(90),NAME_CACHE_TTL_NANOS=TimeUnit.MINUTES.toNanos(10);
    private static final int NAME_CACHE_ENTRIES=128,NAME_CACHE_BYTES=1024*1024;
    private static volatile Object api;
    private static volatile Profile profile;
    private static volatile boolean accountHooksReady;
    private final ClassLoader loader;
    private final String salt;
    private final SharedReads shared;
    private final boolean visibleReader;
    private final boolean maintenanceReader;
    private final Map<String,Capability> capabilities = new HashMap<>();
    private final LinkedHashMap<String,CachedNames> nameResponses=new LinkedHashMap<>(16,0.75f,true);
    private final LinkedHashMap<String,CachedFields> fieldResponses=new LinkedHashMap<>(16,0.75f,true);
    private int fieldResponseBytes;
    // One synchronous metadata fetch may read the same exact catalog body for
    // names and supplemental fields. Keep only this already observed response,
    // then release it when that fetch returns; force starts a fresh scope.
    private final ThreadLocal<RawReadReuse> rawReadReuse=new ThreadLocal<>();
    private static final int MATERIAL_BATCH_LIMIT=4;
    private static final Semaphore materialTransports=new Semaphore(ContentLanguageConcurrency.BACKGROUND_RELATED_THREADS,true);
    private static final Semaphore visibleTransports=new Semaphore(ContentLanguageConcurrency.VISIBLE_TRANSPORTS,true);
    private static final AtomicInteger foregroundLeasePeak=new AtomicInteger();
    // Visible and automatic maintenance work share one real transport budget.
    // Their worker pools remain independent; no per-resource multiplier.
    private static final Semaphore visibleMaterialTransports=visibleTransports;
    private static final Semaphore backgroundDocumentTransports=new Semaphore(ContentLanguageConcurrency.BACKGROUND_DOCUMENT_THREADS,true);
    private static final ThreadPoolExecutor materialIo=newReadExecutor(ContentLanguageConcurrency.BACKGROUND_RELATED_THREADS,ContentLanguageConcurrency.BACKGROUND_RELATED_QUEUE,"AMEnhancer-content-read");
    private static final ThreadPoolExecutor visibleMaterialIo=newReadExecutor(ContentLanguageConcurrency.RELATED_THREADS,ContentLanguageConcurrency.RELATED_QUEUE,"AMEnhancer-content-visible-read");
    private static final ThreadPoolExecutor documentIo=newReadExecutor(ContentLanguageConcurrency.BACKGROUND_DOCUMENT_THREADS,ContentLanguageConcurrency.BACKGROUND_DOCUMENT_QUEUE,"AMEnhancer-content-document");
    private static final ThreadPoolExecutor visibleDocumentIo=newReadExecutor(ContentLanguageConcurrency.DOCUMENT_THREADS,ContentLanguageConcurrency.DOCUMENT_QUEUE,"AMEnhancer-content-visible-document");
    // Eight maintenance owners may each freeze four related reads. The queue
    // also admits that full batch while completed workers are still returning.
    private static final ThreadPoolExecutor maintenanceMaterialIo=newReadExecutor(ContentLanguageConcurrency.MAINTENANCE_RELATED_THREADS,ContentLanguageConcurrency.MAINTENANCE_RELATED_QUEUE,"AMEnhancer-content-maintenance-read");
    private static final ThreadPoolExecutor maintenanceDocumentIo=newReadExecutor(ContentLanguageConcurrency.MAINTENANCE_DOCUMENT_THREADS,ContentLanguageConcurrency.MAINTENANCE_DOCUMENT_QUEUE,"AMEnhancer-content-maintenance-document");
    private final ThreadLocal<MaterialRead> materialRead=new ThreadLocal<>();
    private final ThreadLocal<java.util.function.BooleanSupplier> materialAllowed=new ThreadLocal<>();
    private final ThreadLocal<Long> materialPreparation=new ThreadLocal<>();
    private final ThreadLocal<MemoScope> materialScope=new ThreadLocal<>();
    private static ThreadPoolExecutor newReadExecutor(int threads,int capacity,String name) {
        // A Future may be done while its retained worker is still returning.
        // Admit each owner's frozen batch in that handover window. Visible
        // materials have their own bounded pool so bulk HTTP cannot occupy it.
        ThreadPoolExecutor executor=new ThreadPoolExecutor(threads,threads,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(capacity),r->{
            Thread thread=new Thread(r,name);thread.setDaemon(true);return thread;
        },new ThreadPoolExecutor.AbortPolicy());
        executor.allowCoreThreadTimeOut(true);return executor;
    }
    private static final class ReadAdmissionException extends IOException {
        ReadAdmissionException(String message){super(message);}
    }
    /** Only a maintenance owner waits here. No source map, Store or UI lock is
     * held, and expiry/withdrawal is checked while the bounded queue is full. */
    private void executeRead(ThreadPoolExecutor executor,FutureTask<?> task,MaterialPermit permit,long deadline)throws Exception {
        permit.check();
        try{executor.execute(task);return;}
        catch(RejectedExecutionException full){if(!maintenanceReader)throw full;}
        // A rejected live pool already has all workers running. offer wakes as
        // soon as one queue slot opens; the 100 ms bound is only a guard check.
        while(true){
            permit.check();
            if(executor.isShutdown())throw new ReadAdmissionException("Maintenance reader unavailable");
            long remaining=deadline-System.nanoTime();
            if(remaining<=0)throw new ReadAdmissionException("Maintenance read admission timed out");
            if(!executor.getQueue().offer(task,Math.min(remaining,TimeUnit.MILLISECONDS.toNanos(100)),TimeUnit.NANOSECONDS))continue;
            try{
                permit.check();
                if(executor.isShutdown()&&executor.remove(task))throw new ReadAdmissionException("Maintenance reader unavailable");
                return;
            }catch(Exception failure){task.cancel(false);executor.remove(task);throw failure;}
        }
    }
    /** Frozen read authority. Mutable source/cache/native state stays on the caller's owner worker. */
    private final class MaterialPermit {
        final String account;final long generation,policy,capability,preparation;
        final Object client;final Profile profile;final java.util.function.BooleanSupplier allowed;
        final boolean force;
        final AtomicBoolean open=new AtomicBoolean(true);
        final AtomicReference<Exception> terminal=new AtomicReference<>();final AtomicInteger issued=new AtomicInteger();
        MaterialPermit(String account,long generation,long policy)throws Exception {
            this.account=account;this.generation=generation;this.policy=policy;this.capability=ContentLanguageRequestHooks.capabilityEpoch();this.preparation=readPreparation();
            client=requireApi();profile=requireProfile();java.util.function.BooleanSupplier guard=materialAllowed.get();allowed=guard==null?()->true:guard;
            RawReadReuse reuse=rawReadReuse.get();force=reuse!=null&&reuse.force;
            check();
        }
        void check()throws Exception {
            Exception failure=terminal.get();if(failure!=null)throw failure;
            if(!open.get()||!allowed.getAsBoolean()||capability!=ContentLanguageRequestHooks.capabilityEpoch()
                    ||preparation!=ContentLanguageRuntime.sourcePreparationGeneration())throw new CancellationException();
            checkCurrent(account,generation,policy);
            if(client!=requireApi()||profile!=requireProfile())throw new HostNotReadyException();
        }
    }
    /** A cancelled waiter is not proof its host HTTP request completed. Release only on actual completion. */
    private final class MaterialRead {
        final MaterialPermit permit;final Semaphore transports;final boolean countRequest;
        final AtomicBoolean leased=new AtomicBoolean();int reads;
        MaterialRead(MaterialPermit permit){this(permit,visibleReader||maintenanceReader?visibleMaterialTransports:materialTransports,true);}
        MaterialRead(MaterialPermit permit,Semaphore transports,boolean countRequest){this.permit=permit;this.transports=transports;this.countRequest=countRequest;}
        void start()throws Exception {
            permit.check();long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
            while(!transports.tryAcquire(100,TimeUnit.MILLISECONDS)){
                permit.check();if(System.nanoTime()>=deadline)throw new TimeoutException("Official material read capacity timed out");
            }
            leased.set(true);
            if(transports==visibleTransports){
                int active=ContentLanguageConcurrency.VISIBLE_TRANSPORTS-visibleTransports.availablePermits(),previous;
                do{previous=foregroundLeasePeak.get();if(active<=previous)break;}
                while(!foregroundLeasePeak.compareAndSet(previous,active));
                if(active>previous)ContentLanguageTrace.event("CONTENT_NETWORK_CONCURRENCY","stage","peak",
                    "source","shared_transport","count",Integer.toString(active),
                    "limit",Integer.toString(ContentLanguageConcurrency.VISIBLE_TRANSPORTS),"visual_verified","false");
            }
            try{permit.check();}catch(Exception failure){completed();throw failure;}
            reads++;permit.issued.incrementAndGet();if(countRequest)requests.incrementAndGet();
        }
        void completed(){if(leased.compareAndSet(true,false))transports.release();}
    }
    private static final class MaterialResult {
        final ContentLanguageFieldResolver.Resource value;final Exception failure;final int reads;final CachedFields cached;
        MaterialResult(ContentLanguageFieldResolver.Resource value,Exception failure,int reads){this.value=value;this.failure=failure;this.reads=reads;cached=null;}
        MaterialResult(CachedFields cached,int reads){this.value=cached.resource;this.failure=null;this.reads=reads;this.cached=cached;}
        ContentLanguageFieldResolver.Resource get()throws Exception{if(failure!=null)throw failure;return value;}
    }
    private interface DocumentRead<T> { T read(ContentLanguageHostSource source)throws Exception; }
    private static final class DocumentReply<T> {
        final T value;final Map<String,String> raw;final Map<String,Capability> capabilities;final int reads,hits;
        DocumentReply(T value,RawReadReuse reuse,Map<String,Capability> capabilities){this.value=value;raw=new LinkedHashMap<>(reuse.responses);
            this.capabilities=new HashMap<>(capabilities);reads=reuse.reads;hits=reuse.hits;}
    }
    /** Independent official documents use an isolated source, never this owner's
     * mutable maps. Authority is frozen before dispatch. No native query or disk
     * operation is passed here; returned raw reuse lives only for this fetch. */
    private final class DocumentTask<T> implements AutoCloseable {
        final MaterialPermit permit;final Future<DocumentReply<T>> future;final ThreadPoolExecutor executor;
        final long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
        DocumentTask(String account,long generation,long policy,DocumentRead<T> read)throws Exception {
            permit=new MaterialPermit(account,generation,policy);executor=visibleReader?visibleDocumentIo:maintenanceReader?maintenanceDocumentIo:documentIo;
            MemoScope scope=new MemoScope(permit.client,permit.profile,permit.generation,permit.policy,permit.capability,permit.preparation);
            RawReadReuse parent=rawReadReuse.get();Map<String,String> seed=parent==null?Collections.emptyMap():new LinkedHashMap<>(parent.responses);
            // The owner may retain valid capabilities across an inventory-only
            // reset while the shared document memo is empty. Copy immutable
            // entries before dispatch; each read still checks its scope and TTL.
            Map<String,Capability> capabilitySeed=new HashMap<>();
            // Unused entries from an older policy/preparation may remain on the
            // owner. Do not let optional stale cache material revoke this new
            // document at the strict result-merge check below.
            for(Map.Entry<String,Capability> entry:capabilities.entrySet())
                if(entry.getValue().scope.current())capabilitySeed.put(entry.getKey(),entry.getValue());
            FutureTask<DocumentReply<T>> task=new FutureTask<>(()->{
                ContentLanguageHostSource isolated=new ContentLanguageHostSource(loader,salt,null,monotonicNanos,shared,visibleReader,maintenanceReader);
                isolated.capabilities.putAll(capabilitySeed);
                RawReadReuse reuse=new RawReadReuse(permit.force);for(Map.Entry<String,String> entry:seed.entrySet())reuse.put(entry.getKey(),entry.getValue());
                isolated.rawReadReuse.set(reuse);isolated.materialPreparation.set(permit.preparation);isolated.materialScope.set(scope);
                isolated.materialAllowed.set(()->permit.open.get()&&permit.allowed.getAsBoolean());
                isolated.materialRead.set(new MaterialRead(permit,visibleReader||maintenanceReader?visibleTransports:backgroundDocumentTransports,false));
                try {permit.check();T result=read.read(isolated);permit.check();scope.check();return new DocumentReply<>(result,reuse,isolated.capabilities);}
                finally {isolated.materialRead.remove();isolated.materialAllowed.remove();isolated.materialScope.remove();isolated.materialPreparation.remove();isolated.rawReadReuse.remove();reuse.responses.clear();}
            });future=task;
            try{executeRead(executor,task,permit,deadline);}
            catch(RejectedExecutionException saturated){permit.open.set(false);task.cancel(false);throw new IOException("Official document capacity unavailable",saturated);}
            catch(Exception failure){permit.open.set(false);task.cancel(false);executor.remove(task);throw failure;}
        }
        T get()throws Exception {
            while(true){
                permit.check();if(!future.isDone()&&System.nanoTime()>=deadline)throw new TimeoutException("Official document timed out");
                try {
                    DocumentReply<T> reply=future.get(100,TimeUnit.MILLISECONDS);permit.check();
                    // Keep successfully read immutable capability documents on
                    // this owner too. An inventory-only reset historically keeps
                    // capabilities; isolating a target read must not lose them.
                    for(Map.Entry<String,Capability> entry:reply.capabilities.entrySet()){
                        entry.getValue().scope.check();Capability old=capabilities.get(entry.getKey());
                        if(old==null||!old.scope.current()||old.created<=entry.getValue().created){
                            if(capabilities.size()>=8&&!capabilities.containsKey(entry.getKey()))capabilities.clear();
                            capabilities.put(entry.getKey(),entry.getValue());
                        }
                    }
                    RawReadReuse parent=rawReadReuse.get();if(parent!=null){
                        for(Map.Entry<String,String> entry:reply.raw.entrySet())parent.put(entry.getKey(),entry.getValue());
                        parent.reads+=reply.reads;parent.hits+=reply.hits;
                    }
                    return reply.value;
                }catch(TimeoutException waiting){if(System.nanoTime()>=deadline)throw waiting;}
                catch(ExecutionException failure){throw cleanFailure(failure.getCause());}
            }
        }
        @Override public void close(){permit.open.set(false);if(!future.isDone())future.cancel(false);executor.purge();}
    }
    private static final class RawReadReuse {
        private static final int LIMIT=16,MAX_BYTES=1024*1024;
        final LinkedHashMap<String,String> responses=new LinkedHashMap<>();
        final boolean force;
        int bytes,hits,reads;
        RawReadReuse(boolean force){this.force=force;}
        String get(String key,int maximumChars)throws IOException {
            String value=responses.get(key);
            if(value!=null){if(value.length()>maximumChars)throw new IOException("Authorized read response too large");hits++;}
            return value;
        }
        void put(String key,String value){
            int size=2*(key.length()+value.length());if(size>MAX_BYTES)return;
            String old=responses.remove(key);if(old!=null)bytes-=2*(key.length()+old.length());
            while(!responses.isEmpty()&&(responses.size()>=LIMIT||bytes+size>MAX_BYTES)){
                Map.Entry<String,String> first=responses.entrySet().iterator().next();
                bytes-=2*(first.getKey().length()+first.getValue().length());responses.remove(first.getKey());
            }
            responses.put(key,value);bytes+=size;
        }
    }
    /** No host DTO, query, pointer, request Scope or display authority enters
     * this shared state. Locks cover map operations only, never host I/O. */
    private static final class SharedReads {
        final ContentLanguageCache.Store archive;
        SharedReads(){this(null);}
        SharedReads(ContentLanguageCache.Store archive){this.archive=archive;}
        final Object lock=new Object();
        final Map<Object,ReadFlight<?>> flights=new HashMap<>();
        final LinkedHashMap<String,MemoValue> memo=new LinkedHashMap<>(16,0.75f,true);
        final LinkedHashMap<String,Object> proofs=new LinkedHashMap<>(16,0.75f,true);
        final LinkedHashMap<ReadKey,Long> batches=new LinkedHashMap<>(16,0.75f,true);
        final Map<ReadKey,VisibleBatchFlight> pendingBatches=new HashMap<>();
        final Map<ReadKey,Integer> individualFetches=new HashMap<>();
        final Map<ReadKey,RelatedArtistBatch> relatedArtists=new HashMap<>();
        final Map<ReadKey,AssociationBatch> nativeAssociations=new HashMap<>();
        int memoBytes;
        volatile long nativeEvidenceGeneration;
        String proofScope="";
        NativeSeed nativeSeed;
        Object memo(String key){synchronized(lock){MemoValue value=memo.get(key);return value==null||!value.current()?null:value.value;}}
        void memo(String key,Object value,int bytes,MemoScope scope){synchronized(lock){
            scope.check();
            MemoValue old=memo.remove(key);if(old!=null)memoBytes-=old.bytes;
            while(!memo.isEmpty()&&(memo.size()>=NAME_CACHE_ENTRIES*2||memoBytes+bytes>NAME_CACHE_BYTES*2)){
                Iterator<MemoValue> values=memo.values().iterator();memoBytes-=values.next().bytes;values.remove();
            }
            if(bytes<=NAME_CACHE_BYTES*2){memo.put(key,new MemoValue(value,bytes,scope));memoBytes+=bytes;}
        }}
        void clearMaterials(){synchronized(lock){memo.clear();memoBytes=0;batches.clear();pendingBatches.clear();relatedArtists.clear();lock.notifyAll();}}
        void clearEvidence(){synchronized(lock){nativeEvidenceGeneration++;nativeSeed=null;proofs.clear();proofScope="";nativeAssociations.clear();lock.notifyAll();}}
        Object proof(String scope,String key){synchronized(lock){return proofScope.equals(scope)?proofs.get(key):null;}}
        void proof(String scope,String key,Object value){synchronized(lock){
            if(!proofScope.equals(scope)){proofs.clear();proofScope=scope;}
            if(proofs.size()>=256&&!proofs.containsKey(key))proofs.remove(proofs.keySet().iterator().next());
            proofs.put(key,value);lock.notifyAll();
        }}
    }
    /** Freeze cache authority before the read. Publishing never gives an old
     * response the account/client/capability generation current at write time. */
    private static final class MemoScope {
        final Object client,hostProfile;final long generation,policy,capability,preparation;
        MemoScope(long preparation){this(api,profile,accountGeneration.get(),ContentLanguageRuntime.sourceGeneration(),ContentLanguageRequestHooks.capabilityEpoch(),preparation);}
        MemoScope(Object client,Object hostProfile,long generation,long policy,long capability,long preparation){
            this.client=client;this.hostProfile=hostProfile;this.generation=generation;this.policy=policy;this.capability=capability;this.preparation=preparation;
        }
        boolean current(){return client==api&&hostProfile==profile&&generation==accountGeneration.get()
            &&policy==ContentLanguageRuntime.sourceGeneration()&&capability==ContentLanguageRequestHooks.capabilityEpoch()
            &&preparation==ContentLanguageRuntime.sourcePreparationGeneration();}
        void check(){if(!current())throw new CancellationException();}
    }
    private static final class MemoValue {
        final Object value;final int bytes;final MemoScope scope;
        MemoValue(Object value,int bytes,MemoScope scope){this.value=value;this.bytes=bytes;this.scope=scope;}
        boolean current(){return scope.current();}
    }
    private static final class ReadFlight<T> {
        final CountDownLatch done=new CountDownLatch(1);
        volatile T value;volatile Throwable failure;
    }
    /** Pure field documents only. No host DTO, alias or display authority is
     * retained; one existing material worker owns each bounded HTTP batch. */
    private static final class RelatedArtistBatch {
        final long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(16);
        final LinkedHashMap<String,ReadFlight<CachedFields>> items=new LinkedHashMap<>();
        boolean sealed;
    }
    private static final class AssociationBatch {
        final long deadline;
        final LinkedHashMap<String,ReadFlight<CollectionAssociation>> items=new LinkedHashMap<>();
        final Map<String,CollectionRow> rows=new LinkedHashMap<>();
        boolean sealed;
        AssociationBatch(long now){deadline=now+TimeUnit.MILLISECONDS.toNanos(16);}
    }
    private static final class NativeRevision {
        final int cloud,downloads;
        NativeRevision(int cloud,int downloads){this.cloud=cloud;this.downloads=downloads;}
    }
    /** Only immutable material metadata is shared. Owners never wait while
     * holding a transport permit or occupying a document/material worker. */
    private static final class VisibleBatchFlight {
        final MemoScope scope;final String sourceStorefront,sourceLanguage,targetStorefront,targetLanguage;
        final CountDownLatch done=new CountDownLatch(1);
        VisibleBatchFlight(MemoScope scope,String sourceStorefront,String sourceLanguage,String targetStorefront,String targetLanguage){
            this.scope=scope;this.sourceStorefront=sourceStorefront;this.sourceLanguage=sourceLanguage;
            this.targetStorefront=targetStorefront;this.targetLanguage=targetLanguage;
        }
    }
    private final class VisibleFetchClaim implements AutoCloseable {
        final ReadKey key;
        VisibleFetchClaim(ReadKey key){this.key=key;}
        public void close(){synchronized(shared.lock){
            Integer count=shared.individualFetches.get(key);
            if(count!=null){if(count<=1)shared.individualFetches.remove(key);else shared.individualFetches.put(key,count-1);}
        }}
    }
    /** Include every frozen permission and final request-language dimension.
     * Equal URLs on a new account/policy/capability/client cannot join a read.
     * Foreground work also cannot join an optional stalled background flight;
     * successfully validated immutable material remains reusable by both. */
    private static final class ReadKey {
        final String account,request;final long generation,policy,capability,preparation;
        final Object client,profile;final boolean force,foreground;
        ReadKey(String account,long generation,long policy,long preparation,String request,boolean force,boolean foreground)throws Exception {
            this.account=account;this.generation=generation;this.policy=policy;this.preparation=preparation;this.request=request;this.force=force;this.foreground=foreground;
            capability=ContentLanguageRequestHooks.capabilityEpoch();client=requireApi();profile=requireProfile();
        }
        @Override public boolean equals(Object other){
            if(!(other instanceof ReadKey))return false;ReadKey key=(ReadKey)other;
            return generation==key.generation&&policy==key.policy&&capability==key.capability&&preparation==key.preparation&&force==key.force&&foreground==key.foreground
                &&client==key.client&&profile==key.profile&&account.equals(key.account)&&request.equals(key.request);
        }
        @Override public int hashCode(){return Objects.hash(account,request,generation,policy,capability,preparation,force,foreground,System.identityHashCode(client),System.identityHashCode(profile));}
    }
    /** A complete native origin snapshot consists only of immutable scalar
     * records. A consumer still probes the current native revision before use. */
    private static final class NativeSeed {
        final String account;final long generation,policy,preparation;final int cloud,downloads;
        final Profile hostProfile;
        final Map<String,NativeTrust> trust;final Map<String,ContentLanguageCache.Item> visible;
        final Set<Long> downloaded;
        NativeSeed(ContentLanguageHostSource source,String account,long generation,long policy){
            this.account=account;this.generation=generation;this.policy=policy;preparation=source.readPreparation();hostProfile=profile;cloud=source.nativeCloudRevision;downloads=source.nativeDownloadRevision;
            trust=Collections.unmodifiableMap(new HashMap<>(source.nativeTrust));
            visible=Collections.unmodifiableMap(new HashMap<>(source.visibleNativeProof));
            downloaded=Collections.unmodifiableSet(new HashSet<>(source.nativeDownloadedMembers));
        }
        boolean matches(String account,long generation,long policy){return this.account.equals(account)&&this.generation==generation&&this.policy==policy&&hostProfile==profile
            &&preparation==ContentLanguageRuntime.sourcePreparationGeneration();}
    }
    private <T> T joinRead(Object key,String account,long generation,long policy,Callable<T> read)throws Exception {
        return joinRead(key,account,generation,policy,read,readPreparation(),true);
    }
    private <T> T joinRead(Object key,String account,long generation,long policy,Callable<T> read,long preparation,boolean retryCancelledOwner)throws Exception {
        checkJoinedRead(key,account,generation,policy,preparation);
        final ReadFlight<T> flight;final boolean owner;
        synchronized(shared.lock){
            @SuppressWarnings("unchecked") ReadFlight<T> existing=(ReadFlight<T>)shared.flights.get(key);
            if(existing!=null){flight=existing;owner=false;}
            else {if(shared.flights.size()>=ContentLanguageConcurrency.SHARED_READS)throw new IOException("Shared read capacity unavailable");flight=new ReadFlight<>();shared.flights.put(key,flight);owner=true;}
        }
        if(owner){
            try{flight.value=read.call();checkCurrent(account,generation,policy);
                if(preparation!=ContentLanguageRuntime.sourcePreparationGeneration())throw new CancellationException();}
            catch(Throwable failure){flight.failure=failure;}
            finally{flight.done.countDown();synchronized(shared.lock){if(shared.flights.get(key)==flight)shared.flights.remove(key);}}
        }else{
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
            while(!flight.done.await(100,TimeUnit.MILLISECONDS)){
                checkJoinedRead(key,account,generation,policy,preparation);
                if(System.nanoTime()>=deadline)throw new TimeoutException("Shared read timed out");
            }
        }
        checkJoinedRead(key,account,generation,policy,preparation);
        if(!owner&&retryCancelledOwner&&flight.failure instanceof CancellationException){
            // One row may leave the screen while its sibling still needs this
            // exact document. A valid waiter gets one independently guarded
            // attempt; the old transport keeps its lease until real completion.
            synchronized(shared.lock){if(shared.flights.get(key)==flight)shared.flights.remove(key);}
            return joinRead(key,account,generation,policy,read,preparation,false);
        }
        if(flight.failure instanceof Error)throw (Error)flight.failure;
        if(flight.failure!=null)throw cleanFailure(flight.failure);
        return flight.value;
    }
    private void checkJoinedRead(Object key,String account,long generation,long policy,long preparation)throws Exception {
        checkCurrent(account,generation,policy);
        if(preparation!=ContentLanguageRuntime.sourcePreparationGeneration())throw new CancellationException();
        MaterialRead material=materialRead.get();if(material!=null)material.permit.check();
        if(key instanceof ReadKey){ReadKey request=(ReadKey)key;
            if(request.preparation!=ContentLanguageRuntime.sourcePreparationGeneration()||request.capability!=ContentLanguageRequestHooks.capabilityEpoch()
                    ||request.client!=requireApi()||request.profile!=requireProfile())throw new CancellationException();
        }
    }
    private String proofScope(String account,long generation,long policy)throws Exception{return account+"\n"+generation+"\n"+policy+"\n"+readPreparation()+"\n"+requireProfile().api+"\n"+nativeCloudRevision+"\n"+nativeDownloadRevision;}
    private <T> T sharedProof(String scope,String key,String account,long generation,long policy,boolean network,Callable<T> read)throws Exception {
        checkCurrent(account,generation,policy);
        return joinRead("proof\n"+scope+"\n"+key+"\n"+(network&&visibleReader?"visible":"shared"),account,generation,policy,()->{
            @SuppressWarnings("unchecked") T cached=(T)shared.proof(scope,key);if(cached!=null)return cached;
            T value=read.call();checkCurrent(account,generation,policy);if(value!=null)shared.proof(scope,key,value);return value;
        });
    }
    private final LongSupplier monotonicNanos;
    private int nameResponseBytes;
    private final Map<String,NativeTrust> nativeTrust = new HashMap<>();
    private final Map<String,ContentLanguageCache.Item> visibleNativeProof = new HashMap<>();
    private final Set<Long> nativeDownloadedMembers = new HashSet<>();
    private final Map<String,CollectionIndex> collectionIndices = new HashMap<>();
    private final Map<String,CollectionAudit> collectionAudits = new HashMap<>();
    private final Map<String,CollectionAssociation> collectionAssociations = new HashMap<>();
    private long collectionAssociationBytes;
    private static final int VISIBLE_BATCH_LIMIT=8;
    private static final long VISIBLE_BATCH_RETRY_NANOS=TimeUnit.SECONDS.toNanos(30);

    private String trustAccount="";
    private boolean nativeLibraryComplete, nativeDownloadsComplete, trustRevisionReady;
    private int nativeCloudRevision, nativeDownloadRevision;
    private final File inventoryRoot;
    private final ContentLanguageInventoryIndex inventoryIndex;

    private static final class Profile {
        final String api, custom, storefront, raw, query, rx, context, suspension, storesOwner, storesGetter, storesType, consumer, dispose, resultHelper, inventoryMethod, downloadSetter;
        final String albumInventoryMethod,artistInventoryMethod,albumMembersMethod,artistMembersMethod,collectionFilter;
        Profile(String api,String custom,String storefront,String raw,String query,String rx,String context,String suspension,
                String storesOwner,String storesGetter,String storesType) {
            this.api=api;this.custom=custom;this.storefront=storefront;this.raw=raw;this.query=query;this.rx=rx;
            this.context=context;this.suspension=suspension;this.storesOwner=storesOwner;this.storesGetter=storesGetter;this.storesType=storesType;
            boolean old=api.equals("s8.F"); consumer=old?"Wf.e":"dg.e";dispose=old?"f":"e";resultHelper=old?"ug.r":"Bg.s";
            inventoryMethod=old?"g":"v";downloadSetter=old?"c":"d";
            albumInventoryMethod=old?"y":"L";artistInventoryMethod=old?"n":"B";
            albumMembersMethod=old?"s":"E";artistMembersMethod=old?"D":"z";
            collectionFilter=old?"F5.d":"G5.d";
        }
    }
    private static final Profile[] PROFILES = {
        new Profile("s8.F","x","N","s8.p1","G5","Sf.o","yg.g","zg.a","f1.c","d","aa.e"),
        new Profile("u8.E","v","Q","u8.o1","H5","Zf.o","Fg.i","Gg.a","A0.h","m","da.c")
    };

    ContentLanguageHostSource(ClassLoader loader,String installationSalt) {
        this(loader,installationSalt,null);
    }
    ContentLanguageHostSource(ClassLoader loader,String installationSalt,File inventoryRoot) {
        this(loader,installationSalt,inventoryRoot,System::nanoTime);
    }
    ContentLanguageHostSource(ClassLoader loader,String installationSalt,File inventoryRoot,LongSupplier monotonicNanos) {
        this(loader,installationSalt,inventoryRoot,monotonicNanos,new SharedReads(),false);
    }
    ContentLanguageHostSource(ClassLoader loader,String installationSalt,File inventoryRoot,ContentLanguageCache.Store archive) {
        this(loader,installationSalt,inventoryRoot,System::nanoTime,new SharedReads(archive),false);
    }
    private ContentLanguageHostSource(ClassLoader loader,String installationSalt,File inventoryRoot,LongSupplier monotonicNanos,SharedReads shared,boolean visibleReader) {
        this(loader,installationSalt,inventoryRoot,monotonicNanos,shared,visibleReader,false);
    }
    private ContentLanguageHostSource(ClassLoader loader,String installationSalt,File inventoryRoot,LongSupplier monotonicNanos,SharedReads shared,boolean visibleReader,boolean maintenanceReader) {
        this.loader=Objects.requireNonNull(loader);this.salt=Objects.requireNonNull(installationSalt);this.inventoryRoot=inventoryRoot;
        this.monotonicNanos=Objects.requireNonNull(monotonicNanos);this.shared=shared;this.visibleReader=visibleReader;this.maintenanceReader=maintenanceReader;
        inventoryIndex=new ContentLanguageInventoryIndex(inventoryRoot);
    }

    /** Pure construction. Each returned source belongs to one fixed worker;
     * only immutable evidence/materials and guarded in-flight reads are shared. */
    ContentLanguageHostSource forkVisibleReader(int lane) {
        if(lane<0||lane>=ContentLanguageConcurrency.VISIBLE_RESOURCES)throw new IllegalArgumentException("Invalid visible reader lane");
        return new ContentLanguageHostSource(loader,salt,inventoryRoot==null?null:new File(inventoryRoot,"visible-"+lane),monotonicNanos,shared,true);
    }
    ContentLanguageHostSource forkMaintenanceScanner(){return maintenanceReader("maintenance-scan");}
    ContentLanguageHostSource forkMaintenanceReader(int lane){
        if(lane<0||lane>=8)throw new IllegalArgumentException("Invalid maintenance reader lane");
        return maintenanceReader("maintenance-"+lane);
    }
    private ContentLanguageHostSource maintenanceReader(String directory){
        return new ContentLanguageHostSource(loader,salt,inventoryRoot==null?null:new File(inventoryRoot,directory),monotonicNanos,shared,false,true);
    }
    private long readPreparation(){
        Long prepared=materialPreparation.get();if(prepared!=null)return prepared;
        MaterialRead read=materialRead.get();return read==null?ContentLanguageRuntime.sourcePreparationGeneration():read.permit.preparation;
    }
    private <T> T withReadPermission(java.util.function.BooleanSupplier allowed,Callable<T> read)throws Exception {
        Objects.requireNonNull(allowed);java.util.function.BooleanSupplier previous=materialAllowed.get();Long prepared=materialPreparation.get();
        MemoScope previousScope=materialScope.get(),scope=previousScope==null?new MemoScope(readPreparation()):previousScope;
        java.util.function.BooleanSupplier combined=previous==null?allowed:()->previous.getAsBoolean()&&allowed.getAsBoolean();
        materialAllowed.set(combined);materialPreparation.set(prepared==null?readPreparation():prepared);materialScope.set(scope);
        try {if(!combined.getAsBoolean()||readPreparation()!=ContentLanguageRuntime.sourcePreparationGeneration())throw new CancellationException();scope.check();T value=read.call();scope.check();return value;}
        finally{if(previous==null)materialAllowed.remove();else materialAllowed.set(previous);if(prepared==null)materialPreparation.remove();else materialPreparation.set(prepared);if(previousScope==null)materialScope.remove();else materialScope.set(previousScope);}
    }
    private void optionalReadPermission(java.util.function.BooleanSupplier allowed,Callable<Void> read)throws Exception {
        if(!allowed.getAsBoolean())return;
        long policy=ContentLanguageRuntime.sourceGeneration(),prepared=readPreparation(),generation=accountGeneration.get();
        try{withReadPermission(allowed,read);}
        catch(CancellationException stopped){
            // Optional preparation historically stops quietly when its network
            // permission is withdrawn. Policy/account/preparation revocation is
            // still explicit and cannot be hidden by that optional behavior.
            if(!allowed.getAsBoolean()&&policy==ContentLanguageRuntime.sourceGeneration()
                    &&prepared==ContentLanguageRuntime.sourcePreparationGeneration()&&generation==accountGeneration.get())return;
            throw stopped;
        }
    }

    /** Worker-only; the new empty-cursor job must already be durably current. Never call on Resume. */
    void beginInventory() throws IOException {
        ContentLanguageInventoryIndex.Cleanup cleaned=inventoryIndex.discardSuperseded();
        inventoryReclaimed.addAndGet(cleaned.directories);
        nameResponses.clear();nameResponseBytes=0;fieldResponses.clear();fieldResponseBytes=0;shared.clearMaterials();shared.clearEvidence();resetTrust("");
        HostRuntime.log("CONTENT_INVENTORY_EVIDENCE_RECYCLED","directories="+cleaned.directories+" files="+cleaned.files
            +" bytes="+cleaned.bytes+" unrecognized_retained="+cleaned.retained+" display_and_lyrics_untouched=true");
    }

    static void install(ClassLoader loader) {
        if(!installed.compareAndSet(false,true)) return;
        ContentLanguageTrace.event("CONTENT_SOURCE_INSTALL","stage","begin");
        try {
            Class<?> account=Class.forName(ACCOUNT,false,loader), store=Class.forName(ACCOUNT_STORE,false,loader);
            List<Method> changes=Arrays.asList(store.getDeclaredMethod("markActive",account),store.getDeclaredMethod("addAccount",account),store.getDeclaredMethod("clearActive"),
                store.getDeclaredMethod("removeAccount",account),store.getDeclaredMethod("setSignedOutDsid",long.class),
                store.getDeclaredMethod("loadJsonPreferenceFile"));
            XC_MethodHook changed=new XC_MethodHook() {
                protected void beforeHookedMethod(MethodHookParam p) {
                    accountMutations.incrementAndGet();
                    accountGeneration.incrementAndGet();
                    ContentLanguageTrace.event("CONTENT_SOURCE_ACCOUNT","stage","mutation_begin","account_generation",Long.toString(accountGeneration.get()),"current","false");
                    ContentLanguageRequestHooks.invalidateCapabilities();
                    ContentLanguageRuntime.invalidateAccount();
                }
                protected void afterHookedMethod(MethodHookParam p) {
                    accountGeneration.incrementAndGet(); accountMutations.decrementAndGet();
                    ContentLanguageTrace.event("CONTENT_SOURCE_ACCOUNT","stage","mutation_end","account_generation",Long.toString(accountGeneration.get()),"current","false");
                    ContentLanguageRequestHooks.invalidateCapabilities();
                    ContentLanguageRuntime.invalidateAccount();
                }
            };
            for(Method method:changes) XposedBridge.hookMethod(method,changed);
            // Observe a library reset before its queued operation; never request a reset ourselves.
            Class<?> nativeLibrary=Class.forName("com.apple.android.medialibrary.javanative.medialibrary.library.SVMediaLibrary$SVMediaLibraryNative",false,loader);
            XposedBridge.hookMethod(nativeLibrary.getDeclaredMethod("reset"),new XC_MethodHook() {
                protected void beforeHookedMethod(MethodHookParam p) {
                    accountMutations.incrementAndGet(); accountGeneration.incrementAndGet(); ContentLanguageRequestHooks.invalidateCapabilities(); ContentLanguageRuntime.invalidateLibrary();
                }
                protected void afterHookedMethod(MethodHookParam p) {
                    accountGeneration.incrementAndGet(); accountMutations.decrementAndGet(); ContentLanguageRequestHooks.invalidateCapabilities(); ContentLanguageRuntime.invalidateAccount();
                }
            });
            accountHooksReady=true;
            ContentLanguageTrace.event("CONTENT_SOURCE_INSTALL","stage","account_observers","ready","true","count",Integer.toString(changes.size()+1));
        } catch(Throwable error) { fatal(error); ContentLanguageTrace.failure("account_observers",error); HostRuntime.log("CONTENT_ACCOUNT_OBSERVER_UNAVAILABLE",error.getClass().getSimpleName()); }
        for(Profile candidate:PROFILES) {
            try {
                Class<?> owner=Class.forName(candidate.api,false,loader), continuation=Class.forName(CONTINUATION,false,loader);
                Method custom=owner.getDeclaredMethod(candidate.custom,String.class,Map.class,continuation);
                Method sf=owner.getDeclaredMethod(candidate.storefront,continuation);
                Class<?> raw=Class.forName(candidate.raw,false,loader);
                raw.getDeclaredConstructor(String.class,continuation,owner);
                // The generated Function1 bridge is erased in DEX even though JADX
                // prints invoke(Continuation). Its constructor retains the typed ABI.
                Method rawInvoke=raw.getDeclaredMethod("invoke",Object.class);
                if(rawInvoke.getReturnType()!=Object.class) throw new IllegalStateException("Raw request ABI mismatch");
                if(custom.getReturnType()!=Object.class || sf.getReturnType()!=Object.class) throw new IllegalStateException("Media API ABI mismatch");
                Class<?> query=Class.forName(candidate.query+".g",false,loader);
                Method scan=Class.forName(LIBRARY,false,loader).getDeclaredMethod(candidate.inventoryMethod,query);
                if(!scan.getReturnType().getName().equals(candidate.rx)) throw new IllegalStateException("Inventory ABI mismatch");
                Class.forName(candidate.query+".h",false,loader).getDeclaredMethod(candidate.downloadSetter,Class.forName(candidate.query+".g$a",false,loader));
                XposedBridge.hookAllConstructors(owner,new XC_MethodHook() {
                    protected void afterHookedMethod(MethodHookParam p) {
                        if(!p.hasThrowable()) {
                            api=p.thisObject; profile=candidate;
                            long captured=captures.incrementAndGet();
                            ContentLanguageTrace.event("CONTENT_SOURCE_CAPTURE","profile",candidate.api,"count",Long.toString(captured),"ready","true");
                            if(captured<=3) HostRuntime.log("CONTENT_SOURCE_CAPTURED","profile="+candidate.api+" capture_count="+captured+" live_validation=false");
                            ContentLanguageRuntime.onHostAvailable();
                        }
                    }
                });
                profile=candidate;
                ContentLanguageTrace.event("CONTENT_SOURCE_INSTALL","stage","adapter","profile",candidate.api,"ready","true","observed",Boolean.toString(api!=null));
                HostRuntime.log("CONTENT_SOURCE_ADAPTER_INSTALLED","profile="+candidate.api+" inventory=local-native-index capture_hits=0 live_validation=false");
            } catch(ClassNotFoundException absent) { ContentLanguageTrace.event("CONTENT_SOURCE_INSTALL","stage","adapter","profile",candidate.api,"ready","false","reason","profile_absent"); }
            catch(Throwable error) { fatal(error); ContentLanguageTrace.failure("source_adapter",error,"profile",candidate.api); HostRuntime.log("CONTENT_SOURCE_ADAPTER_UNAVAILABLE",error.getClass().getSimpleName()); }
        }
        try {
            Method ready=Class.forName(LIBRARY,false,loader).getDeclaredMethod("isReady");
            if(ready.getReturnType()!=boolean.class||Modifier.isStatic(ready.getModifiers())||ready.getParameterTypes().length!=0)
                throw new NoSuchMethodException("Native readiness contract");
            XposedBridge.hookMethod(ready,new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){
                    if(p.hasThrowable()||!(p.getResult() instanceof Boolean))return;
                    boolean current=Boolean.TRUE.equals(p.getResult()),previous=nativeReadyObserved.getAndSet(current);
                    if(current&&!previous)ContentLanguageRuntime.onHostAvailable();
                }
            });
        }catch(Throwable unavailable){fatal(unavailable);ContentLanguageTrace.failure("native_readiness_wake",unavailable);}
    }

    static android.os.Bundle diagnostics() {
        android.os.Bundle result=new android.os.Bundle();
        result.putBoolean("accountObserverReady",accountHooksReady); result.putBoolean("apiCaptured",api!=null);
        result.putLong("captures",captures.get());result.putLong("pages",pages.get());result.putLong("requests",requests.get());
        result.putLong("capabilityResponses",capabilityReads.get());result.putLong("inventoryValidationPages",validationPages.get());
        result.putLong("nativeInventoryValidations",nativeValidations.get());
        result.putLong("baselineProbes",baselineProbes.get());result.putLong("nameResponseCacheHits",nameCacheHits.get());
        result.putLong("baselineIncomplete",baselineIncomplete.get());result.putString("baselineState",baselineState);
        result.putInt("baselineChecked",baselineChecked);result.putInt("baselineTotal",baselineTotal);
        result.putInt("visibleResourceLimit",ContentLanguageConcurrency.VISIBLE_RESOURCES);
        result.putInt("foregroundTransportLimit",ContentLanguageConcurrency.VISIBLE_TRANSPORTS);
        result.putInt("foregroundTransportLeases",ContentLanguageConcurrency.VISIBLE_TRANSPORTS-visibleTransports.availablePermits());
        result.putInt("foregroundTransportPeak",foregroundLeasePeak.get());
        // Historical foreground keys remain diagnostic aliases after automatic
        // maintenance joined this same physical, completion-owned budget.
        result.putInt("sharedTransportLimit",ContentLanguageConcurrency.VISIBLE_TRANSPORTS);
        result.putInt("sharedTransportLeases",ContentLanguageConcurrency.VISIBLE_TRANSPORTS-visibleTransports.availablePermits());
        result.putInt("sharedTransportPeak",foregroundLeasePeak.get());
        result.putLong("sourceArchiveAssociationHits",sourceArchiveAssociationHits.get());
        result.putLong("sourceArchiveRepresentativeHits",sourceArchiveRepresentativeHits.get());
        result.putLong("sourceArchiveMisses",sourceArchiveMisses.get());
        result.putLong("sourceArchiveRevisionRejects",sourceArchiveRevisionRejects.get());
        result.putLong("sourceArchiveRowRejects",sourceArchiveRowRejects.get());
        result.putLong("sourceArchiveWrites",sourceArchiveWrites.get());
        result.putLong("sourceArchiveReadFailures",sourceArchiveReadFailures.get());
        result.putLong("sourceArchiveWriteFailures",sourceArchiveWriteFailures.get());
        result.putLong("nativeRevisionProbes",nativeRevisionProbes.get());
        result.putLong("inventoryReclaimedDirectories",inventoryReclaimed.get());return result;
    }

    public String accountNamespace() throws Exception {
        try {
            String namespace=accountNamespaceInternal();long generation=accountGeneration.get();
            if(namespaceObservedGeneration.getAndSet(generation)!=generation)
                ContentLanguageTrace.event("CONTENT_SOURCE_ACCOUNT","stage","namespace","ready","true","account_generation",Long.toString(generation));
            return namespace;
        } catch(Exception failure) {ContentLanguageTrace.failure("account_namespace",failure,"account_generation",Long.toString(accountGeneration.get()));throw failure;}
    }

    private String accountNamespaceInternal() throws Exception {
        Profile p=requireProfile();
        if(!accountHooksReady || accountMutations.get()!=0) throw new HostNotReadyException();
        final long generation=accountGeneration.get();
        // The existing store singleton is accessed through its typed field. This does not
        // construct a second account store, read credential files, or fetch authentication values.
        Class<?> owner=type(p.storesOwner), storesType=type(p.storesType);
        Object stores=null;
        for(Field field:owner.getDeclaredFields()) {
            if(Modifier.isStatic(field.getModifiers()) && field.getType()==storesType) {
                field.setAccessible(true); stores=field.get(null); break;
            }
        }
        if(stores==null) throw new HostNotReadyException();
        Object store=call(stores,"a");
        if(!Boolean.TRUE.equals(call(store,"isLoggedIn"))) throw new AuthorizationRequiredException();
        Object active=call(store,"activeAccount");
        if(active==null) throw new AuthorizationRequiredException();
        long dsid=((Number)call(active,"getDsid")).longValue();
        if(dsid<=0) throw new AuthorizationRequiredException();
        String storefront=text(call(active,"getStoreFront"));
        String incarnation=ContentLanguageRuntime.libraryIncarnation();
        if(incarnation==null || incarnation.isEmpty()) throw new HostNotReadyException();
        if(accountMutations.get()!=0 || generation!=accountGeneration.get()) throw new AccountChangedException();
        return ContentLanguageCache.digest(salt+"\n"+incarnation+"\n"+dsid+"\n"+storefront);
    }

    public ContentLanguageCache.Page scan(String scope,String cursor,int limit) throws Exception {
        long started=System.nanoTime();
        ContentLanguageTrace.event("CONTENT_SCAN_START","scope",traceScope(scope),"cursor",ContentLanguageTrace.ref("cursor",cursor),"limit",Integer.toString(limit));
        try {
            ContentLanguageCache.Page page=scanInternal(scope,cursor,limit);
            ContentLanguageTrace.event("CONTENT_SCAN_END","scope",traceScope(scope),"count",Integer.toString(page.items.size()),
                "cursor",ContentLanguageTrace.ref("cursor",page.nextCursor),"complete",Boolean.toString(page.complete),"duration_ms",elapsed(started));
            return page;
        } catch(Exception failure) {ContentLanguageTrace.failure("inventory_scan",failure,"scope",traceScope(scope),"duration_ms",elapsed(started));throw failure;}
    }

    private ContentLanguageCache.Page scanInternal(String scope,String cursor,int limit) throws Exception {
        ContentLanguageSourcePolicy.Scope selection=ContentLanguageSourcePolicy.scope(scope);
        ContentLanguageSourcePolicy.ScanCursor checkpoint=new ContentLanguageSourcePolicy.ScanCursor(cursor);
        if(limit<1 || limit>ContentLanguageCache.PAGE_SIZE)throw new IllegalArgumentException("Invalid inventory limit");
        String account=accountNamespace();
        if(!account.equals(trustAccount))resetTrust(account);
        verifyNativeCheckpoint(checkpoint);
        if("cache".equals(scope))return scanCache(checkpoint.inner,limit);
        if("downloads".equals(scope)) {
            if(checkpoint.phase==0) {
                if(checkpoint.inner.isEmpty())resetTrust(account);
                ContentLanguageCache.Page result=scanNative("downloads",checkpoint.inner,limit);
                verifyNativeCheckpoint(checkpoint);
                return new ContentLanguageCache.Page(result.items,ContentLanguageSourcePolicy.ScanCursor.nextNative(result.complete?1:0,result.nextCursor,nativeCloudRevision,nativeDownloadRevision),false);
            }
            if(checkpoint.phase<1 || checkpoint.phase>2)throw new UnsupportedScopeException();
            ensureNativeTrust(account);verifyNativeCheckpoint(checkpoint);
            ContentLanguageCache.Page result=scanNativeCollections(checkpoint.phase==1?"albums":"artists",true,checkpoint.inner,limit);
            verifyNativeCheckpoint(checkpoint);
            return new ContentLanguageCache.Page(result.items,ContentLanguageSourcePolicy.ScanCursor.nextNative(
                result.complete?checkpoint.phase+1:checkpoint.phase,result.nextCursor,nativeCloudRevision,nativeDownloadRevision),
                result.complete&&checkpoint.phase==2);
        }
        if("library".equals(scope) && checkpoint.phase<2) {
            if(checkpoint.phase==0 && checkpoint.inner.isEmpty())resetTrust(account);
            ContentLanguageCache.Page result=scanNative(checkpoint.phase==0?"library":"downloads",checkpoint.inner,limit);
            verifyNativeCheckpoint(checkpoint);
            return new ContentLanguageCache.Page(result.items,ContentLanguageSourcePolicy.ScanCursor.nextNative(
                result.complete?checkpoint.phase+1:checkpoint.phase,result.complete?"":result.nextCursor,nativeCloudRevision,nativeDownloadRevision),false);
        }
        if(selection.selected)return scanSelected(selection,checkpoint,limit);
        if("cloud".equals(scope) && checkpoint.phase==0 && checkpoint.inner.isEmpty())resetTrust(account);
        int nativeStart="library".equals(scope)?5:3;
        if(checkpoint.phase>=nativeStart) {
            if(checkpoint.phase>nativeStart+1)throw new UnsupportedScopeException();
            ensureNativeTrust(account);verifyNativeCheckpoint(checkpoint);
            ContentLanguageCache.Page result=scanNativeCollections(checkpoint.phase==nativeStart?"albums":"artists",false,checkpoint.inner,limit);
            verifyNativeCheckpoint(checkpoint);
            return new ContentLanguageCache.Page(result.items,ContentLanguageSourcePolicy.ScanCursor.nextNative(
                result.complete?checkpoint.phase+1:checkpoint.phase,result.nextCursor,nativeCloudRevision,nativeDownloadRevision),
                result.complete&&checkpoint.phase==nativeStart+1);
        }
        int phase="library".equals(scope)?checkpoint.phase-2:checkpoint.phase;
        if(phase<0 || phase>2)throw new UnsupportedScopeException();
        String type=new String[]{"songs","albums","artists"}[phase];
        String path="/v1/me/library/"+type+"?limit="+limit+"&include=catalog";
        ensureNativeTrust(account);verifyNativeCheckpoint(checkpoint);
        ContentLanguageCache.Page result=scanRemote(path,checkpoint.inner,limit,"library-"+type,"",false);
        return new ContentLanguageCache.Page(result.items,ContentLanguageSourcePolicy.ScanCursor.nextNative(
            result.complete?checkpoint.phase+1:checkpoint.phase,result.complete?"":result.nextCursor,nativeCloudRevision,nativeDownloadRevision),false);
    }

    private ContentLanguageCache.Page scanSelected(ContentLanguageSourcePolicy.Scope scope,ContentLanguageSourcePolicy.ScanCursor checkpoint,int limit) throws Exception {
        if(checkpoint.phase>1 || (checkpoint.phase==1 && !scope.tracks()))throw new UnsupportedScopeException();
        String sf=scope.library?"":currentStorefront();
        String path=(scope.library?"/v1/me/library/":"/v1/catalog/"+sf+"/")+scope.catalogType()+"/"+scope.id;
        // A single resource has no limit/offset contract. Only its tracks
        // relationship is paginated; response count and identity stay checked.
        if(checkpoint.phase==1)path+="/tracks?limit="+limit;
        if(scope.library)path+=(checkpoint.phase==1?"&":"?")+"include=catalog";
        if(scope.library){ensureNativeTrust(accountNamespace());verifyNativeCheckpoint(checkpoint);}
        ContentLanguageCache.Page result=scanRemote(path,checkpoint.inner,limit,
            checkpoint.phase==0?scope.type:"",checkpoint.phase==0?scope.id:"",checkpoint.phase==1);
        boolean complete=result.complete && (!scope.tracks() || checkpoint.phase==1);
        String next=result.complete?"":result.nextCursor;int phase=result.complete?checkpoint.phase+1:checkpoint.phase;
        return new ContentLanguageCache.Page(result.items,scope.library
            ?ContentLanguageSourcePolicy.ScanCursor.nextNative(phase,next,nativeCloudRevision,nativeDownloadRevision)
            :complete?"":ContentLanguageSourcePolicy.ScanCursor.next(phase,next),complete);
    }

    /**
     * Re-check before processing or reconciling a durable completed inventory,
     * including process restart. This is a local native revision read, not a new
     * cloud snapshot or a claim that the server has not changed since its scan.
     */
    public void validateInventory(String scope,String cursor) throws Exception {
        ContentLanguageSourcePolicy.ScanCursor checkpoint;
        try {checkpoint=ContentLanguageSourcePolicy.completedNativeCursor(scope,cursor);}
        catch(IllegalArgumentException missing){throw new InventoryChangedException();}
        if(checkpoint==null)return;
        String account=accountNamespace();if(!account.equals(trustAccount))resetTrust(account);
        scanNative("library","",1);
        verifyNativeCheckpoint(checkpoint);
        ContentLanguageTrace.event("CONTENT_INVENTORY_VALIDATION","source","native_revisions","scope",traceScope(scope),"identity_match","true","complete","true");
        if(nativeValidations.incrementAndGet()<=6)HostRuntime.log("CONTENT_INVENTORY_NATIVE_REVALIDATED",
            "range=1 native_revisions_match=true cloud_inventory=previously_observed_snapshot atomic_server_snapshot=false");
    }

    private void verifyNativeCheckpoint(ContentLanguageSourcePolicy.ScanCursor checkpoint) throws InventoryChangedException {
        if(checkpoint.nativeKnown && trustRevisionReady && (checkpoint.nativeCloud!=nativeCloudRevision || checkpoint.nativeDownloads!=nativeDownloadRevision)) {
            ContentLanguageTrace.event("CONTENT_INVENTORY_VALIDATION","source","native_revisions","identity_match","false","reason","checkpoint_changed");
            resetTrust(trustAccount);throw new InventoryChangedException();
        }
    }

    private ContentLanguageCache.Page scanRemote(String first,String cursor,int limit,String expectedType,String expectedId,boolean mixedTracks) throws Exception {
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        ContentLanguageSourcePolicy.RemoteCursor page=new ContentLanguageSourcePolicy.RemoteCursor(cursor,first);
        JSONObject response=new JSONObject(readAuthorizedJson(page.url,2*1024*1024));checkJsonErrors(response);
        JSONArray data=response.optJSONArray("data");
        if(data==null || data.length()>limit)throw new IOException("Invalid inventory response page");
        if(!expectedId.isEmpty() && data.length()!=1)throw new IdentityMismatchException();
        ArrayList<ContentLanguageCache.Item> items=new ArrayList<>();List<String> identities=new ArrayList<>();
        for(int i=0;i<data.length();i++) {
            JSONObject entity=data.getJSONObject(i);
            String type=jsonString(entity,"type"),id=jsonString(entity,"id");
            if((!expectedType.isEmpty() && !expectedType.equals(type)) || (!expectedId.isEmpty() && !expectedId.equals(id)))throw new IdentityMismatchException();
            boolean library=type.startsWith("library-");String resource=library?type.substring(8):type;
            if(!ContentLanguageSourcePolicy.libraryId(id))throw new IdentityMismatchException();
            if(!Arrays.asList("songs","albums","artists","playlists").contains(resource)) {
                if(!mixedTracks)throw new IdentityMismatchException();
                // Music videos and other non-song tracks are counted and retained, never
                // coerced into an unrelated song identity merely to claim full coverage.
                items.add(new ContentLanguageCache.Item("unsupported:"+type+":"+id,"","",false,true));
                identities.add(inventoryIdentity(type,id,mixedTracks,page.received+i));continue;
            }
            JSONObject attributes=entity.optJSONObject("attributes");
            String title=attributes==null?"":jsonString(attributes,"name"),artist=attributes==null||"playlists".equals(resource)?"":jsonString(attributes,"artistName"),album=attributes==null?"":jsonString(attributes,"albumName");
            String catalog=library?catalogAssociation(entity,resource):id;
            if(!library && !ContentLanguageSourcePolicy.resourceId(resource,catalog))throw new IdentityMismatchException();
            boolean preserve=library || title.isEmpty(),downloaded=false;
            if(library && "songs".equals(resource)) {
                NativeTrust trust=nativeTrust.get(id);
                if(trust!=null && trust.matches(catalog,title,artist,album)) {preserve=trust.preserve;downloaded=trust.downloaded;}
            }else if(library && ("albums".equals(resource)||"artists".equals(resource))) {
                if(resource.equals("artists"))artist="";
                CollectionAssociation association=association(entity,resource,id);
                rememberAssociation(resource,id,association);
                CollectionAudit trust=remoteCollection(resource,id,catalog,title,artist);
                if(trust!=null){preserve=!trust.qualified;downloaded=trust.downloaded;}
            }
            items.add(new ContentLanguageCache.Item((library?"cloud:":"catalog:"+resource+":")+id,catalog,"",downloaded,preserve,title,artist,
                "songs".equals(resource)?album:"",resource));
            identities.add(inventoryIdentity(type,id,mixedTracks,page.received+i));
        }
        JSONObject meta=response.optJSONObject("meta");int total=meta==null?-1:meta.optInt("total",-1);
        String next;
        try {next=page.advance(jsonString(response,"next"),data.length(),total,limit);}
        catch(IllegalArgumentException e){throw new InventoryChangedException();}
        checkCurrent(account,generation,policy);
        inventoryIndex.page(account,page.token,page.page,identities);
        checkCurrent(account,generation,policy);
        if(next.isEmpty() && expectedId.isEmpty()) {
            inventoryIndex.seal(account,page.token,page.page+1,page.received+data.length());
            verifyRemoteInventory(first,limit,expectedType,mixedTracks,account,generation,policy,page.token);
            if(nativeLibraryComplete && nativeDownloadsComplete)ensureNativeTrust(account);
            checkCurrent(account,generation,policy);
        }
        ContentLanguageTrace.event("CONTENT_INVENTORY_PAGE","source","authorized_read","path",ContentLanguageTrace.path(first),
            "page",Integer.toString(page.page),"count",Integer.toString(items.size()),"total",Integer.toString(total),
            "cursor",ContentLanguageTrace.ref("cursor",next),"complete",Boolean.toString(next.isEmpty()));
        if(pages.incrementAndGet()<=6)HostRuntime.log("CONTENT_INVENTORY_PAGE","source=authorized-library-or-catalog count="+items.size()+" exhausted="+next.isEmpty());
        return new ContentLanguageCache.Page(items,next,next.isEmpty());
    }

    private static String inventoryIdentity(String type,String id,boolean orderedTracks,int position) {
        // A playlist legitimately contains the same recording more than once. Track
        // occurrences use their explicit position; library collections remain unique.
        return (orderedTracks?"position:"+position+":":"")+type+":"+id;
    }

    private void verifyRemoteInventory(String first,int limit,String expectedType,boolean orderedTracks,String account,
            long generation,long policy,String token) throws Exception {
        String cursor="";int pages=0,records=0;
        do {
            checkCurrent(account,generation,policy);
            ContentLanguageSourcePolicy.RemoteCursor page=new ContentLanguageSourcePolicy.RemoteCursor(cursor,first);
            JSONObject response=new JSONObject(readAuthorizedJson(page.url,2*1024*1024));checkJsonErrors(response);
            JSONArray data=response.optJSONArray("data");if(data==null || data.length()>limit)throw new IOException("Invalid inventory validation page");
            List<String> identities=new ArrayList<>();
            for(int i=0;i<data.length();i++) {
                JSONObject entity=data.getJSONObject(i);String type=jsonString(entity,"type"),id=jsonString(entity,"id");
                if((!expectedType.isEmpty() && !expectedType.equals(type)) || !ContentLanguageSourcePolicy.libraryId(id))throw new IdentityMismatchException();
                identities.add(inventoryIdentity(type,id,orderedTracks,page.received+i));
            }
            checkCurrent(account,generation,policy);
            inventoryIndex.verifyPage(account,token,page.page,identities);
            validationPages.incrementAndGet();pages++;records+=data.length();
            ContentLanguageTrace.event("CONTENT_INVENTORY_VALIDATION","source","cloud_second_pass","page",Integer.toString(page.page),
                "count",Integer.toString(data.length()),"path",ContentLanguageTrace.path(first),"identity_match","true");
            JSONObject meta=response.optJSONObject("meta");
            try {cursor=page.advance(jsonString(response,"next"),data.length(),meta==null?-1:meta.optInt("total",-1),limit);}
            catch(IllegalArgumentException changed){throw new InventoryChangedException();}
        }while(!cursor.isEmpty());
        inventoryIndex.verifyComplete(account,token,pages,records);
        checkCurrent(account,generation,policy);
        HostRuntime.log("CONTENT_INVENTORY_DOUBLE_SCAN_OBSERVED","pages="+pages+" occurrences="+records+" identical_ids=true atomic_server_snapshot=false");
    }

    /** A unique official relationship; playParams is accepted only when non-conflicting. */
    private static String catalogAssociation(JSONObject entity,String type) throws Exception {
        String relation="",play="";
        JSONObject relationships=entity.optJSONObject("relationships"),attributes=entity.optJSONObject("attributes");
        JSONObject catalog=relationships==null?null:relationships.optJSONObject("catalog");
        if(catalog!=null) {
            JSONArray data=catalog.optJSONArray("data");
            if(data==null || data.length()!=1 || !jsonString(catalog,"next").isEmpty())return "";
            JSONObject item=data.getJSONObject(0);
            if(!type.equals(jsonString(item,"type")))return "";
            relation=jsonString(item,"id");
            if(!ContentLanguageSourcePolicy.resourceId(type,relation))return "";
        }
        JSONObject params=attributes==null?null:attributes.optJSONObject("playParams");
        if(params!=null)play=jsonString(params,"catalogId");
        if(!play.isEmpty() && !ContentLanguageSourcePolicy.resourceId(type,play))return "";
        if(!relation.isEmpty() && !play.isEmpty() && !relation.equals(play))return "";
        return relation.isEmpty()?play:relation;
    }

    private void resetTrust(String account) {
        nativeTrust.clear();visibleNativeProof.clear();nativeDownloadedMembers.clear();collectionIndices.clear();collectionAudits.clear();collectionAssociations.clear();collectionAssociationBytes=0;
        trustAccount=account;nativeLibraryComplete=false;nativeDownloadsComplete=false;trustRevisionReady=false;
    }
    private void ensureNativeTrust(String account) throws Exception {
        if(!account.equals(trustAccount))resetTrust(account);
        long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        if(!nativeLibraryComplete || !nativeDownloadsComplete) {
            final boolean[] built={false};
            NativeSeed seed=joinRead("native_seed\n"+account+"\n"+generation+"\n"+policy+"\n"+readPreparation()+"\n"+requireProfile().api,account,generation,policy,()->{
                synchronized(shared.lock){if(shared.nativeSeed!=null&&shared.nativeSeed.matches(account,generation,policy))return shared.nativeSeed;}
                resetTrust(account);
                for(String scope:new String[]{"library","downloads"}) {
                    String cursor="";
                    do {ContentLanguageCache.Page page=scanNative(scope,cursor,ContentLanguageCache.PAGE_SIZE);cursor=page.complete?"":page.nextCursor;}while(!cursor.isEmpty());
                }
                verifyNativeTrustRevision(account,generation,policy);checkCurrent(account,generation,policy);
                NativeSeed complete=new NativeSeed(this,account,generation,policy);
                synchronized(shared.lock){shared.nativeSeed=complete;}built[0]=true;return complete;
            });
            checkCurrent(account,generation,policy);
            if(!seed.matches(account,generation,policy))throw new CancellationException();
            if(built[0])return;
            resetTrust(account);nativeTrust.putAll(seed.trust);visibleNativeProof.putAll(seed.visible);nativeDownloadedMembers.addAll(seed.downloaded);
            nativeCloudRevision=seed.cloud;nativeDownloadRevision=seed.downloads;
            nativeLibraryComplete=nativeDownloadsComplete=trustRevisionReady=true;
        }
        verifyNativeTrustRevision(account,generation,policy);
    }
    private void verifyNativeTrustRevision(String account,long generation,long policy)throws Exception {
        probeNativeRevision(account,generation,policy);
    }
    /** A real one-item revision query can validate a durable completed proof
     * without first rebuilding the whole native inventory. */
    private NativeRevision probeNativeRevision(String account,long generation,long policy)throws Exception {
        // Native revision verification re-establishes trust after cold task recovery.
        // Nothing in the module's persistent inventory authorizes an imported item.
        if(!account.equals(trustAccount))resetTrust(account);
        boolean known=trustRevisionReady;
        int cloud=known?nativeCloudRevision:0,downloads=known?nativeDownloadRevision:0;final long evidence;
        synchronized(shared.lock){evidence=shared.nativeEvidenceGeneration;}
        ReadKey key=new ReadKey(account,generation,policy,readPreparation(),
            "native_revision\n"+known+"\n"+cloud+"\n"+downloads+"\n"+evidence,false,false);
        try {
            // Share only a currently executing freshness check. A later call
            // always starts another genuine query; no completed result or TTL
            // can authorize an old inventory revision.
            NativeRevision current=joinRead(key,account,generation,policy,()->{
                checkNativeEvidence(evidence);
                scanNative("library","",1);checkCurrent(account,generation,policy);
                checkNativeEvidence(evidence);
                return new NativeRevision(nativeCloudRevision,nativeDownloadRevision);
            });
            checkNativeEvidence(evidence);
            if(known&&(cloud!=current.cloud || downloads!=current.downloads
                    ||cloud!=nativeCloudRevision || downloads!=nativeDownloadRevision)) {
                resetTrust(account);throw new InventoryChangedException();
            }
            nativeCloudRevision=current.cloud;nativeDownloadRevision=current.downloads;trustRevisionReady=true;
            return current;
        }catch(InventoryChangedException changed){
            resetTrust(account);boolean advanced=false;
            synchronized(shared.lock){
                if(shared.nativeEvidenceGeneration==evidence){
                    shared.nativeEvidenceGeneration++;
                    if(shared.nativeSeed!=null&&shared.nativeSeed.matches(account,generation,policy))shared.nativeSeed=null;
                    shared.proofs.clear();shared.proofScope="";shared.nativeAssociations.clear();shared.lock.notifyAll();
                    advanced=true;
                }
            }
            if(advanced)ContentLanguageRuntime.onLibraryRevisionChanged();
            throw changed;
        }
    }
    private void checkNativeEvidence(long expected)throws InventoryChangedException {
        synchronized(shared.lock){if(expected!=shared.nativeEvidenceGeneration)throw new InventoryChangedException();}
    }
    String maintenanceRevision(java.util.function.BooleanSupplier allowed)throws Exception {
        return withReadPermission(allowed,()->{
            String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
            NativeRevision revision=probeNativeRevision(account,generation,policy);
            checkCurrent(account,generation,policy);return archiveProfile()+":"+revision.cloud+":"+revision.downloads;
        });
    }
    /** Native candidates only, not activated source authority. Maintenance
     * workers must resolve/verify each missing alias before using or fetching it.
     * Association HTTP and full member audits therefore run on the worker lanes,
     * never serially in this page producer. */
    ContentLanguageCache.Page scanMaintenance(String cursor,int limit,java.util.function.BooleanSupplier allowed)throws Exception {
        if(!maintenanceReader||limit<1||limit>ContentLanguageCache.PAGE_SIZE)throw new IllegalArgumentException("Invalid maintenance scan");
        return withReadPermission(allowed,()->{
            String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
            ContentLanguageSourcePolicy.ScanCursor checkpoint=new ContentLanguageSourcePolicy.ScanCursor(cursor);
            if(checkpoint.phase<0||checkpoint.phase>2)throw new UnsupportedScopeException();
            probeNativeRevision(account,generation,policy);verifyNativeCheckpoint(checkpoint);
            List<ContentLanguageCache.Item> items;String next;boolean complete;
            if(checkpoint.phase==0){
                ContentLanguageCache.Page page=scanNative("library",checkpoint.inner,limit);
                items=page.items;next=page.nextCursor;complete=page.complete;
            }else{
                CollectionPage page=readNativeCollections(checkpoint.phase==1?"albums":"artists",false,checkpoint.inner,limit);
                items=new ArrayList<>();for(CollectionRow row:page.rows)
                    items.add(row.item("library:"+row.persistent,row.catalog,row.malformed||!row.supported,row.downloaded));
                next=page.next;complete=page.complete;
            }
            checkCurrent(account,generation,policy);verifyNativeCheckpoint(checkpoint);
            return new ContentLanguageCache.Page(items,ContentLanguageSourcePolicy.ScanCursor.nextNative(
                complete?checkpoint.phase+1:checkpoint.phase,complete?"":next,nativeCloudRevision,nativeDownloadRevision),
                complete&&checkpoint.phase==2);
        });
    }
    /** Fill source evidence even when both translated entries were already on
     * disk. This never fetches names or invents a future observed UI tuple. */
    void prepareMaintenanceRepresentative(ContentLanguageCache.Item canonical,java.util.function.BooleanSupplier allowed)throws Exception {
        if(!maintenanceReader)throw new IllegalStateException("Maintenance source owner required");
        if(canonical==null||!"albums".equals(canonical.resourceType)||canonical.preserveOriginal
                ||!ContentLanguageSourcePolicy.visibleLibraryAlias("albums",canonical.sourceId)||!"u8.E".equals(requireProfile().api))return;
        withReadPermission(allowed,()->{
            MemoScope authority=new MemoScope(readPreparation());long evidence=shared.nativeEvidenceGeneration;
            String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
            Map<String,String> saved=archiveRecord(account,nativeRepresentativeArchiveKey(canonical.sourceId),generation,policy);
            if(saved!=null){
                RepresentativeCandidate candidate=null;
                try{candidate=archivedRepresentativeCandidate(saved);}catch(IOException malformed){sourceArchiveRowRejects.incrementAndGet();}
                if(candidate!=null&&candidateMatchesCanonical(candidate,canonical)){
                    NativeRevision revision=probeNativeRevision(account,generation,policy);
                    if(revision.cloud==archiveInt(saved,"cloud_revision")&&revision.downloads==archiveInt(saved,"download_revision")){
                        Object filter=null;try{filter=openCollectionFilter(candidate.row);if(filter==null)throw new HostBoundaryUnavailableException();}
                        finally{if(filter!=null)call(filter,"d");}
                        authority.check();checkNativeEvidence(evidence);
                        // A prior multi-bucket write may have persisted only
                        // one alias; completing this step requires both keys.
                        requireCandidateWrite(account,candidateRecords(candidate.row,saved),generation,policy,authority,evidence);
                        return null;
                    }
                }
            }
            probeNativeRevision(account,generation,policy);
            // Collection shape/count can reject unsupported or non-single
            // candidates before the whole song/download seed is needed.
            CollectionIndex index=collectionIndexAtCurrentRevision("albums",account,generation,policy);
            CollectionRow row=collectionAlias(index,canonical.sourceId);
            if(!representativeRow(row)||!ContentLanguageSourcePolicy.baselineMatches(canonical.originalTitle,canonical.originalArtist,canonical.originalAlbum,row.title,row.artist,""))return null;
            if(!canonical.catalogId.isEmpty()&&!row.catalog.isEmpty()&&!canonical.catalogId.equals(row.catalog))return null;
            ensureNativeTrust(account);
            CollectionAssociation association=readAssociation(row);String catalog=collectionCatalog(row,association);
            if(!ContentLanguageSourcePolicy.catalogId(catalog)||!canonical.catalogId.isEmpty()&&!canonical.catalogId.equals(catalog))return null;
            if(canonical.sourceId.startsWith("cloud:")&&(association==null||!association.matches(row,catalog)))return null;
            CollectionAudit audit=auditCollection(row,catalog);checkCurrent(account,generation,policy);
            persistNativeRepresentative(row,catalog,audit,account,generation,policy,authority,evidence,true);
            return null;
        });
    }

    /** Worker-only: visible library objects need the same raw native origin proof as a full rebuild. */
    ContentLanguageCache.Item verifiedVisibleItem(ContentLanguageCache.Item observed) throws Exception {
        return withReadPermission(()->true,()->verifiedVisibleItemInternal(observed));
    }
    ContentLanguageCache.Item verifiedVisibleItem(ContentLanguageCache.Item observed,java.util.function.BooleanSupplier allowed) throws Exception {
        return withReadPermission(allowed,()->verifiedVisibleItemInternal(observed));
    }
    private ContentLanguageCache.Item verifiedVisibleItemInternal(ContentLanguageCache.Item observed) throws Exception {
        if(observed.sourceId.equals("catalog:"+observed.resourceType+":"+observed.catalogId))return observed;
        return verifiedVisibleLibrary(observed,false);
    }

    /** A missing display catalog ID is resolved only from native/official source proof on the owner worker. */
    ContentLanguageCache.Item resolveVisibleLibraryItem(ContentLanguageCache.Item observed) throws Exception {
        return withReadPermission(()->true,()->resolveVisibleLibraryItemInternal(observed));
    }
    ContentLanguageCache.Item resolveVisibleLibraryItem(ContentLanguageCache.Item observed,java.util.function.BooleanSupplier allowed) throws Exception {
        return withReadPermission(allowed,()->resolveVisibleLibraryItemInternal(observed));
    }
    private ContentLanguageCache.Item resolveVisibleLibraryItemInternal(ContentLanguageCache.Item observed) throws Exception {
        if(!observed.catalogId.isEmpty()||!ContentLanguageSourcePolicy.visibleLibraryAlias(observed.resourceType,observed.sourceId))return null;
        return verifiedVisibleLibrary(observed,true);
    }

    /** Native membership proof only. The consumer must independently validate
     * both complete original groups through the ordinary official fetch/cache
     * paths before projecting the song title and the album artist. */
    static final class RepresentativeProof {
        final ContentLanguageCache.Item observed,collection,song;
        final long representativeId;
        final int libraryCount;
        private final SharedReads shared;
        private final MemoScope authority;
        private final long nativeEvidenceGeneration;
        RepresentativeProof(ContentLanguageCache.Item observed,ContentLanguageCache.Item collection,ContentLanguageCache.Item song,
                long representativeId,SharedReads shared,MemoScope authority,long nativeEvidenceGeneration) {
            this.observed=observed;this.collection=collection;this.song=song;this.representativeId=representativeId;libraryCount=1;
            this.shared=shared;this.authority=authority;this.nativeEvidenceGeneration=nativeEvidenceGeneration;
        }
        /** Memory-only: task completion does not revoke this frozen evidence,
         * but a detected native change or source namespace change does. */
        boolean current(){
            if(!authority.current())return false;
            synchronized(shared.lock){return nativeEvidenceGeneration==shared.nativeEvidenceGeneration&&authority.current();}
        }
    }
    RepresentativeProof resolveVisibleCollectionRepresentative(ContentLanguageCache.Item observed,long expectedRepresentativeId,
            int expectedLibraryCount,java.util.function.BooleanSupplier allowed)throws Exception {
        return withReadPermission(allowed,()->resolveVisibleCollectionRepresentativeInternal(observed,expectedRepresentativeId,expectedLibraryCount));
    }
    /** Try durable evidence before ordinary album verification rebuilds its
     * native seed. A miss performs no full inventory/member or HTTP read; the
     * caller retains the ordinary verification and complete-proof fallback. */
    RepresentativeProof restoreVisibleCollectionRepresentative(ContentLanguageCache.Item observed,long expectedRepresentativeId,
            int expectedLibraryCount,java.util.function.BooleanSupplier allowed)throws Exception {
        return withReadPermission(allowed,()->{
            if(observed==null||!"albums".equals(observed.resourceType)||observed.preserveOriginal||expectedLibraryCount!=1||expectedRepresentativeId==0
                    ||!observed.originalAlbum.isEmpty()||!ContentLanguageSourcePolicy.visibleLibraryAlias("albums",observed.sourceId)
                    ||!"u8.E".equals(requireProfile().api))return null;
            String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
            return restoreRepresentative(observed,expectedRepresentativeId,expectedLibraryCount,account,generation,policy);
        });
    }
    private RepresentativeProof resolveVisibleCollectionRepresentativeInternal(ContentLanguageCache.Item observed,long expectedRepresentativeId,
            int expectedLibraryCount)throws Exception {
        if(observed==null||!"albums".equals(observed.resourceType)||observed.preserveOriginal||expectedLibraryCount!=1||expectedRepresentativeId==0
                ||!observed.originalAlbum.isEmpty()||!ContentLanguageSourcePolicy.visibleLibraryAlias("albums",observed.sourceId)
                ||!"u8.E".equals(requireProfile().api))return null;
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        RepresentativeProof restored=restoreRepresentative(observed,expectedRepresentativeId,expectedLibraryCount,account,generation,policy);
        if(restored!=null)return restored;
        MemoScope authority=new MemoScope(readPreparation());long evidenceGeneration;
        synchronized(shared.lock){evidenceGeneration=shared.nativeEvidenceGeneration;}
        CollectionIndex index=ensureCollectionIndex("albums");CollectionRow row=null;
        if(observed.sourceId.startsWith("library:")){
            try{row=index.byPersistent.get(Long.parseLong(observed.sourceId.substring("library:".length())));}
            catch(NumberFormatException invalid){return null;}
        }else if(observed.sourceId.startsWith("cloud:"))row=index.byCloud.get(observed.sourceId.substring("cloud:".length()));
        if(row==null||!row.supported||row.malformed||!row.representativeContract||row.libraryCount!=1
                ||row.representativeId!=expectedRepresentativeId||row.nonRepresentativeTitle.isEmpty()
                // The audited album inventory uses converter(false). Never
                // reinterpret a representative-mode native row as canonical.
                ||!row.title.equals(row.nonRepresentativeTitle))return null;
        // The UI hint omits the converter's boolean. Keep normal canonical
        // groups authoritative; only an exact title-only mismatch is eligible.
        if(observed.originalTitle.isEmpty()||observed.originalTitle.equals(row.title)||!observed.originalArtist.equals(row.artist))return null;
        CollectionAssociation link=readAssociation(row);String catalog=collectionCatalog(row,link);
        if(!ContentLanguageSourcePolicy.resourceId("albums",catalog)
                ||!observed.catalogId.isEmpty()&&!observed.catalogId.equals(catalog))return null;
        if(observed.sourceId.startsWith("cloud:")&&(link==null||!link.matches(row,catalog)))return null;
        CollectionAudit audit=auditCollection(row,catalog);checkCurrent(account,generation,policy);
        ContentLanguageCache.Item song=audit.singleMember;
        if(!audit.qualified||audit.members!=1||song==null||song.preserveOriginal||!"songs".equals(song.resourceType)
                ||!song.sourceId.equals("library:"+expectedRepresentativeId)||!ContentLanguageSourcePolicy.catalogId(song.catalogId)
                ||!observed.originalTitle.equals(song.originalTitle))return null;
        // Even a warm membership memo must recheck the current exact native
        // DTO's count, representative PID and canonical original group.
        Object validation=null;
        try{validation=openCollectionFilter(row);if(validation==null)throw new HostBoundaryUnavailableException();}
        finally{if(validation!=null)call(validation,"d");}
        ContentLanguageCache.Item collection=row.item(observed.sourceId,catalog,false,audit.downloaded);
        RepresentativeProof proof=new RepresentativeProof(observed,collection,song,expectedRepresentativeId,shared,authority,evidenceGeneration);
        checkCurrent(account,generation,policy);if(!proof.current())throw new CancellationException();
        persistRepresentative(proof,row,account,generation,policy);
        persistNativeRepresentative(row,catalog,audit,account,generation,policy,authority,evidenceGeneration,false);
        ContentLanguageTrace.event("CONTENT_VISIBLE_REPRESENTATIVE_PROOF","resource",traceResource(collection),"type","albums",
            "source",observed.sourceId.startsWith("cloud:")?"cloud_library":"native_library","reason","SINGLE_NATIVE_MEMBER_VERIFIED",
            "model",ContentLanguageTrace.ref("resource","songs:"+song.catalogId),"count","1","identity_match","true","baseline_mask","6","visual_verified","false");
        return proof;
    }

    private ContentLanguageCache.Item verifiedVisibleLibrary(ContentLanguageCache.Item observed,boolean missingCatalog) throws Exception {
        if("playlists".equals(observed.resourceType))return verifiedPlaylistVisible(observed,missingCatalog);
        if("albums".equals(observed.resourceType)||"artists".equals(observed.resourceType))return verifiedCollectionVisible(observed,missingCatalog);
        if(!"songs".equals(observed.resourceType))return null;
        ensureNativeTrust(accountNamespace());
        if(observed.sourceId.startsWith("opaque:")){
            observed=resolveOpaqueObservation(observed);
            if(observed==null)return null;
        }
        ContentLanguageCache.Item proof=visibleNativeProof.get(proofKey(observed.resourceType,observed.sourceId));
        if(proof==null)proof=readVisibleNativeAlias(observed);
        if(proof==null) {
            visibleSourceRejection(observed,null,"NATIVE_ALIAS_UNAVAILABLE");return null;
        }
        if(!ContentLanguageSourcePolicy.catalogId(proof.catalogId)) {
            visibleSourceRejection(observed,proof,"CATALOG_ID_UNAVAILABLE");return null;
        }
        if(!missingCatalog&&!proof.catalogId.equals(observed.catalogId)) {
            visibleSourceRejection(observed,proof,"CATALOG_ID_MISMATCH");return null;
        }
        if(!ContentLanguageSourcePolicy.baselineMatches(observed.originalTitle,observed.originalArtist,observed.originalAlbum,
                proof.originalTitle,proof.originalArtist,proof.originalAlbum)) {
            visibleSourceRejection(observed,proof,"ORIGINAL_GROUP_MISMATCH");return null;
        }
        return new ContentLanguageCache.Item(observed.sourceId,proof.catalogId,proof.storefront,proof.downloaded,
            proof.preserveOriginal,proof.originalTitle,proof.originalArtist,proof.originalAlbum,proof.resourceType);
    }

    /** A followed official playlist is proved by one authenticated cloud read,
     * never by its native PID, title, or a public/shared globalId alone. Playlist
     * names deliberately have no song artist/album fields; curator UI is separate. */
    private ContentLanguageCache.Item verifiedPlaylistVisible(ContentLanguageCache.Item observed,boolean missingCatalog) throws Exception {
        if(!ContentLanguageSourcePolicy.visibleLibraryAlias("playlists",observed.sourceId)
                ||observed.preserveOriginal||!observed.originalArtist.isEmpty()||!observed.originalAlbum.isEmpty())return null;
        String cloud=observed.sourceId.substring("cloud:".length());
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        checkCurrent(account,generation,policy);
        JSONObject response=new JSONObject(readAuthorizedJson("/v1/me/library/playlists/"+cloud+"?include=catalog",2*1024*1024));
        checkJsonErrors(response);checkCurrent(account,generation,policy);
        JSONArray data=response.optJSONArray("data");
        if(data==null||data.length()!=1||!jsonString(response,"next").isEmpty())throw new IdentityMismatchException();
        JSONObject entity=data.getJSONObject(0);
        if(!"library-playlists".equals(jsonString(entity,"type"))||!cloud.equals(jsonString(entity,"id")))throw new IdentityMismatchException();
        JSONObject attrs=entity.optJSONObject("attributes");
        if(attrs==null||!Boolean.FALSE.equals(attrs.opt("canEdit"))||!Boolean.TRUE.equals(attrs.opt("hasCatalog"))){
            visibleSourceRejection(observed,null,"PLAYLIST_EDITABLE_OR_NO_CATALOG");return null;
        }
        JSONObject relations=entity.optJSONObject("relationships"),relation=relations==null?null:relations.optJSONObject("catalog");
        JSONArray candidates=relation==null?null:relation.optJSONArray("data");
        if(candidates==null||candidates.length()!=1||!jsonString(relation,"next").isEmpty()){
            visibleSourceRejection(observed,null,"PLAYLIST_CATALOG_ASSOCIATION_UNAVAILABLE");return null;
        }
        JSONObject linked=candidates.getJSONObject(0),linkedAttrs=linked.optJSONObject("attributes");
        String kind=jsonString(linkedAttrs,"playlistType");
        // Public user playlists can also have globalId/hasCatalog. They retain
        // the user's own name even when the account cannot edit that playlist.
        if(!Arrays.asList("editorial","personal-mix","external").contains(kind)){
            visibleSourceRejection(observed,null,"PLAYLIST_CATALOG_KIND_UNVERIFIED");return null;
        }
        String catalog=catalogAssociation(entity,"playlists");
        JSONObject params=attrs.optJSONObject("playParams");String global=jsonString(params,"globalId");
        if(params!=null)for(String key:new String[]{"globalId","catalogId"}){
            Object value=params.opt(key);
            if(value!=null&&!(value instanceof String)){
                visibleSourceRejection(observed,null,"PLAYLIST_CATALOG_ASSOCIATION_UNAVAILABLE");return null;
            }
        }
        if(catalog.isEmpty()||(!global.isEmpty()&&!catalog.equals(global))){
            visibleSourceRejection(observed,null,"PLAYLIST_CATALOG_ASSOCIATION_UNAVAILABLE");return null;
        }
        ContentLanguageCache.Item proof=new ContentLanguageCache.Item(observed.sourceId,catalog,observed.storefront,
            false,false,jsonString(attrs,"name"),"","","playlists");
        if(!missingCatalog&&!catalog.equals(observed.catalogId)){
            visibleSourceRejection(observed,proof,"PLAYLIST_CATALOG_ID_MISMATCH");return null;
        }
        if(!ContentLanguageSourcePolicy.baselineMatches(observed.originalTitle,observed.originalArtist,observed.originalAlbum,
                proof.originalTitle,proof.originalArtist,proof.originalAlbum)){
            visibleSourceRejection(observed,proof,"PLAYLIST_ORIGINAL_GROUP_MISMATCH");return null;
        }
        checkCurrent(account,generation,policy);
        ContentLanguageTrace.event("CONTENT_VISIBLE_SOURCE_PROOF","resource",traceResource(proof),
            "type","playlists","source","cloud_library","reason","PLAYLIST_OFFICIAL_ASSOCIATION_VERIFIED",
            "identity_match","true","baseline_mask","7");
        return proof;
    }

    /** Worker-only reverse match against complete current native evidence.
     * An opaque envelope is an origin hint, never authority to use another alias
     * or edition. The ordinary full-group/imported checks still run afterwards. */
    private ContentLanguageCache.Item resolveOpaqueObservation(ContentLanguageCache.Item observed)throws Exception {
        if(!"songs".equals(observed.resourceType)||!observed.sourceId.matches("opaque:[a-f0-9]{64}"))return null;
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        checkCurrent(account,generation,policy);
        ContentLanguageCache.Item resolved=resolveOpaqueFromNativeProof(observed);
        checkCurrent(account,generation,policy);return resolved;
    }
    /** Pure lookup; the caller owns a freshly checked native snapshot. */
    private ContentLanguageCache.Item resolveOpaqueFromNativeProof(ContentLanguageCache.Item observed) {
        String alias=null;
        for(Map.Entry<String,ContentLanguageCache.Item> candidate:visibleNativeProof.entrySet()){
            ContentLanguageCache.Item proof=candidate.getValue();
            if(!"songs".equals(proof.resourceType)||!observed.catalogId.equals(proof.catalogId)||!candidate.getKey().startsWith("songs\n"))continue;
            String current=candidate.getKey().substring(6);
            if(!ContentLanguageSourcePolicy.visibleLibraryAlias("songs",current)||!ContentLanguageMetadataProvenance.matchesSource(observed.sourceId,current))continue;
            if(alias!=null&&!alias.equals(current))return null;alias=current;
        }
        return alias==null?null:new ContentLanguageCache.Item(alias,observed.catalogId,observed.storefront,observed.downloaded,
            observed.preserveOriginal,observed.originalTitle,observed.originalArtist,observed.originalAlbum,observed.resourceType);
    }

    /**
     * A missing inventory alias is not source authorization. Re-read only the
     * exact native PID through the host's separately audited metadata query.
     * Do not publish this single-item proof into the complete inventory index.
     */
    private ContentLanguageCache.Item readVisibleNativeAlias(ContentLanguageCache.Item observed) throws Exception {
        Profile p=requireProfile();
        if(!"u8.E".equals(p.api) || !"H5".equals(p.query) || !"G5.d".equals(p.collectionFilter)
                || !observed.sourceId.startsWith("library:"))return null;
        final long persistent;
        try {persistent=Long.parseLong(observed.sourceId.substring("library:".length()));}
        catch(NumberFormatException invalid){return null;}
        if(persistent==0 || !observed.sourceId.equals("library:"+persistent))return null;
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        Class<?> entityType=type("com.apple.android.medialibrary.library.MediaLibrary$e"),idType=type("G5.d$b");
        Object filter=type(p.collectionFilter).getDeclaredConstructor(entityType,idType,long.class).newInstance(
            entityType.getField("EntityTypeTrack").get(null),idType.getField("ID_TYPE_PID").get(null),persistent);
        Object results=null;boolean deferFilter=false;
        try {
            checkCurrent(account,generation,policy);
            // A8.e.h uses this exact nullable-parameter overload. One PID filter
            // bounds the request; a missing or non-unique result never authorizes.
            Object single=call(readyNativeLibrary(),"d",new Class<?>[]{List.class,type(p.query+".g")},
                Collections.singletonList(filter),null);
            try {results=awaitLibrary(single,p,policy);}
            catch(CancellationException|TimeoutException|InterruptedException unfinished){deferFilter=true;throw unfinished;}
            checkCurrent(account,generation,policy);
            if(results==null)throw new IOException("Empty native visible metadata response");
            ContentLanguageCache.Item proof=null;String reason;int count;
            synchronized(results) {
                if(Boolean.TRUE.equals(call(results,"g")))throw new InventoryChangedException();
                count=((Number)call(results,"getItemCount")).intValue();
                int cloud=((Number)call(results,"l")).intValue(),downloads=((Number)call(results,"k")).intValue();
                if(count<0)throw new InventoryChangedException();
                verifyNativeResult(results,count,cloud,downloads);
                if(count==1) {
                    proof=nativeMember(results,0);
                    if(observed.sourceId.equals(proof.sourceId))reason="NATIVE_ALIAS_FOUND";
                    else {proof=null;reason="NATIVE_PID_MISMATCH";}
                }else reason=count==0?"NATIVE_ALIAS_MISSING":"NATIVE_ALIAS_AMBIGUOUS";
                verifyNativeResult(results,count,cloud,downloads);
            }
            checkCurrent(account,generation,policy);
            // A detached query result may still carry its old revision after a
            // library mutation. Probe the current native revision before use.
            ensureNativeTrust(account);checkCurrent(account,generation,policy);
            ContentLanguageTrace.event("CONTENT_VISIBLE_NATIVE_LOOKUP","resource",traceResource(observed),
                "type",observed.resourceType,"source","native_metadata_pid","reason",reason,
                "count",Integer.toString(count),"preserved",Boolean.toString(proof==null||proof.preserveOriginal));
            return proof;
        } finally {
            if(results!=null)try{call(results,"release");}catch(Exception ignored){}
            // The queued native operation owns the filter until it finishes.
            // After cancellation its existing host finalizer releases that owner.
            if(!deferFilter)call(filter,"d");
        }
    }


    /** Fixed reasons distinguish the refused boundary without exposing source IDs or labels. */
    private static void visibleSourceRejection(ContentLanguageCache.Item observed,ContentLanguageCache.Item proof,String reason) {
        int mask=-1;
        if(proof!=null) {
            mask=(!observed.originalTitle.isEmpty()&&observed.originalTitle.equals(proof.originalTitle)?1:0)
                |(observed.originalArtist.equals(proof.originalArtist)?2:0)
                |(observed.originalAlbum.equals(proof.originalAlbum)?4:0);
        }
        String alias=observed.sourceId.startsWith("library:")?"native_library"
            :observed.sourceId.startsWith("cloud:")?"cloud_library":"unknown";
        ContentLanguageTrace.event("CONTENT_VISIBLE_SOURCE_PROOF","resource",traceResource(observed),
            "type",observed.resourceType,"source",alias,"reason",reason,
            "identity_match",Boolean.toString(proof!=null&&proof.catalogId.equals(observed.catalogId)),
            "baseline_mask",Integer.toString(mask));
    }

    private ContentLanguageCache.Item verifiedCollectionVisible(ContentLanguageCache.Item observed,boolean missingCatalog) throws Exception {
        MemoScope authority=new MemoScope(readPreparation());long evidence=shared.nativeEvidenceGeneration;
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        CollectionIndex index=ensureCollectionIndex(observed.resourceType);CollectionRow row=null;
        if(observed.sourceId.startsWith("library:")) {
            try {long id=Long.parseLong(observed.sourceId.substring("library:".length()));if(id!=0)row=index.byPersistent.get(id);}
            catch(NumberFormatException invalid){return null;}
        }else if(observed.sourceId.startsWith("cloud:"))row=index.byCloud.get(observed.sourceId.substring("cloud:".length()));
        if(row==null){visibleSourceRejection(observed,null,"NATIVE_COLLECTION_ALIAS_UNAVAILABLE");return null;}
        ContentLanguageCache.Item warm=warmVisibleCollectionProof(observed,missingCatalog,row,account,generation,policy);
        if(warm!=null)return warm;
        CollectionAssociation link=readAssociation(row);String catalog=collectionCatalog(row,link);
        ContentLanguageCache.Item baseline=row.item(observed.sourceId,catalog,true,row.downloaded);
        if(!ContentLanguageSourcePolicy.resourceId(observed.resourceType,catalog)){
            visibleSourceRejection(observed,baseline,"COLLECTION_CATALOG_ASSOCIATION_UNAVAILABLE");return null;
        }
        if(!missingCatalog&&!catalog.equals(observed.catalogId)){
            visibleSourceRejection(observed,baseline,"COLLECTION_CATALOG_ID_MISMATCH");return null;
        }
        if(!ContentLanguageSourcePolicy.baselineMatches(observed.originalTitle,observed.originalArtist,observed.originalAlbum,row.title,row.artist,"")){
            visibleSourceRejection(observed,baseline,"COLLECTION_ORIGINAL_GROUP_MISMATCH");return null;
        }
        if(observed.sourceId.startsWith("cloud:") && (link==null || !link.matches(row,catalog))){
            visibleSourceRejection(observed,baseline,"COLLECTION_CLOUD_GROUP_MISMATCH");return null;
        }
        CollectionAudit audit=auditCollection(row,catalog);checkCurrent(account,generation,policy);
        ContentLanguageCache.Item verified=row.item(observed.sourceId,catalog,!audit.qualified,audit.downloaded);
        persistNativeRepresentative(row,catalog,audit,account,generation,policy,authority,evidence,false);
        if(!verified.preserveOriginal)shared.proof(proofScope(account,generation,policy),
            "visible_collection\n"+proofKey(verified.resourceType,verified.sourceId),verified);
        return verified;
    }
    /** Called only after ensureCollectionIndex rechecks native revisions. A
     * completed alias proof is reusable only with its exact full member audit;
     * title matches alone never authorize a changed collection incarnation. */
    private ContentLanguageCache.Item warmVisibleCollectionProof(ContentLanguageCache.Item observed,boolean missingCatalog,
            CollectionRow row,String account,long generation,long policy)throws Exception {
        if(observed.preserveOriginal||row.malformed||!row.supported)return null;
        checkCurrent(account,generation,policy);
        MemoScope authority=new MemoScope(readPreparation());
        String scope=proofScope(account,generation,policy),key="visible_collection\n"+proofKey(observed.resourceType,observed.sourceId);
        ContentLanguageCache.Item proof;long evidenceGeneration;
        synchronized(shared.lock){
            if(!scope.equals(shared.proofScope))return null;
            Object frozen=shared.proofs.get(key);if(!(frozen instanceof ContentLanguageCache.Item))return null;
            proof=(ContentLanguageCache.Item)frozen;evidenceGeneration=shared.nativeEvidenceGeneration;
        }
        if(proof.preserveOriginal||!proof.sourceId.equals(observed.sourceId)||!proof.resourceType.equals(observed.resourceType)
                ||!proof.resourceType.equals(row.type)||!ContentLanguageSourcePolicy.resourceId(row.type,proof.catalogId)
                ||!missingCatalog&&!proof.catalogId.equals(observed.catalogId)
                ||!row.catalog.isEmpty()&&!row.catalog.equals(proof.catalogId)
                ||!ContentLanguageSourcePolicy.baselineMatches(observed.originalTitle,observed.originalArtist,observed.originalAlbum,
                    proof.originalTitle,proof.originalArtist,proof.originalAlbum)
                ||!ContentLanguageSourcePolicy.baselineMatches(proof.originalTitle,proof.originalArtist,proof.originalAlbum,
                    row.title,row.artist,""))return null;
        String raw=ContentLanguageCache.digest(row.type+"\n"+row.persistent+"\n"+row.catalog+"\n"+row.cloud+"\n"+row.title+"\n"+row.artist
            +"\n"+row.contentType+"\n"+row.albumMediaType+"\n"+row.malformed+"\n"+row.supported+"\n"+row.downloaded+"\n"+proof.catalogId
            +"\n"+row.representativeContract+"\n"+row.representativeId+"\n"+row.libraryCount+"\n"+row.nonRepresentativeTitle);
        Object frozen=shared.proof(scope,"audit\n"+raw);
        if(!(frozen instanceof CollectionAudit))return null;
        CollectionAudit audit=(CollectionAudit)frozen;
        if(!audit.qualified||!audit.row.same(row)||!audit.catalog.equals(proof.catalogId)||audit.downloaded!=proof.downloaded)return null;
        checkCurrent(account,generation,policy);
        synchronized(shared.lock){
            authority.check();
            if(evidenceGeneration!=shared.nativeEvidenceGeneration||!scope.equals(shared.proofScope)||shared.proofs.get(key)!=proof)return null;
            return proof;
        }
    }
    private void rememberVisibleProof(String alias,ContentLanguageCache.Item item) throws Exception {
        alias=proofKey(item.resourceType,alias);
        if(visibleNativeProof.size()>=200000 && !visibleNativeProof.containsKey(alias))throw new ContentLanguageInventoryIndex.LimitException();
        ContentLanguageCache.Item previous=visibleNativeProof.get(alias);
        if(previous==null){visibleNativeProof.put(alias,item);return;}
        boolean same=previous.catalogId.equals(item.catalogId) && previous.resourceType.equals(item.resourceType)
            && ContentLanguageSourcePolicy.baselineMatches(previous.originalTitle,previous.originalArtist,previous.originalAlbum,
                item.originalTitle,item.originalArtist,item.originalAlbum);
        if(same && previous.downloaded==item.downloaded && previous.preserveOriginal==item.preserveOriginal)return;
        visibleNativeProof.put(alias,new ContentLanguageCache.Item(item.sourceId,item.catalogId,item.storefront,
            previous.downloaded||item.downloaded,previous.preserveOriginal||item.preserveOriginal||!same,
            item.originalTitle,item.originalArtist,item.originalAlbum,item.resourceType));
    }

    String currentStorefront() throws Exception {
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        String storefront=text(await(requireApi(),requireProfile().storefront,new Class<?>[0],new Object[0]));
        checkCurrent(account,generation,policy);
        if(!storefront.matches("[a-z]{2}"))throw new HostNotReadyException();
        return storefront;
    }

    String readAuthorizedJson(String path,int maximumChars) throws Exception {
        long started=System.nanoTime();String template=ContentLanguageTrace.path(path);
        String request=ContentLanguageTrace.ref("request",UUID.randomUUID().toString());
        ContentLanguageTrace.event("CONTENT_SOURCE_READ","stage","begin","source","authorized_raw","request",request,"path",template);
        try {
            String response=readAuthorizedJsonInternal(path,maximumChars);
            ContentLanguageTrace.event("CONTENT_SOURCE_READ","stage","response_chars","source","authorized_raw","request",request,"path",template,"count",Integer.toString(response.length()),"duration_ms",elapsed(started));
            return response;
        } catch(Exception failure) {ContentLanguageTrace.failure("authorized_raw_read",failure,"request",request,"path",template,"duration_ms",elapsed(started));throw failure;}
    }

    private String readAuthorizedJsonInternal(String path,int maximumChars) throws Exception {
        if(maximumChars<1 || maximumChars>2*1024*1024)throw new IllegalArgumentException("Unbounded response");
        String url=ContentLanguageSourcePolicy.rawReadUrl(path),account=accountNamespace();
        long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        checkCurrent(account,generation,policy);
        MaterialRead material=materialRead.get();if(material!=null)material.permit.check();
        RawReadReuse reuse=rawReadReuse.get();
        String reuseKey=account+"\n"+generation+"\n"+policy+"\n"+ContentLanguageRequestHooks.capabilityEpoch()+"\n"+url;
        if(reuse!=null){
            String cached=reuse.get(reuseKey,maximumChars);
            if(cached!=null){
                checkCurrent(account,generation,policy);
                ContentLanguageTrace.event("CONTENT_SOURCE_READ","stage","reused_verified_read","source","authorized_raw",
                    "path",ContentLanguageTrace.path(path),"cache_hit","true","count",Integer.toString(cached.length()));
                return cached;
            }
        }
        boolean force=material!=null?material.permit.force:reuse!=null&&reuse.force;
        String json=joinRead(new ReadKey(account,generation,policy,readPreparation(),"raw\n"+url+"\n"+maximumChars,force,visibleReader),account,generation,policy,
            ()->readAuthorizedJsonUnshared(url,maximumChars,account,generation,policy));
        checkCurrent(account,generation,policy);if(material!=null)material.permit.check();
        if(json.length()>maximumChars)throw new IOException("Authorized read response too large");
        if(reuse!=null)reuse.put(reuseKey,json);
        return json;
    }
    private String readAuthorizedJsonUnshared(String url,int maximumChars,String account,long generation,long policy)throws Exception {
        MaterialRead material=materialRead.get();RawReadReuse reuse=rawReadReuse.get();
        Profile p=material==null?requireProfile():material.permit.profile;Object client=material==null?requireApi():material.permit.client;
        try(ContentLanguageRequestHooks.Scope scope=ContentLanguageRequestHooks.beginReadOnly(url)) {
            Object raw=type(p.raw).getDeclaredConstructor(String.class,type(CONTINUATION),type(p.api)).newInstance(scope.requestUrl(),null,client);
            if(material==null)requests.incrementAndGet();if(reuse!=null)reuse.reads++;
            Object response=await(raw,"invoke",new Class<?>[0],new Object[0],true);
            checkCurrent(account,generation,policy);
            if(material!=null)material.permit.check();
            if(!scope.finalObserved()) {
                ContentLanguageTrace.event("CONTENT_SOURCE_READ","stage","boundary","source","authorized_raw","path",ContentLanguageTrace.path(url),"observed","false");
                throw new HostBoundaryUnavailableException();
            }
            if(!(response instanceof String))throw new IOException("Empty authorized read response");
            String json=(String)response;
            if(json.length()>maximumChars)throw new IOException("Authorized read response too large");
            String prefix="ERROR handling raw request code: ";
            if(json.startsWith(prefix)) {
                try {checkStatus(Integer.parseInt(json.substring(prefix.length()).trim()));}
                catch(NumberFormatException e){throw new IOException("Invalid host response status");}
                throw new IOException("Host read response failed");
            }
            // Only a successful exact final read may complete the shared flight.
            // Every consumer still validates its own resource envelope/baseline.
            return json;
        }
    }

    private ContentLanguageCache.Page scanCache(String cursor,int limit) throws Exception {
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        ContentLanguageInventorySnapshot snapshots=new ContentLanguageInventorySnapshot(inventoryRoot);
        if(cursor.isEmpty()) {
            cursor=snapshots.save(account,captureCache(account,generation,policy));
            try {checkCurrent(account,generation,policy);}
            catch(Exception stale) {snapshots.discardUnpublished(account,cursor);throw stale;}
        }
        checkCurrent(account,generation,policy);
        ContentLanguageCache.Page result=snapshots.read(account,cursor,limit);
        ContentLanguageTrace.event("CONTENT_INVENTORY_PAGE","source","cache_snapshot","count",Integer.toString(result.items.size()),
            "cursor",ContentLanguageTrace.ref("cursor",result.nextCursor),"complete",Boolean.toString(result.complete));
        return new ContentLanguageCache.Page(result.items,result.complete?"":ContentLanguageSourcePolicy.ScanCursor.next(0,result.nextCursor),result.complete);
    }

    private List<ContentLanguageCache.Item> captureCache(String account,long generation,long policy) throws Exception {
        Class<?> holder=type("com.apple.android.music.mediaapi.repository.MediaApiRepositoryHolder");
        Field instance=holder.getDeclaredField("instance");instance.setAccessible(true);Object existing=instance.get(null);
        if(existing==null || !existing.getClass().getName().equals("com.apple.android.music.mediaapi.repository.MediaApiRepositoryImpl"))throw new HostNotReadyException();
        Field cache=existing.getClass().getDeclaredField("cache");
        Class<?> expected=type("com.apple.android.music.mediaapi.cache.MediaApiCache");
        if(cache.getType()!=expected)throw new HostBoundaryUnavailableException();cache.setAccessible(true);Object database=cache.get(existing);
        if(database==null)throw new HostNotReadyException();
        boolean old=requireProfile().api.equals("s8.F");Class<?> function=type(old?"Ig.l":"Pg.l");
        Method read=type(old?"Gc.C":"Vi.d").getDeclaredMethod(old?"j":"i",expected.getSuperclass(),boolean.class,boolean.class,function);
        if(!Modifier.isStatic(read.getModifiers()) || read.getReturnType()!=Object.class)throw new HostBoundaryUnavailableException();
        AtomicReference<Exception> failure=new AtomicReference<>();
        Object reader=Proxy.newProxyInstance(loader,new Class<?>[]{function},(proxy,method,args)-> {
            if(!method.getName().equals("invoke"))return objectMember(proxy,method,args);
            try{return readCacheSnapshot(args[0],old,account,generation,policy);}
            catch(Exception e){failure.set(e);throw e;}
        });
        Object result;
        try {
            // Existing RoomDatabase owns the connection, thread checks and read-only
            // transaction. No SQLite file is opened independently and no migration,
            // mutation, deletion or account operation is requested.
            result=read.invoke(null,database,true,true,reader);
        } catch(InvocationTargetException e){if(failure.get()!=null)throw failure.get();throw cleanFailure(e.getCause());}
        checkCurrent(account,generation,policy);
        if(!(result instanceof List))throw new HostBoundaryUnavailableException();
        @SuppressWarnings("unchecked") List<ContentLanguageCache.Item> items=(List<ContentLanguageCache.Item>)result;
        return items;
    }

    private List<ContentLanguageCache.Item> readCacheSnapshot(Object connection,boolean old,String account,long generation,long policy) throws Exception {
        String textMethod=old?"F0":"A0",nullMethod=old?"Q":"O",bindLong=old?"z":"y";
        Object schema=call(connection,"L0",new Class<?>[]{String.class},"SELECT identity_hash FROM room_master_table WHERE id = 42");
        try {
            if(!Boolean.TRUE.equals(call(schema,"J0")) || !"eac697c005f5bee97e6bf50de12f65db".equals(text(call(schema,textMethod,new Class<?>[]{int.class},0)))
                || Boolean.TRUE.equals(call(schema,"J0")))throw new HostBoundaryUnavailableException();
        } finally {call(schema,"close");}
        LinkedHashMap<String,ContentLanguageCache.Item> found=new LinkedHashMap<>();long[] estimated={0};int rows=0;
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
        for(String table:new String[]{"cached_entity","cached_recommendation"}) {
            int offset=0;
            while(true) {
                checkCurrent(account,generation,policy);
                // The only two table/column sets are SHA-pinned Room schema v5 facts.
                String sql="SELECT id, type, data FROM "+table+" ORDER BY type, id"+(table.equals("cached_recommendation")?", parentId":"")+" LIMIT ? OFFSET ?";
                Object statement=call(connection,"L0",new Class<?>[]{String.class},sql);int count=0;
                try {
                    call(statement,bindLong,new Class<?>[]{int.class,long.class},1,100L);
                    call(statement,bindLong,new Class<?>[]{int.class,long.class},2,(long)offset);
                    while(Boolean.TRUE.equals(call(statement,"J0"))) {
                        checkCurrent(account,generation,policy);if(System.nanoTime()>=deadline)throw new TimeoutException();count++;rows++;
                        if(count>100 || rows>200000)throw new ContentLanguageInventoryIndex.LimitException();
                        String id=text(call(statement,textMethod,new Class<?>[]{int.class},0));
                        String resource=text(call(statement,textMethod,new Class<?>[]{int.class},1));
                        String json=Boolean.TRUE.equals(call(statement,nullMethod,new Class<?>[]{int.class},2))?"":text(call(statement,textMethod,new Class<?>[]{int.class},2));
                        int before=found.size();
                        if(!json.isEmpty() && json.length()<=2*1024*1024) {
                            try {collectCached(new JSONObject(json),found,estimated,0);}
                            catch(org.json.JSONException malformed){/* Record the unreadable source below. */}
                        }
                        if(found.size()==before && !found.containsKey(resource+":"+id)) {
                            String key="unrecognized:"+ContentLanguageCache.digest(table+":"+resource+":"+id);
                            addCached(found,estimated,key,new ContentLanguageCache.Item(key,"","",false,true));
                        }
                    }
                } finally {call(statement,"close");}
                ContentLanguageTrace.event("CONTENT_INVENTORY_PAGE","source",table,"offset",Integer.toString(offset),"count",Integer.toString(count),
                    "loaded",Integer.toString(found.size()),"complete",Boolean.toString(count<100));
                offset+=count;if(count<100)break;
            }
        }
        checkCurrent(account,generation,policy);
        HostRuntime.log("CONTENT_CACHE_INVENTORY_SNAPSHOT","rows="+rows+" identified_items="+found.size()+" schema=5 transaction=read-only");
        return new ArrayList<>(found.values());
    }

    private static void collectCached(Object raw,Map<String,ContentLanguageCache.Item> found,long[] bytes,int depth) throws Exception {
        if(depth>12)throw new ContentLanguageInventoryIndex.LimitException();
        if(raw instanceof JSONArray) {
            JSONArray array=(JSONArray)raw;if(array.length()>10000)throw new ContentLanguageInventoryIndex.LimitException();
            for(int i=0;i<array.length();i++)collectCached(array.get(i),found,bytes,depth+1);return;
        }
        if(!(raw instanceof JSONObject))return;JSONObject entity=(JSONObject)raw;
        String type=jsonString(entity,"type"),id=jsonString(entity,"id");boolean library=type.startsWith("library-");String resource=library?type.substring(8):type;
        JSONObject attributes=entity.optJSONObject("attributes");
        if(attributes!=null && (library?ContentLanguageSourcePolicy.libraryId(id):ContentLanguageSourcePolicy.resourceId(resource,id))
            && Arrays.asList("songs","albums","artists","playlists").contains(resource)) {
            String catalog=library?catalogAssociation(entity,resource):id;
            ContentLanguageCache.Item item=new ContentLanguageCache.Item((library?"cloud:":"cache:"+resource+":")+id,catalog,"",false,library,
                jsonString(attributes,"name"),"playlists".equals(resource)?"":jsonString(attributes,"artistName"),"songs".equals(resource)?jsonString(attributes,"albumName"):"",resource);
            addCached(found,bytes,type+":"+id,item);
        }
        for(String key:new String[]{"data","relationships","views","results"}) {
            Object child=entity.opt(key);
            if(child instanceof JSONArray)collectCached(child,found,bytes,depth+1);
            else if(child instanceof JSONObject) {
                JSONObject object=(JSONObject)child;
                if(object.has("type") || object.has("data"))collectCached(object,found,bytes,depth+1);
                else {
                    Iterator<String> keys=object.keys();int count=0;
                    while(keys.hasNext()){if(++count>1000)throw new ContentLanguageInventoryIndex.LimitException();collectCached(object.opt(keys.next()),found,bytes,depth+1);}
                }
            }
        }
    }

    private static void addCached(Map<String,ContentLanguageCache.Item> found,long[] bytes,String key,ContentLanguageCache.Item item) throws IOException {
        ContentLanguageCache.Item previous=found.get(key);
        if(previous!=null) {
            if(!previous.catalogId.equals(item.catalogId) || !previous.originalTitle.equals(item.originalTitle)
                || !previous.originalArtist.equals(item.originalArtist) || !previous.originalAlbum.equals(item.originalAlbum))
                found.put(key,new ContentLanguageCache.Item(item.sourceId,item.catalogId,"",false,true,item.originalTitle,item.originalArtist,item.originalAlbum,item.resourceType));
            return;
        }
        bytes[0]+=512L+2L*(item.sourceId.length()+item.catalogId.length()+item.originalTitle.length()+item.originalArtist.length()+item.originalAlbum.length());
        if(found.size()>=100000 || bytes[0]>32L*1024*1024)throw new ContentLanguageInventoryIndex.LimitException();
        found.put(key,item);
    }


    private static String proofKey(String type,String alias){return type+"\n"+alias;}
    private static String collectionKey(String type,long id){return type+"\n"+id;}

    private static final class CollectionRow {
        final String type,catalog,cloud,title,artist,nonRepresentativeTitle;
        final long persistent,representativeId;
        final int offset,contentType,albumMediaType,libraryCount;
        final boolean malformed,supported,downloaded,representativeContract;
        CollectionRow(String type,long persistent,int offset,String catalog,String cloud,String title,String artist,
                int contentType,int albumMediaType,boolean malformed,boolean supported,boolean downloaded,
                String nonRepresentativeTitle,long representativeId,int libraryCount,boolean representativeContract) {
            this.type=type;this.persistent=persistent;this.offset=offset;this.catalog=catalog;this.cloud=cloud;
            this.title=title;this.artist=artist;this.contentType=contentType;this.albumMediaType=albumMediaType;
            this.malformed=malformed;this.supported=supported;this.downloaded=downloaded;
            this.nonRepresentativeTitle=nonRepresentativeTitle;this.representativeId=representativeId;this.libraryCount=libraryCount;this.representativeContract=representativeContract;
        }
        CollectionRow detached(){return this;}
        boolean same(CollectionRow other) {
            return other!=null && persistent==other.persistent && type.equals(other.type) && catalog.equals(other.catalog)
                && cloud.equals(other.cloud) && title.equals(other.title) && artist.equals(other.artist)
                && contentType==other.contentType && albumMediaType==other.albumMediaType
                && malformed==other.malformed && supported==other.supported && downloaded==other.downloaded
                && representativeContract==other.representativeContract&&representativeId==other.representativeId
                &&libraryCount==other.libraryCount&&nonRepresentativeTitle.equals(other.nonRepresentativeTitle);
        }
        ContentLanguageCache.Item item(String alias,String resolved,boolean preserve,boolean pin) {
            return new ContentLanguageCache.Item(alias,resolved,"",pin,preserve,title,artist,"",type);
        }
    }
    private static final class CollectionPage {
        final List<CollectionRow> rows; final String next; final boolean complete;
        CollectionPage(List<CollectionRow> rows,String next,boolean complete){this.rows=rows;this.next=next;this.complete=complete;}
    }
    private static final class CollectionIndex {
        final Map<Long,CollectionRow> byPersistent=new HashMap<>();
        final Map<String,CollectionRow> byCloud=new HashMap<>();
        final Set<String> ambiguousCloud=new HashSet<>();
        long bytes;
        boolean sealed;
        void add(CollectionRow row) throws Exception {
            if(sealed)throw new IllegalStateException("Immutable collection index");
            if(byPersistent.containsKey(row.persistent))throw new InventoryChangedException();
            bytes+=288L+2L*(row.catalog.length()+row.cloud.length()+row.title.length()+row.artist.length()+row.nonRepresentativeTitle.length());
            if(byPersistent.size()>=100000 || bytes>32L*1024*1024)throw new ContentLanguageInventoryIndex.LimitException();
            CollectionRow saved=row.detached();byPersistent.put(saved.persistent,saved);
            if(!saved.cloud.isEmpty() && !ambiguousCloud.contains(saved.cloud)) {
                if(byCloud.put(saved.cloud,saved)!=null){byCloud.remove(saved.cloud);ambiguousCloud.add(saved.cloud);}
            }
        }
    }
    private static final class CollectionAssociation {
        final String catalog,title,artist;
        final boolean valid;
        CollectionAssociation(String catalog,String title,String artist,boolean valid){this.catalog=catalog;this.title=title;this.artist=artist;this.valid=valid;}
        long bytes(String key){return 256L+2L*(key.length()+catalog.length()+title.length()+artist.length());}
        boolean matches(CollectionRow row,String resolved) {
            return valid && catalog.equals(resolved)
                && ContentLanguageSourcePolicy.baselineMatches(title,artist,"",row.title,row.artist,"");
        }
    }
    private static final class CollectionAudit {
        final CollectionRow row; final String catalog; final boolean qualified,downloaded; final int members;
        final ContentLanguageCache.Item singleMember;
        CollectionAudit(CollectionRow row,String catalog,boolean qualified,boolean downloaded,int members) {
            this(row,catalog,qualified,downloaded,members,null);
        }
        CollectionAudit(CollectionRow row,String catalog,boolean qualified,boolean downloaded,int members,ContentLanguageCache.Item singleMember) {
            this.row=row.detached();this.catalog=catalog;this.qualified=qualified;this.downloaded=downloaded;this.members=members;this.singleMember=singleMember;
        }
        ContentLanguageCache.Item nativeItem(){return row.item("library:"+row.persistent,catalog,!qualified,downloaded);}
    }

    private String archiveProfile()throws Exception {
        Profile p=requireProfile();
        return "native-source-v1:"+p.api+":"+p.query+":"+p.inventoryMethod+":"+p.albumInventoryMethod+":"+p.artistInventoryMethod
            +":"+p.albumMembersMethod+":"+p.artistMembersMethod+":"+p.collectionFilter;
    }
    private static String associationArchiveKey(String type,String cloud){return "assoc:"+type+":"+cloud;}
    private static String representativeArchiveKey(String alias){return "representative:albums:"+alias;}
    private static String nativeRepresentativeArchiveKey(String alias){return "native-representative:albums:"+alias;}
    private Map<String,String> archiveRecord(String account,String key,long generation,long policy)throws Exception {
        if(shared.archive==null)return null;
        checkCurrent(account,generation,policy);
        try {
            Map<String,String> value=shared.archive.readProofArchive(account,archiveProfile()).get(key);
            checkCurrent(account,generation,policy);
            if(value==null)sourceArchiveMisses.incrementAndGet();return value;
        }catch(IOException damaged){
            sourceArchiveReadFailures.incrementAndGet();ContentLanguageTrace.failure("source_archive_read",damaged);return null;
        }
    }
    private boolean writeArchive(String account,Map<String,Map<String,String>> values,long generation,long policy,MemoScope scope,long evidence)throws Exception {
        if(shared.archive==null)return false;if(values.isEmpty())return true;
        // The reader/proof supplies the scope captured before acquisition.
        // Disk publication cannot renew authority for an old completed read.
        scope.check();checkNativeEvidence(evidence);checkCurrent(account,generation,policy);
        try {
            String profile=archiveProfile();Map<String,Map<String,String>> previous=shared.archive.readProofArchive(account,profile);
            Map<String,Map<String,String>> changed=new LinkedHashMap<>();
            for(Map.Entry<String,Map<String,String>> entry:values.entrySet())if(!entry.getValue().equals(previous.get(entry.getKey())))changed.put(entry.getKey(),entry.getValue());
            if(changed.isEmpty()){checkCurrent(account,generation,policy);scope.check();checkNativeEvidence(evidence);return true;}
            // Only frozen in-memory authority enters the Store commit guard.
            // Its disk writer never calls a host API, a network check or UI code.
            boolean committed=shared.archive.updateProofArchive(account,profile,changed,Collections.emptySet(),
                ()->scope.current()&&evidence==shared.nativeEvidenceGeneration);
            checkCurrent(account,generation,policy);scope.check();checkNativeEvidence(evidence);
            if(committed){sourceArchiveWrites.addAndGet(changed.size());ContentLanguageTrace.event("CONTENT_SOURCE_ARCHIVE",
                "stage","write","count",Integer.toString(changed.size()),"cache_hit","false");}
            return committed;
        }catch(IOException unavailable){
            sourceArchiveWriteFailures.incrementAndGet();ContentLanguageTrace.failure("source_archive_write",unavailable);
            return false;
        }
    }
    private Map<String,String> archiveBase(String kind,CollectionRow row){
        Map<String,String> values=new LinkedHashMap<>();values.put("schema","1");values.put("kind",kind);
        values.put("cloud_revision",Integer.toString(nativeCloudRevision));values.put("download_revision",Integer.toString(nativeDownloadRevision));
        values.put("row.type",row.type);values.put("row.persistent",Long.toString(row.persistent));values.put("row.offset",Integer.toString(row.offset));
        values.put("row.catalog",row.catalog);values.put("row.cloud",row.cloud);values.put("row.title",row.title);values.put("row.artist",row.artist);
        values.put("row.content_type",Integer.toString(row.contentType));values.put("row.album_media_type",Integer.toString(row.albumMediaType));
        values.put("row.malformed",Boolean.toString(row.malformed));values.put("row.supported",Boolean.toString(row.supported));values.put("row.downloaded",Boolean.toString(row.downloaded));
        values.put("row.non_representative_title",row.nonRepresentativeTitle);values.put("row.representative",Long.toString(row.representativeId));
        values.put("row.library_count",Integer.toString(row.libraryCount));values.put("row.representative_contract",Boolean.toString(row.representativeContract));
        return values;
    }
    private static void archiveItem(Map<String,String> values,String prefix,ContentLanguageCache.Item item){
        values.put(prefix+"type",item.resourceType);values.put(prefix+"source",item.sourceId);values.put(prefix+"catalog",item.catalogId);
        values.put(prefix+"storefront",item.storefront);values.put(prefix+"title",item.originalTitle);values.put(prefix+"artist",item.originalArtist);values.put(prefix+"album",item.originalAlbum);
        values.put(prefix+"downloaded",Boolean.toString(item.downloaded));values.put(prefix+"preserve",Boolean.toString(item.preserveOriginal));
    }
    private static String archiveText(Map<String,String> values,String key,int maximum)throws IOException {
        String value=values.get(key);if(value==null||value.length()>maximum||value.indexOf('\0')>=0)throw new IOException("Invalid source archive field");return value;
    }
    private static long archiveLong(Map<String,String> values,String key)throws IOException {
        String value=archiveText(values,key,24);
        try{long parsed=Long.parseLong(value);if(!Long.toString(parsed).equals(value))throw new NumberFormatException();return parsed;}
        catch(NumberFormatException invalid){throw new IOException("Invalid source archive number");}
    }
    private static int archiveInt(Map<String,String> values,String key)throws IOException {
        long value=archiveLong(values,key);if(value<Integer.MIN_VALUE||value>Integer.MAX_VALUE)throw new IOException("Invalid source archive revision");return (int)value;
    }
    private static boolean archiveFlag(Map<String,String> values,String key)throws IOException {
        String value=archiveText(values,key,5);if("true".equals(value))return true;if("false".equals(value))return false;
        throw new IOException("Invalid source archive flag");
    }
    private static CollectionRow archivedRow(Map<String,String> values,String kind)throws IOException {
        if(!"1".equals(archiveText(values,"schema",8))||!kind.equals(archiveText(values,"kind",32)))throw new IOException("Invalid source archive schema");
        String type=archiveText(values,"row.type",16),catalog=archiveText(values,"row.catalog",64),cloud=archiveText(values,"row.cloud",192);
        long persistent=archiveLong(values,"row.persistent");int offset=archiveInt(values,"row.offset");
        if(!("albums".equals(type)||"artists".equals(type))||persistent==0||offset<0||offset>=100000
                ||!catalog.isEmpty()&&!ContentLanguageSourcePolicy.catalogId(catalog)||!cloud.isEmpty()&&!ContentLanguageSourcePolicy.libraryId(cloud))
            throw new IOException("Invalid source archive identity");
        CollectionRow row=new CollectionRow(type,persistent,offset,catalog,cloud,archiveText(values,"row.title",4096),archiveText(values,"row.artist",4096),
            archiveInt(values,"row.content_type"),archiveInt(values,"row.album_media_type"),archiveFlag(values,"row.malformed"),archiveFlag(values,"row.supported"),archiveFlag(values,"row.downloaded"),
            archiveText(values,"row.non_representative_title",4096),archiveLong(values,"row.representative"),archiveInt(values,"row.library_count"),archiveFlag(values,"row.representative_contract"));
        if(row.malformed||!row.supported||row.title.isEmpty())throw new IOException("Unqualified source archive row");return row;
    }
    private static ContentLanguageCache.Item archivedItem(Map<String,String> values,String prefix)throws IOException {
        String type=archiveText(values,prefix+"type",16),source=archiveText(values,prefix+"source",256),catalog=archiveText(values,prefix+"catalog",64),sf=archiveText(values,prefix+"storefront",2);
        if(!Arrays.asList("songs","albums","artists").contains(type)||!ContentLanguageSourcePolicy.visibleLibraryAlias(type,source)
                ||!catalog.isEmpty()&&!ContentLanguageSourcePolicy.catalogId(catalog)||!sf.isEmpty()&&!sf.matches("[a-z]{2}"))
            throw new IOException("Invalid archived source item");
        return new ContentLanguageCache.Item(source,catalog,sf,archiveFlag(values,prefix+"downloaded"),archiveFlag(values,prefix+"preserve"),
            archiveText(values,prefix+"title",4096),archiveText(values,prefix+"artist",4096),archiveText(values,prefix+"album",4096),type);
    }
    private static boolean sameArchivedItem(ContentLanguageCache.Item first,ContentLanguageCache.Item second){
        return first.sourceId.equals(second.sourceId)&&first.resourceType.equals(second.resourceType)&&first.catalogId.equals(second.catalogId)
            &&first.storefront.equals(second.storefront)&&first.downloaded==second.downloaded&&first.preserveOriginal==second.preserveOriginal
            &&ContentLanguageSourcePolicy.baselineMatches(first.originalTitle,first.originalArtist,first.originalAlbum,second.originalTitle,second.originalArtist,second.originalAlbum);
    }
    private static CollectionAssociation archivedAssociation(Map<String,String> values)throws IOException {
        String catalog=archiveText(values,"association.catalog",64),title=archiveText(values,"association.title",4096),artist=archiveText(values,"association.artist",4096);
        if(!ContentLanguageSourcePolicy.catalogId(catalog)||title.isEmpty())throw new IOException("Invalid archived association");
        return new CollectionAssociation(catalog,title,artist,true);
    }
    private static void archiveAssociation(Map<String,String> record,CollectionAssociation value){
        record.put("association.catalog",value.catalog);record.put("association.title",value.title);record.put("association.artist",value.artist);
    }
    private CollectionAssociation restoredAssociation(CollectionRow row,String account,long generation,long policy)throws Exception {
        Map<String,String> values=archiveRecord(account,associationArchiveKey(row.type,row.cloud),generation,policy);if(values==null)return null;
        try {
            CollectionRow saved=archivedRow(values,"association");CollectionAssociation value=archivedAssociation(values);
            if(!row.same(saved)||!value.matches(row,value.catalog))return null;
            boolean sameRevision=archiveInt(values,"cloud_revision")==nativeCloudRevision&&archiveInt(values,"download_revision")==nativeDownloadRevision;
            // A changed library can still reuse this pure association material
            // when the exact current native row independently names the same
            // catalog ID. Its current full member/source audit is not skipped.
            if(!sameRevision&&(!ContentLanguageSourcePolicy.catalogId(row.catalog)||!row.catalog.equals(value.catalog)))return null;
            if(!row.catalog.isEmpty()&&!row.catalog.equals(value.catalog))return null;
            checkCurrent(account,generation,policy);sourceArchiveAssociationHits.incrementAndGet();
            ContentLanguageTrace.event("CONTENT_SOURCE_ARCHIVE","stage","association","reason",sameRevision?"SAME_NATIVE_REVISION":"EXACT_NATIVE_ROW",
                "cache_hit","true","count","1");return value;
        }catch(IOException damaged){sourceArchiveRowRejects.incrementAndGet();return null;}
    }
    private void persistAssociations(Map<String,CollectionRow> rows,Map<String,CollectionAssociation> values,String account,long generation,long policy,
            MemoScope authority,long evidence)throws Exception {
        if(shared.archive==null)return;Map<String,Map<String,String>> updates=new LinkedHashMap<>();
        for(Map.Entry<String,CollectionAssociation> entry:values.entrySet()){
            CollectionRow row=rows.get(entry.getKey());CollectionAssociation value=entry.getValue();
            if(row==null||row.malformed||!row.supported||!value.valid||!value.matches(row,value.catalog)
                    ||!row.catalog.isEmpty()&&!row.catalog.equals(value.catalog))continue;
            Map<String,String> record=archiveBase("association",row);archiveAssociation(record,value);
            updates.put(associationArchiveKey(row.type,row.cloud),record);
        }
        writeArchive(account,updates,generation,policy,authority,evidence);
    }
    private void persistRepresentative(RepresentativeProof proof,CollectionRow row,String account,long generation,long policy)throws Exception {
        if(shared.archive==null||!proof.current())return;
        Map<String,String> values=archiveBase("representative",row);
        archiveItem(values,"observed.",proof.observed);archiveItem(values,"collection.",proof.collection);archiveItem(values,"song.",proof.song);
        writeArchive(account,Collections.singletonMap(representativeArchiveKey(proof.observed.sourceId),values),generation,policy,proof.authority,proof.nativeEvidenceGeneration);
    }
    /** Native facts are candidates until a later real typed UI observation is
     * checked. They contain no synthesized observed fields or restored scope. */
    private static final class RepresentativeCandidate {
        final CollectionRow row;final ContentLanguageCache.Item collection,song;
        RepresentativeCandidate(CollectionRow row,ContentLanguageCache.Item collection,ContentLanguageCache.Item song){this.row=row;this.collection=collection;this.song=song;}
    }
    private static boolean representativeRow(CollectionRow row){
        return row!=null&&"albums".equals(row.type)&&row.supported&&!row.malformed&&row.representativeContract&&row.libraryCount==1
            &&row.representativeId!=0&&!row.nonRepresentativeTitle.isEmpty()&&row.title.equals(row.nonRepresentativeTitle);
    }
    private static boolean rowAlias(CollectionRow row,String alias){
        return alias.equals("library:"+row.persistent)||!row.cloud.isEmpty()&&alias.equals("cloud:"+row.cloud);
    }
    private static RepresentativeCandidate archivedRepresentativeCandidate(Map<String,String> values)throws IOException {
        CollectionRow row=archivedRow(values,"native-representative");
        ContentLanguageCache.Item collection=archivedItem(values,"collection."),song=archivedItem(values,"song.");
        archiveInt(values,"cloud_revision");archiveInt(values,"download_revision");
        if(!representativeRow(row)||collection.preserveOriginal||song.preserveOriginal||!"albums".equals(collection.resourceType)||!"songs".equals(song.resourceType)
                ||!ContentLanguageSourcePolicy.catalogId(collection.catalogId)||!ContentLanguageSourcePolicy.catalogId(song.catalogId)
                ||!sameArchivedItem(collection,row.item("library:"+row.persistent,collection.catalogId,false,collection.downloaded))
                ||!row.catalog.isEmpty()&&!row.catalog.equals(collection.catalogId)||!song.sourceId.equals("library:"+row.representativeId)
                ||song.originalTitle.isEmpty()||song.originalTitle.equals(row.title))throw new IOException("Invalid native representative candidate");
        return new RepresentativeCandidate(row,collection,song);
    }
    private static boolean candidateMatchesCanonical(RepresentativeCandidate candidate,ContentLanguageCache.Item item){
        return rowAlias(candidate.row,item.sourceId)&&(item.catalogId.isEmpty()||item.catalogId.equals(candidate.collection.catalogId))
            &&ContentLanguageSourcePolicy.baselineMatches(item.originalTitle,item.originalArtist,item.originalAlbum,
                candidate.row.title,candidate.row.artist,"");
    }
    private static Map<String,Map<String,String>> candidateRecords(CollectionRow row,Map<String,String> record){
        Map<String,Map<String,String>> records=new LinkedHashMap<>();
        records.put(nativeRepresentativeArchiveKey("library:"+row.persistent),record);
        if(!row.cloud.isEmpty())records.put(nativeRepresentativeArchiveKey("cloud:"+row.cloud),record);return records;
    }
    private void requireCandidateWrite(String account,Map<String,Map<String,String>> records,long generation,long policy,MemoScope authority,long evidence)throws Exception {
        if(!writeArchive(account,records,generation,policy,authority,evidence))throw new IOException("Native representative candidate was not persisted");
    }
    private void persistNativeRepresentative(CollectionRow row,String catalog,CollectionAudit audit,String account,long generation,long policy,
            MemoScope authority,long evidence,boolean required)throws Exception {
        if(shared.archive==null&&!required)return;
        if(!representativeRow(row)||!audit.qualified||audit.members!=1||!audit.row.same(row)||!audit.catalog.equals(catalog)
                ||!ContentLanguageSourcePolicy.catalogId(catalog))return;
        ContentLanguageCache.Item song=audit.singleMember;
        if(song==null||song.preserveOriginal||!"songs".equals(song.resourceType)||!ContentLanguageSourcePolicy.catalogId(song.catalogId)
                ||!song.sourceId.equals("library:"+row.representativeId)||song.originalTitle.isEmpty()||song.originalTitle.equals(row.title))return;
        authority.check();checkNativeEvidence(evidence);
        Object filter=null;try{filter=openCollectionFilter(row);if(filter==null)throw new HostBoundaryUnavailableException();}
        finally{if(filter!=null)call(filter,"d");}
        authority.check();checkNativeEvidence(evidence);checkCurrent(account,generation,policy);
        Map<String,String> record=archiveBase("native-representative",row);
        archiveItem(record,"collection.",row.item("library:"+row.persistent,catalog,false,audit.downloaded));archiveItem(record,"song.",song);
        Map<String,Map<String,String>> records=candidateRecords(row,record);
        if(required)requireCandidateWrite(account,records,generation,policy,authority,evidence);
        else writeArchive(account,records,generation,policy,authority,evidence);
    }
    private RepresentativeProof restoreRepresentative(ContentLanguageCache.Item observed,long representative,int count,
            String account,long generation,long policy)throws Exception {
        // Freeze authority before reading the archive or touching any host DTO.
        // A completed old read must never acquire a newer client/capability or
        // preparation generation when its candidate is published.
        MemoScope scope=new MemoScope(readPreparation());long evidence=shared.nativeEvidenceGeneration;
        Map<String,String> values=archiveRecord(account,nativeRepresentativeArchiveKey(observed.sourceId),generation,policy);boolean nativeCandidate=values!=null;
        if(values==null)values=archiveRecord(account,representativeArchiveKey(observed.sourceId),generation,policy);if(values==null)return null;
        long started=System.nanoTime();
        try {
            CollectionRow row;ContentLanguageCache.Item original,collection,song;
            if(nativeCandidate){
                RepresentativeCandidate candidate=archivedRepresentativeCandidate(values);row=candidate.row;song=candidate.song;original=observed;
                // Bind this newly observed alias only after its current native
                // PID/cloud relationship and whole actual UI group are checked.
                collection=row.item(observed.sourceId,candidate.collection.catalogId,false,candidate.collection.downloaded);
            }else{
                row=archivedRow(values,"representative");original=archivedItem(values,"observed.");
                collection=archivedItem(values,"collection.");song=archivedItem(values,"song.");
                if(!sameArchivedItem(observed,original))throw new IOException("Archived UI observation changed");
            }
            if(!"albums".equals(row.type)||!"albums".equals(collection.resourceType)
                    ||!"songs".equals(song.resourceType)||collection.preserveOriginal||song.preserveOriginal||original.preserveOriginal
                    ||!collection.sourceId.equals(original.sourceId)||!ContentLanguageSourcePolicy.catalogId(collection.catalogId)
                    ||!ContentLanguageSourcePolicy.catalogId(song.catalogId)||!row.representativeContract||count!=1||row.libraryCount!=1
                    ||row.representativeId!=representative||representative==0||!song.sourceId.equals("library:"+representative)
                    ||row.nonRepresentativeTitle.isEmpty()||!row.title.equals(row.nonRepresentativeTitle)
                    ||!sameArchivedItem(collection,row.item(original.sourceId,collection.catalogId,false,collection.downloaded))
                    ||!row.catalog.isEmpty()&&!row.catalog.equals(collection.catalogId)
                    ||!(original.sourceId.equals("library:"+row.persistent)||!row.cloud.isEmpty()&&original.sourceId.equals("cloud:"+row.cloud))
                    ||!original.catalogId.isEmpty()&&!original.catalogId.equals(collection.catalogId)
                    ||!original.originalAlbum.isEmpty()||original.originalTitle.equals(row.title)||!original.originalTitle.equals(song.originalTitle)
                    ||!original.originalArtist.equals(row.artist))throw new IOException("Archived representative relation refused");
            NativeRevision revision=probeNativeRevision(account,generation,policy);
            if(revision.cloud!=archiveInt(values,"cloud_revision")||revision.downloads!=archiveInt(values,"download_revision")){
                sourceArchiveRevisionRejects.incrementAndGet();ContentLanguageTrace.event("CONTENT_SOURCE_ARCHIVE","stage","cold_restore",
                    "reason","NATIVE_REVISION_CHANGED","cache_hit","false","count","1","duration_ms",elapsed(started));return null;
            }
            // Re-read the real current collection DTO at the saved position;
            // every scalar, representative contract and native revision must
            // still agree. No borrowed DTO/filter crosses this validation.
            Object filter=null;try{filter=openCollectionFilter(row);if(filter==null)throw new HostBoundaryUnavailableException();}
            finally{if(filter!=null)call(filter,"d");}
            scope.check();checkNativeEvidence(evidence);
            RepresentativeProof proof=new RepresentativeProof(observed,collection,song,representative,shared,scope,evidence);
            checkCurrent(account,generation,policy);if(!proof.current())throw new CancellationException();
            sourceArchiveRepresentativeHits.incrementAndGet();ContentLanguageTrace.event("CONTENT_SOURCE_ARCHIVE","stage","cold_restore",
                "reason",nativeCandidate?"UNOBSERVED_NATIVE_CANDIDATE":"EXACT_NATIVE_SNAPSHOT","cache_hit","true","count","1","duration_ms",elapsed(started));return proof;
        }catch(InventoryChangedException changed){
            checkCurrent(account,generation,policy);sourceArchiveRowRejects.incrementAndGet();
            ContentLanguageTrace.event("CONTENT_SOURCE_ARCHIVE","stage","cold_restore","reason","CURRENT_NATIVE_ROW_CHANGED",
                "cache_hit","false","count","1","duration_ms",elapsed(started));return null;
        }catch(IOException malformed){
            sourceArchiveRowRejects.incrementAndGet();ContentLanguageTrace.event("CONTENT_SOURCE_ARCHIVE","stage","cold_restore",
                "reason","ROW_OR_RECORD_REJECTED","cache_hit","false","count","1","duration_ms",elapsed(started));return null;
        }
    }

    private Object nativeQuery(Profile p,String resource,boolean downloads,int offset,int limit) throws Exception {
        // The shared Java g parameter masks distinct native query parameter types.
        // Passing item parameters to the album API can crash before Rx emits an error.
        final String suffix,builderSuffix,setMedia;
        if(resource.equals("songs")){suffix=".f";builderSuffix=".f$a";setMedia="c";}
        else if(resource.equals("albums")){suffix=".a";builderSuffix=".a$b";setMedia="e";}
        else if(resource.equals("artists")){suffix=".b";builderSuffix=".b$a";setMedia="";}
        else throw new HostBoundaryUnavailableException();
        // These collection builder contracts were verified against the installed 6.5.3 DEX.
        // An older profile must not enter native code on a guessed parameter ABI.
        if(!"songs".equals(resource) && !("u8.E".equals(p.api) && "H5".equals(p.query)))
            throw new HostBoundaryUnavailableException();
        Object builder=type(p.query+builderSuffix).getDeclaredConstructor().newInstance();
        if(resource.equals("albums")) {
            // H5.a$b defaults to ALBUM only. The host's complete library query
            // adds COMPILATION with this audited OR-mask setter before paging.
            Class<?> albumKind=type(p.query+".a$a");
            call(builder,"b",new Class<?>[]{albumKind},albumKind.getField("COMPILATION").get(null));
        }
        if(!setMedia.isEmpty()) {
            Class<?> mediaType=type(p.query+".g$c");
            call(builder,setMedia,new Class<?>[]{mediaType},mediaType.getField("MediaTypeSong").get(null));
        }
        Object query=call(builder,"a");
        if(query==null || query.getClass()!=type(p.query+suffix))throw new HostBoundaryUnavailableException();
        Class<?> downloadType=type(p.query+".g$a");
        call(query,p.downloadSetter,new Class<?>[]{downloadType},downloadType.getField(downloads?"Downloaded":"None").get(null));
        Object rangeOwner=call(query,"h");Field field=rangeOwner.getClass().getDeclaredField("b");
        if(field.getType()!=type(RANGE))throw new HostBoundaryUnavailableException();
        field.setAccessible(true);Object old=field.get(rangeOwner);
        field.set(rangeOwner,type(RANGE).getDeclaredConstructor(int.class,int.class).newInstance(offset,limit));
        releasePointer(old);return query;
    }
    private Object readyNativeLibrary() throws Exception {
        Object library=type(LIBRARY).getDeclaredMethod("W").invoke(null);
        if(library==null || !Boolean.TRUE.equals(call(library,"isReady")))throw new HostNotReadyException();
        return library;
    }
    private void verifyNativeResult(Object results,int count,int cloud,int downloads) throws Exception {
        if(Boolean.TRUE.equals(call(results,"g")) || count!=((Number)call(results,"getItemCount")).intValue()
                || cloud!=((Number)call(results,"l")).intValue() || downloads!=((Number)call(results,"k")).intValue())
            throw new InventoryChangedException();
        if(!trustRevisionReady || cloud!=nativeCloudRevision || downloads!=nativeDownloadRevision)
            throw new InventoryChangedException();
    }
    private CollectionRow collectionRow(String resource,Object model,int offset) throws Exception {
        if(model==null)throw new IOException("Missing native collection model");
        long persistent=((Number)call(model,"getPersistentId")).longValue();
        if(persistent==0)throw new IOException("Missing native collection identity");
        int contentType=((Number)call(model,"getContentType")).intValue();
        String name=model.getClass().getName();
        boolean album=resource.equals("albums");
        // The audited native album result factory returns the concrete Album.
        // Keep an exact allowlist; inheritance alone is not a source contract.
        boolean supported=(album
            ?name.equals("com.apple.android.music.model.AlbumCollectionItem") || name.equals("com.apple.android.music.model.Album")
            :name.equals("com.apple.android.music.model.ArtistCollectionItem"))
            && (album?contentType==3||contentType==5:contentType==6||contentType==33);
        String catalog=text(call(model,"getId")),cloud=text(call(model,"getCloudId"));
        String title=text(call(model,"getTitle")),artist=album?text(call(model,"getArtistName")):"";
        boolean malformed=(!catalog.isEmpty() && !ContentLanguageSourcePolicy.resourceId(resource,catalog))
            || (!cloud.isEmpty() && !ContentLanguageSourcePolicy.libraryId(cloud)) || title.isEmpty()
            || title.length()>4096 || artist.length()>4096;
        if(catalog.length()>128)catalog="";if(cloud.length()>192)cloud="";
        if(title.length()>4096)title="";if(artist.length()>4096)artist="";
        int media=album?((Number)call(model,"getAlbumMediaType")).intValue():0;
        String nonRepresentative="";long representative=0;int itemCount=-1;boolean representativeContract=false;
        if(album&&supported&&"u8.E".equals(requireProfile().api)) {
            try {
                Method nonRepresentativeGetter=model.getClass().getMethod("getNonRepresentativeAlbumTitle"),
                    representativeGetter=model.getClass().getMethod("getRepresentativeItemPersistentID"),countGetter=model.getClass().getMethod("getItemCount");
                if(nonRepresentativeGetter.getReturnType()==String.class&&representativeGetter.getReturnType()==long.class&&countGetter.getReturnType()==int.class
                        &&!Modifier.isStatic(nonRepresentativeGetter.getModifiers())&&!Modifier.isStatic(representativeGetter.getModifiers())&&!Modifier.isStatic(countGetter.getModifiers())) {
                    nonRepresentative=text(nonRepresentativeGetter.invoke(model));representative=(Long)representativeGetter.invoke(model);itemCount=(Integer)countGetter.invoke(model);
                    representativeContract=nonRepresentative.length()<=4096&&nonRepresentative.indexOf('\0')<0&&itemCount>=0;
                    if(!representativeContract){nonRepresentative="";representative=0;itemCount=-1;}
                }
            }catch(ReflectiveOperationException unavailable){/* The optional representative ABI cannot weaken ordinary album proof. */}
        }
        return new CollectionRow(resource,persistent,offset,catalog,cloud,title,artist,contentType,media,malformed,supported,
            Boolean.TRUE.equals(call(model,"isDownloaded")),nonRepresentative,representative,itemCount,representativeContract);
    }

    /** Resource-specific native parameters with the shared bounded range contract. */
    private CollectionPage readNativeCollections(String resource,boolean downloadsOnly,String cursor,int limit) throws Exception {
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        Profile p=requireProfile();ContentLanguageSourcePolicy.Cursor position=new ContentLanguageSourcePolicy.Cursor(cursor);
        Object query=nativeQuery(p,resource,downloadsOnly,position.offset,limit),results=null;
        try {
            String method=resource.equals("albums")?p.albumInventoryMethod:p.artistInventoryMethod;
            Object single=call(readyNativeLibrary(),method,new Class<?>[]{type(p.query+".g")},query);
            results=awaitLibrary(single,p,policy);checkCurrent(account,generation,policy);
            if(results==null)throw new IOException("Empty native collection response");
            List<CollectionRow> rows=new ArrayList<>();int count,cloud,downloads;
            synchronized(results) {
                if(Boolean.TRUE.equals(call(results,"g")))throw new InventoryChangedException();
                count=((Number)call(results,"getItemCount")).intValue();
                cloud=((Number)call(results,"l")).intValue();downloads=((Number)call(results,"k")).intValue();
                if(count<0 || count>limit || !position.matches(cloud,downloads))throw new InventoryChangedException();
                verifyNativeResult(results,count,cloud,downloads);
                Set<Long> ids=new HashSet<>();
                for(int i=0;i<count;i++) {
                    CollectionRow row=collectionRow(resource,call(results,"getItemAtIndex",new Class<?>[]{int.class},i),position.offset+i);
                    if(!ids.add(row.persistent))throw new InventoryChangedException();rows.add(row);
                }
                verifyNativeResult(results,count,cloud,downloads);
            }
            checkCurrent(account,generation,policy);
            boolean complete=count<limit;
            ContentLanguageTrace.event("CONTENT_INVENTORY_PAGE","source","native_collection_index","type",resource,
                "scope",downloadsOnly?"downloads":"library","offset",Integer.toString(position.offset),
                "count",Integer.toString(count),"limit",Integer.toString(limit),"complete",Boolean.toString(complete));
            return new CollectionPage(rows,complete?"":ContentLanguageSourcePolicy.Cursor.next(position.offset+count,cloud,downloads),complete);
        } finally {if(results!=null)try{call(results,"release");}catch(Exception ignored){}}
    }

    /** Stores bounded scalar evidence and offsets; never retains host models. */
    private CollectionIndex ensureCollectionIndex(String resource) throws Exception {
        ensureNativeTrust(accountNamespace());
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        return collectionIndexAtCurrentRevision(resource,account,generation,policy);
    }
    private CollectionIndex collectionIndexAtCurrentRevision(String resource,String account,long generation,long policy)throws Exception {
        if(!trustRevisionReady)throw new HostNotReadyException();
        CollectionIndex known=collectionIndices.get(resource);if(known!=null)return known;
        CollectionIndex index=sharedProof(proofScope(account,generation,policy),"index\n"+resource,account,generation,policy,false,()->{
            CollectionIndex value=new CollectionIndex();String cursor="";
            do {
                CollectionPage page=readNativeCollections(resource,false,cursor,ContentLanguageCache.PAGE_SIZE);
                for(CollectionRow row:page.rows)value.add(row);cursor=page.next;
            }while(!cursor.isEmpty());
            value.sealed=true;return value;
        });
        checkCurrent(account,generation,policy);collectionIndices.put(resource,index);return index;
    }
    private static CollectionRow collectionAlias(CollectionIndex index,String source){
        if(source.startsWith("cloud:"))return index.byCloud.get(source.substring("cloud:".length()));
        if(source.startsWith("library:"))try{return index.byPersistent.get(Long.parseLong(source.substring("library:".length())));}
        catch(NumberFormatException malformed){return null;}return null;
    }
    /** Create the native filter while the rechecked real DTO's result is live.
     * No host model or result-borrowed pointer escapes this method. */
    private Object openCollectionFilter(CollectionRow expected) throws Exception {
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        Profile p=requireProfile();Object query=nativeQuery(p,expected.type,false,expected.offset,1),results=null,filter=null;boolean delivered=false;
        try {
            String method=expected.type.equals("albums")?p.albumInventoryMethod:p.artistInventoryMethod;
            results=awaitLibrary(call(readyNativeLibrary(),method,new Class<?>[]{type(p.query+".g")},query),p,policy);
            checkCurrent(account,generation,policy);
            if(results==null)throw new IOException("Missing native collection reread");
            synchronized(results) {
                if(Boolean.TRUE.equals(call(results,"g")))throw new InventoryChangedException();
                int count=((Number)call(results,"getItemCount")).intValue();
                int cloud=((Number)call(results,"l")).intValue(),downloads=((Number)call(results,"k")).intValue();
                verifyNativeResult(results,count,cloud,downloads);
                if(count!=1)throw new InventoryChangedException();
                Object model=call(results,"getItemAtIndex",new Class<?>[]{int.class},0);
                CollectionRow actual=collectionRow(expected.type,model,expected.offset);
                if(!expected.same(actual) || !actual.supported)throw new InventoryChangedException();
                Class<?> filterType=type(p.collectionFilter),view=type("com.apple.android.music.model.CollectionItemView");
                Method factory=filterType.getMethod("a",view);
                if(!Modifier.isStatic(factory.getModifiers()) || factory.getReturnType()!=filterType)throw new HostBoundaryUnavailableException();
                filter=factory.invoke(null,model);
                if(filter==null)throw new HostBoundaryUnavailableException();
                verifyNativeResult(results,count,cloud,downloads);
            }
            checkCurrent(account,generation,policy);delivered=true;return filter;
        } catch(InventoryChangedException changed){shared.clearEvidence();throw changed;}
        finally {
            if(results!=null)try{call(results,"release");}catch(Exception ignored){}
            if(!delivered && filter!=null)call(filter,"d");
        }
    }

    private ContentLanguageCache.Item nativeMember(Object results,int index) throws Exception {
        Object song=call(results,"getItemAtIndex",new Class<?>[]{int.class},index);
        if(song==null)throw new IOException("Missing native collection member");
        long persistent=((Number)call(song,"getPersistentId")).longValue();
        if(persistent==0)throw new IOException("Missing native member identity");
        boolean supported=song.getClass().getName().equals("com.apple.android.music.model.Song")
            && ((Number)call(song,"getContentType")).intValue()==1;
        String catalog=supported?text(call(song,"getSubscriptionStoreId")):"";
        if(!ContentLanguageSourcePolicy.catalogId(catalog))catalog="";
        boolean preserve=!supported || Boolean.TRUE.equals(call(song,"hasCustomLyrics"))
            || Boolean.TRUE.equals(call(song,"isArtistUploadedContent")) || !explicitSubscription(results,index,persistent,catalog);
        return new ContentLanguageCache.Item("library:"+persistent,catalog,"",Boolean.TRUE.equals(call(song,"isDownloaded")),preserve,
            text(call(song,"getTitle")),supported?text(call(song,"getArtistName")):"",supported?text(call(song,"getCollectionName")):"");
    }

    private static final int COLLECTION_MEMBER_LIMIT=ContentLanguageCollectionProof.Limits.DEFAULT.members;
    private static final int COLLECTION_MEMBER_QUERY_LIMIT=COLLECTION_MEMBER_LIMIT+1;

    private <E extends Exception> E traceCollectionInventory(E failure,String reason,
            CollectionRow row,String catalog,int offset,int count,boolean current) {
        // This is the bounded failure lane: ordinary inventory detail can already
        // have exhausted its sampling budget by the failing collection.
        ContentLanguageTrace.failure("native_collection_inventory",failure,"source","native_collection_members",
            "type",row.type,"resource",ContentLanguageTrace.ref("resource",row.type+":"+catalog),
            "model",ContentLanguageTrace.ref("model",row.type+":library:"+row.persistent),
            "reason",reason,"offset",Integer.toString(offset),"count",Integer.toString(count),
            "limit",Integer.toString(COLLECTION_MEMBER_QUERY_LIMIT),"current",Boolean.toString(current));
        return failure;
    }
    private void verifyCollectionResult(Object results,int count,int cloud,int downloads,
            CollectionRow row,String catalog,int offset) throws Exception {
        try {verifyNativeResult(results,count,cloud,downloads);}
        catch(InventoryChangedException failure) {
            String reason=!trustRevisionReady?"member_inventory_unavailable"
                :cloud!=nativeCloudRevision || downloads!=nativeDownloadRevision?"member_inventory_revision_changed"
                :"member_result_snapshot_changed";
            throw traceCollectionInventory(failure,reason,row,catalog,offset,count,trustRevisionReady&&cloud==nativeCloudRevision&&downloads==nativeDownloadRevision);
        }
    }

    /**
     * The audited 6.5.3 member API returns a complete native result, not a
     * continuation page. Request one bounded range with an overflow sentinel;
     * retain its owned result and filter while copying small local chunks.
     */
    private CollectionAudit auditCollection(CollectionRow supplied,String catalog) throws Exception {
        String key=collectionKey(supplied.type,supplied.persistent);CollectionAudit old=collectionAudits.get(key);
        if(old!=null&&old.row.same(supplied)&&old.catalog.equals(catalog))return old;
        if(!supplied.supported)return auditCollectionUnshared(supplied,catalog);
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        String raw=ContentLanguageCache.digest(supplied.type+"\n"+supplied.persistent+"\n"+supplied.catalog+"\n"+supplied.cloud+"\n"+supplied.title+"\n"+supplied.artist
            +"\n"+supplied.contentType+"\n"+supplied.albumMediaType+"\n"+supplied.malformed+"\n"+supplied.supported+"\n"+supplied.downloaded+"\n"+catalog
            +"\n"+supplied.representativeContract+"\n"+supplied.representativeId+"\n"+supplied.libraryCount+"\n"+supplied.nonRepresentativeTitle);
        CollectionAudit value=sharedProof(proofScope(account,generation,policy),"audit\n"+raw,account,generation,policy,false,()->auditCollectionUnshared(supplied,catalog));
        if(!value.row.same(supplied)||!value.catalog.equals(catalog))throw new IdentityMismatchException();
        checkCurrent(account,generation,policy);
        if(collectionAudits.size()>=100000&&!collectionAudits.containsKey(key))throw new ContentLanguageInventoryIndex.LimitException();
        collectionAudits.put(key,value);return value;
    }
    private CollectionAudit auditCollectionUnshared(CollectionRow supplied,String catalog) throws Exception {
        String key=collectionKey(supplied.type,supplied.persistent);
        CollectionAudit old=collectionAudits.get(key);
        if(old!=null && old.row.same(supplied) && old.catalog.equals(catalog))return old;
        if(!supplied.supported) {
            ContentLanguageTrace.event("CONTENT_INVENTORY_VALIDATION","source","native_collection_members","type",supplied.type,
                "complete","false","identity_match","false","preserved","true","reason","unsupported_collection_model");
            return new CollectionAudit(supplied,catalog,false,false,0);
        }
        CollectionRow row=supplied;
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        Profile p=requireProfile();Class<?> filterType=type(p.collectionFilter);
        if(!"u8.E".equals(p.api)||!"H5".equals(p.query))throw new HostBoundaryUnavailableException();
        ContentLanguageCollectionProof.Context context=new ContentLanguageCollectionProof.Context(account,UUID.randomUUID().toString(),nativeCloudRevision,nativeDownloadRevision);
        ContentLanguageCollectionProof proof=new ContentLanguageCollectionProof(context);
        ContentLanguageCollectionProof.Kind kind=row.type.equals("albums")?ContentLanguageCollectionProof.Kind.ALBUM:ContentLanguageCollectionProof.Kind.ARTIST;
        Set<Long> members=new HashSet<>();boolean anyDownload=false;ContentLanguageCache.Item singleMember=null;
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        checkCurrent(account,generation,policy);
        Object filter=openCollectionFilter(row),results=null;boolean deferFilter=false;
        if(filter==null)throw new HostBoundaryUnavailableException();
        int count=-1,cloud=0,downloads=0;
        try {
            checkCurrent(account,generation,policy);
            Object query=nativeQuery(p,"songs",false,0,COLLECTION_MEMBER_QUERY_LIMIT);
            String method=row.type.equals("albums")?p.albumMembersMethod:p.artistMembersMethod;
            Object single=call(readyNativeLibrary(),method,new Class<?>[]{filterType,type(p.query+".g")},filter,query);
            try {results=awaitLibrary(single,p,policy);}
            catch(CancellationException|TimeoutException|InterruptedException unfinished){deferFilter=true;throw unfinished;}
            checkCurrent(account,generation,policy);
            if(results==null)throw new IOException("Empty native membership response");
            synchronized(results) {
                if(Boolean.TRUE.equals(call(results,"g")))throw traceCollectionInventory(new InventoryChangedException(),
                    "member_result_invalidated",row,catalog,0,-1,false);
                count=((Number)call(results,"getItemCount")).intValue();
                cloud=((Number)call(results,"l")).intValue();downloads=((Number)call(results,"k")).intValue();
                if(count<0)throw traceCollectionInventory(new InventoryChangedException(),"invalid_member_count",row,catalog,0,count,
                    trustRevisionReady&&cloud==nativeCloudRevision&&downloads==nativeDownloadRevision);
                verifyCollectionResult(results,count,cloud,downloads,row,catalog,0);
                // A full requested range can be truncated. Never authorize it;
                // the extra sentinel distinguishes exactly-at-cap from overflow.
                if(count>COLLECTION_MEMBER_LIMIT)throw traceCollectionInventory(new ContentLanguageInventoryIndex.LimitException(),
                    "member_snapshot_limit_exceeded",row,catalog,0,count,true);
            }
            for(int offset=0;offset<count;offset+=ContentLanguageCache.PAGE_SIZE) {
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                checkCurrent(account,generation,policy);
                int end=Math.min(count,offset+ContentLanguageCache.PAGE_SIZE);
                synchronized(results) {
                    verifyCollectionResult(results,count,cloud,downloads,row,catalog,offset);
                    for(int i=offset;i<end;i++) {
                        ContentLanguageCache.Item item=nativeMember(results,i);
                        long member=Long.parseLong(item.sourceId.substring("library:".length()));
                        if(!members.add(member))throw traceCollectionInventory(new InventoryChangedException(),
                            "member_identity_duplicated",row,catalog,offset,count,true);
                        ContentLanguageCache.Item global=visibleNativeProof.get(proofKey("songs",item.sourceId));
                        boolean trusted=global!=null && global.catalogId.equals(item.catalogId)
                            && ContentLanguageSourcePolicy.baselineMatches(item.originalTitle,item.originalArtist,item.originalAlbum,
                                global.originalTitle,global.originalArtist,global.originalAlbum);
                        boolean protectedMember=item.preserveOriginal || !trusted || global.preserveOriginal;
                        // Only the exhausted local download query authorizes offline
                        // membership; collection flags and unfiltered Song flags do not.
                        boolean downloaded=global!=null && nativeDownloadedMembers.contains(member);anyDownload|=downloaded;
                        if(count==1&&!protectedMember)singleMember=new ContentLanguageCache.Item(item.sourceId,item.catalogId,item.storefront,
                            downloaded,false,item.originalTitle,item.originalArtist,item.originalAlbum,"songs");
                        ContentLanguageCollectionProof.Member evidence=new ContentLanguageCollectionProof.Member(kind,member,row.persistent,catalog,
                            protectedMember?ContentLanguageCollectionProof.Origin.UNKNOWN:ContentLanguageCollectionProof.Origin.EXPLICIT_SUBSCRIPTION,
                            protectedMember,downloaded);
                        proof.add(context,ContentLanguageCollectionProof.Scan.LIBRARY,evidence);
                        if(downloaded)proof.add(context,ContentLanguageCollectionProof.Scan.DOWNLOADS,evidence);
                    }
                    verifyCollectionResult(results,count,cloud,downloads,row,catalog,offset);
                }
                checkCurrent(account,generation,policy);
                ContentLanguageTrace.event("CONTENT_INVENTORY_PAGE","source","native_collection_members","stage","snapshot_chunk","type",row.type,
                    "resource",ContentLanguageTrace.ref("resource",row.type+":"+catalog),"model",ContentLanguageTrace.ref("model",row.type+":library:"+row.persistent),
                    "offset",Integer.toString(offset),"count",Integer.toString(end-offset),"limit",Integer.toString(ContentLanguageCache.PAGE_SIZE),
                    "total",Integer.toString(count),"complete",Boolean.toString(end==count));
            }
            checkCurrent(account,generation,policy);
        } finally {
            if(results!=null)try{call(results,"release");}catch(Exception ignored){}
            // On cancellation the host operation may still retain the filter;
            // let its own finalizer release it after those references disappear.
            if(!deferFilter)call(filter,"d");
        }
        // A snapshot's own revision may remain fixed while the actual library
        // changes. Re-read this exact collection, including its full raw row and
        // fresh native revisions, after releasing the previous native result.
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        checkCurrent(account,generation,policy);
        Object validation=null;
        try {
            validation=openCollectionFilter(row);
            if(validation==null)throw new HostBoundaryUnavailableException();
        }
        catch(InventoryChangedException changed) {
            throw traceCollectionInventory(changed,"member_final_inventory_changed",row,catalog,count,count,false);
        } finally {if(validation!=null)call(validation,"d");}
        checkCurrent(account,generation,policy);
        proof.complete(context,ContentLanguageCollectionProof.Scan.LIBRARY);
        if(!nativeLibraryComplete || !nativeDownloadsComplete)throw new InventoryChangedException();
        proof.complete(context,ContentLanguageCollectionProof.Scan.DOWNLOADS);
        ContentLanguageCollectionProof.Proof result=proof.lookup(context,kind,row.persistent);
        checkCurrent(account,generation,policy);
        CollectionAudit audit=new CollectionAudit(row,catalog,!row.malformed && ContentLanguageSourcePolicy.resourceId(row.type,catalog)
            && result!=null && result.qualified,anyDownload,members.size(),singleMember);
        if(collectionAudits.size()>=100000 && !collectionAudits.containsKey(key))throw new ContentLanguageInventoryIndex.LimitException();
        collectionAudits.put(key,audit);
        ContentLanguageTrace.event("CONTENT_INVENTORY_VALIDATION","source","native_collection_members","type",row.type,
            "resource",ContentLanguageTrace.ref("resource",row.type+":"+catalog),"model",ContentLanguageTrace.ref("model",row.type+":library:"+row.persistent),
            "count",Integer.toString(members.size()),
            "complete","true","identity_match",Boolean.toString(audit.qualified),"preserved",Boolean.toString(!audit.qualified),
            "reason",audit.qualified?"explicit_members_verified":"member_or_empty_protected");
        return audit;
    }

    private CollectionAssociation association(JSONObject entity,String resource,String expectedId) throws Exception {
        if(entity==null || !("library-"+resource).equals(jsonString(entity,"type")) || !expectedId.equals(jsonString(entity,"id")))
            throw new IdentityMismatchException();
        JSONObject attrs=entity.optJSONObject("attributes");String catalog=catalogAssociation(entity,resource);
        String title=attrs==null?"":jsonString(attrs,"name"),artist=resource.equals("albums")&&attrs!=null?jsonString(attrs,"artistName"):"";
        boolean valid=ContentLanguageSourcePolicy.resourceId(resource,catalog) && !title.isEmpty() && title.length()<=4096 && artist.length()<=4096;
        return new CollectionAssociation(catalog,title.length()>4096?"":title,artist.length()>4096?"":artist,valid);
    }
    private void rememberAssociation(String resource,String id,CollectionAssociation value) throws Exception {
        String key=proofKey(resource,id);CollectionAssociation old=collectionAssociations.get(key);
        if(collectionAssociations.size()>=100000 && old==null)throw new ContentLanguageInventoryIndex.LimitException();
        if(old!=null && (!old.catalog.equals(value.catalog)||!old.title.equals(value.title)||!old.artist.equals(value.artist)))
            value=new CollectionAssociation("","","",false);
        long bytes=collectionAssociationBytes-(old==null?0:old.bytes(key))+value.bytes(key);
        if(bytes>32L*1024*1024)throw new ContentLanguageInventoryIndex.LimitException();
        collectionAssociations.put(key,value);collectionAssociationBytes=bytes;
    }
    private CollectionAssociation readAssociation(CollectionRow row) throws Exception {
        if(row.cloud.isEmpty() || !ContentLanguageSourcePolicy.libraryId(row.cloud))return null;
        MemoScope authority=new MemoScope(readPreparation());long evidence=shared.nativeEvidenceGeneration;
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        String key=proofKey(row.type,row.cloud);CollectionAssociation cached=collectionAssociations.get(key);
        if(cached!=null){persistAssociations(Collections.singletonMap(row.cloud,row),Collections.singletonMap(row.cloud,cached),account,generation,policy,authority,evidence);traceAssociation(row,cached,true);return cached;}
        CollectionAssociation value=sharedProof(proofScope(account,generation,policy),"association\n"+key,account,generation,policy,true,()->{
            CollectionAssociation restored=restoredAssociation(row,account,generation,policy);if(restored!=null)return restored;
            if(visibleReader||maintenanceReader)return visibleAssociation(row,account,generation,policy);
            return singleAssociation(row.type,row.cloud);
        });
        persistAssociations(Collections.singletonMap(row.cloud,row),Collections.singletonMap(row.cloud,value),account,generation,policy,authority,evidence);
        rememberAssociation(row.type,row.cloud,value);traceAssociation(row,value,false);return value;
    }
    private CollectionAssociation singleAssociation(String type,String cloud)throws Exception {
        // Single-resource endpoints accept include, not a collection limit.
        String path="/v1/me/library/"+type+"/"+cloud+"?include=catalog";
        try {
            JSONObject response=new JSONObject(readAuthorizedJson(path,2*1024*1024));checkJsonErrors(response);
            JSONArray data=response.optJSONArray("data");
            if(data==null || data.length()!=1 || !jsonString(response,"next").isEmpty())throw new IdentityMismatchException();
            return association(data.getJSONObject(0),type,cloud);
        }catch(ContentMissingException absent){return new CollectionAssociation("","","",false);}
    }
    /** Batch only exact native cloud identities, after the per-ID proof flight.
     * This transports association evidence; native members, catalog agreement
     * and the whole original field group are still checked by each owner. */
    private CollectionAssociation visibleAssociation(CollectionRow row,String account,long generation,long policy)throws Exception {
        if(!"albums".equals(row.type)&&!"artists".equals(row.type))throw new IdentityMismatchException();
        final long evidence;synchronized(shared.lock){evidence=shared.nativeEvidenceGeneration;}
        ReadKey group=new ReadKey(account,generation,policy,readPreparation(),
            "native_associations\n"+proofScope(account,generation,policy)+"\n"+row.type+"\n"+evidence,false,visibleReader);
        checkJoinedRead(group,account,generation,policy,group.preparation);checkNativeEvidence(evidence);
        final AssociationBatch batch;final ReadFlight<CollectionAssociation> result;final boolean owner;
        synchronized(shared.lock){
            AssociationBatch existing=shared.nativeAssociations.get(group);
            if(existing==null||existing.sealed){
                if(shared.nativeAssociations.size()>=32)throw new IOException("Native association batch capacity unavailable");
                batch=new AssociationBatch(monotonicNanos.getAsLong());shared.nativeAssociations.put(group,batch);owner=true;
            }else{batch=existing;owner=false;}
            ReadFlight<CollectionAssociation> joined=batch.items.get(row.cloud);
            if(joined==null){joined=new ReadFlight<>();batch.items.put(row.cloud,joined);batch.rows.put(row.cloud,row);}
            result=joined;
            if(batch.items.size()>=VISIBLE_BATCH_LIMIT){batch.sealed=true;shared.nativeAssociations.remove(group);}
            shared.lock.notifyAll();
        }
        if(owner){
            Throwable failure=null;Map<String,ReadFlight<CollectionAssociation>> items=null;long started=System.nanoTime();
            try{
                while(true){
                    checkJoinedRead(group,account,generation,policy,group.preparation);checkNativeEvidence(evidence);
                    synchronized(shared.lock){
                        long remaining=batch.deadline-monotonicNanos.getAsLong();
                        if(batch.sealed||remaining<=0){
                            batch.sealed=true;if(shared.nativeAssociations.get(group)==batch)shared.nativeAssociations.remove(group);
                            items=new LinkedHashMap<>(batch.items);break;
                        }
                        TimeUnit.NANOSECONDS.timedWait(shared.lock,remaining);
                    }
                }
                if(items.size()==1){
                    CollectionAssociation value=singleAssociation(row.type,row.cloud);
                    checkJoinedRead(group,account,generation,policy,group.preparation);checkNativeEvidence(evidence);
                    result.value=value;result.done.countDown();
                }else readAssociationBatch(items,batch.rows,row.type,account,generation,policy,group,evidence);
            }catch(Throwable problem){failure=problem;}
            finally{
                synchronized(shared.lock){
                    batch.sealed=true;if(shared.nativeAssociations.get(group)==batch)shared.nativeAssociations.remove(group);
                    if(items==null)items=new LinkedHashMap<>(batch.items);
                }
                int accepted=0;
                for(ReadFlight<CollectionAssociation> item:items.values()){
                    if(item.value!=null&&item.value.valid)accepted++;
                    if(item.done.getCount()!=0){item.failure=failure==null?new ContentMissingException():failure;item.done.countDown();}
                }
                ContentLanguageTrace.event("CONTENT_VISIBLE_BATCH","stage","completed","source","native_association","type",row.type,
                    "total",Integer.toString(items.size()),"count",Integer.toString(accepted),"gaps",Integer.toString(items.size()-accepted),
                    "duration_ms",elapsed(started),"visual_verified","false");
            }
        }else{
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
            while(!result.done.await(100,TimeUnit.MILLISECONDS)){
                checkJoinedRead(group,account,generation,policy,group.preparation);checkNativeEvidence(evidence);
                if(System.nanoTime()>=deadline)throw new TimeoutException("Native association batch timed out");
            }
        }
        checkJoinedRead(group,account,generation,policy,group.preparation);checkNativeEvidence(evidence);
        if(result.failure instanceof Error)throw (Error)result.failure;
        if(result.failure!=null){
            // One disappeared row must not revoke a still-current sibling.
            // Its independent retry retains all existing per-ID proof checks.
            if(!owner&&(result.failure instanceof CancellationException||result.failure instanceof InterruptedException)){
                CollectionAssociation value=singleAssociation(row.type,row.cloud);
                checkJoinedRead(group,account,generation,policy,group.preparation);checkNativeEvidence(evidence);return value;
            }
            throw cleanFailure(result.failure);
        }
        if(result.value==null)throw new ContentMissingException();return result.value;
    }
    private void readAssociationBatch(Map<String,ReadFlight<CollectionAssociation>> items,Map<String,CollectionRow> rows,String type,String account,
            long generation,long policy,ReadKey group,long evidence)throws Exception {
        String path="/v1/me/library/"+type+"?ids="+String.join(",",items.keySet())+"&include=catalog";
        ContentLanguageTrace.event("CONTENT_VISIBLE_BATCH","stage","requested","source","native_association","type",type,
            "count",Integer.toString(items.size()),"visual_verified","false");
        JSONObject response=new JSONObject(readAuthorizedJson(path,2*1024*1024));
        checkJoinedRead(group,account,generation,policy,group.preparation);checkNativeEvidence(evidence);
        Object errors=response.opt("errors");
        if(errors!=null&&!(errors instanceof JSONArray))throw new IOException("Invalid native association errors");
        if(errors instanceof JSONArray)for(int i=0;i<((JSONArray)errors).length();i++){
            try{checkStatus(((JSONArray)errors).getJSONObject(i).optInt("status",500));throw new IOException("Native association response contains errors");}
            catch(ContentMissingException absent){/* A missing ID cannot discard another exact resource. */}
        }
        JSONArray data=response.optJSONArray("data");Object next=response.opt("next");
        if(data==null||data.length()>items.size()||next!=null&&(!(next instanceof String)||!((String)next).isEmpty()))
            throw new IdentityMismatchException();
        Map<String,CollectionAssociation> values=new LinkedHashMap<>();
        for(int i=0;i<data.length();i++){
            JSONObject row=data.getJSONObject(i);String id=jsonString(row,"id");
            if(!("library-"+type).equals(jsonString(row,"type"))||!items.containsKey(id)||values.containsKey(id))
                throw new IdentityMismatchException();
            values.put(id,association(row,type,id));
        }
        // Validate the complete envelope before any member becomes reusable.
        checkJoinedRead(group,account,generation,policy,group.preparation);checkNativeEvidence(evidence);
        persistAssociations(rows,values,account,generation,policy,
            new MemoScope(group.client,group.profile,group.generation,group.policy,group.capability,group.preparation),evidence);
        checkJoinedRead(group,account,generation,policy,group.preparation);checkNativeEvidence(evidence);
        for(Map.Entry<String,ReadFlight<CollectionAssociation>> item:items.entrySet()){
            CollectionAssociation value=values.get(item.getKey());
            item.getValue().value=value==null?new CollectionAssociation("","","",false):value;
            item.getValue().done.countDown();
        }
    }
    private static void traceAssociation(CollectionRow row,CollectionAssociation value,boolean cached) {
        ContentLanguageTrace.event("CONTENT_INVENTORY_VALIDATION","source","native_collection_catalog","type",row.type,
            "model",ContentLanguageTrace.ref("model",row.type+":library:"+row.persistent),"cache_hit",Boolean.toString(cached),
            "identity_match",Boolean.toString(value.valid),"reason",value.valid?"official_catalog_association":"missing_or_ambiguous_association");
    }
    private static String collectionCatalog(CollectionRow row,CollectionAssociation association) {
        if(row.malformed || (association!=null && !association.valid))return "";
        if(association!=null && !association.catalog.isEmpty() && !row.catalog.isEmpty() && !association.catalog.equals(row.catalog))return "";
        return row.catalog.isEmpty()?(association!=null && association.valid?association.catalog:""):row.catalog;
    }
    private CollectionAudit remoteCollection(String resource,String cloud,String catalog,String title,String artist) throws Exception {
        CollectionIndex index=ensureCollectionIndex(resource);CollectionRow row=index.byCloud.get(cloud);
        if(row==null)return null;
        CollectionAssociation value=collectionAssociations.get(proofKey(resource,cloud));
        String resolved=collectionCatalog(row,value);
        if(!resolved.equals(catalog) || value==null || !value.matches(row,resolved)
                || !ContentLanguageSourcePolicy.baselineMatches(title,artist,"",row.title,row.artist,""))return null;
        CollectionAudit audit=auditCollection(row,resolved);
        ContentLanguageCache.Item nativeItem=audit.nativeItem();rememberVisibleProof(nativeItem.sourceId,nativeItem);
        ContentLanguageCache.Item cloudItem=row.item("cloud:"+cloud,resolved,!audit.qualified,audit.downloaded);
        rememberVisibleProof(cloudItem.sourceId,cloudItem);return audit;
    }

    private ContentLanguageCache.Page scanNativeCollections(String resource,boolean downloadsOnly,String cursor,int limit) throws Exception {
        String account=accountNamespace();ensureNativeTrust(account);
        ContentLanguageSourcePolicy.CollectionCursor state=new ContentLanguageSourcePolicy.CollectionCursor(cursor);
        ContentLanguageInventorySnapshot snapshots=new ContentLanguageInventorySnapshot(inventoryRoot);
        if(!state.snapshotCursor.isEmpty())return collectionSnapshotPage(account,resource,state,snapshots,limit);
        long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        // A collection's Downloaded filter may mean "all tracks downloaded".
        // Exhaust the complete native collection index and intersect real member
        // PIDs with the completed local downloaded-Song index instead.
        CollectionPage page=readNativeCollections(resource,false,state.nativeCursor,Math.max(1,limit/2));
        List<ContentLanguageCache.Item> items=new ArrayList<>();int skipped=0;
        CollectionIndex index=ensureCollectionIndex(resource);
        for(CollectionRow row:page.rows) {
            CollectionRow authoritative=index.byPersistent.get(row.persistent);
            if(authoritative==null || !authoritative.same(row))throw new InventoryChangedException();
            if(downloadsOnly) {
                // The preliminary proof publishes no alias. Missing native catalog
                // may be resolved only after a real download intersection is found.
                CollectionAudit membership=auditCollection(row,row.malformed?"":row.catalog);
                if(!membership.downloaded){skipped++;continue;}
            }
            CollectionAssociation link=readAssociation(row);
            String catalog=collectionCatalog(row,link);CollectionAudit audit=auditCollection(row,catalog);
            boolean pin=audit.downloaded;
            ContentLanguageCache.Item nativeItem=row.item("library:"+row.persistent,catalog,!audit.qualified,pin);
            items.add(nativeItem);rememberVisibleProof(nativeItem.sourceId,nativeItem);
            if(!row.cloud.isEmpty() && ContentLanguageSourcePolicy.libraryId(row.cloud)) {
                boolean allowed=index.byCloud.get(row.cloud)==authoritative && link!=null && link.matches(row,catalog) && audit.qualified;
                ContentLanguageCache.Item cloud=row.item("cloud:"+row.cloud,catalog,!allowed,pin);
                items.add(cloud);rememberVisibleProof(cloud.sourceId,cloud);
            }
        }
        checkCurrent(account,generation,policy);
        ContentLanguageTrace.event("CONTENT_INVENTORY_VALIDATION","source","native_collection_selection","type",resource,
            "scope",downloadsOnly?"downloads":"library","count",Integer.toString(items.size()),"total",Integer.toString(page.rows.size()),
            "rejected",Integer.toString(skipped),"reason",downloadsOnly?"download_member_intersection":"full_native_collections");
        String snapshot=snapshots.save(account,items);boolean published=false;
        try {
            checkCurrent(account,generation,policy);
            ContentLanguageSourcePolicy.CollectionCursor staged=new ContentLanguageSourcePolicy.CollectionCursor(
                ContentLanguageSourcePolicy.CollectionCursor.snapshot(page.next,snapshot,page.complete));
            ContentLanguageCache.Page result=collectionSnapshotPage(account,resource,staged,snapshots,limit);published=true;return result;
        }finally{if(!published)snapshots.discardUnpublished(account,snapshot);}
    }
    private ContentLanguageCache.Page collectionSnapshotPage(String account,String resource,ContentLanguageSourcePolicy.CollectionCursor state,
            ContentLanguageInventorySnapshot snapshots,int limit) throws Exception {
        long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        ContentLanguageCache.Page slice=snapshots.read(account,state.snapshotCursor,limit);
        for(ContentLanguageCache.Item item:slice.items)
            if(!resource.equals(item.resourceType) || !(item.sourceId.startsWith("library:")||item.sourceId.startsWith("cloud:")))
                throw new InventoryChangedException();
        checkCurrent(account,generation,policy);
        boolean complete=slice.complete&&state.lastNativePage;
        String next=complete?"":slice.complete?ContentLanguageSourcePolicy.CollectionCursor.nativePage(state.nativeCursor)
            :ContentLanguageSourcePolicy.CollectionCursor.snapshot(state.nativeCursor,slice.nextCursor,state.lastNativePage);
        return new ContentLanguageCache.Page(slice.items,next,complete);
    }

    private static final class NativeTrust {
        final String catalog,title,artist,album;final boolean preserve,downloaded;
        NativeTrust(){catalog=title=artist=album="";preserve=true;downloaded=false;}
        NativeTrust(ContentLanguageCache.Item item){catalog=item.catalogId;title=item.originalTitle;artist=item.originalArtist;album=item.originalAlbum;preserve=item.preserveOriginal;downloaded=item.downloaded;}
        boolean matches(ContentLanguageCache.Item item){return matches(item.catalogId,item.originalTitle,item.originalArtist,item.originalAlbum) && preserve==item.preserveOriginal;}
        boolean matches(String id,String t,String a,String b){return !catalog.isEmpty() && catalog.equals(id) && !title.isEmpty() && title.equals(t) && artist.equals(a) && album.equals(b);}
    }

    private ContentLanguageCache.Page scanNative(String scope,String cursor,int limit) throws Exception {
        if(!"library".equals(scope) && !"downloads".equals(scope)) throw new UnsupportedScopeException();
        if(limit<1 || limit>ContentLanguageCache.PAGE_SIZE) throw new IllegalArgumentException("Invalid inventory page size");
        final String expectedAccount=accountNamespace(); final long generation=accountGeneration.get();
        final long policy=ContentLanguageRuntime.sourceGeneration();
        Profile p=requireProfile();
        Object library=type(LIBRARY).getDeclaredMethod("W").invoke(null);
        if(library==null || !Boolean.TRUE.equals(call(library,"isReady"))) throw new HostNotReadyException();
        if(limit==1&&(cursor==null||cursor.isEmpty()))nativeRevisionProbes.incrementAndGet();
        ContentLanguageSourcePolicy.Cursor checkpoint=new ContentLanguageSourcePolicy.Cursor(cursor);
        Object builder=type(p.query+".f$a").getDeclaredConstructor().newInstance();
        Class<?> mediaType=type(p.query+".g$c");
        Object songType=mediaType.getField("MediaTypeSong").get(null);
        call(builder,"c",new Class<?>[]{mediaType},songType);
        Object query=call(builder,"a");
        Class<?> downloadType=type(p.query+".g$a");
        call(query,p.downloadSetter,new Class<?>[]{downloadType},downloadType.getField("downloads".equals(scope)?"Downloaded":"None").get(null));
        Object rangeOwner=call(query,"h");
        Field rangeField=rangeOwner.getClass().getDeclaredField("b");
        if(rangeField.getType()!=type(RANGE)) throw new IllegalStateException("Range ABI mismatch");
        rangeField.setAccessible(true);
        Object oldRange=rangeField.get(rangeOwner);
        Object range=type(RANGE).getDeclaredConstructor(int.class,int.class).newInstance(checkpoint.offset,limit);
        rangeField.set(rangeOwner,range);
        releasePointer(oldRange);
        Object results=null;
        try {
            // The version-specific entry schedules the genuine read on the host executor.
            Object single=call(library,p.inventoryMethod,new Class<?>[]{type(p.query+".g")},query);
            results=awaitLibrary(single,p,policy);
            checkCurrent(expectedAccount,generation,policy);
            if(results==null) throw new IOException("Empty inventory response");
            int count,cloud,downloads;
            ArrayList<ContentLanguageCache.Item> items=new ArrayList<>();
            // release() synchronizes on this wrapper; keep its native pointer alive while
            // copying the page. A released wrapper returns count=0, which is not an empty library.
            synchronized(results) {
                if(Boolean.TRUE.equals(call(results,"g"))) throw new InventoryChangedException();
                count=((Number)call(results,"getItemCount")).intValue();
                cloud=((Number)call(results,"l")).intValue(); downloads=((Number)call(results,"k")).intValue();
                if(trustRevisionReady && (cloud!=nativeCloudRevision || downloads!=nativeDownloadRevision)) {resetTrust(expectedAccount);throw new InventoryChangedException();}
                if(count<0 || count>limit) throw new IOException("Inventory page exceeded requested range");
                if(!checkpoint.matches(cloud,downloads)) throw new InventoryChangedException();
                Set<String> identities=new HashSet<>();
                for(int i=0;i<count;i++) {
                    Object song=call(results,"getItemAtIndex",new Class<?>[]{int.class},i);
                    if(song==null) throw new IOException("Missing inventory model");
                    boolean supportedSong=song.getClass().getName().equals("com.apple.android.music.model.Song")
                        && ((Number)call(song,"getContentType")).intValue()==1;
                    long persistent=((Number)call(song,"getPersistentId")).longValue();
                    if(persistent==0 || !identities.add(Long.toString(persistent))) throw new IOException("Ambiguous local identity");
                    String catalog=supportedSong?text(call(song,"getSubscriptionStoreId")):"";
                    if(!ContentLanguageSourcePolicy.catalogId(catalog)) catalog="";
                    boolean downloaded="downloads".equals(scope) || Boolean.TRUE.equals(call(song,"isDownloaded"));
                    boolean preserve=!supportedSong || Boolean.TRUE.equals(call(song,"hasCustomLyrics"))
                        || Boolean.TRUE.equals(call(song,"isArtistUploadedContent"))
                        || !explicitSubscription(results,i,persistent,catalog);
                    ContentLanguageCache.Item item=new ContentLanguageCache.Item("library:"+persistent,catalog,"",downloaded,preserve,
                        text(call(song,"getTitle")),supportedSong?text(call(song,"getArtistName")):"",supportedSong?text(call(song,"getCollectionName")):"");
                    items.add(item);
                    if("downloads".equals(scope)) {
                        if(nativeDownloadedMembers.size()>=100000 && !nativeDownloadedMembers.contains(persistent))
                            throw new ContentLanguageInventoryIndex.LimitException();
                        nativeDownloadedMembers.add(persistent);
                    }
                    rememberVisibleProof(item.sourceId,item);
                    ContentLanguageTrace.event("CONTENT_INVENTORY_ITEM","source","native_index","resource",traceResource(item),"type",item.resourceType,
                        "downloaded",Boolean.toString(downloaded),"preserved",Boolean.toString(preserve),"identity_match",Boolean.toString(!catalog.isEmpty()),
                        "reason",preserve?"source_or_custom_protected":"explicit_subscription");
                    if(supportedSong) {
                        String cloudId=text(call(song,"getCloudLibraryUniversalId"));
                        if(ContentLanguageSourcePolicy.libraryId(cloudId)) {
                            rememberVisibleProof("cloud:"+cloudId,item);
                            if(nativeTrust.size()>=100000 && !nativeTrust.containsKey(cloudId))throw new ContentLanguageInventoryIndex.LimitException();
                            NativeTrust known=nativeTrust.get(cloudId),value=new NativeTrust(item);
                            nativeTrust.put(cloudId,known!=null && !known.matches(item)?new NativeTrust():value);
                        }
                    }
                }
                if(Boolean.TRUE.equals(call(results,"g")) || count!=((Number)call(results,"getItemCount")).intValue()
                    || cloud!=((Number)call(results,"l")).intValue() || downloads!=((Number)call(results,"k")).intValue())
                    throw new InventoryChangedException();
            }
            checkCurrent(expectedAccount,generation,policy);
            boolean complete=count<limit;
            nativeCloudRevision=cloud;nativeDownloadRevision=downloads;trustRevisionReady=true;
            if(complete) { if("downloads".equals(scope))nativeDownloadsComplete=true;else nativeLibraryComplete=true; }
            ContentLanguageTrace.event("CONTENT_INVENTORY_PAGE","source","native_index","scope",scope,"offset",Integer.toString(checkpoint.offset),
                "count",Integer.toString(count),"limit",Integer.toString(limit),"complete",Boolean.toString(complete),"identity_match","true");
            if(pages.incrementAndGet()<=6) HostRuntime.log("CONTENT_INVENTORY_PAGE","scope="+scope+" count="+count+" exhausted="+complete+" source=host-native-index");
            return new ContentLanguageCache.Page(items,complete?"":ContentLanguageSourcePolicy.Cursor.next(checkpoint.offset+count,cloud,downloads),complete);
        } finally {
            if(results!=null) try { call(results,"release"); } catch(Exception ignored) {}
            // The range belongs to this query object, whose host finalizer owns deallocation.
            // It is not released here while an asynchronous host operation may still use it.
        }
    }

    @Override public boolean needsRefresh(ContentLanguageCache.Entry entry) {
        return entry==null || entry.extra.version<ContentLanguageCache.Extra.VERSION || entry.extra.retryable;
    }

    /** Optional material preparation only. Each ordinary fetch still proves
     * the complete source group before publishing any display result. */
    void prefetchVisibleCatalog(List<ContentLanguageCache.Item> candidates,String language,
            java.util.function.BooleanSupplier allowed)throws Exception {
        optionalReadPermission(allowed,()->{
            if(candidates==null||candidates.isEmpty()||candidates.get(0)==null)return null;
            String type=candidates.get(0).resourceType;
            if(!visibleCatalogResource(candidates.get(0),type))return null;
            List<ContentLanguageCache.Item> proved=new ArrayList<>();
            for(int n=0;n<Math.min(candidates.size(),32);n++)
                if(visibleCatalogResource(candidates.get(n),type))proved.add(candidates.get(n));
            prefetchVerifiedResources(proved,language,allowed);return null;
        });
    }
    /** Visible observations never poll another lane, grant an alias or start
     * a speculative native scan. Albums require a completed collection audit
     * published by a current lane; only its immutable scalar Item is shared. */
    void prefetchVisibleObserved(List<ContentLanguageCache.Item> candidates,String language,
            java.util.function.BooleanSupplier allowed)throws Exception {
        prefetchVisibleObserved(()->candidates,language,allowed);
    }
    void prefetchVisibleObserved(java.util.function.Supplier<List<ContentLanguageCache.Item>> observations,String language,
            java.util.function.BooleanSupplier allowed)throws Exception {
        optionalReadPermission(allowed,()->{prefetchVisibleObservedInternal(observations,language,allowed);return null;});
    }
    private void prefetchVisibleObservedInternal(java.util.function.Supplier<List<ContentLanguageCache.Item>> observations,String language,
            java.util.function.BooleanSupplier allowed)throws Exception {
        if(observations==null||!allowed.getAsBoolean())return;
        List<ContentLanguageCache.Item> candidates=observations.get();
        if(candidates==null||candidates.isEmpty()||candidates.get(0)==null||!allowed.getAsBoolean())return;
        String type=candidates.get(0).resourceType;
        if(!"songs".equals(type)&&!"albums".equals(type))return;
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        checkCurrent(account,generation,policy);
        List<ContentLanguageCache.Item> proved=new ArrayList<>();boolean nativeChecked=false,nativeReady=false;
        for(int n=0;n<Math.min(candidates.size(),32);n++) {
            if(!allowed.getAsBoolean())return;checkCurrent(account,generation,policy);
            ContentLanguageCache.Item observed=candidates.get(n);
            if(visibleCatalogResource(observed,type)){proved.add(observed);continue;}
            if(observed==null||observed.preserveOriginal||!type.equals(observed.resourceType)
                    ||(!ContentLanguageSourcePolicy.visibleLibraryAlias(type,observed.sourceId)
                        &&!("songs".equals(type)&&observed.sourceId.matches("opaque:[a-f0-9]{64}"))))continue;
            if(!nativeChecked) {
                nativeChecked=true;
                nativeReady=account.equals(trustAccount)&&nativeLibraryComplete&&nativeDownloadsComplete&&trustRevisionReady;
                if(nativeReady)try{ensureNativeTrust(account);checkCurrent(account,generation,policy);}
                catch(InventoryChangedException invalidated){throw invalidated;}
                catch(Exception unavailable){visibleBatchFailure(unavailable);nativeReady=false;}
            }
            if(!nativeReady)continue;
            if(observed.sourceId.startsWith("opaque:")){observed=resolveOpaqueObservation(observed);if(observed==null)continue;}
            ContentLanguageCache.Item proof;
            if("albums".equals(type)){
                Object frozen=shared.proof(proofScope(account,generation,policy),"visible_collection\n"+proofKey(type,observed.sourceId));
                proof=frozen instanceof ContentLanguageCache.Item?(ContentLanguageCache.Item)frozen:null;
            }else proof=visibleNativeProof.get(proofKey(type,observed.sourceId));
            if(proof==null||proof.preserveOriginal||!type.equals(proof.resourceType)
                    ||!ContentLanguageSourcePolicy.resourceId(type,proof.catalogId)
                    ||!observed.catalogId.isEmpty()&&!observed.catalogId.equals(proof.catalogId)
                    ||!ContentLanguageSourcePolicy.baselineMatches(observed.originalTitle,observed.originalArtist,observed.originalAlbum,
                        proof.originalTitle,proof.originalArtist,proof.originalAlbum))continue;
            proved.add(new ContentLanguageCache.Item(observed.sourceId,proof.catalogId,proof.storefront,proof.downloaded,
                false,proof.originalTitle,proof.originalArtist,proof.originalAlbum,type));
        }
        checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return;
        // A refused current observation may not turn into a batch for siblings.
        if(proved.isEmpty()||!proved.get(0).sourceId.equals(candidates.get(0).sourceId))return;
        prefetchVerifiedResources(proved,language,allowed,observations,nativeReady);
    }
    private ReadKey visibleBatchKey(String account,long generation,long policy,String type,String catalog,String storefront,String language)throws Exception {
        return new ReadKey(account,generation,policy,readPreparation(),
            "visible_batch\n"+type+"\n"+catalog+"\n"+storefront+"\n"+language,false,visibleReader);
    }
    private boolean batchMaterialReady(String account,long policy,String type,String id,String storefront,String language){
        String key=account+"\n"+policy+"\n"+storefront+"\n"+type+"\n"+id+"\n"+language;
        Object names=shared.memo("names\n"+key),fields=shared.memo("fields\n"+key+"\nfalse");
        long now=monotonicNanos.getAsLong();
        if(!(names instanceof CachedNames)||!(fields instanceof CachedFields))return false;
        CachedNames n=(CachedNames)names;CachedFields f=(CachedFields)fields;
        return n.scope.current()&&f.scope.current()&&now-n.created>=0&&now-n.created<NAME_CACHE_TTL_NANOS
            &&now-f.created>=0&&now-f.created<NAME_CACHE_TTL_NANOS;
    }
    private boolean batchMaterialReady(VisibleBatchFlight batch,ContentLanguageCache.Item item,String account,long policy){
        return batch.scope.current()
            &&batchMaterialReady(account,policy,item.resourceType,item.catalogId,batch.sourceStorefront,batch.sourceLanguage)
            &&batchMaterialReady(account,policy,item.resourceType,item.catalogId,batch.targetStorefront,batch.targetLanguage);
    }
    /** Claim before dispatching per-resource documents. This closes the race
     * between a batch reservation and another lane starting a singleton read.
     * This method is never called from a material/document executor. */
    private VisibleFetchClaim beginVisibleFetch(ContentLanguageCache.Item item,String language,boolean force,String account,
            long generation,long policy,String storefront)throws Exception {
        if(force||materialRead.get()!=null||(!"songs".equals(item.resourceType)&&!"albums".equals(item.resourceType)))return null;
        ReadKey key=visibleBatchKey(account,generation,policy,item.resourceType,item.catalogId,storefront,language);
        VisibleBatchFlight pending;
        synchronized(shared.lock){
            pending=shared.pendingBatches.get(key);
            shared.individualFetches.put(key,shared.individualFetches.getOrDefault(key,0)+1);
        }
        VisibleFetchClaim claim=new VisibleFetchClaim(key);
        try{
            if(pending!=null&&!batchMaterialReady(pending,item,account,policy)){
                long started=System.nanoTime(),deadline=started+TimeUnit.SECONDS.toNanos(45);
                while(pending.done.getCount()!=0&&!batchMaterialReady(pending,item,account,policy)){
                    checkJoinedRead(key,account,generation,policy,key.preparation);pending.scope.check();
                    java.util.function.BooleanSupplier permitted=materialAllowed.get();
                    if(permitted!=null&&!permitted.getAsBoolean())throw new CancellationException();
                    if(System.nanoTime()>=deadline)break;
                    pending.done.await(100,TimeUnit.MILLISECONDS);
                }
                checkJoinedRead(key,account,generation,policy,key.preparation);
                ContentLanguageTrace.event("CONTENT_VISIBLE_BATCH","stage","joined","type",item.resourceType,
                    "count","1","cache_hit",Boolean.toString(batchMaterialReady(pending,item,account,policy)),
                    "duration_ms",elapsed(started),"visual_verified","false");
            }
            return claim;
        }catch(Exception failure){claim.close();throw failure;}
    }
    private void prefetchVerifiedResources(List<ContentLanguageCache.Item> candidates,String language,
            java.util.function.BooleanSupplier allowed)throws Exception {
        prefetchVerifiedResources(candidates,language,allowed,null,false);
    }
    private void prefetchVerifiedResources(List<ContentLanguageCache.Item> candidates,String language,
            java.util.function.BooleanSupplier allowed,java.util.function.Supplier<List<ContentLanguageCache.Item>> observations,boolean nativeReady)throws Exception {
        if(candidates.isEmpty()||candidates.size()<2&&observations==null||!allowed.getAsBoolean())return;
        String type=candidates.get(0).resourceType;
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        Map<ReadKey,String> reserved=new LinkedHashMap<>();VisibleBatchFlight flight=null;boolean completed=false;
        try {
            checkCurrent(account,generation,policy);
            List<ContentLanguageCache.Item> ready=new ArrayList<>();Set<String> unique=new HashSet<>();
            for(int n=0;n<Math.min(candidates.size(),32);n++){
                ContentLanguageCache.Item item=candidates.get(n);
                if(item==null||item.preserveOriginal||!type.equals(item.resourceType)
                        ||!ContentLanguageSourcePolicy.resourceId(type,item.catalogId)||!unique.add(item.catalogId))continue;
                ready.add(item);
            }
            if(ready.isEmpty()||ready.size()<2&&observations==null||!allowed.getAsBoolean())return;
            Object client=requireApi();String storefront=text(await(client,requireProfile().storefront,new Class<?>[0],new Object[0]));
            if(!storefront.matches("[a-z]{2}"))throw new HostNotReadyException();
            Capability original=capability(client,storefront,account,false,policy);
            String selected=ContentLanguageSourcePolicy.negotiate(language,original.supported),displayStorefront=storefront;
            if(selected.isEmpty())for(String candidate:ContentLanguageSourcePolicy.readStorefrontCandidates(language,storefront)){
                if(candidate.equals(storefront))continue;
                checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return;
                try {
                    Capability alternate=capability(client,candidate,account,false,policy);
                    String tag=ContentLanguageSourcePolicy.negotiate(language,alternate.supported);
                    if(!tag.isEmpty()){selected=tag;displayStorefront=candidate;break;}
                }catch(ContentMissingException|CapabilityUnavailableException absent){/* Singletons remain authoritative. */}
            }
            if(selected.isEmpty()||!allowed.getAsBoolean())return;
            flight=new VisibleBatchFlight(new MemoScope(readPreparation()),storefront,original.defaultLanguage,displayStorefront,selected);
            ContentLanguageCache.Item current=candidates.get(0);
            if(batchMaterialReady(flight,current,account,policy))return;
            if(observations!=null){
                ready=awaitVisibleProofs(observations,current,flight,account,generation,policy,storefront,language,allowed,nativeReady);
                checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return;
            }
            Map<ReadKey,ContentLanguageCache.Item> eligible=new LinkedHashMap<>();
            for(ContentLanguageCache.Item item:ready){
                if(!item.storefront.isEmpty()&&!item.storefront.equals(storefront))continue;
                if(batchMaterialReady(flight,item,account,policy))continue;
                eligible.put(visibleBatchKey(account,generation,policy,type,item.catalogId,storefront,language),item);
            }
            ReadKey currentKey=visibleBatchKey(account,generation,policy,type,current.catalogId,storefront,language);
            long now=monotonicNanos.getAsLong();Map<String,ContentLanguageCache.Item> originals=new LinkedHashMap<>();
            synchronized(shared.lock){
                flight.scope.check();
                if(shared.pendingBatches.containsKey(currentKey)||shared.individualFetches.containsKey(currentKey))return;
                // Select after arbitration, from the full bounded observation
                // snapshot. Selecting eight beforehand strands later lanes.
                for(Map.Entry<ReadKey,ContentLanguageCache.Item> entry:eligible.entrySet()){
                    ReadKey key=entry.getKey();Long previous=shared.batches.get(key);
                    if(shared.pendingBatches.containsKey(key)||shared.individualFetches.containsKey(key)
                            ||previous!=null&&now-previous>=0&&now-previous<VISIBLE_BATCH_RETRY_NANOS)continue;
                    reserved.put(key,entry.getValue().catalogId);originals.put(entry.getValue().catalogId,entry.getValue());
                    if(reserved.size()==VISIBLE_BATCH_LIMIT)break;
                }
                if(reserved.size()<2||!reserved.containsKey(currentKey)||shared.pendingBatches.size()+reserved.size()>128){reserved.clear();return;}
                for(ReadKey key:reserved.keySet())shared.pendingBatches.put(key,flight);
            }
            List<String> ids=new ArrayList<>(reserved.values());
            final String targetStorefront=displayStorefront,targetLanguage=selected;
            boolean same=displayStorefront.equals(storefront)&&selected.equals(original.defaultLanguage);
            int sourcePrepared,targetPrepared;
            try(DocumentTask<Integer> target=same?null:new DocumentTask<>(account,generation,policy,reader->
                    reader.prefetchResourceLanguage(type,ids,targetStorefront,targetLanguage,account,generation,policy,allowed,null))){
                sourcePrepared=prefetchResourceLanguage(type,ids,storefront,original.defaultLanguage,account,generation,policy,allowed,originals);
                targetPrepared=target==null?sourcePrepared:target.get();
            }
            completed=sourcePrepared>=0&&targetPrepared>=0;
        }catch(Exception failure){visibleBatchFailure(failure);}
        finally{
            if(flight!=null&&!reserved.isEmpty()){
                synchronized(shared.lock){
                    for(ReadKey key:reserved.keySet())if(shared.pendingBatches.get(key)==flight){
                        shared.pendingBatches.remove(key);
                        if(completed&&flight.scope.current())shared.batches.put(key,monotonicNanos.getAsLong());
                    }
                    while(shared.batches.size()>128)shared.batches.remove(shared.batches.keySet().iterator().next());
                }
                flight.done.countDown();
            }
        }
    }
    /** One cold miss may collect proofs published by sibling resource lanes
     * for at most one frame. Each wake samples the current visible observations;
     * there is no polling, native scan, transport lease or material task here. */
    private List<ContentLanguageCache.Item> awaitVisibleProofs(java.util.function.Supplier<List<ContentLanguageCache.Item>> observedItems,
            ContentLanguageCache.Item current,VisibleBatchFlight batch,String account,long generation,long policy,
            String storefront,String language,java.util.function.BooleanSupplier allowed,boolean nativeReady)throws Exception {
        String scope=proofScope(account,generation,policy);
        String type=current.resourceType;
        ReadKey currentKey=visibleBatchKey(account,generation,policy,type,current.catalogId,storefront,language);
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(16);
        List<ContentLanguageCache.Item> ready=new ArrayList<>();
        while(true){
            // Runtime takes its own visible-work lock. Never call it or its
            // guard with shared.lock held. The deadline also covers late rows
            // that arrive after the dispatcher's first one-item snapshot.
            batch.scope.check();if(!allowed.getAsBoolean())return Collections.emptyList();
            List<ContentLanguageCache.Item> observations=observedItems.get();
            batch.scope.check();if(!allowed.getAsBoolean()||observations==null||observations.isEmpty())return Collections.emptyList();
            ContentLanguageCache.Item first=observations.get(0);
            if(first==null||!current.sourceId.equals(first.sourceId)||!current.resourceType.equals(first.resourceType)
                    ||!first.catalogId.isEmpty()&&!current.catalogId.equals(first.catalogId)||first.preserveOriginal
                    ||!ContentLanguageSourcePolicy.baselineMatches(current.originalTitle,current.originalArtist,current.originalAlbum,
                        first.originalTitle,first.originalArtist,first.originalAlbum))return Collections.emptyList();
            if(nativeReady&&"songs".equals(type)){
                List<ContentLanguageCache.Item> resolved=new ArrayList<>();
                for(int n=0;n<Math.min(observations.size(),32);n++){
                    ContentLanguageCache.Item observed=observations.get(n);
                    if(observed!=null&&"songs".equals(observed.resourceType)&&observed.sourceId.matches("opaque:[a-f0-9]{64}"))
                        observed=resolveOpaqueFromNativeProof(observed);
                    resolved.add(observed);
                }
                observations=resolved;
            }
            synchronized(shared.lock){
                batch.scope.check();ready.clear();Set<String> unique=new HashSet<>();int available=0;
                for(int n=0;n<Math.min(observations.size(),32);n++){
                    ContentLanguageCache.Item observed=observations.get(n),proof=null;
                    if(visibleCatalogResource(observed,type))proof=observed;
                    else if(nativeReady&&observed!=null&&!observed.preserveOriginal&&type.equals(observed.resourceType)){
                        if(ContentLanguageSourcePolicy.visibleLibraryAlias(type,observed.sourceId)){
                            if("albums".equals(type)&&shared.proofScope.equals(scope)){
                                Object frozen=shared.proofs.get("visible_collection\n"+proofKey(type,observed.sourceId));
                                if(frozen instanceof ContentLanguageCache.Item)proof=(ContentLanguageCache.Item)frozen;
                            }else if("songs".equals(type))proof=visibleNativeProof.get(proofKey(type,observed.sourceId));
                        }
                    }
                    if(proof==null||proof.preserveOriginal||!type.equals(proof.resourceType)||!ContentLanguageSourcePolicy.resourceId(type,proof.catalogId)
                            ||!observed.catalogId.isEmpty()&&!observed.catalogId.equals(proof.catalogId)
                            ||!ContentLanguageSourcePolicy.baselineMatches(observed.originalTitle,observed.originalArtist,observed.originalAlbum,
                                proof.originalTitle,proof.originalArtist,proof.originalAlbum)||!unique.add(proof.catalogId))continue;
                    ready.add(proof);
                    ReadKey key=visibleBatchKey(account,generation,policy,type,proof.catalogId,storefront,language);
                    Long previous=shared.batches.get(key);long now=monotonicNanos.getAsLong();
                    if((proof.storefront.isEmpty()||proof.storefront.equals(storefront))
                            &&!shared.pendingBatches.containsKey(key)&&!shared.individualFetches.containsKey(key)
                            &&!(previous!=null&&now-previous>=0&&now-previous<VISIBLE_BATCH_RETRY_NANOS)
                            &&!batchMaterialReady(batch,proof,account,policy))available++;
                }
                if(materialRead.get()!=null||batchMaterialReady(batch,current,account,policy)
                        ||shared.pendingBatches.containsKey(currentKey)||shared.individualFetches.containsKey(currentKey)
                        ||available>=VISIBLE_BATCH_LIMIT)break;
                long remaining=deadline-System.nanoTime();if(remaining<=0)break;
                TimeUnit.NANOSECONDS.timedWait(shared.lock,remaining);
            }
        }
        return ready;
    }
    private static boolean visibleCatalogSong(ContentLanguageCache.Item item){return visibleCatalogResource(item,"songs");}
    private static boolean visibleCatalogResource(ContentLanguageCache.Item item,String type){
        return ("songs".equals(type)||"albums".equals(type))&&item!=null&&!item.preserveOriginal&&type.equals(item.resourceType)
            &&ContentLanguageSourcePolicy.resourceId(type,item.catalogId)&&item.sourceId.equals("catalog:"+type+":"+item.catalogId);
    }
    private int prefetchResourceLanguage(String type,List<String> ids,String storefront,String language,String account,long generation,long policy,
            java.util.function.BooleanSupplier allowed,Map<String,ContentLanguageCache.Item> originals)throws Exception {
        if(!allowed.getAsBoolean())return -1;
        checkCurrent(account,generation,policy);long started=System.nanoTime();
        MemoScope scope=new MemoScope(readPreparation());
        StringBuilder path=new StringBuilder("/v1/catalog/").append(storefront).append('/').append(type).append("?ids=");
        for(String id:ids){if(path.charAt(path.length()-1)!='=')path.append(',');path.append(id);}
        path.append("&l=").append(language).append("&include=").append("songs".equals(type)?"artists,albums":"artists");
        RawReadReuse previous=rawReadReuse.get(),reuse=previous==null?new RawReadReuse(false):previous;
        int readsBefore=reuse.reads,hitsBefore=reuse.hits;
        if(previous==null)rawReadReuse.set(reuse);
        try {
            ContentLanguageTrace.event("CONTENT_VISIBLE_BATCH","stage","requested","source","authorized_raw","type",type,
                "language",language,"count",Integer.toString(ids.size()),"visual_verified","false");
            JSONObject response=new JSONObject(readAuthorizedJson(path.toString(),2*1024*1024));
            if(response.opt("errors")!=null&&!(response.opt("errors") instanceof JSONArray))throw new IOException("Invalid catalog batch errors");
            checkJsonErrors(response);
            checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return -1;
            JSONArray data=response.optJSONArray("data");Object next=response.opt("next");
            if(data==null||data.length()>ids.size()||next!=null&&(!(next instanceof String)||!((String)next).isEmpty()))
                throw new IOException("Invalid catalog batch envelope");
            Map<String,JSONObject> rows=new LinkedHashMap<>();
            for(int i=0;i<data.length();i++){
                JSONObject row=data.getJSONObject(i);String id=jsonString(row,"id");
                if(!type.equals(jsonString(row,"type"))||!ids.contains(id)||rows.put(id,row)!=null)throw new IdentityMismatchException();
            }
            int prepared=0;
            for(Map.Entry<String,JSONObject> row:rows.entrySet()){
                JSONObject attrs=row.getValue().optJSONObject("attributes");
                if(attrs==null||!boundedBatchField(attrs,"name",true)||!boundedBatchField(attrs,"artistName",true)
                        ||"songs".equals(type)&&!boundedBatchField(attrs,"albumName",true))continue;
                String album="songs".equals(type)?jsonString(attrs,"albumName"):"";
                if(originals!=null){
                    ContentLanguageCache.Item observed=originals.get(row.getKey());
                    if(observed==null||!ContentLanguageSourcePolicy.baselineMatches(observed.originalTitle,observed.originalArtist,observed.originalAlbum,
                            jsonString(attrs,"name"),jsonString(attrs,"artistName"),album))continue;
                }
                ContentLanguageFieldResolver.Resource fields=new ContentLanguageFieldResolver.Resource(type,row.getKey(),
                    jsonString(attrs,"name"),jsonString(attrs,"artistName"),album,"",
                    officialRelation(row.getValue(),"artists"),officialRelation(row.getValue(),"albums"),
                    "albums".equals(type)?jsonString(attrs.optJSONObject("editorialNotes"),"standard"):"");
                checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return -1;
                seedResourceBatch(account,policy,storefront,language,fields,scope);prepared++;
            }
            ContentLanguageTrace.event("CONTENT_VISIBLE_BATCH","stage","prepared","source","authorized_raw","type",type,
                "language",language,"total",Integer.toString(ids.size()),"count",Integer.toString(prepared),
                "gaps",Integer.toString(ids.size()-prepared),"responses",Integer.toString(reuse.reads-readsBefore),
                "coalesced",Integer.toString(reuse.hits-hitsBefore),
                "cache_hit",Boolean.toString(reuse.hits>hitsBefore),"duration_ms",elapsed(started),"visual_verified","false");
            return prepared;
        }catch(Exception failure){visibleBatchFailure(failure);return -1;}
        finally{if(previous==null){rawReadReuse.remove();reuse.responses.clear();}}
    }
    private static boolean boundedBatchField(JSONObject attrs,String key,boolean required){
        Object value=attrs.opt(key);
        return value==null?!required:value instanceof String&&((String)value).length()<=4096&&((String)value).indexOf('\0')<0&&(!required||!((String)value).isEmpty());
    }
    private static void visibleBatchFailure(Exception failure)throws Exception {
        ContentLanguageTrace.failure("visible_catalog_batch",failure);
        if(failure instanceof AuthorizationRequiredException||failure instanceof AccountChangedException
                ||failure instanceof InterruptedException||failure instanceof CancellationException||failure instanceof SecurityException
                ||failure instanceof ContentLanguageCache.SpaceException||failure instanceof ContentLanguageCache.InventoryCheckpointException)
            throw failure;
    }
    private void seedResourceBatch(String account,long policy,String storefront,String language,ContentLanguageFieldResolver.Resource fields,MemoScope scope)throws IOException {
        Names names=new Names(new Names(fields.title,fields.artist,fields.album),storefront,fields.type,fields.id,language);
        String key=account+"\n"+policy+"\n"+storefront+"\n"+fields.type+"\n"+fields.id+"\n"+language;
        cacheNames(key,names,scope);cacheFields(key+"\nfalse",fields,scope);
    }


    /** Existing owner worker only; these are capability reads, never a region/account mutation. */
    boolean warmEditorialCapabilities(String selectedRegion,java.util.function.BooleanSupplier allowed)throws Exception {
        return warmEditorialCapabilities(selectedRegion,"",allowed);
    }
    boolean warmEditorialCapabilities(String selectedRegion,String requestedLanguage,java.util.function.BooleanSupplier allowed)throws Exception {
        if(!allowed.getAsBoolean())return false;
        MemoScope scope=new MemoScope(readPreparation());
        try{return withReadPermission(()->true,()->warmEditorialCapabilitiesInternal(selectedRegion,requestedLanguage,allowed));}
        catch(CancellationException stopped){
            // This optional publisher historically reports an invalidated
            // capability epoch as unavailable. Keep stale documents rejected
            // by the reader; do not hide policy/account/preparation revocation.
            if(scope.capability!=ContentLanguageRequestHooks.capabilityEpoch()&&scope.client==api&&scope.hostProfile==profile
                    &&scope.generation==accountGeneration.get()&&scope.policy==ContentLanguageRuntime.sourceGeneration()
                    &&scope.preparation==ContentLanguageRuntime.sourcePreparationGeneration()
                    &&ContentLanguageRuntime.sourceGenerationCurrent(scope.policy)
                    &&(materialAllowed.get()==null||materialAllowed.get().getAsBoolean()))return false;
            throw stopped;
        }
    }
    private boolean warmEditorialCapabilitiesInternal(String selectedRegion,String requestedLanguage,java.util.function.BooleanSupplier allowed)throws Exception {
        String wanted=ContentLanguagePolicy.editorialStorefront(selectedRegion);
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        long capabilityEpoch=ContentLanguageRequestHooks.capabilityEpoch();
        checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return false;
        Object client=requireApi();String accountStorefront=text(await(client,requireProfile().storefront,new Class<?>[0],new Object[0]));
        if(!accountStorefront.matches("[a-z]{2}"))throw new HostNotReadyException();
        checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return false;
        Capability original=capability(client,accountStorefront,account,false,policy);
        checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return false;
        String targetStorefront=wanted.isEmpty()?accountStorefront:wanted;
        Capability target=targetStorefront.equals(accountStorefront)?original:capability(client,targetStorefront,account,false,policy);
        checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return false;
        // Publish only after both official documents and the final ownership
        // checks succeeded. The target is never passed to publishCapabilities.
        if(!ContentLanguageRequestHooks.publishCapabilities(capabilityEpoch,accountStorefront,original.supported,original.created))return false;
        checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return false;
        boolean published=ContentLanguageRequestHooks.publishEditorialCapabilities(capabilityEpoch,account,accountStorefront,
            targetStorefront,target.supported,target.defaultLanguage,target.created);
        if(!published||requestedLanguage.isEmpty()
                ||!ContentLanguageSourcePolicy.negotiate(requestedLanguage,original.supported).isEmpty()
                ||!ContentLanguageSourcePolicy.negotiate(requestedLanguage,target.supported).isEmpty())return published;
        // Personal recommendations retain the account URL. If neither the
        // account nor selected editorial region offers the chosen language,
        // verify its first official language candidate on this existing worker.
        // No request hook or UI thread performs capability I/O.
        for(String candidate:ContentLanguageSourcePolicy.readStorefrontCandidates(requestedLanguage,accountStorefront)){
            if(candidate.equals(accountStorefront)||candidate.equals(targetStorefront))continue;
            try{
                checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return published;
                Capability languageCapability=capability(client,candidate,account,false,policy);
                checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())return published;
                if(!ContentLanguageSourcePolicy.negotiate(requestedLanguage,languageCapability.supported).isEmpty())
                    ContentLanguageRequestHooks.publishEditorialCapabilities(capabilityEpoch,account,accountStorefront,
                        candidate,languageCapability.supported,languageCapability.defaultLanguage,languageCapability.created);
            }catch(ContentMissingException|CapabilityUnavailableException absent){ /* Retain the already-published regional capability. */ }
            break; // At most one additional official document per maintenance attempt.
        }
        return published;
    }

    /** The owner name group is complete before this handoff. Only immutable
     * official names and frozen authority cross to a different source owner. */
    static final class VisibleFetch {
        final ContentLanguageCache.Result result;
        private final DeferredFields deferred;
        VisibleFetch(ContentLanguageCache.Result result,DeferredFields deferred){this.result=result;this.deferred=deferred;}
        boolean pending(){return deferred!=null;}
        boolean current(){return deferred==null||deferred.current();}
    }
    private static final class DeferredFields {
        final ContentLanguageCache.Item item;
        final Names original,selected;
        final String account;
        final long generation,policy,nativeEvidence;
        final int cloud,downloads;
        final boolean force,nativeBacked;
        final MemoScope authority;
        final SharedReads shared;
        final Map<String,String> raw;
        DeferredFields(ContentLanguageHostSource reader,ContentLanguageCache.Item item,Names original,Names selected,
                boolean force,String account,long generation,long policy){
            this.item=item;this.original=original;this.selected=selected;this.force=force;this.account=account;
            this.generation=generation;this.policy=policy;shared=reader.shared;authority=new MemoScope(reader.readPreparation());
            nativeBacked=!item.sourceId.startsWith("catalog:");cloud=reader.nativeCloudRevision;downloads=reader.nativeDownloadRevision;
            if(nativeBacked&&(!reader.nativeLibraryComplete||!reader.nativeDownloadsComplete||!reader.trustRevisionReady))throw new CancellationException();
            synchronized(shared.lock){nativeEvidence=shared.nativeEvidenceGeneration;}
            RawReadReuse owner=reader.rawReadReuse.get(),bounded=new RawReadReuse(force);
            if(owner!=null)for(Map.Entry<String,String> response:owner.responses.entrySet())bounded.put(response.getKey(),response.getValue());
            raw=Collections.unmodifiableMap(new LinkedHashMap<>(bounded.responses));
            authority.check();
        }
        boolean current(){
            if(!authority.current())return false;
            synchronized(shared.lock){return nativeEvidence==shared.nativeEvidenceGeneration&&authority.current();}
        }
    }
    ContentLanguageCache.Result completeVisibleFetch(VisibleFetch pending,java.util.function.BooleanSupplier allowed)throws Exception {
        return completeVisibleFetch(pending,allowed,null);
    }
    ContentLanguageCache.Result completeVisibleFetch(VisibleFetch pending,java.util.function.BooleanSupplier allowed,
            java.util.function.Consumer<ContentLanguageCache.Result> progress)throws Exception {
        if(pending==null||pending.deferred==null)throw new IllegalArgumentException("Missing deferred fields");
        DeferredFields fields=pending.deferred;
        try{return withReadPermission(allowed,()->{
            checkDeferredFields(fields);
            // Preserve the primary's bounded exact official responses across
            // the handoff, without retaining its permit or mutable reuse map.
            RawReadReuse previous=rawReadReuse.get(),reuse=new RawReadReuse(fields.force);
            for(Map.Entry<String,String> response:fields.raw.entrySet())reuse.put(response.getKey(),response.getValue());
            rawReadReuse.set(reuse);
            try{
                ContentLanguageFieldResolver.Selection selected=supplementFields(fields.item,fields.original,fields.selected,
                    fields.force,fields.account,fields.generation,fields.policy,progress==null?null:partial->{
                        checkDeferredFields(fields);
                        try{progress.accept(supplementedResult(pending,partial));}
                        catch(RuntimeException failure){throw new VisibleProgressFailure(failure);}
                    });
                checkDeferredFields(fields);
                return supplementedResult(pending,selected);
            }finally{
                ContentLanguageTrace.event("CONTENT_FETCH_READS","resource",traceResource(fields.item),"source","deferred_official_fields",
                    "responses",Integer.toString(reuse.reads),"count",Integer.toString(reuse.hits),"bytes",Integer.toString(reuse.bytes));
                reuse.responses.clear();if(previous==null)rawReadReuse.remove();else rawReadReuse.set(previous);
            }
        });}catch(VisibleProgressFailure failure){throw failure.original;}
    }
    private static final class VisibleProgressFailure extends RuntimeException {
        final RuntimeException original;
        VisibleProgressFailure(RuntimeException original){this.original=original;}
    }
    private static ContentLanguageCache.Result supplementedResult(VisibleFetch pending,ContentLanguageFieldResolver.Selection selected){
        ContentLanguageCache.Extra extra=new ContentLanguageCache.Extra(ContentLanguageCache.Extra.VERSION,selected.retryable,
            selected.biography,selected.biographyBaselines,selected.artistState,selected.albumState,selected.biographyState,
            selected.editorial,selected.editorialBaselines,selected.editorialState);
        ContentLanguageCache.Result owner=pending.result;
        return new ContentLanguageCache.Result(owner.outcome,owner.catalogId,owner.storefront,owner.requestedLanguage,
            owner.actualLanguage,owner.title,selected.artist,selected.album,owner.provenance,owner.resourceType,owner.displayStorefront,extra);
    }
    private void checkDeferredFields(DeferredFields fields)throws Exception {
        if(fields.shared!=shared||!fields.current())throw new CancellationException();
        checkCurrent(fields.account,fields.generation,fields.policy);
        if(fields.nativeBacked){
            ensureNativeTrust(fields.account);
            if(nativeCloudRevision!=fields.cloud||nativeDownloadRevision!=fields.downloads)throw new CancellationException();
        }
        if(!fields.current())throw new CancellationException();
    }
    VisibleFetch fetchVisible(ContentLanguageCache.Item item,String language,boolean force,
            java.util.function.BooleanSupplier allowed)throws Exception {
        return withReadPermission(allowed,()->{
            // A restored display binding may use a single verified revision
            // without rebuilding the whole seed. New network acquisition still
            // establishes the existing complete deferred-field source boundary.
            if(!item.sourceId.startsWith("catalog:")&&(!nativeLibraryComplete||!nativeDownloadsComplete))ensureNativeTrust(accountNamespace());
            DeferredFields[] deferred=new DeferredFields[1];
            ContentLanguageCache.Result result=fetchInternalObserved(item,language,force,deferred);
            return new VisibleFetch(result,deferred[0]);
        });
    }
    public ContentLanguageCache.Result fetch(ContentLanguageCache.Item item,String language,boolean force) throws Exception {
        return withReadPermission(()->true,()->fetchInternalObserved(item,language,force));
    }
    private ContentLanguageCache.Result fetchInternalObserved(ContentLanguageCache.Item item,String language,boolean force) throws Exception {
        return fetchInternalObserved(item,language,force,null);
    }
    private ContentLanguageCache.Result fetchInternalObserved(ContentLanguageCache.Item item,String language,boolean force,DeferredFields[] deferred) throws Exception {
        long started=System.nanoTime();
        RawReadReuse previous=rawReadReuse.get(),reuse=new RawReadReuse(force);rawReadReuse.set(reuse);
        ContentLanguageTrace.event("CONTENT_FETCH_START","resource",traceResource(item),"type",item.resourceType,"language",language,
            "force",Boolean.toString(force),"downloaded",Boolean.toString(item.downloaded),"preserved",Boolean.toString(item.preserveOriginal));
        try {
            ContentLanguageCache.Result result=fetchInternal(item,language,force,deferred);
            ContentLanguageTrace.event("CONTENT_FETCH_END","resource",traceResource(item),"type",item.resourceType,"language",language,
                "outcome",result.outcome.name(),"duration_ms",elapsed(started));
            return result;
        } catch(Exception failure) {ContentLanguageTrace.failure("metadata_fetch",failure,"resource",traceResource(item),"language",language,"duration_ms",elapsed(started));throw failure;}
        finally {
            ContentLanguageTrace.event("CONTENT_FETCH_READS","resource",traceResource(item),"source","authorized_raw",
                "responses",Integer.toString(reuse.reads),"count",Integer.toString(reuse.hits),"bytes",Integer.toString(reuse.bytes));
            reuse.responses.clear();
            if(previous==null)rawReadReuse.remove();else rawReadReuse.set(previous);
        }
    }

    ContentLanguageCache.Result fetch(ContentLanguageCache.Item item,String language,boolean force,java.util.function.BooleanSupplier allowed)throws Exception {
        return withReadPermission(allowed,()->fetchInternalObserved(item,language,force));
    }

    /** Verify the whole official source group without requesting a name-language change. */
    ContentLanguageCache.Outcome verifyVisibleLyricsSource(ContentLanguageCache.Item item,
            java.util.function.BooleanSupplier allowed)throws Exception {
        if(!allowed.getAsBoolean())throw new CancellationException();
        if(item.preserveOriginal)return ContentLanguageCache.Outcome.CUSTOM_PRESERVED;
        if(!"songs".equals(item.resourceType)||!ContentLanguageSourcePolicy.catalogId(item.catalogId))return ContentLanguageCache.Outcome.UNMATCHED;
        String account=accountNamespace();long generation=accountGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration();
        try {
            Object client=requireApi();Profile p=requireProfile();
            String storefront=text(await(client,p.storefront,new Class<?>[0],new Object[0]));
            checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())throw new CancellationException();
            if(!storefront.matches("[a-z]{2}"))throw new HostNotReadyException();
            if(!item.storefront.isEmpty()&&!item.storefront.equals(storefront))return ContentLanguageCache.Outcome.UNMATCHED;
            Capability supported=capability(client,storefront,account,false,policy);
            checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())throw new CancellationException();
            Names baseline=null;
            try {baseline=officialNames(client,storefront,"songs",item.catalogId,supported.defaultLanguage,false,false,account,generation,policy);}
            catch(ContentMissingException unavailable){/* Other advertised source languages may still prove the whole group. */}
            Map<String,Names> compared=new LinkedHashMap<>();compared.put(supported.defaultLanguage,baseline);
            checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())throw new CancellationException();
            BaselineComparison result=officialBaseline(client,item,storefront,supported,compared,baseline,false,account,generation,policy,allowed);
            checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())throw new CancellationException();
            ContentLanguageTrace.event("CONTENT_LYRIC_BASELINE","resource",traceResource(item),"type","songs","reason",result.reason,
                "baseline_match",Boolean.toString(result.matched),"complete",Boolean.toString(result.complete),"count",Integer.toString(result.checked));
            if(result.matched)return ContentLanguageCache.Outcome.VERIFIED;
            if(result.complete)return ContentLanguageCache.Outcome.CUSTOM_PRESERVED;
            baselineIncomplete.incrementAndGet();return ContentLanguageCache.Outcome.BASELINE_UNVERIFIED;
        }catch(AuthorizationRequiredException denied){return ContentLanguageCache.Outcome.AUTH_REQUIRED;}
        catch(IdentityMismatchException wrongResource){return ContentLanguageCache.Outcome.UNMATCHED;}
        catch(IOException|TimeoutException unavailable){
            ContentLanguageTrace.failure("visible_lyric_baseline",unavailable,"resource",traceResource(item));
            return ContentLanguageCache.Outcome.BASELINE_UNVERIFIED;
        }
    }

    private ContentLanguageCache.Result fetchInternal(ContentLanguageCache.Item item,String language,boolean force,DeferredFields[] deferred) throws Exception {
        long capabilityEpoch=ContentLanguageRequestHooks.capabilityEpoch();
        if(item.preserveOriginal) return unavailable(item,language,ContentLanguageCache.Outcome.CUSTOM_PRESERVED);
        if(!ContentLanguageSourcePolicy.resourceId(item.resourceType,item.catalogId)) return unavailable(item,language,ContentLanguageCache.Outcome.UNMATCHED);
        String expectedAccount=accountNamespace(); long generation=accountGeneration.get();
        long policy=ContentLanguageRuntime.sourceGeneration();
        VisibleFetchClaim batchClaim=null;
        try {
            Object client=requireApi(); Profile p=requireProfile();
            String storefront=text(await(client,p.storefront,new Class<?>[0],new Object[0]));
            if(!storefront.matches("[a-z]{2}")) throw new HostNotReadyException();
            if(!item.storefront.isEmpty() && !item.storefront.equals(storefront)) return unavailable(item,language,ContentLanguageCache.Outcome.UNMATCHED);
            checkCurrent(expectedAccount,generation,policy);
            batchClaim=beginVisibleFetch(item,language,force,expectedAccount,generation,policy,storefront);
            Capability capability=capability(client,storefront,expectedAccount,force,policy);
            checkCurrent(expectedAccount,generation,policy);
            if(!ContentLanguageRequestHooks.publishCapabilities(capabilityEpoch,storefront,capability.supported,capability.created))throw new AccountChangedException();
            String negotiated=ContentLanguageSourcePolicy.negotiate(language,capability.supported),displayStorefront=storefront;
            ContentLanguageTrace.event("CONTENT_CAPABILITY","stage","negotiate","source","account_storefront","resource",traceResource(item),
                "requested_language",language,"negotiated_language",negotiated.isEmpty()?"unknown":negotiated,"permitted",Boolean.toString(!negotiated.isEmpty()),"count",Integer.toString(capability.supported.size()));
            checkCurrent(expectedAccount,generation,policy);
            Map<String,Names> compared=new LinkedHashMap<>();Names baseline=null,selected=null;
            final String targetTag=negotiated;
            // Source and target documents are independent reads. A target in an
            // alternate display storefront can be obtained while source proof is
            // still loading; it is never published before the whole proof passes.
            try(DocumentTask<Names> target=targetTag.equals(capability.defaultLanguage)?null:
                    new DocumentTask<>(expectedAccount,generation,policy,reader->reader.selectTargetNames(client,item,language,
                        storefront,targetTag,force,expectedAccount,generation,policy))){
                try {baseline=officialNames(client,storefront,item.resourceType,item.catalogId,capability.defaultLanguage,
                    false,force,expectedAccount,generation,policy);}
                catch(ContentMissingException absent){ /* Other complete official locales may still prove the source. */ }
                compared.put(capability.defaultLanguage,baseline);checkCurrent(expectedAccount,generation,policy);
                selected=target==null?baseline:target.get();
            }
            if(selected==null&&targetTag.equals(capability.defaultLanguage))
                selected=selectTargetNames(client,item,language,storefront,"",force,expectedAccount,generation,policy);
            if(selected!=null){
                negotiated=selected.language;displayStorefront=selected.storefront;
                if(storefront.equals(displayStorefront))compared.put(negotiated,selected);
            }
            if(selected==null)return unavailable(item,language,ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE);
            checkCurrent(expectedAccount,generation,policy);
            BaselineComparison original=officialBaseline(client,item,storefront,capability,compared,selected,force,expectedAccount,generation,policy);
            ContentLanguageTrace.event("CONTENT_BASELINE_RESULT","resource",traceResource(item),"reason",original.reason,
                "baseline_match",Boolean.toString(original.matched),"complete",Boolean.toString(original.complete),
                "count",Integer.toString(original.checked),"total",Integer.toString(capability.supported.size()),
                "changed_mask",Integer.toString(changedMask(item,selected)),"negotiated_language",negotiated,"state","field_language_unknown");
            if(!original.matched) {
                if(original.complete)return unavailable(item,language,ContentLanguageCache.Outcome.CUSTOM_PRESERVED);
                baselineIncomplete.incrementAndGet();
                return new ContentLanguageCache.Result(ContentLanguageCache.Outcome.BASELINE_UNVERIFIED,item.catalogId,storefront,language,"","","","",
                    "baseline-incomplete;checked="+original.checked+";total="+capability.supported.size()+";reason="+original.reason,item.resourceType);
            }
            // Playlist names use a title-only group. Curator UI is independent
            // and must never inherit a song artist/album replacement. Preserve
            // the verified title after all owner and original-group checks.
            if("playlists".equals(item.resourceType)){
                ContentLanguageCache.Extra extra=new ContentLanguageCache.Extra(ContentLanguageCache.Extra.VERSION,false,"",
                    Collections.emptySet(),"NOT_APPLICABLE","NOT_APPLICABLE","NOT_APPLICABLE");
                checkCurrent(expectedAccount,generation,policy);
                return new ContentLanguageCache.Result(ContentLanguageCache.Outcome.SUPPORTED_RESPONSE,item.catalogId,storefront,language,"",
                    selected.title,selected.artist,selected.album,"apple-catalog;l="+negotiated+";display-sf="+displayStorefront+";same-id;field-language=unknown",
                    item.resourceType,displayStorefront,extra);
            }
            Names originalNames=null;
            // Prefer the source language when unchanged embedded credits match
            // several locales; target artist canonical names are independent.
            for(Names value:compared.values())if(matches(item,value)){originalNames=value;break;}
            if(originalNames==null && matches(item,selected))originalNames=selected;
            if(originalNames==null)throw new IdentityMismatchException();
            if(deferred!=null){
                // The entire native/official original group and target owner
                // are already proved. Related credits must not hold a primary
                // resource lane or delay this reliable title's first display.
                ContentLanguageCache.Extra pending=new ContentLanguageCache.Extra(ContentLanguageCache.Extra.VERSION,true,
                    "",Collections.emptySet(),item.resourceType.equals("artists")?"NOT_APPLICABLE":"PENDING",
                    item.resourceType.equals("songs")?"PENDING":"NOT_APPLICABLE",
                    item.resourceType.equals("artists")?"PENDING":"NOT_APPLICABLE","",Collections.emptySet(),
                    item.resourceType.equals("albums")?"PENDING":"NOT_APPLICABLE");
                checkCurrent(expectedAccount,generation,policy);
                deferred[0]=new DeferredFields(this,item,originalNames,selected,force,expectedAccount,generation,policy);
                return new ContentLanguageCache.Result(ContentLanguageCache.Outcome.SUPPORTED_RESPONSE,item.catalogId,storefront,language,"",
                    selected.title,selected.artist,selected.album,"apple-catalog;l="+negotiated+";display-sf="+displayStorefront+";same-id;field-language=unknown",
                    item.resourceType,displayStorefront,pending);
            }
            ContentLanguageFieldResolver.Selection fields=supplementFields(item,originalNames,selected,force,expectedAccount,generation,policy);
            ContentLanguageCache.Extra extra=new ContentLanguageCache.Extra(ContentLanguageCache.Extra.VERSION,fields.retryable,
                fields.biography,fields.biographyBaselines,fields.artistState,fields.albumState,fields.biographyState,
                fields.editorial,fields.editorialBaselines,fields.editorialState);
            checkCurrent(expectedAccount,generation,policy);
            return new ContentLanguageCache.Result(ContentLanguageCache.Outcome.SUPPORTED_RESPONSE,item.catalogId,storefront,language,"",
                selected.title,fields.artist,fields.album,"apple-catalog;l="+negotiated+";display-sf="+displayStorefront+";same-id;field-language=unknown",item.resourceType,displayStorefront,extra);
        } catch(AuthorizationRequiredException e) { return unavailable(item,language,ContentLanguageCache.Outcome.AUTH_REQUIRED); }
        catch(ContentMissingException e) { return unavailable(item,language,ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE); }
        catch(IdentityMismatchException e) { return unavailable(item,language,ContentLanguageCache.Outcome.UNMATCHED); }
        catch(TimeoutException e) {
            ContentLanguageTrace.failure("metadata_timeout",e,"resource",traceResource(item),"language",language);
            return unavailable(item,language,ContentLanguageCache.Outcome.FAILED);
        }
        // An endpoint/parse failure is not proof the whole device is offline.
        // Runtime checks actual connectivity before each subsequent item.
        catch(IOException e) { ContentLanguageTrace.failure("metadata_io",e,"resource",traceResource(item),"language",language);return unavailable(item,language,ContentLanguageCache.Outcome.FAILED); }
        finally {if(batchClaim!=null)batchClaim.close();}
    }

    private Names selectTargetNames(Object client,ContentLanguageCache.Item item,String language,String storefront,String negotiated,
            boolean force,String account,long generation,long policy)throws Exception {
        if(!negotiated.isEmpty())try {
            return officialNames(client,storefront,item.resourceType,item.catalogId,negotiated,false,force,account,generation,policy);
        }catch(ContentMissingException absent){ /* Preserve deterministic fallback ordering. */ }
        for(String candidate:ContentLanguageSourcePolicy.readStorefrontCandidates(language,storefront)){
            if(candidate.equals(storefront))continue;checkCurrent(account,generation,policy);
            try{
                Capability foreign=capability(client,candidate,account,force,policy);
                String tag=ContentLanguageSourcePolicy.negotiate(language,foreign.supported);
                ContentLanguageTrace.event("CONTENT_CAPABILITY","stage","negotiate","source","alternate_display_storefront","resource",traceResource(item),
                    "requested_language",language,"negotiated_language",tag.isEmpty()?"unknown":tag,"permitted",Boolean.toString(!tag.isEmpty()),"count",Integer.toString(foreign.supported.size()));
                if(tag.isEmpty())continue;
                Names selected=officialNames(client,candidate,item.resourceType,item.catalogId,tag,true,force,account,generation,policy);
                checkCurrent(account,generation,policy);return selected;
            }catch(ContentMissingException|CapabilityUnavailableException absent){ /* Try the next explicit official read candidate. */ }
        }
        return null;
    }

    private BaselineComparison officialBaseline(Object client,ContentLanguageCache.Item item,String storefront,Capability capability,
            Map<String,Names> compared,Names selected,boolean force,String account,long generation,long policy) throws Exception {
        return officialBaseline(client,item,storefront,capability,compared,selected,force,account,generation,policy,()->true);
    }
    private BaselineComparison officialBaseline(Object client,ContentLanguageCache.Item item,String storefront,Capability capability,
            Map<String,Names> compared,Names selected,boolean force,String account,long generation,long policy,
            java.util.function.BooleanSupplier allowed) throws Exception {
        if(!allowed.getAsBoolean())throw new CancellationException();
        int checked=0;boolean missing=false;
        for(Names value:compared.values())if(value!=null)checked++;else missing=true;
        baselineChecked=checked;baselineTotal=capability.supported.size();
        if(matches(item,selected))return baselineObservation(true,true,checked,"SELECTED_MATCH");
        for(Names value:compared.values())if(matches(item,value))return baselineObservation(true,true,checked,"CACHED_OFFICIAL_MATCH");
        long started=monotonicNanos.getAsLong();
        // The advertised set is validated as <=64. Query complete field groups
        // from this same storefront/type/id; never combine fields across locales.
        for(String tag:capability.supported) {
            if(compared.containsKey(tag))continue;
            checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())throw new CancellationException();
            if(monotonicNanos.getAsLong()-started>=BASELINE_BUDGET_NANOS)
                return baselineObservation(false,false,checked,"TIME_BUDGET");
            Names value;
            try {
                baselineProbes.incrementAndGet();
                value=officialNames(client,storefront,item.resourceType,item.catalogId,tag,false,force,account,generation,policy);
            } catch(ContentMissingException unavailable) {value=null;missing=true;}
            catch(IOException|TimeoutException network) {baselineObservation(false,false,checked,"WAITING_NETWORK");throw network;}
            compared.put(tag,value);
            if(value!=null)checked++;
            baselineChecked=checked;
            checkCurrent(account,generation,policy);if(!allowed.getAsBoolean())throw new CancellationException();
            if(matches(item,value))return baselineObservation(true,true,checked,"SUPPORTED_OFFICIAL_MATCH");
        }
        return baselineObservation(false,!missing,checked,missing?"OFFICIAL_RESPONSE_MISSING":"ALL_SUPPORTED_COMPARED");
    }
    private static boolean matches(ContentLanguageCache.Item item,Names names) {
        return names!=null && ContentLanguageSourcePolicy.baselineMatches(item.originalTitle,item.originalArtist,item.originalAlbum,names.title,names.artist,names.album);
    }
    private static BaselineComparison baselineObservation(boolean matched,boolean complete,int checked,String reason) {
        baselineState=reason;baselineChecked=checked;
        if(baselineObservations.incrementAndGet()<=8)HostRuntime.log("CONTENT_BASELINE_COMPARISON","state="+reason+" checked="+checked+" total="+baselineTotal
            +" probe_start_budget_seconds=90 per_call_timeout_seconds=45 max_probe_phase_seconds=135");
        return new BaselineComparison(matched,complete,checked,reason);
    }

    private ContentLanguageFieldResolver.Selection supplementFields(ContentLanguageCache.Item item,Names original,Names selected,
            boolean force,String account,long generation,long policy)throws Exception {
        return supplementFields(item,original,selected,force,account,generation,policy,null);
    }
    private interface FieldProgress {void accept(ContentLanguageFieldResolver.Selection value)throws Exception;}
    private interface MaterialProgress {void accept(Map<String,MaterialResult> values)throws Exception;}
    private ContentLanguageFieldResolver.Selection supplementFields(ContentLanguageCache.Item item,Names original,Names selected,
            boolean force,String account,long generation,long policy,FieldProgress progress)throws Exception {
        try {
            boolean biography=item.resourceType.equals("artists");
            ContentLanguageFieldResolver.Resource source,target;
            boolean sameDocument=original.storefront.equals(selected.storefront)&&original.language.equals(selected.language)
                &&original.resourceType.equals(selected.resourceType)&&original.catalogId.equals(selected.catalogId);
            try(DocumentTask<ContentLanguageFieldResolver.Resource> targetRead=sameDocument?null:new DocumentTask<>(account,generation,policy,
                    reader->reader.officialFields(selected.storefront,selected.resourceType,selected.catalogId,selected.language,biography,force,account,generation,policy))){
                source=officialFields(original.storefront,original.resourceType,original.catalogId,original.language,biography,force,account,generation,policy);
                target=targetRead==null?source:targetRead.get();
            }
            // Supplementary documents cannot silently replace the verified owner
            // or stitch its baseline from different responses.
            if(!source.names(original.title,original.artist,original.album)||!target.names(selected.title,selected.artist,selected.album))
                throw new IdentityMismatchException();
            List<ContentLanguageFieldResolver.ReadNeed> requirements=ContentLanguageFieldResolver.relatedReads(source,target);
            final int[] published={0};
            Map<String,MaterialResult> prepared=prepareRelatedMaterials(source,target,original,selected,force,account,generation,policy,
                progress==null||!"songs".equals(item.resourceType)?null:available->{
                    boolean artistReady=relatedPairReady("artists",requirements,available,original,selected,account,policy);
                    boolean albumReady=relatedPairReady("albums",requirements,available,original,selected,account,policy);
                    int ready=(artistReady?1:0)|(albumReady?2:0);
                    if(ready==0||ready==3||ready==published[0])return;
                    ContentLanguageFieldResolver.Selection partial=resolveRelatedFields(item,source,target,original,selected,
                        available,account,generation,policy,artistReady,albumReady);
                    checkCurrent(account,generation,policy);progress.accept(partial);published[0]=ready;
                });
            return resolveRelatedFields(item,source,target,original,selected,prepared,account,generation,policy,true,true);
        }catch(Exception failure){
            if(failure instanceof VisibleProgressFailure||failure instanceof ReadAdmissionException)throw failure;
            supplementFailure(item,"owner",failure);
            ContentLanguageFieldResolver.Selection preserved=new ContentLanguageFieldResolver.Selection(
                new ContentLanguageFieldResolver.Resource(selected.resourceType,selected.catalogId,selected.title,selected.artist,selected.album,"",null,null));
            boolean missing=failure instanceof HttpNotFoundException;String state=missing?"OFFICIAL_NOT_FOUND":"FAILED";
            preserved.retryable=!missing;
            if(!item.resourceType.equals("artists"))preserved.artistState=state;
            if(item.resourceType.equals("songs"))preserved.albumState=state;
            if(item.resourceType.equals("artists"))preserved.biographyState=state;
            if(item.resourceType.equals("albums"))preserved.editorialState=state;
            checkCurrent(account,generation,policy);return preserved;
        }
    }
    private static boolean relatedPairReady(String type,List<ContentLanguageFieldResolver.ReadNeed> requirements,
            Map<String,MaterialResult> available,Names original,Names selected,String account,long policy){
        for(ContentLanguageFieldResolver.ReadNeed need:requirements)if(type.equals(need.type)){
            Names origin=need.target?selected:original;
            if(!available.containsKey(fieldKey(account,policy,origin.storefront,need.type,need.id,origin.language,false)))return false;
        }
        return true;
    }
    private ContentLanguageFieldResolver.Selection resolveRelatedFields(ContentLanguageCache.Item item,
            ContentLanguageFieldResolver.Resource source,ContentLanguageFieldResolver.Resource target,Names original,Names selected,
            Map<String,MaterialResult> prepared,String account,long generation,long policy,boolean artistReady,boolean albumReady)throws Exception {
            return ContentLanguageFieldResolver.resolveAvailable(source,target,(type,id,isTarget)->{
                Names origin=isTarget?selected:original;
                MaterialResult material=prepared.get(fieldKey(account,policy,origin.storefront,type,id,origin.language,false));
                if(material==null)throw new IOException("Unplanned official relation read");
                try{return material.get();}
                catch(HttpNotFoundException absent){throw new ContentLanguageFieldResolver.OfficialNotFound();}
            },(field,failure)->supplementFailure(item,field,failure),()->checkCurrent(account,generation,policy),
                (field,state,changed)->ContentLanguageTrace.event("CONTENT_FIELD_RESULT","resource",traceResource(item),"field",field,
                    "state",state,"changed",Boolean.toString(changed),"visual_verified","false"),artistReady,albumReady);
    }
    private void supplementFailure(ContentLanguageCache.Item item,String field,Exception failure)throws Exception {
        ContentLanguageTrace.failure("official_field",failure,"resource",traceResource(item),"field",field);
        if(failure instanceof AuthorizationRequiredException || failure instanceof AccountChangedException
            || failure instanceof InterruptedException || failure instanceof CancellationException || failure instanceof SecurityException
            || failure instanceof ContentLanguageCache.SpaceException || failure instanceof ContentLanguageCache.InventoryCheckpointException)
            throw failure;
    }
    private Map<String,MaterialResult> prepareRelatedMaterials(ContentLanguageFieldResolver.Resource source,ContentLanguageFieldResolver.Resource target,
            Names original,Names selected,boolean force,String account,long generation,long policy,MaterialProgress progress)throws Exception {
        LinkedHashMap<String,ContentLanguageFieldResolver.ReadNeed> needed=new LinkedHashMap<>();
        Map<String,MaterialResult> results=new HashMap<>();
        Map<String,Names> origins=new HashMap<>();long now=monotonicNanos.getAsLong();
        for(ContentLanguageFieldResolver.ReadNeed need:ContentLanguageFieldResolver.relatedReads(source,target)) {
            Names origin=need.target?selected:original;String key=fieldKey(account,policy,origin.storefront,need.type,need.id,origin.language,false);
            CachedFields cached=cachedFields(key,force);
            if(!force&&cached!=null&&now-cached.created>=0&&now-cached.created<NAME_CACHE_TTL_NANOS){
                results.put(key,new MaterialResult(cached.resource,null,0));continue;
            }
            needed.put(key,need);origins.put(key,origin);
        }
        if(needed.isEmpty())return results;
        if(needed.size()>MATERIAL_BATCH_LIMIT)throw new IOException("Unbounded official relation reads");
        MaterialPermit permit=new MaterialPermit(account,generation,policy);
        MemoScope scope=new MemoScope(permit.client,permit.profile,permit.generation,permit.policy,permit.capability,permit.preparation);
        ThreadPoolExecutor readers=visibleReader?visibleMaterialIo:maintenanceReader?maintenanceMaterialIo:materialIo;
        LinkedHashMap<String,Future<MaterialResult>> pending=new LinkedHashMap<>();
        LinkedBlockingQueue<Future<MaterialResult>> completed=new LinkedBlockingQueue<>();
        Map<Future<MaterialResult>,String> remaining=new IdentityHashMap<>();
        final int cachedCount=results.size();long started=System.nanoTime(),deadline=started+TimeUnit.SECONDS.toNanos(45);
        try {
            for(Map.Entry<String,ContentLanguageFieldResolver.ReadNeed> entry:needed.entrySet()) {
                permit.check();final ContentLanguageFieldResolver.ReadNeed need=entry.getValue();final Names origin=origins.get(entry.getKey());
                try {
                    FutureTask<MaterialResult> task=new FutureTask<MaterialResult>(()->{
                        MaterialRead read=new MaterialRead(permit);materialRead.set(read);
                        try {
                            permit.check();
                            CachedFields value=sharedFieldDocument(origin.storefront,need.type,need.id,origin.language,false,force,account,generation,policy,scope);
                            permit.check();return new MaterialResult(value,read.reads);
                        }catch(Exception failure){
                            if(materialFatal(failure)){permit.terminal.compareAndSet(null,failure);permit.open.set(false);}
                            return new MaterialResult(null,failure,read.reads);
                        }finally{materialRead.remove();}
                    }){@Override protected void done(){completed.add(this);}};
                    executeRead(readers,task,permit,deadline);pending.put(entry.getKey(),task);remaining.put(task,entry.getKey());
                }catch(RejectedExecutionException saturated){results.put(entry.getKey(),new MaterialResult(null,new IOException("Official material worker capacity unavailable"),0));}
            }
            if(progress!=null)progress.accept(results);
            while(!remaining.isEmpty()) {
                permit.check();
                long wait=deadline-System.nanoTime();
                if(wait<=0){
                    for(String key:remaining.values())results.put(key,new MaterialResult(null,new TimeoutException("Official material batch timed out"),0));
                    break;
                }
                // Completion wakes the owner immediately, independent of map
                // order. The timeout only bounds permission/expiry checks.
                Future<MaterialResult> done=completed.poll(Math.min(wait,TimeUnit.MILLISECONDS.toNanos(100)),TimeUnit.NANOSECONDS);
                if(done==null)continue;
                String key=remaining.remove(done);if(key==null)throw new IOException("Unknown official material completion");
                MaterialResult result;
                try{result=done.get();}catch(ExecutionException failure){throw cleanFailure(failure.getCause());}
                permit.check();results.put(key,result);
                if(result.value!=null){permit.check();rememberFields(key,result.cached);}
                if(progress!=null)progress.accept(results);
            }
            permit.check();
            for(Map.Entry<String,MaterialResult> entry:results.entrySet())if(needed.containsKey(entry.getKey())&&entry.getValue().value!=null){
                permit.check();rememberFields(entry.getKey(),entry.getValue().cached);
            }
            permit.check();return results;
        }finally {
            permit.open.set(false);
            // cancel(false) leaves an already dispatched host request owned until
            // its real completion callback. Such a request retains its transport slot.
            for(Future<MaterialResult> future:pending.values())if(!future.isDone())future.cancel(false);
            readers.purge();RawReadReuse reuse=rawReadReuse.get();if(reuse!=null)reuse.reads+=permit.issued.get();
            ContentLanguageTrace.event("CONTENT_FIELD_PREFETCH","stage","closed","source","bounded_related_reads",
                "total",Integer.toString(needed.size()),"count",Integer.toString(results.size()-cachedCount),"loaded",Integer.toString(cachedCount),
                "responses",Integer.toString(permit.issued.get()),"duration_ms",elapsed(started),"visual_verified","false");
        }
    }
    private static boolean materialFatal(Exception failure) {
        return failure instanceof AuthorizationRequiredException||failure instanceof AccountChangedException
            ||failure instanceof CancellationException||failure instanceof InterruptedException||failure instanceof SecurityException
            ||failure instanceof ContentLanguageCache.SpaceException||failure instanceof ContentLanguageCache.InventoryCheckpointException;
    }
    private ContentLanguageFieldResolver.Resource officialFields(String storefront,String resourceType,String id,String language,
            boolean biography,boolean force,String account,long generation,long policy)throws Exception {
        if(!ContentLanguageFieldResolver.valid(resourceType,id)||!storefront.matches("[a-z]{2}")
                ||ContentLanguageSourcePolicy.tag(language).isEmpty()||biography&&!resourceType.equals("artists"))throw new IdentityMismatchException();
        checkCurrent(account,generation,policy);
        MemoScope scope=new MemoScope(readPreparation());
        String key=fieldKey(account,policy,storefront,resourceType,id,language,biography);
        long now=monotonicNanos.getAsLong();CachedFields existing=cachedFields(key,force);
        if(!force&&existing!=null&&now-existing.created>=0&&now-existing.created<NAME_CACHE_TTL_NANOS)return existing.resource;
        CachedFields value=sharedFieldDocument(storefront,resourceType,id,language,biography,force,account,generation,policy,scope);
        rememberFields(key,value);
        return value.resource;
    }
    private static String fieldKey(String account,long policy,String storefront,String type,String id,String language,boolean biography) {
        return account+"\n"+policy+"\n"+storefront+"\n"+type+"\n"+id+"\n"+language+"\n"+biography;
    }
    /** Publish each fully validated immutable document as soon as it completes.
     * Related workers never touch this source's owner-confined maps. A slow album
     * must not delay reuse of its already completed artist by another song. */
    private CachedFields sharedFieldDocument(String storefront,String type,String id,String language,boolean biography,
            boolean force,String account,long generation,long policy,MemoScope scope)throws Exception {
        String key=fieldKey(account,policy,storefront,type,id,language,biography);
        ReadKey flight=new ReadKey(account,generation,policy,scope.preparation,"fields\n"+key,force,visibleReader);
        return joinRead(flight,account,generation,policy,()->{
            scope.check();MaterialRead read=materialRead.get();if(read!=null)read.permit.check();
            Object previous=force?null:shared.memo("fields\n"+key);long now=monotonicNanos.getAsLong();
            if(previous instanceof CachedFields){CachedFields cached=(CachedFields)previous;
                if(now-cached.created>=0&&now-cached.created<NAME_CACHE_TTL_NANOS)return cached;
            }
            if("artists".equals(type)&&!biography&&read!=null&&read.countRequest)
                return sharedRelatedArtistDocument(storefront,id,language,force,account,generation,policy,scope);
            ContentLanguageFieldResolver.Resource value=readOfficialFields(storefront,type,id,language,biography,account,generation,policy);
            checkCurrent(account,generation,policy);scope.check();if(read!=null)read.permit.check();
            CachedFields cached=new CachedFields(value,monotonicNanos.getAsLong(),2*key.length()+value.bytes(),scope);
            publishFields(key,cached);return cached;
        });
    }
    /** Join after the existing per-ID field flight, so repeated credits still
     * share one exact read. Different artists may use one official batch while
     * source and target languages keep independent HTTP ownership. */
    private CachedFields sharedRelatedArtistDocument(String storefront,String id,String language,boolean force,
            String account,long generation,long policy,MemoScope scope)throws Exception {
        ReadKey group=new ReadKey(account,generation,policy,scope.preparation,
            "related_artists\n"+storefront+"\n"+language,force,visibleReader);
        checkJoinedRead(group,account,generation,policy,scope.preparation);scope.check();
        final RelatedArtistBatch batch;final ReadFlight<CachedFields> result;final boolean owner;
        synchronized(shared.lock){
            RelatedArtistBatch existing=shared.relatedArtists.get(group);
            if(existing==null||existing.sealed){
                if(shared.relatedArtists.size()>=32)throw new IOException("Related artist batch capacity unavailable");
                batch=new RelatedArtistBatch();shared.relatedArtists.put(group,batch);owner=true;
            }else{batch=existing;owner=false;}
            ReadFlight<CachedFields> joined=batch.items.get(id);
            if(joined==null){joined=new ReadFlight<>();batch.items.put(id,joined);}
            result=joined;
            if(batch.items.size()>=VISIBLE_BATCH_LIMIT){batch.sealed=true;shared.relatedArtists.remove(group);}
            shared.lock.notifyAll();
        }
        if(owner){
            Throwable failure=null;Map<String,ReadFlight<CachedFields>> items=null;
            long started=System.nanoTime();
            try{
                while(true){
                    checkJoinedRead(group,account,generation,policy,scope.preparation);scope.check();
                    synchronized(shared.lock){
                        long remaining=batch.deadline-System.nanoTime();
                        if(batch.sealed||remaining<=0){
                            batch.sealed=true;if(shared.relatedArtists.get(group)==batch)shared.relatedArtists.remove(group);
                            items=new LinkedHashMap<>(batch.items);break;
                        }
                        TimeUnit.NANOSECONDS.timedWait(shared.lock,remaining);
                    }
                }
                if(items.size()==1){
                    CachedFields value=relatedArtistSingleton(storefront,id,language,account,generation,policy,scope);
                    result.value=value;result.done.countDown();
                }else readRelatedArtistBatch(items,storefront,language,account,generation,policy,scope,group);
            }catch(Throwable problem){failure=problem;}
            finally{
                synchronized(shared.lock){
                    batch.sealed=true;if(shared.relatedArtists.get(group)==batch)shared.relatedArtists.remove(group);
                    if(items==null)items=new LinkedHashMap<>(batch.items);
                }
                int prepared=0;
                for(ReadFlight<CachedFields> item:items.values()){
                    if(item.value!=null)prepared++;
                    if(item.done.getCount()!=0){item.failure=failure==null?new ContentMissingException():failure;item.done.countDown();}
                }
                ContentLanguageTrace.event("CONTENT_FIELD_BATCH","stage","completed","source","related_artists","type","artists",
                    "language",language,"total",Integer.toString(items.size()),"count",Integer.toString(prepared),
                    "gaps",Integer.toString(items.size()-prepared),"duration_ms",elapsed(started),"visual_verified","false");
            }
        }else{
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
            while(!result.done.await(100,TimeUnit.MILLISECONDS)){
                checkJoinedRead(group,account,generation,policy,scope.preparation);scope.check();
                if(System.nanoTime()>=deadline)throw new TimeoutException("Related artist batch timed out");
            }
        }
        checkJoinedRead(group,account,generation,policy,scope.preparation);scope.check();
        if(result.failure instanceof Error)throw (Error)result.failure;
        if(result.failure!=null){
            // Another row can leave the screen while this row still needs its
            // own credit. A current follower gets one ordinary guarded read;
            // it never retries the whole batch or inherits the cancelled row.
            if(!owner&&(result.failure instanceof CancellationException||result.failure instanceof InterruptedException))
                return relatedArtistSingleton(storefront,id,language,account,generation,policy,scope);
            throw cleanFailure(result.failure);
        }
        if(result.value==null)throw new ContentMissingException();
        return result.value;
    }
    private CachedFields relatedArtistSingleton(String storefront,String id,String language,String account,
            long generation,long policy,MemoScope scope)throws Exception {
        ContentLanguageFieldResolver.Resource fields=readOfficialFields(storefront,"artists",id,language,false,account,generation,policy);
        checkCurrent(account,generation,policy);scope.check();MaterialRead read=materialRead.get();if(read!=null)read.permit.check();
        String key=fieldKey(account,policy,storefront,"artists",id,language,false);
        CachedFields cached=new CachedFields(fields,monotonicNanos.getAsLong(),2*key.length()+fields.bytes(),scope);
        publishFields(key,cached);return cached;
    }
    private void readRelatedArtistBatch(Map<String,ReadFlight<CachedFields>> items,String storefront,String language,
            String account,long generation,long policy,MemoScope scope,ReadKey group)throws Exception {
        String path="/v1/catalog/"+storefront+"/artists?ids="+String.join(",",items.keySet())+"&l="+language;
        ContentLanguageTrace.event("CONTENT_FIELD_BATCH","stage","requested","source","authorized_raw","type","artists",
            "language",language,"count",Integer.toString(items.size()),"visual_verified","false");
        JSONObject response=new JSONObject(readAuthorizedJson(path,2*1024*1024));
        checkJoinedRead(group,account,generation,policy,scope.preparation);scope.check();
        Object errors=response.opt("errors");Exception missing=new ContentMissingException();
        if(errors!=null&&!(errors instanceof JSONArray))throw new IOException("Invalid artist batch errors");
        if(errors instanceof JSONArray)for(int i=0;i<((JSONArray)errors).length();i++){
            int status=((JSONArray)errors).getJSONObject(i).optInt("status",500);
            try{checkStatus(status);missing=new IOException("Artist batch contains errors");}
            catch(AuthorizationRequiredException denied){throw denied;}
            catch(ContentMissingException absent){/* Missing IDs do not invalidate other exact resources. */}
            catch(IOException unavailable){missing=unavailable;}
        }
        JSONArray data=response.optJSONArray("data");Object next=response.opt("next");
        if(data==null||data.length()>items.size()||next!=null&&(!(next instanceof String)||!((String)next).isEmpty()))
            throw new IOException("Invalid artist batch envelope");
        Map<String,JSONObject> rows=new LinkedHashMap<>();
        for(int i=0;i<data.length();i++){
            JSONObject row=data.getJSONObject(i);String id=jsonString(row,"id");
            if(!"artists".equals(jsonString(row,"type"))||!items.containsKey(id)||rows.put(id,row)!=null)
                throw new IdentityMismatchException();
        }
        for(Map.Entry<String,JSONObject> row:rows.entrySet()){
            JSONObject attrs=row.getValue().optJSONObject("attributes");
            if(attrs==null||!boundedBatchField(attrs,"name",true)||!boundedBatchField(attrs,"artistName",false))continue;
            checkJoinedRead(group,account,generation,policy,scope.preparation);scope.check();
            String id=row.getKey(),key=fieldKey(account,policy,storefront,"artists",id,language,false);
            ContentLanguageFieldResolver.Resource fields=new ContentLanguageFieldResolver.Resource("artists",id,jsonString(attrs,"name"),
                jsonString(attrs,"artistName"),"","",officialRelation(row.getValue(),"artists"),officialRelation(row.getValue(),"albums"));
            CachedFields cached=new CachedFields(fields,monotonicNanos.getAsLong(),2*key.length()+fields.bytes(),scope);
            publishFields(key,cached);
            ReadFlight<CachedFields> item=items.get(id);item.value=cached;item.done.countDown();
            ContentLanguageTrace.event("CONTENT_FIELD_RESPONSE","resource",ContentLanguageTrace.ref("resource","artists:"+id),
                "type","artists","language",language,"identity_match","true","server_verified","false");
        }
        for(ReadFlight<CachedFields> item:items.values())if(item.done.getCount()!=0){item.failure=missing;item.done.countDown();}
    }
    private void publishFields(String key,CachedFields cached){
        synchronized(shared.lock){
            cached.scope.check();Object previous=shared.memo("fields\n"+key);
            if(previous instanceof CachedFields&&((CachedFields)previous).created>cached.created)return;
            if(cached.bytes<=NAME_CACHE_BYTES)shared.memo("fields\n"+key,cached,cached.bytes,cached.scope);
        }
    }
    /** Pure validated material return; this method never consults or writes a response/native/persistent cache. */
    private ContentLanguageFieldResolver.Resource readOfficialFields(String storefront,String resourceType,String id,String language,
            boolean biography,String account,long generation,long policy)throws Exception {
        String path="/v1/catalog/"+storefront+"/"+resourceType+"/"+id+"?l="+language+(biography?"&extend=artistBio":"");
        JSONObject response=new JSONObject(readAuthorizedJson(path,2*1024*1024));
        checkCurrent(account,generation,policy);checkJsonErrors(response);
        JSONArray data=response.optJSONArray("data");
        if(data==null||data.length()!=1||!jsonString(response,"next").isEmpty())throw new ContentMissingException();
        JSONObject entity=data.getJSONObject(0);
        if(!resourceType.equals(jsonString(entity,"type"))||!id.equals(jsonString(entity,"id")))throw new IdentityMismatchException();
        JSONObject attrs=entity.optJSONObject("attributes");
        if(attrs==null||jsonString(attrs,"name").isEmpty())throw new ContentMissingException();
        ContentLanguageFieldResolver.Resource value=new ContentLanguageFieldResolver.Resource(resourceType,id,
            jsonString(attrs,"name"),jsonString(attrs,"artistName"),resourceType.equals("songs")?jsonString(attrs,"albumName"):"",
            biography?jsonString(attrs,"artistBio"):"",officialRelation(entity,"artists"),officialRelation(entity,"albums"),
            resourceType.equals("albums")?jsonString(attrs.optJSONObject("editorialNotes"),"standard"):"");
        checkCurrent(account,generation,policy);
        ContentLanguageTrace.event("CONTENT_FIELD_RESPONSE","resource",ContentLanguageTrace.ref("resource",resourceType+":"+id),
            "type",resourceType,"language",language,"identity_match","true","server_verified","false");
        return value;
    }
    /** Owner worker only, including results returned by the bounded material readers. */
    private void cacheFields(String key,ContentLanguageFieldResolver.Resource value,MemoScope scope) {
        CachedFields cached=new CachedFields(value,monotonicNanos.getAsLong(),2*key.length()+value.bytes(),scope);
        publishFields(key,cached);rememberFields(key,cached);
    }
    /** Owner-thread promotion preserves actual completion time, not batch finish
     * time; waiting for a sibling must never silently extend a document's TTL. */
    private void rememberFields(String key,CachedFields cached){
        if(cached==null)return;cached.scope.check();int bytes=cached.bytes;
        CachedFields current=fieldResponses.get(key);
        if(current!=null&&current.scope.current()&&current.created>=cached.created)return;
        CachedFields old=fieldResponses.remove(key);if(old!=null)fieldResponseBytes-=old.bytes;
        while(!fieldResponses.isEmpty()&&(fieldResponses.size()>=NAME_CACHE_ENTRIES||fieldResponseBytes+bytes>NAME_CACHE_BYTES)){
            Iterator<Map.Entry<String,CachedFields>> iterator=fieldResponses.entrySet().iterator();fieldResponseBytes-=iterator.next().getValue().bytes;iterator.remove();
        }
        if(bytes<=NAME_CACHE_BYTES){fieldResponses.put(key,cached);fieldResponseBytes+=bytes;}
    }
    private CachedFields cachedFields(String key,boolean force){
        if(force)return null;CachedFields cached=fieldResponses.get(key);Object sharedValue=shared.memo("fields\n"+key);
        if(cached!=null&&!cached.scope.current())cached=null;
        if(sharedValue instanceof CachedFields&&(cached==null||((CachedFields)sharedValue).created>=cached.created))cached=(CachedFields)sharedValue;
        return cached;
    }
    private void cacheNames(String key,Names value,MemoScope scope){
        scope.check();
        int bytes=2*(key.length()+value.title.length()+value.artist.length()+value.album.length());
        CachedNames old=nameResponses.remove(key);if(old!=null)nameResponseBytes-=old.bytes;
        while(!nameResponses.isEmpty()&&(nameResponses.size()>=NAME_CACHE_ENTRIES||nameResponseBytes+bytes>NAME_CACHE_BYTES)){
            Iterator<CachedNames> values=nameResponses.values().iterator();nameResponseBytes-=values.next().bytes;values.remove();
        }
        if(bytes<=NAME_CACHE_BYTES){CachedNames cached=new CachedNames(value,monotonicNanos.getAsLong(),bytes,scope);nameResponses.put(key,cached);nameResponseBytes+=bytes;
            shared.memo("names\n"+key,cached,bytes,scope);}
    }
    private static ContentLanguageFieldResolver.Relation officialRelation(JSONObject owner,String expectedType){
        try{
            JSONObject relationships=owner.optJSONObject("relationships"),relation=relationships==null?null:relationships.optJSONObject(expectedType);
            if(relation==null)return ContentLanguageFieldResolver.Relation.MISSING;
            JSONArray data=relation.optJSONArray("data");
            if(data==null||data.length()>ContentLanguageFieldResolver.MAX_LINKS)return ContentLanguageFieldResolver.Relation.MISSING;
            Object next=relation.opt("next");boolean complete=next==null||next instanceof String&&((String)next).isEmpty();
            JSONObject meta=relation.optJSONObject("meta");
            if(meta!=null&&meta.has("total")){
                Object total=meta.opt("total");complete&=total instanceof Number&&((Number)total).doubleValue()==data.length();
            }
            List<ContentLanguageFieldResolver.Link> links=new ArrayList<>();
            for(int n=0;n<data.length();n++){
                JSONObject entity=data.getJSONObject(n);if(!expectedType.equals(jsonString(entity,"type")))return ContentLanguageFieldResolver.Relation.MISSING;
                JSONObject attrs=entity.optJSONObject("attributes");
                links.add(new ContentLanguageFieldResolver.Link(expectedType,jsonString(entity,"id"),jsonString(attrs,"name")));
            }
            return new ContentLanguageFieldResolver.Relation(complete,links);
        }catch(Exception invalid){return ContentLanguageFieldResolver.Relation.MISSING;}
    }

    private Names officialNames(Object client,String storefront,String resourceType,String catalog,String language,boolean raw,
            boolean force,String account,long generation,long policy) throws Exception {
        MemoScope scope=new MemoScope(readPreparation());
        String key=account+"\n"+policy+"\n"+storefront+"\n"+resourceType+"\n"+catalog+"\n"+language;
        long now=monotonicNanos.getAsLong();CachedNames existing=nameResponses.get(key);
        if(existing!=null&&!existing.scope.current())existing=null;
        if(!force){
            Object sharedValue=shared.memo("names\n"+key);
            if(sharedValue instanceof CachedNames&&(existing==null||((CachedNames)sharedValue).created>=existing.created))existing=(CachedNames)sharedValue;
        }
        checkCurrent(account,generation,policy);
        if(!force && existing!=null && now-existing.created>=0 && now-existing.created<NAME_CACHE_TTL_NANOS) {
            nameCacheHits.incrementAndGet();
            ContentLanguageTrace.event("CONTENT_NAME_RESPONSE","resource",ContentLanguageTrace.ref("resource",resourceType+":"+catalog),
                "language",language,"cache_hit","true","source","response_memo");
            return existing.names;
        }
        long started=System.nanoTime();
        ContentLanguageTrace.event("CONTENT_NAME_RESPONSE","stage","begin","resource",ContentLanguageTrace.ref("resource",resourceType+":"+catalog),
            "language",language,"cache_hit","false","source",raw?"authorized_raw":"authorized_custom");
        Names result=joinRead(new ReadKey(account,generation,policy,readPreparation(),(raw?"raw_names\n":"typed_names\n")+key,force,visibleReader),account,generation,policy,
            ()->raw?rawNames(storefront,resourceType,catalog,language):names(client,"/v1/catalog/"+storefront+"/"+resourceType+"/"+catalog,language,resourceType,catalog));
        result=new Names(result,storefront,resourceType,catalog,language);
        checkCurrent(account,generation,policy);
        cacheNames(key,result,scope);
        ContentLanguageTrace.event("CONTENT_NAME_RESPONSE","stage","validated_identity","resource",ContentLanguageTrace.ref("resource",resourceType+":"+catalog),
            "language",language,"identity_match","true","source",raw?"authorized_raw":"authorized_custom","duration_ms",elapsed(started));
        return result;
    }

    /** Called under the result wrapper lock; only the freshly returned entity shared_ptr is released. */
    private boolean explicitSubscription(Object results,int index,long expectedPersistent,String expectedCatalog) throws Exception {
        if(!ContentLanguageSourcePolicy.catalogId(expectedCatalog)) return false;
        Object resultPointer=call(results,"m");
        if(resultPointer==null) throw new InventoryChangedException();
        Object nativeResults=call(resultPointer,"get");
        if(nativeResults==null) throw new InventoryChangedException();
        Object reference=call(nativeResults,"getItemAtIdx",new Class<?>[]{int.class},index);
        try {
            if(reference==null) throw new InventoryChangedException();
            Object entity=call(reference,"get");
            if(entity==null || ((Number)call(entity,"persistentID")).longValue()!=expectedPersistent) throw new InventoryChangedException();
            // DEX converter: property32(200) selects the original playback endpoint;
            // property64(1) supplies subscriptionStoreId. Do not trust the converted
            // endpoint because UNKNOWN may be normalized to SUBSCRIPTION by fallback.
            int endpoint=((Number)call(entity,"get32BitNumericProperty",new Class<?>[]{int.class},200)).intValue();
            long catalog=((Number)call(entity,"get64BitNumericProperty",new Class<?>[]{int.class},1)).longValue();
            return ContentLanguageSourcePolicy.explicitSubscription(endpoint,catalog,expectedCatalog);
        } finally { releasePointer(reference); }
    }

    private Capability capability(Object client,String storefront,String account,boolean force,long policy) throws Exception {
        MemoScope scope=new MemoScope(readPreparation());
        String key=account+":"+storefront;
        Capability existing=capabilities.get(key);
        if(existing!=null&&!existing.scope.current())existing=null;
        if(existing==null){Object sharedValue=shared.memo("capability\n"+key);if(sharedValue instanceof Capability)existing=(Capability)sharedValue;}
        if(existing!=null && System.currentTimeMillis()-existing.created<600000L && (!force || existing.policy==policy)) {
            ContentLanguageTrace.event("CONTENT_CAPABILITY","stage","available","source","capability_memo","cache_hit","true","language",existing.defaultLanguage,"count",Integer.toString(existing.supported.size()));
            return existing;
        }
        // Keep raw storefront attributes and require the exact final read boundary.
        String json=readAuthorizedJson("/v1/storefronts/"+storefront,262144);
        JSONObject root=new JSONObject(json); checkJsonErrors(root);
        JSONArray data=root.optJSONArray("data");
        if(data==null || data.length()!=1) throw new CapabilityUnavailableException();
        JSONObject entity=data.getJSONObject(0);
        if(!storefront.equals(jsonString(entity,"id")) || !"storefronts".equals(jsonString(entity,"type"))) throw new CapabilityUnavailableException();
        JSONObject attrs=entity.getJSONObject("attributes");
        JSONArray tags=attrs.optJSONArray("supportedLanguageTags");
        if(tags==null || tags.length()<1 || tags.length()>64) throw new CapabilityUnavailableException();
        LinkedHashSet<String> supported=new LinkedHashSet<>();
        for(int i=0;i<tags.length();i++) {
            String tag=ContentLanguageSourcePolicy.tag(tags.getString(i));
            if(tag.isEmpty()) throw new CapabilityUnavailableException();
            supported.add(tag);
        }
        String defaultLanguage=ContentLanguageSourcePolicy.tag(jsonString(attrs,"defaultLanguageTag"));
        if(!supported.contains(defaultLanguage)) throw new CapabilityUnavailableException();
        scope.check();Capability fresh=new Capability(defaultLanguage,supported,policy,scope);
        if(capabilities.size()>=8)capabilities.clear();capabilities.put(key,fresh);
        shared.memo("capability\n"+key,fresh,256+2*key.length()+128*supported.size(),scope);
        ContentLanguageTrace.event("CONTENT_CAPABILITY","stage","available","source","host_response","cache_hit","false","language",defaultLanguage,"count",Integer.toString(supported.size()));
        for(String language:supported)ContentLanguageTrace.event("CONTENT_CAPABILITY","stage","supported_language","language",language);
        if(capabilityReads.incrementAndGet()<=6) HostRuntime.log("CONTENT_STOREFRONT_CAPABILITY","default="+defaultLanguage+" supported="+supported.toString());
        return fresh;
    }

    private Names rawNames(String storefront,String resourceType,String id,String language) throws Exception {
        JSONObject response=new JSONObject(readAuthorizedJson("/v1/catalog/"+storefront+"/"+resourceType+"/"+id+"?l="+language,2*1024*1024));
        checkJsonErrors(response);JSONArray data=response.optJSONArray("data");
        if(data==null || data.length()!=1)throw new ContentMissingException();
        JSONObject entity=data.getJSONObject(0);
        if(!resourceType.equals(jsonString(entity,"type")) || !id.equals(jsonString(entity,"id")))throw new IdentityMismatchException();
        JSONObject attributes=entity.optJSONObject("attributes");
        if(attributes==null || jsonString(attributes,"name").isEmpty())throw new ContentMissingException();
        return new Names(jsonString(attributes,"name"),"playlists".equals(resourceType)?"":jsonString(attributes,"artistName"),"songs".equals(resourceType)?jsonString(attributes,"albumName"):"");
    }

    private Names names(Object client,String path,String language,String expectedType,String expectedId) throws Exception {
        try(ContentLanguageRequestHooks.Scope scope=ContentLanguageRequestHooks.begin(language,path)) {
            requests.incrementAndGet();
            Map<String,String> parameters=scope.parameters(Collections.emptyMap());
            // MediaApiImpl's custom-path call accepts a CATALOG-RELATIVE suffix. The
            // verified 6.5.2 t8.D.b / 6.5.3 v8.D.d add /v1/catalog/{storefront}/ themselves.
            // Passing the final path here would duplicate that prefix and never hit the scope.
            Object response=await(client,requireProfile().custom,new Class<?>[]{String.class,Map.class},new Object[]{expectedType+"/"+expectedId,parameters});
            if(!scope.finalObserved()) {
                ContentLanguageTrace.event("CONTENT_SOURCE_READ","stage","boundary","source","authorized_custom","path",ContentLanguageTrace.path(path),"observed","false");
                throw new HostBoundaryUnavailableException();
            }
            if(response==null) throw new IOException("Empty catalog response");
            Object status=call(response,"getHttpStatusCode"); if(status instanceof Number) checkStatus(((Number)status).intValue());
            Object errors=call(response,"getErrors");
            if(errors!=null && Array.getLength(errors)>0) {
                for(int i=0;i<Array.getLength(errors);i++) {
                    Object value=call(Array.get(errors,i),"getStatus");
                    if(value instanceof Number) checkStatus(((Number)value).intValue());
                }
                throw new IOException("Catalog response contains errors");
            }
            Object data=call(response,"getData");
            if(data==null || Array.getLength(data)!=1) throw new ContentMissingException();
            Object entity=Array.get(data,0);
            if(!expectedId.equals(text(call(entity,"getId"))) || !expectedType.equals(text(call(entity,"getType")))) throw new IdentityMismatchException();
            Object attributes=call(entity,"getAttributes");
            if(attributes==null) throw new ContentMissingException();
            Names value=new Names(text(call(attributes,"getName")),"playlists".equals(expectedType)?"":text(call(attributes,"getArtistName")),"songs".equals(expectedType)?text(call(attributes,"getAlbumName")):"");
            if(value.title.isEmpty()) throw new ContentMissingException();
            return value;
        }
    }

    private Object await(Object receiver,String method,Class<?>[] prefix,Object[] arguments) throws Exception {
        return await(receiver,method,prefix,arguments,false);
    }

    private Object await(Object receiver,String method,Class<?>[] prefix,Object[] arguments,boolean erasedContinuationParameter) throws Exception {
        MaterialRead supplied=materialRead.get();final boolean automatic=supplied==null&&(visibleReader||maintenanceReader);
        final MaterialRead material=automatic?new MaterialRead(new MaterialPermit(accountNamespace(),accountGeneration.get(),ContentLanguageRuntime.sourceGeneration()),visibleTransports,false):supplied;
        try {
        Profile p=material==null?requireProfile():material.permit.profile; Class<?> continuation=type(CONTINUATION);
        long started=System.nanoTime();
        ContentLanguageTrace.event("CONTENT_SOURCE_AWAIT","stage","begin","method",method,"profile",p.api);
        Object empty=type(p.context).getDeclaredField("a").get(null);
        Object suspended=type(p.suspension).getField("COROUTINE_SUSPENDED").get(null);
        Method getContext=continuation.getMethod("getContext");
        if(!getContext.getReturnType().isInstance(empty)) throw new IllegalStateException("Coroutine context ABI mismatch");
        CountDownLatch completion=new CountDownLatch(1); AtomicReference<Object> answer=new AtomicReference<>();
        final long policy=ContentLanguageRuntime.sourceGeneration();
        Object callback=Proxy.newProxyInstance(loader,new Class<?>[]{continuation},(proxy,m,args)-> {
            if(m.getName().equals("getContext")) return empty;
            if(m.getName().equals("resumeWith")) { answer.set(args[0]);if(material!=null)material.completed();completion.countDown();return null; }
            if(m.getName().equals("toString")) return "AMEnhancerContentContinuation";
            if(m.getName().equals("hashCode")) return System.identityHashCode(proxy);
            if(m.getName().equals("equals")) return proxy==args[0];
            throw new UnsupportedOperationException("Unexpected continuation member");
        });
        Class<?>[] signature=Arrays.copyOf(prefix,prefix.length+1);
        signature[prefix.length]=erasedContinuationParameter?Object.class:continuation;
        Object[] callArguments=Arrays.copyOf(arguments,arguments.length+1); callArguments[arguments.length]=callback;
        Object value;
        Method invoke=receiver.getClass().getMethod(method,signature);
        if(material!=null)material.start();
        try { value=invoke.invoke(receiver,callArguments); }
        catch(InvocationTargetException failure) {if(material!=null)material.completed();throw cleanFailure(failure.getCause());}
        catch(Exception failure) {if(material!=null)material.completed();throw failure;}
        if(value!=suspended&&material!=null)material.completed();
        if(value==suspended) {
            ContentLanguageTrace.event("CONTENT_SOURCE_AWAIT","stage","suspended","method",method,"profile",p.api);
            awaitCompletion(completion,policy,material,materialAllowed.get(),readPreparation());
            value=answer.get();
        }
        // The host's own ResultKt.throwOnFailure handles its obfuscated Result.Failure.
        try { type(p.resultHelper).getMethod("b",Object.class).invoke(null,value); }
        catch(InvocationTargetException failure) { throw cleanFailure(failure.getCause()); }
        ContentLanguageTrace.event("CONTENT_SOURCE_AWAIT","stage","completed","method",method,"profile",p.api,"duration_ms",elapsed(started));
        return value;
        }finally {if(automatic)material.permit.open.set(false);}
    }

    private Object awaitLibrary(Object single,Profile p,long policy) throws Exception {
        Class<?> consumer=type(p.consumer);
        consumer.getMethod("accept",Object.class);
        CountDownLatch completed=new CountDownLatch(1);
        AtomicReference<Object> answer=new AtomicReference<>(); AtomicReference<Throwable> error=new AtomicReference<>();
        AtomicBoolean expired=new AtomicBoolean(); final Object gate=new Object();
        Object success=Proxy.newProxyInstance(loader,new Class<?>[]{consumer},(proxy,m,args)-> {
            if(m.getName().equals("accept")) {
                synchronized(gate) {
                    if(expired.get()) { if(args[0]!=null) try { call(args[0],"release"); } catch(Exception ignored) {} }
                    else { answer.set(args[0]); completed.countDown(); }
                }
                return null;
            }
            return objectMember(proxy,m,args);
        });
        Object failed=Proxy.newProxyInstance(loader,new Class<?>[]{consumer},(proxy,m,args)-> {
            if(m.getName().equals("accept")) {
                synchronized(gate) { if(!expired.get()) { error.set((Throwable)args[0]); completed.countDown(); } }
                return null;
            }
            return objectMember(proxy,m,args);
        });
        Object subscription=call(single,"k",new Class<?>[]{consumer,consumer},success,failed);
        boolean delivered=false;
        try {
            awaitCompletion(completed,policy,null,materialAllowed.get(),readPreparation());
            if(error.get()!=null) throw cleanFailure(error.get());
            delivered=true; return answer.get();
        } finally {
            synchronized(gate) {
                expired.set(true);
                if(!delivered && answer.get()!=null) try { call(answer.get(),"release"); } catch(Exception ignored) {}
            }
            if(subscription!=null) try { call(subscription,p.dispose); } catch(Exception ignored) {}
        }
    }
    private static final class Capability {
        final String defaultLanguage; final Set<String> supported; final long policy,created=System.currentTimeMillis();
        final MemoScope scope;
        Capability(String language,Set<String> supported,long policy,MemoScope scope) { this.defaultLanguage=language; this.supported=Collections.unmodifiableSet(supported);this.policy=policy;this.scope=scope; }
    }
    private static final class Names {
        final String title,artist,album,storefront,resourceType,catalogId,language;
        Names(String title,String artist,String album) throws IOException {
            if(title.length()>4096 || artist.length()>4096 || album.length()>4096)throw new IOException("Oversized official metadata");
            this.title=title;this.artist=artist;this.album=album;
            storefront=resourceType=catalogId=language="";
        }
        Names(Names value,String storefront,String resourceType,String catalogId,String language){
            title=value.title;artist=value.artist;album=value.album;
            this.storefront=storefront;this.resourceType=resourceType;this.catalogId=catalogId;this.language=language;
        }
    }
    private static final class CachedFields {
        final ContentLanguageFieldResolver.Resource resource;final long created;final int bytes;final MemoScope scope;
        CachedFields(ContentLanguageFieldResolver.Resource resource,long created,int bytes,MemoScope scope){this.resource=resource;this.created=created;this.bytes=bytes;this.scope=scope;}
    }
    private static final class CachedNames {
        final Names names;final long created;final int bytes;final MemoScope scope;
        CachedNames(Names names,long created,int bytes,MemoScope scope){this.names=names;this.created=created;this.bytes=bytes;this.scope=scope;}
    }
    private static final class BaselineComparison {
        final boolean matched,complete;final int checked;final String reason;
        BaselineComparison(boolean matched,boolean complete,int checked,String reason){this.matched=matched;this.complete=complete;this.checked=checked;this.reason=reason;}
    }
    private void checkCurrent(String expected,long generation,long policy) throws Exception {
        if(readPreparation()!=ContentLanguageRuntime.sourcePreparationGeneration())throw new CancellationException();
        java.util.function.BooleanSupplier allowed=materialAllowed.get();
        if(allowed!=null&&!allowed.getAsBoolean()) {
            ContentLanguageTrace.event("CONTENT_SOURCE_STALE","reason","request_permission_changed","epoch",Long.toString(policy));
            throw new CancellationException();
        }
        if(!ContentLanguageRuntime.sourceGenerationCurrent(policy)) {
            ContentLanguageTrace.event("CONTENT_SOURCE_STALE","reason","policy_changed","epoch",Long.toString(policy));throw new CancellationException();
        }
        if(generation!=accountGeneration.get() || !expected.equals(accountNamespace())) {
            ContentLanguageTrace.event("CONTENT_SOURCE_STALE","reason","account_changed","account_generation",Long.toString(generation));throw new AccountChangedException();
        }
        MemoScope scope=materialScope.get();if(scope!=null)scope.check();
    }
    private static void awaitCompletion(CountDownLatch signal,long policy,MaterialRead material,
            java.util.function.BooleanSupplier allowed,long preparation) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
        while(!signal.await(250,TimeUnit.MILLISECONDS)) {
            if(preparation!=ContentLanguageRuntime.sourcePreparationGeneration()||allowed!=null&&!allowed.getAsBoolean())throw new CancellationException();
            if(material!=null)material.permit.check();
            if(!ContentLanguageRuntime.sourceGenerationCurrent(policy)) throw new CancellationException();
            if(System.nanoTime()>=deadline) {ContentLanguageTrace.event("CONTENT_SOURCE_AWAIT","stage","timeout","epoch",Long.toString(policy));throw new TimeoutException();}
        }
        if(preparation!=ContentLanguageRuntime.sourcePreparationGeneration()||allowed!=null&&!allowed.getAsBoolean())throw new CancellationException();
        if(material!=null)material.permit.check();
        if(!ContentLanguageRuntime.sourceGenerationCurrent(policy)) throw new CancellationException();
    }
    private static Object objectMember(Object proxy,Method method,Object[] args) {
        if(method.getName().equals("toString")) return "AMEnhancerInventoryObserver";
        if(method.getName().equals("hashCode")) return System.identityHashCode(proxy);
        if(method.getName().equals("equals")) return proxy==args[0];
        throw new UnsupportedOperationException("Unexpected observer member");
    }
    private static ContentLanguageCache.Result unavailable(ContentLanguageCache.Item item,String language,ContentLanguageCache.Outcome outcome) {
        return ContentLanguageCache.Result.unavailable(item,language,outcome);
    }
    private Class<?> type(String name) throws ClassNotFoundException { return Class.forName(name,false,loader); }
    private static Profile requireProfile() throws HostNotReadyException { Profile p=profile; if(p==null) throw new HostNotReadyException(); return p; }
    private static Object requireApi() throws HostNotReadyException { Object value=api; if(value==null) throw new HostNotReadyException(); return value; }
    private static Object call(Object target,String method) throws Exception { return call(target,method,new Class<?>[0]); }
    private static Object call(Object target,String method,Class<?>[] signature,Object...arguments) throws Exception {
        try { Method member=target.getClass().getMethod(method,signature);member.setAccessible(true);return member.invoke(target,arguments); }
        catch(InvocationTargetException failure) { throw cleanFailure(failure.getCause()); }
    }
    private static void releasePointer(Object value) { if(value!=null) try { call(value,"deallocate"); } catch(Exception ignored) {} }
    private static String text(Object value) { return value instanceof String?(String)value:""; }
    private static String jsonString(JSONObject value,String key) { return value==null?"":text(value.opt(key)); }
    private static Exception cleanFailure(Throwable failure) {
        fatal(failure);
        if(failure instanceof InvocationTargetException) return cleanFailure(((InvocationTargetException)failure).getCause());
        // 6.5.3 raw requests resume Result.Failure with A8.b, not ServerException.
        // DEX-verified: T7.f.onResponse passes the response status to (int,String),
        // which stores it in public final int a. Never read b / getMessage(): the
        // other field is the unredacted HTTP response body, not safe diagnostics.
        if(failure!=null && failure.getClass().getName().equals("A8.b")) {
            Class<?> kind=failure.getClass();
            try {
                Field code=kind.getDeclaredField("a");
                int flags=code.getModifiers();
                kind.getDeclaredConstructor(int.class,String.class);
                if(kind.getSuperclass()==Exception.class && Modifier.isFinal(kind.getModifiers())
                    && code.getType()==int.class && Modifier.isPublic(flags) && Modifier.isFinal(flags) && !Modifier.isStatic(flags)) {
                    int status=code.getInt(failure);
                    if(status>=400 && status<=599) {
                        ContentLanguageTrace.event("CONTENT_HTTP_STATUS","http_status",Integer.toString(status),
                            "source","host_http_exception","profile","A8.b");
                        if(status==401 || status==403) return new AuthorizationRequiredException();
                        if(status==404) return new HttpNotFoundException();
                        return new IOException("Host HTTP response unavailable");
                    }
                }
            } catch(ReflectiveOperationException|SecurityException incompatible) {
                // Unsupported ABI is not guessed from a simple name or error body.
            }
        }
        if(failure!=null && failure.getClass().getName().equals("com.apple.android.music.model.ServerException")) {
            try {
                Object code=failure.getClass().getMethod("getErrorCode").invoke(failure);
                if(code instanceof Number) {
                    int status=((Number)code).intValue();
                    ContentLanguageTrace.event("CONTENT_HTTP_STATUS","http_status",Integer.toString(status),"source","host_exception");
                    if(status==401 || status==403) return new AuthorizationRequiredException();
                    if(status==404) return new HttpNotFoundException();
                }
            } catch(Exception ignored) {}
            return new IOException("Host catalog request failed");
        }
        return failure instanceof Exception?(Exception)failure:new IOException("Host request failed");
    }
    private static void checkStatus(int status) throws Exception {
        ContentLanguageTrace.event("CONTENT_HTTP_STATUS","http_status",Integer.toString(status));
        if(status==401 || status==403) throw new AuthorizationRequiredException();
        if(status==404) throw new HttpNotFoundException();
        if(status>=400) throw new IOException("Host HTTP response unavailable");
    }
    private static void checkJsonErrors(JSONObject response) throws Exception {
        JSONArray errors=response.optJSONArray("errors");
        if(errors!=null && errors.length()>0) {
            for(int i=0;i<errors.length();i++) checkStatus(errors.getJSONObject(i).optInt("status",500));
            throw new IOException("Storefront response contains errors");
        }
    }
    private static String traceResource(ContentLanguageCache.Item item) {
        return item.catalogId.isEmpty()?ContentLanguageTrace.ref("source",item.resourceType+":"+item.sourceId)
            :ContentLanguageTrace.ref("resource",item.resourceType+":"+item.catalogId);
    }
    private static String traceScope(String scope) {
        if(scope==null)return "unknown";
        if(scope.startsWith("selected:"))return "selected";
        return Arrays.asList("library","downloads","cloud","cache").contains(scope)?scope:"unknown";
    }
    private static String elapsed(long started) {return Long.toString(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started));}
    private static int changedMask(ContentLanguageCache.Item item,Names names) {
        return (Objects.equals(item.originalTitle,names.title)?0:1)|(Objects.equals(item.originalArtist,names.artist)?0:2)|(Objects.equals(item.originalAlbum,names.album)?0:4);
    }
    private static void fatal(Throwable failure) { if(failure instanceof VirtualMachineError || failure instanceof ThreadDeath) throw (Error)failure; }
    static final class HostNotReadyException extends Exception {}
    static final class HostBoundaryUnavailableException extends Exception {}
    static final class CapabilityUnavailableException extends Exception {}
    static final class AuthorizationRequiredException extends Exception {}
    static class ContentMissingException extends Exception {}
    /** Only an audited HTTP status may establish terminal supplemental absence.
     * Missing data/name or an incomplete batch remains ordinary retryable lack. */
    static final class HttpNotFoundException extends ContentMissingException {}
    static final class IdentityMismatchException extends Exception {}
    static final class AccountChangedException extends Exception {}
    static final class InventoryChangedException extends Exception {}
    static final class UnsupportedScopeException extends Exception {}
}
