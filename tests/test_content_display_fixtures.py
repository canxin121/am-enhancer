#!/usr/bin/env python3
"""Exercise module callbacks against synthetic contracts; never loads Apple code.

This is a JVM adapter regression, NOT proof that LSPosed installed a hook or that a
real Apple Music page consumes these getters. Fixtures remain in ignored build/.
"""
from pathlib import Path
import argparse
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument("--implementation", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageDisplayHooks.java")
parser.add_argument("--build-dir", default="build/content-display-fixtures")
args = parser.parse_args()
root = Path(args.build_dir)
src = root / "src"
classes = root / "classes"
classes.mkdir(parents=True, exist_ok=True)

fixtures = {
"android/os/Looper.java": r'''
package android.os;
public final class Looper {
    private static final Thread mainThread = Thread.currentThread();
    private static final Looper main = new Looper();
    public static Looper getMainLooper() { return main; }
    public static Looper myLooper() { return Thread.currentThread() == mainThread ? main : null; }
}
''',
"android/os/Handler.java": r'''
package android.os;
public final class Handler {
    public Handler(Looper looper) { }
    public boolean post(Runnable runnable) { throw new AssertionError("This fixture must not execute off-main UI work synchronously"); }
}
''',
"de/robv/android/xposed/XC_MethodHook.java": r'''
package de.robv.android.xposed;
public class XC_MethodHook {
    protected void beforeHookedMethod(MethodHookParam param) throws Throwable { }
    protected void afterHookedMethod(MethodHookParam param) throws Throwable { }
    public static final class MethodHookParam {
        public Object thisObject;
        public Object[] args;
        Object result;
        Throwable failure;
        public Object getResult() { return result; }
        public void setResult(Object value) { result = value; }
        public boolean hasThrowable() { return failure != null; }
    }
}
''',
"de/robv/android/xposed/XposedBridge.java": r'''
package de.robv.android.xposed;
import java.lang.reflect.*;
import java.util.*;
public final class XposedBridge {
    public static final Map<Method, XC_MethodHook> hooks = new HashMap<>();
    public static Object hookMethod(Member member, XC_MethodHook hook) {
        if (hooks.put((Method) member, hook) != null) throw new AssertionError("duplicate hook");
        return hook;
    }
    public static Object read(Object owner, String name) throws Exception {
        return invoke(owner.getClass().getMethod(name), owner);
    }
    public static Object invoke(Method method, Object owner, Object... args) throws Exception {
        XC_MethodHook hook = hooks.get(method);
        XC_MethodHook.MethodHookParam param = new XC_MethodHook.MethodHookParam();
        param.thisObject = owner; param.args = args;
        try {
            if (hook != null) hook.beforeHookedMethod(param);
            try { param.result = method.invoke(owner, args); }
            catch (InvocationTargetException failure) { param.failure = failure.getCause(); }
            if (hook != null) hook.afterHookedMethod(param);
            if (param.failure != null) throw param.failure;
            return param.result;
        } catch (Exception failure) { throw failure; }
        catch (Error failure) { throw failure; }
        catch (Throwable failure) { throw new RuntimeException(failure); }
    }
}
''',
"com/apple/android/music/model/PlaybackItem.java": r'''
package com.apple.android.music.model;
public interface PlaybackItem { }
''',
"com/apple/android/music/model/BaseContentItem.java": r'''
package com.apple.android.music.model;
public class BaseContentItem {
    public String title = "original-101:title";
    public int notifications;
    public long persistent = 501;
    public long getPersistentId() { return persistent; }
    public String getTitle() { return title; }
    public void notifyChange() { notifications++; }
}
''',
"com/apple/android/music/model/BasePlaybackItem.java": r'''
package com.apple.android.music.model;
public class BasePlaybackItem extends BaseContentItem implements PlaybackItem {
    public String catalog = "101";
    public String artist = "original-101:artist";
    public String album = "original-101:album";
    public String getSubscriptionStoreId() { return catalog; }
    public String getArtistName() { return artist; }
    public String getCollectionName() { return album; }
    public String getNowPlayingTitle() { return title; }
    public String getNowPlayingSubtitle() { return artist; }
}
''',
"com/apple/android/music/model/Song.java": r'''
package com.apple.android.music.model;
public class Song extends BasePlaybackItem {
    public int contentType = 1;
    public int getContentType() { return contentType; }
}
''',
"com/apple/android/music/playback/model/StoreMediaItem.java": r'''
package com.apple.android.music.playback.model;
public final class StoreMediaItem {
    public String catalog = "101";
    public String title = "original-101:title", artist = "original-101:artist", album = "original-101:album";
    public int type = 1;
    public long persistent;
    public String cloud;
    public String getSubscriptionStoreId() { return catalog; }
    public int getType() { return type; }
    public long getPersistentId() { return persistent; }
    public String getCloudLibraryUniversalId() { return cloud; }
    public String getTitle() { return title; }
    public String getArtistName() { return artist; }
    public String getAlbumTitle() { return album; }
    public boolean inLibrary() { return false; }
}
''',
"com/apple/android/music/playback/model/LibraryMediaItem.java": r'''
package com.apple.android.music.playback.model;
import com.apple.android.music.model.*;
public final class LibraryMediaItem {
    private PlaybackItem playbackItem;
    public LibraryMediaItem(PlaybackItem item) { playbackItem = item; }
    public String getTitle() { return ((BasePlaybackItem) playbackItem).title; }
    public String getArtistName() { return ((BasePlaybackItem) playbackItem).artist; }
    public String getAlbumTitle() { return ((BasePlaybackItem) playbackItem).album; }
}
''',
"com/apple/android/music/playback/model/StoreMediaItemConverter.java": r'''
package com.apple.android.music.playback.model;
import com.apple.android.music.model.*;
import de.robv.android.xposed.XposedBridge;
public final class StoreMediaItemConverter {
    public static StoreMediaItem fromPlaybackItem(PlaybackItem item) throws Exception {
        StoreMediaItem out = new StoreMediaItem();
        out.persistent = ((BasePlaybackItem) item).persistent;
        out.title = (String) XposedBridge.read(item, "getTitle");
        out.artist = (String) XposedBridge.read(item, "getArtistName");
        out.album = (String) XposedBridge.read(item, "getCollectionName");
        return out;
    }
}
''',
"cn/cxits/amenhancer/HostRuntime.java": r'''
package cn.cxits.amenhancer;
final class HostRuntime {
    static void log(String label, String message) { }
}
''',
"cn/cxits/amenhancer/ContentLanguageRuntime.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageRuntime {
    static boolean selected = true;
    static boolean isAuditedHost() { return true; }
    static String lookup(String id, String field, String original) {
        return selected && (id.equals("101") || id.equals("202")) ? "target-" + id + ":" + field : original;
    }
    static String lookupLibrary(String id, String sourceId, String field, String original) {
        boolean authorized = ("101".equals(id) && "library:501".equals(sourceId))
            || ("202".equals(id) && "library:502".equals(sourceId));
        return authorized && ("original-" + id + ":" + field).equals(original) ? lookup(id, field, original) : original;
    }
}
''',
"cn/cxits/amenhancer/ContentLanguageDisplayFixtureTests.java": r'''
package cn.cxits.amenhancer;
import com.apple.android.music.model.*;
import com.apple.android.music.playback.model.*;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
public final class ContentLanguageDisplayFixtureTests {
    static int checks;
    static void equal(Object expected, Object actual, String label) {
        checks++;
        if (!Objects.equals(expected, actual)) throw new AssertionError(label + " expected=" + expected + " actual=" + actual);
    }
    static Object read(Object value, String name) throws Exception { return XposedBridge.read(value, name); }
    public static void main(String[] args) throws Exception {
        ContentLanguageDisplayHooks.install(ContentLanguageDisplayFixtureTests.class.getClassLoader());
        equal(12, XposedBridge.hooks.size(), "11 display reads plus converter scope guard");
        ContentLanguageDisplayHooks.install(ContentLanguageDisplayFixtureTests.class.getClassLoader());
        equal(12, XposedBridge.hooks.size(), "installation idempotence");
        Song song = new Song();
        equal("target-101:title", read(song, "getTitle"), "main thread projection");
        equal("target-101:artist", read(song, "getArtistName"), "artist field");
        equal("target-101:album", read(song, "getCollectionName"), "album field");
        equal("original-101:title", song.title, "source field unchanged");
        song.catalog = "202"; song.persistent = 502; song.title = "original-202:title";
        equal("target-202:title", read(song, "getTitle"), "reused object uses new catalog identity");
        song.title = "My edited title";
        equal("My edited title", read(song, "getTitle"), "custom baseline mismatch preserved");
        song.catalog = "101"; song.persistent = 501; song.title = "original-101:title";
        song.contentType = 36;
        equal(song.title, read(song, "getTitle"), "classical work/movement excluded");
        song.contentType = 1; song.catalog = "i.101";
        equal(song.title, read(song, "getTitle"), "library-only id is not catalog id");
        song.catalog = "000";
        equal(song.title, read(song, "getTitle"), "zero catalog id excluded");
        song.catalog = "101";
        equal("original-101:title", read(new BasePlaybackItem(), "getTitle"), "non-Song model excluded");
        equal("target-101:title", read(new LibraryMediaItem(song), "getTitle"), "library wrapper read");
        song.persistent = 900;
        equal(song.title, read(song, "getTitle"), "matching catalog and original text do not authorize an imported source");
        equal(song.title, read(new LibraryMediaItem(song), "getTitle"), "library wrapper checks its current source alias");
        song.persistent = 0;
        equal(song.title, read(song, "getTitle"), "missing persistent identity is not projected");
        song.persistent = 501;
        AtomicReference<Object> background = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try { background.set(read(song, "getTitle")); }
            catch (Exception failure) { background.set(failure); }
        });
        worker.start(); worker.join();
        equal(song.title, background.get(), "background sync/player reads stay original");
        equal(song.title, ContentLanguageDisplayHooks.withOriginalValues(() -> read(song, "getTitle")), "source scan scope reads original");
        equal(song.title, ContentLanguageDisplayHooks.withOriginalValues(() ->
            ContentLanguageDisplayHooks.withOriginalValues(() -> read(song, "getTitle"))), "nested original scope");
        try { ContentLanguageDisplayHooks.withOriginalValues(() -> { throw new Exception("fixture"); }); }
        catch (Exception expected) { equal("fixture", expected.getMessage(), "scope failure delivered"); }
        equal("target-101:title", read(song, "getTitle"), "scope restores projection after failure");
        Method converter = StoreMediaItemConverter.class.getMethod("fromPlaybackItem", PlaybackItem.class);
        StoreMediaItem converted = (StoreMediaItem) XposedBridge.invoke(converter, null, song);
        equal(song.title, converted.title, "conversion cannot persist projected title");
        equal(song.artist, converted.artist, "conversion cannot persist projected artist");
        equal(song.album, converted.album, "conversion cannot persist projected album");
        try { XposedBridge.invoke(converter, null, (Object) null); }
        catch (NullPointerException expected) { checks++; }
        equal("target-101:title", read(song, "getTitle"), "converter throw unwinds suppression");
        StoreMediaItem store = new StoreMediaItem();
        equal("target-101:title", read(store, "getTitle"), "catalog model projection");
        store.persistent = 900; store.title = "Local custom title";
        equal(store.title, read(store, "getTitle"), "persistent identity guards custom store values");
        store.persistent = 0; store.cloud = "library-identity";
        equal(store.title, read(store, "getTitle"), "cloud library identity guards values despite inLibrary=false");
        store.title = "original-101:title";
        equal(store.title, read(store, "getTitle"), "cloud-only Store object cannot borrow an alias without PID");
        store.persistent = 900;
        equal(store.title, read(store, "getTitle"), "Store import with same catalog and raw text is not authorized");
        store.persistent = 501;
        equal("target-101:title", read(store, "getTitle"), "authorized Store persistent alias is projected");
        store.cloud = null; store.type = 2;
        equal(store.title, read(store, "getTitle"), "non-song store type excluded");
        ContentLanguageRuntime.selected = false;
        equal(song.title, read(song, "getTitle"), "restoring official display uses original field");
        ContentLanguageRuntime.selected = true;
        equal("target-101:title", read(song, "getTitle"), "selection reuses independent projection");
        int requested = ContentLanguageDisplayHooks.refresh();
        equal(true, requested > 0 && song.notifications > 0, "observed DataBinding models notified on main");
        equal(song.title, converted.title, "refresh never mutates host conversion output");
        System.out.println(checks + " synthetic display callback assertions passed; LSPosed/host/UI/offline acceptance NOT tested");
    }
}
''',
}

files = []
for name, content in fixtures.items():
    path = src / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    files.append(str(path))
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes), str(Path(args.implementation)), *files], check=True)
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageDisplayFixtureTests"], check=True)
