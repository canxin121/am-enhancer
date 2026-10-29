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

/** Official artist descriptions through the host's own rich-text binding.
 * Model ownership is captured during the exact addAboutSection -> add(model)
 * call, never guessed from equal strings or a controller's later current item.
 * No model fields, Epoxy hashes, playback state or setData arguments are changed. */
final class ContentLanguageBiographyDisplayHooks {
    private static final String MUSIC="com.apple.android.music.";
    private static final String CAPTURE="amh.biography.capture", ADDED="amh.biography.added", BOUND="amh.biography.bound";
    private static final Object lock=new Object();
    private static final int MAX_MODELS=128, MAX_BINDINGS=64;
    private static final List<Origin> models=new ArrayList<>();
    private static final List<Bound> bindings=new ArrayList<>();
    private static final ThreadLocal<Capture> capture=new ThreadLocal<>();
    private static Method currentData, biography;
    private static Class<?> controllerClass, artistClass;
    private static Contract[] contracts;
    private static boolean attempted;
    private static volatile boolean ready;
    private static int installed;

    private ContentLanguageBiographyDisplayHooks(){}

    private static final class Contract {
        final Class<?> model,binding;
        final Field frozen,property,root;
        final Method full,diff,setVariable,execute;
        Contract(ClassLoader loader,String modelName,String bindingName,String baseName,String description)throws Exception {
            model=type(loader,modelName);binding=type(loader,bindingName);
            Class<?> base=type(loader,baseName),data=type(loader,"androidx.databinding.ViewDataBinding");
            if(!base.isAssignableFrom(binding)||!data.isAssignableFrom(base)
                    ||!type(loader,"com.airbnb.epoxy.w").isAssignableFrom(model))throw new IllegalStateException("Unsupported biography ancestry");
            frozen=field(model,"x",String.class);property=field(base,description,String.class);root=field(data,"d",View.class);
            full=method(model,"J",void.class,data);diff=method(model,"K",void.class,type(loader,"com.airbnb.epoxy.w"),data);
            setVariable=method(binding,"h0",boolean.class,int.class,Object.class);execute=method(binding,"l",void.class);
        }
    }
    private static final class Capture {
        final Object controller,owner;
        final ContentLanguageDisplayHooks.BiographySnapshot anchor;
        final List<Origin> added=new ArrayList<>();
        Capture(Object controller,Object owner,ContentLanguageDisplayHooks.BiographySnapshot anchor){this.controller=controller;this.owner=owner;this.anchor=anchor;}
    }
    private static final class Origin {
        final WeakReference<Object> model,controller,owner;
        final Contract contract;
        final String frozen;
        final ContentLanguageDisplayHooks.BiographySnapshot anchor;
        Origin(Object model,Capture captured,Contract contract,String frozen,ContentLanguageDisplayHooks.BiographySnapshot anchor){
            this.model=new WeakReference<>(model);controller=new WeakReference<>(captured.controller);owner=new WeakReference<>(captured.owner);
            this.contract=contract;this.frozen=frozen;this.anchor=anchor;
        }
    }
    private static final class Bound {
        final WeakReference<Object> binding;
        final Origin origin;
        boolean owned;
        String last;
        Bound(Object binding,Origin origin){this.binding=new WeakReference<>(binding);this.origin=origin;}
        void inherit(Bound prior){
            if(prior==null||!prior.owned||binding.get()!=prior.binding.get())return;
            try{
                Object current=binding.get();
                if(current==null||origin.contract!=prior.origin.contract
                        ||origin.controller.get()!=prior.origin.controller.get()||origin.owner.get()!=prior.origin.owner.get()
                        ||!ContentLanguageDisplayHooks.sameBiographyOwner(prior.origin.anchor,origin.anchor)
                        ||!unchanged(prior.origin)||!unchanged(origin)
                        ||!Objects.equals(origin.contract.property.get(current),prior.last))return;
                // A diff rebuild may replace the immutable model without writing
                // an unchanged description. Carry only this binding's exact last
                // write across that same owner/raw-document proof; the next apply
                // still obtains a fresh language snapshot, including withdrawal.
                owned=true;last=prior.last;
            }catch(Throwable failure){fail("bind_inherit",failure);}
        }
    }

    static synchronized void installVerified653(ClassLoader loader){
        if(attempted)return;attempted=true;
        try{
            controllerClass=type(loader,MUSIC+"profiles.ArtistEpoxyController");artistClass=type(loader,MUSIC+"mediaapi.models.Artist");
            Class<?> base=type(loader,MUSIC+"profiles.BaseProfileEpoxyController"),entity=type(loader,MUSIC+"mediaapi.models.MediaEntity");
            if(!base.isAssignableFrom(controllerClass))throw new IllegalStateException("Unsupported biography controller");
            currentData=method(base,"getCurrentData",entity);
            biography=method(type(loader,MUSIC+"mediaapi.models.internals.Attributes"),"getArtistBio",String.class);
            contracts=new Contract[]{
                new Contract(loader,MUSIC+"f","n7.b","n7.a","W"),
                new Contract(loader,MUSIC+"g","n7.d","n7.c","V")
            };
            Method about=method(controllerClass,"addAboutSection",void.class);
            Method add=method(type(loader,"com.airbnb.epoxy.r"),"add",void.class,type(loader,"com.airbnb.epoxy.w"));
            // Validate every descriptor before installing any hook in this profile.
            installCapture(about,add);
            for(Contract c:contracts){installBind(c.full,c,0);installBind(c.diff,c,1);installExecute(c);}
            ready=true;
            ContentLanguageTrace.event("CONTENT_BIOGRAPHY_CONTRACT","stage","installed","count",Integer.toString(installed),"visual_verified","false");
        }catch(Throwable failure){fail("contract",failure);}
    }

