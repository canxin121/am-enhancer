package cn.cxits.amenhancer;

import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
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
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Audited 6.5.3 collection rows freeze strings in Epoxy models. Read the exact
 * model's entity, observe only visible rows, and refresh owned labels in place.
 * Never rebuild a playlist, mutate its models, or replay artwork/playback work. */
final class ContentLanguageVisibleRows {
    private static final int MAX_ROWS=128;
    private static final String DECORATION_OWNER="cn.cxits.amenhancer.visible.row.decoration";
    private static final List<Bound> rows=new ArrayList<>();
    private static final AtomicLong serial=new AtomicLong();
    private static final AtomicBoolean posted=new AtomicBoolean();
    private static Class<?> modelClass,holderClass;
    private static Field entity,modelTitle,modelArtist,rootField,titleField,artistField,logicalTitle;
    private static Method formatter,isExplicit;
    private static Object[] decorations;
    private static boolean attempted;
    private static volatile boolean ready;
    private ContentLanguageVisibleRows(){}

    private static final class Bound implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener {
        final WeakReference<Object> model,owner,holder;
        final WeakReference<View> root;
        final WeakReference<TextView> title,artist;
        final String rawTitle,rawArtist;
        final boolean explicit;
        String lastTitle,lastArtist,lastRendered;
        ContentLanguageDisplayHooks.VisibleSnapshot identity;
        ViewTreeObserver observer;
        long refreshed=-1;
        boolean active=true;
        Bound(Object model,Object owner,Object holder,View root,TextView title,TextView artist,String rawTitle,String rawArtist,boolean explicit){
            this.model=new WeakReference<>(model);this.owner=new WeakReference<>(owner);this.holder=new WeakReference<>(holder);
            this.root=new WeakReference<>(root);this.title=new WeakReference<>(title);this.artist=new WeakReference<>(artist);
            this.rawTitle=rawTitle;this.rawArtist=rawArtist;this.explicit=explicit;
            lastTitle=rawTitle;lastArtist=rawArtist;lastRendered=text(title.getText());
        }
        void listen(){View view=root.get();if(view==null)return;view.addOnAttachStateChangeListener(this);if(view.isAttachedToWindow())attach();}
        void attach(){View view=root.get();if(view==null||!active)return;ViewTreeObserver next=view.getViewTreeObserver();if(next==observer)return;unwatch();if(next.isAlive()){observer=next;next.addOnPreDrawListener(this);}}
        void unwatch(){if(observer!=null&&observer.isAlive())observer.removeOnPreDrawListener(this);observer=null;}
        void dispose(){active=false;identity=null;unwatch();View view=root.get();if(view!=null)view.removeOnAttachStateChangeListener(this);}
        @Override public void onViewAttachedToWindow(View view){attach();apply(this,serial.get());}
        @Override public void onViewDetachedFromWindow(View view){unwatch();}
        @Override public boolean onPreDraw(){if(active&&visible(root.get())&&refreshed!=serial.get()&&ContentLanguageRuntime.isAuditedHost())apply(this,serial.get());return true;}
    }

