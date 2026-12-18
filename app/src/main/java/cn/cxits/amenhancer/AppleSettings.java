package cn.cxits.amenhancer;
import android.app.*;import android.content.*;import android.os.*;import java.lang.ref.WeakReference;import java.lang.reflect.*;import java.util.*;import java.util.concurrent.atomic.AtomicBoolean;

/** Four native rows: real USB switch, device, compact audio information and usable logs. */
final class AppleSettings {
 static final String CATEGORY="cn.cxits.amenhancer.settings";
 private static final Map<Object,Page> pages=Collections.synchronizedMap(new WeakHashMap<>());
 private static final Map<Object,PendingOpen> pendingOpens=Collections.synchronizedMap(new WeakHashMap<>());
 private AppleSettings(){}
 static Bundle request(Context c,String op,Bundle input){Bundle command=input==null?new Bundle():new Bundle(input);command.putString("op",op);ModuleAccess.call(c,"runtimeHello",RuntimeIdentity.hello());Bundle value=ModuleAccess.call(c,"hostSettings",command);if("stop".equals(op)||"automaticUsb".equals(op)||"contentLanguages".equals(op))HostRuntime.applyConfiguration(value);return value;}

 /** onResume can precede Apple's asynchronous preference-screen population. */
 static void opened(Object fragment){
  if(fragment==null)return;
  PendingOpen prior=pendingOpens.get(fragment);if(prior!=null)prior.cancel();
  PendingOpen request=new PendingOpen(fragment);pendingOpens.put(fragment,request);
  attemptOpen(fragment,request);
 }
 private static void attemptOpen(Object fragment,PendingOpen request){
  if(!request.active()||pendingOpens.get(fragment)!=request)return;
  try{
   Page old=pages.get(fragment);
   if(old!=null&&old.attached(fragment)){request.finish();old.resume();return;}
   ApplePreferences api=new ApplePreferences(fragment.getClass().getClassLoader());
   Object root=api.root(fragment);
   if(root==null){request.retry("preference_screen_not_ready");return;}
   Activity a;
   try{a=(Activity)fragment.getClass().getMethod("getActivity").invoke(fragment);}
   catch(NoSuchMethodException obfuscated){a=UiStyle.activity(api.context(root));}
   if(!UiStyle.alive(a)){request.retry("host_activity_not_ready");return;}
   if(old!=null){old.close();pages.remove(fragment);}
   Page page=new Page(a,api,root);
   page.fragment=new WeakReference<>(fragment);
   pages.put(fragment,page);
   int deferred=request.policy.retries();
   request.finish();
   HostRuntime.log("HOST_SETTINGS_ATTACHED","retries="+deferred+" class="+fragment.getClass().getName());
   page.resume();
  }catch(ScreenNotReady error){
   request.retry(error.getMessage());
  }catch(Throwable error){
   request.finish();
   if(error instanceof VirtualMachineError||error instanceof ThreadDeath)throw (Error)error;
   HostRuntime.log("HOST_SETTINGS_UNSUPPORTED",error.getClass().getSimpleName()+": "+error.getMessage());
  }
 }
 private static final class PendingOpen implements Runnable {
  final WeakReference<Object> owner;
  final NativeSettingsOpenPolicy policy=new NativeSettingsOpenPolicy();
  PendingOpen(Object fragment){owner=new WeakReference<>(fragment);}
  boolean active(){return policy.active();}
  void retry(String reason){
   int delay=policy.nextDelayMs();
   if(delay<0){
    HostRuntime.log("HOST_SETTINGS_ATTACH_TIMEOUT",reason+" retries="+policy.retries());
    finish();
    return;
   }
   if(policy.retries()==1)HostRuntime.log("HOST_SETTINGS_ATTACH_DEFERRED",reason);
   UiCalls.main.removeCallbacks(this);
   UiCalls.main.postDelayed(this,delay);
  }
  void finish(){
   policy.cancel();
   UiCalls.main.removeCallbacks(this);
   Object fragment=owner.get();
   if(fragment!=null&&pendingOpens.get(fragment)==this)pendingOpens.remove(fragment);
  }
  void cancel(){finish();}
  public void run(){
   Object fragment=owner.get();
   if(fragment!=null)attemptOpen(fragment,this);
   else finish();
  }
 }
 static void paused(Object fragment){
  PendingOpen request=pendingOpens.remove(fragment);if(request!=null)request.cancel();
  Page page=pages.get(fragment);if(page!=null)page.pause();
 }
 static void closed(Object fragment){
  PendingOpen request=pendingOpens.remove(fragment);if(request!=null)request.cancel();
  Page page=pages.remove(fragment);if(page!=null)page.close();
 }
 private static final class ScreenNotReady extends IllegalStateException {
  ScreenNotReady(String reason){super(reason);}
 }
 static final class Page {
  final WeakReference<Activity> activity;final ApplePreferences api;final Object root,section,device,output,quality,logs,formats,contentLanguages,checkUpdate,projectGithub,authorGithub,blog;final AtomicBoolean loading=new AtomicBoolean();
  WeakReference<Object> fragment=new WeakReference<>(null);Bundle state=Bundle.EMPTY;Dialog visibleDialog;boolean resumed,closed,needsAccess,busy;
  final Runnable poll=new Runnable(){public void run(){if(!resumed||closed)return;Object owner=fragment.get();if(owner!=null&&!attached(owner)){AppleSettings.closed(owner);AppleSettings.opened(owner);return;}refresh();UiCalls.main.postDelayed(this,1400);}};
  Page(Activity a,ApplePreferences api,Object root)throws Exception{
   activity=new WeakReference<>(a);this.api=api;this.root=root;Context c=api.context(root);
   section=api.category(c,CATEGORY,"AM Enhancer",api.insertionOrder(root,c));device=api.switchItem(c,root,CATEGORY+".usb","USB 独占",0,this::toggle);
    output=api.item(c,CATEGORY+".device","输出设备",1,this::devices);quality=api.item(c,CATEGORY+".quality","音频信息",2,this::quality);logs=api.item(c,CATEGORY+".logs","日志",5,this::logs);contentLanguages=api.item(c,CATEGORY+".contentLanguages","语言与地区",4,this::contentLanguages);formats=api.item(c,CATEGORY+".formats","输出规格",3,()->{Activity owner=alive();if(owner!=null)OutputSettingsPanel.show(owner);});
   checkUpdate=api.item(c,CATEGORY+".checkUpdate","检查更新",6,this::checkForUpdates);
   projectGithub=api.item(c,CATEGORY+".projectGithub","项目 GitHub",7,()->openLink(EnhancerUpdateChannel.PUBLIC_REPO));
   authorGithub=api.item(c,CATEGORY+".authorGithub","作者 GitHub",8,()->openLink(EnhancerUpdateChannel.AUTHOR));
   blog=api.item(c,CATEGORY+".blog","作者博客",9,()->openLink(EnhancerUpdateChannel.BLOG));
   // Commit only after constructing every row; roll back partial insertion.
    try{
     Object previous=api.find.invoke(root,CATEGORY);
     if(previous!=null){
      Object removed=api.remove.invoke(root,previous);
      if(Boolean.FALSE.equals(removed)||api.find.invoke(root,CATEGORY)==previous)
       throw new ScreenNotReady("stale_section_not_detached");
     }
     Object added=api.add.invoke(root,section);
     if(Boolean.FALSE.equals(added)||api.find.invoke(root,CATEGORY)!=section)
      throw new ScreenNotReady("native_screen_refused_section");
     for(Object row:new Object[]{device,output,quality,formats,contentLanguages,logs,checkUpdate,projectGithub,authorGithub,blog})
      if(Boolean.FALSE.equals(api.add.invoke(section,row)))
       throw new ScreenNotReady("native_screen_refused_row");
    api.summary(device,"自动接管 DAC · 默认启动由 Android USB 弹窗决定");api.summary(output,"查看已连接的 DAC");api.summary(quality,"点击查看音源与输出");api.summary(logs,"查看与导出");api.summary(contentLanguages,ContentLanguagePanel.summary(state));
   api.summary(checkUpdate,"当前 "+Compatibility.VERSION+" · 检查签名发布通道");
   api.summary(projectGithub,"查看 APK 发布记录");api.summary(authorGithub,"github.com/canxin121");api.summary(blog,"blog.cxits.cn");
   Bundle prefs=state.getBundle("outputPreferences");api.summary(formats,prefs==null?"自动 · 原采样率":OutputPreferences.from(prefs).summary());
   }catch(Exception failure){
    try{api.remove.invoke(root,section);}
    catch(Exception cleanup){HostRuntime.log("HOST_SETTINGS_ROLLBACK_FAILED",cleanup.getClass().getSimpleName());}
    throw failure;
   }
  }
  boolean attached(Object owner){try{return api.root(owner)==root&&api.find.invoke(root,CATEGORY)==section;}catch(Throwable e){return false;}}
  Activity alive(){Activity a=activity.get();return UiStyle.alive(a)?a:null;}
  void resume(){if(resumed||closed)return;resumed=true;UiCalls.main.post(poll);}
  void pause(){resumed=false;UiCalls.main.removeCallbacks(poll);}
  void close(){closed=true;pause();if(visibleDialog!=null){visibleDialog.dismiss();visibleDialog=null;}try{api.remove.invoke(root,section);}catch(Exception ignored){}}
  void refresh(){Activity a=alive();if(a==null||!loading.compareAndSet(false,true))return;UiCalls.run(a,"state",null,b->{loading.set(false);if(closed)return;state=b;needsAccess=false;render();},e->{loading.set(false);if(closed)return;needsAccess=ModuleAccess.unavailable(e);api.summary(device,needsAccess?"点击连接模块":"读取失败，点击重试");});}
  boolean desiredOn(){return state.getBoolean("usbAutoEnabled",false);}
  void render(){try{api.checked(device,desiredOn());}catch(Exception e){HostRuntime.log("NATIVE_SWITCH_RENDER_FAILED",e.getClass().getSimpleName());}api.enabled(device,!busy);api.enabled(output,!busy);
   String summary=busy?"正在处理…":state.getBoolean("faultBlocking")?"输出已暂停，查看日志":state.getBoolean("leased")?"已连接，直接输出":desiredOn()?automaticStatus(state):"关闭时使用系统输出";api.summary(device,summary);
   String selected="查看已连接的 DAC";
   ArrayList<Bundle> list=state.getParcelableArrayList("usbDevices");
   if(list!=null)for(Bundle d:list){
    if(d.getString("id","").equals(state.getString("device","")))selected=UiStyle.clean(d.getString("name","USB DAC"),65);
   }
   api.summary(output,selected);api.summary(quality,new AudioInfoModel(state).summary);api.summary(logs,"查看与导出");api.summary(contentLanguages,ContentLanguagePanel.summary(state));Bundle prefs=state.getBundle("outputPreferences");api.summary(formats,prefs==null?"自动 · 原采样率":OutputPreferences.from(prefs).summary());
  }
  static String automaticStatus(Bundle b){String status=b.getString("autoUsbState","");if("permission".equals(status))return "等待系统 USB 授权";if("permission_denied".equals(status))return "未获得 USB 授权";return "已开启，连接 DAC 后自动切换";}
  void toggle(boolean on){if(busy||closed)return;if(needsAccess){connectService();return;}Activity a=alive();if(a==null)return;busy=true;render();AutomaticUsbUi.set(a,on,state,b->{busy=false;state=b;render();refresh();},()->{busy=false;render();},e->{busy=false;render();message("操作未完成",e.getMessage());});}
  void devices(){
   Activity a=alive();
   if(busy||closed||a==null)return;
   if(needsAccess){connectService();return;}
   UsbSettingsPanel.show(a);
  }
  void connectService(){Activity a=alive();if(a==null)return;try{ModuleAccess.connect(a);}catch(Exception e){message("无法连接模块",e.getMessage());}}
  void openLink(String link){Activity a=alive();if(a==null)return;
   if(!EnhancerUpdateChannel.PUBLIC_REPO.equals(link)
       &&!EnhancerUpdateChannel.AUTHOR.equals(link)&&!EnhancerUpdateChannel.BLOG.equals(link))throw new SecurityException("Unknown external destination");
   Intent visit=new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(link));visit.addCategory(Intent.CATEGORY_BROWSABLE);
   try{a.startActivity(visit);}catch(Throwable error){message("无法打开链接",UiStyle.clean(error.getMessage(),170));}
  }
  void checkForUpdates(){
   Activity a=alive();
   if(a!=null&&!closed)UpdateCheckUi.show(a,dialog->visibleDialog=dialog);
  }
  void contentLanguages(){if(needsAccess){connectService();return;}Activity a=alive();if(a!=null)visibleDialog=ContentLanguagePanel.show(a,state,b->{state=b;render();});}
  void quality(){Activity a=alive();if(a!=null)visibleDialog=AudioInfoPanel.show(a,state);}
  void logs(){if(needsAccess){connectService();return;}Activity a=alive();if(a!=null)visibleDialog=LogPanel.show(a);}
  void message(String title,String value){Activity a=alive();if(a!=null)visibleDialog=new AlertDialog.Builder(a).setTitle(title).setMessage(value).setPositiveButton("知道了",null).show();}
 }
}
