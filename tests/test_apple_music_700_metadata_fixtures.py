#!/usr/bin/env python3
"""Run the 7.0 catalog reader and row projection against synthetic responses and views."""
import ast
from pathlib import Path
import shutil
import subprocess

root = Path("build/metadata700-fixtures")
if root.exists():
    shutil.rmtree(root)
source, classes = root / "src", root / "classes"
classes.mkdir(parents=True)

# Reuse the inventory tests' synthetic JSON documents without running that suite.
tree = ast.parse(Path("tests/test_content_inventory_fixtures.py").read_text())
fixture_dict = next(node for node in ast.walk(tree) if isinstance(node, ast.Dict)
                    and any(isinstance(key, ast.Constant) and key.value == "org/json/JSONObject.java" for key in node.keys))
fixtures = {ast.literal_eval(key): ast.literal_eval(value) for key, value in zip(fixture_dict.keys, fixture_dict.values)
            if isinstance(key, ast.Constant) and str(key.value).startswith("org/json/")}
fixtures["org/json/JSONObject.java"] = fixtures["org/json/JSONObject.java"].replace(
    "public int optInt", """public JSONArray getJSONArray(String key)throws JSONException {
      JSONArray result=optJSONArray(key);
      if(result==null)throw new JSONException("Missing array");
      return result;
    }public int optInt""")
