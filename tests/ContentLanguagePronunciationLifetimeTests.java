package cn.cxits.amenhancer;

import com.apple.android.music.ttml.javanative.model.SongInfo.Owned;
import com.apple.android.music.ttml.javanative.model.SongInfo.SongInfoNative;
import com.apple.android.music.ttml.javanative.model.SongInfo.SongInfoPtr;
import com.apple.android.music.ttml.javanative.model.SongInfo.Vector;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Production pointer/selection boundaries with synthetic native storage.
 * No Apple implementation or real-device parser/display acceptance is claimed.
 * The outer hook fixtures separately exercise account/catalog/queue ownership. */
public final class ContentLanguagePronunciationLifetimeTests {
    private static final String EN="en-Latn",JA="ja-Latn",PROVIDER="qq:lifetime-fixture";
    private static final String CONTENT="native-track-content native-two-pronunciations";
    private static int checks;
    private static ContentLanguageLyricsNative api;
    private static SetterSpy setterSpy;

    private static void check(boolean value,String reason){
        checks++;
        if(!value)throw new AssertionError(reason);
    }

    private static final class Pair implements AutoCloseable{
        final SongInfoNative song;
        final SongInfoPtr pointer;
        Pair(String data){this(new SongInfoNative(data));}
        Pair(SongInfoNative song){
            this.song=song;
            pointer=new SongInfoPtr(song);
            ContentLanguageLyricsNative.registerPointer(pointer);
        }
        @Override public void close(){
            if(!pointer.dead)ContentLanguageLyricsNative.release(pointer);
        }
    }

    /** A transparent spy proves the fixture actually executes the production
     * Xposed callback, including when Native.call invokes the setter reflectively. */
    private static final class SetterSpy extends XC_MethodHook{
        final XC_MethodHook delegate;
        final Method before,after;
        int entered,finished;
        SetterSpy(XC_MethodHook delegate)throws Exception{
            this.delegate=delegate;
            before=XC_MethodHook.class.getDeclaredMethod("beforeHookedMethod",MethodHookParam.class);
            after=XC_MethodHook.class.getDeclaredMethod("afterHookedMethod",MethodHookParam.class);
            before.setAccessible(true);after.setAccessible(true);
        }
        private void dispatch(Method method,MethodHookParam param)throws Throwable{
            try{method.invoke(delegate,param);}
            catch(InvocationTargetException failure){throw failure.getCause();}
        }
        @Override protected void beforeHookedMethod(MethodHookParam param)throws Throwable{
            entered++;dispatch(before,param);
        }
        @Override protected void afterHookedMethod(MethodHookParam param)throws Throwable{
            finished++;dispatch(after,param);
        }
    }

    private static ContentLanguageLyricsNative.PronunciationProof select(Pair pair,String language){
        check(ContentLanguageLyricsNative.selectTrack(pair.song,false,language),
            "a serial real setter with visible content must select pronunciation");
        ContentLanguageLyricsNative.PronunciationProof proof=
            ContentLanguageLyricsNative.pronunciationProof(pair.song);
        check(proof!=null,"successful selection must have a live proof");
        return proof;
    }

    private static String source(Pair pair,String language,
            ContentLanguageLyricsNative.PronunciationProof expected){
        try{
            return ContentLanguageLyricsNative.actualSourceForPointer(pair.pointer,false,PROVIDER,language,true,
                ContentLanguageLyricsNative.Tracks.NONE,expected);
        }catch(Exception failure){throw new AssertionError("source lookup failed for a registered pointer",failure);}
    }

    private static void faithfulAbiAndNoInferredSelection()throws Exception{
        try{
            SongInfoNative.class.getMethod("getPronunciation");
            throw new AssertionError("fixture invents an unavailable pronunciation getter");
        }catch(NoSuchMethodException expected){checks++;}
        check(SongInfoNative.class.getMethod("address").getDeclaringClass()!=SongInfoNative.class,
            "the address API must be inherited, as it is in the real host ABI");
        api=new ContentLanguageLyricsNative(ContentLanguagePronunciationLifetimeTests.class.getClassLoader());
        check(api!=null,"the production preflight accepts the real ABI without the invented getter");

        SongInfoNative implicit=new SongInfoNative(CONTENT);
        // Model content selected internally by the native parser, without any
        // observed Java setter. Script happens to look like a language key.
        implicit.pronunciation=EN;implicit.script=EN;
        check(ContentLanguageLyricsNative.hasNonemptyLines(implicit,false),
            "the negative case really contains visible native pronunciation");
        check(!ContentLanguageLyricsNative.selectTrack(implicit,false,EN),
            "an unregistered native object cannot produce an ownership proof");
        try(Pair pair=new Pair(implicit)){
            check(ContentLanguageLyricsNative.selectedLanguage(pair.song,false).isEmpty(),
                "default content and getScript never invent current pronunciation language");
            check(ContentLanguageLyricsNative.pronunciationProof(pair.song)==null,
                "registering a parser result does not itself prove a selection");
            check(source(pair,EN,null).isEmpty(),
                "available content without an observed choice has no current provider mark");
        }
    }

