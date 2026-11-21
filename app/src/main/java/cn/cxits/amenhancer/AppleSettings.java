package cn.cxits.amenhancer;
import android.app.*;import android.content.*;import android.os.*;import android.view.*;import android.widget.*;import java.lang.ref.WeakReference;import java.lang.reflect.*;import java.util.*;import java.util.concurrent.atomic.AtomicBoolean;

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
  final WeakReference<Activity> activity;final ApplePreferences api;final Object root,section,device,output,quality,logs,formats,contentLanguages,checkUpdate,installUpdate,projectGithub,releaseGithub,authorGithub,blog;final AtomicBoolean loading=new AtomicBoolean();
  WeakReference<Object> fragment=new WeakReference<>(null);Bundle state=Bundle.EMPTY;Dialog visibleDialog;boolean resumed,closed,needsAccess,busy;
  final Runnable poll=new Runnable(){public void run(){if(!resumed||closed)return;Object owner=fragment.get();if(owner!=null&&!attached(owner)){AppleSettings.closed(owner);AppleSettings.opened(owner);return;}refresh();UiCalls.main.postDelayed(this,1400);}};
  Page(Activity a,ApplePreferences api,Object root)throws Exception{
   activity=new WeakReference<>(a);this.api=api;this.root=root;Context c=api.context(root);
   section=api.category(c,CATEGORY,"AM Enhancer",api.insertionOrder(root,c));device=api.switchItem(c,root,CATEGORY+".usb","USB 独占",0,this::toggle);
    output=api.item(c,CATEGORY+".device","输出设备",1,this::devices);quality=api.item(c,CATEGORY+".quality","音频信息",2,this::quality);logs=api.item(c,CATEGORY+".logs","日志",5,this::logs);contentLanguages=api.item(c,CATEGORY+".contentLanguages","语言与地区",4,this::contentLanguages);formats=api.item(c,CATEGORY+".formats","输出规格",3,()->{Activity owner=alive();if(owner!=null)OutputSettingsPanel.show(owner);});
   checkUpdate=api.item(c,CATEGORY+".checkUpdate","检查更新",6,this::checkForUpdates);
   installUpdate=api.item(c,CATEGORY+".installUpdate","安装更新",7,()->openUpdater("local"));
   projectGithub=api.item(c,CATEGORY+".projectGithub","项目 GitHub",8,()->openLink(EnhancerUpdateChannel.PROJECT_REPO));
   releaseGithub=api.item(c,CATEGORY+".releaseGithub","APK 发布仓库",9,()->openLink(EnhancerUpdateChannel.PUBLIC_REPO));
   authorGithub=api.item(c,CATEGORY+".authorGithub","作者 GitHub",10,()->openLink(EnhancerUpdateChannel.AUTHOR));
   blog=api.item(c,CATEGORY+".blog","作者博客",11,()->openLink(EnhancerUpdateChannel.BLOG));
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
     for(Object row:new Object[]{device,output,quality,formats,contentLanguages,logs,checkUpdate,installUpdate,projectGithub,releaseGithub,authorGithub,blog})
      if(Boolean.FALSE.equals(api.add.invoke(section,row)))
       throw new ScreenNotReady("native_screen_refused_row");
    api.summary(device,"自动接管 DAC · 默认启动由 Android USB 弹窗决定");api.summary(output,"自动选择已连接的 DAC");api.summary(quality,"点击查看音源与输出");api.summary(logs,"查看与导出");api.summary(contentLanguages,ContentLanguagePanel.summary(state));
   api.summary(checkUpdate,"当前 0.1.0 · 检查签名发布通道");api.summary(installUpdate,"选择 APK 并验证签名后安装");
   api.summary(projectGithub,"github.com/canxin121/am-enhancer · 私有源码");api.summary(releaseGithub,"github.com/canxin121/am-enhancer-releases · 公开 APK");api.summary(authorGithub,"github.com/canxin121");api.summary(blog,"blog.cxits.cn");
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
   String selected="自动选择已连接的 DAC";ArrayList<Bundle> list=state.getParcelableArrayList("usbDevices");if(list!=null)for(Bundle d:list)if(d.getString("id","").equals(state.getString("device","")))selected=UiStyle.clean(d.getString("name","USB DAC"),65);api.summary(output,selected.equals("未选择设备")?"自动选择已连接的 DAC":selected);api.summary(quality,new AudioInfoModel(state).summary);api.summary(logs,"查看与导出");api.summary(contentLanguages,ContentLanguagePanel.summary(state));Bundle prefs=state.getBundle("outputPreferences");api.summary(formats,prefs==null?"自动 · 原采样率":OutputPreferences.from(prefs).summary());
  }
  void task(String op,Bundle extras,java.util.function.Consumer<Bundle> done){Activity a=alive();if(a==null)return;UiCalls.run(a,op,extras,b->{if(closed)return;busy=false;if(done!=null)done.accept(b);refresh();},e->{busy=false;render();if(ModuleAccess.unavailable(e)){needsAccess=true;connectService();}else message("操作未完成",UiStyle.clean(e.getMessage(),300));});}
  static String automaticStatus(Bundle b){String status=b.getString("autoUsbState","");if("permission".equals(status))return "等待系统 USB 授权";if("permission_denied".equals(status))return "未授权，可在音频信息的设置中重试";return "已开启，连接 DAC 后自动切换";}
  void toggle(boolean on){if(busy||closed)return;if(needsAccess){connectService();return;}Activity a=alive();if(a==null)return;busy=true;render();AutomaticUsbUi.set(a,on,state,b->{busy=false;state=b;render();refresh();},()->{busy=false;render();},e->{busy=false;render();message("操作未完成",e.getMessage());});}
  void devices(){if(busy||alive()==null)return;if(needsAccess){connectService();return;}task("retryUsb",null,b->{state=b;render();if(!desiredOn())message("输出设备","开启 USB 独占后自动选择已连接的 DAC。");else if(!b.getBoolean("armed")&&"waiting".equals(b.getString("autoUsbState")))message("等待设备","插入 DAC 后自动连接，无需重新开启开关。");});}
  void confirmDevice(Bundle dev){Activity a=alive();if(a==null)return;UiStyle s=new UiStyle(a);LinearLayout body=s.column();body.setPadding(s.dp(24),s.dp(4),s.dp(24),0);TextView note=s.text("先摘下耳机，并调低 DAC 音量。",15,false);body.addView(note);CheckBox safe=new CheckBox(a);safe.setText("已确认低音量");safe.setMinHeight(s.dp(48));body.addView(safe);
   AlertDialog dialog=new AlertDialog.Builder(a).setTitle(dev.getString("name","USB DAC")).setView(body).setNegativeButton("取消",null).setPositiveButton("连接",null).create();visibleDialog=dialog;dialog.setOnShowListener(v->{Button button=dialog.getButton(-1);button.setEnabled(false);safe.setOnCheckedChangeListener((x,checked)->button.setEnabled(checked));button.setOnClickListener(x->{dialog.dismiss();busy=true;render();Bundle q=new Bundle();q.putString("device",dev.getString("id"));q.putBoolean("safetyConfirmed",true);task("prepareUsb",q,this::launch);});});dialog.show();
  }
  void launch(Bundle b){Activity a=alive();if(a==null)return;try{PendingIntent p=b.getParcelable("action");if(p==null)throw new IllegalStateException("未创建系统请求");HostUiLaunch.send(a,p);}catch(Throwable e){message("无法打开",e.getMessage());}}
  void connectService(){Activity a=alive();if(a==null)return;try{ModuleAccess.connect(a);}catch(Exception e){message("无法连接模块",e.getMessage());}}
  void openLink(String link){Activity a=alive();if(a==null)return;
   if(!EnhancerUpdateChannel.PUBLIC_REPO.equals(link)&&!EnhancerUpdateChannel.PROJECT_REPO.equals(link)&&!EnhancerUpdateChannel.AUTHOR.equals(link)&&!EnhancerUpdateChannel.BLOG.equals(link))throw new SecurityException("Unknown external destination");
   Intent visit=new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(link));visit.addCategory(Intent.CATEGORY_BROWSABLE);
   try{a.startActivity(visit);}catch(Throwable error){message("无法打开链接",UiStyle.clean(error.getMessage(),170));}
  }
  void openUpdater(String mode){Activity a=alive();if(a==null)return;
   Bundle input=new Bundle();input.putString("mode",mode);
   UiCalls.run(a,"openUpdater",input,b->{try{
    PendingIntent pending=b.getParcelable("action");if(pending==null)throw new IllegalStateException("缺少更新安装入口");
    HostUiLaunch.send(a,pending);
   }catch(Throwable failure){message("无法打开更新安装器",UiStyle.clean(failure.getMessage(),180));}},error->message("模块服务不可用",UiStyle.clean(error.getMessage(),180)));
  }
  void checkForUpdates(){
   Activity a=alive();if(a==null)return;
   api.summary(checkUpdate,"正在检查官方签名通道…");
   Bundle input=new Bundle();input.putBoolean("force",true);
   UiCalls.run(a,"checkUpdates",input,b->{
    if(closed)return;
    String status=b.getString("status","held");boolean newer=b.getBoolean("newer",false);
    String title,message,positive;
    if("new".equals(status)&&newer){
     String id=b.getString("buildId","");
     title="发现新构建";
     message="AM Enhancer "+b.getString("version","")+"\n构建 "+(id.length()>=8?id.substring(0,8):id)+"\n\n"+b.getString("notes","");
     positive="下载并安装";
     api.summary(checkUpdate,"发现已签名的新构建，点击查看");
    }else if("held".equals(status)){
     title="公开更新暂不可用";
     message="当前为 0.1.0。公开发布通道尚未开放自动下载。\n\n您可以从项目 GitHub 获取 APK，在“安装更新”中选择并验证。";
     positive="安装本地 APK";
     api.summary(checkUpdate,"公开发布通道尚未开放");
    }else{
     title="没有可用更新";
     message="当前版本：0.1.0\n当前构建："+BuildStamp.ID.substring(0,8)+"\n\n签名通道没有更新的公开构建。";
     positive="安装本地 APK";
     api.summary(checkUpdate,"已检查 · 当前为最新公开构建");
    }
    Activity host=alive();if(host==null)return;
    visibleDialog=new AlertDialog.Builder(host).setTitle(title).setMessage(message)
     .setNegativeButton("关闭",null)
     .setNeutralButton("项目 GitHub",(dialog,which)->openLink(EnhancerUpdateChannel.PUBLIC_REPO))
     .setPositiveButton(positive,(dialog,which)->openUpdater(newer?"remote":"local")).show();
   },error->{api.summary(checkUpdate,"检查失败，点击重试");message("检查更新失败",UiStyle.clean(error.getMessage(),250));});
  }
  void contentLanguages(){if(needsAccess){connectService();return;}Activity a=alive();if(a!=null)visibleDialog=ContentLanguagePanel.show(a,state,b->{state=b;render();});}
  void quality(){Activity a=alive();if(a!=null)visibleDialog=AudioInfoPanel.show(a,state);}
  void logs(){if(needsAccess){connectService();return;}Activity a=alive();if(a!=null)visibleDialog=LogPanel.show(a);}
  void message(String title,String value){Activity a=alive();if(a!=null)visibleDialog=new AlertDialog.Builder(a).setTitle(title).setMessage(value).setPositiveButton("知道了",null).show();}
 }
}
