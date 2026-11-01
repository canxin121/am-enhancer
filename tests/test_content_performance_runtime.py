#!/usr/bin/env python3
"""Compile real telemetry/Trace/identity and the real counter method with host stubs.

No Android device, Provider, network, filesystem cache or audio is exercised.
The stub log sink deliberately blocks/fails to test the asynchronous boundary.
"""
import pathlib
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/cn/cxits/amenhancer"

def counter_method():
    text = (JAVA / "ContentLanguageRuntime.java").read_text()
    start = text.index("    static Bundle performanceCounters() {")
    body = text.index("{", start)
    depth = 0
    for index in range(body, len(text)):
        if text[index] == "{":
            depth += 1
        elif text[index] == "}":
            depth -= 1
            if depth == 0:
                return text[start:index + 1]
    raise AssertionError("Unclosed production counter method")

BUNDLE = r'''package android.os;
import java.util.HashMap;
public class Bundle extends HashMap<String,Object> {
 public static final Bundle EMPTY = new Bundle();
 public void putLong(String k,long v){put(k,v);} public void putInt(String k,int v){put(k,v);}
 public void putBoolean(String k,boolean v){put(k,v);} public void putString(String k,String v){put(k,v);}
 public void putBundle(String k,Bundle v){put(k,v);}
 public Bundle getBundle(String k){Object v=get(k);return v instanceof Bundle?(Bundle)v:null;}
 public String getString(String k,String d){Object v=get(k);return v instanceof String?(String)v:d;}
 public String getString(String k){return getString(k,null);}
 public int getInt(String k,int d){Object v=get(k);return v instanceof Number?((Number)v).intValue():d;}
 public boolean getBoolean(String k){Object v=get(k);return v instanceof Boolean&&(Boolean)v;}
 public long getLong(String k){Object v=get(k);return v instanceof Number?((Number)v).longValue():0;}
}'''

