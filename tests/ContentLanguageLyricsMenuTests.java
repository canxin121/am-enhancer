package cn.cxits.amenhancer;

import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import com.apple.android.mediaservices.javanative.common.StringVector.StringVectorNative;
import com.apple.android.music.model.PlaybackItem;
import com.apple.android.music.model.Song;
import com.apple.android.music.playback.util.LocaleUtil;
import com.apple.android.music.player.fragment.PlayerLyricsViewFragment;
import com.apple.android.music.player.fragment.d0;
import com.apple.android.music.player.viewmodel.PlayerLyricsViewModel;
import com.apple.android.music.ttml.javanative.model.SongInfo;
import com.apple.android.music.utils.AppSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Audited native menu query/callback relationships with synthetic host classes.
 * The enabled gate is exercised before callbacks, including reopening after hide.
 * No host implementation, real lyric material, device or playback is used.
 */
public final class ContentLanguageLyricsMenuTests {
    private static final String ACCOUNT = ContentLanguageCache.digest("lyrics-menu-account");
    private static int checks;
    private static void check(boolean value, String message) {
        checks++; if (!value) throw new AssertionError(message);
    }
    private static void equal(Object expected, Object actual, String message) {
        check(Objects.equals(expected, actual), message + " expected=" + expected + " actual=" + actual);
    }
    private static Bundle configuration() {
        Bundle content = new Bundle(); content.putLong("revision", 1);
        content.putString("contentLanguage", "zh-Hans"); content.putString("lyricTranslationLanguage", "zh-Hans");
        content.putString("lyricSelectionMode", "automatic");
        Bundle state = new Bundle(); state.putBundle("contentLanguages", content); return state;
    }
    private static void document(String token, String catalog, String language, boolean translated, boolean pronounced, boolean rejected) {
        String raw = "<tt><body><p begin='0s' end='1s'>Synthetic menu material</p></body><metadata>unified-source-"
            + language + (translated ? " menu-translation-zh-only" : " unified-no-translation")
            + (pronounced ? "" : " menu-no-pronunciation") + (rejected ? " menu-selection-rejected" : "") + "</metadata></tt>";
        JSONObject attributes = new JSONObject().put("ttml", raw).put("ttmlLocalizations", raw);
        JSONObject.documents.put(token, new JSONObject().put("data", new JSONArray().put(
            new JSONObject().put("id", catalog).put("type", "syllable-lyrics").put("attributes", attributes))));
    }
    private static final class Ready {
        final Song song = new Song();
        final PlayerLyricsViewModel vm = new PlayerLyricsViewModel();
        final PlayerLyricsViewFragment fragment = new PlayerLyricsViewFragment(vm);
        final ContentLanguageHostSource source = new ContentLanguageHostSource();
    }
    private static Ready acquire(String token, String catalog, long persistent, String language,
                                 boolean translated, boolean pronounced) throws Exception {
        return acquire(token, catalog, persistent, language, translated, pronounced, false);
    }
    private static Ready acquire(String token, String catalog, long persistent, String language,
                                 boolean translated, boolean pronounced, boolean rejected) throws Exception {
        Ready ready = new Ready(); ready.song.id = catalog; ready.song.persistent = persistent;
        ready.song.queue = persistent + 1000; ready.song.title = "Synthetic menu song " + catalog;
        document(token, catalog, language, translated, pronounced, rejected); ready.source.response = token;
        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("loadLyrics", PlaybackItem.class), ready.vm, ready.song);
        ContentLanguageCache.Item item = new ContentLanguageCache.Item("library:" + persistent, catalog, "", true, false,
            ready.song.title, ready.song.artist, ready.song.album);
        Method observed = ContentLanguageLyricsHooks.class.getDeclaredMethod("observedCurrent", ContentLanguageCache.Item.class, String.class);
        observed.setAccessible(true); String key = ContentLanguageLyricsHooks.selectionKey();
        ContentLanguageCache.Guard guard = ticket -> {
            try { return (Boolean) observed.invoke(null, item, key); }
            catch (Exception error) { throw new AssertionError(error); }
        };
        ContentLanguageCache.Outcome result = ContentLanguageLyricsHooks.rebuild(ready.source, item, false, true, guard,
            new ContentLanguageCache.Ticket(ACCOUNT, "lyrics-only", 1, "synthetic-menu"));
        equal(translated && pronounced && !rejected ? ContentLanguageCache.Outcome.VERIFIED : ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE,
            result, "menu setup retains independently available official material");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (ready.vm.mapped == 0 && System.nanoTime() < deadline) { Handler.drain(); Thread.sleep(5); }
        Handler.drain(); check(ready.vm.mapped > 0, "menu setup receives current acquired pointer");
        bindCurrent(ready); return ready;
    }
    private static SongInfo.SongInfoPtr pointer(Ready ready) {
        return (SongInfo.SongInfoPtr) ((kotlin.Pair<?, ?>) ready.vm.lyrics.getValue()).getFirst();
    }
    private static void bindCurrent(Ready ready) throws Exception {
        XposedBridge.invoke(PlayerLyricsViewFragment.class.getMethod("R2", SongInfo.SongInfoPtr.class), ready.fragment, pointer(ready));
    }
    private static void open(PlayerLyricsViewFragment fragment) {
        // Explicit dispatch models Xposed interception, also for nested calls to the same method.
        try { XposedBridge.invoke(d0.class.getDeclaredMethod("onClick", View.class), new d0(fragment), new View()); }
        catch (RuntimeException error) { throw error; }
        catch (Exception error) { throw new RuntimeException(error); }
    }
    private static void outsideScope(PlayerLyricsViewModel vm, String stage) {
        equal(null, d0.fixtureScript("ja-Latn", "ko-Latn"), stage + ": script lookup remains the system lookup outside menu scope");
        equal("en-US", vm.getCurrentSystemLyricsLanguage(), stage + ": VM getter retains the host language outside menu scope");
    }
    private static void hostOwnedPopupWithoutModuleSelection(Ready ready)throws Exception{
        bindCurrent(ready);
        java.lang.reflect.Field projections=ContentLanguageLyricsHooks.class.getDeclaredField("pointers");
        projections.setAccessible(true);
        ((java.util.List<?>)projections.get(null)).clear();
        int before=ContentLanguageExternalLyricsUi.installed;
        open(ready.fragment);
        equal(before+1,ContentLanguageExternalLyricsUi.installed,
            "Apple-owned lyric pointer without module-sidecar projection still has source chooser");
        equal(2,ready.fragment.g1.sourceRows,
            "two external source rows exist even if the host lacks a translation language");
        bindCurrent(ready);
    }
    private static void toggleRoundTrip(Ready ready) {
        ready.fragment.fixtureBindMenuObservers();
        check(Boolean.TRUE.equals(ready.vm.pronunciationAvailable.getValue()), "setup has real native pronunciation availability");
        check(Boolean.FALSE.equals(ready.vm.translationAvailable.getValue()), "setup has no target translation");
        outsideScope(ready.vm, "before opening menu");
        int requests = ready.source.calls, preferenceWrites = AppSharedPreferences.pronunciationWrites;
        int translationWrites = AppSharedPreferences.writes;
        SongInfo.SongInfoPtr initial = pointer(ready);
        int inserts=ContentLanguageExternalLyricsUi.installed;
        open(ready.fragment);
        equal(inserts+1,ContentLanguageExternalLyricsUi.installed,
            "trusted native popup adds the source chooser without replacing host controls");
        check(ready.fragment.g1!=null&&ready.fragment.g1.sourceRows==2,
            "translation and pronunciation source actions are added to the native popup");
        equal(ready.song.id,ContentLanguageExternalLyricsUi.lastSong,
            "source selection is bound to the current verified catalog song");
        check(ready.fragment.fixtureMenu.pronunciation.isEnabled(),
            "available source pronunciation enables the actual native menu despite a different system script");
        check(!ready.fragment.fixtureMenu.translation.isEnabled(), "missing translation remains disabled independently");
        equal("ja-Latn", ready.fragment.fixturePronunciationTarget, "menu queries the selected source-bound romanization");
        equal("", ready.fragment.fixtureTranslationTarget, "missing managed translation cannot fall back to unrelated native material");
        check(!ready.fragment.fixtureMenu.translation.performClick()
                && ready.fragment.fixtureMenu.translation.callbacks == 0 && AppSharedPreferences.writes == translationWrites,
            "disabled translation item cannot run a callback or write a preference");
        equal(preferenceWrites, AppSharedPreferences.pronunciationWrites, "menu construction alone does not change native selection");
        check(ready.fragment.fixtureMenu.pronunciation.performClick(), "enabled native hide item dispatches its callback");
        check(!Boolean.TRUE.equals(ready.vm.pronunciationSelected.getValue()) && !ready.fragment.i0.e,
            "native callback and selected observer hide pronunciation without a replacement lyric result");
        check(Boolean.TRUE.equals(ready.vm.pronunciationAvailable.getValue()), "hiding does not discard material availability");
        equal(preferenceWrites + 1, AppSharedPreferences.pronunciationWrites, "hide goes through the native preference setter exactly once");
        open(ready.fragment);
        check(ready.fragment.fixtureMenu.pronunciation.isEnabled(), "reopened show-pronunciation item remains enabled while pronunciation is hidden");
        equal("show pronunciation", ready.fragment.fixtureMenu.pronunciation.title, "reopened menu offers show rather than hide");
        check(!ready.fragment.fixtureMenu.translation.isEnabled(), "reopening cannot manufacture missing translation material");
        check(ready.fragment.fixtureMenu.pronunciation.performClick(), "enabled native show item can be clicked again");
        check(Boolean.TRUE.equals(ready.vm.pronunciationSelected.getValue()) && ready.fragment.i0.e,
            "show callback and native observer restore pronunciation");
        equal(preferenceWrites + 2, AppSharedPreferences.pronunciationWrites, "round trip makes only the two user-requested preference writes");
        equal(initial, pointer(ready), "native menu toggle does not copy or replace the verified lyric pointer");
        equal(requests, ready.source.calls, "hide, reopen and show require no new acquisition");
        outsideScope(ready.vm, "after hide/show round trip");
    }
    private static void scopes(Ready primary, Ready nested) throws Exception {
        bindCurrent(primary); bindCurrent(nested);
        final PlayerLyricsViewModel foreignVm = new PlayerLyricsViewModel();
        String[] probes = new String[3];
        primary.fragment.fixtureDuringMenu = () -> {
            probes[0] = primary.vm.getCurrentSystemLyricsLanguage();
            probes[1] = foreignVm.getCurrentSystemLyricsLanguage();
            probes[2] = d0.fixtureScript("zh-Hani");
        };
        open(primary.fragment); primary.fragment.fixtureDuringMenu = null;
        equal("", probes[0], "missing-material decision is scoped to its exact trusted VM");
        equal("en-US", probes[1], "another VM inside the call stack retains its native language");
        equal("zh-Hani", probes[2], "unrelated candidate vector is not forced to an absent pronunciation key");
        outsideScope(primary.vm, "after qualified probes");
        StringVectorNative borrowed = new StringVectorNative("ja-Latn", "ko-Latn");
        try {
            primary.fragment.fixtureDuringMenu = () -> {
                equal("ja-Latn", LocaleUtil.matchToSystemLyricsScript(borrowed), "scoped utility selects from a borrowed native vector");
                check(!borrowed.dead && borrowed.size() == 2, "menu hook leaves the borrowed vector alive for its owner");
            };
            open(primary.fragment);
        } finally { primary.fragment.fixtureDuringMenu = null; borrowed.deallocate(); }

        primary.fragment.fixtureDuringMenu = () -> {
            open(nested.fragment);
            equal("ko-Latn", nested.fragment.fixturePronunciationTarget, "nested trusted Korean menu uses its own source");
            equal("", primary.vm.getCurrentSystemLyricsLanguage(), "return from nested menu restores outer VM scope");
            equal("ja-Latn", d0.fixtureScript("ja-Latn", "ko-Latn"), "return from nested menu restores outer pronunciation scope");
        };
        open(primary.fragment); primary.fragment.fixtureDuringMenu = null;
        check(nested.fragment.fixtureMenu.translation.isEnabled() && nested.fragment.fixtureMenu.pronunciation.isEnabled(),
            "native material queries independently enable both available targets");
        equal("zh-Hans", nested.fragment.fixtureTranslationTarget,
            "reading translation enables the menu even when native en-US has no material");
        equal("ja-Latn", primary.fragment.fixturePronunciationTarget, "nested menu cannot leave Korean selection in the outer menu");

        PlayerLyricsViewFragment untrusted = new PlayerLyricsViewFragment(foreignVm);
        untrusted.a1 = primary.fragment.a1;
        primary.fragment.fixtureDuringMenu = () -> {
            open(untrusted);
            equal(null, untrusted.fixturePronunciationTarget, "nested untrusted pointer/VM must mask rather than inherit outer scope");
            equal("en-US", untrusted.fixtureTranslationTarget, "nested untrusted menu keeps the host getter");
            equal("ja-Latn", d0.fixtureScript("ja-Latn", "ko-Latn"), "outer scope returns after an untrusted nested frame");
        };
        open(primary.fragment); primary.fragment.fixtureDuringMenu = null;
        check(!untrusted.fixtureMenu.pronunciation.isEnabled(), "borrowed pointer cannot enable another VM's menu");

        nested.fragment.fixtureThrowMenu = true;
        primary.fragment.fixtureDuringMenu = () -> {
            boolean threw = false;
            try { open(nested.fragment); } catch (IllegalStateException expected) { threw = true; }
            check(threw, "nested synthetic menu failure reaches its caller");
            equal("ja-Latn", d0.fixtureScript("ja-Latn", "ko-Latn"), "nested exception restores the outer pronunciation scope");
            equal("", primary.vm.getCurrentSystemLyricsLanguage(), "nested exception restores the outer language scope");
        };
        open(primary.fragment); primary.fragment.fixtureDuringMenu = null; nested.fragment.fixtureThrowMenu = false;
        primary.fragment.fixtureThrowMenu = true;
        boolean threw = false;
        try { open(primary.fragment); } catch (IllegalStateException expected) { threw = true; }
        primary.fragment.fixtureThrowMenu = false;
        check(threw, "top-level menu construction failure is not swallowed");
        outsideScope(primary.vm, "after throwing menu");

        SongInfo.SongInfoPtr current = primary.fragment.a1;
        primary.fragment.fixtureDuringMenu = () -> primary.fragment.a1 = nested.fragment.a1;
        open(primary.fragment); primary.fragment.fixtureDuringMenu = null;
        equal(null, primary.fragment.fixturePronunciationTarget, "changing the pointer during construction invalidates the captured scope");
        equal("en-US", primary.fragment.fixtureTranslationTarget, "changed pointer cannot borrow the original VM's language override");
        primary.fragment.a1 = current;
        open(primary.fragment);
        check(primary.fragment.fixtureMenu.pronunciation.isEnabled(), "a fresh valid menu frame still works after prior cancellation");
        outsideScope(primary.vm, "after pointer change");

        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"), primary.vm);
        open(primary.fragment);
        equal(null, primary.fragment.fixturePronunciationTarget, "cleared owner cannot receive a source override from retained native bytes");
        check(!primary.fragment.fixtureMenu.pronunciation.isEnabled(), "stale owner cannot enable a menu from an obsolete association");
        outsideScope(primary.vm, "after stale owner");
    }
    private static void unmanagedMenu() {
        PlayerLyricsViewModel vm = new PlayerLyricsViewModel();
        PlayerLyricsViewFragment fragment = new PlayerLyricsViewFragment(vm);
        SongInfo.SongInfoNative song = new SongInfo.SongInfoNative("unified-source-ja");
        song.setAdamId(999); song.setQueueId(999); SongInfo.SongInfoPtr pointer = new SongInfo.SongInfoPtr(song);
        fragment.a1 = pointer;
        String system = LocaleUtil.fixtureSystemScript; LocaleUtil.fixtureSystemScript = "ja-Latn";
        int writes = AppSharedPreferences.pronunciationWrites + AppSharedPreferences.writes;
        try {
            open(fragment);
            equal("ja-Latn", fragment.fixturePronunciationTarget, "unmanaged pointer retains the successful native script match");
            equal("en-US", fragment.fixtureTranslationTarget, "unmanaged pointer retains the native language getter");
            check(fragment.fixtureMenu.pronunciation.isEnabled() && fragment.fixtureMenu.translation.isEnabled(),
                "unmanaged host availability is passed through without requiring module provenance");
            equal(writes, AppSharedPreferences.pronunciationWrites + AppSharedPreferences.writes,
                "unmanaged passthrough never writes native selection preferences");
        } finally { LocaleUtil.fixtureSystemScript = system; pointer.deallocate(); song.deallocate(); }
    }
    private static void rejectedMenu(Ready ready) {
        SongInfo.SongInfoNative song = pointer(ready).get();
        check(song.hasPronunciation("ja-Latn") && song.hasTranslation("zh-Hans"),
            "rejection fixture still advertises both targets; missing material is not the cause");
        check(Boolean.FALSE.equals(ready.vm.pronunciationAvailable.getValue())
                && Boolean.FALSE.equals(ready.vm.translationAvailable.getValue()),
            "real Native.select records the unsuccessful setters independently of advertised keys");
        String system = LocaleUtil.fixtureSystemScript; LocaleUtil.fixtureSystemScript = "ja-Latn";
        int writes = AppSharedPreferences.pronunciationWrites + AppSharedPreferences.writes;
        try {
            equal("ja-Latn", d0.fixtureScript("ja-Latn"), "unscoped native matcher would accept the advertised rejected target");
            open(ready.fragment);
            equal(null, ready.fragment.fixturePronunciationTarget, "managed rejected pronunciation is suppressed even when native locale matching succeeds");
            equal("", ready.fragment.fixtureTranslationTarget, "managed rejected translation cannot be revived by a true native hasTranslation");
            check(!ready.fragment.fixtureMenu.pronunciation.isEnabled() && !ready.fragment.fixtureMenu.translation.isEnabled(),
                "managed selection rejection leaves both corresponding menu items disabled");
            check(!ready.fragment.fixtureMenu.pronunciation.performClick() && !ready.fragment.fixtureMenu.translation.performClick(),
                "rejected-material items cannot dispatch either native callback");
            equal(writes, AppSharedPreferences.pronunciationWrites + AppSharedPreferences.writes,
                "rejected-material clicks cannot change native preferences");
        } finally { LocaleUtil.fixtureSystemScript = system; }
    }
    private static void nativeToggleFeedback(Ready ready)throws Exception {
        bindCurrent(ready);ready.fragment.fixtureBindMenuObservers();open(ready.fragment);
        android.widget.PopupWindow popup=ready.fragment.g1;
        Class<?> pron=com.apple.android.music.player.fragment.f0.class;
        Class<?> trans=com.apple.android.music.player.fragment.g0.class;
        Method p=pron.getMethod("invoke",Object.class),t=trans.getMethod("invoke",Object.class);
        check(XposedBridge.hooks.containsKey(p)&&XposedBridge.hooks.containsKey(t),
            "both real 6.5 user callback signatures have optional feedback observers");
        int before=ContentLanguageExternalLyricsUi.nativeToggles,off=ContentLanguageExternalLyricsUi.nativeToggleOffs;
        ready.vm.pronunciationSelected.setValue(false);
        XposedBridge.invoke(p,new com.apple.android.music.player.fragment.f0(ready.fragment,popup),new Object());
        equal(before,ContentLanguageExternalLyricsUi.nativeToggles,
            "an arbitrary Function.invoke argument cannot fabricate a user View click");
        ready.vm.pronunciationSelected.setValue(false);
        com.apple.android.music.player.fragment.f0 pronunciation=
            new com.apple.android.music.player.fragment.f0(ready.fragment,popup);
        int writes=AppSharedPreferences.pronunciationWrites;
        XposedBridge.invoke(p,pronunciation,new View());
        equal(before+1,ContentLanguageExternalLyricsUi.nativeToggles,
            "a real off-to-on pronunciation click immediately reaches feedback");
        check(ContentLanguageExternalLyricsUi.togglePopup==popup&&!ContentLanguageExternalLyricsUi.toggleTranslation
                &&popup.dismissed,"feedback retains the clicked popup context after native dismissal");
        check(pronunciation.calls==1&&AppSharedPreferences.pronunciationWrites==writes+1
                &&Boolean.TRUE.equals(ready.vm.pronunciationSelected.getValue()),
            "feedback observation neither replaces nor duplicates the native callback");
        XposedBridge.invoke(p,pronunciation,new View());
        equal(before+1,ContentLanguageExternalLyricsUi.nativeToggles,
            "turning pronunciation off does not announce a loading request");
        equal(off+1,ContentLanguageExternalLyricsUi.nativeToggleOffs,
            "turning pronunciation off cancels only its pending feedback session");
        AppSharedPreferences.setLyricsTranslationSelected(true);
        equal(before+1,ContentLanguageExternalLyricsUi.nativeToggles,
            "programmatic preference writes are not misidentified as a user click");
        ready.vm.pronunciationSelected.setValue(false);pronunciation.fixtureFailure=true;
        try{XposedBridge.invoke(p,pronunciation,new View());throw new AssertionError("callback failure must propagate");}
        catch(IllegalStateException expected){}
        equal(before+1,ContentLanguageExternalLyricsUi.nativeToggles,
            "a failing native callback never starts a false loading request");
        pronunciation.fixtureFailure=false;
        XposedBridge.invoke(p,pronunciation,new View());
        equal(before+2,ContentLanguageExternalLyricsUi.nativeToggles,
            "a failed callback clears its scope before the next valid click");
        ready.vm.translationSelected.setValue(false);
        com.apple.android.music.player.fragment.g0 unrelated=
            new com.apple.android.music.player.fragment.g0(ready.fragment,popup,1);
        XposedBridge.invoke(t,unrelated,new View());
        equal(before+2,ContentLanguageExternalLyricsUi.nativeToggles,
            "the unrelated merged-lambda branch is excluded even with plausible field types");
        com.apple.android.music.player.fragment.g0 translation=
            new com.apple.android.music.player.fragment.g0(ready.fragment,popup,0);
        XposedBridge.invoke(t,translation,new View());
        check(ContentLanguageExternalLyricsUi.nativeToggles==before+3
                &&ContentLanguageExternalLyricsUi.toggleTranslation,
            "translation off-to-on receives its independent request feedback");
        XposedBridge.invoke(t,translation,new View());
        equal(before+3,ContentLanguageExternalLyricsUi.nativeToggles,
            "translation closing does not create feedback for a load that was not requested");
        check(ContentLanguageExternalLyricsUi.nativeToggleOffs==off+2&&ContentLanguageExternalLyricsUi.toggleTranslation,
            "translation closing cancels its own axis without creating a new request");
    }
    public static void main(String[] args) throws Exception {
        ContentLanguageLyricsHooks.install(ContentLanguageLyricsMenuTests.class.getClassLoader());
        ContentLanguageLyricsHooks.onConfig(configuration());
        ContentLanguageLyricsHooks.ready(Paths.get(args[0]).toFile(), ACCOUNT, 10);
        Ready primary = acquire("menu-ja", "123", 91, "ja", false, true);
        toggleRoundTrip(primary);
        hostOwnedPopupWithoutModuleSelection(primary);
        Ready nested = acquire("menu-ko", "456", 92, "ko", true, true);
        nativeToggleFeedback(nested);
        scopes(primary, nested);
        unmanagedMenu();
        Ready absent = acquire("menu-absent", "789", 93, "ja", false, false);
        int writes = AppSharedPreferences.pronunciationWrites;
        open(absent.fragment);
        check(!absent.fragment.fixtureMenu.pronunciation.isEnabled() && !absent.fragment.fixtureMenu.translation.isEnabled(),
            "menu scope never enables officially absent material");
        check(!absent.fragment.fixtureMenu.pronunciation.performClick() && AppSharedPreferences.pronunciationWrites == writes,
            "disabled missing-material callback cannot change native selection");
        Ready rejected = acquire("menu-rejected", "987", 94, "ja", true, true, true);
        rejectedMenu(rejected);
        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"), nested.vm);
        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"), absent.vm);
        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"), rejected.vm);
        System.out.println("Native lyric menu scope: " + checks + " assertions; synthetic callbacks and enabled gates, no device acceptance");
    }
}
