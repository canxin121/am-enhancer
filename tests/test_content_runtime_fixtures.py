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
"android/os/SystemClock.java": r'''package android.os;public final class SystemClock{public static long elapsedRealtime(){return System.nanoTime()/1000000;}}''',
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
    static volatile String identity="account-A";
    static volatile CountDownLatch accountEntered,accountRelease,fetchEntered,fetchRelease;
    static volatile List<Item> inventory=Collections.emptyList();
    ContentLanguageHostSource(ClassLoader loader,String salt){constructors.incrementAndGet();if(constructorFailures>0){constructorFailures--;throw new IllegalStateException("synthetic constructor failure");}}
    static void install(ClassLoader loader){}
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
    public Result fetch(Item i,String lang,boolean force)throws Exception{
        fetches.incrementAndGet();CountDownLatch entered=fetchEntered,release=fetchRelease;
        if(entered!=null){fetchEntered=null;entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new TimeoutException();}
        return new Result(Outcome.VERIFIED,i.catalogId,i.storefront.isEmpty()?"us":i.storefront,lang,lang,
            "target-"+i.catalogId+"-"+(i.storefront.isEmpty()?"us":i.storefront),"artist","album","synthetic-runtime");
    }
    static final class AuthorizationRequiredException extends Exception{}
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
        int accountReads=ContentLanguageHostSource.accountReads.get();ContentLanguageHostSource.signedOut=true;selected("");
        until(()->"ORIGINAL_DISPLAY".equals(state()),"restore original display without account");barrier();
        equal(accountReads,ContentLanguageHostSource.accountReads.get(),"original display restoration does not require account/source");
        ContentLanguageHostSource.signedOut=false;
        int calls=android.content.Context.hostCalls;
        for(int i=0;i<100;i++){lookup("5");ContentLanguageRuntime.status();}
        equal(calls,android.content.Context.hostCalls,"UI status and display lookup never perform host/context I/O");
        check(ContentLanguageRuntime.status().getBundle("source")!=null,"source instrumentation available separately from display effects");
        System.out.println(checks+" actual Runtime/disk assertions passed with synthetic host; no Android, LSPosed, Apple HTTP or actual UI acceptance");
    }
}
''',
}
files = []
for name, content in fixtures.items():
    path = src / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    files.append(str(path))
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes), args.policy, args.cache, args.runtime, *files], check=True)
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageRuntimeFixtureTests"], check=True)
