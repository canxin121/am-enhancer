package cn.cxits.amenhancer;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The audited 7.0 raw GET is w9.H1 -> x9.P0 -> y9.k. It passes the absolute
 * URL to the host transport without the q0 locale override. The host owns
 * its client, authorization, TLS, and response lifetime.
 */
final class ContentLanguage700CatalogSource {
    static final int DESCRIPTION = 3;
    private static final int MAX_JSON = 2 * 1024 * 1024;
    private static final int BATCH = 8;
    private static final Pattern LIBRARY_ID = Pattern.compile("[A-Za-z]\\.[A-Za-z0-9][A-Za-z0-9._-]{0,189}");
    private final ClassLoader loader;
    private final Class<?> continuation, backend;
    private final Method client, storefront, invoke, throwOnFailure;
    private final Constructor<?> rawGet;
    private final boolean rawGetBackendFirst;
    private final Object emptyContext, suspended;

    ContentLanguage700CatalogSource(AppleMusic7Release release, ClassLoader loader) throws Exception {
        this.loader = loader;
        boolean v710 = release.uses710Abi();
        boolean changed = release != AppleMusic7Release.V700;
        boolean patch = release.uses702Abi();
        rawGetBackendFirst = v710;
        continuation = Class.forName("kotlin.coroutines.Continuation", false, loader);
        backend = Class.forName(v710 ? "brc" : "w9.Q", false, loader);
        Class<?> api = Class.forName(v710 ? "klc" : "w9.a", false, loader);
        Class<?> factory = Class.forName(v710 ? "n3b" : patch ? "E.a" : changed ? "G0.c" : "Se.L", false, loader);
        client = factory.getDeclaredMethod(v710 ? "b" : release == AppleMusic7Release.V701 ? "g" : "h");
        storefront = backend.getDeclaredMethod(v710 ? "e0" : "f0", continuation);
        Class<?> raw = Class.forName(v710 ? "htc" : "w9.H1", false, loader);
        rawGet = v710
            ? raw.getDeclaredConstructor(backend, String.class, continuation)
            : raw.getDeclaredConstructor(String.class, continuation, backend);
        invoke = raw.getDeclaredMethod("invoke", Object.class);
        throwOnFailure = Class.forName(v710 ? "j0i" : changed ? "ai.r" : "bi.q", false, loader)
            .getDeclaredMethod("b", Object.class);
        Class<?> context = Class.forName(v710 ? "vz6" : changed ? "ei.f" : "fi.g", false, loader);
        Class<?> suspension = Class.forName(v710 ? "v15" : changed ? "fi.a" : "gi.a", false, loader);
        Method getContext = continuation.getMethod("getContext");
        if (!continuation.isInterface() || !getContext.getReturnType().isAssignableFrom(context)
                || continuation.getMethod("resumeWith", Object.class).getReturnType() != void.class
                || !api.isAssignableFrom(backend) || client.getReturnType() != api
                || !Modifier.isStatic(client.getModifiers()) || storefront.getReturnType() != Object.class
                || invoke.getReturnType() != Object.class || throwOnFailure.getReturnType() != void.class
                || !Modifier.isStatic(throwOnFailure.getModifiers())) {
            throw new NoSuchMethodException("7.0 catalog source contract");
        }
        emptyContext = context.getField("a").get(null);
        suspended = suspension.getField("COROUTINE_SUSPENDED").get(null);
        rawGet.setAccessible(true);
        invoke.setAccessible(true);
    }