COUNTERS = r'''package cn.cxits.amenhancer;
import android.os.Bundle;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
final class ContentLanguageRuntime {
 static volatile long revision=7,policyEpoch=8,displayEpoch=9,lastCacheRestoreMillis=17;
 static volatile boolean auditedHost=true,resetPersistenceFailed;
 static volatile String error="PRIVATE_ERROR_TEXT";
 static final AtomicBoolean libraryResetPending=new AtomicBoolean();
 static final AtomicLong projectionHits=new AtomicLong(125),visibleFetches=new AtomicLong(51),visibleActivations=new AtomicLong(48),visibleFailures=new AtomicLong(2);
 static final AtomicLong visibleLyricsFetches=new AtomicLong(11),visibleLyricsFailures=new AtomicLong(1);
 static final AtomicLong visibleHostWaits=new AtomicLong(3),automaticScanned=new AtomicLong(336),automaticPages=new AtomicLong(4),automaticFetches=new AtomicLong(8),automaticCacheHits=new AtomicLong(320),automaticAliases=new AtomicLong(8),automaticActivations=new AtomicLong(16),automaticFailures=new AtomicLong(0),automaticHostWaits=new AtomicLong(1);
 static final AtomicInteger automaticActive=new AtomicInteger(2),automaticForegroundWaiters=new AtomicInteger(1);
 static volatile boolean automaticLibraryRunning=true,automaticLibraryComplete;
 static volatile String automaticLibraryState="WAITING_HOST";
 static final ArrayDeque<Object> visibleQueue=new ArrayDeque<>(),visibleLyricsQueue=new ArrayDeque<>();
 static final ConcurrentHashMap<String,Object> active=new ConcurrentHashMap<>();
 static final class VisibleLane {volatile Object running;}
 static final VisibleLane[] visibleLanes=new VisibleLane[16];
 static volatile ContentLanguageCache.Store store=new ContentLanguageCache.Store();
 static {
  for(int i=0;i<16;i++){visibleLanes[i]=new VisibleLane();if(i<3)visibleLanes[i].running=new Object();}
  for(int i=0;i<48;i++)active.put("PRIVATE_ID_"+i,new Object());
  for(int i=0;i<7;i++)visibleQueue.add(new Object());
 }
 // A diagnostic must not fall back to the broader status surface.
 static Bundle status(){throw new AssertionError("Full runtime status must not be called");}
 __METHOD__
}
final class ContentLanguageCache {
 static class Store {
  private volatile long bytes=8192;
  long bytes(){return bytes;} long quota(){return 1048576;}
   long snapshotHits(){return 4;} long snapshotFallbacks(){return 2;} long snapshotBuilds(){return 3;}
  String maintenanceWarning(){return "PRIVATE_STORAGE_PATH";}
 }
}
final class ContentLanguageHostSource {
 static final AtomicLong sourceRequests=new AtomicLong(4294967301L),reads=new AtomicLong();
 static volatile boolean fail;
 static Bundle diagnostics(){
  reads.incrementAndGet();if(fail)throw new IllegalStateException("PRIVATE_SOURCE_ERROR");
  Bundle b=new Bundle();b.putLong("requests",sourceRequests.get());b.putLong("nameResponseCacheHits",23);
  b.putInt("foregroundTransportLeases",4);b.putInt("foregroundTransportPeak",17);b.putInt("foregroundTransportLimit",32);
  b.putInt("sharedTransportLeases",4);b.putInt("sharedTransportPeak",17);b.putInt("sharedTransportLimit",32);
  b.putInt("visibleResourceLimit",16);b.putLong("captures",6);b.putLong("pages",3);b.putLong("capabilityResponses",2);
  b.putLong("inventoryValidationPages",1);b.putLong("nativeInventoryValidations",1);b.putLong("baselineProbes",2);
  b.putLong("baselineIncomplete",0);b.putLong("inventoryReclaimedDirectories",0);
  for(String key:new String[]{"sourceArchiveAssociationHits","sourceArchiveRepresentativeHits","sourceArchiveMisses","sourceArchiveRevisionRejects","sourceArchiveRowRejects","sourceArchiveWrites","sourceArchiveReadFailures","sourceArchiveWriteFailures","nativeRevisionProbes"})b.putLong(key,5);
  b.putBoolean("apiCaptured",true);b.putBoolean("accountObserverReady",true);
  b.putString("token","PRIVATE_TOKEN");return b;
 }
}
final class ContentLanguageRequestHooks {
 static Bundle diagnostics(){
  Bundle all=new Bundle(),http=new Bundle(),pool=new Bundle();
  http.putBoolean("ready",true);http.putLong("started",64);http.putLong("completed",60);
  http.putLong("created",74);http.putLong("enqueued",70);http.putInt("queued",6);http.putInt("createdPending",4);
  http.putInt("active",4);http.putInt("peak",21);http.putLong("asyncStarted",62);http.putLong("syncStarted",2);
  http.putLong("trackingDropped",0);http.putLong("hookErrors",0);http.putString("privateBody","PRIVATE_BODY");
  pool.putBoolean("poolReady",true);pool.putInt("poolSize",8);pool.putInt("clientPools",1);
  pool.putLong("routeCount",67);pool.putLong("routeFailures",0);
  all.putBundle("http",http);all.putBundle("httpPool",pool);return all;
 }
}
final class BuildStamp {
 static final String ID=String.join("",Collections.nCopies(64,"a")),COMMIT=String.join("",Collections.nCopies(40,"b"));
 static final long EPOCH=1;static final int PROTOCOL=1;
}
final class HostForegroundPlayback {static Bundle snapshot(){return new Bundle();}}
final class ExternalPlaybackActivity {static Bundle snapshot(){return new Bundle();}}
final class LiveAudioSink {static Bundle outputState(){return new Bundle();}}
final class HostOutputRoute {static Bundle snapshot(){return new Bundle();}}
final class UsbRenderCoordinator {static Bundle snapshot(){return new Bundle();}}
final class HostRuntime {
 static final CopyOnWriteArrayList<String> lines=new CopyOnWriteArrayList<>();
 static final CopyOnWriteArrayList<String> threads=new CopyOnWriteArrayList<>();
 static final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1),failed=new CountDownLatch(1);
 static volatile boolean failPerformance;
 static void log(String event,String detail){
  if(event.equals("CONTENT_BLOCK_SINK")){
   entered.countDown();
   try{if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("Fixture sink was not released");}
   catch(InterruptedException e){throw new RuntimeException(e);}
  }
  if(event.equals(ContentLanguagePerformance.EVENT)&&failPerformance){failed.countDown();throw new IllegalStateException("Provider unavailable fixture");}
  lines.add(event+" "+detail);threads.add(Thread.currentThread().getName());
 }
}
'''

