package cn.cxits.amenhancer;
import java.util.*;import java.io.IOException;
public final class ContentLanguageFieldResolverTests {
    static int checks,reads,errors,audits;static boolean current=true;
    static void check(boolean v,String why){checks++;if(!v)throw new AssertionError(why);}
    static ContentLanguageFieldResolver.Relation rel(String type,String id,String name){return new ContentLanguageFieldResolver.Relation(true,Collections.singletonList(new ContentLanguageFieldResolver.Link(type,id,name)));}
    static ContentLanguageFieldResolver.Resource song(String title,String artist,String album,ContentLanguageFieldResolver.Relation artists,ContentLanguageFieldResolver.Relation albums){return new ContentLanguageFieldResolver.Resource("songs","100",title,artist,album,"",artists,albums);}
    static ContentLanguageFieldResolver.Resource artist(String id,String title,String bio){return new ContentLanguageFieldResolver.Resource("artists",id,title,"","",bio,null,null);}
    static ContentLanguageFieldResolver.Selection run(ContentLanguageFieldResolver.Resource a,ContentLanguageFieldResolver.Resource b,ContentLanguageFieldResolver.Related reader)throws Exception{
        return ContentLanguageFieldResolver.resolve(a,b,reader,(f,e)->{if(e instanceof java.util.concurrent.CancellationException)throw e;errors++;},()->{if(!current)throw new java.util.concurrent.CancellationException();},(f,s,c)->{audits++;check(!s.contains("Li Ronghao"),"no title in diagnostic state");});
    }
    public static void main(String[] args)throws Exception {
        String cn="\u674e\u8363\u6d69";
        ContentLanguageFieldResolver.Relation a=rel("artists","1","Li Ronghao"),b=rel("artists","1",cn),al=rel("albums","2","English Album"),bl=rel("albums","2","\u4e2d\u6587\u4e13\u8f91");
        ContentLanguageFieldResolver.Resource source=song("Only English Title","Li Ronghao","English Album",a,al),target=song("Only English Title","Li Ronghao","English Album",b,bl);
        ContentLanguageFieldResolver.Related noRead=(t,i,l)->{reads++;throw new AssertionError("included relationship needs no HTTP");};
        ContentLanguageFieldResolver.Selection s=run(source,target,noRead);
        check(s.artist.equals(cn),"artist localized even when song title has no translated name");check(s.album.equals("\u4e2d\u6587\u4e13\u8f91"),"album independently localized");check(!s.retryable&&reads==0,"included official names avoid extra requests");check(target.title.equals("Only English Title"),"title and resource never replaced");
        s=run(song("Only English Title","Li Ronghao feat. Guest","English Album",a,al),target,noRead);check(s.artist.equals("Li Ronghao")&&s.artistState.equals("SOURCE_CREDIT_NOT_CANONICAL"),"featured credit is not collapsed");
        s=run(source,song("Only English Title","special billing","English Album",b,bl),noRead);check(s.artist.equals("special billing"),"target-specific credit preserved");
        s=run(source,song("Only English Title","Li Ronghao","English Album",rel("artists","9",cn),bl),noRead);check(s.artistState.equals("RELATION_IDENTITY_CHANGED"),"different artist ID rejected");
        ContentLanguageFieldResolver.Relation multi=new ContentLanguageFieldResolver.Relation(true,Arrays.asList(new ContentLanguageFieldResolver.Link("artists","1",cn),new ContentLanguageFieldResolver.Link("artists","3","Other")));
        s=run(source,song("Only English Title","Li Ronghao","English Album",multi,bl),noRead);check(s.artistState.equals("RELATION_NOT_SINGLE_COMPLETE"),"multiple credits never guessed");
        s=run(source,song("Only English Title","Li Ronghao","English Album",new ContentLanguageFieldResolver.Relation(false,b.links),bl),noRead);check(s.artistState.equals("RELATION_NOT_SINGLE_COMPLETE"),"paged relationship is not treated complete");
        ContentLanguageFieldResolver.Resource missing=song("Only English Title","Li Ronghao","English Album",rel("artists","1",""),bl);
        s=run(source,missing,(t,i,l)->{reads++;return artist("1",cn,"");});check(s.artist.equals(cn)&&reads==1,"identifier-only relationship is independently resolved");
        s=run(source,missing,(t,i,l)->artist("9",cn,""));check(s.artistState.equals("RELATED_IDENTITY_MISMATCH"),"wrong response identity refused");
        s=run(source,missing,(t,i,l)->{throw new IOException("synthetic unavailable");});check(s.artistState.equals("FAILED")&&s.retryable,"failure is retryable");check(s.album.equals("\u4e2d\u6587\u4e13\u8f91"),"artist request failure does not suppress album result");
        s=run(artist("1","Li Ronghao","Official original"),artist("1",cn,"\u5b98\u65b9\u4ecb\u7ecd"),noRead);check(!s.biography.isEmpty()&&s.biographyBaselines.size()==2,"official biography retains both authorized original digests");check(s.biographyBaselines.contains(ContentLanguageFieldResolver.digest("Official original")),"original bio proof preserved");check(!s.biographyBaselines.contains(ContentLanguageFieldResolver.digest("User edited")),"custom biography not authorized");
        s=run(artist("1","Li Ronghao","Original"),artist("1",cn,""),noRead);check(s.biography.isEmpty()&&s.biographyState.equals("TARGET_NOT_PRESENT"),"no target biography keeps host original");
        s=run(artist("1","Li Ronghao",""),artist("1",cn,"Official"),noRead);check(s.biographyBaselines.contains(ContentLanguageFieldResolver.digest("")),"proven absent original may gain official biography");
        ContentLanguageFieldResolver.Resource unchangedInline=song("Only English Title","Li Ronghao","English Album",a,bl);
        int[] canonicalReads={0};
        ContentLanguageFieldResolver.Related canonical=(t,i,l)->{canonicalReads[0]++;check(t.equals("artists")&&i.equals("1"),"canonical fallback requests the exact linked artist identity");return artist("1",l?cn:"Li Ronghao","");};
        s=run(source,unchangedInline,canonical);
        check(s.artist.equals(cn),"unchanged inline artist name must consult the independently localized official resource");
        check(canonicalReads[0]==2&&s.artistState.equals("LINKED_OFFICIAL_RESPONSE")&&!s.retryable,"canonical source and target are both verified once");
        check(unchangedInline.title.equals("Only English Title")&&s.album.equals("\u4e2d\u6587\u4e13\u8f91"),"canonical artist fallback does not replace song title or unrelated album result");
        s=run(source,unchangedInline,(t,i,l)->artist(l?"9":"1",l?cn:"Li Ronghao",""));
        check(s.artist.equals("Li Ronghao")&&s.artistState.equals("RELATED_IDENTITY_MISMATCH"),"wrong canonical target identity cannot supply an artist name");
        s=run(source,unchangedInline,(t,i,l)->artist(l?"1":"9",l?cn:"Li Ronghao",""));
        check(s.artistState.equals("RELATED_IDENTITY_MISMATCH"),"wrong canonical source identity cannot authorize unchanged inline credit");
        ContentLanguageFieldResolver.Relation billed=rel("artists","1","Li Ronghao feat. Guest");
        s=run(song("Only English Title","Li Ronghao feat. Guest","English Album",billed,al),song("Only English Title","Li Ronghao feat. Guest","English Album",billed,bl),canonical);
        check(s.artist.equals("Li Ronghao feat. Guest")&&s.artistState.equals("SOURCE_CREDIT_NOT_CANONICAL"),"canonical fallback must not collapse a featured inline credit into the primary artist");
        s=run(source,unchangedInline,(t,i,l)->{if(l)throw new IOException("synthetic canonical target unavailable");return artist("1","Li Ronghao","");});
        check(s.artist.equals("Li Ronghao")&&s.artistState.equals("FAILED")&&s.retryable,"canonical target transport failure preserves credit and is retryable");
        check(s.album.equals("\u4e2d\u6587\u4e13\u8f91"),"canonical artist transport failure still processes the album field");
        s=run(source,unchangedInline,(t,i,l)->artist("1","Li Ronghao",""));
        check(s.artist.equals("Li Ronghao")&&s.artistState.equals("PRESERVED_OFFICIAL_CREDIT")&&!s.retryable,"same canonical official text is retained without inventing a translation");
        s=run(source,song("Only English Title","Li Ronghao","English Album",b,al),(t,i,l)->new ContentLanguageFieldResolver.Resource("albums","2",l?"\u4e2d\u6587\u4e13\u8f91":"English Album","Li Ronghao","","",null,null));
        check(s.album.equals("\u4e2d\u6587\u4e13\u8f91")&&s.artist.equals(cn),"same-ID canonical album fallback retains its release and independently resolved artist");
        try{run(source,unchangedInline,(t,i,l)->{current=false;return artist("1","Li Ronghao","");});throw new AssertionError("canonical response crossed a cancelled generation");}catch(java.util.concurrent.CancellationException expected){checks++;}finally{current=true;}
        current=false;try{run(source,target,noRead);throw new AssertionError();}catch(java.util.concurrent.CancellationException expected){checks++;}finally{current=true;}
        try{run(source,missing,(t,i,l)->{throw new java.util.concurrent.CancellationException();});throw new AssertionError("cancelled related request was swallowed");}catch(java.util.concurrent.CancellationException expected){checks++;}
        try{run(source,new ContentLanguageFieldResolver.Resource("albums","100","t","a","","",a,null),noRead);throw new AssertionError();}catch(IllegalArgumentException expected){checks++;}
        try{new ContentLanguageFieldResolver.Relation(true,Arrays.asList(a.links.get(0),a.links.get(0)));throw new AssertionError();}catch(IllegalArgumentException expected){checks++;}
        try{artist("1",cn,new String(new char[16385]));throw new AssertionError();}catch(IllegalArgumentException expected){checks++;}
        try{artist("../1",cn,"");throw new AssertionError();}catch(IllegalArgumentException expected){checks++;}
        check(source.bytes()>0&&target.bytes()<100000,"parsed resource accounting is bounded");
        System.out.println("Content field resolver: "+checks+" assertions; synthetic identities only; no device or HTTP acceptance");
    }
}
