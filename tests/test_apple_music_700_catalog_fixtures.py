#!/usr/bin/env python3
"""Exercise the 7.0 catalog builder and real final HTTP hook with synthetic host members."""
from pathlib import Path
import shutil
import subprocess

subprocess.run(["python3", "tests/test_apple_music_700_settings_fixtures.py"],
               check=True, stdout=subprocess.DEVNULL)
root = Path("build/catalog700-fixtures")
if root.exists():
    shutil.rmtree(root)
source, classes = root / "src", root / "classes"
classes.mkdir(parents=True)
fixtures = {
    "cn/cxits/amenhancer/ContentLanguagePreferences.java": """
package cn.cxits.amenhancer;
final class ContentLanguagePreferences {
 static String safeEditorialStorefront(String region) { return region; }
}
""",
    "com/apple/android/music/mediaapi/repository/cmd/MediaApiQueryCmd.java": """
package com.apple.android.music.mediaapi.repository.cmd;
import java.util.*;
public final class MediaApiQueryCmd {
 public final String path, url;
 public final Map<String,String> query;
 MediaApiQueryCmd(Builder builder) {
  path=builder.path; url=builder.url; query=builder.urlQueryParams;
 }
 public static final class Builder {
  public Set<Integer> sources=Collections.singleton(1);
  public boolean offlineMode;
  public String path="", url;
  public Map<String,String> urlQueryParams=Collections.emptyMap();
  public Builder withPath(String value) { path=value; return this; }
  public MediaApiQueryCmd build() { return new MediaApiQueryCmd(this); }
 }
}
""",
    "y9/k.java": """
package y9;
import java.util.*;
public final class k {
 public final String a;
 public k(String origin) { this.a=origin; }
 public Object a(String path,String method,boolean absolute,LinkedHashMap<?,?> headers,Map<?,?> query,
                 jk.C body,gi.c completion) {
  return Arrays.asList(path,headers,query);
 }
 public Object a(String path,String method,boolean absolute,LinkedHashMap<?,?> headers,Map<?,?> query,
                 kk.C body,hi.c completion) {
  return Arrays.asList(path,headers,query);
 }
}
""",
    "cn/cxits/amenhancer/AppleMusic700CatalogFixtures.java": """
package cn.cxits.amenhancer;

import android.content.Context;
import android.os.Bundle;
import com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import java.util.*;

public final class AppleMusic700CatalogFixtures {
 static final String ORIGIN="https://amp-api.music.apple.com/";
 static final String LANDING_ORIGIN="https://amp-api-edge.music.apple.com";
 static final Map<String,String> DEFAULT=Collections.singletonMap("l","en-US");
 static final LinkedHashMap<String,String> HEADERS=new LinkedHashMap<>();
 static Method send, build;
 static int checks;

 static void check(boolean result,String reason) {
  checks++;
  if(!result)throw new AssertionError(reason);
 }
 static Bundle state(String raw,String effective,String region,long revision) {
  Bundle root=new Bundle(), prefs=new Bundle();
  prefs.putString("contentLanguage",raw);
  prefs.putString("catalogLanguage",effective);
  prefs.putString("editorialStorefront",region);
  prefs.putLong("revision",revision);
  root.putBundle("contentLanguages",prefs);
  return root;
 }
 static MediaApiQueryCmd.Builder builder(String path) {
  MediaApiQueryCmd.Builder builder=new MediaApiQueryCmd.Builder();
  builder.path=path;
  return builder;
 }
 static MediaApiQueryCmd build(MediaApiQueryCmd.Builder builder)throws Exception {
  return (MediaApiQueryCmd)XposedBridge.invoke(builder,build);
 }
 static List<?> send(String origin,String path,String method,boolean absolute,Map<?,?> query)throws Exception {
  return (List<?>)XposedBridge.invoke(new y9.k(origin),send,path,method,absolute,HEADERS,query,null,null);
 }
 static Object locale(List<?> call) {
  return ((Map<?,?>)call.get(2)).get("l");
 }
 static void editorialFeeds() throws Exception {
  String grouping="/v1/editorial/us/groupings";
  Map<String,String> query=new LinkedHashMap<>();
  query.put("l","en-US");
  query.put("platform","android");
  query.put("include","tabs,children");
  for (String name:Arrays.asList("music","radio","browse")) {
   query.put("name",name);
   List<?> regional=send(ORIGIN,grouping,"GET",false,query);
   check("/v1/editorial/cn/groupings".equals(regional.get(0)),"named editorial feed must use the selected storefront");
   Map<?,?> sent=(Map<?,?>)regional.get(2);
   check(regional.get(1)==HEADERS&&name.equals(sent.get("name"))&&"android".equals(sent.get("platform"))
       &&"tabs,children".equals(sent.get("include"))&&!sent.containsKey("l"),
       "only the display storefront and locale fallback change for the official feed");
   check("en-US".equals(query.get("l")),"the original request map is left intact");
  }
  for(String path:Arrays.asList(grouping+"/some-id",grouping+"?name=other",grouping+"#fragment",
        "/v1/editorial/us/rooms/radio-room","/v1/catalog/us/stations","/v1/me/recommendations")) {
   List<?> call=send(ORIGIN,path,"GET",false,query);
   check(path.equals(call.get(0))&&call.get(2)==query,"unrelated requests retain their paths and maps");
  }
  for(String name:Arrays.asList("personalized","radio,music","new")) {
   query.put("name",name);
   check(grouping.equals(send(ORIGIN,grouping,"GET",false,query).get(0)),"only known public feeds are regionalized");
  }
  query.put("name","radio");
  check(grouping.equals(send("https://example.invalid",grouping,"GET",false,query).get(0)),"Apple Music origin required");
  check(grouping.equals(send(ORIGIN,grouping,"POST",false,query).get(0)),"editorial region only applies to GET");
  check(grouping.equals(send(ORIGIN,grouping,"GET",true,query).get(0)),"absolute request mode is excluded");
  check(send(ORIGIN,"/v1/editorial/cn/groupings","GET",false,query).get(2)==query,
      "requests already targeting the selected storefront retain Apple's query");
 }
 static void searchLanding() throws Exception {
  String path="/v1/recommendations/tr";
  Map<String,String> query=new LinkedHashMap<>();
  query.put("name","search-landing");
  query.put("l","en-GB");
  query.put("platform","android");
  query.put("types","editorial-items,apple-curators,activities");
  query.put("with","concerts,generativePlaylist");
  List<?> landed=send(LANDING_ORIGIN,path,"GET",false,query);
  check("/v1/recommendations/cn".equals(landed.get(0)),"search category grid loads the selected storefront");
  Map<String,String> expected=new LinkedHashMap<>(query);
  expected.remove("l");
  check(landed.get(1)==HEADERS&&expected.equals(landed.get(2))&&"en-GB".equals(query.get("l")),
      "search landing keeps the native headers and all query fields apart from the locale fallback");
  for(String other:Arrays.asList("/v1/me/recommendations",path+"/another-page",path+"?name=other",
      "/v1/editorial/tr/groupings","/v1/catalog/tr/search","/v1/catalog/tr/search/suggestions")) {
   List<?> call=send(LANDING_ORIGIN,other,"GET",false,query);
   check(other.equals(call.get(0))&&call.get(2)==query,"search landing name does not retarget other endpoints");
  }
  check("/v1/recommendations/cn".equals(send(ORIGIN,path,"GET",false,query).get(0)),
      "the native default API origin also supports search landing");
  check(path.equals(send(LANDING_ORIGIN+".invalid",path,"GET",false,query).get(0)),
      "the search landing edge must be an exact Apple HTTPS origin");
  String grouping="/v1/editorial/tr/groupings";
  check(grouping.equals(send(LANDING_ORIGIN,grouping,"GET",false,Collections.singletonMap("name","radio")).get(0)),
      "the edge allowance is scoped to search landing");
  Map<String,String> home=Collections.singletonMap("name","personal-recommendations");
  check(path.equals(send(LANDING_ORIGIN,path,"GET",false,home).get(0)),"other recommendation feeds stay in the account storefront");

  String curator="/v1/catalog/tr/apple-curators/123456789";
  Map<String,String> roomQuery=new LinkedHashMap<>();
  roomQuery.put("platform","android");
  roomQuery.put("l","zh-CN");
  roomQuery.put("include","grouping");
  List<?> room=send(ORIGIN,curator,"GET",false,roomQuery);
  check("/v1/catalog/cn/apple-curators/123456789".equals(room.get(0))&&room.get(1)==HEADERS,
      "opening Apple's curator card uses the same region as the category grid");
  Map<String,String> expectedRoom=new LinkedHashMap<>(roomQuery);
  expectedRoom.remove("l");
  check(expectedRoom.equals(room.get(2))&&roomQuery.containsKey("l"),
      "an editorial curator request keeps its native platform and relationship query");
  for(String unrelated:Arrays.asList(curator+"/playlists",curator+"?l=en-GB",
      curator.replace("apple-curators","artists"),curator.replace("apple-curators","curators"))) {
   List<?> unchanged=send(ORIGIN,unrelated,"GET",false,roomQuery);
   check(unrelated.equals(unchanged.get(0))&&unchanged.get(2)==roomQuery,
       "explicit links, resource lists and other catalog entities are outside the curator route");
  }
 }
 static void artistShelves() throws Exception {
  String path="/v1/editorial/tr/canvas-shelves-collection/artists_569972619_default.marker.TopSongs";
  String href=path+"?l=en-GB&include=contents&extend=seeAllDisplay&omit[resource]=autos";
  Map<String,String> hostQuery=new LinkedHashMap<>();
  hostQuery.put("l","zh-CN");
  hostQuery.put("limit[contents]","25");
  List<?> initial=send(ORIGIN,href,"GET",false,hostQuery);
  check(href.equals(initial.get(0))&&initial.get(1)==HEADERS,"Apple's Top Songs URL and headers stay intact");
  Map<?,?> sent=(Map<?,?>)initial.get(2);
  check(sent.size()==2&&"25".equals(sent.get("limit[contents]"))&&"android".equals(sent.get("platform")),
      "fix the required platform and extra locale before any module language configuration");
  check("zh-CN".equals(hostQuery.get("l"))&&hostQuery.size()==2,"Top Songs leaves the host query map unchanged");
  for(String section:Arrays.asList("Albums","ArtistSingles","MusicVideos","EssentialAlbums")) {
   String sectionHref=href.replace("TopSongs",section);
   List<?> opened=send(ORIGIN,sectionHref,"GET",false,hostQuery);
   check(sectionHref.equals(opened.get(0))&&opened.get(1)==HEADERS&&sent.equals(opened.get(2)),
       "artist section " + section + " preserves its link, account storefront and contents limit");
  }

  String next=path+"?include=contents&%6C=en-GB&offset%5Bcontents%5D=25&term=alpha%20beta";
  hostQuery.put("offset","25");
  List<?> later=send(ORIGIN,next,"GET",false,hostQuery);
  check(next.equals(later.get(0))&&locale(later)==null&&"25".equals(((Map<?,?>)later.get(2)).get("offset")),
      "continuations retain encoded URL arguments and the separate paging parameters");
  String contents=path+"/contents?l=en-GB&offset=10";
  List<?> continued=send(ORIGIN,contents,"GET",false,Collections.singletonMap("l","zh-CN"));
  check(contents.equals(continued.get(0))&&Collections.singletonMap("platform","android").equals(continued.get(2)),
      "artist shelf contents pagination preserves the linked locale and cursor");
  check("zh-CN".equals(locale(send(ORIGIN,path,"GET",false,hostQuery))),"no linked locale keeps the device locale");
  Map<String,String> platform=Collections.singletonMap("platform","android");
  check(send(ORIGIN,href,"GET",false,platform).get(2)==platform,"platform already supplied by the host is preserved");
  check(send(ORIGIN,href+"&platform=android","GET",false,Collections.emptyMap()).get(2)==Collections.emptyMap(),
      "a complete Apple link is kept intact");
  check(((Map<?,?>)send(ORIGIN,href+"&platform=android","GET",false,platform).get(2)).isEmpty(),
      "inline platform takes precedence over a second platform in the host map");
  check(send(ORIGIN,href,"POST",false,hostQuery).get(2)==hostQuery,"Top Songs correction is GET-only");
  check(send(ORIGIN,ORIGIN+href.substring(1),"GET",true,hostQuery).get(2)==hostQuery,
      "Top Songs correction leaves absolute raw requests alone");
  check(send("https://example.invalid",href,"GET",false,hostQuery).get(2)==hostQuery,
      "Top Songs correction requires an Apple Music origin");
  for(String excluded:Arrays.asList(href.replace("artists_569972619","playlists_569972619"),
      href.replace("default.marker","other.marker"),href+"&l=tr",path+"?l=",href+"#fragment",path+"/other?l=en-GB")) {
   check(send(ORIGIN,excluded,"GET",false,hostQuery).get(2)==hostQuery,
       "unrelated collections and invalid or ambiguous artist URLs retain their queries");
  }
 }
 public static void main(String[] args)throws Exception {
  Context context=new Context();
  boolean newer="7.0.1".equals(args[0]);
  ClassLoader loader=AppleMusic700CatalogFixtures.class.getClassLoader();
  context.manager.info.versionName=args[0];
  context.manager.info.versionCode=0;
  ContentLanguage700RequestHooks.install(context,loader);
  check(XposedBridge.hooks.isEmpty(),"exact release number required");
  context.manager.info.versionCode=Long.parseLong(args[1]);
  ContentLanguage700RequestHooks.install(context,loader);
  check(XposedBridge.hooks.size()==2,"one builder and one final HTTP hook");
  build=MediaApiQueryCmd.Builder.class.getDeclaredMethod("build");
  send=y9.k.class.getDeclaredMethod("a",String.class,String.class,boolean.class,LinkedHashMap.class,Map.class,
       newer?jk.C.class:kk.C.class,newer?gi.c.class:hi.c.class);
  HEADERS.put("fixture","host-owned");
  artistShelves();

  ContentLanguage700RequestHooks.onConfig(state("zh-Hans","zh-Hans","cn",10));
  editorialFeeds();
  searchLanding();
  for(String path:Arrays.asList("/v1/catalog/us/search","/v1/catalog/us/search/hints",
     "/v1/catalog/us/search/suggestions","/v1/catalog/us/songs/12345",
     "/v1/catalog/us/albums/12345/tracks","/v1/catalog/us/artists/12345",
     "/v1/me/library/songs","/v1/me/recommendations")) {
   MediaApiQueryCmd.Builder request=builder(path);
   request.urlQueryParams=DEFAULT;
   MediaApiQueryCmd command=build(request);
   check(path.equals(command.path)&&command.query==DEFAULT,"host list command stays original: "+path);
   List<?> wire=send(ORIGIN,path+"?term=alpha%20beta","GET",false,DEFAULT);
   check((path+"?term=alpha%20beta").equals(wire.get(0))&&wire.get(1)==HEADERS&&wire.get(2)==DEFAULT,
       "host list transport stays original: "+path);
  }
  MediaApiQueryCmd.Builder charts=builder("/v1/catalog/us/charts");
  charts.urlQueryParams=DEFAULT;
  MediaApiQueryCmd editorial=build(charts);
  check("/v1/catalog/cn/charts".equals(editorial.path)&&editorial.query==DEFAULT,
      "the region setting changes only the editorial route");
  MediaApiQueryCmd.Builder mixed=builder("/v1/catalog/us/charts");
  mixed.sources=new HashSet<>(Arrays.asList(1,2));
  check(mixed.path.equals(build(mixed).path),"mixed library queries retain their original route");
  mixed.sources=Collections.singleton(1);
  mixed.offlineMode=true;
  check(mixed.path.equals(build(mixed).path),"offline commands retain their original route");
  MediaApiQueryCmd.Builder remote=builder("/v1/catalog/us/charts");
  remote.url="https://music.apple.com/us/playlist/example";
  MediaApiQueryCmd share=build(remote);
  check(remote.path.equals(share.path)&&remote.url.equals(share.url),"Apple share URLs stay intact");
  ContentLanguage700RequestHooks.onConfig(state("ja-JP","ja-JP","jp",12));
  check(send(ORIGIN,"/v1/catalog/jp/search","GET",false,DEFAULT).get(2)==DEFAULT,
      "changing selected content language leaves search transport untouched");
  ContentLanguage700RequestHooks.onConfig(state("","zh-Hans","cn",11));
  check("/v1/catalog/jp/charts".equals(build(builder("/v1/catalog/us/charts")).path),"stale region revision is rejected");
  Map<String,String> radio=Collections.singletonMap("name","radio");
  String grouping="/v1/editorial/us/groupings";
  check("/v1/editorial/jp/groupings".equals(send(ORIGIN,grouping,"GET",false,radio).get(0)),
      "the same feed follows a live region change and ignores stale configuration");
  Map<String,String> landing=Collections.singletonMap("name","search-landing");
  String categories="/v1/recommendations/tr";
  check("/v1/recommendations/jp".equals(send(LANDING_ORIGIN,categories,"GET",false,landing).get(0)),
      "search landing follows the same live storefront selection");
  ContentLanguage700RequestHooks.onConfig(state("ja-JP","ja-JP","",13));
  List<?> automatic=send(ORIGIN,grouping,"GET",false,radio);
  check(grouping.equals(automatic.get(0))&&automatic.get(2)==radio,"follow-account restores the native feed request");
  check(categories.equals(send(LANDING_ORIGIN,categories,"GET",false,landing).get(0)),
      "follow-account restores the native search landing request");
  String curator="/v1/catalog/tr/apple-curators/123456789";
  check(curator.equals(send(ORIGIN,curator,"GET",false,DEFAULT).get(0)),
      "follow-account also restores the native curator page request");
  ContentLanguage700RequestHooks.install(context,loader);
  check(XposedBridge.hooks.size()==2,"installation stays idempotent");
  check(HostRuntime.events.contains("CONTENT_700_ARTIST_SHELF_REQUEST_REPAIRED"),"logs distinguish real request-hook execution");
  System.out.println("Apple Music "+args[0]+" catalog request fixtures: "+checks+" checks passed");
 }
}
""",
}
for package, name in (("jk", "C"), ("kk", "C"), ("gi", "c"), ("hi", "c")):
    fixtures[f"{package}/{name}.java"] = f"package {package}; public class {name} {{}}"
for name, body in fixtures.items():
    path = source / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(body)
stubs = Path("build/settings700-fixtures/classes")
production = Path("app/src/main/java/cn/cxits/amenhancer")
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-cp", str(stubs), "-d", str(classes),
                *[str(production / (name + ".java")) for name in
                  ("ContentLanguage700CatalogPolicy", "ContentLanguage700RequestHooks", "ContentLanguageRequestPolicy")],
                *map(str, source.rglob("*.java"))], check=True)
for version, code in (("7.0.0", "1614"), ("7.0.1", "1622")):
    subprocess.run(["java", "-cp", f"{classes}:{stubs}",
                    "cn.cxits.amenhancer.AppleMusic700CatalogFixtures", version, code], check=True)
