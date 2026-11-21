package cn.cxits.amenhancer;

import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.*;

/** Synthetic anonymous-provider and per-song cache/selection regression. */
public final class ContentLanguageExternalLyricsProviderTests {
    private static int checks;
    private static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private static void until(java.util.function.BooleanSupplier test)throws Exception {
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(6);
        while(!test.getAsBoolean()&&System.nanoTime()<deadline)Thread.sleep(10);
        check(test.getAsBoolean(),"provider results ready within bounded test timeout");
    }
    private static JSONObject lyric(String text){return new JSONObject().put("lyric",text);}
    private static final String ORIGINAL="[00:01.00]こんにちは\n[00:03.00]世界です\n[00:05.00]さようなら";
    private static final String WRONG="[00:01.00]別の歌です\n[00:03.00]まったく違う\n[00:05.00]無関係";
    private static final String TRANSLATED="[00:01.00]你好\n[00:03.00]这是世界\n[00:05.00]再见";
    private static final String PRONOUNCED="[00:01.00]konnichiwa\n[00:03.00]sekai desu\n[00:05.00]sayounara";
    private static JSONObject fake(String url,JSONObject body){
        if(url.contains("163.com/api/search/")){
            JSONObject artist=new JSONObject().put("name","Synthetic Artist");
            JSONObject song=new JSONObject().put("id",100001).put("name","Synthetic Song").put("duration",256000)
                .put("album",new JSONObject().put("name","Synthetic Album")).put("artists",new JSONArray().put(artist));
            JSONObject alternate=new JSONObject().put("id",100002).put("name","異なるタイトル")
                .put("duration",254000).put("album",new JSONObject().put("name","Translation Album"))
                .put("artists",new JSONArray().put(new JSONObject().put("name","不同語言的演唱者")));
            return new JSONObject().put("code",200).put("result",new JSONObject().put("songs",
                new JSONArray().put(song).put(alternate)));
        }
        if(url.contains("163.com/api/song/lyric?"))
            return new JSONObject().put("code",200).put("lrc",
                    lyric(url.contains("id=100002")?ORIGINAL:WRONG))
                .put("tlyric",lyric(TRANSLATED)).put("romalrc",lyric(PRONOUNCED));
        if(url.contains("c.y.qq.com/soso/")){
            JSONObject song=new JSONObject().put("songmid","001QQQTEST00000").put("songname","Synthetic Song").put("interval",256)
                .put("albumname","Synthetic Album").put("singer",new JSONArray().put(new JSONObject().put("name","Synthetic Artist")));
            JSONObject alternate=new JSONObject().put("songmid","002QQQLowCandidate1").put("songname","Synthetic Song (Live Version)")
                .put("interval",254).put("albumname","Live Album")
                .put("singer",new JSONArray().put(new JSONObject().put("name","Alternative Performer")));
            return new JSONObject().put("code",0).put("data",new JSONObject().put("song",
                new JSONObject().put("list",new JSONArray().put(song).put(alternate))));
        }
        if(url.contains("u.y.qq.com/cgi-bin/musicu.fcg"))
            return new JSONObject().put("req_1",new JSONObject().put("code",0)
                .put("data",new JSONObject().put("lyric",WRONG).put("trans",TRANSLATED).put("roma",PRONOUNCED)));
        throw new IllegalArgumentException("Unexpected endpoint");
    }
    static String wordTimedApple(){
        return "<?xml version=\"1.0\"?><tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\""+
            ContentLanguageExternalLyricsDocument.ITUNES+"\" xml:lang=\"ja\"><head></head><body><div>"+
            "<p itunes:key=\"A1\" begin=\"1s\" end=\"2.8s\"><span begin=\"1s\" end=\"1.8s\">こ</span><span begin=\"1.8s\" end=\"2.8s\">んにちは</span></p>"+
            "<p itunes:key=\"A2\" begin=\"3s\" end=\"4.8s\"><span begin=\"3s\" end=\"3.8s\">世界</span><span begin=\"3.8s\" end=\"4.8s\">です</span></p>"+
            "<p itunes:key=\"A3\" begin=\"5s\" end=\"6.8s\"><span begin=\"5s\" end=\"5.8s\">さよう</span><span begin=\"5.8s\" end=\"6.8s\">なら</span></p>"+
            "</div></body></tt>";
    }
    private static void automaticWordFallback(File root)throws Exception{
        ContentLanguageExternalLyrics.invalidateAccount();
        ContentLanguageExternalLyrics.ready(new File(root,"word-fallback"),ContentLanguageCache.digest("word-evidence-account"));
        ContentLanguageExternalLyricsProvider.transport=(url,body)->{
            if(url.contains("api/song/lyric?"))
                return new JSONObject().put("code",200).put("lrc",lyric(ORIGINAL))
                    .put("tlyric",lyric(TRANSLATED)).put("romalrc",lyric(PRONOUNCED));
            if(url.contains("u.y.qq.com/cgi-bin/musicu.fcg"))
                return new JSONObject().put("req_1",new JSONObject().put("code",0).put("data",
                    new JSONObject().put("lyric","[1000,1800]こ(1000,800)んにちは(1800,1000)\n"+
                        "[3000,1800]世界(3000,800)です(3800,1000)\n[5000,1800]さよう(5000,800)なら(5800,1000)")
                    .put("trans",TRANSLATED).put("roma","[1000,1800]ko(1000,800)nnichiwa(1800,1000)\n"+
                        "[3000,1800]sekai(3000,800)desu(3800,1000)\n[5000,1800]sayou(5000,800)nara(5800,1000)")));
            JSONObject reply=fake(url,body);
            if(url.contains("c.y.qq.com/soso/"))
                reply.optJSONObject("data").optJSONObject("song").optJSONArray("list").getJSONObject(0)
                    .put("albumname","Different Album").put("interval",245);
            return reply;
        };
        ContentLanguageCache.Item song=new ContentLanguageCache.Item("catalog:songs:904","904","us",false,false,
            "Synthetic Song","Synthetic Artist","Synthetic Album");
        ContentLanguageExternalLyrics.observe(song,256,()->{});
        until(()->ContentLanguageExternalLyrics.options(song,false).size()==4
            &&ContentLanguageExternalLyrics.options(song,false).stream().allMatch(o->o.ready));
        java.util.List<ContentLanguageExternalLyrics.Option> candidates=ContentLanguageExternalLyrics.options(song,false);
        check(candidates.get(0).provider.equals("netease"),"the LRC-only candidate wins metadata ranking before alignment");
        ContentLanguageExternalLyrics.Projection automatic=ContentLanguageExternalLyrics.project(
            song,wordTimedApple(),"zh-Hans","ja",false,false);
        check(automatic.pronunciationSource.equals("qq:001QQQTEST00000"),
            "AUTO retries a lower-ranked real QRC candidate when the leading full-line roma cannot map to native words");
        check(automatic.translationSource.startsWith("netease:"),
            "choosing a safer pronunciation source leaves the translation source independent");
        ContentLanguageExternalLyrics.select(song,false,"netease:100001");
        ContentLanguageExternalLyrics.Projection manual=ContentLanguageExternalLyrics.project(
            song,wordTimedApple(),"zh-Hans","ja",false,false);
        check(manual.pronunciationSource.isEmpty()&&!manual.translationSource.isEmpty(),
            "an unsafe manual line-roma choice remains unapplied instead of silently borrowing QQ");
    }
    private static ThreadPoolExecutor worker(String field)throws Exception{
        java.lang.reflect.Field value=ContentLanguageExternalLyrics.class.getDeclaredField(field);
        value.setAccessible(true);return (ThreadPoolExecutor)value.get(null);
    }
    private static void drainWorker(String field)throws Exception{
        worker(field).submit(()->{}).get(4,TimeUnit.SECONDS);
    }
    private static ContentLanguageCache.Item song(String id){
        return new ContentLanguageCache.Item("catalog:songs:"+id,id,"us",false,false,
            "Synthetic Song","Synthetic Artist","Synthetic Album");
    }
    private static String lineApple(){
        return "<?xml version=\"1.0\"?><tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\""+
            ContentLanguageExternalLyricsDocument.ITUNES+"\" xml:lang=\"ja\"><head/><body><div>"+
            "<p itunes:key=\"A1\" begin=\"1s\" end=\"2.8s\">こんにちは</p>"+
            "<p itunes:key=\"A2\" begin=\"3s\" end=\"4.8s\">世界です</p>"+
            "<p itunes:key=\"A3\" begin=\"5s\" end=\"6.8s\">さようなら</p></div></body></tt>";
    }
    private static JSONObject goodLyrics(){
        return new JSONObject().put("code",200).put("lrc",lyric(ORIGINAL))
            .put("tlyric",lyric(TRANSLATED)).put("romalrc",lyric(PRONOUNCED));
    }
    private static void requestLifecycle(File root)throws Exception{
        ContentLanguageExternalLyrics.invalidateAccount();
        File folder=new File(root,"request-lifecycle");
        String account=ContentLanguageCache.digest("request-lifecycle-account");
        ContentLanguageExternalLyrics.ready(folder,account);
        ContentLanguageExternalLyricsProvider.transport=ContentLanguageExternalLyricsProviderTests::fake;
        ContentLanguageCache.Item item=song("905");
        AtomicInteger updates=new AtomicInteger();
        ContentLanguageExternalLyrics.observe(item,256,updates::incrementAndGet);
        until(()->ContentLanguageExternalLyrics.options(item,true).size()==4
            &&ContentLanguageExternalLyrics.options(item,true).stream().allMatch(o->o.ready)
            &&!ContentLanguageExternalLyrics.searching(item));
        String source="netease:100002";
        ContentLanguageExternalLyrics.select(item,true,source);
        ContentLanguageExternalLyrics.RequestState selected=ContentLanguageExternalLyrics.requestState(item,true);
        check(selected.requestId>0&&selected.requestedKey.equals(source)&&selected.phase.equals("APPLYING"),
            "a warm explicit click immediately exposes applying intent without claiming native success");
        check(ContentLanguageExternalLyrics.displayOptions(item,true,"apple",true).stream()
                .filter(o->o.applied).allMatch(o->o.apple),
            "a selected and downloaded source cannot replace the actual Apple checkmark before native confirmation");
        ContentLanguageExternalLyrics.Projection first=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",false,false);
        check(first.translationRequest!=null&&first.translationRequest.sourceKey.equals(source)
                &&ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLYING"),
            "successful TTML projection yields a request receipt, not applied status");
        ContentLanguageExternalLyrics.Projection second=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",false,false);
        ContentLanguageExternalLyrics.nativeResult(first.translationRequest,false,"NATIVE_PARSE_REJECTED");
        check(ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLYING"),
            "an older parse attempt cannot fail a newer pending projection for the same click");
        int beforeNative=updates.get();
        ContentLanguageExternalLyrics.nativeResult(second.translationRequest,true,"");
        check(ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLIED"),
            "only the current identity-bound native receipt completes the source request");
        ContentLanguageExternalLyrics.nativeResult(first.translationRequest,false,"NATIVE_CONTENT_CHANGED");
        check(ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLIED"),
            "a late parse failure cannot undo an accepted request");
        check(updates.get()==beforeNative,"native status feedback does not recursively request a reparse");

        ContentLanguageExternalLyrics.select(item,false,source);
        long pronunciationId=ContentLanguageExternalLyrics.requestState(item,false).requestId;
        ContentLanguageExternalLyrics.Projection unsafe=ContentLanguageExternalLyrics.project(item,wordTimedApple(),"zh-Hans","ja",false,false);
        check(ContentLanguageExternalLyrics.requestState(item,false).phase.equals("FAILED")
                &&ContentLanguageExternalLyrics.requestState(item,false).reasonCode.equals("ALIGNMENT_REJECTED"),
            "unsafe line-level romanization reports explicit alignment failure instead of silently returning to Apple");
        check(unsafe.pronunciationSource.isEmpty()&&!unsafe.translationSource.isEmpty(),
            "pronunciation refusal does not discard a separately aligned translation");
        ContentLanguageExternalLyrics.nativeResult(unsafe.pronunciationRequest,false,"NATIVE_PARSE_REJECTED");
        check(ContentLanguageExternalLyrics.requestState(item,false).reasonCode.equals("ALIGNMENT_REJECTED"),
            "a later parser fallback preserves the more precise alignment failure");
        ContentLanguageExternalLyrics.select(item,false,source);
        check(ContentLanguageExternalLyrics.requestState(item,false).requestId>pronunciationId,
            "retrying the same candidate creates a new request generation");
        ContentLanguageExternalLyrics.Projection retried=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",false,false);
        ContentLanguageExternalLyrics.nativeResult(unsafe.pronunciationRequest,true,"");
        check(ContentLanguageExternalLyrics.requestState(item,false).phase.equals("APPLYING"),
            "late success from the previous failed click cannot complete the retry");
        ContentLanguageExternalLyrics.nativeResult(retried.pronunciationRequest,true,"");
        check(ContentLanguageExternalLyrics.requestState(item,false).phase.equals("APPLIED"),
            "the retried request can complete from its own current native receipt");
        check(ContentLanguageExternalLyrics.selected(item,true).equals(source),
            "independent pronunciation retries preserve the translation preference");
        ContentLanguageCache.Item renamed=new ContentLanguageCache.Item("library:91",item.catalogId,"jp",true,false,
            "Updated title","Updated artist","Updated album");
        check(ContentLanguageExternalLyrics.selected(renamed,true).equals(source)
                &&ContentLanguageExternalLyrics.requestState(renamed,false).phase.equals("APPLIED"),
            "labels, storefront and library aliases do not change the source selection for the same catalog song");

        ContentLanguageExternalLyrics.select(item,true,"qq:001QQQTEST00000");
        ContentLanguageExternalLyrics.Projection mismatch=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",false,false);
        check(mismatch.translationSource.isEmpty()
                &&ContentLanguageExternalLyrics.requestState(item,true).reasonCode.equals("ALIGNMENT_REJECTED"),
            "unrelated manual lyrics fail line alignment without borrowing another provider or claiming the song changed");
        check(ContentLanguageExternalLyrics.selected(item,true).equals("qq:001QQQTEST00000"),
            "application failure never rewrites the saved provider preference");

        ContentLanguageExternalLyrics.select(item,true,ContentLanguageExternalLyrics.AUTO);
        int beforeToggle=updates.get();
        ContentLanguageExternalLyrics.RequestState automatic=ContentLanguageExternalLyrics.requestCurrent(item,true);
        ContentLanguageExternalLyrics.RequestState joined=ContentLanguageExternalLyrics.requestCurrent(item,true);
        check(automatic.requestId==joined.requestId&&updates.get()==beforeToggle+1,
            "a fresh toggle requests one cached-material rebind while joining it does not repeatedly reload");
        check(automatic.phase.equals("FETCHING")
                &&ContentLanguageExternalLyrics.selected(item,true).equals(ContentLanguageExternalLyrics.AUTO),
            "opening a native toggle starts AUTO feedback without changing the stored matching policy");
        ContentLanguageExternalLyrics.Projection official=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",true,false);
        check(official.translationRequest!=null&&official.translationRequest.sourceKey.equals("apple")
                &&ContentLanguageExternalLyrics.requestState(item,true).requestedKey.equals("apple"),
            "AUTO feedback resolves to verified official material without inventing an AUTO source row");
        ContentLanguageExternalLyrics.nativeResult(official.translationRequest,true,"");
        check(ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLIED")
                &&ContentLanguageExternalLyrics.selected(item,true).equals(ContentLanguageExternalLyrics.AUTO),
            "actual Apple acceptance completes AUTO feedback while retaining AUTO as internal policy");

        ContentLanguageExternalLyrics.select(item,true,source);
        ContentLanguageExternalLyrics.RequestTicket oldSong=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",false,false).translationRequest;
        ContentLanguageExternalLyrics.RequestState otherSong=ContentLanguageExternalLyrics.requestCurrent(song("906"),true);
        ContentLanguageExternalLyrics.nativeResult(oldSong,true,"");
        check(ContentLanguageExternalLyrics.requestState(song("906"),true).requestId==otherSong.requestId
                &&!ContentLanguageExternalLyrics.requestState(song("906"),true).phase.equals("APPLIED"),
            "a source completion for another catalog song cannot complete the new song's request");
        ContentLanguageExternalLyrics.ready(folder,ContentLanguageCache.digest("request-other-account"));
        ContentLanguageExternalLyrics.RequestState otherAccount=ContentLanguageExternalLyrics.requestCurrent(item,true);
        ContentLanguageExternalLyrics.nativeResult(oldSong,true,"");
        check(ContentLanguageExternalLyrics.requestState(item,true).requestId==otherAccount.requestId
                &&!ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLIED"),
            "withdrawn account tickets cannot complete a same-title same-catalog request in another account");

        ContentLanguageExternalLyrics.invalidateAccount();
        ContentLanguageExternalLyrics.ready(new File(root,"request-timeouts"),account);
        ContentLanguageExternalLyricsProvider.transport=ContentLanguageExternalLyricsProviderTests::fake;
        ContentLanguageExternalLyrics.observe(item,256,()->{});
        until(()->ContentLanguageExternalLyrics.options(item,true).size()==4
            &&ContentLanguageExternalLyrics.options(item,true).stream().allMatch(o->o.ready));
        java.util.function.LongSupplier clock=ContentLanguageExternalLyrics.requestClock;
        java.util.concurrent.atomic.AtomicLong now=new java.util.concurrent.atomic.AtomicLong(System.nanoTime());
        ContentLanguageExternalLyrics.requestClock=now::get;
        try{
            ContentLanguageExternalLyrics.select(item,true,source);
            ContentLanguageExternalLyrics.RequestTicket expires=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",false,false).translationRequest;
            now.addAndGet(TimeUnit.SECONDS.toNanos(31));
            check(ContentLanguageExternalLyrics.requestState(item,true).reasonCode.equals("APPLY_TIMEOUT"),
                "a missing native acknowledgment produces bounded visible application timeout");
            ContentLanguageExternalLyrics.nativeResult(expires,true,"");
            check(ContentLanguageExternalLyrics.requestState(item,true).phase.equals("FAILED"),
                "a timed-out request cannot silently change to success from a late callback");
            long expiredId=ContentLanguageExternalLyrics.requestState(item,true).requestId;
            ContentLanguageExternalLyrics.select(item,true,source);
            check(ContentLanguageExternalLyrics.requestState(item,true).requestId>expiredId
                    &&ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLYING"),
                "timeout is explicitly retryable with a fresh request and deadline");
            ContentLanguageExternalLyrics.select(item,true,ContentLanguageExternalLyrics.AUTO);
            ContentLanguageExternalLyrics.requestCurrent(item,true);
            now.addAndGet(TimeUnit.SECONDS.toNanos(46));
            check(ContentLanguageExternalLyrics.requestState(item,true).reasonCode.equals("FETCH_TIMEOUT"),
                "AUTO discovery feedback cannot leave an infinite loading indicator");
        }finally{ContentLanguageExternalLyrics.requestClock=clock;}

        CountDownLatch eventBlocked=new CountDownLatch(1),releaseEvent=new CountDownLatch(1);
        worker("events").execute(()->{eventBlocked.countDown();try{releaseEvent.await(4,TimeUnit.SECONDS);}catch(InterruptedException ignored){}});
        check(eventBlocked.await(2,TimeUnit.SECONDS),"request event delivery fixture is deliberately paused");
        AtomicInteger survivor=new AtomicInteger();java.util.concurrent.atomic.AtomicLong expected=new java.util.concurrent.atomic.AtomicLong();
        Runnable cancelFirst=ContentLanguageExternalLyrics.observeRequest(item,true,state->{});
        Runnable cancelSecond=ContentLanguageExternalLyrics.observeRequest(item,true,state->{
            if(state.requestId==expected.get())survivor.incrementAndGet();
        });
        try{
            ContentLanguageExternalLyrics.select(item,true,source);
            expected.set(ContentLanguageExternalLyrics.requestState(item,true).requestId);
            cancelFirst.run();releaseEvent.countDown();
            until(()->survivor.get()>0);
            check(survivor.get()>0,"cancelling an earlier observer cannot swallow a later active observer's pending event");
        }finally{releaseEvent.countDown();cancelFirst.run();cancelSecond.run();}
        drainWorker("storage");
        asynchronousCacheSelection(root,account,item,source);
    }
    private static void asynchronousCacheSelection(File root,String account,ContentLanguageCache.Item item,String source)throws Exception{
        File folder=new File(root,"request-timeouts");
        ContentLanguageExternalLyrics.select(item,true,"apple");
        drainWorker("storage");
        File[] files=new File(new File(folder,"external-lyrics"),account).listFiles((dir,name)->name.endsWith(".json"));
        check(files!=null&&files.length==1,"a persisted cache record exists before the slow-storage selection regression");
        CountDownLatch cacheBlocked=new CountDownLatch(1),releaseCache=new CountDownLatch(1);
        worker("storage").execute(()->{cacheBlocked.countDown();try{releaseCache.await(5,TimeUnit.SECONDS);}catch(InterruptedException ignored){}});
        check(cacheBlocked.await(2,TimeUnit.SECONDS),"cache worker is deliberately paused before the user clicks");
        byte[] before=java.nio.file.Files.readAllBytes(files[0].toPath());
        try{
            ContentLanguageExternalLyrics.select(item,true,source);
            check(ContentLanguageExternalLyrics.selected(item,true).equals(source)
                    &&ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLYING"),
                "a source click publishes its new request even while the disk worker is blocked");
            check(Arrays.equals(before,java.nio.file.Files.readAllBytes(files[0].toPath())),
                "select does not perform a synchronous disk write while asynchronous persistence is blocked");
        }finally{releaseCache.countDown();}
        drainWorker("storage");
        JSONObject persisted=new JSONObject(new String(java.nio.file.Files.readAllBytes(files[0].toPath()),java.nio.charset.StandardCharsets.UTF_8));
        check(persisted.optString("translation","").equals(source),"the asynchronously written preference is the latest click");

        ContentLanguageExternalLyrics.invalidateAccount();ContentLanguageExternalLyrics.ready(folder,account);
        CountDownLatch loadBlocked=new CountDownLatch(1),releaseLoad=new CountDownLatch(1);
        worker("storage").execute(()->{loadBlocked.countDown();try{releaseLoad.await(5,TimeUnit.SECONDS);}catch(InterruptedException ignored){}});
        check(loadBlocked.await(2,TimeUnit.SECONDS),"cold cache loading is deliberately paused during the initial native toggle");
        ContentLanguageExternalLyrics.RequestState early=ContentLanguageExternalLyrics.requestCurrent(item,true);
        try{
            check(early.phase.equals("FETCHING"),"an early native toggle has progress before stored choices have loaded");
        }finally{releaseLoad.countDown();}
        until(()->ContentLanguageExternalLyrics.selected(item,true).equals(source)
            &&ContentLanguageExternalLyrics.options(item,true).stream().anyMatch(o->o.key.equals(source)&&o.ready));
        ContentLanguageExternalLyrics.RequestState restored=ContentLanguageExternalLyrics.requestState(item,true);
        check(restored.requestId==early.requestId&&restored.requestedKey.equals(source)&&restored.phase.equals("APPLYING"),
            "loading a saved manual preference resolves the existing toggle request without losing its generation");
    }
    private static JSONObject manyCandidates(String provider){
        JSONArray songs=new JSONArray();
        for(int i=1;i<=6;i++){
            JSONObject song=provider.equals("netease")
                ?new JSONObject().put("id",110000+i).put("name","Synthetic Song").put("duration",256000)
                    .put("album",new JSONObject().put("name","Synthetic Album"))
                    .put("artists",new JSONArray().put(new JSONObject().put("name","Synthetic Artist")))
                :new JSONObject().put("songmid","SYNTHETICQQ000"+i).put("songname","Synthetic Song").put("interval",256)
                    .put("albumname","Synthetic Album").put("singer",new JSONArray().put(new JSONObject().put("name","Synthetic Artist")));
            songs.put(song);
        }
        return provider.equals("netease")
            ?new JSONObject().put("code",200).put("result",new JSONObject().put("songs",songs))
            :new JSONObject().put("code",0).put("data",new JSONObject().put("song",new JSONObject().put("list",songs)));
    }
    private static void interactiveFetchPriority(File root)throws Exception{
        ContentLanguageExternalLyrics.invalidateAccount();
        ContentLanguageExternalLyrics.ready(new File(root,"interactive-priority"),ContentLanguageCache.digest("priority-account"));
        ContentLanguageCache.Item item=song("907");
        CountDownLatch firstBoth=new CountDownLatch(2),secondBoth=new CountDownLatch(2),
            releaseSearch=new CountDownLatch(1),backgroundBoth=new CountDownLatch(2),releaseBackground=new CountDownLatch(1),
            selectedStarted=new CountDownLatch(1),releaseSelected=new CountDownLatch(1);
        Map<String,AtomicInteger> searches=new ConcurrentHashMap<>();
        AtomicInteger selectedCalls=new AtomicInteger(),retryCalls=new AtomicInteger();
        Set<String> backgroundProviders=ConcurrentHashMap.newKeySet();
        CountDownLatch retryStarted=new CountDownLatch(1),releaseRetry=new CountDownLatch(1);
        ContentLanguageExternalLyricsProvider.transport=(url,body)->{
            if(url.contains("api/search/")||url.contains("client_search_cp")){
                String provider=url.contains("163.com")?"netease":"qq";
                int number=searches.computeIfAbsent(provider,k->new AtomicInteger()).incrementAndGet();
                if(number==1){firstBoth.countDown();if(!firstBoth.await(8,TimeUnit.SECONDS))throw new AssertionError("providers did not overlap");}
                if(number==2){secondBoth.countDown();if(!releaseSearch.await(12,TimeUnit.SECONDS))throw new AssertionError("search fixture timed out");}
                return manyCandidates(provider);
            }
            if(url.contains("id=110006&")){
                if(retryCalls.incrementAndGet()==1)throw new java.io.IOException("synthetic unavailable provider");
                retryStarted.countDown();
                if(!releaseRetry.await(8,TimeUnit.SECONDS))throw new AssertionError("retry fixture timed out");
                return goodLyrics();
            }
            if(url.contains("id=110005&")){
                selectedCalls.incrementAndGet();selectedStarted.countDown();
                if(!releaseSelected.await(10,TimeUnit.SECONDS))throw new AssertionError("selected fixture timed out");
                return goodLyrics();
            }
            backgroundProviders.add(url.contains("163.com")?"netease":"qq");backgroundBoth.countDown();
            if(!releaseBackground.await(12,TimeUnit.SECONDS))throw new AssertionError("prefetch fixture timed out");
            return url.contains("163.com")?goodLyrics():
                new JSONObject().put("req_1",new JSONObject().put("code",0).put("data",
                    new JSONObject().put("lyric",ORIGINAL).put("trans",TRANSLATED).put("roma",PRONOUNCED)));
        };
        try{
            ContentLanguageExternalLyrics.observe(item,256,()->{});
            until(()->ContentLanguageExternalLyrics.options(item,true).size()==12);
            check(secondBoth.await(2,TimeUnit.SECONDS)&&backgroundBoth.await(2,TimeUnit.SECONDS)
                    &&backgroundProviders.size()==2,
                "both alternate search pages and one speculative download per provider are deliberately blocked");
            check(ContentLanguageExternalLyrics.options(item,true).stream().anyMatch(o->o.key.equals("netease:110005")),
                "first-page candidates are visible before the slow alternate search finishes");
            ContentLanguageExternalLyrics.select(item,true,"netease:110005");
            check(ContentLanguageExternalLyrics.requestState(item,true).phase.equals("FETCHING"),
                "an undownloaded explicit source immediately exposes downloading progress");
            ContentLanguageExternalLyrics.Projection waiting=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",true,false);
            check(waiting.translationSource.isEmpty()
                    &&ContentLanguageExternalLyrics.requestState(item,true).phase.equals("FETCHING"),
                "pending manual selection preserves native material and does not masquerade as an applied alternate source");
            check(selectedStarted.await(2,TimeUnit.SECONDS),
                "an explicit download begins while all search and speculative workers remain blocked");
            ContentLanguageExternalLyrics.select(item,false,"netease:110005");
            check(selectedCalls.get()==1,"translation and pronunciation clicks share a single in-flight material download");
            releaseSelected.countDown();
            until(()->ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLYING")
                &&ContentLanguageExternalLyrics.requestState(item,false).phase.equals("APPLYING"));
            check(selectedCalls.get()==1&&releaseSearch.getCount()==1&&releaseBackground.getCount()==1,
                "both selected axes become ready without waiting for unrelated providers or remaining candidates");
            ContentLanguageExternalLyrics.Projection ready=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",false,false);
            check(ready.translationSource.equals("netease:110005")&&ready.pronunciationSource.equals("netease:110005")
                    &&ready.translationRequest!=null&&ready.pronunciationRequest!=null,
                "a single priority response supplies independent translation and pronunciation application receipts");
        }finally{
            releaseSelected.countDown();releaseBackground.countDown();releaseSearch.countDown();
        }
        until(()->!ContentLanguageExternalLyrics.searching(item)
            &&ContentLanguageExternalLyrics.options(item,true).stream().filter(o->o.ready).count()>=9);
        ContentLanguageExternalLyrics.select(item,true,"netease:110006");
        until(()->ContentLanguageExternalLyrics.requestState(item,true).phase.equals("FAILED"));
        check(ContentLanguageExternalLyrics.requestState(item,true).reasonCode.equals("FETCH_FAILED"),
            "an explicit download exception produces a visible failure instead of silently returning");
        long failedRequest=ContentLanguageExternalLyrics.requestState(item,true).requestId;
        ContentLanguageExternalLyrics.select(item,true,"netease:110006");
        check(retryStarted.await(2,TimeUnit.SECONDS)
                &&ContentLanguageExternalLyrics.requestState(item,true).requestId>failedRequest,
            "retrying a network failure starts a fresh material request");
        try{
            ContentLanguageExternalLyrics.select(item,true,"netease:110005");
            long newest=ContentLanguageExternalLyrics.requestState(item,true).requestId;
            releaseRetry.countDown();
            until(()->ContentLanguageExternalLyrics.options(item,true).stream().anyMatch(o->o.key.equals("netease:110006")&&o.ready));
            check(ContentLanguageExternalLyrics.requestState(item,true).requestId==newest
                    &&ContentLanguageExternalLyrics.requestState(item,true).requestedKey.equals("netease:110005")
                    &&ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLYING"),
                "a late download for an older click cannot replace the new source request or its progress");
        }finally{releaseRetry.countDown();}
        int fetched=selectedCalls.get();
        ContentLanguageExternalLyrics.refresh(item);
        until(()->!ContentLanguageExternalLyrics.searching(item));
        check(selectedCalls.get()==fetched&&ContentLanguageExternalLyrics.options(item,true).stream()
                .anyMatch(o->o.key.equals("netease:110005")&&o.ready),
            "refreshing search metadata preserves downloaded selected material without duplicate fetches");
        drainWorker("storage");
    }
    private static void partialFetchPublication()throws Exception{
        ContentLanguageExternalLyricsProvider.Candidate candidate=new ContentLanguageExternalLyricsProvider.Candidate(
            "netease","120001","Synthetic Song","Synthetic Artist","Synthetic Album",256,100);
        ContentLanguageExternalLyricsProvider.transport=(url,body)->new JSONObject().put("code",200)
            .put("lrc",lyric("[00:01.00]only one original line")).put("tlyric",lyric(TRANSLATED)).put("romalrc",lyric(PRONOUNCED));
        boolean failed=false;
        try{ContentLanguageExternalLyricsProvider.fetch(candidate);}catch(java.io.IOException expected){failed=true;}
        check(failed&&!candidate.fetched&&!candidate.available(true)&&candidate.original.isEmpty()
                &&candidate.translation.isEmpty()&&candidate.pronunciation.isEmpty(),
            "a rejected partial response publishes neither track availability nor half-filled lyric fields");
        ContentLanguageExternalLyricsProvider.transport=(url,body)->goodLyrics();
        ContentLanguageExternalLyricsProvider.fetch(candidate);
        check(candidate.fetched&&candidate.available(true)&&candidate.available(false),
            "a failed material download can be retried successfully without partial data poisoning the cache");
        AtomicInteger searchCalls=new AtomicInteger();
        ContentLanguageExternalLyricsProvider.transport=(url,body)->{
            if(searchCalls.incrementAndGet()==1)throw new java.io.IOException("synthetic first search failure");
            return fake(url,body);
        };
        java.util.List<ContentLanguageExternalLyricsProvider.Candidate> found=ContentLanguageExternalLyricsProvider.search(
            "netease",song("908"),256);
        check(searchCalls.get()==2&&found.size()==2,
            "the pure-title lookup still runs when the artist-qualified search fails");
    }
    private static void localizedQueriesAndPreciseFailures()throws Exception{
        ContentLanguageExternalLyricsProvider.Transport previous=ContentLanguageExternalLyricsProvider.transport;
        String[] displayBefore=ContentLanguageRuntime.displayOverride;
        try{
            ContentLanguageCache.Item raw=new ContentLanguageCache.Item("catalog:songs:808","808","us",false,false,
                "Account Region Title","Account Region Artist","Account Region Album");
            ContentLanguageRuntime.displayOverride=new String[]{"中文歌名","中文歌手","中文专辑"};
            ContentLanguageCache.Item display=ContentLanguageExternalLyrics.searchLabels(raw);
            check(display.originalTitle.equals("中文歌名")&&display.originalArtist.equals("中文歌手")
                    &&display.catalogId.equals(raw.catalogId)&&raw.originalTitle.equals("Account Region Title"),
                "search uses verified translated labels without modifying stable identity or original metadata");
            List<String> queries=new ArrayList<>();
            ContentLanguageExternalLyricsProvider.transport=(url,body)->{
                queries.add(java.net.URLDecoder.decode(url,"UTF-8"));return fake(url,body);
            };
            ContentLanguageExternalLyricsProvider.search("netease",display,256,page->{});
            check(queries.size()==2&&queries.get(0).contains("中文歌名 中文歌手")
                    &&queries.get(1).endsWith("中文歌名")&&queries.stream().noneMatch(q->q.contains("Account Region")),
                "both first and alternate source queries use the translated title, not the account-region spelling");
            ContentLanguageRuntime.displayOverride=null;
            check(ContentLanguageExternalLyrics.searchLabels(raw).originalTitle.equals(raw.originalTitle),
                "unavailable translated metadata falls back to original labels without inventing a title");
            ContentLanguageExternalLyricsProvider.Candidate noLyric=new ContentLanguageExternalLyricsProvider.Candidate(
                "netease","111","Song","Artist","Album",200,90);
            ContentLanguageExternalLyricsProvider.transport=(url,body)->new JSONObject().put("code",200).put("nolyric",true);
            try{ContentLanguageExternalLyricsProvider.fetch(noLyric);throw new AssertionError("missing lyrics accepted");}
            catch(Exception failure){check(ContentLanguageExternalLyricsProvider.failureCode(failure).equals("SOURCE_NO_LYRICS"),
                "a successful endpoint reporting no lyrics is not mislabeled as a network download failure");}
            ContentLanguageExternalLyricsProvider.transport=(url,body)->new JSONObject().put("code",200)
                .put("lrc",lyric("untimed sample"));
            try{ContentLanguageExternalLyricsProvider.fetch(noLyric);throw new AssertionError("untimed lyrics accepted");}
            catch(Exception failure){check(ContentLanguageExternalLyricsProvider.failureCode(failure).equals("SOURCE_UNSYNCED"),
                "unsynchronized original content has its own non-network failure reason");}
            ContentLanguageExternalLyricsProvider.Candidate qq=new ContentLanguageExternalLyricsProvider.Candidate(
                "qq","001NUMERICID000","Song","Artist","Album",200,90);qq.songId=73001;
            ContentLanguageExternalLyricsProvider.transport=(url,body)->{
                check(body.optJSONObject("req_1").optJSONObject("param").optLong("songID",0)==73001,
                    "QQ numeric song ID is retained instead of always sending zero");
                return new JSONObject().put("req_1",new JSONObject().put("code",0).put("data",
                    new JSONObject().put("lyric",ORIGINAL).put("trans",TRANSLATED).put("roma","unsupported-encoded-content")));
            };
            ContentLanguageExternalLyricsProvider.fetch(qq);
            check(qq.available(true)&&!qq.available(false)&&qq.unavailableReason(false).equals("SOURCE_DECODE_FAILED"),
                "an invalid optional pronunciation format does not discard a valid translation");
            check(ContentLanguageExternalLyricsProvider.decodeQQ(java.util.Base64.getEncoder().encodeToString(
                    ORIGINAL.getBytes(java.nio.charset.StandardCharsets.UTF_8))).equals(ORIGINAL),
                "QQ base64 synchronized text is decoded in addition to encrypted QRC");
            check(ContentLanguageExternalLyricsProvider.failureCode(new java.net.SocketTimeoutException()).equals("NETWORK_TIMEOUT")
                    &&ContentLanguageExternalLyricsProvider.failureCode(new java.net.UnknownHostException()).equals("NETWORK_UNAVAILABLE"),
                "transport failures remain distinct from missing or unsupported song material");
        }finally{ContentLanguageExternalLyricsProvider.transport=previous;ContentLanguageRuntime.displayOverride=displayBefore;}
    }

