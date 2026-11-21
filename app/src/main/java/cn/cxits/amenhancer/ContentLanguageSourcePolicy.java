package cn.cxits.amenhancer;

import java.util.*;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/** Pure, deliberately conservative decisions shared by the host adapter and regression tests. */
final class ContentLanguageSourcePolicy {
    private ContentLanguageSourcePolicy() {}

    static String negotiate(String requested, Collection<String> supported) {
        String desired = tag(requested);
        if (desired.isEmpty() || supported == null) return "";
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        for (String candidate : supported) { String normalized = tag(candidate); if (!normalized.isEmpty()) tags.add(normalized); }
        if (tags.contains(desired)) return desired;
        Locale wanted = Locale.forLanguageTag(desired);
        // A storefront's bare language is a valid reduction (ja-JP -> ja). Do not choose
        // another region, and never drop a requested script (Hans versus Hant).
        for (String candidate : tags) {
            Locale available = Locale.forLanguageTag(candidate);
            if (wanted.getLanguage().equals(available.getLanguage())
                && wanted.getScript().equals(available.getScript())
                && available.getCountry().isEmpty() && available.getVariant().isEmpty()) return candidate;
        }
        // Script-specific preference can use a region-specific declaration only when it
        // retains the same script, the preference itself has no region, and it is unique.
        String found = "";
        if (!wanted.getScript().isEmpty() && wanted.getCountry().isEmpty()) {
            for (String candidate : tags) {
                Locale available = Locale.forLanguageTag(candidate);
                if (wanted.getLanguage().equals(available.getLanguage()) && wanted.getScript().equals(available.getScript())) {
                    if (!found.isEmpty()) return "";
                    found = candidate;
                }
            }
        }
        return found;
    }

    static String tag(String raw) {
        if (raw == null || !raw.matches("[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,3}")) return "";
        String tag = Locale.forLanguageTag(raw).toLanguageTag();
        return "und".equals(tag) ? "" : tag;
    }

    /** Candidate read locations, never a fabricated supported-language capability list. */
    static List<String> readStorefrontCandidates(String requested,String accountStorefront) {
        LinkedHashSet<String> result=new LinkedHashSet<>();
        if(accountStorefront!=null && accountStorefront.matches("[a-z]{2}"))result.add(accountStorefront);
        String desired=tag(requested);if(desired.isEmpty())return new ArrayList<>(result);
        Locale locale=Locale.forLanguageTag(desired);
        String region=locale.getCountry().toLowerCase(Locale.ROOT);
        if(region.matches("[a-z]{2}"))result.add(region);
        if(desired.equals("zh-Hans")){result.add("cn");result.add("sg");}
        if(desired.equals("zh-Hant")){result.add("tw");result.add("hk");}
        // All other shipped preferences specify their intended region. An unsupported
        // or unavailable candidate is reported; no account/Bag/locale value is changed.
        return new ArrayList<>(result);
    }

    static boolean baselineMatches(String title, String artist, String album, String officialTitle, String officialArtist, String officialAlbum) {
        return title != null && !title.isEmpty() && title.equals(officialTitle)
            && Objects.equals(artist == null ? "" : artist, officialArtist == null ? "" : officialArtist)
            && Objects.equals(album == null ? "" : album, officialAlbum == null ? "" : officialAlbum);
    }

    static boolean catalogId(String value) { return value != null && value.matches("[1-9][0-9]{0,19}"); }

    static boolean resourceId(String type, String value) {
        if ("songs".equals(type) || "albums".equals(type) || "artists".equals(type)) return catalogId(value);
        return "playlists".equals(type) && value != null && value.matches("pl\\.[A-Za-z0-9_-]{1,125}");
    }

    static boolean libraryId(String value) { return value != null && value.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,191}"); }

