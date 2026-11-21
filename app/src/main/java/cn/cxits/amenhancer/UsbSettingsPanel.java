package cn.cxits.amenhancer;
import android.app.*;import android.os.*;import android.view.*;import android.widget.*;
/** Output device actions inside Apple Music. */
final class UsbSettingsPanel {
 static void show(Activity a){UiCalls.run(a,"state",null,b->render(a,b),e->new AlertDialog.Builder(a).setTitle("模块未连接").setMessage("请在 Apple Music 设置中连接模块。").setPositiveButton("关闭",null).show());}
 private static void render(Activity a,Bundle initial){
  UiStyle s=new UiStyle(a);
  LinearLayout body=s.column();
  TextView note=s.text("连接 DAC 自动切换，拔出暂停并恢复原输出",12,false);note.setTextColor(s.secondary);note.setPadding(0,0,0,s.dp(12));body.addView(note);body.addView(s.divider());
  String autoState=initial.getString("autoUsbState","");if(initial.getBoolean("usbAutoEnabled")&&(initial.getBoolean("faultBlocking")||autoState.equals("permission_denied")||autoState.equals("retry_required"))){TextView retry=s.action("重新连接 DAC",()->UiCalls.run(a,"retryUsb",null,b->{HostPanel.destroy(a);render(a,b);},e->Toast.makeText(a,"连接未完成，请查看日志",Toast.LENGTH_SHORT).show()));retry.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);body.addView(retry,new LinearLayout.LayoutParams(-1,s.dp(44)));body.addView(s.divider());}
  TextView output=s.action("输出规格",()->OutputSettingsPanel.show(a));output.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);body.addView(output,new LinearLayout.LayoutParams(-1,s.dp(48)));body.addView(s.divider());
  TextView logs=s.action("日志",()->LogPanel.show(a));logs.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);body.addView(logs,new LinearLayout.LayoutParams(-1,s.dp(48)));
  HostPanel.showCompact(a,"AM Enhancer",body,null);
 }
 private UsbSettingsPanel(){}
}
