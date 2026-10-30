#!/usr/bin/env python3
"""Production metadata callbacks with synthetic ABI; no Apple code or device runs."""
from pathlib import Path
import argparse
import subprocess
import sys

parser = argparse.ArgumentParser()
parser.add_argument("--build-dir", default="build/content-metadata-fixtures")
args = parser.parse_args()
base = Path(__file__).with_name("test_content_display_fixtures.py").read_text().split("files = []\n", 1)[0]
original_argv = sys.argv
sys.argv = [original_argv[0], "--build-dir", args.build_dir]
namespace = {}
exec(compile(base, "display_fixture_contracts", "exec"), namespace)
sys.argv = original_argv
fixtures = namespace["fixtures"]
fixtures.pop("cn/cxits/amenhancer/ContentLanguageMediaMetadataHooks.java")
fixtures["cn/cxits/amenhancer/ContentLanguageQueueDisplayHooks.java"] = r'''package cn.cxits.amenhancer;final class ContentLanguageQueueDisplayHooks {static boolean visible;static int calls;static boolean posted;static int refreshAttached(){calls++;if(!visible||posted)return 0;posted=true;if(!new android.os.Handler(android.os.Looper.getMainLooper()).post(()->posted=false)){posted=false;return 0;}return 1;}}'''

fixtures["android/os/Bundle.java"] = r'''
package android.os;
import java.util.*;
public class Bundle {
    private final Map<String,Object> values = new HashMap<>();
    public Bundle() { }
    public Bundle(Bundle other) { values.putAll(other.values); }
    public void putString(String key, String value) { values.put(key,value); }
    public void putInt(String key, int value) { values.put(key,value); }
    public void putLong(String key, long value) { values.put(key,value); }
    public String getString(String key) { return (String) values.get(key); }
    public int getInt(String key) { return (Integer) values.getOrDefault(key,0); }
    public long getLong(String key) { return (Long) values.getOrDefault(key,0L); }
    public boolean containsKey(String key) { return values.containsKey(key); }
    public void remove(String key) { values.remove(key); }
}
'''
fixtures["android/os/Handler.java"] = r'''
package android.os;
import java.util.*;
public final class Handler {
    public static boolean accept = true;
    private static final Queue<Runnable> queue = new ArrayDeque<>();
    public Handler(Looper looper) { }
    public boolean post(Runnable runnable) { if(!accept) return false; queue.add(runnable); return true; }
    public static void drain() { while (!queue.isEmpty()) queue.remove().run(); com.apple.android.music.player.Q.runIfEnabled(); }
}
'''
fixtures["de/robv/android/xposed/XposedBridge.java"] = fixtures["de/robv/android/xposed/XposedBridge.java"].replace(
    "    public static Object read(Object owner, String name)", r'''
    public static Object construct(Constructor<?> constructor, Object...args) throws Exception {
        XC_MethodHook hook = hooks.get(constructor);
        XC_MethodHook.MethodHookParam param = new XC_MethodHook.MethodHookParam(); param.args=args;
        try {
            if(hook!=null) hook.beforeHookedMethod(param);
            try { param.thisObject=constructor.newInstance(args); param.result=param.thisObject; }
            catch(InvocationTargetException failure) { param.failure=failure.getCause(); }
            if(hook!=null) hook.afterHookedMethod(param);
            if(param.failure!=null) throw param.failure;
            return param.result;
        } catch(Exception e) { throw e; } catch(Error e) { throw e; } catch(Throwable e) { throw new RuntimeException(e); }
    }
    public static Object read(Object owner, String name)''')
fixtures["de/robv/android/xposed/XC_MethodHook.java"] = fixtures["de/robv/android/xposed/XC_MethodHook.java"].replace("Object result;", "Object result; public boolean returnEarly;").replace("result = value;", "result = value; returnEarly = true;")
fixtures["de/robv/android/xposed/XposedBridge.java"] = fixtures["de/robv/android/xposed/XposedBridge.java"].replace("try { param.result = method.invoke(owner, args); }", "try { if(!param.returnEarly) param.result = method.invoke(owner, args); }")
fixtures["kotlin/coroutines/Continuation.java"] = "package kotlin.coroutines; public interface Continuation { }"
fixtures["kotlin/Unit.java"] = "package kotlin; public final class Unit { public static final Unit INSTANCE = new Unit(); private Unit(){ } }"
fixtures["com/apple/android/music/playback/model/PlayerMediaItem.java"] = r'''
package com.apple.android.music.playback.model;
public interface PlayerMediaItem {
    int getType(); String getTitle(); String getArtistName(); String getAlbumTitle();
    String getSubscriptionStoreId(); long getPersistentId(); String getCloudLibraryUniversalId();
}
'''
fixtures["com/apple/android/music/playback/model/PlayerQueueItem.java"] = r'''
package com.apple.android.music.playback.model;
public interface PlayerQueueItem { PlayerMediaItem getItem(); long getPlaybackQueueId(); }
'''
fixtures["com/apple/android/music/playback/model/StoreMediaItem.java"] = fixtures["com/apple/android/music/playback/model/StoreMediaItem.java"].replace(
    "class StoreMediaItem {", "class StoreMediaItem implements PlayerMediaItem {")
fixtures["com/apple/android/music/playback/model/LibraryMediaItem.java"] = fixtures["com/apple/android/music/playback/model/LibraryMediaItem.java"].replace(
    "class LibraryMediaItem {", "class LibraryMediaItem implements PlayerMediaItem {").replace(
    "    public String getTitle()", r'''
    public int getType() { return ((Song)playbackItem).contentType; }
    public String getSubscriptionStoreId() { return ((BasePlaybackItem)playbackItem).catalog; }
    public long getPersistentId() { return ((BasePlaybackItem)playbackItem).persistent; }
    public String getCloudLibraryUniversalId() { return null; }
    public String getTitle()''')
