#!/usr/bin/env python3
"""Synthetic 7.0 native-lyrics Hook owner/cancellation/menu smoke test.

Uses the existing synthetic 6.5 fixture's independent JNI/Xposed/JSON stubs,
overridden with a 7.0 fragment, VM, account and menu. It neither contains nor
executes Apple code and it is NOT evidence of a real LSPosed injection.
"""
from pathlib import Path
import subprocess
import tempfile

base=Path("build/content-lyrics-fixtures/classes")
root=Path("build/apple700-lyrics-fixtures")
src=root/"src"
classes=root/"classes"
src.mkdir(parents=True,exist_ok=True)
classes.mkdir(parents=True,exist_ok=True)
stubs={
 "android/content/pm/PackageInfo.java":r"""
package android.content.pm;
public class PackageInfo{
 public String versionName="7.0.0";public int versionCode=1614;
 public long getLongVersionCode(){return versionCode;}
}
""",
 "android/content/pm/PackageManager.java":r"""
package android.content.pm;
public class PackageManager{
 public PackageInfo getPackageInfo(String name,int flags){
  if(!"com.apple.android.music".equals(name))throw new AssertionError("wrong package");
  return new PackageInfo();
 }
}
""",
 "android/content/Context.java":r"""
package android.content;
public class Context{
 public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}
 public String getPackageName(){return "com.apple.android.music";}
 public java.io.File getNoBackupFilesDir(){return new java.io.File(System.getProperty("amenhancer.fixture700.disk"));}
}
""",
 "com/apple/android/music/model/Song.java":r"""
package com.apple.android.music.model;
public class Song implements PlaybackItem{
 public String id="123",title="Synthetic Song",artist="Synthetic Artist",album="Synthetic Album";
 public long queue=7,persistent=91;public boolean custom,uploaded;
 public String getId(){return id;}public String getSubscriptionStoreId(){return id;}
 public int getContentType(){return 1;}public boolean hasCustomLyrics(){return custom;}
 public boolean isArtistUploadedContent(){return uploaded;}public long getPersistentId(){return persistent;}
 public long getQueueId(){return queue;}public long getPlaybackDuration(){return 256000;}
 public boolean isDownloaded(){return true;}public String getTitle(){return title;}
 public String getArtistName(){return artist;}public String getCollectionName(){return album;}
}
""",
 "com/apple/android/music/storeapi/model/Account.java":r"""
package com.apple.android.music.storeapi.model;
public class Account{private final long dsid;public Account(long value){dsid=value;}public long getDsid(){return dsid;}}
""",
 "com/apple/android/music/storeapi/stores/AccountStore.java":r"""
package com.apple.android.music.storeapi.stores;
import com.apple.android.music.storeapi.model.Account;
public class AccountStore{
 public Account account=new Account(7391);
 public boolean isLoggedIn(){return account!=null;}
 public Account activeAccount(){try{
  java.lang.reflect.Method m=getClass().getDeclaredMethod("activeAccount");
  if(!de.robv.android.xposed.XposedBridge.isOriginal(m))
   return (Account)de.robv.android.xposed.XposedBridge.invoke(m,this);
 }catch(Exception e){throw new RuntimeException(e);}return account;}
 public void markActive(Account value){account=value;}
 public void removeAccount(Account value){account=null;}
 public void clearActive(){try{
  java.lang.reflect.Method m=getClass().getDeclaredMethod("clearActive");
  if(!de.robv.android.xposed.XposedBridge.isOriginal(m)){
   de.robv.android.xposed.XposedBridge.invoke(m,this);return;
  }
 }catch(Exception e){throw new RuntimeException(e);}account=null;}
}
""",
 "com/apple/android/music/player/viewmodel/PlayerLyricsViewModel.java":r"""
package com.apple.android.music.player.viewmodel;
import com.apple.android.music.model.PlaybackItem;
public class PlayerLyricsViewModel{
 public int originalLoads;public String systemLanguage="en-US";
 public volatile PlaybackItem fixtureCurrentPlaybackItem;
 public final androidx.lifecycle.MutableLiveData translationAvailable=
  new androidx.lifecycle.MutableLiveData(false);
 public androidx.lifecycle.MutableLiveData getTranslationAvailableLiveResult(){return translationAvailable;}
 public final androidx.lifecycle.MutableLiveData pronunciationAvailable=new androidx.lifecycle.MutableLiveData(false);
 public androidx.lifecycle.MutableLiveData getPronunciationAvailableLiveResult(){return pronunciationAvailable;}
 public void loadLyrics(PlaybackItem item){try{
  java.lang.reflect.Method m=getClass().getDeclaredMethod("loadLyrics",PlaybackItem.class);
  if(!de.robv.android.xposed.XposedBridge.isOriginal(m)){
   de.robv.android.xposed.XposedBridge.invoke(m,this,item);return;
  }
 }catch(Exception e){throw new RuntimeException(e);}originalLoads++;}
 public String getCurrentSystemLyricsLanguage(){try{
  java.lang.reflect.Method m=getClass().getDeclaredMethod("getCurrentSystemLyricsLanguage");
  if(!de.robv.android.xposed.XposedBridge.isOriginal(m))
   return (String)de.robv.android.xposed.XposedBridge.invoke(m,this);
 }catch(Exception e){throw new RuntimeException(e);}return systemLanguage;}
 public void onCleared(){}
}
""",
 "q8/X4.java":r"""
package q8;public class X4{public final android.view.View o0=new android.view.View();}
""",
 "q8/Y4.java":r"""
package q8;public class Y4 extends X4{public Y4(){super();}}
""",
 "com/apple/android/music/player/fragment/PlayerLyricsViewFragment.java":r"""
package com.apple.android.music.player.fragment;
import com.apple.android.music.player.viewmodel.PlayerLyricsViewModel;
import com.apple.android.music.ttml.javanative.model.SongInfo.SongInfoPtr;
public class PlayerLyricsViewFragment{
 public SongInfoPtr f1;public PlayerLyricsViewModel m1;
 public android.widget.PopupWindow l1;public q8.X4 l0=new q8.Y4();
 public boolean translation,nativeMenuTranslation,fixtureLocaleVeto,pronunciation,nativeMenuPronunciation;
 public PlayerLyricsViewFragment(PlayerLyricsViewModel vm){m1=vm;}
 public void F2(SongInfoPtr ptr){
  try{
   java.lang.reflect.Method m=getClass().getDeclaredMethod("F2",SongInfoPtr.class);
   if(!de.robv.android.xposed.XposedBridge.isOriginal(m)){
    de.robv.android.xposed.XposedBridge.invoke(m,this,ptr);return;
   }
  }catch(Exception e){throw new RuntimeException(e);}
  f1=ptr;translation=!fixtureLocaleVeto&&ptr!=null&&ptr.get()!=null
   &&ptr.get().setTranslation(m1.getCurrentSystemLyricsLanguage());
  m1.translationAvailable.setValue(translation);
  pronunciation=false;
  if(!fixtureLocaleVeto&&ptr!=null&&ptr.get()!=null){
   com.apple.android.music.ttml.javanative.model.SongInfo.Strings offered=ptr.get().getPronunciationLanguages();
   try{String target=com.apple.android.music.playback.util.LocaleUtil.matchToSystemLyricsScript(offered);
    pronunciation=target!=null&&ptr.get().setPronunciation(target);
   }finally{offered.deallocate();}
  }
  m1.pronunciationAvailable.setValue(pronunciation);
  l0.o0.setVisibility(translation?0:8);
 }
 public boolean u2(SongInfoPtr ptr){return ptr!=null&&translation;}
 public boolean t2(SongInfoPtr ptr){return ptr!=null&&translation;}
}
""",
 "com/apple/android/music/player/fragment/a0.java":r"""
package com.apple.android.music.player.fragment;
public class a0{
 public final PlayerLyricsViewFragment a;
 public a0(PlayerLyricsViewFragment fragment){a=fragment;}
 public void onClick(android.view.View clicked){
  try{
   java.lang.reflect.Method m=getClass().getDeclaredMethod("onClick",android.view.View.class);
   if(!de.robv.android.xposed.XposedBridge.isOriginal(m)){
    de.robv.android.xposed.XposedBridge.invoke(m,this,clicked);return;
   }
  }catch(Exception error){throw new RuntimeException(error);}
  a.l1=new android.widget.PopupWindow();
  a.nativeMenuTranslation=a.f1!=null&&a.f1.get()!=null
    &&a.f1.get().hasTranslation(a.m1.getCurrentSystemLyricsLanguage());
  if(a.f1!=null&&a.f1.get()!=null){
   com.apple.android.music.ttml.javanative.model.SongInfo.Strings offered=a.f1.get().getPronunciationLanguages();
   try{a.nativeMenuPronunciation=com.apple.android.music.playback.util.LocaleUtil.matchToSystemLyricsScript(offered)!=null;}
   finally{offered.deallocate();}
  }
 }
}
""",
 "cn/cxits/amenhancer/AppleMusic700Abi.java":r"""
package cn.cxits.amenhancer;
final class AppleMusic700Abi{
 static class Facts{
  boolean lyricsCore=true,lyricsFragment=true,oldMenu=false;
 }
 static Facts probe(boolean version,ClassLoader loader){return new Facts();}
 static boolean isExact700(String version,long code){return "7.0.0".equals(version)&&code==1614;}
}
""",
 "cn/cxits/amenhancer/ContentLanguageExternalLyricsUi.java":r"""
package cn.cxits.amenhancer;
import java.util.function.BooleanSupplier;
final class ContentLanguageExternalLyricsUi{
 static int installed;
 static BooleanSupplier lastGuard;
 static java.util.function.Function<Boolean,String> lastActualSource;
 static java.util.function.Function<Boolean,Boolean> lastOfficial;
 static boolean attach(Object popup,ContentLanguageCache.Item song,
   BooleanSupplier current,Runnable refresh,java.util.function.Function<Boolean,String> actual,
   java.util.function.Function<Boolean,Boolean> official){
  if(!current.getAsBoolean())return false;
  lastGuard=current;
  lastActualSource=actual;
  lastOfficial=official;
  installed++;((android.widget.PopupWindow)popup).sourceRows=2;
  return true;
 }
}
"""
}
old_xposed=(Path("build/content-lyrics-fixtures/src")
            /"de/robv/android/xposed/XposedBridge.java").read_text()
