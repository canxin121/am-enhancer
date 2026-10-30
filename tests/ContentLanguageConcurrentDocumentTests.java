package cn.cxits.amenhancer;

import fixture.*;
import org.json.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Real scoped source/HTTP continuation code; synthetic official documents only. */
public final class ContentLanguageConcurrentDocumentTests {
    private static int checks;
    private static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    private static void set(String name,Object value)throws Exception{Field f=ContentLanguageHostSource.class.getDeclaredField(name);f.setAccessible(true);f.set(null,value);}
    private static ContentLanguageHostSource fresh()throws Exception {
        return fresh(System::nanoTime);
    }
    private static ContentLanguageHostSource fresh(java.util.function.LongSupplier clock)throws Exception {
        NativeInventory.reset();Server.raw.clear();Server.typed.clear();Server.requests=Server.typedRequests=0;
        Server.onRead=null;Server.onTyped=null;Server.onRaw=null;Server.onRawInvoke=null;
        ContentLanguageRequestHooks.reset();ContentLanguageRuntime.current=true;ContentLanguageRuntime.generation++;ContentLanguageRuntime.preparation++;
        com.apple.android.music.storeapi.model.Account.dsid=101;com.apple.android.music.storeapi.model.Account.sf="us";
        Field all=ContentLanguageHostSource.class.getDeclaredField("PROFILES");all.setAccessible(true);
        set("profile",((Object[])all.get(null))[0]);set("api",new s8.F());set("accountHooksReady",true);
        return new ContentLanguageHostSource(ContentLanguageConcurrentDocumentTests.class.getClassLoader(),"synthetic-high-read",null,clock);
    }
    private static void documents(){
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        for(String lang:new String[]{"en-US","zh-Hans"}){
            String title=lang.equals("en-US")?"Official album":"官方专辑";
            Server.typed.put("albums/9901:"+lang,new Response(new Response.Entity("albums","9901",title,"Artist","")));
            JSONObject entity=new JSONObject().put("type","albums").put("id","9901").put("attributes",new JSONObject().put("name",title).put("artistName","Artist"));
            ContentLanguageInventoryFixtureTests.raw("/v1/catalog/us/albums/9901?l="+lang,new JSONObject().put("data",new JSONArray().put(entity)));
        }
    }
    private static void pair(boolean names)throws Exception {
        ContentLanguageHostSource parent=fresh();documents();ContentLanguageHostSource reader=parent.forkVisibleReader(0);
        CountDownLatch pair=new CountDownLatch(2);AtomicBoolean overlap=new AtomicBoolean(true);AtomicInteger entered=new AtomicInteger();
        java.util.function.Consumer<String> rendezvous=key->{
            if(names?!key.startsWith("albums/9901:"):!key.contains("/albums/9901?"))return;
            entered.incrementAndGet();pair.countDown();try{if(!pair.await(2,TimeUnit.SECONDS))overlap.set(false);}catch(InterruptedException e){throw new AssertionError(e);}
        };
        if(names)Server.onTyped=rendezvous;else Server.onRaw=rendezvous;
        Item item=new Item("catalog:albums:9901","9901","us",false,false,"Official album","Artist","","albums");
        Result result=reader.fetch(item,"zh-Hans",false);
        check(result.hasDisplay()&&result.title.equals("官方专辑"),"independent official names preserve exact resource and baseline");
        check(entered.get()==2&&overlap.get(),names?"origin and target name HTTP requests overlap within one resource":"origin and target supplemental HTTP requests overlap within one resource");
        Server.onTyped=null;Server.onRaw=null;
        int typed=Server.typedRequests,raw=Server.requests;
        check(parent.forkVisibleReader(1).fetch(item,"zh-Hans",false).title.equals("官方专辑"),"another source reads the same validated language result");
        check(Server.typedRequests==typed&&Server.requests==raw,"warm independent source reuses exact-language name and field documents with zero HTTP");
    }
    private static JSONObject relation(String type,String id,String name){
        return new JSONObject().put("data",new JSONArray().put(new JSONObject().put("type",type).put("id",id)
            .put("attributes",new JSONObject().put("name",name))));
    }
    private static Item songDocuments(String id,String album){
        for(String lang:new String[]{"en-US","zh-Hans"}){
            Server.typed.put("songs/"+id+":"+lang,new Response(new Response.Entity("songs",id,"Song "+id,"Artist","Album "+album)));
            JSONObject song=new JSONObject().put("type","songs").put("id",id).put("attributes",new JSONObject().put("name","Song "+id).put("artistName","Artist").put("albumName","Album "+album))
                .put("relationships",new JSONObject().put("artists",relation("artists","11","Artist")).put("albums",relation("albums",album,"Album "+album)));
            ContentLanguageInventoryFixtureTests.raw("/v1/catalog/us/songs/"+id+"?l="+lang,new JSONObject().put("data",new JSONArray().put(song)));
            JSONObject artist=new JSONObject().put("type","artists").put("id","11").put("attributes",new JSONObject().put("name",lang.equals("en-US")?"Artist":"共同中文艺人"));
            ContentLanguageInventoryFixtureTests.raw("/v1/catalog/us/artists/11?l="+lang,new JSONObject().put("data",new JSONArray().put(artist)));
            JSONObject release=new JSONObject().put("type","albums").put("id",album).put("attributes",new JSONObject().put("name",lang.equals("en-US")?"Album "+album:"中文专辑 "+album).put("artistName","Artist"));
            ContentLanguageInventoryFixtureTests.raw("/v1/catalog/us/albums/"+album+"?l="+lang,new JSONObject().put("data",new JSONArray().put(release)));
        }
        return new Item("catalog:songs:"+id,id,"us",false,false,"Song "+id,"Artist","Album "+album);
    }
    private static void sharedMaterials()throws Exception {
        ContentLanguageHostSource parent=fresh();ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        Item first=songDocuments("994001","21"),second=songDocuments("994002","22");
        ContentLanguageHostSource a=parent.forkVisibleReader(0),b=parent.forkVisibleReader(1);
        AtomicInteger artistReads=new AtomicInteger();CountDownLatch held=new CountDownLatch(1);
        AtomicReference<Runnable> completion=new AtomicReference<>();AtomicReference<Result> one=new AtomicReference<>();AtomicReference<Throwable> failure=new AtomicReference<>();
        Server.onRaw=url->{if(url.contains("/artists/11?"))artistReads.incrementAndGet();};
        Server.onRawInvoke=(url,callback,response)->{
            if(url.contains("/albums/21?")&&url.endsWith("l=en-US")){
                completion.set(()->((kotlin.coroutines.Continuation)callback).resumeWith(response));held.countDown();return zg.a.COROUTINE_SUSPENDED;
            }
            return response;
        };
        Thread pending=new Thread(()->{try{one.set(a.fetch(first,"zh-Hans",false));}catch(Throwable t){failure.set(t);}},"synthetic-shared-material-owner");pending.setDaemon(true);pending.start();
        try{
            check(held.await(3,TimeUnit.SECONDS),"first resource is waiting for an unrelated album response");
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);while(artistReads.get()<2&&System.nanoTime()<until)Thread.sleep(2);
            Result two=b.fetch(second,"zh-Hans",false);
            check(two.hasDisplay()&&two.artist.equals("共同中文艺人"),"second resource uses the exact shared official artist relationship");
            check(artistReads.get()==2,"completed artist documents are cached before unrelated album documents finish");
            check(pending.isAlive(),"shared artist reuse does not require the first resource to finish");
        }finally{if(completion.get()!=null)completion.get().run();pending.join(5000);Server.onRaw=null;Server.onRawInvoke=null;}
        check(!pending.isAlive()&&failure.get()==null&&one.get()!=null&&one.get().artist.equals("共同中文艺人"),"both resources retain independently verified results");
    }
    private static void completedMaterialTtl()throws Exception {
        AtomicLong clock=new AtomicLong(1);ContentLanguageHostSource parent=fresh(clock::get);
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        Item item=songDocuments("994003","23");ContentLanguageHostSource reader=parent.forkVisibleReader(0);
        CountDownLatch held=new CountDownLatch(1);AtomicInteger artistReads=new AtomicInteger();
        AtomicReference<Runnable> completion=new AtomicReference<>();AtomicReference<Throwable> failure=new AtomicReference<>();
        AtomicReference<Result> result=new AtomicReference<>();
        Server.onRaw=url->{if(url.contains("/artists/11?"))artistReads.incrementAndGet();};
        Server.onRawInvoke=(url,callback,response)->{
            if(url.contains("/albums/23?")&&url.endsWith("l=en-US")){
                completion.set(()->((kotlin.coroutines.Continuation)callback).resumeWith(response));held.countDown();return zg.a.COROUTINE_SUSPENDED;
            }return response;
        };
        Thread owner=new Thread(()->{try{result.set(reader.fetch(item,"zh-Hans",false));}catch(Throwable t){failure.set(t);}},"synthetic-field-ttl-owner");owner.setDaemon(true);owner.start();
        try{
            check(held.await(3,TimeUnit.SECONDS),"one album material remains in flight while artists complete");
            Field sharedField=ContentLanguageHostSource.class.getDeclaredField("shared");sharedField.setAccessible(true);Object shared=sharedField.get(reader);
            Field lockField=shared.getClass().getDeclaredField("lock"),memoField=shared.getClass().getDeclaredField("memo");lockField.setAccessible(true);memoField.setAccessible(true);
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);int ready=0;
            while(ready<2&&System.nanoTime()<until){
                synchronized(lockField.get(shared)){ready=0;for(Object key:((Map<?,?>)memoField.get(shared)).keySet())if(key.toString().startsWith("fields\n")&&key.toString().contains("\nartists\n11\n"))ready++;}
                if(ready<2)Thread.sleep(2);
            }
            check(ready==2&&artistReads.get()==2,"both exact artist documents are shared before the slow sibling completes");
            Field ttl=ContentLanguageHostSource.class.getDeclaredField("NAME_CACHE_TTL_NANOS");ttl.setAccessible(true);clock.set(ttl.getLong(null)+2);
        }finally{if(completion.get()!=null)completion.get().run();owner.join(5000);Server.onRawInvoke=null;}
        check(!owner.isAlive()&&failure.get()==null&&result.get()!=null&&result.get().artist.equals("共同中文艺人"),"frozen completed material remains valid for its already-started group");
        Field local=ContentLanguageHostSource.class.getDeclaredField("fieldResponses");local.setAccessible(true);int checked=0;
        for(Map.Entry<?,?> entry:((Map<?,?>)local.get(reader)).entrySet())if(entry.getKey().toString().contains("\nartists\n11\n")){
            Field created=entry.getValue().getClass().getDeclaredField("created");created.setAccessible(true);
            check(created.getLong(entry.getValue())==1,"owner promotion does not renew an artist document while waiting for an album");checked++;
        }
        check(checked==2,"both artist documents retain their actual completion timestamp");
        check(reader.fetch(item,"zh-Hans",false).artist.equals("共同中文艺人"),"next independent lookup refreshes expired official material correctly");
        check(artistReads.get()==4,"expired artist documents are fetched exactly once per language on the next lookup");Server.onRaw=null;
    }
    private static void transports()throws Exception {
        ContentLanguageHostSource parent=fresh();int limit=32;
        List<Runnable> completions=new CopyOnWriteArrayList<>();List<Thread> threads=new ArrayList<>();
        AtomicInteger issued=new AtomicInteger(),active=new AtomicInteger(),peak=new AtomicInteger(),done=new AtomicInteger();
        AtomicReference<Throwable> failure=new AtomicReference<>();CountDownLatch entered=new CountDownLatch(limit),extra=new CountDownLatch(1);
        Server.onRawInvoke=(url,callback,response)->{
            peak.accumulateAndGet(active.incrementAndGet(),Math::max);
            AtomicBoolean completed=new AtomicBoolean();
            completions.add(()->{if(completed.compareAndSet(false,true)){active.decrementAndGet();((kotlin.coroutines.Continuation)callback).resumeWith(response);}});
            if(issued.incrementAndGet()<=limit)entered.countDown();else extra.countDown();return zg.a.COROUTINE_SUSPENDED;
        };
        try {
            for(int i=0;i<=limit;i++){
                final int n=i;String path="/v1/catalog/us/albums/"+(991000+i)+"?l=zh-Hans";
                Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl(path),"synthetic-response");
                ContentLanguageHostSource reader=parent.forkVisibleReader(i%2);
                Thread thread=new Thread(()->{try{reader.readAuthorizedJson(path,4096);done.incrementAndGet();}catch(Throwable t){failure.compareAndSet(null,t);}},"synthetic-http-"+i);
                thread.setDaemon(true);threads.add(thread);
                if(i==limit){check(entered.await(3,TimeUnit.SECONDS),"thirty-two independent foreground transports enter before any callback completes");}
                thread.start();
            }
            check(!extra.await(200,TimeUnit.MILLISECONDS),"thirty-third transport waits for actual capacity rather than exceeding it");
            completions.get(0).run();check(extra.await(2,TimeUnit.SECONDS),"actual completion immediately admits the next transport");
            check(peak.get()==limit,"actual active continuation peak is thirty-two");
        } finally {
            for(Runnable complete:completions)complete.run();
            if(entered.getCount()!=0)ContentLanguageRuntime.generation++;
            for(Thread thread:threads)thread.join(5000);
            for(Runnable complete:completions)complete.run();Server.onRawInvoke=null;
        }
        check(failure.get()==null&&done.get()==limit+1,"all bounded foreground requests finish without a lost callback");
        check(active.get()==0,"every issued transport lease has a real completion");
    }
    private static Object loadCapability(ContentLanguageHostSource source,String storefront)throws Exception {
        Field client=ContentLanguageHostSource.class.getDeclaredField("api");client.setAccessible(true);
        Method read=ContentLanguageHostSource.class.getDeclaredMethod("capability",Object.class,String.class,String.class,boolean.class,long.class);read.setAccessible(true);
        try{return read.invoke(source,client.get(null),storefront,source.accountNamespace(),false,ContentLanguageRuntime.generation);}
        catch(InvocationTargetException failure){Throwable cause=failure.getCause();if(cause instanceof Exception)throw (Exception)cause;throw (Error)cause;}
    }
    private static boolean capabilityCurrent(Object capability)throws Exception {
        Field field=capability.getClass().getDeclaredField("scope");field.setAccessible(true);Object scope=field.get(capability);
        Method current=scope.getClass().getDeclaredMethod("current");current.setAccessible(true);return (Boolean)current.invoke(scope);
    }
    private static void revokeDocumentScope(String dimension) {
        if(dimension.equals("policy"))ContentLanguageRuntime.generation++;
        else if(dimension.equals("preparation"))ContentLanguageRuntime.preparation++;
        else if(dimension.equals("capability"))try{
            Field epoch=ContentLanguageRequestHooks.class.getDeclaredField("epoch");epoch.setAccessible(true);epoch.setLong(null,epoch.getLong(null)+1);
        }catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
        else if(dimension.equals("current"))ContentLanguageRuntime.current=false;
        else throw new AssertionError("Unknown synthetic revocation dimension");
    }
    private static void batchDocuments(String first,String second) {
        for(String language:new String[]{"en-US","zh-Hans"}){
            JSONArray rows=new JSONArray();
            for(String id:new String[]{first,second})rows.put(new JSONObject().put("type","songs").put("id",id)
                .put("attributes",new JSONObject().put("name","Song "+id).put("artistName","Artist").put("albumName","Album "+id)));
            ContentLanguageInventoryFixtureTests.raw("/v1/catalog/us/songs?ids="+first+","+second+"&l="+language+"&include=artists,albums",new JSONObject().put("data",rows));
        }
    }
    /** A leftover foreign capability was not read by this current document.
     * It must not revoke an otherwise valid name or optional batch result. */
    private static void staleCapabilitySeed(boolean batch)throws Exception {
        for(String dimension:new String[]{"policy","preparation","capability"}){
            ContentLanguageHostSource parent=fresh();documents();ContentLanguageHostSource reader=parent.forkVisibleReader(0);
            ContentLanguageInventoryFixtureTests.capability("tw","zh-Hant","zh-Hant");
            AtomicInteger foreignReads=new AtomicInteger(),batchReads=new AtomicInteger();
            Server.onRaw=url->{if(url.contains("/v1/storefronts/tw"))foreignReads.incrementAndGet();if(url.contains("/songs?ids="))batchReads.incrementAndGet();};
            try {
                Object stale=loadCapability(reader,"tw");check(capabilityCurrent(stale),"foreign seed begins as a genuinely current official capability");
                revokeDocumentScope(dimension);check(!capabilityCurrent(stale),"unused foreign capability is stale in "+dimension);
                long policy=ContentLanguageRuntime.generation,preparation=ContentLanguageRuntime.preparation;
                if(batch){
                    String first="995101",second="995102";batchDocuments(first,second);
                    List<Item> items=Arrays.asList(new Item("catalog:songs:"+first,first,"us",false,false,"Song "+first,"Artist","Album "+first),
                        new Item("catalog:songs:"+second,second,"us",false,false,"Song "+second,"Artist","Album "+second));
                    reader.prefetchVisibleObserved(items,"zh-Hans",()->true);
                    check(batchReads.get()==2,"both current source and target batches complete despite unrelated stale "+dimension+" capability");
                }else{
                    Item item=new Item("catalog:albums:9901","9901","us",false,false,"Official album","Artist","","albums");
                    Result result=reader.fetch(item,"zh-Hans",false);
                    check(result.hasDisplay()&&result.title.equals("官方专辑"),"validated current name survives unrelated stale "+dimension+" capability");
                }
                check(ContentLanguageRuntime.generation==policy&&ContentLanguageRuntime.preparation==preparation,"live document scope did not change during the successful read");
                check(foreignReads.get()==1,"unused stale storefront is neither requested nor needed by the current document");
                check(!capabilityCurrent(stale),"success does not relabel stale capability authority");
                Object refreshed=loadCapability(reader,"tw");
                check(refreshed!=stale&&capabilityCurrent(refreshed),"later actual use refreshes the stale foreign capability under current authority");
                check(foreignReads.get()==2,"actual stale storefront use performs exactly one new authorized read");
            } finally {Server.onRaw=null;}
        }
    }
    /** Filtering optional seed entries must never accept a genuinely revoked
     * active read, its name result, or a result whose current guard was withdrawn. */
    private static void activeDocumentRevocation()throws Exception {
        for(String dimension:new String[]{"policy","preparation","capability","current"}){
            ContentLanguageHostSource parent=fresh();documents();ContentLanguageHostSource reader=parent.forkVisibleReader(0);
            AtomicBoolean changed=new AtomicBoolean();
            Server.onTyped=key->{if(key.equals("albums/9901:zh-Hans")&&changed.compareAndSet(false,true))revokeDocumentScope(dimension);};
            boolean cancelled=false;
            try {
                Item item=new Item("catalog:albums:9901","9901","us",false,false,"Official album","Artist","","albums");
                reader.fetch(item,"zh-Hans",false);
            }catch(CancellationException expected){cancelled=true;}
            finally{Server.onTyped=null;ContentLanguageRuntime.current=true;}
            check(changed.get(),"real target-name continuation triggered "+dimension+" revocation");
            check(cancelled,"actual active "+dimension+" revocation still rejects the whole result");
        }
    }
    public static void main(String[] args)throws Exception {
        String mode=args.length==0?"names":args[0];
        if(mode.equals("stale"))staleCapabilitySeed(false);else if(mode.equals("stale_batch"))staleCapabilitySeed(true);else if(mode.equals("revoke"))activeDocumentRevocation();
        else if(mode.equals("transport"))transports();else if(mode.equals("shared"))sharedMaterials();else if(mode.equals("ttl"))completedMaterialTtl();else pair(mode.equals("names"));
        System.out.println("Concurrent document "+mode+": "+checks+" actual source/continuation assertions; synthetic responses, no device acceptance");
    }
}
