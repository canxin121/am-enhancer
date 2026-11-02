#!/usr/bin/env python3
"""Production unified settings and migration; synthetic Android storage only."""
from pathlib import Path
import argparse
import subprocess

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--build-dir", default="build/content-preferences-fixtures")
args = parser.parse_args()
root = Path(args.build_dir)
src, classes = root / "src", root / "classes"
classes.mkdir(parents=True, exist_ok=True)
fixtures = {
"android/os/Bundle.java": r'''
package android.os;
import java.util.*;
public final class Bundle {
 private final Map<String,Object> values=new HashMap<>();
 public boolean containsKey(String k){return values.containsKey(k);}
 public String getString(String k){return getString(k,null);}
 public String getString(String k,String d){Object v=values.get(k);return v instanceof String?(String)v:d;}
 public long getLong(String k,long d){Object v=values.get(k);return v instanceof Long?(Long)v:d;}
 public void putString(String k,String v){values.put(k,v);}public void putLong(String k,long v){values.put(k,v);}
}
''',
"android/content/SharedPreferences.java": r'''
package android.content;
public interface SharedPreferences {
 String getString(String k,String fallback);long getLong(String k,long fallback);Editor edit();
 interface Editor {Editor putString(String k,String v);Editor putLong(String k,long v);Editor remove(String k);boolean commit();}
}
''',
"cn/cxits/amenhancer/ContentLanguagePreferencesFixtureTests.java": r'''
package cn.cxits.amenhancer;
import android.os.Bundle;
import android.content.SharedPreferences;
import java.util.*;

public final class ContentLanguagePreferencesFixtureTests {
 private static int checks;
 private static final String[] LEGACY={
  "contentCatalogLanguage","contentLyricTranslationLanguage","contentLyricOriginalScript",
  "contentLyricPronunciationLanguage","contentLyricPronunciationScript",
  "contentLyricTranslationDisplay","contentLyricPronunciationDisplay"
 };
 private static void check(boolean v,String message){checks++;if(!v)throw new AssertionError(message);}
 private static void rejects(Class<? extends RuntimeException> type,Runnable action,String message){
  checks++;
  try{action.run();}catch(RuntimeException error){
   if(type.isInstance(error))return;throw new AssertionError(message+": wrong exception",error);
  }
  throw new AssertionError(message+": accepted");
 }
 static final class Disk implements SharedPreferences {
  final Map<String,Object> data=new HashMap<>();boolean fail;int attempts,commits;
  public String getString(String k,String d){Object v=data.get(k);return v instanceof String?(String)v:d;}
  public long getLong(String k,long d){Object v=data.get(k);return v instanceof Long?(Long)v:d;}
  public Editor edit(){return new Editor(){
   final Map<String,Object> staged=new HashMap<>();final Set<String> removed=new HashSet<>();
   public Editor putString(String k,String v){staged.put(k,v);removed.remove(k);return this;}
   public Editor putLong(String k,long v){staged.put(k,v);removed.remove(k);return this;}
   public Editor remove(String k){staged.remove(k);removed.add(k);return this;}
   public boolean commit(){attempts++;if(fail)return false;for(String k:removed)data.remove(k);data.putAll(staged);commits++;return true;}
  };}
 }
 private static Bundle choice(String language,String region){
  Bundle b=new Bundle();b.putString("contentLanguage",language);if(region!=null)b.putString("editorialStorefront",region);return b;
 }
 private static Bundle oldChoice(String language,String region){
  Bundle b=new Bundle();b.putString("catalogLanguage",language);if(region!=null)b.putString("editorialStorefront",region);return b;
 }
 private static Disk legacy(String catalog,String translation,String region,long revision){
  Disk d=new Disk();if(catalog!=null)d.data.put("contentCatalogLanguage",catalog);
  if(translation!=null)d.data.put("contentLyricTranslationLanguage",translation);
  d.data.put("contentEditorialStorefront",region);d.data.put("contentLanguageRevision",revision);
  d.data.put("contentLyricOriginalScript","Hant");d.data.put("contentLyricPronunciationLanguage","ja-JP");
  d.data.put("contentLyricPronunciationScript","Latn");d.data.put("contentLyricTranslationDisplay","off");
  d.data.put("contentLyricPronunciationDisplay","on");return d;
 }
 private static void unified(Bundle b,String language,String region,String stage){
  check(language.equals(b.getString("contentLanguage"))&&language.equals(b.getString("catalogLanguage"))
    &&language.equals(b.getString("lyricTranslationLanguage")),stage+": catalog and translation derive from one reading language");
  check(region.equals(b.getString("editorialStorefront")),stage+": display region retained");
  check(b.getLong("schema",-1)==2&&"automatic".equals(b.getString("lyricSelectionMode"))
    &&"official-original".equals(b.getString("lyricOriginalMode")),stage+": unified automatic schema is explicit");
  check("".equals(b.getString("lyricOriginalScript"))&&"".equals(b.getString("lyricPronunciationLanguage"))
    &&"".equals(b.getString("lyricPronunciationScript"))&&"host".equals(b.getString("lyricTranslationDisplay"))
    &&"host".equals(b.getString("lyricPronunciationDisplay")),stage+": retired lyric controls cannot affect selection or display");
 }
 private static void canonical(Disk d,String language,String region,long revision,String stage){
  check(language.equals(d.getString("contentLanguage",null))&&region.equals(d.getString("contentEditorialStorefront",null))
    &&d.getLong("contentLanguageSchema",-1)==2&&d.getLong("contentLanguageRevision",-1)==revision,
    stage+": canonical language, region, schema and revision persisted together");
  for(String key:LEGACY)check(!d.data.containsKey(key),stage+": removed "+key);
 }
 private static void migration(){
  Disk d=legacy("ZH-hans","en-US","TW",17);
  d.data.put("routeRevision",41L);d.data.put("outputRevision",72L);d.data.put("usbAutoEnabled",true);d.data.put("accountStorefront","tr");
  Bundle b=ContentLanguagePreferences.read(d);
  unified(b,"zh-Hans","tw","old catalog takes precedence over conflicting translation");
  check(b.getLong("revision",-1)==17&&d.attempts==1&&d.commits==1,"first read migrates once without changing revision");
  canonical(d,"zh-Hans","tw",17,"migration");
  Map<String,Object> after=new HashMap<>(d.data);
  ContentLanguagePreferences.read(d);ContentLanguagePreferences.read(d);
  check(d.attempts==1&&d.data.equals(after),"repeated reads are migration and revision no-ops");
  check(d.getLong("routeRevision",0)==41&&d.getLong("outputRevision",0)==72
    &&Boolean.TRUE.equals(d.data.get("usbAutoEnabled"))&&"tr".equals(d.getString("accountStorefront","")),
    "migration preserves USB, audio revisions and actual account storefront");
  for(String catalog:new String[]{null,"","AuTo"}){
   Disk fallback=legacy(catalog,"KO-kr","jp",9);
   unified(ContentLanguagePreferences.read(fallback),"ko-KR","jp","supported old translation fallback");
   check(fallback.commits==1&&fallback.getLong("contentLanguageRevision",-1)==9,"fallback is one migration at the existing revision");
  }
  for(String unsupported:new String[]{"fil-PH","not_a_tag","en"})
   unified(ContentLanguagePreferences.read(legacy("",unsupported,"cn",4)),"","cn","unsupported old translation follows host");
  unified(ContentLanguagePreferences.read(legacy("../../invalid","zh-Hans","../invalid",6)),"","",
    "invalid nonempty catalog cannot be replaced by an unrelated lyric preference");
  Disk cold=new Disk();cold.data.putAll(after);
  unified(ContentLanguagePreferences.read(cold),"zh-Hans","tw","cold schema-2 read");
  check(cold.attempts==0,"cold canonical preferences need no migration write");
  cold.data.put("contentCatalogLanguage","ja-JP");cold.data.put("contentLyricTranslationLanguage","fr-FR");
  cold.data.put("contentLyricPronunciationLanguage","ko-KR");cold.data.put("contentLyricPronunciationDisplay","off");
  unified(ContentLanguagePreferences.read(cold),"zh-Hans","tw","stale old keys cannot override schema-2 settings");
  check(cold.attempts==0,"stale independent fields cannot trigger repeated migrations");
 }
 private static void saves(){
  Disk d=new Disk();d.data.put("routeRevision",41L);d.data.put("outputRevision",72L);d.data.put("accountStorefront","tr");
  unified(ContentLanguagePreferences.read(d),"","","fresh defaults");
  check(d.getLong("contentLanguageRevision",-1)==0&&d.commits==1,"fresh initialization does not invent a selection revision");
  Bundle b=ContentLanguagePreferences.save(d,choice("ZH-hans","CN"));
  unified(b,"zh-Hans","cn","new two-field request");
  check(b.getLong("revision",-1)==1&&d.commits==2,"changing both controls is one transaction and one revision");
  int attempts=d.attempts;
  check(ContentLanguagePreferences.save(d,choice("zh-Hans","cn")).getLong("revision",-1)==1&&d.attempts==attempts,
    "same effective settings avoid even a redundant commit");
  Bundle retired=choice("zh-Hans",null);
  retired.putString("catalogLanguage","../../ignored");retired.putString("lyricTranslationLanguage","not_a_tag");
  retired.putString("lyricOriginalScript","invalid-script");retired.putString("lyricPronunciationLanguage","x-invalid");
  retired.putString("lyricPronunciationScript","Latn-Hans");retired.putString("lyricTranslationDisplay","true");
  retired.putString("lyricPronunciationDisplay","yes");retired.putString("lyricSelectionMode","manual");
  retired.putLong("revision",99);retired.putLong("schema",1);
  unified(ContentLanguagePreferences.save(d,retired),"zh-Hans","cn","canonical input wins and retired overrides are ignored");
  check(d.attempts==attempts&&d.getLong("contentLanguageRevision",-1)==1,"retired inputs and client revision cannot create a change");
  Bundle compatibility=oldChoice("JA-jp",null);compatibility.putString("lyricTranslationLanguage","ko-KR");
  b=ContentLanguagePreferences.save(d,compatibility);
  unified(b,"ja-JP","cn","catalog-only compatibility updates unified language and retains region");
  check(b.getLong("revision",-1)==2,"changed old catalog input increments once");
  b=ContentLanguagePreferences.save(d,choice("ja-JP","tw"));unified(b,"ja-JP","tw","region-only change");
  check(b.getLong("revision",-1)==3,"region change increments content revision");
  b=ContentLanguagePreferences.save(d,choice("auto",null));unified(b,"","tw","automatic language retains region");
  check(b.getLong("revision",-1)==4,"restoring automatic language increments once");
  b=ContentLanguagePreferences.save(d,choice("",""));unified(b,"","","follow-account region restored");
  check(b.getLong("revision",-1)==5,"restoring automatic region increments once");
  check(d.getLong("routeRevision",0)==41&&d.getLong("outputRevision",0)==72&&"tr".equals(d.getString("accountStorefront","")),
    "saves never change audio revisions or account storefront");
  Disk combined=legacy("en-US","zh-Hans","us",10);
  unified(ContentLanguagePreferences.save(combined,choice("ja-JP","jp")),"ja-JP","jp","first save migrates and changes selection");
  check(combined.commits==1&&combined.getLong("contentLanguageRevision",-1)==11,"migration plus save is one commit and one revision");
  canonical(combined,"ja-JP","jp",11,"combined save");
  Disk unchanged=legacy("ja-JP","zh-Hans","jp",8);ContentLanguagePreferences.save(unchanged,oldChoice("ja-JP",null));
  check(unchanged.commits==1&&unchanged.getLong("contentLanguageRevision",-1)==8,"unchanged first compatibility save only migrates");
 }
 private static void invalidInputs(){
  Disk d=legacy("en-US","zh-Hans","us",20);
  String[][] badValues={{"contentLanguage","../../invalid"},{"contentLanguage","en_US"},
   {"contentLanguage","fil-PH"},{"contentLanguage"," ja-JP"},{"editorialStorefront","zz"},
   {"editorialStorefront"," cn"},{"editorialStorefront","cn "},{"editorialStorefront","../cn"},
   {"editorialStorefront","cn?token=x"},{"editorialStorefront","https://example.invalid"},{"editorialStorefront","cn/us"}};
  for(String[] bad:badValues){
   Map<String,Object> before=new HashMap<>(d.data);Bundle input=choice("ja-JP","jp");input.putString(bad[0],bad[1]);
   rejects(IllegalArgumentException.class,()->ContentLanguagePreferences.save(d,input),"invalid "+bad[0]);
   check(d.data.equals(before)&&d.attempts==0,"invalid input cannot partially save another field or migrate storage");
  }
  Bundle lyricOnly=new Bundle();lyricOnly.putString("lyricTranslationLanguage","zh-Hans");lyricOnly.putString("editorialStorefront","cn");
  rejects(IllegalArgumentException.class,()->ContentLanguagePreferences.save(d,lyricOnly),"retired lyric field is not a language alias");
  rejects(IllegalArgumentException.class,()->ContentLanguagePreferences.save(d,null),"missing settings bundle");
  rejects(IllegalArgumentException.class,()->ContentLanguagePreferences.save(d,oldChoice("not_a_tag","jp")),"invalid old catalog input");
  check(d.attempts==0&&!d.data.containsKey("contentLanguageSchema"),"invalid requests leave legacy migration untouched");
  ContentLanguagePreferences.read(d);Map<String,Object> before=new HashMap<>(d.data);int attempts=d.attempts;
  rejects(IllegalArgumentException.class,()->ContentLanguagePreferences.save(d,choice("ja-JP","../cn")),"invalid canonical region");
  check(d.data.equals(before)&&d.attempts==attempts,"canonical invalid save remains atomic");
  d.data.put("contentEditorialStorefront","../invalid");unified(ContentLanguagePreferences.read(d),"en-US","","damaged stored region fails closed");
  d.data.put("contentLanguage","not_a_tag");unified(ContentLanguagePreferences.read(d),"","","damaged canonical language cannot revive old choices");
 }
 private static void storageFailuresAndExhaustion(){
  Disk d=legacy("zh-Hans","en-US","cn",12);Map<String,Object> before=new HashMap<>(d.data);d.fail=true;
  rejects(IllegalStateException.class,()->ContentLanguagePreferences.read(d),"failed migration cannot return a successful snapshot");
  check(d.data.equals(before)&&d.attempts==1&&d.commits==0,"failed migration leaves old keys and schema entirely unchanged");
  d.fail=false;unified(ContentLanguagePreferences.read(d),"zh-Hans","cn","migration retries after storage recovery");
  check(d.attempts==2&&d.commits==1&&d.getLong("contentLanguageRevision",-1)==12,"migration retry commits once without incrementing revision");
  before=new HashMap<>(d.data);int commits=d.commits;d.fail=true;
  rejects(IllegalStateException.class,()->ContentLanguagePreferences.save(d,choice("ko-KR","kr")),"failed canonical save");
  check(d.data.equals(before)&&d.commits==commits,"failed save preserves both controls and revision");
  unified(ContentLanguagePreferences.read(d),"zh-Hans","cn","read after failed canonical save");d.fail=false;
  check(ContentLanguagePreferences.save(d,choice("ko-KR","kr")).getLong("revision",-1)==13,"recovered save uses the last committed revision");
  Disk combined=legacy("en-US","zh-Hans","us",6);combined.fail=true;before=new HashMap<>(combined.data);
  rejects(IllegalStateException.class,()->ContentLanguagePreferences.save(combined,choice("ja-JP","jp")),"failed first save plus migration");
  check(combined.data.equals(before)&&combined.attempts==1&&combined.commits==0,"failed first save cannot remove old choices or publish schema separately");
  Disk exhausted=legacy("ja-JP","en-US","jp",Long.MAX_VALUE);ContentLanguagePreferences.read(exhausted);
  check(ContentLanguagePreferences.save(exhausted,choice("ja-JP","jp")).getLong("revision",-1)==Long.MAX_VALUE,"exhaustion permits no-op saves and migration");
  before=new HashMap<>(exhausted.data);int attempts=exhausted.attempts;
  rejects(IllegalStateException.class,()->ContentLanguagePreferences.save(exhausted,choice("ko-KR","kr")),"exhausted changed revision");
  check(exhausted.data.equals(before)&&exhausted.attempts==attempts,"exhaustion cannot wrap revision or partially persist");
 }
 public static void main(String[] args){
  Locale original=Locale.getDefault(),display=Locale.getDefault(Locale.Category.DISPLAY),format=Locale.getDefault(Locale.Category.FORMAT);
  migration();saves();invalidInputs();storageFailuresAndExhaustion();
  check(original.equals(Locale.getDefault())&&display.equals(Locale.getDefault(Locale.Category.DISPLAY))
    &&format.equals(Locale.getDefault(Locale.Category.FORMAT)),"settings and migration never change process Locale");
  System.out.println("Content preferences: "+checks+" production storage assertions; synthetic Android only");
 }
}
''',
}
for relative, text in fixtures.items():
    destination = src / relative
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(text)
sources = [*map(str, src.rglob("*.java"))] + [
    "app/src/main/java/cn/cxits/amenhancer/" + name + ".java"
    for name in ("ContentLanguagePolicy", "ContentLanguagePreferences")
]
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes), *sources], check=True)
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.ContentLanguagePreferencesFixtureTests"], check=True)
