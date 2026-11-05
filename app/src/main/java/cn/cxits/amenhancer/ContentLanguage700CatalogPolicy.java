package cn.cxits.amenhancer;

import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** No account/storefront masquerading. Language is scoped to verified 7.0
 * catalog-only commands, and editorial country only to public catalog reads.
 * Source 2 (library), /v1/me, DRM, mutations and unrelated URLs are never
 * retargeted. This is a pure policy, separately exercised from Xposed/Android. */
final class ContentLanguage700CatalogPolicy {
    private ContentLanguage700CatalogPolicy(){}

    static final class Selection {
        final String language,editorialStorefront;
        final long revision;
        Selection(String language,String editorialStorefront,long revision){
            this.language=language==null?"":language;
            this.editorialStorefront=editorialStorefront==null?"":editorialStorefront;
            this.revision=revision;
        }
    }
    static final class Decision {
        final Map<String,String> query;
        final String path;
        final boolean appliedLanguage,appliedEditorialRegion;
        Decision(Map<String,String> query,String path,boolean appliedLanguage,boolean appliedEditorialRegion){
            this.query=query;this.path=path;
            this.appliedLanguage=appliedLanguage;this.appliedEditorialRegion=appliedEditorialRegion;
        }
        boolean changed(){return appliedLanguage||appliedEditorialRegion;}
    }

