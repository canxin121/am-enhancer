package cn.cxits.amenhancer;

import android.content.SharedPreferences;
import android.os.Bundle;

/** Private module preferences only: no account/storefront, UI locale, song or lyric text stored. */
final class ContentLanguagePreferences {
    static final String CATALOG="contentCatalogLanguage";
    static final String LYRICS="contentLyricTranslationLanguage";
    static final String REVISION="contentLanguageRevision";
    private ContentLanguagePreferences(){}
    static Bundle read(SharedPreferences prefs){
        Bundle out=new Bundle();
        out.putString("catalogLanguage",safe(prefs.getString(CATALOG,"")));
        out.putString("lyricTranslationLanguage",safe(prefs.getString(LYRICS,"")));
        out.putString("lyricOriginalMode","official-original");
        out.putLong("revision",prefs.getLong(REVISION,0));
        return out;
    }
    static String safe(String value){try{return ContentLanguagePolicy.normalize(value);}catch(IllegalArgumentException ignored){return "";}}
    static Bundle save(SharedPreferences prefs,Bundle input){
        if(input==null||!input.containsKey("catalogLanguage")||!input.containsKey("lyricTranslationLanguage"))
            throw new IllegalArgumentException("Incomplete content-language settings");
        String catalog=ContentLanguagePolicy.normalize(input.getString("catalogLanguage"));
        String lyrics=ContentLanguagePolicy.normalize(input.getString("lyricTranslationLanguage"));
        Bundle before=read(prefs);
        if(!catalog.equals(before.getString("catalogLanguage"))||!lyrics.equals(before.getString("lyricTranslationLanguage"))){
            long next=prefs.getLong(REVISION,0)+1;
            // Do NOT increment the USB route revision or touch playback intent.
            if(!prefs.edit().putString(CATALOG,catalog).putString(LYRICS,lyrics).putLong(REVISION,next).commit())
                throw new IllegalStateException("Unable to save preferred content languages");
        }
        return read(prefs);
    }
}
