package cn.cxits.amenhancer.tests;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Locale;

/** Confirms local language policy never alters Android UI locale, account or USB route intent. */
public final class ContentLanguageChecks extends Instrumentation {
    public static final class FakeLyricsViewModel {public String currentSystemLyricsLanguage="en-US";}
    int checks;StringBuilder log=new StringBuilder();
    void ok(boolean condition,String what){checks++;if(!condition)throw new AssertionError(what);log.append("PASS ").append(what).append('\n');}
    Bundle ipc(String op,Bundle b){return getTargetContext().getContentResolver().call(Uri.parse("content://cn.cxits.amenhancer.config/control"),op,null,b);}
    static Object call(Class<?> type,String name,Class<?>[] types,Object... args)throws Throwable{
        Method method=type.getDeclaredMethod(name,types);method.setAccessible(true);
        try{return method.invoke(null,args);}catch(InvocationTargetException error){throw error.getCause();}
    }
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    @Override public void onStart(){Bundle finish=new Bundle();Bundle oldSettings=null;
        try{
            ClassLoader cl=getTargetContext().getClassLoader();
            Class<?> runtime=Class.forName("cn.cxits.amenhancer.HostRuntime",true,cl);
            Class<?> hooks=Class.forName("cn.cxits.amenhancer.ContentLanguageHooks",true,cl);
            Class<?> policy=Class.forName("cn.cxits.amenhancer.ContentLanguagePolicy",true,cl);
            Bundle initial=ipc("read",null);ok(initial!=null,"module settings readable");
            oldSettings=initial.getBundle("contentLanguages");ok(oldSettings!=null,"content languages separate from output preferences");
            Locale originalLocale=Locale.getDefault();
            String mode=initial.getString("mode","off");long routeRevision=initial.getLong("revision");
            Bundle settings=new Bundle();settings.putString("op","contentLanguages");
            settings.putString("catalogLanguage","ja-JP");settings.putString("lyricTranslationLanguage","zh-Hans");
            Bundle updated=ipc("hostSettings",settings);
            Bundle saved=updated.getBundle("contentLanguages");
            ok(saved!=null&&"ja-JP".equals(saved.getString("catalogLanguage")),"metadata language persisted independently");
            ok("zh-Hans".equals(saved.getString("lyricTranslationLanguage")),"lyrics translation language persisted independently");
            ok("official-original".equals(saved.getString("lyricOriginalMode")),"official lyric original remains unchanged");
            ok(updated.getLong("revision")==routeRevision,"language changes never trigger USB route revision");
            ok(mode.equals(updated.getString("mode","off")),"language changes never arm or stop audio");
            ok(originalLocale.equals(Locale.getDefault()),"global Android and Apple Music UI locale not changed");
            call(runtime,"applyConfiguration",new Class<?>[]{Bundle.class},updated);
            Field cat=hooks.getDeclaredField("catalog"),lyr=hooks.getDeclaredField("lyrics");cat.setAccessible(true);lyr.setAccessible(true);
            ok("ja-JP".equals(cat.get(null))&&"zh-Hans".equals(lyr.get(null)),"running host receives separate content-only locale selections");
            FakeLyricsViewModel lyricsModel=new FakeLyricsViewModel();
            Field original=FakeLyricsViewModel.class.getField("currentSystemLyricsLanguage");
            Method apply=hooks.getDeclaredMethod("applyLyricPreference",Field.class,Object.class);apply.setAccessible(true);
            apply.invoke(null,original,lyricsModel);
            ok("zh-Hans".equals(lyricsModel.currentSystemLyricsLanguage),"active lyric target receives chosen official language preference");
            Bundle auto=new Bundle(updated),autoLanguages=new Bundle(saved);
            autoLanguages.putString("lyricTranslationLanguage","");auto.putBundle("contentLanguages",autoLanguages);
            call(runtime,"applyConfiguration",new Class<?>[]{Bundle.class},auto);
            apply.invoke(null,original,lyricsModel);
            ok("en-US".equals(lyricsModel.currentSystemLyricsLanguage),"restoring auto reverts the original lyric locale on an existing view model");
            call(runtime,"applyConfiguration",new Class<?>[]{Bundle.class},updated);
            Object localized=call(policy,"normalize",new Class<?>[]{String.class},"ZH-hans");
            ok("zh-Hans".equals(localized),"canonical target tag applied");
            Bundle wrong=new Bundle();wrong.putString("op","contentLanguages");wrong.putString("catalogLanguage","../../invalid");wrong.putString("lyricTranslationLanguage","zh-Hans");
            boolean rejected=false;try{ipc("hostSettings",wrong);}catch(IllegalArgumentException|SecurityException expected){rejected=true;}
            ok(rejected,"invalid language tags cannot be saved");
            ok("ja-JP".equals(ipc("read",null).getBundle("contentLanguages").getString("catalogLanguage")),"bad request did not overwrite valid config");
            finish.putString("stream",log+"\nCONTENT_LANGUAGE_CHECKS_PASSED="+checks+"\nNo Apple account, lyrics text or USB device required.\n");
            finish(Activity.RESULT_OK,finish);
        }catch(Throwable error){StringWriter sw=new StringWriter();error.printStackTrace(new PrintWriter(sw));finish.putString("stream",log+"\nFAILED\n"+sw);finish(1,finish);}
        finally{if(oldSettings!=null)try{Bundle restore=new Bundle();restore.putString("op","contentLanguages");restore.putString("catalogLanguage",oldSettings.getString("catalogLanguage",""));restore.putString("lyricTranslationLanguage",oldSettings.getString("lyricTranslationLanguage",""));Bundle state=ipc("hostSettings",restore);Class<?> runtime=Class.forName("cn.cxits.amenhancer.HostRuntime",true,getTargetContext().getClassLoader());call(runtime,"applyConfiguration",new Class<?>[]{Bundle.class},state);}catch(Throwable ignored){}
        }
    }
}