    private static void moduleAndHostObserverPaths()throws Exception{
        ContentLanguageLyricsHooks.installNativeTrackObservers(
            ContentLanguagePronunciationLifetimeTests.class.getClassLoader());
        Method setter=SongInfoNative.class.getMethod("setPronunciation",String.class);
        XC_MethodHook callback=XposedBridge.hooks.get(setter);
        check(callback!=null,"the actual production pronunciation observer is installed");
        setterSpy=new SetterSpy(callback);
        XposedBridge.hooks.put(setter,setterSpy);

        try(Pair pair=new Pair(CONTENT)){
            int before=setterSpy.entered,after=setterSpy.finished;
            ContentLanguageLyricsNative.PronunciationProof first=select(pair,EN);
            check(setterSpy.entered==before+1&&setterSpy.finished==after+1,
                "a module reflection call executes exactly one Xposed before/after pair");
            check(PROVIDER.equals(source(pair,EN,first)),
                "module call plus observer must not be double-counted as overlap");
            check(ContentLanguageLyricsNative.actualSource(pair.song,false,PROVIDER,EN,true,
                    ContentLanguageLyricsNative.Tracks.NONE).isEmpty(),
                "a boolean receipt without the material's immutable proof is insufficient");
            check(ContentLanguageLyricsNative.actualSource(pair.song,false,PROVIDER,EN,false,
                    ContentLanguageLyricsNative.Tracks.NONE,first).isEmpty(),
                "an unaccepted projection cannot borrow a successful native selection");

            ContentLanguageLyricsNative.registerPointer(pair.pointer);
            ContentLanguageLyricsNative.registerPointer(pair.pointer);
            check(PROVIDER.equals(source(pair,EN,first)),
                "duplicate registration of the same live pointer preserves its proof");

            before=setterSpy.entered;after=setterSpy.finished;
            check(pair.song.setPronunciation(JA),"the host can select another real pronunciation");
            check(setterSpy.entered==before+1&&setterSpy.finished==after+1,
                "a direct host setter also executes the real production observer");
            ContentLanguageLyricsNative.PronunciationProof changed=
                ContentLanguageLyricsNative.pronunciationProof(pair.song);
            check(JA.equals(ContentLanguageLyricsNative.selectedLanguage(pair.song,false)),
                "the host's actual setter changes the observed language");
            check(source(pair,EN,first).isEmpty(),
                "a host language change withdraws the old provider proof");
            check(EN.equals(first.language),
                "a material's captured proof is immutable after a later host selection");
            check(PROVIDER.equals(source(pair,JA,changed)),
                "the host's completed choice can be verified with its own proof");
        }
    }

    private static void unownedModuleChoicesNeverReachTheNativeSetter()throws Exception{
        SongInfoNative unregistered=new SongInfoNative(CONTENT);
        int before=setterSpy.entered,after=setterSpy.finished;
        check(ContentLanguageLyricsNative.selectPronunciation(unregistered,EN)==null,
            "atomic selection refuses an unregistered root");
        check(!ContentLanguageLyricsNative.selectTrack(unregistered,false,EN),
            "the boolean compatibility wrapper also refuses an unregistered root");
        check(Boolean.FALSE.equals(ContentLanguageLyricsNative.call(unregistered,"setPronunciation",
                new Class<?>[]{String.class},EN)),
            "the module reflection boundary rejects an unowned pronunciation setter");
        check(setterSpy.entered==before&&setterSpy.finished==after,
            "no unowned module choice invokes the native setter or its Xposed observer");
        try(Pair pair=new Pair(CONTENT)){
            ContentLanguageLyricsNative.PronunciationProof proof=
                ContentLanguageLyricsNative.selectPronunciation(pair.song,EN);
            check(proof!=null&&EN.equals(proof.language)&&PROVIDER.equals(source(pair,EN,proof)),
                "atomic selection returns the exact completed choice and its content proof");
            pair.pointer.close();
            before=setterSpy.entered;after=setterSpy.finished;
            check(ContentLanguageLyricsNative.selectPronunciation(pair.song,JA)==null,
                "an already closed root cannot be selected atomically");
            check(!ContentLanguageLyricsNative.selectTrack(pair.song,false,JA),
                "a closed root is rejected by the compatibility wrapper");
            check(Boolean.FALSE.equals(ContentLanguageLyricsNative.call(pair.song,"setPronunciation",
                    new Class<?>[]{String.class},JA)),
                "a module cannot enter a JNI setter through a closed root");
            check(setterSpy.entered==before&&setterSpy.finished==after,
                "closed-root rejection happens before the native setter executes");
        }
    }

