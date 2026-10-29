package cn.cxits.amenhancer;
import android.content.Context;
import android.os.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Module-private rolling JSONL. Bounded queue/disk; no audio-thread disk writes or global logcat capture. */
final class DiagnosticLog {
    static final int FILE_LIMIT=256*1024,FILE_COUNT=4,QUEUE_LIMIT=256;
    static final long RETENTION_MS=7L*24*60*60*1000;
    private static DiagnosticLog singleton;
    private final File directory;
    private final ThreadPoolExecutor writer;
    private final String session=UUID.randomUUID().toString();
    private final AtomicLong sequence=new AtomicLong(),dropped=new AtomicLong(),errors=new AtomicLong(),bytes=new AtomicLong(),records=new AtomicLong();
    private volatile String lastFailure="";
    private final SimpleDateFormat timestamp=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.ROOT);
    static synchronized DiagnosticLog get(Context context){if(singleton==null)singleton=new DiagnosticLog(context.getApplicationContext());return singleton;}
    private DiagnosticLog(Context c){
        directory=new File(c.getNoBackupFilesDir(),"amhifi-diagnostics");timestamp.setTimeZone(TimeZone.getTimeZone("UTC"));
        writer=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<Runnable>(QUEUE_LIMIT),r->{Thread t=new Thread(r,"AMEnhancer-log-writer");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
        record("SESSION_START","module="+Compatibility.VERSION+" build="+BuildStamp.ID+" protocol="+BuildStamp.PROTOCOL+" api="+Build.VERSION.SDK_INT+" process="+android.os.Process.myPid(),"I","module",android.os.Process.myUid(),android.os.Process.myPid());
    }
    void record(String event,String detail,String level,String source,int uid,int pid){
        final String e=LogPrivacy.event(event),d=LogPrivacy.clean(detail,3072),l=level(level),origin="host".equals(source)?"host":"module";
        final long wall=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
        try{writer.execute(()->append(e,d,l,origin,uid,pid,wall,elapsed));}catch(RejectedExecutionException full){dropped.incrementAndGet();}
    }
    private <T> Future<T> controlTask(Callable<T> action)throws InterruptedException{
        FutureTask<T> task=new FutureTask<>(action);
        try{writer.execute(task);}catch(RejectedExecutionException full){
            // Explicit export/clear/critical tasks run off the playback thread and may briefly await
            // bounded queue space. Ordinary events still drop immediately rather than blocking audio.
            if(writer.isShutdown()||!writer.getQueue().offer(task,2,TimeUnit.SECONDS))throw full;
        }
        return task;
    }
    boolean critical(String event,String detail,String source,int uid,int pid){
        final String e=LogPrivacy.event(event),d=LogPrivacy.clean(detail,6000);final long wall=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
        try{controlTask(()->{append(e,d,"E","host".equals(source)?"host":"module",uid,pid,wall,elapsed);return null;}).get(3,TimeUnit.SECONDS);return true;}
        catch(Exception failure){if(failure instanceof InterruptedException)Thread.currentThread().interrupt();dropped.incrementAndGet();return false;}
    }
    private static String level(String value){return "E".equals(value)||"W".equals(value)||"D".equals(value)?value:"I";}
    private File file(int index){return new File(directory,"events-"+index+".jsonl");}
    private void prepare()throws IOException{
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Log directory unavailable");
        long cutoff=System.currentTimeMillis()-RETENTION_MS;
        for(int i=0;i<FILE_COUNT;i++){File f=file(i);if(f.exists()&&f.lastModified()<cutoff&&!f.delete())throw new IOException("Cannot prune expired log");}
    }
    private void rotate()throws IOException{
        Files.deleteIfExists(file(FILE_COUNT-1).toPath());
        for(int i=FILE_COUNT-2;i>=0;i--)if(file(i).exists())Files.move(file(i).toPath(),file(i+1).toPath(),StandardCopyOption.REPLACE_EXISTING);
    }
    private void append(String event,String detail,String level,String source,int uid,int pid,long wall,long elapsed){
        try{
            prepare();JSONObject row=new JSONObject();row.put("schema",1);row.put("time_utc",timestamp.format(new Date(wall)));row.put("wall_ms",wall);row.put("elapsed_ms",elapsed);
            row.put("session",session);row.put("seq",sequence.incrementAndGet());row.put("source",source);row.put("uid",uid);row.put("pid",pid);row.put("level",level);row.put("event",event);row.put("detail",detail);
            row.put("queue_dropped_total",dropped.get());byte[] data=(row.toString()+"\n").getBytes(StandardCharsets.UTF_8);
            if(file(0).length()+data.length>FILE_LIMIT)rotate();
            try(FileOutputStream out=new FileOutputStream(file(0),true)){out.write(data);if("E".equals(level))out.getFD().sync();}
            records.incrementAndGet();updateBytes();
        }catch(Exception e){errors.incrementAndGet();lastFailure=e.getClass().getSimpleName();}
    }
    private void updateBytes(){long total=0;for(int i=0;i<FILE_COUNT;i++)total+=file(i).length();bytes.set(total);}
    Bundle stats(){Bundle b=new Bundle();b.putString("session",session);b.putLong("bytes",bytes.get());b.putLong("recordedThisProcess",records.get());b.putLong("dropped",dropped.get());b.putLong("writeErrors",errors.get());b.putString("lastWriteError",lastFailure);b.putInt("queueDepth",writer.getQueue().size());b.putLong("diskLimit",(long)FILE_COUNT*FILE_LIMIT);return b;}
    static final class Snapshot {
        final LinkedHashMap<String,byte[]> files;final Bundle stats;
        Snapshot(LinkedHashMap<String,byte[]> f,Bundle s){files=f;stats=s;}
    }
    Snapshot snapshot()throws IOException{
        try{return controlTask(()->{
            prepare();LinkedHashMap<String,byte[]> result=new LinkedHashMap<>();
            for(int i=FILE_COUNT-1;i>=0;i--){File f=file(i);if(f.exists()){if(f.length()>FILE_LIMIT+16384)throw new IOException("Log segment exceeds bound");result.put(f.getName(),Files.readAllBytes(f.toPath()));}}
            updateBytes();return new Snapshot(result,stats());
        }).get(8,TimeUnit.SECONDS);}catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();throw new IOException("Could not snapshot local diagnostics: "+e.getClass().getSimpleName(),e);}
    }
    /** Bounded, re-sanitized history for an explicitly authorized ADB shell. */
    String contentLanguageTail() throws IOException {
        Snapshot snapshot=snapshot();ContentLanguageAdbDiagnostics.Window out=new ContentLanguageAdbDiagnostics.Window();
        for(byte[] data:snapshot.files.values())for(String line:new String(data,StandardCharsets.UTF_8).split("\n")){
            if(line.length()>16384)continue;
            try{
                JSONObject original=new JSONObject(line);String event=original.optString("event","");
                if(!ContentLanguageAdbDiagnostics.allowedEvent(event))continue;
                String session=original.optString("session","");
                if(!session.matches("[a-f0-9-]{16,64}"))continue;
                JSONObject row=new JSONObject();row.put("schema",1);row.put("event",event);row.put("session",session);
                row.put("detail",ContentLanguageAdbDiagnostics.cleanDetail(original.optString("detail",""),event));
                for(String key:new String[]{"seq","wall_ms","elapsed_ms","pid","queue_dropped_total"}){
                    long value=original.optLong(key,-1);if(value>=0)row.put(key,value);
                }
                row.put("source","host".equals(original.optString("source"))?"host":"module");
                row.put("level",level(original.optString("level","I")));out.add(row.toString());
            }catch(JSONException damaged){/* Damaged rows do not authorize exporting raw text. */}
        }
        return out.render();
    }
    String tail()throws IOException{
        Snapshot s=snapshot();ArrayDeque<String> lines=new ArrayDeque<>();
        for(byte[] data:s.files.values()){for(String line:new String(data,StandardCharsets.UTF_8).split("\n")){lines.addLast(line);while(lines.size()>18)lines.removeFirst();}}
        StringBuilder out=new StringBuilder();for(String line:lines)out.append(line).append('\n');return LogPrivacy.clean(out.toString(),12000);
    }
    void clear()throws IOException{
        try{controlTask(()->{prepare();for(int i=0;i<FILE_COUNT;i++)Files.deleteIfExists(file(i).toPath());bytes.set(0);return null;}).get(8,TimeUnit.SECONDS);}
        catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();throw new IOException("Could not clear log history",e);}
        record("USER_CLEARED_LOGS","Only rolling history cleared; current fault protection and playback settings unchanged.","I","module",android.os.Process.myUid(),android.os.Process.myPid());
    }
}
