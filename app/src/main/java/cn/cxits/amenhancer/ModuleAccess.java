package cn.cxits.amenhancer;
import android.app.Activity;
import android.content.*;
import android.os.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Visibility-aware access. Does not fake an installed package, change the host manifest or request broad queries. */
final class ModuleAccess {
    static final String MODULE="cn.cxits.amenhancer";
    static final int CONNECT_REQUEST=28174;
    private static final AtomicBoolean persistAttempted=new AtomicBoolean();
    private ModuleAccess(){}
    static final class Unavailable extends IllegalStateException {
        Unavailable(Throwable cause){super("Apple Music 暂时看不到模块服务。请在原生设置中点选“音乐内容语言”或“日志”连接模块；不需要开启 USB 独占。若仍失败，请确认模块与 Apple Music 位于同一用户或工作资料。",cause);}
    }
    static boolean unavailable(Throwable error){
        for(int i=0;error!=null&&i<6;i++,error=error.getCause()){
            if(error instanceof Unavailable)return true;
            String text=error.getMessage();
            if(error instanceof IllegalArgumentException&&text!=null&&text.contains(ConfigProvider.AUTH)&&text.contains("Unknown authority"))return true;
        }
        return false;
    }
    static Bundle call(Context c,String method,Bundle args){
        try{Bundle value=c.getContentResolver().call(ConfigProvider.URI,method,null,args);if(value==null)throw new IllegalStateException("Module provider returned no reply to "+method);rememberGrant(c);return value;}
        catch(IllegalArgumentException error){if(unavailable(error)){persistAttempted.set(false);throw new Unavailable(error);}throw error;}
    }
    static ContentProviderClient acquire(Context c){
        ContentProviderClient result=c.getContentResolver().acquireUnstableContentProviderClient(ConfigProvider.URI);
        if(result==null){persistAttempted.set(false);throw new Unavailable(null);}rememberGrant(c);return result;
    }
    static void connect(Activity activity){
        if(activity==null||activity.isFinishing()||activity.isDestroyed())throw new IllegalStateException("请返回 Apple Music 设置页后再连接模块。");
        Intent launch=new Intent(HostBootstrapActivity.ACTION).setComponent(new ComponentName(MODULE,MODULE+".HostBootstrapActivity"));
        try{activity.startActivityForResult(launch,CONNECT_REQUEST);}
        catch(ActivityNotFoundException error){throw new IllegalStateException("未找到模块服务连接入口。请覆盖安装当前 0.1.0 修复版，并确认它和 Apple Music 安装在同一用户或工作资料中。",error);}
        catch(SecurityException error){throw new IllegalStateException("系统阻止了模块服务连接；请检查工作资料或应用隔离限制，不要修改系统音频权限。",error);}
    }
    static void rememberGrant(Context c){
        if(!HostApp.PACKAGE.equals(c.getPackageName())||!persistAttempted.compareAndSet(false,true))return;
        try{
            boolean held=false;for(android.content.UriPermission p:c.getContentResolver().getPersistedUriPermissions())if(ConfigProvider.URI.equals(p.getUri())&&p.isReadPermission()){held=true;break;}
            if(!held)c.getContentResolver().takePersistableUriPermission(ConfigProvider.URI,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            android.util.Log.i("AMEnhancer","HOST_ACCESS_PERSISTED: exact module control URI; USB authorization remains separate");
        }catch(SecurityException unsupported){
            // Existing installs may be visible via an old transient grant. Do not break working IPC.
            android.util.Log.i("AMEnhancer","HOST_ACCESS_TEMPORARY: provider works; persistent grant not available yet");
        }
    }
}
