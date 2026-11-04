package cn.cxits.amenhancer;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Two additional buttons inside the verified 6.5.3 native lyric popup. */
final class ContentLanguageExternalLyricsUi {
    private static final Map<Object,Boolean> inserted=Collections.synchronizedMap(new WeakHashMap<>());
    private ContentLanguageExternalLyricsUi(){}
    /**
     * Called only while the audited d0.onClick is constructing its PopupWindow.
     * Do not replace the host controls or their callbacks; append two rows.
     */
    static boolean attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current){
        return attach(popup,song,current,()->ContentLanguageLyricsHooks.externalResultReady(song));
    }
    /** A version-specific owner supplies its own refresh callback; never
     * accidentally reload a 6.5.x VM from a 7.0 song-picker interaction. */
    static boolean attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current,Runnable onUpdate){
        if(!(popup instanceof PopupWindow)||song==null||current==null||!current.getAsBoolean())return false;
        PopupWindow window=(PopupWindow)popup;
        View view=window.getContentView();
        if(!(view instanceof LinearLayout))return false;
        LinearLayout parent=(LinearLayout)view;
        // Native menu builds two original item rows; some 6.5.3 themes add
        // surrounding rows during inflation. Do not require exactly two.
        if(parent.getChildCount()<2||parent.getChildCount()>16)return false;
        if(inserted.putIfAbsent(window,Boolean.TRUE)!=null)return true;
        try{
            parent.addView(button(parent,"选择翻译来源…",song,true,window,current,onUpdate));
            parent.addView(button(parent,"选择注音来源…",song,false,window,current,onUpdate));
            if(window.isShowing())window.update();
            return true;
        }catch(RuntimeException failure){inserted.remove(window);return false;}
    }
    private static int dp(Context ctx,int value){return (int)(ctx.getResources().getDisplayMetrics().density*value+.5f);}
    private static TextView button(LinearLayout parent,String text,ContentLanguageCache.Item song,boolean translation,
                                    PopupWindow popup,BooleanSupplier current,Runnable onUpdate){
        Context ctx=parent.getContext();TextView button=new TextView(ctx);
        button.setText(text);button.setTextSize(TypedValue.COMPLEX_UNIT_SP,14);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setPadding(dp(ctx,18),dp(ctx,11),dp(ctx,18),dp(ctx,11));
        // Match the native popup's text contrast instead of assuming a theme.
        int nativeColor=findTextColor(parent);
        if(nativeColor!=0)button.setTextColor(nativeColor);
        TypedValue highlight=new TypedValue();
        if(ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,highlight,true)&&highlight.resourceId!=0)
            button.setBackgroundResource(highlight.resourceId);
        button.setOnClickListener(v->{
            if(!current.getAsBoolean())return;
            popup.dismiss();choose(ctx,song,translation,current,onUpdate);
        });
        button.setMinimumHeight(dp(ctx,45));
        button.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        return button;
    }
    private static int findTextColor(View group){
        if(group instanceof TextView)return ((TextView)group).getCurrentTextColor();
        if(group instanceof ViewGroup){
            ViewGroup parent=(ViewGroup)group;
            for(int i=0;i<parent.getChildCount();i++){
                int color=findTextColor(parent.getChildAt(i));if(color!=0)return color;
            }
        }
        return 0;
    }
    private static void choose(Context ctx,ContentLanguageCache.Item song,boolean translation,
                               BooleanSupplier current,Runnable onUpdate){
        ContentLanguageExternalLyrics.observe(song,onUpdate);
        List<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        ArrayAdapter<String> adapter=new ArrayAdapter<>(ctx,android.R.layout.simple_list_item_1,labels);
        AlertDialog dialog=new AlertDialog.Builder(ctx)
            .setTitle(translation?"选择翻译来源":"选择注音来源")
            .setAdapter(adapter,(d,index)->{
                if(!current.getAsBoolean())return;
                if(index<0||index>=ids.size())return;
                String choice=ids.get(index);if(choice.isEmpty())return;
                ContentLanguageExternalLyrics.select(song,translation,choice);
                Toast.makeText(ctx,"已保存当前歌曲的候选来源",Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("取消",null)
            .setNeutralButton("重新搜索",(d,index)->{
                if(current.getAsBoolean()){
                    ContentLanguageExternalLyrics.refresh(song);
                    Toast.makeText(ctx,"正在重新搜索来源",Toast.LENGTH_SHORT).show();
                }
            }).create();
        dialog.show();
        // The sources search in parallel after the lyrics page opens. Keep
        // the already-open choice list live as candidates and sidecars arrive;
        // a static one-shot snapshot made manual selection appear empty.
        Handler main=new Handler(Looper.getMainLooper());
        Runnable refresh=new Runnable(){
            private String previous="";
            public void run(){
                if(!dialog.isShowing()||!current.getAsBoolean())return;
                List<String> nextIds=new ArrayList<>(),nextLabels=new ArrayList<>();
                nextIds.add(ContentLanguageExternalLyrics.AUTO);
                // This row is a policy, not a claim that an Apple track was
                // selected. When Apple has no localization, real available
                // QQ/NetEase material is chosen and displayed automatically.
                nextLabels.add(translation?"自动匹配 · 补齐可用翻译":"自动匹配 · 补齐可用注音");
                nextIds.add(ContentLanguageExternalLyrics.OFF);
                nextLabels.add("不使用外部"+(translation?"翻译":"注音"));
                List<ContentLanguageExternalLyrics.Option> options=ContentLanguageExternalLyrics.options(song,translation);
                String picked=ContentLanguageExternalLyrics.selected(song,translation);
                for(ContentLanguageExternalLyrics.Option candidate:options){
                    nextIds.add(candidate.key);
                    boolean available=translation?candidate.translation:candidate.pronunciation;
                    String status=!candidate.ready?"点击后获取":
                        available?"已获取":"未提供这类歌词";
                    String rank=candidate.score>=85?"高相关":candidate.score>=50?"可能匹配":"待核对";
                    nextLabels.add(candidate.label+" · "+rank+" · "+status);
                }
                if(options.isEmpty()){
                    nextIds.add("");
                    nextLabels.add(ContentLanguageExternalLyrics.searching(song)
                        ?"正在搜索网易云和 QQ，结果会自动出现…":"暂无候选，可以点击「重新搜索」");
                }
                List<String> rendered=new ArrayList<>();
                for(int i=0;i<nextLabels.size();i++)
                    rendered.add((nextIds.get(i).equals(picked)?"✓ ":"   ")+nextLabels.get(i));
                String fingerprint=rendered.toString();
                if(!fingerprint.equals(previous)){
                    previous=fingerprint;ids.clear();ids.addAll(nextIds);
                    adapter.clear();adapter.addAll(rendered);adapter.notifyDataSetChanged();
                }
                main.postDelayed(this,650);
            }
        };
        dialog.setOnDismissListener(d->main.removeCallbacks(refresh));
        refresh.run();
    }
}
