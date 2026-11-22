#!/usr/bin/env python3
"""Real album editorial adapter over synthetic audited-shape bindings.

The fixture preserves host HTML/model fields and emulates binding execution; it
does not include vendor implementation or claim an actual device visual result.
"""
from pathlib import Path
import subprocess

base=Path('tests/test_content_header_fixtures.py').read_text(encoding='utf-8')
marker='files=[]'
if base.count(marker)!=1:
    raise RuntimeError('Header fixture definition boundary changed')
shared={}
exec(compile(base.split(marker)[0], 'tests/test_content_header_fixtures.py', 'exec'),shared)
fixtures=shared['fixtures']
# Reuse host contracts, not the header test driver: this suite deliberately
# overrides binders and rich-text types for editorial-specific behavior.
fixtures.pop('cn/cxits/amenhancer/ContentLanguageHeaderFixtureTests.java')
src=Path('build/content-album-editorial-fixtures/src')
classes=Path('build/content-album-editorial-fixtures/classes')
classes.mkdir(parents=True,exist_ok=True)

# Header and editorial adapters legitimately hook the same exact binder. Model
# the hook chain, including reverse after order, instead of allowing one hook to
# silently replace another or rejecting this supported Xposed use.
fixtures['de/robv/android/xposed/XposedBridge.java']=r'''
package de.robv.android.xposed;
import java.lang.reflect.*;import java.util.*;
public final class XposedBridge{
 public static final Map<Member,List<XC_MethodHook>> hooks=new HashMap<>();
 public static Object hookMethod(Member method,XC_MethodHook hook){hooks.computeIfAbsent(method,k->new ArrayList<>()).add(hook);return hook;}
 public static Object construct(Constructor<?> constructor)throws Exception{
  List<XC_MethodHook> chain=hooks.get(constructor);if(chain==null)chain=Collections.emptyList();
  XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.args=new Object[0];
  try{for(XC_MethodHook h:chain)h.beforeHookedMethod(p);try{p.thisObject=constructor.newInstance();p.result=p.thisObject;}catch(InvocationTargetException e){p.failure=e.getCause();}
   for(int i=chain.size()-1;i>=0;i--)chain.get(i).afterHookedMethod(p);if(p.failure!=null)throw p.failure;return p.thisObject;
  }catch(Exception e){throw e;}catch(Error e){throw e;}catch(Throwable e){throw new RuntimeException(e);}
 }
 public static Object read(Object owner,String name)throws Exception{return invoke(owner.getClass().getMethod(name),owner);}
 public static Object invoke(Method method,Object owner,Object...args)throws Exception{
  List<XC_MethodHook> chain=hooks.get(method);if(chain==null)chain=Collections.emptyList();
  XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.thisObject=owner;p.args=args;
  try{
   for(XC_MethodHook h:chain)h.beforeHookedMethod(p);
   try{p.result=method.invoke(owner,p.args);}catch(InvocationTargetException e){p.failure=e.getCause();}
   for(int i=chain.size()-1;i>=0;i--)chain.get(i).afterHookedMethod(p);
   if(p.failure!=null)throw p.failure;return p.result;
  }catch(Exception e){throw e;}catch(Error e){throw e;}catch(Throwable e){throw new RuntimeException(e);}
 }
}'''

