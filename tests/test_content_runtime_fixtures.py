#!/usr/bin/env python3
"""Actual Runtime + disk Store regressions with a controllable synthetic host.

Exercises coordinator races, persistence and offline cache reuse. Does not start
Android, LSPosed or HTTP and does not count fixture success as host acceptance.
"""
from pathlib import Path
import argparse
import subprocess
import tempfile

parser = argparse.ArgumentParser()
parser.add_argument("--runtime", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageRuntime.java")
parser.add_argument("--cache", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageCache.java")
parser.add_argument("--policy", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguagePolicy.java")
parser.add_argument("--build-dir", default="build/content-runtime-fixtures")
parser.add_argument("--case", choices=("all", "cache-isolation", "catalog-alias", "visible-retry", "supplement-isolation", "automatic-library", "lyrics"), default="all")
args = parser.parse_args()
root = Path(args.build_dir)
src = root / "src"
classes = root / "classes"
classes.mkdir(parents=True, exist_ok=True)
fixtures = {
"android/app/Application.java": r'''
package android.app;
public class Application { public static volatile String process="com.apple.android.music"; public static String getProcessName(){return process;} }
''',
"android/os/Bundle.java": r'''
package android.os;
import java.util.*;
public final class Bundle {
    private final Map<String,Object> values=new HashMap<>();
    public Object get(String k){return values.get(k);}
    public boolean getBoolean(String k){return getBoolean(k,false);}
    public Bundle getBundle(String k){return (Bundle)values.get(k);}
    public String getString(String k,String d){Object v=values.get(k);return v instanceof String?(String)v:d;}
    public String getString(String k){return getString(k,null);}
    public long getLong(String k,long d){Object v=values.get(k);return v instanceof Long?(Long)v:d;}
    public int getInt(String k,int d){Object v=values.get(k);return v instanceof Integer?(Integer)v:d;}
    public boolean getBoolean(String k,boolean d){Object v=values.get(k);return v instanceof Boolean?(Boolean)v:d;}
    public void putBundle(String k,Bundle v){values.put(k,v);}public void putString(String k,String v){values.put(k,v);}
    public void putLong(String k,long v){values.put(k,v);}public void putInt(String k,int v){values.put(k,v);}public void putBoolean(String k,boolean v){values.put(k,v);}
}
''',
"android/os/SystemClock.java": r'''
package android.os;
public final class SystemClock {
    private static final java.util.concurrent.atomic.AtomicLong offset=new java.util.concurrent.atomic.AtomicLong();
    private static long fixed=-1;
    public static synchronized long elapsedRealtime(){return fixed>=0?fixed:System.nanoTime()/1000000+offset.get();}
    public static synchronized void advance(long millis){if(fixed>=0)fixed+=millis;else offset.addAndGet(millis);}
    public static synchronized void freeze(){if(fixed<0)fixed=elapsedRealtime();}
    public static synchronized void unfreeze(){if(fixed>=0){offset.set(fixed-System.nanoTime()/1000000);fixed=-1;}}
}
''',
"android/content/pm/PackageInfo.java": r'''package android.content.pm;public final class PackageInfo{public String versionName="6.5.3";}''',
"android/content/pm/PackageManager.java": r'''
package android.content.pm;
public final class PackageManager {public PackageInfo getPackageInfo(String name,int flags){android.content.Context.hostCalls++;return new PackageInfo();}}
''',
"android/content/Context.java": r'''
package android.content;
import java.io.File;
public class Context {
    public static final String CONNECTIVITY_SERVICE="connectivity";
    public static volatile int hostCalls;public final File root;
    public Context(File root){this.root=root;}
    public android.content.pm.PackageManager getPackageManager(){hostCalls++;return new android.content.pm.PackageManager();}
    public File getFilesDir(){hostCalls++;return root;}
    public Object getSystemService(String name){hostCalls++;return new android.net.ConnectivityManager();}
}
''',
"android/net/Network.java": r'''package android.net;public final class Network{}''',
"android/net/NetworkCapabilities.java": r'''
package android.net;
public final class NetworkCapabilities {
    public static final int NET_CAPABILITY_INTERNET=1,TRANSPORT_WIFI=2,TRANSPORT_ETHERNET=3;
    public boolean hasCapability(int c){return true;}public boolean hasTransport(int t){return t==TRANSPORT_WIFI && ConnectivityManager.wifi;}
}
''',
"android/net/ConnectivityManager.java": r'''
package android.net;
public final class ConnectivityManager {
    public static volatile boolean online=true,wifi=true,failRead;
    public Network getActiveNetwork(){if(failRead)throw new IllegalStateException("synthetic connectivity read failure");return online?new Network():null;}
    public NetworkCapabilities getNetworkCapabilities(Network n){return n==null?null:new NetworkCapabilities();}
}
''',
"cn/cxits/amenhancer/HostRuntime.java": r'''
package cn.cxits.amenhancer;
final class HostRuntime {static volatile android.content.Context context;static void log(String label,String message){} }
''',
"cn/cxits/amenhancer/HostApp.java": r'''package cn.cxits.amenhancer;final class HostApp{static final String PACKAGE="com.apple.android.music";}''',
"cn/cxits/amenhancer/BuildStamp.java": r'''package cn.cxits.amenhancer;final class BuildStamp{static final String ID="synthetic-runtime";}''',
"cn/cxits/amenhancer/ContentLanguagePreferences.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguagePreferences{
    static String safe(String value){return value==null?"":value;}
    static String safeEditorialStorefront(String value){try{return ContentLanguagePolicy.editorialStorefront(value);}catch(IllegalArgumentException bad){return "";}}
}
''',
"cn/cxits/amenhancer/ContentLanguageRequestHooks.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageRequestHooks{
    private static long epoch;static void invalidateCapabilities(){epoch++;}static long capabilityEpoch(){return epoch;}
    static android.os.Bundle diagnostics(){return new android.os.Bundle();}
}
''',
"cn/cxits/amenhancer/ContentLanguageDisplayHooks.java": r'''
package cn.cxits.amenhancer;
import java.util.concurrent.Callable;
final class ContentLanguageDisplayHooks{
    static final java.util.concurrent.atomic.AtomicInteger refreshes=new java.util.concurrent.atomic.AtomicInteger();
    static volatile Runnable onRefresh;
    static void install(ClassLoader loader){}static int refresh(){int n=refreshes.incrementAndGet();Runnable r=onRefresh;if(r!=null)r.run();return n;}static String diagnostics(){return "synthetic";}
    static <T>T withOriginalValues(Callable<T> read)throws Exception{return read.call();}
}
''',
"cn/cxits/amenhancer/ContentLanguageRenderHooks.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageRenderHooks{
    static final java.util.concurrent.atomic.AtomicInteger refreshes=new java.util.concurrent.atomic.AtomicInteger();
    static final java.util.concurrent.atomic.AtomicInteger reobserves=new java.util.concurrent.atomic.AtomicInteger();
    static volatile Runnable onRefresh;
    static volatile Runnable onReobserve;
    static void requestRefresh(){refreshes.incrementAndGet();Runnable current=onRefresh;if(current!=null)current.run();}
    static void reobserveAttached(){reobserves.incrementAndGet();Runnable current=onReobserve;if(current!=null)current.run();}
}
''',
"cn/cxits/amenhancer/ContentLanguageHostSource.java": r'''
package cn.cxits.amenhancer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;
final class ContentLanguageHostSource implements Source {
    static boolean hasCompatibleProfile(){return true;}
    static final AtomicInteger constructors=new AtomicInteger(),fetches=new AtomicInteger(),accountReads=new AtomicInteger();
    static final AtomicInteger readerForks=new AtomicInteger(),visibleActive=new AtomicInteger(),visiblePeak=new AtomicInteger();
    final int visibleLane;int maintenanceLane=-1;
    static final List<String> fetchOrder=new CopyOnWriteArrayList<>();
    static final List<String> fetchedSources=new CopyOnWriteArrayList<>();
    static volatile int constructorFailures;static volatile boolean signedOut;
    static volatile Outcome fetchOutcome=Outcome.VERIFIED;
    static volatile String identity="account-A";
    static volatile CountDownLatch accountEntered,accountRelease,fetchEntered,fetchRelease;
    static volatile java.util.function.BooleanSupplier lastFetchGuard;
    static volatile List<Item> inventory=Collections.emptyList();
    ContentLanguageHostSource(ClassLoader loader,String salt,java.io.File inventoryRoot){visibleLane=-1;constructors.incrementAndGet();if(constructorFailures>0){constructorFailures--;throw new IllegalStateException("synthetic constructor failure");}}
    private ContentLanguageHostSource(int lane){visibleLane=lane;readerForks.incrementAndGet();}
    ContentLanguageHostSource(ClassLoader loader,String salt,java.io.File inventoryRoot,Store store){this(loader,salt,inventoryRoot);}
    private ContentLanguageHostSource(int lane,boolean maintenance){visibleLane=-1;maintenanceLane=lane;}
    ContentLanguageHostSource forkMaintenanceScanner(){return new ContentLanguageHostSource(-2,true);}
    ContentLanguageHostSource forkMaintenanceReader(int lane){if(lane<0||lane>=ContentLanguageConcurrency.AUTOMATIC_LIBRARY_LANES)throw new AssertionError("unbounded automatic reader");return new ContentLanguageHostSource(lane,true);}
    static volatile boolean automaticEnabled;
    static volatile String automaticRevision="native-1";
    static volatile List<Item> automaticInventory=Collections.emptyList();
    static final AtomicInteger automaticScans=new AtomicInteger(),automaticProbes=new AtomicInteger(),automaticPeak=new AtomicInteger(),automaticActive=new AtomicInteger();
    static final List<String> automaticCursors=new CopyOnWriteArrayList<>();
    static final Map<String,FetchGate> heldMaintenanceRepresentatives=new ConcurrentHashMap<>();
    static final Set<String> maintenanceRepresentativeCalls=ConcurrentHashMap.newKeySet();
    void prepareMaintenanceRepresentative(Item item,java.util.function.BooleanSupplier allowed)throws Exception{
        if(maintenanceLane<0||!Thread.currentThread().getName().equals("AMEnhancer-content-library-"+maintenanceLane))throw new AssertionError("representative preparation escaped its background lane");
        if(!"albums".equals(item.resourceType))throw new AssertionError("non-album cache hit entered representative preparation");
        if(!allowed.getAsBoolean())throw new CancellationException();
        FetchGate held=heldMaintenanceRepresentatives.get(item.catalogId);
        if(held!=null){held.guard=allowed;held.entered.countDown();if(!held.release.await(10,TimeUnit.SECONDS))throw new TimeoutException();}
        if(!allowed.getAsBoolean())throw new CancellationException();maintenanceRepresentativeCalls.add(item.catalogId);
    }
    String maintenanceRevision(java.util.function.BooleanSupplier allowed)throws Exception{
        if(!automaticEnabled)throw new HostNotReadyException();
        if(!allowed.getAsBoolean())throw new CancellationException();automaticProbes.incrementAndGet();return automaticRevision;
    }
    Page scanMaintenance(String cursor,int limit,java.util.function.BooleanSupplier allowed)throws Exception{
        if(maintenanceLane!=-2||!Thread.currentThread().getName().equals("AMEnhancer-content-library-scan"))throw new AssertionError("automatic scanner lost its fixed owner");
        String revision=maintenanceRevision(allowed);automaticScans.incrementAndGet();automaticCursors.add(cursor);
        int start=0;if(!cursor.isEmpty()){
            String[] parts=cursor.split("\\|",-1);if(parts.length!=2||!revision.equals(parts[0]))throw new InventoryChangedException();start=Integer.parseInt(parts[1]);
        }
        List<Item> items=automaticInventory;int end=Math.min(items.size(),start+Math.min(limit,8));
        if(!cursor.isEmpty()&&start>=items.size())throw new InventoryChangedException();return new Page(items.subList(start,end),revision+"|"+end,end==items.size());
    }

    ContentLanguageHostSource forkVisibleReader(int lane){if(lane<0||lane>=ContentLanguageConcurrency.VISIBLE_RESOURCES)throw new AssertionError("unbounded visible reader");return new ContentLanguageHostSource(lane);}
    static final class FetchGate{final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);volatile java.util.function.BooleanSupplier guard;}
    static final Map<String,FetchGate> heldFetches=new ConcurrentHashMap<>();
    static final Map<String,FetchGate> heldSupplements=new ConcurrentHashMap<>();
    static final Map<String,Runnable> afterVisibleOwner=new ConcurrentHashMap<>();
    static final ThreadLocal<Boolean> ownerPhase=new ThreadLocal<>();
    static final class VisibleFetch {
        final Result result,completed;final FetchGate supplement;
        final long epoch=ContentLanguageRuntime.sourceGeneration(),preparation=ContentLanguageRuntime.sourcePreparationGeneration();
        final String account=currentNamespace();
        VisibleFetch(Result result,Result completed,FetchGate supplement){this.result=result;this.completed=completed;this.supplement=supplement;}
        boolean pending(){return supplement!=null;}
        boolean current(){return epoch==ContentLanguageRuntime.sourceGeneration()&&preparation==ContentLanguageRuntime.sourcePreparationGeneration()&&account.equals(currentNamespace());}
    }
    VisibleFetch fetchVisible(Item item,String language,boolean force,java.util.function.BooleanSupplier allowed)throws Exception{
        Result result;ownerPhase.set(true);
        try{result=fetch(item,language,force,allowed);}finally{ownerPhase.remove();}
        FetchGate gate=heldSupplements.get(item.catalogId);
        if(gate==null||!result.hasDisplay())return new VisibleFetch(result,result,null);
        Extra pending=new Extra(Extra.VERSION,true,"",Collections.emptySet(),"PENDING","PENDING","NOT_APPLICABLE");
        Result partial=new Result(result.outcome,result.catalogId,result.storefront,result.requestedLanguage,result.actualLanguage,
            result.title,result.artist,result.album,result.provenance,result.resourceType,result.displayStorefront,pending);
        Result complete=new Result(result.outcome,result.catalogId,result.storefront,result.requestedLanguage,result.actualLanguage,
            result.title,"related-"+item.catalogId,result.album,result.provenance,result.resourceType,result.displayStorefront,result.extra);
        Result configured=completedResults.get(item.catalogId);if(configured!=null)complete=configured;
        Runnable action=afterVisibleOwner.remove(item.catalogId);if(action!=null)action.run();
        return new VisibleFetch(partial,complete,gate);
    }
    Result completeVisibleFetch(VisibleFetch pending,java.util.function.BooleanSupplier allowed)throws Exception{
        return completeVisibleFetch(pending,allowed,null);
    }
    static final Map<String,Result> progressResults=new ConcurrentHashMap<>(),completedResults=new ConcurrentHashMap<>();
    static final Set<String> failingSupplements=ConcurrentHashMap.newKeySet();
    static final List<String> supplementOrder=new CopyOnWriteArrayList<>();
    Result completeVisibleFetch(VisibleFetch pending,java.util.function.BooleanSupplier allowed,java.util.function.Consumer<Result> progress)throws Exception{
        if(!Thread.currentThread().getName().equals("AMEnhancer-content-visible-fields"))throw new AssertionError("supplement reused primary source worker");
        if(!pending.current()||!allowed.getAsBoolean())throw new CancellationException();
        pending.supplement.guard=allowed;pending.supplement.entered.countDown();supplementOrder.add(pending.result.catalogId);
        Result partial=progressResults.get(pending.result.catalogId);if(progress!=null&&partial!=null)progress.accept(partial);
        if(!pending.supplement.release.await(10,TimeUnit.SECONDS))throw new TimeoutException();
        if(!pending.current()||!allowed.getAsBoolean())throw new CancellationException();
        if(failingSupplements.contains(pending.result.catalogId))throw new java.io.IOException("synthetic late supplement failure");
        return pending.completed;
    }
    static final Map<String,Outcome> perItemOutcomes=new ConcurrentHashMap<>();
    static final Map<String,Result> perItemResults=new ConcurrentHashMap<>();
    static final Set<String> throwingItems=ConcurrentHashMap.newKeySet();
    static final Map<String,AtomicInteger> sourceNotReady=new ConcurrentHashMap<>();
    static final AtomicInteger readinessChecks=new AtomicInteger();
    static void checkSourceReady(Item item)throws HostNotReadyException{
        AtomicInteger remaining=sourceNotReady.get(item.identityKey());if(remaining==null)return;
        readinessChecks.incrementAndGet();if(remaining.getAndUpdate(n->Math.max(0,n-1))>0)throw new HostNotReadyException();
    }
    static final AtomicLong representativeGeneration=new AtomicLong();
    static final AtomicInteger representativeReads=new AtomicInteger(),representativeRestores=new AtomicInteger(),ordinaryRepresentativeChecks=new AtomicInteger();
    static final Set<String> restorableRepresentativeSources=ConcurrentHashMap.newKeySet();
    static final Map<String,RepresentativeProof> representativeProofs=new ConcurrentHashMap<>();
    static final class RepresentativeProof {
        final Item observed,collection,song;final long representativeId;final int libraryCount;
        final long generation=representativeGeneration.get(),policy=ContentLanguageRuntime.sourceGeneration(),preparation=ContentLanguageRuntime.sourcePreparationGeneration();
        final String account=currentNamespace();
        RepresentativeProof(Item observed,Item collection,Item song,long member,int count){this.observed=observed;this.collection=collection;this.song=song;representativeId=member;libraryCount=count;}
        boolean current(){return generation==representativeGeneration.get()&&policy==ContentLanguageRuntime.sourceGeneration()
            &&preparation==ContentLanguageRuntime.sourcePreparationGeneration()&&account.equals(currentNamespace());}
    }
    RepresentativeProof restoreVisibleCollectionRepresentative(Item observed,long member,int count,java.util.function.BooleanSupplier allowed)throws Exception{
        if(!allowed.getAsBoolean())throw new CancellationException();
        if(!restorableRepresentativeSources.contains(observed.sourceId))return null;
        representativeRestores.incrementAndGet();checkSourceReady(observed);
        return representativeProof(observed,member,count);
    }
    RepresentativeProof resolveVisibleCollectionRepresentative(Item observed,long member,int count,java.util.function.BooleanSupplier allowed){
        if(!allowed.getAsBoolean())throw new CancellationException();representativeReads.incrementAndGet();
        return representativeProof(observed,member,count);
    }
    private RepresentativeProof representativeProof(Item observed,long member,int count){
        RepresentativeProof seed=representativeProofs.get(observed.sourceId);
        if(seed==null||member!=seed.representativeId||count!=seed.libraryCount)return null;
        if(!seed.observed.originalTitle.equals(observed.originalTitle)||!seed.observed.originalArtist.equals(observed.originalArtist)
                ||!seed.observed.originalAlbum.equals(observed.originalAlbum))return null;
        return new RepresentativeProof(observed,seed.collection,seed.song,seed.representativeId,seed.libraryCount);
    }
    static void install(ClassLoader loader){}
    void beginInventory(){}
    public void validateInventory(String scope,String cursor){}
    static android.os.Bundle diagnostics(){android.os.Bundle b=new android.os.Bundle();b.putInt("syntheticFetches",fetches.get());return b;}
    static String currentNamespace(){return digest(identity+":"+ContentLanguageRuntime.libraryIncarnation());}
    public String accountNamespace()throws Exception{
        accountReads.incrementAndGet();if(signedOut)throw new AuthorizationRequiredException();
        CountDownLatch entered=accountEntered,release=accountRelease;
        if(entered!=null){accountEntered=null;entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new TimeoutException();}
        return currentNamespace();
    }
    public Page scan(String scope,String cursor,int limit){
        List<Item> items=inventory;int start=cursor.isEmpty()?0:Integer.parseInt(cursor),end=Math.min(items.size(),start+limit);
        return new Page(items.subList(start,end),end==items.size()?"":Integer.toString(end),end==items.size());
    }
    static final AtomicInteger visibleIdentityCalls=new AtomicInteger();
    static volatile int visibleIdentityFailures;
    Item verifiedVisibleItem(Item item)throws InventoryChangedException{
        visibleIdentityCalls.incrementAndGet();
        if(visibleIdentityFailures>0){visibleIdentityFailures--;throw new InventoryChangedException();}
        return item.sourceId.startsWith("catalog:") ? item : null;
    }
    Item verifiedVisibleItem(Item item,java.util.function.BooleanSupplier allowed)throws Exception{
        if(!allowed.getAsBoolean())throw new CancellationException();
        if(restorableRepresentativeSources.contains(item.sourceId))ordinaryRepresentativeChecks.incrementAndGet();
        checkSourceReady(item);
        Item verified=verifiedVisibleItem(item);
        if(maintenanceLane>=0){Item proof=aliasProofs.get(item.resourceType+"\n"+item.sourceId);if(proof!=null&&proof.catalogId.equals(item.catalogId)&&proof.originalTitle.equals(item.originalTitle)&&proof.originalArtist.equals(item.originalArtist)&&proof.originalAlbum.equals(item.originalAlbum))verified=proof;}
        if(!allowed.getAsBoolean())throw new CancellationException();return verified;
    }
    static final AtomicInteger lyricBaselineCalls=new AtomicInteger();
    static volatile Outcome lyricBaseline=Outcome.VERIFIED;static volatile String lyricThread="";
    static volatile CountDownLatch lyricEntered,lyricRelease;
    Outcome verifyVisibleLyricsSource(Item item,java.util.function.BooleanSupplier allowed)throws Exception {
        lyricBaselineCalls.incrementAndGet();lyricThread=Thread.currentThread().getName();
        if(!ContentLanguageRuntime.sourceGenerationCurrent(ContentLanguageRuntime.sourceGeneration()))throw new AssertionError("visible lyric source permit missing");
        if(!allowed.getAsBoolean())throw new CancellationException();
        CountDownLatch entered=lyricEntered,release=lyricRelease;
        if(entered!=null){lyricEntered=null;entered.countDown();if(!release.await(5,TimeUnit.SECONDS))throw new TimeoutException();}
        if(!allowed.getAsBoolean())throw new CancellationException();return lyricBaseline;
    }
    static final Map<String,Item> aliasProofs=new ConcurrentHashMap<>();
    static final Map<String,Item> completedAliasProofs=new ConcurrentHashMap<>();
    static final AtomicInteger aliasResolutions=new AtomicInteger();
    static volatile String aliasThread="";static volatile CountDownLatch aliasEntered,aliasRelease;
    Item resolveVisibleLibraryItem(Item item)throws Exception{
        aliasThread=Thread.currentThread().getName();aliasResolutions.incrementAndGet();
        CountDownLatch entered=aliasEntered,release=aliasRelease;
        if(entered!=null){aliasEntered=null;entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new TimeoutException();}
        Item proof=aliasProofs.get(item.resourceType+"\n"+item.sourceId);
        if(!item.catalogId.isEmpty()||proof==null||!Objects.equals(proof.originalTitle,item.originalTitle)
                ||!Objects.equals(proof.originalArtist,item.originalArtist)||!Objects.equals(proof.originalAlbum,item.originalAlbum))return null;
        return proof;
    }
    Item resolveVisibleLibraryItem(Item item,java.util.function.BooleanSupplier allowed)throws Exception{
        if(!allowed.getAsBoolean())throw new CancellationException();
        if(restorableRepresentativeSources.contains(item.sourceId))ordinaryRepresentativeChecks.incrementAndGet();
        checkSourceReady(item);
        Item resolved=resolveVisibleLibraryItem(item);if(!allowed.getAsBoolean())throw new CancellationException();
        if(resolved!=null)completedAliasProofs.put(item.resourceType+"\n"+item.sourceId,resolved);
        return resolved;
    }
    static final AtomicInteger warmCalls=new AtomicInteger(),warmPublished=new AtomicInteger();
    static volatile boolean warmFailure;static volatile String warmRegion="",warmThread="",publishedRegion="";
    static volatile java.util.function.BooleanSupplier warmGuard;
    static volatile CountDownLatch warmEntered,warmRelease;
    boolean warmEditorialCapabilities(String region,java.util.function.BooleanSupplier allowed)throws Exception {
        warmCalls.incrementAndGet();warmRegion=region;warmThread=Thread.currentThread().getName();warmGuard=allowed;
        if(!ContentLanguageRuntime.sourceGenerationCurrent(ContentLanguageRuntime.sourceGeneration()))
            throw new AssertionError("capability warm lacks its bounded worker permit");
        CountDownLatch entered=warmEntered,release=warmRelease;
        if(entered!=null){warmEntered=null;entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new TimeoutException();}
        if(warmFailure)throw new java.io.IOException("synthetic optional capability failure");
        if(!allowed.getAsBoolean())return false;
        publishedRegion=region;warmPublished.incrementAndGet();return true;
    }
    static final AtomicInteger largestBatch=new AtomicInteger();
    static final AtomicInteger observedBatchCalls=new AtomicInteger();
    static volatile java.util.List<Item> lastObservedBatch;
    static volatile java.util.function.Consumer<java.util.List<Item>> onObservedPrefetch;
    static volatile java.util.function.BooleanSupplier lastBatchGuard;
    static volatile Runnable onPrefetch;
    void prefetchVisibleObserved(java.util.function.Supplier<java.util.List<Item>> items,String language,java.util.function.BooleanSupplier allowed){
        if(allowed.getAsBoolean())prefetchVisibleObserved(items.get(),language,allowed);
    }
    void prefetchVisibleObserved(java.util.List<Item> items,String language,java.util.function.BooleanSupplier allowed){
        observedBatchCalls.incrementAndGet();java.util.List<Item> copy=new java.util.ArrayList<>(items);lastObservedBatch=copy;
        java.util.function.Consumer<java.util.List<Item>> action;synchronized(ContentLanguageHostSource.class){action=onObservedPrefetch;onObservedPrefetch=null;}
        if(action!=null)action.accept(copy);
        prefetchVisibleCatalog(items,language,allowed);
    }
    void prefetchVisibleCatalog(java.util.List<Item> items,String language,java.util.function.BooleanSupplier allowed){
        if(!allowed.getAsBoolean())throw new AssertionError("prefetch entered without its scoped runtime/network permit");
        largestBatch.accumulateAndGet(items.size(),Math::max);lastBatchGuard=allowed;
        Runnable action;synchronized(ContentLanguageHostSource.class){action=onPrefetch;onPrefetch=null;}if(action!=null)action.run();
    }
    public Result fetch(Item i,String lang,boolean force)throws Exception{
        fetchOrder.add(i.catalogId);fetchedSources.add(i.sourceId);fetches.incrementAndGet();CountDownLatch entered,release;
        synchronized(ContentLanguageHostSource.class){entered=fetchEntered;release=fetchRelease;fetchEntered=null;}
        if(entered!=null){entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new TimeoutException();}
        FetchGate held=heldFetches.get(i.catalogId);if(held!=null){held.entered.countDown();if(!held.release.await(10,TimeUnit.SECONDS))throw new TimeoutException();}
        FetchGate fields=heldSupplements.get(i.catalogId);
        if(fields!=null&&!Boolean.TRUE.equals(ownerPhase.get())){fields.entered.countDown();if(!fields.release.await(10,TimeUnit.SECONDS))throw new TimeoutException();}
        if(throwingItems.contains(i.identityKey()))throw new java.io.IOException("synthetic independent resource failure");
        Outcome selectedOutcome=perItemOutcomes.getOrDefault(i.identityKey(),fetchOutcome);
        if(selectedOutcome!=Outcome.VERIFIED)return Result.unavailable(i,lang,selectedOutcome);
        Result configured=perItemResults.get(i.identityKey());if(configured!=null)return configured;
        return new Result(Outcome.VERIFIED,i.catalogId,i.storefront.isEmpty()?"us":i.storefront,lang,lang,
            "target-"+i.catalogId+"-"+(i.storefront.isEmpty()?"us":i.storefront),"artist","album","synthetic-runtime",i.resourceType,
            i.storefront.isEmpty()?"us":i.storefront,new Extra(Extra.VERSION,false,"",Collections.emptySet(),"PRESERVED_OFFICIAL_CREDIT","PRESERVED_OFFICIAL_CREDIT","NOT_APPLICABLE"));
    }
    Result fetch(Item i,String lang,boolean force,java.util.function.BooleanSupplier allowed)throws Exception{
        lastFetchGuard=allowed;if(!allowed.getAsBoolean())throw new CancellationException();
        FetchGate held=heldFetches.get(i.catalogId);if(held!=null)held.guard=allowed;
        if(visibleLane>=0){
            if(!Thread.currentThread().getName().equals("AMEnhancer-content-visible-"+visibleLane))throw new AssertionError("mutable source escaped its fixed owner lane");
            visiblePeak.accumulateAndGet(visibleActive.incrementAndGet(),Math::max);
        }
        if(maintenanceLane>=0){
            if(!Thread.currentThread().getName().equals("AMEnhancer-content-library-"+maintenanceLane))throw new AssertionError("automatic source escaped its fixed owner lane");
            automaticPeak.accumulateAndGet(automaticActive.incrementAndGet(),Math::max);
        }
        try{Result result=fetch(i,lang,force);if(!allowed.getAsBoolean())throw new CancellationException();return result;}
        finally{if(visibleLane>=0)visibleActive.decrementAndGet();if(maintenanceLane>=0)automaticActive.decrementAndGet();}
    }
    static final class AuthorizationRequiredException extends Exception{}static final class InventoryChangedException extends Exception{}
    static final class AccountChangedException extends Exception{}static final class HostNotReadyException extends Exception{}
}
''',
"cn/cxits/amenhancer/ContentLanguageMediaMetadataHooks.java": r'''
package cn.cxits.amenhancer;final class ContentLanguageMediaMetadataHooks{static void prepareProvenance(java.io.File root){}}
''',
"cn/cxits/amenhancer/ContentLanguageMetadataProvenance.java": r'''
package cn.cxits.amenhancer;final class ContentLanguageMetadataProvenance{static boolean matchesSource(String handle,String alias){return handle.equals("opaque:"+ContentLanguageCache.digest(alias));}}
''',
"cn/cxits/amenhancer/ContentLanguageInventoryIndex.java": r'''
package cn.cxits.amenhancer; final class ContentLanguageInventoryIndex {static final class SpaceException extends java.io.IOException{}static final class LimitException extends java.io.IOException{}static final class ChangedException extends java.io.IOException{}}
''',
"cn/cxits/amenhancer/ContentLanguageLyricsCache.java": r'''
package cn.cxits.amenhancer; final class ContentLanguageLyricsCache {static final class SpaceException extends java.io.IOException{}}
''',
"cn/cxits/amenhancer/ContentLanguageLyricsHooks.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageLyricsHooks {
    static volatile boolean active,lastPreserve;static final java.util.concurrent.atomic.AtomicInteger rebuildCalls=new java.util.concurrent.atomic.AtomicInteger();
    static volatile Runnable onRebuild;
    static volatile String materialKey="synthetic-default-material";static volatile ContentLanguageCache.Item visibleOwner;
    static volatile boolean storageFailure,ownerProbeFailure;
    static final java.util.Set<String> visibleCached=java.util.concurrent.ConcurrentHashMap.newKeySet();
    static String selectionKey(){return materialKey;}
    static boolean observedCurrent(ContentLanguageCache.Item item,String key){ContentLanguageCache.Item owner=visibleOwner;
        if(ownerProbeFailure)throw new IllegalStateException("synthetic current owner read failure");
        return active&&owner!=null&&key.equals(materialKey)&&owner.sourceId.equals(item.sourceId)&&owner.catalogId.equals(item.catalogId)
            &&owner.originalTitle.equals(item.originalTitle)&&owner.originalArtist.equals(item.originalArtist)&&owner.originalAlbum.equals(item.originalAlbum);}
    static boolean hasCached(ContentLanguageCache.Item item){return visibleCached.contains(materialKey+"\n"+item.sourceId);}
    static void retryObserved(){ContentLanguageCache.Item owner=visibleOwner;if(owner!=null)ContentLanguageRuntime.observeVisibleLyrics(owner);}
    static boolean enabled(){return active;}static void invalidateAccount(){}static void ready(java.io.File root,String account,long epoch){}
    static android.os.Bundle status(){return new android.os.Bundle();}
    static void reconcileInventory(java.util.Set<String> sources,ContentLanguageCache.Guard guard,ContentLanguageCache.Ticket ticket){}
    static android.os.Bundle clearSelected(java.io.File root,String account,long epoch,ContentLanguageCache.Guard guard,ContentLanguageCache.Ticket ticket){return new android.os.Bundle();}
    static ContentLanguageCache.Outcome rebuild(ContentLanguageHostSource source,ContentLanguageCache.Item item,boolean force,boolean online,ContentLanguageCache.Guard guard,ContentLanguageCache.Ticket ticket)throws Exception{
        if(!active)return null;Runnable action=onRebuild;if(action!=null){onRebuild=null;action.run();}
        if(ticket.jobId.startsWith("visible-lyrics-")){
            if(!guard.current(ticket))throw new ContentLanguageLyricsCache.CancelledException();
            if(!ContentLanguageRuntime.sourceGenerationCurrent(ContentLanguageRuntime.sourceGeneration()))throw new AssertionError("visible lyric material permit missing");
            if(storageFailure)throw new ContentLanguageLyricsCache.StorageException("synthetic persistent write failure");
            if(!item.preserveOriginal&&online)visibleCached.add(materialKey+"\n"+item.sourceId);
        }
        rebuildCalls.incrementAndGet();lastPreserve=item.preserveOriginal;return item.preserveOriginal?ContentLanguageCache.Outcome.CUSTOM_PRESERVED:ContentLanguageCache.Outcome.VERIFIED;
    }
}
''',
"cn/cxits/amenhancer/ContentLanguageSourcePolicy.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageSourcePolicy {
    static boolean validScope(String scope){return ContentLanguageCache.validScope(scope);}
    static boolean resourceId(String type,String id){return id!=null && (("songs".equals(type)||"albums".equals(type)||"artists".equals(type)) ? id.matches("[1-9][0-9]{0,19}") : "playlists".equals(type)&&id.startsWith("pl."));}
    static boolean visibleLibraryAlias(String type,String source){
        if(!java.util.Arrays.asList("songs","albums","artists").contains(type)||source==null)return false;
        if(source.startsWith("library:")){try{long pid=Long.parseLong(source.substring(8));return pid!=0&&source.equals("library:"+pid);}catch(NumberFormatException invalid){return false;}}
        return source.startsWith("cloud:")&&source.substring(6).matches("[A-Za-z0-9][A-Za-z0-9._-]{0,191}");
    }
    static boolean requiresNetworkScan(String scope,String cursor){return "cloud".equals(scope)||scope.startsWith("selected:");}
}
''',
"cn/cxits/amenhancer/ContentLanguageRuntimeFixtureTests.java": r'''
package cn.cxits.amenhancer;
import android.os.Bundle;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static cn.cxits.amenhancer.ContentLanguageCache.*;
public final class ContentLanguageRuntimeFixtureTests {
    static int checks;static long revision;static final String ORIGINAL="original";
    static final Map<String,String> displaySources=new ConcurrentHashMap<>();
    static void equal(Object a,Object b,String why){checks++;if(!Objects.equals(a,b))throw new AssertionError(why+" expected="+a+" actual="+b);}
    static void check(boolean b,String why){equal(true,b,why);}
    static Object field(String name)throws Exception{Field f=ContentLanguageRuntime.class.getDeclaredField(name);f.setAccessible(true);return f.get(null);}
    static void setField(String name,Object value)throws Exception{Field f=ContentLanguageRuntime.class.getDeclaredField(name);f.setAccessible(true);f.set(null,value);}
    static final class BeginPausedStore extends Store {
        final CountDownLatch published=new CountDownLatch(1),release=new CountDownLatch(1);
        BeginPausedStore(java.io.File root)throws java.io.IOException{super(root,DEFAULT_LIMIT);}
        @Override synchronized Job begin(String account,String language,long revision,String scope,boolean force)throws java.io.IOException{
            Job result=super.begin(account,language,revision,scope,force);
            published.countDown();
            try{if(!release.await(10,TimeUnit.SECONDS))throw new java.io.IOException("fixture begin barrier timed out");}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.IOException(e);}
            return result;
        }
    }
    static final class ActivationPausedStore extends Store {
        final String heldSource,followingSource;
        final CountDownLatch committed=new CountDownLatch(1),release=new CountDownLatch(1),followingCommitted=new CountDownLatch(1);
        ActivationPausedStore(java.io.File root,String held,String following)throws java.io.IOException{super(root,DEFAULT_LIMIT);heldSource=held;followingSource=following;}
        @Override Entry activate(Job job,Item item,Result result,Guard guard)throws java.io.IOException{
            Entry entry=super.activate(job,item,result,guard);
            if(heldSource.equals(item.sourceId)){
                committed.countDown();
                try{if(!release.await(10,TimeUnit.SECONDS))throw new java.io.IOException("fixture activation barrier timed out");}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.IOException(e);}
            }else if(followingSource.equals(item.sourceId))followingCommitted.countDown();
            return entry;
        }
    }
    static final class FailAfterPointerStore extends Store {
        final java.io.File root;
        FailAfterPointerStore(java.io.File root)throws java.io.IOException{super(root,DEFAULT_LIMIT);this.root=root;}
        @Override synchronized Job begin(String account,String language,long revision,String scope,boolean force)throws java.io.IOException{
            Job result=super.begin(account,language,revision,scope,force);
            java.io.File stage=new java.io.File(new java.io.File(new java.io.File(root,"jobs"),result.ticket.jobId),"job.properties.stage");
            if(!stage.mkdir())throw new java.io.IOException("cannot inject real staging failure");
            Files.write(new java.io.File(stage,"blocker").toPath(),new byte[]{1});
            return result;
        }
    }
    static ExecutorService worker()throws Exception{return (ExecutorService)field("worker");}
    static ScheduledExecutorService visibleCoordinator()throws Exception{
        try{return (ScheduledExecutorService)field("visibleCoordinator");}
        catch(NoSuchFieldException oldProduction){return (ScheduledExecutorService)worker();}
    }
    static ScheduledExecutorService preparationWorker()throws Exception{
        try{return (ScheduledExecutorService)field("preparationWorker");}
        catch(NoSuchFieldException oldProduction){return (ScheduledExecutorService)worker();}
    }
    static <T>T work(Callable<T> work)throws Exception{return worker().submit(work).get(15,TimeUnit.SECONDS);}
    static void barrier()throws Exception{
        // Drain the bounded first-frame visible admission window as well as
        // immediate worker tasks before asserting an offline/invalidated state.
        preparationWorker().schedule(()->{},40,TimeUnit.MILLISECONDS).get(15,TimeUnit.SECONDS);
        ((ScheduledExecutorService)worker()).schedule(()->{},40,TimeUnit.MILLISECONDS).get(15,TimeUnit.SECONDS);
        preparationWorker().submit(()->{}).get(15,TimeUnit.SECONDS);
        visibleCoordinator().schedule(()->{},40,TimeUnit.MILLISECONDS).get(15,TimeUnit.SECONDS);
        until(()->ContentLanguageRuntime.status().getInt("visibleQueued",0)==0
            &&ContentLanguageRuntime.status().getInt("visibleRunning",0)==0,"all independently scheduled visible work settled");
        work(()->null);
    }
    static void until(BooleanSupplier done,String why)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);
        while(!done.getAsBoolean()){if(System.nanoTime()>end)throw new AssertionError("timeout: "+why+" state="+state());Thread.sleep(10);}
    }
    static String state(){return ContentLanguageRuntime.status().getString("state","");}
    static void selected(String language){Bundle b=new Bundle(),outer=new Bundle();b.putString("catalogLanguage",language);b.putLong("revision",++revision);outer.putBundle("contentLanguages",b);ContentLanguageRuntime.onConfig(outer);}
    static void repeatSelection(String language){Bundle b=new Bundle(),outer=new Bundle();b.putString("catalogLanguage",language);b.putLong("revision",revision);outer.putBundle("contentLanguages",b);ContentLanguageRuntime.onConfig(outer);}
    static void renderedVisible(String id,String[] raw)throws Exception{
        try{ContentLanguageRuntime.class.getDeclaredMethod("observeVisible",String.class,String.class,String.class,String[].class,boolean.class).invoke(null,"songs",id,null,raw,true);}
        catch(NoSuchMethodException oldProduction){ContentLanguageRuntime.observeVisible("songs",id,null,raw);}
    }
    static boolean within(BooleanSupplier done,long millis)throws Exception{
        long end=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(millis);
        while(!done.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);
        return done.getAsBoolean();
    }
    static void activationOrdering(String[] raw,boolean bulk)throws Exception{
        Store previous=store();Job previousJob=(Job)field("job");
        String catalog=bulk?"895201":"895101",first=bulk?"library:980011":"library:980001",second=bulk?"library:980012":"library:980002";
        ActivationPausedStore staged=new ActivationPausedStore(Files.createTempDirectory("am-visible-commit-order-").toFile(),first,second);
        staged.installationSalt();
        work(()->{setField("store",staged);setField("job",null);return null;});
        ContentLanguageRuntime.invalidateAccount();barrier();
        Item firstItem=libraryProof("songs",first,catalog,raw);libraryProof("songs",second,catalog,raw);
        try{
            if(bulk){ContentLanguageHostSource.inventory=Collections.singletonList(firstItem);ContentLanguageRuntime.command("start","library",true,false);}
            else observedLibrary("songs",first,raw,true);
            check(staged.committed.await(3,TimeUnit.SECONDS),(bulk?"bulk":"visible")+" first source reaches durable commit before its publication callback");
            observedLibrary("songs",second,raw,true);
            check(within(()->ContentLanguageHostSource.fetchedSources.contains(second),3000),"second source fetch completes independently while the earlier commit callback is held");
            boolean overtook=staged.followingCommitted.await(1000,TimeUnit.MILLISECONDS);
            staged.release.countDown();
            check(!overtook,(bulk?"bulk":"visible")+" durable commit and publication share one order with visible activation");
            until(()->catalog.equals(ContentLanguageRuntime.resolveLibraryCatalog("songs",first,raw[0],raw[1],raw[2]))
                &&catalog.equals(ContentLanguageRuntime.resolveLibraryCatalog("songs",second,raw[0],raw[1],raw[2])),"later alias merge remains active after both source callbacks finish");
            barrier();
            check(work(()->{Entry entry=staged.load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(catalog);return entry!=null&&entry.allowsSource(first)&&entry.allowsSource(second);}),"durable and active alias unions agree after interleaved source results");
        }finally{
            staged.release.countDown();ContentLanguageHostSource.inventory=Collections.emptyList();barrier();
            work(()->{setField("store",previous);setField("job",previousJob);return null;});staged.close();
            ContentLanguageHostSource.aliasProofs.remove("songs\n"+first);ContentLanguageHostSource.aliasProofs.remove("songs\n"+second);
            ContentLanguageRuntime.invalidateAccount();barrier();
        }
    }
    static void parallelVisibleScheduling(String[] raw)throws Exception{
        int forks=ContentLanguageHostSource.readerForks.get();
        CountDownLatch warmEntered=new CountDownLatch(1),warmRelease=new CountDownLatch(1),displayed=new CountDownLatch(1);
        ContentLanguageHostSource.warmEntered=warmEntered;ContentLanguageHostSource.warmRelease=warmRelease;
        editorialConfig("zh-Hans","cn",true);
        check(warmEntered.await(3,TimeUnit.SECONDS),"background capability warm occupies its existing owner worker");
        ContentLanguageDisplayHooks.onRefresh=()->{
            if("target-893001-us".equals(ContentLanguageRuntime.lookupResource("songs","893001","title",ORIGINAL)))displayed.countDown();
        };
        try{
            try{setField("lastRefresh",android.os.SystemClock.elapsedRealtime());}catch(NoSuchFieldException eventDriven){}renderedVisible("893001",raw);
            check(within(()->"target-893001-us".equals(ContentLanguageRuntime.lookupResource("songs","893001","title",ORIGINAL)),3000),
                "rendered first-page result commits while background warm is still blocked");
            check(warmRelease.getCount()==1,"visible completion did not release or replay background work");
            check(displayed.await(2,TimeUnit.SECONDS),"trailing display refresh is independent of the blocked background worker");
        }finally{warmRelease.countDown();ContentLanguageDisplayHooks.onRefresh=null;selected("zh-Hans");}
        barrier();
        ContentLanguageHostSource.FetchGate slow=new ContentLanguageHostSource.FetchGate(),fast=new ContentLanguageHostSource.FetchGate();
        ContentLanguageHostSource.heldFetches.put("893002",slow);ContentLanguageHostSource.heldFetches.put("893003",fast);
        ContentLanguageHostSource.visiblePeak.set(0);int before=ContentLanguageHostSource.fetches.get();
        try{
            renderedVisible("893002",raw);renderedVisible("893003",raw);
            check(slow.entered.await(3,TimeUnit.SECONDS)&&fast.entered.await(3,TimeUnit.SECONDS),"two independently owned visible reads overlap");
            equal(2,ContentLanguageHostSource.visibleActive.get(),"visible transport work has exactly two active source lanes");
            for(int n=0;n<200;n++)renderedVisible("893002",raw);
            equal(before+2,ContentLanguageHostSource.fetches.get(),"duplicate demand does not create another in-flight read");
            fast.release.countDown();
            check(within(()->"target-893003-us".equals(ContentLanguageRuntime.lookupResource("songs","893003","title",ORIGINAL)),3000),"fast visible result publishes without waiting for the slow item");
            check(within(()->!fast.guard.getAsBoolean(),1000),"completed lane closes only its own source permit");
            check(slow.guard.getAsBoolean(),"another lane completing does not revoke the still-running same-epoch permit");
            equal(ORIGINAL,ContentLanguageRuntime.lookupResource("songs","893002","title",ORIGINAL),"blocked source cannot publish a partial result");
            renderedVisible("893004",raw);
            check(within(()->"target-893004-us".equals(ContentLanguageRuntime.lookupResource("songs","893004","title",ORIGINAL)),3000),"free lane serves another current row while the first lane remains slow");
            check(ContentLanguageHostSource.visiblePeak.get()<=ContentLanguageConcurrency.VISIBLE_RESOURCES,"visible reader concurrency remains within the explicit source-owner budget");
            selected("ja-JP");check(!slow.guard.getAsBoolean(),"selection change revokes every old visible task permit immediately");
        }finally{slow.release.countDown();fast.release.countDown();ContentLanguageHostSource.heldFetches.clear();}
        barrier();
        check(!work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey("893002")),"late old-epoch source cannot persist its blocked result");
        equal(ORIGINAL,ContentLanguageRuntime.lookupResource("songs","893002","title",ORIGINAL),"late old-epoch result never contaminates current display");
        selected("zh-Hans");barrier();int cached=ContentLanguageHostSource.fetches.get();
        renderedVisible("893003",raw);barrier();equal(cached,ContentLanguageHostSource.fetches.get(),"completed visible entry is reused from the persistent cache after selection returns");
        check(ContentLanguageHostSource.readerForks.get()<=forks+ContentLanguageConcurrency.VISIBLE_RESOURCES,"fixed source readers are reused across tasks and language changes");
        ContentLanguageHostSource.FetchGate unprepared=new ContentLanguageHostSource.FetchGate();ContentLanguageHostSource.heldFetches.put("893006",unprepared);
        try{
            renderedVisible("893006",raw);check(unprepared.entered.await(3,TimeUnit.SECONDS),"visible read reaches controlled boundary before preparation withdrawal");
            long sameEpoch=ContentLanguageRuntime.sourceGeneration();ContentLanguageHostSource.signedOut=true;repeatSelection("zh-Hans");
            check(within(()->"AUTH_REQUIRED".equals(state()),2000),"same-selection maintenance can revoke a failed account preparation");
            equal(sameEpoch,ContentLanguageRuntime.sourceGeneration(),"preparation failure is exercised without changing policy epoch");
            check(!unprepared.guard.getAsBoolean(),"same-epoch preparation withdrawal revokes the already-running visible permit");
        }finally{ContentLanguageHostSource.signedOut=false;unprepared.release.countDown();ContentLanguageHostSource.heldFetches.remove("893006");}
        barrier();check(!work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey("893006")),"withdrawn preparation cannot persist a late completed read");
        repeatSelection("zh-Hans");barrier();
        activationOrdering(raw,false);activationOrdering(raw,true);

        ContentLanguageVisibleQueue queue=new ContentLanguageVisibleQueue();long epoch=55;
        Item running=item("catalog:songs:894000","894000","us",false);queue.offer(epoch,running,0,true);ContentLanguageVisibleQueue.Task retained=queue.poll(epoch);
        for(int n=1;n<ContentLanguageVisibleQueue.LIMIT;n++)queue.offer(epoch,item("catalog:songs:"+(894000+n),Integer.toString(894000+n),"us",false),n,true);
        String latestId=Integer.toString(894000+ContentLanguageVisibleQueue.LIMIT+99);
        Item latest=item("catalog:songs:"+latestId,latestId,"us",false);
        equal(ContentLanguageVisibleQueue.Admission.REPLACED,queue.offer(epoch,latest,100,true),"new page demand replaces the oldest pending rendered row when full");
        equal(ContentLanguageVisibleQueue.Admission.COALESCED,queue.offer(epoch,running,101,true),"new page admission never cancels an in-flight owner");
        equal(latestId,queue.poll(epoch).item.catalogId,"newest actual rendered demand outranks the old page backlog");
        boolean oldestPresent=false;for(Item candidate:queue.snapshot(epoch,ContentLanguageVisibleQueue.LIMIT))if(candidate.catalogId.equals("894001"))oldestPresent=true;
        check(!oldestPresent,"oldest pending page item was evicted without a negative result");
        Item revisited=item("catalog:songs:894002","894002","us",false);queue.offer(epoch,revisited,102,true);
        equal("894002",queue.poll(epoch).item.catalogId,"returning visible owner promotes its existing pending request without duplication");
        queue.finish(retained,200,true);equal(ContentLanguageVisibleQueue.Admission.BACKOFF,queue.offer(epoch,running,201,true),"transient source failures retain their thirty-second backoff");
    }
    static void renderedPriority(String[] raw)throws Exception{
        CountDownLatch heldEntered=new CountDownLatch(1),heldRelease=new CountDownLatch(1);
        Future<?> held=visibleCoordinator().submit(()->{heldEntered.countDown();try{heldRelease.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});
        check(heldEntered.await(10,TimeUnit.SECONDS),"hold coordinator while stale generic reads and the current page enqueue");
        ContentLanguageHostSource.fetchOrder.clear();
        for(int n=0;n<16;n++)ContentLanguageRuntime.observeVisible("songs",Integer.toString(889000+n),null,raw);
        renderedVisible("889999",raw);
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        ContentLanguageHostSource.fetchEntered=entered;ContentLanguageHostSource.fetchRelease=release;
        heldRelease.countDown();held.get(10,TimeUnit.SECONDS);
        try{
            check(entered.await(10,TimeUnit.SECONDS),"worker reaches first source verification");
            check(within(()->ContentLanguageHostSource.fetchOrder.contains("889999"),1000),"current rendered row enters an available source lane");
            check(ContentLanguageHostSource.fetchOrder.indexOf("889999")<ContentLanguageConcurrency.VISIBLE_RESOURCES,"current rendered row starts in the first bounded dispatch before the old getter backlog");
        }finally{release.countDown();}
        until(()->ContentLanguageHostSource.fetchOrder.size()==17,"lower-priority resources continue after the current row");barrier();
        equal("target-889999-us",ContentLanguageRuntime.lookupResource("songs","889999","title",ORIGINAL),"priority still commits through durable verified display activation");
        check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey("889999")),"render priority uses the same persistent language cache");
    }
    static void observedLibrary(String type,String alias,String[] raw,boolean rendered)throws Exception{
        try{ContentLanguageRuntime.class.getDeclaredMethod("observeVisibleLibrary",String.class,String.class,String[].class,boolean.class)
            .invoke(null,type,alias,raw,rendered);}
        catch(NoSuchMethodException oldProduction){/* Missing old admission is the behavior under regression. */}
        catch(java.lang.reflect.InvocationTargetException wrapped){Throwable cause=wrapped.getCause();if(cause instanceof Exception)throw (Exception)cause;throw wrapped;}
    }
    static Item libraryProof(String type,String alias,String catalog,String[] raw){
        Item proof=new Item(alias,catalog,"us",false,false,raw[0],raw[1],raw[2],type);
        ContentLanguageHostSource.aliasProofs.put(type+"\n"+alias,proof);return proof;
    }
    static void automaticLibraryRequests(String[] raw)throws Exception{
        String alias="library:910001",catalog="885001";libraryProof("songs",alias,catalog,raw);
        int before=ContentLanguageHostSource.fetches.get(),resolved=ContentLanguageHostSource.aliasResolutions.get();
        CountDownLatch heldEntered=new CountDownLatch(1),heldRelease=new CountDownLatch(1);
        Future<?> held=visibleCoordinator().submit(()->{heldEntered.countDown();try{heldRelease.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});
        check(heldEntered.await(3,TimeUnit.SECONDS),"hold owner to distinguish UI observation from source IO");
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        ContentLanguageHostSource.aliasEntered=entered;ContentLanguageHostSource.aliasRelease=release;
        for(int n=0;n<250;n++)observedLibrary("songs",alias,raw,true);
        equal(resolved,ContentLanguageHostSource.aliasResolutions.get(),"catalog-missing display observation performs no source IO on its calling thread");
        equal(before,ContentLanguageHostSource.fetches.get(),"memory-only alias admission performs no HTTP");
        heldRelease.countDown();held.get(3,TimeUnit.SECONDS);
        try{check(entered.await(3,TimeUnit.SECONDS),"catalog-missing library observation reaches worker without manual rebuild");}
        finally{release.countDown();}
        until(()->catalog.equals(ContentLanguageRuntime.resolveLibraryCatalog("songs",alias,raw[0],raw[1],raw[2])),"proved native alias becomes available to current row");barrier();
        equal(resolved+1,ContentLanguageHostSource.aliasResolutions.get(),"repeated unknown-catalog getters coalesce one source lookup");
        equal(before+1,ContentLanguageHostSource.fetches.get(),"native catalog proof reaches exactly one normal metadata fetch");
        check(ContentLanguageHostSource.aliasThread.startsWith("AMEnhancer-content-visible-"),"alias source IO remains confined to a fixed visible owner lane");
        equal("target-885001-us",ContentLanguageRuntime.lookupLibraryResource("songs",catalog,alias,"title",raw[0]),"new native source uses guarded library display projection");
        check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(catalog).allowsSource(alias)),"automatic source alias is durably authorized in target-language cache");
        int warm=ContentLanguageHostSource.fetches.get(),warmResolve=ContentLanguageHostSource.aliasResolutions.get();
        observedLibrary("songs",alias,raw,true);barrier();
        equal(warm,ContentLanguageHostSource.fetches.get(),"warm missing-catalog page adds no metadata HTTP");
        equal(warmResolve,ContentLanguageHostSource.aliasResolutions.get(),"warm authorized alias adds no native resolution");
        for(String type:new String[]{"albums","artists"}){
            libraryProof(type,alias,catalog,raw);observedLibrary(type,alias,raw,true);
            until(()->catalog.equals(ContentLanguageRuntime.resolveLibraryCatalog(type,alias,raw[0],raw[1],raw[2])),"typed alias independently resolves "+type);barrier();
            check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey(type+":"+catalog)),"same PID/catalog cannot cross resource type "+type);
        }
        int invalidBefore=ContentLanguageHostSource.aliasResolutions.get();
        for(String value:new String[]{"library:0","library:+1","library:01","library:9223372036854775808","unknown:1","cloud:","cloud:a/b"})observedLibrary("songs",value,raw,true);
        observedLibrary("playlists",alias,raw,true);observedLibrary("songs",alias,new String[]{"",raw[1],raw[2]},true);barrier();
        equal(invalidBefore,ContentLanguageHostSource.aliasResolutions.get(),"malformed aliases and unsupported source types never enter native code");
        libraryProof("songs","library:910002","885002",raw);
        int guardedBefore=ContentLanguageHostSource.fetches.get();observedLibrary("songs","library:910002",new String[]{"Edited",raw[1],raw[2]},true);barrier();
        equal(guardedBefore,ContentLanguageHostSource.fetches.get(),"alias resolution cannot authorize changed original groups");
        observedLibrary("songs","cloud:i.unknown",raw,true);barrier();
        equal(guardedBefore,ContentLanguageHostSource.fetches.get(),"unproved cloud alias cannot start catalog replacement");
        libraryProof("songs","library:910003","885003",raw);
        android.net.ConnectivityManager.online=false;int offline=ContentLanguageHostSource.aliasResolutions.get();
        observedLibrary("songs","library:910003",raw,true);barrier();
        equal(offline,ContentLanguageHostSource.aliasResolutions.get(),"offline unknown alias waits without source queries");
        ContentLanguageRenderHooks.onReobserve=()->{try{observedLibrary("songs","library:910003",raw,true);}catch(Exception failure){throw new AssertionError(failure);}};
        android.net.ConnectivityManager.online=true;android.os.SystemClock.advance(1000);
        Bundle repeated=new Bundle(),same=new Bundle();same.putString("catalogLanguage","zh-Hans");same.putLong("revision",revision);repeated.putBundle("contentLanguages",same);
        try {
            ContentLanguageRuntime.onConfig(repeated);
            until(()->"885003".equals(ContentLanguageRuntime.resolveLibraryCatalog("songs","library:910003",raw[0],raw[1],raw[2])),"network recovery refreshes the already visible row without manual re-entry or a new generation");barrier();
            // Cache publication precedes the coalesced event-driven trailing UI refresh.
            // Drain that real window before attribution to the next unchanged poll.
            ((ScheduledExecutorService)worker()).schedule(()->{},800,TimeUnit.MILLISECONDS).get(15,TimeUnit.SECONDS);
            check(!((java.util.concurrent.atomic.AtomicBoolean)field("refreshPending")).get(),"network result's trailing display refresh completed before the idle-poll assertion");
            int settled=ContentLanguageDisplayHooks.refreshes.get();ContentLanguageRuntime.onConfig(repeated);
            ((ScheduledExecutorService)worker()).schedule(()->{},800,TimeUnit.MILLISECONDS).get(15,TimeUnit.SECONDS);
            check(!((java.util.concurrent.atomic.AtomicBoolean)field("refreshPending")).get(),"unchanged online poll cannot leave a deferred invalidation");
            equal(settled,ContentLanguageDisplayHooks.refreshes.get(),"unchanged online polls do not keep invalidating the page");
        } finally {ContentLanguageRenderHooks.onReobserve=null;}
        libraryProof("songs","library:910004","885004",raw);entered=new CountDownLatch(1);release=new CountDownLatch(1);
        ContentLanguageHostSource.aliasEntered=entered;ContentLanguageHostSource.aliasRelease=release;
        observedLibrary("songs","library:910004",raw,true);check(entered.await(3,TimeUnit.SECONDS),"late alias reaches controlled source boundary");
        selected("ja-JP");release.countDown();barrier();
        check(!work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey("885004")),"late old-language alias resolution never commits metadata");
        selected("zh-Hans");barrier();android.net.ConnectivityManager.online=false;
        ContentLanguageRuntime.invalidateAccount();
        until(()->catalog.equals(ContentLanguageRuntime.resolveLibraryCatalog("songs",alias,raw[0],raw[1],raw[2])),"automatic alias recovers after memory loss while offline");barrier();
        equal("target-885001-us",ContentLanguageRuntime.lookupLibraryResource("songs",catalog,alias,"title",raw[0]),"cold offline library lookup reads persistent target fields");
        android.net.ConnectivityManager.online=true;ContentLanguageHostSource.aliasProofs.clear();
    }
    static void automaticLibraryBatch(String[] raw)throws Exception{
        int before=ContentLanguageHostSource.fetches.get(),resolved=ContentLanguageHostSource.aliasResolutions.get();
        int batches=ContentLanguageHostSource.observedBatchCalls.get();ContentLanguageHostSource.lastObservedBatch=null;
        ContentLanguageHostSource.completedAliasProofs.clear();
        for(int n=1;n<=8;n++)libraryProof("songs","library:"+(920000+n),"88600"+n,raw);
        CountDownLatch heldEntered=new CountDownLatch(1),heldRelease=new CountDownLatch(1);
        Future<?> held=visibleCoordinator().submit(()->{heldEntered.countDown();try{heldRelease.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});
        check(heldEntered.await(3,TimeUnit.SECONDS),"hold owner while the missing-catalog page forms one bounded snapshot");
        ContentLanguageHostSource.onObservedPrefetch=snapshot->{
            try{
                if(snapshot!=null){
                    check(snapshot.size()>=2&&snapshot.size()<=8,"prefetch remains a bounded snapshot of independently owned demand");
                    check(snapshot.get(0).sourceId.startsWith("library:92000")&&!snapshot.get(0).catalogId.isEmpty(),"verified head retains its exact library ownership");
                    for(Item candidate:snapshot)if(!candidate.catalogId.isEmpty())
                        check(ContentLanguageHostSource.completedAliasProofs.get(candidate.resourceType+"\n"+candidate.sourceId)==candidate,
                            "prefetch shares only the exact proof independently completed by that row");
                }
            }catch(Exception failure){throw new AssertionError(failure);}
        };
        for(int n=1;n<=8;n++)observedLibrary("songs","library:"+(920000+n),raw,true);
        heldRelease.countDown();held.get(3,TimeUnit.SECONDS);
        until(()->"886008".equals(ContentLanguageRuntime.resolveLibraryCatalog("songs","library:920008",raw[0],raw[1],raw[2])),"all pending aliases still complete through their own tasks");barrier();
        equal(batches+8,ContentLanguageHostSource.observedBatchCalls.get(),"runtime uses the source-verifying prefetch entry for every library task");
        equal(before+8,ContentLanguageHostSource.fetches.get(),"batch material never replaces per-row fetch outcomes");
        equal(resolved+8,ContentLanguageHostSource.aliasResolutions.get(),"each queued row retains its independent source verification");
        for(int n=1;n<=8;n++){
            final String id="88600"+n,alias="library:"+(920000+n);
            check(work(()->{Entry entry=store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(id);return entry!=null&&entry.allowsSource(alias);}),"each alias commits under its own durable guard");
        }
        check(!ContentLanguageHostSource.lastBatchGuard.getAsBoolean(),"batch read authority expires when the owner task finishes");
        ContentLanguageHostSource.aliasProofs.clear();ContentLanguageHostSource.completedAliasProofs.clear();
    }
    static void visibleRequests(java.io.File root)throws Exception{
        work(()->{store().close();setField("store",new Store(root,DEFAULT_LIMIT));return null;});
        ContentLanguageHostSource.fetchOutcome=Outcome.VERIFIED;ContentLanguageLyricsHooks.active=false;
        selected("zh-Hans");barrier();
        String oldJob=work(()->store().current().ticket.jobId);
        String[] raw={ORIGINAL,"original-artist","original-album"};
        parallelVisibleScheduling(raw);
        renderedPriority(raw);
        automaticLibraryRequests(raw);
        automaticLibraryBatch(raw);
        int before=ContentLanguageHostSource.fetches.get();
        ContentLanguageHostSource.fetchEntered=new CountDownLatch(1);ContentLanguageHostSource.fetchRelease=new CountDownLatch(1);
        CountDownLatch entered=ContentLanguageHostSource.fetchEntered,release=ContentLanguageHostSource.fetchRelease;
        ContentLanguageRuntime.observeVisible("songs","880001",null,raw);
        check(entered.await(10,TimeUnit.SECONDS),"visible request starts without a manual rebuild");
        check(ContentLanguageRuntime.sourceGenerationCurrent(ContentLanguageRuntime.sourceGeneration()),"source permit exists only during scoped visible work");
        for(int i=0;i<300;i++)ContentLanguageRuntime.observeVisible("songs","880001",null,raw);
        equal(before+1,ContentLanguageHostSource.fetches.get(),"repeated title/artist/album getters coalesce one request");
        release.countDown();until(()->"target-880001-us".equals(ContentLanguageRuntime.lookupResource("songs","880001","title",ORIGINAL)),"visible result projects");barrier();
        equal(oldJob,work(()->store().current().ticket.jobId),"on-demand commit does not replace saved bulk job pointer");
        check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey("880001")),"visible names durably stored for cold/offline use");
        check(!ContentLanguageRuntime.sourceGenerationCurrent(ContentLanguageRuntime.sourceGeneration()),"idle source is not left globally permitted");
        int cached=ContentLanguageHostSource.fetches.get();ContentLanguageRuntime.observeVisible("songs","880001",null,raw);barrier();
        equal(cached,ContentLanguageHostSource.fetches.get(),"valid active cache avoids duplicate visible HTTP");
        ContentLanguageHostSource.fetchEntered=new CountDownLatch(1);ContentLanguageHostSource.fetchRelease=new CountDownLatch(1);
        entered=ContentLanguageHostSource.fetchEntered;release=ContentLanguageHostSource.fetchRelease;
        ContentLanguageRuntime.observeVisible("songs","880002",null,raw);check(entered.await(10,TimeUnit.SECONDS),"old-language visible request blocked at source");
        selected("ja-JP");release.countDown();barrier();
        check(!work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey("880002")),"late old-language result never commits");
        equal(ORIGINAL,ContentLanguageRuntime.lookupResource("songs","880002","title",ORIGINAL),"late result cannot contaminate current language");
        ContentLanguageRuntime.observeVisible("songs","880003",null,raw);
        ContentLanguageRuntime.observeVisible("albums","880003",null,raw);
        until(()->"target-880003-us".equals(ContentLanguageRuntime.lookupResource("songs","880003","title",ORIGINAL))
            && "target-880003-us".equals(ContentLanguageRuntime.lookupResource("albums","880003","title",ORIGINAL)),"same numeric ID keeps song and album resources separate");barrier();
        check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"ja-JP").containsKey("albums:880003")),"typed online album persisted independently");
        int noProof=ContentLanguageHostSource.fetches.get();ContentLanguageRuntime.observeVisible("songs","880004","library:999999",raw);barrier();
        equal(noProof,ContentLanguageHostSource.fetches.get(),"unverified library origin never triggers label overwrite");
        equal(ORIGINAL,ContentLanguageRuntime.lookupResource("songs","880004","title",ORIGINAL),"unverified original remains visible");
        android.net.ConnectivityManager.online=false;
        ContentLanguageRuntime.observeVisible("songs","880005",null,raw);barrier();equal(noProof,ContentLanguageHostSource.fetches.get(),"offline visible request never calls source");
        android.net.ConnectivityManager.online=true;android.os.SystemClock.advance(31_000);
        ContentLanguageRuntime.observeVisible("songs","880005",null,raw);
        until(()->"target-880005-us".equals(ContentLanguageRuntime.lookupResource("songs","880005","title",ORIGINAL)),"observed resource retries after connectivity returns");barrier();
        ContentLanguageRuntime.invalidateAccount();until(()->"target-880005-us".equals(ContentLanguageRuntime.lookupResource("songs","880005","title",ORIGINAL)),"published visible cache survives memory invalidation and disk reload");barrier();
        selected("zh-Hans");barrier();seed("zh-Hans","880006","legacy-visible");
        ContentLanguageRuntime.invalidateAccount();until(()->"legacy-visible".equals(ContentLanguageRuntime.lookupResource("songs","880006","title",ORIGINAL)),"legacy names remain readable");barrier();
        int legacyFetches=ContentLanguageHostSource.fetches.get();
        android.net.ConnectivityManager.online=false;
        ContentLanguageRuntime.observeVisible("songs","880006",null,raw);barrier();
        equal(legacyFetches,ContentLanguageHostSource.fetches.get(),"offline legacy entry performs no supplemental HTTP");
        equal("legacy-visible",ContentLanguageRuntime.lookupResource("songs","880006","title",ORIGINAL),"offline legacy name remains active");
        android.net.ConnectivityManager.online=true;android.os.SystemClock.advance(31_000);
        ContentLanguageRuntime.observeVisible("songs","880006",null,raw);
        until(()->ContentLanguageHostSource.fetches.get()==legacyFetches+1,"legacy active cache requests supplemental fields online");barrier();
        check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get("880006").extra.version==Extra.VERSION),"legacy visible entry upgrades durably");
        android.os.SystemClock.advance(601_000);ContentLanguageRuntime.observeVisible("songs","880006",null,raw);barrier();
        equal(legacyFetches+1,ContentLanguageHostSource.fetches.get(),"complete supplemental entry is not fetched again after queue backoff expires");
        ContentLanguageHostSource.largestBatch.set(0);
        CountDownLatch heldEntered=new CountDownLatch(1),heldRelease=new CountDownLatch(1);
        Future<?> held=visibleCoordinator().submit(()->{heldEntered.countDown();try{heldRelease.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});
        check(heldEntered.await(10,TimeUnit.SECONDS),"hold worker while one visible page enters the queue");
        for(int n=1;n<=8;n++)ContentLanguageRuntime.observeVisible("songs","88100"+n,null,raw);
        heldRelease.countDown();held.get(10,TimeUnit.SECONDS);
        until(()->"target-881008-us".equals(ContentLanguageRuntime.lookupResource("songs","881008","title",ORIGINAL)),"all eight visible rows complete individually");barrier();
        equal(8,ContentLanguageHostSource.largestBatch.get(),"runtime passes current row and at most seven pending rows to prefetch");
        check(!ContentLanguageHostSource.lastBatchGuard.getAsBoolean(),"prefetch permit expires after its visible owner completes");
        for(int n=1;n<=8;n++){final String id="88100"+n;check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey(id)),"every batch member still commits through its individual durable guard");}
        int blockedAfterBatch=ContentLanguageHostSource.fetches.get();
        ContentLanguageHostSource.onPrefetch=()->android.net.ConnectivityManager.online=false;
        ContentLanguageRuntime.observeVisible("songs","881009",null,raw);barrier();
        equal(blockedAfterBatch,ContentLanguageHostSource.fetches.get(),"network withdrawn during prefetch prevents the subsequent resource fetch");
        equal(ORIGINAL,ContentLanguageRuntime.lookupResource("songs","881009","title",ORIGINAL),"incomplete prefetch never becomes an active display result");
        android.net.ConnectivityManager.online=true;
        ContentLanguageLyricsHooks.active=true;
        ContentLanguageHostSource.inventory=Collections.singletonList(item("visible-fairness","882001","us",false));
        CountDownLatch bulkEntered=new CountDownLatch(1),bulkRelease=new CountDownLatch(1),lyricsEntered=new CountDownLatch(1);
        ContentLanguageHostSource.fetchEntered=bulkEntered;ContentLanguageHostSource.fetchRelease=bulkRelease;
        java.util.concurrent.atomic.AtomicBoolean visibleBeforeLyrics=new java.util.concurrent.atomic.AtomicBoolean();
        ContentLanguageLyricsHooks.onRebuild=()->{
            visibleBeforeLyrics.set("target-882002-us".equals(ContentLanguageRuntime.lookupResource("songs","882002","title",ORIGINAL)));
            lyricsEntered.countDown();
        };
        ContentLanguageRuntime.command("start","library",true,true);
        check(bulkEntered.await(10,TimeUnit.SECONDS),"bulk metadata reaches its controlled boundary");
        ContentLanguageRuntime.observeVisible("songs","882002",null,raw);
        try{check(within(()->"target-882002-us".equals(ContentLanguageRuntime.lookupResource("songs","882002","title",ORIGINAL)),3000),"current visible metadata progresses while the bulk source read remains blocked");}
        finally{bulkRelease.countDown();}
        check(lyricsEntered.await(10,TimeUnit.SECONDS),"bulk reaches lyric stage after metadata");
        check(visibleBeforeLyrics.get(),"a queued current page row is serviced before bulk lyric work begins");
        barrier();ContentLanguageLyricsHooks.active=false;ContentLanguageHostSource.inventory=Collections.emptyList();
        work(()->{
            Item v1=new Item("catalog:songs:880007","880007","us",false,false,ORIGINAL,"original-artist","original-album");
            Job seed=store().begin(ContentLanguageHostSource.currentNamespace(),"zh-Hans",revision,"library",false);
            Extra oldFields=new Extra(1,false,"",Collections.emptySet(),"PRESERVED_OFFICIAL_CREDIT","PRESERVED_OFFICIAL_CREDIT","NOT_APPLICABLE");
            store().activate(seed,v1,new Result(Outcome.VERIFIED,v1.catalogId,"us","zh-Hans","zh-Hans","legacy-v1-visible","original-artist","original-album","fixture-v1-fields","songs","us",oldFields),t->true);return null;
        });
        ContentLanguageRuntime.invalidateAccount();until(()->"legacy-v1-visible".equals(ContentLanguageRuntime.lookupResource("songs","880007","title",ORIGINAL)),"v1 names survive cold cache publication");barrier();
        int v1Fetches=ContentLanguageHostSource.fetches.get();long sameRevision=revision;
        android.net.ConnectivityManager.online=false;ContentLanguageRuntime.observeVisible("songs","880007",null,raw);barrier();
        equal(v1Fetches,ContentLanguageHostSource.fetches.get(),"offline v1 entry never requests upgrade");
        check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get("880007").extra.version==1),"offline v1 retains its honest material version");
        equal("legacy-v1-visible",ContentLanguageRuntime.lookupResource("songs","880007","title",ORIGINAL),"offline v1 name remains readable");
        android.net.ConnectivityManager.online=true;android.os.SystemClock.advance(31_000);ContentLanguageRuntime.observeVisible("songs","880007",null,raw);
        until(()->ContentLanguageHostSource.fetches.get()==v1Fetches+1,"complete old v1 requests current canonical/editorial materials online");barrier();
        check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get("880007").extra.version==Extra.VERSION&&Extra.VERSION>=2),"v1 upgrades to current durable supplemental schema");
        equal(sameRevision,revision,"material migration does not change user policy revision");
    }
    static void visibleMaintenanceRetry()throws Exception {
        android.net.ConnectivityManager.online=true;selected("zh-Hans");barrier();
        java.util.concurrent.atomic.AtomicBoolean refreshPending=(java.util.concurrent.atomic.AtomicBoolean)field("refreshPending");
        until(()->!refreshPending.get(),"prior policy refresh settles before online retry checks");barrier();
        String[] raw={ORIGINAL,"original-artist","original-album"};
        String visible="886801",hidden="886802",negative="886803";
        String retained=ContentLanguageRuntime.lookupResource("songs","880007","title",ORIGINAL);
        check(!ORIGINAL.equals(retained),"previously committed names are active before optional retry maintenance");
        long epoch=ContentLanguageRuntime.sourceGeneration();int before=ContentLanguageHostSource.fetches.get();
        ContentLanguageHostSource.fetchOutcome=Outcome.FAILED;android.os.SystemClock.freeze();
        try {
            renderedVisible(visible,raw);ContentLanguageRuntime.observeVisible("songs",hidden,null,raw);
            ContentLanguageRuntime.observeVisible("songs",negative,"library:990001",raw);
            until(()->ContentLanguageHostSource.fetches.get()==before+2,"online transient failures reach source once each");barrier();
            ContentLanguageVisibleQueue queue=(ContentLanguageVisibleQueue)field("visibleQueue");
            equal(3,queue.recentSize(),"two online transient failures and one negative proof are remembered");
            equal(-1L,field("visibleNetworkWaitEpoch"),"online failure has no reconnect wakeup to rely on");
            equal(0,queue.retryReady(epoch-1,Long.MAX_VALUE),"obsolete maintenance generation cannot release current failures");
            equal(0,queue.retryReady(epoch+1,Long.MAX_VALUE),"unowned future generation cannot consume current retry state");
            equal(3,queue.recentSize(),"epoch mismatches retain all current retry and negative records");
            int refreshes=ContentLanguageDisplayHooks.refreshes.get();
            android.os.SystemClock.advance(100);repeatSelection("zh-Hans");barrier();
            equal(before+2,ContentLanguageHostSource.fetches.get(),"maintenance before backoff expires performs no refetch");
            equal(refreshes,ContentLanguageDisplayHooks.refreshes.get(),"maintenance before expiry does not refresh the page");
            equal(3,queue.recentSize(),"unexpired transient backoff and negative proof remain intact");
            ContentLanguageHostSource.fetchOutcome=Outcome.VERIFIED;
            android.net.ConnectivityManager.failRead=true;android.os.SystemClock.advance(1_000);
            repeatSelection("zh-Hans");barrier();
            equal(retained,ContentLanguageRuntime.lookupResource("songs","880007","title",ORIGINAL),
                "optional retry connectivity failure cannot clear already published names");
            equal(3,queue.recentSize(),"failed optional connectivity check leaves due retry records untouched");
            equal(refreshes,ContentLanguageDisplayHooks.refreshes.get(),"failed retry connectivity check does not refresh the page");
            android.net.ConnectivityManager.failRead=false;android.net.ConnectivityManager.online=false;
            repeatSelection("zh-Hans");barrier();
            equal(3,queue.recentSize(),"offline maintenance does not release even elapsed retry records");
            equal(refreshes,ContentLanguageDisplayHooks.refreshes.get(),"offline maintenance does not replay page observations");
            ContentLanguageRenderHooks.onReobserve=()->{
                try{renderedVisible(visible,raw);}catch(Exception failure){throw new AssertionError(failure);}
            };
            android.net.ConnectivityManager.online=true;repeatSelection("zh-Hans");
            until(()->("target-"+visible+"-us").equals(ContentLanguageRuntime.lookupResource("songs",visible,"title",ORIGINAL)),
                "existing same-policy maintenance lets the still-visible row recover without manual re-entry");barrier();
            equal(epoch,ContentLanguageRuntime.sourceGeneration(),"online retry preserves the current policy generation");
            equal(before+3,ContentLanguageHostSource.fetches.get(),"only a fresh visible observation retries; hidden failures are not replayed");
            equal(ORIGINAL,ContentLanguageRuntime.lookupResource("songs",hidden,"title",ORIGINAL),"hidden old row does not gain an unsolicited cache entry");
            equal(ORIGINAL,ContentLanguageRuntime.lookupResource("songs",negative,"title",ORIGINAL),"negative source proof cannot acquire display authority from retry maintenance");
            equal(3,queue.recentSize(),"released hidden retry keeps attempt history alongside successful and negative records");
            equal(0,queue.retryReady(epoch,android.os.SystemClock.elapsedRealtime()+ContentLanguageVisibleQueue.NEGATIVE_MS+1),
                "retry maintenance never consumes negative records, including expired ones");
            equal(3,queue.recentSize(),"negative admission and released retry history remain bounded without replay");
            until(()->!refreshPending.get(),"successful retry's trailing refresh settles");barrier();
            int settled=ContentLanguageDisplayHooks.refreshes.get();repeatSelection("zh-Hans");barrier();
            equal(settled,ContentLanguageDisplayHooks.refreshes.get(),"later unchanged maintenance does not keep invalidating recovered rows");
        } finally {
            ContentLanguageRenderHooks.onReobserve=null;ContentLanguageHostSource.fetchOutcome=Outcome.VERIFIED;
            android.net.ConnectivityManager.failRead=false;android.net.ConnectivityManager.online=true;android.os.SystemClock.unfreeze();
        }
    }
    static void fireVisibleRetry()throws Exception {
        final ScheduledFuture<?> timer;
        try{timer=(ScheduledFuture<?>)field("visibleRetryTimer");}
        catch(NoSuchFieldException missing){throw new AssertionError("ordinary transient failure must own a current-page retry timer",missing);}
        check(timer!=null,"an outstanding transient deadline has exactly one owned timer");
        long serial=(Long)field("visibleRetrySerial"),epoch=(Long)field("visibleRetryTimerEpoch");
        timer.cancel(false);
        Method wake=ContentLanguageRuntime.class.getDeclaredMethod("wakeVisibleRetry",long.class,long.class);wake.setAccessible(true);
        // Advance the synthetic monotonic clock, then execute the real timer
        // callback. No config poll, navigation or reconnect drives this test.
        visibleCoordinator().submit(()->{try{wake.invoke(null,serial,epoch);}catch(Exception failure){throw new AssertionError(failure);}}).get(5,TimeUnit.SECONDS);
        barrier();
    }
    static void queueRetryOwnership(){
        ContentLanguageVisibleQueue queue=new ContentLanguageVisibleQueue(true);long epoch=81,now=1000;
        Item item=new Item("catalog:songs:886990","886990","us",false,false,ORIGINAL,"original-artist","original-album");
        queue.offer(epoch,item,now,true);ContentLanguageVisibleQueue.Task old=queue.poll(epoch);queue.finish(old,now,true);
        equal(now+1_000L,queue.nextRetryAt(epoch),"first visible failure owns a one-second backoff");
        equal(0,queue.retryReady(epoch,now+999L),"retry cannot be released early");
        equal(1,queue.retryReady(epoch,now+1_000L),"elapsed attempt signals current owners once");
        equal(-1L,queue.nextRetryAt(epoch),"released hidden work owns no repeated wakeup");
        equal(0,queue.retryReady(epoch,Long.MAX_VALUE),"elapsed history cannot repeatedly wake hidden owners");
        queue.offer(epoch,item,now+1_000L,true);
        queue.settleSupplement(old,now+1_001L,false);
        equal(1,queue.size(),"old asynchronous success cannot complete a newer pending attempt");
        ContentLanguageVisibleQueue.Task newer=queue.poll(epoch);
        queue.settleSupplement(old,now+1_002L,true);
        equal(ContentLanguageVisibleQueue.Admission.COALESCED,queue.offer(epoch,item,now+1_003L,true),"old failure cannot remove a newer running owner");
        queue.finish(newer,now+1_010L,true);
        long due=now+1_010L+2_000L;
        equal(due,queue.nextRetryAt(epoch),"fresh observation retains failure history and schedules two seconds");
        queue.settleSupplement(old,now+1_500L,false);queue.settleSupplement(old,now+1_500L,true);
        equal(due,queue.nextRetryAt(epoch),"old supplement completion cannot change a newer finished sequence");
        equal(1,queue.retryReady(epoch,due),"second attempt eventually becomes eligible");
        queue.settleSupplement(newer,due+120_000L,true);
        equal(due+122_000L,queue.nextRetryAt(epoch),"a long supplement failure measures its two-second backoff from actual completion");
        queue.settleSupplement(newer,due+120_001L,false);
        equal(-1L,queue.nextRetryAt(epoch),"complete supplemental fields withdraw their transient timer");
        equal(ContentLanguageVisibleQueue.Admission.BACKOFF,queue.offer(epoch,item,due+120_002L,true),"complete success retains admission protection against variant publication cycles");
        equal(3_000L,ContentLanguageVisibleQueue.visibleRetryDelay(3),"third visible failure waits exactly three seconds");
        equal(5_000L,ContentLanguageVisibleQueue.visibleRetryDelay(4),"fourth visible failure reaches five seconds");
        equal(5_000L,ContentLanguageVisibleQueue.visibleRetryDelay(Integer.MAX_VALUE),"visible attempts have no stop limit or delay overflow");
        ContentLanguageVisibleQueue legacy=new ContentLanguageVisibleQueue();legacy.offer(epoch,item,now,true);
        legacy.finish(legacy.poll(epoch),now,true);
        equal(now+30_000L,legacy.nextRetryAt(epoch),"default and lyrics queue cadence remains thirty seconds");
        equal(30_000L,ContentLanguageVisibleQueue.RETRY_MS,"background scan and offline constants remain thirty seconds");
        equal(30_000L,ContentLanguageVisibleQueue.hostRetryDelay(ContentLanguageVisibleQueue.HOST_RETRY_LIMIT+1),"host readiness limit retains its thirty-second fallback");
        equal(300_000L,ContentLanguageVisibleQueue.retryDelay(Integer.MAX_VALUE),"default queue retains its previous bounded cadence");
        queue.advance(epoch+1);equal(-1L,queue.nextRetryAt(epoch),"obsolete policy cannot own a retry timer");
    }
    static void visiblePersistentRetry()throws Exception {
        queueRetryOwnership();capacityBackoffIdentity();android.net.ConnectivityManager.online=true;ContentLanguageHostSource.fetchOutcome=Outcome.VERIFIED;
        ContentLanguageLyricsHooks.active=false;selected("zh-Hans");barrier();android.os.SystemClock.freeze();
        String id="886951",hidden="886952",negative="886953",supplement="886954",earlier="886955",later="886956",offline="886957";
        String[] raw={ORIGINAL,"original-artist","original-album"};
        java.util.concurrent.atomic.AtomicReference<String> shown=new java.util.concurrent.atomic.AtomicReference<>(id);
        java.util.concurrent.atomic.AtomicReference<String> painted=new java.util.concurrent.atomic.AtomicReference<>(ORIGINAL);
        ContentLanguageRenderHooks.onReobserve=()->{
            String current=shown.get();if(current!=null)try{renderedVisible(current,raw);}catch(Exception failure){throw new AssertionError(failure);}
        };
        ContentLanguageDisplayHooks.onRefresh=()->{
            String current=shown.get();if(current!=null)painted.set(ContentLanguageRuntime.lookupResource("songs",current,"title",ORIGINAL));
        };
        ContentLanguageHostSource.perItemOutcomes.put(id,Outcome.FAILED);ContentLanguageHostSource.perItemOutcomes.put(hidden,Outcome.FAILED);
        try{
            long epoch=ContentLanguageRuntime.sourceGeneration();int before=ContentLanguageHostSource.fetches.get(),rebuilds=ContentLanguageRenderHooks.refreshes.get();
            renderedVisible(id,raw);ContentLanguageRuntime.observeVisible("songs",hidden,null,raw);
            ContentLanguageRuntime.observeVisible("songs",negative,"library:990951",raw,true);barrier();
            equal(before+2,ContentLanguageHostSource.fetches.get(),"two transient rows fail once while source-negative demand stays protected");
            ContentLanguageVisibleQueue queue=(ContentLanguageVisibleQueue)field("visibleQueue");
            long[] delays={1_000L,2_000L,3_000L,5_000L,5_000L,5_000L};
            for(int retry=0;retry<delays.length;retry++){
                equal(android.os.SystemClock.elapsedRealtime()+delays[retry],queue.nextRetryAt(epoch),"actual visible failure owns its 1/2/3/5-second deadline, retry="+retry);
                if(retry==1){
                    android.os.SystemClock.advance(1_000L);renderedVisible(id,raw);barrier();
                    equal(before+3,ContentLanguageHostSource.fetches.get(),"ordinary row reads cannot bypass the second attempt's two-second backoff");
                    android.os.SystemClock.advance(1_000L);
                }else android.os.SystemClock.advance(delays[retry]);
                if(retry==delays.length-1)ContentLanguageHostSource.perItemOutcomes.remove(id);
                fireVisibleRetry();
                equal(before+3+retry,ContentLanguageHostSource.fetches.get(),"each actual due callback retries only the current owner once, retry="+retry);
            }
            until(()->("target-"+id+"-us").equals(painted.get()),"success after repeated five-second retries applies to the same current page");
            equal(before+8,ContentLanguageHostSource.fetches.get(),"continuous failure and repeated cap then success require no configuration change or navigation");
            equal(epoch,ContentLanguageRuntime.sourceGeneration(),"retries and current-page application keep the original policy epoch");
            equal(ORIGINAL,ContentLanguageRuntime.lookupResource("songs",hidden,"title",ORIGINAL),"hidden failed task is never replayed");
            equal(ORIGINAL,ContentLanguageRuntime.lookupResource("songs",negative,"title",ORIGINAL),"terminal source rejection never enters automatic retry");
            equal(rebuilds,ContentLanguageRenderHooks.refreshes.get(),"retry signals never request a controller rebuild");
            equal(-1L,queue.nextRetryAt(epoch),"success and hidden released histories leave no transient deadline");
            equal(null,field("visibleRetryTimer"),"no self-sustaining timer remains after visible success");
            int settled=ContentLanguageHostSource.fetches.get();
            for(int n=0;n<12;n++)ContentLanguageRenderHooks.reobserveAttached();barrier();
            equal(settled,ContentLanguageHostSource.fetches.get(),"complete warm re-observation does not form a fetch loop");

            ContentLanguageHostSource.perItemOutcomes.put(earlier,Outcome.FAILED);ContentLanguageHostSource.perItemOutcomes.put(later,Outcome.FAILED);
            shown.set(earlier);renderedVisible(earlier,raw);barrier();
            android.os.SystemClock.advance(500L);shown.set(later);renderedVisible(later,raw);barrier();
            android.os.SystemClock.advance(500L);fireVisibleRetry();
            equal(settled+2,ContentLanguageHostSource.fetches.get(),"hidden earlier deadline does not replay its owner or bypass the later owner's backoff");
            equal(android.os.SystemClock.elapsedRealtime()+500L,field("visibleRetryTimerAt"),"online wake retains another owner's exact next deadline without a thirty-second floor");
            ContentLanguageHostSource.perItemOutcomes.remove(later);android.os.SystemClock.advance(500L);fireVisibleRetry();
            equal(settled+3,ContentLanguageHostSource.fetches.get(),"later current owner succeeds on its independent one-second deadline");
            equal(ORIGINAL,ContentLanguageRuntime.lookupResource("songs",earlier,"title",ORIGINAL),"earlier now-hidden failed owner is never replayed");

            shown.set(offline);android.net.ConnectivityManager.online=false;int observations=ContentLanguageRenderHooks.reobserves.get();
            renderedVisible(offline,raw);barrier();android.os.SystemClock.advance(1_000L);fireVisibleRetry();
            equal(android.os.SystemClock.elapsedRealtime()+30_000L,field("visibleRetryTimerAt"),"offline timer retains the thirty-second network-check floor");
            equal(observations,ContentLanguageRenderHooks.reobserves.get(),"offline timer does not reobserve or replay a page");
            android.net.ConnectivityManager.online=true;android.net.ConnectivityManager.failRead=true;
            android.os.SystemClock.advance(30_000L);fireVisibleRetry();
            equal(android.os.SystemClock.elapsedRealtime()+30_000L,field("visibleRetryTimerAt"),"network-state errors retain the thirty-second floor");
            equal(observations,ContentLanguageRenderHooks.reobserves.get(),"failed network checks do not reobserve a page");
            android.net.ConnectivityManager.failRead=false;android.os.SystemClock.advance(30_000L);fireVisibleRetry();
            equal(settled+4,ContentLanguageHostSource.fetches.get(),"the current owner resumes after a usable network check");
            settled=ContentLanguageHostSource.fetches.get();

            shown.set(supplement);painted.set(ORIGINAL);
            ContentLanguageHostSource.FetchGate held=new ContentLanguageHostSource.FetchGate();
            ContentLanguageHostSource.heldSupplements.put(supplement,held);ContentLanguageHostSource.failingSupplements.add(supplement);
            renderedVisible(supplement,raw);check(held.entered.await(3,TimeUnit.SECONDS),"supplement begins on its independent lane");barrier();
            String title=ContentLanguageRuntime.lookupResource("songs",supplement,"title",ORIGINAL);
            check(!ORIGINAL.equals(title),"primary title is already committed while supplemental fields are pending");
            android.os.SystemClock.advance(120_000L);fireVisibleRetry();
            equal(settled+1,ContentLanguageHostSource.fetches.get(),"a pending live supplement suppresses duplicate primary acquisition");
            held.release.countDown();
            until(()->{try{return supplementTasks().isEmpty();}catch(Exception failure){throw new AssertionError(failure);}},"long-running failed supplement settles");barrier();
            equal(title,ContentLanguageRuntime.lookupResource("songs",supplement,"title",ORIGINAL),"late supplemental failure retains the successful primary title");
            equal(android.os.SystemClock.elapsedRealtime()+1_000L,queue.nextRetryAt(epoch),"long supplemental failure owns a fresh one-second delay from its actual completion");
            ContentLanguageHostSource.heldSupplements.remove(supplement);ContentLanguageHostSource.failingSupplements.remove(supplement);
            ContentLanguageRenderHooks.reobserveAttached();barrier();
            equal(settled+1,ContentLanguageHostSource.fetches.get(),"immediate field-failure refresh respects the newly assigned deadline");
            android.os.SystemClock.advance(1_000L);fireVisibleRetry();
            equal(settled+2,ContentLanguageHostSource.fetches.get(),"visible owner retries supplemental failure at its real due time");
            check(work(()->!store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(supplement).extra.retryable),"recovered full fields persist with truthful completeness");
            equal(-1L,queue.nextRetryAt(epoch),"completed supplemental data does not leave a retry loop");
        }finally{
            ContentLanguageRenderHooks.onReobserve=null;ContentLanguageDisplayHooks.onRefresh=null;
            ContentLanguageHostSource.perItemOutcomes.remove(id);ContentLanguageHostSource.perItemOutcomes.remove(hidden);
            ContentLanguageHostSource.perItemOutcomes.remove(earlier);ContentLanguageHostSource.perItemOutcomes.remove(later);
            ContentLanguageHostSource.FetchGate held=ContentLanguageHostSource.heldSupplements.remove(supplement);if(held!=null)held.release.countDown();
            ContentLanguageHostSource.failingSupplements.remove(supplement);android.net.ConnectivityManager.failRead=false;
            android.net.ConnectivityManager.online=true;android.os.SystemClock.unfreeze();
        }
    }
    static void editorialConfig(String language,String region,boolean advanceRevision){
        Bundle prefs=new Bundle(),outer=new Bundle();prefs.putString("catalogLanguage",language);
        prefs.putString("editorialStorefront",region);prefs.putLong("revision",advanceRevision?++revision:revision);
        outer.putBundle("contentLanguages",prefs);ContentLanguageRuntime.onConfig(outer);
    }
    static void editorialCapabilityWarm()throws Exception {
        ContentLanguageLyricsHooks.active=false;ContentLanguageHostSource.warmFailure=false;
        android.net.ConnectivityManager.online=true;editorialConfig("","",true);barrier();
        ContentLanguageHostSource.warmCalls.set(0);ContentLanguageHostSource.warmPublished.set(0);
        int accountReads=ContentLanguageHostSource.accountReads.get();
        editorialConfig("","",false);barrier();
        equal(0,ContentLanguageHostSource.warmCalls.get(),"original content with account region needs no capability warm");
        equal(accountReads,ContentLanguageHostSource.accountReads.get(),"unchanged original selection still avoids account I/O");
        editorialConfig("zh-Hans","",true);barrier();
        equal(0,ContentLanguageHostSource.warmCalls.get(),"display language alone does not warm editorial request capabilities");
        editorialConfig("","cn",true);barrier();
        equal(1,ContentLanguageHostSource.warmCalls.get(),"region-only selection warms official capabilities without a catalog rebuild");
        equal("cn",ContentLanguageHostSource.publishedRegion,"selected region reaches the capability adapter");
        check(ContentLanguageHostSource.warmThread.startsWith("AMEnhancer-content-language"),"network capability work stays on the owner worker");
        check(!ContentLanguageRuntime.sourceGenerationCurrent(ContentLanguageRuntime.sourceGeneration()),"editorial permit is withdrawn after warm completion");
        check(!ContentLanguageHostSource.warmGuard.getAsBoolean(),"captured warm callback is no longer authorized when idle");
        editorialConfig("","cn",false);barrier();
        android.os.SystemClock.advance(240000);editorialConfig("","cn",false);barrier();
        equal(1,ContentLanguageHostSource.warmCalls.get(),"equal polls and four minutes do not repeat warm work");
        android.os.SystemClock.advance(61000);editorialConfig("","cn",false);barrier();
        equal(2,ContentLanguageHostSource.warmCalls.get(),"five-minute elapsed window permits another observed maintenance warm");
        editorialConfig("","jp",false);barrier();
        equal(3,ContentLanguageHostSource.warmCalls.get(),"region change revokes the throttle even if a caller repeats the revision");
        ContentLanguageRequestHooks.invalidateCapabilities();editorialConfig("","jp",false);barrier();
        equal(4,ContentLanguageHostSource.warmCalls.get(),"explicit capability epoch invalidation cannot leave an empty table throttled");

        android.net.ConnectivityManager.online=false;editorialConfig("","tw",true);barrier();
        equal(4,ContentLanguageHostSource.warmCalls.get(),"offline maintenance never invokes the network adapter");
        android.net.ConnectivityManager.online=true;editorialConfig("","tw",false);barrier();
        equal(5,ContentLanguageHostSource.warmCalls.get(),"returning network can warm an attempt that was never started");
        editorialConfig("zh-Hans","cn",true);barrier();seed("zh-Hans","887001","preserved-during-warm-failure");
        ContentLanguageRuntime.invalidateAccount();
        until(()->"preserved-during-warm-failure".equals(ContentLanguageRuntime.lookupResource("songs","887001","title",ORIGINAL)),"seeded names load before optional warm failure");barrier();
        Object names=field("active");String beforeState=state();int before=ContentLanguageHostSource.warmCalls.get();
        ContentLanguageHostSource.warmFailure=true;android.os.SystemClock.advance(301000);
        editorialConfig("zh-Hans","cn",false);barrier();
        equal(before+1,ContentLanguageHostSource.warmCalls.get(),"optional warm actually reaches injected failure");
        check(names==field("active"),"optional capability failure must not clear or replace the existing name snapshot");
        equal("preserved-during-warm-failure",ContentLanguageRuntime.lookupResource("songs","887001","title",ORIGINAL),"network capability failure preserves valid persisted names");
        equal(beforeState,state(),"optional capability failure does not overwrite rebuild/runtime state");
        editorialConfig("zh-Hans","cn",false);barrier();
        equal(before+1,ContentLanguageHostSource.warmCalls.get(),"failed attempts are bounded by the same warm throttle");
        ContentLanguageHostSource.warmFailure=false;

        int published=ContentLanguageHostSource.warmPublished.get();
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        ContentLanguageHostSource.warmEntered=entered;ContentLanguageHostSource.warmRelease=release;
        editorialConfig("zh-Hans","jp",true);check(entered.await(10,TimeUnit.SECONDS),"optional source reaches asynchronous capability boundary");
        java.util.function.BooleanSupplier late=ContentLanguageHostSource.warmGuard;
        editorialConfig("zh-Hans","cn",true);check(!late.getAsBoolean(),"old region work loses permission synchronously");
        release.countDown();barrier();
        equal(published+1,ContentLanguageHostSource.warmPublished.get(),"late old-region result is rejected and only current region is published");
        equal("cn",ContentLanguageHostSource.publishedRegion,"coalesced maintenance retains the latest region");
        published=ContentLanguageHostSource.warmPublished.get();entered=new CountDownLatch(1);release=new CountDownLatch(1);
        ContentLanguageHostSource.warmEntered=entered;ContentLanguageHostSource.warmRelease=release;
        editorialConfig("zh-Hans","tw",true);check(entered.await(10,TimeUnit.SECONDS),"network-loss test reaches held warm");
        android.net.ConnectivityManager.online=false;release.countDown();barrier();
        equal(published,ContentLanguageHostSource.warmPublished.get(),"network withdrawal rejects a late capability result");
        check(!ContentLanguageRuntime.sourceGenerationCurrent(ContentLanguageRuntime.sourceGeneration()),"network failure leaves no background permit");
        android.net.ConnectivityManager.online=true;
        long frozenRequestEpoch=ContentLanguageRequestHooks.capabilityEpoch();
        ContentLanguageRuntime.invalidateLibrary();
        check(ContentLanguageRequestHooks.capabilityEpoch()!=frozenRequestEpoch,"native library incarnation reset revokes already frozen editorial request capabilities");
        editorialConfig("","",true);barrier();
    }
    static void originalPollsStayQuiet(String phase)throws Exception{
        // Drain any bounded transition/trailing refresh before measuring idle polls.
        barrier();((ScheduledExecutorService)worker()).schedule(()->{},900,TimeUnit.MILLISECONDS).get(10,TimeUnit.SECONDS);barrier();
        int refreshes=ContentLanguageDisplayHooks.refreshes.get(),accountReads=ContentLanguageHostSource.accountReads.get();
        long policy=ContentLanguageRuntime.sourceGeneration(),display=ContentLanguageRuntime.projectionGeneration();
        for(int i=0;i<4;i++){
            // Each simulated two-second poll is outside the real refresh debounce.
            android.os.SystemClock.advance(2000);repeatSelection("");barrier();
            equal(refreshes,ContentLanguageDisplayHooks.refreshes.get(),phase+": unchanged poll does not rebind observed models");
        }
        equal(policy,ContentLanguageRuntime.sourceGeneration(),phase+": unchanged polls retain policy generation");
        equal(display,ContentLanguageRuntime.projectionGeneration(),phase+": unchanged polls retain display generation");
        equal(accountReads,ContentLanguageHostSource.accountReads.get(),phase+": original display needs no account read");
        check(!((java.util.concurrent.atomic.AtomicBoolean)field("refreshPending")).get(),phase+": unchanged polls leave no trailing rebind");
    }
    static Store store()throws Exception{return (Store)field("store");}
    static Item item(String source,String id,String sf,boolean downloaded){
        String alias="library:"+Math.abs((source+":"+id).hashCode());displaySources.put(id,alias);
        return new Item(alias,id,sf,downloaded,false,ORIGINAL,"original-artist","original-album");
    }
    static void seed(String language,String id,String title)throws Exception{work(()->{
        Store s=store();String account=ContentLanguageHostSource.currentNamespace();Job j=s.begin(account,language,999,"downloads",false);
        Item i=item("seed:"+id,id,"us",true);s.activate(j,i,new Result(Outcome.VERIFIED,id,"us",language,language,title,"artist","album","fixture-seed"),t->true);return null;});}
    static String lookup(String id){return ContentLanguageRuntime.lookupLibrary(id,displaySources.get(id),"title",ORIGINAL);}
    static void blockedFetch(String id)throws Exception{
        ContentLanguageHostSource.inventory=Collections.singletonList(item("race:"+id,id,"us",true));
        CountDownLatch entered=new CountDownLatch(1);ContentLanguageHostSource.fetchEntered=entered;ContentLanguageHostSource.fetchRelease=new CountDownLatch(1);
        ContentLanguageRuntime.command("start","library",true,true);check(entered.await(10,TimeUnit.SECONDS),"fetch reaches controlled async boundary");
    }
    static void bulkNetworkTransition()throws Exception {
        android.net.ConnectivityManager.online=true;android.net.ConnectivityManager.wifi=true;
        ContentLanguageHostSource.lastFetchGuard=null;blockedFetch("905551");
        try {
            check(ContentLanguageHostSource.lastFetchGuard!=null,"bulk rebuild passes a live guard into related-material acquisition");
            check(ContentLanguageHostSource.lastFetchGuard.getAsBoolean(),"bulk material guard starts with current job and allowed Wi-Fi");
            android.net.ConnectivityManager.wifi=false;
            check(!ContentLanguageHostSource.lastFetchGuard.getAsBoolean(),"bulk material guard rejects Wi-Fi loss before additional related requests");
        }finally {ContentLanguageHostSource.fetchRelease.countDown();}
        until(()->"WAITING_NETWORK".equals(state()),"network change retains a resumable bulk checkpoint");barrier();
        equal(0,work(()->store().current().processed),"network-interrupted bulk row remains pending");
        check(work(()->!store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey("905551")),"interrupted bulk material result cannot activate on disk");
        equal(ORIGINAL,lookup("905551"),"interrupted bulk material result cannot project on screen");
        android.net.ConnectivityManager.wifi=true;
        ContentLanguageRuntime.command("resume","library",true,true);
        until(()->"FINISHED".equals(state()),"bulk material job resumes on restored Wi-Fi");barrier();
        equal(1,work(()->store().current().processed),"resumed bulk row is completed once");
        equal("target-905551-us",lookup("905551"),"resumed verified material activates its original resource");
    }
    static Item typedItem(String type,String catalog,String source,String title,String artist) {
        return new Item(source,catalog,"us",false,false,title,artist,"",type);
    }
    static Entry persistTyped(Item item,String language)throws Exception {
        return work(()->{
            Job seed=store().begin(ContentLanguageHostSource.currentNamespace(),language,revision,"library",false);
            return store().activate(seed,item,new Result(Outcome.VERIFIED,item.catalogId,"us",language,language,
                "localized-"+item.resourceType+"-"+item.catalogId,"","","fixture-authorized-source",item.resourceType),t->true);
        });
    }
    static String alias(Item item) {
        return ContentLanguageRuntime.resolveLibraryCatalog(item.resourceType,item.sourceId,item.originalTitle,item.originalArtist,item.originalAlbum);
    }
    static void activateAliasEntry(Entry entry,Ticket ticket) {
        try {
            Method m=ContentLanguageRuntime.class.getDeclaredMethod("activateVisibleEntry",Entry.class,Guard.class,Ticket.class);
            m.setAccessible(true);
            if(!Boolean.TRUE.equals(m.invoke(null,entry,(Guard)t->t.account.equals(ContentLanguageHostSource.currentNamespace()),ticket)))
                throw new AssertionError("fixture publication unexpectedly rejected");
        } catch(ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
    static void revokeAlias(Item item)throws Exception {
        work(()->{
            Ticket ticket=new Ticket(ContentLanguageHostSource.currentNamespace(),"zh-Hans",revision,"fixture-revoke");
            Entry known=store().load(ticket.account,ticket.language).get(item.identityKey());
            store().revokeSource(ticket,item.sourceId,known,t->true,revoked->activateAliasEntry(revoked,ticket));return null;
        });
    }
    static ContentLanguageHostSource.RepresentativeProof representative(int id){
        long member=id+1000;String rawTitle="Song-"+id,rawArtist="Album artist-"+id;
        Item collection=new Item("library:"+(id+2000),Integer.toString(id),"us",false,false,"Album-"+id,rawArtist,"","albums");
        Item song=new Item("library:"+member,Integer.toString(id),"us",false,false,rawTitle,"Song guest-"+id,collection.originalTitle,"songs");
        Item observed=new Item(collection.sourceId,collection.catalogId,"",false,false,rawTitle,rawArtist,"","albums");
        ContentLanguageHostSource.RepresentativeProof proof=new ContentLanguageHostSource.RepresentativeProof(observed,collection,song,member,1);
        ContentLanguageHostSource.representativeProofs.put(observed.sourceId,proof);return proof;
    }
    static void representativeSeed(Item item,String title,String artist,Extra extra)throws Exception{
        work(()->{
            Ticket ticket=new Ticket(ContentLanguageHostSource.currentNamespace(),"zh-Hans",revision,"representative-fixture-"+UUID.randomUUID());
            Entry entry=store().activate(new Job(ticket,"visible",false),item,new Result(Outcome.VERIFIED,item.catalogId,"us","zh-Hans","zh-Hans",
                title,artist,"", "representative-fixture",item.resourceType,"us",extra),t->true);
            activateAliasEntry(entry,ticket);return null;
        });
    }
    static String[] represented(Item observed,long member){
        try{return (String[])ContentLanguageRuntime.class.getDeclaredMethod("lookupDisplayFields",String.class,String.class,String.class,String.class,String.class,String.class,long.class)
            .invoke(null,observed.resourceType,observed.catalogId,observed.sourceId,observed.originalTitle,observed.originalArtist,observed.originalAlbum,member);}
        catch(NoSuchMethodException oldProduction){return ContentLanguageRuntime.lookupDisplayFields(observed.resourceType,observed.catalogId,observed.sourceId,observed.originalTitle,observed.originalArtist,observed.originalAlbum);}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    static void observeRepresentative(Item item,long member)throws Exception{
        String[] raw={item.originalTitle,item.originalArtist,item.originalAlbum};
        try{ContentLanguageRuntime.class.getDeclaredMethod("observeVisible",String.class,String.class,String.class,String[].class,boolean.class,long.class)
            .invoke(null,item.resourceType,item.catalogId,item.sourceId,raw,true,member);}
        catch(NoSuchMethodException oldProduction){ContentLanguageRuntime.observeVisible(item.resourceType,item.catalogId,item.sourceId,raw,true);}
    }
    static void representativeDisplays()throws Exception{
        java.io.File root=Files.createTempDirectory("am-representative-runtime-").toFile();
        work(()->{store().close();setField("store",new Store(root,DEFAULT_LIMIT));setField("source",null);setField("job",null);return null;});
        ContentLanguageHostSource.inventory=Collections.emptyList();ContentLanguageHostSource.fetchOutcome=Outcome.VERIFIED;
        ContentLanguageHostSource.signedOut=false;ContentLanguageLyricsHooks.active=false;android.net.ConnectivityManager.online=true;
        selected("zh-Hans");barrier();
        Extra incomplete=new Extra(Extra.VERSION,true,"",Collections.emptySet(),"FAILED","NOT_APPLICABLE","NOT_APPLICABLE");
        ContentLanguageHostSource.RepresentativeProof proof=representative(897000);Item observed=proof.observed;
        representativeSeed(proof.collection,"专辑标题 - Single","专辑艺人",Extra.NONE);
        Item songCatalog=new Item("catalog:songs:"+proof.song.catalogId,proof.song.catalogId,"us",false,false,
            proof.song.originalTitle,proof.song.originalArtist,proof.song.originalAlbum,"songs");
        representativeSeed(songCatalog,"代表歌曲","歌曲嘉宾",incomplete);
        List<String> raw=Arrays.asList(observed.originalTitle,observed.originalArtist,observed.originalAlbum);
        int fetched=ContentLanguageHostSource.fetches.get(),batches=ContentLanguageHostSource.observedBatchCalls.get();
        ContentLanguageHostSource.restorableRepresentativeSources.add(observed.sourceId);
        int ordinary=ContentLanguageHostSource.ordinaryRepresentativeChecks.get(),restored=ContentLanguageHostSource.representativeRestores.get(),full=ContentLanguageHostSource.representativeReads.get();
        observeRepresentative(observed,proof.representativeId);
        until(()->"代表歌曲".equals(represented(observed,proof.representativeId)[0]),"exact native representative proof composes two already cached name groups");barrier();
        equal(ordinary,ContentLanguageHostSource.ordinaryRepresentativeChecks.get(),"durable representative restore runs before ordinary source verification");
        equal(restored+1,ContentLanguageHostSource.representativeRestores.get(),"current observed hint reaches the restore-only source entry point");
        equal(full,ContentLanguageHostSource.representativeReads.get(),"successful restore does not enter full representative resolution");
        ContentLanguageHostSource.restorableRepresentativeSources.remove(observed.sourceId);
        equal(Arrays.asList("代表歌曲","专辑艺人",""),Arrays.asList(represented(observed,proof.representativeId)),"representative card uses song title and album artist, leaving its absent album field unchanged");
        equal(fetched,ContentLanguageHostSource.fetches.get(),"valid names do not wait for old or retryable supplemental fields and require zero HTTP fetches");
        equal(batches,ContentLanguageHostSource.observedBatchCalls.get(),"warm representative publication does not launch a prefetch batch");
        check(work(()->{Entry song=store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(proof.song.identityKey());return song.allowsSource(proof.song.sourceId);}),"newly proved native song alias joins its existing independent typed cache without HTTP");
        equal(raw,Arrays.asList(represented(observed,0)),"ordinary album lookup cannot borrow representative display evidence");
        equal(raw,Arrays.asList(represented(observed,proof.representativeId+1)),"same labels with a different representative PID cannot borrow old evidence");
        equal("专辑标题 - Single",represented(proof.collection,proof.representativeId)[0],"canonical full album group remains authoritative even with a count-one hint");
        equal("歌曲嘉宾",ContentLanguageRuntime.lookupDisplayFields("songs",proof.song.catalogId,proof.song.sourceId,
            proof.song.originalTitle,proof.song.originalArtist,proof.song.originalAlbum)[1],"song cache retains its own independent artist rather than the album credit");
        check(work(()->{Entry album=store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(proof.collection.identityKey());return album.originalTitle.equals(proof.collection.originalTitle)&&album.title.equals("专辑标题 - Single");}),"representative mapping never rewrites the canonical album baseline or disk title");
        String resolved=(String)ContentLanguageRuntime.class.getDeclaredMethod("resolveLibraryCatalog",String.class,String.class,String.class,String.class,String.class,long.class)
            .invoke(null,"albums",observed.sourceId,observed.originalTitle,observed.originalArtist,"",proof.representativeId);
        equal(proof.collection.catalogId,resolved,"missing catalog resolution can consume only the same proved representative group and PID");
        equal("",ContentLanguageRuntime.resolveLibraryCatalog("albums",observed.sourceId,observed.originalTitle,observed.originalArtist,""),"canonical missing-catalog lookup keeps its complete baseline requirement");
        int reads=ContentLanguageHostSource.representativeReads.get();observeRepresentative(observed,proof.representativeId);barrier();
        equal(reads,ContentLanguageHostSource.representativeReads.get(),"warm current representative mapping avoids repeated native proof work");
        ContentLanguageHostSource.representativeGeneration.incrementAndGet();
        equal(raw,Arrays.asList(represented(observed,proof.representativeId)),"same-policy native evidence withdrawal immediately retires the temporary display");
        observeRepresentative(observed,proof.representativeId);until(()->"代表歌曲".equals(represented(observed,proof.representativeId)[0]),"retired positive mapping can reprove immediately without the negative-result delay");barrier();
        equal(fetched,ContentLanguageHostSource.fetches.get(),"native proof renewal still reuses both typed metadata records without HTTP");
        revokeAlias(proof.song);
        equal(raw,Arrays.asList(represented(observed,proof.representativeId)),"revoking either required source withdraws the entire representative group");
        representativeSeed(proof.song,"代表歌曲","歌曲嘉宾",incomplete);
        equal(raw,Arrays.asList(represented(observed,proof.representativeId)),"reinstating an entry alone cannot resurrect a retired representative proof");
        observeRepresentative(observed,proof.representativeId);until(()->"代表歌曲".equals(represented(observed,proof.representativeId)[0]),"source reauthorization requires a new current representative proof");barrier();

        ContentLanguageHostSource.RepresentativeProof partial=representative(897010);
        ContentLanguageHostSource.throwingItems.add(partial.collection.identityKey());int partialBefore=ContentLanguageHostSource.fetches.get();
        observeRepresentative(partial.observed,partial.representativeId);barrier();
        equal(partialBefore+2,ContentLanguageHostSource.fetches.get(),"one resource throwing does not prevent the independently proved second resource from completing");
        check(work(()->{Map<String,Entry> disk=store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans");return disk.containsKey(partial.song.identityKey())&&!disk.containsKey(partial.collection.identityKey());}),"successful song persists independently while a failed album cannot publish a composite");
        equal(partial.observed.originalTitle,represented(partial.observed,partial.representativeId)[0],"one available resource cannot authorize half a representative display group");
        ContentLanguageHostSource.throwingItems.clear();android.os.SystemClock.advance(31000);observeRepresentative(partial.observed,partial.representativeId);
        until(()->("target-"+partial.song.catalogId+"-us").equals(represented(partial.observed,partial.representativeId)[0]),"retry fills the one missing resource then publishes the representative display");barrier();
        equal(partialBefore+3,ContentLanguageHostSource.fetches.get(),"retry fetches only the missing album and reuses the completed song");

        ContentLanguageHostSource.RepresentativeProof stale=representative(897020);
        representativeSeed(stale.collection,"可用专辑","可用艺人",Extra.NONE);
        ContentLanguageHostSource.FetchGate held=new ContentLanguageHostSource.FetchGate();ContentLanguageHostSource.heldFetches.put(stale.song.catalogId,held);
        try{
            observeRepresentative(stale.observed,stale.representativeId);check(held.entered.await(3,TimeUnit.SECONDS),"representative missing-song read reaches its independent guarded fetch");
            selected("ja-JP");check(!held.guard.getAsBoolean(),"language change revokes the representative part read immediately");
        }finally{held.release.countDown();ContentLanguageHostSource.heldFetches.clear();}
        barrier();check(!work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey(stale.song.identityKey())),"late representative result cannot persist in its obsolete language scope");
        equal(observed.originalTitle,represented(observed,proof.representativeId)[0],"language switch removes previously published representative mappings");
        selected("zh-Hans");barrier();
        equal(raw,Arrays.asList(represented(observed,proof.representativeId)),"returning to a cached language does not deserialize a temporary representative mapping");
        long epoch=ContentLanguageRuntime.sourceGeneration();observeRepresentative(observed,proof.representativeId);barrier();
        ContentLanguageHostSource.signedOut=true;repeatSelection("zh-Hans");until(()->"AUTH_REQUIRED".equals(state()),"same-policy preparation failure withdraws representative context");barrier();
        equal(epoch,ContentLanguageRuntime.sourceGeneration(),"representative preparation retirement is exercised without a policy-epoch change");
        ContentLanguageHostSource.signedOut=false;repeatSelection("zh-Hans");barrier();
        int recovery=ContentLanguageHostSource.fetches.get();observeRepresentative(observed,proof.representativeId);
        until(()->"代表歌曲".equals(represented(observed,proof.representativeId)[0]),"same-policy prepared recovery releases the retired positive task instead of waiting ten minutes");barrier();
        equal(recovery,ContentLanguageHostSource.fetches.get(),"prepared recovery is a source reproof over the already cached names");
        ContentLanguageHostSource.representativeProofs.clear();ContentLanguageHostSource.perItemOutcomes.clear();ContentLanguageHostSource.throwingItems.clear();
    }
    static void hostReadiness()throws Exception{
        java.io.File root=Files.createTempDirectory("am-host-readiness-runtime-").toFile();
        work(()->{store().close();setField("store",new Store(root,DEFAULT_LIMIT));setField("source",null);setField("job",null);return null;});
        ContentLanguageHostSource.signedOut=false;ContentLanguageHostSource.fetchOutcome=Outcome.VERIFIED;
        ContentLanguageHostSource.inventory=Collections.emptyList();ContentLanguageLyricsHooks.active=false;
        android.net.ConnectivityManager.online=true;selected("zh-Hans");barrier();
        java.util.concurrent.atomic.AtomicReference<ContentLanguageHostSource.RepresentativeProof> shown=new java.util.concurrent.atomic.AtomicReference<>();
        ContentLanguageRenderHooks.onReobserve=()->{
            ContentLanguageHostSource.RepresentativeProof current=shown.get();if(current==null)return;
            try{observeRepresentative(current.observed,current.representativeId);}catch(Exception failure){throw new AssertionError(failure);}
        };
        try{
            ContentLanguageHostSource.RepresentativeProof proof=representative(898000);
            representativeSeed(proof.collection,"冷启专辑","冷启艺人",Extra.NONE);
            representativeSeed(proof.song,"冷启歌曲","歌曲艺人",Extra.NONE);
            ContentLanguageHostSource.sourceNotReady.put(proof.observed.identityKey(),new java.util.concurrent.atomic.AtomicInteger(1));
            int reads=ContentLanguageHostSource.readinessChecks.get(),fetched=ContentLanguageHostSource.fetches.get(),refreshes=ContentLanguageRenderHooks.reobserves.get();
            CountDownLatch backgroundEntered=new CountDownLatch(1),backgroundRelease=new CountDownLatch(1);
            Future<?> background=worker().submit(()->{backgroundEntered.countDown();try{if(!backgroundRelease.await(5,TimeUnit.SECONDS))throw new AssertionError("readiness background gate timed out");}catch(InterruptedException failure){throw new AssertionError(failure);}});
            check(backgroundEntered.await(2,TimeUnit.SECONDS),"background owner is occupied before the cold visible source attempt");
            try{
                // Arrange the new rendered owner before the exact retry
                // deadline even when status/native diagnostics take >100ms.
                android.os.SystemClock.freeze();
                Item observed=proof.observed;
                ContentLanguageRuntime.observeVisible("albums",observed.catalogId,observed.sourceId,
                    new String[]{observed.originalTitle,observed.originalArtist,""},false,proof.representativeId);
                until(()->ContentLanguageHostSource.readinessChecks.get()==reads+1&&ContentLanguageRuntime.status().getInt("visibleRunning",0)==0,"speculative cold getter finishes its exact host-not-ready attempt");
                equal("WAITING_HOST",ContentLanguageRuntime.status().getString("visibleState",""),"native readiness is classified separately from ordinary failure");
                shown.set(proof);observeRepresentative(observed,proof.representativeId);
                equal(reads+1,ContentLanguageHostSource.readinessChecks.get(),"later rendered binding respects the short in-progress cooldown");
                android.os.SystemClock.unfreeze();
                check(within(()->"冷启歌曲".equals(represented(observed,proof.representativeId)[0]),2500),"current-owner deadline wake recovers warm names without waiting for thirty seconds or the blocked background worker");
                equal(reads+2,ContentLanguageHostSource.readinessChecks.get(),"exactly one fresh visible observation retries the now-ready host");
                equal(refreshes+1,ContentLanguageRenderHooks.reobserves.get(),"speculative failure still wakes a row that becomes rendered during backoff");
                equal(fetched,ContentLanguageHostSource.fetches.get(),"readiness recovery reuses both validated name caches with zero HTTP fetches");
                equal("冷启艺人",represented(observed,proof.representativeId)[1],"ready representative card retains its independently validated album artist");
            }finally{android.os.SystemClock.unfreeze();backgroundRelease.countDown();background.get(3,TimeUnit.SECONDS);}
            barrier();shown.set(null);

            // The other legal ordering: a genuine new observation arrives
            // after backoff before the delayed timer runs. It must retry
            // directly; the obsolete timer must not send a duplicate rebind.
            ContentLanguageHostSource.RepresentativeProof late=representative(898005);
            representativeSeed(late.collection,"到期专辑","到期艺人",Extra.NONE);representativeSeed(late.song,"到期歌曲","歌曲艺人",Extra.NONE);
            ContentLanguageHostSource.sourceNotReady.put(late.observed.identityKey(),new java.util.concurrent.atomic.AtomicInteger(1));
            int lateReads=ContentLanguageHostSource.readinessChecks.get(),lateRefreshes=ContentLanguageRenderHooks.reobserves.get();
            android.os.SystemClock.freeze();
            observeRepresentative(late.observed,late.representativeId);
            until(()->ContentLanguageHostSource.readinessChecks.get()==lateReads+1&&ContentLanguageRuntime.status().getInt("visibleRunning",0)==0,"late-observation scenario has a completed readiness token");
            CountDownLatch dispatcherEntered=new CountDownLatch(1),dispatcherRelease=new CountDownLatch(1);
            Future<?> dispatcher=visibleCoordinator().submit(()->{dispatcherEntered.countDown();try{if(!dispatcherRelease.await(3,TimeUnit.SECONDS))throw new AssertionError("readiness dispatcher gate timed out");}catch(InterruptedException failure){throw new AssertionError(failure);}});
            try{
                check(dispatcherEntered.await(2,TimeUnit.SECONDS),"timer dispatcher is held before the late current observation");
                android.os.SystemClock.advance(ContentLanguageVisibleQueue.hostRetryDelay(1)+1);
                shown.set(late);observeRepresentative(late.observed,late.representativeId);
                equal(lateReads+1,ContentLanguageHostSource.readinessChecks.get(),"late observation queues work without a synchronous source read");
                equal(1,ContentLanguageRuntime.status().getInt("visibleQueued",0),"elapsed backoff admits the genuine observation while its old timer is held");
            }finally{dispatcherRelease.countDown();dispatcher.get(2,TimeUnit.SECONDS);android.os.SystemClock.unfreeze();}
            check(within(()->"到期歌曲".equals(represented(late.observed,late.representativeId)[0]),2500),"fresh observation after deadline recovers without a readiness notification");
            until(()->{try{synchronized(field("readinessGate")){return ((Map<?,?>)field("readinessWakes")).isEmpty();}}catch(Exception failure){throw new AssertionError(failure);}},"old readiness timer retires after the fresh observation");
            equal(lateReads+2,ContentLanguageHostSource.readinessChecks.get(),"late observation performs exactly one independent retry");
            equal(lateRefreshes,ContentLanguageRenderHooks.reobserves.get(),"already observed current row does not receive a redundant readiness notification");
            barrier();shown.set(null);

            ContentLanguageHostSource.RepresentativeProof hidden=representative(898010);
            representativeSeed(hidden.collection,"离页专辑","离页艺人",Extra.NONE);representativeSeed(hidden.song,"离页歌曲","歌曲艺人",Extra.NONE);
            ContentLanguageHostSource.sourceNotReady.put(hidden.observed.identityKey(),new java.util.concurrent.atomic.AtomicInteger(1));
            int hiddenReads=ContentLanguageHostSource.readinessChecks.get(),hiddenRefreshes=ContentLanguageRenderHooks.reobserves.get();
            android.os.SystemClock.freeze();shown.set(hidden);observeRepresentative(hidden.observed,hidden.representativeId);
            until(()->ContentLanguageHostSource.readinessChecks.get()==hiddenReads+1&&ContentLanguageRuntime.status().getInt("visibleRunning",0)==0,"second page reaches its readiness wait");
            shown.set(null);android.os.SystemClock.unfreeze();
            check(within(()->ContentLanguageRenderHooks.reobserves.get()>hiddenRefreshes,1500),"elapsed readiness posts one current-owner notification even if its original page left");
            visibleCoordinator().submit(()->{}).get(2,TimeUnit.SECONDS);
            equal(hiddenRefreshes+1,ContentLanguageRenderHooks.reobserves.get(),"hidden page deadline sends exactly one current-owner notification");
            equal(hiddenReads+1,ContentLanguageHostSource.readinessChecks.get(),"hidden page is never re-observed or replayed by the timer");
            equal(0,ContentLanguageRuntime.status().getInt("visibleQueued",-1),"readiness notification does not enqueue captured hidden items");
            equal(hidden.observed.originalTitle,represented(hidden.observed,hidden.representativeId)[0],"hidden item cannot gain a new representative proof without current observation");
            shown.set(hidden);observeRepresentative(hidden.observed,hidden.representativeId);
            until(()->"离页歌曲".equals(represented(hidden.observed,hidden.representativeId)[0]),"a later genuine page return can observe again");barrier();shown.set(null);

            String[] raw={ORIGINAL,"original-artist","original-album"};String failedId="898030";
            Item failed=new Item("catalog:songs:"+failedId,failedId,"",false,false,raw[0],raw[1],raw[2],"songs");
            ContentLanguageHostSource.throwingItems.add(failed.identityKey());int failures=ContentLanguageHostSource.fetches.get();
            long hostWaits=ContentLanguageRuntime.status().getLong("visibleHostWaits",0);android.os.SystemClock.freeze();
            renderedVisible(failedId,raw);until(()->ContentLanguageHostSource.fetches.get()==failures+1&&ContentLanguageRuntime.status().getInt("visibleRunning",0)==0,"ordinary network-style failure completes");barrier();
            equal("FAILED",ContentLanguageRuntime.status().getString("visibleState",""),"IOException retains its ordinary failure classification");
            equal(hostWaits,ContentLanguageRuntime.status().getLong("visibleHostWaits",0),"IOException does not increment the exact host-readiness counter");
            synchronized(field("readinessGate")){
                check(((Map<?,?>)field("readinessWakes")).isEmpty(),"IOException creates no host-readiness wake record");
                equal(null,field("readinessTimer"),"IOException never receives a host-readiness timer");
            }
            ContentLanguageVisibleQueue ordinary=(ContentLanguageVisibleQueue)field("visibleQueue");
            equal(android.os.SystemClock.elapsedRealtime()+1_000L,ordinary.nextRetryAt(ContentLanguageRuntime.sourceGeneration()),"ordinary IOException owns its separate one-second visible deadline");
            android.os.SystemClock.advance(999L);renderedVisible(failedId,raw);barrier();
            equal(failures+1,ContentLanguageHostSource.fetches.get(),"ordinary failed resource remains in cooldown immediately before its exact deadline");
            ContentLanguageHostSource.throwingItems.clear();android.os.SystemClock.advance(1L);renderedVisible(failedId,raw);
            until(()->("target-"+failedId+"-us").equals(ContentLanguageRuntime.lookupResource("songs",failedId,"title",ORIGINAL)),"ordinary failure resumes at one second without a host-readiness notification");barrier();android.os.SystemClock.unfreeze();

            ContentLanguageHostSource.RepresentativeProof obsolete=representative(898020);
            ContentLanguageHostSource.sourceNotReady.put(obsolete.observed.identityKey(),new java.util.concurrent.atomic.AtomicInteger(1));
            android.os.SystemClock.freeze();
            int oldReads=ContentLanguageHostSource.readinessChecks.get();observeRepresentative(obsolete.observed,obsolete.representativeId);
            until(()->ContentLanguageHostSource.readinessChecks.get()==oldReads+1&&ContentLanguageRuntime.status().getInt("visibleRunning",0)==0,"obsolete-language readiness record completes");
            int oldRefreshes=ContentLanguageRenderHooks.reobserves.get();selected("ja-JP");barrier();android.os.SystemClock.unfreeze();
            visibleCoordinator().schedule(()->{},900,TimeUnit.MILLISECONDS).get(2,TimeUnit.SECONDS);
            equal(oldRefreshes,ContentLanguageRenderHooks.reobserves.get(),"policy change cancels the old readiness notification");
            equal(oldReads+1,ContentLanguageHostSource.readinessChecks.get(),"old-language task cannot be replayed after its deadline");

            selected("zh-Hans");barrier();ContentLanguageHostSource.RepresentativeProof withdrawn=representative(898040);
            ContentLanguageHostSource.sourceNotReady.put(withdrawn.observed.identityKey(),new java.util.concurrent.atomic.AtomicInteger(1));
            android.os.SystemClock.freeze();
            int preparedReads=ContentLanguageHostSource.readinessChecks.get();observeRepresentative(withdrawn.observed,withdrawn.representativeId);
            until(()->ContentLanguageHostSource.readinessChecks.get()==preparedReads+1&&ContentLanguageRuntime.status().getInt("visibleRunning",0)==0,"prepared-context readiness record completes");
            long epoch=ContentLanguageRuntime.sourceGeneration();int preparedRefreshes=ContentLanguageRenderHooks.reobserves.get();
            ContentLanguageHostSource.signedOut=true;repeatSelection("zh-Hans");until(()->"AUTH_REQUIRED".equals(state()),"same-policy preparation is withdrawn");barrier();android.os.SystemClock.unfreeze();
            visibleCoordinator().schedule(()->{},900,TimeUnit.MILLISECONDS).get(2,TimeUnit.SECONDS);
            equal(epoch,ContentLanguageRuntime.sourceGeneration(),"preparation retirement is tested independently of epoch changes");
            equal(preparedRefreshes,ContentLanguageRenderHooks.reobserves.get(),"same-epoch withdrawal cancels its readiness notification");
            equal(preparedReads+1,ContentLanguageHostSource.readinessChecks.get(),"withdrawn context never retries a captured source");
        }finally{
            android.os.SystemClock.unfreeze();shown.set(null);ContentLanguageRenderHooks.onReobserve=null;ContentLanguageHostSource.sourceNotReady.clear();
            ContentLanguageHostSource.representativeProofs.clear();ContentLanguageHostSource.throwingItems.clear();
            ContentLanguageHostSource.signedOut=false;repeatSelection("zh-Hans");barrier();
        }
    }
    static final class NoScanActive extends ConcurrentHashMap<String,ContentLanguageCache.Entry> {
        NoScanActive(Map<String,ContentLanguageCache.Entry> source){super(source);}
        @Override public Collection<ContentLanguageCache.Entry> values(){throw new AssertionError("getter scanned all active values");}
        @Override public Set<Map.Entry<String,ContentLanguageCache.Entry>> entrySet(){throw new AssertionError("getter scanned all active entries");}
    }
    @SuppressWarnings("unchecked")
    static void trustedSourceIndex()throws Exception {
        java.io.File root=Files.createTempDirectory("am-trusted-source-fixture-").toFile();
        work(()->{store().close();setField("store",new Store(root,DEFAULT_LIMIT));setField("source",null);setField("job",null);return null;});
        ContentLanguageHostSource.signedOut=false;ContentLanguageHostSource.fetchOutcome=Outcome.VERIFIED;
        ContentLanguageLyricsHooks.active=false;android.net.ConnectivityManager.online=true;selected("zh-Hans");barrier();
        Item artist=typedItem("artists","90101","library:-901","Original Artist","");
        Item cloudArtist=typedItem("artists","90101","cloud:i.artist_901","Original Artist","");
        Item album=typedItem("albums","90101","library:-901","Original Album","Original Album Artist");
        Item conflictA=typedItem("artists","90103","library:903","First Artist","");
        Item conflictB=typedItem("artists","90104","library:903","Second Artist","");
        persistTyped(artist,"zh-Hans");persistTyped(cloudArtist,"zh-Hans");persistTyped(album,"zh-Hans");
        persistTyped(conflictA,"zh-Hans");persistTyped(conflictB,"zh-Hans");
        equal("",alias(artist),"persisting without active publication cannot grant a new source lookup");
        ContentLanguageRuntime.invalidateAccount();barrier();
        equal("90101",alias(artist),"cold persistent snapshot resolves an authorized signed native artist PID");
        equal("90101",alias(cloudArtist),"independently authorized cloud alias resolves the same current artist");
        equal("90101",alias(album),"identical PID and numeric ID retain independent album namespace");
        equal("",ContentLanguageRuntime.resolveLibraryCatalog("songs",artist.sourceId,artist.originalTitle,"",""),"same PID cannot borrow artist cache as a song");
        equal("",ContentLanguageRuntime.resolveLibraryCatalog("artists","library:999",artist.originalTitle,"",""),"matching names do not establish a source alias");
        equal("",ContentLanguageRuntime.resolveLibraryCatalog("artists",artist.sourceId,"Edited Artist","",""),"edited title vetoes reverse lookup");
        equal("",ContentLanguageRuntime.resolveLibraryCatalog("artists",artist.sourceId,artist.originalTitle,"Edited Companion",""),"changed companion field vetoes complete group");
        equal("",ContentLanguageRuntime.resolveLibraryCatalog("artists",artist.sourceId,artist.originalTitle,"","Edited Album"),"changed third field vetoes complete group");
        equal("",ContentLanguageRuntime.resolveLibraryCatalog("artists","library:0",artist.originalTitle,"",""),"zero native PID cannot assert an alias");
        equal("",ContentLanguageRuntime.resolveLibraryCatalog("artists","opaque:"+digest(artist.sourceId),artist.originalTitle,"",""),"opaque metadata handles cannot invent a missing model identity");
        equal("",alias(conflictA),"two typed active catalogs reject even when only one baseline matches");
        equal("",alias(conflictB),"ambiguous reverse lookup never chooses the first cache row");
        ConcurrentMap<String,Entry> original=(ConcurrentMap<String,Entry>)field("active");
        NoScanActive noScan=new NoScanActive(original);setField("active",noScan);
        int calls=android.content.Context.hostCalls,accounts=ContentLanguageHostSource.accountReads.get(),fetches=ContentLanguageHostSource.fetches.get();
        for(int i=0;i<1000;i++)if(!"90101".equals(alias(artist)))throw new AssertionError("steady indexed lookup failed");
        equal(calls,android.content.Context.hostCalls,"repeated alias getter does not invoke Context or Binder boundaries");
        equal(accounts,ContentLanguageHostSource.accountReads.get(),"repeated alias getter never performs account resolution");
        equal(fetches,ContentLanguageHostSource.fetches.get(),"repeated alias getter never performs a content fetch");
        Entry same=original.get(artist.identityKey());
        noScan.put(artist.identityKey(),new Entry(same,same.sourceIds));
        equal("",alias(artist),"index cannot authorize a replaced Entry object before synchronized publication");
        setField("active",original);
        Object generation=field("activeSourceGeneration");setField("activeSourceGeneration",((Long)generation)+1);
        equal("",alias(artist),"stale published display generation is refused");setField("activeSourceGeneration",generation);
        Object loaded=field("loadedAccount");setField("loadedAccount",digest("foreign"));
        equal("",alias(artist),"loaded account mismatch cannot borrow a prior namespace");setField("loadedAccount",loaded);
        ContentLanguageRuntime.command("pause","",false,true);barrier();
        equal("90101",alias(artist),"pause retains already committed source projections");
        ContentLanguageRuntime.command("cancel","",false,true);barrier();
        equal("90101",alias(artist),"cancel does not revoke committed same-language source projections");
        revokeAlias(conflictB);
        equal("90103",alias(conflictA),"revoking one of two catalog candidates restores the remaining unique alias immediately");
        equal("",alias(conflictB),"remaining candidate cannot authorize a different baseline");
        Entry republished=persistTyped(conflictB,"zh-Hans");
        work(()->{activateAliasEntry(republished,new Ticket(republished.account,republished.language,revision,"fixture-reactivate"));return null;});
        equal("",alias(conflictA),"activation adds a conflicting candidate to the live index immediately");
        revokeAlias(conflictB);
        ContentLanguageRuntime.invalidateAccount();barrier();
        equal("90103",alias(conflictA),"revocation remains unique after rebuilding index from persistent cache");
        check(work(()->!store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(conflictB.identityKey()).allowsSource(conflictB.sourceId)),"withdrawn candidate alias is durably absent");
        Item newly=typedItem("artists","90105","library:905","New Artist","");
        ContentLanguageHostSource.inventory=Collections.singletonList(newly);
        ContentLanguageRuntime.command("start","selected:artists:90105",true,true);until(()->"FINISHED".equals(state()),"new typed resource activation");barrier();
        equal("90105",alias(newly),"bulk Runner activation updates source index without a snapshot reload");
        ContentLanguageHostSource.inventory=Collections.singletonList(new Item(newly.sourceId,newly.catalogId,"us",false,true,newly.originalTitle,"","","artists"));
        ContentLanguageRuntime.command("start","selected:artists:90105",false,true);until(()->"FINISHED_WITH_GAPS".equals(state()),"preserved artist revocation");barrier();
        equal("",alias(newly),"bulk Runner revocation withdraws typed source immediately");
        equal("target-90105-us",ContentLanguageRuntime.lookupResource("artists","90105","title",newly.originalTitle),"source revocation retains unrelated catalog display metadata");
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        Future<?> held=preparationWorker().submit(()->{entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});
        check(entered.await(10,TimeUnit.SECONDS),"hold maintenance before synchronous account invalidation");
        ContentLanguageRuntime.invalidateAccount();
        equal("",alias(artist),"account invalidation clears source index before asynchronous maintenance");
        release.countDown();held.get(10,TimeUnit.SECONDS);barrier();equal("90101",alias(artist),"same-account cache can be explicitly reloaded after invalidation");
        String accountIdentity=ContentLanguageHostSource.identity;ContentLanguageHostSource.identity="trusted-source-other-account";
        ContentLanguageRuntime.invalidateAccount();barrier();equal("",alias(artist),"a different account never sees an old authorized PID");
        ContentLanguageHostSource.identity=accountIdentity;ContentLanguageRuntime.invalidateAccount();barrier();
        equal("90101",alias(artist),"returning to original account restores only its own disk namespace");
        selected("ja-JP");barrier();equal("",alias(artist),"different language has no implicit alias projection");
        selected("zh-Hans");barrier();equal("90101",alias(artist),"language-specific source index reloads from the matching disk namespace");
        selected("");barrier();equal("",alias(artist),"restore-original clears every reverse source projection");
        equal(0,((Map<?,?>)field("activeSources")).size(),"restore-original releases the complete source index");
    }
    static void catalogAliasReuse() throws Exception {
        ContentLanguageHostSource.signedOut=false;ContentLanguageHostSource.fetchOutcome=Outcome.VERIFIED;
        ContentLanguageHostSource.automaticEnabled=false;ContentLanguageLyricsHooks.active=false;
        android.net.ConnectivityManager.online=true;selected("zh-Hans");barrier();
        java.io.File aliasRoot=Files.createTempDirectory("am-catalog-alias-fixture-").toFile();
        work(()->{store().close();setField("store",new Store(aliasRoot,DEFAULT_LIMIT));setField("source",null);setField("job",null);return null;});
        ContentLanguageRuntime.invalidateAccount();barrier();

        String originalBio="<p>Original official artist biography</p>",targetBio="<p>官方中文艺人简介</p>";
        Extra biography=new Extra(Extra.VERSION,false,targetBio,new LinkedHashSet<>(Arrays.asList(digest(originalBio),digest(targetBio))),
            "NOT_APPLICABLE","NOT_APPLICABLE","OFFICIAL_RESPONSE");
        Item library=typedItem("artists","97401","library:9741","Shared official artist","");
        Item catalog=typedItem("artists",library.catalogId,"catalog:artists:"+library.catalogId,library.originalTitle,"");
        String[] sharedRaw={catalog.originalTitle,"",""};
        representativeSeed(library,"官方艺人","",biography);
        equal(library.originalTitle,ContentLanguageRuntime.lookupDisplayFields("artists",catalog.catalogId,catalog.sourceId,
            sharedRaw[0],sharedRaw[1],sharedRaw[2])[0],"a matching library entry alone does not grant a catalog source alias");
        equal(originalBio,ContentLanguageRuntime.lookupArtistBiography(catalog.catalogId,catalog.sourceId,catalog.originalTitle,"","",originalBio),
            "catalog biography remains original before its independent alias grant");
        int fetched=ContentLanguageHostSource.fetches.get(),verified=ContentLanguageHostSource.visibleIdentityCalls.get();
        ContentLanguageRuntime.observeVisible("artists",catalog.catalogId,catalog.sourceId,sharedRaw,true);barrier();
        equal(verified+1,ContentLanguageHostSource.visibleIdentityCalls.get(),"same-raw catalog demand must reach source verification before CACHE_READY");
        equal(fetched,ContentLanguageHostSource.fetches.get(),"source verification reuses the complete official name and biography record without another fetch");
        equal("官方艺人",ContentLanguageRuntime.lookupDisplayFields("artists",catalog.catalogId,catalog.sourceId,
            sharedRaw[0],sharedRaw[1],sharedRaw[2])[0],"the newly granted catalog alias projects its complete original group");
        equal(targetBio,ContentLanguageRuntime.lookupArtistBiography(catalog.catalogId,catalog.sourceId,catalog.originalTitle,"","",originalBio),
            "the independent biography proof remains usable after the alias grant");
        Entry joined=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(catalog.identityKey()));
        check(joined.allowsSource(catalog.sourceId)&&joined.allowsSource(library.sourceId),"same-raw aliases are durably joined instead of replacing library authorization");
        equal(targetBio,joined.extra.biography,"joining an alias preserves the completed biography payload");
        equal(targetBio,ContentLanguageRuntime.lookupArtistBiography(library.catalogId,library.sourceId,library.originalTitle,"","",originalBio),
            "library display keeps its original independent source grant");
        for(int n=0;n<12;n++)ContentLanguageRuntime.observeVisible("artists",catalog.catalogId,catalog.sourceId,sharedRaw,true);
        barrier();
        equal(verified+1,ContentLanguageHostSource.visibleIdentityCalls.get(),"warm catalog rebinding does not repeatedly verify an already granted alias");
        equal(fetched,ContentLanguageHostSource.fetches.get(),"warm catalog rebinding cannot start a metadata fetch loop");

        Item nullable=typedItem("artists","97402","library:9742","Legacy catalog original","");
        representativeSeed(nullable,"旧接口官方艺人","",biography);
        int nullableVerified=ContentLanguageHostSource.visibleIdentityCalls.get();
        for(int n=0;n<12;n++)ContentLanguageRuntime.observeVisible("artists",nullable.catalogId,null,new String[]{nullable.originalTitle,"",""},true);
        barrier();
        equal("旧接口官方艺人",ContentLanguageRuntime.lookupDisplayFields("artists",nullable.catalogId,null,nullable.originalTitle,"","")[0],
            "legacy null-source catalog display still reuses the complete matching group");
        equal(nullableVerified,ContentLanguageHostSource.visibleIdentityCalls.get(),"legacy null-source warm observations do not demand an unnecessary alias grant");
        equal(fetched,ContentLanguageHostSource.fetches.get(),"legacy null-source display does not acquire new metadata");

        Item nativeVariant=typedItem("artists","97403","library:9743","库内官方原名","");
        Item catalogVariant=typedItem("artists",nativeVariant.catalogId,"catalog:artists:"+nativeVariant.catalogId,"Catalog official original","");
        representativeSeed(nativeVariant,"库内官方显示名","",biography);
        Extra missingBiography=new Extra(Extra.VERSION,false,"",Collections.emptySet(),"NOT_APPLICABLE","NOT_APPLICABLE","OFFICIAL_NOT_FOUND");
        ContentLanguageHostSource.perItemResults.put(catalogVariant.identityKey(),new Result(Outcome.VERIFIED,catalogVariant.catalogId,"us","zh-Hans","zh-Hans",
            "在线官方显示名","","","fixture-catalog-variant","artists","us",missingBiography));
        ContentLanguageHostSource.FetchGate held=new ContentLanguageHostSource.FetchGate();
        ContentLanguageHostSource.heldFetches.put(catalogVariant.catalogId,held);
        int variantFetches=ContentLanguageHostSource.fetches.get();
        try {
            ContentLanguageRuntime.observeVisible("artists",catalogVariant.catalogId,catalogVariant.sourceId,new String[]{catalogVariant.originalTitle,"",""},true);
            check(held.entered.await(3,TimeUnit.SECONDS),"different original groups require a fresh catalog resource fetch");
            equal(targetBio,ContentLanguageRuntime.lookupArtistBiography(nativeVariant.catalogId,nativeVariant.sourceId,nativeVariant.originalTitle,"","",originalBio),
                "a pending catalog variant does not revoke the still-current library biography");
            equal(originalBio,ContentLanguageRuntime.lookupArtistBiography(catalogVariant.catalogId,catalogVariant.sourceId,catalogVariant.originalTitle,"","",originalBio),
                "a pending catalog variant cannot borrow another original group's biography");
        } finally {held.release.countDown();ContentLanguageHostSource.heldFetches.remove(catalogVariant.catalogId);}
        try {
            barrier();equal(variantFetches+1,ContentLanguageHostSource.fetches.get(),"different original groups are fetched once rather than reused as aliases");
            Entry replacement=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(catalogVariant.identityKey()));
            check(replacement.acceptsItem(catalogVariant)&&!replacement.acceptsItem(nativeVariant),"the new disk record retains exactly its own original group");
            check(replacement.allowsSource(catalogVariant.sourceId)&&!replacement.allowsSource(nativeVariant.sourceId),"different original groups never union their source aliases");
            equal("",replacement.extra.biography,"a missing biography in a different original group cannot retain the library payload");
            equal("OFFICIAL_NOT_FOUND",replacement.extra.biographyState,"the missing target biography is not mislabeled as a retained old field");
            equal("在线官方显示名",ContentLanguageRuntime.lookupDisplayFields("artists",catalogVariant.catalogId,catalogVariant.sourceId,catalogVariant.originalTitle,"","")[0],
                "the catalog variant projects its own proved name");
            equal(nativeVariant.originalTitle,ContentLanguageRuntime.lookupDisplayFields("artists",nativeVariant.catalogId,nativeVariant.sourceId,nativeVariant.originalTitle,"","")[0],
                "replacing a variant withdraws the old library projection without changing its host raw name");
            equal(originalBio,ContentLanguageRuntime.lookupArtistBiography(catalogVariant.catalogId,catalogVariant.sourceId,catalogVariant.originalTitle,"","",originalBio),
                "the new catalog record cannot display a previous library biography after replacement");
            representativeSeed(nativeVariant,"库内官方显示名","",biography);
            Entry restored=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(nativeVariant.identityKey()));
            check(restored.allowsSource(nativeVariant.sourceId)&&!restored.allowsSource(catalogVariant.sourceId),"a later independent library publication withdraws the catalog variant alias");
            equal(catalogVariant.originalTitle,ContentLanguageRuntime.lookupDisplayFields("artists",catalogVariant.catalogId,catalogVariant.sourceId,catalogVariant.originalTitle,"","")[0],
                "returning to another variant cannot silently borrow the replaced entry");
            equal(originalBio,ContentLanguageRuntime.lookupArtistBiography(catalogVariant.catalogId,catalogVariant.sourceId,catalogVariant.originalTitle,"","",originalBio),
                "restoring a library variant cannot leak its biography into the catalog original group");
            equal(targetBio,ContentLanguageRuntime.lookupArtistBiography(nativeVariant.catalogId,nativeVariant.sourceId,nativeVariant.originalTitle,"","",originalBio),
                "the newly proved library variant retains its own biography only");
        } finally {ContentLanguageHostSource.perItemResults.remove(catalogVariant.identityKey());}
    }
    static void biographyProjection() throws Exception {
        java.io.File bioRoot=Files.createTempDirectory("am-biography-fixture-").toFile();
        work(()->{store().close();setField("store",new Store(bioRoot,DEFAULT_LIMIT));setField("source",null);setField("job",null);return null;});
        ContentLanguageHostSource.signedOut=false;ContentLanguageLyricsHooks.active=false;
        android.net.ConnectivityManager.online=true;selected("zh-Hans");barrier();
        Item artist=typedItem("artists","97001","library:9701","Original Artist","");
        String original="<p>Original &amp; official</p>",target="<p>官方介绍 &amp; 内容</p>";
        Set<String> proofs=new LinkedHashSet<>(Arrays.asList(digest(original),digest(target)));
        work(()->{
            Job seed=store().begin(ContentLanguageHostSource.currentNamespace(),"zh-Hans",revision,"library",false);
            Extra extra=new Extra(Extra.VERSION,false,target,proofs,"NOT_APPLICABLE","NOT_APPLICABLE","OFFICIAL_RESPONSE");
            store().activate(seed,artist,new Result(Outcome.SUPPORTED_RESPONSE,artist.catalogId,"us","zh-Hans","",
                "官方艺人","","","fixture-biography","artists","us",extra),t->true);return null;
        });
        ContentLanguageRuntime.invalidateAccount();barrier();
        equal(target,ContentLanguageRuntime.lookupArtistBiography(artist.catalogId,artist.sourceId,artist.originalTitle,"","",original),"persisted biography requires independent official baseline proof");
        equal(original,ContentLanguageRuntime.lookupArtistBiography(artist.catalogId,"library:unknown",artist.originalTitle,"","",original),"biography cannot borrow another source alias");
        equal(original,ContentLanguageRuntime.lookupArtistBiography(artist.catalogId,artist.sourceId,"Edited Artist","","",original),"biography preserves manual name edits");
        equal("<p>Manual text</p>",ContentLanguageRuntime.lookupArtistBiography(artist.catalogId,artist.sourceId,artist.originalTitle,"","","<p>Manual text</p>"),"name proof alone cannot replace edited biography");
        equal(target,ContentLanguageRuntime.lookupArtistBiography(artist.catalogId,artist.sourceId,artist.originalTitle,"","",target),"already official target remains stable");
        equal(original,ContentLanguageRuntime.lookupArtistBiography("97002",artist.sourceId,artist.originalTitle,"","",original),"another artist cannot borrow biography");
        int fetches=ContentLanguageHostSource.fetches.get();android.net.ConnectivityManager.online=false;
        work(()->{store().close();setField("store",new Store(bioRoot,DEFAULT_LIMIT));setField("source",null);setField("job",null);return null;});
        ContentLanguageRuntime.invalidateAccount();barrier();
        equal(target,ContentLanguageRuntime.lookupArtistBiography(artist.catalogId,artist.sourceId,artist.originalTitle,"","",original),"cold disk reload retains biography markup and independent proofs offline");
        equal(fetches,ContentLanguageHostSource.fetches.get(),"offline biography display does not fetch");
        selected("ja-JP");barrier();
        equal(original,ContentLanguageRuntime.lookupArtistBiography(artist.catalogId,artist.sourceId,artist.originalTitle,"","",original),"different language cannot borrow biography");
        selected("zh-Hans");barrier();
        equal(target,ContentLanguageRuntime.lookupArtistBiography(artist.catalogId,artist.sourceId,artist.originalTitle,"","",original),"returning to language restores its own biography cache");
        String identity=ContentLanguageHostSource.identity;ContentLanguageHostSource.identity="bio-other-account";
        ContentLanguageRuntime.invalidateAccount();barrier();
        equal(original,ContentLanguageRuntime.lookupArtistBiography(artist.catalogId,artist.sourceId,artist.originalTitle,"","",original),"different account cannot borrow biography");
        ContentLanguageHostSource.identity=identity;ContentLanguageRuntime.invalidateAccount();barrier();
        selected("");barrier();
        equal(original,ContentLanguageRuntime.lookupArtistBiography(artist.catalogId,artist.sourceId,artist.originalTitle,"","",original),"restore-original withdraws biography projection");
        android.net.ConnectivityManager.online=true;
    }
    static void editorialProjection() throws Exception {
        java.io.File editorialRoot=Files.createTempDirectory("am-editorial-runtime-fixture-").toFile();
        work(()->{store().close();setField("store",new Store(editorialRoot,DEFAULT_LIMIT));setField("source",null);setField("job",null);return null;});
        ContentLanguageHostSource.signedOut=false;ContentLanguageLyricsHooks.active=false;
        android.net.ConnectivityManager.online=true;selected("zh-Hans");barrier();
        Item album=typedItem("albums","97003","library:9703","Original Album","Original Artist");
        String original="<p>Original album &amp; official</p>",target="<p>官方专辑 &amp; 介绍</p>";
        Set<String> proofs=new LinkedHashSet<>(Arrays.asList(digest(original),digest(target)));
        work(()->{
            Job seed=store().begin(ContentLanguageHostSource.currentNamespace(),"zh-Hans",revision,"library",false);
            Extra extra=new Extra(Extra.VERSION,false,"",Collections.emptySet(),"PRESERVED_OFFICIAL_CREDIT","NOT_APPLICABLE","NOT_APPLICABLE",target,proofs,"OFFICIAL_RESPONSE");
            store().activate(seed,album,new Result(Outcome.SUPPORTED_RESPONSE,album.catalogId,"us","zh-Hans","",
                "官方专辑","官方艺人","","fixture-editorial","albums","us",extra),t->true);return null;
        });
        ContentLanguageRuntime.invalidateAccount();barrier();
        equal(target,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,album.sourceId,album.originalTitle,album.originalArtist,"",original),"persisted editorial requires exact whole-name and HTML proofs");
        equal(target,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,null,album.originalTitle,album.originalArtist,"",original),"verified catalog album can read its own editorial");
        equal(original,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,"library:unknown",album.originalTitle,album.originalArtist,"",original),"editorial cannot borrow another source alias");
        equal(original,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,album.sourceId,album.originalTitle,"Edited Artist","",original),"editorial preserves an independently edited artist field");
        equal(original,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,album.sourceId,"Edited Album",album.originalArtist,"",original),"editorial preserves an edited album name");
        equal("<p>Manual text</p>",ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,album.sourceId,album.originalTitle,album.originalArtist,"","<p>Manual text</p>"),"name proof cannot replace an edited document");
        equal(target,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,album.sourceId,album.originalTitle,album.originalArtist,"",target),"already official target editorial remains stable");
        equal(original,ContentLanguageRuntime.lookupAlbumEditorial("97004",album.sourceId,album.originalTitle,album.originalArtist,"",original),"another album edition cannot borrow editorial");
        int fetches=ContentLanguageHostSource.fetches.get();android.net.ConnectivityManager.online=false;
        work(()->{store().close();setField("store",new Store(editorialRoot,DEFAULT_LIMIT));setField("source",null);setField("job",null);return null;});
        ContentLanguageRuntime.invalidateAccount();barrier();
        equal(target,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,album.sourceId,album.originalTitle,album.originalArtist,"",original),"cold disk reload preserves editorial and alias without network");
        equal(fetches,ContentLanguageHostSource.fetches.get(),"offline editorial lookup never performs HTTP");
        selected("ja-JP");barrier();
        equal(original,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,album.sourceId,album.originalTitle,album.originalArtist,"",original),"different language cannot borrow album editorial");
        selected("zh-Hans");barrier();
        equal(target,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,album.sourceId,album.originalTitle,album.originalArtist,"",original),"returning to language reloads its own document");
        String identity=ContentLanguageHostSource.identity;ContentLanguageHostSource.identity="editorial-other-account";
        ContentLanguageRuntime.invalidateAccount();barrier();
        equal(original,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,album.sourceId,album.originalTitle,album.originalArtist,"",original),"different account cannot borrow album editorial");
        ContentLanguageHostSource.identity=identity;ContentLanguageRuntime.invalidateAccount();barrier();
        selected("");barrier();
        equal(original,ContentLanguageRuntime.lookupAlbumEditorial(album.catalogId,album.sourceId,album.originalTitle,album.originalArtist,"",original),"restore-original withdraws album editorial");
        android.net.ConnectivityManager.online=true;
    }
    static String cachedAlbum(Item item){
        return ContentLanguageRuntime.lookupDisplayFields("albums",item.catalogId,item.sourceId,
            item.originalTitle,item.originalArtist,item.originalAlbum)[0];
    }
    static void cacheDisplayIsolation()throws Exception{
        ContentLanguageHostSource.signedOut=false;ContentLanguageLyricsHooks.active=false;
        ContentLanguageHostSource.inventory=Collections.emptyList();ContentLanguageHostSource.warmFailure=false;
        android.net.ConnectivityManager.online=true;selected("zh-Hans");barrier();
        Item cached=typedItem("albums","906001","library:906001","Original cached album","Original cached artist");
        representativeSeed(cached,"已缓存专辑","已缓存艺人",Extra.NONE);
        equal("已缓存专辑",cachedAlbum(cached),"authorized warm album starts with its persistent localized names");

        CountDownLatch readyEntered=new CountDownLatch(1);
        CountDownLatch readyRelease=new CountDownLatch(1){
            @Override public boolean await(long timeout,TimeUnit unit)throws InterruptedException{
                if(super.await(timeout,unit))throw new InterruptedException("synthetic preparation loses readiness after its read began");return false;
            }
        };
        ContentLanguageHostSource.accountEntered=readyEntered;ContentLanguageHostSource.accountRelease=readyRelease;
        int accountReads=ContentLanguageHostSource.accountReads.get();repeatSelection("zh-Hans");
        try{
            check(readyEntered.await(3,TimeUnit.SECONDS),"hold the current preparation before a same-epoch host-ready signal");
            try{ContentLanguageRuntime.class.getDeclaredMethod("onHostAvailable").invoke(null);}
            catch(NoSuchMethodException oldProduction){repeatSelection("zh-Hans");}
            readyRelease.countDown();
            check(within(()->ContentLanguageHostSource.accountReads.get()>=accountReads+2&&"已缓存专辑".equals(cachedAlbum(cached)),2500),
                "host-ready signal arriving during failed preparation is retained without another poll");
        }finally{readyRelease.countDown();ContentLanguageHostSource.accountEntered=null;}
        barrier();

        CountDownLatch warmEntered=new CountDownLatch(1),warmRelease=new CountDownLatch(1);
        ContentLanguageHostSource.warmEntered=warmEntered;ContentLanguageHostSource.warmRelease=warmRelease;
        editorialConfig("zh-Hans","cn",true);
        check(warmEntered.await(3,TimeUnit.SECONDS),"optional network warm is held before cache recovery");
        int before=ContentLanguageHostSource.fetches.get();
        try{
            ContentLanguageRuntime.invalidateAccount();
            check(within(()->"已缓存专辑".equals(cachedAlbum(cached)),2500),"persistent names restore while unrelated network warm remains blocked");
            equal(1L,warmRelease.getCount(),"cache recovery does not release or wait for optional network work");
            equal(before,ContentLanguageHostSource.fetches.get(),"persistent recovery performs no resource metadata fetch");
        }finally{warmRelease.countDown();ContentLanguageHostSource.warmEntered=null;}
        barrier();

        CountDownLatch preparationHeld=new CountDownLatch(1),releasePreparation=new CountDownLatch(1);
        Future<?> preparing=preparationWorker().submit(()->{preparationHeld.countDown();try{releasePreparation.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});
        check(preparationHeld.await(3,TimeUnit.SECONDS),"hold asynchronous preparation before a same-language revision");
        try{
            selected("zh-Hans");
            equal("已缓存专辑",cachedAlbum(cached),"same catalog language revision retains authorized warm display synchronously");
        }finally{releasePreparation.countDown();preparing.get(5,TimeUnit.SECONDS);}
        barrier();

        List<ContentLanguageHostSource.FetchGate> blocked=new ArrayList<>();
        CountDownLatch storeHeld=new CountDownLatch(1),releaseStore=new CountDownLatch(1);
        Store current=store();Thread writer=new Thread(()->{synchronized(current){storeHeld.countDown();try{releaseStore.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}}},"fixture-unrelated-store-writer");
        String[] raw={ORIGINAL,"original-artist","original-album"};
        try{
            for(int i=0;i<ContentLanguageConcurrency.VISIBLE_RESOURCES;i++){
                String id=Integer.toString(906100+i);ContentLanguageHostSource.FetchGate gate=new ContentLanguageHostSource.FetchGate();
                blocked.add(gate);ContentLanguageHostSource.heldFetches.put(id,gate);renderedVisible(id,raw);
            }
            for(ContentLanguageHostSource.FetchGate gate:blocked)check(gate.entered.await(3,TimeUnit.SECONDS),"uncached resource occupies its independent visible lane");
            writer.start();check(storeHeld.await(3,TimeUnit.SECONDS),"unrelated durable writer holds the Store monitor");
            int requests=ContentLanguageHostSource.fetches.get();
            FutureTask<String> display=new FutureTask<>(()->{
                ContentLanguageRuntime.observeVisibleLibrary("albums",cached.sourceId,
                    new String[]{cached.originalTitle,cached.originalArtist,cached.originalAlbum},true);
                return cachedAlbum(cached);
            });
            new Thread(display,"fixture-warm-display").start();
            equal("已缓存专辑",display.get(1,TimeUnit.SECONDS),"warm card is independent of sixteen blocked fetches and a blocked Store writer");
            equal(requests,ContentLanguageHostSource.fetches.get(),"warm card does not join the uncached network queue");
            equal(1L,releaseStore.getCount(),"warm card completed before the unrelated writer was released");
            for(ContentLanguageHostSource.FetchGate gate:blocked)equal(1L,gate.release.getCount(),"warm card completed before each uncached fetch was released");
        }finally{
            releaseStore.countDown();for(ContentLanguageHostSource.FetchGate gate:blocked)gate.release.countDown();
            writer.join(5000);ContentLanguageHostSource.heldFetches.clear();
        }
        barrier();

        CountDownLatch refreshed=new CountDownLatch(1);ContentLanguageDisplayHooks.onRefresh=refreshed::countDown;
        try{
            try{setField("lastRefresh",android.os.SystemClock.elapsedRealtime());}catch(NoSuchFieldException eventDriven){}
            Method refresh=ContentLanguageRuntime.class.getDeclaredMethod("refreshViews");refresh.setAccessible(true);refresh.invoke(null);
            visibleCoordinator().submit(()->{}).get(3,TimeUnit.SECONDS);
            check(refreshed.await(200,TimeUnit.MILLISECONDS),"a ready result reaches display without the old 750ms refresh window");
        }finally{ContentLanguageDisplayHooks.onRefresh=null;}
    }
    /** Actual coordinator + Store: held optional fields must not retain the
     * first screen's primary lanes or overwrite another complete result. */
    static void supplementIsolation()throws Exception{
        selected("zh-Hans");until(()->"READY".equals(state()),"two-phase fixture prepared");barrier();
        String[] raw={"original","artist","album"};List<ContentLanguageHostSource.FetchGate> gates=new ArrayList<>();
        try{
            for(int n=0;n<ContentLanguageConcurrency.VISIBLE_RESOURCES+1;n++){
                String id=String.valueOf(897100+n);ContentLanguageHostSource.FetchGate gate=new ContentLanguageHostSource.FetchGate();
                gates.add(gate);ContentLanguageHostSource.heldSupplements.put(id,gate);renderedVisible(id,raw);
            }
            String next=String.valueOf(897100+ContentLanguageConcurrency.VISIBLE_RESOURCES);
            check(within(()->ContentLanguageHostSource.fetchOrder.contains(next),3000),"blocked supplemental documents release primary lanes for the second screen");
            check(within(()->("target-"+next+"-us").equals(ContentLanguageRuntime.lookupResource("songs",next,"title",raw[0])),3000),"second-screen owner title displays before the first slow supplement completes");
            check(within(()->ContentLanguageRuntime.status().getInt("visibleRunning",0)==0,3000),"all primary lanes are reusable while supplemental reads remain held");
            Entry pending=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get("897100"));
            check(pending!=null&&pending.extra.retryable&&"PENDING".equals(pending.extra.artistState),"pending owner names survive actual Store decode and remain supplement-retryable");
            int before=ContentLanguageHostSource.fetches.get();for(int n=0;n<10;n++)renderedVisible("897100",raw);barrier();
            equal(before,ContentLanguageHostSource.fetches.get(),"visible pending supplement owns its retry without duplicating primary requests");
            check(within(()->gates.stream().filter(g->g.entered.getCount()==0).count()==ContentLanguageConcurrency.VISIBLE_SUPPLEMENT_LANES,3000),
                "all bounded supplement workers start before any completes while the next primary is already displayed");
            check(gates.stream().allMatch(g->g.release.getCount()==1),"all supplemental completions remain held at the configured worker boundary");
            String race="897190";ContentLanguageHostSource.FetchGate raceGate=new ContentLanguageHostSource.FetchGate();gates.add(raceGate);
            ContentLanguageHostSource.heldSupplements.put(race,raceGate);
            ContentLanguageHostSource.afterVisibleOwner.put(race,()->{
                try{
                    Ticket ticket=new Ticket(ContentLanguageHostSource.currentNamespace(),"zh-Hans",revision,"complete-before-owner");
                    Item item=new Item("catalog:songs:"+race,race,"",false,false,raw[0],raw[1],raw[2]);
                    Result full=new Result(Outcome.VERIFIED,race,"us","zh-Hans","zh-Hans","cached-complete","cached-artist","cached-album","fixture-newer-complete","songs","us",
                        new Extra(Extra.VERSION,false,"",Collections.emptySet(),"PRESERVED_OFFICIAL_CREDIT","PRESERVED_OFFICIAL_CREDIT","NOT_APPLICABLE"));
                    store().activate(new Job(ticket,"visible",false),item,full,t->true);
                }catch(Exception failure){throw new AssertionError(failure);}
            });
            renderedVisible(race,raw);
            check(within(()->"cached-complete".equals(ContentLanguageRuntime.lookupResource("songs",race,"title",raw[0])),3000),"PENDING owner publication adopts a concurrent complete cache instead of downgrading it");
            Entry retained=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(race));
            check(retained!=null&&!retained.extra.retryable&&retained.artist.equals("cached-artist"),"complete supplemental fields and durable completeness survive partial publication");
            check(raceGate.entered.getCount()==1,"complete existing cache does not request another supplement");
            for(ContentLanguageHostSource.FetchGate gate:gates)gate.release.countDown();
            check(within(()->"related-897100".equals(ContentLanguageRuntime.lookupResource("songs","897100","artist",raw[1])),3000),"supplement completion automatically updates the already displayed owner");
            until(()->{try{return ((Map<?,?>)field("visibleSupplements")).isEmpty();}catch(Exception failure){throw new AssertionError(failure);}},"supplement continuations settled");
            Entry complete=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get("897100"));
            check(!complete.extra.retryable,"completed supplement replaces only its pending state");
            String stale="897191";ContentLanguageHostSource.FetchGate staleGate=new ContentLanguageHostSource.FetchGate();gates.add(staleGate);
            ContentLanguageHostSource.heldSupplements.put(stale,staleGate);renderedVisible(stale,raw);
            check(staleGate.entered.await(3,TimeUnit.SECONDS),"deferred field read reaches its independent boundary");
            selected("ja-JP");barrier();check(staleGate.guard!=null&&!staleGate.guard.getAsBoolean(),"language change revokes continuation independently of its finished primary task");
            staleGate.release.countDown();
            until(()->{try{return ((Map<?,?>)field("visibleSupplements")).isEmpty();}catch(Exception failure){throw new AssertionError(failure);}},"revoked supplement released");
            Entry rejected=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(stale));
            check(rejected!=null&&rejected.extra.retryable&&!rejected.artist.startsWith("related-"),"late old-language supplement cannot overwrite its committed owner result");
        }finally{
            for(ContentLanguageHostSource.FetchGate gate:gates)gate.release.countDown();ContentLanguageHostSource.heldSupplements.clear();ContentLanguageHostSource.afterVisibleOwner.clear();
            selected("zh-Hans");barrier();
        }
    }
    static Map<?,?> supplementTasks(){
        try{return (Map<?,?>)field("visibleSupplements");}catch(Exception failure){throw new AssertionError(failure);}
    }
    static ContentLanguageHostSource.FetchGate heldSupplement(String id,List<ContentLanguageHostSource.FetchGate> gates){
        ContentLanguageHostSource.FetchGate gate=new ContentLanguageHostSource.FetchGate();gates.add(gate);
        ContentLanguageHostSource.heldSupplements.put(id,gate);return gate;
    }
    static void releaseSupplements(List<ContentLanguageHostSource.FetchGate> gates)throws Exception{
        for(ContentLanguageHostSource.FetchGate gate:gates)gate.release.countDown();
        until(()->supplementTasks().isEmpty(),"supplement queue settles");
        ContentLanguageHostSource.heldSupplements.clear();ContentLanguageHostSource.progressResults.clear();ContentLanguageHostSource.completedResults.clear();
        ContentLanguageHostSource.afterVisibleOwner.clear();barrier();
    }
    static void supplementScheduling()throws Exception{
        selected("zh-Hans");until(()->"READY".equals(state()),"supplement scheduling prepared");barrier();
        final int lanes=ContentLanguageConcurrency.VISIBLE_SUPPLEMENT_LANES,limit=ContentLanguageConcurrency.VISIBLE_SUPPLEMENT_LIMIT,capacityBase=897500;
        String[] raw={"original","artist","album"};List<ContentLanguageHostSource.FetchGate> gates=new ArrayList<>();final List<ContentLanguageHostSource.FetchGate> priorityGates=gates;
        try{
            for(int n=0;n<lanes;n++){String id=String.valueOf(897200+n);heldSupplement(id,gates);renderedVisible(id,raw);}
            check(within(()->priorityGates.stream().allMatch(g->g.entered.getCount()==0),3000),"all active supplements own their unchanged lifetimes");
            String firstId=String.valueOf(897200+lanes+20),reboundId=String.valueOf(897200+lanes+21),newestId=String.valueOf(897200+lanes+22);
            ContentLanguageHostSource.FetchGate first=heldSupplement(firstId,gates);renderedVisible(firstId,raw);
            until(()->supplementTasks().containsKey(firstId),"oldest queued supplement admitted");
            ContentLanguageHostSource.FetchGate rebound=heldSupplement(reboundId,gates);renderedVisible(reboundId,raw);
            until(()->supplementTasks().containsKey(reboundId),"rebound candidate admitted");
            ContentLanguageHostSource.FetchGate newest=heldSupplement(newestId,gates);renderedVisible(newestId,raw);
            until(()->supplementTasks().containsKey(newestId),"newest queued supplement admitted");barrier();
            int requests=ContentLanguageHostSource.fetches.get();renderedVisible(reboundId,raw);barrier();
            equal(requests,ContentLanguageHostSource.fetches.get(),"rebinding a pending row reprioritizes without repeating owner HTTP");
            gates.get(0).release.countDown();
            check(rebound.entered.await(3,TimeUnit.SECONDS),"a newly rebound row passes older offscreen supplemental work");
            check(first.entered.getCount()==1&&newest.entered.getCount()==1,"only the promoted continuation starts in the released slot");
            gates.get(1).release.countDown();check(newest.entered.await(3,TimeUnit.SECONDS),"next newest visible supplement outranks older queued page");
            check(first.entered.getCount()==1,"FIFO backlog no longer precedes newer page demand");
            for(int n=2;n<lanes;n++)check(gates.get(n).guard.getAsBoolean(),"promotion preserves already running supplement permission");
        }finally{releaseSupplements(gates);}
        gates=new ArrayList<>();final List<ContentLanguageHostSource.FetchGate> capacityGates=gates;
        try{
            for(int n=0;n<lanes;n++){String id=String.valueOf(capacityBase+n);heldSupplement(id,gates);renderedVisible(id,raw);}
            check(within(()->capacityGates.stream().allMatch(g->g.entered.getCount()==0),3000),"capacity fixture holds all configured active continuations");
            for(int start=lanes;start<limit;start+=8){
                int target=Math.min(limit,start+8);
                for(int n=start;n<target;n++){String id=String.valueOf(capacityBase+n);heldSupplement(id,gates);renderedVisible(id,raw);}
                until(()->ContentLanguageRuntime.status().getInt("visibleQueued",0)==0&&ContentLanguageRuntime.status().getInt("visibleRunning",0)==0,"capacity owners finish in bounded waves");
                equal(target,supplementTasks().size(),"supplement ownership remains exactly bounded during concurrent admission");
            }
            ThreadPoolExecutor executor=(ThreadPoolExecutor)field("visibleSupplementWorker");
            equal(limit-lanes,executor.getQueue().size(),"bounded owners include configured running and queued continuations");
            String overflow=String.valueOf(capacityBase+limit+90),oldestQueued=String.valueOf(capacityBase+lanes);
            ContentLanguageHostSource.FetchGate deferred=heldSupplement(overflow,gates);
            ContentLanguageRuntime.observeVisible("songs",overflow,null,raw);barrier();
            equal(limit,supplementTasks().size(),"full supplement queue rejects speculative overflow without expanding");
            check(!supplementTasks().containsKey(overflow),"speculative overflow has no hidden queued task");
            int requests=ContentLanguageHostSource.fetches.get();
            for(int n=0;n<8;n++)ContentLanguageRuntime.observeVisible("songs",overflow,null,raw);barrier();
            equal(requests,ContentLanguageHostSource.fetches.get(),"getters retain normal backoff after capacity deferral");
            renderedVisible(overflow,raw);
            check(within(()->supplementTasks().containsKey(overflow),3000),"an exact real render retries capacity deferral before the 30-second network backoff");
            equal(limit,supplementTasks().size(),"new visible demand atomically replaces one queued owner at capacity");
            equal(limit-lanes,executor.getQueue().size(),"priority queue stays bounded after replacement");
            check(!supplementTasks().containsKey(oldestQueued),"the oldest queued observation yields capacity");
            equal("target-"+oldestQueued+"-us",ContentLanguageRuntime.lookupResource("songs",oldestQueued,"title",raw[0]),"replaced continuation leaves its ready cached name intact");
            for(int n=0;n<lanes;n++)check(gates.get(n).guard.getAsBoolean(),"capacity replacement never cancels active HTTP");
            gates.get(0).release.countDown();check(deferred.entered.await(3,TimeUnit.SECONDS),"current deferred row starts before old queued supplements");
            requests=ContentLanguageHostSource.fetches.get();ContentLanguageRuntime.observeVisible("songs",oldestQueued,null,raw);barrier();
            equal(requests,ContentLanguageHostSource.fetches.get(),"evicted offscreen getter cannot restart owner-name polling");
            renderedVisible(oldestQueued,raw);
            check(within(()->supplementTasks().containsKey(oldestQueued),3000),"a newly visible evicted row can use available supplemental capacity immediately");
            check(supplementTasks().size()<=limit&&executor.getQueue().size()<=limit-lanes,"eviction recovery preserves strict bounds");
        }finally{releaseSupplements(gates);}
        capacityBackoffIdentity();supplementFieldProgress();
    }
    static void capacityBackoffIdentity(){
        ContentLanguageVisibleQueue queue=new ContentLanguageVisibleQueue();
        Item original=new Item("catalog:songs:897400","897400","",false,false,"Aa","artist","album");
        Item collision=new Item("catalog:songs:897400","897400","",false,false,"BB","artist","album");
        equal(Arrays.hashCode(new String[]{original.originalTitle,"artist","album"}),Arrays.hashCode(new String[]{collision.originalTitle,"artist","album"}),"fixture uses an actual original-tuple hash collision");
        queue.offer(1,original,0,true,91);ContentLanguageVisibleQueue.Task task=queue.poll(1);queue.finish(task,1,true);queue.deferForCapacity(task,1);
        equal(ContentLanguageVisibleQueue.Admission.BACKOFF,queue.offer(1,original,2,false,91,true),"capacity retry requires a real render");
        equal(ContentLanguageVisibleQueue.Admission.BACKOFF,queue.offer(1,original,2,true,91,false),"capacity retry requires current available capacity");
        equal(ContentLanguageVisibleQueue.Admission.BACKOFF,queue.offer(1,collision,2,true,91,true),"hash collision does not authorize another original tuple");
        equal(ContentLanguageVisibleQueue.Admission.ADDED,queue.offer(1,original,2,true,91,true),"only exact rendered observation bypasses capacity delay");
        task=queue.poll(1);queue.finish(task,3,true);
        equal(ContentLanguageVisibleQueue.Admission.BACKOFF,queue.offer(1,original,4,true,91,true),"actual network failure keeps 30-second backoff after recovery");

        ContentLanguageVisibleQueue fast=new ContentLanguageVisibleQueue(true);
        fast.offer(7,original,0,true,91);ContentLanguageVisibleQueue.Task evicted=fast.poll(7);fast.finish(evicted,1,true);
        equal(1,fast.retryReady(7,1_001L),"primary fast deadline may already have notified while its supplement was queued");
        fast.deferForCapacity(evicted,2_000L);
        equal(32_000L,fast.nextRetryAt(7),"late capacity eviction owns thirty seconds from the actual deferral time");
        equal(ContentLanguageVisibleQueue.Admission.BACKOFF,fast.offer(7,original,2_001L,false,91,true),"offscreen getter cannot use an elapsed fast primary deadline after eviction");
        equal(ContentLanguageVisibleQueue.Admission.BACKOFF,fast.offer(7,original,31_999L,false,91,true),"capacity getter cooldown remains protected just before thirty seconds");
        equal(ContentLanguageVisibleQueue.Admission.BACKOFF,fast.offer(7,collision,2_001L,true,91,true),"fast capacity bypass still rejects a colliding original tuple");
        equal(ContentLanguageVisibleQueue.Admission.ADDED,fast.offer(7,original,2_001L,true,91,true),"exact currently rendered owner may immediately recover available capacity");
        ContentLanguageVisibleQueue.Task recovered=fast.poll(7);fast.finish(recovered,2_002L,true);
        check(fast.nextRetryAt(7)<=7_002L,"a real HTTP failure after capacity recovery returns to the fast visible cadence");
        long next=fast.nextRetryAt(7);fast.deferForCapacity(evicted,50_000L);
        equal(next,fast.nextRetryAt(7),"late old capacity deferral cannot postpone a newer task sequence");

        ContentLanguageVisibleQueue early=new ContentLanguageVisibleQueue(true);
        early.offer(8,original,0,false,91);ContentLanguageVisibleQueue.Task rejected=early.poll(8);
        early.deferForCapacity(rejected,10);early.finish(rejected,11,true);
        equal(30_011L,early.nextRetryAt(8),"capacity rejection before primary completion also retains thirty-second admission");
    }
    static void supplementFieldProgress()throws Exception{
        String[] raw={"original","artist","album"};List<ContentLanguageHostSource.FetchGate> gates=new ArrayList<>();
        try{
            String id="897410";ContentLanguageHostSource.FetchGate gate=heldSupplement(id,gates);
            ContentLanguageHostSource.progressResults.put(id,new Result(Outcome.VERIFIED,id,"us","zh-Hans","zh-Hans","target-"+id+"-us","early-artist",raw[2],"fixture-progress","songs","us",
                new Extra(Extra.VERSION,true,"",Collections.emptySet(),"LINKED_OFFICIAL_RESPONSE","PENDING","NOT_APPLICABLE")));
            ContentLanguageHostSource.completedResults.put(id,new Result(Outcome.VERIFIED,id,"us","zh-Hans","zh-Hans","target-"+id+"-us",raw[1],"completed-album","fixture-final","songs","us",
                new Extra(Extra.VERSION,true,"",Collections.emptySet(),"FAILED","LINKED_OFFICIAL_RESPONSE","NOT_APPLICABLE")));
            renderedVisible(id,raw);
            check(within(()->"early-artist".equals(ContentLanguageRuntime.lookupResource("songs",id,"artist",raw[1])),3000),"ready artist publishes while album continuation is still held");
            check(gate.release.getCount()==1,"partial field display does not finish the remaining HTTP lifetime");
            Entry partial=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(id));
            check(partial.extra.retryable&&"PENDING".equals(partial.extra.albumState),"partial fields persist with truthful retryable pending state");
            gate.release.countDown();until(()->!supplementTasks().containsKey(id),"partial field continuation completes");
            Entry completed=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(id));
            equal("early-artist",completed.artist,"final artist request failure cannot erase previously published Chinese-capable field");
            equal("completed-album",completed.album,"independently completed album publishes alongside retained artist");
            check(completed.extra.retryable&&"FAILED_RETAINED".equals(completed.extra.artistState),"real failure remains retryable through the Store retain-failed-fields path");

            String retainedId="897411";ContentLanguageHostSource.FetchGate retainedGate=heldSupplement(retainedId,gates);
            ContentLanguageHostSource.progressResults.put(retainedId,new Result(Outcome.VERIFIED,retainedId,"us","zh-Hans","zh-Hans","target-"+retainedId+"-us","new-artist",raw[2],"fixture-progress","songs","us",
                new Extra(Extra.VERSION,true,"",Collections.emptySet(),"LINKED_OFFICIAL_RESPONSE","PENDING","NOT_APPLICABLE")));
            ContentLanguageHostSource.afterVisibleOwner.put(retainedId,()->{
                try{
                    Ticket ticket=new Ticket(ContentLanguageHostSource.currentNamespace(),"zh-Hans",revision,"partial-existing");
                    Item item=new Item("catalog:songs:"+retainedId,retainedId,"",false,false,raw[0],raw[1],raw[2]);
                    Result prior=new Result(Outcome.VERIFIED,retainedId,"us","zh-Hans","zh-Hans","target-"+retainedId+"-us",raw[1],"already-ready-album","fixture-existing","songs","us",
                        new Extra(Extra.VERSION,true,"",Collections.emptySet(),"PENDING","LINKED_OFFICIAL_RESPONSE","NOT_APPLICABLE"));
                    store().activate(new Job(ticket,"visible",false),item,prior,t->true);
                }catch(Exception failure){throw new AssertionError(failure);}
            });
            renderedVisible(retainedId,raw);
            check(within(()->"new-artist".equals(ContentLanguageRuntime.lookupResource("songs",retainedId,"artist",raw[1])),3000),"another completed relationship can join an existing partial record");
            Entry merged=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(retainedId));
            equal("already-ready-album",merged.album,"incoming PENDING cannot roll an independently completed field back to original text");
            equal("LINKED_OFFICIAL_RESPONSE",merged.extra.albumState,"PENDING merge retains the same-baseline field proof state");
            retainedGate.release.countDown();
        }finally{releaseSupplements(gates);}
    }

    static String automaticProfile(){
        try{return (String)field("AUTOMATIC_LIBRARY_PROFILE");}catch(Exception failure){throw new AssertionError(failure);}
    }
    static final class FailAutomaticCompletionStore extends Store {
        final java.util.concurrent.atomic.AtomicBoolean fail=new java.util.concurrent.atomic.AtomicBoolean(true);
        final java.util.concurrent.atomic.AtomicInteger failures=new java.util.concurrent.atomic.AtomicInteger();
        FailAutomaticCompletionStore(java.io.File root)throws java.io.IOException{super(root,DEFAULT_LIMIT);}
        @Override synchronized boolean updateProofArchive(String account,String profile,Map<String,Map<String,String>> updates,Set<String> removals,BooleanSupplier current)throws java.io.IOException{
            if(automaticProfile().equals(profile)&&updates.values().stream().anyMatch(v->"true".equals(v.get("complete")))&&fail.compareAndSet(true,false)){
                failures.incrementAndGet();throw new java.io.IOException("injected final automatic checkpoint failure");
            }
            return super.updateProofArchive(account,profile,updates,removals,current);
        }
    }
    static void automaticCheckpointAndClear()throws Exception{
        ContentLanguageHostSource.automaticEnabled=false;
        FailAutomaticCompletionStore failureStore=work(()->{
            java.lang.reflect.Field root=Store.class.getDeclaredField("root");root.setAccessible(true);java.io.File directory=(java.io.File)root.get(store());
            store().close();FailAutomaticCompletionStore value=new FailAutomaticCompletionStore(directory);setField("store",value);setField("source",null);return value;
        });
        ContentLanguageRuntime.invalidateAccount();until(()->"READY".equals(state()),"checkpoint failure store prepares");barrier();
        ContentLanguageHostSource.automaticRevision="native-checkpoint";int fetched=ContentLanguageHostSource.fetches.get();
        ContentLanguageHostSource.automaticEnabled=true;ContentLanguageRuntime.onHostAvailable();
        until(()->failureStore.failures.get()==1&&!ContentLanguageRuntime.performanceCounters().getBoolean("auto_library_running"),"final checkpoint fails once and fallback save completes");
        Map<String,String> failed=work(()->store().readProofArchive(ContentLanguageHostSource.currentNamespace(),automaticProfile()).get(digest("library\nzh-Hans")));
        equal("false",failed.get("complete"),"failed final commit remains incomplete");
        equal("native-checkpoint|16",failed.get("cursor"),"fallback retains the last resumable page start, never the terminal cursor");
        ContentLanguageRuntime.onHostAvailable();until(()->ContentLanguageRuntime.performanceCounters().getBoolean("auto_library_complete"),"ready event recovers the failed final checkpoint");
        equal(fetched,ContentLanguageHostSource.fetches.get(),"checkpoint recovery reuses already durable names with no HTTP refetch");

        ContentLanguageHostSource.FetchGate held=new ContentLanguageHostSource.FetchGate();ContentLanguageHostSource.heldFetches.put("970017",held);
        ContentLanguageHostSource.automaticInventory=automaticItems(18);ContentLanguageHostSource.automaticRevision="native-clear";automaticChanged();
        check(held.entered.await(3,TimeUnit.SECONDS),"automatic write is held before explicit selected-cache clear");
        ContentLanguageRuntime.command("clear","",false,true);check(!held.guard.getAsBoolean(),"explicit clear immediately cancels the old automatic generation");
        until(()->"CACHE_CLEARED".equals(state()),"selected-cache clear also removes its automatic checkpoint");
        held.release.countDown();until(()->ContentLanguageHostSource.automaticActive.get()==0,"old automatic write settles after clear");
        fetched=ContentLanguageHostSource.fetches.get();repeatSelection("zh-Hans");barrier();ContentLanguageRuntime.onHostAvailable();barrier();
        equal(fetched,ContentLanguageHostSource.fetches.get(),"ordinary equal config and host readiness do not silently refill an explicitly cleared cache");
        check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").isEmpty()),"late automatic completion cannot restore cleared names");
        check(work(()->!store().readProofArchive(ContentLanguageHostSource.currentNamespace(),automaticProfile()).containsKey(digest("library\nzh-Hans"))),"old COMPLETE checkpoint cannot survive explicit selected-language clear");
        selected("zh-Hans");until(()->ContentLanguageRuntime.performanceCounters().getBoolean("auto_library_complete")&&"target-970000-us".equals(automaticName(0)),"a real new configuration permits automatic rebuild after explicit clear");
        check(ContentLanguageHostSource.fetches.get()>fetched,"next authorized maintenance is not blocked by an obsolete COMPLETE checkpoint");
    }

    static List<Item> automaticItems(int count){
        List<Item> items=new ArrayList<>();
        for(int n=0;n<count;n++){
            String id=Integer.toString(970000+n),type=n<8?"albums":"artists",artist=n<8?"Original artist":"";
            Item proved=new Item("library:"+id,id,"us",false,false,"Original library "+id,artist,"",type);
            ContentLanguageHostSource.aliasProofs.put(type+"\n"+proved.sourceId,proved);
            items.add(new Item(proved.sourceId,"","",false,false,proved.originalTitle,proved.originalArtist,"",type));
        }
        return items;
    }
    static Item automaticProof(int number){String id=Integer.toString(970000+number);return ContentLanguageHostSource.aliasProofs.get((number<8?"albums":"artists")+"\nlibrary:"+id);}
    static String automaticName(int number){
        Item item=automaticProof(number);return ContentLanguageRuntime.lookupDisplayFields(item.resourceType,item.catalogId,item.sourceId,item.originalTitle,item.originalArtist,item.originalAlbum)[0];
    }
    static void automaticChanged()throws Exception{
        try{ContentLanguageRuntime.class.getDeclaredMethod("onLibraryRevisionChanged").invoke(null);}
        catch(NoSuchMethodException oldProduction){ContentLanguageRuntime.onHostAvailable();}
    }
    static void automaticLibraryProcess(boolean cold)throws Exception{
        ContentLanguageHostSource.automaticInventory=automaticItems(16);
        selected("zh-Hans");until(()->"READY".equals(state()),"automatic fixture prepared");barrier();
        Extra complete=new Extra(Extra.VERSION,false,"",Collections.emptySet(),"PRESERVED_OFFICIAL_CREDIT","NOT_APPLICABLE","NOT_APPLICABLE");
        if(!cold){
            Item first=automaticProof(0),second=automaticProof(1);
            representativeSeed(first,"已缓存专辑","已缓存艺人",complete);
            representativeSeed(new Item("catalog:albums:"+second.catalogId,second.catalogId,"us",false,false,
                second.originalTitle,second.originalArtist,second.originalAlbum,second.resourceType),"已有目录专辑","已缓存艺人",complete);
        }else{
            equal("已缓存专辑",automaticName(0),"a fresh JVM displays the persisted library tuple before starting automatic network work");
            equal("已有目录专辑",automaticName(1),"the independently proved library alias survives process death");
            for(int n=2;n<8;n++)equal("target-"+(970000+n)+"-us",automaticName(n),"all completed first-page names restore from actual disk");
        }
        List<ContentLanguageHostSource.FetchGate> held=new ArrayList<>();
        for(int n=8;n<16;n++){
            ContentLanguageHostSource.FetchGate gate=new ContentLanguageHostSource.FetchGate();held.add(gate);
            ContentLanguageHostSource.heldFetches.put(Integer.toString(970000+n),gate);
        }
        ContentLanguageHostSource.FetchGate representativeGate=null;
        if(!cold){representativeGate=new ContentLanguageHostSource.FetchGate();ContentLanguageHostSource.heldMaintenanceRepresentatives.put("970000",representativeGate);}
        ContentLanguageHostSource.FetchGate foreground=null;
        if(cold){
            foreground=new ContentLanguageHostSource.FetchGate();ContentLanguageHostSource.heldFetches.put("979999",foreground);
            renderedVisible("979999",new String[]{"original","artist","album"});
            check(foreground.entered.await(3,TimeUnit.SECONDS),"foreground request owns its transport before maintenance is resumed");
        }
        ContentLanguageHostSource.automaticEnabled=true;ContentLanguageRuntime.onHostAvailable();
        if(!cold){
            check(representativeGate.entered.await(3,TimeUnit.SECONDS),"a complete cached album still prepares its durable native representative candidate");
            equal("已缓存专辑",automaticName(0),"ready album names do not wait for background representative preparation");
            Map<String,String> pending=work(()->store().readProofArchive(ContentLanguageHostSource.currentNamespace(),automaticProfile()).get(digest("library\nzh-Hans")));
            equal("",pending.get("cursor"),"a page cannot advance its checkpoint before cached album candidate work finishes");
            check(held.stream().allMatch(g->g.entered.getCount()==1),"next page cannot bypass held candidate preparation");
            representativeGate.release.countDown();
        }
        if(cold){
            check(within(()->ContentLanguageRuntime.performanceCounters().getBoolean("auto_library_waiting_foreground"),3000),"background scan admission yields to pending foreground work");
            equal(0,ContentLanguageHostSource.automaticScans.get(),"foreground priority does not queue a background page ahead of the screen");
            equal("已缓存专辑",automaticName(0),"ready cached names remain readable while foreground and automatic work are held");
            foreground.release.countDown();
        }
        check(within(()->held.stream().allMatch(g->g.entered.getCount()==0),4000),"eight independent background owners start before any held second-page request completes");
        equal(8,ContentLanguageHostSource.automaticPeak.get(),"all eight second-page resources run concurrently within the configured automatic-library lane budget");
        check(ContentLanguageHostSource.fetchOrder.stream().noneMatch(id->id.equals("970000")||id.equals("970001")),"complete cached names never refetch for known or newly proved aliases");
        Map<String,String> checkpoint=work(()->store().readProofArchive(ContentLanguageHostSource.currentNamespace(),automaticProfile())
            .get(digest("library\nzh-Hans")));
        equal("native-1|8",checkpoint.get("cursor"),"only the fully completed first page advances the durable cursor");
        equal("false",checkpoint.get("complete"),"held second-page requests cannot mark the library complete");
        if(!cold){
            equal(8,ContentLanguageHostSource.maintenanceRepresentativeCalls.size(),"candidate coverage includes cached, alias-only and newly fetched albums");
            check(ContentLanguageHostSource.maintenanceRepresentativeCalls.stream().allMatch(id->Integer.parseInt(id)<970008),"artists never enter album representative work");
            equal("已有目录专辑",automaticName(1),"background source proof grants its alias without replacing the cached translation");
            equal(1L,ContentLanguageRuntime.performanceCounters().getLong("auto_library_aliases",0),"only the missing proven source alias is counted");
            equal(null,work(()->store().current()),"automatic checkpoints never create or replace the manual job pointer");
            System.out.println(checks+" automatic library first-process persistence assertions passed; next JVM resumes held work");return;
        }
        equal("native-1|8",ContentLanguageHostSource.automaticCursors.get(0),"fresh process resumes the validated completed-page checkpoint");
        check(ContentLanguageHostSource.fetchOrder.stream().noneMatch(id->{try{return Integer.parseInt(id)>=970000&&Integer.parseInt(id)<970008;}catch(NumberFormatException ignored){return false;}}),"cold resume does not redownload the completed page");
        for(ContentLanguageHostSource.FetchGate gate:held)gate.release.countDown();
        until(()->ContentLanguageRuntime.performanceCounters().getBoolean("auto_library_complete"),"automatic cold resume completes");
        int probes=ContentLanguageHostSource.automaticProbes.get(),scans=ContentLanguageHostSource.automaticScans.get(),fetches=ContentLanguageHostSource.fetches.get();
        repeatSelection("zh-Hans");barrier();repeatSelection("zh-Hans");barrier();
        equal(scans,ContentLanguageHostSource.automaticScans.get(),"unchanged configuration does not restart a completed library scan");
        equal(probes,ContentLanguageHostSource.automaticProbes.get(),"ordinary two-second configuration fallback does not repeat completed native revision probes");
        equal(fetches,ContentLanguageHostSource.fetches.get(),"unchanged configuration does not refetch completed library names");
        ContentLanguageHostSource.automaticInventory=automaticItems(17);ContentLanguageHostSource.automaticRevision="native-2";automaticChanged();
        until(()->"target-970016-us".equals(automaticName(16))&&ContentLanguageRuntime.performanceCounters().getBoolean("auto_library_complete"),"native revision event fills newly added library resource without playback or manual scan");
        equal(fetches+1,ContentLanguageHostSource.fetches.get(),"revision change fetches only the new library resource");
        automaticCheckpointAndClear();
        ContentLanguageHostSource.FetchGate stale=new ContentLanguageHostSource.FetchGate();ContentLanguageHostSource.heldFetches.put("970018",stale);
        ContentLanguageHostSource.automaticInventory=automaticItems(19);ContentLanguageHostSource.automaticRevision="native-4";automaticChanged();
        check(stale.entered.await(3,TimeUnit.SECONDS),"new automatic resource reaches its scoped asynchronous boundary");
        ContentLanguageHostSource.automaticEnabled=false;selected("ja-JP");check(!stale.guard.getAsBoolean(),"language change immediately withdraws automatic source permission");
        stale.release.countDown();until(()->ContentLanguageHostSource.automaticActive.get()==0,"withdrawn automatic work settles");barrier();
        check(!work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey("artists:970018")),"late automatic result cannot persist in the obsolete language namespace");
        System.out.println(checks+" automatic library fresh-process/resume/priority/scope assertions passed; synthetic host, actual Store");
    }

    public static void main(String[]args)throws Exception{
        boolean automatic=args.length>1&&args[0].startsWith("automatic-library-");
        HostRuntime.context=new android.content.Context(automatic?new java.io.File(args[1]):Files.createTempDirectory("am-runtime-fixture-").toFile());
        ContentLanguageRuntime.install(ContentLanguageRuntimeFixtureTests.class.getClassLoader());
        if(automatic){automaticLibraryProcess("automatic-library-cold".equals(args[0]));return;}
        if(args.length!=0&&"lyrics".equals(args[0])){ContentLanguageAutomaticLyricsRuntimeTests.run();System.out.println(checks+" automatic lyrics recovery assertions passed; synthetic host only");return;}
        if(args.length!=0&&"cache-isolation".equals(args[0])){cacheDisplayIsolation();System.out.println(checks+" cache display isolation assertions passed; synthetic host only");return;}
        if(args.length!=0&&"catalog-alias".equals(args[0])){catalogAliasReuse();System.out.println(checks+" catalog alias grant and original-group isolation assertions passed; synthetic host, actual Runtime/Store");return;}
        if(args.length!=0&&"visible-retry".equals(args[0])){visiblePersistentRetry();System.out.println(checks+" current-page transient retry and supplement ownership assertions passed; synthetic host, actual Runtime/Queue/Store");return;}
        if(args.length!=0&&"supplement-isolation".equals(args[0])){supplementIsolation();supplementScheduling();System.out.println(checks+" supplement isolation assertions passed; synthetic host only");return;}
        selected("");barrier();
        check(ContentLanguageDisplayHooks.refreshes.get()>0,"initial original policy still requests its bounded initial binding");
        equal("ORIGINAL_DISPLAY",state(),"initial original state is prepared without a source");
        equal(null,field("store"),"default original state does not open persistent storage");
        equal(0,ContentLanguageHostSource.constructors.get(),"default original state does not construct source");
        originalPollsStayQuiet("fresh original policy");
        int originalRefreshes=ContentLanguageDisplayHooks.refreshes.get();long originalEpoch=ContentLanguageRuntime.sourceGeneration();
        android.os.SystemClock.advance(2000);ContentLanguageRuntime.invalidateAccount();barrier();
        check(ContentLanguageRuntime.sourceGeneration()>originalEpoch,"original account invalidation still revokes its prepared generation");
        check(ContentLanguageDisplayHooks.refreshes.get()>originalRefreshes,"account invalidation still refreshes original display once prepared");
        originalPollsStayQuiet("original after account invalidation");
        originalRefreshes=ContentLanguageDisplayHooks.refreshes.get();originalEpoch=ContentLanguageRuntime.sourceGeneration();
        android.os.SystemClock.advance(2000);selected("");barrier();
        check(ContentLanguageRuntime.sourceGeneration()>originalEpoch,"same-language new revision still advances policy generation");
        check(ContentLanguageDisplayHooks.refreshes.get()>originalRefreshes,"new original policy revision still requests a refresh");
        originalPollsStayQuiet("original after new policy revision");
        android.app.Application.process=HostApp.PACKAGE+":secondary";selected("zh-Hans");
        until(()->"SECONDARY_PROCESS".equals(state()),"secondary process gate");barrier();
        equal(null,field("store"),"secondary process does not acquire persistent writer");
        equal(0,ContentLanguageHostSource.constructors.get(),"secondary process does not construct source");
        android.app.Application.process=HostApp.PACKAGE;ContentLanguageHostSource.constructorFailures=1;
        repeatSelection("zh-Hans");until(()->ContentLanguageHostSource.constructors.get()==1,"constructor attempt");barrier();
        check(field("store")!=null && field("source")==null,"source failure leaves recoverable acquired store");
        repeatSelection("zh-Hans");until(()->"READY".equals(state()),"independent source retry");barrier();
        equal(2,ContentLanguageHostSource.constructors.get(),"source initialization retries after partial setup failure");
        supplementIsolation();supplementScheduling();

        seed("ja-JP","1","JA");seed("zh-Hans","1","ZH");
        CountDownLatch entered=new CountDownLatch(1);ContentLanguageHostSource.accountEntered=entered;ContentLanguageHostSource.accountRelease=new CountDownLatch(1);
        selected("ja-JP");check(entered.await(10,TimeUnit.SECONDS),"maintenance blocked during account lookup");
        selected("zh-Hans");ContentLanguageHostSource.accountRelease.countDown();
        until(()->"ZH".equals(lookup("1")),"latest generation is prepared after coalesced invalidation");barrier();
        equal("ZH",lookup("1"),"stale prepare never publishes JA over newer selection");
        long generation=ContentLanguageRuntime.sourceGeneration();
        try{ContentLanguageRuntime.command("not-an-action","library",false,true);throw new AssertionError("invalid action accepted");}catch(IllegalArgumentException expected){checks++;}
        equal(generation,ContentLanguageRuntime.sourceGeneration(),"invalid command cannot invalidate current work");
        try{ContentLanguageRuntime.command("start","invalid-scope",false,true);throw new AssertionError("invalid scope accepted");}catch(IllegalArgumentException expected){checks++;}
        equal(generation,ContentLanguageRuntime.sourceGeneration(),"invalid scope does not consume generation");
        try{ContentLanguageRuntime.command("start","known",false,true);throw new AssertionError("unimplemented scope accepted");}catch(IllegalArgumentException expected){checks++;}
        equal(generation,ContentLanguageRuntime.sourceGeneration(),"unimplemented scope cannot cancel a real job");

        ContentLanguageHostSource.inventory=Arrays.asList(item("us","1","us",true),item("jp1","1","jp",true),item("jp2","1","jp",true));
        ContentLanguageRuntime.command("start","library",true,true);until(()->"FINISHED".equals(state()),"conflict run finishes");barrier();
        equal(ORIGINAL,lookup("1"),"third activation cannot reintroduce a storefront conflict");
        ContentLanguageHostSource.inventory=Collections.singletonList(item("jp3","1","jp",true));
        ContentLanguageRuntime.command("start","library",true,true);until(()->"FINISHED".equals(state()),"reload conflict run finishes");barrier();
        equal(ORIGINAL,lookup("1"),"conflicts excluded by disk load remain sticky during later activation");

        blockedFetch("2");String oldAccount=ContentLanguageHostSource.currentNamespace();
        ContentLanguageRuntime.command("cancel","library",false,true);ContentLanguageHostSource.fetchRelease.countDown();barrier();
        equal("CANCELLED",state(),"late fetch cannot replace cancellation state");
        check(work(()->!store().load(oldAccount,"zh-Hans").containsKey("2")),"late cancelled result never reaches disk activation");
        equal(ORIGINAL,lookup("2"),"late cancelled result never reaches memory projection");

        blockedFetch("3");ContentLanguageHostSource.identity="account-B";ContentLanguageRuntime.invalidateAccount();
        ContentLanguageHostSource.fetchRelease.countDown();barrier();
        until(()->"READY".equals(state()),"new account prepared");barrier();
        equal(ContentLanguageHostSource.currentNamespace(),field("account"),"current account namespace replaces old one");
        check(work(()->!store().load(oldAccount,"zh-Hans").containsKey("3")),"late prior-account result never activates");
        equal(ORIGINAL,lookup("3"),"new account cannot read old asynchronous result");

        seed("zh-Hans","4","before-reset");ContentLanguageRuntime.invalidateAccount();
        until(()->"before-reset".equals(lookup("4")),"seed current account cache");barrier();
        String incarnation=ContentLanguageRuntime.libraryIncarnation();ContentLanguageRuntime.invalidateLibrary();
        until(()->!incarnation.equals(ContentLanguageRuntime.libraryIncarnation()) && "READY".equals(state()),"library incarnation rotated");barrier();
        equal(ORIGINAL,lookup("4"),"same account cannot reuse a previous native-library incarnation");
        equal(ContentLanguageRuntime.libraryIncarnation(),work(()->store().libraryIncarnation()),"new incarnation persisted before namespace use");

        seed("zh-Hans","5","offline-ready");ContentLanguageHostSource.inventory=Collections.singletonList(item("offline","5","",true));
        int fetches=ContentLanguageHostSource.fetches.get();android.net.ConnectivityManager.online=false;
        try{setField("lastRefresh",android.os.SystemClock.elapsedRealtime()+100);}catch(NoSuchFieldException eventDriven){}
        int beforeRefresh=ContentLanguageDisplayHooks.refreshes.get();
        ContentLanguageRuntime.command("start","downloads",false,true);until(()->"FINISHED".equals(state()),"offline incremental cache reuse");barrier();
        equal(fetches,ContentLanguageHostSource.fetches.get(),"empty storefront inventory does not refetch matching offline cache");
        equal("offline-ready",lookup("5"),"offline rebuild activates already persisted selected language");
        equal(ORIGINAL,ContentLanguageRuntime.lookupLibrary("5","library:unverified-import","title",ORIGINAL),"same catalog and baseline do not authorize a different native source");
        until(()->ContentLanguageDisplayHooks.refreshes.get()>beforeRefresh,"trailing refresh after a small job");checks++;
        String revokedSource=displaySources.get("5");
        ContentLanguageHostSource.inventory=Collections.singletonList(new Item(revokedSource,"5","",true,true,
            ORIGINAL,"original-artist","original-album"));
        ContentLanguageRuntime.command("start","downloads",false,true);until(()->"FINISHED_WITH_GAPS".equals(state()),"previously authorized source preserved");barrier();
        equal(ORIGINAL,lookup("5"),"preserved same-PID row immediately loses its library projection");
        equal("offline-ready",ContentLanguageRuntime.lookup("5","title",ORIGINAL),"source revocation preserves catalog display text");
        check(work(()->!store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get("5").allowsSource(revokedSource)),"source revocation persisted in active record");
        ContentLanguageRuntime.invalidateAccount();until(()->"READY".equals(state()) || "FINISHED_WITH_GAPS".equals(state()),"revoked cache reload");barrier();
        equal(ORIGINAL,lookup("5"),"disk snapshot reload cannot restore revoked source alias");
        equal("offline-ready",ContentLanguageRuntime.lookup("5","title",ORIGINAL),"reloaded metadata remains available for its catalog resource");
        android.net.ConnectivityManager.online=true;android.net.ConnectivityManager.wifi=false;
        ContentLanguageHostSource.inventory=Collections.singletonList(item("cellular","6","us",true));
        ContentLanguageRuntime.command("start","library",true,true);until(()->"WAITING_NETWORK".equals(state()),"wifi-only job waits on cellular");barrier();
        ContentLanguageRuntime.command("resume","library",true,false);until(()->"FINISHED".equals(state()),"resume applies updated network preference");barrier();
        equal(false,work(()->store().current().wifiOnly),"resumed wifi preference persisted");
        equal("target-6-us",lookup("6"),"resumed work uses newly allowed network policy");
        ContentLanguageRuntime.command("retry","library",true,true);until(()->"FINISHED".equals(state()),"retry updates policy");barrier();
        equal(true,work(()->store().current().wifiOnly),"retry wifi preference persisted");
        bulkNetworkTransition();
        int accountReads=ContentLanguageHostSource.accountReads.get();ContentLanguageHostSource.signedOut=true;
        originalRefreshes=ContentLanguageDisplayHooks.refreshes.get();android.os.SystemClock.advance(2000);selected("");
        until(()->"ORIGINAL_DISPLAY".equals(state()),"restore original display without account");barrier();
        equal(accountReads,ContentLanguageHostSource.accountReads.get(),"original display restoration does not require account/source");
        equal(ORIGINAL,lookup("6"),"restoring original withdraws a previously active translated display");
        check(ContentLanguageDisplayHooks.refreshes.get()>originalRefreshes,"restoring original still notifies previously bound models");
        originalPollsStayQuiet("restored original while signed out");
        ContentLanguageHostSource.signedOut=false;
        int calls=android.content.Context.hostCalls;
        for(int i=0;i<100;i++){lookup("5");ContentLanguageRuntime.status();}
        equal(calls,android.content.Context.hostCalls,"UI status and display lookup never perform host/context I/O");
        check(ContentLanguageRuntime.status().getBundle("source")!=null,"source instrumentation available separately from display effects");
        android.net.ConnectivityManager.online=true;android.net.ConnectivityManager.wifi=true;
        ContentLanguageHostSource.inventory=Collections.singletonList(item("lyric-only","11","us",true));
        ContentLanguageLyricsHooks.active=true;selected("");until(()->"READY".equals(state()),"lyrics-only policy prepares without catalog selection");barrier();
        int metadataFetches=ContentLanguageHostSource.fetches.get();
        ContentLanguageRuntime.command("start","downloads",false,true);until(()->"FINISHED".equals(state()),"lyrics-only persistent job finishes");barrier();
        equal(metadataFetches,ContentLanguageHostSource.fetches.get(),"lyrics-only job does not request or replace metadata");
        equal("lyrics-only",((Job)field("job")).ticket.language,"lyrics-only internal namespace distinct from content language tag");
        equal(1,ContentLanguageRuntime.status().getInt("lyricAvailable",0),"lyrics-only result accounted independently");
        equal(ORIGINAL,ContentLanguageRuntime.lookup("11","title",ORIGINAL),"lyrics-only choice preserves original names");
        ContentLanguageLyricsHooks.active=false;selected("");until(()->"ORIGINAL_DISPLAY".equals(state()),"restore original while no lyric policy");barrier();
        selected("zh-Hans");until(()->"READY".equals(state()),"metadata policy restored");barrier();
        work(()->{
            Store s=store();Job j=s.begin(ContentLanguageHostSource.currentNamespace(),"zh-Hans",revision,"library",false);
            Item song=item("group","12","us",false);
            s.activate(j,song,new Result(Outcome.VERIFIED,"12","us","zh-Hans","zh-Hans","group-title","group-artist","group-album","fixture"),t->true);
            Item album=new Item("catalog:albums:12","12","us",false,false,ORIGINAL,"original-artist","original-album","albums");
            s.activate(j,album,new Result(Outcome.VERIFIED,"12","us","zh-Hans","zh-Hans","album-title","album-artist","album-album","fixture","albums"),t->true);
            return null;
        });
        ContentLanguageRuntime.invalidateAccount();until(()->"group-title".equals(lookup("12")),"typed display snapshot loaded");barrier();
        equal("album-title",ContentLanguageRuntime.lookupResource("albums","12","title",ORIGINAL),"album does not reuse same-ID song");
        equal(Arrays.asList("group-title","group-artist","group-album"),Arrays.asList(ContentLanguageRuntime.lookupDisplayFields("songs","12",displaySources.get("12"),ORIGINAL,"original-artist","original-album")),"session text fields project from one entry snapshot");
        equal(Arrays.asList(ORIGINAL,"edited-artist","original-album"),Arrays.asList(ContentLanguageRuntime.lookupDisplayFields("songs","12",displaySources.get("12"),ORIGINAL,"edited-artist","original-album")),"one changed source field preserves the entire session group");
        equal("group-title",ContentLanguageRuntime.lookupLibrary("12","opaque:"+digest(displaySources.get("12")),"title",ORIGINAL),"opaque provenance resolves only current account authorized alias");
        equal(ORIGINAL,ContentLanguageRuntime.lookupLibrary("12","opaque:"+digest("foreign-source"),"title",ORIGINAL),"opaque unknown source cannot borrow a catalog projection");
        equal(Arrays.asList(ORIGINAL,"edited-artist","original-album"),Arrays.asList(ContentLanguageRuntime.lookupDisplayFields("songs","12",null,ORIGINAL,"edited-artist","original-album")),"catalog metadata provenance excludes unconfirmed custom tags");
        long displayGeneration=ContentLanguageRuntime.projectionGeneration();
        ContentLanguageRuntime.command("pause","",false,true);barrier();
        equal(displayGeneration,ContentLanguageRuntime.projectionGeneration(),"pause rebuild preserves established display identity generation");
        ContentLanguageRuntime.command("cancel","",false,true);barrier();
        equal(displayGeneration,ContentLanguageRuntime.projectionGeneration(),"cancel rebuild preserves already active same-language projections");
        selected("ja-JP");barrier();check(displayGeneration!=ContentLanguageRuntime.projectionGeneration(),"actual display language change revokes old projection identities");
        java.io.File diskRoot=new java.io.File(HostRuntime.context.root,"am-enhancer-content-language-v1");
        BeginPausedStore blocked=work(()->{store().close();BeginPausedStore s=new BeginPausedStore(diskRoot);setField("store",s);return s;});
        ContentLanguageHostSource.inventory=Collections.singletonList(item("cancel-published","13","us",true));
        ContentLanguageRuntime.command("start","downloads",true,true);
        check(blocked.published.await(10,TimeUnit.SECONDS),"new job pointer actually fsynced before cancellation boundary");
        ContentLanguageRuntime.command("cancel","",false,true);
        equal("CANCELLING",state(),"cancel is pending until its durable worker checkpoint");
        blocked.release.countDown();barrier();
        equal("CANCELLED",state(),"cancel after persisted begin reaches a committed state");
        equal("CANCELLED",work(()->store().current().state),"new current job cannot revive after begin/cancel race");
        equal("CANCELLED",work(()->{store().close();Store cold=new Store(diskRoot,DEFAULT_LIMIT);setField("store",cold);setField("job",null);return cold.current().state;}),"independent reopened store retains cancellation");
        repeatSelection("ja-JP");until(()->"CANCELLED".equals(state()),"cold coordinator respects cancelled pointer");barrier();
        equal("CANCELLED",((Job)field("job")).state,"cold restore does not turn a cancelled job into resumable work");
        ContentLanguageLyricsHooks.active=true;ContentLanguageHostSource.fetchOutcome=Outcome.BASELINE_UNVERIFIED;
        ContentLanguageHostSource.inventory=Collections.singletonList(item("uncertain-baseline","14","us",true));
        ContentLanguageRuntime.command("start","downloads",true,true);until(()->"FINISHED_WITH_GAPS".equals(state()),"unverified baseline remains a retryable gap");barrier();
        check(ContentLanguageLyricsHooks.lastPreserve,"unverified metadata baseline first withdraws prior lyric authorization");
        equal(1,ContentLanguageRuntime.status().getInt("lyricGaps",0),"unverified baseline is not counted as official lyric success or custom preservation");
        ContentLanguageHostSource.fetchOutcome=Outcome.VERIFIED;ContentLanguageLyricsHooks.active=false;
        seed("ja-JP","15","cache-to-clear");ContentLanguageRuntime.invalidateAccount();
        until(()->"cache-to-clear".equals(lookup("15")),"seed selected cache for explicit clear");barrier();
        ContentLanguageRuntime.command("clear","",false,true);until(()->"CACHE_CLEARED".equals(state()),"selected module cache clear commits");barrier();
        equal(ORIGINAL,lookup("15"),"explicit clear withdraws visible projection immediately");
        check(work(()->store().load(ContentLanguageHostSource.currentNamespace(),"ja-JP").isEmpty()),"explicit clear persists removal of selected metadata only");
        equal("CANCELLED",work(()->store().current().state),"explicit clear cancels saved task so resume cannot claim cached rows still exist");
        ContentLanguageRuntime.command("start","downloads",true,true);until(()->"FINISHED".equals(state()),"fresh rebuild available after explicit clear");barrier();
        String obsoleteJob=((Job)field("job")).ticket.jobId;
        work(()->{store().close();setField("store",new FailAfterPointerStore(diskRoot));return null;});
        ContentLanguageRuntime.command("start","downloads",true,true);until(()->"FAILED".equals(state()),"real post-publication checkpoint write fails");barrier();
        String durableJob=work(()->store().current().ticket.jobId);
        check(!durableJob.equals(obsoleteJob),"new job pointer is already durable at injected checkpoint failure");
        equal(durableJob,((Job)field("job")).ticket.jobId,"failed start remains bound to its new durable job instead of obsolete memory task");
        check(!new java.io.File(new java.io.File(diskRoot,"jobs"),obsoleteJob).exists(),"failure handling cannot recreate pruned obsolete task");
        ContentLanguageFailureIsolationTests.runtimeBoundary(ContentLanguageRuntime.class);
        visibleRequests(diskRoot);
        visibleMaintenanceRetry();
        representativeDisplays();
        hostReadiness();
        trustedSourceIndex();
        catalogAliasReuse();
        biographyProjection();
        editorialProjection();
        editorialCapabilityWarm();
        cacheDisplayIsolation();
        ContentLanguageAutomaticLyricsRuntimeTests.run();
        visiblePersistentRetry();
        System.out.println(checks+" actual Runtime/disk assertions passed with synthetic host; no Android, LSPosed, Apple HTTP or actual UI acceptance");
    }
}
''',
}
# Compile the real bounded/privacy-filtered logger instead of a diagnostic stub.
fixtures["cn/cxits/amenhancer/ContentLanguageTrace.java"] = Path("app/src/main/java/cn/cxits/amenhancer/ContentLanguageTrace.java").read_text(encoding="utf-8")
# Exercise the real storage exception types and disk operations at Runtime item isolation.
fixtures["cn/cxits/amenhancer/ContentLanguageLyricsCache.java"] = Path("app/src/main/java/cn/cxits/amenhancer/ContentLanguageLyricsCache.java").read_text(encoding="utf-8")
fixtures["cn/cxits/amenhancer/ContentLanguageFailureIsolationTests.java"] = Path("tests/ContentLanguageFailureIsolationTests.java").read_text(encoding="utf-8")
fixtures["cn/cxits/amenhancer/ContentLanguageAutomaticLyricsRuntimeTests.java"] = Path("tests/ContentLanguageAutomaticLyricsRuntimeTests.java").read_text(encoding="utf-8")
fixtures["cn/cxits/amenhancer/ContentLanguageVisibleQueue.java"] = Path("app/src/main/java/cn/cxits/amenhancer/ContentLanguageVisibleQueue.java").read_text(encoding="utf-8")
fixtures["cn/cxits/amenhancer/ContentLanguageConcurrency.java"] = Path("app/src/main/java/cn/cxits/amenhancer/ContentLanguageConcurrency.java").read_text(encoding="utf-8")
fixtures["cn/cxits/amenhancer/ContentLanguageHighConcurrencyRuntimeTests.java"] = Path("tests/ContentLanguageHighConcurrencyRuntimeTests.java").read_text(encoding="utf-8")

files = []
for name, content in fixtures.items():
    path = src / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    files.append(str(path))
production = Path("app/src/main/java/cn/cxits/amenhancer")
compatibility = [str(production / name) for name in ("Compatibility.java", "AppleMusic7Release.java")]
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes),
                args.policy, args.cache, args.runtime, *compatibility, *files], check=True)
if args.case != "automatic-library":
    subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageRuntimeFixtureTests", *([] if args.case == "all" else [args.case])], check=True)
if args.case in ("all", "automatic-library"):
    with tempfile.TemporaryDirectory(prefix="automatic-library-disk-", dir=root) as disk:
        for stage in ("automatic-library-save", "automatic-library-cold"):
            subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageRuntimeFixtureTests", stage, disk], check=True)
if args.case == "all":
    for mode in ["parallel", "cache"]:
        subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageHighConcurrencyRuntimeTests", mode], check=True)
