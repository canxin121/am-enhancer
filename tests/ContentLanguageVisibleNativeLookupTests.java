package cn.cxits.amenhancer;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import fixture.NativeInventory;
import fixture.NativeVisibleLookup;
import fixture.Server;
import com.apple.android.music.model.Song;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Production source proof against metadata-only synthetic native rows. */
public final class ContentLanguageVisibleNativeLookupTests {
    private static int checks;
    private static final long PID=710001;
    private static final String CATALOG="810001",TITLE="Synthetic title",ARTIST="Synthetic artist",ALBUM="Synthetic album";
    private interface Checked {void run()throws Exception;}
    private static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    private static void fails(Class<? extends Throwable> type,Checked call,String label)throws Exception {
        try {call.run();throw new AssertionError(label+" did not fail");}
        catch(Throwable failure){check(type.isInstance(failure),label+" wrong failure "+failure.getClass().getName());}
    }
    private static void set(String name,Object value)throws Exception {
        Field field=ContentLanguageHostSource.class.getDeclaredField(name);field.setAccessible(true);field.set(null,value);
    }
    private static Object[] profiles()throws Exception {
        Field field=ContentLanguageHostSource.class.getDeclaredField("PROFILES");field.setAccessible(true);return (Object[])field.get(null);
    }
    private static ContentLanguageHostSource source()throws Exception {
        return new ContentLanguageHostSource(ContentLanguageVisibleNativeLookupTests.class.getClassLoader(),
            "synthetic-metadata-proof-salt",Files.createTempDirectory("ame-native-visible-").toFile());
    }
    private static ContentLanguageHostSource fresh()throws Exception {
        NativeInventory.reset();NativeVisibleLookup.reset();Server.raw.clear();Server.typed.clear();
        Server.requests=Server.typedRequests=0;ContentLanguageRuntime.current=true;ContentLanguageRuntime.generation++;
        com.apple.android.music.storeapi.model.Account.dsid=101;com.apple.android.music.storeapi.model.Account.sf="us";
        set("profile",profiles()[1]);set("api",new u8.E());set("accountHooksReady",true);return source();
    }
    private static Song song(long persistent,String catalog){return new Song(persistent,catalog,TITLE,ARTIST,ALBUM,"i.syntheticmetadata",true);}
    private static Item observed(String alias,String catalog,String title,String artist,String album) {
        return new Item(alias,catalog,"us",false,false,title,artist,album);
    }
    private static Item observed(){return observed("library:"+PID,CATALOG,TITLE,ARTIST,ALBUM);}
    private static void record(Song... rows){NativeVisibleLookup.records.put(PID,Arrays.asList(rows));}
    private static void nativeOnly(ContentLanguageHostSource source)throws Exception {
        Field field=ContentLanguageHostSource.class.getDeclaredField("visibleNativeProof");field.setAccessible(true);
        Map<?,?> inventory=(Map<?,?>)field.get(source);
        check(inventory.isEmpty(),"single metadata record never pretends to be a complete inventory member");
    }
    private static void protectedSource(Song row,String label)throws Exception {
        ContentLanguageHostSource source=fresh();record(row);Item proof=source.verifiedVisibleItem(observed());
        check(proof!=null&&proof.preserveOriginal,label+" keeps original-source protection");
        check(source.fetch(proof,"zh-Hans",false).outcome==Outcome.CUSTOM_PRESERVED,label+" never fetches official replacements");
        check(Server.requests==0&&Server.typedRequests==0,label+" issues no catalog request");nativeOnly(source);
    }
    public static void main(String[]args)throws Exception {
        ContentLanguageHostSource source=fresh();record(song(PID,CATALOG));
        Item proof=source.verifiedVisibleItem(observed());
        check(proof!=null,"metadata-only native PID is re-read after the complete library scan misses its alias");
        check(!proof.preserveOriginal&&proof.downloaded,"raw native subscription proof and download state survive");
        check(proof.sourceId.equals(observed().sourceId)&&proof.catalogId.equals(CATALOG)
            &&proof.originalTitle.equals(TITLE)&&proof.originalArtist.equals(ARTIST)&&proof.originalAlbum.equals(ALBUM),
            "returned proof keeps the exact PID, catalog and original field group");
        check(NativeVisibleLookup.reads==1&&NativeVisibleLookup.lastPid==PID,"one exact PID metadata query is performed");
        check(NativeInventory.operations.contains("songs:0:100:false")&&NativeInventory.operations.contains("songs:0:100:true"),
            "supplement follows both complete native inventories");
        check(NativeInventory.filterCreates==1&&NativeInventory.filterReleases==1&&NativeInventory.referenceReleases==1,
            "successful copy releases its filter and temporary native reference");
        nativeOnly(source);
        check(Server.requests==0&&Server.typedRequests==0,"native proof is a read with no official HTTP request");

        source=fresh();Song negative=song(-PID,CATALOG);NativeVisibleLookup.records.put(-PID,Collections.singletonList(negative));
        proof=source.verifiedVisibleItem(observed("library:"+(-PID),CATALOG,TITLE,ARTIST,ALBUM));
        check(proof!=null&&!proof.preserveOriginal&&NativeVisibleLookup.lastPid==-PID,"signed native PID is preserved without catalog-ID reinterpretation");

        source=fresh();NativeInventory.songs.add(song(PID,CATALOG));proof=source.verifiedVisibleItem(observed());
        check(proof!=null&&NativeVisibleLookup.reads==0,"existing complete native proof needs no supplemental metadata query");
        source=fresh();
        for(String alias:new String[]{"library:0","library:+710001","library:0710001","library:invalid","library:9223372036854775808","cloud:i.syntheticmetadata","unknown:synthetic"})
            check(source.verifiedVisibleItem(observed(alias,CATALOG,TITLE,ARTIST,ALBUM))==null,"non-canonical or non-native alias remains unauthorized");
        check(NativeVisibleLookup.reads==0,"invalid aliases do not enter native code");

        source=fresh();record(song(PID+1,CATALOG));check(source.verifiedVisibleItem(observed())==null,"wrong returned PID is rejected");nativeOnly(source);
        source=fresh();record(song(PID,"810002"));check(source.verifiedVisibleItem(observed())==null,"same PID with different catalog edition is rejected");nativeOnly(source);
        for(int field=0;field<3;field++) {
            source=fresh();record(song(PID,CATALOG));
            Item changed=observed("library:"+PID,CATALOG,field==0?"Edited title":TITLE,field==1?"Edited artist":ARTIST,field==2?"Edited album":ALBUM);
            check(source.verifiedVisibleItem(changed)==null,"each original field remains independently protected by the whole-group guard");nativeOnly(source);
        }
        source=fresh();record(song(PID,CATALOG));check(source.verifiedVisibleItem(observed("library:"+PID,CATALOG,"",ARTIST,ALBUM))==null,
            "empty original title never supplies source proof");
        source=fresh();check(source.verifiedVisibleItem(observed())==null,"absent exact PID remains unauthorized");
        source=fresh();record(song(PID,CATALOG),song(PID,CATALOG));check(source.verifiedVisibleItem(observed())==null,"multiple returned rows are rejected even when identical");
        source=fresh();Song video=song(PID,CATALOG);video.contentType=2;record(video);
        check(source.verifiedVisibleItem(observed())==null,"a non-song native model is not treated as a song source");

        Song uploaded=song(PID,CATALOG);uploaded.uploaded=true;protectedSource(uploaded,"artist-uploaded item");
        Song custom=song(PID,CATALOG);custom.custom=true;protectedSource(custom,"custom lyrics item");
        Song unknown=song(PID,CATALOG);unknown.endpoint=0;protectedSource(unknown,"unknown original endpoint");
        Song mismatched=song(PID,CATALOG);mismatched.rawCatalog=810002;protectedSource(mismatched,"raw subscription catalog mismatch");

        source=fresh();record(song(PID,CATALOG));NativeVisibleLookup.beforeSnapshot=()->NativeInventory.cloud++;
        ContentLanguageHostSource before=source;
        fails(ContentLanguageHostSource.InventoryChangedException.class,()->before.verifiedVisibleItem(observed()),"new metadata revision invalidates old inventory trust");
        check(NativeInventory.filterReleases==1,"revision rejection releases completed filter");
        source=fresh();record(song(PID,CATALOG));NativeVisibleLookup.afterSnapshot=()->NativeInventory.downloads++;
        ContentLanguageHostSource detached=source;
        fails(ContentLanguageHostSource.InventoryChangedException.class,()->detached.verifiedVisibleItem(observed()),"fresh probe catches a mutation after the query snapshot");
        source=fresh();record(song(PID,CATALOG));NativeVisibleLookup.afterSnapshot=()->ContentLanguageRuntime.generation++;
        ContentLanguageHostSource policy=source;
        fails(CancellationException.class,()->policy.verifiedVisibleItem(observed()),"late old-policy lookup is discarded");
        // This synthetic query completed synchronously before policy rejection.
        // Run its delayed owner cleanup so a later fixture reset cannot race GC.
        if(!NativeVisibleLookup.lastFilter.released())NativeVisibleLookup.lastFilter.d();
        source=fresh();record(song(PID,CATALOG));NativeVisibleLookup.afterSnapshot=()->com.apple.android.music.storeapi.model.Account.dsid++;
        ContentLanguageHostSource account=source;
        fails(ContentLanguageHostSource.AccountChangedException.class,()->account.verifiedVisibleItem(observed()),"changed account cannot inherit native proof");

        source=fresh();set("profile",profiles()[0]);
        check(source.verifiedVisibleItem(observed())==null&&NativeVisibleLookup.reads==0,"unaudited host profile cannot enter the new native ABI");
        source=fresh();NativeVisibleLookup.returnNull=true;ContentLanguageHostSource empty=source;
        fails(java.io.IOException.class,()->empty.verifiedVisibleItem(observed()),"null native response is not an empty proof");
        check(NativeInventory.filterReleases==1,"null completed response releases filter");

        source=fresh();record(song(PID,CATALOG));NativeVisibleLookup.deferNext=true;NativeInventory.subscribed=new CountDownLatch(1);
        ContentLanguageHostSource pending=source;AtomicReference<Throwable> failure=new AtomicReference<>();AtomicReference<Item> lateProof=new AtomicReference<>();
        Thread worker=new Thread(()->{try{lateProof.set(pending.verifiedVisibleItem(observed()));}catch(Throwable error){failure.set(error);}});
        worker.start();check(NativeInventory.subscribed.await(2,TimeUnit.SECONDS),"metadata query actually reaches asynchronous native boundary");
        int releases=NativeInventory.resultReleases;ContentLanguageRuntime.current=false;worker.join(2000);
        check(!worker.isAlive()&&failure.get() instanceof CancellationException&&lateProof.get()==null,"cancelled lookup cannot publish proof");
        check(NativeInventory.filterReleases==0&&!NativeVisibleLookup.lastFilter.released(),"in-flight native filter is not freed when wait is cancelled");
        check(NativeInventory.resultReleases==releases,"pending result is not released before it is delivered");
        NativeInventory.lateSuccess.run();
        check(NativeInventory.resultReleases==releases+1,"late native result is released by the expired callback");
        // Synthetic stand-in for the owning native task's eventual filter finalizer.
        NativeVisibleLookup.lastFilter.d();ContentLanguageRuntime.current=true;
        check(Server.requests==0&&Server.typedRequests==0,"cancellation does not fall back to catalog requests");
        System.out.println("Content visible native lookup: "+checks+" production assertions; synthetic read-only ABI; no device acceptance");
    }
}
