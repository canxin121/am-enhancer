package cn.cxits.amenhancer;

import android.app.Activity;
import android.os.Looper;
import android.os.Handler;
import android.view.View;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Apple Music 6.5.3's album-owned collapsing toolbar title.  This observes the
 * host's fragment title request and exact title callback, never TextView.setText
 * globally.  Album objects, controller properties and list models stay original. */
final class ContentLanguageAlbumToolbarDisplayHooks {
    private static final String MUSIC="com.apple.android.music.";
    private static final String EXTRA="amh.content.album.toolbar";
    private static final int MAIN_TITLE=0x7f0a0746,MAX_CLAIMS=16;
    private static final List<Claim> claims=new ArrayList<>();
    private static final AtomicLong applications=new AtomicLong();
    private static boolean attempted;
    private static volatile Contract contract;

    private static final class Contract {
        final Class<?> fragment,activity,callback,controller,album,titleType;
        final Field fragmentController,activityTitle,callbackActivity;
        final Method currentAlbum,getActivity,getView,isAdded,isResumed,isVisible,shouldNotify;
        final Method setTitle,update,onResume,onPause,onStop,onDestroyView,onScrolled,refreshViews,onFragmentChange;
        Contract(ClassLoader loader)throws Exception {
            fragment=type(loader,MUSIC+"collection.mediaapi.fragment.AlbumFragment");
            Class<?> base=type(loader,MUSIC+"common.BaseActivityFragment");
            Class<?> fragmentBase=type(loader,"androidx.fragment.app.m");
            activity=type(loader,MUSIC+"common.activity.BaseActivity");
            callback=type(loader,MUSIC+"common.activity.BaseActivity$5");
            controller=type(loader,MUSIC+"collection.mediaapi.controller.AlbumPageController");
            album=type(loader,MUSIC+"mediaapi.models.Album");
            titleType=type(loader,MUSIC+"common.views.CustomTextView");
            if(fragment.getSuperclass()!=base||!fragmentBase.isAssignableFrom(base)
                    ||!Activity.class.isAssignableFrom(activity)||!TextView.class.isAssignableFrom(titleType))
                throw new IllegalStateException("Unsupported album toolbar inheritance");
            fragmentController=field(fragment,"h",controller);
            activityTitle=field(activity,"l0",titleType);
            callbackActivity=field(callback,"this$0",activity);
            currentAlbum=method(controller,"getAlbum",album);
            getActivity=method(base,"getActivity",Activity.class);
            shouldNotify=method(base,"shouldNotify",boolean.class);
            getView=method(fragmentBase,"getView",View.class);
            isAdded=method(fragmentBase,"isAdded",boolean.class);
            isResumed=method(fragmentBase,"isResumed",boolean.class);
            isVisible=method(fragmentBase,"isVisible",boolean.class);
            setTitle=method(base,"setActionBarTitle",void.class,String.class);
            update=method(callback,"onUpdate",void.class,String.class);
            onResume=method(fragment,"onResume",void.class);
            onPause=method(fragment,"onPause",void.class);
            onStop=method(fragment,"onStop",void.class);
            onDestroyView=method(fragment,"onDestroyView",void.class);
            onScrolled=method(fragment,"onTitleViewScrolled",void.class,int.class,float.class);
            refreshViews=method(fragment,"refreshViews",void.class);
            onFragmentChange=method(fragment,"onFragmentChange",void.class,boolean.class);
        }
    }
    private static final class Claim {
        final WeakReference<Object> fragment;
        final WeakReference<Activity> activity;
        final String request;
        Bound bound;
        boolean paused;
        Claim(Object fragment,Activity activity,String request){
            this.fragment=new WeakReference<>(fragment);this.activity=new WeakReference<>(activity);this.request=request;
        }
    }
    private static final class Bound {
        final Claim claim;
        final WeakReference<Object> controller,owner;
        final WeakReference<View> root;
        final WeakReference<TextView> title;
        ContentLanguageDisplayHooks.HeaderSnapshot anchor;
        String last;
        boolean owned,applying,refreshPosted;
        long refreshRequests;
        Bound(Claim claim,Object controller,Object owner,View root,TextView title,ContentLanguageDisplayHooks.HeaderSnapshot anchor){
            this.claim=claim;this.controller=new WeakReference<>(controller);this.owner=new WeakReference<>(owner);
            this.root=new WeakReference<>(root);this.title=new WeakReference<>(title);this.anchor=anchor;
        }
    }
    private static final class NativePass {
        final Claim claim;final Bound bound;final String text;
        NativePass(Claim claim,Bound bound,String text){this.claim=claim;this.bound=bound;this.text=text;}
    }
    static synchronized void installVerified653(ClassLoader loader){
        if(attempted)return;attempted=true;
        try{
            Contract c=new Contract(loader);
            XposedBridge.hookMethod(c.setTitle,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    if(contract!=c||!main())return;
                    synchronized(claims){try{
                        Activity activity=(Activity)c.getActivity.invoke(p.thisObject);
                        if(activity==null||!c.activity.isInstance(activity)||!yes(c.shouldNotify,p.thisObject))return;
                        Claim previous=find(activity);if(previous!=null)claims.remove(previous);
                        // Another host fragment's title request revokes this shared
                        // Activity toolbar. A matching string is never an owner.
                        if(!ContentLanguageRuntime.isAuditedHost()||p.thisObject.getClass()!=c.fragment||!(p.args[0] instanceof String))return;
                        Claim next=new Claim(p.thisObject,activity,(String)p.args[0]);
                        next.paused=!yes(c.isResumed,p.thisObject);
                        if(claims.size()>=MAX_CLAIMS)claims.remove(0);claims.add(next);
                        p.setObjectExtra(EXTRA,next);
                        capture(c,next,previous==null?null:previous.bound);
                    }catch(Throwable failure){fail("request",failure);}}
                }
                @Override protected void afterHookedMethod(MethodHookParam p){
                    Object value=p.getObjectExtra(EXTRA);if(!(value instanceof Claim)||!main())return;
                    synchronized(claims){Claim next=(Claim)value;
                        if(find(next.activity.get())!=next)return;
                        if(p.hasThrowable()){claims.remove(next);return;}
                        refresh(c,next);
                    }
                }
            });
            XposedBridge.hookMethod(c.update,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    if(contract!=c||!main()||!ContentLanguageRuntime.isAuditedHost()||!(p.args[0] instanceof String))return;
                    synchronized(claims){try{
                        if(p.thisObject.getClass()!=c.callback)return;
                        Activity activity=(Activity)c.callbackActivity.get(p.thisObject);
                        Claim item=find(activity);if(item==null)return;
                        Bound bound=capture(c,item,null);
                        String incoming=(String)p.args[0];
                        if(bound!=null&&current(c,bound,true)
                                &&(incoming.equals(item.request)||incoming.equals(label(bound.anchor.originalTitle))))
                            p.setObjectExtra(EXTRA,new NativePass(item,bound,incoming));
                    }catch(Throwable failure){fail("native_before",failure);}}
                }
                @Override protected void afterHookedMethod(MethodHookParam p){
                    Object value=p.getObjectExtra(EXTRA);if(p.hasThrowable()||!(value instanceof NativePass)||!main())return;
                    synchronized(claims){try{
                        NativePass pass=(NativePass)value;
                        if(pass.claim.bound!=pass.bound||!current(c,pass.bound,true))return;
                        TextView title=pass.bound.title.get();
                        if(title==null||!text(title).equals(pass.text))return;
                        // Only this exact observed host callback may establish a
                        // fresh native write as ours; a public span is not proof.
                        pass.bound.last=pass.text;pass.bound.owned=true;
                        apply(c,pass.bound);
                    }catch(Throwable failure){fail("native_after",failure);}}
                }
            });
            lifecycle(c,c.onResume,true,false);lifecycle(c,c.onPause,false,true);
            lifecycle(c,c.onStop,false,true);lifecycle(c,c.onDestroyView,false,true);
            lifecycle(c,c.onScrolled,false,false);lifecycle(c,c.refreshViews,false,false);
            lifecycle(c,c.onFragmentChange,false,false);
            contract=c;
            trace("installed","ABI_VERIFIED",0);
        }catch(Throwable failure){fail("install",failure);}
    }
    private static void lifecycle(Contract c,Method method,boolean resumed,boolean leaving){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                if(contract!=c||!leaving||!main())return;
                synchronized(claims){for(Claim item:new ArrayList<>(claims))if(item.fragment.get()==p.thisObject){
                    item.paused=true;if(method==c.onDestroyView)claims.remove(item);
                }}
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                if(contract!=c||leaving||p.hasThrowable()||!main())return;
                synchronized(claims){try{discover(c,p.thisObject,resumed);}
                    catch(Throwable failure){fail("lifecycle",failure);}}
            }
        });
    }
    private static void discover(Contract c,Object fragment,boolean resumed)throws Exception {
        if(contract!=c||!main()||!ContentLanguageRuntime.isAuditedHost()||fragment==null
                ||fragment.getClass()!=c.fragment||!yes(c.shouldNotify,fragment))return;
        Activity activity=(Activity)c.getActivity.invoke(fragment);
        if(activity==null||!c.activity.isInstance(activity))return;
        Claim previous=find(activity);
        if(previous!=null&&previous.fragment.get()==fragment){
            if(resumed)previous.paused=false;
            if(previous.paused)return;
            if(previous.bound!=null&&current(c,previous.bound,false)){refresh(c,previous);return;}
        }
        if(!yes(c.isAdded,fragment)||!yes(c.isResumed,fragment)||!yes(c.isVisible,fragment))return;
        Object controller=c.fragmentController.get(fragment);
        if(controller==null||!c.controller.isInstance(controller))return;
        Object owner=c.currentAlbum.invoke(controller);
        ContentLanguageDisplayHooks.HeaderSnapshot snapshot=ContentLanguageDisplayHooks.captureHeaderSnapshot(owner);
        if(snapshot==null||!"albums".equals(snapshot.type)||!yes(c.shouldNotify,fragment))return;
        // A model can commit while its fragment is in the background; native
        // key=5 delivery then occurs only when it becomes the foreground owner.
        // Its audited, read-only shouldNotify() predicate authorizes discovery
        // at these exact Album lifecycle/scroll boundaries. The control still
        // must match this resource's raw title or a proven prior owned value.
        Claim next=new Claim(fragment,activity,label(snapshot.originalTitle));
        if(previous!=null)claims.remove(previous);
        if(claims.size()>=MAX_CLAIMS)claims.remove(0);claims.add(next);
        capture(c,next,previous==null?null:previous.bound);refresh(c,next);
    }
    private static Claim find(Activity activity){
        if(activity==null)return null;
        for(int i=claims.size()-1;i>=0;i--){Claim item=claims.get(i);
            if(item.activity.get()==null||item.fragment.get()==null){claims.remove(i);continue;}
            if(item.activity.get()==activity)return item;
        }return null;
    }
    private static Bound capture(Contract c,Claim item,Bound previous)throws Exception {
        if(contract!=c||!main()||!ContentLanguageRuntime.isAuditedHost()||find(item.activity.get())!=item)return null;
        if(item.bound!=null)return current(c,item.bound,false)?item.bound:null;
        Object fragment=item.fragment.get();Activity activity=item.activity.get();
        if(fragment==null||activity==null||fragment.getClass()!=c.fragment||c.getActivity.invoke(fragment)!=activity
                ||!yes(c.shouldNotify,fragment))return null;
        Object controller=c.fragmentController.get(fragment);
        if(controller==null||!c.controller.isInstance(controller))return null;
        Object owner=c.currentAlbum.invoke(controller);
        View root=(View)c.getView.invoke(fragment);TextView title=(TextView)c.activityTitle.get(activity);
        if(owner==null||root==null||title==null||title.getId()!=MAIN_TITLE||activity.findViewById(MAIN_TITLE)!=title)return null;
        ContentLanguageDisplayHooks.HeaderSnapshot snapshot=ContentLanguageDisplayHooks.captureHeaderSnapshot(owner);
        if(snapshot==null||!"albums".equals(snapshot.type)
                ||!(item.request.equals(label(snapshot.originalTitle))||item.request.equals(label(snapshot.title))))return null;
        Bound next=new Bound(item,controller,owner,root,title,snapshot);
        if(previous!=null&&previous.claim.fragment.get()==fragment&&previous.controller.get()==controller
                &&previous.owner.get()==owner&&previous.root.get()==root&&previous.title.get()==title
                &&ContentLanguageDisplayHooks.sameHeaderOwner(previous.anchor,snapshot)){
            next.last=previous.last;next.owned=previous.owned;
        }
        item.bound=next;return next;
    }
    private static boolean current(Contract c,Bound bound,boolean visible)throws Exception {
        Claim item=bound.claim;Object fragment=item.fragment.get(),controller=bound.controller.get(),owner=bound.owner.get();
        Activity activity=item.activity.get();View root=bound.root.get();TextView title=bound.title.get();
        if(contract!=c||!main()||!ContentLanguageRuntime.isAuditedHost()||find(activity)!=item||item.bound!=bound
                ||fragment==null||activity==null||controller==null||owner==null||root==null||title==null
                ||fragment.getClass()!=c.fragment||c.getActivity.invoke(fragment)!=activity||!yes(c.shouldNotify,fragment)
                ||c.fragmentController.get(fragment)!=controller||c.currentAlbum.invoke(controller)!=owner
                ||c.getView.invoke(fragment)!=root||c.activityTitle.get(activity)!=title
                ||title.getId()!=MAIN_TITLE||activity.findViewById(MAIN_TITLE)!=title)return false;
        return !visible||!item.paused&&yes(c.isAdded,fragment)&&yes(c.isResumed,fragment)&&yes(c.isVisible,fragment)
            &&root.isAttachedToWindow()&&root.isShown()&&title.isAttachedToWindow()&&title.isShown();
    }
    private static void refresh(Contract c,Claim item){
        try{Bound bound=capture(c,item,null);if(bound!=null)apply(c,bound);}
        catch(Throwable failure){fail("refresh",failure);}
    }
    private static void apply(Contract c,Bound bound){
        if(!main())return;
        long request=++bound.refreshRequests;
        if(bound.applying)return;bound.applying=true;
        try{
            if(!current(c,bound,true))return;
            Object owner=bound.owner.get();TextView title=bound.title.get();
            ContentLanguageDisplayHooks.HeaderSnapshot snapshot=ContentLanguageDisplayHooks.captureHeaderSnapshot(owner);
            if(!ContentLanguageDisplayHooks.sameHeaderOwner(bound.anchor,snapshot))return;
            String shown=text(title);
            if(!(shown.equals(label(snapshot.originalTitle))||bound.owned&&shown.equals(label(bound.last))))return;
            if(!ContentLanguageDisplayHooks.isHeaderSnapshotCurrent(snapshot)||!current(c,bound,true))return;
            String next=label(snapshot.title);boolean changed=!shown.equals(next);
            bound.last=next;bound.owned=true;
            if(changed)title.setText(next);
            // Text callbacks can synchronously navigate or withdraw the cache.
            // Never repair the title of a replacement page or replacement view.
            if(!current(c,bound,true))return;
            if(!ContentLanguageDisplayHooks.isHeaderSnapshotCurrent(snapshot)){
                ContentLanguageDisplayHooks.HeaderSnapshot now=ContentLanguageDisplayHooks.captureHeaderSnapshot(owner);
                if(ContentLanguageDisplayHooks.sameHeaderOwner(bound.anchor,now)&&current(c,bound,true)&&text(title).equals(next)){
                    bound.last=label(now.originalTitle);title.setText(bound.last);
                }
                trace("rejected","CHANGED_DURING_APPLY",0);return;
            }
            if(!bound.anchor.hasCatalog&&snapshot.hasCatalog)bound.anchor=snapshot;
            if(changed){
                applications.incrementAndGet();
                trace("applied","CURRENT_SNAPSHOT",1);
            }
        }catch(Throwable failure){fail("apply",failure);}
        finally{
            bound.applying=false;
            // A cache/config notification may arrive synchronously during the
            // host's text callback. Keep its final refresh instead of dropping
            // it behind the reentrancy guard; never recurse inside setText.
            if(bound.refreshRequests!=request)schedule(c,bound);
        }
    }
    private static void schedule(Contract c,Bound bound){
        if(bound.refreshPosted)return;bound.refreshPosted=true;
        try{
            if(!new Handler(Looper.getMainLooper()).post(()->{
                synchronized(claims){
                    bound.refreshPosted=false;
                    try{if(current(c,bound,true))apply(c,bound);}
                    catch(Throwable failure){fail("posted",failure);}
                }
            }))bound.refreshPosted=false;
        }catch(Throwable failure){bound.refreshPosted=false;fail("post",failure);}
    }
    static void refreshAttached(){
        Contract c=contract;if(c==null||!main()||!ContentLanguageRuntime.isAuditedHost())return;
        synchronized(claims){for(Claim item:new ArrayList<>(claims))refresh(c,item);}
    }
    static String diagnostics(){synchronized(claims){return "claims="+claims.size()+" applications="+applications.get();}}
    private static boolean yes(Method method,Object owner)throws Exception{return Boolean.TRUE.equals(method.invoke(owner));}
    private static boolean main(){return Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static String text(TextView view){CharSequence value=view.getText();return value==null?"":value.toString();}
    private static String label(String value){return value==null?"":value;}
    private static Class<?> type(ClassLoader loader,String name)throws ClassNotFoundException{return Class.forName(name,false,loader);}
    private static Field field(Class<?> owner,String name,Class<?> expected)throws Exception{
        Field field=owner.getDeclaredField(name);if(field.getType()!=expected||Modifier.isStatic(field.getModifiers()))throw new IllegalStateException("Unsupported album toolbar field");field.setAccessible(true);return field;
    }
    private static Method method(Class<?> owner,String name,Class<?> result,Class<?>...parameters)throws Exception{
        Method method=owner.getDeclaredMethod(name,parameters);if(method.getReturnType()!=result||Modifier.isStatic(method.getModifiers())||Modifier.isAbstract(method.getModifiers()))throw new IllegalStateException("Unsupported album toolbar method");method.setAccessible(true);return method;
    }
    private static void trace(String stage,String reason,int changed){ContentLanguageTrace.event("CONTENT_HEADER_BIND","stage",stage,"profile","album_toolbar","reason",reason,"changed_mask",Integer.toString(changed),"source","header_binding","visual_verified","false");}
    private static void fail(String stage,Throwable failure){
        Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;
        if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;
        ContentLanguageTrace.failure("album_toolbar_"+stage,cause);
    }
}
