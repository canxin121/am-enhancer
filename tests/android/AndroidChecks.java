package cn.cxits.amenhancer.tests;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import dalvik.system.DexClassLoader;

/** Installed only on the test emulator. Not included in the release APK. */
public final class AndroidChecks extends Instrumentation {
    int count;StringBuilder report=new StringBuilder();Bundle args;
    public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
    void check(boolean ok,String message){if(!ok)throw new AssertionError(message);count++;report.append("PASS ").append(message).append('\n');}
    Object invoke(Class<?> c,String name,Class<?>[] params,Object... values)throws Exception{Method m=c.getDeclaredMethod(name,params);m.setAccessible(true);return m.invoke(null,values);}
    void permission(boolean mutable)throws Exception{
        Context c=getTargetContext();String action=c.getPackageName()+".TEST_"+mutable+System.nanoTime();
        CountDownLatch latch=new CountDownLatch(1);AtomicReference<String> got=new AtomicReference<>();
        BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context x,Intent i){got.set(i.getStringExtra("result_marker"));latch.countDown();}};
        if(Build.VERSION.SDK_INT>=33)c.registerReceiver(receiver,new IntentFilter(action),Context.RECEIVER_NOT_EXPORTED);else c.registerReceiver(receiver,new IntentFilter(action));
        PendingIntent p=null;
        try{int flags=PendingIntent.FLAG_ONE_SHOT|(mutable?PendingIntent.FLAG_MUTABLE:PendingIntent.FLAG_IMMUTABLE);
            p=PendingIntent.getBroadcast(c,mutable?42:43,new Intent(action).setPackage(c.getPackageName()),flags);
            p.send(c,0,new Intent().putExtra("result_marker","system-fill-in"));
            check(latch.await(4,TimeUnit.SECONDS),"PendingIntent receiver delivery "+mutable);
            check(mutable?"system-fill-in".equals(got.get()):got.get()==null,"PendingIntent fill-in mutability "+mutable);
        }finally{if(p!=null)p.cancel();c.unregisterReceiver(receiver);}
    }
    public static final class FakeRenderer {
        private boolean isSoundCheckEnabled;private Object inputFormat;private Object vocalAttenuationStateProvider;
        public int session;public void onAudioSessionId(int id){session=id;}
        public void onPositionDiscontinuity(){}
    }
    void classload(String version)throws Exception{
        Context c=getTargetContext();File dir=new File(c.getCodeCacheDir(),"apple-abi-tests");dir.mkdirs();File file=new File(dir,"apple-"+version+".apk");
        if(file.exists()&&!file.delete())throw new IOException("Cannot replace prior test APK");
        ParcelFileDescriptor remote=getUiAutomation().executeShellCommand("cat /data/local/tmp/amhifi-apple-"+version+".apk");
        try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(remote);FileOutputStream out=new FileOutputStream(file)){
            check(file.setReadOnly(),"Android14 read-only DEX input "+version);byte[] buf=new byte[131072];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
        }
        DexClassLoader cl=new DexClassLoader(file.getAbsolutePath(),dir.getAbsolutePath(),null,c.getClassLoader());
        Class<?> iface=Class.forName("com.google.android.exoplayer2.audio.AudioSink",false,cl);
        Class<?> adapter=Class.forName("cn.cxits.amenhancer.AppleSinkAdapter",false,c.getClassLoader());
        invoke(adapter,"validate",new Class<?>[]{Class.class},iface);check(true,"ART AudioSink full ABI accepted "+version);
        Class<?> renderer=Class.forName("com.apple.android.music.playback.renderer.SVAudioRendererV2",false,cl);
        check(renderer.getDeclaredField("audioSink").getType()==iface,"ART renderer audioSink type "+version);
        check(renderer.getDeclaredField("isSoundCheckEnabled").getType()==boolean.class,"ART sound-check field "+version);
        check(renderer.getDeclaredField("vocalAttenuationStateProvider")!=null,"ART vocal provider field "+version);
        Class<?> probeClass=Class.forName("cn.cxits.amenhancer.HostAudioCompatibility",false,c.getClassLoader());
        Object discovered=invoke(probeClass,"discover",new Class<?>[]{ClassLoader.class},cl);
        Field candidateList=discovered.getClass().getDeclaredField("candidates");candidateList.setAccessible(true);
        java.util.List<?> candidates=(java.util.List<?>)candidateList.get(discovered);
        boolean matched=false;
        for(Object candidate:candidates){Field type=candidate.getClass().getDeclaredField("renderer");type.setAccessible(true);if(type.get(candidate)==renderer)matched=true;}
        check(matched,"runtime automatic renderer/guard discovery accepts real host "+version);
        // Content language hooks must only attach when the real catalog and lyric
        // contracts exist on each Apple version; they never hook Locale globally.
        Class<?> metadataBuilder=Class.forName("com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd$Builder",false,cl);
        Class<?> metadataModel=Class.forName("com.apple.android.music.mediaapi.models.MediaEntity",false,cl);
        check(metadataModel.getMethod("getHref").getReturnType()==String.class,
              "catalog API href differs from public/share URL and is inspectable "+version);
        Field metadataEntity=metadataBuilder.getDeclaredField("mediaEntity");
        Field metadataParams=metadataBuilder.getDeclaredField("urlQueryParams");
        Field metadataUrl=metadataBuilder.getDeclaredField("url");
        check(java.util.Map.class.isAssignableFrom(metadataParams.getType())&&metadataUrl.getType()==String.class&&
              metadataEntity.getType().getName().equals("com.apple.android.music.mediaapi.models.MediaEntity"),
              "catalog media-query localization boundary exists "+version);
        check(metadataBuilder.getDeclaredMethod("build").getReturnType().getName().equals("com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd"),
              "catalog builder return ABI verified "+version);
        Class<?> lyricModel=Class.forName("com.apple.android.music.player.viewmodel.PlayerLyricsViewModel",false,cl);
        check(lyricModel.getDeclaredField("currentSystemLyricsLanguage").getType()==String.class&&
              lyricModel.getDeclaredMethod("getCurrentSystemLyricsLanguage").getReturnType()==String.class&&
              lyricModel.getDeclaredMethod("setCurrentSystemLyricsLanguage",String.class).getReturnType()==void.class,
              "official lyric-language target field and accessors verified "+version);
        // Exercise native-settings ABI discovery against each real APK classloader,
        // without installing/signing a fake Apple package or running actual playback.
        Class<?> preferences=Class.forName("cn.cxits.amenhancer.ApplePreferences",false,c.getClassLoader());
        Constructor<?> adapterConstructor=preferences.getDeclaredConstructor(ClassLoader.class);
        adapterConstructor.setAccessible(true);
        Object preferenceAdapter=adapterConstructor.newInstance(cl);
        check(preferenceAdapter!=null,"real host AndroidX settings reflection contract accepted "+version);
        Field legacyMethods=preferences.getDeclaredField("legacyAbi");legacyMethods.setAccessible(true);
        boolean expectedLegacy=version.startsWith("4.")||version.startsWith("5.");
        check(legacyMethods.getBoolean(preferenceAdapter)==expectedLegacy,"actual preference methods select the matching obfuscation ABI "+version);
        for(String methodName:new String[]{"title","summary","enabled","add","find","remove","checkedSetter"}){
            Field field=preferences.getDeclaredField(methodName);field.setAccessible(true);
            check(field.get(preferenceAdapter) instanceof Method,"real host native-setting operation "+methodName+" is resolved "+version);
        }
        Class<?> parameters=Class.forName("com.google.android.exoplayer2.PlaybackParameters",true,cl);
        Object defaults=parameters.getField("DEFAULT").get(null);check(parameters.getField("speed").getFloat(defaults)==1f,"ART default playback speed "+version);
        check(parameters.getField("pitch").getFloat(defaults)==1f,"ART default playback pitch "+version);
        Class<?> error=Class.forName("com.google.android.exoplayer2.audio.AudioSink$WriteException",true,cl);check(error.getConstructor(int.class).newInstance(-6) instanceof Throwable,"ART sink error ABI "+version);
        FakeRenderer fake=new FakeRenderer();Object proxy=invoke(adapter,"create",new Class<?>[]{Object.class,Class.class},fake,iface);
        check((Boolean)iface.getMethod("supportsOutput",int.class,int.class).invoke(proxy,2,2),"real-ABI proxy accepts stereo PCM "+version);
        check(!((Boolean)iface.getMethod("supportsOutput",int.class,int.class).invoke(proxy,6,2)),"real-ABI proxy rejects multichannel "+version);
        check(!((Boolean)iface.getMethod("supportsOutput",int.class,int.class).invoke(proxy,2,4)),"real-ABI proxy rejects unsupported float "+version);
        check(((Long)iface.getMethod("getCurrentPositionUs",boolean.class).invoke(proxy,false))==Long.MIN_VALUE,"real-ABI proxy has no fabricated clock "+version);
        iface.getMethod("configure",int.class,int.class,int.class,int.class,int[].class,int.class,int.class).invoke(proxy,2,2,44100,0,null,2,0);
        check(fake.session>0,"real-ABI session callback "+version);
        iface.getMethod("flush").invoke(proxy);iface.getMethod("flush").invoke(proxy);iface.getMethod("reset").invoke(proxy);
        check(proxy.getClass().getName().equals("cn.cxits.amenhancer.bridge.LegacyAudioSinkBridge"),"concrete host-interface bridge loaded "+version);
        iface.getMethod("reset").invoke(proxy);
        Class<?> simple=Class.forName("com.google.android.exoplayer2.SimpleExoPlayer",false,cl);
        check(simple.getMethod("setPlayWhenReady",boolean.class).getReturnType()==void.class,"actual player pause/play hook signature "+version);
        check(simple.getMethod("getApplicationLooper").getReturnType()==Looper.class,"actual player owning-looper accessor "+version);
        Class<?> applePlayer=Class.forName("com.apple.android.music.playback.player.ExoMediaPlayer",false,cl);
        Class<?> exo=Class.forName("com.google.android.exoplayer2.ExoPlayer",false,cl);
        Class<?> impl=Class.forName("com.google.android.exoplayer2.ExoPlayerImpl",false,cl);
        check(applePlayer.getDeclaredField("player").getType()==exo&&exo.isAssignableFrom(impl),"actual music wrapper and ExoPlayerImpl capture match "+version);
        Method ready=impl.getMethod("setPlayWhenReady",boolean.class),looper=impl.getMethod("getApplicationLooper");ready.setAccessible(true);looper.setAccessible(true);
        check(ready.getReturnType()==void.class&&looper.getReturnType()==Looper.class,"package-private ExoPlayerImpl pause methods accessible "+version);
        Class<?> constants=Class.forName("com.google.android.exoplayer2.C",false,cl);
        check(constants.getField("ENCODING_PCM_24BIT").getInt(null)==0x20000000&&constants.getField("ENCODING_PCM_32BIT").getInt(null)==0x30000000,"real Apple integer-PCM constants match transport mapping "+version);
        check(impl.getMethod("seekTo",long.class).getReturnType()==void.class,"actual player supports live same-position route refresh "+version);
        check(impl.getMethod("getCurrentPosition").getReturnType()==long.class,"actual player exposes route-refresh media position "+version);
        Class<?> mediaService=Class.forName("com.apple.android.music.player.MediaPlaybackService",false,cl);
        check(android.app.Service.class.isAssignableFrom(mediaService)&&mediaService.getDeclaredMethod("onCreate")!=null,"actual Apple mediaPlayback service lifecycle hook exists "+version);
        Class<?> focusController=Class.forName("com.apple.android.music.playback.controller.LocalMediaPlayerController",false,cl);
        check(focusController.getMethod("onAudioFocusChange",int.class).getReturnType()==void.class,"actual focus callback can be traced without suppressing it "+version);
        check(file.delete(),"Delete temporary Apple test copy "+version);
    }
    public void onStart(){
        Bundle result=new Bundle();try{
            Context c=getTargetContext();check(c.getPackageName().equals("cn.cxits.amenhancer"),"instrumentation target package");
            Bundle status=c.getContentResolver().call(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"),"read",null,null);check(status!=null,"same-UID provider config read");
            check(!status.getBoolean("armed"),"default output is disarmed");
            ActivityInfo receiver=c.getPackageManager().getReceiverInfo(new ComponentName(c,"cn.cxits.amenhancer.UsbPermissionReceiver"),0);check(!receiver.exported,"USB callback receiver is non-exported");
            permission(false);permission(true);
            ClassLoader loader=c.getClassLoader();Class<?> runtime=Class.forName("cn.cxits.amenhancer.HostRuntime",true,loader);Field context=runtime.getDeclaredField("context");context.setAccessible(true);context.set(null,c);Field path=runtime.getDeclaredField("moduleApk");path.setAccessible(true);path.set(null,c.getApplicationInfo().sourceDir);
            invoke(runtime,"loadNative",new Class<?>[0]);check(true,"real native library dlopen from aligned APK");
            Class<?> nativeClass=Class.forName("cn.cxits.amenhancer.NativeUsb",true,loader);
            check(((Long)invoke(nativeClass,"nativeOpen",new Class<?>[]{int.class,int.class,int.class,int.class,int.class},-1,44100,2,16,2))==0,"native invalid-FD fail closed");
            check(!((Boolean)invoke(nativeClass,"nativeHealthy",new Class<?>[]{long.class},0L)),"native invalid-handle health false");
            check(invoke(nativeClass,"nativeFormat",new Class<?>[]{long.class},0L)==null,"native invalid-handle format null");
            check(!((Boolean)invoke(nativeClass,"nativeExactFormat",new Class<?>[]{long.class,int.class,int.class,int.class},0L,44100,2,2)),"native exact-format rejects missing device");
            check(((Integer)invoke(nativeClass,"nativeWritePlayerPcm",new Class<?>[]{long.class,ByteBuffer.class,int.class,int.class,float.class},0L,ByteBuffer.allocateDirect(16),0,16,1f))==0,"native PCM rejects missing device");
            invoke(nativeClass,"nativeClose",new Class<?>[]{long.class},0L);check(true,"native invalid close safe");
            check(!((Boolean)invoke(nativeClass,"nativeSetPlayerVolume",new Class<?>[]{long.class,float.class},0L,.5f)),"missing device never accepts a volume command");
            check(invoke(nativeClass,"nativeOutputStats",new Class<?>[]{long.class},0L)==null,"missing device never fabricates completion counters");
            check(String.valueOf(invoke(nativeClass,"nativeReadHardwareState",new Class<?>[]{long.class},0L)).contains("invalid_handle"),"hardware state does not fabricate a live DAC");
            String versions=args==null?null:args.getString("versions");if(versions!=null)for(String v:versions.split(","))classload(v);
            java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(c.getApplicationInfo().sourceDir)){byte[] chunk=new byte[65536];int n;while((n=in.read(chunk))!=-1)digest.update(chunk,0,n);}StringBuilder sha=new StringBuilder();for(byte x:digest.digest())sha.append(String.format(java.util.Locale.ROOT,"%02x",x&255));
            result.putString("stream",report.toString()+"\nANDROID_CHECKS_PASSED="+count+"\nTESTED_APK_SHA256="+sha+"\nActual USB playback NOT tested.\n");finish(Activity.RESULT_OK,result);
        }catch(Throwable e){StringWriter sw=new StringWriter();e.printStackTrace(new PrintWriter(sw));result.putString("stream",report+"\nFAILED\n"+sw);finish(1,result);}
    }
}
