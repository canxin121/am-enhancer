#!/usr/bin/env python3
"""Actual Runtime + disk Store regressions with a controllable synthetic host.

Exercises coordinator races, persistence and offline cache reuse. Does not start
Android, LSPosed or HTTP and does not count fixture success as host acceptance.
"""
from pathlib import Path
import argparse
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument("--runtime", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageRuntime.java")
parser.add_argument("--cache", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageCache.java")
parser.add_argument("--policy", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguagePolicy.java")
parser.add_argument("--build-dir", default="build/content-runtime-fixtures")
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
    public static long elapsedRealtime(){return System.nanoTime()/1000000+offset.get();}
    public static void advance(long millis){offset.addAndGet(millis);}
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
    public static volatile boolean online=true,wifi=true;
    public Network getActiveNetwork(){return online?new Network():null;}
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
final class ContentLanguagePreferences{static String safe(String value){return value==null?"":value;} }
''',
"cn/cxits/amenhancer/ContentLanguageRequestHooks.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageRequestHooks{ static void invalidateCapabilities() {}static android.os.Bundle diagnostics(){return new android.os.Bundle();} }
''',
"cn/cxits/amenhancer/ContentLanguageDisplayHooks.java": r'''
package cn.cxits.amenhancer;
import java.util.concurrent.Callable;
final class ContentLanguageDisplayHooks{
    static final java.util.concurrent.atomic.AtomicInteger refreshes=new java.util.concurrent.atomic.AtomicInteger();
    static void install(ClassLoader loader){}static int refresh(){return refreshes.incrementAndGet();}static String diagnostics(){return "synthetic";}
    static <T>T withOriginalValues(Callable<T> read)throws Exception{return read.call();}
}
''',
"cn/cxits/amenhancer/ContentLanguageHostSource.java": r'''
package cn.cxits.amenhancer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;
final class ContentLanguageHostSource implements Source {
    static final AtomicInteger constructors=new AtomicInteger(),fetches=new AtomicInteger(),accountReads=new AtomicInteger();
    static volatile int constructorFailures;static volatile boolean signedOut;
    static volatile Outcome fetchOutcome=Outcome.VERIFIED;
    static volatile String identity="account-A";
    static volatile CountDownLatch accountEntered,accountRelease,fetchEntered,fetchRelease;
    static volatile List<Item> inventory=Collections.emptyList();
    ContentLanguageHostSource(ClassLoader loader,String salt,java.io.File inventoryRoot){constructors.incrementAndGet();if(constructorFailures>0){constructorFailures--;throw new IllegalStateException("synthetic constructor failure");}}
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
    Item verifiedVisibleItem(Item item){return item.sourceId.startsWith("catalog:") ? item : null;}
    public Result fetch(Item i,String lang,boolean force)throws Exception{
        fetches.incrementAndGet();CountDownLatch entered=fetchEntered,release=fetchRelease;
        if(entered!=null){fetchEntered=null;entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new TimeoutException();}
        if(fetchOutcome!=Outcome.VERIFIED)return Result.unavailable(i,lang,fetchOutcome);
        return new Result(Outcome.VERIFIED,i.catalogId,i.storefront.isEmpty()?"us":i.storefront,lang,lang,
            "target-"+i.catalogId+"-"+(i.storefront.isEmpty()?"us":i.storefront),"artist","album","synthetic-runtime",i.resourceType);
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
    static boolean enabled(){return active;}static void invalidateAccount(){}static void ready(java.io.File root,String account,long epoch){}
    static android.os.Bundle status(){return new android.os.Bundle();}
    static void reconcileInventory(java.util.Set<String> sources,ContentLanguageCache.Guard guard,ContentLanguageCache.Ticket ticket){}
    static android.os.Bundle clearSelected(java.io.File root,String account,long epoch,ContentLanguageCache.Guard guard,ContentLanguageCache.Ticket ticket){return new android.os.Bundle();}
    static ContentLanguageCache.Outcome rebuild(ContentLanguageHostSource source,ContentLanguageCache.Item item,boolean force,boolean online,ContentLanguageCache.Guard guard,ContentLanguageCache.Ticket ticket){
        if(!active)return null;rebuildCalls.incrementAndGet();lastPreserve=item.preserveOriginal;return item.preserveOriginal?ContentLanguageCache.Outcome.CUSTOM_PRESERVED:ContentLanguageCache.Outcome.VERIFIED;
    }
}
''',
"cn/cxits/amenhancer/ContentLanguageSourcePolicy.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageSourcePolicy {
    static boolean validScope(String scope){return ContentLanguageCache.validScope(scope);}
    static boolean resourceId(String type,String id){return id!=null && (("songs".equals(type)||"albums".equals(type)||"artists".equals(type)) ? id.matches("[1-9][0-9]{0,19}") : "playlists".equals(type)&&id.startsWith("pl."));}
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
    static <T>T work(Callable<T> work)throws Exception{return worker().submit(work).get(15,TimeUnit.SECONDS);}
    static void barrier()throws Exception{work(()->null);}
    static void until(BooleanSupplier done,String why)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);
        while(!done.getAsBoolean()){if(System.nanoTime()>end)throw new AssertionError("timeout: "+why+" state="+state());Thread.sleep(10);}
    }
    static String state(){return ContentLanguageRuntime.status().getString("state","");}
    static void selected(String language){Bundle b=new Bundle(),outer=new Bundle();b.putString("catalogLanguage",language);b.putLong("revision",++revision);outer.putBundle("contentLanguages",b);ContentLanguageRuntime.onConfig(outer);}
    static void repeatSelection(String language){Bundle b=new Bundle(),outer=new Bundle();b.putString("catalogLanguage",language);b.putLong("revision",revision);outer.putBundle("contentLanguages",b);ContentLanguageRuntime.onConfig(outer);}
    static void visibleRequests(java.io.File root)throws Exception{
        work(()->{store().close();setField("store",new Store(root,DEFAULT_LIMIT));return null;});
        ContentLanguageHostSource.fetchOutcome=Outcome.VERIFIED;ContentLanguageLyricsHooks.active=false;
        selected("zh-Hans");barrier();
        String oldJob=work(()->store().current().ticket.jobId);
        String[] raw={ORIGINAL,"original-artist","original-album"};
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
    public static void main(String[]args)throws Exception{
        HostRuntime.context=new android.content.Context(Files.createTempDirectory("am-runtime-fixture-").toFile());
        ContentLanguageRuntime.install(ContentLanguageRuntimeFixtureTests.class.getClassLoader());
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
        Field refreshed=ContentLanguageRuntime.class.getDeclaredField("lastRefresh");refreshed.setAccessible(true);
        refreshed.setLong(null,android.os.SystemClock.elapsedRealtime()+100);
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
fixtures["cn/cxits/amenhancer/ContentLanguageVisibleQueue.java"] = Path("app/src/main/java/cn/cxits/amenhancer/ContentLanguageVisibleQueue.java").read_text(encoding="utf-8")

files = []
for name, content in fixtures.items():
    path = src / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    files.append(str(path))
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes), args.policy, args.cache, args.runtime, *files], check=True)
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageRuntimeFixtureTests"], check=True)
