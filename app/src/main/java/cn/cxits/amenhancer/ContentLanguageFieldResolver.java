package cn.cxits.amenhancer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Official display-only supplements. Never guesses artists from a title, ISRC,
 * fuzzy text or language-script heuristics. A song title may legitimately remain
 * unchanged while the independently identified artist has a localized name. */
final class ContentLanguageFieldResolver {
    static final int MAX_NAME=4096, MAX_BIO=16384, MAX_LINKS=8;
    interface Related { Resource load(String type,String id,boolean target) throws Exception; }
    interface Failure { void report(String field,Exception failure) throws Exception; }
    interface Current { void check() throws Exception; }
    interface Audit { void field(String field,String state,boolean changed); }
    static final class Link {
        final String type,id,name;
        Link(String type,String id,String name) {
            if(!valid(type,id))throw new IllegalArgumentException("Invalid official relationship identity");
            this.type=type;this.id=id;this.name=text(name,MAX_NAME);
        }
    }
    static final class Relation {
        static final Relation MISSING=new Relation(false,Collections.emptyList());
        final boolean complete;
        final List<Link> links;
        Relation(boolean complete,List<Link> values) {
            if(values==null||values.size()>MAX_LINKS)throw new IllegalArgumentException("Unbounded official relationship");
            LinkedHashSet<String> seen=new LinkedHashSet<>();
            for(Link link:values)if(link==null||!seen.add(link.type+":"+link.id))throw new IllegalArgumentException("Ambiguous official relationship");
            this.complete=complete;links=Collections.unmodifiableList(new ArrayList<>(values));
        }
        Link single(String type) {return complete&&links.size()==1&&links.get(0).type.equals(type)?links.get(0):null;}
    }
    static final class Resource {
        final String type,id,title,artist,album,biography,editorial;
        final Relation artists,albums;
        Resource(String type,String id,String title,String artist,String album,String biography,Relation artists,Relation albums) {
            this(type,id,title,artist,album,biography,artists,albums,"");
        }
        Resource(String type,String id,String title,String artist,String album,String biography,Relation artists,Relation albums,String editorial) {
            if(!valid(type,id))throw new IllegalArgumentException("Invalid official resource identity");
            this.type=type;this.id=id;this.title=text(title,MAX_NAME);this.artist=text(artist,MAX_NAME);
            this.album=text(album,MAX_NAME);this.biography=text(biography,MAX_BIO);this.editorial=text(editorial,MAX_BIO);
            if(this.title.isEmpty())throw new IllegalArgumentException("Missing official resource name");
            this.artists=artists==null?Relation.MISSING:artists;this.albums=albums==null?Relation.MISSING:albums;
            if(!type.equals("artists")&&!this.biography.isEmpty())throw new IllegalArgumentException("Biography attached to wrong resource type");
            if(!this.editorial.isEmpty()&&!type.equals("albums")&&!type.equals("playlists")&&!type.equals("stations"))
                throw new IllegalArgumentException("Editorial attached to wrong resource type");
        }
        boolean names(String title,String artist,String album) {
            return Objects.equals(this.title,title)&&Objects.equals(this.artist,artist)&&Objects.equals(this.album,album);
        }
        int bytes() {
            int n=256+2*(type.length()+id.length()+title.length()+artist.length()+album.length()+biography.length()+editorial.length());
            for(Relation relation:new Relation[]{artists,albums})for(Link link:relation.links)n+=96+2*(link.id.length()+link.name.length());
            return n;
        }
    }
    static final class Selection {
        String artist,album,biography="",editorial="";
        String artistState="NOT_APPLICABLE",albumState="NOT_APPLICABLE",biographyState="NOT_APPLICABLE",editorialState="NOT_APPLICABLE";
        boolean retryable;
        final Set<String> biographyBaselines=new LinkedHashSet<>();
        final Set<String> editorialBaselines=new LinkedHashSet<>();
        Selection(Resource target){artist=target.artist;album=target.album;}
    }
    static final class ReadNeed {
        final String type,id;final boolean target;
        ReadNeed(String type,String id,boolean target){this.type=type;this.id=id;this.target=target;}
    }
    /** Only the adapter's explicitly classified HTTP 404 may supply this
     * terminal absence. Incomplete documents and transient failures cannot. */
    static final class OfficialNotFound extends Exception {}
    /** Exactly the canonical reads the resolver can request; no new relationship or display authority. */
    static List<ReadNeed> relatedReads(Resource source,Resource target) {
        if(!source.type.equals(target.type)||!source.id.equals(target.id))throw new IllegalArgumentException("Owner identity changed");
        List<ReadNeed> reads=new ArrayList<>();
        for(boolean selected:new boolean[]{false,true}) {
            if(artistRelationship(source.type))
                relatedRead(reads,source.artists,target.artists,"artists",source.artist,target.artist,selected);
            if(source.type.equals("songs"))relatedRead(reads,source.albums,target.albums,"albums",source.album,target.album,selected);
        }
        return Collections.unmodifiableList(reads);
    }
    private static void relatedRead(List<ReadNeed> reads,Relation from,Relation to,String type,String sourceCredit,String targetCredit,boolean target) {
        Link original=from.single(type),selected=to.single(type);
        if(original==null||selected==null||!original.id.equals(selected.id))return;
        Link chosen=target?selected:original;
        if(chosen.name.isEmpty()||canonicalPair(original,selected,sourceCredit,targetCredit))reads.add(new ReadNeed(type,chosen.id,target));
    }
    private static boolean canonicalPair(Link original,Link selected,String sourceCredit,String targetCredit) {
        return !original.name.isEmpty()&&!selected.name.isEmpty()&&original.name.equals(selected.name)&&sourceCredit.equals(targetCredit);
    }
    private ContentLanguageFieldResolver(){}
    static boolean valid(String type,String id) {
        if("playlists".equals(type))return id!=null&&id.matches("pl\\.[A-Za-z0-9_-]{1,125}");
        if("stations".equals(type))return id!=null&&id.matches("ra\\.[1-9][0-9]{0,19}");
        return ("songs".equals(type)||"albums".equals(type)||"artists".equals(type)||"music-videos".equals(type))
            &&id!=null&&id.matches("[1-9][0-9]{0,19}");
    }
    static boolean artistRelationship(String type) {
        return "songs".equals(type)||"albums".equals(type)||"music-videos".equals(type);
    }
    static String text(String value,int max) {
        if(value==null)return "";
        if(value.length()>max||value.indexOf('\0')>=0)throw new IllegalArgumentException("Invalid bounded official field");
        return value;
    }
    static String digest(String value) {
        try {byte[] bytes=MessageDigest.getInstance("SHA-256").digest(text(value,MAX_BIO).getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder(64);for(byte b:bytes)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return out.toString();}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    /** Both owner documents have already been identity- and whole-name-verified by
     * the caller. A failed related read never discards the other valid fields. */
    static Selection resolve(Resource source,Resource target,Related related,Failure failures,Current current,Audit audit)throws Exception {
        return resolveAvailable(source,target,related,failures,current,audit,true,true);
    }
    /** A visible continuation may publish a completed independent relation pair.
     * Pending pairs retain owner credits and never become a missing-field verdict. */
    static Selection resolveAvailable(Resource source,Resource target,Related related,Failure failures,Current current,Audit audit,
            boolean artistReady,boolean albumReady)throws Exception {
        if(!source.type.equals(target.type)||!source.id.equals(target.id))throw new IllegalArgumentException("Owner identity changed");
        current.check();Selection out=new Selection(target);
        if(artistRelationship(source.type)&&!artistReady){out.artistState="PENDING";out.retryable=true;}
        if(artistRelationship(source.type)&&artistReady) {
            try {out.artist=linkedName(source.artists,target.artists,"artists",source.artist,target.artist,related,current);
                out.artistState=out.artist.equals(target.artist)?"PRESERVED_OFFICIAL_CREDIT":"LINKED_OFFICIAL_RESPONSE";}
            catch(Rejected unavailable){out.artistState=unavailable.reason;}
            catch(OfficialNotFound unavailable){out.artistState="OFFICIAL_NOT_FOUND";}
            catch(Exception failure){failures.report("artist",failure);out.artistState="FAILED";out.retryable=true;}
            current.check();audit.field("artist",out.artistState,!out.artist.equals(target.artist));
        }
        if(source.type.equals("songs")&&!albumReady){out.albumState="PENDING";out.retryable=true;}
        if(source.type.equals("songs")&&albumReady) {
            try {out.album=linkedName(source.albums,target.albums,"albums",source.album,target.album,related,current);
                out.albumState=out.album.equals(target.album)?"PRESERVED_OFFICIAL_CREDIT":"LINKED_OFFICIAL_RESPONSE";}
            catch(Rejected unavailable){out.albumState=unavailable.reason;}
            catch(OfficialNotFound unavailable){out.albumState="OFFICIAL_NOT_FOUND";}
            catch(Exception failure){failures.report("album",failure);out.albumState="FAILED";out.retryable=true;}
            current.check();audit.field("album",out.albumState,!out.album.equals(target.album));
        }
        if(source.type.equals("albums")) {
            if(target.editorial.isEmpty())out.editorialState="TARGET_NOT_PRESENT";
            else {
                out.editorial=target.editorial;out.editorialBaselines.add(digest(source.editorial));out.editorialBaselines.add(digest(target.editorial));
                out.editorialState=source.editorial.equals(target.editorial)?"SAME_OFFICIAL_TEXT":"OFFICIAL_RESPONSE";
            }
            current.check();audit.field("editorial",out.editorialState,!target.editorial.isEmpty()&&!target.editorial.equals(source.editorial));
        }
        if(source.type.equals("artists")) {
            if(target.biography.isEmpty())out.biographyState="TARGET_NOT_PRESENT";
            else {
                out.biography=target.biography;out.biographyBaselines.add(digest(source.biography));out.biographyBaselines.add(digest(target.biography));
                out.biographyState=source.biography.equals(target.biography)?"SAME_OFFICIAL_TEXT":"OFFICIAL_RESPONSE";
            }
            current.check();audit.field("biography",out.biographyState,!target.biography.isEmpty()&&!target.biography.equals(source.biography));
        }
        current.check();return out;
    }
    private static String linkedName(Relation from,Relation to,String type,String sourceCredit,String targetCredit,Related reader,Current current)throws Exception {
        Link original=from.single(type),selected=to.single(type);
        if(original==null||selected==null)throw new Rejected("RELATION_NOT_SINGLE_COMPLETE");
        if(!original.id.equals(selected.id))throw new Rejected("RELATION_IDENTITY_CHANGED");
        String sourceName=name(original,false,reader,current),targetName=name(selected,true,reader,current);
        if(canonicalPair(original,selected,sourceCredit,targetCredit)){
            // Embedded relationship names can remain in the owner's old language
            // while the same related resource has an official localized name.
            // Both complete canonical documents still have to identify this exact
            // relation, and the full credit guards below remain authoritative.
            sourceName=canonicalName(original,false,reader,current);
            targetName=canonicalName(selected,true,reader,current);
        }
        if(sourceName.isEmpty()||targetName.isEmpty())throw new Rejected("RELATED_NAME_NOT_PRESENT");
        // Never collapse a collaboration, featured credit or song-specific billing
        // into one artist merely because the server returned a primary relation.
        if(!sourceCredit.equals(sourceName))throw new Rejected("SOURCE_CREDIT_NOT_CANONICAL");
        if(!targetCredit.equals(sourceCredit)&&!targetCredit.equals(targetName))throw new Rejected("TARGET_CREDIT_DIFFERS");
        current.check();return targetName;
    }
    private static String name(Link link,boolean target,Related reader,Current current)throws Exception {
        if(!link.name.isEmpty())return link.name;
        return canonicalName(link,target,reader,current);
    }
    private static String canonicalName(Link link,boolean target,Related reader,Current current)throws Exception {
        current.check();Resource resource=reader.load(link.type,link.id,target);current.check();
        if(resource==null||!link.type.equals(resource.type)||!link.id.equals(resource.id))throw new Rejected("RELATED_IDENTITY_MISMATCH");
        return resource.title;
    }
    private static final class Rejected extends Exception {
        final String reason;Rejected(String reason){super(reason);this.reason=reason;}
    }
}
