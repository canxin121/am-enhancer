package cn.cxits.amenhancer;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Binder;
import org.json.JSONObject;
import java.io.File;
import java.util.Arrays;

/** No certificate pinning or installer restrictions. USB IPC remains scoped to the installed host UID. */
final class HostApp {
    static final String PACKAGE="com.apple.android.music";
    static final class PatchedHostInfo {
        final String hostVersionName, moduleVersionName, buildId;
        final long hostVersionCode, buildEpoch;
        final int moduleVersionCode;
        PatchedHostInfo(String hostVersionName, long hostVersionCode, String moduleVersionName,
                        int moduleVersionCode, String buildId, long buildEpoch) {
            this.hostVersionName = hostVersionName;
            this.hostVersionCode = hostVersionCode;
            this.moduleVersionName = moduleVersionName;
            this.moduleVersionCode = moduleVersionCode;
            this.buildId = buildId;
            this.buildEpoch = buildEpoch;
        }
    }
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
    static PackageInfo requireCompatible(Context context){
        PackageInfo p=requireInstalled(context);
        if(!Compatibility.isSupported(p.versionName))
            throw new IllegalStateException("AM Enhancer 支持 Apple Music "+Compatibility.LAST_SIX
                +" 和 7.0.0 起的版本。当前版本："+String.valueOf(p.versionName));
        return p;
    }
    static boolean ownsCallingUid(Context context,int callingUid){
        long token=Binder.clearCallingIdentity();
        try{return context.getPackageManager().getPackageUid(PACKAGE,0)==callingUid;}
        catch(PackageManager.NameNotFoundException|SecurityException e){return false;}
        finally{Binder.restoreCallingIdentity(token);}
    }
    /** True when the installed Apple Music APK is signed with this module's key and embeds LSPatch. */
    static boolean isPatchedHost(Context context){
        return inspectPatchedHost(context)!=null;
    }
    static PatchedHostInfo inspectPatchedHost(Context context){
        if(context==null)return null;
        long token=Binder.clearCallingIdentity();
        try{
            PackageManager pm=context.getPackageManager();
            PackageInfo host=pm.getPackageInfo(PACKAGE,PackageManager.GET_SIGNING_CERTIFICATES);
            PackageInfo self=pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
            if(host==null||self==null||host.signingInfo==null||self.signingInfo==null)return null;
            Signature[] hostSigners=host.signingInfo.getApkContentsSigners();
            Signature[] selfSigners=self.signingInfo.getApkContentsSigners();
            if(hostSigners==null||selfSigners==null||hostSigners.length!=1||selfSigners.length!=1
                ||!Arrays.equals(hostSigners[0].toByteArray(),selfSigners[0].toByteArray()))return null;
            if(host.applicationInfo==null||host.applicationInfo.sourceDir==null)return null;
            File apk=new File(host.applicationInfo.sourceDir);
            if(!UpdatePackageVerification.hasLspatchMarker(apk))return null;
            String hostVer=host.versionName==null?"":host.versionName;
            long hostCode=host.getLongVersionCode();
            try{
                JSONObject embedded=UpdatePackageVerification.readPatchedHostBuildInfo(apk);
                return new PatchedHostInfo(hostVer,hostCode,embedded.getString("versionName"),
                    embedded.getInt("versionCode"),embedded.getString("buildId"),embedded.getLong("buildEpoch"));
            }catch(Exception fallback){
                return new PatchedHostInfo(hostVer,hostCode,Compatibility.VERSION,
                    Compatibility.MODULE_VERSION_CODE,BuildStamp.ID,BuildStamp.EPOCH);
            }
        }catch(Exception ignored){
            return null;
        }finally{Binder.restoreCallingIdentity(token);}
    }
}
