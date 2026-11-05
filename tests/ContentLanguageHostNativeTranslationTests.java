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

    private static void independentCachedAxes(String account,ContentLanguageCache.Item identity,Song item,
            PlayerLyricsViewModel vm,PlayerLyricsViewFragment fragment)throws Exception{
        String original=APPLE.replace("<head></head>",
            "<head><metadata>native-pronunciation-rejected</metadata></head>");
        JSONObject attributes=new JSONObject().put("ttml",original)
            .put("playParams",new JSONObject().put("id","independent-cache-fixture"));
        JSONObject.documents.put("independent-cache-response",new JSONObject().put("data",new org.json.JSONArray()
            .put(new JSONObject().put("id",identity.catalogId).put("type","syllable-lyrics").put("attributes",attributes))));
        ContentLanguageHostSource source=new ContentLanguageHostSource();source.response="independent-cache-response";
        ContentLanguageCache.Ticket ticket=new ContentLanguageCache.Ticket(account,"en-US",1,"independent-cache");
        ContentLanguageCache.Outcome rebuilt=ContentLanguageLyricsHooks.rebuild(source,identity,true,true,t->true,ticket);
        check(rebuilt==ContentLanguageCache.Outcome.VERIFIED||rebuilt==ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE,
            "the authorized synthetic Apple document is stored through the production cache rebuild");
        ContentLanguageExternalLyrics.select(identity,true,"netease:100002");
        ContentLanguageExternalLyrics.select(identity,false,"netease:100002");
        vm.lyrics.listener=value->{
            if(!(value instanceof kotlin.Pair))return;
            SongInfoPtr ptr=(SongInfoPtr)((kotlin.Pair<?,?>)value).getFirst();
            try{XposedBridge.invoke(PlayerLyricsViewFragment.class.getDeclaredMethod("R2",SongInfoPtr.class),fragment,ptr);}
            catch(Exception failure){throw new RuntimeException(failure);}
        };
        vm.loadLyrics(item);
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(System.nanoTime()<deadline){
            Handler.drain();
            if("APPLIED".equals(ContentLanguageExternalLyrics.requestState(identity,true).phase)
                    &&"FAILED".equals(ContentLanguageExternalLyrics.requestState(identity,false).phase))break;
            Thread.sleep(10);
        }
        Handler.drain();
        check("APPLIED".equals(ContentLanguageExternalLyrics.requestState(identity,true).phase),
            "cached-reader translation succeeds even when the independent pronunciation setter rejects: "
                +ContentLanguageExternalLyrics.requestState(identity,true).phase+"/"
                +ContentLanguageExternalLyrics.requestState(identity,true).reasonCode+" pronunciation="
                +ContentLanguageExternalLyrics.requestState(identity,false).phase+"/"
                +ContentLanguageExternalLyrics.requestState(identity,false).reasonCode+" cacheReads="
                +ContentLanguageLyricsHooks.status().getLong("cacheReads",0L)+" nativeFailure="
                +ContentLanguageLyricsHooks.status().getString("failure",""));
        check("FAILED".equals(ContentLanguageExternalLyrics.requestState(identity,false).phase)
                &&"NATIVE_SELECTION_REJECTED".equals(ContentLanguageExternalLyrics.requestState(identity,false).reasonCode),
            "the rejected cached pronunciation reports its own native failure");
        Object delivered=vm.lyrics.getValue();
        SongInfoPtr ptr=delivered instanceof kotlin.Pair?(SongInfoPtr)((kotlin.Pair<?,?>)delivered).getFirst():null;
        check(ptr!=null&&ptr.get().data.contains("<translations>")
                &&"netease:100002".equals(ContentLanguageLyricsHooks.actualSource(vm,ptr,true)),
            "the real cache publication retains the accepted external translation instead of reverting both axes");
        check(ContentLanguageLyricsHooks.actualSource(vm,ptr,false).isEmpty(),
            "the rejected pronunciation never inherits the successful translation's source mark");
    }

    private static SongInfoPtr bindOfficialFixture(TTMLParserNative parser,String original,Song item,
            PlayerLyricsViewModel vm,PlayerLyricsViewFragment fragment)throws Exception{
        SongInfoPtr ptr=parser.songInfoFromTTML(original);
        ptr.get().setAdamId(Long.parseLong(item.id));ptr.get().setQueueId(item.queue);
        vm.lyrics.setValue(new kotlin.Pair<>(ptr,null));
        XposedBridge.invoke(PlayerLyricsViewFragment.class.getDeclaredMethod("R2",SongInfoPtr.class),fragment,ptr);
        return ptr;
    }
    private static void expectOfficialRow(ContentLanguageCache.Item item,String stage){
        check(ContentLanguageExternalLyricsUi.currentSong.getAsBoolean(),stage+": same playback keeps the picker open");
        boolean official=ContentLanguageExternalLyricsUi.appleAvailable.apply(true);
        check(official,stage+": VERIFIED_APPLE_ROW_MUST_NOT_DISAPPEAR during a same-playback reload");
        check(!ContentLanguageExternalLyricsUi.appleAvailable.apply(false),stage+": translation evidence does not invent pronunciation");
        java.util.List<ContentLanguageExternalLyrics.DisplayOption> rows=ContentLanguageExternalLyrics.displayOptions(
            item,true,ContentLanguageExternalLyricsUi.actualSource.apply(true),official);
        check(rows.stream().filter(o->o.apple).count()==1,stage+": exactly one real Apple candidate remains in the production list");
    }
    private static SongInfoPtr officialCandidateReloads(String official,ContentLanguageCache.Item identity,Song item,
            PlayerLyricsViewModel vm,PlayerLyricsViewFragment fragment,TTMLParserNative parser,SongInfoPtr current)throws Exception{
        for(int cycle=0;cycle<3;cycle++){
            String choice=cycle==1?ContentLanguageExternalLyrics.APPLE:"netease:100002";
            ContentLanguageExternalLyrics.select(identity,true,choice);
            expectOfficialRow(identity,"saved-choice-"+cycle);
            vm.loadLyrics(item);
            // The old pointer is visible; its same-playback replacement is not parsed yet.
            expectOfficialRow(identity,"pending-owner-"+cycle);
            check(!choice.equals(ContentLanguageExternalLyricsUi.actualSource.apply(true)),
                "pending reload cannot optimistically check the newly selected provider");
            SongInfoPtr old=current;fragment.a1=null;
            expectOfficialRow(identity,"temporary-null-pointer-"+cycle);
            check(ContentLanguageExternalLyricsUi.actualSource.apply(true).isEmpty(),
                "a missing visible native pointer has no actual-source mark");
            fragment.a1=old;Handler.drain();
            expectOfficialRow(identity,"coalesced-reload-"+cycle);
            current=bindOfficialFixture(parser,official,item,vm,fragment);
            expectOfficialRow(identity,"bound-"+cycle);
            check(choice.equals(ContentLanguageExternalLyricsUi.actualSource.apply(true)),
                "only a successful native bind changes the source checkmark: cycle="+cycle+" expected="+choice
                    +" actual="+ContentLanguageExternalLyricsUi.actualSource.apply(true)
                    +" phase="+ContentLanguageExternalLyrics.requestState(identity,true).phase
                    +" reason="+ContentLanguageExternalLyrics.requestState(identity,true).reasonCode);
            old.deallocate();
        }
        // A response missing a localization does not negate previously verified
        // official content for this playback, and does not make external content Apple.
        ContentLanguageExternalLyrics.select(identity,true,"netease:100002");
        vm.loadLyrics(item);Handler.drain();
        SongInfoPtr withoutOfficial=bindOfficialFixture(parser,APPLE,item,vm,fragment);
        expectOfficialRow(identity,"localized-response-gap");
        check("netease:100002".equals(ContentLanguageExternalLyricsUi.actualSource.apply(true)),
            "retained official availability never relabels external material as Apple");
        current.deallocate();current=withoutOfficial;
        Song next=new Song();next.title=item.title;next.artist=item.artist;next.album=item.album;next.queue=item.queue+1;
        vm.loadLyrics(next);
        check(!ContentLanguageLyricsHooks.appleOption(vm,current,true),
            "a new queue occurrence cannot inherit prior official-track evidence");
        check(!ContentLanguageExternalLyricsUi.currentSong.getAsBoolean(),
            "an old open picker is revoked by a genuine playback queue change");
        SongInfoPtr newQueue=bindOfficialFixture(parser,APPLE,next,vm,fragment);
        check(!ContentLanguageLyricsHooks.appleOption(vm,newQueue,true)
                &&!ContentLanguageLyricsHooks.appleOption(vm,newQueue,false),
            "external-only material on a new playback never fabricates either Apple candidate");
        SongInfoPtr emptyOfficial=bindOfficialFixture(parser,
            official.replace("<head>","<head><metadata>native-empty-track</metadata>"),next,vm,fragment);
        check(!ContentLanguageLyricsHooks.appleOption(vm,emptyOfficial,true)
                &&!ContentLanguageLyricsHooks.appleOption(vm,emptyOfficial,false),
            "advertised official languages with empty native content do not seed candidate evidence");
        emptyOfficial.deallocate();
        vm.loadLyrics(item);
        check(!ContentLanguageLyricsHooks.appleOption(vm,null,true),
            "returning to an old queue re-establishes official content rather than reviving a global sticky flag");
        Handler.drain();
        SongInfoPtr restored=bindOfficialFixture(parser,official,item,vm,fragment);
        expectOfficialRow(identity,"restored-after-new-evidence");
        current.deallocate();newQueue.deallocate();return restored;
    }
    private static SongInfoPtr cachedOfficialCandidateReloads(File root,String account,String official,
            ContentLanguageCache.Item identity,Song item,PlayerLyricsViewModel vm,PlayerLyricsViewFragment fragment)throws Exception{
        // Use a policy whose language is present in the original track. The
        // real cache intentionally retains an older document when a forced
        // replacement is incomplete for its requested localization policy.
        Bundle policy=new Bundle(),outer=new Bundle();policy.putLong("revision",2L);
        policy.putString("lyricTranslationLanguage","zh-Hans");outer.putBundle("contentLanguages",policy);
        ContentLanguageLyricsHooks.onConfig(outer);
        ContentLanguageLyricsHooks.ready(root,account,10L);
        JSONObject attributes=new JSONObject().put("ttml",official)
            .put("playParams",new JSONObject().put("id","official-row-cache-fixture"));
        JSONObject.documents.put("official-row-cache-response",new JSONObject().put("data",new org.json.JSONArray()
            .put(new JSONObject().put("id",identity.catalogId).put("type","syllable-lyrics").put("attributes",attributes))));
        ContentLanguageHostSource source=new ContentLanguageHostSource();source.response="official-row-cache-response";
        ContentLanguageCache.Outcome result=ContentLanguageLyricsHooks.rebuild(source,identity,true,true,t->true,
            new ContentLanguageCache.Ticket(account,"en-US",1,"official-row-cache"));
        check(result==ContentLanguageCache.Outcome.VERIFIED||result==ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE,
            "an authenticated original document with official translation reaches the real cache path");
        ContentLanguageExternalLyrics.select(identity,true,ContentLanguageExternalLyrics.APPLE);
        vm.loadLyrics(item);
        awaitApplied(vm,fragment,ContentLanguageExternalLyrics.APPLE);
        XposedBridge.invoke(d0.class.getDeclaredMethod("onClick",android.view.View.class),new d0(fragment),new android.view.View());
        expectOfficialRow(identity,"cached-original-bound");
        java.lang.reflect.Field field=ContentLanguageLyricsHooks.class.getDeclaredField("worker");field.setAccessible(true);
        java.util.concurrent.ScheduledExecutorService worker=(java.util.concurrent.ScheduledExecutorService)field.get(null);
        java.util.concurrent.CountDownLatch entered=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Future<?> blocked=worker.submit(()->{
            entered.countDown();
            try{if(!release.await(8,TimeUnit.SECONDS))throw new AssertionError("cache reload gate timed out");}
            catch(InterruptedException error){Thread.currentThread().interrupt();throw new AssertionError(error);}
        });
        check(entered.await(2,TimeUnit.SECONDS),"cache worker is held before the replacement native parse");
        try{
            ContentLanguageExternalLyrics.select(identity,true,"netease:100002");
            vm.loadLyrics(item);
            expectOfficialRow(identity,"cached-reload-pending");
            SongInfoPtr old=fragment.a1;fragment.a1=null;
            expectOfficialRow(identity,"cached-null-pointer");
            check(ContentLanguageExternalLyricsUi.actualSource.apply(true).isEmpty(),
                "cache loading with no displayed pointer never claims an applied source");
            fragment.a1=old;
        }finally{release.countDown();blocked.get(3,TimeUnit.SECONDS);}
        awaitApplied(vm,fragment,"netease:100002");
        expectOfficialRow(identity,"cached-external-bound");
        check("netease:100002".equals(ContentLanguageExternalLyricsUi.actualSource.apply(true)),
            "cached external translation stays external while its official alternative remains available");
        ContentLanguageExternalLyrics.select(identity,true,ContentLanguageExternalLyrics.APPLE);
        vm.loadLyrics(item);
        expectOfficialRow(identity,"cached-switch-back-pending");
        awaitApplied(vm,fragment,ContentLanguageExternalLyrics.APPLE);
        expectOfficialRow(identity,"cached-official-restored");
        return fragment.a1;
    }
    private static void awaitApplied(PlayerLyricsViewModel vm,PlayerLyricsViewFragment fragment,String source)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
        while(System.nanoTime()<deadline){
            Handler.drain();
            if(source.equals(ContentLanguageLyricsHooks.actualSource(vm,fragment.a1,true)))return;
            Thread.sleep(10);
        }
        throw new AssertionError("expected exact bound source from cached reader: "+source
            +" actual="+ContentLanguageLyricsHooks.actualSource(vm,fragment.a1,true)
            +" pointerPresent="+(fragment.a1!=null)
            +" cacheReads="+ContentLanguageLyricsHooks.status().getLong("cacheReads",0)
            +" state="+ContentLanguageLyricsHooks.status().getString("state","")
            +" failure="+ContentLanguageLyricsHooks.status().getString("failure",""));
    }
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
        check("APPLYING".equals(ContentLanguageExternalLyrics.requestState(identity,true).phase),
            "parser content acceptance alone cannot complete a user request before native identity binding");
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
        check("APPLIED".equals(ContentLanguageExternalLyrics.requestState(identity,true).phase),
            "the identity-bound real native provider completes the same manual request");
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
        check(ContentLanguageExternalLyricsUi.currentSong.getAsBoolean()
                &&"netease:100002".equals(ContentLanguageExternalLyricsUi.actualSource.apply(true)),
            "6.5.3 source rows receive the exact native-applied provider callback");
        check(!ContentLanguageExternalLyricsUi.appleAvailable.apply(true)
                &&!ContentLanguageExternalLyricsUi.appleAvailable.apply(false),
            "external tracks never become fake Apple candidates in either independent source list");
        check(!ContentLanguageExternalLyricsUi.actualSource.apply(false).isEmpty(),
            "safe whole-line pronunciation has its own native-confirmed source independently of translation");
        ContentLanguageExternalLyrics.select(identity,true,"qq:001QQQTEST00000");
        check("netease:100002".equals(ContentLanguageExternalLyricsUi.actualSource.apply(true)),
            "saving another preference does not claim it is already applied to the current pointer");
        String other=APPLE.replace("こんにちは","無関係").replace("世界です","違う歌").replace("さようなら","別の曲");
        SongInfoPtr foreign=parser.songInfoFromTTML(other);
        check(!foreign.get().data.contains("<translations>"),
            "unrelated host lyric text cannot inherit the preceding external translation");
        foreign.deallocate();
        check("FAILED".equals(ContentLanguageExternalLyrics.requestState(identity,true).phase)
                &&"qq:001QQQTEST00000".equals(ContentLanguageExternalLyrics.selected(identity,true)),
            "an unrelated manual QQ choice fails explicitly and never silently changes its saved provider");
        ContentLanguageExternalLyrics.select(identity,true,"netease:100002");
        Handler.drain();
        String unsupported=APPLE.replace("<head></head>",
            "<head><metadata>reject-external-aux</metadata></head>");
        SongInfoPtr recovered=parser.songInfoFromTTML(unsupported);
        check(recovered!=null&&!recovered.dead&&!recovered.get().data.contains("<translations>"),
            "an Apple native parser that rejects sidecar returns the untouched official original");
        recovered.deallocate();
        check("FAILED".equals(ContentLanguageExternalLyrics.requestState(identity,true).phase)
                &&ContentLanguageExternalLyrics.requestState(identity,true).reasonCode.startsWith("NATIVE_"),
            "native parser rejection produces an explicit terminal request failure");
        ContentLanguageExternalLyrics.select(identity,true,"netease:100002");
        // A same-song load revokes the old parse but the picker follows the
        // new current pointer after native catalog/queue assignment.
        vm.loadLyrics(item);
        check(ContentLanguageExternalLyricsUi.actualSource.apply(true).isEmpty(),
            "an old pointer loses its source mark while its replacement is still unconfirmed");
        SongInfoPtr refreshed=parser.songInfoFromTTML(APPLE);
        refreshed.get().setAdamId(123);refreshed.get().setQueueId(7);
        vm.lyrics.setValue(new kotlin.Pair<>(refreshed,null));
        XposedBridge.invoke(update,fragment,refreshed);
        check(ContentLanguageExternalLyricsUi.currentSong.getAsBoolean()
                &&"netease:100002".equals(ContentLanguageExternalLyricsUi.actualSource.apply(true)),
            "the open source picker survives same-song owner replacement and reads the new pointer");
        injected.deallocate();injected=refreshed;
        String official=APPLE.replace("<head></head>","<head><metadata><iTunesMetadata xmlns=\""+
            ContentLanguageExternalLyricsDocument.ITUNES+"\"><translations><translation xml:lang=\"zh-Hans\">"+
            "<text for=\"A1\">官方示例</text></translation></translations></iTunesMetadata></metadata></head>");
        ContentLanguageExternalLyrics.select(identity,true,ContentLanguageExternalLyrics.APPLE);
        vm.loadLyrics(item);
        SongInfoPtr restoredOfficial=parser.songInfoFromTTML(official);
        check(restoredOfficial.get().getTranslation().isEmpty(),
            "probing an independent original baseline never changes an unbound host pointer's selection");
        check(!ContentLanguageLyricsHooks.appleOption(vm,null,true),
            "an unbound parser result alone cannot publish a verified official candidate");
        restoredOfficial.get().setAdamId(123);restoredOfficial.get().setQueueId(7);
        vm.lyrics.setValue(new kotlin.Pair<>(restoredOfficial,null));
        XposedBridge.invoke(update,fragment,restoredOfficial);
        check("zh-Hans".equals(restoredOfficial.get().getTranslation())
                &&ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyricsUi.actualSource.apply(true)),
            "choosing Apple selects an existing official language after binding even when policy language differs");
        check(ContentLanguageExternalLyricsUi.appleAvailable.apply(true)
                &&!ContentLanguageExternalLyricsUi.appleAvailable.apply(false),
            "a nonempty official translation does not fabricate an official pronunciation option");
        check(restoredOfficial.get().data.contains("官方示例")
                &&restoredOfficial.get().data.substring(restoredOfficial.get().data.indexOf("<body")).equals(
                    official.substring(official.indexOf("<body"))),
            "switching translation to Apple preserves its original track and body while pronunciation stays independent");
        injected.deallocate();injected=restoredOfficial;
        injected=officialCandidateReloads(official,identity,item,vm,fragment,parser,injected);
        // A default AUTO policy must select a genuinely nonempty Apple track
        // even when an already-downloaded external result scores higher and
        // Apple's language differs from the host configuration.
        ContentLanguageExternalLyrics.select(identity,true,ContentLanguageExternalLyrics.AUTO);
        vm.loadLyrics(item);
        SongInfoPtr autoOfficial=bindOfficialFixture(parser,official,item,vm,fragment);
        check(!ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageLyricsHooks.actualSource(vm,autoOfficial,true)),
            "AUTO must not substitute an Apple zh-Hans sidecar when this synthetic host requested en-US");
        check(ContentLanguageExternalLyricsUi.appleAvailable.apply(true),
            "AUTO Apple selection retains the original official source card");
        injected.deallocate();injected=autoOfficial;
        independentCachedAxes(account,identity,item,vm,fragment);
        Song broken=new Song();broken.fixtureIdentityFailure=true;
        vm.loadLyrics(broken);
        check(!ContentLanguageExternalLyricsUi.currentSong.getAsBoolean()
                &&ContentLanguageExternalLyricsUi.actualSource.apply(true).isEmpty(),
            "a failing new-song identity getter revokes the old source before identity inspection");
        Song unsupportedSong=new Song();unsupportedSong.custom=true;
        vm.loadLyrics(unsupportedSong);
        check(!ContentLanguageExternalLyricsUi.currentSong.getAsBoolean()
                &&ContentLanguageExternalLyricsUi.actualSource.apply(true).isEmpty(),
            "an unsupported new song revokes the preceding song's picker and selected source");
        injected.deallocate();
        injected=cachedOfficialCandidateReloads(new File(args[0]),account,official,identity,item,vm,fragment);
        ContentLanguageLyricsHooks.invalidateAccount();
        check(!ContentLanguageLyricsHooks.appleOption(vm,injected,true)
                &&!ContentLanguageLyricsHooks.appleOption(vm,null,false),
            "account invalidation withdraws official availability including null-pointer windows");
        check("en-US".equals(vm.getCurrentSystemLyricsLanguage()),
            "signing out immediately revokes this ViewModel's injected-language binding");
        injected.deallocate();parser.deallocate();
        System.out.println("Host-owned native TTML and translation menu: "+checks+
            " assertions passed (synthetic Apple parser and ViewModel)");
    }
}
