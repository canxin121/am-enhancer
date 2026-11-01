package cn.cxits.amenhancer;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Bounded diagnostics through the existing host log sink; no content or credentials. */
final class ContentLanguageTrace {
    private static final Object lock = new Object();
    private static final long WINDOW = TimeUnit.SECONDS.toNanos(5);
    private static final int EVENT_LIMIT = 32, GLOBAL_LIMIT = 160, MAX_EVENTS = 96;
    // These 48 slots are part of the existing 160-record ordinary budget.
    // Each fixed late stage has its own small share, so early display/queue
    // noise cannot hide fetch, publication or supplemental latency.
    private static final String[] TIMING_STAGES={"queue_wait","cache_ready","source_verify","prefetch","fetch","activate","supplement","supplement_queue"};
    private static final String[] BATCH_STAGES={"joined","requested","prepared"};
    private static final int LATENCY_RESERVE=48;
    private static final int[] latencyWindows=new int[14];
    private static final Set<String> latencyEvents=set("CONTENT_VISIBLE_TIMING","CONTENT_VISIBLE_BATCH","CONTENT_SOURCE_AWAIT","CONTENT_SOURCE_READ","CONTENT_CACHE_RESTORED");
    private static final String FAILURE_EVENT = "CONTENT_TRACE_FAILURE";
    private static final int CRITICAL_LIMIT = 16, CRITICAL_QUEUE_LIMIT = 16;
    // Failures retain their own wall-time budget even when a new policy/job
    // reopens ordinary detail sampling. Neither lane promises lossless delivery.
    private static final Counter criticalCounter = new Counter();
    private static long criticalWindowStart = System.nanoTime();
    private static final byte[] key = new byte[32];
    private static final String session;
    private static final Map<String,Counter> counters = new LinkedHashMap<>();
    private static final Map<String,String> references = new LinkedHashMap<>(128,0.75f,true);
    private static final ArrayBlockingQueue<Record> output = new ArrayBlockingQueue<>(256);
    private static final ArrayBlockingQueue<Record> criticalOutput = new ArrayBlockingQueue<>(CRITICAL_QUEUE_LIMIT);
    // This single coalesced slot contains cumulative loss counts, never frames.
    private static final AtomicReference<Record> criticalSummary = new AtomicReference<>();
    // One cumulative frame may replace an older pending frame. This is
    // independent of ordinary trace sampling, never an unbounded queue.
    private static final String PERFORMANCE_EVENT = "CONTENT_PERFORMANCE_SNAPSHOT";
    private static final AtomicReference<Record> performanceSummary = new AtomicReference<>();
    private static final Semaphore available = new Semaphore(0);
    private static final AtomicLong delivered = new AtomicLong(), sinkFailures = new AtomicLong(), queueDropped = new AtomicLong(), pendingQueueDrops = new AtomicLong();
    private static final AtomicLong criticalDelivered = new AtomicLong(), criticalSinkFailures = new AtomicLong(), criticalQueueDropped = new AtomicLong();
    private static final class Record { final String event, detail; Record(String event,String detail){this.event=event;this.detail=detail;} }
    private static final Set<String> tokens = set("stage","reason","state","action","scope","source","outcome","type","field","profile","method","cause","root_cause","owner","selection");
    private static final Set<String> numbers = set("revision","epoch","display_epoch","scope_revision","account_generation","duration_ms","count","total","loaded","conflicts","scanned","processed","verified","responses","gaps","failed","lyric_failed","metadata_failed","pending","queued","coalesced","rejected","bytes","quota","attempt","phase","page","offset","limit","http_status","l_count","query_count","changed_mask","baseline_mask","status_code","native_selections","translation_count","script_count","pronunciation_count");
    private static final Set<String> flags = set("ready","audited","permitted","current","complete","force","wifi_only","network","network_required","network_allowed","observed","cache_hit","downloaded","preserved","identity_match","baseline_match","changed","marker","body","eligible","closed","namespace_ready","final_ready","translation_available","script_available","pronunciation_available","visual_verified","server_verified","offline");
    private static final Set<String> languages = set("language","requested_language","negotiated_language","actual_language","prior_language","final_language","lyrics_language","script_language");
    private static final Set<String> refs = set("request","resource","job_ref","cursor","model");
    private static long revision=-1,epoch,displayEpoch,windowStart=System.nanoTime(),seen,emitted,suppressed;
    private static int windowEmitted,ordinaryWindowEmitted;
    private static String selectedLanguage="original",job="none";
    private static String injectedBuild="unknown",injectedCommit="unknown";
    private static final Pattern eventName=Pattern.compile("CONTENT_[A-Z0-9_]{1,48}"),
        refKind=Pattern.compile("[A-Za-z_]{1,24}"),buildId=Pattern.compile("[a-f0-9]{64}"),commitId=Pattern.compile("[a-f0-9]{40}"),
        className=Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*){0,15}"),
        storefront=Pattern.compile("[a-z]{2}"),routeStorefront=Pattern.compile("[a-zA-Z]{2}"),
        number=Pattern.compile("-?[0-9]{1,20}"),token=Pattern.compile("[A-Za-z0-9_.-]{1,96}"),
        reference=Pattern.compile("[a-f0-9]{24}|none|unavailable"),stack=Pattern.compile("[A-Za-z0-9_.$:<>-]+"),
        languageTag=Pattern.compile("[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8}){0,5}"),
        storefrontPath=Pattern.compile("/v1/storefronts(?:/[a-zA-Z]{2})?"),
        catalogPath=Pattern.compile("/v1/(?:catalog/\\{storefront\\}|me/library|storefronts)(?:/(?:songs|albums|artists|playlists|search|charts|recommendations|tracks|equivalents|syllable-lyrics|lyrics|\\{resource\\}|\\{storefront\\}))*"),
        editorialPath=Pattern.compile("/v1/editorial/\\{storefront\\}/(?:groupings(?:/\\{resource\\})?|editorial-items|(?:rooms|multirooms|multiplex)/\\{resource\\})");
    private static final Set<String> resourceRoutes=set("songs","albums","artists","playlists"),
        relationshipRoutes=set("tracks","albums","artists","songs","equivalents","syllable-lyrics","lyrics"),
        catalogRoutes=set("search","charts","recommendations"),editorialCollections=set("groupings","editorial-items"),
        editorialResources=set("groupings","rooms","multirooms","multiplex");
    private static final Pattern credentialShape=Pattern.compile(
        "(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{30,}|"
        +"eyJ[A-Za-z0-9_-]*\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+|"
        +"sk-(?:proj-)?[A-Za-z0-9_-]{16,}|(?:sk|rk)_(?:live|test)_[A-Za-z0-9]{12,}|"
        +"xox[baprs]-[A-Za-z0-9-]{10,}|AIza[A-Za-z0-9_-]{25,}|"
        +"(?:AKIA|ASIA)[A-Z0-9]{16}|MII[A-Za-z0-9+/=]{40,}|"
        +"-{3,}BEGIN|(?:^|[^A-Za-z])Bearer(?:$|[._:-]))",Pattern.CASE_INSENSITIVE);
    private static boolean timerStarted;
    static {
        SecureRandom random=new SecureRandom();random.nextBytes(key);
        byte[] nonce=new byte[8];random.nextBytes(nonce);session=hex(nonce,nonce.length);
        // Keep the reserved types reachable even if unrelated types fill the
        // bounded process-lifetime event map before a late request completes.
        for(String name:latencyEvents)counters.put(name,new Counter());
    }
    private ContentLanguageTrace() {}
    private static Set<String> set(String... values){return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(values)));}
    private static final class Counter {long seen,emitted,suppressed,pending;int window;}

    /** Called once by this injected DEX's install boundary, never from installed assets/provider state. */
    static void bindInjectedBuild(String build,String commit){
        synchronized(lock){
            if(!injectedBuild.equals("unknown"))return;
            if(build==null||commit==null||!buildId.matcher(build).matches()||!commitId.matcher(commit).matches())return;
            injectedBuild=build;injectedCommit=commit;
        }
    }

    static String processInstance(){return session;}
    static void offerPerformance(String detail){
        if(detail==null||detail.length()>2800||detail.indexOf('\n')>=0||detail.indexOf('\r')>=0)return;
        synchronized(lock){startTimer();}
        if(performanceSummary.getAndSet(new Record(PERFORMANCE_EVENT,detail))==null)available.release();
    }

    /** Unknown fields are discarded. Invalid values become fixed markers. */
    static void event(String name,String... fields){
        event(name,fields,null);
    }
    /** Display getters need not construct IDs or hashes for a suppressed event.
     * The supplier runs synchronously only after admission, never on the sink
     * thread; its result still passes the identical privacy filter. */
    static void lazy(String name,Supplier<String[]> fields){
        event(name,null,fields);
    }
    private static void event(String name,String[] fields,Supplier<String[]> deferredFields){
        try{
            if(name==null||!eventName.matcher(name).matches())return;
            String context;boolean critical=FAILURE_EVENT.equals(name);
            int latency=latencySlot(name,fields);
            synchronized(lock){
                startTimer();long now=System.nanoTime();if(now-windowStart>=WINDOW)resetWindow(now);
                Counter c;
                if(critical){
                    if(now-criticalWindowStart>=WINDOW){criticalWindowStart=now;criticalCounter.window=0;}
                    c=criticalCounter;
                }else{
                    c=counters.get(name);
                    if(c==null){if(counters.size()>=MAX_EVENTS){suppressed++;return;}c=new Counter();counters.put(name,c);}
                }
                c.seen++;seen++;
                boolean limited=critical?c.window>=CRITICAL_LIMIT:windowEmitted>=GLOBAL_LIMIT
                    ||(latency>=0?latencyWindows[latency]>=(latency<TIMING_STAGES.length?3:4)
                        :c.window>=EVENT_LIMIT||ordinaryWindowEmitted>=GLOBAL_LIMIT-LATENCY_RESERVE);
                if(limited){c.suppressed++;c.pending++;suppressed++;return;}
                c.window++;c.emitted++;emitted++;
                if(!critical){windowEmitted++;if(latency>=0)latencyWindows[latency]++;else ordinaryWindowEmitted++;}
                context=prefix();
            }
            // Formatting and optional HMAC reference construction cannot hold
            // the budget/reference monitor while another getter waits for it.
            if(deferredFields!=null)fields=deferredFields.get();
            StringBuilder text=new StringBuilder(context);
            for(int i=0;fields!=null&&i+1<fields.length&&i<48;i+=2){
                String value=field(fields[i],fields[i+1]);
                if(value!=null){
                    if(text.length()+fields[i].length()+value.length()+2>2048){text.append(" fields_truncated=true");break;}
                    text.append(' ').append(fields[i]).append('=').append(value);
                }
            }
            publish(name,text.toString());
        }catch(Exception ignored){/* Logging never changes a host operation. */}
    }
    private static int latencySlot(String name,String[] fields){
        if(!latencyEvents.contains(name))return -1;
        if(name.equals("CONTENT_CACHE_RESTORED"))return 13;
        String stage=null;
        for(int i=0;fields!=null&&i+1<fields.length&&i<48;i+=2)if("stage".equals(fields[i])){stage=fields[i+1];break;}
        if(stage==null)return -1;
        if(name.equals("CONTENT_VISIBLE_TIMING")){
            for(int i=0;i<TIMING_STAGES.length;i++)if(TIMING_STAGES[i].equals(stage))return i;
        }else if(name.equals("CONTENT_VISIBLE_BATCH")){
            for(int i=0;i<BATCH_STAGES.length;i++)if(BATCH_STAGES[i].equals(stage))return TIMING_STAGES.length+i;
        }else if(name.equals("CONTENT_SOURCE_AWAIT")&&stage.equals("completed"))return 11;
        else if(name.equals("CONTENT_SOURCE_READ")&&stage.equals("response_chars"))return 12;
        return -1;
    }
    static void failure(String stage,Throwable error,String... fields){
        try {
        Throwable root=error;
        for(int i=0;i<5&&root!=null&&root.getCause()!=null&&root.getCause()!=root;i++)root=root.getCause();
        ArrayList<String> values=new ArrayList<>(Arrays.asList("stage",stage,"cause",error==null?"Unknown":error.getClass().getSimpleName(),"root_cause",root==null?"Unknown":root.getClass().getSimpleName(),
            "cause_class",error==null?"unknown":error.getClass().getName(),"root_cause_class",root==null?"unknown":root.getClass().getName()));
        if(root!=null){
            StringBuilder at=new StringBuilder();StackTraceElement[] frames=root.getStackTrace();
            for(int i=0;i<Math.min(frames.length,4);i++){if(i!=0)at.append('>');at.append(frames[i].getClassName()).append('.').append(frames[i].getMethodName()).append(':').append(frames[i].getLineNumber());}
            values.add("at");values.add(at.toString());
        }
        if(fields!=null)values.addAll(Arrays.asList(fields));
        event("CONTENT_TRACE_FAILURE",values.toArray(new String[0]));
        } catch(Exception ignored) { event("CONTENT_TRACE_FAILURE","stage",stage,"cause","DIAGNOSTIC_FAILURE"); }
    }
    static void policy(long nextRevision,long nextEpoch,long nextDisplayEpoch,String language){
        flush();
        synchronized(lock){revision=nextRevision;epoch=nextEpoch;displayEpoch=nextDisplayEpoch;selectedLanguage=tag(language);job="none";resetWindow(System.nanoTime());}
        event("CONTENT_POLICY_OBSERVED","language",language);
    }
    static void job(String jobId,long nextEpoch){
        flush();
        synchronized(lock){job=ref("job",jobId);epoch=nextEpoch;resetWindow(System.nanoTime());}
        event("CONTENT_JOB_CONTEXT","job_ref",ref("job",jobId));
    }
    /** A new random HMAC key per injected process prevents persistent ID correlation. */
    static String ref(String kind,String identity){
        if(identity==null||identity.isEmpty())return "none";
        try{
            if(kind==null||!refKind.matcher(kind).matches()||identity.length()>4096)return "unavailable";
            String input=kind+"\n"+identity;
            synchronized(lock){String cached=references.get(input);if(cached!=null)return cached;}
            Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));
            String hashed=hex(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)),12);
            synchronized(lock){if(references.size()>=512)references.remove(references.keySet().iterator().next());references.put(input,hashed);}
            return hashed;
        }catch(Exception ignored){return "unavailable";}
    }
    /** Only fixed route components survive. IDs, query strings and unknown paths never do. */
    static String path(String rawUrl){
        try{
            if(rawUrl==null||rawUrl.length()>8192)return "unknown";
            String p=new URI(rawUrl).getRawPath();if(p==null)return "unknown";
            if(p.equals("/v1/me/storefront"))return p;
            if(storefrontPath.matcher(p).matches())return "/v1/storefronts/{storefront}";
            String[] parts=p.split("/");
            if(parts.length>=5&&parts[1].equals("v1")&&parts[2].equals("catalog")&&routeStorefront.matcher(parts[3]).matches()){
                String type=parts[4];
                if(resourceRoutes.contains(type)){
                    if(parts.length==5)return "/v1/catalog/{storefront}/"+type;
                    if(parts.length==6)return "/v1/catalog/{storefront}/"+type+"/{resource}";
                    if(parts.length==7&&relationshipRoutes.contains(parts[6]))
                        return "/v1/catalog/{storefront}/"+type+"/{resource}/"+parts[6];
                }
                if(parts.length==5&&catalogRoutes.contains(type))return "/v1/catalog/{storefront}/"+type;
            }
            if(parts.length>=5&&parts[1].equals("v1")&&parts[2].equals("editorial")&&routeStorefront.matcher(parts[3]).matches()){
                String type=parts[4];
                if(parts.length==5&&editorialCollections.contains(type))return "/v1/editorial/{storefront}/"+type;
                if(parts.length==6&&editorialResources.contains(type))return "/v1/editorial/{storefront}/"+type+"/{resource}";
            }
            if(parts.length>=5&&parts[1].equals("v1")&&parts[2].equals("me")&&parts[3].equals("library")&&resourceRoutes.contains(parts[4])){
                if(parts.length==5)return "/v1/me/library/"+parts[4];
                if(parts.length==6)return "/v1/me/library/"+parts[4]+"/{resource}";
                if(parts.length==7&&parts[6].equals("tracks"))return "/v1/me/library/"+parts[4]+"/{resource}/tracks";
            }
        }catch(Exception ignored){}
        return "unknown";
    }
    static String currentJobRef(){synchronized(lock){return job;}}
    static String snapshot(){synchronized(lock){int types=criticalCounter.seen==0?0:1;for(Counter c:counters.values())if(c.seen!=0)types++;return prefix()+" seen="+seen+" accepted="+emitted+" delivered="+delivered.get()+" suppressed="+suppressed+" queue_dropped="+queueDropped.get()+" sink_failures="+sinkFailures.get()+criticalCounts()+" queued="+output.size()+" critical_queued="+criticalOutput.size()+" event_types="+types;}}
    /** Caller holds lock; these counters span policies/jobs for this process. */
    private static String criticalCounts(){return " critical_seen="+criticalCounter.seen+" critical_accepted="+criticalCounter.emitted
        +" critical_delivered="+criticalDelivered.get()+" critical_suppressed="+criticalCounter.suppressed
        +" critical_queue_dropped="+criticalQueueDropped.get()+" critical_sink_failures="+criticalSinkFailures.get();}
    static void flush(){
        ArrayList<String> summaries=new ArrayList<>();Record criticalLoss=null;
        synchronized(lock){
            StringBuilder drops=new StringBuilder();
            for(Map.Entry<String,Counter> e:counters.entrySet()){
                if(e.getValue().pending==0)continue;
                if(drops.length()>1600){summaries.add(prefix()+" suppressed_by_event="+drops);drops.setLength(0);}
                if(drops.length()!=0)drops.append(',');
                drops.append(e.getKey()).append(':').append(e.getValue().pending);e.getValue().pending=0;
            }
            if(drops.length()!=0)summaries.add(prefix()+" suppressed_by_event="+drops);
            long lost=pendingQueueDrops.getAndSet(0);
            if(lost>0)summaries.add(prefix()+" queue_dropped="+lost+" sink_failures="+sinkFailures.get());
            if(criticalCounter.suppressed!=0||criticalQueueDropped.get()!=0||criticalSinkFailures.get()!=0)
                criticalLoss=new Record("CONTENT_TRACE_SUPPRESSED",prefix()+" counters=process_total"+criticalCounts());
            criticalCounter.pending=0;
        }
        for(String detail:summaries)publish("CONTENT_TRACE_SUPPRESSED",detail);
        // Repeated flushes replace this one bounded slot with newer cumulative
        // counts. A full ordinary queue cannot consume the failure reserve or
        // erase loss reporting. Sink/process failure may still lose records.
        if(criticalLoss!=null&&criticalSummary.getAndSet(criticalLoss)==null)available.release();
    }
    private static void publish(String event,String detail){
        boolean critical=FAILURE_EVENT.equals(event);
        if((critical?criticalOutput:output).offer(new Record(event,detail)))available.release();
        else{queueDropped.incrementAndGet();pendingQueueDrops.incrementAndGet();if(critical)criticalQueueDropped.incrementAndGet();}
    }
    private static void startTimer(){
        if(timerStarted)return;timerStarted=true;
        Thread writer=new Thread(()->{
            long lastSummary=System.nanoTime();int urgentBurst=0;boolean ordinaryDue=false;
            while(true){
                try{
                    if(available.tryAcquire(10,TimeUnit.SECONDS)){
                        Record record=null;
                        // Prioritize failure frames while making bounded room for
                        // their loss summary and ordinary diagnostics after a burst.
                        if(urgentBurst>=4){
                            record=criticalSummary.getAndSet(null);ordinaryDue=record!=null;
                            if(record==null)record=performanceSummary.getAndSet(null);
                            if(record==null)record=output.poll();urgentBurst=0;
                        }
                        if(record==null&&ordinaryDue){record=output.poll();ordinaryDue=false;}
                        if(record==null){
                            record=criticalOutput.poll();
                            if(record!=null)urgentBurst++;
                            else{record=criticalSummary.getAndSet(null);if(record==null)record=performanceSummary.getAndSet(null);if(record==null)record=output.poll();urgentBurst=0;}
                        }
                        if(record!=null)try{
                            HostRuntime.log(record.event,record.detail);
                            if(!PERFORMANCE_EVENT.equals(record.event))delivered.incrementAndGet();
                            if(FAILURE_EVENT.equals(record.event))criticalDelivered.incrementAndGet();
                        }catch(Exception ignored){if(!PERFORMANCE_EVENT.equals(record.event))sinkFailures.incrementAndGet();if(FAILURE_EVENT.equals(record.event))criticalSinkFailures.incrementAndGet();}
                    }
                    long now=System.nanoTime();if(now-lastSummary>=TimeUnit.SECONDS.toNanos(10)){lastSummary=now;flush();}
                }catch(InterruptedException stopped){Thread.currentThread().interrupt();return;}
                catch(Exception ignored){sinkFailures.incrementAndGet();}
            }
        },"AMEnhancer-language-trace");
        writer.setDaemon(true);writer.start();
    }
    private static void resetWindow(long now){windowStart=now;windowEmitted=0;ordinaryWindowEmitted=0;Arrays.fill(latencyWindows,0);for(Counter c:counters.values())c.window=0;}
    private static String prefix(){return "session="+session+" build="+injectedBuild+" commit="+injectedCommit+" revision="+revision+" policy_epoch="+epoch+" display_epoch="+displayEpoch+" job="+job+" selected_language="+selectedLanguage;}
    private static String field(String name,String value){
        if(name==null)return null;String text=value==null?"":value;
        if(text.length()>600)return "redacted";
        if(name.equals("cause_class")||name.equals("root_cause_class"))
            return text.length()<=160&&className.matcher(text).matches()
                &&!credentialShape.matcher(text).find()?text:"redacted";
        if(name.equals("source_storefront")||name.equals("display_storefront")||name.equals("actual_storefront"))return text.isEmpty()?"unavailable":storefront.matcher(text).matches()?text:"redacted";
        if(numbers.contains(name))return number.matcher(text).matches()?text:"invalid";
        if(flags.contains(name))return text.equals("true")||text.equals("false")?text:"invalid";
        if(tokens.contains(name))return token.matcher(text).matches()?text:"redacted";
        if(name.equals("lyrics_language")||name.equals("script_language"))return tags(text);
        if(text.isEmpty()) {
            if(name.equals("actual_language"))return "unknown";
            if(name.equals("prior_language")||name.equals("final_language"))return "absent";
            if(name.equals("negotiated_language"))return "unavailable";
            if(name.equals("requested_language"))return "unspecified";
        }
        if(languages.contains(name))return tag(text);
        if(refs.contains(name))return reference.matcher(text).matches()?text:"redacted";
        if(name.equals("path"))return text.equals("unknown")||text.equals("/v1/me/storefront")||catalogPath.matcher(text).matches()||editorialPath.matcher(text).matches()?text:"redacted";
        if(name.equals("at"))return text.length()<=600&&stack.matcher(text).matches()?text:"redacted";
        return null;
    }
    private static String tags(String value){
        if(value.isEmpty())return "absent";String[] parts=value.split(",",-1);if(parts.length>8)return "invalid";
        StringBuilder out=new StringBuilder();for(String part:parts){String normalized=tag(part);if(normalized.equals("invalid")||normalized.equals("original"))return "invalid";if(out.length()!=0)out.append(',');out.append(normalized);}return out.toString();
    }
    private static String tag(String value){
        if(value==null||value.isEmpty())return "original";
        if(value.equals("lyrics-only"))return value;
        return value.length()<=48&&languageTag.matcher(value).matches()?value:"invalid";
    }
    private static String hex(byte[] data,int bytes){
        char[] digits="0123456789abcdef".toCharArray(),out=new char[bytes*2];
        for(int i=0;i<bytes;i++){out[i*2]=digits[(data[i]>>>4)&15];out[i*2+1]=digits[data[i]&15];}return new String(out);
    }
}
