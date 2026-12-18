package cn.cxits.amenhancer;
import android.app.Activity;
import android.content.*;
import android.os.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Visibility-aware access. Does not fake an installed package, change the host manifest or request broad queries. */
final class ModuleAccess {
    static final String MODULE="cn.cxits.amenhancer";
    static final int CONNECT_REQUEST=28174;
    static final String COLD_ACCESS_ACTION="cn.cxits.amenhancer.RESTORE_HOST_ACCESS";
    private static final long PERSIST_RETRY_MS=30_000L, COLD_ACCESS_RETRY_MS=12_000L;
    private static final java.util.concurrent.atomic.AtomicLong lastColdAccess=
        new java.util.concurrent.atomic.AtomicLong(-COLD_ACCESS_RETRY_MS);
    private static final AtomicBoolean persistInFlight=new AtomicBoolean();
    private static final AtomicReference<GrantState> grantState=new AtomicReference<>(new GrantState(false,0));
    private static final class GrantState {
        final boolean confirmed;final long retryAt;
        GrantState(boolean confirmed,long retryAt){this.confirmed=confirmed;this.retryAt=retryAt;}
    }
    private ModuleAccess(){}
    private static void retryGrant(){grantState.set(new GrantState(false,0));}
    /** One-way explicit visibility recovery; no settings Activity, USB action,
     * caller-provided URI, or permission request. The module receiver validates
     * the platform sender identity before granting its fixed read-only URI. */
    static void requestColdAccess(Context c){
        if(c==null||!HostApp.PACKAGE.equals(c.getPackageName()))return;
        long now=SystemClock.elapsedRealtime(),previous=lastColdAccess.get();
        if(now<previous||now-previous<COLD_ACCESS_RETRY_MS
                ||!lastColdAccess.compareAndSet(previous,now))return;
        Intent intent=new Intent(COLD_ACCESS_ACTION)
            .setComponent(new ComponentName(MODULE,MODULE+".HostAccessRecoveryReceiver"))
            // A regular background broadcast can be deferred until after the
            // lyrics UI is already visible. Request prompt system dispatch
            // to this fixed receiver; the receiver still validates the UID.
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        try{
            c.sendBroadcast(intent);
            android.util.Log.i("AMEnhancer","HOST_ACCESS_COLD_REQUEST: explicit module receiver; read only");
        }catch(RuntimeException unavailable){
            android.util.Log.w("AMEnhancer","HOST_ACCESS_COLD_UNAVAILABLE: "
                +unavailable.getClass().getSimpleName());
        }
    }
    static final class Unavailable extends IllegalStateException {
        Unavailable(Throwable cause){super("Apple Music 暂时看不到模块服务。请在原生设置中点选“语言与地区”或“日志”连接模块；不需要开启 USB 独占。若仍失败，请确认模块与 Apple Music 位于同一用户或工作资料。",cause);}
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
        catch(IllegalArgumentException error){if(unavailable(error)){
            retryGrant();requestColdAccess(c);throw new Unavailable(error);
        }throw error;}
    }
    static ContentProviderClient acquire(Context c){
        ContentProviderClient result=c.getContentResolver().acquireUnstableContentProviderClient(ConfigProvider.URI);
        if(result==null){retryGrant();requestColdAccess(c);throw new Unavailable(null);}rememberGrant(c);return result;
    }
    static void connect(Activity activity){
        if(activity==null||activity.isFinishing()||activity.isDestroyed())throw new IllegalStateException("请返回 Apple Music 设置页后再连接模块。");
        Intent launch=new Intent(HostBootstrapActivity.ACTION).setComponent(new ComponentName(MODULE,MODULE+".HostBootstrapActivity"));
        try{activity.startActivityForResult(launch,CONNECT_REQUEST);retryGrant();}
        catch(ActivityNotFoundException error){throw new IllegalStateException("未找到模块服务连接入口。请覆盖安装当前 0.1.1 修复版，并确认它和 Apple Music 安装在同一用户或工作资料中。",error);}
        catch(SecurityException error){throw new IllegalStateException("系统阻止了模块服务连接；请检查工作资料或应用隔离限制，不要修改系统音频权限。",error);}
    }
    private static boolean hasPersistedRead(ContentResolver resolver){
        for(UriPermission permission:resolver.getPersistedUriPermissions())
            if(ConfigProvider.URI.equals(permission.getUri())&&permission.isReadPermission())return true;
        return false;
    }
    private static void finishGrantAttempt(GrantState attempt,boolean held){
        GrantState next=new GrantState(held,held?0:SystemClock.elapsedRealtime()+PERSIST_RETRY_MS);
        // A normal reconnect or lost provider invalidates any older in-flight result.
        if(!grantState.compareAndSet(attempt,next))return;
        android.util.Log.i("AMEnhancer",held?
                "HOST_ACCESS_PERSISTED: exact module control URI; USB authorization remains separate":
                "HOST_ACCESS_TEMPORARY: provider works; persistent grant not available yet");
    }
    static void rememberGrant(Context c){
        if(!HostApp.PACKAGE.equals(c.getPackageName()))return;
        GrantState attempt=grantState.get();
        if(attempt.confirmed||SystemClock.elapsedRealtime()<attempt.retryAt||!persistInFlight.compareAndSet(false,true))return;
        try{
            if(grantState.get()!=attempt)return;
            ContentResolver resolver=c.getContentResolver();
            boolean held=hasPersistedRead(resolver);
            if(!held){resolver.takePersistableUriPermission(ConfigProvider.URI,Intent.FLAG_GRANT_READ_URI_PERMISSION);held=hasPersistedRead(resolver);}
            finishGrantAttempt(attempt,held);
        }catch(SecurityException unsupported){
            // A transient grant can keep IPC working before a persistable grant arrives.
            // Retry on later successful reads with bounded frequency, never bypass denial.
            finishGrantAttempt(attempt,false);
        }finally{persistInFlight.set(false);}
    }
}
