package cn.cxits.amenhancer;
import android.app.PendingIntent;
import android.content.*;
import android.hardware.usb.*;
import android.os.*;
import java.util.*;

/** Only callable through ConfigProvider after installed-host UID authorization. Runs with module identity. */
final class HostSettingsService {
    private HostSettingsService(){}
    static Bundle dispatch(ConfigProvider provider,Context context,Bundle input){
        if(input==null)throw new IllegalArgumentException("Missing settings command");
        String op=input.getString("op","");
        if("state".equals(op)){
            Bundle result = provider.call("read", null, null);
            ArrayList<Bundle> devices = new ArrayList<>();
            UsbManager usb = (UsbManager) context.getSystemService(Context.USB_SERVICE);
            for (UsbDevice device : usb.getDeviceList().values()) {
                if (!AutomaticUsb.audioOutput(device)) continue;
                Bundle description = new Bundle();
                description.putString("id", device.getDeviceName());
                String name = null;
                try { name = device.getProductName(); } catch (Exception ignored) {}
                description.putString("name", name == null ? "USB DAC" : name);
                description.putInt("vid", device.getVendorId());
                description.putInt("pid", device.getProductId());
                description.putBoolean("permission", usb.hasPermission(device));
                devices.add(description);
            }
            result.putParcelableArrayList("usbDevices", devices);
            result.putString("moduleVersion", Compatibility.VERSION);
            return result;
        }
        if("checkUpdates".equals(op))return checkUpdates(context,input.getBoolean("force",true));
        if("openUpdater".equals(op)){
            String mode=input.getString("mode","local");
            if(!"local".equals(mode)&&!"remote".equals(mode))throw new IllegalArgumentException("Invalid update mode");
            String buildId=input.getString("buildId","");
            if(!buildId.isEmpty()&&(!"remote".equals(mode)||!buildId.matches("[0-9a-f]{64}")))
                throw new IllegalArgumentException("Invalid requested update build");
            String defaultTarget=HostApp.isPatchedHost(context)?EnhancerUpdateChannel.TARGET_PATCHED_HOST:EnhancerUpdateChannel.TARGET_MODULE;
            String target=input.getString("target",defaultTarget);
            if(!EnhancerUpdateChannel.TARGET_MODULE.equals(target)&&!EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(target))
                throw new IllegalArgumentException("Invalid update target");
            boolean alsoUpdateModule=input.getBoolean("alsoUpdateModule",false);
            String moduleBuildId=input.getString("moduleBuildId","");
            if(!moduleBuildId.isEmpty()&&!moduleBuildId.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Invalid requested module update build");
            Bundle out=new Bundle();
            out.putParcelable("action",EnhancerUpdateInstaller.issue(context,mode,target,buildId,alsoUpdateModule,moduleBuildId));
            return out;
        }
        if("outputPreferences".equals(op)){
            provider.requireCallerRuntimeCurrent(Binder.getCallingUid(),Binder.getCallingPid());
            return provider.configureOutput(input);
        }
        if("contentLanguages".equals(op)){
            provider.requireCallerRuntimeCurrent(Binder.getCallingUid(),Binder.getCallingPid());
            ContentLanguagePreferences.save(ConfigProvider.prefs(context),input);
            return provider.call("read",null,null);
        }
        if("automaticUsb".equals(op)){
            if(input.getBoolean("enabled"))provider.requireCallerRuntimeCurrent(Binder.getCallingUid(),Binder.getCallingPid());
            return provider.configureAutomatic(input);
        }
        if("retryUsb".equals(op)){
            provider.requireCallerRuntimeCurrent(Binder.getCallingUid(),Binder.getCallingPid());
            return provider.retryAutomatic();
        }
        if("stop".equals(op))return provider.call("stop",null,null);
        if("prepareUsb".equals(op)){
            provider.requireCallerRuntimeCurrent(Binder.getCallingUid(),Binder.getCallingPid());
            if(!input.getBoolean("safetyConfirmed"))throw new SecurityException("Confirm low output volume first");
            String device=input.getString("device","");UsbManager usb=(UsbManager)context.getSystemService(Context.USB_SERVICE);if(!usb.getDeviceList().containsKey(device))throw new IllegalStateException("所选 USB 设备已断开");
            return flow(context,"usb",device);
        }
        if("export".equals(op))return flow(context,"export","");
        if("compatibility".equals(op)){return provider.call("read",null,null);} // Legacy toggle is unnecessary: safe ABI probing is automatic.
        if("detailed".equals(op)){Bundle options=new Bundle();options.putBoolean("detailed",input.getBoolean("enabled"));return provider.call("diagnosticOptions",null,options);}
        if("clearLogs".equals(op))return provider.call("diagnosticClear",null,null);
        if("logTail".equals(op))return provider.call("diagnosticTail",null,null);
        if("summary".equals(op)){Bundle result=new Bundle();result.putString("text",DiagnosticExport.summary(provider.call("read",null,null)));return result;}
        throw new IllegalArgumentException("Unknown settings operation");
    }
    static Bundle checkUpdates(Context context,boolean force){
        try{return EnhancerUpdateChannel.check(context,force);}
        catch(Exception error){throw new IllegalStateException("更新检查失败："+UiStyle.clean(error.getMessage(),160),error);}
    }
    private static Bundle flow(Context c,String action,String device){Bundle b=new Bundle();b.putParcelable("action",SettingsBridgeActivity.issue(c,action,device));return b;}
}
