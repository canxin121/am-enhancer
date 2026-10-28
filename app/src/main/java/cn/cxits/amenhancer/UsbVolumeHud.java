package cn.cxits.amenhancer;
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
            LinearLayout card=new LinearLayout(a);card.setOrientation(LinearLayout.HORIZONTAL);card.setGravity(Gravity.CENTER_VERTICAL);card.setPadding(dp(a,10),dp(a,3),dp(a,14),dp(a,3));card.setClickable(true);card.setTag("amhifi.volume.hud");
            GradientDrawable bg=new GradientDrawable();bg.setColor(dark?0xF22A2A2E:0xF7FFFFFF);bg.setCornerRadius(dp(a,18));card.setBackground(bg);card.setElevation(dp(a,8));card.setContentDescription("USB 音量控制");
            speaker=new Speaker(a,fg);speaker.setTag("amhifi.volume.icon");speaker.setContentDescription("USB 静音开关");speaker.setFocusable(true);speaker.setClickable(true);speaker.setOnClickListener(v->{UsbVolumeController.adjust(AudioManagerCompat.TOGGLE_MUTE,"apple_hud_mute");scheduleHide();});
            LinearLayout.LayoutParams iconLp=new LinearLayout.LayoutParams(dp(a,48),dp(a,48));iconLp.rightMargin=dp(a,8);card.addView(speaker,iconLp);
            slider=new SeekBar(a);slider.setTag("amhifi.volume.slider");slider.setMax(100);slider.setContentDescription("USB 音量，0 到 100");slider.setProgressTintList(ColorStateList.valueOf(accent));slider.setThumbTintList(ColorStateList.valueOf(accent));slider.setProgressBackgroundTintList(ColorStateList.valueOf(dark?0xFF55555D:0xFFE3E3E8));slider.setPadding(dp(a,4),0,dp(a,4),0);slider.setSplitTrack(false);
            card.addView(slider,new LinearLayout.LayoutParams(0,dp(a,48),1));
            percent=text(a,"",14,fg,true);percent.setTag("amhifi.volume.percent");percent.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);percent.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);percent.setMinWidth(dp(a,42));LinearLayout.LayoutParams percentLp=new LinearLayout.LayoutParams(-2,dp(a,48));percentLp.leftMargin=dp(a,12);card.addView(percent,percentLp);
            detail=null;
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
        speaker.level=level;speaker.setContentDescription(level==0?"取消 USB 静音":"USB 静音");speaker.invalidate();
        panel.setContentDescription("USB 音量 "+level+"%，"+(level==0?"静音":String.format(Locale.ROOT,"%.1f dB",UsbVolumeScale.decibels(level))));
    }
    private static void scheduleHide(){if(dragging)return;main.removeCallbacks(hide);int timeout=2400;Activity a=current.get();if(a!=null){AccessibilityManager m=(AccessibilityManager)a.getSystemService(Context.ACCESSIBILITY_SERVICE);if(m!=null)timeout=m.getRecommendedTimeoutMillis(timeout,AccessibilityManager.FLAG_CONTENT_CONTROLS|AccessibilityManager.FLAG_CONTENT_TEXT);}main.postDelayed(hide,timeout);}
    static void dismiss(){if(Looper.myLooper()!=Looper.getMainLooper()){main.post(UsbVolumeHud::dismiss);return;}main.removeCallbacks(hide);dragging=false;if(panel!=null){panel.animate().cancel();if(panel.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)panel.getParent()).removeView(panel);}panel=null;slider=null;percent=null;detail=null;speaker=null;generation++;}
    private static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    private static TextView text(Context c,String s,int size,int color,boolean medium){TextView t=new TextView(c);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setTypeface(Typeface.create(medium?"sans-serif-medium":"sans-serif",0));t.setIncludeFontPadding(false);return t;}
    private static final class AudioManagerCompat {static final int TOGGLE_MUTE=101;}
    /** Original vector silhouette: one coherent speaker + curved waves, no text glyphs or separated ')' marks. */
    private static final class Speaker extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);final int color;int level;
        Speaker(Context c,int color){super(c);this.color=color;}
        protected void onDraw(Canvas canvas){float size=dp(getContext(),27),scale=size/28f;canvas.save();canvas.translate((getWidth()-size)/2,(getHeight()-size)/2);canvas.scale(scale,scale);paint.setColor(color);paint.setStyle(Paint.Style.FILL);
            Path body=new Path();body.moveTo(3,10);body.lineTo(7,10);body.lineTo(12,5.5f);body.quadTo(13,4.7f,13,6);body.lineTo(13,22);body.quadTo(13,23.3f,12,22.5f);body.lineTo(7,18);body.lineTo(3,18);body.quadTo(2,18,2,17);body.lineTo(2,11);body.quadTo(2,10,3,10);body.close();canvas.drawPath(body,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.9f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            if(level==0){canvas.drawLine(18,10,24,18,paint);canvas.drawLine(24,10,18,18,paint);}else{
                Path near=new Path();near.moveTo(16.3f,10);near.cubicTo(19.3f,12,19.3f,16,16.3f,18);canvas.drawPath(near,paint);
                if(level>35){Path far=new Path();far.moveTo(19.7f,6.5f);far.cubicTo(25.5f,10.5f,25.5f,17.5f,19.7f,21.5f);canvas.drawPath(far,paint);}
            }canvas.restore();
        }
    }
}
