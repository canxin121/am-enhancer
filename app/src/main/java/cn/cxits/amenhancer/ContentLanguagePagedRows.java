package cn.cxits.amenhancer;

import android.content.Context;
import android.graphics.Rect;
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
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** The audited paged song model freezes two strings. Refresh its current owned
 * binding variables without replacing the page, its models or its scroll state.
 * No retained model is permission to fetch: the live adapter position, controller
 * and factory must still identify that exact model and callback owner. */
final class ContentLanguagePagedRows {
    private static final int MAX_ROWS=128,MAX_CHILDREN=128;
    private static final String PREVIOUS="cn.cxits.amenhancer.paged.row.previous";
    private static final List<Bound> rows=new ArrayList<>();
    private static final AtomicLong serial=new AtomicLong();
    private static final AtomicBoolean posted=new AtomicBoolean();
    private static boolean attempted;
    private static volatile Contract contract;
    private ContentLanguagePagedRows(){}

    private static final class Contract {
        final Class<?> model,binding,wide,compact,callback,factory,controller,adapter,recycler;
        final Field modelTitle,modelCredit,modelCallback,callbackOwner,callbackFactory,factorySongs,factoryCredit;
        final Field controllerFactory,adapterController,bindingRoot,titleProperty,creditProperty,holderBinding;
        final Method full,diff,unbind,unbindBridge,wideExecute,compactExecute,setVariable,credit,creditYear;
        final Method getAdapter,getControllerAdapter,modelAt,itemCount,position,childCount,childAt;
        Contract(ClassLoader loader)throws Exception{
            Class<?> media=type(loader,"com.apple.android.music.mediaapi.models.MediaEntity");
            Class<?> dataBinding=type(loader,"androidx.databinding.ViewDataBinding"),baseModel=type(loader,"com.airbnb.epoxy.l");
            Class<?> epoxyModel=type(loader,"com.airbnb.epoxy.w"),epoxyController=type(loader,"com.airbnb.epoxy.r");
            Class<?> holder=type(loader,"com.airbnb.epoxy.l$a"),epoxyHolder=type(loader,"com.airbnb.epoxy.u");
            model=type(loader,"com.apple.android.music.F0");binding=type(loader,"n7.Vc");wide=type(loader,"n7.Wc");compact=type(loader,"n7.Xc");
            callback=type(loader,"t9.u");factory=type(loader,"t9.x");controller=type(loader,"com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController");
            adapter=type(loader,"com.airbnb.epoxy.s");recycler=type(loader,"androidx.recyclerview.widget.RecyclerView");
            if(model.getSuperclass()!=baseModel||binding.getSuperclass()!=dataBinding||wide.getSuperclass()!=binding||compact.getSuperclass()!=binding
                    ||!Modifier.isFinal(model.getModifiers())||!Modifier.isFinal(wide.getModifiers())||!Modifier.isFinal(compact.getModifiers())
                    ||!Modifier.isFinal(callback.getModifiers())||!Modifier.isFinal(factory.getModifiers())
                    ||!type(loader,"com.airbnb.epoxy.b0").isAssignableFrom(callback)
                    ||!type(loader,"com.airbnb.epoxy.paging.PagedListEpoxyController").isAssignableFrom(controller)
                    ||!View.class.isAssignableFrom(recycler))throw new IllegalStateException("Paged row ancestry");
            modelTitle=field(model,"y",String.class,false);modelCredit=field(model,"L",String.class,false);modelCallback=field(model,"k",callback,false);
            callbackOwner=field(callback,"a",media,true);callbackFactory=field(callback,"d",factory,true);
            factorySongs=field(factory,"h",boolean.class,true);factoryCredit=field(factory,"i",boolean.class,true);
            controllerFactory=field(controller,"mAccumulatorFactory",factory,true);adapterController=field(adapter,"k",epoxyController,true);
            bindingRoot=field(dataBinding,"d",View.class,false);titleProperty=field(binding,"k0",String.class,false);creditProperty=field(binding,"m0",String.class,false);
            holderBinding=field(holder,"a",dataBinding,false);
            full=method(model,"J",void.class,false,dataBinding);diff=method(model,"K",void.class,false,epoxyModel,dataBinding);
            unbind=method(model,"H",void.class,false,epoxyHolder);unbindBridge=method(model,"z",void.class,false,Object.class);
            wideExecute=method(wide,"l",void.class,false);compactExecute=method(compact,"l",void.class,false);
            setVariable=method(dataBinding,"h0",boolean.class,false,int.class,Object.class);
            credit=method(type(loader,"f9.d$a"),"c",String.class,true,media);creditYear=method(type(loader,"f9.d$a"),"l",String.class,true,media);
            getAdapter=method(recycler,"getAdapter",type(loader,"androidx.recyclerview.widget.RecyclerView$f"),false);
            getControllerAdapter=method(controller,"getAdapter",adapter,false);modelAt=method(adapter,"L",epoxyModel,false,int.class);
            itemCount=method(adapter,"i",int.class,false);position=method(recycler,"M",int.class,true,View.class);
            childCount=method(recycler,"getChildCount",int.class,false);childAt=method(recycler,"getChildAt",View.class,false,int.class);
        }
        boolean binding(Object value){return value!=null&&(value.getClass()==wide||value.getClass()==compact);}
    }

