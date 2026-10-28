package cn.cxits.amenhancer;

import java.nio.file.*;
import java.io.*;
import java.util.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Real persistent runner with synthetic source results; no Android or network acceptance. */
public final class ContentLanguagePipelineTests {
    static int checks;
    static final String ACCOUNT=digest("pipeline-account");
    static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
    static Item item(String type,String id,boolean downloaded){return new Item("catalog:"+type+":"+id,id,"us",downloaded,false,"original-"+type,"artist","album",type);}
    static Result result(Item i,String language){return new Result(Outcome.VERIFIED,i.catalogId,"us",language,language,"target-"+i.resourceType,"artist-target","album-target","fixture",i.resourceType);}
    static final class Fixture implements Source {
        final List<Item> items=new ArrayList<>(); int fetches, auxiliaryCalls; boolean permitted=true, noScanNetwork;
        Outcome auxiliary=Outcome.VERIFIED; Runnable afterAuxiliary;
        public String accountNamespace(){return ACCOUNT;}
        public Page scan(String scope,String cursor,int limit)throws Exception{
            if(noScanNetwork)throw new WaitingNetworkException();
            int offset=cursor.isEmpty()?0:Integer.parseInt(cursor),end=Math.min(items.size(),offset+limit);
            return new Page(items.subList(offset,end),end==items.size()?"":Integer.toString(end),end==items.size());
        }
        public Result fetch(Item i,String language,boolean force){fetches++;return result(i,language);}
        public Outcome afterItem(Item i,Result metadata,boolean force){auxiliaryCalls++;if(afterAuxiliary!=null)afterAuxiliary.run();return auxiliary;}
    }
    static void run(Store store,Fixture fixture,Job job)throws Exception{new Runner(store,fixture,t->fixture.permitted,e->{}).run(job);}
    static File dir()throws IOException{return Files.createTempDirectory("am-language-pipeline-").toFile();}
    public static void main(String[]args)throws Exception{
        File root=dir();Fixture f=new Fixture();f.items.add(item("songs","7",true));f.items.add(item("albums","7",false));f.items.add(item("artists","7",false));f.items.add(item("playlists","pl.test-7",false));
        try(Store store=new Store(root,DEFAULT_LIMIT)){
            Job job=store.begin(ACCOUNT,"ja-JP",1,"library",false);run(store,f,job);
            check(job.processed==4&&job.lyricProcessed==4,"metadata and auxiliary checkpoints persisted separately");
            check(job.lyricAvailable==4&&job.lyricGaps==0,"available auxiliary resources counted independently");
            Map<String,Entry> entries=store.load(ACCOUNT,"ja-JP");
            check(entries.size()==4,"same numeric ID in three types cannot collide");
            check(entries.get("7").title.equals("target-songs"),"song compatibility key unchanged");
            check(entries.get("albums:7").title.equals("target-albums"),"album isolated from same-ID song");
            check(entries.get("artists:7").title.equals("target-artists"),"artist isolated from same-ID album");
            check(entries.get("playlists:pl.test-7").title.equals("target-playlists"),"non-numeric playlist identity supported");
            boolean rejected=false;try{store.activate(job,item("albums","7",false),result(item("songs","7",true),"ja-JP"),t->true);}catch(IOException expected){rejected=true;}
            check(rejected,"response resource type mismatch cannot activate");
        }
        try(Store cold=new Store(root,DEFAULT_LIMIT)){
            check(cold.load(ACCOUNT,"ja-JP").size()==4,"typed persistent records cold-load without source");
            check(cold.current().lyricAvailable==4,"auxiliary counters reconstructed on cold start");
            check(cold.load(ACCOUNT,"ja-JP").get("7").downloaded,"download pin survives typed migration");
            f.auxiliary=Outcome.OFFICIAL_UNAVAILABLE;f.fetches=0;f.auxiliaryCalls=0;
            Job missing=cold.begin(ACCOUNT,"ja-JP",2,"downloads",false);run(cold,f,missing);
            check(f.fetches==0&&f.auxiliaryCalls==4,"metadata cache hit still runs auxiliary work for all rows");
            check(missing.verified==4&&missing.lyricGaps==4,"metadata verified cannot conceal missing lyrics");
            check(missing.state.equals("FINISHED_WITH_GAPS"),"missing lyrics makes aggregate completion partial");
            cold.resetFailures(missing);check(missing.processed==0,"retry resets rows with successful metadata and missing lyrics");
            f.auxiliary=Outcome.VERIFIED;run(cold,f,missing);
            check(f.fetches==0&&missing.lyricAvailable==4,"lyrics retry reuses valid metadata");
        }
        Fixture waiting=new Fixture();waiting.items.add(item("songs","8",true));waiting.auxiliary=Outcome.WAITING_NETWORK;
        try(Store store=new Store(dir(),DEFAULT_LIMIT)){
            Job job=store.begin(ACCOUNT,"zh-Hans",3,"downloads",false);run(store,waiting,job);
            check(job.state.equals("WAITING_NETWORK")&&job.processed==0,"lyrics network wait keeps row pending");
            check(store.load(ACCOUNT,"zh-Hans").containsKey("8"),"already acquired metadata remains active during lyric wait");
            waiting.auxiliary=Outcome.VERIFIED;run(store,waiting,job);
            check(waiting.fetches==1&&job.lyricAvailable==1,"resume does not redownload acquired metadata");
        }
        Fixture cancelled=new Fixture();cancelled.items.add(item("songs","9",false));cancelled.afterAuxiliary=()->cancelled.permitted=false;
        try(Store store=new Store(dir(),DEFAULT_LIMIT)){
            Job job=store.begin(ACCOUNT,"en-US",4,"library",false);run(store,cancelled,job);
            check(job.processed==0&&store.rowState(store.rows(job).get(0)).equals("PENDING"),"cancel after auxiliary response cannot mark old job success");
        }
        Fixture scan=new Fixture();scan.items.add(item("songs","10",false));scan.noScanNetwork=true;
        try(Store store=new Store(dir(),DEFAULT_LIMIT)){
            Job job=store.begin(ACCOUNT,"en-US",5,"cloud",false);run(store,scan,job);
            check(job.state.equals("WAITING_NETWORK")&&!job.scanComplete&&job.cursor.isEmpty(),"network scan failure never becomes empty complete inventory");
            scan.noScanNetwork=false;run(store,scan,job);check(job.processed==1&&job.scanComplete,"resumable inventory after network recovery");
        }
        try(Store store=new Store(dir(),DEFAULT_LIMIT)){
            Job job=store.begin(ACCOUNT,"zh-Hans",6,"library",false);
            Item old=item("songs","15",false),download=item("songs","15",true);
            store.appendPage(job,new Page(Collections.singletonList(old),"download-phase",false));
            store.appendPage(job,new Page(Collections.singletonList(download),"",true));
            check(job.discovered==1,"duplicate library/download membership remains one row");
            check(store.item(store.rows(job).get(0)).downloaded,"later native download phase strengthens offline retention");
            Fixture same=new Fixture();same.items.add(download);run(store,same,job);
            check(store.load(ACCOUNT,"zh-Hans").get("15").downloaded,"merged download pin reaches real persistent display record");
            Job changed=store.begin(ACCOUNT,"zh-Hans",7,"library",false);
            store.appendPage(changed,new Page(Collections.singletonList(old),"second-page",false));
            Item edited=new Item(old.sourceId,old.catalogId,"us",false,false,"user-edited-title",old.originalArtist,old.originalAlbum);
            store.appendPage(changed,new Page(Collections.singletonList(edited),"",true));
            check(store.item(store.rows(changed).get(0)).preserveOriginal,"source baseline changes during scan withdraw translation permission");
            run(store,same,changed);
            check(!store.load(ACCOUNT,"zh-Hans").get("15").allowsSource(old.sourceId),"ambiguous replay revokes previously trusted display membership");
        }
        File missingRoot=dir();
        try(Store store=new Store(missingRoot,DEFAULT_LIMIT)){
            Job job=store.begin(ACCOUNT,"zh-Hans",8,"downloads",false);
            store.appendPage(job,new Page(Collections.singletonList(item("songs","16",true)),"",true));
            Files.delete(store.rows(job).get(0).toPath());boolean refused=false;
            try{store.current();}catch(InventoryCheckpointException expected){refused=true;}
            check(refused,"missing committed task row cannot cold-restore as zero-item finished");
            Job restarted=store.begin(ACCOUNT,"zh-Hans",9,"downloads",false);
            check(!restarted.ticket.jobId.equals(job.ticket.jobId),"explicit new scan replaces damaged inventory checkpoint");
        }
        for(String damage:Arrays.asList("missing-job","bad-revision","bad-schema","negative-minimum","bad-pointer","truncated-row","changed-row-identity")) {
            File damagedRoot=dir();
            try(Store store=new Store(damagedRoot,DEFAULT_LIMIT)) {
                Job job=store.begin(ACCOUNT,"zh-Hans",8,"downloads",false);Item saved=item("songs","19",true);
                store.activate(job,saved,result(saved,"zh-Hans"),t->true);
                store.appendPage(job,new Page(Collections.singletonList(saved),"",true));
                File jobFile=new File(new File(new File(damagedRoot,"jobs"),job.ticket.jobId),"job.properties");
                if(damage.equals("missing-job"))Files.delete(jobFile.toPath());
                else if(damage.equals("bad-pointer"))Files.write(new File(damagedRoot,"current.properties").toPath(),"id=invalid\n".getBytes("UTF-8"));
                else if(damage.equals("truncated-row"))Files.write(store.rows(job).get(0).toPath(),"schema=".getBytes("UTF-8"));
                else {
                    File target=damage.equals("changed-row-identity")?store.rows(job).get(0):jobFile;
                    Properties p=new Properties();try(InputStream in=new FileInputStream(target)){p.load(in);}
                    p.setProperty(damage.equals("bad-revision")?"revision":damage.equals("bad-schema")?"schema":damage.equals("negative-minimum")?"minimumDiscovered":"sourceId",
                        damage.equals("negative-minimum")?"-1":"damaged");
                    try(OutputStream out=new FileOutputStream(target)){p.store(out,"intentional fixture corruption");}
                }
                boolean rejected=false;try{store.current();}catch(InventoryCheckpointException expected){rejected=true;}
                check(rejected,"invalid durable checkpoint classified as inventory damage: "+damage);
                Job replacement=store.begin(ACCOUNT,"zh-Hans",9,"downloads",false);
                check(!replacement.ticket.jobId.equals(job.ticket.jobId),"explicit repair scan remains possible: "+damage);
                check(store.load(ACCOUNT,"zh-Hans").get("19").downloaded,"checkpoint repair preserves independent pinned display record: "+damage);
            }
        }
        File quotaRoot=dir();long occupied;
        try(Store store=new Store(quotaRoot,DEFAULT_LIMIT)) {
            Job job=store.begin(ACCOUNT,"zh-Hans",8,"downloads",false);Item saved=item("songs","20",true);
            store.activate(job,saved,result(saved,"zh-Hans"),t->true);
            store.appendPage(job,new Page(Collections.singletonList(saved),"",true));occupied=store.bytes();
        }
        try(Store store=new Store(quotaRoot,occupied)) {
            Job job=store.current();job.state="CANCELLED";job.reason="USER";store.save(job);
            check("CANCELLED".equals(store.current().state),"logical data quota cannot prevent a bounded cancellation checkpoint");
            Job restarted=store.begin(ACCOUNT,"zh-Hans",9,"downloads",false);
            check(restarted.ticket.jobId.equals(store.current().ticket.jobId),"fresh job can publish and reclaim obsolete inventory at the data quota");
            check(store.load(ACCOUNT,"zh-Hans").get("20").downloaded,"control reserve never evicts offline metadata");
        }
        try(Store store=new Store(dir(),DEFAULT_LIMIT)) {
            Fixture complete=new Fixture();complete.items.add(item("songs","21",true));
            Job job=store.begin(ACCOUNT,"zh-Hans",9,"downloads",false);run(store,complete,job);
            check("FINISHED".equals(store.current().state),"complete job has consistent durable row count");
            File row=store.rows(job).get(0);Properties p=new Properties();try(InputStream in=new FileInputStream(row)){p.load(in);}
            p.setProperty("state","PENDING");p.remove("lyricsState");try(OutputStream out=new FileOutputStream(row)){p.store(out,"simulate independently rolled-back row");}
            Job restored=store.current();
            check("INVENTORY_CHANGED".equals(restored.state)&&"ROW_CHECKPOINT_INCOMPLETE".equals(restored.reason),"terminal pointer cannot conceal a rolled-back pending row");
        }
        File clearRoot=dir();String otherAccount=digest("other-account");
        try(Store store=new Store(clearRoot,DEFAULT_LIMIT)) {
            Item saved=item("songs","22",true);
            Job selected=store.begin(ACCOUNT,"zh-Hans",1,"downloads",false);store.activate(selected,saved,result(saved,"zh-Hans"),t->true);
            Job otherLanguage=store.begin(ACCOUNT,"ja-JP",2,"downloads",false);store.activate(otherLanguage,saved,result(saved,"ja-JP"),t->true);
            Job foreign=store.begin(otherAccount,"zh-Hans",3,"downloads",false);store.activate(foreign,saved,result(saved,"zh-Hans"),t->true);
            File original=new File(clearRoot,"Apple-original-audio.bin");Files.write(original.toPath(),new byte[]{7,9});
            boolean clearCancelled=false;try{store.clearSelected(selected.ticket,t->false);}catch(IOException expected){clearCancelled=true;}
            check(clearCancelled&&store.load(ACCOUNT,"zh-Hans").size()==1,"cancelled explicit clear cannot delete an active language version");
            check(store.clearSelected(selected.ticket,t->true)==1&&store.load(ACCOUNT,"zh-Hans").isEmpty(),"explicit selected-language clear removes only its generated display record");
            check(store.load(ACCOUNT,"ja-JP").size()==1&&store.load(otherAccount,"zh-Hans").size()==1,"clear preserves other languages and accounts");
            check(Arrays.equals(Files.readAllBytes(original.toPath()),new byte[]{7,9}),"clear cannot traverse to audio or unrelated files");
        }
        try(Store store=new Store(dir(),DEFAULT_LIMIT)){
            Job job=store.begin(ACCOUNT,"en-US",10,"library",false);Item gone=new Item("library:77","17","us",true,false,"original","artist","album");
            store.activate(job,gone,result(gone,"en-US"),t->true);
            Fixture empty=new Fixture();Job partial=store.begin(ACCOUNT,"en-US",11,"downloads",false);run(store,empty,partial);
            check(store.load(ACCOUNT,"en-US").get("17").allowsSource("library:77"),"download-only scan cannot revoke absent full-library membership");
            Job full=store.begin(ACCOUNT,"en-US",12,"library",false);run(store,empty,full);
            check(!store.load(ACCOUNT,"en-US").get("17").allowsSource("library:77"),"completed full-library absence withdraws stale source alias");
            check(store.load(ACCOUNT,"en-US").get("17").downloaded,"revocation retains pinned official catalog data");
        }
        try(Store store=new Store(dir(),DEFAULT_LIMIT)){
            Fixture onlyLyrics=new Fixture();onlyLyrics.items.add(new Item("cloud:l.test","18","us",false,true,"album","artist","","albums"));
            onlyLyrics.auxiliary=null;
            Job job=store.begin(ACCOUNT,"lyrics-only",13,"library",false);run(store,onlyLyrics,job);
            check(job.gaps==0&&job.verified==0&&onlyLyrics.fetches==0,"lyrics-only job does not fail unrequested album metadata");
        }
        StringBuilder longLibrary=new StringBuilder("i.");while(longLibrary.length()<192)longLibrary.append('a');
        check(validScope("selected:library-songs:"+longLibrary),"full supported library ID length survives persisted job validation");
        check(!validResourceId("songs","0")&&!validResourceId("songs","0007")&&!validResourceId("playlists","arbitrary"),"cache and source resource grammar agree");
        check(validScope("selected:library-playlists:p.test")&&validScope("selected:albums:123"),"typed selected scopes accepted");
        check(!validScope("selected:songs:../../auth")&&!validScope("selected:artists:1?l=en-US"),"selected scope cannot become arbitrary request path");
        check(!validResourceId("songs","pl.test")&&!validResourceId("playlists","pl/a"),"strict type-specific ID grammar");
        System.out.println("Content-language typed/lyrics pipeline: "+checks+" assertions passed; synthetic results and real disk only");
    }
}
