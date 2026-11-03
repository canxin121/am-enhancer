#!/usr/bin/env python3
"""Production scoped HTTP observer/pool against synthetic five-worker host contracts.

--legacy-shared intentionally runs the pre-isolation shared-dispatcher baseline
and fails the >=16-running requirement at five. No network, Apple code, device,
credentials, audio object, or real HTTP timing is used by this regression.
"""
from pathlib import Path
import argparse
import os
import shutil
import subprocess
import tempfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--legacy-shared', action='store_true')
parser.add_argument('--production-dir', type=Path)
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
production = args.production_dir or root / 'app/src/main/java/cn/cxits/amenhancer'
javac = shutil.which('javac')
java = shutil.which('java')
if not javac or not java:
    java_root = Path(os.environ.get('JAVA_HOME', '/usr/lib/jvm/java-17-openjdk-amd64'))
    javac, java = str(java_root / 'bin/javac'), str(java_root / 'bin/java')

fixtures = {
'android/os/Bundle.java': r'''
package android.os;
public class Bundle extends java.util.HashMap<String,Object> {
 public void putBoolean(String k,boolean v){put(k,v);} public void putString(String k,String v){put(k,v);}
 public void putLong(String k,long v){put(k,v);} public void putInt(String k,int v){put(k,v);}
 public long getLong(String k){Object v=get(k);return v instanceof Number?((Number)v).longValue():0;}
 public int getInt(String k){return (int)getLong(k);} public boolean getBoolean(String k){return Boolean.TRUE.equals(get(k));}
}
''',
'de/robv/android/xposed/XC_MethodHook.java': r'''
package de.robv.android.xposed;
import java.util.*;
public class XC_MethodHook {
 public static class MethodHookParam {
  public Object thisObject; public Object[] args; Object result; Throwable failure; boolean returnEarly;
  private final Map<String,Object> extras=new HashMap<>();
  public Object getResult(){return result;} public boolean hasThrowable(){return failure!=null;}
  public Throwable getThrowable(){return failure;}
  public void setResult(Object v){result=v;failure=null;returnEarly=true;}
  public void setThrowable(Throwable v){failure=v;returnEarly=true;}
  public void setObjectExtra(String k,Object v){extras.put(k,v);} public Object getObjectExtra(String k){return extras.get(k);}
 }
 protected void beforeHookedMethod(MethodHookParam p)throws Throwable{}
 protected void afterHookedMethod(MethodHookParam p)throws Throwable{}
}
''',
'de/robv/android/xposed/XposedBridge.java': r'''
package de.robv.android.xposed;
import java.lang.reflect.*;import java.util.*;import java.util.concurrent.*;
public final class XposedBridge {
 public static final Map<Method,List<XC_MethodHook>> hooks=new ConcurrentHashMap<>();
 public static volatile int afterCopies=1;
 public static void hookMethod(Member m,XC_MethodHook hook){hooks.computeIfAbsent((Method)m,k->new CopyOnWriteArrayList<>()).add(hook);}
 public static Object invokeOriginalMethod(Member member,Object owner,Object[]args)throws Throwable{
  try{return ((Method)member).invoke(owner,args);}catch(InvocationTargetException e){throw e.getCause();}
 }
 public static Object invoke(Method method,Object owner,Object...args)throws Throwable{
  XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.thisObject=owner;p.args=args;
  List<XC_MethodHook> list=hooks.get(method);if(list==null)list=Collections.emptyList();
  for(XC_MethodHook h:list)h.beforeHookedMethod(p);
  if(!p.returnEarly)try{p.result=invokeOriginalMethod(method,owner,args);}catch(Throwable t){p.failure=t;}
  for(int n=0;n<afterCopies;n++)for(int i=list.size()-1;i>=0;i--)list.get(i).afterHookedMethod(p);
  if(p.failure!=null)throw p.failure;return p.result;
 }
}
''',
'fixture/Server.java': r'''
package fixture;
import java.util.concurrent.*;import java.util.concurrent.atomic.*;
public final class Server {
 public static volatile CountDownLatch hold=new CountDownLatch(0),entered=new CountDownLatch(0);
 public static final AtomicInteger active=new AtomicInteger(),peak=new AtomicInteger(),done=new AtomicInteger();
 public static volatile boolean fail;
 public static void reset(int expected){if(active.get()!=0)throw new AssertionError("active fixture work remains");peak.set(0);done.set(0);fail=false;hold=new CountDownLatch(1);entered=new CountDownLatch(expected);}
 public static void work()throws java.io.IOException {
  peak.accumulateAndGet(active.incrementAndGet(),Math::max);entered.countDown();
  try{if(!hold.await(8,TimeUnit.SECONDS))throw new java.io.IOException("synthetic deadline");if(fail)throw new java.io.IOException("synthetic failure");}
  catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.IOException("synthetic interrupt");}
  finally{active.decrementAndGet();done.incrementAndGet();}
 }
}
''',
'Gi/A.java': r'''package Gi;public final class A {}''',
'Gi/D.java': r'''package Gi;public final class D {}''',
'Gi/f.java': r'''package Gi;public interface f {void done(D response);void failed(Throwable failure);}''',
'Gi/n.java': r'''
package Gi;
import java.util.*;import java.util.concurrent.*;
public final class n {
 public final ThreadPoolExecutor a=new ThreadPoolExecutor(5,5,30,TimeUnit.SECONDS,new LinkedBlockingQueue<Runnable>(),r->{Thread t=new Thread(r,"synthetic-http");t.setDaemon(true);return t;});
 public final ArrayDeque<Object> b=new ArrayDeque<>(),c=new ArrayDeque<>(),d=new ArrayDeque<>();
 public n(){}
 public void enqueue(Ki.e.a job){a.execute(()->{try{de.robv.android.xposed.XposedBridge.invoke(Ki.e.a.class.getMethod("run"),job);}catch(Throwable failure){throw new AssertionError(failure);}});}
}
''',
'Gi/y.java': r'''
package Gi;
import java.util.*;
public class y {
 public final n a;public final Object connectionPool,cookies,authenticator,eventListener,tls;
 public final List<Object> interceptors;public final int timeout;public volatile boolean copyFails;
 public y(){this(new a());}
 public y(a b){a=b.a;connectionPool=b.connectionPool;cookies=b.cookies;authenticator=b.authenticator;eventListener=b.eventListener;tls=b.tls;interceptors=b.interceptors;timeout=b.timeout;}
 public a c(){if(copyFails)throw new IllegalStateException("synthetic copy failure");a b=new a();b.a=a;b.connectionPool=connectionPool;b.cookies=cookies;b.authenticator=authenticator;b.eventListener=eventListener;b.tls=tls;b.interceptors=interceptors;b.timeout=timeout;return b;}
 public Ki.e a(A request){return new Ki.e(this,request);}
 // Deliberately equal-but-distinct clients test the production identity cache.
 public boolean equals(Object other){return other instanceof y;}public int hashCode(){return 1;}
 public static final class a {
  public n a=new n();public Object connectionPool=new Object(),cookies=new Object(),authenticator=new Object(),eventListener=new Object(),tls=new Object();
  public List<Object> interceptors=new ArrayList<>();public int timeout=4321;public a(){}
 }
}
''',
'Ki/e.java': r'''
package Ki;
public final class e {
 public final Gi.y client;public final Gi.A request;public boolean rejectEnqueue;
 public e(Gi.y c,Gi.A r){client=c;request=r;}
 public Gi.D g()throws java.io.IOException{fixture.Server.work();return new Gi.D();}
 public Gi.D f()throws java.io.IOException{return g();}
 public void W(Gi.f callback){if(rejectEnqueue)throw new IllegalStateException("synthetic enqueue rejection");client.a.enqueue(new a(this,callback));}
 public static final class a implements Runnable {
  public final e c;private final Gi.f callback;
  public a(e c,Gi.f callback){this.c=c;this.callback=callback;}
  public void run(){try{Gi.D response=c.g();if(callback!=null)callback.done(response);}catch(Throwable failure){if(callback!=null)callback.failed(failure);}}
 }
}
''',
}

