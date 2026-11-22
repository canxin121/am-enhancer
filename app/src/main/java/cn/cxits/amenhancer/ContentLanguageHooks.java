package cn.cxits.amenhancer;

import android.os.Bundle;
import java.util.Locale;

/** Installs independent request, persisted projection and official lyric boundaries. */
final class ContentLanguageHooks {
    private static long languageRevision=-1;
    private static volatile boolean legacy;
    private ContentLanguageHooks(){}
    static synchronized void onConfig(Bundle state){
        Bundle selected=state==null?null:state.getBundle("contentLanguages");if(selected==null)return;
        long incoming=selected.getLong("revision",0);if(incoming<languageRevision)return;languageRevision=incoming;
        Bundle effective=effectiveConfiguration(state,hostLocale());
        ContentLanguage700RequestHooks.onConfig(effective);
        ContentLanguage700Metadata.onConfig(effective);
        ContentLanguageLyricsHooks.onConfig(effective);
        if(legacy){
            ContentLanguageRequestHooks.onConfig(effective);
            ContentLanguageRuntime.onConfig(effective);
        }
    }
    /** Resolve the one reading preference in the host process for all consumers.
     * The broker's persisted automatic choice and its other settings are never rewritten. */
    static Bundle effectiveConfiguration(Bundle state,Locale hostLocale){
        Bundle selected=state==null?null:state.getBundle("contentLanguages");
        if(selected==null||(!selected.containsKey("contentLanguage")
                &&!"automatic".equals(selected.getString("lyricSelectionMode",""))))return state;
        String requested=ContentLanguagePolicy.normalize(selected.getString("contentLanguage",selected.getString("catalogLanguage","")));
        String resolved=requested.isEmpty()?languageForLocale(hostLocale):requested;
        Bundle effective=new Bundle(state),content=new Bundle(selected);
        content.putString("catalogLanguage",resolved);content.putString("lyricTranslationLanguage",resolved);
        content.putString("lyricSelectionMode","automatic");
        content.putString("lyricOriginalScript","");content.putString("lyricPronunciationLanguage","");content.putString("lyricPronunciationScript","");
        content.putString("lyricTranslationDisplay","host");content.putString("lyricPronunciationDisplay","host");
        effective.putBundle("contentLanguages",content);return effective;
    }
    static String languageForLocale(Locale locale){
        if(locale==null||locale.getLanguage().isEmpty())return "";
        String language=locale.getLanguage();
        if("zh".equals(language)){
            if("Hant".equals(locale.getScript()))return "zh-Hant";
            if("Hans".equals(locale.getScript()))return "zh-Hans";
            String country=locale.getCountry();
            return "TW".equals(country)||"HK".equals(country)||"MO".equals(country)?"zh-Hant":"zh-Hans";
        }
        String tag=locale.toLanguageTag(),fallback="";
        for(String candidate:ContentLanguagePolicy.choices()){
            if(candidate.isEmpty())continue;
            if(candidate.equalsIgnoreCase(tag))return candidate;
            if(fallback.isEmpty()&&Locale.forLanguageTag(candidate).getLanguage().equals(language))fallback=candidate;
        }
        return fallback;
    }
    private static Locale hostLocale(){
        try{
            if(HostRuntime.context!=null){
                android.content.res.Configuration configuration=HostRuntime.context.getResources().getConfiguration();
                if(android.os.Build.VERSION.SDK_INT>=24&&!configuration.getLocales().isEmpty())return configuration.getLocales().get(0);
                if(configuration.locale!=null)return configuration.locale;
            }
        }catch(RuntimeException unavailable){ /* Host initialization may precede resource configuration. */ }
        return Locale.getDefault();
    }
    static void install(ClassLoader loader,boolean legacyHost){
        ContentLanguageTrace.bindInjectedBuild(BuildStamp.ID,BuildStamp.COMMIT);
        legacy=legacyHost;
        if(!legacyHost)return;
        try{ContentLanguageRequestHooks.install(loader);}catch(Throwable error){report("CONTENT_REQUEST_HOOK_UNAVAILABLE",error);}
        try{ContentLanguageLyricsHooks.install(loader);}catch(Throwable error){report("CONTENT_LYRICS_HOOK_UNAVAILABLE",error);}
        try{ContentLanguageRuntime.install(loader);}catch(Throwable error){report("CONTENT_DISPLAY_HOOK_UNAVAILABLE",error);}
    }
    private static void report(String event,Throwable error){
        if(error instanceof VirtualMachineError||error instanceof ThreadDeath)throw (Error)error;
        HostRuntime.log(event,error.getClass().getSimpleName());
    }
}
