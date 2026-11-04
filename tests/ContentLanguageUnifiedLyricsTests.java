package cn.cxits.amenhancer;

import com.apple.android.music.ttml.javanative.model.SongInfo;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.Objects;

/**
 * Automatic target policy and the real Native.select boundary against synthetic
 * advertised material. No HTTP, Apple parser implementation, real lyrics, host
 * rendering, playback or device is exercised by this class.
 */
public final class ContentLanguageUnifiedLyricsTests {
    private static int checks;
    private static final String[] NONE = new String[0];

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static void equal(Object expected, Object actual, String message) {
        check(Objects.equals(expected, actual), message + ": expected=" + expected + " actual=" + actual);
    }

    private static void tags(String[] expected, String[] actual, String message) {
        check(Arrays.equals(expected, actual), message + ": expected=" + Arrays.toString(expected)
            + " actual=" + Arrays.toString(actual));
    }

    private static ContentLanguageLyricsPolicy.Selection automatic(String language) {
        return ContentLanguageLyricsPolicy.Selection.automatic(language);
    }

    private static void sourcePolicy() {
        ContentLanguageLyricsPolicy.Selection reading = automatic("ZH-hans");
        check(reading.automatic && reading.active(), "automatic selection is active before a song resolves");
        equal("zh-Hans", reading.translation, "one canonical reading language requests the translation");
        equal("", reading.pronunciation, "reading language is not prematurely used as the pronunciation source");
        equal("", reading.script, "reading language alone does not select a global original script");
        tags(new String[] {"zh-Hans"}, reading.requestedLanguages(), "acquisition retains the unified translation target");

        String[][] sources = {
            {"ja-JP", "ja"}, {"ko-KR", "ko"}, {"ru-RU", "ru"},
            {"th-TH", "th"}, {"ar-SA", "ar"}, {"hi-IN", "hi"}
        };
        for (String[] entry : sources) {
            ContentLanguageLyricsPolicy.Selection current = reading.forSource(entry[0]);
            equal(entry[1], current.pronunciation, "source language supplies its own pronunciation target: " + entry[0]);
            equal("Latn", current.pronunciationScript, "non-Latin source requests romanization: " + entry[0]);
            equal("", current.script, "Chinese reading preference cannot convert this source to Chinese glyphs: " + entry[0]);
            equal("zh-Hans", current.translation, "reading target survives source resolution: " + entry[0]);
            tags(new String[] {entry[1] + "-Latn"}, reading.requestedScriptTags(entry[0]),
                "request script tag stays bound to the exact source: " + entry[0]);
            check(current.automatic && "host".equals(current.translationDisplay)
                    && "host".equals(current.pronunciationDisplay),
                "automatic material selection leaves both native display switches to the host");
        }

        ContentLanguageLyricsPolicy.Selection japanese = reading.forSource("ja-JP");
        ContentLanguageLyricsPolicy.Selection korean = japanese.forSource("ko-KR");
        equal("ko", korean.pronunciation, "resolving a previously Japanese view for the next song selects Korean");
        equal("ja", japanese.pronunciation, "resolving another song cannot mutate the preceding view");
        equal("", reading.pronunciation, "per-song resolution does not mutate the shared selection");
        equal("ja-Latn", ContentLanguageLyricsPolicy.matchPronunciation(japanese,
            Arrays.asList("en-Latn", "ko-Latn", "ja-Latn")), "Japanese selects its exact advertised romanization");
        equal("ko-Latn", ContentLanguageLyricsPolicy.matchPronunciation(korean,
            Arrays.asList("ja-Latn", "ko-Latn")), "next Korean song does not reuse Japanese romanization");
        equal("", ContentLanguageLyricsPolicy.matchPronunciation(japanese,
            Arrays.asList("ko-Latn", "zh-Latn", "Latn")), "sharing a script does not prove the requested spoken language");
        equal("", ContentLanguageLyricsPolicy.matchPronunciation(japanese,
            Arrays.asList(null, "ja-Latn-foo", "not_a_tag")), "malformed advertised tags cannot become valid romanization by truncation");
        equal("", ContentLanguageLyricsPolicy.matchPronunciation(japanese, Collections.emptyList()),
            "an unavailable requested pronunciation is not fabricated");

        for (String source : new String[] {null, "", "und", "mul", "zxx", "ja_JP", "ja-Latn-foo"}) {
            ContentLanguageLyricsPolicy.Selection current = reading.forSource(source);
            check(current.pronunciation.isEmpty() && current.pronunciationScript.isEmpty() && current.script.isEmpty(),
                "unknown, multilingual or malformed source cannot supply a script target: " + source);
            tags(NONE, reading.requestedScriptTags(source), "uncertain source cannot issue guessed script requests");
            equal("", ContentLanguageLyricsPolicy.matchPronunciation(current, Arrays.asList("ja-Latn", "ko-Latn")),
                "available romanizations cannot be selected without a proven source");
        }
        for (String source : new String[] {"en", "en-US", "fr-FR", "es-ES", "ja-Latn", "ko-Latn", "zh-Latn"}) {
            ContentLanguageLyricsPolicy.Selection current = reading.forSource(source);
            check(current.pronunciation.isEmpty() && current.pronunciationScript.isEmpty(),
                "Latin original does not request a duplicate romanization: " + source);
            equal("", ContentLanguageLyricsPolicy.matchPronunciation(current, Arrays.asList("en-Latn", "ja-Latn")),
                "automatic no-pronunciation decision cannot fall back to arbitrary Latn material");
        }
    }

