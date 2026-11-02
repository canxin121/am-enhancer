#!/usr/bin/env python3
"""Exercise the real catalog-origin overlay hooks against synthetic host objects.

The fixture reproduces the audited mutation, nullable origin flag and native
constructor distinction. It does not load Apple code or prove a live hook/UI.
"""
from pathlib import Path
import argparse
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument("--implementation", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageArtistOriginHooks.java")
parser.add_argument("--build-dir", default="build/content-artist-origin-fixtures")
args = parser.parse_args()
root = Path(args.build_dir)

fixtures = {
"de/robv/android/xposed/XC_MethodHook.java": r'''
package de.robv.android.xposed;
public class XC_MethodHook {
    protected void beforeHookedMethod(MethodHookParam p)throws Throwable{}
    protected void afterHookedMethod(MethodHookParam p)throws Throwable{}
    public static final class MethodHookParam {
        public Object thisObject;public Object[] args;Object result;Throwable failure;
        private final java.util.Map<String,Object> extras=new java.util.HashMap<>();
        public Object getObjectExtra(String key){return extras.get(key);}
        public void setObjectExtra(String key,Object value){extras.put(key,value);}
        public boolean hasThrowable(){return failure!=null;}
        public Object getResult(){return result;}
    }
}
''',
"de/robv/android/xposed/XposedBridge.java": r'''
package de.robv.android.xposed;
import java.lang.reflect.*;
import java.util.*;
public final class XposedBridge {
    public static final Map<Member,XC_MethodHook> hooks=new HashMap<>();
    public static Object hookMethod(Member method,XC_MethodHook hook){
        if(hooks.put(method,hook)!=null)throw new AssertionError("duplicate hook");return hook;
    }
    public static void invoke(Method method,Object owner,Object argument)throws Exception {
        invokeArgs(method,owner,new Object[]{argument});
    }
    public static Object invokeArgs(Method method,Object owner,Object...arguments)throws Exception {
        XC_MethodHook hook=hooks.get(method);XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();
        p.thisObject=owner;p.args=arguments;
        try {
            if(hook!=null)hook.beforeHookedMethod(p);
            try {method.setAccessible(true);p.result=method.invoke(p.thisObject,p.args);}
            catch(InvocationTargetException failure){p.failure=failure.getCause();}
            if(hook!=null)hook.afterHookedMethod(p);
            if(p.failure!=null)throw p.failure;
            return p.result;
        }catch(Exception failure){throw failure;}catch(Error failure){throw failure;}
        catch(Throwable failure){throw new RuntimeException(failure);}
    }
}
''',
"cn/cxits/amenhancer/ContentLanguageRuntime.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageRuntime {
    static boolean audited=true;static long sourceEpoch=1,displayEpoch=1;
    static boolean isAuditedHost(){return audited;}
    static long sourceGeneration(){return sourceEpoch;}
    static long projectionGeneration(){return displayEpoch;}
    static void publishCache(){displayEpoch++;}
}
''',
"cn/cxits/amenhancer/ContentLanguageDisplayHooks.java": r'''
package cn.cxits.amenhancer;
public final class ContentLanguageDisplayHooks {
    private static final ThreadLocal<Integer> depth=new ThreadLocal<>();
    public static boolean originals(){Integer n=depth.get();return n!=null&&n>0;}
    static <T>T withOriginalValues(java.util.concurrent.Callable<T> read)throws Exception {
        Integer old=depth.get();depth.set(old==null?1:old+1);
        try{return read.call();}finally{if(old==null)depth.remove();else depth.set(old);}
    }
}
''',
"cn/cxits/amenhancer/ContentLanguageTrace.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageTrace {
    static int failures,retained,candidates;
    static final java.util.List<String> values=new java.util.ArrayList<>();
    static String ref(String kind,String value){return kind+"-synthetic";}
    static void failure(String stage,Throwable error,String...fields){failures++;}
    static void event(String name,String...fields){for(String field:fields){values.add(field);if("retained".equals(field))retained++;
        if("capture".equals(field)||"rejected".equals(field))candidates++;}}
}
''',
"com/apple/android/music/mediaapi/models/internals/Attributes.java": r'''
package com.apple.android.music.mediaapi.models.internals;
public class Attributes {public String name;public Attributes(String name){this.name=name;}}
''',
"com/apple/android/music/mediaapi/models/internals/LibraryAttributes.java": r'''
package com.apple.android.music.mediaapi.models.internals;
public class LibraryAttributes {
    public long pid;public String cloud;
    public LibraryAttributes(long pid,String cloud){this.pid=pid;this.cloud=cloud;}
}
''',
"com/apple/android/music/mediaapi/models/internals/ArtistLibraryAttributes.java": r'''
package com.apple.android.music.mediaapi.models.internals;
public final class ArtistLibraryAttributes extends LibraryAttributes {
    public ArtistLibraryAttributes(long pid,String cloud){super(pid,cloud);}
}
''',
"com/apple/android/music/mediaapi/models/MediaEntity.java": r'''
package com.apple.android.music.mediaapi.models;
import com.apple.android.music.mediaapi.models.internals.*;
public class MediaEntity implements java.io.Serializable {
    public String id,type;public Attributes attributes;public LibraryAttributes libraryAttributes;
    public Boolean fromLibrary;public boolean throwTitle;public Runnable onTitle,onSet;
    public Long forcedPid;public String forcedCloud;public static int nonOriginalReads;
    public String getId(){return id;}public String getType(){return type;}
    public String getTitle(){
        if(throwTitle)throw new IllegalStateException("synthetic original getter failure");
        Runnable action=onTitle;if(action!=null){onTitle=null;action.run();}
        if(!cn.cxits.amenhancer.ContentLanguageDisplayHooks.originals()){nonOriginalReads++;return "projected-host-label";}
        return attributes==null?null:attributes.name;
    }
    public Attributes getAttributes(){return attributes;}
    public LibraryAttributes getLibraryAttributes(){return libraryAttributes;}
    public final void setLibraryAttributes(LibraryAttributes value){libraryAttributes=value;if(onSet!=null)onSet.run();}
    public Long getPersistentId(){return forcedPid!=null?forcedPid:libraryAttributes==null?null:Long.valueOf(libraryAttributes.pid);}
    public String getUniversalCloudLibraryId(){return forcedCloud!=null?forcedCloud:libraryAttributes==null?null:libraryAttributes.cloud;}
    public Boolean isFromLibrary(){return fromLibrary;}
}
''',
"com/apple/android/music/mediaapi/models/Artist.java": r'''
package com.apple.android.music.mediaapi.models;
import com.apple.android.music.mediaapi.models.internals.*;
public class Artist extends MediaEntity {
    public Artist(String id,String title){this.id=id;type="artists";attributes=new Attributes(title);}
    // The native constructor retains a nullable origin and creates a decorator.
    public static Artist fromNative(String id,String title,long pid){
        Artist value=new Artist(id,title);value.libraryAttributes=new ArtistLibraryAttributes(pid,"native-cloud");return value;
    }
}
''',
"com/apple/android/music/mediaapi/models/LibraryArtist.java": r'''
package com.apple.android.music.mediaapi.models;
public final class LibraryArtist extends Artist {
    public LibraryArtist(String id,String title){super(id,title);type="library-artists";}
}
''',
"com/apple/android/music/profiles/GenericProfileViewModel.java": r'''
package com.apple.android.music.profiles;
import com.apple.android.music.mediaapi.models.MediaEntity;
public class GenericProfileViewModel {
    public MediaEntity data;
    public MediaEntity getData(){return data;}
}
''',
"com/apple/android/music/profiles/ArtistViewModel.java": r'''
package com.apple.android.music.profiles;
import com.apple.android.music.mediaapi.models.MediaEntity;
public final class ArtistViewModel extends GenericProfileViewModel {
    public Runnable afterAssignment;public int calls;
    public void mergeFavoriteAttributes(MediaEntity libraryArtistEntity) {
        MediaEntity owner=getData();
        if(owner!=null)owner.setLibraryAttributes(libraryArtistEntity==null?null:libraryArtistEntity.getLibraryAttributes());
        calls++;if(afterAssignment!=null)afterAssignment.run();
        /* FIXTURE_RETURN */
    }
}
''',
"Hg/c.java": r'''
package Hg;
public class c {}
''',
"A8/m.java": r'''
package A8;
import com.apple.android.music.mediaapi.models.MediaEntity;
import de.robv.android.xposed.XposedBridge;
public final class m extends Hg.c {
    public MediaEntity a,b;public int k;public Object j;
    public final Object invokeSuspend(Object value)throws Exception {
        j=value;k|=Integer.MIN_VALUE;
        return XposedBridge.invokeArgs(C.class.getDeclaredMethod("d",MediaEntity.class,MediaEntity.class,java.util.Set.class,java.util.Set.class,Hg.c.class),
            null,new Object[]{null,null,null,null,this});
    }
}
''',
"A8/C.java": r'''
package A8;
import com.apple.android.music.mediaapi.models.*;
import com.apple.android.music.mediaapi.models.internals.*;
import de.robv.android.xposed.XposedBridge;
import java.io.Serializable;
import java.util.Set;
public final class C {
    public static boolean indirect,unknownBridge,reflect;
    public static boolean suspend;public static Runnable beforeAssignment,afterAssignment;
    public static MediaEntity targetOverride;public static LibraryAttributes decoratorOverride;
    public enum Suspended { INSTANCE }
    public static final Serializable d(MediaEntity catalog,MediaEntity library,Set strategy,Set sources,Hg.c continuation)throws Exception {
        if(continuation instanceof m&&(((m)continuation).k&Integer.MIN_VALUE)!=0){
            m state=(m)continuation;state.k&=Integer.MAX_VALUE;catalog=(MediaEntity)state.a;library=(MediaEntity)state.b;
        }
        Runnable before=beforeAssignment;beforeAssignment=null;if(before!=null)before.run();
        if(suspend)return Suspended.INSTANCE;
        LibraryAttributes decorator=library==null?null:library.getLibraryAttributes();
        if(targetOverride!=null)catalog=targetOverride;
        if(decoratorOverride!=null)decorator=decoratorOverride;
        if(catalog==null)return null;
        if(indirect)Indirect.assign(catalog,decorator);
        else if(unknownBridge)UnverifiedBridge.assign(catalog,decorator);
        else if(reflect)org.lsposed.lspd.SyntheticBridge.assign(catalog,decorator);
        else XposedBridge.invoke(MediaEntity.class.getDeclaredMethod("setLibraryAttributes",LibraryAttributes.class),catalog,decorator);
        Runnable after=afterAssignment;afterAssignment=null;if(after!=null)after.run();
        return catalog;
    }
    /* OVERLOAD_FIXTURE */
}
''',
"A8/Indirect.java": r'''
package A8;
import com.apple.android.music.mediaapi.models.*;
import com.apple.android.music.mediaapi.models.internals.*;
import de.robv.android.xposed.XposedBridge;
public final class Indirect {
    public static void assign(MediaEntity owner,LibraryAttributes value)throws Exception {
        XposedBridge.invoke(MediaEntity.class.getDeclaredMethod("setLibraryAttributes",LibraryAttributes.class),owner,value);
    }
}
''',
"A8/UnverifiedBridge.java": r'''
package A8;
import com.apple.android.music.mediaapi.models.*;
import com.apple.android.music.mediaapi.models.internals.*;
import de.robv.android.xposed.XposedBridge;
public final class UnverifiedBridge {
    public static void assign(MediaEntity owner,LibraryAttributes value)throws Exception {
        XposedBridge.invoke(MediaEntity.class.getDeclaredMethod("setLibraryAttributes",LibraryAttributes.class),owner,value);
    }
}
''',
"org/lsposed/lspd/SyntheticBridge.java": r'''
package org.lsposed.lspd;
import com.apple.android.music.mediaapi.models.*;
import com.apple.android.music.mediaapi.models.internals.*;
import de.robv.android.xposed.XposedBridge;
public final class SyntheticBridge {
    public static void assign(MediaEntity owner,LibraryAttributes value)throws Exception {
        XposedBridge.class.getDeclaredMethod("invoke",java.lang.reflect.Method.class,Object.class,Object.class)
            .invoke(null,MediaEntity.class.getDeclaredMethod("setLibraryAttributes",LibraryAttributes.class),owner,value);
    }
}
''',
"A8/ContinuationFixture.java": r'''
package A8;
import com.apple.android.music.mediaapi.models.*;
public final class ContinuationFixture {
    public static void resume(MediaEntity owner,MediaEntity input)throws Exception {
        m state=new m();state.a=owner;state.b=input;state.k=1;state.invokeSuspend(null);
    }
}
''',
"cn/cxits/amenhancer/ContentLanguageArtistOriginFixtureTests.java": r'''
package cn.cxits.amenhancer;
import java.lang.ref.WeakReference;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Consumer;
import com.apple.android.music.mediaapi.models.*;
import com.apple.android.music.mediaapi.models.internals.*;
import com.apple.android.music.profiles.*;
import de.robv.android.xposed.XposedBridge;

public final class ContentLanguageArtistOriginFixtureTests {
    static int checks,next=1000;
    static void equal(Object expected,Object actual,String reason){checks++;if(!Objects.equals(expected,actual))throw new AssertionError(reason+" expected="+expected+" actual="+actual);}
    static void check(boolean value,String reason){equal(true,value,reason);}
    static Artist artist(){int id=next++;return new Artist(Integer.toString(id),"Original artist "+id);}
    static Artist incoming(Artist owner){return Artist.fromNative(owner.id,"Library raw name",next++);}
    static ArtistViewModel vm(Artist owner){ArtistViewModel vm=new ArtistViewModel();vm.data=owner;return vm;}
    static String[] raw(Artist owner){return new String[]{owner.attributes.name,"",""};}
    static boolean origin(Artist owner){return ContentLanguageArtistOriginHooks.isCatalogOrigin(owner,owner.id,raw(owner));}
    static void merge(ArtistViewModel vm,MediaEntity input)throws Exception {
        XposedBridge.invoke(ArtistViewModel.class.getDeclaredMethod("mergeFavoriteAttributes",MediaEntity.class),vm,input);
    }
    static Artist retained()throws Exception{Artist owner=artist();merge(vm(owner),incoming(owner));check(origin(owner),"fresh catalog owner retains its identity through the favorite overlay");return owner;}
    static void rejected(Artist owner,String reason)throws Exception{merge(vm(owner),incoming(owner));equal(false,origin(owner),reason);}
    static void tampered(String reason,Consumer<Artist> mutation)throws Exception {
        Artist owner=artist();ArtistViewModel vm=vm(owner);vm.afterAssignment=()->mutation.accept(owner);
        merge(vm,incoming(owner));equal(false,origin(owner),reason);
    }
    static void repository(Artist owner,Artist input)throws Exception {
        merger(owner,input,new LinkedHashSet<>(Arrays.asList(1,2,8)),new LinkedHashSet<>(Arrays.asList(1,2)),null);
    }
    static Object merger(Object owner,Object input,Object strategy,Object sources,Object continuation)throws Exception {
        return XposedBridge.invokeArgs(A8.C.class.getDeclaredMethod("d",MediaEntity.class,MediaEntity.class,Set.class,Set.class,Hg.c.class),
            null,new Object[]{owner,input,strategy,sources,continuation});
    }
    static void assign(Artist owner,LibraryAttributes value)throws Exception {
        XposedBridge.invoke(MediaEntity.class.getDeclaredMethod("setLibraryAttributes",LibraryAttributes.class),owner,value);
    }
    static void unchecked(Throwing action){try{action.run();}catch(Exception failure){throw new RuntimeException(failure);}}
    interface Throwing{void run()throws Exception;}
    static boolean scoped()throws Exception {
        Field field=ContentLanguageArtistOriginHooks.class.getDeclaredField("merging");field.setAccessible(true);
        return ((ThreadLocal<?>)field.get(null)).get()!=null;
    }
    static void repositoryTampered(String reason,Consumer<Artist> mutation)throws Exception {
        Artist owner=artist();owner.onSet=()->mutation.accept(owner);
        repository(owner,incoming(owner));equal(false,origin(owner),reason);
    }
    static List<?> records()throws Exception{Field f=ContentLanguageArtistOriginHooks.class.getDeclaredField("origins");f.setAccessible(true);return (List<?>)f.get(null);}
    static Object recordFor(Artist owner)throws Exception {
        for(Object record:records())for(Class<?> type=record.getClass();type!=Object.class;type=type.getSuperclass())
            for(Field f:type.getDeclaredFields())if(f.getName().equals("owner")){f.setAccessible(true);if(((WeakReference<?>)f.get(record)).get()==owner)return record;}
        throw new AssertionError("owner record missing");
    }
    public static void main(String[] args)throws Exception {
        Artist untouched=artist();equal(false,origin(untouched),"a nullable marker alone creates no new retained-origin grant");
        ContentLanguageArtistOriginHooks.installVerified653(ContentLanguageArtistOriginFixtureTests.class.getClassLoader());
        if(args.length!=0){
            equal(0,XposedBridge.hooks.size(),"an unverified overlay, merger or setter ABI installs no hook");
            merge(vm(untouched),incoming(untouched));equal(false,origin(untouched),"an unverified ABI cannot retain catalog origin");
            check(ContentLanguageTrace.failures>0,"ABI rejection is diagnosed");
            ContentLanguageArtistOriginHooks.installVerified653(ContentLanguageArtistOriginFixtureTests.class.getClassLoader());
            equal(0,XposedBridge.hooks.size(),"failed contract does not partially retry");
            System.out.println(checks+" artist-origin ABI rejection assertions passed; synthetic host");return;
        }
        equal(3,XposedBridge.hooks.size(),"only favorite overlay, exact merger and synchronous setter are hooked");
        ContentLanguageArtistOriginHooks.installVerified653(ContentLanguageArtistOriginFixtureTests.class.getClassLoader());
        equal(3,XposedBridge.hooks.size(),"installation is idempotent");
        Artist owner=artist();ArtistViewModel ownerVm=vm(owner);Artist input=incoming(owner);Attributes attrs=owner.attributes;
        merge(ownerVm,input);
        check(origin(owner),"catalog labels survive added native favorite attributes");
        equal(null,owner.fromLibrary,"the hook never changes the host's nullable source marker");
        check(owner.libraryAttributes==input.libraryAttributes,"the original host mutation is preserved");
        check(owner.attributes==attrs,"the original catalog attributes object remains unchanged");
        equal(1,ownerVm.calls,"the host method executes once");
        equal(false,ContentLanguageArtistOriginHooks.isCatalogOrigin(owner,"999999",raw(owner)),"a caller cannot borrow another catalog ID");
        equal(false,ContentLanguageArtistOriginHooks.isCatalogOrigin(owner,owner.id,new String[]{owner.attributes.name,"Other",""}),"a partial or different original group is rejected");
        check(origin(owner),"an unrelated lookup does not revoke an unchanged valid owner");
        Artist sameId=new Artist(owner.id,owner.attributes.name);sameId.libraryAttributes=owner.libraryAttributes;
        equal(false,origin(sameId),"a second object with identical ID and fields cannot borrow the first object's origin");
        ContentLanguageRuntime.publishCache();check(origin(owner),"cache publication changes display generation without revoking catalog origin");
        Artist secondInput=incoming(owner);merge(ownerVm,secondInput);
        check(origin(owner),"an already valid origin continues through repeated favorite refreshes");
        check(owner.libraryAttributes==secondInput.libraryAttributes,"repeat capture follows only this call's decorator");
        merge(ownerVm,null);equal(false,origin(owner),"clearing library attributes retires the retained overlay proof");
        equal(null,owner.libraryAttributes,"clearing still performs the original host behavior");
        merge(ownerVm,input);check(origin(owner),"a later overlay can preserve the restored undecorated catalog origin again");

        Artist nativeOwner=Artist.fromNative("20001","Native original",41);
        equal(null,nativeOwner.fromLibrary,"the synthetic native constructor reproduces its nullable origin");
        rejected(nativeOwner,"native Artist conversion must not gain catalog origin merely because its flag is null");
        Artist decorated=artist();decorated.libraryAttributes=new LibraryAttributes(0,null);
        rejected(decorated,"even zero-PID existing library attributes are not a new catalog origin");
        Artist marked=artist();marked.fromLibrary=Boolean.TRUE;rejected(marked,"explicit library origin remains protected");
        Artist libraryClass=new LibraryArtist("20002","Library Artist");libraryClass.type="artists";
        rejected(libraryClass,"a LibraryArtist subclass cannot borrow exact Artist authority even with catalog-like fields");
        Artist malformed=artist();malformed.id="i.library";rejected(malformed,"malformed catalog identity is rejected");
        Artist wrongType=artist();wrongType.type="albums";rejected(wrongType,"a different resource type is rejected");
        Artist pidOnly=artist();pidOnly.forcedPid=99L;rejected(pidOnly,"a PID without readable library attributes still blocks first acquisition");
        Artist cloudOnly=artist();cloudOnly.forcedCloud="native-cloud";rejected(cloudOnly,"a cloud alias without readable library attributes blocks first acquisition");
        Artist empty=artist();empty.attributes.name="";rejected(empty,"empty original labels do not establish origin");
        Artist oversized=artist();char[] chars=new char[4097];Arrays.fill(chars,'x');oversized.attributes.name=new String(chars);
        rejected(oversized,"oversized original labels fail closed");
        Artist falseFlag=artist();falseFlag.fromLibrary=Boolean.FALSE;merge(vm(falseFlag),incoming(falseFlag));
        check(origin(falseFlag),"an explicit catalog marker can retain the same original identity");
        equal(Boolean.FALSE,falseFlag.fromLibrary,"explicit false is never rewritten");

        Artist repositoryOwner=artist();Artist repositoryInput=incoming(repositoryOwner);Attributes repositoryAttrs=repositoryOwner.attributes;
        repository(repositoryOwner,repositoryInput);
        check(origin(repositoryOwner),"repository merge preserves the exact undecorated catalog owner before profile binding");
        check(repositoryOwner.attributes==repositoryAttrs,"repository origin retains the same catalog attributes object");
        check(repositoryOwner.libraryAttributes==repositoryInput.libraryAttributes,"repository setter keeps its exact native decorator argument");
        equal(null,repositoryOwner.fromLibrary,"repository preservation never rewrites the host source marker");
        ContentLanguageRuntime.publishCache();check(origin(repositoryOwner),"cache publication cannot erase repository origin");
        repository(repositoryOwner,incoming(repositoryOwner));check(origin(repositoryOwner),"a repeated verified repository overlay can extend an existing token");
        merge(vm(repositoryOwner),incoming(repositoryOwner));check(origin(repositoryOwner),"the later favorite overlay continues the repository origin");
        Artist resumed=artist();A8.ContinuationFixture.resume(resumed,incoming(resumed));
        check(origin(resumed),"exact continuation resume creates a fresh synchronous merger scope");
        Artist bridged=artist();A8.C.reflect=true;try{repository(bridged,incoming(bridged));}finally{A8.C.reflect=false;}
        check(origin(bridged),"reflection bridge frames do not affect the bound merger scope");
        Artist indirect=artist();A8.C.indirect=true;try{repository(indirect,incoming(indirect));}finally{A8.C.indirect=false;}
        check(origin(indirect),"a synchronous helper can only preserve the scope's exact owner and expected decorator");
        Artist unknownBridge=artist();A8.C.unknownBridge=true;try{repository(unknownBridge,incoming(unknownBridge));}finally{A8.C.unknownBridge=false;}
        check(origin(unknownBridge),"an unknown dynamic bridge cannot prevent the exact scoped setter from retaining origin");
        Artist ordinary=artist();XposedBridge.invoke(MediaEntity.class.getDeclaredMethod("setLibraryAttributes",LibraryAttributes.class),ordinary,new LibraryAttributes(7,"ordinary"));
        equal(false,origin(ordinary),"an ordinary setter invocation creates no repository provenance");
        Artist sameRepositoryId=new Artist(repositoryOwner.id,repositoryOwner.attributes.name);sameRepositoryId.libraryAttributes=repositoryOwner.libraryAttributes;
        equal(false,origin(sameRepositoryId),"a repository token never transfers to an equal-ID clone");
        Artist nativeRepository=Artist.fromNative("21001","Native name",71);repository(nativeRepository,incoming(nativeRepository));
        equal(false,origin(nativeRepository),"repository merging cannot manufacture a catalog origin for a native constructor");
        Artist decoratedRepository=artist();decoratedRepository.libraryAttributes=new LibraryAttributes(0,null);repository(decoratedRepository,incoming(decoratedRepository));
        equal(false,origin(decoratedRepository),"repository first acquisition rejects even a zero-PID preexisting decorator");
        Artist markedRepository=artist();markedRepository.fromLibrary=Boolean.TRUE;repository(markedRepository,incoming(markedRepository));
        equal(false,origin(markedRepository),"repository source retention does not override a library marker");
        Artist pidRepository=artist();pidRepository.forcedPid=44L;repository(pidRepository,incoming(pidRepository));
        equal(false,origin(pidRepository),"repository first acquisition rejects an independent PID alias");
        Artist cloudRepository=artist();cloudRepository.forcedCloud="cloud";repository(cloudRepository,incoming(cloudRepository));
        equal(false,origin(cloudRepository),"repository first acquisition rejects an independent cloud alias");
        repositoryTampered("repository raw changes during assignment reject the capture",a->a.attributes.name="Custom during setter");
        repositoryTampered("repository equal-text attribute replacement rejects the capture",a->a.attributes=new Attributes(a.attributes.name));
        repositoryTampered("repository marker changes during assignment reject the capture",a->a.fromLibrary=Boolean.TRUE);
        repositoryTampered("repository resource changes during assignment reject the capture",a->a.id="21002");
        repositoryTampered("repository decorator replacement rejects the exact-argument proof",a->a.libraryAttributes=new LibraryAttributes(9,"other"));
        repositoryTampered("repository epoch changes during assignment reject the capture",a->ContentLanguageRuntime.sourceEpoch++);
        Artist failingRepository=artist();failingRepository.onSet=()->{throw new IllegalStateException("synthetic setter failure");};
        try{repository(failingRepository,incoming(failingRepository));throw new AssertionError("setter exception swallowed");}catch(IllegalStateException expected){checks++;}
        equal(false,origin(failingRepository),"a throwing repository setter cannot retain origin");
        Artist recovered=artist();repository(recovered,incoming(recovered));check(origin(recovered),"a failed setter leaves no scope that prevents later independent success");
        Artist cleared=artist();repository(cleared,incoming(cleared));repository(cleared,null);
        equal(false,origin(cleared),"removing a repository decorator invalidates its prior retained token");
        check(ContentLanguageTrace.values.contains("repository_overlay"),"repository retention has a distinct bounded diagnostic source");
        equal(false,scoped(),"successful repository returns leave no merger scope on the thread");

        Artist wrongTarget=artist(),wrongTargetInput=incoming(wrongTarget),otherTarget=artist();
        A8.C.targetOverride=otherTarget;
        try{repository(wrongTarget,wrongTargetInput);}finally{A8.C.targetOverride=null;}
        equal(false,origin(otherTarget),"a synchronous setter for another target cannot borrow the current merger scope");
        equal(false,origin(wrongTarget),"an untouched target receives no token from a different object's assignment");
        Artist wrongDecorator=artist();A8.C.decoratorOverride=new LibraryAttributes(51,"unrelated");
        try{repository(wrongDecorator,incoming(wrongDecorator));}finally{A8.C.decoratorOverride=null;}
        equal(false,origin(wrongDecorator),"a setter argument different from the captured native decorator cannot acquire origin");
        Artist driftingNativeOwner=artist(),driftingNativeInput=incoming(driftingNativeOwner);
        A8.C.beforeAssignment=()->driftingNativeInput.libraryAttributes=new LibraryAttributes(52,"changed-native");
        repository(driftingNativeOwner,driftingNativeInput);
        equal(false,origin(driftingNativeOwner),"native decorator replacement between merger entry and setter is rejected");
        Artist driftingRaw=artist();A8.C.beforeAssignment=()->driftingRaw.attributes.name="Changed before setter";
        repository(driftingRaw,incoming(driftingRaw));
        equal(false,origin(driftingRaw),"a new original label between merger entry and setter cannot establish a replacement origin");
        Artist driftingAttrs=artist();A8.C.beforeAssignment=()->driftingAttrs.attributes=new Attributes(driftingAttrs.attributes.name);
        repository(driftingAttrs,incoming(driftingAttrs));
        equal(false,origin(driftingAttrs),"equal text on a replaced attributes object cannot bypass the merger entry snapshot");
        Artist driftingMarker=artist();A8.C.beforeAssignment=()->driftingMarker.fromLibrary=Boolean.FALSE;
        repository(driftingMarker,incoming(driftingMarker));
        equal(false,origin(driftingMarker),"nullable marker drift between entry and setter invalidates this scope");
        Artist driftingEpoch=artist();A8.C.beforeAssignment=()->ContentLanguageRuntime.sourceEpoch++;
        repository(driftingEpoch,incoming(driftingEpoch));
        equal(false,origin(driftingEpoch),"source-generation drift between entry and setter invalidates this scope");

        Artist outer=artist(),outerInput=incoming(outer),inner=artist(),innerInput=incoming(inner);
        A8.C.beforeAssignment=()->unchecked(()->{
            repository(inner,innerInput);check(origin(inner),"nested valid merger preserves its own exact owner");
            check(scoped(),"a completed inner merger restores the active outer scope");
        });
        repository(outer,outerInput);check(origin(outer),"the restored outer merger can preserve its own owner");
        equal(false,scoped(),"nested successful calls release all scopes on final return");
        Artist masked=artist(),maskedInput=incoming(masked);
        A8.C.beforeAssignment=()->unchecked(()->{
            A8.C.targetOverride=masked;A8.C.decoratorOverride=maskedInput.libraryAttributes;
            try{merger(null,null,null,null,new Hg.c());}
            finally{A8.C.targetOverride=null;A8.C.decoratorOverride=null;}
            equal(false,origin(masked),"an invalid nested merger masks the outer target and decorator authority");
            masked.libraryAttributes=null;check(scoped(),"an invalid nested return still restores the outer scope");
        });
        repository(masked,maskedInput);check(origin(masked),"an unchanged outer entry remains usable after its invalid nested call exits");
        Artist exceptionalOuter=artist(),exceptionalInput=incoming(exceptionalOuter);
        A8.C.beforeAssignment=()->unchecked(()->{
            A8.C.targetOverride=exceptionalOuter;A8.C.decoratorOverride=exceptionalInput.libraryAttributes;
            A8.C.afterAssignment=()->{throw new IllegalStateException("nested merger failure");};
            try{merger(null,null,null,null,new Hg.c());throw new AssertionError("nested failure lost");}
            catch(IllegalStateException expected){checks++;}
            finally{A8.C.targetOverride=null;A8.C.decoratorOverride=null;}
            equal(false,origin(exceptionalOuter),"a throwing invalid nested merger cannot borrow outer authority");
            exceptionalOuter.libraryAttributes=null;check(scoped(),"exception cleanup restores the caller's scope");
        });
        repository(exceptionalOuter,exceptionalInput);check(origin(exceptionalOuter),"the outer invocation remains independent of a handled nested failure");
        Artist lateFailure=artist();A8.C.afterAssignment=()->{throw new IllegalStateException("after successful setter");};
        try{repository(lateFailure,incoming(lateFailure));throw new AssertionError("late failure lost");}catch(IllegalStateException expected){checks++;}
        equal(false,origin(lateFailure),"a merger exception after the setter revokes its newly published origin");
        equal(false,scoped(),"a throwing merger leaves no thread-local scope");
        Artist lateEdit=artist();A8.C.afterAssignment=()->lateEdit.attributes.name="Changed after setter";
        repository(lateEdit,incoming(lateEdit));equal(false,origin(lateEdit),"merger completion rechecks changes that occur after the setter");

        Artist suspended=artist(),suspendedInput=incoming(suspended);A8.C.suspend=true;
        try{equal(A8.C.Suspended.INSTANCE,merger(suspended,suspendedInput,Collections.singleton(1),Collections.singleton(1),null),"synthetic merger really returns its suspension marker");}
        finally{A8.C.suspend=false;}
        equal(false,scoped(),"a suspended return immediately removes the synchronous scope");
        assign(suspended,suspendedInput.libraryAttributes);equal(false,origin(suspended),"a setter between suspension and resume cannot reuse a prior scope");
        for(int label=1;label<=5;label++){
            Artist resumedOwner=artist(),resumedInput=incoming(resumedOwner);A8.m continuation=new A8.m();
            continuation.a=resumedOwner;continuation.b=resumedInput;continuation.k=label;
            continuation.invokeSuspend(null);
            check(origin(resumedOwner),"audited resume label "+label+" binds a fresh exact owner and native argument");
            equal(false,scoped(),"resume label "+label+" releases its own synchronous scope");
        }
        for(int label:new int[]{0,6}){
            Artist invalidResume=artist(),invalidInput=incoming(invalidResume);A8.m continuation=new A8.m();
            continuation.a=invalidResume;continuation.b=invalidInput;continuation.k=label;continuation.invokeSuspend(null);
            equal(false,origin(invalidResume),"an unverified continuation label cannot supply merger authority");
            equal(false,scoped(),"invalid resume labels still release their masking scope");
        }
        Artist noHighBit=artist(),noHighInput=incoming(noHighBit);A8.m ordinaryContinuation=new A8.m();
        ordinaryContinuation.a=noHighBit;ordinaryContinuation.b=noHighInput;ordinaryContinuation.k=1;
        A8.C.targetOverride=noHighBit;A8.C.decoratorOverride=noHighInput.libraryAttributes;
        try{merger(null,null,null,null,ordinaryContinuation);}finally{A8.C.targetOverride=null;A8.C.decoratorOverride=null;}
        equal(false,origin(noHighBit),"an ordinary continuation without the resume high bit cannot borrow saved owner fields");
        Artist partialResume=artist(),partialInput=incoming(partialResume);A8.m nonNullArgs=new A8.m();
        nonNullArgs.a=partialResume;nonNullArgs.b=partialInput;nonNullArgs.k=Integer.MIN_VALUE|1;
        merger(artist(),null,null,null,nonNullArgs);
        equal(false,origin(partialResume),"resume calls require all four leading arguments to be null");
        Artist unrelatedContinuation=artist(),unrelatedInput=incoming(unrelatedContinuation);
        A8.C.targetOverride=unrelatedContinuation;A8.C.decoratorOverride=unrelatedInput.libraryAttributes;
        try{merger(null,null,null,null,new Hg.c());}finally{A8.C.targetOverride=null;A8.C.decoratorOverride=null;}
        equal(false,origin(unrelatedContinuation),"a different continuation class cannot establish an origin from replacement arguments");
        Artist threadOwner=artist(),threadInput=incoming(threadOwner);
        A8.C.beforeAssignment=()->unchecked(()->{
            Throwable[] failures=new Throwable[1];
            Thread outsider=new Thread(()->{
                try{equal(false,scoped(),"the merger scope is not inherited by another thread");assign(threadOwner,threadInput.libraryAttributes);}
                catch(Throwable failure){failures[0]=failure;}
            });
            outsider.start();outsider.join();if(failures[0]!=null)throw new AssertionError(failures[0]);
            equal(false,origin(threadOwner),"another thread cannot authorize the exact target by reusing its decorator");
            threadOwner.libraryAttributes=null;
        });
        repository(threadOwner,threadInput);check(origin(threadOwner),"the original thread can finish its unchanged own invocation");
        equal(false,scoped(),"all normal, nested, exceptional and resumed scopes have been released");

        tampered("changing the catalog ID during the overlay rejects retention",a->a.id="30001");
        tampered("changing original text during the overlay rejects retention",a->a.attributes.name="Edited during merge");
        tampered("replacing the attributes object rejects retention even if text is equal",a->a.attributes=new Attributes(a.attributes.name));
        tampered("setting a library origin during the overlay rejects retention",a->a.fromLibrary=Boolean.TRUE);
        tampered("a nullable-to-false origin change is not silently combined with this capture",a->a.fromLibrary=Boolean.FALSE);
        tampered("a different library decorator than the argument rejects retention",a->a.libraryAttributes=new LibraryAttributes(77,"other"));
        tampered("a policy or account epoch change cancels the captured authority",a->ContentLanguageRuntime.sourceEpoch++);
        Artist swapped=artist();ArtistViewModel swappedVm=vm(swapped);Artist replacement=new Artist(swapped.id,swapped.attributes.name);
        swappedVm.afterAssignment=()->swappedVm.data=replacement;merge(swappedVm,incoming(swapped));
        equal(false,origin(swapped),"a replaced VM owner cannot retain the abandoned object's capture");
        equal(false,origin(replacement),"a replacement owner with identical fields gains no inherited origin");
        Artist changedInput=artist();ArtistViewModel inputVm=vm(changedInput);Artist changedArgument=incoming(changedInput);
        inputVm.afterAssignment=()->changedArgument.libraryAttributes=new LibraryAttributes(88,"replaced-input");
        merge(inputVm,changedArgument);equal(false,origin(changedInput),"a changed argument decorator cannot complete the capture");

        Artist failed=artist();ArtistViewModel failedVm=vm(failed);
        failedVm.afterAssignment=()->{throw new IllegalStateException("synthetic host failure after mutation");};
        try{merge(failedVm,incoming(failed));throw new AssertionError("host failure swallowed");}catch(IllegalStateException expected){checks++;}
        equal(false,origin(failed),"a throwing host call cannot publish retained origin");
        Artist getterFailure=artist();getterFailure.throwTitle=true;merge(vm(getterFailure),incoming(getterFailure));getterFailure.throwTitle=false;
        equal(false,origin(getterFailure),"failed original reads cannot acquire authority or alter the host call");
        Artist afterReadFailure=retained();afterReadFailure.throwTitle=true;
        equal(false,origin(afterReadFailure),"a later getter failure revokes the retained proof");
        afterReadFailure.throwTitle=false;equal(false,origin(afterReadFailure),"recovering a getter does not resurrect a revoked decorated owner");
        Artist readRace=retained();readRace.onTitle=()->readRace.fromLibrary=Boolean.TRUE;
        equal(false,origin(readRace),"a source marker changed inside the raw read fails the repeated snapshot check");

        Artist edited=retained();String previous=edited.attributes.name;edited.attributes.name="Custom current name";
        equal(false,origin(edited),"edits after publication revoke the original label proof");
        edited.attributes.name=previous;equal(false,origin(edited),"restoring text does not resurrect a withdrawn token");
        Artist differentAttrs=retained();differentAttrs.attributes=new Attributes(differentAttrs.attributes.name);
        equal(false,origin(differentAttrs),"a replacement attributes object cannot borrow a previous token");
        Artist differentDecorator=retained();differentDecorator.libraryAttributes=new LibraryAttributes(81,"unrelated");
        equal(false,origin(differentDecorator),"decorator changes outside the audited overlay revoke origin");
        Artist changedPid=retained();changedPid.libraryAttributes.pid++;
        equal(false,origin(changedPid),"mutating an existing decorator's source identity also revokes origin");
        Artist stale=retained();ContentLanguageRuntime.sourceEpoch++;
        equal(false,origin(stale),"policy/account generation invalidates the old origin");
        merge(vm(stale),incoming(stale));equal(false,origin(stale),"a stale decorated object cannot reacquire origin from a later overlay alone");
        ContentLanguageRuntime.audited=false;Artist unsupported=artist();merge(vm(unsupported),incoming(unsupported));
        ContentLanguageRuntime.audited=true;equal(false,origin(unsupported),"an unsupported host context never acquires authority");

        Artist weak=retained();Object record=recordFor(weak);int weakFields=0;
        for(Class<?> type=record.getClass();type!=Object.class;type=type.getSuperclass())for(Field f:type.getDeclaredFields()){
            f.setAccessible(true);Object value=f.get(record);
            check(value!=weak&&value!=weak.attributes&&value!=weak.libraryAttributes,"retained state never directly owns a host object strongly");
            if(value instanceof WeakReference)weakFields++;
        }
        equal(3,weakFields,"owner, attributes and favorite decorator are all weakly held");
        for(Class<?> type=record.getClass();type!=Object.class;type=type.getSuperclass())for(Field f:type.getDeclaredFields())if(f.getName().equals("owner")){
            f.setAccessible(true);((WeakReference<?>)f.get(record)).clear();
        }
        equal(false,origin(weak),"a collected owner record cannot authorize even a same-ID live object");
        ContentLanguageRuntime.sourceEpoch++;
        Field limitField=ContentLanguageArtistOriginHooks.class.getDeclaredField("LIMIT");limitField.setAccessible(true);int limit=limitField.getInt(null);
        check(limit>0&&limit<=256,"the process registry has a small fixed upper bound");
        List<Artist> owners=new ArrayList<>();
        for(int n=0;n<limit+3;n++){Artist a=artist();owners.add(a);merge(vm(a),incoming(a));}
        check(records().size()<=limit,"favorite refreshes cannot grow the weak registry beyond its bound");
        equal(false,origin(owners.get(0)),"bounded eviction withdraws an old token");
        check(origin(owners.get(owners.size()-1)),"the most recent bounded token remains valid");
        check(ContentLanguageTrace.candidates<=64,"before-state diagnostics retain a fixed process bound");
        check(ContentLanguageTrace.values.contains("EXISTING_LIBRARY_DECORATOR")&&ContentLanguageTrace.values.contains("LIBRARY_ORIGIN"),
            "diagnostics distinguish an existing decorator from an explicit library origin");
        check(ContentLanguageTrace.values.stream().noneMatch(value->value.contains("Original artist")||value.contains("Library raw name")||value.equals(owner.id)),
            "diagnostics contain neither artist labels nor the raw catalog ID");
        equal(0,MediaEntity.nonOriginalReads,"every origin snapshot reads host originals inside withOriginalValues");
        equal(false,ContentLanguageDisplayHooks.originals(),"all original-value scopes are released after success and failure");
        System.out.println(checks+" artist-origin repository/favorite overlays, revocation and weak-lifetime assertions passed; synthetic host only");
    }
}
''',
}

