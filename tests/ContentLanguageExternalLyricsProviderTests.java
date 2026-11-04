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
        check(!appleUnavailable.translationSource.isEmpty(),
            "if a formerly saved Apple source is no longer present, automatically fall back to a matching real provider");
        ContentLanguageExternalLyrics.select(current,true,ContentLanguageExternalLyrics.AUTO);
        ContentLanguageExternalLyrics.Projection byLyrics=ContentLanguageExternalLyrics.project(
            current,official,"zh-Hans","ja",false,false);
        check("netease:100002".equals(byLyrics.translationSource),
            "original lyric overlap outranks higher metadata scores and accepts a translated title/artist");
        check(byLyrics.ttml.contains("<translations>")&&byLyrics.ttml.contains("for=\"A3\""),
            "low metadata score with a similar original still produces aligned Apple-style translation");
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
        System.out.println("External lyric provider/cache: "+checks+" assertions passed; synthetic hosts only");
    }
}
