#!/usr/bin/env python3
"""Real Header/Display hook entry points with synthetic 6.5.3 toolbar ABI.

No Apple implementation is copied or loaded. These assertions establish adapter
regressions; they do not prove LSPosed injection or the physical phone's UI.
"""
from pathlib import Path
import argparse
import subprocess
import sys

parser = argparse.ArgumentParser()
parser.add_argument('--header-implementation', default='app/src/main/java/cn/cxits/amenhancer/ContentLanguageHeaderDisplayHooks.java')
parser.add_argument('--toolbar-implementation', default='app/src/main/java/cn/cxits/amenhancer/ContentLanguageAlbumToolbarDisplayHooks.java')
parser.add_argument('--build-dir', default='build/content-album-toolbar-fixtures')
args = parser.parse_args()
base = Path('tests/test_content_header_fixtures.py').read_text(encoding='utf-8')
marker = 'files=[]'
if base.count(marker) != 1:
    raise RuntimeError('Header fixture definition boundary changed')
prior = sys.argv
try:
    sys.argv = [prior[0], '--build-dir', args.build_dir]
    shared = {}
    exec(compile(base.split(marker)[0], 'tests/test_content_header_fixtures.py', 'exec'), shared)
finally:
    sys.argv = prior
fixtures, src, classes = shared['fixtures'], shared['src'], shared['classes']
fixtures.pop('cn/cxits/amenhancer/ContentLanguageAlbumToolbarDisplayHooks.java', None)
fixtures.update({
'android/os/Handler.java': r'''package android.os;public final class Handler {
 private static final java.util.ArrayDeque<Runnable> pending=new java.util.ArrayDeque<>();
 public Handler(Looper looper){if(looper!=Looper.getMainLooper())throw new AssertionError("wrong UI looper");}
 public boolean post(Runnable task){pending.addLast(task);return true;}
 public static void drain(){int count=0;while(!pending.isEmpty()){if(++count>100)throw new AssertionError("unbounded posted refresh");pending.removeFirst().run();}}
}''',
'android/view/View.java': r'''package android.view;public class View {
 public boolean attached=true,shown=true;private int id;
 public boolean isAttachedToWindow(){return attached;}public boolean isShown(){return shown;}
 public int getId(){return id;}public void setId(int value){id=value;}
}''',
'android/app/Activity.java': r'''package android.app;public class Activity {
 public final java.util.Map<Integer,android.view.View> views=new java.util.HashMap<>();
 public android.view.View findViewById(int id){return views.get(id);}
}''',
'androidx/fragment/app/m.java': r'''package androidx.fragment.app;public class m {
 public android.app.Activity activity;public android.view.View view=new android.view.View();
 public boolean added=true,resumed=true,visible=true;
 public android.view.View getView(){return view;}public final boolean isAdded(){return added;}
 public final boolean isResumed(){return resumed;}public final boolean isVisible(){return visible;}
}''',
'com/apple/android/music/common/activity/BaseActivity.java': r'''package com.apple.android.music.common.activity;
public class BaseActivity extends android.app.Activity {
 public com.apple.android.music.common.views.CustomTextView l0=new com.apple.android.music.common.views.CustomTextView();
 public final BaseActivity$5 callback=new BaseActivity$5(this);public boolean deferred;public com.apple.android.music.common.BaseActivityFragment foreground;
 public final java.util.List<String> pending=new java.util.ArrayList<>();public int requests,callbacks;
 public BaseActivity(){l0.setId(0x7f0a0746);views.put(l0.getId(),l0);}
 public void title(String text){requests++;if(deferred)pending.add(text);else deliver(text);}
 public void deliver(String text){try{de.robv.android.xposed.XposedBridge.invoke(BaseActivity$5.class.getDeclaredMethod("onUpdate",String.class),callback,text);}catch(Exception e){throw new RuntimeException(e);}}
 public void next(){deliver(pending.remove(0));}
}''',
'com/apple/android/music/common/activity/BaseActivity$5.java': r'''package com.apple.android.music.common.activity;
public final class BaseActivity$5 {
 public final BaseActivity this$0;public BaseActivity$5(BaseActivity activity){this$0=activity;}
 public void onUpdate(String text){this$0.callbacks++;((android.widget.TextView)this$0.findViewById(0x7f0a0746)).setText(text);}
}''',
'com/apple/android/music/common/BaseActivityFragment.java': r'''package com.apple.android.music.common;
public class BaseActivityFragment extends androidx.fragment.app.m {
 public android.app.Activity getActivity(){return activity;}
 public String attribute;public boolean shouldNotify(){return ((com.apple.android.music.common.activity.BaseActivity)activity).foreground==this;}
 public void setActionBarTitle(String text){if(shouldNotify())((com.apple.android.music.common.activity.BaseActivity)activity).title(text);attribute=text;}
 public final void hostTitle(String text){try{de.robv.android.xposed.XposedBridge.invoke(BaseActivityFragment.class.getDeclaredMethod("setActionBarTitle",String.class),this,text);}catch(Exception e){throw new RuntimeException(e);}}
}''',
'com/apple/android/music/collection/mediaapi/fragment/AlbumFragment.java': r'''package com.apple.android.music.collection.mediaapi.fragment;
public class AlbumFragment extends com.apple.android.music.common.BaseActivityFragment {
 public com.apple.android.music.collection.mediaapi.controller.AlbumPageController h=new com.apple.android.music.collection.mediaapi.controller.AlbumPageController();
 public final void onResume(){resumed=true;}public final void onPause(){resumed=false;}
 public final void onStop(){resumed=false;}public final void onDestroyView(){view=null;}
 public final void onTitleViewScrolled(int position,float offset){}public final void refreshViews(){}
 public final void onFragmentChange(boolean changed){}
}''',
'cn/cxits/amenhancer/ContentLanguageAlbumToolbarFixtureTests.java': r'''
package cn.cxits.amenhancer;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import com.apple.android.music.common.activity.BaseActivity;
import com.apple.android.music.common.BaseActivityFragment;
import com.apple.android.music.collection.mediaapi.fragment.AlbumFragment;
import com.apple.android.music.mediaapi.models.Album;
import de.robv.android.xposed.XposedBridge;
public final class ContentLanguageAlbumToolbarFixtureTests {
 static int checks;
 static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 static void eq(Object expected,Object actual,String why){check(Objects.equals(expected,actual),why+" expected="+expected+" actual="+actual);}
 static String text(BaseActivity activity){return activity.l0.getText().toString();}
 static void reset(){ContentLanguageRuntime.selected=true;ContentLanguageRuntime.accountKnown=true;ContentLanguageRuntime.currentPolicy=1;ContentLanguageRuntime.cachedPolicy=1;ContentLanguageRuntime.aliasAvailable=true;ContentLanguageRuntime.aliasAmbiguous=false;ContentLanguageRuntime.auditedHost=true;ContentLanguageRuntime.targetPrefix="target";ContentLanguageRuntime.displayGeneration++;}
 static void refresh(){ContentLanguageHeaderDisplayHooks.refreshAttached();}
 static void epoch(){ContentLanguageRuntime.displayGeneration++;}
 static AlbumFragment page(Album album){AlbumFragment page=new AlbumFragment();page.activity=new BaseActivity();((BaseActivity)page.activity).foreground=page;page.h.setAlbum(album);return page;}
 static BaseActivity activity(AlbumFragment page){return (BaseActivity)page.activity;}
 static void request(AlbumFragment page){activity(page).foreground=page;page.hostTitle(page.h.getAlbum().title);}
 static void life(AlbumFragment page,String method)throws Exception{XposedBridge.invoke(AlbumFragment.class.getDeclaredMethod(method),page);}
 static BaseActivityFragment foreign(BaseActivity activity){BaseActivityFragment page=new BaseActivityFragment();page.activity=activity;return page;}
 static void takeTitle(BaseActivityFragment page,String value){((BaseActivity)page.activity).foreground=page;page.hostTitle(value);}
 static void firstRegression()throws Exception {
  reset();Album album=new Album();
  com.apple.android.music.y model=new com.apple.android.music.y();model.N=album.title;model.O=album.attributes.artist;
  model.k=new k6.r(new com.apple.android.music.collection.mediaapi.controller.AlbumPageController(),album);
  n7.X3 header=new n7.X3();XposedBridge.invoke(com.apple.android.music.y.class.getDeclaredMethod("J",androidx.databinding.ViewDataBinding.class),model,header);header.n();
  eq("target-albums-101:title",header.c0.getText().toString(),"existing expanded album header is already projected");
  AlbumFragment page=page(album);BaseActivity activity=activity(page);request(page);
  eq("target-albums-101:title",text(activity),"same album collapsed main_title must consume the current header snapshot");
  eq("original-101:title",album.title,"Album title is never rewritten");
  eq("original-101:artist",album.attributes.artist,"Album attributes stay original");
  check(page.h.getAlbum()==album,"controller's current Album identity is unchanged");
  eq("original-101:title",model.N,"Epoxy frozen title remains original");
  eq("original-101:title",header.p0,"expanded binding property remains original");
  eq(1,activity.requests,"module does not replay the native title setter");
  int calls=activity.callbacks,binds=model.bindCalls;
  ContentLanguageRuntime.targetPrefix="next";epoch();refresh();
  eq("next-albums-101:title",text(activity),"cache-ready refresh updates the same collapsed title");
  eq(1,activity.requests,"cache-ready update does not issue a host title request");
  eq(calls,activity.callbacks,"cache-ready update does not replay a native callback");
  eq(binds,model.bindCalls,"toolbar refresh never rebinds the Epoxy list");
 }
 static void cacheAndWithdrawal()throws Exception {
  reset();ContentLanguageRuntime.currentPolicy=2;AlbumFragment page=page(new Album());BaseActivity activity=activity(page);request(page);
  eq("original-101:title",text(activity),"cold cache displays the host original");
  ContentLanguageRuntime.cachedPolicy=2;ContentLanguageRuntime.targetPrefix="late";refresh();
  eq("late-albums-101:title",text(activity),"late cache completion refreshes without scrolling or setter replay");
  ContentLanguageRuntime.cachedPolicy=3;refresh();eq("original-101:title",text(activity),"same-epoch cache withdrawal restores the original");
  ContentLanguageRuntime.cachedPolicy=2;refresh();eq("late-albums-101:title",text(activity),"same-epoch cache restoration projects again");
  ContentLanguageRuntime.selected=false;refresh();eq("original-101:title",text(activity),"follow official withdraws only the owned label");
  ContentLanguageRuntime.selected=true;refresh();eq("late-albums-101:title",text(activity),"selected language resumes from memory");
  ContentLanguageRuntime.accountKnown=false;refresh();eq("original-101:title",text(activity),"account/source loss withdraws the toolbar label");
  ContentLanguageRuntime.accountKnown=true;refresh();eq("late-albums-101:title",text(activity),"restored current source proof can project");
  activity.l0.setText("External custom title");int writes=activity.l0.writes;refresh();
  eq("External custom title",text(activity),"foreign control text is preserved");eq(writes,activity.l0.writes,"refresh cannot claim unowned text");
  activity.deliver("original-101:title");eq("late-albums-101:title",text(activity),"exact observed host callback reestablishes the raw label boundary");
  activity.deliver("Other host title");refresh();eq("Other host title",text(activity),"unrelated native title callback never authorizes album text");
 }
 static void activityOwnership()throws Exception {
  reset();AlbumFragment page=page(new Album());BaseActivity activity=activity(page);request(page);
  BaseActivityFragment other=foreign(activity);takeTitle(other,"original-101:title");
  eq("original-101:title",text(activity),"a different Fragment's identical title is not an album owner");
  int writes=activity.l0.writes;ContentLanguageRuntime.targetPrefix="stale";epoch();refresh();
  eq("original-101:title",text(activity),"old album refresh cannot overwrite the shared toolbar's new owner");eq(writes,activity.l0.writes,"revoked toolbar produces no extra writes");
  request(page);eq("stale-albums-101:title",text(activity),"new explicit album title request establishes a fresh owner");
  activity.deferred=true;page.hostTitle("original-101:title");takeTitle(other,"original-101:title");
  activity.next();eq("original-101:title",text(activity),"delayed callback from a revoked album does not project");
  activity.next();eq("original-101:title",text(activity),"new foreign callback with the same text remains foreign");
  activity.deferred=false;
  AlbumFragment replacement=new AlbumFragment();replacement.activity=activity;Album newer=new Album();replacement.h.setAlbum(newer);
  request(replacement);final int[] oldReads={0};page.h.getAlbum().onTitleRead=()->oldReads[0]++;
  ContentLanguageRuntime.targetPrefix="replacement";epoch();activity.deliver("original-101:title");
  eq("replacement-albums-101:title",text(activity),"native callback uses only the current page owner, even with identical raw titles");
  eq(0,oldReads[0],"replacement toolbar never reads the old Album");
  page.h.getAlbum().onTitleRead=null;
  class UnknownAlbumPage extends AlbumFragment{};UnknownAlbumPage unknown=new UnknownAlbumPage();unknown.activity=activity;unknown.h.setAlbum(new Album());
  activity.foreground=unknown;unknown.hostTitle("original-101:title");refresh();eq("original-101:title",text(activity),"an unaudited AlbumFragment subclass cannot acquire a toolbar claim");
 }
 static void foregroundAndDeferredDiscovery()throws Exception {
  reset();AlbumFragment page=page(new Album());BaseActivity activity=activity(page);request(page);
  BaseActivityFragment background=foreign(activity);int requests=activity.requests;
  background.hostTitle("Background fragment title");
  eq(requests,activity.requests,"inactive fragment's key=5 write does not notify the Activity");
  ContentLanguageRuntime.targetPrefix="front";epoch();refresh();
  eq("front-albums-101:title",text(activity),"inactive fragment request cannot revoke the current Album toolbar");
  activity.foreground=background;activity.deliver("original-101:title");int writes=activity.l0.writes;refresh();
  eq("original-101:title",text(activity),"front-owner change without a title API call still blocks the old Album");
  eq(writes,activity.l0.writes,"shouldNotify is rechecked at every later cache refresh");
  activity.foreground=page;life(page,"onResume");
  eq("front-albums-101:title",text(activity),"foreground return can refresh the same current Album without a setter replay");
  AlbumFragment deferred=page(new Album());BaseActivity deferredActivity=activity(deferred);BaseActivityFragment initial=foreign(deferredActivity);
  deferredActivity.foreground=initial;deferred.hostTitle("original-101:title");
  eq(0,deferredActivity.requests,"background model commit only stores the native title attribute");
  deferredActivity.foreground=deferred;life(deferred,"onResume");
  eq("",text(deferredActivity),"lifecycle discovery does not substitute an unrelated or blank control");
  deferredActivity.deliver(deferred.attribute);
  eq("front-albums-101:title",text(deferredActivity),"later native attribute delivery projects the now-current Album owner");
  AlbumFragment missingView=page(new Album());BaseActivity missingActivity=activity(missingView);missingView.view=null;request(missingView);
  eq("original-101:title",text(missingActivity),"title request before view availability stays native");
  missingView.view=new android.view.View();life(missingView,"onResume");
  eq("front-albums-101:title",text(missingActivity),"current lifecycle boundary discovers the later real fragment view");
 }
 static void identityAndViews()throws Exception {
  reset();AlbumFragment page=page(new Album());BaseActivity activity=activity(page);request(page);
  Album replacement=new Album();page.h.setAlbum(replacement);ContentLanguageRuntime.targetPrefix="replacement";epoch();
  int writes=activity.l0.writes;refresh();eq(writes,activity.l0.writes,"controller Album replacement cannot inherit the previous title claim");
  request(page);eq("replacement-albums-101:title",text(activity),"new title boundary binds the new Album");
  android.view.View oldRoot=page.view;page.view=new android.view.View();writes=activity.l0.writes;refresh();
  eq(writes,activity.l0.writes,"root replacement rejects a stale page binding");
  request(page);eq("replacement-albums-101:title",text(activity),"new native request can bind a replacement root");
  com.apple.android.music.common.views.CustomTextView oldTitle=activity.l0;
  activity.l0=new com.apple.android.music.common.views.CustomTextView();activity.l0.setId(0x7f0a0746);activity.views.put(0x7f0a0746,activity.l0);activity.l0.setText("original-101:title");
  int oldWrites=oldTitle.writes;refresh();eq("original-101:title",text(activity),"replacement toolbar control is not inherited by identity alone");
  eq(oldWrites,oldTitle.writes,"detached old title is not written");
  request(page);eq("replacement-albums-101:title",text(activity),"fresh request projects the current exact toolbar control");
  activity.l0.setId(777);activity.l0.setText("original-101:title");writes=activity.l0.writes;refresh();eq(writes,activity.l0.writes,"wrong view ID fails closed");
  activity.l0.setId(0x7f0a0746);request(page);
  activity.views.put(0x7f0a0746,new android.widget.TextView());writes=activity.l0.writes;refresh();eq(writes,activity.l0.writes,"Activity lookup and l0 field must identify the same control");
  activity.views.put(0x7f0a0746,activity.l0);request(page);
  replacement.attributes.artist="User edited artist";activity.l0.setText("Manual album title");writes=activity.l0.writes;refresh();
  eq(writes,activity.l0.writes,"companion field edits revoke the frozen full baseline");eq("Manual album title",text(activity),"custom metadata does not authorize title substitution");
 }
 static void lifecycleAndThread()throws Exception {
  reset();AlbumFragment page=page(new Album());BaseActivity activity=activity(page);request(page);
  ContentLanguageRuntime.targetPrefix="visible";epoch();page.view.attached=false;int writes=activity.l0.writes;refresh();eq(writes,activity.l0.writes,"detached root is not refreshed");
  page.view.attached=true;page.view.shown=false;refresh();eq(writes,activity.l0.writes,"hidden root is not refreshed");
  page.view.shown=true;page.visible=false;refresh();eq(writes,activity.l0.writes,"nonvisible Fragment is not refreshed");
  page.visible=true;activity.l0.shown=false;refresh();eq(writes,activity.l0.writes,"hidden toolbar is not refreshed");
  activity.l0.shown=true;page.added=false;refresh();eq(writes,activity.l0.writes,"removed Fragment is not refreshed");
  page.added=true;refresh();eq("visible-albums-101:title",text(activity),"the same visible owner can resume its pending projection");
  life(page,"onPause");ContentLanguageRuntime.targetPrefix="resumed";epoch();writes=activity.l0.writes;refresh();eq(writes,activity.l0.writes,"paused Fragment does not receive a UI update");
  life(page,"onResume");eq("resumed-albums-101:title",text(activity),"current title claim refreshes after resume");
  ContentLanguageRuntime.targetPrefix="thread";epoch();writes=activity.l0.writes;AtomicReference<Throwable> failed=new AtomicReference<>();
  Thread worker=new Thread(()->{try{refresh();}catch(Throwable failure){failed.set(failure);}});worker.start();worker.join();
  check(failed.get()==null,"worker refresh returns without throwing");eq(writes,activity.l0.writes,"worker refresh never writes a TextView");
  refresh();eq("thread-albums-101:title",text(activity),"main-thread refresh consumes the pending target");
  life(page,"onDestroyView");activity.deliver("original-101:title");writes=activity.l0.writes;refresh();
  eq("original-101:title",text(activity),"destroyed page cannot project a delayed native callback");eq(writes,activity.l0.writes,"destroyed binding is absent from later refreshes");
 }
 static void reentrantUpdates()throws Exception {
  reset();AlbumFragment page=page(new Album());BaseActivity activity=activity(page);request(page);
  ContentLanguageRuntime.targetPrefix="first";epoch();
  activity.l0.afterWrite=()->{activity.l0.afterWrite=null;ContentLanguageRuntime.targetPrefix="second";epoch();refresh();};
  refresh();eq("original-101:title",text(activity),"generation changed during setText withdraws only the old owned projection");
  android.os.Handler.drain();eq("second-albums-101:title",text(activity),"final reentrant refresh automatically publishes the latest generation after the current stack");
  BaseActivityFragment other=foreign(activity);ContentLanguageRuntime.targetPrefix="third";epoch();
  activity.l0.afterWrite=()->{activity.l0.afterWrite=null;refresh();takeTitle(other,"New page title");};
  refresh();eq("New page title",text(activity),"navigation during setText cannot be rolled back into the previous album");
  int afterNavigation=activity.l0.writes;android.os.Handler.drain();eq(afterNavigation,activity.l0.writes,"posted dirty refresh cannot revive a revoked page owner");
  int writes=activity.l0.writes;refresh();eq(writes,activity.l0.writes,"old bound refresh stays revoked after synchronous navigation");
  request(page);ContentLanguageRuntime.targetPrefix="fourth";epoch();Album next=new Album();
  activity.l0.afterWrite=()->{activity.l0.afterWrite=null;page.h.setAlbum(next);activity.l0.setText("Replacement album native");};
  refresh();eq("Replacement album native",text(activity),"owner replacement inside setText is never repaired using the old snapshot");
  request(page);ContentLanguageRuntime.targetPrefix="fifth";epoch();
  activity.l0.afterWrite=()->{activity.l0.afterWrite=null;ContentLanguageRuntime.cachedPolicy=77;};
  refresh();eq("original-101:title",text(activity),"same-epoch source withdrawal during setText rolls back an obsolete projection");
 }
 public static void main(String[] args)throws Exception {
  ContentLanguageDisplayHooks.install(ContentLanguageAlbumToolbarFixtureTests.class.getClassLoader());
  ContentLanguageHeaderDisplayHooks.installVerified653(ContentLanguageAlbumToolbarFixtureTests.class.getClassLoader());
  firstRegression();cacheAndWithdrawal();activityOwnership();foregroundAndDeferredDiscovery();identityAndViews();lifecycleAndThread();reentrantUpdates();
  System.out.println(checks+" album toolbar ownership assertions passed");
 }
}'''
})
controller_name = 'com/apple/android/music/collection/mediaapi/controller/AlbumPageController.java'
needle = 'public class AlbumPageController{'
controller = fixtures[controller_name]
if controller.count(needle) != 1:
    raise RuntimeError('Album controller fixture boundary changed')
fixtures[controller_name] = controller.replace(needle, needle + 'private Album album;public final Album getAlbum(){return album;}public final void setAlbum(Album value){album=value;}')
files = []
for name, content in fixtures.items():
    path = src / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding='utf-8')
    files.append(str(path))
production = [
    'app/src/main/java/cn/cxits/amenhancer/ContentLanguageDisplayHooks.java',
    args.header_implementation,
]
if Path(args.toolbar_implementation).is_file():
    production.append(args.toolbar_implementation)
subprocess.run(['javac', '--release', '8', '-encoding', 'UTF-8', '-d', str(classes), *production, *files], check=True)
subprocess.run(['java', '-cp', str(classes), 'cn.cxits.amenhancer.ContentLanguageAlbumToolbarFixtureTests'], check=True)
