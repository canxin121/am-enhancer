#!/usr/bin/env python3
"""Exercise real HeaderDisplayHooks + DisplayHooks with synthetic binding contracts.
This does not load an Apple APK, verify LSPosed hits or assert device UI acceptance.
"""
from pathlib import Path
import subprocess, sys
# Reuse the audited-shape entity/Xposed fixture definitions, without running its
# writer/compiler or copying vendor implementation into this repository.
base = Path('tests/test_content_display_fixtures.py').read_text(encoding='utf-8')
marker = 'for name, content in fixtures.items():'
if base.count(marker) != 1:
    raise RuntimeError('Display fixture definition boundary changed')
prior = sys.argv
try:
    sys.argv = [prior[0], '--build-dir', 'build/content-header-fixtures']
    shared = {}
    exec(compile(base.split(marker)[0], 'tests/test_content_display_fixtures.py', 'exec'), shared)
finally:
    sys.argv = prior
fixtures, src, classes = shared['fixtures'], shared['src'], shared['classes']
fixtures.update({
'cn/cxits/amenhancer/ContentLanguageAlbumEditorialDisplayHooks.java':r'''package cn.cxits.amenhancer;final class ContentLanguageAlbumEditorialDisplayHooks{static void installVerified653(ClassLoader loader){}static void refreshAttached(){}static String diagnostics(){return "contracts=0 bindings=0";}}''',
'android/view/View.java':r'''package android.view;public class View{public boolean attached=true,shown=true;public boolean isAttachedToWindow(){return attached;}public boolean isShown(){return shown;}}''',
'android/widget/TextView.java':r'''package android.widget;public class TextView extends android.view.View{private CharSequence text="";public int writes;public Runnable afterWrite;public CharSequence getText(){return text;}public void setText(CharSequence value){text=value==null?"":value;writes++;if(afterWrite!=null)afterWrite.run();}}''',
'com/apple/android/music/common/views/CustomTextView.java':r'''package com.apple.android.music.common.views;public class CustomTextView extends android.widget.TextView{}''',
'androidx/databinding/ViewDataBinding.java':r'''package androidx.databinding;public class ViewDataBinding{public android.view.View d=new android.view.View();public void l(){}public void n()throws Exception{de.robv.android.xposed.XposedBridge.invoke(getClass().getDeclaredMethod("l"),this);}}''',
'com/airbnb/epoxy/w.java':r'''package com.airbnb.epoxy;public class w{public int hashCode(){throw new AssertionError("must not hash an Epoxy model");}public boolean equals(Object o){throw new AssertionError("must not compare Epoxy model equality");}}''',
'com/airbnb/epoxy/b0.java':r'''package com.airbnb.epoxy;public interface b0{}''',
'com/apple/android/music/S.java':r'''package com.apple.android.music;public class S extends com.airbnb.epoxy.w{public String x;public Runnable afterVariables;public void J(androidx.databinding.ViewDataBinding b){((n7.l7)b).b0=x;if(afterVariables!=null)afterVariables.run();}public void K(com.airbnb.epoxy.w old,androidx.databinding.ViewDataBinding b){J(b);}}''',
'com/apple/android/music/y.java':r'''package com.apple.android.music;public class y extends com.airbnb.epoxy.w{public String N,O;public com.airbnb.epoxy.b0 k;public void J(androidx.databinding.ViewDataBinding b){((n7.W3)b).p0=N;((n7.W3)b).q0=O;}public void K(com.airbnb.epoxy.w old,androidx.databinding.ViewDataBinding b){J(b);}}''',
'com/apple/android/music/z.java':r'''package com.apple.android.music;public class z extends com.airbnb.epoxy.w{public String N,O;public com.airbnb.epoxy.b0 k;public void J(androidx.databinding.ViewDataBinding b){((n7.Z3)b).p0=N;((n7.Z3)b).q0=O;}public void K(com.airbnb.epoxy.w old,androidx.databinding.ViewDataBinding b){J(b);}}''',
'com/apple/android/music/profiles/ArtistEpoxyController.java':r'''package com.apple.android.music.profiles;import com.apple.android.music.mediaapi.models.MediaEntity;public class ArtistEpoxyController{public static class d extends com.apple.android.music.S{public ArtistEpoxyController P;public MediaEntity Q;public d(ArtistEpoxyController c,MediaEntity e){P=c;Q=e;x=e.title;}}}''',
'com/apple/android/music/collection/mediaapi/controller/AlbumPageController.java':r'''package com.apple.android.music.collection.mediaapi.controller;import com.apple.android.music.mediaapi.models.Album;public class AlbumPageController{public static class c extends com.apple.android.music.y{public AlbumPageController Z;public Album a0;public c(AlbumPageController control,Album a){Z=control;a0=a;N=a.title;O=a.attributes.artist;k=new k6.r(control,a);}}public static class d extends com.apple.android.music.z{public AlbumPageController b0;public Album c0;public d(AlbumPageController c,Album a){b0=c;c0=a;N=a.title;O=a.attributes.artist;k=new k6.q(c,a);}}}''',
'k6/r.java':r'''package k6;public class r implements com.airbnb.epoxy.b0{public com.apple.android.music.collection.mediaapi.controller.AlbumPageController a;public com.apple.android.music.mediaapi.models.Album b;public r(com.apple.android.music.collection.mediaapi.controller.AlbumPageController c,com.apple.android.music.mediaapi.models.Album e){a=c;b=e;}}''',
'k6/q.java':r'''package k6;public class q implements com.airbnb.epoxy.b0{public com.apple.android.music.collection.mediaapi.controller.AlbumPageController a;public com.apple.android.music.mediaapi.models.Album b;public q(com.apple.android.music.collection.mediaapi.controller.AlbumPageController c,com.apple.android.music.mediaapi.models.Album e){a=c;b=e;}}''',
'n7/l7.java':r'''package n7;public class l7 extends androidx.databinding.ViewDataBinding{public String b0;public com.apple.android.music.common.views.CustomTextView W=new com.apple.android.music.common.views.CustomTextView();}''',
'n7/m7.java':r'''package n7;public class m7 extends l7{public com.apple.android.music.common.views.CustomTextView j0=new com.apple.android.music.common.views.CustomTextView();public void l(){W.setText(b0);j0.setText("host independent subtitle");}}''',
'n7/W3.java':r'''package n7;public class W3 extends androidx.databinding.ViewDataBinding{public String p0,q0;public com.apple.android.music.common.views.CustomTextView c0=new com.apple.android.music.common.views.CustomTextView(),Y=new com.apple.android.music.common.views.CustomTextView(),Z=new com.apple.android.music.common.views.CustomTextView();}''',
'n7/X3.java':r'''package n7;public class X3 extends W3{public void l(){c0.setText(p0);Y.setText(q0);Z.setText("host independent genre");}}''',
'n7/Y3.java':r'''package n7;public class Y3 extends W3{public void l(){c0.setText(p0);Y.setText(q0);Z.setText("host wide genre");}}''',
'n7/Z3.java':r'''package n7;public class Z3 extends androidx.databinding.ViewDataBinding{public String p0,q0;public com.apple.android.music.common.views.CustomTextView a0=new com.apple.android.music.common.views.CustomTextView(),W=new com.apple.android.music.common.views.CustomTextView(),X=new com.apple.android.music.common.views.CustomTextView();}''',
'n7/a4.java':r'''package n7;public class a4 extends Z3{public void l(){a0.setText(p0);W.setText(q0);X.setText("host motion genre");}}''',
'cn/cxits/amenhancer/ContentLanguageHeaderFixtureTests.java':r'''
package cn.cxits.amenhancer;
import java.lang.reflect.*;import java.util.*;import java.util.concurrent.atomic.AtomicReference;
import com.apple.android.music.mediaapi.models.*;import com.apple.android.music.mediaapi.models.internals.*;
import com.apple.android.music.profiles.ArtistEpoxyController;import com.apple.android.music.collection.mediaapi.controller.AlbumPageController;
import de.robv.android.xposed.XposedBridge;
public final class ContentLanguageHeaderFixtureTests{
 static int checks;static void check(boolean x,String message){checks++;if(!x)throw new AssertionError(message);}
 static void eq(Object expected,Object actual,String message){check(Objects.equals(expected,actual),message+" expected="+expected+" actual="+actual);}
 static String text(android.widget.TextView t){return t.getText().toString();}
 static void bind(Object model,androidx.databinding.ViewDataBinding binding,boolean diff)throws Exception{
  Class<?> owner=model instanceof com.apple.android.music.S?com.apple.android.music.S.class:model instanceof com.apple.android.music.y?com.apple.android.music.y.class:com.apple.android.music.z.class;
  if(diff)XposedBridge.invoke(owner.getDeclaredMethod("K",com.airbnb.epoxy.w.class,androidx.databinding.ViewDataBinding.class),model,new com.airbnb.epoxy.w(),binding);
  else XposedBridge.invoke(owner.getDeclaredMethod("J",androidx.databinding.ViewDataBinding.class),model,binding);
  binding.n();
 }
 static void epoch(){ContentLanguageRuntime.displayGeneration++;}
 static void refresh(){ContentLanguageHeaderDisplayHooks.refreshAttached();}
 static void reset(){ContentLanguageRuntime.selected=true;ContentLanguageRuntime.accountKnown=true;ContentLanguageRuntime.currentPolicy=1;ContentLanguageRuntime.cachedPolicy=1;ContentLanguageRuntime.aliasAvailable=true;ContentLanguageRuntime.aliasAmbiguous=false;ContentLanguageRuntime.targetPrefix="target";epoch();}
 static com.apple.android.music.y albumModel(Album a){com.apple.android.music.y m=new com.apple.android.music.y();m.N=a.title;m.O=a.attributes.artist;m.k=new k6.r(new AlbumPageController(),a);return m;}
 public static void main(String[] ignored)throws Exception{
  android.os.Looper.getMainLooper();ClassLoader loader=ContentLanguageHeaderFixtureTests.class.getClassLoader();
  ContentLanguageDisplayHooks.install(loader);ContentLanguageHeaderDisplayHooks.installVerified653(loader);
  check(ContentLanguageHeaderDisplayHooks.diagnostics().contains("contracts=10"),"all exact descriptors installed");
  Artist artist=new Artist();ArtistEpoxyController.d model=new ArtistEpoxyController.d(new ArtistEpoxyController(),artist);n7.m7 view=new n7.m7();
  bind(model,view,false);eq("target-artists-101:title",text(view.W),"real Display snapshot projects artist header");eq("host independent subtitle",text(view.j0),"unrelated subtitle remains host-owned");
  eq("original-101:title",model.x,"frozen model title unchanged");eq("original-101:title",artist.title,"entity title unchanged");eq("original-101:title",view.b0,"binding property unchanged");
  view.n();eq("target-artists-101:title",text(view.W),"later executeBindings cannot overwrite selected language");
  ContentLanguageRuntime.targetPrefix="second";epoch();refresh();eq("second-artists-101:title",text(view.W),"attached frozen header adopts current snapshot");eq("original-101:title",model.x,"refresh does not rewrite model");
  ContentLanguageRuntime.currentPolicy=2;epoch();refresh();eq("original-101:title",text(view.W),"missing current language cache restores original");
  ContentLanguageRuntime.cachedPolicy=2;epoch();refresh();eq("second-artists-101:title",text(view.W),"new language cache activates without setData");
  ContentLanguageRuntime.accountKnown=false;epoch();refresh();eq("original-101:title",text(view.W),"account loss restores original");reset();refresh();
  ContentLanguageRuntime.selected=false;epoch();refresh();eq("original-101:title",text(view.W),"restore-original policy applies to current header");reset();refresh();
  view.d.attached=false;ContentLanguageRuntime.targetPrefix="detached";epoch();refresh();eq("target-artists-101:title",text(view.W),"detached header not refreshed");view.d.attached=true;refresh();eq("detached-artists-101:title",text(view.W),"reattached header accepts current snapshot");
  view.W.setText("host edited control");epoch();refresh();eq("host edited control",text(view.W),"unrecognized external text is preserved");view.n();eq("detached-artists-101:title",text(view.W),"real host bind re-establishes writable original");
  Attributes oldAttrs=artist.attributes;artist.attributes=new Attributes();view.n();eq("original-101:title",text(view.W),"attributes reuse cannot inherit old proof");artist.attributes=oldAttrs;bind(model,view,true);eq("detached-artists-101:title",text(view.W),"audited new bind can capture a fresh proof");
  Artist other=new Artist();other.id="202";other.title="original-202:title";model.Q=other;model.x=other.title;bind(model,view,false);eq("original-202:title",text(view.W),"new identity cannot inherit previous artist translation");
  model.Q=artist;model.x=artist.title;bind(model,view,false);eq("detached-artists-101:title",text(view.W),"new real bind restores supported resource");
  model.Q=other;view.n();eq("original-101:title",text(view.W),"owner reuse outside new bind rejects stale projection");model.Q=artist;bind(model,view,false);
  com.apple.android.music.S unknown=new com.apple.android.music.S();unknown.x="unregistered owner";bind(unknown,view,false);eq("unregistered owner",text(view.W),"unregistered model clears reused binding ownership");
  reset();bind(model,view,false);model.x="unaudited model edit";view.n();eq("original-101:title",text(view.W),"model mutation withdraws old binding proof");model.x=artist.title;bind(model,view,false);
  artist.onTitleRead=()->epoch();view.n();eq("original-101:title",text(view.W),"generation race during raw identity read rejects projection");artist.onTitleRead=null;bind(model,view,false);
  AtomicReference<Throwable> workerFailure=new AtomicReference<>();Thread worker=new Thread(()->{try{bind(model,view,false);}catch(Throwable t){workerFailure.set(t);}});worker.start();worker.join();check(workerFailure.get()==null,"worker fixture can run original binding");eq("original-101:title",text(view.W),"worker binding never writes module projection");bind(model,view,false);
  LibraryArtist local=new LibraryArtist();local.id="i.artist";local.persistent=701L;ArtistEpoxyController.d localModel=new ArtistEpoxyController.d(new ArtistEpoxyController(),local);n7.m7 localView=new n7.m7();bind(localModel,localView,false);eq("target-artists-101:title",text(localView.W),"current authorized source alias projects header");
  ContentLanguageRuntime.aliasAvailable=false;epoch();refresh();eq("original-101:title",text(localView.W),"revoked alias restores same owner's original without granting mapping");reset();refresh();eq("target-artists-101:title",text(localView.W),"restored authorized alias may project again");
  ContentLanguageRuntime.aliasAmbiguous=true;epoch();refresh();eq("original-101:title",text(localView.W),"ambiguous source never uses previous translated header");reset();
  Album album=new Album();com.apple.android.music.y am=albumModel(album);n7.X3 av=new n7.X3();bind(am,av,false);eq("target-albums-101:title",text(av.c0),"static album title");eq("target-albums-101:artist",text(av.Y),"static album artist");eq("host independent genre",text(av.Z),"genre remains unchanged");eq("original-101:title",am.N,"album model title retained");eq("original-101:artist",am.O,"album model artist retained");
  AlbumPageController staticController=new AlbumPageController();AlbumPageController.c actualStatic=new AlbumPageController.c(staticController,album);n7.X3 actualStaticView=new n7.X3();
  bind(actualStatic,actualStaticView,false);eq("target-albums-101:title",text(actualStaticView.c0),"actual static AlbumPageController$c title binding");eq("target-albums-101:artist",text(actualStaticView.Y),"actual static AlbumPageController$c artist binding");
  eq("original-101:title",actualStatic.N,"static subclass model title remains original");eq("original-101:artist",actualStatic.O,"static subclass model artist remains original");
  ((k6.r)actualStatic.k).b=new Album();actualStaticView.n();eq("original-101:title",text(actualStaticView.c0),"static subclass callback and direct owner conflict rejects projection");
  actualStatic.k=new k6.r(staticController,album);bind(actualStatic,actualStaticView,true);eq("target-albums-101:title",text(actualStaticView.c0),"static subclass fresh diff bind restores valid proof");
  actualStatic.Z=new AlbumPageController();actualStaticView.n();eq("original-101:title",text(actualStaticView.c0),"static subclass callback and direct controller conflict rejects projection");
  com.apple.android.music.y unregisteredSubclass=new com.apple.android.music.y(){};unregisteredSubclass.N=album.title;unregisteredSubclass.O=album.attributes.artist;unregisteredSubclass.k=new k6.r(staticController,album);bind(unregisteredSubclass,actualStaticView,false);eq("original-101:title",text(actualStaticView.c0),"unknown static subclass does not borrow audited ownership");
  av.n();eq("target-albums-101:title",text(av.c0),"asynchronous static binding reapplies title");eq("target-albums-101:artist",text(av.Y),"asynchronous static binding reapplies artist");
  n7.Y3 wide=new n7.Y3();bind(am,wide,false);eq("target-albums-101:title",text(wide.c0),"wide album title contract");eq("target-albums-101:artist",text(wide.Y),"wide album artist contract");
  AlbumPageController.d motionModel=new AlbumPageController.d(new AlbumPageController(),album);n7.a4 motion=new n7.a4();bind(motionModel,motion,false);eq("target-albums-101:title",text(motion.a0),"motion album title contract");eq("target-albums-101:artist",text(motion.W),"motion album artist contract");eq("host motion genre",text(motion.X),"motion genre untouched");
  ((k6.q)motionModel.k).b=new Album();motion.n();eq("original-101:title",text(motion.a0),"conflicting direct and callback Album rejects projection");eq("original-101:artist",text(motion.W),"conflict rejects whole header group");
  Album edited=new Album();edited.attributes.artist="hand edited artist";com.apple.android.music.y editedModel=albumModel(edited);n7.X3 editedView=new n7.X3();bind(editedModel,editedView,false);eq("original-101:title",text(editedView.c0),"one edited group field prevents translating title");eq("hand edited artist",text(editedView.Y),"manual artist label preserved");
  Album cached=new Album();com.apple.android.music.y frozen=albumModel(cached);frozen.N="target-albums-101:title";frozen.O="target-albums-101:artist";n7.X3 frozenView=new n7.X3();bind(frozen,frozenView,false);ContentLanguageRuntime.currentPolicy=2;epoch();refresh();eq("original-101:title",text(frozenView.c0),"frozen prior projected title restores raw when current namespace absent");eq("original-101:artist",text(frozenView.Y),"frozen prior projected artist restores raw");reset();
  Album reentrant=new Album();com.apple.android.music.y rm=albumModel(reentrant);n7.X3 rv=new n7.X3();bind(rm,rv,false);ContentLanguageRuntime.targetPrefix="racing";epoch();rv.c0.afterWrite=()->{rv.c0.afterWrite=null;ContentLanguageRuntime.currentPolicy=2;epoch();};refresh();eq("original-101:title",text(rv.c0),"reentrant policy change withdraws stale title");eq("original-101:artist",text(rv.Y),"reentrant policy change withdraws stale artist");reset();
  for(int i=0;i<110;i++){Artist e=new Artist();ArtistEpoxyController.d m=new ArtistEpoxyController.d(new ArtistEpoxyController(),e);bind(m,new n7.m7(),false);}
  String diagnostic=ContentLanguageHeaderDisplayHooks.diagnostics();check(diagnostic.contains("models=96"),"model registry remains bounded");check(diagnostic.contains("bindings=96"),"binding registry remains bounded");
  System.out.println("Header display fixtures: "+checks+" assertions; synthetic only; "+diagnostic);
 }
}
'''
})
# Target text changes independently of host/cache baseline, and no Apple data is used.
runtime = fixtures['cn/cxits/amenhancer/ContentLanguageRuntime.java']
runtime = runtime.replace('static boolean selected = true;', 'static String targetPrefix="target"; static boolean selected = true;')
runtime = runtime.replace('"target-"', '(targetPrefix+"-")')
fixtures['cn/cxits/amenhancer/ContentLanguageRuntime.java'] = runtime
files=[]
for name, content in fixtures.items():
    path=src/name
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(content,encoding='utf-8')
    files.append(str(path))
subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(classes),
    'app/src/main/java/cn/cxits/amenhancer/ContentLanguageDisplayHooks.java',
    'app/src/main/java/cn/cxits/amenhancer/ContentLanguageHeaderDisplayHooks.java',*files],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageHeaderFixtureTests'],check=True)
