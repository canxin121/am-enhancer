package cn.cxits.amenhancer;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/** Uses the production trace implementation; no Android, Apple, LSPosed or network. */
public final class ContentLanguageTraceTests {
    private static int checks;
    private static final String FIXTURE_BUILD=String.join("",Collections.nCopies(64,"a"));
    private static final String FIXTURE_COMMIT=String.join("",Collections.nCopies(40,"b"));
    private static final class NestedFailure extends RuntimeException {NestedFailure(String message){super(message);}}
    private static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private static void await(String event)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!HostRuntime.contains(event)&&System.nanoTime()<deadline)Thread.sleep(2);
        check(HostRuntime.contains(event),"asynchronous sink receives "+event);
    }
    private static long number(String text,String key){
        Matcher matcher=Pattern.compile("(?:^| )"+key+"=([0-9]+)").matcher(text);
        if(!matcher.find())throw new AssertionError("Missing counter "+key);return Long.parseLong(matcher.group(1));
    }
    private static void marker(String name)throws Exception{
        ContentLanguageTrace.job("fixture-marker-"+name,1);ContentLanguageTrace.event(name,"stage","BARRIER");await(name);
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=0){
            if(args[0].equals("ref")){System.out.println(ContentLanguageTrace.ref("resource","songs:fixture-catalog-101"));return;}
            if(args[0].equals("critical-budget"))criticalBudget();
            else if(args[0].equals("critical-queue"))criticalQueue();
            else if(args[0].equals("latency-budget"))latencyBudget();
            else if(args[0].equals("lazy-fields"))lazyFields();
            else throw new AssertionError("Unknown isolated trace test");
            System.out.println("CRITICAL_TRACE_CHECKS="+checks);return;
        }
        check(ContentLanguageTrace.snapshot().contains(" build=unknown commit=unknown "),"unbound trace cannot claim an injected build");
        ContentLanguageTrace.bindInjectedBuild("invalid",FIXTURE_COMMIT);
        ContentLanguageTrace.bindInjectedBuild(FIXTURE_BUILD,"invalid");
        check(ContentLanguageTrace.snapshot().contains(" build=unknown commit=unknown "),"partial or malformed build binding stays unknown");
        ContentLanguageTrace.bindInjectedBuild(FIXTURE_BUILD,FIXTURE_COMMIT);
        ContentLanguageTrace.bindInjectedBuild(String.join("",Collections.nCopies(64,"c")),String.join("",Collections.nCopies(40,"d")));
        check(ContentLanguageTrace.snapshot().contains(" build="+FIXTURE_BUILD+" commit="+FIXTURE_COMMIT+" "),"first valid injected build binding is immutable");
        String raw="PRIVATE_RESOURCE_5685129",secret="PRIVATE_COOKIE_TOKEN_895128",title="PRIVATE_TITLE_369013";
        String ref=ContentLanguageTrace.ref("resource",raw);
        check(ref.matches("[a-f0-9]{24}"),"opaque resource ref has bounded form");
        check(ref.equals(ContentLanguageTrace.ref("resource",raw)),"same process resource correlation is stable");
        check(!ref.equals(ContentLanguageTrace.ref("job",raw)),"correlation kind is isolated");
        check(!ref.equals(ContentLanguageTrace.ref("resource",raw+"x")),"different resource is isolated");
        check(ContentLanguageTrace.ref("resource","").equals("none"),"empty resource has no invented identity");
        check(ContentLanguageTrace.ref("resource",String.join("",Collections.nCopies(5000,"x"))).equals("unavailable"),"oversized identifier is bounded");
        String parentRef=ContentLanguageTrace.ref("resource","songs:fixture-catalog-101");
        Process child=new ProcessBuilder(System.getProperty("java.home")+File.separator+"bin"+File.separator+"java","-cp",System.getProperty("java.class.path"),ContentLanguageTraceTests.class.getName(),"ref").redirectErrorStream(true).start();
        check(child.waitFor(10,TimeUnit.SECONDS),"cold JVM ref process terminates");
        BufferedReader reader=new BufferedReader(new InputStreamReader(child.getInputStream(),"UTF-8"));String cold=reader.readLine();
        check(child.exitValue()==0&&cold!=null&&cold.matches("[a-f0-9]{24}")&&!cold.equals(parentRef),"cold process uses independent random key");

        String url="https://amp-api.music.apple.com/v1/catalog/us/songs/"+raw+"/syllable-lyrics?access_token="+secret;
        check(ContentLanguageTrace.path(url).equals("/v1/catalog/{storefront}/songs/{resource}/syllable-lyrics"),"resource and query removed from lyric route");
        check(ContentLanguageTrace.path("/v1/me/library/playlists/i.private/tracks").equals("/v1/me/library/playlists/{resource}/tracks"),"library identity removed");
        check(ContentLanguageTrace.path("/v1/me/account/"+secret).equals("unknown"),"account route is not rendered");
        check(ContentLanguageTrace.path("invalid:"+secret).equals("unknown"),"unknown route does not echo input");
        check(ContentLanguageTrace.path("/v1/catalog/us/songs/123/"+secret).equals("unknown"),"unknown path suffix is not rendered");
        ContentLanguageTrace.policy(7,8,9,"zh-Hans");
        ContentLanguageTrace.event("CONTENT_TRACE_PRIVACY","resource",ref,"path",ContentLanguageTrace.path(url),"language","zh-Hans","title",title,"cookie",secret,"account",secret,"lyrics",title,"request",raw,"stage","https://private/"+secret,"count",secret,"actual_language","");
        ContentLanguageTrace.failure("FIXTURE_FAILURE",new RuntimeException(secret,new IllegalArgumentException("https://private/"+secret)));
        ContentLanguageTrace.failure("FIXTURE_NESTED",new NestedFailure(secret));
        ContentLanguageTrace.event("CONTENT_STAMP_OVERRIDE","build",String.join("",Collections.nCopies(64,"f")),"commit",String.join("",Collections.nCopies(40,"e")));
        marker("CONTENT_PRIVACY_DONE");
        String logs=HostRuntime.text();
        check(!logs.contains(raw)&&!logs.contains(secret)&&!logs.contains(title),"IDs, titles, credentials and throwable messages never reach sink");
        check(logs.contains("actual_language=unknown"),"missing response-language evidence remains unknown");
        check(logs.contains("root_cause=IllegalArgumentException"),"cause class retained without its message");
        check(logs.contains("cause_class=java.lang.RuntimeException")&&logs.contains("root_cause_class=java.lang.IllegalArgumentException"),"full exception owner and root types survive without message");
        check(logs.contains("cause_class=cn.cxits.amenhancer.ContentLanguageTraceTests$NestedFailure"),"nested class keeps its bounded JVM owner name");
        for(String line:HostRuntime.lines()){
            check(line.contains(" build="+FIXTURE_BUILD+" commit="+FIXTURE_COMMIT+" "),"each event is attributed to the explicit injected DEX binding");
            check(line.indexOf(" build=")==line.lastIndexOf(" build=")&&line.indexOf(" commit=")==line.lastIndexOf(" commit="),"event fields cannot replace the injected build prefix");
        }
        check(logs.contains("/v1/catalog/{storefront}/songs/{resource}/syllable-lyrics"),"approved route template survives");
        check(logs.contains("stage=redacted")&&logs.contains("request=redacted")&&logs.contains("count=invalid"),"invalid typed values are explicit redactions");

        String[] invalidClasses={"[Ljava.lang.Exception;","java/lang/Exception","java.lang.Exception:message","class with spaces",
            String.join(".",Collections.nCopies(17,"x")),String.join("",Collections.nCopies(161,"x")),
            "p.ghp_"+String.join("",Collections.nCopies(24,"a")),"p.github_pat_"+String.join("",Collections.nCopies(32,"a")),
            "eyJheader.payload.signature","p.AKIAABCDEFGHIJKLMNOP"};
        for(int i=0;i<invalidClasses.length;i++)ContentLanguageTrace.event("CONTENT_CLASS_REDACTION","count",Integer.toString(i),"cause_class",invalidClasses[i],"root_cause_class",invalidClasses[i]);
        ContentLanguageTrace.event("CONTENT_CLASS_VALID","cause_class","A8.b","root_cause_class","example.Outer$1");
        marker("CONTENT_CLASS_DONE");
        check(HostRuntime.count("CONTENT_CLASS_REDACTION ")==invalidClasses.length,"all rejected-class cases were actually emitted");
        for(String line:HostRuntime.lines())if(line.startsWith("CONTENT_CLASS_REDACTION "))
            check(line.contains("cause_class=redacted")&&line.contains("root_cause_class=redacted"),"class fields reject descriptors, messages, overlong/deep values and credential forms");
        check(HostRuntime.text().contains("cause_class=A8.b root_cause_class=example.Outer$1"),"short obfuscated and anonymous nested class names remain diagnosable");

        String giant=String.join("",Collections.nCopies(30000,"x"));
        ContentLanguageTrace.event("CONTENT_TRACE_BOUNDED","stage",giant,"language",giant,"path",giant,"at",giant);
        String[] many=new String[48];
        for(int i=0;i<many.length;i+=2){many[i]="at";many[i+1]=String.join("",Collections.nCopies(500,"a"));}
        ContentLanguageTrace.event("CONTENT_TRACE_FIELDS",many);
        marker("CONTENT_BOUNDS_DONE");
        for(String line:HostRuntime.lines())check(line.length()<2300,"every diagnostic record remains bounded before shared scrubber");

        ContentLanguageTrace.job("fixture-budget",10);
        for(int i=0;i<100;i++)ContentLanguageTrace.event("CONTENT_TRACE_FLOOD","count",Integer.toString(i));
        ContentLanguageTrace.flush();marker("CONTENT_FLOOD_DONE");
        check(HostRuntime.count("CONTENT_TRACE_FLOOD ")==32,"per-event budget limits detailed spam");
        check(HostRuntime.text().contains("CONTENT_TRACE_FLOOD:68"),"suppressed detail count is reported, not silently lost");
        ContentLanguageTrace.job("fixture-budget-next",11);ContentLanguageTrace.event("CONTENT_TRACE_FLOOD","count","101");
        marker("CONTENT_JOB_RESET_DONE");
        check(HostRuntime.count("CONTENT_TRACE_FLOOD ")==33,"new job reopens detail budget");
        ContentLanguageTrace.policy(8,12,10,"ja-JP");ContentLanguageTrace.event("CONTENT_TRACE_FLOOD","count","102");
        marker("CONTENT_POLICY_RESET_DONE");
        check(HostRuntime.count("CONTENT_TRACE_FLOOD ")==34,"policy change reopens detail budget");

        marker("CONTENT_ASYNC_BEFORE");
        int before=HostRuntime.size();HostRuntime.entered=new CountDownLatch(1);HostRuntime.block=new CountDownLatch(1);
        ContentLanguageTrace.event("CONTENT_ASYNC_BLOCK","stage","WRITER_ONLY");
        check(HostRuntime.entered.await(5,TimeUnit.SECONDS),"writer may be delayed independently of caller");
        for(int i=0;i<400;i++){if(i%20==0)ContentLanguageTrace.job("fixture-overflow-"+i,20+i);ContentLanguageTrace.event("CONTENT_ASYNC_BURST","count",Integer.toString(i));}
        check(number(ContentLanguageTrace.snapshot(),"queue_dropped")>0,"bounded output queue drops without blocking callers");
        HostRuntime.block.countDown();HostRuntime.block=null;
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(HostRuntime.size()<before+257&&System.nanoTime()<deadline)Thread.sleep(2);
        check(HostRuntime.size()>=before+257,"writer drains its bounded queue after recovery");
        ContentLanguageTrace.flush();marker("CONTENT_ASYNC_DONE");
        check(HostRuntime.text().contains("queue_dropped="),"queue loss is observable");
        for(String thread:HostRuntime.threads())check(thread.equals("AMEnhancer-language-trace"),"only trace writer calls the real sink");
        check(ContentLanguageTrace.currentJobRef().matches("[a-f0-9]{24}"),"capturable job reference is already hashed");
        isolated("critical-budget");isolated("critical-queue");isolated("latency-budget");isolated("lazy-fields");
        System.out.println("Content-language trace: "+checks+" assertions passed; production logger, synthetic sink, no host validation");
    }
    private static void awaitText(String text)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!HostRuntime.text().contains(text)&&System.nanoTime()<deadline)Thread.sleep(2);
        check(HostRuntime.text().contains(text),"asynchronous sink receives detail "+text);
    }
    private static void awaitDrain()throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while((number(ContentLanguageTrace.snapshot(),"queued")!=0||number(ContentLanguageTrace.snapshot(),"critical_queued")!=0)
                &&System.nanoTime()<deadline)Thread.sleep(2);
        check(number(ContentLanguageTrace.snapshot(),"queued")==0&&number(ContentLanguageTrace.snapshot(),"critical_queued")==0,
            "both bounded lanes drain after the sink recovers");
    }
    private static void isolated(String name)throws Exception{
        Process child=new ProcessBuilder(System.getProperty("java.home")+File.separator+"bin"+File.separator+"java","-cp",
            System.getProperty("java.class.path"),ContentLanguageTraceTests.class.getName(),name).redirectErrorStream(true).start();
        boolean finished=child.waitFor(25,TimeUnit.SECONDS);
        if(!finished)child.destroyForcibly();
        check(finished,"isolated critical diagnostics test terminates: "+name);
        BufferedReader input=new BufferedReader(new InputStreamReader(child.getInputStream(),"UTF-8"));StringBuilder output=new StringBuilder();String line;
        while((line=input.readLine())!=null)output.append(line).append('\n');
        check(child.exitValue()==0,"isolated critical diagnostics test passes: "+name+" "+output);
        Matcher reported=Pattern.compile("CRITICAL_TRACE_CHECKS=([0-9]+)").matcher(output);
        check(reported.find(),"isolated critical test reports its executed assertions");checks+=Integer.parseInt(reported.group(1));
    }
    private static void criticalBudget()throws Exception{
        ContentLanguageTrace.job("critical-budget",1);
        for(int type=0;type<6;type++)for(int i=0;i<40;i++)ContentLanguageTrace.event("CONTENT_NORMAL_BUDGET_"+type,"count",Integer.toString(i));
        long accepted=number(ContentLanguageTrace.snapshot(),"accepted");
        ContentLanguageTrace.event("CONTENT_NORMAL_BUDGET_EXHAUSTED","stage","MUST_BE_SUPPRESSED");
        check(number(ContentLanguageTrace.snapshot(),"accepted")==accepted,"ordinary global budget is exhausted before the failure");
        ContentLanguageTrace.failure("CRITICAL_BUDGET",new IllegalStateException("PRIVATE_BUDGET_DETAIL"));
        awaitText("stage=CRITICAL_BUDGET");
        check(HostRuntime.text().contains("at=cn.cxits.amenhancer.ContentLanguageTraceTests.criticalBudget:"),"failure stack survives the exhausted ordinary budget");
        check(!HostRuntime.text().contains("PRIVATE_BUDGET_DETAIL"),"critical frame does not reveal throwable text");
        for(int i=0;i<100;i++){
            ContentLanguageTrace.job("critical-flood-"+i,i+2);
            ContentLanguageTrace.policy(i+2,i+2,i+2,"zh-Hans");
            ContentLanguageTrace.failure("CRITICAL_FLOOD",new IllegalStateException("PRIVATE_FLOOD_DETAIL"));
        }
        String snapshot=ContentLanguageTrace.snapshot();
        check(number(snapshot,"critical_seen")==101,"critical seen counter includes suppressed attempts");
        check(number(snapshot,"critical_accepted")==16,"failure flood has its own sixteen-frame time budget");
        check(number(snapshot,"critical_suppressed")==85,"job and policy changes cannot reopen the failure time budget");
        ContentLanguageTrace.flush();awaitDrain();marker("CONTENT_CRITICAL_BUDGET_DONE");awaitText("critical_suppressed=85");
        check(HostRuntime.count("CONTENT_TRACE_FAILURE ")==16,"only the bounded accepted frames reach the sink");
        for(String thread:HostRuntime.threads())check(thread.equals("AMEnhancer-language-trace"),"critical frames and summaries are written only by the asynchronous sink worker");
    }
    private static void latencyBudget()throws Exception{
        ContentLanguageTrace.job("latency-budget",1);
        // Source begins and getter noise arrive before network completions.
        for(int i=0;i<40;i++)ContentLanguageTrace.event("CONTENT_SOURCE_AWAIT","stage","begin");
        for(int i=0;i<40;i++)ContentLanguageTrace.event("CONTENT_SOURCE_READ","stage","begin");
        for(int type=0;type<6;type++)for(int i=0;i<40;i++)ContentLanguageTrace.event("CONTENT_DISPLAY_NOISE_"+type,"count",Integer.toString(i));
        // Exhaust the bounded event-type table too. Late stages must not need
        // a new dynamic type slot to reach their reserved, bounded samples.
        for(int i=0;i<100;i++)ContentLanguageTrace.event("CONTENT_NOISE_TYPE_"+i,"count","1");
        long before=number(ContentLanguageTrace.snapshot(),"accepted");
        String[] stages={"queue_wait","cache_ready","source_verify","prefetch","fetch","activate","supplement","supplement_queue"};
        for(String stage:stages)for(int i=0;i<40;i++)ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage",stage,"duration_ms","7");
        for(String stage:new String[]{"joined","requested","prepared"})for(int i=0;i<40;i++)ContentLanguageTrace.event("CONTENT_VISIBLE_BATCH","stage",stage,"count","8");
        for(int i=0;i<40;i++){
            ContentLanguageTrace.event("CONTENT_SOURCE_AWAIT","stage","completed","duration_ms","9");
            ContentLanguageTrace.event("CONTENT_SOURCE_READ","stage","response_chars","duration_ms","9");
            ContentLanguageTrace.event("CONTENT_CACHE_RESTORED","duration_ms","9");
        }
        check(number(ContentLanguageTrace.snapshot(),"accepted")-before==48,"late latency stages retain their 48 reserved slots after display and source-begin noise");
        check(number(ContentLanguageTrace.snapshot(),"accepted")==160,"reserved latency slots remain inside the original 160 ordinary-record total");
        ContentLanguageTrace.event("CONTENT_VISIBLE_TIMING","stage","untrusted_stage");
        check(number(ContentLanguageTrace.snapshot(),"accepted")==160,"unknown stages cannot obtain another reserved slot");
        awaitDrain();
        for(String stage:stages){
            int count=0;for(String line:HostRuntime.lines())if(line.startsWith("CONTENT_VISIBLE_TIMING ")&&line.contains(" stage="+stage+" "))count++;
            check(count==3,"each timing phase keeps three samples even after earlier phase floods: "+stage);
        }
        for(String stage:new String[]{"joined","requested","prepared"}){
            int count=0;for(String line:HostRuntime.lines())if(line.startsWith("CONTENT_VISIBLE_BATCH ")&&line.contains(" stage="+stage+" "))count++;
            check(count==4,"each visible batch phase retains its own four samples: "+stage);
        }
        ContentLanguageTrace.failure("LATENCY_RESERVE_FAILURE",new IllegalStateException("PRIVATE_RESERVE_DETAIL"));
        awaitText("stage=LATENCY_RESERVE_FAILURE");check(number(ContentLanguageTrace.snapshot(),"critical_accepted")==1,"latency samples do not consume the independent failure budget");
    }
    private static void lazyFields()throws Exception{
        ContentLanguageTrace.job("lazy-fields",1);
        java.lang.reflect.Method lazy=ContentLanguageTrace.class.getDeclaredMethod("lazy",String.class,java.util.function.Supplier.class);
        java.util.concurrent.atomic.AtomicInteger built=new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.Supplier<String[]> fields=()->{built.incrementAndGet();return new String[]{"resource",ContentLanguageTrace.ref("resource","PRIVATE_LAZY_ID"),"request","PRIVATE_RAW_ID","stage","LAZY_PRIVACY"};};
        long beforeSeen=number(ContentLanguageTrace.snapshot(),"seen"),beforeAccepted=number(ContentLanguageTrace.snapshot(),"accepted");
        for(int i=0;i<100;i++)lazy.invoke(null,"CONTENT_LAZY_DISPLAY",fields);
        check(built.get()==32,"suppressed getter events never construct fields or reference hashes");
        check(number(ContentLanguageTrace.snapshot(),"seen")-beforeSeen==100,"lazy admission counts every attempted event exactly once");
        check(number(ContentLanguageTrace.snapshot(),"accepted")-beforeAccepted==32,"lazy admission cannot double-charge or exceed its per-event budget");
        lazy.invoke(null,"invalid",fields);check(built.get()==32,"invalid event names cannot invoke field producers");
        awaitText("stage=LAZY_PRIVACY");check(!HostRuntime.text().contains("PRIVATE_LAZY_ID")&&!HostRuntime.text().contains("PRIVATE_RAW_ID"),"lazy fields retain HMAC and typed privacy filtering");
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        Thread caller=new Thread(()->{try{lazy.invoke(null,"CONTENT_LAZY_SLOW",(java.util.function.Supplier<String[]>)(()->{
            entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            return new String[]{"stage","FIELDS_RELEASED"};}));}catch(Exception e){throw new AssertionError(e);}});
        caller.start();check(entered.await(2,TimeUnit.SECONDS),"admitted lazy producer starts synchronously on its caller");
        CountDownLatch independent=new CountDownLatch(1);
        Thread other=new Thread(()->{ContentLanguageTrace.event("CONTENT_LAZY_INDEPENDENT","stage","MONITOR_FREE");independent.countDown();});
        other.start();
        try{check(independent.await(2,TimeUnit.SECONDS),"another producer returns while the first field producer remains blocked");awaitText("stage=MONITOR_FREE");}
        finally{release.countDown();caller.join(3000);other.join(3000);}
        check(!caller.isAlive(),"slow field producer cannot retain the trace budget/reference monitor");
    }
    private static void criticalQueue()throws Exception{
        HostRuntime.entered=new CountDownLatch(1);HostRuntime.block=new CountDownLatch(1);
        ContentLanguageTrace.event("CONTENT_CRITICAL_SINK_BLOCK","stage","WRITER_ONLY");
        check(HostRuntime.entered.await(5,TimeUnit.SECONDS),"critical test holds only the sink worker");
        for(int i=0;i<400;i++){
            if(i%20==0)ContentLanguageTrace.job("critical-backlog-"+i,i);
            ContentLanguageTrace.event("CONTENT_NORMAL_BACKLOG","count",Integer.toString(i));
        }
        check(number(ContentLanguageTrace.snapshot(),"queue_dropped")>0,"ordinary queue is full before critical frames arrive");
        ContentLanguageTrace.failure("CRITICAL_QUEUE_FIRST",new IllegalStateException("PRIVATE_QUEUE_DETAIL"));
        for(int i=0;i<39;i++)ContentLanguageTrace.failure("CRITICAL_QUEUE_FLOOD",new IllegalStateException("PRIVATE_QUEUE_DETAIL"));
        check(HostRuntime.size()==0,"critical producers return while the sink is still blocked");
        check(number(ContentLanguageTrace.snapshot(),"critical_accepted")==16,"first blocked-window failure flood is bounded");
        check(number(ContentLanguageTrace.snapshot(),"critical_queued")==16,"critical frames have reserved bounded capacity beside the full normal queue");
        // Cross one real production window while holding the sink. This exercises
        // actual queue overflow instead of a test-only reset of the limiter.
        Thread.sleep(5100);
        for(int i=0;i<100;i++)ContentLanguageTrace.failure("CRITICAL_QUEUE_SECOND_WINDOW",new IllegalStateException("PRIVATE_QUEUE_DETAIL"));
        String snapshot=ContentLanguageTrace.snapshot();
        check(number(snapshot,"critical_accepted")==32,"a later real window permits only another bounded batch");
        check(number(snapshot,"critical_queue_dropped")==16,"critical queue overflow is counted instead of growing or blocking");
        check(number(snapshot,"critical_queued")==16,"critical queue stays bounded through repeated failure floods");
        ContentLanguageTrace.flush();
        HostRuntime.block.countDown();HostRuntime.block=null;
        awaitText("stage=CRITICAL_QUEUE_FIRST");awaitText("critical_queue_dropped=16");awaitDrain();marker("CONTENT_CRITICAL_QUEUE_DONE");
        List<String> rows=HostRuntime.lines();int firstFailure=-1,firstBacklog=-1;
        for(int i=0;i<rows.size();i++){
            if(firstFailure<0&&rows.get(i).startsWith("CONTENT_TRACE_FAILURE "))firstFailure=i;
            if(firstBacklog<0&&(rows.get(i).startsWith("CONTENT_NORMAL_BACKLOG ")||rows.get(i).startsWith("CONTENT_JOB_CONTEXT ")))firstBacklog=i;
        }
        check(firstFailure>0&&firstBacklog>firstFailure,"reserved failure frame reaches the sink ahead of the queued ordinary backlog");
        check(HostRuntime.text().contains("at=cn.cxits.amenhancer.ContentLanguageTraceTests.criticalQueue:"),"backpressure preserves an accepted failure stack");
        check(HostRuntime.count("CONTENT_TRACE_FAILURE ")==16,"only accepted non-dropped critical frames are delivered");
        check(number(ContentLanguageTrace.snapshot(),"critical_suppressed")==108,"all over-budget failure attempts remain observable");
        check(!HostRuntime.text().contains("PRIVATE_QUEUE_DETAIL"),"priority diagnostics retain privacy under backpressure");
        for(String thread:HostRuntime.threads())check(thread.equals("AMEnhancer-language-trace"),"queue-pressure recovery never writes from callback threads");
    }
}
final class HostRuntime {
    private static final List<String> rows=new ArrayList<>(),writers=new ArrayList<>();
    static volatile CountDownLatch entered,block;
    static void log(String event,String detail){
        CountDownLatch paused=block;
        if(paused!=null)try{entered.countDown();paused.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        synchronized(rows){rows.add(event+" "+detail);writers.add(Thread.currentThread().getName());}
    }
    static boolean contains(String event){synchronized(rows){for(String row:rows)if(row.startsWith(event+" "))return true;return false;}}
    static int count(String prefix){synchronized(rows){int n=0;for(String row:rows)if(row.startsWith(prefix))n++;return n;}}
    static int size(){synchronized(rows){return rows.size();}}
    static String text(){synchronized(rows){return String.join("\n",rows);}}
    static List<String> lines(){synchronized(rows){return new ArrayList<>(rows);}}
    static List<String> threads(){synchronized(rows){return new ArrayList<>(new HashSet<>(writers));}}
}
