package cn.cxits.amenhancer;

import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Content-only preferred locales. Never changes the Android/UI locale or account storefront. */
final class ContentLanguagePolicy {
    static final String AUTO="";
    private static final Set<String> TAGS=Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
        "en-US","en-GB","zh-Hans","zh-Hant","ja-JP","ko-KR","es-ES","es-MX",
        "fr-FR","de-DE","it-IT","pt-BR","ru-RU","th-TH","vi-VN","id-ID",
        "ar-SA","tr-TR","hi-IN")));
    private ContentLanguagePolicy(){}
    static String normalize(String tag){
        if(tag==null||tag.isEmpty()||"auto".equalsIgnoreCase(tag))return AUTO;
        if(!tag.equals(tag.trim()))throw new IllegalArgumentException("语言标签不能包含空白字符");
        String value=tag;
        for(String known:TAGS)if(known.equalsIgnoreCase(value))return known;
        throw new IllegalArgumentException("不支持的语言标签："+value);
    }
    static boolean isAuto(String tag){return tag==null||tag.isEmpty();}
    static String label(String tag){
        String normalized=normalize(tag);
        if(normalized.isEmpty())return "跟随 Apple Music 官方";
        if(normalized.equals("zh-Hans"))return "简体中文";
        if(normalized.equals("zh-Hant"))return "繁體中文";
        Locale locale=Locale.forLanguageTag(normalized);
        String name=locale.getDisplayLanguage(Locale.SIMPLIFIED_CHINESE);
        return name+"（"+normalized+"）";
    }
    static String[] choices(){
        String[] result=new String[TAGS.size()+1];result[0]=AUTO;
        int n=1;for(String tag:TAGS)result[n++]=tag;
        return result;
    }
    static boolean isCatalogMetadataUrl(String url){
        if(url==null||url.length()>2048)return false;
        try{
            URI parsed=new URI(url);
            String scheme=parsed.getScheme(),host=parsed.getHost();
            if(scheme!=null){
                if(!"https".equalsIgnoreCase(scheme)||!("amp-api.music.apple.com".equalsIgnoreCase(host)||"api.music.apple.com".equalsIgnoreCase(host)))return false;
            }else if(host!=null||url.startsWith("//"))return false;
            String path=parsed.getPath();
            if(path==null)return false;
            return path.matches("/v1/catalog/[a-zA-Z]{2}/(songs|albums|artists)(?:/[^/?#]+)?/?");
        }catch(IllegalArgumentException|java.net.URISyntaxException ignored){return false;}
    }
    static boolean isMusicMetadataEntity(String className){
        return "com.apple.android.music.mediaapi.models.Song".equals(className)
            ||"com.apple.android.music.mediaapi.models.Artist".equals(className)
            ||"com.apple.android.music.mediaapi.models.Album".equals(className);
    }
    static Map<String,String> localizedQuery(String url,String entityType,Map<String,String> original,String tag){
        if(isAuto(tag)||!isMusicMetadataEntity(entityType)||!isCatalogMetadataUrl(url))return original;
        String normalized=normalize(tag);
        if(original!=null&&normalized.equals(original.get("l")))return original;
        Map<String,String> changed=new LinkedHashMap<>();
        if(original!=null){for(Map.Entry<String,String> entry:original.entrySet()){
            if(entry.getKey()==null||entry.getValue()==null)return original;
            changed.put(entry.getKey(),entry.getValue());
        }}
        changed.put("l",normalized);return changed;
    }
}
