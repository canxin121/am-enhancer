package cn.cxits.amenhancer;
import android.app.Activity;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/** Native host typography, quiet surfaces and one accent. No fonts or host assets are redistributed. */
final class UiStyle {
 final Context context;final boolean dark;final int background,card,text,secondary,line,accent;
 UiStyle(Context c){context=c;dark=(c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;background=dark?0xff1c1c1e:Color.WHITE;card=dark?0xff2c2c2e:0xfff2f2f7;text=dark?0xfff5f5f7:0xff1d1d1f;secondary=dark?0xffaaaab2:0xff6e6e73;line=dark?0xff3a3a3c:0xffe5e5ea;int a=resolve(c,android.R.attr.colorAccent,0xfffa2d48);accent=Color.alpha(a)==0?0xfffa2d48:a;}
 static int resolve(Context c,int attribute,int fallback){try{TypedValue v=new TypedValue();if(c.getTheme().resolveAttribute(attribute,v,true)){if(v.resourceId!=0)return c.getColor(v.resourceId);return v.data;}}catch(Exception ignored){}return fallback;}
 int dp(float value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
 TextView text(String value,float size,boolean bold){TextView v=new TextView(context);v.setText(value);v.setTextSize(size);v.setTextColor(text);v.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));v.setIncludeFontPadding(false);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
 GradientDrawable shape(int color,float radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
 TextView action(String label,Runnable click){TextView v=text(label,15,true);v.setTextColor(accent);v.setGravity(Gravity.CENTER);v.setMinHeight(dp(44));v.setPadding(dp(12),0,dp(12),0);v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf((accent&0xffffff)|0x18000000),shape(Color.TRANSPARENT,12),null));v.setOnClickListener(x->click.run());return v;}
 View divider(){View v=new View(context);v.setBackgroundColor(line);v.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(1)));return v;}
 LinearLayout column(){LinearLayout v=new LinearLayout(context);v.setOrientation(LinearLayout.VERTICAL);return v;}
 static Activity activity(Context c){for(int i=0;i<12&&c!=null;i++){if(c instanceof Activity)return (Activity)c;if(!(c instanceof ContextWrapper))break;Context n=((ContextWrapper)c).getBaseContext();if(n==c)break;c=n;}return null;}
 static boolean alive(Activity a){return a!=null&&!a.isFinishing()&&!a.isDestroyed();}
 static String clean(String s,int n){return LogPrivacy.clean(s==null?"":s,n);}
}
