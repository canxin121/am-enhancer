package cn.cxits.amenhancer;
import android.app.*;
import android.content.*;
import android.hardware.usb.*;
import android.net.Uri;
import android.os.*;
import android.widget.Toast;
import java.util.*;

/** Not a settings screen. Non-exported module-identity handoff for system USB consent and SAF export. */
public final class SettingsBridgeActivity extends Activity {
    private static final String PREF="host_ui_one_shot";
    private static final int SAVE=19074;
    private String action="",device="";
    static synchronized PendingIntent issue(Context c,String action,String device){
        if(!"usb".equals(action)&&!"export".equals(action))throw new IllegalArgumentException("Unsupported UI handoff");
        String token=UUID.randomUUID().toString();
        c.getSharedPreferences(PREF,MODE_PRIVATE).edit().clear().putString("token",token).putString("action",action).putString("device",device).putLong("issuedAt",System.currentTimeMillis()).commit();
        Intent intent=new Intent(c,SettingsBridgeActivity.class).setData(Uri.parse("amhifi://host-ui/"+token));
        return PendingIntent.getActivity(c,104,intent,PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_CANCEL_CURRENT);
    }
    protected void onCreate(Bundle saved){super.onCreate(saved);
        if(saved!=null){action=saved.getString("action","");device=saved.getString("device","");return;}
        SharedPreferences p=getSharedPreferences(PREF,MODE_PRIVATE);String token=getIntent().getData()==null?"":getIntent().getData().getLastPathSegment();long age=System.currentTimeMillis()-p.getLong("issuedAt",0);
        synchronized(SettingsBridgeActivity.class){if(token==null||!token.equals(p.getString("token",""))||age<0||age>120000){finish();return;}action=p.getString("action","");device=p.getString("device","");p.edit().clear().commit();}
        if("usb".equals(action)){
            new Thread(()->{try{UsbManager manager=(UsbManager)getSystemService(USB_SERVICE);UsbDevice d=manager.getDeviceList().get(device);if(d==null)throw new IllegalStateException("USB 设备已断开");ConnectionActions.request(getApplicationContext(),d,true);runOnUiThread(this::finish);}catch(Throwable e){fail(e);}},"AMEnhancer-host-consent").start();
        }else if("export".equals(action)){
            String time=new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date());
            Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"AM-Enhancer-"+Compatibility.VERSION+"-"+time+".zip");
            try{startActivityForResult(save,SAVE);}catch(Exception e){fail(e);}
        }else finish();
    }
    protected void onSaveInstanceState(Bundle state){state.putString("action",action);state.putString("device",device);super.onSaveInstanceState(state);}
    protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=SAVE)return;if(result!=RESULT_OK||data==null||data.getData()==null){finish();return;}Uri uri=data.getData();new Thread(()->{try{DiagnosticExport.write(getApplicationContext(),uri);runOnUiThread(()->{Toast.makeText(this,"诊断日志已导出",Toast.LENGTH_LONG).show();finish();});}catch(Throwable e){fail(e);}},"AMEnhancer-host-export").start();}
    private void fail(Throwable error){DiagnosticLog.get(this).record("HOST_SETTINGS_FLOW_FAILED",error.getClass().getSimpleName()+": "+error.getMessage(),"E","module",android.os.Process.myUid(),android.os.Process.myPid());runOnUiThread(()->{Toast.makeText(this,LogPrivacy.clean(error.getMessage(),300),Toast.LENGTH_LONG).show();finish();});}
}
