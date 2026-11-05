package cn.cxits.amenhancer;

import com.apple.android.music.ttml.javanative.model.SongInfo.SongInfoNative;
import com.apple.android.music.ttml.javanative.model.SongInfo.SongInfoPtr;

/** Synthetic native-state regressions. These exercise production provenance
 * checks, not Apple's parser/renderer, and make no device-validation claim. */
public final class ContentLanguageLyricsNativeSourceTests {
    private static int checks;
    private static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    private static SongInfoNative owned(String data){
        SongInfoNative song=new SongInfoNative(data);
        ContentLanguageLyricsNative.registerPointer(new SongInfoPtr(song));
        return song;
    }
    private static void selectionFailureReasons(ContentLanguageLyricsNative api)throws Exception{
        SongInfoNative song=owned("native-track-content");
        ContentLanguageLyricsNative.TrackSelection applied=
            ContentLanguageLyricsNative.selectPronunciationResult(song,"en-Latn",null);
        check(applied.accepted&&applied.proof!=null&&applied.failure.isEmpty(),
            "a successful native selection returns its immutable receipt without a failure");
        check("NATIVE_TRACK_MISSING".equals(ContentLanguageLyricsNative.selectPronunciationResult(
                song,"ja-Latn",null).failure),
            "an unavailable track has an explicit failure instead of a silent official fallback");
        check("NATIVE_SELECTION_REJECTED".equals(ContentLanguageLyricsNative.selectPronunciationResult(
                owned("native-track-content native-pronunciation-rejected"),"en-Latn",null).failure),
            "a native false result produces a bounded rejection reason");
        check("NATIVE_SELECTION_REJECTED".equals(ContentLanguageLyricsNative.selectPronunciationResult(
                owned("native-track-content native-pronunciation-throws"),"en-Latn",null).failure),
            "native exception text cannot leak through the failure feedback");
        check("NATIVE_CONTENT_UNVERIFIED".equals(ContentLanguageLyricsNative.selectPronunciationResult(
                owned("native-empty-track"),"en-Latn",null).failure),
            "setter success with no visible native content is reported as unverified");
        song.fixturePronunciationText="different native reading";
        ContentLanguageLyricsNative.TrackSelection changed=
            ContentLanguageLyricsNative.selectPronunciationResult(song,"en-Latn",applied.proof);
        check(!changed.accepted&&changed.proof==null&&"NATIVE_CONTENT_CHANGED".equals(changed.failure),
            "rebind cannot replace the expected provider content and explains rejection");
        ContentLanguageLyricsNative.release(song.fixturePointer);
        check("POINTER_UNAVAILABLE".equals(ContentLanguageLyricsNative.selectPronunciationResult(
                song,"en-Latn",null).failure),
            "a retired pointer reports lyric lifetime loss, not a fabricated change of song");
        check(ContentLanguageLyricsNative.selectTrackResult(owned("native-track-content"),true,"fr").accepted,
            "a reliable translation remains independently selectable");
        check("NATIVE_SELECTION_REJECTED".equals(ContentLanguageLyricsNative.selectTrackResult(
                owned("native-track-content reject"),true,"fr").failure),
            "translation setter failures also have explicit non-content feedback");
        ContentLanguageLyricsNative.Choice independent=api.select(
            owned("native-track-content native-pronunciation-throws"),
            new ContentLanguageLyricsPolicy.Selection("fr","","en-US","Latn","host","host"));
        check(independent.translationAvailable&&!independent.pronunciationAvailable
                &&"SELECTION_REJECTED".equals(independent.pronunciationStatus),
            "a pronunciation setter exception is isolated from a successfully selected translation");
    }
    public static void main(String[] args)throws Exception{
        ClassLoader loader=ContentLanguageLyricsNativeSourceTests.class.getClassLoader();
        ContentLanguageLyricsNative api=new ContentLanguageLyricsNative(loader);
        try{SongInfoNative.class.getMethod("getPronunciation");throw new AssertionError("fixture invents absent native getter");}
        catch(NoSuchMethodException expected){checks++;}
        check(SongInfoNative.class.getMethod("address").getDeclaringClass()!=SongInfoNative.class,
            "native address is inherited, matching the audited JavaCPP boundary");
        ContentLanguageLyricsHooks.installNativeTrackObservers(loader);
        check(!ContentLanguageLyricsNative.visibleText("\u2060\u200D\uFEFF\u00AD"),
            "format characters alone never prove a visible official track");
        check(!ContentLanguageLyricsNative.visibleText("<span>&#x2060;&#8288;&#xA0;&emsp;</span>"),
            "numeric and named whitespace entities remain empty after decoding");
        check(ContentLanguageLyricsNative.visibleText("&amp;")&&ContentLanguageLyricsNative.visibleText("&#x3042;"),
            "real named and numeric text entities still count as visible text");
        SongInfoNative keysOnly=owned("native-empty-track");
        ContentLanguageLyricsNative.Tracks absent=ContentLanguageLyricsNative.inspectOriginalTracks(keysOnly);
        check(!absent.available(true)&&!absent.available(false),"advertised keys without native content do not create Apple candidates");
        SongInfoNative blank=owned("native-blank-track");
        ContentLanguageLyricsNative.Tracks whitespace=ContentLanguageLyricsNative.inspectOriginalTracks(blank);
        check(!whitespace.available(true)&&!whitespace.available(false),"HTML whitespace and zero-width placeholders are not official tracks");
        SongInfoNative noEffect=owned("native-track-content native-selection-noeffect");
        ContentLanguageLyricsNative.Tracks ignored=ContentLanguageLyricsNative.inspectOriginalTracks(noEffect);
        check(!ignored.available(true)&&!ignored.available(false),"a true setter without real selected native content is not acceptance");
        check(!ContentLanguageLyricsNative.selectTrack(owned("native-track-content reject"),true,"fr"),
            "a rejected setter cannot establish an active provider");
        SongInfoNative translationOnly=owned("<translation xml:lang=\"zh-Hans\"><text>synthetic</text></translation>");
        ContentLanguageLyricsNative.Tracks single=ContentLanguageLyricsNative.inspectOriginalTracks(translationOnly);
        check(single.available(true)&&!single.available(false),"translation and pronunciation official evidence remain independent");
        SongInfoNative original=owned("native-track-content");
        ContentLanguageLyricsNative.Tracks apple=ContentLanguageLyricsNative.inspectOriginalTracks(original);
        check(apple.available(true)&&apple.available(false),"real nonempty native tracks are recorded independently");
        check("en-US".equals(apple.preferred(true,"en-US")),"an existing requested official language is preferred");
        ContentLanguageLyricsNative.Tracks onlyTraditional=new ContentLanguageLyricsNative.Tracks(
            java.util.Arrays.asList("zh-Hant"),java.util.Collections.emptyList());
        check(onlyTraditional.preferred(true,"zh-Hans").isEmpty(),
            "AUTO zh-Hans must not silently fall back to a verified zh-Hant translation");
        check(onlyTraditional.preferred(false,"zh-Latn").isEmpty(),
            "an unavailable original pronunciation cannot borrow another axis");
        check("zh-Hans".equals(new ContentLanguageLyricsNative.Tracks(
            java.util.Arrays.asList("zh-Hant","zh-Hans"),java.util.Collections.emptyList())
            .preferred(true,"zh-Hans")),
            "official simplified alternative wins regardless of ordering and provider score");

        check("fr".equals(apple.preferredExplicit(true,"zh-Hans")),"an explicit Apple selection falls back to a verified language, never an invented key");

        ContentLanguageLyricsPolicy.Selection hans=
            ContentLanguageLyricsPolicy.Selection.automatic("zh-Hans");
        SongInfoNative originalHans=owned("original-script-hans");
        originalHans.script="zh-Hant";
        check("ORIGINAL_RESTORED".equals(ContentLanguageLyricsNative.enforcePreferredOriginalScript(
                originalHans,hans.forSource(originalHans.getLanguage())))
                &&originalHans.getScript().isEmpty(),
            "an originally simplified native lyric restores the original after an unintended traditional overlay");
        SongInfoNative originalHant=owned("original-script-hant");
        check("TARGET_APPLIED".equals(ContentLanguageLyricsNative.enforcePreferredOriginalScript(
                originalHant,hans.forSource(originalHant.getLanguage())))
                &&"zh-Hans".equals(originalHant.getScript()),
            "a genuine Apple zh-Hans glyph variant is selected over traditional original");
        SongInfoNative unofferedHant=owned("original-script-hant original-script-noextras");
        check("NO_MATCHING_VARIANT".equals(ContentLanguageLyricsNative.enforcePreferredOriginalScript(
                unofferedHant,hans.forSource(unofferedHant.getLanguage())))
                &&unofferedHant.getScript().isEmpty(),
            "unoffered Chinese glyph variants are never invented or applied");
        SongInfoNative japanese=owned("unified-source-ja");
        check("NOT_REQUESTED".equals(ContentLanguageLyricsNative.enforcePreferredOriginalScript(
                japanese,hans.forSource(japanese.getLanguage()))),
            "non-Chinese original has no Chinese glyph transformation");
        SongInfoNative mixed=owned("native-track-content");
        check(ContentLanguageLyricsNative.selectTrack(mixed,true,"fr"),"external target has setter/getter/content confirmation");
        check("qq:fixture".equals(ContentLanguageLyricsNative.actualSource(mixed,true,"qq:fixture","fr",true,apple)),
            "a confirmed exact native language may report its injected provider");
        check("".equals(ContentLanguageLyricsNative.actualSource(mixed,true,"qq:fixture","fr",false,apple)),
            "failed external acceptance must not borrow same-language official evidence");
        check("".equals(ContentLanguageLyricsNative.actualSource(mixed,true,"","",false,ContentLanguageLyricsNative.Tracks.NONE)),
            "native availability without a provenance receipt does not invent a provider");
        mixed.setTranslation("en-US");
        check("apple".equals(ContentLanguageLyricsNative.actualSource(mixed,true,"qq:fixture","fr",true,apple)),
            "source follows the getter when a different verified official track is selected");
        check("".equals(ContentLanguageLyricsNative.actualSource(mixed,true,"qq:fixture","fr",true,ContentLanguageLyricsNative.Tracks.NONE)),
            "changing the selected native language removes a stale external checkmark");
        check("".equals(ContentLanguageLyricsNative.actualSource(mixed,false,"qq:fixture","en-Latn",true,apple)),
            "translation acceptance does not select or mark pronunciation");
        mixed.setPronunciation("en-Latn");
        ContentLanguageLyricsNative.PronunciationProof proof=ContentLanguageLyricsNative.pronunciationProof(mixed);
        check("qq:fixture".equals(ContentLanguageLyricsNative.actualSource(mixed,false,"qq:fixture","en-Latn",true,apple,proof)),
            "pronunciation requires its own actual selection");
        mixed.pronunciation="";
        check("".equals(ContentLanguageLyricsNative.actualSource(mixed,false,"qq:fixture","en-Latn",true,apple)),
            "an empty native pronunciation selection withdraws the source mark");

        String baseline=api.timeline(owned("native-original"));
        check(!baseline.equals(api.timeline(owned("native-changed-word"))),
            "equal word IDs and times cannot hide original word text corruption");
        check(!baseline.equals(api.timeline(owned("native-changed-line"))),
            "equal line IDs and times cannot hide original line text corruption");
        check(!api.timeline(owned("native-empty-words")).equals(
                api.timeline(owned("native-empty-words native-changed-line"))),
            "original lines without word vectors are still protected by their text digest");
        Class<?> line=Class.forName("com.apple.android.music.ttml.javanative.model.LyricsLine$LyricsLineNative");
        check(line.getMethod("getHtmlTranslationLineText").getReturnType()==String.class
                &&line.getMethod("getHtmlPronunciationLineText").getReturnType()==String.class,
            "fixtures expose the exact line-text getters audited in both real host ABIs");
        try{line.getMethod("getHtmlTranslation");throw new AssertionError("invented API in fixture");}
        catch(NoSuchMethodException expected){checks++;}
        selectionFailureReasons(api);
        System.out.println("Native source provenance: "+checks+" assertions passed (synthetic native boundary)");
    }
}
