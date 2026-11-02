package cn.cxits.amenhancer;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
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
        Bundle current=state==null?null:state.getBundle("contentLanguages");
        if(current==null)current=Bundle.EMPTY;
        ScrollView scroll=new ScrollView(activity);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        int inset=ui.dp(22);
        body.setPadding(inset,ui.dp(12),inset,ui.dp(16));
        scroll.addView(body);
        String[] tags=ContentLanguagePolicy.choices();
        String[] names=new String[tags.length];for(int i=0;i<tags.length;i++)names[i]=ContentLanguagePolicy.label(tags[i]);
        addNote(activity,body,"语言",15);
        String currentLanguage=current.containsKey("contentLanguage")?current.getString("contentLanguage",""):current.getString("catalogLanguage","");
        Spinner language=selector(activity,body,tags,names,ContentLanguagePreferences.safe(currentLanguage));
        addNote(activity,body,"用于歌曲、艺人、专辑名称、简介和歌词译文。",12);
        addNote(activity,body,"地区",15);
        String[] regions=ContentLanguagePolicy.editorialStorefrontChoices(),regionNames=new String[regions.length];
        for(int n=0;n<regions.length;n++)regionNames[n]=ContentLanguagePolicy.editorialStorefrontLabel(regions[n]);
        Spinner editorialRegion=selector(activity,body,regions,regionNames,current.getString("editorialStorefront",""));
        addNote(activity,body,"用于新发现与广播。",12);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("语言与地区")
            .setView(scroll).setNegativeButton("取消",null).setNeutralButton("恢复自动",null)
            .setPositiveButton("保存",null).create();
        dialog.setOnShowListener(v->{
            dialog.getButton(-1).setOnClickListener(btn->{
                int selectedLanguage=language.getSelectedItemPosition(),selectedRegion=editorialRegion.getSelectedItemPosition();
                if(selectedLanguage<0||selectedLanguage>=tags.length||selectedRegion<0||selectedRegion>=regions.length)return;
                save(activity,dialog,tags[selectedLanguage],regions[selectedRegion],onSaved);
            });
            dialog.getButton(-3).setOnClickListener(btn->{language.setSelection(0);editorialRegion.setSelection(0);});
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
    private static void save(Activity activity,AlertDialog dialog,String language,String region,Consumer<Bundle> callback){
        Bundle selected=new Bundle();selected.putString("contentLanguage",language);selected.putString("editorialStorefront",region);
        dialog.getButton(-1).setEnabled(false);
        UiCalls.run(activity,"contentLanguages",selected,b->{
            dialog.dismiss();callback.accept(b);
            Toast.makeText(activity,"已保存语言与地区。",Toast.LENGTH_LONG).show();
        },error->{dialog.getButton(-1).setEnabled(true);
            new AlertDialog.Builder(activity).setTitle("保存失败").setMessage(UiStyle.clean(error.getMessage(),180)).setPositiveButton("知道了",null).show();
        });
    }
    static String summary(Bundle state){
        Bundle pref=state==null?null:state.getBundle("contentLanguages");
        if(pref==null)return "自动 · 跟随账号地区";
        String language=ContentLanguagePreferences.safe(pref.containsKey("contentLanguage")?pref.getString("contentLanguage",""):pref.getString("catalogLanguage",""));
        String region=ContentLanguagePreferences.safeEditorialStorefront(pref.getString("editorialStorefront",""));
        return (language.isEmpty()?"自动":ContentLanguagePolicy.label(language))+" · "+ContentLanguagePolicy.editorialStorefrontLabel(region);
    }
}
