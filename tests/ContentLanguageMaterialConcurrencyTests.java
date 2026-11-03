package cn.cxits.amenhancer;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import fixture.*;
import org.json.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Production material reads with deterministic transport barriers, never a timing benchmark. */
public final class ContentLanguageMaterialConcurrencyTests {
    private static int checks;
    private static final String TITLE="Same official title",ARTIST="Artist",ALBUM="Album";
    private static final String TARGET_ARTIST="\u4e2d\u6587\u827a\u4eba",TARGET_ALBUM="\u4e2d\u6587\u4e13\u8f91";
    private static final Item ITEM=new Item("catalog:songs:901","901","us",false,false,TITLE,ARTIST,ALBUM);
    private static void check(boolean ok,String reason){checks++;if(!ok)throw new AssertionError(reason);}
    private static void set(String field,Object value)throws Exception {Field f=ContentLanguageHostSource.class.getDeclaredField(field);f.setAccessible(true);f.set(null,value);}
    private static JSONObject entity(String type,String id,String title,String artist,String album) {
        return new JSONObject().put("type",type).put("id",id).put("attributes",new JSONObject().put("name",title).put("artistName",artist).put("albumName",album));
    }
    private static JSONObject link(String type,String id,String name) {
        return new JSONObject().put("data",new JSONArray().put(entity(type,id,name,"","")));
    }
    private static JSONObject song() {
        return entity("songs","901",TITLE,ARTIST,ALBUM).put("relationships",new JSONObject()
            .put("artists",link("artists","1",ARTIST)).put("albums",link("albums","2",ALBUM)));
    }
    private static void raw(String type,String id,String language,JSONObject resource) {
        ContentLanguageInventoryFixtureTests.raw("/v1/catalog/us/"+type+"/"+id+"?l="+language,new JSONObject().put("data",new JSONArray().put(resource)));
    }
    private static boolean related(String url){return url.contains("/artists/1?")||url.contains("/albums/2?");}
    private static int slots()throws Exception {
        try{Field field=ContentLanguageHostSource.class.getDeclaredField("materialTransports");field.setAccessible(true);return ((Semaphore)field.get(null)).availablePermits();}
        catch(NoSuchFieldException oldProduction){return 2;}
    }
    private static void settle()throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(slots()!=ContentLanguageConcurrency.BACKGROUND_RELATED_THREADS&&System.nanoTime()<end)Thread.sleep(5);
        check(slots()==ContentLanguageConcurrency.BACKGROUND_RELATED_THREADS,"actual completed transports return every bounded background related lease");
    }
    private static final class OwnerMap extends LinkedHashMap<String,Object> {
        private void owner(){if(Thread.currentThread().getName().equals("AMEnhancer-content-read"))throw new AssertionError("IO thread touched owner cache");}
        public Object get(Object key){owner();return super.get(key);}
        public Object put(String key,Object value){owner();return super.put(key,value);}
        public Object remove(Object key){owner();return super.remove(key);}
        public void clear(){owner();super.clear();}
    }
    private static ContentLanguageHostSource fresh()throws Exception {
        return fresh(System::nanoTime);
    }
    private static ContentLanguageHostSource fresh(java.util.function.LongSupplier clock)throws Exception {
        settle();Server.raw.clear();Server.typed.clear();Server.onRead=null;Server.onTyped=null;Server.onRaw=null;Server.onRawInvoke=null;
        Server.requests=Server.typedRequests=0;NativeInventory.reset();ContentLanguageRuntime.current=true;ContentLanguageRuntime.generation++;
        ContentLanguageRequestHooks.reset();com.apple.android.music.storeapi.model.Account.dsid=101;com.apple.android.music.storeapi.model.Account.sf="us";
        Field profiles=ContentLanguageHostSource.class.getDeclaredField("PROFILES");profiles.setAccessible(true);
        set("profile",((Object[])profiles.get(null))[0]);set("api",new s8.F());set("accountHooksReady",true);
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","zh-Hans");
        for(String language:new String[]{"en-US","zh-Hans"}) {
            Server.typed.put("songs/901:"+language,new Response(new Response.Entity("songs","901",TITLE,ARTIST,ALBUM)));
            raw("songs","901",language,song());
            raw("artists","1",language,entity("artists","1",language.equals("en-US")?ARTIST:TARGET_ARTIST,"",""));
            raw("albums","2",language,entity("albums","2",language.equals("en-US")?ALBUM:TARGET_ALBUM,ARTIST,""));
        }
        ContentLanguageHostSource source=new ContentLanguageHostSource(ContentLanguageMaterialConcurrencyTests.class.getClassLoader(),"synthetic-parallel-material",null,clock);
        for(String name:new String[]{"nameResponses","fieldResponses"}){Field map=ContentLanguageHostSource.class.getDeclaredField(name);map.setAccessible(true);map.set(source,new OwnerMap());}
        return source;
    }
    private static void correct(Result result) {
        check(result.hasDisplay()&&result.title.equals(TITLE),"independent reads retain the verified owner and official title");
        check(result.artist.equals(TARGET_ARTIST)&&result.album.equals(TARGET_ALBUM),"canonical related responses independently localize artist and album");
        check(!result.extra.retryable,"complete successful independent reads do not create a perpetual retry");
    }
    private static void parallelAndMemo()throws Exception {
        ContentLanguageHostSource source=fresh();CountDownLatch pair=new CountDownLatch(2);
        AtomicInteger active=new AtomicInteger(),maximum=new AtomicInteger(),calls=new AtomicInteger();AtomicBoolean overlap=new AtomicBoolean(true);
        Set<ContentLanguageRequestHooks.Scope> scopes=Collections.newSetFromMap(new ConcurrentHashMap<ContentLanguageRequestHooks.Scope,Boolean>());
        Server.onRaw=url->{if(!related(url))return;
            calls.incrementAndGet();ContentLanguageRequestHooks.Scope scope=ContentLanguageRequestHooks.activeMaterialScope.get();
            if(scope==null||scope.closed||scope.owner!=Thread.currentThread()||!scope.p.equals(url))throw new AssertionError("material request lost its exact per-thread scope");
            scopes.add(scope);int now=active.incrementAndGet();maximum.accumulateAndGet(now,Math::max);
            try{if(url.endsWith("l=en-US")){pair.countDown();if(!pair.await(2,TimeUnit.SECONDS))overlap.set(false);}}
            catch(InterruptedException failure){throw new AssertionError(failure);}finally{active.decrementAndGet();}
        };
        Result result=source.fetch(ITEM,"zh-Hans",false);
        check(overlap.get()&&maximum.get()>=2,"independent official artist and album reads overlap before either source response is released");
        correct(result);check(calls.get()==4&&scopes.size()==4,"four exact related documents retain distinct request scopes with no duplicate HTTP");
        for(ContentLanguageRequestHooks.Scope scope:scopes)check(scope.closed,"each actual read closes only its own request scope");
        check(NativeInventory.reads==0,"parallel material stage performs no native inventory reads");
        int requests=Server.requests,typed=Server.typedRequests;correct(source.fetch(ITEM,"zh-Hans",false));
        check(Server.requests==requests&&Server.typedRequests==typed,"warm parsed materials avoid every duplicate typed/raw request");
        Server.onRaw=null;raw("artists","1","zh-Hans",entity("artists","1","Fresh official artist","",""));
        Result forced=source.fetch(ITEM,"zh-Hans",true);
        check(forced.artist.equals("Fresh official artist")&&Server.requests>requests,"force bypasses parsed material memo and returns freshly verified fields");
        settle();
    }
    private static void networkBeforeRelated()throws Exception {
        ContentLanguageHostSource source=fresh();AtomicBoolean allowed=new AtomicBoolean(true);
        // Hold target dispatch, not the whole fetch. Under concurrent names the
        // target can legitimately start before the source response; this case
        // specifically proves that work still queued at withdrawal never starts.
        Field pool=ContentLanguageHostSource.class.getDeclaredField("documentIo");pool.setAccessible(true);
        ThreadPoolExecutor executor=(ThreadPoolExecutor)pool.get(null);
        CountDownLatch occupied=new CountDownLatch(executor.getCorePoolSize()),release=new CountDownLatch(1);
        List<Future<?>> blockers=new ArrayList<>();
        for(int i=0;i<executor.getCorePoolSize();i++)blockers.add(executor.submit(()->{
            occupied.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException failure){throw new AssertionError(failure);}
        }));
        check(occupied.await(3,TimeUnit.SECONDS),"hold independent target readers before permission withdrawal");
        Server.onTyped=key->allowed.set(false);
        boolean cancelled=false;
        try{guardedFetch(source,allowed::get);}catch(CancellationException expected){cancelled=true;}
        finally{Server.onTyped=null;release.countDown();for(Future<?> blocker:blockers)blocker.get(3,TimeUnit.SECONDS);}
        check(cancelled,"network permission loss during owner names remains a controlled cancellation");
        check(Server.typedRequests==1,"network loss after original names prevents the queued target owner request");
        noLateFields(source);settle();
    }
    private static void warmExecutorBatch()throws Exception {
        ContentLanguageHostSource source=fresh();
        Field executorField=ContentLanguageHostSource.class.getDeclaredField("materialIo");executorField.setAccessible(true);
        ThreadPoolExecutor executor=(ThreadPoolExecutor)executorField.get(null);
        int workers=executor.getCorePoolSize();
        check(workers>=32,"experimental related worker pool admits at least 32 concurrent reads");
        CountDownLatch occupied=new CountDownLatch(workers),release=new CountDownLatch(1);
        Runnable previous=()->{occupied.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException failure){throw new AssertionError(failure);}};
        List<Future<?>> blockers=new ArrayList<>();
        for(int n=0;n<workers;n++)blockers.add(executor.submit(previous));
        check(occupied.await(5,TimeUnit.SECONDS),"all retained material workers are finishing prior tasks");
        AtomicInteger reads=new AtomicInteger();Server.onRaw=url->{if(related(url))reads.incrementAndGet();};
        AtomicReference<Result> result=new AtomicReference<>();AtomicReference<Throwable> failure=new AtomicReference<>();
        Thread owner=new Thread(()->{try{result.set(source.fetch(ITEM,"zh-Hans",false));}catch(Throwable error){failure.set(error);}},"synthetic-warm-owner");
        owner.start();long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        try {
            // All real workers remain occupied above. Observe all four
            // admitted tasks directly, independently of the owner's waiting
            // primitive (individual futures or a completion queue).
            while(executor.getQueue().size()!=4&&owner.isAlive()&&System.nanoTime()<deadline)Thread.sleep(5);
            check(owner.isAlive()&&executor.getQueue().size()==4,"owner admits the complete four-document batch while all material workers remain occupied");
            check(reads.get()==0,"queued related requests cannot bypass the occupied material workers");
        }finally {release.countDown();for(Future<?> blocker:blockers)blocker.get(5,TimeUnit.SECONDS);owner.join(5000);}
        check(!owner.isAlive()&&failure.get()==null,"warm worker handover completes without owner failure");
        correct(result.get());
        check(reads.get()==4,"warm worker handover cannot drop the two target-language related documents");
        settle();
    }
    private static void cachedMaterialSurvivesSiblingWait()throws Exception {
        AtomicLong clock=new AtomicLong(1);ContentLanguageHostSource source=fresh(clock::get);
        Field ttlField=ContentLanguageHostSource.class.getDeclaredField("NAME_CACHE_TTL_NANOS");ttlField.setAccessible(true);long ttl=ttlField.getLong(null);
        Field generationField=ContentLanguageHostSource.class.getDeclaredField("accountGeneration");generationField.setAccessible(true);
        long generation=((AtomicLong)generationField.get(null)).get(),policy=ContentLanguageRuntime.sourceGeneration();String account=source.accountNamespace();
        Method read=ContentLanguageHostSource.class.getDeclaredMethod("officialFields",String.class,String.class,String.class,String.class,
            boolean.class,boolean.class,String.class,long.class,long.class);read.setAccessible(true);
        for(String language:new String[]{"en-US","zh-Hans"})read.invoke(source,"us","artists","1",language,false,false,account,generation,policy);
        Map<Object,Object> original=new HashMap<>();for(Map.Entry<?,?> entry:fieldMemo(source).entrySet())original.put(entry.getKey(),entry.getValue());
        check(original.size()==2,"only the two verified artist documents are warm before the mixed material batch");
        clock.set(ttl-1);String laterArtist="Later official artist";
        raw("artists","1","zh-Hans",entity("artists","1",laterArtist,"",""));
        AtomicInteger artistReads=new AtomicInteger(),albumReads=new AtomicInteger();CountDownLatch albums=new CountDownLatch(2);
        Server.onRaw=url->{
            if(url.contains("/artists/1?"))artistReads.incrementAndGet();
            if(!url.contains("/albums/2?"))return;albumReads.incrementAndGet();albums.countDown();
            try{if(!albums.await(3,TimeUnit.SECONDS))throw new AssertionError("both uncached album documents must enter before the clock advances");}
            catch(InterruptedException failure){throw new AssertionError(failure);}
            clock.set(ttl+2);
        };
        Result frozen=source.fetch(ITEM,"zh-Hans",false);
        check(artistReads.get()==0&&albumReads.get()==2,"a warm artist expiring during sibling reads cannot cause an unplanned canonical HTTP request");
        correct(frozen);
        for(Map.Entry<Object,Object> entry:original.entrySet()) {
            Object cached=fieldMemo(source).get(entry.getKey());
            check(cached==entry.getValue(),"using the frozen hit does not rewrite or renew its cache entry");
            Field created=cached.getClass().getDeclaredField("created");created.setAccessible(true);
            check(clock.get()-created.getLong(cached)>=ttl,"this result used a hit that actually expired while its siblings were read");
        }
        Server.onRaw=url->{if(url.contains("/artists/1?"))artistReads.incrementAndGet();if(url.contains("/albums/2?"))albumReads.incrementAndGet();};
        Result next=source.fetch(ITEM,"zh-Hans",false);
        check(next.hasDisplay()&&next.artist.equals(laterArtist)&&next.album.equals(TARGET_ALBUM),"a later fetch revalidates expired materials instead of freezing them forever");
        check(artistReads.get()==2&&albumReads.get()==2,"the next fetch refreshes only the two expired artist documents");
        Server.onRaw=null;settle();
    }
    private static void isolatedFailure()throws Exception {
        ContentLanguageHostSource source=fresh();raw("artists","1","zh-Hans",entity("artists","99","Wrong identity","",""));
        Result result=source.fetch(ITEM,"zh-Hans",false);
        check(result.hasDisplay()&&result.artist.equals(ARTIST)&&result.album.equals(TARGET_ALBUM)&&result.extra.retryable,
            "one related identity failure preserves that field and allows the other verified field to finish");
        source=fresh();Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl("/v1/catalog/us/artists/1?l=zh-Hans"),"ERROR handling raw request code: 401");
        check(source.fetch(ITEM,"zh-Hans",false).outcome==Outcome.AUTH_REQUIRED,"authorization failure stops the material batch and remains an explicit outcome");
        settle();
    }
    private static Map<?,?> fieldMemo(ContentLanguageHostSource source)throws Exception {Field field=ContentLanguageHostSource.class.getDeclaredField("fieldResponses");field.setAccessible(true);return (Map<?,?>)field.get(source);}
    private static void noLateFields(ContentLanguageHostSource source)throws Exception {
        for(Object key:fieldMemo(source).keySet())check(!key.toString().contains("\nartists\n1\n")&&!key.toString().contains("\nalbums\n2\n"),"late related response never enters owner memo");
    }
    private static Result guardedFetch(ContentLanguageHostSource source,BooleanSupplier allowed)throws Exception {
        try{Method fetch=ContentLanguageHostSource.class.getDeclaredMethod("fetch",Item.class,String.class,boolean.class,BooleanSupplier.class);fetch.setAccessible(true);return (Result)fetch.invoke(source,ITEM,"zh-Hans",false,allowed);}
        catch(NoSuchMethodException oldProduction){return source.fetch(ITEM,"zh-Hans",false);}
        catch(InvocationTargetException wrapped){Throwable cause=wrapped.getCause();if(cause instanceof Exception)throw (Exception)cause;throw wrapped;}
    }
    private static void lateBoundary(String boundary)throws Exception {
        ContentLanguageHostSource source=fresh();CountDownLatch pending=new CountDownLatch(2);List<Runnable> completions=new CopyOnWriteArrayList<>();
        AtomicInteger relatedRequests=new AtomicInteger();AtomicBoolean allowed=new AtomicBoolean(true);
        Server.onRawInvoke=(url,callback,response)->{
            if(!related(url))return response;relatedRequests.incrementAndGet();
            completions.add(()->((kotlin.coroutines.Continuation)callback).resumeWith(response));pending.countDown();
            return zg.a.COROUTINE_SUSPENDED;
        };
        AtomicReference<Result> result=new AtomicReference<>();AtomicReference<Throwable> failure=new AtomicReference<>();
        Thread owner=new Thread(()->{try{result.set(guardedFetch(source,allowed::get));}catch(Throwable error){failure.set(error);}},"synthetic-content-owner");
        owner.start();check(pending.await(3,TimeUnit.SECONDS),"two raw requests reach the actual asynchronous host boundary");
        if(boundary.equals("policy"))ContentLanguageRuntime.generation++;
        else if(boundary.equals("account"))com.apple.android.music.storeapi.model.Account.dsid++;
        else if(boundary.equals("capability"))ContentLanguageRequestHooks.invalidateCapabilities();
        else if(boundary.equals("network"))allowed.set(false);
        else if(boundary.equals("interrupt"))owner.interrupt();
        owner.join(3000);
        try {
            check(!owner.isAlive()&&failure.get()!=null&&result.get()==null,"changed "+boundary+" ends the owner wait without a display result");
            check(failure.get() instanceof CancellationException||failure.get() instanceof ContentLanguageHostSource.AccountChangedException||failure.get() instanceof InterruptedException,
                "changed "+boundary+" reports a controlled invalidation boundary");
            int inFlight=relatedRequests.get();
            check(inFlight>=2&&inFlight<=4&&slots()==ContentLanguageConcurrency.BACKGROUND_RELATED_THREADS-inFlight,
                "cancelled wait retains each in-flight transport slot until its real host response completes");
            noLateFields(source);
        }finally {
            for(Runnable completion:completions)completion.run();if(owner.isAlive()){owner.interrupt();owner.join(3000);}
            Server.onRawInvoke=null;settle();
        }
        noLateFields(source);
    }
    private static void relationRejection()throws Exception {
        ContentLanguageHostSource source=fresh();JSONObject different=song();different.getJSONObject("relationships").put("artists",link("artists","8","Another artist"));
        raw("songs","901","zh-Hans",different);AtomicInteger artistReads=new AtomicInteger();
        Server.onRaw=url->{if(url.contains("/artists/"))artistReads.incrementAndGet();};
        Result result=source.fetch(ITEM,"zh-Hans",false);
        check(result.hasDisplay()&&result.artist.equals(ARTIST)&&result.album.equals(TARGET_ALBUM),"changed relationship identity preserves artist independently of album");
        check(artistReads.get()==0,"planner never requests an unrelated artist before resolver rejection");
    }
    private static ThreadPoolExecutor maintenancePool()throws Exception {
        Field field;
        try{field=ContentLanguageHostSource.class.getDeclaredField("maintenanceMaterialIo");}
        catch(NoSuchFieldException oldProduction){field=ContentLanguageHostSource.class.getDeclaredField("materialIo");}
        field.setAccessible(true);return (ThreadPoolExecutor)field.get(null);
    }
    private static Semaphore sharedTransports()throws Exception {
        Field field=ContentLanguageHostSource.class.getDeclaredField("visibleTransports");field.setAccessible(true);return (Semaphore)field.get(null);
    }
    private static boolean within(BooleanSupplier condition,long millis)throws Exception {
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(millis);
        while(!condition.getAsBoolean()&&System.nanoTime()<deadline)Thread.sleep(5);
        return condition.getAsBoolean();
    }
    private static void release(Queue<Runnable> completions){Runnable completion;while((completion=completions.poll())!=null)completion.run();}
    private static void maintenanceOwners(boolean cancel)throws Exception {
        fresh();ThreadPoolExecutor pool=maintenancePool();long before=pool.getTaskCount();Semaphore transports=sharedTransports();
        final int physicalBudget=ContentLanguageConcurrency.VISIBLE_TRANSPORTS;
        check(pool.getCorePoolSize()>=32,"maintenance related readers have at least 32 concurrent positions");
        check(transports.availablePermits()==physicalBudget,"previous physical shared requests have completed before maintenance starts");
        ContentLanguageHostSource[] readers=new ContentLanguageHostSource[8];Thread[] owners=new Thread[8];
        Result[] results=new Result[8];Throwable[] failures=new Throwable[8];AtomicBoolean allowed=new AtomicBoolean(true);
        Queue<Runnable> background=new ConcurrentLinkedQueue<>(),foreground=new ConcurrentLinkedQueue<>();
        AtomicInteger backgroundReads=new AtomicInteger(),foregroundReads=new AtomicInteger(),documents=new AtomicInteger();
        AtomicBoolean budgeted=new AtomicBoolean(true);CountDownLatch start=new CountDownLatch(1);
        Server.onTyped=key->{
            if(transports.availablePermits()==physicalBudget)budgeted.set(false);
            if(Thread.currentThread().getName().equals("AMEnhancer-content-maintenance-document"))documents.incrementAndGet();
        };
        Server.onRawInvoke=(url,callback,response)->{
            if(!related(url))return response;
            ContentLanguageRequestHooks.Scope scope=ContentLanguageRequestHooks.activeMaterialScope.get();
            if(scope==null||scope.closed||scope.owner!=Thread.currentThread()||!scope.p.equals(url))throw new AssertionError("maintenance request lost its exact scope");
            boolean visible=Thread.currentThread().getName().equals("AMEnhancer-content-visible-read");
            (visible?foregroundReads:backgroundReads).incrementAndGet();
            (visible?foreground:background).add(()->((kotlin.coroutines.Continuation)callback).resumeWith(response));
            return zg.a.COROUTINE_SUSPENDED;
        };
        for(int n=0;n<8;n++){
            // Independent material sets exercise the maximum four documents per
            // owner; successful request deduplication can only reduce this load.
            readers[n]=new ContentLanguageHostSource(ContentLanguageMaterialConcurrencyTests.class.getClassLoader(),"synthetic-maintenance-"+n,null).forkMaintenanceReader(n);
            final int index=n;owners[n]=new Thread(()->{try{start.await();results[index]=guardedFetch(readers[index],allowed::get);}
                catch(Throwable failure){failures[index]=failure;}},"synthetic-maintenance-owner-"+n);
            owners[n].setDaemon(true);owners[n].start();
        }
        Thread visibleOwner=null;
        try{
            start.countDown();
            boolean admitted=within(()->pool.getTaskCount()-before==32,3000);
            check(admitted,"eight maintenance owners admit all 32 related tasks; accepted="+(pool.getTaskCount()-before)+" instead of local capacity field failures");
            check(within(()->backgroundReads.get()==32,5000),"maintenance makes all 32 related requests concurrently before any held response completes");
            check(pool.getQueue().isEmpty(),"32-way maintenance reads do not stall in the related executor queue");
            check(documents.get()==8&&budgeted.get(),"maintenance target documents and owner calls acquire physical shared permits");
            if(cancel){
                allowed.set(false);for(Thread owner:owners)owner.join(3000);
                for(int n=0;n<8;n++)check(!owners[n].isAlive()&&results[n]==null&&failures[n] instanceof CancellationException,
                    "scope withdrawal cancels each waiting maintenance owner without a partial display result");
                check(within(()->pool.getQueue().isEmpty(),3000),"withdrawal purges every not-started maintenance material");
                check(backgroundReads.get()==32&&transports.availablePermits()==physicalBudget-32,"cancelled waits retain all 32 physical leases until real responses arrive");
                for(ContentLanguageHostSource reader:readers)noLateFields(reader);
            }else{
                ContentLanguageHostSource visible=new ContentLanguageHostSource(ContentLanguageMaterialConcurrencyTests.class.getClassLoader(),"synthetic-priority",null).forkVisibleReader(0);
                AtomicReference<Result> visibleResult=new AtomicReference<>();AtomicReference<Throwable> visibleFailure=new AtomicReference<>();
                visibleOwner=new Thread(()->{try{visibleResult.set(visible.fetch(ITEM,"zh-Hans",false));}catch(Throwable failure){visibleFailure.set(failure);}},"synthetic-foreground-owner");
                visibleOwner.setDaemon(true);visibleOwner.start();
                check(within(()->foregroundReads.get()==4,3000),"independent foreground workers start while all maintenance materials remain held");
                check(transports.availablePermits()==physicalBudget-36,"foreground and maintenance account for 36 actual in-flight related requests in one shared budget");
                release(foreground);visibleOwner.join(3000);
                check(!visibleOwner.isAlive()&&visibleFailure.get()==null,"foreground completion does not wait for the maintenance queue");correct(visibleResult.get());
                long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                while(Arrays.stream(owners).anyMatch(Thread::isAlive)&&System.nanoTime()<end){release(background);Thread.sleep(5);}
                for(int n=0;n<8;n++){check(!owners[n].isAlive()&&failures[n]==null,"every accepted maintenance batch completes without local rejection");correct(results[n]);}
                check(backgroundReads.get()==32,"all four related documents for all eight owners complete exactly once");
            }
        }finally{
            allowed.set(false);start.countDown();
            for(Thread owner:owners)if(owner.isAlive())owner.interrupt();
            if(visibleOwner!=null&&visibleOwner.isAlive())visibleOwner.interrupt();
            release(background);release(foreground);for(Thread owner:owners)owner.join(3000);
            if(visibleOwner!=null)visibleOwner.join(3000);
            release(background);release(foreground);Server.onRawInvoke=null;Server.onTyped=null;
            check(within(()->transports.availablePermits()==physicalBudget,3000),"only actual host completion returns every shared transport permit");
        }
        if(cancel)for(ContentLanguageHostSource reader:readers)noLateFields(reader);
    }
    private static void maintenanceAdmissionCancellation()throws Exception {
        ContentLanguageHostSource reader=fresh().forkMaintenanceReader(0);ThreadPoolExecutor pool=maintenancePool();
        CountDownLatch occupied=new CountDownLatch(pool.getCorePoolSize()),release=new CountDownLatch(1);
        List<Future<?>> blockers=new ArrayList<>();Runnable block=()->{occupied.countDown();try{release.await(8,TimeUnit.SECONDS);}catch(InterruptedException ignored){Thread.currentThread().interrupt();}};
        for(int n=0;n<pool.getCorePoolSize();n++)blockers.add(pool.submit(block));
        check(occupied.await(3,TimeUnit.SECONDS),"hold maintenance workers at the owner handover boundary");
        int capacity=pool.getQueue().remainingCapacity();for(int n=0;n<capacity;n++)blockers.add(pool.submit(block));
        AtomicBoolean allowed=new AtomicBoolean(true);AtomicReference<Throwable> failure=new AtomicReference<>();AtomicReference<Result> result=new AtomicReference<>();
        Thread owner=new Thread(()->{try{result.set(guardedFetch(reader,allowed::get));}catch(Throwable problem){failure.set(problem);}},"synthetic-admission-owner");owner.setDaemon(true);
        try{
            owner.start();
            check(within(()->Arrays.stream(owner.getStackTrace()).anyMatch(frame->frame.getMethodName().equals("executeRead")),3000),"full bounded maintenance queue waits on the owner instead of failing an official field");
            allowed.set(false);owner.join(3000);
            check(!owner.isAlive()&&result.get()==null&&failure.get() instanceof CancellationException,"scope withdrawal cancels capacity admission before dispatch");
            check(pool.getQueue().size()==capacity,"cancelled admission leaves no queued task behind");noLateFields(reader);
        }finally{
            allowed.set(false);release.countDown();if(owner.isAlive())owner.interrupt();owner.join(3000);
            for(Future<?> blocker:blockers)blocker.get(3,TimeUnit.SECONDS);
        }
    }
    public static void main(String[]args)throws Exception {
        if(args.length!=0&&args[0].equals("maintenance")){
            maintenanceOwners(false);maintenanceOwners(true);maintenanceAdmissionCancellation();
            System.out.println("Content maintenance capacity: "+checks+" production assertions; eight owners, actual scoped continuations, no device acceptance");return;
        }
        networkBeforeRelated();warmExecutorBatch();parallelAndMemo();cachedMaterialSurvivesSiblingWait();isolatedFailure();relationRejection();
        for(String boundary:new String[]{"policy","account","capability","network","interrupt"})lateBoundary(boundary);
        maintenanceOwners(false);maintenanceOwners(true);maintenanceAdmissionCancellation();
        System.out.println("Content material concurrency: "+checks+" production assertions; synthetic scoped HTTP; no latency or device acceptance");
    }
}
