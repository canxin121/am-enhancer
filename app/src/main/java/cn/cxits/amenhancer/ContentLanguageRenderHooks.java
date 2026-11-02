package cn.cxits.amenhancer;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;
import android.graphics.Rect;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Audited 6.5.3 UI render boundaries, not a global background getter override.
 * Epoxy copies labels on its build thread: both scoped projection and a visible
 * page rebuild are needed. DisplayHooks' raw conversion/hash/persistence guards
 * remain authoritative. No host label or playback identity is written here.
 */
final class ContentLanguageRenderHooks {
    private static final String ENTITY="com.apple.android.music.mediaapi.models.MediaEntity";
    private static final String ATTRIBUTES="com.apple.android.music.mediaapi.models.internals.Attributes";
    private static final String ENTERED="cn.cxits.amenhancer.render.entered";
    private static final String CATALOG_SOURCE="cn.cxits.amenhancer.render.catalog_source";
    private static final int MAX_CONTROLLERS=48,MAX_VIEWS=64,MAX_ATTRIBUTES=512;
    private static final Object AMBIGUOUS=new Object();
    private static final java.util.function.Predicate<Object> SEARCH_SOURCE_REJECTED=owner->false;
    private static final ThreadLocal<Scope> scope=new ThreadLocal<>();
    private static final List<Controller> controllers=new ArrayList<>();
    private static final List<RecyclerObservation> views=new ArrayList<>();
    private static final List<SearchDemand> searchDemands=new ArrayList<>();
    private static final AtomicBoolean posted=new AtomicBoolean();
    private static final AtomicBoolean observationPosted=new AtomicBoolean();
    private static final Object scheduleLock=new Object();
    private static final Runnable refreshAction=ContentLanguageRenderHooks::refreshAttached;
    private static final Runnable observationAction=ContentLanguageRenderHooks::observeAttachedNow;
    private static Handler refreshHandler;
    private static boolean delayedHostRetry;
    // Main-thread state only. Settled frames never scan controller records;
    // only owners deferred by the current refresh are eligible for recovery.
    private static long deferredFrameSerial=-1;
    private static List<Controller> deferredFrames=new ArrayList<>();
    private static final AtomicLong refreshSerial=new AtomicLong(),passes=new AtomicLong(),refreshes=new AtomicLong();
    private static volatile Method recyclerAdapter, childPosition, childCount, childAt, itemCount;
    private static long retrySerial=-1;
    private static int retryCount;
    private static final int MAX_VISIBLE_REBINDS=64,MAX_DEFERRED_RETRIES=3,MAX_SEARCH_DEMANDS=128;
    private static int installed;
    private static boolean attempted, profileResolved;
    private static volatile boolean profileReady,attributeReady;
    private static SearchSourceContract searchSourceContract;
    private enum Mode { REQUEST, PASSIVE, REBIND, PAGED }
    private static final class Scope {
        int depth=1;
        final long generation=ContentLanguageRuntime.projectionGeneration();
        final IdentityHashMap<Object,Object> attributes=new IdentityHashMap<>();
        final Object onlyOwner;
        Scope(){this(null);}
        Scope(Object owner){onlyOwner=owner;}
    }
    private static final class LibraryScope {
        final Scope prior,current;
        final Object catalogSource;
        LibraryScope(Scope prior,Object owner){
            this.prior=prior;current=new Scope(owner);
            catalogSource=ContentLanguageDisplayHooks.beginCatalogArtistSource(null);
        }
    }
    private static final class AttributeOwner {
        final Object owner, proof;
        AttributeOwner(Object owner,Object proof){this.owner=owner;this.proof=proof;}
    }
    private static final class Profile {
        final String name; final Mode mode; final Method adapter,refresh,pending;
        Profile(String n,Mode m,Method a,Method r,Method p){name=n;mode=m;adapter=a;refresh=r;pending=p;}
    }
    private static final class Controller {
        final WeakReference<Object> owner; final Profile profile;
        long completedSerial=-1;
        Controller(Object o,Profile p){owner=new WeakReference<>(o);profile=p;}
    }
    private ContentLanguageRenderHooks(){}
    static synchronized void install(ClassLoader loader){
        if(attempted)return;attempted=true;
        // Language hooks install before Application.attach. Resolve the host
        // release once at attach, never through Binder from a display getter.
        if(HostRuntime.context!=null){installProfile(loader,HostRuntime.context);return;}
        try{
            Method attach=Application.class.getDeclaredMethod("attach",Context.class);
            XposedBridge.hookMethod(attach,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(!p.hasThrowable()&&p.args.length==1&&p.args[0] instanceof Context)
                        installProfile(loader,(Context)p.args[0]);
                }
            });
        }catch(Throwable e){failure("profile_attach",e);}
    }
    private static synchronized void installProfile(ClassLoader loader,Context context){
        if(profileResolved)return;profileResolved=true;
        try{
            if(!"com.apple.android.music".equals(context.getPackageName())
                    || !"6.5.3".equals(context.getPackageManager().getPackageInfo("com.apple.android.music",0).versionName)){
                ContentLanguageTrace.event("CONTENT_RENDER_CONTRACT","stage","skipped","profile","apple_653","reason","UNSUPPORTED_RELEASE","audited","false");return;
            }
        }catch(Throwable e){failure("profile_version",e);return;}
        profileReady=true;
        ContentLanguageDisplayHooks.installRepresentative653(loader);
        ContentLanguageArtistOriginHooks.installVerified653(loader);
        try{searchSourceContract=new SearchSourceContract(loader);}
        catch(Throwable e){failure("search_source_contract",e);}
        try{installRecycler(loader);}catch(Throwable e){failure("recycler_contract",e);}
        try{installAttributes(loader);}catch(Throwable e){failure("attribute_contract",e);}
        ContentLanguageHeaderDisplayHooks.installVerified653(loader);
        ContentLanguageBiographyDisplayHooks.installVerified653(loader);
        ContentLanguageLibraryDisplayHooks.installVerified653(loader);
        ContentLanguageQueueDisplayHooks.installVerified653(loader,context);
        ContentLanguageVisibleRows.installVerified653(loader,context);
        ContentLanguagePagedRows.installVerified653(loader,context);
        ContentLanguageLibraryRows.installVerified653(loader,context);
        // These concrete descriptors were checked against actual 6.5.3 DEX.
        controller(loader,"com.apple.android.music.profiles.ArtistEpoxyController",Mode.PASSIVE,ENTITY,"boolean","java.util.Set");
        controller(loader,"com.apple.android.music.collection.mediaapi.controller.AlbumPageController",Mode.PASSIVE,"com.apple.android.music.mediaapi.models.Album","java.util.Set");
        controller(loader,"com.apple.android.music.search.fragments.viewpager.SearchHintsEpoxyController",Mode.REQUEST);
        controller(loader,"com.apple.android.music.search.fragments.viewpager.SearchLibraryTopHintsEpoxyController",Mode.REQUEST);
        // Replaying LOAD_MORE appends the same search page again. Rebind its
        // audited entity-backed rows instead of invoking the accumulator.
        controller(loader,"com.apple.android.music.search.fragments.viewpager.SearchResultsEpoxyController",Mode.REBIND,
            "com.apple.android.music.mediaapi.models.internals.SearchResultsResponse$SearchSectionResultResponse","com.apple.android.music.common.D0");
        controller(loader,"com.apple.android.music.search2.RecentlySearchedEpoxyController",Mode.REQUEST);
        controller(loader,"com.apple.android.music.search2.SearchLandingEpoxyController",Mode.REBIND,"java.util.ArrayList","java.util.Map");
        pagedController(loader,"com.apple.android.music.room.epoxy.PaginatedPathRoomEpoxyController");
        // Actual DEX names are I(c), not JADX's merged/renamed h(c).
        binder(loader,"y9.f","I","y9.c");binder(loader,"y9.l","I","y9.c");
        ContentLanguageTrace.event("CONTENT_RENDER_CONTRACT","stage","installed","count",Integer.toString(installed),"visual_verified","false");
    }
    private static Class<?> type(ClassLoader loader,String name)throws ClassNotFoundException{return name.equals("boolean")?boolean.class:Class.forName(name,false,loader);}
    private static void controller(ClassLoader loader,String name,Mode mode,String... names){
        try{
            Class<?> owner=type(loader,name);Class<?>[] parameters=new Class<?>[names.length];
            for(int i=0;i<parameters.length;i++)parameters[i]=type(loader,names[i]);
            Method build=owner.getDeclaredMethod("buildModels",parameters);
            if(build.getReturnType()!=void.class||Modifier.isStatic(build.getModifiers())||Modifier.isAbstract(build.getModifiers()))throw new IllegalStateException("Unsupported concrete render contract");
            build.setAccessible(true);Method adapter=owner.getMethod("getAdapter");
            if(!adapter.getReturnType().getName().equals("com.airbnb.epoxy.s"))throw new IllegalStateException("Unsupported Epoxy adapter contract");
            Method refresh=null,pending=owner.getMethod("hasPendingModelBuild");
            if(pending.getReturnType()!=boolean.class||Modifier.isStatic(pending.getModifiers()))throw new IllegalStateException("Unsupported pending model contract");
            if(mode==Mode.REQUEST)refresh=owner.getMethod("requestModelBuild");
            if(mode==Mode.REBIND)refresh=owner.getMethod("notifyModelChanged",int.class);
            if(refresh!=null&&(refresh.getReturnType()!=void.class||Modifier.isStatic(refresh.getModifiers())))throw new IllegalStateException("Unsupported refresh contract");
            if(mode==Mode.PASSIVE){
                Class<?> base=type(loader,"com.airbnb.epoxy.Typed"+parameters.length+"EpoxyController");
                if(!base.isAssignableFrom(owner))throw new IllegalStateException("Unexpected typed controller ancestry");
                // The typed requestModelBuild guard may prohibit direct rebuild.
                // No audited atomic/current-data API exists here, so never replay
                // captured setData arguments over potentially newer host state.
            }
            hookScope(build,new Profile(owner.getSimpleName(),mode,adapter,refresh,pending));installed++;
        }catch(Throwable e){failure("controller_contract",e);}
    }
    /** Top Songs uses an independently cached per-item factory. The host's
     * public forced-build API invalidates that cache on its own handler; an
     * ordinary requestModelBuild would keep the frozen subtitle unchanged. */
    private static void pagedController(ClassLoader loader,String name){
        try{
            Class<?> owner=type(loader,name),base=type(loader,"com.airbnb.epoxy.paging.PagedListEpoxyController");
            if(!base.isAssignableFrom(owner))throw new IllegalStateException("Unexpected paged controller ancestry");
            Method build=owner.getDeclaredMethod("buildItemModel",int.class,type(loader,ENTITY));
            if(!build.getReturnType().getName().equals("com.airbnb.epoxy.w")||Modifier.isStatic(build.getModifiers())
                    ||Modifier.isAbstract(build.getModifiers()))throw new IllegalStateException("Unsupported paged item contract");
            Method adapter=owner.getMethod("getAdapter"),pending=owner.getMethod("hasPendingModelBuild");
            Method refresh=owner.getMethod("requestForcedModelBuild");
            if(!adapter.getReturnType().getName().equals("com.airbnb.epoxy.s")||Modifier.isStatic(adapter.getModifiers())
                    ||pending.getReturnType()!=boolean.class||Modifier.isStatic(pending.getModifiers())
                    ||refresh.getDeclaringClass()!=base||refresh.getReturnType()!=void.class
                    ||!Modifier.isFinal(refresh.getModifiers())||Modifier.isStatic(refresh.getModifiers()))
                throw new IllegalStateException("Unsupported paged cache refresh contract");
            build.setAccessible(true);hookScope(build,new Profile(owner.getSimpleName(),Mode.PAGED,adapter,refresh,pending));installed++;
        }catch(Throwable e){failure("paged_controller_contract",e);}
    }
    private static void binder(ClassLoader loader,String owner,String name,String holder){
        try{
            Method bind=type(loader,owner).getDeclaredMethod(name,type(loader,holder));
            if(bind.getReturnType()!=void.class||Modifier.isStatic(bind.getModifiers())||Modifier.isAbstract(bind.getModifiers()))throw new IllegalStateException("Unsupported row bind contract");
            bind.setAccessible(true);hookScope(bind,null);installed++;
        }catch(Throwable e){failure("binder_contract",e);}
    }
    private static void hookScope(Method method,Profile profile){
        XposedBridge.hookMethod(method,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                if(profile==null&&p.args.length==1)forgetSearchHolder(p.args[0]);
                enter();p.setObjectExtra(ENTERED,Boolean.TRUE);
                // Every nested controller/binder masks the outer authority,
                // including unrelated and untrusted rows.
                java.util.function.Predicate<Object> source=null;
                SearchSourceContract contract=searchSourceContract;
                if(contract!=null)source=contract.source(p.thisObject,profile!=null);
                p.setObjectExtra(CATALOG_SOURCE,ContentLanguageDisplayHooks.beginCatalogArtistSource(source));
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                if(!Boolean.TRUE.equals(p.getObjectExtra(ENTERED)))return;
                try{
                    if(!p.hasThrowable()&&profile!=null){remember(p.thisObject,profile);passes.incrementAndGet();ContentLanguageTrace.event("CONTENT_RENDER_SCOPE","stage","complete","owner",profile.name,"visual_verified","false");}
                    else if(!p.hasThrowable()&&profile==null&&p.args.length==1)rememberSearchDemand(p.thisObject,p.args[0]);
                }catch(Throwable e){failure("render_completion",e);}finally{
                    ContentLanguageDisplayHooks.endCatalogArtistSource(p.getObjectExtra(CATALOG_SOURCE));leave();
                }
            }
        });
    }
    /** The actual row callback carries its controller and exact entity before
     * the first bind. This grants no persistent owner/ID mapping and schedules
     * no additional repaint; the existing visible rebind reads this proof anew. */
    private static final class SearchSourceContract {
        final Class<?> controllerClass,responseClass,holderClass;
        final Field library,response,holderRoot;
        final Method data,ownerId,ownerType,ownerAttributes;
        final Method[] rawLabels;
        final SearchRow top,standard;
        SearchSourceContract(ClassLoader loader)throws Exception{
            controllerClass=type(loader,"com.apple.android.music.search.fragments.viewpager.SearchResultsEpoxyController");
            responseClass=type(loader,"com.apple.android.music.mediaapi.models.internals.SearchResultsResponse$SearchSectionResultResponse");
            Class<?> media=type(loader,ENTITY),epoxy=type(loader,"com.airbnb.epoxy.r"),callback=type(loader,"com.airbnb.epoxy.b0");
            holderClass=type(loader,"y9.c");holderRoot=sourceField(holderClass,"m",View.class,false);
            Class<?> attributes=type(loader,ATTRIBUTES);
            ownerId=sourceGetter(media,"getId",String.class);ownerType=sourceGetter(media,"getType",String.class);
            ownerAttributes=sourceGetter(media,"getAttributes",attributes);
            rawLabels=new Method[]{sourceGetter(attributes,"getName",String.class),sourceGetter(attributes,"getArtistName",String.class),sourceGetter(attributes,"getAlbumName",String.class)};
            library=sourceField(controllerClass,"mIsLibrarySearchResult",boolean.class,true);
            response=sourceField(controllerClass,"mAppSearchResultsResponse",responseClass,false);
            data=responseClass.getDeclaredMethod("getData");
            if(data.getReturnType()!=List.class||Modifier.isStatic(data.getModifiers()))throw new IllegalStateException("Search response membership contract");
            data.setAccessible(true);
            top=new SearchRow(loader,"y9.f","y9.g","S",callback,"C5.t",Object.class,Object.class,media);
            Class<?> standardCallback=type(loader,"com.apple.android.music.collection.mediaapi.fragment.p");
            standard=new SearchRow(loader,"y9.l","y9.m","Q",standardCallback,standardCallback.getName(),media,epoxy,media);
            if(!callback.isAssignableFrom(top.callbackClass)||!callback.isAssignableFrom(standard.callbackClass))throw new IllegalStateException("Search callback ancestry");
        }
        java.util.function.Predicate<Object> source(Object owner,boolean controller){
            try{
                if(controller)return owner!=null&&owner.getClass()==controllerClass?new SearchSource(this,owner,null,null,null,null):null;
                SearchRow row=owner!=null&&owner.getClass()==top.modelClass?top:owner!=null&&owner.getClass()==standard.modelClass?standard:null;
                if(row==null)return null;
                Object callback=row.callback.get(owner);
                if(callback==null||callback.getClass()!=row.callbackClass||row.branch.getInt(callback)!=1)return SEARCH_SOURCE_REJECTED;
                Object entity=row.entity.get(owner),captured=row.capturedOwner.get(callback),host=row.controller.get(callback);
                if(entity==null||entity!=captured||host==null||host.getClass()!=controllerClass)return SEARCH_SOURCE_REJECTED;
                return new SearchSource(this,host,row,owner,callback,entity);
            }catch(Throwable failure){failure("search_source_frame",failure);return SEARCH_SOURCE_REJECTED;}
        }
        DemandRaw raw(Object owner)throws Exception{
            return ContentLanguageDisplayHooks.withOriginalValues(()->{
                Object attributes=ownerAttributes.invoke(owner);if(attributes==null)return null;
                String[] labels=new String[rawLabels.length];
                for(int i=0;i<labels.length;i++)labels[i]=(String)rawLabels[i].invoke(attributes);
                return new DemandRaw(attributes,(String)ownerId.invoke(owner),(String)ownerType.invoke(owner),labels);
            });
        }
    }
    private static Method sourceGetter(Class<?> owner,String name,Class<?> value)throws Exception{
        Method method=owner.getMethod(name);
        if(method.getReturnType()!=value||Modifier.isStatic(method.getModifiers()))throw new IllegalStateException("Search demand getter contract");
        method.setAccessible(true);return method;
    }
    private static final class SearchRow {
        final Class<?> modelClass,callbackClass;
        final Field entity,callback,branch,capturedOwner,controller;
        SearchRow(ClassLoader loader,String baseName,String modelName,String callbackField,Class<?> callbackType,
                String callbackName,Class<?> capturedType,Class<?> controllerType,Class<?> media)throws Exception{
            Class<?> base=type(loader,baseName);modelClass=type(loader,modelName);callbackClass=type(loader,callbackName);
            if(modelClass.getSuperclass()!=base||!Modifier.isFinal(modelClass.getModifiers())||!Modifier.isFinal(callbackClass.getModifiers()))
                throw new IllegalStateException("Search row ancestry");
            entity=sourceField(base,"x",media,false);callback=sourceField(modelClass,callbackField,callbackType,false);
            branch=sourceField(callbackClass,"a",int.class,true);
            capturedOwner=sourceField(callbackClass,"b",capturedType,true);controller=sourceField(callbackClass,"c",controllerType,true);
        }
    }
    private static Field sourceField(Class<?> owner,String name,Class<?> value,boolean immutable)throws Exception{
        Field field=owner.getDeclaredField(name);
        if(field.getType()!=value||Modifier.isStatic(field.getModifiers())||immutable&&!Modifier.isFinal(field.getModifiers()))
            throw new IllegalStateException("Search source field contract");
        field.setAccessible(true);return field;
    }
    private static final class SearchSource implements java.util.function.Predicate<Object> {
        final SearchSourceContract contract;
        final Object controller,model,callback,onlyOwner;
        final SearchRow row;
        Object currentResponse,currentData;
        boolean captured,invalid;
        SearchSource(SearchSourceContract contract,Object controller,SearchRow row,Object model,Object callback,Object owner)throws Exception{
            this.contract=contract;this.controller=controller;this.row=row;this.model=model;this.callback=callback;onlyOwner=owner;
            // A build sets/merges its response before visiting entities. A bind
            // already has that response and must not follow an in-flight swap.
            if(row!=null){
                currentResponse=contract.response.get(controller);
                if(currentResponse==null||currentResponse.getClass()!=contract.responseClass){invalid=true;return;}
                currentData=contract.data.invoke(currentResponse);captured=true;
                if(!(currentData instanceof List))invalid=true;
            }
        }
        @Override public boolean test(Object owner){
            return current(owner,false);
        }
        boolean current(Object owner,boolean allowLibrary){
            if(invalid||owner==null)return false;
            try{
                if(controller.getClass()!=contract.controllerClass||!allowLibrary&&contract.library.getBoolean(controller))return false;
                if(row!=null&&(owner!=onlyOwner||model.getClass()!=row.modelClass||row.entity.get(model)!=owner
                        ||row.callback.get(model)!=callback||callback.getClass()!=row.callbackClass||row.branch.getInt(callback)!=1
                        ||row.capturedOwner.get(callback)!=owner||row.controller.get(callback)!=controller))return false;
                Object response=contract.response.get(controller);
                if(response==null||response.getClass()!=contract.responseClass)return false;
                Object data=contract.data.invoke(response);
                if(!(data instanceof List))return false;
                if(captured&&(response!=currentResponse||data!=currentData)){invalid=true;return false;}
                List<?> rows=(List<?>)data;int size=rows.size(),found=-1;
                for(int i=0;i<Math.min(size,512);i++)if(rows.get(i)==owner){found=i;break;}
                if(found<0||rows.size()!=size||rows.get(found)!=owner||contract.response.get(controller)!=response
                        ||contract.data.invoke(response)!=data)return false;
                if(!captured){currentResponse=response;currentData=data;captured=true;}
                return true;
            }catch(Throwable failure){invalid=true;failure("search_source_owner",failure);return false;}
        }
    }
    private static final class DemandRaw {
        final Object attributes;
        final String id,type;
        final String[] labels;
        DemandRaw(Object attributes,String id,String type,String[] labels){this.attributes=attributes;this.id=id;this.type=type;this.labels=labels;}
    }
    /** Weak current-binding records supply demand only. They grant no source
     * and never retain a completed SearchSource frame across asynchronous work. */
    private static final class SearchDemand {
        final WeakReference<Object> model,holder,owner,callback,controller,response,data,attributes;
        final WeakReference<View> root;
        final String id,type;
        final String[] labels;
        final long generation=ContentLanguageRuntime.sourceGeneration();
        SearchDemand(Object model,Object holder,View root,SearchSource source,DemandRaw raw){
            this.model=new WeakReference<>(model);this.holder=new WeakReference<>(holder);this.root=new WeakReference<>(root);
            owner=new WeakReference<>(source.onlyOwner);callback=new WeakReference<>(source.callback);controller=new WeakReference<>(source.controller);
            response=new WeakReference<>(source.currentResponse);data=new WeakReference<>(source.currentData);attributes=new WeakReference<>(raw.attributes);
            id=raw.id;type=raw.type;labels=raw.labels;
        }
        boolean sameRaw(DemandRaw value){return value!=null&&attributes.get()==value.attributes&&Objects.equals(id,value.id)&&Objects.equals(type,value.type)&&Arrays.equals(labels,value.labels);}
    }
    private static boolean main(){return Looper.getMainLooper()!=null&&Looper.myLooper()==Looper.getMainLooper();}
    private static void forgetSearchHolder(Object holder){
        if(!main())return;
        for(int i=searchDemands.size()-1;i>=0;i--){SearchDemand item=searchDemands.get(i);if(item.holder.get()==null||item.model.get()==null||item.holder.get()==holder)searchDemands.remove(i);}
    }
    private static void rememberSearchDemand(Object model,Object holder){
        SearchSourceContract contract=searchSourceContract;
        if(!main()||contract==null||holder==null||holder.getClass()!=contract.holderClass||!ContentLanguageRuntime.isAuditedHost())return;
        try{
            java.util.function.Predicate<Object> candidate=contract.source(model,false);
            if(!(candidate instanceof SearchSource))return;
            SearchSource source=(SearchSource)candidate;Object owner=source.onlyOwner;
            View root=(View)contract.holderRoot.get(holder);
            if(root==null||!source.current(owner,true))return;
            DemandRaw raw=contract.raw(owner);if(raw==null)return;
            SearchDemand next=new SearchDemand(model,holder,root,source,raw);
            if(!next.sameRaw(contract.raw(owner))||!source.current(owner,true)||contract.holderRoot.get(holder)!=root)return;
            forgetSearchHolder(holder);if(searchDemands.size()>=MAX_SEARCH_DEMANDS)searchDemands.remove(0);searchDemands.add(next);
        }catch(Throwable failure){failure("search_demand_capture",failure);}
    }
    private static boolean currentSearchDemand(SearchDemand item,SearchSource source,Object model,Object holder,Object owner,View root){
        try{
            return searchDemands.contains(item)&&item.model.get()==model&&item.holder.get()==holder&&item.owner.get()==owner&&item.root.get()==root
                &&item.generation==ContentLanguageRuntime.sourceGeneration()&&visible(root)&&source.contract.holderRoot.get(holder)==root
                &&source.current(owner,true)&&item.sameRaw(source.contract.raw(owner));
        }catch(Throwable failure){failure("search_demand_current",failure);return false;}
    }
    private static void observeSearchDemands(){
        SearchSourceContract contract=searchSourceContract;if(contract==null||!main())return;
        for(SearchDemand item:new ArrayList<>(searchDemands)){
            Object model=item.model.get(),holder=item.holder.get(),owner=item.owner.get();View root=item.root.get();
            if(model==null||holder==null||owner==null||root==null||item.generation!=ContentLanguageRuntime.sourceGeneration()){searchDemands.remove(item);continue;}
            if(!visible(root))continue;
            try{
                java.util.function.Predicate<Object> candidate=contract.source(model,false);
                if(!(candidate instanceof SearchSource)){searchDemands.remove(item);continue;}
                SearchSource source=(SearchSource)candidate;
                if(source.onlyOwner!=owner||source.callback!=item.callback.get()||source.controller!=item.controller.get()
                        ||source.currentResponse!=item.response.get()||source.currentData!=item.data.get()
                        ||holder.getClass()!=contract.holderClass||contract.holderRoot.get(holder)!=root||!source.current(owner,true)){
                    searchDemands.remove(item);continue;
                }
                DemandRaw raw=contract.raw(owner);if(!item.sameRaw(raw)){searchDemands.remove(item);continue;}
                Scope prior=scope.get();scope.set(new Scope(owner));
                Object token=ContentLanguageDisplayHooks.beginCatalogArtistSource(value->currentSearchDemand(item,source,model,holder,owner,root)&&source.test(value));
                try{
                    if(!currentSearchDemand(item,source,model,holder,owner,root))continue;
                    Object proof=ContentLanguageDisplayHooks.captureRenderedIdentity(owner,raw.attributes);
                    if(proof!=null&&currentSearchDemand(item,source,model,holder,owner,root))ContentLanguageDisplayHooks.projectRenderedAttribute(owner,raw.attributes,proof,"title",raw.labels[0]);
                }finally{
                    ContentLanguageDisplayHooks.endCatalogArtistSource(token);
                    if(prior==null)scope.remove();else scope.set(prior);
                }
            }catch(Throwable failure){searchDemands.remove(item);failure("search_demand_observe",failure);}
        }
    }
    private static void enter(){Scope s=scope.get();if(s==null)scope.set(new Scope());else s.depth++;}
    private static void leave(){Scope s=scope.get();if(s==null||--s.depth==0)scope.remove();}
    /** An exact library row gets its own ownership map; nested host scopes are restored. */
    static Object beginLibraryRender(Object owner){
        if(owner==null||!profileReady||!attributeReady||!ContentLanguageRuntime.isAuditedHost()
                ||Looper.getMainLooper()==null||Looper.myLooper()!=Looper.getMainLooper())return null;
        LibraryScope token=new LibraryScope(scope.get(),owner);scope.set(token.current);return token;
    }
    static void endLibraryRender(Object value){
        if(!(value instanceof LibraryScope))return;LibraryScope token=(LibraryScope)value;
        if(scope.get()!=token.current)return;
        ContentLanguageDisplayHooks.endCatalogArtistSource(token.catalogSource);
        if(token.prior==null)scope.remove();else scope.set(token.prior);
    }
    static boolean isScoped(){return scope.get()!=null;}
    static boolean isActive(){Scope s=scope.get();return profileReady&&s!=null&&ContentLanguageRuntime.isAuditedHost()&&s.generation==ContentLanguageRuntime.projectionGeneration();}
    private static void installAttributes(ClassLoader loader)throws Exception{
        Class<?> entity=type(loader,ENTITY),attrs=type(loader,ATTRIBUTES);Method get=entity.getMethod("getAttributes");
        if(get.getReturnType()!=attrs)throw new IllegalStateException("Unsupported attributes ownership contract");
        XposedBridge.hookMethod(get,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p){
                if(p.hasThrowable()||p.getResult()==null||!isActive()||!ContentLanguageDisplayHooks.renderAttributeAccessAllowed())return;
                Scope s=scope.get();
                if(s.onlyOwner!=null&&s.onlyOwner!=p.thisObject)return;
                Object key=p.getResult(),previous=s.attributes.get(key);
                if(previous==AMBIGUOUS)return;
                Object proof=ContentLanguageDisplayHooks.captureRenderedIdentity(p.thisObject,key);
                if(proof==null){if(previous!=null)s.attributes.put(key,AMBIGUOUS);return;}
                AttributeOwner binding=previous instanceof AttributeOwner?(AttributeOwner)previous:null;
                if(binding!=null&&(binding.owner!=p.thisObject||!ContentLanguageDisplayHooks.sameRenderedIdentity(binding.proof,proof)))
                    s.attributes.put(key,AMBIGUOUS);
                else if(binding!=null||s.attributes.size()<MAX_ATTRIBUTES)s.attributes.put(key,new AttributeOwner(p.thisObject,proof));
            }
        });
        for(String[] spec:new String[][]{{"getName","title"},{"getArtistName","artist"},{"getAlbumName","album"},{"getArtistBio","biography"}}){
            Method getter=attrs.getMethod(spec[0]);final String field=spec[1];
            if(getter.getReturnType()!=String.class||Modifier.isStatic(getter.getModifiers()))throw new IllegalStateException("Unsupported attribute getter");
            XposedBridge.hookMethod(getter,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(p.hasThrowable()||(!(p.getResult() instanceof String)&&!("biography".equals(field)&&p.getResult()==null))
                            ||!isActive()||!ContentLanguageDisplayHooks.renderAttributeAccessAllowed())return;
                    Object valueOwner=scope.get().attributes.get(p.thisObject);if(!(valueOwner instanceof AttributeOwner))return;
                    AttributeOwner binding=(AttributeOwner)valueOwner;
                    String original=(String)p.getResult(),value=ContentLanguageDisplayHooks.projectRenderedAttribute(binding.owner,p.thisObject,binding.proof,field,original);
                    if(isActive()&&value!=null&&!value.equals(original))p.setResult(value);
                }
            });
        }installed+=5;attributeReady=true;
    }
    private static void installRecycler(ClassLoader loader)throws Exception{
        Class<?> recycler=type(loader,"androidx.recyclerview.widget.RecyclerView");
        if(!View.class.isAssignableFrom(recycler))throw new IllegalStateException("Unexpected recycler ancestry");
        Method get=recycler.getMethod("getAdapter"),set=recycler.getMethod("setAdapter",get.getReturnType());
        if(set.getReturnType()!=void.class||!get.getReturnType().getName().equals("androidx.recyclerview.widget.RecyclerView$f"))throw new IllegalStateException("Unsupported adapter setter");
        // Exact 6.5.3 descriptors. M reads the bound holder's adapter position;
        // i is Adapter.getItemCount. Never notify guessed indices or all rows.
        Method position=recycler.getMethod("M",View.class),count=get.getReturnType().getMethod("i");
        if(position.getReturnType()!=int.class||!Modifier.isStatic(position.getModifiers())||count.getReturnType()!=int.class||Modifier.isStatic(count.getModifiers()))throw new IllegalStateException("Unsupported visible position contract");
        childPosition=position;itemCount=count;childCount=recycler.getMethod("getChildCount");childAt=recycler.getMethod("getChildAt",int.class);recyclerAdapter=get;
        XposedBridge.hookMethod(set,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p){if(!p.hasThrowable()&&p.thisObject instanceof View)observe((View)p.thisObject);}
        });installed++;
    }
    private static final class RecyclerObservation implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener {
        final WeakReference<View> reference;
        WeakReference<ViewTreeObserver> observer=new WeakReference<>(null);
        boolean visible,retired;
        long scheduledSerial;
        RecyclerObservation(View view){reference=new WeakReference<>(view);visible=visible(view);scheduledSerial=refreshSerial.get();}
        void attach(){
            View view=reference.get();if(retired||view==null||!view.isAttachedToWindow())return;
            ViewTreeObserver next=view.getViewTreeObserver();if(observer.get()==next)return;
            detach();if(next.isAlive()){next.addOnPreDrawListener(this);observer=new WeakReference<>(next);}
        }
        void detach(){ViewTreeObserver old=observer.get();observer.clear();if(old!=null&&old.isAlive())old.removeOnPreDrawListener(this);}
        void retire(){if(retired)return;retired=true;detach();View view=reference.get();if(view!=null)view.removeOnAttachStateChangeListener(this);}
        @Override public void onViewAttachedToWindow(View view){attach();visible=visible(view);requestRefresh();scheduledSerial=refreshSerial.get();}
        @Override public void onViewDetachedFromWindow(View view){visible=false;detach();}
        @Override public boolean onPreDraw(){
            View view=reference.get();if(retired||view==null){retire();return true;}
            boolean now=visible(view);
            if(!now){visible=false;return true;}
            if(!profileReady||!ContentLanguageRuntime.isAuditedHost())return true;
            long current=refreshSerial.get();
            if(!visible){visible=true;requestRefresh();scheduledSerial=refreshSerial.get();}
            else if(scheduledSerial!=current){scheduledSerial=current;schedule();}
            else resumeDeferredFrame(view,current);
            return true;
        }
    }
    private static boolean visible(View view){return view!=null&&view.isAttachedToWindow()&&view.isShown()
        &&view.getWindowVisibility()==View.VISIBLE&&view.getGlobalVisibleRect(new Rect());}
    private static void observe(View view){
        synchronized(views){
            for(int i=views.size()-1;i>=0;i--){RecyclerObservation old=views.get(i);View current=old.reference.get();
                if(current==null){old.retire();views.remove(i);}else if(current==view){old.attach();return;}}
            if(views.size()>=MAX_VIEWS)views.remove(0).retire();
            RecyclerObservation observed=new RecyclerObservation(view);views.add(observed);view.addOnAttachStateChangeListener(observed);observed.attach();
        }
    }
    private static void remember(Object owner,Profile profile){
        synchronized(controllers){
            for(int i=controllers.size()-1;i>=0;i--){Object current=controllers.get(i).owner.get();if(current==null)controllers.remove(i);else if(current==owner)return;}
            if(controllers.size()>=MAX_CONTROLLERS)controllers.remove(0);controllers.add(new Controller(owner,profile));
        }
    }
    static void requestRefresh(){refreshSerial.incrementAndGet();schedule();}
    /** A retry may ask current bindings for fresh demand, but must not rebuild
     * a controller merely to rediscover the same owner. Successful publication
     * retains its separate renderer invalidation path. */
    static void reobserveAttached(){
        synchronized(scheduleLock){
            if(!profileReady||Looper.getMainLooper()==null||!observationPosted.compareAndSet(false,true))return;
            if(refreshHandler==null)refreshHandler=new Handler(Looper.getMainLooper());
            if(!refreshHandler.post(observationAction))observationPosted.set(false);
        }
    }
    private static void observeAttachedNow(){
        observationPosted.set(false);
        if(!profileReady||Looper.myLooper()!=Looper.getMainLooper()||!ContentLanguageRuntime.isAuditedHost())return;
        try{refreshOwnedLabels();observeSearchDemands();}catch(Throwable failure){failure("visible_observation",failure);}
    }
    private static void refreshOwnedLabels(){
        ContentLanguageVisibleRows.refreshAttached();
        ContentLanguagePagedRows.refreshAttached();
        ContentLanguageLibraryRows.refreshAttached();
        ContentLanguageHeaderDisplayHooks.refreshAttached();
        ContentLanguageBiographyDisplayHooks.refreshAttached();
    }
    private static void schedule(){schedule(false);}
    private static void schedule(boolean hostPending){
        synchronized(scheduleLock){
            if(recyclerAdapter==null||Looper.getMainLooper()==null)return;
            if(posted.get()){
                if(hostPending||!delayedHostRetry)return;
                // A ready cache result or a host-ready frame need not wait out
                // an older 180 ms fallback. Keep exactly one queued callback.
                refreshHandler.removeCallbacks(refreshAction);
            }else posted.set(true);
            if(refreshHandler==null)refreshHandler=new Handler(Looper.getMainLooper());
            delayedHostRetry=hostPending;
            if(!refreshHandler.postDelayed(refreshAction,hostPending?180:16))posted.set(false);
        }
    }
    private static void resumeDeferredFrame(View view,long serial){
        if(deferredFrameSerial!=serial||deferredFrames.isEmpty())return;
        try{
            Object adapter=recyclerAdapter.invoke(view);
            for(Controller item:deferredFrames){
                Object owner=item.owner.get();
                if(owner==null||item.completedSerial==serial||item.profile.adapter.invoke(owner)!=adapter)continue;
                if(!Boolean.TRUE.equals(item.profile.pending.invoke(owner))){schedule();return;}
            }
        }catch(Throwable e){failure("deferred_frame",e);}
    }
    private static boolean attachedTo(List<View> visible,Object adapter)throws Exception{
        for(View view:visible)if(visible(view)&&recyclerAdapter.invoke(view)==adapter)return true;
        return false;
    }
    private static void refreshAttached(){
        long serial=refreshSerial.get();boolean deferred=false;
        List<Controller> frameWaiters=new ArrayList<>();
        synchronized(scheduleLock){
            // The main looper may already have dequeued an old fallback while
            // a producer replaces it. Consume any replacement of this same
            // action here; a newer serial is still rescheduled in finally.
            if(refreshHandler!=null)refreshHandler.removeCallbacks(refreshAction);
            delayedHostRetry=false;
        }
        try{
            if(!profileReady||Looper.myLooper()!=Looper.getMainLooper())return;
            // The independently audited Compose UI may subscribe before Runtime
            // preparation. Its module state can invalidate only original reads;
            // actual display projection remains behind Runtime's audited gate.
            ContentLanguageLibraryDisplayHooks.refreshAttached(serial);
            if(!ContentLanguageRuntime.isAuditedHost())return;
            refreshOwnedLabels();
            List<View> visible=new ArrayList<>();
            synchronized(views){
                for(int i=views.size()-1;i>=0;i--){RecyclerObservation observed=views.get(i);View view=observed.reference.get();
                    if(view==null){observed.retire();views.remove(i);continue;}
                    observed.visible=visible(view);
                    if(observed.visible){observed.scheduledSerial=serial;visible.add(view);}
                }
            }
            List<Controller> batch;synchronized(controllers){batch=new ArrayList<>(controllers);}
            for(Controller item:batch){
                Object owner=item.owner.get();if(owner==null||item.completedSerial==serial)continue;
                try{
                    Object adapter=item.profile.adapter.invoke(owner);if(!attachedTo(visible,adapter))continue;
                    if(item.profile.mode==Mode.PASSIVE){
                        item.completedSerial=serial;
                        ContentLanguageTrace.event("CONTENT_RENDER_REFRESH","owner",item.profile.name,"reason","SET_DATA_REPLAY_UNVERIFIED","stage","skipped");continue;
                    }
                    // The supported Epoxy API owns its observer guard. Direct
                    // RecyclerView.notifyDataSetChanged throws on real 6.5.3.
                    // A pending differ must not be canceled by notifyModelChanged.
                    if(Boolean.TRUE.equals(item.profile.pending.invoke(owner))){deferred=true;frameWaiters.add(item);continue;}
                    if(item.profile.mode==Mode.PAGED&&ContentLanguagePagedRows.canRefreshPageInPlace(owner,adapter,visible)){
                        item.completedSerial=serial;
                        ContentLanguageTrace.event("CONTENT_RENDER_REFRESH","owner",item.profile.name,"reason","OWNED_PAGED_LABELS","stage","skipped");continue;
                    }
                    boolean complete=true;int notified=0;
                    if(item.profile.mode==Mode.REBIND){
                        LinkedHashSet<Integer> positions=new LinkedHashSet<>();
                        for(View view:visible){
                            if(!visible(view)||recyclerAdapter.invoke(view)!=adapter)continue;
                            int count=(Integer)itemCount.invoke(adapter),children=Math.min(MAX_VISIBLE_REBINDS,(Integer)childCount.invoke(view));
                            for(int i=0;i<children&&positions.size()<MAX_VISIBLE_REBINDS;i++){
                                Object child=childAt.invoke(view,i);if(!(child instanceof View))continue;
                                int position=(Integer)childPosition.invoke(null,child);
                                if(position>=0&&position<count)positions.add(position);
                            }
                        }
                        for(int position:positions){
                            if(serial!=refreshSerial.get()||!ContentLanguageRuntime.isAuditedHost()
                                    ||item.profile.adapter.invoke(owner)!=adapter||!attachedTo(visible,adapter)){complete=false;break;}
                            if(Boolean.TRUE.equals(item.profile.pending.invoke(owner))){complete=false;deferred=true;frameWaiters.add(item);break;}
                            if(position>=(Integer)itemCount.invoke(adapter))continue;
                            item.profile.refresh.invoke(owner,position);notified++;
                        }
                    }else item.profile.refresh.invoke(owner);
                    if(complete)item.completedSerial=serial;
                    if(item.profile.mode!=Mode.REBIND||notified>0){
                        refreshes.incrementAndGet();ContentLanguageTrace.event("CONTENT_RENDER_REFRESH","stage","requested","owner",item.profile.name,
                            "action",item.profile.mode.name(),"count",Integer.toString(notified),"visual_verified","false");
                    }
                }catch(Throwable e){failure("controller_refresh",e);}
            }
        }catch(Throwable e){failure("attached_refresh",e);}
        finally{
            deferredFrames=frameWaiters;deferredFrameSerial=frameWaiters.isEmpty()?-1:serial;
            synchronized(scheduleLock){posted.set(false);}
            if(serial!=refreshSerial.get()){retrySerial=-1;retryCount=0;schedule();}
            else if(deferred){
                if(retrySerial!=serial){retrySerial=serial;retryCount=0;}
                if(retryCount++<MAX_DEFERRED_RETRIES)schedule(true);
                else ContentLanguageTrace.event("CONTENT_RENDER_REFRESH","stage","deferred","reason","HOST_MODEL_BUILD_PENDING");
            }
        }
    }
    static String diagnostics(){return "contracts="+installed+" passes="+passes.get()+" refresh_requests="+refreshes.get();}
    private static void failure(String stage,Throwable e){
        Throwable cause=e instanceof InvocationTargetException&&e.getCause()!=null?e.getCause():e;
        if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;
        ContentLanguageTrace.failure("render_"+stage,cause);
    }
}