    private static void chineseSources() {
        ContentLanguageLyricsPolicy.Selection simplified = automatic("zh-Hans");
        ContentLanguageLyricsPolicy.Selection traditional = automatic("zh-Hant");
        for (String[] entry : new String[][] {{"zh-TW", "zh"}, {"cmn-Hant", "cmn"}, {"yue-Hant-HK", "yue"}}) {
            equal("Hans", simplified.forSource(entry[0]).script, "Chinese-family source may use the chosen simplified glyph material");
            equal("Hant", traditional.forSource(entry[0]).script, "Chinese-family source may use the chosen traditional glyph material");
            tags(new String[] {entry[1] + "-Hans", entry[1] + "-Latn"}, simplified.requestedScriptTags(entry[0]),
                "glyph and pronunciation requests preserve the source language rather than its region");
            equal("", automatic("en-US").forSource(entry[0]).script,
                "a non-Chinese reading preference does not invent a Chinese original-script override");
        }
        equal("zh", simplified.forSource("zh-HK").pronunciation, "Hong Kong region alone does not turn Mandarin into Cantonese");
        equal("", simplified.forSource("cmn-Hant").translation,
            "explicit Mandarin source and Chinese reading preference do not request a duplicate translation");
        equal("", automatic("cmn-Hans").forSource("zh-Hant").translation,
            "Chinese source and explicit Mandarin reading preference are the same translation language");
        equal("zh-Hans", simplified.forSource("yue-Hant").translation,
            "explicit Cantonese remains a separate translation language");

        ContentLanguageLyricsPolicy.Selection cantonese = simplified.forSource("yue-Hant");
        equal("", ContentLanguageLyricsPolicy.matchScript(cantonese, "yue-Hant", Arrays.asList("zh-Hans", "cmn-Hans")),
            "same glyph script does not permit another source language's material");
        equal("yue-Hans", ContentLanguageLyricsPolicy.matchScript(cantonese, "yue-Hant", Arrays.asList("zh-Hans", "yue-Hans")),
            "exact source-bound glyph material can be selected");
        equal("Hans", ContentLanguageLyricsPolicy.matchScript(cantonese, "yue-Hant", Arrays.asList("Hans")),
            "bare script offered by the current native song remains supported");
        equal("", ContentLanguageLyricsPolicy.matchScript(cantonese, "yue-Hant", Arrays.asList("yue-Hans-foo")),
            "malformed glyph tag cannot pass exact source matching");
    }

