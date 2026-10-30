#!/usr/bin/env python3
"""Production HostSource + real inventory disk against synthetic host/JSON contracts.
No Apple implementation, credentials, HTTP, Android or LSPosed is executed.
"""
from pathlib import Path
import subprocess, ast
root=Path('build/content-inventory-fixtures');src=root/'src';classes=root/'classes';classes.mkdir(parents=True,exist_ok=True)
parsed=ast.parse(Path('tests/test_content_request_fixtures.py').read_text())
base=next(ast.literal_eval(n.value) for n in parsed.body if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=='fixtures' for t in n.targets))
fixtures={k:base[k] for k in ['android/os/Bundle.java','de/robv/android/xposed/XC_MethodHook.java','cn/cxits/amenhancer/HostRuntime.java']}
fixtures['android/os/Bundle.java']=fixtures['android/os/Bundle.java'].replace('public final class Bundle {','public final class Bundle { public void putInt(String key,int value){values.put(key,value);}')
fixtures.update({
'de/robv/android/xposed/XposedBridge.java':'''package de.robv.android.xposed;public class XposedBridge{public static void hookMethod(java.lang.reflect.Member m,XC_MethodHook h){}public static void hookAllConstructors(Class<?> c,XC_MethodHook h){}}''',
'cn/cxits/amenhancer/ContentLanguageRuntime.java':'''package cn.cxits.amenhancer;final class ContentLanguageRuntime {static volatile boolean current=true;static volatile long generation=1,preparation=1;static long sourcePreparationGeneration(){return preparation;}static long sourceGeneration(){return generation;}static boolean sourceGenerationCurrent(long g){return current&&g==generation;}static String libraryIncarnation(){return "fixture-library";}static void invalidateAccount(){generation++;}static void invalidateLibrary(){generation++;}}''',
'cn/cxits/amenhancer/ContentLanguageRequestHooks.java':'''package cn.cxits.amenhancer;import java.util.*;final class ContentLanguageRequestHooks {static boolean observed=true;static long epoch=1;static Scope begin(String l,String p){return new Scope(l,p);}static Scope beginReadOnly(String p){return new Scope("",p);}static void invalidateCapabilities(){epoch++;}static long capabilityEpoch(){return epoch;}static boolean publishCapabilities(long e,String s,Collection<String> t,long time){return e==epoch;}static final class Scope implements AutoCloseable {final String l,p;Scope(String l,String p){this.l=l;this.p=p;}Map<String,String> parameters(Map<String,String> orig){Map<String,String> r=new HashMap<>(orig);r.put("l",l);return r;}String requestUrl(){return p;}boolean finalObserved(){return observed;}public void close(){}}}''',
'kotlin/coroutines/Continuation.java':'''package kotlin.coroutines;public interface Continuation {Object getContext();void resumeWith(Object value);}''',
'yg/g.java':'''package yg;public final class g{public static final g a=new g();}''',
'zg/a.java':'''package zg;public enum a{COROUTINE_SUSPENDED}''',
'ug/r.java':'''package ug;public final class r{public static void b(Object o)throws Throwable{if(o instanceof Throwable)throw (Throwable)o;}}''',
'Ig/l.java':'''package Ig;public interface l {Object invoke(Object object)throws Exception;}''',
'f1/c.java':'''package f1;public final class c{public static aa.e singleton=new aa.e();}''',
'aa/e.java':'''package aa;public final class e{public com.apple.android.music.storeapi.stores.AccountStore a(){return new com.apple.android.music.storeapi.stores.AccountStore();}}''',
'com/apple/android/music/storeapi/model/Account.java':'''package com.apple.android.music.storeapi.model;public final class Account{public static long dsid=101;public static String sf="us";public long getDsid(){return dsid;}public String getStoreFront(){return sf;}}''',
'com/apple/android/music/storeapi/stores/AccountStore.java':'''package com.apple.android.music.storeapi.stores;public final class AccountStore{public boolean isLoggedIn(){return true;}public com.apple.android.music.storeapi.model.Account activeAccount(){return new com.apple.android.music.storeapi.model.Account();}}''',
's8/F.java':'''package s8;import java.util.*;public final class F{public Object N(kotlin.coroutines.Continuation c){return com.apple.android.music.storeapi.model.Account.sf;}public Object x(String path,Map params,kotlin.coroutines.Continuation c)throws Exception{return fixture.Server.readTyped(path+":"+params.get("l"));}}''',
's8/p1.java':'''package s8;public final class p1{final String url;public p1(String u,kotlin.coroutines.Continuation c,F f){url=u;}public Object invoke(Object c){return fixture.Server.read(url);}}''',
'G5/f.java':'''package G5;public final class f{public static final class a{public a(){}public void c(g.c type){if(type!=g.c.MediaTypeSong)throw new AssertionError();}public g a(){return new g();}}}''',
'G5/g.java':'''package G5;public final class g{public enum a{Downloaded,None}public enum c{MediaTypeSong}private final h range=new h();public void c(a filter){}public h h(){return range;}}''',
'G5/h.java':'''package G5;public final class h{public com.apple.android.medialibrary.javanative.medialibrary.query.params.SVQueryRange b=new com.apple.android.medialibrary.javanative.medialibrary.query.params.SVQueryRange(0,100);}''',
'com/apple/android/medialibrary/javanative/medialibrary/query/params/SVQueryRange.java':'''package com.apple.android.medialibrary.javanative.medialibrary.query.params;public final class SVQueryRange{public final int offset,limit;public SVQueryRange(int offset,int limit){this.offset=offset;this.limit=limit;}public void deallocate(){}}''',
'Wf/e.java':'''package Wf;public interface e{void accept(Object value)throws Exception;}''',
'Sf/o.java':'''package Sf;public final class o{private final Object value;public o(Object value){this.value=value;}public Disposable k(Wf.e success,Wf.e failure)throws Exception{success.accept(value);return new Disposable();}public static final class Disposable{public void f(){}}}''',
'com/apple/android/medialibrary/library/a.java':'''package com.apple.android.medialibrary.library;public final class a{public static a W(){return new a();}public boolean isReady(){return fixture.NativeInventory.ready;}public Sf.o g(G5.g query){fixture.NativeInventory.reads++;fixture.NativeInventory.lastLimit=query.h().b.limit;fixture.NativeInventory.lastOffset=query.h().b.offset;if(fixture.NativeInventory.onRead!=null){Runnable action=fixture.NativeInventory.onRead;fixture.NativeInventory.onRead=null;action.run();}return new Sf.o(new fixture.NativeInventory.Results());}}''',
'fixture/NativeInventory.java':'''package fixture;public final class NativeInventory{public static int cloud=7,downloads=8,reads,lastLimit,lastOffset;public static boolean ready=true;public static Runnable onRead;public static final class Results{private boolean released;private final int cloudVersion=cloud,downloadVersion=downloads;public boolean g(){return released;}public int getItemCount(){return 0;}public int l(){return cloudVersion;}public int k(){return downloadVersion;}public void release(){released=true;}}}''',
'org/json/JSONException.java':'''package org.json;public class JSONException extends Exception{public JSONException(String m){super(m);}}''',
'org/json/JSONObject.java':'''package org.json;import java.util.*;public class JSONObject{public static final Map<String,JSONObject> documents=new HashMap<>();final Map<String,Object> values=new LinkedHashMap<>();public JSONObject(){}public JSONObject(String s)throws JSONException{JSONObject d=documents.get(s);if(d==null)throw new JSONException("Synthetic document missing");values.putAll(d.values);}public JSONObject put(String k,Object v){values.put(k,v);return this;}public Object opt(String k){return values.get(k);}public boolean has(String k){return values.containsKey(k);}public Iterator<String> keys(){return values.keySet().iterator();}public String optString(String k){Object v=values.get(k);return v instanceof String?(String)v:"";}public String getString(String k)throws JSONException{if(!(values.get(k) instanceof String))throw new JSONException("Missing string");return (String)values.get(k);}public JSONObject optJSONObject(String k){Object v=values.get(k);return v instanceof JSONObject?(JSONObject)v:null;}public JSONObject getJSONObject(String k)throws JSONException{JSONObject v=optJSONObject(k);if(v==null)throw new JSONException("Missing object");return v;}public JSONArray optJSONArray(String k){Object v=values.get(k);return v instanceof JSONArray?(JSONArray)v:null;}public int optInt(String k,int fallback){Object v=values.get(k);return v instanceof Number?((Number)v).intValue():fallback;}}''',
'org/json/JSONArray.java':'''package org.json;import java.util.*;public class JSONArray{final List<Object> values=new ArrayList<>();public JSONArray put(Object v){values.add(v);return this;}public int length(){return values.size();}public Object get(int n)throws JSONException{if(n<0||n>=values.size())throw new JSONException("Index");return values.get(n);}public JSONObject getJSONObject(int n)throws JSONException{Object v=get(n);if(!(v instanceof JSONObject))throw new JSONException("Not object");return (JSONObject)v;}public String getString(int n)throws JSONException{return (String)get(n);}}''',
'fixture/Server.java':'''package fixture;import java.util.*;public final class Server{public static final Map<String,String> raw=new HashMap<>();public static final Map<String,Object> typed=new HashMap<>();public static int requests,typedRequests;public static Runnable onRead;public static java.util.function.Consumer<String> onTyped;public static Object readTyped(String key)throws Exception{typedRequests++;if(onTyped!=null)onTyped.accept(key);Object r=typed.get(key);if(r instanceof Exception)throw (Exception)r;if(r==null)throw new IllegalStateException("No typed fixture "+key);return r;}public static String read(String url){requests++;if(onRead!=null){Runnable r=onRead;onRead=null;r.run();}String r=raw.get(url);if(r==null)throw new IllegalStateException("No raw fixture "+url);return r;}}''',
'fixture/Response.java':'''package fixture;public final class Response{final Entity[] data;public Response(Entity...d){data=d;}public Integer getHttpStatusCode(){return 200;}public Object[] getErrors(){return new Object[0];}public Entity[] getData(){return data;}public static final class Entity{final String type,id;final Attributes attributes;public Entity(String t,String i,String n,String a,String b){type=t;id=i;attributes=new Attributes(n,a,b);}public String getType(){return type;}public String getId(){return id;}public Attributes getAttributes(){return attributes;}}public static final class Attributes{final String n,a,b;Attributes(String n,String a,String b){this.n=n;this.a=a;this.b=b;}public String getName(){return n;}public String getArtistName(){return a;}public String getAlbumName(){return b;}}}''',
'androidx/room/v.java':'''package androidx.room;public class v{}''',
'com/apple/android/music/mediaapi/cache/MediaApiCache.java':'''package com.apple.android.music.mediaapi.cache;public class MediaApiCache extends androidx.room.v{}''',
'com/apple/android/music/mediaapi/repository/MediaApiRepositoryImpl.java':'''package com.apple.android.music.mediaapi.repository;public final class MediaApiRepositoryImpl{private final com.apple.android.music.mediaapi.cache.MediaApiCache cache=new com.apple.android.music.mediaapi.cache.MediaApiCache();}''',
'com/apple/android/music/mediaapi/repository/MediaApiRepositoryHolder.java':'''package com.apple.android.music.mediaapi.repository;public final class MediaApiRepositoryHolder{public static Object instance=new MediaApiRepositoryImpl();}''',
'Gc/C.java':'''package Gc;public final class C{public static int reads;public static Object j(androidx.room.v db,boolean readOnly,boolean transaction,Ig.l callback)throws Exception{if(!readOnly||!transaction)throw new AssertionError("must use read-only snapshot transaction");reads++;return callback.invoke(new fixture.Connection());}}''',
'fixture/Connection.java':'''package fixture;import java.util.*;public final class Connection{public static String schema="eac697c005f5bee97e6bf50de12f65db";public static final List<String[]> entities=new ArrayList<>(),recommendations=new ArrayList<>();public static int pages;public Statement L0(String sql){if(!sql.startsWith("SELECT "))throw new AssertionError("write attempted");if(sql.equals("SELECT identity_hash FROM room_master_table WHERE id = 42"))return new Statement(true,null);if(sql.equals("SELECT id, type, data FROM cached_entity ORDER BY type, id LIMIT ? OFFSET ?"))return new Statement(false,entities);if(sql.equals("SELECT id, type, data FROM cached_recommendation ORDER BY type, id, parentId LIMIT ? OFFSET ?"))return new Statement(false,recommendations);throw new AssertionError("unknown query");}public static final class Statement{final boolean schemaRead;final List<String[]> rows;int cursor=-1,limit,offset;boolean closed;Statement(boolean s,List<String[]> r){schemaRead=s;rows=r;}public void z(int index,long value){if(index==1)limit=(int)value;else if(index==2)offset=(int)value;else throw new AssertionError();}public boolean J0(){if(closed)throw new AssertionError();cursor++;if(schemaRead)return cursor==0;if(limit!=100)throw new AssertionError("unbounded cache read");if(cursor==0)pages++;return cursor<limit&&offset+cursor<rows.size();}public String F0(int column){return schemaRead?schema:rows.get(offset+cursor)[column];}public boolean Q(int column){return F0(column)==null;}public void close(){closed=true;}}}''',
'cn/cxits/amenhancer/ContentLanguageInventoryFixtureTests.java':r'''
package cn.cxits.amenhancer;
import java.io.*;import java.lang.reflect.*;import java.nio.file.*;import java.util.*;import org.json.*;import fixture.*;
import cn.cxits.amenhancer.ContentLanguageCache.*;
public final class ContentLanguageInventoryFixtureTests{
 static int checks,doc;
 static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
 static void set(Class<?> c,String n,Object o,Object v)throws Exception{Field f=c.getDeclaredField(n);f.setAccessible(true);f.set(o,v);}
 static Object get(Class<?> c,String n,Object o)throws Exception{Field f=c.getDeclaredField(n);f.setAccessible(true);return f.get(o);}
 static JSONObject entity(String t,String i,String n){return new JSONObject().put("type",t).put("id",i).put("attributes",new JSONObject().put("name",n).put("artistName","Artist").put("albumName","Album"));}
 static JSONObject response(JSONArray data,String next,int total){return new JSONObject().put("data",data).put("next",next).put("meta",new JSONObject().put("total",total));}
 static String document(JSONObject object){String token="fixture-document-"+(++doc);JSONObject.documents.put(token,object);return token;}
 static void raw(String path,JSONObject object){Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl(path),document(object));}
 static JSONArray array(JSONObject...rows){JSONArray a=new JSONArray();for(JSONObject row:rows)a.put(row);return a;}
 interface Throwing{void run()throws Exception;}
 static void fails(Class<?> kind,Throwing action,String m)throws Exception{try{action.run();throw new AssertionError(m);}catch(InvocationTargetException e){check(kind.isInstance(e.getCause()),m+" "+e.getCause());}catch(Exception e){check(kind.isInstance(e),m+" "+e);}}
 static void capability(String sf,String tag,String...supported){JSONArray tags=new JSONArray();if(supported.length==0)tags.put(tag);else for(String value:supported)tags.put(value);raw("/v1/storefronts/"+sf,new JSONObject().put("data",array(new JSONObject().put("id",sf).put("type","storefronts").put("attributes",new JSONObject().put("supportedLanguageTags",tags).put("defaultLanguageTag",tag)))));}
 public static void main(String[]args)throws Exception{
  Class<?> owner=ContentLanguageHostSource.class;Object[] profiles=(Object[])get(owner,"PROFILES",null);
  set(owner,"profile",null,profiles[1]);set(owner,"api",null,new u8.E());set(owner,"accountHooksReady",null,true);
  File directory=Files.createTempDirectory("ame-inventory-fixture-").toFile();
  ContentLanguageHostSource source=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  raw("/v1/catalog/us/albums/123",response(array(entity("albums","123","Album")),"",1));
  JSONArray tracks=new JSONArray();for(int i=0;i<100;i++)tracks.put(entity("songs",Integer.toString(1000+i),"Song "+i));
  raw("/v1/catalog/us/albums/123/tracks?limit=100",response(tracks,"/v1/catalog/us/albums/123/tracks?offset=100",101));
  raw("/v1/catalog/us/albums/123/tracks?limit=100&offset=100",response(array(entity("songs","1100","Song 100")),"",101));
  Page album=source.scan("selected:albums:123","",100);check(album.items.size()==1&&!album.complete&&album.items.get(0).resourceType.equals("albums"),"selected album typed identity before tracks");
  Page first=source.scan("selected:albums:123",album.nextCursor,100);check(first.items.size()==100&&!first.complete,"hundred tracks first page");
  source=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  Page second=source.scan("selected:albums:123",first.nextCursor,100);check(second.complete&&second.items.size()==1&&second.items.get(0).catalogId.equals("1100"),"cold source resumes full tracks");
  ContentLanguageHostSource resumed=source;
  raw("/v1/catalog/us/albums/123/tracks?limit=100&offset=100",response(array(entity("songs","1000","Duplicate")),"",101));
  fails(IOException.class,()->resumed.scan("selected:albums:123",first.nextCursor,100),"cross-page identity duplicate rejected");
  ContentLanguageRequestHooks.observed=false;fails(ContentLanguageHostSource.HostBoundaryUnavailableException.class,()->resumed.readAuthorizedJson("/v1/catalog/us/albums/123",4096),"unobserved request rejected");ContentLanguageRequestHooks.observed=true;
  Server.onRead=()->ContentLanguageRuntime.generation++;
  fails(java.util.concurrent.CancellationException.class,()->resumed.readAuthorizedJson("/v1/catalog/us/albums/123",4096),"late policy result rejected");
  capability("us","en-US");capability("cn","zh-Hans");
  Server.typed.put("songs/77:en-US",new Response(new Response.Entity("songs","77","Original","Artist","Album")));
  raw("/v1/catalog/cn/songs/77?l=zh-Hans",response(array(entity("songs","77","官方名称")),"",1));
  Item item=new Item("library:77","77","us",true,false,"Original","Artist","Album");Result target=source.fetch(item,"zh-Hans",false);
  check(target.outcome==Outcome.SUPPORTED_RESPONSE&&target.actualLanguage.isEmpty(),"official response not language proof");
  check(target.storefront.equals("us")&&target.displayStorefront.equals("cn")&&target.title.equals("官方名称"),"foreign read keeps source storefront and exact ID");
  check(com.apple.android.music.storeapi.model.Account.sf.equals("us"),"account storefront unchanged");
  raw("/v1/catalog/cn/songs/77?l=zh-Hans",response(array(entity("songs","78","Wrong edition")),"",1));
  check(source.fetch(item,"zh-Hans",true).outcome==Outcome.UNMATCHED,"forced fresh foreign read rejects other catalog ID");
  capability("us","en-US","en-US","es-MX","fr-FR");
  Server.typed.put("songs/88:en-US",new Response(new Response.Entity("songs","88","English","Artist","Album")));
  Server.typed.put("songs/88:es-MX",new Response(new Response.Entity("songs","88","Nombre","Artista","Disco")));
  Server.typed.put("songs/88:fr-FR",new Response(new Response.Entity("songs","88","Titre","Artiste","Album français")));
  ContentLanguageHostSource originals=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  Item spanish=new Item("cache:songs:88","88","us",false,false,"Nombre","Artista","Disco");
  Result oldLanguage=originals.fetch(spanish,"en-US",false);
  check(oldLanguage.outcome==Outcome.SUPPORTED_RESPONSE&&oldLanguage.title.equals("English"),"old supported-language baseline is not misclassified as a manual edit");
  int fetched=Server.typedRequests;originals.fetch(spanish,"en-US",false);
  check(Server.typedRequests==fetched,"same account policy resource responses reused for baseline comparison");
  Item mixed=new Item("cache:songs:88","88","us",false,false,"Nombre","Artiste","Disco");
  check(originals.fetch(mixed,"en-US",false).outcome==Outcome.CUSTOM_PRESERVED,"fields from different official language groups cannot be stitched into proof");
  Server.typed.put("songs/88:es-MX",new Response(new Response.Entity("songs","88","Changed official","Artista","Disco")));
  fetched=Server.typedRequests;
  check(originals.fetch(spanish,"en-US",true).outcome==Outcome.CUSTOM_PRESERVED&&Server.typedRequests>fetched,"force reads fresh official baselines instead of cached evidence");
  Server.typed.put("songs/88:fr-FR",new Response());
  Result incomplete=originals.fetch(spanish,"en-US",true);
  check(incomplete.outcome==Outcome.BASELINE_UNVERIFIED&&incomplete.provenance.contains("OFFICIAL_RESPONSE_MISSING"),"missing official language response does not prove a custom edit");
  capability("us","en-US","en-US","fr-FR","de-DE","es-MX");
  long[] now={0};ContentLanguageHostSource bounded=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory,()->now[0]);
  Server.typed.put("songs/88:fr-FR",new Response(new Response.Entity("songs","88","Titre","Artiste","Album français")));
  Server.onTyped=key->{if(key.equals("songs/88:fr-FR"))now[0]+=java.util.concurrent.TimeUnit.SECONDS.toNanos(91);};
  fetched=Server.typedRequests;Result budget=bounded.fetch(spanish,"en-US",false);Server.onTyped=null;
  check(budget.outcome==Outcome.BASELINE_UNVERIFIED&&budget.provenance.contains("TIME_BUDGET")&&Server.typedRequests-fetched==2,"bounded baseline probe stops explicitly before unexamined languages");
  ContentLanguageHostSource guarded=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  Server.onTyped=key->{if(key.equals("songs/88:fr-FR"))ContentLanguageRuntime.generation++;};
  fails(java.util.concurrent.CancellationException.class,()->guarded.fetch(spanish,"en-US",false),"late baseline probe cannot authorize a new policy generation");Server.onTyped=null;
  capability("us","en-US","en-US","es-MX","fr-FR");
  Server.typed.put("songs/88:es-MX",new Response(new Response.Entity("songs","88","Nombre","Artista","Disco")));
  ContentLanguageHostSource isolated=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  isolated.fetch(spanish,"en-US",false);fetched=Server.typedRequests;com.apple.android.music.storeapi.model.Account.dsid=202;
  isolated.fetch(spanish,"en-US",false);com.apple.android.music.storeapi.model.Account.dsid=101;
  check(Server.typedRequests>fetched,"official baseline response reuse remains account isolated");
  String[] many=new String[64];for(int i=0;i<many.length;i++){many[i]=String.format(java.util.Locale.ROOT,"en-%03d",i+1);Server.typed.put("songs/89:"+many[i],new Response(new Response.Entity("songs","89",i==63?"Old official":"Variant "+i,"Artist","Album")));}
  capability("us",many[0],many);ContentLanguageHostSource completeComparison=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  fetched=Server.typedRequests;Result lastSupported=completeComparison.fetch(new Item("cache:songs:89","89","us",false,false,"Old official","Artist","Album"),many[0],false);
  check(lastSupported.outcome==Outcome.SUPPORTED_RESPONSE&&Server.typedRequests-fetched==64,"all 64 advertised languages remain eligible without a first-language shortcut");
  String[] oversized=Arrays.copyOf(many,65);oversized[64]="en-065";capability("us",many[0],oversized);
  ContentLanguageHostSource invalidCapability=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  fails(ContentLanguageHostSource.CapabilityUnavailableException.class,()->invalidCapability.fetch(spanish,"en-US",false),"unbounded advertised language set is refused before probing");
  JSONObject imported=entity("library-songs","i.import","User title");imported.put("relationships",new JSONObject().put("catalog",new JSONObject().put("data",array(entity("songs","77","Official")))));
  raw("/v1/me/library/songs?limit=100&include=catalog",response(array(imported),"",1));
  Method remote=owner.getDeclaredMethod("scanRemote",String.class,String.class,int.class,String.class,String.class,boolean.class);remote.setAccessible(true);
  Page cloud=(Page)remote.invoke(source,"/v1/me/library/songs?limit=100&include=catalog","",100,"library-songs","",false);
  check(cloud.items.get(0).catalogId.equals("77")&&cloud.items.get(0).preserveOriginal,"catalog association alone does not authorize imported tags");
  for(int i=0;i<205;i++)Connection.entities.add(new String[]{Integer.toString(2000+i),"songs",document(entity("songs",Integer.toString(2000+i),"Cached "+i))});
  Connection.recommendations.add(new String[]{"r1","recommendations",document(new JSONObject().put("data",array(entity("albums","500","Nested album"))))});
  Page cache1=source.scan("cache","",100);check(cache1.items.size()==100&&!cache1.complete,"bounded cache first page");
  check(Connection.pages==4&&Gc.C.reads==1,"all two-table rows in one read-only transaction");
  source=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  Page cache2=source.scan("cache",cache1.nextCursor,100);Page cache3=source.scan("cache",cache2.nextCursor,100);
  check(cache3.complete&&cache3.items.size()==6,"cache snapshot resumes past page two");check(Gc.C.reads==1,"cold resume does not mutate or reopen Apple DB");
  check(cache3.items.get(5).resourceType.equals("albums")&&cache3.items.get(5).catalogId.equals("500"),"nested recommendation typed identity");
  ContentLanguageHostSource latest=source;Connection.schema="unknown-schema";
  fails(ContentLanguageHostSource.HostBoundaryUnavailableException.class,()->latest.scan("cache","",100),"unverified schema refused");Connection.schema="eac697c005f5bee97e6bf50de12f65db";
  com.apple.android.music.storeapi.model.Account.dsid=202;fails(IOException.class,()->latest.scan("cache",cache1.nextCursor,100),"other account cannot read inventory snapshot");
  com.apple.android.music.storeapi.model.Account.dsid=101;
  ContentLanguageHostSource checking=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  raw("/v1/catalog/us/playlists/pl.repeat",response(array(entity("playlists","pl.repeat","Playlist")),"",1));
  raw("/v1/catalog/us/playlists/pl.repeat/tracks?limit=100",response(array(entity("songs","77","Repeated"),entity("songs","77","Repeated")),"",2));
  Page playlist=checking.scan("selected:playlists:pl.repeat","",100);
  Page repeats=checking.scan("selected:playlists:pl.repeat",playlist.nextCursor,100);
  check(repeats.complete&&repeats.items.size()==2&&repeats.items.get(0).catalogId.equals(repeats.items.get(1).catalogId),"valid repeated playlist occurrences survive double enumeration");
  String cloudUrl=ContentLanguageSourcePolicy.rawReadUrl("/v1/me/library/songs?limit=100&include=catalog");
  raw(cloudUrl,response(array(entity("library-songs","i.one","One"),entity("library-songs","i.two","Two")),"",2));
  String changed=document(response(array(entity("library-songs","i.new","Changed"),entity("library-songs","i.two","Two")),"",2));
  Server.onRead=()->Server.onRead=()->Server.raw.put(cloudUrl,changed);
  fails(ContentLanguageInventoryIndex.ChangedException.class,()->remote.invoke(checking,cloudUrl,"",100,"library-songs","",false),"same-count delete/insert between full ID passes cannot complete");
  Method nativeCheckpoint=owner.getDeclaredMethod("verifyNativeCheckpoint",ContentLanguageSourcePolicy.ScanCursor.class);nativeCheckpoint.setAccessible(true);
  set(owner,"trustRevisionReady",checking,true);set(owner,"nativeCloudRevision",checking,7);set(owner,"nativeDownloadRevision",checking,8);
  ContentLanguageSourcePolicy.ScanCursor stale=new ContentLanguageSourcePolicy.ScanCursor(ContentLanguageSourcePolicy.ScanCursor.nextNative(2,"",9,8));
  fails(ContentLanguageHostSource.InventoryChangedException.class,()->nativeCheckpoint.invoke(checking,stale),"persisted native revision rejects mixed cold phases");
  ContentLanguageHostSource downloaded=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  Page completeDownloads=downloaded.scan("downloads","",100);
  check(!completeDownloads.complete,"old download terminal is not complete before native collections");
  while(!completeDownloads.complete)completeDownloads=downloaded.scan("downloads",completeDownloads.nextCursor,100);
  final Page finishedDownloads=completeDownloads;
  check(completeDownloads.complete&&ContentLanguageSourcePolicy.completedNativeCursor("downloads",completeDownloads.nextCursor).nativeCloud==7,"completed native scan persists its revision proof instead of clearing cursor");
  ContentLanguageHostSource coldValidation=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  int networkReads=Server.requests+Server.typedRequests;ContentLanguageRequestHooks.observed=false;
  coldValidation.validateInventory("downloads",completeDownloads.nextCursor);ContentLanguageRequestHooks.observed=true;
  check(NativeInventory.lastLimit==1&&NativeInventory.lastOffset==0&&networkReads==Server.requests+Server.typedRequests,"cold complete inventory validates native range one without HTTP");
  NativeInventory.cloud=9;ContentLanguageHostSource changedNative=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  fails(ContentLanguageHostSource.InventoryChangedException.class,()->changedNative.validateInventory("downloads",finishedDownloads.nextCursor),"cold resume rejects changed native library generation");NativeInventory.cloud=7;
  NativeInventory.downloads=10;ContentLanguageHostSource changedDownloads=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  fails(ContentLanguageHostSource.InventoryChangedException.class,()->changedDownloads.validateInventory("downloads",finishedDownloads.nextCursor),"cold resume rejects changed download generation");NativeInventory.downloads=8;
  int nativeReads=NativeInventory.reads;
  fails(ContentLanguageHostSource.InventoryChangedException.class,()->coldValidation.validateInventory("library",""),"missing legacy complete evidence demands a new full scan");
  check(nativeReads==NativeInventory.reads,"missing completion evidence fails before querying native library");
  String completeCloud=ContentLanguageSourcePolicy.ScanCursor.nextNative(5,"",7,8);coldValidation.validateInventory("cloud",completeCloud);
  check(networkReads==Server.requests+Server.typedRequests,"cloud inventory resume revalidates local authority without claiming a fresh cloud snapshot");
  NativeInventory.onRead=()->ContentLanguageRuntime.generation++;
  fails(java.util.concurrent.CancellationException.class,()->coldValidation.validateInventory("downloads",finishedDownloads.nextCursor),"late native validation cannot survive policy cancellation");
  raw("/v1/me/library/albums?limit=100&include=catalog",response(new JSONArray(),"",0));
  raw("/v1/me/library/artists?limit=100&include=catalog",response(new JSONArray(),"",0));
  ContentLanguageHostSource completeCloudScan=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  Page cloudPage=completeCloudScan.scan("cloud","",100);for(int phaseIndex=1;phaseIndex<5;phaseIndex++)cloudPage=completeCloudScan.scan("cloud",cloudPage.nextCursor,100);
  check(cloudPage.complete&&ContentLanguageSourcePolicy.completedNativeCursor("cloud",cloudPage.nextCursor).phase==5,"all cloud phases retain the final native authority revision");
  ContentLanguageHostSource completeLibraryScan=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",directory);
  Page libraryPage=completeLibraryScan.scan("library","",100);for(int phaseIndex=1;phaseIndex<7;phaseIndex++)libraryPage=completeLibraryScan.scan("library",libraryPage.nextCursor,100);
  check(libraryPage.complete&&ContentLanguageSourcePolicy.completedNativeCursor("library",libraryPage.nextCursor).phase==7,"native downloads and cloud library phases retain one final completion proof");
  raw("/v1/me/library/songs/i.selected?include=catalog",response(array(entity("library-songs","i.selected","Selected")),"",1));
  Page selectedLibrary=completeLibraryScan.scan("selected:library-songs:i.selected","",100);
  check(selectedLibrary.complete&&ContentLanguageSourcePolicy.completedNativeCursor("selected:library-songs:i.selected",selectedLibrary.nextCursor).phase==1,"selected library entity keeps its completed native revision");
  String account=ContentLanguageCache.digest("standalone-account"),token=UUID.randomUUID().toString();
  File indexRoot=new File(directory,"separate-index");ContentLanguageInventoryIndex index=new ContentLanguageInventoryIndex(indexRoot);
  index.page(account,token,0,Arrays.asList("source-a","source-b"));
  new ContentLanguageInventoryIndex(indexRoot).page(account,token,0,Arrays.asList("source-a","source-b"));check(true,"idempotent page replay after process restart");
  fails(IOException.class,()->new ContentLanguageInventoryIndex(indexRoot).page(account,token,1,Collections.singletonList("source-a")),"persisted duplicate across pages rejected");
  fails(IOException.class,()->new ContentLanguageInventoryIndex(indexRoot).page(account,token,0,Arrays.asList("source-b","source-a")),"changed replay ordering rejects source instability");
  index.seal(account,token,1,2);new ContentLanguageInventoryIndex(indexRoot).verifyPage(account,token,0,Arrays.asList("source-a","source-b"));check(true,"sealed ID evidence persists across process restart");
  fails(ContentLanguageInventoryIndex.ChangedException.class,()->index.verifyPage(account,token,1,Collections.singletonList("source-c")),"second pass cannot append a page");
  fails(ContentLanguageInventoryIndex.ChangedException.class,()->index.verifyComplete(account,token,0,0),"second pass cannot stop before sealed page count");
  String other=ContentLanguageCache.digest("other-account");new ContentLanguageInventoryIndex(indexRoot).page(other,token,0,Arrays.asList("source-a"));check(true,"dedup evidence is account isolated");
  String faultToken=UUID.randomUUID().toString();File badStage=new File(new File(new File(indexRoot,account),faultToken),"0.stage");badStage.mkdirs();
  fails(IOException.class,()->new ContentLanguageInventoryIndex(indexRoot).page(account,faultToken,0,Collections.singletonList("source-c")),"disk stage failure never activates inventory page");
  check(!new File(badStage.getParentFile(),"0.page").exists(),"failed stage has no committed page");
  ContentLanguageInventorySnapshot snap=new ContentLanguageInventorySnapshot(new File(directory,"separate-snapshot"));
  String snapshot=snap.save(account,Arrays.asList(new Item("cache:songs:1","1","us",true,false,"Song","Artist","Album"),new Item("cache:albums:1","1","us",false,false,"Album","Artist","","albums")));
  Page one=snap.read(account,snapshot,1);Page two=new ContentLanguageInventorySnapshot(new File(directory,"separate-snapshot")).read(account,one.nextCursor,1);
  check(one.items.get(0).downloaded&&two.complete&&two.items.get(0).resourceType.equals("albums"),"typed inventory and downloaded pin persist without ID collision");
  fails(IOException.class,()->snap.read(other,snapshot,1),"inventory snapshot namespace prevents account mixing");
  String missing=UUID.randomUUID().toString();new File(new File(new File(directory,"separate-snapshot"),account),"cache-"+missing).mkdirs();
  fails(IOException.class,()->snap.read(account,missing+":0",1),"partial source snapshot cannot be read as complete");
  try(RandomAccessFile full=new RandomAccessFile(new File(indexRoot,"quota-fixture"),"rw")){full.setLength(32L*1024*1024);}
  String fullToken=UUID.randomUUID().toString();fails(ContentLanguageInventoryIndex.SpaceException.class,()->new ContentLanguageInventoryIndex(indexRoot).page(account,fullToken,0,Collections.singletonList("new-id")),"inventory quota exhaustion has explicit status");
  try(RandomAccessFile full=new RandomAccessFile(new File(new File(directory,"separate-snapshot"),"quota-fixture"),"rw")){full.setLength(32L*1024*1024);}
  fails(ContentLanguageInventoryIndex.SpaceException.class,()->snap.save(account,Collections.singletonList(new Item("cache:songs:2","2","us",false,false,"Second","Artist","Album"))),"snapshot quota exhaustion cannot publish completion");
  check(snap.read(account,snapshot,1).items.get(0).originalTitle.equals("Song"),"quota failure retains previous complete source snapshot");
  File gcHome=Files.createTempDirectory("ame-inventory-cleanup-").toFile(),gcRoot=new File(gcHome,"inventory");
  ContentLanguageHostSource cleanup=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",gcRoot);
  ContentLanguageInventoryIndex gcIndex=(ContentLanguageInventoryIndex)get(owner,"inventoryIndex",cleanup);String dead=UUID.randomUUID().toString();
  gcIndex.page(account,dead,0,Collections.singletonList("former-source"));gcIndex.seal(account,dead,1,1);
  ContentLanguageInventorySnapshot gcSnapshot=new ContentLanguageInventorySnapshot(gcRoot);String oldSnapshot=gcSnapshot.save(account,Collections.singletonList(spanish));
  File active=new File(gcHome,"active/keep.properties"),lyrics=new File(gcHome,"lyrics/keep.ttml");active.getParentFile().mkdirs();lyrics.getParentFile().mkdirs();
  Files.write(active.toPath(),new byte[]{1});Files.write(lyrics.toPath(),new byte[]{2});
  File unknown=new File(new File(gcRoot,account),UUID.randomUUID().toString());unknown.mkdirs();
  Files.write(new File(unknown,"0.page").toPath(),new byte[]{3});Files.write(new File(unknown,"user-notes.txt").toPath(),new byte[]{4});
  File outside=new File(gcHome,"outside");outside.mkdirs();Files.write(new File(outside,"keep.txt").toPath(),new byte[]{5});
  Path alias=new File(gcRoot,ContentLanguageCache.digest("symlink-account")).toPath();Files.createSymbolicLink(alias,outside.toPath());
  ContentLanguageRuntime.current=false;cleanup.beginInventory();ContentLanguageRuntime.current=true;
  check(!new File(new File(gcRoot,account),dead).exists(),"new durable job recycles superseded identity evidence");
  fails(IOException.class,()->gcSnapshot.read(account,oldSnapshot,1),"new job also recycles obsolete cache inventory snapshots");
  check(active.isFile()&&lyrics.isFile()&&new File(outside,"keep.txt").isFile()&&Files.isSymbolicLink(alias),"inventory cleanup never touches display lyrics or symlink targets");
  check(new File(unknown,"0.page").isFile()&&new File(unknown,"user-notes.txt").isFile(),"unknown evidence directory remains wholly intact");
  gcIndex.page(account,dead,1,Collections.singletonList("former-source"));check(true,"cleanup clears in-memory dedup state along with old evidence");
  Path badRoot=new File(gcHome,"inventory-link").toPath();Files.createSymbolicLink(badRoot,outside.toPath());
  ContentLanguageHostSource linked=new ContentLanguageHostSource(ContentLanguageInventoryFixtureTests.class.getClassLoader(),"fixture-salt",badRoot.toFile());
  fails(IOException.class,()->linked.beginInventory(),"symlink inventory root cannot become a cleanup target");
  System.out.println("ContentLanguageInventoryFixtureTests: "+checks+" production-adapter synthetic checks passed; no Apple runtime or HTTP");
 }
}
'''
})
fixtures["Pg/l.java"] = fixtures["Ig/l.java"].replace("package Ig;", "package Pg;")
fixtures["Vi/d.java"] = '''package Vi;public final class d{public static Object i(androidx.room.v db,boolean readOnly,boolean transaction,Pg.l callback)throws Exception{return Gc.C.j(db,readOnly,transaction,value->callback.invoke(value));}}'''
fixtures["fixture/Connection.java"] = fixtures["fixture/Connection.java"].replace("public void close(){closed=true;}", "public String A0(int column){return F0(column);}public boolean O(int column){return Q(column);}public void y(int index,long value){z(index,value);}public void close(){closed=true;}")

