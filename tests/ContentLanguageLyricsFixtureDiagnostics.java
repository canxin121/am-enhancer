package cn.cxits.amenhancer;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Test-only bounded event history; never captures document text or changes guards. */
public final class ContentLanguageLyricsFixtureDiagnostics {
    private static final ArrayDeque<String> history=new ArrayDeque<>();
    private static final long started=System.nanoTime();
    private static final AtomicLong sequence=new AtomicLong(),completedOverlaps=new AtomicLong();
    public static String ref(Object value){return value==null?"null":Integer.toHexString(System.identityHashCode(value));}
    public static void record(String event,String detail){
        String line=sequence.incrementAndGet()+" dt_us="+((System.nanoTime()-started)/1000)
            +" thread="+Thread.currentThread().getName()+" event="+event+" "+detail;
        synchronized(history){history.addLast(line);while(history.size()>220)history.removeFirst();}
    }
    public static void hook(Method method,Object owner,Object[] args,String phase){
        String name=method.getName();
        if(!name.equals("loadLyrics")&&!name.equals("onCleared")&&!name.equals("buildTimeRangeToLyricsMap"))return;
        String caller="unknown";
        for(StackTraceElement frame:Thread.currentThread().getStackTrace())
            if(frame.getClassName().startsWith("cn.cxits.amenhancer.ContentLanguageLyrics")
                &&!frame.getClassName().equals(ContentLanguageLyricsFixtureDiagnostics.class.getName())){
                caller=frame.getClassName().substring(frame.getClassName().lastIndexOf('.')+1)+"."+frame.getMethodName()+":"+frame.getLineNumber();break;
            }
        record("hook_"+phase,"method="+name+" vm="+ref(owner)+" arg="+ref(args.length==0?null:args[0])+" caller="+caller);
        if(phase.equals("after")&&name.equals("onCleared")&&Boolean.getBoolean("amenhancer.fixtureOverlapRefresh")
            &&com.apple.android.music.ttml.javanative.TTMLParser.TTMLParserNative.hasBlockedParse())overlapRefresh(owner);
    }
    private static void overlapRefresh(Object closing){
        try{
            Object survivingVm=null,survivingItem=null;
            synchronized(ContentLanguageLyricsHooks.class){
                for(Object owner:(List<?>)field(ContentLanguageLyricsHooks.class,"owners")){
                    Object vm=((WeakReference<?>)field(owner,"vm")).get(),item=((WeakReference<?>)field(owner,"item")).get();
                    if(vm!=null&&vm!=closing&&item!=null){survivingVm=vm;survivingItem=item;break;}
                }
            }
            if(survivingVm==null)throw new AssertionError("controlled refresh requires a separate live owner");
            final Object vm=survivingVm,item=survivingItem;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                try{
                    record("controlled_refresh","vm="+ref(vm)+" item="+ref(item));
                    Method load=(Method)field(ContentLanguageLyricsHooks.class,"loadMethod");
                    load.invoke(vm,item);
                    java.util.concurrent.ScheduledExecutorService worker=
                        (java.util.concurrent.ScheduledExecutorService)field(ContentLanguageLyricsHooks.class,"worker");
                    worker.submit(()->{}).get(3,java.util.concurrent.TimeUnit.SECONDS);
                    android.os.Handler.drain();
                    record("controlled_refresh_complete","vm="+ref(vm));completedOverlaps.incrementAndGet();
                }catch(Exception failure){throw new AssertionError("controlled refresh did not complete",failure);}
            });
        }catch(Exception failure){throw new AssertionError("cannot arrange controlled refresh",failure);}
    }
    private static Object field(Object object,String name)throws Exception{
        Class<?> type=object instanceof Class?(Class<?>)object:object.getClass();
        Field value=type.getDeclaredField(name);value.setAccessible(true);
        return value.get(object instanceof Class?null:object);
    }
    private static String guards() {
        try {
            synchronized(ContentLanguageLyricsHooks.class){
                long epoch=((AtomicLong)field(ContentLanguageLyricsHooks.class,"epoch")).get();
                StringBuilder result=new StringBuilder("epoch=").append(epoch)
                    .append(" state=").append(field(ContentLanguageLyricsHooks.class,"state"))
                    .append(" failure=").append(field(ContentLanguageLyricsHooks.class,"lastFailure"))
                    .append(" refreshing=").append(field(ContentLanguageLyricsHooks.class,"refreshing"));
                for(Object owner:(List<?>)field(ContentLanguageLyricsHooks.class,"owners")){
                    Object vm=((WeakReference<?>)field(owner,"vm")).get(),item=((WeakReference<?>)field(owner,"item")).get();
                    result.append(" [owner=").append(ref(owner)).append(" vm=").append(ref(vm))
                        .append(" item=").append(ref(item)).append(" generation=").append(field(owner,"generation"))
                        .append(" managed=").append(field(owner,"moduleManaged"));
                    if(vm instanceof com.apple.android.music.player.viewmodel.PlayerLyricsViewModel){
                        com.apple.android.music.player.viewmodel.PlayerLyricsViewModel model=(com.apple.android.music.player.viewmodel.PlayerLyricsViewModel)vm;
                        result.append(" host_item=").append(ref(model.fixtureCurrentPlaybackItem))
                            .append(" maps=").append(model.mapped).append(" original_loads=").append(model.originalLoads);
                    }
                    result.append(']');
                }
                return result.toString();
            }
        }catch(Exception error){return "snapshot_error="+error.getClass().getSimpleName();}
    }
    public static void dump(){
        record("guard_snapshot",guards());
        com.apple.android.music.ttml.javanative.model.SongInfo.SongInfoPtr last=
            com.apple.android.music.ttml.javanative.TTMLParser.TTMLParserNative.last;
        record("last_pointer","pointer="+ref(last)+" dead="+(last!=null&&last.dead));
        synchronized(history){for(String line:history)System.err.println("LYRICS_FIXTURE "+line);}
    }
    public static void main(String[] args)throws Exception{
        try { ContentLanguageLyricsTests.main(args);
            if(Boolean.getBoolean("amenhancer.fixtureOverlapRefresh")){
                if(completedOverlaps.get()!=1)throw new AssertionError("expected exactly one completed controlled refresh overlap");
                System.out.println("Controlled lyric refresh overlap: "+completedOverlaps.get()+" completed; exact closing-pointer release preserved");
            }
        }
        catch(Exception|AssertionError failure){dump();throw failure;}
        if(Boolean.getBoolean("amenhancer.fixtureTrace"))dump();
    }
}