    /** Admission syntax only. A display alias never establishes catalog/source trust. */
    static boolean visibleLibraryAlias(String type,String source) {
        if (source==null) return false;
        // Playlist PIDs have no audited native lookup. Only the account's exact
        // cloud ID can enter the worker's independent official association check.
        if ("playlists".equals(type))
            return source.startsWith("cloud:p.") && source.length()>8 && libraryId(source.substring(6));
        if (!("songs".equals(type)||"albums".equals(type)||"artists".equals(type))) return false;
        if (source.startsWith("library:")) {
            try { long pid=Long.parseLong(source.substring(8));return pid!=0&&source.equals("library:"+pid); }
            catch (NumberFormatException invalid) { return false; }
        }
        return source.startsWith("cloud:")&&libraryId(source.substring(6));
    }

    static final class Scope {
        final String name, type, id;
        final boolean selected, library;
        Scope(String encoded) {
            name=encoded==null?"":encoded; type=""; id=""; selected=false; library=false;
            if (!Arrays.asList("library","downloads","cloud","cache").contains(name)) throw new IllegalArgumentException("Unsupported inventory scope");
        }
        private Scope(String name,String type,String id) {
            this.name=name;this.type=type;this.id=id;selected=true;library=type.startsWith("library-");
            String catalogType=library?type.substring(8):type;
            if (!Arrays.asList("songs","albums","artists","playlists").contains(catalogType)
                || !(library?libraryId(id):resourceId(catalogType,id))) throw new IllegalArgumentException("Invalid selected resource identity");
        }
        String catalogType() { return library?type.substring(8):type; }
        boolean tracks() { return selected && ("albums".equals(catalogType()) || "playlists".equals(catalogType())); }
    }

    static Scope scope(String value) {
        if(value!=null && value.startsWith("selected:")) {
            String[] parts=value.split(":",-1);
            if(parts.length!=3) throw new IllegalArgumentException("Invalid selected resource scope");
            return new Scope(value,parts[1],parts[2]);
        }
        return new Scope(value);
    }
    static boolean validScope(String value) { try { scope(value);return true; } catch(IllegalArgumentException e) {return false;} }

