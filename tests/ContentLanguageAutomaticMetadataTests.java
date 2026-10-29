package cn.cxits.amenhancer;

import android.os.*;
import com.apple.android.music.playback.model.*;
import com.apple.android.music.playback.controller.MediaPlayerController;
import com.apple.android.music.player.*;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import java.util.Objects;

/** Actual metadata callbacks and persistent provenance; synthetic host labels only. */
public final class ContentLanguageAutomaticMetadataTests {
    static int checks;
    static void equal(Object expected,Object actual,String message){checks++;if(!Objects.equals(expected,actual))throw new AssertionError(message+" expected="+expected+" actual="+actual);}
    static v3.v build(MediaPlayerController controller,PlayerQueueItem item)throws Exception{return ContentLanguageMetadataFixtureTests.build(controller,item);}
    static Object project(v3.v metadata)throws Exception {Method m=ContentLanguageMediaMetadataHooks.class.getDeclaredMethod("projectExisting",Object.class);m.setAccessible(true);return m.invoke(null,metadata);}
    static void refresh(){ContentLanguageMediaMetadataHooks.refresh();Handler.drain();}
    static v3.v unsealed(v3.v value){v3.v.a b=value.a();b.I=new Bundle(b.I);b.I.remove(ContentLanguageMetadataProvenance.EXTRA);return new v3.v(b);}
    public static void main(String[] args)throws Exception {
        ContentLanguageDisplayHooks.install(ContentLanguageAutomaticMetadataTests.class.getClassLoader());
        ContentLanguageMediaMetadataHooks.prepareProvenance(java.nio.file.Files.createTempDirectory("ame-auto-metadata-fixture-").toFile());
        StoreMediaItem song=new StoreMediaItem();song.persistent=0;song.cloud=null;
        ContentLanguageMetadataFixtureTests.Queue queue=new ContentLanguageMetadataFixtureTests.Queue(song);
        MediaPlayerController controller=new MediaPlayerController();controller.current=queue;
        ContentLanguageRuntime.metadataReady=false;
        int demand=ContentLanguageRuntime.metadataDemands;
        v3.v cold=build(controller,queue);
        equal(demand+1,ContentLanguageRuntime.metadataDemands,"current uncached metadata must enqueue automatic acquisition");
        equal(song.title,cold.a,"initial automatic miss preserves the official host title");
        equal(true,cold.I.containsKey(ContentLanguageMetadataProvenance.EXTRA),"cold exact StoreMediaItem origin survives metadata copies without fabricating official availability");
        ContentLanguageMetadataProvenance.Data origin=ContentLanguageMetadataProvenance.open(cold.I.getString(ContentLanguageMetadataProvenance.EXTRA));
        equal(true,origin!=null&&origin.source==null,"catalog origin is bound to the actual PID-less StoreMediaItem, not guessed from missing PID");
        equal(origin.original[0],origin.projected[0],"origin-only envelope does not pretend a translation exists");
        v3.v copied=new v3.v(cold.a());demand=ContentLanguageRuntime.metadataDemands;
        project(copied);equal(demand+1,ContentLanguageRuntime.metadataDemands,"visible copied queue metadata automatically requests the cold resource");
        project(unsealed(cold));equal(demand+1,ContentLanguageRuntime.metadataDemands,"unknown PID-less metadata does not acquire catalog origin by absence alone");
        v3.v.a modified=cold.a();modified.b="private edited artist";project(new v3.v(modified));
        equal(demand+1,ContentLanguageRuntime.metadataDemands,"edited original group cannot borrow origin-only provenance");
        v3.v.a wrong=cold.a();wrong.I=new Bundle(wrong.I);wrong.I.putString("com.apple.android.music.playback.metadata.METADATA_KEY_MEDIA_ID","202");project(new v3.v(wrong));
        equal(demand+1,ContentLanguageRuntime.metadataDemands,"another edition cannot reuse provenance even while target cache is empty");
        ContentLanguageRuntime.metadataReady=true;
        v3.v target=(v3.v)project(copied);equal("target-zh-101:title",target.a,"later cache activation localizes the original queue metadata without reconstructing the queue");
        equal(song.title,copied.a,"queue source metadata stays immutable");
        demand=ContentLanguageRuntime.metadataDemands;
        equal(copied,ContentLanguageDisplayHooks.withOriginalValues(()->project(copied)),"original-value conversion bypasses acquisition and projection");
        equal(demand,ContentLanguageRuntime.metadataDemands,"original conversion issues no demand");

        song.cloud="i.101";ContentLanguageRuntime.metadataReady=false;
        v3.v cloud=build(controller,queue);origin=ContentLanguageMetadataProvenance.open(cloud.I.getString(ContentLanguageMetadataProvenance.EXTRA));
        equal(true,origin!=null&&ContentLanguageMetadataProvenance.matchesSource(origin.source,"cloud:i.101"),"cold cloud provenance retains its own opaque source alias");
        demand=ContentLanguageRuntime.metadataDemands;project(cloud);
        equal(demand+1,ContentLanguageRuntime.metadataDemands,"cold cloud queue requests verified alias resolution instead of unrestricted catalog data");
        equal(true,ContentLanguageRuntime.metadataSources.get(ContentLanguageRuntime.metadataSources.size()-1).startsWith("opaque:"),"copied cloud acquisition carries only its authenticated opaque alias");
        song.cloud=null;
        m0 session=new m0(controller);Q manager=(Q)XposedBridge.construct(Q.class.getConstructor(m0.class,Handler.class),session,new Handler(Looper.getMainLooper()));
        refresh();equal(0,manager.metadataRequests,"cache miss cannot repeatedly republish unchanged current-song metadata");
        equal(0,manager.publications,"unchanged metadata does not trigger host timeline publication");
        ContentLanguageRuntime.metadataReady=true;refresh();
        equal(1,manager.metadataRequests,"late cache arrival automatically refreshes current song once");
        equal("target-zh-101:title",manager.j.d.a,"current-song publication actually adopts the target fields");
        int requests=manager.metadataRequests,publications=manager.publications;
        for(int i=0;i<12;i++)refresh();
        equal(requests,manager.metadataRequests,"unrelated cache activations never repeat an already-correct current-song callback");
        equal(publications,manager.publications,"unchanged display avoids repeated timeline publications");
        ContentLanguageRuntime.language="ja";ContentLanguageRuntime.epoch++;refresh();
        equal(requests+1,manager.metadataRequests,"a genuinely changed selected language refreshes exactly once");
        equal("target-ja-101:artist",manager.j.d.b,"current artist changes independently through current host metadata");
        ContentLanguageRuntime.language="de";ContentLanguageRuntime.epoch++;Q.autoRun=false;
        requests=manager.metadataRequests;refresh();refresh();refresh();
        equal(requests+1,manager.metadataRequests,"same pending current-resource refresh cannot be dispatched repeatedly");
        Q.drainCallbacks();equal("target-de-101:title",manager.j.d.a,"one pending refresh publishes current target language");
        Q.autoRun=true;
        ContentLanguageRuntime.selected=false;ContentLanguageRuntime.epoch++;refresh();
        equal(song.title,manager.j.d.a,"follow-official selection restores current title without touching playback");
        equal("unchanged://asset",manager.j.uri,"all metadata-only updates preserve the playback URI");
        equal(queue,controller.current,"no update changes the current queue item");
        equal(true,ContentLanguageMediaMetadataHooks.diagnostics().contains("errors=0"),"fixture diagnostics must report no metadata exceptions");
        System.out.println("Automatic metadata demand/change-only refresh: "+checks+" assertions; synthetic host; no device acceptance");
    }
}
