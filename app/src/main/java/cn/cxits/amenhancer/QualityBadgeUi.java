package cn.cxits.amenhancer;
import android.app.*;import android.content.*;import android.os.Bundle;import android.view.*;
/** Enhances only the existing now-playing audio_badge_with_text. Other quality badges and player controls stay untouched. */
final class QualityBadgeUi {
 private static volatile int badgeId;private QualityBadgeUi(){}
 static boolean shouldIntercept(boolean autoEnabled,boolean usbRoute,boolean physicalOwner){return autoEnabled&&usbRoute&&physicalOwner;}
 private static boolean activeUsbOutput(){Bundle b=HostRuntime.config;return shouldIntercept(b!=null&&b.getBoolean("usbAutoEnabled",false),LiveRouteState.get().usb,UsbRenderCoordinator.snapshot().getInt("physicalOwners",0)>0);}

 static void initialize(Application app){badgeId=app.getResources().getIdentifier("audio_badge_with_text","id",HostApp.PACKAGE);app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks(){public void onActivityDestroyed(Activity a){HostPanel.destroy(a);}public void onActivityCreated(Activity a,Bundle b){}public void onActivityStarted(Activity a){}public void onActivityResumed(Activity a){}public void onActivityPaused(Activity a){}public void onActivityStopped(Activity a){}public void onActivitySaveInstanceState(Activity a,Bundle b){}});}
 static boolean matches(View v){if(v==null||v.getId()==View.NO_ID)return false;int id=badgeId;if(id==0)id=v.getResources().getIdentifier("audio_badge_with_text","id",HostApp.PACKAGE);return id!=0&&v.getId()==id&&HostApp.PACKAGE.equals(v.getContext().getPackageName());}
 static boolean clicked(View v){if(!matches(v)||!activeUsbOutput())return false;Activity a=UiStyle.activity(v.getContext());if(!UiStyle.alive(a))return false;try{v.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED);AudioInfoPanel.show(a,null);HostRuntime.log("QUALITY_PANEL_OPENED","entry=now_playing_badge");return true;}catch(Throwable error){HostRuntime.log("QUALITY_PANEL_FALLBACK",error.getClass().getSimpleName());return false;}}
}