    private static void preferredSearchAndManualAlignment(File root)throws Exception{
        ContentLanguageExternalLyricsProvider.Transport previous=ContentLanguageExternalLyricsProvider.transport;
        List<String> queries=Collections.synchronizedList(new ArrayList<>());
        StringBuilder unkeyed=new StringBuilder(),extra=new StringBuilder();
        for(int i=10;i<24;i++){
            unkeyed.append("<p>yyyyyyyy").append(i).append("</p>");
            extra.append("\n[00:").append(i).append(".00]xxxxxxxx").append(i);
        }
        String apple=lineApple().replace("</div>",unkeyed+"</div>"), providerLyrics=ORIGINAL+extra;
        check(ContentLanguageExternalLyricsDocument.originalSimilarity(apple,providerLyrics)<30,
            "setup creates low whole-document similarity despite fully aligned timed keys");
        try{
            ContentLanguageExternalLyrics.ready(new File(root,"preferred-search"),ContentLanguageCache.digest("preferred-search"));
            ContentLanguage700Metadata.available=true;
            ContentLanguageExternalLyricsProvider.transport=(url,body)->{
                if(url.contains("/api/search/")||url.contains("/soso/"))queries.add(java.net.URLDecoder.decode(url,"UTF-8"));
                if(url.contains("/api/song/lyric?")&&url.contains("id=100002"))
                    return new JSONObject().put("code",200).put("lrc",lyric(providerLyrics))
                        .put("tlyric",lyric(TRANSLATED)).put("romalrc",lyric(PRONOUNCED));
                return fake(url,body);
            };
            ContentLanguageCache.Item item=new ContentLanguageCache.Item("catalog:songs:913","913","us",false,false,
                "Old Song Name","Old Artist Name","Old Album Name");
            ContentLanguageExternalLyrics.observe(item,256,()->{});
            until(()->ContentLanguage700Metadata.onReady!=null);
            check(ContentLanguageExternalLyrics.searching(item)&&queries.isEmpty(),
                "7.0 provider searches wait for the preferred names to resolve");
            ContentLanguage700Metadata.names=new String[]{"本地化歌曲","本地化歌手","本地化专辑"};
            ContentLanguage700Metadata.onReady.run();
            until(()->!ContentLanguageExternalLyrics.searching(item)&&ContentLanguageExternalLyrics.options(item,true).stream()
                .anyMatch(o->o.key.equals("netease:100002")&&o.ready));
            check(queries.size()==4&&queries.stream().allMatch(q->q.contains("本地化歌曲")&&!q.contains("Old Song"))
                    &&queries.stream().filter(q->q.contains("本地化歌曲 本地化歌手")).count()==2,
                "both providers use the resolved title and credit for both query variants");
            ContentLanguageExternalLyrics.select(item,true,"netease:100002");
            ContentLanguageExternalLyrics.select(item,false,"netease:100002");
            ContentLanguageExternalLyrics.Projection projected=ContentLanguageExternalLyrics.project(item,apple,"zh-Hans","ja",false,false);
            check("netease:100002".equals(projected.translationSource)&&"netease:100002".equals(projected.pronunciationSource)
                    &&projected.translationRequest!=null&&projected.pronunciationRequest!=null,
                "explicit sources use the matching timed lyric lines for both axes despite different names and low aggregate overlap");
        }finally{
            ContentLanguageExternalLyrics.invalidateAccount();
            ContentLanguage700Metadata.available=false;ContentLanguage700Metadata.names=null;ContentLanguage700Metadata.onReady=null;
            ContentLanguageExternalLyricsProvider.transport=previous;
        }
    }
    private static void retryMissingAxisAndRefreshMetadata(File root)throws Exception {
        ContentLanguageExternalLyricsProvider.Transport saved=ContentLanguageExternalLyricsProvider.transport;
        java.util.concurrent.atomic.AtomicBoolean recover=new java.util.concurrent.atomic.AtomicBoolean(),idKnown=new java.util.concurrent.atomic.AtomicBoolean();
        AtomicInteger fetched=new AtomicInteger();
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        ContentLanguageExternalLyrics.invalidateAccount();
        ContentLanguageExternalLyrics.ready(new File(root,"explicit-missing-axis-retry"),ContentLanguageCache.digest("retry-same-account"));
        ContentLanguageCache.Item item=song("919");String source="netease:100002";
        try{
            ContentLanguageExternalLyricsProvider.transport=(url,body)->{
                if(url.contains("/api/song/lyric?")&&url.contains("id=100002")){
                    fetched.incrementAndGet();
                    if(recover.get()){
                        entered.countDown();if(!release.await(6,TimeUnit.SECONDS))throw new AssertionError("retry gate timed out");
                        return new JSONObject().put("code",200).put("lrc",lyric(ORIGINAL))
                            .put("romalrc",lyric(PRONOUNCED));
                    }
                    return new JSONObject().put("code",200).put("lrc",lyric(ORIGINAL)).put("tlyric",lyric(TRANSLATED));
                }
                JSONObject response=fake(url,body);
                if(idKnown.get()&&url.contains("c.y.qq.com/soso/"))
                    response.optJSONObject("data").optJSONObject("song").optJSONArray("list").optJSONObject(0).put("songid",73001);
                return response;
            };
            ContentLanguageExternalLyrics.observe(item,256,()->{});
            until(()->ContentLanguageExternalLyrics.options(item,true).size()==4
                &&ContentLanguageExternalLyrics.options(item,true).stream().allMatch(o->o.ready));
            check(fetched.get()==1,"initial optional pronunciation absence is one cached fetch");
            java.lang.reflect.Method find=ContentLanguageExternalLyrics.class.getDeclaredMethod("find",ContentLanguageCache.Item.class,boolean.class);
            find.setAccessible(true);Object entry=find.invoke(null,item,false);
            java.lang.reflect.Field field=entry.getClass().getDeclaredField("candidates");field.setAccessible(true);
            @SuppressWarnings("unchecked") Map<String,ContentLanguageExternalLyricsProvider.Candidate> candidates=
                (Map<String,ContentLanguageExternalLyricsProvider.Candidate>)field.get(entry);
            ContentLanguageExternalLyricsProvider.Candidate qq=candidates.get("qq:001QQQTEST00000");
            check(qq.songId==0&&qq.fetched,"cached pre-numeric-ID QQ candidate is retained as a real fetched object");
            idKnown.set(true);ContentLanguageExternalLyrics.refresh(item);
            until(()->qq.songId==73001&&!ContentLanguageExternalLyrics.searching(item));
            check(candidates.get(qq.key())==qq&&qq.fetched,
                "search refresh fills a missing numeric song ID without discarding downloaded material");
            ContentLanguageExternalLyrics.select(item,true,source);
            ContentLanguageExternalLyrics.Projection translation=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",false,false);
            ContentLanguageExternalLyrics.nativeResult(translation.translationRequest,true,"");
            check(ContentLanguageExternalLyrics.requestState(item,true).phase.equals("APPLIED"),"existing translation remains confirmed before optional retry");
            recover.set(true);ContentLanguageExternalLyrics.select(item,false,source);
            check(entered.await(2,TimeUnit.SECONDS)&&fetched.get()==2,
                "clicking cached missing pronunciation really fetches a new response instead of reusing fetched=true forever");
            check(ContentLanguageExternalLyrics.requestState(item,false).phase.equals("FETCHING"),"a real retry exposes download progress");
            check(ContentLanguageExternalLyrics.options(item,true).stream().anyMatch(o->o.key.equals(source)&&o.translation&&!o.pronunciation),
                "the valid cached translation stays available while the optional axis retries");
            ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",false,false);
            check(ContentLanguageExternalLyrics.requestState(item,false).phase.equals("FETCHING"),
                "an intervening native projection cannot fail a staged retry using the stale cached absence");
            release.countDown();
            until(()->ContentLanguageExternalLyrics.requestState(item,false).phase.equals("APPLYING"));
            check(ContentLanguageExternalLyrics.options(item,false).stream().anyMatch(o->o.key.equals(source)&&o.translation&&o.pronunciation),
                "a recovered pronunciation keeps the successful other axis for the exact same original text");
            check(ContentLanguageExternalLyrics.selected(item,true).equals(source)&&ContentLanguageExternalLyrics.selected(item,false).equals(source),
                "refresh and retry never change either explicit provider preference");
            ContentLanguageExternalLyrics.Projection applied=ContentLanguageExternalLyrics.project(item,lineApple(),"zh-Hans","ja",false,false);
            ContentLanguageExternalLyrics.nativeResult(applied.pronunciationRequest,true,"");
            check(ContentLanguageExternalLyrics.requestState(item,false).phase.equals("APPLIED"),
                "a newly fetched optional track waits for and accepts its own native receipt");
        }finally{
            release.countDown();ContentLanguageExternalLyrics.invalidateAccount();
            ContentLanguageExternalLyricsProvider.transport=saved;
        }
    }
    public static void main(String[] args)throws Exception {
        localizedQueriesAndPreciseFailures();
        CountDownLatch bothEntered=new CountDownLatch(2);
        AtomicInteger calls=new AtomicInteger(),searches=new AtomicInteger();
        ContentLanguageExternalLyricsProvider.transport=(url,body)->{
            calls.incrementAndGet();
            if(url.contains("api/search/")||url.contains("client_search_cp")){
                searches.incrementAndGet();bothEntered.countDown();
                if(!bothEntered.await(4,TimeUnit.SECONDS))
                    throw new AssertionError("QQ and NetEase lookups must overlap before either reply");
            }
            return fake(url,body);
        };
        File root=new File(args[0]);String account=ContentLanguageCache.digest("isolated-external-lyrics-account");
        ContentLanguageCache.Item current=new ContentLanguageCache.Item("catalog:songs:901","901","us",false,false,
            "Synthetic Song","Synthetic Artist","Synthetic Album");
        ContentLanguageExternalLyrics.ready(root,account);
        AtomicInteger updates=new AtomicInteger();
        ContentLanguageExternalLyrics.observe(current,256,updates::incrementAndGet);
        until(()->ContentLanguageExternalLyrics.options(current,true).size()==4
            &&searches.get()==4&&ContentLanguageExternalLyrics.options(current,true).stream().allMatch(o->o.ready));
        check(bothEntered.getCount()==0&&searches.get()==4,"two search strategies per provider overlap across NetEase and QQ");
        check(ContentLanguageExternalLyrics.options(current,true).stream().anyMatch(o->o.key.equals("netease:100002")&&o.score<50),
            "different Japanese title and unrelated artist remain visible as low-confidence manual candidates");
        check(ContentLanguageExternalLyrics.options(current,true).stream().anyMatch(o->o.key.equals("qq:002QQQLowCandidate1")),
            "live versions remain in the manual list instead of being filtered by title");
        java.util.List<ContentLanguageExternalLyrics.DisplayOption> withoutApple=
            ContentLanguageExternalLyrics.displayOptions(current,true,"netease:100002",false);
        check(withoutApple.size()==4&&withoutApple.stream().noneMatch(o->o.apple),
            "do not invent Apple Music localization when the unmodified native song has no official track");
        check(withoutApple.stream().noneMatch(o->o.key.equals(ContentLanguageExternalLyrics.AUTO)
                ||o.key.equals(ContentLanguageExternalLyrics.OFF)),
            "the visible source picker has neither automatic-mode nor disable-external fake providers");
        check(withoutApple.stream().anyMatch(o->o.key.equals("netease:100002")
                &&o.applied&&o.title.equals("異なるタイトル")&&o.artist.equals("不同語言的演唱者")
                &&o.album.equals("Translation Album")),
            "an applied candidate has separate artist/title/album fields for polished cards");
        java.util.List<ContentLanguageExternalLyrics.DisplayOption> officialRows=
            ContentLanguageExternalLyrics.displayOptions(current,true,ContentLanguageExternalLyrics.APPLE,true);
        check(officialRows.size()==5&&officialRows.get(0).apple&&officialRows.get(0).applied
                &&officialRows.stream().filter(o->o.applied).count()==1,
            "verified Apple native track appears as a comparable provider card and is highlighted only when in use");
        ContentLanguageExternalLyrics.select(current,true,ContentLanguageExternalLyrics.APPLE);
        check(ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyrics.selected(current,true)),
            "explicit selection of a verified Apple provider is persisted like other real sources");
        ContentLanguageExternalLyrics.select(current,true,ContentLanguageExternalLyrics.AUTO);
        String official="<?xml version=\"1.0\"?><tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\""+
            ContentLanguageExternalLyricsDocument.ITUNES+"\"><head></head><body><div>"+
            "<p itunes:key=\"A1\" begin=\"00:00:01.000\">こんにちは</p>"+
            "<p itunes:key=\"A2\" begin=\"00:00:03.000\">世界です</p>"+
            "<p itunes:key=\"A3\" begin=\"00:00:05.000\">さようなら</p></div></body></tt>";
        ContentLanguageExternalLyrics.select(current,true,ContentLanguageExternalLyrics.APPLE);
        ContentLanguageExternalLyrics.Projection officialPreferred=ContentLanguageExternalLyrics.project(
            current,official,"zh-Hans","ja",true,false);
        check(officialPreferred.translationSource.isEmpty(),
            "an explicitly selected real Apple translation takes priority when its native track is available");
        ContentLanguageExternalLyrics.Projection appleUnavailable=ContentLanguageExternalLyrics.project(
            current,official,"zh-Hans","ja",false,false);
        check(appleUnavailable.translationSource.isEmpty()
                &&ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyrics.selected(current,true))
                &&ContentLanguageExternalLyrics.requestState(current,true).reasonCode.equals("SOURCE_UNAVAILABLE"),
            "an unavailable explicit Apple choice stays explicit and reports failure instead of silently borrowing an external provider");
        ContentLanguageExternalLyrics.select(current,true,ContentLanguageExternalLyrics.AUTO);
        ContentLanguageExternalLyrics.select(current,false,ContentLanguageExternalLyrics.AUTO);
        ContentLanguageExternalLyrics.Projection bothNative=ContentLanguageExternalLyrics.project(
            current,official,"zh-Hans","ja",true,true);
        check(bothNative.translationSource.isEmpty()&&bothNative.pronunciationSource.isEmpty()
                &&bothNative.ttml.equals(official),
            "AUTO uses both verified official axes without scoring any downloaded external candidate");
        ContentLanguageExternalLyrics.Projection nativeTranslationOnly=ContentLanguageExternalLyrics.project(
            current,official,"zh-Hans","ja",true,false);
        check(nativeTranslationOnly.translationSource.isEmpty(),
            "official translation always wins its own axis even when external pronunciation is requested");
        ContentLanguageExternalLyrics.Projection nativePronunciationOnly=ContentLanguageExternalLyrics.project(
            current,official,"zh-Hans","ja",false,true);
        check(nativePronunciationOnly.pronunciationSource.isEmpty(),
            "official pronunciation always wins independently from external translation ranking");
        ContentLanguageExternalLyrics.select(current,true,"netease:100002");
        ContentLanguageExternalLyrics.Projection manualWithOfficial=ContentLanguageExternalLyrics.project(
            current,official,"zh-Hans","ja",true,true);
        check("netease:100002".equals(manualWithOfficial.translationSource)
                &&manualWithOfficial.pronunciationSource.isEmpty(),
            "a user's explicit external translation remains selectable while AUTO pronunciation prefers Apple");
        ContentLanguageExternalLyrics.select(current,true,ContentLanguageExternalLyrics.AUTO);
        ContentLanguageExternalLyrics.Projection byLyrics=ContentLanguageExternalLyrics.project(
            current,official,"zh-Hans","ja",false,false);
        check("netease:100002".equals(byLyrics.translationSource),
            "original lyric overlap outranks higher metadata scores and accepts a translated title/artist");
        check(byLyrics.ttml.contains("<translations>")&&byLyrics.ttml.contains("for=\"A3\""),
            "low metadata score with a similar original still produces aligned Apple-style translation");
        ContentLanguageExternalLyrics.Projection sameLanguage=ContentLanguageExternalLyrics.project(
            current,official,"","ja",false,false);
        check(sameLanguage.translationSource.isEmpty()
                &&!sameLanguage.ttml.contains("<translations>"),
            "AUTO must preserve a same-language original instead of fetching an unrelated Chinese translation");
        ContentLanguageExternalLyrics.select(current,false,"netease:100002");
        ContentLanguageExternalLyrics.Projection unsafePronunciation=ContentLanguageExternalLyrics.project(
            current,wordTimedApple(),"zh-Hans","ja",false,false);
        check(!unsafePronunciation.translationSource.isEmpty()&&unsafePronunciation.pronunciationSource.isEmpty()
                &&unsafePronunciation.pronunciationLanguage.isEmpty(),
            "successful translation cannot claim a line-level pronunciation rejected for native word granularity");
        check(unsafePronunciation.ttml.substring(unsafePronunciation.ttml.indexOf("<body")).equals(
                wordTimedApple().substring(wordTimedApple().indexOf("<body"))),
            "skipping unsafe pronunciation preserves every Apple original word and timestamp");
        ContentLanguageExternalLyrics.select(current,false,ContentLanguageExternalLyrics.APPLE);
        ContentLanguageExternalLyrics.Projection preferOfficialPronunciation=ContentLanguageExternalLyrics.project(
            current,wordTimedApple(),"zh-Hans","ja",false,true);
        check(preferOfficialPronunciation.pronunciationSource.isEmpty()&&!preferOfficialPronunciation.translationSource.isEmpty(),
            "choosing verified Apple pronunciation does not change the independent external translation");
        ContentLanguageExternalLyrics.select(current,false,ContentLanguageExternalLyrics.AUTO);
        check(updates.get()>0,"successful provider material signals current lyric owner");
        int afterFirstSearch=calls.get();
        ContentLanguageExternalLyrics.observe(current,256,updates::incrementAndGet);
        Thread.sleep(100);
        check(calls.get()==afterFirstSearch,"a warm positive cache avoids requerying the same provider on lyric reopen");
        check(ContentLanguageExternalLyrics.options(current,false).stream().allMatch(o->o.pronunciation),"independent phonetic tracks preserved");
        int strong=ContentLanguageExternalLyricsProvider.score(current,"Synthetic Song","Synthetic Artist","Synthetic Album",256,256);
        check(ContentLanguageExternalLyricsProvider.score(current,"Different Song","Synthetic Artist","Synthetic Album",256,256)<strong,
            "different titles rank lower without being silently hidden from manual choices");
        check(ContentLanguageExternalLyricsProvider.score(current,"Synthetic Song","Other Singer","Synthetic Album",256,256)<strong,
            "different-language or wrong artists rank lower but remain inspectable");
        check(ContentLanguageExternalLyricsProvider.score(current,"Synthetic Song","Synthetic Artist","Synthetic Album",300,280)<strong,
            "duration differences reduce confidence rather than deleting a user-selectable candidate");
        ContentLanguageCache.Item utada=new ContentLanguageCache.Item("catalog:songs:903","903","jp",false,false,
            "One Last Kiss","宇多田光","One Last Kiss");
        check(ContentLanguageExternalLyricsProvider.score(utada,"One Last Kiss","宇多田ヒカル","One Last Kiss",252,252)>=105,
            "NetEase Japanese artist spelling matches the same verified Utada release");
        check(ContentLanguageExternalLyricsProvider.score(utada,"One Last Kiss (最后一吻)",
            "宇多田光 (宇多田ヒカル)","One Last Kiss",252,252)>=105,
            "QQ Music Chinese subtitle and bilingual singer credit match One Last Kiss");
        check(ContentLanguageExternalLyricsProvider.score(utada,"One Last Kiss","Hikaru Utada",
            "One Last Kiss",252,252)>=105,"official Latin artist alias matches without a general fuzzy-name shortcut");
        int studio=ContentLanguageExternalLyricsProvider.score(utada,"One Last Kiss","宇多田ヒカル","One Last Kiss",252,252);
        check(ContentLanguageExternalLyricsProvider.score(utada,"One Last Kiss (Live Version)",
            "宇多田ヒカル","One Last Kiss",248,252)<studio,"Live Version is penalized, not dropped from manual results");
        check(ContentLanguageExternalLyricsProvider.score(utada,"One Last Kiss (Instrumental)",
            "宇多田光","One Last Kiss",252,252)<studio,"instrumental remains selectable but ranks behind studio");
        check(ContentLanguageExternalLyricsProvider.score(utada,"One Last Kiss (现场版)",
            "宇多田光","One Last Kiss",252,252)<studio,"Chinese live-version qualifier is penalized");
        check(ContentLanguageExternalLyricsProvider.score(utada,"One Last Kiss",
            "其他歌手","One Last Kiss",252,252)<studio,"other singers do not rank like confirmed credits");
        check(ContentLanguageExternalLyricsProvider.score(utada,"One Last Kiss",
            "宇多田光","One Last Kiss",230,252)<studio,"different-length recording remains a lower-ranked selectable item");
        ContentLanguageExternalLyrics.Projection auto=ContentLanguageExternalLyrics.project(current,"","zh-Hans","ja",false,false);
        check(auto.ttml!=null&&auto.ttml.contains("<translations>")&&auto.ttml.contains("<transliterations>"),
            "parallel sources produce one Apple-style TTML with translation and pronunciation");
        String qq="qq:001QQQTEST00000";
        ContentLanguageExternalLyrics.select(current,true,qq);
        check(qq.equals(ContentLanguageExternalLyrics.selected(current,true)),"chosen translation provider persists in this account");
        check(ContentLanguageExternalLyrics.AUTO.equals(ContentLanguageExternalLyrics.selected(current,false)),
            "pronunciation preference is independent of translation");
        ContentLanguageExternalLyrics.select(current,false,ContentLanguageExternalLyrics.OFF);
        ContentLanguageExternalLyrics.Projection partial=ContentLanguageExternalLyrics.project(current,"","zh-Hans","ja",false,false);
        check(partial.ttml.contains("<translations>")&&!partial.ttml.contains("<transliterations>"),
            "switching off pronunciation cannot revoke translation");
        ContentLanguageExternalLyrics.select(current,true,"netease:100002");
        check("netease:100002".equals(ContentLanguageExternalLyrics.selected(current,true)),
            "manual selection accepts a differently named, low-score candidate with matching lyric text");
        String safe=ContentLanguageExternalLyrics.lyricMatchDiagnostics(current,official);
        check(safe.contains("manual=true")&&safe.contains("appleKeyed=3")
                &&safe.contains("translationLines=3")&&!safe.contains("Synthetic Song")
                &&!safe.contains("こんにちは"),
            "live source-match diagnostics report only counts and confidence, never original lyric text or song metadata");
        check(ContentLanguageExternalLyrics.project(current,"","zh-Hans","ja",false,false).ttml.contains("<translations>"),
            "a manually chosen candidate is applied by its lyric material, not rejected by metadata score");
        ContentLanguageExternalLyrics.select(current,true,qq);
        drainWorker("storage");
        ContentLanguageExternalLyrics.invalidateAccount();
        ContentLanguageExternalLyrics.ready(root,account);
        ContentLanguageExternalLyrics.observe(current,256,updates::incrementAndGet);
        until(()->qq.equals(ContentLanguageExternalLyrics.selected(current,true)));
        check(ContentLanguageExternalLyrics.AUTO.equals(ContentLanguageExternalLyrics.selected(current,false)),
            "legacy hidden OFF pronunciation preference migrates to automatic matching on cache restore");
        check(ContentLanguageExternalLyrics.options(current,true).size()==4,
            "persistent source cache recovers both full and low-score candidates on a fresh in-memory account");
        ContentLanguageCache.Item different=new ContentLanguageCache.Item("catalog:songs:902","902","us",false,false,
            "Different Song","Synthetic Artist","Synthetic Album");
        check(ContentLanguageExternalLyrics.selected(different,true).equals(ContentLanguageExternalLyrics.AUTO),
            "candidate selection cannot follow a different Apple catalog identity");
        System.setProperty("amenhancer.externalLyrics.disableNetwork","true");
        try{
            ContentLanguageExternalLyrics.clearSelected(root,account);
            ContentLanguageExternalLyrics.observe(current,256,updates::incrementAndGet);
            until(()->ContentLanguageExternalLyrics.options(current,true).isEmpty());
            check(ContentLanguageExternalLyrics.selected(current,true).equals(ContentLanguageExternalLyrics.AUTO),
                "explicit lyric cache clear removes previously selected third-party providers");
            String another=ContentLanguageCache.digest("different-account-for-lyrics");
            ContentLanguageExternalLyrics.ready(root,another);
            check(ContentLanguageExternalLyrics.selected(current,true).equals(ContentLanguageExternalLyrics.AUTO),
                "the same Apple song cannot inherit a different account's cached lyric provider");
        }finally{System.clearProperty("amenhancer.externalLyrics.disableNetwork");}
        automaticWordFallback(root);
        requestLifecycle(root);
        interactiveFetchPriority(root);
        partialFetchPublication();
        retryMissingAxisAndRefreshMetadata(root);
        preferredSearchAndManualAlignment(root);
        System.out.println("External lyric provider/cache: "+checks+" assertions passed; synthetic hosts only");
    }
}
