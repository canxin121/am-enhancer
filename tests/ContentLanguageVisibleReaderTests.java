package cn.cxits.amenhancer;

import java.io.File;
import java.lang.reflect.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import fixture.*;
import org.json.*;
import com.apple.android.music.model.Song;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Actual source instances and guards; synthetic host responses only. */
public final class ContentLanguageVisibleReaderTests {
    private static int checks;
    private static void check(boolean ok,String reason){checks++;if(!ok)throw new AssertionError(reason);}
    private static Object field(Object owner,String name)throws Exception{Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private static void set(String name,Object value)throws Exception{Field f=ContentLanguageHostSource.class.getDeclaredField(name);f.setAccessible(true);f.set(null,value);}
    private static final class Task<T> {
        final AtomicReference<T> result=new AtomicReference<>();final AtomicReference<Throwable> failure=new AtomicReference<>();final Thread thread;
        Task(Callable<T> action,String name){thread=new Thread(()->{try{result.set(action.call());}catch(Throwable error){failure.set(error);}},name);thread.setDaemon(true);thread.start();}
        T get()throws Exception{thread.join(5000);check(!thread.isAlive(),"bounded source task completed");if(failure.get()!=null)throw new AssertionError("source failed",failure.get());return result.get();}
        void failed(Class<?> type)throws Exception{thread.join(5000);check(!thread.isAlive()&&type.isInstance(failure.get())&&result.get()==null,"stale source task rejected: "+type.getSimpleName());}
    }
    private static void waiting(Thread thread)throws Exception{
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
        while(thread.isAlive()&&thread.getState()!=Thread.State.TIMED_WAITING&&System.nanoTime()<until)Thread.sleep(2);
        check(thread.isAlive()&&thread.getState()==Thread.State.TIMED_WAITING,"second source reached its guarded wait");
    }
    private static ContentLanguageHostSource fresh(int profile,File root)throws Exception{
        NativeInventory.reset();Server.raw.clear();Server.typed.clear();Server.requests=Server.typedRequests=0;
        Server.onRead=null;Server.onTyped=null;Server.onRaw=null;Server.onRawInvoke=null;
        ContentLanguageRequestHooks.reset();ContentLanguageRuntime.current=true;ContentLanguageRuntime.generation++;ContentLanguageRuntime.preparation++;
        com.apple.android.music.storeapi.model.Account.dsid=101;com.apple.android.music.storeapi.model.Account.sf="us";
        Field all=ContentLanguageHostSource.class.getDeclaredField("PROFILES");all.setAccessible(true);
        set("profile",((Object[])all.get(null))[profile]);set("api",profile==0?new s8.F():new u8.E());set("accountHooksReady",true);
        return new ContentLanguageHostSource(ContentLanguageVisibleReaderTests.class.getClassLoader(),"synthetic-visible-reader-salt",root);
    }
    private static JSONArray array(JSONObject...rows){JSONArray values=new JSONArray();for(JSONObject row:rows)values.put(row);return values;}
    private static JSONObject entity(String type,String id,String title,String artist,String album){return new JSONObject().put("type",type).put("id",id)
        .put("attributes",new JSONObject().put("name",title).put("artistName",artist).put("albumName",album));}
    private static JSONObject response(JSONObject value){return new JSONObject().put("data",array(value));}
    private static void raw(String path,JSONObject body){ContentLanguageInventoryFixtureTests.raw(path,body);}
    private static void nativeAlbum(){
        Song song=new Song(11,"101","Song","Album Artist","Album","i.song",true);NativeInventory.songs.add(song);
        NativeInventory.albums.add(new com.apple.android.music.model.Album(500,"9001","l.album","Album","Album Artist",true));
        NativeInventory.albumMembers.put(500L,Collections.singletonList(song));
        JSONObject album=entity("library-albums","l.album","Album","Album Artist","");
        album.put("relationships",new JSONObject().put("catalog",new JSONObject().put("data",array(entity("albums","9001","Album","Album Artist","")))));
        raw("/v1/me/library/albums/l.album?include=catalog",response(album));
    }
    private static Item observedAlbum(String source){return new Item(source,"9001","",false,false,"Album","Album Artist","","albums");}
    private static void factoryAndEvidence()throws Exception{
        File root=new File(Files.createTempDirectory("visible-reader-parent-").toFile(),"inventory");
        ContentLanguageHostSource parent=fresh(1,root);nativeAlbum();
        ContentLanguageHostSource first=parent.forkVisibleReader(0),second=parent.forkVisibleReader(1);
        check(first!=second&&first!=parent,"two lanes own different mutable source instances");
        check(NativeInventory.reads==0&&Server.requests==0&&!root.exists(),"fork is pure construction without native, HTTP or directory I/O");
        check(first.accountNamespace().equals(parent.accountNamespace())&&second.accountNamespace().equals(parent.accountNamespace()),"lanes retain the parent account namespace salt");
        check(!field(first,"inventoryRoot").equals(field(second,"inventoryRoot")),"lane inventory paths cannot alias");
        for(int bad:new int[]{-1,ContentLanguageConcurrency.VISIBLE_RESOURCES})try{parent.forkVisibleReader(bad);throw new AssertionError("bad lane accepted");}catch(IllegalArgumentException expected){checks++;}
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        NativeInventory.onRead=()->{entered.countDown();try{if(!release.await(3,TimeUnit.SECONDS))throw new AssertionError("cold proof not released");}catch(InterruptedException e){throw new AssertionError(e);}};
        Task<Item> a=new Task<>(()->first.verifiedVisibleItem(observedAlbum("library:500")),"synthetic-visible-0");
        check(entered.await(2,TimeUnit.SECONDS),"first source owns the cold native proof");
        Task<Item> b=new Task<>(()->second.verifiedVisibleItem(observedAlbum("cloud:l.album")),"synthetic-visible-1");
        try{waiting(b.thread);check(NativeInventory.reads==1,"second source joins the same cold proof without starting another full scan");}
        finally{release.countDown();}
        Item pa=a.get(),pb=b.get();
        check(pa!=null&&pb!=null&&!pa.preserveOriginal&&!pb.preserveOriginal&&pa.catalogId.equals("9001")&&pb.catalogId.equals("9001"),"both native and cloud owners retain complete same-edition proof");
        check(pa.sourceId.equals("library:500")&&pb.sourceId.equals("cloud:l.album"),"sharing evidence does not exchange row aliases");
        int fullSongs=0,fullAlbums=0;
        for(String operation:NativeInventory.operations){if(operation.startsWith("songs:0:"+PAGE_SIZE+":"))fullSongs++;if(operation.equals("albums:0:"+PAGE_SIZE+":false"))fullAlbums++;}
        check(fullSongs==2,"library and downloads each have exactly one complete cold pass");
        check(fullAlbums==1&&NativeInventory.memberReads==1,"immutable collection index and member proof are shared without duplicated native queries");
        check(Server.requests==1,"the exact library catalog association is read once for both owners");
        check(field(first,"visibleNativeProof")!=field(second,"visibleNativeProof"),"mutable native proof maps remain privately owned");
        check(second.verifiedVisibleItem(new Item("library:500","9999","",false,false,"Album","Album Artist","","albums"))==null,"shared proof cannot authorize another release ID");
        check(second.verifiedVisibleItem(new Item("library:500","9001","",false,false,"Edited","Album Artist","","albums"))==null,"shared proof retains exact original group checks");
        check(second.verifiedVisibleItem(observedAlbum("cloud:l.unknown"))==null,"equal labels cannot acquire an unknown source alias");
        NativeInventory.cloud++;
        try{second.verifiedVisibleItem(observedAlbum("library:500"));throw new AssertionError("stale revision accepted");}catch(ContentLanguageHostSource.InventoryChangedException expected){checks++;}
        NativeInventory.songs.get(0).uploaded=true;
        Item protectedItem=second.verifiedVisibleItem(observedAlbum("library:500"));
        check(protectedItem!=null&&protectedItem.preserveOriginal,"changed revision rebuilds membership and protects an imported member");
        Item sibling=parent.forkVisibleReader(0).verifiedVisibleItem(observedAlbum("library:500"));
        check(sibling!=null&&sibling.preserveOriginal,"a shared protected collection never becomes positive authority");
    }
    private static Item catalogAlbum(String id){return new Item("catalog:albums:"+id,id,"us",false,false,"Album "+id,"Artist","","albums");}
    private static void revokedNativeOwner()throws Exception{
        for(boolean preparation:new boolean[]{false,true}){
            ContentLanguageHostSource parent=fresh(1,null),first=parent.forkVisibleReader(0),second=parent.forkVisibleReader(1);nativeAlbum();
            AtomicBoolean allowed=new AtomicBoolean(true);NativeInventory.onRead=()->{if(preparation)ContentLanguageRuntime.preparation++;else allowed.set(false);};
            try{first.verifiedVisibleItem(observedAlbum("library:500"),allowed::get);throw new AssertionError("revoked native reader survived");}
            catch(CancellationException expected){checks++;}
            Item proof=second.verifiedVisibleItem(observedAlbum("library:500"),()->true);
            check(proof!=null&&!proof.preserveOriginal&&NativeInventory.memberReads==1,"new owner rebuilds evidence after "+(preparation?"preparation":"task")+" cancellation instead of consuming the failed flight");
        }
    }
    private static void cancelledNativeWait()throws Exception{
        for(boolean preparation:new boolean[]{false,true}){
            ContentLanguageHostSource parent=fresh(1,null),first=parent.forkVisibleReader(0),second=parent.forkVisibleReader(1);nativeAlbum();
            NativeInventory.deferNextMember=true;NativeInventory.subscribed=new CountDownLatch(1);AtomicBoolean allowed=new AtomicBoolean(true);
            Task<Item> pending=new Task<>(()->first.verifiedVisibleItem(observedAlbum("library:500"),allowed::get),"synthetic-visible-0");
            check(NativeInventory.subscribed.await(2,TimeUnit.SECONDS),"native source is waiting on its independently owned member callback");
            if(preparation)ContentLanguageRuntime.preparation++;else allowed.set(false);
            try{pending.failed(CancellationException.class);check(NativeInventory.filters.stream().anyMatch(filter->!filter.released()),"cancelled native waiter leaves the host-owned filter alive until actual completion");}
            finally{if(NativeInventory.lateSuccess!=null)NativeInventory.lateSuccess.run();for(NativeInventory.Filter filter:NativeInventory.filters)if(!filter.released())filter.getClass().getMethod("d").invoke(filter);}
            check(NativeInventory.resultReleaseAfterFilter==0,"late native callback releases its result before the synthetic host releases its filter");
            Item next=second.verifiedVisibleItem(observedAlbum("library:500"),()->true);
            check(next!=null&&!next.preserveOriginal&&NativeInventory.memberReads==2,"new native owner retries only the cancelled member proof, with no failed-proof authority");
        }
    }
    private static void albumDocuments(String id,String target){
        for(String language:new String[]{"en-US","zh-Hans"}){
            String title=language.equals("en-US")?"Album "+id:target;
            Server.typed.put("albums/"+id+":"+language,new Response(new Response.Entity("albums",id,title,"Artist","")));
            raw("/v1/catalog/us/albums/"+id+"?l="+language,response(entity("albums",id,title,"Artist","")));
        }
    }
    private static void parsedMemoAndOverlap()throws Exception{
        ContentLanguageHostSource parent=fresh(0,null);ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        albumDocuments("9001","中文专辑一");albumDocuments("9002","中文专辑二");
        ContentLanguageHostSource first=parent.forkVisibleReader(0),second=parent.forkVisibleReader(1);
        CountDownLatch pair=new CountDownLatch(2);AtomicBoolean overlap=new AtomicBoolean(true);
        Server.onTyped=key->{if(!key.endsWith(":en-US"))return;pair.countDown();try{if(!pair.await(2,TimeUnit.SECONDS))overlap.set(false);}catch(InterruptedException e){throw new AssertionError(e);}};
        Task<Result> a=new Task<>(()->first.fetch(catalogAlbum("9001"),"zh-Hans",false),"synthetic-visible-0");
        Task<Result> b=new Task<>(()->second.fetch(catalogAlbum("9002"),"zh-Hans",false),"synthetic-visible-1");
        check(a.get().title.equals("中文专辑一")&&b.get().title.equals("中文专辑二")&&overlap.get(),"same host client serves independent exact-ID name reads concurrently");
        Server.onTyped=null;int raw=Server.requests,typed=Server.typedRequests;
        Result warm=second.fetch(catalogAlbum("9001"),"zh-Hans",false);
        check(warm.title.equals("中文专辑一")&&Server.requests==raw&&Server.typedRequests==typed,"another lane reuses exact parsed name, capability and field materials without duplicate HTTP");
        albumDocuments("9001","刷新后的专辑");Result forced=second.fetch(catalogAlbum("9001"),"zh-Hans",true);
        check(forced.title.equals("刷新后的专辑")&&Server.typedRequests>typed&&Server.requests>raw,"force bypasses all shared parsed material hits");
        raw=Server.requests;typed=Server.typedRequests;
        check(first.fetch(catalogAlbum("9001"),"zh-Hans",false).title.equals("刷新后的专辑")&&Server.typedRequests==typed&&Server.requests==raw,"newer shared material supersedes another lane's older private hit without another read");
        raw=Server.requests;typed=Server.typedRequests;ContentLanguageRuntime.generation++;
        check(second.fetch(catalogAlbum("9001"),"zh-Hans",false).title.equals("刷新后的专辑")&&Server.typedRequests>typed&&Server.requests>raw,"new policy cannot consume old shared name or field material");
    }
    private static void rawFlight(String boundary)throws Exception{
        ContentLanguageHostSource parent=fresh(0,null),first=parent.forkVisibleReader(0),second=parent.forkVisibleReader(1);
        String path="/v1/catalog/us/albums/9001?l=zh-Hans",body="synthetic-shared-body";Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl(path),body);
        List<Runnable> completions=new CopyOnWriteArrayList<>();AtomicInteger calls=new AtomicInteger();CountDownLatch firstCall=new CountDownLatch(1),secondCall=new CountDownLatch(2);
        Server.onRawInvoke=(url,callback,response)->{calls.incrementAndGet();completions.add(()->((kotlin.coroutines.Continuation)callback).resumeWith(response));firstCall.countDown();secondCall.countDown();return zg.a.COROUTINE_SUSPENDED;};
        Task<String> a=new Task<>(()->first.readAuthorizedJson(path,4096),"synthetic-visible-0");
        check(firstCall.await(2,TimeUnit.SECONDS),"first exact raw read reached the host callback boundary");
        if(boundary.equals("policy"))ContentLanguageRuntime.generation++;
        else if(boundary.equals("preparation"))ContentLanguageRuntime.preparation++;
        else if(boundary.equals("account"))com.apple.android.music.storeapi.model.Account.dsid++;
        else if(boundary.equals("capability"))ContentLanguageRequestHooks.invalidateCapabilities();
        String other=boundary.equals("language")?"/v1/catalog/us/albums/9001?l=en-US":path;
        Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl(other),body);
        Task<String> b=new Task<>(()->second.readAuthorizedJson(other,4096),"synthetic-visible-1");
        try{
            if(boundary.equals("same")){waiting(b.thread);check(calls.get()==1,"matching complete permission and language contexts coalesce one HTTP request");}
            else check(secondCall.await(2,TimeUnit.SECONDS)&&calls.get()==2,"changed "+boundary+" cannot join the older read");
        }finally{for(Runnable completion:completions)completion.run();Server.onRawInvoke=null;}
        if(boundary.equals("policy")||boundary.equals("capability")||boundary.equals("preparation"))a.failed(CancellationException.class);
        else if(boundary.equals("account"))a.failed(ContentLanguageHostSource.AccountChangedException.class);
        else check(body.equals(a.get()),"owner receives its own exact final response");
        check(body.equals(b.get()),"current follower receives a guarded exact response");
        Field slots=ContentLanguageHostSource.class.getDeclaredField("visibleTransports");slots.setAccessible(true);
        check(((Semaphore)slots.get(null)).availablePermits()==ContentLanguageConcurrency.VISIBLE_TRANSPORTS,"visible transport leases return only after actual completion");
    }
    private static String permittedRead(ContentLanguageHostSource source,String path,java.util.function.BooleanSupplier allowed)throws Exception{
        Method method=ContentLanguageHostSource.class.getDeclaredMethod("withReadPermission",java.util.function.BooleanSupplier.class,Callable.class);method.setAccessible(true);
        try{return (String)method.invoke(source,allowed,(Callable<String>)()->source.readAuthorizedJson(path,4096));}
        catch(InvocationTargetException wrapped){Throwable cause=wrapped.getCause();if(cause instanceof Exception)throw (Exception)cause;throw wrapped;}
    }
    private static void cancelledFlightOwner()throws Exception{
        ContentLanguageHostSource parent=fresh(0,null),first=parent.forkVisibleReader(0),second=parent.forkVisibleReader(1);
        String path="/v1/catalog/us/albums/9001?l=zh-Hans",body="synthetic-current-peer";Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl(path),body);
        CountDownLatch entered=new CountDownLatch(1);AtomicInteger calls=new AtomicInteger();AtomicBoolean allowed=new AtomicBoolean(true);AtomicReference<Runnable> complete=new AtomicReference<>();
        Server.onRawInvoke=(url,callback,response)->{
            if(calls.incrementAndGet()==1){complete.set(()->((kotlin.coroutines.Continuation)callback).resumeWith(response));entered.countDown();return zg.a.COROUTINE_SUSPENDED;}
            return response;
        };
        Task<String> owner=new Task<>(()->permittedRead(first,path,allowed::get),"synthetic-visible-0");
        check(entered.await(2,TimeUnit.SECONDS),"owner has an actual pending HTTP callback");
        Task<String> peer=new Task<>(()->permittedRead(second,path,()->true),"synthetic-visible-1");
        try{
            waiting(peer.thread);check(calls.get()==1,"valid peer initially shares the exact flight");allowed.set(false);
            owner.failed(CancellationException.class);
            check(body.equals(peer.get())&&calls.get()==2,"owner cancellation gives a still-current peer one independent successful attempt");
            Field slots=ContentLanguageHostSource.class.getDeclaredField("visibleTransports");slots.setAccessible(true);
            check(((Semaphore)slots.get(null)).availablePermits()==ContentLanguageConcurrency.VISIBLE_TRANSPORTS-1,"cancelled owner retains its real transport while the valid peer completes");
        }finally{if(complete.get()!=null)complete.get().run();Server.onRawInvoke=null;}
    }
    private static void sameReaderMemoBoundaries()throws Exception{
        for(String boundary:new String[]{"preparation","capability","client"}){
            ContentLanguageHostSource parent=fresh(0,null),reader=parent.forkVisibleReader(0);
            ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");albumDocuments("9001","原中文名称");
            check(reader.fetch(catalogAlbum("9001"),"zh-Hans",false).title.equals("原中文名称"),"same reader primes parsed material caches");
            int typed=Server.typedRequests;AtomicInteger capabilities=new AtomicInteger(),fields=new AtomicInteger();
            Server.onRaw=url->{if(url.contains("/storefronts/"))capabilities.incrementAndGet();else if(url.contains("/albums/9001?"))fields.incrementAndGet();};
            albumDocuments("9001","新中文名称");
            if(boundary.equals("preparation"))ContentLanguageRuntime.preparation++;
            else if(boundary.equals("capability"))ContentLanguageRequestHooks.invalidateCapabilities();
            else set("api",new s8.F());
            Result value=reader.fetch(catalogAlbum("9001"),"zh-Hans",false);
            check(value.title.equals("新中文名称")&&Server.typedRequests>typed,"same reader cannot consume names from an old "+boundary+" scope");
            check(capabilities.get()==1&&fields.get()==2,"same reader refetches capability and both exact field documents after "+boundary+" changes");
            Server.onRaw=null;
        }
    }
    private static void memoPublishRace()throws Exception{
        fresh(0,null);AtomicBoolean invalidateOnClock=new AtomicBoolean();
        ContentLanguageHostSource parent=new ContentLanguageHostSource(ContentLanguageVisibleReaderTests.class.getClassLoader(),"synthetic-visible-reader-salt",null,()->{
            if(invalidateOnClock.compareAndSet(true,false))ContentLanguageRequestHooks.invalidateCapabilities();return System.nanoTime();
        });
        ContentLanguageHostSource reader=parent.forkVisibleReader(0),peer=parent.forkVisibleReader(1);
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");albumDocuments("9001","旧响应");
        Server.onTyped=key->{if(key.equals("albums/9001:zh-Hans"))invalidateOnClock.set(true);};
        try{reader.fetch(catalogAlbum("9001"),"zh-Hans",false);throw new AssertionError("capability changed before memo publication");}
        catch(CancellationException expected){checks++;}
        Server.onTyped=null;albumDocuments("9001","当前响应");int typed=Server.typedRequests;
        check(reader.fetch(catalogAlbum("9001"),"zh-Hans",false).title.equals("当前响应")&&Server.typedRequests>typed,"private memo cannot relabel an old response with the generation at write time");
        typed=Server.typedRequests;
        check(peer.fetch(catalogAlbum("9001"),"zh-Hans",false).title.equals("当前响应")&&Server.typedRequests==typed,"peer reuses only the newly validated immutable memo");
    }
    private static void warmCancellationIsolation()throws Exception{
        ContentLanguageHostSource parent=fresh(0,null);
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        ContentLanguageInventoryFixtureTests.capability("cn","zh-Hans","zh-Hans");
        Server.onRead=()->{ContentLanguageRequestHooks.invalidateCapabilities();ContentLanguageRuntime.current=false;};
        try{parent.warmEditorialCapabilities("cn",()->true);throw new AssertionError("global cancellation hidden by optional warm");}
        catch(CancellationException expected){checks++;}
        finally{ContentLanguageRuntime.current=true;}
        check(ContentLanguageRequestHooks.ordinaryPublications==0&&ContentLanguageRequestHooks.editorialPublications==0,"optional capability cancellation cannot hide a revoked global source permit");
    }
    private static com.apple.android.music.model.AlbumCollectionItem representativeAlbum(){
        nativeAlbum();com.apple.android.music.model.AlbumCollectionItem album=NativeInventory.albums.get(0);
        album.nonRepresentativeTitle=album.title;album.libraryCount=1;album.representative=11;
        NativeInventory.songs.get(0).artist="Recording Artist";return album;
    }
    private static Item represented(String source,String title,String artist){return new Item(source,"9001","",false,false,title,artist,"","albums");}
    private static Item represented(){return represented("library:500","Song","Album Artist");}
    private static ContentLanguageHostSource.RepresentativeProof representative(ContentLanguageHostSource source)throws Exception{
        return source.resolveVisibleCollectionRepresentative(represented(),11,1,()->true);
    }
    private static void representativeDocuments(){
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        for(String language:new String[]{"en-US","zh-Hans"}){
            String albumTitle=language.equals("en-US")?"Album":"中文专辑",albumArtist=language.equals("en-US")?"Album Artist":"中文专辑艺人";
            String songTitle=language.equals("en-US")?"Song":"中文歌曲",songArtist=language.equals("en-US")?"Recording Artist":"中文录音艺人";
            Server.typed.put("albums/9001:"+language,new Response(new Response.Entity("albums","9001",albumTitle,albumArtist,"")));
            Server.typed.put("songs/101:"+language,new Response(new Response.Entity("songs","101",songTitle,songArtist,albumTitle)));
            raw("/v1/catalog/us/albums/9001?l="+language,response(entity("albums","9001",albumTitle,albumArtist,"")));
            raw("/v1/catalog/us/songs/101?l="+language,response(entity("songs","101",songTitle,songArtist,albumTitle)));
        }
    }
    private static void representativeProofs()throws Exception{
        ContentLanguageHostSource parent=fresh(1,null),source=parent.forkVisibleReader(0);representativeAlbum();
        check(source.verifiedVisibleItem(represented())==null,"ordinary album guard still refuses a representative song title");
        AtomicBoolean taskOpen=new AtomicBoolean(true);
        ContentLanguageHostSource.RepresentativeProof proof=source.resolveVisibleCollectionRepresentative(represented(),11,1,taskOpen::get);
        check(proof!=null&&proof.current()&&proof.representativeId==11&&proof.libraryCount==1,"audited single native member proves the representative relationship");
        check(proof.collection.sourceId.equals("library:500")&&proof.collection.catalogId.equals("9001")&&proof.collection.resourceType.equals("albums"),"album source and catalog identity remain their own typed identity");
        check(proof.collection.originalTitle.equals("Album")&&proof.collection.originalArtist.equals("Album Artist")&&proof.collection.originalAlbum.isEmpty(),"canonical album retains its complete native original group");
        check(proof.song.sourceId.equals("library:11")&&proof.song.catalogId.equals("101")&&proof.song.resourceType.equals("songs"),"representative uses the exact member's independent source and catalog identity");
        check(proof.song.originalTitle.equals("Song")&&proof.song.originalArtist.equals("Recording Artist")&&proof.song.originalAlbum.equals("Album"),"song full group comes from native membership, never from the album artist or empty UI album field");
        check(proof.song.downloaded&&proof.collection.downloaded&&!proof.song.preserveOriginal&&!proof.collection.preserveOriginal,"qualified download intersection remains attached to each true source");
        check(Server.requests==1&&Server.typedRequests==0&&NativeInventory.memberReads==1,"membership proof performs one official association and one complete member audit, without searching catalog names");
        taskOpen.set(false);check(proof.current(),"finishing a task does not revoke the pure memory representative proof");
        ContentLanguageHostSource.RepresentativeProof cloud=source.resolveVisibleCollectionRepresentative(represented("cloud:l.album","Song","Album Artist"),11,1,()->true);
        check(cloud!=null&&cloud.collection.sourceId.equals("cloud:l.album")&&cloud.song.sourceId.equals("library:11"),"cloud album authority never becomes a song source alias");
        check(Server.requests==1&&NativeInventory.memberReads==1,"warm proof reuses association and complete membership while rechecking the current exact native DTO");
        representativeDocuments();Result album=source.fetch(proof.collection,"zh-Hans",false),song=source.fetch(proof.song,"zh-Hans",false);
        check(album.hasDisplay()&&song.hasDisplay()&&album.title.equals("中文专辑")&&song.title.equals("中文歌曲"),"two complete official groups validate independently and keep distinct target titles");
        check(source.resolveVisibleCollectionRepresentative(observedAlbum("library:500"),11,1,()->true)==null,"a canonical title match retains the ordinary album path even with a representative hint");
        for(Item wrong:new Item[]{represented("library:501","Song","Album Artist"),represented("cloud:l.unknown","Song","Album Artist"),
                represented("library:500","Edited Song","Album Artist"),represented("library:500","Song","Edited Artist"),
                new Item("library:500","9999","",false,false,"Song","Album Artist","","albums"),
                new Item("library:500","9001","",false,false,"Song","Album Artist","Unproved album","albums")})
            check(source.resolveVisibleCollectionRepresentative(wrong,11,1,()->true)==null,"representative hint cannot authorize a wrong alias, edition or any edited UI field");
        check(source.resolveVisibleCollectionRepresentative(represented(),12,1,()->true)==null&&source.resolveVisibleCollectionRepresentative(represented(),11,2,()->true)==null,"current display representative PID and count are mandatory gates");
        check(NativeInventory.borrowedModelReads==0&&NativeInventory.filterCreates==NativeInventory.filterReleases,"representative scalar evidence never outlives a borrowed model or leaks a validation filter");

        // A cached audit must still detect native count/PID changes even if the
        // synthetic host fails to advance its revision counters.
        NativeInventory.albums.get(0).libraryCount=2;
        try{representative(source);throw new AssertionError("changed native row accepted");}catch(ContentLanguageHostSource.InventoryChangedException expected){checks++;}
        check(!proof.current()&&!cloud.current(),"a detected exact native row change retires both stored representative proofs");

        for(String boundary:new String[]{"count","representative","canonical","members","wrong_member","imported","artist"}){
            ContentLanguageHostSource candidate=fresh(1,null);com.apple.android.music.model.AlbumCollectionItem model=representativeAlbum();
            if(boundary.equals("count"))model.libraryCount=2;
            else if(boundary.equals("representative"))model.representative=12;
            else if(boundary.equals("canonical"))model.nonRepresentativeTitle="Other canonical title";
            else if(boundary.equals("members")){Song extra=new Song(12,"102","Other","Recording Artist","Album","i.other",false);NativeInventory.songs.add(extra);NativeInventory.albumMembers.put(500L,Arrays.asList(NativeInventory.songs.get(0),extra));}
            else if(boundary.equals("wrong_member")){Song other=new Song(12,"102","Song","Recording Artist","Album","i.other",false);NativeInventory.songs.add(other);NativeInventory.albumMembers.put(500L,Collections.singletonList(other));}
            else if(boundary.equals("imported"))NativeInventory.songs.get(0).uploaded=true;
            else model.artist="Edited Album Artist";
            check(representative(candidate)==null,"native "+boundary+" cannot become representative source authority");
        }
        parent=fresh(1,null);com.apple.android.music.model.AlbumCollectionItem edited=representativeAlbum();edited.title=edited.nonRepresentativeTitle="Custom Album";
        representativeDocuments();ContentLanguageHostSource.RepresentativeProof custom=representative(parent);
        check(custom!=null&&custom.collection.originalTitle.equals("Custom Album"),"source proof carries an edited canonical name unchanged for the independent official baseline gate");
        check(parent.fetch(custom.collection,"zh-Hans",false).outcome==Outcome.CUSTOM_PRESERVED,"representative membership cannot bypass a custom canonical album group");
        parent=fresh(0,null);representativeAlbum();check(representative(parent)==null&&NativeInventory.reads==0&&Server.requests==0,"unaudited 6.5.2 representative path performs no native or HTTP work");
    }
    private static void representativeRevocation()throws Exception{
        for(String boundary:new String[]{"policy","preparation","capability","account","native","reset"}){
            ContentLanguageHostSource parent=fresh(1,boundary.equals("reset")?Files.createTempDirectory("representative-reset-").toFile():null),source=parent.forkVisibleReader(0);representativeAlbum();
            ContentLanguageHostSource.RepresentativeProof proof=representative(source);check(proof!=null&&proof.current(),"current proof prepared before "+boundary+" revocation");
            if(boundary.equals("policy"))ContentLanguageRuntime.generation++;
            else if(boundary.equals("preparation"))ContentLanguageRuntime.preparation++;
            else if(boundary.equals("capability"))ContentLanguageRequestHooks.invalidateCapabilities();
            else if(boundary.equals("account")){Field generation=ContentLanguageHostSource.class.getDeclaredField("accountGeneration");generation.setAccessible(true);((AtomicLong)generation.get(null)).incrementAndGet();}
            else if(boundary.equals("native")){
                NativeInventory.cloud++;
                try{parent.forkVisibleReader(1).verifiedVisibleItem(observedAlbum("library:500"));throw new AssertionError("native revision changed");}
                catch(ContentLanguageHostSource.InventoryChangedException expected){checks++;}
            }else parent.beginInventory();
            int reads=NativeInventory.reads,http=Server.requests;
            check(!proof.current()&&NativeInventory.reads==reads&&Server.requests==http,"proof retires after "+boundary+" with a pure-memory current check");
        }
        for(boolean account:new boolean[]{false,true}){
            ContentLanguageHostSource source=fresh(1,null);representativeAlbum();
            NativeInventory.onMemberRead=()->{if(account)com.apple.android.music.storeapi.model.Account.dsid++;else ContentLanguageRuntime.generation++;};
            try{representative(source);throw new AssertionError("late representative authority accepted");}
            catch(ContentLanguageHostSource.AccountChangedException expected){check(account,"account changed remains an account failure");}
            catch(CancellationException expected){check(!account,"late policy remains cancellation");}
        }
    }
    private static JSONObject link(String type,String id,String name){return new JSONObject().put("data",array(entity(type,id,name,"","")));}
    private static void stalledBackgroundRead()throws Exception{
        ContentLanguageHostSource parent=fresh(0,null),visible=parent.forkVisibleReader(0);
        String path="/v1/storefronts/us",body="synthetic-storefront-body";Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl(path),body);
        CountDownLatch entered=new CountDownLatch(1);AtomicReference<Runnable> complete=new AtomicReference<>();AtomicInteger requests=new AtomicInteger();
        Server.onRawInvoke=(url,callback,response)->{
            if(requests.incrementAndGet()==1){complete.set(()->((kotlin.coroutines.Continuation)callback).resumeWith(response));entered.countDown();return zg.a.COROUTINE_SUSPENDED;}
            return response;
        };
        Task<String> background=new Task<>(()->parent.readAuthorizedJson(path,262144),"synthetic-inventory-owner");
        check(entered.await(2,TimeUnit.SECONDS),"background capability HTTP remains suspended");
        try{
            Task<String> foreground=new Task<>(()->visible.readAuthorizedJson(path,262144),"synthetic-visible-0");
            check(body.equals(foreground.get())&&background.thread.isAlive()&&requests.get()==2,"foreground capability read does not join a stalled background flight with the same URL");
        }finally{if(complete.get()!=null)complete.get().run();Server.onRawInvoke=null;}
        check(body.equals(background.get()),"background request retains independent completion ownership");
    }
    private static Item songMaterials(String id,String artistId,String albumId){
        String title="Song "+id,artist="Artist "+artistId,album="Album "+albumId;
        for(String language:new String[]{"en-US","zh-Hans"}){
            Server.typed.put("songs/"+id+":"+language,new Response(new Response.Entity("songs",id,title,artist,album)));
            JSONObject song=entity("songs",id,title,artist,album).put("relationships",new JSONObject()
                .put("artists",link("artists",artistId,artist)).put("albums",link("albums",albumId,album)));
            raw("/v1/catalog/us/songs/"+id+"?l="+language,response(song));
            raw("/v1/catalog/us/artists/"+artistId+"?l="+language,response(entity("artists",artistId,language.equals("en-US")?artist:"中文艺人 "+artistId,"","")));
            raw("/v1/catalog/us/albums/"+albumId+"?l="+language,response(entity("albums",albumId,language.equals("en-US")?album:"中文专辑 "+albumId,artist,"")));
        }
        return new Item("catalog:songs:"+id,id,"us",false,false,title,artist,album);
    }
    private static void boundedMaterialOwners()throws Exception{
        ContentLanguageHostSource parent=fresh(0,null),first=parent.forkVisibleReader(0),second=parent.forkVisibleReader(1);
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        Item left=songMaterials("901","11","21"),right=songMaterials("902","12","22");
        Set<String> expected=new HashSet<>(),documents=ConcurrentHashMap.newKeySet();AtomicBoolean duplicate=new AtomicBoolean();
        for(String language:new String[]{"en-US","zh-Hans"}){
            JSONArray artists=new JSONArray();
            for(String id:new String[]{"11","12"}){
                expected.add("artists:"+id+":"+language);
                artists.put(entity("artists",id,language.equals("en-US")?"Artist "+id:"中文艺人 "+id,"",""));
            }
            for(String id:new String[]{"21","22"})expected.add("albums:"+id+":"+language);
            for(String order:new String[]{"11,12","12,11"})
                raw("/v1/catalog/us/artists?ids="+order+"&l="+language,new JSONObject().put("data",artists));
        }
        CountDownLatch admitted=new CountDownLatch(8),release=new CountDownLatch(1);AtomicInteger calls=new AtomicInteger(),active=new AtomicInteger(),maximum=new AtomicInteger();
        Server.onRaw=url->{if(!url.contains("/artists/")&&!url.contains("/artists?")&&!url.contains("/albums/"))return;
            calls.incrementAndGet();int current=active.incrementAndGet();maximum.accumulateAndGet(current,Math::max);
            java.net.URI uri=java.net.URI.create(url);String path=uri.getPath(),type=path.contains("/artists")?"artists":"albums";
            Map<String,String> query=ContentLanguageSourcePolicy.query(uri.getRawQuery());
            String ids=query.containsKey("ids")?query.get("ids"):path.substring(path.lastIndexOf('/')+1);
            for(String id:ids.split(",")){
                String document=type+":"+id+":"+query.get("l");
                if(!expected.contains(document))throw new AssertionError("unexpected material identity "+document);
                if(documents.add(document))admitted.countDown();else duplicate.set(true);
            }
            try{if(!release.await(3,TimeUnit.SECONDS))throw new AssertionError("material owners not released");}
            catch(InterruptedException e){throw new AssertionError(e);}finally{active.decrementAndGet();}};
        Task<Result> a=new Task<>(()->first.fetch(left,"zh-Hans",false),"synthetic-visible-0");
        Task<Result> b=new Task<>(()->second.fetch(right,"zh-Hans",false),"synthetic-visible-1");
        try{
            check(admitted.await(2,TimeUnit.SECONDS)&&documents.equals(expected)&&!duplicate.get(),"all eight independent related document identities enter exactly once before any response is released");
            Field workers=ContentLanguageHostSource.class.getDeclaredField("visibleMaterialIo");workers.setAccessible(true);ThreadPoolExecutor executor=(ThreadPoolExecutor)workers.get(null);
            check(executor.getActiveCount()>=8&&executor.getMaximumPoolSize()==ContentLanguageConcurrency.RELATED_THREADS,
                "both frozen batches execute concurrently within the shared bounded material pool");
        }
        finally{release.countDown();}
        Result ra=a.get(),rb=b.get();Server.onRaw=null;
        check(ra.hasDisplay()&&rb.hasDisplay()&&!ra.extra.retryable&&!rb.extra.retryable,"two complete material batches do not turn bounded capacity into new retry failures");
        check(ra.artist.equals("中文艺人 11")&&rb.artist.equals("中文艺人 12")&&ra.album.equals("中文专辑 21")&&rb.album.equals("中文专辑 22"),"independent related release identities are retained across concurrent owners");
        check(documents.equals(expected)&&!duplicate.get()&&calls.get()>=6&&calls.get()<=8&&maximum.get()==calls.get(),
            "eight required documents overlap without duplicate reads; artist batches share their HTTP ownership");
    }
    private static void stalledBackgroundMaterials()throws Exception{
        ContentLanguageHostSource parent=fresh(0,null),visible=parent.forkVisibleReader(0);
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        Item backgroundItem=songMaterials("903","13","23"),visibleItem=songMaterials("901","11","21");
        CountDownLatch occupied=new CountDownLatch(2);List<Runnable> completions=new CopyOnWriteArrayList<>();
        Server.onRawInvoke=(url,callback,response)->{
            if((url.contains("/artists/13?")||url.contains("/albums/23?"))&&url.endsWith("l=en-US")){
                completions.add(()->((kotlin.coroutines.Continuation)callback).resumeWith(response));occupied.countDown();return zg.a.COROUTINE_SUSPENDED;
            }
            return response;
        };
        Task<Result> background=new Task<>(()->parent.fetch(backgroundItem,"zh-Hans",false),"synthetic-inventory-owner");
        check(occupied.await(2,TimeUnit.SECONDS),"both background related transports are occupied by actual pending callbacks");
        try{
            Task<Result> foreground=new Task<>(()->visible.fetch(visibleItem,"zh-Hans",false),"synthetic-visible-0");
            Result value=foreground.get();
            check(background.thread.isAlive()&&value.hasDisplay()&&!value.extra.retryable&&value.artist.equals("中文艺人 11")&&value.album.equals("中文专辑 21"),
                "visible names and canonical credits finish while background material callbacks remain suspended");
        }finally{for(Runnable completion:completions)completion.run();}
        Result value=background.get();Server.onRawInvoke=null;check(value.hasDisplay()&&!value.extra.retryable,"background batch retains its own successful lifecycle");
    }
    private static void simultaneousNativeRevision()throws Exception{
        for(String boundary:new String[]{"same","changed","cancel"}){
            ContentLanguageHostSource parent=fresh(1,null),first=parent.forkVisibleReader(0),second=parent.forkVisibleReader(1);
            NativeInventory.songs.add(new Song(11,"101","Song","Artist","Album","i.song",false));
            Item observed=new Item("library:11","101","",false,false,"Song","Artist","Album");
            check(first.verifiedVisibleItem(observed)!=null&&second.verifiedVisibleItem(observed)!=null,"both readers own a complete native seed");
            int reads=NativeInventory.reads;Object shared=field(first,"shared");long evidence=(Long)field(shared,"nativeEvidenceGeneration");
            CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);AtomicBoolean allowed=new AtomicBoolean(true);
            NativeInventory.onRead=()->{entered.countDown();try{if(!release.await(3,TimeUnit.SECONDS))throw new AssertionError("revision probe held");}catch(InterruptedException e){throw new AssertionError(e);}};
            Task<Item> a=new Task<>(()->first.verifiedVisibleItem(observed,allowed::get),"synthetic-revision-owner");
            check(entered.await(2,TimeUnit.SECONDS),"one genuine revision query is in flight");
            Task<Item> b=new Task<>(()->second.verifiedVisibleItem(observed),"synthetic-revision-follower");
            try{
                waiting(b.thread);check(NativeInventory.reads-reads==1,"same-scope concurrent freshness uses one native query");
                if(boundary.equals("changed"))NativeInventory.cloud++;
                if(boundary.equals("cancel"))allowed.set(false);
            }finally{release.countDown();}
            if(boundary.equals("changed")){
                a.failed(ContentLanguageHostSource.InventoryChangedException.class);b.failed(ContentLanguageHostSource.InventoryChangedException.class);
                check((Long)field(shared,"nativeEvidenceGeneration")==evidence+1,"one failed shared revision invalidates evidence once");
                check(second.verifiedVisibleItem(observed)!=null,"next owner rebuilds the changed native proof");
            }else{
                if(boundary.equals("cancel"))a.failed(CancellationException.class);else check(a.get()!=null,"fresh owner result remains valid");
                check(b.get()!=null,"current follower survives an unrelated row cancellation");
                int completedReads=NativeInventory.reads;
                check(second.verifiedVisibleItem(observed)!=null&&NativeInventory.reads==completedReads+1,"completed freshness is never replayed as a cache hit");
            }
            NativeInventory.ready=false;
            try{second.verifiedVisibleItem(observed);throw new AssertionError("native not-ready accepted");}
            catch(ContentLanguageHostSource.HostNotReadyException expected){checks++;}finally{NativeInventory.ready=true;}
        }
    }
    private static Object invoke(Object owner,String name,Class<?>[] types,Object...args)throws Exception{
        Method method=owner.getClass().getDeclaredMethod(name,types);method.setAccessible(true);
        try{return method.invoke(owner,args);}catch(InvocationTargetException failure){
            Throwable cause=failure.getCause();if(cause instanceof Exception)throw (Exception)cause;if(cause instanceof Error)throw (Error)cause;throw failure;
        }
    }
    private static JSONObject associationEntity(String type,String cloud,String catalog,String title){
        JSONObject row=entity("library-"+type,cloud,title,type.equals("albums")?"Artist":"","");
        row.put("relationships",new JSONObject().put("catalog",new JSONObject().put("data",array(entity(type,catalog,title,"Artist","")))));return row;
    }
    private static void sourceAssociationBatch()throws Exception{
        for(String type:new String[]{"albums","artists"})for(String boundary:new String[]{"same","missing","duplicate","extra","wrong_type","cancel","preparation"}){
            fresh(1,null);
            // Hold the existing injected monotonic clock while all eight
            // source owners join. The eighth real ID seals immediately; no
            // assertion depends on fitting thread scheduling inside 16 ms.
            ContentLanguageHostSource parent=new ContentLanguageHostSource(ContentLanguageVisibleReaderTests.class.getClassLoader(),
                "synthetic-association-clock",null,()->1L);int count=8;
            Map<String,JSONObject> rows=new LinkedHashMap<>();
            for(int i=0;i<count;i++){
                String cloud="l.synthetic"+i,catalog=Integer.toString(9001+i),title="Collection "+i;
                if(type.equals("albums"))NativeInventory.albums.add(new com.apple.android.music.model.Album(500+i,catalog,cloud,title,"Artist",false));
                else NativeInventory.artists.add(new com.apple.android.music.model.ArtistCollectionItem(500+i,catalog,cloud,title,"",false));
                JSONObject row=associationEntity(type,cloud,catalog,title);rows.put(cloud,row);
                raw("/v1/me/library/"+type+"/"+cloud+"?include=catalog",response(row));
            }
            ContentLanguageHostSource[] readers=new ContentLanguageHostSource[count];Object[] nativeRows=new Object[count];
            for(int i=0;i<count;i++){
                readers[i]=parent.forkVisibleReader(i);
                Object index=invoke(readers[i],"ensureCollectionIndex",new Class<?>[]{String.class},type);
                nativeRows[i]=((Map<?,?>)field(index,"byCloud")).get("l.synthetic"+i);
                check(nativeRows[i]!=null,"batch requests use exact indexed native cloud identities");
            }
            AtomicInteger batches=new AtomicInteger(),singletons=new AtomicInteger();AtomicBoolean allowed=new AtomicBoolean(true);
            CountDownLatch batchStarted=new CountDownLatch(1);
            AtomicReference<Thread> owner=new AtomicReference<>();
            Server.onRaw=url->{
                if(!url.contains("/v1/me/library/"+type))return;
                if(!url.contains("?ids=")){singletons.incrementAndGet();return;}
                batches.incrementAndGet();owner.set(Thread.currentThread());
                batchStarted.countDown();
                String ids=url.substring(url.indexOf("?ids=")+5,url.indexOf("&include="));String[] requested=ids.split(",");
                check(requested.length<=8,"source association transport remains eight-ID bounded");
                JSONArray data=new JSONArray();for(String id:requested)if(!boundary.equals("missing")||!id.equals("l.synthetic0"))data.put(rows.get(id));
                if(boundary.equals("duplicate"))data=new JSONArray().put(rows.get(requested[0])).put(rows.get(requested[0]));
                if(boundary.equals("extra"))data=new JSONArray().put(associationEntity(type,"l.extra","99999","Unexpected"));
                if(boundary.equals("wrong_type"))data=new JSONArray().put(entity("library-songs",requested[0],"Wrong","",""));
                raw(url,new JSONObject().put("data",data));
                if(boundary.equals("cancel"))allowed.set(false);
                if(boundary.equals("preparation"))ContentLanguageRuntime.preparation++;
            };
            CountDownLatch go=new CountDownLatch(1);List<Task<Object>> tasks=new ArrayList<>();
            CountDownLatch ready=new CountDownLatch(count);
            for(int i=0;i<count;i++){
                final int slot=i;
                tasks.add(new Task<>(()->{
                    ready.countDown();go.await();
                    java.util.function.BooleanSupplier guard=()->allowed.get()||Thread.currentThread()!=owner.get();
                    Callable<Object> read=()->invoke(readers[slot],"readAssociation",new Class<?>[]{nativeRows[slot].getClass()},nativeRows[slot]);
                    return invoke(readers[slot],"withReadPermission",new Class<?>[]{java.util.function.BooleanSupplier.class,Callable.class},guard,read);
                },"synthetic-native-association-"+i));
            }
            check(ready.await(2,TimeUnit.SECONDS),"all source readers start the same visible proof wave");go.countDown();
            try{
                check(batchStarted.await(2,TimeUnit.SECONDS),"concurrent native identities use a bounded official association batch");
                for(int i=0;i<count;i++){
                    Task<Object> task=tasks.get(i);
                    if(boundary.equals("duplicate")||boundary.equals("extra")||boundary.equals("wrong_type"))task.failed(ContentLanguageHostSource.IdentityMismatchException.class);
                    else if(boundary.equals("preparation")||boundary.equals("cancel")&&task.thread==owner.get())task.failed(CancellationException.class);
                    else{
                        Object value=task.get();boolean valid=(Boolean)field(value,"valid");
                        check(valid==(!boundary.equals("missing")||i!=0),"one absent identity does not discard a complete sibling proof");
                        if(valid)check(field(value,"catalog").equals(Integer.toString(9001+i)),"association preserves the exact native-to-catalog identity");
                    }
                }
                check(batches.get()==1,"eight native association reads become one official batch");
                check(singletons.get()==(boundary.equals("cancel")?7:0),"only current followers of a canceled owner retry their own single identity");
            }finally{Server.onRaw=null;}
        }
    }
    private static void visibleFieldProgress()throws Exception{
        for(String boundary:new String[]{"same","preparation","callback_failure"}){
            ContentLanguageHostSource parent=fresh(0,null),reader=parent.forkVisibleReader(0),continuation=parent.forkVisibleReader(1);
            ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
            Item observed=songMaterials("901","11","21");
            ContentLanguageHostSource.VisibleFetch primary=reader.fetchVisible(observed,"zh-Hans",false,()->true);
            check(primary.pending()&&primary.result.hasDisplay(),"primary whole-name proof is already independently complete");
            CountDownLatch held=new CountDownLatch(1),published=new CountDownLatch(1);AtomicReference<Runnable> release=new AtomicReference<>();
            AtomicReference<Result> partial=new AtomicReference<>();AtomicReference<Thread> owner=new AtomicReference<>();
            Server.onRawInvoke=(url,callback,response)->{
                if(url.contains("/albums/21?")&&url.endsWith("l=en-US")){
                    release.set(()->((kotlin.coroutines.Continuation)callback).resumeWith(response));held.countDown();return zg.a.COROUTINE_SUSPENDED;
                }return response;
            };
            java.util.function.Consumer<Result> progress=value->{
                check(Thread.currentThread()==owner.get(),"partial fields publish on the continuation owner thread");partial.set(value);published.countDown();
                if(boundary.equals("callback_failure"))throw new java.io.UncheckedIOException(new java.io.IOException("synthetic store unavailable"));
            };
            Task<Result> pending=new Task<>(()->{
                owner.set(Thread.currentThread());
                try{return (Result)invoke(continuation,"completeVisibleFetch",new Class<?>[]{ContentLanguageHostSource.VisibleFetch.class,java.util.function.BooleanSupplier.class,java.util.function.Consumer.class},primary,(java.util.function.BooleanSupplier)()->true,progress);}
                catch(NoSuchMethodException old){return continuation.completeVisibleFetch(primary,()->true);}
            },"synthetic-partial-fields");
            try{
                check(held.await(2,TimeUnit.SECONDS),"album source document is independently stalled");
                check(published.await(2,TimeUnit.SECONDS),"completed artist pair publishes without the stalled album pair");
                Result value=partial.get();
                check(value.artist.equals("中文艺人 11")&&value.album.equals("Album 21"),"partial result contains only independently verified completed fields");
                check(value.extra.retryable&&value.extra.artistState.equals("LINKED_OFFICIAL_RESPONSE")&&value.extra.albumState.equals("PENDING"),"unfinished album remains pending and never becomes a permanent missing result");
                if(boundary.equals("callback_failure"))pending.failed(java.io.UncheckedIOException.class);
                else{check(pending.thread.isAlive(),"partial completion does not finish or release the owner early");if(boundary.equals("preparation"))ContentLanguageRuntime.preparation++;}
            }finally{if(release.get()!=null)release.get().run();Server.onRawInvoke=null;}
            if(boundary.equals("same")){Result result=pending.get();check(result.artist.equals("中文艺人 11")&&result.album.equals("中文专辑 21")&&!result.extra.retryable,"final completion accumulates both pairs without reverting an earlier field");}
            else if(boundary.equals("preparation"))pending.failed(CancellationException.class);
        }
    }
    private static ContentLanguageHostSource archivedSource(File inventory,Store store)throws Exception{
        try{
            Constructor<ContentLanguageHostSource> factory=ContentLanguageHostSource.class.getDeclaredConstructor(ClassLoader.class,String.class,File.class,Store.class);
            factory.setAccessible(true);return factory.newInstance(ContentLanguageVisibleReaderTests.class.getClassLoader(),"synthetic-visible-reader-salt",inventory,store);
        }catch(NoSuchMethodException previous){
            // Run the same cold-process assertions against the previous source,
            // rather than failing merely because its constructor did not exist.
            return new ContentLanguageHostSource(ContentLanguageVisibleReaderTests.class.getClassLoader(),"synthetic-visible-reader-salt",inventory);
        }
    }
    private static void persistentSourceProofs()throws Exception{
        for(String boundary:new String[]{"same","ready","revision","preparation","client","capability","member","raw","imported","account","incarnation"}){
            File root=Files.createTempDirectory("durable-source-"+boundary+"-").toFile(),inventory=new File(root,"inventory"),disk=new File(root,"cache");
            ContentLanguageRuntime.incarnation="fixture-library";fresh(1,inventory);com.apple.android.music.model.AlbumCollectionItem row=representativeAlbum();
            String account;
            try(Store store=new Store(disk,64L*1024*1024)){
                ContentLanguageHostSource source=archivedSource(inventory,store);
                ContentLanguageHostSource.RepresentativeProof proof=representative(source);
                check(proof!=null&&proof.current(),"durable candidate is created only after complete native member and official association proof");
                account=source.accountNamespace();
                String profile;
                try{profile=(String)invoke(source,"archiveProfile",new Class<?>[]{});}catch(NoSuchMethodException previous){profile="native-source-v1:u8.E:H5:v:L:B:E:z:G5.d";}
                Map<String,Map<String,String>> archive=store.readProofArchive(account,profile);
                check(archive.size()==4&&archive.get("representative:albums:library:500").size()<=64
                        &&archive.get("native-representative:albums:library:500").size()==38,
                    "source association and representative scalar records are durable in the shared Store, within its field limit");
            }
            int requests=Server.requests,members=NativeInventory.memberReads,reads=NativeInventory.reads;
            NativeInventory.operations.clear();ContentLanguageRuntime.generation++;ContentLanguageRuntime.preparation++;
            if(boundary.equals("revision"))NativeInventory.cloud++;
            if(boundary.equals("member"))row.representative=12;
            if(boundary.equals("raw"))row.artist="Edited Album Artist";
            if(boundary.equals("imported")){NativeInventory.songs.get(0).uploaded=true;NativeInventory.cloud++;}
            if(boundary.equals("account"))com.apple.android.music.storeapi.model.Account.dsid++;
            if(boundary.equals("incarnation"))ContentLanguageRuntime.incarnation="another-library";
            try(Store store=new Store(disk,64L*1024*1024)){
                ContentLanguageHostSource source=archivedSource(inventory,store);
                if(boundary.equals("ready")){
                    NativeInventory.ready=false;
                    try{representative(source);throw new AssertionError("native not-ready trusted a persisted proof");}
                    catch(ContentLanguageHostSource.HostNotReadyException expected){checks++;}
                    check(NativeInventory.reads==reads&&Server.requests==requests,"not-ready neither replays stale authority nor starts HTTP");NativeInventory.ready=true;
                }
                if(boundary.equals("preparation")||boundary.equals("client")||boundary.equals("capability")){
                    NativeInventory.onRead=()->{
                        if(boundary.equals("preparation"))ContentLanguageRuntime.preparation++;
                        else if(boundary.equals("capability"))ContentLanguageRequestHooks.invalidateCapabilities();
                        else try{set("api",new u8.E());}catch(Exception failed){throw new AssertionError(failed);}
                    };
                    try{representative(source);throw new AssertionError("cold candidate acquired new authority after an old native read");}
                    catch(CancellationException expected){checks++;}
                    check(Server.requests==requests&&NativeInventory.memberReads==members,"revoked cold restoration cannot fall back to HTTP or a full member audit");
                    continue;
                }
                ContentLanguageHostSource.RepresentativeProof proof=representative(source);
                if(boundary.equals("member")||boundary.equals("raw")||boundary.equals("imported")){
                    check(proof==null,"a changed representative, whole raw group or imported member cannot revive a persistent display binding");continue;
                }
                check(proof!=null&&proof.current()&&proof.collection.originalTitle.equals("Album")&&proof.song.originalArtist.equals("Recording Artist"),
                    "cold proof retains independent album and song complete original groups under a new current scope");
                if(boundary.equals("account")||boundary.equals("incarnation")){
                    check(!account.equals(source.accountNamespace())&&Server.requests==requests+1&&NativeInventory.memberReads==members+1,
                        "another account or native-library incarnation must obtain its own official and native proof");
                }else if(boundary.equals("revision")){
                    check(Server.requests==requests&&NativeInventory.memberReads==members+1,
                        "changed revision reaudits native members but exact current native catalog reuses the persisted association without HTTP");
                }else{
                    check(Server.requests==requests&&NativeInventory.memberReads==members&&NativeInventory.reads-reads==2,
                        "unchanged cold native snapshot restores with only one revision probe and one exact collection reread, without full seed, member or HTTP reads");
                    check(NativeInventory.operations.equals(Arrays.asList("songs:0:1:false","albums:0:1:false")),
                        "persistent representative restoration never traverses whole native library or downloads before a cached display can publish");
                }
                ContentLanguageRuntime.preparation++;check(!proof.current(),"a cold-restored proof remains revocable after publication");
            }finally{NativeInventory.onRead=null;ContentLanguageRuntime.incarnation="fixture-library";}
        }
    }
    private static void maintenanceCandidates()throws Exception{
        File root=Files.createTempDirectory("native-maintenance-").toFile();fresh(1,root);nativeAlbum();
        NativeInventory.artists.add(new com.apple.android.music.model.ArtistCollectionItem(700,"7001","l.artist","Album Artist","",false));
        ContentLanguageHostSource parent=new ContentLanguageHostSource(ContentLanguageVisibleReaderTests.class.getClassLoader(),"synthetic-visible-reader-salt",root);
        ContentLanguageHostSource scanner=(ContentLanguageHostSource)invoke(parent,"forkMaintenanceScanner",new Class<?>[]{});
        ContentLanguageHostSource reader=(ContentLanguageHostSource)invoke(parent,"forkMaintenanceReader",new Class<?>[]{int.class},0);
        check(scanner!=reader&&field(scanner,"shared")==field(reader,"shared")&&!field(scanner,"inventoryRoot").equals(field(reader,"inventoryRoot")),
            "maintenance scanner and lanes have independent mutable owners but share material and archive authority");
        check(!(Boolean)field(scanner,"visibleReader")&&!(Boolean)field(reader,"visibleReader")&&NativeInventory.reads==0&&Server.requests==0,
            "background reader construction performs no I/O and cannot consume a foreground transport identity");
        java.util.function.BooleanSupplier current=()->true;Class<?> permission=java.util.function.BooleanSupplier.class;
        String revision=(String)invoke(scanner,"maintenanceRevision",new Class<?>[]{permission},current);
        check(revision.startsWith("native-source-v1:u8.E:H5:")&&revision.endsWith(":7:8"),"maintenance fingerprint binds the audited host ABI and both real native revisions");
        String cursor="",firstCheckpoint="";List<Item> all=new ArrayList<>();Page page;
        do{
            page=(Page)invoke(scanner,"scanMaintenance",new Class<?>[]{String.class,int.class,permission},cursor,PAGE_SIZE,current);
            all.addAll(page.items);cursor=page.nextCursor;if(firstCheckpoint.isEmpty())firstCheckpoint=cursor;
        }while(!page.complete);
        check(all.size()==3&&all.get(0).resourceType.equals("songs")&&all.get(1).resourceType.equals("albums")&&all.get(2).resourceType.equals("artists"),
            "native maintenance streams each source type without waiting for complete catalog materialization");
        check(Server.requests==0&&NativeInventory.memberReads==0,"page producer never serializes association HTTP or member audits ahead of the eight maintenance lanes");
        NativeInventory.songs.get(0).uploaded=true;
        Item checked=reader.verifiedVisibleItem(all.get(1));
        check(checked!=null&&checked.preserveOriginal,"a raw maintenance album candidate cannot activate before its independently audited member protects imported content");
        NativeInventory.cloud++;
        try{invoke(scanner,"scanMaintenance",new Class<?>[]{String.class,int.class,permission},firstCheckpoint,PAGE_SIZE,current);throw new AssertionError("changed maintenance checkpoint accepted");}
        catch(ContentLanguageHostSource.InventoryChangedException expected){checks++;}
    }
    private static void prepareUnseen(ContentLanguageHostSource reader,Item item)throws Exception{
        try{invoke(reader,"prepareMaintenanceRepresentative",new Class<?>[]{Item.class,java.util.function.BooleanSupplier.class},item,(java.util.function.BooleanSupplier)()->true);}
        catch(NoSuchMethodException previous){/* Previous maintenance skips an already complete album name cache. */}
    }
    private static void unseenRepresentativeCandidates()throws Exception{
        for(String shape:new String[]{"single","multiple","unsupported"}){
            File root=Files.createTempDirectory("unseen-native-"+shape+"-").toFile(),disk=new File(root,"cache");
            fresh(1,root);com.apple.android.music.model.AlbumCollectionItem row=representativeAlbum();
            if(shape.equals("multiple"))row.libraryCount=2;if(shape.equals("unsupported"))row.libraryCount=-1;
            String account,profile;
            try(Store store=new Store(disk,64L*1024*1024)){
                ContentLanguageHostSource source=archivedSource(root,store);
                ContentLanguageHostSource reader=(ContentLanguageHostSource)invoke(source,"forkMaintenanceReader",new Class<?>[]{int.class},0);
                account=reader.accountNamespace();profile=(String)invoke(reader,"archiveProfile",new Class<?>[]{});
                prepareUnseen(reader,observedAlbum("library:500"));
                Map<String,Map<String,String>> archive=store.readProofArchive(account,profile);
                if(!shape.equals("single")){
                    check(archive.isEmpty()&&Server.requests==0&&NativeInventory.memberReads==0,
                        "unsupported or non-single native collections do not fetch names, associations or members for a representative candidate");
                    check(!NativeInventory.operations.contains("songs:0:"+PAGE_SIZE+":false")&&!NativeInventory.operations.contains("songs:0:"+PAGE_SIZE+":true"),
                        "collection shape rejects irrelevant candidates before a full library or downloads seed");continue;
                }
                Map<String,String> nativeRecord=archive.get("native-representative:albums:library:500");
                check(nativeRecord!=null&&nativeRecord.size()==38&&archive.get("native-representative:albums:cloud:l.album").equals(nativeRecord),
                    "unseen canonical maintenance durably prepares both exact native and cloud aliases");
                check(!archive.containsKey("representative:albums:library:500")&&nativeRecord.keySet().stream().noneMatch(key->key.startsWith("observed.")),
                    "automatic candidate contains no invented observed UI and never calls the visible representative resolver");
                check(Server.requests==1&&Server.typedRequests==0&&NativeInventory.memberReads==1,
                    "only exact association and complete native source membership are acquired; cached names are never fetched");
                int reads=NativeInventory.reads,requests=Server.requests,members=NativeInventory.memberReads;long bytes=store.bytes();
                prepareUnseen(reader,observedAlbum("library:500"));
                check(NativeInventory.reads==reads+2&&Server.requests==requests&&NativeInventory.memberReads==members&&store.bytes()==bytes,
                    "an existing durable candidate uses just revision and exact-row reads without duplicate members, HTTP or disk writes");
            }
            ContentLanguageRuntime.generation++;ContentLanguageRuntime.preparation++;
            try(Store store=new Store(disk,64L*1024*1024)){
                ContentLanguageHostSource cold=archivedSource(root,store);int reads=NativeInventory.reads,requests=Server.requests,members=NativeInventory.memberReads;
                Item actual=new Item("cloud:l.album","","",false,false,"Song","Album Artist","","albums");
                ContentLanguageHostSource.RepresentativeProof proof=cold.resolveVisibleCollectionRepresentative(actual,11,1,()->true);
                check(proof!=null&&proof.current()&&proof.collection.sourceId.equals("cloud:l.album")&&proof.collection.catalogId.equals("9001")
                        &&proof.song.originalArtist.equals("Recording Artist"),
                    "the first ever real typed card binds its own alias and fields to independently proved native album/song candidates");
                check(NativeInventory.reads==reads+2&&Server.requests==requests&&NativeInventory.memberReads==members,
                    "first unseen cold display needs no full seed, association HTTP or member traversal after automatic preparation");
                check(cold.resolveVisibleCollectionRepresentative(represented("cloud:l.album","Song","Edited Artist"),11,1,()->true)==null,
                    "an unobserved candidate cannot authorize any edited current UI field");
                check(cold.resolveVisibleCollectionRepresentative(actual,12,1,()->true)==null&&cold.resolveVisibleCollectionRepresentative(actual,11,2,()->true)==null,
                    "current DTO representative PID and count remain required despite persisted native candidate facts");
            }
        }
        File root=Files.createTempDirectory("unseen-disk-failure-").toFile();fresh(1,root);representativeAlbum();AtomicBoolean fail=new AtomicBoolean(true);
        try(Store store=new Store(new File(root,"cache"),64L*1024*1024){
            @Override boolean updateProofArchive(String account,String profile,Map<String,Map<String,String>> upserts,Set<String> removals,java.util.function.BooleanSupplier current)throws java.io.IOException{
                if(fail.get()&&upserts.keySet().stream().anyMatch(key->key.startsWith("native-representative:")))throw new java.io.IOException("synthetic candidate disk failure");
                return super.updateProofArchive(account,profile,upserts,removals,current);
            }
        }){
            ContentLanguageHostSource source=archivedSource(root,store);
            ContentLanguageHostSource reader=(ContentLanguageHostSource)invoke(source,"forkMaintenanceReader",new Class<?>[]{int.class},0);
            try{prepareUnseen(reader,observedAlbum("library:500"));throw new AssertionError("candidate failure allowed automatic page completion");}
            catch(java.io.IOException expected){checks++;}
            int requests=Server.requests,members=NativeInventory.memberReads;fail.set(false);prepareUnseen(reader,observedAlbum("library:500"));
            Map<String,Map<String,String>> archive=store.readProofArchive(reader.accountNamespace(),(String)invoke(reader,"archiveProfile",new Class<?>[]{}));
            check(archive.containsKey("native-representative:albums:library:500")&&archive.containsKey("native-representative:albums:cloud:l.album"),
                "candidate persistence can retry before automatic cursor completion");
            check(Server.requests==requests&&NativeInventory.memberReads==members,"disk-only retry does not repeat names, association HTTP or current complete membership");
        }
    }
    private static ContentLanguageHostSource.RepresentativeProof restoreOnly(ContentLanguageHostSource source,Item observed,java.util.function.BooleanSupplier allowed)throws Exception{
        try{return (ContentLanguageHostSource.RepresentativeProof)invoke(source,"restoreVisibleCollectionRepresentative",
            new Class<?>[]{Item.class,long.class,int.class,java.util.function.BooleanSupplier.class},observed,11L,1,allowed);}
        catch(NoSuchMethodException previous){return null;}
    }
    private static void restoreBeforeOrdinaryInventory()throws Exception{
        for(String boundary:new String[]{"same","not_ready","revision","row","preparation","cancel"}){
            File root=Files.createTempDirectory("representative-first-"+boundary+"-").toFile(),disk=new File(root,"cache");
            fresh(1,root);com.apple.android.music.model.AlbumCollectionItem row=representativeAlbum();
            try(Store store=new Store(disk,64L*1024*1024)){
                ContentLanguageHostSource source=archivedSource(root,store);
                check(restoreOnly(source,represented(),()->true)==null&&NativeInventory.reads==0&&Server.requests==0,
                    "restore-only archive miss does not start an ordinary full inventory or association lookup");
                ContentLanguageHostSource maintenance=(ContentLanguageHostSource)invoke(source,"forkMaintenanceReader",new Class<?>[]{int.class},0);
                prepareUnseen(maintenance,observedAlbum("library:500"));
            }
            ContentLanguageRuntime.generation++;ContentLanguageRuntime.preparation++;
            try(Store store=new Store(disk,64L*1024*1024)){
                ContentLanguageHostSource cold=archivedSource(root,store);int reads=NativeInventory.reads,members=NativeInventory.memberReads,requests=Server.requests;
                NativeInventory.operations.clear();
                if(boundary.equals("not_ready"))NativeInventory.ready=false;
                if(boundary.equals("revision"))NativeInventory.cloud++;
                if(boundary.equals("row"))row.artist="Changed native artist";
                if(boundary.equals("preparation"))NativeInventory.onRead=()->ContentLanguageRuntime.preparation++;
                if(boundary.equals("not_ready")||boundary.equals("preparation")||boundary.equals("cancel")){
                    try{restoreOnly(cold,represented(),()->!boundary.equals("cancel"));throw new AssertionError("restore-only swallowed host readiness or revoked authority");}
                    catch(ContentLanguageHostSource.HostNotReadyException expected){check(boundary.equals("not_ready"),"only not-ready propagates HostNotReady");}
                    catch(CancellationException expected){check(!boundary.equals("not_ready"),"stale permission/preparation propagates cancellation");}
                }else{
                    ContentLanguageHostSource.RepresentativeProof proof=restoreOnly(cold,represented(),()->true);
                    if(boundary.equals("same"))check(proof!=null&&proof.current()&&NativeInventory.reads==reads+2,
                        "durable representative is available before calling any ordinary album verifier");
                    else check(proof==null&&NativeInventory.reads==reads+(boundary.equals("revision")?1:2),
                        "stale persisted evidence returns a bounded miss and leaves complete fallback to the caller");
                }
                check(Server.requests==requests&&NativeInventory.memberReads==members
                        &&!NativeInventory.operations.contains("songs:0:"+PAGE_SIZE+":false")&&!NativeInventory.operations.contains("songs:0:"+PAGE_SIZE+":true"),
                    "restore-only success, miss and failure never perform full seed, member audit or association HTTP");
            }finally{NativeInventory.ready=true;NativeInventory.onRead=null;}
        }
    }
    public static void main(String[]args)throws Exception{
        if(args.length>0&&args[0].equals("representative_first")){restoreBeforeOrdinaryInventory();System.out.println("representative restore before ordinary inventory: "+checks);return;}
        if(args.length>0&&args[0].equals("unseen_representative")){unseenRepresentativeCandidates();System.out.println("unseen native representative: "+checks);return;}
        if(args.length>0&&args[0].equals("persistent_source")){persistentSourceProofs();maintenanceCandidates();System.out.println("persistent native source: "+checks);return;}
        if(args.length>0&&args[0].equals("native_revision")){simultaneousNativeRevision();System.out.println("native revision scoped overlap: "+checks);return;}
        if(args.length>0&&args[0].equals("association_batch")){sourceAssociationBatch();System.out.println("native association batch: "+checks);return;}
        if(args.length>0&&args[0].equals("field_progress")){visibleFieldProgress();System.out.println("independent field progress: "+checks);return;}
        factoryAndEvidence();revokedNativeOwner();cancelledNativeWait();parsedMemoAndOverlap();boundedMaterialOwners();stalledBackgroundRead();stalledBackgroundMaterials();
        cancelledFlightOwner();sameReaderMemoBoundaries();memoPublishRace();warmCancellationIsolation();representativeProofs();representativeRevocation();
        for(String boundary:new String[]{"same","language","policy","account","capability","preparation"})rawFlight(boundary);
        simultaneousNativeRevision();sourceAssociationBatch();visibleFieldProgress();persistentSourceProofs();maintenanceCandidates();unseenRepresentativeCandidates();restoreBeforeOrdinaryInventory();
        System.out.println("Content visible reader lanes: "+checks+" production source assertions; synthetic I/O only; no device timing acceptance");
    }
}
