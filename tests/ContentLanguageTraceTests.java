package cn.cxits.amenhancer;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/** Uses the production trace implementation; no Android, Apple, LSPosed or network. */
public final class ContentLanguageTraceTests {
    private static int checks;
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
        if(args.length!=0){System.out.println(ContentLanguageTrace.ref("resource","songs:fixture-catalog-101"));return;}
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
        marker("CONTENT_PRIVACY_DONE");
        String logs=HostRuntime.text();
        check(!logs.contains(raw)&&!logs.contains(secret)&&!logs.contains(title),"IDs, titles, credentials and throwable messages never reach sink");
        check(logs.contains("actual_language=unknown"),"missing response-language evidence remains unknown");
        check(logs.contains("root_cause=IllegalArgumentException"),"cause class retained without its message");
        check(logs.contains("/v1/catalog/{storefront}/songs/{resource}/syllable-lyrics"),"approved route template survives");
        check(logs.contains("stage=redacted")&&logs.contains("request=redacted")&&logs.contains("count=invalid"),"invalid typed values are explicit redactions");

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
        System.out.println("Content-language trace: "+checks+" assertions passed; production logger, synthetic sink, no host validation");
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
