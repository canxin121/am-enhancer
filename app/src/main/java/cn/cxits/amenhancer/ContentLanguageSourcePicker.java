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
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * A compact, host-themed song list of real Apple/QQ/NetEase candidates.
 * Only the owning native lyric track can mark a row as applied. Persisting a
 * choice or downloading a candidate never changes the checkmark by itself.
 */
final class ContentLanguageSourcePicker {
    private ContentLanguageSourcePicker(){}
    private static int px(Context context,float dp){
        return (int)(context.getResources().getDisplayMetrics().density*dp+.5f);
    }
    private static GradientDrawable iconBackground(int color,int radius){
        GradientDrawable out=new GradientDrawable();
        out.setColor(color);out.setCornerRadius(radius);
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
    private static TextView singleLine(Context ctx,String value,float size,int color){
        TextView view=text(ctx,value,size,color,false);
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        return view;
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
    private static String providerMonogram(String provider){
        if("qq".equals(provider))return "Q";
        if("netease".equals(provider))return "云";
        return "AM";
    }
    private static int providerColor(String provider,boolean darkTheme){
        if("qq".equals(provider))return darkTheme?Color.rgb(85,201,133):Color.rgb(31,145,91);
        if("netease".equals(provider))return darkTheme?Color.rgb(235,92,103):Color.rgb(210,52,66);
        return darkTheme?Color.rgb(255,96,118):Color.rgb(224,46,75);
    }
    private static String details(ContentLanguageExternalLyrics.DisplayOption option){
        String provider=providerName(option.provider);
        return option.album.isEmpty()?provider:option.album+" · "+provider;
    }
    private static LinearLayout songRow(Context ctx,ContentLanguageExternalLyrics.DisplayOption item,
                                        int primary,int secondary,int accent,boolean darkTheme,
                                        BooleanSupplier current,Runnable onSelected){
        LinearLayout row=new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(px(ctx,78));
        row.setPaddingRelative(px(ctx,22),px(ctx,10),px(ctx,18),px(ctx,10));
        TypedValue ripple=new TypedValue();
        if(ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,ripple,true)
                &&ripple.resourceId!=0)
            row.setBackgroundResource(ripple.resourceId);

        TextView logo=text(ctx,providerMonogram(item.provider),"apple".equals(item.provider)?11:15,
            providerColor(item.provider,darkTheme),true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(iconBackground(
            darkTheme?Color.rgb(48,48,52):Color.rgb(242,242,247),px(ctx,6)));
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(logo,new LinearLayout.LayoutParams(px(ctx,34),px(ctx,34)));

        LinearLayout labels=column(ctx);
        labels.setPaddingRelative(px(ctx,12),0,px(ctx,8),0);
        labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        labels.addView(singleLine(ctx,item.title.isEmpty()?"未知歌曲":item.title,16,primary));
        TextView artist=singleLine(ctx,item.artist.isEmpty()?"未知歌手":item.artist,13,secondary);
        artist.setPadding(0,px(ctx,4),0,0);
        labels.addView(artist);
        TextView album=singleLine(ctx,details(item),11.5f,secondary);
        album.setPadding(0,px(ctx,3),0,0);
        labels.addView(album);
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));

        // Reserve the same trailing space in every row; only native confirmation
        // supplies a checkmark. A saved preference is not an applied track.
        TextView check=text(ctx,item.applied?"✓":"",21,accent,true);
        check.setGravity(Gravity.CENTER);
        check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(check,new LinearLayout.LayoutParams(px(ctx,28),px(ctx,34)));
        row.setContentDescription(item.title+"，"+item.artist+"，"+details(item)
            +(item.applied?"，当前正在使用":""));
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName(android.widget.RadioButton.class.getName());
                info.setCheckable(true);info.setChecked(item.applied);
            }
        });
        row.setOnClickListener(v->{
            if(!item.applied&&current.getAsBoolean())onSelected.run();
        });
        return row;
    }
    private static void addDivider(Context context,LinearLayout entries,int dividerColor){
        View divider=new View(context);divider.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,Math.max(1,px(context,.5f)));
        params.setMarginStart(px(context,68));params.setMarginEnd(px(context,22));
        entries.addView(divider,params);
    }
    static void show(Context context,ContentLanguageCache.Item song,boolean translation,
                     BooleanSupplier current,Runnable onUpdate,
                     Function<Boolean,String> nativeSource,
                     Function<Boolean,Boolean> appleAvailable){
        if(context==null||song==null||!current.getAsBoolean())return;
        ContentLanguageExternalLyrics.observe(song,onUpdate);
        int primary=textColor(context);
        boolean darkTheme=dark(primary);
        int accent=color(context,android.R.attr.colorAccent,Color.rgb(250,45,72));
        int secondary=color(context,android.R.attr.textColorSecondary,
            darkTheme?Color.rgb(174,174,181):Color.rgb(108,108,115));
        int canvas=color(context,android.R.attr.colorBackgroundFloating,
            darkTheme?Color.rgb(28,28,30):Color.WHITE);
        int dividerColor=darkTheme?Color.rgb(59,59,63):Color.rgb(228,228,232);
        LinearLayout root=column(context);
        root.setPadding(0,px(context,20),0,0);
        root.setBackgroundColor(canvas);
        LinearLayout header=column(context);
        header.setPaddingRelative(px(context,22),0,px(context,22),px(context,14));
        header.addView(text(context,translation?"翻译来源":"注音来源",20,primary,true));
        TextView summary=singleLine(context,song.originalTitle+" · "+song.originalArtist,13,secondary);
        summary.setPadding(0,px(context,7),0,0);
        header.addView(summary);
        root.addView(header);

        final int maxListHeight=Math.min(px(context,440),
            (int)(context.getResources().getDisplayMetrics().heightPixels*.55));
        ScrollView scroll=new ScrollView(context){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int limit=View.MeasureSpec.getMode(heightSpec)==View.MeasureSpec.UNSPECIFIED
                    ?maxListHeight:Math.min(maxListHeight,View.MeasureSpec.getSize(heightSpec));
                super.onMeasure(widthSpec,View.MeasureSpec.makeMeasureSpec(limit,View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout entries=column(context);
        scroll.addView(entries);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        AlertDialog dialog=new AlertDialog.Builder(context)
            .setView(root)
            .setNegativeButton("完成",null)
            .setNeutralButton("刷新",null).create();
        dialog.show();
        // Refresh retains the visible list and lets native callbacks confirm
        // any new source. Never optimistically select a downloaded candidate.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(current.getAsBoolean()){
                ContentLanguageExternalLyrics.refresh(song);
                Toast.makeText(context,"正在更新歌词来源",Toast.LENGTH_SHORT).show();
            }
        });
        Handler main=new Handler(Looper.getMainLooper());
        final String[] prior={""};
        Runnable render=new Runnable(){
            @Override public void run(){
                main.removeCallbacks(this);
                if(!dialog.isShowing())return;
                if(!current.getAsBoolean()){
                    dialog.dismiss();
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
                boolean searching=ContentLanguageExternalLyrics.searching(song);
                StringBuilder state=new StringBuilder(actual).append('|').append(official)
                    .append('|').append(searching);
                for(ContentLanguageExternalLyrics.DisplayOption item:options)
                    state.append('|').append(item.key).append(':').append(item.ready).append(':')
                        .append(item.available).append(':').append(item.applied).append(':')
                        .append(item.title).append(':').append(item.artist).append(':').append(item.album);
                if(!state.toString().equals(prior[0])){
                    prior[0]=state.toString();
                    int position=scroll.getScrollY();
                    entries.removeAllViews();
                    if(options.isEmpty()){
                        TextView empty=text(context,searching
                            ?"正在搜索歌词来源…":"暂无可用来源，可点击刷新重试",14,secondary,false);
                        empty.setPaddingRelative(px(context,22),px(context,24),px(context,22),px(context,24));
                        entries.addView(empty);
                    }
                    for(int i=0;i<options.size();i++){
                        ContentLanguageExternalLyrics.DisplayOption option=options.get(i);
                        if(i>0)addDivider(context,entries,dividerColor);
                        LinearLayout row=songRow(context,option,primary,secondary,accent,darkTheme,current,()->{
                            ContentLanguageExternalLyrics.select(song,translation,option.key);
                            prior[0]="";
                            main.removeCallbacks(this);
                            main.post(this);
                        });
                        entries.addView(row,new LinearLayout.LayoutParams(-1,-2));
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
