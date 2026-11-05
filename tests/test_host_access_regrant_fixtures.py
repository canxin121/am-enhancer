#!/usr/bin/env python3
"""Checks cold-start host access after module APK replacement (synthetic Android)."""
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

root=Path('build/host-access-regrant-fixtures')
src=root/'src';classes=root/'classes'
src.mkdir(parents=True,exist_ok=True);classes.mkdir(parents=True,exist_ok=True)
fixtures={
 'android/content/BroadcastReceiver.java': 'package android.content;public abstract class BroadcastReceiver{public abstract void onReceive(Context c,Intent i);}',
 'android/content/Intent.java': 'package android.content;public final class Intent{public static final String ACTION_MY_PACKAGE_REPLACED="android.intent.action.MY_PACKAGE_REPLACED";public static final int FLAG_GRANT_READ_URI_PERMISSION=1,FLAG_GRANT_PERSISTABLE_URI_PERMISSION=64;final String action;public Intent(String s){action=s;}public String getAction(){return action;}}',
 'android/content/Context.java': 'package android.content;import android.content.pm.PackageManager;import android.net.Uri;public abstract class Context{public abstract String getPackageName();public abstract PackageManager getPackageManager();public abstract void grantUriPermission(String p,Uri u,int f);}',
 'android/content/pm/PackageManager.java': 'package android.content.pm;public abstract class PackageManager{public static class NameNotFoundException extends Exception{}public abstract int getPackageUid(String s,int f)throws NameNotFoundException;}',
 'android/net/Uri.java': 'package android.net;public final class Uri{public final String text;private Uri(String s){text=s;}public static Uri parse(String s){return new Uri(s);}public boolean equals(Object v){return v instanceof Uri&&text.equals(((Uri)v).text);}public int hashCode(){return text.hashCode();}}',
 'android/util/Log.java': 'package android.util;public final class Log{public static int i(String t,String m){return 0;}public static int w(String t,String m){return 0;}}',
 'cn/cxits/amenhancer/HostApp.java': 'package cn.cxits.amenhancer;import android.content.*;final class HostApp{static final String PACKAGE="com.apple.android.music";static boolean ownsCallingUid(Context c,int uid){try{return c.getPackageManager().getPackageUid(PACKAGE,0)==uid;}catch(Exception e){return false;}}}',
 'cn/cxits/amenhancer/ConfigProvider.java': 'package cn.cxits.amenhancer;import android.net.Uri;final class ConfigProvider{static final Uri URI=Uri.parse("content://cn.cxits.amenhancer.config/control");}',
 'cn/cxits/amenhancer/ModuleAccess.java': 'package cn.cxits.amenhancer;final class ModuleAccess{static final String MODULE="cn.cxits.amenhancer";}',
 'cn/cxits/amenhancer/HostAccessPackageUpdatedReceiverTests.java': r'''
package cn.cxits.amenhancer;
import android.content.*;import android.content.pm.PackageManager;import android.net.Uri;
public final class HostAccessPackageUpdatedReceiverTests {
 static int checks;
 static void check(boolean pass,String reason){checks++;if(!pass)throw new AssertionError(reason);}
 static final class Pm extends PackageManager {
  int uid=43123;boolean installed=true;
  public int getPackageUid(String packageName,int flags)throws NameNotFoundException{
   if(!installed||!HostApp.PACKAGE.equals(packageName))throw new NameNotFoundException();return uid;
  }
 }
 static final class Ctx extends Context {
  String self=ModuleAccess.MODULE;final Pm pm=new Pm();int grants;boolean deny,denyPersist,visible;
  String target="";Uri uri;int flags;String savedLanguage="zh-Hans";
  public String getPackageName(){return self;}
  public PackageManager getPackageManager(){return pm;}
  public void grantUriPermission(String who,Uri value,int mode){
   if(deny||denyPersist&&(mode&Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)!=0)
      throw new SecurityException("synthetic ROM policy");
   grants++;target=who;uri=value;flags=mode;visible=true;
  }
  String runtimeHello(){if(!visible)throw new IllegalArgumentException("Unknown authority cn.cxits.amenhancer.config");return savedLanguage;}
 }
 public static void main(String[] args){
  HostAccessPackageUpdatedReceiver receiver=new HostAccessPackageUpdatedReceiver();Ctx ctx=new Ctx();
  boolean missingBefore=false;try{ctx.runtimeHello();}catch(IllegalArgumentException absent){missingBefore=true;}
  check(missingBefore,"cold host cannot discover module provider before exact grant");
  receiver.onReceive(ctx,null);receiver.onReceive(ctx,new Intent("unrelated"));
  check(ctx.grants==0&&!ctx.visible,"missing and unrelated intents cannot grant URI access");
  ctx.self="evil.client";receiver.onReceive(ctx,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
  check(ctx.grants==0,"spoofed module context must not grant access");
  ctx.self=ModuleAccess.MODULE;ctx.pm.installed=false;
  receiver.onReceive(ctx,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
  check(ctx.grants==0&&!ctx.visible,"absent Apple Music cannot cause a broad grant");
  ctx.pm.installed=true;ctx.deny=true;
  receiver.onReceive(ctx,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
  check(ctx.grants==0&&!ctx.visible,"platform grant denial is not bypassed");
  ctx.deny=false;ctx.denyPersist=true;
  receiver.onReceive(ctx,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
  check(ctx.grants==1&&ctx.visible&&ctx.flags==Intent.FLAG_GRANT_READ_URI_PERMISSION,
      "a ROM rejecting persistability can still restore the exact temporary read grant");
  ctx.visible=false;ctx.grants=0;ctx.denyPersist=false;
  receiver.onReceive(ctx,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
  check(ctx.grants==1&&ctx.visible,"module replacement restores provider visibility to the Apple host");
  check(ctx.target.equals(HostApp.PACKAGE)&&ConfigProvider.URI.equals(ctx.uri),"only exact Apple package and control URI are granted");
  check(ctx.flags==(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),
      "read-only persistent eligibility, never write or broad URI permission");
  check(ctx.runtimeHello().equals("zh-Hans"),"saved language becomes readable at cold startup without settings interaction");
  receiver.onReceive(ctx,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
  check(ctx.grants==2&&ctx.runtimeHello().equals("zh-Hans"),"repeated update preserves persisted config state");
  System.out.println("Module update host access restoration: "+checks+" assertions passed; synthetic platform grants only");
 }
}'''
}
for name,body in fixtures.items():
 p=src/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body)
manifest=ET.parse('app/src/main/AndroidManifest.xml').getroot()
ns='{http://schemas.android.com/apk/res/android}'
receivers=[r for r in manifest.iter('receiver') if r.get(ns+'name')=='.HostAccessPackageUpdatedReceiver']
assert len(receivers)==1,'Manifest must register exactly one replacement access recovery receiver'
assert receivers[0].get(ns+'exported')=='false','Receiver must not be exported'
assert any(x.get(ns+'name')=='android.intent.action.MY_PACKAGE_REPLACED' for x in receivers[0].iter('action'))
production=Path('app/src/main/java/cn/cxits/amenhancer/HostAccessPackageUpdatedReceiver.java')
subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(classes),str(production),*map(str,src.rglob('*.java'))],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.HostAccessPackageUpdatedReceiverTests'],check=True)
