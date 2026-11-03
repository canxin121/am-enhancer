package cn.cxits.amenhancer;

import android.app.AlertDialog;
import android.content.Context;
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
    static void attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current){
        if(!(popup instanceof PopupWindow)||song==null||current==null||!current.getAsBoolean())return;
        PopupWindow window=(PopupWindow)popup;
        View view=window.getContentView();
        if(!(view instanceof LinearLayout))return;
        LinearLayout parent=(LinearLayout)view;
        if(parent.getChildCount()!=2||inserted.putIfAbsent(window,Boolean.TRUE)!=null)return;
        try{
            parent.addView(button(parent,"选择翻译来源…",song,true,window,current));
            parent.addView(button(parent,"选择注音来源…",song,false,window,current));
            if(window.isShowing())window.update();
        }catch(RuntimeException failure){inserted.remove(window);}
    }
    private static int dp(Context ctx,int value){return (int)(ctx.getResources().getDisplayMetrics().density*value+.5f);}
    private static TextView button(LinearLayout parent,String text,ContentLanguageCache.Item song,boolean translation,
                                    PopupWindow popup,BooleanSupplier current){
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
            popup.dismiss();choose(ctx,song,translation,current);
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
    private static void choose(Context ctx,ContentLanguageCache.Item song,boolean translation,BooleanSupplier current){
        ContentLanguageExternalLyrics.observe(song,()->ContentLanguageLyricsHooks.externalResultReady(song));
        List<ContentLanguageExternalLyrics.Option> options=ContentLanguageExternalLyrics.options(song,translation);
        String picked=ContentLanguageExternalLyrics.selected(song,translation);
        List<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        ids.add(ContentLanguageExternalLyrics.AUTO);labels.add("自动匹配 · 优先保留 Apple 官方素材");
        ids.add(ContentLanguageExternalLyrics.OFF);labels.add("不使用外部"+(translation?"翻译":"注音"));
        for(ContentLanguageExternalLyrics.Option candidate:options){
            ids.add(candidate.key);
            String status=candidate.ready?((translation?candidate.translation:candidate.pronunciation)?"可用":"无对应轨"):"选择后获取";
            labels.add(candidate.label+" · "+status);
        }
        if(options.isEmpty()){ids.add("");labels.add("候选正在搜索或暂不可用（可稍后重试）");}
        String[] displayed=new String[labels.size()];
        for(int i=0;i<labels.size();i++)displayed[i]=(ids.get(i).equals(picked)?"✓ ":"  ")+labels.get(i);
        AlertDialog dialog=new AlertDialog.Builder(ctx)
            .setTitle(translation?"选择翻译来源":"选择注音来源")
            .setMessage("优先保留 Apple 已提供的正式歌词轨道；选择的外部来源用于补齐缺失轨道，且必须通过原文和时间轴校验。")
            .setItems(displayed,(d,index)->{
                if(!current.getAsBoolean())return;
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
    }
}
