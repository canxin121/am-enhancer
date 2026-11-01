package cn.cxits.amenhancer;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import fixture.*;
import org.json.*;
import com.apple.android.music.model.Song;
import com.apple.android.music.model.AlbumCollectionItem;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Production source/preparation with synthetic native and official HTTP contracts. */
public final class ContentLanguageVisibleLibraryBatchTests {
    private static int checks;
    private interface Checked {void run()throws Exception;}
    private static void check(boolean ok,String reason){checks++;if(!ok)throw new AssertionError(reason);}
    private static void fails(Class<? extends Exception> kind,Checked action,String reason)throws Exception {
        try{action.run();throw new AssertionError(reason+" did not fail");}
        catch(Exception failure){check(kind.isInstance(failure),reason+" wrong failure "+failure.getClass().getName());}
    }
    private static JSONObject relation(String type,String id,String name) {
        return new JSONObject().put("data",new JSONArray().put(new JSONObject().put("type",type).put("id",id)
            .put("attributes",new JSONObject().put("name",name))));
    }
    private static JSONObject row(String id,boolean target) {
        return new JSONObject().put("type","songs").put("id",id).put("attributes",new JSONObject()
            .put("name",(target?"Target ":"Original ")+id).put("artistName","Artist").put("albumName","Album"))
            .put("relationships",new JSONObject().put("artists",relation("artists","1",target?"Target Artist":"Artist"))
                .put("albums",relation("albums","2",target?"Target Album":"Album")));
    }
    private static void raw(String path,JSONObject value) {
        Server.raw.put("https://amp-api.music.apple.com"+path,ContentLanguageInventoryFixtureTests.document(value));
    }
    private static void responses(String...ids) {
        for(boolean target:new boolean[]{false,true}) {
            JSONArray rows=new JSONArray();for(String id:ids)rows.put(row(id,target));
            String sf=target?"cn":"us",lang=target?"zh-Hans-CN":"en-US";
            raw("/v1/catalog/"+sf+"/songs?ids="+String.join(",",ids)+"&l="+lang+"&include=artists,albums",new JSONObject().put("data",rows));
        }
    }
    private static Item observed(int index) {
        String id=Integer.toString(1000+index);
        return new Item("library:"+(7000+index),"","",false,false,"Original "+id,"Artist","Album");
    }
    private static Item change(Item item,String alias,String catalog,String title,String artist,String album) {
        return new Item(alias,catalog,item.storefront,item.downloaded,item.preserveOriginal,title,artist,album,item.resourceType);
    }
    private static List<Item> page() {
        List<Item> values=new ArrayList<>();for(int i=1;i<=8;i++)values.add(observed(i));return values;
    }
    private static ContentLanguageHostSource setup(boolean warm)throws Exception {
        ContentLanguageNativeCollectionsTests.reset();NativeVisibleLookup.reset();
        com.apple.android.music.storeapi.model.Account.sf="us";
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US");
        ContentLanguageInventoryFixtureTests.capability("cn","zh-Hans-CN","zh-Hans-CN");
        for(int i=1;i<=8;i++) {
            Item item=observed(i);String id=Integer.toString(1000+i);
            NativeInventory.songs.add(new Song(7000+i,id,item.originalTitle,item.originalArtist,item.originalAlbum,"i.batch"+i,true));
            Server.typed.put("songs/"+id+":en-US",new Response(new Response.Entity("songs",id,item.originalTitle,"Artist","Album")));
            for(boolean target:new boolean[]{false,true})raw("/v1/catalog/"+(target?"cn":"us")+"/songs/"+id+"?l="+(target?"zh-Hans-CN":"en-US"),
                new JSONObject().put("data",new JSONArray().put(row(id,target))));
        }
        responses("1001","1002","1003","1004","1005","1006","1007","1008");
        ContentLanguageHostSource source=ContentLanguageNativeCollectionsTests.source(1);
        if(warm)check(source.resolveVisibleLibraryItem(observed(1))!=null,"current row establishes complete native source evidence");
        return source;
    }
    private static void prefetch(ContentLanguageHostSource source,List<Item> rows,BooleanSupplier allowed)throws Exception {
        try {
            Method method;
            try{method=ContentLanguageHostSource.class.getDeclaredMethod("prefetchVisibleObserved",List.class,String.class,BooleanSupplier.class);}
            catch(NoSuchMethodException old){method=ContentLanguageHostSource.class.getDeclaredMethod("prefetchVisibleCatalog",List.class,String.class,BooleanSupplier.class);}
            method.setAccessible(true);method.invoke(source,rows,"zh-Hans",allowed);
        }catch(InvocationTargetException wrapper){Throwable failure=wrapper.getCause();if(failure instanceof Exception)throw (Exception)failure;throw wrapper;}
    }
    private static void prefetchDynamic(ContentLanguageHostSource source,Supplier<List<Item>> rows,BooleanSupplier allowed)throws Exception {
        Method method;
        try{method=ContentLanguageHostSource.class.getDeclaredMethod("prefetchVisibleObserved",Supplier.class,String.class,BooleanSupplier.class);}
        catch(NoSuchMethodException old){prefetch(source,rows.get(),allowed);return;}
        try{method.setAccessible(true);method.invoke(source,rows,"zh-Hans",allowed);}
        catch(InvocationTargetException wrapper){Throwable failure=wrapper.getCause();if(failure instanceof Exception)throw (Exception)failure;throw wrapper;}
    }
    private static int memoSize(ContentLanguageHostSource source)throws Exception {
        Field field=ContentLanguageHostSource.class.getDeclaredField("visibleNativeProof");field.setAccessible(true);return ((Map<?,?>)field.get(source)).size();
    }
    private static boolean prepared(ContentLanguageHostSource source,String id)throws Exception {
        Field field=ContentLanguageHostSource.class.getDeclaredField("nameResponses");field.setAccessible(true);
        for(Object key:((Map<?,?>)field.get(source)).keySet())if(key.toString().contains("\nsongs\n"+id+"\n"))return true;
        return false;
    }
    private static void malformedIsolated(Item bad)throws Exception {
        ContentLanguageHostSource source=setup(true);responses("1001","1003");
        prefetch(source,Arrays.asList(observed(1),bad,observed(3)),()->true);
        check(Server.requests==4&&Server.typedRequests==0,"one refused source does not block the later two proved candidates");
        check(prepared(source,"1001")&&prepared(source,"1003")&&!prepared(source,"1002"),"refused candidate never seeds official material");
        check(NativeVisibleLookup.reads==0,"prefetch cannot issue per-candidate PID lookups for missing proof");
    }
    private static void libraryAlbums(int dynamicMode)throws Exception {
        ContentLanguageNativeCollectionsTests.reset();Server.onRaw=null;Server.onRawInvoke=null;
        com.apple.android.music.storeapi.model.Account.sf="us";
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US");
        ContentLanguageInventoryFixtureTests.capability("cn","zh-Hans-CN","zh-Hans-CN");
        List<Item> observations=new ArrayList<>();StringJoiner ids=new StringJoiner(",");
        for(int i=1;i<=9;i++){
            String id=Integer.toString(9000+i),title="Original "+id;long pid=8000+i;
            Song member=new Song(7100+i,Integer.toString(1100+i),"Member "+i,"Member Performer",title,"i.albumBatch"+i,true);
            if(i==9)member.uploaded=true;
            NativeInventory.songs.add(member);NativeInventory.albumMembers.put(pid,Collections.singletonList(member));
            AlbumCollectionItem album=new AlbumCollectionItem(pid,id,"",title,"Album Artist",true);
            if(i==2)album.contentType=5;NativeInventory.albums.add(album);
            observations.add(new Item("library:"+pid,"","",false,false,title,"Album Artist","","albums"));
            if(i<=8)ids.add(id);
        }
        for(boolean target:new boolean[]{false,true}){
            JSONArray data=new JSONArray();
            for(int i=1;i<=8;i++)data.put(new JSONObject().put("type","albums").put("id",Integer.toString(9000+i))
                .put("attributes",new JSONObject().put("name",(target?"Target ":"Original ")+(9000+i)).put("artistName","Album Artist"))
                .put("relationships",new JSONObject().put("artists",relation("artists","11",target?"Target Album Artist":"Album Artist"))));
            raw("/v1/catalog/"+(target?"cn":"us")+"/albums?ids="+ids+"&l="+(target?"zh-Hans-CN":"en-US")+"&include=artists",new JSONObject().put("data",data));
        }
        ContentLanguageHostSource parent=ContentLanguageNativeCollectionsTests.source(1);
        ContentLanguageHostSource[] lanes={parent.forkVisibleReader(0),parent.forkVisibleReader(1)};
        List<Item> proved=new ArrayList<>();
        for(int i=0;i<observations.size();i++)proved.add(lanes[i%2].resolveVisibleLibraryItem(observations.get(i)));
        for(int i=0;i<8;i++)check(proved.get(i)!=null&&!proved.get(i).preserveOriginal,"each library album has its own complete native member audit");
        check(proved.get(8)!=null&&proved.get(8).preserveOriginal,"uploaded member still protects its whole album");
        if(dynamicMode==0)prefetch(lanes[0],observations,()->true);
        else {
            Field sharedField=ContentLanguageHostSource.class.getDeclaredField("shared");sharedField.setAccessible(true);
            Object shared=sharedField.get(lanes[0]);Field lockField=shared.getClass().getDeclaredField("lock");lockField.setAccessible(true);
            Object lock=lockField.get(shared);AtomicInteger snapshots=new AtomicInteger();
            prefetchDynamic(lanes[0],()->{
                check(!Thread.holdsLock(lock),"dynamic observations are read outside the shared source lock");
                int read=snapshots.incrementAndGet();
                if(dynamicMode==2&&read>1)return Collections.emptyList();
                return read<=2?Collections.singletonList(observations.get(0)):observations;
            },()->{
                check(!Thread.holdsLock(lock),"dynamic caller guard is checked outside the shared source lock");return true;
            });
            if(dynamicMode==2){
                check(snapshots.get()==2&&Server.requests==2,"withdrawn observations stop aggregation before source or target batch HTTP");return;
            }
            check(snapshots.get()>=3,"one-row initial dispatch admits later visible siblings within its single bounded window");
        }
        check(Server.requests==4&&Server.typedRequests==0,"source-only library albums use two capabilities and two eight-ID batches across separate source lanes");
        for(int i=0;i<8;i++){
            Result result=lanes[i%2].fetch(proved.get(i),"zh-Hans",false);
            check(result.hasDisplay()&&result.title.equals("Target "+(9001+i)),"batched album retains full original and same-resource validation");
            check(result.artist.equals("Target Album Artist"),"album credit never inherits its different member performer");
            check(observations.get(i).catalogId.isEmpty(),"source-only queue observations are immutable");
        }
        check(Server.requests==4&&Server.typedRequests==0,"all album fetches reuse complete shared batch materials without singleton HTTP");
        prefetch(lanes[1],observations,()->true);check(Server.requests==4,"warm albums never wait for a fresh batch read");
    }
    private static void dynamicSongs(boolean catalog)throws Exception {
        ContentLanguageHostSource source=setup(!catalog);List<Item> rows=new ArrayList<>();
        Item first=observed(1),third=observed(3);
        rows.add(catalog?change(first,"catalog:songs:1001","1001",first.originalTitle,"Artist","Album"):source.resolveVisibleLibraryItem(first));
        rows.add(catalog?observed(2):change(observed(2),"library:7002","","Edited title","Artist","Album"));
        rows.add(catalog?change(third,"catalog:songs:1003","1003",third.originalTitle,"Artist","Album"):third);
        responses("1001","1003");AtomicInteger snapshots=new AtomicInteger();
        prefetchDynamic(source,()->snapshots.incrementAndGet()<=2?Collections.singletonList(rows.get(0)):rows,()->true);
        check(snapshots.get()>=3&&Server.requests==4,"late visible songs join two exact batches after an initial one-item observation");
        check(prepared(source,"1001")&&prepared(source,"1003")&&!prepared(source,"1002"),"late song candidates retain exact source and original-group guards");
        if(catalog)check(NativeInventory.reads==0,"catalog aggregation never speculates a native inventory read for a late library candidate");
    }
    public static void main(String[] args)throws Exception {
        libraryAlbums(0);libraryAlbums(1);libraryAlbums(2);
        dynamicSongs(false);dynamicSongs(true);
        ContentLanguageHostSource source=setup(true);List<Item> rows=page();
        rows.set(0,source.resolveVisibleLibraryItem(rows.get(0)));int nativeBefore=NativeInventory.reads,memoBefore=memoSize(source);
        prefetch(source,rows,()->true);
        check(Server.requests==4,"eight source-proved library aliases use two capabilities and two official batches: expected 4, actual "+Server.requests);
        check(Server.typedRequests==0,"library material preparation avoids per-row typed baseline requests");
        check(NativeInventory.reads==nativeBefore+1,"one fresh native revision probe covers the bounded prefetch snapshot");
        check(NativeVisibleLookup.reads==0&&memoSize(source)==memoBefore,"prefetch adds no PID lookups or persistent source aliases");
        for(int i=0;i<8;i++) {
            check(rows.get(i).sourceId.equals("library:"+(7001+i)),"source ownership is never rewritten to catalog origin");
            if(i>0)check(rows.get(i).catalogId.isEmpty(),"pending queue observations remain untouched");
            Item proof=source.resolveVisibleLibraryItem(observed(i+1));Result result=source.fetch(proof,"zh-Hans",false);
            check(result.hasDisplay()&&result.title.equals("Target "+(1001+i)),"each row still requires its own full baseline and same-resource fetch");
            check(result.artist.equals("Target Artist")&&result.album.equals("Target Album"),"independent relationship fields retain the existing identity guard");
        }
        check(Server.requests==4&&Server.typedRequests==0,"all eight normal row fetches reuse the prepared exact official materials");
        int before=Server.requests;prefetch(source,rows,()->true);check(Server.requests==before,"warm aliases preserve the existing bounded batch cooldown");

        Item second=observed(2);
        malformedIsolated(change(second,"library:+7002","",second.originalTitle,"Artist","Album"));
        malformedIsolated(change(second,"library:07002","",second.originalTitle,"Artist","Album"));
        malformedIsolated(change(second,"library:7999","",second.originalTitle,"Artist","Album"));
        malformedIsolated(change(second,second.sourceId,"9999",second.originalTitle,"Artist","Album"));
        malformedIsolated(change(second,second.sourceId,"","Edited title","Artist","Album"));
        malformedIsolated(change(second,second.sourceId,"",second.originalTitle,"Edited artist","Album"));
        malformedIsolated(change(second,second.sourceId,"",second.originalTitle,"Artist","Edited album"));
        malformedIsolated(new Item(second.sourceId,"","",false,true,second.originalTitle,"Artist","Album"));
        malformedIsolated(new Item(second.sourceId,"","",false,false,second.originalTitle,"Artist","Album","albums"));

        source=setup(false);NativeInventory.songs.get(1).uploaded=true;
        check(source.resolveVisibleLibraryItem(observed(1))!=null,"native origin snapshot includes the imported row as protected");
        responses("1001","1003");prefetch(source,Arrays.asList(observed(1),observed(2),observed(3)),()->true);
        check(Server.requests==4&&!prepared(source,"1002"),"observed false preserve flag cannot override native imported protection");

        source=setup(true);responses("1001","1002");
        Item cloud=change(observed(1),"cloud:i.batch1","",observed(1).originalTitle,"Artist","Album");
        prefetch(source,Arrays.asList(observed(1),cloud,observed(2)),()->true);
        check(Server.requests==4,"independently proved native/cloud aliases coalesce one exact catalog document");
        check(cloud.sourceId.equals("cloud:i.batch1")&&cloud.catalogId.isEmpty(),"cloud alias and pending catalog absence remain unchanged");

        source=setup(false);responses("1001","1003");
        Item first=change(observed(1),"catalog:songs:1001","1001",observed(1).originalTitle,"Artist","Album");
        Item third=change(observed(3),"catalog:songs:1003","1003",observed(3).originalTitle,"Artist","Album");
        prefetch(source,Arrays.asList(first,observed(2),third),()->true);
        check(Server.requests==4&&NativeInventory.reads==0&&NativeVisibleLookup.reads==0,"catalog page never waits for a speculative cold library scan");
        check(!prepared(source,"1002"),"a cold unknown library alias waits for its own normal task");

        source=setup(true);responses("1001","1003");NativeInventory.ready=false;
        prefetch(source,Arrays.asList(first,observed(2),third),()->true);
        check(Server.requests==4&&!prepared(source,"1002"),"ordinary optional native unavailability does not block independently proved catalog rows");

        source=setup(true);List<Item> capped=new ArrayList<>(page());
        capped.add(new Item("catalog:songs:1009","1009","us",false,false,"Original 1009","Artist","Album"));
        prefetch(source,capped,()->true);check(Server.requests==4&&!prepared(source,"1009"),"observed prefetch never exceeds the existing eight-row bound");

        source=setup(true);nativeBefore=NativeInventory.reads;prefetch(source,page(),()->false);
        check(Server.requests==0&&NativeInventory.reads==nativeBefore,"disallowed network does not start speculative source or HTTP work");
        source=setup(true);AtomicBoolean allowed=new AtomicBoolean(true);NativeInventory.onRead=()->allowed.set(false);
        prefetch(source,page(),allowed::get);check(Server.requests==0,"network withdrawal during source proof prevents every batch read");
        source=setup(true);NativeInventory.onRead=()->ContentLanguageRuntime.generation++;
        ContentLanguageHostSource policy=source;fails(CancellationException.class,()->prefetch(policy,page(),()->true),"late policy cannot seed a batch");
        check(Server.requests==0,"policy change stops before official requests");
        source=setup(true);NativeInventory.onRead=()->com.apple.android.music.storeapi.model.Account.dsid++;
        ContentLanguageHostSource account=source;fails(ContentLanguageHostSource.AccountChangedException.class,()->prefetch(account,page(),()->true),"late account cannot inherit source aliases");
        check(Server.requests==0,"account change stops before official requests");
        source=setup(true);NativeInventory.cloud++;
        ContentLanguageHostSource revision=source;fails(ContentLanguageHostSource.InventoryChangedException.class,()->prefetch(revision,page(),()->true),"stale native inventory cannot authorize material candidates");
        check(Server.requests==0,"native revision change stops before official requests");
        System.out.println("Visible library batch: "+checks+" production assertions; synthetic only; no device latency claim");
    }
}