    private static void addressReuseAndLateOldCallbacks()throws Exception{
        try(Pair old=new Pair(CONTENT)){
            ContentLanguageLyricsNative.PronunciationProof oldProof=select(old,EN);
            ContentLanguageLyricsNative.PronunciationAttempt pending=
                ContentLanguageLyricsNative.beforePronunciation(old.song);
            // This native write completed before the allocator reused the
            // address. Only the old Java after-callback is delayed.
            old.song.pronunciation=JA;
            SongInfoNative replacement=new SongInfoNative(CONTENT);
            replacement.fixtureAddress=old.song.address();
            try(Pair current=new Pair(replacement)){
                check(ContentLanguageLyricsNative.pronunciationProof(current.song)==null,
                    "a new parser pointer at an old address does not inherit any proof");
                ContentLanguageLyricsNative.PronunciationProof currentProof=select(current,EN);
                check(source(current,EN,oldProof).isEmpty(),
                    "identical language and content at a reused address cannot reuse the old proof");

                ContentLanguageLyricsNative.afterPronunciation(old.song,JA,true,pending);
                check(PROVIDER.equals(source(current,EN,currentProof)),
                    "a late old-generation completion cannot corrupt the current life");
                ContentLanguageLyricsNative.release(old.pointer);
                check(PROVIDER.equals(source(current,EN,currentProof)),
                    "releasing the old pointer cannot remove the new address owner's proof");
                check(source(old,EN,oldProof).isEmpty(),
                    "the old pointer's source proof remains unusable after replacement");
                check(PROVIDER.equals(source(current,EN,currentProof)),
                    "a lookup through the withdrawn pointer cannot disturb the live replacement");
            }
        }
    }

    private static void overlappingNativeWritesCannotBeRelabelled(){
        try(Pair pair=new Pair(CONTENT)){
            select(pair,EN);
            ContentLanguageLyricsNative.PronunciationAttempt a=
                ContentLanguageLyricsNative.beforePronunciation(pair.song);
            ContentLanguageLyricsNative.PronunciationAttempt b=
                ContentLanguageLyricsNative.beforePronunciation(pair.song);
            // JNI writes and Xposed after-callbacks need not finish in the
            // same order. Do not invoke the Java wrapper again: that would
            // generate two extra attempts rather than model these two calls.
            pair.song.pronunciation=JA;pair.song.fixturePronunciationText="reading from B";
            pair.song.pronunciation=EN;pair.song.fixturePronunciationText="reading from A";
            ContentLanguageLyricsNative.afterPronunciation(pair.song,EN,true,a);
            ContentLanguageLyricsNative.afterPronunciation(pair.song,JA,true,b);
            check(ContentLanguageLyricsNative.pronunciationProof(pair.song)==null,
                "B cannot label A's final native content as B after overlapping writes");
            check(ContentLanguageLyricsNative.selectedLanguage(pair.song,false).isEmpty(),
                "ambiguous same-life completions withdraw current language evidence");
            ContentLanguageLyricsNative.PronunciationProof recovered=select(pair,EN);
            check(PROVIDER.equals(source(pair,EN,recovered)),
                "a later isolated setter recovers after overlap instead of staying poisoned");
        }
    }