# Capture only the narrow source-proof event through the real privacy-filtered logger.
fixtures["cn/cxits/amenhancer/HostRuntime.java"] = """
package cn.cxits.amenhancer;
final class HostRuntime {
    static final java.util.concurrent.BlockingQueue<String> visibleSourceEvents =
        new java.util.concurrent.LinkedBlockingQueue<>();
    static final java.util.concurrent.BlockingQueue<String> collectionInventoryEvents =
        new java.util.concurrent.LinkedBlockingQueue<>();
    static void log(String label,String message) {
        if("CONTENT_VISIBLE_SOURCE_PROOF".equals(label))visibleSourceEvents.offer(message);
        if("CONTENT_TRACE_FAILURE".equals(label)&&message.contains("stage=native_collection_inventory"))collectionInventoryEvents.offer(message);
    }
}
"""

# Compile the real bounded/privacy-filtered logger instead of a diagnostic stub.
fixtures["cn/cxits/amenhancer/ContentLanguageTrace.java"] = Path("app/src/main/java/cn/cxits/amenhancer/ContentLanguageTrace.java").read_text(encoding="utf-8")
fixtures["A8/b.java"] = '''package A8;public final class b extends Exception {
 public final int a;public final String b;public static int messageReads;
 public b(int status,String body){a=status;b=body;}
 @Override public String getMessage(){messageReads++;throw new AssertionError("Raw error body must not be inspected");}
}'''
fixtures["fixture/http/b.java"] = '''package fixture.http;public final class b extends Exception {
 public final int a;public b(int status){a=status;}
}'''
fixtures["com/apple/android/music/model/ServerException.java"] = '''package com.apple.android.music.model;
public final class ServerException extends Exception{private final int status;
 public ServerException(int status){this.status=status;}public int getErrorCode(){return status;}}
'''
fixtures["cn/cxits/amenhancer/ContentLanguageHttpFailureTests.java"] = Path("tests/ContentLanguageHttpFailureTests.java").read_text(encoding="utf-8")
fixtures["cn/cxits/amenhancer/ContentLanguageFieldIntegrationTests.java"] = Path("tests/ContentLanguageFieldIntegrationTests.java").read_text(encoding="utf-8")
fixtures["cn/cxits/amenhancer/ContentLanguageReadReuseTests.java"] = Path("tests/ContentLanguageReadReuseTests.java").read_text(encoding="utf-8")
fixtures["cn/cxits/amenhancer/ContentLanguageVisibleBatchTests.java"] = Path("tests/ContentLanguageVisibleBatchTests.java").read_text(encoding="utf-8")
fixtures["cn/cxits/amenhancer/ContentLanguageRequestHooks.java"] = Path("tests/fixtures/content_editorial_request_stub.java").read_text(encoding="utf-8")
fixtures["cn/cxits/amenhancer/ContentLanguageEditorialWarmTests.java"] = Path("tests/ContentLanguageEditorialWarmTests.java").read_text(encoding="utf-8")

