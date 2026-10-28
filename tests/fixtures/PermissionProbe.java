package cn.cxits.amenhancer.fixture;
import android.app.Activity;
import android.content.Context;
import android.os.*;
import android.net.Uri;
import android.util.Log;
import android.widget.TextView;
/** Harmless test fixture, never distributed in the module and never used to request USB permission. */
public final class PermissionProbe extends Activity {
    public void onCreate(Bundle b){super.onCreate(b);TextView v=new TextView(this);v.setText("AM Enhancer TEST FIXTURE — not Apple Music");setContentView(v);
        boolean host=getPackageName().equals("com.apple.android.music");StringBuilder result=new StringBuilder();
        try{
            boolean allowed=false;try{Bundle state=getContentResolver().call(Uri.parse("content://cn.cxits.amenhancer.config/control"),"read",null,null);allowed=state!=null;}catch(SecurityException expected){result.append("READ_DENIED ");}
            if(allowed!=host)throw new AssertionError("Unexpected provider read result");
            if(allowed){result.append("HOST_UID_READ_ALLOWED ");Context module=createPackageContext("cn.cxits.amenhancer",CONTEXT_INCLUDE_CODE|CONTEXT_IGNORE_SECURITY);
                Class<?> runtime=Class.forName("cn.cxits.amenhancer.HostRuntime",true,module.getClassLoader());
                java.lang.reflect.Field hostContext=runtime.getDeclaredField("context");hostContext.setAccessible(true);hostContext.set(null,this);
                java.lang.reflect.Field modulePath=runtime.getDeclaredField("moduleApk");modulePath.setAccessible(true);modulePath.set(null,module.getApplicationInfo().sourceDir);
                java.lang.reflect.Method load=runtime.getDeclaredMethod("loadNative");load.setAccessible(true);load.invoke(null);
                Class<?> usb=Class.forName("cn.cxits.amenhancer.NativeUsb",true,module.getClassLoader());
                java.lang.reflect.Method probe=usb.getDeclaredMethod("nativeOpen",int.class,int.class,int.class,int.class,int.class);probe.setAccessible(true);
                if(((Long)probe.invoke(null,-1,44100,2,16,2))!=0L)throw new AssertionError("invalid fd accepted");
                result.append("HOST_UID_NATIVE_DLOPEN_OK ");boolean protectedStop=false;try{getContentResolver().call(Uri.parse("content://cn.cxits.amenhancer.config/control"),"stop",null,null);}catch(SecurityException e){protectedStop=e.getMessage().contains("UI only");}if(!protectedStop)throw new AssertionError("UI-only stop was not protected");result.append("UI_ONLY_STOP_REJECTED ");for(String action:new String[]{"diagnosticTail","diagnosticClear","diagnosticOptions"}){boolean deny=false;try{getContentResolver().call(Uri.parse("content://cn.cxits.amenhancer.config/control"),action,null,new Bundle());}catch(SecurityException e){deny=e.getMessage().contains("UI only");}if(!deny)throw new AssertionError("Host improperly accessed diagnostic history: "+action);}result.append("HOST_LOG_HISTORY_DENIED ");Bundle command=new Bundle();command.putString("action","adjust");command.putInt("direction",1);boolean volumeDenied=false;try{getContentResolver().call(Uri.parse("content://cn.cxits.amenhancer.config/control"),"volumeCommand",null,command);}catch(SecurityException|IllegalStateException expected){volumeDenied=true;}if(!volumeDenied)throw new AssertionError("host without USB lease altered user volume");result.append("VOLUME_WITHOUT_LEASE_DENIED ");
                boolean disarmed=false;try{Bundle extra=new Bundle();extra.putBinder("client",new Binder());getContentResolver().call(Uri.parse("content://cn.cxits.amenhancer.config/control"),"acquire",null,extra);}catch(SecurityException e){disarmed=e.getMessage().contains("not armed");}if(!disarmed)throw new AssertionError("Disarmed USB gate unexpectedly bypassed");result.append("USB_NOT_ARMED_REJECTED ");}
            Log.i("AMEnhancerPolicyProbe","PROBE_PASS package="+getPackageName()+" uid="+android.os.Process.myUid()+" "+result);
        }catch(Throwable e){Log.e("AMEnhancerPolicyProbe","PROBE_FAIL package="+getPackageName(),e);}finally{finish();}
    }
}
