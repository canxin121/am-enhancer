package cn.cxits.amenhancer;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.util.function.Consumer;

/** In-host native window: controls content-language requests, never changes host button/menu locale. */
final class ContentLanguagePanel {
    private ContentLanguagePanel(){}
    static AlertDialog show(Activity activity,Bundle state,Consumer<Bundle> onSaved){
        UiStyle ui=new UiStyle(activity);
        Bundle current=state.getBundle("contentLanguages");
        if(current==null)current=Bundle.EMPTY;
        ScrollView scroll=new ScrollView(activity);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        int inset=ui.dp(22);
        body.setPadding(inset,ui.dp(12),inset,ui.dp(16));
        scroll.addView(body);
        addNote(activity,body,"为歌曲、歌手、专辑选择内容语言。保存选择后，可重建已有资料库与下载歌曲的独立显示缓存。不会改变菜单、按钮、系统语言、订阅地区或播放身份。",14);
        String[] tags=ContentLanguagePolicy.choices();
        String[] names=new String[tags.length];for(int i=0;i<tags.length;i++)names[i]=ContentLanguagePolicy.label(tags[i]);
        addNote(activity,body,"歌曲 / 歌手 / 专辑 · 官方元数据语言",15);
        Spinner catalog=selector(activity,body,tags,names,current.getString("catalogLanguage",""));
        addNote(activity,body,"同一首歌曲中的曲名、歌手、专辑暂共用此语言。可用语言取决于当前曲库地区的官方支持及实际返回内容；请求成功不代表一定有目标译名。",12);
        addNote(activity,body,"歌词 · 官方译文目标语言",15);
        Spinner translation=selector(activity,body,tags,names,current.getString("lyricTranslationLanguage",""));
        addNote(activity,body,"实验偏好：歌词最终请求、显示选择和旧离线歌词尚未完成闭环，保存不代表译文已生效。官方素材缺失时保留原文。",12);
        addNote(activity,body,"歌词原文：保留作品官方原文，不提供不存在的其他原唱文本。译文与原文并列由 Apple Music 自身歌词界面决定。",13);
        Button rebuild=new Button(activity);rebuild.setText("重建内容语言缓存");
        rebuild.setOnClickListener(v->ContentLanguageRebuildPanel.show(activity));body.addView(rebuild);
        addNote(activity,body,"重建使用已保存的语言选择；请先保存，再打开重建。",12);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("音乐内容语言")
            .setView(scroll).setNegativeButton("取消",null).setNeutralButton("恢复跟随官方",null)
            .setPositiveButton("保存",null).create();
        dialog.setOnShowListener(v->{
            dialog.getButton(-1).setOnClickListener(btn->save(activity,dialog,tags,catalog.getSelectedItemPosition(),translation.getSelectedItemPosition(),onSaved));
            dialog.getButton(-3).setOnClickListener(btn->{catalog.setSelection(0);translation.setSelection(0);});
        });
        dialog.show();return dialog;
    }
    private static Spinner selector(Activity activity,LinearLayout body,String[] tags,String[] names,String current){
        Spinner spinner=new Spinner(activity);ArrayAdapter<String> adapter=new ArrayAdapter<>(activity,android.R.layout.simple_spinner_item,names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setMinimumHeight((int)(48*activity.getResources().getDisplayMetrics().density));
        int select=0;for(int i=0;i<tags.length;i++)if(tags[i].equals(current)){select=i;break;}
        spinner.setSelection(select);
        body.addView(spinner,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        return spinner;
    }
    private static void addNote(Activity activity,LinearLayout body,String text,int size){
        TextView view=new TextView(activity);view.setText(text);view.setTextSize(size);
        view.setPadding(0,(int)(10*activity.getResources().getDisplayMetrics().density),0,(int)(7*activity.getResources().getDisplayMetrics().density));
        body.addView(view);
    }
    private static void save(Activity activity,AlertDialog dialog,String[] tags,int catalog,int translation,Consumer<Bundle> callback){
        if(catalog<0||catalog>=tags.length||translation<0||translation>=tags.length)return;
        Bundle selected=new Bundle();selected.putString("catalogLanguage",tags[catalog]);selected.putString("lyricTranslationLanguage",tags[translation]);
        dialog.getButton(-1).setEnabled(false);
        UiCalls.run(activity,"contentLanguages",selected,b->{
            dialog.dismiss();callback.accept(b);
            Toast.makeText(activity,"语言偏好已保存。已有资料库/下载请运行重建；实际目标语言和页面显示仍需核验",Toast.LENGTH_LONG).show();
        },error->{dialog.getButton(-1).setEnabled(true);
            new AlertDialog.Builder(activity).setTitle("保存失败").setMessage(UiStyle.clean(error.getMessage(),180)).setPositiveButton("知道了",null).show();
        });
    }
    static String summary(Bundle state){
        Bundle pref=state==null?null:state.getBundle("contentLanguages");
        if(pref==null)return "官方原文 · 跟随歌词语言";
        String metadata=ContentLanguagePreferences.safe(pref.getString("catalogLanguage",""));
        String lyrics=ContentLanguagePreferences.safe(pref.getString("lyricTranslationLanguage",""));
        return "曲库 "+(metadata.isEmpty()?"自动":ContentLanguagePolicy.label(metadata))+" · 歌词译文 "+(lyrics.isEmpty()?"自动":ContentLanguagePolicy.label(lyrics));
    }
}