    static synchronized void installVerified653(ClassLoader loader,Context context){
        if(attempted)return;attempted=true;
        try{
            if(context==null||!"com.apple.android.music".equals(context.getPackageName()))return;
            android.content.pm.PackageInfo info=context.getPackageManager().getPackageInfo("com.apple.android.music",0);
            if(!"6.5.3".equals(info.versionName)||info.versionCode!=1599)return;
            Class<?> base=type(loader,"m6.d"),media=type(loader,"com.apple.android.music.mediaapi.models.MediaEntity");
            modelClass=type(loader,"m6.e");holderClass=type(loader,"m6.d$a");
            if(modelClass.getSuperclass()!=base)throw new IllegalStateException("Visible row model ancestry");
            entity=field(base,"x",media);if(!Modifier.isFinal(entity.getModifiers()))throw new IllegalStateException("Visible row entity ownership");
            modelTitle=field(base,"M",String.class);modelArtist=field(base,"N",String.class);
            Class<?> custom=type(loader,"com.apple.android.music.common.views.CustomTextView");
            if(!TextView.class.isAssignableFrom(custom))throw new IllegalStateException("Visible row text type");
            rootField=field(holderClass,"a",View.class);titleField=field(holderClass,"f",custom);artistField=field(holderClass,"g",TextView.class);
            logicalTitle=field(custom,"g",CharSequence.class);
            isExplicit=media.getDeclaredMethod("isExplicit");if(isExplicit.getReturnType()!=boolean.class||Modifier.isStatic(isExplicit.getModifiers()))throw new IllegalStateException("Visible row explicit field");isExplicit.setAccessible(true);
            formatter=type(loader,"com.apple.android.music.utils.d1$a").getDeclaredMethod("c",custom,String.class,boolean.class);
            if(formatter.getReturnType()!=void.class||!Modifier.isStatic(formatter.getModifiers()))throw new IllegalStateException("Visible row title formatter");formatter.setAccessible(true);
            decorations=new Object[3];String[] names={"O","P","Q"};
            for(int i=0;i<names.length;i++){Field marker=custom.getDeclaredField(names[i]);if(!Modifier.isStatic(marker.getModifiers())||!Modifier.isFinal(marker.getModifiers())||!marker.getType().getName().startsWith(custom.getName()+"$"))throw new IllegalStateException("Visible row decoration");marker.setAccessible(true);decorations[i]=marker.get(null);if(decorations[i]==null)throw new IllegalStateException("Visible row marker");}
            Method bind=base.getDeclaredMethod("I",holderClass);
            if(bind.getReturnType()!=void.class||Modifier.isStatic(bind.getModifiers())||Modifier.isAbstract(bind.getModifiers()))throw new IllegalStateException("Visible row bind contract");bind.setAccessible(true);
            // h() may run later from the host's layout callback. Only an exact
            // owned input permits recording its decorated output; a known span
            // marker alone never grants ownership of arbitrary replacement text.
            Method decorate=custom.getDeclaredMethod("h");
            if(decorate.getReturnType()!=void.class||Modifier.isStatic(decorate.getModifiers())||!Modifier.isFinal(decorate.getModifiers()))throw new IllegalStateException("Visible row decoration method");decorate.setAccessible(true);
            XposedBridge.hookMethod(decorate,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    if(!ready||!main()||!(p.thisObject instanceof TextView))return;
                    try{Bound bound=findTitle((TextView)p.thisObject);if(bound!=null&&current(bound,bound.model.get(),bound.owner.get(),bound.holder.get(),bound.root.get(),bound.title.get(),bound.artist.get())
                            &&labelsOwned(bound,bound.title.get(),bound.artist.get()))p.setObjectExtra(DECORATION_OWNER,bound);}
                    catch(Throwable failure){fail("decoration_before",failure);}
                }
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(p.hasThrowable())return;Object value=p.getObjectExtra(DECORATION_OWNER);if(!(value instanceof Bound))return;
                    Bound bound=(Bound)value;TextView title=bound.title.get(),artist=bound.artist.get();
                    try{if(title==p.thisObject&&current(bound,bound.model.get(),bound.owner.get(),bound.holder.get(),bound.root.get(),title,artist)
                            &&bound.lastTitle.equals(text(logicalTitle.get(title)))&&bound.lastArtist.equals(text(artist.getText())))bound.lastRendered=text(title.getText());}
                    catch(Throwable failure){fail("decoration_after",failure);}
                }
            });
            XposedBridge.hookMethod(bind,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){if(main()&&p.args.length==1)forget(p.args[0]);}
                @Override protected void afterHookedMethod(MethodHookParam p){if(!p.hasThrowable()&&p.args.length==1)capture(p.thisObject,p.args[0]);}
            });
            ready=true;ContentLanguageTrace.event("CONTENT_VISIBLE_ROW_CONTRACT","stage","installed","profile","playlist_653","count","1","visual_verified","false");
        }catch(Throwable failure){fail("contract",failure);}
    }

    private static void capture(Object model,Object holder){
        if(!ready||!main()||model==null||model.getClass()!=modelClass||holder==null||holder.getClass()!=holderClass)return;
        try{
            Object owner=entity.get(model);View root=(View)rootField.get(holder);TextView title=(TextView)titleField.get(holder),artist=(TextView)artistField.get(holder);
            String rawTitle=text(modelTitle.get(model)),rawArtist=text(modelArtist.get(model));
            if(owner==null||root==null||title==null||artist==null||rawTitle.isEmpty()
                    ||!rawTitle.equals(text(logicalTitle.get(title)))||!rawArtist.equals(text(artist.getText()))
                    ||(!rawTitle.equals(text(title.getText()))&&!decorated(title.getText())))return;
            Bound bound=new Bound(model,owner,holder,root,title,artist,rawTitle,rawArtist,(Boolean)isExplicit.invoke(owner));
            synchronized(rows){prune();if(rows.size()>=MAX_ROWS)rows.remove(0).dispose();rows.add(bound);}
            bound.listen();apply(bound,serial.get());
        }catch(Throwable failure){fail("capture",failure);}
    }
    private static void apply(Bound bound,long requested){
        if(!ready||!main()||!ContentLanguageRuntime.isAuditedHost()||!visible(bound.root.get()))return;
        bound.refreshed=requested;
        try{
            Object model=bound.model.get(),owner=bound.owner.get(),holder=bound.holder.get();
            View root=bound.root.get();TextView title=bound.title.get(),artist=bound.artist.get();
            if(!current(bound,model,owner,holder,root,title,artist)||!labelsOwned(bound,title,artist))return;
            ContentLanguageDisplayHooks.VisibleSnapshot next=ContentLanguageDisplayHooks.captureVisibleSnapshot(owner);
            if(next==null||!"songs".equals(next.type))return;
            if(bound.identity==null){
                if(!either(bound.rawTitle,next.originalTitle,next.title)||!either(bound.rawArtist,next.originalArtist,next.artist))return;
            }else if(!ContentLanguageDisplayHooks.sameVisibleOwner(bound.identity,next))return;
            if(!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)||!current(bound,model,owner,holder,root,title,artist)||!visible(root)||!labelsOwned(bound,title,artist))return;
            bound.identity=next;int changed=0;
            if(!bound.lastTitle.equals(next.title)){
                formatter.invoke(null,title,next.title,bound.explicit);
                bound.lastTitle=next.title;bound.lastRendered=text(title.getText());changed++;
            }
            if(!current(bound,model,owner,holder,root,title,artist)||!visible(root)||!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)
                    ||!bound.lastArtist.equals(text(artist.getText())))return;
            if(!bound.lastArtist.equals(next.artist)){artist.setText(next.artist);bound.lastArtist=next.artist;changed++;}
            if(changed!=0)ContentLanguageTrace.event("CONTENT_VISIBLE_ROW_REFRESH","stage","labels_applied","profile","playlist_653","count",Integer.toString(changed),"visual_verified","false");
        }catch(Throwable failure){fail("refresh",failure);}
    }
    private static boolean current(Bound b,Object model,Object owner,Object holder,View root,TextView title,TextView artist)throws Exception {
        return b.active&&model!=null&&owner!=null&&holder!=null&&title!=null&&artist!=null
            &&model.getClass()==modelClass&&holder.getClass()==holderClass&&entity.get(model)==owner
            &&rootField.get(holder)==root&&titleField.get(holder)==title&&artistField.get(holder)==artist
            &&b.rawTitle.equals(text(modelTitle.get(model)))&&b.rawArtist.equals(text(modelArtist.get(model)))
            &&b.explicit==((Boolean)isExplicit.invoke(owner));
    }
    private static boolean labelsOwned(Bound b,TextView title,TextView artist)throws Exception {
        if(!b.lastTitle.equals(text(logicalTitle.get(title)))||!b.lastArtist.equals(text(artist.getText())))return false;
        String shown=text(title.getText());return shown.equals(b.lastTitle)||shown.equals(b.lastRendered);
    }
    private static boolean decorated(CharSequence value){if(!(value instanceof Spanned))return false;for(Object marker:decorations)if(((Spanned)value).getSpanStart(marker)>=0)return true;return false;}
    private static boolean either(String value,String original,String translated){return value.equals(original)||value.equals(translated);}
    static int refreshAttached(){if(!ready||Looper.getMainLooper()==null)return 0;serial.incrementAndGet();return scheduleRefresh();}
    private static int scheduleRefresh(){
        if(!posted.compareAndSet(false,true))return 0;
        Runnable task=()->{long requested=serial.get();try{List<Bound> copy;synchronized(rows){prune();copy=new ArrayList<>(rows);}for(Bound row:copy)apply(row,requested);}finally{posted.set(false);if(requested!=serial.get())scheduleRefresh();}};
        if(main()){task.run();return 1;}if(new Handler(Looper.getMainLooper()).post(task))return 1;posted.set(false);return 0;
    }
    private static Bound findTitle(TextView title){synchronized(rows){for(Bound b:rows)if(b.active&&b.title.get()==title)return b;}return null;}
    private static void forget(Object holder){synchronized(rows){for(int i=rows.size()-1;i>=0;i--)if(rows.get(i).holder.get()==holder)rows.remove(i).dispose();}}
    private static void prune(){for(int i=rows.size()-1;i>=0;i--){Bound b=rows.get(i);if(b.holder.get()==null||b.model.get()==null||b.owner.get()==null||b.root.get()==null)rows.remove(i).dispose();}}
    private static boolean visible(View view){return view!=null&&view.isAttachedToWindow()&&view.isShown()&&view.getWindowVisibility()==View.VISIBLE&&view.getGlobalVisibleRect(new Rect());}
    private static boolean main(){return Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static String text(Object value){return Objects.toString(value,"");}
    private static Class<?> type(ClassLoader loader,String name)throws Exception{return Class.forName(name,false,loader);}
    private static Field field(Class<?> owner,String name,Class<?> value)throws Exception {Field f=owner.getDeclaredField(name);if(f.getType()!=value||Modifier.isStatic(f.getModifiers()))throw new IllegalStateException("Visible row field contract");f.setAccessible(true);return f;}
    private static void fail(String stage,Throwable failure){Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;ContentLanguageTrace.failure("visible_row_"+stage,cause);}
}
