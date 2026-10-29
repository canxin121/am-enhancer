package cn.cxits.amenhancer;

import java.nio.file.Files;
import java.util.Objects;
import fixture.NativeInventory;
import fixture.NativeVisibleLookup;
import fixture.Server;
import com.apple.android.music.model.Song;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Opaque metadata origin must resolve back through current native source evidence. */
public final class ContentLanguageVisibleMetadataSourceTests {
    private static int checks;
    private static final String TITLE="Synthetic title",ARTIST="Synthetic artist",ALBUM="Synthetic album";
    private static void check(boolean condition,String reason){checks++;if(!condition)throw new AssertionError(reason);}
    private static String opaque(String source){return new ContentLanguageMetadataProvenance.Data(1,"800001",0,source,1,new String[]{TITLE,ARTIST,ALBUM},new String[]{TITLE,ARTIST,ALBUM}).source;}
    private static Item observed(String alias,String id,String title,String artist,String album){return new Item(alias,id,"",false,false,title,artist,album);}
    private static Item observed(String alias){return observed(alias,"800001",TITLE,ARTIST,ALBUM);}
    private static ContentLanguageHostSource fresh()throws Exception {
        ContentLanguageNativeCollectionsTests.reset();NativeVisibleLookup.reset();
        NativeInventory.songs.add(new Song(700001,"800001",TITLE,ARTIST,ALBUM,"i.synthetic",true));
        return ContentLanguageNativeCollectionsTests.source(1);
    }
    public static void main(String[]args)throws Exception {
        ContentLanguageMetadataProvenance.prepare(Files.createTempDirectory("ame-opaque-fixture-").toFile());
        String cloud=opaque("cloud:i.synthetic"),nativeAlias=opaque("library:700001");
        ContentLanguageHostSource source=fresh();Item resolved=source.verifiedVisibleItem(observed(cloud));
        check(resolved!=null&&resolved.sourceId.equals("cloud:i.synthetic")&&resolved.catalogId.equals("800001"),"cold opaque cloud metadata must resolve to its exact current native-proved alias");
        check(resolved.downloaded&&!resolved.preserveOriginal,"download pin and subscription provenance survive opaque resolution");
        resolved=source.verifiedVisibleItem(observed(nativeAlias));
        check(resolved!=null&&resolved.sourceId.equals("library:700001"),"opaque native alias resolves only to its exact signed source");
        check(Server.requests==0&&Server.typedRequests==0,"opaque source resolution never searches by title or requests HTTP");
        check(NativeVisibleLookup.reads==0,"opaque alias cannot guess or query a PID from its HMAC");
        check(source.verifiedVisibleItem(observed(opaque("cloud:i.absent")))==null,"unknown opaque source is not granted an existing catalog alias");
        check(source.verifiedVisibleItem(observed(cloud,"800099",TITLE,ARTIST,ALBUM))==null,"opaque source cannot authorize another edition");
        for(int i=0;i<3;i++)check(source.verifiedVisibleItem(observed(cloud,"800001",i==0?"Edited":TITLE,i==1?"Edited":ARTIST,i==2?"Edited":ALBUM))==null,"every original field is mandatory for opaque resolution");
        check(source.verifiedVisibleItem(observed("opaque:invalid"))==null,"malformed opaque handle is rejected");
        source=fresh();NativeInventory.songs.get(0).uploaded=true;
        resolved=source.verifiedVisibleItem(observed(cloud));check(resolved!=null&&resolved.preserveOriginal,"origin envelope cannot override imported-source protection");
        check(source.fetch(resolved,"zh-Hans",false).outcome==Outcome.CUSTOM_PRESERVED&&Server.requests==0,"protected opaque source never fetches a translation");
        source=fresh();NativeInventory.songs.clear();check(source.verifiedVisibleItem(observed(cloud))==null,"previous account/source envelope grants nothing without current inventory proof");
        source=fresh();check(source.verifiedVisibleItem(observed(cloud))!=null,"restore current independently verified source");
        NativeInventory.cloud++;try{source.verifiedVisibleItem(observed(cloud));throw new AssertionError("revision change accepted");}catch(ContentLanguageHostSource.InventoryChangedException expected){checks++;}
        System.out.println("Visible metadata opaque source: "+checks+" assertions; real provenance and source adapter, synthetic native inventory only");
    }
}
