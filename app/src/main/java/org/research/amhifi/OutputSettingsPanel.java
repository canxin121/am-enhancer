package org.research.amhifi;
import android.app.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Minimal, verified output choices. Live USB handoff runs on the owner worker, never the UI thread. */
final class OutputSettingsPanel {
 static void show(Activity a){UiCalls.run(a,"state",null,state->render(a,state),error->new AlertDialog.Builder(a).setTitle("无法读取").setMessage(String.valueOf(error.getMessage())).setPositiveButton("关闭",null).show());}
 private static void render(Activity a,Bundle state){
  UiStyle s=new UiStyle(a);Bundle b=state.getBundle("outputPreferences");
  OutputPreferences saved=b==null?new OutputPreferences(0,0,200):OutputPreferences.from(b);
  int[] selection={saved.rate,saved.bits,saved.bufferMs};LinearLayout body=s.column();
  TextView rate=row(s,body,"目标采样率",rateName(saved.rate));
  TextView bits=row(s,body,"优先位深",bitsName(saved.bits));
  TextView buffer=row(s,body,"USB 缓冲",saved.bufferMs+" ms");
  rate.setTag("amhifi.output.rate");bits.setTag("amhifi.output.bits");buffer.setTag("amhifi.output.buffer");
  rate.setOnClickListener(v->{String[] names=new String[OutputPreferences.RATES.length];for(int i=0;i<names.length;i++)names[i]=rateName(OutputPreferences.RATES[i]);new AlertDialog.Builder(a).setTitle("目标采样率").setSingleChoiceItems(names,index(OutputPreferences.RATES,selection[0]),(d,i)->{selection[0]=OutputPreferences.RATES[i];rate.setText(names[i]);d.dismiss();}).setNegativeButton("取消",null).show();});
  bits.setOnClickListener(v->{String[] names=new String[OutputPreferences.BITS.length];for(int i=0;i<names.length;i++)names[i]=bitsName(OutputPreferences.BITS[i]);new AlertDialog.Builder(a).setTitle("优先位深").setSingleChoiceItems(names,index(OutputPreferences.BITS,selection[1]),(d,i)->{selection[1]=OutputPreferences.BITS[i];bits.setText(names[i]);d.dismiss();}).setNegativeButton("取消",null).show();});
  buffer.setOnClickListener(v->{String[] names={"100 ms","200 ms","500 ms","1000 ms"};new AlertDialog.Builder(a).setTitle("USB 缓冲").setSingleChoiceItems(names,index(OutputPreferences.BUFFERS,selection[2]),(d,i)->{selection[2]=OutputPreferences.BUFFERS[i];buffer.setText(names[i]);d.dismiss();}).setNegativeButton("取消",null).show();});
  final Dialog[] dialog={null};AtomicBoolean submitting=new AtomicBoolean();
  final TextView[] saveView={null};TextView save=s.action("保存",()->{
    if(!submitting.compareAndSet(false,true))return;
    if(saved.rate==selection[0]&&saved.bits==selection[1]&&saved.bufferMs==selection[2]){
      submitting.set(false);if(dialog[0]!=null)dialog[0].dismiss();Toast.makeText(a,"设置未变化",Toast.LENGTH_SHORT).show();return;
    }
    Bundle input=new Bundle();input.putInt("rate",selection[0]);input.putInt("bits",selection[1]);input.putInt("bufferMs",selection[2]);
    saveView[0].setText("正在应用…");saveView[0].setEnabled(false);
    UiCalls.run(a,"outputPreferences",input,result->{
      long revision=result.getLong("outputConfigRevision",0);
      if(!result.getBoolean("outputChangeQueued")){
        if(dialog[0]!=null)dialog[0].dismiss();Toast.makeText(a,"已保存，连接 DAC 时使用",Toast.LENGTH_SHORT).show();return;
      }
      waitUntilApplied(a,revision,SystemClock.elapsedRealtime()+10000,dialog[0],saveView[0]);
    },error->{submitting.set(false);saveView[0].setEnabled(true);saveView[0].setText("保存");new AlertDialog.Builder(a).setTitle("保存失败").setMessage(UiStyle.clean(error.getMessage(),250)).setPositiveButton("知道了",null).show();});
  });
  saveView[0]=save;save.setTag("amhifi.output.save");body.addView(save);
  dialog[0]=HostPanel.showCompact(a,"输出规格",body,null);
 }
 private static void waitUntilApplied(Activity a,long revision,long deadline,Dialog dialog,TextView button){
  if(!UiStyle.alive(a)||dialog==null||!dialog.isShowing())return;
  UiCalls.run(a,"state",null,state->{
   if(!dialog.isShowing())return;
   Bundle audio=state.getBundle("audio");
   if(audio!=null&&state.getBoolean("leased")&&!state.getBoolean("faultBlocking")&&audio.getLong("outputConfigRevision",-1)==revision){
    dialog.dismiss();Toast.makeText(a,audio.getBoolean("outputRateFallback")?"已应用，DAC 不支持目标采样率，已回退":"输出规格已应用",Toast.LENGTH_SHORT).show();return;
   }
   if(!state.getBoolean("leased")&&!"usb".equals(state.getString("mode"))&&!state.getBoolean("faultBlocking")){
    dialog.dismiss();Toast.makeText(a,"DAC 已断开，配置已保存，重新连接时应用",Toast.LENGTH_LONG).show();return;
   }
   if(state.getBoolean("faultBlocking")||SystemClock.elapsedRealtime()>deadline){
    button.setText("关闭");button.setEnabled(true);button.setOnClickListener(v->dialog.dismiss());
    Toast.makeText(a,"设置已保存，当前输出切换未确认，请查看日志",Toast.LENGTH_LONG).show();return;
   }
   UiCalls.main.postDelayed(()->waitUntilApplied(a,revision,deadline,dialog,button),200);
  },error->{if(dialog.isShowing()){button.setText("关闭");button.setEnabled(true);button.setOnClickListener(v->dialog.dismiss());Toast.makeText(a,"切换状态暂不可用，请查看日志",Toast.LENGTH_LONG).show();}});
 }
 static TextView row(UiStyle s,LinearLayout body,String label,String value){
  LinearLayout row=new LinearLayout(s.context);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(s.dp(50));
  TextView title=s.text(label,14,false);row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
  TextView selected=s.action(value,()->{});selected.setMaxLines(2);selected.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
  selected.setContentDescription(label+"，当前"+value+"，点击选择");row.addView(selected,new LinearLayout.LayoutParams(-2,-2));
  body.addView(row);body.addView(s.divider());return selected;
 }
 private static String rateName(int rate){return rate==0?"自动 · 原采样率":AudioInfoModel.format(24,rate).replace("24 位 · ","");}
 private static String bitsName(int bits){return bits==0?"自动":bits+" 位优先";}
 private static int index(int[] values,int value){for(int i=0;i<values.length;i++)if(values[i]==value)return i;return 0;}
 private OutputSettingsPanel(){}
}
