package cn.cxits.amenhancer;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Offline counterexamples to the d442eb1 approach, NOT an app acceptance test. */
public final class ContentLanguageFailureCases {
    private static int confirmed;
    private static void require(boolean yes,String description){
        if(!yes)throw new AssertionError(description);
        confirmed++;System.out.println("CONFIRMED_RESEARCH_CHECK: "+description);
    }
    public static void main(String[] args){
        String song="com.apple.android.music.mediaapi.models.Song";
        String playlist="com.apple.android.music.mediaapi.models.Playlist";
        Map<String,String> input=Collections.singletonMap("include","artists,albums");
        require(ContentLanguagePolicy.localizedQuery(null,song,input,"zh-Hans")==input,
            "ID-only Song with no href/share URL is skipped by the current policy");
        require(ContentLanguagePolicy.localizedQuery("/v1/catalog/jp/songs",null,input,"zh-Hans")==input,
            "custom-path/bulk query without a Song instance is skipped");
        require(ContentLanguagePolicy.localizedQuery("/v1/catalog/jp/search",song,input,"zh-Hans")==input,
            "catalog search is outside the current endpoint selector");
        require(ContentLanguagePolicy.localizedQuery("/v1/catalog/jp/albums/123/tracks",song,input,"zh-Hans")==input,
            "album-track relationship response is outside the current endpoint selector");
        require(ContentLanguagePolicy.localizedQuery("/v1/catalog/jp/playlists/123",playlist,input,"zh-Hans")==input,
            "playlist responses carrying embedded song names are skipped");
        Map<String,String> selected=ContentLanguagePolicy.localizedQuery("/v1/catalog/jp/songs/123",song,input,"zh-Hans");
        require("zh-Hans".equals(selected.get("l")),"control: narrow supported builder request can receive a chosen tag");
        // Model the independently disassembled c0 Map.put operation. This is not
        // executing Apple's DEX and must not be presented as a live network test.
        Map<String,String> afterHostLayer=new LinkedHashMap<>(selected);
        afterHostLayer.put("l","en-US");
        require("en-US".equals(afterHostLayer.get("l")),
            "a later unconditional host locale write defeats the earlier choice (model)");
        require(ContentLanguagePolicy.localizedQuery("/v1/me/library/songs/123",song,input,"zh-Hans")==input,
            "account library is not localized by the current hook");
        require(ContentLanguagePolicy.isCatalogMetadataUrl("/v1/catalog/jp/songs/123?l=ja-JP"),
            "URL selector accepts an existing l query, so final URL duplicate handling is necessary");
        System.out.println("RESEARCH_CHECKS="+confirmed);
        System.out.println("NO_RUNTIME_HOOK_OR_APPLE_SERVER_VALIDATION=true");
    }
}
