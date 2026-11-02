package cn.cxits.amenhancer;

import android.os.Bundle;
import android.os.Handler;
import com.apple.android.music.model.PlaybackItem;
import com.apple.android.music.model.Song;
import com.apple.android.music.player.fragment.PlayerLyricsViewFragment;
import com.apple.android.music.player.viewmodel.PlayerLyricsViewModel;
import com.apple.android.music.ttml.javanative.model.SongInfo;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import java.net.URLDecoder;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Real acquisition, parser selection and display hooks with synthetic aligned documents. */
public final class ContentLanguageUnifiedAcquisitionTests {
    private static int checks;
    private static final String ACCOUNT=ContentLanguageCache.digest("unified-lyrics-account");
    private static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    private static void equal(Object expected,Object actual,String reason){check(Objects.equals(expected,actual),reason+" expected="+expected+" actual="+actual);}
    private static Bundle configuration(long revision,String language){
        Bundle content=new Bundle();content.putLong("revision",revision);content.putString("contentLanguage",language);
        content.putString("lyricTranslationLanguage",language);content.putString("lyricSelectionMode","automatic");
        content.putString("editorialStorefront","jp");
        // Old persisted knobs must never affect automatic mode, including forced-on display.
        content.putString("lyricOriginalScript","Hans");content.putString("lyricPronunciationLanguage","ja-JP");
        content.putString("lyricPronunciationScript","Hans");content.putString("lyricPronunciationDisplay","on");
        Bundle state=new Bundle();state.putBundle("contentLanguages",content);return state;
    }
    private static Song song(String id,long persistent,long queue){
        Song song=new Song();song.id=id;song.persistent=persistent;song.queue=queue;song.title="Synthetic title "+id;return song;
    }
    private static void document(String key,String id,String language,boolean translated){
        String raw="<tt xml:lang='"+language+"'><body><p begin='0s' end='1s'>Synthetic words</p></body>"
            +"<metadata>unified-source-"+language+(translated?"":" unified-no-translation")+"</metadata></tt>";
        JSONObject attributes=new JSONObject().put("ttml",raw).put("ttmlLocalizations",raw).put("playParams",new JSONObject().put("id","synthetic-"+id));
        JSONObject.documents.put(key,new JSONObject().put("data",new JSONArray().put(new JSONObject().put("id",id).put("type","syllable-lyrics").put("attributes",attributes))));
    }
    private static void until(java.util.function.BooleanSupplier done)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);
        while(!done.getAsBoolean()&&System.nanoTime()<deadline){Handler.drain();Thread.sleep(5);}
        Handler.drain();check(done.getAsBoolean(),"current owner receives acquired material");
    }
    private static SongInfo.SongInfoPtr pointer(PlayerLyricsViewModel vm){return (SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)vm.lyrics.value).getFirst();}
    private static ContentLanguageCache.Outcome acquire(ContentLanguageHostSource source,PlayerLyricsViewModel vm,Song song)throws Exception{
        int mapped=vm.mapped;
        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("loadLyrics",PlaybackItem.class),vm,song);
        ContentLanguageCache.Item item=new ContentLanguageCache.Item("library:"+song.persistent,song.id,"",true,false,song.title,song.artist,song.album);
        Method observed=ContentLanguageLyricsHooks.class.getDeclaredMethod("observedCurrent",ContentLanguageCache.Item.class,String.class);observed.setAccessible(true);
        String key=ContentLanguageLyricsHooks.selectionKey();
        ContentLanguageCache.Guard guard=t->{try{return (Boolean)observed.invoke(null,item,key);}catch(Exception failure){throw new AssertionError(failure);}};
        ContentLanguageCache.Ticket ticket=new ContentLanguageCache.Ticket(ACCOUNT,"lyrics-only",1,"synthetic");
        ContentLanguageCache.Outcome outcome=ContentLanguageLyricsHooks.rebuild(source,item,false,true,guard,ticket);
        until(()->vm.mapped>mapped);return outcome;
    }
    private static void display(PlayerLyricsViewFragment fragment,SongInfo.SongInfoPtr pointer)throws Exception{
        XposedBridge.invoke(PlayerLyricsViewFragment.class.getMethod("R2",SongInfo.SongInfoPtr.class),fragment,pointer);
    }
    private static boolean visible(PlayerLyricsViewFragment fragment,SongInfo.SongInfoPtr pointer,boolean translation)throws Exception{
        return (Boolean)XposedBridge.invoke(PlayerLyricsViewFragment.class.getMethod(translation?"G2":"F2",SongInfo.SongInfoPtr.class),fragment,pointer);
    }
    private static String decoded(String path)throws Exception{return URLDecoder.decode(path,"UTF-8");}
    public static void main(String[] args)throws Exception{
        ContentLanguageLyricsHooks.install(ContentLanguageUnifiedAcquisitionTests.class.getClassLoader());
        ContentLanguageLyricsHooks.onConfig(configuration(1,"zh-Hans"));
        ContentLanguageLyricsHooks.ready(Paths.get(args[0]).toFile(),ACCOUNT,10);
        document("unified-ja","123","ja",false);document("unified-ko","456","ko",true);document("unified-en","789","en",true);
        ContentLanguageHostSource source=new ContentLanguageHostSource();source.response="unified-ja";
        PlayerLyricsViewModel vm=new PlayerLyricsViewModel();PlayerLyricsViewFragment fragment=new PlayerLyricsViewFragment(vm);
        Song japanese=song("123",91,71);
        equal(ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE,acquire(source,vm,japanese),"missing Chinese translation is reported without discarding available pronunciation");
        equal(2,source.calls,"automatic Japanese acquisition first proves original language then requests its script");
        String first=decoded(source.paths.get(0)),second=decoded(source.paths.get(1));
        check(first.contains("l[lyrics]=zh-Hans")&&!first.contains("l[script]"),"first request uses reading language without guessing source pronunciation");
        check(second.contains("l[script]=ja-Latn")&&!second.contains("l[script]=zh-Hans"),"Japanese pronunciation is independent of Chinese reading preference");
        check(second.startsWith("/v1/catalog/us/"),"display region cannot replace the account lyric storefront");
        SongInfo.SongInfoPtr ptr=pointer(vm);equal("ja-Latn",ptr.get().pronunciation,"Japanese candidate wins over offered Korean distractor");
        equal("",ptr.get().script,"Japanese original is preserved despite obsolete Hans configuration");
        display(fragment,ptr);check(visible(fragment,ptr,false),"available pronunciation appears through native display selection");
        check(!visible(fragment,ptr,true),"missing target translation remains hidden independently");
        vm.pronunciationSelected.setValue(false);display(fragment,ptr);
        check(!visible(fragment,ptr,false),"native pronunciation off is respected despite legacy forced-on field");
        int mapped=vm.mapped,calls=source.calls;
        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("loadLyrics",PlaybackItem.class),vm,japanese);until(()->vm.mapped>mapped);
        ptr=pointer(vm);display(fragment,ptr);
        check(!visible(fragment,ptr,false),"cached refresh does not turn pronunciation back on");
        equal(calls,source.calls,"cached refresh performs no additional fetch");
        String configurationKey=ContentLanguageLyricsHooks.selectionKey();source.response="unified-ko";
        equal(ContentLanguageCache.Outcome.VERIFIED,acquire(source,vm,song("456",92,72)),"same global reading preference acquires Korean lyrics");
        equal(configurationKey,ContentLanguageLyricsHooks.selectionKey(),"changing source language needs no settings change");
        String korean=decoded(source.paths.get(source.paths.size()-1));
        check(korean.contains("l[script]=ko-Latn")&&!korean.contains("ja-Latn"),"next song derives Korean rather than replaying Japanese pronunciation");
        ptr=pointer(vm);equal("ko-Latn",ptr.get().pronunciation,"native Korean candidate is selected");equal("zh-Hans",ptr.get().translation,"translation remains the single reading language");
        display(fragment,ptr);check(!visible(fragment,ptr,false)&&visible(fragment,ptr,true),"user's pronunciation-off choice and available translation remain independent");
        vm.pronunciationSelected.setValue(true);display(fragment,ptr);check(visible(fragment,ptr,false),"native control can re-enable pronunciation");
        source.response="unified-en";calls=source.calls;
        equal(ContentLanguageCache.Outcome.VERIFIED,acquire(source,vm,song("789",93,73)),"Latin original still acquires Chinese translation");
        equal(1,source.calls-calls,"Latin original needs no redundant script request");
        check(!decoded(source.path).contains("l[script]"),"Latin original does not request duplicate romanization");
        ptr=pointer(vm);equal("",ptr.get().pronunciation,"Latin original does not receive a redundant selected pronunciation");
        ContentLanguageLyricsHooks.onConfig(configuration(2,"en-US"));
        ContentLanguageLyricsHooks.ready(Paths.get(args[0]).toFile(),ACCOUNT,10);
        equal(ContentLanguageCache.Outcome.VERIFIED,acquire(source,vm,song("789",93,74)),"same-language reading policy completes without requiring duplicate translation");
        ptr=pointer(vm);ptr.get().translation="en-US";fragment.forceTranslationVisible=true;
        check(fragment.G2(ptr),"synthetic host would show its existing same-language translation without the hook");display(fragment,ptr);
        check(!visible(fragment,ptr,true),"native host candidate cannot reintroduce a same-language duplicate translation");
        ContentLanguageLyricsHooks.NativeSelection trusted=ContentLanguageLyricsHooks.trustedNative(vm,ptr);
        check(trusted!=null&&!trusted.translationAvailable()&&trusted.translation().isEmpty(),"untimed and static projections share the same duplicate suppression");
        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"),vm);
        System.out.println("Unified lyric acquisition/display: "+checks+" assertions; real hooks with synthetic source, no device acceptance");
    }
}
