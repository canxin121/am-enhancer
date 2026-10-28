package cn.cxits.amenhancer;
import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.*;

/** Small in-host bottom panel. Activity destruction closes it; no overlay/window permission. */
final class HostPanel {
 private static final Map<Activity,WeakReference<Dialog>> panels=new WeakHashMap<>();
 static Dialog show(Activity activity,String title,View content,String actionLabel,Runnable action,boolean tall,Runnable dismissed){
  if(!UiStyle.alive(activity))throw new IllegalStateException("页面已关闭");UiStyle s=new UiStyle(activity);Dialog d=new Dialog(activity);d.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout root=s.column();root.setPadding(s.dp(20),s.dp(9),s.dp(20),s.dp(18));root.setBackground(s.shape(s.background,24));
  View handle=new View(activity);handle.setBackground(s.shape(s.line,2));LinearLayout.LayoutParams handleLp=new LinearLayout.LayoutParams(s.dp(34),s.dp(4));handleLp.gravity=Gravity.CENTER_HORIZONTAL;handleLp.bottomMargin=s.dp(10);root.addView(handle,handleLp);
  LinearLayout header=new LinearLayout(activity);header.setGravity(Gravity.CENTER_VERTICAL);TextView heading=s.text(title,22,true);heading.setAccessibilityHeading(true);header.addView(heading,new LinearLayout.LayoutParams(0,s.dp(48),1));
  if(actionLabel!=null){TextView command=s.action(actionLabel,action);command.setTag("amhifi.panel.action");header.addView(command);}
  TextView close=s.action("关闭",d::dismiss);close.setTextColor(s.secondary);close.setContentDescription("关闭"+title);header.addView(close);root.addView(header);
  LinearLayout.LayoutParams body=new LinearLayout.LayoutParams(-1,tall?0:-2,tall?1:0);body.topMargin=s.dp(10);root.addView(content,body);
  d.setContentView(root);d.setCanceledOnTouchOutside(true);
  d.setOnDismissListener(x->{synchronized(panels){WeakReference<Dialog> found=panels.get(activity);if(found!=null&&found.get()==d)panels.remove(activity);}if(dismissed!=null)dismissed.run();});
  synchronized(panels){WeakReference<Dialog> old=panels.remove(activity);if(old!=null&&old.get()!=null)old.get().dismiss();panels.put(activity,new WeakReference<>(d));}
  d.show();Window w=d.getWindow();if(w!=null){w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);WindowManager.LayoutParams p=w.getAttributes();p.gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;p.dimAmount=.32f;p.width=Math.min(activity.getResources().getDisplayMetrics().widthPixels-s.dp(24),s.dp(560));p.height=tall?Math.round(activity.getResources().getDisplayMetrics().heightPixels*.83f):-2;p.y=s.dp(8);w.setAttributes(p);w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);w.setNavigationBarColor(s.background);root.post(()->{if(!d.isShowing())return;int max=Math.round(activity.getResources().getDisplayMetrics().heightPixels*.88f);if(root.getHeight()>max){LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)content.getLayoutParams();lp.height=0;lp.weight=1;content.setLayoutParams(lp);w.setLayout(p.width,max);}});}
  return d;
 }
 /** Content-sized audio popup. The existing full-height log panel is intentionally unchanged. */
 static Dialog showCompact(Activity activity,String title,View content,Runnable dismissed){
  if(!UiStyle.alive(activity))throw new IllegalStateException("页面已关闭");
  UiStyle style=new UiStyle(activity);Dialog dialog=new Dialog(activity);
  dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout root=style.column();root.setTag("amhifi.audio.compact");
  root.setMinimumHeight(0);root.setPadding(style.dp(20),style.dp(10),style.dp(20),style.dp(14));
  root.setBackground(style.shape(style.background,20));
  LinearLayout header=new LinearLayout(activity);header.setGravity(Gravity.CENTER_VERTICAL);
  TextView heading=style.text(title,18,true);heading.setAccessibilityHeading(true);
  header.addView(heading,new LinearLayout.LayoutParams(0,style.dp(44),1));
  if("音频信息".equals(title)){TextView settings=style.action("设置",()->{dialog.dismiss();if(!NativeSettingsNavigation.open(activity))android.widget.Toast.makeText(activity,"无法打开 Apple Music 设置",android.widget.Toast.LENGTH_SHORT).show();});settings.setTag("amhifi.audio.settings");settings.setTextSize(14);header.addView(settings);}
  TextView close=style.action("关闭",dialog::dismiss);close.setTextSize(14);
  close.setTextColor(style.secondary);close.setContentDescription("关闭"+title);
  close.setTag("amhifi.audio.close");header.addView(close);
  root.addView(header,new LinearLayout.LayoutParams(-1,-2));
  LinearLayout.LayoutParams body=new LinearLayout.LayoutParams(-1,-2);body.topMargin=style.dp(2);
  root.addView(content,body);
  dialog.setContentView(root,new ViewGroup.LayoutParams(-1,-2));
  dialog.setCanceledOnTouchOutside(true);
  dialog.setOnDismissListener(x->{synchronized(panels){WeakReference<Dialog> found=panels.get(activity);if(found!=null&&found.get()==dialog)panels.remove(activity);}if(dismissed!=null)dismissed.run();});
  synchronized(panels){WeakReference<Dialog> old=panels.remove(activity);if(old!=null&&old.get()!=null)old.get().dismiss();panels.put(activity,new WeakReference<>(dialog));}
  dialog.show();Window window=dialog.getWindow();
  if(window!=null){
   window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
   window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
   WindowManager.LayoutParams params=window.getAttributes();
   params.gravity=Gravity.CENTER;params.dimAmount=.28f;
   params.width=Math.min(activity.getResources().getDisplayMetrics().widthPixels-style.dp(40),style.dp(380));
   params.height=WindowManager.LayoutParams.WRAP_CONTENT;
   window.setAttributes(params);window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
  }
  return dialog;
 }
 static Dialog current(Activity a){synchronized(panels){WeakReference<Dialog> value=panels.get(a);return value==null?null:value.get();}}
 static void destroy(Activity a){Dialog d=current(a);if(d!=null)d.dismiss();}
 private HostPanel(){}
}
