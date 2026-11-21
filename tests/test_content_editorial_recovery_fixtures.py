#!/usr/bin/env python3
"""Real request installation and Radio recovery with synthetic host/Android ABI.

No Apple implementations, HTTP, device, playback, or Android process is used.
The request-hooks source can be an unchanged pre-integration copy: that source
must fail the offline-to-online regression because it installs no recovery hook.
"""
from pathlib import Path
import argparse
import subprocess
import sys

parser=argparse.ArgumentParser()
parser.add_argument('--build-dir',default='build/content-editorial-recovery-fixtures')
parser.add_argument('--hooks',default='app/src/main/java/cn/cxits/amenhancer/ContentLanguageRequestHooks.java')
parser.add_argument('--recovery',default='app/src/main/java/cn/cxits/amenhancer/ContentLanguageEditorialRecovery.java')
parser.add_argument('--request-fixtures',default=str(Path(__file__).with_name('test_content_request_fixtures.py')))
args=parser.parse_args()
base=Path(args.request_fixtures)
source=base.read_text(encoding='utf-8').split('files = []',1)[0]
original_argv=sys.argv
try:
    sys.argv=[str(base),'--build-dir',args.build_dir]
    namespace={'__file__':str(base.resolve())}
    exec(compile(source,str(base),'exec'),namespace)
finally:
    sys.argv=original_argv
fixtures=namespace['fixtures']
for name in list(fixtures):
    if name.endswith('Tests.java') or name.endswith('/ContentLanguageEditorialRecovery.java'):
        fixtures.pop(name)