    private static void namespacesAndCompatibility() {
        ContentLanguageLyricsPolicy.Selection reading = automatic("zh-Hans");
        for (String source : new String[] {"ja-JP", "ko-KR", "zh-Hant", "en-US", "mul"}) {
            ContentLanguageLyricsPolicy.Selection resolved = reading.forSource(source);
            equal(reading.key(), resolved.key(), "song resolution retains the unified material namespace");
            equal(reading.configurationKey(), resolved.configurationKey(), "song resolution retains the current configuration identity");
        }
        equal(reading.key(), automatic("ZH-hans").key(), "canonical equivalent reading languages share automatic cache identity");
        check(!reading.key().equals(automatic("zh-Hant").key()) && !reading.key().equals(automatic("en-US").key()),
            "different reading targets cannot share automatic material records");
        check(!reading.configurationKey().equals(automatic("zh-Hant").configurationKey()),
            "reading target changes invalidate the previous configuration identity");
        ContentLanguageLyricsPolicy.Selection sameFields = new ContentLanguageLyricsPolicy.Selection("zh-Hans", "", "", "", "host", "host");
        check(!reading.key().equals(sameFields.key()) && !reading.configurationKey().equals(sameFields.configurationKey()),
            "automatic strategy cannot reuse a manual namespace with superficially identical fields");
        ContentLanguageLyricsPolicy.Selection manual = new ContentLanguageLyricsPolicy.Selection("fr-FR", "Hant", "en-US", "Latn", "off", "on");
        check(!manual.automatic, "the old six-argument constructor retains manual semantics");
        equal(ContentLanguageCache.digest("fr-FR\nHant\nen-US\nLatn"), manual.key(), "legacy manual material key remains byte-compatible");
        equal(ContentLanguageCache.digest(manual.key() + "\noff\non"), manual.configurationKey(),
            "legacy manual display identity remains byte-compatible");
        ContentLanguageLyricsPolicy.Selection unchanged = manual.forSource("ja-JP");
        check("fr-FR".equals(unchanged.translation) && "Hant".equals(unchanged.script)
                && "en-US".equals(unchanged.pronunciation) && "Latn".equals(unchanged.pronunciationScript)
                && "off".equals(unchanged.translationDisplay) && "on".equals(unchanged.pronunciationDisplay),
            "source resolution cannot reinterpret an existing manual selection");
        equal("en-Latn", ContentLanguageLyricsPolicy.matchPronunciation(manual, Arrays.asList("ja-Latn", "en-Latn")),
            "manual pronunciation target retains its independent matching contract");
    }

    /** Public for Native.select's reflected get/has/set methods. */
    public static final class NativeSong extends SongInfo.SongInfoNative {
        private final String source;
        private final String[] translations, scripts, pronunciations;
        int pronunciationSets;
        boolean rejectPronunciation;

        NativeSong(String source, String[] translations, String[] scripts, String[] pronunciations) {
            super("synthetic unified-selection document native-track-content");
            this.source = source; this.translations = translations.clone();
            this.scripts = scripts.clone(); this.pronunciations = pronunciations.clone();
            // Real selections belong to the parser-owned shared-pointer root.
            fixturePointer = new SongInfo.SongInfoPtr(this);
            ContentLanguageLyricsNative.registerPointer(fixturePointer);
        }
        @Override public void deallocate() {
            ContentLanguageLyricsNative.release(fixturePointer);
            super.deallocate();
        }
        @Override public String getLanguage() { return source; }
        @Override public SongInfo.Strings getTranslationLanguages() { return new SongInfo.Strings(translations); }
        @Override public SongInfo.Strings getScriptLanguages() { return new SongInfo.Strings(scripts); }
        @Override public SongInfo.Strings getPronunciationLanguages() { return new SongInfo.Strings(pronunciations); }
        @Override public boolean hasTranslation(String value) { return Arrays.asList(translations).contains(value); }
        @Override public boolean hasScript(String value) { scriptChecks++; return Arrays.asList(scripts).contains(value); }
        @Override public boolean hasPronunciation(String value) { return Arrays.asList(pronunciations).contains(value); }
        @Override public boolean setTranslation(String value) {
            translationSets++; if (!hasTranslation(value)) return false; translation = value; return true;
        }
        @Override public boolean setScript(String value) {
            scriptSets++;
            if (value.isEmpty()) { scriptResets++; script = ""; return true; }
            if (!hasScript(value)) return false; script = value; return true;
        }
        @Override public boolean setPronunciation(String value) {
            pronunciationSets++;
            if (rejectPronunciation || !hasPronunciation(value)) return false;
            pronunciation = value; return true;
        }
    }