    /** Versioned phase + inner checkpoint. Old native cursors remain resumable. */
    static final class ScanCursor {
        final int phase; final String inner;
        final boolean nativeKnown;
        final int nativeCloud, nativeDownloads;
        ScanCursor(String value) {
            if(value!=null && value.startsWith("v3:")) {
                String[] parts=value.split(":",5);
                if(parts.length!=5)throw new IllegalArgumentException("Invalid native checkpoint");
                phase=Integer.parseInt(parts[1]);nativeCloud=Integer.parseInt(parts[2]);nativeDownloads=Integer.parseInt(parts[3]);nativeKnown=true;
                if(phase<0 || phase>8 || parts[4].length()>3900)throw new IllegalArgumentException("Invalid native checkpoint size");
                try{inner=new String(Base64.getUrlDecoder().decode(parts[4]),StandardCharsets.UTF_8);}catch(IllegalArgumentException e){throw new IllegalArgumentException("Invalid native checkpoint");}
                return;
            }
            nativeKnown=false;nativeCloud=nativeDownloads=0;
            if(value==null || value.isEmpty()) {phase=0;inner="";return;}
            if(!value.startsWith("v2:")) { new Cursor(value);phase=0;inner=value;return; }
            String[] parts=value.split(":",3);
            if(parts.length!=3)throw new IllegalArgumentException("Invalid scan checkpoint");
            phase=Integer.parseInt(parts[1]);
            if(phase<0 || phase>8 || parts[2].length()>7000)throw new IllegalArgumentException("Invalid scan phase");
            try {inner=new String(Base64.getUrlDecoder().decode(parts[2]),StandardCharsets.UTF_8);}
            catch(IllegalArgumentException e){throw new IllegalArgumentException("Invalid scan checkpoint");}
        }
        static String next(int phase,String inner) {
            if(phase<0 || phase>8 || inner.length()>2900)throw new IllegalArgumentException("Unbounded scan checkpoint");
            return "v2:"+phase+":"+Base64.getUrlEncoder().withoutPadding().encodeToString(inner.getBytes(StandardCharsets.UTF_8));
        }
        static String nextNative(int phase,String inner,int cloud,int downloads) {
            if(phase<0 || phase>8 || inner.length()>2900)throw new IllegalArgumentException("Unbounded native checkpoint");
            return "v3:"+phase+":"+cloud+":"+downloads+":"+Base64.getUrlEncoder().withoutPadding().encodeToString(inner.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Native collection pages may emit both PID and cloud memberships. Their
     * module-owned snapshot tail must survive a one-item page or cold restart. */
    static final class CollectionCursor {
        final String nativeCursor,snapshotCursor;
        final boolean lastNativePage;
        CollectionCursor(String value) {
            if(value==null || value.isEmpty()){nativeCursor=snapshotCursor="";lastNativePage=false;return;}
            if(value.length()>2048)throw new IllegalArgumentException("Oversized collection cursor");
            String[] parts=value.split(":",-1);
            try {
                if(parts.length==2 && parts[0].equals("c0")) {
                    nativeCursor=unpack(parts[1]);snapshotCursor="";lastNativePage=false;
                    if(nativeCursor.isEmpty())throw new IllegalArgumentException("Missing native collection cursor");
                    new Cursor(nativeCursor);return;
                }
                if(parts.length==4 && parts[0].equals("c1") && (parts[1].equals("0")||parts[1].equals("1"))) {
                    lastNativePage=parts[1].equals("1");nativeCursor=unpack(parts[2]);snapshotCursor=unpack(parts[3]);
                    if(lastNativePage!=nativeCursor.isEmpty() || !snapshotCursor.matches("[a-f0-9-]{36}:[0-9]{1,6}"))
                        throw new IllegalArgumentException("Invalid collection snapshot cursor");
                    if(!nativeCursor.isEmpty())new Cursor(nativeCursor);
                    return;
                }
            } catch(IllegalArgumentException invalid){throw new IllegalArgumentException("Invalid collection cursor");}
            throw new IllegalArgumentException("Unknown collection cursor");
        }
        static String nativePage(String next) {
            if(next==null || next.isEmpty())throw new IllegalArgumentException("Missing collection continuation");
            new Cursor(next);return "c0:"+pack(next);
        }
        static String snapshot(String next,String snapshot,boolean last) {
            String encoded="c1:"+(last?"1":"0")+":"+pack(next)+":"+pack(snapshot);
            new CollectionCursor(encoded);return encoded;
        }
        private static String pack(String value){return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));}
        private static String unpack(String value){return new String(Base64.getUrlDecoder().decode(value),StandardCharsets.UTF_8);}
    }

    static boolean requiresNetworkScan(String scope,String cursor) {
        Scope selected=scope(scope);ScanCursor page=new ScanCursor(cursor);
        return selected.selected || "cloud".equals(scope) || ("library".equals(scope) && page.phase>=2)
            || ("downloads".equals(scope) && page.phase>=1);
    }

    /** The complete inventory retains its native revision even after pagination ends. */
    static ScanCursor completedNativeCursor(String scope,String cursor) {
        Scope selected=scope(scope);int terminal;
        // Collection inventory follows every pre-existing phase. A former
        // terminal cursor cannot certify these newly required native sources.
        if("library".equals(scope))terminal=7;
        else if("downloads".equals(scope))terminal=3;
        else if("cloud".equals(scope))terminal=5;
        else if(selected.selected && selected.library)terminal=selected.tracks()?2:1;
        else return null;
        ScanCursor checkpoint=new ScanCursor(cursor);
        if(!checkpoint.nativeKnown || checkpoint.phase!=terminal || !checkpoint.inner.isEmpty())
            throw new IllegalArgumentException("Completed inventory revision is missing");
        return checkpoint;
    }

