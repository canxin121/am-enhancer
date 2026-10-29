package cn.cxits.amenhancer;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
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
        addNote(activity,body,"保存后，浏览到的歌曲、歌手、专辑和官方介绍会自动加载所选语言，取得后刷新显示并缓存。",14);
        String[] tags=ContentLanguagePolicy.choices();
        String[] names=new String[tags.length];for(int i=0;i<tags.length;i++)names[i]=ContentLanguagePolicy.label(tags[i]);
        addNote(activity,body,"歌曲 / 歌手 / 专辑 · 官方元数据语言",15);
        Spinner catalog=selector(activity,body,tags,names,current.getString("catalogLanguage",""));
        addNote(activity,body,"曲名、歌手、专辑共用此语言选择。缺少目标素材的字段保留官方原文，其余字段可独立显示目标语言。",12);
        addNote(activity,body,"广播与新发现的展示地区",15);
        String[] regions=ContentLanguagePolicy.editorialStorefrontChoices(),regionNames=new String[regions.length];
        for(int n=0;n<regions.length;n++)regionNames[n]=ContentLanguagePolicy.editorialStorefrontLabel(regions[n]);
        Spinner editorialRegion=selector(activity,body,regions,regionNames,current.getString("editorialStorefront",""));
        addNote(activity,body,"浏览广播或新发现时，自动加载所选地区的官方内容，默认跟随账号。账号订阅地区、系统语言和播放授权保持原状；该地区没有所选内容语言时，使用其官方默认语言。",12);
        addNote(activity,body,"歌词 · 官方译文目标语言",15);
        Spinner translation=selector(activity,body,tags,names,current.getString("lyricTranslationLanguage",""));
        String[] displayTags={"host","on","off"},displayNames={"跟随 Apple 歌词显示开关","显示（仅素材实际可用时）","隐藏"};
        Spinner translationDisplay=selector(activity,body,displayTags,displayNames,current.getString("lyricTranslationDisplay","host"));
        addNote(activity,body,"歌词原文脚本",15);
        String[] scripts={"","Hans","Hant","Latn","Jpan","Kana","Hang","Cyrl","Arab","Deva"};
        String[] scriptNames={"保留官方原文脚本","简体汉字 · Hans","繁体汉字 · Hant","拉丁字母 · Latn","日文 · Jpan","假名 · Kana","韩文 · Hang","西里尔字母 · Cyrl","阿拉伯字母 · Arab","天城文 · Deva"};
        Spinner originalScript=selector(activity,body,scripts,scriptNames,current.getString("lyricOriginalScript",""));
        addNote(activity,body,"歌词注音语言 / 脚本",15);
        Spinner pronunciation=selector(activity,body,tags,names,current.getString("lyricPronunciationLanguage",""));
        Spinner pronunciationScript=selector(activity,body,scripts,scriptNames,current.getString("lyricPronunciationScript",""));
        Spinner pronunciationDisplay=selector(activity,body,displayTags,displayNames,current.getString("lyricPronunciationDisplay","host"));
        addNote(activity,body,"原文、官方译文和注音分别选择。仅使用此发行版本的官方素材，保留原始时间轴和手工歌词。官方缺少所选素材时保留原文，不自动翻译或伪造同步。",12);
        addNote(activity,body,"首次取得目标语言需要联网。已缓存的名称、介绍和歌词素材可离线读取；尚未缓存时保留原文，联网后随浏览自动加载。",12);
        Button rebuild=new Button(activity);rebuild.setText("重建内容语言缓存");
        rebuild.setOnClickListener(v->ContentLanguageRebuildPanel.show(activity));body.addView(rebuild);
        addNote(activity,body,"可批量取得全部资料库和本机下载的目标语言，无需逐首打开或重新下载音频。请先保存语言选择，再开始重建。",12);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("音乐内容语言")
            .setView(scroll).setNegativeButton("取消",null).setNeutralButton("恢复跟随官方",null)
            .setPositiveButton("保存",null).create();
        dialog.setOnShowListener(v->{
            dialog.getButton(-1).setOnClickListener(btn->{
                Bundle extra=new Bundle();extra.putString("lyricOriginalScript",scripts[originalScript.getSelectedItemPosition()]);
                extra.putString("editorialStorefront",regions[editorialRegion.getSelectedItemPosition()]);
                extra.putString("lyricPronunciationLanguage",tags[pronunciation.getSelectedItemPosition()]);
                extra.putString("lyricPronunciationScript",scripts[pronunciationScript.getSelectedItemPosition()]);
                extra.putString("lyricTranslationDisplay",displayTags[translationDisplay.getSelectedItemPosition()]);
                extra.putString("lyricPronunciationDisplay",displayTags[pronunciationDisplay.getSelectedItemPosition()]);
                save(activity,dialog,tags,catalog.getSelectedItemPosition(),translation.getSelectedItemPosition(),extra,onSaved);
            });
            dialog.getButton(-3).setOnClickListener(btn->{catalog.setSelection(0);editorialRegion.setSelection(0);translation.setSelection(0);originalScript.setSelection(0);
                pronunciation.setSelection(0);pronunciationScript.setSelection(0);translationDisplay.setSelection(0);pronunciationDisplay.setSelection(0);});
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
    private static void save(Activity activity,AlertDialog dialog,String[] tags,int catalog,int translation,Bundle extra,Consumer<Bundle> callback){
        if(catalog<0||catalog>=tags.length||translation<0||translation>=tags.length)return;
        Bundle selected=new Bundle(extra);selected.putString("catalogLanguage",tags[catalog]);selected.putString("lyricTranslationLanguage",tags[translation]);
        dialog.getButton(-1).setEnabled(false);
        UiCalls.run(activity,"contentLanguages",selected,b->{
            dialog.dismiss();callback.accept(b);
            Toast.makeText(activity,"已保存。浏览时会自动加载目标语言并缓存。",Toast.LENGTH_LONG).show();
        },error->{dialog.getButton(-1).setEnabled(true);
            new AlertDialog.Builder(activity).setTitle("保存失败").setMessage(UiStyle.clean(error.getMessage(),180)).setPositiveButton("知道了",null).show();
        });
    }
    static String summary(Bundle state){
        Bundle pref=state==null?null:state.getBundle("contentLanguages");
        if(pref==null)return "官方原文 · 跟随歌词语言";
        String metadata=ContentLanguagePreferences.safe(pref.getString("catalogLanguage",""));
        String lyrics=ContentLanguagePreferences.safe(pref.getString("lyricTranslationLanguage",""));
        String region=ContentLanguagePreferences.safeEditorialStorefront(pref.getString("editorialStorefront",""));
        return "曲库 "+(metadata.isEmpty()?"自动":ContentLanguagePolicy.label(metadata))+" · 歌词译文 "+(lyrics.isEmpty()?"自动":ContentLanguagePolicy.label(lyrics))
            +(region.isEmpty()?"":" · 推荐 "+ContentLanguagePolicy.editorialStorefrontLabel(region));
    }
}
