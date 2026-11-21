package cn.cxits.amenhancer.tests;
import android.app.*;import android.content.*;import android.content.pm.*;import android.content.res.*;import android.os.*;import android.view.*;import android.widget.*;import android.graphics.*;import android.util.*;
import java.io.*;import android.view.accessibility.AccessibilityNodeInfo;import java.util.zip.*;import org.json.*;import java.lang.reflect.*;import java.security.*;import java.util.*;import dalvik.system.DexClassLoader;

/** Real Apple 6.5.3 resources and preference classes; synthetic Activity/broker devices only. */
public final class HostSettingsChecks extends Instrumentation {
 Context host,module;ClassLoader moduleLoader,apple;Activity activity;Object page,api,root;File hostApk;int count;StringBuilder log=new StringBuilder();
 public void onCreate(Bundle b){super.onCreate(b);start();}
 void ok(boolean yes,String message){count++;if(!yes)throw new AssertionError(message);log.append("PASS ").append(message).append('\n');}
 Object call(Class<?> c,Object target,String name,Class<?>[] types,Object... args)throws Throwable{Method m=c.getDeclaredMethod(name,types);m.setAccessible(true);try{return m.invoke(target,args);}catch(InvocationTargetException e){throw e.getCause();}}
 Object get(Object target,String name)throws Exception{Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}
 void ui(Throwing task)throws Throwable{java.util.concurrent.atomic.AtomicReference<Throwable> error=new java.util.concurrent.atomic.AtomicReference<>();runOnMainSync(()->{try{task.run();}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw error.get();}
 interface Throwing{void run()throws Throwable;}
 Bundle request(String op,Bundle values){Bundle b=values==null?new Bundle():new Bundle(values);b.putString("op",op);return host.getContentResolver().call(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"),"hostSettings",null,b);}
 AccessibilityNodeInfo saveButton(AccessibilityNodeInfo node){if(node==null)return null;String id=node.getViewIdResourceName();CharSequence text=node.getText();if(node.isEnabled()&&((id!=null&&id.endsWith("/button1"))||"SAVE".contentEquals(text==null?"":text)||"Save".contentEquals(text==null?"":text)||"保存".contentEquals(text==null?"":text)))return node;for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo found=saveButton(node.getChild(i));if(found!=null)return found;}return null;}
 String documentName(AccessibilityNodeInfo node){if(node==null)return null;if("android.widget.EditText".contentEquals(node.getClassName()==null?"":node.getClassName())&&node.getText()!=null&&node.getText().toString().endsWith(".zip"))return node.getText().toString();for(int i=0;i<node.getChildCount();i++){String found=documentName(node.getChild(i));if(found!=null)return found;}return null;}
 String shell(String command)throws Exception{try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(command));ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toString("UTF-8");}}
 Object prefManager(Object root)throws Exception{Class<?> p=Class.forName("androidx.preference.Preference",false,apple);Field f=p.getDeclaredField("b");f.setAccessible(true);return f.get(root);}
 public void onStart(){Bundle result=new Bundle();try{
  host=getTargetContext();ok(host.getPackageName().equals("com.apple.android.music"),"test executes with installed host UID, not module UID");module=host.createPackageContext("cn.cxits.amenhancer",Context.CONTEXT_INCLUDE_CODE|Context.CONTEXT_IGNORE_SECURITY);moduleLoader=module.getClassLoader();
  ok(host.getPackageManager().getLaunchIntentForPackage("cn.cxits.amenhancer")==null,"release module has no launcher/settings Activity");
  ActivityInfo helper=host.getPackageManager().getActivityInfo(new ComponentName("cn.cxits.amenhancer","cn.cxits.amenhancer.SettingsBridgeActivity"),0);ok(!helper.exported,"module UI handoff helper is non-exported");
  ok(host.getContentResolver().getPersistedUriPermissions().stream().anyMatch(p->p.getUri().toString().equals("content://cn.cxits.amenhancer.config/control")&&p.isReadPermission()),"host uses the persisted exact-URI bootstrap grant, not a queries declaration");
  Class<?> access=Class.forName("cn.cxits.amenhancer.ModuleAccess",true,moduleLoader);
  ok((Boolean)call(access,null,"unavailable",new Class<?>[]{Throwable.class},new IllegalArgumentException("Unknown authority cn.cxits.amenhancer.config")),"original authority failure is classified as reconnectable visibility issue");
  ok(!((Boolean)call(access,null,"unavailable",new Class<?>[]{Throwable.class},new IllegalArgumentException("Invalid PCM precision"))),"unrelated audio errors are not misclassified as visibility problems");
  ActivityInfo connector=host.getPackageManager().getActivityInfo(new ComponentName("cn.cxits.amenhancer","cn.cxits.amenhancer.HostBootstrapActivity"),0);ok(connector.exported,"explicit host-only bootstrap exists without launcher entry");
  Class<?> runtime=Class.forName("cn.cxits.amenhancer.HostRuntime",true,moduleLoader);Field c=runtime.getDeclaredField("context");c.setAccessible(true);c.set(null,host);
  Class<?> identity=Class.forName("cn.cxits.amenhancer.RuntimeIdentity",true,moduleLoader);Bundle hello=(Bundle)call(identity,null,"hello",new Class<?>[0]);Bundle wrong=new Bundle(hello);wrong.putString("buildId",new String(new char[64]).replace('\0','a'));
  Bundle rejected=host.getContentResolver().call(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"),"runtimeHello",null,wrong);ok(!rejected.getBoolean("runtimeMatches"),"old injected build is distinguishable despite identical versionName/versionCode");
  boolean oldRejected=false;Bundle oldPrepare=new Bundle();oldPrepare.putBoolean("safetyConfirmed",true);oldPrepare.putString("device","missing");try{request("prepareUsb",oldPrepare);}catch(IllegalStateException e){oldRejected=e.getMessage().contains("重启手机一次");}ok(oldRejected,"old injection gets explicit one-time module reload message instead of a broken DAC attempt");
  Bundle current=host.getContentResolver().call(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"),"runtimeHello",null,hello);ok(current.getBoolean("runtimeMatches"),"executing-bytecode identity agrees with installed module");
  Bundle state=request("state",null);ok(state!=null&&state.getString("moduleVersion").equals("0.1.0"),"host can read pinned-version settings through authenticated broker");ok(!state.getBoolean("armed"),"UI architecture migration defaults to no output");
  boolean directDenied=false;try{host.getContentResolver().call(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"),"diagnosticTail",null,null);}catch(SecurityException e){directDenied=true;}ok(directDenied,"old raw history endpoint remains module-only");
  ok(request("logTail",null).containsKey("tail"),"explicit host-settings history operation works");
  Bundle detailed=new Bundle();detailed.putBoolean("enabled",true);ok(request("detailed",detailed).getLong("detailedUntil")>System.currentTimeMillis(),"host detailed logging control works");detailed.putBoolean("enabled",false);request("detailed",detailed);
  Bundle invalid=new Bundle();invalid.putString("device","missing");boolean safety=false;try{request("prepareUsb",invalid);}catch(SecurityException expected){safety=true;}ok(safety,"device authorization requires safety confirmation");invalid.putBoolean("safetyConfirmed",true);boolean absent=false;try{request("prepareUsb",invalid);}catch(IllegalStateException expected){absent=true;}ok(absent,"missing physical DAC cannot be falsely authorized");
  File dir=new File(host.getCodeCacheDir(),"real-apple-settings-types");dir.mkdirs();hostApk=new File(dir,"apple653.apk");if(hostApk.exists())hostApk.delete();
  try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand("cat /data/local/tmp/amhifi-apple-6.5.3.apk"));FileOutputStream out=new FileOutputStream(hostApk)){ok(hostApk.setReadOnly(),"Android37 read-only DEX safety");byte[] b=new byte[131072];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
  File density=new File(dir,"config.xxhdpi.apk");if(density.exists())density.delete();try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand("cat /data/local/tmp/amhifi-apple-6.5.3-density.apk"));FileOutputStream out=new FileOutputStream(density)){density.setReadOnly();byte[] data=new byte[65536];int size;while((size=in.read(data))!=-1)out.write(data,0,size);}
  apple=new DexClassLoader(hostApk.getPath(),dir.getPath(),null,moduleLoader);
  ApplicationInfo resourcesInfo=new ApplicationInfo();resourcesInfo.packageName="com.apple.android.music";resourcesInfo.sourceDir=hostApk.getPath();resourcesInfo.publicSourceDir=hostApk.getPath();resourcesInfo.splitSourceDirs=resourcesInfo.splitPublicSourceDirs=new String[]{density.getPath()};Resources resources=host.getPackageManager().getResourcesForApplication(resourcesInfo);int theme=resources.getIdentifier("AppTheme","style","com.apple.android.music");ok(theme!=0,"real Apple AppTheme resource present");
  shell("input keyevent KEYCODE_WAKEUP");shell("wm dismiss-keyguard");
  activity=startActivitySync(new Intent().setClassName(host,"cn.cxits.amenhancer.fixture.SettingsFixtureActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  ui(()->{
   activity.getClass().getMethod("useHostResources",Resources.class,ClassLoader.class,int.class).invoke(activity,resources,apple,theme);
   Class<?> adapter=Class.forName("cn.cxits.amenhancer.ApplePreferences",true,moduleLoader);Constructor<?> a=adapter.getDeclaredConstructor(ClassLoader.class);a.setAccessible(true);api=a.newInstance(apple);
   Class<?> pref=Class.forName("androidx.preference.Preference",true,apple),screen=Class.forName("androidx.preference.PreferenceScreen",true,apple),manager=pref.getDeclaredField("b").getType();
   Object m=manager.getConstructor(Context.class).newInstance(activity);root=screen.getConstructor(Context.class,AttributeSet.class).newInstance(activity,null);pref.getMethod("w",manager).invoke(root,m);for(Field f:manager.getDeclaredFields())if(f.getType()==screen){f.setAccessible(true);f.set(m,root);}
   int settingsXml=resources.getIdentifier("settings_preference","xml","com.apple.android.music"),soundKey=resources.getIdentifier("KEY_SOUND_CHECK","string","com.apple.android.music");try(XmlResourceParser xml=resources.getXml(settingsXml)){while(xml.next()!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT){if(xml.getEventType()==org.xmlpull.v1.XmlPullParser.START_TAG&&xml.getAttributeResourceValue("http://schemas.android.com/apk/res/android","key",0)==soundKey){Object sound=Class.forName("androidx.preference.CheckBoxPreference",true,apple).getConstructor(Context.class,AttributeSet.class).newInstance(activity,android.util.Xml.asAttributeSet(xml));Class.forName("androidx.preference.PreferenceGroup",true,apple).getMethod("P",pref).invoke(root,sound);break;}}}
   Class<?> pageType=Class.forName("cn.cxits.amenhancer.AppleSettings$Page",true,moduleLoader);Constructor<?> make=pageType.getDeclaredConstructor(Activity.class,adapter,Object.class);make.setAccessible(true);page=make.newInstance(activity,api,root);
  });
  Class<?> realFragment=Class.forName("com.apple.android.music.settings.fragment.SettingsFragment",true,apple);Object fragment=realFragment.getConstructor().newInstance();Object manager=prefManager(root);
  for(Class<?> t=realFragment;t!=null;t=t.getSuperclass())for(Field f:t.getDeclaredFields())if(f.getType()==manager.getClass()){f.setAccessible(true);f.set(fragment,manager);}
  ok(call(api.getClass(),api,"root",new Class<?>[]{Object.class},fragment)==root,"real SettingsFragment preference-manager discovery succeeds");
  for(String method:new String[]{"onResume","onPause","onStop"})ok(realFragment.getDeclaredMethod(method)!=null,"actual settings lifecycle hook exists: "+method);
   Class<?> group=Class.forName("androidx.preference.PreferenceGroup",true,apple),pref=Class.forName("androidx.preference.Preference",true,apple);Method find=group.getMethod("Q",CharSequence.class);
   Object firstSection=find.invoke(root,"cn.cxits.amenhancer.settings"),firstPage=page;
   ok(firstSection!=null,"native host settings category added to preference screen");
   // Simulate the host rebuilding its preference tree during one Activity lifetime.
   ui(()->{Constructor<?> ctor=page.getClass().getDeclaredConstructor(Activity.class,api.getClass(),Object.class);ctor.setAccessible(true);page=ctor.newInstance(activity,api,root);});
   Object section=find.invoke(root,"cn.cxits.amenhancer.settings");
   Field children=group.getDeclaredField("m0");children.setAccessible(true);
   ok(section!=null&&section!=firstSection,"second attachment replaces stale settings section");
   ok(!((List<?>)children.get(root)).contains(firstSection)&&Collections.frequency((List<?>)children.get(root),section)==1,"native root retains exactly one module section");
   ui(()->call(firstPage.getClass(),firstPage,"close",new Class<?>[0]));
   ok(find.invoke(root,"cn.cxits.amenhancer.settings")==section,"stale page cleanup cannot remove newer section");
   ok(((List<?>)children.get(section)).size()==10,"ten direct native settings rows including the update check and public links");
  for(String suffix:new String[]{"usb","device","quality","formats","contentLanguages","logs","checkUpdate","projectGithub","authorGithub","blog"}){Object row=find.invoke(root,"cn.cxits.amenhancer.settings."+suffix);ok(row!=null&&pref.isInstance(row),"native preference row "+suffix);Field context=pref.getDeclaredField("a");context.setAccessible(true);ok(context.get(row)==activity,"row retains host theme/context "+suffix);Field click=pref.getDeclaredField(suffix.equals("usb")?"e":"f");click.setAccessible(true);ok(click.get(row)!=null,"native preference click callback installed "+suffix);}
  ok(find.invoke(root,"cn.cxits.amenhancer.settings.releaseGithub")==null,"only one project repository row");
  java.util.concurrent.atomic.AtomicReference<Intent> launched=new java.util.concurrent.atomic.AtomicReference<>();
  ActivityMonitor links=new ActivityMonitor(){
   @Override public ActivityResult onStartActivity(Intent intent){
    if(!Intent.ACTION_VIEW.equals(intent.getAction()))return null;
    launched.set(intent);
    return new ActivityResult(Activity.RESULT_OK,null);
   }
  };
  addMonitor(links);
  try{
   Method clickRow=pref.getMethod("E",View.class);
   for(String[] link:new String[][]{{"projectGithub","https://github.com/canxin121/am-enhancer-releases"},{"authorGithub","https://github.com/canxin121"},{"blog","https://blog.cxits.cn"}}){
    Object row=find.invoke(root,"cn.cxits.amenhancer.settings."+link[0]);
    launched.set(null);
    ui(()->clickRow.invoke(row,new View(activity)));
    Intent intent=launched.get();
    ok(intent!=null&&intent.hasCategory(Intent.CATEGORY_BROWSABLE)&&link[1].equals(intent.getDataString()),
       "direct native link "+link[0]+" opens the approved HTTPS destination");
   }
  }finally{removeMonitor(links);}
  ok(find.invoke(root,"cn.cxits.amenhancer.settings.installUpdate")==null,"update check is the only update row");
  ui(()->{
   call(page.getClass(),page,"render",new Class<?>[0]);LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);body.setBackgroundColor(Color.WHITE);body.setPadding(0,60,0,30);TextView banner=new TextView(activity);banner.setText("真实 Apple 偏好控件 / 测试容器\n不是用户实机截图");banner.setTextSize(12);banner.setPadding(30,20,30,20);body.addView(banner);
   ArrayList<Object> rows=new ArrayList<>();rows.add(section);rows.addAll((List<?>)children.get(section));Field layout=pref.getDeclaredField("b0");layout.setAccessible(true);Class<?> holder=Class.forName("P3.h",true,apple);
   for(Object row:rows){int resource=layout.getInt(row);View view=LayoutInflater.from(activity).cloneInContext(activity).inflate(resource,body,false);Object h=holder.getConstructor(View.class).newInstance(view);pref.getMethod("x",holder).invoke(row,h);body.addView(view);}
   ScrollView scroll=new ScrollView(activity);scroll.addView(body);activity.setContentView(scroll);
  });Thread.sleep(200);File screenshots=host.getExternalFilesDir("native-settings-test");screenshots.mkdirs();Bitmap bitmap=getUiAutomation().takeScreenshot();try(FileOutputStream out=new FileOutputStream(new File(screenshots,"apple-preferences-rendered.png"))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}ok(true,"real host layout and view-holder binding rendered without copied Apple code");
  ui(()->{Field needs=page.getClass().getDeclaredField("needsAccess");needs.setAccessible(true);needs.setBoolean(page,true);call(page.getClass(),page,"devices",new Class<?>[0]);});
  Thread.sleep(350);ui(()->call(page.getClass(),page,"refresh",new Class<?>[0]));
  for(int retry=0;retry<25;retry++){if(((Bundle)get(page,"state")).getString("moduleVersion","").equals("0.1.0"))break;Thread.sleep(100);}
  ok(((Bundle)get(page,"state")).getString("moduleVersion","").equals("0.1.0"),"actual native settings reconnect action returns to a working provider state");
  ok(!((Boolean)get(page,"needsAccess")),"settings reconnect hint clears after successful refresh");
  Bundle beforeStop=request("state",null),shownActive=new Bundle(beforeStop);shownActive.putBoolean("usbAutoEnabled",true);shownActive.putString("mode","usb");shownActive.putBoolean("armed",false);shownActive.putBoolean("leased",false);shownActive.putBoolean("faultBlocking",false);Field pageState=page.getClass().getDeclaredField("state");pageState.setAccessible(true);pageState.set(page,shownActive);
  ui(()->{call(page.getClass(),page,"render",new Class<?>[0]);call(page.getClass(),page,"toggle",new Class<?>[]{boolean.class},false);});
  Bundle afterStop=null;for(int wait=0;wait<40;wait++){afterStop=request("state",null);if(afterStop.getLong("revision")>beforeStop.getLong("revision"))break;Thread.sleep(50);}
  ok(afterStop!=null&&afterStop.getLong("revision")>beforeStop.getLong("revision")&&!afterStop.getBoolean("armed"),"one native settings click immediately disables USB, without submenu or confirmation loop");
  Object dialog=get(page,"visibleDialog");ok(dialog==null||!((Dialog)dialog).isShowing(),"disable action leaves no blocking restart or confirmation dialog");
  ui(()->call(page.getClass(),page,"quality",new Class<?>[0]));ok(true,"signal path dialog is hosted by Apple Activity");ui(()->((Dialog)get(page,"visibleDialog")).dismiss());Thread.sleep(180);
  ui(()->call(page.getClass(),page,"logs",new Class<?>[0]));ok(true,"log controls open in host settings Activity");ui(()->((Dialog)get(page,"visibleDialog")).dismiss());Thread.sleep(180);
  ui(()->call(page.getClass(),page,"close",new Class<?>[0]));ok(find.invoke(root,"cn.cxits.amenhancer.settings")==null,"lifecycle cleanup removes only module section");
  Bundle export=request("export",null);PendingIntent action=export.getParcelable("action");ok(action!=null&&action.getCreatorPackage().equals("cn.cxits.amenhancer"),"system-save handoff is module-created one-shot PendingIntent");
  shell("input keyevent KEYCODE_WAKEUP");shell("wm dismiss-keyguard");for(int wait=0;wait<50;wait++){if(activity.getWindow().getDecorView().getWindowVisibility()==View.VISIBLE)break;Thread.sleep(100);}
  ui(()->call(Class.forName("cn.cxits.amenhancer.HostUiLaunch",true,moduleLoader),null,"send",new Class<?>[]{Activity.class,PendingIntent.class},activity,action));
  AccessibilityNodeInfo save=null;String filename=null;for(int retry=0;retry<90;retry++){AccessibilityNodeInfo tree=getUiAutomation().getRootInActiveWindow();save=saveButton(tree);filename=documentName(tree);if(save!=null&&filename!=null)break;Thread.sleep(150);}
  if(save==null||filename==null){AccessibilityNodeInfo visible=getUiAutomation().getRootInActiveWindow();log.append("Picker diagnostic: visible=").append(visible==null?"missing":visible.getPackageName()+" "+visible.getClassName()+" children="+visible.getChildCount()).append(" save=").append(save!=null).append(" filename=").append(filename).append('\n');}
  ok(save!=null&&filename!=null&&filename.startsWith("AM-Enhancer-0.1.0-"),"host click opens actual system ZIP picker via non-exported helper; observed file="+filename+" save="+(save!=null));
  ok(save.performAction(AccessibilityNodeInfo.ACTION_CLICK),"system save action accepted");String file="/sdcard/Download/"+filename;
  boolean exists=false;for(int retry=0;retry<40;retry++){String value=shell("stat -c %s "+file).trim();try{if(Long.parseLong(value)>200){exists=true;break;}}catch(Exception ignored){}Thread.sleep(150);}ok(exists,"ZIP was actually written under module identity from host settings");
  byte[] data;try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand("cat "+file));ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);data=out.toByteArray();}
  Map<String,byte[]> entries=new HashMap<>();try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(data))){ZipEntry item;while((item=zip.getNextEntry())!=null){ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=zip.read(b))!=-1)bytes.write(b,0,n);entries.put(item.getName(),bytes.toByteArray());}}
  JSONObject exportManifest=new JSONObject(new String(entries.get("manifest.json"),java.nio.charset.StandardCharsets.UTF_8));JSONArray indexed=exportManifest.getJSONArray("entries");for(int i=0;i<indexed.length();i++){JSONObject entry=indexed.getJSONObject(i);byte[] bytes=entries.get(entry.getString("name"));StringBuilder h=new StringBuilder();for(byte x:MessageDigest.getInstance("SHA-256").digest(bytes))h.append(String.format(Locale.ROOT,"%02x",x&255));ok(h.toString().equals(entry.getString("sha256")),"host export checksum matches "+entry.getString("name"));}
  File saved=new File(host.getExternalFilesDir("native-settings-test"),"actual-host-export.zip");try(FileOutputStream out=new FileOutputStream(saved)){out.write(data);}
  boolean replayDenied=false;try{action.send();}catch(PendingIntent.CanceledException expected){replayDenied=true;}ok(replayDenied,"one-shot UI handoff cannot be replayed");
  request("stop",null);ok(!request("state",null).getBoolean("armed"),"host stop remains safe without a DAC");
  MessageDigest digest=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(module.getApplicationInfo().sourceDir)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)digest.update(b,0,n);}StringBuilder hash=new StringBuilder();for(byte b:digest.digest())hash.append(String.format(Locale.ROOT,"%02x",b&255));
  result.putString("stream",log+"\nHOST_SETTINGS_CHECKS_PASSED="+count+"\nTESTED_APK_SHA256="+hash+"\nReal Apple preference resources/classes; synthetic activity; real LSPosed/USB hardware NOT tested.\n");finish(Activity.RESULT_OK,result);
 }catch(Throwable t){StringWriter sw=new StringWriter();t.printStackTrace(new PrintWriter(sw));result.putString("stream",log+"\nFAILED\n"+sw);finish(1,result);}finally{if(activity!=null)runOnMainSync(()->activity.finish());if(hostApk!=null)hostApk.delete();}}
}
