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
    public void putInt(String key, int value) { values.put(key,value); }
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
"cn/cxits/amenhancer/ContentLanguageEditorialRecovery.java": r'''package cn.cxits.amenhancer; final class ContentLanguageEditorialRecovery {static void install(ClassLoader loader,java.util.function.BooleanSupplier enabled){}}''',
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
final class ContentLanguagePreferences {
    static String safe(String tag){return tag==null?"":tag;}
    static String safeEditorialStorefront(String value){if(value==null)return "";String sf=value.toLowerCase(java.util.Locale.ROOT);
        return java.util.Arrays.asList("","cn","tw","hk","us","jp","kr","gb","fr","de","tr","ca","au","sg","th","es","it","br","in").contains(sf)?sf:"";}
}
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
    public static String replacedUrl;public static LinkedHashMap observedHeaders;
    public Object a(String path,String method,boolean full,LinkedHashMap headers,Map query,zi.C body,Ag.c continuation)throws Exception{
        observedHeaders=headers;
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
"com/apple/android/music/mediaapi/models/Recommendation.java": r'''
package com.apple.android.music.mediaapi.models;
public final class Recommendation extends MediaEntity {public Recommendation(String value){id=value;type="personal-recommendation";}}
''',
"com/apple/android/music/mediaapi/repository/cmd/MediaApiQueryCmd.java": r'''
package com.apple.android.music.mediaapi.repository.cmd;
import java.util.*;
import com.apple.android.music.mediaapi.models.MediaEntity;
import com.apple.android.music.mediaapi.repository.MediaApiRepository.GroupType;
public final class MediaApiQueryCmd {
    public Map<String,String> params=new LinkedHashMap<>();public String path,url;public MediaEntity entity;public boolean failPath;
    public GroupType groupType;public String groupingId;
    public GroupType getGroupType(){return groupType;}public String getGroupingId(){return groupingId;}
    public Map<String,String> getUrlQueryParams(){return params;}
    public MediaEntity getMediaEntity(){return entity;}
    public String getPath(){if(failPath)throw new IllegalStateException("synthetic path failure");return path;}public String getUrl(){return url;}
}
''',
"kotlin/coroutines/Continuation.java": r'''
package kotlin.coroutines;
public interface Continuation { }
''',
"com/apple/android/music/mediaapi/repository/MediaApiRepository.java": r'''
package com.apple.android.music.mediaapi.repository;
public final class MediaApiRepository {
 public enum GroupType { EDITORIAL_GROUPING, EDITORIAL_GROUPING_BY_ID, APPLE_CURATOR_ID, ROOM_ID, FROM_PATH }
}
''',
"com/apple/android/music/mediaapi/repository/MediaApiRepositoryImpl.java": r'''
package com.apple.android.music.mediaapi.repository;
import java.util.*;
import java.lang.reflect.Method;
import kotlin.coroutines.Continuation;
import com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd;
import de.robv.android.xposed.XposedBridge;
/** Independent fixture for the audited separate-map entry, not the host implementation. */
public final class MediaApiRepositoryImpl {
 public static final LinkedHashMap<String,String> headers=new LinkedHashMap<>();
 public static Map<String,String> received;private final u8.k assembler=new u8.k();
 static {headers.put("Authorization","fixture-auth");headers.put("X-Dsid","fixture-account");}
 public Object getGroupResponse(MediaApiQueryCmd command,Map<String,String> parameters,Continuation continuation)throws Exception {
  received=new LinkedHashMap<>(parameters);
  String path;
  switch(command.groupType){
   case EDITORIAL_GROUPING:path="/v1/editorial/tr/groupings?name="+command.groupingId;break;
   case EDITORIAL_GROUPING_BY_ID:path="/v1/editorial/tr/groupings/"+command.groupingId;break;
   case ROOM_ID:path="/v1/editorial/tr/rooms/"+command.groupingId;break;
   case APPLE_CURATOR_ID:path="/v1/catalog/tr/apple-curators/"+command.groupingId;break;
   default:path=command.groupingId;
  }
  Method method=u8.k.class.getMethod("a",String.class,String.class,boolean.class,LinkedHashMap.class,Map.class,zi.C.class,Ag.c.class);
  return XposedBridge.invoke(method,assembler,"https://amp-api.music.apple.com"+path,"GET",true,headers,parameters,null,null);
 }
}
''',
"cn/cxits/amenhancer/ContentLanguageRequestHookFixtureTests.java": r'''
package cn.cxits.amenhancer;
import android.os.Bundle;
import com.apple.android.music.mediaapi.models.Song;
import com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd;
import com.apple.android.music.mediaapi.repository.MediaApiRepository.GroupType;
import com.apple.android.music.mediaapi.repository.MediaApiRepositoryImpl;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
public final class ContentLanguageRequestHookFixtureTests {
    static int checks;static long revision;static String selectedStorefront="";static final String MARKER="__am_content_language_scope";
    static final String PATH="/v1/catalog/us/songs/101";
    static final String URL="https://amp-api.music.apple.com"+PATH;
    static final u8.k assembler=new u8.k();
    static void equal(Object a,Object b,String why){checks++;if(!Objects.equals(a,b))throw new AssertionError(why+" expected="+a+" actual="+b);}
    static void check(boolean value,String why){equal(true,value,why);}
    static Map<String,String> map(String...pairs){Map<String,String>m=new LinkedHashMap<>();for(int i=0;i<pairs.length;i+=2)m.put(pairs[i],pairs[i+1]);return m;}
    static void selected(String language){Bundle state=new Bundle(),b=new Bundle();b.putString("catalogLanguage",language);b.putString("editorialStorefront",selectedStorefront);b.putLong("revision",++revision);state.putBundle("contentLanguages",b);ContentLanguageRequestHooks.onConfig(state);}
    static void selected(String language,String storefront){selectedStorefront=storefront;selected(language);}
    static void editorialCapability(String account,String target,String fallback,String...supported)throws Exception{
        Method publish=ContentLanguageRequestHooks.class.getDeclaredMethod("publishEditorialCapabilities",long.class,String.class,String.class,String.class,Collection.class,String.class,long.class);
        publish.setAccessible(true);
        equal(true,publish.invoke(null,ContentLanguageRequestHooks.capabilityEpoch(),"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",account,target,Arrays.asList(supported),fallback,System.currentTimeMillis()),"verified account-bound editorial capability published");
    }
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
    static void editorialPaths()throws Exception{
        ContentLanguageRequestHooks.invalidateCapabilities();capability("us","zh-Hans","ja","en-US");
        editorialCapability("us","us","en-US","zh-Hans","ja","en-US");
        String base="https://amp-api.music.apple.com";
        String[] paths={"/v1/editorial/us/groupings", "/v1/editorial/us/groupings/pg.example", "/v1/editorial/us/rooms/room.example",
            "/v1/editorial/us/multirooms/mr.example", "/v1/editorial/us/multiplex/mx.example", "/v1/editorial/us/editorial-items"};
        selected("zh-Hans","");
        for(String path:paths){
            for(String target:Arrays.asList(path,base+path)){
                MediaApiQueryCmd command=new MediaApiQueryCmd();command.path=target;
                command.params.putAll(map("platform","android","l","en-US"));
                Map<String,String> wire=(Map<String,String>)XposedBridge.read(command,"getUrlQueryParams");
                check(wire==command.params,"follow-account editorial command retains its own language and cache key");
                call(base+path+"?offset=25","GET",wire,null);
                equal(path,new URI(zi.y.last.a.toString()).getRawPath(),"follow-account editorial route stays intact");
                equal("en-US",language(),"selected display language does not enter the host's editorial request");
            }
        }
        MediaApiQueryCmd turkey=new MediaApiQueryCmd();turkey.path="/v1/editorial/tr/groupings";
        equal("/v1/editorial/{storefront}/groupings",ContentLanguageTrace.path(base+turkey.path+"?name=private"),"editorial trace removes query");
        equal("/v1/editorial/{storefront}/rooms/{resource}",ContentLanguageTrace.path(base+"/v1/editorial/us/rooms/private-id"),"editorial trace removes resource identity");
        equal("unknown",ContentLanguageTrace.path(base+"/v1/editorial/us/groupings/radio/play"),"unverified editorial suffix stays unknown");
        Method traceField=ContentLanguageTrace.class.getDeclaredMethod("field",String.class,String.class);traceField.setAccessible(true);
        equal("/v1/editorial/{storefront}/rooms/{resource}",traceField.invoke(null,"path","/v1/editorial/{storefront}/rooms/{resource}"),"editorial template survives bounded diagnostic allowlist");
        equal("redacted",traceField.invoke(null,"path","/v1/editorial/us/rooms/private-id"),"raw editorial identity cannot pass diagnostic allowlist");
        ContentLanguageRequestHooks.invalidateCapabilities();capability("us","zh-Hans","ja","en-US");selected("zh-Hans","");
        editorialCapability("us","us","en-US","zh-Hans","ja","en-US");
    }
    @SuppressWarnings("unchecked")
    static void editorialRegions()throws Exception{
        ContentLanguageRequestHooks.invalidateCapabilities();capability("tr","tr-TR","en-GB");
        editorialCapability("tr","tr","tr-TR","tr-TR","en-GB");
        selected("en-GB","cn");
        String base="https://amp-api.music.apple.com",path="/v1/editorial/tr/groupings";
        MediaApiQueryCmd beforeReady=new MediaApiQueryCmd();beforeReady.path=path;beforeReady.params.put("name","browse");
        Map<String,String> noCapability=(Map<String,String>)XposedBridge.read(beforeReady,"getUrlQueryParams");
        check(!noCapability.containsKey(MARKER),"region without verified target capability remains unchanged");
        editorialCapability("tr","cn","zh-Hans-CN","zh-Hans-CN","en-GB");
        equal(noCapability,XposedBridge.read(beforeReady,"getUrlQueryParams"),"late target capability cannot change a previous cache key");
        MediaApiQueryCmd command=new MediaApiQueryCmd();command.path=path;command.params.put("name","browse");command.params.put("tabs","subscriber");
        Map<String,String> captured=(Map<String,String>)XposedBridge.read(command,"getUrlQueryParams");
        equal("zh-Hans-CN",captured.get("l"),"selected region uses its official default independently of content preference");
        selected("ja-JP","cn");
        MediaApiQueryCmd sameRegion=new MediaApiQueryCmd();sameRegion.path=path;sameRegion.params.putAll(command.params);
        equal(captured,XposedBridge.read(sameRegion,"getUrlQueryParams"),"changing display language does not change the regional cache key");
        check(captured.get(MARKER).contains(":tr:cn:zh-Hans-CN"),"frozen feed cache key separates original region display region and language");
        check(captured.get(MARKER).contains("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),"frozen cache key includes verified salted account and library namespace");
        Map<String,String> lower=new LinkedHashMap<>(captured);lower.put("l","tr-TR");
        call(base+path+"?offset=25","GET",lower,null);
        equal("/v1/editorial/cn/groupings",new URI(zi.y.last.a.toString()).getRawPath(),"explicit display region changes only the audited editorial route");
        equal("zh-Hans-CN",language(),"final Chinese regional feed language matches frozen cache selection");
        check(zi.y.last.a.toString().contains("tabs=subscriber")&&zi.y.last.a.toString().contains("offset=25"),"host subscription tab and pagination are preserved");
        equal(map("name","browse","tabs","subscriber"),command.params,"original command region identity and map stay unchanged");
        blocked(base+"/v1/catalog/tr/songs/101","GET",captured,null);
        blocked(base+"/v1/editorial/us/groupings","GET",captured,null);
        blocked(base+path,"POST",captured,null);
        blocked(base+path,"GET",captured,new zi.C());
        selected("zh-Hans","jp");editorialCapability("tr","jp","ja","ja","en-US");
        equal(captured,XposedBridge.read(command,"getUrlQueryParams"),"region switch cannot move in-flight cache reads and writes to the new region");
        call(base+path,"GET",captured,null);equal("/v1/editorial/cn/groupings",new URI(zi.y.last.a.toString()).getRawPath(),"in-flight request stays bound to its original display selection");
        MediaApiQueryCmd changed=new MediaApiQueryCmd();changed.path=path;
        Map<String,String> japan=(Map<String,String>)XposedBridge.read(changed,"getUrlQueryParams");
        equal("ja",japan.get("l"),"unavailable requested language uses selected region official default");
        check(captured.hashCode()!=japan.hashCode(),"different display region uses different example host cache hash");
        call(base+path,"GET",japan,null);equal("/v1/editorial/jp/groupings",new URI(zi.y.last.a.toString()).getRawPath(),"new command uses new selected display region");
        selected("","cn");MediaApiQueryCmd regionOnly=new MediaApiQueryCmd();regionOnly.path=path;
        Map<String,String> defaultLanguage=(Map<String,String>)XposedBridge.read(regionOnly,"getUrlQueryParams");
        equal("zh-Hans-CN",defaultLanguage.get("l"),"region-only preference uses officially declared default language");
        call(base+path,"GET",defaultLanguage,null);equal("/v1/editorial/cn/groupings",new URI(zi.y.last.a.toString()).getRawPath(),"region-only choice remains effective with original catalog language");
        MediaApiQueryCmd ordinary=new MediaApiQueryCmd();ordinary.path="/v1/catalog/tr/songs/101";
        check(!((Map<?,?>)XposedBridge.read(ordinary,"getUrlQueryParams")).containsKey(MARKER),"display region alone never alters catalog requests");
        selected("en-GB","cn");MediaApiQueryCmd catalog=new MediaApiQueryCmd();catalog.path=ordinary.path;
        Map<String,String> catalogParams=(Map<String,String>)XposedBridge.read(catalog,"getUrlQueryParams");
        call(base+catalog.path,"GET",catalogParams,null);equal(catalog.path,new URI(zi.y.last.a.toString()).getRawPath(),"ordinary catalog path retains account storefront under region choice");
        selected("zh-Hans","");MediaApiQueryCmd follow=new MediaApiQueryCmd();follow.path=path;
        check(!((Map<?,?>)XposedBridge.read(follow,"getUrlQueryParams")).containsKey(MARKER),"follow-account default does not infer China from Chinese language");
        ContentLanguageRequestHooks.invalidateCapabilities();blocked(base+path,"GET",captured,null);
        capability("us","zh-Hans","ja","en-US");editorialCapability("us","us","en-US","zh-Hans","ja","en-US");selected("zh-Hans","");
    }
    static Object groupCall(MediaApiQueryCmd command,Map<String,String> params)throws Exception{
        Method method=MediaApiRepositoryImpl.class.getDeclaredMethod("getGroupResponse",MediaApiQueryCmd.class,Map.class,kotlin.coroutines.Continuation.class);
        return XposedBridge.invoke(method,new MediaApiRepositoryImpl(),command,params,null);
    }
    static MediaApiQueryCmd group(GroupType type,String id){MediaApiQueryCmd result=new MediaApiQueryCmd();result.groupType=type;result.groupingId=id;return result;}
    static void editorialGroups()throws Exception{
        ContentLanguageRequestHooks.invalidateCapabilities();capability("tr","tr-TR","en-GB");
        editorialCapability("tr","cn","zh-Hans-CN","zh-Hans-CN");selected("zh-Hans","cn");
        Field profile=ContentLanguageRequestHooks.class.getDeclaredField("editorialProfileReady");profile.setAccessible(true);
        profile.setBoolean(null,false);
        MediaApiQueryCmd unsupported=group(GroupType.EDITORIAL_GROUPING,"radio");
        groupCall(unsupported,map("l","tr-TR"));equal("/v1/editorial/tr/groupings",new URI(zi.y.last.a.toString()).getRawPath(),"unverified group profile leaves host request untouched");
        // Fixtures execute the verified boundary contract; no Apple DEX is loaded here.
        profile.setBoolean(null,true);
        groupCall(unsupported,map("l","tr-TR"));check(!MediaApiRepositoryImpl.received.containsKey(MARKER),"late profile readiness cannot change a previously frozen group selection");
        MediaApiQueryCmd discover=group(GroupType.EDITORIAL_GROUPING,"music");
        Map<String,String> discoverOriginal=map("l","en-GB","platform","android");
        groupCall(discover,discoverOriginal);
        equal("/v1/editorial/cn/groupings",new URI(zi.y.last.a.toString()).getRawPath(),"actual modern New music grouping reaches selected display region");
        equal("zh-Hans-CN",language(),"actual modern New music grouping reaches selected official language");
        check(zi.y.last.a.toString().contains("name=music"),"modern New curated grouping name remains unchanged");
        equal(map("l","en-GB","platform","android"),discoverOriginal,"modern New caller map remains unchanged");
        equal("music",discover.groupingId,"modern New command identity remains unchanged");
        check(u8.k.observedHeaders==MediaApiRepositoryImpl.headers,"modern New original authorization header object retained");
        equal(map("Authorization","fixture-auth","X-Dsid","fixture-account"),MediaApiRepositoryImpl.headers,"modern New original authorization bytes retained");
        for(String unknown:Arrays.asList("Music","music-personalized","recommendations","home","new")){
            groupCall(group(GroupType.EDITORIAL_GROUPING,unknown),discoverOriginal);
            equal("/v1/editorial/tr/groupings",new URI(zi.y.last.a.toString()).getRawPath(),"unverified grouping stays in original region");
            check(!MediaApiRepositoryImpl.received.containsKey(MARKER),"unverified grouping does not inherit modern New regional scope");
        }
        MediaApiQueryCmd radio=group(GroupType.EDITORIAL_GROUPING,"radio");Map<String,String> original=map("l","tr-TR","platform","android","tabs","subscriber");
        groupCall(radio,original);
        equal("/v1/editorial/cn/groupings",new URI(zi.y.last.a.toString()).getRawPath(),"radio separate-map entry reaches chosen display region without reading cache getter");
        equal("zh-Hans-CN",language(),"radio separate-map entry reaches chosen official language");
        equal(map("l","tr-TR","platform","android","tabs","subscriber"),original,"radio caller map unchanged");
        equal("radio",radio.groupingId,"radio command identity unchanged");
        check(u8.k.observedHeaders==MediaApiRepositoryImpl.headers,"original authorization header object retained");
        equal(map("Authorization","fixture-auth","X-Dsid","fixture-account"),MediaApiRepositoryImpl.headers,"original authorization header bytes retained");
        check(MediaApiRepositoryImpl.received.containsKey(MARKER),"radio separate map carries final-boundary correlation before wire");
        for(MediaApiQueryCmd command:Arrays.asList(group(GroupType.EDITORIAL_GROUPING,"browse"),group(GroupType.EDITORIAL_GROUPING_BY_ID,"pg.example"),group(GroupType.ROOM_ID,"room.example"))){
            groupCall(command,original);check(new URI(zi.y.last.a.toString()).getRawPath().startsWith("/v1/editorial/cn/"),"audited editorial group route uses chosen region");
        }
        groupCall(group(GroupType.APPLE_CURATOR_ID,"123"),original);
        equal("/v1/catalog/tr/apple-curators/123",new URI(zi.y.last.a.toString()).getRawPath(),"curator group does not inherit editorial regional scope");
        groupCall(group(GroupType.FROM_PATH,"/v1/editorial/tr/rooms/room.example?offset=25"),original);
        equal("/v1/editorial/cn/rooms/room.example",new URI(zi.y.last.a.toString()).getRawPath(),"audited PathRoom separate-map dispatch reaches selected editorial storefront");
        equal("zh-Hans-CN",language(),"PathRoom request reaches selected official language");
        check(zi.y.last.a.toString().contains("offset=25"),"PathRoom pagination parameters remain unchanged");
        groupCall(group(GroupType.FROM_PATH,"/v1/editorial/cn/rooms/room.example?offset=50"),original);
        equal("/v1/editorial/cn/rooms/room.example",new URI(zi.y.last.a.toString()).getRawPath(),"PathRoom explicit display-storefront href does not borrow account source storefront");
        check(zi.y.last.a.toString().contains("offset=50"),"explicit display href retains its next page offset");
        Method editorialGroup=ContentLanguageRequestHooks.class.getDeclaredMethod("editorialGroup",String.class,String.class);editorialGroup.setAccessible(true);
        for(String excluded:Arrays.asList("/v1/catalog/tr/stations/ra.example","/v1/me/recommendations","/v1/editorial/tr/rooms/room.example/play",
                "https://example.invalid/v1/editorial/tr/rooms/room.example","/v1/editorial/tr/rooms/room.example?__am_content_language_scope=foreign"))
            check(!(Boolean)editorialGroup.invoke(null,"FROM_PATH",excluded),"non-editorial, foreign and marked paths cannot enter PathRoom scope");
        groupCall(group(GroupType.EDITORIAL_GROUPING,"recommendations"),original);
        check(!MediaApiRepositoryImpl.received.containsKey(MARKER),"personalized or unknown grouping name is not a permitted regional feed");
        radio.groupingId="browse";int calls=zi.y.calls;boolean rejected=false;
        try{groupCall(radio,original);}catch(Exception expected){rejected=true;}
        check(rejected&&calls==zi.y.calls,"changed in-flight group identity is rejected before wire");radio.groupingId="radio";
        ContentLanguageRequestHooks.invalidateCapabilities();calls=zi.y.calls;rejected=false;
        try{groupCall(radio,original);}catch(Exception expected){rejected=true;}
        check(rejected&&calls==zi.y.calls,"account invalidation withdraws existing group request scope");
        capability("us","zh-Hans","ja","en-US");editorialCapability("us","us","en-US","zh-Hans","ja","en-US");selected("zh-Hans","");
    }
    @SuppressWarnings("unchecked")
    static void hostLists()throws Exception {
        ContentLanguageRequestHooks.invalidateCapabilities();capability("tr","tr-TR","en-GB");
        editorialCapability("tr","cn","zh-Hans-CN","zh-Hans-CN");
        for(String language:Arrays.asList("zh-Hans","ja-JP","")){
            selected(language,"cn");
            for(String path:Arrays.asList("/v1/catalog/tr/search","/v1/catalog/tr/songs/101",
                "/v1/catalog/tr/albums/101/tracks","/v1/catalog/tr/playlists/pl.abc/tracks",
                "/v1/me/library/songs","/v1/me/recommendations","/v1/me/recommendations/modules")){
                MediaApiQueryCmd command=new MediaApiQueryCmd();command.path=path;
                command.params.putAll(map("l","en-GB","offset","25","platform","android"));
                Map<String,String> params=(Map<String,String>)XposedBridge.read(command,"getUrlQueryParams");
                check(params==command.params,"host list retains the original cache parameters: "+path);
                call("https://amp-api.music.apple.com"+path,"GET",params,null);
                equal(path,new URI(zi.y.last.a.toString()).getRawPath(),"host list keeps original path");
                equal("en-GB",language(),"host list keeps original language");
                check(zi.y.last.a.toString().contains("offset=25"),"host list keeps its pagination");
            }
            MediaApiQueryCmd song=new MediaApiQueryCmd();song.entity=new Song("101");
            MediaApiQueryCmd home=new MediaApiQueryCmd();
            home.entity=new com.apple.android.music.mediaapi.models.Recommendation(null);
            home.params.putAll(map("name","listen-now","l","en-GB","with","library,friendsMix"));
            check(XposedBridge.read(song,"getUrlQueryParams")==song.params,"ID-only songs retain original parameters");
            check(XposedBridge.read(home,"getUrlQueryParams")==home.params,"ID-only Home recommendations retain original parameters");
        }
    }
    @SuppressWarnings("unchecked")
    public static void main(String[]args)throws Exception{
        ContentLanguageRequestHooks.install(ContentLanguageRequestHookFixtureTests.class.getClassLoader());
        hostLists();
        editorialPaths();
        editorialRegions();
        editorialGroups();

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
        MediaApiQueryCmd feed=new MediaApiQueryCmd();feed.path="/v1/editorial/us/groupings";
        String feedUrl="https://amp-api.music.apple.com"+feed.path;
        selected("zh-Hans","cn");editorialCapability("us","cn","zh-Hans-CN","zh-Hans-CN");
        Field ready=ContentLanguageRequestHooks.class.getDeclaredField("finalReady");ready.setAccessible(true);
        ready.setBoolean(null,false);
        MediaApiQueryCmd unsupported=new MediaApiQueryCmd();unsupported.path=feed.path;
        Map<String,String> unsupportedRead=(Map<String,String>)XposedBridge.read(unsupported,"getUrlQueryParams");
        check(!unsupportedRead.containsKey(MARKER),"regional namespace requires the verified final boundary");
        ready.setBoolean(null,true);
        equal(unsupportedRead,XposedBridge.read(unsupported,"getUrlQueryParams"),"a regional read before final installation keeps its cache key");
        ContentLanguageRuntime.audited=false;
        MediaApiQueryCmd initializing=new MediaApiQueryCmd();initializing.path=feed.path;initializing.params.put("l","en-US");
        Map<String,String> beforeAudit=(Map<String,String>)XposedBridge.read(initializing,"getUrlQueryParams");
        ContentLanguageRuntime.audited=true;
        equal(beforeAudit,XposedBridge.read(initializing,"getUrlQueryParams"),"audit readiness preserves in-flight regional cache key");
        call(feedUrl,"GET",beforeAudit,null);equal("en-US",language(),"startup command retains the original final language");
        Map<String,String> captured=(Map<String,String>)XposedBridge.read(feed,"getUrlQueryParams");
        check(captured.containsKey(MARKER),"new regional commands use the ready namespace");
        long oldEpoch=ContentLanguageRequestHooks.capabilityEpoch();
        ContentLanguageRequestHooks.invalidateCapabilities();
        check(ContentLanguageRequestHooks.capabilityEpoch()>oldEpoch,"account boundary advances capability generation");
        check(!ContentLanguageRequestHooks.publishCapabilities(oldEpoch,"us",Arrays.asList("zh-Hans"),System.currentTimeMillis()),"late capability result cannot republish old account scope");
        blocked(feedUrl,"GET",captured,null);
        boolean staleCommand=false;try{XposedBridge.read(feed,"getUrlQueryParams");}catch(Exception expected){staleCommand=true;}
        check(staleCommand,"old regional command is rejected instead of moving into original cache namespace");
        MediaApiQueryCmd afterAccount=new MediaApiQueryCmd();afterAccount.path=feed.path;
        Map<String,String> accountOriginal=(Map<String,String>)XposedBridge.read(afterAccount,"getUrlQueryParams");
        check(!accountOriginal.containsKey(MARKER),"new account has no inherited capability");
        check(!ContentLanguageRequestHooks.publishCapabilities(ContentLanguageRequestHooks.capabilityEpoch(),"us",Arrays.asList("zh-Hans"),System.currentTimeMillis()-600001L),"expired capability cannot confirm the source storefront");
        capability("us","zh-Hans","ja","en-US");editorialCapability("us","cn","zh-Hans-CN","zh-Hans-CN");
        equal(accountOriginal,XposedBridge.read(afterAccount,"getUrlQueryParams"),"new account pre-capability command remains original");
        MediaApiQueryCmd accountReady=new MediaApiQueryCmd();accountReady.path=feed.path;
        Map<String,String> accountRegional=(Map<String,String>)XposedBridge.read(accountReady,"getUrlQueryParams");
        check(accountRegional.containsKey(MARKER),"new account uses fresh capability only for new regional commands");
        u8.k.beforeNewCall=ContentLanguageRequestHooks::invalidateCapabilities;
        blocked(feedUrl,"GET",accountRegional,null);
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
# Supply the normal Xposed original-factory API to this synthetic hook host.
# The unknown 6.5.2 execution profile still fails optional 6.5.3 setup closed.
for fixture_file in files:
    fixture_path = Path(fixture_file)
    if fixture_path.name != "XposedBridge.java":
        continue
    fixture_text = fixture_path.read_text(encoding="utf-8")
    if "invokeOriginalMethod(" not in fixture_text:
        end = fixture_text.rfind("}")
        assert end >= 0, "Synthetic XposedBridge class is missing"
        factory_api = """
public static Object invokeOriginalMethod(java.lang.reflect.Member member,Object owner,Object[] args)throws Throwable {
    try { return ((java.lang.reflect.Method)member).invoke(owner,args); }
    catch(java.lang.reflect.InvocationTargetException failure) { throw failure.getCause(); }
}
"""
        fixture_path.write_text(fixture_text[:end] + factory_api + fixture_text[end:], encoding="utf-8")
http_source = Path(__file__).resolve().parents[1] / "app/src/main/java/cn/cxits/amenhancer"
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes), args.policy, args.source_policy, args.hooks, args.tests,
    str(http_source / "ContentLanguageHttpConcurrency.java"), str(http_source / "ContentLanguageHttpClientPool.java"), *files], check=True)
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageRequestTests", "--scopes"], check=True)
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageRequestHookFixtureTests"], check=True)
