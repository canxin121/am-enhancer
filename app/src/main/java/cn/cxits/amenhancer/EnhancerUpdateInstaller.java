package cn.cxits.amenhancer;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.Locale;
import java.util.function.Consumer;

/** Explicit user-controlled installer; no silent install or exported file provider. */
public final class EnhancerUpdateInstaller extends Activity {
 private static final int PICK_APK=4618,UNKNOWN_SOURCES=4619;
 private static final String ACTION_STATUS="cn.cxits.amenhancer.UPDATE_INSTALL_STATUS";
 private static final long MAX_SIZE=EnhancerUpdateChannel.MAX_APK_BYTES;
 private TextView status,install,choose,close;
 private ProgressBar progress;
 private volatile boolean working;
 private boolean remote;
 private boolean patchedHost;
 private boolean alsoUpdateModule;
 private String target=EnhancerUpdateChannel.TARGET_MODULE;
 private String requestedBuild="";
 private String nextModuleBuildId="";
 private UpdateDownload downloadTask;
 private final Consumer<UpdateDownload.State> downloadUpdates=this::showDownload;
 private File candidate;
 private String candidateBuild="";
 private boolean candidatePatchedHost;
 static PendingIntent issue(Context c,String mode,String buildId){
  String defaultTarget=HostApp.isPatchedHost(c)?EnhancerUpdateChannel.TARGET_PATCHED_HOST:EnhancerUpdateChannel.TARGET_MODULE;
  return issue(c,mode,defaultTarget,buildId,false,"");
 }
 static PendingIntent issue(Context c,String mode,String target,String buildId,boolean alsoUpdateModule,String moduleBuildId){
  String action="remote".equals(mode)?"remote":"local";
  Intent i=new Intent(c,EnhancerUpdateInstaller.class).setAction(action)
   .putExtra("target",target)
   .putExtra("buildId",buildId)
   .putExtra("alsoUpdateModule",alsoUpdateModule)
   .putExtra("moduleBuildId",moduleBuildId==null?"":moduleBuildId)
   .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
  return PendingIntent.getActivity(c,"remote".equals(action)?6232:6231,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
 }
 @Override public void onCreate(Bundle state){super.onCreate(state);
  String action=getIntent().getAction();
  remote=state==null?"remote".equals(action):state.getBoolean("remote");
  HostApp.PatchedHostInfo hostInfo=HostApp.inspectPatchedHost(this);
  patchedHost=state==null?(hostInfo!=null):state.getBoolean("patchedHost",hostInfo!=null);
  String defaultTarget=patchedHost?EnhancerUpdateChannel.TARGET_PATCHED_HOST:EnhancerUpdateChannel.TARGET_MODULE;
  String incomingTarget=state==null?getIntent().getStringExtra("target"):state.getString("target");
  target=(EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(incomingTarget)||EnhancerUpdateChannel.TARGET_MODULE.equals(incomingTarget))
   ?incomingTarget:defaultTarget;
  alsoUpdateModule=state==null?getIntent().getBooleanExtra("alsoUpdateModule",false):state.getBoolean("alsoUpdateModule",false);
  String modBuild=state==null?getIntent().getStringExtra("moduleBuildId"):state.getString("nextModuleBuildId");
  nextModuleBuildId=modBuild==null?"":modBuild;
  candidatePatchedHost=state!=null&&state.getBoolean("candidatePatchedHost",EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(target));
  String build=state==null?getIntent().getStringExtra("buildId"):state.getString("requestedBuild");
  requestedBuild=build==null?"":build;
  UiStyle style=new UiStyle(this);
  boolean dark=style.dark;
  int pageBg=dark?0xFF000000:0xFFF2F2F7;
  int cardBg=dark?0xFF1C1C1E:0xFFFFFFFF;
  int accent=dark?0xFFFA2D48:0xFFFA233B;
  int accentSoft=dark?0x29FA2D48:0x18FA233B;
  int press=dark?0x22FFFFFF:0x16000000;
  LinearLayout root=style.column();root.setBackgroundColor(pageBg);
  int hPad=style.dp(16),baseTop=style.dp(28),baseBottom=style.dp(24);
  root.setPadding(hPad,baseTop,hPad,baseBottom);
  root.setOnApplyWindowInsetsListener((v,insets)->{
   int top=insets.getInsets(WindowInsets.Type.statusBars()).top;
   int bottom=insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
   v.setPadding(hPad,baseTop+top,hPad,baseBottom+bottom);
   return insets;
  });
  TextView heading=style.text("AM Enhancer",26,true);
  heading.setLetterSpacing(-0.02f);
  heading.setPadding(style.dp(4),0,style.dp(4),0);
  root.addView(heading);
  boolean targetPatched=EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(target);
  String captionText=targetPatched
   ?(hostInfo!=null?"Apple Music 便携版更新 · "+hostInfo.hostVersionName+" / AM Enhancer "+hostInfo.moduleVersionName:"Apple Music 便携版更新 · 版本 "+Compatibility.VERSION)
   :"模块更新 · 版本 "+Compatibility.VERSION;
  TextView caption=style.text(captionText,14,false);caption.setTextColor(style.secondary);
  caption.setPadding(style.dp(4),0,style.dp(4),0);
  LinearLayout.LayoutParams a=new LinearLayout.LayoutParams(-1,-2);a.topMargin=style.dp(6);root.addView(caption,a);
  LinearLayout card=style.column();
  card.setBackground(style.shape(cardBg,16));
  card.setPadding(style.dp(16),style.dp(18),style.dp(16),style.dp(16));
  LinearLayout.LayoutParams cardLp=new LinearLayout.LayoutParams(-1,-2);cardLp.topMargin=style.dp(20);
  root.addView(card,cardLp);
  String initialStatus=remote
   ?(targetPatched?"准备从 GitHub 下载 Apple Music 便携版 APK。":"准备从 GitHub 下载 AM Enhancer 模块 APK。")
   :(patchedHost?"请选取已下载的 Apple Music 便携版或模块 APK。签名不匹配的安装包将被拒绝。":"请选取已下载的 APK。签名不匹配的安装包将被拒绝。");
  status=style.text(initialStatus,14.5f,false);status.setTextColor(style.text);status.setLineSpacing(style.dp(4),1f);
  card.addView(status,new LinearLayout.LayoutParams(-1,-2));
  progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
  progress.setMax(1000);progress.setVisibility(View.GONE);
  progress.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
  progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(accent));
  LinearLayout.LayoutParams meter=new LinearLayout.LayoutParams(-1,-2);meter.topMargin=style.dp(14);card.addView(progress,meter);
  choose=style.text(remote?"重新下载":"选择本地 APK",15.5f,true);
  choose.setGravity(Gravity.CENTER);choose.setTextColor(android.graphics.Color.WHITE);
  choose.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(press),style.shape(accent,12),null));
  choose.setOnClickListener(x->{if(remote)download();else chooseDocument();});
  LinearLayout.LayoutParams c=new LinearLayout.LayoutParams(-1,style.dp(48));c.topMargin=style.dp(18);card.addView(choose,c);
  install=style.text("安装已验证的更新",15.5f,true);
  install.setGravity(Gravity.CENTER);install.setTextColor(android.graphics.Color.WHITE);
  install.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(press),style.shape(accent,12),null));
  install.setOnClickListener(x->install());install.setEnabled(false);
  LinearLayout.LayoutParams instLp=new LinearLayout.LayoutParams(-1,style.dp(48));instLp.topMargin=style.dp(10);card.addView(install,instLp);
  close=style.text("关闭",15,true);
  close.setGravity(Gravity.CENTER);close.setTextColor(accent);
  close.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(press),style.shape(accentSoft,12),null));
  close.setOnClickListener(x->finish());
  LinearLayout.LayoutParams d=new LinearLayout.LayoutParams(-1,style.dp(46));d.topMargin=style.dp(12);root.addView(close,d);
  setContentView(root);
  busy(false);
  // Android may recreate this Activity for the PackageInstaller status callback.
  // Do not accidentally open the APK picker instead of handling the system install result.
  if(state==null&&ACTION_STATUS.equals(action)){choose.setVisibility(View.GONE);handleInstallResult(getIntent());return;}
  if(remote&&getLastNonConfigurationInstance() instanceof UpdateDownload){
   downloadTask=(UpdateDownload)getLastNonConfigurationInstance();
   downloadTask.attach(downloadUpdates);
   return;
  }
  if(state!=null){
   String path=state.getString("candidate","");
   if(!path.isEmpty()&&new File(path).isFile())checkFile(new File(path));
   return;
  }
  if(remote)download();else chooseDocument();
 }
 @Override protected void onNewIntent(Intent intent){
  super.onNewIntent(intent);setIntent(intent);
  if(ACTION_STATUS.equals(intent.getAction()))handleInstallResult(intent);
  else if(remote&&"remote".equals(intent.getAction())&&!working){
   String build=intent.getStringExtra("buildId");
   String wanted=build==null?"":build;
   String incomingTarget=intent.getStringExtra("target");
   String wantedTarget=(EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(incomingTarget)||EnhancerUpdateChannel.TARGET_MODULE.equals(incomingTarget))
    ?incomingTarget:target;
   if(candidate!=null&&requestedBuild.equals(wanted)&&target.equals(wantedTarget))return;
   target=wantedTarget;
   requestedBuild=wanted;
   alsoUpdateModule=intent.getBooleanExtra("alsoUpdateModule",false);
   String modBuild=intent.getStringExtra("moduleBuildId");
   nextModuleBuildId=modBuild==null?"":modBuild;
   download();
  }
 }
 @Override protected void onSaveInstanceState(Bundle out){
  super.onSaveInstanceState(out);
  out.putBoolean("remote",remote);out.putBoolean("patchedHost",patchedHost);
  out.putBoolean("candidatePatchedHost",candidatePatchedHost);
  out.putBoolean("alsoUpdateModule",alsoUpdateModule);
  out.putString("target",target);out.putString("requestedBuild",requestedBuild);
  out.putString("nextModuleBuildId",nextModuleBuildId);
  if(candidate!=null)out.putString("candidate",candidate.getAbsolutePath());
 }
 @Override public Object onRetainNonConfigurationInstance(){return working&&candidate!=null?null:downloadTask;}
 @Override protected void onDestroy(){
  if(downloadTask!=null)downloadTask.detach(downloadUpdates,isChangingConfigurations()||(working&&candidate!=null));
  else if(remote&&candidate!=null&&!working&&!isChangingConfigurations())candidate.delete();
  super.onDestroy();
 }
 private void message(String text){if(!isDestroyed()&&!isFinishing()){status.setText(text);}}
 private void busy(boolean value){
  working=value;
  install.setEnabled(!value&&candidate!=null);
  install.setAlpha(install.isEnabled()?1f:0.45f);
  choose.setEnabled(!value);
  choose.setAlpha(choose.isEnabled()?1f:0.45f);
  if(remote){
   choose.setVisibility(!value&&candidate==null?View.VISIBLE:View.GONE);
   install.setVisibility(candidate!=null?View.VISIBLE:View.GONE);
  }
  if(value)progress.setIndeterminate(true);
  progress.setVisibility(value?View.VISIBLE:View.GONE);
 }
 private void onUi(Runnable r){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())r.run();});}
 private void chooseDocument(){if(working)return;Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
  intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("*/*");
  intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
  try{startActivityForResult(intent,PICK_APK);}catch(Exception ex){message("无法打开文件选择器："+UiStyle.clean(ex.getMessage(),150));}
 }
 @Override protected void onActivityResult(int req,int code,Intent data){super.onActivityResult(req,code,data);
  if(req==PICK_APK){if(code!=RESULT_OK||data==null||data.getData()==null){message("没有选择 APK，您可以重新选择。");return;}copyAndCheck(data.getData());}
  else if(req==UNKNOWN_SOURCES){message("请在 Android 设置中允许 AM Enhancer 安装应用，再点击“安装已验证的更新”。");}
 }
 private File target(){File folder=new File(getCacheDir(),"verified-updates");if(!folder.exists()&&!folder.mkdirs())throw new IllegalStateException("无法创建更新缓存目录");return new File(folder,"module-update.apk");}
 private void copyAndCheck(Uri source){if(working)return;busy(true);message("正在读取并验证本地 APK…");new Thread(()->{
  File file=target();long count=0;
  try(InputStream input=getContentResolver().openInputStream(source);FileOutputStream out=new FileOutputStream(file)){
   if(input==null)throw new IOException("无法读取选择的文件");byte[] chunk=new byte[65536];int n;
   while((n=input.read(chunk))!=-1){count+=n;if(count>MAX_SIZE)throw new SecurityException("APK 超过大小限制");out.write(chunk,0,n);}out.getFD().sync();
   if(count<102400)throw new SecurityException("选择的文件不是有效的 APK");
   checkFileVerified(file);
  }catch(Throwable ex){file.delete();onUi(()->{candidate=null;busy(false);message("验证未通过："+UiStyle.clean(ex.getMessage(),190));});}
 },"AME-verify-selected-apk").start();}
 private void download(){
  if(working)return;
  if(downloadTask!=null)downloadTask.detach(downloadUpdates,false);
  downloadTask=null;
  candidate=null;
  choose.setText("重新下载");
  try{
   downloadTask=UpdateDownload.start(getApplicationContext(),target,requestedBuild);
   downloadTask.attach(downloadUpdates);
  }catch(RuntimeException failure){
   busy(false);
   message(UiStyle.clean(failure.getMessage(),200));
  }
 }
 private void showDownload(UpdateDownload.State state){
  if(isFinishing()||isDestroyed())return;
  if(state.file!=null){showVerified(state.file,state.apk);return;}
  if(working!=state.working)busy(state.working);
  if(state.total>0){
   int transferred=(int)(1000L*state.received/state.total);
   progress.setIndeterminate(false);
   progress.setProgress(transferred);
   message(String.format(Locale.getDefault(),"%s\n%.1f%% · %s / %s",state.message,
    transferred/10.0,Formatter.formatShortFileSize(this,state.received),
    Formatter.formatShortFileSize(this,state.total)));
  }else{
   if(state.working)progress.setIndeterminate(true);
   message(state.message);
  }
 }
 private void checkFile(File file){busy(true);message("正在校验 APK…");new Thread(()->{
  try{checkFileVerified(file);}catch(Throwable error){file.delete();onUi(()->{candidate=null;busy(false);message("APK 验证失败："+UiStyle.clean(error.getMessage(),170));});}
 },"AME-verify-install-apk").start();}
 private void checkFileVerified(File file)throws Exception {
  boolean expectPatched=EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(target);
  UpdatePackageVerification.Apk info=remote
   ?UpdatePackageVerification.inspectForTarget(getApplicationContext(),file,expectPatched)
   :UpdatePackageVerification.inspect(getApplicationContext(),file);
  if(!info.newer)throw new IllegalStateException("此 APK 已安装或比当前构建旧，不能作为更新。");
  if(remote&&!requestedBuild.isEmpty()&&!requestedBuild.equals(info.buildId))
   throw new SecurityException("下载的 APK 构建标识与请求不一致。");
  onUi(()->showVerified(file,info));
 }
 private void showVerified(File file,UpdatePackageVerification.Apk info){
  candidate=file;candidateBuild=info.buildId;candidatePatchedHost=info.patchedHost;busy(false);
  if(info.patchedHost){
   message("便携版 APK 已验证 · Apple Music "+info.hostVersionName+" · AM Enhancer "+info.versionName+" · 构建 "+info.buildId.substring(0,8)
    +"\n点击安装后，请在 Android 安装器中确认覆盖更新 Apple Music。");
  }else{
   message("APK 已验证 · "+info.versionName+" · 构建 "+info.buildId.substring(0,8)+"\n点击安装后，请在 Android 安装器中确认。");
  }
 }
 private void install(){if(working||candidate==null)return;
  if(!getPackageManager().canRequestPackageInstalls()){
   new AlertDialog.Builder(this).setTitle("需要系统安装授权").setMessage("Android 需要您允许 AM Enhancer 安装其他应用。只会安装签名与现有模块一致且通过验证的 APK。")
    .setNegativeButton("取消",null).setPositiveButton("打开系统设置",(d,w)->{
     Intent intent=new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName()));
     try{startActivityForResult(intent,UNKNOWN_SOURCES);}catch(Exception ex){message("无法打开系统安装设置："+UiStyle.clean(ex.getMessage(),120));}
    }).show();return;
  }
  busy(true);message("正在向 Android 安装器提交已验证的 APK…");File file=candidate;
  new Thread(()->{
   int id=-1;try{
    boolean expectPatched=EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(target);
    UpdatePackageVerification.Apk confirmed=remote
     ?UpdatePackageVerification.inspectForTarget(getApplicationContext(),file,expectPatched)
     :UpdatePackageVerification.inspect(getApplicationContext(),file);
    if(!confirmed.newer||!candidateBuild.equals(confirmed.buildId)||candidatePatchedHost!=confirmed.patchedHost)
     throw new SecurityException("待安装文件已更换，重新验证后再试");
    PackageInstaller manager=getPackageManager().getPackageInstaller();
    PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
    params.setAppPackageName(confirmed.packageName);params.setSize(file.length());
    if(Build.VERSION.SDK_INT>=31)params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
    id=manager.createSession(params);
    try(PackageInstaller.Session session=manager.openSession(id);InputStream in=new FileInputStream(file);OutputStream out=session.openWrite("base.apk",0,file.length())){
     byte[] chunk=new byte[65536];int n;while((n=in.read(chunk))!=-1)out.write(chunk,0,n);session.fsync(out);
     Intent callback=new Intent(this,EnhancerUpdateInstaller.class).setAction(ACTION_STATUS)
      .putExtra("patchedHost",confirmed.patchedHost)
      .putExtra("alsoUpdateModule",alsoUpdateModule)
      .putExtra("moduleBuildId",nextModuleBuildId)
      .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
     PendingIntent pending=PendingIntent.getActivity(this,id,callback,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_MUTABLE);
     session.commit(pending.getIntentSender());
    }
    onUi(()->message("已提交给 Android 安装器，请按系统提示确认更新。"));
   }catch(Throwable error){if(id>=0)try{getPackageManager().getPackageInstaller().abandonSession(id);}catch(Exception ignored){}
    onUi(()->{busy(false);message("无法安装更新："+UiStyle.clean(error.getMessage(),200));});}
  },"AME-package-install").start();
 }
 private void handleInstallResult(Intent intent){int state=intent.getIntExtra(PackageInstaller.EXTRA_STATUS,Integer.MIN_VALUE);
  boolean isPatched=intent.getBooleanExtra("patchedHost",candidatePatchedHost||EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(target));
  boolean chainModule=intent.getBooleanExtra("alsoUpdateModule",alsoUpdateModule);
  String chainBuild=intent.getStringExtra("moduleBuildId");
  if(chainBuild!=null&&!chainBuild.isEmpty())nextModuleBuildId=chainBuild;
  if(state==PackageInstaller.STATUS_PENDING_USER_ACTION){Intent approve=intent.getParcelableExtra(Intent.EXTRA_INTENT);
   if(approve==null){busy(false);message("系统安装确认请求缺失。");return;}
   busy(true);
   try{
    startActivity(approve);
    message(isPatched
     ?"请在 Android 安装器中确认更新 Apple Music 便携版。"
     :(patchedHost?"请在 Android 安装器中确认更新 AM Enhancer 模块。":"请在 Android 安装器中确认。安装后重启手机，使 LSPosed 加载新模块。"));
   }
   catch(Exception error){busy(false);message("系统安装器无法启动："+UiStyle.clean(error.getMessage(),160));}
  }else if(state==PackageInstaller.STATUS_SUCCESS){
   if(isPatched&&chainModule){
    remote=true;
    target=EnhancerUpdateChannel.TARGET_MODULE;
    requestedBuild=nextModuleBuildId;
    alsoUpdateModule=false;
    candidate=null;
    busy(false);
    choose.setText("继续更新模块 APK");
    choose.setVisibility(View.VISIBLE);
    choose.setOnClickListener(v->download());
    message("Apple Music 便携版安装完成。\n请点击下方按钮继续更新 AM Enhancer 模块，确保两个安装包版本一致。");
   }else if(isPatched){
    message("Apple Music 便携版安装完成。确认外部 AM Enhancer 模块也为同一版本后，重新打开 Apple Music 即可生效。");
    busy(false);
   }else if(patchedHost){
    message("AM Enhancer 模块安装完成。确认 Apple Music 便携版也为同一版本后，重新打开 Apple Music 即可生效。");
    busy(false);
   }else{
    message("安装完成。请重启手机，让 LSPosed 加载新的 AM Enhancer 模块。");
    busy(false);
   }
  }
  else{String detail=UiStyle.clean(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),170);
   message("更新未安装："+(detail.isEmpty()?"系统拒绝或取消安装。":detail));busy(false);}
 }
}