fixtures["com/apple/android/music/playback/controller/MediaPlayerController.java"] = r'''
package com.apple.android.music.playback.controller;
import com.apple.android.music.playback.model.PlayerQueueItem;
public class MediaPlayerController { public PlayerQueueItem current; public PlayerQueueItem getCurrentItem() { return current; } }
'''
fixtures["v3/v.java"] = r'''
package v3;
import android.os.Bundle;
public final class v {
    public final CharSequence a,b,c,d;
    public final Bundle I;
    public final long duration;
    public final Object art;
    public v(a builder) { a=builder.a; b=builder.b; c=builder.c; d=builder.d; I=builder.I; duration=builder.duration; art=builder.art; }
    public a a() { a out=new a();out.a=a;out.b=b;out.c=c;out.d=d;out.I=I;out.duration=duration;out.art=art;return out; }
    public static class a { public CharSequence a,b,c,d; public Bundle I; public long duration; public Object art; }
}
'''
fixtures["com/apple/android/music/player/O.java"] = "package com.apple.android.music.player; public class O { }"
fixtures["com/apple/android/music/player/P.java"] = r'''
package com.apple.android.music.player;
import android.os.Bundle;
import com.apple.android.music.playback.controller.MediaPlayerController;
import com.apple.android.music.playback.model.*;
import com.apple.android.music.model.*;
import de.robv.android.xposed.XposedBridge;
public class P {
    public static boolean throwNext, mutateNext;
    public static v3.v f(MediaPlayerController controller, PlayerQueueItem queue) throws Exception {
        if(throwNext) { throwNext=false; throw new IllegalStateException("fixture"); }
        if(queue==null) return null;
        PlayerMediaItem item=queue.getItem();
        v3.v.a out=new v3.v.a();
        out.a=(String)XposedBridge.read(item,"getTitle");
        out.b=(String)XposedBridge.read(item,"getArtistName");
        out.c=(String)XposedBridge.read(item,"getAlbumTitle");
        out.d="album-artist-untouched";out.duration=123456;out.art=new Object();out.I=new Bundle();
        out.I.putString("com.apple.android.music.playback.metadata.METADATA_KEY_MEDIA_ID",item.getSubscriptionStoreId());
        out.I.putLong("com.apple.android.music.playback.metadata.PERSISTENT_ID",item.getPersistentId());
        out.I.putInt("com.apple.android.music.playback.metadata.MEDIA_ITEM_TYPE",item.getType());
        out.I.putLong("com.apple.android.music.playback.metadata.ITEM_QUEUE_ID",queue.getPlaybackQueueId());
        out.I.putString("fixture.playback.uri","unchanged://asset");
        if(mutateNext && item instanceof StoreMediaItem) { mutateNext=false;((StoreMediaItem)item).catalog="202"; }
        return new v3.v(out);
    }
    public static PlaybackItem b(v3.v metadata) {
        Song out=new Song();out.title=metadata.a==null?null:metadata.a.toString();
        out.artist=metadata.b==null?null:metadata.b.toString();out.album=metadata.c==null?null:metadata.c.toString();
        out.catalog=metadata.I.getString("com.apple.android.music.playback.metadata.METADATA_KEY_MEDIA_ID");
        out.persistent=metadata.I.getLong("com.apple.android.music.playback.metadata.PERSISTENT_ID");return out;
    }
}
'''
fixtures["com/apple/android/music/player/m0.java"] = r'''
package com.apple.android.music.player;
import com.apple.android.music.playback.controller.MediaPlayerController;
public class m0 { public MediaPlayerController h; public m0(MediaPlayerController controller) { h=controller; } }
'''
fixtures["com/apple/android/music/player/Y0.java"] = "package com.apple.android.music.player; public class Y0 { }"
fixtures["com/apple/android/music/player/Q.java"] = r'''
package com.apple.android.music.player;
import android.os.Handler;
import com.apple.android.music.playback.controller.MediaPlayerController;
import com.apple.android.music.playback.model.PlayerQueueItem;
import de.robv.android.xposed.XposedBridge;
import kotlin.coroutines.Continuation;
public class Q {
    public final m0 a; public final Handler b; public int metadataRequests,publications,coroutineBodies,notificationBodies; public v3.v last,notified; public v3.t j;
    public static boolean autoRun=true,autoNotify=true;
    public static Runnable beforePublish;
    private static final java.util.Queue<g> callbacks=new java.util.ArrayDeque<>();
    private static final java.util.Queue<u> notifications=new java.util.ArrayDeque<>();
    public Q(m0 session, Handler handler) throws Exception {
        a=session; b=handler;
        j=new v3.t("101","unchanged://asset",(v3.v)XposedBridge.invoke(P.class.getMethod("f",MediaPlayerController.class,PlayerQueueItem.class),null,a.h,a.h.current));
    }
    public void onMetadataUpdated(MediaPlayerController controller, PlayerQueueItem current) throws Exception {
        if(controller!=a.h || current!=controller.current) throw new AssertionError("stale controller/item at dispatch");
        metadataRequests++;
        callbacks.add((g)XposedBridge.construct(g.class.getConstructor(PlayerQueueItem.class,Q.class,MediaPlayerController.class,Continuation.class),current,this,controller,null));
    }
    public void F(v3.t item,int mode) throws Exception {
        if(mode==0){last=item.d;j=item;publications++;
            notifications.add((u)XposedBridge.construct(u.class.getConstructor(Q.class,boolean.class,Y0.class,v3.t.class,Continuation.class),this,true,new Y0(),item,null));
        }
    }
    public static void runIfEnabled(){if(autoRun)drainCallbacks();}
    public static void drainCallbacks(){
        try {
            while(!callbacks.isEmpty()) {
                g original=callbacks.remove();
                g copy=(g)XposedBridge.invoke(g.class.getMethod("create",Object.class,Continuation.class),original,null,null);
                XposedBridge.invoke(g.class.getMethod("invokeSuspend",Object.class),copy,kotlin.Unit.INSTANCE);
            }
            if(autoNotify)drainNotifications();
        }catch(Exception e){throw new RuntimeException(e);}
    }
    public static void drainNotifications(){
        try {
            while(!notifications.isEmpty()) {
                u original=notifications.remove();
                u copy=(u)XposedBridge.invoke(u.class.getMethod("create",Object.class,Continuation.class),original,null,null);
                XposedBridge.invoke(u.class.getMethod("invokeSuspend",Object.class),copy,kotlin.Unit.INSTANCE);
            }
        }catch(Exception e){throw new RuntimeException(e);}
    }
    public static final class g implements Continuation {
        private final PlayerQueueItem item; private final Q owner; private final MediaPlayerController controller;
        public g(PlayerQueueItem item,Q owner,MediaPlayerController controller,Continuation continuation){this.item=item;this.owner=owner;this.controller=controller;}
        public Continuation create(Object value,Continuation continuation)throws Exception{
            return (Continuation)XposedBridge.construct(g.class.getConstructor(PlayerQueueItem.class,Q.class,MediaPlayerController.class,Continuation.class),item,owner,controller,continuation);
        }
        public Object invokeSuspend(Object value)throws Exception{
            owner.coroutineBodies++;
            if(owner.j!=null){
                v3.t.b builder=owner.j.a();
                builder.k=(v3.v)XposedBridge.invoke(P.class.getMethod("f",MediaPlayerController.class,PlayerQueueItem.class),null,controller,item);
                if(beforePublish!=null){Runnable action=beforePublish;beforePublish=null;action.run();}
                XposedBridge.invoke(Q.class.getMethod("F",v3.t.class,int.class),owner,builder.a(),0);
            }
            return kotlin.Unit.INSTANCE;
        }
    }
    public static final class u implements Continuation {
        private final Q owner;private final boolean changed;private final Y0 timeline;private final v3.t item;
        public u(Q owner,boolean changed,Y0 timeline,v3.t item,Continuation continuation){this.owner=owner;this.changed=changed;this.timeline=timeline;this.item=item;}
        public Continuation create(Object value,Continuation continuation)throws Exception{
            return (Continuation)XposedBridge.construct(u.class.getConstructor(Q.class,boolean.class,Y0.class,v3.t.class,Continuation.class),owner,changed,timeline,item,continuation);
        }
        public Object invokeSuspend(Object value){owner.notificationBodies++;owner.notified=item.d;return kotlin.Unit.INSTANCE;}
    }
}
'''
runtime=fixtures["cn/cxits/amenhancer/ContentLanguageRuntime.java"]
# This fixture advances epoch during lookup. Keep its accessor tied to that
# same clock; the shared display fixture now uses its own displayGeneration.
generation_accessor = "static long projectionGeneration() { return displayGeneration; }"
assert runtime.count(generation_accessor) == 1, "Shared runtime generation contract changed"
runtime = runtime.replace(generation_accessor, "static long projectionGeneration() { return epoch; }")
runtime = runtime.replace("observeVisible(type,id,source,raw);if(rendered)renderedObservations++;", "observeVisible(type,id,source,raw);if(rendered)renderedObservations++;recordMetadataDemand(type,id,source,raw,rendered);")
start=runtime.index("    // BEGIN_RAW_GROUP_FIXTURE")
end=runtime.index("    // END_RAW_GROUP_FIXTURE")+len("    // END_RAW_GROUP_FIXTURE")
fixtures["cn/cxits/amenhancer/ContentLanguageRuntime.java"] = (runtime[:start]+runtime[end:]).replace(
    "    static boolean selected = true;", r'''
    static boolean selected = true;
    static long epoch;
    static String language="zh";
    static boolean switchInsideLookup;
    static boolean metadataReady=true;static final java.util.List<String> metadataSources=new java.util.ArrayList<>();
    static int metadataDemands;
    static Runnable afterMetadataLookup;
    static void recordMetadataDemand(String type,String id,String source,String[] raw,boolean rendered){
        metadataDemands++;metadataSources.add(source==null?"catalog":source);
        if(raw.length!=3||!type.equals("songs"))throw new AssertionError("invalid metadata demand");
    }

    static String[] metadataLookupResult(String[] value){
        // Deliver cache completion after the snapshot was read, before the caller consumes it.
        if(afterMetadataLookup!=null){Runnable action=afterMetadataLookup;afterMetadataLookup=null;action.run();}
        return value;
    }
    static String[] lookupDisplayFields(String type,String id,String source,String title,String artist,String album) {
        String[] raw={title,artist,album};
        boolean allowed=source==null || source.equals("library:501") || source.equals("cloud:i.101")
            || ContentLanguageMetadataProvenance.matchesSource(source,"library:501") || ContentLanguageMetadataProvenance.matchesSource(source,"cloud:i.101");
        if(!selected || !metadataReady || !id.equals("101") || !allowed || !"original-101:title".equals(title)
                || !"original-101:artist".equals(artist) || !"original-101:album".equals(album)) return metadataLookupResult(raw);
        String[] values={"target-"+language+"-101:title","target-"+language+"-101:artist","target-"+language+"-101:album"};
        if(switchInsideLookup) { switchInsideLookup=false;epoch++; }
        return metadataLookupResult(values);
    }''')
