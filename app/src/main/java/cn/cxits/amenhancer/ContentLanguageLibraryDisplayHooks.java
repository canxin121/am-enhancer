package cn.cxits.amenhancer;

import android.os.Looper;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Exact Apple 6.5.3 Compose library-row contract. A title read subscribes that
 * row's existing composition to a module-owned snapshot state. Activating a
 * language cache changes only this epoch state; Compose reruns the current row
 * and the normal identity-checked display getters. No host model, list, player
 * state, database, composition slot or remembered Apple state is replaced.
 */
final class ContentLanguageLibraryDisplayHooks {
    private static final String ENTITY="com.apple.android.music.mediaapi.models.";
    private static final String EXTRA="amh.content.library.compose";
    private static final int MAX_VIEWS=16;
    private static final Map<Class<?>,String> allowed=new HashMap<>();
    private static final List<ViewState> views=new ArrayList<>();
    private static final ThreadLocal<Frame> frames=new ThreadLocal<>();
    private static final AtomicLong reads=new AtomicLong(),updates=new AtomicLong();
    private static Class<?> composerClass,stateClass;
    private static Method consume,factory,stateRead,stateWrite,id,type,persistentId,attributes;
    private static Object localView;
    private static boolean attempted;
    private static volatile boolean ready;
    private static long desiredRevision;
    private ContentLanguageLibraryDisplayHooks(){}

    private static final class Identity {
        final Object owner,attributes;
        final String id,type;
        final long persistent,generation;
        Identity(Object owner,Object attributes,String id,String type,long persistent,long generation) {
            this.owner=owner;this.attributes=attributes;this.id=id;this.type=type;this.persistent=persistent;this.generation=generation;
        }
        boolean same(Identity other) {
            return other!=null&&owner==other.owner&&attributes==other.attributes
                &&Objects.equals(id,other.id)&&type.equals(other.type)&&persistent==other.persistent&&generation==other.generation;
        }
    }
    private static final class Frame {
        final Frame prior;
        final Identity identity;
        final Object composer;
        Object renderScope;
        boolean rawGuard;
        Frame(Frame prior,Identity identity,Object composer){this.prior=prior;this.identity=identity;this.composer=composer;}
    }
    private static final class ViewState implements ViewTreeObserver.OnGlobalLayoutListener {
        final WeakReference<View> view;
        final Object state;
        long revision;
        boolean shown;
        WeakReference<ViewTreeObserver> observer;
        ViewState(View view,Object state,long revision){this.view=new WeakReference<>(view);this.state=state;this.revision=revision;shown=visible(view);}
        void detach(){
            ViewTreeObserver old=observer==null?null:observer.get();observer=null;shown=false;
            if(old!=null&&old.isAlive())old.removeOnGlobalLayoutListener(this);
        }
        void dispose(){
            detach();View current=view.get();
            if(current!=null)current.removeOnAttachStateChangeListener(attachment);
        }
        void attach(View view){
            detach();if(!view.isAttachedToWindow())return;ViewTreeObserver next=view.getViewTreeObserver();
            if(next!=null&&next.isAlive()){next.addOnGlobalLayoutListener(this);observer=new WeakReference<>(next);}
            shown=visible(view);
        }
        @Override public void onGlobalLayout(){
            View current=view.get();if(current==null)return;
            boolean currentVisible=visible(current);
            if(currentVisible&&!shown)ContentLanguageRenderHooks.requestRefresh();
            shown=currentVisible;
        }
    }