    /** Strict module-owned read request validation; never accepts arbitrary URLs or write paths. */
    static String rawReadUrl(String candidate) {
        if(candidate==null || candidate.length()>8192)throw new IllegalArgumentException("Invalid read path");
        URI uri;
        try {uri=new URI(candidate.startsWith("/")?"https://amp-api.music.apple.com"+candidate:candidate);}
        catch(Exception e){throw new IllegalArgumentException("Invalid read URI");}
        if(!"https".equals(uri.getScheme()) || !"amp-api.music.apple.com".equals(uri.getHost()) || uri.getPort()!=-1
            || uri.getRawUserInfo()!=null || uri.getRawFragment()!=null)throw new IllegalArgumentException("Read origin refused");
        String path=uri.getRawPath();
        if(path==null || path.indexOf('%')>=0 || !path.matches("/[A-Za-z0-9/._-]+") || path.contains(".."))throw new IllegalArgumentException("Read path refused");
        String[] parts=path.substring(1).split("/");
        boolean storefront=parts.length==3 && parts[0].equals("v1") && parts[1].equals("storefronts") && parts[2].matches("[a-z]{2}");
        boolean library=parts.length>=4 && parts.length<=6 && parts[0].equals("v1") && parts[1].equals("me") && parts[2].equals("library")
            && Arrays.asList("songs","albums","artists","playlists").contains(parts[3])
            && (parts.length<5 || libraryId(parts[4]))
            && (parts.length<6 || Arrays.asList("tracks","catalog").contains(parts[5]));
        boolean catalog=parts.length>=5 && parts.length<=6 && parts[0].equals("v1") && parts[1].equals("catalog") && parts[2].matches("[a-z]{2}")
            && resourceId(parts[3],parts[4]) && (parts.length<6 || "tracks".equals(parts[5]) || ("songs".equals(parts[3]) && "syllable-lyrics".equals(parts[5])));
        boolean catalogBatch=parts.length==4 && parts[0].equals("v1") && parts[1].equals("catalog")
            && parts[2].matches("[a-z]{2}") && Arrays.asList("songs","albums","artists","music-videos","playlists").contains(parts[3])
            && path.equals("/v1/catalog/"+parts[2]+"/"+parts[3]);
        boolean station=parts.length==5 && parts[0].equals("v1") && parts[1].equals("catalog") && parts[2].matches("[a-z]{2}")
            && parts[3].equals("stations") && parts[4].matches("ra\\.[1-9][0-9]{0,19}");
        boolean namesOnly=catalogBatch&&(parts[3].equals("artists")||parts[3].equals("playlists"));
        String batchInclude=catalogBatch&&parts[3].equals("songs")?"artists,albums":"artists";
        if(!storefront && !library && !catalog && !catalogBatch && !station)throw new IllegalArgumentException("Read resource refused");
        boolean lyrics=catalog && parts.length==6 && "syllable-lyrics".equals(parts[5]);
        boolean singleResource=(library || catalog || station) && parts.length==5;
        Map<String,String> query=query(uri.getRawQuery());
        boolean libraryBatch=library&&parts.length==4&&(parts[3].equals("albums")||parts[3].equals("artists"))&&query.containsKey("ids");
        for(Map.Entry<String,String> parameter:query.entrySet()) {
            String key=parameter.getKey(),value=parameter.getValue();
            boolean allowed=!singleResource && !catalogBatch && key.equals("limit") && value.matches("[1-9][0-9]{0,2}") && Integer.parseInt(value)<=100;
            allowed|=!singleResource && !catalogBatch && key.equals("offset") && value.matches("[A-Za-z0-9._~+-]{1,1024}");
            allowed|=key.equals("include") && value.equals("catalog") && library;
            allowed|=catalogBatch && !namesOnly && key.equals("include") && value.equals(batchInclude);
            allowed|=catalogBatch && key.equals("ids") && visibleCatalogIds(parts[3],value);
            allowed|=libraryBatch && key.equals("ids") && visibleLibraryIds(value);
            allowed|=key.equals("l") && !library && !tag(value).isEmpty();
            allowed|=lyrics && key.equals("extend") && value.equals("ttmlLocalizations");
            allowed|=catalog && parts.length==5 && parts[3].equals("artists") && key.equals("extend") && value.equals("artistBio");
            allowed|=lyrics && (key.equals("l[lyrics]") || key.equals("l[script]")) && value.matches("[A-Za-z0-9,-]{1,200}");
            if(!allowed || storefront)throw new IllegalArgumentException("Read query refused");
        }
        if(catalogBatch && (query.size()!=(namesOnly?2:3) || !visibleCatalogIds(parts[3],query.get("ids"))
                || tag(query.get("l")).isEmpty() || !namesOnly&&!batchInclude.equals(query.get("include"))))
            throw new IllegalArgumentException("Incomplete visible catalog batch");
        if(station && (query.size()!=1 || tag(query.get("l")).isEmpty()))
            throw new IllegalArgumentException("Missing episode language");
        if(libraryBatch&&(query.size()!=2||!visibleLibraryIds(query.get("ids"))||!"catalog".equals(query.get("include"))))
            throw new IllegalArgumentException("Incomplete visible library association batch");
        return uri.toASCIIString();
    }

