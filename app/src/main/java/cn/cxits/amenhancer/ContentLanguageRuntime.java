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
    private static volatile long revision = -1, policyEpoch, displayEpoch;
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
            if (!next.equals(language)) displayEpoch++;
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
        ContentLanguageLyricsHooks.invalidateAccount();
        account = ""; permitted = false; clearSnapshot(); policyEpoch++; displayEpoch++;
        runtimeState = "ACCOUNT_CHANGED";
        scheduleMaintenance();
    }
    static void invalidateLibrary() {
        // The native reset hook needs a durable intent before the host can reset and
        // immediately die. Keep that small fsync outside the Runtime/UI monitor.
        synchronized (ContentLanguageRuntime.class) {
            ContentLanguageLyricsHooks.invalidateAccount();
            libraryResetPending.set(true); libraryIncarnation = "";
            account = ""; permitted = false; clearSnapshot(); policyEpoch++; displayEpoch++;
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
        final String targetLanguage, targetJobLanguage;
        synchronized (ContentLanguageRuntime.class) {
            epoch = policyEpoch; targetLanguage = language; targetJobLanguage = jobLanguage(); targetRevision = revision;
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
        if (targetLanguage.isEmpty() && !ContentLanguageLyricsHooks.enabled()) {
            synchronized (ContentLanguageRuntime.class) {
                if (epoch != policyEpoch) return false;
                permitted = false; clearSnapshot(); runtimeState = "ORIGINAL_DISPLAY";
            }
            refreshViews(); return true;
        }
        if (store == null) store = new ContentLanguageCache.Store(storageRoot(), ContentLanguageCache.DEFAULT_LIMIT);
        // Initialization can fail after the store was acquired; retry source creation
        // independently instead of retaining a permanently null source.
        ContentLanguageMediaMetadataHooks.prepareProvenance(storageRoot());
        if (source == null) {
            String salt = store.installationSalt(); libraryIncarnation = store.libraryIncarnation();
            source = new ContentLanguageHostSource(loader, salt, new File(storageRoot(), "inventory"));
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
                displayEpoch++;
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
        boolean damagedCheckpoint=false;
        if (needsJob) {
            ContentLanguageCache.Job saved;
            try { saved=store.current(); }
            catch(ContentLanguageCache.InventoryCheckpointException damaged) { saved=null;damagedCheckpoint=true; }
            if (saved != null && saved.ticket.account.equals(actual) && saved.ticket.language.equals(targetJobLanguage)
                    && saved.ticket.revision == targetRevision) {
                restored = saved;
                if (!ContentLanguageCache.terminal(restored.state) && !"INVENTORY_CHANGED".equals(restored.state)) {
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
            if (!permitted) runtimeState = job == null || !job.ticket.language.equals(targetJobLanguage)
                || job.ticket.revision != targetRevision ? "READY" : job.state;
            error = "";
            if(damagedCheckpoint) { runtimeState="INVENTORY_CHANGED";error="COMMITTED_INVENTORY_MISSING"; }
        }
        ContentLanguageLyricsHooks.ready(storageRoot(), actual, epoch);
        refreshViews();
        return true;
    }
    static long projectionGeneration() { return displayEpoch; }
    private static String jobLanguage() { return language.isEmpty() ? "lyrics-only" : language; }
    static String lookup(String catalogId, String field, String original) { return lookupResource("songs", catalogId, field, original); }
    static String lookupResource(String type, String catalogId, String field, String original) {
        return project(ContentLanguageCache.identityKey(type, catalogId), null, field, original, false);
    }
    static String lookupLibraryResource(String type, String catalogId, String sourceId, String field, String original) {
        return project(ContentLanguageCache.identityKey(type, catalogId), sourceId, field, original, true);
    }
    static String[] lookupDisplayFields(String type, String catalogId, String sourceId, String title, String artist, String album) {
        String[] original = {title, artist, album}; long epoch = policyEpoch;
        if (catalogId == null || language.isEmpty() || account.isEmpty()) return original;
        ContentLanguageCache.Entry e = active.get(ContentLanguageCache.identityKey(type, catalogId));
        if (e == null || !account.equals(e.account) || !language.equals(e.language)) return original;
        if ((sourceId != null && !allowsSource(e, sourceId)) || e.originalTitle.isEmpty()
            || !Objects.equals(e.originalTitle, title == null ? "" : title) || !Objects.equals(e.originalArtist, artist == null ? "" : artist) || !Objects.equals(e.originalAlbum, album == null ? "" : album)) return original;
        String[] translated = {e.field("title", title), e.field("artist", artist), e.field("album", album)};
        if (epoch != policyEpoch) return original;
        if (!Arrays.equals(original, translated)) projectionHits.incrementAndGet();
        return translated;
    }
    static String lookupLibrary(String catalogId, String sourceId, String field, String original) {
        return lookupLibraryResource("songs", catalogId, sourceId, field, original);
    }
    private static String project(String catalogId, String sourceId, String field, String original, boolean library) {
        long epoch = policyEpoch;
        if (catalogId == null || language.isEmpty() || account.isEmpty()) return original;
        Map<String, ContentLanguageCache.Entry> snapshot = active;
        ContentLanguageCache.Entry e = snapshot.get(catalogId);
        if (e == null || !account.equals(e.account) || !language.equals(e.language)) return original;
        if (library && (!allowsSource(e, sourceId) || !e.acceptsOriginal(field, original))) return original;
        String value = e.field(field, original);
        if (epoch != policyEpoch) return original;
        if (!Objects.equals(value, original)) projectionHits.incrementAndGet();
        return value;
    }
    private static boolean allowsSource(ContentLanguageCache.Entry entry, String sourceId) {
        if (sourceId == null) return false;
        if (!sourceId.startsWith("opaque:")) return entry.allowsSource(sourceId);
        for (String alias : entry.sourceIds) if (ContentLanguageMetadataProvenance.matchesSource(sourceId, alias)) return true;
        return false;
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
        out.putBundle("lyrics", ContentLanguageLyricsHooks.status());
        out.putInt("loadedRecords", active.size());
        ContentLanguageCache.Store disk = store;
        if (disk != null) { out.putLong("bytes", disk.bytes()); out.putLong("quota", disk.quota()); out.putString("storageWarning",disk.maintenanceWarning()); }
        ContentLanguageCache.Job j = job;
        if (j != null && j.ticket.account.equals(account) && j.ticket.language.equals(jobLanguage())) {
            out.putString("jobState", j.state); out.putString("scope", j.scope); out.putString("reason", j.reason);
            out.putBoolean("scanComplete", j.scanComplete); out.putInt("discovered", j.discovered); out.putInt("processed", j.processed);
            out.putInt("verified", j.verified); out.putInt("responses", j.responses); out.putInt("gaps", j.gaps);
            out.putInt("lyricProcessed", j.lyricProcessed); out.putInt("lyricAvailable", j.lyricAvailable); out.putInt("lyricGaps", j.lyricGaps);
        }
        return out;
    }
    static synchronized void command(String action, String scope, boolean force, boolean wifiOnly) {
        boolean stopping = "pause".equals(action) || "cancel".equals(action);
        if (!stopping && !"start".equals(action) && !"resume".equals(action) && !"retry".equals(action) && !"clear".equals(action))
            throw new IllegalArgumentException("Unknown language action");
        if ("start".equals(action) && !ContentLanguageSourcePolicy.validScope(scope))
            throw new IllegalArgumentException("Unknown language scope");
        if (!stopping && language.isEmpty() && !ContentLanguageLyricsHooks.enabled()) throw new IllegalStateException("请先保存一种音乐内容语言");
        final long epoch = ++policyEpoch;
        permitted = false;
        if (stopping) {
            ContentLanguageCache.Job target = job;
            runtimeState = "cancel".equals(action) ? "CANCELLING" : "PAUSING";
            worker.execute(() -> {
                try {
                    Map<String,ContentLanguageCache.Job> pending=new LinkedHashMap<>();
                    if(target!=null)pending.put(target.ticket.jobId,target);
                    if(store!=null) { ContentLanguageCache.Job durable=store.current();if(durable!=null)pending.put(durable.ticket.jobId,durable); }
                    for(ContentLanguageCache.Job stoppingJob:pending.values()) {
                        stoppingJob.state="cancel".equals(action)?"CANCELLED":"PAUSED";stoppingJob.reason="USER";
                        store.save(stoppingJob);
                        if(job!=null&&job.ticket.jobId.equals(stoppingJob.ticket.jobId))job=stoppingJob;
                    }
                    synchronized(ContentLanguageRuntime.class) { if(epoch==policyEpoch)runtimeState="cancel".equals(action)?"CANCELLED":"PAUSED"; }
                }catch(Exception failure) {
                    synchronized(ContentLanguageRuntime.class) { if(epoch==policyEpoch){runtimeState="FAILED";error="STOP_CHECKPOINT_"+failure.getClass().getSimpleName();} }
                }
            });
            return;
        }
        runtimeState = "QUEUED";
        worker.execute(() -> {
            ContentLanguageCache.Job attempted = null;
            try {
                if (!prepare()) return;
                final String selectedAccount, selectedLanguage;
                final long selectedRevision;
                ContentLanguageCache.Job running;
                synchronized (ContentLanguageRuntime.class) {
                    if (epoch != policyEpoch) return;
                    selectedAccount = account; selectedLanguage = jobLanguage(); selectedRevision = revision;
                    running = job;
                }
                if("clear".equals(action)) {
                    clearSelected(epoch,selectedAccount,selectedLanguage,selectedRevision);
                    return;
                }
                if ("start".equals(action)) {
                    running = store.begin(selectedAccount, selectedLanguage, selectedRevision, scope, force);
                    attempted = running;
                    running.wifiOnly = wifiOnly; store.save(running);
                } else {
                    if (running == null || !running.ticket.account.equals(selectedAccount)
                            || !running.ticket.language.equals(selectedLanguage) || running.ticket.revision != selectedRevision
                            || "CANCELLED".equals(running.state) || "INVENTORY_CHANGED".equals(running.state))
                        throw new IllegalStateException("SAVED_JOB_DOES_NOT_MATCH_SELECTION");
                    attempted = running;
                    if ("retry".equals(action)) store.resetFailures(running);
                    running.wifiOnly = wifiOnly; store.save(running);
                }
                final ContentLanguageCache.Job target = running;
                boolean superseded;
                synchronized (ContentLanguageRuntime.class) {
                    superseded = epoch != policyEpoch;
                    if (!superseded) { job = target; runningEpoch = epoch; permitted = true; runtimeState = target.state; }
                }
                if (superseded) {
                    // begin() has already durably published this new job pointer.
                    // A cancellation that raced that write must survive cold restore.
                    target.state="CANCELLED"; target.reason="SUPERSEDED_BEFORE_START"; store.save(target); return;
                }
                if("start".equals(action))source.beginInventory();
                HostRuntime.log("CONTENT_REBUILD_STARTED", "scope=" + redactedScope(target.scope) + " language=" + selectedLanguage + " build=" + BuildStamp.ID);
                new ContentLanguageCache.Runner(store, networkSource(target, epoch), t -> current(t, epoch), e -> {
                    synchronized (ContentLanguageRuntime.class) {
                        if (!current(target.ticket, epoch)) return;
                        ContentLanguageCache.Entry old = active.get(e.identityKey());
                        if (conflicts.contains(e.identityKey())) return;
                        if (old != null && !old.storefront.equals(e.storefront)) {
                            conflicts.add(e.identityKey()); active.remove(e.identityKey());
                        } else active.put(e.identityKey(), e);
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
                    runtimeState = "clear".equals(action) ? "CACHE_CLEAR_PARTIAL"
                        : (failure instanceof ContentLanguageCache.SpaceException || failure instanceof ContentLanguageLyricsCache.SpaceException || failure instanceof ContentLanguageInventoryIndex.SpaceException) ? "SPACE_EXHAUSTED"
                        : failure instanceof ContentLanguageCache.InventoryCheckpointException || failure instanceof ContentLanguageInventoryIndex.ChangedException || failure instanceof ContentLanguageHostSource.InventoryChangedException ? "INVENTORY_CHANGED"
                        : failure instanceof ContentLanguageInventoryIndex.LimitException ? "INVENTORY_LIMIT"
                        : failure instanceof ResetPersistenceException ? "RESET_PERSIST_FAILED"
                        : failure instanceof ContentLanguageHostSource.AuthorizationRequiredException ? "AUTH_REQUIRED" : "FAILED";
                    error = failure.getClass().getSimpleName(); failedState = runtimeState;
                    failed = attempted != null ? attempted : job;
                    if (attempted != null) job = attempted;
                    if (failed != null) { failed.state = failedState; failed.reason = error; }
                }
                if (failed != null) saveQuietly(failed);
                HostRuntime.log("CONTENT_REBUILD_FAILED", "state=" + failedState + " cause=" + failure.getClass().getSimpleName());
            }
        });
    }
    private static void clearSelected(long epoch,String selectedAccount,String selectedLanguage,long selectedRevision)throws Exception {
        ContentLanguageCache.Ticket ticket=new ContentLanguageCache.Ticket(selectedAccount,selectedLanguage,selectedRevision,UUID.randomUUID().toString());
        ContentLanguageCache.Guard guard=t->ticket.jobId.equals(t.jobId) && epoch==policyEpoch && selectedAccount.equals(account)
            && selectedLanguage.equals(jobLanguage()) && selectedRevision==revision;
        if(!guard.current(ticket))return;
        ContentLanguageCache.Job saved;
        try{saved=store.current();}catch(ContentLanguageCache.InventoryCheckpointException damaged){saved=null;}
        if(saved!=null&&saved.ticket.account.equals(selectedAccount)&&saved.ticket.language.equals(selectedLanguage)) {
            saved.state="CANCELLED";saved.reason="USER_CLEARED_SELECTED_CACHE";store.save(saved);
        }
        synchronized(ContentLanguageRuntime.class) {
            if(!guard.current(ticket))return;
            clearSnapshot();job=null;permitted=true;runtimeState="CLEARING_CACHE";
        }
        refreshViews();
        store.clearSelected(ticket,guard);
        ContentLanguageLyricsHooks.clearSelected(storageRoot(),selectedAccount,epoch,guard,ticket);
        synchronized(ContentLanguageRuntime.class) {
            if(!guard.current(ticket))return;
            clearSnapshot();permitted=false;runtimeState="CACHE_CLEARED";error="";
        }
        refreshViews();
    }
    private static ContentLanguageCache.Source networkSource(ContentLanguageCache.Job running, long expectedEpoch) {
        return new ContentLanguageCache.Source() {
            public String accountNamespace() throws Exception { return source.accountNamespace(); }
            public ContentLanguageCache.Page scan(String scope, String cursor, int limit) throws Exception {
                if (ContentLanguageSourcePolicy.requiresNetworkScan(scope, cursor) && !networkAllowed(running))
                    throw new ContentLanguageCache.WaitingNetworkException();
                return ContentLanguageDisplayHooks.withOriginalValues(() -> source.scan(scope, cursor, limit));
            }
            public ContentLanguageCache.Result fetch(ContentLanguageCache.Item item, String tag, boolean force) throws Exception {
                if ("lyrics-only".equals(running.ticket.language))
                    return ContentLanguageCache.Result.unavailable(item, tag, ContentLanguageCache.Outcome.NOT_REQUESTED);
                if (!networkAllowed(running)) return ContentLanguageCache.Result.unavailable(item, tag, ContentLanguageCache.Outcome.WAITING_NETWORK);
                return ContentLanguageDisplayHooks.withOriginalValues(() -> source.fetch(item, tag, force));
            }
            public void inventoryComplete(Set<String> presentSongSources) throws Exception {
                ContentLanguageLyricsHooks.reconcileInventory(presentSongSources,t->current(t,expectedEpoch),running.ticket);
            }
            public void validateInventory(String scope,String cursor) throws Exception {
                ContentLanguageDisplayHooks.withOriginalValues(()->{source.validateInventory(scope,cursor);return null;});
            }
            public ContentLanguageCache.Outcome afterItem(ContentLanguageCache.Item item, ContentLanguageCache.Result metadata, boolean force) throws Exception {
                boolean baselineUnverified = metadata.outcome == ContentLanguageCache.Outcome.BASELINE_UNVERIFIED;
                ContentLanguageCache.Item lyricItem = metadata.outcome == ContentLanguageCache.Outcome.UNMATCHED
                    || metadata.outcome == ContentLanguageCache.Outcome.CUSTOM_PRESERVED
                    || baselineUnverified
                    ? new ContentLanguageCache.Item(item.sourceId, item.catalogId, item.storefront, item.downloaded, true,
                        item.originalTitle, item.originalArtist, item.originalAlbum, item.resourceType) : item;
                ContentLanguageCache.Outcome lyrics = ContentLanguageDisplayHooks.withOriginalValues(() -> ContentLanguageLyricsHooks.rebuild(source, lyricItem, force,
                    networkAllowed(running), t -> current(t, expectedEpoch), running.ticket));
                // A missing official baseline withdraws any previous lyric alias
                // immediately, but remains retryable rather than claiming custom tags.
                return baselineUnverified && lyrics != null && "songs".equals(item.resourceType)
                    ? ContentLanguageCache.Outcome.BASELINE_UNVERIFIED : lyrics;
            }
        };
    }
    private static boolean networkAllowed(ContentLanguageCache.Job running) {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) HostRuntime.context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
        android.net.Network n = cm == null ? null : cm.getActiveNetwork();
        android.net.NetworkCapabilities c = n == null ? null : cm.getNetworkCapabilities(n);
        return c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            && (!running.wifiOnly || c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                || c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET));
    }
    private static boolean current(ContentLanguageCache.Ticket t, long expectedEpoch) {
        ContentLanguageCache.Job j = job;
        return permitted && expectedEpoch == policyEpoch && expectedEpoch == runningEpoch
            && j != null && j.ticket.jobId.equals(t.jobId) && account.equals(t.account)
            && jobLanguage().equals(t.language) && revision == t.revision;
    }
    private static String redactedScope(String value) {
        if (value != null && value.startsWith("selected:")) { int end=value.indexOf(':',9); return end<0?"selected":value.substring(0,end)+":{resource}"; }
        return value;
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
