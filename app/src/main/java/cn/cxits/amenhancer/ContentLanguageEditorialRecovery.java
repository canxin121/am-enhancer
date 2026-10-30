package cn.cxits.amenhancer;

import android.app.Application;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.graphics.Rect;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Retries an observed offline Radio error through the audited host reload API.
 * No feed payload, command mutation, playback, list rebuild or lifecycle replay. */
final class ContentLanguageEditorialRecovery {
    private static final String RADIO="com.apple.android.music.radio3.";
    private static final int MAX_OWNERS=4,MAX_ERRORS=32;
    private static final AtomicBoolean attempted=new AtomicBoolean(),prepared=new AtomicBoolean(),posted=new AtomicBoolean();
    private static final Object networkLock=new Object();
    // View/owner state is main-thread-only. The network callback touches only networkLock.
    private static final List<Bound> owners=new ArrayList<>();
    private static volatile Handler mainHandler;
    private static volatile boolean ready;
    private static BooleanSupplier selection;
    private static Contract contract;
    private static Network defaultNetwork;
    private static boolean networkKnown,networkOnline;
    private static long networkRevision;

    private ContentLanguageEditorialRecovery(){}

    private static final class Contract {
        final Class<?> fragment,viewModel,flow,errorState,error;
        final Method render,model,state,getValue,getView,isAdded,isResumed,isVisible,start,stop,destroy,reload,status;
        final Field errors;
        Contract(ClassLoader loader)throws Exception {
            fragment=type(loader,RADIO+"RadioFragment");viewModel=type(loader,RADIO+"RadioViewModel");
            flow=type(loader,"ni.o0");errorState=type(loader,RADIO+"c$a");
            error=type(loader,"com.apple.android.music.mediaapi.models.Error");
            Class<?> base=type(loader,"androidx.fragment.app.m");
            if(!base.isAssignableFrom(fragment)||!type(loader,RADIO+"c").isAssignableFrom(errorState))throw new IllegalStateException("Radio ancestry");
            render=method(fragment,"w1",void.class,type(loader,"z0.m"));
            model=method(fragment,"I1",viewModel);
            if(!Modifier.isFinal(render.getModifiers())||!Modifier.isFinal(model.getModifiers()))throw new IllegalStateException("Radio render contract");
            state=method(viewModel,"getRadioUiStateFlow",flow);getValue=method(flow,"getValue",Object.class);
            getView=method(fragment,"getView",View.class);isAdded=method(fragment,"isAdded",boolean.class);
            isResumed=method(fragment,"isResumed",boolean.class);isVisible=method(fragment,"isVisible",boolean.class);
            start=method(fragment,"onStart",void.class);stop=method(fragment,"onStop",void.class);destroy=method(fragment,"onDestroyView",void.class);
            reload=method(fragment,"reload",void.class);status=method(error,"getStatus",Integer.class);
            method(error,"getCode",String.class); // Validate the audited Error ABI without reading error text.
            errors=errorState.getDeclaredField("a");
            if(errors.getType()!=List.class||Modifier.isStatic(errors.getModifiers()))throw new IllegalStateException("Radio error state");
            errors.setAccessible(true);
        }
    }

