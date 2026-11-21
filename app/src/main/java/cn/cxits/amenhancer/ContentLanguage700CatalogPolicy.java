package cn.cxits.amenhancer;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Apple Music 7.0 editorial region and artist section request policy. */
final class ContentLanguage700CatalogPolicy {
    private static final Pattern APPLE_ORIGIN = Pattern.compile("https://(?:amp-api|api)\\.music\\.apple\\.com/?");
    private static final Pattern APPLE_API_EDGE = Pattern.compile("https://amp-api-edge\\.music\\.apple\\.com/?");
    private static final Pattern REGION = Pattern.compile("^/?v1/catalog/([a-z]{2})(?:/|$)");
    private static final Pattern EDITORIAL_GROUPING = Pattern.compile("(/?v1/editorial/)([a-z]{2})(/groupings/?)");
    private static final Pattern SEARCH_LANDING = Pattern.compile("(/?v1/recommendations/)([a-z]{2})(/?)");
    private static final Pattern APPLE_CURATOR = Pattern.compile(
        "(/?v1/catalog/)([a-z]{2})(/apple-curators/[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*/?)");
    private static final Pattern ARTIST_SHELF = Pattern.compile(
        "/?v1/editorial/[a-z]{2}/canvas-shelves-collection/"
            + "artists_[0-9]+_default\\.marker\\.[A-Za-z][A-Za-z0-9]{0,63}(?:/contents)?/?");

    private ContentLanguage700CatalogPolicy() {}

    static boolean catalogOnly(Set<?> sources, boolean offline) {
        return !offline && sources != null && sources.size() == 1 && sources.contains(Integer.valueOf(1));
    }

    static String storefront(String path) {
        if (path == null) return "";
        Matcher match = REGION.matcher(path);
        return match.find() ? match.group(1) : "";
    }

    static String editorialPath(String path, String selection) {
        String region = storefront(path);
        if (region.isEmpty() || region.equals(selection) || !selection.matches("[a-z]{2}")
                || path.indexOf('?') >= 0 || path.contains("..") || path.contains("//")) return null;
        if (!path.matches("/?v1/catalog/[a-z]{2}/(?:charts|playlists|curators|activities|stations)(?:/[A-Za-z0-9._/-]*)?"))
            return null;
        int start = path.indexOf(region, "v1/catalog/".length());
        return path.substring(0, start) + selection + path.substring(start + 2);
    }

    static String editorialFeedPath(String origin, String path, Map<?, ?> query, String selection) {
        if (origin == null || path == null || query == null || !selection.matches("[a-z]{2}")) return null;
        Object name = query.get("name");
        boolean searchLanding = "search-landing".equals(name);
        if (!appleOrigin(origin) && !(searchLanding && APPLE_API_EDGE.matcher(origin).matches())) return null;
        Pattern route;
        if (searchLanding) route = SEARCH_LANDING;
        else if ("music".equals(name) || "radio".equals(name) || "browse".equals(name)) route = EDITORIAL_GROUPING;
        else return null;
        return withStorefront(route, path, selection);
    }

    /** Native category cards pass a curator ID. Apple builds this request using
     * the account storefront even when the ID came from a different feed. */
    static String editorialCuratorPath(String origin, String path, String selection) {
        if (origin == null || path == null || path.length() > 256 || !path.contains("/apple-curators/")
                || !selection.matches("[a-z]{2}") || !appleOrigin(origin) && !APPLE_API_EDGE.matcher(origin).matches())
            return null;
        return withStorefront(APPLE_CURATOR, path, selection);
    }

    private static String withStorefront(Pattern route, String path, String selection) {
        Matcher target = route.matcher(path);
        if (!target.matches() || selection.equals(target.group(2))) return null;
        return target.group(1) + selection + target.group(3);
    }

    /** Canvas pages require a platform. The linked locale takes precedence over
     * the device locale that the HTTP adapter appends from its query map. */
    static Map<?, ?> artistShelfQuery(String origin, String path, Map<?, ?> query) {
        if (path == null || !path.contains("/canvas-shelves-collection/") || !appleOrigin(origin)) return query;
        try {
            URI link = new URI(path);
            if (link.isAbsolute() || link.getRawAuthority() != null || link.getRawFragment() != null
                    || !ARTIST_SHELF.matcher(link.getRawPath()).matches()) return query;
            String rawQuery = link.getRawQuery();
            String locale = null, platform = null;
            if (rawQuery != null) for (String entry : rawQuery.split("&")) {
                int separator = entry.indexOf('=');
                String key = URLDecoder.decode(separator < 0 ? entry : entry.substring(0, separator), "UTF-8");
                if (!"l".equals(key) && !"platform".equals(key)) continue;
                if (separator < 0) return query;
                String value = URLDecoder.decode(entry.substring(separator + 1), "UTF-8");
                if ("l".equals(key)) {
                    if (locale != null) return query;
                    locale = ContentLanguageRequestPolicy.supportedTag(value);
                } else {
                    if (platform != null || !value.matches("[a-zA-Z][a-zA-Z0-9_-]{0,31}")) return query;
                    platform = value;
                }
            }
            boolean mapPlatform = query != null && query.containsKey("platform");
            boolean duplicateLocale = locale != null && query != null && query.containsKey("l");
            boolean duplicatePlatform = platform != null && mapPlatform;
            boolean missingPlatform = platform == null && !mapPlatform;
            if (!duplicateLocale && !duplicatePlatform && !missingPlatform) return query;
            Map<Object, Object> result = new LinkedHashMap<>();
            if (query != null) result.putAll(query);
            if (duplicateLocale) result.remove("l");
            if (duplicatePlatform) result.remove("platform");
            if (missingPlatform) result.put("platform", "android");
            return result;
        } catch (IllegalArgumentException | URISyntaxException | UnsupportedEncodingException invalid) {
            return query;
        }
    }

    private static boolean appleOrigin(String origin) {
        return origin != null && APPLE_ORIGIN.matcher(origin).matches();
    }
}
