package cn.cxits.amenhancer.tests;
import android.app.*;
import android.content.*;
import android.media.session.MediaSession;
import android.os.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.*;
import java.security.MessageDigest;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import dalvik.system.DexClassLoader;

/** Real 6.5.3 interface, fake output failure. No music, login, DRM or physical DAC involved. */
public final class FailureChecks extends Instrumentation {
 Bundle args;int n;StringBuilder report=new StringBuilder();Context c;ClassLoader module,host;Class<?> safety,iface,adapter,factoryType;
 AtomicInteger opens=new AtomicInteger();MediaSession session;HandlerThread worker;
 public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
 void ok(boolean b,String s){if(!b)throw new AssertionError(s);n++;if(n<45||n%100==0)report.append("PASS ").append(s).append('\n');}
 Object call(Class<?> cls,String name,Class<?>[] types,Object target,Object... values)throws Throwable{Method m=cls.getDeclaredMethod(name,types);m.setAccessible(true);try{return m.invoke(target,values);}catch(InvocationTargetException e){throw e.getCause();}}
 boolean blocked()throws Throwable{return (Boolean)call(safety,"blocked",new Class<?>[0],null);}
 public static final class Renderer {
  private boolean isSoundCheckEnabled;private Object inputFormat;private Object vocalAttenuationStateProvider;
  public int sessionId;public void onAudioSessionId(int id){sessionId=id;}public void onPositionDiscontinuity(){}
 }
 static final class Player {
  final AtomicInteger pauses=new AtomicInteger();final CountDownLatch latch=new CountDownLatch(1);volatile boolean wrongThread;final Looper owner;
  Player(){this(Looper.getMainLooper());}Player(Looper looper){owner=looper;}
  public Looper getApplicationLooper(){return owner;}
  public void setPlayWhenReady(boolean ready){if(Looper.myLooper()!=getApplicationLooper())wrongThread=true;if(!ready){pauses.incrementAndGet();latch.countDown();}}
 }
 Object make(Renderer renderer,boolean injectFailure)throws Throwable{
  if(!injectFailure)return call(adapter,"create",new Class<?>[]{Object.class,Class.class},null,renderer,iface);
  Object factory=Proxy.newProxyInstance(module,new Class<?>[]{factoryType},(p,m,a)->{
   if(m.getName().equals("open")){opens.incrementAndGet();throw new IllegalStateException("TEST_DAC_DISCONNECTED: deterministic output open failure");}
   if(m.getName().equals("toString"))return "failure fixture";return null;
  });
  Constructor<?> ctor=adapter.getDeclaredConstructor(Object.class,ClassLoader.class,factoryType);ctor.setAccessible(true);Object handler=ctor.newInstance(renderer,host,factory);
  Class<?> bridge=Class.forName("cn.cxits.amenhancer.MemoryBridge",false,module);
  return call(bridge,"create",new Class<?>[]{InvocationHandler.class,ClassLoader.class},null,(InvocationHandler)handler,host);
 }
 void configure(Object sink)throws Exception{iface.getMethod("configure",int.class,int.class,int.class,int.class,int[].class,int.class,int.class).invoke(sink,2,2,44100,0,null,0,0);}
 Bundle state(){return c.getContentResolver().call(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"),"read",null,null);}
 public void onStart(){
  Bundle result=new Bundle();File target=null;
  try{
   c=getTargetContext();module=c.getClassLoader();String scenario=args==null?"open":args.getString("scenario","open");
   state(); // Ensure provider migration completes before this genuine-USB-fault scenario is armed.
   c.getSharedPreferences("hifi_v2",Context.MODE_PRIVATE).edit().putString("mode","usb").putBoolean("armed",true).putBoolean("hardwareConfirmed",true).putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").commit();
   Class<?> runtime=Class.forName("cn.cxits.amenhancer.HostRuntime",true,module);Field context=runtime.getDeclaredField("context");context.setAccessible(true);context.set(null,c);Field path=runtime.getDeclaredField("moduleApk");path.setAccessible(true);path.set(null,c.getApplicationInfo().sourceDir);
   call(runtime,"applyConfiguration",new Class<?>[]{Bundle.class},null,state());
   safety=Class.forName("cn.cxits.amenhancer.PlaybackSafety",true,module);ok(!blocked(),"new process has no fault latch");
   Player player=new Player();call(safety,"registerPlayer",new Class<?>[]{Object.class},null,player);
   worker=new HandlerThread("TestApplePlaybackOwner");worker.start();Player workerPlayer=new Player(worker.getLooper());call(safety,"registerPlayer",new Class<?>[]{Object.class},null,workerPlayer);
   CountDownLatch mediaPaused=new CountDownLatch(1);
   runOnMainSync(()->{session=new MediaSession(c,"AMEnhancer failure test ONLY");session.setCallback(new MediaSession.Callback(){public void onPause(){mediaPaused.countDown();}},new Handler(Looper.getMainLooper()));});
   call(safety,"registerSession",new Class<?>[]{MediaSession.class},null,session);
   File dir=new File(c.getCodeCacheDir(),"failure-653");dir.mkdirs();target=new File(dir,"host.apk");if(target.exists()&&!target.delete())throw new IOException("stale test file");
   try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand("cat /data/local/tmp/amhifi-apple-6.5.3.apk"));FileOutputStream out=new FileOutputStream(target)){
    ok(target.setReadOnly(),"read-only actual 6.5.3 DEX");byte[] b=new byte[131072];int k;while((k=in.read(b))!=-1)out.write(b,0,k);
   }
   host=new DexClassLoader(target.getPath(),dir.getPath(),null,module);iface=Class.forName("com.google.android.exoplayer2.audio.AudioSink",false,host);adapter=Class.forName("cn.cxits.amenhancer.AppleSinkAdapter",false,module);factoryType=Class.forName("cn.cxits.amenhancer.SinkEngine$Factory",false,module);
   call(adapter,"validate",new Class<?>[]{Class.class},null,iface);ok(true,"real Apple Music 6.5.3 interface accepted");
   Renderer renderer=new Renderer();renderer.isSoundCheckEnabled=true;
   Object sink=make(renderer,!scenario.equals("broker"));
   if(scenario.equals("restore")){
    Bundle previous=new Bundle();previous.putBoolean("faultBlocking",true);previous.putString("faultStage","previous_dac_fault");previous.putString("faultSummary","prior output issue");previous.putString("faultDetail","TEST_RESTORED");call(safety,"restore",new Class<?>[]{Bundle.class},null,previous);
   }
   if(scenario.equals("source"))iface.getMethod("configure",int.class,int.class,int.class,int.class,int[].class,int.class,int.class).invoke(sink,4,2,44100,0,null,0,0);else configure(sink);ok(true,"configuration does not emit a track exception");
   iface.getMethod("play").invoke(sink);
   ByteBuffer input=ByteBuffer.allocateDirect(68);input.position(4);int start=input.position();ByteBuffer immutable=input.asReadOnlyBuffer();
   Object answer=iface.getMethod("handleBuffer",ByteBuffer.class,long.class).invoke(sink,immutable,1000000L);
   if(scenario.equals("broker")){
    ok(answer instanceof Boolean,"asynchronous physical-open path returns a normal buffering result, not a track exception");
    ok(immutable.position()==start||immutable.position()==immutable.limit(),"initial priming is bounded to the submitted input and never invents partial progress");
    for(int retry=0;retry<150&&!blocked();retry++){iface.getMethod("hasPendingData").invoke(sink);if(!blocked())Thread.sleep(20);}
    Object stoppedPosition=iface.getMethod("getCurrentPositionUs",boolean.class).invoke(sink,false);ok((Long)stoppedPosition<=1000000L,"missing authorization cannot advance the hardware-completion media clock");
   }else{ok(Boolean.FALSE.equals(answer),"first failure reports backpressure, not success or exception");ok(immutable.position()==start,"failed opening consumes no PCM");}
   ok(blocked(),"first fault latched");
   ok(player.latch.await(3,TimeUnit.SECONDS),"pause requested on player looper");ok(!player.wrongThread,"pause uses owning thread");ok(workerPlayer.latch.await(3,TimeUnit.SECONDS),"pause reaches non-main player looper");ok(!workerPlayer.wrongThread,"non-main player is never paused on UI thread");ok(mediaPaused.await(3,TimeUnit.SECONDS),"own media-session pause reaches callback");
   int attempts=opens.get();ok(attempts==(scenario.equals("open")?1:0),"expected output-open attempts");
   immutable.position(start); // Start retries with non-empty source, after optional queued priming.
   for(int i=0;i<200;i++){
    if(i%10==0){iface.getMethod("reset").invoke(sink);sink=make(new Renderer(),true);configure(sink);iface.getMethod("play").invoke(sink);}
    if(i%3==0)iface.getMethod("flush").invoke(sink);
    ok(Boolean.FALSE.equals(iface.getMethod("handleBuffer",ByteBuffer.class,long.class).invoke(sink,immutable,1000000L)),"retry blocked without track exception");
    ok(immutable.position()==start,"retry does not consume buffer");
    ok(Boolean.FALSE.equals(iface.getMethod("isEnded").invoke(sink)),"failure never signals EOF/next track");
   }
   ok(opens.get()==attempts,"200 retries and renderer resets never reopen failed output");ok(player.pauses.get()==1,"pause request is not spammed per song");
   iface.getMethod("playToEndOfStream").invoke(sink);iface.getMethod("reset").invoke(sink);ok(blocked(),"EOS/reset cannot clear fault latch");
   if(!scenario.equals("restore")){
    Bundle before=null;for(int k=0;k<30;k++){before=state();if(before.getBoolean("faultBlocking"))break;Thread.sleep(50);}
    ok(before!=null&&before.getBoolean("faultBlocking"),"first fault persisted to broker");String first=before.getString("faultDetail");
    Bundle report=new Bundle();report.putString("status","later success must not hide the error");c.getContentResolver().call(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"),"report",null,report);
    Bundle after=state();ok(first.equals(after.getString("faultDetail")),"later status cannot overwrite first cause");ok(!after.getBoolean("armed"),"fault prevents new USB acquisition");
    if(scenario.equals("broker"))ok(after.getString("faultDetail","").contains("usb_permission_lease"),"asynchronous missing-authorization error preserves its original setup phase in diagnostic detail");
   }
   MessageDigest digest=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(c.getApplicationInfo().sourceDir)){byte[] b=new byte[65536];int k;while((k=in.read(b))!=-1)digest.update(b,0,k);}StringBuilder h=new StringBuilder();for(byte b:digest.digest())h.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
   result.putString("stream",report+"\nFAILURE_CHECKS_PASSED="+n+"\nSCENARIO="+scenario+"\nRETRIES_WITHOUT_TRACK_ERROR=200\nTESTED_APK_SHA256="+h+"\nReal DAC and real LSPosed injection NOT tested.\n");finish(Activity.RESULT_OK,result);
  }catch(Throwable e){StringWriter out=new StringWriter();e.printStackTrace(new PrintWriter(out));result.putString("stream",report+"\nFAILED\n"+out);finish(1,result);}
  finally{if(worker!=null)worker.quitSafely();if(session!=null)session.release();if(target!=null)target.delete();if(c!=null)c.getSharedPreferences("hifi_v2",Context.MODE_PRIVATE).edit().putString("mode","off").putBoolean("armed",false).putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").commit();}
 }
}
