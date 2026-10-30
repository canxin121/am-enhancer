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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    /** Exact host title formatter. Favourite headers may append host marker
     * spans; the logical text and flag remain the ownership evidence. */
    private static final class TitleFormat {
        final Field logical,favorite;
        final Method format,render;
        TitleFormat(ClassLoader loader)throws Exception {
            Class<?> text=type(loader,MUSIC+"common.views.CustomTextView");
            logical=field(text,"g",CharSequence.class);favorite=field(text,"L",boolean.class);
            format=type(loader,"n7.l2").getDeclaredMethod("c",text,boolean.class,CharSequence.class);
            if(format.getReturnType()!=void.class||!Modifier.isStatic(format.getModifiers()))
                throw new IllegalStateException("Unsupported header title formatter");
            format.setAccessible(true);
            render=method(text,"h");
        }
        String logical(TextView view)throws Exception {return Objects.toString(logical.get(view),"");}
    }
    private static final class Layout {
        final Class<?> implementation;
        final Field titleProperty,artistProperty,titleView,artistView,root,favorite;
        final Method execute;
        final TitleFormat titleFormat;
        Layout(ClassLoader loader,String implementation,String base,String titleProperty,String artistProperty,
                String titleView,String artistView)throws Exception {
            this(loader,implementation,base,titleProperty,artistProperty,titleView,artistView,null,null);
        }
        Layout(ClassLoader loader,String implementation,String base,String titleProperty,String artistProperty,
                String titleView,String artistView,TitleFormat titleFormat,String favorite)throws Exception {
            this.implementation=type(loader,implementation);
            Class<?> parent=type(loader,base),text=type(loader,MUSIC+"common.views.CustomTextView");
            if(!parent.isAssignableFrom(this.implementation)||!TextView.class.isAssignableFrom(text))
                throw new IllegalStateException("Unsupported header binding ancestry");
            this.titleProperty=field(parent,titleProperty,String.class);
            this.artistProperty=artistProperty==null?null:field(parent,artistProperty,String.class);
            this.titleView=field(parent,titleView,text);
            this.artistView=artistView==null?null:field(parent,artistView,text);
            this.titleFormat=titleFormat;this.favorite=favorite==null?null:field(parent,favorite,boolean.class);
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
        final Field subclassOwner,subclassController,currentOwner;
        final Layout[] layouts;
        Contract(ClassLoader loader,String name,String base,String concrete,String controller,
                String title,String artist,String owner,String controllerOwner,String callback,Layout...layouts)throws Exception {
            this.name=name;this.base=type(loader,base);this.concrete=type(loader,concrete);this.controller=type(loader,controller);
            if(!this.base.isAssignableFrom(this.concrete))throw new IllegalStateException("Unsupported header model ancestry");
            this.title=field(this.base,title,String.class);this.artist=artist==null?null:field(this.base,artist,String.class);
            boolean playlist=name.startsWith("playlist_");
            Class<?> entity=type(loader,MUSIC+"mediaapi.models."+(name.equals("artist")?"MediaEntity":playlist?"Playlist":"Album"));
            this.owner=owner==null?null:field(this.concrete,owner,entity);
            this.controllerOwner=controllerOwner==null?null:field(this.concrete,controllerOwner,this.controller);
            this.callback=callback==null?null:type(loader,callback);
            if(this.callback!=null){
                boundCallback=field(this.base,"k",type(loader,"com.airbnb.epoxy.b0"));
                boolean erased=name.equals("playlist_motion");
                callbackOwner=field(this.callback,name.equals("playlist_static")?"c":"b",erased?Object.class:entity);
                callbackController=field(this.callback,"a",erased?Object.class:this.controller);
            }else{boundCallback=null;callbackOwner=null;callbackController=null;}
            currentOwner=playlist?field(this.controller,"playlist",entity):null;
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
            if((sourceOwner!=null&&direct==null)||(sourceController!=null&&(control==null||control.getClass()!=controller)))return null;
            if(callback!=null){
                Object listener=boundCallback.get(model);
                if(listener==null||listener.getClass()!=callback)return null;
                Object associated=callbackOwner.get(listener),associatedController=callbackController.get(listener);
                if(associated==null||associatedController==null||associatedController.getClass()!=controller
                        ||(control!=null&&control!=associatedController)||(direct!=null&&direct!=associated))return null;
                direct=associated;control=associatedController;
            }
            if(currentOwner!=null&&(control==null||currentOwner.get(control)!=direct))return null;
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
        final WeakReference<View> root;
        final WeakReference<TextView> titleView,artistView;
        String lastTitle,lastRendered,lastArtist;
        boolean ownsTitle,ownsArtist,favorite,applying;
        BoundHeader(Object binding,Layout layout,ModelOrigin origin)throws Exception {
            this.binding=new WeakReference<>(binding);this.layout=layout;this.origin=origin;
            root=new WeakReference<>((View)layout.root.get(binding));titleView=new WeakReference<>((TextView)layout.titleView.get(binding));
            artistView=new WeakReference<>(layout.artistView==null?null:(TextView)layout.artistView.get(binding));
        }
    }
    private static final class TitlePass {
        final BoundHeader item;
        final String logical;
        final ContentLanguageDisplayHooks.HeaderSnapshot snapshot;
        TitlePass(BoundHeader item,String logical,ContentLanguageDisplayHooks.HeaderSnapshot snapshot){this.item=item;this.logical=logical;this.snapshot=snapshot;}
    }

    /** Called only after RenderHooks has verified the installed host release. */
    static synchronized void installVerified653(ClassLoader loader){
        if(attempted)return;attempted=true;
        try {
            Layout artist=new Layout(loader,"n7.m7","n7.l7","b0",null,"W",null);
            TitleFormat favoriteTitle=new TitleFormat(loader);
            Layout album=new Layout(loader,"n7.X3","n7.W3","p0","q0","c0","Y",favoriteTitle,"x0");
            Layout albumWide=new Layout(loader,"n7.Y3","n7.W3","p0","q0","c0","Y",favoriteTitle,"x0");
            Layout motion=new Layout(loader,"n7.a4","n7.Z3","p0","q0","a0","W",favoriteTitle,"B0");
            Layout playlist=new Layout(loader,"n7.X3","n7.W3","p0",null,"c0",null,favoriteTitle,"x0");
            Layout playlistWide=new Layout(loader,"n7.Y3","n7.W3","p0",null,"c0",null,favoriteTitle,"x0");
            Layout playlistMotion=new Layout(loader,"n7.a4","n7.Z3","p0",null,"a0",null,favoriteTitle,"B0");
            Contract[] contracts={
                new Contract(loader,"artist",MUSIC+"S",MUSIC+"profiles.ArtistEpoxyController$d",MUSIC+"profiles.ArtistEpoxyController",
                    "x",null,"Q","P",null,artist),
                new Contract(loader,"album_static",MUSIC+"y",MUSIC+"y",MUSIC+"collection.mediaapi.controller.AlbumPageController",
                    "N","O",null,null,"k6.r",album,albumWide),
                new Contract(loader,"album_motion",MUSIC+"z",MUSIC+"collection.mediaapi.controller.AlbumPageController$d",MUSIC+"collection.mediaapi.controller.AlbumPageController",
                    "N","O","c0","b0","k6.q",motion),
                new Contract(loader,"playlist_static",MUSIC+"y",MUSIC+"collection.mediaapi.controller.PlaylistPageController$f",MUSIC+"collection.mediaapi.controller.PlaylistPageController",
                    "N",null,"a0","Z","k6.J",playlist,playlistWide),
                new Contract(loader,"playlist_motion",MUSIC+"z",MUSIC+"collection.mediaapi.controller.PlaylistPageController$g",MUSIC+"collection.mediaapi.controller.PlaylistPageController",
                    "N",null,"c0","b0","P6.a",playlistMotion)
            };
            Class<?> binding=type(loader,"androidx.databinding.ViewDataBinding"),model=type(loader,"com.airbnb.epoxy.w");
            // Validate every descriptor before installing any part of this profile.
            Map<Method,List<Contract>> full=new LinkedHashMap<>(),diff=new LinkedHashMap<>();
            Map<Method,Layout> executions=new LinkedHashMap<>();
            for(Contract c:contracts){
                full.computeIfAbsent(method(c.base,"J",binding),unused->new ArrayList<>()).add(c);
                diff.computeIfAbsent(method(c.base,"K",model,binding),unused->new ArrayList<>()).add(c);
                for(Layout layout:c.layouts)executions.putIfAbsent(layout.execute,layout);
            }
            // Album and playlist headers share the same generated J/K methods
            // and layouts. One hook owns each boundary and selects one exact
            // resource contract; sibling hooks must not forget each other's bind.
            for(Map.Entry<Method,List<Contract>> item:full.entrySet())bindHook(item.getKey(),item.getValue(),0);
            for(Map.Entry<Method,List<Contract>> item:diff.entrySet())bindHook(item.getKey(),item.getValue(),1);
            for(Layout layout:executions.values())executeHook(layout);
            titleRenderHook(favoriteTitle);
            ready=true;
            ContentLanguageTrace.event("CONTENT_HEADER_CONTRACT","stage","installed","profile","apple_653","count",Integer.toString(installed),"visual_verified","false");
        }catch(Throwable failure){fail("contract",failure);}
        ContentLanguageAlbumEditorialDisplayHooks.installVerified653(loader);
        ContentLanguageAlbumToolbarDisplayHooks.installVerified653(loader);
    }
    private static void bindHook(Method method,List<Contract> contracts,int index){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                Object binding=p.args[index];
                if(binding==null)return;
                synchronized(bindings){
                    BoundHeader previous=forget(binding);
                    if(!usable()){trace("skipped",contracts.get(0),"NOT_MAIN_OR_READY",0);return;}
                    try{
                        Contract contract=null;Layout layout=null;Object owner=null;
                        for(Contract candidate:contracts){
                            Layout nextLayout=candidate.layout(binding);
                            Object nextOwner=nextLayout==null?null:candidate.resource(p.thisObject);
                            if(nextOwner==null)continue;
                            if(contract!=null){trace("rejected",candidate,"AMBIGUOUS_OWNER",0);return;}
                            contract=candidate;layout=nextLayout;owner=nextOwner;
                        }
                        if(contract==null){trace("rejected",contracts.get(0),"UNPROVEN_OWNER",0);return;}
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
                        if(previous!=null&&previous.origin==origin&&previous.titleView.get()==next.titleView.get()&&previous.artistView.get()==next.artistView.get()){
                            next.lastTitle=previous.lastTitle;next.lastRendered=previous.lastRendered;next.lastArtist=previous.lastArtist;
                            next.ownsTitle=previous.ownsTitle;next.ownsArtist=previous.ownsArtist;
                        }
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
                        Contract contract=next.origin.contract;
                        next.favorite=next.layout.favorite!=null&&next.layout.favorite.getBoolean(binding);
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
    private static void titleRenderHook(TitleFormat format){
        XposedBridge.hookMethod(format.render,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                if(!usable()||!(p.thisObject instanceof TextView))return;
                synchronized(bindings){
                    try{
                        TextView title=(TextView)p.thisObject;BoundHeader found=null;
                        for(BoundHeader item:bindings){
                            if(item.titleView.get()!=title||item.layout.titleFormat!=format)continue;
                            Object binding=item.binding.get(),model=item.origin.model.get();
                            if(binding==null||model==null||!stillBound(item,binding,model)||!mayWriteTitle(item,title))continue;
                            if(found!=null)return;found=item;
                        }
                        if(found==null)return;
                        ContentLanguageDisplayHooks.HeaderSnapshot snapshot=ContentLanguageDisplayHooks.captureHeaderSnapshot(found.origin.owner.get());
                        if(ContentLanguageDisplayHooks.sameHeaderOwner(found.origin.anchor,snapshot))
                            p.setObjectExtra(EXTRA+".title",new TitlePass(found,format.logical(title),snapshot));
                    }catch(Throwable failure){fail("title_before",failure);}
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                Object value=p.getObjectExtra(EXTRA+".title");if(p.hasThrowable()||!(value instanceof TitlePass)||!usable())return;
                synchronized(bindings){
                    try{
                        TitlePass pass=(TitlePass)value;BoundHeader item=pass.item;TextView title=(TextView)p.thisObject;
                        Object binding=item.binding.get(),model=item.origin.model.get();
                        if(binding==null||model==null||!stillBound(item,binding,model)
                                ||!pass.logical.equals(format.logical(title))||format.favorite.getBoolean(title)!=item.favorite)return;
                        ContentLanguageDisplayHooks.HeaderSnapshot current=ContentLanguageDisplayHooks.captureHeaderSnapshot(item.origin.owner.get());
                        if(!ContentLanguageDisplayHooks.sameHeaderOwner(pass.snapshot,current))return;
                        // Only this observed host h() may replace a proven
                        // rendered string with its new decoration/ellipsis.
                        // Public zero-length marker spans are not ownership.
                        item.lastTitle=pass.logical;item.lastRendered=text(title);item.ownsTitle=true;
                    }catch(Throwable failure){fail("title_after",failure);}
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
    private static boolean mayWriteTitle(BoundHeader item,TextView view)throws Exception {
        TitleFormat format=item.layout.titleFormat;
        if(format==null)return mayWrite(view,item.origin.title,item.ownsTitle,item.lastTitle);
        String logical=format.logical(view),shown=text(view);
        return format.favorite.getBoolean(view)==item.favorite
            &&(logical.equals(label(item.origin.title))||(item.ownsTitle&&logical.equals(label(item.lastTitle))))
            &&(shown.equals(logical)||(item.ownsTitle&&shown.equals(item.lastRendered)));
    }
    private static boolean stillBound(BoundHeader item,Object binding,Object model)throws Exception {
        return findBinding(binding)==item&&item.origin.contract.unchanged(model,item.origin)&&item.layout.properties(binding,item.origin)
            &&item.layout.root.get(binding)==item.root.get()&&item.layout.titleView.get(binding)==item.titleView.get()
            &&(item.layout.artistView==null||item.layout.artistView.get(binding)==item.artistView.get())
            &&(item.layout.favorite==null||item.layout.favorite.getBoolean(binding)==item.favorite);
    }
    private static boolean publishedTitle(BoundHeader item,TextView title,String value)throws Exception {
        if(text(title).equals(value))return true;
        TitleFormat format=item.layout.titleFormat;
        return format!=null&&format.logical(title).equals(value)&&format.favorite.getBoolean(title)==item.favorite
            &&text(title).equals(item.lastRendered);
    }
    private static void writeTitle(BoundHeader item,Object binding,Object model,TextView title,String value)throws Exception {
        item.lastTitle=value;item.lastRendered=value;item.ownsTitle=true;
        title.setText(value);
        // setText may synchronously rebind the host control. Never run its
        // formatter for a different owner or for externally replaced text.
        if(!stillBound(item,binding,model)||!text(title).equals(value))return;
        TitleFormat format=item.layout.titleFormat;
        if(format!=null)format.format.invoke(null,title,item.favorite,value);
        if(stillBound(item,binding,model)&&publishedTitle(item,title,value))item.lastRendered=text(title);
    }
    private static boolean usable(){return ready&&ContentLanguageRuntime.isAuditedHost()&&Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static void apply(BoundHeader item,boolean attachedOnly){
        Object binding=item.binding.get(),model=item.origin.model.get(),owner=item.origin.owner.get();
        if(binding==null||model==null||owner==null||!usable()||item.applying)return;
        Contract contract=item.origin.contract;
        item.applying=true;
        try{
            View root=item.root.get();
            if(root==null||(attachedOnly&&(!root.isAttachedToWindow()||!root.isShown())))return;
            if(!stillBound(item,binding,model)){
                forget(binding);trace("rejected",contract,"REUSED_BINDING",0);return;
            }
            ContentLanguageDisplayHooks.HeaderSnapshot snapshot=ContentLanguageDisplayHooks.captureHeaderSnapshot(owner);
            if(!ContentLanguageDisplayHooks.sameHeaderOwner(item.origin.anchor,snapshot)){
                forget(binding);trace("rejected",contract,"OWNER_OR_BASELINE_CHANGED",0);return;
            }
            TextView title=item.titleView.get(),artist=item.artistView.get();
            if(title==null||(item.layout.artistView!=null&&artist==null)
                    ||!mayWriteTitle(item,title)
                    ||(artist!=null&&!mayWrite(artist,item.origin.artist,item.ownsArtist,item.lastArtist))){
                trace("rejected",contract,"CONTROL_TEXT_CHANGED",0);return;
            }
            if(!ContentLanguageDisplayHooks.isHeaderSnapshotCurrent(snapshot)||!stillBound(item,binding,model)){
                trace("rejected",contract,"STALE_GENERATION",0);return;
            }
            String nextTitle=label(snapshot.title),nextArtist=label(snapshot.artist);
            int mask=0;
            String currentTitle=item.layout.titleFormat==null?text(title):item.layout.titleFormat.logical(title);
            if(!currentTitle.equals(nextTitle)){writeTitle(item,binding,model,title,nextTitle);mask|=1;}
            else{item.lastTitle=nextTitle;item.lastRendered=text(title);item.ownsTitle=true;}
            if(!stillBound(item,binding,model)){trace("rejected",contract,"CHANGED_DURING_APPLY",0);return;}
            if(artist!=null){if(!text(artist).equals(nextArtist)){artist.setText(nextArtist);mask|=2;}item.lastArtist=nextArtist;item.ownsArtist=true;}
            if(!ContentLanguageDisplayHooks.isHeaderSnapshotCurrent(snapshot)){
                // A reentrant host text callback may change policy. Withdraw only
                // text still owned by this exact binding, never another model.
                ContentLanguageDisplayHooks.HeaderSnapshot current=ContentLanguageDisplayHooks.captureHeaderSnapshot(owner);
                if(stillBound(item,binding,model)&&ContentLanguageDisplayHooks.sameHeaderOwner(item.origin.anchor,current)){
                    if(publishedTitle(item,title,nextTitle))writeTitle(item,binding,model,title,label(current.originalTitle));
                    if(artist!=null&&stillBound(item,binding,model)&&text(artist).equals(nextArtist)){item.lastArtist=label(current.originalArtist);artist.setText(item.lastArtist);}
                }
                trace("rejected",contract,"CHANGED_DURING_APPLY",0);return;
            }
            if(!item.origin.anchor.hasCatalog&&snapshot.hasCatalog)item.origin.anchor=snapshot;
            if(mask!=0)applications.incrementAndGet();
            trace("applied",contract,mask==0?"UNCHANGED":"CURRENT_SNAPSHOT",mask);
        }catch(Throwable failure){forget(binding);fail("apply",failure);}
        finally{item.applying=false;}
    }
    static void refreshAttached(){
        ContentLanguageAlbumEditorialDisplayHooks.refreshAttached();
        ContentLanguageAlbumToolbarDisplayHooks.refreshAttached();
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
