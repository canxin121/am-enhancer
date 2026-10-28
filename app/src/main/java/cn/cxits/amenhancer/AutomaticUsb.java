package cn.cxits.amenhancer;
import android.content.*;
import android.hardware.usb.*;
import android.os.*;
import java.util.*;

/** Module-owned, serial hotplug coordinator. Never starts music or bypasses Android USB consent. */
final class AutomaticUsb {
 private final Context context;private final ConfigProvider provider;private final UsbManager manager;private final Handler worker;
 private final UsbPresenceGuard presence=new UsbPresenceGuard();
 private final Set<String> attempted=new HashSet<>();private volatile long lastScan;private boolean scheduled;
 AutomaticUsb(ConfigProvider provider,Context c,UsbManager manager){this.provider=provider;context=c.getApplicationContext();this.manager=manager;HandlerThread thread=new HandlerThread("AMEnhancer-auto-usb");thread.start();worker=new Handler(thread.getLooper());}
 static boolean audioOutput(UsbDevice d){if(d==null)return false;for(int i=0;i<d.getInterfaceCount();i++){UsbInterface it=d.getInterface(i);if(it.getInterfaceClass()!=UsbConstants.USB_CLASS_AUDIO||it.getInterfaceSubclass()!=2)continue;for(int k=0;k<it.getEndpointCount();k++){UsbEndpoint ep=it.getEndpoint(k);if(ep.getDirection()==UsbConstants.USB_DIR_OUT&&ep.getType()==UsbConstants.USB_ENDPOINT_XFER_ISOC)return true;}}return false;}
 static String family(UsbDevice d){return d.getVendorId()+":"+d.getProductId();}
 private static String key(UsbDevice d){return d.getDeviceName()+"#"+d.getDeviceId()+"#"+family(d);}
 synchronized void schedule(boolean promptRetry){if(promptRetry)worker.post(attempted::clear);if(scheduled)return;scheduled=true;long delay=Math.max(0,700-(SystemClock.elapsedRealtime()-lastScan));worker.postDelayed(()->{synchronized(AutomaticUsb.this){scheduled=false;}lastScan=SystemClock.elapsedRealtime();reconcile();},delay);}
 void event(UsbDevice d,boolean detached){worker.post(()->{
  attempted.remove(key(d));
  android.content.SharedPreferences p=ConfigProvider.prefs(context);
  synchronized(ConnectionActions.CONFIG_LOCK){
   if(d.getDeviceName().equals(p.getString("pendingDevice",""))&&
      (detached||p.getInt("pendingUsbDeviceId",-1)!=d.getDeviceId()||
       System.currentTimeMillis()-p.getLong("pendingAt",0)>120000)){
    p.edit().remove("pendingNonce").remove("pendingDevice").remove("pendingUsbDeviceId")
      .remove("pendingAt").remove("pendingHardwareConfirmed").remove("pendingAutomatic").commit();
   }
  }
  if(detached)checkSelected(manager.getDeviceList(),true);
  // A fresh attach can reuse the same /dev/bus/usb path. Its attempt marker must not survive;
  // however an already pending permission request for THIS device instance is preserved.
  reconcile();
 });}
 private void checkSelected(Map<String,UsbDevice> all,boolean notification){android.content.SharedPreferences p=ConfigProvider.prefs(context);String selected=p.getString("device","");if(selected.isEmpty()||(!p.getBoolean("armed",false)&&!"usb".equals(p.getString("mode","off"))))return;boolean present=all.containsKey(selected);int decision=presence.observe(selected,present,provider.outputProgressing(),SystemClock.elapsedRealtime());if(notification&&present)provider.presenceNote("USB_DETACH_IGNORED","broadcast received but selected device remains enumerated");if(decision==UsbPresenceGuard.CONFIRMED_ABSENT){provider.presenceNote("USB_ABSENCE_CONFIRMED","multiple absent observations and no recent completed-frame progress");provider.detachedAutomatically(selected);}else if(decision==UsbPresenceGuard.WAIT){if(notification)provider.presenceNote("USB_DETACH_RECHECK","checking inventory and actual completed-frame progress before releasing");schedule(false);}}
 private void status(String value){android.content.SharedPreferences p=ConfigProvider.prefs(context);if(!value.equals(p.getString("autoUsbState","")))p.edit().putString("autoUsbState",value).apply();}
 private void reconcile(){
  android.content.SharedPreferences p=ConfigProvider.prefs(context);try{
   if(!p.getBoolean("usbAutoEnabled",false)){status("off");return;}
   Map<String,UsbDevice> all=manager.getDeviceList();String selected=p.getString("device","");
   checkSelected(all,false);
   // USB bus paths can be reused. A new physical device instance at the OLD path
   // must never be mistaken for the still-active original native USB handle.
   UsbDevice selectedInstance=all.get(selected);
   if(p.getBoolean("armed",false)&&selectedInstance!=null&&
       (UsbPresenceGuard.instanceChanged(p.getInt("deviceInstance",-1),selectedInstance.getDeviceId())||
        !manager.hasPermission(selectedInstance))){
      provider.presenceNote("USB_INSTANCE_REENUMERATED","new physical instance/permission lost; retaining user's automatic selection");
      provider.detachedAutomatically(selected);
   }
   ArrayList<AutoUsbPolicy.Device> available=new ArrayList<>();HashSet<String> keys=new HashSet<>();
   for(UsbDevice d:all.values())if(audioOutput(d)){keys.add(key(d));available.add(new AutoUsbPolicy.Device(d.getDeviceName(),family(d),manager.hasPermission(d)));}
   attempted.retainAll(keys);
   if(!p.getBoolean("usbAutoEnabled",false)){status("off");return;}
   if(p.getBoolean("armed",false)){status("ready");return;}
   if(p.getBoolean("faultBlocking",false)){status("error");return;}
   if(!p.getBoolean("autoSafetyApproved",false)){status("safety_required");return;}
   AutoUsbPolicy.Device choice=AutoUsbPolicy.choose(available,"",p.getString("preferredUsbFamily",""));if(choice==null){status("waiting");return;}
   UsbDevice device=all.get(choice.id);if(device==null)return;
   String pending=p.getString("pendingDevice","");long age=System.currentTimeMillis()-p.getLong("pendingAt",0);
   if(p.contains("pendingNonce")&&pending.equals(device.getDeviceName())&&age>=0&&age<300000){status("permission");return;}
   String id=key(device);if(attempted.contains(id)){status(manager.hasPermission(device)?"retry_required":"permission_denied");return;}
   attempted.add(id);status(manager.hasPermission(device)?"connecting":"permission");
   ConnectionActions.requestAutomatic(context,device);
  }catch(Throwable failure){status("error");ConnectionActions.note(context,"自动连接未完成："+failure.getClass().getSimpleName()+" "+String.valueOf(failure.getMessage()));}
 }
}
