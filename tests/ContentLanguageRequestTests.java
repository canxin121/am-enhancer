package cn.cxits.amenhancer;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URLDecoder;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Real module pure-policy regressions, not a real Apple/LSPosed/network test. */
public final class ContentLanguageRequestTests {
    private static int checks;
    private static final String HOST = "https://amp-api.music.apple.com";
    private static final String SONG = "com.apple.android.music.mediaapi.models.Song";
    private static void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }
    private static void equal(Object expected, Object actual, String label) {
        check(Objects.equals(expected, actual), label + ": expected=" + expected + " actual=" + actual);
    }
    private static Map<String,String> map(String... pairs) {
        Map<String,String> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put(pairs[i], pairs[i + 1]);
        return result;
    }
    private static ContentLanguageRequestPolicy.Rewrite rewrite(String url, Map<?,?> params) {
        return ContentLanguageRequestPolicy.rewrite(url, "GET", params, "zh-Hans");
    }
    private static void rejected(String url, Map<?,?> params) {
        check(rewrite(url, params) == null, "reject " + url);
    }
    private static boolean namespace(String kind, String id, String type, String href, String path, String url, Map<?,?> params) {
        return ContentLanguageRequestPolicy.namespaceTarget(kind, id, type, href, path, url, params);
    }
    private static int queryCount(String raw, String wanted) throws Exception {
        if (raw == null) return 0;
        int count = 0;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            String key = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), "UTF-8");
            if (key.equals(wanted)) count++;
        }
        return count;
    }

    public static void main(String[] args) throws Exception {
        Locale originalLocale = Locale.getDefault();
        Map<String,String> upstream = map("l", "zh-Hans", "include", "artists,albums");
        // Independent behavior model of the audited host c0 overwrite, followed
        // by actual module final policy. This is not execution of Apple DEX.
        Map<String,String> lower = new LinkedHashMap<>(upstream);
        lower.put("l", "en-US");
        ContentLanguageRequestPolicy.Rewrite result = rewrite(HOST + "/v1/catalog/us/songs/101?l=de-DE&%6c=ja-JP&include=artists", lower);
        check(result != null, "final policy accepts audited metadata path");
        equal("zh-Hans", result.query.get("l"), "final policy defeats lower default-l overwrite");
        equal("en-US", lower.get("l"), "caller map not mutated");
        equal(0, queryCount(new URI(result.url).getRawQuery(), "l"), "all raw and percent-encoded URL l values removed");
        equal(1, queryCount(new URI(result.url).getRawQuery(), "l") + (result.query.containsKey("l") ? 1 : 0), "one final appended language");
        equal("artists,albums", result.query.get("include"), "unrelated query preserved");
        result = rewrite(HOST + "/v1/catalog/us/songs/101?term=rock%20%26%20roll&l&offset=25", Collections.emptyMap());
        equal("term=rock%20%26%20roll&offset=25", new URI(result.url).getRawQuery(), "unrelated raw URL bytes retained");

        for (String path : Arrays.asList("/v1/catalog/us/songs/101", "/v1/catalog/us/songs", "/v1/catalog/jp/albums/101/tracks",
                "/v1/catalog/cn/playlists/pl.abc-123/tracks", "/v1/catalog/us/songs/101/relationships/artists",
                "/v1/catalog/us/artists/101/albums", "/v1/catalog/us/songs/101,202"))
            check(rewrite(HOST + path, Collections.emptyMap()) != null, "allow exact metadata resource path " + path);
        check(rewrite(HOST + "/v1/catalog/us/search?types=songs,albums,artists,playlists", Collections.emptyMap()) != null, "search resource types");
        check(rewrite(HOST + "/v1/catalog/us/charts", map("types", "songs,albums")) != null, "chart resource types");
        check(rewrite(HOST + "/v1/catalog/us", map("ids[songs]", "101,202", "ids[albums]", "303")) != null, "heterogeneous metadata batch");
        check(rewrite("https://api.music.apple.com/v1/catalog/us/songs/101", Collections.emptyMap()) != null, "official public API host");

        for (String path : Arrays.asList("/v1/editorial/us/groupings", "/v1/editorial/us/groupings/pg.example",
                "/v1/editorial/us/rooms/room.example", "/v1/editorial/us/multirooms/mr.example",
                "/v1/editorial/us/multiplex/mx.example", "/v1/editorial/us/editorial-items")) {
            check(rewrite(HOST + path, map("platform", "android")) != null, "audited read-only editorial route " + path);
            check(namespace(null, null, null, null, path, null, Collections.emptyMap()), "editorial path participates in command cache namespace");
        }
        result = rewrite(HOST + "/v1/editorial/tr/groupings?name=radio&l=tr-TR&offset=25", map("platform", "android"));
        equal("/v1/editorial/tr/groupings", new URI(result.url).getRawPath(), "language localization never changes editorial storefront");
        equal("name=radio&offset=25", new URI(result.url).getRawQuery(), "feed identity and pagination retained");
        equal("android", result.query.get("platform"), "editorial platform retained");
        for (String path : Arrays.asList("/v1/editorial/us", "/v1/editorial/us/rooms", "/v1/editorial/us/stations/ra.example",
                "/v1/editorial/us/groupings/radio/play", "/v1/editorial/us/editorial-items/item.example",
                "/v1/editorial/us/recommendations", "/v1/editorial/us/groupings/../radio", "/v1/editorial/us/groupings/%72adio"))
            rejected(HOST + path, Collections.emptyMap());
        check(!namespace("com.apple.android.music.mediaapi.models.Grouping", "radio", "groupings", null, null, null, Collections.emptyMap()),
            "unverified ID-only editorial entity does not infer a request path");

        for(String path:Arrays.asList("/v1/me/recommendations","/v1/me/recommendations/fixture-module","/v1/me/recommendations/modules")) {
            result=rewrite(HOST+path+"?l=en-GB",map("platform","android"));
            check(result!=null,"allow audited personal recommendation GET "+path);
            equal(path,new URI(result.url).getRawPath(),"personal language rewrite never changes request identity");
            equal("zh-Hans",result.query.get("l"),"personal recommendation selected language");
        }
        for(String path:Arrays.asList("/v1/me/recommendations/suggested","/v1/me/recommendations/fixture/play",
                "/v1/me/recommendations/%73uggested","/v1/me/recommendations/../account","/v1/me/stations"))
            rejected(HOST+path,Collections.emptyMap());
        check(ContentLanguageRequestPolicy.rewrite(HOST+"/v1/me/recommendations","POST",Collections.emptyMap(),"zh-Hans")==null,
            "personal scope never authorizes writes");

        for (String method : Arrays.asList("POST", "PUT", "PATCH", "DELETE", "HEAD", "get", ""))
            check(ContentLanguageRequestPolicy.rewrite(HOST + "/v1/catalog/us/songs/101", method, Collections.emptyMap(), "ja-JP") == null, "method gate " + method);
        for (String url : Arrays.asList("http://amp-api.music.apple.com/v1/catalog/us/songs/101",
                "https://amp-api.music.apple.com.evil.test/v1/catalog/us/songs/101",
                "https://user@amp-api.music.apple.com/v1/catalog/us/songs/101",
                "https://amp-api.music.apple.com:444/v1/catalog/us/songs/101",
                "https://music.apple.com/us/song/101", HOST + "/v1/catalog/us/songs/101#fragment",
                HOST + "/v1/me/library/songs", HOST + "/v1/me/storefront", HOST + "/v1/catalog/us/music-videos/101",
                HOST + "/v1/catalog/us/songs/101/lyrics", HOST + "/v1/catalog/us/songs/101/syllable-lyrics",
                HOST + "/v1/catalog/us/songs/101/play", HOST + "/v1/catalog/us/songs/../artists/101",
                HOST + "/v1/catalog/us/songs/%31%30%31", HOST + "/v1/catalog/us//songs/101",
                "https://buy.music.apple.com/WebObjects/MZBuy.woa/wa/buyProduct",
                "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/leasePlaybackSession"))
            rejected(url, Collections.emptyMap());
        rejected(HOST + "/v1/catalog/us/search", Collections.emptyMap());
        rejected(HOST + "/v1/catalog/us/search", map("types", "songs,music-videos"));
        rejected(HOST + "/v1/catalog/us", map("ids[music-videos]", "101"));
        rejected(HOST + "/v1/catalog/us", Collections.emptyMap());

        // A parser cannot collapse duplicated scope controls and assume which
        // occurrence the server uses. These must be rejected before localization.
        rejected(HOST + "/v1/catalog/us/search?types=music-videos&types=songs", Collections.emptyMap());
        rejected(HOST + "/v1/catalog/us/search?types=songs&types=music-videos", Collections.emptyMap());
        rejected(HOST + "/v1/catalog/us/search?types=music-videos", map("types", "songs"));
        rejected(HOST + "/v1/catalog/us/search?types=songs", map("types", "albums"));
        rejected(HOST + "/v1/catalog/us/search?types=songs,", Collections.emptyMap());

        Map<String,String> source = map("include", "artists");
        Map<String,String> localized = ContentLanguageRequestPolicy.namespace(source, "ja-jp");
        equal("ja-JP", localized.get("l"), "language namespace is canonical");
        check(!source.containsKey("l"), "namespace does not mutate original command fields");
        check(localized.hashCode() != ContentLanguageRequestPolicy.namespace(source, "zh-Hans").hashCode(), "example cache hashes differ for languages");
        check(namespace(SONG, "101", "songs", null, null, null, source), "ID-only Song participates in namespace");
        check(namespace("com.apple.android.music.mediaapi.models.Album", "101", "albums", null, null, null, source), "ID-only Album");
        check(namespace("com.apple.android.music.mediaapi.models.Artist", "101", "artists", null, null, null, source), "ID-only Artist");
        check(namespace("com.apple.android.music.mediaapi.models.Playlist", "pl.abc", "playlists", null, null, null, source), "ID-only Playlist");
        check(namespace(null, null, null, null, "/v1/catalog/us/search", null, map("types", "songs")), "path-only search namespace");
        check(namespace(null, null, null, null, "/v1/catalog/us/albums/101/tracks", null, source), "relationship namespace");
        check(namespace(null, null, null, null, "/v1/catalog/us/playlists/pl.abc/tracks", null, source), "playlist embedded tracks namespace");
        check(namespace(null, null, null, null, "/v1/catalog/us", null, map("ids[songs]", "101,202")), "batch namespace");
        check(namespace(SONG, "101", "songs", null, null, "https://music.apple.com/us/song/101", source), "public share URL with stable entity identity");
        check(!namespace(SONG, "101", "songs", null, "/v1/me/library/songs", null, source), "explicit non-target path takes precedence");
        check(!namespace(null, null, null, null, "/v1/catalog/us/search", null, map("types", "music-videos")), "non-music search namespace rejected");
        check(!namespace("unexpected.Type", "101", "songs", null, null, null, source), "unrecognized ID-only model rejected");
        check(!namespace(SONG, "101", "artists", null, null, null, source), "ID-only class/type mismatch rejected");
        check(!namespace(SONG, "../me", "songs", null, null, null, source), "malformed ID-only identity rejected");
        check(!namespace(SONG, "101", "songs", "/v1/me/library/songs/101", null, null, source), "personal-library href not treated as catalog");
        Map<Object,Object> broken = new LinkedHashMap<>(); broken.put("l", 12);
        check(rewrite(HOST + "/v1/catalog/us/songs/101", broken) == null, "malformed map rejected");
        check(ContentLanguageRequestPolicy.namespace(broken, "ja-JP") == null, "malformed cache parameter map unchanged");
        equal(originalLocale, Locale.getDefault(), "global locale untouched");
        for (String language : Arrays.asList("", "en\nUS", "../../us", "https://example.test", "und")) {
            boolean failed = false;
            try { ContentLanguageRequestPolicy.supportedTag(language); }
            catch (IllegalArgumentException expected) { failed = true; }
            check(failed, "invalid language rejected");
        }
        int pureChecks = checks;
        if (args.length > 0 && "--scopes".equals(args[0])) scopeChecks();
        System.out.println(checks + " request regression assertions passed (" + pureChecks + " pure policy; "
            + (checks - pureChecks) + " isolated Scope assertions); no LSPosed, Apple HTTP or host UI execution");
    }

    /** Optional: run only with isolated JVM stubs for Android/Xposed dependencies. */
    @SuppressWarnings("unchecked")
    private static void scopeChecks() throws Exception {
        Class<?> hooks = Class.forName("cn.cxits.amenhancer.ContentLanguageRequestHooks");
        Field ready = hooks.getDeclaredField("finalReady"); ready.setAccessible(true);
        // The fixture explicitly enables the scope API; this is never reported as
        // a real hook installation. Tests below exercise state and thread crossing.
        ready.setBoolean(null, true);
        Method begin = hooks.getDeclaredMethod("begin", String.class, String.class); begin.setAccessible(true);
        Object scope = begin.invoke(null, "ja-JP", "/v1/catalog/us/songs/101");
        Class<?> kind = scope.getClass();
        Method parameters = kind.getDeclaredMethod("parameters", Map.class); parameters.setAccessible(true);
        Method observed = kind.getDeclaredMethod("finalObserved"); observed.setAccessible(true);
        Method close = kind.getDeclaredMethod("close"); close.setAccessible(true);
        Field token = kind.getDeclaredField("token"); token.setAccessible(true);
        String nonce = (String) token.get(scope);
        Map<String,String> original = map("l", "en-US");
        AtomicReference<Object> acrossThread = new AtomicReference<>();
        Thread callback = new Thread(() -> {
            try { acrossThread.set(parameters.invoke(scope, original)); }
            catch (Exception failure) { acrossThread.set(failure); }
        });
        callback.start(); callback.join();
        check(acrossThread.get() instanceof Map, "scope parameters survive coroutine-like thread switch");
        Map<String,String> sent = (Map<String,String>) acrossThread.get();
        equal("ja-JP", sent.get("l"), "scope pins negotiated language across threads");
        equal(nonce, sent.get("__am_content_language_scope"), "scope carries correlation nonce");
        equal("en-US", original.get("l"), "scope does not mutate caller map");
        equal(false, observed.invoke(scope), "scope creation is not final HTTP observation");
        Object next = begin.invoke(null, "zh-Hans", "/v1/catalog/us/songs/101");
        check(!nonce.equals(token.get(next)), "same resource jobs have distinct nonce identities");
        close.invoke(scope);
        equal(false, observed.invoke(scope), "closed scope cannot claim a final result");
        boolean failed = false;
        try { parameters.invoke(scope, original); }
        catch (InvocationTargetException expected) { failed = expected.getCause() instanceof IllegalStateException; }
        check(failed, "cancelled scope rejects subsequent request parameters");
        Field scopes = hooks.getDeclaredField("scopes"); scopes.setAccessible(true);
        check(!((Map<?,?>) scopes.get(null)).containsKey(nonce), "closed nonce removed from registry");
        close.invoke(next);
    }
}
