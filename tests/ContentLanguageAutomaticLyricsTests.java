package cn.cxits.amenhancer;

import android.os.Bundle;
import android.os.Handler;
import com.apple.android.music.model.PlaybackItem;
import com.apple.android.music.model.Song;
import com.apple.android.music.player.viewmodel.PlayerLyricsViewModel;
import com.apple.android.music.ttml.javanative.model.SongInfo;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;

/** Real hook/cache callbacks; a synthetic coordinator receives visible demand. No playback. */
public final class ContentLanguageAutomaticLyricsTests {
    private static int checks;
    private static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    private static void equal(Object expected,Object actual,String reason){check(Objects.equals(expected,actual),reason+" expected="+expected+" actual="+actual);}
    private static boolean observed(ContentLanguageCache.Item item,String key)throws Exception {
        Method method=ContentLanguageLyricsHooks.class.getDeclaredMethod("observedCurrent",ContentLanguageCache.Item.class,String.class);
        method.setAccessible(true);return (Boolean)method.invoke(null,item,key);
    }
    private static boolean cached(ContentLanguageCache.Item item)throws Exception {
        Method method=ContentLanguageLyricsHooks.class.getDeclaredMethod("hasCached",ContentLanguageCache.Item.class);
        method.setAccessible(true);return (Boolean)method.invoke(null,item);
    }
    private static Bundle config(long revision,String translation){
        Bundle inner=new Bundle();inner.putLong("revision",revision);inner.putString("lyricTranslationLanguage",translation);
        inner.putString("lyricOriginalScript","Latn");inner.putString("lyricPronunciationLanguage","en-US");inner.putString("lyricPronunciationScript","Latn");
        Bundle outer=new Bundle();outer.putBundle("contentLanguages",inner);return outer;
    }
    private static void until(java.util.function.BooleanSupplier done)throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);
        while(!done.getAsBoolean()&&System.nanoTime()<end){Handler.drain();Thread.sleep(5);}
        Handler.drain();check(done.getAsBoolean(),"automatic material refreshed the observed lyric owner");
    }
    public static void main(String[] args)throws Exception {
        String account=ContentLanguageCache.digest("automatic-lyrics-synthetic-account");
        ContentLanguageLyricsHooks.install(ContentLanguageAutomaticLyricsTests.class.getClassLoader());
        ContentLanguageLyricsHooks.onConfig(config(1,"fr-FR"));
        ContentLanguageLyricsHooks.ready(Paths.get(args[0]).toFile(),account,10);
        String raw="<tt xml:lang='en'><body><p begin='0s' end='1s'>Synthetic original</p></body></tt>";
        String localized=raw.replace("</tt>","<metadata>Synthetic localization</metadata></tt>");
        JSONObject attributes=new JSONObject().put("ttml",raw).put("ttmlLocalizations",localized).put("playParams",new JSONObject().put("id","automatic-lyric"));
        JSONObject.documents.put("good",new JSONObject().put("data",new JSONArray().put(new JSONObject().put("id","123").put("type","syllable-lyrics").put("attributes",attributes))));
        ContentLanguageHostSource source=new ContentLanguageHostSource();
        CountDownLatch release=new CountDownLatch(1);AtomicBoolean submitted=new AtomicBoolean();
        AtomicReference<ContentLanguageCache.Item> requested=new AtomicReference<>();AtomicReference<Throwable> failure=new AtomicReference<>();
        ExecutorService coordinator=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"synthetic-visible-lyrics");t.setDaemon(true);return t;});
        String selection=ContentLanguageLyricsHooks.selectionKey();
        ContentLanguageRuntime.visibleObserver=item->{
            requested.set(item);if(!submitted.compareAndSet(false,true))return;
            coordinator.execute(()->{try{
                if(!release.await(3,TimeUnit.SECONDS))throw new AssertionError("synthetic coordinator gate timed out");
                ContentLanguageCache.Guard guard=t->{try{return observed(item,selection);}catch(Exception error){throw new AssertionError(error);}};
                ContentLanguageCache.Ticket ticket=new ContentLanguageCache.Ticket(account,"lyrics-only",1,"visible-lyrics-synthetic");
                equal(ContentLanguageCache.Outcome.VERIFIED,ContentLanguageLyricsHooks.rebuild(source,item,false,true,guard,ticket),"observed demand uses the real verified persistent material path");
            }catch(Throwable error){failure.set(error);}});
        };
        PlayerLyricsViewModel vm=new PlayerLyricsViewModel();Song song=new Song();
        Method load=PlayerLyricsViewModel.class.getMethod("loadLyrics",PlaybackItem.class);
        try {
            XposedBridge.invoke(load,vm,song);
            equal(1,ContentLanguageRuntime.visibleRequests.get(),"uncached lyric load must automatically request the observed item");
            equal(1,vm.originalLoads,"first cache miss keeps the host load while asynchronous acquisition waits");
            equal(0,source.calls,"UI observation performs no HTTP or disk acquisition");
            ContentLanguageCache.Item identity=requested.get();check(identity!=null&&observed(identity,selection),"acquisition is bound to the current complete source identity");
            release.countDown();until(()->vm.mapped>0||failure.get()!=null);
            if(failure.get()!=null)throw new AssertionError("automatic synthetic coordinator",failure.get());
            check(cached(identity),"verified material is activated without a bulk rebuild command");
            SongInfo.SongInfoPtr ptr=(SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)vm.lyrics.value).getFirst();
            equal("fr",ptr.get().translation,"actual cache reader selects the official translation");
            equal("en-Latn",ptr.get().script,"original-script choice remains independent");
            int requests=ContentLanguageRuntime.visibleRequests.get(),calls=source.calls,mapped=vm.mapped;
            XposedBridge.invoke(load,vm,song);until(()->vm.mapped>mapped);
            equal(requests,ContentLanguageRuntime.visibleRequests.get(),"cache hit does not queue a new acquisition");
            equal(calls,source.calls,"cache hit makes zero additional HTTP calls");
            ContentLanguageLyricsHooks.onConfig(config(2,"de-DE"));
            check(!observed(identity,selection),"late material from the old lyric selection loses its owner permit");
            XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"),vm);
            check(!observed(identity,ContentLanguageLyricsHooks.selectionKey()),"cleared owner cannot acquire material");
        } finally {release.countDown();ContentLanguageRuntime.visibleObserver=null;coordinator.shutdownNow();}
        System.out.println("Automatic lyric hook demand: "+checks+" assertions; synthetic owner and responses; no device acceptance");
    }
}
