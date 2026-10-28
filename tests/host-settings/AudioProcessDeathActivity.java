package cn.cxits.amenhancer.fixture;
import android.app.Activity;import android.os.*;import android.content.*;import java.lang.reflect.*;import java.io.*;import java.nio.charset.StandardCharsets;
/** TEST ONLY: intentionally leave the metadata Binder open so process-death cleanup can be verified externally. */
public final class AudioProcessDeathActivity extends Activity {
 Object keepAlive;
 public void onCreate(Bundle saved){super.onCreate(saved);try{
  Context module=createPackageContext("cn.cxits.amenhancer",CONTEXT_INCLUDE_CODE|CONTEXT_IGNORE_SECURITY);ClassLoader loader=module.getClassLoader();Class<?> type=Class.forName("cn.cxits.amenhancer.PlatformPlayerBridge",true,loader),callback=Class.forName("cn.cxits.amenhancer.PlatformPlayerBridge$Commands",true,loader);
  Object command=Proxy.newProxyInstance(loader,new Class<?>[]{callback},(p,m,a)->null);Method open=type.getDeclaredMethod("open",Context.class,callback);open.setAccessible(true);keepAlive=open.invoke(null,this,command);Method state=type.getDeclaredMethod("state",int.class),id=type.getDeclaredMethod("id");state.setAccessible(true);id.setAccessible(true);state.invoke(keepAlive,2);
  File dir=getExternalFilesDir("audio-death-test");dir.mkdirs();try(FileOutputStream out=new FileOutputStream(new File(dir,"record.txt"))){out.write((id.invoke(keepAlive)+" "+android.os.Process.myUid()+" "+android.os.Process.myPid()).getBytes(StandardCharsets.UTF_8));}
 }catch(Throwable e){android.util.Log.e("AMEnhancerDeathTest","setup failed",e);}}
}
