package cn.cxits.amenhancer;

import android.os.Handler;
import android.os.Looper;
import android.graphics.Rect;
import android.text.Spanned;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Exact 6.5.3 queue/history label bindings. No adapter notification, item-list
 * replacement, row bind replay, artwork work, scroll or playback operation. */
final class ContentLanguageQueueDisplayHooks {
    private static final int MAX_BINDINGS=128;
    private static final List<Bound> bindings=new ArrayList<>();
    private static final AtomicBoolean posted=new AtomicBoolean();
    private static final AtomicLong serial=new AtomicLong(),applications=new AtomicLong();
    private static Class<?> mediaClass,metadataClass;
    private static Field metadata,title,artist,album,logicalTitle;
    private static Object[] decorations;
    private static Method formatTitle;
    private static boolean attempted;
    private static volatile boolean ready;
    private ContentLanguageQueueDisplayHooks(){}

    private static final class Layout {
        final Class<?> implementation;
        final Field item,root,titleView,artistView,explicit;
        final Method execute;
        Layout(ClassLoader loader,String implementation,String base,String item,String explicit)throws Exception {
            this.implementation=type(loader,implementation);
            Class<?> parent=type(loader,base),text=type(loader,"com.apple.android.music.common.views.CustomTextView");
            if(this.implementation.getSuperclass()!=parent||!TextView.class.isAssignableFrom(text))throw new IllegalStateException("Queue binding ancestry");
            this.item=field(parent,item,mediaClass);this.explicit=field(parent,explicit,boolean.class);
            titleView=field(parent,"V",text);artistView=field(parent,"U",text);
            root=field(type(loader,"androidx.databinding.ViewDataBinding"),"d",View.class);
            execute=this.implementation.getDeclaredMethod("l");
            if(execute.getReturnType()!=void.class||Modifier.isStatic(execute.getModifiers())||!Modifier.isFinal(execute.getModifiers()))throw new IllegalStateException("Queue binding execution");
            execute.setAccessible(true);
        }
    }
    private static final class Bound implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener {
        final WeakReference<Object> binding,item,source;
        final WeakReference<View> root;
        final WeakReference<TextView> titleView,artistView;
        final Layout layout;
        final String[] baseline;
        String lastTitle,lastArtist,lastRendered;
        long refreshed=-1;
        ViewTreeObserver observer;
        boolean explicit;
        Bound(Object binding,Object item,Object source,Layout layout,View root,TextView titleView,TextView artistView,String[] baseline,boolean explicit) {
            this.binding=new WeakReference<>(binding);this.item=new WeakReference<>(item);this.source=new WeakReference<>(source);this.layout=layout;
            this.root=new WeakReference<>(root);this.titleView=new WeakReference<>(titleView);this.artistView=new WeakReference<>(artistView);this.baseline=baseline;
            lastTitle=baseline[0];lastArtist=baseline[1];lastRendered=text(titleView.getText());this.explicit=explicit;
        }
        void listen(){View view=root.get();if(view==null)return;view.addOnAttachStateChangeListener(this);if(view.isAttachedToWindow())attach();}
        void attach(){View view=root.get();if(view==null)return;ViewTreeObserver next=view.getViewTreeObserver();if(next==observer)return;unwatch();if(next.isAlive()){observer=next;next.addOnPreDrawListener(this);}}
        void unwatch(){if(observer!=null&&observer.isAlive())observer.removeOnPreDrawListener(this);observer=null;}
        void dispose(){unwatch();View view=root.get();if(view!=null)view.removeOnAttachStateChangeListener(this);}
        @Override public void onViewAttachedToWindow(View view){attach();apply(this,serial.get());}
        @Override public void onViewDetachedFromWindow(View view){unwatch();}
        @Override public boolean onPreDraw(){
            View view=root.get();if(visible(view)&&refreshed!=serial.get()&&ContentLanguageRuntime.isAuditedHost())apply(this,serial.get());
            return true;
        }
    }

