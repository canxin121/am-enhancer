package cn.cxits.amenhancer;

import android.os.Bundle;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Resolves only explicit catalog associations for the 7.0 display objects. */
final class ContentLanguage700Entity {
    static final String MUSIC = "com.apple.android.music.";
    private static final String MODELS = MUSIC + "mediaapi.models.";
    final Class<?> entity, song, album, playlist, station, playback, nativeSong, collectionItem;
    final Class<?> recommendation;
    private final Class<?> albumLibrary, nativeAlbum, nativeArtist, albumItem, editorialItem;
    private final Method id, type, title, attrs, artist, curator, provider, albumName, params, catalog, cloud, albumCloud, artistCloud, songCloud;
    private final Method description, descriptionStandard, editorial, editorialStandard, editorialShort;
    private final Method relationships, related, next, library, localId, storeId, meta, catalogIds, fromLibrary;
    private final Method subscription, nativeType, nativeTitle, nativeCredit, nativeCollection, nativeId, nativeSubtitle, persistent;
    private final Method favoritePlaylist, playlistType, kind, playId, playKind;
    private final Map<Class<?>, String> kinds = new HashMap<>();
    private final WeakKeys<String> nativeCatalog = new WeakKeys<>();
    private final WeakKeys<ContentLanguage700Metadata.Key> collectionKeys = new WeakKeys<>();
    private final AppleMusic7Release release;

    ContentLanguage700Entity(ClassLoader loader) throws Exception {
        this(loader, null);
    }

