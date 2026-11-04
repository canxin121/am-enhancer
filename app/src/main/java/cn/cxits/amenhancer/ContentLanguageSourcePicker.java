package cn.cxits.amenhancer;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * A native, themed source gallery: actual applied track first, followed by
 * real Apple/QQ/NetEase song cards. AUTO and OFF are internal policy values,
 * never selectable fake providers. Only the owning native JNI pointer can
 * declare a provider "in use"; a downloaded candidate is not a display claim.
 */
final class ContentLanguageSourcePicker {
    private ContentLanguageSourcePicker(){}
    private static int px(Context context,float dp){
        return (int)(context.getResources().getDisplayMetrics().density*dp+.5f);
    }
    private static GradientDrawable background(int color,int radius,int stroke,int border){
        GradientDrawable out=new GradientDrawable();
        out.setColor(color);out.setCornerRadius(radius);
        if(stroke>0)out.setStroke(stroke,border);
        return out;
    }
    private static int color(Context context,int attribute,int fallback){
        TypedValue value=new TypedValue();
        if(context.getTheme().resolveAttribute(attribute,value,true)){
            if(value.type>=TypedValue.TYPE_FIRST_COLOR_INT&&value.type<=TypedValue.TYPE_LAST_COLOR_INT)
                return value.data;
            if(value.resourceId!=0){
                try{return context.getResources().getColor(value.resourceId,context.getTheme());}
                catch(Exception unsupported){}
            }
        }
        return fallback;
    }
    private static int textColor(Context ctx){return color(ctx,android.R.attr.textColorPrimary,Color.DKGRAY);}
    private static boolean dark(int color){
        return Color.red(color)*.299+Color.green(color)*.587+Color.blue(color)*.114>145;
    }
    private static TextView text(Context ctx,String text,float size,int color,boolean bold){
        TextView v=new TextView(ctx);v.setText(text);v.setTextSize(TypedValue.COMPLEX_UNIT_SP,size);
        v.setTextColor(color);v.setGravity(Gravity.CENTER_VERTICAL);
        if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return v;
    }
    private static LinearLayout column(Context context){
        LinearLayout box=new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }
    private static String providerName(String provider){
        if("qq".equals(provider))return "QQ 音乐";
        if("netease".equals(provider))return "网易云音乐";
        if("apple".equals(provider))return "Apple Music";
        return "未知来源";
    }
    private static String appliedName(String key){
        if("apple".equals(key))return "Apple Music";
        if(key!=null&&key.startsWith("qq:"))return "QQ 音乐";
        if(key!=null&&key.startsWith("netease:"))return "网易云音乐";
        return "";
    }
    private static String providerMonogram(String provider){
        if("qq".equals(provider))return "Q";
        if("netease".equals(provider))return "云";
        return "AM";
    }
    private static int providerColor(String provider){
        if("qq".equals(provider))return Color.rgb(222,170,39);
        if("netease".equals(provider))return Color.rgb(213,64,65);
        return Color.rgb(125,111,163);
    }
    private static String identity(ContentLanguageExternalLyrics.DisplayOption option){
        StringBuilder info=new StringBuilder();
        if(!option.album.isEmpty())info.append(option.album);
        if(option.durationSeconds>0){
            if(info.length()>0)info.append("  ·  ");
            long duration=option.durationSeconds;
            info.append(duration/60).append(':');
            if(duration%60<10)info.append('0');
            info.append(duration%60);
        }
        return info.toString();
    }
    private static String status(ContentLanguageExternalLyrics.DisplayOption item,String pending,String selected){
        if(item.applied)return "正在使用";
        if(item.key.equals(pending))return "正在应用 · 等待原生歌词确认";
        if(item.key.equals(selected))return "已选择 · 等待原生歌词应用";
        if(item.apple)return "官方轨道可用";
        if(!item.ready)return "可选择 · 选择后获取";
        if(!item.available)return "暂未提供此类歌词";
        return item.score>=85?"高相关 · 可切换":item.score>=50?"可能匹配 · 可切换":"待核对版本 · 可切换";
    }
    private static LinearLayout card(Context ctx,ContentLanguageExternalLyrics.DisplayOption item,
                                     int fg,int subtle,int surface,int accent,boolean darkTheme,
                                     String pending,String selected,BooleanSupplier current,Runnable onSelected){
        LinearLayout outer=column(ctx);
        int radius=px(ctx,18);
        outer.setBackground(background(item.applied
                ?(darkTheme?Color.rgb(35,45,44):Color.rgb(234,246,242)):surface,
                radius,px(ctx,item.applied?2:1),
                item.applied?accent:(darkTheme?Color.rgb(64,64,68):Color.rgb(228,229,234))));
        outer.setPadding(px(ctx,15),px(ctx,14),px(ctx,15),px(ctx,14));
        outer.setElevation(px(ctx,item.applied?2:1));
        TypedValue ripple=new TypedValue();
        if(ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,ripple,true)
                &&ripple.resourceId!=0)
            outer.setForeground(ctx.getDrawable(ripple.resourceId));
        LinearLayout heading=new LinearLayout(ctx);heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView logo=text(ctx,providerMonogram(item.provider),17,
            "qq".equals(item.provider)?Color.rgb(57,47,20):Color.WHITE,true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(background(providerColor(item.provider),px(ctx,13),0,0));
        heading.addView(logo,new LinearLayout.LayoutParams(px(ctx,42),px(ctx,42)));
        LinearLayout labels=column(ctx);
        labels.setPadding(px(ctx,12),0,px(ctx,5),0);
        TextView provider=text(ctx,providerName(item.provider),12,subtle,true);
        labels.addView(provider);
        TextView title=text(ctx,item.title.isEmpty()?"未知歌曲":item.title,17,fg,true);
        title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(title);
        heading.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        if(item.applied){
            TextView check=text(ctx,"✓",22,accent,true);
            check.setGravity(Gravity.CENTER);
            heading.addView(check,new LinearLayout.LayoutParams(px(ctx,28),px(ctx,36)));
        }else{
            TextView arrow=text(ctx,"›",25,subtle,false);
            arrow.setGravity(Gravity.CENTER);
            heading.addView(arrow,new LinearLayout.LayoutParams(px(ctx,28),px(ctx,36)));
        }
        outer.addView(heading);
        TextView artist=text(ctx,item.artist.isEmpty()?"歌手信息暂无":item.artist,14,subtle,false);
        artist.setPadding(0,px(ctx,10),0,0);artist.setMaxLines(2);
        outer.addView(artist);
        String details=identity(item);
        if(!details.isEmpty()){
            TextView album=text(ctx,details,12,subtle,false);
            album.setPadding(0,px(ctx,5),0,0);album.setMaxLines(2);
            outer.addView(album);
        }
        TextView state=text(ctx,status(item,pending,selected),12,
            item.applied?accent:(item.key.equals(pending)?accent:subtle),item.applied);
        state.setPadding(0,px(ctx,11),0,0);
        outer.addView(state);
        outer.setContentDescription(providerName(item.provider)+"，"+item.title+"，"+
            item.artist+"，"+status(item,pending,selected));
        outer.setOnClickListener(v->{
            if(!item.applied&&current.getAsBoolean())onSelected.run();
        });
        return outer;
    }
    static void show(Context context,ContentLanguageCache.Item song,boolean translation,
                     BooleanSupplier current,Runnable onUpdate,
                     Function<Boolean,String> nativeSource,
                     Function<Boolean,Boolean> appleAvailable){
        if(context==null||song==null||!current.getAsBoolean())return;
        ContentLanguageExternalLyrics.observe(song,onUpdate);
        int primary=textColor(context),accent=color(context,android.R.attr.colorAccent,Color.rgb(32,139,117));
        boolean darkTheme=dark(primary);
        int surface=darkTheme?Color.rgb(36,36,40):Color.WHITE;
        int subtle=darkTheme?Color.rgb(171,172,179):Color.rgb(111,115,125);
        int canvas=darkTheme?Color.rgb(23,23,27):Color.rgb(248,249,251);
        LinearLayout root=column(context);
        root.setPadding(px(context,21),px(context,21),px(context,21),px(context,6));
        root.setBackground(background(canvas,px(context,23),0,0));
        TextView heading=text(context,translation?"翻译来源":"注音来源",23,primary,true);
        root.addView(heading);
        TextView summary=text(context,song.originalTitle+"  ·  "+song.originalArtist,14,primary,false);
        summary.setMaxLines(2);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        summary.setPadding(0,px(context,7),0,px(context,4));
        root.addView(summary);
        TextView hint=text(context,"智能选用最合适的来源，点选卡片即可切换",12,subtle,false);
        hint.setPadding(0,0,0,px(context,15));
        root.addView(hint);
        ScrollView scroll=new ScrollView(context);
        scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout entries=column(context);
        scroll.addView(entries);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,
            Math.min(px(context,570),(int)(context.getResources().getDisplayMetrics().heightPixels*.67))));
        AlertDialog dialog=new AlertDialog.Builder(context)
            .setView(root)
            .setNegativeButton("完成",null)
            .setNeutralButton("刷新",null).create();
        dialog.show();
        // Native AlertDialog buttons dismiss by default. Refresh is not a
        // navigation action: retain the visible cards and refresh them live.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(current.getAsBoolean()){
                ContentLanguageExternalLyrics.refresh(song);
                Toast.makeText(context,"正在更新歌词来源",Toast.LENGTH_SHORT).show();
            }
        });
        Handler main=new Handler(Looper.getMainLooper());
        final String[] prior={""},pending={""};
        final long[] pendingSince={0};
        Runnable render=new Runnable(){
            @Override public void run(){
                if(!dialog.isShowing())return;
                if(!current.getAsBoolean()){
                    dialog.dismiss(); // Never keep a previous song's choices open.
                    return;
                }
                String actual="";
                boolean official=false;
                try{actual=nativeSource.apply(translation);}
                catch(RuntimeException ignored){}
                try{official=Boolean.TRUE.equals(appleAvailable.apply(translation));}
                catch(RuntimeException ignored){}
                if(actual==null)actual="";
                List<ContentLanguageExternalLyrics.DisplayOption> options=
                    ContentLanguageExternalLyrics.displayOptions(song,translation,actual,official);
                String selected=ContentLanguageExternalLyrics.selected(song,translation);
                if(!pending[0].isEmpty()&&pending[0].equals(actual))pending[0]="";
                if(!pending[0].isEmpty()&&android.os.SystemClock.elapsedRealtime()-pendingSince[0]>10000)
                    pending[0]="";
                StringBuilder state=new StringBuilder(actual).append('|').append(selected)
                    .append('|').append(official).append('|').append(pending[0]);
                for(ContentLanguageExternalLyrics.DisplayOption item:options)
                    state.append('|').append(item.key).append(':').append(item.ready).append(':')
                        .append(item.available).append(':').append(item.applied);
                if(!state.toString().equals(prior[0])){
                    prior[0]=state.toString();
                    int position=scroll.getScrollY();
                    entries.removeAllViews();
                    String active=appliedName(actual);
                    for(ContentLanguageExternalLyrics.DisplayOption item:options)
                        if(item.applied){active=providerName(item.provider);break;}
                    boolean verified=!active.isEmpty();
                    if(!verified)active=options.isEmpty()?"正在搜索可用来源":"等待原生歌词确认来源";
                    LinearLayout currentBox=column(context);
                    currentBox.setPadding(px(context,15),px(context,12),px(context,15),px(context,12));
                    currentBox.setBackground(background(
                        verified?(darkTheme?Color.rgb(28,48,44):Color.rgb(232,247,241)):surface,
                        px(context,15),px(context,1),
                        verified?accent:(darkTheme?Color.rgb(66,66,71):Color.rgb(228,230,233))));
                    currentBox.addView(text(context,verified?"当前实际使用":"来源状态",11,subtle,true));
                    TextView currentText=text(context,active,16,verified?accent:primary,true);
                    currentText.setPadding(0,px(context,4),0,0);
                    currentBox.addView(currentText);
                    LinearLayout.LayoutParams currentParams=new LinearLayout.LayoutParams(-1,-2);
                    currentParams.bottomMargin=px(context,18);
                    entries.addView(currentBox,currentParams);
                    if(options.isEmpty()){
                        TextView empty=text(context,ContentLanguageExternalLyrics.searching(song)
                            ?"正在搜索网易云音乐与 QQ 音乐…":"暂无可用候选，可点击刷新重试",
                            14,subtle,false);
                        empty.setPadding(px(context,12),px(context,24),0,px(context,24));
                        entries.addView(empty);
                    }
                    for(ContentLanguageExternalLyrics.DisplayOption option:options){
                        LinearLayout item=card(context,option,primary,subtle,surface,
                            accent,darkTheme,pending[0],selected,current,()->{
                                pending[0]=option.key;
                                pendingSince[0]=android.os.SystemClock.elapsedRealtime();
                                ContentLanguageExternalLyrics.select(song,translation,option.key);
                                prior[0]="";
                                main.post(this);
                            });
                        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
                        params.bottomMargin=px(context,11);
                        entries.addView(item,params);
                    }
                    scroll.post(()->scroll.scrollTo(0,position));
                }
                main.postDelayed(this,650);
            }
        };
        dialog.setOnDismissListener(d->main.removeCallbacks(render));
        render.run();
    }
}