TEST = r'''package cn.cxits.amenhancer;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
public final class PerformanceRuntimeFixture {
 static int checks;
 static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 static List<String> frames(){
  List<String> out=new ArrayList<>();for(String line:HostRuntime.lines)if(line.startsWith(ContentLanguagePerformance.EVENT+" "))out.add(line);return out;
 }
 static void awaitFrames(int count)throws Exception{
  long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
  while(frames().size()<count&&System.nanoTime()<deadline)Thread.sleep(2);
  check(frames().size()==count,"Expected exactly "+count+" cumulative frames");
 }
 public static void main(String[] args)throws Exception{
  ContentLanguageTrace.bindInjectedBuild(BuildStamp.ID,BuildStamp.COMMIT);
  ContentLanguageTrace.event("CONTENT_BLOCK_SINK","stage","BLOCKED");
  check(HostRuntime.entered.await(3,TimeUnit.SECONDS),"Existing writer reaches blocking diagnostic sink");
  CountDownLatch storeHeld=new CountDownLatch(1),releaseStore=new CountDownLatch(1);
  Thread storeWriter=new Thread(()->{
   synchronized(ContentLanguageRuntime.store){
    storeHeld.countDown();
    try{releaseStore.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){throw new RuntimeException(e);}
   }
  },"fixture-store-fsync-holder");
  storeWriter.start();check(storeHeld.await(3,TimeUnit.SECONDS),"Store monitor is held as during fsync");
  try{
   // Exhaust ordinary per-event/global budgets while the diagnostic sink is blocked.
   for(int i=0;i<800;i++)ContentLanguageTrace.event("CONTENT_NORMAL_"+(i%16),"count",Integer.toString(i));
   SystemClock.now=1000;
   long before=System.nanoTime();
   Bundle hello=RuntimeIdentity.hello();
   check(System.nanoTime()-before<TimeUnit.SECONDS.toNanos(1),"Handshake never waits for log sink or Store fsync monitor");
   check(BuildStamp.ID.equals(hello.getString("buildId")),"Existing runtime identity survives reporting");
   check(frames().isEmpty(),"Control thread did not synchronously write the cumulative log");
   check(ContentLanguageHostSource.reads.get()==1,"Real counter method sampled once");
   SystemClock.now=1001;RuntimeIdentity.hello();
   check(ContentLanguageHostSource.reads.get()==1,"Two-second gate prevents extra reads");
   SystemClock.now=3000;ContentLanguageHostSource.sourceRequests.set(4294967305L);RuntimeIdentity.hello();
   SystemClock.now=5000;ContentLanguageHostSource.sourceRequests.set(4294967307L);RuntimeIdentity.hello();
   check(ContentLanguageHostSource.reads.get()==3,"Each allowed sample reads current counters");
  }finally{releaseStore.countDown();HostRuntime.release.countDown();}
  storeWriter.join(3000);check(!storeWriter.isAlive(),"Fixture store writer finishes");
  awaitFrames(1);String latest=frames().get(0);
  check(latest.contains("snapshot_seq=3 "),"Blocked writer retains only the latest cumulative frame");
  check(latest.contains("source_requests=4294967307 "),"64-bit source counter remains exact");
  check(latest.contains("name_cache_hits=23 "),"Cache-hit counter is exact");
  check(latest.contains("visible_host_waits=3 ")&&latest.contains("auto_library_scanned=336 ")&&latest.contains("auto_library_cache_hits=320 "),"Cold-cache maintenance and host waits remain independently measurable");
  check(latest.contains("source_archive_representative_hits=5 ")&&latest.contains("native_revision_probes=5 "),"Persisted proof hits stay distinct from native freshness probes");
  check(latest.contains("auto_library_waiting_foreground=true")&&latest.contains("auto_library_complete=false"),"Trailing automatic maintenance flags survive the complete privacy schema");
   check(latest.contains("cache_snapshot_hits=4 ")&&latest.contains("cache_snapshot_fallbacks=2 ")&&latest.contains("cache_snapshot_builds=3 ")&&latest.contains("cache_restore_ms=17 "),"Fast restore counters remain exact without the Store monitor");
  check(latest.contains("foreground_transport_peak=17 "),"Historical continuation counter remains compatible");
  check(latest.contains("shared_transport_leases=4 ")&&latest.contains("shared_transport_peak=17 ")&&latest.contains("shared_transport_limit=32 "),"Shared transport aliases preserve physical leases and limits across visible and maintenance work");
  check(latest.contains("http_peak=21 ")&&latest.contains("http_started=64 "),"Dispatcher/execute measurements are independent of continuation permits and legacy source reads");
  check(latest.contains("http_tracking_dropped=0 ")&&latest.contains("http_hook_errors=0 "),"Measurement coverage losses are exported");
  check(latest.contains("http_pool_size=8 ")&&latest.contains("http_client_pools=1 ")&&latest.contains("http_route_count=67 "),"Actual independent dispatcher routing is observable");
  String payload=latest.substring(ContentLanguagePerformance.EVENT.length()+1);
  check(ContentLanguageAdbDiagnostics.cleanDetail("origin_elapsed_ms=5000 "+payload,ContentLanguagePerformance.EVENT).equals("origin_elapsed_ms=5000 "+payload),"Complete fixed-schema performance frame plus Provider origin fits its bounded 112-field window");
  check(latest.contains("sample_start_ms=5000 sample_end_ms=5000 "),"Sampling timestamps come from monotonic host clock");
  check(latest.contains("build="+BuildStamp.ID+" commit="+BuildStamp.COMMIT+" "),"Identity comes from executing DEX");
  check(latest.contains("visible_running=3 ")&&latest.contains("loaded_records=48 "),"Real production counter method reads live state");
  check(latest.contains("cache_bytes=8192 ")&&latest.contains("cache_quota=1048576 "),"Storage counters are read without Store monitor");
  check(latest.contains("storage_warning=true ")&&latest.contains("runtime_error=true "),"Private error strings become presence flags");
  check(!latest.contains("PRIVATE")&&!latest.contains("token="),"No source names, IDs, token or error payload leaked");
  check(latest.contains("http_created=74 http_enqueued=70 http_queued=6 http_created_pending=4 "),"Creation, dispatcher queue and running counters stay distinct through the real formatter");
  check(latest.length()<ContentLanguagePerformance.MAX_CHARS+ContentLanguagePerformance.EVENT.length()+2,"Frame bound is respected");
  System.out.println("PERFORMANCE_FRAME_CHARS="+payload.length()+" PERFORMANCE_FIELDS_WITH_ORIGIN="+(payload.split(" ").length+1));
  int index=HostRuntime.lines.indexOf(latest);
  check(HostRuntime.threads.get(index).equals("AMEnhancer-language-trace"),"Existing asynchronous trace writer owns log I/O");
  check(ContentLanguageTrace.snapshot().contains("suppressed="),"Ordinary trace counters remain available");

  // An unavailable/failing downstream sink cannot prevent the next identity hello.
  HostRuntime.failPerformance=true;SystemClock.now=7000;
  check(RuntimeIdentity.matches(RuntimeIdentity.hello()),"Handshake succeeds while diagnostic sink fails");
  check(HostRuntime.failed.await(3,TimeUnit.SECONDS),"Asynchronous sink failure was exercised");
  HostRuntime.failPerformance=false;SystemClock.now=9000;RuntimeIdentity.hello();awaitFrames(2);
  check(frames().get(1).contains("snapshot_seq=5 "),"Writer recovers; sequence exposes the lost sample");
  ContentLanguageHostSource.fail=true;SystemClock.now=11000;
  check(RuntimeIdentity.matches(RuntimeIdentity.hello()),"Counter sampling exception cannot abort hello");
  ContentLanguageHostSource.fail=false;SystemClock.now=13000;RuntimeIdentity.hello();awaitFrames(3);

  Bundle hostile=new Bundle();
  hostile.putString("source_requests","PRIVATE_NUMBER");hostile.putString("storage_warning","PRIVATE_PATH");
  hostile.putString("title","PRIVATE_TITLE");hostile.putLong("source_requests_unknown",12345);
  String sanitized=ContentLanguagePerformance.format(hostile,ContentLanguageTrace.processInstance(),BuildStamp.ID,BuildStamp.COMMIT,99,14000,14001);
  check(!sanitized.contains("PRIVATE")&&!sanitized.contains("source_requests=")&&!sanitized.contains("storage_warning="),"Only exact numeric/boolean types and known names are serialized");
  check(ContentLanguageTrace.processInstance().matches("[a-f0-9]{16,64}"),"Process instance has bounded random form");
  check(ContentLanguageTrace.processInstance().equals(ContentLanguageTrace.processInstance()),"Process instance remains stable across samples");
  boolean rejected=false;try{ContentLanguagePerformance.format(new Bundle(),"private-account",BuildStamp.ID,BuildStamp.COMMIT,1,1,2);}catch(IllegalArgumentException expected){rejected=true;}
  check(rejected,"Invalid process identity rejected");
  System.out.println("PERFORMANCE_RUNTIME_CHECKS="+checks);
 }
}'''

