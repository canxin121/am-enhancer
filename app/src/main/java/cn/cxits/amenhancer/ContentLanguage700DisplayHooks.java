package cn.cxits.amenhancer;

import android.content.res.Resources;
import android.os.Bundle;
import android.os.Looper;
import android.text.Html;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Function;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Audited 7.0 Compose and DataBinding consumers of catalog names. */
final class ContentLanguage700DisplayHooks {
    private static final String MUSIC = ContentLanguage700Entity.MUSIC;
    private static final String HOME = MUSIC + "listennow.ListenNowEpoxyController$";
    private static final String FRAME = "amh.catalog.render";
    private static final Function<String, CharSequence> PLAYLIST_PREVIEW_NOTES =
        text -> Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY);
    private final ClassLoader loader;
    private final AppleMusic7Release release;
    private final boolean updated;
    private final boolean patch;
    private final String composerClass;
    private final ThreadLocal<Row> currentRow = new ThreadLocal<>();
    private final ThreadLocal<ArtistCard> artistCard = new ThreadLocal<>();
    private final ContentLanguage700Entity.WeakKeys<ContentLanguage700Metadata.Key> headerKeys =
        new ContentLanguage700Entity.WeakKeys<>();
    private final ContentLanguage700Entity.WeakKeys<Row> albumHeaders = new ContentLanguage700Entity.WeakKeys<>();
    private final ContentLanguage700Entity.WeakKeys<Row> trackRows = new ContentLanguage700Entity.WeakKeys<>();
    private final ContentLanguage700Entity.WeakKeys<ContentLanguage700Metadata.Key> queueKeys =
        new ContentLanguage700Entity.WeakKeys<>();
    private final ThreadLocal<ContentLanguage700Metadata.Key> openingPlaylistNotes = new ThreadLocal<>();
    private final ContentLanguage700Entity.WeakKeys<PlaylistNotes> playlistNotes = new ContentLanguage700Entity.WeakKeys<>();
    private final Map<Object, ViewBinding> viewBindings = new WeakHashMap<>();
    private static final String[][] BINDING_LABELS = {
        {"list_title", "list_subtitle"}, {"title", "subtitle", "grid_a_c_subtitle"}, {"title_view", "subtitle_view"},
        {"titleView", "subtitleView"}, {"title_grid_d2", "subtitle_d2"}, {"title_grid_e", "subtitle_e"},
        {"episode_item_title", "episode_item_subtitle"},
        {"collection_header_title", "collection_header_artist"}, {"header_title_textview"}, {"label"}
    };
    private int[][] bindingIds;
    private Field libraryTrackCredit, libraryArtistTitle;
    private ContentLanguage700Entity entities;
    private ContentLanguage700ViewRows views;
    private AppleMusic7Release.ComposeState<Long> renderState;
    private long renderRevision;
    private int failures;

    ContentLanguage700DisplayHooks(AppleMusic7Release release, ClassLoader loader) {
        this.release = release;
        this.loader = loader;
        updated = release != AppleMusic7Release.V700;
        patch = release.uses702Abi();
        composerClass = patch ? "z0.n" : "z0.m";
    }

    boolean install() throws Exception {
        entities = new ContentLanguage700Entity(loader);
        try { entities.observeNativeRows(loader); }
        catch (Exception | LinkageError error) { failure("native_identity", error); }
        int installed = 0;
        try {
            renderState = release.composeState(loader, 0L);
            installed += installSurface("library_compose", this::installLibrary);
            installed += installSurface("album_header", this::installAlbum);
            installed += installSurface("album_tracks_compose", this::installAlbumTracks);
            installed += installSurface("artist_cards_compose", this::installArtistCards);
        } catch (Exception | LinkageError error) { failure("compose_state", error); }
        try {
            Class<?> custom = type(MUSIC + "common.views.CustomTextView");
            if (!TextView.class.isAssignableFrom(custom)) throw new IllegalStateException("Catalog label type");
            views = new ContentLanguage700ViewRows(field(custom, "g", CharSequence.class), field(custom, "j", boolean.class),
                method(type("q8.T1"), "b", void.class, true, custom, boolean.class, CharSequence.class));
            installed += installSurface("player", () -> installPlayer(custom));
            installed += installSurface("search", () -> installSearch(custom));
            installed += installSurface("view_bindings", this::installDataBoundRows);
            installed += installSurface("collection_tracks", () -> installCollectionRows(custom));
            installed += installSurface("queue", () -> installQueue(custom));
        } catch (Exception | LinkageError error) { failure("view_formatter", error); }
        HostRuntime.log("CONTENT_700_METADATA_BINDINGS", "profile=" + release + " count=" + installed);
        return installed != 0;
    }

    private interface Installer { void install() throws Exception; }

    private int installSurface(String stage, Installer installer) {
        try {
            installer.install();
            return 1;
        } catch (Exception | LinkageError error) {
            failure(stage, error);
            return 0;
        }
    }

    private Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private void installLibrary() throws Exception {
        Class<?> composer = type(composerClass);
        Method render = method(type(MUSIC + "library3." + (updated ? "v0" : "n0")), "k", void.class, true,
            entities.entity, int.class, type(MUSIC + "library2.LibraryViewModel"),
            type(updated ? MUSIC + "library3.i" : "S.t"), type(updated ? "Sb.o" : "Ba.c"), composer, int.class);
        Class<?> modifier = type("O0.i"), style = type(release == AppleMusic7Release.V701 ? "z1.U" : "z1.X");
        Method title = method(type(updated ? "Xb.f" : "Wb.f"), "a", void.class, true,
            modifier, String.class, style, int.class, int.class, long.class, long.class, long.class,
            boolean.class, boolean.class, type("K1.h"), composer, int.class, int.class);
        Method subtitle = method(type(patch ? "w0.S5" : updated ? "w0.V5" : "w0.O5"), "b", void.class, true,
            String.class, modifier, long.class, long.class, type(updated ? "D1.n" : "D1.j"),
            type(updated ? "D1.p" : "D1.l"), type(updated ? "D1.f" : "D1.d"), long.class,
            type("K1.i"), type("K1.h"), long.class, int.class, boolean.class, int.class, int.class,
            type(updated ? "oi.l" : "pi.l"), style, composer, int.class, int.class, int.class);
        XposedBridge.hookMethod(render, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                hook.setObjectExtra(FRAME, currentRow.get());
                currentRow.remove();
                if (!onMain()) return;
                try {
                    Object entity = hook.args[0];
                    ContentLanguage700Metadata.Key key = entities.key(entity);
                    if (key != null) currentRow.set(new Row(key, entities.labels(entity)));
                } catch (Exception | LinkageError error) { failure("library_identity", error); }
            }
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                Row previous = (Row) hook.getObjectExtra(FRAME);
                if (previous == null) currentRow.remove();
                else currentRow.set(previous);
            }
        });
        hookComposeText(title, 1, 0);
        hookComposeText(subtitle, 0, 1);
    }

    private void hookComposeText(Method render, int argument, int label) {
        XposedBridge.hookMethod(render, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                Row row = currentRow.get();
                if (row == null || row.albumTrack || row.renderingTitle) return;
                if (label == 0) {
                    row.renderingTitle = true;
                    hook.setObjectExtra(FRAME, row);
                }
                String original = (String) hook.args[argument];
                if (original == null || !original.equals(row.labels[label])) return;
                try {
                    // The parent row has already entered its restart group.
                    renderState.get();
                    hook.args[argument] = ContentLanguage700Metadata.project(row.key, label, original, "library");
                    int changed = hook.args.length - (label == 0 ? 2 : 3);
                    hook.args[changed] = ((Integer) hook.args[changed]) & ~(14 << (3 * argument));
                } catch (Exception | LinkageError error) { failure("library_text", error); }
            }
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                Object owner = hook.getObjectExtra(FRAME);
                if (owner instanceof Row) ((Row) owner).renderingTitle = false;
            }
        });
    }

    private void installAlbum() throws Exception {
        Class<?> header = type("B7.d"), concrete = type("B7.d$a"), labels = type("B7.f");
        if (!header.isAssignableFrom(concrete)) throw new IllegalStateException("Album header ancestry");
        Method transform = method(type(MUSIC + "collection2.viewmodel.AlbumViewModel"), "transformToHeaderMetadata",
            header, false, entities.album);
        Class<?> content = type(MUSIC + "collection2.fragment.AlbumPageFragment$b");
        Field metadata = field(content, "H", header), presentation = field(content, "l", labels);
        Method bind = method(content, "invoke", Object.class, false, Object.class, Object.class);
        Field title = field(labels, "a", String.class), artist = field(labels, "b", String.class);
        Field favorite = field(labels, "c", boolean.class), explicit = field(labels, "d", boolean.class),
            titleInImage = field(labels, "e", boolean.class);
        Constructor<?> copy = labels.getDeclaredConstructor(String.class, String.class, boolean.class, boolean.class, boolean.class);
        Method render = method(type(patch ? "v7.E" : "v7.F"), "d", void.class, true,
            type(patch ? "v7.F" : "v7.G"), type("B7.c"), labels, type("H0.h"), type(composerClass), int.class);
        XposedBridge.hookMethod(transform, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                Object result = hook.getResult();
                if (hook.hasThrowable() || result == null || result.getClass() != concrete) return;
                try {
                    ContentLanguage700Metadata.Key key = entities.key(hook.args[0]);
                    if (key != null) headerKeys.put(result, key);
                } catch (Exception | LinkageError error) { failure("album_identity", error); }
            }
        });
        // The host remembers its header labels. Keep their association with the album at the point
        // where both are passed to the page content, then project the labels at each render.
        XposedBridge.hookMethod(bind, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                if (!onMain()) return;
                try {
                    Object value = presentation.get(hook.thisObject);
                    ContentLanguage700Metadata.Key key = headerKeys.get(metadata.get(hook.thisObject));
                    albumHeaders.put(value, key == null ? null : new Row(key,
                        new String[] {(String) title.get(value), (String) artist.get(value)}));
                } catch (Exception | LinkageError error) { failure("album_header_identity", error); }
            }
        });
        XposedBridge.hookMethod(render, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                Object value = hook.args[2];
                Row row = albumHeaders.get(value);
                if (row == null || !onMain()) return;
                try {
                    renderState.get();
                    String name = ContentLanguage700Metadata.project(row.key, 0, row.labels[0], "album");
                    String credit = ContentLanguage700Metadata.project(row.key, 1, row.labels[1], "album");
                    if (!Objects.equals(title.get(value), name) || !Objects.equals(artist.get(value), credit)) {
                        Object localized = copy.newInstance(name, credit, favorite.getBoolean(value),
                            explicit.getBoolean(value), titleInImage.getBoolean(value));
                        albumHeaders.put(localized, row);
                        hook.args[2] = localized;
                    }
                    // Recheck the labels argument even when this pass restores the source text.
                    hook.args[5] = ((Integer) hook.args[5]) & ~(14 << 6);
                } catch (Exception | LinkageError error) { failure("album_text", error); }
            }
        });
    }

    private void installAlbumTracks() throws Exception {
        Class<?> data = type("D7.n"), item = type("D7.h");
        Field track = field(item, "c", data), id = field(data, "a", String.class);
        Field title = field(data, "c", String.class), credit = field(data, "d", String.class);
        Method transform = method(type(MUSIC + "collection2.viewmodel.AlbumViewModel"), "transformToTrackList",
            List.class, false, entities.album);
        Class<?> label = type(patch ? "Sb.X5" : updated ? "Sb.Y5" : "Rb.a6");
        Class<?> style = type(release == AppleMusic7Release.V701 ? "z1.U" : "z1.X");
        Constructor<?> labelConstructor = label.getDeclaredConstructor(String.class, long.class, style, int.class);
        Field text = field(label, "a", String.class), color = field(label, "b", long.class),
            font = field(label, "c", style), lines = field(label, "d", int.class);
        Method render = method(type(patch ? "Sb.W5" : updated ? "Sb.X5" : "Rb.Z5"), "e", void.class, true,
            type("O0.i"), type("O0.i"), type(patch ? "Sb.B5" : updated ? "Sb.C5" : "Rb.E5"),
            label, label, label, long.class, boolean.class, type(composerClass), int.class, int.class);
        Class<?> first = type("y7.f"), alternate = type(release == AppleMusic7Release.V701 ? "y7.C" : "y7.B");
        Field firstTrack = field(first, "a", data), alternateTrack = field(alternate, "a", data);
        Method firstRender = method(first, "invoke", Object.class, false, Object.class, Object.class);
        Method alternateRender = method(alternate, "invoke", Object.class, false, Object.class, Object.class);

        XposedBridge.hookMethod(transform, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (hook.hasThrowable() || !(hook.getResult() instanceof List<?>)) return;
                try {
                    Map<String, ContentLanguage700Metadata.Key> keys = entities.trackKeys(hook.args[0]);
                    for (Object row : (List<?>) hook.getResult()) {
                        if (!item.isInstance(row)) continue;
                        Object model = track.get(row);
                        if (model == null) continue;
                        ContentLanguage700Metadata.Key key = keys.get(id.get(model));
                        if (key != null && ("songs".equals(key.type) || "library-songs".equals(key.type)))
                            trackRows.put(model, new Row(key,
                                new String[] {(String) title.get(model), (String) credit.get(model)}, true));
                    }
                } catch (Exception | LinkageError error) { failure("album_tracks_identity", error); }
            }
        });
        hookTrackRender(firstRender, firstTrack);
        hookTrackRender(alternateRender, alternateTrack);
        XposedBridge.hookMethod(render, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                Row row = currentRow.get();
                if (row == null || !row.albumTrack) return;
                try {
                    renderState.get();
                    for (int index = 0; index < row.labels.length; index++) {
                        Object value = hook.args[3 + index];
                        String original = row.labels[index];
                        if (value == null || original == null || !original.equals(text.get(value))) continue;
                        String translated = ContentLanguage700Metadata.project(row.key, index, original, "album_track");
                        if (!original.equals(translated)) {
                            hook.args[3 + index] = labelConstructor.newInstance(translated, color.get(value),
                                font.get(value), lines.get(value));
                        }
                        // Both a new translation and a restored original need a change check.
                        hook.args[9] = ((Integer) hook.args[9]) & ~(14 << (3 * (3 + index)));
                    }
                } catch (Exception | LinkageError error) { failure("album_tracks_text", error); }
            }
        });
    }

    private void hookTrackRender(Method render, Field track) {
        XposedBridge.hookMethod(render, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                hook.setObjectExtra(FRAME, currentRow.get());
                currentRow.remove();
                if (!onMain()) return;
                try { currentRow.set(trackRows.get(track.get(hook.thisObject))); }
                catch (Exception | LinkageError error) { failure("album_tracks_render", error); }
            }
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                Row previous = (Row) hook.getObjectExtra(FRAME);
                if (previous == null) currentRow.remove();
                else currentRow.set(previous);
            }
        });
    }

    private void installArtistCards() throws Exception {
        String function = updated ? "oi." : "pi.";
        Method card = method(type(patch ? "la.t1" : updated ? "la.y1" : "la.x1"), "a", void.class, false,
            type("O0.i"), int.class, List.class, type("W8.d"), boolean.class, String.class,
            type(function + "q"), type(function + "p"), boolean.class, type(composerClass), int.class);
        Iterable<Method> subtitles = entities.subtitleGetters();
        Method songCredit = method(type(patch ? "ka.d$a" : updated ? "ka.c$a" : "ka.e$a"),
            "k", String.class, true, entities.entity);
        Method stationCard = method(type(updated ? "Vb.C0" : "Ub.H0"), "a", void.class, true,
            type("O0.i"), String.class, String.class, String.class, String.class, type(updated ? "V0.y" : "V0.z"),
            float.class, type("j7.a"), boolean.class, boolean.class, int.class, type(function + "a"),
            type(composerClass), int.class);
        XposedBridge.hookMethod(card, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                hook.setObjectExtra(FRAME, artistCard.get());
                artistCard.remove();
                if (!onMain()) return;
                try {
                    List<?> items = (List<?>) hook.args[2];
                    int index = (Integer) hook.args[1];
                    if (items == null || index < 0 || index >= items.size()) return;
                    Object entity = items.get(index);
                    ContentLanguage700Metadata.Key key = entities.key(entity);
                    if (key != null) artistCard.set(new ArtistCard(entity, key, entities.labels(entity)));
                } catch (Exception | LinkageError error) { failure("artist_card_identity", error); }
            }
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                ArtistCard previous = (ArtistCard) hook.getObjectExtra(FRAME);
                if (previous == null) artistCard.remove();
                else artistCard.set(previous);
            }
        });
        hookArtistCardLabel(entities.titleGetter(), true, false);
        for (Method subtitle : subtitles) hookArtistCardLabel(subtitle, false, false);
        hookArtistCardLabel(songCredit, false, true);
        XposedBridge.hookMethod(stationCard, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                ArtistCard row = artistCard.get();
                if (row == null || !"stations".equals(row.key.type)) return;
                try {
                    renderState.get();
                    hook.args[3] = ContentLanguage700Metadata.project(row.key, ContentLanguage700CatalogSource.DESCRIPTION,
                        (String) hook.args[3], "artist_radio");
                    hook.args[13] = ((Integer) hook.args[13]) & ~(14 << 9);
                } catch (Exception | LinkageError error) { failure("artist_radio_text", error); }
            }
        });
    }

    private void hookArtistCardLabel(Method getter, boolean title, boolean argumentOwner) {
        XposedBridge.hookMethod(getter, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                ArtistCard row = artistCard.get();
                if (row == null || row.entity != (argumentOwner ? hook.args[0] : hook.thisObject)
                        || hook.hasThrowable() || !(hook.getResult() instanceof String)) return;
                String original = (String) hook.getResult();
                try {
                    // The card is inside its Compose group and still owns this entity.
                    renderState.get();
                    String label = title ? ContentLanguage700Metadata.project(row.key, 0, original, "artist_card")
                        : ContentLanguage700ViewRows.projectCredit(original, row.key, row.labels, "artist_card").toString();
                    hook.setResult(label);
                } catch (Exception | LinkageError error) { failure("artist_card_text", error); }
            }
        });
    }

    private static final class ArtistCard {
        final Object entity;
        final ContentLanguage700Metadata.Key key;
        final String[] labels;

        ArtistCard(Object entity, ContentLanguage700Metadata.Key key, String[] labels) {
            this.entity = entity;
            this.key = key;
            this.labels = labels;
        }
    }

    private void installDataBoundRows() throws Exception {
        Class<?> binding = type("androidx.databinding.ViewDataBinding");
        Field root = field(binding, "d", View.class);
        Method execute = method(binding, "m", void.class, false);
        Class<?> holder = type("com.airbnb.epoxy.l$a");
        Field holderBinding = field(holder, "a", binding);
        Method unbind = method(type("com.airbnb.epoxy.l"), "M", void.class, false, holder);
        XposedBridge.hookMethod(execute, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (onMain() && !hook.hasThrowable()) applyViewBinding(hook.thisObject);
            }
        });
        XposedBridge.hookMethod(unbind, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                if (!onMain()) return;
                try { clearViewBinding(holderBinding.get(hook.args[0])); }
                catch (Exception | LinkageError error) { failure("row_unbind", error); }
            }
        });
        installSurface("library_details", () -> installLibraryDetails(binding, root));
        installSurface("library_recents", () -> installLibraryRecents(binding, root));
        installSurface("chart_tracks", () -> installChartTracks(binding, root));
        installSurface("artist_songs", () -> installArtistSongRows(binding, root));
        installSurface("artist_videos", () -> installArtistVideoRows(binding, root));
        installSurface("artist_album_cards", () -> installArtistAlbumRows(binding, root));
        installSurface("room_grid", () -> installRoomGrid(binding, root));
        installSurface("room_artists", () -> installRoomRows("R0", updated ? "ya.d" : "xa.e", binding, root));
        installSurface("room_playlists", () -> installRoomRows("S0", patch ? "ya.n" : updated ? "ya.p" : "xa.r", binding, root));
        installSurface("home_shelf", () -> installHomeShelfHeaders(binding, root));
        installHomeFeatured(binding, root);
        installSurface("home_concerts", () -> {
            Class<?> model = type(MUSIC + "O"), callback = type(HOME + "o");
            hookEpoxyBinding(model, binding, root, "home_concerts", field(model, "k", callback),
                field(callback, "b", entities.recommendation));
        });
        installSurface("playlist_headers", () -> installPlaylistHeaders(binding, root));
        installSurface("playlist_notes", this::installPlaylistNotes);
    }

    private void installLibraryDetails(Class<?> binding, Field root) throws Exception {
        Class<?> holder = type("Z6.d$b");
        if (holder.getSuperclass() != type("androidx.recyclerview.widget.RecyclerView$D"))
            throw new IllegalStateException("Library holder ancestry");
        Field holderBinding = field(holder, "u", binding);
        // The song subtitle and artist title have binding fields without Android view IDs.
        Class<?> custom = type(MUSIC + "common.views.CustomTextView");
        Class<?> trackBinding = type(updated ? "q8.gd" : "q8.hd");
        Class<?> artistBinding = type(updated ? "q8.J7" : "q8.K7");
        if (!binding.isAssignableFrom(trackBinding) || !binding.isAssignableFrom(artistBinding))
            throw new IllegalStateException("Library row binding ancestry");
        libraryTrackCredit = field(trackBinding, release == AppleMusic7Release.V701 ? "x0" : "w0", custom);
        libraryArtistTitle = field(artistBinding, release == AppleMusic7Release.V701 ? "g0" : "f0", custom);
        Method bind = method(holder, "s", void.class, false, entities.collectionItem,
            type(MUSIC + "common." + (updated ? "R0" : "U0")), type("q8.w0"), type("f8.g"));
        XposedBridge.hookMethod(bind, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                if (!onMain()) return;
                try {
                    Object target = holderBinding.get(hook.thisObject), owner = hook.args[0];
                    clearViewBinding(target);
                    ContentLanguage700Metadata.Key key = entities.collectionKey(owner);
                    if (key != null) registerViewBinding(target, (View) root.get(target), key,
                        entities.collectionLabels(owner), "library", null);
                } catch (Exception | LinkageError error) { failure("library_details_bind", error); }
            }
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (!onMain()) return;
                try {
                    Object target = holderBinding.get(hook.thisObject);
                    if (hook.hasThrowable()) clearViewBinding(target);
                    else applyViewBinding(target);
                } catch (Exception | LinkageError error) { failure("library_details_render", error); }
            }
        });
    }

    private void installLibraryRecents(Class<?> binding, Field root) throws Exception {
        Class<?> model = type(MUSIC + "w1");
        Field callback = field(model, "k", epoxyCallback());
        Class<?> fromLibrary = type(MUSIC + "library2." + (updated ? "k" : "m"));
        Field libraryOwner = field(fromLibrary, updated ? "a" : "b", updated ? entities.entity : Object.class);
        Field roomOwner = field(type(patch ? "ya.i" : updated ? "ya.k" : "xa.l"), "b", entities.entity);
        Field homeOwner = field(type(HOME + "Q"), "c", entities.entity);
        hookEpoxyBinding(model, binding, root, "catalog_list", callback, libraryOwner, roomOwner, homeOwner);
    }

    private void installChartTracks(Class<?> binding, Field root) throws Exception {
        Class<?> model = type(MUSIC + "T0");
        Class<?> callback = type(patch ? "ya.r" : updated ? "ya.t" : "xa.w");
        hookEpoxyBinding(model, binding, root, "chart_track", field(model, "k", callback),
            field(callback, "b", entities.entity));
    }

    private void installArtistSongRows(Class<?> binding, Field root) throws Exception {
        Class<?> model = type(MUSIC + "s1"), callback = type(MUSIC + "profiles." + (updated ? "f" : "e"));
        hookEpoxyBinding(model, binding, root, "artist_song", field(model, "k", epoxyCallback()),
            field(callback, "c", entities.entity));
    }

    private void installArtistVideoRows(Class<?> binding, Field root) throws Exception {
        Class<?> model = type(MUSIC + "m1"), callback = type(MUSIC + "profiles." + (updated ? "t" : "s"));
        hookEpoxyBinding(model, binding, root, "artist_video", field(model, "k", callback),
            field(callback, "c", entities.entity));
    }

    private void installArtistAlbumRows(Class<?> binding, Field root) throws Exception {
        Class<?> model = type(MUSIC + "y1"), callback = type(MUSIC + "profiles." + (updated ? "p" : "o"));
        hookEpoxyBinding(model, binding, root, "artist_album_card", field(model, "k", epoxyCallback()),
            field(callback, "c", entities.entity), field(type(HOME + "N"), "a", entities.entity));
    }

    private void installRoomGrid(Class<?> binding, Field root) throws Exception {
        Class<?> model = type(MUSIC + "v1"), callback = type(patch ? "ya.e" : updated ? "ya.g" : "xa.h");
        Class<?> profile = type(MUSIC + "profiles." + (updated ? "n" : "m"));
        hookEpoxyBinding(model, binding, root, "catalog_grid", field(model, "k", epoxyCallback()),
            field(callback, "c", entities.entity), field(profile, "c", entities.entity),
            field(type(HOME + "m"), "c", entities.entity));
    }

    private void installHomeFeatured(Class<?> binding, Field root) {
        installSurface("home_video_card", () -> hookHomeFeatured("M0", "y", "c", binding, root));
        installSurface("home_featured_card", () -> hookHomeFeatured("N0", "C", "c", binding, root));
        installSurface("home_hero", () -> hookHomeFeatured("r1", "X", "a", binding, root));
    }

    private void installHomeShelfHeaders(Class<?> binding, Field root) throws Exception {
        Class<?> model = type(MUSIC + "S"), callback = type(patch ? "J4.J0" : updated ? "J4.N" : "Od.l");
        // The section header with artwork retains the recommendation's primary media item.
        hookEpoxyBinding(model, binding, root, "home_shelf", field(model, "k", callback),
            field(callback, updated ? "b" : "a", Object.class));
        Class<?> simple = type(MUSIC + "F0"), simpleCallback = type(updated ? "J4.X3" : "Od.j");
        hookEpoxyBinding(simple, binding, root, "home_shelf", field(simple, "k", epoxyCallback()),
            field(simpleCallback, "b", Object.class));
    }

    private void hookHomeFeatured(String modelName, String callbackName, String ownerName, Class<?> binding, Field root)
            throws Exception {
        Class<?> model = type(MUSIC + modelName), callback = type(HOME + callbackName);
        hookEpoxyBinding(model, binding, root, "home_featured", field(model, "k", callback),
            field(callback, ownerName, entities.entity));
    }

    private void installRoomRows(String modelName, String callbackName, Class<?> binding, Field root) throws Exception {
        Class<?> model = type(MUSIC + modelName), callback = type(callbackName);
        hookEpoxyBinding(model, binding, root, "room_list", field(model, "k", callback),
            field(callback, "c", entities.entity));
    }

    private void installPlaylistHeaders(Class<?> binding, Field root) throws Exception {
        String controller = MUSIC + "collection.mediaapi.controller.PlaylistPageController";
        Class<?> header = type(controller + "$f"), motion = type(controller + "$g");
        Class<?> paragraph = type(MUSIC + "common.views.EditorsTextParagraph");
        Method ellipsize = method(paragraph, "h", void.class, false, String.class, CharSequence.class, int.class);
        hookEpoxyBinding(header.getSuperclass(), binding, root, "playlist_header", null,
            field(header, release == AppleMusic7Release.V701 ? "g0" : "f0", entities.playlist));
        hookEpoxyBinding(motion.getSuperclass(), binding, root, "playlist_header", null,
            field(motion, release == AppleMusic7Release.V701 ? "j0" : "i0", entities.playlist));
        // Apple's paragraph adds its own More text during layout.
        XposedBridge.hookMethod(ellipsize, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (onMain() && !hook.hasThrowable())
                    views.descriptionLaidOut((TextView) hook.thisObject, (CharSequence) hook.args[1]);
            }
        });
    }

    private void installPlaylistNotes() throws Exception {
        String collection = MUSIC + "collection.mediaapi.";
        Class<?> controller = type(collection + "controller.PlaylistPageController");
        Class<?> sheet = type(collection + "fragment.CollectionNotesBottomSheetFragment");
        Class<?> wide = type(collection + "fragment." + (updated ? "E" : "I"));
        Class<?> keys = type(collection + "fragment." + (updated ? "F$a" : "J$a"));
        Class<?> fragment = type(updated ? "androidx.fragment.app.o" : "androidx.fragment.app.n");
        Class<?> dialog = type("androidx.fragment.app.DialogFragment");
        if (!dialog.isAssignableFrom(sheet) || !dialog.isAssignableFrom(wide))
            throw new IllegalStateException("Playlist notes dialog ancestry");
        String bodyKey = (String) field(keys, "b", String.class, true).get(null);
        String titleKey = (String) field(keys, "c", String.class, true).get(null);
        if (bodyKey == null || titleKey == null || bodyKey.equals(titleKey))
            throw new IllegalStateException("Playlist notes argument keys");
        Field current = field(controller, "playlist", entities.playlist);
        Method getArguments = method(fragment, "getArguments", Bundle.class, false);
        Method show = method(dialog, "show", void.class, false,
            type(updated ? "androidx.fragment.app.G" : "androidx.fragment.app.F"), String.class);
        Method openStatic = method(controller, "addHeaderModel$lambda$53$lambda$50$lambda$49$lambda$43",
            void.class, true, controller, entities.playlist, View.class);
        Method openMotion = method(controller, "addHeaderModel$lambda$28$lambda$22$lambda$21$lambda$16",
            void.class, true, controller, entities.playlist, View.class);
        Method sheetView = method(sheet, "onCreateView", View.class, false, LayoutInflater.class, ViewGroup.class, Bundle.class);
        Method wideView = method(wide, "onCreateView", View.class, false, LayoutInflater.class, ViewGroup.class, Bundle.class);
        XC_MethodHook opening = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                hook.setObjectExtra(FRAME, openingPlaylistNotes.get());
                openingPlaylistNotes.remove();
                if (!onMain() || !((View) hook.args[2]).isAttachedToWindow()) return;
                try {
                    Object playlist = hook.args[1];
                    if (current.get(hook.args[0]) == playlist) {
                        ContentLanguage700Metadata.Key key = entities.key(playlist);
                        if (key != null) openingPlaylistNotes.set(key);
                    }
                } catch (Exception | LinkageError error) { failure("playlist_notes_owner", error); }
            }
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                ContentLanguage700Metadata.Key previous = (ContentLanguage700Metadata.Key) hook.getObjectExtra(FRAME);
                if (previous == null) openingPlaylistNotes.remove();
                else openingPlaylistNotes.set(previous);
            }
        };
        XposedBridge.hookMethod(openStatic, opening);
        XposedBridge.hookMethod(openMotion, opening);
        XposedBridge.hookMethod(show, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                ContentLanguage700Metadata.Key key = openingPlaylistNotes.get();
                Class<?> kind = hook.thisObject.getClass();
                if (key == null || !"notes_dialog".equals(hook.args[1]) || kind != sheet && kind != wide) return;
                try {
                    Bundle arguments = (Bundle) getArguments.invoke(hook.thisObject);
                    if (arguments == null) return;
                    String[] labels = {arguments.getString(titleKey), null, null, arguments.getString(bodyKey)};
                    playlistNotes.put(hook.thisObject, new PlaylistNotes(key, arguments, labels));
                    hook.setObjectExtra(FRAME, Boolean.TRUE);
                } catch (Exception | LinkageError error) { failure("playlist_notes_show", error); }
            }
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (hook.hasThrowable() && hook.getObjectExtra(FRAME) == Boolean.TRUE)
                    playlistNotes.put(hook.thisObject, null);
            }
        });
        Function<String, CharSequence> sheetNotes = text -> Html.fromHtml(text.replace("\n", "<br />"), Html.FROM_HTML_MODE_LEGACY);
        Function<String, CharSequence> wideNotes = text -> Html.fromHtml(text, Html.FROM_HTML_MODE_COMPACT);
        XC_MethodHook bind = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (!onMain() || hook.hasThrowable() || !(hook.getResult() instanceof View)) return;
                PlaylistNotes notes = playlistNotes.get(hook.thisObject);
                if (notes == null) return;
                try {
                    if (getArguments.invoke(hook.thisObject) != notes.arguments) return;
                    View root = (View) hook.getResult();
                    Resources resources = root.getResources();
                    View title = root.findViewById(resources.getIdentifier("notes_collection_title", "id", HostApp.PACKAGE));
                    View body = root.findViewById(resources.getIdentifier("notes_text", "id", HostApp.PACKAGE));
                    if (!(title instanceof TextView) || !(body instanceof TextView)) return;
                    views.bind((TextView) title, null, hook.thisObject, null, null, notes.key, notes.labels, "playlist_notes");
                    views.bindDescription((TextView) body, hook.thisObject, notes.key, notes.labels, "playlist_notes",
                        hook.thisObject.getClass() == wide ? wideNotes : sheetNotes);
                } catch (Exception | LinkageError error) { failure("playlist_notes_bind", error); }
            }
        };
        XposedBridge.hookMethod(sheetView, bind);
        XposedBridge.hookMethod(wideView, bind);
    }

    private static final class PlaylistNotes {
        final ContentLanguage700Metadata.Key key;
        final Bundle arguments;
        final String[] labels;

        PlaylistNotes(ContentLanguage700Metadata.Key key, Bundle arguments, String[] labels) {
            this.key = key;
            this.arguments = arguments;
            this.labels = labels;
        }
    }

    private Class<?> epoxyCallback() throws ClassNotFoundException {
        return type(updated ? "com.airbnb.epoxy.b0" : "com.airbnb.epoxy.c0");
    }

    private void hookEpoxyBinding(Class<?> model, Class<?> binding, Field root, String surface,
            Field callback, Field... owners) throws Exception {
        Class<?> epoxy = type("com.airbnb.epoxy.w");
        Method full = method(model, "K", void.class, false, binding);
        Method partial = method(model, "L", void.class, false, epoxy, binding);
        XC_MethodHook bind = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                if (!onMain()) return;
                try {
                    Object target = hook.args[hook.args.length - 1];
                    clearViewBinding(target);
                    Object source = callback == null ? hook.thisObject : callback.get(hook.thisObject);
                    for (Field ownerField : owners) {
                        if (!ownerField.getDeclaringClass().isInstance(source)) continue;
                        Object owner = ownerField.get(source);
                        if (!entities.entity.isInstance(owner)) break;
                        if ("home_concerts".equals(surface)) {
                            if (entities.homeConcerts(owner)) registerConcertBanner(target, (View) root.get(target));
                            break;
                        }
                        boolean homeCard = ownerField.getDeclaringClass().getName().startsWith(HOME);
                        boolean homeLabel = homeCard || "home_shelf".equals(surface) || "playlist_header".equals(surface);
                        String[] labels = homeLabel ? entities.labels(owner) : null;
                        ContentLanguage700HomeText localTitle = homeLabel ? entities.homeTitle(owner, labels[0]) : null;
                        ContentLanguage700Metadata.Key key = localTitle != null ? null
                            : homeCard ? entities.homeKey(owner) : entities.key(owner);
                        if (key != null || localTitle != null) {
                            String rowSurface = homeCard && !"home_featured".equals(surface) ? "home_card" : surface;
                            registerViewBinding(target, (View) root.get(target), key,
                                labels == null ? entities.labels(owner) : labels, rowSurface, localTitle);
                        }
                        break;
                    }
                } catch (Exception | LinkageError error) { failure(surface + "_epoxy_bind", error); }
            }
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (!onMain()) return;
                Object target = hook.args[hook.args.length - 1];
                try {
                    if (hook.hasThrowable()) clearViewBinding(target);
                    else applyViewBinding(target);
                } catch (Exception | LinkageError error) { failure(surface + "_epoxy_render", error); }
            }
        };
        XposedBridge.hookMethod(full, bind);
        XposedBridge.hookMethod(partial, bind);
    }

    private void clearViewBinding(Object target) throws Exception {
        ViewBinding previous = viewBindings.remove(target);
        if (previous != null) {
            views.unbind(previous.title.get());
            if (previous.localTitle != null) views.unbind(previous.credit.get());
            views.unbind(previous.description.get());
        }
    }

    private void registerConcertBanner(Object binding, View root) {
        if (root == null) return;
        TextView title = textView(root, "banner_title");
        if (title != null) viewBindings.put(binding, new ViewBinding(title, textView(root, "banner_desc"),
            textView(root, "concert_tooltip_button_layout"), null, null, "home_concerts", ContentLanguage700HomeText.CONCERTS));
    }

    private static TextView textView(View root, String resource) {
        int id = root.getResources().getIdentifier(resource, "id", HostApp.PACKAGE);
        View view = id == 0 ? null : root.findViewById(id);
        return view instanceof TextView ? (TextView) view : null;
    }

    private void registerViewBinding(Object binding, View root, ContentLanguage700Metadata.Key key,
            String[] labels, String surface, ContentLanguage700HomeText localTitle) throws IllegalAccessException {
        if (root == null) return;
        TextView artistTitle = libraryText(binding, libraryArtistTitle);
        if (artistTitle != null) {
            viewBindings.put(binding, new ViewBinding(artistTitle, null, null, key, labels, surface, localTitle));
            return;
        }
        if (bindingIds == null) {
            Resources resources = root.getResources();
            bindingIds = new int[BINDING_LABELS.length][];
            for (int i = 0; i < BINDING_LABELS.length; i++) {
                String[] names = BINDING_LABELS[i];
                bindingIds[i] = new int[names.length];
                for (int j = 0; j < names.length; j++)
                    bindingIds[i][j] = resources.getIdentifier(names[j], "id", HostApp.PACKAGE);
            }
        }
        for (int[] labelsInLayout : bindingIds) {
            View title = labelsInLayout[0] == 0 ? null : root.findViewById(labelsInLayout[0]);
            if (!(title instanceof TextView)) continue;
            TextView credit = libraryText(binding, libraryTrackCredit);
            for (int i = 1; credit == null && i < labelsInLayout.length; i++) {
                View subtitle = labelsInLayout[i] == 0 ? null : root.findViewById(labelsInLayout[i]);
                if (subtitle instanceof TextView) credit = (TextView) subtitle;
            }
            View notes = null;
            if ("playlist_header".equals(surface)) {
                int id = root.getResources().getIdentifier("collection_header_desc", "id", HostApp.PACKAGE);
                if (id != 0) notes = root.findViewById(id);
            }
            viewBindings.put(binding, new ViewBinding((TextView) title, credit,
                notes instanceof TextView ? (TextView) notes : null, key, labels, surface, localTitle));
            break;
        }
    }

    private static TextView libraryText(Object binding, Field member) throws IllegalAccessException {
        return member != null && binding.getClass() == member.getDeclaringClass() ? (TextView) member.get(binding) : null;
    }

    private void applyViewBinding(Object binding) {
        ViewBinding row = viewBindings.get(binding);
        if (row == null) return;
        try {
            if (row.localTitle == ContentLanguage700HomeText.CONCERTS) {
                bindHomeCopy(row.title.get(), binding, row.localTitle, row.surface);
                bindHomeCopy(row.credit.get(), binding, ContentLanguage700HomeText.CONCERTS_DESCRIPTION, row.surface);
                bindHomeCopy(row.description.get(), binding, ContentLanguage700HomeText.CONCERTS_LOCATION, row.surface);
                return;
            }
            boolean heading = "home_shelf".equals(row.surface);
            if (heading || row.localTitle != null) {
                views.bindHome(row.title.get(), row.credit.get(), binding, row.key, row.labels, row.surface, heading, row.localTitle);
            } else {
                views.bind(row.title.get(), row.credit.get(), binding, null, null, row.key, row.labels, row.surface);
            }
            if (row.localTitle == ContentLanguage700HomeText.REPLAY_MONTHLY)
                bindHomeCopy(row.credit.get(), binding, ContentLanguage700HomeText.REPLAY_DESCRIPTION, row.surface);
            views.bindDescription(row.description.get(), binding, row.key, row.labels, row.surface, PLAYLIST_PREVIEW_NOTES);
        } catch (Exception | LinkageError error) { failure(row.surface + "_labels", error); }
    }

    private void bindHomeCopy(TextView view, Object binding, ContentLanguage700HomeText copy, String surface) throws Exception {
        views.bindHome(view, null, binding, null, new String[] {copy.original}, surface, false, copy);
    }

    private static final class ViewBinding {
        final WeakReference<TextView> title, credit, description;
        final ContentLanguage700Metadata.Key key;
        final String[] labels;
        final String surface;
        final ContentLanguage700HomeText localTitle;

        ViewBinding(TextView title, TextView credit, TextView description, ContentLanguage700Metadata.Key key,
                String[] labels, String surface, ContentLanguage700HomeText localTitle) {
            this.title = new WeakReference<>(title);
            this.credit = new WeakReference<>(credit);
            this.description = new WeakReference<>(description);
            this.key = key;
            this.labels = labels;
            this.surface = surface;
            this.localTitle = localTitle;
        }
    }

    private void installPlayer(Class<?> custom) throws Exception {
        String[][] layouts = patch
            ? new String[][] {{"X4", "u0", "g0", "f0", "Y4"},
                {"V9", "n0", "f0", "a0", "W9", "X9", "Y9", "Z9"}, {"b5", "i0", "c0", "b0", "c5"},
                {"d8", "g0", "a0", "Z", "e8"}, {"la", "r0", "o0", "n0", "ma", "na"}}
            : updated
            ? new String[][] {{"X4", "v0", "h0", "g0", "Y4"},
                {"V9", "o0", "g0", "b0", "W9", "X9", "Y9", "Z9"}, {"b5", "j0", "d0", "c0", "c5"},
                {"d8", "h0", "b0", "a0", "e8"}, {"la", "s0", "p0", "o0", "ma", "na"}}
            : new String[][] {{"X4", "u0", "g0", "f0", "Y4"},
                {"W9", "n0", "f0", "a0", "X9", "Y9", "Z9", "aa"}, {"b5", "i0", "c0", "b0", "c5"},
                {"e8", "g0", "a0", "Z", "f8"}, {"ma", "r0", "o0", "n0", "na", "oa"}};
        ArrayList<Method> execute = new ArrayList<>();
        ArrayList<XC_MethodHook> callbacks = new ArrayList<>();
        for (String[] layout : layouts) {
            Class<?> base = type("q8." + layout[0]);
            Field item = field(base, layout[1], entities.playback), title = field(base, layout[2], custom),
                artist = field(base, layout[3], custom);
            for (int index = 4; index < layout.length; index++) {
                Class<?> binding = type("q8." + layout[index]);
                if (binding.getSuperclass() != base) throw new IllegalStateException("Player binding ancestry");
                execute.add(method(binding, "l", void.class, false));
                callbacks.add(new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam hook) {
                        if (!onMain() || hook.hasThrowable()) return;
                        try {
                            Object owner = item.get(hook.thisObject);
                            ContentLanguage700Metadata.Key key = entities.playerKey(owner);
                            views.bind((TextView) title.get(hook.thisObject), (TextView) artist.get(hook.thisObject),
                                hook.thisObject, item, owner, key, key == null ? null : entities.playerLabels(owner), "player");
                        } catch (Exception | LinkageError error) { failure("player_text", error); }
                    }
                });
            }
        }
        for (int i = 0; i < execute.size(); i++) XposedBridge.hookMethod(execute.get(i), callbacks.get(i));
    }

    private void installSearch(Class<?> custom) throws Exception {
        String prefix = updated ? "Fa." : "Ea.";
        Class<?> holder = type(prefix + "c");
        Method title = method(holder, "m", custom, false), credit = method(holder, "l", TextView.class, false);
        for (String name : new String[] {"f", "m", "k"}) {
            hookViewRow(type(prefix + name), holder, "x", title, credit, null, "search");
        }
    }

    private void installQueue(Class<?> custom) throws Exception {
        Class<?> media = type("z3.w"), metadata = type("z3.y");
        Field details = field(media, "d", metadata);
        Field name = field(metadata, "a", CharSequence.class), artist = field(metadata, "b", CharSequence.class),
            album = field(metadata, "c", CharSequence.class);
        Class<?> converter = type(MUSIC + "player." + (updated ? "P" : "M"));
        Class<?> queued = type(MUSIC + "playback.model.PlayerQueueItem"), song = type(MUSIC + "playback.model.PlayerMediaItem");
        Method item = method(queued, "getItem", song, false), kind = method(song, "getType", int.class, false),
            catalog = method(song, "getSubscriptionStoreId", String.class, false),
            persistent = method(song, "getPersistentId", long.class, false);
        Method fromQueue = method(converter, "e", media, true, type(MUSIC + "playback.controller.MediaPlayerController"), queued);
        Method fromCatalog = method(converter, "d", media, true, entities.entity);
        XposedBridge.hookMethod(fromQueue, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (hook.hasThrowable() || hook.getResult() == null || hook.args[1] == null) return;
                try {
                    Object owner = item.invoke(hook.args[1]);
                    if (owner == null || (Integer) kind.invoke(owner) != 1) return;
                    String id = (String) catalog.invoke(owner);
                    if (!Long.toString((Long) persistent.invoke(owner)).equals(id))
                        queueKeys.put(hook.getResult(), ContentLanguage700Metadata.Key.of("songs", id));
                } catch (Exception | LinkageError error) { failure("queue_identity", error); }
            }
        });
        XposedBridge.hookMethod(fromCatalog, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (hook.hasThrowable() || hook.getResult() == null) return;
                try { queueKeys.put(hook.getResult(), entities.key(hook.args[0])); }
                catch (Exception | LinkageError error) { failure("queue_catalog_identity", error); }
            }
        });
        String[][] layouts = patch ? new String[][] {{"Bd", "Cd", "c0"}, {"Dd", "Ed", "e0"}}
            : updated ? new String[][] {{"Bd", "Cd", "d0"}, {"Dd", "Ed", "f0"}}
            : new String[][] {{"Cd", "Dd", "c0"}, {"Ed", "Fd", "e0"}};
        for (String[] layout : layouts) {
            Class<?> base = type("q8." + layout[0]), binding = type("q8." + layout[1]);
            if (binding.getSuperclass() != base) throw new IllegalStateException("Queue binding ancestry");
            Field mediaItem = field(base, layout[2], media);
            Field title = field(base, release == AppleMusic7Release.V701 ? "b0" : "a0", custom),
                credit = field(base, release == AppleMusic7Release.V701 ? "a0" : "Z", custom);
            XposedBridge.hookMethod(method(binding, "l", void.class, false), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam hook) {
                    if (!onMain() || hook.hasThrowable()) return;
                    try {
                        Object owner = mediaItem.get(hook.thisObject);
                        ContentLanguage700Metadata.Key key = queueKeys.get(owner);
                        String[] labels = null;
                        if (key != null) {
                            Object source = details.get(owner);
                            labels = new String[] {java.util.Objects.toString(name.get(source), null),
                                java.util.Objects.toString(artist.get(source), null), java.util.Objects.toString(album.get(source), null)};
                        }
                        views.bind((TextView) title.get(hook.thisObject), (TextView) credit.get(hook.thisObject),
                            hook.thisObject, mediaItem, owner, key, labels, "queue");
                    } catch (Exception | LinkageError error) { failure("queue_text", error); }
                }
            });
        }
    }

    private void installCollectionRows(Class<?> custom) throws Exception {
        Class<?> albumRow = type("q7.a"), playlistRow = type("q7.d$a");
        hookViewRow(type("q7.b"), albumRow, "k", method(albumRow, "g", custom, false),
            method(albumRow, "f", custom, false), null, "album_track");
        hookViewRow(type("q7.d"), playlistRow, "x", method(playlistRow, "h", custom, false),
            null, field(playlistRow, "g", TextView.class), "playlist_track");
    }

    private void hookViewRow(Class<?> model, Class<?> holder, String ownerField, Method title,
            Method credit, Field creditField, String surface) throws Exception {
        Field item = field(model, ownerField, entities.entity);
        Method bind = method(model, "J", void.class, false, holder);
        XposedBridge.hookMethod(bind, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                if (!onMain()) return;
                try {
                    views.unbind((TextView) title.invoke(hook.args[0]));
                } catch (Exception | LinkageError error) { failure(surface + "_unbind", error); }
            }

            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (!onMain() || hook.hasThrowable()) return;
                try {
                    Object row = hook.args[0], owner = item.get(hook.thisObject);
                    TextView subtitle = (TextView) (credit == null ? creditField.get(row) : credit.invoke(row));
                    ContentLanguage700Metadata.Key key = entities.key(owner);
                    views.bind((TextView) title.invoke(row), subtitle, hook.thisObject, item, owner,
                        key, key == null ? null : entities.labels(owner), surface);
                } catch (Exception | LinkageError error) { failure(surface + "_bind", error); }
            }
        });
    }

    final Runnable refresh = () -> {
        if (renderState != null) try { renderState.set(++renderRevision); }
        catch (Exception | LinkageError error) { failure("compose_refresh", error); }
        if (views != null) views.refresh();
    };

    private static final class Row {
        final ContentLanguage700Metadata.Key key;
        final String[] labels;
        final boolean albumTrack;
        boolean renderingTitle;
        Row(ContentLanguage700Metadata.Key key, String[] labels) { this(key, labels, false); }
        Row(ContentLanguage700Metadata.Key key, String[] labels, boolean albumTrack) {
            this.key = key;
            this.labels = labels;
            this.albumTrack = albumTrack;
        }
    }

    private static boolean onMain() { return Looper.myLooper() == Looper.getMainLooper(); }

    private static Method method(Class<?> owner, String name, Class<?> result, boolean statik, Class<?>... args)
            throws Exception {
        Method method = owner.getDeclaredMethod(name, args);
        if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers()) != statik)
            throw new NoSuchMethodException(owner.getName() + "." + name);
        method.setAccessible(true);
        return method;
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws Exception {
        return field(owner, name, type, false);
    }

    private static Field field(Class<?> owner, String name, Class<?> type, boolean statik) throws Exception {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != type || Modifier.isStatic(field.getModifiers()) != statik)
            throw new NoSuchFieldException(owner.getName() + "." + name);
        field.setAccessible(true);
        return field;
    }

    private synchronized void failure(String stage, Throwable error) {
        if (++failures <= 10)
            HostRuntime.log("CONTENT_700_METADATA_BIND_FAILED", "stage=" + stage + " cause_class=" + error.getClass().getName());
    }
}