attributes=fixtures['com/apple/android/music/mediaapi/models/internals/Attributes.java']
attributes=attributes.replace('public class Attributes {','public class Attributes { public EditorialNotes editorial=new EditorialNotes(); public EditorialNotes getEditorialNotes(){return editorial;}')
fixtures['com/apple/android/music/mediaapi/models/internals/Attributes.java']=attributes
fixtures['com/apple/android/music/mediaapi/models/internals/EditorialNotes.java']=r'''package com.apple.android.music.mediaapi.models.internals;public class EditorialNotes{public String standard="<p>Original album &amp; editorial</p>";public String getStandard(){return standard;}}'''
fixtures['android/os/Bundle.java']=r'''package android.os;public class Bundle{private final java.util.Map<String,String> values=new java.util.HashMap<>();public String getString(String key){return values.get(key);}public void putString(String key,String value){values.put(key,value);}}'''
fixtures['android/view/LayoutInflater.java']='package android.view;public class LayoutInflater{}'
fixtures['android/view/ViewGroup.java']='package android.view;public class ViewGroup extends View{}'
fixtures['android/widget/TextView.java']=r'''package android.widget;public class TextView extends android.view.View{public enum BufferType{SPANNABLE}private CharSequence text="";public int writes;public Runnable afterWrite;public CharSequence getText(){return text;}public void setText(CharSequence value){text=value==null?"":value;writes++;if(afterWrite!=null)afterWrite.run();}public void setText(CharSequence value,BufferType ignored){setText(value);}}'''
fixtures['android/text/Spanned.java']='package android.text;public interface Spanned extends CharSequence{}'
fixtures['android/text/Html.java']=r'''package android.text;public class Html{public interface ImageGetter{}public interface TagHandler{}private static class Parsed implements Spanned{private final String value;Parsed(String value){this.value=value==null?"":value;}public int length(){return value.length();}public char charAt(int i){return value.charAt(i);}public CharSequence subSequence(int a,int b){return value.subSequence(a,b);}public String toString(){return value;}}public static Spanned fromHtml(String value){return new Parsed(value);}public static Spanned fromHtml(String value,int flags,ImageGetter images,TagHandler tags){if(flags!=63)throw new AssertionError("audited wide flags");return new Parsed(value);}}'''
fixtures['androidx/databinding/ViewDataBinding.java']=r'''package androidx.databinding;public class ViewDataBinding{private static final java.util.Map<android.view.View,ViewDataBinding> values=new java.util.IdentityHashMap<>();public android.view.View d=new android.view.View();public ViewDataBinding(){values.put(d,this);}public static ViewDataBinding o(android.view.View root){return values.get(root);}public void l(){}public void n()throws Exception{de.robv.android.xposed.XposedBridge.invoke(getClass().getDeclaredMethod("l"),this);}}'''
fixtures['n7/g2.java']=r'''package n7;public class g2 extends androidx.databinding.ViewDataBinding{public com.apple.android.music.common.views.CustomTextView T=new com.apple.android.music.common.views.CustomTextView(),U=new com.apple.android.music.common.views.CustomTextView();}'''
fixtures['n7/h2.java']='package n7;public class h2 extends g2{}'
fixtures['androidx/fragment/app/m.java']=r'''package androidx.fragment.app;public class m{public android.os.Bundle arguments;public android.view.View view;public android.os.Bundle getArguments(){return arguments;}public void setArguments(android.os.Bundle arguments){this.arguments=arguments;}public android.view.View getView(){return view;}}'''
fixtures['com/apple/android/music/collection/mediaapi/fragment/v.java']=r'''package com.apple.android.music.collection.mediaapi.fragment;public interface v{final class a{public static final String b="fixture.display_text",c="fixture.display_title";}}'''
for name in ['t','u']:
    body='android.text.Html.fromHtml(document==null?"":document.replace("\\n","<br />"))' if name=='t' else 'document==null?null:android.text.Html.fromHtml(document,63,null,null)'
    fixtures[f'com/apple/android/music/collection/mediaapi/fragment/{name}.java']=f'''package com.apple.android.music.collection.mediaapi.fragment;public class {name} extends androidx.fragment.app.m implements v{{public {name}(){{}}public final android.view.View onCreateView(android.view.LayoutInflater inflater,android.view.ViewGroup parent,android.os.Bundle state){{n7.h2 binding=new n7.h2();String document=getArguments().getString(v.a.b);binding.T.setText(getArguments().getString(v.a.c));binding.U.setText({body});return binding.d;}}}}'''
fixtures['k6/x.java']=r'''package k6;public class x{public String title,document;public int opens;public static boolean wide,throwAfterCreate;public androidx.fragment.app.m lastDialog;public final void I0(String title,String document)throws Exception{this.title=title;this.document=document;opens++;Class<?> type=wide?com.apple.android.music.collection.mediaapi.fragment.u.class:com.apple.android.music.collection.mediaapi.fragment.t.class;lastDialog=(androidx.fragment.app.m)de.robv.android.xposed.XposedBridge.construct(type.getDeclaredConstructor());android.os.Bundle args=new android.os.Bundle();args.putString(com.apple.android.music.collection.mediaapi.fragment.v.a.b,document==null?"":document);args.putString(com.apple.android.music.collection.mediaapi.fragment.v.a.c,title==null?"":title);lastDialog.setArguments(args);if(throwAfterCreate)throw new IllegalStateException("synthetic failed dialog show");}}'''
fixtures['com/apple/android/music/collection/mediaapi/controller/AlbumPageController.java']=r'''
package com.apple.android.music.collection.mediaapi.controller;
import com.apple.android.music.mediaapi.models.Album;import de.robv.android.xposed.XposedBridge;
public class AlbumPageController{
 public Album album;public k6.x albumPageViewController=new k6.x();public static boolean throwMore;public static Runnable duringMore;
 public static class c extends com.apple.android.music.y{public AlbumPageController Z;public Album a0;public c(AlbumPageController control,Album a){Z=control;a0=a;control.album=a;N=a.title;O=a.attributes.artist;Q=a.attributes.editorial==null?null:a.attributes.editorial.standard;k=new k6.r(control,a);}}
 public static class d extends com.apple.android.music.z{public AlbumPageController b0;public Album c0;public d(AlbumPageController control,Album a){b0=control;c0=a;control.album=a;N=a.title;O=a.attributes.artist;Q=a.attributes.editorial==null?null:a.attributes.editorial.standard;k=new k6.q(control,a);}}
 private static void open(AlbumPageController c,Album a)throws Exception{if(duringMore!=null)duringMore.run();if(throwMore)throw new IllegalStateException("synthetic more failure");XposedBridge.invoke(k6.x.class.getDeclaredMethod("I0",String.class,String.class),c.albumPageViewController,a.title,a.attributes.editorial==null?null:a.attributes.editorial.standard);}
 private static void buildHeaderModelInternal$lambda$41$lambda$38$lambda$37$lambda$35(AlbumPageController c,Album a,android.view.View v)throws Exception{open(c,a);}
 private static void buildHeaderModelInternal$lambda$18$lambda$15$lambda$14$lambda$12(AlbumPageController c,Album a,android.view.View v)throws Exception{open(c,a);}
}'''
playlist_controller='com/apple/android/music/collection/mediaapi/controller/PlaylistPageController.java'
fixtures[playlist_controller]=fixtures[playlist_controller].replace('public Playlist playlist;', '''public Playlist playlist;
 public k6.x playlistPageViewController=new k6.x();
 private static void addHeaderModel$lambda$26$lambda$21$lambda$20$lambda$15(PlaylistPageController c,Playlist p,android.view.View v)throws Exception{
  de.robv.android.xposed.XposedBridge.invoke(k6.x.class.getDeclaredMethod("I0",String.class,String.class),
   c.playlistPageViewController,p.title,"<p>Original playlist</p>");
 }
 private static void addHeaderModel$lambda$51$lambda$48$lambda$47$lambda$41(PlaylistPageController c,Playlist p,android.view.View v)throws Exception{
  addHeaderModel$lambda$26$lambda$21$lambda$20$lambda$15(c,p,v);
 }''')