    static void install(ClassLoader loader,BooleanSupplier enabled) {
        if(enabled==null||!attempted.compareAndSet(false,true))return;
        selection=enabled;
        Context context=HostRuntime.context;
        if(context!=null){prepare(loader,context);return;}
        try {
            Method attach=Application.class.getDeclaredMethod("attach",Context.class);
            XposedBridge.hookMethod(attach,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(!p.hasThrowable()&&p.args.length==1&&p.args[0] instanceof Context)prepare(loader,(Context)p.args[0]);
                }
            });
        }catch(Throwable failure){fail("attach",failure);}
    }

    private static void prepare(ClassLoader loader,Context context) {
        if(!prepared.compareAndSet(false,true))return;
        try {
            if(!"com.apple.android.music".equals(context.getPackageName()))return;
            PackageInfo info=context.getPackageManager().getPackageInfo("com.apple.android.music",0);
            if(!"6.5.3".equals(info.versionName)||info.versionCode!=1599)return;
            if(Looper.getMainLooper()==null)return;
            Contract checked=new Contract(loader);
            Context application=context.getApplicationContext();final Context app=application==null?context:application;
            contract=checked;mainHandler=new Handler(Looper.getMainLooper());
            XposedBridge.hookMethod(checked.render,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){if(!p.hasThrowable())capture(p.thisObject,false);}
            });
            XposedBridge.hookMethod(checked.start,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){if(!p.hasThrowable())capture(p.thisObject,true);}
            });
            XposedBridge.hookMethod(checked.stop,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){stop(p.thisObject,false);}
            });
            XposedBridge.hookMethod(checked.destroy,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){stop(p.thisObject,true);}
            });
            ready=true;
            // Registration and connectivity Binder reads run outside Runtime.onConfig's monitor.
            if(!mainHandler.post(()->startNetwork(app)))trace("unavailable","HANDLER_REJECTED");
        }catch(Throwable failure){ready=false;fail("contract",failure);}
    }

    private static final class NetworkState {
        final boolean known,online;
        NetworkState(boolean known,boolean online){this.known=known;this.online=online;}
    }
    private static NetworkState networkState(){synchronized(networkLock){return new NetworkState(networkKnown,networkOnline);}}
    private static boolean validated(NetworkCapabilities value){return value!=null&&value.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        &&value.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);}
    private static void startNetwork(Context context) {
        if(!ready||!main())return;
        try {
            Object service=context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if(!(service instanceof ConnectivityManager)){trace("unavailable","CONNECTIVITY_SERVICE_MISSING");return;}
            ConnectivityManager manager=(ConnectivityManager)service;
            ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
                @Override public void onAvailable(Network network){
                    synchronized(networkLock){defaultNetwork=network;networkKnown=false;networkOnline=false;networkRevision++;}
                    scheduleInspection();
                }
                @Override public void onCapabilitiesChanged(Network network,NetworkCapabilities capabilities){
                    synchronized(networkLock){
                        if(defaultNetwork==null||!defaultNetwork.equals(network))return;
                        networkKnown=true;networkOnline=validated(capabilities);networkRevision++;
                    }
                    scheduleInspection();
                }
                @Override public void onLost(Network network){
                    synchronized(networkLock){
                        if(defaultNetwork==null||!defaultNetwork.equals(network))return;
                        defaultNetwork=null;networkKnown=true;networkOnline=false;networkRevision++;
                    }
                    scheduleInspection();
                }
            };
            manager.registerDefaultNetworkCallback(callback);
            long before;synchronized(networkLock){before=networkRevision;}
            Network active=manager.getActiveNetwork();
            NetworkCapabilities capabilities=active==null?null:manager.getNetworkCapabilities(active);
            synchronized(networkLock){
                // Never overwrite a newer callback with the initial Binder snapshot.
                if(before==networkRevision){defaultNetwork=active;networkKnown=true;networkOnline=validated(capabilities);networkRevision++;}
            }
            trace("installed","RADIO_653_OFFLINE_RECOVERY");
            inspectAll();
        }catch(Throwable failure){fail("connectivity",failure);}
    }
    private static void scheduleInspection(){
        Handler handler=mainHandler;
        if(!ready||handler==null||!posted.compareAndSet(false,true))return;
        if(!handler.post(()->{posted.set(false);inspectAll();}))posted.set(false);
    }

    private static final class Bound implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener {
        final WeakReference<Object> owner,model,flow;
        final WeakReference<View> view;
        ViewTreeObserver observer;
        Object pending,attemptedError;
        long pendingEpoch=-1,attemptedEpoch=-1;
        boolean stopped,disposed;
        Bound(Object owner,Object model,Object flow,View view){this.owner=new WeakReference<>(owner);this.model=new WeakReference<>(model);this.flow=new WeakReference<>(flow);this.view=new WeakReference<>(view);}
        void listen(){View root=view.get();if(root!=null){root.addOnAttachStateChangeListener(this);watch();}}
        void watch(){View root=view.get();if(disposed||stopped||root==null||!root.isAttachedToWindow())return;ViewTreeObserver next=root.getViewTreeObserver();if(next==observer)return;unwatch();if(next.isAlive()){observer=next;next.addOnPreDrawListener(this);}}
        void unwatch(){if(observer!=null&&observer.isAlive())observer.removeOnPreDrawListener(this);observer=null;}
        void clearPending(){pending=null;pendingEpoch=-1;}
        void dispose(){disposed=true;clearPending();attemptedError=null;unwatch();View root=view.get();if(root!=null)root.removeOnAttachStateChangeListener(this);}
        @Override public void onViewAttachedToWindow(View root){watch();inspect(this);}
        @Override public void onViewDetachedFromWindow(View root){clearPending();unwatch();}
        @Override public boolean onPreDraw(){inspect(this);return true;}
    }
    private static Bound find(Object owner){for(Bound item:owners)if(item.owner.get()==owner)return item;return null;}
    private static void prune(){for(int i=owners.size()-1;i>=0;i--){Bound item=owners.get(i);if(item.owner.get()==null||item.view.get()==null||item.model.get()==null||item.flow.get()==null){owners.remove(i);item.dispose();}}}
    private static void capture(Object owner,boolean starting){
        if(!ready||!main()||owner==null||owner.getClass()!=contract.fragment)return;
        try {
            prune();Object model=contract.model.invoke(owner);Object flow=model==null?null:contract.state.invoke(model);View view=(View)contract.getView.invoke(owner);
            if(model==null||model.getClass()!=contract.viewModel||flow==null||!contract.flow.isInstance(flow)||view==null)return;
            Bound old=find(owner);
            if(old!=null&&old.model.get()==model&&old.flow.get()==flow&&old.view.get()==view){if(starting)old.stopped=false;old.watch();inspect(old);return;}
            if(old!=null){owners.remove(old);old.dispose();}
            if(owners.size()>=MAX_OWNERS)owners.remove(0).dispose();
            Bound bound=new Bound(owner,model,flow,view);owners.add(bound);bound.listen();inspect(bound);
        }catch(Throwable failure){fail("capture",failure);}
    }
    private static void stop(Object owner,boolean destroyed){
        if(!ready||!main()||owner==null||owner.getClass()!=contract.fragment)return;
        Bound bound=find(owner);if(bound==null)return;
        bound.stopped=true;bound.clearPending();bound.unwatch();
        if(destroyed){owners.remove(bound);bound.dispose();}
    }
    private static void inspectAll(){if(!ready||!main())return;prune();for(Bound bound:new ArrayList<>(owners))inspect(bound);}
    private static boolean enabled(){return ready&&ContentLanguageRuntime.isAuditedHost()&&selection!=null&&selection.getAsBoolean();}
    private static boolean current(Bound bound,Object owner,Object model,Object flow,View view)throws Exception {
        return !bound.disposed&&!bound.stopped&&owner!=null&&model!=null&&flow!=null&&view!=null
            &&find(owner)==bound&&contract.getView.invoke(owner)==view&&contract.model.invoke(owner)==model
            &&contract.state.invoke(model)==flow&&Boolean.TRUE.equals(contract.isAdded.invoke(owner))
            &&Boolean.TRUE.equals(contract.isResumed.invoke(owner))&&Boolean.TRUE.equals(contract.isVisible.invoke(owner))
            &&view.isAttachedToWindow()&&view.isShown()&&view.getWindowVisibility()==View.VISIBLE&&view.getGlobalVisibleRect(new Rect());
    }
    private static boolean retryable(Object state)throws Exception {
        if(state==null||state.getClass()!=contract.errorState)return false;
        Object value=contract.errors.get(state);if(!(value instanceof List))return false;
        List<?> errors=(List<?>)value;if(errors.isEmpty()||errors.size()>MAX_ERRORS)return false;
        for(Object error:errors){
            if(error==null||!contract.error.isInstance(error))return false;
            Integer status=(Integer)contract.status.invoke(error);
            if(status!=null&&status!=0&&status!=408&&(status<500||status>=600))return false;
        }
        return true;
    }
    private static void inspect(Bound bound){
        if(!ready||!main())return;
        try {
            Object owner=bound.owner.get(),model=bound.model.get(),flow=bound.flow.get();View view=bound.view.get();
            if(!enabled()||!current(bound,owner,model,flow,view)){bound.clearPending();return;}
            long epoch=ContentLanguageRuntime.sourceGeneration();
            Object state=contract.getValue.invoke(flow);
            if(!retryable(state)){bound.clearPending();return;}
            if(bound.pending!=null&&(bound.pending!=state||bound.pendingEpoch!=epoch))bound.clearPending();
            NetworkState network=networkState();if(!network.known)return;
            if(!network.online){
                if(bound.pending==null&&(bound.attemptedError!=state||bound.attemptedEpoch!=epoch)){
                    bound.pending=state;bound.pendingEpoch=epoch;trace("waiting_network","CURRENT_RADIO_ERROR");
                }
                return;
            }
            if(bound.pending!=state||bound.pendingEpoch!=epoch||bound.attemptedError==state&&bound.attemptedEpoch==epoch)return;
            // Recheck immediately before invoking the host. No UI/source work is done under networkLock.
            if(!enabled()||epoch!=ContentLanguageRuntime.sourceGeneration()||!current(bound,owner,model,flow,view)
                    ||contract.getValue.invoke(flow)!=state||!retryable(state)||epoch!=ContentLanguageRuntime.sourceGeneration()||!networkState().online){bound.clearPending();return;}
            bound.attemptedError=state;bound.attemptedEpoch=epoch;bound.clearPending();
            contract.reload.invoke(owner);
            trace("reload_requested","VALIDATED_NETWORK_RETURNED");
        }catch(Throwable failure){bound.clearPending();fail("refresh",failure);}
    }
    private static boolean main(){return Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static Class<?> type(ClassLoader loader,String name)throws Exception{return Class.forName(name,false,loader);}
    private static Method method(Class<?> owner,String name,Class<?> result,Class<?>...args)throws Exception {
        Method method=owner.getMethod(name,args);
        if(method.getReturnType()!=result||Modifier.isStatic(method.getModifiers()))throw new IllegalStateException("Radio method contract");
        method.setAccessible(true);return method;
    }
    private static void trace(String stage,String reason){ContentLanguageTrace.event("CONTENT_EDITORIAL_RECOVERY","stage",stage,"reason",reason,"profile","radio_653","visual_verified","false");}
    private static void fail(String stage,Throwable failure){Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;
        if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;ContentLanguageTrace.failure("editorial_recovery_"+stage,cause);}
}
