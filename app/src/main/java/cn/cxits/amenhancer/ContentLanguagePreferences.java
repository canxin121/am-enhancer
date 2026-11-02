package cn.cxits.amenhancer;

import android.content.SharedPreferences;
import android.os.Bundle;

/** Module-only selections. Content revisions never change USB, audio, UI Locale or Apple preferences. */
final class ContentLanguagePreferences {
    static final String CATALOG="contentCatalogLanguage", LYRICS="contentLyricTranslationLanguage", REVISION="contentLanguageRevision";
    static final String LANGUAGE="contentLanguage", SCHEMA="contentLanguageSchema";
    static final long SCHEMA_VERSION=2L;
    private static final String REGION="contentEditorialStorefront";
    private static final String[] LEGACY_SELECTIONS={
        CATALOG,LYRICS,"contentLyricOriginalScript","contentLyricPronunciationLanguage",
        "contentLyricPronunciationScript","contentLyricTranslationDisplay","contentLyricPronunciationDisplay"
    };
    private ContentLanguagePreferences(){}
    static synchronized Bundle read(SharedPreferences prefs){
        String language=storedLanguage(prefs);
        String region=safeEditorialStorefront(prefs.getString(REGION,""));
        long revision=prefs.getLong(REVISION,0);
        if(needsMigration(prefs))persist(prefs,language,region,revision);
        return snapshot(language,region,revision);
    }
    private static Bundle snapshot(String language,String region,long revision){
        Bundle out=new Bundle();
        out.putLong("schema",SCHEMA_VERSION);
        out.putString("contentLanguage",language);
        // Compatibility fields are projections of the one preference, never independent choices.
        out.putString("catalogLanguage",language);
        out.putString("lyricTranslationLanguage",language);
        out.putString("editorialStorefront",region);
        out.putString("lyricSelectionMode","automatic");
        out.putString("lyricOriginalMode","official-original");
        out.putString("lyricOriginalScript","");
        out.putString("lyricPronunciationLanguage","");
        out.putString("lyricPronunciationScript","");
        out.putString("lyricTranslationDisplay","host");
        out.putString("lyricPronunciationDisplay","host");
        out.putLong("revision",revision);return out;
    }
    static String safe(String value){try{return ContentLanguagePolicy.normalize(value);}catch(IllegalArgumentException ignored){return "";}}
    static String safeEditorialStorefront(String value){try{return ContentLanguagePolicy.editorialStorefront(value);}catch(IllegalArgumentException ignored){return "";}}
    private static boolean needsMigration(SharedPreferences prefs){return prefs.getLong(SCHEMA,0)<SCHEMA_VERSION;}
    private static String storedLanguage(SharedPreferences prefs){
        if(!needsMigration(prefs))return safe(prefs.getString(LANGUAGE,""));
        String catalog=prefs.getString(CATALOG,"");
        if(catalog==null||catalog.isEmpty()||"auto".equalsIgnoreCase(catalog))return safe(prefs.getString(LYRICS,""));
        return safe(catalog);
    }
    private static void persist(SharedPreferences prefs,String language,String region,long revision){
        SharedPreferences.Editor editor=prefs.edit().putString(LANGUAGE,language).putString(REGION,region)
            .putLong(SCHEMA,SCHEMA_VERSION).putLong(REVISION,revision);
        for(String legacy:LEGACY_SELECTIONS)editor.remove(legacy);
        if(!editor.commit())throw new IllegalStateException("Unable to save preferred content language and region");
    }
    static synchronized Bundle save(SharedPreferences prefs,Bundle input){
        if(input==null||(!input.containsKey("contentLanguage")&&!input.containsKey("catalogLanguage")))
            throw new IllegalArgumentException("Incomplete content-language settings");
        String language=ContentLanguagePolicy.normalize(input.getString(input.containsKey("contentLanguage")?"contentLanguage":"catalogLanguage"));
        String previousLanguage=storedLanguage(prefs),previousRegion=safeEditorialStorefront(prefs.getString(REGION,""));
        String region=input.containsKey("editorialStorefront")?ContentLanguagePolicy.editorialStorefront(input.getString("editorialStorefront")):previousRegion;
        long revision=prefs.getLong(REVISION,0);
        boolean changed=!language.equals(previousLanguage)||!region.equals(previousRegion);
        if(changed){if(revision==Long.MAX_VALUE)throw new IllegalStateException("Content revision exhausted");revision++;}
        // Validate the complete input first, then migrate and save in one transaction.
        if(changed||needsMigration(prefs))persist(prefs,language,region,revision);
        return snapshot(language,region,revision);
    }
}