    private static void installCapture(Method about,Method add){
        XposedBridge.hookMethod(about,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                p.setObjectExtra(CAPTURE,capture.get());capture.remove();
                if(!captureAllowed()||p.thisObject.getClass()!=controllerClass)return;
                try{
                    Object owner=currentData.invoke(p.thisObject);
                    if(!artistClass.isInstance(owner))return;
                    ContentLanguageDisplayHooks.BiographySnapshot anchor=ContentLanguageDisplayHooks.captureBiographySnapshot(owner,biography);
                    if(anchor!=null)capture.set(new Capture(p.thisObject,owner,anchor));
                }catch(Throwable failure){fail("capture",failure);}
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                Capture completed=capture.get();
                if(p.hasThrowable()&&completed!=null)synchronized(lock){for(Origin origin:completed.added)models.remove(origin);}
                Object prior=p.getObjectExtra(CAPTURE);if(prior instanceof Capture)capture.set((Capture)prior);else capture.remove();
            }
        });installed++;
        XposedBridge.hookMethod(add,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                Capture current=capture.get();
                if(current==null||current.controller!=p.thisObject||!captureAllowed()||p.args.length!=1)return;
                try{
                    Contract contract=contract(p.args[0]);
                    if(contract==null||currentData.invoke(p.thisObject)!=current.owner)return;
                    ContentLanguageDisplayHooks.BiographySnapshot now=ContentLanguageDisplayHooks.captureBiographySnapshot(current.owner,biography);
                    if(!ContentLanguageDisplayHooks.sameBiographyOwner(current.anchor,now)||!ContentLanguageDisplayHooks.isBiographySnapshotCurrent(now))return;
                    String frozen=(String)contract.frozen.get(p.args[0]);
                    if(!Objects.equals(frozen,now.original)&&!Objects.equals(frozen,now.value)){trace("rejected","FROZEN_DOCUMENT_MISMATCH");return;}
                    p.setObjectExtra(ADDED,new Origin(p.args[0],current,contract,frozen,now));
                }catch(Throwable failure){fail("model_capture",failure);}
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                Object value=p.getObjectExtra(ADDED);if(p.hasThrowable()||!(value instanceof Origin))return;
                Origin origin=(Origin)value;Capture current=capture.get();
                synchronized(lock){
                    try{
                        if(current==null||!unchanged(origin)||!ContentLanguageDisplayHooks.isBiographySnapshotCurrent(origin.anchor))return;
                        Origin prior=findModel(origin.model.get());if(prior!=null)models.remove(prior);
                        if(models.size()>=MAX_MODELS)models.remove(0);models.add(origin);current.added.add(origin);
                    }catch(Throwable failure){fail("model_added",failure);}
                }
            }
        });installed++;
    }
    private static void installBind(Method method,Contract contract,int index){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                Object binding=p.args[index];if(binding==null)return;
                synchronized(lock){
                    Bound prior=forget(binding);Origin origin=findModel(p.thisObject);
                    if(!uiAllowed()||binding.getClass()!=contract.binding||origin==null||origin.contract!=contract)return;
                    try{
                        if(!unchanged(origin))return;
                        Bound next=new Bound(binding,origin);next.inherit(prior);p.setObjectExtra(BOUND,next);
                    }catch(Throwable failure){fail("bind_capture",failure);}
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                Object value=p.getObjectExtra(BOUND);if(!(value instanceof Bound))return;
                Bound next=(Bound)value;Object binding=next.binding.get();if(binding==null)return;
                synchronized(lock){
                    if(p.hasThrowable()||!uiAllowed()){forget(binding);return;}
                    // A diff binder may call the full binder. Retain only the
                    // ownership already established by that same nested origin.
                    next.inherit(findBinding(binding));forget(binding);
                    if(bindings.size()>=MAX_BINDINGS)bindings.remove(0);bindings.add(next);apply(next,false);
                }
            }
        });installed++;
    }
    private static void installExecute(Contract contract){
        XposedBridge.hookMethod(contract.execute,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){synchronized(lock){Bound item=findBinding(p.thisObject);if(item!=null)apply(item,false);}}
            @Override protected void afterHookedMethod(MethodHookParam p){synchronized(lock){if(p.hasThrowable()){forget(p.thisObject);return;}Bound item=findBinding(p.thisObject);if(item!=null)apply(item,false);}}
        });installed++;
    }
    private static void apply(Bound item,boolean attachedOnly){
        Object binding=item.binding.get();if(binding==null||!uiAllowed())return;
        Origin origin=item.origin;Contract contract=origin.contract;
        try{
            View root=(View)contract.root.get(binding);
            if(root==null||(attachedOnly&&(!root.isAttachedToWindow()||!root.isShown())))return;
            if(findBinding(binding)!=item||findModel(origin.model.get())!=origin||!unchanged(origin)){forget(binding);trace("rejected","OWNER_OR_MODEL_CHANGED");return;}
            ContentLanguageDisplayHooks.BiographySnapshot now=ContentLanguageDisplayHooks.captureBiographySnapshot(origin.owner.get(),biography);
            if(!ContentLanguageDisplayHooks.sameBiographyOwner(origin.anchor,now)){forget(binding);trace("rejected","DOCUMENT_OR_BASELINE_CHANGED");return;}
            String property=(String)contract.property.get(binding);
            if(!Objects.equals(property,origin.frozen)&&!(item.owned&&Objects.equals(property,item.last))){forget(binding);trace("rejected","BINDING_PROPERTY_CHANGED");return;}
            if(!ContentLanguageDisplayHooks.isBiographySnapshotCurrent(now)||!unchanged(origin))return;
            boolean changed=!Objects.equals(property,now.value);
            if(changed&&!Boolean.TRUE.equals(contract.setVariable.invoke(binding,100,now.value)))throw new IllegalStateException("Biography variable rejected");
            item.owned=true;item.last=now.value;
            if(!ContentLanguageDisplayHooks.isBiographySnapshotCurrent(now)){
                // Withdraw only a property still owned by this exact binding.
                if(findBinding(binding)==item&&unchanged(origin)&&Objects.equals(contract.property.get(binding),item.last)){
                    item.last=now.original;contract.setVariable.invoke(binding,100,now.original);
                }
                trace("rejected","GENERATION_CHANGED_DURING_BIND");return;
            }
            trace("applied",changed?"HOST_DESCRIPTION_BINDING":"UNCHANGED");
        }catch(Throwable failure){forget(binding);fail("apply",failure);}
    }
    static void refreshAttached(){if(!uiAllowed())return;synchronized(lock){for(Bound item:new ArrayList<>(bindings))apply(item,true);}}
    static String diagnostics(){synchronized(lock){return "contracts="+installed+" models="+models.size()+" bindings="+bindings.size();}}
    private static Contract contract(Object model){if(model!=null)for(Contract item:contracts)if(model.getClass()==item.model)return item;return null;}
    private static boolean unchanged(Origin origin)throws Exception{
        Object model=origin.model.get(),controller=origin.controller.get(),owner=origin.owner.get();
        return model!=null&&controller!=null&&owner!=null&&model.getClass()==origin.contract.model
            &&controller.getClass()==controllerClass&&currentData.invoke(controller)==owner&&Objects.equals(origin.contract.frozen.get(model),origin.frozen);
    }
    private static Origin findModel(Object model){for(int i=models.size()-1;i>=0;i--){Origin item=models.get(i);Object present=item.model.get();if(present==null||item.controller.get()==null)models.remove(i);else if(present==model)return item;}return null;}
    private static Bound findBinding(Object binding){for(int i=bindings.size()-1;i>=0;i--){Bound item=bindings.get(i);Object present=item.binding.get();if(present==null)bindings.remove(i);else if(present==binding)return item;}return null;}
    private static Bound forget(Object binding){Bound item=findBinding(binding);if(item!=null)bindings.remove(item);return item;}
    private static boolean captureAllowed(){return ready&&Looper.getMainLooper()!=null&&ContentLanguageRuntime.isAuditedHost()&&ContentLanguageDisplayHooks.renderAttributeAccessAllowed()
        &&(Looper.myLooper()==Looper.getMainLooper()||ContentLanguageRenderHooks.isActive());}
    private static boolean uiAllowed(){return ready&&ContentLanguageRuntime.isAuditedHost()&&Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static void trace(String stage,String reason){ContentLanguageTrace.event("CONTENT_BIOGRAPHY_BIND","stage",stage,"reason",reason,"field","biography","visual_verified","false");}
    private static Class<?> type(ClassLoader loader,String name)throws ClassNotFoundException{return Class.forName(name,false,loader);}
    private static Field field(Class<?> owner,String name,Class<?> type)throws Exception{Field field=owner.getDeclaredField(name);if(field.getType()!=type||Modifier.isStatic(field.getModifiers()))throw new IllegalStateException("Unsupported biography field");field.setAccessible(true);return field;}
    private static Method method(Class<?> owner,String name,Class<?> result,Class<?>...arguments)throws Exception{Method method=owner.getDeclaredMethod(name,arguments);if(method.getReturnType()!=result||Modifier.isStatic(method.getModifiers())||Modifier.isAbstract(method.getModifiers()))throw new IllegalStateException("Unsupported biography method");method.setAccessible(true);return method;}
    private static void fail(String stage,Throwable failure){Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;
        if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;ContentLanguageTrace.failure("biography_"+stage,cause);}
}
