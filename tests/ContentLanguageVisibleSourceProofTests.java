package cn.cxits.amenhancer;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import fixture.NativeInventory;
import fixture.Server;
import com.apple.android.music.model.Song;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Real source verification and privacy logger against synthetic native inventory only. */
public final class ContentLanguageVisibleSourceProofTests {
    private static int checks;
    private static final String TITLE="Synthetic private title",ARTIST="Synthetic private artist",ALBUM="Synthetic private album";
    private static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    private static void set(String name,Object value)throws Exception {
        Field field=ContentLanguageHostSource.class.getDeclaredField(name);field.setAccessible(true);field.set(null,value);
    }
    private static Item item(String alias,String catalog,String title,String artist,String album) {
        return new Item(alias,catalog,"us",false,false,title,artist,album);
    }
    private static Map<String,String> fields(String detail) {
        Map<String,String> values=new HashMap<>();
        for(String part:detail.split(" ")) {
            int equals=part.indexOf('=');if(equals>0)values.put(part.substring(0,equals),part.substring(equals+1));
        }
        return values;
    }
    private static void rejected(ContentLanguageHostSource source,Item item,String reason,String alias,
            boolean identity,int mask)throws Exception {
        check(source.verifiedVisibleItem(item)==null,"unsafe visible source remains rejected: "+reason);
        String detail=HostRuntime.visibleSourceEvents.poll(2,TimeUnit.SECONDS);
        check(detail!=null,"visible source rejection identifies "+reason);
        Map<String,String> fields=fields(detail);
        check(reason.equals(fields.get("reason")),"exact refusal reason retained");
        check(alias.equals(fields.get("source")),"fixed alias class retained without native/cloud ID");
        check(Boolean.toString(identity).equals(fields.get("identity_match")),"catalog identity result retained");
        check(Integer.toString(mask).equals(fields.get("baseline_mask")),"full-group matching fields reported without labels");
        check(ContentLanguageTrace.ref("resource","songs:"+item.catalogId).equals(fields.get("resource")),
            "resource correlation uses the same existing HMAC");
        check(!detail.contains(item.sourceId)&&!detail.contains(TITLE)&&!detail.contains(ARTIST)&&!detail.contains(ALBUM),
            "diagnostic never includes original aliases or private field values");
    }
    public static void main(String[]args)throws Exception {
        NativeInventory.reset();Server.raw.clear();Server.typed.clear();Server.requests=Server.typedRequests=0;
        ContentLanguageRuntime.current=true;ContentLanguageRuntime.generation++;
        com.apple.android.music.storeapi.model.Account.dsid=101;
        com.apple.android.music.storeapi.model.Account.sf="us";
        Field profiles=ContentLanguageHostSource.class.getDeclaredField("PROFILES");profiles.setAccessible(true);
        set("profile",((Object[])profiles.get(null))[1]);set("api",new u8.E());set("accountHooksReady",true);
        Song original=new Song(700001,"800001",TITLE,ARTIST,ALBUM,"i.syntheticone",true);
        Song protectedSong=new Song(700002,"800002",TITLE,ARTIST,ALBUM,"i.synthetictwo",false);
        protectedSong.uploaded=true;
        NativeInventory.songs.add(original);NativeInventory.songs.add(protectedSong);
        ContentLanguageHostSource source=new ContentLanguageHostSource(
            ContentLanguageVisibleSourceProofTests.class.getClassLoader(),"synthetic-visible-source-salt",
            Files.createTempDirectory("ame-visible-source-").toFile());

        rejected(source,item("library:900001","800001",TITLE,ARTIST,ALBUM),
            "NATIVE_ALIAS_UNAVAILABLE","native_library",false,-1);
        check(NativeInventory.operations.contains("songs:0:100:false")
            &&NativeInventory.operations.contains("songs:0:100:true"),
            "missing alias is reported after complete native library and download scans");
        rejected(source,item("library:700001","800099",TITLE,ARTIST,ALBUM),
            "CATALOG_ID_MISMATCH","native_library",false,7);
        rejected(source,item("library:700001","800001","Other synthetic title",ARTIST,ALBUM),
            "ORIGINAL_GROUP_MISMATCH","native_library",true,6);
        rejected(source,item("library:700001","800001",TITLE,"Other synthetic artist",ALBUM),
            "ORIGINAL_GROUP_MISMATCH","native_library",true,5);
        rejected(source,item("library:700001","800001",TITLE,ARTIST,"Other synthetic album"),
            "ORIGINAL_GROUP_MISMATCH","native_library",true,3);
        rejected(source,item("library:700001","800001","","",""),
            "ORIGINAL_GROUP_MISMATCH","native_library",true,0);
        rejected(source,item("cloud:i.missing","800001",TITLE,ARTIST,ALBUM),
            "NATIVE_ALIAS_UNAVAILABLE","cloud_library",false,-1);
        rejected(source,item("unknown:opaque","800001",TITLE,ARTIST,ALBUM),
            "NATIVE_ALIAS_UNAVAILABLE","unknown",false,-1);
        Item verified=source.verifiedVisibleItem(item("library:700001","800001",TITLE,ARTIST,ALBUM));
        check(verified!=null&&!verified.preserveOriginal&&verified.downloaded,
            "matching native subscription retains proof and download state");
        check(verified.sourceId.equals("library:700001")&&verified.originalTitle.equals(TITLE)
            &&verified.originalArtist.equals(ARTIST)&&verified.originalAlbum.equals(ALBUM),
            "accepted item retains exact original group and source alias");
        Item cloud=source.verifiedVisibleItem(item("cloud:i.syntheticone","800001",TITLE,ARTIST,ALBUM));
        check(cloud!=null&&cloud.sourceId.equals("cloud:i.syntheticone")&&cloud.catalogId.equals("800001"),
            "native-proven cloud alias still resolves to the same edition");
        Item preserved=source.verifiedVisibleItem(item("library:700002","800002",TITLE,ARTIST,ALBUM));
        check(preserved!=null&&preserved.preserveOriginal,"matching imported/uploaded source remains protected");
        check(source.fetch(preserved,"zh-Hans",false).outcome==Outcome.CUSTOM_PRESERVED,
            "diagnostic does not convert protected source into an official target request");
        check(Server.requests==0&&Server.typedRequests==0,"source refusals and imported protection issue no official requests");
        Item catalog=item("catalog:songs:800001","800001",TITLE,ARTIST,ALBUM);
        check(source.verifiedVisibleItem(catalog)==catalog,"existing direct-catalog path is unchanged");
        check(HostRuntime.visibleSourceEvents.isEmpty(),"successful proofs emit no rejection");
        NativeInventory.cloud++;
        try {
            source.verifiedVisibleItem(item("library:700001","800001",TITLE,ARTIST,ALBUM));
            throw new AssertionError("native revision change must still abort verification");
        } catch(ContentLanguageHostSource.InventoryChangedException expected) {
            check(true,"native revision guard is not flattened into an item refusal");
        }
        check(HostRuntime.visibleSourceEvents.isEmpty(),"inventory change is not misreported as a missing alias");
        System.out.println("Content visible source proof: "+checks+
            " production assertions; synthetic inventory and real privacy logger; no device acceptance");
    }
}