for model,binding in [('y','W3'),('z','Z3')]:
    fixtures[f'com/apple/android/music/{model}.java']=f'''package com.apple.android.music;public class {model} extends com.airbnb.epoxy.w{{public String N,O,Q;public com.airbnb.epoxy.b0 k;public boolean skipSame;public void J(androidx.databinding.ViewDataBinding b){{n7.{binding} v=(n7.{binding})b;v.p0=N;v.q0=O;v.s0=Q;}}public void K(com.airbnb.epoxy.w old,androidx.databinding.ViewDataBinding b){{if(!skipSame)J(b);}}}}'''
for name in ['W3','Z3']:
    key=f'n7/{name}.java'
    fixtures[key]=fixtures[key].replace('public String p0,q0;','public String p0,q0,s0;public String rendered;public int editorialWrites;public Runnable afterEditorialWrite;')
for name,parent,title,artist,genre,favorite in [('X3','W3','c0','Y','Z','x0'),('Y3','W3','c0','Y','Z','x0'),('a4','Z3','a0','W','X','B0')]:
    # The real layouts publish their logical title/favourite flag through c()
    # after setText. Preserve that host step when adding editorial behavior so
    # both adapters see the same audited title-ownership boundary.
    fixtures[f'n7/{name}.java']=f'''package n7;public class {name} extends {parent}{{public boolean h0(int variable,Object value){{if(variable!=287)return false;s0=(String)value;editorialWrites++;if(afterEditorialWrite!=null)afterEditorialWrite.run();return true;}}public void l(){{{title}.setText(p0);l2.c({title},{favorite},p0);{artist}.setText(q0);{genre}.setText("unrelated host genre");rendered=s0;}}}}'''

runtime=fixtures['cn/cxits/amenhancer/ContentLanguageRuntime.java']
old='static String lookupAlbumEditorial(String id,String source,String title,String artist,String album,String original) { return original; }'
assert runtime.count(old)==1
runtime=runtime.replace(old,r'''static boolean editorialReady,editorialNullableBaseline;
    static String editorialTarget="<p>官方专辑 &amp; 介绍</p>";
    static String lookupAlbumEditorial(String id,String source,String title,String artist,String album,String original) {
        if(!editorialReady || !selected || !accountKnown || currentPolicy!=cachedPolicy || !id.equals("101")
            || !"original-101:title".equals(title) || !"original-101:artist".equals(artist) || !"".equals(album)
            || source!=null && (!aliasAvailable || aliasAmbiguous || !source.equals("library:601")))return original;
        return editorialNullableBaseline && original==null || "<p>Original album &amp; editorial</p>".equals(original) || editorialTarget.equals(original) ? editorialTarget : original;
    }''')
fixtures['cn/cxits/amenhancer/ContentLanguageRuntime.java']=runtime
fixtures['cn/cxits/amenhancer/ContentLanguageRuntime.java']=fixtures['cn/cxits/amenhancer/ContentLanguageRuntime.java'].replace(
    'static String lookupPlaylistEditorial(String id,String source,String title,String original) { return original; }',
    '''static String lookupPlaylistEditorial(String id,String source,String title,String original) {
        return selected && accountKnown && editorialReady && "pl.101".equals(id)
            && "original-pl.101:title".equals(title) && "<p>Original playlist</p>".equals(original) ? "<p>官方歌单介绍</p>" : original;
    }''')

