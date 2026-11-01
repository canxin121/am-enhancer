package cn.cxits.amenhancer;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import fixture.*;
import org.json.*;
import cn.cxits.amenhancer.ContentLanguageCache.*;

/** Synthetic official responses; real HostSource/request policy, no device claim. */
public final class ContentLanguageVisibleBatchTests {
    private static int checks;
    private static final String IDS="1001,1002,1003,1004,1005,1006,1007,1008";
    private static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    private static void set(String name,Object value)throws Exception {
        Field f=ContentLanguageHostSource.class.getDeclaredField(name);f.setAccessible(true);f.set(null,value);
    }
    private static String batch(String storefront,String language){
        return "/v1/catalog/"+storefront+"/songs?ids="+IDS+"&l="+language+"&include=artists,albums";
    }
    private static JSONObject link(String type,String id,String name){
        return new JSONObject().put("data",new JSONArray().put(new JSONObject().put("type",type).put("id",id)
            .put("attributes",new JSONObject().put("name",name))));
    }
    private static JSONObject song(String id,boolean target){
        return new JSONObject().put("type","songs").put("id",id).put("attributes",new JSONObject()
            .put("name",(target?"Target ":"Original ")+id).put("artistName","Artist").put("albumName","Album"))
            .put("relationships",new JSONObject().put("artists",link("artists","1",target?"Target Artist":"Artist"))
                .put("albums",link("albums","2",target?"Target Album":"Album")));
    }
    private static JSONObject response(JSONArray values){return new JSONObject().put("data",values);}
    private static JSONArray songs(boolean target,int count){
        JSONArray data=new JSONArray();for(int i=1;i<=count;i++)data.put(song(""+(1000+i),target));return data;
    }
    private static void raw(String path,JSONObject value){
        // Fixture setup must work against the old production policy too, so
        // old code reaches the request-count assertion before new batch support.
        Server.raw.put("https://amp-api.music.apple.com"+path,ContentLanguageInventoryFixtureTests.document(value));
    }
    private static List<Item> items(){
        List<Item> values=new ArrayList<>();
        for(int i=1;i<=8;i++){String id=""+(1000+i);values.add(new Item("catalog:songs:"+id,id,"us",false,false,"Original "+id,"Artist","Album"));}
        return values;
    }
    private static ContentLanguageHostSource setup()throws Exception {
        Server.raw.clear();Server.typed.clear();Server.requests=Server.typedRequests=0;Server.onRead=null;Server.onTyped=null;
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US");
        ContentLanguageInventoryFixtureTests.capability("cn","zh-Hans-CN","zh-Hans-CN");
        raw(batch("us","en-US"),response(songs(false,8)));raw(batch("cn","zh-Hans-CN"),response(songs(true,8)));
        for(Item item:items()){
            Server.typed.put("songs/"+item.catalogId+":en-US",new Response(new Response.Entity("songs",item.catalogId,item.originalTitle,"Artist","Album")));
            raw("/v1/catalog/us/songs/"+item.catalogId+"?l=en-US",response(new JSONArray().put(song(item.catalogId,false))));
            raw("/v1/catalog/cn/songs/"+item.catalogId+"?l=zh-Hans-CN",response(new JSONArray().put(song(item.catalogId,true))));
        }
        return new ContentLanguageHostSource(ContentLanguageVisibleBatchTests.class.getClassLoader(),"synthetic-batch-salt");
    }
    private static void prefetch(ContentLanguageHostSource source,List<Item> items,BooleanSupplier allowed)throws Exception {
        try {
            Method method=ContentLanguageHostSource.class.getDeclaredMethod("prefetchVisibleCatalog",List.class,String.class,BooleanSupplier.class);
            method.setAccessible(true);method.invoke(source,items,"zh-Hans",allowed);
        }catch(NoSuchMethodException oldImplementation){
            // The prior serial implementation has no prefetch; execute the same
            // per-row fetches so this regression proves its extra round trips.
        }catch(InvocationTargetException wrapped){
            Throwable cause=wrapped.getCause();if(cause instanceof Exception)throw (Exception)cause;throw wrapped;
        }
    }
    private static void fetchRows(ContentLanguageHostSource source)throws Exception {
        for(Item item:items()){
            Result result=source.fetch(item,"zh-Hans",false);
            check(result.hasDisplay()&&result.title.equals("Target "+item.catalogId),"every row still passes its original/target identity and full baseline");
            check(result.artist.equals("Target Artist")&&result.album.equals("Target Album"),"same-ID included relationships independently supply official credits");
        }
    }
    private static void rejects(String path){
        try{ContentLanguageSourcePolicy.rawReadUrl(path);throw new AssertionError("batch URL accepted outside exact contract");}
        catch(IllegalArgumentException expected){checks++;}
    }
    public static void main(String[] args)throws Exception {
        Field profiles=ContentLanguageHostSource.class.getDeclaredField("PROFILES");profiles.setAccessible(true);
        set("profile",((Object[])profiles.get(null))[0]);set("api",new s8.F());set("accountHooksReady",true);
        ContentLanguageHostSource source=setup();prefetch(source,items(),()->true);fetchRows(source);
        check(Server.requests==4,"eight visible rows need only two capabilities plus two batch reads: expected 4, actual "+Server.requests);
        check(Server.typedRequests==0,"verified batch originals eliminate redundant per-row typed baseline reads");
        int before=Server.requests;prefetch(source,items(),()->true);fetchRows(source);
        check(Server.requests==before,"warm page material and batch cooldown add no HTTP");
        setup();
        java.io.File inventory=java.nio.file.Files.createTempDirectory("synthetic-visible-batch-reset-").resolve("inventory").toFile();
        source=new ContentLanguageHostSource(ContentLanguageVisibleBatchTests.class.getClassLoader(),"synthetic-batch-salt",inventory);
        prefetch(source,items(),()->true);source.beginInventory();prefetch(source,items(),()->true);fetchRows(source);
        check(Server.requests==6,"explicit inventory evidence reset also withdraws prefetch cooldown so cleared material can be batched again: expected=6 actual="+Server.requests+" typed="+Server.typedRequests);
        Item edited=new Item("catalog:songs:1001","1001","us",false,false,"Personal label","Artist","Album");
        check(source.fetch(edited,"zh-Hans",false).outcome==Outcome.CUSTOM_PRESERVED,"prefetch cannot authorize edited original labels");
        raw("/v1/catalog/cn/songs/1001?l=zh-Hans-CN",response(new JSONArray().put(song("1001",true).put("attributes",
            new JSONObject().put("name","Fresh forced title").put("artistName","Artist").put("albumName","Album")))));
        check(source.fetch(items().get(0),"zh-Hans",true).title.equals("Fresh forced title"),"force bypasses prepared material");

        source=setup();String three="1001,1002,1003";
        raw(batch("us","en-US").replace(IDS,three),response(songs(false,3)));
        raw(batch("cn","zh-Hans-CN").replace(IDS,three),response(songs(true,3)));
        prefetch(source,items().subList(0,3),()->true);
        for(Item item:items().subList(0,3))check(source.fetch(item,"zh-Hans",false).title.equals("Target "+item.catalogId),"smaller visible batch retains per-row identity proof");
        check(Server.requests==4&&Server.typedRequests==0,"three observed rows also use exactly two capabilities and two batch reads");

        source=setup();raw(batch("cn","zh-Hans-CN"),response(songs(true,7)));
        prefetch(source,items(),()->true);fetchRows(source);
        check(Server.requests==5,"missing batch member alone falls back to its singleton read");
        source=setup();JSONArray malformed=songs(true,7);
        malformed.put(song("1008",true).put("attributes",new JSONObject().put("name",7)));
        raw(batch("cn","zh-Hans-CN"),response(malformed));prefetch(source,items(),()->true);fetchRows(source);
        check(Server.requests==5,"malformed one-row fields do not stop later rows or poison their cache");

        source=setup();JSONArray originalMismatch=songs(false,7);
        originalMismatch.put(song("1008",false).put("attributes",new JSONObject()
            .put("name","Different raw baseline").put("artistName","Artist").put("albumName","Album")));
        raw(batch("us","en-US"),response(originalMismatch));prefetch(source,items(),()->true);fetchRows(source);
        check(Server.requests==5&&Server.typedRequests==1,"one raw baseline mismatch preserves the existing typed proof and singleton field fallback");
        source=setup();JSONArray missingCredit=songs(false,7);
        missingCredit.put(song("1008",false).put("attributes",new JSONObject().put("name","Original 1008")));
        raw(batch("us","en-US"),response(missingCredit));prefetch(source,items(),()->true);fetchRows(source);
        check(Server.requests==5&&Server.typedRequests==1,"missing batch credit fields cannot replace a complete typed original group");

        source=setup();JSONArray wrong=songs(true,7);wrong.put(song("9000",true));
        raw(batch("cn","zh-Hans-CN"),response(wrong));prefetch(source,items(),()->true);fetchRows(source);
        check(Server.requests==12,"extra response ID rejects the entire target batch then uses independent exact-ID reads");
        source=setup();JSONArray duplicate=songs(true,7);duplicate.put(song("1001",true));
        raw(batch("cn","zh-Hans-CN"),response(duplicate));prefetch(source,items(),()->true);fetchRows(source);
        check(Server.requests==12,"duplicate ID cannot partially seed a misleading target batch");
        source=setup();JSONArray wrongType=songs(true,7);wrongType.put(song("1008",true).put("type","albums"));
        raw(batch("cn","zh-Hans-CN"),response(wrongType));prefetch(source,items(),()->true);fetchRows(source);
        check(Server.requests==12,"type identity is part of the complete batch response contract");

        source=setup();AtomicBoolean network=new AtomicBoolean(false);prefetch(source,items(),network::get);
        check(Server.requests==0,"disallowed network causes no prefetch");
        network.set(true);Server.onRead=()->network.set(false);prefetch(source,items(),network::get);
        check(Server.requests==1,"network withdrawal stops later batch requests");
        source=setup();Server.onRead=()->ContentLanguageRuntime.generation++;
        try{prefetch(source,items(),()->true);throw new AssertionError("late batch survived policy change");}
        catch(CancellationException expected){checks++;}
        source=setup();long beforeAccount=com.apple.android.music.storeapi.model.Account.dsid;
        Server.onRead=()->com.apple.android.music.storeapi.model.Account.dsid++;
        try{prefetch(source,items(),()->true);throw new AssertionError("late batch survived namespace change");}
        catch(ContentLanguageHostSource.AccountChangedException expected){checks++;}
        finally{com.apple.android.music.storeapi.model.Account.dsid=beforeAccount;}
        source=setup();raw(batch("cn","zh-Hans-CN"),new JSONObject().put("errors",new JSONArray().put(new JSONObject().put("status",401))));
        try{prefetch(source,items(),()->true);throw new AssertionError("batch swallowed authorization failure");}
        catch(ContentLanguageHostSource.AuthorizationRequiredException expected){checks++;}

        source=setup();List<Item> unproved=new ArrayList<>(items());
        unproved.set(0,new Item("library:unproved","1001","us",false,false,"Original 1001","Artist","Album"));
        prefetch(source,unproved,()->true);check(Server.requests==0,"library rows cannot enter catalog-only prefetch without native source proof");
        source=setup();List<Item> tooMany=new ArrayList<>(items());
        tooMany.add(new Item("catalog:songs:1009","1009","us",false,false,"Original 1009","Artist","Album"));
        prefetch(source,tooMany,()->true);check(Server.requests==4,"prefetch remains bounded to the first eight unique rows");

        String valid=batch("cn","zh-Hans-CN");
        check(ContentLanguageSourcePolicy.rawReadUrl(valid).equals("https://amp-api.music.apple.com"+valid),"only the explicit official batch request is admitted");
        rejects(valid+"&limit=8");rejects(valid+"&offset=1");rejects(valid+"&extend=artistBio");
        rejects(valid.replace(IDS,IDS+",1009"));rejects(valid.replace(IDS,"1001,1001"));rejects(valid.replace(IDS,"1001,,1002"));
        rejects(valid.replace(IDS,"01,1002"));rejects(valid.replace(IDS,"pl.fake"));rejects(valid.replace("/songs?","/albums?"));
        rejects(valid.replace("/songs?","/artists?"));rejects(valid.replace("/songs?","/songs/?"));
        rejects(valid.replace("&l=zh-Hans-CN",""));rejects(valid.replace("&include=artists,albums",""));
        rejects(valid.replace("artists,albums","artists"));rejects(valid+"&ids=1001");
        String albums=valid.replace("/songs?","/albums?").replace("include=artists,albums","include=artists");
        check(ContentLanguageSourcePolicy.rawReadUrl(albums).equals("https://amp-api.music.apple.com"+albums),"only the explicit album batch with artists relationship is admitted");
        rejects(albums+"&limit=8");rejects(albums+"&offset=1");rejects(albums+"&extend=artistBio");
        rejects(albums.replace(IDS,IDS+",1009"));rejects(albums.replace(IDS,"1001,1001"));
        rejects(albums.replace("/albums?","/artists?"));rejects(albums.replace("/albums?","/albums/?"));
        rejects(albums.replace("&l=zh-Hans-CN",""));rejects(albums.replace("&include=artists",""));
        System.out.println("Visible catalog batch: "+checks+" production assertions; synthetic only; no measured device latency claim");
    }
}
