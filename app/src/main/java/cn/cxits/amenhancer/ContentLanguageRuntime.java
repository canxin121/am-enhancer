package cn.cxits.amenhancer;

import android.os.Bundle;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Host-process coordinator; display getters only consult a published in-memory snapshot. */
final class ContentLanguageRuntime {
    private static final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "AMEnhancer-content-language"); t.setDaemon(true); return t;
    });
    private static final AtomicBoolean maintenanceQueued = new AtomicBoolean();
    private static final AtomicBoolean libraryResetPending = new AtomicBoolean();
    private static final AtomicBoolean refreshPending = new AtomicBoolean();
    private static volatile boolean resetPersistenceFailed;
    private static volatile String libraryIncarnation = "0";
    static String libraryIncarnation() { return libraryIncarnation; }
    private static final AtomicLong projectionHits = new AtomicLong();
    private static volatile ClassLoader loader;
    private static volatile String language = "", account = "", runtimeState = "WAITING_HOST", error = "";
    private static volatile long revision = -1, policyEpoch;
    private static volatile boolean permitted, auditedHost;
    static boolean isAuditedHost() { return auditedHost; }
    static long sourceGeneration() { return policyEpoch; }
    static boolean sourceGenerationCurrent(long value) { return value == policyEpoch && permitted && auditedHost; }
    private static volatile ContentLanguageCache.Job job;
    private static volatile ConcurrentMap<String, ContentLanguageCache.Entry> active = new ConcurrentHashMap<>();
    private static volatile ContentLanguageCache.Store store;
    private static ContentLanguageHostSource source;
    // Guarded by the Runtime monitor; these IDs stay excluded until a fresh disk snapshot.
    private static Set<String> conflicts = new HashSet<>();
    private static volatile long runningEpoch = -1;
    private static long lastRefresh;
    private static String loadedAccount = "", loadedLanguage = "";
    private static long loadedEpoch = -1;
    private ContentLanguageRuntime() {}

    static void install(ClassLoader classLoader) {
        loader = classLoader;
        ContentLanguageHostSource.install(classLoader);
        ContentLanguageDisplayHooks.install(classLoader);
    }
    static synchronized void onConfig(Bundle state) {
        Bundle prefs = state == null ? null : state.getBundle("contentLanguages");
        if (prefs == null) return;
        String next = ContentLanguagePreferences.safe(prefs.getString("catalogLanguage", ""));
        long nextRevision = prefs.getLong("revision", 0);
        if (!next.equals(language) || nextRevision != revision) {
            language = next; revision = nextRevision; policyEpoch++;
            permitted = false; clearSnapshot();
            runtimeState = next.isEmpty() ? "ORIGINAL_DISPLAY" : "LOADING";
            final ContentLanguageCache.Job old = job;
            worker.execute(() -> {
                if (old != null && !ContentLanguageCache.terminal(old.state)) {
                    old.state = "CANCELLED"; old.reason = "POLICY_CHANGED"; saveQuietly(old);
                }
                refreshViews();
            });
        }
        scheduleMaintenance();
    }
    /** Called synchronously at verified account-change boundaries, before any new display read. */
    static synchronized void invalidateAccount() {
        ContentLanguageRequestHooks.invalidateCapabilities();
        account = ""; permitted = false; clearSnapshot(); policyEpoch++;
        runtimeState = "ACCOUNT_CHANGED";
        scheduleMaintenance();
    }
    static void invalidateLibrary() {
        // The native reset hook needs a durable intent before the host can reset and
        // immediately die. Keep that small fsync outside the Runtime/UI monitor.
        synchronized (ContentLanguageRuntime.class) {
            libraryResetPending.set(true); libraryIncarnation = "";
            account = ""; permitted = false; clearSnapshot(); policyEpoch++;
            runtimeState = "LIBRARY_RESET_PENDING";
        }
        try {
            if (HostRuntime.context == null) throw new IOException("Host context unavailable");
            ContentLanguageCache.Store.markLibraryResetPending(storageRoot());
            resetPersistenceFailed = false;
        } catch (Exception failure) {
            synchronized (ContentLanguageRuntime.class) {
                resetPersistenceFailed = true; runtimeState = "RESET_PERSIST_FAILED";
                error = failure.getClass().getSimpleName();
            }
        }
        scheduleMaintenance();
    }
    private static File storageRoot() {
        return new File(HostRuntime.context.getFilesDir(), "am-enhancer-content-language-v1");
    }
    private static final class ResetPersistenceException extends IOException {
        ResetPersistenceException() { super("Cannot persist native library reset boundary"); }
    }
    /** Caller holds the Runtime monitor. No I/O or host reflection occurs here. */
    private static void clearSnapshot() {
        active = new ConcurrentHashMap<>(); conflicts = new HashSet<>();
        loadedEpoch = -1; loadedAccount = ""; loadedLanguage = "";
    }
    private static void scheduleMaintenance() {
        if (!maintenanceQueued.compareAndSet(false, true)) return;
        worker.execute(() -> {
            final long startedEpoch = policyEpoch;
            try { prepare(); }
            catch (Exception failure) {
                synchronized (ContentLanguageRuntime.class) {
                    if (startedEpoch == policyEpoch) {
                        permitted = false; clearSnapshot();
                        runtimeState = failure instanceof ResetPersistenceException ? "RESET_PERSIST_FAILED"
                            : failure instanceof ContentLanguageHostSource.AuthorizationRequiredException ? "AUTH_REQUIRED" : "WAITING_HOST";
                        error = failure.getClass().getSimpleName();
                    }
                }
            } finally {
                maintenanceQueued.set(false);
                // An invalidation arriving while prepare was blocked must not be lost.
                // This is event coalescing, not polling or a retry loop on host failure.
                if (startedEpoch != policyEpoch) scheduleMaintenance();
            }
        });
    }
    private static boolean prepare() throws Exception {
        if (loader == null || HostRuntime.context == null) return false;
        final long epoch, targetRevision;
        final String targetLanguage;
        synchronized (ContentLanguageRuntime.class) {
            epoch = policyEpoch; targetLanguage = language; targetRevision = revision;
        }
        if (!HostApp.PACKAGE.equals(android.app.Application.getProcessName())) {
            synchronized (ContentLanguageRuntime.class) {
                auditedHost = false; permitted = false; clearSnapshot(); runtimeState = "SECONDARY_PROCESS";
            }
            return false;
        }
        String version = HostRuntime.context.getPackageManager().getPackageInfo(HostApp.PACKAGE, 0).versionName;
        auditedHost = "6.5.2".equals(version) || "6.5.3".equals(version);
        if (!auditedHost) {
            synchronized (ContentLanguageRuntime.class) { permitted = false; clearSnapshot(); runtimeState = "UNSUPPORTED_HOST"; }
            return false;
        }
        // Restoring Apple's original display never needs an account or a disk store.
        if (targetLanguage.isEmpty()) {
            synchronized (ContentLanguageRuntime.class) {
                if (epoch != policyEpoch) return false;
                permitted = false; clearSnapshot(); runtimeState = "ORIGINAL_DISPLAY";
            }
            refreshViews(); return true;
        }
        if (store == null) store = new ContentLanguageCache.Store(storageRoot(), ContentLanguageCache.DEFAULT_LIMIT);
        // Initialization can fail after the store was acquired; retry source creation
        // independently instead of retaining a permanently null source.
        if (source == null) {
            String salt = store.installationSalt(); libraryIncarnation = store.libraryIncarnation();
            source = new ContentLanguageHostSource(loader, salt);
        }
        if (resetPersistenceFailed) try {
            ContentLanguageCache.Store.markLibraryResetPending(storageRoot()); resetPersistenceFailed = false;
        } catch (Exception failure) { throw new ResetPersistenceException(); }
        try {
            libraryIncarnation = store.consumeLibraryResetPending(); libraryResetPending.set(false);
        } catch (Exception failure) {
            libraryResetPending.set(true); libraryIncarnation = "";
            resetPersistenceFailed = true; throw new ResetPersistenceException();
        }
        final String actual = source.accountNamespace();
        ContentLanguageCache.Job abandoned = null;
        boolean needsJob;
        synchronized (ContentLanguageRuntime.class) {
            if (epoch != policyEpoch) return false;
            if (!actual.equals(account)) {
                permitted = false; clearSnapshot();
                if (job != null && !job.ticket.account.equals(actual)) { abandoned = job; job = null; }
                account = actual;
            }
            needsJob = job == null;
        }
        if (abandoned != null) {
            abandoned.state = "CANCELLED"; abandoned.reason = "ACCOUNT_CHANGED"; saveQuietly(abandoned);
        }
        ContentLanguageCache.Job restored = null;
        if (needsJob) {
            ContentLanguageCache.Job saved = store.current();
            if (saved != null && saved.ticket.account.equals(actual) && saved.ticket.language.equals(targetLanguage)
                    && saved.ticket.revision == targetRevision) {
                restored = saved;
                if (!ContentLanguageCache.terminal(restored.state)) {
                    restored.state = "PAUSED"; restored.reason = "PROCESS_RESTART"; store.save(restored);
                }
            }
        }
        synchronized (ContentLanguageRuntime.class) {
            if (epoch != policyEpoch || !actual.equals(account)) return false;
            if (job == null && restored != null) job = restored;
            if (epoch == loadedEpoch && actual.equals(loadedAccount) && targetLanguage.equals(loadedLanguage)) return true;
        }
        Set<String> diskConflicts = new HashSet<>();
        Map<String, ContentLanguageCache.Entry> loaded = store.load(actual, targetLanguage, diskConflicts);
        ConcurrentMap<String, ContentLanguageCache.Entry> snapshot = new ConcurrentHashMap<>(loaded);
        // Check and publication share the same short monitor as invalidation.
        // All disk/host work above is deliberately outside this monitor.
        synchronized (ContentLanguageRuntime.class) {
            if (epoch != policyEpoch || !actual.equals(account) || !targetLanguage.equals(language)
                    || targetRevision != revision) return false;
            active = snapshot; conflicts = diskConflicts;
            loadedAccount = actual; loadedLanguage = targetLanguage; loadedEpoch = epoch;
            if (!permitted) runtimeState = job == null || !job.ticket.language.equals(targetLanguage)
                || job.ticket.revision != targetRevision ? "READY" : job.state;
            error = "";
        }
        refreshViews();
        return true;
    }
    static String lookup(String catalogId, String field, String original) { return project(catalogId, null, field, original, false); }
    static String lookupLibrary(String catalogId, String sourceId, String field, String original) {
        return project(catalogId, sourceId, field, original, true);
    }
    private static String project(String catalogId, String sourceId, String field, String original, boolean library) {
        long epoch = policyEpoch;
        if (catalogId == null || language.isEmpty() || account.isEmpty()) return original;
        Map<String, ContentLanguageCache.Entry> snapshot = active;
        ContentLanguageCache.Entry e = snapshot.get(catalogId);
        if (e == null || !account.equals(e.account) || !language.equals(e.language)) return original;
        if (library && (!e.allowsSource(sourceId) || !e.acceptsOriginal(field, original))) return original;
        String value = e.field(field, original);
        if (epoch != policyEpoch) return original;
        if (!Objects.equals(value, original)) projectionHits.incrementAndGet();
        return value;
    }
    static Bundle status() {
        Bundle out = new Bundle();
        out.putString("state", runtimeState); out.putString("error", error); out.putString("language", language);
        out.putLong("revision", revision); out.putLong("projectionHits", projectionHits.get());
        out.putString("injectedBuild", BuildStamp.ID);
        out.putBoolean("auditedHost", auditedHost);
        out.putBoolean("libraryResetPending", libraryResetPending.get());
        out.putBoolean("resetPersistenceFailed", resetPersistenceFailed);
        out.putBundle("requests", ContentLanguageRequestHooks.diagnostics());
        out.putBundle("source", ContentLanguageHostSource.diagnostics());
        out.putString("displayDiagnostics", ContentLanguageDisplayHooks.diagnostics());
        out.putInt("loadedRecords", active.size());
        ContentLanguageCache.Store disk = store;
        if (disk != null) { out.putLong("bytes", disk.bytes()); out.putLong("quota", disk.quota()); }
        ContentLanguageCache.Job j = job;
        if (j != null && j.ticket.account.equals(account) && j.ticket.language.equals(language)) {
            out.putString("jobState", j.state); out.putString("scope", j.scope); out.putString("reason", j.reason);
            out.putBoolean("scanComplete", j.scanComplete); out.putInt("discovered", j.discovered); out.putInt("processed", j.processed);
            out.putInt("verified", j.verified); out.putInt("responses", j.responses); out.putInt("gaps", j.gaps);
        }
        return out;
    }
    static synchronized void command(String action, String scope, boolean force, boolean wifiOnly) {
        boolean stopping = "pause".equals(action) || "cancel".equals(action);
        if (!stopping && !"start".equals(action) && !"resume".equals(action) && !"retry".equals(action))
            throw new IllegalArgumentException("Unknown language action");
        if ("start".equals(action) && !Arrays.asList("library", "downloads").contains(scope))
            throw new IllegalArgumentException("Unknown language scope");
        if (!stopping && language.isEmpty()) throw new IllegalStateException("请先保存一种音乐内容语言");
        final long epoch = ++policyEpoch;
        permitted = false;
        if (stopping) {
            ContentLanguageCache.Job target = job;
            runtimeState = "cancel".equals(action) ? "CANCELLED" : "PAUSED";
            worker.execute(() -> {
                if (target != null && target == job) {
                    target.state = "cancel".equals(action) ? "CANCELLED" : "PAUSED";
                    target.reason = "USER"; saveQuietly(target);
                }
            });
            return;
        }
        runtimeState = "QUEUED";
        worker.execute(() -> {
            try {
                if (!prepare()) return;
                final String selectedAccount, selectedLanguage;
                final long selectedRevision;
                ContentLanguageCache.Job running;
                synchronized (ContentLanguageRuntime.class) {
                    if (epoch != policyEpoch) return;
                    selectedAccount = account; selectedLanguage = language; selectedRevision = revision;
                    running = job;
                }
                if ("start".equals(action)) {
                    running = store.begin(selectedAccount, selectedLanguage, selectedRevision, scope, force);
                    running.wifiOnly = wifiOnly; store.save(running);
                } else {
                    if (running == null || !running.ticket.account.equals(selectedAccount)
                            || !running.ticket.language.equals(selectedLanguage) || running.ticket.revision != selectedRevision
                            || "CANCELLED".equals(running.state))
                        throw new IllegalStateException("SAVED_JOB_DOES_NOT_MATCH_SELECTION");
                    if ("retry".equals(action)) store.resetFailures(running);
                    running.wifiOnly = wifiOnly; store.save(running);
                }
                final ContentLanguageCache.Job target = running;
                synchronized (ContentLanguageRuntime.class) {
                    if (epoch != policyEpoch) return;
                    job = target; runningEpoch = epoch; permitted = true; runtimeState = target.state;
                }
                HostRuntime.log("CONTENT_REBUILD_STARTED", "scope=" + target.scope + " language=" + selectedLanguage + " build=" + BuildStamp.ID);
                new ContentLanguageCache.Runner(store, networkSource(target), t -> current(t, epoch), e -> {
                    synchronized (ContentLanguageRuntime.class) {
                        if (!current(target.ticket, epoch)) return;
                        ContentLanguageCache.Entry old = active.get(e.catalogId);
                        if (conflicts.contains(e.catalogId)) return;
                        if (old != null && !old.storefront.equals(e.storefront)) {
                            conflicts.add(e.catalogId); active.remove(e.catalogId);
                        } else active.put(e.catalogId, e);
                        runtimeState = "BUILDING";
                    }
                    refreshViews();
                }).run(target);
                synchronized (ContentLanguageRuntime.class) {
                    if (target == job && epoch == policyEpoch) { runtimeState = target.state; permitted = false; }
                }
                refreshViews();
                HostRuntime.log("CONTENT_REBUILD_CHECKPOINT", "state=" + target.state + " scanned=" + target.discovered
                    + " processed=" + target.processed + " verified=" + target.verified + " response_language_unknown=" + target.responses
                    + " gaps=" + target.gaps + " host_display_acceptance_unverified=true");
            } catch (Exception failure) {
                ContentLanguageCache.Job failed;
                String failedState;
                synchronized (ContentLanguageRuntime.class) {
                    if (epoch != policyEpoch) return;
                    permitted = false;
                    runtimeState = failure instanceof ContentLanguageCache.SpaceException ? "SPACE_EXHAUSTED"
                        : failure instanceof ResetPersistenceException ? "RESET_PERSIST_FAILED"
                        : failure instanceof ContentLanguageHostSource.AuthorizationRequiredException ? "AUTH_REQUIRED" : "FAILED";
                    error = failure.getClass().getSimpleName(); failedState = runtimeState; failed = job;
                    if (failed != null) { failed.state = failedState; failed.reason = error; }
                }
                if (failed != null) saveQuietly(failed);
                HostRuntime.log("CONTENT_REBUILD_FAILED", "state=" + failedState + " cause=" + failure.getClass().getSimpleName());
            }
        });
    }
    private static ContentLanguageCache.Source networkSource(ContentLanguageCache.Job running) {
        return new ContentLanguageCache.Source() {
            public String accountNamespace() throws Exception { return source.accountNamespace(); }
            public ContentLanguageCache.Page scan(String scope, String cursor, int limit) throws Exception {
                return ContentLanguageDisplayHooks.withOriginalValues(() -> source.scan(scope, cursor, limit));
            }
            public ContentLanguageCache.Result fetch(ContentLanguageCache.Item item, String tag, boolean force) throws Exception {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager) HostRuntime.context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
                android.net.Network n = cm == null ? null : cm.getActiveNetwork();
                android.net.NetworkCapabilities c = n == null ? null : cm.getNetworkCapabilities(n);
                boolean allowed = c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && (!running.wifiOnly || c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                        || c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET));
                if (!allowed) return ContentLanguageCache.Result.unavailable(item, tag, ContentLanguageCache.Outcome.WAITING_NETWORK);
                return ContentLanguageDisplayHooks.withOriginalValues(() -> source.fetch(item, tag, force));
            }
        };
    }
    private static boolean current(ContentLanguageCache.Ticket t, long expectedEpoch) {
        ContentLanguageCache.Job j = job;
        return permitted && expectedEpoch == policyEpoch && expectedEpoch == runningEpoch
            && j != null && j.ticket.jobId.equals(t.jobId) && account.equals(t.account)
            && language.equals(t.language) && revision == t.revision;
    }
    private static void saveQuietly(ContentLanguageCache.Job j) {
        if (store != null) try { store.save(j); } catch (Exception failure) { error = failure.getClass().getSimpleName(); }
    }
    private static void refreshViews() {
        long now = android.os.SystemClock.elapsedRealtime();
        long remaining = 750 - (now - lastRefresh);
        if (remaining <= 0) {
            lastRefresh = now; ContentLanguageDisplayHooks.refresh(); return;
        }
        // Keep a trailing request: dropping the last activation of a small job
        // would leave an already-bound view displaying its previous value forever.
        if (refreshPending.compareAndSet(false, true)) worker.schedule(() -> {
            refreshPending.set(false); refreshViews();
        }, remaining, TimeUnit.MILLISECONDS);
    }
}