    static boolean installVerified653(ClassLoader loader){return installVerified653(loader,HostRuntime.context);}
    static synchronized boolean installVerified653(ClassLoader loader,Context context){
        if(attempted)return contract!=null;attempted=true;
        try{
            if(context==null||!"com.apple.android.music".equals(context.getPackageName()))return false;
            android.content.pm.PackageInfo info=context.getPackageManager().getPackageInfo("com.apple.android.music",0);
            if(!"6.5.3".equals(info.versionName)||info.versionCode!=1599)return false;
            Contract next=new Contract(loader);
            hookBind(next,next.full,0);hookBind(next,next.diff,1);
            hookExecute(next.wideExecute);hookExecute(next.compactExecute);
            hookUnbind(next,next.unbind);hookUnbind(next,next.unbindBridge);
            contract=next;
            ContentLanguageTrace.event("CONTENT_PAGED_ROW_CONTRACT","stage","installed","profile","paged_songs_653","visual_verified","false");
            return true;
        }catch(Throwable failure){fail("contract",failure);return false;}
    }

    private static final class Source {
        final Object callback,owner,factory;final boolean year;
        Source(Object callback,Object owner,Object factory,boolean year){this.callback=callback;this.owner=owner;this.factory=factory;this.year=year;}
    }
    private static Source source(Contract c,Object model)throws Exception{
        if(model==null||model.getClass()!=c.model)return null;
        Object callback=c.modelCallback.get(model);
        if(callback==null||callback.getClass()!=c.callback)return null;
        Object owner=c.callbackOwner.get(callback),factory=c.callbackFactory.get(callback);
        if(owner==null||factory==null||factory.getClass()!=c.factory||!c.factorySongs.getBoolean(factory))return null;
        return new Source(callback,owner,factory,c.factoryCredit.getBoolean(factory));
    }
    private static final class Slot {
        final Object controller,adapter;final View recycler;final int position;
        Slot(Object controller,Object adapter,View recycler,int position){this.controller=controller;this.adapter=adapter;this.recycler=recycler;this.position=position;}
    }
    private static Slot slot(Contract c,Object model,View root,Object factory)throws Exception{
        if(root==null||!c.recycler.isInstance(root.getParent()))return null;
        View recycler=(View)root.getParent();Object adapter=c.getAdapter.invoke(recycler);
        if(adapter==null||adapter.getClass()!=c.adapter)return null;
        Object controller=c.adapterController.get(adapter);
        if(controller==null||controller.getClass()!=c.controller||c.controllerFactory.get(controller)!=factory||c.getControllerAdapter.invoke(controller)!=adapter)return null;
        int position=(Integer)c.position.invoke(null,root),count=(Integer)c.itemCount.invoke(adapter);
        if(position<0||position>=count||c.modelAt.invoke(adapter,position)!=model||root.getParent()!=recycler
                ||c.getAdapter.invoke(recycler)!=adapter||c.getControllerAdapter.invoke(controller)!=adapter)return null;
        return new Slot(controller,adapter,recycler,position);
    }

