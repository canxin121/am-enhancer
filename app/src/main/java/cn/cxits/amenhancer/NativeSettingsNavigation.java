package cn.cxits.amenhancer;
import android.app.Activity;
import android.view.MenuItem;
import android.widget.PopupMenu;
import android.view.View;
/** Dispatch Apple's own settings action through its real BaseActivity menu path; no substitute settings dialog. */
final class NativeSettingsNavigation {
 private NativeSettingsNavigation(){}
 static boolean open(Activity activity){
  if(!UiStyle.alive(activity)||!HostApp.PACKAGE.equals(activity.getPackageName()))return false;
  final int settingsId=activity.getResources().getIdentifier("settings","id",HostApp.PACKAGE);
  if(settingsId==0)return false;
  try{
   View anchor=activity.getWindow().getDecorView();
   PopupMenu menu=new PopupMenu(activity,anchor);
   MenuItem item=menu.getMenu().add(0,settingsId,0,"设置");
   // BaseActivity.onOptionsItemSelected dispatches NavigationIntentFragmentRequestCode.SETTINGS,
   // and returns its superclass result, which can be false even after dispatch.
   activity.onOptionsItemSelected(item);
   HostRuntime.log("NATIVE_SETTINGS_OPENED","Apple BaseActivity menu settings id dispatched");
   return true;
  }catch(Throwable error){HostRuntime.log("NATIVE_SETTINGS_OPEN_FAILED",error.getClass().getSimpleName()+": "+error.getMessage());return false;}
 }
}