    /** Only the single catalog source. Mixed catalog+personal library, cloud
     * and download/DRM call origins retain the original Apple query. */
    static boolean catalogOnly(Set<?> sources,Boolean offline){
        return !Boolean.TRUE.equals(offline) && sources!=null && sources.size()==1
            && sources.contains(Integer.valueOf(1));
    }
    private static boolean knownCatalogEntity(String type){
        return "com.apple.android.music.mediaapi.models.Song".equals(type)
            ||"com.apple.android.music.mediaapi.models.Album".equals(type)
            ||"com.apple.android.music.mediaapi.models.Artist".equals(type)
            ||"com.apple.android.music.mediaapi.models.Playlist".equals(type);
    }
    private static String normalizedPath(String input){
        if(input==null||input.isEmpty())return "";
        try{
            URI uri=new URI(input);
            if(uri.isAbsolute()){
                String host=uri.getHost();
                if(host==null||!host.equalsIgnoreCase("amp-api.music.apple.com")
                        &&!host.equalsIgnoreCase("api.music.apple.com"))return "";
                if(!"https".equalsIgnoreCase(uri.getScheme()))return "";
            }else if(input.startsWith("//")||input.contains("#"))return "";
            return uri.getRawPath()==null?"":uri.getRawPath();
        }catch(Exception invalid){return "";}
    }
    private static boolean publicCatalogPath(String path){
        return path.matches("^/?v1/catalog/[a-z]{2}/(?:songs|albums|artists|playlists|stations|curators|activities|charts|search)(?:/.*)?$")
            ||path.matches("^/?v1/catalog/[a-z]{2}/(?:songs|albums|artists|playlists|stations|curators|activities|charts|search)$");
    }
    private static boolean publicEditorialPath(String path){
        return path.matches("^/?v1/catalog/[a-z]{2}/(?:charts|search|playlists|curators|activities|stations)(?:/.*)?$")
            ||path.matches("^/?v1/catalog/[a-z]{2}/(?:charts|search|playlists|curators|activities|stations)$");
    }
    private static boolean publicEntityUrl(String url){
        if(url==null||url.isEmpty())return true;
        try{
            URI uri=new URI(url);
            String host=uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme())
                &&host!=null&&(host.equalsIgnoreCase("music.apple.com")
                ||host.equalsIgnoreCase("amp-api.music.apple.com")
                ||host.equalsIgnoreCase("api.music.apple.com"));
        }catch(Exception invalid){return false;}
    }
    static Decision choose(Selection selected,Set<?> sources,Boolean offline,
            String entityClass,String path,String url,Map<?,?> original){
        if(selected==null || !catalogOnly(sources,offline))return null;
        boolean verifiedEntity=knownCatalogEntity(entityClass)&&publicEntityUrl(url);
        String rawPath=normalizedPath(path);
        boolean verifiedPath=publicCatalogPath(rawPath)&&url==null;
        if(!verifiedEntity&&!verifiedPath)return null;
        boolean language=!selected.language.isEmpty();
        String editorial=selected.editorialStorefront;
        String rewrittenPath=path;
        boolean region=false;
        // Rewriting a full URL or a path with embedded query parameters
        // would discard its host/terms. In these cases retain Apple's exact
        // target and apply only the explicitly selected reading language.
        if(!editorial.isEmpty() && editorial.matches("[a-z]{2}") && verifiedPath
                && publicEditorialPath(rawPath) && path.indexOf('?')<0
                && path.indexOf(':')<0){
            String normalized=rawPath.startsWith("/")?rawPath.substring(1):rawPath;
            int start="v1/catalog/".length();
            if(normalized.length()>start+2){
                String candidate=normalized.substring(0,start)+editorial+normalized.substring(start+2);
                rewrittenPath=rawPath.startsWith("/")?"/"+candidate:candidate;
                region=!rewrittenPath.equals(path);
            }
        }
        if(!language&&!region)return null;
        LinkedHashMap<String,String> result=new LinkedHashMap<>();
        if(original!=null){
            if(original.size()>96)return null;
            for(Map.Entry<?,?> e:original.entrySet()){
                if(!(e.getKey() instanceof String)||!(e.getValue() instanceof String))return null;
                String key=(String)e.getKey(),value=(String)e.getValue();
                if(key.length()>120||value.length()>2048)return null;
                result.put(key,value);
            }
        }
        if(language)result.put("l",selected.language);
        return new Decision(Collections.unmodifiableMap(result),rewrittenPath,language,region);
    }
    /** The 7.0.0 DEX confirms that these three coroutine classes call q0
     * immediately before making a public, read-only search HTTP request:
     * hints, search recommendations and full search results. No arbitrary
     * network call or user/account/library coroutine is admitted. */
    static boolean auditedPublicSearchCaller(String callsite){
        return "w9.a1.invokeSuspend".equals(callsite)
            ||"w9.c1.invokeSuspend".equals(callsite)
            ||"w9.e1.invokeSuspend".equals(callsite);
    }
    static LinkedHashMap<String,String> preservePublicSearch(Map<?,?> input,
            Map<?,?> backend,Selection selected,String callsite){
        if(!auditedPublicSearchCaller(callsite) || input==null||backend==null
                ||selected==null||selected.language.isEmpty()
                ||!(input.get("l") instanceof String))return null;
        if(input.size()>96||backend.size()>96)return null;
        String original=(String)input.get("l");
        if(original.length()>64||!original.matches("[A-Za-z0-9-]{2,64}"))return null;
        LinkedHashMap<String,String> output=new LinkedHashMap<>();
        for(Map.Entry<?,?> entry:backend.entrySet()){
            if(!(entry.getKey() instanceof String)||!(entry.getValue() instanceof String))
                return null;
            String key=(String)entry.getKey(),value=(String)entry.getValue();
            if(key.length()>120||value.length()>2048)return null;
            output.put(key,value);
        }
        output.put("l",selected.language);
        return output;
    }

    /** The audited backend q0(Map) always overwrites l with device Locale.
     * Preserve only an explicit supported module-selected l in its *returned*
     * cloned Map, never mutate request input or other account/auth fields. */
    static LinkedHashMap<String,String> preserveExplicit(Map<?,?> input,Map<?,?> backend,
            Selection selected){
        if(input==null||backend==null||selected==null||selected.language.isEmpty()
                ||!selected.language.equals(input.get("l")))return null;
        LinkedHashMap<String,String> output=new LinkedHashMap<>();
        for(Map.Entry<?,?> entry:backend.entrySet()){
            if(!(entry.getKey() instanceof String)||!(entry.getValue() instanceof String))return null;
            output.put((String)entry.getKey(),(String)entry.getValue());
        }
        output.put("l",selected.language);
        return output;
    }
}