    static synchronized void installVerified653(ClassLoader loader,android.content.Context context){
        if(attempted)return;attempted=true;
        try {
            if(context==null)return;
            android.content.pm.PackageInfo info=context.getPackageManager().getPackageInfo("com.apple.android.music",0);
            if(!"com.apple.android.music".equals(context.getPackageName())||!"6.5.3".equals(info.versionName)||info.versionCode!=1599)return;
            mediaClass=type(loader,"v3.t");metadataClass=type(loader,"v3.v");metadata=field(mediaClass,"d",metadataClass);
            title=field(metadataClass,"a",CharSequence.class);artist=field(metadataClass,"b",CharSequence.class);album=field(metadataClass,"c",CharSequence.class);
            Class<?> text=type(loader,"com.apple.android.music.common.views.CustomTextView");logicalTitle=field(text,"g",CharSequence.class);
            decorations=new Object[3];String[] names={"O","P","Q"};
            for(int i=0;i<names.length;i++){Field marker=text.getDeclaredField(names[i]);if(!Modifier.isStatic(marker.getModifiers())||!Modifier.isFinal(marker.getModifiers())||!marker.getType().getName().startsWith(text.getName()+"$"))throw new IllegalStateException("Queue title decoration");marker.setAccessible(true);decorations[i]=marker.get(null);if(decorations[i]==null)throw new IllegalStateException("Queue title marker");}
            formatTitle=type(loader,"n7.l2").getDeclaredMethod("b",text,boolean.class,CharSequence.class);
            if(formatTitle.getReturnType()!=void.class||!Modifier.isStatic(formatTitle.getModifiers()))throw new IllegalStateException("Queue title formatter");formatTitle.setAccessible(true);
            Layout[] layouts={new Layout(loader,"n7.xe","n7.we","X","d0"),new Layout(loader,"n7.ze","n7.ye","Z","h0")};
            for(Layout layout:layouts)XposedBridge.hookMethod(layout.execute,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){if(!p.hasThrowable())capture(p.thisObject,layout);}
            });
            ready=true;ContentLanguageTrace.event("CONTENT_QUEUE_BINDING_CONTRACT","stage","installed","profile","apple_653","count","2","visual_verified","false");
        }catch(Throwable failure){fail("contract",failure);}
    }
    private static void capture(Object binding,Layout layout){
        if(!main()||!ready||binding==null||binding.getClass()!=layout.implementation)return;
        try {
            Object item=layout.item.get(binding),source=item==null?null:metadata.get(item);
            View root=(View)layout.root.get(binding);TextView titleView=(TextView)layout.titleView.get(binding),artistView=(TextView)layout.artistView.get(binding);
            Bound previous=find(binding);
            if(previous!=null&&previous.item.get()==item&&previous.source.get()==source&&previous.root.get()==root
                    &&previous.titleView.get()==titleView&&previous.artistView.get()==artistView&&Arrays.equals(previous.baseline,labels(source))){
                // An unrelated host binding pass may retain our current labels or
                // legitimately restore the immutable metadata's original labels.
                String logical=text(logicalTitle.get(titleView)),artistText=text(artistView.getText());
                if((logical.equals(previous.lastTitle)||logical.equals(previous.baseline[0]))
                        &&(artistText.equals(previous.lastArtist)||artistText.equals(previous.baseline[1]))
                        &&(text(titleView.getText()).equals(logical)||decorated(titleView.getText())||text(titleView.getText()).equals(previous.lastRendered))){
                    previous.lastTitle=logical;previous.lastArtist=artistText;previous.lastRendered=text(titleView.getText());
                    previous.explicit=layout.explicit.getBoolean(binding);previous.refreshed=-1;apply(previous,serial.get());return;
                }
            }
            forget(binding);
            if(item==null||item.getClass()!=mediaClass||source==null||source.getClass()!=metadataClass||root==null||titleView==null||artistView==null)return;
            String[] raw=labels(source);String shown=text(titleView.getText());
            if(raw[0].isEmpty()||!raw[0].equals(text(logicalTitle.get(titleView)))||!raw[1].equals(text(artistView.getText()))
                    ||(!shown.equals(raw[0])&&!decorated(titleView.getText())))return;
            Bound bound=new Bound(binding,item,source,layout,root,titleView,artistView,raw,layout.explicit.getBoolean(binding));
            synchronized(bindings){prune();if(bindings.size()>=MAX_BINDINGS)bindings.remove(0).dispose();bindings.add(bound);}
            bound.listen();apply(bound,serial.get());
        }catch(Throwable failure){fail("capture",failure);}
    }
    private static void apply(Bound bound,long requested){
        if(!main()||!ready||!ContentLanguageRuntime.isAuditedHost())return;
        View root=bound.root.get();if(!visible(root))return;
        bound.refreshed=requested;
        try {
            Object binding=bound.binding.get(),item=bound.item.get(),source=bound.source.get();
            TextView titleView=bound.titleView.get(),artistView=bound.artistView.get();
            if(!current(bound,binding,item,source,root,titleView,artistView))return;
            if(!titleOwned(bound,titleView)||!bound.lastArtist.equals(text(artistView.getText())))return;
            long epoch=ContentLanguageRuntime.projectionGeneration();
            Object projected=ContentLanguageMediaMetadataHooks.projectExisting(source);
            if(projected==null||projected.getClass()!=metadataClass)return;
            String[] target=labels(projected);
            if(epoch!=ContentLanguageRuntime.projectionGeneration()||!ContentLanguageRuntime.isAuditedHost()
                    ||!current(bound,binding,item,source,root,titleView,artistView)||!titleOwned(bound,titleView)
                    ||!bound.lastArtist.equals(text(artistView.getText())))return;
            int changed=0;
            if(!bound.lastTitle.equals(target[0])){
                titleView.setText((CharSequence)title.get(projected));
                formatTitle.invoke(null,titleView,bound.explicit,(CharSequence)title.get(projected));
                bound.lastTitle=target[0];bound.lastRendered=text(titleView.getText());changed++;
            }
            // The host title formatter may synchronously rebind or hide this row.
            // Retain our last title write, but never apply its artist to a new owner.
            if(epoch!=ContentLanguageRuntime.projectionGeneration()||!ContentLanguageRuntime.isAuditedHost()
                    ||!current(bound,binding,item,source,root,titleView,artistView)||!titleOwned(bound,titleView)
                    ||!bound.lastArtist.equals(text(artistView.getText())))return;
            if(!bound.lastArtist.equals(target[1])){artistView.setText((CharSequence)artist.get(projected));bound.lastArtist=target[1];changed++;}
            if(changed!=0){applications.incrementAndGet();ContentLanguageTrace.event("CONTENT_QUEUE_BINDING_REFRESH","stage","labels_applied","count",Integer.toString(changed),"visual_verified","false");}
        }catch(Throwable failure){fail("refresh",failure);}
    }
    private static boolean current(Bound b,Object binding,Object item,Object source,View root,TextView t,TextView a)throws Exception {
        return binding!=null&&item!=null&&source!=null&&t!=null&&a!=null&&binding.getClass()==b.layout.implementation
            &&b.layout.item.get(binding)==item&&metadata.get(item)==source&&b.layout.root.get(binding)==root
            &&b.layout.titleView.get(binding)==t&&b.layout.artistView.get(binding)==a
            &&b.layout.explicit.getBoolean(binding)==b.explicit&&Arrays.equals(b.baseline,labels(source))
            &&visible(root);
    }
    private static boolean titleOwned(Bound b,TextView view)throws Exception {
        if(!b.lastTitle.equals(text(logicalTitle.get(view))))return false;
        String shown=text(view.getText());return shown.equals(b.lastRendered)||shown.equals(b.lastTitle)||decorated(view.getText());
    }
    private static boolean decorated(CharSequence value){
        if(!(value instanceof Spanned))return false;
        for(Object marker:decorations)if(((Spanned)value).getSpanStart(marker)>=0)return true;
        return false;
    }
    /** Called from the serialized cache owner as well as the main UI thread. */
    static int refreshAttached(){
        if(!ready||Looper.getMainLooper()==null)return 0;serial.incrementAndGet();return scheduleRefresh();
    }
    private static int scheduleRefresh(){
        if(!posted.compareAndSet(false,true))return 0;
        Runnable refresh=()->{long requested=serial.get();try{List<Bound> copy;synchronized(bindings){prune();copy=new ArrayList<>(bindings);}for(Bound bound:copy)apply(bound,requested);}finally{posted.set(false);if(requested!=serial.get())scheduleRefresh();}};
        if(main()){refresh.run();return 1;}
        if(new Handler(Looper.getMainLooper()).post(refresh))return 1;posted.set(false);return 0;
    }
    private static Bound find(Object binding){synchronized(bindings){prune();for(Bound b:bindings)if(b.binding.get()==binding)return b;}return null;}
    private static void forget(Object binding){synchronized(bindings){for(int i=bindings.size()-1;i>=0;i--)if(bindings.get(i).binding.get()==binding)bindings.remove(i).dispose();}}
    private static void prune(){for(int i=bindings.size()-1;i>=0;i--)if(bindings.get(i).binding.get()==null||bindings.get(i).root.get()==null)bindings.remove(i).dispose();}
    private static String[] labels(Object value)throws Exception {return value==null?null:new String[]{text(title.get(value)),text(artist.get(value)),text(album.get(value))};}
    private static String text(Object value){return Objects.toString(value,"");}
    private static boolean visible(View view){return view!=null&&view.isAttachedToWindow()&&view.isShown()
        &&view.getWindowVisibility()==View.VISIBLE&&view.getGlobalVisibleRect(new Rect());}
    private static boolean main(){return Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static Class<?> type(ClassLoader loader,String name)throws Exception{return Class.forName(name,false,loader);}
    private static Field field(Class<?> owner,String name,Class<?> value)throws Exception {Field f=owner.getDeclaredField(name);if(f.getType()!=value||Modifier.isStatic(f.getModifiers()))throw new IllegalStateException("Queue binding field");f.setAccessible(true);return f;}
    private static void fail(String stage,Throwable failure){Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;ContentLanguageTrace.failure("queue_binding_"+stage,cause);}
}
