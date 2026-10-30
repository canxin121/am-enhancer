package cn.cxits.amenhancer;

import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;
import static cn.cxits.amenhancer.ContentLanguageRuntimeFixtureTests.*;

/** Real Runtime/Store with held synthetic transport boundaries. No device speed claims. */
public final class ContentLanguageHighConcurrencyRuntimeTests {
    private static final String[] RAW={ORIGINAL,"original-artist","original-album"};
    private static void open()throws Exception {
        HostRuntime.context=new android.content.Context(Files.createTempDirectory("am-high-concurrency-").toFile());
        ContentLanguageRuntime.install(ContentLanguageHighConcurrencyRuntimeTests.class.getClassLoader());
        selected("zh-Hans");barrier();
    }
    private static void concurrentScreen()throws Exception {
        final int count=16;
        List<ContentLanguageHostSource.FetchGate> gates=new ArrayList<>();
        CountDownLatch held=new CountDownLatch(1),releaseDispatcher=new CountDownLatch(1);
        Future<?> dispatch=visibleCoordinator().submit(()->{held.countDown();try{releaseDispatcher.await(8,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});
        check(held.await(3,TimeUnit.SECONDS),"hold dispatcher while one screen's demands arrive");
        try {
            for(int i=0;i<count;i++){
                String id=Integer.toString(977000+i);ContentLanguageHostSource.FetchGate gate=new ContentLanguageHostSource.FetchGate();
                gates.add(gate);ContentLanguageHostSource.heldFetches.put(id,gate);renderedVisible(id,RAW);
            }
            releaseDispatcher.countDown();dispatch.get(3,TimeUnit.SECONDS);
            check(within(()->{for(ContentLanguageHostSource.FetchGate gate:gates)if(gate.entered.getCount()!=0)return false;return true;},3000),
                "all sixteen independent visible network waits overlap before any response is released");
            equal(count,ContentLanguageHostSource.visibleActive.get(),"a complete screen can occupy sixteen independent source owners");
            int requests=ContentLanguageHostSource.fetches.get();
            for(int n=0;n<200;n++)renderedVisible("977000",RAW);
            equal(requests,ContentLanguageHostSource.fetches.get(),"two hundred duplicate observations add no in-flight request");
            gates.get(15).release.countDown();
            check(within(()->"target-977015-us".equals(ContentLanguageRuntime.lookupResource("songs","977015","title",ORIGINAL)),3000),
                "one fast result persists and publishes without waiting for fifteen slow responses");
            renderedVisible("977099",RAW);
            check(within(()->"target-977099-us".equals(ContentLanguageRuntime.lookupResource("songs","977099","title",ORIGINAL)),3000),
                "completed network capacity admits a new resource without a whole-screen barrier");
            check(ContentLanguageHostSource.visiblePeak.get()<=count,"concurrency is high but remains bounded");
            selected("ja-JP");for(int i=0;i<15;i++)check(!gates.get(i).guard.getAsBoolean(),"language change revokes each independent request");
        } finally {releaseDispatcher.countDown();for(ContentLanguageHostSource.FetchGate gate:gates)gate.release.countDown();ContentLanguageHostSource.heldFetches.clear();}
        barrier();
        for(int i=0;i<15;i++){final String id=Integer.toString(977000+i);check(!work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").containsKey(id)),"late cancelled result never commits");}
        selected("zh-Hans");barrier();int before=ContentLanguageHostSource.fetches.get();
        android.net.ConnectivityManager.online=false;renderedVisible("977015",RAW);barrier();
        equal(before,ContentLanguageHostSource.fetches.get(),"persisted completed language result requires zero offline network calls");
        equal("target-977015-us",ContentLanguageRuntime.lookupResource("songs","977015","title",ORIGINAL),"language-return reload serves the completed result");
        android.net.ConnectivityManager.online=true;
    }
    private static void aliasCache()throws Exception {
        for(String type:new String[]{"songs","albums","artists"}){
            String id=type.equals("songs")?"978001":type.equals("albums")?"978002":"978003";
            ContentLanguageRuntime.observeVisible(type,id,null,RAW,true);
            check(within(()->("target-"+id+"-us").equals(ContentLanguageRuntime.lookupResource(type,id,"title",ORIGINAL)),3000),"catalog result is obtained once for "+type);barrier();
            int before=ContentLanguageHostSource.fetches.get();
            String alias="library:"+id;
            Item item=new Item(alias,id,"us",true,false,RAW[0],RAW[1],RAW[2],type);
            ContentLanguageHostSource.aliasProofs.put(type+"\n"+alias,item);
            ContentLanguageRuntime.observeVisibleLibrary(type,alias,RAW,true);
            check(within(()->id.equals(ContentLanguageRuntime.resolveLibraryCatalog(type,alias,RAW[0],RAW[1],RAW[2])),3000),"independently proved new alias is persisted for "+type);barrier();
            equal(before,ContentLanguageHostSource.fetches.get(),"proved source alias reuses existing persistent language result without refetch: "+type);
            Entry entry=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(item.identityKey()));
            check(entry!=null&&entry.allowsSource(alias)&&entry.downloaded,"cache reuse preserves the merged alias and download pin for "+type);
            ContentLanguageRuntime.observeVisibleLibrary(type,"library:979999",RAW,true);barrier();
            equal("",ContentLanguageRuntime.resolveLibraryCatalog(type,"library:979999",RAW[0],RAW[1],RAW[2]),"unknown alias is not authorized by equal names");
        }
        int requests=ContentLanguageHostSource.fetches.get();
        java.io.File root=new java.io.File(HostRuntime.context.root,"am-enhancer-content-language-v1");
        work(()->{store().close();setField("store",new Store(root,DEFAULT_LIMIT));return null;});
        android.net.ConnectivityManager.online=false;ContentLanguageRuntime.invalidateAccount();barrier();
        for(String[] pair:new String[][]{{"songs","978001"},{"albums","978002"},{"artists","978003"}}){
            String type=pair[0],id=pair[1],alias="library:"+id;
            ContentLanguageRuntime.observeVisibleLibrary(type,alias,RAW,true);barrier();
            equal(id,ContentLanguageRuntime.resolveLibraryCatalog(type,alias,RAW[0],RAW[1],RAW[2]),"cold disk reader restores authorized typed alias: "+type);
            equal("target-"+id+"-us",ContentLanguageRuntime.lookupLibraryResource(type,id,alias,"title",ORIGINAL),"cold offline reader restores language result: "+type);
        }
        equal(requests,ContentLanguageHostSource.fetches.get(),"reopening real disk and browsing three resource types makes zero HTTP-style fetches");
        android.net.ConnectivityManager.online=true;
    }
    private static void concurrentAliasMerge()throws Exception {
        final String id="978044";final int count=16;
        ContentLanguageHostSource.FetchGate gate=new ContentLanguageHostSource.FetchGate();
        ContentLanguageHostSource.heldFetches.put(id,gate);
        try{
            for(int i=0;i<count;i++){
                String alias="library:"+(988000+i);
                ContentLanguageHostSource.aliasProofs.put("songs\n"+alias,new Item(alias,id,"us",i==0,false,RAW[0],RAW[1],RAW[2],"songs"));
                ContentLanguageRuntime.observeVisibleLibrary("songs",alias,RAW,true);
            }
            check(within(()->ContentLanguageHostSource.visibleActive.get()==count,3000),"sixteen independently proved aliases may finish concurrently for one catalog resource");
        }finally{gate.release.countDown();ContentLanguageHostSource.heldFetches.remove(id);}
        check(within(()->{
            for(int i=0;i<count;i++)if(!id.equals(ContentLanguageRuntime.resolveLibraryCatalog("songs","library:"+(988000+i),RAW[0],RAW[1],RAW[2])))return false;
            return true;
        },4000),"every concurrent alias survives serialized store merge and ordered snapshot publication");barrier();
        Entry entry=work(()->store().load(ContentLanguageHostSource.currentNamespace(),"zh-Hans").get(ContentLanguageCache.identityKey("songs",id)));
        check(entry!=null&&entry.downloaded,"concurrent writes retain the original downloaded source pin");
        for(int i=0;i<count;i++)check(entry.allowsSource("library:"+(988000+i)),"no late publication loses a durable source alias");
    }
    public static void main(String[] args)throws Exception {
        open();if(args.length>0&&args[0].equals("cache")){aliasCache();concurrentAliasMerge();}else concurrentScreen();
        System.out.println("High concurrency/runtime cache: "+checks+" actual Runtime/disk assertions; synthetic network, no device latency acceptance");
    }
}
