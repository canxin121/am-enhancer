package cn.cxits.amenhancer;
import android.content.*;
/** Restore Android USB handler eligibility after replacing a previous build that disabled it. */
public final class UsbPackageUpdatedReceiver extends BroadcastReceiver {
 @Override public void onReceive(Context context,Intent intent){
  if(intent==null||!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))return;
  try{UsbAttachLaunchPolicy.restoreSystemEligibility(context);UsbAttachLaunchPolicy.dropLegacyPreference(context);}
  catch(Throwable error){android.util.Log.w("AMEnhancer","USB default-handler migration deferred",error);}
 }
}