    static final class Names {
        private final String[] original, device, selected;
        Names(ContentLanguageFieldResolver.Resource original, ContentLanguageFieldResolver.Resource device,
                ContentLanguageFieldResolver.Resource selected, ContentLanguageFieldResolver.Selection fields) {
            this.original = labels(original);
            this.device = labels(device);
            this.selected = new String[] {selected.title, fields.artist, fields.album, selected.editorial};
        }
        private static String[] labels(ContentLanguageFieldResolver.Resource resource) {
            return resource == null ? new String[4] : new String[] {resource.title, resource.artist, resource.album, resource.editorial};
        }
        String project(int field, String shown) {
            if (shown == null || shown.isEmpty() || selected[field].isEmpty()) return shown;
            return shown.equals(original[field]) || shown.equals(device[field]) ? selected[field] : shown;
        }
        String[] searchLabels(String[] fallback) {
            String[] labels = fallback.clone();
            for (int field = 0; field < labels.length; field++) {
                if (!selected[field].isEmpty()) labels[field] = selected[field];
            }
            return labels;
        }
    }

    Reader reader(String language, String deviceLanguage, ContentLanguageFieldResolver.Current current) {
        return new Reader(language, deviceLanguage, current);
    }

    static boolean libraryId(String id) { return id != null && LIBRARY_ID.matcher(id).matches(); }

    final class Reader {
        private final String language, deviceLanguage;
        private final ContentLanguageFieldResolver.Current current;
        private final Map<String, Capability> capabilities = new ConcurrentHashMap<>();
        private final Map<String, ContentLanguageFieldResolver.Resource> documents = new LinkedHashMap<>();
        private String accountRegion = "";

        Reader(String language, String deviceLanguage, ContentLanguageFieldResolver.Current current) {
            this.language = language;
            this.deviceLanguage = deviceLanguage;
            this.current = current;
        }

        private Object api() throws Exception {
            current.check();
            Object api = call(client, null);
            if (api == null || api.getClass() != backend) throw new IOException("Catalog client unavailable");
            return api;
        }

        private String accountRegion(Object api) throws Exception {
            Object value = await(api, storefront, current);
            if (!(value instanceof String) || !((String) value).matches("[a-z]{2}"))
                throw new IOException("Account storefront unavailable");
            String region = (String) value;
            if (!accountRegion.equals(region)) {
                accountRegion = region;
                capabilities.clear();
                documents.clear();
            }
            return region;
        }

        Map<String, Names> load(String type, Set<String> ids) throws Exception {
            Object api = api();
            String region = accountRegion(api);
            if (!type.startsWith("library-")) return catalogNames(api, region, type, ids);
            String resource = type.substring(8);
            Map<String, String> associations = libraryAssociations(api, resource, ids);
            Map<String, Names> catalog = catalogNames(api, region, resource, new LinkedHashSet<>(associations.values()));
            Map<String, Names> result = new LinkedHashMap<>();
            for (Map.Entry<String, String> association : associations.entrySet()) {
                Names name = catalog.get(association.getValue());
                if (name != null) result.put(association.getKey(), name);
            }
            return result;
        }

        private Map<String, String> libraryAssociations(Object api, String type, Set<String> ids) throws Exception {
            if (ids.isEmpty() || ids.size() > BATCH || !("songs".equals(type) || "albums".equals(type) || "artists".equals(type)))
                return Collections.emptyMap();
            for (String id : ids) {
                if (!libraryId(id)) throw new IllegalArgumentException("Library identity");
            }
            Map<String, String> result = new LinkedHashMap<>();
            String path = "/v1/me/library/" + type;
            if (ids.size() > 1 && !"songs".equals(type)) {
                try { readAssociations(api, path + "?ids=" + String.join(",", ids) + "&include=catalog", type, ids, result); }
                catch (Missing unavailable) { /* This library has no such items. */ }
            } else {
                for (String id : ids) {
                    try {
                        readAssociations(api, path + "/" + id + "?include=catalog", type, Collections.singleton(id), result);
                    } catch (Missing unavailable) { /* No matching library item. */ }
                }
            }
            return result;
        }

