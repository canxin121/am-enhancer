package cn.cxits.amenhancer.tests;
import android.app.*;import android.content.*;import android.net.Uri;import android.os.*;
import org.json.*;import java.io.*;import java.lang.reflect.*;import java.nio.charset.StandardCharsets;import java.security.MessageDigest;import java.util.*;import java.util.zip.*;
/** Tests only module-local synthetic diagnostics. No user app data or global logcat is exported. */
public final class DiagnosticChecks extends Instrumentation {
 int n;StringBuilder report=new StringBuilder();Context c;Class<?> storeClass,exportClass;Object store;Bundle args;
 public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
 void ok(boolean yes,String message){n++;if(!yes)throw new AssertionError(message);if(n<30||n%100==0)report.append("PASS ").append(message).append('\n');}
 Object call(Class<?> cls,Object target,String method,Class<?>[] types,Object... values)throws Throwable{Method m=cls.getDeclaredMethod(method,types);m.setAccessible(true);try{return m.invoke(target,values);}catch(InvocationTargetException e){throw e.getCause();}}
 Bundle control(String method,Bundle extra){return c.getContentResolver().call(Uri.parse("content://cn.cxits.amenhancer.config/control"),method,null,extra);}
 void record(String type,String detail)throws Throwable{call(storeClass,store,"record",new Class<?>[]{String.class,String.class,String.class,String.class,int.class,int.class},type,detail,"I","module",android.os.Process.myUid(),android.os.Process.myPid());}
 Object snapshot()throws Throwable{return call(storeClass,store,"snapshot",new Class<?>[0]);}
 @SuppressWarnings("unchecked") LinkedHashMap<String,byte[]> files(Object snap)throws Exception{Field f=snap.getClass().getDeclaredField("files");f.setAccessible(true);return (LinkedHashMap<String,byte[]>)f.get(snap);}
 Bundle stats()throws Throwable{return (Bundle)call(storeClass,store,"stats",new Class<?>[0]);}
 static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
 public void onStart(){Bundle output=new Bundle();try{
  c=getTargetContext();control("read",null);storeClass=Class.forName("cn.cxits.amenhancer.DiagnosticLog",true,c.getClassLoader());exportClass=Class.forName("cn.cxits.amenhancer.DiagnosticExport",true,c.getClassLoader());store=call(storeClass,null,"get",new Class<?>[]{Context.class},c);
  String mode=args==null?"full":args.getString("mode","full");
  if(mode.equals("reopen")){
   boolean marker=false;for(byte[] data:files(snapshot()).values())marker|=new String(data,StandardCharsets.UTF_8).contains("PERSIST_ACROSS_PROCESS");ok(marker,"events remain readable after target process restart");
  }else{
   control("stop",null);control("diagnosticClear",null);
   Bundle option=new Bundle();option.putBoolean("detailed",true);Bundle enabled=control("diagnosticOptions",option);long remain=enabled.getLong("detailedUntil")-System.currentTimeMillis();ok(remain>880000&&remain<=900000,"verbose mode expires in fifteen minutes");option.putBoolean("detailed",false);ok(control("diagnosticOptions",option).getLong("detailedUntil")==0,"normal mode restored explicitly");
   Bundle processing=new Bundle();processing.putBoolean("soundCheck",true);processing.putFloat("requestedGain",1.4f);processing.putFloat("appliedGain",1f);control("processing",processing);Bundle current=control("read",null);ok(current.getBundle("processing").getBoolean("soundCheck"),"Sound Check processing state exposed");ok(current.getBundle("processing").getBoolean("gainCapped"),"gain safety cap is visible");ok(!current.getBundle("processing").getBoolean("outputBitPerfectClaim"),"normalization does not claim bit-perfect");
   Bundle excessive=new Bundle();ArrayList<Bundle> tooMany=new ArrayList<>();for(int i=0;i<33;i++)tooMany.add(new Bundle());excessive.putParcelableArrayList("events",tooMany);boolean rejected=false;try{control("events",excessive);}catch(IllegalArgumentException e){rejected=true;}ok(rejected,"event IPC rejects oversized batches");
   String secrets="url=https://stream.example.test/item?token=SECRET_URL user=person@example.com password=HUNTER_TOKEN Authorization: Bearer HEADER_SECRET\n{\"api_key\":\"JSON_CREDENTIAL\"} /data/user/0/test/private-secret.txt";
   String pad=new String(new char[2400]).replace('\0','r');
   for(int batch=0;batch<12;batch++){for(int i=0;i<64;i++)record("TEST_ROLLING",secrets+"\nrate=44100 gain=0.5 "+pad);snapshot();}
   Object snap=snapshot();Map<String,byte[]> logs=files(snap);ok(logs.size()<=4&&logs.size()>=3,"rolling log rotation keeps at most four segments");long total=0;int lines=0;
   for(byte[] bytes:logs.values()){total+=bytes.length;ok(bytes.length<=256*1024,"each log segment stays bounded");String text=new String(bytes,StandardCharsets.UTF_8);
    for(String secret:new String[]{"SECRET_URL","person@example.com","HUNTER_TOKEN","HEADER_SECRET","JSON_CREDENTIAL","private-secret.txt"})ok(!text.contains(secret),"sensitive pattern redacted before disk");
    for(String line:text.split("\n")){if(line.isEmpty())continue;JSONObject row=new JSONObject(line);ok(row.has("time_utc")&&row.has("session")&&row.has("seq")&&row.has("event"),"JSONL row has traceable timestamp/session/event");lines++;}
   }
   ok(total<=4L*256*1024,"disk budget is at most 1 MiB");ok(lines>100,"nontrivial history survived rotation");
   for(int i=0;i<4000;i++)record("TEST_BOUNDED_QUEUE","event="+i);snapshot();ok(stats().getInt("queueDepth")<=256,"bounded writer queue after stress");
   Bundle stale=new Bundle();stale.putString("stage","TEST_stale");stale.putString("summary","old route failure");stale.putLong("expectedRevision",-999L);control("fault",stale);ok(!control("read",null).getBoolean("faultBlocking"),"late fault from old route revision cannot poison newly configured output");
   c.getSharedPreferences("hifi_v2",0).edit().putString("mode","usb").putBoolean("armed",true).commit();Bundle fault=new Bundle();fault.putString("stage","TEST_normalization");fault.putString("summary","synthetic output fault");fault.putString("detail",secrets);control("fault",fault);current=control("read",null);ok(current.getBoolean("faultBlocking"),"first error remains protected");
   Bundle later=new Bundle();later.putString("status","later status cannot hide fault");control("report",later);ok(control("read",null).getString("faultStage").equals("TEST_normalization"),"later event does not overwrite the first error");
   current.putString("identity","DO_NOT_EXPORT_DEVICE_IDENTITY");current.putString("device","DO_NOT_EXPORT_DEVICE_PATH");current.putString("lease","DO_NOT_EXPORT_BEARER_LEASE");
   ByteArrayOutputStream archive=new ByteArrayOutputStream();String exportId=(String)call(exportClass,null,"writeTo",new Class<?>[]{Context.class,OutputStream.class,Bundle.class},c,archive,current);ok(exportId.length()==36,"export has a correlation identifier");
   Map<String,byte[]> entries=new HashMap<>();try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(archive.toByteArray()))){ZipEntry entry;while((entry=zip.getNextEntry())!=null){ok(!entry.getName().contains("..")&&!entry.getName().startsWith("/"),"archive member path is fixed and safe");ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] b=new byte[4096];int k;while((k=zip.read(b))!=-1)bytes.write(b,0,k);entries.put(entry.getName(),bytes.toByteArray());}}
   for(String name:new String[]{"summary.txt","environment.json","state.json","first_error.json","README.txt","manifest.json"})ok(entries.containsKey(name),"archive includes "+name);
   for(byte[] bytes:entries.values()){String text=new String(bytes,StandardCharsets.UTF_8);for(String secret:new String[]{"SECRET_URL","person@example.com","HUNTER_TOKEN","HEADER_SECRET","JSON_CREDENTIAL","DO_NOT_EXPORT_DEVICE_IDENTITY","DO_NOT_EXPORT_DEVICE_PATH","DO_NOT_EXPORT_BEARER_LEASE"})ok(!text.contains(secret),"archive contains no injected private identifier");}
   JSONObject manifest=new JSONObject(new String(entries.get("manifest.json"),StandardCharsets.UTF_8));JSONArray indexed=manifest.getJSONArray("entries");for(int i=0;i<indexed.length();i++){JSONObject item=indexed.getJSONObject(i);byte[] bytes=entries.get(item.getString("name"));ok(bytes!=null&&bytes.length==item.getLong("bytes"),"manifest length matches");ok(hex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(item.getString("sha256")),"manifest SHA-256 matches");}
   JSONObject env=new JSONObject(new String(entries.get("environment.json"),StandardCharsets.UTF_8));ok(env.getInt("android_api")==Build.VERSION.SDK_INT,"export records actual API rather than assuming tested API");
   boolean failed=false;try{call(exportClass,null,"writeTo",new Class<?>[]{Context.class,OutputStream.class,Bundle.class},c,new OutputStream(){public void write(int value)throws IOException{throw new IOException("synthetic storage failure");}},current);}catch(IOException expected){failed=true;}ok(failed,"write failure is reported, not success");
   control("diagnosticClear",null);Bundle after=control("read",null);ok(after.getBoolean("faultBlocking"),"clearing logs does not remove output safety latch");control("stop",null);
   record("PERSIST_ACROSS_PROCESS","local durable event, no content");snapshot();ok(stats().getLong("writeErrors")==0,"no actual log writer I/O errors");
  }
  MessageDigest hash=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(c.getApplicationInfo().sourceDir)){byte[] b=new byte[65536];int k;while((k=in.read(b))!=-1)hash.update(b,0,k);}
  output.putString("stream",report+"\nDIAGNOSTIC_CHECKS_PASSED="+n+"\nMODE="+mode+"\nTESTED_APK_SHA256="+hex(hash.digest())+"\n");finish(Activity.RESULT_OK,output);
 }catch(Throwable t){StringWriter sw=new StringWriter();t.printStackTrace(new PrintWriter(sw));output.putString("stream",report+"\nFAILED\n"+sw);finish(1,output);}}
}