    private static void rejectedEmptyAndInvalidatedAttempts(){
        try(Pair pair=new Pair(CONTENT)){
            ContentLanguageLyricsNative.PronunciationProof first=select(pair,EN);
            ContentLanguageLyricsNative.PronunciationAttempt rejected=
                ContentLanguageLyricsNative.beforePronunciation(pair.song);
            ContentLanguageLyricsNative.afterPronunciation(pair.song,EN,false,rejected);
            check(source(pair,EN,first).isEmpty(),
                "a false native setter response cannot retain the previous mark");
            check(ContentLanguageLyricsNative.pronunciationProof(pair.song)==null,
                "failure leaves no newly accepted pronunciation proof");

            select(pair,EN);
            ContentLanguageLyricsNative.PronunciationAttempt empty=
                ContentLanguageLyricsNative.beforePronunciation(pair.song);
            pair.song.fixtureEmptyPronunciation=true;
            ContentLanguageLyricsNative.afterPronunciation(pair.song,EN,true,empty);
            check(ContentLanguageLyricsNative.pronunciationProof(pair.song)==null,
                "setter success with empty native text and words cannot form a proof");
            pair.song.fixtureEmptyPronunciation=false;
            select(pair,EN);

            ContentLanguageLyricsNative.PronunciationAttempt stale=
                ContentLanguageLyricsNative.beforePronunciation(pair.song);
            ContentLanguageLyricsNative.invalidatePronunciation(pair.song);
            ContentLanguageLyricsNative.afterPronunciation(pair.song,EN,true,stale);
            check(ContentLanguageLyricsNative.pronunciationProof(pair.song)==null,
                "an invalidated in-flight completion cannot resurrect a source");
        }
        for(String marker:new String[]{"native-pronunciation-rejected","native-pronunciation-throws",
                "native-selection-noeffect","native-empty-track","native-blank-track"}){
            try(Pair pair=new Pair(CONTENT+" "+marker)){
                check(!ContentLanguageLyricsNative.selectTrack(pair.song,false,EN),
                    "real setter/visibility failure is rejected: "+marker);
                check(ContentLanguageLyricsNative.pronunciationProof(pair.song)==null,
                    "failure has no pronunciation proof: "+marker);
                check(source(pair,EN,null).isEmpty(),
                    "failure has no current provider mark: "+marker);
            }
        }
    }

    private static void contentAndWordChangesInvalidateTheMaterial()throws Exception{
        try(Pair pair=new Pair(CONTENT)){
            ContentLanguageLyricsNative.PronunciationProof initial=select(pair,EN);
            pair.song.fixturePronunciationText="replacement reading";
            check(source(pair,EN,initial).isEmpty(),
                "different content in the same language cannot claim the old material's provider");
            check(ContentLanguageLyricsNative.selectPronunciation(pair.song,EN,initial)==null,
                "a bind cannot replace its expected provider content with a new same-language proof");
            ContentLanguageLyricsNative.PronunciationProof replacement=select(pair,EN);
            check(source(pair,EN,initial).isEmpty()&&PROVIDER.equals(source(pair,EN,replacement)),
                "new observed content requires its own immutable material proof");
            pair.song.fixturePronunciationText="";
            check(ContentLanguageLyricsNative.pronunciationProof(pair.song)==null,
                "content changing back does not silently revive a withdrawn selection");
            check(source(pair,EN,initial).isEmpty(),
                "old matching text is not a substitute for another real selection");

            ContentLanguageLyricsNative.PronunciationProof words=select(pair,EN);
            String originalTimeline=api.timeline(pair.song);
            pair.song.fixturePronunciationWordText="changed pronunciation word";
            check(source(pair,EN,words).isEmpty(),
                "word-only pronunciation changes invalidate the old proof even when line HTML stays equal");
            check(originalTimeline.equals(api.timeline(pair.song)),
                "the word-only test does not alter the original words or timeline");

            ContentLanguageLyricsNative.PronunciationProof timed=select(pair,EN);
            pair.song.fixturePronunciationWordOffset=17;
            check(source(pair,EN,timed).isEmpty(),
                "changed pronunciation word clocks cannot reuse an old source proof");
            check(originalTimeline.equals(api.timeline(pair.song)),
                "pronunciation clock changes leave the original timeline untouched");
        }
    }

