package cn.cxits.amenhancer;

import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Read projections for the 6.5.2/6.5.3 song model contracts. No host field is written.
 * Lookup is an already-loaded account/language snapshot: no disk, Binder, or network
 * access is permitted from a getter. Only main-thread display reads are projected;
 * background sync, conversion and player-owned threads receive the original.
 *
 * These hooks do not prove which UI surfaces actually consume the getters. Live
 * LSPosed hits, observed rebinding, and offline cold-start acceptance are separate.
 */
final class ContentLanguageDisplayHooks {
    private static final String MODEL = "com.apple.android.music.model.";
    private static final String PLAYER = "com.apple.android.music.playback.model.";
    private static final int MAX_OBSERVED = 256;
    private static final List<WeakReference<Object>> observed = new ArrayList<>();
    private static final AtomicInteger hits = new AtomicInteger();
    private static final AtomicInteger changes = new AtomicInteger();
    private static final AtomicInteger rebindRequests = new AtomicInteger();
    private static final AtomicInteger failures = new AtomicInteger();
    private static final AtomicBoolean refreshPosted = new AtomicBoolean();
    private static final ThreadLocal<Boolean> insideLookup = new ThreadLocal<>();
    private static final ThreadLocal<Integer> originalValues = new ThreadLocal<>();
    private static volatile Method notifyChange;
    private static volatile Class<?> songClass;
    private static int installed;
    private static boolean attempted;

    private ContentLanguageDisplayHooks() {}

    static synchronized void install(ClassLoader loader) {
        if (attempted) return;
        attempted = true;
        try {
            Class<?> song = Class.forName(MODEL + "Song", false, loader);
            Class<?> base = Class.forName(MODEL + "BasePlaybackItem", false, loader);
            Class<?> content = Class.forName(MODEL + "BaseContentItem", false, loader);
            if (!base.isAssignableFrom(song) || !content.isAssignableFrom(base))
                throw new IllegalStateException("Unexpected song ancestry");
            Method id = getter(base, "getSubscriptionStoreId", String.class);
            Method type = getter(song, "getContentType", int.class);
            Method persistent = getter(content, "getPersistentId", long.class);
            Method notify = getter(song, "notifyChange", void.class);
            installConversionGuard(loader);
            // Read exact Song instances only; the base methods also serve podcasts,
            // videos, playlists, classical work/movement displays and other models.
            songClass = song;
            notifyChange = notify;
            Identity identity = owner -> owner != null && owner.getClass() == song
                && ((Integer) type.invoke(owner)).intValue() == 1
                ? libraryKey(owner, id, persistent) : null;
            hook(getter(content, "getTitle", String.class), "title", identity, true);
            hook(getter(base, "getArtistName", String.class), "artist", identity, true);
            hook(getter(base, "getCollectionName", String.class), "album", identity, true);
            hook(getter(base, "getNowPlayingTitle", String.class), "title", identity, true);
            hook(getter(base, "getNowPlayingSubtitle", String.class), "artist", identity, true);

            installLibrary(loader, song, id, type, persistent);
        } catch (Throwable failure) { reportFailure("song_contract", failure); }
        try { installStore(loader); }
        catch (Throwable failure) { reportFailure("store_contract", failure); }
        HostRuntime.log("CONTENT_DISPLAY_HOOK_INSTALLED", "methods=" + installed
            + " refresh=observed_song_databinding only_runtime_hits_prove_execution=true");
    }

    private static void installLibrary(ClassLoader loader, Class<?> song, Method id, Method type, Method persistent)
            throws Exception {
        Class<?> library = Class.forName(PLAYER + "LibraryMediaItem", false, loader);
        Field playback = library.getDeclaredField("playbackItem");
        if (Modifier.isStatic(playback.getModifiers())
                || !playback.getType().getName().equals(MODEL + "PlaybackItem"))
            throw new IllegalStateException("Unexpected library item identity");
        playback.setAccessible(true);
        Identity identity = owner -> {
            if (owner == null || owner.getClass() != library) return null;
            Object item = playback.get(owner);
            if (item == null || item.getClass() != song
                    || ((Integer) type.invoke(item)).intValue() != 1) return null;
            remember(item);
            return libraryKey(item, id, persistent);
        };
        hook(getter(library, "getTitle", String.class), "title", identity, false);
        hook(getter(library, "getArtistName", String.class), "artist", identity, false);
        hook(getter(library, "getAlbumTitle", String.class), "album", identity, false);
        // getAlbumArtistName is deliberately not mapped to the recording artist:
        // compilations and album-artist credits are a different field identity.
    }

