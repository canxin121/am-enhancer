#!/usr/bin/env python3
"""Real production 7.0 scoped catalog query & final network Locale hook,
compiled against audited synthetic 7.0 API and Xposed contracts."""
from pathlib import Path
import subprocess
import shutil
import re

# Independent source-backed settings model fixture provides the same Android
# Context, Bundle and XposedBridge API shape as the proven native settings path.
subprocess.run(['python3','tests/test_apple_music_700_settings_fixtures.py'],check=True,
               stdout=subprocess.DEVNULL)
root=Path('build/catalog700-fixtures')
source=root/'src'
classes=root/'classes'
source.mkdir(parents=True,exist_ok=True)
if classes.exists():shutil.rmtree(classes)
classes.mkdir()
fixtures={
'cn/cxits/amenhancer/ContentLanguagePreferences.java': '''
package cn.cxits.amenhancer;
final class ContentLanguagePreferences {
 static String safe(String language){
  return language!=null&&java.util.Arrays.asList("","zh-Hans","zh-Hant","ja-JP","en-US").contains(language)
    ?language:"";
 }
 static String safeEditorialStorefront(String region){
  return region!=null&&java.util.Arrays.asList("","cn","us","jp","tw").contains(region)?region:"";
 }
}''',
'com/apple/android/music/mediaapi/models/Song.java': '''
package com.apple.android.music.mediaapi.models;
public final class Song {}''',
'com/apple/android/music/mediaapi/repository/cmd/MediaApiQueryCmd.java': '''
package com.apple.android.music.mediaapi.repository.cmd;
import java.util.*;
public final class MediaApiQueryCmd {
 public final Set<Integer> sources;
 public final Boolean offlineMode;
 public final Object mediaEntity;
 public final String path,url;
 public final Map<String,String> urlQueryParams;
 public MediaApiQueryCmd(Builder owner){
  sources=owner.sources;offlineMode=owner.offlineMode;mediaEntity=owner.mediaEntity;
  path=owner.path;url=owner.url;urlQueryParams=owner.urlQueryParams;
 }
 public static final class Builder {
  public Set<Integer> sources=Collections.singleton(1);
  public boolean offlineMode=false;
  public Object mediaEntity;
  public String path="";
  public String url;
  public Map<String,String> urlQueryParams=Collections.emptyMap();
  public Builder withUrlQueryParams(Map<String,String> map){urlQueryParams=map;return this;}
  public Builder withPath(String value){path=value;url=null;return this;}
  public MediaApiQueryCmd build(){return new MediaApiQueryCmd(this);}
 }
}''',
'w9/Q.java': '''
package w9;
import java.util.*;
public final class Q{
 public static LinkedHashMap<String,String> q0(Map<String,String> input){
  LinkedHashMap<String,String> out=new LinkedHashMap<>(input);
  out.put("l","en-US"); // actual production 7.0 overwrites with Locale.getDefault()
  return out;
 }
}''',
'w9/a1.java': '''
package w9;
import java.util.*;import java.lang.reflect.*;
import de.robv.android.xposed.XposedBridge;
public final class a1 {
 @SuppressWarnings("unchecked")
 public static Map<String,String> invokeSuspend(Map<String,String> query)throws Exception {
  Method method=Q.class.getDeclaredMethod("q0",Map.class);
  return (Map<String,String>)XposedBridge.invoke(null,method,query);
 }
}''',
'w9/c1.java': '''
package w9;
import java.util.*;import java.lang.reflect.*;
import de.robv.android.xposed.XposedBridge;
public final class c1 {
 @SuppressWarnings("unchecked")
 public static Map<String,String> invokeSuspend(Map<String,String> query)throws Exception {
  Method method=Q.class.getDeclaredMethod("q0",Map.class);
  return (Map<String,String>)XposedBridge.invoke(null,method,query);
 }
}''',
'w9/e1.java': '''
package w9;
import java.util.*;import java.lang.reflect.*;
import de.robv.android.xposed.XposedBridge;
public final class e1 {
 @SuppressWarnings("unchecked")
 public static Map<String,String> invokeSuspend(Map<String,String> query)throws Exception {
  Method method=Q.class.getDeclaredMethod("q0",Map.class);
  return (Map<String,String>)XposedBridge.invoke(null,method,query);
 }
}''',
'w9/N0.java': '''
package w9;
import java.util.*;import java.lang.reflect.*;
import de.robv.android.xposed.XposedBridge;
public final class N0 {
 @SuppressWarnings("unchecked")
 public static Map<String,String> invokeSuspend(Map<String,String> query)throws Exception {
  Method method=Q.class.getDeclaredMethod("q0",Map.class);
  return (Map<String,String>)XposedBridge.invoke(null,method,query);
 }
}''',
'cn/cxits/amenhancer/AppleMusic700CatalogFixtures.java': r'''
package cn.cxits.amenhancer;
import android.content.Context;
import android.os.Bundle;
import java.lang.reflect.*;
import java.util.*;
import com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd;
import com.apple.android.music.mediaapi.models.Song;
import de.robv.android.xposed.XposedBridge;
public final class AppleMusic700CatalogFixtures{
 static int checks;
 static void check(boolean good,String reason){checks++;if(!good)throw new AssertionError(reason);}
 static final Method build,finalizer;
 static{
  try{
   build=MediaApiQueryCmd.Builder.class.getDeclaredMethod("build");
   finalizer=w9.Q.class.getDeclaredMethod("q0",Map.class);
  }catch(Exception error){throw new RuntimeException(error);}
 }
 @SuppressWarnings("unchecked")
 static MediaApiQueryCmd built(MediaApiQueryCmd.Builder builder)throws Exception{
  return (MediaApiQueryCmd)XposedBridge.invoke(builder,build);
 }
 @SuppressWarnings("unchecked")
 static Map<String,String> backend(Map<String,String> m)throws Exception{
  return (Map<String,String>)XposedBridge.invoke(null,finalizer,m);
 }
 static Bundle state(String locale,String region,long rev){
  Bundle config=new Bundle(),p=new Bundle();
  p.putString("contentLanguage",locale);
  p.putString("editorialStorefront",region);
  p.putLong("revision",rev);
  config.putBundle("contentLanguages",p);
  return config;
 }
 static MediaApiQueryCmd.Builder song(){
  MediaApiQueryCmd.Builder b=new MediaApiQueryCmd.Builder();
  b.mediaEntity=new Song();b.url="https://music.apple.com/us/song/12345";
  return b;
 }
 static MediaApiQueryCmd.Builder charts(){
  MediaApiQueryCmd.Builder b=new MediaApiQueryCmd.Builder();
  b.path="/v1/catalog/us/charts";
  return b;
 }
 public static void main(String[] args)throws Exception{
  Context context=new Context();
  context.manager.info.versionName="7.0.1";
  ContentLanguage700RequestHooks.install(context,AppleMusic700CatalogFixtures.class.getClassLoader());
  check(XposedBridge.hooks.isEmpty(),"7.0.1 cannot inherit audited 7.0.0 finalizer contract");
  context.manager.info.versionName="7.0.0";
  ContentLanguage700RequestHooks.install(context,AppleMusic700CatalogFixtures.class.getClassLoader());
  check(XposedBridge.hooks.size()==2,"only the catalog query Builder and real q0 lower finalizer are hooked");

  Bundle persisted=state("zh-Hans","cn",14);
  ContentLanguage700RequestHooks.onConfig(persisted);
  Map<String,String> original=Collections.singletonMap("views","light");
  MediaApiQueryCmd.Builder catalogSong=song();
  catalogSong.urlQueryParams=original;
  MediaApiQueryCmd cmd=built(catalogSong);
  check("zh-Hans".equals(cmd.urlQueryParams.get("l")),
       "catalog song data is requested in the saved explicit Chinese reading language");
  check(!original.containsKey("l")&&cmd.urlQueryParams!=original,
       "host's original map is never mutated or used as a cross-query shared object");
  check("https://music.apple.com/us/song/12345".equals(cmd.url)
       &&cmd.mediaEntity.getClass()==Song.class,
       "original Apple song identity, share URL and authentication intent are unchanged");
  Map<String,String> wrapped=backend(cmd.urlQueryParams);
  check("zh-Hans".equals(wrapped.get("l"))&&"light".equals(wrapped.get("views")),
       "the real last-mile default-en-US helper no longer erases an explicit zh-Hans query");
  check("en-US".equals(backend(Collections.singletonMap("views","light")).get("l")),
       "an unrelated nonlocalized HTTP query still uses Apple's ordinary device locale");
  // The real 7.0 DEX confirms these as direct read-only catalog search
  // coroutines: hints, recommendations and full search results. They do
  // NOT pass MediaApiQueryCmd.Builder, so only source-specific finalizer
  // callers may override Apple's last-moment Locale.getDefault() rewrite.
  Map<String,String> hostDefault=Collections.singletonMap("l","en-US");
  check("zh-Hans".equals(w9.a1.invokeSuspend(hostDefault).get("l")),
      "live getSearchHints retains user-selected zh-Hans despite a default en-US request");
  check("zh-Hans".equals(w9.c1.invokeSuspend(hostDefault).get("l")),
      "live getSearchRecommendations retains user-selected zh-Hans");
  check("zh-Hans".equals(w9.e1.invokeSuspend(hostDefault).get("l")),
      "live getSearchResults retains user-selected zh-Hans");
  check("en-US".equals(w9.N0.invokeSuspend(hostDefault).get("l")),
      "non-audited/possible personal-account callsites are never globally rewritten");
  check("en-US".equals(hostDefault.get("l")),
      "last-mile localization preserves input query objects and never mutates caller Maps");


  MediaApiQueryCmd charts=built(charts());
  check(charts.path.equals("/v1/catalog/cn/charts")
       &&"zh-Hans".equals(charts.urlQueryParams.get("l")),
       "only explicit PUBLIC charts catalog path routes to selected display region cn and saved zh-Hans");
  check("zh-Hans".equals(backend(charts.urlQueryParams).get("l")),
       "public editorial reads also retain language through q0 final assembly");
  MediaApiQueryCmd.Builder library=charts();
  library.sources=new HashSet<>(Arrays.asList(1,2));
  MediaApiQueryCmd libraryActual=built(library);
  check(libraryActual.path.equals("/v1/catalog/us/charts")
       &&!libraryActual.urlQueryParams.containsKey("l"),
       "mixed authorized catalog/library response preserves Apple's original account scope");
  MediaApiQueryCmd.Builder me=charts();
  me.path="/v1/me/library/songs";
  MediaApiQueryCmd meActual=built(me);
  check(meActual.path.equals(me.path)&&!meActual.urlQueryParams.containsKey("l"),
       "/v1/me library and user resources are never retargeted");
  MediaApiQueryCmd.Builder drm=song();
  drm.offlineMode=Boolean.TRUE;
  check(built(drm).urlQueryParams.isEmpty(),
       "offline playback/DRM/purchase contexts are always original");
  MediaApiQueryCmd.Builder wrong=new MediaApiQueryCmd.Builder();
  wrong.url="https://arbitrary.example/track";
  wrong.mediaEntity=new Song();
  check(built(wrong).urlQueryParams.isEmpty(),
       "arbitrary/untrusted entity URL cannot receive catalog localization");
  MediaApiQueryCmd.Builder login=new MediaApiQueryCmd.Builder();
  login.path="/v1/me/account";
  check(built(login).urlQueryParams.isEmpty(),
       "account/storefront auth and identity requests are not changed");
  MediaApiQueryCmd.Builder publicTrack=new MediaApiQueryCmd.Builder();
  publicTrack.path="/v1/catalog/us/songs/12345";
  MediaApiQueryCmd track=built(publicTrack);
  check("zh-Hans".equals(track.urlQueryParams.get("l"))
       &&track.path.equals(publicTrack.path),
       "individual read-only catalog song metadata adopts language, not new storefront");
  MediaApiQueryCmd.Builder search=new MediaApiQueryCmd.Builder();
  search.path="/v1/catalog/us/search";
  MediaApiQueryCmd searchResult=built(search);
  check("zh-Hans".equals(searchResult.urlQueryParams.get("l"))
       &&"/v1/catalog/cn/search".equals(searchResult.path),
       "public search uses selected display region and language, never account storefront");
  check("en-US".equals(backend(Collections.singletonMap("l","zh-Hant")).get("l")),
       "a stale unrelated zh-Hant request cannot receive the current zh-Hans policy");
  MediaApiQueryCmd.Builder publicSearchWithTerms=new MediaApiQueryCmd.Builder();
  publicSearchWithTerms.path="/v1/catalog/us/search?term=private%20query";
  MediaApiQueryCmd safeSearch=built(publicSearchWithTerms);
  check(safeSearch.path.equals(publicSearchWithTerms.path)
      &&"zh-Hans".equals(safeSearch.urlQueryParams.get("l")),
      "an editorial country rewrite must never discard embedded URI query terms");
  MediaApiQueryCmd.Builder absolutePath=new MediaApiQueryCmd.Builder();
  absolutePath.path="https://amp-api.music.apple.com/v1/catalog/us/charts";
  MediaApiQueryCmd safeAbsolute=built(absolutePath);
  check(safeAbsolute.path.equals(absolutePath.path)
      &&"zh-Hans".equals(safeAbsolute.urlQueryParams.get("l")),
      "a host-qualified public URL is retained byte-for-byte rather than rewritten to a relative path");

  Bundle next=state("ja-JP","jp",15);
  ContentLanguage700RequestHooks.onConfig(next);
  MediaApiQueryCmd update=built(song());
  check("ja-JP".equals(update.urlQueryParams.get("l")),
       "saved reading-language change applies on next query without restarting Apple Music");
  check("ja-JP".equals(backend(update.urlQueryParams).get("l")),
       "next explicit language survives 7.0 lower locale default overwrite");
  check("ja-JP".equals(w9.e1.invokeSuspend(hostDefault).get("l")),
      "search result locale switches with saved preference without restarting host");
  MediaApiQueryCmd updatedRegion=built(charts());
  check("/v1/catalog/jp/charts".equals(updatedRegion.path),
       "new public display region applies without changing Apple account country");
  ContentLanguage700RequestHooks.onConfig(state("zh-Hant","tw",14));
  check("ja-JP".equals(built(song()).urlQueryParams.get("l")),
       "older saved setting revision cannot overwrite a newer current process policy");
  ContentLanguage700RequestHooks.onConfig(state("","",16));
  check(built(song()).urlQueryParams.isEmpty(),
       "automatic language restores Apple's original request without forced explicit locale");
  check(built(charts()).path.equals("/v1/catalog/us/charts"),
       "automatic display region restores account catalog path without cross-storefront rewriting");
  check("en-US".equals(w9.e1.invokeSuspend(hostDefault).get("l")),
      "automatic preference restores the default Apple search request locale");

  ContentLanguage700RequestHooks.install(context,AppleMusic700CatalogFixtures.class.getClassLoader());
  check(XposedBridge.hooks.size()==2,"adapter installation is idempotent across repeated startup hooks");
  check(HostRuntime.events.contains("CONTENT_700_BUILDER_SEEN"),
       "a bounded diagnostic distinguishes a real 7.0 command-builder invocation from installed-but-never-hit hooks");
  check(HostRuntime.events.contains("CONTENT_700_FINALIZER_SEEN"),
       "a bounded diagnostic distinguishes real w9.Q.q0 finalizer traffic from mere class-hook registration");
  check(HostRuntime.events.contains("CONTENT_700_CATALOG_HOOK_INSTALLED"),
       "a user-safe diagnostic receipt is emitted when both real boundaries are installed");
  System.out.println("Apple Music 7.0 catalog locale and public editorial: "+checks
       +" assertions passed (synthetic host/query/finalizer; actual HTTP/UI must be checked separately)");
 }
}'''
}
for name,body in fixtures.items():
 p=source/name
 p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body)
compiled=Path('build/settings700-fixtures/classes')
production=[Path('app/src/main/java/cn/cxits/amenhancer/ContentLanguage700CatalogPolicy.java'),
 Path('app/src/main/java/cn/cxits/amenhancer/ContentLanguage700RequestHooks.java')]
subprocess.run(['javac','--release','8','-encoding','UTF-8','-cp',str(compiled),'-d',str(classes),
                *map(str,production),*map(str,source.rglob('*.java'))],check=True)
subprocess.run(['java','-cp',str(classes)+':'+str(compiled),
                'cn.cxits.amenhancer.AppleMusic700CatalogFixtures'],check=True)
rootcode=Path('app/src/main/java/cn/cxits/amenhancer/ContentLanguageHooks.java').read_text()
entry=Path('app/src/main/java/cn/cxits/amenhancer/HookEntry.java').read_text()
assert 'ContentLanguage700RequestHooks.onConfig(state);' in rootcode
assert 'ContentLanguage700RequestHooks.install(host,p.classLoader)' in entry
