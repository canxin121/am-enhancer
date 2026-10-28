package cn.cxits.amenhancer.visibilitytest;
import android.app.*;import android.content.*;import android.content.pm.*;import android.net.Uri;import android.os.*;import android.widget.*;
import org.json.*;import java.lang.reflect.*;import dalvik.system.DexClassLoader;import java.io.*;import java.nio.charset.StandardCharsets;
/** Standalone, NO queries and NO instrumentation. Never loads module code before reproducing visibility. */
public class VisibilityProbeActivity extends Activity {
 static final Uri URI=Uri.parse("content://cn.cxits.amenhancer.config/control");static final int CONNECT=28174;
 private TextView text;private JSONObject report=new JSONObject();private Class<?> runtime,volume;private boolean production;
 public void onCreate(Bundle saved){super.onCreate(saved);LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(32,80,32,24);text=new TextView(this);text.setTextSize(14);page.addView(text);Button connect=new Button(this);connect.setText("连接模块服务（无 queries 测试）");connect.setOnClickListener(v->connect());page.addView(connect);setContentView(page);
  try{report.put("package",getPackageName());report.put("process",Application.getProcessName());report.put("uid",android.os.Process.myUid());report.put("api",Build.VERSION.SDK_INT);report.put("has_queries_manifest",false);}catch(Exception ignored){}
  String modulePath=getIntent().getStringExtra("modulePath");if(modulePath!=null){production=true;try{
   ClassLoader loader=new DexClassLoader(modulePath,getCodeCacheDir().getPath(),null,getClassLoader());runtime=Class.forName("cn.cxits.amenhancer.HostRuntime",true,loader);volume=Class.forName("cn.cxits.amenhancer.UsbVolumeController",true,loader);
   Field context=runtime.getDeclaredField("context");context.setAccessible(true);context.set(null,getApplicationContext());Field apk=runtime.getDeclaredField("moduleApk");apk.setAccessible(true);apk.set(null,modulePath);
   Method init=volume.getDeclaredMethod("initialize",Context.class,Application.class);init.setAccessible(true);init.invoke(null,getApplicationContext(),getApplication());Method poll=runtime.getDeclaredMethod("startConfigPolling");poll.setAccessible(true);poll.invoke(null);
   report.put("production_runtime_loaded_without_pm_lookup",true);
  }catch(Throwable e){try{report.put("runtime_load_error",e.toString());}catch(Exception ignored){}}}
  inspect("initial");if(getIntent().getBooleanExtra("connect",false)){if(production)new Handler(Looper.getMainLooper()).postDelayed(this::connect,1800);else connect();}
 }
 private void connect(){try{Intent i=new Intent("cn.cxits.amenhancer.CONNECT_HOST").setComponent(new ComponentName("cn.cxits.amenhancer","cn.cxits.amenhancer.HostBootstrapActivity"));i.putExtra("callerPackage","com.apple.android.music"); // deliberately untrusted spoof bait; receiver must ignore it.
  startActivityForResult(i,CONNECT);
 }catch(Exception e){try{report.put("launch_error",e.toString());}catch(Exception ignored){}save("launch-failed");}}
 protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=CONNECT)return;
  try{report.put("bootstrap_result",result);report.put("returned_uri",data==null||data.getData()==null?JSONObject.NULL:data.getData().toString());
   if(!production&&result==RESULT_OK&&data!=null&&URI.equals(data.getData())){try{getContentResolver().takePersistableUriPermission(URI,Intent.FLAG_GRANT_READ_URI_PERMISSION);report.put("persist_grant",true);}catch(Exception e){report.put("persist_grant",false);report.put("persist_error",e.getClass().getSimpleName());}}
  }catch(Exception ignored){}
  if(production)new Handler(Looper.getMainLooper()).postDelayed(()->inspect("after-bootstrap"),3500);else inspect("after-bootstrap");
 }
 private void inspect(String stage){JSONObject state=new JSONObject();try{
  ProviderInfo info=getPackageManager().resolveContentProvider(URI.getAuthority(),0);state.put("provider_resolved",info!=null);
  try{state.put("module_uid",getPackageManager().getPackageUid("cn.cxits.amenhancer",0));}catch(Exception e){state.put("module_lookup_error",e.toString());}
  try{Bundle command=new Bundle();command.putString("op","state");Bundle result=getContentResolver().call(URI,"hostSettings",null,command);state.put("host_settings_ok",result!=null);if(result!=null){state.put("module_version",result.getString("moduleVersion"));state.put("armed",result.getBoolean("armed"));state.put("leased",result.getBoolean("leased"));}}
  catch(Exception e){state.put("host_settings_ok",false);state.put("call_error",e.toString());}
  try(ContentProviderClient client=getContentResolver().acquireUnstableContentProviderClient(URI)){state.put("broker_client_available",client!=null);}
  try{Bundle b=new Bundle();Binder observer=new Binder();b.putBinder("observer",observer);Bundle reply=getContentResolver().call(URI,"volumeSubscribe",null,b);state.put("volume_subscription_ok",reply!=null);getContentResolver().call(URI,"volumeUnsubscribe",null,b);}catch(Exception e){state.put("volume_subscription_ok",false);state.put("subscription_error",e.toString());}
  state.put("persisted_read_grant",getContentResolver().getPersistedUriPermissions().stream().anyMatch(p->URI.equals(p.getUri())&&p.isReadPermission()));
  if(production&&runtime!=null&&volume!=null){try{Field conf=runtime.getDeclaredField("config");conf.setAccessible(true);Bundle latest=(Bundle)conf.get(null);state.put("production_config_poll_recovered",latest.containsKey("hostSignaturePolicy"));Field subscribed=volume.getDeclaredField("subscribed");subscribed.setAccessible(true);state.put("production_volume_observer_subscribed",subscribed.getBoolean(null));}catch(Throwable e){state.put("runtime_state_error",e.toString());}}
  report.put(stage,state);
 }catch(Exception e){try{state.put("probe_error",e.toString());}catch(Exception ignored){}}
 save(stage);
 }
 private void save(String stage){try{File dir=getExternalFilesDir("visibility");if(dir==null)return;dir.mkdirs();String name=Application.getProcessName().contains(":")?"secondary":"main";try(FileOutputStream out=new FileOutputStream(new File(dir,name+"-report.json"))){out.write(report.toString(2).getBytes(StandardCharsets.UTF_8));}text.setText(report.toString(2));android.util.Log.i("AMEnhancerVisibility",stage+" "+report);}catch(Exception e){android.util.Log.e("AMEnhancerVisibility","Cannot save probe",e);}}
}
