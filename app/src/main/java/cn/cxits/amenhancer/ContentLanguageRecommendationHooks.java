package cn.cxits.amenhancer;

import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** A visible Home request may precede capability warmup. Once its language
 * namespace is available, use the audited recommendation-only load method.
 * No playback, social-profile reload, polling or host model writes occur here. */
final class ContentLanguageRecommendationHooks {
    private static final String OBSERVED="cn.cxits.amenhancer.recommendation.selection";
    private static final List<Bound> owners=new ArrayList<>();
    private static final AtomicBoolean posted=new AtomicBoolean();
    private static final ThreadLocal<Boolean> inspecting=new ThreadLocal<>();
    private static volatile Method load,result,active;
    private static volatile boolean installed;
    private static final class Bound {
        final WeakReference<Object> owner;
        String loaded="",requested="";
        Bound(Object owner){this.owner=new WeakReference<>(owner);}
    }
    private ContentLanguageRecommendationHooks(){}
    static synchronized void installVerified653(ClassLoader loader) {
        if(installed)return;
        try{
            Class<?> owner=Class.forName("com.apple.android.music.listennow.ListenNowViewModel",false,loader);
            Class<?> live=Class.forName("androidx.lifecycle.G",false,loader);
            Method loadMethod=owner.getDeclaredMethod("loadRecommendations",boolean.class);
            Method resultMethod=owner.getDeclaredMethod("getRecommendationsLiveResult");
            if(loadMethod.getReturnType()!=live||resultMethod.getReturnType()!=live
                    ||Modifier.isStatic(loadMethod.getModifiers())||Modifier.isStatic(resultMethod.getModifiers())
                    ||!Modifier.isPublic(loadMethod.getModifiers())||!Modifier.isFinal(loadMethod.getModifiers())
                    ||!Modifier.isPublic(resultMethod.getModifiers())||!Modifier.isFinal(resultMethod.getModifiers()))
                throw new IllegalStateException("Recommendation owner ABI mismatch");
            Method activeMethod=live.getMethod("hasActiveObservers");
            if(activeMethod.getReturnType()!=boolean.class||Modifier.isStatic(activeMethod.getModifiers()))
                throw new IllegalStateException("Recommendation observer ABI mismatch");
            loadMethod.setAccessible(true);resultMethod.setAccessible(true);activeMethod.setAccessible(true);
            load=loadMethod;result=resultMethod;active=activeMethod;
            XposedBridge.hookMethod(loadMethod,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    p.setObjectExtra(OBSERVED,ContentLanguageRequestHooks.recommendationSelectionKey());
                }
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(p.hasThrowable()||!(p.getObjectExtra(OBSERVED) instanceof String))return;
                    remember(p.thisObject,(String)p.getObjectExtra(OBSERVED));selectionChanged();
                }
            });
            XposedBridge.hookMethod(resultMethod,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(!p.hasThrowable()&&!Boolean.TRUE.equals(inspecting.get()))selectionChanged();
                }
            });
            installed=true;
            HostRuntime.log("CONTENT_RECOMMENDATION_REFRESH_INSTALLED","recommendation-only load; active observer required; profile=6.5.3");
        }catch(Throwable error){fatal(error);ContentLanguageTrace.failure("INSTALL_RECOMMENDATION_REFRESH",error);}
    }
    private static void remember(Object owner,String key) {
        if(owner==null)return;
        synchronized(owners){
            Bound match=null;
            for(int n=owners.size()-1;n>=0;n--){Bound item=owners.get(n);Object value=item.owner.get();
                if(value==null)owners.remove(n);else if(value==owner)match=item;
            }
            if(match==null){if(owners.size()>=8)return;match=new Bound(owner);owners.add(match);}
            match.loaded=key;
        }
    }
    static void selectionChanged() {
        if(!installed||!posted.compareAndSet(false,true))return;
        try{
            Looper main=Looper.getMainLooper();
            if(main==null||!new Handler(main).post(ContentLanguageRecommendationHooks::refresh))posted.set(false);
        }catch(Throwable error){posted.set(false);fatal(error);ContentLanguageTrace.failure("RECOMMENDATION_REFRESH_POST",error);}
    }
    private static void refresh() {
        posted.set(false);
        if(!installed||!ContentLanguageRuntime.isAuditedHost()||Looper.myLooper()!=Looper.getMainLooper())return;
        String key=ContentLanguageRequestHooks.recommendationSelectionKey();if(key.isEmpty())return;
        boolean original=key.startsWith("original:");
        List<Bound> snapshot;
        synchronized(owners){snapshot=new ArrayList<>(owners);}
        for(Bound item:snapshot){
            Object owner=item.owner.get();if(owner==null)continue;
            synchronized(owners){
                if(key.equals(item.loaded)||key.equals(item.requested))continue;
                if(original&&!item.loaded.startsWith("recommendation:")&&!item.requested.startsWith("recommendation:"))continue;
            }
            try{
                Object live;
                inspecting.set(Boolean.TRUE);
                try{live=result.invoke(owner);}finally{inspecting.remove();}
                if(live==null||!Boolean.TRUE.equals(active.invoke(live)))continue;
                if(!key.equals(ContentLanguageRequestHooks.recommendationSelectionKey()))return;
                synchronized(owners){
                    if(item.owner.get()!=owner||key.equals(item.loaded)||key.equals(item.requested))continue;
                    item.requested=key;
                }
                // reload(true) also loads the social profile. The audited
                // narrower method only refreshes personalized recommendations.
                load.invoke(owner,Boolean.TRUE);
                ContentLanguageTrace.event("CONTENT_RECOMMENDATION_REFRESH","stage","requested","visual_verified","false");
            }catch(Throwable error){fatal(error);ContentLanguageTrace.failure("RECOMMENDATION_REFRESH",error);}
        }
    }
    private static void fatal(Throwable error){
        if(error instanceof VirtualMachineError||error instanceof ThreadDeath)throw (Error)error;
    }
}
