package cn.cxits.amenhancer;

import android.os.*;
import android.view.View;
import com.apple.android.music.model.*;
import com.apple.android.music.player.viewmodel.PlayerLyricsViewModel;
import com.apple.android.music.player.fragment.PlayerLyricsViewFragment;
import com.apple.android.music.ttml.javanative.model.SongInfo;
import de.robv.android.xposed.XposedBridge;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;

/** Synthetic fixtures exercise production code; these assertions do not validate Apple JNI or LSPosed. */
public final class ContentLanguageLyricsTests {
    private static int passed;
    private static final String ACCOUNT=ContentLanguageCache.digest("synthetic-account-one"),OTHER=ContentLanguageCache.digest("synthetic-account-two");
    private static final String RAW="<tt xml:lang='en'><body><p begin='0s' end='1s'>Synthetic original</p></body></tt>";
    private static final String LOCALIZED="<tt xml:lang='en'><body><p begin='0s' end='1s'>Synthetic original</p></body><metadata>Synthetic localization</metadata></tt>";
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);passed++;}
    private static void equal(Object expected,Object actual,String message){check(Objects.equals(expected,actual),message+" expected="+expected+" actual="+actual);}
    interface Run{void go()throws Exception;}
    private static void fails(Class<?> type,Run body,String message)throws Exception{try{body.go();throw new AssertionError(message);}catch(Exception e){check(type.isInstance(e),message+" wrong exception "+e);}}
    private static ContentLanguageLyricsPolicy.Selection selection(){return new ContentLanguageLyricsPolicy.Selection("fr-FR","Latn","en-US","Latn","host","host");}
    private static ContentLanguageCache.Item item(){return new ContentLanguageCache.Item("library:91","123","",true,false,"Original title","Original artist","Original album");}
    private static ContentLanguageLyricsCache.Record record(String account,String selection,ContentLanguageCache.Item item,String storefront,String raw,String localized){
        return new ContentLanguageLyricsCache.Record(account,selection,item,storefront,raw,localized,"lyric-123","fr","en-Latn","en-Latn","Latn","AVAILABLE","AVAILABLE","AVAILABLE");
    }
    private static void policy()throws Exception{
        Locale before=Locale.getDefault();
        equal("zh-Hant",ContentLanguageLyricsPolicy.language("zh-hant"),"canonical lyric tag");
        equal("Latn",ContentLanguageLyricsPolicy.script("latn"),"canonical script");
        equal("fr",ContentLanguageLyricsPolicy.matchLanguage("fr-FR",Arrays.asList("fr")),"bare advertised language allowed");
        equal("",ContentLanguageLyricsPolicy.matchLanguage("en-US",Arrays.asList("en-GB")),"different regional language not invented");
        equal("",ContentLanguageLyricsPolicy.matchLanguage("zh-Hant",Arrays.asList("zh","zh-Hans")),"script not collapsed");
        equal("en-US",ContentLanguageLyricsPolicy.matchLanguage("en-US",Arrays.asList("en","en-US")),"exact before bare");
        equal("zh-Hant",ContentLanguageLyricsPolicy.matchScript("Hant",Arrays.asList("zh-Hans","zh-Hant")),"native script name retained");
        equal("",ContentLanguageLyricsPolicy.matchScript("Latn",Arrays.asList("en-Latn","ja-Latn")),"ambiguous script unavailable");
        equal("en-Latn",ContentLanguageLyricsPolicy.matchPronunciation(selection(),Arrays.asList("en-Latn","ja-Latn")),"pronunciation target independent");
        ContentLanguageLyricsPolicy.Selection off=new ContentLanguageLyricsPolicy.Selection("fr-FR","Latn","en-US","Latn","off","host");
        equal(selection().key(),off.key(),"display switch preserves acquisition namespace");
        check(!selection().configurationKey().equals(off.configurationKey()),"display intent independent of targets");
        equal("fr-FR",off.translation,"display off preserves acquisition target");
        equal(before,Locale.getDefault(),"no global Locale mutation");
        fails(IllegalArgumentException.class,()->ContentLanguageLyricsPolicy.language("en_US"),"reject malformed language");
        fails(IllegalArgumentException.class,()->ContentLanguageLyricsPolicy.script("../../"),"reject malformed script");
        fails(IllegalArgumentException.class,()->ContentLanguageLyricsPolicy.display("yes"),"reject vague display mode");
    }
    private static void disk(Path root)throws Exception{
        Path path=root.resolve("disk");String key=selection().key();ContentLanguageCache.Item item=item();
        ContentLanguageLyricsCache.Record first=record(ACCOUNT,key,item,"us",RAW,LOCALIZED);
        try(ContentLanguageLyricsCache.Store store=new ContentLanguageLyricsCache.Store(path.toFile(),1024*1024)){
            store.commit(first,()->true);
            Map<String,ContentLanguageLyricsCache.Reference> index=store.index(ACCOUNT,key,()->true);
            equal(1,index.size(),"index populated");ContentLanguageLyricsCache.Record cold=store.read(index.values().iterator().next(),()->true);
            equal(RAW,cold.ttml,"original document byte-equivalent");equal(LOCALIZED,cold.localizations,"localizations document byte-equivalent");
            check(cold.downloaded,"downloaded record retained");equal("lyric-123",cold.lyricsId,"official lyric identity retained");
            equal(0,store.index(OTHER,key,()->true).size(),"account isolation");
            equal(0,store.index(ACCOUNT,ContentLanguageCache.digest("other-selection"),()->true).size(),"selection isolation");
            ContentLanguageCache.Item changed=new ContentLanguageCache.Item("library:91","123","",true,false,"Edited title","Original artist","Original album");
            check(!cold.accepts(changed),"changed tags not adopted as trusted baseline");
            ContentLanguageCache.Item nonDownload=new ContentLanguageCache.Item("library:91","123","",false,false,"Original title","Original artist","Original album");
            check(store.commit(record(ACCOUNT,key,nonDownload,"us",RAW,LOCALIZED),()->true).downloaded,"incremental request cannot demote offline pin");
            AtomicInteger calls=new AtomicInteger();
            fails(ContentLanguageLyricsCache.CancelledException.class,()->store.commit(record(ACCOUNT,key,item,"us",RAW+" new",LOCALIZED),()->calls.incrementAndGet()<3),"cancellation before publication");
            equal(RAW,store.read(index.values().iterator().next(),()->true).ttml,"cancel keeps previous group");
            Path stage=path.resolve(ACCOUNT).resolve(key).resolve(first.key()+".stage");Files.createDirectories(stage);Files.write(stage.resolve("block"),"fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            fails(IOException.class,()->store.commit(record(ACCOUNT,key,item,"us",RAW+" replacement",LOCALIZED),()->true),"real stage I/O failure");
            equal(RAW,store.read(index.values().iterator().next(),()->true).ttml,"stage failure retains old docs");
            Files.delete(stage.resolve("block"));Files.delete(stage);
            store.commit(record(ACCOUNT,key,item,"jp",RAW,LOCALIZED),()->true);store.commit(record(ACCOUNT,key,item,"gb",RAW,LOCALIZED),()->true);
            equal(0,store.index(ACCOUNT,key,()->true).size(),"three storefront conflicts remain excluded");
            store.revoke(ACCOUNT,key,item.sourceId,()->true);equal(0,store.index(ACCOUNT,key,()->true).size(),"revoke changed mapping across storefronts");
            store.commit(first,()->true);
        }
        try(ContentLanguageLyricsCache.Store reopened=new ContentLanguageLyricsCache.Store(path.toFile(),1024*1024)){
            ContentLanguageLyricsCache.Reference ref=reopened.index(ACCOUNT,key,()->true).values().iterator().next();
            equal(RAW,reopened.read(ref,()->true).ttml,"cold restart offline documents");
            Path file=path.resolve(ACCOUNT).resolve(key).resolve(first.key()+".lyrics");byte[] bytes=Files.readAllBytes(file);bytes[bytes.length-1]^=1;Files.write(file,bytes);
            equal(0,reopened.index(ACCOUNT,key,()->true).size(),"corruption fails closed for damaged resource");
            equal(1,reopened.corruptRecords(),"corruption reported separately");
            fails(IOException.class,()->reopened.read(ref,()->true),"old reference cannot read corrupt payload");
            reopened.commit(first,()->true);equal(1,reopened.index(ACCOUNT,key,()->true).size(),"verified rebuild repairs damaged own record");
            equal(0,reopened.corruptRecords(),"repair removes corruption count after rescan");
            ContentLanguageCache.Item cloud=new ContentLanguageCache.Item("cloud:i.abc","123","",false,false,"Original title","Original artist","Original album");
            ContentLanguageCache.Item catalog=new ContentLanguageCache.Item("catalog:songs:123","123","",false,false,"Original title","Original artist","Original album");
            ContentLanguageCache.Item cache=new ContentLanguageCache.Item("cache:songs:123","123","",false,false,"Original title","Original artist","Original album");
            for(ContentLanguageCache.Item source:Arrays.asList(cloud,catalog,cache))reopened.commit(record(ACCOUNT,key,source,"us",RAW,LOCALIZED),()->true);
            reopened.commit(record(OTHER,key,item,"us",RAW,LOCALIZED),()->true);
            String otherSelection=ContentLanguageCache.digest("other-reconcile-selection");reopened.commit(record(ACCOUNT,otherSelection,item,"us",RAW,LOCALIZED),()->true);
            long retainedBytes=reopened.bytes();byte[] exactBefore=Files.readAllBytes(file);
            reopened.reconcileInventory(ACCOUNT,key,Collections.singleton(item.sourceId),()->true);
            equal(3,reopened.index(ACCOUNT,key,()->true).size(),"complete inventory withdraws only absent cloud alias");
            equal(Collections.singleton(cloud.sourceId),reopened.retainedSources(ACCOUNT,key,()->true),"withdrawn cloud data retained without permission to project");
            equal(1,reopened.index(OTHER,key,()->true).size(),"inventory withdrawal isolated by account");
            equal(1,reopened.index(ACCOUNT,otherSelection,()->true).size(),"inventory withdrawal isolated by selection");
            fails(ContentLanguageLyricsCache.CancelledException.class,()->reopened.reconcileInventory(ACCOUNT,key,Collections.emptySet(),()->false),"cancelled inventory cannot withdraw active aliases");
            equal(3,reopened.index(ACCOUNT,key,()->true).size(),"cancel before inventory mutation retains aliases");
            reopened.reconcileInventory(ACCOUNT,key,Collections.emptySet(),()->true);
            equal(2,reopened.index(ACCOUNT,key,()->true).size(),"catalog and recognized cache sources survive library reconciliation");
            equal(retainedBytes,reopened.bytes(),"withdrawing alias keeps offline capacity reserved");
            check(Arrays.equals(exactBefore,Files.readAllBytes(file.resolveSibling(first.key()+".retained"))),"withdrawal preserves exact official document bytes");
            fails(IOException.class,()->reopened.read(ref,()->true),"old reference cannot bypass durable alias withdrawal");
        }
        try(ContentLanguageLyricsCache.Store restarted=new ContentLanguageLyricsCache.Store(path.toFile(),1024*1024)){
            equal(2,restarted.index(ACCOUNT,key,()->true).size(),"cold restart cannot resurrect withdrawn library aliases");
            check(restarted.retainedSources(ACCOUNT,key,()->true).contains(item.sourceId),"withdrawn source persists across restart");
            restarted.commit(first,()->true);
            equal(3,restarted.index(ACCOUNT,key,()->true).size(),"fresh trusted source result can reestablish its alias");
            check(!restarted.retainedSources(ACCOUNT,key,()->true).contains(item.sourceId),"fresh trusted result reclaims its own retained group");
        }
        try(ContentLanguageLyricsCache.Store tiny=new ContentLanguageLyricsCache.Store(root.resolve("tiny").toFile(),64)){
            fails(ContentLanguageLyricsCache.SpaceException.class,()->tiny.commit(first,()->true),"quota explicit failure");
            equal(0,tiny.index(ACCOUNT,key,()->true).size(),"quota never claims offline result");
        }
    }
    private static void originalScripts()throws Exception{
        ContentLanguageLyricsNative api=new ContentLanguageLyricsNative(ContentLanguageLyricsTests.class.getClassLoader());
        ContentLanguageLyricsPolicy.Selection hans=new ContentLanguageLyricsPolicy.Selection("fr","Hans","en","Latn","on","on");
        ContentLanguageLyricsPolicy.Selection hant=new ContentLanguageLyricsPolicy.Selection("fr","Hant","en","Latn","on","on");
        try(ContentLanguageLyricsNative.Parsed parsed=api.parse(RAW+" original-script-hant","123",77,"official-lyric-id")){
            SongInfo.SongInfoNative song=(SongInfo.SongInfoNative)parsed.song;
            String clocks=api.timeline(song),untouched=song.data;
            ContentLanguageLyricsNative.Choice extra=api.select(song,hans);
            equal("AVAILABLE",extra.scriptStatus,"advertised Hans selected independently from original Hant");
            equal("zh-Hans",song.getScript(),"extra script is actual native selection");
            int checks=song.scriptChecks;
            ContentLanguageLyricsNative.Choice original=api.select(song,hant);
            equal("AVAILABLE",original.scriptStatus,"explicit original Hant is available outside extra-script vector");
            equal("zh-Hant",original.script,"original script diagnostic retains official source language");
            check(original.scriptAvailable&&original.complete(),"original script availability is independently complete");
            equal("",song.getScript(),"native empty-script contract restores original lines");
            equal(checks,song.scriptChecks,"original restoration does not fake or query hasScript for absent extra");
            equal(1,song.scriptResets,"extra to original uses exact native reset once");
            equal("fr",song.translation,"original script reset preserves selected translation");
            equal("en-Latn",song.pronunciation,"original script reset preserves selected pronunciation");
            equal(clocks,api.timeline(song),"original and extra script choices preserve native source clocks");
            equal(untouched,song.data,"original document stays byte-equivalent");
            equal(123L,song.getAdamId(),"script reset preserves catalog identity");
            equal(77L,song.getQueueId(),"script reset preserves queue identity");
            api.select(song,hant);equal(1,song.scriptResets,"already-original selection avoids repeated native allocation");
            api.select(song,hans);equal("zh-Hans",song.getScript(),"original can switch back to advertised extra script");
            int before=song.scriptSets;
            api.select(song,new ContentLanguageLyricsPolicy.Selection("","","","","host","host"));
            equal("zh-Hans",song.getScript(),"follow-host keeps native selected script");
            equal(before,song.scriptSets,"follow-host does not clear another host selection");
        }
        try(ContentLanguageLyricsNative.Parsed parsed=api.parse(RAW+" original-script-hans original-script-noextras","123",0,"")){
            SongInfo.SongInfoNative song=(SongInfo.SongInfoNative)parsed.song;
            ContentLanguageLyricsNative.Choice result=api.select(song,hans);
            equal("AVAILABLE",result.scriptStatus,"original Hans remains available with no extra scripts");
            equal("zh-Hans",result.script,"original Hans is not substituted with another script");
            equal(0,song.scriptSets,"fresh original pointer needs no setter");
            equal(0,song.scriptChecks,"fresh original does not consult extra-script availability");
        }
        for(String marker:Arrays.asList("original-script-region","original-script-malformed")){
            try(ContentLanguageLyricsNative.Parsed parsed=api.parse(RAW+" "+marker+" original-script-noextras","123",0,"")){
                SongInfo.SongInfoNative song=(SongInfo.SongInfoNative)parsed.song;song.script="zh-Hans";
                ContentLanguageLyricsNative.Choice result=api.select(song,hant);
                equal("OFFICIAL_UNAVAILABLE",result.scriptStatus,"bare region or malformed tag cannot prove original script");
                equal("zh-Hans",song.script,"unproved original request cannot mutate current native script");
                equal(0,song.scriptResets,"unproved original request cannot invoke reset");
            }
        }
        for(String marker:Arrays.asList("script-reset-reject","script-reset-noeffect")){
            try(ContentLanguageLyricsNative.Parsed parsed=api.parse(RAW+" original-script-hant "+marker,"123",0,"")){
                SongInfo.SongInfoNative song=(SongInfo.SongInfoNative)parsed.song;song.script="zh-Hans";
                ContentLanguageLyricsNative.Choice result=api.select(song,new ContentLanguageLyricsPolicy.Selection("","Hant","","","host","host"));
                equal("SELECTION_REJECTED",result.scriptStatus,"native rejection or unchanged readback cannot claim original script available");
                check(!result.scriptAvailable&&!result.complete(),"failed original restoration remains an incomplete axis");
                equal("zh-Hans",song.script,"rejected or ineffective reset retains host script");
            }
        }
    }
    private static void originalScriptVersionGate()throws Exception{
        ContentLanguageLyricsPolicy.Selection original=new ContentLanguageLyricsPolicy.Selection("","Hant","","","host","host");
        String version=android.content.pm.PackageManager.versionName;int code=android.content.pm.PackageManager.versionCode;
        android.content.Context context=HostRuntime.context;
        try{
            for(String unsupported:Arrays.asList("6.5.2","6.5.4")){
                android.content.pm.PackageManager.versionName=unsupported;
                ContentLanguageLyricsNative api=new ContentLanguageLyricsNative(ContentLanguageLyricsTests.class.getClassLoader());
                try(ContentLanguageLyricsNative.Parsed parsed=api.parse(RAW+" original-script-hant","123",0,"")){
                    SongInfo.SongInfoNative song=(SongInfo.SongInfoNative)parsed.song;song.script="zh-Hans";
                    equal("SELECTION_REJECTED",api.select(song,original).scriptStatus,"unaudited native version cannot reset an existing script");
                    equal(0,song.scriptResets,"unsupported version makes no native reset call");
                    equal("zh-Hans",song.script,"unsupported version preserves current host overlay");
                }
            }
            android.content.pm.PackageManager.versionName=version;android.content.pm.PackageManager.versionCode=1600;
            ContentLanguageLyricsNative otherBuild=new ContentLanguageLyricsNative(ContentLanguageLyricsTests.class.getClassLoader());
            try(ContentLanguageLyricsNative.Parsed parsed=otherBuild.parse(RAW+" original-script-hant","123",0,"")){
                SongInfo.SongInfoNative song=(SongInfo.SongInfoNative)parsed.song;song.script="zh-Hans";
                check(!otherBuild.select(song,original).scriptAvailable,"same public host version with unaudited build cannot mutate script");
                equal(0,song.scriptResets,"unaudited build makes no reset call");
            }
            android.content.pm.PackageManager.versionCode=code;HostRuntime.context=null;
            ContentLanguageLyricsNative delayed=new ContentLanguageLyricsNative(ContentLanguageLyricsTests.class.getClassLoader());
            try(ContentLanguageLyricsNative.Parsed parsed=delayed.parse(RAW+" original-script-hant","123",0,"")){
                SongInfo.SongInfoNative song=(SongInfo.SongInfoNative)parsed.song;song.script="zh-Hans";
                check(!delayed.select(song,original).scriptAvailable,"no initialized host context cannot authorize native reset");
                equal(0,song.scriptResets,"missing context leaves native overlay intact");
                HostRuntime.context=context;int before=android.content.pm.PackageManager.calls;
                check(delayed.select(song,original).scriptAvailable,"normal context readiness permits audited reset later");
                equal(1,android.content.pm.PackageManager.calls-before,"audited package lookup occurs once per native adapter");
                song.script="zh-Hans";check(delayed.select(song,original).scriptAvailable,"same audited adapter can restore another existing overlay");
                equal(1,android.content.pm.PackageManager.calls-before,"subsequent selection avoids PackageManager work");
            }
        }finally{HostRuntime.context=context;android.content.pm.PackageManager.versionName=version;android.content.pm.PackageManager.versionCode=code;}
    }
    private static void nativeBoundary()throws Exception{
        check(ContentLanguageLyricsNative.supportsCatalog("9223372036854775807"),"host signed-long catalog upper bound accepted");
        check(!ContentLanguageLyricsNative.supportsCatalog("9223372036854775808"),"catalog overflow cannot be relabeled through native signed-long ABI");
        check(!ContentLanguageLyricsNative.supportsCatalog("0123"),"noncanonical lyric identity rejected");
        ContentLanguageLyricsNative api=new ContentLanguageLyricsNative(ContentLanguageLyricsTests.class.getClassLoader());
        try(ContentLanguageLyricsNative.Parsed parsed=api.parse(RAW,"123",77,"official-lyric-id")){
            ContentLanguageLyricsNative.Choice selected=api.select(parsed.song,selection());
            check(selected.complete(),"actual native selections accepted");equal("fr",selected.translation,"available translated language used");
            equal("en-Latn",selected.script,"actual script key selected");equal("en-Latn",selected.pronunciation,"actual pronunciation key selected");
            equal(77L,ContentLanguageLyricsNative.call(parsed.song,"getQueueId"),"queue supplied without timing changes");
            equal(123L,ContentLanguageLyricsNative.call(parsed.song,"getAdamId"),"parser identity attached after trusted response");
            String unchanged=api.timeline(parsed.song);api.select(parsed.song,new ContentLanguageLyricsPolicy.Selection("fr","Hant","en","Latn","off","off"));
            equal(unchanged,api.timeline(parsed.song),"display selections preserve original clocks");
        }
        try(ContentLanguageLyricsNative.Parsed parsed=api.parse(RAW+" missing","123",0,"")){
            ContentLanguageLyricsNative.Choice selected=api.select(parsed.song,selection());
            equal("OFFICIAL_UNAVAILABLE",selected.translationStatus,"missing official translation stays missing");
            equal(0,((SongInfo.SongInfoNative)parsed.song).translationSets,"not call setter for absent translation");
        }
        try(ContentLanguageLyricsNative.Parsed parsed=api.parse(RAW+" reject","123",0,"")){
            ContentLanguageLyricsNative.Choice selected=api.select(parsed.song,selection());
            equal("SELECTION_REJECTED",selected.translationStatus,"setter rejection is not success");
        }
        try {
            for(long initial:new long[]{0,-1,-2,999,Long.MAX_VALUE,Long.MIN_VALUE}){
                SongInfo.SongInfoNative.fixtureDefaultAdam=initial;
                try(ContentLanguageLyricsNative.Parsed parsed=api.parse(RAW,"123",88,"")){
                    equal(123L,ContentLanguageLyricsNative.call(parsed.song,"getAdamId"),"native holder initial bits are never used as document identity");
                    equal(88L,ContentLanguageLyricsNative.call(parsed.song,"getQueueId"),"queue identity assigned before first native read");
                }
            }
        } finally { SongInfo.SongInfoNative.fixtureDefaultAdam=0; }
        fails(ContentLanguageLyricsNative.CatalogIdentityException.class,()->api.parse(RAW+" adam-assignment-rejected","123",0,""),"native catalog assignment rejection prevents publication");
        fails(ContentLanguageLyricsNative.CatalogIdentityException.class,()->api.parse(RAW+" queue-assignment-rejected","123",0,""),"native queue assignment rejection prevents publication");
        fails(IllegalArgumentException.class,()->api.parse("<!DOCTYPE tt>"+RAW,"123",0,""),"external declarations rejected");
        fails(IllegalArgumentException.class,()->api.parse("<!ENTITY ext 'secret'>"+RAW,"123",0,""),"entity declaration rejected");
    }
    public static final class DiagnosticSong extends SongInfo.SongInfoNative {
        int translationReads,scriptReads,pronunciationReads;
        SongInfo.Strings translations,scripts,pronunciations;
        DiagnosticSong(){super(RAW);}
        @Override public String getLanguage(){return "zh-Hans";}
        @Override public SongInfo.Strings getTranslationLanguages(){translationReads++;return translations=new SongInfo.Strings(
            "fr","en-US","de","es","it","pt","ja","ko","zh-Hans","ar","ru","<tt PRIVATE_LYRIC>","resource:5685129");}
        @Override public SongInfo.Strings getScriptLanguages(){scriptReads++;return scripts=new SongInfo.Strings();}
        @Override public SongInfo.Strings getPronunciationLanguages(){pronunciationReads++;return pronunciations=new SongInfo.Strings();}
    }
    private static List<String> selectionRows(String job)throws Exception{
        Field field=ContentLanguageLyricsFixtureDiagnostics.class.getDeclaredField("history");field.setAccessible(true);
        Object history=field.get(null);long end=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while(true){
            List<String> rows=new ArrayList<>();
            synchronized(history){for(Object line:(Iterable<?>)history){String text=String.valueOf(line);
                if(text.contains("event=CONTENT_LYRIC_SELECTION ")&&text.contains(" job="+job+" "))rows.add(text);}}
            if(rows.size()==3)return rows;
            if(System.nanoTime()>end)throw new AssertionError("three actual asynchronous axis records not delivered");
            Thread.sleep(2);
        }
    }
    private static String axis(List<String> rows,String field){
        for(String row:rows)if(row.contains(" field="+field+" "))return row;
        throw new AssertionError("missing axis "+field);
    }
    private static void selectionDiagnostics()throws Exception{
        ContentLanguageLyricsNative api=new ContentLanguageLyricsNative(ContentLanguageLyricsTests.class.getClassLoader());
        ContentLanguageTrace.job("fixture-three-axis-diagnostics",901);String job=ContentLanguageTrace.currentJobRef();
        DiagnosticSong song=new DiagnosticSong();
        ContentLanguageLyricsNative.Choice choice=api.select(song,new ContentLanguageLyricsPolicy.Selection("fr","Hans","zh-Hans","Hans","on","host"));
        equal(1,song.translationReads,"diagnostics reuse translation vector rather than reacquiring native ownership");
        equal(1,song.scriptReads,"diagnostics reuse script vector");equal(1,song.pronunciationReads,"diagnostics reuse pronunciation vector");
        check(song.translations.dead&&song.scripts.dead&&song.pronunciations.dead,"all three native vectors remain released exactly through existing read boundary");
        check(choice.translationAvailable&&choice.scriptAvailable&&!choice.pronunciationAvailable&&!choice.complete(),"missing pronunciation keeps aggregate incomplete despite translation and original script availability");
        List<String> rows=selectionRows(job);String translation=axis(rows,"translation"),script=axis(rows,"script"),pronunciation=axis(rows,"pronunciation");
        check(translation.contains("state=AVAILABLE")&&translation.contains("translation_available=true")&&translation.contains("selection=on"),"translation status, material and display choice are distinct");
        check(translation.contains("lyrics_language=fr,en-US,de,es,it,pt,ja,ko "),"offered keys stop at eight legal native entries");
        check(translation.contains("count=13")&&translation.contains("loaded=8")&&translation.contains("rejected=2")&&translation.contains("reason=KEYS_FILTERED_AND_TRUNCATED"),"filtered and omitted keys have truthful bounded counters");
        check(script.contains("actual_language=zh-Hans")&&script.contains("requested_language=Hans")&&script.contains("state=AVAILABLE")&&script.contains("script_available=true")&&script.contains("reason=ORIGINAL_SCRIPT")&&script.contains("count=0"),"original Hans availability is distinct from absent advertised alternative scripts");
        check(pronunciation.contains("requested_language=zh-Hans")&&pronunciation.contains("script_language=Hans")&&pronunciation.contains("pronunciation_available=false"),"pronunciation language and script are independent request diagnostics");
        for(String row:rows){check(row.contains("complete=false")&&row.contains("visual_verified=false"),"axis records carry aggregate material result without claiming visible success");
            check(!row.contains("PRIVATE_LYRIC")&&!row.contains("5685129")&&!row.contains("<tt"),"illegal native keys cannot expose lyrics or resource values");}
        ContentLanguageTrace.job("fixture-follow-host-diagnostics",902);job=ContentLanguageTrace.currentJobRef();
        choice=api.select(new SongInfo.SongInfoNative(RAW),new ContentLanguageLyricsPolicy.Selection("","","","","on","host"));
        check(choice.complete(),"no requested axes retain the existing follow-host complete rule");
        for(String row:selectionRows(job))check(row.contains("state=NOT_REQUESTED")&&row.contains("complete=true"),"vacuous completion is explicitly distinguishable from selected material availability");
        ContentLanguageTrace.job("fixture-rejected-selection-diagnostics",903);job=ContentLanguageTrace.currentJobRef();
        choice=api.select(new SongInfo.SongInfoNative(RAW+" reject"),new ContentLanguageLyricsPolicy.Selection("fr","","","","on","host"));
        check(!choice.complete()&&!choice.translationAvailable,"diagnostics do not alter native setter rejection");
        translation=axis(selectionRows(job),"translation");
        check(translation.contains("negotiated_language=fr")&&translation.contains("state=SELECTION_REJECTED")&&translation.contains("translation_available=false"),"advertised language and setter acceptance are reported separately");
    }
    private static void clearDisk(Path root)throws Exception{
        Path path=root.resolve("clear-disk");String key=selection().key(),otherKey=ContentLanguageCache.digest("other-clear-selection");
        ContentLanguageCache.Item library=item(),catalog=new ContentLanguageCache.Item("catalog:songs:123","123","",false,false,"Original title","Original artist","Original album");
        ContentLanguageLyricsCache.Record first=record(ACCOUNT,key,library,"us",RAW,LOCALIZED),second=record(ACCOUNT,key,catalog,"us",RAW,LOCALIZED);
        Path namespace=path.resolve(ACCOUNT).resolve(key),otherStage=path.resolve(OTHER).resolve(key).resolve(ContentLanguageCache.digest("other-stage")+".stage");
        Path apple=root.resolve("synthetic-Apple-offline-original.ttml"),audio=root.resolve("synthetic-download-audio");
        Files.write(apple,RAW.getBytes(java.nio.charset.StandardCharsets.UTF_8));Files.write(audio,new byte[]{1,2,3});
        try(ContentLanguageLyricsCache.Store store=new ContentLanguageLyricsCache.Store(path.toFile(),1024*1024,false)){
            store.commit(first,()->true);store.reconcileInventory(ACCOUNT,key,Collections.emptySet(),()->true);store.commit(second,()->true);
            store.commit(record(OTHER,key,library,"us",RAW,LOCALIZED),()->true);store.commit(record(ACCOUNT,otherKey,library,"us",RAW,LOCALIZED),()->true);
            Path stage=namespace.resolve(ContentLanguageCache.digest("selected-stage")+".stage"),provenance=namespace.resolve("provenance.key"),unknown=namespace.resolve("unknown.txt");
            Files.write(stage,new byte[]{4,5});Files.write(otherStage,new byte[]{6,7});Files.write(provenance,new byte[]{8,9});Files.write(unknown,new byte[]{10});
            Path nested=namespace.resolve("unrelated");Files.createDirectories(nested);Path nestedKnown=nested.resolve(first.key()+".lyrics");Files.write(nestedKnown,new byte[]{11});
            fails(ContentLanguageLyricsCache.CancelledException.class,()->store.clearSelected(ACCOUNT,key,()->false),"cancelled clear cannot remove selected namespace");
            equal(1,store.index(ACCOUNT,key,()->true).size(),"cancelled clear preserves active group");
            check(Files.isRegularFile(namespace.resolve(first.key()+".retained")),"cancelled clear preserves retained offline group");
            ContentLanguageLyricsCache.ClearResult result=store.clearSelected(ACCOUNT,key,()->true);
            equal(3L,result.removedFiles,"clear includes active, retained, and selected staging files");check(result.removedBytes>0,"clear reports actual released bytes");
            equal(0L,result.remainingFiles,"clear verifies zero remaining generated files");equal(0L,result.remainingBytes,"clear verifies zero selected retained bytes");
            equal(1,store.index(OTHER,key,()->true).size(),"clear leaves other account records");equal(1,store.index(ACCOUNT,otherKey,()->true).size(),"clear leaves other language records");
            check(Files.isRegularFile(otherStage),"clear leaves other account staging file");check(Files.isRegularFile(provenance),"clear never deletes provenance key");
            check(Files.isRegularFile(unknown)&&Files.isRegularFile(nestedKnown),"clear neither deletes unknown files nor recurses into directories");
            check(Arrays.equals(RAW.getBytes(java.nio.charset.StandardCharsets.UTF_8),Files.readAllBytes(apple)),"clear cannot touch Apple original offline file");
            check(Arrays.equals(new byte[]{1,2,3},Files.readAllBytes(audio)),"clear cannot touch downloaded audio");check(store.bytes()>0,"global space still counts retained other namespaces");
            store.commit(first,()->true);store.commit(second,()->true);
            Path blocker=namespace.resolve(ContentLanguageCache.digest("nonregular")+".lyrics");Files.createDirectories(blocker);Path keep=blocker.resolve("untouched");Files.write(keep,new byte[]{12});
            try{store.clearSelected(ACCOUNT,key,()->true);throw new AssertionError("nonregular entry must report partial clear");}
            catch(ContentLanguageLyricsCache.ClearException partial){equal(2L,partial.result.removedFiles,"partial clear reports successfully removed groups");equal(1L,partial.result.remainingFiles,"partial clear reports blocked entry");equal(-1L,partial.result.remainingBytes,"unmeasurable blocked entry never reports zero bytes");}
            check(Files.isRegularFile(keep),"partial clear never recursively removes suspicious entry");Files.delete(keep);Files.delete(blocker);
            store.commit(first,()->true);store.commit(second,()->true);
            Path earlier=namespace.resolve((first.key().compareTo(second.key())<0?first.key():second.key())+".lyrics");
            try{store.clearSelected(ACCOUNT,key,()->Files.exists(earlier));throw new AssertionError("mid-clear cancellation must be reported");}
            catch(ContentLanguageLyricsCache.CancelledException cancelled){check(cancelled.clearing!=null,"cancelled clear supplies partial statistics");equal(1L,cancelled.clearing.removedFiles,"cancel stops immediately after first deletion");equal(1L,cancelled.clearing.remainingFiles,"cancel preserves remaining selected file");}
            ContentLanguageLyricsCache.ClearResult retry=store.clearSelected(ACCOUNT,key,()->true);equal(1L,retry.removedFiles,"clear retry removes only remaining file");equal(0L,retry.remainingFiles,"clear retry verified complete");
        }
        try(ContentLanguageLyricsCache.Store cold=new ContentLanguageLyricsCache.Store(path.toFile(),1024*1024,false)){
            equal(0,cold.index(ACCOUNT,key,()->true).size(),"cold restart cannot resurrect cleared active records");equal(0,cold.retainedSources(ACCOUNT,key,()->true).size(),"cold restart cannot resurrect cleared retained records");
            equal(1,cold.index(OTHER,key,()->true).size(),"other account survives clear and cold restart");check(Files.isRegularFile(otherStage),"clear-only opening does not recover stages in other namespaces");
        }
    }
    private static Bundle config(long rev,String translation,String display){
        Bundle b=new Bundle();b.putLong("revision",rev);b.putString("lyricTranslationLanguage",translation);b.putString("lyricOriginalScript","Latn");
        b.putString("lyricPronunciationLanguage","en-US");b.putString("lyricPronunciationScript","Latn");b.putString("lyricTranslationDisplay",display);b.putString("lyricPronunciationDisplay","host");
        Bundle outer=new Bundle();outer.putBundle("contentLanguages",b);return outer;
    }
    private static void response(String token,String id,String type,String raw,String localized){
        JSONObject a=new JSONObject().put("ttml",raw).put("ttmlLocalizations",localized).put("playParams",new JSONObject().put("id","official-lyric-id"));
        JSONObject.documents.put(token,new JSONObject().put("data",new JSONArray().put(new JSONObject().put("id",id).put("type",type).put("attributes",a))));
    }
    private static void drainUntil(java.util.function.BooleanSupplier done)throws Exception{
        long until=System.nanoTime()+3_000_000_000L;while(!done.getAsBoolean()&&System.nanoTime()<until){Handler.drain();Thread.sleep(5);}Handler.drain();check(done.getAsBoolean(),"asynchronous lyric read completed");
    }
    private static void hooks(Path root)throws Exception{
        ContentLanguageLyricsHooks.install(ContentLanguageLyricsTests.class.getClassLoader());
        check(XposedBridge.hooks.size()==26,"native TTML, scoped menu, user-toggle feedback, track setters and shared-pointer lifetime hooks registered");
        check(XposedBridge.hooks.containsKey(com.apple.android.music.player.fragment.f0.class.getMethod("invoke",Object.class))
                &&XposedBridge.hooks.containsKey(com.apple.android.music.player.fragment.g0.class.getMethod("invoke",Object.class)),
            "audited user callbacks have feedback hooks without treating setters as user intent");
        check(XposedBridge.hooks.containsKey(SongInfo.SongInfoNative.class.getMethod("setPronunciation",String.class))
                && XposedBridge.hooks.containsKey(SongInfo.SongInfoNative.class.getMethod("setScript",String.class)),
                "real pronunciation and original-script setters are observed independently");
        check(XposedBridge.hooks.containsKey(SongInfo.SongInfoPtr.class.getMethod("close"))
                && XposedBridge.hooks.containsKey(SongInfo.SongInfoPtr.class.getMethod("deallocate"))
                && XposedBridge.hooks.containsKey(SongInfo.SongInfoPtr.class.getMethod("deallocate",boolean.class)),
                "all public shared-pointer release paths revoke selection evidence");
        ContentLanguageLyricsHooks.onConfig(config(1,"fr-FR","host"));check(ContentLanguageLyricsHooks.enabled(),"lyric targets independent");
        Path path=root.resolve("runtime");ContentLanguageLyricsHooks.ready(path.toFile(),ACCOUNT,10);
        ContentLanguageHostSource source=new ContentLanguageHostSource();response("good","123","syllable-lyrics",RAW,LOCALIZED);
        ContentLanguageCache.Ticket ticket=new ContentLanguageCache.Ticket(ACCOUNT,"en-US",1,"lyric-test");
        ContentLanguageCache.Item item=item();
        equal(ContentLanguageCache.Outcome.WAITING_NETWORK,ContentLanguageLyricsHooks.rebuild(source,item,false,false,t->true,ticket),"never obtained target waits offline");
        equal(0,source.calls,"no acquisition when offline");
        equal(ContentLanguageCache.Outcome.VERIFIED,ContentLanguageLyricsHooks.rebuild(source,item,false,true,t->true,ticket),"native-validated material cached");
        check(source.path.contains("l%5Blyrics%5D=fr-FR"),"dedicated translation request");
        check(source.path.contains("l%5Bscript%5D=en-Latn"),"script follows inspected original language");
        check(source.path.contains("extend=ttmlLocalizations"),"localization document requested");
        int calls=source.calls;
        equal(ContentLanguageCache.Outcome.VERIFIED,ContentLanguageLyricsHooks.rebuild(source,item,false,false,t->true,ticket),"offline cache revalidated without network");
        equal(calls,source.calls,"offline reuse makes zero network calls");
        Song song=new Song();PlayerLyricsViewModel vm=new PlayerLyricsViewModel();PlayerLyricsViewFragment fragment=new PlayerLyricsViewFragment(vm);
        Method load=PlayerLyricsViewModel.class.getMethod("loadLyrics",PlaybackItem.class),update=PlayerLyricsViewFragment.class.getMethod("R2",SongInfo.SongInfoPtr.class);
        vm.lyrics.listener=value->{try{SongInfo.SongInfoPtr ptr=(SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)value).getFirst();XposedBridge.invoke(update,fragment,ptr);}catch(Exception e){throw new RuntimeException(e);}};
        XposedBridge.invoke(load,vm,song);drainUntil(()->vm.mapped>0);
        equal(0,vm.originalLoads,"cached reader replaces original stale-file path");
        SongInfo.SongInfoPtr ptr=(SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)vm.lyrics.value).getFirst();
        equal("fr",ptr.get().translation,"actual parsed translation selected");equal("en-Latn",ptr.get().script,"original script selected independently");
        check(Boolean.TRUE.equals(vm.translationAvailable.value),"native availability repairs system-equals-source branch");
        check(fragment.i0.d&&fragment.i0.e,"fragment adapter rebound for selected material");equal(View.VISIBLE,fragment.g0.j0.visibility,"native translation control availability restored");
        check(fragment.a.a0&&fragment.a.b0,"host menu receives true parser availability");check(fragment.i0.a.notifications>0,"adapter gets explicit rebind request");
        check(Boolean.TRUE.equals(XposedBridge.invoke(PlayerLyricsViewFragment.class.getMethod("G2",SongInfo.SongInfoPtr.class),fragment,ptr)),"display predicate uses verified selected material");
        // A private timeline failure occurs after LiveData has accepted ownership.
        PlayerLyricsViewModel timelineFailureVm=new PlayerLyricsViewModel();Song timelineFailureItem=new Song();
        timelineFailureVm.fixtureMapFailure=new IllegalStateException("synthetic timeline failure");
        XposedBridge.invoke(load,timelineFailureVm,timelineFailureItem);drainUntil(()->timelineFailureVm.originalLoads>0);
        SongInfo.SongInfoPtr retainedTimeline=(SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)timelineFailureVm.lyrics.value).getFirst();
        check(!retainedTimeline.dead,"timeline exception cannot free the pointer already delivered to the host");
        equal(0,timelineFailureVm.mapped,"failed timeline is not reported as bound");
        equal("IllegalStateException",ContentLanguageLyricsHooks.status().getString("failure",""),"private invocation records the actual unwrapped failure");
        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"),timelineFailureVm);

        PlayerLyricsViewModel observerFailureVm=new PlayerLyricsViewModel();Song observerFailureItem=new Song();
        observerFailureVm.lyrics.listener=value->{throw new IllegalStateException("synthetic observer failure");};
        XposedBridge.invoke(load,observerFailureVm,observerFailureItem);drainUntil(()->observerFailureVm.originalLoads>0);
        SongInfo.SongInfoPtr retainedObserver=(SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)observerFailureVm.lyrics.value).getFirst();
        check(!retainedObserver.dead,"observer exception after setValue retains host pointer ownership");
        equal(0,observerFailureVm.mapped,"failed observer publication cannot claim timeline completion");
        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"),observerFailureVm);

        Method invokeTimeline=ContentLanguageLyricsHooks.class.getDeclaredMethod("invokeTimeline",Object.class,Object.class);invokeTimeline.setAccessible(true);
        PlayerLyricsViewModel fatalVm=new PlayerLyricsViewModel();StackOverflowError fatal=new StackOverflowError("synthetic fatal");
        fatalVm.fixtureMapError=fatal;
        try{invokeTimeline.invoke(null,fatalVm,ptr);throw new AssertionError("fatal timeline failure swallowed");}
        catch(InvocationTargetException expected){check(expected.getCause()==fatal,"fatal timeline failure escapes without fallback conversion");}
        fails(InvocationTargetException.class,()->invokeTimeline.invoke(null,new Object(),ptr),"timeline invocation refuses an unrelated owner");
        com.apple.android.music.lyrics.StaticLyricsFragment staticPage=new com.apple.android.music.lyrics.StaticLyricsFragment(vm,song);staticPage.other=new PlayerLyricsViewModel();
        Method staticUpdate=com.apple.android.music.lyrics.StaticLyricsFragment.class.getDeclaredMethod("w1",com.apple.android.music.lyrics.StaticLyricsFragment.class,SongInfo.SongInfoPtr.class);
        Method staticBind=com.apple.android.music.lyrics.a.class.getDeclaredMethod("p",androidx.recyclerview.widget.RecyclerView.D.class,int.class);
        Method staticMenu=com.apple.android.music.lyrics.StaticLyricsFragment.class.getDeclaredMethod("onPrepareOptionsMenu",android.view.Menu.class);
        XposedBridge.invoke(staticUpdate,null,staticPage,ptr);equal("fr",ptr.get().translation,"static page keeps actual selected target");
        check(staticPage.g.translations!=null,"static page receives official native translated lines");equal("en-US",vm.getCurrentSystemLyricsLanguage(),"custom getter target never escapes static binding scope");
        equal("en-US",staticPage.otherTarget,"nested unrelated ViewModel not localized");
        android.view.Menu menu=new android.view.Menu();XposedBridge.invoke(staticMenu,staticPage,menu);check(menu.visible,"static menu reflects requested native availability");
        XposedBridge.invoke(staticBind,staticPage.e,new androidx.recyclerview.widget.RecyclerView.D(),1);check(staticPage.e.boundTranslation,"static row uses host display switch");
        staticPage.fail=true;fails(IllegalStateException.class,()->XposedBridge.invoke(staticUpdate,null,staticPage,ptr),"static host exception propagated");staticPage.fail=false;
        equal("en-US",vm.getCurrentSystemLyricsLanguage(),"exception closes static target scope");
        Method untimed=PlayerLyricsViewFragment.class.getDeclaredMethod("N2",SongInfo.SongInfoPtr.class,boolean.class);
        XposedBridge.invoke(untimed,fragment,ptr,true);
        com.apple.android.music.player.M textAdapter=(com.apple.android.music.player.M)fragment.g0.Y.getAdapter();
        check(textAdapter.e.toString().contains("translated first"),"untimed body shows native translated lines");
        equal(0,com.apple.android.music.utils.AppSharedPreferences.writes,"read projections never write Apple preferences");
        com.apple.android.music.utils.AppSharedPreferences.setLyricsTranslationSelected(false);Handler.drain();
        check(!textAdapter.e.toString().contains("translated first"),"host hide control refreshes untimed body");
        Method setValue=androidx.lifecycle.MutableLiveData.class.getMethod("setValue",Object.class),buildMap=PlayerLyricsViewModel.class.getDeclaredMethod("buildTimeRangeToLyricsMap",SongInfo.SongInfoPtr.class);
        check(java.lang.reflect.Modifier.isPrivate(buildMap.getModifiers()),"timeline fixture retains audited private ABI");buildMap.setAccessible(true);
        SongInfo.SongInfoNative lateSong=new SongInfo.SongInfoNative(RAW);lateSong.setAdamId(123);lateSong.setQueueId(7);SongInfo.SongInfoPtr late=new SongInfo.SongInfoPtr(lateSong);
        Object accepted=vm.lyrics.value;int acceptedMap=vm.mapped;
        XposedBridge.invoke(setValue,vm.lyrics,new kotlin.Pair<>(late,null));equal(accepted,vm.lyrics.value,"late same-song host result cannot replace rebuilt document");
        XposedBridge.invoke(setValue,vm.lyrics,new kotlin.Pair<>(null,new IOException("synthetic previous request failed")));equal(accepted,vm.lyrics.value,"late previous request error cannot erase selected lyrics");
        XposedBridge.invoke(buildMap,vm,late);equal(acceptedMap,vm.mapped,"late host result cannot overwrite current timeline map");
        androidx.lifecycle.MutableLiveData unrelated=new androidx.lifecycle.MutableLiveData(null);XposedBridge.invoke(setValue,unrelated,"unrelated");equal("unrelated",unrelated.value,"other LiveData untouched");
        Song secondSong=new Song();secondSong.queue=8;PlayerLyricsViewModel secondVm=new PlayerLyricsViewModel();XposedBridge.invoke(load,secondVm,secondSong);
        drainUntil(()->secondVm.mapped>0);SongInfo.SongInfoPtr secondPtr=(SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)secondVm.lyrics.value).getFirst();
        equal(8L,secondPtr.get().getQueueId(),"second ViewModel keeps its own queue identity");
        equal(null,ContentLanguageLyricsHooks.trustedNative(vm,secondPtr),"other ViewModel cannot borrow current pointer projection");
        equal(null,ContentLanguageLyricsHooks.trustedNative(secondVm,ptr),"same song pointer cannot cross ViewModel ownership");
        int secondMapped=secondVm.mapped;secondSong.queue=9;ContentLanguageLyricsHooks.refreshIfNeeded(secondVm,secondSong);drainUntil(()->secondVm.mapped>secondMapped);
        equal(9L,((SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)secondVm.lyrics.value).getFirst()).get().getQueueId(),"static resume detects reused song with new queue identity");
        equal(null,ContentLanguageLyricsHooks.trustedNative(secondVm,secondPtr),"old queue pointer cannot be reassociated with reused owner");
        XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"),secondVm);
        vm.translationSelected.value=false;
        check(Boolean.FALSE.equals(XposedBridge.invoke(PlayerLyricsViewFragment.class.getMethod("G2",SongInfo.SongInfoPtr.class),fragment,ptr)),"host user's hide control remains effective");vm.translationSelected.value=true;
        String acquisition=ContentLanguageLyricsHooks.selectionKey();
        ContentLanguageLyricsHooks.onConfig(config(2,"fr-FR","on"));equal(acquisition,ContentLanguageLyricsHooks.selectionKey(),"show switch keeps disk namespace");
        vm.translationSelected.value=false;int oldMap=vm.mapped;XposedBridge.invoke(load,vm,song);final int beforeShow=oldMap;drainUntil(()->vm.mapped>beforeShow);
        check(fragment.i0.d,"module show preference independent of acquisition target");equal(false,vm.translationSelected.value,"module show does not write Apple preference");
        SongInfo.SongInfoPtr shown=(SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)vm.lyrics.value).getFirst();XposedBridge.invoke(staticUpdate,null,staticPage,shown);
        XposedBridge.invoke(staticBind,staticPage.e,new androidx.recyclerview.widget.RecyclerView.D(),1);check(staticPage.e.boundTranslation,"static forced-show is local to verified row");
        equal(false,com.apple.android.music.utils.AppSharedPreferences.isLyricsTranslationSelected(),"static display scope never changes global preference getter");
        ContentLanguageLyricsHooks.onConfig(config(3,"fr-FR","off"));oldMap=vm.mapped;XposedBridge.invoke(load,vm,song);final int beforeHide=oldMap;drainUntil(()->vm.mapped>beforeHide);
        check(!fragment.i0.d,"module hide preference applied to actual adapter");equal(acquisition,ContentLanguageLyricsHooks.selectionKey(),"hide switch keeps offline material");
        SongInfo.SongInfoPtr hidden=(SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)vm.lyrics.value).getFirst();XposedBridge.invoke(staticUpdate,null,staticPage,hidden);
        XposedBridge.invoke(staticBind,staticPage.e,new androidx.recyclerview.widget.RecyclerView.D(),1);check(!staticPage.e.boundTranslation,"static hide preference independent of native target");
        equal(1,com.apple.android.music.utils.AppSharedPreferences.writes,"only explicit host test toggle wrote preference");
        ContentLanguageLyricsHooks.onConfig(config(4,"fr-FR","host"));vm.translationSelected.value=true;
        oldMap=vm.mapped;XposedBridge.invoke(load,vm,song);final int beforeHost=oldMap;drainUntil(()->vm.mapped>beforeHost);
        check(fragment.i0.d,"follow host restored without acquisition");
        int mapped=vm.mapped;song.id="999";XposedBridge.invoke(load,vm,song);equal(1,vm.originalLoads,"reused object other song not projected");equal(mapped,vm.mapped,"no old song pointer published for new identity");
        song.id="123";song.custom=true;XposedBridge.invoke(load,vm,song);equal(2,vm.originalLoads,"manual lyrics preserved");song.custom=false;
        XposedBridge.invoke(setValue,vm.lyrics,new kotlin.Pair<>(null,null));check(vm.lyrics.value instanceof kotlin.Pair,"custom lyric result path is not blocked by previous owner");
        song.title="User edited";XposedBridge.invoke(load,vm,song);equal(3,vm.originalLoads,"edited baseline not overridden");song.title="Original title";
        int beforeWrongResource=SongInfo.SongInfoNative.fixtureAdamWrites.get();
        response("wrong","999","syllable-lyrics",RAW,LOCALIZED);source.response="wrong";
        equal(ContentLanguageCache.Outcome.UNMATCHED,ContentLanguageLyricsHooks.rebuild(source,item,true,true,t->true,ticket),"wrong release refused");
        equal(beforeWrongResource,SongInfo.SongInfoNative.fixtureAdamWrites.get(),"different response catalog rejected before any native identity assignment");
        source.response="wrongtype";response("wrongtype","123","lyrics",RAW,LOCALIZED);
        equal(ContentLanguageCache.Outcome.UNMATCHED,ContentLanguageLyricsHooks.rebuild(source,item,true,true,t->true,ticket),"unexpected resource type refused");
        source.response="clock";response("clock","123","syllable-lyrics",RAW,LOCALIZED+" changed-clock");
        equal(ContentLanguageCache.Outcome.UNMATCHED,ContentLanguageLyricsHooks.rebuild(source,item,true,true,t->true,ticket),"different localization timeline refused");
        source.response="missing";response("missing","123","syllable-lyrics",RAW+" missing",LOCALIZED+" missing");
        equal(ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE,ContentLanguageLyricsHooks.rebuild(source,item,true,true,t->true,ticket),"no translation reports material gap");
        int afterMissing=source.calls;
        equal(ContentLanguageCache.Outcome.VERIFIED,ContentLanguageLyricsHooks.rebuild(source,item,false,false,t->true,ticket),"new negative result retains valid offline target group");
        equal(afterMissing,source.calls,"retained target remains offline");
        source.response="good";
        PlayerLyricsViewModel closing=new PlayerLyricsViewModel();Song closingSong=new Song();closingSong.queue=701;
        // A queue-scoped gate captures this load's pointer. A global parser "last"
        // can be overwritten by a different live ViewModel's scheduled refresh.
        try(com.apple.android.music.ttml.javanative.TTMLParser.TTMLParserNative.ParseGate gate=
                com.apple.android.music.ttml.javanative.TTMLParser.TTMLParserNative.blockQueue(closingSong.queue)){
            XposedBridge.invoke(load,closing,closingSong);
            check(gate.entered.await(1,java.util.concurrent.TimeUnit.SECONDS),"module parser entered on worker for closing queue");
            SongInfo.SongInfoPtr closingPointer=gate.pointer();
            XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"),closing);
            gate.release.countDown();
            check(gate.deallocated.await(3,java.util.concurrent.TimeUnit.SECONDS),"cleared VM's exact parsed pointer is released");
            Handler.drain(); // May run another live owner's pending refresh.
            check(closingPointer.dead,"closing pointer remains released after other owner refreshes");
            equal(null,closing.lyrics.value,"cleared VM receives no delayed native pointer");
        }
        PlayerLyricsViewModel publicationRace=new PlayerLyricsViewModel();java.util.concurrent.atomic.AtomicReference<SongInfo.SongInfoPtr> refused=new java.util.concurrent.atomic.AtomicReference<>();
        publicationRace.lyrics.beforeSet=value->{refused.set((SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)value).getFirst());ContentLanguageLyricsHooks.invalidateAccount();};
        XposedBridge.invoke(load,publicationRace,new Song());drainUntil(()->refused.get()!=null);
        equal(null,publicationRace.lyrics.value,"account invalidated at setter boundary cannot receive pending document");
        check(refused.get().dead,"native ownership retained and released when publication hook rejects delivery");
        ContentLanguageLyricsHooks.ready(path.toFile(),ACCOUNT,10);
        AtomicBoolean current=new AtomicBoolean(true);source.afterRead=()->current.set(false);
        fails(ContentLanguageLyricsCache.CancelledException.class,()->ContentLanguageLyricsHooks.rebuild(source,item,true,true,t->current.get(),ticket),"cancel after async response rejects stale result");source.afterRead=null;
        source.auth=true;equal(ContentLanguageCache.Outcome.AUTH_REQUIRED,ContentLanguageLyricsHooks.rebuild(source,item,true,true,t->true,ticket),"auth need is separate");source.auth=false;
        source.missing=true;equal(ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE,ContentLanguageLyricsHooks.rebuild(source,item,true,true,t->true,ticket),"missing official resource truthful");source.missing=false;
        ContentLanguageLyricsHooks.invalidateAccount();ContentLanguageRuntime.generation=11;
        ContentLanguageLyricsHooks.ready(path.toFile(),ACCOUNT,10);
        Field active=ContentLanguageLyricsHooks.class.getDeclaredField("active");active.setAccessible(true);equal(0,((Map<?,?>)active.get(null)).size(),"stale runtime epoch cannot republish account");
        ContentLanguageLyricsHooks.ready(path.toFile(),OTHER,11);equal(0,((Map<?,?>)active.get(null)).size(),"new account does not inherit prior documents");
        ContentLanguageLyricsHooks.ready(path.toFile(),ACCOUNT,11);equal(1,((Map<?,?>)active.get(null)).size(),"cold index reload restores prior account only");
        fails(ContentLanguageLyricsCache.CancelledException.class,()->ContentLanguageLyricsHooks.reconcileInventory(Collections.emptySet(),t->false,ticket),"cancelled runtime inventory cannot withdraw mapping");
        equal(1,((Map<?,?>)active.get(null)).size(),"cancelled reconciliation preserves memory mapping");
        ContentLanguageLyricsHooks.reconcileInventory(Collections.emptySet(),t->true,ticket);
        equal(0,((Map<?,?>)active.get(null)).size(),"complete inventory withdraws old library memory mapping");
        PlayerLyricsViewModel absent=new PlayerLyricsViewModel();XposedBridge.invoke(load,absent,new Song());equal(1,absent.originalLoads,"deleted library source cannot use cached lyric projection");
        ContentLanguageLyricsHooks.invalidateAccount();ContentLanguageLyricsHooks.ready(path.toFile(),ACCOUNT,11);
        equal(0,((Map<?,?>)active.get(null)).size(),"withdrawn runtime mapping stays inactive at cold prepare");
        equal(ContentLanguageCache.Outcome.WAITING_NETWORK,ContentLanguageLyricsHooks.rebuild(source,item,false,false,t->true,ticket),"retained bytes alone do not reauthorize stale source alias");
        equal(ContentLanguageCache.Outcome.VERIFIED,ContentLanguageLyricsHooks.rebuild(source,item,true,true,t->true,ticket),"fresh trusted inventory item can rebuild withdrawn alias");
        equal(1,((Map<?,?>)active.get(null)).size(),"verified resource restores only its own current alias");
        ContentLanguageLyricsHooks.onConfig(config(10,"de-DE","host"));equal(0,((Map<?,?>)active.get(null)).size(),"rapid language switch withdraws old lyric data");
        ContentLanguageLyricsHooks.onConfig(config(9,"fr-FR","host"));equal(new ContentLanguageLyricsPolicy.Selection("de-DE","Latn","en-US","Latn","host","host").key(),ContentLanguageLyricsHooks.selectionKey(),"older config ignored");
        ContentLanguageLyricsHooks.onConfig(config(11,"","on"));ContentLanguageLyricsHooks.ready(path.toFile(),ACCOUNT,11);
        PlayerLyricsViewModel hostTargetVm=new PlayerLyricsViewModel();XposedBridge.invoke(load,hostTargetVm,new Song());
        SongInfo.SongInfoNative hostTargetSong=new SongInfo.SongInfoNative(RAW);hostTargetSong.setAdamId(123);hostTargetSong.setQueueId(7);hostTargetSong.setTranslation("fr");
        SongInfo.SongInfoPtr hostTargetPtr=new SongInfo.SongInfoPtr(hostTargetSong);ContentLanguageLyricsHooks.NativeSelection followed=ContentLanguageLyricsHooks.trustedNative(hostTargetVm,hostTargetPtr);
        check(followed!=null&&followed.current(),"unchanged host translation can be associated with exact source");
        equal("fr",followed.translation(),"follow-host acquisition uses native selected translation for plain rendering");
        check(followed.showTranslation(false),"explicit display-on can show an available host-selected target without replacing target");
        ContentLanguageLyricsHooks.onConfig(config(12,"fr-FR","host"));ContentLanguageLyricsHooks.ready(path.toFile(),ACCOUNT,11);
        equal(1,((Map<?,?>)active.get(null)).size(),"clear fixture restores selected cached namespace");
        fails(ContentLanguageLyricsCache.CancelledException.class,()->ContentLanguageLyricsHooks.clearSelected(path.toFile(),ACCOUNT,10,t->true,ticket),"stale source epoch cannot clear lyrics");
        fails(ContentLanguageLyricsCache.CancelledException.class,()->ContentLanguageLyricsHooks.clearSelected(path.toFile(),OTHER,11,t->true,ticket),"wrong account cannot clear lyrics");
        fails(ContentLanguageLyricsCache.CancelledException.class,()->ContentLanguageLyricsHooks.clearSelected(path.toFile(),ACCOUNT,11,t->false,ticket),"cancelled runtime request cannot clear lyrics");
        equal(1,((Map<?,?>)active.get(null)).size(),"rejected clear requests retain memory authorization");
        Path clearBlock=path.resolve("lyrics").resolve(ACCOUNT).resolve(ContentLanguageLyricsHooks.selectionKey()).resolve(ContentLanguageCache.digest("runtime-clear-block")+".stage");
        Files.createDirectories(clearBlock);Path protectedChild=clearBlock.resolve("protected");Files.write(protectedChild,new byte[]{1});
        fails(ContentLanguageLyricsCache.ClearException.class,()->ContentLanguageLyricsHooks.clearSelected(path.toFile(),ACCOUNT,11,t->true,ticket),"runtime partial clear does not report success");
        equal(0,((Map<?,?>)active.get(null)).size(),"partial clear withdraws current cached display authorization first");
        equal("CLEAR_PARTIAL",ContentLanguageLyricsHooks.status().getString("state",""),"partial runtime clear reported explicitly");
        equal(1L,ContentLanguageLyricsHooks.status().getBundle("lastClear").getLong("remainingFiles",-1),"runtime reports remaining failed entry");
        Files.delete(protectedChild);Files.delete(clearBlock);
        Bundle cleared=ContentLanguageLyricsHooks.clearSelected(path.toFile(),ACCOUNT,11,t->true,ticket);equal(0L,cleared.getLong("remainingFiles",-1),"runtime clear retry verifies zero files");
        equal(0L,cleared.getLong("remainingBytes",-1),"runtime clear retry verifies zero retained bytes");equal("CLEARED",ContentLanguageLyricsHooks.status().getString("state",""),"only completed clear reports CLEARED");
        Bundle emptyPolicy=new Bundle(),outer=new Bundle();emptyPolicy.putLong("revision",13);emptyPolicy.putString("lyricTranslationDisplay","on");outer.putBundle("contentLanguages",emptyPolicy);
        ContentLanguageLyricsHooks.onConfig(outer);ContentLanguageLyricsHooks.ready(path.toFile(),ACCOUNT,11);
        equal(ContentLanguageCache.Outcome.VERIFIED,ContentLanguageLyricsHooks.rebuild(source,item,true,true,t->true,ticket),"display-only namespace can retain official material");
        emptyPolicy.putLong("revision",14);emptyPolicy.putString("lyricTranslationDisplay","host");ContentLanguageLyricsHooks.onConfig(outer);check(!ContentLanguageLyricsHooks.enabled(),"clear remains available with lyric overrides disabled");
        int beforeClearCalls=source.calls;Bundle disabledCleared=ContentLanguageLyricsHooks.clearSelected(path.toFile(),ACCOUNT,11,t->true,ticket);
        equal(1L,disabledCleared.getLong("removedFiles",-1),"disabled lyric policy can clear its current materials namespace");equal(0L,disabledCleared.getLong("remainingBytes",-1),"disabled clear confirms no retained bytes");equal(beforeClearCalls,source.calls,"clear itself performs no network request");
        ContentLanguageLyricsHooks.onConfig(config(15,"fr-FR","host"));ContentLanguageLyricsHooks.ready(path.toFile(),ACCOUNT,11);
        equal(ContentLanguageCache.Outcome.VERIFIED,ContentLanguageLyricsHooks.rebuild(source,item,true,true,t->true,ticket),"fresh rebuild after clear restores selected source");
        Path cancelFile=path.resolve("lyrics").resolve(ACCOUNT).resolve(ContentLanguageLyricsHooks.selectionKey()).resolve(record(ACCOUNT,ContentLanguageLyricsHooks.selectionKey(),item,"us",RAW,LOCALIZED).key()+".lyrics");
        fails(ContentLanguageLyricsCache.CancelledException.class,()->ContentLanguageLyricsHooks.clearSelected(path.toFile(),ACCOUNT,11,t->Files.exists(cancelFile),ticket),"runtime cancellation at deletion boundary cannot report completed action");
        equal("CLEAR_CANCELLED",ContentLanguageLyricsHooks.status().getString("state",""),"cancelled runtime clear has explicit status");
        equal(1L,ContentLanguageLyricsHooks.status().getBundle("lastClear").getLong("removedFiles",-1),"cancelled runtime clear reports work already completed");
        equal(0L,ContentLanguageLyricsHooks.status().getBundle("lastClear").getLong("remainingFiles",-1),"cancelled runtime clear reports measured remaining files without claiming success");
    }
    public static void main(String[] args)throws Exception{
        Path root=Paths.get(args[0]);if(Files.exists(root))try(java.util.stream.Stream<Path> files=Files.walk(root)){for(Path p:files.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.delete(p);}
        Files.createDirectories(root);policy();disk(root);clearDisk(root);nativeBoundary();originalScripts();originalScriptVersionGate();selectionDiagnostics();hooks(root);
        System.out.println("Content lyric production fixtures: "+passed+" assertions; synthetic host/JNI only; real LSPosed validation not performed");
    }
}