fixtures['cn/cxits/amenhancer/ContentLanguageAlbumEditorialFixtureTests.java']=r'''
package cn.cxits.amenhancer;
import java.lang.reflect.*;import java.util.*;import java.util.concurrent.atomic.AtomicReference;
import com.apple.android.music.mediaapi.models.*;import com.apple.android.music.mediaapi.models.internals.*;
import com.apple.android.music.collection.mediaapi.controller.AlbumPageController;import de.robv.android.xposed.XposedBridge;
import com.apple.android.music.collection.mediaapi.controller.PlaylistPageController;
public final class ContentLanguageAlbumEditorialFixtureTests{
 static int checks;static final String RAW="<p>Original album &amp; editorial</p>",TARGET="<p>官方专辑 &amp; 介绍</p>";
 static void check(boolean v,String why){checks++;if(!v)throw new AssertionError(why);}
 static void eq(Object expected,Object actual,String why){check(Objects.equals(expected,actual),why+" expected="+expected+" actual="+actual);}
 static void epoch(){ContentLanguageRuntime.displayGeneration++;}
 static void bind(Object model,androidx.databinding.ViewDataBinding binding,boolean diff)throws Exception{
  Class<?> owner=model instanceof com.apple.android.music.S?com.apple.android.music.S.class:model instanceof com.apple.android.music.y?com.apple.android.music.y.class:com.apple.android.music.z.class;
  if(diff)XposedBridge.invoke(owner.getDeclaredMethod("K",com.airbnb.epoxy.w.class,androidx.databinding.ViewDataBinding.class),model,new com.airbnb.epoxy.w(),binding);
  else XposedBridge.invoke(owner.getDeclaredMethod("J",androidx.databinding.ViewDataBinding.class),model,binding);
  binding.n();
 }
 static void refresh(androidx.databinding.ViewDataBinding binding)throws Exception{ContentLanguageHeaderDisplayHooks.refreshAttached();binding.n();}
 static void reset(){ContentLanguageRuntime.selected=true;ContentLanguageRuntime.accountKnown=true;ContentLanguageRuntime.currentPolicy=ContentLanguageRuntime.cachedPolicy=1;ContentLanguageRuntime.aliasAvailable=true;ContentLanguageRuntime.aliasAmbiguous=false;ContentLanguageRuntime.editorialReady=true;ContentLanguageRuntime.editorialNullableBaseline=false;ContentLanguageRuntime.editorialTarget=TARGET;epoch();}
 static n7.g2 create(androidx.fragment.app.m fragment)throws Exception{
  Method method=fragment.getClass().getDeclaredMethod("onCreateView",android.view.LayoutInflater.class,android.view.ViewGroup.class,android.os.Bundle.class);
  fragment.view=(android.view.View)XposedBridge.invoke(method,fragment,new android.view.LayoutInflater(),new android.view.ViewGroup(),null);
  return (n7.g2)androidx.databinding.ViewDataBinding.o(fragment.view);
 }
 static String body(n7.g2 binding){return binding.U.getText().toString();}
 static String title(n7.g2 binding){return binding.T.getText().toString();}
 static void more(AlbumPageController c,Album a,boolean motion)throws Exception{
  String n=motion?"buildHeaderModelInternal$lambda$18$lambda$15$lambda$14$lambda$12":"buildHeaderModelInternal$lambda$41$lambda$38$lambda$37$lambda$35";
  Method m=AlbumPageController.class.getDeclaredMethod(n,AlbumPageController.class,Album.class,android.view.View.class);m.setAccessible(true);XposedBridge.invoke(m,null,c,a,new android.view.View());
 }
 static void playlistDescription()throws Exception{
  Playlist p=new Playlist();p.id="pl.101";p.title="original-pl.101:title";
  PlaylistPageController c=new PlaylistPageController(p);
  PlaylistPageController.f model=new PlaylistPageController.f(c,p);model.Q="<p>Original playlist</p>";
  n7.X3 inline=new n7.X3();ContentLanguageRuntime.editorialReady=false;bind(model,inline,false);
  eq(model.Q,inline.rendered,"playlist keeps original until official description arrives");
  ContentLanguageRuntime.editorialReady=true;epoch();refresh(inline);eq("<p>官方歌单介绍</p>",inline.rendered,"visible playlist description refreshes");
  Method open=PlaylistPageController.class.getDeclaredMethod("addHeaderModel$lambda$26$lambda$21$lambda$20$lambda$15",PlaylistPageController.class,Playlist.class,android.view.View.class);
  open.setAccessible(true);XposedBridge.invoke(open,null,c,p,new android.view.View());
  eq(inline.rendered,c.playlistPageViewController.document,"playlist More shows the same verified description");
  eq(inline.c0.getText().toString(),c.playlistPageViewController.title,"playlist More uses the header title");
  ContentLanguageRuntime.selected=false;epoch();refresh(inline);eq(model.Q,inline.rendered,"language change withdraws the inline playlist description");
  reset();ContentLanguageRuntime.editorialReady=false;
 }
 public static void main(String[] args)throws Exception{
  android.os.Looper.getMainLooper();ClassLoader loader=ContentLanguageAlbumEditorialFixtureTests.class.getClassLoader();ContentLanguageDisplayHooks.install(loader);ContentLanguageHeaderDisplayHooks.installVerified653(loader);
  check(ContentLanguageHeaderDisplayHooks.diagnostics().contains("contracts=11"),"name adapter exact shared header contracts installed alongside editorial");
  playlistDescription();
  Album album=new Album();AlbumPageController controller=new AlbumPageController();AlbumPageController.c model=new AlbumPageController.c(controller,album);n7.X3 view=new n7.X3();
  bind(model,view,false);eq(RAW,view.rendered,"missing target keeps original HTML");
  ContentLanguageRuntime.editorialReady=true;epoch();refresh(view);eq(TARGET,view.rendered,"late official album editorial updates frozen header binding");
  check(ContentLanguageAlbumEditorialDisplayHooks.diagnostics().contains("contracts=10"),"all exact editorial getter/bind/more descriptors installed");
  eq(TARGET,view.s0,"host variable receives exact target HTML");eq(RAW,model.Q,"Epoxy frozen editorial remains original");eq(RAW,album.attributes.editorial.standard,"nested official original is not overwritten");
  eq("target-albums-101:title",view.c0.getText().toString(),"name and editorial adapters share actual static subclass");eq("unrelated host genre",view.Z.getText().toString(),"editorial does not replace unrelated text");
  ContentLanguageRuntime.currentPolicy=2;epoch();refresh(view);eq(RAW,view.rendered,"new language with no cache restores original HTML");
  ContentLanguageRuntime.cachedPolicy=2;ContentLanguageRuntime.editorialTarget="<p>二次官方介绍</p>";epoch();refresh(view);eq("<p>二次官方介绍</p>",view.rendered,"current language cache rebinds after arrival");reset();refresh(view);
  ContentLanguageRuntime.selected=false;epoch();refresh(view);eq(RAW,view.rendered,"original policy withdraws editorial");reset();refresh(view);
  ContentLanguageRuntime.accountKnown=false;epoch();refresh(view);eq(RAW,view.rendered,"account loss withdraws editorial");reset();refresh(view);
  view.d.attached=false;ContentLanguageRuntime.editorialTarget="<p>离屏变化</p>";epoch();ContentLanguageHeaderDisplayHooks.refreshAttached();eq(TARGET,view.s0,"detached binding not refreshed");view.d.attached=true;refresh(view);eq("<p>离屏变化</p>",view.rendered,"reattached binding takes current document");reset();refresh(view);
  view.s0="<p>Host edited binding</p>";epoch();refresh(view);eq("<p>Host edited binding</p>",view.rendered,"host property rewrite cannot be clobbered");bind(model,view,false);eq(TARGET,view.rendered,"fresh host bind re-establishes original ownership");
  AlbumPageController.c next=new AlbumPageController.c(controller,album);next.skipSame=true;bind(next,view,true);eq(TARGET,view.rendered,"same-owner diff that skips unchanged HTML retains binding ownership");ContentLanguageRuntime.selected=false;epoch();refresh(view);eq(RAW,view.rendered,"diff-inherited ownership can withdraw target");reset();bind(model,view,false);
  n7.Y3 wide=new n7.Y3();bind(model,wide,false);eq(TARGET,wide.rendered,"wide static editorial exact binding");
  AlbumPageController motionController=new AlbumPageController();AlbumPageController.d motionModel=new AlbumPageController.d(motionController,album);n7.a4 motion=new n7.a4();bind(motionModel,motion,false);eq(TARGET,motion.rendered,"motion cover editorial exact binding");eq(RAW,motionModel.Q,"motion model remains immutable");
  Album wrong=new Album();wrong.id="202";wrong.title="original-202:title";AlbumPageController.c wrongModel=new AlbumPageController.c(new AlbumPageController(),wrong);bind(wrongModel,view,false);eq(RAW,view.rendered,"reused view cannot borrow another album document");
  Album edited=new Album();edited.attributes.artist="Manual Artist";bind(new AlbumPageController.c(new AlbumPageController(),edited),view,false);eq(RAW,view.rendered,"whole original field group protects edited artist");
  edited=new Album();edited.attributes.editorial.standard="<p>Manual description</p>";bind(new AlbumPageController.c(new AlbumPageController(),edited),view,false);eq("<p>Manual description</p>",view.rendered,"independent HTML proof protects changed description");
  AlbumPageController mismatchController=new AlbumPageController();AlbumPageController.c mismatch=new AlbumPageController.c(mismatchController,album);((k6.r)mismatch.k).b=new Album();bind(mismatch,view,false);eq(RAW,view.rendered,"callback/direct owner disagreement rejects editorial");
  mismatch=new AlbumPageController.c(mismatchController,album);mismatchController.album=new Album();bind(mismatch,view,false);eq(RAW,view.rendered,"controller current owner disagreement rejects editorial");
  mismatch=new AlbumPageController.c(mismatchController,album);mismatch.Q="<p>Other model document</p>";bind(mismatch,view,false);eq(mismatch.Q,view.rendered,"frozen model document must match this owner proof");
  LibraryAlbum local=new LibraryAlbum();local.persistent=601L;AlbumPageController.c localModel=new AlbumPageController.c(new AlbumPageController(),local);bind(localModel,view,false);eq(TARGET,view.rendered,"authorized library alias can use same edition editorial");ContentLanguageRuntime.aliasAvailable=false;epoch();refresh(view);eq(RAW,view.rendered,"alias revocation restores original document");reset();bind(localModel,view,false);
  ContentLanguageRuntime.aliasAmbiguous=true;epoch();refresh(view);eq(RAW,view.rendered,"ambiguous library source does not inherit target HTML");reset();
  bind(model,view,false);ContentLanguageRuntime.editorialTarget="<p>Racing language</p>";epoch();view.afterEditorialWrite=()->{view.afterEditorialWrite=null;ContentLanguageRuntime.selected=false;epoch();};refresh(view);eq(RAW,view.rendered,"generation change during setter withdraws only owned property");reset();
  AtomicReference<Throwable> workerFailure=new AtomicReference<>();Thread worker=new Thread(()->{try{bind(model,view,false);}catch(Throwable e){workerFailure.set(e);}});worker.start();worker.join();check(workerFailure.get()==null,"worker host binding still runs");eq(RAW,view.rendered,"worker binding never applies projection");bind(model,view,false);
  more(controller,album,false);eq(RAW,controller.albumPageViewController.document,"More keeps original HTML in persistent Fragment arguments");eq("original-101:title",controller.albumPageViewController.title,"More keeps original title in persistent arguments");
  androidx.fragment.app.m expanded=controller.albumPageViewController.lastDialog;n7.g2 expandedBinding=create(expanded);eq(TARGET,body(expandedBinding),"scoped narrow dialog shows current official HTML");eq("target-albums-101:title",title(expandedBinding),"scoped narrow title independently shows current official name");
  check(ContentLanguageAlbumEditorialDialogHooks.diagnostics().contains("contracts=4"),"exact dialog constructors and view callbacks installed");
  eq(RAW,expanded.getArguments().getString(com.apple.android.music.collection.mediaapi.fragment.v.a.b),"rendering does not mutate saved original document");
  ContentLanguageRuntime.currentPolicy=2;epoch();ContentLanguageHeaderDisplayHooks.refreshAttached();eq(RAW,body(expandedBinding),"already-open dialog withdraws obsolete language");eq("original-101:title",title(expandedBinding),"already-open title withdraws obsolete language");
  ContentLanguageRuntime.cachedPolicy=2;ContentLanguageRuntime.editorialTarget="<p>新语言官方介绍</p>";epoch();ContentLanguageHeaderDisplayHooks.refreshAttached();eq("<p>新语言官方介绍</p>",body(expandedBinding),"already-open dialog receives late new-language document");reset();ContentLanguageHeaderDisplayHooks.refreshAttached();
  ContentLanguageRuntime.accountKnown=false;epoch();ContentLanguageHeaderDisplayHooks.refreshAttached();eq(RAW,body(expandedBinding),"open dialog account loss restores original");reset();ContentLanguageHeaderDisplayHooks.refreshAttached();
  expanded.view.attached=false;ContentLanguageRuntime.editorialTarget="<p>未附着</p>";epoch();ContentLanguageHeaderDisplayHooks.refreshAttached();eq(TARGET,body(expandedBinding),"detached dialog controls are not refreshed");expanded.view.attached=true;ContentLanguageHeaderDisplayHooks.refreshAttached();eq("<p>未附着</p>",body(expandedBinding),"same reattached dialog adopts current document");reset();ContentLanguageHeaderDisplayHooks.refreshAttached();
  ContentLanguageRuntime.editorialTarget="<p>Race target</p>";epoch();expandedBinding.U.afterWrite=()->{expandedBinding.U.afterWrite=null;ContentLanguageRuntime.selected=false;epoch();};ContentLanguageHeaderDisplayHooks.refreshAttached();eq(RAW,body(expandedBinding),"reentrant account/policy race withdraws only module-owned dialog text");reset();
  ContentLanguageRuntime.editorialReady=false;more(controller,album,false);androidx.fragment.app.m late=controller.albumPageViewController.lastDialog;n7.g2 lateBinding=create(late);eq(RAW,body(lateBinding),"dialog opened before fetch preserves original");ContentLanguageRuntime.editorialReady=true;epoch();ContentLanguageHeaderDisplayHooks.refreshAttached();eq(TARGET,body(lateBinding),"target arriving after opening refreshes the same dialog");
  lateBinding.U.setText("host changed body");epoch();ContentLanguageHeaderDisplayHooks.refreshAttached();eq("host changed body",body(lateBinding),"host-edited expanded body is preserved");
  more(controller,album,false);androidx.fragment.app.m reentrant=controller.albumPageViewController.lastDialog;n7.g2 reentrantBinding=create(reentrant);reentrantBinding.T.afterWrite=()->{reentrantBinding.T.afterWrite=null;reentrantBinding.U.setText("host body during title callback");};ContentLanguageRuntime.targetPrefix="changed-name";ContentLanguageRuntime.editorialTarget="<p>Changed document</p>";epoch();ContentLanguageHeaderDisplayHooks.refreshAttached();eq("host body during title callback",body(reentrantBinding),"title callback cannot grant ownership over a newly host-edited body");ContentLanguageRuntime.targetPrefix="target";reset();
  k6.x.wide=true;more(motionController,album,true);androidx.fragment.app.m wideDialog=motionController.albumPageViewController.lastDialog;n7.g2 wideDialogBinding=create(wideDialog);eq(TARGET,body(wideDialogBinding),"wide dialog uses its audited HTML path");eq(RAW,wideDialog.getArguments().getString(com.apple.android.music.collection.mediaapi.fragment.v.a.b),"wide dialog also keeps persistent originals");k6.x.wide=false;
  XposedBridge.invoke(k6.x.class.getDeclaredMethod("I0",String.class,String.class),controller.albumPageViewController,album.title,RAW);androidx.fragment.app.m unscoped=controller.albumPageViewController.lastDialog;n7.g2 unscopedBinding=create(unscoped);eq(RAW,body(unscopedBinding),"unscoped matching title/document does not invent album ownership");
  controller.album=wrong;more(controller,album,false);n7.g2 staleBinding=create(controller.albumPageViewController.lastDialog);eq(RAW,body(staleBinding),"stale More owner cannot borrow a prior popup scope");controller.album=album;
  AlbumPageController.duringMore=()->{ContentLanguageRuntime.selected=false;epoch();};more(controller,album,false);n7.g2 policyBinding=create(controller.albumPageViewController.lastDialog);eq(RAW,body(policyBinding),"policy changes between click and open use current originals");AlbumPageController.duringMore=null;reset();
  AlbumPageController.throwMore=true;boolean failed=false;try{more(controller,album,false);}catch(IllegalStateException expected){failed=true;}check(failed,"host More exception remains visible");AlbumPageController.throwMore=false;
  XposedBridge.invoke(k6.x.class.getDeclaredMethod("I0",String.class,String.class),controller.albumPageViewController,album.title,RAW);eq(RAW,body(create(controller.albumPageViewController.lastDialog)),"failed More cannot leak thread-local owner into a later popup");
  k6.x.throwAfterCreate=true;failed=false;try{more(controller,album,false);}catch(IllegalStateException expected){failed=true;}check(failed,"host dialog show exception remains visible");k6.x.throwAfterCreate=false;eq(RAW,body(create(controller.albumPageViewController.lastDialog)),"failed I0 removes captured fragment ownership");
  more(controller,album,false);androidx.fragment.app.m argumentsChanged=controller.albumPageViewController.lastDialog;argumentsChanged.getArguments().putString(com.apple.android.music.collection.mediaapi.fragment.v.a.b,"host changed arguments");n7.g2 changedArgumentsBinding=create(argumentsChanged);eq("host changed arguments",body(changedArgumentsBinding),"changed fragment arguments refuse original owner capture");
  more(controller,album,false);androidx.fragment.app.m recreated=controller.albumPageViewController.lastDialog;n7.g2 retiredBinding=create(recreated);n7.g2 recreatedBinding=create(recreated);ContentLanguageRuntime.editorialTarget="<p>Recreated document</p>";epoch();ContentLanguageHeaderDisplayHooks.refreshAttached();eq(TARGET,body(retiredBinding),"retired view cannot receive current dialog writes");eq("<p>Recreated document</p>",body(recreatedBinding),"same fragment new exact view receives fresh current snapshot");reset();
   // Actual I0 normalizes absent source HTML to an empty Bundle string. The
   // official target remains tied to the original null proof, not to arbitrary
   // matching text or to a normalized mutation of the host model.
   Album absent=new Album();absent.attributes.editorial.standard=null;AlbumPageController absentController=new AlbumPageController();new AlbumPageController.c(absentController,absent);
   ContentLanguageRuntime.editorialNullableBaseline=true;epoch();more(absentController,absent,false);androidx.fragment.app.m absentDialog=absentController.albumPageViewController.lastDialog;n7.g2 absentBinding=create(absentDialog);
   eq(TARGET,body(absentBinding),"null source editorial survives audited host empty-argument normalization");eq("target-albums-101:title",title(absentBinding),"null source editorial does not suppress independently verified dialog title");
   eq("",absentDialog.getArguments().getString(com.apple.android.music.collection.mediaapi.fragment.v.a.b),"host-normalized empty saved argument remains unchanged");eq(null,absent.attributes.editorial.standard,"original null model document is not normalized or overwritten");
   ContentLanguageRuntime.selected=false;epoch();ContentLanguageHeaderDisplayHooks.refreshAttached();eq("",body(absentBinding),"withdrawal renders original absent source as empty body");eq("original-101:title",title(absentBinding),"withdrawal restores owned original dialog title");reset();ContentLanguageRuntime.editorialNullableBaseline=true;epoch();
   more(absentController,absent,false);androidx.fragment.app.m nullRace=absentController.albumPageViewController.lastDialog;absent.attributes.editorial.standard="";n7.g2 nullRaceBinding=create(nullRace);eq("",body(nullRaceBinding),"null-to-empty source mutation is still rejected despite equivalent persisted argument");eq("original-101:title",title(nullRaceBinding),"source-null race cannot borrow the old owner title projection");absent.attributes.editorial.standard=null;
   more(absentController,absent,false);androidx.fragment.app.m changedNullArgs=absentController.albumPageViewController.lastDialog;changedNullArgs.getArguments().putString(com.apple.android.music.collection.mediaapi.fragment.v.a.b,"changed document");n7.g2 changedNullBinding=create(changedNullArgs);eq("changed document",body(changedNullBinding),"null-source ownership does not accept a changed persisted argument");
   k6.x.wide=true;more(absentController,absent,false);androidx.fragment.app.m absentWide=absentController.albumPageViewController.lastDialog;n7.g2 absentWideBinding=create(absentWide);eq(TARGET,body(absentWideBinding),"wide I0 empty-argument normalization uses the same exact source ownership");k6.x.wide=false;reset();
  List<Object> heldDialogs=new ArrayList<>();for(int i=0;i<12;i++){more(controller,album,false);heldDialogs.add(controller.albumPageViewController.lastDialog);create(controller.albumPageViewController.lastDialog);}check(ContentLanguageAlbumEditorialDialogHooks.diagnostics().contains("dialogs=8"),"dialog ownership registry remains bounded with 12 reachable fragments");check(heldDialogs.size()==12,"dialog bound assertion independent of GC timing");
  List<Object> held=new ArrayList<>();for(int i=0;i<110;i++){Album a=new Album();AlbumPageController.c heldModel=new AlbumPageController.c(new AlbumPageController(),a);n7.X3 heldBinding=new n7.X3();held.add(heldModel);held.add(heldBinding);bind(heldModel,heldBinding,false);}
  String bounded=ContentLanguageAlbumEditorialDisplayHooks.diagnostics();check(bounded.contains("bindings=96"),"editorial binding registry evicts to 96 while 110 live bindings remain reachable: "+bounded);check(held.size()==220,"bound test keeps models and views reachable rather than depending on GC timing");
  System.out.println("Album editorial fixtures: "+checks+" assertions; synthetic only; "+ContentLanguageAlbumEditorialDisplayHooks.diagnostics());
 }
}'''

