package cn.cxits.amenhancer;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Apple Music 6.5.3 resource-backed header bindings. The model and its hashes are
 * never modified. Concrete binding executions may write only their audited name
 * controls, after current identity, whole baseline and display generation checks.
 * No TextView hook, old setData replay, page-result re-emission or audio action.
 */
final class ContentLanguageHeaderDisplayHooks {
    private static final String MUSIC="com.apple.android.music.";
    private static final String EXTRA="amh.content.header.binding";
    private static final int MAX_MODELS=96,MAX_BINDINGS=96;
    private static final List<ModelOrigin> models=new ArrayList<>();
    private static final List<BoundHeader> bindings=new ArrayList<>();
    private static final AtomicLong applications=new AtomicLong();
    private static boolean attempted;
    private static volatile boolean ready;
    private static int installed;
    private ContentLanguageHeaderDisplayHooks(){}

    private static final class Layout {
        final Class<?> implementation;
        final Field titleProperty,artistProperty,titleView,artistView,root;
        final Method execute;
        Layout(ClassLoader loader,String implementation,String base,String titleProperty,String artistProperty,
                String titleView,String artistView)throws Exception {
            this.implementation=type(loader,implementation);
            Class<?> parent=type(loader,base),text=type(loader,MUSIC+"common.views.CustomTextView");
            if(!parent.isAssignableFrom(this.implementation)||!TextView.class.isAssignableFrom(text))
                throw new IllegalStateException("Unsupported header binding ancestry");
            this.titleProperty=field(parent,titleProperty,String.class);
            this.artistProperty=artistProperty==null?null:field(parent,artistProperty,String.class);
            this.titleView=field(parent,titleView,text);
            this.artistView=artistView==null?null:field(parent,artistView,text);
            root=field(type(loader,"androidx.databinding.ViewDataBinding"),"d",View.class);
            execute=method(this.implementation,"l");
        }
        boolean properties(Object binding,ModelOrigin origin)throws Exception {
            return implementation==binding.getClass()
                && Objects.equals(titleProperty.get(binding),origin.title)
                && (artistProperty==null||Objects.equals(artistProperty.get(binding),origin.artist));
        }
    }
    private static final class Contract {
        final String name;
        final Class<?> base,concrete,controller,callback,concreteSubclass;
        final Field title,artist,owner,controllerOwner,boundCallback,callbackOwner,callbackController;
        final Field subclassOwner,subclassController;
        final Layout[] layouts;
        Contract(ClassLoader loader,String name,String base,String concrete,String controller,
                String title,String artist,String owner,String controllerOwner,String callback,Layout...layouts)throws Exception {
            this.name=name;this.base=type(loader,base);this.concrete=type(loader,concrete);this.controller=type(loader,controller);
            if(!this.base.isAssignableFrom(this.concrete))throw new IllegalStateException("Unsupported header model ancestry");
            this.title=field(this.base,title,String.class);this.artist=artist==null?null:field(this.base,artist,String.class);
            Class<?> entity=type(loader,MUSIC+"mediaapi.models."+(name.equals("artist")?"MediaEntity":"Album"));
            this.owner=owner==null?null:field(this.concrete,owner,entity);
            this.controllerOwner=controllerOwner==null?null:field(this.concrete,controllerOwner,this.controller);
            this.callback=callback==null?null:type(loader,callback);
            if(this.callback!=null){
                boundCallback=field(this.base,"k",type(loader,"com.airbnb.epoxy.b0"));
                callbackOwner=field(this.callback,"b",entity);
                callbackController=field(this.callback,"a",this.controller);
            }else{boundCallback=null;callbackOwner=null;callbackController=null;}
            if(name.equals("album_static")){
                concreteSubclass=type(loader,MUSIC+"collection.mediaapi.controller.AlbumPageController$c");
                if(concreteSubclass.getSuperclass()!=this.concrete)throw new IllegalStateException("Unsupported concrete album header ancestry");
                subclassOwner=field(concreteSubclass,"a0",entity);subclassController=field(concreteSubclass,"Z",this.controller);
            }else{concreteSubclass=null;subclassOwner=null;subclassController=null;}
            this.layouts=layouts;
        }
        Object resource(Object model)throws Exception {
            if(model==null||(model.getClass()!=concrete&&model.getClass()!=concreteSubclass))return null;
            boolean subclass=model.getClass()==concreteSubclass;
            Field sourceOwner=subclass?subclassOwner:owner,sourceController=subclass?subclassController:controllerOwner;
            Object direct=sourceOwner==null?null:sourceOwner.get(model),control=sourceController==null?null:sourceController.get(model);
            if(sourceController!=null&&(control==null||control.getClass()!=controller))return null;
            if(callback!=null){
                Object listener=boundCallback.get(model);
                if(listener==null||listener.getClass()!=callback)return null;
                Object associated=callbackOwner.get(listener),associatedController=callbackController.get(listener);
                if(associatedController==null||associatedController.getClass()!=controller
                        ||(control!=null&&control!=associatedController)||(direct!=null&&direct!=associated))return null;
                direct=associated;
            }
            return direct;
        }
        Layout layout(Object binding){for(Layout item:layouts)if(item.implementation==binding.getClass())return item;return null;}
        boolean unchanged(Object model,ModelOrigin origin)throws Exception {
            return resource(model)==origin.owner.get() && Objects.equals(title.get(model),origin.title)
                && (artist==null||Objects.equals(artist.get(model),origin.artist));
        }
    }
    private static final class ModelOrigin {
        final WeakReference<Object> model,owner;
        final Contract contract;
        final String title,artist;
        ContentLanguageDisplayHooks.HeaderSnapshot anchor;
        ModelOrigin(Object model,Object owner,Contract contract,String title,String artist,ContentLanguageDisplayHooks.HeaderSnapshot anchor){
            this.model=new WeakReference<>(model);this.owner=new WeakReference<>(owner);this.contract=contract;
            this.title=title;this.artist=artist;this.anchor=anchor;
        }
    }
    private static final class BoundHeader {
        final WeakReference<Object> binding;
        final Layout layout;
        final ModelOrigin origin;
        String lastTitle,lastArtist;
        boolean ownsTitle,ownsArtist;
        BoundHeader(Object binding,Layout layout,ModelOrigin origin){this.binding=new WeakReference<>(binding);this.layout=layout;this.origin=origin;}
    }