for mode in ("valid", "bad-abi", "bad-merger-abi", "bad-setter-abi", "overloaded-merger", "bad-resume-abi", "bad-resume-label"):
    src = root / mode / "src"
    classes = root / mode / "classes"
    classes.mkdir(parents=True, exist_ok=True)
    files = []
    for name, content in fixtures.items():
        if mode == "bad-abi" and name.endswith("/ArtistViewModel.java"):
            content = content.replace("public void mergeFavoriteAttributes(", "public boolean mergeFavoriteAttributes(")
            content = content.replace("/* FIXTURE_RETURN */", "return true;")
        if mode == "bad-merger-abi" and name == "A8/C.java":
            content = content.replace("final Serializable d(", "final Object d(")
        if mode == "bad-setter-abi" and name.endswith("/MediaEntity.java"):
            content = content.replace("final void setLibraryAttributes(", "void setLibraryAttributes(")
        if mode == "overloaded-merger" and name == "A8/C.java":
            content = content.replace("/* OVERLOAD_FIXTURE */", "public static final Serializable d(MediaEntity value){return value;}")
        if mode == "bad-resume-abi" and name == "A8/m.java":
            content = content.replace("public MediaEntity a,b;", "public Object a;public MediaEntity b;")
        if mode == "bad-resume-label" and name == "A8/m.java":
            content = content.replace("public int k;", "public long k;")
        path = src / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        files.append(str(path))
    subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes), args.implementation, *files], check=True)
    subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageArtistOriginFixtureTests", *([mode] if mode != "valid" else [])], check=True)