    private static final class Bound implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener {
        final Contract c;final WeakReference<Object> model,binding,callback,owner,factory;final WeakReference<View> root;
        final String frozenTitle,frozenCredit;final boolean year;
        WeakReference<Object> controller=new WeakReference<>(null),adapter=new WeakReference<>(null);
        WeakReference<View> recycler=new WeakReference<>(null);
        ContentLanguageDisplayHooks.VisibleSnapshot identity;
        String originalCredit,lastTitle,lastCredit;
        boolean active=true,owned,applying,anchored;long refreshed=-1;
        ViewTreeObserver observer;
        Bound(Contract c,Object model,Object binding,View root,Source source)throws Exception{
            this.c=c;this.model=new WeakReference<>(model);this.binding=new WeakReference<>(binding);this.root=new WeakReference<>(root);
            callback=new WeakReference<>(source.callback);owner=new WeakReference<>(source.owner);factory=new WeakReference<>(source.factory);year=source.year;
            frozenTitle=(String)c.modelTitle.get(model);frozenCredit=(String)c.modelCredit.get(model);lastTitle=frozenTitle;lastCredit=frozenCredit;
        }
        void inherit(Bound previous){
            if(previous!=null&&previous.owner.get()==owner.get()&&previous.factory.get()==factory.get()&&previous.root.get()==root.get()
                    &&previous.year==year&&Objects.equals(frozenTitle,previous.frozenTitle)&&Objects.equals(frozenCredit,previous.frozenCredit)){
                controller=previous.controller;adapter=previous.adapter;recycler=previous.recycler;anchored=previous.anchored;
                identity=previous.identity;originalCredit=previous.originalCredit;lastTitle=previous.lastTitle;lastCredit=previous.lastCredit;owned=previous.owned;
            }
        }
        void listen(){View view=root.get();if(view==null)return;view.addOnAttachStateChangeListener(this);if(view.isAttachedToWindow())attach();}
        void attach(){View view=root.get();if(view==null||!active)return;ViewTreeObserver next=view.getViewTreeObserver();if(next==observer)return;unwatch();if(next.isAlive()){observer=next;next.addOnPreDrawListener(this);}}
        void unwatch(){if(observer!=null&&observer.isAlive())observer.removeOnPreDrawListener(this);observer=null;}
        void dispose(){active=false;unwatch();View view=root.get();if(view!=null)view.removeOnAttachStateChangeListener(this);}
        @Override public void onViewAttachedToWindow(View view){attach();apply(this,serial.get());}
        @Override public void onViewDetachedFromWindow(View view){unwatch();}
        @Override public boolean onPreDraw(){if(active&&visible(root.get())&&refreshed!=serial.get())apply(this,serial.get());return true;}
    }
    private static void hookBind(Contract c,Method method,int index){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){if(main())p.setObjectExtra(PREVIOUS,forget(p.args[index]));}
            @Override protected void afterHookedMethod(MethodHookParam p){
                if(!main())return;Object binding=p.args[index];
                if(p.hasThrowable()){forget(binding);return;}
                if(!c.binding(binding))return;
                Bound nested=find(binding);if(nested!=null&&nested.model.get()==p.thisObject){apply(nested,serial.get());return;}
                try{
                    Source source=source(c,p.thisObject);if(source==null)return;
                    View root=(View)c.bindingRoot.get(binding);if(root==null||root.getTag()!=binding)return;
                    Bound next=new Bound(c,p.thisObject,binding,root,source);Object prior=p.getObjectExtra(PREVIOUS);
                    if(prior instanceof Bound)next.inherit((Bound)prior);
                    forget(binding);prune();if(rows.size()>=MAX_ROWS)rows.remove(0).dispose();rows.add(next);next.listen();apply(next,serial.get());
                }catch(Throwable failure){forget(binding);fail("bind",failure);}
            }
        });
    }
    private static void hookExecute(Method method){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p){
                if(!main())return;Bound bound=find(p.thisObject);if(bound==null)return;
                if(p.hasThrowable())forget(p.thisObject);else apply(bound,serial.get());
            }
        });
    }
    private static void hookUnbind(Contract c,Method method){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                if(!main()||p.args.length!=1||p.args[0]==null)return;
                try{Object binding=c.holderBinding.get(p.args[0]);Bound bound=find(binding);if(bound!=null&&bound.model.get()==p.thisObject)forget(binding);}
                catch(Throwable failure){fail("unbind",failure);}
            }
        });
    }
    private static Bound find(Object binding){for(Bound item:rows)if(item.active&&item.binding.get()==binding)return item;return null;}
    private static Bound findRoot(View root){for(Bound item:rows)if(item.active&&item.root.get()==root)return item;return null;}
    private static Bound forget(Object binding){for(int i=rows.size()-1;i>=0;i--){Bound item=rows.get(i);if(item.binding.get()==binding){rows.remove(i);item.dispose();return item;}}return null;}
    private static void prune(){for(int i=rows.size()-1;i>=0;i--){Bound item=rows.get(i);if(item.binding.get()==null||item.model.get()==null||item.owner.get()==null||item.root.get()==null)rows.remove(i).dispose();}}
    private static Slot current(Bound b,Object binding,Object model)throws Exception{
        if(!b.active||!b.c.binding(binding)||model==null||find(binding)!=b||b.c.bindingRoot.get(binding)!=b.root.get()
                ||b.root.get()==null||b.root.get().getTag()!=binding||!Objects.equals(b.frozenTitle,b.c.modelTitle.get(model))||!Objects.equals(b.frozenCredit,b.c.modelCredit.get(model)))return null;
        Source source=source(b.c,model);
        if(source==null||source.callback!=b.callback.get()||source.owner!=b.owner.get()||source.factory!=b.factory.get()||source.year!=b.year)return null;
        Slot slot=slot(b.c,model,b.root.get(),source.factory);
        if(slot==null||b.anchored&&(slot.controller!=b.controller.get()||slot.adapter!=b.adapter.get()||slot.recycler!=b.recycler.get()))return null;
        return slot;
    }
    private static boolean owned(Bound b,Object binding)throws Exception{
        Object title=b.c.titleProperty.get(binding),credit=b.c.creditProperty.get(binding);
        return (Objects.equals(title,b.frozenTitle)||b.owned&&Objects.equals(title,b.lastTitle))
            &&(Objects.equals(credit,b.frozenCredit)||b.owned&&Objects.equals(credit,b.lastCredit));
    }
    private static String formatted(Bound b,Object owner,boolean original)throws Exception{
        Method formatter=b.year?b.c.creditYear:b.c.credit;
        if(original)return ContentLanguageDisplayHooks.withOriginalValues(()->(String)formatter.invoke(null,owner));
        Object scope=ContentLanguageRenderHooks.beginLibraryRender(owner);if(scope==null)return null;
        try{return (String)formatter.invoke(null,owner);}finally{ContentLanguageRenderHooks.endLibraryRender(scope);}
    }
    private static boolean apply(Bound b,long requested){
        if(contract!=b.c||!main()||!ContentLanguageRuntime.isAuditedHost()||b.applying||!visible(b.root.get()))return false;
        Object binding=b.binding.get(),model=b.model.get(),owner=b.owner.get();b.applying=true;
        try{
            Slot slot=current(b,binding,model);
            if(owner==null||slot==null||!owned(b,binding))return false;
            ContentLanguageDisplayHooks.VisibleSnapshot next=ContentLanguageDisplayHooks.captureVisibleSnapshot(owner);
            if(next==null||!"songs".equals(next.type))return false;
            String rawCredit=formatted(b,owner,true),targetCredit=formatted(b,owner,false);
            if(b.identity==null){
                if(!Objects.equals(b.frozenTitle,next.originalTitle)&&!Objects.equals(b.frozenTitle,next.title)
                        ||!Objects.equals(b.frozenCredit,rawCredit)&&!Objects.equals(b.frozenCredit,targetCredit))return false;
            }else if(!ContentLanguageDisplayHooks.sameVisibleOwner(b.identity,next)||!Objects.equals(b.originalCredit,rawCredit)){forget(binding);return false;}
            if(!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)||current(b,binding,model)==null||!visible(b.root.get())||!owned(b,binding))return false;
            b.identity=next;b.originalCredit=rawCredit;
            if(!b.anchored){b.controller=new WeakReference<>(slot.controller);b.adapter=new WeakReference<>(slot.adapter);b.recycler=new WeakReference<>(slot.recycler);b.anchored=true;}
            String beforeTitle=(String)b.c.titleProperty.get(binding),beforeCredit=(String)b.c.creditProperty.get(binding);
            int changed=0;
            if(!Objects.equals(beforeTitle,next.title)){
                if(!Boolean.TRUE.equals(b.c.setVariable.invoke(binding,420,next.title)))throw new IllegalStateException("Paged title variable rejected");changed++;
            }
            b.owned=true;b.lastTitle=next.title;
            if(!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)||current(b,binding,model)==null||!visible(b.root.get())||!owned(b,binding)){
                rollback(b,binding,model,beforeTitle,beforeCredit);return false;
            }
            if(!Objects.equals(beforeCredit,targetCredit)){
                if(!Boolean.TRUE.equals(b.c.setVariable.invoke(binding,402,targetCredit)))throw new IllegalStateException("Paged credit variable rejected");changed++;
            }
            b.lastCredit=targetCredit;
            if(!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)||current(b,binding,model)==null){rollback(b,binding,model,beforeTitle,beforeCredit);return false;}
            b.refreshed=requested;
            if(changed!=0)ContentLanguageTrace.event("CONTENT_PAGED_ROW_REFRESH","stage","labels_applied","profile","paged_songs_653","count",Integer.toString(changed),"visual_verified","false");
            return true;
        }catch(Throwable failure){forget(binding);fail("refresh",failure);return false;}finally{b.applying=false;}
    }
    private static void rollback(Bound b,Object binding,Object model,String title,String credit)throws Exception{
        if(current(b,binding,model)==null)return;
        if(Objects.equals(b.c.titleProperty.get(binding),b.lastTitle)){b.lastTitle=title;b.c.setVariable.invoke(binding,420,title);}
        if(Objects.equals(b.c.creditProperty.get(binding),b.lastCredit)){b.lastCredit=credit;b.c.setVariable.invoke(binding,402,credit);}
    }

    static void refreshAttached(){
        if(contract==null||Looper.getMainLooper()==null)return;serial.incrementAndGet();schedule();
    }
    private static void schedule(){
        if(!posted.compareAndSet(false,true))return;
        Runnable action=()->{long requested=serial.get();try{prune();for(Bound b:new ArrayList<>(rows))apply(b,requested);}finally{posted.set(false);if(requested!=serial.get())schedule();}};
        if(main())action.run();else if(!new Handler(Looper.getMainLooper()).post(action))posted.set(false);
    }
    /** True grants only omission of this refresh's forced model rebuild. Every
     * visible child must already have an independently current owned binding. */
    static boolean canRefreshPageInPlace(Object controller,Object adapter,List<View> visibleRecyclers){
        Contract c=contract;if(c==null||!main()||!ContentLanguageRuntime.isAuditedHost()||controller==null||controller.getClass()!=c.controller
                ||adapter==null||adapter.getClass()!=c.adapter||visibleRecyclers==null)return false;
        try{
            if(c.adapterController.get(adapter)!=controller||c.getControllerAdapter.invoke(controller)!=adapter)return false;
            int covered=0;IdentityHashMap<View,Bound> checked=new IdentityHashMap<>();
            for(View recycler:visibleRecyclers){
                if(!visible(recycler)||!c.recycler.isInstance(recycler)||c.getAdapter.invoke(recycler)!=adapter)continue;
                int children=(Integer)c.childCount.invoke(recycler);if(children>MAX_CHILDREN)return false;
                for(int i=0;i<children;i++){
                    Object value=c.childAt.invoke(recycler,i);if(!(value instanceof View))return false;View child=(View)value;if(!visible(child))continue;
                    Bound b=findRoot(child);if(b==null||!apply(b,serial.get()))return false;
                    Slot slot=current(b,b.binding.get(),b.model.get());
                    if(slot==null||slot.controller!=controller||slot.adapter!=adapter||slot.recycler!=recycler||!owned(b,b.binding.get())
                            ||!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(b.identity))return false;
                    checked.put(child,b);covered++;
                }
            }
            // A later row's lookup can invoke host callbacks. Recheck the whole
            // visible coverage before granting omission of the page rebuild.
            int currentCount=0;
            for(View recycler:visibleRecyclers){
                if(!visible(recycler)||!c.recycler.isInstance(recycler)||c.getAdapter.invoke(recycler)!=adapter)continue;
                int children=(Integer)c.childCount.invoke(recycler);if(children>MAX_CHILDREN)return false;
                for(int i=0;i<children;i++){
                    Object value=c.childAt.invoke(recycler,i);if(!(value instanceof View))return false;View child=(View)value;if(!visible(child))continue;
                    Bound b=checked.get(child);if(b==null)return false;Slot slot=current(b,b.binding.get(),b.model.get());
                    if(slot==null||slot.controller!=controller||slot.adapter!=adapter||slot.recycler!=recycler||!owned(b,b.binding.get())
                            ||!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(b.identity))return false;
                    currentCount++;
                }
            }
            return covered>0&&currentCount==covered&&c.getControllerAdapter.invoke(controller)==adapter&&c.adapterController.get(adapter)==controller;
        }catch(Throwable failure){fail("page_guard",failure);return false;}
    }
    private static boolean main(){return Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static boolean visible(View view){return view!=null&&view.isAttachedToWindow()&&view.isShown()&&view.getWindowVisibility()==View.VISIBLE&&view.getGlobalVisibleRect(new Rect());}
    private static Class<?> type(ClassLoader loader,String name)throws Exception{return Class.forName(name,false,loader);}
    private static Field field(Class<?> owner,String name,Class<?> value,boolean immutable)throws Exception{
        Field f=owner.getDeclaredField(name);if(f.getType()!=value||Modifier.isStatic(f.getModifiers())||immutable&&!Modifier.isFinal(f.getModifiers()))throw new IllegalStateException("Paged row field contract");f.setAccessible(true);return f;
    }
    private static Method method(Class<?> owner,String name,Class<?> result,boolean isStatic,Class<?>...parameters)throws Exception{
        Method m=owner.getMethod(name,parameters);if(m.getReturnType()!=result||Modifier.isStatic(m.getModifiers())!=isStatic)throw new IllegalStateException("Paged row method contract");m.setAccessible(true);return m;
    }
    private static void fail(String stage,Throwable failure){
        Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;
        if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;
        ContentLanguageTrace.failure("paged_row_"+stage,cause);
    }
}
