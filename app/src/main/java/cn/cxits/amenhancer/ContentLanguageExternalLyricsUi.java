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
import java.util.function.Function;

/** Two additional buttons inside the verified 6.5.3 native lyric popup. */
final class ContentLanguageExternalLyricsUi {
    private static final Map<Object,Boolean> inserted=Collections.synchronizedMap(new WeakHashMap<>());
    private ContentLanguageExternalLyricsUi(){}
    /**
     * Called only while the audited d0.onClick is constructing its PopupWindow.
     * Do not replace the host controls or their callbacks; append two rows.
     */
    static boolean attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current){
        return attach(popup,song,current,()->ContentLanguageLyricsHooks.externalResultReady(song),
            track->"",track->false);
    }
    /** A version-specific owner supplies its own refresh callback; never
     * accidentally reload a 6.5.x VM from a 7.0 song-picker interaction. */
    static boolean attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current,Runnable onUpdate){
        return attach(popup,song,current,onUpdate,track->"",track->false);
    }
    static boolean attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current,
                          Runnable onUpdate,Function<Boolean,String> nativeSource){
        return attach(popup,song,current,onUpdate,nativeSource,track->false);
    }
    static boolean attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current,
                          Runnable onUpdate,Function<Boolean,String> nativeSource,
                          Function<Boolean,Boolean> appleAvailable){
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
            parent.addView(button(parent,"选择翻译来源…",song,true,window,current,onUpdate,nativeSource,appleAvailable));
            parent.addView(button(parent,"选择注音来源…",song,false,window,current,onUpdate,nativeSource,appleAvailable));
            if(window.isShowing())window.update();
            return true;
        }catch(RuntimeException failure){inserted.remove(window);return false;}
    }
    private static int dp(Context ctx,int value){return (int)(ctx.getResources().getDisplayMetrics().density*value+.5f);}
    private static TextView button(LinearLayout parent,String text,ContentLanguageCache.Item song,boolean translation,
                                    PopupWindow popup,BooleanSupplier current,Runnable onUpdate,
                                    Function<Boolean,String> nativeSource,
                                    Function<Boolean,Boolean> appleAvailable){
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
            popup.dismiss();ContentLanguageSourcePicker.show(ctx,song,translation,current,
                onUpdate,nativeSource,appleAvailable);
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
}
