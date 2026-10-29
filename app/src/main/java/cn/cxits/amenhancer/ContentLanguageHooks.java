package cn.cxits.amenhancer;

import android.os.Bundle;

/** Installs independent request, persisted projection and official lyric boundaries. */
final class ContentLanguageHooks {
    private static long languageRevision=-1;
    private ContentLanguageHooks(){}
    static synchronized void onConfig(Bundle state){
        Bundle selected=state==null?null:state.getBundle("contentLanguages");if(selected==null)return;
        long incoming=selected.getLong("revision",0);if(incoming<languageRevision)return;languageRevision=incoming;
        ContentLanguageRequestHooks.onConfig(state);
        ContentLanguageLyricsHooks.onConfig(state);
        ContentLanguageRuntime.onConfig(state);
    }
    static void install(ClassLoader loader){
        ContentLanguageTrace.bindInjectedBuild(BuildStamp.ID,BuildStamp.COMMIT);
        try{ContentLanguageRequestHooks.install(loader);}catch(Throwable error){report("CONTENT_REQUEST_HOOK_UNAVAILABLE",error);}
        try{ContentLanguageLyricsHooks.install(loader);}catch(Throwable error){report("CONTENT_LYRICS_HOOK_UNAVAILABLE",error);}
        try{ContentLanguageRuntime.install(loader);}catch(Throwable error){report("CONTENT_DISPLAY_HOOK_UNAVAILABLE",error);}
    }
    private static void report(String event,Throwable error){
        if(error instanceof VirtualMachineError||error instanceof ThreadDeath)throw (Error)error;
        HostRuntime.log(event,error.getClass().getSimpleName());
    }
}
