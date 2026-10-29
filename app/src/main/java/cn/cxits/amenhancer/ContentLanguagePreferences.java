package cn.cxits.amenhancer;

import android.content.SharedPreferences;
import android.os.Bundle;

/** Module-only selections. Content revisions never change USB, audio, UI Locale or Apple preferences. */
final class ContentLanguagePreferences {
    static final String CATALOG="contentCatalogLanguage", LYRICS="contentLyricTranslationLanguage", REVISION="contentLanguageRevision";
    private static final String[][] EXTRA={
        {"editorialStorefront","contentEditorialStorefront",""},
        {"lyricOriginalScript","contentLyricOriginalScript",""},
        {"lyricPronunciationLanguage","contentLyricPronunciationLanguage",""},
        {"lyricPronunciationScript","contentLyricPronunciationScript",""},
        {"lyricTranslationDisplay","contentLyricTranslationDisplay","host"},
        {"lyricPronunciationDisplay","contentLyricPronunciationDisplay","host"}
    };
    private ContentLanguagePreferences(){}
    static Bundle read(SharedPreferences prefs){
        Bundle out=new Bundle();
        out.putString("catalogLanguage",safe(prefs.getString(CATALOG,"")));
        out.putString("lyricTranslationLanguage",safeLyric(prefs.getString(LYRICS,"")));
        out.putString("lyricOriginalMode","official-original");
        for(String[] field:EXTRA){
            String value=prefs.getString(field[1],field[2]);
            try{value=normalize(field[0],value);}catch(IllegalArgumentException damaged){value=field[2];}
            out.putString(field[0],value);
        }
        out.putLong("revision",prefs.getLong(REVISION,0));return out;
    }
    static String safe(String value){try{return ContentLanguagePolicy.normalize(value);}catch(IllegalArgumentException ignored){return "";}}
    static String safeEditorialStorefront(String value){try{return ContentLanguagePolicy.editorialStorefront(value);}catch(IllegalArgumentException ignored){return "";}}
    private static String safeLyric(String value){try{return ContentLanguageLyricsPolicy.language(value);}catch(IllegalArgumentException ignored){return "";}}
    private static String normalize(String field,String value){
        if(field.equals("editorialStorefront"))return ContentLanguagePolicy.editorialStorefront(value);
        if(field.endsWith("Display"))return ContentLanguageLyricsPolicy.display(value);
        if(field.endsWith("Script"))return ContentLanguageLyricsPolicy.script(value);
        return ContentLanguageLyricsPolicy.language(value);
    }
    static Bundle save(SharedPreferences prefs,Bundle input){
        if(input==null||!input.containsKey("catalogLanguage")||!input.containsKey("lyricTranslationLanguage"))
            throw new IllegalArgumentException("Incomplete content-language settings");
        String catalog=ContentLanguagePolicy.normalize(input.getString("catalogLanguage"));
        String lyrics=ContentLanguageLyricsPolicy.language(input.getString("lyricTranslationLanguage"));
        Bundle before=read(prefs), selected=new Bundle();
        boolean changed=!catalog.equals(before.getString("catalogLanguage"))||!lyrics.equals(before.getString("lyricTranslationLanguage"));
        for(String[] field:EXTRA){
            String value=normalize(field[0],input.getString(field[0],before.getString(field[0],field[2])));
            selected.putString(field[0],value);changed|=!value.equals(before.getString(field[0],field[2]));
        }
        if(changed){
            long previous=prefs.getLong(REVISION,0);if(previous==Long.MAX_VALUE)throw new IllegalStateException("Content revision exhausted");
            SharedPreferences.Editor editor=prefs.edit().putString(CATALOG,catalog).putString(LYRICS,lyrics).putLong(REVISION,previous+1);
            for(String[] field:EXTRA)editor.putString(field[1],selected.getString(field[0]));
            if(!editor.commit())throw new IllegalStateException("Unable to save preferred content languages");
        }
        return read(prefs);
    }
}