fixtures.update({
'android/os/Looper.java':r'''package android.os;public final class Looper {private static final Thread THREAD=Thread.currentThread();private static final Looper MAIN=new Looper();public static Looper getMainLooper(){return MAIN;}public static Looper myLooper(){return Thread.currentThread()==THREAD?MAIN:null;}}''',
'android/os/Handler.java':r'''package android.os;public final class Handler {private static final java.util.Queue<Runnable> tasks=new java.util.concurrent.ConcurrentLinkedQueue<>();public static boolean accept=true;public Handler(Looper looper){}public boolean post(Runnable task){if(!accept)return false;tasks.add(task);return true;}public static void drain(){for(int i=0;!tasks.isEmpty();i++){if(i>1000)throw new AssertionError("unbounded handler scheduling");tasks.remove().run();}}}''',
'android/content/pm/PackageInfo.java':r'''package android.content.pm;public final class PackageInfo {public String versionName="6.5.3";public int versionCode=1599;}''',
'android/content/pm/PackageManager.java':r'''package android.content.pm;public final class PackageManager {public final PackageInfo info=new PackageInfo();public PackageInfo getPackageInfo(String name,int flags){return info;}}''',
'android/content/Context.java':r'''package android.content;public class Context {public static final String CONNECTIVITY_SERVICE="connectivity";public static final android.net.ConnectivityManager NETWORK=new android.net.ConnectivityManager();public final android.content.pm.PackageManager pm=new android.content.pm.PackageManager();public Context getApplicationContext(){return this;}public String getPackageName(){return "com.apple.android.music";}public android.content.pm.PackageManager getPackageManager(){return pm;}public Object getSystemService(String name){return NETWORK;}}''',
'android/app/Application.java':r'''package android.app;public class Application extends android.content.Context {protected void attach(android.content.Context context){}}''',
'android/net/Network.java':r'''package android.net;public final class Network {public final int id;public Network(int id){this.id=id;}}''',
'android/net/NetworkCapabilities.java':r'''package android.net;public final class NetworkCapabilities {public static final int NET_CAPABILITY_INTERNET=12,NET_CAPABILITY_VALIDATED=16;public final boolean internet,validated;public NetworkCapabilities(boolean internet,boolean validated){this.internet=internet;this.validated=validated;}public boolean hasCapability(int value){return value==12?internet:value==16&&validated;}}''',
'android/net/ConnectivityManager.java':r'''package android.net;public final class ConnectivityManager {public static class NetworkCallback {public void onAvailable(Network n){}public void onCapabilitiesChanged(Network n,NetworkCapabilities c){}public void onLost(Network n){}}public NetworkCallback callback;public Network active;public NetworkCapabilities capabilities;public int registrations;public void registerDefaultNetworkCallback(NetworkCallback c){registrations++;callback=c;}public Network getActiveNetwork(){return active;}public NetworkCapabilities getNetworkCapabilities(Network n){return n==active?capabilities:null;}public boolean validated(){return active!=null&&capabilities!=null&&capabilities.internet&&capabilities.validated;}public void offline(){Network old=active;active=null;capabilities=null;if(callback!=null&&old!=null)callback.onLost(old);}public void available(Network n){active=n;capabilities=null;if(callback!=null)callback.onAvailable(n);}public void capabilities(boolean internet,boolean valid){capabilities=new NetworkCapabilities(internet,valid);if(callback!=null)callback.onCapabilitiesChanged(active,capabilities);}public void online(int id){available(new Network(id));capabilities(true,true);}}''',
'android/graphics/Rect.java':r'''package android.graphics;public final class Rect {}''',
'android/view/ViewTreeObserver.java':r'''package android.view;public final class ViewTreeObserver {public interface OnPreDrawListener {boolean onPreDraw();}public final java.util.List<OnPreDrawListener> listeners=new java.util.ArrayList<>();public boolean isAlive(){return true;}public void addOnPreDrawListener(OnPreDrawListener listener){listeners.add(listener);}public void removeOnPreDrawListener(OnPreDrawListener listener){listeners.remove(listener);}public void draw(){for(OnPreDrawListener listener:new java.util.ArrayList<>(listeners))listener.onPreDraw();}}''',
'android/view/View.java':r'''package android.view;public class View {public interface OnAttachStateChangeListener {void onViewAttachedToWindow(View view);void onViewDetachedFromWindow(View view);}public static final int VISIBLE=0;public boolean attached=true,shown=true,onscreen=true;public int windowVisibility,scrollY=91;public final ViewTreeObserver observer=new ViewTreeObserver();public final java.util.List<OnAttachStateChangeListener> listeners=new java.util.ArrayList<>();public boolean isAttachedToWindow(){return attached;}public boolean isShown(){return shown;}public int getWindowVisibility(){return windowVisibility;}public boolean getGlobalVisibleRect(android.graphics.Rect rect){return onscreen;}public ViewTreeObserver getViewTreeObserver(){return observer;}public void addOnAttachStateChangeListener(OnAttachStateChangeListener listener){listeners.add(listener);}public void removeOnAttachStateChangeListener(OnAttachStateChangeListener listener){listeners.remove(listener);}public void detach(){attached=false;for(OnAttachStateChangeListener listener:new java.util.ArrayList<>(listeners))listener.onViewDetachedFromWindow(this);}public void attach(){attached=true;for(OnAttachStateChangeListener listener:new java.util.ArrayList<>(listeners))listener.onViewAttachedToWindow(this);}}''',
'androidx/fragment/app/m.java':r'''package androidx.fragment.app;public class m {public android.view.View view=new android.view.View();public boolean added=true,resumed=true,visible=true;public android.view.View getView(){return view;}public final boolean isAdded(){return added;}public final boolean isResumed(){return resumed;}public final boolean isVisible(){return visible;}public void onStart(){}public void onStop(){resumed=false;}public void onDestroyView(){view=null;}}''',
'z0/m.java':r'''package z0;public final class m {}''',
'ni/o0.java':r'''package ni;public interface o0 {Object getValue();}''',
'com/apple/android/music/mediaapi/models/Error.java':r'''package com.apple.android.music.mediaapi.models;public final class Error {public Integer status;public Error(Integer value){status=value;}public Integer getStatus(){return status;}public String getCode(){return "synthetic";}}''',
'com/apple/android/music/radio3/c.java':r'''package com.apple.android.music.radio3;public interface c {final class a implements c {public final java.util.List<com.apple.android.music.mediaapi.models.Error> a;public a(java.util.List<com.apple.android.music.mediaapi.models.Error> errors){a=errors;}}final class b implements c {public static final b INSTANCE=new b();}final class cSuccess implements c {}}''',
'com/apple/android/music/radio3/RadioViewModel.java':r'''package com.apple.android.music.radio3;public final class RadioViewModel {public static final class Flow implements ni.o0 {public Object value=new c.b();public Runnable onRead;public Object getValue(){Object current=value;if(onRead!=null){Runnable action=onRead;onRead=null;action.run();}return current;}}public Flow flow=new Flow();public int reloads;public boolean retainError;public ni.o0 getRadioUiStateFlow(){return flow;}public void reload(){if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper())throw new AssertionError("reload outside main");reloads++;if(!retainError&&android.content.Context.NETWORK.validated())flow.value=new c.cSuccess();}}''',
'com/apple/android/music/radio3/RadioFragment.java':r'''package com.apple.android.music.radio3;public final class RadioFragment extends androidx.fragment.app.m {public RadioViewModel model=new RadioViewModel();public final RadioViewModel I1(){return model;}public final void w1(z0.m composer){}public void reload(){I1().reload();}public void onStart(){super.onStart();reload();}}''',
'cn/cxits/amenhancer/HostRuntime.java':r'''package cn.cxits.amenhancer;final class HostRuntime {static volatile android.content.Context context=new android.content.Context();static final java.util.Queue<String> events=new java.util.concurrent.ConcurrentLinkedQueue<>();static void log(String name,String detail){events.add(name+" "+detail);}}''',
'cn/cxits/amenhancer/ContentLanguageRuntime.java':r'''package cn.cxits.amenhancer;final class ContentLanguageRuntime {static boolean audited=true;static long epoch;static boolean isAuditedHost(){return audited;}static long sourceGeneration(){return epoch;}}''',
'cn/cxits/amenhancer/ContentLanguageEditorialRecoveryTests.java':r'''
package cn.cxits.amenhancer;
import android.content.Context;import android.net.*;import android.os.Handler;import android.view.View;
import com.apple.android.music.radio3.*;import de.robv.android.xposed.XposedBridge;import java.util.*;
public final class ContentLanguageEditorialRecoveryTests {
 static int checks,nextNetwork=1;
 static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
 static void equal(Object expected,Object actual,String message){check(Objects.equals(expected,actual),message+" expected="+expected+" actual="+actual);}
 static void selected(String language,String region){
  android.os.Bundle state=new android.os.Bundle(),selection=new android.os.Bundle();
  selection.putString("catalogLanguage",language);selection.putString("editorialStorefront",region);
  state.putBundle("contentLanguages",selection);ContentLanguageRequestHooks.onConfig(state);
 }
 static void call(Object owner,String name)throws Exception {XposedBridge.invoke(owner.getClass().getMethod(name),owner);}
 static void render(RadioFragment fragment)throws Exception {XposedBridge.invoke(RadioFragment.class.getMethod("w1",z0.m.class),fragment,new z0.m());}
 static c.a error(Integer status){return new c.a(new ArrayList<>(Arrays.asList(new com.apple.android.music.mediaapi.models.Error(status))));}
 static RadioFragment pending(Integer status)throws Exception {
  Context.NETWORK.offline();Handler.drain();RadioFragment fragment=new RadioFragment();call(fragment,"onStart");
  fragment.model.flow.value=error(status);render(fragment);fragment.view.observer.draw();return fragment;
 }
 static void online(){Context.NETWORK.online(nextNetwork++);Handler.drain();}
 static void retire(RadioFragment fragment)throws Exception {call(fragment,"onStop");call(fragment,"onDestroyView");}
 static void recovery()throws Exception {
  RadioFragment fragment=pending(500);int before=fragment.model.reloads;online();
  equal(before+1,fragment.model.reloads,"same visible offline Radio must reload after validated network returns");
  check(fragment.model.flow.value instanceof c.cSuccess,"host reload can leave the simulated offline state");
  equal(91,fragment.view.scrollY,"recovery does not scroll a list");
  equal(1,Context.NETWORK.registrations,"one process-scoped normal connectivity callback");
  retire(fragment);
 }
 static void unchangedErrorOnce()throws Exception {
  RadioFragment fragment=pending(504);fragment.model.retainError=true;int before=fragment.model.reloads;online();
  for(int i=0;i<5;i++){Context.NETWORK.capabilities(true,true);Handler.drain();fragment.view.observer.draw();}
  equal(before+1,fragment.model.reloads,"one retry per identical Error state");
  Context.NETWORK.offline();Handler.drain();fragment.view.observer.draw();online();
  equal(before+1,fragment.model.reloads,"another network cycle cannot loop on the same Error");retire(fragment);
 }
 static void statusPolicy()throws Exception {
  for(Integer status:Arrays.asList(null,0,408,500,503,504)){RadioFragment fragment=pending(status);int before=fragment.model.reloads;online();equal(before+1,fragment.model.reloads,"retryable status "+status);retire(fragment);}
  for(Integer status:Arrays.asList(-1,200,400,401,403,404,429,600)){RadioFragment fragment=pending(status);int before=fragment.model.reloads;online();equal(before,fragment.model.reloads,"non-network/auth status excluded "+status);retire(fragment);}
  RadioFragment mixed=pending(500);((c.a)mixed.model.flow.value).a.add(new com.apple.android.music.mediaapi.models.Error(401));int before=mixed.model.reloads;online();equal(before,mixed.model.reloads,"later auth error prevents retry even when first status is 500");retire(mixed);
 }
 static void staleState()throws Exception {
  for(String mode:Arrays.asList("epoch","state","loading","success","view","model","flow","hidden","not_resumed","not_added","offscreen","detached","selection","audit","stop","destroy")){
   RadioFragment fragment=pending(500);RadioViewModel original=fragment.model;View view=fragment.view;int before=original.reloads;
   if(mode.equals("epoch"))ContentLanguageRuntime.epoch++;
   else if(mode.equals("state"))original.flow.value=error(500);
   else if(mode.equals("loading"))original.flow.value=c.b.INSTANCE;
   else if(mode.equals("success"))original.flow.value=new c.cSuccess();
   else if(mode.equals("view"))fragment.view=new View();
   else if(mode.equals("model"))fragment.model=new RadioViewModel();
   else if(mode.equals("flow"))original.flow=new RadioViewModel.Flow();
   else if(mode.equals("hidden"))fragment.visible=false;
   else if(mode.equals("not_resumed"))fragment.resumed=false;
   else if(mode.equals("not_added"))fragment.added=false;
   else if(mode.equals("offscreen"))view.onscreen=false;
   else if(mode.equals("detached"))view.detach();
   else if(mode.equals("selection"))selected("","");
   else if(mode.equals("audit"))ContentLanguageRuntime.audited=false;
   else if(mode.equals("stop"))call(fragment,"onStop");
   else if(mode.equals("destroy"))call(fragment,"onDestroyView");
   online();equal(before,original.reloads,"withdraw stale/hidden recovery: "+mode);
   selected("zh-Hans","");ContentLanguageRuntime.audited=true;
   if(!mode.equals("destroy"))retire(fragment);
   equal(0,view.observer.listeners.size(),"destroy releases observed view: "+mode);
   equal(0,view.listeners.size(),"destroy releases attach listener: "+mode);
  }
 }
 static void validatedAndThread()throws Exception {
  RadioFragment fragment=pending(500);int before=fragment.model.reloads;
  Context.NETWORK.available(new Network(nextNetwork++));Context.NETWORK.capabilities(true,false);Handler.drain();equal(before,fragment.model.reloads,"Internet without validation cannot retry");
  Context.NETWORK.capabilities(false,true);Handler.drain();equal(before,fragment.model.reloads,"validation without Internet cannot retry");
  Thread callback=new Thread(()->Context.NETWORK.capabilities(true,true));callback.start();callback.join();
  equal(before,fragment.model.reloads,"connectivity callback never calls reload on its own thread");Handler.drain();equal(before+1,fragment.model.reloads,"main-thread dispatch invokes host reload");retire(fragment);
 }
 static void noSyntheticOffline()throws Exception {
  online();RadioFragment fragment=new RadioFragment();call(fragment,"onStart");fragment.model.flow.value=error(500);render(fragment);int before=fragment.model.reloads;
  Context.NETWORK.available(new Network(nextNetwork++));Handler.drain();Context.NETWORK.capabilities(true,true);Handler.drain();
  equal(before,fragment.model.reloads,"onAvailable with unknown capabilities is not evidence of offline failure");
  retire(fragment);
 }
 static void composeErrorLater()throws Exception {
  Context.NETWORK.offline();Handler.drain();RadioFragment fragment=new RadioFragment();call(fragment,"onStart");fragment.model.flow.value=c.b.INSTANCE;render(fragment);
  fragment.model.flow.value=error(500);fragment.view.observer.draw();int before=fragment.model.reloads;online();
  equal(before+1,fragment.model.reloads,"bound pre-draw observes Error after the root composition was installed");retire(fragment);
 }
 static void regionOnly()throws Exception {selected("","cn");RadioFragment fragment=pending(500);int before=fragment.model.reloads;online();equal(before+1,fragment.model.reloads,"explicit editorial region also enables recovery");retire(fragment);selected("zh-Hans","");}
 public static void main(String[] args)throws Exception {
  if(args.length>0){if(args[0].equals("version"))HostRuntime.context.pm.info.versionName="6.5.4";else HostRuntime.context.pm.info.versionCode=1600;}
  ContentLanguageRequestHooks.install(ContentLanguageEditorialRecoveryTests.class.getClassLoader());selected("zh-Hans","");Handler.drain();
  if(args.length>0){RadioFragment fragment=pending(500);int before=fragment.model.reloads;online();equal(before,fragment.model.reloads,"unsupported exact host cannot auto-reload");equal(0,Context.NETWORK.registrations,"unsupported exact host cannot register recovery callback");System.out.println("Editorial recovery version gate: "+checks);return;}
  recovery();unchangedErrorOnce();statusPolicy();staleState();validatedAndThread();noSyntheticOffline();composeErrorLater();regionOnly();
  System.out.println("Editorial recovery production fixtures: "+checks+" assertions; synthetic only, real feed acceptance NOT established");
 }
}''',
})

