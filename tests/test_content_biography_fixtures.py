#!/usr/bin/env python3
"""Production biography binding + DisplayHooks against synthetic host contracts.

The real runtime/disk checks live in test_content_runtime_fixtures.py. No Apple
implementation, account, network, playback or Android acceptance is simulated.
"""
from pathlib import Path
import argparse
import re
import subprocess
import sys

parser = argparse.ArgumentParser()
parser.add_argument('--without-binding-hooks', action='store_true')
opts = parser.parse_args()
base = Path('tests/test_content_display_fixtures.py').read_text(encoding='utf-8')
marker = 'for name, content in fixtures.items():'
if base.count(marker) != 1:
    raise RuntimeError('Display fixture definition boundary changed')
prior = sys.argv
try:
    sys.argv = [prior[0], '--build-dir', 'build/content-biography-fixtures']
    shared = {}
    exec(compile(base.split(marker)[0], 'tests/test_content_display_fixtures.py', 'exec'), shared)
finally:
    sys.argv = prior
fixtures, src, classes = shared['fixtures'], shared['src'], shared['classes']

# Keep production DisplayHooks for all identity/raw-group/source/epoch checks.
# Only the preloaded cache lookup is a controllable synthetic adapter here.
runtime = fixtures['cn/cxits/amenhancer/ContentLanguageRuntime.java']
runtime = runtime.replace('final class ContentLanguageRuntime {', '''final class ContentLanguageRuntime {
    static boolean biographyAvailable;
    static String biographyTarget="<p>官方 <b>介绍</b> &amp; 内容</p>";
''')
lookup = r'''    static String lookupArtistBiography(String id,String source,String title,String artist,String album,String original) {
        if(!biographyAvailable || !selected || !accountKnown || currentPolicy!=cachedPolicy
                || !"101".equals(id) || !"original-101:title".equals(title) || !"".equals(artist) || !"".equals(album)
                || !"<p>Official <b>original</b> &amp; text</p>".equals(original))return original;
        if(source!=null && !source.equals("library:701") && !source.equals("cloud:i.artist"))return original;
        return biographyTarget;
    }'''
if 'static String lookupArtistBiography(' in runtime:
    runtime, count = re.subn(r'    static String lookupArtistBiography\([^\n]*\)\s*\{.*?\n    \}', lambda _: lookup, runtime, count=1, flags=re.S)
    if count != 1:
        raise RuntimeError('Biography lookup fixture boundary changed')
else:
    runtime = runtime.replace('    static String lookupResource(', lookup+'\n    static String lookupResource(', 1)
