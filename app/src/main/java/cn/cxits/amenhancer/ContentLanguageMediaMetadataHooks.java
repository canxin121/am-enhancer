package cn.cxits.amenhancer;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Audited PlayerQueueItem -> Media3 metadata display boundary. It copies only the
 * title, recording artist and album fields. Playback identity, URI, duration,
 * artwork, queue ordering, extras, controls and playback state remain host-owned.
 * Ordinary model getters on player/sync workers still return original labels.
 */
final class ContentLanguageMediaMetadataHooks {
    private static final String PLAYER = "com.apple.android.music.player.";
    private static final String MODEL = "com.apple.android.music.playback.model.";
    private static final String PREFIX = "com.apple.android.music.playback.metadata.";
    private static final String CATALOG = PREFIX + "METADATA_KEY_MEDIA_ID";
    private static final String PID = PREFIX + "PERSISTENT_ID";
    private static final String TYPE = PREFIX + "MEDIA_ITEM_TYPE";
    private static final String QUEUE = PREFIX + "ITEM_QUEUE_ID";
    private static final ThreadLocal<RefreshWork> schedulingRefresh = new ThreadLocal<>();
    private static final ThreadLocal<RefreshWork> executingRefresh = new ThreadLocal<>();
    private static final List<RefreshWork> refreshWork = new ArrayList<>();
    private static final AtomicInteger staleRefreshes = new AtomicInteger();
    private static volatile boolean refreshGuardReady;
    private static final String EXECUTION = "cn.cxits.amenhancer.metadata.execution";
    private static final String PRIOR = "cn.cxits.amenhancer.metadata.prior";
    private static final String BEFORE = "cn.cxits.amenhancer.metadata.before";
    private static final List<WeakReference<Object>> managers = new ArrayList<>();
    private static final List<ProvenanceMiss> provenanceMisses = new ArrayList<>();
    private static final AtomicBoolean refreshPosted = new AtomicBoolean();
    private static final AtomicInteger projected = new AtomicInteger(), restored = new AtomicInteger();
    private static final AtomicInteger refreshRequests = new AtomicInteger(), failures = new AtomicInteger();
    private static final List<WeakReference<Object>> adapters = new ArrayList<>();
    private static final AtomicInteger queueReads = new AtomicInteger(), queueRebinds = new AtomicInteger();
    private static Class<?> metadataClass, itemClass, libraryClass, storeClass;
    private static Method metadataBuilder, currentItem, queueItem, queueId, itemType, itemCatalog, itemPid, itemCloud;
    private static Field metadataTitle, metadataArtist, metadataAlbum, metadataExtras;
    private static Field builderTitle, builderArtist, builderAlbum, builderExtras;
    private static Constructor<?> metadataConstructor;
    private static Field managerSession, managerHandler, sessionController, managerMedia, mediaMetadata;
    private static Method updateMetadata;
    private static Method[] itemLabels;
    private static boolean attempted, installed;

    private ContentLanguageMediaMetadataHooks() { }

    static synchronized void install(ClassLoader loader) {
        if (attempted) return;
        attempted = true;
        try {
            metadataClass = Class.forName("v3.v", false, loader);
            Class<?> builder = Class.forName("v3.v$a", false, loader);
            Class<?> queue = Class.forName(MODEL + "PlayerQueueItem", false, loader);
            itemClass = Class.forName(MODEL + "PlayerMediaItem", false, loader);
            libraryClass = Class.forName(MODEL + "LibraryMediaItem", false, loader);
            storeClass = Class.forName(MODEL + "StoreMediaItem", false, loader);
            Class<?> controller = Class.forName("com.apple.android.music.playback.controller.MediaPlayerController", false, loader);
            queueItem = method(queue, "getItem", itemClass);
            queueId = method(queue, "getPlaybackQueueId", long.class);
            itemType = method(itemClass, "getType", int.class);
            itemCatalog = method(itemClass, "getSubscriptionStoreId", String.class);
            itemPid = method(itemClass, "getPersistentId", long.class);
            itemCloud = method(itemClass, "getCloudLibraryUniversalId", String.class);
            itemLabels = new Method[]{method(itemClass,"getTitle",String.class),method(itemClass,"getArtistName",String.class),method(itemClass,"getAlbumTitle",String.class)};
            metadataBuilder = method(metadataClass, "a", builder);
            metadataConstructor = metadataClass.getConstructor(builder);
            metadataTitle = field(metadataClass, "a", CharSequence.class);
            metadataArtist = field(metadataClass, "b", CharSequence.class);
            metadataAlbum = field(metadataClass, "c", CharSequence.class);
            metadataExtras = field(metadataClass, "I", Bundle.class);
            builderTitle = field(builder, "a", CharSequence.class);
            builderArtist = field(builder, "b", CharSequence.class);
            builderAlbum = field(builder, "c", CharSequence.class);
            builderExtras = field(builder, "I", Bundle.class);
            String helperName = null;
            Method construct = null, toPlayback = null;
            for (String name : new String[] { "O", "P" }) {
                try {
                    Class<?> helper = Class.forName(PLAYER + name, false, loader);
                    Method f = method(helper, "f", metadataClass, controller, queue);
                    Method b = method(helper, "b", Class.forName("com.apple.android.music.model.PlaybackItem", false, loader), metadataClass);
                    if (!Modifier.isStatic(f.getModifiers()) || !Modifier.isStatic(b.getModifiers())) continue;
                    if (construct != null) throw new IllegalStateException("Ambiguous metadata boundary");
                    construct = f; toPlayback = b; helperName = name;
                } catch (NoSuchMethodException | ClassNotFoundException ignored) { }
            }
            if (construct == null) throw new IllegalStateException("Metadata boundary unavailable");
            installConstruct(construct);
            installRestore(toPlayback);
            installed = true;
            try { installQueue(loader, helperName.equals("O")); }
            catch (Throwable failure) { failure("queue_contract", failure); }
            try { installRefresh(loader, helperName.equals("O") ? "P" : "Q", controller, queue); }
            catch (Throwable failure) { failure("refresh_contract", failure); }
            ContentLanguageTrace.event("CONTENT_METADATA_CONTRACT","stage","installed","profile",helperName,"ready","true","visual_verified","false");
            HostRuntime.log("CONTENT_METADATA_INSTALLED", "boundary=player_queue_to_media3 actual_host_acceptance=false");
        } catch (Throwable failure) { failure("install", failure); }
    }

