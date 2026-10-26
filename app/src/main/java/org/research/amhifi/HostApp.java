package org.research.amhifi;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Binder;

/** No certificate pinning or installer restrictions. USB IPC remains scoped to the installed host UID. */
final class HostApp {
    static final String PACKAGE="com.apple.android.music";
    private HostApp(){}
    static PackageInfo requireInstalled(Context context){
        long token=Binder.clearCallingIdentity();
        try {
            PackageInfo p=context.getPackageManager().getPackageInfo(PACKAGE,0);
            if(p==null||!PACKAGE.equals(p.packageName))throw new IllegalStateException("读取到的应用包名不匹配。");
            return p;
        }catch(PackageManager.NameNotFoundException e){
            throw new IllegalStateException("未检测到 Apple Music（"+PACKAGE+"）。请确认它与本模块安装在同一用户或工作资料中。",e);
        }catch(SecurityException e){
            throw new IllegalStateException("无法读取 Apple Music 的应用信息，请检查系统应用可见性设置。",e);
        }finally{Binder.restoreCallingIdentity(token);}
    }
    static PackageInfo requireCompatible(Context context,boolean allowUnknown){
        PackageInfo p=requireInstalled(context);
        if(!Compatibility.isKnown(p.versionName,p.getLongVersionCode())&&!allowUnknown){
            throw new IllegalStateException("已找到 Apple Music "+String.valueOf(p.versionName)+"（versionCode="+p.getLongVersionCode()+"），但此版本尚未静态适配。可在设置中明确开启“尝试其他版本”，仍须通过实际音频接口检查。");
        }
        return p;
    }
    static boolean ownsCallingUid(Context context,int callingUid){
        long token=Binder.clearCallingIdentity();
        try{return context.getPackageManager().getPackageUid(PACKAGE,0)==callingUid;}
        catch(PackageManager.NameNotFoundException|SecurityException e){return false;}
        finally{Binder.restoreCallingIdentity(token);}
    }
}
