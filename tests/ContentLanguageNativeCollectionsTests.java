package cn.cxits.amenhancer;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;
import fixture.*;
import com.apple.android.music.model.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Production source callbacks against synthetic native/HTTP contracts only. */
public final class ContentLanguageNativeCollectionsTests {
    static int checks,documents;
    static File root;
    static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    static void equal(Object expected,Object actual,String label){check(Objects.equals(expected,actual),label+" expected="+expected+" actual="+actual);}
    interface Action{void run()throws Exception;}
    static void fails(Class<?> type,Action action,String label)throws Exception{
        try{action.run();throw new AssertionError(label+" did not fail");}
        catch(Exception failure){check(type.isInstance(failure),label+" wrong type "+failure.getClass().getName());}
    }
    static void set(String name,Object value)throws Exception{Field field=ContentLanguageHostSource.class.getDeclaredField(name);field.setAccessible(true);field.set(null,value);}
    static ContentLanguageHostSource source(int profile)throws Exception{
        Field field=ContentLanguageHostSource.class.getDeclaredField("PROFILES");field.setAccessible(true);
        set("profile",((Object[])field.get(null))[profile]);set("api",profile==0?new s8.F():new u8.E());set("accountHooksReady",true);
        return new ContentLanguageHostSource(ContentLanguageNativeCollectionsTests.class.getClassLoader(),"fixture-salt",root);
    }
    static JSONArray rows(JSONObject...rows){JSONArray result=new JSONArray();for(JSONObject row:rows)result.put(row);return result;}
    static JSONObject entity(String type,String id,String title,String artist,String album){
        return new JSONObject().put("type",type).put("id",id).put("attributes",new JSONObject().put("name",title).put("artistName",artist).put("albumName",album));
    }
    static JSONObject linked(String type,String cloud,String catalog,String title,String artist){
        return entity("library-"+type,cloud,title,artist,"").put("relationships",new JSONObject().put("catalog",
            new JSONObject().put("data",rows(entity(type,catalog,title,artist,"")))));
    }
    static JSONObject response(JSONArray data){return new JSONObject().put("data",data).put("next","").put("meta",new JSONObject().put("total",data.length()));}
    static void raw(String url,JSONObject value){
        String token="native-collection-fixture-"+(++documents);JSONObject.documents.put(token,value);Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl(url),token);
    }
    static void reset()throws Exception{
        NativeInventory.reset();Server.raw.clear();Server.typed.clear();Server.onRead=null;Server.onTyped=null;Server.requests=Server.typedRequests=0;
        ContentLanguageRuntime.current=true;ContentLanguageRuntime.generation++;com.apple.android.music.storeapi.model.Account.dsid=101;
        root=Files.createTempDirectory("ame-collection-source-").toFile();
    }
    static void seed(int members){
        List<Song> list=new ArrayList<>();
        for(int i=0;i<members;i++){
            Song song=new Song(100+i,Integer.toString(1000+i),"Song "+i,"Performer","Album","i.song"+i,i==0);
            NativeInventory.songs.add(song);list.add(song);
        }
        NativeInventory.albums.add(new AlbumCollectionItem(500,"9001","l.album","Album","Album Artist",true));
        NativeInventory.artists.add(new ArtistCollectionItem(600,"","r.artist","Album Artist","unused native artist field",true));
        NativeInventory.albumMembers.put(500L,list);NativeInventory.artistMembers.put(600L,list);
    }
    static void individualLinks(){
        // Official single-resource contracts omit collection pagination parameters.
        // The fixture intentionally has no legacy ?limit=1 alias.
        raw("/v1/me/library/albums/l.album?include=catalog",response(rows(linked("albums","l.album","9001","Album","Album Artist"))));
        raw("/v1/me/library/artists/r.artist?include=catalog",response(rows(linked("artists","r.artist","8001","Album Artist",""))));
    }
    static void listLinks(){
        JSONArray songs=new JSONArray();
        for(Song song:NativeInventory.songs)songs.put(entity("library-songs",song.cloud,song.title,song.artist,song.album).put("attributes",
            new JSONObject().put("name",song.title).put("artistName",song.artist).put("albumName",song.album).put("playParams",new JSONObject().put("catalogId",song.catalog))));
        raw("/v1/me/library/songs?limit=100&include=catalog",response(songs));
        raw("/v1/me/library/albums?limit=100&include=catalog",response(rows(linked("albums","l.album","9001","Album","Album Artist"))));
        raw("/v1/me/library/artists?limit=100&include=catalog",response(rows(linked("artists","r.artist","8001","Album Artist",""))));
    }
    static List<Item> drain(ContentLanguageHostSource source,String scope,int limit)throws Exception{
        List<Item> items=new ArrayList<>();String cursor="";
        for(int pages=0;pages<1000;pages++){
            Page page=source.scan(scope,cursor,limit);items.addAll(page.items);
            if(page.complete){source.validateInventory(scope,page.nextCursor);return items;}
            check(!page.nextCursor.equals(cursor),"native inventory checkpoint advances");cursor=page.nextCursor;
        }
        throw new AssertionError("bounded synthetic inventory did not finish");
    }
    static Item find(List<Item> items,String type,String alias){
        Item result=null;
        for(Item item:items)if(item.resourceType.equals(type)&&item.sourceId.equals(alias))result=item;
        if(result==null)throw new AssertionError("missing typed source "+type+" "+alias);
        return result;
    }
    static String collectionsStart(ContentLanguageHostSource source,int limit)throws Exception{
        String cursor="";
        for(int attempts=0;attempts<200;attempts++){
            Page page=source.scan("downloads",cursor,limit);cursor=page.nextCursor;
            if(new ContentLanguageSourcePolicy.ScanCursor(cursor).phase==1)return cursor;
        }
        throw new AssertionError("song inventory did not finish");
    }
    static boolean collectionModelSupported(ContentLanguageHostSource source,String type,Object model)throws Exception{
        java.lang.reflect.Method convert=ContentLanguageHostSource.class.getDeclaredMethod("collectionRow",String.class,Object.class,int.class);
        convert.setAccessible(true);Object row=convert.invoke(source,type,model,0);
        Field supported=row.getClass().getDeclaredField("supported");supported.setAccessible(true);return supported.getBoolean(row);
    }
    static void nativeAlbumModelContract()throws Exception{
        reset();ContentLanguageHostSource source=source(1);
        AlbumCollectionItem base=new AlbumCollectionItem(500,"9001","l.album","Album","Album Artist",true);
        NativeInventory.Results result=new NativeInventory.Results(Collections.singletonList(base));
        try{
            Object nativeModel=result.getItemAtIndex(0);
            equal(Album.class,nativeModel.getClass(),"native album fixture matches the audited concrete factory return type");
            check(collectionModelSupported(source,"albums",nativeModel),"audited concrete native Album is accepted");
        }finally{result.release();}
        check(collectionModelSupported(source,"albums",base),"existing exact AlbumCollectionItem contract remains supported");
        AlbumCollectionItem unknown=new AlbumCollectionItem(500,"9001","l.album","Album","Album Artist",true){};
        check(!collectionModelSupported(source,"albums",unknown),"arbitrary AlbumCollectionItem subclass is not authorized by inheritance");
        Album compilation=new Album(500,"9001","l.album","Album","Album Artist",true);compilation.contentType=5;
        check(collectionModelSupported(source,"albums",compilation),"audited compilation remains an album source");
        base.contentType=5;
        check(collectionModelSupported(source,"albums",base),"exact AlbumCollectionItem also supports compilation type");
        Album wrongType=new Album(500,"9001","l.album","Album","Album Artist",true);wrongType.contentType=4;
        check(!collectionModelSupported(source,"albums",wrongType),"concrete Album still requires music album content type");
        Album proper=new Album(500,"9001","l.album","Album","Album Artist",true);
        check(!collectionModelSupported(source,"artists",proper),"an Album never becomes an artist source");
        ArtistCollectionItem artist=new ArtistCollectionItem(600,"8001","r.artist","Artist","",false);
        check(collectionModelSupported(source,"artists",artist),"existing exact artist contract is unchanged");
        check(!collectionModelSupported(source,"albums",artist),"an ArtistCollectionItem never becomes an album source");
    }
    static void visibleCompilationSource() throws Exception {
        for(int protectedMember=0;protectedMember<3;protectedMember++){
            reset();seed(2);individualLinks();
            NativeInventory.albums.get(0).contentType=5;
            NativeInventory.albums.add(0,new AlbumCollectionItem(499,"9000","l.other","Other Album","Other Artist",false));
            NativeInventory.songs.get(0).artist="First Performer";
            NativeInventory.songs.get(1).artist="Second Performer";
            if(protectedMember==1)NativeInventory.songs.get(1).endpoint=2;
            if(protectedMember==2)NativeInventory.songs.get(1).custom=true;
            Item observed=new Item("library:500","9001","us",false,false,"Album","Album Artist","","albums");
            Item verified=source(1).verifiedVisibleItem(observed);
            check(verified!=null,"visible compilation PID survives the complete album query and offset reread");
            equal(protectedMember!=0,verified.preserveOriginal,"compilation retains complete member origin protection");
            equal("Album Artist",verified.originalArtist,"compilation credit comes from the album, not a member performer");
        }
    }
    static void oldProfileCollectionGuard() throws Exception {
        reset();seed(1);
        ContentLanguageHostSource source=source(0);
        Page songs=source.scan("downloads","",100);
        equal(1,songs.items.size(),"6.5.2 downloaded song inventory remains supported");
        check(!songs.complete,"song prefix cannot claim a complete collection inventory");
        java.lang.reflect.Method read=ContentLanguageHostSource.class.getDeclaredMethod("readNativeCollections",String.class,boolean.class,String.class,int.class);
        read.setAccessible(true);
        int reads=NativeInventory.reads;
        for(String resource:new String[]{"albums","artists"}) {
            fails(ContentLanguageHostSource.HostBoundaryUnavailableException.class,()->{
                try { read.invoke(source,resource,false,"",100); }
                catch(java.lang.reflect.InvocationTargetException error) {
                    Throwable cause=error.getCause();
                    if(cause instanceof Exception)throw (Exception)cause;
                    throw new AssertionError(cause);
                }
            },"unverified 6.5.2 "+resource+" builder is rejected");
            equal(reads,NativeInventory.reads,"unverified collection never reaches native query");
        }
        fails(ContentLanguageHostSource.HostBoundaryUnavailableException.class,
            ()->source.scan("downloads",songs.nextCursor,100),
            "6.5.2 full download scan reports the unsupported collection boundary");
        check(NativeInventory.operations.stream().allMatch(op->op.startsWith("songs:")),
            "failed full scan performs only verified song/revision reads");
    }
    static void profilesAndPersistedAliases()throws Exception{
        for(int profile=1;profile<2;profile++){
            reset();seed(101);individualLinks();
            ContentLanguageHostSource source=source(profile);List<Item> items=drain(source,"downloads",100);
            Item album=find(items,"albums","library:500"),cloud=find(items,"albums","cloud:l.album");
            check(!album.preserveOriginal&&!cloud.preserveOriginal,"audited native/member operations qualify both album memberships profile "+profile);
            equal("9001",album.catalogId,"album retains its exact catalog association");
            equal("Album Artist",album.originalArtist,"album artist is read from album model, never member performer");
            equal("",album.originalAlbum,"album field group is independent");
            check(album.downloaded&&cloud.downloaded,"downloaded collections keep offline metadata pin");
            Item artist=find(items,"artists","library:600"),cloudArtist=find(items,"artists","cloud:r.artist");
            check(!artist.preserveOriginal&&!cloudArtist.preserveOriginal,"missing native artist catalog resolves only through official cloud association");
            equal("8001",artist.catalogId,"artist uses official unique same-source catalog");
            equal("",artist.originalArtist,"artist baseline excludes unused native artist field");
            equal("",artist.originalAlbum,"artist baseline has no song album");
            check(NativeInventory.operations.contains("album-members:0:100001:false"),"album membership proof requests the complete bounded native result");
            check(NativeInventory.operations.contains("artist-members:0:100001:false"),"artist membership proof requests the complete bounded native result");
            equal(NativeInventory.filterCreates,NativeInventory.filterReleases,"every completed membership filter released once");
            check(NativeInventory.filters.stream().anyMatch(f->f.role().equals("album_artist")),"host factory preserves AlbumArtist role");
            check(NativeInventory.referenceReleases>0,"raw native subscription provenance references released");
            equal(0,NativeInventory.borrowedModelReads,"host factory reads DTO while owning result is live");

            Store store=new Store(new File(root,"display"),16L*1024*1024);
            Job job=store.begin(source.accountNamespace(),"zh-Hans",1,"downloads",false);Ticket ticket=job.ticket;
            Result result=new Result(Outcome.SUPPORTED_RESPONSE,"9001","us","zh-Hans","","目标专辑","目标专辑艺人","","fixture-only","albums");
            check(store.activate(job,album,result,t->true)!=null,"native alias can be persisted only after valid display result");
            check(store.activate(job,cloud,result,t->true)!=null,"verified cloud alias merges into same typed entry");
            store.close();
            try(Store reopened=new Store(new File(root,"display"),16L*1024*1024)){
                Entry restored=reopened.load(ticket.account,ticket.language).get(album.identityKey());
                check(restored!=null&&restored.allowsSource("library:500")&&restored.allowsSource("cloud:l.album")&&restored.downloaded,
                    "cold cache retains typed PID/cloud memberships and offline pin");
            }
        }
    }
    static void remoteReuseAndRole()throws Exception{
        reset();seed(2);listLinks();NativeInventory.artists.get(0).contentType=33;
        ContentLanguageHostSource source=source(1);List<Item> items=drain(source,"library",100);
        check(!find(items,"albums","cloud:l.album").preserveOriginal,"remote album first append is already source verified");
        check(!find(items,"artists","cloud:r.artist").preserveOriginal,"remote artist first append is already source verified");
        check(!find(items,"albums","library:500").preserveOriginal,"appended native phase actively includes album PID");
        check(!find(items,"artists","library:600").preserveOriginal,"appended native phase actively includes artist PID");
        check(NativeInventory.filters.stream().anyMatch(f->f.role().equals("artist")),"factory preserves explicit Artist role too");
        equal(6,Server.requests,"three validated cloud page passes reused without per-collection HTTP");
    }
    static void preservedAndAmbiguous()throws Exception{
        for(int bad=0;bad<3;bad++){
            reset();seed(2);individualLinks();
            Song sibling=NativeInventory.songs.get(1);
            if(bad==0)sibling.endpoint=2;else if(bad==1)sibling.custom=true;else sibling.endpoint=0;
            List<Item> items=drain(source(1),"downloads",100);
            check(find(items,"albums","library:500").preserveOriginal,"non-downloaded imported/custom/unknown sibling protects album "+bad);
            check(find(items,"albums","cloud:l.album").preserveOriginal,"protected sibling cannot gain cloud alias "+bad);
            check(find(items,"artists","library:600").preserveOriginal,"actual artist members receive the same source protection "+bad);
        }
        reset();seed(1);individualLinks();
        JSONObject ambiguous=linked("albums","l.album","9001","Album","Album Artist");
        ambiguous.put("relationships",new JSONObject().put("catalog",new JSONObject().put("data",
            rows(entity("albums","9001","Album","Album Artist",""),entity("albums","9002","Another edition","Album Artist","")))));
        raw("/v1/me/library/albums/l.album?include=catalog",response(rows(ambiguous)));
        List<Item> ambiguousItems=drain(source(1),"downloads",100);
        check(find(ambiguousItems,"albums","library:500").preserveOriginal,"multiple catalog variants veto native identity too");
        check(find(ambiguousItems,"albums","cloud:l.album").preserveOriginal,"multiple candidates never choose first");
        reset();seed(1);individualLinks();NativeInventory.albums.get(0).catalog="0";
        check(find(drain(source(1),"downloads",100),"albums","library:500").preserveOriginal,"nonempty invalid native id is not repaired by a cloud candidate");

        reset();seed(1);individualLinks();NativeInventory.albums.get(0).catalog="9002";
        check(find(drain(source(1),"downloads",100),"albums","library:500").preserveOriginal,"native/catalog relationship disagreement refuses another release");
        reset();seed(1);listLinks();NativeInventory.albumMembers.put(500L,Collections.emptyList());
        check(find(drain(source(1),"library",100),"albums","library:500").preserveOriginal,"empty membership cannot authorize a collection");

        reset();seed(1);individualLinks();
        NativeInventory.albums.add(new AlbumCollectionItem(501,"9001","l.album","Album","Album Artist",true));
        NativeInventory.albumMembers.put(501L,NativeInventory.albumMembers.get(500L));
        List<Item> collision=drain(source(1),"downloads",100);
        check(find(collision,"albums","cloud:l.album").preserveOriginal,"ambiguous cloud to native PID mapping cannot choose one group");
    }
    static void downloadedIntersection()throws Exception {
        reset();seed(101);individualLinks();
        NativeInventory.albums.get(0).downloaded=false;NativeInventory.artists.get(0).downloaded=false;
        List<Item> partial=drain(source(1),"downloads",100);
        check(find(partial,"albums","library:500").downloaded&&!find(partial,"albums","library:500").preserveOriginal,
            "one downloaded member pins a partial album although collection Downloaded flag is false");
        check(find(partial,"artists","library:600").downloaded&&!find(partial,"artists","library:600").preserveOriginal,
            "one downloaded member pins artist independently of collection Downloaded semantics");
        check(NativeInventory.operations.contains("album-members:0:100001:false"),"partial album proves every non-downloaded sibling in the complete result");
        check(NativeInventory.operations.stream().noneMatch(op->(op.startsWith("albums:")||op.startsWith("artists:"))&&op.endsWith(":true")),
            "download scope never invokes the unproven collection Downloaded filter");

        reset();seed(2);
        for(Song song:NativeInventory.songs){song.downloadIndexed=false;song.downloaded=true;}
        List<Item> absent=drain(source(1),"downloads",100);
        check(absent.isEmpty(),"unfiltered Song and collection flags cannot fabricate a local download intersection");
        equal(0,Server.requests,"zero download intersection requires no unrelated cloud reads");

        reset();seed(101);NativeInventory.albums.clear();NativeInventory.artists.clear();
        NativeInventory.albumMembers.clear();NativeInventory.artistMembers.clear();
        for(int i=0;i<101;i++) {
            Song member=NativeInventory.songs.get((i+1)%101);
            NativeInventory.albums.add(new AlbumCollectionItem(500+i,Integer.toString(9001+i),"l.album"+i,"Album "+i,"Album Artist",false));
            NativeInventory.artists.add(new ArtistCollectionItem(700+i,"","r.artist"+i,"Artist "+i,"",false));
            NativeInventory.albumMembers.put(500L+i,Collections.singletonList(member));
            NativeInventory.artistMembers.put(700L+i,Collections.singletonList(member));
        }
        raw("/v1/me/library/albums/l.album100?include=catalog",response(rows(linked("albums","l.album100","9101","Album 100","Album Artist"))));
        raw("/v1/me/library/artists/r.artist100?include=catalog",response(rows(linked("artists","r.artist100","8101","Artist 100",""))));
        List<Item> late=drain(source(1),"downloads",100);
        check(find(late,"albums","library:600").downloaded,"download intersection on third collection page is retained");
        check(find(late,"artists","library:800").downloaded,"artist intersection beyond first native page is retained");
        equal(5,late.size(),"only one downloaded Song plus two typed collection alias pairs are selected");
        check(NativeInventory.operations.contains("albums:50:50:false")&&NativeInventory.operations.contains("albums:100:50:false"),
            "download album inventory exhausts all collection pages");
        check(NativeInventory.operations.contains("artists:50:50:false")&&NativeInventory.operations.contains("artists:100:50:false"),
            "download artist inventory exhausts all collection pages");
        equal(2,Server.requests,"official cloud reads occur only for the two actual downloaded collections");
        equal(NativeInventory.filterCreates,NativeInventory.filterReleases,"all partial and no-intersection membership filters release");
        equal(0,NativeInventory.borrowedModelReads,"collection page/result lifetime is protected across full scan");
    }
    static String collectionFailure(String reason)throws Exception {
        String event=HostRuntime.collectionInventoryEvents.poll(3,TimeUnit.SECONDS);
        check(event!=null,"collection boundary must reach bounded critical diagnostics: "+reason);
        check(event.contains("reason="+reason),"fixed collection failure reason: "+reason);
        check(event.contains("stage=native_collection_inventory")&&event.contains("limit=100001"),"native inventory boundary and requested range recorded");
        check(event.matches(".* resource=[a-f0-9]{24} .*"),"collection resource is HMAC only");
        check(event.matches(".* model=[a-f0-9]{24} .*"),"native collection model is HMAC only");
        check(!event.contains("Album Artist")&&!event.contains("library:500")&&!event.contains("l.album"),"collection failure records no original tags or raw identity");
        return event;
    }
    static void collectionBoundaryDiagnostics()throws Exception {
        // A negative count is invalid; a complete native snapshot above the
        // proof capacity is an explicit limit failure before reading members.
        for(int count:new int[]{100001,-2}) {
            reset();seed(1);individualLinks();ContentLanguageHostSource source=source(1);
            String start=collectionsStart(source,100);HostRuntime.collectionInventoryEvents.clear();
            NativeInventory.memberCountOverride=count;
            NativeInventory.onMemberItem=index->{throw new AssertionError("invalid/overflow count must stop before model access");};
            // Saturate ordinary detail: this failure must use the independent lane.
            for(int i=0;i<180;i++)ContentLanguageTrace.event("CONTENT_FIXTURE_INVENTORY_NOISE","count",Integer.toString(i));
            if(count<0)fails(ContentLanguageHostSource.InventoryChangedException.class,()->source.scan("downloads",start,100),"negative native member count remains blocked");
            else fails(ContentLanguageInventoryIndex.LimitException.class,()->source.scan("downloads",start,100),"overflow sentinel cannot authorize a truncated native snapshot");
            String event=collectionFailure(count<0?"invalid_member_count":"member_snapshot_limit_exceeded");
            check(event.contains("count="+count)&&event.contains("offset=0")&&event.contains("current=true"),"count boundary retains exact requested capacity and current revision status");
            equal(NativeInventory.filterCreates,NativeInventory.filterReleases,"count rejection releases owned filter");
        }
        reset();seed(1);individualLinks();ContentLanguageHostSource invalid=source(1);
        String invalidStart=collectionsStart(invalid,100);HostRuntime.collectionInventoryEvents.clear();
        NativeInventory.invalidMemberResult=true;
        fails(ContentLanguageHostSource.InventoryChangedException.class,()->invalid.scan("downloads",invalidStart,100),"invalidated native result never becomes empty membership");
        check(collectionFailure("member_result_invalidated").contains("count=-1"),"invalidated result count is explicitly unread");
        equal(NativeInventory.filterCreates,NativeInventory.filterReleases,"invalidated result releases filter");

        reset();seed(124);individualLinks();ContentLanguageHostSource snapshot=source(1);
        String snapshotStart=collectionsStart(snapshot,100);HostRuntime.collectionInventoryEvents.clear();
        NativeInventory.fullMemberResults=true;
        NativeInventory.onMemberItem=index->{if(index==100)NativeInventory.memberCountOverride=123;};
        fails(ContentLanguageHostSource.InventoryChangedException.class,()->snapshot.scan("downloads",snapshotStart,100),"member count changing in the second local chunk remains a hard stop");
        String event=collectionFailure("member_result_snapshot_changed");
        check(event.contains("offset=100")&&event.contains("count=124")&&event.contains("current=true"),"result mutation is distinguished from an unchanged native library revision");
        equal(NativeInventory.filterCreates,NativeInventory.filterReleases,"snapshot mismatch releases its owned filter");

        reset();seed(1);individualLinks();ContentLanguageHostSource global=source(1);
        String globalStart=collectionsStart(global,100);HostRuntime.collectionInventoryEvents.clear();
        NativeInventory.onMemberRead=()->NativeInventory.downloads++;
        fails(ContentLanguageHostSource.InventoryChangedException.class,()->global.scan("downloads",globalStart,100),"first-page global inventory revision change still stops");
        check(collectionFailure("member_inventory_revision_changed").contains("current=false"),"initial member result cannot bypass the full inventory revision");
        equal(NativeInventory.filterCreates,NativeInventory.filterReleases,"global revision rejection releases owned filter");
    }
    static void tailRecoveryAndGuards()throws Exception{
        reset();seed(1);individualLinks();ContentLanguageHostSource source=source(1);
        String start=collectionsStart(source,1);Page first=source.scan("downloads",start,1);
        equal("library:500",first.items.get(0).sourceId,"one-item page first emits native alias");
        int requests=Server.requests,memberReads=NativeInventory.memberReads;
        ContentLanguageHostSource cold=source(1);Page tail=cold.scan("downloads",first.nextCursor,1);
        equal("cloud:l.album",tail.items.get(0).sourceId,"cold resume keeps the durable cloud alias tail");
        equal(requests,Server.requests,"alias tail resume does not refetch HTTP");
        equal(memberReads,NativeInventory.memberReads,"alias tail resume revalidates revision without inventing fresh membership proof");
        NativeInventory.cloud++;
        ContentLanguageHostSource changed=source(1);
        fails(ContentLanguageHostSource.InventoryChangedException.class,()->changed.scan("downloads",first.nextCursor,1),"changed native revision rejects durable alias tail");
        NativeInventory.cloud--;
        com.apple.android.music.storeapi.model.Account.dsid=202;ContentLanguageHostSource other=source(1);
        fails(IOException.class,()->other.scan("downloads",first.nextCursor,1),"other account cannot read durable collection snapshot");
        com.apple.android.music.storeapi.model.Account.dsid=101;

        reset();seed(101);individualLinks();
        List<Song> duplicated=new ArrayList<>(NativeInventory.albumMembers.get(500L));duplicated.set(100,duplicated.get(0));NativeInventory.albumMembers.put(500L,duplicated);
        ContentLanguageHostSource duplicate=source(1);String duplicateStart=collectionsStart(duplicate,100);
        fails(ContentLanguageHostSource.InventoryChangedException.class,()->duplicate.scan("downloads",duplicateStart,100),"member repeated across local chunks cannot prove completeness");

        reset();seed(1);individualLinks();ContentLanguageHostSource revised=source(1);String revisionStart=collectionsStart(revised,100);
        NativeInventory.onMemberRead=()->NativeInventory.cloud++;
        fails(ContentLanguageHostSource.InventoryChangedException.class,()->revised.scan("downloads",revisionStart,100),"revision changing during member query cannot publish a collection");
    }
    static void damagedSnapshotFlags()throws Exception {
        reset();String account=ContentLanguageCache.digest("fixture-snapshot-account");
        ContentLanguageInventorySnapshot snapshots=new ContentLanguageInventorySnapshot(root);
        for(boolean preserve:new boolean[]{false,true})for(boolean downloaded:new boolean[]{false,true}) {
            String cursor=snapshots.save(account,Collections.singletonList(new Item("library:500","9001","",downloaded,preserve,"Album","Album Artist","","albums")));
            Item restored=snapshots.read(account,cursor,1).items.get(0);
            equal(preserve,restored.preserveOriginal,"valid explicit preserve flag survives snapshot");
            equal(downloaded,restored.downloaded,"valid explicit downloaded flag survives snapshot");
        }
        for(String flag:new String[]{"preserve","downloaded"})for(String bad:new String[]{null,"TRUE","tru",""}) {
            reset();seed(2);individualLinks();NativeInventory.songs.get(1).custom=true;
            ContentLanguageHostSource initial=source(1);
            String start=collectionsStart(initial,1);Page first=initial.scan("downloads",start,1);
            check(first.items.get(0).preserveOriginal&&first.items.get(0).downloaded,"protected partial album is staged before corruption");
            ContentLanguageSourcePolicy.ScanCursor outer=new ContentLanguageSourcePolicy.ScanCursor(first.nextCursor);
            ContentLanguageSourcePolicy.CollectionCursor inner=new ContentLanguageSourcePolicy.CollectionCursor(outer.inner);
            String token=inner.snapshotCursor.split(":")[0];
            File page=new File(new File(new File(root,initial.accountNamespace()),"cache-"+token),"0.page");
            byte[] original=Files.readAllBytes(page.toPath());Properties values=new Properties();
            try(java.io.InputStream in=Files.newInputStream(page.toPath())){values.load(in);}
            if(bad==null)values.remove("1."+flag);else values.setProperty("1."+flag,bad);
            try(java.io.OutputStream out=Files.newOutputStream(page.toPath())){values.store(out,"synthetic corruption");}
            ContentLanguageHostSource cold=source(1);
            fails(IOException.class,()->cold.scan("downloads",first.nextCursor,1),"damaged "+flag+" cannot relax a protected durable alias");
            check(page.isFile(),"invalid snapshot read preserves evidence for an explicit rescan");
            Files.write(page.toPath(),original);
            Page recovered=source(1).scan("downloads",first.nextCursor,1);
            check(recovered.items.get(0).preserveOriginal&&recovered.items.get(0).downloaded,"restored flags keep protection and offline pin");
        }
    }
    static void boundedAssociationMemo()throws Exception {
        reset();seed(1);individualLinks();ContentLanguageHostSource source=source(1);
        String start=collectionsStart(source,100);
        Field bytes=ContentLanguageHostSource.class.getDeclaredField("collectionAssociationBytes");bytes.setAccessible(true);
        java.lang.reflect.Method trust=ContentLanguageHostSource.class.getDeclaredMethod("ensureNativeTrust",String.class);trust.setAccessible(true);
        trust.invoke(source,source.accountNamespace());
        // Simulate a nearly full existing memo without allocating tens of MiB.
        // The actual next entry carries a bounded but large valid original field.
        bytes.setLong(source,32L*1024*1024-512);
        String large=String.join("",Collections.nCopies(4096,"A"));
        raw("/v1/me/library/albums/l.album?include=catalog",response(rows(linked("albums","l.album","9001",large,"Album Artist"))));
        fails(ContentLanguageInventoryIndex.LimitException.class,()->source.scan("downloads",start,100),
            "association capacity fails explicitly before retaining an unbounded memo");
        equal(32L*1024*1024-512,bytes.getLong(source),"rejected association does not change committed byte accounting");
        equal("Album",NativeInventory.albums.get(0).title,"association capacity failure does not mutate host fields");
        java.lang.reflect.Method reset=ContentLanguageHostSource.class.getDeclaredMethod("resetTrust",String.class);reset.setAccessible(true);
        reset.invoke(source,source.accountNamespace());
        equal(0L,bytes.getLong(source),"new native trust scan resets association byte budget");
    }
    static void cancellationOwnership()throws Exception{
        reset();seed(1);individualLinks();ContentLanguageHostSource source=source(1);String start=collectionsStart(source,100);
        NativeInventory.deferNextMember=true;NativeInventory.subscribed=new CountDownLatch(1);
        AtomicReference<Throwable> failure=new AtomicReference<>();
        Thread worker=new Thread(()->{try{source.scan("downloads",start,100);}catch(Throwable error){failure.set(error);}});
        worker.start();check(NativeInventory.subscribed.await(3,TimeUnit.SECONDS),"pending native member operation was subscribed");
        worker.interrupt();worker.join(3000);
        check(!worker.isAlive()&&failure.get() instanceof InterruptedException,"interrupted scan exits with incomplete evidence");
        equal(1,NativeInventory.filterCreates,"one filter retained by pending operation");
        equal(0,NativeInventory.filterReleases,"cancelled native operation filter is not freed while retained");
        int released=NativeInventory.resultReleases;NativeInventory.lateSuccess.run();
        equal(released+1,NativeInventory.resultReleases,"late result is released without publication");
        fixture.NativeInventory.Filter retained=NativeInventory.filters.get(0);
        retained.getClass().getMethod("d").invoke(retained);
        equal(1,NativeInventory.filterReleases,"simulated host final owner releases the deferred filter once");
    }
    static void cancellationBeforeSubscription()throws Exception {
        reset();seed(1);individualLinks();ContentLanguageHostSource source=source(1);String start=collectionsStart(source,100);
        NativeInventory.deferNextMember=true;NativeInventory.subscribed=new CountDownLatch(1);
        NativeInventory.onMemberRead=()->ContentLanguageRuntime.generation++;
        AtomicReference<Throwable> failure=new AtomicReference<>();
        Thread worker=new Thread(()->{try{source.scan("downloads",start,100);}catch(Throwable error){failure.set(error);}});
        worker.start();
        try {
            check(NativeInventory.subscribed.await(3,TimeUnit.SECONDS),"policy switch occurs before native pending subscription returns");
            worker.join(3000);
            check(!worker.isAlive()&&failure.get() instanceof CancellationException,
                "native await uses original task epoch and cancels without waiting for the 45-second deadline");
            equal(0,NativeInventory.filterReleases,"pre-subscription cancellation still cannot free an outstanding native filter");
            int released=NativeInventory.resultReleases;NativeInventory.lateSuccess.run();
            equal(released+1,NativeInventory.resultReleases,"old-policy late result is released without publication");
        } finally {
            if(worker.isAlive()){worker.interrupt();worker.join(3000);}
            for(fixture.NativeInventory.Filter filter:NativeInventory.filters)
                if(!filter.released())filter.getClass().getMethod("d").invoke(filter);
        }
    }
    static void editedCollectionBaseline()throws Exception{
        reset();seed(1);individualLinks();NativeInventory.albums.get(0).title="Personal album title";
        ContentLanguageHostSource source=source(1);Item edited=find(drain(source,"downloads",100),"albums","library:500");
        JSONArray supported=new JSONArray().put("en-US").put("zh-Hans");
        raw("/v1/storefronts/us",response(rows(new JSONObject().put("id","us").put("type","storefronts").put("attributes",
            new JSONObject().put("supportedLanguageTags",supported).put("defaultLanguageTag","en-US")))));
        Server.typed.put("albums/9001:en-US",new Response(new Response.Entity("albums","9001","Album","Album Artist","")));
        Server.typed.put("albums/9001:zh-Hans",new Response(new Response.Entity("albums","9001","目标专辑","目标艺人","")));
        equal(Outcome.CUSTOM_PRESERVED,source.fetch(edited,"zh-Hans",true).outcome,"member origin proof never bypasses official full original tag comparison");
        equal("Personal album title",NativeInventory.albums.get(0).title,"collection scan never writes host user title");
        equal("Performer",NativeInventory.songs.get(0).artist,"collection scan never replaces song artist with album artist");
    }
    public static void main(String[] args)throws Exception{
        collectionBoundaryDiagnostics();visibleCompilationSource();nativeAlbumModelContract();oldProfileCollectionGuard();profilesAndPersistedAliases();remoteReuseAndRole();preservedAndAmbiguous();downloadedIntersection();tailRecoveryAndGuards();damagedSnapshotFlags();boundedAssociationMemo();cancellationOwnership();cancellationBeforeSubscription();editedCollectionBaseline();
        System.out.println(checks+" native collection production-adapter assertions passed; real host query ABI and displayed language require device validation");
    }
}
