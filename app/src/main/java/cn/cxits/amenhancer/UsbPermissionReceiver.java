package cn.cxits.amenhancer;
import android.content.*;
import android.hardware.usb.*;
/** Explicit non-exported callback survives Activity rotation and rechecks the actual permission. */
public final class UsbPermissionReceiver extends BroadcastReceiver {
    public void onReceive(Context c,Intent i){
        if(!ConnectionActions.ACTION.equals(i.getAction()))return;
        try{UsbDevice d=i.getParcelableExtra(UsbManager.EXTRA_DEVICE);String n=i.getStringExtra("nonce");
            if(d==null||n==null||!n.equals(ConfigProvider.prefs(c).getString("pendingNonce","")))return;
            if(!i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED,false)||!((UsbManager)c.getSystemService(Context.USB_SERVICE)).hasPermission(d)){
                ConfigProvider.prefs(c).edit().remove("pendingNonce").remove("pendingDevice").remove("pendingUsbDeviceId").remove("pendingAt").remove("pendingHardwareConfirmed").apply();
                ConfigProvider.prefs(c).edit().putString("autoUsbState","permission_denied").apply();ConnectionActions.note(c,"USB 未授权；自动连接开关保留，当前输出不变。");return;
            }
            armLater(c,d,n);
        }catch(Exception e){ConnectionActions.note(c,"USB 配置未启用："+e.getMessage());}
    }
    private void armLater(Context c,UsbDevice d,String nonce){
        PendingResult pending=goAsync();Context app=c.getApplicationContext();
        new Thread(()->{try{ConnectionActions.arm(app,d,nonce);}catch(Exception e){ConnectionActions.note(app,"USB 配置未启用："+e.getMessage());}finally{pending.finish();}},"AMEnhancer-permission").start();
    }
}