        private void readAssociations(Object api, String path, String type, Set<String> ids, Map<String, String> result)
                throws Exception {
            JSONArray rows = data(read(api, path), ids.size());
            Set<String> seen = new LinkedHashSet<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                String id = string(row, "id");
                if (!ids.contains(id) || !seen.add(id) || !("library-" + type).equals(string(row, "type")))
                    throw new IOException("Library response identity");
                JSONObject attributes = row.optJSONObject("attributes");
                String play = string(attributes == null ? null : attributes.optJSONObject("playParams"), "catalogId");
                JSONObject relationships = row.optJSONObject("relationships");
                if (relationships != null && relationships.opt("catalog") != null) {
                    ContentLanguageFieldResolver.Link link = relation(row, "catalog", type).single(type);
                    if (link == null || !play.isEmpty() && !play.equals(link.id)) continue;
                    play = link.id;
                }
                if (ContentLanguageFieldResolver.valid(type, play)) result.put(id, play);
            }
        }

        private Map<String, Names> catalogNames(Object api, String region, String type, Set<String> ids) throws Exception {
            if (ids.isEmpty()) return Collections.emptyMap();
            Capability original = capability(api, region);
            String deviceTag = ContentLanguageSourcePolicy.negotiate(deviceLanguage, original.supported);
            Map<String, ContentLanguageFieldResolver.Resource> baseline =
                resources(api, region, original.defaultLanguage, type, ids);
            if (baseline.isEmpty()) return Collections.emptyMap();

            Map<String, Names> result = new LinkedHashMap<>();
            Set<String> remaining = new LinkedHashSet<>(baseline.keySet());
            Map<String, String> targetTags = new LinkedHashMap<>();
            for (String targetRegion : ContentLanguageSourcePolicy.readStorefrontCandidates(language, region)) {
                Capability target;
                try { target = capability(api, targetRegion); }
                catch (Missing unavailable) { continue; }
                String tag = ContentLanguageSourcePolicy.negotiate(language, target.supported);
                if (tag.isEmpty()) continue;
                targetTags.put(targetRegion, tag);
                Map<String, ContentLanguageFieldResolver.Resource> localized =
                    resources(api, targetRegion, tag, type, remaining);
                Map<String, ContentLanguageFieldResolver.Resource> device = Collections.emptyMap();
                if (!deviceTag.isEmpty() && !deviceTag.equals(original.defaultLanguage))
                    device = optionalResources(api, region, deviceTag, type, localized.keySet());
                boolean distinct = !region.equals(targetRegion) || !original.defaultLanguage.equals(tag);
                if (distinct) prefetchRelated(api, region, original.defaultLanguage, targetRegion, tag, baseline, localized);
                for (ContentLanguageFieldResolver.Resource selected : localized.values()) {
                    ContentLanguageFieldResolver.Resource from = baseline.get(selected.id);
                    ContentLanguageFieldResolver.Selection fields = distinct
                        ? ContentLanguageFieldResolver.resolve(from, selected,
                            (relatedType, id, useTarget) -> documents.get(key(useTarget ? targetRegion : region,
                                useTarget ? tag : original.defaultLanguage, relatedType, id)),
                            (field, error) -> current.check(), current, (field, state, changed) -> {})
                        : new ContentLanguageFieldResolver.Selection(selected);
                    result.put(selected.id, new Names(from, device.get(selected.id), selected, fields));
                    remaining.remove(selected.id);
                }
                if (remaining.isEmpty()) break;
            }
            if ("albums".equals(type) && !remaining.isEmpty() && !targetTags.isEmpty())
                fillMissingAlbumCredits(api, region, original.defaultLanguage, baseline, remaining, targetTags, result);
            current.check();
            return result;
        }