legacy = r'''
package cn.cxits.amenhancer;
import java.util.concurrent.*;
public final class HttpFixtureMain {
 public static void main(String[]args)throws Throwable {
  Gi.y client=new Gi.y();fixture.Server.reset(5);
  try{
   for(int i=0;i<32;i++)client.a(new Gi.A()).W(null);
   if(!fixture.Server.entered.await(3,TimeUnit.SECONDS))throw new AssertionError("baseline failed to start five calls");
   Thread.sleep(100);int peak=fixture.Server.peak.get();System.out.println("LEGACY_SHARED_ACTUAL_RUNNING="+peak);
   if(peak<16)throw new AssertionError("32 queued metadata requests require >=16 truly running; shared dispatcher actually runs "+peak);
  }finally{fixture.Server.hold.countDown();}
 }
}
'''

current = r'''
package cn.cxits.amenhancer;
import android.os.Bundle;import de.robv.android.xposed.*;import java.lang.reflect.*;import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;
public final class HttpFixtureMain {
 static int checks;static final Method factory,enqueue,execute;
 static {try{factory=Gi.y.class.getMethod("a",Gi.A.class);enqueue=Ki.e.class.getMethod("W",Gi.f.class);execute=Ki.e.class.getMethod("f");}catch(Exception e){throw new ExceptionInInitializerError(e);}}
 static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 static Bundle counters(){return ContentLanguageHttpConcurrency.diagnostics();}
 static long n(String key){return counters().getLong(key);}
 static void waitFor(java.util.function.BooleanSupplier condition,String reason)throws Exception{
  long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);check(condition.getAsBoolean(),reason);
 }
 static Ki.e make(Gi.y original,boolean module)throws Throwable{
  XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.thisObject=original;p.args=new Object[]{new Gi.A()};
  if(module)ContentLanguageHttpClientPool.route(p,factory);
  Ki.e result=(Ki.e)(p.getResult()==null?XposedBridge.invokeOriginalMethod(factory,original,p.args):p.getResult());
  if(module)ContentLanguageHttpConcurrency.mark(result);return result;
 }
 static void send(Ki.e call,Gi.f callback)throws Throwable{XposedBridge.invoke(enqueue,call,callback);}
 static void scopes(){
  String id="12345678-1234-1234-1234-123456789abc";
  check(ContentLanguageHttpClientPool.moduleScope(id,true,false,false,false),"registered UUID is eligible");
  check(!ContentLanguageHttpClientPool.moduleScope(id,false,false,false,false),"unregistered UUID is excluded");
  check(!ContentLanguageHttpClientPool.moduleScope(id,true,true,false,false),"AUTO is excluded");
  check(!ContentLanguageHttpClientPool.moduleScope(id,true,false,true,false),"editorial is excluded");
  check(!ContentLanguageHttpClientPool.moduleScope(id,true,false,false,true),"closed scope is excluded");
  check(!ContentLanguageHttpClientPool.moduleScope("policy:"+id,true,false,false,false),"policy prefix is excluded");
  check(!ContentLanguageHttpClientPool.moduleScope("editorial:"+id,true,false,false,false),"native editorial prefix is excluded");
 }
 static void sharedQueue()throws Throwable{
  Gi.y original=new Gi.y();long start=n("started"),done=n("completed");fixture.Server.reset(5);
  try{
   for(int i=0;i<12;i++){Ki.e call=original.a(new Gi.A());ContentLanguageHttpConcurrency.mark(call);send(call,null);}
   check(fixture.Server.entered.await(3,TimeUnit.SECONDS),"shared fixture starts five actual workers");
   check(n("active")==5&&n("started")==start+5&&n("queued")==7,"observer separates five running scoped calls from seven queued ones");
   check(fixture.Server.peak.get()==5,"shared five-worker regression is observed independently of newCall count");
  }finally{fixture.Server.hold.countDown();}
  waitFor(()->n("completed")==done+12&&n("active")==0,"shared queued work releases all observations");
 }
 static void pooled()throws Throwable{
  Gi.y original=new Gi.y();Object dispatcher=original.a;Set<Object> copies=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
  List<Ki.e> calls=new ArrayList<>();long started=n("started"),done=n("completed"),created=n("created");
  fixture.Server.reset(32);
  try{
   for(int i=0;i<32;i++){
    Ki.e call=make(original,true);calls.add(call);copies.add(call.client);
    check(call.client!=original&&call.client.a!=original.a,"module copy has an independent dispatcher");
    check(call.client.connectionPool==original.connectionPool&&call.client.cookies==original.cookies&&call.client.authenticator==original.authenticator
      &&call.client.eventListener==original.eventListener&&call.client.tls==original.tls&&call.client.interceptors==original.interceptors&&call.client.timeout==original.timeout,"copy preserves the existing client configuration");
   }
   check(copies.size()==16,"exactly sixteen copies are reused for one base identity");
   check(n("created")==created+32&&n("active")==0&&n("started")==started,"newCall results are not running HTTP");
   ContentLanguageHttpConcurrency.mark(calls.get(0));check(n("created")==created+32,"duplicate mark does not duplicate ownership");
   for(Ki.e call:calls)send(call,null);
   check(fixture.Server.entered.await(4,TimeUnit.SECONDS),"all 32 isolated metadata calls actually execute");
   check(fixture.Server.peak.get()>=32,"legacy shared-five bottleneck is removed");
   check(n("active")==32&&n("peak")>=32&&n("started")==started+32,"observer counts actual dispatcher workers, not queued calls");
   System.out.println("ISOLATED_ACTUAL_RUNNING="+fixture.Server.peak.get());
  }finally{fixture.Server.hold.countDown();}
  waitFor(()->n("completed")==done+32&&n("active")==0,"all async completions are observed");
  check(original.a==dispatcher&&original.a.a.getCorePoolSize()==5,"host original dispatcher remains unchanged");
  check(ContentLanguageHttpClientPool.diagnostics().getInt("clientPools")==1,"one bounded pool for one base");
 }
 static void nativeUnchanged()throws Throwable{
  Gi.y original=new Gi.y();long start=n("started"),created=n("created");fixture.Server.reset(5);
  try{
   for(int i=0;i<12;i++){Ki.e call=make(original,false);check(call.client==original,"unscoped call keeps original client");send(call,null);}
   check(fixture.Server.entered.await(3,TimeUnit.SECONDS),"unscoped native requests use their own dispatcher");
   check(fixture.Server.peak.get()==5,"native dispatcher still runs at its original five");
   check(n("started")==start&&n("created")==created,"unscoped requests never enter module statistics");
  }finally{fixture.Server.hold.countDown();}
  waitFor(()->fixture.Server.done.get()==12,"unscoped calls finish normally");
 }
 static void syncAndDuplicate()throws Throwable{
  Gi.y original=new Gi.y();Ki.e call=make(original,true);long start=n("started"),done=n("completed"),sync=n("syncStarted");
  fixture.Server.reset(1);fixture.Server.hold.countDown();XposedBridge.afterCopies=2;
  try{XposedBridge.invoke(execute,call);}finally{XposedBridge.afterCopies=1;}
  check(n("started")==start+1&&n("completed")==done+1&&n("syncStarted")==sync+1&&n("active")==0,"sync return and duplicate after hook finish exactly once");
  call=make(original,true);fixture.Server.fail=true;start=n("started");done=n("completed");
  try{XposedBridge.invoke(execute,call);throw new AssertionError("synthetic exception missing");}catch(java.io.IOException expected){}
  check(n("started")==start+1&&n("completed")==done+1&&n("active")==0,"sync exception withdraws active state");fixture.Server.fail=false;
  call=make(original,true);call.rejectEnqueue=true;long pre=n("preRunFailed");start=n("started");
  try{send(call,null);throw new AssertionError("synthetic enqueue exception missing");}catch(IllegalStateException expected){}
  check(n("started")==start&&n("preRunFailed")==pre+1&&n("queued")==0,"rejected enqueue never becomes running");
 }
 static void callbackLifetime()throws Throwable{
  Gi.y original=new Gi.y();Ki.e call=make(original,true);CountDownLatch callbackEntered=new CountDownLatch(1),callbackReturn=new CountDownLatch(1);long done=n("completed");
  fixture.Server.reset(1);fixture.Server.hold.countDown();
  send(call,new Gi.f(){public void done(Gi.D response){callbackEntered.countDown();try{callbackReturn.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}}public void failed(Throwable f){callbackEntered.countDown();}});
  try{check(callbackEntered.await(3,TimeUnit.SECONDS),"response callback began");check(n("active")==1&&n("completed")==done,"async running includes callback response processing");}
  finally{callbackReturn.countDown();}
  waitFor(()->n("active")==0&&n("completed")==done+1,"async callback return terminates the observation");
 }
 static void failureAndIdentity()throws Throwable{
  Gi.y bad=new Gi.y();bad.copyFails=true;long failures=ContentLanguageHttpClientPool.diagnostics().getLong("routeFailures");
  Ki.e call=make(bad,true);check(call.client==bad,"copy failure falls back to original call factory");
  check(ContentLanguageHttpClientPool.diagnostics().getLong("routeFailures")==failures+1,"copy failure is explicit");
  fixture.Server.reset(1);fixture.Server.hold.countDown();XposedBridge.invoke(execute,call);
  for(int i=0;i<6;i++){Gi.y original=new Gi.y();Ki.e copy=make(original,true);check(copy.client.connectionPool==original.connectionPool,"equal-but-distinct bases never share another client's credentials/configuration");}
  check(ContentLanguageHttpClientPool.diagnostics().getInt("clientPools")<=4,"base-client cache is bounded");
 }
 public static void main(String[]args)throws Throwable{
  ContentLanguageHttpConcurrency.install(HttpFixtureMain.class.getClassLoader());ContentLanguageHttpClientPool.install(HttpFixtureMain.class.getClassLoader());
  check(counters().getBoolean("ready"),"audited execution ABI is installed");check(ContentLanguageHttpClientPool.diagnostics().getBoolean("supported"),"audited clone ABI is supported");
  scopes();sharedQueue();pooled();nativeUnchanged();syncAndDuplicate();callbackLifetime();failureAndIdentity();
  check(n("hookErrors")==0&&n("active")==0,"observations finish without hook faults or leaked active calls");
  System.out.println("HTTP_CONCURRENCY_CHECKS_PASSED="+checks+"; synthetic five-worker contracts, no device acceptance");
 }
}
'''
fixtures['cn/cxits/amenhancer/HttpFixtureMain.java'] = legacy if args.legacy_shared else current
with tempfile.TemporaryDirectory(prefix='am-http-concurrency-fixtures-') as temporary:
    folder = Path(temporary)
    files = []
    for name, content in fixtures.items():
        target = folder / 'src' / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding='utf-8')
        files.append(str(target))
    if not args.legacy_shared:
        files.extend(str(production / name) for name in ('ContentLanguageHttpConcurrency.java', 'ContentLanguageHttpClientPool.java'))
    classes = folder / 'classes'
    classes.mkdir()
    compiler = [javac] if Path(javac).is_file() else [java, '-m', 'jdk.compiler/com.sun.tools.javac.Main']
    subprocess.run([*compiler, '--release', '8', '-encoding', 'UTF-8', '-d', str(classes), *files], check=True)
    subprocess.run([java, '-cp', str(classes), 'cn.cxits.amenhancer.HttpFixtureMain'], check=True, timeout=45)
