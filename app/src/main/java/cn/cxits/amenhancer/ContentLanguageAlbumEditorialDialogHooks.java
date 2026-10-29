package cn.cxits.amenhancer;

import android.os.Bundle;
import android.os.Looper;
import android.text.Html;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** One trusted Album More invocation may own one exact notes dialog. Arguments
 * and host models retain their originals; only its current audited controls use
 * the language snapshot. Recreated/unowned dialogs never infer album identity
 * from equal titles, matching HTML or a global current album. */
final class ContentLanguageAlbumEditorialDialogHooks {
    private static final String MUSIC="com.apple.android.music.",CREATING="amh.album.editorial.dialog.creating";
    private static final int LIMIT=8;
    private static final List<Origin> origins=new ArrayList<>();
    private static final ThreadLocal<Open> opening=new ThreadLocal<>();
    private static Field controllerAlbum,pageController,bindingRoot,titleView,notesView;
    private static Method notes,standard,getArguments,getView,rootBinding;
    private static Class<?> concreteBinding;
    private static String bodyKey,titleKey;
    private static boolean attempted;
    private static volatile boolean ready;
    private static int installed;
    private ContentLanguageAlbumEditorialDialogHooks(){}

    private static final class Open {
        final Object controller,owner,page;
        final ContentLanguageDisplayHooks.EditorialSnapshot anchor;
        final String title,document;
        final List<Origin> created=new ArrayList<>();
        Open(Object controller,Object owner,Object page,ContentLanguageDisplayHooks.EditorialSnapshot anchor){
            this.controller=controller;this.owner=owner;this.page=page;this.anchor=anchor;title=anchor.originalTitle;document=anchor.original;
        }
    }
    private static final class Origin {
        final WeakReference<Object> fragment,controller,owner,page;
        final Class<?> fragmentType;
        final boolean wide;
        final ContentLanguageDisplayHooks.EditorialSnapshot anchor;
        final String title,document;
        Bound bound;
        Origin(Object fragment,boolean wide,Open open){
            this.fragment=new WeakReference<>(fragment);fragmentType=fragment.getClass();this.wide=wide;
            controller=new WeakReference<>(open.controller);owner=new WeakReference<>(open.owner);page=new WeakReference<>(open.page);
            anchor=open.anchor;title=open.title;document=open.document;
        }
    }
    private static final class Bound {
        final Origin origin;
        final WeakReference<Object> binding;
        final WeakReference<View> root;
        final WeakReference<TextView> title,body;
        final Bundle arguments;
        CharSequence lastTitle,lastBody;
        String titleText,bodyText;
        Bound(Origin origin,Object binding,View root,TextView title,TextView body,Bundle arguments){
            this.origin=origin;this.binding=new WeakReference<>(binding);this.root=new WeakReference<>(root);
            this.title=new WeakReference<>(title);this.body=new WeakReference<>(body);this.arguments=arguments;
            lastTitle=title.getText();lastBody=body.getText();titleText=text(lastTitle);bodyText=text(lastBody);
        }
    }
    static synchronized void installVerified653(ClassLoader loader,Method notesGetter,Method standardGetter,Field ownerField,Field pageField){
        if(attempted)return;attempted=true;
        try{
            notes=notesGetter;standard=standardGetter;controllerAlbum=ownerField;pageController=pageField;
            Class<?> fragment=type(loader,"androidx.fragment.app.m"),data=type(loader,"androidx.databinding.ViewDataBinding");
            Class<?> baseBinding=type(loader,"n7.g2"),customText=type(loader,MUSIC+"common.views.CustomTextView");
            concreteBinding=type(loader,"n7.h2");
            if(concreteBinding.getSuperclass()!=baseBinding||!data.isAssignableFrom(baseBinding)||!TextView.class.isAssignableFrom(customText))throw new IllegalStateException("Unsupported editorial dialog binding ancestry");
            bindingRoot=field(data,"d",View.class,false);titleView=field(baseBinding,"T",customText,false);notesView=field(baseBinding,"U",customText,false);
            rootBinding=method(data,"o",data,true,View.class);
            getArguments=method(fragment,"getArguments",Bundle.class,false);getView=method(fragment,"getView",View.class,false);
            Class<?> keys=type(loader,MUSIC+"collection.mediaapi.fragment.v$a");
            bodyKey=(String)field(keys,"b",String.class,true).get(null);titleKey=(String)field(keys,"c",String.class,true).get(null);
            if(bodyKey==null||titleKey==null||bodyKey.equals(titleKey)||bodyKey.length()>256||titleKey.length()>256)throw new IllegalStateException("Unsupported editorial argument keys");
            Class<?> narrow=type(loader,MUSIC+"collection.mediaapi.fragment.t"),wide=type(loader,MUSIC+"collection.mediaapi.fragment.u");
            if(!fragment.isAssignableFrom(narrow)||!fragment.isAssignableFrom(wide))throw new IllegalStateException("Unsupported editorial dialog ancestry");
            Constructor<?> narrowConstructor=narrow.getDeclaredConstructor(),wideConstructor=wide.getDeclaredConstructor();
            Method narrowCreate=method(narrow,"onCreateView",View.class,false,LayoutInflater.class,ViewGroup.class,Bundle.class);
            Method wideCreate=method(wide,"onCreateView",View.class,false,LayoutInflater.class,ViewGroup.class,Bundle.class);
            constructed(narrowConstructor,false);constructed(wideConstructor,true);created(narrowCreate);created(wideCreate);ready=true;
            ContentLanguageTrace.event("CONTENT_EDITORIAL_DIALOG_CONTRACT","stage","installed","count",Integer.toString(installed),"visual_verified","false");
        }catch(Throwable failure){fail("contract",failure);}
    }
    static Object suspend(){Open previous=opening.get();opening.remove();return previous;}
    static void begin(Object controller,Object owner,Object page,ContentLanguageDisplayHooks.EditorialSnapshot anchor){
        if(!usable()||anchor==null||!ContentLanguageDisplayHooks.isEditorialSnapshotCurrent(anchor))return;
        try{if(controllerAlbum.get(controller)==owner&&pageController.get(controller)==page)opening.set(new Open(controller,owner,page,anchor));}
        catch(Throwable failure){fail("begin",failure);}
    }
    static void finish(Object previous,boolean failed){
        Open completed=opening.get();
        if(failed&&completed!=null)synchronized(origins){origins.removeAll(completed.created);}
        if(previous instanceof Open)opening.set((Open)previous);else opening.remove();
    }
    private static void constructed(Constructor<?> constructor,boolean wide){
        constructor.setAccessible(true);XposedBridge.hookMethod(constructor,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p){
                Open open=opening.get();if(open==null||p.hasThrowable()||!usable()||p.thisObject==null||p.thisObject.getClass()!=constructor.getDeclaringClass())return;
                try{
                    if(controllerAlbum.get(open.controller)!=open.owner||pageController.get(open.controller)!=open.page)return;
                    ContentLanguageDisplayHooks.EditorialSnapshot now=ContentLanguageDisplayHooks.captureEditorialSnapshot(open.owner,notes,standard);
                    if(!ContentLanguageDisplayHooks.sameEditorialOwner(open.anchor,now)||!ContentLanguageDisplayHooks.isEditorialSnapshotCurrent(now))return;
                    Origin origin=new Origin(p.thisObject,wide,open);
                    synchronized(origins){find(p.thisObject);if(origins.size()>=LIMIT)origins.remove(0);origins.add(origin);open.created.add(origin);}
                }catch(Throwable failure){fail("constructed",failure);}
            }
        });installed++;
    }
    private static void created(Method method){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){synchronized(origins){Origin origin=find(p.thisObject);if(origin!=null){origin.bound=null;p.setObjectExtra(CREATING,origin);}}}
            @Override protected void afterHookedMethod(MethodHookParam p){
                Object value=p.getObjectExtra(CREATING);if(!(value instanceof Origin)||p.hasThrowable()||!usable()||!(p.getResult() instanceof View))return;
                Origin origin=(Origin)value;
                synchronized(origins){
                    try{
                        if(find(p.thisObject)!=origin||!current(origin))return;
                        Bundle arguments=(Bundle)getArguments.invoke(p.thisObject);if(!arguments(origin,arguments))return;
                        View root=(View)p.getResult();Object binding=rootBinding.invoke(null,root);
                        if(binding==null||binding.getClass()!=concreteBinding||bindingRoot.get(binding)!=root)return;
                        TextView title=(TextView)titleView.get(binding),body=(TextView)notesView.get(binding);
                        if(title==null||body==null||!text(title.getText()).equals(text(origin.title))||!text(body.getText()).equals(text(render(origin.document,origin.wide))))return;
                        Bound bound=new Bound(origin,binding,root,title,body,arguments);origin.bound=bound;apply(bound,false);
                    }catch(Throwable failure){origin.bound=null;fail("created",failure);}
                }
            }
        });installed++;
    }
    private static boolean current(Origin origin)throws Exception{
        Object fragment=origin.fragment.get(),controller=origin.controller.get(),owner=origin.owner.get(),page=origin.page.get();
        return fragment!=null&&fragment.getClass()==origin.fragmentType&&controller!=null&&owner!=null&&page!=null
            &&controllerAlbum.get(controller)==owner&&pageController.get(controller)==page;
    }
    private static boolean arguments(Origin origin,Bundle value){
        // Audited k6.x.I0 writes empty strings for null source arguments in both
        // dialog variants. Match that Bundle representation without normalizing
        // the source snapshot: a later null/empty source change must still fail
        // sameEditorialOwner and the full original-document identity checks.
        return value!=null&&Objects.equals(value.getString(bodyKey),text(origin.document))
            &&Objects.equals(value.getString(titleKey),text(origin.title));
    }
    private static boolean bound(Bound item,boolean attached)throws Exception{
        Origin origin=item.origin;Object fragment=origin.fragment.get(),binding=item.binding.get();View root=item.root.get();
        TextView title=item.title.get(),body=item.body.get();
        return find(fragment)==origin&&origin.bound==item&&current(origin)&&binding!=null&&root!=null&&title!=null&&body!=null
            &&binding.getClass()==concreteBinding&&bindingRoot.get(binding)==root&&rootBinding.invoke(null,root)==binding
            &&titleView.get(binding)==title&&notesView.get(binding)==body&&getArguments.invoke(fragment)==item.arguments&&arguments(origin,item.arguments)
            &&(!attached||(getView.invoke(fragment)==root&&root.isAttachedToWindow()&&root.isShown()));
    }
    private static void apply(Bound item,boolean attached){
        if(!usable())return;
        try{
            if(!bound(item,attached))return;
            ContentLanguageDisplayHooks.EditorialSnapshot now=ContentLanguageDisplayHooks.captureEditorialSnapshot(item.origin.owner.get(),notes,standard);
            if(!ContentLanguageDisplayHooks.sameEditorialOwner(item.origin.anchor,now)||!ContentLanguageDisplayHooks.isEditorialSnapshotCurrent(now))return;
            TextView title=item.title.get(),body=item.body.get();
            if(title.getText()!=item.lastTitle||body.getText()!=item.lastBody||!text(item.lastTitle).equals(item.titleText)||!text(item.lastBody).equals(item.bodyText))return;
            CharSequence nextBody=render(now.value,item.origin.wide);String nextTitle=text(now.title);
            if(!ContentLanguageDisplayHooks.isEditorialSnapshotCurrent(now)||!bound(item,attached))return;
            boolean changed=!item.bodyText.equals(text(nextBody))||!item.titleText.equals(nextTitle);
            boolean stillOwned=write(item,title,body,nextTitle,nextBody);
            if(!ContentLanguageDisplayHooks.isEditorialSnapshotCurrent(now)){
                if(bound(item,attached))withdraw(item,title,body,text(now.originalTitle),render(now.original,item.origin.wide));
                trace("rejected","GENERATION_CHANGED_DURING_DIALOG");return;
            }
            if(!stillOwned){trace("rejected","CONTROL_CHANGED_DURING_DIALOG");return;}
            trace("applied",changed?"CURRENT_DIALOG_DOCUMENT":"UNCHANGED");
        }catch(Throwable failure){item.origin.bound=null;fail("apply",failure);}
    }
    private static boolean write(Bound item,TextView title,TextView body,String nextTitle,CharSequence nextBody){
        if(!text(title.getText()).equals(nextTitle))title.setText(nextTitle);
        if(!text(title.getText()).equals(nextTitle))return false;
        item.lastTitle=title.getText();item.titleText=text(item.lastTitle);
        // A title callback may replace the body independently. Keep that host
        // write instead of assuming both controls remained ours throughout.
        if(body.getText()!=item.lastBody||!text(item.lastBody).equals(item.bodyText))return false;
        if(!text(body.getText()).equals(text(nextBody))){if(item.origin.wide)body.setText(nextBody);else body.setText(nextBody,TextView.BufferType.SPANNABLE);}
        if(!text(body.getText()).equals(text(nextBody)))return false;
        item.lastBody=body.getText();item.bodyText=text(item.lastBody);return true;
    }
    private static void withdraw(Bound item,TextView title,TextView body,String originalTitle,CharSequence originalBody){
        if(title.getText()==item.lastTitle&&text(item.lastTitle).equals(item.titleText)){
            title.setText(originalTitle);item.lastTitle=title.getText();item.titleText=text(item.lastTitle);
        }
        if(body.getText()==item.lastBody&&text(item.lastBody).equals(item.bodyText)){
            if(item.origin.wide)body.setText(originalBody);else body.setText(originalBody,TextView.BufferType.SPANNABLE);
            item.lastBody=body.getText();item.bodyText=text(item.lastBody);
        }
    }
    @SuppressWarnings("deprecation") private static CharSequence render(String html,boolean wide){return wide?(html==null?null:Html.fromHtml(html,63,null,null)):Html.fromHtml(html==null?"":html.replace("\n","<br />"));}
    static void refreshAttached(){if(!usable())return;synchronized(origins){for(Origin origin:new ArrayList<>(origins)){if(origin.fragment.get()==null){origins.remove(origin);continue;}if(origin.bound!=null)apply(origin.bound,true);}}}
    static String diagnostics(){synchronized(origins){return "contracts="+installed+" dialogs="+origins.size();}}
    private static Origin find(Object fragment){for(int i=origins.size()-1;i>=0;i--){Origin origin=origins.get(i);Object value=origin.fragment.get();if(value==null)origins.remove(i);else if(value==fragment)return origin;}return null;}
    private static boolean usable(){return ready&&ContentLanguageRuntime.isAuditedHost()&&Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static String text(CharSequence text){return text==null?"":text.toString();}
    private static Class<?> type(ClassLoader loader,String name)throws ClassNotFoundException{return Class.forName(name,false,loader);}
    private static Field field(Class<?> owner,String name,Class<?> type,boolean isStatic)throws Exception{Field field=owner.getDeclaredField(name);if(field.getType()!=type||Modifier.isStatic(field.getModifiers())!=isStatic)throw new IllegalStateException("Unsupported editorial dialog field");field.setAccessible(true);return field;}
    private static Method method(Class<?> owner,String name,Class<?> result,boolean isStatic,Class<?>...parameters)throws Exception{Method method=owner.getDeclaredMethod(name,parameters);if(method.getReturnType()!=result||Modifier.isStatic(method.getModifiers())!=isStatic||Modifier.isAbstract(method.getModifiers()))throw new IllegalStateException("Unsupported editorial dialog method");method.setAccessible(true);return method;}
    private static void trace(String stage,String reason){ContentLanguageTrace.event("CONTENT_EDITORIAL_DIALOG_BIND","stage",stage,"reason",reason,"visual_verified","false");}
    private static void fail(String stage,Throwable failure){Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;ContentLanguageTrace.failure("editorial_dialog_"+stage,cause);}
}
