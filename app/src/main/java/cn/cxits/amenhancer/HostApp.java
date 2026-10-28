package cn.cxits.amenhancer;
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
        // Do not reject a genuine installed Apple Music solely for a new versionCode/name.
        // The host process validates the *actual* renderer and AudioSink ABI before any
        // field is replaced. allowUnknown is kept for legacy callers, not as an unsafe bypass.
        return p;
    }
    static boolean ownsCallingUid(Context context,int callingUid){
        long token=Binder.clearCallingIdentity();
        try{return context.getPackageManager().getPackageUid(PACKAGE,0)==callingUid;}
        catch(PackageManager.NameNotFoundException|SecurityException e){return false;}
        finally{Binder.restoreCallingIdentity(token);}
    }
}
