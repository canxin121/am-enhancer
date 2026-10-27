package org.research.amhifi;
import android.app.*;import android.os.*;import java.util.function.*;
/** One-time opt-in is device-independent. System USB consent still occurs when an actual DAC appears. */
final class AutomaticUsbUi {
 static void set(Activity a,boolean enabled,Bundle state,Consumer<Bundle> done,Runnable cancelled,Consumer<Throwable> failed){
  Runnable apply=()->{Bundle input=new Bundle();input.putBoolean("enabled",enabled);input.putBoolean("safetyConfirmed",true);UiCalls.run(a,"automaticUsb",input,done,failed);};
  if(enabled&&!state.getBoolean("autoSafetyApproved",false)){
   AlertDialog d=new AlertDialog.Builder(a).setTitle("自动连接 USB DAC").setMessage("连接后自动切换。首次使用请调低 DAC 的硬件音量；拔出时暂停播放。").setNegativeButton("取消",(x,w)->cancelled.run()).setPositiveButton("开启",(x,w)->apply.run()).create();d.setOnCancelListener(x->cancelled.run());d.show();
  }else apply.run();
 }
 private AutomaticUsbUi(){}
}
