package org.research.amhifi;
import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.util.TypedValue;
import android.view.*;
import android.view.accessibility.AccessibilityManager;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.Locale;

/** Small host-window HUD. No overlay permission, no drawing on other apps, no copied Apple resources. */
final class UsbVolumeHud {
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static WeakReference<Activity> current=new WeakReference<>(null);
    private static View panel;private static SeekBar slider;private static TextView percent,detail;private static Speaker speaker;
    private static boolean dragging,updating;private static long generation;
    private static final Runnable hide=UsbVolumeHud::dismiss;
    private UsbVolumeHud(){}
    static Application.ActivityLifecycleCallbacks lifecycle(){return new Application.ActivityLifecycleCallbacks(){
        public void onActivityResumed(Activity a){foreground(a);}
        public void onActivityPaused(Activity a){if(current.get()==a){dismiss();current=new WeakReference<>(null);UsbVolumeKeys.clear();}}
        public void onActivityDestroyed(Activity a){if(current.get()==a){dismiss();current=new WeakReference<>(null);}}
        public void onActivityCreated(Activity a,Bundle b){}public void onActivityStarted(Activity a){}public void onActivityStopped(Activity a){}public void onActivitySaveInstanceState(Activity a,Bundle b){}
    };}
    static Activity foregroundActivity(){return current.get();}
    static void foreground(Activity a){if(a==null||a.isFinishing()||a.isDestroyed())return;if(current.get()!=a){dismiss();current=new WeakReference<>(a);}}
    static void stateChanged(boolean changed,String origin){
        if(!UsbVolumeController.available()){dismiss();return;}
        if(changed&&("apple_activity_keys".equals(origin)||"media_session_keys".equals(origin)||"system_volume_slider".equals(origin)||"apple_hud".equals(origin)||"apple_hud_mute".equals(origin))){show();}
        if(panel!=null)refresh();
    }
    static void show(){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(UsbVolumeHud::show);return;}
        Activity a=current.get();if(!UsbVolumeController.available()||a==null||a.isFinishing()||a.isDestroyed()||!a.hasWindowFocus())return;
        if(panel==null){
            View decor=a.getWindow().getDecorView();if(!(decor instanceof FrameLayout))return;
            boolean dark=(a.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
            TypedValue value=new TypedValue();if(a.getTheme().resolveAttribute(android.R.attr.textColorPrimary,value,true)){
                try{int color=a.getResources().getColorStateList(value.resourceId,a.getTheme()).getDefaultColor();dark=(Color.red(color)+Color.green(color)+Color.blue(color))>540;}catch(Exception ignored){}
            }
            int fg=dark?Color.rgb(247,247,249):Color.rgb(30,30,33),muted=dark?Color.rgb(180,180,190):Color.rgb(110,110,118),accent=Color.rgb(250,45,80);
            LinearLayout card=new LinearLayout(a);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(a,16),dp(a,12),dp(a,16),dp(a,10));card.setClickable(true);
            GradientDrawable bg=new GradientDrawable();bg.setColor(dark?0xF22A2A2E:0xF7FFFFFF);bg.setCornerRadius(dp(a,18));bg.setStroke(dp(a,1),dark?0x334F4F56:0x1A000000);card.setBackground(bg);card.setElevation(dp(a,8));card.setContentDescription("USB 音量控制");
            LinearLayout top=new LinearLayout(a);top.setGravity(Gravity.CENTER_VERTICAL);
            speaker=new Speaker(a,fg);speaker.setContentDescription("USB 静音开关");speaker.setFocusable(true);speaker.setClickable(true);speaker.setOnClickListener(v->{UsbVolumeController.adjust(AudioManagerCompat.TOGGLE_MUTE,"apple_hud_mute");scheduleHide();});top.addView(speaker,new LinearLayout.LayoutParams(dp(a,48),dp(a,48)));
            TextView title=text(a,"USB 音量",14,fg,true);top.addView(title,new LinearLayout.LayoutParams(0,-2,1));percent=text(a,"",14,fg,true);percent.setGravity(Gravity.END);percent.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);percent.setMinWidth(dp(a,48));top.addView(percent);card.addView(top);
            slider=new SeekBar(a);slider.setMax(100);slider.setContentDescription("USB 音量，0 到 100");slider.setProgressTintList(ColorStateList.valueOf(accent));slider.setThumbTintList(ColorStateList.valueOf(accent));slider.setProgressBackgroundTintList(ColorStateList.valueOf(dark?0xFF55555D:0xFFE3E3E8));slider.setPadding(dp(a,8),0,dp(a,8),0);slider.setSplitTrack(false);
            card.addView(slider,new LinearLayout.LayoutParams(-1,dp(a,48)));detail=text(a,"",10,muted,false);detail.setGravity(Gravity.END);card.addView(detail);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar s,int level,boolean fromUser){if(fromUser&&!updating){percent.setText(level+"%");UsbVolumeController.setLevel(level,"apple_hud");}}
                public void onStartTrackingTouch(SeekBar s){dragging=true;main.removeCallbacks(hide);}
                public void onStopTrackingTouch(SeekBar s){dragging=false;UsbVolumeController.setLevel(s.getProgress(),"apple_hud");scheduleHide();}
            });
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.min(dp(a,344),a.getResources().getDisplayMetrics().widthPixels-dp(a,32)),-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            WindowInsets insets=decor.getRootWindowInsets();int topInset=insets==null?dp(a,24):insets.getInsets(WindowInsets.Type.statusBars()|WindowInsets.Type.displayCutout()).top;lp.topMargin=topInset+dp(a,10);
            ((FrameLayout)decor).addView(card,lp);panel=card;generation++;card.setAlpha(1f);
        }
        refresh();scheduleHide();
    }
    private static void refresh(){
        if(panel==null)return;int level=UsbVolumeController.level();if(!dragging){updating=true;slider.setProgress(level);updating=false;percent.setText(level+"%");}
        speaker.muted=level==0;speaker.setContentDescription(level==0?"取消 USB 静音":"USB 静音");speaker.invalidate();detail.setText(level==0?"静音 · USB 音频时钟继续":HostRuntime.appliedGain==0f?"Apple 当前音轨增益为零":String.format(Locale.ROOT,"%s%.1f dB · 数字音量",UsbVolumeScale.decibels(level)>0?"+":"",UsbVolumeScale.decibels(level)));
    }
    private static void scheduleHide(){if(dragging)return;main.removeCallbacks(hide);int timeout=2400;Activity a=current.get();if(a!=null){AccessibilityManager m=(AccessibilityManager)a.getSystemService(Context.ACCESSIBILITY_SERVICE);if(m!=null)timeout=m.getRecommendedTimeoutMillis(timeout,AccessibilityManager.FLAG_CONTENT_CONTROLS|AccessibilityManager.FLAG_CONTENT_TEXT);}main.postDelayed(hide,timeout);}
    static void dismiss(){if(Looper.myLooper()!=Looper.getMainLooper()){main.post(UsbVolumeHud::dismiss);return;}main.removeCallbacks(hide);dragging=false;if(panel!=null){panel.animate().cancel();if(panel.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)panel.getParent()).removeView(panel);}panel=null;slider=null;percent=null;detail=null;speaker=null;generation++;}
    private static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    private static TextView text(Context c,String s,int size,int color,boolean medium){TextView t=new TextView(c);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setTypeface(Typeface.create(medium?"sans-serif-medium":"sans-serif",0));t.setIncludeFontPadding(false);return t;}
    private static final class AudioManagerCompat {static final int TOGGLE_MUTE=101;}
    private static final class Speaker extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final int color;boolean muted;
        Speaker(Context c,int color){super(c);this.color=color;}
        protected void onDraw(Canvas c){float scale=Math.min(getWidth(),getHeight())/40f;c.save();c.translate((getWidth()-40*scale)/2,(getHeight()-40*scale)/2);c.scale(scale,scale);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.7f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);Path path=new Path();path.moveTo(9,16);path.lineTo(14,16);path.lineTo(20,11);path.lineTo(20,29);path.lineTo(14,24);path.lineTo(9,24);path.close();c.drawPath(path,p);if(muted){c.drawLine(25,16,32,24,p);c.drawLine(32,16,25,24,p);}else{c.drawArc(18,13,31,27,-55,110,false,p);c.drawArc(17,8,38,32,-55,110,false,p);}c.restore();}
    }
}
