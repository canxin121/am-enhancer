package cn.cxits.amenhancer;

import java.util.*;

/** Independent lyric targets. Availability is supplied by the parser, never invented here. */
final class ContentLanguageLyricsPolicy {
    private ContentLanguageLyricsPolicy() {}
    static final class Selection {
        final String translation, script, pronunciation, pronunciationScript;
        final String translationDisplay, pronunciationDisplay;
        private final String materialKey, configurationKey;
        Selection(String translation, String script, String pronunciation, String pronunciationScript,
                  String translationDisplay, String pronunciationDisplay) {
            this.translation = language(translation); this.script = script(script);
            this.pronunciation = language(pronunciation); this.pronunciationScript = script(pronunciationScript);
            this.translationDisplay = display(translationDisplay); this.pronunciationDisplay = display(pronunciationDisplay);
            materialKey=ContentLanguageCache.digest(this.translation+"\n"+this.script+"\n"+this.pronunciation+"\n"+this.pronunciationScript);
            configurationKey=ContentLanguageCache.digest(materialKey+"\n"+this.translationDisplay+"\n"+this.pronunciationDisplay);
        }
        boolean active() {
            return !translation.isEmpty() || !script.isEmpty() || !pronunciation.isEmpty() || !pronunciationScript.isEmpty()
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
    static String matchPronunciation(Selection selection, Collection<String> offered) {
        if (selection.pronunciation.isEmpty()) return matchScript(selection.pronunciationScript, offered);
        String target = selection.pronunciation;
        if (!selection.pronunciationScript.isEmpty()) {
            Locale original = Locale.forLanguageTag(target);
            target = new Locale.Builder().setLanguage(original.getLanguage()).setScript(selection.pronunciationScript).build().toLanguageTag();
        }
        return matchLanguage(target, offered);
    }
}
