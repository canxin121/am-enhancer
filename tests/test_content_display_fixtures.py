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
parser.add_argument("--case", choices=("all", "artist-source", "artist-scope"), default="all")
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
        private final java.util.Map<String,Object> extras = new java.util.HashMap<>();
        public Object getObjectExtra(String key) { return extras.get(key); }
        public void setObjectExtra(String key, Object value) { extras.put(key, value); }
    }
}
''',
"de/robv/android/xposed/XposedBridge.java": r'''
package de.robv.android.xposed;
import java.lang.reflect.*;
import java.util.*;
public final class XposedBridge {
    public static final Map<Member, XC_MethodHook> hooks = new HashMap<>();
    public static Object hookMethod(Member member, XC_MethodHook hook) {
        if (hooks.put(member, hook) != null) throw new AssertionError("duplicate hook");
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
public class BaseContentItem implements CollectionItemView {
    public String title = "original-101:title";
    public int notifications;
    public long persistent = 501;
    public long getPersistentId() { return persistent; }
    public String catalog = "101", artist = "original-101:artist";
    public int contentType;
    public boolean inLibrary;
    public int itemCount;
    public int getItemCount() { return itemCount; }
    public String getId() { return catalog; }
    public String getArtistName() { return artist; }
    public int getContentType() { return contentType; }
    public boolean isInLibrary() { return inLibrary; }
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
    public String subtitle;
    public String getSubTitle() { return subtitle == null ? artist : subtitle; }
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
    static int visibleObservations, renderedObservations, aliasReads;
    static int libraryObservations, renderedLibraryObservations;
    static String lastVisibleSource; static String[] lastVisibleRaw;
    static String artistNativeTitle="original-101:title";
    static boolean catalogArtistAuthorized=true;
    static long lastRepresentativeObservation,lastRepresentativeLookup;
    static boolean representativeAvailable;
    static String lastLibraryType, lastLibrarySource; static String[] lastLibraryRaw;
    static void observeVisibleLibrary(String type,String source,String[] raw,boolean rendered) {
        if(raw==null||raw.length!=3||source==null)throw new AssertionError("missing library observation");
        libraryObservations++;if(rendered)renderedLibraryObservations++;
        lastLibraryType=type;lastLibrarySource=source;lastLibraryRaw=raw.clone();
    }
    static boolean aliasAvailable=true, aliasAmbiguous;
    static long displayGeneration;
    static void observeVisible(String type,String id,String source,String[] raw){visibleObservations++;if(raw==null||raw.length!=3)throw new AssertionError("missing raw observation");lastVisibleSource=source;lastVisibleRaw=raw.clone();}
    static void observeVisible(String type,String id,String source,String[] raw,boolean rendered){observeVisible(type,id,source,raw);if(rendered)renderedObservations++;}
    static void observeVisible(String type,String id,String source,String[] raw,boolean rendered,long representative){
        lastRepresentativeObservation=representative;observeVisible(type,id,source,raw,rendered);
    }
    static void observeVisibleLibrary(String type,String source,String[] raw,boolean rendered,long representative){
        lastRepresentativeObservation=representative;observeVisibleLibrary(type,source,raw,rendered);
    }
    static boolean selected = true;
    static boolean accountKnown = true;
    static int currentPolicy = 1, cachedPolicy = 1;
    static long projectionGeneration() { return displayGeneration; }
    static boolean auditedHost=true;
    static boolean isAuditedHost() { return auditedHost; }
    static String lookupResource(String type, String id, String field, String original) {
        return type.equals("songs") ? lookup(id, field, original)
            : selected && (id.equals("101") || id.equals("pl.101")) ? "target-" + type + "-" + id + ":" + field : original;
    }
    static String lookupLibraryResource(String type, String id, String sourceId, String field, String original) {
        if (type.equals("songs")) return lookupLibrary(id, sourceId, field, original);
        boolean allowed = type.equals("albums") && (sourceId.equals("cloud:i.album") || sourceId.equals("library:601"))
            || type.equals("artists") && (sourceId.equals("cloud:i.artist") || sourceId.equals("library:701") || sourceId.equals("library:-701")
                || catalogArtistAuthorized && sourceId.equals("catalog:artists:101"))
            || type.equals("playlists") && sourceId.equals("cloud:p.followed");
        String expected=type.equals("artists")&&sourceId.startsWith("library:")&&field.equals("title")
            ? artistNativeTitle : "original-"+id+":"+field;
        return allowed && (id.equals("101")||type.equals("playlists")&&id.equals("pl.101")) && expected.equals(original)
            ? lookupResource(type, id, field, original) : original;
    }
    // BEGIN_RAW_GROUP_FIXTURE
    static String[] lookupDisplayFields(String type, String id, String source, String title, String artist, String album) {
        String[] raw={title,artist,album};
        if(!selected || !accountKnown || currentPolicy != cachedPolicy) return raw;
        if(!("original-"+id+":title").equals(title) || !(type.equals("artists") || type.equals("playlists") ? "" : "original-"+id+":artist").equals(artist)
                || !(type.equals("songs") ? "original-"+id+":album" : "").equals(album)) return raw;
        String[] names={"title","artist","album"}, out=new String[3];
        for(int i=0;i<3;i++)out[i]=source==null ? lookupResource(type,id,names[i],raw[i]) : lookupLibraryResource(type,id,source,names[i],raw[i]);
        return out;
    }
    // END_RAW_GROUP_FIXTURE
    // Only the adapter hint is mocked here. Real two-resource source/cache
    // authorization and canonical-first behavior are tested in Runtime.
    static String[] lookupDisplayFields(String type,String id,String source,String title,String artist,String album,long representative) {
        lastRepresentativeLookup=representative;
        String[] normal=lookupDisplayFields(type,id,source,title,artist,album);
        if(!java.util.Arrays.equals(normal,new String[]{title,artist,album}))return normal;
        if(representativeAvailable&&selected&&accountKnown&&currentPolicy==cachedPolicy&&representative==501L
                &&type.equals("albums")&&id.equals("101")&&"library:601".equals(source)
                &&title.equals("representative-track")&&artist.equals("original-101:artist")&&album.isEmpty())
            return new String[]{"target-representative-song:title","target-albums-101:artist",""};
        return normal;
    }
    static String lookupArtistBiography(String id,String source,String title,String artist,String album,String original) {
        String[] names=lookupDisplayFields("artists",id,source,title,artist,album);
        return !java.util.Objects.equals(names[0],title) && "<p>Official original</p>".equals(original) ? "<p>官方介绍</p>" : original;
    }
    static String lookupAlbumEditorial(String id,String source,String title,String artist,String album,String original) { return original; }
    static String lookupPlaylistEditorial(String id,String source,String title,String original) { return original; }
    // Adapter-only stub. Real source-index/persistence/race checks run in Runtime fixtures.
    static String resolveLibraryCatalog(String type,String source,String title,String artist,String album) {
        aliasReads++;
        if(!aliasAvailable || aliasAmbiguous || !selected || !accountKnown || currentPolicy!=cachedPolicy)return "";
        if(type.equals("playlists"))return source.equals("cloud:p.followed")&&title.equals("original-pl.101:title")&&artist.isEmpty()&&album.isEmpty()?"pl.101":"";
        boolean allowed=type.equals("artists") && (source.equals("library:701") || source.equals("library:-701") || source.equals("cloud:i.artist"))
            || type.equals("albums") && (source.equals("library:601") || source.equals("cloud:i.album"))
            || type.equals("songs") && source.equals("library:501");
        if(!allowed || !"original-101:title".equals(title)
            || !(type.equals("artists")?"":"original-101:artist").equals(artist)
            || !(type.equals("songs")?"original-101:album":"").equals(album))return "";
        return "101";
    }
    static String resolveLibraryCatalog(String type,String source,String title,String artist,String album,long representative) {
        String normal=resolveLibraryCatalog(type,source,title,artist,album);
        if(!normal.isEmpty())return normal;
        return aliasAvailable&&!aliasAmbiguous&&representativeAvailable&&selected&&accountKnown&&currentPolicy==cachedPolicy
            &&type.equals("albums")&&"library:601".equals(source)&&representative==501L
            &&title.equals("representative-track")&&artist.equals("original-101:artist")&&album.isEmpty()?"101":"";
    }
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
"cn/cxits/amenhancer/ContentLanguageArtistOriginHooks.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageArtistOriginHooks {
    static Object authorizedOwner;
    static void installVerified653(ClassLoader loader) { }
    static boolean isCatalogOrigin(Object owner,String catalog,String[] raw) {
        return owner==authorizedOwner&&"101".equals(catalog)&&raw!=null&&raw.length==3&&"original-101:title".equals(raw[0]);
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
import com.apple.android.music.mediaapi.models.LibraryAlbum;
import com.apple.android.music.mediaapi.models.LibraryArtist;
import com.apple.android.music.mediaapi.models.internals.*;
public final class ContentLanguageDisplayFixtureTests {
    static int checks;
    static void equal(Object expected, Object actual, String label) {
        checks++;
        if (!Objects.equals(expected, actual)) throw new AssertionError(label + " expected=" + expected + " actual=" + actual);
    }
    static Object read(Object value, String name) throws Exception { return XposedBridge.read(value, name); }

    static void catalogArtistSourceEvidence() throws Exception {
        // A catalog response can carry library membership data whose native
        // title is in a different language. Only its explicit non-library
        // origin may use the separately authorized, complete catalog group.
        String nativeTitle=ContentLanguageRuntime.artistNativeTitle;
        int currentPolicy=ContentLanguageRuntime.currentPolicy;
        try {
            ContentLanguageRuntime.artistNativeTitle="native-library-101:title";
            com.apple.android.music.mediaapi.models.Artist artist=new com.apple.android.music.mediaapi.models.Artist();
            LibraryAttributes membership=new LibraryAttributes();membership.persistentId=701L;
            artist.libraryAttributes=membership;artist.fromLibrary=Boolean.FALSE;
            int libraryObserved=ContentLanguageRuntime.libraryObservations;
            equal("target-artists-101:title",read(artist,"getTitle"),"explicit catalog artist carrying a PID uses independent official catalog proof");
            equal("catalog:artists:101",ContentLanguageRuntime.lastVisibleSource,"catalog observation never grants the attached library alias");
            equal(artist.title,ContentLanguageRuntime.lastVisibleRaw[0],"catalog acquisition retains its actual complete original group");
            equal("",ContentLanguageRuntime.lastVisibleRaw[1],"catalog artist does not borrow a song artist label");
            equal("",ContentLanguageRuntime.lastVisibleRaw[2],"catalog artist does not borrow an album label");
            equal(libraryObserved,ContentLanguageRuntime.libraryObservations,"catalog rendering does not create library-source acquisition");
            equal(membership,artist.libraryAttributes,"catalog projection retains host membership attributes");
            equal(Long.valueOf(701L),artist.getPersistentId(),"catalog projection retains the native PID");
            equal("original-101:title",artist.title,"catalog projection never replaces raw native title");
            ContentLanguageDisplayHooks.HeaderSnapshot header=ContentLanguageDisplayHooks.captureHeaderSnapshot(artist);
            equal("target-artists-101:title",header==null?null:header.title,"artist header consumes the same complete catalog proof");

            artist.fromLibrary=null;
            equal(artist.title,read(artist,"getTitle"),"unknown origin with native membership cannot borrow catalog authority");
            equal("library:701",ContentLanguageRuntime.lastVisibleSource,"unknown origin retains exact native source validation");
            equal(false,ContentLanguageDisplayHooks.isHeaderSnapshotCurrent(header),"origin change withdraws the retained catalog header proof");
            artist.fromLibrary=Boolean.TRUE;
            equal(artist.title,read(artist,"getTitle"),"explicit library artist with different original title remains unchanged");

            ArtistCollectionItem nativeArtist=new ArtistCollectionItem();nativeArtist.catalog="101";nativeArtist.persistent=701L;
            com.apple.android.music.mediaapi.models.Artist converted=new com.apple.android.music.mediaapi.models.Artist(nativeArtist);
            equal(null,converted.fromLibrary,"native artist conversion preserves its unknown origin marker");
            equal(converted.title,read(converted,"getTitle"),"native-converted catalog-shaped Artist cannot bypass native original proof");
            equal("library:701",ContentLanguageRuntime.lastVisibleSource,"native-converted Artist remains in the library source namespace");
            LibraryArtist library=new LibraryArtist();library.id="i.artist";library.fromLibrary=Boolean.FALSE;
            library.libraryAttributes=membership;library.meta=new Meta();library.meta.catalogIds=new String[]{"101"};
            equal(library.title,read(library,"getTitle"),"LibraryArtist class cannot claim catalog-only origin even with a false marker");
            equal("library:701",ContentLanguageRuntime.lastVisibleSource,"LibraryArtist preserves membership proof for its exact catalog association");

            artist.fromLibrary=Boolean.FALSE;artist.title="My artist label";
            equal(artist.title,read(artist,"getTitle"),"explicit catalog origin still rejects a custom title for the same ID");
            artist.title="original-101:title";ContentLanguageRuntime.catalogArtistAuthorized=false;
            equal(artist.title,read(artist,"getTitle"),"catalog ID and marker cannot bypass missing catalog-source authorization");
            ContentLanguageRuntime.catalogArtistAuthorized=true;ContentLanguageRuntime.accountKnown=false;
            equal(artist.title,read(artist,"getTitle"),"catalog source respects current account availability");
            ContentLanguageRuntime.accountKnown=true;ContentLanguageRuntime.currentPolicy++;
            equal(artist.title,read(artist,"getTitle"),"catalog source respects the selected-language cache namespace");
            ContentLanguageRuntime.currentPolicy=currentPolicy;
            artist.id="i.artist";
            equal(artist.title,read(artist,"getTitle"),"false marker cannot turn an invalid own catalog ID into a catalog resource");
            artist.id="101";
            final int[] reads={0};artist.onTitleRead=()->{if(++reads[0]==2){artist.fromLibrary=Boolean.TRUE;artist.onTitleRead=null;}};
            equal(artist.title,read(artist,"getTitle"),"origin changes during the getter invalidate catalog projection");
            artist.fromLibrary=Boolean.FALSE;
            equal("target-artists-101:title",read(artist,"getTitle"),"settled current catalog origin may project again");
            com.apple.android.music.mediaapi.models.Album album=new com.apple.android.music.mediaapi.models.Album();
            album.fromLibrary=Boolean.FALSE;album.persistent=602L;
            equal(album.title,read(album,"getTitle"),"artist-specific origin rule does not relax album membership proof");
        } finally {
            ContentLanguageRuntime.artistNativeTitle=nativeTitle;
            ContentLanguageRuntime.catalogArtistAuthorized=true;
            ContentLanguageRuntime.accountKnown=true;
            ContentLanguageRuntime.currentPolicy=currentPolicy;
        }
    }

    static Object beginCatalogScope(java.util.function.Predicate<Object> guard) throws Exception {
        try { return ContentLanguageDisplayHooks.class.getDeclaredMethod("beginCatalogArtistSource",java.util.function.Predicate.class).invoke(null,guard); }
        catch(NoSuchMethodException oldImplementation) { return null; }
    }
    static void endCatalogScope(Object scope) throws Exception {
        if(scope!=null)ContentLanguageDisplayHooks.class.getDeclaredMethod("endCatalogArtistSource",Object.class).invoke(null,scope);
    }
    static void catalogArtistScopeEvidence() throws Exception {
        String nativeTitle=ContentLanguageRuntime.artistNativeTitle;
        Boolean priorRender=ContentLanguageRenderHooks.active.get();
        com.apple.android.music.mediaapi.models.Artist artist=new com.apple.android.music.mediaapi.models.Artist();
        artist.persistent=701L;
        try {
            ContentLanguageRuntime.artistNativeTitle="native-library-101:title";
            ContentLanguageRenderHooks.active.set(Boolean.TRUE);
            equal(artist.title,read(artist,"getTitle"),"unknown catalog-shaped artist has no unscoped authority");
            Object scope=beginCatalogScope(owner->owner==artist);
            try {
                equal("target-artists-101:title",read(artist,"getTitle"),"audited current search scope projects a null-origin artist without changing the marker");
                equal(null,artist.fromLibrary,"search authority never writes the host origin marker");
                equal("catalog:artists:101",ContentLanguageRuntime.lastVisibleSource,"search scope uses independent catalog-source authorization");
                com.apple.android.music.mediaapi.models.Artist other=new com.apple.android.music.mediaapi.models.Artist();other.persistent=701L;
                equal(other.title,read(other,"getTitle"),"same ID and names cannot borrow another bound object's scope");
                other.fromLibrary=Boolean.FALSE;
                equal(other.title,read(other,"getTitle"),"a nonmember's old explicit catalog marker cannot override the current search frame");
                Object inner=beginCatalogScope(null);
                try { equal(artist.title,read(artist,"getTitle"),"untrusted nested scope masks the outer catalog source"); }
                finally { endCatalogScope(inner); }
                equal("target-artists-101:title",read(artist,"getTitle"),"outer source is restored after a nested scope");
                equal(artist.title,ContentLanguageDisplayHooks.withOriginalValues(()->(String)read(artist,"getTitle")),"source proof never overrides raw conversion reads");
                artist.fromLibrary=Boolean.TRUE;
                equal(artist.title,read(artist,"getTitle"),"a library origin cannot borrow the active search scope");
                artist.fromLibrary=null;
                Attributes original=artist.attributes;artist.attributes=new Attributes();
                equal(artist.title,read(artist,"getTitle"),"replacement attributes invalidate the captured source original");
                artist.attributes=original;
                equal(artist.title,read(artist,"getTitle"),"restoring attributes does not revive an invalidated in-flight scope");
            } finally { endCatalogScope(scope); }
            equal(artist.title,read(artist,"getTitle"),"catalog search authority does not survive the synchronous callback");
            artist.fromLibrary=Boolean.FALSE;
            scope=beginCatalogScope(owner->false);
            try { equal(artist.title,read(artist,"getTitle"),"current library-search authority vetoes a reused explicit false marker"); }
            finally { endCatalogScope(scope); }
            equal("target-artists-101:title",read(artist,"getTitle"),"independent explicit catalog origin still works outside the negative frame");
            artist.fromLibrary=null;ContentLanguageArtistOriginHooks.authorizedOwner=artist;
            scope=beginCatalogScope(owner->false);
            try { equal(artist.title,read(artist,"getTitle"),"negative search context also vetoes an older retained catalog origin"); }
            finally { endCatalogScope(scope); }
            equal("target-artists-101:title",read(artist,"getTitle"),"independent retained origin is not globally revoked by a transient search frame");
            ContentLanguageArtistOriginHooks.authorizedOwner=null;
            scope=beginCatalogScope(owner->owner==artist);
            try {
                equal("target-artists-101:title",read(artist,"getTitle"),"a new audited binding can prove its current raw owner again");
                artist.title="My artist label";
                equal(artist.title,read(artist,"getTitle"),"custom raw title cannot reuse a current artist source snapshot");
                artist.title="original-101:title";
                equal(artist.title,read(artist,"getTitle"),"restored title waits for a new host boundary after raw mutation");
            } finally { endCatalogScope(scope); }
            scope=beginCatalogScope(owner->owner==artist);
            try {
                equal("target-artists-101:title",read(artist,"getTitle"),"fresh settled raw snapshot can project");
                ContentLanguageRuntime.displayGeneration++;
                equal(artist.title,read(artist,"getTitle"),"namespace or display-generation changes invalidate the in-flight source");
            } finally { endCatalogScope(scope); }
            scope=beginCatalogScope(owner->owner==artist);
            try { throw new IllegalStateException("synthetic host bind failure"); }
            catch(IllegalStateException expected) { checks++; }
            finally { endCatalogScope(scope); }
            equal(artist.title,read(artist,"getTitle"),"exception cleanup leaves no source proof for later getters");
        } finally {
            ContentLanguageRuntime.artistNativeTitle=nativeTitle;
            ContentLanguageArtistOriginHooks.authorizedOwner=null;
            if(priorRender==null)ContentLanguageRenderHooks.active.remove();else ContentLanguageRenderHooks.active.set(priorRender);
        }
    }

    static void collectionEvidence() throws Exception {
        LibraryAlbum nativeAlbum = new LibraryAlbum();
        nativeAlbum.id = "i.album";
        AlbumLibraryAttributes attrs = new AlbumLibraryAttributes();
        attrs.storeId = "101"; attrs.persistentId = 601;
        nativeAlbum.libraryAttributes = attrs;
        equal("target-albums-101:title", read(nativeAlbum, "getTitle"), "native album store association resolves without PlayParams or relationship");
        equal("target-albums-101:artist", read(nativeAlbum, "getSubtitle"), "native album artist uses typed album projection");
        equal("i.album", nativeAlbum.getId(), "library identity remains distinct from catalog association");
        equal("101", attrs.storeId, "native store field is never mutated");
        equal(0, nativeAlbum.catalogIdReads, "unsafe host catalogId selector is never invoked");
        attrs.persistentId = 602;
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "store association does not grant an unscanned source alias");
        attrs.persistentId = 601;
        nativeAlbum.attributes.artist = "My edited album artist";
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "native store association still protects edited companion fields");
        nativeAlbum.attributes.artist = "original-101:artist";
        ContentLanguageRuntime.selected = false;
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "native album respects original-display policy");
        ContentLanguageRuntime.selected = true;
        ContentLanguageRuntime.accountKnown = false;
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "native album cannot bypass account snapshot");
        ContentLanguageRuntime.accountKnown = true;
        ContentLanguageRuntime.currentPolicy++;
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "native album cannot borrow a different policy cache generation");
        ContentLanguageRuntime.cachedPolicy = ContentLanguageRuntime.currentPolicy;
        Meta meta = new Meta(); nativeAlbum.meta = meta;
        meta.catalogIds = new String[] {"101"};
        equal("target-albums-101:title", read(nativeAlbum, "getTitle"), "single metadata candidate corroborates native store association");
        meta.catalogIds = new String[] {"101", "202"};
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "multiple release candidates veto a valid native store association");
        meta.catalogIds = new String[] {"101", "101"};
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "duplicate metadata rows do not prove a single candidate");
        meta.catalogIds = new String[] {"202"};
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "metadata and native store disagreement rejected");
        meta.catalogIds = new String[] {null};
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "null metadata candidate rejected");
        meta.catalogIds = new String[] {"i.album"};
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "library-shaped metadata candidate rejected");
        meta.catalogIds = new String[0];
        equal("target-albums-101:title", read(nativeAlbum, "getTitle"), "empty optional metadata does not invent another candidate");
        meta.catalogIds = new String[] {"101"};
        attrs.storeId = "i.album";
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "invalid native store association vetoes metadata fallback");
        attrs.storeId = "000";
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "zero native store association rejected");
        attrs.storeId = "";
        equal("target-albums-101:title", read(nativeAlbum, "getTitle"), "unique metadata mapping may resolve absent native store association");
        attrs.storeId = "101";
        nativeAlbum.attributes.params = new PlayParams(); nativeAlbum.attributes.params.catalogId = "202";
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "PlayParams disagreement with native store rejected");
        nativeAlbum.attributes.params.catalogId = "101";
        equal("target-albums-101:title", read(nativeAlbum, "getTitle"), "three agreeing official identity sources accepted");
        nativeAlbum.attributes.params.catalogId = "i.album";
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "invalid supplied PlayParams cannot be ignored in favor of store association");
        nativeAlbum.attributes.params.catalogId = "101";
        Relationship malformed = new Relationship();
        nativeAlbum.relationships.put("catalog", malformed);
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "present incomplete catalog relationship cannot be ignored");
        com.apple.android.music.mediaapi.models.Album badLinked = new com.apple.android.music.mediaapi.models.Album();
        badLinked.id = "i.album"; malformed.entities = new com.apple.android.music.mediaapi.models.MediaEntity[] {badLinked};
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "invalid catalog relationship id cannot borrow valid native association");
        nativeAlbum.relationships.clear();
        nativeAlbum.libraryAttributes = new LibraryAttributes();
        nativeAlbum.libraryAttributes.persistentId = 601;
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "unexpected native attributes type cannot assert album store association");
        nativeAlbum.libraryAttributes = attrs; nativeAlbum.attributes.params = null; nativeAlbum.meta = null;
        nativeAlbum.onTitleRead = () -> { attrs.storeId = "202"; nativeAlbum.onTitleRead = null; };
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "reused album changing identity during getter cannot inherit prior projection");
        attrs.storeId = "101";
        equal("target-albums-101:title", read(nativeAlbum, "getTitle"), "complete current album identity projects after reuse settles");
        nativeAlbum.meta = meta; attrs.storeId = "";
        nativeAlbum.id = "101"; attrs.persistentId = 0;
        equal(nativeAlbum.title, read(nativeAlbum, "getTitle"), "numeric library id cannot borrow the verified cloud source alias");
        nativeAlbum.id = "i.album"; nativeAlbum.libraryAttributes = null;
        equal("target-albums-101:title", read(nativeAlbum, "getTitle"), "unique cloud album metadata mapping retains cloud source guard");

        LibraryArtist libraryArtist = new LibraryArtist();
        libraryArtist.id = "i.artist"; libraryArtist.meta = new Meta();
        libraryArtist.meta.catalogIds = new String[] {"101"};
        equal("target-artists-101:title", read(libraryArtist, "getTitle"), "unique official library artist metadata stays in artist namespace");
        libraryArtist.meta.catalogIds = new String[] {"101", "202"};
        equal(libraryArtist.title, read(libraryArtist, "getTitle"), "library artist multiple catalog identities rejected");
        libraryArtist.meta.catalogIds = new String[] {"101"};
        libraryArtist.attributes.params = new PlayParams(); libraryArtist.attributes.params.catalogId = "202";
        equal(libraryArtist.title, read(libraryArtist, "getTitle"), "library artist conflicting official association rejected");
        libraryArtist.attributes.params = null; libraryArtist.meta = null; libraryArtist.id = "101";
        equal(libraryArtist.title, read(libraryArtist, "getTitle"), "base catalogId returning library id does not establish an artist association");
        equal(0, nativeAlbum.catalogIdReads, "all collection paths leave host first-candidate selector unused");
    }
    static void trustedSourceEvidence() throws Exception {
        LibraryArtist artist=new LibraryArtist();artist.id="native-library-id";artist.persistent=701L;
        int observed=ContentLanguageRuntime.visibleObservations;
        equal("target-artists-101:title",read(artist,"getTitle"),"missing native artist catalog resolves only already authorized PID");
        equal(observed,ContentLanguageRuntime.visibleObservations,"alias lookup does not enqueue visible acquisition or grant a new source");
        equal("native-library-id",artist.id,"reverse lookup never writes library identity");
        equal(701L,artist.persistent,"reverse lookup never replaces native PID");
        artist.title="My artist tag";
        equal(artist.title,read(artist,"getTitle"),"manual artist title cannot borrow trusted alias");
        artist.title="original-101:title";artist.persistent=702L;
        equal(artist.title,read(artist,"getTitle"),"unscanned native PID remains original");
        artist.persistent=-701L;
        equal("target-artists-101:title",read(artist,"getTitle"),"nonzero signed native PID remains a typed source");
        artist.persistent=701L;ContentLanguageRuntime.aliasAmbiguous=true;
        equal(artist.title,read(artist,"getTitle"),"two authorized candidates cannot be selected by name");
        ContentLanguageRuntime.aliasAmbiguous=false;ContentLanguageRuntime.aliasAvailable=false;
        equal(artist.title,read(artist,"getTitle"),"revoked or missing cached alias cannot project");
        ContentLanguageRuntime.aliasAvailable=true;ContentLanguageRuntime.accountKnown=false;
        equal(artist.title,read(artist,"getTitle"),"missing-catalog fallback respects account availability");
        ContentLanguageRuntime.accountKnown=true;ContentLanguageRuntime.currentPolicy++;
        equal(artist.title,read(artist,"getTitle"),"missing-catalog fallback rejects stale language policy");
        ContentLanguageRuntime.cachedPolicy=ContentLanguageRuntime.currentPolicy;
        artist.meta=new Meta();artist.meta.catalogIds=new String[]{"202"};
        int aliases=ContentLanguageRuntime.aliasReads;
        equal(artist.title,read(artist,"getTitle"),"explicit valid catalog has priority over a different cached catalog");
        equal(aliases,ContentLanguageRuntime.aliasReads,"explicit association never enters reverse lookup");
        for(String[] ids:new String[][]{new String[]{"0"},new String[]{"i.artist"},new String[]{"101","202"},new String[]{null}}){
            artist.meta.catalogIds=ids;aliases=ContentLanguageRuntime.aliasReads;
            equal(artist.title,read(artist,"getTitle"),"malformed or ambiguous metadata cannot fall back to PID");
            equal(aliases,ContentLanguageRuntime.aliasReads,"invalid supplied metadata is rejected before alias read");
        }
        artist.meta=null;artist.attributes.params=new PlayParams();artist.attributes.params.catalogId="i.invalid";
        aliases=ContentLanguageRuntime.aliasReads;
        equal(artist.title,read(artist,"getTitle"),"invalid supplied PlayParams cannot fall back to PID");
        equal(aliases,ContentLanguageRuntime.aliasReads,"invalid PlayParams prevents reverse lookup");
        artist.attributes.params=null;artist.relationships.put("catalog",null);aliases=ContentLanguageRuntime.aliasReads;
        equal(artist.title,read(artist,"getTitle"),"present null catalog relationship is not missing evidence");
        equal(aliases,ContentLanguageRuntime.aliasReads,"null supplied relationship prevents reverse lookup");
        Relationship rel=new Relationship();rel.entities=new com.apple.android.music.mediaapi.models.MediaEntity[0];artist.relationships.put("catalog",rel);
        equal(artist.title,read(artist,"getTitle"),"empty supplied relationship cannot borrow an alias");
        artist.relationships.clear();
        artist.onTitleRead=()->{artist.persistent=702L;artist.onTitleRead=null;};
        equal(artist.title,read(artist,"getTitle"),"PID reused during getter cannot inherit previous artist projection");
        artist.persistent=701L;
        int[] titleReads={0};
        artist.onTitleRead=()->{if(++titleReads[0]==2){ContentLanguageRuntime.displayGeneration++;artist.onTitleRead=null;}};
        equal(artist.title,read(artist,"getTitle"),"display generation change around getter withdraws resolved identity");
        equal("target-artists-101:title",read(artist,"getTitle"),"settled current artist identity can project again");

        ArtistCollectionItem collection=new ArtistCollectionItem();collection.catalog=null;collection.persistent=701L;collection.inLibrary=true;
        equal("target-artists-101:title",read(collection,"getTitle"),"native ArtistCollectionItem with missing catalog uses title-only artist baseline");
        collection.catalog="i.artist";aliases=ContentLanguageRuntime.aliasReads;
        equal(collection.title,read(collection,"getTitle"),"supplied invalid collection catalog cannot be treated as absent");
        equal(aliases,ContentLanguageRuntime.aliasReads,"invalid collection identity prevents alias read");
        collection.catalog="0";
        equal(collection.title,read(collection,"getTitle"),"unverified zero sentinel is rejected");
        collection.catalog="";collection.persistent=0;collection.cloud="i.artist";
        equal("target-artists-101:title",read(collection,"getTitle"),"verified cloud alias can resolve absent collection catalog");
        collection.cloud="unscanned";
        equal(collection.title,read(collection,"getTitle"),"new display object cannot grant a cloud alias");

        LibraryAlbum album=new LibraryAlbum();album.id="i.album";AlbumLibraryAttributes attrs=new AlbumLibraryAttributes();
        attrs.persistentId=601;album.libraryAttributes=attrs;
        equal("target-albums-101:title",read(album,"getTitle"),"native album without storeId uses authorized typed PID");
        album.attributes.artist="My album artist";
        equal(album.title,read(album,"getTitle"),"album companion edit vetoes entire reverse-lookup group");
        album.attributes.artist="original-101:artist";attrs.storeId="0";aliases=ContentLanguageRuntime.aliasReads;
        equal(album.title,read(album,"getTitle"),"invalid nonempty album storeId cannot borrow cached PID");
        equal(aliases,ContentLanguageRuntime.aliasReads,"invalid album storeId rejects before alias read");
        AlbumCollectionItem albumCollection=new AlbumCollectionItem();albumCollection.catalog="";albumCollection.persistent=601;
        equal("target-albums-101:title",read(albumCollection,"getTitle"),"missing collection catalog keeps album namespace");
        equal("target-albums-101:artist",read(albumCollection,"getArtistName"),"album artist projection uses its complete album baseline");
        Song song=new Song();song.catalog=null;
        equal("target-101:title",read(song,"getTitle"),"existing authorized song PID may resolve truly absent catalog");
        song.catalog="bad-catalog";aliases=ContentLanguageRuntime.aliasReads;
        equal(song.title,read(song,"getTitle"),"invalid explicit song identity cannot use reverse lookup");
        equal(aliases,ContentLanguageRuntime.aliasReads,"invalid song identity rejects before alias read");
    }

    static void renderedOwnerEvidence() throws Exception {
        ContentLanguageRenderHooks.active.set(Boolean.TRUE);
        try {
            LibraryAlbum album=new LibraryAlbum();album.id="i.album";
            AlbumLibraryAttributes library=new AlbumLibraryAttributes();library.persistentId=601;library.storeId="101";album.libraryAttributes=library;
            Attributes attrs=album.attributes;
            Object proof=ContentLanguageDisplayHooks.captureRenderedIdentity(album,attrs);
            final Object initialProof=proof;
            equal(true,proof!=null,"production renderer proof captures full current resource identity");
            equal(true,ContentLanguageDisplayHooks.sameRenderedIdentity(proof,ContentLanguageDisplayHooks.captureRenderedIdentity(album,attrs)),"stable registration retains the same owner, attribute object and resource Key");
            equal("target-albums-101:title",ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,proof,"title",album.title),"owned album attributes use production full-group projection");
            equal(album.title,ContentLanguageDisplayHooks.projectRenderedAttribute(album,new Attributes(),proof,"title",album.title),"proof cannot authorize a different attribute object");
            album.attributes=new Attributes();
            equal(album.title,ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,proof,"title",album.title),"detached old attributes cannot borrow current owner's matching labels");
            album.attributes=attrs;library.storeId="202";
            equal(album.title,ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,proof,"title",album.title),"same entity and same attributes cannot reuse an earlier catalog proof");
            library.storeId="101";library.persistentId=602;
            equal(album.title,ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,proof,"title",album.title),"native PID reuse invalidates the registered source identity");
            library.persistentId=601;attrs.artist="Edited album artist";
            equal(album.title,ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,proof,"title",album.title),"original companion change rejects the captured renderer group");
            Object editedProof=ContentLanguageDisplayHooks.captureRenderedIdentity(album,attrs);
            equal(album.title,ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,editedProof,"title",album.title),"recapturing a proof cannot authorize manual tags against persistent baseline");
            attrs.artist="original-101:artist";
            equal(null,ContentLanguageDisplayHooks.withOriginalValues(()->ContentLanguageDisplayHooks.captureRenderedIdentity(album,attrs)),"original-value scope cannot grant renderer proof");
            equal(album.title,ContentLanguageDisplayHooks.withOriginalValues(()->ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,initialProof,"title",album.title)),"original-value scope overrides valid render proof");
            LibraryAlbum other=new LibraryAlbum();other.id="i.album";other.libraryAttributes=library;other.attributes=attrs;
            equal(false,ContentLanguageDisplayHooks.sameRenderedIdentity(proof,ContentLanguageDisplayHooks.captureRenderedIdentity(other,attrs)),"different owner objects sharing the same attributes are never one registration");
            int[] reads={0};
            album.onTitleRead=()->{if(++reads[0]==2){ContentLanguageRuntime.displayGeneration++;album.onTitleRead=null;}};
            equal(album.title,ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,proof,"title",album.title),"final generation check rejects a switch during post-lookup identity read");
            equal(album.title,ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,proof,"title",album.title),"expired renderer proof cannot be reused in the next display generation");
            proof=ContentLanguageDisplayHooks.captureRenderedIdentity(album,attrs);
            equal("target-albums-101:title",ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,proof,"title",album.title),"fresh matching renderer proof restores current projection");
            LibraryArtist artist=new LibraryArtist();artist.persistent=701L;artist.id="native-library-id";
            Object artistProof=ContentLanguageDisplayHooks.captureRenderedIdentity(artist,artist.attributes);int observed=ContentLanguageRuntime.visibleObservations;
            equal("target-artists-101:title",ContentLanguageDisplayHooks.projectRenderedAttribute(artist,artist.attributes,artistProof,"title",artist.title),"renderer can consume a uniquely authorized missing-catalog artist alias");
            equal(observed,ContentLanguageRuntime.visibleObservations,"trusted alias renderer path never schedules acquisition");
            equal("<p>官方介绍</p>",ContentLanguageDisplayHooks.projectRenderedAttribute(artist,artist.attributes,artistProof,"biography","<p>Official original</p>"),"artist biography uses owned attributes and preserves markup");
            equal("Manual bio",ContentLanguageDisplayHooks.projectRenderedAttribute(artist,artist.attributes,artistProof,"biography","Manual bio"),"name proof does not authorize arbitrary biography");
            equal("<p>Official original</p>",ContentLanguageDisplayHooks.projectRenderedAttribute(album,album.attributes,proof,"biography","<p>Official original</p>"),"album cannot borrow artist biography projection");
            ContentLanguageRuntime.aliasAvailable=false;
            equal(artist.title,ContentLanguageDisplayHooks.projectRenderedAttribute(artist,artist.attributes,artistProof,"title",artist.title),"alias revocation invalidates renderer proof within the same display generation");
            ContentLanguageRuntime.aliasAvailable=true;
            ContentLanguageRenderHooks.active.set(Boolean.FALSE);
            equal(album.title,ContentLanguageDisplayHooks.projectRenderedAttribute(album,attrs,proof,"title",album.title),"inactive render scope never applies a retained proof");
        } finally { ContentLanguageRuntime.aliasAvailable=true;ContentLanguageRenderHooks.active.remove(); }
    }

    static void renderedAdmissionEvidence() throws Exception {
        com.apple.android.music.mediaapi.models.Song row=new com.apple.android.music.mediaapi.models.Song();
        int prior=ContentLanguageRuntime.renderedObservations;
        read(row,"getTitle");
        equal(prior,ContentLanguageRuntime.renderedObservations,"generic main-thread model getter is not current-page admission evidence");
        ContentLanguageRenderHooks.active.set(Boolean.TRUE);
        try{read(row,"getTitle");}
        finally{ContentLanguageRenderHooks.active.remove();}
        equal(true,ContentLanguageRuntime.renderedObservations>prior,"audited render-scoped getter receives current-page admission");
        prior=ContentLanguageRuntime.renderedObservations;
        com.apple.android.music.mediaapi.models.Artist artist=new com.apple.android.music.mediaapi.models.Artist();
        ContentLanguageDisplayHooks.captureHeaderSnapshot(artist);
        equal(true,ContentLanguageRuntime.renderedObservations>prior,"exact header binding receives render priority without granting a source alias");
        prior=ContentLanguageRuntime.renderedObservations;
        ContentLanguageRenderHooks.active.set(Boolean.TRUE);
        try{ContentLanguageDisplayHooks.withOriginalValues(()->read(row,"getTitle"));}
        finally{ContentLanguageRenderHooks.active.remove();}
        equal(prior,ContentLanguageRuntime.renderedObservations,"raw conversion remains excluded even inside an audited render scope");
    }
    static void playlistSourceEvidence() throws Exception {
        com.apple.android.music.mediaapi.models.LibraryPlaylist row=new com.apple.android.music.mediaapi.models.LibraryPlaylist();
        PlaylistLibraryAttributes nativeData=new PlaylistLibraryAttributes();nativeData.persistentId=808L;nativeData.globalId="pl.101";
        row.libraryAttributes=nativeData;row.id="pl.101";row.type="playlists";row.cloud="p.followed";
        row.title="original-pl.101:title";row.attributes.artist="Curator is not a song artist";
        equal("target-playlists-pl.101:title",read(row,"getTitle"),"actual native-converted LibraryPlaylist type resolves the exact official cloud source");
        ContentLanguageDisplayHooks.VisibleSnapshot snapshot=ContentLanguageDisplayHooks.captureVisibleSnapshot(row);
        equal("",snapshot.originalArtist,"playlist provenance has a title-only group");
        equal("Curator is not a song artist",row.attributes.artist,"playlist projection never modifies curator or host attributes");
        ContentLanguageDisplayHooks.HeaderSnapshot header=ContentLanguageDisplayHooks.captureHeaderSnapshot(row);
        equal("target-playlists-pl.101:title",header.title,"exact playlist header supports the same title-only source proof");
        equal("",header.originalArtist,"header provenance never borrows the curator field");
        ContentLanguageRuntime.selected=false;
        equal(false,ContentLanguageDisplayHooks.isHeaderSnapshotCurrent(header),"same-epoch policy withdrawal rejects an old playlist header projection");
        ContentLanguageRuntime.selected=true;
        row.type="library-playlists";
        equal("target-playlists-pl.101:title",read(row,"getTitle"),"cloud-created LibraryPlaylist remains supported");
        row.id="pl.bad/invalid";
        equal(row.title,read(row,"getTitle"),"malformed supplied catalog ID cannot fall back to a native globalId");
        row.id="pl.101";
        nativeData.globalId="pl.other";
        equal(row.title,read(row,"getTitle"),"conflicting native globalId rejects the displayed playlist association");
        equal(false,ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(snapshot),"native catalog mutation revokes an existing row snapshot");
        nativeData.globalId="pl.101";row.legacyCloud="p.other";
        equal(row.title,read(row,"getTitle"),"conflicting universal and legacy cloud identities are not combined");
        row.legacyCloud="12345";
        equal("target-playlists-pl.101:title",read(row,"getTitle"),"numeric legacy cloud field is not mistaken for a cloud playlist ID");
        row.attributes.params=new PlayParams();row.attributes.params.catalogId="pl.other";
        equal(row.title,read(row,"getTitle"),"catalog parameter disagreement rejects the playlist");
        row.attributes.params=null;row.cloud=null;row.legacyCloud=null;
        equal(row.title,read(row,"getTitle"),"native PID and globalId alone grant no followed-playlist source");
        row.id="p.followed";row.cloud="p.followed";
        equal("target-playlists-pl.101:title",read(row,"getTitle"),"library p ID stays distinct from native global catalog ID");
        row.id="pl.101";row.cloud="invalid/cloud";
        equal(row.title,read(row,"getTitle"),"malformed universal cloud evidence cannot fall back to catalog-only display");
        row.cloud="p.personal";row.title="My playlist";
        equal(row.title,read(row,"getTitle"),"an unproved personal playlist keeps its own name");
        com.apple.android.music.mediaapi.models.Playlist concrete=new com.apple.android.music.mediaapi.models.Playlist();
        concrete.id="pl.101";concrete.title="original-pl.101:title";concrete.libraryAttributes=nativeData;concrete.cloud="p.followed";
        equal("target-playlists-pl.101:title",read(concrete,"getTitle"),"native Playlist constructor uses the same independently verified cloud association");
        com.apple.android.music.mediaapi.models.LibraryPlaylist cold=new com.apple.android.music.mediaapi.models.LibraryPlaylist();
        cold.id="p.followed";cold.title="original-pl.101:title";
        ContentLanguageRuntime.aliasAvailable=false;
        try {
            int queued=ContentLanguageRuntime.renderedLibraryObservations;
            ContentLanguageDisplayHooks.VisibleSnapshot pending=ContentLanguageDisplayHooks.captureVisibleSnapshot(cold);
            equal(cold.title,pending.title,"cold cloud-only playlist retains original before worker proof");
            equal(true,ContentLanguageRuntime.renderedLibraryObservations>queued,"cold visible cloud playlist is scheduled without a manual rebuild");
            equal("cloud:p.followed",ContentLanguageRuntime.lastLibrarySource,"playlist scheduling uses cloud identity instead of a guessed native PID");
            equal("",ContentLanguageRuntime.lastLibraryRaw[1],"worker receives no fabricated playlist song-artist field");
            queued=ContentLanguageRuntime.renderedLibraryObservations;
            equal(cold.title,ContentLanguageDisplayHooks.captureHeaderSnapshot(cold).title,"cold playlist header retains the original while proving the source");
            equal(true,ContentLanguageRuntime.renderedLibraryObservations>queued,"opening a cold exact playlist header receives render priority without a list warmup");
        } finally {ContentLanguageRuntime.aliasAvailable=true;}
        equal("target-playlists-pl.101:title",ContentLanguageDisplayHooks.captureVisibleSnapshot(cold).title,"verified catalog proof can refresh the retained cold playlist row");
    }
    static void visibleBindingEvidence() throws Exception {
        com.apple.android.music.mediaapi.models.LibrarySong row=new com.apple.android.music.mediaapi.models.LibrarySong();
        row.persistent=501L;row.attributes.params=new PlayParams();row.attributes.params.catalogId="101";
        int observed=ContentLanguageRuntime.renderedObservations;
        ContentLanguageDisplayHooks.VisibleSnapshot first=ContentLanguageDisplayHooks.captureVisibleSnapshot(row);
        equal(true,first!=null,"visible library song has an exact current owner snapshot");
        equal("target-101:title",first.title,"visible song reads cached title without replaying a host bind");
        equal("target-101:artist",first.artist,"visible song independently reads cached artist");
        equal("original-101:album",first.originalAlbum,"visible song validates its complete album companion");
        equal(true,ContentLanguageRuntime.renderedObservations>observed,"actual bound row promotes acquisition over generic getters");
        equal(false,ContentLanguageRenderHooks.isScoped(),"visible snapshot releases its owned render scope");
        equal(true,ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(first),"stable snapshot may be published to its own row");
        int priorPolicy=ContentLanguageRuntime.currentPolicy;
        ContentLanguageRuntime.currentPolicy++;
        equal(false,ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(first),"same-language cache withdrawal invalidates explicit-catalog snapshot without an epoch change");
        ContentLanguageDisplayHooks.VisibleSnapshot withdrawn=ContentLanguageDisplayHooks.captureVisibleSnapshot(row);
        equal(row.title,withdrawn.title,"withdrawn cache restores the current original title");
        equal(true,ContentLanguageDisplayHooks.sameVisibleOwner(first,withdrawn),"cache withdrawal may restore only the same bound original owner");
        ContentLanguageRuntime.currentPolicy=priorPolicy;
        Attributes original=row.attributes;row.attributes=new Attributes();row.attributes.params=original.params;
        equal(false,ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(first),"attribute object replacement invalidates an old row snapshot");
        equal(false,ContentLanguageDisplayHooks.sameVisibleOwner(first,ContentLanguageDisplayHooks.captureVisibleSnapshot(row)),"replacement attributes do not inherit ownership despite identical text");
        row.attributes=original;row.attributes.album="Hand-edited album";
        ContentLanguageDisplayHooks.VisibleSnapshot edited=ContentLanguageDisplayHooks.captureVisibleSnapshot(row);
        equal(row.title,edited.title,"album companion edits preserve every displayed song name");
        equal(false,ContentLanguageDisplayHooks.sameVisibleOwner(first,edited),"edited original group cannot restore an older binding");
        row.attributes.album="original-101:album";row.persistent=900L;
        equal(row.title,ContentLanguageDisplayHooks.captureVisibleSnapshot(row).title,"matching catalog does not grant an imported library source");
        row.persistent=501L;
        equal(null,ContentLanguageDisplayHooks.withOriginalValues(()->ContentLanguageDisplayHooks.captureVisibleSnapshot(row)),"raw conversion never acquires or publishes a visible snapshot");
        AtomicReference<Object> offMain=new AtomicReference<>();Thread worker=new Thread(()->offMain.set(ContentLanguageDisplayHooks.captureVisibleSnapshot(row)));worker.start();worker.join();
        equal(null,offMain.get(),"background callers cannot use the visible-row API");
        ContentLanguageRuntime.displayGeneration++;
        equal(false,ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(first),"language/cache generation change rejects an old publication");
        ContentLanguageDisplayHooks.VisibleSnapshot fresh=ContentLanguageDisplayHooks.captureVisibleSnapshot(row);
        equal(true,ContentLanguageDisplayHooks.sameVisibleOwner(first,fresh),"same original owner can safely refresh after a generation change");
        row.onTitleRead=()->{row.onTitleRead=null;ContentLanguageRuntime.displayGeneration++;};
        equal(null,ContentLanguageDisplayHooks.captureVisibleSnapshot(row),"generation change during capture rejects the whole snapshot");
        ContentLanguageRuntime.aliasAvailable=false;row.attributes.params=null;
        try {
            int queued=ContentLanguageRuntime.renderedLibraryObservations;
            ContentLanguageDisplayHooks.VisibleSnapshot cold=ContentLanguageDisplayHooks.captureVisibleSnapshot(row);
            equal(row.title,cold.title,"cold alias retains original song text until source proof completes");
            equal(false,cold.hasCatalog,"cold view evidence grants no catalog association");
            equal(true,ContentLanguageRuntime.renderedLibraryObservations>queued,"cold visible alias enters the priority queue automatically");
            ContentLanguageRuntime.aliasAvailable=true;
            ContentLanguageDisplayHooks.VisibleSnapshot warm=ContentLanguageDisplayHooks.captureVisibleSnapshot(row);
            equal("target-101:artist",warm.artist,"later verified alias can update the retained current song row");
            equal(true,ContentLanguageDisplayHooks.sameVisibleOwner(cold,warm),"proof arrival preserves the exact row ownership");
            ContentLanguageRuntime.aliasAvailable=false;
            equal(false,ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(warm),"revoked alias cannot publish stale translated text");
        } finally {ContentLanguageRuntime.aliasAvailable=true;}
        com.apple.android.music.mediaapi.models.Song online=new com.apple.android.music.mediaapi.models.Song();
        equal("target-101:title",ContentLanguageDisplayHooks.captureVisibleSnapshot(online).title,"catalog playlist tracks retain their typed catalog identity");
        com.apple.android.music.mediaapi.models.Playlist playlist=new com.apple.android.music.mediaapi.models.Playlist();
        playlist.id="pl.101";playlist.title="original-pl.101:title";playlist.attributes.artist="original-pl.101:artist";
        equal("target-playlists-pl.101:title",ContentLanguageDisplayHooks.captureVisibleSnapshot(playlist).title,"official playlist rows use a playlist cache namespace");
        com.apple.android.music.mediaapi.models.LibraryPlaylist personal=new com.apple.android.music.mediaapi.models.LibraryPlaylist();
        personal.persistent=808L;personal.title="My custom playlist";
        equal(personal.title,ContentLanguageDisplayHooks.captureVisibleSnapshot(personal).title,"personal playlist name is never guessed or translated as catalog content");
        equal(null,ContentLanguageDisplayHooks.captureVisibleSnapshot(new com.apple.android.music.mediaapi.models.MediaEntity()),"unknown base entities cannot acquire a row projection");
        equal(false,ContentLanguageRenderHooks.isScoped(),"all row snapshot paths leave the host scope unchanged");
    }
    static void automaticLibraryEvidence() throws Exception {
        ContentLanguageRuntime.aliasAvailable=false;
        try {
            Song cold=new Song();cold.catalog=null;
            int queued=ContentLanguageRuntime.libraryObservations;
            equal(cold.title,read(cold,"getTitle"),"cold missing-catalog native song stays original while acquisition is pending");
            equal(true,ContentLanguageRuntime.libraryObservations>queued,"cold native library alias automatically enters the worker queue without a manual job");
            equal("songs",ContentLanguageRuntime.lastLibraryType,"song alias retains its resource namespace");
            equal("library:501",ContentLanguageRuntime.lastLibrarySource,"native alias is observed without inventing catalog identity");
            equal(cold.artist,ContentLanguageRuntime.lastLibraryRaw[1],"worker receives the complete original artist baseline");
            equal(cold.album,ContentLanguageRuntime.lastLibraryRaw[2],"worker receives the complete original album baseline");
            ContentLanguageRuntime.aliasAvailable=true;ContentLanguageDisplayHooks.refresh();
            equal(true,cold.notifications>0,"model seen before alias resolution is notified when persistent data becomes available");
            equal("target-101:title",read(cold,"getTitle"),"same native object adopts the verified alias after cache activation");
            equal(null,cold.catalog,"automatic discovery never writes a catalog ID into the host song");

            ContentLanguageRuntime.aliasAvailable=false;Song wrapped=new Song();wrapped.catalog="";
            queued=ContentLanguageRuntime.libraryObservations;
            equal(wrapped.title,read(new LibraryMediaItem(wrapped),"getTitle"),"cold library playback wrapper remains original during acquisition");
            equal(true,ContentLanguageRuntime.libraryObservations>queued,"LibraryMediaItem forwards a cold native alias to automatic acquisition");
            AlbumCollectionItem album=new AlbumCollectionItem();album.catalog="";album.persistent=601;
            queued=ContentLanguageRuntime.libraryObservations;read(album,"getTitle");
            equal(true,ContentLanguageRuntime.libraryObservations>queued,"native album missing catalog enters automatic acquisition");
            equal("albums",ContentLanguageRuntime.lastLibraryType,"native album cannot borrow the song namespace");
            ArtistCollectionItem artist=new ArtistCollectionItem();artist.catalog=null;artist.persistent=701;
            queued=ContentLanguageRuntime.libraryObservations;read(artist,"getTitle");
            equal(true,ContentLanguageRuntime.libraryObservations>queued,"native artist missing catalog enters automatic acquisition");
            equal("artists",ContentLanguageRuntime.lastLibraryType,"artist original group retains its own namespace");
            ContentLanguageRuntime.aliasAvailable=true;ContentLanguageDisplayHooks.refresh();
            equal(true,album.notifications>0&&artist.notifications>0,"cold native collection objects refresh after alias activation");
            equal("target-albums-101:title",read(album,"getTitle"),"same native album projects after verified acquisition");
            equal("target-artists-101:title",read(artist,"getTitle"),"same native artist projects after verified acquisition");

            ContentLanguageRuntime.aliasAvailable=false;
            LibraryAlbum apiAlbum=new LibraryAlbum();apiAlbum.id="i.album";
            AlbumLibraryAttributes association=new AlbumLibraryAttributes();association.persistentId=601;apiAlbum.libraryAttributes=association;
            queued=ContentLanguageRuntime.libraryObservations;read(apiAlbum,"getTitle");
            equal(true,ContentLanguageRuntime.libraryObservations>queued,"native-backed library API album can resolve an initially absent association");
            LibraryArtist apiArtist=new LibraryArtist();apiArtist.id="i.artist";
            queued=ContentLanguageRuntime.libraryObservations;read(apiArtist,"getTitle");
            equal(true,ContentLanguageRuntime.libraryObservations>queued,"cloud library alias is observed without treating its ID as catalog ID");
            equal("cloud:i.artist",ContentLanguageRuntime.lastLibrarySource,"cloud alias identity is retained for worker proof");

            for(String invalid:new String[]{"0","i.invalid","bad-catalog"}) {
                cold.catalog=invalid;queued=ContentLanguageRuntime.libraryObservations;read(cold,"getTitle");
                equal(queued,ContentLanguageRuntime.libraryObservations,"explicit malformed song identity does not become automatic alias fallback");
            }
            association.storeId="0";queued=ContentLanguageRuntime.libraryObservations;read(apiAlbum,"getTitle");
            equal(queued,ContentLanguageRuntime.libraryObservations,"explicit invalid album association is still a refusal");
            apiArtist.meta=new Meta();apiArtist.meta.catalogIds=new String[]{"101","202"};
            queued=ContentLanguageRuntime.libraryObservations;read(apiArtist,"getTitle");
            equal(queued,ContentLanguageRuntime.libraryObservations,"ambiguous official artist relationship is not treated as missing identity");
            cold.catalog=null;cold.title="";queued=ContentLanguageRuntime.libraryObservations;read(cold,"getTitle");
            equal(queued,ContentLanguageRuntime.libraryObservations,"empty original group cannot start discovery");

            Song workerSong=new Song();workerSong.catalog=null;
            AtomicReference<Throwable> error=new AtomicReference<>();
            queued=ContentLanguageRuntime.libraryObservations;
            Thread background=new Thread(()->{try{read(workerSong,"getTitle");}catch(Throwable failure){error.set(failure);}});
            background.start();background.join();equal(null,error.get(),"background raw getter completed");
            equal(queued,ContentLanguageRuntime.libraryObservations,"ordinary worker reads do not launch display acquisition");
            int rendered=ContentLanguageRuntime.renderedLibraryObservations;
            Thread scoped=new Thread(()->{ContentLanguageRenderHooks.active.set(Boolean.TRUE);
                try{read(workerSong,"getTitle");}catch(Throwable failure){error.set(failure);}finally{ContentLanguageRenderHooks.active.remove();}});
            scoped.start();scoped.join();equal(null,error.get(),"audited render worker read completed");
            equal(true,ContentLanguageRuntime.renderedLibraryObservations>rendered,"audited native render scope admits a cold alias at visible priority");
            ContentLanguageRuntime.aliasAvailable=true;ContentLanguageDisplayHooks.refresh();
            equal(true,workerSong.notifications>0,"native model observed on an audited build worker is refreshed on main");
            ContentLanguageRuntime.aliasAvailable=false;
            queued=ContentLanguageRuntime.libraryObservations;
            ContentLanguageRenderHooks.active.set(Boolean.TRUE);
            try{ContentLanguageDisplayHooks.withOriginalValues(()->read(workerSong,"getTitle"));}
            finally{ContentLanguageRenderHooks.active.remove();}
            equal(queued,ContentLanguageRuntime.libraryObservations,"native scans and conversion guards never become display observations");
        } finally {ContentLanguageRuntime.aliasAvailable=true;ContentLanguageRenderHooks.active.remove();}
    }

    // The independent library hook applies the real original-values guard before
    // normal DisplayHooks. Its snapshot subscription is tested with the real
    // adapter in test_content_library_display_fixtures.py, not a mock observer.
    static void libraryOriginalAdmissionEvidence() throws Exception {
        Song cold=new Song();cold.catalog=null;
        ContentLanguageRuntime.aliasAvailable=false;
        ContentLanguageRenderHooks.active.set(Boolean.TRUE);
        try {
            ContentLanguageRuntime.auditedHost=false;
            int queued=ContentLanguageRuntime.libraryObservations;
            equal(cold.title,read(cold,"getTitle"),"visible getter before Runtime readiness stays original");
            equal(queued,ContentLanguageRuntime.libraryObservations,"early row never acquires before Runtime audit");
            ContentLanguageRuntime.auditedHost=true;
            ContentLanguageDisplayHooks.enterOriginalValues();
            try {
                equal(cold.title,read(cold,"getTitle"),"hidden library row original guard preserves uncached labels");
                equal(queued,ContentLanguageRuntime.libraryObservations,"hidden library row cannot enqueue alias acquisition");
                ContentLanguageDisplayHooks.enterOriginalValues();
                try {equal(cold.title,read(cold,"getTitle"),"nested original guard preserves raw labels");}
                finally {ContentLanguageDisplayHooks.leaveOriginalValues();}
                ContentLanguageRuntime.aliasAvailable=true;cold.catalog="101";
                equal(cold.title,read(cold,"getTitle"),"outer original guard still wins when target fields are cached");
                equal(false,ContentLanguageDisplayHooks.renderAttributeAccessAllowed(),"raw owner guard also blocks attribute projection");
            } finally {ContentLanguageDisplayHooks.leaveOriginalValues();}
            equal("target-101:title",read(cold,"getTitle"),"visible current owner projects after its original guard is released");
            equal(true,ContentLanguageDisplayHooks.renderAttributeAccessAllowed(),"released row leaves no raw scope");
            ContentLanguageRuntime.aliasAvailable=false;cold.catalog=null;
            queued=ContentLanguageRuntime.libraryObservations;read(cold,"getTitle");
            equal(true,ContentLanguageRuntime.libraryObservations>queued,"visible unguarded row starts automatic missing-alias acquisition");
            queued=ContentLanguageRuntime.libraryObservations;
            ContentLanguageDisplayHooks.withOriginalValues(()->read(cold,"getTitle"));
            equal(queued,ContentLanguageRuntime.libraryObservations,"baseline conversions never enqueue automatic library data");
        } finally {
            ContentLanguageRuntime.aliasAvailable=true;ContentLanguageRuntime.auditedHost=true;
            ContentLanguageRenderHooks.active.remove();
        }
    }

    static void representativeAlbumEvidence() throws Exception {
        // Audited converters choose a representative title only in the native
        // recent-results branch; ordinary album-results use the canonical name.
        // Count/PID are a candidate hint, never permission to overwrite a
        // canonical group (including a single-member album header).
        ContentLanguageRuntime.representativeAvailable=true;
        AlbumCollectionItem nativeRow=new AlbumCollectionItem();nativeRow.persistent=601;
        nativeRow.itemCount=1;nativeRow.representative=501;nativeRow.title="representative-track";
        equal(nativeRow.title,read(nativeRow,"getTitle"),"representative acquisition is absent before audited 6.5.3 contract installation");
        equal(0L,ContentLanguageRuntime.lastRepresentativeObservation,"uninstalled profile cannot infer representative mode from ordinary fields");
        ContentLanguageDisplayHooks.installRepresentative653(ContentLanguageDisplayFixtureTests.class.getClassLoader());
        equal("target-representative-song:title",read(nativeRow,"getTitle"),"native album card forwards its sole member hint for verified song title projection");
        equal(501L,ContentLanguageRuntime.lastRepresentativeObservation,"worker receives the current native representative PID");
        equal("target-albums-101:artist",read(nativeRow,"getArtistName"),"album card artist stays in the album namespace");
        nativeRow.itemCount=2;
        equal(nativeRow.title,read(nativeRow,"getTitle"),"multi-member album cannot consume a sole-member bridge");
        equal(0L,ContentLanguageRuntime.lastRepresentativeLookup,"non-single album clears the current hint");
        nativeRow.itemCount=1;nativeRow.representative=502;
        equal(nativeRow.title,read(nativeRow,"getTitle"),"different representative PID cannot inherit a cached bridge");
        nativeRow.representative=501;nativeRow.title="original-101:title";
        equal("target-albums-101:title",read(nativeRow,"getTitle"),"canonical single-member native album remains an album projection");

        LibraryAlbum row=new LibraryAlbum();row.id="i.album";row.title="representative-track";
        AlbumLibraryAttributes attrs=new AlbumLibraryAttributes();attrs.persistentId=601;attrs.storeId="101";
        attrs.itemCount=1;attrs.representative=501;row.libraryAttributes=attrs;
        equal("target-representative-song:title",read(row,"getTitle"),"LibraryAlbum preserves representative demand without writing its raw name");
        equal("representative-track",row.title,"representative projection never changes a host field");
        ContentLanguageDisplayHooks.VisibleSnapshot first=ContentLanguageDisplayHooks.captureVisibleSnapshot(row);
        equal("target-representative-song:title",first.title,"visible snapshot consumes the exact same hinted lookup as Compose getters");
        equal("target-albums-101:artist",first.artist,"visible snapshot uses album artist rather than recording artist");
        ContentLanguageDisplayHooks.HeaderSnapshot header=ContentLanguageDisplayHooks.captureHeaderSnapshot(row);
        equal(true,ContentLanguageDisplayHooks.isHeaderSnapshotCurrent(header),"hinted snapshot is current before representative changes");
        attrs.representative=502;
        equal(false,ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(first),"same labels with a changed representative invalidate a visible snapshot");
        equal(false,ContentLanguageDisplayHooks.isHeaderSnapshotCurrent(header),"same labels with a changed representative invalidate a header snapshot");
        equal(false,ContentLanguageDisplayHooks.sameVisibleOwner(first,ContentLanguageDisplayHooks.captureVisibleSnapshot(row)),"replacement representative cannot inherit earlier bound text ownership");
        attrs.representative=501;attrs.itemCount=2;
        equal(false,ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(first),"same labels with changed member count invalidate a visible snapshot");
        attrs.itemCount=1;
        final int[] titleReads={0};
        row.onTitleRead=()->{if(++titleReads[0]==2){row.onTitleRead=null;attrs.representative=502;}};
        equal(row.title,read(row,"getTitle"),"representative changing during the original getter cannot consume an older bridge");
        attrs.representative=501;row.title="original-101:title";
        equal("target-albums-101:title",ContentLanguageDisplayHooks.captureHeaderSnapshot(row).title,"normal canonical album header does not become a song title");

        row.title="representative-track";attrs.storeId="";ContentLanguageRuntime.aliasAvailable=false;
        try {
            ContentLanguageDisplayHooks.VisibleSnapshot cold=ContentLanguageDisplayHooks.captureVisibleSnapshot(row);
            equal(false,cold.hasCatalog,"missing album catalog remains unproven during representative acquisition");
            equal(501L,ContentLanguageRuntime.lastRepresentativeObservation,"missing-catalog demand retains its current representative hint");
            ContentLanguageRuntime.aliasAvailable=true;
            equal("target-representative-song:title",ContentLanguageDisplayHooks.captureVisibleSnapshot(row).title,"verified representative reverse lookup reaches the same album display bridge");
        } finally {ContentLanguageRuntime.aliasAvailable=true;ContentLanguageRuntime.representativeAvailable=false;}
    }

    public static void main(String[] args) throws Exception {
        ContentLanguageDisplayHooks.install(ContentLanguageDisplayFixtureTests.class.getClassLoader());
        if(args.length!=0&&args[0].equals("artist-source")) {
            catalogArtistSourceEvidence();
            System.out.println(checks+" artist catalog-source adapter assertions passed; host/UI acceptance NOT tested");return;
        }
        if(args.length!=0&&args[0].equals("artist-scope")) {
            catalogArtistScopeEvidence();
            System.out.println(checks+" artist source-scope adapter assertions passed; host/UI acceptance NOT tested");return;
        }
        if(args.length!=0&&args[0].equals("representative-abi")) {
            ClassLoader missing=new ClassLoader(ContentLanguageDisplayFixtureTests.class.getClassLoader()) {
                @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
                    if(name.equals("com.apple.android.music.mediaapi.models.internals.AlbumLibraryAttributes"))throw new ClassNotFoundException("synthetic missing representative contract");
                    return super.loadClass(name,resolve);
                }
            };
            ContentLanguageDisplayHooks.installRepresentative653(missing);
            AlbumCollectionItem row=new AlbumCollectionItem();row.persistent=601;row.itemCount=1;row.representative=501;
            equal("target-albums-101:title",read(row,"getTitle"),"missing optional representative ABI retains canonical projection");
            equal(0L,ContentLanguageRuntime.lastRepresentativeObservation,"failed contract publishes no partial native hint registration");
            row.title="representative-track";ContentLanguageRuntime.representativeAvailable=true;
            equal(row.title,read(row,"getTitle"),"missing representative ABI remains fail closed");
            System.out.println(checks+" missing representative ABI assertions passed");return;
        }
        int installed = XposedBridge.hooks.size();
        equal(true, installed > 12, "typed models and raw conversion boundaries installed");
        ContentLanguageDisplayHooks.install(ContentLanguageDisplayFixtureTests.class.getClassLoader());
        equal(installed, XposedBridge.hooks.size(), "installation idempotence");
        catalogArtistSourceEvidence();
        catalogArtistScopeEvidence();
        playlistSourceEvidence();
        visibleBindingEvidence();
        Song song = new Song();
        equal("target-101:title", read(song, "getTitle"), "main thread projection");
        equal("target-101:artist", read(song, "getArtistName"), "artist field");
        equal("target-101:artist", read(song, "getSubTitle"), "song row subtitle follows artist projection");
        song.subtitle="An editorial subtitle";
        equal(song.subtitle, read(song,"getSubTitle"), "song editorial subtitle is not an artist name");
        song.subtitle=null;
        equal("target-101:album", read(song, "getCollectionName"), "album field");
        equal("original-101:title", song.title, "source field unchanged");
        song.artist="My edited artist";
        equal(song.title,read(song,"getTitle"),"artist-only edit withdraws library title projection");
        equal(song.album,read(song,"getCollectionName"),"artist-only edit withdraws whole library display group");
        equal(song.title,read(new LibraryMediaItem(song),"getTitle"),"library wrapper respects edited companion field");
        equal(song.title,read(song,"getNowPlayingTitle"),"now-playing title respects edited companion field");
        song.artist="original-101:artist";song.album="My edited album";
        equal(song.title,read(song,"getTitle"),"album-only edit withdraws library title projection");
        song.album="original-101:album";
        song.catalog = "202"; song.persistent = 502; song.title = "original-202:title";
        equal(song.title,read(song,"getTitle"),"reused model waits for a complete identity-consistent original group");
        song.artist="original-202:artist";song.album="original-202:album";
        equal("target-202:title", read(song, "getTitle"), "reused object uses new catalog identity");
        song.title = "My edited title";
        equal("My edited title", read(song, "getTitle"), "custom baseline mismatch preserved");
        song.catalog = "101"; song.persistent = 501; song.title = "original-101:title";song.artist="original-101:artist";song.album="original-101:album";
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
        store.artist="My Store artist";
        equal(store.title,read(store,"getTitle"),"Store artist-only edit withdraws title projection");
        store.artist="original-101:artist";
        store.cloud = null; store.type = 2;
        equal(store.title, read(store, "getTitle"), "non-song store type excluded");
        ContentLanguageRuntime.selected = false;
        equal(song.title, read(song, "getTitle"), "restoring official display uses original field");
        ContentLanguageRuntime.selected = true;
        equal("target-101:title", read(song, "getTitle"), "selection reuses independent projection");
        com.apple.android.music.model.Album album = new com.apple.android.music.model.Album();
        equal("target-albums-101:title", read(album, "getTitle"), "typed album cannot borrow a song title with same numeric id");
        equal("target-albums-101:artist", read(album, "getArtistName"), "album artist display field uses album metadata");
        equal("target-albums-101:artist", read(album,"getSubTitle"),"album row subtitle follows artist projection");
        album.subtitle="2024 · Deluxe edition";
        equal(album.subtitle, read(album,"getSubTitle"),"album editorial subtitle is preserved");
        album.subtitle=null;
        equal("target-artists-101:title", read(new com.apple.android.music.model.Artist(), "getTitle"), "independent artist title");
        album.inLibrary = true;
        equal(album.title, read(album, "getTitle"), "unmapped native library album remains raw");
        album.cloud = "i.album";
        equal("target-albums-101:title", read(album, "getTitle"), "verified cloud alias for an album");
        album.artist="My album artist";
        equal(album.title,read(album,"getTitle"),"library collection artist-only edit preserves album title");
        album.artist="original-101:artist";
        album.title = "My album title";
        equal(album.title, read(album, "getTitle"), "edited library album remains raw");
        com.apple.android.music.mediaapi.models.Album entity = new com.apple.android.music.mediaapi.models.Album();
        equal("target-albums-101:title", read(entity, "getTitle"), "direct MediaEntity title projection");
        equal("target-albums-101:artist", read(entity, "getSubtitle"), "MediaEntity album artist projection");
        equal(entity.title.hashCode(), read(entity, "hashCode"), "host hashCode remains based on unprojected original");
        com.apple.android.music.model.Album copied = (com.apple.android.music.model.Album)
            XposedBridge.invoke(entity.getClass().getMethod("toCollectionItemView", android.os.Bundle.class, boolean.class), entity, null, true);
        equal(entity.title, copied.title, "Entity conversion leaves persistent model fields original");
        com.apple.android.music.mediaapi.models.Song online=new com.apple.android.music.mediaapi.models.Song();
        online.persistent=0L;
        com.apple.android.music.model.Song onlineModel=(com.apple.android.music.model.Song)XposedBridge.invoke(
            online.getClass().getMethod("toCollectionItemView",android.os.Bundle.class,boolean.class),online,null,true);
        equal(online.title,onlineModel.title,"online conversion does not bake projected text into host state");
        equal(0L,onlineModel.persistent,"online song stays catalog-only instead of fabricating library membership");
        equal("101",onlineModel.catalog,"online conversion keeps original playback catalog ID");
        int seen=ContentLanguageRuntime.visibleObservations;
        equal("target-101:title",read(onlineModel,"getTitle"),"verified online conversion permits PID-zero title display");
        equal("target-101:artist",read(onlineModel,"getArtistName"),"verified online conversion permits artist display");
        equal("target-101:album",read(onlineModel,"getCollectionName"),"verified online conversion permits album display");
        if(ContentLanguageRuntime.visibleObservations<=seen)throw new AssertionError("visible catalog getter was not observed");
        onlineModel.artist="edited-artist";
        equal(onlineModel.title,read(onlineModel,"getTitle"),"changed companion label revokes catalog conversion provenance");
        com.apple.android.music.model.Song unproven=new com.apple.android.music.model.Song();unproven.persistent=0;
        equal(unproven.title,read(unproven,"getTitle"),"bare PID-zero song cannot borrow catalog display provenance");

        entity.type = "songs";
        equal(entity.title, read(entity, "getTitle"), "class and resource type mismatch rejected");
        entity.type = "albums"; entity.fromLibrary = true;
        equal(entity.title, read(entity, "getTitle"), "catalog entity flagged library needs authorized alias");
        com.apple.android.music.mediaapi.models.LibraryAlbum libraryEntity = new com.apple.android.music.mediaapi.models.LibraryAlbum();
        libraryEntity.id = "i.album";
        libraryEntity.attributes.params = new com.apple.android.music.mediaapi.models.internals.PlayParams();
        libraryEntity.attributes.params.catalogId = "101";
        equal("target-albums-101:title", read(libraryEntity, "getTitle"), "library catalog PlayParams uses explicit cloud alias");
        libraryEntity.attributes.artist="My cloud album artist";
        equal(libraryEntity.title,read(libraryEntity,"getTitle"),"cloud album companion-field edit preserves title");
        libraryEntity.attributes.artist="original-101:artist";
        com.apple.android.music.mediaapi.models.LibrarySong librarySong=new com.apple.android.music.mediaapi.models.LibrarySong();
        librarySong.persistent=501L;librarySong.attributes.params=new com.apple.android.music.mediaapi.models.internals.PlayParams();librarySong.attributes.params.catalogId="101";
        equal("target-101:title",read(librarySong,"getTitle"),"complete verified library entity song group projects");
        librarySong.attributes.artist="My cloud song artist";
        equal(librarySong.title,read(librarySong,"getTitle"),"cloud song artist-only edit preserves title");
        librarySong.attributes.artist="original-101:artist";librarySong.attributes.album="My cloud song album";
        equal(librarySong.title,read(librarySong,"getTitle"),"cloud song album-only edit preserves title");
        com.apple.android.music.mediaapi.models.internals.Relationship relation = new com.apple.android.music.mediaapi.models.internals.Relationship();
        com.apple.android.music.mediaapi.models.Album linked = new com.apple.android.music.mediaapi.models.Album();
        linked.id = "202"; relation.entities = new com.apple.android.music.mediaapi.models.MediaEntity[] { linked };
        libraryEntity.relationships.put("catalog", relation);
        equal(libraryEntity.title, read(libraryEntity, "getTitle"), "conflicting official catalog mappings rejected");
        linked.id = "101"; relation.entities = new com.apple.android.music.mediaapi.models.MediaEntity[] { linked, linked };
        equal(libraryEntity.title, read(libraryEntity, "getTitle"), "multiple catalog variants never select first");
        relation.entities = new com.apple.android.music.mediaapi.models.MediaEntity[] { linked };
        equal("target-albums-101:title", read(libraryEntity, "getTitle"), "single corroborated catalog mapping");
        libraryEntity.title = "Hand edited album";
        equal(libraryEntity.title, read(libraryEntity, "getTitle"), "custom cloud album baseline mismatch stays original");
        collectionEvidence();
        trustedSourceEvidence();
        renderedOwnerEvidence();
        renderedAdmissionEvidence();
        automaticLibraryEvidence();
        libraryOriginalAdmissionEvidence();
        representativeAlbumEvidence();
        int requested = ContentLanguageDisplayHooks.refresh();
        equal(true, requested > 0 && song.notifications > 0, "observed DataBinding models notified on main");
        equal(song.title, converted.title, "refresh never mutates host conversion output");
        System.out.println(checks + " synthetic display callback assertions passed; LSPosed/host/UI/offline acceptance NOT tested");
    }
}
''',
}

fixtures["android/os/Bundle.java"] = "package android.os; public class Bundle { }"
fixtures["com/apple/android/music/model/CollectionItemView.java"] = "package com.apple.android.music.model; public interface CollectionItemView { }"
for kind, number in [("Album", 3), ("Artist", 6), ("Playlist", 4)]:
    fixtures["com/apple/android/music/model/" + kind + "CollectionItem.java"] = """
package com.apple.android.music.model;
public class %sCollectionItem extends BaseContentItem {
    public String cloud, subtitle;
    public String getSubTitle() { return subtitle == null ? artist : subtitle; }
    public %sCollectionItem() { persistent=0; contentType=%d; }
    public String getCloudId() { return cloud; }
    public String getLibraryPlaylistId() { return cloud; }
}
""" % (kind, kind, number)
    fixtures["com/apple/android/music/model/" + kind + ".java"] = "package com.apple.android.music.model; public class %s extends %sCollectionItem { }" % (kind, kind)
fixtures["com/apple/android/music/model/AlbumCollectionItem.java"] = fixtures["com/apple/android/music/model/AlbumCollectionItem.java"].replace(
    "public String cloud, subtitle;", "public String cloud, subtitle; public long representative; public long getRepresentativeItemPersistentID(){return representative;}")
fixtures["com/apple/android/music/mediaapi/models/internals/PlayParams.java"] = """
package com.apple.android.music.mediaapi.models.internals;
public class PlayParams { public String catalogId; public String getCatalogId() { return catalogId; } }
"""
fixtures["com/apple/android/music/mediaapi/models/internals/Attributes.java"] = """
package com.apple.android.music.mediaapi.models.internals;
public class Attributes {
    public PlayParams params; public String artist="original-101:artist",album="original-101:album";
    public PlayParams getPlayParams() { return params; }
    public String getArtistName(){return artist;} public String getAlbumName(){return album;}
}
"""
fixtures["com/apple/android/music/mediaapi/models/internals/Relationship.java"] = """
package com.apple.android.music.mediaapi.models.internals;
import com.apple.android.music.mediaapi.models.MediaEntity;
public class Relationship { public MediaEntity[] entities; public MediaEntity[] getEntities() { return entities; } }
"""
fixtures["com/apple/android/music/mediaapi/models/internals/LibraryAttributes.java"] = """
package com.apple.android.music.mediaapi.models.internals;
public class LibraryAttributes { public long persistentId; public long getPersistentId() { return persistentId; } }
"""
fixtures["com/apple/android/music/mediaapi/models/internals/AlbumLibraryAttributes.java"] = """
package com.apple.android.music.mediaapi.models.internals;
public final class AlbumLibraryAttributes extends LibraryAttributes {
    public String storeId=""; public int itemCount; public long representative;
    public String getStoreId() { return storeId; }
    public int getLibraryItemCount() { return itemCount; }
    public long getRepresentativeItemPersistentId() { return representative; }
}
"""
fixtures["com/apple/android/music/mediaapi/models/internals/ArtistLibraryAttributes.java"] = """
package com.apple.android.music.mediaapi.models.internals;
public final class ArtistLibraryAttributes extends LibraryAttributes { }
"""
fixtures["com/apple/android/music/mediaapi/models/internals/PlaylistLibraryAttributes.java"] = """
package com.apple.android.music.mediaapi.models.internals;
public final class PlaylistLibraryAttributes extends LibraryAttributes { public String globalId=""; public String getGlobalId() { return globalId; } }
"""
fixtures["com/apple/android/music/mediaapi/models/internals/Meta.java"] = """
package com.apple.android.music.mediaapi.models.internals;
public final class Meta { public String[] catalogIds; public String[] getCatalogIds() { return catalogIds; } }
"""
fixtures["com/apple/android/music/mediaapi/models/MediaEntity.java"] = """
package com.apple.android.music.mediaapi.models;
import java.util.*;
import com.apple.android.music.mediaapi.models.internals.*;
public class MediaEntity {
    public String id="101", type, title="original-101:title", subtitle="original-101:artist", cloud,legacyCloud;
    public Long persistent;
    public Boolean fromLibrary;
    public Attributes attributes = new Attributes();
    public LibraryAttributes libraryAttributes;
    public Meta meta;
    public Runnable onTitleRead;
    public Map<String,Relationship> relationships = new HashMap<>();
    public final String getId() { return id; }
    public String catalogId() { return id; }
    public LibraryAttributes getLibraryAttributes() { return libraryAttributes; }
    public Meta getMeta() { return meta; }
    public String getType() { return type; }
    public String getTitle() { if (onTitleRead != null) onTitleRead.run(); return title; }
    public Long getPersistentId() { return libraryAttributes == null ? persistent : Long.valueOf(libraryAttributes.getPersistentId()); }
    public Boolean isFromLibrary() { return fromLibrary; }
    public String getUniversalCloudLibraryId() { return cloud; }
    public String getCloudId() { return legacyCloud; }
    public Attributes getAttributes() { return attributes; }
    public Map<String,Relationship> getRelationships() { return relationships; }
}
"""
for kind in ["Song", "Album", "Artist", "Playlist"]:
    resource = kind.lower() + "s"
    fixtures["com/apple/android/music/mediaapi/models/" + kind + ".java"] = """
package com.apple.android.music.mediaapi.models;
import com.apple.android.music.model.CollectionItemView;
import de.robv.android.xposed.XposedBridge;
public class %s extends MediaEntity {
    public %s() { type="%s"; }
    public String getSubtitle() { return subtitle; }
    public CollectionItemView toCollectionItemView(android.os.Bundle bundle, boolean include) throws Exception {
        com.apple.android.music.model.%s model = new com.apple.android.music.model.%s();
        model.title = (String) XposedBridge.read(this, "getTitle");
        model.persistent = this.persistent==null ? 0L : this.persistent;
        if (((Object)model) instanceof com.apple.android.music.model.Song) {
            com.apple.android.music.model.Song song=(com.apple.android.music.model.Song)(Object)model;
            song.catalog=this.type.startsWith("library-") && this.attributes.params!=null ? this.attributes.params.catalogId : this.id;
            song.artist=this.attributes.artist; song.album=this.attributes.album;
        }
        return model;
    }
    public int hashCode() {
        try { return XposedBridge.read(this, "getTitle").hashCode(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
}
""" % (kind, kind, resource, kind, kind)
    fixtures["com/apple/android/music/mediaapi/models/Library" + kind + ".java"] = """
package com.apple.android.music.mediaapi.models;
public class Library%s extends %s { public Library%s() { type="library-%s"; id="i.101"; } }
""" % (kind, kind, kind, resource)

# Native conversion has the same catalog-shaped class and type as a response,
# but no explicit origin marker. It must keep its independent library proof.
fixtures["com/apple/android/music/mediaapi/models/Artist.java"] = fixtures["com/apple/android/music/mediaapi/models/Artist.java"].replace(
    'public Artist() { type="artists"; }',
    '''public Artist() { type="artists"; }
    public Artist(com.apple.android.music.model.ArtistCollectionItem nativeItem) {
        this();id=nativeItem.catalog;title=nativeItem.title;
        com.apple.android.music.mediaapi.models.internals.ArtistLibraryAttributes mapped=
            new com.apple.android.music.mediaapi.models.internals.ArtistLibraryAttributes();
        mapped.persistentId=nativeItem.persistent;libraryAttributes=mapped;
    }''')

fixtures["com/apple/android/music/mediaapi/models/LibraryAlbum.java"] = """
package com.apple.android.music.mediaapi.models;
import com.apple.android.music.mediaapi.models.internals.*;
public final class LibraryAlbum extends Album {
    public int catalogIdReads;
    public LibraryAlbum() { type="library-albums"; id="i.101"; }
    public String catalogId() {
        catalogIdReads++;
        if (libraryAttributes instanceof AlbumLibraryAttributes) return ((AlbumLibraryAttributes) libraryAttributes).storeId;
        return meta == null || meta.catalogIds == null || meta.catalogIds.length == 0 ? null : meta.catalogIds[0];
    }
}
"""
fixtures["cn/cxits/amenhancer/ContentLanguageMediaMetadataHooks.java"] = """
package cn.cxits.amenhancer;
final class ContentLanguageMediaMetadataHooks {
    static void install(ClassLoader loader) { }
    static int refresh() { return 0; }
    static String diagnostics() { return "fixture-not-loaded"; }
}
"""
# Compile the real bounded/privacy-filtered logger instead of a diagnostic stub.
fixtures["cn/cxits/amenhancer/ContentLanguageTrace.java"] = Path("app/src/main/java/cn/cxits/amenhancer/ContentLanguageTrace.java").read_text(encoding="utf-8")

# Renderer lifecycle/worker scopes are independently tested with the real implementation.
fixtures["cn/cxits/amenhancer/ContentLanguageRenderHooks.java"] = r'''
package cn.cxits.amenhancer;
final class ContentLanguageRenderHooks {
    static final ThreadLocal<Boolean> active = new ThreadLocal<>();
    static void install(ClassLoader loader) {}
    static boolean isActive() { return Boolean.TRUE.equals(active.get()); }
    static boolean isScoped() { return active.get() != null; }
    static Object beginLibraryRender(Object owner) { Object[] prior={active.get()};active.set(Boolean.TRUE);return prior; }
    static void endLibraryRender(Object token) { Boolean prior=(Boolean)((Object[])token)[0];if(prior==null)active.remove();else active.set(prior); }
    static void requestRefresh() {}
    static String diagnostics() { return "fixture"; }
}
'''
files = []
for name, content in fixtures.items():
    path = src / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    files.append(str(path))
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes), str(Path(args.implementation)), *files], check=True)
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageDisplayFixtureTests", *([] if args.case=="all" else [args.case])], check=True)
if args.case=="all":
    subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguageDisplayFixtureTests", "representative-abi"], check=True)
