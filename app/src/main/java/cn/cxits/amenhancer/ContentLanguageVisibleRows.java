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
import java.util.Map;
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
    private static final String DIFFERENTIAL_OWNER="cn.cxits.amenhancer.visible.row.differential";
    private static final List<Bound> rows=new ArrayList<>();
    private static final AtomicLong serial=new AtomicLong();
    private static final AtomicBoolean posted=new AtomicBoolean();
    private static Field logicalTitle;
    private static final class Contract {
        final String profile;
        final boolean requireArtist;
        final Class<?> modelClass,holderClass;
        final Field entity,modelTitle,modelArtist,rootField,titleField,artistField;
        final Method bind,differentialBind;
        Contract(ClassLoader loader,String profile,String baseName,String modelName,String holderName,
                String entityName,String titleName,String artistName,String rootName,String titleViewName,String artistViewName,String artistViewType,String bindName,boolean requireArtist,String differentialName)throws Exception {
            this.profile=profile;this.requireArtist=requireArtist;Class<?> base=type(loader,baseName),media=type(loader,"com.apple.android.music.mediaapi.models.MediaEntity");
            modelClass=type(loader,modelName);holderClass=type(loader,holderName);
            if(modelClass.getSuperclass()!=base)throw new IllegalStateException("Visible row model ancestry");
            entity=field(base,entityName,media);if(!Modifier.isFinal(entity.getModifiers()))throw new IllegalStateException("Visible row entity ownership");
            modelTitle=field(base,titleName,String.class);modelArtist=field(base,artistName,String.class);
            rootField=field(holderClass,rootName,View.class);
            titleField=field(holderClass,titleViewName,type(loader,"com.apple.android.music.common.views.CustomTextView"));
            Class<?> artistType=type(loader,artistViewType);
            if(!TextView.class.isAssignableFrom(artistType))throw new IllegalStateException("Visible row subtitle type");
            artistField=field(holderClass,artistViewName,artistType);
            bind=base.getDeclaredMethod(bindName,holderClass);
            if(bind.getReturnType()!=void.class||Modifier.isStatic(bind.getModifiers())||Modifier.isAbstract(bind.getModifiers()))throw new IllegalStateException("Visible row bind contract");
            bind.setAccessible(true);
            differentialBind=differentialName==null?null:base.getDeclaredMethod(differentialName,holderClass,type(loader,"com.airbnb.epoxy.w"));
            if(differentialBind!=null){
                if(differentialBind.getReturnType()!=void.class||Modifier.isStatic(differentialBind.getModifiers())||!Modifier.isFinal(differentialBind.getModifiers()))throw new IllegalStateException("Visible differential bind contract");
                differentialBind.setAccessible(true);
            }
        }
    }
    private static Method formatter,isExplicit;
    private static Object[] decorations;
    private static boolean attempted;
    private static volatile boolean ready;
    private ContentLanguageVisibleRows(){}

    private static final class Bound implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener {
        final Contract contract;
        final WeakReference<Object> model,owner,holder;
        final WeakReference<View> root;
        final WeakReference<TextView> title,artist;
        final String rawTitle,rawArtist;
        final boolean explicit;
        String lastTitle,lastArtist,lastRendered;
        ContentLanguageDisplayHooks.VisibleSnapshot identity;
        ViewTreeObserver observer;
        long refreshed=-1;
        boolean active=true,artistIdentity;
        Bound(Contract contract,Object model,Object owner,Object holder,View root,TextView title,TextView artist,String rawTitle,String rawArtist,boolean explicit){
            this.contract=contract;this.model=new WeakReference<>(model);this.owner=new WeakReference<>(owner);this.holder=new WeakReference<>(holder);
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

    /** One synchronous differential bind may replace the model while keeping
     * its exact owner and rendered labels. This token grants no new row/source. */
    private static final class Rebind {
        final Bound previous;
        final ContentLanguageDisplayHooks.VisibleSnapshot identity;
        final String title,artist,rendered;
        final boolean artistIdentity;
        Rebind(Bound previous){this.previous=previous;identity=previous.identity;title=previous.lastTitle;artist=previous.lastArtist;rendered=previous.lastRendered;artistIdentity=previous.artistIdentity;}
        boolean matches(Contract contract,Object owner,Object holder,View root,TextView titleView,TextView artistView,String rawTitle,String rawArtist,boolean explicit)throws Exception {
            return previous.contract==contract&&previous.owner.get()==owner&&previous.holder.get()==holder&&previous.root.get()==root
                &&previous.title.get()==titleView&&previous.artist.get()==artistView&&previous.rawTitle.equals(rawTitle)&&previous.rawArtist.equals(rawArtist)&&previous.explicit==explicit
                &&title.equals(text(logicalTitle.get(titleView)))&&artist.equals(text(artistView.getText()))
                &&(text(titleView.getText()).equals(title)||text(titleView.getText()).equals(rendered));
        }
    }

    static synchronized void installVerified653(ClassLoader loader,Context context){
        if(attempted)return;attempted=true;
        try{
            if(context==null||!"com.apple.android.music".equals(context.getPackageName()))return;
            android.content.pm.PackageInfo info=context.getPackageManager().getPackageInfo("com.apple.android.music",0);
            if(!"6.5.3".equals(info.versionName)||info.versionCode!=1599)return;
            Class<?> media=type(loader,"com.apple.android.music.mediaapi.models.MediaEntity");
            Class<?> custom=type(loader,"com.apple.android.music.common.views.CustomTextView");
            if(!TextView.class.isAssignableFrom(custom))throw new IllegalStateException("Visible row text type");
            logicalTitle=field(custom,"g",CharSequence.class);
            isExplicit=media.getDeclaredMethod("isExplicit");if(isExplicit.getReturnType()!=boolean.class||Modifier.isStatic(isExplicit.getModifiers()))throw new IllegalStateException("Visible row explicit field");isExplicit.setAccessible(true);
            formatter=type(loader,"com.apple.android.music.utils.d1$a").getDeclaredMethod("c",custom,String.class,boolean.class);
            if(formatter.getReturnType()!=void.class||!Modifier.isStatic(formatter.getModifiers()))throw new IllegalStateException("Visible row title formatter");formatter.setAccessible(true);
            decorations=new Object[3];String[] names={"O","P","Q"};
            for(int i=0;i<names.length;i++){Field marker=custom.getDeclaredField(names[i]);if(!Modifier.isStatic(marker.getModifiers())||!Modifier.isFinal(marker.getModifiers())||!marker.getType().getName().startsWith(custom.getName()+"$"))throw new IllegalStateException("Visible row decoration");marker.setAccessible(true);decorations[i]=marker.get(null);if(decorations[i]==null)throw new IllegalStateException("Visible row marker");}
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
            int contracts=0;
            try{installContract(new Contract(loader,"playlist_653","m6.d","m6.e","m6.d$a","x","M","N","a","f","g","android.widget.TextView","I",true,null));contracts++;}
            catch(Throwable failure){fail("playlist_contract",failure);}
            // Album tracks have their own model/holder ABI. The typed album
            // controller cannot replay setData safely, so refresh only these
            // owned labels. J may replace the model while updating only a
            // checkbox, so reconcile that ownership without replaying I.
            try{installContract(new Contract(loader,"album_653","m6.b","m6.c","m6.a","k","l","x","a","b","c","com.apple.android.music.common.views.CustomTextView","I",false,"J"));contracts++;}
            catch(Throwable failure){fail("album_contract",failure);}
            try{TopSongs.install(loader);contracts++;}
            catch(Throwable failure){fail("top_songs_contract",failure);}
            ready=contracts!=0;
        }catch(Throwable failure){fail("contract",failure);}
    }

    private static void installContract(Contract contract){
        XposedBridge.hookMethod(contract.bind,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){if(main()&&p.args.length==1)forget(p.args[0]);}
            @Override protected void afterHookedMethod(MethodHookParam p){if(!p.hasThrowable()&&p.args.length==1)capture(contract,p.thisObject,p.args[0]);}
        });
        if(contract.differentialBind!=null)XposedBridge.hookMethod(contract.differentialBind,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                if(!main()||p.args.length!=2)return;Bound prior=findHolder(p.args[0]);
                if(prior==null||prior.model.get()==p.thisObject)return;
                try{if(prior.contract==contract&&current(prior,prior.model.get(),prior.owner.get(),prior.holder.get(),prior.root.get(),prior.title.get(),prior.artist.get())
                        &&labelsOwned(prior,prior.title.get(),prior.artist.get()))p.setObjectExtra(DIFFERENTIAL_OWNER,new Rebind(prior));}
                catch(Throwable failure){fail("differential_before",failure);}
                finally{forget(p.args[0]);}
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                if(p.hasThrowable()||!main()||p.args.length!=2)return;Bound bound=findHolder(p.args[0]);
                // The ordinary branch already ran I and installed its current
                // binding. The checkbox-only branch must adopt the new model.
                if(bound!=null&&bound.contract==contract&&bound.model.get()==p.thisObject)return;
                Object token=p.getObjectExtra(DIFFERENTIAL_OWNER);forget(p.args[0]);
                capture(contract,p.thisObject,p.args[0],token instanceof Rebind?(Rebind)token:null);
            }
        });
        ContentLanguageTrace.event("CONTENT_VISIBLE_ROW_CONTRACT","stage","installed","profile",contract.profile,"count","1","visual_verified","false");
    }
    private static void capture(Contract contract,Object model,Object holder){capture(contract,model,holder,null);}
    private static void capture(Contract contract,Object model,Object holder,Rebind retained){
        if(!ready||!main()||model==null||model.getClass()!=contract.modelClass||holder==null||holder.getClass()!=contract.holderClass)return;
        try{
            Object owner=contract.entity.get(model);View root=(View)contract.rootField.get(holder);TextView title=(TextView)contract.titleField.get(holder),artist=(TextView)contract.artistField.get(holder);
            String rawTitle=text(contract.modelTitle.get(model)),rawArtist=text(contract.modelArtist.get(model));
            if(owner==null||root==null||title==null||artist==null||rawTitle.isEmpty())return;
            boolean explicit=(Boolean)isExplicit.invoke(owner);
            boolean carry=retained!=null&&retained.matches(contract,owner,holder,root,title,artist,rawTitle,rawArtist,explicit);
            if(!carry&&(!rawTitle.equals(text(logicalTitle.get(title)))||!rawArtist.equals(text(artist.getText()))
                    ||(!rawTitle.equals(text(title.getText()))&&!decorated(title.getText()))))return;
            Bound bound=new Bound(contract,model,owner,holder,root,title,artist,rawTitle,rawArtist,explicit);
            if(carry){bound.identity=retained.identity;bound.artistIdentity=retained.artistIdentity;bound.lastTitle=retained.title;bound.lastArtist=retained.artist;bound.lastRendered=retained.rendered;}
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
            boolean artistIdentity=bound.identity==null?either(bound.rawArtist,next.originalArtist,next.artist):bound.artistIdentity;
            if(bound.identity==null){
                if(!either(bound.rawTitle,next.originalTitle,next.title)||(bound.contract.requireArtist&&!artistIdentity))return;
            }else if(!ContentLanguageDisplayHooks.sameVisibleOwner(bound.identity,next))return;
            if(!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)||!current(bound,model,owner,holder,root,title,artist)||!visible(root)||!labelsOwned(bound,title,artist))return;
            // Album subtitles may be duration or other host text. Only a proved
            // artist label participates in translation; title identity is still
            // checked against the owner's complete original metadata snapshot.
            String targetArtist=artistIdentity?next.artist:bound.rawArtist;
            bound.identity=next;bound.artistIdentity=artistIdentity;int changed=0;
            if(!bound.lastTitle.equals(next.title)){
                formatter.invoke(null,title,next.title,bound.explicit);
                bound.lastTitle=next.title;bound.lastRendered=text(title.getText());changed++;
            }
            if(!current(bound,model,owner,holder,root,title,artist)||!visible(root)||!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)
                    ||!bound.lastArtist.equals(text(artist.getText())))return;
            if(!bound.lastArtist.equals(targetArtist)){artist.setText(targetArtist);bound.lastArtist=targetArtist;changed++;}
            if(changed!=0)ContentLanguageTrace.event("CONTENT_VISIBLE_ROW_REFRESH","stage","labels_applied","profile",bound.contract.profile,"count",Integer.toString(changed),"visual_verified","false");
        }catch(Throwable failure){fail("refresh",failure);}
    }
    private static boolean current(Bound b,Object model,Object owner,Object holder,View root,TextView title,TextView artist)throws Exception {
        return b.active&&model!=null&&owner!=null&&holder!=null&&title!=null&&artist!=null
            &&model.getClass()==b.contract.modelClass&&holder.getClass()==b.contract.holderClass&&b.contract.entity.get(model)==owner
            &&b.contract.rootField.get(holder)==root&&b.contract.titleField.get(holder)==title&&b.contract.artistField.get(holder)==artist
            &&b.rawTitle.equals(text(b.contract.modelTitle.get(model)))&&b.rawArtist.equals(text(b.contract.modelArtist.get(model)))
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
        Runnable task=()->{long requested=serial.get();try{List<Bound> copy;synchronized(rows){prune();copy=new ArrayList<>(rows);}for(Bound row:copy)apply(row,requested);TopSongs.refresh(requested);}finally{posted.set(false);if(requested!=serial.get())scheduleRefresh();}};
        if(main()){task.run();return 1;}if(new Handler(Looper.getMainLooper()).post(task))return 1;posted.set(false);return 0;
    }
    private static Bound findHolder(Object holder){synchronized(rows){for(Bound b:rows)if(b.active&&b.holder.get()==holder)return b;}return null;}
    private static Bound findTitle(TextView title){synchronized(rows){for(Bound b:rows)if(b.active&&b.title.get()==title)return b;}return null;}
    private static void forget(Object holder){synchronized(rows){for(int i=rows.size()-1;i>=0;i--)if(rows.get(i).holder.get()==holder)rows.remove(i).dispose();}}
    private static void prune(){for(int i=rows.size()-1;i>=0;i--){Bound b=rows.get(i);if(b.holder.get()==null||b.model.get()==null||b.owner.get()==null||b.root.get()==null)rows.remove(i).dispose();}}
    /** The profile's horizontal chart freezes labels in e1, but the exact
     * binding owns independently dirty title/subtitle variables. Updating those
     * variables leaves the carousel, model identity, rank and artwork intact. */
    private static final class TopSongs {
        private static final String PREVIOUS="cn.cxits.amenhancer.visible.chart.previous";
        private static final List<ChartBound> bindings=new ArrayList<>();
        private static Class<?> modelClass,bindingClass,callbackClass,controllerClass,holderClass;
        private static Field modelTitle,modelCredit,modelCallback,callbackOwner,callbackController,callbackSection,bindingRoot,titleProperty,creditProperty,holderBinding;
        private static Method currentData,views,entities,credit,full,diff,execute,setVariable;
        static void install(ClassLoader loader)throws Exception{
            Class<?> media=type(loader,"com.apple.android.music.mediaapi.models.MediaEntity"),binding=type(loader,"androidx.databinding.ViewDataBinding");
            Class<?> base=type(loader,"com.airbnb.epoxy.l"),model=type(loader,"com.airbnb.epoxy.w"),callback=type(loader,"com.airbnb.epoxy.b0");
            Class<?> holder=type(loader,"com.airbnb.epoxy.u");holderClass=type(loader,"com.airbnb.epoxy.l$a");
            Class<?> profile=type(loader,"com.apple.android.music.profiles.BaseProfileEpoxyController"),relationship=type(loader,"com.apple.android.music.mediaapi.models.internals.Relationship");
            modelClass=type(loader,"com.apple.android.music.e1");bindingClass=type(loader,"n7.Hf");callbackClass=type(loader,"com.apple.android.music.profiles.d");controllerClass=type(loader,"com.apple.android.music.profiles.ArtistEpoxyController");
            Class<?> properties=type(loader,"n7.Gf");
            if(modelClass.getSuperclass()!=base||bindingClass.getSuperclass()!=properties||!binding.isAssignableFrom(properties)
                    ||!Modifier.isFinal(modelClass.getModifiers())||!Modifier.isFinal(bindingClass.getModifiers())||!Modifier.isFinal(callbackClass.getModifiers())
                    ||!callback.isAssignableFrom(callbackClass)||!profile.isAssignableFrom(controllerClass)||!holder.isAssignableFrom(holderClass))throw new IllegalStateException("Chart row ancestry");
            modelTitle=field(modelClass,"L",String.class);modelCredit=field(modelClass,"N",String.class);modelCallback=field(modelClass,"k",callback);
            callbackOwner=immutable(callbackClass,"c",media);callbackController=immutable(callbackClass,"a",profile);callbackSection=immutable(callbackClass,"b",String.class);
            bindingRoot=field(binding,"d",View.class);titleProperty=field(properties,"h0",String.class);creditProperty=field(properties,"j0",String.class);
            holderBinding=field(holderClass,"a",binding);
            currentData=method(profile,"getCurrentData",media);views=method(media,"getViews",Map.class);
            entities=method(relationship,"getEntities",java.lang.reflect.Array.newInstance(media,0).getClass());
            credit=type(loader,"f9.d$a").getDeclaredMethod("l",media);
            if(credit.getReturnType()!=String.class||!Modifier.isStatic(credit.getModifiers()))throw new IllegalStateException("Chart credit formatter");credit.setAccessible(true);
            full=method(modelClass,"J",void.class,binding);diff=method(modelClass,"K",void.class,model,binding);
            execute=method(bindingClass,"l",void.class);setVariable=method(bindingClass,"h0",boolean.class,int.class,Object.class);
            Method unbind=method(modelClass,"H",void.class,holder),unbindBridge=method(modelClass,"z",void.class,Object.class);
            hook(full,0);hook(diff,1);
            hookUnbind(unbind);hookUnbind(unbindBridge);
            XposedBridge.hookMethod(execute,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){if(!main())return;ChartBound bound=find(p.thisObject);if(bound!=null){if(p.hasThrowable())forget(p.thisObject);else apply(bound,serial.get());}}
            });
            ContentLanguageTrace.event("CONTENT_VISIBLE_ROW_CONTRACT","stage","installed","profile","artist_top_songs_653","count","1","visual_verified","false");
        }
        private static Field immutable(Class<?> owner,String name,Class<?> value)throws Exception{Field result=field(owner,name,value);if(!Modifier.isFinal(result.getModifiers()))throw new IllegalStateException("Chart callback ownership");return result;}
        private static Method method(Class<?> owner,String name,Class<?> result,Class<?>...parameters)throws Exception{
            Method method=owner.getMethod(name,parameters);if(method.getReturnType()!=result||Modifier.isStatic(method.getModifiers()))throw new IllegalStateException("Chart binding method");method.setAccessible(true);return method;
        }
        private static final class Source {
            final Object callback,owner,controller,parent,views,relationship;
            Source(Object callback,Object owner,Object controller,Object parent,Object views,Object relationship){this.callback=callback;this.owner=owner;this.controller=controller;this.parent=parent;this.views=views;this.relationship=relationship;}
        }
        private static Source source(Object model)throws Exception{
            if(model==null||model.getClass()!=modelClass)return null;
            Object callback=modelCallback.get(model);if(callback==null||callback.getClass()!=callbackClass||!"top-songs".equals(callbackSection.get(callback)))return null;
            Object owner=callbackOwner.get(callback),controller=callbackController.get(callback);
            if(owner==null||controller==null||controller.getClass()!=controllerClass)return null;
            Object parent=currentData.invoke(controller);if(parent==null)return null;
            Object page=views.invoke(parent);if(!(page instanceof Map))return null;
            Object relation=((Map<?,?>)page).get("top-songs");if(relation==null)return null;
            Object[] values=(Object[])entities.invoke(relation);boolean found=false;
            if(values!=null)for(int i=0;i<Math.min(values.length,512);i++)if(values[i]==owner){found=true;break;}
            if(!found||modelCallback.get(model)!=callback||callbackOwner.get(callback)!=owner||callbackController.get(callback)!=controller
                    ||currentData.invoke(controller)!=parent||views.invoke(parent)!=page||((Map<?,?>)page).get("top-songs")!=relation)return null;
            return new Source(callback,owner,controller,parent,page,relation);
        }
        private static final class ChartBound implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener {
            final WeakReference<Object> model,binding,owner,callback,controller,parent,views,relationship;
            final WeakReference<View> root;
            final String frozenTitle,frozenCredit;
            ContentLanguageDisplayHooks.VisibleSnapshot identity;
            String originalCredit,lastTitle,lastCredit;
            ViewTreeObserver observer;
            boolean active=true,owned,applying;
            long refreshed=-1;
            ChartBound(Object model,Object binding,View root,Source source)throws Exception{
                this.model=new WeakReference<>(model);this.binding=new WeakReference<>(binding);this.root=new WeakReference<>(root);
                owner=new WeakReference<>(source.owner);callback=new WeakReference<>(source.callback);controller=new WeakReference<>(source.controller);parent=new WeakReference<>(source.parent);
                views=new WeakReference<>(source.views);relationship=new WeakReference<>(source.relationship);
                frozenTitle=(String)modelTitle.get(model);frozenCredit=(String)modelCredit.get(model);lastTitle=frozenTitle;lastCredit=frozenCredit;
            }
            boolean same(Source value){return value!=null&&owner.get()==value.owner&&callback.get()==value.callback&&controller.get()==value.controller
                &&parent.get()==value.parent&&views.get()==value.views&&relationship.get()==value.relationship;}
            void inherit(ChartBound previous){
                if(previous!=null&&previous.owner.get()==owner.get()&&previous.controller.get()==controller.get()&&previous.parent.get()==parent.get()
                        &&previous.views.get()==views.get()&&previous.relationship.get()==relationship.get()&&previous.root.get()==root.get()
                        &&Objects.equals(frozenTitle,previous.frozenTitle)&&Objects.equals(frozenCredit,previous.frozenCredit)){
                    identity=previous.identity;originalCredit=previous.originalCredit;lastTitle=previous.lastTitle;lastCredit=previous.lastCredit;owned=previous.owned;
                }
            }
            void listen(){View view=root.get();if(view==null)return;view.addOnAttachStateChangeListener(this);if(view.isAttachedToWindow())attach();}
            void attach(){View view=root.get();if(view==null||!active)return;ViewTreeObserver next=view.getViewTreeObserver();if(next==observer)return;unwatch();if(next.isAlive()){observer=next;next.addOnPreDrawListener(this);}}
            void unwatch(){if(observer!=null&&observer.isAlive())observer.removeOnPreDrawListener(this);observer=null;}
            void dispose(){active=false;unwatch();View view=root.get();if(view!=null)view.removeOnAttachStateChangeListener(this);}
            @Override public void onViewAttachedToWindow(View view){attach();apply(this,serial.get());}
            @Override public void onViewDetachedFromWindow(View view){unwatch();}
            @Override public boolean onPreDraw(){if(active&&visible(root.get())&&refreshed!=serial.get())apply(this,serial.get());return true;}
        }
        private static void hook(Method method,int bindingIndex){
            XposedBridge.hookMethod(method,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){if(main())p.setObjectExtra(PREVIOUS,forget(p.args[bindingIndex]));}
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(!main())return;Object binding=p.args[bindingIndex];
                    if(p.hasThrowable()){forget(binding);return;}
                    if(binding==null||binding.getClass()!=bindingClass)return;
                    ChartBound nested=find(binding);if(nested!=null&&nested.model.get()==p.thisObject){apply(nested,serial.get());return;}
                    try{
                        Source source=source(p.thisObject);if(source==null)return;View root=(View)bindingRoot.get(binding);if(root==null||root.getTag()!=binding)return;
                        ChartBound next=new ChartBound(p.thisObject,binding,root,source);Object previous=p.getObjectExtra(PREVIOUS);
                        if(previous instanceof ChartBound)next.inherit((ChartBound)previous);
                        forget(binding);prune();if(bindings.size()>=MAX_ROWS)bindings.remove(0).dispose();bindings.add(next);next.listen();apply(next,serial.get());
                    }catch(Throwable failure){forget(binding);fail("chart_bind",failure);}
                }
            });
        }
        private static void hookUnbind(Method method){
            XposedBridge.hookMethod(method,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    if(!main()||p.args.length!=1||!holderClass.isInstance(p.args[0]))return;
                    try{Object binding=holderBinding.get(p.args[0]);ChartBound bound=find(binding);if(bound!=null&&bound.model.get()==p.thisObject)forget(binding);}
                    catch(Throwable failure){fail("chart_unbind",failure);}
                }
            });
        }
        private static ChartBound find(Object binding){for(ChartBound item:bindings)if(item.active&&item.binding.get()==binding)return item;return null;}
        private static ChartBound forget(Object binding){for(int i=bindings.size()-1;i>=0;i--){ChartBound item=bindings.get(i);if(item.binding.get()==binding){bindings.remove(i);item.dispose();return item;}}return null;}
        private static void prune(){for(int i=bindings.size()-1;i>=0;i--){ChartBound item=bindings.get(i);if(item.binding.get()==null||item.model.get()==null||item.owner.get()==null||item.root.get()==null)bindings.remove(i).dispose();}}
        private static boolean current(ChartBound item,Object binding,Object model)throws Exception{
            return item.active&&binding!=null&&binding.getClass()==bindingClass&&model!=null&&model.getClass()==modelClass&&find(binding)==item
                &&bindingRoot.get(binding)==item.root.get()&&item.root.get()!=null&&item.root.get().getTag()==binding
                &&Objects.equals(modelTitle.get(model),item.frozenTitle)&&Objects.equals(modelCredit.get(model),item.frozenCredit)&&item.same(source(model));
        }
        private static boolean owned(ChartBound item,Object binding)throws Exception{
            Object title=titleProperty.get(binding),subtitle=creditProperty.get(binding);
            return (Objects.equals(title,item.frozenTitle)||item.owned&&Objects.equals(title,item.lastTitle))
                &&(Objects.equals(subtitle,item.frozenCredit)||item.owned&&Objects.equals(subtitle,item.lastCredit));
        }
        private static String projectedCredit(Object owner)throws Exception{
            Object scope=ContentLanguageRenderHooks.beginLibraryRender(owner);if(scope==null)return null;
            try{return (String)credit.invoke(null,owner);}finally{ContentLanguageRenderHooks.endLibraryRender(scope);}
        }
        private static void apply(ChartBound item,long requested){
            if(!ready||!main()||!ContentLanguageRuntime.isAuditedHost()||item.applying||!visible(item.root.get()))return;
            item.refreshed=requested;Object binding=item.binding.get(),model=item.model.get(),owner=item.owner.get();item.applying=true;
            try{
                if(owner==null||!current(item,binding,model)||!owned(item,binding)){forget(binding);return;}
                ContentLanguageDisplayHooks.VisibleSnapshot next=ContentLanguageDisplayHooks.captureVisibleSnapshot(owner);
                if(next==null||!"songs".equals(next.type))return;
                String rawCredit=ContentLanguageDisplayHooks.withOriginalValues(()->(String)credit.invoke(null,owner));
                String targetCredit=projectedCredit(owner);
                if(item.identity==null){
                    if(!Objects.equals(item.frozenTitle,next.originalTitle)&&!Objects.equals(item.frozenTitle,next.title)
                            ||!Objects.equals(item.frozenCredit,rawCredit)&&!Objects.equals(item.frozenCredit,targetCredit))return;
                }else if(!ContentLanguageDisplayHooks.sameVisibleOwner(item.identity,next)||!Objects.equals(item.originalCredit,rawCredit)){forget(binding);return;}
                if(!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)||!current(item,binding,model)||!visible(item.root.get())||!owned(item,binding))return;
                item.identity=next;item.originalCredit=rawCredit;int changed=0;
                if(!Objects.equals(titleProperty.get(binding),next.title)){
                    if(!Boolean.TRUE.equals(setVariable.invoke(binding,420,next.title)))throw new IllegalStateException("Chart title variable rejected");changed++;
                }
                item.owned=true;item.lastTitle=next.title;
                if(!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)||!current(item,binding,model)||!visible(item.root.get())||!owned(item,binding)){withdraw(item,binding,model);return;}
                if(!Objects.equals(creditProperty.get(binding),targetCredit)){
                    if(!Boolean.TRUE.equals(setVariable.invoke(binding,402,targetCredit)))throw new IllegalStateException("Chart credit variable rejected");changed++;
                }
                item.lastCredit=targetCredit;
                if(!ContentLanguageDisplayHooks.isVisibleSnapshotCurrent(next)||!current(item,binding,model)){withdraw(item,binding,model);return;}
                if(changed!=0)ContentLanguageTrace.event("CONTENT_VISIBLE_ROW_REFRESH","stage","labels_applied","profile","artist_top_songs_653","count",Integer.toString(changed),"visual_verified","false");
            }catch(Throwable failure){forget(binding);fail("chart_refresh",failure);}finally{item.applying=false;}
        }
        private static void withdraw(ChartBound item,Object binding,Object model)throws Exception{
            if(!current(item,binding,model))return;
            if(Objects.equals(titleProperty.get(binding),item.lastTitle)){item.lastTitle=item.frozenTitle;setVariable.invoke(binding,420,item.frozenTitle);}
            if(Objects.equals(creditProperty.get(binding),item.lastCredit)){item.lastCredit=item.frozenCredit;setVariable.invoke(binding,402,item.frozenCredit);}
        }
        static void refresh(long requested){if(!main())return;prune();for(ChartBound item:new ArrayList<>(bindings))apply(item,requested);}
    }
    private static boolean visible(View view){return view!=null&&view.isAttachedToWindow()&&view.isShown()&&view.getWindowVisibility()==View.VISIBLE&&view.getGlobalVisibleRect(new Rect());}
    private static boolean main(){return Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static String text(Object value){return Objects.toString(value,"");}
    private static Class<?> type(ClassLoader loader,String name)throws Exception{return Class.forName(name,false,loader);}
    private static Field field(Class<?> owner,String name,Class<?> value)throws Exception {Field f=owner.getDeclaredField(name);if(f.getType()!=value||Modifier.isStatic(f.getModifiers()))throw new IllegalStateException("Visible row field contract");f.setAccessible(true);return f;}
    private static void fail(String stage,Throwable failure){Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;ContentLanguageTrace.failure("visible_row_"+stage,cause);}
}