    private static void installConstruct(Method construct) {
        XposedBridge.hookMethod(construct, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                // Prevent pre-existing main-thread generic display hooks from
                // entering the host metadata's raw baseline in the first place.
                ContentLanguageDisplayHooks.enterOriginalValues();
                try {
                    if (ContentLanguageRuntime.isAuditedHost()) param.setObjectExtra(BEFORE, identity(param.args[1]));
                } catch (Throwable failure) { failure("identity", failure); }
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                ContentLanguageDisplayHooks.leaveOriginalValues();
                if (ContentLanguageDisplayHooks.originalValuesRequested()) return;
                if (!ContentLanguageRuntime.isAuditedHost()) {traceGuard("unaudited_host",null);return;}
                if (!ContentLanguageMetadataProvenance.ready()) {
                    if (!param.hasThrowable() && param.getResult() != null) try {
                        rememberProvenanceMiss(param.args[0], param.args[1], param.getObjectExtra(BEFORE));
                    } catch (Throwable failure) { failure("provenance_retry_identity", failure); }
                    traceGuard("provenance_unavailable",null);return;
                }
                if (param.hasThrowable() || param.getResult()==null) {traceGuard("host_error_or_empty_result",null);return;}
                try {
                    Object before = param.getObjectExtra(BEFORE);
                    Identity now = identity(param.args[1]);
                    if (!(before instanceof Identity) || !before.equals(now)) {traceGuard("identity_changed_around_host",now);return;}
                    Object raw = param.getResult();
                    if (!now.sameDisplayIdentity(identity((Bundle) metadataExtras.get(raw)))) {traceGuard("host_metadata_identity_mismatch",now);return;}
                    CharSequence[] originals = labels(raw);
                    long epoch = ContentLanguageRuntime.projectionGeneration();
                    // Constructing every queued MediaItem does not mean its row is
                    // visible. Only the current item demands here; other rows demand
                    // at their exact display binding when they enter the viewport.
                    if(currentItem!=null && param.args[0]!=null && currentItem.invoke(param.args[0])==param.args[1])
                        demand(now,strings(originals),true);
                    String[] values = ContentLanguageRuntime.lookupDisplayFields("songs", now.catalog, now.source,
                        text(originals[0]), text(originals[1]), text(originals[2]));
                    if (epoch != ContentLanguageRuntime.projectionGeneration() || !now.equals(identity(param.args[1]))) {traceGuard("identity_or_policy_changed_after_lookup",now);return;}
                    // Preserve host origin even on a cold cache miss. This envelope
                    // does not prove official names or library ownership: Runtime
                    // still validates the whole source group before any activation.
                    Object copy = copyProjected(raw, values, now, originals, epoch,true);
                    if (copy != raw) { param.setResult(copy); if(!Arrays.equals(strings(originals),values))projected.incrementAndGet(); }
                } catch (Throwable failure) { failure("project", failure); }
            }
        });
    }

    private static void installRestore(Method convert) {
        XposedBridge.hookMethod(convert, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!ContentLanguageRuntime.isAuditedHost() || param.args[0] == null) return;
                try {
                    ContentLanguageMetadataProvenance.Data data = proof(param.args[0]);
                    if (data == null) return;
                    Object raw = restore(param.args[0], data);
                    if (data.currentRun() && data.generation == ContentLanguageRuntime.projectionGeneration())
                        param.setObjectExtra(BEFORE, data);
                    if (raw != param.args[0]) {
                        param.args[0] = raw; restored.incrementAndGet();
                        ContentLanguageTrace.event("CONTENT_METADATA_RESTORE","stage","raw_conversion","resource",ContentLanguageTrace.ref("resource","songs:"+data.catalog),
                            "current",Boolean.toString(data.currentRun()),"display_epoch",Long.toString(data.generation));
                    }
                } catch (Throwable failure) { failure("restore", failure); }
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable()) return;
                Object saved = param.getObjectExtra(BEFORE);
                if (saved instanceof ContentLanguageMetadataProvenance.Data) {
                    ContentLanguageMetadataProvenance.Data data = (ContentLanguageMetadataProvenance.Data) saved;
                    ContentLanguageDisplayHooks.registerMetadataModel(param.getResult(), data.catalog, data.source,
                        data.original, data.generation);
                }
            }
        });
    }

    /** A copied/Binder/cold-start object proves its own original display group. */
    private static ContentLanguageMetadataProvenance.Data proof(Object metadata) throws Exception {
        Bundle extras = (Bundle) metadataExtras.get(metadata);
        Identity id = identity(extras);
        if (id == null || !extras.containsKey(ContentLanguageMetadataProvenance.EXTRA)) return null;
        ContentLanguageMetadataProvenance.Data data = ContentLanguageMetadataProvenance.open(extras.getString(ContentLanguageMetadataProvenance.EXTRA));
        if (data == null || id.queue != data.queue || id.pid != data.pid || !id.catalog.equals(data.catalog)
                || !Arrays.equals(strings(labels(metadata)), data.projected)) return null;
        return data;
    }

    private static Object restore(Object metadata, ContentLanguageMetadataProvenance.Data data) throws Exception {
        Object builder = metadataBuilder.invoke(metadata);
        builderTitle.set(builder, data.original[0]); builderArtist.set(builder, data.original[1]); builderAlbum.set(builder, data.original[2]);
        Bundle extras = new Bundle((Bundle) metadataExtras.get(metadata));
        extras.remove(ContentLanguageMetadataProvenance.EXTRA);
        builderExtras.set(builder, extras);
        return metadataConstructor.newInstance(builder);
    }

    private static Object copyProjected(Object metadata, String[] values, Identity id, CharSequence[] originals, long epoch) throws Exception {
        return copyProjected(metadata,values,id,originals,epoch,false);
    }
    private static Object copyProjected(Object metadata,String[] values,Identity id,CharSequence[] originals,long epoch,boolean preserveOrigin)throws Exception {
        if (!preserveOrigin && Arrays.equals(strings(originals), values)) {
            ContentLanguageTrace.event("CONTENT_METADATA_LOOKUP","resource",traceResource(id),"changed_mask","0","reason","unchanged_or_unavailable");return metadata;
        }
        if (!ContentLanguageMetadataProvenance.ready()) {traceGuard("provenance_unavailable",id);return metadata;}
        ContentLanguageMetadataProvenance.Data data = new ContentLanguageMetadataProvenance.Data(id.queue, id.catalog, id.pid,
            id.source, epoch, strings(originals), values);
        String sealed = ContentLanguageMetadataProvenance.seal(data);
        if (sealed == null || epoch != ContentLanguageRuntime.projectionGeneration()) {traceGuard(sealed==null?"provenance_seal_failed":"policy_changed_after_seal",id);return metadata;}
        Object builder = metadataBuilder.invoke(metadata);
        builderTitle.set(builder, values[0]); builderArtist.set(builder, values[1]); builderAlbum.set(builder, values[2]);
        Bundle extras = new Bundle((Bundle) metadataExtras.get(metadata));
        // Existing host keys are untouched. The only extra is this module's
        // authenticated display provenance, with opaque source alias and no key,
        // account value or credentials. Origin-only labels are not official proof.
        extras.putString(ContentLanguageMetadataProvenance.EXTRA, sealed);
        builderExtras.set(builder, extras);
        Object copy=metadataConstructor.newInstance(builder);
        ContentLanguageTrace.event("CONTENT_METADATA_LOOKUP","resource",traceResource(id),"changed_mask",Integer.toString(changedMask(strings(originals),values)),
            "stage","projected_copy","identity_match","true","visual_verified","false");
        return copy;
    }

    private static CharSequence[] labels(Object metadata) throws Exception {
        return new CharSequence[] {(CharSequence) metadataTitle.get(metadata), (CharSequence) metadataArtist.get(metadata),
            (CharSequence) metadataAlbum.get(metadata)};
    }
    private static String text(CharSequence value) { return value == null ? null : value.toString(); }
    private static String[] strings(CharSequence[] values) {
        return new String[] {text(values[0]), text(values[1]), text(values[2])};
    }

    private static Identity identity(Object queue) throws Exception {
        if (queue == null) return null;
        Object item = queueItem.invoke(queue);
        if (item == null || (item.getClass() != storeClass && item.getClass() != libraryClass)
                || ((Integer) itemType.invoke(item)).intValue() != 1) return null;
        String catalog = catalog(itemCatalog.invoke(item));
        if (catalog.isEmpty()) return null;
        long pid = ((Long) itemPid.invoke(item)).longValue();
        String cloud = (String) itemCloud.invoke(item);
        String source = pid == 0 ? cloudAlias(cloud) : "library:" + pid;
        if (pid == 0 && cloud != null && !cloud.isEmpty() && source == null) return null;
        if (source == null && item.getClass() == libraryClass) return null;
        return new Identity(((Long) queueId.invoke(queue)).longValue(), catalog, pid, source);
    }

    private static Identity identity(Bundle bundle) {
        if (bundle == null || !bundle.containsKey(CATALOG) || !bundle.containsKey(PID)
                || !bundle.containsKey(TYPE) || !bundle.containsKey(QUEUE) || bundle.getInt(TYPE) != 1) return null;
        String catalog = catalog(bundle.getString(CATALOG));
        if (catalog.isEmpty()) return null;
        long pid = bundle.getLong(PID);
        return new Identity(bundle.getLong(QUEUE), catalog, pid, pid == 0 ? null : "library:" + pid);
    }

    private static String catalog(Object value) {
        if (!(value instanceof String) || !((String) value).matches("[1-9][0-9]{0,19}") || ((String) value).matches("0+")) return "";
        return (String) value;
    }
    private static String cloudAlias(String value) {
        return value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,191}") ? null : "cloud:" + value;
    }

    private static final class Identity {
        final long queue, pid;
        final String catalog, source;
        Identity(long queue, String catalog, long pid, String source) {
            this.queue = queue; this.catalog = catalog; this.pid = pid; this.source = source;
        }
        boolean sameDisplayIdentity(Identity other) {
            return other != null && queue == other.queue && pid == other.pid && catalog.equals(other.catalog);
        }
        @Override public boolean equals(Object other) {
            return other instanceof Identity && sameDisplayIdentity((Identity) other) && Objects.equals(source, ((Identity) other).source);
        }
        @Override public int hashCode() { return Objects.hash(queue, pid, catalog, source); }
    }
    private static void installQueue(ClassLoader loader, boolean firstProfile) throws Exception {
        Class<?> adapter = Class.forName(firstProfile ? "Y8.a" : "a9.a", false, loader);
        Class<?> row = Class.forName(firstProfile ? "Z8.e" : "b9.e", false, loader);
        Class<?> media = Class.forName("v3.t", false, loader);
        Class<?> mediaBuilder = Class.forName("v3.t$b", false, loader);
        Method getRow = method(adapter, "A", Object.class, int.class);
        if (!getRow.getDeclaringClass().getName().equals("androidx.recyclerview.widget.v"))
            throw new NoSuchMethodException("Unexpected queue list contract");
        Field rowItem = field(row, "b", media), rowType = field(row.getSuperclass(), "a", int.class);
        Field mediaMetadata = field(media, "d", metadataClass);
        Method copyMedia = method(media, "a", mediaBuilder), buildMedia = method(mediaBuilder, "a", media);
        Field setMetadata = field(mediaBuilder, "k", metadataClass);
        Constructor<?> copyRow = row.getConstructor(media, int.class);
        XposedBridge.hookMethod(getRow, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!ContentLanguageRuntime.isAuditedHost() || Looper.myLooper() != Looper.getMainLooper()
                        || ContentLanguageDisplayHooks.originalValuesRequested() || param.hasThrowable()
                        || param.thisObject == null || param.thisObject.getClass() != adapter
                        || param.getResult() == null || param.getResult().getClass() != row) return;
                try {
                    rememberAdapter(param.thisObject);
                    Object originalRow = param.getResult();
                    Object originalItem = rowItem.get(originalRow);
                    Object metadata = mediaMetadata.get(originalItem);
                    Object projectedMetadata = projectExisting(metadata);
                    if (projectedMetadata == metadata) return;
                    Object builder = copyMedia.invoke(originalItem);
                    setMetadata.set(builder, projectedMetadata);
                    Object item = buildMedia.invoke(builder);
                    param.setResult(copyRow.newInstance(item, rowType.getInt(originalRow)));
                    queueReads.incrementAndGet();
                    ContentLanguageTrace.event("CONTENT_METADATA_QUEUE","stage","row_projected","changed","true","visual_verified","false");
                } catch (Throwable failure) { failure("queue_read", failure); }
            }
        });
    }

    static Object projectExisting(Object metadata) throws Exception {
        if(!installed||!ContentLanguageRuntime.isAuditedHost()||ContentLanguageDisplayHooks.originalValuesRequested()
                ||metadata==null||metadata.getClass()!=metadataClass)return metadata;
        Identity id = identity((Bundle) metadataExtras.get(metadata));
        if (id == null || !ContentLanguageMetadataProvenance.ready()) {traceGuard(id==null?"existing_identity_missing":"provenance_unavailable",id);return metadata;}
        ContentLanguageMetadataProvenance.Data data = proof(metadata);
        if(data==null && ((Bundle)metadataExtras.get(metadata)).containsKey(ContentLanguageMetadataProvenance.EXTRA)){
            traceGuard("invalid_display_provenance",id);return metadata;
        }
        Object raw = data == null ? metadata : restore(metadata, data);
        CharSequence[] originals = labels(raw);
        if(data!=null&&id.source!=null&&!ContentLanguageMetadataProvenance.matchesSource(data.source,id.source)){
            traceGuard("display_source_mismatch",id);return metadata;
        }
        String source = id.source!=null?id.source:data==null?null:data.source;
        // A PID-less object without signed provenance does not preserve whether
        // it originated as catalog or cloud-library content; do not invent that.
        if (data == null && source == null) {traceGuard("pidless_source_unverified",id);return metadata;}
        long epoch = ContentLanguageRuntime.projectionGeneration();
        Identity origin = new Identity(id.queue,id.catalog,id.pid,source);
        demand(origin,strings(originals),true);
        String[] values = ContentLanguageRuntime.lookupDisplayFields("songs", id.catalog, source,
            text(originals[0]), text(originals[1]), text(originals[2]));
        if (epoch != ContentLanguageRuntime.projectionGeneration()
                || !id.sameDisplayIdentity(identity((Bundle) metadataExtras.get(metadata)))) {traceGuard("existing_identity_or_policy_changed",id);return metadata;}
        if(Arrays.equals(strings(labels(metadata)),values))return metadata;
        return copyProjected(raw, values, origin, originals, epoch);
    }

    /** Memory-only acquisition signal; unknown provenance never reaches this call. */
    private static void demand(Identity id,String[] raw,boolean rendered){
        if(!ContentLanguageRuntime.isAuditedHost()||ContentLanguageDisplayHooks.originalValuesRequested())return;
        ContentLanguageRuntime.observeVisible("songs",id.catalog,id.source,raw,rendered);
    }

    private static void rememberAdapter(Object adapter) {
        synchronized (adapters) {
            for (int i = adapters.size() - 1; i >= 0; i--) {
                Object value = adapters.get(i).get();
                if (value == null) adapters.remove(i); else if (value == adapter) return;
            }
            if (adapters.size() >= 16) adapters.remove(0);
            adapters.add(new WeakReference<>(adapter));
            ContentLanguageTrace.event("CONTENT_METADATA_CAPTURE","source","queue_adapter","count",Integer.toString(adapters.size()));
        }
    }

    private static int refreshAdapters() {
        // The actual queue is a ListAdapter. A whole-list notification loses
        // its incremental/scroll behavior and restarts row artwork work. Only
        // current, identity-checked DataBinding label controls are refreshed.
        return ContentLanguageQueueDisplayHooks.refreshAttached();
    }

    private static void installRefresh(ClassLoader loader, String managerName, Class<?> controller, Class<?> queue) throws Exception {
        Class<?> manager = Class.forName(PLAYER + managerName, false, loader);
        Class<?> session = Class.forName(PLAYER + (managerName.equals("P") ? "k0" : "m0"), false, loader);
        managerSession = field(manager, "a", session);
        managerHandler = field(manager, "b", Handler.class);
        sessionController = field(session, "h", controller);
        currentItem = method(controller, "getCurrentItem", queue);
        updateMetadata = method(manager, "onMetadataUpdated", void.class, controller, queue);
        installRefreshGuard(loader, manager, controller, queue, managerName.equals("P") ? "I" : "F");
        Constructor<?> constructor = manager.getConstructor(session, Handler.class);
        XposedBridge.hookMethod(constructor, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable()) return;
                synchronized (managers) {
                    for (int i = managers.size() - 1; i >= 0; i--) if (managers.get(i).get() == null) managers.remove(i);
                    if (managers.size() >= 4) managers.remove(0);
                    managers.add(new WeakReference<>(param.thisObject));
                    ContentLanguageTrace.event("CONTENT_METADATA_CAPTURE","source","host_metadata_manager","count",Integer.toString(managers.size()));
                }
                if (ContentLanguageMetadataProvenance.ready()) retryProvenanceMisses();
            }
        });
    }

    private static final class RefreshWork {
        final Object manager, controller, item;
        final Identity identity;
        final long epoch;
        WeakReference<Object> coroutine;
        Object pendingMetadata, publication, baseMedia;
        String[] expected;
        RefreshWork(Object manager, Object controller, Object item, Identity identity, long epoch) {
            this.manager=manager;this.controller=controller;this.item=item;this.identity=identity;this.epoch=epoch;
        }
    }
    private static RefreshWork workFor(Object coroutine) {
        synchronized (refreshWork) {
            for (RefreshWork work : refreshWork) if (work.coroutine != null && work.coroutine.get() == coroutine) return work;
        }
        return null;
    }
    private static boolean current(RefreshWork work) throws Exception {
        if (work.epoch != ContentLanguageRuntime.projectionGeneration()) return rejectRefresh(work,"policy_changed");
        Object session = managerSession.get(work.manager);
        if (sessionController.get(session) != work.controller) return rejectRefresh(work,"controller_changed");
        Object item = currentItem.invoke(work.controller);
        if (item != work.item || !work.identity.equals(identity(item))) return rejectRefresh(work,"queue_identity_changed");
        Object media = managerMedia.get(work.manager);
        // The host clones this existing MediaItem before replacing its labels.
        // A current controller paired with yesterday's MediaItem is not safe:
        // the clone would retain the other resource's media identity and URI.
        if(media==null)return rejectRefresh(work,"manager_media_missing");
        if(work.publication!=null && work.publication!=media)return rejectRefresh(work,"publication_replaced");
        if(!work.identity.sameDisplayIdentity(identity((Bundle) metadataExtras.get(mediaMetadata.get(media)))))return rejectRefresh(work,"manager_media_identity_changed");
        return true;
    }

    /** Only module-origin refresh coroutines are gated. Natural host callbacks
     * are neither cancelled nor delayed by these hooks. */
    private static void installRefreshGuard(ClassLoader loader, Class<?> manager, Class<?> controller, Class<?> queue, String replaceName) throws Exception {
        Class<?> continuation = Class.forName("kotlin.coroutines.Continuation", false, loader);
        Class<?> coroutine = Class.forName(manager.getName() + "$g", false, loader);
        Class<?> unitType = Class.forName("kotlin.Unit", false, loader);
        Object unit = null;
        for (Field candidate : unitType.getDeclaredFields()) {
            if (candidate.getType() == unitType && Modifier.isStatic(candidate.getModifiers())) {
                if (unit != null) throw new IllegalStateException("Ambiguous coroutine Unit");
                candidate.setAccessible(true); unit = candidate.get(null);
            }
        }
        if (unit == null) throw new IllegalStateException("Missing coroutine Unit");
        final Object completed = unit;
        Constructor<?> constructor = coroutine.getConstructor(queue, manager, controller, continuation);
        Method create = method(coroutine, "create", continuation, Object.class, continuation);
        Method invoke = method(coroutine, "invokeSuspend", Object.class, Object.class);
        Class<?> media = Class.forName("v3.t", false, loader);
        managerMedia = field(manager, "j", media);
        mediaMetadata = field(media, "d", metadataClass);
        Method replace = method(manager, replaceName, void.class, media, int.class);
        Class<?> notification = Class.forName(manager.getName() + "$u", false, loader);
        Class<?> timeline = Class.forName(PLAYER + (replaceName.equals("I") ? "W0" : "Y0"), false, loader);
        Constructor<?> notificationConstructor = notification.getConstructor(manager, boolean.class, timeline, media, continuation);
        Method notificationCreate = method(notification, "create", continuation, Object.class, continuation);
        Method notificationInvoke = method(notification, "invokeSuspend", Object.class, Object.class);
        XposedBridge.hookMethod(constructor, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                RefreshWork work = schedulingRefresh.get();
                if (work == null || param.hasThrowable() || work.coroutine != null || param.args[0] != work.item
                        || param.args[1] != work.manager || param.args[2] != work.controller) return;
                synchronized (refreshWork) { if (refreshWork.contains(work)) work.coroutine = new WeakReference<>(param.thisObject); }
            }
        });
        XC_MethodHook transfer = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                RefreshWork work = workFor(param.thisObject);
                if (work == null || param.hasThrowable() || param.getResult() == null
                        || param.getResult().getClass() != param.thisObject.getClass()) return;
                synchronized (refreshWork) { work.coroutine = new WeakReference<>(param.getResult()); }
            }
        };
        XposedBridge.hookMethod(create, transfer);
        XposedBridge.hookMethod(notificationCreate, transfer);
        XposedBridge.hookMethod(invoke, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                RefreshWork work = workFor(param.thisObject);
                if (work == null) return;
                // Keep its bounded slot reserved until the second asynchronous
                // notification has run; never evict an in-flight provenance.
                synchronized (refreshWork) { work.coroutine = null; }
                try {
                    if (!current(work)) {
                        synchronized (refreshWork) { refreshWork.remove(work); }
                        staleRefreshes.incrementAndGet(); param.setResult(completed); return;
                    }
                    param.setObjectExtra(EXECUTION, work);
                    param.setObjectExtra(PRIOR, executingRefresh.get());
                    executingRefresh.set(work);
                } catch (Throwable failure) {
                    synchronized (refreshWork) { refreshWork.remove(work); }
                    staleRefreshes.incrementAndGet(); param.setResult(completed); failure("refresh_generation", failure);
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Object value = param.getObjectExtra(EXECUTION);
                if (!(value instanceof RefreshWork)) return;
                RefreshWork work = (RefreshWork) value;
                RefreshWork prior = (RefreshWork) param.getObjectExtra(PRIOR);
                if (prior == null) executingRefresh.remove(); else executingRefresh.set(prior);
                synchronized (refreshWork) { if (work.coroutine == null) refreshWork.remove(work); }
            }
        });
        XposedBridge.hookMethod(replace, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                RefreshWork work = executingRefresh.get();
                if (work == null || param.thisObject != work.manager) return;
                try {
                    // Recheck immediately before the host publishes its metadata,
                    // in addition to checking after asynchronous dispatch.
                    Object next = param.args[0];
                    if (!current(work) || next == null || !work.identity.sameDisplayIdentity(
                            identity((Bundle) metadataExtras.get(mediaMetadata.get(next))))) {
                        staleRefreshes.incrementAndGet(); param.setResult(null); return;
                    }
                    work.pendingMetadata = next;
                    ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","publication_allowed","resource",traceResource(work.identity),"current","true","visual_verified","false");
                    param.setObjectExtra(EXECUTION, work);
                } catch (Throwable failure) {
                    staleRefreshes.incrementAndGet(); param.setResult(null); failure("refresh_publish", failure);
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Object work = param.getObjectExtra(EXECUTION);
                if (work instanceof RefreshWork) ((RefreshWork) work).pendingMetadata = null;
            }
        });
        XposedBridge.hookMethod(notificationConstructor, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                RefreshWork work = executingRefresh.get();
                if (work == null || param.hasThrowable() || param.args[0] != work.manager
                        || work.pendingMetadata == null || param.args[3] != work.pendingMetadata) return;
                synchronized (refreshWork) {
                    if (refreshWork.contains(work) && work.coroutine == null) {
                        work.publication = param.args[3];
                        work.coroutine = new WeakReference<>(param.thisObject);
                    }
                }
            }
        });
        XposedBridge.hookMethod(notificationInvoke, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                RefreshWork work = workFor(param.thisObject);
                if (work == null) return;
                synchronized (refreshWork) { refreshWork.remove(work); }
                try {
                    if (!current(work)) { staleRefreshes.incrementAndGet(); param.setResult(completed); }
                    else ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","notification_allowed","resource",traceResource(work.identity),"current","true","visual_verified","false");
                } catch (Throwable failure) {
                    staleRefreshes.incrementAndGet(); param.setResult(completed); failure("refresh_notification", failure);
                }
            }
        });
        refreshGuardReady = true;
    }

    private static final class ProvenanceMiss {
        final WeakReference<Object> controller, item;
        final Identity identity;
        final long epoch;
        ProvenanceMiss(Object controller, Object item, Identity identity, long epoch) {
            this.controller=new WeakReference<>(controller);this.item=new WeakReference<>(item);
            this.identity=identity;this.epoch=epoch;
        }
    }
    private static void rememberProvenanceMiss(Object controller, Object item, Object before) throws Exception {
        if (controller == null || !(before instanceof Identity) || !before.equals(identity(item))) return;
        synchronized (provenanceMisses) {
            provenanceMisses.removeIf(old -> old.controller.get() == null || old.item.get() == null || old.controller.get() == controller);
            if (provenanceMisses.size() >= 4) provenanceMisses.remove(0);
            provenanceMisses.add(new ProvenanceMiss(controller,item,(Identity)before,ContentLanguageRuntime.projectionGeneration()));
        }
        // Close the race where preparation completed after the construct guard.
        if (ContentLanguageMetadataProvenance.ready()) retryProvenanceMisses();
    }
    /** One bounded retry, using the same host handler and publication guards as refresh(). */
    private static void retryProvenanceMisses() {
        if (!installed || !refreshGuardReady || updateMetadata == null || !ContentLanguageMetadataProvenance.ready()) return;
        final List<Object> instances = new ArrayList<>();
        synchronized (managers) {
            for (WeakReference<Object> reference : managers) {
                Object manager=reference.get();if(manager!=null)instances.add(manager);
            }
        }
        if (instances.isEmpty()) return;
        final List<ProvenanceMiss> missed;
        synchronized (provenanceMisses) {
            if (provenanceMisses.isEmpty()) return;
            missed=new ArrayList<>(provenanceMisses);provenanceMisses.clear();
        }
        for (Object manager : instances) try {
            Handler handler=(Handler)managerHandler.get(manager);
            boolean accepted=handler.post(() -> {
                try {
                    if (!ContentLanguageRuntime.isAuditedHost()) return;
                    Object session=managerSession.get(manager), controller=sessionController.get(session);
                    Object item=controller==null?null:currentItem.invoke(controller);
                    for (ProvenanceMiss miss : missed) {
                        if (miss.controller.get()!=controller) continue;
                        if (item==null || miss.item.get()!=item || miss.epoch!=ContentLanguageRuntime.projectionGeneration()
                                || !miss.identity.equals(identity(item)) || controller!=sessionController.get(session)) {
                            traceGuard("provenance_retry_stale",miss.identity);return;
                        }
                        dispatchRefresh(new RefreshWork(manager,controller,item,miss.identity,miss.epoch));
                        return;
                    }
                } catch (Throwable failure) { failure("provenance_retry",failure); }
            });
            ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage",accepted?"provenance_retry_posted":"provenance_retry_rejected","visual_verified","false");
        } catch (Throwable failure) { failure("provenance_retry_post",failure); }
    }
    /** Read on the host metadata handler. No HTTP, native scan, queue mutation,
     * callback replay or metadata publication when the current labels are equal. */
    private static boolean needsRefresh(RefreshWork work)throws Exception {
        if(!current(work)||!ContentLanguageRuntime.isAuditedHost()||!ContentLanguageMetadataProvenance.ready())return false;
        Object media=managerMedia.get(work.manager),metadata=mediaMetadata.get(media),item=queueItem.invoke(work.item);
        if(item==null)return false;
        String[] original=ContentLanguageDisplayHooks.withOriginalValues(()->new String[]{
            (String)itemLabels[0].invoke(item),(String)itemLabels[1].invoke(item),(String)itemLabels[2].invoke(item)});
        ContentLanguageMetadataProvenance.Data data=proof(metadata);
        if(data==null&&((Bundle)metadataExtras.get(metadata)).containsKey(ContentLanguageMetadataProvenance.EXTRA))return false;
        String[] publishedOriginal=data==null?strings(labels(metadata)):data.original;
        if(!Arrays.equals(original,publishedOriginal)){traceGuard("refresh_original_group_changed",work.identity);return false;}
        demand(work.identity,original,true);
        String[] target=ContentLanguageRuntime.lookupDisplayFields("songs",work.identity.catalog,work.identity.source,original[0],original[1],original[2]);
        if(!current(work)||media!=managerMedia.get(work.manager))return false;
        if(Arrays.equals(strings(labels(metadata)),target)){
            ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","skipped","reason","LABELS_UNCHANGED","resource",traceResource(work.identity));return false;
        }
        work.expected=target.clone();work.baseMedia=media;return true;
    }
    private static void dispatchRefresh(RefreshWork work) throws Exception {
        if(!needsRefresh(work))return;
        synchronized (refreshWork) {
            refreshWork.removeIf(old -> old.coroutine != null && old.coroutine.get() == null);
            for(RefreshWork old:refreshWork)if(old.manager==work.manager&&old.controller==work.controller&&old.item==work.item
                    &&old.epoch==work.epoch&&old.baseMedia==work.baseMedia&&old.identity.equals(work.identity)&&Arrays.equals(old.expected,work.expected)){
                ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","skipped","reason","SAME_PENDING_LABELS");return;
            }
            if (refreshWork.size() >= 32) {ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","skipped","reason","pending_limit","count",Integer.toString(refreshWork.size()));return;}
            refreshWork.add(work);
        }
        RefreshWork prior = schedulingRefresh.get(); schedulingRefresh.set(work);
        try {
            updateMetadata.invoke(work.manager, work.controller, work.item); refreshRequests.incrementAndGet();
            ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","host_callback_returned","resource",traceResource(work.identity),"visual_verified","false");
        }
        finally {
            if (prior == null) schedulingRefresh.remove(); else schedulingRefresh.set(prior);
            if (work.coroutine == null) synchronized (refreshWork) { refreshWork.remove(work); }
        }
    }

    private static final java.util.concurrent.atomic.AtomicLong metadataRefreshSerial = new java.util.concurrent.atomic.AtomicLong();

    static int refresh() {
        if (!installed || !ContentLanguageRuntime.isAuditedHost()) {ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","skipped","reason","contract_or_audit_unavailable");return 0;}
        int adapterRequests = refreshAdapters();
        metadataRefreshSerial.incrementAndGet();
        return refreshMetadata(adapterRequests);
    }

    private static int refreshMetadata(int adapterRequests) {
        if (!installed || !ContentLanguageRuntime.isAuditedHost()) return adapterRequests;
        if (updateMetadata == null || !refreshGuardReady || !refreshPosted.compareAndSet(false, true)) {
            ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","skipped","reason",updateMetadata==null?"update_contract_missing":!refreshGuardReady?"guard_unavailable":"coalesced","count",Integer.toString(adapterRequests));return adapterRequests;
        }
        final long requested = metadataRefreshSerial.get();
        List<Object> instances = new ArrayList<>();
        synchronized (managers) {
            for (WeakReference<Object> reference : managers) {
                Object instance = reference.get(); if (instance != null) instances.add(instance);
            }
        }
        if (instances.isEmpty()) { finishMetadataRefresh(requested);ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","skipped","reason","no_observed_managers","count",Integer.toString(adapterRequests));return adapterRequests; }
        AtomicInteger pending = new AtomicInteger(instances.size());
        int posted = 0;
        for (Object manager : instances) {
            try {
                Handler handler = (Handler) managerHandler.get(manager);
                boolean accepted = handler.post(() -> {
                    try {
                        if (!ContentLanguageRuntime.isAuditedHost()) return;
                        Object session = managerSession.get(manager);
                        Object controller = sessionController.get(session);
                        Object current = controller == null ? null : currentItem.invoke(controller);
                        if (current != null && controller == sessionController.get(session)) {
                            // Only the host's metadata callback is dispatched, on
                            // its own handler. No playback or queue mutation API.
                            Identity id = identity(current);
                            if (id == null) {traceGuard("refresh_identity_missing",null);return;}
                            dispatchRefresh(new RefreshWork(manager, controller, current, id, ContentLanguageRuntime.projectionGeneration()));
                        }
                    } catch (Throwable failure) { failure("refresh", failure); }
                    finally { if (pending.decrementAndGet() == 0) finishMetadataRefresh(requested); }
                });
                if (accepted) posted++;
                else if (pending.decrementAndGet() == 0) finishMetadataRefresh(requested);
            } catch (Throwable failure) {
                if (pending.decrementAndGet() == 0) finishMetadataRefresh(requested);
                failure("refresh_post", failure);
            }
        }
        ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","posted","count",Integer.toString(posted),"total",Integer.toString(instances.size()),"visual_verified","false");
        return posted + adapterRequests;
    }

    private static void finishMetadataRefresh(long requested) {
        refreshPosted.set(false);
        // A cache activation can arrive after a running handler read the fields.
        // Repeat only the metadata check, on the host handlers, without replaying rows.
        if (requested != metadataRefreshSerial.get()) refreshMetadata(0);
    }

    private static Method method(Class<?> owner, String name, Class<?> result, Class<?>... parameters) throws Exception {
        Method method = owner.getMethod(name, parameters);
        if (method.getReturnType() != result) throw new NoSuchMethodException(name);
        method.setAccessible(true); return method;
    }
    private static Field field(Class<?> owner, String name, Class<?> type) throws Exception {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != type || Modifier.isStatic(field.getModifiers())) throw new NoSuchFieldException(name);
        field.setAccessible(true); return field;
    }
    /** Runtime preparation calls this on its worker, never from a display getter. */
    static void prepareProvenance(File root) {
        boolean wasReady = ContentLanguageMetadataProvenance.ready();
        try {
            ContentLanguageMetadataProvenance.prepare(root);
            boolean ready = ContentLanguageMetadataProvenance.ready();
            if (!wasReady || !ready) ContentLanguageTrace.event("CONTENT_METADATA_CONTRACT","stage","provenance_prepared","ready",Boolean.toString(ready));
            if (!wasReady && ready) retryProvenanceMisses();
        }
        catch (Exception failure) { failure("provenance_storage", failure); }
    }

    static String diagnostics() {
        return "provenance_ready=" + ContentLanguageMetadataProvenance.ready() + " installed=" + installed + " projections=" + projected.get() + " raw_restores=" + restored.get()
            + " refresh_requests=" + refreshRequests.get() + " guarded_refresh=" + refreshGuardReady + " stale_refreshes=" + staleRefreshes.get()
            + " queue_projections=" + queueReads.get() + " queue_rebinds=" + queueRebinds.get()
            + " errors=" + failures.get() + " host_acceptance=unverified";
    }
    private static String traceResource(Identity id) {return id==null?"none":ContentLanguageTrace.ref("resource","songs:"+id.catalog);}
    private static int changedMask(String[] original,String[] projected) {
        int mask=0;for(int i=0;i<3;i++)if(!Objects.equals(original[i],projected[i]))mask|=1<<i;return mask;
    }
    private static void traceGuard(String reason,Identity id) {
        ContentLanguageTrace.event("CONTENT_METADATA_GUARD","reason",reason,"resource",traceResource(id),"current","false");
    }
    private static boolean rejectRefresh(RefreshWork work,String reason) {
        ContentLanguageTrace.event("CONTENT_METADATA_REFRESH","stage","rejected","reason",reason,"resource",traceResource(work.identity),
            "display_epoch",Long.toString(work.epoch),"current","false");return false;
    }
    private static void failure(String stage, Throwable cause) {
        if (cause instanceof java.lang.reflect.InvocationTargetException && cause.getCause() != null) cause = cause.getCause();
        if (cause instanceof VirtualMachineError || cause instanceof ThreadDeath) throw (Error) cause;
        ContentLanguageTrace.failure("metadata_"+stage,cause);
        if (failures.getAndIncrement() < 6) HostRuntime.log("CONTENT_METADATA_SKIPPED", "stage=" + stage + " cause=" + cause.getClass().getSimpleName());
    }
}