    private static void nativeSelection() throws Exception {
        ContentLanguageLyricsNative api = new ContentLanguageLyricsNative(ContentLanguageUnifiedLyricsTests.class.getClassLoader());
        ContentLanguageLyricsPolicy.Selection reading = automatic("zh-Hans");
        NativeSong japanese = new NativeSong("ja-JP", NONE, new String[] {"zh-Hans"}, new String[] {"ja-Latn"});
        try {
            japanese.script = "zh-Hans";
            String document = japanese.data, timeline = api.timeline(japanese);
            ContentLanguageLyricsNative.Choice choice = api.select(japanese, reading);
            equal("OFFICIAL_UNAVAILABLE", choice.translationStatus, "missing Chinese translation is recorded independently");
            equal("AVAILABLE", choice.pronunciationStatus, "available Japanese romanization survives missing translation");
            check(!choice.translationAvailable && choice.pronunciationAvailable && !choice.complete(),
                "an incomplete resource still exposes its independently available pronunciation axis");
            equal("ja-Latn", japanese.pronunciation, "native setter receives Japanese pronunciation from the song source");
            equal("", japanese.script, "automatic Japanese selection restores the natural original script");
            equal(1, japanese.scriptResets, "obsolete script overlay is reset through the existing native contract once");
            equal(0, japanese.translationSets, "unavailable translation does not invoke a speculative native setter");
            equal(document, japanese.data, "partial material availability leaves the source document unchanged");
            equal(timeline, api.timeline(japanese), "partial material availability leaves source clocks unchanged");
            api.select(japanese, reading);
            equal(1, japanese.scriptResets, "already-original source avoids a repeated script reset");
        } finally { japanese.deallocate(); }

        NativeSong korean = new NativeSong("ko-KR", new String[] {"zh-Hans"}, NONE, new String[] {"ja-Latn", "ko-Latn"});
        try {
            ContentLanguageLyricsNative.Choice choice = api.select(korean, reading.forSource("ja-JP"));
            equal("ko-Latn", choice.pronunciation, "Native.select re-resolves even an automatic view previously used for Japanese");
            check(choice.translationAvailable && choice.pronunciationAvailable, "available Korean pronunciation and Chinese translation are independent successes");
        } finally { korean.deallocate(); }

        NativeSong wrongSource = new NativeSong("ja-JP", new String[] {"zh-Hans"}, NONE, new String[] {"ko-Latn", "ja-Latn-foo"});
        try {
            ContentLanguageLyricsNative.Choice choice = api.select(wrongSource, reading);
            check(choice.translationAvailable && !choice.pronunciationAvailable,
                "wrong-source and malformed pronunciation cannot prevent the valid translation");
            equal("OFFICIAL_UNAVAILABLE", choice.pronunciationStatus, "wrong-source Latn is unavailable rather than silently substituted");
            equal(0, wrongSource.pronunciationSets, "native setter never receives a mismatched pronunciation");
        } finally { wrongSource.deallocate(); }

        for (String source : new String[] {"en-US", "ja-Latn", "mul", "und", "ja-Latn-foo"}) {
            NativeSong song = new NativeSong(source, new String[] {"zh-Hans"}, NONE, new String[] {"ja-Latn", "en-Latn"});
            try {
                if ("mul".equals(source) || "und".equals(source) || "ja-Latn-foo".equals(source)) song.script = "zh-Hans";
                String priorScript = song.script;
                ContentLanguageLyricsNative.Choice choice = api.select(song, reading);
                check(!choice.pronunciationAvailable && song.pronunciationSets == 0,
                    "Latin or uncertain source does not select an arbitrary offered romanization: " + source);
                equal(priorScript, song.script, "uncertain host script or already-natural Latin original is preserved");
            } finally { song.deallocate(); }
        }

        NativeSong rejected = new NativeSong("ko-KR", new String[] {"zh-Hans"}, NONE, new String[] {"ko-Latn"});
        try {
            rejected.rejectPronunciation = true;
            ContentLanguageLyricsNative.Choice choice = api.select(rejected, reading);
            equal("SELECTION_REJECTED", choice.pronunciationStatus, "advertised material alone cannot prove native application succeeded");
            check(choice.translationAvailable && !choice.pronunciationAvailable,
                "native pronunciation rejection does not hide successfully applied translation");
        } finally { rejected.deallocate(); }
    }

    public static void main(String[] args) throws Exception {
        Locale original = Locale.getDefault();
        sourcePolicy(); chineseSources(); namespacesAndCompatibility(); nativeSelection();
        equal(original, Locale.getDefault(), "automatic lyric selection never changes process Locale");
        System.out.println("Unified lyric policy/native selection: " + checks + " assertions; synthetic material only, no host rendering or device validation");
    }
}
