package cn.cxits.amenhancer;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Last-resort, user-invisible permission bootstrap during an actual Apple
 * foreground Activity resume. Android can discard/defer app-to-app broadcasts;
 * the existing transparent HostBootstrapActivity instead verifies a real
 * startActivityForResult caller and grants only the exact read-only URI.
 * No settings page, USB permission, audio route change, or preference write. */
final class HostColdStartupConnector implements Application.ActivityLifecycleCallbacks {
    private static final AtomicBoolean installed=new AtomicBoolean();
    private final AtomicInteger attempts=new AtomicInteger();
    private long nextAllowedMs;
    static void install(Application app){
        if(app!=null&&installed.compareAndSet(false,true))
            app.registerActivityLifecycleCallbacks(new HostColdStartupConnector());
    }
    private void foreground(Activity activity){
        if(activity==null||!HostApp.PACKAGE.equals(activity.getPackageName())
                ||activity.isFinishing()||activity.isDestroyed())return;
        if(HostRuntime.coldConfigApplied.get())return;
        // Already bootstrapped: the foreground activity will resume when the
        // exact URI grant has been delivered; retry config off the UI thread.
        if(attempts.get()>0)HostRuntime.refreshColdConfigSoon();
        if(!HostRuntime.coldConfigAccessMissing)return;
        long now=SystemClock.elapsedRealtime();
        if(now<nextAllowedMs||attempts.get()>=2)return;
        nextAllowedMs=now+10000L;
        int attempt=attempts.incrementAndGet();
        try{
            ModuleAccess.connect(activity);
            HostRuntime.log("HOST_ACCESS_ACTIVITY_BOOTSTRAP","attempt="+attempt
                +" mechanism=platform_caller_verified no_settings_ui=true");
        }catch(RuntimeException unavailable){
            HostRuntime.log("HOST_ACCESS_ACTIVITY_DEFERRED",
                "attempt="+attempt+" reason="+unavailable.getClass().getSimpleName());
        }
    }
    @Override public void onActivityResumed(Activity activity){foreground(activity);}
    @Override public void onActivityCreated(Activity activity,Bundle state){}
    @Override public void onActivityStarted(Activity activity){}
    @Override public void onActivityPaused(Activity activity){}
    @Override public void onActivityStopped(Activity activity){}
    @Override public void onActivitySaveInstanceState(Activity activity,Bundle outState){}
    @Override public void onActivityDestroyed(Activity activity){}
}
