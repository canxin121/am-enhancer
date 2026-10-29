#!/usr/bin/env python3
"""Real module content preferences against synthetic Android storage; no device."""
from pathlib import Path
import ast, subprocess
root=Path('build/content-preferences-fixtures');src=root/'src';classes=root/'classes';classes.mkdir(parents=True,exist_ok=True)
tree=ast.parse(Path('tests/test_content_request_fixtures.py').read_text())
base=next(ast.literal_eval(n.value) for n in tree.body if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=='fixtures' for t in n.targets))
fixtures={'android/os/Bundle.java':base['android/os/Bundle.java'].replace('public final class Bundle {','public final class Bundle { public String getString(String k){return getString(k,null);} public boolean containsKey(String k){return values.containsKey(k);}'),
'android/content/SharedPreferences.java':r'''package android.content;public interface SharedPreferences{String getString(String k,String fallback);long getLong(String k,long fallback);Editor edit();interface Editor{Editor putString(String k,String v);Editor putLong(String k,long v);boolean commit();}}''',
'cn/cxits/amenhancer/ContentLanguagePreferencesFixtureTests.java':r'''
package cn.cxits.amenhancer;
import android.os.Bundle;import android.content.SharedPreferences;import java.util.*;
public final class ContentLanguagePreferencesFixtureTests{
 static int checks;static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
 static final class Disk implements SharedPreferences{
  final Map<String,Object> data=new HashMap<>();boolean fail;
  public String getString(String k,String d){Object v=data.get(k);return v instanceof String?(String)v:d;}
  public long getLong(String k,long d){Object v=data.get(k);return v instanceof Long?((Long)v).longValue():d;}
  public Editor edit(){return new Editor(){final Map<String,Object> staged=new HashMap<>();public Editor putString(String k,String v){staged.put(k,v);return this;}public Editor putLong(String k,long v){staged.put(k,v);return this;}public boolean commit(){if(fail)return false;data.putAll(staged);return true;}};}
 }
 static Bundle selection(String region){Bundle b=new Bundle();b.putString("catalogLanguage","zh-Hans");b.putString("lyricTranslationLanguage","en-US");b.putString("editorialStorefront",region);return b;}
 public static void main(String[]args){
  Disk d=new Disk();d.data.put("routeRevision",41L);d.data.put("outputRevision",72L);d.data.put("accountStorefront","tr");
  Locale locale=Locale.getDefault();Bundle initial=ContentLanguagePreferences.read(d);
  check(initial.getString("editorialStorefront","missing").equals(""),"editorial display defaults to the account storefront");
  Bundle saved=ContentLanguagePreferences.save(d,selection("CN"));check(saved.getString("editorialStorefront").equals("cn"),"explicit display storefront is canonical and persisted");
  check(saved.getLong("revision",0)==1,"one atomic content transaction increments once");
  check(d.getLong("routeRevision",0)==41&&d.getLong("outputRevision",0)==72,"display storefront never increments audio revisions");
  check(d.getString("accountStorefront","").equals("tr")&&Locale.getDefault().equals(locale),"account storefront and system locale unchanged");
  check(ContentLanguagePreferences.save(d,selection("cn")).getLong("revision",0)==1,"identical display choice is revision no-op");
  Bundle old=new Bundle();old.putString("catalogLanguage","zh-Hans");old.putString("lyricTranslationLanguage","en-US");
  check(ContentLanguagePreferences.save(d,old).getString("editorialStorefront").equals("cn"),"old settings clients retain display region");
  Bundle next=selection("tw");next.putString("lyricOriginalScript","Hant");saved=ContentLanguagePreferences.save(d,next);
  check(saved.getLong("revision",0)==2&&saved.getString("editorialStorefront").equals("tw")&&saved.getString("lyricOriginalScript").equals("Hant"),"region and lyric changes commit together");
  for(String invalid:new String[]{"zz"," cn","cn ","../cn","cn?token=x","https://example.invalid","cn/us"}){
   Map<String,Object> before=new HashMap<>(d.data);Bundle bad=selection(invalid);bad.putString("catalogLanguage","ja-JP");
   try{ContentLanguagePreferences.save(d,bad);throw new AssertionError("invalid display region accepted");}catch(IllegalArgumentException expected){checks++;}
   check(d.data.equals(before),"invalid region cannot partially change valid language or revisions");
  }
  Map<String,Object> before=new HashMap<>(d.data);d.fail=true;
  try{ContentLanguagePreferences.save(d,selection("hk"));throw new AssertionError("failed persistence accepted");}catch(IllegalStateException expected){checks++;}
  check(d.data.equals(before),"failed persistent transaction retains prior choices");d.fail=false;
  Disk cold=new Disk();cold.data.putAll(d.data);check(ContentLanguagePreferences.read(cold).getString("editorialStorefront").equals("tw"),"cold settings read restores selected region");
  check(ContentLanguagePreferences.save(d,selection("")).getString("editorialStorefront").equals(""),"follow account can be restored independently");
  d.data.put("contentEditorialStorefront","../invalid");check(ContentLanguagePreferences.read(d).getString("editorialStorefront").equals(""),"damaged stored region fails closed");
  System.out.println("Content preferences: "+checks+" production storage assertions; synthetic Android only");
 }
}'''}
for rel,data in fixtures.items():
 p=src/rel;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(data)
sources=[*map(str,src.rglob('*.java'))]+['app/src/main/java/cn/cxits/amenhancer/'+n+'.java' for n in ['ContentLanguageCache','ContentLanguageSourcePolicy','ContentLanguagePolicy','ContentLanguageLyricsPolicy','ContentLanguagePreferences']]
subprocess.run(['javac','--release','8','-d',str(classes),*sources],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ContentLanguagePreferencesFixtureTests'],check=True)
