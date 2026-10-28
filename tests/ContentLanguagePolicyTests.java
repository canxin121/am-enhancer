package cn.cxits.amenhancer;
import java.util.*;
public final class ContentLanguagePolicyTests {
    private static int checks;
    private static void ok(boolean test,String message){checks++;if(!test)throw new AssertionError(message);}
    public static void main(String[] args){
        ok(ContentLanguagePolicy.normalize("auto").isEmpty(),"auto is not a forced locale");
        ok(ContentLanguagePolicy.normalize("ZH-hans").equals("zh-Hans"),"canonical selection");
        ok(ContentLanguagePolicy.normalize("en-us").equals("en-US"),"case-insensitive tags");
        for(String bad:new String[]{"xx-XX","../../secret","en-US?storefront=jp","not a locale","ru-RU\r\n"}){
            try{ContentLanguagePolicy.normalize(bad);throw new AssertionError("bad locale accepted: "+bad);}
            catch(IllegalArgumentException good){checks++;}
        }
        String entity="com.apple.android.music.mediaapi.models.Song";
        Map<String,String> original=Collections.unmodifiableMap(Collections.singletonMap("l","ja-JP"));
        String path="/v1/catalog/jp/songs/1234";
        Map<String,String> changed=ContentLanguagePolicy.localizedQuery(path,entity,original,"en-US");
        ok("ja-JP".equals(original.get("l")),"never mutates host's original URL params");
        ok("en-US".equals(changed.get("l")),"changes only locale in catalog song request");
        ok(ContentLanguagePolicy.localizedQuery(path,entity,changed,"en-US")==changed,"idempotent");
        ok(ContentLanguagePolicy.localizedQuery(path,entity,original,"")==original,"auto preserves original");
        for(String suffix:new String[]{"songs","albums","artists"}){
            String type="com.apple.android.music.mediaapi.models."+Character.toUpperCase(suffix.charAt(0))+suffix.substring(1,suffix.length()-1);
            ok(ContentLanguagePolicy.localizedQuery("https://amp-api.music.apple.com/v1/catalog/us/"+suffix,type,original,"zh-Hans")!=original,"verified metadata type "+suffix);
        }
        for(String unsafe:new String[]{"https://evil.example/v1/catalog/us/songs/42","http://amp-api.music.apple.com/v1/catalog/us/songs/42","/v1/me/library/songs/42","/v1/catalog/us/stations/42","/v1/catalog/us/songs/42/relationships","//api.music.apple.com/v1/catalog/us/songs/42","not-a-url"}){
            ok(ContentLanguagePolicy.localizedQuery(unsafe,entity,original,"en-US")==original,"no unrelated request modification: "+unsafe);
        }
        ok(ContentLanguagePolicy.localizedQuery(path,"com.apple.android.music.mediaapi.models.Lyrics",original,"en-US")==original,"never changes lyric resource requests");
        ok(ContentLanguagePolicy.localizedQuery(path,"androidx.preference.Preference",original,"en-US")==original,"never changes UI requests");
        ok(ContentLanguagePolicy.choices().length>=15,"multiple user-selected language options");
        System.out.println("Content-language request boundaries: "+checks+" assertions passed");
    }
}
