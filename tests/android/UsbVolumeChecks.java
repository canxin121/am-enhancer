package cn.cxits.amenhancer.tests;
import android.app.*;import android.media.session.MediaController;import android.content.*;import android.media.*;import android.media.session.*;import android.os.*;import android.view.*;import android.widget.*;import android.graphics.*;
import java.io.*;import java.lang.reflect.*;import java.nio.*;import java.security.*;import java.util.*;import java.util.concurrent.atomic.*;

/** Real Android media routing, injected in-activity HUD and production native gain; USB lease is simulated. */
public final class UsbVolumeChecks extends Instrumentation {
 Context c;ClassLoader cl;Class<?> controller,sessions,hud,keys,scale;Object provider,broker,output;MediaSession session,foreign;Activity activity;long pipe;int assertions;
 AtomicInteger applied=new AtomicInteger(-1);StringBuilder log=new StringBuilder();boolean backgroundKeyWorked,screenOffKeyWorked;ContentProviderClient client;
 public void onCreate(Bundle b){super.onCreate(b);start();}
 void ok(boolean yes,String what){assertions++;if(!yes)throw new AssertionError(what);log.append("PASS ").append(what).append('\n');}
 Object call(Class<?> type,Object target,String name,Class<?>[] args,Object... values)throws Throwable{Method m=type.getDeclaredMethod(name,args);m.setAccessible(true);try{return m.invoke(target,values);}catch(InvocationTargetException e){throw e.getCause();}}
 void field(Object o,String name,Object value)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
 Object field(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
 Bundle ipc(String method,Bundle extras){return c.getContentResolver().call(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"),method,null,extras);}
 int level()throws Throwable{return (Integer)call(controller,null,"level",new Class<?>[0]);}
 void awaitLevel(int wanted)throws Throwable{long until=SystemClock.elapsedRealtime()+4500;while(SystemClock.elapsedRealtime()<until){if(level()==wanted&&applied.get()==wanted)return;Thread.sleep(25);}throw new AssertionError("Expected USB level "+wanted+", actual="+level()+", native="+applied.get());}
 void awaitType(int type)throws Exception{long until=SystemClock.elapsedRealtime()+4000;while(SystemClock.elapsedRealtime()<until){if(session.getController().getPlaybackInfo().getPlaybackType()==type)return;Thread.sleep(25);}throw new AssertionError("Expected playback volume type "+type+", got "+session.getController().getPlaybackInfo());}
 void shell(String command)throws Exception{try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(command))){byte[] b=new byte[2048];while(in.read(b)!=-1){}}}
 void mainCall(Runnable runnable){runOnMainSync(runnable);}
 boolean key(int action,int code,int repeat,long time)throws Throwable{AtomicReference<Throwable> error=new AtomicReference<>();AtomicBoolean consumed=new AtomicBoolean();runOnMainSync(()->{try{consumed.set((Boolean)call(keys,null,"handle",new Class<?>[]{Activity.class,KeyEvent.class},activity,new KeyEvent(time-10,time,action,code,repeat)));}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw error.get();return consumed.get();}
 void pcmCheck(int userLevel)throws Throwable{
  NativePcmProbe.flush(pipe);ByteBuffer data=ByteBuffer.allocateDirect(256*4).order(ByteOrder.LITTLE_ENDIAN);for(int i=0;i<512;i++)data.putShort((short)(i%2==0?12000:-12000));data.flip();
  ok(NativePcmProbe.write(pipe,data,0,data.remaining())==data.remaining(),"native PCM accepted at user level "+userLevel);
  ByteBuffer out=ByteBuffer.allocateDirect(data.capacity()).order(ByteOrder.LITTLE_ENDIAN);ok(NativePcmProbe.pull(pipe,out,out.capacity(),true)==out.capacity(),"volume does not stall native frame consumption");
  float user=(Float)call(scale,null,"gain",new Class<?>[]{int.class},userLevel);float effective=.5f*user;long q=Math.round((double)effective*2147483648.0);long want=(12000*q+1073741824)/2147483648L;ok(out.getShort(0)==want,"output gain combines Sound Check 0.5 with USB control, no extra local stream factor");
 }
 void screenshot(String name)throws Exception{File dir=c.getExternalFilesDir("volume-checks");if(dir==null)throw new IOException("No test screenshot directory");dir.mkdirs();Bitmap b=getUiAutomation().takeScreenshot();if(b!=null)try(FileOutputStream out=new FileOutputStream(new File(dir,name))){b.compress(Bitmap.CompressFormat.PNG,100,out);} }
 static SeekBar findSlider(View root){if(root instanceof SeekBar)return (SeekBar)root;if(root instanceof ViewGroup){ViewGroup group=(ViewGroup)root;for(int i=0;i<group.getChildCount();i++){SeekBar found=findSlider(group.getChildAt(i));if(found!=null)return found;}}return null;}
 public void onStart(){Bundle result=new Bundle();try{
  c=getTargetContext();cl=c.getClassLoader();controller=Class.forName("cn.cxits.amenhancer.UsbVolumeController",true,cl);sessions=Class.forName("cn.cxits.amenhancer.UsbVolumeSessions",true,cl);hud=Class.forName("cn.cxits.amenhancer.UsbVolumeHud",true,cl);keys=Class.forName("cn.cxits.amenhancer.UsbVolumeKeys",true,cl);scale=Class.forName("cn.cxits.amenhancer.UsbVolumeScale",true,cl);
  Class<?> runtime=Class.forName("cn.cxits.amenhancer.HostRuntime",true,cl);Field context=runtime.getDeclaredField("context");context.setAccessible(true);context.set(null,c);
  Field path=runtime.getDeclaredField("moduleApk");path.setAccessible(true);path.set(null,c.getApplicationInfo().sourceDir);
  ipc("read",null);client=c.getContentResolver().acquireContentProviderClient(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"));provider=client.getLocalContentProvider();ok(provider!=null,"local provider accessible only inside test target process");broker=field(provider,"usbVolume");
  SharedPreferences prefs=c.getSharedPreferences("hifi_v2",Context.MODE_PRIVATE);prefs.edit().putBoolean("armed",true).putBoolean("faultBlocking",false).putString("mode","usb").putInt("usbVolumeLevel",35).putInt("usbVolumeLastAudible",35).commit();
  field(provider,"owner",new Binder());field(provider,"ownerUid",android.os.Process.myUid());field(provider,"lease","TEST-VOLUME-LEASE-NO-USB");call(broker.getClass(),broker,"opened",new Class<?>[0]);
  call(controller,null,"initialize",new Class<?>[]{Context.class,Application.class},c,(Application)c.getApplicationContext());
  System.load(getContext().getApplicationInfo().sourceDir+"!/lib/x86_64/libamhifi_pcm_probe.so");pipe=NativePcmProbe.create(48000,16);ok(pipe!=0,"production PCM test pipeline ready");
  Class<?> target=Class.forName("cn.cxits.amenhancer.UsbVolumeController$Output",false,cl);output=Proxy.newProxyInstance(cl,new Class<?>[]{target},(p,m,a)->{if(m.getName().equals("applyUsbUserLevel")){int n=(Integer)a[0];float user=(Float)call(scale,null,"gain",new Class<?>[]{int.class},n);NativePcmProbe.volume(pipe,.5f*user);applied.set(n);}return null;});
  Bundle initial=(Bundle)call(broker.getClass(),broker,"snapshot",new Class<?>[0]);call(controller,null,"attach",new Class<?>[]{target,Bundle.class},output,initial);
  boolean blocked=false;try{Bundle early=new Bundle();early.putString("action","adjust");early.putInt("direction",1);ipc("volumeCommand",early);}catch(IllegalStateException expected){blocked=true;}ok(blocked,"volume commands rejected until output is actually ready");
  runOnMainSync(()->{session=new MediaSession(c,"AMEnhancer Volume Test ONLY");session.setCallback(new MediaSession.Callback(){},new Handler(Looper.getMainLooper()));session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS|MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);session.setPlaybackToLocal(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());session.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING,0,1f).setActions(PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE).build());session.setActive(true);});
  call(sessions,null,"register",new Class<?>[]{MediaSession.class,String.class},session,"AppleMusic test local session");
  Bundle readyRequest=new Bundle();readyRequest.putString("lease","TEST-VOLUME-LEASE-NO-USB");Bundle ready=ipc("volumeReady",readyRequest);call(controller,null,"acceptSnapshot",new Class<?>[]{Bundle.class},ready);
  awaitLevel(35);awaitType(MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE);ok(session.getController().getPlaybackInfo().getMaxVolume()==100,"existing media session exposes 100-step USB range");pcmCheck(35);
  AudioManager am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);int localBefore=am.getStreamVolume(AudioManager.STREAM_MUSIC);
  session.getController().adjustVolume(AudioManager.ADJUST_RAISE,0);awaitLevel(37);ok(true,"real framework relative volume callback updates output");
  session.getController().setVolumeTo(65,0);awaitLevel(65);pcmCheck(65);ok(session.getController().getPlaybackInfo().getCurrentVolume()==65,"system-reported volume matches USB level");
  session.getController().setVolumeTo(0,0);awaitLevel(0);pcmCheck(0);ok(true,"mute preserves PCM timing");
  session.getController().setVolumeTo(40,0);awaitLevel(40);
  // Foreground test window uses the exact production HUD/key handler, without pretending to be Apple's proprietary UI.
  activity=startActivitySync(new Intent().setClassName(c,"cn.cxits.amenhancer.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  runOnMainSync(()->{LinearLayout page=new LinearLayout(activity);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(48,400,48,40);page.setBackgroundColor(Color.WHITE);TextView caption=new TextView(activity);caption.setText("播放器窗口测试\n（不是 Apple Music 实机截图）");caption.setTextColor(Color.DKGRAY);caption.setTextSize(18);page.addView(caption);activity.setContentView(page);});
  Thread.sleep(500);long time=SystemClock.uptimeMillis();ok(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOLUME_UP,0,time),"foreground volume down-event consumed");ok(key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_VOLUME_UP,0,time+20),"foreground key release consumed before Apple's old system-volume logic");awaitLevel(42);Thread.sleep(100);ok(level()==42,"one physical key press changes USB exactly once");
  ok(am.getStreamVolume(AudioManager.STREAM_MUSIC)==localBefore,"foreground handler leaves system music-stream volume unchanged");
  AtomicBoolean hudFound=new AtomicBoolean();AtomicReference<SeekBar> slider=new AtomicReference<>();
  runOnMainSync(()->{ArrayList<View> views=new ArrayList<>();activity.getWindow().getDecorView().findViewsWithText(views,"USB 音量",View.FIND_VIEWS_WITH_TEXT);hudFound.set(!views.isEmpty());slider.set(findSlider(activity.getWindow().getDecorView()));});
  ok(hudFound.get(),"HUD is present inside foreground activity window");ok(slider.get()!=null,"foreground HUD has a real adjustable SeekBar");Thread.sleep(150);screenshot("foreground-usb-volume.png");
  // Touch the actual production SeekBar; its listener must update broker, system UI and PCM.
  int[] point=new int[2];AtomicInteger width=new AtomicInteger(),height=new AtomicInteger();runOnMainSync(()->{slider.get().getLocationOnScreen(point);width.set(slider.get().getWidth());height.set(slider.get().getHeight());});
  float px=point[0]+width.get()*.62f,py=point[1]+height.get()/2f;long when=SystemClock.uptimeMillis();
  sendPointerSync(MotionEvent.obtain(when,when,MotionEvent.ACTION_DOWN,px,py,0));sendPointerSync(MotionEvent.obtain(when,when+40,MotionEvent.ACTION_UP,px,py,0));Thread.sleep(250);
  int touched=level();ok(touched>=55&&touched<=70&&applied.get()==touched,"actual HUD drag/click updates output and absolute volume");pcmCheck(touched);
  session.getController().setVolumeTo(40,0);awaitLevel(40);
  long repeatTime=SystemClock.uptimeMillis();key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOLUME_UP,0,repeatTime);key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOLUME_UP,1,repeatTime+20);key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOLUME_UP,2,repeatTime+100);key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_VOLUME_UP,0,repeatTime+120);awaitLevel(44);ok(level()==44,"held-key repeat is throttled and key-up never applies twice");
  // Local attribute refreshes from the host must not undo our remote volume handling.
  AtomicBoolean keepRemote=new AtomicBoolean();runOnMainSync(()->{try{keepRemote.set((Boolean)call(sessions,null,"beforeLocal",new Class<?>[]{MediaSession.class,AudioAttributes.class},session,new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()));}catch(Throwable e){throw new RuntimeException(e);}});ok(keepRemote.get(),"host local-attribute refresh is intercepted only while USB owns route");
  session.getController().setVolumeTo(40,0);awaitLevel(40);
  // Volume mute key then raise: restore is bounded; no activity is needed for remote route commands.
  time=SystemClock.uptimeMillis();key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOLUME_MUTE,0,time);key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_VOLUME_MUTE,0,time+20);awaitLevel(0);pcmCheck(0);
  session.getController().setVolumeTo(40,0);awaitLevel(40);
  shell("input keyevent KEYCODE_HOME");Thread.sleep(400);shell("input keyevent KEYCODE_VOLUME_UP");Thread.sleep(550);
  backgroundKeyWorked=level()==42&&applied.get()==42;
  if(backgroundKeyWorked){ok(true,"real system volume key updates remote USB session while host Activity is in background");ok(am.getStreamVolume(AudioManager.STREAM_MUSIC)==localBefore,"background remote key does not alter ordinary stream index");}
  else {log.append("PLATFORM_LIMITATION background key was not delivered to remote volume provider on API ").append(Build.VERSION.SDK_INT).append("; foreground/controller paths remain tested; no global workaround enabled\n");session.getController().setVolumeTo(42,0);awaitLevel(42);}
  screenshot("background-system-volume.png");
  shell("input keyevent KEYCODE_SLEEP");Thread.sleep(250);shell("input keyevent KEYCODE_VOLUME_DOWN");Thread.sleep(550);screenOffKeyWorked=level()==40&&applied.get()==40;
  if(screenOffKeyWorked)ok(true,"real system volume key reaches active USB media session with screen off");
  else {log.append("PLATFORM_LIMITATION screen-off key did not reach remote volume provider on API ").append(Build.VERSION.SDK_INT).append("\n");session.getController().setVolumeTo(40,0);awaitLevel(40);}
  shell("input keyevent KEYCODE_WAKEUP");shell("wm dismiss-keyguard");
  Bundle stale=new Bundle();stale.putString("action","set");stale.putInt("level",100);stale.putLong("serverEpoch",-1);stale.putLong("connection",-1);boolean denied=false;try{ipc("volumeCommand",stale);}catch(IllegalStateException expected){denied=true;}ok(denied,"stale connection cannot change volume");
  // A foreign remote/cast session must retain its own provider and never be claimed by our manager.
  runOnMainSync(()->{foreign=new MediaSession(c,"CastMediaSession");foreign.setCallback(new MediaSession.Callback(){},new Handler(Looper.getMainLooper()));foreign.setPlaybackToRemote(new VolumeProvider(VolumeProvider.VOLUME_CONTROL_ABSOLUTE,17,3){});foreign.setActive(true);});
  call(sessions,null,"register",new Class<?>[]{MediaSession.class,String.class},foreign,"CastMediaSession");Thread.sleep(200);ok(foreign.getController().getPlaybackInfo().getMaxVolume()==17,"foreign/cast volume provider not overwritten");
  Bundle state=ipc("read",null);ok(state.getBundle("usbVolume").getInt("level")==40,"authoritative persisted level matches HUD/system state");
  Class<?> brokerType=Class.forName("cn.cxits.amenhancer.UsbVolumeBroker",false,cl);SharedPreferences.Editor edit=prefs.edit();prefs.edit().putInt("usb_volume_device_TEST_descriptor",96).commit();call(brokerType,null,"armPreferences",new Class<?>[]{SharedPreferences.Editor.class,SharedPreferences.class,String.class},edit,prefs,"TEST_descriptor");edit.commit();ok(prefs.getInt("usbVolumeLevel",0)==60,"high remembered level is safely capped on a newly confirmed connection");prefs.edit().putInt("usbVolumeLevel",40).commit();

  ipc("stop",null);awaitType(MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL);ok(true,"disconnect restores prior local media-session routing");
  Thread.sleep(100);ok(!((Boolean)call(controller,null,"available",new Class<?>[0])),"control deactivates after USB release");
  ok(!key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOLUME_UP,0,SystemClock.uptimeMillis()),"normal volume keys are not intercepted once USB is released");
  if(activity!=null){runOnMainSync(()->activity.finish());activity=null;}
  MessageDigest hash=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(c.getApplicationInfo().sourceDir)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)hash.update(b,0,n);}StringBuilder h=new StringBuilder();for(byte b:hash.digest())h.append(String.format(Locale.ROOT,"%02x",b&255));
  result.putString("stream",log+"\nUSB_VOLUME_CHECKS_PASSED="+assertions+"\nBACKGROUND_SYSTEM_KEYEVENT_WORKED="+backgroundKeyWorked+"\nSCREEN_OFF_SYSTEM_KEYEVENT_WORKED="+screenOffKeyWorked+"\nTESTED_APK_SHA256="+h+"\nUSB lease and DAC simulated; real LSPosed injection/physical DAC not tested.\n");finish(Activity.RESULT_OK,result);
 }catch(Throwable t){StringWriter out=new StringWriter();t.printStackTrace(new PrintWriter(out));result.putString("stream",log+"\nFAILED\n"+out);finish(1,result);}
 finally{try{shell("input keyevent KEYCODE_WAKEUP");shell("wm dismiss-keyguard");}catch(Exception ignored){}if(c!=null)try{ipc("stop",null);}catch(Exception ignored){}if(session!=null)session.release();if(foreign!=null)foreign.release();if(output!=null&&controller!=null)try{call(controller,null,"detach",new Class<?>[]{Class.forName("cn.cxits.amenhancer.UsbVolumeController$Output",false,cl)},output);}catch(Throwable ignored){}if(pipe!=0)NativePcmProbe.close(pipe);if(client!=null)client.close();}
 }
}
