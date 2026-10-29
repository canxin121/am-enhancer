#!/usr/bin/env python3
"""Exercise the actual module hooks with synthetic host/Android contracts.

No Apple code is included, no HTTP occurs, and no LSPosed or Android is started.
The tiny fixture assembler simulates only the audited synchronous construction
boundary so cancellation and marker removal are executable callback regressions.
"""
from pathlib import Path
import argparse
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument("--hooks", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageRequestHooks.java")
parser.add_argument("--policy", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageRequestPolicy.java")
parser.add_argument("--source-policy", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageSourcePolicy.java")
parser.add_argument("--tests", default="tests/ContentLanguageRequestTests.java")
parser.add_argument("--build-dir", default="build/content-request-fixtures")
args = parser.parse_args()
root = Path(args.build_dir)
src = root / "src"
classes = root / "classes"
classes.mkdir(parents=True, exist_ok=True)

fixtures = {
"android/os/Bundle.java": r'''
package android.os;
import java.util.*;
public final class Bundle {
    private final Map<String,Object> values = new HashMap<>();
    public Bundle getBundle(String key) { return (Bundle) values.get(key); }
    public String getString(String key, String fallback) { Object value=values.get(key); return value instanceof String?(String)value:fallback; }
    public long getLong(String key, long fallback) { Object value=values.get(key); return value instanceof Long?(Long)value:fallback; }
    public void putBundle(String key, Bundle value) { values.put(key,value); }
    public void putString(String key, String value) { values.put(key,value); }
    public void putBoolean(String key, boolean value) { values.put(key,value); }
    public void putLong(String key, long value) { values.put(key,value); }
}
''',
"de/robv/android/xposed/XC_MethodHook.java": r'''
package de.robv.android.xposed;
import java.util.*;
public class XC_MethodHook {
    protected void beforeHookedMethod(MethodHookParam param) throws Throwable { }
    protected void afterHookedMethod(MethodHookParam param) throws Throwable { }
    public static final class MethodHookParam {
        public Object thisObject;
        public Object[] args;
        Object result;
        Throwable failure;
        boolean returnEarly;
        final Map<String,Object> extras = new HashMap<>();
        public Object getResult() { return result; }
        public void setResult(Object value) { result=value; failure=null; returnEarly=true; }
        public boolean hasThrowable() { return failure!=null; }
        public Throwable getThrowable() { return failure; }
        public void setThrowable(Throwable value) { failure=value; returnEarly=true; }
        public void setObjectExtra(String key, Object value) { extras.put(key,value); }
        public Object getObjectExtra(String key) { return extras.get(key); }
    }
}
''',
"de/robv/android/xposed/XposedBridge.java": r'''
package de.robv.android.xposed;
import java.lang.reflect.*;
import java.util.*;
public final class XposedBridge {
    public static final Map<Method,XC_MethodHook> hooks=new HashMap<>();
    public static Object hookMethod(Member member, XC_MethodHook hook) {
        if (hooks.put((Method)member,hook)!=null) throw new AssertionError("duplicate hook");
        return hook;
    }
    public static Object read(Object owner,String name) throws Exception { return invoke(owner.getClass().getMethod(name),owner); }
    public static Object invoke(Method method,Object owner,Object...args) throws Exception {
        XC_MethodHook hook=hooks.get(method);
        XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam(); p.thisObject=owner;p.args=args;
        try {
            if(hook!=null)hook.beforeHookedMethod(p);
            if(!p.returnEarly) {
                try{p.result=method.invoke(owner,p.args);}
                catch(InvocationTargetException e){p.failure=e.getCause();}
            }
            if(hook!=null)hook.afterHookedMethod(p);
            if(p.failure!=null)throw p.failure;
            return p.result;
        } catch(Exception e){throw e;} catch(Error e){throw e;} catch(Throwable e){throw new RuntimeException(e);}
    }
}
''',
"cn/cxits/amenhancer/HostRuntime.java": r'''
package cn.cxits.amenhancer;
final class HostRuntime { static void log(String label,String message) { } }
''',
"cn/cxits/amenhancer/BuildStamp.java": r'''
package cn.cxits.amenhancer;
final class BuildStamp { static final String ID="synthetic-callback-fixture"; }
''',
"cn/cxits/amenhancer/ContentLanguageRuntime.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageRuntime { static boolean audited=true; static boolean isAuditedHost(){return audited;} }
''',
"cn/cxits/amenhancer/ContentLanguagePreferences.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguagePreferences { static String safe(String tag){return tag==null?"":tag;} }
''',
"Ag/c.java": r'''package Ag; public interface c { }''',
"Di/e.java": r'''package Di; public final class e { }''',
"zi/C.java": r'''package zi; public class C { }''',
"zi/u.java": r'''
package zi;
public final class u { private final String value;public u(String value){this.value=value;}public String toString(){return value;} }
''',
"zi/A.java": r'''
package zi;
public final class A { public final u a;public final String b;public final C d;public A(String url,String method,C body){a=new u(url);b=method;d=body;} }
''',
"zi/y.java": r'''
package zi;
public final class y {
    public static A last;public static int calls;
    public Di.e a(A request){last=request;calls++;return new Di.e();}
}
''',
"u8/k.java": r'''
package u8;
import java.net.URLEncoder;
import java.util.*;
import de.robv.android.xposed.XposedBridge;
public final class k {
    public final String a="https://amp-api.music.apple.com/";
    public final zi.y b=new zi.y();
    public static Runnable beforeNewCall;
    public static String replacedUrl;
    public Object a(String path,String method,boolean full,LinkedHashMap headers,Map query,zi.C body,Ag.c continuation)throws Exception{
        String url=full?path:a+path;
        if(query!=null)for(Object raw:query.entrySet()){
            Map.Entry entry=(Map.Entry)raw;
            url+=(url.indexOf('?')<0?"?":"&")+URLEncoder.encode((String)entry.getKey(),"UTF-8")+"="+URLEncoder.encode((String)entry.getValue(),"UTF-8");
        }
        Runnable action=beforeNewCall;beforeNewCall=null;if(action!=null)action.run();
        String replacement=replacedUrl;replacedUrl=null;if(replacement!=null)url=replacement;
        return XposedBridge.invoke(zi.y.class.getMethod("a",zi.A.class),b,new zi.A(url,method,body));
    }
}
''',
"com/apple/android/music/mediaapi/models/MediaEntity.java": r'''
package com.apple.android.music.mediaapi.models;
public class MediaEntity {
    public String id,type,href;
    public String getId(){return id;}public String getType(){return type;}public String getHref(){return href;}
}
''',
"com/apple/android/music/mediaapi/models/Song.java": r'''
package com.apple.android.music.mediaapi.models;
public final class Song extends MediaEntity {public Song(String value){id=value;type="songs";} }
''',
"com/apple/android/music/mediaapi/repository/cmd/MediaApiQueryCmd.java": r'''
package com.apple.android.music.mediaapi.repository.cmd;
import java.util.*;
import com.apple.android.music.mediaapi.models.MediaEntity;
public final class MediaApiQueryCmd {
    public Map<String,String> params=new LinkedHashMap<>();public String path,url;public MediaEntity entity;public boolean failPath;
    public Map<String,String> getUrlQueryParams(){return params;}
    public MediaEntity getMediaEntity(){return entity;}
    public String getPath(){if(failPath)throw new IllegalStateException("synthetic path failure");return path;}public String getUrl(){return url;}
}
''',
"cn/cxits/amenhancer/ContentLanguageRequestHookFixtureTests.java": r'''
package cn.cxits.amenhancer;
import android.os.Bundle;
import com.apple.android.music.mediaapi.models.Song;
import com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
public final class ContentLanguageRequestHookFixtureTests {
    static int checks;static long revision;static final String MARKER="__am_content_language_scope";
    static final String PATH="/v1/catalog/us/songs/101";
    static final String URL="https://amp-api.music.apple.com"+PATH;
    static final u8.k assembler=new u8.k();
    static void equal(Object a,Object b,String why){checks++;if(!Objects.equals(a,b))throw new AssertionError(why+" expected="+a+" actual="+b);}
    static void check(boolean value,String why){equal(true,value,why);}
    static Map<String,String> map(String...pairs){Map<String,String>m=new LinkedHashMap<>();for(int i=0;i<pairs.length;i+=2)m.put(pairs[i],pairs[i+1]);return m;}
    static void selected(String language){Bundle state=new Bundle(),b=new Bundle();b.putString("catalogLanguage",language);b.putLong("revision",++revision);state.putBundle("contentLanguages",b);ContentLanguageRequestHooks.onConfig(state);}
    static void capability(String storefront,String...supported){check(ContentLanguageRequestHooks.publishCapabilities(ContentLanguageRequestHooks.capabilityEpoch(),storefront,Arrays.asList(supported),System.currentTimeMillis()),"fresh official capability fixture published");}
    static Object call(String url,String method,Map<?,?>params,zi.C body)throws Exception{
        Method m=u8.k.class.getMethod("a",String.class,String.class,boolean.class,LinkedHashMap.class,Map.class,zi.C.class,Ag.c.class);
        return XposedBridge.invoke(m,assembler,url,method,true,new LinkedHashMap<String,String>(),params,body,null);
    }
    static String language()throws Exception{
        String query=new URI(zi.y.last.a.toString()).getRawQuery();String value="";int count=0;
        if(query!=null)for(String part:query.split("&")){int at=part.indexOf('=');String key=URLDecoder.decode(at<0?part:part.substring(0,at),"UTF-8");
            check(!MARKER.equals(key),"internal marker never reaches client");
            if("l".equals(key)){value=URLDecoder.decode(at<0?"":part.substring(at+1),"UTF-8");count++;}}
        equal(1,count,"one language at client construction");return value;
    }
    static void blocked(String url,String method,Map<?,?>params,zi.C body)throws Exception{
        int before=zi.y.calls;boolean failed=false;
        try{call(url,method,params,body);}catch(Exception expected){failed=true;}
        check(failed,"unsafe/cancelled scoped request fails closed");equal(before,zi.y.calls,"no client creation after rejection");
    }
    @SuppressWarnings("unchecked")
    public static void main(String[]args)throws Exception{
        ContentLanguageRequestHooks.install(ContentLanguageRequestHookFixtureTests.class.getClassLoader());
        selected("zh-Hans");
        MediaApiQueryCmd beforeCapability=new MediaApiQueryCmd();beforeCapability.entity=new Song("101");beforeCapability.params.put("l","en-US");
        Map<String,String> noCapability=(Map<String,String>)XposedBridge.read(beforeCapability,"getUrlQueryParams");
        check(!noCapability.containsKey(MARKER),"unknown storefront capability leaves first ordinary command unchanged");
        capability("us","zh-Hans","ja","en-US");
        equal(noCapability,XposedBridge.read(beforeCapability,"getUrlQueryParams"),"late capabilities cannot change an existing original cache key");
        MediaApiQueryCmd missingId=new MediaApiQueryCmd();missingId.entity=new Song("");
        Map<String,String> missingIdRead=(Map<String,String>)XposedBridge.read(missingId,"getUrlQueryParams");
        missingId.entity.id="101";
        equal(missingIdRead,XposedBridge.read(missingId,"getUrlQueryParams"),"ID populated after first read stays original");
        check(!missingIdRead.containsKey(MARKER),"missing identity never captures a future localized scope");
        MediaApiQueryCmd failedClassification=new MediaApiQueryCmd();failedClassification.entity=new Song("101");failedClassification.failPath=true;
        Map<String,String> failedRead=(Map<String,String>)XposedBridge.read(failedClassification,"getUrlQueryParams");
        failedClassification.failPath=false;
        equal(failedRead,XposedBridge.read(failedClassification,"getUrlQueryParams"),"classification exception freezes AUTO before later recovery");
        MediaApiQueryCmd first=new MediaApiQueryCmd();first.entity=new Song("101");
        Map<String,String> captured=(Map<String,String>)XposedBridge.read(first,"getUrlQueryParams");
        equal("zh-Hans",captured.get("l"),"first cache lookup captures language");
        check(captured.containsKey(MARKER),"cache command carries stable final-boundary correlation");
        selected("ja-JP");
        Map<String,String> reread=(Map<String,String>)XposedBridge.read(first,"getUrlQueryParams");
        equal(captured,reread,"old command namespace remains frozen after preference switch");
        equal(0,first.params.size(),"host command backing map unmodified");
        Map<String,String> lower=new LinkedHashMap<>(captured);lower.put("l","en-US");
        call(URL+"?l=de-DE&%6c=es-ES","GET",lower,null);
        equal("zh-Hans",language(),"final chosen language comes from same command as cache namespace");
        MediaApiQueryCmd second=new MediaApiQueryCmd();second.entity=new Song("101");
        Map<String,String> newer=(Map<String,String>)XposedBridge.read(second,"getUrlQueryParams");
        equal("ja",newer.get("l"),"new command uses the supported negotiated language");
        check(!captured.get(MARKER).equals(newer.get(MARKER)),"distinct language policies have distinct correlation");
        equal("policy:"+ContentLanguageRequestHooks.capabilityEpoch()+":"+revision+":us:ja",newer.get(MARKER),"cache token binds capability epoch policy revision storefront and negotiated tag");
        Map<String,String> normalLower=new LinkedHashMap<>(newer);normalLower.put("l","en-US");
        call(URL,"GET",normalLower,null);equal("ja",language(),"ordinary final request agrees with negotiated cache namespace");
        blocked("https://amp-api.music.apple.com/v1/catalog/jp/songs/101","GET",newer,null);
        MediaApiQueryCmd unknownRegion=new MediaApiQueryCmd();unknownRegion.path="/v1/catalog/jp/songs/101";
        Map<String,String> unknownRegionRead=(Map<String,String>)XposedBridge.read(unknownRegion,"getUrlQueryParams");
        check(!unknownRegionRead.containsKey(MARKER),"explicit storefront cannot borrow another storefront capability");
        capability("jp","ja","en-US");
        equal(unknownRegionRead,XposedBridge.read(unknownRegion,"getUrlQueryParams"),"first unknown explicit storefront remains AUTO after publication");
        MediaApiQueryCmd japan=new MediaApiQueryCmd();japan.path="/v1/catalog/jp/songs/101";
        Map<String,String> japanRead=(Map<String,String>)XposedBridge.read(japan,"getUrlQueryParams");
        equal("ja",japanRead.get("l"),"Japan ja-JP preference negotiates to officially supported ja");
        check(!newer.get(MARKER).equals(japanRead.get(MARKER)),"same negotiated language is separated by storefront");
        selected("zh-Hans");MediaApiQueryCmd unsupportedLanguage=new MediaApiQueryCmd();unsupportedLanguage.entity=new Song("101");
        check(!((Map)XposedBridge.read(unsupportedLanguage,"getUrlQueryParams")).containsKey(MARKER),"unsupported language on current storefront leaves ordinary command unchanged");
        capability("us","zh-Hans","ja","en-US");
        call(URL,"GET",map("l","en-US"),null);
        equal("en-US",language(),"unmarked direct request is not localized without cache isolation");

        selected("");MediaApiQueryCmd automatic=new MediaApiQueryCmd();automatic.entity=new Song("101");automatic.params.put("l","en-US");
        Map<String,String> auto=(Map<String,String>)XposedBridge.read(automatic,"getUrlQueryParams");
        selected("zh-Hans");
        equal(auto,XposedBridge.read(automatic,"getUrlQueryParams"),"auto command stays frozen when preference enabled later");
        call(URL,"GET",auto,null);equal("en-US",language(),"auto sentinel preserves original language");

        ContentLanguageRequestHooks.Scope scope=ContentLanguageRequestHooks.begin("ja-JP",PATH);
        Map<String,String> scoped=scope.parameters(map("l","de-DE"));scoped.put("l","en-US");
        AtomicReference<Object> threaded=new AtomicReference<>();
        Thread callback=new Thread(()->{try{threaded.set(call(URL,"GET",scoped,null));}catch(Throwable failure){threaded.set(failure);}});
        callback.start();callback.join();
        check(threaded.get() instanceof Di.e,"scoped assembly crosses launch thread successfully");
        equal("ja-JP",language(),"nonce selection survives thread switch and lower overwrite");
        check(scope.finalObserved(),"actual fixture newCall callback observed language");
        scope.close();blocked(URL,"GET",scoped,null);
        MediaApiQueryCmd stale=new MediaApiQueryCmd();stale.entity=new Song("101");stale.params=new LinkedHashMap<>(scoped);
        int staleBefore=zi.y.calls;boolean staleFailed=false;
        try { Map<String,String> staleRead=(Map<String,String>)XposedBridge.read(stale,"getUrlQueryParams");call(URL,"GET",staleRead,null); }
        catch(Exception expected){staleFailed=true;}
        check(staleFailed,"cancelled scoped command cannot be resurrected by namespace fallback");
        equal(staleBefore,zi.y.calls,"cancelled command does not reach client");

        ContentLanguageRequestHooks.Scope wrong=ContentLanguageRequestHooks.begin("ja-JP",PATH);
        blocked("https://amp-api.music.apple.com/v1/catalog/us/songs/202","GET",wrong.parameters(null),null);
        blocked(URL,"POST",wrong.parameters(null),null);
        blocked(URL,"GET",wrong.parameters(null),new zi.C());
        blocked("not a valid URL","GET",wrong.parameters(null),null);
        wrong.close();

        blocked(URL+"?__am_content_language_scope=opaque","GET",map("l","en-US"),null);
        blocked(URL+"?%5f_am_content_language_scope=opaque","GET",map("l","en-US"),null);
        blocked(URL,"GET",map(MARKER,"expired-or-foreign","l","en-US"),null);
        int bypassBefore=zi.y.calls;boolean bypassFailed=false;
        try { XposedBridge.invoke(zi.y.class.getMethod("a",zi.A.class),assembler.b,new zi.A(URL+"?"+MARKER+"=bypass","GET",null)); }
        catch(Exception expected){bypassFailed=true;}
        check(bypassFailed,"marker cannot bypass assembler through direct client call");
        equal(bypassBefore,zi.y.calls,"direct marker leak blocked at client boundary");
        ContentLanguageRequestHooks.Scope race=ContentLanguageRequestHooks.begin("ja-JP",PATH);
        Map<String,String> raceParams=race.parameters(null);u8.k.beforeNewCall=race::close;
        blocked(URL,"GET",raceParams,null);
        equal(false,race.finalObserved(),"cancel at client boundary cannot record success");
        ContentLanguageRequestHooks.Scope changed=ContentLanguageRequestHooks.begin("ja-JP",PATH);
        u8.k.replacedUrl=URL+"?l=en-US";
        blocked(URL,"GET",changed.parameters(null),null);
        equal(false,changed.finalObserved(),"unexpected post-policy language cannot reach frozen cache namespace");
        changed.close();
        Field ready=ContentLanguageRequestHooks.class.getDeclaredField("finalReady");ready.setAccessible(true);ready.setBoolean(null,false);
        MediaApiQueryCmd unsupported=new MediaApiQueryCmd();unsupported.entity=new Song("101");
        Map<String,String> unsupportedRead=(Map<String,String>)XposedBridge.read(unsupported,"getUrlQueryParams");
        check(!unsupportedRead.containsKey(MARKER),"namespace must not expose a marker without installed final boundary");
        ready.setBoolean(null,true);
        equal(unsupportedRead,XposedBridge.read(unsupported,"getUrlQueryParams"),"a command first read before final installation keeps the same cache key after readiness");
        ContentLanguageRuntime.audited=false;
        MediaApiQueryCmd initializing=new MediaApiQueryCmd();initializing.entity=new Song("101");initializing.params.put("l","en-US");
        Map<String,String> beforeAudit=(Map<String,String>)XposedBridge.read(initializing,"getUrlQueryParams");
        ContentLanguageRuntime.audited=true;
        equal(beforeAudit,XposedBridge.read(initializing,"getUrlQueryParams"),"host audit becoming ready cannot change an in-flight command cache key");
        call(URL,"GET",beforeAudit,null);equal("en-US",language(),"startup command retains original final language");
        MediaApiQueryCmd afterAudit=new MediaApiQueryCmd();afterAudit.entity=new Song("101");
        check(((Map)XposedBridge.read(afterAudit,"getUrlQueryParams")).containsKey(MARKER),"new commands use the ready language namespace");
        long oldEpoch=ContentLanguageRequestHooks.capabilityEpoch();
        ContentLanguageRequestHooks.invalidateCapabilities();
        check(ContentLanguageRequestHooks.capabilityEpoch()>oldEpoch,"account boundary advances capability generation");
        check(!ContentLanguageRequestHooks.publishCapabilities(oldEpoch,"us",Arrays.asList("zh-Hans"),System.currentTimeMillis()),"late capability result cannot republish old account scope");
        blocked(URL,"GET",captured,null);
        boolean staleCommand=false;try{XposedBridge.read(first,"getUrlQueryParams");}catch(Exception expected){staleCommand=true;}
        check(staleCommand,"old localized command is rejected instead of moving into original cache namespace");
        MediaApiQueryCmd afterAccount=new MediaApiQueryCmd();afterAccount.entity=new Song("101");
        Map<String,String> accountOriginal=(Map<String,String>)XposedBridge.read(afterAccount,"getUrlQueryParams");
        check(!accountOriginal.containsKey(MARKER),"new account has no inherited capability");
        check(!ContentLanguageRequestHooks.publishCapabilities(ContentLanguageRequestHooks.capabilityEpoch(),"us",Arrays.asList("zh-Hans"),System.currentTimeMillis()-600001L),"expired capability cannot enable ordinary request");
        capability("us","zh-Hans","ja","en-US");
        equal(accountOriginal,XposedBridge.read(afterAccount,"getUrlQueryParams"),"new account pre-capability command remains original");
        MediaApiQueryCmd accountReady=new MediaApiQueryCmd();accountReady.entity=new Song("101");
        Map<String,String> accountLocalized=(Map<String,String>)XposedBridge.read(accountReady,"getUrlQueryParams");
        check(accountLocalized.containsKey(MARKER),"new account uses fresh capability only for new commands");
        u8.k.beforeNewCall=ContentLanguageRequestHooks::invalidateCapabilities;
        blocked(URL,"GET",accountLocalized,null);
        String lyricUrl="https://amp-api.music.apple.com/v1/catalog/us/songs/101/syllable-lyrics?extend=ttmlLocalizations&l%5Blyrics%5D=zh-Hans&l%5Bscript%5D=ja-Latn";
        ContentLanguageRequestHooks.Scope lyric=ContentLanguageRequestHooks.beginReadOnly(lyricUrl);
        AtomicReference<Object> rawResult=new AtomicReference<>();
        Thread rawThread=new Thread(()->{try{rawResult.set(call(lyric.requestUrl(),"GET",Collections.emptyMap(),null));}catch(Throwable e){rawResult.set(e);}});
        rawThread.start();rawThread.join();
        check(rawResult.get() instanceof Di.e,"exact lyric read scope survives coroutine launch thread switch");
        check(lyric.finalObserved(),"scoped final client observes real fixture lyric params");
        equal(lyricUrl,zi.y.last.a.toString(),"internal nonce removed while lyric query preserved");
        check(!zi.y.last.a.toString().contains(MARKER),"lyric nonce never reaches client");
        String staleRaw=lyric.requestUrl();lyric.close();blocked(staleRaw,"GET",Collections.emptyMap(),null);
        ContentLanguageRequestHooks.Scope raw=ContentLanguageRequestHooks.beginReadOnly(lyricUrl);
        blocked(raw.requestUrl().replace("zh-Hans","en-US"),"GET",Collections.emptyMap(),null);
        blocked(raw.requestUrl()+"&l%5Blyrics%5D=en-US","GET",Collections.emptyMap(),null);
        blocked(raw.requestUrl(),"POST",Collections.emptyMap(),null);
        blocked(raw.requestUrl(),"GET",Collections.emptyMap(),new zi.C());
        blocked(raw.requestUrl(),"GET",map("l","en-US"),null);
        blocked(raw.requestUrl().replace("amp-api.music.apple.com","example.invalid"),"GET",Collections.emptyMap(),null);
        u8.k.replacedUrl=lyricUrl.replace("zh-Hans","en-US");blocked(raw.requestUrl(),"GET",Collections.emptyMap(),null);
        check(!raw.finalObserved(),"changed downstream lyric target cannot count observed");
        raw.close();
        ContentLanguageRequestHooks.Scope cloud=ContentLanguageRequestHooks.beginReadOnly("https://amp-api.music.apple.com/v1/me/library/songs?include=catalog&limit=100&offset=100");
        call(cloud.requestUrl(),"GET",Collections.emptyMap(),null);check(cloud.finalObserved(),"read-only library pagination uses its exact client boundary");
        ContentLanguageRequestHooks.invalidateCapabilities();check(!cloud.finalObserved(),"account invalidation withdraws raw read scope");
        boolean rejectedWrite=false;try{ContentLanguageRequestHooks.beginReadOnly("https://amp-api.music.apple.com/v1/me/library");}catch(IllegalArgumentException expected){rejectedWrite=true;}
        check(rejectedWrite,"read scope cannot authorize library mutation path");
        boolean rejectedAuth=false;try{ContentLanguageRequestHooks.beginReadOnly("https://amp-api.music.apple.com/v1/me/account");}catch(IllegalArgumentException expected){rejectedAuth=true;}
        check(rejectedAuth,"read scope cannot authorize account endpoint");
        System.out.println(checks+" synthetic assembler/newCall callback assertions passed; no Apple implementation, HTTP, Android or LSPosed execution");
    }
}
''',
}
# Compile the real bounded/privacy-filtered logger instead of a diagnostic stub.
fixtures["cn/cxits/amenhancer/ContentLanguageTrace.java"] = Path("app/src/main/java/cn/cxits/amenhancer/ContentLanguageTrace.java").read_text(encoding="utf-8")

files = []
for name, content in fixtures.items():
    path = src / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    files.append(str(path))
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes), args.policy, args.source_policy, args.hooks, args.tests, *files], check=True)
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageRequestTests", "--scopes"], check=True)
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageRequestHookFixtureTests"], check=True)
