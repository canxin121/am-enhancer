package org.research.amhifi;
import android.app.*;import android.content.*;import android.os.*;import android.view.View;
/** Explicit foreground-user action only; does not grant arbitrary background-launch privileges. */
final class HostUiLaunch {
 private HostUiLaunch(){}
 static void send(Activity activity,PendingIntent action)throws Exception{
  if(activity==null||activity.isFinishing()||activity.isDestroyed()||activity.getWindow().getDecorView().getWindowVisibility()!=View.VISIBLE)throw new IllegalStateException("请回到 Apple Music 设置后重试。");
  Bundle options=null;
  if(Build.VERSION.SDK_INT>=34){ActivityOptions o=ActivityOptions.makeBasic();int mode=ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED;
   if(Build.VERSION.SDK_INT>=36)mode=ActivityOptions.class.getField("MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE").getInt(null);
   o.setPendingIntentBackgroundActivityStartMode(mode);options=o.toBundle();
  }
  activity.startIntentSenderForResult(action.getIntentSender(),19174,null,0,0,0,options);
 }
}
