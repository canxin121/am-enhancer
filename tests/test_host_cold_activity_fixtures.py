#!/usr/bin/env python3
"""Exercise real lifecycle connector against bounded synthetic Android foreground events."""
from pathlib import Path
import subprocess

root=Path('build/host-cold-activity-fixtures')
src=root/'src';classes=root/'classes'
src.mkdir(parents=True,exist_ok=True);classes.mkdir(parents=True,exist_ok=True)
fixtures={
'android/os/Bundle.java': 'package android.os;public final class Bundle {}',
'android/os/SystemClock.java': 'package android.os;public final class SystemClock{public static long now=1000;public static long elapsedRealtime(){return now;}}',
'android/app/Activity.java': 'package android.app;public class Activity{public String pkg="com.apple.android.music";public boolean finishing, destroyed;public String getPackageName(){return pkg;}public boolean isFinishing(){return finishing;}public boolean isDestroyed(){return destroyed;}}',
'android/app/Application.java': '''package android.app;
import android.os.Bundle;
public final class Application{
 public int callbacks;public ActivityLifecycleCallbacks registered;
 public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks c){callbacks++;registered=c;}
 public interface ActivityLifecycleCallbacks{
 void onActivityCreated(Activity a,Bundle b);void onActivityStarted(Activity a);
 void onActivityResumed(Activity a);void onActivityPaused(Activity a);
 void onActivityStopped(Activity a);void onActivitySaveInstanceState(Activity a,Bundle b);
 void onActivityDestroyed(Activity a);
 }
}''',
'cn/cxits/amenhancer/HostApp.java': 'package cn.cxits.amenhancer;final class HostApp{static final String PACKAGE="com.apple.android.music";}',
'cn/cxits/amenhancer/HostRuntime.java': '''package cn.cxits.amenhancer;
import java.util.concurrent.atomic.AtomicBoolean;
final class HostRuntime{
 static final AtomicBoolean coldConfigApplied=new AtomicBoolean();
 static boolean coldConfigAccessMissing;
 static int refreshCalls,logs;
 static void refreshColdConfigSoon(){refreshCalls++;}
 static void log(String event,String details){logs++;}
}''',
'cn/cxits/amenhancer/ModuleAccess.java': '''package cn.cxits.amenhancer;
import android.app.Activity;
final class ModuleAccess {
 static int attempts;static Activity owner;static boolean denied;
 static void connect(Activity a){attempts++;owner=a;if(denied)throw new SecurityException("simulated policy restriction");}
}''',
'cn/cxits/amenhancer/ColdLifecycleTests.java': r'''
package cn.cxits.amenhancer;
import android.app.*;import android.os.SystemClock;
public final class ColdLifecycleTests {
 static int checks;
 static void check(boolean ok,String reason){checks++;if(!ok)throw new AssertionError(reason);}
 public static void main(String[] args){
  Application app=new Application();
  HostColdStartupConnector.install(app);
  HostColdStartupConnector.install(app);
  check(app.callbacks==1&&app.registered!=null,"register one process-scoped lifecycle callback only");
  Activity other=new Activity();other.pkg="other.app";HostRuntime.coldConfigAccessMissing=true;
  app.registered.onActivityResumed(other);
  check(ModuleAccess.attempts==0,"do not bootstrap untrusted activity");
  Activity activity=new Activity();activity.finishing=true;
  app.registered.onActivityResumed(activity);
  check(ModuleAccess.attempts==0,"do not launch from finishing activity");
  activity.finishing=false;HostRuntime.coldConfigAccessMissing=false;
  app.registered.onActivityResumed(activity);
  check(ModuleAccess.attempts==0,"no transparent bootstrap when provider configuration already loaded");
  HostRuntime.coldConfigAccessMissing=true;
  app.registered.onActivityResumed(activity);
  check(ModuleAccess.attempts==1&&ModuleAccess.owner==activity,"first foreground resume explicitly bootstraps exact installed host");
  app.registered.onActivityResumed(activity);
  check(ModuleAccess.attempts==1&&HostRuntime.refreshCalls==1,
      "returning from the transparent host grant requests off-UI config reload without a launch loop");
  SystemClock.now+=9999;app.registered.onActivityResumed(activity);
  check(ModuleAccess.attempts==1,"bounded retry spacing protects host launch lifecycle");
  SystemClock.now+=2;
  ModuleAccess.denied=true;app.registered.onActivityResumed(activity);
  check(ModuleAccess.attempts==2,"failed transient host connection retries at most once");
  SystemClock.now+=12000;app.registered.onActivityResumed(activity);
  check(ModuleAccess.attempts==2,"no endless Activity launch under a restrictive ROM");
  HostRuntime.coldConfigApplied.set(true);
  app.registered.onActivityResumed(activity);
  check(ModuleAccess.attempts==2,"a verified restored saved configuration disables all reconnect attempts");
  check(HostRuntime.logs==2,"both attempt outcomes are logged without settings or preference data");
  System.out.println("Cold Activity bootstrap: "+checks+" assertions passed; synthetic lifecycle only");
 }
}'''
}
for name,body in fixtures.items():
 p=src/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body)
production=Path('app/src/main/java/cn/cxits/amenhancer/HostColdStartupConnector.java')
subprocess.run(['javac','--release','8','-d',str(classes),str(production),*map(str,src.rglob('*.java'))],check=True)
subprocess.run(['java','-cp',str(classes),'cn.cxits.amenhancer.ColdLifecycleTests'],check=True)