    private static boolean visibleLibraryIds(String value) {
        if(value==null)return false;
        String[] ids=value.split(",",-1);if(ids.length<1||ids.length>8)return false;
        Set<String> unique=new HashSet<>();
        for(String id:ids)if(!libraryId(id)||!unique.add(id))return false;
        return true;
    }

    private static boolean visibleCatalogIds(String type,String value) {
        if(value==null)return false;
        String[] ids=value.split(",",-1);if(ids.length<1||ids.length>8)return false;
        Set<String> unique=new HashSet<>();
        for(String id:ids)if(!("playlists".equals(type)?resourceId(type,id):catalogId(id))||!unique.add(id))return false;
        return true;
    }

    static Map<String,String> query(String raw) {
        Map<String,String> result=new LinkedHashMap<>();
        if(raw==null || raw.isEmpty())return result;
        for(String part:raw.split("&",-1)) {
            int sep=part.indexOf('=');
            if(sep<1)throw new IllegalArgumentException("Invalid query");
            String key=decode(part.substring(0,sep)),value=decode(part.substring(sep+1));
            if(result.put(key,value)!=null || key.indexOf('%')>=0 || value.indexOf('%')>=0)throw new IllegalArgumentException("Duplicate or double-encoded query");
        }
        return result;
    }
    private static String decode(String value) { try {return URLDecoder.decode(value,"UTF-8");}catch(Exception e){throw new IllegalArgumentException("Invalid query encoding");} }

    /** Follow only the same collection. Server next links cannot escape the read allowlist. */
    static String nextPage(String current,String next,int requestedLimit) {
        if(next==null || next.isEmpty())return "";
        URI before=URI.create(rawReadUrl(current)),after=URI.create(rawReadUrl(next));
        if(!before.getRawPath().equals(after.getRawPath()))throw new IllegalArgumentException("Pagination changed resource");
        Map<String,String> prior=query(before.getRawQuery()),following=query(after.getRawQuery());
        String offset=following.get("offset"),old=prior.get("offset");
        if(offset==null || offset.equals(old))throw new IllegalArgumentException("Pagination did not advance");
        if(offset.matches("[0-9]{1,10}") && (old==null || old.matches("[0-9]{1,10}"))
            && Long.parseLong(offset)<=(old==null?0L:Long.parseLong(old)))throw new IllegalArgumentException("Pagination moved backwards");
        if(following.containsKey("include") && !Objects.equals(following.get("include"),prior.get("include")))throw new IllegalArgumentException("Pagination changed relationship");
        String result=before.getRawPath()+"?limit="+requestedLimit;
        if(prior.containsKey("include"))result+="&include="+prior.get("include");
        // Offset alphabet is validated by rawReadUrl; preserve raw escaping for '+' tokens.
        try {result+="&offset="+java.net.URLEncoder.encode(offset,"UTF-8");}catch(Exception e){throw new IllegalArgumentException("Invalid offset");}
        return rawReadUrl(result);
    }