    ContentLanguage700Entity(ClassLoader loader, AppleMusic7Release release) throws Exception {
        this.release = release;
        entity = Class.forName(MODELS + "MediaEntity", false, loader);
        song = Class.forName(MODELS + "Song", false, loader);
        album = Class.forName(MODELS + "Album", false, loader);
        playlist = Class.forName(MODELS + "Playlist", false, loader);
        station = Class.forName(MODELS + "RadioStation", false, loader);
        recommendation = Class.forName(MODELS + "Recommendation", false, loader);
        editorialItem = Class.forName(MODELS + "EditorialItem", false, loader);
        for (String kind : new String[] {"Song", "Album", "Artist"}) {
            String resource = kind.toLowerCase(java.util.Locale.ROOT) + "s";
            kinds.put(Class.forName(MODELS + kind, false, loader), resource);
            kinds.put(Class.forName(MODELS + "Library" + kind, false, loader), "library-" + resource);
        }
        kinds.put(Class.forName(MODELS + "MusicVideo", false, loader), "music-videos");
        kinds.put(playlist, "playlists");
        kinds.put(station, "stations");
        Class<?> attributes = Class.forName(MODELS + "internals.Attributes", false, loader);
        Class<?> descriptionType = Class.forName(MODELS + "internals.Description", false, loader);
        Class<?> editorialType = Class.forName(MODELS + "internals.EditorialNotes", false, loader);
        Class<?> playParams = Class.forName(MODELS + "internals.PlayParams", false, loader);
        Class<?> relationship = Class.forName(MODELS + "internals.Relationship", false, loader);
        Class<?> relationshipRows = java.lang.reflect.Array.newInstance(entity, 0).getClass();
        Class<?> libraryAttributes = Class.forName(MODELS + "internals.LibraryAttributes", false, loader);
        albumLibrary = Class.forName(MODELS + "internals.AlbumLibraryAttributes", false, loader);
        Class<?> metadata = Class.forName(MODELS + "internals.Meta", false, loader);
        id = getter(entity, "getId", String.class);
        cloud = getter(entity, "getUniversalCloudLibraryId", String.class);
        type = getter(entity, "getType", String.class);
        title = getter(entity, "getTitle", String.class);
        attrs = getter(entity, "getAttributes", attributes);
        artist = getter(attributes, "getArtistName", String.class);
        curator = getter(attributes, "getCuratorName", String.class);
        provider = getter(attributes, "getStationProviderName", String.class);
        kind = getter(attributes, "getKind", String.class);
        playlistType = getter(attributes, "getPlaylistType", String.class);
        favoritePlaylist = getter(playlist, "isFavoritePlaylist", boolean.class);
        description = getter(attributes, "getDescription", descriptionType);
        descriptionStandard = getter(descriptionType, "getStandard", String.class);
        editorial = getter(attributes, "getEditorialNotes", editorialType);
        editorialStandard = getter(editorialType, "getStandard", String.class);
        editorialShort = getter(editorialType, "getShort", String.class);
        albumName = getter(attributes, "getAlbumName", String.class);
        params = getter(attributes, "getPlayParams", playParams);
        catalog = getter(playParams, "getCatalogId", String.class);
        playId = getter(playParams, "getId", String.class);
        playKind = getter(playParams, "getKind", String.class);
        relationships = getter(entity, "getRelationships", Map.class);
        related = getter(relationship, "getEntities", relationshipRows);
        next = getter(relationship, "getNext", String.class);
        library = getter(entity, "getLibraryAttributes", libraryAttributes);
        localId = getter(libraryAttributes, "getPersistentId", long.class);
        storeId = getter(albumLibrary, "getStoreId", String.class);
        meta = getter(entity, "getMeta", metadata);
        catalogIds = getter(metadata, "getCatalogIds", String[].class);
        fromLibrary = getter(entity, "isFromLibrary", Boolean.class);
        collectionItem = Class.forName(MUSIC + "model.CollectionItemView", false, loader);
        playback = Class.forName(MUSIC + "model.PlaybackItem", false, loader);
        nativeSong = Class.forName(MUSIC + "model.Song", false, loader);
        nativeAlbum = Class.forName(MUSIC + "model.Album", false, loader);
        albumItem = Class.forName(MUSIC + "model.AlbumCollectionItem", false, loader);
        nativeArtist = Class.forName(MUSIC + "model.ArtistCollectionItem", false, loader);
        subscription = getter(playback, "getSubscriptionStoreId", String.class);
        persistent = getter(collectionItem, "getPersistentId", long.class);
        nativeId = getter(collectionItem, "getId", String.class);
        nativeTitle = getter(collectionItem, "getTitle", String.class);
        nativeSubtitle = getter(collectionItem, "getSubTitle", String.class);
        nativeType = getter(nativeSong, "getContentType", int.class);
        nativeCredit = getter(playback, "getArtistName", String.class);
        nativeCollection = getter(playback, "getCollectionName", String.class);
        songCloud = getter(playback, "getCloudLibraryUniversalId", String.class);
        albumCloud = getter(albumItem, "getCloudId", String.class);
        artistCloud = getter(nativeArtist, "getCloudId", String.class);
    }

