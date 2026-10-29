package cn.cxits.amenhancer;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;
/** Production Runner/Store regression; synthetic source, not host acceptance. */
public final class ContentLanguageFailureIsolationTests {
    static final String ACCOUNT=ContentLanguageCache.digest("isolation-fixture-account");
    static int checks;
    static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    static Item item(int id){return new Item("library:"+id,String.valueOf(id),"us",id==1,false,"original-"+id,"artist","album");}
    static Result value(Item i,String l){return new Result(Outcome.VERIFIED,i.catalogId,"us",l,l,"target","artist-target","album-target","fixture-official");}
    static class Fixture implements Source {
        int reads,lyrics;boolean failMetadata,failLyrics,failLyricsIo,invalidIdentity,offline,denied,interrupted,space;
        public String accountNamespace(){return ACCOUNT;}
        public Page scan(String scope,String cursor,int limit){return new Page(Arrays.asList(item(1),item(2),item(3)),"",true);}
        public Result fetch(Item i,String l,boolean force)throws Exception{
            reads++;if(offline)return Result.unavailable(i,l,Outcome.WAITING_NETWORK);
            if(denied)return Result.unavailable(i,l,Outcome.AUTH_REQUIRED);
            if(reads==1&&interrupted)throw new InterruptedException("fixture-stop");
            if(reads==1&&space)throw new SpaceException();
            if(reads==1&&failMetadata)throw new IllegalStateException("fixture-adapter-failure");
            if(reads==1&&invalidIdentity)return new Result(Outcome.VERIFIED,"999","us",l,l,"wrong","wrong","wrong","fixture");
            return value(i,l);
        }
        public Outcome afterItem(Item i,Result r,boolean force)throws Exception{
            lyrics++;if(lyrics==1&&failLyrics)throw new IllegalStateException("fixture-lyrics-failure");
            if(lyrics==1&&failLyricsIo)throw new IOException("fixture-network-acquisition-failure");return Outcome.VERIFIED;
        }
    }
    static void run(Store s,Fixture f,Job j)throws Exception{new Runner(s,f,t->true,e->{}).run(j);}
    public static void main(String[]args)throws Exception{
        for(String fault:Arrays.asList("metadata","lyrics","lyrics-io","identity")){
            Fixture f=new Fixture();f.failMetadata=fault.equals("metadata");f.failLyrics=fault.equals("lyrics");f.failLyricsIo=fault.equals("lyrics-io");f.invalidIdentity=fault.equals("identity");
            try(Store s=new Store(Files.createTempDirectory("am-isolation-").toFile(),DEFAULT_LIMIT)){
                Job j=s.begin(ACCOUNT,"zh-Hans",1,"downloads",false);run(s,f,j);
                check(f.reads==3,fault+": subsequent metadata requested");
                check(f.lyrics==3,fault+": independent lyrics continue");
                check(j.processed==3&&j.state.equals("FINISHED_WITH_GAPS"),fault+": partial completion not false success");
                check(s.load(ACCOUNT,"zh-Hans").size()==(fault.startsWith("lyrics")?3:2),fault+": no invalid activation or rollback of good names");
                Job restored=s.current();check(restored.processed==3&&restored.state.equals("FINISHED_WITH_GAPS"),fault+": outcomes survive restart");
                int reads=f.reads,lyrics=f.lyrics;f.failMetadata=f.failLyrics=f.failLyricsIo=f.invalidIdentity=false;
                s.resetFailures(restored);run(s,f,restored);
                check(f.reads-reads==(fault.startsWith("lyrics")?0:1),fault+": retry reuses committed names");
                check(f.lyrics-lyrics==1,fault+": only failed row retried");
                check(restored.verified==3&&restored.lyricAvailable==3&&restored.state.equals("FINISHED"),fault+": retry completes");
            }
        }
        for(String stop:Arrays.asList("offline","auth","interrupt","space")){
            Fixture f=new Fixture();f.offline=stop.equals("offline");f.denied=stop.equals("auth");f.interrupted=stop.equals("interrupt");f.space=stop.equals("space");
            try(Store s=new Store(Files.createTempDirectory("am-stop-").toFile(),DEFAULT_LIMIT)){
                Job j=s.begin(ACCOUNT,"zh-Hans",1,"downloads",false);boolean stopped=false;
                try{run(s,f,j);}catch(InterruptedException|SpaceException expected){stopped=true;}
                check(f.reads==1&&j.processed==0,stop+": actual global stop prevents request storm");
                check(s.rowState(s.rows(j).get(0)).equals("PENDING"),stop+": interrupted row remains resumable");
                check(stop.equals("offline")?j.state.equals("WAITING_NETWORK"):stop.equals("auth")?j.state.equals("AUTH_REQUIRED"):stopped,stop+": boundary not swallowed");
            }
        }
        storageTypes();
        System.out.println("Content failure isolation: "+checks+" production Runner/Store assertions; no device acceptance implied");
    }
    static final String LYRIC_SELECTION=ContentLanguageCache.digest("fixture-lyric-policy");
    static ContentLanguageLyricsCache.Record lyric(Item item){
        return new ContentLanguageLyricsCache.Record(ACCOUNT,LYRIC_SELECTION,item,"us","<tt><body/></tt>","","fixture-lyrics",
            "zh-Hans","","","","AVAILABLE","NOT_REQUESTED","NOT_REQUESTED");
    }
    static File blockNamespace(File root)throws IOException{
        File account=new File(root,ACCOUNT);Files.createDirectories(account.toPath());
        File blocker=new File(account,LYRIC_SELECTION);Files.write(blocker.toPath(),new byte[]{1});return blocker;
    }
    interface IoAction{void run()throws Exception;}
    static Exception fails(Class<?> kind,IoAction action,String message)throws Exception{
        try{action.run();throw new AssertionError(message+": unexpectedly succeeded");}
        catch(Exception failure){check(kind.isInstance(failure),message+": retains fatal type");return failure;}
    }
    static void storageTypes()throws Exception{
        File root=Files.createTempDirectory("am-lyric-storage-type-").toFile();
        try(ContentLanguageLyricsCache.Store lyrics=new ContentLanguageLyricsCache.Store(root,ContentLanguageLyricsCache.DEFAULT_LIMIT)){
            File blocker=blockNamespace(root);
            Exception failure=fails(ContentLanguageLyricsCache.StorageException.class,()->lyrics.commit(lyric(item(1)),()->true),"actual unwritable namespace");
            check(failure.getCause() instanceof IOException,"typed storage failure preserves its filesystem cause");
            fails(ContentLanguageLyricsCache.StorageException.class,()->lyrics.index(ACCOUNT,LYRIC_SELECTION,()->true),"actual invalid index directory");
            check(blocker.delete(),"repair only fixture namespace blocker");
            ContentLanguageLyricsCache.Record committed=lyrics.commit(lyric(item(1)),()->true);
            fails(ContentLanguageLyricsCache.CancelledException.class,()->lyrics.read(new ContentLanguageLyricsCache.Reference(committed),()->false),"read cancellation is not storage or item failure");
            File persisted=new File(new File(new File(root,ACCOUNT),LYRIC_SELECTION),committed.key()+".lyrics");
            check(persisted.delete(),"remove only fixture document to model failed persistent read");
            fails(ContentLanguageLyricsCache.StorageException.class,()->lyrics.read(new ContentLanguageLyricsCache.Reference(committed),()->true),"actual missing persistent document");
        }
        try(ContentLanguageLyricsCache.Store lyrics=new ContentLanguageLyricsCache.Store(Files.createTempDirectory("am-lyric-quota-type-").toFile(),1)){
            fails(ContentLanguageLyricsCache.SpaceException.class,()->lyrics.commit(lyric(item(1)),()->true),"quota remains a distinct space failure");
        }
    }
    /** Called by the actual Runtime fixture: no duplicate of its classification logic. */
    public static void runtimeBoundary(Class<?> runtime)throws Exception{
        int before=checks;
        java.lang.reflect.Method factory=runtime.getDeclaredMethod("networkSource",Job.class,long.class);factory.setAccessible(true);
        for(String stop:Arrays.asList("storage","cancel","space")){
            File lyricRoot=Files.createTempDirectory("am-lyric-stop-").toFile();
            java.util.concurrent.atomic.AtomicReference<ContentLanguageLyricsCache.Store> lyricDisk=new java.util.concurrent.atomic.AtomicReference<>(
                new ContentLanguageLyricsCache.Store(lyricRoot,stop.equals("space")?1:ContentLanguageLyricsCache.DEFAULT_LIMIT));
            java.util.concurrent.atomic.AtomicBoolean current=new java.util.concurrent.atomic.AtomicBoolean(!stop.equals("cancel"));
            File blocker=stop.equals("storage")?blockNamespace(lyricRoot):null;
            try(Store metadata=new Store(Files.createTempDirectory("am-runtime-isolation-").toFile(),DEFAULT_LIMIT)){
                Job job=metadata.begin(ACCOUNT,"zh-Hans",1,"downloads",false);
                Source policy=(Source)factory.invoke(null,job,0L);
                Fixture source=new Fixture(){
                    public Outcome afterItem(Item i,Result result,boolean force)throws Exception{
                        this.lyrics++;lyricDisk.get().commit(lyric(i),current::get);return Outcome.VERIFIED;
                    }
                    public Outcome itemFailure(Item i,String stage,Exception failure)throws Exception{
                        return policy.itemFailure(i,stage,failure);
                    }
                };
                Class<?> kind=stop.equals("storage")?ContentLanguageLyricsCache.StorageException.class
                    :stop.equals("cancel")?ContentLanguageLyricsCache.CancelledException.class:ContentLanguageLyricsCache.SpaceException.class;
                fails(kind,()->run(metadata,source,job),stop+": actual Runtime classifier stops actual Runner");
                check(source.reads==1&&source.lyrics==1&&job.processed==0,stop+": no later resource requested or current row counted");
                check(metadata.rowState(metadata.rows(job).get(0)).equals("PENDING"),stop+": failed storage/cancel keeps checkpoint resumable");
                check(metadata.load(ACCOUNT,"zh-Hans").size()==1,stop+": already committed metadata remains active");
                Job restored=metadata.current();check(restored.processed==0,stop+": persistent checkpoint does not mark a fatal error as processed");
                if(blocker!=null)check(blocker.delete(),"repair only fixture storage blocker");
                current.set(true);
                if(stop.equals("space")){lyricDisk.get().close();lyricDisk.set(new ContentLanguageLyricsCache.Store(lyricRoot,ContentLanguageLyricsCache.DEFAULT_LIMIT));}
                int reads=source.reads;run(metadata,source,restored);
                check(source.reads-reads==2,stop+": resume reuses the first committed metadata group");
                check(restored.processed==3&&restored.state.equals("FINISHED"),stop+": resume completes pending rows after repair");
                check(lyricDisk.get().index(ACCOUNT,LYRIC_SELECTION,()->true).size()==3,stop+": recovered lyrics are actually persistent");
                check(policy.itemFailure(item(1),"LYRICS",new IOException("fixture-network"))==Outcome.FAILED,"untyped acquisition IO is not mislabeled storage");
                check(policy.itemFailure(item(1),"LYRICS",new IllegalStateException("fixture-parser"))==Outcome.FAILED,"parser failure remains isolated to its resource");
            }finally{lyricDisk.get().close();}
        }
        System.out.println("Content failure isolation: "+(checks-before)+" actual Runtime classifier/Runner/lyric Store stop-resume assertions");
    }

}
