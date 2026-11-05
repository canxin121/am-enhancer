package cn.cxits.amenhancer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.Log;

/** Restore the existing exact-URI host read permission after our APK is replaced.
 * Android may revoke provider visibility/grants on replacement; the ordinary
 * runtimeHello poll must then work before a user opens the native settings UI.
 * This grants only the installed, platform-resolved Apple Music package, never
 * arbitrary callers, other URIs, USB permission, or access to other apps. */
public final class HostAccessPackageUpdatedReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        if(context==null||intent==null
                ||!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())
                ||!ModuleAccess.MODULE.equals(context.getPackageName()))return;
        try{
            int uid=context.getPackageManager().getPackageUid(HostApp.PACKAGE,0);
            if(uid<=0||!HostApp.ownsCallingUid(context,uid))return;
            int flags=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
            try{
                context.grantUriPermission(HostApp.PACKAGE,ConfigProvider.URI,flags);
                Log.i("AMEnhancer","HOST_ACCESS_UPDATE_GRANT: exact module control read; persistable flag offered; no UI or USB changes");
            }catch(SecurityException persistentUnavailable){
                // A restricted ROM may refuse the persistable flag while
                // permitting an ordinary read grant. Keep the same exact host
                // and URI, never request write permission or broaden scope.
                context.grantUriPermission(HostApp.PACKAGE,ConfigProvider.URI,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Log.i("AMEnhancer","HOST_ACCESS_UPDATE_TEMPORARY: exact read grant; runtime will retry persistence");
            }
        }catch(PackageManager.NameNotFoundException|SecurityException unavailable){
            // An absent host, separate Android user/profile, or restrictive ROM
            // must not stop the module replacement broadcast or widen access.
            Log.w("AMEnhancer","HOST_ACCESS_UPDATE_GRANT_UNAVAILABLE: "+unavailable.getClass().getSimpleName());
        }catch(RuntimeException failure){
            Log.w("AMEnhancer","HOST_ACCESS_UPDATE_GRANT_FAILED: "+failure.getClass().getSimpleName());
        }
    }
}