bridge=fixtures['de/robv/android/xposed/XposedBridge.java']
if 'invokeOriginalMethod(' not in bridge:
    end=bridge.rfind('}')
    bridge=bridge[:end]+'''public static Object invokeOriginalMethod(java.lang.reflect.Member member,Object owner,Object[] args)throws Throwable {
 try{return ((java.lang.reflect.Method)member).invoke(owner,args);}catch(java.lang.reflect.InvocationTargetException failure){throw failure.getCause();}
}
'''+bridge[end:]
fixtures['de/robv/android/xposed/XposedBridge.java']=bridge

root=Path(args.build_dir);src=root/'src';classes=root/'classes';classes.mkdir(parents=True,exist_ok=True)
files=[]
for name,body in fixtures.items():
    path=src/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(body,encoding='utf-8');files.append(str(path))
impl=Path('app/src/main/java/cn/cxits/amenhancer')
production=[args.hooks,args.recovery,*[str(impl/name) for name in ('ContentLanguageRequestPolicy.java','ContentLanguageSourcePolicy.java','ContentLanguageHttpConcurrency.java','ContentLanguageHttpClientPool.java')]]
subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(classes),*production,*files],check=True)
for mode in ([],['version'],['code']):
    subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageEditorialRecoveryTests',*mode],check=True)
