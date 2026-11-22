package cn.cxits.amenhancer;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Visible 7.0 metadata. Session changes revoke pending reads and cached names. */
final class ContentLanguage700Metadata {
    private static final int BATCH = 8, MAX_PENDING = 64, MAX_CACHED = 512;
    private static final long NAME_TTL_MS = TimeUnit.MINUTES.toMillis(15), RETRY_MS = 20_000;
    private static final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "AMEnhancer-catalog");
        thread.setDaemon(true);
        return thread;
    });
    static { worker.setRemoveOnCancelPolicy(true); }
    private static ContentLanguage700CatalogSource source;
    private static ContentLanguage700DisplayHooks display;
    private static Handler main;
    private static Scope scope;
    private static long revision = -1;
    private static String language = "", deviceLanguage = "";
    private static int accountChanges, loads, failures, changes;
    private static boolean attempted;

    private ContentLanguage700Metadata() {}

    static synchronized void install(Context context, ClassLoader loader) throws Exception {
        if (attempted || context == null || loader == null || !HostApp.PACKAGE.equals(context.getPackageName())) return;
        PackageInfo info = context.getPackageManager().getPackageInfo(HostApp.PACKAGE, 0);
        AppleMusic7Release release = AppleMusic7Release.match(info.versionName, info.getLongVersionCode());
        if (release == null) return;
        attempted = true;
        ContentLanguage700CatalogSource catalog = new ContentLanguage700CatalogSource(release, loader);
        installAccountObserver(loader);
        main = new Handler(Looper.getMainLooper());
        display = new ContentLanguage700DisplayHooks(release, loader);
        if (!display.install()) return;
        source = catalog;
        reset();
        HostRuntime.log("CONTENT_700_METADATA_INSTALLED", "profile=" + release + " source=authorized_raw");
    }

    static synchronized void onConfig(Bundle effective) {
        Bundle content = effective == null ? null : effective.getBundle("contentLanguages");
        if (content == null) return;
        long incoming = content.getLong("revision", 0);
        if (incoming < revision) return;
        revision = incoming;
        String selected = ContentLanguagePreferences.safe(content.getString("catalogLanguage", ""));
        String device = Locale.getDefault().toLanguageTag();
        if (language.equals(selected) && deviceLanguage.equals(device)) return;
        language = selected;
        deviceLanguage = device;
        reset();
    }

    private static void installAccountObserver(ClassLoader loader) throws Exception {
        Class<?> store = Class.forName("com.apple.android.music.storeapi.stores.AccountStore", false, loader);
        Class<?> account = Class.forName("com.apple.android.music.storeapi.model.Account", false, loader);
        Method[] methods = {store.getDeclaredMethod("markActive", account),
            store.getDeclaredMethod("addAccount", account), store.getDeclaredMethod("removeAccount", account),
            store.getDeclaredMethod("clearActive"), store.getDeclaredMethod("setSignedOutDsid", long.class),
            store.getDeclaredMethod("loadJsonPreferenceFile")};
        XC_MethodHook changed = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) { accountChange(1); }
            @Override protected void afterHookedMethod(MethodHookParam hook) { accountChange(-1); }
        };
        for (Method method : methods) XposedBridge.hookMethod(method, changed);
    }

    private static synchronized void accountChange(int delta) {
        accountChanges += delta;
        reset();
    }

    private static void reset() {
        Scope previous = scope;
        scope = source == null || accountChanges != 0 || language.isEmpty() ? null : new Scope();
        if (previous != null) {
            for (Runnable ready : previous.lyricSearches.values()) main.post(ready);
            previous.lyricSearches.clear();
        }
        refresh();
    }

    static synchronized boolean installed() { return source != null; }

    static synchronized String selectedLanguage() { return scope == null ? "" : scope.selectedLanguage; }

    /** Await the selected-language catalog record before querying lyric providers. */
    static synchronized String[] lyricSearchLabels(String catalog, String[] original, Runnable ready) {
        Key key = Key.of("songs", catalog);
        if (scope == null || key == null) return original;
        Entry entry = scope.entries.get(key);
        if (entry != null && SystemClock.elapsedRealtime() < entry.expires)
            return entry.names == null ? original : entry.names.searchLabels(original);
        if (!scope.pending.contains(key) && scope.pending.size() >= MAX_PENDING) return original;
        if (ready != null) scope.lyricSearches.put(key, ready);
        scope.pending.add(key);
        schedule(scope);
        return null;
    }

    private static void refresh() {
        ContentLanguage700DisplayHooks views = display;
        if (views != null) {
            main.removeCallbacks(views.refresh);
            main.post(views.refresh);
        }
    }

    static final class Key {
        final String type, id;
        Key(String type, String id) { this.type = type; this.id = id; }
        static Key of(String type, String id) {
            return ContentLanguageFieldResolver.valid(type, id) ? new Key(type, id) : null;
        }
        @Override public boolean equals(Object value) {
            if (!(value instanceof Key)) return false;
            Key other = (Key) value;
            return type.equals(other.type) && id.equals(other.id);
        }
        @Override public int hashCode() { return Objects.hash(type, id); }
    }

    private static final class Entry {
        final ContentLanguage700CatalogSource.Names names;
        final long expires;
        Entry(ContentLanguage700CatalogSource.Names names, long now) {
            this.names = names;
            expires = now + (names == null ? RETRY_MS : NAME_TTL_MS);
        }
    }

    private static final class Scope {
        final String selectedLanguage = language;
        final ContentLanguage700CatalogSource.Reader reader = source.reader(selectedLanguage, deviceLanguage, this::check);
        final Set<Key> pending = new LinkedHashSet<>();
        final Map<Key, Entry> entries = new LinkedHashMap<>(64, .75f, true);
        final Map<Key, Runnable> lyricSearches = new LinkedHashMap<>();
        boolean scheduled;

        void check() {
            synchronized (ContentLanguage700Metadata.class) {
                if (scope != this) throw new CancellationException();
            }
        }
    }

    static synchronized String project(Key key, int field, String original, String surface) {
        if (scope == null || key == null || original == null || original.isEmpty()) return original;
        Entry entry = scope.entries.get(key);
        if (entry != null && SystemClock.elapsedRealtime() < entry.expires) {
            if (entry.names == null) return original;
            String value = entry.names.project(field, original);
            if (!original.equals(value) && ++changes <= 16)
                HostRuntime.log("CONTENT_700_METADATA_PROJECTED", "surface=" + surface + " type=" + key.type
                    + " field=" + (field == 0 ? "title" : field == 1 ? "artist" : field == 2 ? "album" : "description")
                    + " selected_language=" + scope.selectedLanguage);
            return value;
        }
        if (scope.pending.size() < MAX_PENDING) {
            scope.pending.add(key);
            schedule(scope);
        }
        return original;
    }

    private static void schedule(Scope requested) {
        if (requested.scheduled || requested.pending.isEmpty()) return;
        requested.scheduled = true;
        worker.schedule(() -> load(requested), 35, TimeUnit.MILLISECONDS);
    }

    private static void load(Scope requested) {
        Set<Key> keys = new LinkedHashSet<>();
        String type;
        synchronized (ContentLanguage700Metadata.class) {
            if (scope != requested || requested.pending.isEmpty()) return;
            type = requested.pending.iterator().next().type;
            for (Key key : requested.pending) {
                if (type.equals(key.type)) keys.add(key);
                if (keys.size() == BATCH) break;
            }
        }
        Set<String> ids = new LinkedHashSet<>();
        for (Key key : keys) ids.add(key.id);
        Map<String, ContentLanguage700CatalogSource.Names> result = Collections.emptyMap();
        try {
            result = requested.reader.load(type, ids);
        } catch (CancellationException stale) {
            return;
        } catch (Exception | LinkageError failure) {
            synchronized (ContentLanguage700Metadata.class) {
                if (scope == requested && ++failures <= 8)
                    HostRuntime.log("CONTENT_700_METADATA_READ_FAILED", "type=" + type
                        + " cause_class=" + failure.getClass().getName());
            }
        }
        synchronized (ContentLanguage700Metadata.class) {
            if (scope != requested) return;
            requested.pending.removeAll(keys);
            requested.scheduled = false;
            long now = SystemClock.elapsedRealtime();
            for (Key key : keys) {
                requested.entries.put(key, new Entry(result.get(key.id), now));
                if (requested.entries.size() > MAX_CACHED)
                    requested.entries.remove(requested.entries.keySet().iterator().next());
                Runnable ready = requested.lyricSearches.remove(key);
                if (ready != null) main.post(ready);
            }
            if (++loads <= 16) HostRuntime.log("CONTENT_700_METADATA_READ", "type=" + type + " total=" + keys.size()
                + " count=" + result.size() + " selected_language=" + requested.selectedLanguage);
            if (!result.isEmpty() || requested.pending.isEmpty()) refresh();
            schedule(requested);
        }
    }
}