        private void fillMissingAlbumCredits(Object api, String region, String originalTag,
                Map<String, ContentLanguageFieldResolver.Resource> baseline, Set<String> remaining,
                Map<String, String> targetTags, Map<String, Names> result) throws Exception {
            Map<String, String> artistByAlbum = new LinkedHashMap<>();
            for (String id : remaining) {
                ContentLanguageFieldResolver.Resource album = baseline.get(id);
                ContentLanguageFieldResolver.Link link = album.artists.single("artists");
                if (link != null && !album.artist.isEmpty()) artistByAlbum.put(id, link.id);
            }
            Map<String, ContentLanguageFieldResolver.Resource> originals = optionalResources(api, region, originalTag,
                "artists", new LinkedHashSet<>(artistByAlbum.values()));
            artistByAlbum.entrySet().removeIf(entry -> {
                ContentLanguageFieldResolver.Resource artist = originals.get(entry.getValue());
                return artist == null || !artist.title.equals(baseline.get(entry.getKey()).artist);
            });
            for (Map.Entry<String, String> target : targetTags.entrySet()) {
                if (artistByAlbum.isEmpty()) break;
                if (region.equals(target.getKey()) && originalTag.equals(target.getValue())) continue;
                Map<String, ContentLanguageFieldResolver.Resource> localized = optionalResources(api, target.getKey(),
                    target.getValue(), "artists", new LinkedHashSet<>(artistByAlbum.values()));
                for (Map.Entry<String, String> entry : artistByAlbum.entrySet()) {
                    ContentLanguageFieldResolver.Resource artist = localized.get(entry.getValue());
                    if (artist == null) continue;
                    ContentLanguageFieldResolver.Resource album = baseline.get(entry.getKey());
                    ContentLanguageFieldResolver.Selection fields = new ContentLanguageFieldResolver.Selection(album);
                    fields.artist = artist.title;
                    result.put(album.id, new Names(album, null, album, fields));
                }
                artistByAlbum.keySet().removeAll(result.keySet());
            }
        }

        private void prefetchRelated(Object api, String region, String originalTag, String targetRegion, String targetTag,
                Map<String, ContentLanguageFieldResolver.Resource> baseline,
                Map<String, ContentLanguageFieldResolver.Resource> localized) throws Exception {
            for (String type : new String[] {"artists", "albums"}) {
                Set<String> originals = new LinkedHashSet<>(), targets = new LinkedHashSet<>();
                for (ContentLanguageFieldResolver.Resource row : localized.values()) {
                    for (ContentLanguageFieldResolver.ReadNeed need : ContentLanguageFieldResolver.relatedReads(baseline.get(row.id), row)) {
                        if (type.equals(need.type)) (need.target ? targets : originals).add(need.id);
                    }
                }
                optionalResources(api, region, originalTag, type, originals);
                optionalResources(api, targetRegion, targetTag, type, targets);
            }
        }

        private Map<String, ContentLanguageFieldResolver.Resource> optionalResources(Object api, String region,
                String tag, String type, Set<String> ids) throws Exception {
            try { return resources(api, region, tag, type, ids); }
            catch (IOException | TimeoutException | JSONException | IllegalArgumentException unavailable) {
                current.check();
                return Collections.emptyMap();
            }
        }

        private Capability capability(Object api, String region) throws Exception {
            Capability cached = capabilities.get(region);
            if (cached != null) return cached;
            JSONArray rows = data(read(api, "/v1/storefronts/" + region), 1);
            if (rows.length() != 1) throw new Missing();
            JSONObject row = rows.getJSONObject(0);
            if (!region.equals(string(row, "id")) || !"storefronts".equals(string(row, "type")))
                throw new IOException("Storefront response identity");
            JSONObject attrs = row.getJSONObject("attributes");
            JSONArray tags = attrs.getJSONArray("supportedLanguageTags");
            if (tags.length() == 0 || tags.length() > 64) throw new IOException("Storefront language list");
            Set<String> supported = new LinkedHashSet<>();
            for (int i = 0; i < tags.length(); ++i) {
                String tag = ContentLanguageSourcePolicy.tag(tags.getString(i));
                if (tag.isEmpty()) throw new IOException("Storefront language tag");
                supported.add(tag);
            }
            String defaultLanguage = ContentLanguageSourcePolicy.tag(string(attrs, "defaultLanguageTag"));
            if (!supported.contains(defaultLanguage)) throw new IOException("Storefront default language");
            Capability verified = new Capability(defaultLanguage, supported);
            capabilities.put(region, verified);
            return verified;
        }

