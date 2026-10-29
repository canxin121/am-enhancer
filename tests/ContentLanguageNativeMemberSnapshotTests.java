package cn.cxits.amenhancer;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import com.apple.android.music.model.Song;
import fixture.NativeInventory;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Production HostSource against synthetic complete native member results. */
public final class ContentLanguageNativeMemberSnapshotTests {
    private static int checks;
    private static final int MEMBERS=124, SNAPSHOT_LIMIT=100001;
    private static void check(boolean value,String label) {
        checks++;
        if(!value)throw new AssertionError(label);
    }
    private static void equal(Object expected,Object actual,String label) {
        check(Objects.equals(expected,actual),label+" expected="+expected+" actual="+actual);
    }
    private static ContentLanguageHostSource fresh() throws Exception {return fresh(MEMBERS,true);}
    private static ContentLanguageHostSource fresh(int count,boolean fullResult) throws Exception {
        ContentLanguageNativeCollectionsTests.reset();
        ContentLanguageNativeCollectionsTests.seed(count);
        ContentLanguageNativeCollectionsTests.individualLinks();
        NativeInventory.fullMemberResults=fullResult;
        return ContentLanguageNativeCollectionsTests.source(1);
    }
    private static List<Item> drain(ContentLanguageHostSource source) throws Exception {
        return ContentLanguageNativeCollectionsTests.drain(source,"downloads",100);
    }
    private static Item find(List<Item> items,String type,String source) {
        return ContentLanguageNativeCollectionsTests.find(items,type,source);
    }
    private static Object field(Object owner,String name) throws Exception {
        Field member=ContentLanguageHostSource.class.getDeclaredField(name);
        member.setAccessible(true);return member.get(owner);
    }
    private static void noCollectionPublication(ContentLanguageHostSource source) throws Exception {
        check(((Map<?,?>)field(source,"collectionAudits")).isEmpty(),
            "failed first collection leaves no completed member proof");
        for(Object value:((Map<?,?>)field(source,"visibleNativeProof")).values()) {
            Item item=(Item)value;
            check(!item.resourceType.equals("albums")&&!item.resourceType.equals("artists"),
                "failed member snapshot grants no collection source alias");
        }
    }
    private static void released() {
        equal(NativeInventory.filterCreates,NativeInventory.filterReleases,
            "completed native operations release all owned filters exactly once");
        equal(0,NativeInventory.resultReleaseAfterFilter,
            "native result is released before its query filter");
        equal(0,NativeInventory.borrowedModelReads,
            "collection DTO does not escape its owning live result");
    }
    private static void complete124() throws Exception {
        ContentLanguageHostSource source=fresh();
        int[] seen=new int[MEMBERS];
        NativeInventory.onMemberItem=index->{
            if(index<0||index>=MEMBERS)throw new AssertionError("out-of-snapshot native index");
            seen[index]++;
        };
        List<Item> items=drain(source);
        for(String type:new String[]{"albums","artists"}) {
            Item nativeItem=find(items,type,type.equals("albums")?"library:500":"library:600");
            Item cloudItem=find(items,type,type.equals("albums")?"cloud:l.album":"cloud:r.artist");
            check(!nativeItem.preserveOriginal&&!cloudItem.preserveOriginal,
                "all 124 official members qualify both collection aliases: "+type);
            check(nativeItem.downloaded&&cloudItem.downloaded,
                "verified download intersection is preserved: "+type);
        }
        for(int index=0;index<MEMBERS;index++)check(seen[index]>0,
            "complete native result includes member at index "+index);
        check(NativeInventory.memberReads>0,"member API was actually invoked");
        for(String operation:NativeInventory.operations) {
            if(operation.startsWith("album-members:")||operation.startsWith("artist-members:"))
                check(operation.endsWith(":0:"+SNAPSHOT_LIMIT+":false"),
                    "complete member result uses one bounded zero-offset request, not JNI continuation: "+operation);
        }
        equal(5,items.size(),"one downloaded song and two verified collection alias pairs");
        released();
    }
    private static void exactPageAndHonoredWindow() throws Exception {
        for(int count:new int[]{100,MEMBERS})for(boolean fullResult:new boolean[]{true,false}) {
            ContentLanguageHostSource source=fresh(count,fullResult);
            boolean[] seen=new boolean[count];
            NativeInventory.onMemberItem=index->{
                if(index<0||index>=count)throw new AssertionError("unexpected JNI continuation");
                seen[index]=true;
            };
            List<Item> items=drain(source);
            check(!find(items,"albums","library:500").preserveOriginal,
                "complete result qualifies when exact 100 or when the host honors the requested range");
            check(!find(items,"artists","library:600").preserveOriginal,
                "artist result qualifies for both native range behaviors");
            for(int index=0;index<count;index++)check(seen[index],"local snapshot includes member "+index);
            for(String operation:NativeInventory.operations) {
                if(operation.startsWith("album-members:")||operation.startsWith("artist-members:"))
                    check(operation.endsWith(":0:"+SNAPSHOT_LIMIT+":false"),
                        "exact page boundary never becomes a native continuation request");
            }
            released();
        }
    }
    private static void protectedLastMember() throws Exception {
        for(boolean custom:new boolean[]{false,true}) {
            ContentLanguageHostSource source=fresh();
            Song tail=NativeInventory.songs.get(MEMBERS-1);
            if(custom)tail.custom=true;else tail.endpoint=2;
            List<Item> items=drain(source);
            for(String type:new String[]{"albums","artists"}) {
                check(find(items,type,type.equals("albums")?"library:500":"library:600").preserveOriginal,
                    "protected member beyond first 100 protects native collection: "+type+" custom="+custom);
                check(find(items,type,type.equals("albums")?"cloud:l.album":"cloud:r.artist").preserveOriginal,
                    "protected tail member cannot authorize cloud alias: "+type+" custom="+custom);
            }
            equal("Song 123",tail.title,"member proof never rewrites imported/custom title");
            equal("Performer",tail.artist,"member proof never rewrites performer");
            released();
        }
    }
    private static void onlyLastMemberDownloaded() throws Exception {
        ContentLanguageHostSource source=fresh();
        for(Song song:NativeInventory.songs) {
            song.downloadIndexed=false;song.downloaded=false;
        }
        Song tail=NativeInventory.songs.get(MEMBERS-1);
        tail.downloadIndexed=true;tail.downloaded=true;
        NativeInventory.albums.get(0).downloaded=false;
        NativeInventory.artists.get(0).downloaded=false;
        List<Item> items=drain(source);
        check(find(items,"songs","library:223").downloaded,"actual download index includes the last member");
        for(String type:new String[]{"albums","artists"}) {
            Item item=find(items,type,type.equals("albums")?"library:500":"library:600");
            check(item.downloaded&&!item.preserveOriginal,
                "download intersection after index 100 pins complete collection: "+type);
        }
        equal(5,items.size(),"partial downloads still include both collection aliases");
        released();
    }
    private static void duplicateLastMember() throws Exception {
        ContentLanguageHostSource source=fresh();
        List<Song> duplicates=new ArrayList<>(NativeInventory.albumMembers.get(500L));
        duplicates.set(MEMBERS-1,duplicates.get(0));
        NativeInventory.albumMembers.put(500L,duplicates);
        ContentLanguageNativeCollectionsTests.fails(ContentLanguageHostSource.InventoryChangedException.class,
            ()->drain(source),"duplicate PID across local chunks cannot establish complete membership");
        noCollectionPublication(source);released();
    }
    private static void policyChangeWithinSecondChunk() throws Exception {
        ContentLanguageHostSource source=fresh();
        NativeInventory.onMemberItem=index->{if(index==100)ContentLanguageRuntime.generation++;};
        ContentLanguageNativeCollectionsTests.fails(CancellationException.class,
            ()->drain(source),"policy change during a native member snapshot cancels publication");
        noCollectionPublication(source);released();
    }
    private static void libraryRevisionChangesWhileSnapshotStaysOld() throws Exception {
        ContentLanguageHostSource source=fresh();
        // Results.l/k retain their captured revision. Only a fresh native read
        // can detect a library change while this old snapshot remains readable.
        NativeInventory.onMemberItem=index->{if(index==MEMBERS-1)NativeInventory.cloud++;};
        ContentLanguageNativeCollectionsTests.fails(ContentLanguageHostSource.InventoryChangedException.class,
            ()->drain(source),"fresh collection validation rejects revision change hidden by a stable snapshot");
        noCollectionPublication(source);released();
    }
    private static void invalidatedWithinSecondChunk() throws Exception {
        ContentLanguageHostSource source=fresh();
        NativeInventory.onMemberItem=index->{if(index==100)NativeInventory.invalidMemberResult=true;};
        ContentLanguageNativeCollectionsTests.fails(ContentLanguageHostSource.InventoryChangedException.class,
            ()->drain(source),"native result invalidation after the first chunk remains a hard stop");
        noCollectionPublication(source);released();
    }
    public static void main(String[] args) throws Exception {
        complete124();exactPageAndHonoredWindow();protectedLastMember();onlyLastMemberDownloaded();duplicateLastMember();
        policyChangeWithinSecondChunk();libraryRevisionChangesWhileSnapshotStaysOld();invalidatedWithinSecondChunk();
        System.out.println(checks+" complete-member snapshot assertions passed; native ABI and device acceptance remain separate");
    }
}