    /** Called only after RenderHooks has verified the installed host release. */
    static synchronized void installVerified653(ClassLoader loader){
        if(attempted)return;attempted=true;
        try {
            Layout artist=new Layout(loader,"n7.m7","n7.l7","b0",null,"W",null);
            Layout album=new Layout(loader,"n7.X3","n7.W3","p0","q0","c0","Y");
            Layout albumWide=new Layout(loader,"n7.Y3","n7.W3","p0","q0","c0","Y");
            Layout motion=new Layout(loader,"n7.a4","n7.Z3","p0","q0","a0","W");
            Contract[] contracts={
                new Contract(loader,"artist",MUSIC+"S",MUSIC+"profiles.ArtistEpoxyController$d",MUSIC+"profiles.ArtistEpoxyController",
                    "x",null,"Q","P",null,artist),
                new Contract(loader,"album_static",MUSIC+"y",MUSIC+"y",MUSIC+"collection.mediaapi.controller.AlbumPageController",
                    "N","O",null,null,"k6.r",album,albumWide),
                new Contract(loader,"album_motion",MUSIC+"z",MUSIC+"collection.mediaapi.controller.AlbumPageController$d",MUSIC+"collection.mediaapi.controller.AlbumPageController",
                    "N","O","c0","b0","k6.q",motion)
            };
            Class<?> binding=type(loader,"androidx.databinding.ViewDataBinding"),model=type(loader,"com.airbnb.epoxy.w");
            // Validate every descriptor before installing any part of this profile.
            List<Method> full=new ArrayList<>(),diff=new ArrayList<>();
            for(Contract c:contracts){full.add(method(c.base,"J",binding));diff.add(method(c.base,"K",model,binding));}
            for(int i=0;i<contracts.length;i++){
                bindHook(full.get(i),contracts[i],0);bindHook(diff.get(i),contracts[i],1);
                for(Layout layout:contracts[i].layouts)executeHook(layout);
            }
            ready=true;
            ContentLanguageTrace.event("CONTENT_HEADER_CONTRACT","stage","installed","profile","apple_653","count",Integer.toString(installed),"visual_verified","false");
        }catch(Throwable failure){fail("contract",failure);}
        ContentLanguageAlbumEditorialDisplayHooks.installVerified653(loader);
    }
    private static void bindHook(Method method,Contract contract,int index){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                Object binding=p.args[index];
                if(binding==null)return;
                synchronized(bindings){
                    BoundHeader previous=forget(binding);
                    if(!usable()){trace("skipped",contract,"NOT_MAIN_OR_READY",0);return;}
                    try{
                        Layout layout=contract.layout(binding);Object owner=contract.resource(p.thisObject);
                        if(layout==null||owner==null){trace("rejected",contract,"UNPROVEN_OWNER",0);return;}
                        ContentLanguageDisplayHooks.HeaderSnapshot snapshot=ContentLanguageDisplayHooks.captureHeaderSnapshot(owner);
                        if(snapshot==null){trace("rejected",contract,"IDENTITY_UNAVAILABLE",0);return;}
                        String title=(String)contract.title.get(p.thisObject);
                        String artist=contract.artist==null?null:(String)contract.artist.get(p.thisObject);
                        ModelOrigin origin=findModel(p.thisObject);
                        if(origin!=null&&(!ContentLanguageDisplayHooks.sameHeaderOwner(origin.anchor,snapshot)
                                ||origin.contract!=contract||!contract.unchanged(p.thisObject,origin))){models.remove(origin);origin=null;}
                        if(origin==null){
                            boolean raw=Objects.equals(title,snapshot.originalTitle)&&(contract.artist==null||Objects.equals(artist,snapshot.originalArtist));
                            boolean projected=Objects.equals(title,snapshot.title)&&(contract.artist==null||Objects.equals(artist,snapshot.artist));
                            if(!raw&&!projected){trace("rejected",contract,"FROZEN_GROUP_MISMATCH",0);return;}
                            origin=new ModelOrigin(p.thisObject,owner,contract,title,artist,snapshot);
                            if(models.size()>=MAX_MODELS)models.remove(0);models.add(origin);
                        }else if(!origin.anchor.hasCatalog&&snapshot.hasCatalog)origin.anchor=snapshot;
                        BoundHeader next=new BoundHeader(binding,layout,origin);
                        if(previous!=null&&previous.origin==origin){next.lastTitle=previous.lastTitle;next.lastArtist=previous.lastArtist;next.ownsTitle=previous.ownsTitle;next.ownsArtist=previous.ownsArtist;}
                        p.setObjectExtra(EXTRA,next);
                    }catch(Throwable failure){fail("capture",failure);}
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                Object value=p.getObjectExtra(EXTRA);if(!(value instanceof BoundHeader))return;
                BoundHeader next=(BoundHeader)value;Object binding=next.binding.get();
                if(binding==null)return;
                synchronized(bindings){
                    if(p.hasThrowable()||!usable()){forget(binding);return;}
                    try{
                        Object model=next.origin.model.get();
                        if(model==null||!next.origin.contract.unchanged(model,next.origin)||!next.layout.properties(binding,next.origin)){
                            forget(binding);trace("rejected",contract,"BINDING_CHANGED",0);return;
                        }
                        forget(binding);if(bindings.size()>=MAX_BINDINGS)bindings.remove(0);bindings.add(next);
                        // A diff bind may have no dirty text property, hence no l()
                        // call. The concrete l() after-hook also reapplies after any
                        // pending or later asynchronous data binding execution.
                        apply(next,false);
                    }catch(Throwable failure){forget(binding);fail("bound",failure);}
                }
            }
        });installed++;
    }
    private static void executeHook(Layout layout){
        XposedBridge.hookMethod(layout.execute,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p){
                synchronized(bindings){
                    BoundHeader item=findBinding(p.thisObject);
                    if(p.hasThrowable()){forget(p.thisObject);return;}
                    if(item!=null&&usable())apply(item,false);
                }
            }
        });installed++;
    }
    private static ModelOrigin findModel(Object model){
        for(int i=models.size()-1;i>=0;i--){ModelOrigin item=models.get(i);Object current=item.model.get();
            if(current==null||item.owner.get()==null)models.remove(i);else if(current==model)return item;}
        return null;
    }
    private static BoundHeader findBinding(Object binding){
        for(int i=bindings.size()-1;i>=0;i--){BoundHeader item=bindings.get(i);Object current=item.binding.get();
            if(current==null)bindings.remove(i);else if(current==binding)return item;}
        return null;
    }
    private static BoundHeader forget(Object binding){BoundHeader found=findBinding(binding);if(found!=null)bindings.remove(found);return found;}
    private static String text(TextView view){CharSequence text=view.getText();return text==null?"":text.toString();}
    private static String label(String value){return value==null?"":value;}
    private static boolean mayWrite(TextView view,String frozen,boolean owned,String last){String current=text(view);return current.equals(label(frozen))||(owned&&current.equals(label(last)));}
    private static boolean usable(){return ready&&ContentLanguageRuntime.isAuditedHost()&&Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static void apply(BoundHeader item,boolean attachedOnly){
        Object binding=item.binding.get(),model=item.origin.model.get(),owner=item.origin.owner.get();
        if(binding==null||model==null||owner==null||!usable())return;
        Contract contract=item.origin.contract;
        try{
            View root=(View)item.layout.root.get(binding);
            if(root==null||(attachedOnly&&(!root.isAttachedToWindow()||!root.isShown())))return;
            if(findBinding(binding)!=item||!contract.unchanged(model,item.origin)||!item.layout.properties(binding,item.origin)){
                forget(binding);trace("rejected",contract,"REUSED_BINDING",0);return;
            }
            ContentLanguageDisplayHooks.HeaderSnapshot snapshot=ContentLanguageDisplayHooks.captureHeaderSnapshot(owner);
            if(!ContentLanguageDisplayHooks.sameHeaderOwner(item.origin.anchor,snapshot)){
                forget(binding);trace("rejected",contract,"OWNER_OR_BASELINE_CHANGED",0);return;
            }
            TextView title=(TextView)item.layout.titleView.get(binding);
            TextView artist=item.layout.artistView==null?null:(TextView)item.layout.artistView.get(binding);
            if(title==null||(item.layout.artistView!=null&&artist==null)
                    ||!mayWrite(title,item.origin.title,item.ownsTitle,item.lastTitle)
                    ||(artist!=null&&!mayWrite(artist,item.origin.artist,item.ownsArtist,item.lastArtist))){
                trace("rejected",contract,"CONTROL_TEXT_CHANGED",0);return;
            }
            if(!ContentLanguageDisplayHooks.isHeaderSnapshotCurrent(snapshot)||findBinding(binding)!=item
                    ||!contract.unchanged(model,item.origin)||!item.layout.properties(binding,item.origin)){
                trace("rejected",contract,"STALE_GENERATION",0);return;
            }
            String nextTitle=label(snapshot.title),nextArtist=label(snapshot.artist);
            int mask=0;
            if(!text(title).equals(nextTitle)){title.setText(nextTitle);mask|=1;}
            item.lastTitle=nextTitle;item.ownsTitle=true;
            if(artist!=null){if(!text(artist).equals(nextArtist)){artist.setText(nextArtist);mask|=2;}item.lastArtist=nextArtist;item.ownsArtist=true;}
            if(!ContentLanguageDisplayHooks.isHeaderSnapshotCurrent(snapshot)){
                // A reentrant host text callback may change policy. Withdraw only
                // text still owned by this exact binding, never another model.
                ContentLanguageDisplayHooks.HeaderSnapshot current=ContentLanguageDisplayHooks.captureHeaderSnapshot(owner);
                if(findBinding(binding)==item&&contract.unchanged(model,item.origin)
                        &&item.layout.properties(binding,item.origin)&&ContentLanguageDisplayHooks.sameHeaderOwner(item.origin.anchor,current)){
                    if(text(title).equals(nextTitle)){item.lastTitle=label(current.originalTitle);title.setText(item.lastTitle);}
                    if(artist!=null&&text(artist).equals(nextArtist)){item.lastArtist=label(current.originalArtist);artist.setText(item.lastArtist);}
                }
                trace("rejected",contract,"CHANGED_DURING_APPLY",0);return;
            }
            if(!item.origin.anchor.hasCatalog&&snapshot.hasCatalog)item.origin.anchor=snapshot;
            if(mask!=0)applications.incrementAndGet();
            trace("applied",contract,mask==0?"UNCHANGED":"CURRENT_SNAPSHOT",mask);
        }catch(Throwable failure){forget(binding);fail("apply",failure);}
    }
    static void refreshAttached(){
        ContentLanguageAlbumEditorialDisplayHooks.refreshAttached();
        if(!usable())return;
        synchronized(bindings){for(BoundHeader item:new ArrayList<>(bindings))apply(item,true);}
    }
    static String diagnostics(){synchronized(bindings){return "contracts="+installed+" models="+models.size()+" bindings="+bindings.size()+" applications="+applications.get();}}
    private static void trace(String stage,Contract contract,String reason,int mask){ContentLanguageTrace.event("CONTENT_HEADER_BIND","stage",stage,"profile",contract.name,"reason",reason,"changed_mask",Integer.toString(mask),"source","header_binding","visual_verified","false");}
    private static Class<?> type(ClassLoader loader,String name)throws ClassNotFoundException{return Class.forName(name,false,loader);}
    private static Field field(Class<?> owner,String name,Class<?> type)throws Exception{
        Field f=owner.getDeclaredField(name);if(f.getType()!=type||Modifier.isStatic(f.getModifiers()))throw new IllegalStateException("Unsupported header field contract");f.setAccessible(true);return f;
    }
    private static Method method(Class<?> owner,String name,Class<?>...parameters)throws Exception{
        Method m=owner.getDeclaredMethod(name,parameters);if(m.getReturnType()!=void.class||Modifier.isStatic(m.getModifiers())||Modifier.isAbstract(m.getModifiers()))throw new IllegalStateException("Unsupported header method contract");m.setAccessible(true);return m;
    }
    private static void fail(String stage,Throwable failure){
        Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;
        if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;
        ContentLanguageTrace.failure("header_"+stage,cause);
    }
}