production=Path('app/src/main/java/cn/cxits/amenhancer/ContentLanguageAlbumEditorialDisplayHooks.java')
dialog_production=Path('app/src/main/java/cn/cxits/amenhancer/ContentLanguageAlbumEditorialDialogHooks.java')
if production.exists():
    del fixtures['cn/cxits/amenhancer/ContentLanguageAlbumEditorialDisplayHooks.java']
if not dialog_production.exists():
    fixtures['cn/cxits/amenhancer/ContentLanguageAlbumEditorialDialogHooks.java']='package cn.cxits.amenhancer;final class ContentLanguageAlbumEditorialDialogHooks{static String diagnostics(){return "contracts=0 dialogs=0";}}'
files=[]
for name,content in fixtures.items():
    target=src/name
    target.parent.mkdir(parents=True,exist_ok=True)
    target.write_text(content,encoding='utf-8')
    files.append(str(target))
sources=['app/src/main/java/cn/cxits/amenhancer/ContentLanguageDisplayHooks.java','app/src/main/java/cn/cxits/amenhancer/ContentLanguageHeaderDisplayHooks.java']
if production.exists():
    sources.append(str(production))
if dialog_production.exists():
    sources.append(str(dialog_production))
subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(classes),*sources,*files],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguageAlbumEditorialFixtureTests'],check=True)
