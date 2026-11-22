package cn.cxits.amenhancer;

import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Constructor;
import java.lang.reflect.Member;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Objects;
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
    private static final ThreadLocal<CatalogArtistFrame> catalogArtistFrame = new ThreadLocal<>();
    private static volatile Method notifyChange, entityAttributes;
    private static volatile Class<?> songClass;
    private static Method[] songLabels;
    private static final Map<Class<?>, Identity> contentIdentities = new HashMap<>();
    private static final Map<Class<?>, Identity> entityIdentities = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<Class<?>, HeaderAccess> headerAccess = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<Class<?>, HeaderAccess> visibleAccess = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<Class<?>, RepresentativeAccess> representativeAccess = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<Class<?>, Method> observedTypes = new HashMap<>();
    private static final Set<Member> originalGuards = new HashSet<>();
    private static final List<ModelOrigin> modelOrigins = new ArrayList<>();
    private static final String BEFORE_KEY = "cn.cxits.amenhancer.content.before";
    private static int installed;
    private static boolean attempted;
    private static boolean representativeAttempted;

    private ContentLanguageDisplayHooks() {}

    /** Called only after the independent 6.5.3 render-profile gate. The native
     * converter can display a sole member's title on an album card. This hint
     * identifies that current shape; it grants no song or album source proof. */
    static synchronized void installRepresentative653(ClassLoader loader) {
        if(representativeAttempted)return;representativeAttempted=true;
        try {
            Class<?> nativeAlbum=Class.forName(MODEL+"AlbumCollectionItem",false,loader);
            Class<?> nativeConcrete=Class.forName(MODEL+"Album",false,loader);
            if(!nativeAlbum.isAssignableFrom(nativeConcrete))throw new IllegalStateException("Unexpected native album ancestry");
            RepresentativeAccess nativeAccess=new RepresentativeAccess(null,null,
                getter(nativeAlbum,"getItemCount",int.class),getter(nativeAlbum,"getRepresentativeItemPersistentID",long.class));
            String prefix="com.apple.android.music.mediaapi.models.";
            Class<?> entity=Class.forName(prefix+"MediaEntity",false,loader);
            Class<?> album=Class.forName(prefix+"LibraryAlbum",false,loader);
            Class<?> library=Class.forName(prefix+"internals.LibraryAttributes",false,loader);
            Class<?> attributes=Class.forName(prefix+"internals.AlbumLibraryAttributes",false,loader);
            if(!entity.isAssignableFrom(album)||!library.isAssignableFrom(attributes))throw new IllegalStateException("Unexpected library album ancestry");
            RepresentativeAccess entityAccess=new RepresentativeAccess(getter(entity,"getLibraryAttributes",library),attributes,
                getter(attributes,"getLibraryItemCount",int.class),getter(attributes,"getRepresentativeItemPersistentId",long.class));
            // Publish only a complete audited member set. A missing optional
            // contract leaves ordinary album identities and projections intact.
            representativeAccess.put(nativeAlbum,nativeAccess);
            representativeAccess.put(nativeConcrete,nativeAccess);
            representativeAccess.put(album,entityAccess);
        } catch(Throwable failure){reportFailure("representative_album_contract",failure);}
    }
    private static final class RepresentativeAccess {
        final Method attributes,count,persistent;
        final Class<?> attributesClass;
        RepresentativeAccess(Method attributes,Class<?> attributesClass,Method count,Method persistent){
            this.attributes=attributes;this.attributesClass=attributesClass;this.count=count;this.persistent=persistent;
        }
        long read(Object owner)throws Exception {
            Object value=attributes==null?owner:attributes.invoke(owner);
            if(value==null||(attributesClass!=null&&value.getClass()!=attributesClass)
                    ||((Integer)count.invoke(value)).intValue()!=1)return 0;
            return ((Long)persistent.invoke(value)).longValue();
        }
    }
    private static long representativePersistentId(Object owner)throws Exception {
        RepresentativeAccess access=owner==null?null:representativeAccess.get(owner.getClass());
        return access==null?0:access.read(owner);
    }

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
            songLabels = new Method[] {getter(content, "getTitle", String.class),
                getter(base, "getArtistName", String.class), getter(base, "getCollectionName", String.class)};
            observedTypes.put(song, notify);
            Identity identity = owner -> owner != null && owner.getClass() == song
                && ((Integer) type.invoke(owner)).intValue() == 1
                ? libraryKey(owner, id, persistent) : null;
            contentIdentities.put(song, identity);
            hook(getter(content, "getTitle", String.class), "title", owner -> {
                Identity resolver = owner == null ? null : contentIdentities.get(owner.getClass());
                return resolver == null ? null : resolver.get(owner);
            }, true);
            hook(getter(base, "getArtistName", String.class), "artist", identity, true);
            hook(getter(base, "getCollectionName", String.class), "album", identity, true);
            hook(getter(base, "getNowPlayingTitle", String.class), "title", identity, true);
            hook(getter(base, "getNowPlayingSubtitle", String.class), "artist", identity, true);
            hook(getter(song, "getSubTitle", String.class), "artist", identity, true, getter(base, "getArtistName", String.class));

            installLibrary(loader, song, id, type, persistent);
        } catch (Throwable failure) { reportFailure("song_contract", failure); }
        try { installCollections(loader); }
        catch (Throwable failure) { reportFailure("collection_contract", failure); }
        try { installEntities(loader); }
        catch (Throwable failure) { reportFailure("entity_contract", failure); }
        try { installStore(loader); }
        catch (Throwable failure) { reportFailure("store_contract", failure); }
        ContentLanguageRenderHooks.install(loader);
        ContentLanguageMediaMetadataHooks.install(loader);
        ContentLanguageTrace.event("CONTENT_DISPLAY_CONTRACT","stage","installed","count",Integer.toString(installed),"visual_verified","false");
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
        Method[] rawLabels = {getter(store, "getTitle", String.class), getter(store, "getArtistName", String.class),
            getter(store, "getAlbumTitle", String.class)};
        Identity identity = owner -> {
            if (owner == null || owner.getClass() != store || ((Integer) type.invoke(owner)).intValue() != 1) return null;
            String catalog = catalogId(id.invoke(owner));
            if (catalog.isEmpty()) return null;
            long local = ((Long) persistentId.invoke(owner)).longValue();
            Object cloud = cloudId.invoke(owner);
            // A cloud/library-backed object without the verified persistent ID
            // cannot borrow another source's catalog projection.
            if (local == 0 && cloud instanceof String && !((String) cloud).isEmpty()) return null;
            return local == 0 ? new Key("songs", catalog, null, readLabels(owner, rawLabels), -1, true)
                : new Key("songs", catalog, "library:" + local, readLabels(owner, rawLabels), -1);
        };
        for (String[] field : new String[][] {
                {"getTitle", "title"}, {"getArtistName", "artist"}, {"getAlbumTitle", "album"}})
            hook(getter(store, field[0], String.class), field[1], identity, false);
    }

    /** Typed catalog entities never borrow a recording's album/artist labels. */
    private static void installCollections(ClassLoader loader) throws Exception {
        Class<?> base = Class.forName(MODEL + "BaseContentItem", false, loader);
        Method id = getter(base, "getId", String.class);
        Method pid = getter(base, "getPersistentId", long.class);
        Method inLibrary = getter(base, "isInLibrary", boolean.class);
        Method type = getter(base, "getContentType", int.class);
        Map<Class<?>, Identity> albums = new HashMap<>();
        for (String[] spec : new String[][] {{"AlbumCollectionItem", "albums", "3"}, {"Album", "albums", "3"},
                {"ArtistCollectionItem", "artists", "6"}, {"Artist", "artists", "6"},
                {"PlaylistCollectionItem", "playlists", "4"}, {"Playlist", "playlists", "4"}}) {
            Class<?> model = Class.forName(MODEL + spec[0], false, loader);
            final String resourceType = spec[1];
            final int contentType = Integer.parseInt(spec[2]);
            Method cloud = getter(model, resourceType.equals("playlists") ? "getLibraryPlaylistId" : "getCloudId", String.class);
            Method title = getter(model, "getTitle", String.class);
            Method[] rawLabels = {title, resourceType.equals("artists") || resourceType.equals("playlists") ? null : getter(model, "getArtistName", String.class), null};
            Identity identity = owner -> {
                if (owner == null || owner.getClass() != model) return null;
                int actualType = ((Integer) type.invoke(owner)).intValue();
                // The audited album converter preserves compilation content type 5.
                // It remains an album and needs the same full identity/source proof.
                if (actualType != contentType && !(resourceType.equals("albums") && actualType == 5)) return null;
                String suppliedCatalog = (String) id.invoke(owner);
                String catalog = resourceId(resourceType, suppliedCatalog);
                // A supplied malformed catalog ID is evidence to reject, not a
                // reason to borrow a cached association for a reused native PID.
                if (catalog.isEmpty() && suppliedCatalog != null && !suppliedCatalog.isEmpty()) return null;
                long local = ((Long) pid.invoke(owner)).longValue();
                String source = local != 0 ? "library:" + local : cloudAlias(cloud.invoke(owner));
                if (resourceType.equals("playlists")) {
                    String playlistSource = playlistCloudAlias(cloud.invoke(owner));
                    if (playlistSource != null) source = playlistSource;
                }
                if (source == null && Boolean.TRUE.equals(inLibrary.invoke(owner))) return null;
                String[] raw = readLabels(owner, rawLabels);
                if (catalog.isEmpty()) return missingCatalogKey(resourceType, source, raw, owner);
                return new Key(resourceType, catalog, source, raw, -1, source == null, false,
                    resourceType.equals("albums")?representativePersistentId(owner):0);
            };
            if (title.getDeclaringClass() == base) contentIdentities.put(model, identity);
            else hook(title, "title", identity, true);
            if (resourceType.equals("albums")) albums.put(model, identity);
            observedTypes.put(model, getter(model, "notifyChange", void.class));
        }
        hook(getter(base, "getArtistName", String.class), "artist", owner -> {
            Identity resolver = owner == null ? null : albums.get(owner.getClass());
            return resolver == null ? null : resolver.get(owner);
        }, true);
        hook(getter(Class.forName(MODEL + "AlbumCollectionItem", false, loader), "getSubTitle", String.class), "artist", owner -> {
            Identity resolver = owner == null ? null : albums.get(owner.getClass());
            return resolver == null ? null : resolver.get(owner);
        }, true, getter(base, "getArtistName", String.class));
    }

    private static void installEntities(ClassLoader loader) throws Exception {
        String prefix = "com.apple.android.music.mediaapi.models.";
        Class<?> entity = Class.forName(prefix + "MediaEntity", false, loader);
        Method id = getter(entity, "getId", String.class);
        Method type = getter(entity, "getType", String.class);
        Method pid = getter(entity, "getPersistentId", Long.class);
        Method cloud = getter(entity, "getUniversalCloudLibraryId", String.class);
        Method fromLibrary = getter(entity, "isFromLibrary", Boolean.class);
        Method attributes = entity.getMethod("getAttributes");
        Class<?> attributesClass = attributes.getReturnType();
        entityAttributes = attributes;
        Method playParams = attributesClass.getMethod("getPlayParams");
        Method playCatalog = getter(playParams.getReturnType(), "getCatalogId", String.class);
        Method title = getter(entity, "getTitle", String.class);
        Method artistName = getter(attributesClass, "getArtistName", String.class);
        Method albumName = getter(attributesClass, "getAlbumName", String.class);
        Method relationships = entity.getMethod("getRelationships");
        Class<?> relation = Class.forName(prefix + "internals.Relationship", false, loader);
        Method entities = relation.getMethod("getEntities");
        LibraryCatalogFields collectionCatalog = LibraryCatalogFields.load(loader, entity);
        PlaylistCatalogFields playlistCatalog = PlaylistCatalogFields.load(loader, entity, id, type, pid, cloud,
            fromLibrary, attributes, title, playParams, playCatalog, relationships, entities);
        Map<Class<?>, Identity> identities = entityIdentities;
        Set<Method> subtitles = new HashSet<>();
        for (String[] spec : new String[][] {{"Song", "songs"}, {"LibrarySong", "songs"},
                {"Album", "albums"}, {"LibraryAlbum", "albums"}, {"Artist", "artists"},
                {"LibraryArtist", "artists"}, {"Playlist", "playlists"}, {"LibraryPlaylist", "playlists"}}) {
            Class<?> model = Class.forName(prefix + spec[0], false, loader);
            final String resourceType = spec[1];
            final boolean libraryClass = spec[0].startsWith("Library");
            Identity identity = owner -> {
                if (owner == null || owner.getClass() != model) return null;
                if (resourceType.equals("playlists") && playlistCatalog != null)
                    return playlistCatalog.key(owner, libraryClass);
                String declaredType = (String) type.invoke(owner);
                if (!((libraryClass ? "library-" : "") + resourceType).equals(declaredType)) return null;
                String ownId = (String) id.invoke(owner);
                String catalog = resourceId(resourceType, ownId);
                if (libraryClass) {
                    // Never interpret a library ID as a catalog ID or select the
                    // first candidate from an ambiguous catalog relationship.
                    String linked = "", parameter = "";
                    Object attrs = attributes.invoke(owner);
                    Object params = attrs == null ? null : playParams.invoke(attrs);
                    if (params != null) {
                        Object value = playCatalog.invoke(params);
                        parameter = resourceId(resourceType, value);
                        if (value != null && !((String) value).isEmpty() && parameter.isEmpty()) return null;
                    }
                    Object map = relationships.invoke(owner);
                    if (map != null && !(map instanceof Map)) return null;
                    Object rel = map instanceof Map ? ((Map<?, ?>) map).get("catalog") : null;
                    if (map instanceof Map && ((Map<?, ?>) map).containsKey("catalog") && rel == null) return null;
                    Object values = rel == null ? null : entities.invoke(rel);
                    if (rel != null && !(values instanceof Object[])) return null;
                    if (values instanceof Object[]) {
                        Object[] rows = (Object[]) values;
                        if (rows.length != 1 || rows[0] == null || !entity.isInstance(rows[0])
                                || !resourceType.equals(type.invoke(rows[0]))) return null;
                        linked = resourceId(resourceType, id.invoke(rows[0]));
                        if (linked.isEmpty()) return null;
                    }
                    if (!linked.isEmpty() && !parameter.isEmpty() && !linked.equals(parameter)) return null;
                    catalog = linked.isEmpty() ? parameter : linked;
                    if (resourceType.equals("albums") || resourceType.equals("artists")) {
                        // Native LibraryAlbum has no catalog relationship or PlayParams:
                        // its explicit store association lives in AlbumLibraryAttributes.
                        // Do not call MediaEntity.catalogId(): the base returns the
                        // library ID and the album override may select the first variant.
                        String nativeCatalog = collectionCatalog.read(owner, resourceType);
                        if (nativeCatalog == null || (!nativeCatalog.isEmpty()
                                && !catalog.isEmpty() && !nativeCatalog.equals(catalog))) {
                            traceGuard("collection_catalog_conflict", null, owner, "identity");
                            return null;
                        }
                        if (!nativeCatalog.isEmpty()) {
                            catalog = nativeCatalog;
                            ContentLanguageTrace.lazy("CONTENT_DISPLAY_IDENTITY", () -> new String[]{"owner", model.getSimpleName(),
                                "type", resourceType, "resource", ContentLanguageTrace.ref("resource", resourceType + ":" + nativeCatalog),
                                "source", "explicit_collection_catalog"});
                        }
                    }
                }
                Object local = pid.invoke(owner);
                long localId = local instanceof Long ? (Long) local : 0;
                Boolean libraryState = resourceType.equals("artists") ? (Boolean) fromLibrary.invoke(owner) : null;
                String originalAlias=localId!=0?"library:"+localId:cloudAlias(libraryClass?ownId:cloud.invoke(owner));
                if(originalAlias==null&&(libraryClass||Boolean.TRUE.equals(resourceType.equals("artists")
                        ?libraryState:fromLibrary.invoke(owner))))return null;
                String[] raw = withOriginalValues(() -> {
                    Object attrs = attributes.invoke(owner);
                    return new String[] {(String) title.invoke(owner), resourceType.equals("artists") || resourceType.equals("playlists") ? "" : attrs == null ? null : (String) artistName.invoke(attrs),
                        !resourceType.equals("songs") ? "" : attrs == null ? null : (String) albumName.invoke(attrs)};
                });
                // Online Artist results can carry library membership metadata.
                // An explicit host origin, current search binding, or audited
                // catalog decoration separates them from a native conversion.
                // Keep a catalog source alias so lookup still requires the whole
                // official original group and independently authorized source.
                boolean artistShape=!libraryClass&&resourceType.equals("artists")&&!catalog.isEmpty();
                int searchSource=artistShape?catalogArtistScope(owner):0;
                boolean catalogArtistCandidate=artistShape&&searchSource>=0
                    &&!catalog.isEmpty()&&!Boolean.TRUE.equals(libraryState);
                boolean explicitCatalogArtist=catalogArtistCandidate&&Boolean.FALSE.equals(libraryState);
                boolean searchCatalogArtist=catalogArtistCandidate&&!explicitCatalogArtist&&searchSource>0;
                boolean retainedCatalogArtist=catalogArtistCandidate&&!explicitCatalogArtist&&!searchCatalogArtist
                    &&ContentLanguageArtistOriginHooks.isCatalogOrigin(owner,catalog,raw);
                boolean catalogArtist=explicitCatalogArtist||searchCatalogArtist||retainedCatalogArtist;
                String alias=catalogArtist?"catalog:artists:"+catalog:originalAlias;
                if (resourceType.equals("artists")) {
                    final String traceCatalog=catalog, traceSource=alias;
                    ContentLanguageTrace.lazy("CONTENT_DISPLAY_IDENTITY", () -> {
                        String attributesType="unavailable";
                        if(collectionCatalog.libraryAttributes!=null)try {
                            Object value=collectionCatalog.libraryAttributes.invoke(owner);
                            attributesType=value==null?"none":value.getClass().getSimpleName();
                        } catch(Exception unavailable) { /* Diagnostic only. */ }
                        return new String[]{"stage","source_state","owner",model.getSimpleName(),"type",resourceType,
                            "reason",searchSource<0?"SEARCH_SOURCE_REJECTED":explicitCatalogArtist?"EXPLICIT_CATALOG_ARTIST":searchCatalogArtist?"SCOPED_CATALOG_ARTIST":retainedCatalogArtist?"RETAINED_CATALOG_ARTIST":"EXISTING_SOURCE_GUARD",
                            "source",traceSource==null?"none":traceSource.startsWith("catalog:")?"catalog":traceSource.startsWith("library:")?"library":"cloud",
                            "state",libraryState==null?"from_library_unknown":libraryState?"from_library_true":"from_library_false",
                            "field","library_attributes","profile",attributesType,
                            "resource",traceCatalog.isEmpty()?"none":ContentLanguageTrace.ref("resource",resourceType+":"+traceCatalog)};
                    });
                }
                if (catalog.isEmpty()) {
                    if (!libraryClass || ((resourceType.equals("albums") || resourceType.equals("artists"))
                            && !collectionCatalog.available())) return null;
                    return missingCatalogKey(resourceType, alias, raw, owner);
                }
                return new Key(resourceType, catalog, alias, raw, -1, alias == null, false,
                    resourceType.equals("albums")?representativePersistentId(owner):0);
            };
            identities.put(model, identity);
            visibleAccess.put(model, new HeaderAccess(resourceType, id, type, pid, cloud, attributes, title, artistName,
                resourceType.equals("songs") ? albumName : null));
            if (resourceType.equals("albums") || resourceType.equals("artists") || resourceType.equals("playlists"))
                headerAccess.put(model, new HeaderAccess(resourceType, id, type, pid, cloud, attributes, title, artistName));
            if (resourceType.equals("songs") || resourceType.equals("albums")) subtitles.add(getter(model, "getSubtitle", String.class));
            // All audited model conversions must retain raw labels. This includes
            // main-thread conversion, where a generic thread check is insufficient.
            for (Method method : model.getDeclaredMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                if (method.getName().equals("toCollectionItemView")
                        && method.getReturnType().getName().equals(MODEL + "CollectionItemView")
                        && parameters.length >= 1 && parameters.length <= 2
                        && parameters[0].getName().equals("android.os.Bundle")
                        && (parameters.length == 1 || parameters[1] == boolean.class)) guardModelConversion(method, identity);
                else if ((method.getName().equals("hashCode") && parameters.length == 0 && method.getReturnType() == int.class)
                        || (method.getName().equals("equals") && parameters.length == 1
                            && parameters[0] == Object.class && method.getReturnType() == boolean.class)) guardOriginal(method);
            }
            for (Constructor<?> constructor : model.getDeclaredConstructors()) {
                Class<?>[] parameters = constructor.getParameterTypes();
                if (parameters.length == 1 && (parameters[0].getName().startsWith(MODEL)
                        || entity.isAssignableFrom(parameters[0]))) guardOriginal(constructor);
            }
        }
        Identity resolve = owner -> {
            Identity resolver = owner == null ? null : identities.get(owner.getClass());
            return resolver == null ? null : resolver.get(owner);
        };
        hook(title, "title", resolve, false);
        for (Method subtitle : subtitles) hook(subtitle, "artist", resolve, false);
    }

    /**
     * Audited 6.5.3 fields, independent of JADX's colliding getId/catalogId names.
     * This only resolves a resource identity; it never grants a cache source alias.
     * A missing contract disables this extra path without disabling other models.
     */
    private static final class LibraryCatalogFields {
        final Class<?> albumAttributes;
        final Method libraryAttributes, storeId, meta, catalogIds;
        LibraryCatalogFields(Class<?> albumAttributes, Method libraryAttributes, Method storeId, Method meta, Method catalogIds) {
            this.albumAttributes = albumAttributes; this.libraryAttributes = libraryAttributes;
            this.storeId = storeId; this.meta = meta; this.catalogIds = catalogIds;
        }
        static LibraryCatalogFields load(ClassLoader loader, Class<?> entity) {
            try {
                String prefix = "com.apple.android.music.mediaapi.models.internals.";
                Class<?> library = Class.forName(prefix + "LibraryAttributes", false, loader);
                Class<?> album = Class.forName(prefix + "AlbumLibraryAttributes", false, loader);
                Class<?> meta = Class.forName(prefix + "Meta", false, loader);
                return new LibraryCatalogFields(album, getter(entity, "getLibraryAttributes", library),
                    getter(album, "getStoreId", String.class), getter(entity, "getMeta", meta),
                    getter(meta, "getCatalogIds", String[].class));
            } catch (Throwable failure) {
                reportFailure("collection_identity_contract", failure);
                return new LibraryCatalogFields(null, null, null, null, null);
            }
        }
        boolean available() { return meta != null; }
        // Empty means no association. Null means supplied evidence is ambiguous,
        // malformed or contradictory, and must reject even another valid candidate.
        String read(Object owner, String type) throws Exception {
            if (meta == null) return "";
            Object metadata = meta.invoke(owner);
            String[] candidates = metadata == null ? null : (String[]) catalogIds.invoke(metadata);
            String fromMeta = "";
            if (candidates != null && candidates.length != 0) {
                if (candidates.length != 1) {
                    traceGuard("collection_catalog_ambiguous", null, owner, "identity");
                    return null;
                }
                fromMeta = resourceId(type, candidates[0]);
                if (fromMeta.isEmpty()) {
                    traceGuard("collection_catalog_invalid", null, owner, "identity");
                    return null;
                }
            }
            String fromStore = "";
            if (type.equals("albums")) {
                Object attrs = libraryAttributes.invoke(owner);
                if (attrs != null) {
                    if (attrs.getClass() != albumAttributes) {
                        traceGuard("collection_attributes_type", null, owner, "identity");
                        return null;
                    }
                    Object value = storeId.invoke(attrs);
                    if (value != null && !((String) value).isEmpty()) {
                        fromStore = resourceId(type, value);
                        if (fromStore.isEmpty()) {
                            traceGuard("collection_catalog_invalid", null, owner, "identity");
                            return null;
                        }
                    }
                }
            }
            if (!fromStore.isEmpty() && !fromMeta.isEmpty() && !fromStore.equals(fromMeta)) return null;
            return fromStore.isEmpty() ? fromMeta : fromStore;
        }
    }

    /** Native LibraryPlaylist objects use type=playlists and keep their catalog
     * globalId in PlaylistLibraryAttributes. Neither a PID nor globalId alone
     * grants source authority: followed rows retain their exact cloud alias. */
    private static final class PlaylistCatalogFields {
        final Class<?> nativeAttributes;
        final Method id,type,pid,cloud,fromLibrary,attributes,title,params,parameter,relationships,entities,library,global,legacyCloud;
        PlaylistCatalogFields(Class<?> nativeAttributes,Method id,Method type,Method pid,Method cloud,Method fromLibrary,
                Method attributes,Method title,Method params,Method parameter,Method relationships,Method entities,
                Method library,Method global,Method legacyCloud) {
            this.nativeAttributes=nativeAttributes;this.id=id;this.type=type;this.pid=pid;this.cloud=cloud;this.fromLibrary=fromLibrary;
            this.attributes=attributes;this.title=title;this.params=params;this.parameter=parameter;this.relationships=relationships;
            this.entities=entities;this.library=library;this.global=global;this.legacyCloud=legacyCloud;
        }
        static PlaylistCatalogFields load(ClassLoader loader,Class<?> entity,Method id,Method type,Method pid,Method cloud,
                Method fromLibrary,Method attributes,Method title,Method params,Method parameter,Method relationships,Method entities) {
            try {
                Class<?> libraryType=Class.forName("com.apple.android.music.mediaapi.models.internals.LibraryAttributes",false,loader);
                Class<?> nativeType=Class.forName("com.apple.android.music.mediaapi.models.internals.PlaylistLibraryAttributes",false,loader);
                if(!libraryType.isAssignableFrom(nativeType))throw new IllegalStateException("Unsupported playlist library attributes");
                return new PlaylistCatalogFields(nativeType,id,type,pid,cloud,fromLibrary,attributes,title,params,parameter,relationships,entities,
                    getter(entity,"getLibraryAttributes",libraryType),getter(nativeType,"getGlobalId",String.class),getter(entity,"getCloudId",String.class));
            }catch(Throwable failure){reportFailure("playlist_identity_contract",failure);return null;}
        }
        private String merge(String current,Object supplied) {
            if(supplied==null||"".equals(supplied))return current;
            String candidate=resourceId("playlists",supplied);
            return candidate.isEmpty()||(!current.isEmpty()&&!current.equals(candidate))?null:candidate;
        }
        private String mergeCloud(String current,Object supplied,boolean exactNamespace) {
            if(supplied==null||"".equals(supplied))return current;
            if(!exactNamespace&&supplied instanceof String&&!((String)supplied).startsWith("p."))return current;
            String candidate=playlistCloudAlias(supplied);
            return candidate==null||(current!=null&&!current.equals(candidate))?"invalid":candidate;
        }
        Key key(Object owner,boolean libraryClass)throws Exception {
            String declared=(String)type.invoke(owner);
            if(!"playlists".equals(declared)&&!(libraryClass&&"library-playlists".equals(declared)))return null;
            String own=(String)id.invoke(owner);
            Object rawPersistent=pid.invoke(owner),nativeData=library.invoke(owner);
            long persistent=rawPersistent instanceof Long?((Long)rawPersistent).longValue():0;
            if(nativeData!=null&&nativeData.getClass()!=nativeAttributes)return null;
            String source=mergeCloud(null,cloud.invoke(owner),true);
            source=mergeCloud(source,legacyCloud.invoke(owner),false);
            if(own!=null&&own.startsWith("p."))source=mergeCloud(source,own,true);
            if("invalid".equals(source))return null;
            boolean libraryBacked=libraryClass||persistent!=0||nativeData!=null||source!=null||Boolean.TRUE.equals(fromLibrary.invoke(owner));
            String catalog=resourceId("playlists",own);
            if(catalog.isEmpty()&&own!=null&&own.startsWith("pl."))return null;
            if(catalog.isEmpty()&&own!=null&&!own.isEmpty()&&!libraryBacked)return null;
            if(nativeData!=null){catalog=merge(catalog,global.invoke(nativeData));if(catalog==null)return null;}
            Object attrs=attributes.invoke(owner),play=attrs==null?null:params.invoke(attrs);
            if(play!=null){catalog=merge(catalog,parameter.invoke(play));if(catalog==null)return null;}
            Object map=relationships.invoke(owner);
            if(map!=null&&!(map instanceof Map))return null;
            if(map instanceof Map&&((Map<?,?>)map).containsKey("catalog")) {
                Object relation=((Map<?,?>)map).get("catalog");
                Object values=relation==null?null:entities.invoke(relation);
                if(!(values instanceof Object[])||((Object[])values).length!=1)return null;
                Object linked=((Object[])values)[0];
                if(linked==null||!type.getDeclaringClass().isInstance(linked)||!"playlists".equals(type.invoke(linked)))return null;
                Object linkedId=id.invoke(linked);
                if(resourceId("playlists",linkedId).isEmpty())return null;
                catalog=merge(catalog,linkedId);if(catalog==null)return null;
            }
            if(libraryBacked&&source==null)return null;
            String[] raw=withOriginalValues(()->new String[]{(String)title.invoke(owner),"",""});
            if(catalog.isEmpty())return missingCatalogKey("playlists",source,raw,owner);
            return new Key("playlists",catalog,source,raw,-1,source==null);
        }
    }
    private static String playlistCloudAlias(Object value) {
        if(!(value instanceof String)||!((String)value).startsWith("p.")||((String)value).length()<=2)return null;
        return cloudAlias(value);
    }

    private static String cloudAlias(Object value) {
        if (!(value instanceof String)) return null;
        String id = (String) value;
        if (id.isEmpty() || id.length() > 192 || !id.matches("[A-Za-z0-9][A-Za-z0-9._-]*")) return null;
        return "cloud:" + id;
    }

    private static String resourceId(String type, Object candidate) {
        if (!(candidate instanceof String)) return "";
        String id = (String) candidate;
        if (type.equals("playlists"))
            return id.matches("pl\\.[A-Za-z0-9_-]{1,125}") ? id : "";
        return catalogId(candidate);
    }

    private static final class Key {
        final String type, catalog, source;
        final boolean catalogDisplay, sourceResolved;
        final String[] baseline;
        final long generation, representativePersistentId;
        Key(String catalog, String source) { this("songs", catalog, source); }
        Key(String type, String catalog, String source) { this(type, catalog, source, null, -1); }
        Key(String type, String catalog, String source, String[] baseline, long generation) {
            this(type,catalog,source,baseline,generation,false);
        }
        Key(String type, String catalog, String source, String[] baseline, long generation, boolean catalogDisplay) {
            this(type, catalog, source, baseline, generation, catalogDisplay, false);
        }
        Key(String type, String catalog, String source, String[] baseline, long generation, boolean catalogDisplay, boolean sourceResolved) {
            this(type,catalog,source,baseline,generation,catalogDisplay,sourceResolved,0);
        }
        Key(String type, String catalog, String source, String[] baseline, long generation, boolean catalogDisplay, boolean sourceResolved,
                long representativePersistentId) {
            this.catalogDisplay=catalogDisplay && source==null;
            this.sourceResolved=sourceResolved;
            this.type = type; this.catalog = catalog; this.source = source; this.baseline = baseline; this.generation = generation;
            this.representativePersistentId=representativePersistentId;
        }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key key = (Key) other;
            return type.equals(key.type) && catalog.equals(key.catalog) && Objects.equals(source, key.source)
                && generation == key.generation && catalogDisplay == key.catalogDisplay && sourceResolved == key.sourceResolved
                && representativePersistentId == key.representativePersistentId
                && Arrays.equals(baseline, key.baseline);
        }
        @Override public int hashCode() { return Objects.hash(type, catalog, source, representativePersistentId); }
    }

    /** A cold alias only queues a worker read; observing it grants no source authority. */
    private static Key missingCatalogKey(String type, String source, String[] raw, Object owner) {
        if (source == null || raw == null || raw.length != 3 || raw[0] == null || raw[0].isEmpty()) return null;
        long generation = ContentLanguageRuntime.projectionGeneration();
        long representative="albums".equals(type)?readRepresentative(owner):0;
        String catalog = ContentLanguageRuntime.resolveLibraryCatalog(type, source, raw[0], raw[1], raw[2],representative);
        if (generation != ContentLanguageRuntime.projectionGeneration()) return null;
        if (catalog.isEmpty()) {
            // Remember the native display object before resolution succeeds, so
            // later cache activation can invalidate its current DataBinding read.
            if (owner != null && observedTypes.containsKey(owner.getClass())) remember(owner);
            ContentLanguageRuntime.observeVisibleLibrary(type, source, raw, ContentLanguageRenderHooks.isActive(),representative);
            return null;
        }
        return new Key(type, catalog, source, raw, generation, false, true,representative);
    }

    private static long readRepresentative(Object owner) {
        try{return representativePersistentId(owner);}
        catch(Throwable failure){reportFailure("representative_album_read",failure);return 0;}
    }

    private interface Identity { Key get(Object owner) throws Exception; }
    private static String[] readLabels(Object owner, Method[] methods) throws Exception {
        return withOriginalValues(() -> new String[] {
            methods[0] == null ? "" : (String) methods[0].invoke(owner),
            methods[1] == null ? "" : (String) methods[1].invoke(owner),
            methods[2] == null ? "" : (String) methods[2].invoke(owner)});
    }
    private static Key libraryKey(Object owner, Method catalog, Method persistent) throws Exception {
        String suppliedCatalog = (String) catalog.invoke(owner);
        String id = catalogId(suppliedCatalog);
        long local = ((Long) persistent.invoke(owner)).longValue();
        if (id.isEmpty() && suppliedCatalog != null && !suppliedCatalog.isEmpty()) return null;
        String[] raw = readLabels(owner, songLabels);
        if (id.isEmpty()) return local == 0 ? null : missingCatalogKey("songs", "library:" + local, raw, owner);
        synchronized (modelOrigins) {
            for (int i = modelOrigins.size() - 1; i >= 0; i--) {
                ModelOrigin origin = modelOrigins.get(i);
                Object model = origin.model.get();
                if (model == null || origin.key.generation != ContentLanguageRuntime.projectionGeneration()) modelOrigins.remove(i);
                else if (model == owner) {
                    if (local != 0 || !id.equals(origin.key.catalog) || !Arrays.equals(raw, origin.key.baseline)) {
                        ContentLanguageTrace.lazy("CONTENT_DISPLAY_ORIGIN",() -> new String[]{"stage","revoke","reason","model_or_original_changed",
                            "resource",traceResource(origin.key),"model",traceModel(owner),"baseline_mask",Integer.toString(changedMask(raw,origin.key.baseline))});
                        modelOrigins.remove(i);
                    }
                    else {
                        // A converted model may carry an explicit ID derived from
                        // an earlier reverse lookup. Recheck uniqueness on every
                        // read; conversion cannot make that authority permanent.
                        if (origin.key.sourceResolved && !id.equals(ContentLanguageRuntime.resolveLibraryCatalog(
                                origin.key.type, origin.key.source, raw[0], raw[1], raw[2]))) return null;
                        return origin.key;
                    }
                }
            }
        }
        return local == 0 ? null : new Key("songs", id, "library:" + local, raw, -1);
    }

    private static final class ModelOrigin {
        final WeakReference<Object> model; final Key key;
        ModelOrigin(Object model, Key key) { this.model = new WeakReference<>(model); this.key = key; }
    }

    /** A metadata decode may omit the cloud source alias. Keep provenance beside
     * its transient display model instead of writing any host identity field. */
    static void registerMetadataModel(Object model, String catalog, String source, String[] raw, long generation) {
        registerModelOrigin(model,catalog,source,raw,generation,false);
    }
    private static void registerModelOrigin(Object model,String catalog,String source,String[] raw,long generation,boolean catalogDisplay){
        registerModelOrigin(model,catalog,source,raw,generation,catalogDisplay,false);
    }
    private static void registerModelOrigin(Object model,String catalog,String source,String[] raw,long generation,boolean catalogDisplay,boolean sourceResolved){
        if (model == null || model.getClass() != songClass || raw == null || raw.length != 3
                || catalogId(catalog).isEmpty() || generation != ContentLanguageRuntime.projectionGeneration()) return;
        synchronized (modelOrigins) {
            for (int i = modelOrigins.size() - 1; i >= 0; i--)
                if (modelOrigins.get(i).model.get() == null || modelOrigins.get(i).model.get() == model) modelOrigins.remove(i);
            if (modelOrigins.size() >= MAX_OBSERVED) modelOrigins.remove(0);
            modelOrigins.add(new ModelOrigin(model, new Key("songs", catalog, source, raw.clone(), generation, catalogDisplay, sourceResolved)));
        }
        ContentLanguageTrace.lazy("CONTENT_DISPLAY_ORIGIN",() -> new String[]{"stage","register","resource",ContentLanguageTrace.ref("resource","songs:"+catalog),
            "model",traceModel(model),"display_epoch",Long.toString(generation)});
    }

    private static void hook(Method method, String field, Identity identity, boolean observeSong) {
        hook(method, field, identity, observeSong, null);
    }

    private static void hook(Method method, String field, Identity identity, boolean observeSong, Method matchRaw) {
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (rawValuesRequested() || Boolean.TRUE.equals(insideLookup.get())) return;
                insideLookup.set(Boolean.TRUE);
                try {
                    Key key=identity.get(param.thisObject);param.setObjectExtra(BEFORE_KEY,key);
                    if(key==null)traceGuard("identity_unresolved",null,param.thisObject,field);
                }
                catch (Throwable failure) { reportFailure("identity_before_read", failure); }
                finally { insideLookup.remove(); }
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (rawValuesRequested() || param.hasThrowable() || !(param.getResult() instanceof String)
                        || Boolean.TRUE.equals(insideLookup.get())) return;
                Object before = param.getObjectExtra(BEFORE_KEY);
                if (!(before instanceof Key)) return;
                insideLookup.set(Boolean.TRUE);
                try {
                    Key key = identity.get(param.thisObject);
                    if (!before.equals(key)) {traceGuard("identity_changed_around_getter",(Key)before,param.thisObject,field);return;}
                    // The identity is checked around the original getter and again
                    // around the snapshot lookup. Reused rows cannot inherit the
                    // prior item's asynchronous projection.
                    if (observeSong) remember(param.thisObject);
                    String original = (String) param.getResult();
                    if (matchRaw != null && !Objects.equals(original,
                            withOriginalValues(() -> matchRaw.invoke(param.thisObject)))) {traceGuard("decorated_original",key,param.thisObject,field);return;}
                    String value = project(key, field, original);
                    Key after=identity.get(param.thisObject);
                    if (!key.equals(after)) traceGuard("identity_changed_around_lookup",key,param.thisObject,field);
                    if (key.equals(after) && value != null && !value.equals(original)) {
                        param.setResult(value);
                        ContentLanguageTrace.lazy("CONTENT_DISPLAY_APPLIED",() -> new String[]{"resource",traceResource(key),"model",traceModel(param.thisObject),
                            "type",key.type,"field",field,"changed","true","visual_verified","false"});
                        if (changes.getAndIncrement() < 4)
                            HostRuntime.log("CONTENT_DISPLAY_PROJECTION_HIT", "field=" + field
                                + " source=persistent_language_snapshot visual_acceptance_unverified=true");
                    }
                } catch (Throwable failure) { reportFailure("model_read", failure); }
                finally { insideLookup.remove(); }
            }
        });
        installed++;
    }

    static boolean renderAttributeAccessAllowed() {
        return !originalValuesRequested() && !Boolean.TRUE.equals(insideLookup.get());
    }
    /** A render registration binds both object ownership and resource identity.
     * It is not a source alias and cannot outlive the render/display generation. */
    private static final class RenderOrigin {
        final Object owner, attributes;
        final Key key;
        final long generation;
        RenderOrigin(Object owner, Object attributes, Key key, long generation) {
            this.owner=owner; this.attributes=attributes; this.key=key; this.generation=generation;
        }
    }
    static Object captureRenderedIdentity(Object owner, Object attributes) {
        if (!ContentLanguageRenderHooks.isActive() || !renderAttributeAccessAllowed() || entityAttributes == null) return null;
        Identity identity = owner == null ? null : entityIdentities.get(owner.getClass());
        if (identity == null || attributes == null) return null;
        long generation = ContentLanguageRuntime.projectionGeneration();
        insideLookup.set(Boolean.TRUE);
        try {
            if (entityAttributes.invoke(owner) != attributes) return null;
            Key key = identity.get(owner);
            if (key == null || !key.equals(identity.get(owner)) || entityAttributes.invoke(owner) != attributes
                    || generation != ContentLanguageRuntime.projectionGeneration() || !ContentLanguageRenderHooks.isActive()) return null;
            return new RenderOrigin(owner, attributes, key, generation);
        } catch (Throwable failure) { reportFailure("render_identity", failure); return null; }
        finally { insideLookup.remove(); }
    }
    static boolean sameRenderedIdentity(Object first, Object second) {
        if (!(first instanceof RenderOrigin) || !(second instanceof RenderOrigin)) return false;
        RenderOrigin a=(RenderOrigin) first, b=(RenderOrigin) second;
        return a.owner==b.owner && a.attributes==b.attributes && a.generation==b.generation && a.key.equals(b.key);
    }
    private static boolean currentRenderOrigin(RenderOrigin origin, Object owner, Object attributes) {
        return origin.owner==owner && origin.attributes==attributes
            && origin.generation==ContentLanguageRuntime.projectionGeneration() && ContentLanguageRenderHooks.isActive();
    }
    /** The attributes getter supplies the exact object registered in this scope. */
    static String projectRenderedAttribute(Object owner, Object attributes, Object proof, String field, String original) {
        if (!(proof instanceof RenderOrigin) || !renderAttributeAccessAllowed() || entityAttributes == null) return original;
        RenderOrigin origin=(RenderOrigin) proof;
        if (!currentRenderOrigin(origin,owner,attributes)) return original;
        Identity identity = owner == null ? null : entityIdentities.get(owner.getClass());
        if (identity == null) return original;
        insideLookup.set(Boolean.TRUE);
        try {
            if (entityAttributes.invoke(owner) != attributes) return original;
            Key key = identity.get(owner);
            if (key == null || !origin.key.equals(key)) return original;
            String value;
            if ("biography".equals(field)) {
                if (!"artists".equals(key.type) || key.baseline == null) return original;
                if (!key.sourceResolved) ContentLanguageRuntime.observeVisible(key.type, key.catalog, key.source, key.baseline, true);
                value = ContentLanguageRuntime.lookupArtistBiography(key.catalog, key.source,
                    key.baseline[0], key.baseline[1], key.baseline[2], original);
            } else value = project(key, field, original);
            if (!key.equals(identity.get(owner)) || entityAttributes.invoke(owner) != attributes
                    || !currentRenderOrigin(origin,owner,attributes)) return original;
            if (value != null && !value.equals(original)) {
                changes.incrementAndGet();
                ContentLanguageTrace.lazy("CONTENT_DISPLAY_APPLIED", () -> new String[]{"resource", traceResource(key),
                    "type", key.type, "field", field, "source", "render_attribute", "visual_verified", "false"});
            }
            return value == null ? original : value;
        } catch (Throwable failure) { reportFailure("render_attribute", failure); return original; }
        finally { insideLookup.remove(); }
    }

    /** Exact entity data used by audited header bindings. Raw identity is retained
     * only to restore this binding's own original text when a cache disappears;
     * it never authorizes a catalog mapping or a translated cache lookup. */
    private static final class HeaderAccess {
        final String type;
        final Method id, declaredType, pid, cloud, attributes, title, artist, album;
        HeaderAccess(String type, Method id, Method declaredType, Method pid, Method cloud,
                Method attributes, Method title, Method artist) {
            this(type,id,declaredType,pid,cloud,attributes,title,artist,null);
        }
        HeaderAccess(String type, Method id, Method declaredType, Method pid, Method cloud,
                Method attributes, Method title, Method artist, Method album) {
            this.type=type; this.id=id; this.declaredType=declaredType; this.pid=pid; this.cloud=cloud;
            this.attributes=attributes; this.title=title; this.artist=artist; this.album=album;
        }
        HeaderRaw read(Object owner) throws Exception {
            String declared=(String)declaredType.invoke(owner);
            if (!type.equals(declared) && !("library-"+type).equals(declared)) return null;
            String ownId=(String)id.invoke(owner), cloudId=(String)cloud.invoke(owner);
            Object persistent=pid.invoke(owner);
            long local=persistent instanceof Long ? ((Long)persistent).longValue() : 0;
            if ((ownId==null || ownId.isEmpty()) && local==0) return null;
            Object attrs=attributes.invoke(owner);
            if (attrs==null) return null;
            String name=(String)title.invoke(owner);
            if (name==null) return null;
            String artistName=type.equals("artists")||type.equals("playlists") ? "" : (String)artist.invoke(attrs);
            return new HeaderRaw(owner,attrs,type,declared,ownId,cloudId,local,
                new String[]{name,artistName,album==null?"":(String)album.invoke(attrs)},
                type.equals("albums")?representativePersistentId(owner):0);
        }
    }
    private static final class HeaderRaw {
        final Object owner, attributes;
        final String type, declaredType, id, cloud;
        final long persistent, representativePersistentId;
        final String[] labels;
        HeaderRaw(Object owner,Object attrs,String type,String declared,String id,String cloud,long pid,String[] labels,long representative) {
            this.owner=owner;attributes=attrs;this.type=type;declaredType=declared;this.id=id;this.cloud=cloud;persistent=pid;this.labels=labels;
            representativePersistentId=representative;
        }
        boolean same(HeaderRaw b) {
            return b!=null && owner==b.owner && attributes==b.attributes && persistent==b.persistent
                && representativePersistentId==b.representativePersistentId
                && type.equals(b.type) && declaredType.equals(b.declaredType) && Objects.equals(id,b.id)
                && Objects.equals(cloud,b.cloud) && Arrays.equals(labels,b.labels);
        }
    }
    /** Synchronous authority from an audited catalog-search controller/binder.
     * The guard proves the current host ownership, never a name or ID match.
     * Originals live only for this call and remain subject to normal cache proof. */
    private static final class CatalogArtistFrame {
        final CatalogArtistFrame prior;
        final java.util.function.Predicate<Object> guard;
        final long generation=ContentLanguageRuntime.projectionGeneration();
        final java.util.IdentityHashMap<Object,Object> originals=new java.util.IdentityHashMap<>();
        CatalogArtistFrame(CatalogArtistFrame prior,java.util.function.Predicate<Object> guard){this.prior=prior;this.guard=guard;}
    }
    static Object beginCatalogArtistSource(java.util.function.Predicate<Object> guard){
        CatalogArtistFrame frame=new CatalogArtistFrame(catalogArtistFrame.get(),guard);
        catalogArtistFrame.set(frame);return frame;
    }
    static void endCatalogArtistSource(Object token){
        if(!(token instanceof CatalogArtistFrame)||catalogArtistFrame.get()!=token)return;
        CatalogArtistFrame prior=((CatalogArtistFrame)token).prior;
        if(prior==null)catalogArtistFrame.remove();else catalogArtistFrame.set(prior);
    }
    // Unknown permits independent host/origin evidence. A managed negative
    // scope must also veto those older proofs for a reused library-search row.
    private static int catalogArtistScope(Object owner){
        CatalogArtistFrame frame=catalogArtistFrame.get();
        if(frame==null||frame.guard==null)return 0;
        if(originalValuesRequested()||!ContentLanguageRenderHooks.isActive()
                ||frame.generation!=ContentLanguageRuntime.projectionGeneration())return -1;
        try{
            if(!frame.guard.test(owner))return -1;
            Object previous=frame.originals.get(owner);
            if(previous==Boolean.FALSE)return -1;
            HeaderAccess access=headerAccess.get(owner.getClass());
            HeaderRaw current=access==null?null:withOriginalValues(()->access.read(owner));
            if(current==null||!"artists".equals(current.declaredType)||catalogId(current.id).isEmpty())return -1;
            if(previous==null){
                if(frame.originals.size()>=128)return -1;
                frame.originals.put(owner,current);
            }else if(!(previous instanceof HeaderRaw)||!((HeaderRaw)previous).same(current)){
                frame.originals.put(owner,Boolean.FALSE);return -1;
            }
            return frame.guard.test(owner)&&frame.generation==ContentLanguageRuntime.projectionGeneration()
                &&ContentLanguageRenderHooks.isActive()?1:-1;
        }catch(Throwable failure){reportFailure("catalog_artist_scope",failure);return -1;}
    }
    static final class HeaderSnapshot {
        private final HeaderRaw raw;
        private final Key key;
        final long generation;
        final String type, originalTitle, originalArtist, title, artist;
        final boolean hasCatalog;
        HeaderSnapshot(HeaderRaw raw,Key key,long generation,String[] display) {
            this.raw=raw;this.key=key;this.generation=generation;type=raw.type;hasCatalog=key!=null;
            originalTitle=raw.labels[0];originalArtist=raw.labels[1];title=display[0];artist=display[1];
        }
    }
    /** A visible binding owns this read snapshot, never a catalog/source grant.
     * It is consumed only by concrete audited row bindings on the main thread. */
    static final class VisibleSnapshot {
        private final HeaderRaw raw;
        private final Key key;
        final long generation;
        final String type,originalTitle,originalArtist,originalAlbum,title,artist,album;
        final boolean hasCatalog;
        VisibleSnapshot(HeaderRaw raw,Key key,long generation,String[] display) {
            this.raw=raw;this.key=key;this.generation=generation;type=raw.type;hasCatalog=key!=null;
            originalTitle=raw.labels[0];originalArtist=raw.labels[1];originalAlbum=raw.labels[2];
            title=display[0];artist=display[1];album=display[2];
        }
    }
    static VisibleSnapshot captureVisibleSnapshot(Object owner) {
        if(!ContentLanguageRuntime.isAuditedHost()||Looper.getMainLooper()==null
                ||Looper.myLooper()!=Looper.getMainLooper()||!renderAttributeAccessAllowed())return null;
        HeaderAccess access=owner==null?null:visibleAccess.get(owner.getClass());
        Identity identity=owner==null?null:entityIdentities.get(owner.getClass());
        if(access==null||identity==null)return null;
        Object scope=ContentLanguageRenderHooks.beginLibraryRender(owner);
        if(scope==null)return null;
        long generation=ContentLanguageRuntime.projectionGeneration();
        insideLookup.set(Boolean.TRUE);
        try {
            HeaderRaw raw=access.read(owner);
            if(raw==null)return null;
            Key key=identity.get(owner);
            String[] display=raw.labels;
            if(key!=null) {
                if(!raw.type.equals(key.type)||!Arrays.equals(raw.labels,key.baseline)||raw.representativePersistentId!=key.representativePersistentId
                        ||(key.generation>=0&&key.generation!=generation))return null;
                if(!key.sourceResolved)ContentLanguageRuntime.observeVisible(key.type,key.catalog,key.source,key.baseline,true,key.representativePersistentId);
                display=ContentLanguageRuntime.lookupDisplayFields(key.type,key.catalog,key.source,
                    raw.labels[0],raw.labels[1],raw.labels[2],key.representativePersistentId);
            }
            if(display==null||display.length!=3||!raw.same(access.read(owner))
                    ||!Objects.equals(key,identity.get(owner))||generation!=ContentLanguageRuntime.projectionGeneration()
                    ||!ContentLanguageRuntime.isAuditedHost())return null;
            return new VisibleSnapshot(raw,key,generation,display);
        }catch(Throwable failure){reportFailure("visible_snapshot",failure);return null;}
        finally{insideLookup.remove();ContentLanguageRenderHooks.endLibraryRender(scope);}
    }
    static boolean sameVisibleOwner(VisibleSnapshot prior,VisibleSnapshot current) {
        if(prior==null||current==null||!prior.raw.same(current.raw))return false;
        return prior.key==null||current.key==null||(prior.key.type.equals(current.key.type)
            &&prior.key.catalog.equals(current.key.catalog)&&Objects.equals(prior.key.source,current.key.source));
    }
    static boolean isVisibleSnapshotCurrent(VisibleSnapshot snapshot) {
        if(snapshot==null||!ContentLanguageRuntime.isAuditedHost()||Looper.getMainLooper()==null
                ||Looper.myLooper()!=Looper.getMainLooper()||!renderAttributeAccessAllowed()
                ||snapshot.generation!=ContentLanguageRuntime.projectionGeneration())return false;
        HeaderAccess access=visibleAccess.get(snapshot.raw.owner.getClass());
        Identity identity=entityIdentities.get(snapshot.raw.owner.getClass());
        if(access==null||identity==null)return false;
        insideLookup.set(Boolean.TRUE);
        try {
            if(!snapshot.raw.same(access.read(snapshot.raw.owner))
                    ||!Objects.equals(snapshot.key,identity.get(snapshot.raw.owner)))return false;
            // Cache/source revocation can occur within the same display epoch.
            // Recheck the current memory projection before publishing old text.
            String[] display=snapshot.key==null?snapshot.raw.labels:ContentLanguageRuntime.lookupDisplayFields(
                snapshot.key.type,snapshot.key.catalog,snapshot.key.source,
                snapshot.raw.labels[0],snapshot.raw.labels[1],snapshot.raw.labels[2],snapshot.key.representativePersistentId);
            return Arrays.equals(display,new String[]{snapshot.title,snapshot.artist,snapshot.album})
                &&snapshot.raw.same(access.read(snapshot.raw.owner))
                &&Objects.equals(snapshot.key,identity.get(snapshot.raw.owner))
                &&snapshot.generation==ContentLanguageRuntime.projectionGeneration()&&ContentLanguageRuntime.isAuditedHost();
        }catch(Throwable failure){reportFailure("visible_current",failure);return false;}
        finally{insideLookup.remove();}
    }

    /** Memory-only, whole-group lookup; only the concrete main-thread header
     * adapter may consume it. A missing/rejected catalog returns host originals. */
    static HeaderSnapshot captureHeaderSnapshot(Object owner) {
        Object scope=ContentLanguageRenderHooks.beginLibraryRender(owner);
        try{return captureHeaderSnapshot(owner, false);}
        finally{ContentLanguageRenderHooks.endLibraryRender(scope);}
    }
    private static HeaderSnapshot captureHeaderSnapshot(Object owner, boolean scopedRender) {
        if (!ContentLanguageRuntime.isAuditedHost() || Looper.getMainLooper()==null
                || (Looper.myLooper()!=Looper.getMainLooper() && !(scopedRender && ContentLanguageRenderHooks.isActive()))
                || !renderAttributeAccessAllowed()) return null;
        HeaderAccess access=owner==null ? null : headerAccess.get(owner.getClass());
        Identity identity=owner==null ? null : entityIdentities.get(owner.getClass());
        if (access==null || identity==null) return null;
        long generation=ContentLanguageRuntime.projectionGeneration();
        insideLookup.set(Boolean.TRUE);
        try {
            HeaderRaw raw=access.read(owner);
            if (raw==null) return null;
            Key key=identity.get(owner);
            String[] display=raw.labels;
            if (key!=null) {
                if (!raw.type.equals(key.type) || !Arrays.equals(raw.labels,key.baseline)
                        || raw.representativePersistentId!=key.representativePersistentId) return null;
                if (!key.sourceResolved) ContentLanguageRuntime.observeVisible(key.type,key.catalog,key.source,key.baseline,true,key.representativePersistentId);
                display=ContentLanguageRuntime.lookupDisplayFields(key.type,key.catalog,key.source,
                    raw.labels[0],raw.labels[1],raw.labels[2],key.representativePersistentId);
                hits.incrementAndGet();
            }
            if (display==null || display.length!=3 || !raw.same(access.read(owner))
                    || !Objects.equals(key,identity.get(owner)) || generation!=ContentLanguageRuntime.projectionGeneration()
                    || !ContentLanguageRuntime.isAuditedHost()) return null;
            return new HeaderSnapshot(raw,key,generation,display);
        } catch(Throwable failure) { reportFailure("header_snapshot",failure);return null; }
        finally { insideLookup.remove(); }
    }
    static boolean sameHeaderOwner(HeaderSnapshot prior,HeaderSnapshot current) {
        if (prior==null || current==null || !prior.raw.same(current.raw)) return false;
        // Revocation/missing cache may restore only the same host originals.
        // A different positive catalog association never inherits this proof.
        return prior.key==null || current.key==null || (prior.key.type.equals(current.key.type)
            && prior.key.catalog.equals(current.key.catalog) && Objects.equals(prior.key.source,current.key.source));
    }
    static boolean isHeaderSnapshotCurrent(HeaderSnapshot snapshot) {
        return isHeaderSnapshotCurrent(snapshot, false);
    }
    static String projectPlaylistEditorial(HeaderSnapshot snapshot, String original) {
        if(snapshot==null||snapshot.key==null||!"playlists".equals(snapshot.type)||!isHeaderSnapshotCurrent(snapshot))return original;
        Key key=snapshot.key;
        String value=ContentLanguageRuntime.lookupPlaylistEditorial(key.catalog,key.source,key.baseline[0],original);
        return isHeaderSnapshotCurrent(snapshot)?value:original;
    }
    private static boolean isHeaderSnapshotCurrent(HeaderSnapshot snapshot, boolean scopedRender) {
        if (snapshot==null || !ContentLanguageRuntime.isAuditedHost()
                || (Looper.myLooper()!=Looper.getMainLooper() && !(scopedRender && ContentLanguageRenderHooks.isActive()))
                || snapshot.generation!=ContentLanguageRuntime.projectionGeneration() || !renderAttributeAccessAllowed()) return false;
        HeaderAccess access=headerAccess.get(snapshot.raw.owner.getClass());
        Identity identity=entityIdentities.get(snapshot.raw.owner.getClass());
        if (access==null || identity==null) return false;
        insideLookup.set(Boolean.TRUE);
        try {
            if(!snapshot.raw.same(access.read(snapshot.raw.owner))
                    ||!Objects.equals(snapshot.key,identity.get(snapshot.raw.owner)))return false;
            String[] display=snapshot.key==null?snapshot.raw.labels:ContentLanguageRuntime.lookupDisplayFields(
                snapshot.key.type,snapshot.key.catalog,snapshot.key.source,
                snapshot.raw.labels[0],snapshot.raw.labels[1],snapshot.raw.labels[2],snapshot.key.representativePersistentId);
            return display!=null&&display.length==3&&Objects.equals(display[0],snapshot.title)&&Objects.equals(display[1],snapshot.artist)
                &&snapshot.raw.same(access.read(snapshot.raw.owner))&&Objects.equals(snapshot.key,identity.get(snapshot.raw.owner))
                &&snapshot.generation==ContentLanguageRuntime.projectionGeneration()&&ContentLanguageRuntime.isAuditedHost();
        } catch(Throwable failure) { reportFailure("header_current",failure);return false; }
        finally { insideLookup.remove(); }
    }

    /** Exact official HTML is handed back to the host's audited description
     * binding; this class never parses or writes rich-text controls itself. */
    static final class BiographySnapshot {
        private final HeaderSnapshot header;
        private final Method biography;
        final String original, value;
        BiographySnapshot(HeaderSnapshot header, Method biography, String original, String value) {
            this.header=header;this.biography=biography;this.original=original;this.value=value;
        }
    }
    static BiographySnapshot captureBiographySnapshot(Object owner, Method biography) {
        HeaderSnapshot header=captureHeaderSnapshot(owner, true);
        if (header==null || !"artists".equals(header.type) || biography==null
                || !"getArtistBio".equals(biography.getName()) || biography.getReturnType()!=String.class
                || biography.getParameterTypes().length!=0 || Modifier.isStatic(biography.getModifiers())
                || !biography.getDeclaringClass().isInstance(header.raw.attributes)) return null;
        try {
            String original=withOriginalValues(()->(String)biography.invoke(header.raw.attributes));
            Key key=header.key;
            String value=key==null ? original : ContentLanguageRuntime.lookupArtistBiography(key.catalog,key.source,
                key.baseline[0],key.baseline[1],key.baseline[2],original);
            if (!Objects.equals(original,withOriginalValues(()->(String)biography.invoke(header.raw.attributes)))
                    || !isHeaderSnapshotCurrent(header,true)) return null;
            return new BiographySnapshot(header,biography,original,value);
        } catch(Throwable failure) { reportFailure("biography_snapshot",failure);return null; }
    }
    static boolean sameBiographyOwner(BiographySnapshot prior, BiographySnapshot current) {
        return prior!=null && current!=null && prior.biography.equals(current.biography)
            && sameHeaderOwner(prior.header,current.header) && Objects.equals(prior.original,current.original);
    }
    static boolean isBiographySnapshotCurrent(BiographySnapshot snapshot) {
        if (snapshot==null || !isHeaderSnapshotCurrent(snapshot.header,true)) return false;
        try {
            return Objects.equals(snapshot.original,withOriginalValues(()->(String)snapshot.biography.invoke(snapshot.header.raw.attributes)))
                && isHeaderSnapshotCurrent(snapshot.header,true);
        } catch(Throwable failure) { reportFailure("biography_current",failure);return false; }
    }
    /** A nested EditorialNotes instance is bound to one exact Album owner. The
     * document is never inferred from matching HTML on an unrelated object. */
    static final class EditorialSnapshot {
        private final HeaderSnapshot header;
        private final Method notes,standard;
        private final Object document;
        final String original,value,originalTitle,title;
        EditorialSnapshot(HeaderSnapshot header,Method notes,Method standard,Object document,String original,String value){
            this.header=header;this.notes=notes;this.standard=standard;this.document=document;this.original=original;this.value=value;
            originalTitle=header.originalTitle;title=header.title;
        }
    }
    static EditorialSnapshot captureEditorialSnapshot(Object owner,Method notes,Method standard){
        HeaderSnapshot header=captureHeaderSnapshot(owner,true);
        if(header==null||!"albums".equals(header.type)||notes==null||standard==null
                ||!"getEditorialNotes".equals(notes.getName())||!"getStandard".equals(standard.getName())
                ||standard.getReturnType()!=String.class||notes.getParameterTypes().length!=0||standard.getParameterTypes().length!=0
                ||Modifier.isStatic(notes.getModifiers())||Modifier.isStatic(standard.getModifiers())
                ||notes.getReturnType()!=standard.getDeclaringClass()||!notes.getDeclaringClass().isInstance(header.raw.attributes))return null;
        try{
            Object document=withOriginalValues(()->notes.invoke(header.raw.attributes));
            String original=document==null?null:withOriginalValues(()->(String)standard.invoke(document));
            Key key=header.key;
            String value=key==null?original:ContentLanguageRuntime.lookupAlbumEditorial(key.catalog,key.source,
                key.baseline[0],key.baseline[1],key.baseline[2],original);
            EditorialSnapshot snapshot=new EditorialSnapshot(header,notes,standard,document,original,value);
            return isEditorialSnapshotCurrent(snapshot)?snapshot:null;
        }catch(Throwable failure){reportFailure("editorial_snapshot",failure);return null;}
    }
    static boolean sameEditorialOwner(EditorialSnapshot prior,EditorialSnapshot current){
        return prior!=null&&current!=null&&prior.notes.equals(current.notes)&&prior.standard.equals(current.standard)
            &&prior.document==current.document&&sameHeaderOwner(prior.header,current.header)&&Objects.equals(prior.original,current.original);
    }
    static boolean isEditorialSnapshotCurrent(EditorialSnapshot snapshot){
        if(snapshot==null||!isHeaderSnapshotCurrent(snapshot.header,true))return false;
        try{
            Object document=withOriginalValues(()->snapshot.notes.invoke(snapshot.header.raw.attributes));
            return document==snapshot.document&&Objects.equals(snapshot.original,document==null?null:withOriginalValues(()->(String)snapshot.standard.invoke(document)))
                &&isHeaderSnapshotCurrent(snapshot.header,true);
        }catch(Throwable failure){reportFailure("editorial_current",failure);return false;}
    }

    private static String project(Key key, String field, String original) {
        hits.incrementAndGet();
        if(!key.sourceResolved && key.baseline!=null && (key.source!=null || key.catalogDisplay))
            ContentLanguageRuntime.observeVisible(key.type,key.catalog,key.source,key.baseline,ContentLanguageRenderHooks.isActive(),key.representativePersistentId);
        if(key.catalogDisplay && key.baseline!=null){
            int index=field.equals("title")?0:field.equals("artist")?1:field.equals("album")?2:-1;
            if(index<0 || !Objects.equals(original,key.baseline[index]))return original;
            if(key.generation>=0 && key.generation!=ContentLanguageRuntime.projectionGeneration())return original;
            return ContentLanguageRuntime.lookupResource(key.type,key.catalog,field,original);
        }
        if (key.baseline != null) {
            int index = field.equals("title") ? 0 : field.equals("artist") ? 1 : field.equals("album") ? 2 : -1;
            if (index < 0) {traceGuard("unknown_field",key,null,field);return original;}
            if (!Objects.equals(key.baseline[index], original)) {
                ContentLanguageTrace.lazy("CONTENT_DISPLAY_GUARD",() -> new String[]{"reason","original_field_changed","resource",traceResource(key),"field",field,"baseline_mask",Integer.toString(1<<index)});
                return original;
            }
            if (key.generation >= 0 && key.generation != ContentLanguageRuntime.projectionGeneration()) {traceGuard("stale_model_provenance",key,null,field);return original;}
            String[] values = ContentLanguageRuntime.lookupDisplayFields(key.type, key.catalog, key.source,
                key.baseline[0], key.baseline[1], key.baseline[2],key.representativePersistentId);
            ContentLanguageTrace.lazy("CONTENT_DISPLAY_LOOKUP",() -> new String[]{"stage","full_group","resource",traceResource(key),"type",key.type,
                "field",field,"changed_mask",Integer.toString(changedMask(key.baseline,values)),"source","persistent_snapshot_lookup"});
            return values[index];
        }
        // A source alias by itself cannot authorize one unedited field from a
        // partially hand-edited resource. All library displays require the full
        // raw group above to match one current account/language cache entry.
        if (key.source != null) {traceGuard("source_without_original_group",key,null,field);return original;}
        String value=ContentLanguageRuntime.lookupResource(key.type,key.catalog,field,original);
        ContentLanguageTrace.lazy("CONTENT_DISPLAY_LOOKUP",() -> new String[]{"stage","catalog_field","resource",traceResource(key),"type",key.type,
            "field",field,"changed",Boolean.toString(!Objects.equals(value,original)),"source","persistent_snapshot_lookup"});
        return value;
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
        guardOriginal(fromPlayback);
    }

    /** Preserve raw host fields while retaining verified API-to-native catalog provenance beside the model. */
    private static void guardModelConversion(Method method,Identity identity){
        if(!originalGuards.add(method))return;
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                enterOriginal();
                try{p.setObjectExtra("amh.content.conversion",identity.get(p.thisObject));}
                catch(Throwable failure){reportFailure("conversion_identity_before",failure);}
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                try{
                    Object initial=p.getObjectExtra("amh.content.conversion"),model=p.getResult();
                    if(p.hasThrowable() || !(initial instanceof Key) || model==null || model.getClass()!=songClass)return;
                    Key key=(Key)initial;
                    if(!"songs".equals(key.type) || key.baseline==null || !key.equals(identity.get(p.thisObject)))return;
                    Object id=songClass.getMethod("getSubscriptionStoreId").invoke(model);
                    if(!key.catalog.equals(id))return;
                    String[] raw=readLabels(model,songLabels);
                    for(int i=0;i<3;i++)if(!Objects.toString(raw[i],"").equals(Objects.toString(key.baseline[i],"")))return;
                    registerModelOrigin(model,key.catalog,key.source,raw,ContentLanguageRuntime.projectionGeneration(),key.catalogDisplay,key.sourceResolved);
                }catch(Throwable failure){reportFailure("conversion_identity_after",failure);}
                finally{leaveOriginal();}
            }
        });
    }

    private static void guardOriginal(Member member) {
        if (!originalGuards.add(member)) return;
        XposedBridge.hookMethod(member, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) { enterOriginal(); }
            @Override protected void afterHookedMethod(MethodHookParam param) { leaveOriginal(); }
        });
    }

    static boolean originalValuesRequested() {
        Integer depth = originalValues.get(); return depth != null && depth > 0;
    }
    static void enterOriginalValues() { enterOriginal(); }
    static void leaveOriginalValues() { leaveOriginal(); }

    private static void enterOriginal() {
        Integer depth = originalValues.get();
        originalValues.set(depth == null ? 1 : depth + 1);
    }

    private static void leaveOriginal() {
        Integer depth = originalValues.get();
        if (depth == null || depth <= 1) originalValues.remove();
        else originalValues.set(depth - 1);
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
        if (ContentLanguageRenderHooks.isScoped() && !ContentLanguageRenderHooks.isActive()) return true;
        if (main == null || (Looper.myLooper() != main && !ContentLanguageRenderHooks.isActive())) return true;
        Integer depth = originalValues.get();
        return depth != null && depth > 0;
    }

    private static String catalogId(Object candidate) {
        if (!(candidate instanceof String)) return "";
        String id = (String) candidate;
        if (id.isEmpty() || id.length() > 20) return "";
        if (id.charAt(0) == '0') return "";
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
        if (main == null || (Looper.myLooper() != main && !ContentLanguageRenderHooks.isActive())) return;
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
     * Media3 metadata and known queue adapters receive separate host refresh
     * requests; neither count proves a visible repaint on a real device.
     */
    static int refresh() {
        ContentLanguageRenderHooks.requestRefresh();
        int metadataRequests = ContentLanguageMediaMetadataHooks.refresh();
        final Method notify = notifyChange;
        final Class<?> song = songClass;
        if (notify == null || song == null) {
            ContentLanguageTrace.event("CONTENT_DISPLAY_REFRESH","stage","rejected","reason","contract_unavailable","count","0");return -1;
        }
        final List<Object> batch = new ArrayList<>();
        synchronized (observed) {
            for (int i = observed.size() - 1; i >= 0; i--) {
                Object current = observed.get(i).get();
                if (current == null) observed.remove(i);
                else if (observedTypes.containsKey(current.getClass())) batch.add(current);
            }
        }
        if (batch.isEmpty()) {ContentLanguageTrace.event("CONTENT_DISPLAY_REFRESH","stage","skipped","reason","no_observed_models","count","0");return 0;}
        if (!refreshPosted.compareAndSet(false,true)) {ContentLanguageTrace.event("CONTENT_DISPLAY_REFRESH","stage","coalesced","count",Integer.toString(batch.size()));return 0;}
        Runnable action = () -> {
            int requested = 0;
            try {
                for (Object current : batch) {
                    try { observedTypes.get(current.getClass()).invoke(current); requested++; }
                    catch (Throwable failure) { reportFailure("model_rebind", failure); }
                }
                rebindRequests.addAndGet(requested);
                ContentLanguageTrace.event("CONTENT_DISPLAY_REFRESH","stage","notified","count",Integer.toString(requested),"visual_verified","false");
                HostRuntime.log("CONTENT_DISPLAY_REBIND_REQUESTED", "observed_models=" + requested
                    + " visual_acceptance_unverified=true metadata_refresh_requested=" + metadataRequests);
            } finally { refreshPosted.set(false); }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) action.run();
        else if (!new Handler(Looper.getMainLooper()).post(action)) {
            refreshPosted.set(false);
            ContentLanguageTrace.event("CONTENT_DISPLAY_REFRESH","stage","rejected","reason","handler_rejected","count",Integer.toString(batch.size()));
            return -1;
        }
        return batch.size();
    }

    static String diagnostics() {
        return "installed=" + installed + " getter_hits=" + hits.get()
            + " projections=" + changes.get() + " model_notifications=" + rebindRequests.get()
            + " errors=" + failures.get() + " host_acceptance=unverified metadata={"
            + ContentLanguageMediaMetadataHooks.diagnostics() + "} render={" + ContentLanguageRenderHooks.diagnostics() + "}";
    }

    private static String traceResource(Key key) {return key==null?"none":ContentLanguageTrace.ref("resource",key.type+":"+key.catalog);}
    private static String traceModel(Object model) {return model==null?"none":ContentLanguageTrace.ref("model",model.getClass().getName()+":"+System.identityHashCode(model));}
    private static int changedMask(String[] before,String[] after) {
        int result=0;for(int i=0;i<3;i++)if(!Objects.equals(before==null?null:before[i],after==null?null:after[i]))result|=1<<i;return result;
    }
    private static void traceGuard(String reason,Key key,Object model,String field) {
        ContentLanguageTrace.lazy("CONTENT_DISPLAY_GUARD",() -> new String[]{"reason",reason,"resource",traceResource(key),"model",traceModel(model),
            "owner",model==null?"unknown":model.getClass().getSimpleName(),"field",field});
    }

    private static void reportFailure(String stage, Throwable failure) {
        Throwable cause = failure instanceof InvocationTargetException
            && failure.getCause() != null ? failure.getCause() : failure;
        if (cause instanceof VirtualMachineError || cause instanceof ThreadDeath) throw (Error) cause;
        ContentLanguageTrace.failure("display_"+stage,cause);
        if (failures.getAndIncrement() < 6)
            HostRuntime.log("CONTENT_DISPLAY_SKIPPED", "stage=" + stage
                + " cause=" + cause.getClass().getSimpleName());
    }
}