    private static void installStore(ClassLoader loader) throws Exception {
        Class<?> store = Class.forName(PLAYER + "StoreMediaItem", false, loader);
        Method id = getter(store, "getSubscriptionStoreId", String.class);
        Method type = getter(store, "getType", int.class);
        Method persistentId = getter(store, "getPersistentId", long.class);
        Method cloudId = getter(store, "getCloudLibraryUniversalId", String.class);
        Identity identity = owner -> {
            if (owner == null || owner.getClass() != store || ((Integer) type.invoke(owner)).intValue() != 1) return null;
            String catalog = catalogId(id.invoke(owner));
            if (catalog.isEmpty()) return null;
            long local = ((Long) persistentId.invoke(owner)).longValue();
            Object cloud = cloudId.invoke(owner);
            // A cloud/library-backed object without the verified persistent ID
            // cannot borrow another source's catalog projection.
            if (local == 0 && cloud instanceof String && !((String) cloud).isEmpty()) return null;
            return new Key(catalog, local == 0 ? null : "library:" + local);
        };
        for (String[] field : new String[][] {
                {"getTitle", "title"}, {"getArtistName", "artist"}, {"getAlbumTitle", "album"}}) {
            Method method = getter(store, field[0], String.class);
            final String name = field[1];
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (rawValuesRequested() || param.hasThrowable() || !(param.getResult() instanceof String)
                            || Boolean.TRUE.equals(insideLookup.get())) return;
                    insideLookup.set(Boolean.TRUE);
                    try {
                        Key key = identity.get(param.thisObject);
                        if (key != null) project(param, key, name);
                    } catch (Throwable failure) { reportFailure("store_read", failure); }
                    finally { insideLookup.remove(); }
                }
            });
            installed++;
        }
    }

    private static final class Key {
        final String catalog, source;
        Key(String catalog, String source) { this.catalog = catalog; this.source = source; }
    }
    private interface Identity { Key get(Object owner) throws Exception; }
    private static Key libraryKey(Object owner, Method catalog, Method persistent) throws Exception {
        String id = catalogId(catalog.invoke(owner));
        long local = ((Long) persistent.invoke(owner)).longValue();
        return id.isEmpty() || local == 0 ? null : new Key(id, "library:" + local);
    }

    private static void hook(Method method, String field, Identity identity, boolean observeSong) {
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (rawValuesRequested() || param.hasThrowable() || !(param.getResult() instanceof String)
                        || Boolean.TRUE.equals(insideLookup.get())) return;
                insideLookup.set(Boolean.TRUE);
                try {
                    Key key = identity.get(param.thisObject);
                    if (key == null) return;
                    // Observe even a cache miss: a successful rebuild can then ask
                    // bindings for the same currently visible original model again.
                    if (observeSong) remember(param.thisObject);
                    project(param, key, field);
                } catch (Throwable failure) { reportFailure("model_read", failure); }
                finally { insideLookup.remove(); }
            }
        });
        installed++;
    }

    private static void project(XC_MethodHook.MethodHookParam param, Key key, String field) {
        String original = (String) param.getResult();
        hits.incrementAndGet();
        String value = key.source != null ? ContentLanguageRuntime.lookupLibrary(key.catalog, key.source, field, original)
            : ContentLanguageRuntime.lookup(key.catalog, field, original);
        if (value != null && !value.equals(original)) {
            param.setResult(value);
            if (changes.getAndIncrement() < 4)
                HostRuntime.log("CONTENT_DISPLAY_PROJECTION_HIT", "field=" + field
                    + " source=persistent_language_snapshot visual_acceptance_unverified=true");
        }
    }

    private static Method getter(Class<?> owner, String name, Class<?> result) throws Exception {
        Method method = owner.getMethod(name);
        if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers())
                || Modifier.isAbstract(method.getModifiers()))
            throw new IllegalStateException("Unsupported model getter contract");
        method.setAccessible(true);
        return method;
    }

    private static void installConversionGuard(ClassLoader loader) throws Exception {
        Class<?> converter = Class.forName(PLAYER + "StoreMediaItemConverter", false, loader);
        Class<?> playback = Class.forName(MODEL + "PlaybackItem", false, loader);
        Class<?> store = Class.forName(PLAYER + "StoreMediaItem", false, loader);
        Method fromPlayback = converter.getDeclaredMethod("fromPlaybackItem", playback);
        if (!Modifier.isStatic(fromPlayback.getModifiers()) || fromPlayback.getReturnType() != store)
            throw new IllegalStateException("Unexpected playback conversion contract");
        // This audited conversion copies getter results into persistent/parcelable
        // host fields. It must see the originals, or a language switch could leave
        // the previous projection embedded as the next object's supposed original.
        XposedBridge.hookMethod(fromPlayback, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                Integer depth = originalValues.get();
                originalValues.set(depth == null ? 1 : depth + 1);
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Integer depth = originalValues.get();
                if (depth == null || depth <= 1) originalValues.remove();
                else originalValues.set(depth - 1);
            }
        });
    }

    /** Inventory/baseline work must never read a previously projected label. */
    static <T> T withOriginalValues(Callable<T> read) throws Exception {
        Integer depth = originalValues.get();
        originalValues.set(depth == null ? 1 : depth + 1);
        try { return read.call(); }
        finally {
            if (depth == null) originalValues.remove();
            else originalValues.set(depth);
        }
    }

    private static boolean rawValuesRequested() {
        if (!ContentLanguageRuntime.isAuditedHost()) return true;
        // Generic model getters also feed background persistence and sync. Until
        // those callers have separate verified display contracts, do not project
        // on any worker/player thread, even though the lookup itself is memory-only.
        Looper main = Looper.getMainLooper();
        if (main == null || Looper.myLooper() != main) return true;
        Integer depth = originalValues.get();
        return depth != null && depth > 0;
    }

    private static String catalogId(Object candidate) {
        if (!(candidate instanceof String)) return "";
        String id = (String) candidate;
        if (id.isEmpty() || id.length() > 20) return "";
        boolean nonzero = false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c < '0' || c > '9') return "";
            nonzero |= c != '0';
        }
        return nonzero ? id : "";
    }

    private static void remember(Object song) {
        Looper main = Looper.getMainLooper();
        if (main == null || Looper.myLooper() != main) return;
        synchronized (observed) {
            for (int i = observed.size() - 1; i >= 0; i--) {
                Object current = observed.get(i).get();
                if (current == null) observed.remove(i);
                else if (current == song) return;
            }
            if (observed.size() >= MAX_OBSERVED) observed.remove(0);
            observed.add(new WeakReference<>(song));
        }
    }

    /**
     * Returns the number of observed model notifications requested, or -1 when
     * unsupported. Off-main-thread calls enqueue a bounded, coalesced main-thread
     * batch. The return value is NOT a count of visible texts actually repainted.
     * Player/mini-player/MediaSession refresh is not claimed by this operation.
     */
    static int refresh() {
        final Method notify = notifyChange;
        final Class<?> song = songClass;
        if (notify == null || song == null) return -1;
        final List<Object> batch = new ArrayList<>();
        synchronized (observed) {
            for (int i = observed.size() - 1; i >= 0; i--) {
                Object current = observed.get(i).get();
                if (current == null) observed.remove(i);
                else if (current.getClass() == song) batch.add(current);
            }
        }
        if (batch.isEmpty() || !refreshPosted.compareAndSet(false, true)) return 0;
        Runnable action = () -> {
            int requested = 0;
            try {
                for (Object current : batch) {
                    try { notify.invoke(current); requested++; }
                    catch (Throwable failure) { reportFailure("model_rebind", failure); }
                }
                rebindRequests.addAndGet(requested);
                HostRuntime.log("CONTENT_DISPLAY_REBIND_REQUESTED", "observed_models=" + requested
                    + " visual_acceptance_unverified=true player_refresh_unimplemented=true");
            } finally { refreshPosted.set(false); }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) action.run();
        else if (!new Handler(Looper.getMainLooper()).post(action)) {
            refreshPosted.set(false);
            return -1;
        }
        return batch.size();
    }

    static String diagnostics() {
        return "installed=" + installed + " getter_hits=" + hits.get()
            + " projections=" + changes.get() + " model_notifications=" + rebindRequests.get()
            + " errors=" + failures.get() + " host_acceptance=unverified";
    }

    private static void reportFailure(String stage, Throwable failure) {
        Throwable cause = failure instanceof InvocationTargetException
            && failure.getCause() != null ? failure.getCause() : failure;
        if (cause instanceof VirtualMachineError || cause instanceof ThreadDeath) throw (Error) cause;
        if (failures.getAndIncrement() < 6)
            HostRuntime.log("CONTENT_DISPLAY_SKIPPED", "stage=" + stage
                + " cause=" + cause.getClass().getSimpleName());
    }
}
