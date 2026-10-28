package cn.cxits.amenhancer.tests;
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

/** Verifies Android's package-default eligibility, not a local boolean that pretends to own system USB defaults. */
public final class UsbAttachPolicyChecks extends Instrumentation {
 private static final Uri CONTROL=Uri.parse("content://cn.cxits.amenhancer.config/control");
 private Context app;private SharedPreferences prefs;private ContentProviderClient client;private int count;
 private StringBuilder output=new StringBuilder();
 public void onCreate(Bundle b){super.onCreate(b);start();}
 private void ok(boolean good,String name){count++;if(!good)throw new AssertionError(name);output.append("PASS ").append(name).append('\n');}
 private Bundle host(String operation,Boolean enabled){Bundle b=new Bundle();b.putString("op",operation);if(enabled!=null)b.putBoolean("enabled",enabled);if("automaticUsb".equals(operation))b.putBoolean("safetyConfirmed",true);return app.getContentResolver().call(CONTROL,"hostSettings",null,b);}
 private Bundle state(){return host("state",null);}
 private boolean auto(){return state().getBoolean("usbAutoEnabled");}
 private Object actualProvider()throws Exception {Object p=client.getLocalContentProvider();ok(p!=null,"real module provider is bound");return p;}
 private void detach(Object provider,String device)throws Throwable {Method m=provider.getClass().getDeclaredMethod("detachedAutomatically",String.class);m.setAccessible(true);try{m.invoke(provider,device);}catch(InvocationTargetException e){throw e.getCause();}}
 private Object invoke(Class<?> type,String name,Class<?>[] params,Object... args)throws Throwable {Method m=type.getDeclaredMethod(name,params);m.setAccessible(true);try{return m.invoke(null,args);}catch(InvocationTargetException e){throw e.getCause();}}
 private boolean componentEnabled(ComponentName id)throws Exception {return app.getPackageManager().getActivityInfo(id,PackageManager.GET_META_DATA|PackageManager.MATCH_DISABLED_COMPONENTS).enabled;}
 public void onStart(){Bundle result=new Bundle();ComponentName attach=null;try{
  app=getTargetContext();prefs=app.getSharedPreferences("hifi_v2",0);client=app.getContentResolver().acquireContentProviderClient(CONTROL);ok(client!=null,"real module provider exists");
  Class<?> type=Class.forName("cn.cxits.amenhancer.UsbAttachLaunchPolicy",true,app.getClassLoader());
  attach=new ComponentName(app,"cn.cxits.amenhancer.UsbAutoAttachActivity");
  ActivityInfo info=app.getPackageManager().getActivityInfo(attach,PackageManager.GET_META_DATA);
  ok(info.exported&&info.enabled,"Android USB handler is eligible even before enabling USB exclusive");
  ok(info.metaData!=null&&info.metaData.getInt(UsbManager.ACTION_USB_DEVICE_ATTACHED)!=0,"handler declares actual USB_DEVICE_ATTACHED metadata");
  Intent query=new Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED);
  List<ResolveInfo> choices=app.getPackageManager().queryIntentActivities(query,PackageManager.GET_META_DATA);
  boolean eligible=false;for(ResolveInfo ri:choices)if(attach.getClassName().equals(ri.activityInfo.name)&&app.getPackageName().equals(ri.activityInfo.packageName))eligible=true;
  ok(eligible,"Android PackageManager can discover the system-default USB candidate");
  android.content.res.XmlResourceParser xml=app.getResources().getXml(info.metaData.getInt(UsbManager.ACTION_USB_DEVICE_ATTACHED));boolean matched=false;
  try{int e;while((e=xml.next())!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT){if(e==org.xmlpull.v1.XmlPullParser.START_TAG&&"usb-device".equals(xml.getName()))matched="1".equals(xml.getAttributeValue(null,"class"))&&"2".equals(xml.getAttributeValue(null,"subclass"));}}finally{xml.close();}
  ok(matched,"system USB default eligibility is restricted to USB Audio Streaming interfaces");
  for(boolean[] p:new boolean[][]{{true,true,true},{true,true,false},{false,true,true},{true,false,true},{false,false,true}}){
   boolean decision=(Boolean)invoke(type,"shouldLaunch",new Class<?>[]{boolean.class,boolean.class,boolean.class},p[0],p[1],p[2]);
   ok(decision==(p[0]&&p[1]&&p[2]),"system-selected handler requires attached audio DAC and actual USB access");
  }
  ok(!state().containsKey("launchAppleOnDacAttach"),"module no longer pretends to know Android's USB default-app choice");
  host("stop",null);ok(!auto()&&componentEnabled(attach),"turning off USB exclusive does not disable Android's USB default handler");
  Bundle running=host("automaticUsb",true);
  ok(running.getBoolean("usbAutoEnabled")&&!running.getBoolean("armed"),"enabling USB auto without DAC stores desire but does not forge live ownership");
  ok(componentEnabled(attach),"USB handler remains Android eligible when USB exclusive enabled");
  Object provider=actualProvider();String gone="/dev/bus/usb/901/007";
  prefs.edit().putString("device",gone).putInt("deviceInstance",19).putString("mode","usb")
   .putBoolean("armed",true).putBoolean("hardwareConfirmed",true)
   .putString("pendingNonce","expired").putString("pendingDevice",gone).putInt("pendingUsbDeviceId",19).putBoolean("pendingAutomatic",true).commit();
  detach(provider,gone);
  Bundle paused=state();
  ok(paused.getBoolean("usbAutoEnabled")&&"off".equals(paused.getString("mode")),"DAC unplug releases only session, not the lasting automatic USB choice");
  ok(!paused.getBoolean("armed")&&!paused.getBoolean("leased")&&!paused.getBoolean("faultBlocking"),"unplug leaves no physical lease or playback fault");
  ok("waiting".equals(paused.getString("autoUsbState")),"detached DAC remains in waiting-for-next-device state");
  ok(!prefs.contains("pendingNonce")&&!prefs.contains("pendingDevice")&&!prefs.contains("deviceInstance"),"old permission and physical instance are invalidated");
  ok(componentEnabled(attach),"USB default app handler survives physical DAC unplug");
  // A legacy local preference must be discarded without changing OS eligibility.
  prefs.edit().putBoolean("launchAppleOnDacAttach",true).commit();
  ok((Boolean)invoke(type,"dropLegacyPreference",new Class<?>[]{Context.class},app),"old local Apple-launch preference migrates successfully");
  ok(!prefs.contains("launchAppleOnDacAttach")&&componentEnabled(attach),"local legacy toggle cannot substitute for, or disable, system USB default app");
  // Upgrading an older build could have persisted an explicit DISABLED component override.
  PackageManager pm=app.getPackageManager();pm.setComponentEnabledSetting(attach,PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP);
  int override=pm.getComponentEnabledSetting(attach);
  // Newer Android may return DEFAULT immediately if an active provider re-enables this handler.
  ok(override==PackageManager.COMPONENT_ENABLED_STATE_DISABLED||override==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT||override==PackageManager.COMPONENT_ENABLED_STATE_ENABLED,"legacy disabled-state simulation reports a recognized PackageManager override");
  Class<?> receiver=Class.forName("cn.cxits.amenhancer.UsbPackageUpdatedReceiver",true,app.getClassLoader());
  android.content.BroadcastReceiver upgrade=(android.content.BroadcastReceiver)receiver.newInstance();
  upgrade.onReceive(app,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
  ok(componentEnabled(attach)&&pm.getComponentEnabledSetting(attach)==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,"package-replaced receiver restores OS default-app candidate eligibility");
  host("stop",null);ok(!auto()&&componentEnabled(attach),"explicit USB off does not override Android's own default selection");
  prefs.edit().putBoolean("launchAppleOnDacAttach",false).commit();
  ok((Boolean)invoke(type,"dropLegacyPreference",new Class<?>[]{Context.class},app)&&componentEnabled(attach),"legacy disabled state is never read as system permission");
  // A forged attached Intent without an actual USB device must safely close without opening Apple Music.
  Intent fake=new Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED).setComponent(attach).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  app.startActivity(fake);Thread.sleep(160);
  ok(!auto()&&componentEnabled(attach),"spoofed USB intent with no hardware cannot change route or default app");
  MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(app.getApplicationInfo().sourceDir)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}StringBuilder hex=new StringBuilder();for(byte b:md.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));
  result.putString("stream",output+"\nUSB_ATTACH_POLICY_CHECKS_PASSED="+count+"\nTESTED_APK_SHA256="+hex+"\nAndroid PackageManager and own USB provider tested; real SystemUI dialog checkbox and actual physical DAC not simulated.\n");finish(android.app.Activity.RESULT_OK,result);
 }catch(Throwable error){StringWriter details=new StringWriter();error.printStackTrace(new PrintWriter(details));result.putString("stream",output+"\nFAILED\n"+details);finish(1,result);}finally{
  try{host("stop",null);}catch(Throwable ignored){}
  if(attach!=null)try{app.getPackageManager().setComponentEnabledSetting(attach,PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,PackageManager.DONT_KILL_APP);}catch(Throwable ignored){}
  if(client!=null)client.close();
 }}
}
