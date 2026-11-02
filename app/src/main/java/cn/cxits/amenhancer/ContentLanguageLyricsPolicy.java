package cn.cxits.amenhancer;

import java.util.*;

/** Independent lyric targets. Availability is supplied by the parser, never invented here. */
final class ContentLanguageLyricsPolicy {
    private ContentLanguageLyricsPolicy() {}
    private static final String AUTOMATIC_POLICY_VERSION = "source-language-v1";
    static final class Selection {
        final String translation, script, pronunciation, pronunciationScript;
        final String translationDisplay, pronunciationDisplay;
        final boolean automatic;
        private final String readingLanguage;
        private final String materialKey, configurationKey;
        Selection(String translation, String script, String pronunciation, String pronunciationScript,
                  String translationDisplay, String pronunciationDisplay) {
            this(translation, script, pronunciation, pronunciationScript, translationDisplay, pronunciationDisplay,
                false, "", null);
        }
        private Selection(String translation, String script, String pronunciation, String pronunciationScript,
                  String translationDisplay, String pronunciationDisplay, boolean automatic,
                  String readingLanguage, Selection namespace) {
            this.translation = language(translation); this.script = script(script);
            this.pronunciation = language(pronunciation); this.pronunciationScript = script(pronunciationScript);
            this.translationDisplay = display(translationDisplay); this.pronunciationDisplay = display(pronunciationDisplay);
            this.automatic = automatic; this.readingLanguage = language(readingLanguage);
            String strategy = automatic ? "automatic:" + AUTOMATIC_POLICY_VERSION + "\n" : "";
            materialKey = namespace == null ? ContentLanguageCache.digest(strategy+this.translation+"\n"+this.script+"\n"+this.pronunciation+"\n"+this.pronunciationScript) : namespace.materialKey;
            configurationKey = namespace == null ? ContentLanguageCache.digest(materialKey+"\n"+this.translationDisplay+"\n"+this.pronunciationDisplay) : namespace.configurationKey;
        }
        /** One reading preference; the native song supplies all pronunciation/source-script targets. */
        static Selection automatic(String readingLanguage) {
            return new Selection(readingLanguage, "", "", "", "host", "host", true, readingLanguage, null);
        }
        /** A per-song view retains its global cache namespace and can be resolved again for another song. */
        Selection forSource(String sourceLanguage) {
            if (!automatic) return this;
            String source = sourceLanguage(sourceLanguage);
            Locale original = Locale.forLanguageTag(source), reading = Locale.forLanguageTag(readingLanguage);
            String base = original.getLanguage(), targetTranslation = readingLanguage, targetScript = "", targetPronunciation = "";
            if (!base.isEmpty() && (base.equals(reading.getLanguage())
                    || base.equals("cmn") && reading.getLanguage().equals("zh")
                    || base.equals("zh") && reading.getLanguage().equals("cmn"))) targetTranslation = "";
            if (isChinese(base) && reading.getLanguage().equals("zh")
                    && (reading.getScript().equals("Hans") || reading.getScript().equals("Hant")))
                targetScript = reading.getScript();
            // A regional tag is not evidence of a different spoken language. In particular,
            // zh-HK/zh-TW never become yue; only an explicit yue source selects yue-Latn.
            if (!original.getScript().equals("Latn") && (isChinese(base)
                    || Arrays.asList("ja", "ko", "ru", "th", "ar", "hi").contains(base)))
                targetPronunciation = base;
            return new Selection(targetTranslation, targetScript, targetPronunciation,
                targetPronunciation.isEmpty() ? "" : "Latn", "host", "host", true, readingLanguage, this);
        }
        boolean active() {
            return automatic || !translation.isEmpty() || !script.isEmpty() || !pronunciation.isEmpty() || !pronunciationScript.isEmpty()
                || !translationDisplay.equals("host") || !pronunciationDisplay.equals("host");
        }
        String key() {
            return materialKey;
        }
        String configurationKey() {
            return configurationKey;
        }
        String[] requestedLanguages() {
            LinkedHashSet<String> values = new LinkedHashSet<>();
            if (!translation.isEmpty()) values.add(translation);
            return values.toArray(new String[0]);
        }
        /** Only source-bound script requests; no global reading-language-to-pronunciation fallback. */
        String[] requestedScriptTags(String sourceLanguage) {
            Selection effective = forSource(sourceLanguage);
            LinkedHashSet<String> values = new LinkedHashSet<>();
            String original = sourceLanguage(sourceLanguage);
            if (!effective.script.isEmpty() && !original.isEmpty()) values.add(scriptTag(original, effective.script));
            String spoken = effective.pronunciation.isEmpty() ? original : effective.pronunciation;
            if (!effective.pronunciationScript.isEmpty() && !spoken.isEmpty())
                values.add(scriptTag(spoken, effective.pronunciationScript));
            return values.toArray(new String[0]);
        }
    }
    /** Malformed, unknown and explicitly multilingual source labels cannot supply a target. */
    static String sourceLanguage(String value) {
        try {
            String tag = language(value), base = Locale.forLanguageTag(tag).getLanguage();
            // Locale.forLanguageTag alone silently drops ill-formed trailing subtags.
            if (!tag.isEmpty()) new Locale.Builder().setLanguageTag(value);
            return base.isEmpty() || base.equals("mul") || base.equals("zxx") ? "" : tag;
        } catch (IllegalArgumentException | IllformedLocaleException malformed) { return ""; }
    }
    private static boolean isChinese(String language) {
        return language.equals("zh") || language.equals("cmn") || language.equals("yue");
    }
    private static String scriptTag(String language, String script) {
        return new Locale.Builder().setLanguage(Locale.forLanguageTag(language).getLanguage()).setScript(script).build().toLanguageTag();
    }
    static String language(String value) {
        if (value == null || value.isEmpty()) return "";
        if (value.length() > 40 || !value.matches("[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,4}"))
            throw new IllegalArgumentException("Invalid lyric language");
        Locale locale = Locale.forLanguageTag(value);
        String tag = locale.toLanguageTag();
        if (tag.equals("und") || locale.getLanguage().isEmpty()) throw new IllegalArgumentException("Invalid lyric language");
        return tag;
    }
    static String script(String value) {
        if (value == null || value.isEmpty()) return "";
        if (!value.matches("[A-Za-z]{4}")) throw new IllegalArgumentException("Invalid lyric script");
        return value.substring(0,1).toUpperCase(Locale.ROOT) + value.substring(1).toLowerCase(Locale.ROOT);
    }
    static String display(String value) {
        if (value == null || value.isEmpty()) return "host";
        if (!Arrays.asList("host", "on", "off").contains(value)) throw new IllegalArgumentException("Invalid lyric display mode");
        return value;
    }
    /** Exact advertised tag first; a bare base language may satisfy a regional preference. */
    static String matchLanguage(String requested, Collection<String> offered) {
        if (requested == null || requested.isEmpty() || offered == null) return "";
        String target = language(requested), base = Locale.forLanguageTag(target).getLanguage();
        boolean hasScript = !Locale.forLanguageTag(target).getScript().isEmpty();
        String bare = "";
        for (String candidate : offered) {
            if (candidate == null) continue;
            String normalized;
            try { normalized = language(candidate); } catch (IllegalArgumentException bad) { continue; }
            if (normalized.equalsIgnoreCase(target)) return candidate;
            if (!hasScript && normalized.equalsIgnoreCase(base)) bare = candidate;
        }
        return bare;
    }
    static String matchScript(String requested, Collection<String> offered) {
        if (requested == null || requested.isEmpty() || offered == null) return "";
        String target = script(requested);
        String selected = "";
        for (String candidate : offered) if (candidate != null) {
            if (target.equalsIgnoreCase(candidate)) return candidate;
            if (Arrays.asList(candidate.split("-")).stream().anyMatch(target::equalsIgnoreCase)) {
                if (!selected.isEmpty() && !selected.equals(candidate)) return "";
                selected = candidate;
            }
        }
        return selected;
    }
    /** Automatic glyph alternatives must belong to the source language, not merely share a script. */
    static String matchScript(Selection selection, String sourceLanguage, Collection<String> offered) {
        if (!selection.automatic) return matchScript(selection.script, offered);
        String source = sourceLanguage(sourceLanguage);
        if (selection.script.isEmpty() || source.isEmpty() || offered == null) return "";
        String exact = matchExactSourceTag(scriptTag(source, selection.script), offered);
        if (!exact.isEmpty()) return exact;
        // A bare script advertised by this native song is already scoped to that song.
        for (String candidate : offered) if (selection.script.equalsIgnoreCase(candidate)) return candidate;
        return "";
    }
    static String matchPronunciation(Selection selection, Collection<String> offered) {
        if (selection.automatic && selection.pronunciation.isEmpty()) return "";
        if (selection.pronunciation.isEmpty()) return matchScript(selection.pronunciationScript, offered);
        String target = selection.pronunciation;
        if (!selection.pronunciationScript.isEmpty()) {
            Locale original = Locale.forLanguageTag(target);
            target = new Locale.Builder().setLanguage(original.getLanguage()).setScript(selection.pronunciationScript).build().toLanguageTag();
        }
        return selection.automatic ? matchExactSourceTag(target, offered) : matchLanguage(target, offered);
    }
    private static String matchExactSourceTag(String target, Collection<String> offered) {
        if (offered != null) for (String candidate : offered)
            if (target.equalsIgnoreCase(sourceLanguage(candidate))) return candidate;
        return "";
    }
}