        private Map<String, ContentLanguageFieldResolver.Resource> resources(Object api, String region, String tag,
                String type, Set<String> ids) throws Exception {
            Map<String, ContentLanguageFieldResolver.Resource> result = new LinkedHashMap<>();
            Set<String> missing = new LinkedHashSet<>();
            for (String id : ids) {
                if (!ContentLanguageFieldResolver.valid(type, id)) throw new IllegalArgumentException("Catalog identity");
                ContentLanguageFieldResolver.Resource entry = documents.get(key(region, tag, type, id));
                if (entry == null) missing.add(id);
                else result.put(id, entry);
            }
            ArrayList<String> requested = new ArrayList<>(missing);
            int pageSize = "stations".equals(type) ? 1 : BATCH;
            for (int start = 0; start < requested.size(); start += pageSize) {
                Set<String> page = new LinkedHashSet<>(requested.subList(start, Math.min(start + pageSize, requested.size())));
                Map<String, ContentLanguageFieldResolver.Resource> verified;
                try {
                    verified = readResources(api, region, tag, type, page);
                } catch (Missing absent) {
                    continue;
                }
                for (ContentLanguageFieldResolver.Resource entry : verified.values()) {
                    if (documents.size() >= 256) documents.remove(documents.keySet().iterator().next());
                    documents.put(key(region, tag, type, entry.id), entry);
                }
                result.putAll(verified);
            }
            return result;
        }

        private Map<String, ContentLanguageFieldResolver.Resource> readResources(Object api, String region, String tag,
                String type, Set<String> missing) throws Exception {
            String include = "songs".equals(type) ? "&include=artists,albums"
                : ContentLanguageFieldResolver.artistRelationship(type) ? "&include=artists" : "";
            boolean station = "stations".equals(type), playlist = "playlists".equals(type);
            String route = "/v1/catalog/" + region + "/" + type;
            route += station ? "/" + missing.iterator().next() + "?l=" + tag
                : "?ids=" + String.join(",", missing) + "&l=" + tag + include;
            JSONArray rows = data(read(api, route), missing.size());
            Set<String> seen = new LinkedHashSet<>();
            Map<String, ContentLanguageFieldResolver.Resource> verified = new LinkedHashMap<>();
            for (int i = 0; i < rows.length(); ++i) {
                JSONObject row = rows.getJSONObject(i);
                String id = string(row, "id");
                if (!missing.contains(id) || !seen.add(id) || !type.equals(string(row, "type")))
                    throw new IOException("Catalog response identity");
                JSONObject attrs = row.optJSONObject("attributes");
                String title = string(attrs, "name");
                if (title.isEmpty()) continue;
                verified.put(id, new ContentLanguageFieldResolver.Resource(type, id, title,
                    string(attrs, playlist ? "curatorName" : station ? "stationProviderName" : "artistName"),
                    "songs".equals(type) ? string(attrs, "albumName") : "", "",
                    relation(row, "artists"), relation(row, "albums"), description(attrs, playlist, station)));
            }
            current.check();
            return verified;
        }