fixtures["androidx/recyclerview/widget/RecyclerView.java"] = r'''
package androidx.recyclerview.widget;
public class RecyclerView { public static class f { public int notifications; public final void l(){ notifications++; } } }
'''
fixtures["androidx/recyclerview/widget/v.java"] = r'''
package androidx.recyclerview.widget;
import java.util.*;
public class v extends RecyclerView.f { public final List<Object> rows=new ArrayList<>(); public final Object A(int index){return rows.get(index);} }
'''
fixtures["a9/a.java"] = "package a9; public final class a extends androidx.recyclerview.widget.v { }"
fixtures["b9/a.java"] = "package b9; public class a { public final int a; public a(int type){a=type;} }"
fixtures["b9/e.java"] = "package b9; public final class e extends a { public final v3.t b; public e(v3.t item,int type){super(type);b=item;} }"
fixtures["v3/t.java"] = r'''
package v3;
public final class t {
    public final String a,uri;public final v d;
    public t(String id,String uri,v metadata){a=id;this.uri=uri;d=metadata;}
    public b a(){b out=new b();out.id=a;out.uri=uri;out.k=d;return out;}
    public static class b {public String id,uri;public v k;public t a(){return new t(id,uri,k);} }
}
'''
fixtures["cn/cxits/amenhancer/ContentLanguageRuntime.java"] = fixtures["cn/cxits/amenhancer/ContentLanguageRuntime.java"].replace("static long projectionGeneration() { return 0; }", "static long projectionGeneration() { return epoch; }").replace("static long projectionGeneration() { return displayGeneration; }", "static long projectionGeneration() { return epoch; }").replace('"library:501".equals(sourceId)', '("library:501".equals(sourceId) || "cloud:i.101".equals(sourceId) || ContentLanguageMetadataProvenance.matchesSource(sourceId,"library:501") || ContentLanguageMetadataProvenance.matchesSource(sourceId,"cloud:i.101"))')
fixtures["cn/cxits/amenhancer/ContentLanguageMetadataFixtureTests.java"] = r'''
package cn.cxits.amenhancer;
import android.os.*;
import com.apple.android.music.model.Song;
import com.apple.android.music.playback.model.*;
import com.apple.android.music.playback.controller.MediaPlayerController;
import com.apple.android.music.player.*;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
public class ContentLanguageMetadataFixtureTests {
    static int checks;
    public static class Queue implements PlayerQueueItem {
        PlayerMediaItem item; long id=71; Queue(PlayerMediaItem item){this.item=item;}
        public PlayerMediaItem getItem(){return item;} public long getPlaybackQueueId(){return id;}
    }
    static void equal(Object expected,Object actual,String label) { checks++; if(!Objects.equals(expected,actual))throw new AssertionError(label+" expected="+expected+" actual="+actual); }
    static v3.v build(MediaPlayerController controller,PlayerQueueItem item) throws Exception {
        return (v3.v)XposedBridge.invoke(P.class.getMethod("f",MediaPlayerController.class,PlayerQueueItem.class),null,controller,item);
    }
    static Song decode(v3.v metadata) throws Exception {return (Song)XposedBridge.invoke(P.class.getMethod("b",v3.v.class),null,metadata);}
    static int dirtyRefresh(Q manager)throws Exception {
        if(manager.j!=null){v3.v.a copy=manager.j.d.a();copy.a="original-101:title";copy.b="original-101:artist";copy.c="original-101:album";
            copy.I=new Bundle(copy.I);copy.I.remove(ContentLanguageMetadataProvenance.EXTRA);
            manager.j=new v3.t(manager.j.a,manager.j.uri,new v3.v(copy));}
        return ContentLanguageMediaMetadataHooks.refresh();
    }
    static void coalescedCacheCompletion() throws Exception {
        ContentLanguageDisplayHooks.install(ContentLanguageMetadataFixtureTests.class.getClassLoader());
        ContentLanguageRuntime.metadataReady=false;
        ContentLanguageMediaMetadataHooks.prepareProvenance(java.nio.file.Files.createTempDirectory("ame-metadata-coalesced-fixture-").toFile());
        StoreMediaItem item=new StoreMediaItem();item.persistent=501;
        Queue queue=new Queue(item);MediaPlayerController controller=new MediaPlayerController();controller.current=queue;
        Q manager=(Q)XposedBridge.construct(Q.class.getConstructor(m0.class,Handler.class),new m0(controller),new Handler(Looper.getMainLooper()));
        equal("original-101:title",manager.j.d.a,"uncached current item starts with raw metadata");
        ContentLanguageRuntime.afterMetadataLookup=()->{
            ContentLanguageRuntime.metadataReady=true;
            for(int i=0;i<4;i++)ContentLanguageMediaMetadataHooks.refresh();
        };
        equal(1,ContentLanguageMediaMetadataHooks.refresh(),"first metadata refresh is posted");
        Handler.drain();
        equal("target-zh-101:title",manager.j.d.a,"cache completion during pending refresh must reach current title");
        equal("target-zh-101:artist",manager.j.d.b,"cache completion reaches current artist");
        equal("target-zh-101:album",manager.j.d.c,"cache completion reaches current album");
        equal(1,manager.metadataRequests,"coalesced completions publish the changed metadata once");
        equal(1,manager.publications,"no stale no-op publication is needed");
        equal("101",manager.j.a,"cache completion retains media identity");
        equal("unchanged://asset",manager.j.uri,"cache completion retains playback URI");
        equal(queue,controller.current,"cache completion retains the exact queue item");
        ContentLanguageMediaMetadataHooks.refresh();Handler.drain();
        equal(1,manager.metadataRequests,"unchanged final fields do not replay metadata callbacks");
        System.out.println(checks+" coalesced cache-completion assertions passed; synthetic only");
    }
    static void provenanceRetry(String mode) throws Exception {
        ContentLanguageDisplayHooks.install(ContentLanguageMetadataFixtureTests.class.getClassLoader());
        StoreMediaItem item=new StoreMediaItem();item.persistent=501;
        Queue queue=new Queue(item);MediaPlayerController controller=new MediaPlayerController();controller.current=queue;
        m0 session=new m0(controller);
        Q manager=(Q)XposedBridge.construct(Q.class.getConstructor(m0.class,Handler.class),session,new Handler(Looper.getMainLooper()));
        equal(item.title,manager.j.d.a,"initial publication retains raw labels while key unavailable");
        java.io.File root=java.nio.file.Files.createTempDirectory("ame-metadata-retry-fixture-").toFile();
        ContentLanguageMediaMetadataHooks.prepareProvenance(root);
        equal(0,manager.metadataRequests,"readiness retry never dispatches on preparation thread");
        if(mode.equals("switch")) controller.current=new Queue(item);
        if(mode.equals("cancel")) {ContentLanguageRuntime.selected=false;ContentLanguageRuntime.epoch++;}
        Q.autoRun=false;
        Handler.drain();
        boolean reject=mode.equals("switch")||mode.equals("cancel");
        equal(reject?0:1,manager.metadataRequests,"retry dispatch requires original controller item and policy");
        if(mode.equals("late-switch")) controller.current=new Queue(item);
        if(mode.equals("late-cancel")) {ContentLanguageRuntime.selected=false;ContentLanguageRuntime.epoch++;}
        Q.drainCallbacks();
        boolean publish=mode.equals("ready");
        equal(publish?1:0,manager.publications,"stale readiness retry never publishes another item or cancelled policy");
        if(publish) {
            equal("target-zh-101:title",manager.last.a,"readiness retry republishes selected title");
            equal("target-zh-101:artist",manager.last.b,"readiness retry republishes selected artist");
            equal("101",manager.j.a,"readiness retry preserves playback identity");
            equal("unchanged://asset",manager.j.uri,"readiness retry preserves playback URI");
        }
        ContentLanguageMediaMetadataHooks.prepareProvenance(root);Handler.drain();Q.drainCallbacks();
        equal(publish?1:0,manager.publications,"repeated ready preparation never repeats retry");
        System.out.println(checks+" provenance readiness retry assertions passed: "+mode+"; synthetic only");
    }
    public static void main(String[] args)throws Exception {
        if(args.length==1 && args[0].equals("coalesced")) {coalescedCacheCompletion();return;}
        if(args.length==2 && args[0].equals("retry")) {provenanceRetry(args[1]);return;}
        if(args.length==3 && args[0].equals("cold")) {
            ContentLanguageDisplayHooks.install(ContentLanguageMetadataFixtureTests.class.getClassLoader());
            ContentLanguageMediaMetadataHooks.prepareProvenance(new java.io.File(args[1]));
            java.util.Properties fields=new java.util.Properties();try(java.io.FileInputStream input=new java.io.FileInputStream(args[2])){fields.load(input);}
            v3.v.a b=new v3.v.a();b.a=fields.getProperty("title");b.b=fields.getProperty("artist");b.c=fields.getProperty("album");b.I=new Bundle();
            b.I.putString(ContentLanguageMetadataProvenance.EXTRA,fields.getProperty("proof"));
            b.I.putString("com.apple.android.music.playback.metadata.METADATA_KEY_MEDIA_ID","101");
            b.I.putLong("com.apple.android.music.playback.metadata.PERSISTENT_ID",0);
            b.I.putInt("com.apple.android.music.playback.metadata.MEDIA_ITEM_TYPE",1);
            b.I.putLong("com.apple.android.music.playback.metadata.ITEM_QUEUE_ID",81);
            Song model=decode(new v3.v(b));
            equal("original-101:title",model.title,"cold metadata callback restores raw title");
            equal("original-101:artist",model.artist,"cold metadata callback restores raw artist");
            equal("original-101:album",model.album,"cold metadata callback restores raw album");
            equal(model.title,XposedBridge.read(model,"getTitle"),"prior process proof cannot authorize current transient PID-less origin");
            return;
        }
        ContentLanguageDisplayHooks.install(ContentLanguageMetadataFixtureTests.class.getClassLoader());
        equal(true,ContentLanguageMediaMetadataHooks.diagnostics().contains("installed=true"),"metadata contract installed");
        StoreMediaItem item=new StoreMediaItem();item.persistent=501;
        Queue queue=new Queue(item);MediaPlayerController controller=new MediaPlayerController();controller.current=queue;
        v3.v unkeyed=build(controller,queue);
        equal(item.title,unkeyed.a,"no safe key means no new metadata projection");
        java.io.File provenanceRoot=java.nio.file.Files.createTempDirectory("ame-metadata-key-fixture-").toFile();
        ContentLanguageMediaMetadataHooks.prepareProvenance(provenanceRoot);
        equal(true,ContentLanguageMetadataProvenance.ready(),"worker key preparation succeeds");
        v3.v projected=build(controller,queue);
        equal("target-zh-101:title",projected.a,"current song title projected");
        equal(false,unkeyed.I.containsKey(ContentLanguageMetadataProvenance.EXTRA),"raw host extras never mutated with provenance");
        equal(true,projected.I.containsKey(ContentLanguageMetadataProvenance.EXTRA),"projected metadata carries authenticated provenance");
        ContentLanguageMetadataProvenance.Data proof=ContentLanguageMetadataProvenance.open(projected.I.getString(ContentLanguageMetadataProvenance.EXTRA));
        equal(true,proof!=null && ContentLanguageMetadataProvenance.matchesSource(proof.source,"library:501"),"provenance binds official raw fields and opaque source");
        equal("target-zh-101:artist",projected.b,"recording artist projected");
        equal("target-zh-101:album",projected.c,"album projected");
        equal("album-artist-untouched",projected.d,"album artist is independent");
        equal(123456L,projected.duration,"duration unchanged");
        equal("unchanged://asset",projected.I.getString("fixture.playback.uri"),"asset URI unchanged");
        equal(71L,projected.I.getLong("com.apple.android.music.playback.metadata.ITEM_QUEUE_ID"),"queue identity unchanged");
        equal(501L,projected.I.getLong("com.apple.android.music.playback.metadata.PERSISTENT_ID"),"persistent identity unchanged");
        equal("101",projected.I.getString("com.apple.android.music.playback.metadata.METADATA_KEY_MEDIA_ID"),"catalog identity unchanged");
        equal(item.title,decode(projected).title,"metadata to host model restores raw baseline");
        v3.v binderCopy=new v3.v(projected.a());
        equal(item.title,decode(binderCopy).title,"restoration works across copied metadata object");
        equal(item.artist,decode(binderCopy).artist,"whole raw field group restored");
        v3.v.a invalid=binderCopy.a();invalid.I=new Bundle(invalid.I);
        String token=invalid.I.getString(ContentLanguageMetadataProvenance.EXTRA);byte[] bytes=java.util.Base64.getUrlDecoder().decode(token);bytes[bytes.length-1]^=1;
        invalid.I.putString(ContentLanguageMetadataProvenance.EXTRA,java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
        equal(projected.a.toString(),decode(new v3.v(invalid)).title,"tampered provenance cannot rewrite host model baseline");
        for(int i=0;i<600;i++){queue.id=1000+i;build(controller,queue);}queue.id=71;
        equal(item.title,decode(binderCopy).title,"old emitted metadata restores after more than former 512-entry history bound");
        v3.v.a changed=binderCopy.a();changed.b="new custom artist";
        equal(projected.a.toString(),decode(new v3.v(changed)).title,"changed group cannot borrow raw provenance");
        changed=binderCopy.a();changed.I=new Bundle(changed.I);changed.I.putLong("com.apple.android.music.playback.metadata.ITEM_QUEUE_ID",72);
        equal(projected.a.toString(),decode(new v3.v(changed)).title,"different queue cannot borrow raw provenance");
        changed=binderCopy.a();changed.I=new Bundle(changed.I);changed.I.putLong("com.apple.android.music.playback.metadata.PERSISTENT_ID",999);
        equal(projected.a.toString(),decode(new v3.v(changed)).title,"different persistent ID cannot borrow raw provenance");
        changed=binderCopy.a();changed.I=new Bundle(changed.I);changed.I.putString("com.apple.android.music.playback.metadata.METADATA_KEY_MEDIA_ID","202");
        equal(projected.a.toString(),decode(new v3.v(changed)).title,"different catalog cannot borrow raw provenance");
        item.title="My custom title";
        equal(item.title,build(controller,queue).a,"custom baseline remains original");
        item.title="original-101:title";item.persistent=999;
        equal(item.title,build(controller,queue).a,"unverified imported alias remains original");
        item.persistent=501;ContentLanguageRuntime.switchInsideLookup=true;
        equal(item.title,build(controller,queue).a,"language switch inside group lookup rejects complete result");
        P.mutateNext=true;
        equal(item.title,build(controller,queue).a,"identity mutation during metadata construction rejects result");
        item.catalog="101";ContentLanguageRuntime.language="ja";ContentLanguageRuntime.epoch++;
        equal("target-ja-101:title",build(controller,queue).a,"next policy replaces display projection");
        equal(item.title,decode(binderCopy).title,"old language metadata still restores raw baseline");
        ContentLanguageRuntime.selected=false;ContentLanguageRuntime.epoch++;
        equal(item.title,build(controller,queue).a,"original display selection restores metadata");
        equal(item.title,decode(binderCopy).title,"restoration does not require active target policy");
        ContentLanguageRuntime.selected=true;P.throwNext=true;
        try {build(controller,queue);throw new AssertionError("expected failure");}catch(IllegalStateException expected){checks++;}
        equal("target-ja-101:title",XposedBridge.read(item,"getTitle"),"host exception unwinds original getter scope");
        AtomicReference<Object> offMain=new AtomicReference<>();
        Thread worker=new Thread(()->{try{offMain.set(build(controller,queue));}catch(Exception e){offMain.set(e);}});
        worker.start();worker.join();
        equal("target-ja-101:title",((v3.v)offMain.get()).a,"explicit metadata boundary projects on worker");
        Thread rawWorker=new Thread(()->{try{offMain.set(XposedBridge.read(item,"getTitle"));}catch(Exception e){offMain.set(e);}});
        rawWorker.start();rawWorker.join();equal(item.title,offMain.get(),"unrelated worker getters stay original");
        m0 session=new m0(controller);
        Q manager=(Q)XposedBridge.construct(Q.class.getConstructor(m0.class,Handler.class),session,new Handler(Looper.getMainLooper()));
        equal(1,dirtyRefresh(manager),"metadata refresh posts to host handler");
        equal(0,manager.metadataRequests,"refresh not run on caller thread");
        equal(0,dirtyRefresh(manager),"refresh coalesces while pending");
        Handler.drain();equal(1,manager.metadataRequests,"host metadata callback executed");
        equal("target-ja-101:title",manager.last.a,"metadata callback publishes current projection");
        MediaPlayerController replacement=new MediaPlayerController();replacement.current=new Queue(item);
        dirtyRefresh(manager);session.h=replacement;
        Handler.drain();equal(2,manager.metadataRequests,"queued refresh re-reads current controller");
        replacement.current=null;dirtyRefresh(manager);Handler.drain();
        equal(2,manager.metadataRequests,"cleared playback does not receive synthetic active metadata");
        Handler.accept=false;equal(0,dirtyRefresh(manager),"rejected post clears coalescing gate");
        Handler.accept=true;replacement.current=queue;equal(1,dirtyRefresh(manager),"subsequent refresh may retry");Handler.drain();
        equal(3,manager.metadataRequests,"retry runs exactly once");
        ContentLanguageQueueDisplayHooks.visible=true;
        a9.a adapter=new a9.a();
        b9.e rawRow=new b9.e(new v3.t("101","immutable://asset",binderCopy),7);adapter.rows.add(rawRow);
        Method getRow=adapter.getClass().getMethod("A",int.class);
        b9.e projectedRow=(b9.e)XposedBridge.invoke(getRow,adapter,0);
        equal("target-ja-101:title",projectedRow.b.d.a,"existing queue row uses current language projection");
        equal("target-zh-101:title",rawRow.b.d.a,"queue source row is not mutated");
        equal("101",projectedRow.b.a,"queue row copy retains media ID");
        equal("immutable://asset",projectedRow.b.uri,"queue row copy retains media URI");
        equal(7,projectedRow.a,"queue row presentation type unchanged");
        equal(rawRow,ContentLanguageDisplayHooks.withOriginalValues(()->XposedBridge.invoke(getRow,adapter,0)),"non-display queue conversion remains original");
        androidx.recyclerview.widget.v unrelated=new androidx.recyclerview.widget.v();unrelated.rows.add(rawRow);
        equal(rawRow,XposedBridge.invoke(getRow,unrelated,0),"unrelated adapters are not projected");
        ContentLanguageRuntime.selected=false;ContentLanguageRuntime.epoch++;
        b9.e restoredRow=(b9.e)XposedBridge.invoke(getRow,adapter,0);
        equal("original-101:title",restoredRow.b.d.a,"restoring original display repairs existing queue row");
        equal("original-101:artist",restoredRow.b.d.b,"queue restore uses complete raw group");
        ContentLanguageRuntime.selected=true;
        equal(2,dirtyRefresh(manager),"metadata plus scoped queue adapter refresh posted");
        equal(0,adapter.notifications,"adapter rebind is deferred outside current binding");
        Handler.drain();equal(0,adapter.notifications,"language activation must never notify the entire queue adapter");
        equal(0,unrelated.notifications,"unrelated adapter not refreshed");
        Handler.accept=false;equal(0,dirtyRefresh(manager),"rejected queue and metadata posts are handled");
        Handler.accept=true;equal(2,dirtyRefresh(manager),"both refresh gates recover after rejected post");Handler.drain();
        equal(0,adapter.notifications,"retry must not notify the entire queue adapter");
        item.persistent=0;item.cloud=null;queue.id=80;
        Song catalogModel=decode(build(controller,queue));
        equal(0L,catalogModel.persistent,"metadata decode retains PID-less catalog identity");
        equal("target-ja-101:title",XposedBridge.read(catalogModel,"getTitle"),"verified metadata origin enables PID-less catalog display model");
        item.cloud="invalid/library/id";
        equal(item.title,build(controller,queue).a,"malformed cloud identity must not silently become an unrestricted catalog projection");
        item.cloud="i.101";queue.id=81;
        v3.v cloudMetadata=build(controller,queue);
        Song cloudModel=decode(cloudMetadata);
        java.util.Properties coldFields=new java.util.Properties();coldFields.setProperty("title",cloudMetadata.a.toString());coldFields.setProperty("artist",cloudMetadata.b.toString());coldFields.setProperty("album",cloudMetadata.c.toString());coldFields.setProperty("proof",cloudMetadata.I.getString(ContentLanguageMetadataProvenance.EXTRA));
        java.io.File coldFile=new java.io.File(provenanceRoot,"synthetic-cold-fixture.properties");try(java.io.FileOutputStream output=new java.io.FileOutputStream(coldFile)){coldFields.store(output,"Synthetic public labels only");}
        Process cold=new ProcessBuilder(new java.io.File(System.getProperty("java.home"),"bin/java").getPath(),"-cp",System.getProperty("java.class.path"),ContentLanguageMetadataFixtureTests.class.getName(),"cold",provenanceRoot.toString(),coldFile.toString()).inheritIO().start();
        equal(0,cold.waitFor(),"real production callback restores signed metadata in separate cold JVM");
        equal("target-ja-101:title",XposedBridge.read(cloudModel,"getTitle"),"cloud origin retained beside transient Song without mutating fields");
        equal("original-101:title",cloudModel.title,"cloud model source field stays raw");
        cloudModel.artist="Custom now-playing artist";
        equal(cloudModel.title,XposedBridge.read(cloudModel,"getTitle"),"PID-less artist-only edit revokes title projection");
        cloudModel.artist="original-101:artist";
        equal(cloudModel.title,XposedBridge.read(cloudModel,"getTitle"),"reverted edit does not resurrect revoked transient provenance");
        cloudModel=decode(cloudMetadata);cloudModel.album="Custom now-playing album";
        equal(cloudModel.title,XposedBridge.read(cloudModel,"getTitle"),"PID-less album-only edit revokes complete provenance group");
        cloudModel=decode(cloudMetadata);
        cloudModel.title="Custom now-playing title";
        equal(cloudModel.title,XposedBridge.read(cloudModel,"getTitle"),"PID-less provenance cannot override newly edited title");
        cloudModel.title="original-101:title";cloudModel.catalog="202";
        equal(cloudModel.title,XposedBridge.read(cloudModel,"getTitle"),"PID-less reused object cannot inherit prior catalog projection");
        cloudModel.catalog="101";ContentLanguageRuntime.epoch++;
        equal(cloudModel.title,XposedBridge.read(cloudModel,"getTitle"),"generation change withdraws prior transient origin");
        Song staleModel=decode(cloudMetadata);
        equal(staleModel.title,XposedBridge.read(staleModel,"getTitle"),"late old-generation metadata cannot grant new origin");
        Song newModel=decode(build(controller,queue));
        equal("target-ja-101:title",XposedBridge.read(newModel,"getTitle"),"new generation authoritative metadata establishes fresh origin");
        newModel.persistent=999;
        equal(newModel.title,XposedBridge.read(newModel,"getTitle"),"reused origin cannot authorize imported persistent source");
        item.persistent=501;item.cloud=null;item.catalog="101";queue.id=71;replacement.current=queue;session.h=replacement;
        Q.autoRun=false;
        int bodies=manager.coroutineBodies,published=manager.publications;
        dirtyRefresh(manager);Handler.drain();
        replacement.current=new Queue(item);Q.drainCallbacks();
        equal(bodies,manager.coroutineBodies,"same-ID replacement object after dispatch withdraws owned refresh");
        equal(published,manager.publications,"stale queued refresh cannot replace current metadata");
        replacement.current=queue;
        dirtyRefresh(manager);Handler.drain();ContentLanguageRuntime.epoch++;Q.drainCallbacks();
        equal(bodies,manager.coroutineBodies,"policy generation change after dispatch cancels only owned refresh");
        dirtyRefresh(manager);Handler.drain();session.h=controller;Q.drainCallbacks();
        equal(bodies,manager.coroutineBodies,"controller replacement after dispatch cancels owned refresh");
        session.h=replacement;replacement.current=queue;
        dirtyRefresh(manager);Handler.drain();
        Q.beforePublish=()->ContentLanguageRuntime.epoch++;Q.drainCallbacks();
        equal(bodies+1,manager.coroutineBodies,"valid owned coroutine enters original body");
        equal(published,manager.publications,"policy switch inside coroutine prevents publication");
        bodies=manager.coroutineBodies;
        dirtyRefresh(manager);Handler.drain();
        Q.beforePublish=()->replacement.current=new Queue(item);Q.drainCallbacks();
        equal(bodies+1,manager.coroutineBodies,"owned refresh reaches activation recheck");
        equal(published,manager.publications,"item replacement during construction prevents publication");
        replacement.current=queue;
        manager.onMetadataUpdated(replacement,queue);replacement.current=new Queue(item);Q.drainCallbacks();
        equal(published+1,manager.publications,"natural host metadata callbacks are never suppressed by module refresh gate");
        replacement.current=queue;Q.autoRun=true;
        dirtyRefresh(manager);Handler.drain();
        equal(published+2,manager.publications,"fresh owned refresh succeeds after stale callback rejection");
        Q.autoRun=false;
        bodies=manager.coroutineBodies;published=manager.publications;
        dirtyRefresh(manager);Handler.drain();
        v3.t savedCurrent=manager.j;
        v3.v.a mismatched=manager.j.d.a();mismatched.I=new Bundle(mismatched.I);
        mismatched.I.putString("com.apple.android.music.playback.metadata.METADATA_KEY_MEDIA_ID","202");
        manager.j=new v3.t("202","different://asset",new v3.v(mismatched));
        Q.drainCallbacks();
        equal(bodies,manager.coroutineBodies,"current controller cannot authorize cloning an old different MediaItem");
        equal(published,manager.publications,"mismatched host metadata is not rewritten to current title");
        equal("different://asset",manager.j.uri,"mismatched host media URI is untouched");
        manager.j=savedCurrent;Q.autoRun=true;Q.autoNotify=false;
        int notified=manager.notificationBodies;
        dirtyRefresh(manager);Handler.drain();ContentLanguageRuntime.epoch++;Q.drainNotifications();
        equal(notified,manager.notificationBodies,"policy switch before second dispatch withdraws module-owned notification");
        dirtyRefresh(manager);Handler.drain();replacement.current=new Queue(item);Q.drainNotifications();
        equal(notified,manager.notificationBodies,"item switch before second dispatch withdraws stale metadata notification");
        replacement.current=queue;
        dirtyRefresh(manager);Handler.drain();
        manager.j=new v3.t(manager.j.a,manager.j.uri,manager.j.d);
        Q.drainNotifications();
        equal(notified,manager.notificationBodies,"new host MediaItem with same IDs cannot receive stale notification");
        manager.onMetadataUpdated(replacement,queue);Q.drainCallbacks();ContentLanguageRuntime.epoch++;Q.drainNotifications();
        equal(notified+1,manager.notificationBodies,"natural host notification coroutine remains unsuppressed");
        dirtyRefresh(manager);Handler.drain();Q.drainNotifications();
        equal(notified+2,manager.notificationBodies,"fresh owned notification succeeds after stale rejection");
        int requested=manager.metadataRequests;
        for(int i=0;i<33;i++){if(i<32)dirtyRefresh(manager);else ContentLanguageMediaMetadataHooks.refresh();Handler.drain();}
        equal(requested+32,manager.metadataRequests,"pending metadata notification slots stay bounded without evicting guards");
        Q.drainNotifications();
        equal(notified+3,manager.notificationBodies,"only final still-current notification survives a held batch");
        dirtyRefresh(manager);Handler.drain();Q.drainNotifications();
        equal(requested+33,manager.metadataRequests,"completed notifications release bounded slots for next refresh");
        Q.autoNotify=true;
        System.out.println(checks+" production metadata callback assertions passed; real Media3/LSPosed/network/offline acceptance NOT tested");
    }
}
'''
root=Path(args.build_dir);src=root/"src";classes=root/"classes";classes.mkdir(parents=True,exist_ok=True)
# Compile the real bounded/privacy-filtered logger instead of a diagnostic stub.
fixtures["cn/cxits/amenhancer/ContentLanguageTrace.java"] = Path("app/src/main/java/cn/cxits/amenhancer/ContentLanguageTrace.java").read_text(encoding="utf-8")

