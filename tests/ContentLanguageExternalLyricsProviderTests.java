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
    private static final String TRANSLATED="[00:01.00]你好\n[00:03.00]这是世界\n[00:05.00]再见";
    private static final String PRONOUNCED="[00:01.00]konnichiwa\n[00:03.00]sekai desu\n[00:05.00]sayounara";
    private static JSONObject fake(String url,JSONObject body){
        if(url.contains("163.com/api/search/")){
            JSONObject artist=new JSONObject().put("name","Synthetic Artist");
            JSONObject song=new JSONObject().put("id",100001).put("name","Synthetic Song").put("duration",256000)
                .put("album",new JSONObject().put("name","Synthetic Album")).put("artists",new JSONArray().put(artist));
            return new JSONObject().put("code",200).put("result",new JSONObject().put("songs",new JSONArray().put(song)));
        }
        if(url.contains("163.com/api/song/lyric?"))
            return new JSONObject().put("code",200).put("lrc",lyric(ORIGINAL))
                .put("tlyric",lyric(TRANSLATED)).put("romalrc",lyric(PRONOUNCED));
        if(url.contains("c.y.qq.com/soso/")){
            JSONObject song=new JSONObject().put("songmid","001QQQTEST00000").put("songname","Synthetic Song").put("interval",256)
                .put("albumname","Synthetic Album").put("singer",new JSONArray().put(new JSONObject().put("name","Synthetic Artist")));
            return new JSONObject().put("code",0).put("data",new JSONObject().put("song",new JSONObject().put("list",new JSONArray().put(song))));
        }
        if(url.contains("u.y.qq.com/cgi-bin/musicu.fcg"))
            return new JSONObject().put("req_1",new JSONObject().put("code",0)
                .put("data",new JSONObject().put("lyric",ORIGINAL).put("trans",TRANSLATED).put("roma",PRONOUNCED)));
        throw new IllegalArgumentException("Unexpected endpoint");
    }
    public static void main(String[] args)throws Exception {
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
        until(()->ContentLanguageExternalLyrics.options(current,true).size()==2
            &&ContentLanguageExternalLyrics.options(current,true).stream().allMatch(o->o.ready));
        check(bothEntered.getCount()==0&&searches.get()==2,"both providers search concurrently without first-provider head-of-line blocking");
        check(updates.get()>0,"successful provider material signals current lyric owner");
        int afterFirstSearch=calls.get();
        ContentLanguageExternalLyrics.observe(current,256,updates::incrementAndGet);
        Thread.sleep(100);
        check(calls.get()==afterFirstSearch,"a warm positive cache avoids requerying the same provider on lyric reopen");
        check(ContentLanguageExternalLyrics.options(current,false).stream().allMatch(o->o.pronunciation),"independent phonetic tracks preserved");
        check(ContentLanguageExternalLyricsProvider.score(current,"Different Song","Synthetic Artist","Synthetic Album",0,0)==0,
            "wrong title never receives a candidate score");
        check(ContentLanguageExternalLyricsProvider.score(current,"Synthetic Song","Other Singer","Synthetic Album",0,0)==0,
            "wrong artist never receives a candidate score");
        check(ContentLanguageExternalLyricsProvider.score(current,"Synthetic Song","Synthetic Artist","Synthetic Album",300,280)==0,
            "different known durations reject alternate releases");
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
        ContentLanguageExternalLyrics.invalidateAccount();
        ContentLanguageExternalLyrics.ready(root,account);
        ContentLanguageExternalLyrics.observe(current,256,updates::incrementAndGet);
        until(()->qq.equals(ContentLanguageExternalLyrics.selected(current,true)));
        check(ContentLanguageExternalLyrics.options(current,true).size()==2,
            "persistent source cache recovers both providers on a fresh in-memory account");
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
        System.out.println("External lyric provider/cache: "+checks+" assertions passed; synthetic hosts only");
    }
}