    private static void disposableBaselineDoesNotBecomeLiveEvidence(){
        try(Pair baseline=new Pair(CONTENT);Pair live=new Pair(CONTENT)){
            ContentLanguageLyricsNative.Tracks official=
                ContentLanguageLyricsNative.inspectOriginalTracks(baseline.song);
            check(official.available(false),"the disposable baseline really has a verified official track");
            ContentLanguageLyricsNative.PronunciationProof baselineProof=select(baseline,EN);
            check(ContentLanguageLyricsNative.pronunciationProof(live.song)==null,
                "probing the disposable baseline does not select the live song");
            ContentLanguageLyricsNative.PronunciationProof liveProof=select(live,EN);
            check(source(live,EN,baselineProof).isEmpty(),
                "same text and language from the baseline cannot authorize a different pointer");
            check("apple".equals(ContentLanguageLyricsNative.actualSource(live.song,false,"","",false,
                    official,liveProof)),
                "an actually selected, nonempty verified official track may be marked Apple");
            baseline.close();
            check(PROVIDER.equals(source(live,EN,liveProof)),
                "disposing the baseline cannot invalidate the independent live proof");
        }
    }

    public static class CountingSong extends SongInfoNative{
        final AtomicInteger traversals=new AtomicInteger();
        public CountingSong(){super(CONTENT);}
        @Override public Vector getSections(){traversals.incrementAndGet();return super.getSections();}
    }

    private static void scriptMutationWindowCannotCreateAProof(){
        CountingSong song=new CountingSong();
        try(Pair pair=new Pair(song)){
            ContentLanguageLyricsNative.PronunciationProof initial=select(pair,EN);
            check(pair.song.setScript("zh-Hant"),"a host script change uses the real observed setter");
            check(source(pair,EN,initial).isEmpty(),
                "a real script setter revokes the old pronunciation proof");
            select(pair,EN);
            int scans=song.traversals.get();
            ContentLanguageLyricsNative.PronunciationAttempt script=
                ContentLanguageLyricsNative.beforePronunciation(song);
            ContentLanguageLyricsNative.PronunciationAttempt pronunciation=
                ContentLanguageLyricsNative.beforePronunciation(song);
            song.script="zh-Hant";song.pronunciation=EN;
            ContentLanguageLyricsNative.afterPronunciation(song,EN,true,pronunciation);
            check(song.traversals.get()==scans,
                "pronunciation completion never traverses native content during a concurrent script mutation");
            check(ContentLanguageLyricsNative.pronunciationProof(song)==null,
                "an unfinished script change prevents a pronunciation proof");
            ContentLanguageLyricsNative.afterScript(script);
            check(ContentLanguageLyricsNative.pronunciationProof(song)==null,
                "script completion does not infer a pronunciation selection");
            ContentLanguageLyricsNative.PronunciationProof restored=select(pair,EN);
            check(PROVIDER.equals(source(pair,EN,restored)),
                "after-bind's later explicit selection can restore a valid source");
        }
    }

    public static final class BlockingSong extends SongInfoNative{
        volatile boolean pauseNextTraversal;
        final CountDownLatch entered=new CountDownLatch(1),allow=new CountDownLatch(1);
        public BlockingSong(){super(CONTENT);}
        @Override public Vector getSections(){
            if(pauseNextTraversal){
                pauseNextTraversal=false;
                entered.countDown();
                try{
                    if(!allow.await(2,TimeUnit.SECONDS))throw new AssertionError("native traversal test timed out");
                }catch(InterruptedException failure){
                    Thread.currentThread().interrupt();throw new AssertionError(failure);
                }
            }
            if(fixturePointer!=null&&fixturePointer.dead)
                throw new AssertionError("native traversal continued after its owner was released");
            return super.getSections();
        }
    }

