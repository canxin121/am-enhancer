package cn.cxits.amenhancer;

import java.lang.reflect.*;
import org.json.*;
import fixture.*;
import cn.cxits.amenhancer.ContentLanguageCache.*;

/** Exercises production HostSource with synthetic official responses only. */
public final class ContentLanguageFieldIntegrationTests {
    static int checks;
    static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    static void set(Class<?> owner,String name,Object value)throws Exception{Field f=owner.getDeclaredField(name);f.setAccessible(true);f.set(null,value);}
    static JSONObject entity(String type,String id,String title,String artist,String album){
        return new JSONObject().put("type",type).put("id",id).put("attributes",new JSONObject().put("name",title).put("artistName",artist).put("albumName",album));
    }
    static JSONObject relation(String type,String id){return new JSONObject().put("data",new JSONArray().put(new JSONObject().put("type",type).put("id",id)));}
    static JSONObject song(String artistId){return entity("songs","100","Only English Title","Li Ronghao","English Album").put("relationships",new JSONObject().put("artists",relation("artists",artistId)).put("albums",relation("albums","2")));}
    static JSONObject inlineSong(String name){return song("1").put("relationships",new JSONObject().put("artists",new JSONObject().put("data",new JSONArray().put(entity("artists","1",name,"","")))).put("albums",relation("albums","2")));}
    static void raw(String type,String id,String language,JSONObject entity){raw(type,id,language,entity,false);}
    static void raw(String type,String id,String language,JSONObject entity,boolean biography){
        ContentLanguageInventoryFixtureTests.raw("/v1/catalog/us/"+type+"/"+id+"?l="+language+(biography?"&extend=artistBio":""),new JSONObject().put("data",new JSONArray().put(entity)));
    }
    static ContentLanguageHostSource source(){return new ContentLanguageHostSource(ContentLanguageFieldIntegrationTests.class.getClassLoader(),"synthetic-field-salt");}
    static Result withExtra(Result value,Extra extra){return new Result(value.outcome,value.catalogId,value.storefront,value.requestedLanguage,value.actualLanguage,
        value.title,value.artist,value.album,value.provenance,value.resourceType,value.displayStorefront,extra);}
    static void definitiveMissing()throws Exception{
        Class<?> owner=ContentLanguageHostSource.class;Field profiles=owner.getDeclaredField("PROFILES");profiles.setAccessible(true);
        set(owner,"profile",((Object[])profiles.get(null))[0]);set(owner,"api",new s8.F());set(owner,"accountHooksReady",true);
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        for(String language:new String[]{"en-US","zh-Hans"}){
            Server.typed.put("songs/100:"+language,new Response(new Response.Entity("songs","100","Only English Title","Li Ronghao","English Album")));
            raw("songs","100",language,song("1"));
            raw("artists","1",language,entity("artists","1",language.equals("en-US")?"Li Ronghao":"中文艺人","",""));
            raw("albums","2",language,entity("albums","2",language.equals("en-US")?"English Album":"中文专辑","Li Ronghao",""));
        }
        Item item=new Item("catalog:songs:100","100","us",false,false,"Only English Title","Li Ronghao","English Album");
        Result complete=source().fetch(item,"zh-Hans",false);
        check(complete.artist.equals("中文艺人")&&complete.album.equals("中文专辑")&&!complete.extra.retryable,"initial complete related names are independently reliable");
        String noData=ContentLanguageInventoryFixtureTests.document(new JSONObject().put("data",new JSONArray()));
        String noName=ContentLanguageInventoryFixtureTests.document(new JSONObject().put("data",new JSONArray().put(new JSONObject().put("type","artists").put("id","1").put("attributes",new JSONObject()))));
        for(String mode:new String[]{"artist404","album404","artist404_album500","album404_artist500","owner404","missing_data","missing_name"}){
            Server.onRawInvoke=(url,callback,response)->{
                if(!url.contains("l=zh-Hans"))return response;
                if(url.contains("/songs/100?")&&mode.equals("owner404"))return new A8.b(404,"PRIVATE_BODY_NOT_LOGGED");
                if(url.contains("/artists/1?")){
                    if(mode.startsWith("artist404"))return new A8.b(404,"PRIVATE_BODY_NOT_LOGGED");
                    if(mode.equals("album404_artist500"))return new A8.b(500,"PRIVATE_BODY_NOT_LOGGED");
                    if(mode.equals("missing_data"))return noData;if(mode.equals("missing_name"))return noName;
                }
                if(url.contains("/albums/2?")){
                    if(mode.startsWith("album404"))return new A8.b(404,"PRIVATE_BODY_NOT_LOGGED");
                    if(mode.equals("artist404_album500"))return new A8.b(500,"PRIVATE_BODY_NOT_LOGGED");
                }
                return response;
            };
            Result missing;try{missing=source().fetch(item,"zh-Hans",false);}finally{Server.onRawInvoke=null;}
            boolean retry=mode.contains("500")||mode.startsWith("missing_");
            boolean artistAbsent=mode.startsWith("artist404")||mode.equals("owner404"),albumAbsent=mode.startsWith("album404")||mode.equals("owner404");
            check(missing.hasDisplay()&&missing.extra.retryable==retry,"only classified 404 ends optional retries; other failures remain retryable: "+mode);
            if(artistAbsent)check(missing.extra.artistState.equals("OFFICIAL_NOT_FOUND"),"explicit related/owner artist absence has a distinct terminal state");
            if(albumAbsent)check(missing.extra.albumState.equals("OFFICIAL_NOT_FOUND"),"explicit related/owner album absence has a distinct terminal state");
            java.io.File directory=java.nio.file.Files.createTempDirectory("terminal-fields-"+mode+"-").toFile();String account=ContentLanguageCache.digest("terminal-fields-"+mode);
            try(Store store=new Store(directory,ContentLanguageCache.DEFAULT_LIMIT)){
                Job job=store.begin(account,"zh-Hans",1,"selected:songs:100",false);store.activate(job,item,complete,t->true);
                // Previously reliable values may live in an overall partial
                // entry; this exercises the actual Store retention boundary.
                Extra partial=new Extra(Extra.VERSION,true,"",java.util.Collections.emptySet(),"LINKED_OFFICIAL_RESPONSE","FAILED","NOT_APPLICABLE");
                store.activate(job,item,withExtra(complete,partial),t->true);store.activate(job,item,missing,t->true);
            }
            try(Store store=new Store(directory,ContentLanguageCache.DEFAULT_LIMIT)){
                Entry cold=store.load(account,"zh-Hans").get(item.identityKey());
                check(cold!=null&&cold.acceptsItem(item)&&cold.allowsSource(item.sourceId)&&cold.field("artist",item.originalArtist).equals("中文艺人")&&cold.field("album",item.originalAlbum).equals("中文专辑"),
                    "cold guarded field projection retains both reliable Chinese values across mixed failures: "+mode);
                check(cold.extra.retryable==retry&&source().needsRefresh(cold)==retry,"terminal retention does not restart retries, while the independent transient field still does: "+mode);
                if(artistAbsent)check(cold.extra.artistState.equals("OFFICIAL_NOT_FOUND_RETAINED"),"retained artist preserves explicit absence rather than transient failure");
                if(albumAbsent)check(cold.extra.albumState.equals("OFFICIAL_NOT_FOUND_RETAINED"),"retained album preserves explicit absence rather than transient failure");
            }
        }
        for(String type:new String[]{"artists","albums"}){
            String id=type.equals("artists")?"9":"8",original="Original "+type,target="中文"+type,oldText="<p>Original text</p>",translated="<p>官方中文介绍</p>";
            for(String language:new String[]{"en-US","zh-Hans"}){
                String title=language.equals("en-US")?original:target,text=language.equals("en-US")?oldText:translated;
                Server.typed.put(type+"/"+id+":"+language,new Response(new Response.Entity(type,id,title,"","")));
                JSONObject doc=entity(type,id,title,"","");
                if(type.equals("artists"))doc.getJSONObject("attributes").put("artistBio",text);
                else doc.getJSONObject("attributes").put("editorialNotes",new JSONObject().put("standard",text));
                raw(type,id,language,doc,type.equals("artists"));
            }
            Item ownerItem=new Item("catalog:"+type+":"+id,id,"us",false,false,original,"","",type);Result prior=source().fetch(ownerItem,"zh-Hans",false);
            Server.onRawInvoke=(url,callback,response)->url.contains("/"+type+"/"+id+"?")&&url.contains("l=zh-Hans")?new A8.b(404,"PRIVATE_BODY_NOT_LOGGED"):response;
            Result missing;try{missing=source().fetch(ownerItem,"zh-Hans",false);}finally{Server.onRawInvoke=null;}
            check(missing.hasDisplay()&&!missing.extra.retryable,"an explicitly missing optional owner document retains its independently verified primary name");
            java.io.File directory=java.nio.file.Files.createTempDirectory("terminal-text-").toFile();String account=ContentLanguageCache.digest("terminal-text-"+type);
            try(Store store=new Store(directory,ContentLanguageCache.DEFAULT_LIMIT)){
                Job job=store.begin(account,"zh-Hans",1,"selected:"+type+":"+id,false);store.activate(job,ownerItem,prior,t->true);store.activate(job,ownerItem,missing,t->true);
            }
            try(Store store=new Store(directory,ContentLanguageCache.DEFAULT_LIMIT)){
                Entry cold=store.load(account,"zh-Hans").get(ownerItem.identityKey());
                String actual=type.equals("artists")?cold.extra.projectBiography(oldText):cold.extra.projectEditorial(oldText);
                String unrelated=type.equals("artists")?cold.extra.projectBiography("Other text"):cold.extra.projectEditorial("Other text");
                check(actual.equals(translated)&&unrelated.equals("Other text")&&!cold.extra.retryable,
                    "cold optional text projection retains both the verified text and its exact baseline hashes without broadening authority");
            }
        }
    }
    public static void main(String[] args)throws Exception {
        if(args.length>0&&args[0].equals("definitive_missing")){definitiveMissing();System.out.println("Explicit HTTP 404 optional fields: "+checks+" source/store/projection assertions");return;}
        Class<?> owner=ContentLanguageHostSource.class;Field profiles=owner.getDeclaredField("PROFILES");profiles.setAccessible(true);
        set(owner,"profile",((Object[])profiles.get(null))[0]);set(owner,"api",new s8.F());set(owner,"accountHooksReady",true);
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        Server.typed.put("songs/100:en-US",new Response(new Response.Entity("songs","100","Only English Title","Li Ronghao","English Album")));
        Server.typed.put("songs/100:zh-Hans",new Response(new Response.Entity("songs","100","Only English Title","Li Ronghao","English Album")));
        raw("songs","100","en-US",song("1"));raw("songs","100","zh-Hans",song("1"));
        raw("artists","1","en-US",entity("artists","1","Li Ronghao","",""));
        raw("artists","1","zh-Hans",entity("artists","1","\u674e\u8363\u6d69","",""));
        raw("albums","2","en-US",entity("albums","2","English Album","Li Ronghao",""));
        raw("albums","2","zh-Hans",entity("albums","2","\u4e2d\u6587\u4e13\u8f91","Li Ronghao",""));
        Item item=new Item("catalog:songs:100","100","us",false,false,"Only English Title","Li Ronghao","English Album");
        Result result=source().fetch(item,"zh-Hans",false);
        check(result.artist.equals("\u674e\u8363\u6d69"),"production artist must localize independently while the official song title stays English");
        check(result.title.equals("Only English Title")&&result.album.equals("\u4e2d\u6587\u4e13\u8f91"),"title and album remain independent");
        check(result.outcome==Outcome.SUPPORTED_RESPONSE&&result.actualLanguage.isEmpty(),"response does not claim field language verification");
        check(result.extra.version==Extra.VERSION&&!result.extra.retryable,"supplemental payload is complete and versioned");
        raw("songs","100","en-US",inlineSong("Li Ronghao"));raw("songs","100","zh-Hans",inlineSong("Li Ronghao"));
        result=source().fetch(item,"zh-Hans",false);
        check(result.artist.equals("\u674e\u8363\u6d69")&&result.extra.artistState.equals("LINKED_OFFICIAL_RESPONSE"),"production unchanged inline credit must consult same-ID canonical source and target resources");
        check(result.title.equals("Only English Title")&&result.album.equals("\u4e2d\u6587\u4e13\u8f91")&&!result.extra.retryable,"canonical fallback preserves owner edition, title and independent album result");
        raw("artists","1","en-US",entity("artists","9","Wrong person","",""));result=source().fetch(item,"zh-Hans",false);
        check(result.artist.equals("Li Ronghao")&&result.extra.retryable,"production canonical source identity failure preserves reliable fields and remains retryable");
        raw("artists","1","en-US",entity("artists","1","Li Ronghao","",""));
        raw("songs","100","en-US",song("1"));
        raw("songs","100","zh-Hans",song("9"));result=source().fetch(item,"zh-Hans",false);
        check(result.artist.equals("Li Ronghao")&&result.extra.artistState.equals("RELATION_IDENTITY_CHANGED"),"mismatched artist relationship is refused");
        check(result.album.equals("\u4e2d\u6587\u4e13\u8f91"),"artist mismatch does not suppress independent album");
        raw("songs","100","zh-Hans",song("1"));raw("artists","1","zh-Hans",entity("artists","9","Wrong person","",""));
        result=source().fetch(item,"zh-Hans",false);
        check(result.artist.equals("Li Ronghao")&&result.extra.retryable,"wrong related response identity cannot supply a name");
        check(result.album.equals("\u4e2d\u6587\u4e13\u8f91"),"artist endpoint failure does not suppress valid album");
        Item custom=new Item("catalog:songs:100","100","us",false,false,"Personal Title","Li Ronghao","English Album");
        check(source().fetch(custom,"zh-Hans",false).outcome==Outcome.CUSTOM_PRESERVED,"relationship supplement cannot bypass whole original-name proof");
        raw("artists","1","zh-Hans",entity("artists","1","\u674e\u8363\u6d69","",""));
        raw("songs","100","zh-Hans",entity("songs","100","Different edition title","Li Ronghao","English Album"));
        result=source().fetch(item,"zh-Hans",false);
        check(result.hasDisplay()&&result.title.equals("Only English Title")&&result.artist.equals("Li Ronghao")&&result.extra.retryable,"changed supplemental owner fields preserve verified names");
        raw("songs","100","zh-Hans",song("1"));
        JSONObject originalArtist=entity("artists","1","Li Ronghao","",""),targetArtist=entity("artists","1","\u674e\u8363\u6d69","","");
        originalArtist.getJSONObject("attributes").put("artistBio","<p>Official original text</p>");
        targetArtist.getJSONObject("attributes").put("artistBio","<p>\u5b98\u65b9\u4ecb\u7ecd</p>");
        Server.typed.put("artists/1:en-US",new Response(new Response.Entity("artists","1","Li Ronghao","","")));
        Server.typed.put("artists/1:zh-Hans",new Response(new Response.Entity("artists","1","\u674e\u8363\u6d69","","")));
        raw("artists","1","en-US",originalArtist,true);raw("artists","1","zh-Hans",targetArtist,true);
        Item artist=new Item("catalog:artists:1","1","us",false,false,"Li Ronghao","","","artists");
        Result bio=source().fetch(artist,"zh-Hans",false);
        check(bio.extra.biography.equals("<p>\u5b98\u65b9\u4ecb\u7ecd</p>"),"explicit artistBio extension preserves official HTML");
        check(bio.extra.biographyBaselines.contains(ContentLanguageFieldResolver.digest("<p>Official original text</p>")),"biography retains independent source text proof");
        check(!bio.extra.biographyBaselines.contains(ContentLanguageFieldResolver.digest("Unrelated biography")),"unrelated biography is not authorized");
        raw("artists","1","zh-Hans",entity("artists","1","\u674e\u8363\u6d69","",""),true);
        bio=source().fetch(artist,"zh-Hans",false);
        check(bio.extra.biography.isEmpty()&&bio.extra.biographyState.equals("TARGET_NOT_PRESENT")&&!bio.extra.retryable,"explicitly requested but absent target biography keeps host fallback");
        Server.typed.put("playlists/pl.field:en-US",new Response(new Response.Entity("playlists","pl.field","Original Playlist","Curator","")));
        Server.typed.put("playlists/pl.field:zh-Hans",new Response(new Response.Entity("playlists","pl.field","\u76ee\u6807\u6b4c\u5355","\u7b56\u5c55\u4eba","")));
        // Playlist names use a title-only group. A response's incidental artist
        // field must not become a curator UI or a song-artist replacement.
        Item playlist=new Item("catalog:playlists:pl.field","pl.field","us",false,false,"Original Playlist","","","playlists");
        ContentLanguageHostSource playlistSource=source();
        Result playlistResult=playlistSource.fetch(playlist,"zh-Hans",false);
        check(playlistResult.hasDisplay()&&playlistResult.title.equals("\u76ee\u6807\u6b4c\u5355")&&playlistResult.artist.isEmpty()&&playlistResult.album.isEmpty(),
            "supported playlist localizes its verified title while curator and song-artist fields remain separate");
        check(playlistResult.extra.version==Extra.VERSION&&!playlistResult.extra.retryable
            &&playlistResult.extra.artistState.equals("NOT_APPLICABLE")&&playlistResult.extra.albumState.equals("NOT_APPLICABLE")
            &&playlistResult.extra.biographyState.equals("NOT_APPLICABLE"),"playlist supplement is explicitly inapplicable and complete");
        java.io.File playlistDisk=java.nio.file.Files.createTempDirectory("synthetic-playlist-fields-").toFile();
        String playlistAccount=ContentLanguageCache.digest("synthetic-playlist-account");
        try(Store store=new Store(playlistDisk,ContentLanguageCache.DEFAULT_LIMIT)){
            Job job=store.begin(playlistAccount,"zh-Hans",1,"selected:playlists:pl.field",false);
            check(store.activate(job,playlist,playlistResult,t->true)!=null,"playlist result durably activates through normal identity checks");
        }
        try(Store store=new Store(playlistDisk,ContentLanguageCache.DEFAULT_LIMIT)){
            Entry cold=store.load(playlistAccount,"zh-Hans").get("playlists:pl.field");
            check(cold!=null&&cold.title.equals("\u76ee\u6807\u6b4c\u5355")&&cold.artist.isEmpty()&&cold.originalArtist.isEmpty()
                &&!playlistSource.needsRefresh(cold),"cold title-only playlist cache avoids repeated supplemental migration");
        }
        Item customPlaylist=new Item("catalog:playlists:pl.field","pl.field","us",false,false,"Personal playlist title","","","playlists");
        check(source().fetch(customPlaylist,"zh-Hans",false).outcome==Outcome.CUSTOM_PRESERVED,"playlist bypass does not bypass whole-original-group proof");
        Item creditedPlaylist=new Item("catalog:playlists:pl.field","pl.field","us",false,false,"Original Playlist","Curator","","playlists");
        check(source().fetch(creditedPlaylist,"zh-Hans",false).outcome==Outcome.CUSTOM_PRESERVED,
            "playlist fetch cannot silently erase a nonempty observed artist to pass original-group checks");
        Server.typed.put("playlists/pl.field:zh-Hans",new Response(new Response.Entity("playlists","pl.other","Wrong Playlist","Curator","")));
        check(source().fetch(playlist,"zh-Hans",false).outcome==Outcome.UNMATCHED,"playlist response must still have the exact requested resource identity");
        definitiveMissing();
        System.out.println("Content field production integration: "+checks+" assertions; synthetic responses only; no device acceptance");
    }
}
