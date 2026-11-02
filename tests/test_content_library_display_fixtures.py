#!/usr/bin/env python3
"""Production Compose library hooks with synthetic snapshot/composition lifecycles.
No Apple code, device, LSPosed, HTTP, credentials or real UI acceptance.
"""
from pathlib import Path
import argparse, ast, subprocess

parser=argparse.ArgumentParser()
parser.add_argument("--build-dir", default="build/content-library-display-fixtures")
parser.add_argument("--render-implementation", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageRenderHooks.java")
parser.add_argument("--library-implementation", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageLibraryDisplayHooks.java")
parser.add_argument("--without-library", action="store_true")
parser.add_argument("--broken-abi", action="store_true")
args=parser.parse_args()
root=Path(args.build_dir);src=root/"src";classes=root/"classes"
src.mkdir(parents=True,exist_ok=True);classes.mkdir(exist_ok=True)
# Reuse only literal synthetic contracts. Do not execute the other test runner.
tree=ast.parse(Path("tests/test_content_render_fixtures.py").read_text())
node=next(n for n in tree.body if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=="fixtures" for t in n.targets))
fixtures=ast.literal_eval(node.value)
fixtures={k:v for k,v in fixtures.items() if not k.endswith("Tests.java")}
if not args.without_library: fixtures.pop("cn/cxits/amenhancer/ContentLanguageLibraryDisplayHooks.java")
d="de/robv/android/xposed/XC_MethodHook.java"
fixtures[d]=fixtures[d].replace("public class XC_MethodHook{", "public class XC_MethodHook{public final int priority;public XC_MethodHook(){this(50);}public XC_MethodHook(int priority){this.priority=priority;}")
fixtures["de/robv/android/xposed/XposedBridge.java"]=r'''
package de.robv.android.xposed;
import java.lang.reflect.*;import java.util.*;
public final class XposedBridge {
 public static final Map<Method,List<XC_MethodHook>> hooks=new HashMap<>();
 public static Object hookMethod(Member member,XC_MethodHook hook){List<XC_MethodHook> values=hooks.computeIfAbsent((Method)member,k->new ArrayList<>());values.add(hook);values.sort((a,b)->Integer.compare(b.priority,a.priority));return hook;}
 public static Object invoke(Method method,Object owner,Object...args)throws Exception {
  List<XC_MethodHook> hs=hooks.getOrDefault(method,Collections.emptyList());XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.method=method;p.thisObject=owner;p.args=args;
  try{for(XC_MethodHook h:hs)h.beforeHookedMethod(p);try{method.setAccessible(true);p.result=method.invoke(owner,p.args);}catch(InvocationTargetException e){p.error=e.getCause();}
   for(int i=hs.size()-1;i>=0;i--)hs.get(i).afterHookedMethod(p);if(p.error!=null)throw p.error;return p.result;
  }catch(Exception e){throw e;}catch(Error e){throw e;}catch(Throwable e){throw new RuntimeException(e);}
 }
}
'''
for name in ["SearchHintsEpoxyController","SearchLibraryTopHintsEpoxyController"]:
 fixtures["com/apple/android/music/search/fragments/viewpager/"+name+".java"]="package com.apple.android.music.search.fragments.viewpager;public class "+name+" extends com.airbnb.epoxy.r{public void buildModels(){}}"
fixtures["com/apple/android/music/search2/RecentlySearchedEpoxyController.java"]="package com.apple.android.music.search2;public class RecentlySearchedEpoxyController extends com.airbnb.epoxy.r{public void buildModels(){}}"
for name in ["f","l"]:
 fixtures["y9/"+name+".java"]="package y9;public class "+name+"{public com.apple.android.music.mediaapi.models.MediaEntity x;public void I(c holder){}}"
fixtures["android/view/ViewTreeObserver.java"]=r'''
package android.view;
import java.util.*;
public class ViewTreeObserver {
 public boolean alive=true;
 public interface OnPreDrawListener{boolean onPreDraw();}
 public final List<OnPreDrawListener> preDrawListeners=new ArrayList<>();
 public void addOnPreDrawListener(OnPreDrawListener l){preDrawListeners.add(l);}
 public void removeOnPreDrawListener(OnPreDrawListener l){preDrawListeners.remove(l);}
 public void draw(){for(OnPreDrawListener l:new ArrayList<>(preDrawListeners))if(!l.onPreDraw())throw new AssertionError("draw canceled");}
 public final List<OnGlobalLayoutListener> listeners=new ArrayList<>();
 public boolean isAlive(){return alive;}
 public void addOnGlobalLayoutListener(OnGlobalLayoutListener l){if(listeners.contains(l))throw new AssertionError("duplicate listener");listeners.add(l);}
 public void removeOnGlobalLayoutListener(OnGlobalLayoutListener l){listeners.remove(l);}
 public void dispatch(){for(OnGlobalLayoutListener l:new ArrayList<>(listeners))l.onGlobalLayout();}
 public interface OnGlobalLayoutListener{void onGlobalLayout();}
}
'''
fixtures["android/view/View.java"]=fixtures["android/view/View.java"].replace("private final ViewTreeObserver tree=new ViewTreeObserver();", "public final ViewTreeObserver observer=new ViewTreeObserver();").replace("getViewTreeObserver(){return tree;}", "getViewTreeObserver(){return observer;}")
d="cn/cxits/amenhancer/ContentLanguageDisplayHooks.java"
fixtures[d]=fixtures[d].replace("static final ThreadLocal<Boolean> raw=", """static final ThreadLocal<java.util.ArrayDeque<Boolean>> guards=new ThreadLocal<>();
 static void enterOriginalValues(){java.util.ArrayDeque<Boolean> s=guards.get();if(s==null){s=new java.util.ArrayDeque<>();guards.set(s);}s.push(Boolean.TRUE.equals(raw.get()));raw.set(Boolean.TRUE);}
 static void leaveOriginalValues(){java.util.ArrayDeque<Boolean> s=guards.get();boolean prior=s.pop();if(s.isEmpty())guards.remove();if(prior)raw.set(Boolean.TRUE);else raw.remove();}
 static <T> T withOriginalValues(java.util.concurrent.Callable<T> call)throws Exception{
 Boolean prior=raw.get();raw.set(Boolean.TRUE);try{return call.call();}finally{if(prior==null)raw.remove();else raw.set(prior);}
}
 static final ThreadLocal<Boolean> raw=""")
if "static int captures;" not in fixtures[d]:
 fixtures[d]=fixtures[d].replace("static Runnable duringProject;", "static Runnable duringProject;static int captures;")
if "captures++" not in fixtures[d]:
 fixtures[d]=fixtures[d].replace("static Object captureRenderedIdentity(Object owner,Object attrs){", "static Object captureRenderedIdentity(Object owner,Object attrs){captures++;")
d="com/apple/android/music/mediaapi/models/MediaEntity.java"
fixtures[d]=fixtures[d].replace('public String id="resource-A";',r'''
public String id="101",type="songs";public Long persistent=0L;public Runnable beforeTitle;
public String getId(){return id;}public String getType(){return type;}public Long getPersistentId(){return persistent;}
public String getTitle(){if(beforeTitle!=null){Runnable r=beforeTitle;beforeTitle=null;r.run();}return (String)fixture.Render.call(fixture.Render.attrs(this),"getName",new Class<?>[0]);}
public String getSubtitle(){return (String)fixture.Render.call(fixture.Render.attrs(this),"getArtistName",new Class<?>[0]);}
''')
for name,kind in [("Song","songs"),("LibrarySong","library-songs"),("Album","albums"),("LibraryAlbum","library-albums"),("Artist","artists"),("LibraryArtist","library-artists"),("Playlist","playlists"),("LibraryPlaylist","library-playlists")]:
 fixtures["com/apple/android/music/mediaapi/models/"+name+".java"]="package com.apple.android.music.mediaapi.models;public class "+name+" extends MediaEntity{public "+name+'(){type="'+kind+'";}}'
for name in ["g","h"]:
 fixtures["com/apple/android/music/library3/"+name+".java"]="package com.apple.android.music.library3;public class "+name+"{}"
fixtures["com/apple/android/music/library2/LibraryViewModel.java"]="package com.apple.android.music.library2;public class LibraryViewModel{}"
fixtures["z0/m.java"]="package z0;public interface m{}"
fixtures["z0/z.java"]="package z0;public class z{}"
fixtures["z0/z1.java"]="package z0;public final class z1 extends z{}"
fixtures["z0/o.java"]=r'''
package z0;
import android.view.View;
import com.apple.android.music.mediaapi.models.MediaEntity;
public class o implements m {
 public View root=new View();public MediaEntity owner;
 public int renders;public String title,subtitle;public boolean skip,throwRow,disposed;
 public Object y(z local){if(b7.T.current.get()!=this)throw new AssertionError("LocalView read outside row restart group");if(local!=androidx.compose.ui.platform.AndroidCompositionLocals_androidKt.f)throw new AssertionError("wrong local");return root;}
 public void compose(MediaEntity next){owner=next;rerender();}
 public void rerender(){if(disposed)return;try{de.robv.android.xposed.XposedBridge.invoke(b7.T.row(),null,owner,0,new com.apple.android.music.library2.LibraryViewModel(),new com.apple.android.music.library3.g(),new com.apple.android.music.library3.h(),this,0);}catch(RuntimeException e){throw e;}catch(Exception e){throw new RuntimeException(e);}}
}
'''
fixtures["z0/n1.java"]=r'''
package z0;
import java.util.*;import android.os.*;
public class n1 {
 public static int reads,writes;public static Runnable duringRead;public Object value;
 private final Map<o,Boolean> subscribers=new WeakHashMap<>();
 public n1(Object value){this.value=value;}
 public Object getValue(){
  reads++;o composer=b7.T.current.get();if(composer==null)throw new AssertionError("state read outside row restart group");subscribers.put(composer,Boolean.TRUE);
  Runnable action=duringRead;if(action!=null){duringRead=null;action.run();}return value;
 }
 public void setValue(Object value){
  if(Looper.myLooper()!=Looper.getMainLooper())throw new AssertionError("off-main snapshot write");
  if(b7.T.current.get()!=null)throw new AssertionError("state written during composition");if(Objects.equals(this.value,value))return;this.value=value;writes++;
  for(o composer:new ArrayList<>(subscribers.keySet()))new Handler(Looper.getMainLooper()).postDelayed(composer::rerender,0);
 }
}
'''
fixtures["z0/w0.java"]="package z0;public final class w0 extends n1{public w0(Object value){super(value);}}"
fixtures["b7/T0.java"]="package b7;public final class T0{public static int creates;public static z0.w0 k(Object value){creates++;return new z0.w0(value);}}"
if args.broken_abi:
 fixtures["b7/T0.java"]=fixtures["b7/T0.java"].replace("static z0.w0 k", "static Object k")
fixtures["androidx/compose/ui/platform/AndroidCompositionLocals_androidKt.java"]="package androidx.compose.ui.platform;public final class AndroidCompositionLocals_androidKt{public static final z0.z1 f=new z0.z1();}"
fixtures["b7/T.java"]=r'''
package b7;
import java.lang.reflect.*;import com.apple.android.music.mediaapi.models.MediaEntity;
import com.apple.android.music.library2.LibraryViewModel;
public final class T {
 public static final ThreadLocal<z0.o> current=new ThreadLocal<>();
 public static Method row()throws Exception{return T.class.getDeclaredMethod("k",MediaEntity.class,int.class,LibraryViewModel.class,com.apple.android.music.library3.g.class,com.apple.android.music.library3.h.class,z0.m.class,int.class);}
 public static void k(MediaEntity entity,int index,LibraryViewModel model,com.apple.android.music.library3.g first,com.apple.android.music.library3.h second,z0.m composer,int flags){
  z0.o c=(z0.o)composer;z0.o prior=current.get();current.set(c);
  try{
   c.renders++;if(c.skip)return;
   c.title=(String)de.robv.android.xposed.XposedBridge.invoke(MediaEntity.class.getDeclaredMethod("getTitle"),entity);
   c.subtitle=entity.getSubtitle();
   if(c.throwRow)throw new IllegalStateException("synthetic row failure");
  }catch(RuntimeException e){throw e;}catch(Exception e){throw new RuntimeException(e);}
  finally{if(prior==null)current.remove();else current.set(prior);}
 }
}
'''
fixtures["cn/cxits/amenhancer/ContentLanguageLibraryDisplayFixtureTests.java"]=r'''
package cn.cxits.amenhancer;
import java.lang.reflect.*;import java.util.*;import java.util.concurrent.atomic.*;
import android.os.*;import android.view.View;
import com.apple.android.music.mediaapi.models.*;
public final class ContentLanguageLibraryDisplayFixtureTests {
 static int checks,readAdmissions,afterAdmissions,renderedAdmissions;
 static void check(boolean actual,String label){checks++;if(!actual)throw new AssertionError(label);}
 static void equal(Object expected,Object actual,String label){check(Objects.equals(expected,actual),label+" expected="+expected+" actual="+actual);}
 static void refresh(){ContentLanguageRenderHooks.requestRefresh();Handler.drain();}
 static Song song(String id,String target){Song e=new Song();e.id=id;e.target=new String[]{target,target+" artist",target+" album"};return e;}
 static final class UnknownSong extends Song{}
 static final class UnknownComposer extends z0.o{}
 static void noScope(String label){check(!ContentLanguageRenderHooks.isScoped(),label);}
 public static void main(String[] args)throws Exception{
  Looper.getMainLooper();
  String version=args.length>0?args[0]:"6.5.3";
  boolean broken=args.length>1&&args[1].equals("broken");
  HostRuntime.context=new android.content.Context(version);
  // Model the existing lower-priority display callback before installing the
  // library hook: hidden/early rows must be guarded before either callback runs.
  de.robv.android.xposed.XposedBridge.hookMethod(MediaEntity.class.getDeclaredMethod("getTitle"),new de.robv.android.xposed.XC_MethodHook(){
   @Override protected void beforeHookedMethod(MethodHookParam p){if(ContentLanguageDisplayHooks.renderAttributeAccessAllowed()&&Looper.myLooper()==Looper.getMainLooper()&&ContentLanguageRuntime.audited){readAdmissions++;if(ContentLanguageRenderHooks.isActive())renderedAdmissions++;}}
   @Override protected void afterHookedMethod(MethodHookParam p){if(ContentLanguageDisplayHooks.renderAttributeAccessAllowed()&&Looper.myLooper()==Looper.getMainLooper()&&ContentLanguageRuntime.audited)afterAdmissions++;}
  });
  ContentLanguageRenderHooks.install(ContentLanguageLibraryDisplayFixtureTests.class.getClassLoader());
  Song a=song("101","target A");a.eligible=false;
  z0.o c=new z0.o();c.compose(a);
  equal("raw title",c.title,"cache miss preserves original title");
  equal("raw artist",c.subtitle,"cache miss preserves original artist");
  noScope("row scope always closes");
  z0.n1 hostState=new z0.n1("host-owned");
  a.eligible=true;refresh();
  if(!version.equals("6.5.3")||broken){
   equal("raw title",c.title,"unknown release or ABI cannot refresh with guessed contracts");
   equal(0,b7.T0.creates,"unsupported contract creates no snapshot state");
   check(!de.robv.android.xposed.XposedBridge.hooks.containsKey(b7.T.row()),"unsupported row not hooked");
   noScope("unsupported row has no projection scope");
   System.out.println("Library Compose gate: "+checks+" assertions; no device acceptance");return;
  }
  equal("target A",c.title,"cache activation reruns the existing composition without re-opening the page");
  equal("target A artist",c.subtitle,"same row subtitle projects in its resource scope");
  equal("host-owned",hostState.value,"Apple-owned snapshot state is untouched");
  equal("101",a.id,"catalog identity unchanged");
  equal("raw title",a.attributes.raw[0],"raw title remains unchanged");
  equal("raw artist",a.attributes.raw[1],"raw artist remains unchanged");
  check(z0.n1.reads>0&&z0.n1.writes>0,"actual snapshot read and write path executed");
  noScope("scope closes after async recomposition");
  int count=b7.T0.creates;int writes=z0.n1.writes;
  c.rerender();equal(count,b7.T0.creates,"recomposed row reuses only its module state");
  equal(writes,z0.n1.writes,"display read never writes snapshot state");
  int rowRenders=c.renders,stateWrites=z0.n1.writes;
  for(int i=0;i<20;i++)ContentLanguageRenderHooks.requestRefresh();equal(1,Handler.size(),"twenty activations share one bounded renderer task");
  Handler.drain();equal(stateWrites+1,z0.n1.writes,"coalesced activations write the current module state once");
  equal(rowRenders+1,c.renders,"coalesced activations rerender the row once");writes=z0.n1.writes;
  z0.o sameView=new z0.o();sameView.root=c.root;sameView.compose(a);
  equal(count,b7.T0.creates,"sibling rows in the same LocalView share one module epoch");
  z0.o distinct=new z0.o();distinct.compose(a);equal(count+1,b7.T0.creates,"distinct LocalViews keep independent lifecycle state");
  int disposedRenders=distinct.renders;distinct.disposed=true;refresh();equal(disposedRenders,distinct.renders,"disposed host composition is not revived by state invalidation");
  sameView.disposed=true;distinct.root.attach(false);writes=z0.n1.writes;
  Song b=song("202","target B");
  ContentLanguageRenderHooks.requestRefresh();c.owner=b;Handler.drain();
  equal("target B",c.title,"reused view reads its current resource after a queued invalidation");
  check(!c.title.equals("target A"),"prior resource cannot carry its projection to reused row");
  ContentLanguageRuntime.generation++;b.eligible=false;refresh();
  equal("raw title",c.title,"account or policy invalidation withdraws old title");
  equal("raw artist",c.subtitle,"account or policy invalidation withdraws old artist");
  b.eligible=true;b.target[0]="target B next";ContentLanguageRuntime.generation++;refresh();
  equal("target B next",c.title,"language change selects the current cache projection");
  z0.n1.duringRead=()->ContentLanguageRuntime.generation++;c.rerender();
  equal("raw title",c.title,"policy change during subscription rejects stale row scope");
  noScope("policy race closes scope");
  c.rerender();equal("target B next",c.title,"fresh composition recovers after policy race");
  z0.n1.duringRead=()->b.id="203";c.rerender();
  equal("raw title",c.title,"identity changes around subscription reject stale scope");
  noScope("identity race closes scope");
  b.id="202";c.rerender();
  AtomicReference<String> unrelated=new AtomicReference<>();
  Song other=song("999","wrong target");
  b.beforeTitle=()->unrelated.set((String)fixture.Render.call(other,"getTitle",new Class<?>[0]));
  c.rerender();equal("raw title",unrelated.get(),"nested unrelated entity cannot borrow library-row attribute ownership");
  equal("target B next",c.title,"row owner still projects after unrelated read");
  z0.o nested=new z0.o();Song inner=song("303","inner target");
  b.beforeTitle=()->nested.compose(inner);c.rerender();
  equal("inner target",nested.title,"nested audited row gets its own scope");
  equal("target B next",c.title,"nested row restores parent scope");
  noScope("nested rows leave no scope");
  c.throwRow=true;
  try{c.rerender();throw new AssertionError("row should throw");}catch(IllegalStateException expected){checks++;}
  noScope("host exception cleans library scope");c.throwRow=false;
  b.beforeTitle=()->{throw new IllegalStateException("synthetic getter failure");};
  try{c.rerender();throw new AssertionError("getter should throw");}catch(IllegalStateException expected){checks++;}
  noScope("getter exception cleans library scope");
  int reads=z0.n1.reads;
  ContentLanguageDisplayHooks.withOriginalValues(()->{c.rerender();return null;});
  equal(reads,z0.n1.reads,"baseline and conversion reads never subscribe");
  equal("raw title",c.title,"raw read guards stay authoritative");
  c.rerender();
  c.root.shown=false;c.root.observer.dispatch();
  b.target[0]="after hidden";refresh();
  c.root.shown=true;c.root.observer.dispatch();Handler.drain();
  equal("after hidden",c.title,"host visibility event refreshes a revealed composition");
  c.root.attach(false);equal(0,c.root.observer.listeners.size(),"detach removes layout observation");
  int detachedRenders=c.renders;b.target[0]="after detach";refresh();
  equal(detachedRenders,c.renders,"detached root receives no state-triggered recomposition");
  c.root.attach(true);Handler.drain();
  equal("after detach",c.title,"reattach invalidates with current language");
  equal(1,c.root.observer.listeners.size(),"reattach registers one lifecycle observer");
  count=b7.T0.creates;z0.o off=new z0.o();Song offSong=song("404","off target");
  AtomicReference<Throwable> error=new AtomicReference<>();
  Thread worker=new Thread(()->{try{off.compose(offSong);}catch(Throwable failure){error.set(failure);}});
  worker.start();worker.join();equal(null,error.get(),"worker original render completes");
  equal(count,b7.T0.creates,"worker render does not create Compose state or UI ownership");
  equal("raw title",off.title,"unaudited worker gets raw fields");
  z0.o unknown=new z0.o();UnknownSong u=new UnknownSong();unknown.compose(u);
  equal(count,b7.T0.creates,"unknown resource subclass receives no state");
  equal("raw title",unknown.title,"unknown resource subclass remains raw");
  UnknownComposer different=new UnknownComposer();different.compose(a);
  equal(count,b7.T0.creates,"unknown Composer subclass is not guessed");
  a.type="artists";z0.o mismatch=new z0.o();mismatch.compose(a);
  equal(count,b7.T0.creates,"declared type mismatch does not subscribe");a.type="songs";
  int beforeReads=readAdmissions,beforeAfter=afterAdmissions;
  z0.o hidden=new z0.o();hidden.root.shown=false;hidden.compose(a);
  equal(beforeReads,readAdmissions,"hidden-row original guard precedes earlier-installed display callbacks");
  equal(beforeAfter,afterAdmissions,"hidden-row original guard remains through lower-priority after callbacks");
  equal(count+1,b7.T0.creates,"initially hidden composition subscribes only to module epoch");
  equal("raw title",hidden.title,"initially hidden composition never projects");
  hidden.root.shown=true;hidden.root.observer.dispatch();Handler.drain();
  equal("target A",hidden.title,"first reveal uses the then-current cache");
  count=b7.T0.creates;
  beforeReads=readAdmissions;
  z0.o unborn=new z0.o();unborn.root.attached=false;unborn.compose(a);
  equal(beforeReads,readAdmissions,"detached-row original guard precedes display acquisition");
  equal(count+1,b7.T0.creates,"initial detached composition retains an epoch subscription");
  equal("raw title",unborn.title,"initial detached composition cannot project");
  equal(0,unborn.root.observer.listeners.size(),"no layout observation before attachment");
  unborn.root.attach(true);Handler.drain();equal("target A",unborn.title,"first attachment refreshes the existing composition");
  count=b7.T0.creates;
  z0.o absent=new z0.o();absent.root=null;absent.compose(a);
  equal(count,b7.T0.creates,"missing LocalView stays raw");
  int skippedReads=z0.n1.reads;
  z0.o skipped=new z0.o();skipped.skip=true;skipped.compose(a);
  equal(skippedReads,z0.n1.reads,"skipped restart group does not read a module snapshot from the parent group");
  equal(count,b7.T0.creates,"skipped row never reads state from a parent restart group");
  ContentLanguageRuntime.audited=false;z0.o unaudited=new z0.o();int proofs=ContentLanguageDisplayHooks.captures;unaudited.compose(a);
  equal(count+1,b7.T0.creates,"verified UI may subscribe before Runtime preparation");
  equal("raw title",unaudited.title,"Runtime unready composition remains original");
  equal(proofs,ContentLanguageDisplayHooks.captures,"early subscription performs no source proof or projection");
  ContentLanguageRuntime.audited=true;refresh();equal("target A",unaudited.title,"Runtime preparation refreshes the existing early composition");
  // Native LibraryPlaylist has the catalog-shaped declared type, while its
  // exact source proof remains the responsibility of DisplayHooks.
  LibraryPlaylist nativePlaylist=new LibraryPlaylist();nativePlaylist.type="playlists";nativePlaylist.id="native-playlist";
  nativePlaylist.target=new String[]{"中文原生歌单","",""};z0.o nativeList=new z0.o();
  int beforeRendered=renderedAdmissions;nativeList.compose(nativePlaylist);
  equal("中文原生歌单",nativeList.title,"native LibraryPlaylist uses the audited current-row projection scope");
  check(renderedAdmissions>beforeRendered,"native LibraryPlaylist acquisition is marked rendered");
  nativePlaylist.type="albums";count=b7.T0.creates;z0.o invalidNative=new z0.o();invalidNative.compose(nativePlaylist);
  equal("raw title",invalidNative.title,"native playlist compatibility rejects unrelated declared types");
  equal(count,b7.T0.creates,"unrelated declared type creates no row state");
  nativeList.disposed=true;
  LibraryArtist pidArtist=new LibraryArtist();pidArtist.id="";pidArtist.persistent=701L;pidArtist.eligible=false;
  pidArtist.target=new String[]{"中文资料库艺人","",""};z0.o pidRow=new z0.o();beforeRendered=renderedAdmissions;pidRow.compose(pidArtist);
  check(renderedAdmissions>beforeRendered,"PID-only native artist enters visible acquisition before opening or playback");
  pidArtist.eligible=true;refresh();equal("中文资料库艺人",pidRow.title,"PID-only native artist refreshes when its target cache arrives");
  z0.n1.duringRead=()->pidArtist.persistent=702L;pidRow.rerender();equal("raw title",pidRow.title,"PID mutation during subscription rejects the stale owner scope");
  pidRow.rerender();equal("中文资料库艺人",pidRow.title,"fresh composition may observe the current native PID");
  LibraryArtist noIdentity=new LibraryArtist();noIdentity.id="";noIdentity.persistent=0L;count=b7.T0.creates;new z0.o().compose(noIdentity);
  equal(count,b7.T0.creates,"empty native ID without a PID creates no subscription");
  Artist invalidCatalog=new Artist();invalidCatalog.id="";invalidCatalog.persistent=703L;new z0.o().compose(invalidCatalog);
  equal(count,b7.T0.creates,"PID cannot authorize an ID-less catalog entity subscription");
  pidRow.disposed=true;pidRow.root.attach(false);
  // A retained LocalView can remain attached and isShown while outside the
  // window. It may subscribe for later visibility, but must not acquire names.
  z0.o offscreen=new z0.o();offscreen.root.onscreen=false;
  beforeReads=readAdmissions;beforeRendered=renderedAdmissions;offscreen.compose(a);
  equal(beforeReads,readAdmissions,"offscreen retained page does not admit speculative getters");
  equal(beforeRendered,renderedAdmissions,"offscreen retained page does not claim rendered priority");
  equal("raw title",offscreen.title,"offscreen root only subscribes to the module epoch");
  offscreen.root.onscreen=true;offscreen.root.observer.dispatch();Handler.drain();
  equal("target A",offscreen.title,"viewport entry refreshes the retained composition automatically");
  z0.o hiddenWindow=new z0.o();hiddenWindow.root.windowVisibility=4;
  beforeReads=readAdmissions;hiddenWindow.compose(a);
  equal(beforeReads,readAdmissions,"hidden window cannot admit foreground material reads");
  equal("raw title",hiddenWindow.title,"hidden-window composition retains original text");
  hiddenWindow.root.windowVisibility=View.VISIBLE;hiddenWindow.root.observer.dispatch();Handler.drain();
  equal("target A",hiddenWindow.title,"window becoming visible refreshes current material");
  // Keep old roots alive to reproduce navigation beyond the capacity. An old
  // hidden root must not permanently prevent a new visible page subscribing.
  java.util.List<z0.o> retained=new java.util.ArrayList<>();
  for(int i=0;i<24;i++){
   z0.o more=new z0.o();Song next=song(Integer.toString(1000+i),"bounded "+i);next.eligible=false;more.compose(next);
   retained.add(more);more.root.onscreen=false;more.root.observer.dispatch();
  }
  z0.o evicted=retained.get(0);equal(0,evicted.root.attachListenerCount(),"capacity eviction removes the old root attach listener");
  equal(0,evicted.root.observer.listeners.size(),"capacity eviction removes the old root layout observer");
  z0.o latest=retained.get(retained.size()-1);latest.root.onscreen=true;latest.root.observer.dispatch();
  latest.owner.eligible=true;refresh();equal("bounded 23",latest.title,"new visible page still refreshes after more than sixteen retained old roots");
  equal(1,latest.root.attachListenerCount(),"retained root has one owned attach listener");
  equal(1,latest.root.observer.listeners.size(),"retained root has one owned layout observer");
  int beforeEvicted=Handler.size();evicted.root.observer.dispatch();equal(beforeEvicted,Handler.size(),"evicted root cannot schedule stale refresh");
  Field state=ContentLanguageLibraryDisplayHooks.class.getDeclaredField("views");state.setAccessible(true);
  check(((List<?>)state.get(null)).size()<=16,"module snapshot states are bounded");
  equal(0,ContentLanguageTrace.errors.size(),"no swallowed contract or refresh errors");
  noScope("all scenarios leave the host outside module render scope");
  check(ContentLanguageTrace.events.stream().anyMatch(s->s.startsWith("CONTENT_LIBRARY_RENDER")&&s.contains("invalidated")),"invalidation diagnostic reports real state writes");
  System.out.println("Library Compose production fixtures: "+checks+" assertions; synthetic callbacks and snapshot lifecycle only; device acceptance NOT established");
 }
}
'''
files=[]
for name,content in fixtures.items():
 path=src/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(content);files.append(path)
implementations=[Path(args.render_implementation)]
if not args.without_library:implementations.append(Path(args.library_implementation))
subprocess.run(["javac","--release","8","-encoding","UTF-8","-d",str(classes),*map(str,implementations),*map(str,files)],check=True)
cases=[["6.5.3","broken"]] if args.broken_abi else [[],["6.5.2"],["unknown"]]
for case in cases:
 subprocess.run(["java","-cp",str(classes),"cn.cxits.amenhancer.ContentLanguageLibraryDisplayFixtureTests",*case],check=True)