        private JSONObject read(Object api, String path) throws Exception {
            current.check();
            // Construct the path from a verified storefront, catalog ID or the
            // current account's visible library ID. Never follow a response URL.
            String url = ContentLanguageSourcePolicy.rawReadUrl(path);
            Object raw = rawGetBackendFirst ? rawGet.newInstance(api, url, null) : rawGet.newInstance(url, null, api);
            Object value = await(raw, invoke, current);
            if (!(value instanceof String) || ((String) value).length() > MAX_JSON)
                throw new IOException("Catalog response unavailable");
            String json = (String) value;
            if ("ERROR handling raw request code: 404".equals(json)) throw new Missing();
            if (json.startsWith("ERROR handling raw request code: ")) throw new IOException("Catalog HTTP error");
            return new JSONObject(json);
        }
    }

    private static String description(JSONObject attributes, boolean playlist, boolean station) {
        if (attributes == null || !playlist && !station) return "";
        JSONObject editorial = attributes.optJSONObject("editorialNotes");
        if (station) return string(editorial, "short");
        String text = string(attributes.optJSONObject("description"), "standard");
        if (text.isEmpty()) text = string(editorial, "standard");
        return text.isEmpty() ? string(editorial, "short") : text;
    }

    private Object await(Object target, Method method, ContentLanguageFieldResolver.Current current) throws Exception {
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<Object> answer = new AtomicReference<>();
        Object callback = Proxy.newProxyInstance(loader, new Class<?>[] {continuation}, (proxy, member, args) -> {
            switch (member.getName()) {
                case "getContext": return emptyContext;
                case "resumeWith": answer.set(args[0]); completed.countDown(); return null;
                case "toString": return "AMEnhancerCatalogContinuation";
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return args[0] == proxy;
                default: throw new IllegalStateException("Unexpected continuation method");
            }
        });
        Object value = call(method, target, callback);
        if (value == suspended) {
            long start = System.nanoTime();
            while (!completed.await(100, TimeUnit.MILLISECONDS)) {
                current.check();
                if (System.nanoTime() - start >= TimeUnit.SECONDS.toNanos(8))
                    throw new TimeoutException("Catalog read timed out");
            }
            value = answer.get();
        }
        current.check();
        call(throwOnFailure, null, value);
        return value;
    }

    private static Object call(Method method, Object owner, Object... args) throws Exception {
        try { return method.invoke(owner, args); }
        catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Error) throw (Error) cause;
            if (cause instanceof Exception) throw (Exception) cause;
            throw failure;
        }
    }

    private static JSONArray data(JSONObject root, int maximum) throws Exception {
        Object errors = root.opt("errors"), next = root.opt("next");
        if (errors != null && (!(errors instanceof JSONArray) || ((JSONArray) errors).length() != 0))
            throw new IOException("Catalog response errors");
        JSONArray data = root.optJSONArray("data");
        if (data == null || data.length() > maximum || next != null && !"".equals(next))
            throw new IOException("Invalid catalog response envelope");
        return data;
    }

    private static ContentLanguageFieldResolver.Relation relation(JSONObject owner, String type) {
        return relation(owner, type, type);
    }

    private static ContentLanguageFieldResolver.Relation relation(JSONObject owner, String key, String type) {
        try {
            JSONObject relationships = owner.optJSONObject("relationships");
            JSONObject relation = relationships == null ? null : relationships.optJSONObject(key);
            if (relation == null) return ContentLanguageFieldResolver.Relation.MISSING;
            JSONArray rows = data(relation, ContentLanguageFieldResolver.MAX_LINKS);
            JSONObject meta = relation.optJSONObject("meta");
            Object total = meta == null ? null : meta.opt("total");
            if (total != null && (!(total instanceof Number) || ((Number) total).doubleValue() != rows.length()))
                return ContentLanguageFieldResolver.Relation.MISSING;
            ArrayList<ContentLanguageFieldResolver.Link> links = new ArrayList<>();
            for (int i = 0; i < rows.length(); ++i) {
                JSONObject row = rows.getJSONObject(i);
                if (!type.equals(string(row, "type"))) return ContentLanguageFieldResolver.Relation.MISSING;
                links.add(new ContentLanguageFieldResolver.Link(type, string(row, "id"),
                    string(row.optJSONObject("attributes"), "name")));
            }
            return new ContentLanguageFieldResolver.Relation(true, links);
        } catch (Exception invalid) { return ContentLanguageFieldResolver.Relation.MISSING; }
    }

    private static String string(JSONObject object, String field) {
        Object value = object == null ? null : object.opt(field);
        return value instanceof String ? (String) value : "";
    }

    private static String key(String region, String tag, String type, String id) {
        return region + "/" + tag + "/" + type + "/" + id;
    }

    private static final class Capability {
        final String defaultLanguage;
        final Set<String> supported;
        Capability(String defaultLanguage, Set<String> supported) {
            this.defaultLanguage = defaultLanguage;
            this.supported = supported;
        }
    }

    private static final class Missing extends IOException {}
}
