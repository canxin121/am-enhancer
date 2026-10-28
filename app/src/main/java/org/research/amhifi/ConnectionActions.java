package org.research.amhifi;
import android.app.PendingIntent;
import android.content.*;
import android.hardware.usb.*;
import android.os.Build;
import java.util.UUID;
/** Permission setup shared by the UI and an explicit, non-exported result receiver. */
final class ConnectionActions {
    static final Object CONFIG_LOCK=new Object();
    static final String ACTION="org.research.amhifi.USB_PERMISSION";
    static void requestAutomatic(Context c,UsbDevice device){request(c,device,true,true);}
    static void request(Context c,UsbDevice device,boolean physicalVolumeConfirmed){request(c,device,physicalVolumeConfirmed,false);}
    private static void request(Context c,UsbDevice device,boolean physicalVolumeConfirmed,boolean automatic){
        if(!physicalVolumeConfirmed)throw new SecurityException("请先确认从低音量开始并完成听力保护提示。");
        validateApple(c);
        SharedPreferences p=ConfigProvider.prefs(c);
        if(p.getBoolean("armed",false))throw new IllegalStateException("请先停止当前 USB 会话，再切换设备。");
        String nonce=UUID.randomUUID().toString();
        synchronized(CONFIG_LOCK){
            if(automatic&&!p.getBoolean("usbAutoEnabled",false))return;
            p.edit().putString("pendingDevice",device.getDeviceName()).putString("pendingNonce",nonce)
                .putLong("pendingAt",System.currentTimeMillis()).putInt("pendingUsbDeviceId",device.getDeviceId()).putBoolean("pendingHardwareConfirmed",true)
                .putBoolean("pendingAutomatic",automatic).commit();
        }
        UsbManager u=(UsbManager)c.getSystemService(Context.USB_SERVICE);
        if(u.hasPermission(device)){arm(c,device,nonce);return;}
        Intent i=new Intent(c,UsbPermissionReceiver.class).setAction(ACTION).setPackage(c.getPackageName()).putExtra("nonce",nonce);
        int flags=PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_ONE_SHOT;
        if(Build.VERSION.SDK_INT>=31)flags|=PendingIntent.FLAG_MUTABLE;
        // The system must fill in EXTRA_DEVICE/EXTRA_PERMISSION_GRANTED; explicit component prevents redirection.
        u.requestPermission(device,PendingIntent.getBroadcast(c,9003,i,flags));
    }
    static void validateApple(Context c){
        HostApp.requireCompatible(c,ConfigProvider.prefs(c).getBoolean("compatibleOptIn",false));
    }
    static void arm(Context c,UsbDevice d,String nonce){
        validateApple(c);SharedPreferences p=ConfigProvider.prefs(c);UsbManager u=(UsbManager)c.getSystemService(Context.USB_SERVICE);
        long age=System.currentTimeMillis()-p.getLong("pendingAt",0);
        if(!nonce.equals(p.getString("pendingNonce",""))||!d.getDeviceName().equals(p.getString("pendingDevice",""))||age<0||age>300000||!p.getBoolean("pendingHardwareConfirmed",false)||(p.contains("pendingUsbDeviceId")&&p.getInt("pendingUsbDeviceId",-1)!=d.getDeviceId())||!u.hasPermission(d))throw new SecurityException("USB 授权已失效，请重新选择设备。");
        UsbDeviceConnection con=u.openDevice(d);if(con==null)throw new IllegalStateException("USB 设备无法打开。");
        String fingerprint;try{byte[] bytes=con.getRawDescriptors();if(bytes==null||bytes.length<18)throw new IllegalStateException("USB 描述符不完整。");fingerprint=ConfigProvider.digest(bytes);}finally{con.close();}
        synchronized(CONFIG_LOCK){
            if(p.getBoolean("pendingAutomatic",false)&&!p.getBoolean("usbAutoEnabled",false))throw new SecurityException("自动连接已关闭");
            if(!nonce.equals(p.getString("pendingNonce",""))||!p.getBoolean("pendingHardwareConfirmed",false))throw new SecurityException("授权请求已取消，请重新选择设备。");
        SharedPreferences.Editor configuration=p.edit();UsbVolumeBroker.armPreferences(configuration,p,fingerprint);
        configuration.putString("mode","usb").putBoolean("armed",true).putBoolean("hardwareConfirmed",true).putBoolean("faultBlocking",false).remove("faultStage").remove("faultSummary").remove("faultDetail").remove("faultAt")
            .putString("device",d.getDeviceName()).putInt("deviceInstance",d.getDeviceId()).putString("identity",fingerprint).putString("preferredUsbFamily",AutomaticUsb.family(d)).putString("autoUsbState","ready")
            .putLong("revision",p.getLong("revision",0)+1).remove("pendingAutomatic").remove("pendingNonce").remove("pendingDevice").remove("pendingUsbDeviceId").remove("pendingAt").remove("pendingHardwareConfirmed").apply();
        }
        c.grantUriPermission(ConfigProvider.HOST,ConfigProvider.URI,Intent.FLAG_GRANT_READ_URI_PERMISSION);
        note(c,"USB 已授权。正在切换当前播放输出，无需重启 Apple Music，等待输出接管。");
    }
    static void note(Context c,String text){try{android.os.Bundle b=new android.os.Bundle();b.putString("status",text);c.getContentResolver().call(ConfigProvider.URI,"report",null,b);}catch(Exception ignored){}}
}
