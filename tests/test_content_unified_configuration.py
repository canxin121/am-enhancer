#!/usr/bin/env python3
"""Exercise real unified configuration dispatch with synthetic Android resources.

The production ContentLanguageHooks and ContentLanguagePolicy are compiled intact.
Only Android storage/resource objects and the downstream consumer boundaries
are simulated. No device, network, Apple implementation or persistent user data is used.
"""
from pathlib import Path
import argparse
import subprocess


parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--build-dir", default="build/content-unified-configuration-fixtures")
parser.add_argument("--hooks", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguageHooks.java")
parser.add_argument("--policy", default="app/src/main/java/cn/cxits/amenhancer/ContentLanguagePolicy.java")
args = parser.parse_args()
repo = Path(__file__).resolve().parents[1]
root = repo / args.build_dir
src = root / "src"
classes = root / "classes"
classes.mkdir(parents=True, exist_ok=True)

fixtures = {
    "android/os/Bundle.java": r'''
package android.os;
import java.util.*;
public final class Bundle {
    private final Map<String,Object> values=new HashMap<>();
    public Bundle(){}
    public Bundle(Bundle other){values.putAll(other.values);}
    public boolean containsKey(String key){return values.containsKey(key);}
    public Set<String> keySet(){return values.keySet();}
    public Object get(String key){return values.get(key);}
    public Bundle getBundle(String key){return (Bundle)values.get(key);}
    public String getString(String key,String fallback){Object v=values.get(key);return v instanceof String?(String)v:fallback;}
    public long getLong(String key,long fallback){Object v=values.get(key);return v instanceof Long?(Long)v:fallback;}
    public int getInt(String key,int fallback){Object v=values.get(key);return v instanceof Integer?(Integer)v:fallback;}
    public boolean getBoolean(String key,boolean fallback){Object v=values.get(key);return v instanceof Boolean?(Boolean)v:fallback;}
    public void putBundle(String key,Bundle value){values.put(key,value);}
    public void putString(String key,String value){values.put(key,value);}
    public void putLong(String key,long value){values.put(key,value);}
    public void putInt(String key,int value){values.put(key,value);}
    public void putBoolean(String key,boolean value){values.put(key,value);}
}
''',
    "android/os/Build.java": r'''
package android.os;
public final class Build {public static final class VERSION {public static int SDK_INT=30;}}
''',
    "android/os/LocaleList.java": r'''
package android.os;
import java.util.Locale;
public final class LocaleList {
    private final Locale[] values;
    public LocaleList(Locale...values){this.values=values.clone();}
    public boolean isEmpty(){return values.length==0;}
    public Locale get(int index){return values[index];}
}
''',
    "android/content/res/Configuration.java": r'''
package android.content.res;
import java.util.Locale;
import android.os.LocaleList;
public final class Configuration {
    public Locale locale;
    private final LocaleList locales;
    public Configuration(Locale legacy,Locale...modern){locale=legacy;locales=new LocaleList(modern);}
    public LocaleList getLocales(){return locales;}
}
''',
    "android/content/res/Resources.java": r'''
package android.content.res;
public final class Resources {
    private final Configuration configuration;
    public boolean unavailable;
    public Resources(Configuration configuration){this.configuration=configuration;}
    public Configuration getConfiguration(){if(unavailable)throw new IllegalStateException("synthetic resources not ready");return configuration;}
}
''',
    "android/content/Context.java": r'''
package android.content;
import android.content.res.Resources;
public final class Context {
    private final Resources resources;
    public Context(Resources resources){this.resources=resources;}
    public Resources getResources(){return resources;}
}
''',
    "cn/cxits/amenhancer/HostRuntime.java": r'''
package cn.cxits.amenhancer;
final class HostRuntime {
    static android.content.Context context;
    static void log(String event,String detail){}
}
''',
    "cn/cxits/amenhancer/BuildStamp.java": r'''
package cn.cxits.amenhancer;
final class BuildStamp {
    static final String ID="synthetic-unified-configuration";
    static final String COMMIT="synthetic-configuration-source";
}
''',
    "cn/cxits/amenhancer/ContentLanguageTrace.java": r'''
package cn.cxits.amenhancer;
final class ContentLanguageTrace {static void bindInjectedBuild(String build,String commit){}}
''',
    "cn/cxits/amenhancer/ConfigurationConsumers.java": r'''
package cn.cxits.amenhancer;
import android.os.Bundle;
final class ConfigurationConsumers {
    static Bundle request,lyrics,runtime,request700,metadata700;
    static int requestCalls,lyricsCalls,runtimeCalls,request700Calls,metadata700Calls;
    static int total(){return requestCalls+lyricsCalls+runtimeCalls+request700Calls+metadata700Calls;}
}
final class ContentLanguageRequestHooks {
    static void onConfig(Bundle value){ConfigurationConsumers.request=value;ConfigurationConsumers.requestCalls++;}
    static void install(ClassLoader loader){}
}
final class ContentLanguage700RequestHooks {
    static void onConfig(Bundle value){ConfigurationConsumers.request700=value;ConfigurationConsumers.request700Calls++;}
}
final class ContentLanguage700Metadata {
    static void onConfig(Bundle value){ConfigurationConsumers.metadata700=value;ConfigurationConsumers.metadata700Calls++;}
}
final class ContentLanguageLyricsHooks {
    static void onConfig(Bundle value){ConfigurationConsumers.lyrics=value;ConfigurationConsumers.lyricsCalls++;}
    static void install(ClassLoader loader){}
}
final class ContentLanguageRuntime {
    static void onConfig(Bundle value){ConfigurationConsumers.runtime=value;ConfigurationConsumers.runtimeCalls++;}
    static void install(ClassLoader loader){}
}
''',
    "cn/cxits/amenhancer/ContentUnifiedConfigurationTests.java": r'''
package cn.cxits.amenhancer;

import android.os.Bundle;
import android.os.Build;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import java.util.*;

public final class ContentUnifiedConfigurationTests {
    static int checks;
    static long revision;
    static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    static void equal(Object actual,Object expected,String message){check(Objects.equals(actual,expected),message+"; expected="+expected+", actual="+actual);}
    static Locale locale(String tag){return Locale.forLanguageTag(tag);}
    static void host(String tag){Locale selected=locale(tag);host(selected,selected);}
    static Resources host(Locale legacy,Locale...modern){
        Resources resources=new Resources(new Configuration(legacy,modern));
        HostRuntime.context=new Context(resources);return resources;
    }
    static Bundle state(String language,long at){
        Bundle root=new Bundle(),content=new Bundle(),audio=new Bundle();
        content.putString("contentLanguage",language);
        content.putString("catalogLanguage","de-DE");
        content.putString("lyricTranslationLanguage","en-US");
        content.putString("lyricSelectionMode","legacy-manual");
        content.putString("lyricOriginalScript","Hans");
        content.putString("lyricPronunciationLanguage","ja-JP");
        content.putString("lyricPronunciationScript","Hans");
        content.putString("lyricTranslationDisplay","on");
        content.putString("lyricPronunciationDisplay","on");
        content.putString("editorialStorefront","cn");
        content.putLong("revision",at);content.putLong("schema",2);
        content.putString("otherContentField","retained");
        root.putBundle("contentLanguages",content);
        root.putString("mode","usb");root.putBoolean("usbAutoEnabled",true);
        root.putLong("revision",310);root.putLong("outputConfigRevision",54);
        audio.putInt("sampleRate",96000);audio.putString("route","synthetic-usb");
        root.putBundle("audio",audio);return root;
    }
    static Map<String,Object> frozen(Bundle bundle){
        Map<String,Object> result=new TreeMap<>();
        for(String key:bundle.keySet()){
            Object value=bundle.get(key);result.put(key,value instanceof Bundle?frozen((Bundle)value):value);
        }
        return result;
    }
    static Bundle dispatch(Bundle raw,String expected){
        Map<String,Object> before=frozen(raw);
        int requests=ConfigurationConsumers.requestCalls,lyrics=ConfigurationConsumers.lyricsCalls,runtime=ConfigurationConsumers.runtimeCalls;
        int requests700=ConfigurationConsumers.request700Calls;
        int metadata700=ConfigurationConsumers.metadata700Calls;
        ContentLanguageHooks.onConfig(raw);
        equal(ConfigurationConsumers.requestCalls,requests+1,"request consumer called exactly once");
        equal(ConfigurationConsumers.lyricsCalls,lyrics+1,"lyrics consumer called exactly once");
        equal(ConfigurationConsumers.runtimeCalls,runtime+1,"runtime consumer called exactly once");
        equal(ConfigurationConsumers.request700Calls,requests700+1,"7.0 catalog consumer called exactly once");
        equal(ConfigurationConsumers.metadata700Calls,metadata700+1,"7.0 display consumer called exactly once");
        Bundle effective=ConfigurationConsumers.request,content=effective.getBundle("contentLanguages");
        check(effective==ConfigurationConsumers.lyrics&&effective==ConfigurationConsumers.runtime
            &&effective==ConfigurationConsumers.request700&&effective==ConfigurationConsumers.metadata700,
            "7.0 catalog and display receive the same resolved language as the other consumers");
        check(effective!=raw,"unified root snapshot is cloned");
        check(content!=raw.getBundle("contentLanguages"),"unified content snapshot is cloned");
        equal(frozen(raw),before,"dispatch never changes stored/raw choices or other settings");
        equal(content.getString("catalogLanguage","missing"),expected,"metadata receives effective reading language");
        equal(content.getString("lyricTranslationLanguage","missing"),expected,"lyrics receive the same effective reading language");
        equal(content.getString("lyricSelectionMode","missing"),"automatic","canonical choice activates automatic lyric selection");
        for(String key:new String[]{"lyricOriginalScript","lyricPronunciationLanguage","lyricPronunciationScript"})
            equal(content.getString(key,"missing"),"","legacy manual choice is neutralized: "+key);
        equal(content.getString("lyricTranslationDisplay","missing"),"host","legacy forced translation display cannot survive");
        equal(content.getString("lyricPronunciationDisplay","missing"),"host","legacy forced pronunciation display cannot survive");
        Bundle selected=raw.getBundle("contentLanguages");
        equal(content.getString("contentLanguage","absent"),selected.getString("contentLanguage","absent"),"raw automatic or explicit language remains raw in derived snapshot");
        equal(content.getString("editorialStorefront","missing"),selected.getString("editorialStorefront","missing"),"display region is independent of resolved language");
        equal(content.get("revision"),selected.get("revision"),"content revision is not advanced by resolution");
        equal(content.get("schema"),selected.get("schema"),"schema or its absence is retained");
        equal(content.getString("otherContentField","missing"),selected.getString("otherContentField","missing"),"unrelated content field is retained");
        equal(effective.getString("mode","missing"),raw.getString("mode","missing"),"audio mode is unchanged");
        equal(effective.getBoolean("usbAutoEnabled",false),raw.getBoolean("usbAutoEnabled",false),"automatic USB preference is unchanged");
        equal(effective.get("revision"),raw.get("revision"),"outer configuration revision or its absence is unchanged");
        equal(effective.get("outputConfigRevision"),raw.get("outputConfigRevision"),"output revision or its absence is unchanged");
        check(effective.getBundle("audio")==raw.getBundle("audio"),"unrelated nested audio payload is retained intact");
        return effective;
    }
    static void apply(String hostTag,String selected,String expected){
        host(hostTag);dispatch(state(selected,++revision),expected);
    }
    public static void main(String[]args){
        Locale previousDefault=Locale.getDefault();int previousSdk=Build.VERSION.SDK_INT;
        try{
            // A conflicting process default proves the source is the host resources.
            Locale.setDefault(locale("fr-FR"));Build.VERSION.SDK_INT=30;
            ContentLanguageHooks.install(ContentUnifiedConfigurationTests.class.getClassLoader(),true);
            int initial=ConfigurationConsumers.total();
            ContentLanguageHooks.onConfig(null);ContentLanguageHooks.onConfig(new Bundle());
            equal(ConfigurationConsumers.total(),initial,"missing content configuration produces no consumer updates");

            apply("ja-JP","zh-Hans","zh-Hans");
            apply("zh-TW","en-GB","en-GB");

            host("ja-JP");Bundle automatic=state("",++revision);
            Bundle first=dispatch(automatic,"ja-JP");
            host("ko-KR");Bundle second=dispatch(automatic,"ko-KR");
            check(first!=second,"same revision is freshly resolved after host language changes");
            equal(first.getBundle("contentLanguages").getString("catalogLanguage",""),"ja-JP","previous consumer snapshot stays stable");
            equal(automatic.getBundle("contentLanguages").getString("contentLanguage","missing"),"","automatic remains the persisted choice");

            int settled=ConfigurationConsumers.total();
            Bundle newest=ConfigurationConsumers.request;
            host("zh-HK");ContentLanguageHooks.onConfig(state("zh-Hans",revision-1));
            equal(ConfigurationConsumers.total(),settled,"lower revision cannot update any consumer");
            check(ConfigurationConsumers.request==newest&&ConfigurationConsumers.lyrics==newest&&ConfigurationConsumers.runtime==newest,"stale revision retains the shared current snapshot");

            // Expected public choices are explicit examples, not a duplicate mapping algorithm.
            String[][] autoCases={
                {"zh-Hant-CN","zh-Hant"},{"zh-Hans-TW","zh-Hans"},
                {"zh-TW","zh-Hant"},{"zh-HK","zh-Hant"},{"zh-MO","zh-Hant"},
                {"zh-CN","zh-Hans"},{"zh-SG","zh-Hans"},{"zh","zh-Hans"},
                {"en-GB","en-GB"},{"en-US","en-US"},{"en-AU","en-US"},
                {"es-MX","es-MX"},{"es-AR","es-ES"},{"pt-PT","pt-BR"},
                {"ja","ja-JP"},{"ko","ko-KR"},{"id-ID","id-ID"},
                {"tr-TR","tr-TR"},{"fi-FI",""},{"und",""}
            };
            for(String[] example:autoCases)apply(example[0],"",example[1]);

            host(locale("en-US"),locale("zh-Hant"),locale("ja-JP"));
            dispatch(state("",++revision),"zh-Hant");
            host(locale("ja-JP"));dispatch(state("",++revision),"ja-JP");
            Build.VERSION.SDK_INT=23;
            host(locale("ko-KR"),locale("en-US"));dispatch(state("",++revision),"ko-KR");
            Build.VERSION.SDK_INT=30;

            Locale.setDefault(locale("en-GB"));HostRuntime.context=null;
            dispatch(state("",++revision),"en-GB");
            Resources unavailable=host(locale("ja-JP"),locale("ja-JP"));unavailable.unavailable=true;
            dispatch(state("",++revision),"en-GB");
            host((Locale)null);dispatch(state("",++revision),"en-GB");

            // Transitional schema-2 callers may advertise automatic mode before adding the canonical key.
            Bundle modeOnly=new Bundle(),modeContent=new Bundle();
            modeContent.putString("lyricSelectionMode","automatic");modeContent.putString("catalogLanguage","");
            modeContent.putString("lyricTranslationLanguage","en-US");modeContent.putString("lyricPronunciationLanguage","ja-JP");
            modeContent.putString("lyricOriginalScript","Hans");modeContent.putString("lyricPronunciationScript","Hans");
            modeContent.putString("lyricTranslationDisplay","on");modeContent.putString("lyricPronunciationDisplay","on");
            modeContent.putLong("revision",++revision);modeOnly.putBundle("contentLanguages",modeContent);
            host("es-MX");dispatch(modeOnly,"es-MX");
            check(!modeContent.containsKey("contentLanguage"),"transitional input is not assigned a new raw choice");
            modeContent.putString("catalogLanguage","ja-JP");modeContent.putLong("revision",++revision);
            host("de-DE");dispatch(modeOnly,"ja-JP");

            // Old callers retain their separate selections until explicitly migrated.
            Bundle legacy=new Bundle(),old=new Bundle();
            old.putString("catalogLanguage","zh-Hans");old.putString("lyricTranslationLanguage","fr-FR");
            old.putString("lyricPronunciationLanguage","ja-JP");old.putString("lyricPronunciationScript","Latn");
            old.putString("lyricOriginalScript","Hans");old.putString("lyricTranslationDisplay","on");
            old.putString("lyricPronunciationDisplay","off");old.putLong("revision",++revision);
            legacy.putBundle("contentLanguages",old);Map<String,Object> oldCopy=frozen(legacy);
            int legacyBefore=ConfigurationConsumers.total();ContentLanguageHooks.onConfig(legacy);
            equal(ConfigurationConsumers.total(),legacyBefore+5,"legacy configuration still reaches all boundaries");
            check(ConfigurationConsumers.request==legacy&&ConfigurationConsumers.lyrics==legacy&&ConfigurationConsumers.runtime==legacy
                    &&ConfigurationConsumers.request700==legacy&&ConfigurationConsumers.metadata700==legacy,
                "legacy dispatch preserves existing bundle identity");
            equal(frozen(legacy),oldCopy,"legacy separate lyric and display contracts remain untouched");
            equal(old.getString("lyricTranslationLanguage",""),"fr-FR","legacy lyrics do not inherit catalog language implicitly");
            equal(old.getString("lyricPronunciationScript",""),"Latn","legacy manual pronunciation remains available to old fixtures");

            ContentLanguageHooks.install(ContentUnifiedConfigurationTests.class.getClassLoader(),false);
            int modernBefore=ConfigurationConsumers.total();
            ContentLanguageHooks.onConfig(state("ja-JP",++revision));
            equal(ConfigurationConsumers.total(),modernBefore+3,"modern host dispatches to request, display and lyric policy");
            check(ConfigurationConsumers.request==legacy&&ConfigurationConsumers.runtime==legacy,
                "modern host leaves the 6.5.3 request and display consumers untouched");

            equal(ContentLanguageHooks.languageForLocale(null),"","null locale is safely unresolved");
            check(ContentLanguageHooks.effectiveConfiguration(null,locale("ja-JP"))==null,"null effective configuration remains absent");
            equal(Locale.getDefault(),locale("en-GB"),"resolution never changes process or system locale");
            System.out.println("Unified content configuration: "+checks+" production dispatch assertions; synthetic Android resources and consumer boundaries only");
        }finally{Locale.setDefault(previousDefault);Build.VERSION.SDK_INT=previousSdk;HostRuntime.context=null;}
    }
}
''',
}

fixture_sources = []
for relative, text in fixtures.items():
    target = src / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(text, encoding="utf-8")
    fixture_sources.append(str(target))

subprocess.run(
    ["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes),
     *fixture_sources, str(repo / args.hooks), str(repo / args.policy)],
    check=True,
)
subprocess.run(
    ["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentUnifiedConfigurationTests"],
    check=True,
)
