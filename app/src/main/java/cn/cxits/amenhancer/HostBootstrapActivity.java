package cn.cxits.amenhancer;
import android.app.Activity;
import android.content.*;
import android.os.Bundle;

/** Explicit foreground visibility bootstrap only. No settings UI, USB grant, gain change or arbitrary target. */
public final class HostBootstrapActivity extends Activity {
    static final String ACTION="cn.cxits.amenhancer.CONNECT_HOST";
    protected void onCreate(Bundle saved){
        super.onCreate(saved);setResult(RESULT_CANCELED);
        final String caller=getCallingPackage();final ComponentName callingActivity=getCallingActivity();
        if(!ACTION.equals(getIntent().getAction())||!HostApp.PACKAGE.equals(caller)||callingActivity==null||!HostApp.PACKAGE.equals(callingActivity.getPackageName())){
            android.util.Log.w("AMEnhancer","HOST_ACCESS_DENIED: bootstrap requires platform-verified Apple startActivityForResult caller");finish();return;
        }
        try{
            // Intent extras/referrer strings are deliberately ignored. The exact installed host remains the only peer.
            int uid=getPackageManager().getPackageUid(HostApp.PACKAGE,0);
            if(!HostApp.ownsCallingUid(this,uid))throw new SecurityException("Host identity unavailable in this user/profile");
            Bundle state=getContentResolver().call(ConfigProvider.URI,"read",null,null);
            if(state==null)throw new IllegalStateException("Module control provider did not start");
            int flags=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
            grantUriPermission(HostApp.PACKAGE,ConfigProvider.URI,flags);
            DiagnosticLog.get(this).record("HOST_ACCESS_GRANTED","exact control URI granted to installed host UID="+uid+"; no USB authorization or audio settings changed","I","module",android.os.Process.myUid(),android.os.Process.myPid());
            setResult(RESULT_OK,new Intent().setData(ConfigProvider.URI).addFlags(flags).putExtra("accessProtocol",1));
        }catch(Throwable error){
            DiagnosticLog.get(this).record("HOST_ACCESS_FAILED",error.getClass().getSimpleName()+": "+error.getMessage(),"E","module",android.os.Process.myUid(),android.os.Process.myPid());
            setResult(RESULT_CANCELED,new Intent().putExtra("accessError",LogPrivacy.clean(error.getMessage(),500)));
        }finally{finish();}
    }
}