    static final class RemoteCursor {
        final String url, history, token; final int page, received, total;
        RemoteCursor(String encoded,String first) {
            if(encoded==null || encoded.isEmpty()) {url=rawReadUrl(first);history="";token=UUID.randomUUID().toString();page=0;received=0;total=-1;return;}
            String[] p=encoded.split("\\n",-1);
            if(p.length!=6)throw new IllegalArgumentException("Invalid remote checkpoint");
            page=Integer.parseInt(p[0]);received=Integer.parseInt(p[1]);total=Integer.parseInt(p[2]);history=p[3];url=rawReadUrl(p[4]);token=p[5];
            if(!token.matches("[a-f0-9-]{36}"))throw new IllegalArgumentException("Invalid scan token");
            if(page<0 || page>100000 || received<0 || received>10000000 || total < -1 || total>10000000
                || !history.matches("(?:[a-f0-9]{32},){0,16}"))throw new IllegalArgumentException("Unbounded remote checkpoint");
            if(!URI.create(rawReadUrl(first)).getRawPath().equals(URI.create(url).getRawPath()))throw new IllegalArgumentException("Remote checkpoint changed resource");
        }
        String advance(String next,int count,int observedTotal,int limit) {
            if(count<0 || count>limit || observedTotal < -1 || observedTotal>10000000 || (total>=0 && observedTotal>=0 && total!=observedTotal))
                throw new IllegalArgumentException("Remote collection changed");
            int size=total>=0?total:observedTotal,seen=Math.addExact(received,count);
            String following=nextPage(url,next,limit);
            if(following.isEmpty()) {
                if(size>=0 && seen!=size)throw new IllegalArgumentException("Remote collection incomplete");
                return "";
            }
            if(count==0 || (size>=0 && seen>=size) || page>=100000)throw new IllegalArgumentException("Remote collection made no progress");
            String digest=fingerprint(following)+",";
            if(history.contains(digest) || url.equals(following))throw new IllegalArgumentException("Remote pagination loop");
            String revised=history+fingerprint(url)+",";
            if(revised.length()>16*33)revised=revised.substring(revised.length()-16*33);
            return (page+1)+"\n"+seen+"\n"+size+"\n"+revised+"\n"+following+"\n"+token;
        }
    }

    private static String fingerprint(String value) {
        try {
            byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder text=new StringBuilder();
            for(int i=0;i<16;i++)text.append(String.format(java.util.Locale.ROOT,"%02x",hash[i]&255));
            return text.toString();
        } catch(java.security.NoSuchAlgorithmException e) {throw new AssertionError(e);}
    }

    static boolean explicitSubscription(int nativeEndpoint,long nativeCatalogId,String modelCatalogId) {
        // PlaybackEndpointType.SUBSCRIPTION is 3. The native converter also falls back
        // from UNKNOWN to 3, so callers must supply the raw native endpoint selector.
        return nativeEndpoint==3 && nativeCatalogId>0 && Long.toString(nativeCatalogId).equals(modelCatalogId);
    }

    static final class Cursor {
        final int offset, cloud, downloads;
        final boolean fresh;
        Cursor(String encoded) {
            fresh = encoded == null || encoded.isEmpty();
            if (fresh) { offset=0; cloud=0; downloads=0; return; }
            String[] parts=encoded.split(":",-1);
            if(parts.length!=3) throw new IllegalArgumentException("Invalid inventory checkpoint");
            offset=Integer.parseInt(parts[0]); cloud=Integer.parseInt(parts[1]); downloads=Integer.parseInt(parts[2]);
            if(offset<0 || offset>10000000) throw new IllegalArgumentException("Invalid inventory offset");
        }
        boolean matches(int currentCloud, int currentDownloads) { return fresh || (cloud==currentCloud && downloads==currentDownloads); }
        static String next(int offset, int cloud, int downloads) {
            if(offset<0 || offset>10000000) throw new IllegalArgumentException("Inventory limit exceeded");
            return offset+":"+cloud+":"+downloads;
        }
    }
}