class PerformanceRuntimeTests(unittest.TestCase):
    def test_actual_counter_formatter_and_existing_writer(self):
        with tempfile.TemporaryDirectory(prefix="ame-performance-runtime-") as temp:
            work = pathlib.Path(temp)
            files = {
                "android/os/Bundle.java": BUNDLE,
                "android/os/SystemClock.java": "package android.os; public final class SystemClock {public static volatile long now;public static long elapsedRealtime(){return now;}}",
                "android/app/Application.java": 'package android.app; public final class Application {public static String getProcessName(){return "com.apple.android.music";}}',
                "cn/cxits/amenhancer/CounterEnvironment.java": COUNTERS.replace("__METHOD__", counter_method()),
                "cn/cxits/amenhancer/PerformanceRuntimeFixture.java": TEST,
            }
            inputs = []
            for relative, text in files.items():
                path = work / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text)
                inputs.append(str(path))
            inputs += [str(JAVA / name) for name in ("ContentLanguagePerformance.java", "ContentLanguageTrace.java", "RuntimeIdentity.java", "ContentLanguageAdbDiagnostics.java")]
            compiled = subprocess.run(["javac", "--release", "8", "-d", temp] + inputs, capture_output=True, text=True, timeout=40)
            self.assertEqual(0, compiled.returncode, compiled.stdout + compiled.stderr)
            result = subprocess.run(["java", "-cp", temp, "cn.cxits.amenhancer.PerformanceRuntimeFixture"], capture_output=True, text=True, timeout=25)
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            self.assertIn("PERFORMANCE_RUNTIME_CHECKS=", result.stdout)
            print(result.stdout.strip())

if __name__ == "__main__":
    unittest.main()
