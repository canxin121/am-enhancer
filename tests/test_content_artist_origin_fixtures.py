#!/usr/bin/env python3
"""Exercise the real favorite-overlay origin hook against synthetic host objects.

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
        XC_MethodHook hook=hooks.get(method);XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();
        p.thisObject=owner;p.args=new Object[]{argument};
        try {
            if(hook!=null)hook.beforeHookedMethod(p);
            try {method.setAccessible(true);p.result=method.invoke(p.thisObject,p.args);}
            catch(InvocationTargetException failure){p.failure=failure.getCause();}
            if(hook!=null)hook.afterHookedMethod(p);
            if(p.failure!=null)throw p.failure;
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
public class MediaEntity {
    public String id,type;public Attributes attributes;public LibraryAttributes libraryAttributes;
    public Boolean fromLibrary;public boolean throwTitle;public Runnable onTitle;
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
    public void setLibraryAttributes(LibraryAttributes value){libraryAttributes=value;}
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
    static List<?> records()throws Exception{Field f=ContentLanguageArtistOriginHooks.class.getDeclaredField("origins");f.setAccessible(true);return (List<?>)f.get(null);}
    static Object recordFor(Artist owner)throws Exception {
        for(Object record:records())for(Class<?> type=record.getClass();type!=Object.class;type=type.getSuperclass())
            for(Field f:type.getDeclaredFields())if(f.getName().equals("owner")){f.setAccessible(true);if(((WeakReference<?>)f.get(record)).get()==owner)return record;}
        throw new AssertionError("owner record missing");
    }
    public static void main(String[] args)throws Exception {
        Artist untouched=artist();equal(false,origin(untouched),"a nullable marker alone creates no new retained-origin grant");
        ContentLanguageArtistOriginHooks.installVerified653(ContentLanguageArtistOriginFixtureTests.class.getClassLoader());
        if(args.length!=0&&args[0].equals("bad-abi")){
            equal(0,XposedBridge.hooks.size(),"wrong overlay return type is rejected before any hook installs");
            merge(vm(untouched),incoming(untouched));equal(false,origin(untouched),"an unverified ABI cannot retain catalog origin");
            check(ContentLanguageTrace.failures>0,"ABI rejection is diagnosed");
            ContentLanguageArtistOriginHooks.installVerified653(ContentLanguageArtistOriginFixtureTests.class.getClassLoader());
            equal(0,XposedBridge.hooks.size(),"failed contract does not partially retry");
            System.out.println(checks+" artist-origin ABI rejection assertions passed; synthetic host");return;
        }
        equal(1,XposedBridge.hooks.size(),"only the audited favorite-overlay method is hooked");
        ContentLanguageArtistOriginHooks.installVerified653(ContentLanguageArtistOriginFixtureTests.class.getClassLoader());
        equal(1,XposedBridge.hooks.size(),"installation is idempotent");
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
        System.out.println(checks+" artist-origin favorite-overlay, revocation and weak-lifetime assertions passed; synthetic host only");
    }
}
''',
}

for mode in ("valid", "bad-abi"):
    src = root / mode / "src"
    classes = root / mode / "classes"
    classes.mkdir(parents=True, exist_ok=True)
    files = []
    for name, content in fixtures.items():
        if mode == "bad-abi" and name.endswith("/ArtistViewModel.java"):
            content = content.replace("public void mergeFavoriteAttributes(", "public boolean mergeFavoriteAttributes(")
            content = content.replace("/* FIXTURE_RETURN */", "return true;")
        path = src / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        files.append(str(path))
    subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes), args.implementation, *files], check=True)
    subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageArtistOriginFixtureTests", *([mode] if mode == "bad-abi" else [])], check=True)