    private static void hostCloseWaitsForNativeFingerprint()throws Exception{
        BlockingSong song=new BlockingSong();
        try(Pair pair=new Pair(song)){
            ContentLanguageLyricsNative.PronunciationProof proof=select(pair,EN);
            AtomicReference<Throwable> readFailure=new AtomicReference<>(),closeFailure=new AtomicReference<>(),otherFailure=new AtomicReference<>();
            CountDownLatch readDone=new CountDownLatch(1),closeStarted=new CountDownLatch(1),closeDone=new CountDownLatch(1),otherDone=new CountDownLatch(1);
            Owned unrelated=new Owned();Vector unrelatedVector=new Vector();
            pair.pointer.fixtureReleased=new CountDownLatch(1);
            song.pauseNextTraversal=true;
            Thread reader=new Thread(()->{
                try{ContentLanguageLyricsNative.pronunciationProof(song);}
                catch(Throwable failure){readFailure.set(failure);}
                finally{readDone.countDown();}
            },"pronunciation-native-read");
            Thread closer=new Thread(()->{
                closeStarted.countDown();
                try{pair.pointer.close();}
                catch(Throwable failure){closeFailure.set(failure);}
                finally{closeDone.countDown();}
            },"pronunciation-host-close");
            Thread other=new Thread(()->{
                try{unrelated.close();unrelatedVector.deallocate(true);}
                catch(Throwable failure){otherFailure.set(failure);}
                finally{otherDone.countDown();}
            },"unrelated-native-release");
            reader.setDaemon(true);closer.setDaemon(true);other.setDaemon(true);
            try{
                reader.start();
                check(song.entered.await(2,TimeUnit.SECONDS),"the native fingerprint traversal is in progress");
                other.start();
                check(otherDone.await(500,TimeUnit.MILLISECONDS)&&unrelated.dead&&unrelatedVector.dead,
                    "a lyric scan must not block close or deallocation of unrelated native wrappers");
                check(otherFailure.get()==null,"unrelated native release keeps its original behavior");
                closer.start();
                check(closeStarted.await(2,TimeUnit.SECONDS),"the host close attempt has started");
                check(!closeDone.await(120,TimeUnit.MILLISECONDS)&&!pair.pointer.dead,
                    "host close cannot release native storage while its fingerprint is being read");
            }finally{
                song.allow.countDown();
                reader.join(2000);closer.join(2000);other.join(2000);
            }
            check(readDone.getCount()==0&&closeDone.getCount()==0,
                "native read and host close both complete after the scan is released");
            check(readFailure.get()==null&&closeFailure.get()==null,
                "no traversal of freed native storage or close failure occurred");
            check(pair.pointer.dead,"the host close really released the pointer");
            check(ContentLanguageLyricsNative.pronunciationProof(song)==null&&source(pair,EN,proof).isEmpty(),
                "release revokes the proof before any future source lookup");
        }
    }

    private static void explicitForgetAndDeallocateRevokeEvidence()throws Exception{
        try(Pair pair=new Pair(CONTENT)){
            ContentLanguageLyricsNative.PronunciationProof proof=select(pair,EN);
            ContentLanguageLyricsNative.forgetPointer(pair.pointer);
            check(!pair.pointer.dead&&pair.pointer.address()!=0,
                "the release-before window still has an allocated raw native handle");
            check(source(pair,EN,proof).isEmpty(),
                "explicit lifecycle withdrawal removes current pronunciation evidence");
            ContentLanguageLyricsNative.registerPointer(pair.pointer);
            check(source(pair,EN,proof).isEmpty(),
                "re-registering a withdrawn pointer cannot resurrect its previous generation");
            int before=setterSpy.entered,after=setterSpy.finished;
            check(ContentLanguageLyricsNative.selectPronunciation(pair.song,EN)==null,
                "a retired native wrapper cannot be registered again while its raw address is still nonzero");
            check(!ContentLanguageLyricsNative.selectTrack(pair.song,false,EN),
                "a retired root cannot re-enter the compatibility selection path");
            check(Boolean.FALSE.equals(ContentLanguageLyricsNative.call(pair.song,"setPronunciation",
                    new Class<?>[]{String.class},EN)),
                "retirement rejects a module JNI setter before physical deallocation completes");
            check(setterSpy.entered==before&&setterSpy.finished==after,
                "re-registering a retired wrapper must never reach the native setter");
        }
        try(Pair pair=new Pair(CONTENT)){
            ContentLanguageLyricsNative.PronunciationProof fresh=select(pair,EN);
            pair.pointer.deallocate(true);
            check(source(pair,EN,fresh).isEmpty(),
                "the inherited boolean deallocation path also withdraws the source");
        }
    }

    public static void main(String[] args)throws Exception{
        faithfulAbiAndNoInferredSelection();
        moduleAndHostObserverPaths();
        unownedModuleChoicesNeverReachTheNativeSetter();
        addressReuseAndLateOldCallbacks();
        overlappingNativeWritesCannotBeRelabelled();
        rejectedEmptyAndInvalidatedAttempts();
        contentAndWordChangesInvalidateTheMaterial();
        disposableBaselineDoesNotBecomeLiveEvidence();
        scriptMutationWindowCannotCreateAProof();
        hostCloseWaitsForNativeFingerprint();
        explicitForgetAndDeallocateRevokeEvidence();
        System.out.println("Native pronunciation lifetime: "+checks+
            " assertions passed (synthetic native/Xposed boundaries, not real-device display)");
    }
}
