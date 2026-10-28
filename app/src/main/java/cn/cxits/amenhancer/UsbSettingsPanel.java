package cn.cxits.amenhancer;
import android.app.*;import android.os.*;import android.view.*;import android.widget.*;
/** Small settings entry inside Apple Music; shares the same broker policy as native preferences. */
final class UsbSettingsPanel {
 static void show(Activity a){UiCalls.run(a,"state",null,b->render(a,b),e->new AlertDialog.Builder(a).setTitle("模块未连接").setMessage("请在 Apple Music 设置中连接模块。").setPositiveButton("关闭",null).show());}
 private static void render(Activity a,Bundle initial){UiStyle s=new UiStyle(a);LinearLayout body=s.column();Bundle[] state={initial};boolean[] updating={false};Switch toggle=new Switch(a);toggle.setText("USB 独占");toggle.setTextSize(15);toggle.setTextColor(s.text);toggle.setMinHeight(s.dp(48));toggle.setChecked(initial.getBoolean("usbAutoEnabled"));toggle.setTag("amhifi.auto.switch");body.addView(toggle,new LinearLayout.LayoutParams(-1,-2));
  TextView note=s.text("连接 DAC 自动切换，拔出暂停并恢复原输出",12,false);note.setTextColor(s.secondary);note.setPadding(0,0,0,s.dp(12));body.addView(note);body.addView(s.divider());
  toggle.setOnCheckedChangeListener((button,on)->{if(updating[0])return;updating[0]=true;toggle.setChecked(!on);toggle.setEnabled(false);AutomaticUsbUi.set(a,on,state[0],b->{state[0]=b;toggle.setChecked(b.getBoolean("usbAutoEnabled"));toggle.setEnabled(true);updating[0]=false;},()->{toggle.setEnabled(true);updating[0]=false;},e->{toggle.setEnabled(true);updating[0]=false;Toast.makeText(a,"操作未完成",Toast.LENGTH_SHORT).show();});});
  String autoState=initial.getString("autoUsbState","");if(initial.getBoolean("usbAutoEnabled")&&(initial.getBoolean("faultBlocking")||autoState.equals("permission_denied")||autoState.equals("retry_required"))){TextView retry=s.action("重新连接 DAC",()->UiCalls.run(a,"retryUsb",null,b->{HostPanel.destroy(a);render(a,b);},e->Toast.makeText(a,"连接未完成，请查看日志",Toast.LENGTH_SHORT).show()));retry.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);body.addView(retry,new LinearLayout.LayoutParams(-1,s.dp(44)));body.addView(s.divider());}
  TextView output=s.action("输出规格",()->OutputSettingsPanel.show(a));output.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);body.addView(output,new LinearLayout.LayoutParams(-1,s.dp(48)));body.addView(s.divider());
  TextView logs=s.action("日志",()->LogPanel.show(a));logs.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);body.addView(logs,new LinearLayout.LayoutParams(-1,s.dp(48)));
  HostPanel.showCompact(a,"AM Enhancer",body,null);
 }
 private UsbSettingsPanel(){}
}
