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
    private static final String[][] EDITORIAL_STOREFRONTS={
        {"","跟随账号地区"},{"cn","中国大陆"},{"tw","台湾"},{"hk","香港"},{"us","美国"},
        {"jp","日本"},{"kr","韩国"},{"gb","英国"},{"fr","法国"},{"de","德国"},{"tr","土耳其"},
        {"ca","加拿大"},{"au","澳大利亚"},{"sg","新加坡"},{"th","泰国"},{"es","西班牙"},
        {"it","意大利"},{"br","巴西"},{"in","印度"}
    };
    private ContentLanguagePolicy(){}
    static String editorialStorefront(String value){
        if(value==null||value.isEmpty())return "";
        if(!value.equals(value.trim()))throw new IllegalArgumentException("展示地区不能包含空白字符");
        String normalized=value.toLowerCase(Locale.ROOT);
        for(String[] entry:EDITORIAL_STOREFRONTS)if(entry[0].equals(normalized))return normalized;
        throw new IllegalArgumentException("不支持的内容展示地区");
    }
    static String[] editorialStorefrontChoices(){
        String[] result=new String[EDITORIAL_STOREFRONTS.length];
        for(int n=0;n<result.length;n++)result[n]=EDITORIAL_STOREFRONTS[n][0];
        return result;
    }
    static String editorialStorefrontLabel(String value){
        String selected=editorialStorefront(value);
        for(String[] entry:EDITORIAL_STOREFRONTS)if(entry[0].equals(selected))return entry[1];
        throw new IllegalArgumentException("不支持的内容展示地区");
    }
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
        if(normalized.isEmpty())return "自动（跟随 Apple Music 语言）";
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