fixtures["cn/cxits/amenhancer/ContentLanguageAutomaticMetadataTests.java"] = Path("tests/ContentLanguageAutomaticMetadataTests.java").read_text()
files=[]
for name,content in fixtures.items():
    path=src/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(content);files.append(str(path))
impl=Path("app/src/main/java/cn/cxits/amenhancer")
subprocess.run(["javac","--release","8","-encoding","UTF-8","-d",str(classes),str(impl/"ContentLanguageDisplayHooks.java"),str(impl/"ContentLanguageMediaMetadataHooks.java"),str(impl/"ContentLanguageMetadataProvenance.java"),*files],check=True)
subprocess.run(["java","-cp",str(classes),"cn.cxits.amenhancer.ContentLanguageAutomaticMetadataTests"],check=True)
subprocess.run(["java","-cp",str(classes),"cn.cxits.amenhancer.ContentLanguageMetadataFixtureTests"],check=True)
for retry_mode in ("ready", "switch", "cancel", "late-switch", "late-cancel"):
    subprocess.run(["java","-cp",str(classes),"cn.cxits.amenhancer.ContentLanguageMetadataFixtureTests","retry",retry_mode],check=True)
subprocess.run(["java","-cp",str(classes),"cn.cxits.amenhancer.ContentLanguageMetadataFixtureTests","coalesced"],check=True)
