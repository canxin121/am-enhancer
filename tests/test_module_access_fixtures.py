#!/usr/bin/env python3
"""ModuleAccess permission and cold-start recovery regressions; synthetic Android only."""
from pathlib import Path
import argparse
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument('--implementation', default='app/src/main/java/cn/cxits/amenhancer/ModuleAccess.java')
parser.add_argument('--build-dir', default='build/module-access-fixtures')
args = parser.parse_args()
root = Path(args.build_dir)
src, classes = root / 'src', root / 'classes'
classes.mkdir(parents=True, exist_ok=True)
fixtures = {
    'android/net/Uri.java': '''package android.net; public final class Uri { private final String value; private Uri(String v){value=v;} public static Uri parse(String v){return new Uri(v);} public boolean equals(Object o){return o instanceof Uri && value.equals(((Uri)o).value);} public int hashCode(){return value.hashCode();} }''',
    'android/os/Bundle.java': 'package android.os; public class Bundle {}',
    'android/os/SystemClock.java': 'package android.os; public final class SystemClock { public static volatile long now=1000; public static long elapsedRealtime(){return now;} }',
    'android/util/Log.java': '''package android.util; public final class Log { public static final java.util.List<String> messages=new java.util.concurrent.CopyOnWriteArrayList<>(); public static int i(String t,String s){messages.add(s);return 0;}public static int w(String t,String s){messages.add(s);return 0;} }''',
    'android/content/Context.java': 'package android.content; public abstract class Context { public static final java.util.List<Intent> sent=new java.util.concurrent.CopyOnWriteArrayList<>();public abstract String getPackageName(); public abstract ContentResolver getContentResolver();public void sendBroadcast(Intent i){sent.add(i);} }',
    'android/content/ContentProviderClient.java': 'package android.content; public class ContentProviderClient {}',
    'android/content/ContentResolver.java': '''package android.content; public abstract class ContentResolver { public android.os.Bundle call(android.net.Uri u,String m,String a,android.os.Bundle b){return new android.os.Bundle();} public ContentProviderClient acquireUnstableContentProviderClient(android.net.Uri u){return new ContentProviderClient();} public abstract java.util.List<UriPermission> getPersistedUriPermissions(); public abstract void takePersistableUriPermission(android.net.Uri u,int flags); }''',
    'android/content/UriPermission.java': '''package android.content; public final class UriPermission { private final android.net.Uri uri; private final boolean read; public UriPermission(android.net.Uri u,boolean r){uri=u;read=r;} public android.net.Uri getUri(){return uri;} public boolean isReadPermission(){return read;} }''',
    'android/content/Intent.java': '''package android.content; public class Intent { public static final int FLAG_GRANT_READ_URI_PERMISSION=1,FLAG_RECEIVER_FOREGROUND=0x10000000;public final String action;public ComponentName component;public int flags; public Intent(String a){action=a;} public Intent setComponent(ComponentName c){component=c;return this;}public Intent addFlags(int f){flags|=f;return this;} }''',
    'android/content/ComponentName.java': 'package android.content; public class ComponentName {public final String pkg,cls; public ComponentName(String p,String c){pkg=p;cls=c;} }',
    'android/content/ActivityNotFoundException.java': 'package android.content; public class ActivityNotFoundException extends RuntimeException {}',
    'android/app/Activity.java': '''package android.app; public abstract class Activity extends android.content.Context { public boolean isFinishing(){return false;} public boolean isDestroyed(){return false;} public void startActivityForResult(android.content.Intent i,int request){} }''',
    'cn/cxits/amenhancer/HostApp.java': 'package cn.cxits.amenhancer; final class HostApp { static final String PACKAGE="com.apple.android.music"; }',
    'cn/cxits/amenhancer/HostBootstrapActivity.java': 'package cn.cxits.amenhancer; final class HostBootstrapActivity { static final String ACTION="cn.cxits.amenhancer.CONNECT_HOST"; }',
    'cn/cxits/amenhancer/ConfigProvider.java': '''package cn.cxits.amenhancer; final class ConfigProvider { static final String AUTH="cn.cxits.amenhancer.config"; static final android.net.Uri URI=android.net.Uri.parse("content://"+AUTH+"/control"); }''',
    'cn/cxits/amenhancer/ModuleAccessFixtureTests.java': r'''
package cn.cxits.amenhancer;
import android.content.*;import android.net.Uri;import android.os.SystemClock;
import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;
public final class ModuleAccessFixtureTests {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static long successes(){return android.util.Log.messages.stream().filter(s->s.startsWith("HOST_ACCESS_PERSISTED:")).count();}
    static final class Resolver extends ContentResolver {
        final List<UriPermission> permissions=new CopyOnWriteArrayList<>();
        final AtomicInteger calls=new AtomicInteger(),active=new AtomicInteger(),peak=new AtomicInteger();
        volatile boolean offered=true,record=true,unknownAuthority;volatile CountDownLatch entered,release;
        public android.os.Bundle call(Uri uri,String method,String arg,android.os.Bundle data){
            if(unknownAuthority)throw new IllegalArgumentException("Unknown authority "+ConfigProvider.AUTH);
            return new android.os.Bundle();
        }
        public List<UriPermission> getPersistedUriPermissions(){return new ArrayList<>(permissions);}
        public void takePersistableUriPermission(Uri uri,int flags){
            check(ConfigProvider.URI.equals(uri)&&flags==Intent.FLAG_GRANT_READ_URI_PERMISSION,"only exact control read grant may be taken");
            calls.incrementAndGet();int n=active.incrementAndGet();peak.accumulateAndGet(n,Math::max);
            try {if(entered!=null)entered.countDown();if(release!=null)check(release.await(5,TimeUnit.SECONDS),"grant attempt timed out");
                if(!offered)throw new SecurityException("No persistent grant offered");
                if(record)permissions.add(new UriPermission(ConfigProvider.URI,true));
            }catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}finally{active.decrementAndGet();}
        }
    }
    static Context context(Resolver resolver){return new Context(){public String getPackageName(){return HostApp.PACKAGE;}public ContentResolver getContentResolver(){return resolver;}};}
    public static void main(String[] args)throws Exception {
        Resolver resolver=new Resolver();Context context=context(resolver);
        switch(args[0]) {
        case "cold_start":
            Context.sent.clear();
            ModuleAccess.requestColdAccess(context);
            check(Context.sent.size()==1,"Apple startup sends one explicit recovery request without opening settings");
            Intent sent=Context.sent.get(0);
            check(ModuleAccess.COLD_ACCESS_ACTION.equals(sent.action),"only exact fixed recovery action");
            check(sent.component!=null&&ModuleAccess.MODULE.equals(sent.component.pkg)
                    &&(ModuleAccess.MODULE+".HostAccessRecoveryReceiver").equals(sent.component.cls),
                  "recovery targets only the installed module receiver");
            check(sent.flags==Intent.FLAG_RECEIVER_FOREGROUND,
                  "cold recovery asks for prompt system dispatch rather than a deferrable background broadcast");
            for(int i=0;i<20;i++)ModuleAccess.requestColdAccess(context);
            check(Context.sent.size()==1,"rapid repeated polls do not spam exported broadcasts");
            SystemClock.now+=12001;ModuleAccess.requestColdAccess(context);
            check(Context.sent.size()==2,"bounded retry permits recovery if Android drops first broadcast");
            Context other=new Context(){public String getPackageName(){return "other.app";}
                public ContentResolver getContentResolver(){return resolver;}};
            ModuleAccess.requestColdAccess(other);
            check(Context.sent.size()==2,"unrelated host cannot trigger cold access recovery");
            break;
        case "missing_provider":
            Context.sent.clear();resolver.unknownAuthority=true;
            try{ModuleAccess.call(context,"runtimeHello",null);throw new AssertionError("hidden provider must fail");}
            catch(ModuleAccess.Unavailable expected){}
            check(Context.sent.size()==1,"unknown provider triggers silent exact-module recovery");
            try{ModuleAccess.call(context,"runtimeHello",null);throw new AssertionError("retry before grant must fail");}
            catch(ModuleAccess.Unavailable expected){}
            check(Context.sent.size()==1,"poll retries do not send an unlimited broadcast storm");
            resolver.unknownAuthority=false;
            check(ModuleAccess.call(context,"runtimeHello",null)!=null,"restored provider returns saved configuration without opening settings");
            break;
        case "sticky_failure":
            resolver.offered=false;check(ModuleAccess.call(context,"read",null)!=null,"temporary permission failure must retain working provider IPC");
            for(int i=0;i<20;i++)ModuleAccess.rememberGrant(context);
            check(resolver.calls.get()==1&&successes()==0,"failed attempt must be throttled and never reported persisted");
            resolver.offered=true;SystemClock.now+=30001;ModuleAccess.rememberGrant(context);
            check(resolver.calls.get()==2&&successes()==1,"a later valid grant must be retried after backoff");break;
        case "exact_readback":
            resolver.permissions.add(new UriPermission(Uri.parse("content://"+ConfigProvider.AUTH+"/other"),true));
            resolver.permissions.add(new UriPermission(ConfigProvider.URI,false));resolver.record=false;
            ModuleAccess.rememberGrant(context);
            check(resolver.calls.get()==1&&successes()==0,"take returning without exact persisted read permission is not confirmation");
            resolver.record=true;SystemClock.now+=30001;ModuleAccess.rememberGrant(context);
            check(resolver.calls.get()==2&&successes()==1,"exact persisted readback should confirm the retry");
            ModuleAccess.rememberGrant(context);check(resolver.calls.get()==2,"confirmed grant must not be repeatedly taken");break;
        case "concurrent_attempt":
            resolver.entered=new CountDownLatch(1);resolver.release=new CountDownLatch(1);
            AtomicReference<Throwable> failure=new AtomicReference<>();CountDownLatch followers=new CountDownLatch(12);
            Thread first=new Thread(()->{try{ModuleAccess.rememberGrant(context);}catch(Throwable e){failure.compareAndSet(null,e);}});first.start();
            try {check(resolver.entered.await(2,TimeUnit.SECONDS),"first attempt did not reach resolver");
                for(int i=0;i<12;i++)new Thread(()->{try{ModuleAccess.rememberGrant(context);}catch(Throwable e){failure.compareAndSet(null,e);}finally{followers.countDown();}}).start();
                check(followers.await(2,TimeUnit.SECONDS),"concurrent callers must return without waiting on provider I/O");
                check(resolver.calls.get()==1&&resolver.peak.get()==1,"only one permission attempt may be in flight");
            }finally{resolver.release.countDown();first.join(3000);}
            check(!first.isAlive()&&failure.get()==null&&successes()==1,"single in-flight attempt should finish and confirm");break;
        default:throw new AssertionError("Unknown fixture scenario");
        }
        System.out.println("PASS ModuleAccess "+args[0]+" (production source; synthetic Android only)");
    }
}
''',
}
for relative, body in fixtures.items():
    path = src / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(body)
subprocess.run(['javac', '--release', '8', '-d', str(classes), *map(str, src.rglob('*.java')), args.implementation], check=True)
failed = False
for case in ('sticky_failure', 'exact_readback', 'concurrent_attempt', 'cold_start', 'missing_provider'):
    result = subprocess.run(['java', '-cp', str(classes), 'cn.cxits.amenhancer.ModuleAccessFixtureTests', case], timeout=15)
    failed |= result.returncode != 0
raise SystemExit(1 if failed else 0)
