package cn.cxits.amenhancer;

import android.os.Bundle;
import android.os.Handler;
import com.apple.android.music.model.PlaybackItem;
import com.apple.android.music.model.Song;
import com.apple.android.music.player.viewmodel.PlayerLyricsViewModel;
import com.apple.android.music.ttml.javanative.model.SongInfo;
import de.robv.android.xposed.XposedBridge;
import java.io.File;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Force GC between load enqueue and its worker read. This tests fixture host
 * ownership without replacing the production weak-reference or account guards.
 */
public final class ContentLanguageLyricsOwnershipTests {
    private static int checks;
    private static final Method load;
    static {
        try { load=PlayerLyricsViewModel.class.getMethod("loadLyrics",PlaybackItem.class); }
        catch(Exception e){throw new ExceptionInInitializerError(e);}
    }
    private static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private static Object privateTestMethod(String name,Class<?>[] signature,Object...args)throws Exception{
        Method method=ContentLanguageLyricsTests.class.getDeclaredMethod(name,signature);method.setAccessible(true);return method.invoke(null,args);
    }
    private static String privateTestString(String name)throws Exception{
        Field field=ContentLanguageLyricsTests.class.getDeclaredField(name);field.setAccessible(true);return (String)field.get(null);
    }
    private static WeakReference<Song> beginTemporary(PlayerLyricsViewModel vm)throws Exception{
        Song item=new Song();XposedBridge.invoke(load,vm,item);return new WeakReference<>(item);
    }
    private static WeakReference<Object> witness(ReferenceQueue<Object> queue){return new WeakReference<>(new Object(),queue);}
    private static void forceObservedCollection()throws Exception{
        ReferenceQueue<Object> queue=new ReferenceQueue<>();WeakReference<Object> witness=witness(queue);
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        boolean collected=false;
        while(!collected&&System.nanoTime()<deadline){
            System.gc();collected=queue.remove(100)!=null;
        }
        check(collected&&witness.get()==null,"a witness confirms an actual GC occurred during the blocked worker interval");
    }
    private static final class WorkerGate implements AutoCloseable {
        final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        final ScheduledExecutorService worker;
        WorkerGate(ScheduledExecutorService worker)throws Exception{
            this.worker=worker;
            worker.execute(()->{entered.countDown();try{if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("worker gate timed out");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}});
            check(entered.await(5,TimeUnit.SECONDS),"fixture controls the worker before loading a temporary playback item");
        }
        void finish()throws Exception{
            release.countDown();
            // FIFO worker completion gives a happens-before edge for parser work.
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);Handler.drain();
        }
        public void close(){release.countDown();}
    }
    public static void main(String[] args)throws Exception{
        boolean expectUnowned=args.length>1&&args[1].equals("--expect-unowned");
        String account=privateTestString("ACCOUNT");
        File root=new File(args[0]);
        ContentLanguageLyricsHooks.install(ContentLanguageLyricsOwnershipTests.class.getClassLoader());
        ContentLanguageLyricsHooks.onConfig((Bundle)privateTestMethod("config",new Class<?>[]{long.class,String.class,String.class},1L,"fr-FR","host"));
        ContentLanguageLyricsHooks.ready(root,account,10);
        privateTestMethod("response",new Class<?>[]{String.class,String.class,String.class,String.class,String.class},
            "good","123","syllable-lyrics",privateTestString("RAW"),privateTestString("LOCALIZED"));
        ContentLanguageCache.Item item=(ContentLanguageCache.Item)privateTestMethod("item",new Class<?>[0]);
        ContentLanguageCache.Ticket ticket=new ContentLanguageCache.Ticket(account,"en-US",1,"ownership-test");
        check(ContentLanguageLyricsHooks.rebuild(new ContentLanguageHostSource(),item,false,true,t->true,ticket)==ContentLanguageCache.Outcome.VERIFIED,"setup caches actual fixture material through the production rebuild path");
        Field field=ContentLanguageLyricsHooks.class.getDeclaredField("worker");field.setAccessible(true);
        ScheduledExecutorService worker=(ScheduledExecutorService)field.get(null);
        PlayerLyricsViewModel vm=new PlayerLyricsViewModel();
        AtomicReference<SongInfo.SongInfoPtr> refused=new AtomicReference<>();
        vm.lyrics.beforeSet=value->{refused.set((SongInfo.SongInfoPtr)((kotlin.Pair<?,?>)value).getFirst());ContentLanguageLyricsHooks.invalidateAccount();};
        try(WorkerGate gate=new WorkerGate(worker)){
            WeakReference<Song> temporary=beginTemporary(vm);
            forceObservedCollection();
            boolean retained=temporary.get()!=null;
            check(retained!=expectUnowned,expectUnowned?"legacy fixture loses its temporary playback item under GC":"fixture host retains its current playback item while the ViewModel is alive");
            gate.finish();
            if(expectUnowned){
                check(refused.get()==null,"production weak-owner guard correctly cancels the unowned legacy fixture before publication");
                System.out.println("Legacy lyric fixture reproduction: GC collected temporary item; publication callback unreachable; production guard preserved");
                return;
            }
            // Native lyric publication posts to the main Handler. The worker's
            // FIFO completion does not imply the main callback was already
            // dispatched at the exact instant Handler.drain() ran. Wait for
            // the observed setter, not a race between two fixture threads.
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while(refused.get()==null&&System.nanoTime()<deadline){
                Handler.drain();Thread.sleep(5);
            }
            Handler.drain();
            check(refused.get()!=null,"account-change test reaches the real publication setter after forced GC");
            check(vm.lyrics.value==null,"account invalidation still rejects publication");
            check(refused.get().dead,"rejected publication still releases the untransferred native pointer");
        }
        ContentLanguageLyricsHooks.ready(root,account,10);
        PlayerLyricsViewModel closing=new PlayerLyricsViewModel();
        try(WorkerGate gate=new WorkerGate(worker)){
            WeakReference<Song> temporary=beginTemporary(closing);
            XposedBridge.invoke(PlayerLyricsViewModel.class.getMethod("onCleared"),closing);
            forceObservedCollection();
            check(temporary.get()==null,"onCleared releases fixture host ownership, so this fix does not retain dead ViewModels");
            gate.finish();
            check(closing.lyrics.value==null,"cleared ViewModel receives no delayed pointer");
        }
        System.out.println("Content lyric ownership fixtures: "+checks+" assertions; forced GC and worker gates; no host validation");
    }
}
