#!/usr/bin/env python3
"""Synthetic 7.0 native-lyrics Hook owner/cancellation/menu smoke test.

Uses the existing synthetic 6.5 fixture's independent JNI/Xposed/JSON stubs,
overridden with a 7.0 fragment, VM, account and menu. It neither contains nor
executes Apple code and it is NOT evidence of a real LSPosed injection.
"""
from pathlib import Path
import re
import subprocess
import tempfile

base=Path("build/content-lyrics-fixtures/classes")
root=Path("build/apple700-lyrics-fixtures")
root.mkdir(parents=True,exist_ok=True)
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
 public final androidx.lifecycle.MutableLiveData translationSelected=new androidx.lifecycle.MutableLiveData(false);
 public final androidx.lifecycle.MutableLiveData pronunciationSelected=new androidx.lifecycle.MutableLiveData(false);
 public androidx.lifecycle.MutableLiveData getTranslationSelectedLiveResult(){return translationSelected;}
 public androidx.lifecycle.MutableLiveData getPronunciationSelectedLiveResult(){return pronunciationSelected;}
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
 "com/apple/android/music/player/fragment/c0.java":r"""
package com.apple.android.music.player.fragment;
public final class c0{
 public final android.widget.PopupWindow a;public final PlayerLyricsViewFragment b;public boolean fixtureThrow;
 public c0(PlayerLyricsViewFragment fragment,android.widget.PopupWindow popup){b=fragment;a=popup;}
 public Object invoke(Object view){try{
  java.lang.reflect.Method m=getClass().getDeclaredMethod("invoke",Object.class);
  if(!de.robv.android.xposed.XposedBridge.isOriginal(m))
   return de.robv.android.xposed.XposedBridge.invoke(m,this,view);
 }catch(Exception error){throw new RuntimeException(error);}
 if(fixtureThrow)throw new IllegalStateException("synthetic host toggle failure");
 b.m1.pronunciationSelected.setValue(!((Boolean)b.m1.pronunciationSelected.getValue()));
 a.dismiss();return null;
 }
}
""",
 "com/apple/android/music/navigation/deeplink/H.java":r"""
package com.apple.android.music.navigation.deeplink;
import com.apple.android.music.player.fragment.PlayerLyricsViewFragment;
public final class H{
 public final int a;public final Object b,c;public int unrelatedCalls;
 public H(PlayerLyricsViewFragment fragment,android.widget.PopupWindow popup){this(1,fragment,popup);}
 public H(int branch,PlayerLyricsViewFragment fragment,android.widget.PopupWindow popup){a=branch;b=popup;c=fragment;}
 public Object invoke(Object view){try{
  java.lang.reflect.Method m=getClass().getDeclaredMethod("invoke",Object.class);
  if(!de.robv.android.xposed.XposedBridge.isOriginal(m))
   return de.robv.android.xposed.XposedBridge.invoke(m,this,view);
 }catch(Exception error){throw new RuntimeException(error);}
 if(a==0){unrelatedCalls++;return null;}
 PlayerLyricsViewFragment fragment=(PlayerLyricsViewFragment)c;
 fragment.m1.translationSelected.setValue(!((Boolean)fragment.m1.translationSelected.getValue()));
 ((android.widget.PopupWindow)b).dismiss();return null;
 }
}
""",
 "cn/cxits/amenhancer/AppleMusic700Abi.java":r"""
package cn.cxits.amenhancer;
final class AppleMusic700Abi{
 static class Facts{
  boolean lyricsCore=true,lyricsFragment=true,oldMenu=false;
 }
 static Facts probe(AppleMusic7Release release,ClassLoader loader){return new Facts();}
}
""",
 "cn/cxits/amenhancer/ContentLanguageExternalLyricsUi.java":r"""
package cn.cxits.amenhancer;
import java.util.function.BooleanSupplier;
final class ContentLanguageExternalLyricsUi{
 static int installed,toggleOn,toggleOff;
 static boolean lastToggleTranslation;
 static Object lastTogglePopup;
 static void nativeToggle(Object popup,boolean translation){
  if(lastGuard!=null&&lastGuard.getAsBoolean()){toggleOn++;lastToggleTranslation=translation;lastTogglePopup=popup;}
 }
 static void nativeToggleOff(Object popup,boolean translation){
  if(lastGuard!=null&&lastGuard.getAsBoolean()){toggleOff++;lastToggleTranslation=translation;lastTogglePopup=popup;}
 }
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
stubs["cn/cxits/amenhancer/AppleMusic700SyntheticTests.java"]=r"""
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
 static String simplifiedOriginalWithTraditionalOnlyTranslation(){
   String apple=original().replace("xml:lang=\"ja\"","xml:lang=\"zh-Hans\"")
       .replace("こんにちは","你会懂").replace("世界です","这一刻")
       .replace("さようなら","说声再见");
   return apple.replace("<head></head>","<head><!-- original-script-hans -->"+
       "<metadata><iTunesMetadata xmlns=\""+ContentLanguageExternalLyricsDocument.ITUNES+
       "\"><translations><translation xml:lang=\"zh-Hant\">"+
       "<text for=\"A1\">繁體測試</text></translation></translations></iTunesMetadata></metadata></head>");
 }
 static String traditionalOriginalWithOfficialHansGlyph(){
   return original().replace("xml:lang=\"ja\"","xml:lang=\"zh-Hant\"")
       .replace("<head></head>","<head><!-- original-script-hant --></head>")
       .replace("こんにちは","你會懂").replace("世界です","這一刻")
       .replace("さようなら","說聲再見");
 }
   static void bind(PlayerLyricsViewFragment fragment,SongInfoPtr ptr)throws Exception{
   Song current=(Song)fragment.m1.fixtureCurrentPlaybackItem;
   ptr.get().setAdamId(Long.parseLong(current.id));ptr.get().setQueueId(current.queue);
   fragment.F2(ptr);
  }
 static void toggleFeedback(PlayerLyricsViewFragment fragment)throws Exception{
  PlayerLyricsViewModel vm=fragment.m1;
  check(XposedBridge.hooks.containsKey(com.apple.android.music.player.fragment.c0.class.getMethod("invoke",Object.class))
      &&XposedBridge.hooks.containsKey(com.apple.android.music.navigation.deeplink.H.class.getMethod("invoke",Object.class)),
    "audited 7.0 user-toggle callbacks are observed independently of native track setters");
  check(ContentLanguageExternalLyricsUi.toggleOn==0,
    "parser, binder and source-menu setter calls do not manufacture user loading feedback");
  android.widget.PopupWindow popup=fragment.l1;
  vm.pronunciationSelected.setValue(false);
  com.apple.android.music.player.fragment.c0 pronunciation=
    new com.apple.android.music.player.fragment.c0(fragment,popup);
  pronunciation.invoke(new android.view.View());
  check(ContentLanguageExternalLyricsUi.toggleOn==1&&!ContentLanguageExternalLyricsUi.lastToggleTranslation
      &&ContentLanguageExternalLyricsUi.lastTogglePopup==popup&&Boolean.TRUE.equals(vm.pronunciationSelected.getValue()),
    "a real pronunciation OFF-to-ON callback retains host behavior and reports one user request after dismiss");
  pronunciation.invoke(new android.view.View());
  check(ContentLanguageExternalLyricsUi.toggleOn==1&&ContentLanguageExternalLyricsUi.toggleOff==1
      &&Boolean.FALSE.equals(vm.pronunciationSelected.getValue()),
    "turning pronunciation off only cancels pending feedback without starting a new request");
  vm.translationSelected.setValue(false);
  com.apple.android.music.navigation.deeplink.H translation=
    new com.apple.android.music.navigation.deeplink.H(fragment,popup);
  translation.invoke(new android.view.View());
  check(ContentLanguageExternalLyricsUi.toggleOn==2&&ContentLanguageExternalLyricsUi.lastToggleTranslation
      &&Boolean.TRUE.equals(vm.translationSelected.getValue()),
    "the real translation lambda has independent user feedback");
  com.apple.android.music.navigation.deeplink.H unrelated=
    new com.apple.android.music.navigation.deeplink.H(0,fragment,popup);
  unrelated.invoke(new android.view.View());
  check(unrelated.unrelatedCalls==1&&ContentLanguageExternalLyricsUi.toggleOn==2
      &&ContentLanguageExternalLyricsUi.toggleOff==1,
    "the merged album-resolver branch never receives lyric feedback even with matching object types");
  pronunciation.fixtureThrow=true;
  try{pronunciation.invoke(new android.view.View());throw new AssertionError("synthetic native failure expected");}
  catch(RuntimeException expected){checks++;}
  check(ContentLanguageExternalLyricsUi.toggleOn==2&&ContentLanguageExternalLyricsUi.toggleOff==1,
    "a throwing host toggle cannot emit successful-open or cancellation feedback");
  pronunciation.fixtureThrow=false;vm.pronunciationSelected.setValue(null);
  try{pronunciation.invoke(new android.view.View());throw new AssertionError("unset host state must stay original");}
  catch(RuntimeException expected){checks++;}
  check(ContentLanguageExternalLyricsUi.toggleOn==2,
    "unknown selected state cannot be guessed as a user open request");
  vm.pronunciationSelected.setValue(false);
  translation.invoke(new android.view.View());
  check(ContentLanguageExternalLyricsUi.toggleOff==2&&ContentLanguageExternalLyricsUi.toggleOn==2,
    "closing translation cancels only its own feedback and never adds a loading request");
 }
