package cn.cxits.amenhancer;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import fixture.*;
import com.apple.android.music.model.Song;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Unknown display catalog IDs must acquire real native/official proof, never guess from labels. */
public final class ContentLanguageVisibleLibraryResolutionTests {
    private static int checks;
    private static final long PID=710001;
    private static final String CATALOG="810001",TITLE="Synthetic title",ARTIST="Synthetic artist",ALBUM="Synthetic album";
    private interface Checked {void run()throws Exception;}
    private static void check(boolean ok,String reason){checks++;if(!ok)throw new AssertionError(reason);}
    private static void fails(Class<? extends Throwable> kind,Checked action,String reason)throws Exception {
        try{action.run();throw new AssertionError(reason+" did not fail");}
        catch(Throwable failure){check(kind.isInstance(failure),reason+" wrong failure "+failure.getClass().getName());}
    }
    private static ContentLanguageHostSource fresh()throws Exception {
        ContentLanguageNativeCollectionsTests.reset();NativeVisibleLookup.reset();
        return ContentLanguageNativeCollectionsTests.source(1);
    }
    private static Song song(long pid){return new Song(pid,CATALOG,TITLE,ARTIST,ALBUM,"i.syntheticmetadata",true);}
    private static Item observation(String type,String alias,String title,String artist,String album) {
        return new Item(alias,"","",false,false,title,artist,album,type);
    }
    private static Item observation(){return observation("songs","library:"+PID,TITLE,ARTIST,ALBUM);}
    private static Item resolve(ContentLanguageHostSource source,Item item)throws Exception {
        try {
            Method method=ContentLanguageHostSource.class.getDeclaredMethod("resolveVisibleLibraryItem",Item.class);
            method.setAccessible(true);return (Item)method.invoke(source,item);
        }catch(NoSuchMethodException oldProduction){return source.verifiedVisibleItem(item);}
        catch(InvocationTargetException wrapped){Throwable failure=wrapped.getCause();if(failure instanceof Exception)throw (Exception)failure;throw wrapped;}
    }
    private static void record(Song...rows){NativeVisibleLookup.records.put(PID,Arrays.asList(rows));}
    public static void main(String[] args)throws Exception {
        ContentLanguageHostSource source=fresh();record(song(PID));Item proof=resolve(source,observation());
        check(proof!=null&&CATALOG.equals(proof.catalogId),"missing catalog display alias resolves through exact native PID proof");
        check(proof.sourceId.equals("library:"+PID)&&!proof.preserveOriginal&&proof.downloaded,"native source ownership and downloaded pin survive resolution");
        check(proof.originalTitle.equals(TITLE)&&proof.originalArtist.equals(ARTIST)&&proof.originalAlbum.equals(ALBUM),"all three original fields come from the native source proof");
        check(NativeVisibleLookup.reads==1&&NativeVisibleLookup.lastPid==PID,"resolution uses the exact audited metadata query");
        check(Server.requests==0&&Server.typedRequests==0,"song alias resolution does not guess through catalog search or HTTP");
        Field memo=ContentLanguageHostSource.class.getDeclaredField("visibleNativeProof");memo.setAccessible(true);
        check(((Map<?,?>)memo.get(source)).isEmpty(),"single PID proof cannot claim membership of a complete inventory");
        check(NativeInventory.filterReleases==1&&NativeInventory.referenceReleases==1,"resolved metadata query retains native ownership cleanup");

        source=fresh();NativeInventory.songs.add(song(PID));proof=resolve(source,observation());
        check(proof!=null&&NativeVisibleLookup.reads==0,"complete native inventory alias resolves without an extra PID query");
        proof=resolve(source,observation("songs","cloud:i.syntheticmetadata",TITLE,ARTIST,ALBUM));
        check(proof!=null&&proof.catalogId.equals(CATALOG)&&proof.sourceId.equals("cloud:i.syntheticmetadata"),"cloud alias resolves only when complete native inventory independently proves it");
        for(int field=0;field<3;field++) {
            source=fresh();record(song(PID));
            proof=resolve(source,observation("songs","library:"+PID,field==0?"Edited title":TITLE,field==1?"Edited artist":ARTIST,field==2?"Edited album":ALBUM));
            check(proof==null,"missing catalog never relaxes any original field guard");
            check(Server.requests==0&&Server.typedRequests==0,"unproved original group cannot start metadata replacement");
        }
        source=fresh();record(song(PID+1));check(resolve(source,observation())==null,"returned different PID is rejected");
        source=fresh();record(song(PID),song(PID));check(resolve(source,observation())==null,"ambiguous exact PID response is rejected");
        source=fresh();check(resolve(source,observation())==null,"missing native alias remains unresolved");
        source=fresh();Song missing=song(PID);missing.catalog="";record(missing);
        check(resolve(source,observation())==null,"native proof without a catalog ID cannot invent one");
        source=fresh();record(song(PID));
        for(String bad:new String[]{"library:0","library:+710001","library:0710001","library:9223372036854775808","unknown:710001","cloud:","cloud:a/b"})
            check(resolve(source,observation("songs",bad,TITLE,ARTIST,ALBUM))==null,"non-canonical or unknown source alias rejected");
        check(resolve(source,observation("playlists","library:"+PID,TITLE,ARTIST,ALBUM))==null,"unverified playlist source ABI is not added");
        check(NativeVisibleLookup.reads==0&&NativeInventory.reads==0,"invalid admission never enters native query or full inventory");
        check(resolve(source,new Item("library:"+PID,CATALOG,"",false,false,TITLE,ARTIST,ALBUM))==null,"missing-catalog entry point cannot silently replace an explicit catalog identity");
        source=fresh();Song imported=song(PID);imported.uploaded=true;record(imported);proof=resolve(source,observation());
        check(proof!=null&&proof.preserveOriginal,"imported original remains protected even when catalog relation exists");
        check(source.fetch(proof,"zh-Hans",false).outcome==Outcome.CUSTOM_PRESERVED&&Server.requests==0,"automatic resolution never fetches replacements for imported metadata");

        source=fresh();ContentLanguageNativeCollectionsTests.seed(2);ContentLanguageNativeCollectionsTests.individualLinks();
        proof=resolve(source,observation("albums","library:500","Album","Album Artist",""));
        check(proof!=null&&proof.catalogId.equals("9001")&&!proof.preserveOriginal&&proof.downloaded,"album alias resolves through complete native members and official library association");
        proof=resolve(source,observation("artists","library:600","Album Artist","",""));
        check(proof!=null&&proof.catalogId.equals("8001")&&!proof.preserveOriginal,"artist with no native catalog ID resolves through its official association and all members");
        proof=resolve(source,observation("artists","cloud:r.artist","Album Artist","",""));
        check(proof!=null&&proof.sourceId.equals("cloud:r.artist"),"cloud collection alias keeps its independent official link check");
        check(resolve(source,observation("albums","library:500","Album","Edited credit",""))==null,"collection original artist guard is preserved");
        check(resolve(source,observation("albums","library:600","Album Artist","",""))==null,"native artist PID never resolves as an album");
        check(resolve(source,observation("artists","cloud:r.unproved","Album Artist","",""))==null,"matching collection labels cannot authorize an unknown alias");

        source=fresh();record(song(PID));NativeVisibleLookup.afterSnapshot=()->ContentLanguageRuntime.generation++;
        ContentLanguageHostSource latePolicy=source;fails(CancellationException.class,()->resolve(latePolicy,observation()),"late policy cannot publish newly resolved catalog ID");
        if(NativeVisibleLookup.lastFilter!=null&&!NativeVisibleLookup.lastFilter.released())NativeVisibleLookup.lastFilter.d();
        source=fresh();record(song(PID));NativeVisibleLookup.afterSnapshot=()->com.apple.android.music.storeapi.model.Account.dsid++;
        ContentLanguageHostSource lateAccount=source;fails(ContentLanguageHostSource.AccountChangedException.class,()->resolve(lateAccount,observation()),"late account cannot inherit alias source proof");
        source=fresh();record(song(PID));NativeVisibleLookup.afterSnapshot=()->NativeInventory.downloads++;
        ContentLanguageHostSource revision=source;fails(ContentLanguageHostSource.InventoryChangedException.class,()->resolve(revision,observation()),"fresh native revision probe guards unknown-catalog resolution");
        System.out.println("Content visible library resolution: "+checks+" production source assertions; synthetic metadata only; no device acceptance");
    }
}
