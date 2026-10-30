package cn.cxits.amenhancer;

import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Exact library2.j -> i1 -> n7.Xf cards. The callback carries the MediaEntity;
 * the independently checked binding carries current ID and frozen strings.
 * Writes are confined to visible, still-owned title/artist controls. */
final class ContentLanguageLibraryRows {
    private static final int MAX_ROWS=128;
    private static final String DECORATION_OWNER="cn.cxits.amenhancer.library.row.decoration";
    private static final List<Bound> rows=new ArrayList<>();
    private static final AtomicLong serial=new AtomicLong();
    private static final AtomicBoolean posted=new AtomicBoolean();
    private static Class<?> callbackClass,modelClass,holderClass,bindingClass;
    private static Field callbackOwner,modelCallback,modelId,modelTitle,modelArtist,modelBadgeA,modelBadgeB;
    private static Field holderBinding,bindingId,bindingTitle,bindingArtist,bindingBadgeA,bindingBadgeB,rootField,titleField,artistField,logicalTitle;
    private static Method formatter,ownerId;
    private static boolean attempted;
    private static volatile boolean ready;
    private ContentLanguageLibraryRows(){}
    private static final class Bound implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener {
        final WeakReference<Object> callback,model,owner,holder,binding;
        final WeakReference<View> root;
        final WeakReference<TextView> title,artist;
        final String id,rawTitle,rawArtist,plainArtist;
        final boolean badgeA,badgeB;
        String lastTitle,lastArtist,lastRendered;
        ContentLanguageDisplayHooks.VisibleSnapshot identity;
        long refreshed=-1;
        boolean active=true,accepted;
        ViewTreeObserver observer;
        Bound(Object callback,Object model,Object owner,Object holder,Object binding,View root,TextView title,TextView artist,String id,String rawTitle,String rawArtist,boolean badgeA,boolean badgeB){
            this.callback=new WeakReference<>(callback);this.model=new WeakReference<>(model);this.owner=new WeakReference<>(owner);this.holder=new WeakReference<>(holder);this.binding=new WeakReference<>(binding);
            this.root=new WeakReference<>(root);this.title=new WeakReference<>(title);this.artist=new WeakReference<>(artist);
            this.id=id;this.rawTitle=rawTitle;this.rawArtist=rawArtist;plainArtist=Html.fromHtml(rawArtist).toString();this.badgeA=badgeA;this.badgeB=badgeB;
            lastTitle=rawTitle;lastArtist=plainArtist;lastRendered=text(title.getText());
        }
        void listen(){View v=root.get();if(v==null)return;v.addOnAttachStateChangeListener(this);if(v.isAttachedToWindow())attach();}
        void attach(){View v=root.get();if(v==null||!active)return;ViewTreeObserver next=v.getViewTreeObserver();if(next==observer)return;unwatch();if(next.isAlive()){observer=next;next.addOnPreDrawListener(this);}}
        void unwatch(){if(observer!=null&&observer.isAlive())observer.removeOnPreDrawListener(this);observer=null;}
        void dispose(){active=false;identity=null;unwatch();View v=root.get();if(v!=null)v.removeOnAttachStateChangeListener(this);}
        @Override public void onViewAttachedToWindow(View v){attach();apply(this,serial.get());}
        @Override public void onViewDetachedFromWindow(View v){unwatch();}
        @Override public boolean onPreDraw(){if(active&&visible(root.get())&&refreshed!=serial.get()&&ContentLanguageRuntime.isAuditedHost())apply(this,serial.get());return true;}
    }
    static synchronized void installVerified653(ClassLoader loader,Context context){
        if(attempted)return;attempted=true;
        try{
            if(context==null||!"com.apple.android.music".equals(context.getPackageName()))return;
            android.content.pm.PackageInfo info=context.getPackageManager().getPackageInfo("com.apple.android.music",0);
            if(!"6.5.3".equals(info.versionName)||info.versionCode!=1599)return;
            callbackClass=type(loader,"com.apple.android.music.library2.j");modelClass=type(loader,"com.apple.android.music.i1");holderClass=type(loader,"com.airbnb.epoxy.l$a");bindingClass=type(loader,"n7.Xf");
            Class<?> media=type(loader,"com.apple.android.music.mediaapi.models.MediaEntity"),base=type(loader,"n7.Wf"),binding=type(loader,"androidx.databinding.ViewDataBinding"),custom=type(loader,"com.apple.android.music.common.views.CustomTextView");
            if(bindingClass.getSuperclass()!=base||base.getSuperclass()!=binding||!TextView.class.isAssignableFrom(custom))throw new IllegalStateException("Library row ancestry");
            ownerId=type(loader,"com.apple.android.music.collection.mediaapi.viewmodel.UtilsKt").getDeclaredMethod("a",media);if(ownerId.getReturnType()!=String.class||!Modifier.isStatic(ownerId.getModifiers())||!Modifier.isFinal(ownerId.getModifiers()))throw new IllegalStateException("Library render ID contract");ownerId.setAccessible(true);
            callbackOwner=field(callbackClass,"a",media);if(!Modifier.isFinal(callbackOwner.getModifiers()))throw new IllegalStateException("Library callback ownership");
            modelCallback=field(modelClass,"k",type(loader,"com.airbnb.epoxy.b0"));modelId=field(modelClass,"H",String.class);modelTitle=field(modelClass,"P",String.class);modelArtist=field(modelClass,"Q",String.class);
            modelBadgeA=field(modelClass,"U",boolean.class);modelBadgeB=field(modelClass,"T",boolean.class);
            holderBinding=field(holderClass,"a",binding);bindingId=field(base,"Y",String.class);bindingTitle=field(base,"d0",String.class);bindingArtist=field(base,"e0",String.class);
            bindingBadgeA=field(base,"i0",boolean.class);bindingBadgeB=field(base,"h0",boolean.class);
            rootField=field(binding,"d",View.class);titleField=field(base,"W",custom);artistField=field(base,"U",custom);logicalTitle=field(custom,"g",CharSequence.class);
            formatter=type(loader,"n7.l2").getDeclaredMethod("a",custom,boolean.class,boolean.class,CharSequence.class);
            if(formatter.getReturnType()!=void.class||!Modifier.isStatic(formatter.getModifiers()))throw new IllegalStateException("Library title formatter");formatter.setAccessible(true);
            Method callback=callbackClass.getDeclaredMethod("onModelBound",type(loader,"com.airbnb.epoxy.w"),Object.class,int.class);
            Method modelBound=modelClass.getDeclaredMethod("a",int.class,Object.class),execute=bindingClass.getDeclaredMethod("l"),decorate=custom.getDeclaredMethod("h");
            for(Method m:new Method[]{callback,modelBound,execute,decorate}){if(m.getReturnType()!=void.class||Modifier.isStatic(m.getModifiers())||!Modifier.isFinal(m.getModifiers()))throw new IllegalStateException("Library row method contract");m.setAccessible(true);}
            Method bindFull=modelClass.getDeclaredMethod("J",binding),bindDiff=modelClass.getDeclaredMethod("K",type(loader,"com.airbnb.epoxy.w"),binding);
            for(Method m:new Method[]{bindFull,bindDiff}){if(m.getReturnType()!=void.class||Modifier.isStatic(m.getModifiers())||!Modifier.isFinal(m.getModifiers()))throw new IllegalStateException("Library model bind contract");m.setAccessible(true);}
            // Native library cards intentionally have a null artwork/render ID.
            // Retire the prior model before a new one writes this same binding;
            // matching titles or two null IDs cannot authorize the old source.
            XposedBridge.hookMethod(bindFull,new XC_MethodHook(){@Override protected void beforeHookedMethod(MethodHookParam p){if(main()&&p.args.length==1)beforeModel(p.thisObject,p.args[0]);}});
            XposedBridge.hookMethod(bindDiff,new XC_MethodHook(){@Override protected void beforeHookedMethod(MethodHookParam p){if(main()&&p.args.length==2)beforeModel(p.thisObject,p.args[1]);}});
            XposedBridge.hookMethod(modelBound,new XC_MethodHook(){@Override protected void beforeHookedMethod(MethodHookParam p){if(main()&&p.args.length==2)forget(p.args[1]);}});
            XposedBridge.hookMethod(callback,new XC_MethodHook(){@Override protected void afterHookedMethod(MethodHookParam p){if(!p.hasThrowable()&&p.args.length==3)capture(p.thisObject,p.args[0],p.args[1]);}});
            XposedBridge.hookMethod(execute,new XC_MethodHook(){@Override protected void afterHookedMethod(MethodHookParam p){if(!p.hasThrowable()&&main()){Bound bound=findBinding(p.thisObject);if(bound!=null)afterBinding(bound);}}});
            XposedBridge.hookMethod(decorate,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){if(!ready||!main())return;try{Bound b=findTitle(p.thisObject);if(b!=null&&current(b)&&labelsOwned(b))p.setObjectExtra(DECORATION_OWNER,b);}catch(Throwable f){fail("decoration_before",f);}}
                @Override protected void afterHookedMethod(MethodHookParam p){Object value=p.getObjectExtra(DECORATION_OWNER);if(p.hasThrowable()||!(value instanceof Bound))return;Bound b=(Bound)value;try{TextView t=b.title.get(),a=b.artist.get();if(current(b)&&t==p.thisObject&&b.lastTitle.equals(text(logicalTitle.get(t)))&&b.lastArtist.equals(text(a.getText())))b.lastRendered=text(t.getText());}catch(Throwable f){fail("decoration_after",f);}}
            });
            ready=true;ContentLanguageTrace.event("CONTENT_VISIBLE_ROW_CONTRACT","stage","installed","profile","library_cards_653","count","1","visual_verified","false");
        }catch(Throwable failure){fail("contract",failure);}
    }
    private static void capture(Object callback,Object model,Object holder){
        if(!ready||!main()||callback==null||callback.getClass()!=callbackClass||model==null||model.getClass()!=modelClass||holder==null||holder.getClass()!=holderClass)return;
        forget(holder);
        try{
            if(modelCallback.get(model)!=callback)return;Object owner=callbackOwner.get(callback),binding=holderBinding.get(holder);
            if(owner==null||binding==null||binding.getClass()!=bindingClass)return;
            View root=(View)rootField.get(binding);TextView title=(TextView)titleField.get(binding),artist=(TextView)artistField.get(binding);
            String id=text(modelId.get(model)),rawTitle=text(modelTitle.get(model)),rawArtist=text(modelArtist.get(model));
            if(root==null||title==null||artist==null||rawTitle.isEmpty())return;
            Bound b=new Bound(callback,model,owner,holder,binding,root,title,artist,id,rawTitle,rawArtist,modelBadgeA.getBoolean(model),modelBadgeB.getBoolean(model));
            if(!current(b))return;
            synchronized(rows){prune();if(rows.size()>=MAX_ROWS)rows.remove(0).dispose();rows.add(b);}b.listen();afterBinding(b);
        }catch(Throwable failure){fail("capture",failure);}
    }
    private static void afterBinding(Bound b){
        try{
            if(!current(b)){forget(b.holder.get());return;}
            TextView title=b.title.get(),artist=b.artist.get();
            if(b.rawTitle.equals(text(logicalTitle.get(title)))&&b.plainArtist.equals(text(artist.getText()))){
                b.lastTitle=b.rawTitle;b.lastArtist=b.plainArtist;b.lastRendered=text(title.getText());b.accepted=true;
            }else if(!b.accepted||!labelsOwned(b)){b.accepted=false;return;}
            b.refreshed=-1;apply(b,serial.get());
        }catch(Throwable failure){fail("binding",failure);}
    }
    private static void apply(Bound b,long requested){
        if(!ready||!main()||!ContentLanguageRuntime.isAuditedHost()||!visible(b.root.get())||!b.accepted)return;
        b.refreshed=requested;
        try{
            if(!current(b)||!labelsOwned(b))return;
            ContentLanguageDisplayHooks.VisibleSnapshot next=ContentLanguageDisplayHooks.captureVisibleSnapshot(b.owner.get());
            if(next==null||!("songs".equals(next.type)||"albums".equals(next.type)||"artists".equals(next.type)||"playlists".equals(next.type)))return;
            if(b.identity==null){if(!either(b.rawTitle,next.originalTitle,next.title))return;}
            else if(!ContentLanguageDisplayHooks.sameVisibleOwner(b.identity,next))return;
            boolean useArtist=!"playlists".equals(next.type)&&!next.originalArtist.isEmpty()&&either(b.plainArtist,next.originalArtist,next.artist);
            String targetArtist=useArtist?next.artist:b.plainArtist;
            if(!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)||!current(b)||!visible(b.root.get())||!labelsOwned(b))return;
            b.identity=next;TextView title=b.title.get(),artist=b.artist.get();int changed=0;
            if(!b.lastTitle.equals(next.title)){
                title.setText(next.title);formatter.invoke(null,title,b.badgeA,b.badgeB,next.title);
                b.lastTitle=next.title;b.lastRendered=text(title.getText());changed++;
            }
            if(!current(b)||!visible(b.root.get())||!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)||!b.lastArtist.equals(text(artist.getText())))return;
            if(!b.lastArtist.equals(targetArtist)){artist.setText(targetArtist);b.lastArtist=targetArtist;changed++;}
            if(changed!=0)ContentLanguageTrace.event("CONTENT_VISIBLE_ROW_REFRESH","stage","labels_applied","profile","library_cards_653","count",Integer.toString(changed),"visual_verified","false");
        }catch(Throwable failure){fail("refresh",failure);}
    }
    private static boolean current(Bound b)throws Exception {
        Object callback=b.callback.get(),model=b.model.get(),owner=b.owner.get(),holder=b.holder.get(),binding=b.binding.get();
        if(!b.active||callback==null||model==null||owner==null||holder==null||binding==null||b.root.get()==null||b.title.get()==null||b.artist.get()==null)return false;
        return callback.getClass()==callbackClass&&model.getClass()==modelClass&&holder.getClass()==holderClass&&binding.getClass()==bindingClass
            &&modelCallback.get(model)==callback&&callbackOwner.get(callback)==owner&&holderBinding.get(holder)==binding
            &&rootField.get(binding)==b.root.get()&&titleField.get(binding)==b.title.get()&&artistField.get(binding)==b.artist.get()
            &&b.id.equals(text(ownerId.invoke(null,owner)))&&b.id.equals(text(modelId.get(model)))&&b.id.equals(text(bindingId.get(binding)))
            &&b.rawTitle.equals(text(modelTitle.get(model)))&&b.rawTitle.equals(text(bindingTitle.get(binding)))
            &&b.rawArtist.equals(text(modelArtist.get(model)))&&b.rawArtist.equals(text(bindingArtist.get(binding)))
            &&b.badgeA==modelBadgeA.getBoolean(model)&&b.badgeA==bindingBadgeA.getBoolean(binding)
            &&b.badgeB==modelBadgeB.getBoolean(model)&&b.badgeB==bindingBadgeB.getBoolean(binding);
    }
    private static boolean labelsOwned(Bound b)throws Exception {TextView title=b.title.get(),artist=b.artist.get();if(title==null||artist==null||!b.lastTitle.equals(text(logicalTitle.get(title)))||!b.lastArtist.equals(text(artist.getText())))return false;String shown=text(title.getText());return shown.equals(b.lastTitle)||shown.equals(b.lastRendered);}
    static int refreshAttached(){if(!ready||Looper.getMainLooper()==null)return 0;serial.incrementAndGet();return schedule();}
    private static int schedule(){if(!posted.compareAndSet(false,true))return 0;Runnable task=()->{long requested=serial.get();try{List<Bound> copy;synchronized(rows){prune();copy=new ArrayList<>(rows);}for(Bound b:copy)apply(b,requested);}finally{posted.set(false);if(requested!=serial.get())schedule();}};if(main()){task.run();return 1;}if(new Handler(Looper.getMainLooper()).post(task))return 1;posted.set(false);return 0;}
    private static void beforeModel(Object model,Object binding){
        try{Bound b=findBinding(binding);if(b!=null&&(b.model.get()!=model||model==null||model.getClass()!=modelClass||modelCallback.get(model)!=b.callback.get()))forget(b.holder.get());}
        catch(Throwable failure){fail("model_binding",failure);}
    }
    private static Bound findBinding(Object binding){synchronized(rows){for(Bound b:rows)if(b.active&&b.binding.get()==binding)return b;}return null;}
    private static Bound findTitle(Object title){synchronized(rows){for(Bound b:rows)if(b.active&&b.title.get()==title)return b;}return null;}
    private static void forget(Object holder){synchronized(rows){for(int i=rows.size()-1;i>=0;i--)if(rows.get(i).holder.get()==holder)rows.remove(i).dispose();}}
    private static void prune(){for(int i=rows.size()-1;i>=0;i--){Bound b=rows.get(i);if(b.model.get()==null||b.callback.get()==null||b.owner.get()==null||b.holder.get()==null||b.binding.get()==null||b.root.get()==null)rows.remove(i).dispose();}}
    private static boolean either(String value,String original,String translated){return value.equals(original)||value.equals(translated);}
    private static boolean visible(View view){return view!=null&&view.isAttachedToWindow()&&view.isShown()&&view.getWindowVisibility()==View.VISIBLE&&view.getGlobalVisibleRect(new Rect());}
    private static boolean main(){return Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static String text(Object value){return Objects.toString(value,"");}
    private static Class<?> type(ClassLoader loader,String name)throws Exception{return Class.forName(name,false,loader);}
    private static Field field(Class<?> owner,String name,Class<?> value)throws Exception {Field f=owner.getDeclaredField(name);if(f.getType()!=value||Modifier.isStatic(f.getModifiers()))throw new IllegalStateException("Library row field contract");f.setAccessible(true);return f;}
    private static void fail(String stage,Throwable failure){Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;ContentLanguageTrace.failure("library_row_"+stage,cause);}
}