fixtures['cn/cxits/amenhancer/ContentLanguageRuntime.java'] = runtime
attrs = fixtures['com/apple/android/music/mediaapi/models/internals/Attributes.java']
attrs = attrs.replace('public class Attributes {', '''public class Attributes {
    public String biography="<p>Official <b>original</b> &amp; text</p>";
    public String getArtistBio(){return biography;}
''')
fixtures['com/apple/android/music/mediaapi/models/internals/Attributes.java'] = attrs
fixtures.update({
'android/view/View.java':r'''package android.view;public class View{public boolean attached=true,shown=true;public boolean isAttachedToWindow(){return attached;}public boolean isShown(){return shown;}}''',
'androidx/databinding/ViewDataBinding.java':r'''package androidx.databinding;public class ViewDataBinding{public android.view.View d=new android.view.View();public int writes,parses;public boolean dirty;public String rendered="";public Runnable afterSet;public boolean h0(int variable,Object value){return false;}public void l(){}public void n()throws Exception{de.robv.android.xposed.XposedBridge.invoke(getClass().getDeclaredMethod("l"),this);}public void changed(){dirty=true;writes++;Runnable action=afterSet;afterSet=null;if(action!=null)action.run();}}''',
'com/airbnb/epoxy/w.java':r'''package com.airbnb.epoxy;public class w{public int hashCode(){throw new AssertionError("biography must never hash or mutate the Epoxy model");}public boolean equals(Object other){throw new AssertionError("biography must compare object identity without model equals");}}''',
'com/airbnb/epoxy/r.java':r'''package com.airbnb.epoxy;public class r{public w last;public int additions;public void add(w value){last=value;additions++;}}''',
'com/apple/android/music/f.java':r'''package com.apple.android.music;public class f extends com.airbnb.epoxy.w{public String x;public boolean expanded=true;public void J(androidx.databinding.ViewDataBinding b){b.h0(100,x);}public void K(com.airbnb.epoxy.w old,androidx.databinding.ViewDataBinding b){if(!(old instanceof f))J(b);else if(!java.util.Objects.equals(((f)old).x,x))b.h0(100,x);}}''',
'com/apple/android/music/g.java':r'''package com.apple.android.music;public class g extends com.airbnb.epoxy.w{public String x;public void J(androidx.databinding.ViewDataBinding b){b.h0(100,x);}public void K(com.airbnb.epoxy.w old,androidx.databinding.ViewDataBinding b){if(!(old instanceof g))J(b);else if(!java.util.Objects.equals(((g)old).x,x))b.h0(100,x);}}''',
'com/apple/android/music/profiles/BaseProfileEpoxyController.java':r'''package com.apple.android.music.profiles;public class BaseProfileEpoxyController extends com.airbnb.epoxy.r{public com.apple.android.music.mediaapi.models.MediaEntity current;public com.apple.android.music.mediaapi.models.MediaEntity getCurrentData(){return current;}}''',
'com/apple/android/music/profiles/ArtistEpoxyController.java':r'''package com.apple.android.music.profiles;public class ArtistEpoxyController extends BaseProfileEpoxyController{public boolean wide;public String supplied;public Runnable beforeAdd;public void addAboutSection()throws Exception{com.airbnb.epoxy.w model;if(wide){com.apple.android.music.g m=new com.apple.android.music.g();m.x=supplied==null?current.attributes.biography:supplied;model=m;}else{com.apple.android.music.f m=new com.apple.android.music.f();m.x=supplied==null?current.attributes.biography:supplied;model=m;}if(beforeAdd!=null)beforeAdd.run();de.robv.android.xposed.XposedBridge.invoke(com.airbnb.epoxy.r.class.getDeclaredMethod("add",com.airbnb.epoxy.w.class),this,model);}}''',
'n7/a.java':r'''package n7;public class a extends androidx.databinding.ViewDataBinding{public String W;public boolean expanded=true;public String hometown="host origin";}''',
'n7/b.java':r'''package n7;public class b extends a{public boolean h0(int variable,Object value){if(variable!=100)return false;W=(String)value;changed();return true;}public void l(){if(dirty){rendered="HOST["+W+"]";parses++;dirty=false;}}}''',
'n7/c.java':r'''package n7;public class c extends androidx.databinding.ViewDataBinding{public String V;public boolean expanded=true;public String hometown="host origin";}''',
'n7/d.java':r'''package n7;public class d extends c{public boolean h0(int variable,Object value){if(variable!=100)return false;V=(String)value;changed();return true;}public void l(){if(dirty){rendered="HOST["+V+"]";parses++;dirty=false;}}}''',
'cn/cxits/amenhancer/ContentLanguageBiographyFixtureTests.java':r'''
package cn.cxits.amenhancer;
import java.lang.reflect.*;import java.util.*;import java.util.concurrent.atomic.AtomicReference;
import com.apple.android.music.mediaapi.models.*;import com.apple.android.music.mediaapi.models.internals.Attributes;
import com.apple.android.music.profiles.ArtistEpoxyController;
import androidx.databinding.ViewDataBinding;import de.robv.android.xposed.XposedBridge;
public final class ContentLanguageBiographyFixtureTests{
 static int checks;
 static final String RAW="<p>Official <b>original</b> &amp; text</p>";
 static void check(boolean condition,String label){checks++;if(!condition)throw new AssertionError(label);}
 static void eq(Object expected,Object actual,String label){check(Objects.equals(expected,actual),label+" expected="+expected+" actual="+actual);}
 static void epoch(){ContentLanguageRuntime.displayGeneration++;}
 static String target(){return ContentLanguageRuntime.biographyTarget;}
 static String host(String markup){return "HOST["+markup+"]";}
 static com.airbnb.epoxy.w create(ArtistEpoxyController c,MediaEntity e,boolean wide)throws Exception{
  c.current=e;c.wide=wide;XposedBridge.invoke(ArtistEpoxyController.class.getDeclaredMethod("addAboutSection"),c);return c.last;
 }
 static void bind(com.airbnb.epoxy.w model,ViewDataBinding binding,com.airbnb.epoxy.w old)throws Exception{
  if(old==null)XposedBridge.invoke(model.getClass().getDeclaredMethod("J",ViewDataBinding.class),model,binding);
  else XposedBridge.invoke(model.getClass().getDeclaredMethod("K",com.airbnb.epoxy.w.class,ViewDataBinding.class),model,old,binding);
  binding.n();
 }
 static void refresh(ViewDataBinding binding)throws Exception{ContentLanguageBiographyDisplayHooks.refreshAttached();if(binding.dirty)binding.n();}
 static void reset(){ContentLanguageRuntime.selected=true;ContentLanguageRuntime.accountKnown=true;ContentLanguageRuntime.currentPolicy=1;ContentLanguageRuntime.cachedPolicy=1;ContentLanguageRuntime.biographyAvailable=true;epoch();}
 public static void main(String[] args)throws Exception{
  android.os.Looper.getMainLooper();ClassLoader loader=ContentLanguageBiographyFixtureTests.class.getClassLoader();
  ContentLanguageDisplayHooks.install(loader);boolean enabled=args.length==0;
  if(enabled){ContentLanguageBiographyDisplayHooks.installVerified653(loader);check(ContentLanguageBiographyDisplayHooks.diagnostics().contains("contracts=8"),"all audited biography descriptors installed");}
  Artist a=new Artist();ArtistEpoxyController controller=new ArtistEpoxyController();
  com.apple.android.music.f model=(com.apple.android.music.f)create(controller,a,false);n7.b view=new n7.b();bind(model,view,null);
  eq(host(RAW),view.rendered,"first view retains original while target biography is unavailable");
  ContentLanguageRuntime.biographyAvailable=true;epoch();refresh(view);
  eq(host(target()),view.rendered,"late official biography refresh reaches the real host binding path");
  eq(target(),view.W,"exact official markup handed to description variable");
  eq(RAW,model.x,"Epoxy frozen document remains original");eq(RAW,a.attributes.biography,"source Attributes document remains original");
  eq(true,view.expanded,"description refresh preserves expanded state");eq("host origin",view.hometown,"unrelated host metadata preserved");
  eq(1,controller.additions,"cache activation never replays setData or appends a second model");
  int writes=view.writes;refresh(view);eq(writes,view.writes,"steady target causes no dirty-binding loop");
  ContentLanguageRuntime.biographyTarget="<p>Second official &amp; target</p>";epoch();refresh(view);eq(host(target()),view.rendered,"new language snapshot refreshes existing immutable model");
  ContentLanguageRuntime.selected=false;epoch();refresh(view);eq(host(RAW),view.rendered,"original-display preference withdraws owned biography");reset();refresh(view);
  ContentLanguageRuntime.accountKnown=false;epoch();refresh(view);eq(host(RAW),view.rendered,"lost account snapshot restores original");reset();refresh(view);
  ContentLanguageRuntime.currentPolicy++;epoch();refresh(view);eq(host(RAW),view.rendered,"wrong cache language cannot keep prior biography");reset();refresh(view);
  view.d.attached=false;ContentLanguageRuntime.biographyTarget="<p>Detached target</p>";epoch();writes=view.writes;refresh(view);eq(writes,view.writes,"detached description is not refreshed");
  view.d.attached=true;refresh(view);eq(host(target()),view.rendered,"reattached current owner receives its target");
  view.W="Host changed property";epoch();refresh(view);eq("Host changed property",view.W,"unowned host description property is never overwritten");
  bind(model,view,null);eq(host(target()),view.rendered,"new full bind re-establishes exact ownership");
  ContentLanguageRuntime.biographyTarget="<p>Diff target</p>";epoch();bind(model,view,model);eq(host(target()),view.rendered,"diff bind with unchanged frozen x still refreshes selected biography");
  ContentLanguageRuntime.selected=false;epoch();
  com.apple.android.music.f replacement=(com.apple.android.music.f)create(controller,a,false);
  bind(replacement,view,model);model=replacement;
  eq(host(RAW),view.rendered,"new same-owner model with unchanged frozen document withdraws the previous binding projection");
  reset();refresh(view);eq(host(target()),view.rendered,"replacement model retains current binding ownership for later target activation");
  view.W="Host changed property before replacement";
  replacement=(com.apple.android.music.f)create(controller,a,false);bind(replacement,view,model);model=replacement;
  eq("Host changed property before replacement",view.W,"replacement cannot inherit a description property the host has overwritten");
  bind(model,view,null);eq(host(target()),view.rendered,"verified full bind restores projection after rejected ownership transfer");
  com.apple.android.music.f unknown=new com.apple.android.music.f();unknown.x=RAW;bind(unknown,view,null);eq(host(RAW),view.rendered,"same text without captured addAbout owner cannot borrow projection");
  bind(model,view,null);Artist other=new Artist();controller.current=other;writes=view.writes;refresh(view);eq(writes,view.writes,"same labels on another owner cannot inherit previous binding");
  controller.current=a;bind(model,view,null);Attributes prior=a.attributes;a.attributes=new Attributes();writes=view.writes;refresh(view);eq(writes,view.writes,"replaced Attributes object invalidates prior owner proof");
  a.attributes=prior;model=(com.apple.android.music.f)create(controller,a,false);bind(model,view,null);
  a.attributes.biography="Manual biography";writes=view.writes;refresh(view);eq(writes,view.writes,"changed raw biography rejects an older official projection");
  a.attributes.biography=RAW;model=(com.apple.android.music.f)create(controller,a,false);bind(model,view,null);
  ContentLanguageRuntime.biographyTarget="<p>Racing target</p>";epoch();view.afterSet=()->{ContentLanguageRuntime.selected=false;epoch();};refresh(view);
  eq(RAW,view.W,"reentrant generation change withdraws only the binding's own write");eq(host(RAW),view.rendered,"stale markup never reaches the next render pass");reset();refresh(view);
  controller.supplied="unrelated text";com.airbnb.epoxy.w unproven=create(controller,a,false);controller.supplied=null;bind(unproven,view,null);eq(host("unrelated text"),view.rendered,"unverified frozen biography cannot claim a resource");
  com.apple.android.music.g wide=(com.apple.android.music.g)create(controller,a,true);n7.d wideView=new n7.d();bind(wide,wideView,null);
  eq(host(target()),wideView.rendered,"wide layout consumes official markup through its own description binding");eq(RAW,wide.x,"wide model hash input unchanged");
  ContentLanguageRuntime.biographyTarget="<p>Wide next target</p>";epoch();bind(wide,wideView,wide);eq(host(target()),wideView.rendered,"wide diff bind refreshes unchanged copied description");
  AtomicReference<com.airbnb.epoxy.w> workerModel=new AtomicReference<>();AtomicReference<Throwable> failure=new AtomicReference<>();
  Thread worker=new Thread(()->{ContentLanguageRenderHooks.active.set(Boolean.TRUE);try{workerModel.set(create(controller,a,false));}catch(Throwable t){failure.set(t);}finally{ContentLanguageRenderHooks.active.remove();}});worker.start();worker.join();check(failure.get()==null,"audited worker render can record biography owner");
  bind(workerModel.get(),view,null);eq(host(target()),view.rendered,"main binding accepts recorded audited worker origin");
  Thread binder=new Thread(()->{try{bind(workerModel.get(),view,null);}catch(Throwable t){failure.set(t);}});binder.start();binder.join();check(failure.get()==null,"fixture can execute an ordinary worker bind");
  eq(host(RAW),view.rendered,"ordinary worker binding never applies UI projection");
  System.out.println(checks+" synthetic biography binding assertions passed; actual Apple rich-text rendering and device acceptance NOT tested");
 }
}
''',
})
files=[]
for name, content in fixtures.items():
    path=src/name
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(content,encoding='utf-8')
    files.append(str(path))
subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(classes),
    'app/src/main/java/cn/cxits/amenhancer/ContentLanguageDisplayHooks.java',
    'app/src/main/java/cn/cxits/amenhancer/ContentLanguageBiographyDisplayHooks.java',*files],check=True)
command=['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageBiographyFixtureTests']
if opts.without_binding_hooks:
    command.append('without-hooks')
subprocess.run(command,check=True)
