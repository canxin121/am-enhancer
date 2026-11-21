package cn.cxits.amenhancer;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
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
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * A compact, host-themed song list of real Apple/QQ/NetEase candidates.
 * Native confirmation alone supplies the checkmark. A separate request state
 * keeps a manual choice visible while it downloads, applies, or needs a retry.
 */
final class ContentLanguageSourcePicker {
    private ContentLanguageSourcePicker(){}
    static final class RowFeedback {
        static final RowFeedback NONE=new RowFeedback("",false,false);
        final String message;
        final boolean busy,retry;
        RowFeedback(String message,boolean busy,boolean retry){
            this.message=message;this.busy=busy;this.retry=retry;
        }
    }
    static RowFeedback feedback(ContentLanguageExternalLyrics.RequestState state,String key,
                                boolean applied,boolean translation){
        if(state==null||state.requestId<=0||!state.requestedKey.equals(key))return RowFeedback.NONE;
        if("FETCHING".equals(state.phase))
            return new RowFeedback(translation?"正在获取翻译…":"正在获取注音…",true,false);
        if("APPLYING".equals(state.phase))
            return new RowFeedback(translation?"正在应用翻译…":"正在应用注音…",true,false);
        if("FAILED".equals(state.phase))
            return new RowFeedback(ContentLanguageExternalLyricsUi.failureReason(state.reasonCode)+" · 轻点重试",false,true);
        if("APPLIED".equals(state.phase)&&!applied)
            return new RowFeedback("此来源当前未生效 · 轻点重试",false,true);
        return RowFeedback.NONE;
    }
    static boolean canSelect(boolean applied,RowFeedback feedback){
        return !feedback.busy&&(!applied||feedback.retry);
    }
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
    private static ProgressBar spinner(Context context,int accent){
        ProgressBar spinner=new ProgressBar(context,null,android.R.attr.progressBarStyleSmall);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(accent));
        spinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return spinner;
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
                                        RowFeedback feedback,int primary,int secondary,int accent,boolean darkTheme,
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
        if(!feedback.message.isEmpty()){
            TextView progress=text(ctx,feedback.message,12,feedback.retry
                ?(darkTheme?Color.rgb(255,135,141):Color.rgb(174,44,55)):secondary,false);
            progress.setPadding(0,px(ctx,5),0,0);
            progress.setMaxLines(3);
            progress.setIncludeFontPadding(false);
            labels.addView(progress);
        }
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));

        // A pending or failed update can coexist with the currently active
        // native track. Never replace its checkmark with optimistic selection.
        LinearLayout trailing=column(ctx);
        trailing.setGravity(Gravity.CENTER);
        if(feedback.busy)
            trailing.addView(spinner(ctx,accent),new LinearLayout.LayoutParams(px(ctx,18),px(ctx,18)));
        if(item.applied||!feedback.busy){
            TextView check=text(ctx,item.applied?"✓":"",21,accent,true);
            check.setGravity(Gravity.CENTER);
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            trailing.addView(check,new LinearLayout.LayoutParams(px(ctx,28),px(ctx,30)));
        }
        row.addView(trailing,new LinearLayout.LayoutParams(px(ctx,28),-2));
        row.setContentDescription(item.title+"，"+item.artist+"，"+details(item)
            +(item.applied?"，当前正在使用":"")
            +(feedback.message.isEmpty()?"":"，"+feedback.message));
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName(android.widget.RadioButton.class.getName());
                info.setCheckable(true);info.setChecked(item.applied);
            }
        });
        row.setOnClickListener(v->{
            if(canSelect(item.applied,feedback)&&ContentLanguageExternalLyricsUi.isCurrent(current))onSelected.run();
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
        if(context==null||song==null||!ContentLanguageExternalLyricsUi.isCurrent(current))return;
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
        ContentLanguageCache.Item displayed=ContentLanguageExternalLyrics.searchLabels(song);
        TextView summary=singleLine(context,displayed.originalTitle+" · "+displayed.originalArtist,13,secondary);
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
        Handler main=new Handler(Looper.getMainLooper());
        final String[] prior={""};
        final long[] lastFailure={0};
        final Runnable[] restoreScroll={null};
        Runnable render=new Runnable(){
            @Override public void run(){
                main.removeCallbacks(this);
                if(!dialog.isShowing())return;
                if(!ContentLanguageExternalLyricsUi.isCurrent(current)){
                    dialog.dismiss();
                    return;
                }
                ContentLanguageCache.Item labels=ContentLanguageExternalLyrics.searchLabels(song);
                String heading=labels.originalTitle+" · "+labels.originalArtist;
                if(!heading.contentEquals(summary.getText()))summary.setText(heading);
                String actual="";
                boolean official=false;
                try{actual=nativeSource.apply(translation);}
                catch(RuntimeException ignored){}
                try{official=Boolean.TRUE.equals(appleAvailable.apply(translation));}
                catch(RuntimeException ignored){}
                if(actual==null)actual="";
                ContentLanguageExternalLyrics.RequestState request=
                    ContentLanguageExternalLyrics.requestState(song,translation);
                List<ContentLanguageExternalLyrics.DisplayOption> options=
                    ContentLanguageExternalLyrics.displayOptions(song,translation,actual,official);
                boolean searching=ContentLanguageExternalLyrics.searching(song);
                android.widget.Button refresh=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                if(refresh.isEnabled()==searching)refresh.setEnabled(!searching);
                String refreshLabel=searching?"刷新中…":"刷新";
                if(!refreshLabel.contentEquals(refresh.getText()))refresh.setText(refreshLabel);
                StringBuilder state=new StringBuilder(actual).append('|').append(official)
                    .append('|').append(searching).append('|').append(request.requestId)
                    .append('|').append(request.requestedKey).append('|').append(request.phase)
                    .append('|').append(request.reasonCode);
                boolean requestedVisible=false;
                for(ContentLanguageExternalLyrics.DisplayOption item:options){
                    requestedVisible|=item.key.equals(request.requestedKey);
                    state.append('|').append(item.key).append(':').append(item.ready).append(':')
                        .append(item.available).append(':').append(item.applied).append(':')
                        .append(item.title).append(':').append(item.artist).append(':').append(item.album);
                }
                // A candidate without content may disappear after its fetch.
                // Keep the error understandable without inventing a source row.
                if("FAILED".equals(request.phase)&&request.requestId!=lastFailure[0]&&!requestedVisible){
                    lastFailure[0]=request.requestId;
                    Toast.makeText(context,ContentLanguageExternalLyricsUi.failureReason(request.reasonCode)
                        +"，可刷新后重试",Toast.LENGTH_LONG).show();
                }
                if(!state.toString().equals(prior[0])){
                    prior[0]=state.toString();
                    int position=scroll.getScrollY();
                    entries.removeAllViews();
                    if(options.isEmpty()){
                        LinearLayout empty=new LinearLayout(context);
                        empty.setGravity(Gravity.CENTER_VERTICAL);
                        empty.setPaddingRelative(px(context,22),px(context,24),px(context,22),px(context,24));
                        if(searching){
                            empty.addView(spinner(context,accent),new LinearLayout.LayoutParams(px(context,18),px(context,18)));
                        }
                        String message=searching?"正在搜索歌词来源…":"FAILED".equals(request.phase)
                            ?ContentLanguageExternalLyricsUi.failureReason(request.reasonCode)+"，可点击刷新重试"
                            :"暂无可用来源，可点击刷新重试";
                        TextView label=text(context,message,14,secondary,false);
                        if(searching)label.setPaddingRelative(px(context,10),0,0,0);
                        empty.addView(label,new LinearLayout.LayoutParams(0,-2,1));
                        entries.addView(empty);
                    }
                    for(int i=0;i<options.size();i++){
                        ContentLanguageExternalLyrics.DisplayOption option=options.get(i);
                        if(i>0)addDivider(context,entries,dividerColor);
                        RowFeedback feedback=feedback(request,option.key,option.applied,translation);
                        LinearLayout row=songRow(context,option,feedback,primary,secondary,accent,darkTheme,current,()->{
                            if(!dialog.isShowing()||!ContentLanguageExternalLyricsUi.isCurrent(current))return;
                            ContentLanguageExternalLyrics.select(song,translation,option.key);
                            prior[0]="";
                            main.removeCallbacks(this);
                            main.post(this);
                        });
                        entries.addView(row,new LinearLayout.LayoutParams(-1,-2));
                    }
                    if(restoreScroll[0]!=null)scroll.removeCallbacks(restoreScroll[0]);
                    restoreScroll[0]=()->{
                        if(dialog.isShowing()&&ContentLanguageExternalLyricsUi.isCurrent(current))
                            scroll.scrollTo(0,position);
                    };
                    scroll.post(restoreScroll[0]);
                }
                main.postDelayed(this,650);
            }
        };
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(dialog.isShowing()&&ContentLanguageExternalLyricsUi.isCurrent(current)){
                ContentLanguageExternalLyrics.refresh(song);
                prior[0]="";
                main.removeCallbacks(render);
                main.post(render);
            }
        });
        dialog.setOnDismissListener(d->{
            main.removeCallbacks(render);
            if(restoreScroll[0]!=null)scroll.removeCallbacks(restoreScroll[0]);
        });
        render.run();
    }
}