exec(compile(Path("tests/fixtures/content_native_collections.py").read_text(), "native_collection_contracts", "exec"))
add_native_collection_fixtures(fixtures)
exec(compile(Path("tests/fixtures/content_visible_native_lookup.py").read_text(), "visible_native_lookup_contracts", "exec"))
add_visible_native_lookup_fixtures(fixtures)
exec(compile(Path("tests/fixtures/content_material_reads.py").read_text(), "material_read_contracts", "exec"))
add_material_read_fixtures(fixtures)
fixtures["cn/cxits/amenhancer/ContentLanguageVisibleNativeLookupTests.java"] = Path("tests/ContentLanguageVisibleNativeLookupTests.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageNativeCollectionsTests.java"] = Path("tests/ContentLanguageNativeCollectionsTests.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageNativeMemberSnapshotTests.java"] = Path("tests/ContentLanguageNativeMemberSnapshotTests.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageVisibleSourceProofTests.java"] = Path("tests/ContentLanguageVisibleSourceProofTests.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageVisibleLibraryResolutionTests.java"] = Path("tests/ContentLanguageVisibleLibraryResolutionTests.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageVisibleReaderTests.java"] = Path("tests/ContentLanguageVisibleReaderTests.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageConcurrentDocumentTests.java"] = Path("tests/ContentLanguageConcurrentDocumentTests.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageVisiblePlaylistTests.java"] = Path("tests/ContentLanguageVisiblePlaylistTests.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageMaterialConcurrencyTests.java"] = Path("tests/ContentLanguageMaterialConcurrencyTests.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageVisibleLibraryBatchTests.java"] = Path("tests/ContentLanguageVisibleLibraryBatchTests.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageVisibleLyricsSourceTests.java"] = Path("tests/ContentLanguageVisibleLyricsSourceTests.java").read_text()

