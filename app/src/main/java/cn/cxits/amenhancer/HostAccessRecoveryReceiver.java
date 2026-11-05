package cn.cxits.amenhancer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

/** Host-initiated repair if update-time broadcast/grant was lost or delayed.
 * Does not return any data to the broadcaster. Never broadens the target
 * beyond the installed Apple UID and the exact module control read URI. */
public final class HostAccessRecoveryReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        if(context==null||intent==null
                ||!ModuleAccess.COLD_ACCESS_ACTION.equals(intent.getAction())
                ||!ModuleAccess.MODULE.equals(context.getPackageName()))return;
        try{
            int appleUid=context.getPackageManager().getPackageUid(HostApp.PACKAGE,0);
            if(appleUid<=0||!HostApp.ownsCallingUid(context,appleUid))return;
            // Android 14+ supplies unforgeable broadcast sender UID. Older
            // platforms cannot provide it; they still grant ONLY the intended
            // Apple app a fixed read URI, never to the broadcast sender.
            if(Build.VERSION.SDK_INT>=34&&getSentFromUid()!=appleUid){
                Log.w("AMEnhancer","HOST_ACCESS_COLD_DENIED: sender UID is not installed host");
                return;
            }
            int read=Intent.FLAG_GRANT_READ_URI_PERMISSION;
            try{
                context.grantUriPermission(HostApp.PACKAGE,ConfigProvider.URI,
                    read|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                Log.i("AMEnhancer","HOST_ACCESS_COLD_GRANTED: exact Apple URI read; persistable offered");
            }catch(SecurityException persistentUnavailable){
                context.grantUriPermission(HostApp.PACKAGE,ConfigProvider.URI,read);
                Log.i("AMEnhancer","HOST_ACCESS_COLD_TEMPORARY: exact Apple URI read");
            }
        }catch(PackageManager.NameNotFoundException|SecurityException denied){
            Log.w("AMEnhancer","HOST_ACCESS_COLD_FAILED: "+denied.getClass().getSimpleName());
        }catch(RuntimeException failure){
            Log.w("AMEnhancer","HOST_ACCESS_COLD_UNAVAILABLE: "+failure.getClass().getSimpleName());
        }
    }
}