fixtures.update({
    "kotlin/coroutines/Continuation.java": """
package kotlin.coroutines;
public interface Continuation { ei.e getContext(); void resumeWith(Object value); }
""",
    "ei/e.java": "package ei; public interface e {}",
    "ei/f.java": "package ei; public final class f implements e { public static final f a=new f(); }",
    "fi/a.java": "package fi; public enum a { COROUTINE_SUSPENDED }",
    "ai/r.java": """
package ai;
public final class r {
 public static void b(Object value) {
  if(value instanceof RuntimeException)throw (RuntimeException)value;
 }
}
""",
    "android/view/View.java": """
package android.view;
public class View {
 public interface OnAttachStateChangeListener {
  void onViewAttachedToWindow(View view);
  void onViewDetachedFromWindow(View view);
 }
 public static final int VISIBLE=0;
 public boolean attached=true;
 public int visibility;
 public OnAttachStateChangeListener listener;
 private CharSequence description;
 public boolean isAttachedToWindow(){return attached;}
 public int getVisibility(){return visibility;}
 public CharSequence getContentDescription(){return description;}
 public void setContentDescription(CharSequence value){description=value;}
 public void addOnAttachStateChangeListener(OnAttachStateChangeListener l){listener=l;}
 public void removeOnAttachStateChangeListener(OnAttachStateChangeListener l){if(listener==l)listener=null;}
 public void attach(){attached=true;if(listener!=null)listener.onViewAttachedToWindow(this);}
}
""",
    "android/widget/TextView.java": """
package android.widget;
public class TextView extends android.view.View {
 private CharSequence text="";
 public CharSequence getText(){return text;}
 public void setText(CharSequence next){text=next;}
}
""",
    "android/text/TextUtils.java": """
package android.text;
public final class TextUtils {
 public static boolean isEmpty(CharSequence text){return text==null||text.length()==0;}
 public static boolean equals(CharSequence a,CharSequence b){
  return a==b||(a!=null&&b!=null&&a.toString().contentEquals(b));
 }
}
""",
    "android/text/SpannableStringBuilder.java": """
package android.text;
public final class SpannableStringBuilder implements CharSequence {
 private final StringBuilder text;
 public SpannableStringBuilder(CharSequence value){text=new StringBuilder(value);}
 public SpannableStringBuilder replace(int start,int end,CharSequence value){
  text.replace(start,end,value.toString());return this;
 }
 public int length(){return text.length();}
 public char charAt(int index){return text.charAt(index);}
 public CharSequence subSequence(int start,int end){return text.subSequence(start,end);}
 public String toString(){return text.toString();}
}
""",
    "cn/cxits/amenhancer/ContentLanguage700Metadata.java": """
package cn.cxits.amenhancer;
import java.util.*;
final class ContentLanguage700Metadata {
 static final class Key {
  final String id;
  Key(String id){this.id=id;}
 }
 static final Map<String,ContentLanguage700CatalogSource.Names> entries=new HashMap<>();
 static String language="zh-Hans";
 static String selectedLanguage(){return language;}
 static String project(Key key,int field,String original,String surface){
  ContentLanguage700CatalogSource.Names names=entries.get(key.id);
  return names==null?original:names.project(field,original);
 }
}
""",
    "cn/cxits/amenhancer/HostRuntime.java":
        "package cn.cxits.amenhancer; final class HostRuntime {static void log(String event,String value){"
        "throw new AssertionError(event+value);}}",
    "G0/c.java": """
package G0;
public final class c {
 public static w9.a g() { return w9.Q.client; }
}
""",
    "w9/a.java": "package w9; public interface a {}",
    "w9/Q.java": """
package w9;
import kotlin.coroutines.Continuation;
public final class Q implements a {
 public static final Q client=new Q();
 public Object f0(Continuation callback) { return "us"; }
}
""",
    "w9/H1.java": """
package w9;
import java.util.*;
import kotlin.coroutines.Continuation;
public final class H1 {
 public static final Map<String,String> documents=new HashMap<>();
 public static final List<String> reads=new ArrayList<>();
 public static Runnable beforeResume;
 private final String url;
 public H1(String url,Continuation unused,Q client) { this.url=url; }
 public Object invoke(Object value) {
  Continuation done=(Continuation)value;
  if(done.getContext()!=ei.f.a)throw new IllegalStateException("Host continuation context required");
  reads.add(url);
  String text=documents.getOrDefault(url,"ERROR handling raw request code: 404");
  if(beforeResume!=null) {
   beforeResume.run();
   done.resumeWith(text);
   return fi.a.COROUTINE_SUSPENDED;
  }
  return text;
 }
}
""",
    "cn/cxits/amenhancer/AppleMusic700MetadataFixtures.java": """
package cn.cxits.amenhancer;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;
import w9.H1;

public final class AppleMusic700MetadataFixtures {
 private static int checks, serial;
 private static void check(boolean ok,String message) {
  checks++;
  if(!ok)throw new AssertionError(message);
 }
 private static JSONObject row(String type,String id,String name) {
  return new JSONObject().put("type",type).put("id",id)
      .put("attributes",new JSONObject().put("name",name));
 }
 private static void reply(String path,JSONObject... rows) {
  JSONArray data=new JSONArray();
  for(JSONObject row:rows)data.put(row);
  String document="metadata-fixture-"+(++serial);
  JSONObject.documents.put(document,new JSONObject().put("data",data));
  H1.documents.put(ContentLanguageSourcePolicy.rawReadUrl(path),document);
 }
 private static void storefront(String name,String preferred,String... tags)throws Exception {
  JSONObject row=row("storefronts",name,name);
  JSONArray supported=new JSONArray();
  for(String tag:tags)supported.put(tag);
  row.getJSONObject("attributes").put("defaultLanguageTag",preferred).put("supportedLanguageTags",supported);
  reply("/v1/storefronts/"+name,row);
 }
 private static JSONObject song(String id,String title,String artist,String album)throws Exception {
  JSONObject row=row("songs",id,title);
  row.getJSONObject("attributes").put("artistName",artist).put("albumName",album);
  row.put("relationships",new JSONObject()
      .put("artists",new JSONObject().put("data",new JSONArray().put(row("artists","20",artist))))
      .put("albums",new JSONObject().put("data",new JSONArray().put(row("albums","30",album)))));
  return row;
 }
 private static JSONObject musicVideo(String title)throws Exception {
  JSONObject video=row("music-videos","40",title);
  video.getJSONObject("attributes").put("artistName","Artist Original");
  return video.put("relationships",new JSONObject().put("artists",new JSONObject().put("data",
      new JSONArray().put(row("artists","20","Artist Original")))));
 }
 private static JSONObject albumWithArtist(String id,String title,String artist)throws Exception {
  JSONObject album=row("albums",id,title);
  album.getJSONObject("attributes").put("artistName",artist);
  return album.put("relationships",new JSONObject().put("artists",new JSONObject().put("data",
      new JSONArray().put(row("artists","20","Artist Original")))));
 }
 private static JSONObject playlist(String id,String title,String curator,String notes)throws Exception {
  JSONObject playlist=row("playlists",id,title);
  playlist.getJSONObject("attributes").put("curatorName",curator)
      .put("description",new JSONObject().put("standard",notes));
  return playlist;
 }
 private static JSONObject station(String id,String notes)throws Exception {
  JSONObject station=row("stations",id,"Guest");
  station.getJSONObject("attributes").put("editorialNotes",new JSONObject().put("short",notes));
  return station;
 }
 private static JSONObject association(String id,String catalog,String play)throws Exception {
  JSONObject row=row("library-songs",id,"A custom library label");
  row.getJSONObject("attributes").put("playParams",new JSONObject().put("catalogId",play));
  return row.put("relationships",new JSONObject().put("catalog",new JSONObject().put("data",
      new JSONArray().put(row("songs",catalog,"Song One")))));
 }
 public static final class Label extends android.widget.TextView {
  public CharSequence logical;
  public boolean explicit;
 }
 public static final class Holder {public Object owner;}
 public static void format(Label title,boolean explicit,CharSequence text){
  title.logical=text;title.explicit=explicit;title.setText(explicit?text+" E":text);
 }
 private static void rows(ContentLanguage700CatalogSource.Names song)throws Exception {
  ContentLanguage700ViewRows views=new ContentLanguage700ViewRows(Label.class.getField("logical"),
      Label.class.getField("explicit"),AppleMusic700MetadataFixtures.class.getMethod("format",
          Label.class,boolean.class,CharSequence.class));
  Label title=new Label();
  android.widget.TextView credit=new android.widget.TextView();
  Holder carrier=new Holder();
  Object one=new Object(),two=new Object();
  carrier.owner=one;
  String[] labels={"Song One","Artist Original","Album Original"};
  ContentLanguage700Metadata.Key first=new ContentLanguage700Metadata.Key("10");
  ContentLanguage700Metadata.Key second=new ContentLanguage700Metadata.Key("11");
  java.lang.reflect.Field owner=Holder.class.getField("owner");
  format(title,true,"Song One");
  title.setContentDescription("Song One");
  credit.setText("Song • Artist Original · Album Original");
  views.bind(title,credit,carrier,owner,one,first,labels,"search");
  check("Song One E".contentEquals(title.getText()),"first bind leaves the source while the catalog read is pending");
  ContentLanguage700Metadata.entries.put("10",song);
  views.refresh();
  check("歌曲一 E".contentEquals(title.getText())&&title.explicit,"attached search title retains its badge");
  check("歌曲一".contentEquals(title.getContentDescription()),"accessible title follows the displayed name");
  check("Song • 歌手名 · 专辑名".contentEquals(credit.getText()),"only displayed credit components are replaced");
  carrier.owner=two;
  ContentLanguage700Metadata.entries.clear();
  views.refresh();
  check("歌曲一 E".contentEquals(title.getText()),"a retired owner's refresh does not write");
  views.bind(title,credit,carrier,owner,two,second,labels,"search");
  check("Song One E".contentEquals(title.getText()),"reusing a row for a different ID restores the source title");
  check("Song One".contentEquals(title.getContentDescription()),"reusing a row restores its accessible title");
  check("Song • Artist Original · Album Original".contentEquals(credit.getText()),"reusing a row restores source credits");
  ContentLanguage700Metadata.entries.put("10",song);
  views.refresh();
  check("Song One E".contentEquals(title.getText()),"late data for the previous ID cannot overwrite a reused row");
  ContentLanguage700Metadata.entries.put("11",song);
  title.attached=false;
  views.refresh();
  check("Song One E".contentEquals(title.getText()),"detached row waits for an attach");
  title.attach();
  check("歌曲一 E".contentEquals(title.getText()),"attached row uses the current cache");
  ContentLanguage700Metadata.entries.clear();
  views.refresh();
  check("Song One E".contentEquals(title.getText()),"clearing the language scope restores the original");
  views.unbind(title);
  check(title.listener==null,"unbind releases the attach listener");
  title.logical=null;
  title.setText("Song One");
  title.setContentDescription("Song item, more options");
  credit.setText("Artist Original");
  ContentLanguage700Metadata.entries.put("10",song);
  views.bind(title,credit,null,null,null,first,labels,"library");
  check("歌曲一".contentEquals(title.getText()),"plain native library text follows the same metadata");
  check("歌手名".contentEquals(credit.getText()),"plain native library artist follows the same metadata");
  check("Song item, more options".contentEquals(title.getContentDescription()),"unrelated accessibility text is preserved");
 }
 public static void main(String[] args)throws Exception {
  storefront("us","en-US","en-US","es-MX");
  storefront("cn","zh-Hans-CN","zh-Hans-CN","en-US");
  String source="/v1/catalog/us/songs?ids=10,11&l=en-US&include=artists,albums";
  String target="/v1/catalog/cn/songs?ids=10,11&l=zh-Hans-CN&include=artists,albums";
  reply(source,song("10","Song One","Artist Original","Album Original"),song("11","Unlisted","Another Artist","Album Two"));
  reply(target,song("10","歌曲一","Artist Original","Album Original"));
  reply("/v1/catalog/us/artists?ids=20&l=en-US",row("artists","20","Artist Original"));
  reply("/v1/catalog/cn/artists?ids=20&l=zh-Hans-CN",row("artists","20","歌手名"));
  reply("/v1/catalog/us/albums?ids=30&l=en-US&include=artists",row("albums","30","Album Original"));
  reply("/v1/catalog/cn/albums?ids=30&l=zh-Hans-CN&include=artists",row("albums","30","专辑名"));
  ContentLanguage700CatalogSource sourceAdapter=new ContentLanguage700CatalogSource(
      AppleMusic7Release.V701,AppleMusic700MetadataFixtures.class.getClassLoader());
  AtomicBoolean active=new AtomicBoolean(true);
  ContentLanguageFieldResolver.Current current=()->{if(!active.get())throw new CancellationException();};
  ContentLanguage700CatalogSource.Reader reader=sourceAdapter.reader("zh-Hans","en-US",current);
  Set<String> ids=new LinkedHashSet<>(Arrays.asList("10","11"));
  Map<String,ContentLanguage700CatalogSource.Names> localized=reader.load("songs",ids);
  check(localized.size()==1&&localized.containsKey("10"),"missing localized resource retains its baseline");
  ContentLanguage700CatalogSource.Names song=localized.get("10");
  check("歌曲一".equals(song.project(0,"Song One")),"localized title follows catalog ID");
  check(Arrays.equals(song.searchLabels(new String[]{"Another official title","Artist Original","Album Original"}),
      new String[]{"歌曲一","歌手名","专辑名"}),"lyric search uses verified preferred names for the same catalog track");
  check("歌手名".equals(song.project(1,"Artist Original")),"verified same artist relationship supplies localized credit");
  check("专辑名".equals(song.project(2,"Album Original")),"verified same album relationship supplies localized title");
  check("My own title".equals(song.project(0,"My own title")),"a custom song title is preserved");
  check("Artist Original & Guest".equals(song.project(1,"Artist Original & Guest")),"a composite credit is preserved");
  check(H1.reads.stream().allMatch(url->url.startsWith("https://amp-api.music.apple.com/v1/catalog/")
      ||url.startsWith("https://amp-api.music.apple.com/v1/storefronts/")),"reader uses only bounded public GET URLs");
  check(H1.reads.stream().noneMatch(url->url.contains("/catalog/us/songs")&&url.contains("zh-Hans")),
      "no unsupported language is requested from the account storefront");
  check("专辑名".equals(reader.load("albums",Collections.singleton("30")).get("30").project(0,"Album Original")),
      "album page and library album title use the same verified record");
  check("歌手名".equals(reader.load("artists",Collections.singleton("20")).get("20").project(0,"Artist Original")),
      "artist rows use the artist resource's name");
  reply("/v1/catalog/us/albums?ids=31,32&l=en-US&include=artists",
      albumWithArtist("31","Region-only album","Artist Original"), albumWithArtist("32","Another album","Different credit"));
  Map<String,ContentLanguage700CatalogSource.Names> albumCredits=reader.load("albums",
      new LinkedHashSet<>(Arrays.asList("31","32")));
  check(albumCredits.size()==1&&albumCredits.containsKey("31"),"an absent album uses only an exact canonical artist credit");
  check("歌手名".equals(albumCredits.get("31").project(1,"Artist Original")),
      "the same public artist can be localized when the selected storefront does not carry the album");
  check("Region-only album".equals(albumCredits.get("31").project(0,"Region-only album")),
      "the missing target release leaves the verified album name intact");
  rows(song);
  reply("/v1/catalog/us/music-videos?ids=40&l=en-US&include=artists",musicVideo("Video One"));
  reply("/v1/catalog/cn/music-videos?ids=40&l=zh-Hans-CN&include=artists",musicVideo("短片一"));
  ContentLanguage700CatalogSource.Names video=reader.load("music-videos",Collections.singleton("40")).get("40");
  check("短片一".equals(video.project(0,"Video One")),"video title uses the video resource with the matching ID");
  check("歌手名".equals(video.project(1,"Artist Original")),"video credit uses the verified linked artist");
  check("Video One (live)".equals(video.project(0,"Video One (live)")),"unverified variant titles are preserved");
  reply("/v1/catalog/us/playlists?ids=pl.artist&l=en-US",
      playlist("pl.artist","Artist Essentials","Apple Music Pop","<b>Official playlist notes.</b>"));
  reply("/v1/catalog/cn/playlists?ids=pl.artist&l=zh-Hans-CN",
      playlist("pl.artist","艺人代表作","Apple Music 流行乐","<b>官方歌单介绍。</b>"));
  ContentLanguage700CatalogSource.Names playlist=reader.load("playlists",Collections.singleton("pl.artist")).get("pl.artist");
  check("艺人代表作".equals(playlist.project(0,"Artist Essentials")),"public playlist cards and headers use the official title");
  check("Apple Music 流行乐".equals(playlist.project(1,"Apple Music Pop")),"playlists use curatorName for their credit");
  check("My Playlist".equals(playlist.project(0,"My Playlist")),"a custom playlist label is preserved");
  ContentLanguage700ViewRows playlistViews=new ContentLanguage700ViewRows(Label.class.getField("logical"),
      Label.class.getField("explicit"),AppleMusic700MetadataFixtures.class.getMethod("format",
          Label.class,boolean.class,CharSequence.class));
  ContentLanguage700Metadata.Key playlistKey=new ContentLanguage700Metadata.Key("pl.artist");
  android.widget.TextView description=new android.widget.TextView();
  java.util.function.Function<String,CharSequence> renderNotes =
      text->new android.text.SpannableStringBuilder(text.replace("<b>","").replace("</b>",""));
  description.setText("Official playlist… 更多");
  playlistViews.bindDescription(description,null,playlistKey,
      new String[]{"Artist Essentials","Apple Music Pop",null,"<b>Official playlist notes.</b>"},"playlist_header",renderNotes);
  playlistViews.descriptionLaidOut(description,"Official playlist notes.");
  ContentLanguage700Metadata.entries.put("pl.artist",playlist);
  playlistViews.refresh();
  check("官方歌单介绍。".contentEquals(description.getText())&&description.getText() instanceof android.text.SpannableStringBuilder,
      "an ellipsized HTML preview renders the localized description when it arrives");
  description.setText("官方歌单… 更多");
  playlistViews.descriptionLaidOut(description,"官方歌单介绍。");
  playlistViews.unbind(description);
  check("Official playlist notes.".contentEquals(description.getText()),"retiring an ellipsized header restores its source text");

  android.widget.TextView shelf=new android.widget.TextView();
  shelf.setText("Artist Essentials\u00a0\u00a0");
  shelf.setContentDescription("Artist Essentials\u00a0\u00a0 heading");
  playlistViews.bindHome(shelf,null,shelf,playlistKey,new String[]{"Artist Essentials",null,null},"home_shelf",true,null);
  check("艺人代表作\u00a0\u00a0".contentEquals(shelf.getText())
      &&"艺人代表作\u00a0\u00a0 heading".contentEquals(shelf.getContentDescription()),
      "a Home section named for its primary media keeps the host heading and accessibility formatting");
  playlistViews.unbind(shelf);
  check("Artist Essentials\u00a0\u00a0".contentEquals(shelf.getText()),"a recycled Home heading restores its source");

  ContentLanguage700HomeText stationText=ContentLanguage700HomeText.station("Listener’s Station","user");
  android.widget.TextView homeStation=new android.widget.TextView();
  homeStation.setText(stationText.original);
  playlistViews.bindHome(homeStation,null,homeStation,null,new String[]{stationText.original,null,null},
      "home_card",false,stationText);
  check("Listener的电台".contentEquals(homeStation.getText()),"personal station localizes its label without a catalog ID");
  ContentLanguage700Metadata.language="zh-Hant";
  playlistViews.refresh();
  check("Listener的電台".contentEquals(homeStation.getText()),"a bound Home label follows the selected Chinese script");
  ContentLanguage700Metadata.language="";
  playlistViews.refresh();
  check(stationText.original.contentEquals(homeStation.getText()),"disabling metadata localization restores the Home label");
  ContentLanguage700Metadata.language="zh-Hans";
  check(ContentLanguage700HomeText.station("Listener’s Station","streaming")==null,
      "a station's spelling alone does not mark it as the personal station");
  check(ContentLanguage700HomeText.playlist("Favourite Songs",false,"library-playlists")==null,
      "a user playlist with the same title is not treated as Apple's favorites playlist");

  reply("/v1/catalog/us/playlists?ids=pl.notes&l=en-US",
      playlist("pl.notes","Karaoke","Apple Music","<b>Karaoke notes.</b>"));
  reply("/v1/catalog/cn/playlists?ids=pl.notes&l=zh-Hans-CN",
      playlist("pl.notes","卡拉永远 OK","Apple Music","<b>中文歌单简介。</b>"));
  ContentLanguage700Metadata.Key notesKey=new ContentLanguage700Metadata.Key("pl.notes");
  String[] notesLabels={"Karaoke",null,null,"<b>Karaoke notes.</b>"};
  android.widget.TextView notesTitle=new android.widget.TextView(), notesBody=new android.widget.TextView();
  notesTitle.setText("Karaoke");
  notesBody.setText("Karaoke notes.");
  Object dialog=new Object();
  playlistViews.bind(notesTitle,null,dialog,null,null,notesKey,notesLabels,"playlist_notes");
  playlistViews.bindDescription(notesBody,dialog,notesKey,notesLabels,"playlist_notes",renderNotes);
  check("Karaoke notes.".contentEquals(notesBody.getText()),"the open dialog initially retains its rendered host HTML");
  ContentLanguage700CatalogSource.Names notes=reader.load("playlists",Collections.singleton("pl.notes")).get("pl.notes");
  ContentLanguage700Metadata.entries.put("pl.notes",notes);
  playlistViews.refresh();
  check("卡拉永远 OK".contentEquals(notesTitle.getText())&&"中文歌单简介。".contentEquals(notesBody.getText()),
      "a late lookup updates the title and HTML description in the same open dialog");
  check(notesBody.getText() instanceof android.text.SpannableStringBuilder,"dialog text uses the native rendering mode");
  ContentLanguage700Metadata.entries.remove("pl.notes");
  playlistViews.refresh();
  check("Karaoke".contentEquals(notesTitle.getText())&&"Karaoke notes.".contentEquals(notesBody.getText()),
      "clearing the selected language restores the dialog's rendered source");

  for(String invalid:Arrays.asList("ids=20&l=en-US","ids=pl.artist,pl.artist&l=en-US","ids=pl.artist&l=en-US&include=artists")) {
   try {
    ContentLanguageSourcePolicy.rawReadUrl("/v1/catalog/us/playlists?"+invalid);
    throw new AssertionError("Unverified public playlist query accepted");
   } catch(IllegalArgumentException expected) { checks++; }
  }
  reply("/v1/catalog/us/stations/ra.41?l=en-US",station("ra.41","Original episode notes."));
  reply("/v1/catalog/cn/stations/ra.41?l=zh-Hans-CN",station("ra.41","节目简介。"));
  reply("/v1/catalog/us/stations/ra.43?l=en-US",station("ra.43","Original only."));
  reply("/v1/catalog/cn/stations/ra.43?l=zh-Hans-CN",station("ra.43",""));
  Map<String,ContentLanguage700CatalogSource.Names> episodes=reader.load("stations",
      new LinkedHashSet<>(Arrays.asList("ra.41","ra.42","ra.43")));
  check(episodes.size()==2,"an unavailable episode does not discard its neighbors");
  check("节目简介。".equals(episodes.get("ra.41").project(3,"Original episode notes.")),
      "radio cards can display their verified localized episode notes");
  check("Original only.".equals(episodes.get("ra.43").project(3,"Original only.")),
      "a missing episode description retains the source");

  reply("/v1/me/library/songs/i.linked?include=catalog",association("i.linked","10","10"));
  reply("/v1/me/library/songs/i.conflict?include=catalog",association("i.conflict","10","11"));
  Map<String,ContentLanguage700CatalogSource.Names> library=reader.load("library-songs",
      new LinkedHashSet<>(Arrays.asList("i.linked","i.conflict")));
  check(library.size()==1&&"歌曲一".equals(library.get("i.linked").project(0,"Song One")),
      "a library ID uses its verified catalog association");
  check("A custom library label".equals(library.get("i.linked").project(0,"A custom library label")),
      "the library response cannot authorize replacing a custom title");
  try {
   reader.load("library-songs",Collections.singleton("123456"));
   throw new AssertionError("local persistent ID used as a cloud library ID");
  } catch(IllegalArgumentException expected) { checks++; }

  reply("/v1/catalog/us/artists?ids=999&l=en-US",row("artists","998","Wrong edition"));
  try {
   reader.load("artists",Collections.singleton("999"));
   throw new AssertionError("mismatched response ID accepted");
  } catch(IOException expected) { checks++; }

  H1.beforeResume=()->active.set(false);
  try {
   sourceAdapter.reader("zh-Hans","en-US",current).load("songs",ids);
   throw new AssertionError("stale suspended result accepted");
  } catch(CancellationException expected) { checks++; }
  System.out.println("Apple Music 7.0 content metadata fixtures: "+checks+" checks passed");
 }
}
""",
})

for name, body in fixtures.items():
    path = source / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(body)
production = Path("app/src/main/java/cn/cxits/amenhancer")
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(classes),
                *[str(production / (name + ".java")) for name in
                  ("AppleMusic7Release", "ContentLanguage700CatalogSource", "ContentLanguageFieldResolver",
                   "ContentLanguageSourcePolicy", "ContentLanguage700ViewRows", "ContentLanguage700HomeText")],
                *map(str, source.rglob("*.java"))], check=True)
subprocess.run(["java", "-cp", str(classes), "cn.cxits.amenhancer.AppleMusic700MetadataFixtures"], check=True)
