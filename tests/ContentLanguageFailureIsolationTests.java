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
        int reads,lyrics;boolean failMetadata,failLyrics,invalidIdentity,offline,denied,interrupted,space;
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
        public Outcome afterItem(Item i,Result r,boolean force){lyrics++;if(lyrics==1&&failLyrics)throw new IllegalStateException("fixture-lyrics-failure");return Outcome.VERIFIED;}
    }
    static void run(Store s,Fixture f,Job j)throws Exception{new Runner(s,f,t->true,e->{}).run(j);}
    public static void main(String[]args)throws Exception{
        for(String fault:Arrays.asList("metadata","lyrics","identity")){
            Fixture f=new Fixture();f.failMetadata=fault.equals("metadata");f.failLyrics=fault.equals("lyrics");f.invalidIdentity=fault.equals("identity");
            try(Store s=new Store(Files.createTempDirectory("am-isolation-").toFile(),DEFAULT_LIMIT)){
                Job j=s.begin(ACCOUNT,"zh-Hans",1,"downloads",false);run(s,f,j);
                check(f.reads==3,fault+": subsequent metadata requested");
                check(f.lyrics==3,fault+": independent lyrics continue");
                check(j.processed==3&&j.state.equals("FINISHED_WITH_GAPS"),fault+": partial completion not false success");
                check(s.load(ACCOUNT,"zh-Hans").size()==(fault.equals("lyrics")?3:2),fault+": no invalid activation or rollback of good names");
                Job restored=s.current();check(restored.processed==3&&restored.state.equals("FINISHED_WITH_GAPS"),fault+": outcomes survive restart");
                int reads=f.reads,lyrics=f.lyrics;f.failMetadata=f.failLyrics=f.invalidIdentity=false;
                s.resetFailures(restored);run(s,f,restored);
                check(f.reads-reads==(fault.equals("lyrics")?0:1),fault+": retry reuses committed names");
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
        System.out.println("Content failure isolation: "+checks+" production Runner/Store assertions; no device acceptance implied");
    }
}
