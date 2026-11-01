package cn.cxits.amenhancer;

import java.lang.reflect.Method;
import java.util.concurrent.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;
import static cn.cxits.amenhancer.ContentLanguageRuntimeFixtureTests.*;

/** Actual Runtime admission, owner permits and network recovery; synthetic host material. */
final class ContentLanguageAutomaticLyricsRuntimeTests {
    private static Item song(String id){return new Item("catalog:songs:"+id,id,"us",false,false,"Source title","Source artist","Source album");}
    private static void observed(Item item){ContentLanguageLyricsHooks.visibleOwner=item;ContentLanguageRuntime.observeVisibleLyrics(item);}
    private static String lyricState(){return ContentLanguageRuntime.status().getString("visibleLyricsState","");}
    static void run()throws Exception {
        ContentLanguageLyricsHooks.active=true;ContentLanguageLyricsHooks.materialKey="synthetic-material-one";
        ContentLanguageLyricsHooks.onRebuild=null;ContentLanguageLyricsHooks.visibleCached.clear();
        ContentLanguageHostSource.lyricBaseline=Outcome.VERIFIED;
        android.net.ConnectivityManager.online=true;selected("");barrier();
        int metadata=ContentLanguageHostSource.fetches.get(),baseline=ContentLanguageHostSource.lyricBaselineCalls.get();
        int rebuilt=ContentLanguageLyricsHooks.rebuildCalls.get();Object job=field("job");
        CountDownLatch ownerEntered=new CountDownLatch(1),ownerRelease=new CountDownLatch(1);
        Future<?> owner=worker().submit(()->{ownerEntered.countDown();try{ownerRelease.await(5,TimeUnit.SECONDS);}catch(InterruptedException failure){throw new AssertionError(failure);}});
        check(ownerEntered.await(3,TimeUnit.SECONDS),"hold owner worker to test memory-only lyric admission");
        Item first=song("903001");ContentLanguageLyricsHooks.visibleOwner=first;
        for(int i=0;i<200;i++)ContentLanguageRuntime.observeVisibleLyrics(first);
        equal(baseline,ContentLanguageHostSource.lyricBaselineCalls.get(),"lyric-page admission performs no source IO on UI thread");
        equal(rebuilt,ContentLanguageLyricsHooks.rebuildCalls.get(),"lyric-page admission performs no synchronous acquisition");
        ownerRelease.countDown();owner.get(3,TimeUnit.SECONDS);
        until(()->ContentLanguageLyricsHooks.hasCached(first),"uncached visible lyric acquires without a manual command");barrier();
        equal(baseline+1,ContentLanguageHostSource.lyricBaselineCalls.get(),"repeated visible lyric observations coalesce into one source proof");
        equal(rebuilt+1,ContentLanguageLyricsHooks.rebuildCalls.get(),"one observed item has one material acquisition");
        equal("AMEnhancer-content-language",ContentLanguageHostSource.lyricThread,"automatic lyric source proof uses existing owner worker");
        equal(metadata,ContentLanguageHostSource.fetches.get(),"lyrics-only automatic path never fetches or replaces metadata fields");
        check(job==field("job"),"automatic lyric acquisition never creates or replaces a bulk rebuild job");
        check(!ContentLanguageRuntime.sourceGenerationCurrent(ContentLanguageRuntime.sourceGeneration()),"automatic lyric source permit ends with the task");
        ContentLanguageRuntime.observeVisibleLyrics(first);barrier();
        equal(rebuilt+1,ContentLanguageLyricsHooks.rebuildCalls.get(),"in-memory cache hit adds no material request");

        Item closed=song("903002");CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        ContentLanguageHostSource.lyricEntered=entered;ContentLanguageHostSource.lyricRelease=release;
        int previous=ContentLanguageLyricsHooks.rebuildCalls.get();observed(closed);
        check(entered.await(3,TimeUnit.SECONDS),"source baseline reached before owner closes");
        ContentLanguageLyricsHooks.visibleOwner=null;release.countDown();barrier();
        equal(previous,ContentLanguageLyricsHooks.rebuildCalls.get(),"closing the current lyric owner blocks material acquisition after source read");
        check(!ContentLanguageLyricsHooks.hasCached(closed),"closed owner cannot activate late material");

        Item changed=song("903003");entered=new CountDownLatch(1);release=new CountDownLatch(1);
        ContentLanguageHostSource.lyricEntered=entered;ContentLanguageHostSource.lyricRelease=release;
        observed(changed);check(entered.await(3,TimeUnit.SECONDS),"source baseline reached before selection changes");
        ContentLanguageLyricsHooks.materialKey="synthetic-material-two";release.countDown();barrier();
        equal(previous,ContentLanguageLyricsHooks.rebuildCalls.get(),"late source response cannot serve a new lyric selection");
        check(!ContentLanguageLyricsHooks.hasCached(changed),"old-selection item remains unactivated");

        Item ownerProbe=song("903009");entered=new CountDownLatch(1);release=new CountDownLatch(1);
        ContentLanguageHostSource.lyricEntered=entered;ContentLanguageHostSource.lyricRelease=release;
        observed(ownerProbe);check(entered.await(3,TimeUnit.SECONDS),"source baseline reached before owner query fails");
        ContentLanguageLyricsHooks.ownerProbeFailure=true;release.countDown();barrier();
        check(!ContentLanguageRuntime.sourceGenerationCurrent(ContentLanguageRuntime.sourceGeneration()),"late owner-query exception cannot retain automatic lyric source authority");
        equal(-1L,field("visibleLyricsRunningEpoch"),"automatic lyric permit is unconditionally released even when final owner probe throws");
        ContentLanguageLyricsHooks.ownerProbeFailure=false;
        equal(previous,ContentLanguageLyricsHooks.rebuildCalls.get(),"owner-query failure cannot activate material");

        Item offline=song("903004");android.net.ConnectivityManager.online=false;
        baseline=ContentLanguageHostSource.lyricBaselineCalls.get();observed(offline);barrier();
        equal("WAITING_NETWORK",lyricState(),"uncached offline lyric enters an explicit waiting state");
        equal(baseline,ContentLanguageHostSource.lyricBaselineCalls.get(),"uncached offline lyric performs zero official source reads");
        equal(previous,ContentLanguageLyricsHooks.rebuildCalls.get(),"uncached offline lyric performs zero material requests");
        android.net.ConnectivityManager.online=true;
        Method resume=ContentLanguageRuntime.class.getDeclaredMethod("resumeVisibleLyricsAfterNetwork");resume.setAccessible(true);
        work(()->{resume.invoke(null);return null;});
        until(()->ContentLanguageLyricsHooks.hasCached(offline),"network return rereads the current owner and resumes its automatic request");barrier();
        equal(previous+1,ContentLanguageLyricsHooks.rebuildCalls.get(),"network recovery acquires once without reopening page or manual rebuild");

        Item edited=song("903005");ContentLanguageHostSource.lyricBaseline=Outcome.CUSTOM_PRESERVED;
        observed(edited);until(()->"CUSTOM_PRESERVED".equals(lyricState()),"whole original group mismatch is preserved");barrier();
        check(ContentLanguageLyricsHooks.lastPreserve&&!ContentLanguageLyricsHooks.hasCached(edited),"custom baseline cannot acquire or activate target lyrics");
        Item unresolved=song("903006");ContentLanguageHostSource.lyricBaseline=Outcome.BASELINE_UNVERIFIED;
        observed(unresolved);until(()->"BASELINE_UNVERIFIED".equals(lyricState()),"incomplete source proof is a retryable explicit gap");barrier();
        check(ContentLanguageLyricsHooks.lastPreserve&&!ContentLanguageLyricsHooks.hasCached(unresolved),"unverified baseline cannot acquire target lyrics");

        onlineBackoffRecovery();

        ContentLanguageHostSource.lyricBaseline=Outcome.VERIFIED;ContentLanguageLyricsHooks.storageFailure=true;
        Item diskFailure=song("903007");observed(diskFailure);until(()->"PERSISTENCE_FAILED".equals(lyricState()),"real lyric storage failure pauses automatic writes");barrier();
        baseline=ContentLanguageHostSource.lyricBaselineCalls.get();ContentLanguageLyricsHooks.storageFailure=false;
        observed(song("903008"));barrier();
        android.os.SystemClock.advance(ContentLanguageVisibleQueue.RETRY_MS+1);repeatSelection("");barrier();
        equal(baseline,ContentLanguageHostSource.lyricBaselineCalls.get(),"persistence failure blocks later automatic work and retry maintenance in the same policy epoch");
        check(!ContentLanguageLyricsHooks.hasCached(diskFailure),"failed persistent material is not exposed as a cache hit");
        ContentLanguageLyricsHooks.visibleOwner=null;ContentLanguageLyricsHooks.active=false;selected("");barrier();
    }
    private static void onlineBackoffRecovery()throws Exception {
        ContentLanguageLyricsHooks.visibleOwner=null;ContentLanguageHostSource.lyricBaseline=Outcome.VERIFIED;
        android.net.ConnectivityManager.online=true;selected("");barrier();
        Item transientFailure=song("903101");
        int proofs=ContentLanguageHostSource.visibleIdentityCalls.get(),baseline=ContentLanguageHostSource.lyricBaselineCalls.get();
        int rebuilt=ContentLanguageLyricsHooks.rebuildCalls.get();
        ContentLanguageHostSource.visibleIdentityFailures=1;observed(transientFailure);
        until(()->"FAILED".equals(lyricState()),"inventory revision change interrupts the first automatic lyric source proof");barrier();
        equal(proofs+1,ContentLanguageHostSource.visibleIdentityCalls.get(),"first failure occurs while checking current source identity");
        equal(baseline,ContentLanguageHostSource.lyricBaselineCalls.get(),"failed source proof never reaches official lyric baseline");
        equal(rebuilt,ContentLanguageLyricsHooks.rebuildCalls.get(),"failed source proof never fetches lyric material");
        equal(-1L,field("visibleLyricsNetworkWaitEpoch"),"online source failure has no connectivity-return signal");
        android.os.SystemClock.advance(1000);repeatSelection("");barrier();
        equal(proofs+1,ContentLanguageHostSource.visibleIdentityCalls.get(),"maintenance respects the unexpired lyric retry backoff");
        android.os.SystemClock.advance(ContentLanguageVisibleQueue.RETRY_MS+1);
        android.net.ConnectivityManager.failRead=true;repeatSelection("");barrier();
        equal(proofs+1,ContentLanguageHostSource.visibleIdentityCalls.get(),"failed optional network probe does not consume the pending lyric retry");
        android.net.ConnectivityManager.failRead=false;repeatSelection("");
        until(()->ContentLanguageLyricsHooks.hasCached(transientFailure),"same-policy online maintenance reacquires current lyrics after transient inventory failure");barrier();
        equal(proofs+2,ContentLanguageHostSource.visibleIdentityCalls.get(),"retry proves current source identity again");
        equal(baseline+1,ContentLanguageHostSource.lyricBaselineCalls.get(),"recovery performs the official baseline check");
        equal(rebuilt+1,ContentLanguageLyricsHooks.rebuildCalls.get(),"recovery acquires one official material group");
        android.os.SystemClock.advance(ContentLanguageVisibleQueue.RETRY_MS+1);repeatSelection("");barrier();
        equal(rebuilt+1,ContentLanguageLyricsHooks.rebuildCalls.get(),"recovered lyric cache does not keep issuing material requests");

        Item closed=song("903102");ContentLanguageHostSource.visibleIdentityFailures=1;observed(closed);
        until(()->"FAILED".equals(lyricState()),"second owner reaches a retryable source failure");barrier();
        int closedProofs=ContentLanguageHostSource.visibleIdentityCalls.get();
        ContentLanguageLyricsHooks.visibleOwner=null;
        android.os.SystemClock.advance(ContentLanguageVisibleQueue.RETRY_MS+1);repeatSelection("");barrier();
        equal(closedProofs,ContentLanguageHostSource.visibleIdentityCalls.get(),"backoff recovery does not replay a closed owner's saved task");
        check(!ContentLanguageLyricsHooks.hasCached(closed),"closed owner cannot gain a lyric cache entry");

        Item changed=song("903103");ContentLanguageHostSource.visibleIdentityFailures=1;observed(changed);
        until(()->"FAILED".equals(lyricState()),"old lyric selection has one retryable failure");barrier();
        int changedProofs=ContentLanguageHostSource.visibleIdentityCalls.get();
        ContentLanguageLyricsHooks.visibleOwner=null;ContentLanguageLyricsHooks.materialKey="synthetic-material-after-retry";
        selected("");barrier();android.os.SystemClock.advance(ContentLanguageVisibleQueue.RETRY_MS+1);repeatSelection("");barrier();
        equal(changedProofs,ContentLanguageHostSource.visibleIdentityCalls.get(),"new policy does not replay the obsolete selection's failed task");
        check(!ContentLanguageLyricsHooks.hasCached(changed),"obsolete selection remains unactivated");

        Item missing=song("903104");ContentLanguageHostSource.lyricBaseline=Outcome.OFFICIAL_UNAVAILABLE;observed(missing);
        until(()->"OFFICIAL_UNAVAILABLE".equals(lyricState()),"officially missing material is a terminal acquisition result");barrier();
        int missingProofs=ContentLanguageHostSource.visibleIdentityCalls.get(),missingReads=ContentLanguageHostSource.lyricBaselineCalls.get();
        android.os.SystemClock.advance(ContentLanguageVisibleQueue.NEGATIVE_MS+1);repeatSelection("");barrier();
        equal(missingProofs,ContentLanguageHostSource.visibleIdentityCalls.get(),"maintenance never releases a terminal missing-material result");
        equal(missingReads,ContentLanguageHostSource.lyricBaselineCalls.get(),"missing official material is not repeatedly requested");
        check(!ContentLanguageLyricsHooks.hasCached(missing),"missing material is not invented as a cache hit");
        ContentLanguageLyricsHooks.visibleOwner=null;ContentLanguageHostSource.lyricBaseline=Outcome.VERIFIED;
        ContentLanguageHostSource.visibleIdentityFailures=0;android.net.ConnectivityManager.failRead=false;
    }
}