    /** Invoked only by the independently verified 6.5.3 render profile. */
    static synchronized void installVerified653(ClassLoader loader) {
        if(attempted)return;attempted=true;
        try {
            Class<?> entity=load(loader,ENTITY+"MediaEntity"),composer=load(loader,"z0.m");
            composerClass=load(loader,"z0.o");
            Class<?> local=load(loader,"z0.z"),localConcrete=load(loader,"z0.z1");
            stateClass=load(loader,"z0.w0");
            Class<?> stateBase=load(loader,"z0.n1");
            if(!composer.isAssignableFrom(composerClass)||!local.isAssignableFrom(localConcrete)
                    ||stateClass.getSuperclass()!=stateBase)throw new IllegalStateException("Unsupported library compose ancestry");
            Method row=load(loader,"b7.T").getDeclaredMethod("k",entity,int.class,
                load(loader,"com.apple.android.music.library2.LibraryViewModel"),
                load(loader,"com.apple.android.music.library3.g"),load(loader,"com.apple.android.music.library3.h"),
                composer,int.class);
            require(row,void.class,true);
            Method title=entity.getDeclaredMethod("getTitle");require(title,String.class,false);
            id=entity.getDeclaredMethod("getId");require(id,String.class,false);
            type=entity.getDeclaredMethod("getType");require(type,String.class,false);
            persistentId=entity.getDeclaredMethod("getPersistentId");require(persistentId,Long.class,false);
            attributes=entity.getDeclaredMethod("getAttributes");
            require(attributes,load(loader,ENTITY+"internals.Attributes"),false);
            consume=composerClass.getDeclaredMethod("y",local);require(consume,Object.class,false);
            factory=load(loader,"b7.T0").getDeclaredMethod("k",Object.class);require(factory,stateClass,true);
            stateRead=stateBase.getDeclaredMethod("getValue");require(stateRead,Object.class,false);
            stateWrite=stateBase.getDeclaredMethod("setValue",Object.class);require(stateWrite,void.class,false);
            Field localField=load(loader,"androidx.compose.ui.platform.AndroidCompositionLocals_androidKt").getDeclaredField("f");
            if(localField.getType()!=localConcrete||!Modifier.isPublic(localField.getModifiers())
                    ||!Modifier.isStatic(localField.getModifiers())||!Modifier.isFinal(localField.getModifiers()))
                throw new IllegalStateException("Unsupported library LocalView contract");
            localView=localField.get(null);
            if(localView==null||localView.getClass()!=localConcrete)throw new IllegalStateException("Missing library LocalView");
            Map<Class<?>,String> classes=new HashMap<>();
            for(String[] spec:new String[][]{{"Song","songs"},{"LibrarySong","library-songs"},
                    {"Album","albums"},{"LibraryAlbum","library-albums"},{"Artist","artists"},{"LibraryArtist","library-artists"},
                    {"Playlist","playlists"},{"LibraryPlaylist","library-playlists"}}) {
                Class<?> owner=load(loader,ENTITY+spec[0]);
                if(!entity.isAssignableFrom(owner))throw new IllegalStateException("Unsupported library entity ancestry");
                classes.put(owner,spec[1]);
            }
            allowed.putAll(classes);
            hookRow(row);hookRead(title);
            ready=true;
            ContentLanguageTrace.event("CONTENT_LIBRARY_RENDER","stage","installed","profile","apple_653","count","2","visual_verified","false");
        } catch(Throwable failure){fail("contract",failure);}
    }
    private static Class<?> load(ClassLoader loader,String name)throws ClassNotFoundException{return Class.forName(name,false,loader);}
    private static void require(Method method,Class<?> result,boolean isStatic) {
        int flags=method.getModifiers();
        if(method.getReturnType()!=result||Modifier.isStatic(flags)!=isStatic||!Modifier.isPublic(flags)||Modifier.isAbstract(flags))
            throw new IllegalStateException("Unsupported library compose member");
    }
    /** LocalView is the page root, not a per-item coordinate. A retained page
     * must intersect the visible window before it can admit foreground work. */
    private static boolean visible(View view) {
        return view!=null&&view.isAttachedToWindow()&&view.isShown()
            &&view.getWindowVisibility()==View.VISIBLE&&view.getGlobalVisibleRect(new Rect());
    }
    private static boolean usable() {
        return ready&&Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();
    }
    /** This is a read/recomposition identity, never a catalog or source alias. */
    private static Identity identity(Object owner)throws Exception {
        if(owner==null||!allowed.containsKey(owner.getClass()))return null;
        return ContentLanguageDisplayHooks.withOriginalValues(()->{
            String kind=(String)type.invoke(owner),key=(String)id.invoke(owner);
            Object data=attributes.invoke(owner),nativeId=persistentId.invoke(owner);
            long persistent=nativeId instanceof Long?((Long)nativeId).longValue():0;
            String expected=allowed.get(owner.getClass());
            // The audited native LibraryPlaylist reports "playlists" while an
            // API library-playlist reports "library-playlists". This only grants
            // a row/recomposition scope; DisplayHooks still verifies its exact
            // native fields and official source before projecting any text.
            boolean nativePlaylist="library-playlists".equals(expected)&&"playlists".equals(kind);
            if((!expected.equals(kind)&&!nativePlaylist)||(key!=null&&key.length()>192)||data==null)return null;
            // Native library rows may have only a persistent ID. This grants
            // a current-row subscription, not a catalog association: the
            // DisplayHooks identity still queues its ordinary native proof.
            if((key==null||key.isEmpty())&&(!expected.startsWith("library-")||persistent==0))return null;
            return new Identity(owner,data,key,kind,persistent,ContentLanguageRuntime.projectionGeneration());
        });
    }
    private static boolean current(Frame frame)throws Exception {
        return usable()&&frame.identity.generation==ContentLanguageRuntime.projectionGeneration()
            &&frame.identity.same(identity(frame.identity.owner));
    }
    private static void hookRow(Method row) {
        XposedBridge.hookMethod(row,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if(!usable()||!ContentLanguageDisplayHooks.renderAttributeAccessAllowed()
                        ||p.args[5]==null||p.args[5].getClass()!=composerClass)return;
                try {
                    Identity identity=identity(p.args[0]);
                    if(identity==null)return;
                    Frame frame=new Frame(frames.get(),identity,p.args[5]);
                    frames.set(frame);p.setObjectExtra(EXTRA,frame);
                }catch(Throwable failure){fail("row_enter",failure);}
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Object value=p.getObjectExtra(EXTRA);if(!(value instanceof Frame))return;
                Frame frame=(Frame)value;
                try{closeScope(frame);if(frame.rawGuard){frame.rawGuard=false;ContentLanguageDisplayHooks.leaveOriginalValues();}}
                finally{if(frame.prior==null)frames.remove();else frames.set(frame.prior);}
            }
        });
    }
    private static void hookRead(Method title) {
        XposedBridge.hookMethod(title,new XC_MethodHook(10000){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Frame frame=frames.get();
                if(frame==null||p.thisObject!=frame.identity.owner||!ContentLanguageDisplayHooks.renderAttributeAccessAllowed())return;
                try {
                    if(frame.renderScope!=null){
                        if(!current(frame)){closeScope(frame);original(frame);trace("skipped","IDENTITY_OR_GENERATION_CHANGED",0);}
                        return;
                    }
                    // The real row has opened its restart group before reading its
                    // title. Subscribe even before attachment or Runtime readiness:
                    // reading a module epoch never grants display/source authority.
                    Object root=consume.invoke(frame.composer,localView);
                    if(!(root instanceof View)){original(frame);return;}
                    View view=(View)root;
                    ViewState state=state(view);
                    if(state==null){original(frame);return;}
                    stateRead.invoke(state.state);
                    boolean project=visible(view)&&ContentLanguageRuntime.isAuditedHost()&&current(frame);
                    if(project)frame.renderScope=ContentLanguageRenderHooks.beginLibraryRender(frame.identity.owner);
                    if(frame.renderScope==null)original(frame);
                    reads.incrementAndGet();trace("subscribed",frame.renderScope==null?"ORIGINAL_ONLY":"CURRENT_ROW",1);
                }catch(Throwable failure){closeScope(frame);original(frame);fail("snapshot_read",failure);}
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                Frame frame=frames.get();
                if(frame==null||p.thisObject!=frame.identity.owner||!ContentLanguageDisplayHooks.renderAttributeAccessAllowed())return;
                try{if(p.hasThrowable()||!current(frame))closeScope(frame);}
                catch(Throwable failure){closeScope(frame);fail("snapshot_identity",failure);}
            }
        });
    }
    private static void original(Frame frame){
        if(!frame.rawGuard){ContentLanguageDisplayHooks.enterOriginalValues();frame.rawGuard=true;}
    }
    private static void closeScope(Frame frame) {
        Object token=frame.renderScope;frame.renderScope=null;
        if(token!=null)ContentLanguageRenderHooks.endLibraryRender(token);
    }
    private static ViewState state(View view)throws Exception {
        for(int i=views.size()-1;i>=0;i--){
            ViewState state=views.get(i);View prior=state.view.get();
            if(prior==null){state.dispose();views.remove(i);}else if(prior==view)return state;
        }
        if(views.size()>=MAX_VIEWS){
            // Navigation can leave old Compose roots strongly retained by the
            // host. Retire one owned subscription rather than permanently
            // refusing all later visible pages. Prefer a hidden/detached/offscreen root.
            int retired=0;
            for(int i=0;i<views.size();i++){
                View candidate=views.get(i).view.get();
                if(!visible(candidate)){retired=i;break;}
            }
            views.remove(retired).dispose();
        }
        Object state=factory.invoke(null,Long.valueOf(desiredRevision));
        if(state==null||state.getClass()!=stateClass)throw new IllegalStateException("Unexpected library snapshot state");
        ViewState next=new ViewState(view,state,desiredRevision);
        views.add(next);view.addOnAttachStateChangeListener(attachment);next.attach(view);return next;
    }
    private static final View.OnAttachStateChangeListener attachment=new View.OnAttachStateChangeListener(){
        @Override public void onViewAttachedToWindow(View view){
            for(ViewState state:views)if(state.view.get()==view){state.attach(view);break;}
            ContentLanguageRenderHooks.requestRefresh();
        }
        @Override public void onViewDetachedFromWindow(View view){
            for(ViewState state:views)if(state.view.get()==view){state.detach();break;}
        }
    };
    /** Main-thread writes affect only states allocated by this class. */
    static void refreshAttached(long revision) {
        if(!usable())return;
        desiredRevision=revision;int changed=0;
        for(int i=views.size()-1;i>=0;i--){
            ViewState state=views.get(i);View view=state.view.get();
            if(view==null){state.dispose();views.remove(i);continue;}
            if(!view.isAttachedToWindow()||state.revision==revision)continue;
            try {
                // An attached but hidden composition also receives the epoch, so
                // it cannot retain old text when its host later reveals it.
                // The row hook admits acquisition only after its LocalView is visible in the window.
                stateWrite.invoke(state.state,Long.valueOf(revision));
                state.revision=revision;changed++;
            }catch(Throwable failure){fail("snapshot_write",failure);}
        }
        if(changed!=0){updates.addAndGet(changed);trace("invalidated","MODULE_STATE_ONLY",changed);}
    }
    static String diagnostics(){return "ready="+ready+" snapshot_reads="+reads.get()+" state_updates="+updates.get();}
    private static void trace(String stage,String reason,int count){
        ContentLanguageTrace.event("CONTENT_LIBRARY_RENDER","stage",stage,"reason",reason,"count",Integer.toString(count),"visual_verified","false");
    }
    private static void fail(String stage,Throwable error) {
        Throwable cause=error instanceof InvocationTargetException&&error.getCause()!=null?error.getCause():error;
        if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;
        ContentLanguageTrace.failure("library_render_"+stage,cause);
    }
}