    void observeNativeRows(ClassLoader loader) throws Exception {
        // These converters copy store Adam IDs independently from persistent IDs.
        Class<?> converter = Class.forName(release != null && release.uses710Abi() ? "p9i" : "C6.a", false, loader);
        Class<?> reference = Class.forName("com.apple.android.medialibrary.javanative.medialibrary.svmodel."
            + "SVEntityNative$SVEntitySRef", false, loader);
        observeCollectionId(converter.getDeclaredMethod("b", reference), nativeAlbum, "albums");
        observeCollectionId(converter.getDeclaredMethod("c", reference), nativeArtist, "artists");

        observeNativeCopy(song, nativeSong);
        observeNativeCopy(album, nativeAlbum);
        observeNativeCopy(classFor("library-albums"), albumItem);
        observeNativeCopy(classFor("artists"), nativeArtist);
        for (Class<?> model : kinds.keySet()) {
            Method convert = model.getDeclaredMethod("toCollectionItemView", Bundle.class, boolean.class);
            if (convert.getReturnType() != collectionItem || java.lang.reflect.Modifier.isStatic(convert.getModifiers()))
                throw new NoSuchMethodException(model.getName() + ".toCollectionItemView");
            XposedBridge.hookMethod(convert, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam hook) throws Throwable {
                    if (!hook.hasThrowable() && hook.getResult() != null)
                        collectionKeys.put(hook.getResult(), key(hook.thisObject));
                }
            });
        }
    }

    private Class<?> classFor(String kind) {
        for (Map.Entry<Class<?>, String> entry : kinds.entrySet()) {
            if (kind.equals(entry.getValue())) return entry.getKey();
        }
        throw new IllegalArgumentException(kind);
    }

    private void observeCollectionId(Method convert, Class<?> result, String kind) throws Exception {
        if (convert.getReturnType() != result || !java.lang.reflect.Modifier.isStatic(convert.getModifiers()))
            throw new NoSuchMethodException(convert.toString());
        XposedBridge.hookMethod(convert, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) throws Throwable {
                Object item = hook.getResult();
                if (hook.hasThrowable() || item == null || item.getClass() != result) return;
                String catalog = (String) nativeId.invoke(item);
                ContentLanguage700Metadata.Key key = Long.toString((Long) persistent.invoke(item)).equals(catalog)
                    ? null : ContentLanguage700Metadata.Key.of(kind, catalog);
                if (key == null) key = cloudKey(kind, (String) (result == nativeAlbum ? albumCloud : artistCloud).invoke(item));
                collectionKeys.put(item, key);
            }
        });
    }

    private void observeNativeCopy(Class<?> model, Class<?> nativeItem) throws Exception {
        XposedBridge.hookMethod(model.getDeclaredConstructor(nativeItem), new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) throws Throwable {
                if (hook.hasThrowable()) return;
                ContentLanguage700Metadata.Key key = collectionKey(hook.args[0]);
                nativeCatalog.put(hook.thisObject, key == null || key.type.startsWith("library-") ? "" : key.id);
            }
        });
    }

    ContentLanguage700Metadata.Key key(Object owner) throws Exception {
        String model = owner == null ? null : kinds.get(owner.getClass());
        if (model == null) return null;
        boolean libraryModel = model.startsWith("library-");
        String resource = libraryModel ? model.substring(8) : model;
        if (!model.equals(type.invoke(owner))) return null;

        String captured = nativeCatalog.get(owner);
        Object local = library.invoke(owner);
        String ownId = (String) id.invoke(owner);
        boolean persistentId = local != null && Long.toString((Long) localId.invoke(local)).equals(ownId);
        if (!libraryModel && captured == null && !persistentId && !Boolean.TRUE.equals(fromLibrary.invoke(owner))) {
            return ContentLanguage700Metadata.Key.of(resource, ownId);
        }
        if ("playlists".equals(resource) || "stations".equals(resource)) return null;
        String associated = captured == null ? "" : captured;
        Object attributes = attrs.invoke(owner);
        Object play = attributes == null ? null : params.invoke(attributes);
        associated = merge(associated, play == null ? null : (String) catalog.invoke(play));

        Map<?, ?> relations = (Map<?, ?>) relationships.invoke(owner);
        if (relations != null && relations.containsKey("catalog")) {
            Object relation = relations.get("catalog");
            if (relation == null || nonempty((String) next.invoke(relation))) return null;
            Object[] targets = (Object[]) related.invoke(relation);
            if (targets == null || targets.length != 1 || targets[0] == null
                    || !resource.equals(type.invoke(targets[0]))) return null;
            String linked = (String) id.invoke(targets[0]);
            if (!ContentLanguageSourcePolicy.catalogId(linked)) return null;
            associated = merge(associated, linked);
        }
        Object metadata = meta.invoke(owner);
        String[] ids = metadata == null ? null : (String[]) catalogIds.invoke(metadata);
        if (ids != null && ids.length != 0) {
            if (ids.length != 1 || !ContentLanguageSourcePolicy.catalogId(ids[0])) return null;
            associated = merge(associated, ids[0]);
        }
        if ("albums".equals(resource) && albumLibrary.isInstance(local))
            associated = merge(associated, (String) storeId.invoke(local));
        if (associated == null) return null;
        if (!associated.isEmpty()) return ContentLanguage700Metadata.Key.of(resource, associated);
        if ("music-videos".equals(resource)) return null;
        ContentLanguage700Metadata.Key cloudId = cloudKey(resource, (String) cloud.invoke(owner));
        return cloudId == null && libraryModel ? cloudKey(resource, ownId) : cloudId;
    }

    String[] labels(Object owner) throws Exception {
        Object attributes = attrs.invoke(owner);
        Class<?> model = owner.getClass();
        boolean isPlaylist = playlist.isInstance(owner);
        Method credit = isPlaylist ? curator : model == station ? provider : artist;
        return new String[] {(String) title.invoke(owner), attributes == null ? null : (String) credit.invoke(attributes),
            attributes == null ? null : (String) albumName.invoke(attributes),
            isPlaylist && attributes != null ? playlistNotes(attributes) : null};
    }

    ContentLanguage700Metadata.Key homeKey(Object owner) throws Exception {
        if (owner.getClass() == station && "stations".equals(type.invoke(owner))) {
            Object attributes = attrs.invoke(owner);
            String stationId = (String) id.invoke(owner);
            if (attributes != null && "artistOnly".equals(kind.invoke(attributes))
                    && stationId != null && stationId.startsWith("ra.a-")) {
                Object play = params.invoke(attributes);
                if (play != null && "radioStation".equals(playKind.invoke(play)) && stationId.equals(playId.invoke(play))) {
                    // The artist-only station label is the catalog artist name. The renderer
                    // still requires that it match that artist's verified source name.
                    return ContentLanguage700Metadata.Key.of("artists", stationId.substring("ra.a-".length()));
                }
            }
        }
        return key(owner);
    }

    ContentLanguage700HomeText homeTitle(Object owner, String name) throws Exception {
        Class<?> model = owner.getClass();
        Object attributes = attrs.invoke(owner);
        if (attributes == null) return null;
        if (playlist.isInstance(owner)) return ContentLanguage700HomeText.playlist(name, (Boolean) favoritePlaylist.invoke(owner),
            (String) playlistType.invoke(attributes));
        if (model == station) return ContentLanguage700HomeText.station(name, (String) kind.invoke(attributes));
        if (model == recommendation && "personal-recommendation".equals(type.invoke(owner))
                && "music-recommendations".equals(kind.invoke(attributes))) return ContentLanguage700HomeText.shelf(name);
        if (model == editorialItem && "6444321639".equals(id.invoke(owner))
                && ContentLanguage700HomeText.REPLAY_MONTHLY.original.equals(name)) return ContentLanguage700HomeText.REPLAY_MONTHLY;
        return null;
    }

    boolean homeConcerts(Object owner) throws Exception {
        if (owner.getClass() != recommendation || !"personal-recommendation".equals(type.invoke(owner))) return false;
        Object attributes = attrs.invoke(owner);
        Object recommendationKind = attributes == null ? null : kind.invoke(attributes);
        return "concerts-for-you".equals(recommendationKind) || "MusicConcertsEmptyShelf".equals(recommendationKind);
    }

    private String playlistNotes(Object attributes) throws Exception {
        Object primary = description.invoke(attributes);
        String standard = primary == null ? null : (String) descriptionStandard.invoke(primary);
        if (nonempty(standard)) return standard;
        Object fallback = editorial.invoke(attributes);
        if (fallback == null) return null;
        standard = (String) editorialStandard.invoke(fallback);
        return nonempty(standard) ? standard : (String) editorialShort.invoke(fallback);
    }

    Method titleGetter() { return title; }

    Set<Method> subtitleGetters() throws Exception {
        Set<Method> getters = new HashSet<>();
        for (Class<?> model : kinds.keySet()) getters.add(getter(model, "getSubtitle", String.class));
        return getters;
    }

    Map<String, ContentLanguage700Metadata.Key> trackKeys(Object owner) throws Exception {
        Map<?, ?> relationMap = (Map<?, ?>) relationships.invoke(owner);
        Object tracks = relationMap == null ? null : relationMap.get("tracks");
        Object[] rows = tracks == null ? null : (Object[]) related.invoke(tracks);
        if (rows == null) return Collections.emptyMap();
        Map<String, ContentLanguage700Metadata.Key> keys = new HashMap<>();
        for (Object row : rows) {
            if (row == null) continue;
            String rowId = (String) id.invoke(row);
            ContentLanguage700Metadata.Key key = key(row);
            if (rowId == null) continue;
            if (keys.containsKey(rowId) && !java.util.Objects.equals(key, keys.get(rowId))) key = null;
            keys.put(rowId, key);
        }
        return keys;
    }

    ContentLanguage700Metadata.Key collectionKey(Object owner) throws Exception {
        ContentLanguage700Metadata.Key verified = collectionKeys.get(owner);
        if (verified != null) return verified;
        ContentLanguage700Metadata.Key playback = playerKey(owner);
        if (playback != null) return playback;
        if (owner != null && owner.getClass() == nativeSong && (Integer) nativeType.invoke(owner) == 1)
            return cloudKey("songs", (String) songCloud.invoke(owner));
        return null;
    }

    String[] collectionLabels(Object owner) throws Exception {
        if (owner.getClass() == nativeSong) return playerLabels(owner);
        return new String[] {(String) nativeTitle.invoke(owner), (String) nativeSubtitle.invoke(owner), null};
    }

    ContentLanguage700Metadata.Key playerKey(Object owner) throws Exception {
        if (owner == null || owner.getClass() != nativeSong || (Integer) nativeType.invoke(owner) != 1) return null;
        String catalogId = (String) subscription.invoke(owner);
        return Long.toString((Long) persistent.invoke(owner)).equals(catalogId)
            ? null : ContentLanguage700Metadata.Key.of("songs", catalogId);
    }

    String[] playerLabels(Object owner) throws Exception {
        return new String[] {(String) nativeTitle.invoke(owner), (String) nativeCredit.invoke(owner),
            (String) nativeCollection.invoke(owner)};
    }

    private static boolean nonempty(String value) { return value != null && !value.isEmpty(); }

    private static ContentLanguage700Metadata.Key cloudKey(String resource, String id) {
        return ContentLanguage700CatalogSource.libraryId(id) ? new ContentLanguage700Metadata.Key("library-" + resource, id) : null;
    }

    private static String merge(String current, String candidate) {
        if (current == null || !nonempty(candidate)) return current;
        if (!ContentLanguageSourcePolicy.catalogId(candidate)) return null;
        return current.isEmpty() || current.equals(candidate) ? candidate : null;
    }

    private static Method getter(Class<?> owner, String name, Class<?> result) throws Exception {
        Method method = owner.getMethod(name);
        if (method.getReturnType() != result || java.lang.reflect.Modifier.isStatic(method.getModifiers()))
            throw new NoSuchMethodException(owner.getName() + "." + name);
        return method;
    }

    /** Host model equality can be structural and its hash can change after binding. */
    static final class WeakKeys<V> {
        private final ReferenceQueue<Object> deleted = new ReferenceQueue<>();
        private final Map<Identity, V> contents = new HashMap<>();
        synchronized V get(Object owner) {
            if (owner == null) return null;
            prune();
            return contents.get(new Identity(owner, null));
        }
        synchronized void put(Object owner, V value) {
            prune();
            if (value == null) {
                contents.remove(new Identity(owner, null));
                return;
            }
            if (contents.size() >= 8192) contents.clear();
            contents.put(new Identity(owner, deleted), value);
        }
        private void prune() {
            Identity key;
            while ((key = (Identity) deleted.poll()) != null) contents.remove(key);
        }
        private static final class Identity extends WeakReference<Object> {
            private final int hash;
            Identity(Object referent, ReferenceQueue<Object> deleted) {
                super(referent, deleted);
                hash = System.identityHashCode(referent);
            }
            @Override public int hashCode() { return hash; }
            @Override public boolean equals(Object value) {
                if (value == this) return true;
                Object owner = get();
                return owner != null && value instanceof Identity && owner == ((Identity) value).get();
            }
        }
    }
}
