package cn.cxits.amenhancer;

import android.os.Bundle;
import android.os.Handler;
import com.apple.android.music.model.PlaybackItem;
import com.apple.android.music.model.Song;
import com.apple.android.music.player.viewmodel.PlayerLyricsViewModel;
import com.apple.android.music.player.fragment.PlayerLyricsViewFragment;
import com.apple.android.music.player.fragment.d0;
import com.apple.android.music.ttml.javanative.TTMLParser.TTMLParserNative;
import com.apple.android.music.ttml.javanative.model.SongInfo.SongInfoPtr;
import de.robv.android.xposed.XposedBridge;
import java.io.File;
import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Host-owned Apple TTML regression, rather than only a module cache hit.
 * Synthetic parser simulates iTunesMetadata support, not real JNI/device. */
public final class ContentLanguageHostNativeTranslationTests {
    private static int checks;
    private static void check(boolean good,String reason){checks++;if(!good)throw new AssertionError(reason);}
    private static final String APPLE="<?xml version=\"1.0\"?><tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\""+
        ContentLanguageExternalLyricsDocument.ITUNES+"\" xml:lang=\"ja\"><head></head><body><div>"+
        "<p itunes:key=\"A1\" begin=\"00:00:01.000\">こんにちは</p>"+
        "<p itunes:key=\"A2\" begin=\"00:00:03.000\">世界です</p>"+
        "<p itunes:key=\"A3\" begin=\"00:00:05.000\">さようなら</p></div></body></tt>";

    public static void main(String[] args)throws Exception{
        Method fixture=ContentLanguageExternalLyricsProviderTests.class.getDeclaredMethod("fake",String.class,JSONObject.class);
        fixture.setAccessible(true);
        ContentLanguageExternalLyricsProvider.transport=(url,body)->(JSONObject)fixture.invoke(null,url,body);
        ContentLanguageLyricsHooks.install(ContentLanguageHostNativeTranslationTests.class.getClassLoader());
        Bundle policy=new Bundle(),outer=new Bundle();
        policy.putLong("revision",1L);
        policy.putString("lyricSelectionMode","automatic");
        policy.putString("lyricTranslationLanguage","en-US");
        outer.putBundle("contentLanguages",policy);
        ContentLanguageLyricsHooks.onConfig(outer);
        String account=ContentLanguageCache.digest("host-owned-lyrics-probe");
        ContentLanguageLyricsHooks.ready(new File(args[0]),account,10L);
        Song item=new Song();
        item.title="Synthetic Song";item.artist="Synthetic Artist";item.album="Synthetic Album";
        PlayerLyricsViewModel vm=new PlayerLyricsViewModel();
        Method load=PlayerLyricsViewModel.class.getDeclaredMethod("loadLyrics",PlaybackItem.class);
        XposedBridge.invoke(load,vm,item);
        ContentLanguageCache.Item identity=new ContentLanguageCache.Item("library:91","123","",true,false,
            item.title,item.artist,item.album);
        long expiry=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
        while(System.nanoTime()<expiry){
            if(ContentLanguageExternalLyrics.options(identity,true).stream().anyMatch(o->
                o.key.equals("netease:100002")&&o.ready))break;
            Thread.sleep(10);
        }
        check(ContentLanguageExternalLyrics.options(identity,true).stream().anyMatch(o->
            o.key.equals("netease:100002")&&o.translation),"offline external translation candidate was cached");
        ContentLanguageExternalLyrics.select(identity,true,"netease:100002");
        Handler.drain();
        check(vm.originalLoads>0,"the original host loader remains in control of Apple lyrics");
        TTMLParserNative parser=new TTMLParserNative();
        SongInfoPtr injected=parser.songInfoFromTTML(APPLE);
        check(injected.get().data.contains("<translations>")&&
                injected.get().data.contains("xml:lang=\"zh-Hans\""),
            "Apple's ordinary TTML parse receives the third-party Chinese translation");
        check(injected.get().hasTranslation("zh-Hans"),"native parser advertises the actual Chinese translation");
        injected.get().setAdamId(123);injected.get().setQueueId(7);
        vm.lyrics.setValue(new kotlin.Pair<>(injected,null));
        PlayerLyricsViewFragment fragment=new PlayerLyricsViewFragment(vm);
        fragment.fixtureBindNativeTranslation=true;
        Method update=PlayerLyricsViewFragment.class.getDeclaredMethod("R2",SongInfoPtr.class);
        XposedBridge.invoke(update,fragment,injected);
        check("zh-Hans".equals(vm.getCurrentSystemLyricsLanguage()),
            "current host ViewModel prefers the verified native translated language, not en-US");
        check(Boolean.TRUE.equals(vm.translationAvailable.getValue()),
            "native R2 successfully sets translation and enables availability");
        check("zh-Hans".equals(injected.get().getTranslation()),
            "native selected material is Chinese, not a fake English label");
        ContentLanguageExternalLyrics.Projection officialCacheOverlay=ContentLanguageExternalLyrics.project(
            identity,APPLE,"en-US","ja",false,false);
        ContentLanguageLyricsNative adapter=new ContentLanguageLyricsNative(
            ContentLanguageHostNativeTranslationTests.class.getClassLoader());
        ContentLanguageLyricsNative.Choice baselineChoice=adapter.select(injected.get(),
            new ContentLanguageLyricsPolicy.Selection("en-US","","","","host","host"));
        Method externalChoice=ContentLanguageLyricsHooks.class.getDeclaredMethod("selectWithExternal",
            Object.class,ContentLanguageExternalLyrics.Projection.class,ContentLanguageLyricsNative.Choice.class);
        externalChoice.setAccessible(true);
        ContentLanguageLyricsNative.Choice recognized=(ContentLanguageLyricsNative.Choice)
            externalChoice.invoke(null,injected.get(),officialCacheOverlay,baselineChoice);
        check(recognized.translationAvailable&&"zh-Hans".equals(recognized.translation),
            "module's official-cache reload also retains a real Chinese sidecar when system locale is English");
        Method popup=d0.class.getDeclaredMethod("onClick",android.view.View.class);
        XposedBridge.invoke(popup,new d0(fragment),new android.view.View());
        check(fragment.fixtureMenu.translation.isEnabled(),
            "the real native translation menu item is enabled after attaching Chinese material");
        check("zh-Hans".equals(fragment.fixtureTranslationTarget),
            "the menu's native hasTranslation lookup uses the advertised localization");
        String other=APPLE.replace("こんにちは","無関係").replace("世界です","違う歌").replace("さようなら","別の曲");
        SongInfoPtr foreign=parser.songInfoFromTTML(other);
        check(!foreign.get().data.contains("<translations>"),
            "unrelated host lyric text cannot inherit the preceding external translation");
        foreign.deallocate();
        String unsupported=APPLE.replace("<head></head>",
            "<head><metadata>reject-external-aux</metadata></head>");
        SongInfoPtr recovered=parser.songInfoFromTTML(unsupported);
        check(recovered!=null&&!recovered.dead&&!recovered.get().data.contains("<translations>"),
            "an Apple native parser that rejects sidecar returns the untouched official original");
        recovered.deallocate();
        ContentLanguageLyricsHooks.invalidateAccount();
        check("en-US".equals(vm.getCurrentSystemLyricsLanguage()),
            "signing out immediately revokes this ViewModel's injected-language binding");
        injected.deallocate();parser.deallocate();
        System.out.println("Host-owned native TTML and translation menu: "+checks+
            " assertions passed (synthetic Apple parser and ViewModel)");
    }
}