fixtures["cn/cxits/amenhancer/ContentLanguageMetadataProvenance.java"] = Path("app/src/main/java/cn/cxits/amenhancer/ContentLanguageMetadataProvenance.java").read_text()
fixtures["cn/cxits/amenhancer/ContentLanguageVisibleMetadataSourceTests.java"] = Path("tests/ContentLanguageVisibleMetadataSourceTests.java").read_text()

files=[]
for name,content in fixtures.items():
 path=src/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(content,encoding='utf-8');files.append(str(path))
production=Path('app/src/main/java/cn/cxits/amenhancer')
names=['ContentLanguagePolicy','ContentLanguageCache','ContentLanguageSourcePolicy','ContentLanguageInventoryIndex','ContentLanguageInventorySnapshot','ContentLanguageCollectionProof','ContentLanguageFieldResolver','ContentLanguageHostSource','ContentLanguageConcurrency']
subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(classes),*[str(production/(n+'.java')) for n in names],*files],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageInventoryFixtureTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageHttpFailureTests',str(root/'http-failure-disk')],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageNativeMemberSnapshotTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageNativeCollectionsTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageFieldIntegrationTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageReadReuseTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageVisibleBatchTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageEditorialWarmTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageVisibleNativeLookupTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageVisibleSourceProofTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageVisibleLibraryResolutionTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageVisibleReaderTests'],check=True)
for mode in ['names','fields','transport','shared','ttl']:
 subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageConcurrentDocumentTests',mode],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageVisiblePlaylistTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageMaterialConcurrencyTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageVisibleLibraryBatchTests'],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageVisibleLyricsSourceTests'],check=True)

subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageVisibleMetadataSourceTests'],check=True)
