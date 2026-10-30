package cn.cxits.amenhancer;

import java.net.URI;
import java.net.URLDecoder;
import java.util.*;

/** Pure policy for verified final GET boundaries; identity/authorization/playback inputs are untouched. */
final class ContentLanguageRequestPolicy {
    static final class Rewrite {
        final String url;
        final Map<String,String> query;
        Rewrite(String url, Map<String,String> query) { this.url = url; this.query = query; }
    }
    private static final Set<String> TYPES = new HashSet<>(Arrays.asList("songs", "albums", "artists", "playlists"));
    private ContentLanguageRequestPolicy() {}
    static String supportedTag(String raw) {
        if (raw == null || !raw.matches("[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,3}")) throw new IllegalArgumentException("Invalid language");
        String tag = Locale.forLanguageTag(raw).toLanguageTag();
        if (tag.equals("und")) throw new IllegalArgumentException("Invalid language");
        return tag;
    }
    static Rewrite rewrite(String url, String method, Map<?,?> input, String tag) {
        if (!"GET".equals(method) || tag == null || tag.isEmpty()) return null;
        try {
            String language = supportedTag(tag);
            URI uri = new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null || uri.getFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || !("amp-api.music.apple.com".equalsIgnoreCase(uri.getHost()) || "api.music.apple.com".equalsIgnoreCase(uri.getHost())))
                return null;
            Map<String,String> params = copy(input); if (params == null) return null;
            Map<String,String> urlParams = parse(uri.getRawQuery());
            if (urlParams.containsKey("__am_content_language_scope")) return null;
            if (urlParams.containsKey("types") && params.containsKey("types")) return null;
            Map<String,String> combined = new LinkedHashMap<>(urlParams); combined.putAll(params);
            if (!metadataPath(uri.getRawPath(), combined)) return null;
            String cleaned = withoutLanguage(uri.getRawQuery());
            String base = uri.getScheme() + "://" + uri.getRawAuthority() + uri.getRawPath();
            if (!cleaned.isEmpty()) base += "?" + cleaned;
            params.remove("l"); params.put("l", language);
            return new Rewrite(base, Collections.unmodifiableMap(params));
        } catch (Exception rejected) { return null; }
    }
    static boolean metadataPath(String path, Map<String,String> query) {
        if (path == null || path.contains("%") || path.contains("..") || path.contains("//")) return false;
        if (editorialPath(path)) return true;
        if (recommendationPath(path)) return true;
        if (path.matches("/v1/catalog/[a-zA-Z]{2}/(songs|albums|artists|playlists)(?:/[A-Za-z0-9,_-]+(?:\\.[A-Za-z0-9,_-]+)*)?(?:/(tracks|songs|albums|artists|relationships)(?:/(tracks|songs|albums|artists))?)?/?")) return true;
        if (path.matches("/v1/catalog/[a-zA-Z]{2}/(search|charts)/?")) {
            String types = query == null ? null : query.get("types");
            if (types == null || types.isEmpty()) return false;
            for (String type : types.split(",", -1)) if (!TYPES.contains(type)) return false;
            return true;
        }
        if (path.matches("/v1/catalog/[a-zA-Z]{2}/?") && query != null) {
            boolean any = false;
            for (String key : query.keySet()) if (key.startsWith("ids[")) {
                if (!key.matches("ids\\[(songs|albums|artists|playlists)\\]")) return false;
                any = true;
            }
            return any;
        }
        return false;
    }
    /** 6.5.3 Listen Now recommendation reads. This never admits the POST-only
     * suggested endpoint, stations, playback, history or other account APIs. */
    static boolean recommendationPath(String path) {
        if (path == null || path.contains("%") || path.contains("..") || path.contains("//")) return false;
        if (path.matches("/v1/me/recommendations/?")) return true;
        if (!path.matches("/v1/me/recommendations/[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*/?")) return false;
        String leaf=path.substring("/v1/me/recommendations/".length()).replaceFirst("/$", "");
        return leaf.length()<=256&&!"suggested".equals(leaf);
    }
    /** The ordinary query cache sees this decision before its language key is
     * formed. A null ID is the audited root request with name=listen-now. */
    static boolean recommendationTarget(String className,String id,String type,String href,String path,String url,Map<?,?> input) {
        Map<String,String> params=copy(input);if(params==null)return false;
        if(path!=null&&!path.isEmpty())return recommendationUrl(path,params);
        if(href!=null&&!href.isEmpty())return recommendationUrl(href,params);
        if(className==null)return url!=null&&recommendationUrl(url,params);
        if(!"com.apple.android.music.mediaapi.models.Recommendation".equals(className)
                ||!"personal-recommendation".equals(type))return false;
        if(id==null||id.isEmpty()) {
            if(!"listen-now".equals(params.get("name")))return false;
        }else if(id.length()>256||!id.matches("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*")||"suggested".equals(id))return false;
        return url==null||url.isEmpty()||recommendationUrl(url,params);
    }
    private static boolean recommendationUrl(String value,Map<String,String> params) {
        try{return recommendationPath(new URI(value).getRawPath())&&safePathOrUrl(value,params);}
        catch(Exception rejected){return false;}
    }
    /** Exact read-only editorial routes audited in the supported host; no station/play endpoints. */
    static boolean editorialPath(String path) {
        if (path == null || path.contains("%") || path.contains("..") || path.contains("//")) return false;
        return path.matches("/v1/editorial/[a-zA-Z]{2}/groupings(?:/[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*)?/?")
            || path.matches("/v1/editorial/[a-zA-Z]{2}/(rooms|multirooms|multiplex)/[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*/?")
            || path.matches("/v1/editorial/[a-zA-Z]{2}/editorial-items/?");
    }
    /** A frozen editorial scope may select its display storefront; catalog, account and playback routes cannot use this operation. */
    static String editorialStorefront(String url,String expected,String selected) {
        try {
            if(expected==null || !expected.matches("[a-z]{2}") || selected==null || !selected.matches("[a-z]{2}"))return null;
            URI uri=new URI(url);String path=uri.getRawPath();
            if(!editorialPath(path) || !expected.equals(path.split("/",-1)[3].toLowerCase(Locale.ROOT))
                || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo()!=null || uri.getFragment()!=null
                || uri.getPort()!=-1 && uri.getPort()!=443
                || !("amp-api.music.apple.com".equalsIgnoreCase(uri.getHost()) || "api.music.apple.com".equalsIgnoreCase(uri.getHost())))return null;
            String changed=path.replaceFirst("^/v1/editorial/[a-zA-Z]{2}","/v1/editorial/"+selected);
            return uri.getScheme()+"://"+uri.getRawAuthority()+changed+(uri.getRawQuery()==null?"":"?"+uri.getRawQuery());
        }catch(Exception rejected){return null;}
    }
    static boolean namespaceTarget(String className, String id, String type, String href, String path, String url, Map<?,?> input) {
        Map<String,String> params = copy(input); if (params == null) return false;
        if (path != null && !path.isEmpty()) return safePathOrUrl(path, params);
        if (href != null && !href.isEmpty() && safePathOrUrl(href, params)) return true;
        if (className == null && url != null && safePathOrUrl(url, params)) return true;
        if (!("com.apple.android.music.mediaapi.models.Song".equals(className)
            || "com.apple.android.music.mediaapi.models.Album".equals(className)
            || "com.apple.android.music.mediaapi.models.Artist".equals(className)
            || "com.apple.android.music.mediaapi.models.Playlist".equals(className))) return false;
        String expected = className.endsWith(".Song") ? "songs" : className.endsWith(".Album") ? "albums"
            : className.endsWith(".Artist") ? "artists" : "playlists";
        if (!expected.equals(type) || id == null || (type.equals("playlists") ? !id.matches("pl\\.[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*")
            : !id.matches("[1-9][0-9]{0,19}"))) return false;
        if (href != null && !href.isEmpty()) return false;
        if (url == null || url.isEmpty()) return true; // Actual ID-only command.
        if (safePathOrUrl(url, params)) return true;
        try { URI share = new URI(url); return "https".equals(share.getScheme()) && "music.apple.com".equals(share.getHost())
            && share.getUserInfo() == null && share.getPort() == -1; }
        catch (Exception e) { return false; }
    }
    private static boolean safePathOrUrl(String value, Map<String,String> params) {
        try {
            URI u = new URI(value); Map<String,String> raw = parse(u.getRawQuery());
            if (raw.containsKey("types") && params.containsKey("types")) return false;
            Map<String,String> merged = new LinkedHashMap<>(raw); merged.putAll(params);
            if (u.getScheme() == null) return u.getHost() == null && u.getFragment() == null && value.startsWith("/v1/") && metadataPath(u.getRawPath(), merged);
            return rewrite(value, "GET", params, "en-US") != null;
        } catch (Exception bad) { return false; }
    }
    static Map<String,String> namespace(Map<?,?> input, String language) {
        Map<String,String> out = copy(input); if (out == null) return null;
        out.put("l", supportedTag(language)); return out;
    }
    private static Map<String,String> copy(Map<?,?> in) {
        Map<String,String> out = new LinkedHashMap<>(); if (in == null) return out;
        for (Map.Entry<?,?> e : in.entrySet()) {
            if (!(e.getKey() instanceof String) || !(e.getValue() instanceof String)) return null;
            out.put((String)e.getKey(), (String)e.getValue());
        }
        return out;
    }
    private static Map<String,String> parse(String raw) throws Exception {
        Map<String,String> out = new LinkedHashMap<>(); if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split("&")) {
            int i = part.indexOf('=');
            String key = URLDecoder.decode(i < 0 ? part : part.substring(0, i), "UTF-8");
            String value = URLDecoder.decode(i < 0 ? "" : part.substring(i + 1), "UTF-8");
            if ("types".equals(key) && out.containsKey(key)) throw new IllegalArgumentException("Ambiguous resource types");
            out.put(key, value);
        }
        return out;
    }
    private static String withoutLanguage(String raw) throws Exception {
        if (raw == null || raw.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (String part : raw.split("&")) {
            int i = part.indexOf('='); String key = URLDecoder.decode(i < 0 ? part : part.substring(0, i), "UTF-8");
            if (key.equals("l")) continue;
            if (out.length() > 0) out.append('&'); out.append(part);
        }
        return out.toString();
    }
}
