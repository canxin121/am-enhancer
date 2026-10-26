package org.research.amhifi.tests;
import android.app.*;import android.content.*;import android.media.*;import android.os.*;
import java.io.*;import java.lang.reflect.*;import java.nio.*;import java.security.MessageDigest;import java.util.*;import dalvik.system.DexClassLoader;
/** Real Apple interface -> real SinkEngine -> production native PCM pipeline -> measured PCM/clock.
 * USB endpoints and scheduling are simulated; no DAC, music account or LSPosed injection is claimed.
 */
public final class AudioOutputChecks extends Instrumentation {
 int count;StringBuilder log=new StringBuilder();ClassLoader module,host;Class<?> iface,adapter,transport,streamType;Context context;Object defaults;
 public void onCreate(Bundle b){super.onCreate(b);start();}
 void ok(boolean v,String s){count++;if(!v)throw new AssertionError(s);if(count<25||count%100==0)log.append("PASS ").append(s).append('\n');}
 Object call(Object target,String name,Class<?>[] types,Object... values)throws Throwable{Method m=target.getClass().getDeclaredMethod(name,types);m.setAccessible(true);try{return m.invoke(target,values);}catch(InvocationTargetException e){throw e.getCause();}}
 Object staticCall(Class<?> cls,String name,Class<?>[] types,Object... values)throws Throwable{Method m=cls.getDeclaredMethod(name,types);m.setAccessible(true);try{return m.invoke(null,values);}catch(InvocationTargetException e){throw e.getCause();}}
 public static final class Renderer {private boolean isSoundCheckEnabled;private Object inputFormat;private Object vocalAttenuationStateProvider;public void onAudioSessionId(int id){}public void onPositionDiscontinuity(){}}
 final class Endpoint implements InvocationHandler {
  long handle,done;final int frame,bits;final Object stream;boolean running;int starts;float gain=1f;
  Endpoint(Object format)throws Throwable{
   int rate=field(format,"rate"),b=field(format,"bits");bits=b;frame=field(format,"frameBytes");handle=NativePcmProbe.create(rate,bits);ok(handle!=0,"production native pipeline configured");
   Constructor<?> ctor=streamType.getDeclaredConstructor();ctor.setAccessible(true);stream=ctor.newInstance();
  }
  int field(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.getInt(o);}
  long accepted()throws Throwable{return (Long)call(stream,"accepted",new Class<?>[0]);}
  void startIfNeeded()throws Throwable{if((Boolean)call(stream,"needsStart",new Class<?>[0])){running=true;starts++;call(stream,"started",new Class<?>[0]);}}
  public Object invoke(Object proxy,Method m,Object[] a)throws Throwable{
   switch(m.getName()){
    case "write":ByteBuffer b=(ByteBuffer)a[0];int n=NativePcmProbe.write(handle,b,b.position(),b.remaining());if(n<0)throw new IllegalStateException("native probe write");call(stream,"written",new Class<?>[]{long.class},(long)(n/frame));startIfNeeded();return n;
    case "setVolume":gain=(Float)a[0];NativePcmProbe.volume(handle,gain);return null;
    case "play":call(stream,"play",new Class<?>[0]);startIfNeeded();return null;
    case "pause":running=false;call(stream,"pause",new Class<?>[0]);return null;
    case "flush":running=false;NativePcmProbe.flush(handle);done=0;call(stream,"flushed",new Class<?>[0]);return null;
    case "drain":return null;
    case "pending":return done<accepted();case "completed":return done;case "accepted":return accepted();case "failure":return null;
    case "close":if(handle!=0){NativePcmProbe.close(handle);handle=0;}call(stream,"close",new Class<?>[0]);return null;
    case "toString":return "Native production PCM test endpoint";default:throw new IllegalStateException(m.getName());
   }
  }
  ByteBuffer render(int frames)throws Throwable{ByteBuffer output=ByteBuffer.allocateDirect(frames*frame).order(ByteOrder.LITTLE_ENDIAN);int got=NativePcmProbe.pull(handle,output,output.capacity(),running&&(Boolean)call(stream,"playing",new Class<?>[0]));ok(got>=0&&got%frame==0,"native pull returns whole consumed frames");done+=got/frame;output.limit(got);return output;}
 }
 static long sample(int bits,int index){return index%2==0?(bits==16?12001:bits==24?4194307:1073741825L):(bits==16?-9003:bits==24?-3145731:-805306371L);}
 static ByteBuffer input(int bits,int frames){int slot=bits/8;ByteBuffer b=ByteBuffer.allocateDirect(frames*slot*2);for(int i=0;i<frames*2;i++){long v=sample(bits,i);for(int k=0;k<slot;k++)b.put((byte)(v>>(8*k)));}b.flip();return b;}
 static long read(ByteBuffer b,int bits){long v=0;for(int k=0;k<bits/8;k++)v|=(long)(b.get()&255)<<(8*k);return (v&(1L<<(bits-1)))!=0?v-(1L<<bits):v;}
 static long expected(long x,float gain){if(gain==1f)return x;long q=Math.round((double)Math.min(1f,gain)*2147483648.0),p=x*q;return p>=0?(p+1073741824)/2147483648L:-((-p+1073741824)/2147483648L);}
 void set(Object sink,String name,Class<?>[] types,Object... args)throws Throwable{try{iface.getMethod(name,types).invoke(sink,args);}catch(InvocationTargetException e){throw e.getCause();}}
 long position(Object sink)throws Exception{return (Long)iface.getMethod("getCurrentPositionUs",boolean.class).invoke(sink,false);}
 public void onStart(){Bundle result=new Bundle();File file=null;try{
  context=getTargetContext();module=context.getClassLoader();Class<?> runtime=Class.forName("org.research.amhifi.HostRuntime",true,module);Field c=runtime.getDeclaredField("context");c.setAccessible(true);c.set(null,context);Field apk=runtime.getDeclaredField("moduleApk");apk.setAccessible(true);apk.set(null,context.getApplicationInfo().sourceDir);
  System.load(getContext().getApplicationInfo().sourceDir+"!/lib/x86_64/libamhifi_pcm_probe.so");
  File dir=new File(context.getCodeCacheDir(),"audio-653");dir.mkdirs();file=new File(dir,"host.apk");if(file.exists())file.delete();
  try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand("cat /data/local/tmp/amhifi-apple-6.5.3.apk"));FileOutputStream out=new FileOutputStream(file)){ok(file.setReadOnly(),"read-only actual host DEX");byte[] b=new byte[131072];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
  host=new DexClassLoader(file.getPath(),dir.getPath(),null,module);iface=Class.forName("com.google.android.exoplayer2.audio.AudioSink",false,host);adapter=Class.forName("org.research.amhifi.AppleSinkAdapter",false,module);transport=Class.forName("org.research.amhifi.Transport",false,module);streamType=Class.forName("org.research.amhifi.StreamState",false,module);Class<?> factory=Class.forName("org.research.amhifi.SinkEngine$Factory",false,module);Class<?> bridge=Class.forName("org.research.amhifi.MemoryBridge",false,module);
  staticCall(adapter,"validate",new Class<?>[]{Class.class},iface);
  for(int bits:new int[]{16,24,32})for(int rate:new int[]{44100,48000,96000,192000})for(float gain:new float[]{0f,.2f,.5f,.8f,1f,1.4f}){
   final Endpoint[] ep=new Endpoint[1];Object make=Proxy.newProxyInstance(module,new Class<?>[]{factory},(p,m,a)->{if(!m.getName().equals("open"))return null;ep[0]=new Endpoint(a[0]);return Proxy.newProxyInstance(module,new Class<?>[]{transport},ep[0]);});
   Constructor<?> ctor=adapter.getDeclaredConstructor(Object.class,ClassLoader.class,factory);ctor.setAccessible(true);Renderer renderer=new Renderer();renderer.isSoundCheckEnabled=true;Object handler=ctor.newInstance(renderer,host,make);Object sink=staticCall(bridge,"create",new Class<?>[]{InvocationHandler.class,ClassLoader.class},handler,host);
   int enc=bits==16?2:bits==24?0x20000000:0x30000000;
   set(sink,"setVolume",new Class<?>[]{float.class},gain);set(sink,"configure",new Class<?>[]{int.class,int.class,int.class,int.class,int[].class,int.class,int.class},enc,2,rate,0,null,0,0);set(sink,"play",new Class<?>[0]);
   ByteBuffer pcm=input(bits,256);Object accepted=iface.getMethod("handleBuffer",ByteBuffer.class,long.class).invoke(sink,pcm,1000000L);ok(Boolean.TRUE.equals(accepted)&&!pcm.hasRemaining(),"actual Apple bridge accepts PCM");
   Class<?> safety=Class.forName("org.research.amhifi.PlaybackSafety",false,module);ok(!((Boolean)staticCall(safety,"blocked",new Class<?>[0])),"Sound Check enabled never triggers output-fault latch");
   ok(position(sink)==1000000,"queued PCM does not fake playback position");Endpoint out=ep[0];ByteBuffer rendered=out.render(256);ok(rendered.remaining()==256*out.frame,"all accepted PCM consumed even at zero volume");boolean signal=false;
   for(int i=0;i<512;i++){long value=read(rendered,bits);ok(value==expected(sample(bits,i),gain),"native output sample matches requested host gain");signal|=value!=0;}
   ok(gain==0?!signal:signal,"nonzero host volume outputs nonzero PCM");ok(position(sink)==1000000+256000000L/rate,"actual consumed frames advance host clock");
   set(sink,"flush",new Class<?>[0]);ok(!out.running,"native contract stops on flush");ByteBuffer seek=input(bits,128);ok((Boolean)iface.getMethod("handleBuffer",ByteBuffer.class,long.class).invoke(sink,seek,5000000L),"seek buffer accepted");ByteBuffer seekOut=out.render(128);ok(out.starts==2&&seekOut.remaining()==128*out.frame,"post-flush PCM restarts without extra play callback");ok(position(sink)==5000000+128000000L/rate,"seek clock advances again");
   set(sink,"pause",new Class<?>[0]);long before=position(sink);ByteBuffer paused=input(bits,64);iface.getMethod("handleBuffer",ByteBuffer.class,long.class).invoke(sink,paused,6000000L);ok(out.render(64).remaining()==0&&position(sink)==before,"intentional pause freezes output and clock");set(sink,"play",new Class<?>[0]);ok(out.render(64).remaining()==64*out.frame,"resume consumes buffered samples");ok(position(sink)>before,"resume advances audio clock");
   renderer.isSoundCheckEnabled=false;set(sink,"setVolume",new Class<?>[]{float.class},.5f);ByteBuffer later=input(bits,64);iface.getMethod("handleBuffer",ByteBuffer.class,long.class).invoke(sink,later,7000000L);ByteBuffer half=out.render(64);ok(read(half,bits)==expected(sample(bits,0),.5f),"runtime volume changes affect queued PCM");
   renderer.isSoundCheckEnabled=true;set(sink,"setVolume",new Class<?>[]{float.class},.25f);ByteBuffer normalized=input(bits,64);iface.getMethod("handleBuffer",ByteBuffer.class,long.class).invoke(sink,normalized,8000000L);ByteBuffer normalizedOut=out.render(64);ok(read(normalizedOut,bits)==expected(sample(bits,0),.25f),"Sound Check toggled on retains host normalization gain");
   ok(!((Boolean)staticCall(safety,"blocked",new Class<?>[0])),"normalization toggle does not require reconnect");
   set(sink,"reset",new Class<?>[0]);
  }
  MessageDigest hash=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(context.getApplicationInfo().sourceDir)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)hash.update(b,0,n);}StringBuilder hex=new StringBuilder();for(byte b:hash.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));
  result.putString("stream",log+"\nAUDIO_OUTPUT_CHECKS_PASSED="+count+"\nNATIVE_PCM_FORMAT_GAIN_SCENARIOS=72\nTESTED_APK_SHA256="+hex+"\nSOUND_CHECK_ENABLED_TESTED=true\nGAIN_ABOVE_UNITY_CAPPED_TESTED=true\nReal USB device, physical sound and LSPosed injection NOT tested.\n");finish(Activity.RESULT_OK,result);
 }catch(Throwable t){StringWriter sw=new StringWriter();t.printStackTrace(new PrintWriter(sw));result.putString("stream",log+"\nFAILED\n"+sw);finish(1,result);}finally{if(file!=null)file.delete();}}
}