needle="public static Object hookMethod("
assert needle in old_xposed
stubs["de/robv/android/xposed/XposedBridge.java"]=old_xposed.replace(
    needle,"public static void hookAllConstructors(Class<?> owner,XC_MethodHook hook){}\n"+needle,1)
for name,content in stubs.items():
 p=src/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(content)
test=src/"cn/cxits/amenhancer/AppleMusic700SyntheticTests.java"
test.parent.mkdir(parents=True,exist_ok=True)
test.write_text(r"""
package cn.cxits.amenhancer;
import java.io.File;
import java.lang.reflect.*;
import org.json.JSONObject;
import de.robv.android.xposed.XposedBridge;
import com.apple.android.music.model.PlaybackItem;
import com.apple.android.music.model.Song;
import com.apple.android.music.player.viewmodel.PlayerLyricsViewModel;
import com.apple.android.music.player.fragment.PlayerLyricsViewFragment;
import com.apple.android.music.player.fragment.a0;
import com.apple.android.music.storeapi.stores.AccountStore;
import com.apple.android.music.ttml.javanative.TTMLParser.TTMLParserNative;
import com.apple.android.music.ttml.javanative.model.SongInfo.SongInfoPtr;
public final class AppleMusic700SyntheticTests{
 static int checks;
 static void check(boolean ok,String reason){checks++;if(!ok)throw new AssertionError(reason);}
 static String original(){
  return "<?xml version=\"1.0\"?><tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\""+
   ContentLanguageExternalLyricsDocument.ITUNES+"\" xml:lang=\"ja\"><head></head><body><div>"+
   "<p itunes:key=\"A1\" begin=\"00:00:01.000\" end=\"00:00:02.800\">こんにちは</p>"+
   "<p itunes:key=\"A2\" begin=\"00:00:03.000\" end=\"00:00:04.800\">世界です</p>"+
   "<p itunes:key=\"A3\" begin=\"00:00:05.000\" end=\"00:00:06.800\">さようなら</p></div></body></tt>";
 }
   static void bind(PlayerLyricsViewFragment fragment,SongInfoPtr ptr)throws Exception{
   Song current=(Song)fragment.m1.fixtureCurrentPlaybackItem;
   ptr.get().setAdamId(Long.parseLong(current.id));ptr.get().setQueueId(current.queue);
   fragment.F2(ptr);
  }
public static void main(String[] args)throws Exception{
  Method fake=ContentLanguageExternalLyricsProviderTests.class.getDeclaredMethod("fake",String.class,JSONObject.class);
  fake.setAccessible(true);
  ContentLanguageExternalLyricsProvider.transport=(u,b)->(JSONObject)fake.invoke(null,u,b);
  ContentLanguageLyrics700Hooks.install(new android.content.Context(),AppleMusic700SyntheticTests.class.getClassLoader());
  check(XposedBridge.hooks.size()>=7,"native account, lyric load, parser, fragment and menu hooks registered");
  AccountStore accountStore=new AccountStore();
  check(accountStore.activeAccount()!=null,"host-owned Apple account is observable");
  Song song=new Song();PlayerLyricsViewModel vm=new PlayerLyricsViewModel();
  vm.loadLyrics(song);
  check(vm.originalLoads>0,"original Apple lyric loader still owns playback");
  ContentLanguageCache.Item id=new ContentLanguageCache.Item("library:91","123","",true,false,
   song.title,song.artist,song.album);
  long end=System.currentTimeMillis()+8000;
  while(System.currentTimeMillis()<end &&
    ContentLanguageExternalLyrics.options(id,true).stream().noneMatch(o->o.key.equals("netease:100002")&&o.ready))
   Thread.sleep(15);
  check(ContentLanguageExternalLyrics.options(id,true).stream().anyMatch(o->o.ready),
    "the current Apple song started bounded parallel cached external lookups");
     ContentLanguageExternalLyrics.select(id,true,"netease:100002");
   ContentLanguageExternalLyrics.select(id,false,ContentLanguageExternalLyrics.AUTO);
  String apple=original();
  TTMLParserNative parser=new TTMLParserNative();
  SongInfoPtr ptr=parser.songInfoFromTTML(apple);
  check(ptr!=null&&ptr.get()!=null,"host parser returns owned JNI song pointer");
  check(ptr.get().hasTranslation("zh-Hans"),"direct host Apple TTML receives Chinese translation");
  PlayerLyricsViewFragment fragment=new PlayerLyricsViewFragment(vm);
  bind(fragment,ptr);
  check(fragment.translation,"7.0 F2 binder selected actual Chinese translation");
  check(fragment.pronunciation&&Boolean.TRUE.equals(vm.pronunciationAvailable.getValue()),
    "verified Japanese romanization is selected in F2 despite Chinese system script");
  check(Boolean.TRUE.equals(vm.translationAvailable.getValue()),
    "F2 advertised native translation availability");
  check("zh-Hans".equals(ptr.get().getTranslation()),"native translation language was not mislabeled en-US");
  check(fragment.l0.o0.visibility==0,"v7 menu source button remains visible");
  new a0(fragment).onClick(new android.view.View());
  check(ContentLanguageExternalLyricsUi.installed==1&&fragment.l1.sourceRows==2,
    "v7 native lyrics a0 click has two independent external source rows");
  check("netease:100002".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true)),
    "the source picker reports native-accepted NetEase translation, not the AUTO strategy or Apple");
  check(!ContentLanguageExternalLyricsUi.lastOfficial.apply(true),
    "the source picker never offers an Apple translation when unmodified Apple lyrics have no nonempty translation");
  SongInfoPtr secondary=parser.songInfoFromTTML(apple);
  check("netease:100002".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true)),
    "another native parse for the same song cannot erase the actual source of the still-visible lyric pointer");
  bind(fragment,secondary);
  check(ContentLanguageExternalLyricsUi.lastGuard.getAsBoolean(),
    "a new native pointer for the same song does not invalidate the open source picker");
  check("netease:100002".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true)),
    "the picker follows a reloaded native pointer and highlights the provider actually applied");
  bind(fragment,ptr);
  secondary.deallocate();
  check(!ContentLanguageExternalLyricsUi.lastActualSource.apply(false).isEmpty(),
    "the source picker reports an accepted pronunciation track independently");
  check(fragment.nativeMenuTranslation,
    "v7 native menu enables translation using verified zh-Hans, not system en-US");
  check(fragment.nativeMenuPronunciation,"native menu enables actual ja-Latn pronunciation");
  com.apple.android.music.ttml.javanative.model.SongInfo.Strings offered=ptr.get().getPronunciationLanguages();
  try{check(com.apple.android.music.playback.util.LocaleUtil.matchToSystemLyricsScript(offered)==null,
    "scoped romanization selection never leaks into unrelated locale queries");}finally{offered.deallocate();}
  fragment.fixtureLocaleVeto=true;
  bind(fragment,ptr);
  check(Boolean.TRUE.equals(vm.translationAvailable.getValue()),
    "locale-equals-original F2 veto is rescued only for proven native Chinese tracks");
  check(fragment.l0.o0.visibility==0,
    "7.0 generated binding subclass Y4 inherits translations_button o0 from X4 and still makes the menu visible");
     // Same song, different load owner: source callbacks must resolve the new
   // owner/pointer without reviving an earlier asynchronous parser attempt.
   ContentLanguageExternalLyrics.select(id,true,"qq:001QQQTEST00000");
   check("netease:100002".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true)),
     "saving a provider preference alone does not move the actual-source checkmark");
   vm.loadLyrics(song);
   check(ContentLanguageExternalLyricsUi.lastActualSource.apply(true).isEmpty(),
     "a revoked previous owner cannot leave its old pointer marked as the new source");
   SongInfoPtr reloaded=parser.songInfoFromTTML(apple);
   bind(fragment,reloaded);
   check(ContentLanguageExternalLyricsUi.lastGuard.getAsBoolean()
       &&"netease:100002".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true)),
     "the picker follows a replacement owner after a same-song load and parser confirmation");
   String official=apple.replace("<head></head>","<head><metadata><iTunesMetadata xmlns=\""+
     ContentLanguageExternalLyricsDocument.ITUNES+"\"><translations><translation xml:lang=\"zh-Hans\">"+
     "<text for=\"A1\">官方示例</text></translation></translations><transliterations>"+
     "<transliteration xml:lang=\"ja-Latn\"><text for=\"A1\"><span begin=\"1s\" end=\"2.8s\">official fixture</span>"+
     "</text></transliteration></transliterations></iTunesMetadata></metadata></head>");
   ContentLanguageExternalLyrics.select(id,true,ContentLanguageExternalLyrics.APPLE);
   ContentLanguageExternalLyrics.select(id,false,ContentLanguageExternalLyrics.APPLE);
   vm.loadLyrics(song);
   SongInfoPtr officialPtr=parser.songInfoFromTTML(official);
   check(officialPtr.get().getTranslation().isEmpty()&&officialPtr.get().pronunciation.isEmpty(),
     "official candidate probing changes only the disposable original baseline, never an unbound host pointer");
   fragment.fixtureLocaleVeto=false;
   bind(fragment,officialPtr);
   check(ContentLanguageExternalLyricsUi.lastOfficial.apply(true)&&ContentLanguageExternalLyricsUi.lastOfficial.apply(false),
     "only original nonempty native translation and pronunciation produce Apple candidates");
   check(ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true))
       &&ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(false)),
     "independently choosing Apple selects each real existing native language and updates both source marks");
   check(officialPtr.get().data.equals(official),
     "switching to Apple reparses the untouched document with no remaining external sidecar");
   ContentLanguageExternalLyrics.select(id,false,"netease:100002");
   vm.loadLyrics(song);
   SongInfoPtr independent=parser.songInfoFromTTML(official);
   bind(fragment,independent);
   check(ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true))
       &&"netease:100002".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(false)),
     "changing pronunciation back to external leaves official translation selected independently");
   Song invalid=new Song();invalid.custom=true;
   vm.loadLyrics(invalid);
   check(!ContentLanguageExternalLyricsUi.lastGuard.getAsBoolean()
       &&ContentLanguageExternalLyricsUi.lastActualSource.apply(true).isEmpty(),
     "unsupported custom lyrics withdraw the former owner and its source marks immediately");
   String unrelated=apple.replace("こんにちは","ちがう歌").replace("世界です","ちがう歌詞")
    .replace("さようなら","別の内容");
  Song next=new Song();next.id="456";next.title="Different Song";
  vm.loadLyrics(next);
  check(!ContentLanguageExternalLyricsUi.lastGuard.getAsBoolean(),
    "old song's manual source popup is revoked immediately on track change");
  check(ContentLanguageExternalLyricsUi.lastActualSource.apply(true).isEmpty(),
    "stale song source cannot remain displayed as applied after changing tracks");
  SongInfoPtr changed=parser.songInfoFromTTML(unrelated);
  check(!changed.get().data.contains("<translations>"),
    "same player VM cannot apply old song's translation to a new unrelated original");
  accountStore.clearActive();
  check("en-US".equals(vm.getCurrentSystemLyricsLanguage()),
    "account withdrawal revokes temporary lyric language override");
  SongInfoPtr stranger=parser.songInfoFromTTML(unrelated);
  check(!stranger.get().data.contains("<translations>"),"account cancellation blocks stale source sidecars");
  System.out.println("Apple Music 7 synthetic lyric popup/translation: "+checks+
    " assertions (no device JNI or LSPosed acceptance)");
 }
}
""")
sources=[str(p) for p in src.rglob("*.java")]
sources.extend(["app/src/main/java/cn/cxits/amenhancer/ContentLanguageLyrics700Hooks.java",
                "app/src/main/java/cn/cxits/amenhancer/ContentLanguageExternalLyricsWords.java",
                "tests/ContentLanguageExternalLyricsWordsTests.java",
                "tests/ContentLanguageLyricsNativeSourceTests.java",
                "tests/ContentLanguagePronunciationLifetimeTests.java"])
subprocess.run(["javac","-parameters","--release","8","-encoding","UTF-8","-cp",
                str(base),"-d",str(classes),*sources],check=True)
subprocess.run(["java","-cp",f"{classes}:{base}",
                "cn.cxits.amenhancer.ContentLanguageExternalLyricsWordsTests"],check=True)
subprocess.run(["java","-cp",f"{classes}:{base}",
                "cn.cxits.amenhancer.ContentLanguageLyricsNativeSourceTests"],check=True)
subprocess.run(["java","-cp",f"{classes}:{base}",
                "cn.cxits.amenhancer.ContentLanguagePronunciationLifetimeTests"],check=True)
with tempfile.TemporaryDirectory(prefix="lyrics700-",dir=root) as disk:
 subprocess.run(["java","-Damenhancer.fixture700.disk="+disk,"-cp",f"{classes}:{base}",
                 "cn.cxits.amenhancer.AppleMusic700SyntheticTests"],check=True)
