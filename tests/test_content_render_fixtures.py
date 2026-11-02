#!/usr/bin/env python3
"""Exercise production renderer hooks against synthetic, audited-shape host contracts.
No network, account, emulator, Apple implementation or runtime acceptance.
"""
from pathlib import Path
import argparse, shutil, subprocess
parser=argparse.ArgumentParser();parser.add_argument("--build-dir",default="build/content-render-fixtures");parser.add_argument("--render",default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageRenderHooks.java");parser.add_argument("--case",choices=("all","search-source","reobserve","paged-in-place"),default="all");args=parser.parse_args()
root=Path(args.build_dir); src=root/'src'; classes=root/'classes'
if root.exists(): shutil.rmtree(root)
src.mkdir(parents=True); classes.mkdir()
fixtures={
'android/graphics/Rect.java':r'''package android.graphics;public class Rect{}''',
'android/view/ViewTreeObserver.java':r'''package android.view;import java.util.*;public class ViewTreeObserver{public interface OnPreDrawListener{boolean onPreDraw();}public final List<OnPreDrawListener> listeners=new ArrayList<>();public boolean isAlive(){return true;}public void addOnPreDrawListener(OnPreDrawListener x){listeners.add(x);}public void removeOnPreDrawListener(OnPreDrawListener x){listeners.remove(x);}public void draw(){for(OnPreDrawListener x:new ArrayList<>(listeners))if(!x.onPreDraw())throw new AssertionError("module canceled drawing");}}''',
'android/content/Context.java':r'''package android.content; public class Context {public String version,pkg="com.apple.android.music";public Context(String version){this.version=version;}public String getPackageName(){return pkg;}public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager(version);}}''',
'android/content/pm/PackageInfo.java':r'''package android.content.pm;public class PackageInfo{public String versionName;}''',
'android/content/pm/PackageManager.java':r'''package android.content.pm;public class PackageManager{public static int reads;private final String version;public PackageManager(String v){version=v;}public PackageInfo getPackageInfo(String p,int flags){reads++;PackageInfo i=new PackageInfo();i.versionName=version;return i;}}''',
'android/app/Application.java':r'''package android.app;public class Application{protected void attach(android.content.Context context){}}''',
'cn/cxits/amenhancer/HostRuntime.java':r'''package cn.cxits.amenhancer;final class HostRuntime{static android.content.Context context;}''',
'android/os/Looper.java':r'''package android.os; public final class Looper {private static final Thread main=Thread.currentThread();private static final Looper value=new Looper();public static Looper getMainLooper(){return value;}public static Looper myLooper(){return Thread.currentThread()==main?value:null;}}''',
'android/os/Handler.java':r'''package android.os;import java.util.concurrent.*;public final class Handler{static final ConcurrentLinkedQueue<Runnable> q=new ConcurrentLinkedQueue<>();public static final java.util.List<Long> delays=new CopyOnWriteArrayList<>();public Handler(Looper l){}public boolean post(Runnable r){return postDelayed(r,0);}public boolean postDelayed(Runnable r,long d){delays.add(d);q.add(r);return true;}public void removeCallbacks(Runnable r){while(q.remove(r)){}}public static Runnable take(){return q.poll();}public static void one(){Runnable r=take();if(r!=null)r.run();}public static void drain(){int n=0;Runnable r;while((r=q.poll())!=null){if(++n>500)throw new AssertionError("refresh loop");r.run();}}public static int size(){return q.size();}}''',
'android/view/View.java':r'''package android.view;import java.util.*;public class View{public int position;public static final int VISIBLE=0;public int windowVisibility;public boolean onscreen=true;private final ViewTreeObserver tree=new ViewTreeObserver();public int getWindowVisibility(){return windowVisibility;}public boolean getGlobalVisibleRect(android.graphics.Rect rect){return onscreen;}public ViewTreeObserver getViewTreeObserver(){return tree;}public boolean attached=true,shown=true;private final List<OnAttachStateChangeListener> listeners=new ArrayList<>();public boolean isAttachedToWindow(){return attached;}public boolean isShown(){return shown;}public void addOnAttachStateChangeListener(OnAttachStateChangeListener l){listeners.add(l);}public void removeOnAttachStateChangeListener(OnAttachStateChangeListener l){listeners.remove(l);}public int attachListenerCount(){return listeners.size();}public void attach(boolean b){attached=b;for(OnAttachStateChangeListener l:new ArrayList<>(listeners))if(b)l.onViewAttachedToWindow(this);else l.onViewDetachedFromWindow(this);}public interface OnAttachStateChangeListener{void onViewAttachedToWindow(View v);void onViewDetachedFromWindow(View v);}}''',
'androidx/recyclerview/widget/RecyclerView.java':r'''package androidx.recyclerview.widget;import android.view.View;import java.util.*;public class RecyclerView extends View{public static class f{public int notifications,illegalCalls,count=10;public boolean allowed;public Runnable rebind;public final List<Integer> notified=new ArrayList<>();public int i(){return count;}public void notifyDataSetChanged(){illegalCalls++;throw new IllegalStateException("Epoxy direct notify forbidden");}public void notifySingle(int p){if(!allowed)throw new IllegalStateException("Epoxy notification guard");if(p<0||p>=count)throw new IndexOutOfBoundsException();notifications++;notified.add(p);if(rebind!=null)rebind.run();}}public static class Adapter extends f{}private f adapter;public final List<View> children=new ArrayList<>();public RecyclerView(){children.add(new View());}public f getAdapter(){return adapter;}public void setAdapter(f a){adapter=a;}public int getChildCount(){return children.size();}public View getChildAt(int i){return children.get(i);}public static int M(View child){return child.position;}}''',
'de/robv/android/xposed/XC_MethodHook.java':r'''package de.robv.android.xposed;import java.lang.reflect.*;import java.util.*;public class XC_MethodHook{protected void beforeHookedMethod(MethodHookParam p)throws Throwable{}protected void afterHookedMethod(MethodHookParam p)throws Throwable{}public static class MethodHookParam{public Object thisObject;public Object[] args;public Member method;Object result;Throwable error;private final Map<String,Object> extras=new HashMap<>();public Object getResult(){return result;}public void setResult(Object v){result=v;error=null;}public boolean hasThrowable(){return error!=null;}public void setObjectExtra(String k,Object v){extras.put(k,v);}public Object getObjectExtra(String k){return extras.get(k);}}}''',
'de/robv/android/xposed/XposedBridge.java':r'''package de.robv.android.xposed;import java.lang.reflect.*;import java.util.*;public final class XposedBridge{public static final Map<Method,XC_MethodHook> hooks=new HashMap<>();public static Object hookMethod(Member m,XC_MethodHook h){if(hooks.put((Method)m,h)!=null)throw new AssertionError("duplicate hook");return h;}public static Object invoke(Method m,Object o,Object...args)throws Exception{XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.method=m;p.thisObject=o;p.args=args;XC_MethodHook h=hooks.get(m);try{if(h!=null)h.beforeHookedMethod(p);try{m.setAccessible(true);p.result=m.invoke(o,p.args);}catch(InvocationTargetException e){p.error=e.getCause();}if(h!=null)h.afterHookedMethod(p);if(p.error!=null)throw p.error;return p.result;}catch(Exception e){throw e;}catch(Error e){throw e;}catch(Throwable e){throw new RuntimeException(e);}}}''',
'cn/cxits/amenhancer/ContentLanguageHeaderDisplayHooks.java':r'''package cn.cxits.amenhancer;final class ContentLanguageHeaderDisplayHooks{static int installs,refreshes;static void installVerified653(ClassLoader l){installs++;}static void refreshAttached(){refreshes++;}}''',
'cn/cxits/amenhancer/ContentLanguageBiographyDisplayHooks.java':r'''package cn.cxits.amenhancer;final class ContentLanguageBiographyDisplayHooks{static int installs,refreshes;static void installVerified653(ClassLoader l){installs++;}static void refreshAttached(){refreshes++;}}''',
'cn/cxits/amenhancer/ContentLanguageLibraryDisplayHooks.java':r'''package cn.cxits.amenhancer;final class ContentLanguageLibraryDisplayHooks{static int installs,refreshes;static void installVerified653(ClassLoader l){installs++;}static void refreshAttached(long revision){refreshes++;}}''',
'cn/cxits/amenhancer/ContentLanguageLibraryRows.java':r'''package cn.cxits.amenhancer;final class ContentLanguageLibraryRows{static int installs,refreshes;static void installVerified653(ClassLoader l,android.content.Context c){installs++;}static int refreshAttached(){refreshes++;return 1;}}''',
'cn/cxits/amenhancer/ContentLanguageVisibleRows.java':r'''package cn.cxits.amenhancer;final class ContentLanguageVisibleRows{static int installs,refreshes;static void installVerified653(ClassLoader l,android.content.Context c){installs++;}static int refreshAttached(){refreshes++;return 1;}}''',
'cn/cxits/amenhancer/ContentLanguagePagedRows.java':r'''package cn.cxits.amenhancer;final class ContentLanguagePagedRows{static int installs,refreshes,validations;static Object supportedController,lastController,lastAdapter;static android.content.Context context;static java.util.List<android.view.View> lastVisible;static boolean installVerified653(ClassLoader loader){installs++;return true;}static boolean installVerified653(ClassLoader loader,android.content.Context current){context=current;return installVerified653(loader);}static void refreshAttached(){refreshes++;}static boolean canRefreshPageInPlace(Object controller,Object adapter,java.util.List<android.view.View> visible){validations++;lastController=controller;lastAdapter=adapter;lastVisible=new java.util.ArrayList<>(visible);return controller==supportedController;}}''',
'cn/cxits/amenhancer/ContentLanguageQueueDisplayHooks.java':r'''package cn.cxits.amenhancer;final class ContentLanguageQueueDisplayHooks{static int installs;static android.content.Context context;static void installVerified653(ClassLoader l,android.content.Context c){installs++;context=c;}}''',
'cn/cxits/amenhancer/ContentLanguageArtistOriginHooks.java':r'''package cn.cxits.amenhancer;final class ContentLanguageArtistOriginHooks{static void installVerified653(ClassLoader l){}static boolean isCatalogOrigin(Object owner,String id,String[] raw){return false;}}''',
'cn/cxits/amenhancer/ContentLanguageRuntime.java':r'''package cn.cxits.amenhancer;final class ContentLanguageRuntime{static volatile boolean audited=true;static volatile long generation=1;static boolean isAuditedHost(){return audited;}static long projectionGeneration(){return generation;}static long sourceGeneration(){return generation;}}''',
'cn/cxits/amenhancer/ContentLanguageTrace.java':r'''package cn.cxits.amenhancer;import java.util.*;final class ContentLanguageTrace{static final List<String> errors=new ArrayList<>();static final List<String> events=new ArrayList<>();static synchronized void event(String event,String...kv){events.add(event+Arrays.toString(kv));}static synchronized void failure(String stage,Throwable t){errors.add(stage+":"+t.getClass().getSimpleName());}}''',
'cn/cxits/amenhancer/ContentLanguageDisplayHooks.java':r'''
package cn.cxits.amenhancer;
import com.apple.android.music.mediaapi.models.MediaEntity;import java.util.Arrays;
final class ContentLanguageDisplayHooks {
 static int representativeInstalls;static void installRepresentative653(ClassLoader loader){representativeInstalls++;}
 static final ThreadLocal<Boolean> raw=new ThreadLocal<>();static Runnable duringProject;static int captures;static int projectReads;
 static <T> T withOriginalValues(java.util.concurrent.Callable<T> call)throws Exception{Boolean prior=raw.get();raw.set(Boolean.TRUE);try{return call.call();}finally{if(prior==null)raw.remove();else raw.set(prior);}}
 static final class Source{final Source prior;final java.util.function.Predicate<Object> guard;Source(Source p,java.util.function.Predicate<Object> g){prior=p;guard=g;}}
 static final ThreadLocal<Source> source=new ThreadLocal<>();
 static Object beginCatalogArtistSource(java.util.function.Predicate<Object> guard){Source s=new Source(source.get(),guard);source.set(s);return s;}
 static void endCatalogArtistSource(Object value){if(!(value instanceof Source)||source.get()!=value)return;Source prior=((Source)value).prior;if(prior==null)source.remove();else source.set(prior);}
 static boolean sourceAllows(MediaEntity e){Source s=source.get();return !e.needsCatalogSource||(s!=null&&s.guard!=null?s.guard.test(e):e.explicitSource||e.retainedSource);}
 static boolean renderAttributeAccessAllowed(){return !Boolean.TRUE.equals(raw.get());}
 static final class Proof{final MediaEntity owner;final Object attrs;final String id;final String[] labels;final long generation;
  Proof(MediaEntity e,Object attrs){owner=e;this.attrs=attrs;id=e.id;labels=e.attributes.raw.clone();generation=ContentLanguageRuntime.generation;}}
 static Object captureRenderedIdentity(Object owner,Object attrs){captures++;MediaEntity e=(MediaEntity)owner;
  return e.eligible&&e.attributes==attrs&&renderAttributeAccessAllowed()?new Proof(e,attrs):null;}
 static boolean sameRenderedIdentity(Object a,Object b){if(!(a instanceof Proof)||!(b instanceof Proof))return false;Proof x=(Proof)a,y=(Proof)b;
  return x.owner==y.owner&&x.attrs==y.attrs&&x.id.equals(y.id)&&x.generation==y.generation&&Arrays.equals(x.labels,y.labels);}
 static String projectRenderedAttribute(Object o,Object attrs,Object captured,String field,String original){
  projectReads++;
  MediaEntity e=(MediaEntity)o;if(!(captured instanceof Proof)||!e.eligible||e.attributes!=attrs||!renderAttributeAccessAllowed())return original;
  Proof p=(Proof)captured;if(p.owner!=e||p.attrs!=attrs||!p.id.equals(e.id)||p.generation!=ContentLanguageRuntime.generation||!Arrays.equals(p.labels,e.attributes.raw))return original;
  if(!sourceAllows(e))return original;
  if(field.equals("biography"))return e.targetBio;
  int n=field.equals("title")?0:field.equals("artist")?1:2;
  Runnable action=duringProject;if(action!=null){duringProject=null;action.run();}
  if(!sourceAllows(e))return original;
  return original.equals(e.attributes.raw[n])?e.target[n]:original;
 }
}
''',

'com/apple/android/music/mediaapi/models/internals/Attributes.java':r'''package com.apple.android.music.mediaapi.models.internals;public class Attributes{public String biography="<p>Official original</p>";public String getArtistBio(){return biography;}public String[] raw={"raw title","raw artist","raw album"};public String getName(){return raw[0];}public String getArtistName(){return raw[1];}public String getAlbumName(){return raw[2];}}''',
'com/apple/android/music/mediaapi/models/MediaEntity.java':r'''package com.apple.android.music.mediaapi.models;import com.apple.android.music.mediaapi.models.internals.Attributes;public class MediaEntity{public String id="resource-A";public String kind="songs";public String targetBio="<p>官方介绍</p>";public Attributes attributes=new Attributes();public String[] target={"目标曲名","目标艺人","目标专辑"};public boolean eligible=true,needsCatalogSource,explicitSource,retainedSource;public String getId(){return id;}public String getType(){return kind;}public Attributes getAttributes(){return attributes;}}''',
'com/apple/android/music/mediaapi/models/Album.java':r'''package com.apple.android.music.mediaapi.models;public class Album extends MediaEntity{}''',
'com/apple/android/music/mediaapi/models/internals/SearchResultsResponse.java':r'''package com.apple.android.music.mediaapi.models.internals;import java.util.*;import com.apple.android.music.mediaapi.models.MediaEntity;public final class SearchResultsResponse{public static class SearchSectionResultResponse{public List<MediaEntity> data;public SearchSectionResultResponse(MediaEntity...e){data=new ArrayList<>(Arrays.asList(e));}public List<MediaEntity> getData(){return data;}}}''',
'com/apple/android/music/common/D0.java':r'''package com.apple.android.music.common;public enum D0{INITIAL,LOAD_MORE}''',
'fixture/Render.java':r'''package fixture;import java.lang.reflect.*;import com.apple.android.music.mediaapi.models.*;import com.apple.android.music.mediaapi.models.internals.*;import de.robv.android.xposed.XposedBridge;public final class Render{public static Object call(Object o,String n,Class<?>[] t,Object...a){try{return XposedBridge.invoke(o.getClass().getMethod(n,t),o,a);}catch(RuntimeException e){throw e;}catch(Exception e){throw new RuntimeException(e);}}public static Attributes attrs(MediaEntity e){try{return (Attributes)XposedBridge.invoke(MediaEntity.class.getMethod("getAttributes"),e);}catch(Exception x){throw new RuntimeException(x);}}public static String draw(MediaEntity e){try{Attributes a=attrs(e);return XposedBridge.invoke(Attributes.class.getMethod("getName"),a)+"|"+XposedBridge.invoke(Attributes.class.getMethod("getArtistName"),a)+"|"+XposedBridge.invoke(Attributes.class.getMethod("getAlbumName"),a);}catch(RuntimeException x){throw x;}catch(Exception x){throw new RuntimeException(x);}}public static void typed(Object owner,Object...args){try{for(Method m:owner.getClass().getDeclaredMethods())if(m.getName().equals("buildModels")&&!m.isBridge()&&m.getParameterCount()==args.length){XposedBridge.invoke(m,owner,args);return;}throw new AssertionError("missing builder");}catch(RuntimeException e){throw e;}catch(Exception e){throw new RuntimeException(e);}}}''',
'com/airbnb/epoxy/s.java':r'''package com.airbnb.epoxy;public class s extends androidx.recyclerview.widget.RecyclerView.Adapter{}''',
'com/airbnb/epoxy/r.java':r'''package com.airbnb.epoxy;public class r{public final s adapter=new s();public int requests;public boolean pending;public s getAdapter(){return adapter;}public boolean hasPendingModelBuild(){return pending;}public void notifyModelChanged(int position){if(pending)throw new IllegalStateException("pending differ must not be canceled");adapter.allowed=true;try{adapter.notifySingle(position);}finally{adapter.allowed=false;}}public void requestModelBuild(){requests++;fixture.Render.call(this,"buildModels",new Class<?>[0]);}}''',
'com/airbnb/epoxy/Typed2EpoxyController.java':r'''package com.airbnb.epoxy;public class Typed2EpoxyController extends r{private Object data1,data2;public int dataCalls;public void setData(Object a,Object b){dataCalls++;data1=a;data2=b;fixture.Render.typed(this,a,b);}@Override public void requestModelBuild(){throw new IllegalStateException("use setData");}}''',
'com/airbnb/epoxy/Typed3EpoxyController.java':r'''package com.airbnb.epoxy;public class Typed3EpoxyController extends r{private Object data1,data2,data3;public int dataCalls;public void setData(Object a,Object b,Object c){dataCalls++;data1=a;data2=b;data3=c;fixture.Render.typed(this,a,b,c);}@Override public void requestModelBuild(){throw new IllegalStateException("use setData");}}''',
'com/apple/android/music/profiles/ArtistEpoxyController.java':r'''package com.apple.android.music.profiles;import java.util.*;import com.apple.android.music.mediaapi.models.*;public class ArtistEpoxyController extends com.airbnb.epoxy.Typed3EpoxyController{public int builds;public String rendered,renderedBio;public Runnable during;public void buildModels(MediaEntity e,boolean edit,Set<?> selection){builds++;if(during!=null)during.run();rendered=fixture.Render.draw(e);renderedBio=(String)fixture.Render.call(fixture.Render.attrs(e),"getArtistBio",new Class<?>[0]);}}''',
'com/apple/android/music/collection/mediaapi/controller/AlbumPageController.java':r'''package com.apple.android.music.collection.mediaapi.controller;import java.util.*;import com.apple.android.music.mediaapi.models.*;public class AlbumPageController extends com.airbnb.epoxy.Typed2EpoxyController{public int builds;public String rendered;public void buildModels(Album a,Set<?> s){builds++;rendered=fixture.Render.draw(a);}}''',
'com/apple/android/music/search/fragments/viewpager/SearchResultsEpoxyController.java':r'''package com.apple.android.music.search.fragments.viewpager;import com.apple.android.music.mediaapi.models.internals.SearchResultsResponse.SearchSectionResultResponse;import com.apple.android.music.common.D0;public class SearchResultsEpoxyController extends com.airbnb.epoxy.Typed2EpoxyController{private final boolean mIsLibrarySearchResult;private SearchSectionResultResponse mAppSearchResultsResponse;public int appended;public boolean readDuringBuild=true;public String rendered;public Runnable during;public SearchResultsEpoxyController(){this(false);}public SearchResultsEpoxyController(boolean library){mIsLibrarySearchResult=library;}public void replaceResponse(SearchSectionResultResponse response){mAppSearchResultsResponse=response;}public void buildModels(SearchSectionResultResponse response,D0 state){appended++;if(state==D0.LOAD_MORE&&mAppSearchResultsResponse!=null)mAppSearchResultsResponse.getData().addAll(response.getData());else mAppSearchResultsResponse=response;if(during!=null)during.run();if(readDuringBuild&&mAppSearchResultsResponse!=null&&!mAppSearchResultsResponse.getData().isEmpty())rendered=fixture.Render.draw(mAppSearchResultsResponse.getData().get(0));}}''',
'com/apple/android/music/search2/SearchLandingEpoxyController.java':r'''package com.apple.android.music.search2;import java.util.*;public class SearchLandingEpoxyController extends com.airbnb.epoxy.Typed2EpoxyController{public void buildModels(ArrayList<?> a,Map<?,?> m){}}''',
'y9/c.java':r'''package y9;public class c{public String text;public android.view.View m=new android.view.View();public c(){m.attached=false;}}''',
'com/airbnb/epoxy/b0.java':r'''package com.airbnb.epoxy;public interface b0{}''',
'C5/t.java':r'''package C5;public final class t implements com.airbnb.epoxy.b0{public final int a;public final Object b,c;public t(Object owner,int branch,Object controller){a=branch;b=owner;c=controller;}}''',
'com/apple/android/music/collection/mediaapi/fragment/p.java':r'''package com.apple.android.music.collection.mediaapi.fragment;public final class p implements com.airbnb.epoxy.b0{public final int a;public final com.apple.android.music.mediaapi.models.MediaEntity b;public final com.airbnb.epoxy.r c;public p(int branch,com.airbnb.epoxy.r controller,com.apple.android.music.mediaapi.models.MediaEntity owner){a=branch;b=owner;c=controller;}}''',
'y9/g.java':r'''package y9;public final class g extends f{public com.airbnb.epoxy.b0 S;public g(com.apple.android.music.mediaapi.models.MediaEntity owner){x=owner;}}''',
'y9/m.java':r'''package y9;public final class m extends l{public com.apple.android.music.collection.mediaapi.fragment.p Q;}''',
'com/airbnb/epoxy/w.java':r'''package com.airbnb.epoxy;public class w<T>{public final String identity,credit;public w(String id,String credit){identity=id;this.credit=credit;}@Override public int hashCode(){return java.util.Objects.hash(identity,credit);}}''',
'com/airbnb/epoxy/paging/PagedListEpoxyController.java':r'''
package com.airbnb.epoxy.paging;
import java.util.*;import android.os.*;import com.airbnb.epoxy.w;import com.apple.android.music.mediaapi.models.MediaEntity;
public abstract class PagedListEpoxyController<T> extends com.airbnb.epoxy.r {
private final List<T> items=new ArrayList<>();private final List<w<?>> cache=new ArrayList<>();
public final List<w<?>> rows=new ArrayList<>();public int pageAppends,forcedRequests,hostReplacements;
public abstract w<?> buildItemModel(int position,T item);
public void appendPage(List<T> values){pageAppends++;items.addAll(values);for(T ignored:values)cache.add(null);requestModelBuild();}
public void replaceFirst(T value){hostReplacements++;items.set(0,value);cache.set(0,null);requestModelBuild();}
@Override public void requestModelBuild(){requests++;pending=true;new Handler(Looper.getMainLooper()).postDelayed(()->{try{buildModels();}finally{pending=false;}},0);}
public final void requestForcedModelBuild(){forcedRequests++;new Handler(Looper.getMainLooper()).postDelayed(()->Collections.fill(cache,null),0);requestModelBuild();}
public final void buildModels(){rows.clear();for(int i=0;i<items.size();i++){
 if(cache.get(i)==null)cache.set(i,(w<?>)fixture.Render.call(this,"buildItemModel",new Class<?>[]{int.class,MediaEntity.class},i,items.get(i)));
 rows.add(cache.get(i));}adapter.count=rows.size();}
}
''',
'com/apple/android/music/room/epoxy/PaginatedPathRoomEpoxyController.java':r'''
package com.apple.android.music.room.epoxy;
import com.apple.android.music.mediaapi.models.MediaEntity;import com.airbnb.epoxy.w;
public final class PaginatedPathRoomEpoxyController extends com.airbnb.epoxy.paging.PagedListEpoxyController<MediaEntity>{
public Runnable during;
@Override public w<?> buildItemModel(int position,MediaEntity item){
 if(item==null)return new w<Object>("placeholder","");if(during!=null)during.run();
 Object attrs=fixture.Render.attrs(item);String credit=(String)fixture.Render.call(attrs,"getArtistName",new Class<?>[0]);
 return new w<Object>(item.id,credit+" • 2024年");
}
}
''',
'cn/cxits/amenhancer/ContentLanguageRenderFixtureTests.java':r'''
package cn.cxits.amenhancer;
import android.os.*;import java.util.*;import java.lang.reflect.*;import java.util.concurrent.atomic.*;
import androidx.recyclerview.widget.RecyclerView;import de.robv.android.xposed.XposedBridge;
import com.apple.android.music.mediaapi.models.*;import com.apple.android.music.mediaapi.models.internals.SearchResultsResponse.SearchSectionResultResponse;
import com.apple.android.music.profiles.ArtistEpoxyController;import com.apple.android.music.collection.mediaapi.controller.AlbumPageController;
import com.apple.android.music.search.fragments.viewpager.*;import com.apple.android.music.common.D0;
public final class ContentLanguageRenderFixtureTests {
 static int checks;static final String RAW="raw title|raw artist|raw album",TARGET="目标曲名|目标艺人|目标专辑";
 static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
 static void equal(Object e,Object a,String m){check(Objects.equals(e,a),m+" expected="+e+" actual="+a);}
 static RecyclerView attach(com.airbnb.epoxy.r c)throws Exception{RecyclerView v=new RecyclerView();XposedBridge.invoke(RecyclerView.class.getMethod("setAdapter",RecyclerView.f.class),v,c.getAdapter());return v;}
 static void refresh(){ContentLanguageRenderHooks.requestRefresh();Handler.drain();}
 static void onWorker(Runnable task)throws Exception{AtomicReference<Throwable> fail=new AtomicReference<>();Thread t=new Thread(()->{try{task.run();check(!ContentLanguageRenderHooks.isScoped(),"worker scope released");}catch(Throwable e){fail.set(e);}});t.start();t.join();if(fail.get()!=null)throw new AssertionError("worker",fail.get());}
 static void bindSearch(Object row,y9.c holder){fixture.Render.call(row,"I",new Class<?>[]{y9.c.class},holder);}
 static Method retryDemandMethod()throws Exception{
  // The previous Runtime woke a retry through requestRefresh. Keep that real
  // route for an old production file so the red run fails on a rebuild/notify
  // side effect, rather than on a missing new method or a compilation error.
  Method result;try{result=ContentLanguageRenderHooks.class.getDeclaredMethod("reobserveAttached");}
  catch(NoSuchMethodException legacy){result=ContentLanguageRenderHooks.class.getDeclaredMethod("requestRefresh");}
  result.setAccessible(true);return result;
 }
 static void reobserve()throws Exception{
  Handler.drain();
  Method demand=retryDemandMethod();
  SearchHintsEpoxyController hints=new SearchHintsEpoxyController();hints.requestModelBuild();RecyclerView hintsView=attach(hints);
  SearchResultsEpoxyController search=new SearchResultsEpoxyController();search.setData(new SearchSectionResultResponse(new MediaEntity()),D0.INITIAL);RecyclerView searchView=attach(search);
  com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController page=new com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController();
  page.appendPage(Arrays.asList(new MediaEntity()));Handler.drain();RecyclerView pageView=attach(page);
  int built=hints.builds,notified=search.getAdapter().notifications,forced=page.forcedRequests,appends=page.pageAppends;
  int rows=ContentLanguageVisibleRows.refreshes,pagedRows=ContentLanguagePagedRows.refreshes,libraryRows=ContentLanguageLibraryRows.refreshes,headers=ContentLanguageHeaderDisplayHooks.refreshes,bios=ContentLanguageBiographyDisplayHooks.refreshes;
  int compose=ContentLanguageLibraryDisplayHooks.refreshes;
  Field serialField=ContentLanguageRenderHooks.class.getDeclaredField("refreshSerial");serialField.setAccessible(true);
  long serial=((AtomicLong)serialField.get(null)).get();
  onWorker(()->{try{for(int i=0;i<20;i++)demand.invoke(null);}catch(Exception failure){throw new RuntimeException(failure);}});
  equal(rows,ContentLanguageVisibleRows.refreshes,"retry demand never reads or writes bound controls from a worker");
  equal(1,Handler.size(),"twenty retry signals coalesce into one current-owner observation");
  Handler.drain();
  equal(rows+1,ContentLanguageVisibleRows.refreshes,"retry asks owned visible rows for their current identity once");
  equal(pagedRows+1,ContentLanguagePagedRows.refreshes,"retry includes the current owned paged labels without rebuilding their controller");
  equal(libraryRows+1,ContentLanguageLibraryRows.refreshes,"retry includes owned library labels");
  equal(headers+1,ContentLanguageHeaderDisplayHooks.refreshes,"retry includes the currently bound header");
  equal(bios+1,ContentLanguageBiographyDisplayHooks.refreshes,"retry includes the currently bound biography");
  equal(compose,ContentLanguageLibraryDisplayHooks.refreshes,"retry does not invalidate a complete Compose collection");
  equal(serial,((AtomicLong)serialField.get(null)).get(),"retry observation creates no renderer invalidation serial");
  equal(built,hints.builds,"retry does not request a controller build");
  equal(notified,search.getAdapter().notifications,"retry does not replay row callbacks");
  equal(forced,page.forcedRequests,"retry does not clear or rebuild paged models");
  equal(appends,page.pageAppends,"retry cannot append or replay pages");
  equal(0,Handler.size(),"observation does not create a self-sustaining refresh loop");
  rows=ContentLanguageVisibleRows.refreshes;ContentLanguageRuntime.audited=false;demand.invoke(null);Handler.drain();
  equal(rows,ContentLanguageVisibleRows.refreshes,"runtime withdrawal blocks late observation before touching bound rows");
  ContentLanguageRuntime.audited=true;
  MediaEntity visibleOwner=new MediaEntity();visibleOwner.needsCatalogSource=true;
  SearchResultsEpoxyController demandController=new SearchResultsEpoxyController(false);SearchSectionResultResponse demandResponse=new SearchSectionResultResponse(visibleOwner);
  demandController.setData(demandResponse,D0.INITIAL);
  y9.g demandRow=new y9.g(visibleOwner);demandRow.S=new C5.t(visibleOwner,1,demandController);
  y9.c demandHolder=new y9.c();demandHolder.m.attached=true;bindSearch(demandRow,demandHolder);
  String frozenText=demandHolder.text;int reads=ContentLanguageDisplayHooks.projectReads;int repaint=demandController.getAdapter().notifications;
  AtomicInteger accepted=new AtomicInteger();ContentLanguageDisplayHooks.duringProject=()->accepted.incrementAndGet();
  demand.invoke(null);Handler.drain();
  equal(reads+1,ContentLanguageDisplayHooks.projectReads,"retry reobserves the actual bound search owner without a native row rebind");
  equal(1,accepted.get(),"search observation recreates exact current callback/response source scope");
  equal(frozenText,demandHolder.text,"read-only search observation does not write the row or rerun artwork");
  equal(repaint,demandController.getAdapter().notifications,"search retry sends no adapter notification");
  check(!ContentLanguageRenderHooks.isScoped()&&ContentLanguageDisplayHooks.source.get()==null,"demand releases both renderer and source scopes");
  reads=ContentLanguageDisplayHooks.projectReads;demandHolder.m.shown=false;demand.invoke(null);Handler.drain();
  equal(reads,ContentLanguageDisplayHooks.projectReads,"hidden bound search row creates no retry demand");
  demandHolder.m.shown=true;demandHolder.m.attached=false;demand.invoke(null);Handler.drain();
  equal(reads,ContentLanguageDisplayHooks.projectReads,"detached search holder creates no retry demand");
  demandHolder.m.attached=true;visibleOwner.attributes.raw[2]="changed complete raw group";demand.invoke(null);Handler.drain();
  equal(reads,ContentLanguageDisplayHooks.projectReads,"raw-group drift revokes a bound search retry record");
  visibleOwner.attributes.raw[2]="raw album";demand.invoke(null);Handler.drain();equal(reads,ContentLanguageDisplayHooks.projectReads,"restoring text cannot revive a retired binding record");
  bindSearch(demandRow,demandHolder);reads=ContentLanguageDisplayHooks.projectReads;
  demandController.replaceResponse(new SearchSectionResultResponse(visibleOwner));demand.invoke(null);Handler.drain();
  equal(reads,ContentLanguageDisplayHooks.projectReads,"a new search response cannot borrow an old bound retry record even for the same object");
  bindSearch(demandRow,demandHolder);reads=ContentLanguageDisplayHooks.projectReads;
  demandRow.S=new C5.t(visibleOwner,1,demandController);demand.invoke(null);Handler.drain();
  equal(reads,ContentLanguageDisplayHooks.projectReads,"replaced callback needs an actual new binding before retry observation");
  bindSearch(demandRow,demandHolder);reads=ContentLanguageDisplayHooks.projectReads;
  visibleOwner.id="replacement-search-id";demand.invoke(null);Handler.drain();
  equal(reads,ContentLanguageDisplayHooks.projectReads,"same model and labels cannot hide resource-ID replacement");
  visibleOwner.id="resource-A";bindSearch(demandRow,demandHolder);reads=ContentLanguageDisplayHooks.projectReads;
  demandHolder.m=new android.view.View();demand.invoke(null);Handler.drain();
  equal(reads,ContentLanguageDisplayHooks.projectReads,"reused holder root rejects an old binding record");
  bindSearch(demandRow,demandHolder);reads=ContentLanguageDisplayHooks.projectReads;
  ContentLanguageRuntime.generation++;demand.invoke(null);Handler.drain();
  equal(reads,ContentLanguageDisplayHooks.projectReads,"account or policy epoch invalidates previously bound search demand");
  bindSearch(demandRow,demandHolder);demandHolder.m.attached=true;
  MediaEntity currentOwner=new MediaEntity();currentOwner.id="newly-bound-owner";currentOwner.needsCatalogSource=true;
  demandController.replaceResponse(new SearchSectionResultResponse(currentOwner));y9.m currentRow=new y9.m();currentRow.x=currentOwner;
  currentRow.Q=new com.apple.android.music.collection.mediaapi.fragment.p(1,demandController,currentOwner);bindSearch(currentRow,demandHolder);
  reads=ContentLanguageDisplayHooks.projectReads;accepted.set(0);ContentLanguageDisplayHooks.duringProject=()->accepted.incrementAndGet();demand.invoke(null);Handler.drain();
  equal(reads+1,ContentLanguageDisplayHooks.projectReads,"holder reuse observes only its current ordinary artist row owner");
  equal(1,accepted.get(),"ordinary search row preserves its own callback source proof");
  y9.f unrecognized=new y9.f();unrecognized.entity=visibleOwner;bindSearch(unrecognized,demandHolder);reads=ContentLanguageDisplayHooks.projectReads;
  demand.invoke(null);Handler.drain();equal(reads,ContentLanguageDisplayHooks.projectReads,"unrecognized binder ownership clears a formerly trusted holder record");
  equal(0,Handler.size(),"search demand adds no render or observation loop");
  hintsView.shown=false;searchView.shown=false;pageView.shown=false;
 }
 static void searchSources()throws Exception{
  Handler.drain();MediaEntity owner=new MediaEntity();owner.needsCatalogSource=true;
  SearchResultsEpoxyController search=new SearchResultsEpoxyController(false);
  onWorker(()->search.setData(new SearchSectionResultResponse(owner),D0.INITIAL));
  equal(TARGET,search.rendered,"initial online search build uses its actual response owner before any click marker");
  equal(RAW,fixture.Render.draw(owner),"search build does not leave global object authority");
  check(ContentLanguageDisplayHooks.source.get()==null,"worker catalog-source frame released");

  SearchResultsEpoxyController cold=new SearchResultsEpoxyController(false);cold.readDuringBuild=false;
  SearchSectionResultResponse response=new SearchSectionResultResponse(owner);cold.setData(response,D0.INITIAL);
  equal(null,cold.rendered,"synthetic initial build deliberately does not consume entity getters");
  y9.g top=new y9.g(owner);top.S=new C5.t(owner,1,cold);y9.c holder=new y9.c();
  int dataCalls=cold.dataCalls;bindSearch(top,holder);
  equal(TARGET,holder.text,"first real top-result bind proves its current callback and response without prior getter capture");
  equal(dataCalls,cold.dataCalls,"first source proof does not replay controller data");
  equal(0,Handler.size(),"source binding schedules no extra refresh loop");
  equal(null,ContentLanguageDisplayHooks.source.get(),"binder catalog-source frame released");
  y9.m standard=new y9.m();standard.x=owner;
  standard.Q=new com.apple.android.music.collection.mediaapi.fragment.p(1,cold,owner);bindSearch(standard,holder);
  equal(TARGET,holder.text,"ordinary artist result uses its independent current callback ABI");
  standard.Q=new com.apple.android.music.collection.mediaapi.fragment.p(2,cold,owner);bindSearch(standard,holder);
  equal(RAW,holder.text,"ordinary callback default branch is not broadened beyond audited case one");
  top.S=new C5.t(owner,0,cold);bindSearch(top,holder);
  equal(RAW,holder.text,"unrelated top-result callback case grants no source");
  top.S=new com.airbnb.epoxy.b0(){};bindSearch(top,holder);
  equal(RAW,holder.text,"unknown callback implementation grants no source");
  top.S=new C5.t(owner,1,cold);

  MediaEntity sameNames=new MediaEntity();sameNames.needsCatalogSource=true;
  y9.g foreign=new y9.g(sameNames);foreign.S=new C5.t(sameNames,1,cold);bindSearch(foreign,holder);
  equal(RAW,holder.text,"same ID and labels do not establish current response membership");
  top.S=new C5.t(sameNames,1,cold);bindSearch(top,holder);
  equal(RAW,holder.text,"callback owner must be the row's exact current entity");
  SearchResultsEpoxyController other=new SearchResultsEpoxyController(false);other.readDuringBuild=false;
  other.setData(new SearchSectionResultResponse(sameNames),D0.INITIAL);
  top.S=new C5.t(owner,1,other);bindSearch(top,holder);
  equal(RAW,holder.text,"another controller with similar results cannot authorize this row");
  top.S=new C5.t(owner,1,cold);
  top.before=()->top.S=new C5.t(owner,1,cold);bindSearch(top,holder);top.before=null;
  equal(RAW,holder.text,"callback replacement during I invalidates the entered source frame even with identical captures");
  bindSearch(top,holder);equal(TARGET,holder.text,"next real bind may prove the current callback afresh");
  top.before=()->top.x=sameNames;bindSearch(top,holder);top.before=null;
  equal(RAW,holder.text,"row entity reuse during I cannot inherit the entered owner");
  top.x=owner;top.S=new C5.t(owner,1,cold);
  top.before=()->cold.replaceResponse(new SearchSectionResultResponse(owner));bindSearch(top,holder);top.before=null;
  equal(RAW,holder.text,"a replacement current response invalidates the entered binding even when it contains the same owner");
  bindSearch(top,holder);equal(TARGET,holder.text,"a later binding reads the replacement response instead of historical data");
  response=new SearchSectionResultResponse(owner);cold.replaceResponse(response);final SearchSectionResultResponse stable=response;
  top.before=()->stable.data=new ArrayList<>(Arrays.asList(owner));bindSearch(top,holder);top.before=null;
  equal(RAW,holder.text,"replacement response data list invalidates the current source frame");
  top.before=()->stable.getData().clear();bindSearch(top,holder);top.before=null;
  equal(RAW,holder.text,"removed current member is never authorized from a previous binding");
  stable.getData().add(owner);bindSearch(top,holder);equal(TARGET,holder.text,"actual current membership may be established on the next bind");

  SearchResultsEpoxyController library=new SearchResultsEpoxyController(true);
  owner.explicitSource=true;owner.retainedSource=true;
  library.setData(new SearchSectionResultResponse(owner),D0.INITIAL);
  equal(RAW,library.rendered,"library search rejects old explicit and retained catalog origins at build time");
  y9.g libraryRow=new y9.g(owner);libraryRow.S=new C5.t(owner,1,library);bindSearch(libraryRow,holder);
  equal(RAW,holder.text,"library-search callback rejects reused catalog origins at the actual row bind");
  foreign.S=new C5.t(sameNames,1,cold);sameNames.explicitSource=true;sameNames.retainedSource=true;bindSearch(foreign,holder);
  equal(RAW,holder.text,"nonmember row cannot fall back to an old explicit or retained origin");
  owner.explicitSource=false;owner.retainedSource=false;
  AtomicReference<String> nested=new AtomicReference<>();
  search.during=()->{library.setData(new SearchSectionResultResponse(owner),D0.INITIAL);nested.set(library.rendered);};
  search.setData(new SearchSectionResultResponse(owner),D0.INITIAL);
  equal(RAW,nested.get(),"nested library-search controller masks the outer online source");
  equal(TARGET,search.rendered,"outer online controller source is restored after nested rendering");
  y9.f unrelated=new y9.f();unrelated.entity=owner;y9.c innerHolder=new y9.c();
  search.during=()->{bindSearch(unrelated,innerHolder);nested.set(innerHolder.text);};
  search.setData(new SearchSectionResultResponse(owner),D0.INITIAL);
  equal(RAW,nested.get(),"unrelated nested binder cannot use an outer response's owner proof");
  equal(TARGET,search.rendered,"outer source resumes after an unrelated nested binder");
  search.during=()->{Object scope=ContentLanguageRenderHooks.beginLibraryRender(owner);try{nested.set(fixture.Render.draw(owner));}finally{ContentLanguageRenderHooks.endLibraryRender(scope);}};
  search.setData(new SearchSectionResultResponse(owner),D0.INITIAL);
  equal(RAW,nested.get(),"owned snapshot scope masks an outer search source for an unknown-origin owner");
  equal(TARGET,search.rendered,"owned snapshot cleanup restores the outer search source");search.during=null;

  top.before=()->{throw new IllegalStateException("synthetic binder failure");};
  try{bindSearch(top,holder);throw new AssertionError("missing binder exception");}catch(IllegalStateException expected){checks++;}
  top.before=null;check(!ContentLanguageRenderHooks.isScoped()&&ContentLanguageDisplayHooks.source.get()==null,"throw unwinds both render and catalog-source frames");
  equal(RAW,fixture.Render.draw(owner),"failed binding grants no authority to later getters");
  top.before=()->ContentLanguageRuntime.generation++;bindSearch(top,holder);top.before=null;
  equal(RAW,holder.text,"namespace change within the bind invalidates current source projection");
  bindSearch(top,holder);equal(TARGET,holder.text,"next binding proves the current namespace without historical source state");
  ContentLanguageDisplayHooks.raw.set(true);try{bindSearch(top,holder);}finally{ContentLanguageDisplayHooks.raw.remove();}
  equal(RAW,holder.text,"source scope cannot project raw conversion or persistence reads");

  owner.target=owner.attributes.raw.clone();bindSearch(top,holder);equal(RAW,holder.text,"source proof alone does not invent missing target material");
  RecyclerView visible=attach(cold);cold.getAdapter().rebind=()->bindSearch(top,holder);
  owner.target=new String[]{"目标曲名","目标艺人","目标专辑"};int before=cold.getAdapter().notifications;dataCalls=cold.dataCalls;refresh();
  equal(TARGET,holder.text,"existing cache-activation rebind reads current callback provenance");
  equal(before+1,cold.getAdapter().notifications,"cache result produces one ordinary visible rebind");
  equal(dataCalls,cold.dataCalls,"late source projection never replays setData or pagination");
  before=cold.getAdapter().notifications;for(int i=0;i<30;i++)visible.getViewTreeObserver().draw();Handler.drain();
  equal(before,cold.getAdapter().notifications,"settled source binds do not create a self-sustaining rebind loop");
  equal(0,Handler.size(),"source path leaves no pending refresh work");visible.shown=false;
 }
 static void paged()throws Exception{
  com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController cold=new com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController();
  MediaEntity known=new MediaEntity();
  onWorker(()->{cold.appendPage(Arrays.asList(known));Handler.drain();});
  equal("目标艺人 • 2024年",cold.rows.get(0).credit,"paged Top Songs factory projects artist independently within the actual item scope");
  equal("raw artist",known.attributes.raw[1],"paged projection does not mutate host attributes");
  com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController page=new com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController();
  MediaEntity late=new MediaEntity();late.id="late-resource";late.target=late.attributes.raw.clone();
  onWorker(()->{page.appendPage(Arrays.asList(late));Handler.drain();});RecyclerView visible=attach(page);
  com.airbnb.epoxy.w<?> frozen=page.rows.get(0);int frozenHash=frozen.hashCode();
  equal("raw artist • 2024年",frozen.credit,"page created before target cache keeps original credit");
  late.target=new String[]{"目标曲名","迟到艺人","目标专辑"};page.requestModelBuild();Handler.drain();
  check(page.rows.get(0)==frozen,"ordinary paged rebuild reuses frozen Epoxy model");
  equal("raw artist • 2024年",page.rows.get(0).credit,"ordinary request is insufficient for late language fields");
  refresh();equal(1,page.forcedRequests,"visible cached page uses host public forced-build API once");
  equal("迟到艺人 • 2024年",page.rows.get(0).credit,"late official artist reaches currently visible paged model");
  equal("raw artist • 2024年",frozen.credit,"previous Epoxy model remains immutable");equal(frozenHash,frozen.hashCode(),"previous model hash remains unchanged");
  equal(1,page.pageAppends,"refresh does not replay pagination or source append");equal(1,page.rows.size(),"refresh preserves page membership");
  equal(0,page.getAdapter().illegalCalls,"paged refresh never notifies adapter directly");
  MediaEntity later=new MediaEntity();later.id="later-page-resource";later.target=new String[]{"后续歌曲","后续艺人","后续专辑"};
  onWorker(()->{page.appendPage(Arrays.asList(later));Handler.drain();});
  equal(2,page.rows.size(),"host next page appended once");equal("后续艺人 • 2024年",page.rows.get(1).credit,"later paginated item factory has the same scoped field handling");
  int forced=page.forcedRequests;page.pending=true;refresh();equal(forced,page.forcedRequests,"pending paged differ is not cleared or cancelled");equal(0,Handler.size(),"paged pending refresh has bounded retries");page.pending=false;
  MediaEntity replacement=new MediaEntity();replacement.id="replacement-resource";replacement.target=new String[]{"替换歌曲","替换艺人","替换专辑"};
  page.replaceFirst(replacement);refresh();equal("replacement-resource",page.rows.get(0).identity,"new host item survives cache refresh");
  equal("替换艺人 • 2024年",page.rows.get(0).credit,"refresh rebuilds current host item instead of captured old page data");equal(1,page.hostReplacements,"module does not resubmit host data");
  equal(2,page.pageAppends,"pending and replacement handling never append duplicate pages");
  forced=page.forcedRequests;visible.shown=false;visible.getViewTreeObserver().draw();
  replacement.target=new String[]{"繁體歌曲","繁體藝人","繁體專輯"};ContentLanguageRuntime.generation++;
  refresh();equal(forced,page.forcedRequests,"hidden paged page is not refreshed");
  visible.shown=true;for(int i=0;i<20;i++)visible.getViewTreeObserver().draw();Handler.drain();
  equal("繁體藝人 • 2024年",page.rows.get(0).credit,"returning to an attached hidden page must replace the previous selected language without reopening");
  equal(forced+1,page.forcedRequests,"visibility return refreshes the current page once");
  forced=page.forcedRequests;for(int i=0;i<30;i++)visible.getViewTreeObserver().draw();Handler.drain();
  equal(forced,page.forcedRequests,"settled visible frames never repeatedly rebuild or reset the list");
  equal(2,page.pageAppends,"visibility refresh cannot append another copy of the page");
  equal("replacement-resource",page.rows.get(0).identity,"visibility refresh keeps current resource identity");
  visible.attach(false);refresh();equal(forced,page.forcedRequests,"detached paged page is not refreshed");
  equal(0,visible.getViewTreeObserver().listeners.size(),"detached recycler releases its visibility observer");
  visible.attach(true);Handler.drain();equal(forced+1,page.forcedRequests,"reattached page refreshes current data once");
  equal(1,visible.getViewTreeObserver().listeners.size(),"reattachment installs one scoped visibility observer");forced=page.forcedRequests;
  visible.setAdapter(new RecyclerView.Adapter());refresh();equal(forced,page.forcedRequests,"reused recycler cannot refresh its former paged controller");visible.setAdapter(page.getAdapter());
  ContentLanguageDisplayHooks.raw.set(true);Object raw=fixture.Render.call(page,"buildItemModel",new Class<?>[]{int.class,MediaEntity.class},0,replacement);ContentLanguageDisplayHooks.raw.remove();
  equal("raw artist • 2024年",((com.airbnb.epoxy.w<?>)raw).credit,"raw conversion guard still wins in paged item scope");
  page.during=()->ContentLanguageRuntime.generation++;Object stale=fixture.Render.call(page,"buildItemModel",new Class<?>[]{int.class,MediaEntity.class},0,replacement);page.during=null;
  equal("raw artist • 2024年",((com.airbnb.epoxy.w<?>)stale).credit,"language change during item factory rejects late projection");
  page.during=()->{throw new IllegalStateException("paged fixture");};try{fixture.Render.call(page,"buildItemModel",new Class<?>[]{int.class,MediaEntity.class},0,replacement);throw new AssertionError("expected factory error");}catch(IllegalStateException expected){checks++;}page.during=null;
  check(!ContentLanguageRenderHooks.isScoped(),"throwing paged factory releases its render scope");
  replacement.eligible=false;Object custom=fixture.Render.call(page,"buildItemModel",new Class<?>[]{int.class,MediaEntity.class},0,replacement);replacement.eligible=true;
  equal("raw artist • 2024年",((com.airbnb.epoxy.w<?>)custom).credit,"unverified imported or edited item remains original");visible.shown=false;
 }
 static void pagedInPlace()throws Exception{
  Handler.drain();
  com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController page=new com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController();
  MediaEntity owner=new MediaEntity();owner.id="owned-current-page";owner.target=owner.attributes.raw.clone();
  page.appendPage(Arrays.asList(owner));Handler.drain();RecyclerView recycler=attach(page);
  com.airbnb.epoxy.w<?> frozen=page.rows.get(0);int immutableHash=frozen.hashCode();
  ContentLanguagePagedRows.supportedController=page;owner.target=new String[]{"新歌曲","新歌手","新专辑"};
  int forced=page.forcedRequests,requests=page.requests,appends=page.pageAppends,refreshes=ContentLanguagePagedRows.refreshes;
  refresh();
  equal(forced,page.forcedRequests,"proven owned page must not clear the paged model cache when labels arrive");
  equal(requests,page.requests,"proven owned page requires no controller model rebuild");
  equal(refreshes+1,ContentLanguagePagedRows.refreshes,"publication reaches the independent owned binding updater");
  check(ContentLanguagePagedRows.lastController==page&&ContentLanguagePagedRows.lastAdapter==page.getAdapter(),"in-place decision receives the actual current controller and adapter");
  check(ContentLanguagePagedRows.lastVisible.contains(recycler),"in-place decision receives the current visible recycler rather than captured page data");
  check(page.rows.get(0)==frozen,"owned refresh keeps the existing paged model instance");equal(immutableHash,frozen.hashCode(),"owned refresh cannot rewrite immutable model fields");
  equal(appends,page.pageAppends,"owned refresh does not resubmit any source page");equal(0,page.getAdapter().illegalCalls,"owned refresh cannot bypass the Epoxy notification guard");
  int validations=ContentLanguagePagedRows.validations;for(int i=0;i<20;i++)recycler.getViewTreeObserver().draw();Handler.drain();
  equal(validations,ContentLanguagePagedRows.validations,"a completed owned refresh does not create an idle-frame proof loop");
  com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController other=new com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController();
  MediaEntity unknown=new MediaEntity();unknown.id="unsupported-page-kind";unknown.target=unknown.attributes.raw.clone();
  other.appendPage(Arrays.asList(unknown));Handler.drain();RecyclerView otherRecycler=attach(other);unknown.target=new String[]{"另一歌曲","另一歌手","另一专辑"};
  refresh();equal(1,other.forcedRequests,"an unproved page of the same controller class retains the existing refresh fallback");
  equal("另一歌手 • 2024年",other.rows.get(0).credit,"unsupported pages still receive late official fields through their established path");
  equal(forced,page.forcedRequests,"another page cannot withdraw the supported page's independent no-build decision");otherRecycler.shown=false;
  ContentLanguagePagedRows.supportedController=null;refresh();
  equal(forced+1,page.forcedRequests,"lost current binding proof restores the established fallback for the next publication");
  equal("新歌手 • 2024年",page.rows.get(0).credit,"withdrawn proof never suppresses the pending language update");
  recycler.shown=false;
 }
 static void versionGate(String[] args)throws Exception{
  String version=args[0];boolean deferred=args.length>1;
  android.content.Context context=new android.content.Context(version);
  HostRuntime.context=deferred?null:context;
  ContentLanguageRenderHooks.install(ContentLanguageRenderFixtureTests.class.getClassLoader());
  if(deferred){equal(1,XposedBridge.hooks.size(),"before attach only the one-time profile resolver is installed");
   XposedBridge.invoke(android.app.Application.class.getDeclaredMethod("attach",android.content.Context.class),new android.app.Application(),context);}
  if("6.5.3".equals(version))check(XposedBridge.hooks.size()>12,"6.5.3 concrete scope contracts installed after profile resolution");
  else equal(deferred?1:0,XposedBridge.hooks.size(),"other release cannot install 6.5.3 render or obfuscated binder contracts");
  equal(1,android.content.pm.PackageManager.reads,"host version resolved once outside getters");
  equal("6.5.3".equals(version)?1:0,ContentLanguageHeaderDisplayHooks.installs,"specific header bindings share verified release gate");
  equal("6.5.3".equals(version)?1:0,ContentLanguageDisplayHooks.representativeInstalls,"representative library labels share the exact verified release gate");
  ArtistEpoxyController artist=new ArtistEpoxyController();MediaEntity e=new MediaEntity();artist.setData(e,Boolean.FALSE,new HashSet<>());
  equal("6.5.3".equals(version)?TARGET:RAW,artist.rendered,"profile controls actual scoped attribute projection");
  equal(1,android.content.pm.PackageManager.reads,"display reads do not call PackageManager");
  equal("6.5.3".equals(version)?1:0,ContentLanguageLibraryDisplayHooks.installs,"library state adapter shares the exact verified release gate");
  equal("6.5.3".equals(version)?1:0,ContentLanguageQueueDisplayHooks.installs,"queue adapter shares the exact verified release gate");
  equal("6.5.3".equals(version)?1:0,ContentLanguageVisibleRows.installs,"visible row adapter shares the exact release gate");
  equal("6.5.3".equals(version)?1:0,ContentLanguagePagedRows.installs,"owned paged adapter shares the exact release gate");
  if("6.5.3".equals(version))check(ContentLanguageQueueDisplayHooks.context==context,"deferred queue install receives the observed Application context");
  if("6.5.3".equals(version))check(ContentLanguagePagedRows.context==context,"owned paged install receives the observed Application context independent of hook order");
  System.out.println("Render release gate "+version+(deferred?" deferred":"")+": "+checks+" synthetic assertions");
 }
 public static void main(String[] args)throws Exception{
  Looper.getMainLooper();
  if(args.length>0&&args[0].equals("reobserve")){HostRuntime.context=new android.content.Context("6.5.3");ContentLanguageRenderHooks.install(ContentLanguageRenderFixtureTests.class.getClassLoader());reobserve();equal(0,ContentLanguageTrace.errors.size(),"current-owner observation has no synthetic failures");System.out.println("Current-owner observation production fixtures: "+checks+" assertions; host/UI acceptance NOT established");return;}
  if(args.length>0&&args[0].equals("paged-in-place")){HostRuntime.context=new android.content.Context("6.5.3");ContentLanguageRenderHooks.install(ContentLanguageRenderFixtureTests.class.getClassLoader());pagedInPlace();equal(0,ContentLanguageTrace.errors.size(),"owned paged dispatch has no synthetic failures");System.out.println("Owned paged dispatch production fixtures: "+checks+" assertions; actual row ownership and host/UI acceptance are separate gates");return;}
  if(args.length>0&&args[0].equals("search-source")){HostRuntime.context=new android.content.Context("6.5.3");ContentLanguageRenderHooks.install(ContentLanguageRenderFixtureTests.class.getClassLoader());searchSources();equal(0,ContentLanguageTrace.errors.size(),"search source contracts have no synthetic failures");System.out.println("Search source production fixtures: "+checks+" assertions; host/UI acceptance NOT established");return;}
  if(args.length>0){versionGate(args);return;}
  HostRuntime.context=new android.content.Context("6.5.3");ContentLanguageRenderHooks.install(ContentLanguageRenderFixtureTests.class.getClassLoader());int hooks=XposedBridge.hooks.size();ContentLanguageRenderHooks.install(ContentLanguageRenderFixtureTests.class.getClassLoader());equal(hooks,XposedBridge.hooks.size(),"idempotent installation");equal(0,ContentLanguageTrace.errors.size(),"all audited contracts loaded");check(hooks>=14,"render,binder,attributes,recycler installed");
  MediaEntity e=new MediaEntity();Set<String> selected=new HashSet<>();ArtistEpoxyController artist=new ArtistEpoxyController();
  equal("<p>Official original</p>",fixture.Render.call(fixture.Render.attrs(e),"getArtistBio",new Class<?>[0]),"unscoped biography getter preserves original markup");
  onWorker(()->artist.setData(e,Boolean.FALSE,selected));
  equal("<p>官方介绍</p>",artist.renderedBio,"audited worker render receives official markup for host parser");
  equal("<p>Official original</p>",e.attributes.biography,"biography source model is never mutated");
  ContentLanguageDisplayHooks.raw.set(true);artist.setData(e,Boolean.FALSE,selected);ContentLanguageDisplayHooks.raw.remove();
  equal(e.attributes.biography,artist.renderedBio,"raw conversion scope suppresses biography projection");
  e.attributes.biography=null;artist.setData(e,Boolean.FALSE,selected);equal(e.targetBio,artist.renderedBio,"proven absent original may receive official biography");e.attributes.biography="<p>Official original</p>";
  equal(RAW,fixture.Render.draw(e),"main generic attribute reads untouched");
  onWorker(()->equal(RAW,fixture.Render.draw(e),"ordinary worker untouched"));
  onWorker(()->artist.setData(e,Boolean.FALSE,selected));equal(TARGET,artist.rendered,"audited worker builder projects labels");equal(RAW,String.join("|",e.attributes.raw),"host labels never mutated");check(!ContentLanguageRenderHooks.isActive(),"main scope absent");
  ContentLanguageDisplayHooks.raw.set(true);artist.setData(e,Boolean.FALSE,selected);ContentLanguageDisplayHooks.raw.remove();equal(RAW,artist.rendered,"original conversion/persistence scope wins");
  artist.during=()->{throw new IllegalStateException("fixture");};try{artist.setData(e,Boolean.FALSE,selected);throw new AssertionError("expected throw");}catch(IllegalStateException expected){checks++;}check(!ContentLanguageRenderHooks.isScoped(),"throw unwinds render scope");artist.during=null;
  artist.during=()->ContentLanguageRuntime.generation++;artist.setData(e,Boolean.FALSE,selected);equal(RAW,artist.rendered,"mid-render language/account generation invalidates projection");artist.during=null;
  MediaEntity second=new MediaEntity();second.attributes=e.attributes;second.target=new String[]{"other title","other artist","other album"};artist.during=()->{fixture.Render.attrs(e);fixture.Render.attrs(second);};artist.setData(second,Boolean.FALSE,selected);equal(RAW,artist.rendered,"shared attributes ambiguous owner fails closed");artist.during=null;artist.setData(e,Boolean.FALSE,selected);equal(TARGET,artist.rendered,"attribute ownership map cleared each pass");
  AtomicReference<String> detachedText=new AtomicReference<>();
  artist.during=()->{com.apple.android.music.mediaapi.models.internals.Attributes old=fixture.Render.attrs(e);e.attributes=new com.apple.android.music.mediaapi.models.internals.Attributes();
   detachedText.set((String)fixture.Render.call(old,"getName",new Class<?>[0]));};
  artist.setData(e,Boolean.FALSE,selected);equal("raw title",detachedText.get(),"old attributes cannot borrow the current owner's replacement data");artist.during=null;
  artist.during=()->{com.apple.android.music.mediaapi.models.internals.Attributes old=fixture.Render.attrs(e);e.id="resource-B";
   detachedText.set((String)fixture.Render.call(old,"getName",new Class<?>[0]));};
  artist.setData(e,Boolean.FALSE,selected);equal("raw title",detachedText.get(),"owner resource reuse invalidates registered proof even with identical raw labels");artist.during=null;
  artist.setData(e,Boolean.FALSE,selected);equal(TARGET,artist.rendered,"new render pass can register the settled resource identity");
  artist.during=()->{fixture.Render.attrs(e);e.id="resource-C";fixture.Render.attrs(e);};
  artist.setData(e,Boolean.FALSE,selected);equal(RAW,artist.rendered,"same attributes re-registered under another identity remain ambiguous for this pass");artist.during=null;
  ContentLanguageDisplayHooks.duringProject=()->ContentLanguageRuntime.generation++;
  artist.setData(e,Boolean.FALSE,selected);equal(RAW,artist.rendered,"scope generation is rechecked after projector returns");
  artist.setData(e,Boolean.FALSE,selected);
  e.eligible=false;artist.setData(e,Boolean.FALSE,selected);equal(RAW,artist.rendered,"unverified/manual source preserved");e.eligible=true;
  RecyclerView view=attach(artist);artist.setData(e,Boolean.FALSE,selected);int before=artist.builds;for(int i=0;i<20;i++)ContentLanguageRenderHooks.requestRefresh();equal(1,Handler.size(),"refreshes coalesced");Handler.drain();equal(before,artist.builds,"typed controller is not rebuilt by replaying captured setData");equal(TARGET,artist.rendered,"host-driven render remains projected");equal(0,ContentLanguageTrace.errors.size(),"typed requestModelBuild restriction not bypassed");check(ContentLanguageTrace.events.toString().contains("SET_DATA_REPLAY_UNVERIFIED"),"passive controller reports why automatic refresh was skipped");
  Field data=com.airbnb.epoxy.Typed3EpoxyController.class.getDeclaredField("data1");data.setAccessible(true);MediaEntity newer=new MediaEntity();data.set(artist,newer);before=artist.builds;refresh();equal(before,artist.builds,"pending newer host data not replaced");check(data.get(artist)==newer,"newer host identity retained");artist.setData(e,Boolean.FALSE,selected);
  view.attached=false;before=artist.builds;refresh();equal(before,artist.builds,"detached page not rebuilt");view.attached=true;view.shown=false;refresh();equal(before,artist.builds,"hidden page not rebuilt");view.shown=true;view.setAdapter(new RecyclerView.Adapter());refresh();equal(before,artist.builds,"recycled recycler adapter not reused");view.setAdapter(artist.getAdapter());view.attach(true);Handler.drain();equal(before,artist.builds,"attachment cannot authorize replay of typed controller state");
  AlbumPageController album=new AlbumPageController();Album a=new Album();album.setData(a,selected);RecyclerView albumView=attach(album);before=album.builds;refresh();equal(before,album.builds,"album typed controller also stays passive without an audited rebuild API");equal(TARGET,album.rendered,"host-driven album fields remain projected");
  SearchHintsEpoxyController hints=new SearchHintsEpoxyController();hints.entity=e;hints.requestModelBuild();RecyclerView hintsView=attach(hints);before=hints.builds;refresh();equal(before+1,hints.builds,"online search hints rebuilt");equal(TARGET,hints.rendered,"search hints target fields");
  SearchResultsEpoxyController search=new SearchResultsEpoxyController();search.setData(new SearchSectionResultResponse(e),D0.LOAD_MORE);RecyclerView searchView=attach(search);y9.f row=new y9.f();row.entity=e;y9.c holder=new y9.c();search.getAdapter().rebind=()->fixture.Render.call(row,"I",new Class<?>[]{y9.c.class},holder);before=search.appended;refresh();equal(before,search.appended,"search LOAD_MORE never replayed");equal(1,search.getAdapter().notifications,"search adapter notified once");equal(TARGET,holder.text,"bound search subtitle recomposed from owned attrs");equal(1,search.dataCalls,"search dataset and state not mutated by repaint");check(!ContentLanguageRenderHooks.isScoped(),"binder scope released");
  equal(0,search.getAdapter().illegalCalls,"real Epoxy guard is never bypassed by direct adapter notification");
  int notifications=search.getAdapter().notifications;search.pending=true;before=hints.builds;Handler.delays.clear();refresh();
  check(Handler.delays.size()>1,"pending differ creates a bounded follow-up refresh");
  check(Handler.delays.get(0)<=16,"new ready result schedules no later than the next frame");
  for(int i=1;i<Handler.delays.size();i++)check(Handler.delays.get(i)>=180,"pending differ retries do not exhaust their budget in an immediate busy loop");
  equal(notifications,search.getAdapter().notifications,"pending host differ never notified or canceled");
  equal(0,Handler.size(),"pending differ retry has a finite budget");
  equal(before+1,hints.builds,"successful controllers are not rebuilt again for another pending controller");
  search.pending=false;Handler.delays.clear();searchView.getViewTreeObserver().draw();Handler.drain();
  equal(notifications+1,search.getAdapter().notifications,"natural visible frame recovers the same ready cache after bounded pending retries end");
  check(Handler.delays.size()==1&&Handler.delays.get(0)<=16,"host-ready frame schedules one immediate-frame rebind without a new cache event");
  notifications=search.getAdapter().notifications;before=hints.builds;Handler.delays.clear();
  for(int i=0;i<30;i++)searchView.getViewTreeObserver().draw();Handler.drain();
  equal(notifications,search.getAdapter().notifications,"settled idle frames do not rebind an already-completed serial");
  equal(before,hints.builds,"deferred recovery does not rebuild unrelated completed controllers");equal(0,Handler.delays.size(),"settled frames add no polling callbacks");
  search.pending=true;ContentLanguageRenderHooks.requestRefresh();Handler.one();
  equal(1,Handler.size(),"busy host retains exactly one fallback callback");
  search.pending=false;Handler.delays.clear();searchView.getViewTreeObserver().draw();
  equal(1,Handler.size(),"ready frame replaces rather than duplicates the pending fallback");
  check(Handler.delays.size()==1&&Handler.delays.get(0)<=16,"ready frame preempts the old 180ms fallback");
  Handler.drain();equal(notifications+1,search.getAdapter().notifications,"preempted fallback produces a single settled rebind");
  notifications=search.getAdapter().notifications;search.pending=true;ContentLanguageRenderHooks.requestRefresh();Handler.one();
  Runnable dequeued=Handler.take();check(dequeued!=null,"fixture dequeues the old fallback before its method enters");
  search.pending=false;onWorker(ContentLanguageRenderHooks::requestRefresh);equal(1,Handler.size(),"new result can replace an already-dequeued fallback");
  dequeued.run();equal(0,Handler.size(),"starting fallback consumes its queued replacement before releasing posted state");
  Handler.drain();equal(notifications+1,search.getAdapter().notifications,"dequeued-fallback race settles with one rebind");
  searchView.children.clear();for(int position:new int[]{0,0,-1,2,99}){android.view.View child=new android.view.View();child.position=position;searchView.children.add(child);}
  search.getAdapter().notified.clear();notifications=search.getAdapter().notifications;refresh();
  equal(notifications+2,search.getAdapter().notifications,"only valid unique visible positions notified");
  equal(Arrays.asList(0,2),search.getAdapter().notified,"invalid detached holder positions rejected");
  Runnable goodRebind=search.getAdapter().rebind;
  search.getAdapter().rebind=()->searchView.setAdapter(new RecyclerView.Adapter());notifications=search.getAdapter().notifications;refresh();
  equal(notifications+1,search.getAdapter().notifications,"adapter replacement during rebind stops old controller notifications");
  searchView.setAdapter(search.getAdapter());search.getAdapter().rebind=()->{search.pending=true;};notifications=search.getAdapter().notifications;refresh();
  equal(notifications+1,search.getAdapter().notifications,"new pending work during rebind prevents later notifications");
  equal(0,Handler.size(),"reentrant pending state cannot create endless polling");
  search.pending=false;search.getAdapter().rebind=goodRebind;searchView.children.clear();search.getAdapter().count=200;
  for(int i=0;i<100;i++){android.view.View child=new android.view.View();child.position=i;searchView.children.add(child);}
  notifications=search.getAdapter().notifications;refresh();equal(notifications+64,search.getAdapter().notifications,"visible notifications are capped at 64");
  searchView.shown=false;notifications=search.getAdapter().notifications;refresh();equal(notifications,search.getAdapter().notifications,"hidden search view receives no notifications");searchView.shown=true;
  equal(1,search.dataCalls,"guard retries never replay the search page");
  y9.l other=new y9.l();other.entity=e;fixture.Render.call(other,"I",new Class<?>[]{y9.c.class},holder);equal(TARGET,holder.text,"second audited row binder");
  ContentLanguageRuntime.audited=false;artist.setData(e,Boolean.FALSE,selected);equal(RAW,artist.rendered,"unaudited host no projection");before=artist.builds;refresh();equal(before,artist.builds,"unaudited host no refresh");ContentLanguageRuntime.audited=true;
  int libraryRefreshes=ContentLanguageLibraryDisplayHooks.refreshes;int rowRefreshes=ContentLanguageVisibleRows.refreshes;Handler.delays.clear();
  for(int i=0;i<20;i++)ContentLanguageRenderHooks.requestRefresh();equal(1,Handler.size(),"library and renderer refresh requests coalesce into one main task");
  check(Handler.delays.size()==1&&Handler.delays.get(0)<=16,"twenty cache results share one next-frame notification without the old 180ms delay");
  Handler.drain();equal(libraryRefreshes+1,ContentLanguageLibraryDisplayHooks.refreshes,"one coalesced serial reaches the independent library adapter once");equal(rowRefreshes+1,ContentLanguageVisibleRows.refreshes,"cache serial reaches visible frozen row observer");
  ContentLanguageRuntime.audited=false;libraryRefreshes=ContentLanguageLibraryDisplayHooks.refreshes;refresh();
  equal(libraryRefreshes+1,ContentLanguageLibraryDisplayHooks.refreshes,"verified library adapter can withdraw labels before Runtime readiness");ContentLanguageRuntime.audited=true;
  paged();
  pagedInPlace();
  searchSources();
  reobserve();
  for(int i=0;i<100;i++){ArtistEpoxyController temp=new ArtistEpoxyController();temp.setData(e,Boolean.FALSE,selected);attach(temp);}Field cs=ContentLanguageRenderHooks.class.getDeclaredField("controllers");cs.setAccessible(true);Field vs=ContentLanguageRenderHooks.class.getDeclaredField("views");vs.setAccessible(true);check(((List<?>)cs.get(null)).size()<=48,"controllers bounded");check(((List<?>)vs.get(null)).size()<=64,"recycler observers bounded");
  equal(0,ContentLanguageTrace.errors.size(),"no silent synthetic contract or refresh failures");equal(RAW,fixture.Render.draw(e),"outside render still raw after all refreshes");
  System.out.println("Content render production fixtures: "+checks+" assertions; synthetic renderer/lifecycle only; real UI acceptance NOT established");
 }
}
'''
}
# Compose row state, restart-group, lifecycle and ownership assertions execute
# against the real independent adapter in test_content_library_display_fixtures.py.
for name in ['SearchHintsEpoxyController','SearchLibraryTopHintsEpoxyController']:
 fixtures['com/apple/android/music/search/fragments/viewpager/'+name+'.java']='package com.apple.android.music.search.fragments.viewpager;import com.apple.android.music.mediaapi.models.MediaEntity;public class '+name+' extends com.airbnb.epoxy.r{public MediaEntity entity=new MediaEntity();public int builds;public String rendered;public void buildModels(){builds++;rendered=fixture.Render.draw(entity);}}'
fixtures['com/apple/android/music/search2/RecentlySearchedEpoxyController.java']='package com.apple.android.music.search2;public class RecentlySearchedEpoxyController extends com.airbnb.epoxy.r{public void buildModels(){}}'
for name in ['f','l']:
 fixtures['y9/'+name+'.java']='package y9;import com.apple.android.music.mediaapi.models.MediaEntity;public class '+name+'{public MediaEntity entity,x;public Runnable before;public void I(c holder){if(before!=null)before.run();holder.text=fixture.Render.draw(x==null?entity:x);}}'
files=[]
for name,content in fixtures.items():
 path=src/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(content);files.append(path)
implementation=Path(args.render)
subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(classes),str(implementation),*map(str,files)],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageRenderFixtureTests',*([] if args.case=='all' else [args.case])],check=True)
if args.case=='all':
 for options in [['6.5.2'],['6.5.4'],['unknown'],['6.5.3','deferred'],['6.5.2','deferred']]:
  subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageRenderFixtureTests',*options],check=True)
