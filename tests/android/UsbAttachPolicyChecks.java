package org.research.amhifi.tests;

import android.app.Instrumentation;
import android.content.*;
import android.content.pm.*;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.lang.reflect.*;
import java.security.*;
import java.util.*;

/** Real Android PackageManager component persistence, provider policies, detach and reconnect.
 * This synthetic host fixture has no USB hardware; no DAC output or real launcher permission is claimed. */
public final class UsbAttachPolicyChecks extends Instrumentation {
 private static final Uri CONTROL=Uri.parse("content://org.research.amhifi.config/control");
 private Context app;private SharedPreferences prefs;private ContentProviderClient client;private int assertions;
 private final StringBuilder log=new StringBuilder();
 public void onCreate(Bundle args){super.onCreate(args);start();}
 private void ok(boolean yes,String name){assertions++;if(!yes)throw new AssertionError(name);log.append("PASS ").append(name).append('\n');}
 private Bundle call(String op,Boolean enabled){Bundle b=new Bundle();b.putString("op",op);if(enabled!=null)b.putBoolean("enabled",enabled);if("automaticUsb".equals(op))b.putBoolean("safetyConfirmed",true);return app.getContentResolver().call(CONTROL,"hostSettings",null,b);}
 private boolean policy(){return call("state",null).getBoolean("usbAutoEnabled");}
 private boolean launch(){return call("state",null).getBoolean("launchAppleOnDacAttach");}
 private int enabled(){return app.getPackageManager().getComponentEnabledSetting(new ComponentName(app,"org.research.amhifi.UsbAutoAttachActivity"));}
 private void assertEnabled(boolean wanted,String text){ok(enabled()==(wanted?PackageManager.COMPONENT_ENABLED_STATE_ENABLED:PackageManager.COMPONENT_ENABLED_STATE_DISABLED),text);}
 private void invokeDetach(String name)throws Throwable {
  Object provider=client.getLocalContentProvider();ok(provider!=null,"test accesses actual module provider instance");
  Method detached=provider.getClass().getDeclaredMethod("detachedAutomatically",String.class);detached.setAccessible(true);
  try{detached.invoke(provider,name);}catch(InvocationTargetException error){throw error.getCause();}
 }
 public void onStart(){Bundle result=new Bundle();try{
  app=getTargetContext();prefs=app.getSharedPreferences("hifi_v2",0);
  client=app.getContentResolver().acquireContentProviderClient(CONTROL);
  ok(client!=null,"actual module provider present");
  ClassLoader loader=app.getClassLoader();Class<?> policyClass=Class.forName("org.research.amhifi.UsbAttachLaunchPolicy",true,loader);
  Method interested=policyClass.getDeclaredMethod("interested",boolean.class,boolean.class);
  Method shouldLaunch=policyClass.getDeclaredMethod("shouldLaunch",boolean.class,boolean.class,boolean.class,boolean.class);
  Method synchronize=policyClass.getDeclaredMethod("synchronize",Context.class);
  for(Method m:new Method[]{interested,shouldLaunch,synchronize})m.setAccessible(true);
  ok((Boolean)interested.invoke(null,true,false)&&(Boolean)interested.invoke(null,false,true)&&!(Boolean)interested.invoke(null,false,false),"system attach handler is enabled by EITHER independent user choice");
  ok((Boolean)shouldLaunch.invoke(null,true,true,true,true),"launch only after user approval, real enumerated DAC and system authorization");
  for(boolean[] flags:new boolean[][]{{false,true,true,true},{true,false,true,true},{true,true,false,true},{true,true,true,false}})ok(!(Boolean)shouldLaunch.invoke(null,flags[0],flags[1],flags[2],flags[3]),"absent USB, non-DAC, denied permission or user-disabled launch never starts music");
  ComponentName gateway=new ComponentName(app,"org.research.amhifi.UsbAutoAttachActivity");
  ActivityInfo info=app.getPackageManager().getActivityInfo(gateway,PackageManager.GET_META_DATA|PackageManager.MATCH_DISABLED_COMPONENTS);
  ok(info.exported&&!info.enabled,"manifest USB handler is exported for system selection but disabled by default");
  ok(info.metaData!=null&&info.metaData.getInt(UsbManager.ACTION_USB_DEVICE_ATTACHED)!=0,"manifest has USB attach intent metadata and audio-device filter");
  android.content.res.XmlResourceParser xml=app.getResources().getXml(info.metaData.getInt(UsbManager.ACTION_USB_DEVICE_ATTACHED));
  boolean narrow=false;try{int next;while((next=xml.next())!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT)if(next==org.xmlpull.v1.XmlPullParser.START_TAG&&"usb-device".equals(xml.getName())){narrow="1".equals(xml.getAttributeValue(null,"class"))&&"2".equals(xml.getAttributeValue(null,"subclass"))&&xml.getAttributeValue(null,"vendor-id")==null;}}finally{xml.close();}
  ok(narrow,"USB filter matches Audio Streaming interfaces, not every USB accessory");
  call("stop",null);call("autoLaunchApple",false);assertEnabled(false,"both switches off disables USB attach handler and system chooser");
  Bundle manualLaunch=call("autoLaunchApple",true);
  ok(manualLaunch.getBoolean("launchAppleOnDacAttach")&&!manualLaunch.getBoolean("usbAutoEnabled"),"Apple Music auto-open is independent of the USB exclusive switch");
  assertEnabled(true,"enabling only auto-open registers actual Android USB attach handler");
  ok("off".equals(manualLaunch.getString("mode"))&&!manualLaunch.getBoolean("armed")&&!manualLaunch.getBoolean("leased"),"auto-open does not silently arm or seize DAC output");
  // Deliberately invoke exported Activity without a device; it must finish, not open any app.
  app.startActivity(new Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED).setComponent(gateway).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  Thread.sleep(150);ok(!policy()&&launch(),"untrusted attach intent without genuine UsbDevice cannot change user's USB policy");
  call("autoLaunchApple",false);assertEnabled(false,"disabling auto-open unregisters OS handler if exclusive automatic mode is also disabled");
  Bundle auto=call("automaticUsb",true);
  ok(auto.getBoolean("usbAutoEnabled")&&!auto.getBoolean("launchAppleOnDacAttach"),"USB exclusive desired state turns on independently of Apple Music auto-open");
  assertEnabled(true,"automatic USB alone enables OS attach wake-up after provider process death");
  ok(!auto.getBoolean("armed")&&!auto.getBoolean("faultBlocking"),"absence of DAC does not masquerade as an active USB session");
  // Reproduce a real transient armed route and then the confirmed absence callback without hardware.
  String disappeared="/dev/bus/usb/901/007";
  long previous=auto.getLong("revision",0);
  prefs.edit().putString("device",disappeared).putInt("deviceInstance",15).putString("mode","usb")
   .putBoolean("armed",true).putBoolean("hardwareConfirmed",true)
   .putBoolean("faultBlocking",true).putString("faultStage","TEST_LAST_USB_ERROR")
   .putString("pendingDevice",disappeared).putString("pendingNonce","dead-pending")
   .putBoolean("pendingAutomatic",true).putBoolean("pendingHardwareConfirmed",true).commit();
  invokeDetach(disappeared);
  Bundle waiting=call("state",null);
  ok(waiting.getBoolean("usbAutoEnabled"),"CONFIRMED DAC DETACH preserves the user's persistent USB exclusive auto switch");
  ok("off".equals(waiting.getString("mode"))&&!waiting.getBoolean("armed")&&!waiting.getBoolean("faultBlocking"),"detaching closes only the current USB transport and clears transient faults");
  ok("waiting".equals(waiting.getString("autoUsbState")),"switch remains armed for the next DAC, visually showing waiting status");
  ok(!prefs.contains("pendingNonce")&&!prefs.contains("pendingDevice")&&!prefs.contains("pendingAutomatic"),"detaching cancels permission requests from the removed physical instance");
  ok(!prefs.contains("deviceInstance"),"detaching forgets old physical USB instance so replug cannot reuse stale DAC lease");
  ok(waiting.getLong("revision")>previous,"detach advances route generation and blocks callbacks from old physical session");
  assertEnabled(true,"system USB handler remains enabled while DAC is unplugged");
  Bundle stillOn=call("automaticUsb",true);
  ok(stillOn.getBoolean("usbAutoEnabled")&&!stillOn.getBoolean("armed"),"opening USB setting while DAC is absent never resets checked state");
  app.getPackageManager().setComponentEnabledSetting(gateway,PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP);
  synchronize.invoke(null,app);
  assertEnabled(true,"provider startup can repair missing package-manager attach registration without changing preference");
  call("autoLaunchApple",true);
  Bundle mixed=call("automaticUsb",false);
  ok(!mixed.getBoolean("usbAutoEnabled")&&mixed.getBoolean("launchAppleOnDacAttach"),"explicit user USB-off does not disable independent Apple auto-launch");
  assertEnabled(true,"Android attach-to-launch stays available when USB exclusive alone is turned off");
  call("autoLaunchApple",false);assertEnabled(false,"both switches off removes system USB matching while keeping package installed");
  ok(!launch()&&!policy(),"both settings persist their final independent off states");
  MessageDigest hash=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(app.getApplicationInfo().sourceDir)){byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)hash.update(buf,0,n);}StringBuilder sha=new StringBuilder();for(byte value:hash.digest())sha.append(String.format(Locale.ROOT,"%02x",value&255));
  result.putString("stream",log+"\nUSB_ATTACH_POLICY_CHECKS_PASSED="+assertions+"\nTESTED_APK_SHA256="+sha+"\nReal PackageManager/ContentProvider/prefs and native component; physical DAC and actual system chooser not available in emulator.\n");finish(android.app.Activity.RESULT_OK,result);
 }catch(Throwable error){StringWriter details=new StringWriter();error.printStackTrace(new PrintWriter(details));result.putString("stream",log+"\nFAILED\n"+details);finish(1,result);}finally{
  try{call("stop",null);call("autoLaunchApple",false);}catch(Throwable ignored){}
  if(client!=null)client.close();
 }}
}
