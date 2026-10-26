package org.research.amhifi.fixture;
import android.app.Activity;import android.content.res.*;import android.os.Bundle;
/** Test APK only, not Apple Music and never included in the release. */
public final class SettingsFixtureActivity extends Activity {
 private Resources resources;private Resources.Theme theme;private ClassLoader loader;
 public void onCreate(Bundle b){super.onCreate(b);}
 public void useHostResources(Resources r,ClassLoader l,int style){resources=r;loader=l;theme=r.newTheme();theme.applyStyle(style,true);}
 public Resources getResources(){return resources==null?super.getResources():resources;}
 public android.content.res.AssetManager getAssets(){return resources==null?super.getAssets():resources.getAssets();}
 public Resources.Theme getTheme(){return theme==null?super.getTheme():theme;}
 public ClassLoader getClassLoader(){return loader==null?super.getClassLoader():loader;}
}
