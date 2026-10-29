package cn.cxits.amenhancer;

import android.os.Looper;
import android.view.View;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Exact 6.5.3 Album editorial bindings. The original HTML is kept in the host
 * model; its own data binding parses the verified official replacement. */
final class ContentLanguageAlbumEditorialDisplayHooks {
    private static final String MUSIC="com.apple.android.music.",BOUND="amh.album.editorial.binding",SCOPE="amh.album.editorial.scope",OPEN="amh.album.editorial.open";
    private static final int LIMIT=96,VARIABLE=287;
    private static final List<Bound> bindings=new ArrayList<>();
    private static final ThreadLocal<Popup> popup=new ThreadLocal<>();
    private static Method notes,standard;
    private static Field controllerAlbum,pageController;
    private static Class<?> controllerType,albumType,pageType;
    private static boolean attempted;
    private static volatile boolean ready;
    private static int installed;
    private ContentLanguageAlbumEditorialDisplayHooks(){}
    private static final class Layout {
        final Class<?> concrete;final Field property,root;final Method set,execute;
        Layout(ClassLoader loader,String name,String base)throws Exception{
            concrete=type(loader,name);Class<?> parent=type(loader,base),data=type(loader,"androidx.databinding.ViewDataBinding");
            if(concrete.getSuperclass()!=parent||!data.isAssignableFrom(parent))throw new IllegalStateException("Unsupported album editorial binding ancestry");
            property=field(parent,"s0",String.class);root=field(data,"d",View.class);
            set=method(concrete,"h0",boolean.class,false,int.class,Object.class);execute=method(concrete,"l",void.class,false);
        }
    }
    private static final class Contract {
        final Class<?> base,concrete,alternate,callback;final Field frozen,direct,controller,bound,callbackOwner,callbackController;
        final Method full,diff;final Layout[] layouts;
        Contract(ClassLoader loader,boolean motion,Layout...layouts)throws Exception{
            base=type(loader,MUSIC+(motion?"z":"y"));
            concrete=type(loader,MUSIC+"collection.mediaapi.controller.AlbumPageController$"+(motion?"d":"c"));
            alternate=motion?null:base;
            if(concrete.getSuperclass()!=base||!type(loader,"com.airbnb.epoxy.w").isAssignableFrom(base))throw new IllegalStateException("Unsupported album editorial model ancestry");
            frozen=field(base,"Q",String.class);direct=field(concrete,motion?"c0":"a0",albumType);
            controller=field(concrete,motion?"b0":"Z",controllerType);
            callback=type(loader,motion?"k6.q":"k6.r");bound=field(base,"k",type(loader,"com.airbnb.epoxy.b0"));
            callbackOwner=field(callback,"b",albumType);callbackController=field(callback,"a",controllerType);
            Class<?> data=type(loader,"androidx.databinding.ViewDataBinding");
            full=method(base,"J",void.class,false,data);diff=method(base,"K",void.class,false,type(loader,"com.airbnb.epoxy.w"),data);
            this.layouts=layouts;
        }
        Ownership owner(Object model)throws Exception{
            if(model==null||(model.getClass()!=concrete&&model.getClass()!=alternate))return null;
            Object listener=bound.get(model);if(listener==null||listener.getClass()!=callback)return null;
            Object owner=callbackOwner.get(listener),control=callbackController.get(listener);
            if(owner==null||control==null||control.getClass()!=controllerType||!albumType.isInstance(owner)
                    ||controllerAlbum.get(control)!=owner)return null;
            if(model.getClass()==concrete&&(direct.get(model)!=owner||controller.get(model)!=control))return null;
            return new Ownership(owner,control);
        }
        Layout layout(Object value){for(Layout layout:layouts)if(value!=null&&value.getClass()==layout.concrete)return layout;return null;}
    }
    private static final class Ownership {final Object owner,controller;Ownership(Object owner,Object controller){this.owner=owner;this.controller=controller;}}
    private static final class Bound {
        final WeakReference<Object> binding,model,owner,controller;
        final Contract contract;final Layout layout;final String frozen;
        final ContentLanguageDisplayHooks.EditorialSnapshot anchor;
        boolean owned;String last;
        Bound(Object binding,Object model,Ownership owner,Contract contract,Layout layout,String frozen,ContentLanguageDisplayHooks.EditorialSnapshot anchor){
            this.binding=new WeakReference<>(binding);this.model=new WeakReference<>(model);this.owner=new WeakReference<>(owner.owner);this.controller=new WeakReference<>(owner.controller);
            this.contract=contract;this.layout=layout;this.frozen=frozen;this.anchor=anchor;
        }
        void inherit(Bound prior)throws Exception{
            if(prior!=null&&prior.owned&&binding.get()==prior.binding.get()&&contract==prior.contract&&layout==prior.layout
                    &&owner.get()==prior.owner.get()&&controller.get()==prior.controller.get()
                    &&ContentLanguageDisplayHooks.sameEditorialOwner(prior.anchor,anchor)&&unchanged(prior)&&unchanged(this)
                    &&Objects.equals(layout.property.get(binding.get()),prior.last)){owned=true;last=prior.last;}
        }
    }
    private static final class Popup {
        final Object controller,owner,page;final ContentLanguageDisplayHooks.EditorialSnapshot anchor;
        Popup(Object controller,Object owner,Object page,ContentLanguageDisplayHooks.EditorialSnapshot anchor){this.controller=controller;this.owner=owner;this.page=page;this.anchor=anchor;}
    }
    static synchronized void installVerified653(ClassLoader loader){
        if(attempted)return;attempted=true;
        try{
            controllerType=type(loader,MUSIC+"collection.mediaapi.controller.AlbumPageController");albumType=type(loader,MUSIC+"mediaapi.models.Album");pageType=type(loader,"k6.x");
            controllerAlbum=field(controllerType,"album",albumType);pageController=field(controllerType,"albumPageViewController",pageType);
            Class<?> attributes=type(loader,MUSIC+"mediaapi.models.internals.Attributes"),document=type(loader,MUSIC+"mediaapi.models.internals.EditorialNotes");
            notes=method(attributes,"getEditorialNotes",document,false);standard=method(document,"getStandard",String.class,false);
            Layout narrow=new Layout(loader,"n7.X3","n7.W3"),wide=new Layout(loader,"n7.Y3","n7.W3"),motion=new Layout(loader,"n7.a4","n7.Z3");
            Contract[] contracts={new Contract(loader,false,narrow,wide),new Contract(loader,true,motion)};
            Method open=method(pageType,"I0",void.class,false,String.class,String.class);
            Method staticMore=method(controllerType,"buildHeaderModelInternal$lambda$41$lambda$38$lambda$37$lambda$35",void.class,true,controllerType,albumType,View.class);
            Method motionMore=method(controllerType,"buildHeaderModelInternal$lambda$18$lambda$15$lambda$14$lambda$12",void.class,true,controllerType,albumType,View.class);
            for(Contract contract:contracts){bind(contract.full,contract,0);bind(contract.diff,contract,1);for(Layout layout:contract.layouts)execute(layout);}
            popupScope(staticMore);popupScope(motionMore);popupOpen(open);ready=true;
            ContentLanguageAlbumEditorialDialogHooks.installVerified653(loader,notes,standard,controllerAlbum,pageController);
            ContentLanguageTrace.event("CONTENT_EDITORIAL_CONTRACT","stage","installed","count",Integer.toString(installed),"visual_verified","false");
        }catch(Throwable failure){fail("contract",failure);}
    }
    private static void bind(Method method,Contract contract,int argument){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                Object binding=p.args[argument];if(binding==null)return;
                synchronized(bindings){
                    Bound prior=forget(binding);if(!usable())return;
                    try{
                        Layout layout=contract.layout(binding);Ownership owner=contract.owner(p.thisObject);
                        if(layout==null||owner==null)return;
                        ContentLanguageDisplayHooks.EditorialSnapshot anchor=ContentLanguageDisplayHooks.captureEditorialSnapshot(owner.owner,notes,standard);
                        if(anchor==null)return;String frozen=(String)contract.frozen.get(p.thisObject);
                        if(!Objects.equals(frozen,anchor.original)&&!Objects.equals(frozen,anchor.value)){trace("rejected","FROZEN_DOCUMENT_MISMATCH");return;}
                        Bound next=new Bound(binding,p.thisObject,owner,contract,layout,frozen,anchor);next.inherit(prior);p.setObjectExtra(BOUND,next);
                    }catch(Throwable failure){fail("bind_capture",failure);}
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                Object value=p.getObjectExtra(BOUND);if(!(value instanceof Bound))return;Bound next=(Bound)value;Object binding=next.binding.get();if(binding==null)return;
                synchronized(bindings){
                    if(p.hasThrowable()||!usable()){forget(binding);return;}
                    try{next.inherit(find(binding));forget(binding);if(bindings.size()>=LIMIT)bindings.remove(0);bindings.add(next);apply(next,false);}
                    catch(Throwable failure){forget(binding);fail("bind_complete",failure);}
                }
            }
        });installed++;
    }
    private static void execute(Layout layout){
        XposedBridge.hookMethod(layout.execute,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){synchronized(bindings){Bound item=find(p.thisObject);if(item!=null)apply(item,false);}}
            @Override protected void afterHookedMethod(MethodHookParam p){synchronized(bindings){if(p.hasThrowable()){forget(p.thisObject);return;}Bound item=find(p.thisObject);if(item!=null)apply(item,false);}}
        });installed++;
    }
    private static void apply(Bound item,boolean attachedOnly){
        Object binding=item.binding.get();if(binding==null||!usable())return;
        try{
            View root=(View)item.layout.root.get(binding);if(root==null||attachedOnly&&(!root.isAttachedToWindow()||!root.isShown()))return;
            if(find(binding)!=item||!unchanged(item)){forget(binding);trace("rejected","OWNER_OR_MODEL_CHANGED");return;}
            ContentLanguageDisplayHooks.EditorialSnapshot now=ContentLanguageDisplayHooks.captureEditorialSnapshot(item.owner.get(),notes,standard);
            if(!ContentLanguageDisplayHooks.sameEditorialOwner(item.anchor,now)){forget(binding);trace("rejected","DOCUMENT_OR_BASELINE_CHANGED");return;}
            String property=(String)item.layout.property.get(binding);
            if(!Objects.equals(property,item.frozen)&&!(item.owned&&Objects.equals(property,item.last))){forget(binding);trace("rejected","BINDING_PROPERTY_CHANGED");return;}
            if(!ContentLanguageDisplayHooks.isEditorialSnapshotCurrent(now)||!unchanged(item))return;
            boolean changed=!Objects.equals(property,now.value);
            if(changed&&!Boolean.TRUE.equals(item.layout.set.invoke(binding,VARIABLE,now.value)))throw new IllegalStateException("Editorial variable rejected");
            item.last=now.value;item.owned=true;
            if(!ContentLanguageDisplayHooks.isEditorialSnapshotCurrent(now)){
                if(find(binding)==item&&unchanged(item)&&Objects.equals(item.layout.property.get(binding),item.last)){
                    item.last=now.original;item.layout.set.invoke(binding,VARIABLE,now.original);
                }
                trace("rejected","GENERATION_CHANGED_DURING_BIND");return;
            }
            trace("applied",changed?"HOST_EDITORIAL_BINDING":"UNCHANGED");
        }catch(Throwable failure){forget(binding);fail("apply",failure);}
    }
    private static boolean unchanged(Bound item)throws Exception{
        Object model=item.model.get();Ownership owner=item.contract.owner(model);
        return owner!=null&&owner.owner==item.owner.get()&&owner.controller==item.controller.get()&&Objects.equals(item.contract.frozen.get(model),item.frozen);
    }
    private static void popupScope(Method method){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                p.setObjectExtra(SCOPE,popup.get());popup.remove();if(!usable()||!ContentLanguageDisplayHooks.renderAttributeAccessAllowed())return;
                try{
                    Object control=p.args[0],owner=p.args[1];
                    if(control==null||control.getClass()!=controllerType||owner==null||!albumType.isInstance(owner)||controllerAlbum.get(control)!=owner)return;
                    Object page=pageController.get(control);if(page==null||page.getClass()!=pageType)return;
                    ContentLanguageDisplayHooks.EditorialSnapshot anchor=ContentLanguageDisplayHooks.captureEditorialSnapshot(owner,notes,standard);
                    if(anchor!=null&&ContentLanguageDisplayHooks.isEditorialSnapshotCurrent(anchor))popup.set(new Popup(control,owner,page,anchor));
                }catch(Throwable failure){fail("popup_scope",failure);}
            }
            @Override protected void afterHookedMethod(MethodHookParam p){Object previous=p.getObjectExtra(SCOPE);if(previous instanceof Popup)popup.set((Popup)previous);else popup.remove();}
        });installed++;
    }
    private static void popupOpen(Method method){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                p.setObjectExtra(OPEN,ContentLanguageAlbumEditorialDialogHooks.suspend());
                Popup captured=popup.get();if(captured==null||captured.page!=p.thisObject||!usable()||!ContentLanguageDisplayHooks.renderAttributeAccessAllowed())return;
                try{
                    if(controllerAlbum.get(captured.controller)!=captured.owner||pageController.get(captured.controller)!=captured.page)return;
                    ContentLanguageDisplayHooks.EditorialSnapshot now=ContentLanguageDisplayHooks.captureEditorialSnapshot(captured.owner,notes,standard);
                    if(!ContentLanguageDisplayHooks.sameEditorialOwner(captured.anchor,now)||!ContentLanguageDisplayHooks.isEditorialSnapshotCurrent(now)
                            ||!Objects.equals(p.args[1],now.original)
                            ||!Objects.equals(p.args[0],now.originalTitle)&&!Objects.equals(p.args[0],now.title))return;
                    // Persisted Fragment arguments keep source values. The exact
                    // dialog receives a scoped owner separately and renders the
                    // current projection only in its own attached controls.
                    p.args[0]=now.originalTitle;
                    ContentLanguageAlbumEditorialDialogHooks.begin(captured.controller,captured.owner,captured.page,now);
                    trace("popup","OWNER_CAPTURED_ORIGINAL_ARGUMENTS");
                }catch(Throwable failure){fail("popup_open",failure);}
            }
            @Override protected void afterHookedMethod(MethodHookParam p){ContentLanguageAlbumEditorialDialogHooks.finish(p.getObjectExtra(OPEN),p.hasThrowable());}
        });installed++;
    }
    static void refreshAttached(){ContentLanguageAlbumEditorialDialogHooks.refreshAttached();if(!usable())return;synchronized(bindings){for(Bound item:new ArrayList<>(bindings))apply(item,true);}}
    static String diagnostics(){synchronized(bindings){return "contracts="+installed+" bindings="+bindings.size();}}
    private static Bound find(Object binding){for(int n=bindings.size()-1;n>=0;n--){Bound item=bindings.get(n);Object value=item.binding.get();if(value==null||item.model.get()==null||item.owner.get()==null)bindings.remove(n);else if(value==binding)return item;}return null;}
    private static Bound forget(Object binding){Bound found=find(binding);if(found!=null)bindings.remove(found);return found;}
    private static boolean usable(){return ready&&ContentLanguageRuntime.isAuditedHost()&&Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static void trace(String stage,String reason){ContentLanguageTrace.event("CONTENT_EDITORIAL_BIND","stage",stage,"reason",reason,"field","editorial","visual_verified","false");}
    private static Class<?> type(ClassLoader loader,String name)throws ClassNotFoundException{return Class.forName(name,false,loader);}
    private static Field field(Class<?> owner,String name,Class<?> type)throws Exception{Field field=owner.getDeclaredField(name);if(field.getType()!=type||Modifier.isStatic(field.getModifiers()))throw new IllegalStateException("Unsupported editorial field");field.setAccessible(true);return field;}
    private static Method method(Class<?> owner,String name,Class<?> result,boolean isStatic,Class<?>...parameters)throws Exception{Method method=owner.getDeclaredMethod(name,parameters);if(method.getReturnType()!=result||Modifier.isStatic(method.getModifiers())!=isStatic||Modifier.isAbstract(method.getModifiers()))throw new IllegalStateException("Unsupported editorial method");method.setAccessible(true);return method;}
    private static void fail(String stage,Throwable failure){Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;ContentLanguageTrace.failure("editorial_"+stage,cause);}
}
