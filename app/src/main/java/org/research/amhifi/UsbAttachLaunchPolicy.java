package org.research.amhifi;
import android.content.*;
import android.content.pm.PackageManager;

/** Android SystemUI owns the per-DAC "Always open" choice. No module-owned auto-launch toggle. */
final class UsbAttachLaunchPolicy {
 static final String LEGACY_LOCAL_SETTING="launchAppleOnDacAttach";
 static boolean shouldLaunch(boolean physicallyPresent,boolean usbAudioOutput,boolean systemGranted){
  return physicallyPresent&&usbAudioOutput&&systemGranted;
 }
 /** Older APKs disabled this Activity when a *module* toggle was off. Undo that override. */
 static void restoreSystemEligibility(Context c){
  ComponentName entry=new ComponentName(c,UsbAutoAttachActivity.class);
  PackageManager pm=c.getPackageManager();
  if(pm.getComponentEnabledSetting(entry)!=PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
   pm.setComponentEnabledSetting(entry,PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,PackageManager.DONT_KILL_APP);
 }
 /** Previous local preference never represented Android's actual USB-default-app database. */
 static boolean dropLegacyPreference(Context c){
  android.content.SharedPreferences p=ConfigProvider.prefs(c);
  return !p.contains(LEGACY_LOCAL_SETTING)||p.edit().remove(LEGACY_LOCAL_SETTING).commit();
 }
 private UsbAttachLaunchPolicy(){}
}