public static void main(String[] args)throws Exception{
  Method fake=ContentLanguageExternalLyricsProviderTests.class.getDeclaredMethod("fake",String.class,JSONObject.class);
  fake.setAccessible(true);
  ContentLanguageExternalLyricsProvider.transport=(u,b)->(JSONObject)fake.invoke(null,u,b);
  // The real injected host receives this from saved AM Enhancer settings
  // before lyric parsing; an unset synthetic default must not be treated as
  // permission to choose an unrelated Apple translation language.
  android.os.Bundle languagePolicy=new android.os.Bundle(),configuration=new android.os.Bundle();
  languagePolicy.putLong("revision",1L);
  languagePolicy.putString("lyricSelectionMode","automatic");
  languagePolicy.putString("lyricTranslationLanguage","zh-Hans");
  configuration.putBundle("contentLanguages",languagePolicy);
  ContentLanguageLyricsHooks.onConfig(configuration);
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
  check("APPLYING".equals(ContentLanguageExternalLyrics.requestState(id,true).phase),
    "native parse acceptance alone cannot complete the request before current song/queue binding");
  PlayerLyricsViewFragment fragment=new PlayerLyricsViewFragment(vm);
  bind(fragment,ptr);
  check(fragment.translation,"7.0 F2 binder selected actual Chinese translation");
  check("APPLIED".equals(ContentLanguageExternalLyrics.requestState(id,true).phase),
    "the bound native provider completes the matching 7.0 manual request");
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
  song.title="Updated song title";song.artist="Updated credit";song.album="Updated album";
  fragment.f1=null;
  check(ContentLanguageExternalLyricsUi.lastGuard.getAsBoolean(),
    "the source picker survives new labels and a temporary empty pointer for the same playback");
  fragment.f1=ptr;
  toggleFeedback(fragment);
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
   check("netease:100002".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true))
       &&!"qq:001QQQTEST00000".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true)),
     "a still-visible same-playback bound track remains the old actual provider, never the newly requested provider");
   SongInfoPtr reloaded=parser.songInfoFromTTML(apple);
   bind(fragment,reloaded);
   check(ContentLanguageExternalLyricsUi.lastGuard.getAsBoolean()
       &&ContentLanguageExternalLyricsUi.lastActualSource.apply(true).isEmpty()
       &&"FAILED".equals(ContentLanguageExternalLyrics.requestState(id,true).phase)
       &&"qq:001QQQTEST00000".equals(ContentLanguageExternalLyrics.selected(id,true)),
     "an unrelated manually chosen QQ candidate fails explicitly without an automatic NetEase substitute");
   ContentLanguageExternalLyrics.select(id,true,"netease:100002");
   vm.loadLyrics(song);
   SongInfoPtr retry=parser.songInfoFromTTML(apple);bind(fragment,retry);
   check("netease:100002".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true))
       &&"APPLIED".equals(ContentLanguageExternalLyrics.requestState(id,true).phase),
     "an explicit retry applies a reliable provider through a fresh current request");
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
   ContentLanguageExternalLyrics.select(id,true,ContentLanguageExternalLyrics.AUTO);
   ContentLanguageExternalLyrics.select(id,false,ContentLanguageExternalLyrics.AUTO);
   vm.loadLyrics(song);
   SongInfoPtr automaticallyOfficial=parser.songInfoFromTTML(official);
   bind(fragment,automaticallyOfficial);
   check(ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true))
       &&ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(false)),
     "7.0 AUTO binds verified official translation AND pronunciation without comparing external scores");
   check(ContentLanguageExternalLyricsUi.lastOfficial.apply(true)
       &&ContentLanguageExternalLyricsUi.lastOfficial.apply(false),
     "AUTO Apple priority retains both verified official candidate cards");
   officialPtr.deallocate();
   ContentLanguageExternalLyrics.select(id,false,"netease:100002");
   vm.loadLyrics(song);
   check(ContentLanguageExternalLyricsUi.lastOfficial.apply(true)&&ContentLanguageExternalLyricsUi.lastOfficial.apply(false),
     "a same-playback load keeps independently verified official candidates while its new native parse is pending");
   check(ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true))
       &&ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(false)),
     "the old actually bound pointer stays truthful during a same-playback refresh, without optimistic source selection");
   SongInfoPtr independent=parser.songInfoFromTTML(official);
   bind(fragment,independent);
   check(ContentLanguageExternalLyrics.APPLE.equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true))
       &&"netease:100002".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(false)),
     "changing pronunciation back to external leaves official translation selected independently");
   check("APPLIED".equals(ContentLanguageExternalLyrics.requestState(id,false).phase),
     "external pronunciation has its own bound request receipt after replacing the official track");
   ContentLanguageExternalLyrics.select(id,true,"netease:100002");
   ContentLanguageExternalLyrics.select(id,false,"netease:100002");
   vm.loadLyrics(song);
   String partialApple=apple.replace("<head></head>","<head><metadata>native-pronunciation-rejected</metadata></head>");
   SongInfoPtr partial=parser.songInfoFromTTML(partialApple);bind(fragment,partial);
   check("netease:100002".equals(ContentLanguageExternalLyricsUi.lastActualSource.apply(true))
       &&"APPLIED".equals(ContentLanguageExternalLyrics.requestState(id,true).phase),
     "7.0 retains independently accepted translation when native pronunciation rejects");
   check(ContentLanguageExternalLyricsUi.lastActualSource.apply(false).isEmpty()
       &&"FAILED".equals(ContentLanguageExternalLyrics.requestState(id,false).phase)
       &&"NATIVE_SELECTION_REJECTED".equals(ContentLanguageExternalLyrics.requestState(id,false).reasonCode),
     "7.0 pronunciation failure remains explicit without a fake fallback checkmark");
   // In-song reproduction: the native source is genuinely simplified Chinese,
   // yet Apple advertises only a traditional-Chinese auxiliary translation.
   // AUTO must never select that wrong-script track minutes into playback.
   String simplified=simplifiedOriginalWithTraditionalOnlyTranslation();
   ContentLanguageExternalLyrics.select(id,true,ContentLanguageExternalLyrics.AUTO);
   ContentLanguageExternalLyrics.select(id,false,ContentLanguageExternalLyrics.AUTO);
   vm.loadLyrics(song);
   SongInfoPtr preserved=parser.songInfoFromTTML(simplified);
   check(preserved.get().getLanguage().equals("zh-Hans"),
       "Chinese fixture truly has an original simplified language tag");
   check(preserved.get().getTranslation().isEmpty(),
       "7.0 AUTO does not substitute a traditional-only official translation for simplified original");
   check(preserved.get().getScript().isEmpty()&&preserved.get().data.equals(simplified),
       "the original simplified glyph words, timing and TTML remain untouched at parse");
   // Simulate a host-side glyph overlay after parser creation, before R2
   // binds this verified native root. The bind must restore the original.
   preserved.get().script="zh-Hant";
   bind(fragment,preserved);
   check(preserved.get().getScript().isEmpty()&&preserved.get().getTranslation().isEmpty(),
       "late traditional script overlay is removed and original simplified lyric remains");
   check(preserved.get().data.equals(simplified),
       "restoring original glyphs never rewrites timed TTML content");
   ContentLanguageExternalLyrics.select(id,true,ContentLanguageExternalLyrics.APPLE);
   vm.loadLyrics(song);
   SongInfoPtr explicitHant=parser.songInfoFromTTML(simplified);
   bind(fragment,explicitHant);
   check("zh-Hant".equals(explicitHant.get().getTranslation()),
       "a user manually choosing Apple can still explicitly view its traditional-only translation");
   ContentLanguageExternalLyrics.select(id,true,ContentLanguageExternalLyrics.AUTO);
   vm.loadLyrics(song);
   SongInfoPtr recovered=parser.songInfoFromTTML(simplified);
   bind(fragment,recovered);
   check(recovered.get().getTranslation().isEmpty(),
       "returning to AUTO restores simplified original instead of retaining manual traditional track");
   String traditional=traditionalOriginalWithOfficialHansGlyph();
   vm.loadLyrics(song);
   SongInfoPtr converted=parser.songInfoFromTTML(traditional);
   bind(fragment,converted);
   check("zh-Hans".equals(converted.get().getScript())
       &&converted.get().data.equals(traditional),
       "originally traditional lyric uses only a genuinely offered native Hans glyph alternative");
   preserved.deallocate();explicitHant.deallocate();recovered.deallocate();converted.deallocate();
   Song invalid=new Song();invalid.custom=true;
   vm.loadLyrics(invalid);
   check(!ContentLanguageExternalLyricsUi.lastGuard.getAsBoolean()
       &&ContentLanguageExternalLyricsUi.lastActualSource.apply(true).isEmpty(),
     "unsupported custom lyrics withdraw the former owner and its source marks immediately");
   int feedbackBefore=ContentLanguageExternalLyricsUi.toggleOn+ContentLanguageExternalLyricsUi.toggleOff;
   vm.pronunciationSelected.setValue(false);
   new com.apple.android.music.player.fragment.c0(fragment,fragment.l1).invoke(new android.view.View());
   check(feedbackBefore==ContentLanguageExternalLyricsUi.toggleOn+ContentLanguageExternalLyricsUi.toggleOff,
     "a stale song's native callback cannot start or cancel another song's feedback");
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
  System.out.println("Apple Music "+args[0]+" synthetic lyric popup/translation: "+checks+
    " assertions (no device JNI or LSPosed acceptance)");
 }
}
"""
production=["app/src/main/java/cn/cxits/amenhancer/AppleMusic7Release.java",
                "app/src/main/java/cn/cxits/amenhancer/ContentLanguageLyrics700Hooks.java",
                "app/src/main/java/cn/cxits/amenhancer/ContentLanguageLyricsNative.java",
                "app/src/main/java/cn/cxits/amenhancer/ContentLanguageLyricsHooks.java",
                "app/src/main/java/cn/cxits/amenhancer/ContentLanguageExternalLyricsWords.java",
                "tests/ContentLanguageExternalLyricsWordsTests.java",
                "tests/ContentLanguageLyricsNativeSourceTests.java",
                "tests/ContentLanguagePronunciationLifetimeTests.java"]

# Generate the same synthetic behavior under each release's observed symbols.
# Replacements are simultaneous because m1 changes from the VM to the popup.
moved={"a0":"Z","c0":"b0","H":"F","f1":"g1","m1":"n1","l1":"m1","l0":"m0","o0":"p0"}
symbols=re.compile(r"\b("+"|".join(moved)+r")\b")
for version in ("7.0.0","7.0.1"):
 with tempfile.TemporaryDirectory(prefix="lyrics7-",dir=root) as disk:
  src=Path(disk)/"src"
  classes=Path(disk)/"classes"
  classes.mkdir()
  for name,content in stubs.items():
   if version=="7.0.1":
    name=symbols.sub(lambda match:moved[match.group()],name)
    content=symbols.sub(lambda match:moved[match.group()],content)
    if name.endswith("/PackageInfo.java"):
     content=content.replace('"7.0.0"','"7.0.1"').replace("1614","1622")
   path=src/name
   path.parent.mkdir(parents=True,exist_ok=True)
   path.write_text(content,encoding="utf-8")
  subprocess.run(["javac","-parameters","--release","8","-encoding","UTF-8","-cp",
                  str(base),"-d",str(classes),*map(str,src.rglob("*.java")),*production],check=True)
  if version=="7.0.0":
   for test in ("ContentLanguageExternalLyricsWordsTests","ContentLanguageLyricsNativeSourceTests",
                "ContentLanguagePronunciationLifetimeTests"):
    subprocess.run(["java","-cp",f"{classes}:{base}","cn.cxits.amenhancer."+test],check=True)
  subprocess.run(["java","-Damenhancer.fixture700.disk="+disk,"-cp",f"{classes}:{base}",
                  "cn.cxits.amenhancer.AppleMusic700SyntheticTests",version],check=True)
