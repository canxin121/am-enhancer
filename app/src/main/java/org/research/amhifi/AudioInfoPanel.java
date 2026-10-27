package org.research.amhifi;
import android.app.*;
import android.os.*;
import android.view.*;
import android.widget.*;

/** The same compact source -> processing -> output panel from the player badge and native settings. */
final class AudioInfoPanel {
 private final Activity activity;private final UiStyle style;private final TextView mode,source,processing,output,device,footnote;private Dialog dialog;private boolean disposed,loading;private final Runnable refresh=this::load;
 private AudioInfoPanel(Activity a){activity=a;style=new UiStyle(a);mode=style.text("正在读取…",12,true);source=style.text("—",20,true);processing=style.text("—",14,false);output=style.text("—",20,true);device=style.text("",14,false);footnote=style.text("",11,false);}
 static Dialog show(Activity a,Bundle initial){AudioInfoPanel p=new AudioInfoPanel(a);return p.open(initial);}
 private Dialog open(Bundle initial){LinearLayout body=style.column();mode.setTextColor(style.accent);mode.setPadding(style.dp(10),style.dp(6),style.dp(10),style.dp(6));mode.setBackground(style.shape((style.accent&0xffffff)|(style.dark?0x28000000:0x14000000),8));LinearLayout.LayoutParams chip=new LinearLayout.LayoutParams(-2,-2);chip.bottomMargin=style.dp(16);body.addView(mode,chip);
  LinearLayout card=style.column();card.setBackground(style.shape(style.card,16));card.setPadding(style.dp(18),style.dp(16),style.dp(18),style.dp(16));stage(card,"音源 · 解码 PCM",source);separator(card);stage(card,"处理",processing);separator(card);stage(card,"输出",output);device.setTextColor(style.secondary);device.setMaxLines(2);device.setEllipsize(android.text.TextUtils.TruncateAt.END);LinearLayout.LayoutParams dev=new LinearLayout.LayoutParams(-1,-2);dev.topMargin=style.dp(6);card.addView(device,dev);body.addView(card);
  LinearLayout footer=new LinearLayout(activity);footer.setGravity(Gravity.CENTER_VERTICAL);footnote.setTextColor(style.secondary);footnote.setMaxLines(2);footer.addView(footnote,new LinearLayout.LayoutParams(0,-2,1));footer.addView(style.action("音量",()->{if(UsbVolumeController.available()){if(dialog!=null)dialog.dismiss();UsbVolumeHud.foreground(activity);UsbVolumeController.show();}else Toast.makeText(activity,"USB 播放时可调节",Toast.LENGTH_SHORT).show();}));footer.addView(style.action("日志",()->{if(dialog!=null)dialog.dismiss();LogPanel.show(activity);}));LinearLayout.LayoutParams foot=new LinearLayout.LayoutParams(-1,style.dp(48));foot.topMargin=style.dp(4);body.addView(footer,foot);
  ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(false);scroll.addView(body);scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);dialog=HostPanel.show(activity,"音频信息",scroll,null,null,false,()->{disposed=true;UiCalls.main.removeCallbacks(refresh);});
  if(initial!=null&&!initial.isEmpty())render(initial);UiCalls.main.post(refresh);return dialog;
 }
 private void stage(LinearLayout parent,String label,TextView value){TextView title=style.text(label,12,false);title.setTextColor(style.secondary);parent.addView(title,new LinearLayout.LayoutParams(-1,-2));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=style.dp(7);parent.addView(value,lp);}
 private void separator(LinearLayout p){View line=style.divider();LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,style.dp(1));lp.topMargin=style.dp(17);lp.bottomMargin=style.dp(17);p.addView(line,lp);}
 void render(Bundle b){AudioInfoModel m=new AudioInfoModel(b);mode.setText(m.mode);source.setText(m.source);processing.setText(m.processing);output.setText(m.output);device.setText(m.device);device.setVisibility(m.device.isEmpty()?View.GONE:View.VISIBLE);footnote.setText(m.footnote);}
 private void load(){if(disposed||loading||!UiStyle.alive(activity))return;if(dialog!=null&&!dialog.getWindow().getDecorView().hasWindowFocus()){UiCalls.main.postDelayed(refresh,1500);return;}loading=true;UiCalls.run(activity,"state",null,b->{loading=false;if(disposed)return;render(b);UiCalls.main.postDelayed(refresh,1200);},e->{loading=false;if(disposed)return;mode.setText("暂不可用");source.setText("请先连接模块服务");processing.setText("在 Apple Music 设置中重试");output.setText("—");UiCalls.main.postDelayed(refresh,3000);});}
}
