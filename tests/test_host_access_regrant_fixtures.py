#!/usr/bin/env python3
"""Checks cold-start host access after module APK replacement (synthetic Android)."""
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

root=Path('build/host-access-regrant-fixtures')
src=root/'src';classes=root/'classes'
src.mkdir(parents=True,exist_ok=True);classes.mkdir(parents=True,exist_ok=True)
fixtures={
 'android/content/BroadcastReceiver.java': 'package android.content;public abstract class BroadcastReceiver{public static int senderUid=-1;public int getSentFromUid(){return senderUid;}public abstract void onReceive(Context c,Intent i);}',
 'android/content/Intent.java': 'package android.content;public final class Intent{public static final String ACTION_MY_PACKAGE_REPLACED="android.intent.action.MY_PACKAGE_REPLACED";public static final int FLAG_GRANT_READ_URI_PERMISSION=1,FLAG_GRANT_PERSISTABLE_URI_PERMISSION=64;final String action;public Intent(String s){action=s;}public String getAction(){return action;}}',
 'android/content/Context.java': 'package android.content;import android.content.pm.PackageManager;import android.net.Uri;public abstract class Context{public abstract String getPackageName();public abstract PackageManager getPackageManager();public abstract void grantUriPermission(String p,Uri u,int f);}',
 'android/content/pm/PackageManager.java': 'package android.content.pm;public abstract class PackageManager{public static class NameNotFoundException extends Exception{}public abstract int getPackageUid(String s,int f)throws NameNotFoundException;}',
 'android/net/Uri.java': 'package android.net;public final class Uri{public final String text;private Uri(String s){text=s;}public static Uri parse(String s){return new Uri(s);}public boolean equals(Object v){return v instanceof Uri&&text.equals(((Uri)v).text);}public int hashCode(){return text.hashCode();}}',
 'android/util/Log.java': 'package android.util;public final class Log{public static int i(String t,String m){return 0;}public static int w(String t,String m){return 0;}}',
 'android/os/Build.java': 'package android.os;public final class Build{public static final class VERSION{public static int SDK_INT=37;}}',
 'cn/cxits/amenhancer/HostApp.java': 'package cn.cxits.amenhancer;import android.content.*;final class HostApp{static final String PACKAGE="com.apple.android.music";static boolean ownsCallingUid(Context c,int uid){try{return c.getPackageManager().getPackageUid(PACKAGE,0)==uid;}catch(Exception e){return false;}}}',
 'cn/cxits/amenhancer/ConfigProvider.java': 'package cn.cxits.amenhancer;import android.net.Uri;final class ConfigProvider{static final Uri URI=Uri.parse("content://cn.cxits.amenhancer.config/control");}',
 'cn/cxits/amenhancer/ModuleAccess.java': 'package cn.cxits.amenhancer;final class ModuleAccess{static final String MODULE="cn.cxits.amenhancer",COLD_ACCESS_ACTION="cn.cxits.amenhancer.RESTORE_HOST_ACCESS";}',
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
  // New cold-start path: only platform-verified Apple broadcaster may
  // request the same exact fixed URI; a shell or unrelated app is denied.
  HostAccessRecoveryReceiver cold=new HostAccessRecoveryReceiver();Ctx boot=new Ctx();
  Intent coldIntent=new Intent(ModuleAccess.COLD_ACCESS_ACTION);
  BroadcastReceiver.senderUid=1000;
  cold.onReceive(boot,coldIntent);
  check(boot.grants==0,"untrusted sender cannot trigger a cold-start grant on Android 14+");
  BroadcastReceiver.senderUid=boot.pm.uid;
  cold.onReceive(boot,new Intent("unrelated"));
  check(boot.grants==0,"a wrong broadcast action never grants read access");
  boot.self="evil.app";cold.onReceive(boot,coldIntent);
  check(boot.grants==0,"the receiver only executes in the authentic module process");
  boot.self=ModuleAccess.MODULE;boot.pm.installed=false;cold.onReceive(boot,coldIntent);
  check(boot.grants==0,"Apple not installed cannot trigger a grant");
  boot.pm.installed=true;boot.deny=true;cold.onReceive(boot,coldIntent);
  check(boot.grants==0,"platform read grant denial cannot be bypassed");
  boot.deny=false;boot.denyPersist=true;cold.onReceive(boot,coldIntent);
  check(boot.grants==1&&boot.flags==Intent.FLAG_GRANT_READ_URI_PERMISSION,
    "cold recovery falls back to exact temporary read on persistable-denying ROM");
  check(boot.target.equals(HostApp.PACKAGE)&&ConfigProvider.URI.equals(boot.uri),
    "cold recovery always grants only the fixed Apple host and exact module URI");
  boot.denyPersist=false;cold.onReceive(boot,coldIntent);
  check(boot.grants==2&&boot.flags==(Intent.FLAG_GRANT_READ_URI_PERMISSION
    |Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),
    "verified Apple cold request offers persistent read without write or USB access");
  check(boot.runtimeHello().equals("zh-Hans"),
    "existing saved preferences are readable by cold host without opening any settings Activity");
  BroadcastReceiver.senderUid=1000;cold.onReceive(boot,coldIntent);
  check(boot.grants==2,"faked user request cannot regrant on Android 14+");
  System.out.println("Module update and cold host access restoration: "+checks+" assertions passed; synthetic platform grants only");
 }
}'''
}
for name,body in fixtures.items():
 p=src/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body)
manifest=ET.parse('app/src/main/AndroidManifest.xml').getroot()
ns='{http://schemas.android.com/apk/res/android}'
receivers=[r for r in manifest.iter('receiver') if r.get(ns+'name')=='.HostAccessPackageUpdatedReceiver']
assert len(receivers)==1,'Manifest must register exactly one replacement access recovery receiver'
assert receivers[0].get(ns+'exported')=='false','Update receiver must not be exported'
assert any(x.get(ns+'name')=='android.intent.action.MY_PACKAGE_REPLACED' for x in receivers[0].iter('action'))
cold=[r for r in manifest.iter('receiver') if r.get(ns+'name')=='.HostAccessRecoveryReceiver']
assert len(cold)==1 and cold[0].get(ns+'exported')=='true','Explicit host recovery receiver requires narrowly scoped export'
assert any(x.get(ns+'name')=='cn.cxits.amenhancer.RESTORE_HOST_ACCESS' for x in cold[0].iter('action'))
production=[Path('app/src/main/java/cn/cxits/amenhancer/HostAccessPackageUpdatedReceiver.java'),
            Path('app/src/main/java/cn/cxits/amenhancer/HostAccessRecoveryReceiver.java')]
subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(classes),*map(str,production),*map(str,src.rglob('*.java'))],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.HostAccessPackageUpdatedReceiverTests'],check=True)
