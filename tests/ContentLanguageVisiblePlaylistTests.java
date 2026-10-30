package cn.cxits.amenhancer;

import java.util.concurrent.CancellationException;
import org.json.*;
import fixture.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Single official playlist source proof; no real account, HTTP or native UI. */
public final class ContentLanguageVisiblePlaylistTests {
    private static final String CLOUD="p.syntheticFollowed",CATALOG="pl.syntheticEditorial",TITLE="Synthetic playlist";
    private static final String PATH="/v1/me/library/playlists/"+CLOUD+"?include=catalog";
    private static int checks,documents;
    private interface Change {void apply(JSONObject value)throws Exception;}
    private interface Checked {void run()throws Exception;}
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private static void fails(Class<? extends Throwable> kind,Checked action,String message)throws Exception {
        try{action.run();throw new AssertionError(message+" did not fail");}
        catch(Throwable failure){check(kind.isInstance(failure),message+" wrong failure "+failure.getClass().getName());}
    }
    private static ContentLanguageHostSource fresh()throws Exception {
        ContentLanguageNativeCollectionsTests.reset();
        return ContentLanguageNativeCollectionsTests.source(1);
    }
    private static Item observed(String catalog){return new Item("cloud:"+CLOUD,catalog,"",false,false,TITLE,"","","playlists");}
    private static JSONObject linked(){return new JSONObject().put("type","playlists").put("id",CATALOG)
        .put("attributes",new JSONObject().put("name",TITLE).put("playlistType","editorial").put("curatorName","Synthetic curator"));}
    private static JSONObject library(){return new JSONObject().put("type","library-playlists").put("id",CLOUD)
        .put("attributes",new JSONObject().put("name",TITLE).put("canEdit",false).put("hasCatalog",true)
            .put("playParams",new JSONObject().put("globalId",CATALOG)))
        .put("relationships",new JSONObject().put("catalog",new JSONObject().put("data",new JSONArray().put(linked()))));}
    private static JSONObject attrs(JSONObject value)throws Exception{return value.getJSONObject("attributes");}
    private static JSONObject relation(JSONObject value)throws Exception{return value.getJSONObject("relationships").getJSONObject("catalog");}
    private static void raw(String path,JSONObject value){
        String key="playlist-fixture-"+(++documents);JSONObject.documents.put(key,value);
        Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl(path),key);
    }
    private static void serve(JSONObject value){raw(PATH,new JSONObject().put("data",new JSONArray().put(value)));}
    private static void reject(Change change,String message)throws Exception {
        ContentLanguageHostSource source=fresh();JSONObject value=library();change.apply(value);serve(value);
        check(source.resolveVisibleLibraryItem(observed(""))==null,message);
        check(NativeInventory.reads==0&&NativeInventory.memberReads==0&&Server.typedRequests==0,
            message+" must not scan native library or fetch replacement names");
    }
    private static void capability(){raw("/v1/storefronts/us",new JSONObject().put("data",new JSONArray().put(
        new JSONObject().put("type","storefronts").put("id","us").put("attributes",new JSONObject()
            .put("defaultLanguageTag","en-US").put("supportedLanguageTags",new JSONArray().put("en-US").put("zh-Hans"))))));}
    public static void main(String[] args)throws Exception {
        ContentLanguageHostSource source=fresh();serve(library());
        Item proof=source.resolveVisibleLibraryItem(observed(""));
        check(proof!=null&&CATALOG.equals(proof.catalogId)&&proof.sourceId.equals("cloud:"+CLOUD),
            "missing display catalog resolves only from exact official cloud relationship");
        check(!proof.preserveOriginal&&proof.originalTitle.equals(TITLE)&&proof.originalArtist.isEmpty()&&proof.originalAlbum.isEmpty(),
            "playlist title-only proof keeps curator separate from song artist and album");
        check(Server.requests==1&&NativeInventory.reads==0&&NativeInventory.memberReads==0,
            "one exact cloud read proves this playlist without scanning any unrelated library");
        check(source.verifiedVisibleItem(observed(CATALOG))!=null,"matching supplied catalog is independently reverified");
        check(source.verifiedVisibleItem(observed("pl.other"))==null,"explicit wrong catalog never replaced by relation");
        JSONObject relationshipOnly=library();attrs(relationshipOnly).put("playParams",new JSONObject());serve(relationshipOnly);
        check(source.resolveVisibleLibraryItem(observed(""))!=null,"unique official relationship does not require redundant play parameters");

        capability();
        Server.typed.put("playlists/"+CATALOG+":en-US",new Response(new Response.Entity("playlists",CATALOG,TITLE,"not a song artist","not an album")));
        Server.typed.put("playlists/"+CATALOG+":zh-Hans",new Response(new Response.Entity("playlists",CATALOG,"官方中文歌单","still not a song artist","still not an album")));
        Result translated=source.fetch(proof,"zh-Hans",false);
        check(translated.outcome==Outcome.SUPPORTED_RESPONSE&&translated.title.equals("官方中文歌单"),
            "proved followed playlist reaches the real official localized-name pipeline");
        check(translated.artist.isEmpty()&&translated.album.isEmpty(),"localized playlist never projects curator as a song artist");
        check(!translated.extra.retryable,"playlist names do not request inapplicable song supplements");

        reject(value->attrs(value).put("canEdit",true),"editable user playlist remains original despite globalId and catalog relation");
        reject(value->attrs(value).put("canEdit",null),"unknown editability is not official source proof");
        reject(value->attrs(value).put("hasCatalog",false),"no-catalog playlist remains original");
        reject(value->attrs(value).put("hasCatalog",null),"missing catalog availability is not invented");
        reject(value->attrs(value).put("canEdit","false"),"text boolean does not grant source authority");
        reject(value->relation(value).optJSONArray("data").getJSONObject(0).getJSONObject("attributes").put("playlistType","user-shared"),
            "read-only shared user playlist remains original even with a unique public catalog ID");
        reject(value->relation(value).optJSONArray("data").getJSONObject(0).put("attributes",new JSONObject()),
            "unknown catalog playlist kind cannot authorize a user name replacement");
        reject(value->value.put("relationships",new JSONObject()),"globalId alone is never source authorization");
        reject(value->relation(value).put("data",new JSONArray()),"empty catalog relation remains unproved");
        reject(value->relation(value).put("data",new JSONArray().put(linked()).put(linked())),"ambiguous relation cannot choose its first item");
        reject(value->relation(value).put("next","/next"),"partial relation cannot be treated as unique");
        reject(value->relation(value).put("data",new JSONArray().put(linked().put("type","albums"))),"different resource type rejected");
        reject(value->relation(value).put("data",new JSONArray().put(linked().put("id","123"))),"numeric song or album ID cannot become playlist identity");
        reject(value->attrs(value).getJSONObject("playParams").put("globalId","pl.other"),"conflicting globalId rejects official association");
        reject(value->attrs(value).getJSONObject("playParams").put("catalogId","pl.other"),"conflicting legacy catalogId rejects official association");
        reject(value->attrs(value).getJSONObject("playParams").put("globalId",123),"malformed globalId is rejected rather than ignored");
        reject(value->attrs(value).getJSONObject("playParams").put("catalogId",123),"malformed legacy catalogId is rejected rather than ignored");
        reject(value->attrs(value).put("name","Edited title"),"changed library name cannot borrow an observed old title");
        reject(value->attrs(value).put("name",""),"missing original title never authorizes localized text");

        source=fresh();serve(library());
        Item nativeOnly=new Item("library:710001",CATALOG,"",false,false,TITLE,"","","playlists");
        check(source.verifiedVisibleItem(nativeOnly)==null,"playlist native PID remains outside unverified lookup ABI");
        check(source.resolveVisibleLibraryItem(new Item("cloud:"+CLOUD,"","",false,false,TITLE,"Curator","","playlists"))==null,
            "a song-style original group cannot be silently normalized into playlist source proof");
        check(Server.requests==0&&NativeInventory.reads==0,"invalid playlist observations have no network or native effect");

        ContentLanguageHostSource wrong=fresh();serve(library().put("id","p.other"));
        fails(ContentLanguageHostSource.IdentityMismatchException.class,()->wrong.resolveVisibleLibraryItem(observed("")),"different cloud resource rejected");
        ContentLanguageHostSource type=fresh();serve(library().put("type","playlists"));
        fails(ContentLanguageHostSource.IdentityMismatchException.class,()->type.resolveVisibleLibraryItem(observed("")),"catalog body cannot impersonate library resource");
        ContentLanguageHostSource many=fresh();raw(PATH,new JSONObject().put("data",new JSONArray().put(library()).put(library())));
        fails(ContentLanguageHostSource.IdentityMismatchException.class,()->many.resolveVisibleLibraryItem(observed("")),"single resource endpoint cannot return two resources");
        ContentLanguageHostSource paged=fresh();raw(PATH,new JSONObject().put("data",new JSONArray().put(library())).put("next","/next"));
        fails(ContentLanguageHostSource.IdentityMismatchException.class,()->paged.resolveVisibleLibraryItem(observed("")),"single resource response may not have continuation");

        ContentLanguageHostSource policy=fresh();serve(library());Server.onRead=()->ContentLanguageRuntime.generation++;
        fails(CancellationException.class,()->policy.resolveVisibleLibraryItem(observed("")),"late language/policy change revokes fetched source proof");
        ContentLanguageHostSource account=fresh();serve(library());Server.onRead=()->com.apple.android.music.storeapi.model.Account.dsid++;
        fails(ContentLanguageHostSource.AccountChangedException.class,()->account.resolveVisibleLibraryItem(observed("")),"late account cannot inherit playlist association");
        System.out.println("Content visible playlist: "+checks+" production source assertions; synthetic metadata only; no device acceptance");
    }
}
