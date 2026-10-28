package org.research.amhifi;
import android.app.Activity;
import android.content.*;
import android.hardware.usb.*;
import android.os.*;
/** Invoked only after Android selects this USB handler (once or as the system default).
 * Local USB exclusive state controls audio, not whether a system-selected app may open music. */
public final class UsbAutoAttachActivity extends Activity {
 private static final long DEDUPE_MS=3000;
 protected void onCreate(Bundle saved){super.onCreate(saved);handle(getIntent());}
 protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);handle(intent);}
 private void handle(Intent intent){
  try{
   if(intent==null||!UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction()))return;
   android.content.SharedPreferences p=ConfigProvider.prefs(this);
   // SystemUI, not SharedPreferences, chooses whether this package is the default handler.
   boolean automatic=p.getBoolean("usbAutoEnabled",false);
   UsbDevice supplied=intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
   UsbManager usb=(UsbManager)getSystemService(USB_SERVICE);
   if(supplied==null||usb==null)return;
   UsbDevice actual=usb.getDeviceList().get(supplied.getDeviceName());
   boolean present=actual!=null&&actual.getVendorId()==supplied.getVendorId()&&actual.getProductId()==supplied.getProductId();
   boolean dac=present&&AutomaticUsb.audioOutput(actual);
   boolean authorized=present&&usb.hasPermission(actual);
   if(!present||!dac){DiagnosticLog.get(this).record("AUTO_ATTACH_IGNORED","missing_or_not_audio_output","I","module",android.os.Process.myUid(),android.os.Process.myPid());return;}
   if(automatic){
    // Provider initialization and explicit retry also work if the module had been killed while unplugged.
    try{getContentResolver().call(ConfigProvider.URI,"usbAttached",null,Bundle.EMPTY);}catch(Throwable error){DiagnosticLog.get(this).record("AUTO_ATTACH_RETRY_FAILED",error.getClass().getSimpleName(),"W","module",android.os.Process.myUid(),android.os.Process.myPid());}
   }
   if(!UsbAttachLaunchPolicy.shouldLaunch(present,dac,authorized))return;
   long now=SystemClock.elapsedRealtime(),last=p.getLong("lastAppleUsbLaunchElapsed",-1);
   String id=actual.getDeviceName()+"#"+actual.getDeviceId();
   if(id.equals(p.getString("lastAppleUsbLaunchId",""))&&last>=0&&now>=last&&now-last<DEDUPE_MS)return;
   Intent open=getPackageManager().getLaunchIntentForPackage(HostApp.PACKAGE);
   if(open==null||!(HostApp.PACKAGE.equals(open.getPackage())||(open.getComponent()!=null&&HostApp.PACKAGE.equals(open.getComponent().getPackageName())))){
    DiagnosticLog.get(this).record("AUTO_APP_OPEN_UNAVAILABLE","Apple Music has no launcher activity in current user","W","module",android.os.Process.myUid(),android.os.Process.myPid());return;
   }
   open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
   startActivity(open);
   p.edit().putString("lastAppleUsbLaunchId",id).putLong("lastAppleUsbLaunchElapsed",now).apply();
   DiagnosticLog.get(this).record("AUTO_APP_OPENED","Android USB attach activity launched installed Apple Music; no autoplay or USB-permission bypass","I","module",android.os.Process.myUid(),android.os.Process.myPid());
  }catch(Throwable failure){
   DiagnosticLog.get(this).record("AUTO_APP_OPEN_FAILED",failure.getClass().getSimpleName()+": "+LogPrivacy.clean(failure.getMessage(),180),"W","module",android.os.Process.myUid(),android.os.Process.myPid());
  }finally{finish();}
 }
}
