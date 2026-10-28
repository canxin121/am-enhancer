package cn.cxits.amenhancer;
import android.app.Activity;
import android.os.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
/** Shared bounded off-main IPC for visual panels; never uses a renderer or USB thread. */
final class UiCalls {
 private static final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"AMEnhancer-visual-panel");t.setDaemon(true);return t;});
 static final Handler main=new Handler(Looper.getMainLooper());
 static void run(Activity a,String op,Bundle extras,Consumer<Bundle> done,Consumer<Throwable> failed){if(!UiStyle.alive(a))return;android.content.Context c=a.getApplicationContext();io.execute(()->{try{Bundle value=AppleSettings.request(c,op,extras);main.post(()->{if(UiStyle.alive(a))done.accept(value);});}catch(Throwable error){main.post(()->{if(UiStyle.alive(a)&&failed!=null)failed.accept(error);});}});}
 private UiCalls(){}
}
