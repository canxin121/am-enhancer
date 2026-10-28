package org.research.amhifi;
import android.content.*;
import android.content.pm.PackageManager;
/** Persisted user choices, independent of connected-device state or a transient USB lease. */
final class UsbAttachLaunchPolicy {
 static final String PREF_LAUNCH="launchAppleOnDacAttach";
 static boolean interested(boolean automaticUsb,boolean launchMusic){return automaticUsb||launchMusic;}
 static boolean shouldLaunch(boolean enabled,boolean present,boolean audioOutput,boolean authorized){return enabled&&present&&audioOutput&&authorized;}
 static boolean enabled(Context c){return ConfigProvider.prefs(c).getBoolean(PREF_LAUNCH,false);}
 static void synchronize(Context c){
  android.content.SharedPreferences p=ConfigProvider.prefs(c);
  boolean desired=interested(p.getBoolean("usbAutoEnabled",false),enabled(c));
  setEnabled(c,desired);
 }
 static void setEnabled(Context c,boolean enabled){
  ComponentName name=new ComponentName(c,UsbAutoAttachActivity.class);
  PackageManager pm=c.getPackageManager();
  int state=enabled?PackageManager.COMPONENT_ENABLED_STATE_ENABLED:PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
  if(pm.getComponentEnabledSetting(name)!=state)
   pm.setComponentEnabledSetting(name,state,PackageManager.DONT_KILL_APP);
 }
 private UsbAttachLaunchPolicy(){}
}
