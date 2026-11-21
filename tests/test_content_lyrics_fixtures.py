#!/usr/bin/env python3
"""Production lyric policy, disk group, native boundary, and hook callback regressions.

Host, JNI, Android, JSON and Xposed contracts are deliberately synthetic. No Apple
implementation, lyric material, credentials, HTTP, emulator or device is used.
"""
from pathlib import Path
import argparse
import shutil
import subprocess
import tempfile

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--build-dir", default="build/content-lyrics-fixtures")
p.add_argument("--case", choices=("all", "menu"), default="all")
args = p.parse_args()
root = Path(args.build_dir)
src, classes = root / "src", root / "classes"
classes.mkdir(parents=True, exist_ok=True)
fixtures = {
"android/content/pm/PackageInfo.java": r'''
package android.content.pm;public class PackageInfo{public String versionName;public int versionCode;}
''',
"android/content/pm/PackageManager.java": r'''
package android.content.pm;public class PackageManager{public static String versionName="6.5.3";public static int versionCode=1599,calls;public static boolean denied;public PackageInfo getPackageInfo(String name,int flags){calls++;if(!name.equals("com.apple.android.music"))throw new AssertionError("wrong package");if(denied)throw new SecurityException("synthetic package query denied");PackageInfo result=new PackageInfo();result.versionName=versionName;result.versionCode=versionCode;return result;}}
''',
"android/content/Context.java": r'''
package android.content;public class Context{public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}}
''',
"android/os/Bundle.java": r'''
package android.os;
import java.util.*;
public class Bundle {
 private final Map<String,Object> map=new HashMap<>();
 public Bundle getBundle(String key){return (Bundle)map.get(key);}
 public String getString(String key,String fallback){return map.get(key) instanceof String?(String)map.get(key):fallback;}
 public long getLong(String key,long fallback){return map.get(key) instanceof Long?(Long)map.get(key):fallback;}
 public void putBundle(String k,Bundle v){map.put(k,v);}public void putString(String k,String v){map.put(k,v);}
 public void putLong(String k,long v){map.put(k,v);}public void putInt(String k,int v){map.put(k,v);}public void putBoolean(String k,boolean v){map.put(k,v);}
}
''',
"android/os/Looper.java": r'''
package android.os; public class Looper {private static final Looper MAIN=new Looper();public static Looper getMainLooper(){return MAIN;}}
''',
"android/os/Handler.java": r'''
package android.os; import java.util.concurrent.*;
public class Handler {static final ConcurrentLinkedQueue<Runnable> tasks=new ConcurrentLinkedQueue<>();public Handler(Looper ignored){}
public boolean post(Runnable r){tasks.add(r);cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.record("handler_post","task="+r.getClass().getName()+" queued="+tasks.size());return true;}public static void drain(){for(Runnable r;(r=tasks.poll())!=null;){cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.record("handler_run","task="+r.getClass().getName()+" remaining="+tasks.size());r.run();}}}
''',
"android/view/View.java": r'''
package android.view;public class View{public static final int VISIBLE=0,GONE=8;public int visibility=VISIBLE;public boolean selected;private boolean enabled=true;private OnClickListener click;
public interface OnClickListener{void onClick(View view);}
public void setVisibility(int v){visibility=v;}public void setSelected(boolean s){selected=s;}
public void setEnabled(boolean v){enabled=v;}public boolean isEnabled(){return enabled;}public void setOnClickListener(OnClickListener l){click=l;}
public boolean performClick(){if(!enabled||click==null)return false;click.onClick(this);return true;}}
''',
"android/widget/PopupWindow.java": r'''
package android.widget;public class PopupWindow{public int sourceRows;public boolean dismissed;public void dismiss(){dismissed=true;}}
''',
"cn/cxits/amenhancer/ContentLanguageExternalLyricsUi.java": r'''
package cn.cxits.amenhancer;
import java.util.function.BooleanSupplier;
/** UI spy only; actual Android rows are compiled in the APK. */
final class ContentLanguageExternalLyricsUi{
 static int installed,stale,nativeToggles,nativeToggleOffs;static String lastSong="";static Object togglePopup;static boolean toggleTranslation;
 static void nativeToggleOff(Object popup,boolean translation){if(currentSong==null||!currentSong.getAsBoolean())return;nativeToggleOffs++;togglePopup=popup;toggleTranslation=translation;}
 static void nativeToggle(Object popup,boolean translation){if(currentSong==null||!currentSong.getAsBoolean())return;nativeToggles++;togglePopup=popup;toggleTranslation=translation;}
 static BooleanSupplier currentSong;static java.util.function.Function<Boolean,String> actualSource;
 static java.util.function.Function<Boolean,Boolean> appleAvailable;static Runnable reload;
 static boolean attach(Object popup,ContentLanguageCache.Item item,BooleanSupplier current){
  return attach(popup,item,current,()->{},axis->"",axis->false);
 }
 static boolean attach(Object popup,ContentLanguageCache.Item item,BooleanSupplier current,Runnable update,
     java.util.function.Function<Boolean,String> source,java.util.function.Function<Boolean,Boolean> apple){
  if(!(popup instanceof android.widget.PopupWindow)||item==null||!current.getAsBoolean()){stale++;return false;}
  currentSong=current;actualSource=source;appleAvailable=apple;reload=update;
  installed++;lastSong=item.catalogId;((android.widget.PopupWindow)popup).sourceRows=2;
  return true;
 }
}
''',
"android/view/Menu.java": r'''package android.view;public class Menu{public boolean visible,selected;}''',
"androidx/recyclerview/widget/RecyclerView.java": r'''
package androidx.recyclerview.widget;public class RecyclerView{public static class D{}public Object adapter;public Object getAdapter(){return adapter;}}
''',
"androidx/lifecycle/MutableLiveData.java": r'''
package androidx.lifecycle;public class MutableLiveData{
public Object value;public java.util.function.Consumer<Object> listener,beforeSet;public MutableLiveData(Object v){value=v;}
public Object getValue(){return value;}public void setValue(Object v){
try{java.lang.reflect.Method m=MutableLiveData.class.getDeclaredMethod("setValue",Object.class);if(!de.robv.android.xposed.XposedBridge.isOriginal(m)){java.util.function.Consumer<Object> before=beforeSet;beforeSet=null;if(before!=null)before.accept(v);de.robv.android.xposed.XposedBridge.invoke(m,this,v);return;}}
catch(Exception e){throw new RuntimeException(e);}value=v;if(listener!=null)listener.accept(v);}}
''',
"kotlin/Pair.java": r'''
package kotlin;public class Pair<A,B>{final A first;final B second;public Pair(A a,B b){first=a;second=b;}public A getFirst(){return first;}public B getSecond(){return second;}}
''',
"org/json/JSONException.java": r'''
package org.json;public class JSONException extends Exception{public JSONException(String message){super(message);}}
''',
"org/json/JSONObject.java": r'''
package org.json;import java.util.*;
public class JSONObject {public static final Map<String,JSONObject> documents=new HashMap<>();public final Map<String,Object> map=new HashMap<>();
 public JSONObject(){}public JSONObject(String token){JSONObject found=documents.get(token);if(found==null)throw new IllegalArgumentException("synthetic JSON fixture missing");map.putAll(found.map);}
 public JSONObject put(String k,Object v){map.put(k,v);return this;}public JSONArray optJSONArray(String k){return map.get(k) instanceof JSONArray?(JSONArray)map.get(k):null;}
 public JSONObject optJSONObject(String k){return map.get(k) instanceof JSONObject?(JSONObject)map.get(k):null;}
 public String optString(String k,String d){return map.get(k) instanceof String?(String)map.get(k):d;}
 public boolean optBoolean(String k,boolean d){return map.get(k) instanceof Boolean?(Boolean)map.get(k):d;}
 public int optInt(String k,int d){return map.get(k) instanceof Number?((Number)map.get(k)).intValue():d;}
 public long optLong(String k,long d){return map.get(k) instanceof Number?((Number)map.get(k)).longValue():d;}
 public String toString(){String token="fixture-json:"+java.util.UUID.randomUUID();documents.put(token,this);return token;}}
''',
"org/json/JSONArray.java": r'''
package org.json;import java.util.*;public class JSONArray{final List<JSONObject> values=new ArrayList<>();public JSONArray put(JSONObject o){values.add(o);return this;}
public int length(){return values.size();}public JSONObject getJSONObject(int i){return values.get(i);}
public JSONObject optJSONObject(int i){return i>=0&&i<values.size()?values.get(i):null;}}
''',
"de/robv/android/xposed/XC_MethodHook.java": r'''
package de.robv.android.xposed;public class XC_MethodHook{
protected void beforeHookedMethod(MethodHookParam p)throws Throwable{}protected void afterHookedMethod(MethodHookParam p)throws Throwable{}
public static class MethodHookParam{public Object thisObject;public Object[] args;Object result;Throwable failure;boolean early;
public void setResult(Object value){result=value;failure=null;early=true;}public Object getResult(){return result;}public boolean hasThrowable(){return failure!=null;}}
}
''',
"de/robv/android/xposed/XposedBridge.java": r'''
package de.robv.android.xposed;import java.lang.reflect.*;import java.util.*;
public class XposedBridge{public static final Map<Method,XC_MethodHook> hooks=new HashMap<>();private static final ThreadLocal<Member> original=new ThreadLocal<>();public static boolean isOriginal(Member m){return m.equals(original.get());}
public static Object hookMethod(Member m,XC_MethodHook hook){if(hooks.put((Method)m,hook)!=null)throw new AssertionError("duplicate hook");return hook;}
public static Object invokeOriginalMethod(Member m,Object owner,Object[] args)throws Throwable{Member previous=original.get();original.set(m);try{return ((Method)m).invoke(owner,args);}catch(InvocationTargetException e){throw e.getCause();}finally{if(previous==null)original.remove();else original.set(previous);}}
public static Object invoke(Method m,Object owner,Object...args)throws Exception{XC_MethodHook h=hooks.get(m);XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.thisObject=owner;p.args=args;cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.hook(m,owner,args,"before");
// The host player owns its current PlaybackItem independently of whether a module
// short-circuits loadLyrics. Model that lifetime before running the callback.
// A temporary new Song() otherwise has only the module's intentional weak owner.
if(owner instanceof com.apple.android.music.player.viewmodel.PlayerLyricsViewModel){
 com.apple.android.music.player.viewmodel.PlayerLyricsViewModel vm=(com.apple.android.music.player.viewmodel.PlayerLyricsViewModel)owner;
 if(m.getName().equals("loadLyrics")&&args.length==1)vm.fixtureCurrentPlaybackItem=(com.apple.android.music.model.PlaybackItem)args[0];
 else if(m.getName().equals("onCleared"))vm.fixtureCurrentPlaybackItem=null;
}
try{if(h!=null)h.beforeHookedMethod(p);if(!p.early)try{p.result=invokeOriginalMethod(m,owner,p.args);}catch(Throwable e){p.failure=e;}if(h!=null)h.afterHookedMethod(p);cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.hook(m,owner,args,"after");if(p.failure!=null)throw p.failure;return p.result;}
catch(Exception e){throw e;}catch(Error e){throw e;}catch(Throwable e){throw new RuntimeException(e);}}
}
''',
"cn/cxits/amenhancer/HostRuntime.java": r'''
package cn.cxits.amenhancer;final class HostRuntime{static android.content.Context context=new android.content.Context();static void log(String type,String value){if(value.contains("<tt"))throw new AssertionError("lyric text logged");ContentLanguageLyricsFixtureDiagnostics.record(type,value);}}
''',
"cn/cxits/amenhancer/ContentLanguageRuntime.java": r'''
package cn.cxits.amenhancer;final class ContentLanguageRuntime{
static volatile String[] displayOverride;
static String[] lookupDisplayFields(String type,String catalog,String source,String title,String artist,String album){
 String[] override=displayOverride;return override==null?new String[]{title,artist,album}:override.clone();}
static volatile long generation=10;static long sourceGeneration(){return generation;}static boolean isAuditedHost(){return true;}
static final java.util.concurrent.atomic.AtomicInteger visibleRequests=new java.util.concurrent.atomic.AtomicInteger();
static volatile java.util.function.Consumer<ContentLanguageCache.Item> visibleObserver;
static void observeVisibleLyrics(ContentLanguageCache.Item item){visibleRequests.incrementAndGet();java.util.function.Consumer<ContentLanguageCache.Item> observer=visibleObserver;if(observer!=null)observer.accept(item);}}
''',
"cn/cxits/amenhancer/ContentLanguageDisplayHooks.java": r'''
package cn.cxits.amenhancer;import java.util.concurrent.Callable;final class ContentLanguageDisplayHooks{static <T>T withOriginalValues(Callable<T> read)throws Exception{return read.call();}}
''',
"cn/cxits/amenhancer/ContentLanguage700Metadata.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguage700Metadata {
 static volatile boolean available;
 static volatile String[] names;
 static volatile Runnable onReady;
 static boolean installed(){return available;}
 static String[] lyricSearchLabels(String catalog,String[] original,Runnable ready){
  String[] known=names;
  if(known!=null)return known.clone();
  if(ready!=null)onReady=ready;
  return null;
 }
}
''',
"cn/cxits/amenhancer/ContentLanguageHostSource.java": r'''
package cn.cxits.amenhancer;final class ContentLanguageHostSource{
String response="good",storefront="us";int calls;Runnable afterRead;boolean missing,auth;String path;final java.util.List<String> paths=new java.util.ArrayList<>();
String currentStorefront(){return storefront;}String readAuthorizedJson(String p,int max)throws Exception{calls++;path=p;paths.add(p);if(auth)throw new AuthorizationRequiredException();if(missing)throw new ContentMissingException();if(afterRead!=null)afterRead.run();return response;}
static final class AuthorizationRequiredException extends Exception{}static final class ContentMissingException extends Exception{}
}
''',
"com/apple/android/music/model/PlaybackItem.java": r'''
package com.apple.android.music.model;public interface PlaybackItem{}
''',
"com/apple/android/music/model/Song.java": r'''
package com.apple.android.music.model;public class Song implements PlaybackItem{public String id="123",title="Original title",artist="Original artist",album="Original album";public long persistent=91,queue=7;public boolean custom,uploaded,downloaded=true,fixtureIdentityFailure;
public String getId(){return id;}public String getSubscriptionStoreId(){if(fixtureIdentityFailure)throw new IllegalStateException("synthetic identity getter failed");return id;}public int getContentType(){return 1;}public boolean hasCustomLyrics(){return custom;}public boolean isArtistUploadedContent(){return uploaded;}
public long getPersistentId(){return persistent;}public long getQueueId(){return queue;}public boolean isDownloaded(){return downloaded;}public String getTitle(){return title;}public String getArtistName(){return artist;}public String getCollectionName(){return album;}}
''',
"com/apple/android/music/player/viewmodel/PlayerLyricsViewModel.java": r'''
package com.apple.android.music.player.viewmodel;
import com.apple.android.music.model.PlaybackItem;import com.apple.android.music.ttml.javanative.model.SongInfo.SongInfoPtr;
public class PlayerLyricsViewModel{
public volatile PlaybackItem fixtureCurrentPlaybackItem;
public static class Live extends androidx.lifecycle.MutableLiveData{public Live(Object v){super(v);}}
public final Live lyrics=new Live(null),translationAvailable=new Live(false),pronunciationAvailable=new Live(false),translationSelected=new Live(true),pronunciationSelected=new Live(true);
public RuntimeException fixtureMapFailure;public Error fixtureMapError;
 public int originalLoads,mapped;public void loadLyrics(PlaybackItem p){try{java.lang.reflect.Method m=PlayerLyricsViewModel.class.getDeclaredMethod("loadLyrics",PlaybackItem.class);if(!de.robv.android.xposed.XposedBridge.isOriginal(m)){de.robv.android.xposed.XposedBridge.invoke(m,this,p);return;}}catch(Exception e){throw new RuntimeException(e);}originalLoads++;}
public Live getLyricsResult(){return lyrics;}private void buildTimeRangeToLyricsMap(SongInfoPtr p){try{java.lang.reflect.Method m=PlayerLyricsViewModel.class.getDeclaredMethod("buildTimeRangeToLyricsMap",SongInfoPtr.class);m.setAccessible(true);if(!de.robv.android.xposed.XposedBridge.isOriginal(m)){de.robv.android.xposed.XposedBridge.invoke(m,this,p);return;}}catch(RuntimeException e){throw e;}catch(Exception e){throw new RuntimeException(e);}if(fixtureMapFailure!=null)throw fixtureMapFailure;if(fixtureMapError!=null)throw fixtureMapError;mapped++;}public void onCleared(){}
public Live getTranslationAvailableLiveResult(){return translationAvailable;}public Live getPronunciationAvailableLiveResult(){return pronunciationAvailable;}
public Live getTranslationSelectedLiveResult(){return translationSelected;}public Live getPronunciationSelectedLiveResult(){return pronunciationSelected;}
public String getCurrentSystemLyricsLanguage(){try{java.lang.reflect.Method m=PlayerLyricsViewModel.class.getDeclaredMethod("getCurrentSystemLyricsLanguage");if(!de.robv.android.xposed.XposedBridge.isOriginal(m))return (String)de.robv.android.xposed.XposedBridge.invoke(m,this);}catch(Exception e){throw new RuntimeException(e);}return "en-US";}}
''',
"com/apple/android/music/player/fragment/PlayerLyricsViewFragment.java": r'''
package com.apple.android.music.player.fragment;
import com.apple.android.music.player.viewmodel.PlayerLyricsViewModel;import com.apple.android.music.ttml.javanative.model.SongInfo.SongInfoPtr;import android.view.View;
public class PlayerLyricsViewFragment{
public final PlayerLyricsViewModel h1;public SongInfoPtr a1;public android.widget.PopupWindow g1;public final Adapter i0=new Adapter();public final Binding g0=new Binding();public final Controls a=new Controls();
public FixtureMenu fixtureMenu;public Runnable fixtureDuringMenu;public boolean fixtureThrowMenu;public String fixturePronunciationTarget,fixtureTranslationTarget;
public PlayerLyricsViewFragment(PlayerLyricsViewModel vm){h1=vm;}
public static class Adapter{public boolean d,e;public Observable a=new Observable();}public static class Observable{public int notifications;public void b(){notifications++;}}
public static class Binding{public View j0=new View();public androidx.recyclerview.widget.RecyclerView Y=new androidx.recyclerview.widget.RecyclerView();}public static class Controls{public boolean a0,b0;}
public void R2(SongInfoPtr p){
 a1=p;
 boolean translated=fixtureBindNativeTranslation&&p!=null&&p.get()!=null
    &&p.get().setTranslation(h1.getCurrentSystemLyricsLanguage());
 h1.translationAvailable.setValue(translated);
 h1.pronunciationAvailable.setValue(false);
 i0.d=translated;i0.e=false;g0.j0.setVisibility(translated?View.VISIBLE:View.GONE);
}
public boolean fixtureBindNativeTranslation,forceTranslationVisible;
public boolean F2(SongInfoPtr p){return false;}public boolean G2(SongInfoPtr p){return forceTranslationVisible;}
public void N2(SongInfoPtr p,boolean untimed){if(untimed){com.apple.android.music.player.M adapter=new com.apple.android.music.player.M();adapter.g=p.get().getAdamId();adapter.e="original first\noriginal second";g0.Y.adapter=adapter;}}
// Model only the audited callback-to-preference-to-selected-observer relationship.
// There is no host result publication or native pointer copy during this toggle.
public void fixtureBindMenuObservers(){
 com.apple.android.music.utils.AppSharedPreferences.pronunciationObserver=v->h1.pronunciationSelected.setValue(v);
 com.apple.android.music.utils.AppSharedPreferences.translationObserver=v->h1.translationSelected.setValue(v);
 h1.pronunciationSelected.listener=v->{i0.e=Boolean.TRUE.equals(v)&&Boolean.TRUE.equals(h1.pronunciationAvailable.getValue());i0.a.b();};
 h1.translationSelected.listener=v->{i0.d=Boolean.TRUE.equals(v)&&Boolean.TRUE.equals(h1.translationAvailable.getValue());i0.a.b();};
}
public static class FixtureMenu{
 public final FixtureMenuItem pronunciation,translation;
 public FixtureMenu(PlayerLyricsViewFragment owner,boolean pronounced,boolean translated){
  boolean p=Boolean.TRUE.equals(owner.h1.pronunciationSelected.getValue()),t=Boolean.TRUE.equals(owner.h1.translationSelected.getValue());
  pronunciation=new FixtureMenuItem(pronounced,p?"hide pronunciation":"show pronunciation",()->com.apple.android.music.utils.AppSharedPreferences.setLyricsPronunciationSelected(!Boolean.TRUE.equals(owner.h1.pronunciationSelected.getValue())));
  translation=new FixtureMenuItem(translated,t?"hide translation":"show translation",()->com.apple.android.music.utils.AppSharedPreferences.setLyricsTranslationSelected(!Boolean.TRUE.equals(owner.h1.translationSelected.getValue())));
 }
}
public static class FixtureMenuItem extends View{
 public final String title;public int callbacks;
 public FixtureMenuItem(boolean available,String label,Runnable action){title=label;setEnabled(available);setOnClickListener(v->{callbacks++;action.run();});}
}
}
''',
"com/apple/android/music/player/M.java": r'''
package com.apple.android.music.player;public class M{public String e;public long g;public int notifications;public void l(){notifications++;}}
''',
"com/apple/android/mediaservices/javanative/common/StringVector.java": r'''
package com.apple.android.mediaservices.javanative.common;
import java.util.*;
public class StringVector{
 public static class StringVectorNative{
  private final List<String> values;public boolean dead;
  public StringVectorNative(String...items){values=Arrays.asList(items);}
  private void check(){if(dead)throw new IllegalStateException("synthetic string vector used after release");}
  public long size(){check();return values.size();}public String get(long index){check();return values.get((int)index);}
  public void deallocate(){dead=true;}
 }
}
''',
"com/apple/android/music/playback/util/LocaleUtil.java": r'''
package com.apple.android.music.playback.util;
import com.apple.android.mediaservices.javanative.common.StringVector.StringVectorNative;
import de.robv.android.xposed.XposedBridge;
public class LocaleUtil{
 public static String fixtureSystemScript="zh-Hani";
 public static String matchToSystemLyricsScript(StringVectorNative offered){
  try{java.lang.reflect.Method m=LocaleUtil.class.getDeclaredMethod("matchToSystemLyricsScript",StringVectorNative.class);
   if(!XposedBridge.isOriginal(m))return (String)XposedBridge.invoke(m,null,offered);
  }catch(RuntimeException error){throw error;}catch(Exception error){throw new RuntimeException(error);}
  if(offered!=null)for(long i=0;i<offered.size();i++)if(fixtureSystemScript.equals(offered.get(i)))return offered.get(i);
  return null;
 }
}
''',
"com/apple/android/music/player/fragment/f0.java": r'''
package com.apple.android.music.player.fragment;
/** Synthetic contract for the audited user callback; not host implementation. */
public final class f0{
 public final android.widget.PopupWindow a;public final PlayerLyricsViewFragment b;
 public int calls;public boolean fixtureFailure;
 public f0(PlayerLyricsViewFragment owner,android.widget.PopupWindow popup){b=owner;a=popup;}
 public Object invoke(Object view){
  calls++;if(fixtureFailure)throw new IllegalStateException("synthetic callback failure");
  boolean wasOn=Boolean.TRUE.equals(b.h1.getPronunciationSelectedLiveResult().getValue());
  com.apple.android.music.utils.AppSharedPreferences.setLyricsPronunciationSelected(!wasOn);
  a.dismiss();return null;
 }
}
''',
"com/apple/android/music/player/fragment/g0.java": r'''
package com.apple.android.music.player.fragment;
/** Only audited field/method shapes and the branch gate are modelled. */
public final class g0{
 public final int a;public final Object b,c;public int calls;
 public g0(Object owner,Object popup,int branch){a=branch;b=popup;c=owner;}
 public Object invoke(Object view){
  calls++;if(a!=0)return null;
  PlayerLyricsViewFragment owner=(PlayerLyricsViewFragment)c;
  boolean wasOn=Boolean.TRUE.equals(owner.h1.getTranslationSelectedLiveResult().getValue());
  com.apple.android.music.utils.AppSharedPreferences.setLyricsTranslationSelected(!wasOn);
  ((android.widget.PopupWindow)b).dismiss();return null;
 }
}
''',
"com/apple/android/music/player/fragment/d0.java": r'''
package com.apple.android.music.player.fragment;
import android.view.View;
import com.apple.android.mediaservices.javanative.common.StringVector.StringVectorNative;
import com.apple.android.music.playback.util.LocaleUtil;
import com.apple.android.music.ttml.javanative.model.SongInfo;
import de.robv.android.xposed.XposedBridge;
/** Synthetic model of audited menu dependencies, not a copy of host implementation. */
public class d0 implements View.OnClickListener{
 public final PlayerLyricsViewFragment a;
 public d0(PlayerLyricsViewFragment owner){a=owner;}
 public void onClick(View trigger){
  try{java.lang.reflect.Method m=d0.class.getDeclaredMethod("onClick",View.class);
   if(!XposedBridge.isOriginal(m)){XposedBridge.invoke(m,this,trigger);return;}
  }catch(RuntimeException error){throw error;}catch(Exception error){throw new RuntimeException(error);}
  if(a.fixtureDuringMenu!=null)a.fixtureDuringMenu.run();
  SongInfo.SongInfoNative song=a.a1==null?null:a.a1.get();
  String pronunciation=null,translation=null;
  if(song!=null){
   StringVectorNative candidates=song.getPronunciationLanguages();
   try{pronunciation=LocaleUtil.matchToSystemLyricsScript(candidates);candidates.size();}finally{candidates.deallocate();}
   translation=a.h1.getCurrentSystemLyricsLanguage();
  }
  a.fixturePronunciationTarget=pronunciation;a.fixtureTranslationTarget=translation;
  if(a.fixtureThrowMenu)throw new IllegalStateException("synthetic menu construction failure");
  // Native menu availability reads these material queries, not availability LiveData.
  a.fixtureMenu=new PlayerLyricsViewFragment.FixtureMenu(a,pronunciation!=null,song!=null&&song.hasTranslation(translation));
  a.g1=new android.widget.PopupWindow();
 }
 public static String fixtureScript(String...offered){
  StringVectorNative vector=new StringVectorNative(offered);
  try{String result=LocaleUtil.matchToSystemLyricsScript(vector);vector.size();return result;}finally{vector.deallocate();}
 }
}
''',
"com/apple/android/music/lyrics/StaticLyricsViewModel.java": r'''
package com.apple.android.music.lyrics;public class StaticLyricsViewModel{public String[] lyrics,translations;public void setLyrics(String[] l,String[] t){lyrics=l;translations=t;}}
''',
"com/apple/android/music/lyrics/a.java": r'''
package com.apple.android.music.lyrics;public class a{
public String[] g,h;public boolean boundTranslation;
public void p(androidx.recyclerview.widget.RecyclerView.D holder,int position){boundTranslation=h!=null&&com.apple.android.music.utils.AppSharedPreferences.isLyricsTranslationSelected();}}
''',
"com/apple/android/music/lyrics/StaticLyricsFragment.java": r'''
package com.apple.android.music.lyrics;
import com.apple.android.music.player.viewmodel.PlayerLyricsViewModel;import com.apple.android.music.model.PlaybackItem;import com.apple.android.music.ttml.javanative.model.SongInfo;
public class StaticLyricsFragment{public PlayerLyricsViewModel h,other;public String otherTarget;public boolean fail;public SongInfo.SongInfoPtr j;public PlaybackItem a;public StaticLyricsViewModel g=new StaticLyricsViewModel();public com.apple.android.music.lyrics.a e=new com.apple.android.music.lyrics.a();
public StaticLyricsFragment(PlayerLyricsViewModel vm,PlaybackItem item){h=vm;a=item;}
public static void w1(StaticLyricsFragment f,SongInfo.SongInfoPtr ptr){f.j=ptr;String target=f.h.getCurrentSystemLyricsLanguage();boolean translated=ptr.get().setTranslation(target);
String[] originals={"original first","original second"},translations=translated?new String[]{"translated first","translated second"}:null;f.g.setLyrics(originals,translations);f.e.g=originals;f.e.h=translations;if(f.other!=null)f.otherTarget=f.other.getCurrentSystemLyricsLanguage();if(f.fail)throw new IllegalStateException("synthetic view failure");}
public void onPrepareOptionsMenu(android.view.Menu menu){menu.visible=j!=null&&j.get().setTranslation(h.getCurrentSystemLyricsLanguage());menu.selected=com.apple.android.music.utils.AppSharedPreferences.isLyricsTranslationSelected();}
public void onResume(){}public void onDestroy(){}
}
''',
"com/apple/android/music/utils/AppSharedPreferences.java": r'''
package com.apple.android.music.utils;import de.robv.android.xposed.XposedBridge;
public class AppSharedPreferences{public static boolean translated=true,pronounced=true;public static int writes,pronunciationWrites;
public static java.util.function.Consumer<Boolean> pronunciationObserver,translationObserver;
public static boolean isLyricsPronunciationSelected(){return pronounced;}
public static void setLyricsPronunciationSelected(boolean value){pronunciationWrites++;pronounced=value;if(pronunciationObserver!=null)pronunciationObserver.accept(value);}
public static boolean isLyricsTranslationSelected(){try{java.lang.reflect.Method m=AppSharedPreferences.class.getDeclaredMethod("isLyricsTranslationSelected");if(!XposedBridge.isOriginal(m))return (Boolean)XposedBridge.invoke(m,null);}catch(Exception e){throw new RuntimeException(e);}return translated;}
public static void setLyricsTranslationSelected(boolean value){try{java.lang.reflect.Method m=AppSharedPreferences.class.getDeclaredMethod("setLyricsTranslationSelected",boolean.class);if(!XposedBridge.isOriginal(m)){XposedBridge.invoke(m,null,value);return;}}catch(Exception e){throw new RuntimeException(e);}writes++;translated=value;if(translationObserver!=null)translationObserver.accept(value);}}
''',
"com/apple/android/music/ttml/javanative/model/SongInfo.java": r'''
package com.apple.android.music.ttml.javanative.model;
import java.util.*;
public class SongInfo{
public static class Owned{
 private static final java.util.concurrent.atomic.AtomicLong addresses=new java.util.concurrent.atomic.AtomicLong(100);
 public volatile boolean dead;public long fixtureAddress=addresses.incrementAndGet();
 public long address(){return dead?0:fixtureAddress;}
 protected boolean fixtureDispatch(String name,Class<?>[] types,Object...args){
  try{java.lang.reflect.Method method=getClass().getMethod(name,types);
   if(de.robv.android.xposed.XposedBridge.isOriginal(method)||!de.robv.android.xposed.XposedBridge.hooks.containsKey(method))return false;
   de.robv.android.xposed.XposedBridge.invoke(method,this,args);return true;
  }catch(RuntimeException error){throw error;}catch(Exception error){throw new RuntimeException(error);}
 }
 public void close(){if(fixtureDispatch("close",new Class<?>[0]))return;deallocate();}
 public void deallocate(boolean value){if(fixtureDispatch("deallocate",new Class<?>[]{boolean.class},value))return;if(value)deallocate();}
 public void deallocate(){if(fixtureDispatch("deallocate",new Class<?>[0]))return;dead=true;}
 void check(){if(dead)throw new IllegalStateException("synthetic owned pointer used after release");}
}
public static class SongInfoPtr extends Owned{final SongInfoNative song;public volatile java.util.concurrent.CountDownLatch fixtureReleased;public SongInfoPtr(SongInfoNative s){song=s;s.fixturePointer=this;cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.record("pointer_created","pointer="+cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.ref(this));}public SongInfoNative get(){check();return song;}public void deallocate(){if(fixtureDispatch("deallocate",new Class<?>[0]))return;super.deallocate();java.util.concurrent.CountDownLatch signal=fixtureReleased;if(signal!=null)signal.countDown();cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.record("pointer_released","pointer="+cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.ref(this));}}
public static class Strings extends com.apple.android.mediaservices.javanative.common.StringVector.StringVectorNative{public Strings(String...v){super(v);}}
public static class Vector extends Owned{final List<Object> items;public Vector(Object...v){items=Arrays.asList(v);}public long size(){check();return items.size();}public Object get(long i){check();return items.get((int)i);}}
public static class Ref extends Owned{final Object value;public Ref(Object v){value=v;}public Object get(){check();return value;}}
public static class Timing extends Owned{final int clock;Timing(int c){clock=c;}public int getBegin(){check();return clock;}public int getEnd(){check();return clock+500;}}
public static class Word extends Timing{final SongInfoNative song;Word(int c,SongInfoNative s){super(c);song=s;}public int getWordId(){return 1;}public String getHtmlLineText(){return song!=null&&song.data.contains("native-changed-word")?"changed word":"original word";}}
public static class PronunciationWord extends Timing{
 final SongInfoNative song;PronunciationWord(int c,SongInfoNative s){super(c+s.fixturePronunciationWordOffset);song=s;}
 public int getWordId(){return 1;}public String getHtmlLineText(){return song.fixturePronunciationWordText.isEmpty()?"fixture pronunciation "+song.pronunciation:song.fixturePronunciationWordText;}
}
public static class Line extends Timing{
 final SongInfoNative song;Line(int c,SongInfoNative s){super(c);song=s;}public int getLineId(){return 1;}
 public Vector getWords(){return song!=null&&song.data.contains("native-empty-words")?new Vector():new Vector(new Ref(new Word(clock,song)));}
  public Vector getPronunciationWords(){
   if(song==null||song.pronunciation.isEmpty()||song.fixtureEmptyPronunciation||song.data.contains("native-empty-track")||song.data.contains("native-blank-track"))return new Vector();
   if(!song.data.contains("<transliteration ")&&!song.data.contains("native-track-content"))return new Vector();
   return new Vector(new Ref(new PronunciationWord(clock,song)));
  }
 public String getHtmlLineText(){return song!=null&&song.data.contains("native-changed-line")?"changed line":"original line";}
 public String getHtmlTranslationLineText(){
  if(song==null||song.translation.isEmpty()||song.data.contains("native-empty-track"))return "";
  if(song.data.contains("native-blank-track"))return "<span>&nbsp;\u200B&#160;</span>";
  return song.data.contains("<translation ")||song.data.contains("native-track-content")?"fixture translation":"";
 }
 public String getHtmlPronunciationLineText(){
   if(song==null||song.pronunciation.isEmpty()||song.fixtureEmptyPronunciation||song.data.contains("native-empty-track"))return "";
  if(song.data.contains("native-blank-track"))return "<span>&nbsp;\u200B&#xA0;</span>";
   if(song.data.contains("native-word-only-pronunciation"))return "";
   if(!song.fixturePronunciationText.isEmpty())return song.fixturePronunciationText;
   return song.data.contains("<transliteration ")||song.data.contains("native-track-content")?"fixture pronunciation "+song.pronunciation:"";
 }
}
public static class Section extends Timing{final SongInfoNative song;Section(int c,SongInfoNative s){super(c);song=s;}public Vector getLines(){return new Vector(new Ref(new Line(clock,song)));}}
public static class SongInfoNative extends Owned{
public SongInfoPtr fixturePointer;
public String fixturePronunciationText="",fixturePronunciationWordText="";
public int fixturePronunciationWordOffset;public boolean fixtureEmptyPronunciation;
public long adam,queue;public String lyricsId="",translation="",script="",pronunciation="";public final String data;public int translationSets,scriptSets,scriptChecks,scriptResets;
public static volatile long fixtureDefaultAdam;
public static final java.util.concurrent.atomic.AtomicInteger fixtureAdamWrites=new java.util.concurrent.atomic.AtomicInteger();
private boolean fixtureAdamAssigned,fixtureQueueAssigned;
public SongInfoNative(String d){data=d;adam=fixtureDefaultAdam;queue=fixtureDefaultAdam;}
public long getAdamId(){if(!fixtureAdamAssigned)throw new AssertionError("uninitialized native AdamId read");return adam;}
public long getQueueId(){if(!fixtureQueueAssigned)throw new AssertionError("uninitialized native QueueId read");return queue;}
public void setAdamId(long id){fixtureAdamAssigned=true;fixtureAdamWrites.incrementAndGet();adam=data.contains("adam-assignment-rejected")?999:id;}
public void setQueueId(long q){fixtureQueueAssigned=true;queue=data.contains("queue-assignment-rejected")?999:q;com.apple.android.music.ttml.javanative.TTMLParser.TTMLParserNative.atQueue(this,q);}public void setLyricsId(String id){lyricsId=id;}
public String getLanguage(){if(data.contains("xml:lang=\"ja\""))return "ja";if(data.contains("unified-source-ja"))return "ja";if(data.contains("unified-source-ko"))return "ko";if(data.contains("original-script-hant"))return "zh-Hant";if(data.contains("original-script-hans"))return "zh-Hans";if(data.contains("original-script-region"))return "zh-TW";if(data.contains("original-script-malformed"))return "zh_Hant";return "en";}public String getScript(){return script;}public int getDuration(){return 1000;}public long getTiming(){return 1;}public Vector getSections(){return new Vector(new Ref(new Section(data.contains("changed-clock")?99:0,this)));}
public String getTranslation(){return translation;}public Strings generateLegacyLyricsLines(String ignored){return new Strings("original first","original second");}
public Strings generateLegacyLyricsLinesTranslations(String language,String ignored){return hasTranslation(language)?new Strings("translated first","translated second"):new Strings();}
// XML attribute order is irrelevant to the real parser. A literal
// '<translation xml:lang=' check hides existing-track replacement regressions.
private boolean fixtureTrackLanguage(String element,String language){
 if(!data.contains("<tt")||data.contains("<!DOCTYPE")||data.contains("<!ENTITY"))return false;
 try{
  javax.xml.parsers.DocumentBuilderFactory factory=javax.xml.parsers.DocumentBuilderFactory.newInstance();
  factory.setNamespaceAware(true);factory.setExpandEntityReferences(false);
  org.w3c.dom.Document xml=factory.newDocumentBuilder().parse(new org.xml.sax.InputSource(new java.io.StringReader(data)));
  org.w3c.dom.NodeList tracks=xml.getElementsByTagNameNS("*",element);
  for(int i=0;i<tracks.getLength();i++)if(language.equals(((org.w3c.dom.Element)tracks.item(i))
      .getAttributeNS("http://www.w3.org/XML/1998/namespace","lang")))return true;
 }catch(Exception invalid){return false;}
 return false;
}
public Strings getTranslationLanguages(){if(fixtureTrackLanguage("translation","zh-Hans"))return new Strings("zh-Hans");if(fixtureTrackLanguage("translation","zh-Hant"))return new Strings("zh-Hant");if(data.contains("unified-no-translation"))return new Strings();if(data.contains("menu-translation-zh-only"))return new Strings("zh-Hans");if(data.contains("unified-source-"))return new Strings("zh-Hans","en-US");return data.contains("missing")?new Strings("de"):new Strings("fr","en-US");}
public Strings getScriptLanguages(){if(data.contains("original-script-noextras"))return new Strings();if(data.contains("original-script-hant"))return new Strings("zh-Hans");if(data.contains("original-script-hans"))return new Strings("zh-Hant");return new Strings("en-Latn","zh-Hant");}public Strings getPronunciationLanguages(){if(data.contains("native-two-pronunciations"))return new Strings("en-Latn","ja-Latn");if(fixtureTrackLanguage("transliteration","ja-Latn"))return new Strings("ja-Latn");if(data.contains("menu-no-pronunciation"))return new Strings();if(data.contains("unified-source-ja")||data.contains("unified-source-ko"))return new Strings("ja-Latn","ko-Latn");return new Strings("en-Latn");}
public boolean hasTranslation(String s){if(fixtureTrackLanguage("translation","zh-Hans"))return "zh-Hans".equals(s);if(fixtureTrackLanguage("translation","zh-Hant"))return "zh-Hant".equals(s);if(data.contains("unified-no-translation"))return false;if(data.contains("menu-translation-zh-only"))return "zh-Hans".equals(s);if(data.contains("unified-source-"))return s.equals("zh-Hans")||s.equals("en-US");return !data.contains("missing")&&(s.equals("fr")||s.equals("en-US"));}
public boolean hasScript(String s){scriptChecks++;if(data.contains("original-script-noextras"))return false;if(data.contains("original-script-hant"))return s.equals("zh-Hans");if(data.contains("original-script-hans"))return s.equals("zh-Hant");return s.equals("en-Latn")||s.equals("zh-Hant");}public boolean hasPronunciation(String s){if(data.contains("native-two-pronunciations"))return s.equals("en-Latn")||s.equals("ja-Latn");if(fixtureTrackLanguage("transliteration","ja-Latn"))return "ja-Latn".equals(s);if(data.contains("menu-no-pronunciation"))return false;if(data.contains("unified-source-ja")||data.contains("unified-source-ko"))return s.equals("ja-Latn")||s.equals("ko-Latn");return s.equals("en-Latn");}
public boolean setTranslation(String s){translationSets++;if(data.contains("reject")&&!data.contains("native-pronunciation-rejected"))return false;if(!hasTranslation(s))return false;if(!data.contains("native-selection-noeffect"))translation=s;return true;}
private Boolean fixtureSelection(String name,String value){
 try{java.lang.reflect.Method method=SongInfoNative.class.getDeclaredMethod(name,String.class);
  if(de.robv.android.xposed.XposedBridge.isOriginal(method)||!de.robv.android.xposed.XposedBridge.hooks.containsKey(method))return null;
  return (Boolean)de.robv.android.xposed.XposedBridge.invoke(method,this,value);
 }catch(RuntimeException error){throw error;}catch(Exception error){throw new RuntimeException(error);}
}
public boolean setScript(String s){
 Boolean intercepted=fixtureSelection("setScript",s);if(intercepted!=null)return intercepted;
 scriptSets++;if(s.isEmpty()){scriptResets++;if(data.contains("script-reset-reject"))return false;if(data.contains("script-reset-noeffect"))return true;script="";return true;}if(!hasScript(s))return false;script=s;return true;
}
public boolean setPronunciation(String s){
 Boolean intercepted=fixtureSelection("setPronunciation",s);if(intercepted!=null)return intercepted;
 if(data.contains("native-pronunciation-throws"))throw new IllegalStateException("synthetic native pronunciation setter failed");
 if(data.contains("native-pronunciation-rejected")||data.contains("menu-selection-rejected")||!hasPronunciation(s))return false;
 if(!data.contains("native-selection-noeffect"))pronunciation=s;return true;
}
}
}
''',
"com/apple/android/music/ttml/javanative/model/LyricsLine.java": r'''
package com.apple.android.music.ttml.javanative.model;
public class LyricsLine{public static class LyricsLineNative extends SongInfo.Line{public LyricsLineNative(){super(0,null);}}}
''',
"com/apple/android/music/ttml/javanative/model/LyricsWord.java": r'''
package com.apple.android.music.ttml.javanative.model;
public class LyricsWord{public static class LyricsWordNative extends SongInfo.Word{public LyricsWordNative(){super(0,null);}}}
''',
"com/apple/android/music/ttml/javanative/TTMLParser.java": r'''
package com.apple.android.music.ttml.javanative;
import com.apple.android.music.ttml.javanative.model.SongInfo;
import java.util.concurrent.*;
public class TTMLParser{public static class TTMLParserNative extends SongInfo.Owned{
private static final ConcurrentHashMap<Long,ParseGate> gates=new ConcurrentHashMap<>();
// Observation-only legacy probe. Tests must never use this to own another parse's pointer.
public static volatile SongInfo.SongInfoPtr last;
public static final class ParseGate implements AutoCloseable{
 public final long queue;
 public final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1),deallocated=new CountDownLatch(1);
 private volatile SongInfo.SongInfoPtr pointer;
 private ParseGate(long queue){this.queue=queue;}
 public SongInfo.SongInfoPtr pointer(){SongInfo.SongInfoPtr value=pointer;if(value==null)throw new AssertionError("parser gate has not captured its pointer");return value;}
 private void capture(SongInfo.SongInfoNative song){
  synchronized(this){if(pointer!=null)return;pointer=song.fixturePointer;if(pointer==null)throw new AssertionError("parser pointer missing");pointer.fixtureReleased=deallocated;}
  cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.record("parse_gate_entered","queue="+queue+" pointer="+cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.ref(pointer));
  entered.countDown();
  try{if(!release.await(2,TimeUnit.SECONDS))throw new AssertionError("test parser timed out");}
  catch(InterruptedException error){Thread.currentThread().interrupt();throw new AssertionError("parser gate interrupted",error);}
 }
 public void close(){release.countDown();gates.remove(queue,this);}
}
public static ParseGate blockQueue(long queue){
 ParseGate gate=new ParseGate(queue);if(gates.putIfAbsent(queue,gate)!=null)throw new AssertionError("duplicate parser queue gate");return gate;
}
public static void atQueue(SongInfo.SongInfoNative song,long queue){ParseGate gate=gates.get(queue);if(gate!=null)gate.capture(song);}
public static boolean hasBlockedParse(){for(ParseGate gate:gates.values())if(gate.entered.getCount()==0&&gate.release.getCount()!=0)return true;return false;}
public TTMLParserNative(){}public SongInfo.SongInfoPtr songInfoFromTTML(String text){
 try{
  java.lang.reflect.Method method=TTMLParserNative.class.getDeclaredMethod("songInfoFromTTML",String.class);
  if(!de.robv.android.xposed.XposedBridge.isOriginal(method))
   return (SongInfo.SongInfoPtr)de.robv.android.xposed.XposedBridge.invoke(method,this,text);
 }catch(RuntimeException error){throw error;}catch(Exception error){throw new RuntimeException(error);}
 if(text.contains("parse-error"))throw new IllegalArgumentException("synthetic parser rejection");
 if(text.contains("reject-external-aux")&&text.contains("<translations>"))
  throw new IllegalArgumentException("synthetic native parser rejected auxiliary tracks");
 cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.record("parser_enter","previous="+cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.ref(last));
 SongInfo.SongInfoPtr parsed=new SongInfo.SongInfoPtr(new SongInfo.SongInfoNative(text));last=parsed;
 cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.record("parser_return","owned_pointer="+cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics.ref(parsed));
 return parsed;
}}}
''',

}

for name, text in fixtures.items():
    target = src / name
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(text)
module = Path("app/src/main/java/cn/cxits/amenhancer")
production = [module / (name + ".java") for name in (
    "ContentLanguageTrace", "ContentLanguagePolicy", "ContentLanguageCache", "ContentLanguageLyricsPolicy", "ContentLanguageLyricsCache",
    "ContentLanguageLyricsNative", "ContentLanguageLyricsHooks", "ContentLanguageLyricsStaticHooks",
    "ContentLanguageExternalLyricsDocument", "ContentLanguageExternalLyricsWords", "ContentLanguageExternalLyricsKana", "ContentLanguageExternalLyricsQrcCodec",
    "ContentLanguageExternalLyricsProvider", "ContentLanguageExternalLyrics")]
# The same menu regression can compile against an older production tree that
# does not contain or install this adapter; it must then fail on menu behavior.
menu_adapter = module / "ContentLanguageLyricsMenuHooks.java"
if menu_adapter.exists():
    production.append(menu_adapter)
sources = [*src.rglob("*.java"), *production, Path("tests/ContentLanguageLyricsTests.java"), Path("tests/ContentLanguageLyricsOwnershipTests.java"), Path("tests/ContentLanguageLyricsFixtureDiagnostics.java"), Path("tests/ContentLanguageAutomaticLyricsTests.java"), Path("tests/ContentLanguageUnifiedLyricsTests.java"), Path("tests/ContentLanguageUnifiedAcquisitionTests.java"), Path("tests/ContentLanguageLyricsMenuTests.java"), Path("tests/ContentLanguageExternalLyricsDocumentTests.java"), Path("tests/ContentLanguageExternalLyricsProviderTests.java"), Path("tests/ContentLanguageExternalLyricsLiveProbe.java"), Path("tests/ContentLanguageHostNativeTranslationTests.java"), Path("tests/ContentLanguageLyricsNativeSourceTests.java"), Path("tests/ContentLanguagePronunciationLifetimeTests.java"), Path("tests/ContentLanguageExternalLyricsWordsTests.java"), Path("tests/ContentLanguageExternalLyricsKanaTests.java")]
compiler = [shutil.which("javac")] if shutil.which("javac") else ["java", "com.sun.tools.javac.Main"]
subprocess.run([*compiler, "--release", "8", "-encoding", "UTF-8", "-d", str(classes), *map(str, sources)], check=True)
# A cache hit from an earlier fixture run must never masquerade as an
# uncached first-load result. Keep one fresh, isolated disk per invocation.
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageExternalLyricsKanaTests"], check=True)
with tempfile.TemporaryDirectory(prefix="lyrics-test-", dir=root) as scratch:
    test_disk = Path(scratch)
    subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageLyricsNativeSourceTests"], check=True)
    subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguagePronunciationLifetimeTests"], check=True)
    subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageExternalLyricsWordsTests"], check=True)
    subprocess.run(["java", "-Damenhancer.externalLyrics.disableNetwork=true", "-cp", str(classes),
                    "cn.cxits.amenhancer.ContentLanguageExternalLyricsDocumentTests"], check=True)
    subprocess.run(["java", "-cp", str(classes),
                    "cn.cxits.amenhancer.ContentLanguageExternalLyricsProviderTests",
                    str(test_disk / "provider-disk")], check=True)
    subprocess.run(["java", "-cp", str(classes),
                    "cn.cxits.amenhancer.ContentLanguageHostNativeTranslationTests",
                    str(test_disk / "host-native-translation")], check=True)
    if args.case == "all":
        subprocess.run(["java", "-Damenhancer.externalLyrics.disableNetwork=true", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageAutomaticLyricsTests", str(test_disk / "automatic-disk")], check=True)
        subprocess.run(["java", "-Damenhancer.externalLyrics.disableNetwork=true", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageUnifiedLyricsTests"], check=True)
        subprocess.run(["java", "-Damenhancer.externalLyrics.disableNetwork=true", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageUnifiedAcquisitionTests", str(test_disk / "unified-disk")], check=True)
        subprocess.run(["java", "-Damenhancer.externalLyrics.disableNetwork=true", "-Damenhancer.fixtureOverlapRefresh=true", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageLyricsFixtureDiagnostics", str(test_disk / "disk")], check=True)
        subprocess.run(["java", "-Damenhancer.externalLyrics.disableNetwork=true", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageLyricsOwnershipTests", str(test_disk / "ownership-disk")], check=True)
    subprocess.run(["java", "-Damenhancer.externalLyrics.disableNetwork=true", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageLyricsMenuTests", str(test_disk / "menu-disk")], check=True)
