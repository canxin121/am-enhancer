#!/usr/bin/env python3
"""Compiles production Compose settings injection against audited 7.0 raw model shapes.
No APK, device, settings state or USB state is mutated by these JVM fixtures."""
from pathlib import Path
import subprocess
import shutil

work=Path('build/settings700-fixtures')
src=work/'src'
classes=work/'classes'
src.mkdir(parents=True,exist_ok=True)
if classes.exists():shutil.rmtree(classes)
classes.mkdir(parents=True)
fake={
 'android/content/Context.java': '''
package android.content;
import android.content.pm.PackageManager;
public class Context {
 public String packageName="com.apple.android.music";
 public PackageManager manager=new PackageManager();
 public String getPackageName(){return packageName;}
 public PackageManager getPackageManager(){return manager;}
 public Context getApplicationContext(){return this;}
}''',
 'android/content/Intent.java': '''
package android.content;
import android.net.Uri;
public class Intent {
 public static final String ACTION_VIEW="android.intent.action.VIEW";
 public static final String CATEGORY_BROWSABLE="android.intent.category.BROWSABLE";
 private final Uri data;
 public Intent(String action,Uri u){data=u;}
 public String getDataString(){return data.toString();}
 public Intent addCategory(String category){return this;}
}''',
 'android/content/DialogInterface.java': '''
package android.content;
public interface DialogInterface {
 interface OnClickListener {void onClick(DialogInterface d,int which);}
 interface OnDismissListener {void onDismiss(DialogInterface d);}
}''',
 'android/content/pm/PackageInfo.java': '''
package android.content.pm;
public class PackageInfo {
 public String versionName="7.0.0";
 public long versionCode=1614;
 public long getLongVersionCode(){return versionCode;}
}''',
 'android/content/pm/PackageManager.java': '''
package android.content.pm;
public class PackageManager {
 public final PackageInfo info=new PackageInfo();
 public PackageInfo getPackageInfo(String name,int flags){return info;}
}''',
 'android/app/Activity.java': '''
package android.app;
import android.content.Context;import android.content.Intent;
public class Activity extends Context {
 public boolean destroyed;
 public int links;
 public String lastLink;
 public void startActivity(Intent i){links++;lastLink=i.getDataString();}
}''',
 'android/app/Dialog.java': '''
package android.app;
import android.content.DialogInterface;
public class Dialog implements DialogInterface {
 boolean showing;
 private OnDismissListener listener;
 public boolean isShowing(){return showing;}
 public void setOnDismissListener(OnDismissListener listener){this.listener=listener;}
 public void dismiss(){if(!showing)return;showing=false;if(listener!=null)listener.onDismiss(this);}
}''',
 'android/app/PendingIntent.java': '''
package android.app;
public final class PendingIntent {}''',
 'android/app/AlertDialog.java': '''
package android.app;
import android.content.DialogInterface;
public class AlertDialog extends Dialog {
 public static AlertDialog shown;
 public String title,message,positiveLabel,neutralLabel;
 public Object view;
 private DialogInterface.OnClickListener positive;
 public void pressPositive(){positive.onClick(this,-1);dismiss();}
 public static final class Builder {
  private final AlertDialog dialog=new AlertDialog();
  public Builder(Activity owner){}
  public Builder setTitle(String title){dialog.title=title;return this;}
  public Builder setMessage(String text){dialog.message=text;return this;}
  public Builder setView(Object view){dialog.view=view;return this;}
  public Builder setPositiveButton(String title,DialogInterface.OnClickListener cb){dialog.positiveLabel=title;dialog.positive=cb;return this;}
  public Builder setNegativeButton(String title,DialogInterface.OnClickListener cb){return this;}
  public Builder setNeutralButton(String title,DialogInterface.OnClickListener cb){dialog.neutralLabel=title;return this;}
  public AlertDialog show(){dialog.showing=true;shown=dialog;return dialog;}
 }
}''',
 'android/view/Gravity.java': '''
package android.view;
public final class Gravity {public static final int CENTER_VERTICAL=16;}''',
 'android/widget/ProgressBar.java': '''
package android.widget;
import android.app.Activity;
public final class ProgressBar {
 public boolean indeterminate;
 public ProgressBar(Activity owner){}
 public void setIndeterminate(boolean value){indeterminate=value;}
}''',
 'android/widget/LinearLayout.java': '''
package android.widget;
import android.app.Activity;import java.util.ArrayList;
public final class LinearLayout {
 public final ArrayList<Object> children=new ArrayList<>();
 public LinearLayout(Activity owner){}
 public void setGravity(int gravity){}
 public void setPadding(int a,int b,int c,int d){}
 public void addView(Object view,LayoutParams params){children.add(view);}
 public static final class LayoutParams {
  public LayoutParams(int width,int height){}
  public LayoutParams(int width,int height,float weight){}
 }
}''',
 'android/widget/TextView.java': '''
package android.widget;
public final class TextView {public void setPadding(int a,int b,int c,int d){}}''',
 'android/net/Uri.java': '''
package android.net;
public class Uri {
 private final String value;
 private Uri(String value){this.value=value;}
 public static Uri parse(String source){return new Uri(source);}
 @Override public String toString(){return value;}
}''',
 'android/os/Handler.java': '''
package android.os;
public class Handler {public boolean post(Runnable action){action.run();return true;}}''',
 'android/os/Bundle.java': '''
package android.os;
import java.util.*;
public class Bundle {
 private final Map<String,Object> map=new HashMap<>();
 public static final Bundle EMPTY=new Bundle();
 public Bundle(){}
 public Bundle(Bundle source){map.putAll(source.map);}
 public boolean getBoolean(String key,boolean defaultValue){Object v=map.get(key);return v instanceof Boolean?(Boolean)v:defaultValue;}
 public String getString(String key,String defaultValue){Object v=map.get(key);return v instanceof String?(String)v:defaultValue;}
 public String getString(String key){return getString(key,null);}
 public void putBoolean(String key,boolean val){map.put(key,val);}
 public void putString(String key,String val){map.put(key,val);}
 public boolean containsKey(String key){return map.containsKey(key);}
 public long getLong(String key,long fallback){Object value=map.get(key);return value instanceof Long?(Long)value:fallback;}
 public void putLong(String key,long value){map.put(key,value);}
 public Bundle getBundle(String key){Object value=map.get(key);return value instanceof Bundle?(Bundle)value:null;}
 public void putBundle(String key,Bundle value){map.put(key,value);}
 public void putParcelable(String key,Object value){map.put(key,value);}
 @SuppressWarnings("unchecked") public <T> T getParcelable(String key){return (T)map.get(key);}
}''',
 'de/robv/android/xposed/XC_MethodHook.java': '''
package de.robv.android.xposed;
public class XC_MethodHook {
 protected void beforeHookedMethod(MethodHookParam p){}
 protected void afterHookedMethod(MethodHookParam p){}
 public static class MethodHookParam {
  public Object thisObject, result;public Object[] args;public Throwable throwable;
  public Object getResult(){return result;}
  public void setResult(Object x){result=x;}
  public boolean hasThrowable(){return throwable!=null;}
 }
}''',
 'de/robv/android/xposed/XposedBridge.java': '''
package de.robv.android.xposed;
import java.lang.reflect.*;import java.util.*;
public final class XposedBridge {
 public static final Map<Method,XC_MethodHook> hooks=new HashMap<>();
 public static void hookMethod(Method method,XC_MethodHook callback){hooks.put(method,callback);}
 public static Object invoke(Object instance,Method method,Object...args)throws Exception{
  XC_MethodHook listener=hooks.get(method);
  XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();
  p.thisObject=instance;p.args=args;
  if(listener!=null)listener.beforeHookedMethod(p);
  try{p.result=method.invoke(instance,args);}catch(InvocationTargetException err){p.throwable=err.getCause();}
  if(listener!=null)listener.afterHookedMethod(p);
  if(p.throwable!=null)throw new RuntimeException(p.throwable);
  return p.result;
 }
}''',
 'kotlin/Unit.java': '''
package kotlin;
public final class Unit {
 public static final Unit f62987a=new Unit();
 private Unit(){}
}''',
 'pi/a.java': '''
package pi;
public interface a<T> {T invoke();}
''',
 'pi/l.java': '''
package pi;
public interface l<T,R> {R invoke(T value);}
''',
 'z0/TestMutableState.java': '''
package z0;
import java.util.Objects;
public class TestMutableState {
 public static Runnable observer;
 private Runnable invalidate;
 private Object value;
 protected TestMutableState(Object initial){value=initial;}
 public Object getValue(){
  if(observer!=null)invalidate=observer;
  return value;
 }
 public void setValue(Object next){
  if(Objects.equals(value,next))return;
  value=next;
  if(invalidate!=null)invalidate.run();
 }
}''',
 'z0/z0.java': '''
package z0;
public final class z0 extends TestMutableState {public z0(Object initial){super(initial);}}''',
 'Fi/N.java': '''
package Fi;
import z0.z0;
public final class N {public static z0 n(Object initial){return new z0(initial);}}''',
 'z0/D0.java': '''
package z0;
public final class D0 extends TestMutableState {public D0(Object initial){super(initial);}}''',
 'Bh/b.java': '''
package Bh;
import z0.D0;
public final class b {public static D0 j(Object initial){return new D0(initial);}}''',
 'com/apple/android/music/settings2/model/b$a.java': '''
package com.apple.android.music.settings2.model;
import java.util.List;
public class b$a {
 public final String a;
 public final List<?> f49978c;
 public b$a(String title,List<?> list,CharSequence content,int mask){
  a=title;f49978c=list;
 }
}''',
 'com/apple/android/music/settings2/model/b$b$b.java': '''
package com.apple.android.music.settings2.model;
import pi.a;import kotlin.Unit;
public class b$b$b {
 public final String f49991b,f49992c;
 public final a<Unit> f49999j;
 public b$b$b(String title,String summary,boolean ignored,String other,Object format,a<Unit> click,int mask){
  f49991b=title;f49992c=(mask&4)!=0?null:summary;f49999j=click;
 }
}''',
 'com/apple/android/music/settings2/model/b$b$e.java': '''
package com.apple.android.music.settings2.model;
import pi.l;import kotlin.Unit;
public class b$b$e {
 public final boolean f50014b;
 public final String f50015c,f50016d;
 public final l<Boolean,Unit> f50018f;
 public b$b$e(boolean state,String title,String summary,boolean enabled,l<Boolean,Unit> onChange){
  f50014b=state;f50015c=title;f50016d=summary;f50018f=onChange;
 }
}''',
 'com/apple/android/music/settings2/model/SettingsViewModel.java': '''
package com.apple.android.music.settings2.model;
import java.util.*;
public class SettingsViewModel {
 public List<Object> getPreferenceItems(boolean online,Object a,Object b,Object c,Object d,
 Object e,Object f,Object g,Object h,Object i,Object j,Object k,Object l,
 Object m,Object n,Object o,Object p,Object q,Object r,Object s,Object t,
 Object u,Object v,Object w) {
  List<Object> rows=new ArrayList<>();
  rows.add(new b$a("资料库",new ArrayList<>(),null,58));
  rows.add(new b$a("音频",new ArrayList<>(),null,58));
  rows.add(new b$a("关于",new ArrayList<>(),null,58));
  return rows;
 }
}''',
 'com/apple/android/music/settings2/fragment/SettingsFragment.java': '''
package com.apple.android.music.settings2.fragment;
import android.app.Activity;import java.util.*;import java.lang.reflect.*;
import de.robv.android.xposed.XposedBridge;
import com.apple.android.music.settings2.model.SettingsViewModel;
import z0.TestMutableState;
public class SettingsFragment {
 public final Activity activity;
 public final SettingsViewModel vm=new SettingsViewModel();
 public List<?> rendered;
 public int renderCount;
 public SettingsFragment(Activity a){activity=a;}
 public Activity getActivity(){return activity.destroyed?null:activity;}
 public void PageContent(Object composer,int flags){
  Runnable previous=TestMutableState.observer;
  TestMutableState.observer=()->{
   try{
    XposedBridge.invoke(this,SettingsFragment.class.getDeclaredMethod("PageContent",Object.class,int.class),composer,flags);
   }catch(Exception ex){throw new RuntimeException(ex);}
  };
  try{
   Method target=null;
   for(Method m:vm.getClass().getDeclaredMethods())
    if(m.getName().equals("getPreferenceItems"))target=m;
   Object[] args=new Object[target.getParameterTypes().length];
   args[0]=Boolean.TRUE;
   rendered=(List<?>)XposedBridge.invoke(vm,target,args);
   renderCount++;
  }catch(Exception ex){throw new RuntimeException(ex);}
  finally{TestMutableState.observer=previous;}
 }
}''',
 'cn/cxits/amenhancer/HostApp.java': '''
package cn.cxits.amenhancer;final class HostApp {static final String PACKAGE="com.apple.android.music";}''',
 'cn/cxits/amenhancer/HostRuntime.java': '''
package cn.cxits.amenhancer;
import android.os.Bundle;import java.util.*;
final class HostRuntime {
 static volatile boolean runtimeMismatch, runtimeMismatchPatchedHost;
 static volatile String runtimeMismatchInstalledBuild="";
 static Bundle config=new Bundle();
 static List<String> events=new ArrayList<>();
 static void log(String key,String value){events.add(key);}
 static void applyConfiguration(Bundle b){
  boolean changed=config.getBoolean("usbAutoEnabled",false)!=b.getBoolean("usbAutoEnabled",false);
  config=b;
  if(changed)AppleSettings700.onUsbPolicyChanged(b.getBoolean("usbAutoEnabled",false));
 }
}''',
 'cn/cxits/amenhancer/UiStyle.java': '''
package cn.cxits.amenhancer;import android.app.Activity;import android.widget.TextView;
final class UiStyle {
 UiStyle(Activity a){}
 int dp(int pixels){return pixels;}
 TextView text(String value,int size,boolean bold){return new TextView();}
 static boolean alive(Activity a){return a!=null&&!a.destroyed;}
 static String clean(String s,int n){return s==null?"":s.substring(0,Math.min(s.length(),n));}
}''',
 'cn/cxits/amenhancer/UiCalls.java': '''
package cn.cxits.amenhancer;
import android.os.Bundle;import android.os.Handler;import android.app.Activity;import android.app.PendingIntent;
import android.content.Context;import java.util.function.Consumer;
final class UiCalls {
 static final Handler main=new Handler();
 static String lastOp="";
 static Bundle updateReply=Bundle.EMPTY;
 static RuntimeException updateFailure;
 static int checkRequests;
 static String requestedBuild;
 static Runnable completeCheck;
 static void checkUpdates(Context context,Consumer<Bundle> done,Consumer<Throwable> failed){
  lastOp="checkUpdates";
  checkRequests++;
  completeCheck=()->{
   if(updateFailure!=null)failed.accept(updateFailure);else done.accept(updateReply);
  };
 }
 static void run(Activity a,String op,Bundle extra,Consumer<Bundle> done,Consumer<Throwable> failed) {
  lastOp=op;
  if("openUpdater".equals(op)){
   if(!"remote".equals(extra.getString("mode","")))throw new AssertionError("Only GitHub download is visible");
   requestedBuild=extra.getString("buildId","");
   Bundle reply=new Bundle();reply.putParcelable("action",new PendingIntent());done.accept(reply);
  }else done.accept(HostRuntime.config);
 }
}''',
 'cn/cxits/amenhancer/HostUiLaunch.java': '''
package cn.cxits.amenhancer;
import android.app.Activity;import android.app.PendingIntent;
final class HostUiLaunch {static int sends;static void send(Activity a,PendingIntent action){sends++;}}''',
 'cn/cxits/amenhancer/ContentLanguagePanel.java': '''
package cn.cxits.amenhancer;
import android.app.Activity;import android.os.Bundle;import java.util.function.Consumer;
final class ContentLanguagePanel {
 static int opened=0;
 static String summary(Bundle b){return "简体中文 · 跟随账号地区";}
 static Object show(Activity a,Bundle state,Consumer<Bundle> saved){opened++;return new Object();}
}''',
 'cn/cxits/amenhancer/UsbSettingsPanel.java': '''
package cn.cxits.amenhancer;
import android.app.Activity;
final class UsbSettingsPanel {static int opened;static void show(Activity a){opened++;}}''',
 'cn/cxits/amenhancer/AudioInfoPanel.java': '''
package cn.cxits.amenhancer;
import android.app.Activity;import android.os.Bundle;
final class AudioInfoPanel {static int opened;static Object show(Activity a,Bundle b){opened++;return null;}}''',
 'cn/cxits/amenhancer/OutputSettingsPanel.java': '''
package cn.cxits.amenhancer;
import android.app.Activity;
final class OutputSettingsPanel {static int opened;static void show(Activity a){opened++;}}''',
 'cn/cxits/amenhancer/LogPanel.java': '''
package cn.cxits.amenhancer;
import android.app.Activity;
final class LogPanel {static int opened;static Object show(Activity a){opened++;return null;}}''',
 'cn/cxits/amenhancer/AutomaticUsbUi.java': '''
package cn.cxits.amenhancer;
import android.app.Activity;import android.os.Bundle;import java.util.function.Consumer;
final class AutomaticUsbUi {
 static int calls;static boolean lastValue;
 static Runnable confirm;
 static void set(Activity a,boolean enabled,Bundle state,Consumer<Bundle> done,Runnable cancelled,Consumer<Throwable> failed){
  calls++;lastValue=enabled;
  confirm=()->{
   Bundle reply=new Bundle(state);
   reply.putBoolean("usbAutoEnabled",enabled);
   done.accept(reply);
  };
 }
}''',
 'cn/cxits/amenhancer/ModuleAccess.java': '''
package cn.cxits.amenhancer;import android.app.Activity;
final class ModuleAccess {static int connected;static void connect(Activity a){connected++;}}''',
 'cn/cxits/amenhancer/EnhancerUpdateChannel.java': '''
package cn.cxits.amenhancer;
final class EnhancerUpdateChannel {
 static final String TARGET_MODULE="module",TARGET_PATCHED_HOST="patched_host",
 PUBLIC_REPO="https://github.com/canxin121/am-enhancer",
 RELEASES_PAGE=PUBLIC_REPO+"/releases",
 AUTHOR="https://github.com/author",BLOG="https://blog.invalid";
}''',
 'cn/cxits/amenhancer/BuildStamp.java': '''
package cn.cxits.amenhancer;final class BuildStamp {static final String ID="0123456789abcdef";}''',
 'cn/cxits/amenhancer/Compatibility.java': '''
package cn.cxits.amenhancer;final class Compatibility {static final String VERSION="0.1.1";static final int MODULE_VERSION_CODE=4009;}''',
 'cn/cxits/amenhancer/Apple700SettingsFixtures.java': r'''
package cn.cxits.amenhancer;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import de.robv.android.xposed.XposedBridge;
import com.apple.android.music.settings2.fragment.SettingsFragment;
import com.apple.android.music.settings2.model.*;
import java.lang.reflect.*;
import java.util.*;
public final class Apple700SettingsFixtures {
 static int checks;
 static void check(boolean good,String reason){checks++;if(!good)throw new AssertionError(reason);}
 static b$b$e usb(SettingsFragment page){return (b$b$e)((b$a)page.rendered.get(2)).f49978c.get(0);}
 public static void main(String[] args)throws Exception{
  Activity app=new Activity();
  app.manager.info.versionName="7.0.1";
  AppleSettings700.install(app,Apple700SettingsFixtures.class.getClassLoader());
  check(XposedBridge.hooks.isEmpty(),"a mismatched version label and code do not receive Compose injection");
  app.manager.info.versionName=args[0];
  app.manager.info.versionCode=Long.parseLong(args[1]);
  AppleSettings700.install(app,Apple700SettingsFixtures.class.getClassLoader());
  check(XposedBridge.hooks.size()==2,"hook only PageContent and getPreferenceItems");
  SettingsFragment page=new SettingsFragment(app);
  Method compositor=SettingsFragment.class.getDeclaredMethod("PageContent",Object.class,int.class);
  XposedBridge.invoke(page,compositor,new Object(),Integer.valueOf(0));
  check(page.rendered.size()==4,"one native category appended preserving 3 Apple categories");
  check(((b$a)page.rendered.get(0)).a.equals("资料库")
     &&((b$a)page.rendered.get(1)).a.equals("音频")
     &&((b$a)page.rendered.get(3)).a.equals("关于"),
     "Apple categories keep their order, content and identity");
  Object category=page.rendered.get(2);
  check(category instanceof b$a && ((b$a)category).a.equals("AM Enhancer"),
      "the 7.0 native category has expected title");
  List<?> rows=((b$a)category).f49978c;
  String[] expected={"USB 独占","输出设备","音频信息","输出规格","语言与地区",
      "日志","检查更新","项目 GitHub","作者 GitHub","作者博客"};
  check(rows.size()==expected.length&&rows.get(0) instanceof b$b$e,
      "all direct native settings entries are present with one project link and a real Compose switch");
  for(int i=0;i<rows.size();i++){
   String value=i==0?((b$b$e)rows.get(i)).f50015c:((b$b$b)rows.get(i)).f49991b;
   check(expected[i].equals(value),"row "+i+" has exact supported label");
  }
  check(!((b$b$e)rows.get(0)).f50014b&&AutomaticUsbUi.calls==0,
      "rendering never turns USB on or changes persistent settings");
  check(((b$b$b)rows.get(4)).f49992c.contains("简体中文"),
      "language summary reflects existing persistent module configuration");
  ((b$b$b)rows.get(4)).f49999j.invoke();
  check(ContentLanguagePanel.opened==1&&UiCalls.lastOp.equals("state"),
      "language row opens real editor via provider state instead of a fake label");
  ((b$b$b)rows.get(5)).f49999j.invoke();
  check(LogPanel.opened==1,"log row opens the existing usable log panel");
  ((b$b$b)rows.get(2)).f49999j.invoke();
  check(AudioInfoPanel.opened==1,"audio diagnostics row opens existing live panel");
  ((b$b$b)rows.get(1)).f49999j.invoke();
  check(UsbSettingsPanel.opened==1,"device row uses existing device panel");
  ((b$b$b)rows.get(3)).f49999j.invoke();
  check(OutputSettingsPanel.opened==1,"output format row uses existing settings panel");
  ((b$b$b)rows.get(7)).f49999j.invoke();
  check(app.links==1&&"https://github.com/canxin121/am-enhancer".equals(app.lastLink),
      "project GitHub opens the public APK repository directly");
  b$b$b update=(b$b$b)rows.get(6);
  String build="0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
  for(String[] status:new String[][]{{"new","发现新构建"},{"current","没有可用更新"},
      {"held","公开更新暂不可用"},{"error","检查更新失败"}}){
   UiCalls.updateReply=new Bundle();
   UiCalls.updateReply.putString("status",status[0]);
   UiCalls.updateReply.putBoolean("newer","new".equals(status[0]));
   UiCalls.updateReply.putString("buildId",build);
   UiCalls.updateFailure="error".equals(status[0])?new IllegalStateException("offline"):null;
   AlertDialog.shown=null;
   int previousLinks=app.links;
   int previousChecks=UiCalls.checkRequests;
   update.f49999j.invoke();
   AlertDialog progress=AlertDialog.shown;
   check("正在检查更新".equals(progress.title)&&((ProgressBar)((LinearLayout)progress.view).children.get(0)).indeterminate,
       "check displays progress before any provider result");
   for(int repeat=0;repeat<5;repeat++)update.f49999j.invoke();
   check(UiCalls.checkRequests==previousChecks+1&&AlertDialog.shown==progress,
       "repeated taps share one check and one progress dialog");
   if("held".equals(status[0])){
    progress.dismiss();
    update.f49999j.invoke();
    check(UiCalls.checkRequests==previousChecks+1&&AlertDialog.shown!=progress,
        "closing and reopening the dialog rejoins the active check");
   }
   UiCalls.completeCheck.run();
   AlertDialog result=AlertDialog.shown;
   check(result!=null&&status[1].equals(result.title)&&app.links==previousLinks,"check shows a single result before navigation");
   if("held".equals(status[0]))check(result.message.contains("暂未提供可用构建"),"held feed reports unavailable APK");
   if("new".equals(status[0])){
    check("下载 GitHub APK".equals(result.positiveLabel)&&"查看 GitHub 发布".equals(result.neutralLabel),
        "a verified new build offers GitHub download and the public release page");
    result.pressPositive();
    check(HostUiLaunch.sends==1&&build.equals(UiCalls.requestedBuild)&&UiCalls.checkRequests==previousChecks+1,
        "download opens the verified build without starting another visible check");
   }else{
    check("查看 GitHub 发布".equals(result.positiveLabel),"other results offer the GitHub release page");
    result.pressPositive();
    check(app.links==previousLinks+1&&"https://github.com/canxin121/am-enhancer/releases".equals(app.lastLink),
        "result opens the public releases page for "+status[0]);
   }
  }
  update.f49999j.invoke();
  AlertDialog dismissed=AlertDialog.shown;
  dismissed.dismiss();
  UiCalls.completeCheck.run();
  check(AlertDialog.shown==dismissed&&!dismissed.isShowing(),"a completed check does not reopen a dismissed dialog");
  int beforeChange=page.renderCount;
  usb(page).f50018f.invoke(Boolean.TRUE);
  check(AutomaticUsbUi.calls==1&&AutomaticUsbUi.lastValue,
      "user toggle requests one verified USB change");
  check(page.renderCount==beforeChange&&!usb(page).f50014b,
      "switch waits for the broker to confirm the change");
  AutomaticUsbUi.confirm.run();
  check(page.renderCount==beforeChange+1&&usb(page).f50014b&&usb(page).f50016d.contains("已开启"),
      "broker confirmation recomposes the visible row in place");
  HostRuntime.applyConfiguration(new android.os.Bundle(HostRuntime.config));
  check(page.renderCount==beforeChange+1,"identical broker states do not refresh the page");
  usb(page).f50018f.invoke(Boolean.FALSE);
  check(AutomaticUsbUi.calls==2&&!AutomaticUsbUi.lastValue&&usb(page).f50014b,
      "the updated native switch requests off and waits for confirmation");
  AutomaticUsbUi.confirm.run();
  check(page.renderCount==beforeChange+2&&!usb(page).f50014b&&usb(page).f50016d.contains("已关闭"),
      "off confirmation restores the same row without reopening settings");
  check(page.rendered.size()==4&&((b$a)page.rendered.get(2)).f49978c.size()==expected.length,
      "Compose recompose never duplicates the injected section");
  Method getter=SettingsViewModel.class.getDeclaredMethods()[0];
  Object[] params=new Object[getter.getParameterCount()];params[0]=Boolean.TRUE;
  List<?> outside=(List<?>)XposedBridge.invoke(page.vm,getter,params);
  check(outside.size()==3,"ViewModel query outside actual PageContent stays Apple-original");
  app.destroyed=true;
  ((b$b$b)rows.get(5)).f49999j.invoke();
  check(LogPanel.opened==1,"detached callback cannot act on a closed settings Activity");
  check(HostRuntime.events.contains("HOST_SETTINGS_700_ATTACHED"),
       "one auditable native settings attachment receipt is emitted");
  System.out.println("Apple Music "+args[0]+" native Compose settings: "+checks+" assertions passed (synthetic model and lifecycle)");
 }
}'''
}
for path,source in fake.items():
 dest=src/path
 dest.parent.mkdir(parents=True,exist_ok=True)
 dest.write_text(source)
production=Path('app/src/main/java/cn/cxits/amenhancer')
subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(classes),
                str(production/'AppleSettings700.java'),str(production/'AppleMusic7Release.java'),str(production/'UpdateCheckUi.java'),
                *(str(src/name) for name in fake)],check=True)
for version, code in (('7.0.0','1614'), ('7.0.1','1622')):
 subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.Apple700SettingsFixtures',version,code],check=True)
